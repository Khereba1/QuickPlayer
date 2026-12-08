# QuickPlayer — AI handoff

This file is the whole brief. It is self-contained: you do not need any other document, and you
should not ask the owner for one.

You are changing **QuickPlayer**, an Android app owned by Ahmed Khereba (GitHub `Khereba1`). He works
only from an Android phone in Termux: no computer, no Android Studio, no coding background. He
cannot compile, run or debug anything locally. He pushes to GitHub and GitHub Actions builds the
APK. Every change you send ships blind, so be conservative, re-read the invariants below before
writing code, and say honestly what you did not verify.

## 1. The app

- **Name:** QuickPlayer · **version 4.0.0** (`versionCode 30`)
- **applicationId:** `com.khereba1.quickplayer` · **source namespace:** `com.myplayer.app`
  (an old package name — keep it; renaming it makes a second app on the phone)
- **SDK:** minSdk 29, targetSdk 34, compileSdk 35
- **Languages:** Arabic + English (RTL correct in Arabic)
- **Permissions:** READ_EXTERNAL_STORAGE (maxSdk 32), READ_MEDIA_AUDIO, READ_MEDIA_VIDEO,
  POST_NOTIFICATIONS, FOREGROUND_SERVICE, FOREGROUND_SERVICE_MEDIA_PLAYBACK, WAKE_LOCK,
  **MANAGE_EXTERNAL_STORAGE** (v4.0, only for the built-in Files screen; asked on first use with an
  explanation screen, read-only use).
  **No INTERNET and no QUERY_ALL_PACKAGES.** The manifest has a `<queries>` block with only
  `com.whatsapp` and `com.whatsapp.w4b`, so the app can tell which WhatsApp is installed.
- **allowBackup:** true

An offline audio and video player:

- Library from MediaStore: songs, videos, folders; playlists; favourites; recent; search; sort.
- Playback through Media3/ExoPlayer inside a `MediaSessionService`, so the notification, lock screen,
  Bluetooth and headset buttons work.
- Now-playing screen, queue, shuffle, repeat, sleep timer, speed, equalizer / bass boost / loudness.
- Video player with its own controls, Picture-in-Picture, audio-only switch, subtitles and audio
  track picker, and an optional **clean mode** (see section 5).
- **WhatsApp statuses** (Playlists tab → first card): browse, view, save and share the statuses of
  WhatsApp and WhatsApp Business, photos and videos together.
- Opens audio and video from a file manager, including an invisible "external audio" activity that
  plays in the background without UI. Content is played through file descriptors (`FdDataSource`),
  so files handed over by other apps work without copying.
- A mini player at the bottom of the library; **drag it sideways past a threshold and hold** to
  dismiss it (stops playback and clears the queue).

No streaming, no ads, no network of any kind — that is a promise to the owner, not a default.

## 2. Stack and versions

Kotlin + Jetpack Compose Material 3, single module `app`.

| Piece | Version |
| --- | --- |
| Gradle | 8.10.2 (installed by the workflow, there is no wrapper in the repo) |
| AGP | 8.7.3 |
| Kotlin | 2.0.21 |
| JDK | 17 |
| Compose BOM | 2024.10.01 (material3 1.3.0) |
| Media3 | 1.5.0 (exoplayer, session, ui) |
| activity-compose | 1.9.3 |
| lifecycle (runtime-ktx, viewmodel-compose) | 2.8.7 |
| coroutines-android | 1.9.0 |
| core-ktx | 1.13.1 |
| guava | 33.3.1-android |

**You may change the stack, the libraries, the minSdk and the targetSdk** when the app needs it —
a smaller or faster APK, a better library, a newer API level. The table above is a starting point,
not a requirement. Two rules:

1. Every version you pick must actually exist in the repository it comes from. Check it; never guess
   a version number. If you cannot verify it, keep the version in the table and say so. A wrong
   version is a failed build the owner cannot debug.
2. If you change a version or a library, say so in your answer, with the reason. If you touch Media3,
   stay inside the API that version actually has.

