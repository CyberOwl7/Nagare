# Nagare

Nagare (流れ, "flow") is an Android app for watching anime from torrents while they download, the way
Stremio does with Torrentio, and for keeping track of what you've watched, locally and on AniList.

<p>
<img src="docs/screenshots/01-home.png" width="200" alt="Home">
<img src="docs/screenshots/02-search.png" width="200" alt="Search">
<img src="docs/screenshots/04-settings.png" width="200" alt="Settings">
<img src="docs/screenshots/05-addons.png" width="200" alt="Stream sources">
</p>

## Features

- **Browse and search** anime from AniList: trending, this season and all-time popular, with episode titles and
  thumbnails.
- **Streams from the sources you choose.** Nagare speaks the Stremio addon protocol, so any addon that serves
  `stream` resources works (Torrentio, Comet, MediaFusion, self-hosted ones…). Paste the addon's manifest URL, or
  open a `stremio://` link. Configured addon URLs work as they are, including debrid setups: cached debrid
  links play directly, without torrenting. Nagare ships with **no** sources built in.
- **Torrent streaming.** libtorrent downloads only the episode you picked, even from a whole-season batch
  torrent. The pieces around the playback position are downloaded first, so you can start right away and seek
  anywhere. Playback goes through a local HTTP server, which also lets you open a stream in VLC, mpv or any
  other player.
- **Ranked stream list:** cached and direct links first, then the best quality up to your maximum
  (1080p by default), then the healthiest torrents. You can prefer release groups or dual-audio releases, or
  avoid HEVC. The stream you used last for an episode is offered again.
- **Player built for anime:** ExoPlayer with **libass**, which renders ASS/SSA subtitles with their styling,
  positioning and animation, plus an **FFmpeg** audio decoder for AC-3, E-AC-3, DTS and TrueHD. It picks your
  preferred audio and subtitle languages, resumes where you stopped, offers the next episode near the end
  (staying with the same release when possible), and supports picture-in-picture.
- **Progress tracking.**
  - Positions save every few seconds, and an episode counts as watched at 85% (configurable).
  - The list entry then moves forward: watching, then completed on the last episode.
  - Continue Watching on the home screen.
  - Everything works offline.
- **AniList sync.**
  - Changes are saved locally and queued, then pushed when you're online.
  - Your AniList list is pulled every few hours and merged entry by entry. Edits made on the website or other
    devices win, unless you have unsynced local changes.
  - Logging in after watching offline merges the two lists instead of overwriting either.
  - The token is stored encrypted with a key held in the Android Keystore.

## Getting started

1. Install the APK for your device from the [Releases](../../releases) page. `arm64-v8a` fits nearly all phones,
   and `universal` works everywhere.
2. **Add a stream source:** Settings → Stream sources, then paste a Stremio addon manifest URL
   (`https://…/manifest.json`).
3. **Optional: connect AniList.**
   - If your build includes a client ID (release builds do once the `ANILIST_CLIENT_ID` secret is set), tap
     Settings → Log in with AniList.
   - Otherwise, create a client at <https://anilist.co/settings/developer> with the redirect URL
     `nagare://anilist-auth`. Then build with `ANILIST_CLIENT_ID=<id>`, or paste the ID into Settings.

> Nagare doesn't host, index or link to any content. It plays what the sources you add return. Make sure you're
> allowed to access what you stream where you live. While a torrent streams, Nagare also uploads to other peers,
> as all BitTorrent clients do; you can cap the upload in Settings.

## Building

### Windows: double-click

