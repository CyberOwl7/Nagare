# Nagare

Nagare (流れ, "flow") is an Android app for watching anime from torrents while they download, the way
Stremio does with Torrentio, and for keeping track of what you've watched, locally and on AniList.

<p>
<img src="docs/screenshots/01-activity.png" width="200" alt="Activity">
<img src="docs/screenshots/02-discover.png" width="200" alt="Discover">
<img src="docs/screenshots/04-show.png" width="200" alt="Show page">
<img src="docs/screenshots/05-show-more.png" width="200" alt="Episodes and recommendations">
</p>

<sub>Screenshots come from the UI test, with made-up shows and plain colours in place of artwork.</sub>

## Features

- **A dark-first UI built for watching**, with three tabs (docked at the bottom, floating, or at the top):
  - **Activity:**
    - Shows you're in the middle of always come first, each with how many episodes behind you are and how much
      of a started episode is left.
    - Then upcoming episodes of shows in your library.
    - Then a day-by-day history of what you watched and finished.
  - **Discover:**
    - Search.
    - A trending hero, and suggestions based on what you've watched.
    - Rows for trending, this season, next season, top rated and all-time popular.
    - Genres.
    - Rows leave out what's already in your library.
  - **Library:**
    - Your list by status, sortable; swipe sideways between statuses.
    - Badges for new episodes.
  - A floating **Continue watching** bar on Discover and Library: one tap plays the next episode.
  - **Customizable Discover feed** (the tune button): show, hide and reorder rows, pin genre rows, and choose
    whether shows already in your library appear.
  - **Size options** (Compact, Standard, Comfy) in Settings → Appearance.
- **Show pages:**
  - A full-bleed backdrop.
  - Seasons grouped into one show, with movies and OVAs as extras.
  - Episode cards with thumbnails, titles, synopses, progress and "new" marks.
  - The next episode's air time.
  - Related shows and "more like this".
- **Artwork and metadata:**
  - Shows, covers, banners, airing schedules and recommendations come from AniList.
  - Episode titles, synopses and thumbnails come from ani.zip.
  - With your own free TMDB key (Settings → Artwork), show pages also get TMDB's sharper backdrops.
- **Light and "follow system" themes**, and optional wallpaper colours (Android 12+), in Settings → Appearance.
- **Region overrides** (Settings → Region): 12- or 24-hour clock and the date format, independent of the language.
  "Like the phone" follows Android's own 24-hour switch.
- **Cache limits** (Settings → Storage): presets or any number for kept episodes (or no limit) and for artwork.
- **New-episode notifications** (Settings → Notifications), for airing shows you're watching or planning:
  - when an episode airs, from AniList's schedule, and optionally a reminder before it airs;
  - when a stream for it meets your thresholds (lowest quality, fewest seeders, optionally only preferred release
    groups); cached debrid and direct links always count;
  - a bell on each show page (and in the schedule) mutes one show; a **Schedule** screen lists what airs over the
    next two weeks.
- **Streams from the sources you choose.** Nagare speaks the Stremio addon protocol, so any addon that serves
  `stream` resources works (Torrentio, Comet, MediaFusion, self-hosted ones…). Paste the addon's manifest URL, or
  open a `stremio://` link. Configured addon URLs work as they are, including debrid setups: cached debrid
  links play directly, without torrenting. Nagare ships with **no** sources built in.