What "professional" means to this owner: a real designed interface, a small APK, fast start and
smooth playback, Arabic and English done properly, and no permission the app does not need.

## 3. Files (`app/src/main/java/com/myplayer/app`)

- `Core.kt` — `App`, `AppLog` (see section 5), `LocaleHelper`, `AppSettings` (every setting, stored
  in SharedPreferences), `Thumbs`, `FramePreview` (thumbnails and video frames).
- `Models.kt` — `MediaEntry`, `UiMessage`, `formatTime`.
- `PlayerViewModel.kt` — the library, playlists, favourites, recents, resume positions, the
  controller state, scrubbing, the sleep timer, the queue, tracks, the background/foreground rules.
- `PlaybackService.kt` — MediaSessionService: ExoPlayer, **audio focus**, the media notification, the
  close button, phone-call pause, stop-at-end, ending the external-audio notification.
- `MainActivity.kt` — permissions, PiP (with remote actions), and the `PlayerApp` root composable.
- `ExternalAudioActivity.kt` — translucent activity for audio opened from a file manager: plays in
  the background, no UI.
- `LibraryScreen.kt` — the library: Audio, Video and Playlists tabs, folders, lists, search, sort.
  The Playlists tab opens the statuses screen.
- `NowPlayingScreen.kt` — the now-playing screen.
- `VideoPlayerScreen.kt` — the video player: gestures, clean mode, edge-to-edge, tracks, PiP.
- `FilesScreen.kt` — **built-in file manager** (opened by the file icon in the library top bar): shortcuts,
  breadcrumb, folders first, tap a file = play the rest of the folder as a queue, Play all / Shuffle,
  long-press multi-select, folder menu (play, with subfolders, shuffle). Files known to MediaStore are
  mapped by path (`vm.entryForPath`, from the `DATA` column) so recents/playlists/resume work; other
  files get `f:<path>` keys (not stored in recents). Back arrow leaves, system back goes up a folder.
- `StatusScreen.kt` — **WhatsApp statuses**: folder permission, grid, filters, selection, the pager
  viewer (photos and videos), save and share. Not a "now playing" card.
- `SettingsScreen.kt` — settings, including the log viewer.
- `Sheets.kt` — bottom sheets (queue, playlists, sleep timer, track options).
- `Components.kt` — shared UI: `SeekBar` and its wavy `ThinSlider`, `MiniPlayer` (hold to dismiss),
  `CleanHint`, `MediaThumb`, `Ico`.
- `AudioFx.kt` — equalizer, bass boost, loudness.
- `FdDataSource.kt` — `FdRegistry`, `FdDataSource`, `FdAwareDataSource`: plays files through file
  descriptors so external content works.
- `Theme.kt` — colours, accent definitions, typography.

Resources: `values/strings.xml` + `values-ar/strings.xml` (every string must exist in both),
`res/drawable` icons.

## 4. Invariants — do not break these

1. **No INTERNET permission.** This app is a privacy promise: no network, no streaming, no analytics,
   no crash upload. Do not add a network feature unless the owner asks for it explicitly. Do not add
   `QUERY_ALL_PACKAGES` either; the `<queries>` list is deliberate.
2. **Media3 1.5.0 API only.** Do not use an API from a newer Media3 than the dependency version
   without raising the dependency, and check that the version exists.
3. **The notification and MediaSession must keep working** from the lock screen, Bluetooth and
   headset buttons; do not replace the service with in-activity playback. (The one deliberate
   exception is WhatsApp status videos, section 5.)
4. **The service owns audio focus.** ExoPlayer is built with `handleAudioFocus = false` and
   `PlaybackService` requests focus itself. Do not switch back to ExoPlayer's built-in handling: other
   apps (WhatsApp voice notes) ask for "may duck", ExoPlayer then only lowers the volume and the owner
   hears both at once. Keep the rules in section 5.
5. **`FdDataSource` stays.** It is what lets other apps hand files over without copying.
6. **Broad file access is for the Files screen only.** The owner approved All-files access in v4.0
   (`MANAGE_EXTERNAL_STORAGE`) so `FilesScreen.kt` can browse folders. Use it only to list folders and
   play media; never write or delete with it. Statuses still use the SAF folder grant and are saved
   through MediaStore. The library tabs still use MediaStore and work without it.