Everything is a double-click on a file in the `scripts` folder. On the first run, the build sets up what's missing
by itself: a JDK (Temurin 21 through winget, unless a JDK 17+ or Android Studio is already installed) and the
Android SDK (in `%LOCALAPPDATA%\Android\Sdk`, Android Studio's default). Running these files changes no Windows
settings.

| Double-click | What it does |
|---|---|
| `Build Nagare (debug).cmd` | Builds the debug APKs into `dist\`. Then it installs the app on a phone connected over USB (with USB debugging on) and opens it. Without one, it offers to send the APK over Wi-Fi. The debug app installs as a second Nagare app, next to the release one. |
| `Build Nagare (release).cmd` | The same with the signed release build, which updates the app from GitHub Releases. Uses the key from `Make new release key.cmd`. |
| `Send APK to phone.cmd` | Sends the newest built APK to a phone on the same Wi-Fi: open the link it prints in the phone's browser. Needs [Node.js](https://nodejs.org). |
| `Pick branch and build.cmd` | Lists the branches on GitHub, newest first, switches to the one you pick and offers to build it. |
| `Make new release key.cmd` | Creates the release signing key in `%USERPROFILE%\.android\nagare-release.jks`, with a random password saved next to it. It keeps an old key as a backup, copies the key for GitHub to the clipboard, and opens the GitHub secrets page. **Back up the `.jks` file:** without it, installed apps can't be updated. |
| `Run tests.cmd` | All unit tests |
| `Run all checks (like CI).cmd` | Tests, Android lint and a debug build, as CI runs them |
| `Publish release.cmd` | Asks for the version, then publishes the release (see `release` below). Run it on `main`. |
| `Set up Android SDK.cmd` | Only the SDK setup. The other files do this by themselves when needed. |

Notes:
- Each `.cmd` runs the `.ps1` script it names with Windows PowerShell, and bypasses the execution policy for that
  run only.
- The window stays open at the end so you can read the output. Set `NAGARE_NO_PAUSE=1` to turn that off.
- The release build reads the key's password from `%USERPROFILE%\.android\nagare-release.password.txt`:
  - Line 1 is the store password.
  - Line 2 is the key password, only if it differs.
  - Without the file, the build asks for the password and offers to save it.
  - The `NAGARE_*` variables below override the file.
- If Windows asks about the firewall while sending over Wi-Fi, allow Node.js on private networks.

### Linux and macOS

You need JDK 17+ (21 recommended). Each script checks its prerequisites and stops with a clear message if one is
missing.

| Script | What it does |
|---|---|
| `scripts/setup-sdk.sh` | Installs the Android SDK pieces (command-line tools, platform 37.2, build tools) and writes `local.properties`. Safe to run again. |
| `scripts/build-debug.sh` | Debug APKs (one per ABI plus universal) → `dist/` |
| `scripts/build-release.sh` | Signed, minified release APKs → `dist/`. Needs `NAGARE_KEYSTORE`, `NAGARE_KEYSTORE_PASSWORD`, `NAGARE_KEY_ALIAS` and `NAGARE_KEY_PASSWORD`. `ANILIST_CLIENT_ID` is optional. |
| `scripts/run.sh` | Builds, installs and launches the debug app on the connected device or emulator |
| `scripts/install-release.sh` | Installs the release APK from `dist/` on the connected device |
| `scripts/send-apk.sh [apk]` | Sends the newest universal APK in `dist/` (or the given one) to a phone over Wi-Fi. Needs Node.js. |
| `scripts/pick-branch.sh` | Lists the branches on GitHub, newest first, switches to the one you pick and offers to build it |
| `scripts/test.sh` | All unit tests (JVM, Robolectric UI smoke test, torrent engine against a local seeder) |
| `scripts/check.sh` | What CI runs: tests, Android lint, debug build |
| `scripts/make-keystore.sh` | One-time: creates the release signing key and prints the GitHub secrets to set |
| `scripts/release.sh X.Y.Z` | Bumps the version, rolls changelog fragments into `CHANGELOG.md`, tags `vX.Y.Z` and pushes. GitHub Actions then builds signed APKs and publishes the release. |

Signing values and `ANILIST_CLIENT_ID` can also be Gradle properties in `~/.gradle/gradle.properties`
(`nagare.keystore`, `nagare.keystorePassword`, `nagare.keyAlias`, `nagare.keyPassword`,
`nagare.anilistClientId`). Never commit them.

**Deployment:**
- CI (`.github/workflows/ci.yml`) runs `scripts/check.sh` on every push and pull request, and uploads the debug
  APKs. A Windows job runs `Set up Android SDK.cmd` and `Run all checks (like CI).cmd`, so the Windows scripts
  stay working.
- Pushing a `v*` tag runs `.github/workflows/release.yml`, which needs these repository secrets:
  - `NAGARE_KEYSTORE_BASE64`
  - `NAGARE_KEYSTORE_PASSWORD`
  - `NAGARE_KEY_ALIAS`
  - `NAGARE_KEY_PASSWORD`
  - optionally `ANILIST_CLIENT_ID`
- The release APKs work with Obtainium, and can be submitted to IzzyOnDroid.

## Architecture

```
app             Compose UI (Material 3), navigation, ExoPlayer + libass player, streaming foreground service
core:data       Room (library, progress, sync outbox, addons, metadata cache), DataStore settings,
                Keystore-encrypted account, repositories, AniList sync worker (WorkManager), Hilt modules
core:torrent    libtorrent4j engine: magnet → metadata → file pick → piece deadlines; loopback HTTP range server
core:sources    Stremio addon protocol client, parallel stream aggregation, ani.zip / Kitsu id mapping
core:anilist    AniList GraphQL client (catalog, list read/write) and OAuth implicit-grant helper
core:model      Pure Kotlin domain: models, stream parsing/ranking, batch file selection, progress and merge rules
```

**How playback works:**
1. AniList id → ani.zip mapping → Kitsu or IMDb id.
2. Each enabled addon is asked for `stream/series/kitsu:<id>:<episode>.json`, falling back to the IMDb id with
   the season and episode number.
3. The results are ranked.
4. For a torrent, `TorrentEngine` adds the magnet, picks the file (by the addon's file index, then the file
   name, then the episode number parsed from file names) and registers a `PieceReader` with `LocalStreamServer`.
5. ExoPlayer plays `http://127.0.0.1:<port>/stream/<token>/<file>`. Every read waits for its piece and moves
   the download deadlines to the read position.

**Tech:**
- Kotlin 2.4, AGP 9.5, Gradle 9.9
- Compose BOM 2026.11, Navigation 2.10 (type-safe routes), Hilt 2.60, Room 2.8, WorkManager 2.12
- Media3 1.8 with ass-media 0.5 and the Jellyfin FFmpeg decoder
- libtorrent4j 2.1, OkHttp 5, kotlinx.serialization, Coil 3, Tink
- minSdk 26, targetSdk 36

## Contributing

Several branches are often in flight at once, so:
- **Changelog:** don't edit `CHANGELOG.md` directly. Create your branch's fragment with
  `node scripts/changelog.js new` and add entries under its `### Added/Changed/Fixed` headings (see
  [`changelog.d/README.md`](changelog.d/README.md)).
- **Handoff notes:** write them to `docs/handoff/<YYYY-MM-DD>-<branch>.md` (see
  [`docs/handoff/README.md`](docs/handoff/README.md)).

## License

[GPL-3.0](LICENSE). Nagare bundles the Jellyfin FFmpeg decoder (GPL-3.0), libtorrent (BSD), libass (ISC) and
AndroidX Media3 (Apache-2.0).