- **Torrent streaming.** libtorrent downloads only the episode you picked, even from a whole-season batch
  torrent. The pieces around the playback position are downloaded first, so you can start right away and seek
  anywhere.
  - Tuned to fill fast lines (Gigabit included): up to 400 connections by default (1000 in Settings), fast connect
    bursts, deep request queues, and a read-ahead window that grows with the download rate (24–192 MB).
  - Peers are found sooner: every tracker is asked at once, well-known public trackers are added (can be turned
    off), the DHT routing table is kept between runs, and the session starts when you open a show page.
  - **Playback starts as soon as possible:**
    - A show page already fetches the start of the episode its play button would play (and near the end of an
      episode, the next one), so a tap starts it at once. Only the first few MB, only on unmetered networks, and
      dropped after 10 minutes if unused; it can be turned off (Settings → Torrents).
    - A torrent's metadata is kept, so opening it again (another episode of a batch, a rewatch) doesn't wait for
      peers to send it.
    - The pieces the player reads before the first frame come first, in the order it reads them: the file's first
      piece, then its end (MKV cues, MP4 index), then the rest of the start.
    - Auto-pick starts with what the fastest addons found, instead of waiting up to 20 s for a slow one; the
      sources list fills in the rest.
    - A peer that sits on a request is given up after 8 s and the blocks are asked from others, so a slow peer
      doesn't stall the piece playback waits for.
  - Playback goes through a local HTTP server, which also lets you open a stream in VLC, mpv or any other player.
  - **Per network** (Settings → Torrents → Networks & speed), Nagare records the speed streams reach and, on
    request, runs a speed test against Cloudflare's speed-test servers (about 25 MB down and 10 MB up; Cloudflare
    sees your IP address). From that and a torrent's seeders it estimates how each stream will play (a badge in the
    stream list: Smooth, May buffer, Too slow), how many seeders each quality needs, and suggests download and upload
    limits, which apply whenever that network is in use. No location permission: Wi-Fi networks are told apart by
    their router's address and DNS, mobile data by carrier.
- **Ranked streams, picked for you:** cached and direct links first, then the best quality up to your maximum
  (1080p by default), then the healthiest torrents. You can prefer release groups or dual-audio releases, or
  avoid HEVC.
  - Tapping an episode starts the best stream at once (the one you used last for it, if still listed). Hold the
    episode, the play button's sources button, or a Continue watching thumbnail to choose the source yourself.
  - If a stream loads too slowly for its bitrate, or finds no peers, the player offers the next best one; the
    sources button in the player switches any time, resuming where you were. Both can be turned off.
