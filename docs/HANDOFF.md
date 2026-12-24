# Nagare notes

Lasting notes for whoever works on Nagare next: open items, decisions and why, gotchas. Modules and architecture
are in the README; per-branch notes go in [handoff/](handoff/README.md).

## Status and open items

The owner uses the releases on a phone, but these paths haven't been checked there on purpose, and the build machine
has no device or emulator. Robolectric (`AppSmokeTest`) and the desktop-JVM tests cover the logic only.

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
- **Scripts** (`scripts/run.ps1` and its `.cmd`/`.sh` entry points) haven't been run on Windows by hand. The
  `windows-scripts` CI job (`Build Nagare.cmd debug`, 5.1 `run.ps1 test`) and the `check` job's pwsh parse check of
  `run.ps1` describe the workflow, not a result: GitHub Actions hasn't run since 2026-11-26 and is now disabled, so
  `run.ps1` has never been parsed or run by CI. Linux/macOS runs through pwsh are untested. The interactive parts haven't run anywhere: the Release/Debug
  prompt, phone install, the Wi-Fi send prompt, creating a missing release key, release-key password prompts, the
  winget JDK and GitHub CLI installs, and all of `Publish release.cmd` (version suggestion, resume after a failed
  push or upload).
- **Possibly flaky:** `streams with the threaded disk engine, which maps no file into memory` read zeros once in 6 runs of
  core:torrent's tests on Linux (2026-12-10), and one of those runs' test JVM died of SIGSEGV; the desktop tests
  use upstream libtorrent4j, whose OpenSSL isn't thread-safe (see `TorrentSettings.threadedDiskIo`).
- **Native libraries rebuilt (2026-12-23 and 24), untested on a device:** libtorrent4j has OpenSSL 3.5.10, `libass.so` is
  the app's own build (see Gotchas), and so is `libffmpegJNI.so` (FFmpeg 8.1.4, all four ABIs), in place of the one in
  Jellyfin's AAR. To check on a phone: a torrent starts, AC-3, E-AC-3, DTS and TrueHD play, and styled subtitles show.
  To update: the version pins in `scripts/build-libtorrent4j.sh` and
  `scripts/build-ffmpeg-decoder.sh`, then run them on Linux for all four ABIs. They need dl.google.com (NDK), which the
  project's "Default" cloud environment allows.
- **Interpretation to confirm:** "prompt to select another episode if loading seems slow" was read as *another
  source* (`PlayerViewModel.watchForSlowStreams`). Revisit if the owner meant something else.
- **Untested on a device (2026-12-14):** the stream recovery paths (re-prepare, reconnect), the downloads' busy wait,
  track memory, the sleep timer's fade, subtitle files with libass overlay rendering, pan, the Continue widget's
  periodic refresh.
- **Untested on a device (2026-12-13):** subtitle delay (libass overlay and cues), the shared streaming/media
  notification ID, launcher shortcuts and the Continue watching widget, show-page downloads and the Downloads
  screen.
- **Untested on a device, more:** dialog windows' slide animation set from their content (`DialogWindowEffect`, taken
  before the first frame?), spoiler blur and zebra stripes, the Activity scroll bar's drag feel, pacing's effect on
  Discover's first load, the schedule scrolling to the newest past release once loaded, `airedBetween` against the
  real AniList API (MockWebServer only). Android 14 leaves the player by back gesture with the system animation
  (the override works from 15). The launcher icon returning to the player (`singleTop`), `PinningCacheEvictor` under
  real playback, the player lock's touch handling over the video, tooltips' long press next to the player's
  touch-and-hold gesture.
- **Background kill:** a paused direct stream in the background has no foreground service (the media notification's
  service leaves the foreground when paused), so Android may kill the process; the player then restores its saved
  request and, with the pinned cache, resumes from disk.
- **No tests for:** `PlayerViewModel` (saved request, next-lookup cancel), parallel release checks, the aggregator's
  buffered-answer read, the accept-loop retry, the streaming service's external-start-vs-stale-stop and failed-start
  paths, `markSynced` and the import's `saveKeepingSync`, `ActivityRepository.pastAirings`, the Continue watching cap
  (inline in ActivityScreen) (need a device or a Room test setup).
