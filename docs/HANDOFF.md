# Nagare notes

Lasting notes for whoever works on Nagare next: open items, decisions and why, gotchas. Modules and architecture
are in the README; per-branch notes go in [handoff/](handoff/README.md).

## Status and open items

Nothing has run on a real device yet (no device or emulator; the build machine has no KVM). Robolectric
(`AppSmokeTest`) and the desktop-JVM tests cover the logic but not these paths.

- **Untested on a device:**
  - playback: libass rendering, the FFmpeg audio renderer, PiP (including pause and auto-enter), the foreground
    service, the external-player hand-off, player generation tagging, `onNewIntent`
  - R8-minified release behaviour (keep rules are in place)
  - real start-up times, preloading, Gigabit throughput, the slow-stream prompt's timing
  - AniList: OAuth end to end (needs a registered client ID, `ANILIST_CLIENT_ID` / `nagare.anilistClientId`;
    redirect `nagare://anilist-auth`), the real login page in the WebView (captcha, cookies), the login redirect
    check, the real `MediaListCollection(userName:)` error text for private users (tests assume it contains
    "Private")
  - TMDB against the real API (MockWebServer only); season chains of real long-running shows (recap specials)
  - UI: real artwork and backdrop gradients, pager swipe feel, pull-to-refresh, floating bars over content, the
    Compact and Comfy scales, swipe-to-mark on the new `SwipeToDismissBox`, the cold-start navigation fix
  - release notifications in the background (Doze can delay WorkManager)
- **Scripts** (`scripts/run.ps1` and its `.cmd`/`.sh` entry points) haven't been run on Windows by hand; the
  `windows-scripts` CI job runs `Build Nagare.cmd debug` and `run.ps1 test` (5.1). Linux/macOS runs through pwsh
  are untested beyond CI's `setup-sdk` and `Test Nagare.sh`. The interactive parts haven't run anywhere: the Release/Debug
  prompt, phone install, the Wi-Fi send prompt, creating a missing release key, release-key password prompts, the
  winget JDK and GitHub CLI installs, and all of `Publish release.cmd` (version suggestion, resume after a failed
  push or upload).
- **Possibly flaky:** `reopening a torrent right after closing it reuses it` timed out once in a full run.
- **Interpretation to confirm:** "prompt to select another episode if loading seems slow" was read as *another
  source* (`PlayerViewModel.watchForSlowStreams`). Revisit if the owner meant something else.
- **Untested on a device, more:** dialog windows' slide animation set from their content (`DialogWindowEffect`, taken
  before the first frame?), spoiler blur and zebra stripes, the Activity scroll bar's drag feel, pacing's effect on
  Discover's first load, the schedule scrolling to the newest past release once loaded, `airedBetween` against the
  real AniList API (MockWebServer only). Android 14 leaves the player by back gesture with the system animation
  (the override works from 15).
- **No tests for:** `PlayerViewModel` (saved request, next-lookup cancel), parallel release checks, the aggregator's
  buffered-answer read, the accept-loop retry, the streaming service's external-start-vs-stale-stop and failed-start
  paths, `markSynced` and the import's `saveKeepingSync` (need a device or a Room test setup).
- **Ideas not started:** in-app debrid accounts (today via configured addon URLs), MyAnimeList and Kitsu trackers
  behind the same sync outbox, Torznab (Jackett/Prowlarr) sources, a downloads screen, subtitle delay, zoom panning,
  MP4 chapters. The AniList login WebView can't be pulled down to close (Back or its button does); a playing torrent
  shows two notifications (streaming + media), which could merge.
- **Cleanups worth a branch:** one torrent `owners` map with a sealed `Owner` type (in place of `opening`/`active`/
  `preloads`/`downloads`/`teardowns` and their `claimed` flags; `inUseHashes` leaves out `opening`); a coordinator
  `StateFlow` with `stopSelfResult(startId)` for `StreamingService`; one `configure(handle, role, file)` for every
  `TorrentEngine` hand-off; one `StreamRepository.autoPick(...)` for the four copies; let the quick stream fetch join
  the full one; `shareIn(WhileSubscribed)` for the cold `feed`/`library` flows; Activity thumbnails' N+1 episode
  queries; a cancellation-safe `attempt {}` for ~30 hand-written catch/rethrow sites (~10 bare `runCatching` in
  coroutines swallow cancellation); one shared `Call.await` and JSON helpers for `core:anilist` and `core:sources`;
  `watchForSlowStreams` polls `settings.current()` every second.

