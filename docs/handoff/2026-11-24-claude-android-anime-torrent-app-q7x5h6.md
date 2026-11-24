# 2026-11-24 · claude/android-anime-torrent-app-q7x5h6

## What was done

This branch adds the first version of the whole app.

- **Decisions agreed with the owner:**
  - Phone only, no Android TV.
  - Kotlin + Compose.
  - ExoPlayer with libass, chosen over mpv.
  - Stream sources via Stremio addons, none built in.
  - AniList as the catalog and the first tracker.
  - GitHub Releases for distribution.
  - GPL-3.0, required because the FFmpeg decoder is GPL.
- **Modules and architecture:** see the README.
- **How it was verified:** `scripts/check.sh` passes (54 tests, lint, debug build), and `assembleRelease` builds
  with R8.
  - `TorrentEngineIntegrationTest` streams a real batch torrent from a libtorrent seeder on localhost: magnet →
    metadata → file pick → seek → full read.
  - `AppSmokeTest` launches the real app under Robolectric, walks every tab and writes screenshots to
    `app/build/screenshots`.

## Not verified yet (no device or emulator; the build machine has no KVM)

- Real playback on a device:
  - libass rendering
  - the FFmpeg audio renderer
  - PiP
  - the foreground service
  - the external-player hand-off
- R8-minified release behaviour at runtime: the keep rules are in place but untested on a device.
- AniList OAuth end to end, which needs a registered client ID (redirect `nagare://anilist-auth`).
- The Windows scripts haven't been run on Windows: PowerShell isn't available on this build machine. The
  `windows-scripts` CI job runs `Set up Android SDK.cmd` and `Run all checks (like CI).cmd` on a Windows runner.
  The interactive parts haven't been run anywhere: installing on a phone, the Wi-Fi send prompt, the key maker, the
  release-key password prompts, and the winget JDK install.

## Gotchas

- **libtorrent4j:** handles taken from alerts point into memory the alert queue frees, so never keep them. The
  engine looks the handle up from the session again; keeping one caused a SIGSEGV.
- **`DEFAULT_DONT_DOWNLOAD`:** don't add torrents with it. A torrent that wants nothing counts as finished and
  drops its seeds.
- **Media3 is pinned to 1.8.0** because ass-media 0.5.1 and `org.jellyfin.media3:media3-ffmpeg-decoder:1.8.0+1`
  are built against it. ass-media 0.6.0-beta01 targets Media3 1.11.
- **`compileSdk` is 37.2** because current AndroidX needs it. `targetSdk` stays at 36.
- **Unit tests:** AGP strips the `.so` from the libtorrent4j-linux jar on the test classpath. The torrent module
  extracts it itself and passes `-Dlibtorrent4j.jni.path`.
- **Windows scripts follow Slimstream's** (`CyberOwl7/Slimstream`, `scripts/`):
  - Plainly named double-click `.cmd` files run a `.ps1` with `powershell -ExecutionPolicy Bypass` and pause at
    the end (not when `CI` or `NAGARE_NO_PAUSE` is set).
  - The shared logic is in `scripts/lib.ps1`.
  - The Wi-Fi sender is `scripts/serve-apk.js`, shared with `send-apk.sh`.
  - In the `.ps1` files, call native programs (gradlew, git, adb, node, keytool, sdkmanager) through
    `Invoke-Native`. Windows PowerShell 5.1 with `$ErrorActionPreference = 'Stop'` turns a native program's stderr
    output into a fatal error. A direct `&` call also ignores a failing exit code.
  - SDK setup prefers the new `android` CLI (`android --sdk=<dir> sdk install platforms/android-37.2 ...`).
    `sdkmanager` in cmdline-tools 23 is only a wrapper around it. Both were checked here on Linux. A pinned classic
    sdkmanager is the last resort, as in Slimstream.
- **Line endings:** `.gitattributes` makes `.bat`, `.cmd` and `.ps1` CRLF on checkout, so the index must hold LF.
  `gradlew.bat` had been committed with CRLF, which showed it as modified in every clone. Check with
  `git ls-files --eol | grep i/crlf` (expect nothing).
- **Desktop libtorrent for tests:** the jars exist for Windows x64, Linux x64 and macOS arm64. The Linux jar's
  `lib/arm` build is 32-bit, so there's none for Linux arm64.
- **App tests run offline.**
  - `app/src/test/.../di/OfflineNetworkModule.kt` replaces `NetworkModule`'s OkHttpClient with one that fails
    every request.
  - `AppSmokeTest` gives Coil a `FakeImageLoaderEngine`. If Coil decodes real images under Robolectric's native
    graphics, the test JVM aborts ("Using JNIEnv in the wrong thread" in `ImageDecoder.nCreate`). That shows up as
    `JniConstants: Class not found: java/nio/FloatBuffer`, SIGABRT.
  - This only happened on CI runners, which have internet access.
  - Keep new UI tests offline, with fake images.
  - For another test-JVM crash, pass `-PnagareTestJvmArgs="-Xcheck:jni ..."`. That's how this one was found.
- **`URLEncoder.encode(String, Charset)` is API 33.** Use the `"UTF-8"` overload; lint doesn't scan the JVM
  modules.

## Next ideas

- Debrid accounts managed in-app. Today they work through configured addon URLs.
- AniSkip intro/outro skipping.
- MyAnimeList and Kitsu trackers behind the same sync outbox.
- Torznab (Jackett/Prowlarr) as a second source type.
- Downloads for offline viewing.
