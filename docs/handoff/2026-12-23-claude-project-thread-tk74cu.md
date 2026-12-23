# 2026-12-23 claude/project-thread-tk74cu

Security check of the whole app (owner asked for "a deep check for security issues and fix any").

Fixed:
- **libass 0.17.4 → 0.17.5** (CVE-2026-61627, a write past the glyph array from a crafted ASS file; CVE-2026-61626 isn't
  reachable, ass-kt 0.5.1 never prunes events). `extractLibass` in `app/build.gradle.kts` takes `libass.so` out of ass-kt
  0.6.0-rc01; the Kotlin side and `libasskt.so` stay at 0.5.1. Checked: `ass.h` and `ass_types.h` differ in the version
  number only, the 19 functions `libasskt.so` imports are all there, same `libc++_shared.so`.
- **WebTorrent trackers** (`ws://`, `wss://`) are dropped in `Swarm.trackers`: libtorrent4j is built with WebRTC, on
  OpenSSL 3.5.5, whose DTLS can leak memory to a peer (CVE-2026-84782).
- **`PlaybackService` isn't exported.** Media3's own notification, System UI and Bluetooth go through the session's
  token, not by binding to the service.
- **`Secrets`** (core:model) cuts addresses and tokens out of the shared debug log and crash reports. The log on the phone
  still has them, except for the stream keys, which the player no longer logs whole.
- **AniList login:** the WebView stays on anilist.co; only a browser login opens the 30-minute window for a
  `nagare://anilist-auth` link (`browserLoginUrl`).
- **Android's backup** leaves out `app_webview`, `files/debug`, `last-crash.txt` and `restore-previous`.
- `run.ps1` checks the key password with `keytool -certreq`; it used to write the release key to a temporary file with a
  fixed password. Same exit codes as before for right and wrong passwords (JKS and PKCS12, tried with keytool on Linux).
- The Gradle wrapper checks the distribution's checksum. `gradle-wrapper.jar` is the genuine one of Gradle 8.14.

Precaution, not a hole: the navigation library looks for deep-link extras (`android-support-nav:controller:…`) in
MainActivity's intent, which can be any app's. Navigation 2.10.2 only trusts Nagare's own (`shouldTrustIntent`), so
`MainActivityIntentTest` passed before the change too; `onCreate` now also strips the intent, so nothing rests on that.

`:app:mergeDebugNativeLibs` warns that `libass.so` is there twice. It takes the app's (checked by its SHA-256 in the APK);
a later Android Gradle Plugin may make that an error.

Left open (HANDOFF.md, "Status and open items"): OpenSSL in libtorrent4j, FFmpeg 6.0 in the Jellyfin decoder.

Not tried on a phone: check subtitles in all ASS modes, the media notification, lock screen and Bluetooth buttons, and
the AniList login first.