7. Every new string goes into `values/strings.xml` **and** `values-ar/strings.xml`.
8. Never name a function `setX`/`getX` when a property `X` exists — the JVM signature clash fails
   the build. Use `updateX`.
9. Bump `versionCode` (+1) and `versionName` in `app/build.gradle.kts` with every functional change.
   Android refuses to install a lower `versionCode` over a higher one, so a rollback is a revert of the
   code with a **higher** `versionCode`.
10. Never remove the `AppLog` crash handler or the last-exit check (section 5): they are the owner's
    only debugging tools on a phone.
11. Create ViewModels and write Compose state outside `snapshotFlow`; the process can be killed at any
    time on ColorOS, so persist what matters.

## 5. How it works

**Where data lives.** One SharedPreferences file (`PREFS`) holds settings, playlists (JSON),
favourites, the recent list and resume positions (`pos_<key>`); no database. A second file,
`status_prefs`, holds the folder permissions chosen for WhatsApp. Resume applies to videos and to
audio longer than 10 minutes. Items opened from outside the app have the key prefix `ext:` and are
never saved to recents or resume; status videos use `status:` (same rule).

**Files the app writes (all under `Download/QuickPlayer/`).**
`Statuses/` — saved WhatsApp photos and videos (MediaStore Downloads collection).
`Logs/` — `QuickPlayer-log.txt` (only when the owner presses "Save log"), `QuickPlayer-crash.txt`
(written automatically on a crash) and `QuickPlayer-exit.txt` (written at the next start when the
last exit was abnormal). Older saves may still sit in `QuickPlayer Statuses`; leave them.

**AppLog.** The log lives in memory only (last ~300 lines). Settings → Diagnostics shows it with
copy, share, clear and "save to Downloads". Nothing is written continuously. On a crash it also
writes the crash file with the recent lines. At each start, `ApplicationExitInfo` (Android 11+) is
read: the reason goes into the log and, if it was low memory, ANR, native crash, resource limit or
similar, `QuickPlayer-exit.txt` is written. A crash in the first 10 seconds sets a flag that clears
resume positions and the recent list on the next start.

**Audio focus (PlaybackService).** A transient loss pauses and resumes on gain. "Can duck" lowers the
volume to 0.25 and pauses if it lasts longer than 2.5 s (so a short notification does not stop the
music, a WhatsApp voice note does). A permanent loss pauses and then polls (every ~1.5 s, a few quiet
polls, at most 3 minutes) to resume when the other app is done. A play the user starts clears the
paused-by-focus state. A phone call pauses playback (setting `pause_on_call`).

**Background and video.** Setting `video_bg` (default on) lets video keep playing as audio when the
owner leaves the app. When it is off, leaving the app **from the video screen** pauses; going back to
the library and pressing play on the mini player counts as a request and keeps playing. The
audio-only button also keeps playing. In the background the video track is disabled to save battery.

**Video screen.** `clean_player` (default off) hides the transport row: a small centre play button, a
wavy progress bar, a two-finger horizontal swipe for previous/next, and a one-time hint. `edge_video`
(default off) lets the video fill the screen behind the camera cutout, with equal left and right
margins; it uses `setDecorFitsSystemWindows(false)` while the video screen is open. The resize mode
resets to Fit for every new video. `live_seek` scrubs while dragging. `stop_at_end` stops after each
item instead of moving to the next.

**WhatsApp statuses (`StatusScreen.kt`).** The owner grants the `.Statuses` folder once per
WhatsApp package through the folder picker (SAF); the permission is persisted. Listing searches up
to three levels for `.Statuses`. Thumbnails: an LRU cache and at most three concurrent decodes. Tapping
an item opens a **pager over all listed items** (photo and video mixed, swipe left and right, one tap
shows or hides the bars; photos zoom with two fingers). Status videos play in **their own ExoPlayer
created for the visible page, without a MediaSession**, so there is no notification, no bottom mini
player and no background playback — this is deliberate. The player is released when the page
changes, when the app goes to the background and when the viewer closes. Save copies to
`Download/QuickPlayer/Statuses`; share uses ACTION_SEND with a read grant. The older `status:` guards
in `PlayerViewModel` (`isStatusPlaying`, no recents) are harmless leftovers; leave them.

