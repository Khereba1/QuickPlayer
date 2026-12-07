# QuickPlayer — AI handoff

This file is the whole brief. It is self-contained: you do not need any other document, and you
should not ask the owner for one.

You are changing **QuickPlayer**, an Android app owned by Ahmed Khereba (GitHub `Khereba1`). He works
only from an Android phone in Termux: no computer, no Android Studio, no coding background. He
cannot compile, run or debug anything locally. He pushes to GitHub and GitHub Actions builds the
APK. Every change you send ships blind, so be conservative, re-read the invariants below before
writing code, and say honestly what you did not verify.

## 1. The app

- **Name:** QuickPlayer · **version 3.9.4** (`versionCode 28`)
- **applicationId:** `com.khereba1.quickplayer` · **source namespace:** `com.myplayer.app`
  (an old package name — keep it; renaming it makes a second app on the phone)
- **SDK:** minSdk 29, targetSdk 34, compileSdk 35
- **Languages:** Arabic + English
- **Permissions:** READ_EXTERNAL_STORAGE, READ_MEDIA_AUDIO, READ_MEDIA_VIDEO, POST_NOTIFICATIONS,
  FOREGROUND_SERVICE, FOREGROUND_SERVICE_MEDIA_PLAYBACK, WAKE_LOCK. **No INTERNET.**
- **allowBackup:** true

An offline audio and video player:

- Library from MediaStore: songs, videos, folders; playlists; favourites; search.
- Playback through Media3/ExoPlayer with a MediaSession, so the notification, lock screen, Bluetooth
  and headset buttons work.
- Now-playing screen, queue, shuffle, repeat, sleep timer.
- Video player with its own controls, plus Picture-in-Picture with remote actions.
- A "status" screen: the current track as a styled card (story-style pager with thumbnails).
- Equalizer, bass boost and loudness (`AudioFx`).
- Opens audio and video from a file manager, including an invisible "external audio" activity that
  plays in the background without UI.
- Plays content through file descriptors (`FdDataSource`), so files handed over by other apps work
  without copying.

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

**You may change the stack, the libraries, the minSdk and the targetSdk** when the app needs it —
a smaller or faster APK, a better library, a newer API level. The table above is a starting point,
not a requirement. Two rules:

1. Every version you pick must actually exist in the repository it comes from. Check it; never guess
   a version number. A wrong version is a failed build the owner cannot debug.
2. If you change a version or a library, say so in your answer, with the reason. If you touch Media3,
   stay inside the API that version actually has.

What "professional" means to this owner: a real designed interface, a small APK, fast start and
smooth playback, Arabic and English done properly, and no permission the app does not need.

## 3. Files (`app/src/main/java/com/myplayer/app`)

- `Core.kt` — `App`, `AppLog` (writes the crash log to `Download/QuickPlayer-crash.txt`), the kit
  `LocaleHelper`, `AppSettings`, `Thumbs`, `FramePreview` (thumbnails and video frames).
- `Models.kt` — `MediaEntry`, `UiMessage`.
- `PlayerViewModel.kt` — the library, playlists, favourites, the controller state, the sleep timer,
  the queue and tracks.
- `PlaybackService.kt` — MediaSessionService: ExoPlayer, the media notification, the close button,
  ending the external-audio notification.
- `MainActivity.kt` — permissions, PiP (with remote actions), and the `PlayerApp` root composable.
- `ExternalAudioActivity.kt` — translucent activity for audio opened from a file manager: plays in
  the background, no UI.
- `LibraryScreen.kt` — the library: tabs, folders, lists, search, sort.
- `NowPlayingScreen.kt` — the now-playing screen.
- `VideoPlayerScreen.kt` — the video player with its controls.
- `StatusScreen.kt` — the shareable "now playing" card (pager, thumbnails, styles).
- `SettingsScreen.kt` — settings.
- `Sheets.kt` — bottom sheets (queue, playlists, sleep timer, track options).
- `Components.kt` — shared UI pieces.
- `AudioFx.kt` — equalizer, bass boost, loudness.
- `FdDataSource.kt` — `FdRegistry`, `FdDataSource`, `FdAwareDataSource`: plays files through file
  descriptors so external content works.
- `Theme.kt` — colours, accent definitions, typography.

Resources: `values/strings.xml` + `values-ar/strings.xml` (every string must exist in both),
`res/drawable` icons.

## 4. Invariants — do not break these

1. **No INTERNET permission.** This app is a privacy promise: no network, no streaming, no analytics,
   no crash upload. Do not add a network feature unless the owner asks for it explicitly.
2. **Media3 1.5.0 API only.** Do not use an API from a newer Media3 than the dependency version
   without raising the dependency, and check that the version exists.
3. **The notification and MediaSession must keep working** from the lock screen, Bluetooth and
   headset buttons; do not replace the service with in-activity playback.
4. **`FdDataSource` stays.** It is what lets other apps hand files over without copying.
5. Every new string goes into `values/strings.xml` **and** `values-ar/strings.xml`.
6. Never name a function `setX`/`getX` when a property `X` exists — the JVM signature clash fails
   the build.
7. Bump `versionCode` (+1) and `versionName` in `app/build.gradle.kts` with every functional change.
8. If the app fails to start, the crash log at `Download/QuickPlayer-crash.txt` is what the owner
   will send you. Never remove that handler.

## 5. Build and release (how the APK is made)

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

## 6. What to send back (exact format)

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

## 7. How to test it (the owner has no computer)

After the push, wait for the Actions run, then install `QuickPlayer.apk` from the `latest` release
over the old one. Check in this order: the app opens on the library and the playlists are still
there; play a song and lock the phone (the notification must stay and its buttons must work); open a
video from a file manager; try PiP; change the equalizer; hand a file over from another app and
confirm it plays. If it crashes on start, the log is `Download/QuickPlayer-crash.txt`.

## 8. Current state

- Version 3.9.4 is complete and stable and the owner uses it daily. It is a finished app: changes
  should be small and careful, not a rewrite.
- `my-player` on the same GitHub account is the abandoned first version of this app. Do not copy
  anything from it; this repo is the real one.