## Decisions (agreed with the owner)

- Phone only, no Android TV. Kotlin + Compose. ExoPlayer with libass, chosen over mpv. Stream sources only via
  Stremio addons, none built in. AniList as catalog and first tracker. GitHub Releases for distribution.
  GPL-3.0, required because the FFmpeg decoder is GPL.
- UI: dark theme by default (light optional); tabs Activity, Discover, Library. Chosen without the owner's answer
  (change if asked): tab bar at the bottom (setting for top), metadata from AniList and ani.zip with optional TMDB
  via the user's own key, seasons grouped into one show page.
- Auto-pick the best stream (`StreamRanker.pickBest`: last used, then best non-dead); long press to choose.
- **Left as is, on purpose:**
  - `ExistingWorkPolicy.REPLACE` for the one-time sync: cancelling a running sync is harmless (saves are idempotent,
    the op stays queued); KEEP drops edits, APPEND chains a full sync per edit.
  - targetSdk 36 (lint `OldTargetApi`): raising it changes platform behaviour and needs a device test.
  - Lint `PictureInPictureIssue`: auto-enter is enabled only while playing (`pipParams(autoEnter = isPlaying)`).
  - Lint `DiscouragedApi` (`sensorLandscape`): ignored on large screens from Android 16, which is fine.
  - Clearing a score isn't sent: nothing in the app clears one, and sending 0 could wipe a score set on the website.

## UI and player

- Own player controls that fit any window (`PlayerControlsTest`: 3 sizes). MKV chapters (own EBML parser) win over
  AniSkip for skips. "Side tabs for quick scroll" was read as side touch zones.
- Everything slides from the bottom, nothing sideways (owner): pages (`Page` in Navigation.kt; NavHost's separate
  `predictivePopEnter/ExitTransition` are set too), `SlideSheet` in place of M3's ModalBottomSheet (it shrank on a
  back gesture), `MenuSheet`/`MenuItem` in place of DropdownMenu, `SlideAlertDialog` for every new dialog.
  `DismissDrag` + `DismissBack` let swipes and back gestures follow the finger. Not done: a theme-wide
  `windowAnimationStyle` (touches activity transitions; needs a device). `CardFrame` paints its own background.
- The player never opens window-based sheets (windows bring the system bars back and show in PiP): its ⋮ is the
  in-tree More panel. Gestures (`PlayerGestures`, `swipeKind`, `GestureLabels.choices`): defaults are the old
  behaviour, close/episode swipes and hold-for-speed are opt-in; swipes act on release past 20 % of the screen.
- Ambient fill: PixelCopy 96×54 per frame, CPU blur and a 70/30 blend, no Crossfade (it pulsed).
- Settings is a LazyColumn, one item per section, in the order of `SETTINGS_LAYOUT` (SettingsSearch.kt), which the
  search and "Go to section" scroll by (`SettingsSearchTest` checks the page). A new setting's label goes there too.
  The page shows the app's AppSettings until `SettingsState.loaded`.
- Themes come from Ultraviolet's `Palettes.kt` (Slimstream's values); Nagare's pink stays the default. The old
  `dynamic_color` key only seeds the colour theme. Spoiler blur covers episode thumbnails and descriptions, not
  titles; Android < 12 can't blur, so a solid colour covers them.
- Schedule: past releases (AniList `airingSchedules`, newest first so a page cap drops the oldest) load once their
  row is scrolled into view, and the list scrolls to the newest only when they load while it's shown.

## Network

- `RequestPacer` (core:data) paces every host: AniList's API per minute (default 30), every other host per second
  (default 8), each with a ~5 s burst. Requests book slots in order and wait outside the lock; a cancelled one hands
  its slot back. Fresh HTTP-cache hits skip it; a 429 blocks the host for its Retry-After.
- Coil shares the app client without its HTTP cache (Coil has its own) and with its own OkHttp `Dispatcher` for
  "Artwork downloads at once", set live from Settings.

## Torrent engine (core:torrent)

