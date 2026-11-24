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

- Windows scripts work like Slimstream's: double-click files with plain names in `scripts\`.
  - `Build Nagare (debug)` and `Build Nagare (release)` set up a missing JDK and Android SDK, build, and install
    the app on a USB-connected phone, or offer to send it over Wi-Fi.
  - The other files: `Send APK to phone`, `Pick branch and build`, `Make new release key`, `Run tests`,
    `Run all checks (like CI)`, `Publish release`, `Set up Android SDK`.
  - The release build uses `%USERPROFILE%\.android\nagare-release.jks` and a saved password by default, and checks
    the key and password before it builds.
- Linux/macOS: `scripts/send-apk.sh` and `scripts/pick-branch.sh` do the same as the Windows send and branch-picker
  files.
- CI also runs the Windows scripts (SDK setup, tests, lint, debug build) on a Windows runner.

### Fixed

- Windows scripts:
  - SDK licenses weren't accepted.
  - `local.properties` got a malformed `sdk.dir`.
  - Windows PowerShell 5.1 stopped as soon as Java, Gradle or git printed to stderr.
  - Failed `node`, `git` and `adb` steps didn't stop the script.
  - `release` wrote `gradle.properties` with Windows line endings.
- `gradlew.bat` showed as modified in every fresh clone (stored with CRLF), which made the branch picker and the
  release script refuse to run.
- The torrent engine test now runs on Windows (x64) and macOS (Apple silicon) with libtorrent's native library for
  that OS. On other platforms it is skipped instead of failing.
- Windows: the torrent engine could pick the wrong file name from a batch torrent, because libtorrent gives
  Windows paths with backslashes.
- The app crashed on the Home screen without a connection (or when AniList was down) instead of showing its
  "couldn't reach AniList" message.
