### Added

- Android app: browse and search anime from AniList, with episode titles and thumbnails from ani.zip.
- Stream sources via the Stremio addon protocol (add by manifest URL or `stremio://` link), queried in parallel
  and ranked by cached/direct links, preferred quality, release groups and seeders.
- Torrent streaming with libtorrent: downloads only the chosen episode (also from batch torrents), prioritizes
  pieces around the play position, and serves it over a loopback HTTP server so seeking and external players work.
- Player: ExoPlayer with libass rendering for ASS/SSA subtitles and an FFmpeg audio decoder, preferred
  audio/subtitle languages, resume, next episode (same release when possible), picture-in-picture.
- Local progress tracking: resume positions, watched marks, Continue Watching, and list status/progress.
- AniList sync: login (OAuth), offline-safe outbox pushed by WorkManager, periodic pull and per-entry merge.
- One-click scripts for SDK setup, debug/release builds, tests, device install/run, signing key and releases
  (`.sh` and `.ps1`), plus CI and tag-triggered GitHub Releases.

### Changed

- Windows: every script has a `.cmd` launcher (`scripts\<name>.cmd`) that you can double-click or run from cmd or
  PowerShell. It works without changing the execution policy and keeps a double-clicked window open at the end.
- Windows: the scripts find Android Studio's bundled JDK when no other JDK is set up, and `setup-sdk` reuses an
  SDK already named in `local.properties`.
- CI also runs the Windows scripts (SDK setup, tests, lint, debug build) on a Windows runner.

### Fixed

- Windows scripts:
  - SDK licenses weren't accepted.
  - `local.properties` got a malformed `sdk.dir`.
  - Windows PowerShell 5.1 stopped as soon as Java, Gradle or git printed to stderr.
  - Failed `node`, `git` and `adb` steps didn't stop the script.
  - `release` wrote `gradle.properties` with Windows line endings.
- The torrent engine test now runs on Windows (x64) and macOS (Apple silicon) with libtorrent's native library for
  that OS. On other platforms it is skipped instead of failing.