- **Local stream server binds `127.0.0.1` explicitly.** Android's `getLoopbackAddress()` always returns `::1`,
  which made unbracketed URLs and was blocked by `network_security_config.xml` (cleartext only to `127.0.0.1` and
  `localhost`). ExoPlayer showed it as "too few peers". Player errors are logged under logcat tag `NagarePlayer`.
- **Close/reopen:** `close()` schedules a teardown after `REOPEN_GRACE_MS` (3 s); a reopen of the same hash reclaims
  the live handle or waits for removal (`torrent_removed_alert` / `_deleted_alert`, 15 s fallback). Removing with
  `delete_files` straight away corrupted reopened streams.
- **`close_redundant_connections` is off:** otherwise libtorrent drops seeds once the wanted file completes and a
  batch torrent stalls ~60 s on the next episode.
- **Don't add torrents with `DEFAULT_DONT_DOWNLOAD`:** a torrent wanting nothing counts as finished and drops seeds.
- **Hybrid v1/v2 torrents:** after metadata, `handle.infoHash()` is the truncated v2 hash, while addons give v1.
  `hashesOf(info)` gives both; readers are keyed by `handle.infoHash()`. Saved metadata
  (`filesDir/torrent-metadata/`, max 300) is written with `allow_missing_piece_layer`, and re-added params need
  `setInfo_hashes(ti.info_hashes())`, or libtorrent reports "mismatching info-hash". Tests seed hybrid torrents
  and open them by v1 hash, as addons do (`seedBatch(v1Only = true)` for v1).
- **Preload:** the next-up episode (first 8 MB + last 1 MB) from the show page and near an episode's end; at most 2,
  10-minute TTL, unmetered networks only, setting `TorrentSettings.preload`. `open()` claims a preload under
  `claimLock`; concurrent adds of one hash share a metadata waiter (`joinOrAdd`). Each preload costs one
  stream-list request per show page (cached 10 min).
- Background downloads (`DownloadWorker`) yield to any stream and are claimed by `open()`. The streaming service's
  `stop()` only sets `stopWanted` while a `startForegroundService` is undelivered (stopping then crashes the app);
  it stops itself once the counted starts arrive.
- Reads: the first read isn't a seek (keeps start-up deadlines); a jump lowers the old window; a waiting read asks
  every 400 ms, outside the lock, whether the player hung up (`clientGone`).
- **Tuning** lives in `Swarm.kt` (trackers, DHT bootstrap, read-ahead, startup pieces, "looks slow" rule) and is
  unit-tested. `StreamAggregator` stops waiting for slow addons 2.5 s after the first non-empty answer; a partial
  result never replaces a complete cached one.

## AniList and sync (core:anilist, core:data)

- Login looked impossible because builds had no client ID, errors were invisible, and debug and release both claim
  `nagare://anilist-auth`. Now: in-app WebView login (catches any redirect URL), browser login, token paste, and
  import/follow by user name without login. Tokens are checked with `viewer(token)` before saving. External
  `nagare://` logins must follow a login started in the last 30 minutes. User guide: `docs/guides/anilist.md`.
- Never-synced entries merge by progress, even with a pending local edit; a pending DELETE isn't undone by a pull.
  Per-entry rejections (status < 500) are dropped after `MAX_ATTEMPTS = 5`; a DELETE getting 404 counts as done.
- `SaveMediaListEntry` takes `scoreRaw` (out of 100); `score` is read in the user's format.
- `ProgressRules.watchedUpTo` / `inProgress` are the one rule for "how far watched"; a rewatch counts only the
  list's progress.
- `Call.await(read)` reads the body inside OkHttp's callback; reading on the caller's dispatcher put HTTP/1.1 body
  reads on Main (`NetworkOnMainThreadException` on a device, not caught by Robolectric).
- SQLite before 3.32 (API 26–30) allows 999 variables: `CatalogRepository.cache` reads in chunks of 500.
- Release alerts: the first run records each show without alerting, so enabling it doesn't announce a backlog.
- A running sync is never replaced; requests during one add a single follow-up (`SyncScheduler` counts overlapping
  syncs). The pull merges in one transaction; local saves keep the row's sync columns (`LibraryDao.saveKeepingSync`).
  The REPLACE download and the list import each write in one transaction.
