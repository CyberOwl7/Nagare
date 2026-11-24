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
- The `.ps1` scripts. They were written to mirror the `.sh` ones, but PowerShell wasn't available here to run
  them.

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
- **`URLEncoder.encode(String, Charset)` is API 33.** Use the `"UTF-8"` overload; lint doesn't scan the JVM
  modules.

## Next ideas

- Debrid accounts managed in-app. Today they work through configured addon URLs.
- AniSkip intro/outro skipping.
- MyAnimeList and Kitsu trackers behind the same sync outbox.
- Torznab (Jackett/Prowlarr) as a second source type.
- Downloads for offline viewing.
