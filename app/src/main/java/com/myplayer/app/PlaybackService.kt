package com.myplayer.app

import android.app.PendingIntent
import android.content.Intent
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.Bundle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * الخدمة اللي بتشغّل الصوت والفيديو في الخلفية.
 * MediaSessionService بيعمل لوحده: إشعار التحكم، شاشة القفل، أزرار البلوتوث.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private val closeCommand = SessionCommand(CLOSE_ACTION, Bundle.EMPTY)
    private val seekParamsCommand = SessionCommand(SEEK_PARAMS_ACTION, Bundle.EMPTY)
    private var exo: ExoPlayer? = null

    // ---- إيقاف التشغيل وقت المكالمات عشان الرنة تتسمع ----
    private val handler = Handler(Looper.getMainLooper())
    private var pausedByCall = false
    private var overrideCall = false
    private val callPoll = object : Runnable {
        override fun run() {
            val p = exo ?: return
            val am = getSystemService(android.content.Context.AUDIO_SERVICE) as? AudioManager
            val mode = am?.mode ?: AudioManager.MODE_NORMAL
            val inCall = mode == AudioManager.MODE_RINGTONE || mode == AudioManager.MODE_IN_CALL ||
                mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_CALL_SCREENING
            val enabled = getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).getBoolean("pause_on_call", true)
            if (inCall) {
                if (pausedByCall && p.playWhenReady) {
                    // أنت شغّلته بإيدك وقت المكالمة: نسيبه
                    pausedByCall = false
                    overrideCall = true
                } else if (!overrideCall && enabled && p.isPlaying) {
                    pausedByCall = true
                    p.pause()
                    AppLog.log("AUDIO", "paused because the phone is ringing or in a call (audio mode $mode)")
                }
            } else {
                overrideCall = false
                if (pausedByCall) {
                    pausedByCall = false
                    if (!p.playWhenReady) {
                        AppLog.log("AUDIO", "call ended: resuming")
                        p.play()
                    }
                }
            }
            if (p.isPlaying || pausedByCall) handler.postDelayed(this, 700L)
        }
    }

    // ---- لو صوت خارجي أخد التركيز نهائياً (مثلاً إشعار أو رسالة صوتية) نكمل لوحدنا لما يخلص ----
    private var pausedByFocus = false
    private var focusLossAt = 0L
    private var quietPolls = 0
    private val focusPoll = object : Runnable {
        override fun run() {
            val p = exo ?: return
            if (!pausedByFocus) return
            val am = getSystemService(android.content.Context.AUDIO_SERVICE) as? AudioManager
            val mode = am?.mode ?: AudioManager.MODE_NORMAL
            val inCall = mode == AudioManager.MODE_RINGTONE || mode == AudioManager.MODE_IN_CALL ||
                mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_CALL_SCREENING
            val other = am?.isMusicActive == true
            if (android.os.SystemClock.elapsedRealtime() - focusLossAt > 180_000L || p.playWhenReady) {
                pausedByFocus = false
                return
            }
            if (!inCall && !other) quietPolls++ else quietPolls = 0
            if (quietPolls >= 4) {
                pausedByFocus = false
                AppLog.log("AUDIO", "the other sound ended: resuming playback")
                p.play()
                return
            }
            handler.postDelayed(this, 600L)
        }
    }

    // ---- إدارة تركيز الصوت بنفسنا: أي صوت تاني (واتساب مثلاً) = نوقف، ونكمل لما يخلص ----
    private var focusRequest: AudioFocusRequest? = null
    private var ducked = false
    private val pauseIfStillDucked = Runnable {
        val p = exo
        if (p != null && ducked && p.playWhenReady) {
            // الصوت الخارجي طوّل (مش إشعار قصير): نوقف لحد ما يخلص
            pausedByFocus = true
            focusLossAt = android.os.SystemClock.elapsedRealtime()
            AppLog.log("AUDIO", "the other sound is long: pausing until it ends")
            p.pause()
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        val p = exo
        if (p != null) {
            AppLog.log("AUDIO", "audio focus change=" + change + " (playWhenReady=" + p.playWhenReady + ")")
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> {
                    handler.removeCallbacks(pauseIfStillDucked)
                    if (ducked) {
                        ducked = false
                        p.volume = 1f
                    }
                    if (pausedByFocus) {
                        pausedByFocus = false
                        AppLog.log("AUDIO", "focus is back: resuming playback")
                        p.play()
                    }
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                    // غالباً إشعار قصير: نخفض الصوت شوية، ولو الصوت الخارجي طوّل أكتر من ثانيتين ونص نوقف
                    if (p.playWhenReady && !ducked) {
                        ducked = true
                        p.volume = 0.25f
                        handler.removeCallbacks(pauseIfStillDucked)
                        handler.postDelayed(pauseIfStillDucked, 2500L)
                    }
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                    // صوت مؤقت واضح (مكالمة، رسالة صوتية): نوقف على طول ونكمل أول ما يخلص
                    if (p.playWhenReady) {
                        pausedByFocus = true
                        focusLossAt = android.os.SystemClock.elapsedRealtime()
                        p.pause()
                    }
                }
                AudioManager.AUDIOFOCUS_LOSS -> {
                    if (p.playWhenReady) {
                        pausedByFocus = true
                        focusLossAt = android.os.SystemClock.elapsedRealtime()
                        quietPolls = 0
                        p.pause()
                        handler.removeCallbacks(focusPoll)
                        handler.postDelayed(focusPoll, 1500L)
                    }
                }
            }
        }
    }

    private fun requestAudioFocus() {
        val am = getSystemService(android.content.Context.AUDIO_SERVICE) as? AudioManager ?: return
        if (focusRequest == null) {
            focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setOnAudioFocusChangeListener(focusListener, handler)
                .setWillPauseWhenDucked(true)
                .build()
        }
        val r = am.requestAudioFocus(focusRequest!!)
        if (r != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            AppLog.log("AUDIO", "audio focus request result=" + r)
        }
    }

    private fun abandonAudioFocus() {
        val am = getSystemService(android.content.Context.AUDIO_SERVICE) as? AudioManager ?: return
        val req = focusRequest ?: return
        am.abandonAudioFocusRequest(req)
    }

    private val callback = object : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                .add(closeCommand)
                .add(seekParamsCommand)
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands)
                .setCustomLayout(ImmutableList.of(buildCloseButton()))
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == CLOSE_ACTION) {
                closePlayback("close button")
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            if (customCommand.customAction == SEEK_PARAMS_ACTION) {
                // أثناء السحب على شريط التقدم: قفزات سريعة لأقرب إطار مفتاحي، وبعدها دقيق
                val fast = args.getBoolean("fast", false)
                exo?.setSeekParameters(if (fast) SeekParameters.CLOSEST_SYNC else SeekParameters.EXACT)
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }
    }

    /** بيخلي الخدمة foreground حتى وهي في Pause عشان النظام ميقتلش العملية والإشعار يفضل. */
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        val p = session.player
        val keep = startInForegroundRequired ||
            (p.mediaItemCount > 0 &&
                (p.playbackState == Player.STATE_READY || p.playbackState == Player.STATE_BUFFERING))
        super.onUpdateNotification(session, keep)
    }

    private fun buildCloseButton(): CommandButton {
        return CommandButton.Builder()
            .setDisplayName(getString(R.string.notif_close))
            .setIconResId(R.drawable.ic_close)
            .setSessionCommand(closeCommand)
            .build()
    }

    private fun markServiceAlive(alive: Boolean) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("svc_alive", alive).commit()
    }

    /** بيوقف التشغيل ويشيل الإشعار. */
    private fun closePlayback(reason: String) {
        AppLog.log("SERVICE", "closing playback: $reason")
        mediaSession?.player?.let {
            it.pause()
            it.clearMediaItems()
        }
        stopSelf()
    }

    override fun onCreate() {
        super.onCreate()
        AudioFx.init(applicationContext)
        AppLog.log("SERVICE", "created")
        markServiceAlive(true)

        // مشغّلات الصوت الإضافية (لو اتضافت لاحقاً) بتتحمل تلقائياً، وبنسمح بالرجوع لمفكك بديل عند الفشل
        val renderers = DefaultRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)

        val dataSourceFactory = DataSource.Factory {
            FdAwareDataSource(DefaultDataSource.Factory(applicationContext).createDataSource())
        }

        val player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                false,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setSeekBackIncrementMs(10_000L)
            .setSeekForwardIncrementMs(10_000L)
            .build()

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                AudioFx.attach(audioSessionId)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    handler.removeCallbacks(callPoll)
                    handler.post(callPoll)
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (playWhenReady) {
                    // تشغيل (منك أو استكمال تلقائي): ناخد التركيز، ولو أنت اللي شغّلت مفيش استكمال تلقائي
                    pausedByFocus = false
                    if (ducked) {
                        ducked = false
                        handler.removeCallbacks(pauseIfStillDucked)
                    }
                    exo?.volume = 1f
                    requestAudioFocus()
                } else if (!pausedByFocus && !pausedByCall) {
                    // إيقاف منك: نسيب التركيز عشان غيرنا يرجع
                    abandonAudioFocus()
                }
            }

            override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
                if (playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
                    AppLog.log("AUDIO", "playback suppressed, reason=" + playbackSuppressionReason)
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                // "إيقاف بعد كل مقطع": لما المقطع يخلص لوحده نوقف ونرجع لأوله بدل ما ندخل على اللي بعده
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION &&
                    getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).getBoolean("stop_at_end", false)
                ) {
                    val idx = oldPosition.mediaItemIndex
                    player.pause()
                    if (idx in 0 until player.mediaItemCount) player.seekTo(idx, 0L)
                    AppLog.log("PLAY", "stopped at the end of the item (stop after each item is on)")
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                // ملف جاي من برا التطبيق وخلص: نشيل الإشعار تماماً
                if (playbackState == Player.STATE_ENDED) {
                    abandonAudioFocus()
                    val external = player.currentMediaItem?.mediaId?.startsWith("ext:") == true
                    if (external && !player.hasNextMediaItem() && player.repeatMode == Player.REPEAT_MODE_OFF) {
                        closePlayback("external file finished")
                    }
                }
            }
        })
        AudioFx.attach(player.audioSessionId)
        exo = player

        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setCallback(callback)
            .build()
        session.setCustomLayout(ImmutableList.of(buildCloseButton()))
        mediaSession = session
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    /**
     * بنمنع إعادة تشغيل الخدمة تلقائياً بعد ما النظام يقفلها (START_STICKY):
     * الإعادة كانت بتطلع خدمة فاضية وممكن تسبب مشاكل عند فتح التطبيق بعدها.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            super.onStartCommand(intent, flags, startId)
        } catch (e: Exception) {
            AppLog.log("SERVICE", "onStartCommand failed", e)
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        val count = player?.mediaItemCount ?: 0
        val playing = player != null && player.playWhenReady && player.playbackState != Player.STATE_ENDED
        AppLog.log("SERVICE", "task removed (items=$count, playing=$playing)")
        // بنقفل بس لو فيه إشعار واقف (متوقف مؤقتاً). لو لسه بنجهّز التشغيل أو شغّال نسيبه.
        if (count > 0 && !playing) stopSelf()
    }

    override fun onDestroy() {
        AppLog.log("SERVICE", "destroyed")
        markServiceAlive(false)
        AudioFx.release()
        mediaSession?.let {
            it.player.release()
            it.release()
        }
        abandonAudioFocus()
        handler.removeCallbacksAndMessages(null)
        mediaSession = null
        exo = null
        super.onDestroy()
    }

    companion object {
        const val CLOSE_ACTION = "com.khereba1.quickplayer.CLOSE"
        const val SEEK_PARAMS_ACTION = "com.khereba1.quickplayer.SEEK_PARAMS"
    }
}