- `AniListClient.byIds` fetches pages of 50, at most 4 at a time (AniList's burst limit). Settings push torrent
  settings to the engine only when `TorrentSettings` changed, and trim the cache only when its limit went down.

## Gotchas

- **libtorrent4j:** never keep handles or `InfoHash.getV1()` from alerts; they point into freed alert memory
  (SIGSEGV, garbage). Look the handle up from the session and use `getBest()`.
- **Media3 is pinned to 1.8.0** for ass-media 0.5.1 and `org.jellyfin.media3:media3-ffmpeg-decoder:1.8.0+1`
  (ass-media 0.6.0-beta01 targets Media3 1.11). **`compileSdk` 37.2** because current AndroidX needs it.
- **`URLEncoder.encode(String, Charset)` is API 33;** use the `"UTF-8"` overload (lint doesn't scan JVM modules).
- **Tests run on the desktop JVM,** which doesn't reproduce Android's `java.net` differences (`getLoopbackAddress()`,
  `anyLocalAddress()`). AGP strips the `.so` from the libtorrent4j-linux jar, so the torrent module extracts it and
  passes `-Dlibtorrent4j.jni.path`. Desktop jars exist for Windows x64, Linux x64 and macOS arm64 (none for Linux
  arm64). libtorrent and Robolectric can't share a test JVM (SIGSEGV): keep libtorrent tests in `core:torrent`.
- **App tests run offline:** `OfflineNetworkModule` fails every request and `AppSmokeTest` uses Coil's
  `FakeImageLoaderEngine`. Real image decoding under Robolectric aborts the JVM on CI ("Using JNIEnv in the wrong
  thread", SIGABRT). For other test-JVM crashes, pass `-PnagareTestJvmArgs="-Xcheck:jni ..."`.
- **UI tests:** lazy lists only compose what's on screen, so assert after `scrollTo(...)`; `performScrollToNode`
  works only on lazy lists (Settings is one too). `HorizontalPager` composes the neighbour page, so
  assert a swipe on the selected chip. `AppSmokeTest` saves `failure.png` on failure; its screenshots go to
  `docs/screenshots`.
- **Discover anchoring:** a lazy list skips zero-height items when choosing its scroll anchor, so keep stable,
  non-empty slots at the top (the hero shows a placeholder while rows load).
- **Lint crashes on `AppSmokeTest.kt` if `coil3.annotation.DelicateCoilApi` is imported;** name it in full in
  `@OptIn`. Cached lint hides this, and `./gradlew -q` hides Kotlin warnings: check with `--rerun-tasks`, no `-q`.
- Kotlin can't smart-cast a property from another module (`e.status`): bind it to a local. In `PlayerActivity`,
  `OptIn` is `androidx.annotation.OptIn`; Material 3 opt-ins need `@kotlin.OptIn(...)`.
- **Maven Central rate-limits big Robolectric jars (429).** A session-only `gradle -I <script>` putting
  `https://maven-central.storage-download.googleapis.com/maven2/` first works; name it (`gcsMirror`) and move it
  with `repos.remove(r); repos.add(0, r)`, since `repos.maven {}` already appends it.
- **Scripts:** one runner, `scripts/run.ps1 <command>`, kept Windows PowerShell 5.1-compatible (no `??`, ternary or
  `$IsWindows`; use `$OnWindows`). `.cmd` files run it via `pwsh` (else `powershell`) `-ExecutionPolicy Bypass` and
  pause unless `CI` or `NAGARE_NO_PAUSE` is set; `.sh` files `exec pwsh`. Build commands first pull the
  checked-out branch (ff-only; failures warn and go on; guard `NAGARE_PULLED`; `.cmd` files re-run themselves after
  pulling, `.ps1` only when HEAD moved); the Wi-Fi sender is
  `scripts/serve-apk.js`. Call native programs through `Invoke-Native`: PowerShell 5.1
  with `$ErrorActionPreference = 'Stop'` makes their stderr fatal, and `&` ignores exit codes. SDK setup prefers the
  new `android` CLI; a pinned classic sdkmanager is the last resort.
- **Line endings:** `.bat`, `.cmd` and `.ps1` are CRLF on checkout, so the index must hold LF. Check with
  `git ls-files --eol | grep i/crlf` (expect nothing).