- **Player built for anime:** ExoPlayer with **libass**, which renders ASS/SSA subtitles with their styling,
  positioning and animation, plus an **FFmpeg** audio decoder for AC-3, E-AC-3, DTS and TrueHD. It picks your
  preferred audio and subtitle languages, resumes where you stopped, offers the next episode near the end
  (staying with the same release when possible), and supports picture-in-picture.
  - Controls that fit any window: −30/−10/−5 s and +5/+10/+30 s buttons, a seek bar with buffered range, chapter
    marks and skippable parts, and side panels that open on the right in landscape or from the bottom in portrait.
  - Audio and subtitle track choice, subtitle style (size, colour, background, edges, position), speed 0.25–3×,
    Fit / Fill / Stretch and zoom up to 400%.
  - Gestures: double tap the sides to seek 10 s, swipe sideways to seek, up and down for brightness and volume,
    pinch to zoom. Keyboards, remotes and media keys work too.
  - MKV chapters on the seek bar, in a list and as a pop-up; "Skip opening/ending" from chapters or
    [AniSkip](https://aniskip.com), or automatic skipping.
  - A button saves the current frame as a PNG in Pictures/Nagare.
  - Direct (debrid) streams are cached on disk (512 MB), so seeking back doesn't download again.
- **Background downloads** (Settings → Notifications): new episodes of shows you follow download on Wi-Fi once a
  good stream is up (optionally only while charging), so they play at once and offline. They live in the torrent
  cache, whose limit applies.
- **Progress tracking.**
  - Positions save every few seconds, and an episode counts as watched at 85% (configurable).
  - The list entry then moves forward: watching, then completed on the last episode.
  - Activity lists what to continue.
  - Everything works offline.
- **AniList sync** ([guide](docs/guides/anilist.md)).
  - Three ways to log in: AniList's login page inside the app (works whatever redirect URL the client has), the
    browser, or a pasted token.
  - Or no login at all: import any public AniList list by user name, with its progress, and optionally keep
    importing it every few hours.
  - Download your list from AniList at any time: merge, or replace the local library with an exact copy.
  - The account card shows the last sync, what's waiting, and why the last attempt failed.
  - Changes are saved locally and queued, then pushed when you're online.
  - Your AniList list is pulled every few hours and merged entry by entry. Edits made on the website or other
    devices win, unless you have unsynced local changes.
  - Logging in after watching offline merges the two lists instead of overwriting either.
  - The token is stored encrypted with a key held in the Android Keystore.

## Getting started

1. Install the APK for your device from the [Releases](../../releases) page. Only `arm64-v8a` is built, which fits nearly all
   phones (not 32-bit or x86 devices).
2. **Add a stream source:** the gear icon → Stream sources, then paste a Stremio addon manifest URL
   (`https://…/manifest.json`).
3. **Optional: connect AniList** (the gear icon → AniList). The [AniList guide](docs/guides/anilist.md) walks
   through each option:
   - **Log in with AniList** if your build includes a client ID (release builds do once the `ANILIST_CLIENT_ID`
     secret is set).
   - Otherwise, register a client at <https://anilist.co/settings/developer> (two minutes; the screen has the steps
     and copy buttons), paste its ID, and log in.
   - Or skip logging in: **Import without logging in** brings in any public list by user name.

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
| `Build Nagare.cmd` | Asks `Release or Debug? [R/d]` (Enter = release), builds that APK into `dist\` and shows its path. Then it installs the app on a phone connected over USB (with USB debugging on) and opens it; without one, it offers to send the APK over Wi-Fi. The release build is signed with your release key and updates the app from GitHub Releases; the debug app installs as a second Nagare app, next to the release one. `Build Nagare.cmd debug` (or `release`) skips the question. |
| `Rebuild Nagare (all).cmd` | Full rebuild from scratch, for when builds act up: stops Gradle and the Kotlin compiler in the background, deletes all build outputs and caches, re-checks the downloaded dependencies, then builds the debug APKs and, if the release key exists, the release APKs into `dist\`. Installs nothing. It never touches the release key, `local.properties` or your changes. |
| `Send APK to phone.cmd` | Sends the newest built APK to a phone on the same Wi-Fi: open the link it prints in the phone's browser. Without a built APK it offers to build one first. Needs [Node.js](https://nodejs.org). |
| `Publish release.cmd` | Publishes a release built on this PC; run it on `main`. It suggests the next version (a patch bump; Enter takes it, or type another) and checks everything before it changes anything: the [GitHub CLI](https://cli.github.com) (it offers `winget install GitHub.cli` and `gh auth login`), a clean `main` that is up to date with GitHub, the release key and an AniList client ID (`setx ANILIST_CLIENT_ID <id>`, or `nagare.anilistClientId=<id>` in `%USERPROFILE%\.gradle\gradle.properties`, so the APK has one built in like CI's). After you confirm, it bumps the version, rolls the changelog, commits and tags, runs the tests and builds the signed APKs; only if they pass does it push and create the GitHub Release with the APKs. If they fail, it undoes the release commit and tag. If the push or upload fails, run it again: it finishes that release instead of making a new one. The tag carries `[local-build]`, so the release workflow skips it. |

The first release build asks to create the release signing key if there is none in
`%USERPROFILE%\.android\nagare-release.jks` (with a random password saved next to it). If you have your key
elsewhere, answer no and copy it there instead. **Back up the `.jks` and its password file:** without them, installed
apps can't be updated.

Notes:
- Each `.cmd` runs the `.ps1` script it names with Windows PowerShell, and bypasses the execution policy for that
  run only.
- Build and Rebuild first get the latest commits of the checked-out branch from GitHub (fast-forward only), so you
  always build the newest version. Offline, or with local commits or changes in the way, they warn and build your
  local copy as it is; they never discard anything. Publish does the same, but stops unless `main` then matches
  GitHub's.
- The window stays open at the end so you can read the output. Set `NAGARE_NO_PAUSE=1` to turn that off.
- The release build reads the key's password from `%USERPROFILE%\.android\nagare-release.password.txt`:
  - Line 1 is the store password.
  - Line 2 is the key password, only if it differs.
  - Without the file, the build asks for the password and offers to save it.
  - The `NAGARE_*` variables below override the file.
- If Windows asks about the firewall while sending over Wi-Fi, allow Node.js on private networks.

### Linux and macOS

You need JDK 17+ (21 recommended). Each script checks its prerequisites and stops with a clear message if one is
missing. `build-debug.sh`, `build-release.sh` and `run.sh` first get the latest commits of the checked-out branch from
GitHub, like the Windows build files.

| Script | What it does |
|---|---|
| `scripts/setup-sdk.sh` | Installs the Android SDK pieces (command-line tools, platform 37.2, build tools) and writes `local.properties`. Safe to run again. |
| `scripts/build-debug.sh` | Debug APK (arm64-v8a) → `dist/` |
| `scripts/build-release.sh` | Signed, minified release APKs → `dist/`. Needs `NAGARE_KEYSTORE`, `NAGARE_KEYSTORE_PASSWORD`, `NAGARE_KEY_ALIAS` and `NAGARE_KEY_PASSWORD`. `ANILIST_CLIENT_ID` is optional. |
| `scripts/rebuild.sh` | Full rebuild from scratch: deletes all build outputs and caches, then builds debug and (with the release variables set) release APKs → `dist/`. Exits with 2 if the release build was skipped. |
| `scripts/run.sh` | Builds, installs and launches the debug app on the connected device or emulator |
| `scripts/install-release.sh` | Installs the release APK from `dist/` on the connected device |
| `scripts/send-apk.sh [apk]` | Sends the newest APK in `dist/` (or the given one) to a phone over Wi-Fi. Needs Node.js. |
| `scripts/test.sh` | All unit tests (JVM, Robolectric UI smoke test, torrent engine against a local seeder) |
| `scripts/check.sh` | What CI runs: tests, Android lint, debug build |
| `scripts/build-libtorrent4j.sh [abi ...]` | Linux only, rarely needed: rebuilds libtorrent4j's Android native libraries with thread-safe OpenSSL into `core/torrent/src/main/jniLibs` (committed; upstream's crash the fast disk engine). Run it when the libtorrent4j version changes; its tag must match. About 20-30 minutes per ABI. |
| `scripts/make-keystore.sh` | One-time: creates the release signing key and prints the GitHub secrets to set |
| `scripts/release.sh X.Y.Z` | Bumps the version, rolls changelog fragments into `CHANGELOG.md`, tags `vX.Y.Z` and pushes. GitHub Actions then builds signed APKs and publishes the release. |
| `scripts/release.sh --local X.Y.Z` | The same, but builds the signed APKs here (`build-release.sh`, with its `NAGARE_*` variables) and publishes the release with the GitHub CLI (`gh`, logged in), after the tests; needs `ANILIST_CLIENT_ID` (or `nagare.anilistClientId` in `~/.gradle/gradle.properties`); the tag is marked `[local-build]`, so the release workflow skips it. |

Signing values and `ANILIST_CLIENT_ID` can also be Gradle properties in `~/.gradle/gradle.properties`
(`nagare.keystore`, `nagare.keystorePassword`, `nagare.keyAlias`, `nagare.keyPassword`,
`nagare.anilistClientId`). Never commit them.

**Deployment:**
- CI (`.github/workflows/ci.yml`) runs `scripts/check.sh` on every push and pull request, and uploads the debug
  APKs. A Windows job runs `Build Nagare.cmd debug` and `scripts\check.ps1` with Windows PowerShell 5.1, so the
  Windows scripts stay working.
- Pushing a `v*` tag runs `.github/workflows/release.yml`, which needs these repository secrets:
  - `NAGARE_KEYSTORE_BASE64`
  - `NAGARE_KEYSTORE_PASSWORD`
  - `NAGARE_KEY_ALIAS`
  - `NAGARE_KEY_PASSWORD`
  - optionally `ANILIST_CLIENT_ID`
  Tags published with `Publish release.cmd` or `release.sh --local` carry `[local-build]` in their
  annotation; the workflow skips those, so they don't need the secrets.
- The release APKs work with Obtainium, and can be submitted to IzzyOnDroid.

## Architecture

```
app             Compose UI (Material 3), navigation, ExoPlayer + libass player, streaming foreground service
core:data       Room (library, progress, sync outbox, addons, metadata cache), DataStore settings,
                Keystore-encrypted account, repositories, AniList sync worker (WorkManager), Hilt modules
core:torrent    libtorrent4j engine: magnet → metadata → file pick → piece deadlines; loopback HTTP range server
core:sources    Stremio addon protocol client, parallel stream aggregation, ani.zip / Kitsu id mapping, TMDB artwork,
                Cloudflare speed test
core:anilist    AniList GraphQL client (catalog, details, relations, recommendations, list read/write), OAuth helper
core:model      Pure Kotlin domain: models, stream parsing/ranking, batch file selection, progress and merge rules,
                season chains, the Activity feed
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

A show page runs steps 1–4 ahead of time for the episode its play button would start (`TorrentEngine.preload`),
fetching only that file's first megabytes and its end; step 4 then takes the preloaded torrent over.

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