**Mini player.** `MiniPlayer` in `Components.kt`: dragging sideways past ~96 dp reveals a red layer
with a trash icon and a progress ring that fills while the finger stays down (~0.8 s), then
`PlayerViewModel.dismissMini()` stops playback and clears the queue; releasing early springs back.

**Limits you cannot change from the app.** ColorOS "Live Alerts" (the capsule) is decided by the OS
whitelist; do not try to force it. Do not copy WhatsApp's logos or icons; the statuses icon is the
app's own.

## 6. Build and release (how the APK is made)

- Workflow: **`.github/workflows/android-build.yml`** (note the name — this repo does not use
  `build.yml`), runs on every push to `main` and on manual dispatch.
- It installs JDK 17, Android SDK 35 + build-tools 35.0.0, and Gradle 8.10.2 (there is **no**
  `gradlew` in this repo — do not add one).
- Signing: the keystore and passwords come from GitHub Actions secrets (`KEYSTORE_BASE64`,
  `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`), set up by `setup_signing.sh`. **Never ask the
  owner for the keystore, its password, or the secrets, and never commit them.**
- Output: artifact `app-release`, and the **`latest`** release:
  `github.com/Khereba1/QuickPlayer/releases/tag/latest` (file `QuickPlayer.apk`), replaced on every
  successful build.
- `bash share_zip.sh` builds a clean `<folder>-for-AI.zip` without keys, env files, build output or
  APKs, for sending the project to an AI.

## 7. What to send back (exact format)

1. A short answer in plain language: what you changed and why. The owner writes Egyptian Arabic
   mixed with English technical terms; reply the same way.
2. **One zip named `quickplayer-fix1.zip`, `quickplayer-fix2.zip`, …** (app name + `fix` + number,
   never a bare `fix1.zip`). It contains **only the changed and new files, complete** — never
   snippets, never diffs — with paths relative to the project root, e.g.
   `app/src/main/java/com/myplayer/app/PlayerViewModel.kt`.
   If you cannot produce a zip, give each file in full in its own code block with its path and say so.
3. `app/build.gradle.kts` included, with `versionCode` +1 and `versionName` raised.
4. The install command, ready to copy:
   `cd ~/quickplayer && unzip -o "$(ls -t ~/storage/downloads/quickplayer-fix*.zip | head -1)" -d . && git add . && git commit -m "short message" && git push`
5. One honest line that nothing was compiled or tested, and what to check first on the phone.
6. If the build fails, the owner sends the lines containing `e: ` from the Actions log. Fix only
   those lines.

## 8. How to test it (the owner has no computer)

After the push, wait for the Actions run, then install `QuickPlayer.apk` from the `latest` release
over the old one. Check in this order: the app opens on the library and the playlists are still
there; play a song and lock the phone (the notification must stay and its buttons must work); open a
video from a file manager; try PiP and the audio-only button; play music and let a WhatsApp voice note
play (the music must lower, pause and come back); open the WhatsApp statuses card, swipe between a
photo and a video, save one and look in `Download/QuickPlayer/Statuses`; drag the mini player
sideways and hold. If it crashes on start, the file is `Download/QuickPlayer/Logs/QuickPlayer-crash.txt`.

## 9. Current state

- Version 4.0.0 adds the Files screen and keeps the notification alive while paused (v3.9.5);
  neither was build-tested when written. Version 3.9.4 was complete and stable and the owner uses it daily. It is a finished app: changes
  should be small and careful, not a rewrite.
- Not verified on any device other than the owner's Realme 11 (Android 15, ColorOS). The owner's
  reports from that phone are the only test evidence.
- `my-player` on the same GitHub account is the abandoned first version of this app. Do not copy
  anything from it; this repo is the real one.