- **Ideas not started:** in-app debrid accounts (today via configured addon URLs), MyAnimeList and Kitsu trackers
  behind the same sync outbox, Torznab (Jackett/Prowlarr) sources, an in-app update check, zoom panning, MP4
  chapters. The AniList login WebView can't be pulled down to close (Back or its button does).
- **Cleanups worth a branch:** a coordinator `StateFlow` with `stopSelfResult(startId)` for `StreamingService`; one
  `configure(handle, role, file)` for every `TorrentEngine` hand-off (needs the Linux torrent tests); two rate
  formatters with different units (`NetworkSpeed.formatRate` decimal, the app's `formatRate` binary; unifying changes
  the numbers shown). Looked at and left (2026-12-13): `shareIn` for `LibraryRepository.library` (only the Library tab
  collects it), the quick stream fetch joining a full one (a full one already serves a quick one). A `stateIn` for
  `SettingsRepository.settings` must keep `current()` reading DataStore (`SettingsRepositoryTest`).

## Decisions (agreed with the owner)

- Phone only, no Android TV. Kotlin + Compose. ExoPlayer with libass, chosen over mpv. Stream sources only via
  Stremio addons, none built in. AniList as catalog and first tracker. GitHub Releases for distribution.
  GPL, version 3 or later (the owner's choice, 2026-12-24); GPL is required because the FFmpeg decoder is GPL-3.0.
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
- `MainActivity` is `singleTop`, not `singleTask`: `singleTask` cleared the player when the launcher icon was tapped
  after going home. Side effect: a release notification or `stremio://` link opened while the player is up opens the
  start screen over it (Back returns to the player).
- A failed or cancelled `open()` deletes only data that open alone fetched: files stay when the directory already
  held data, the torrent was a background download, or Keep files is on.
- Info hashes must be 40 hex chars (`StreamSource.isInfoHash`): other addon streams are skipped (base32 isn't
  converted) and the engine refuses them.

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
- Direct (HTTP) streams go through `MediaCache`, whose `PinningCacheEvictor` never evicts the playing episode's URL;
  after a process death the saved concrete request is restored, so the player skips the stream search.
- Player lock (`PlayerChrome.locked` → `LockedOverlay`, eats every touch and key but volume) and keep screen on
  (`AppSettings.keepScreenOn`) are in the player's menu (the lock pinned in the top bar). Icon-only buttons show
  their name on a long press (`ui/components/Hint`, a `TooltipBox`).
- `AmbientFrames.capture` blurs on `Dispatchers.Default` under a `Mutex` (a cancelled capture shared its arrays with
  the next); the bitmaps stay on the main thread, where `release()` recycles them.
- `SettingsSearchTest` reads `item(key = …)` from SettingsScreen.kt's source: keys must stay string literals.
- Title search: `TitleQuery` (core:model, `TitleMatchTest`) scores romaji/English/native together (exact > prefix >
  word > anywhere > words in any order > acronym > typo); `MIN_SCORE` is the cut. Discover shows
  `CatalogRepository.searchLocal` (every cached `anime` row) first, then AniList's answer merged and re-ranked by
  `rankByTitle` (AniList-only hits, e.g. synonyms, follow in AniList's order); answers are cached 10 min per query.
  Library search (`LibraryViewModel.query`, header field on the Library tab) never touches the network.
- **Track memory** (`TrackMemory`, `ShowPlaybackStore` → `filesDir/show-playback.json`, 500 shows): only picks made
  in the tracks panel are saved, never automatic ones or a loaded file. `TrackMemory.match` compares normalized
  language, then kind (main/signs/commentary), then label; anything ambiguous keeps ExoPlayer's pick. Applied once
  per media generation (`PlayerActivity.applyRemembered`). The subtitle delay is saved per release
  (`PlayerViewModel.releaseOf`: release group, else info hash; 8 per show); a direct link with no group keeps it
  only while the player is open.
- **Sleep timer** (`SleepTimer`, `Panel.SLEEP`): timed on `lifecycleScope`, fading `player.volume` over the last
  10 s; end of episode is `onEnded(autoNext = false)`. **Subtitle files:** `OpenDocument("*/*")`, MIME from the
  extension, added as a `SubtitleConfiguration` (`PlayerTracks.EXTERNAL_ID`) by re-setting the media item at its
  position. **Pan:** `PlayerActions.pan`, clamped by `panLimits`.
- **Stats** (`ActivityRepository.stats`, every `episode_progress` row): marked-watched episodes without a duration
  count as episodes, not time. **Widget:** `ContinueRefreshWorker`, periodic 3 h (KEEP, from `NagareApp`). **Schedule**
  opens on today (`ScheduleState.today`, aired, "Now", later); `today = null` keeps the old layout for older tests.
- **Stream hiccups** (PR 74): Media3's default gave up on a failed load after 3 retries in ~3 s, so short hiccups
  stopped playback and Retry played on. `StreamLoadErrorPolicy`/`LoadRetry`: once the media has played, 10 quiet
  retries (~30 s, reset on progress; a 4xx refusal 3); before that, Media3's default. `PlaybackRecovery`
  (`PlayerActivity.recover`): a recoverable error is prepared again in place (3 a minute), then the stream reopened
  (`PlayerViewModel.reconnect`, "Reconnecting…", once per 5 min), then shown. A reconnect keeps pause and a loaded
  subtitle file (`MediaToPlay.reconnected`) and never cancels a next-episode lookup. Debug mode logs each error's
  cause chain and every load retry.

## Network

- `RequestPacer` (core:data) paces every host: AniList's API per minute (default 30), every other host per second
  (default 8), each with a ~5 s burst. Requests book slots in order and wait outside the lock; a cancelled one hands
  its slot back (waiters poll `Call.isCanceled()` every 100 ms). Fresh HTTP-cache hits skip it, found by an
  `only-if-cached` probe for GETs; a 429 blocks the host for its Retry-After. Requests tagged background
  (`core:net` `background {}` → `RequestPriority` tag: the workers, sync, the Activity tab's automatic refresh) wait
  until the host has room, leaving up to 2 burst slots free for the user's requests, and queue normally after 20 s.
- `AniListClient` reads anyone may make go through `read()`: identical reads in flight share one request (cancelled
  once every caller leaves) and are kept in memory (browse rows and search 10 min, airings 10 min, recommendations
  30 min, genres a day). Discover's rows, pinned genre rows and the genre list come in one aliased request (`feed`),
  and library refreshes (`byIds`) put up to 4 pages of 50 in one request; if AniList refuses either (a 4xx), the
  client falls back to separate requests for the rest of the run. `CatalogRepository.refreshAll` skips shows
  refreshed in the last 5 min unless forced (Activity's pull to refresh). AniList's documented limit is 90/min, 30
  while degraded, and the headers don't show the degraded state, so the default stays 30.
- Coil shares the app client without its HTTP cache (Coil has its own) and with its own OkHttp `Dispatcher` for
  "Artwork downloads at once", set live from Settings. It holds a slot only until the headers arrive, so bodies
  stream in parallel and cached artwork never waits. Shared HTTP helpers (`Call.await`, `HttpException`,
  `USER_AGENT`, lenient JSON readers) live in `core:net`.

## Torrent engine (core:torrent)

- **Local stream server binds `127.0.0.1` explicitly.** Android's `getLoopbackAddress()` always returns `::1`,
  which made unbracketed URLs and was blocked by `network_security_config.xml` (then cleartext only to `127.0.0.1` and
  `localhost`; now allowed everywhere for home-network addons). ExoPlayer showed it as "too few peers". Player errors are logged under logcat tag `NagarePlayer`.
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
- **Ownership:** one `owners` map (guarded by `claimLock`) with a sealed `Owner` (`Opening`, `Streaming`, `Preload`,
  `Download`, `Teardown`). `claim` returns the displaced owner, which from then on sees it no longer owns the
  torrent; `active` and `inUseHashes` derive from the map.
- **Preload:** the next-up episode (first 8 MB + last 1 MB) from the show page and near an episode's end; at most 2,
  10-minute TTL, unmetered networks only, setting `TorrentSettings.preload`. `open()` and `download()` claim a
  preload under `claimLock` and join its add (concurrent adds of one hash share a metadata waiter, `joinOrAdd`)
  rather than cancel it. Another file of the torrent that's streaming is never preloaded: its pieces went to the
  part file while the file was skipped. Each preload costs one stream-list request per show page (cached 10 min).
- **Side readers** (chapter reads) send `LocalStreamServer.PASSIVE_HEADER` (`X-Nagare-Passive`) and read through
  `RangeSource.peek`: the `PieceReader` neither moves its read position nor re-prioritizes. After a file completes,
  the stats loop still re-reads `fileProgress` every 10 s, so lost pieces are noticed.
- Background downloads (`DownloadWorker`) yield to any stream and are claimed by `open()`. The streaming service's
  `stop()` only sets `stopWanted` while a `startForegroundService` is undelivered (stopping then crashes the app);
  it stops itself once the counted starts arrive.
- A read of a piece that's in but past the file's end (not flushed yet) reads again for up to 5 s
  (`PieceReader.readFile`) rather than end the response mid-file.
- `DownloadWorker` with a busy torrent (another episode of a batch downloading, or streaming) queues itself again
  (`requeue`: appended to its own unique work, 1 min initial delay) and succeeds, instead of `Result.retry()`, whose
  15-minute doubling backoff spread a batch's episodes hours apart and counted towards `MAX_ATTEMPTS`.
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
  A SAVE refused (4xx) `MAX_ATTEMPTS = 5` times becomes a `REJECTED` tombstone row (skipped by push, not counted as
  pending; a later edit replaces it), and in a pull AniList's entry wins over it. Outages (5xx, no status,
  IOException) only record `lastError`. A DELETE getting 404 counts as done. `savePlayback` runs under a mutex and
  drops a save older than the row.
- A change kept off AniList leaves one still waiting in the outbox: the row gets `thenLocal` and a copy of the entry to
  send (`waiting`), and becomes `LOCAL` once that's sent, refused for good or moot (database version 4).
- `SaveMediaListEntry` takes `scoreRaw` (out of 100); `score` is read in the user's format.
- `ProgressRules.watchedUpTo` / `inProgress` are the one rule for "how far watched"; a rewatch counts only the
  list's progress. `StreamRepository.autoPick` is the one auto-play pick. `attempt {}` (core/model `Attempt.kt`) is
  `runCatching` that rethrows cancellation: use it in coroutines instead of a bare `runCatching`.
- `Call.await(read)` reads the body inside OkHttp's callback; reading on the caller's dispatcher put HTTP/1.1 body
  reads on Main (`NetworkOnMainThreadException` on a device, not caught by Robolectric).
- SQLite before 3.32 (API 26–30) allows 999 variables: `AnimeDao.getAll` reads in chunks of 500,
  `EpisodeDao.thumbnails` in chunks of 400 shows (ids plus episode numbers).
- `AnimeDao.cache` reads and writes in one transaction, so `updateMapping`/`updateArt` running meanwhile (the show
  page fetches details and, for a cached show, episode metadata at once) aren't overwritten with stale values.
- `ActivityRepository.feed` is shared (`shareIn` on the app scope, replay dropped when unsubscribed): the Continue
  bar, Activity and Schedule used to each re-run the library join and 1,000-row history query on every progress save.
  `SeasonChain.build` walks prequels and sequels concurrently (core:model depends on kotlinx-coroutines-core).
- Release alerts: the first run records each show without alerting, so enabling it doesn't announce a backlog.
- A running sync is never replaced; requests during one add a single follow-up (`SyncScheduler` counts overlapping
  syncs). The pull merges in one transaction; local saves keep the row's sync columns (`LibraryDao.saveKeepingSync`).
  The REPLACE download and the list import each write in one transaction.
- **What may delete from the library in a sync:** only a show missing from a *whole* answer (`AnimeList.whole`, and not in
  `unread`), and not when many go at once (`SyncMerge.looksLikeLoss`): then they stay, with `SyncStatus.notice`, until the
  user replaces the library or logs in again. A REPLACE makes a `SafetyCopy` first, and does nothing without one.
- **`everSynced` is only true for the account and list of the last sync.** Whatever brings a library in from elsewhere (a
  restore, an undo, an automatic copy, a login with no record of the last account) must forget it
  (`LibraryDao.forgetRemote` and `SyncDao.forgetRemote`), or the next sync deletes what AniList doesn't have.
- Backups are checked by opening them as the next start would (`DatabaseFiles.prepareRestore`, `BackupManager.checkStores`):
  one Nagare can't start with would close it at every start, before any way to undo. New backed-up stores belong there.
- `AniListClient.byIds` fetches pages of 50, at most 4 at a time (AniList's burst limit). Settings push torrent
  settings to the engine only when `TorrentSettings` changed, and trim the cache only when its limit went down.

## Gotchas

- **libtorrent4j:** never keep handles or `InfoHash.getV1()` from alerts; they point into freed alert memory
  (SIGSEGV, garbage). Look the handle up from the session and use `getBest()`.
- **Wanting a file libtorrent skipped so far** goes through `TorrentEngine.wantFiles`, never `prioritizeFiles` itself: a
  half-fetched piece at the end of the part file made that fail, and the stream read zeros.
- **Media3 is pinned to 1.8.0** for ass-media 0.5.1 and `org.jellyfin.media3:media3-ffmpeg-decoder:1.8.0+1`
  (ass-media 0.6.0-rc01 targets Media3 1.11). **`compileSdk` 37.2** because current AndroidX needs it.
- **`libass.so` isn't ass-media's own:** `scripts/build-libass.sh` builds libass 0.17.5 with FreeType 2.15.0 into
  `app/src/main/jniLibs`, in place of ass-media 0.5.1's libass 0.17.4 (CVE-2026-61627) and FreeType 2.14.3 (heap overflows
  through a font's own hinting programs, which run on fonts embedded in a video; no ass-kt release has the fix yet). The
  build warns about the two copies and takes the app's; a later Android Gradle Plugin may refuse. Go back to ass-media's
  once it brings both versions or newer.
- **MainActivity is exported, so its intent can be any app's:** `onCreate` strips it after reading it; anything new read
  from an intent goes through `handleIntent`.
- **Updating Gradle:** the wrapper checks `distributionSha256Sum`, so change it together with the version
  (`gradlew wrapper --gradle-version X --gradle-distribution-sha256-sum …`; sums: gradle.org/release-checksums).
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
  with `repos.remove(r); repos.add(0, r)`, since `repos.maven {}` already appends it. Put it first in project repos
  too (in `afterEvaluate`, only where a project has repos: buildSrc declares `mavenCentral()`), add
  `gradlePluginPortal()` to `pluginManagement` only where the mirror is its only repo (buildSrc), never ahead of
  `google()` (the portal redirects to Central and its 429 stops resolution), and set `robolectric.dependency.repo.url`
  to the mirror on Test tasks. A fresh cloud container has no Android SDK: `run.ps1 setup-sdk` first.
- **Scripts:** one runner, `scripts/run.ps1 <command>`, kept Windows PowerShell 5.1-compatible (no `??`, ternary or
  `$IsWindows`; use `$OnWindows`). `.cmd` files run it via `pwsh` (else `powershell`) `-ExecutionPolicy Bypass` and
  pause unless `CI` or `NAGARE_NO_PAUSE` is set; `.sh` files `exec pwsh`. Build commands first pull the
  checked-out branch (ff-only; failures warn and go on; guard `NAGARE_PULLED`; `.cmd` files re-run themselves after
  pulling, `.ps1` only when HEAD moved); the Wi-Fi sender is
  `scripts/serve-apk.js`. Call native programs through `Invoke-Native`: PowerShell 5.1
  with `$ErrorActionPreference = 'Stop'` makes their stderr fatal, and `&` ignores exit codes. SDK setup prefers the
  new `android` CLI; a pinned classic sdkmanager is the last resort. `publish` suggests gradle.properties' version
  when it is newer than every tag, else a patch bump of the newest tag; a failed release step restores
  gradle.properties, CHANGELOG.md and changelog.d from HEAD (`Invoke-ReleaseStep`).
- **Line endings:** `.bat`, `.cmd` and `.ps1` are CRLF on checkout, so the index must hold LF. Check with
  `git ls-files --eol | grep i/crlf` (expect nothing).
