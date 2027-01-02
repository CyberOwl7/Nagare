# Nagare notes

Lasting notes for whoever works on Nagare next: open items, decisions and why, gotchas. Modules and architecture
are in the README; per-branch notes go in [handoff/](handoff/README.md).

## Status and open items

The owner uses the releases on a phone, but nothing below has been checked there on purpose. Robolectric, the desktop-JVM
tests and rendered screens cover the logic and the layout only.

- **Try first on a phone (new since 0.7.25):**
  - the AniList login: logged out of AniList (log in, then Approve), logged in already, and Decline. "This login didn't
    come from AniList's approval page" on a normal login means the page order differs from what `AniListLoginPages`
    expects. Then a sync.
  - the rebuilt native libraries: a torrent starts; AC-3, E-AC-3, DTS and TrueHD play; styled subtitles show in every ASS
    mode, also with fonts embedded in the video
  - Settings → Backup and history → Automatic copies and the restart after it, a backup to Google Drive (it's read back
    now), the damaged-database dialogs, the login keyset's fallback (Robolectric has no Android Keystore)
  - the media notification, lock screen and Bluetooth buttons (`PlaybackService` is no longer exported)
  - the source setup page on a first launch: its file pickers, and the notification permission dialog over it
  - debrid links: the remembered redirect and the next episode's preload (never tried with a real account), and that a
    "being downloaded" clip ends in an error offering the other streams, not in a watched episode
  - an episode turning completed in the player: the seek bar's colour, and the mark reaching AniList
- **Other paths untested on a device:**
  - playback: PiP (pause, auto-enter, seek step), the external-player hand-off, `onNewIntent`, audio focus, unplugging
    headphones, the screen off (wake mode), background audio (progress, the next episode starting, its failure message),
    stream recovery, the sleep timer's fade, track memory, pan, the player lock, swipeable prompts, volume boost and
    night mode (5.1 tracks with the FFmpeg decoder)
  - subtitles: the delay, a file loaded in libass overlay mode, lines already showing after a seek
    (`MkvSubtitleCatchUp`), a faithful translation swapped in while playing (by hand and by the setting)
  - torrents: a peer on the home network found over Wi-Fi, and after switching from mobile data to Wi-Fi mid-session;
    whole next-episode preloads (metered switch, disk check), the downloads' busy wait, stall and disk-space
    failures, the shared streaming/media notification ID (with the media notification turned off mid-stream, a stale one
    may stay until the stream stops), `PinningCacheEvictor`
  - launcher shortcuts, both widgets and their refresh, release notifications in the background (Doze can delay WorkManager)
  - UI: real artwork, animations (`DialogWindowEffect`: set before the first frame?), pager and swipe feel, tooltips' long
    press next to the player's touch-and-hold, the Activity scroll bar. Android 14 leaves the player by back gesture with
    the system animation (the override works from 15).
  - R8-minified release behaviour, start-up and frame times, battery, Gigabit throughput
  - live services: AniList's real error text for private users (tests assume it contains "Private"), the combined queries
    (`feed`, `byIds`) and `airedBetween`; TMDB; season chains of real long-running shows
- **AniList's `state`:** its docs don't mention it, so it isn't known whether a login gets it back. If a real one does,
  require it, in the browser login too: there, a link without a `state` is still taken for 30 minutes.
- **Scripts:** GitHub Actions hasn't run since 2026-11-26 and is disabled, so releases are built and published from the
  owner's Windows PC. That PC has Windows PowerShell 5.1 only; Linux/macOS runs through pwsh are untested, as are most
  interactive parts (phone install, Wi-Fi send, creating a missing release key, the winget installs, resuming a failed
  release).
- **Tests that fail only on Windows:** a file that's still open can't be deleted or renamed over there. Code that deletes or
  renames files needs `gradlew.bat test --continue` on Windows before a release, or `publish` stops on it.
- **Torrent tests that failed now and then** had three causes, all fixed: libtorrent replacing the JVM's signal handler
  (see Gotchas), a half-fetched piece in the part file (`TorrentEngine.wantFiles`) and pieces read before they were written
  (`unwrittenPieces`). Look for a real bug before calling one flaky.
- **Native library updates:** the version pins are in `scripts/build-libtorrent4j.sh`, `scripts/build-ffmpeg-decoder.sh` and
  `scripts/build-libass.sh`; run them on Linux for all four ABIs (they need dl.google.com for the NDK), then update
  `THIRD-PARTY-NOTICES.txt`. Next: OpenSSL 3.5.11 (2026-12-22) with the next libtorrent4j rebuild; its two low-severity
  fixes aren't reachable in Nagare.
- **Native function names:** the build scripts pass `libtorrent4j.so` and `libass.so` through `scripts/strip-native.sh`, which
  keeps the function names compressed (`.gnu_debugdata`) for Android's crash reports. An ordinary symbol table made the APK 8 MB
  bigger. To read a library's names: `llvm-objcopy --dump-section .gnu_debugdata=names.xz lib.so /dev/null`, unpack, `llvm-nm`.
- **Media3 upgrade:** wait for a stable ass-media 0.6.0 and a matching Jellyfin decoder (on 2026-12-16: 0.6.0-rc01 and
  1.9.0+1). Then check `CatchUpMatroskaExtractor` (relies on 1.8.0's `MatroskaExtractor` hooks) and that
  `PlayerActivity.buildPlayer` still does the steps of ass-media's `buildWithAssSupport`. Media3 1.8 can't read
  zlib-compressed subtitle tracks at all.
- **Raising `targetSdk` to 37:** Android 17 then blocks the local network until the user allows `ACCESS_LOCAL_NETWORK` (a
  runtime permission): home-network addons and torrent peers there need it. At 36 it's granted along with `INTERNET`.
- **Interpretation to confirm:** "prompt to select another episode if loading seems slow" was read as *another
  source* (`PlayerViewModel.watchForSlowStreams`). Revisit if the owner meant something else.
- **Known limits, accepted:**
  - An episode that really is under a quarter of its usual length has to be marked as watched by hand, and episodes
    counted wrongly before 0.7.28 stay marked.
  - A paused direct stream in the background has no foreground service, so Android may kill the process; the player
    then restores its saved request and resumes from the pinned cache.
  - With a positive subtitle delay, a line that starts less than the delay before a seek target may not show: Media3 drops
    text samples before the target. A real fix re-times samples at extraction; worth it only if someone notices.
  - Turning on a video's subtitles mid-line shows that line only if it was loaded.
  - An edit made offline wins over a newer one from another device: one show's progress or status.
  - Backups leave out each show's track choices.
  - The torrent session stays up while idle. "All shows" fetches its pages one after another (combining them needs a live
    check of AniList's complexity limit).
  - `PlaybackService` accepts any `MediaController` (normal for media apps).
- **No tests for:** `PlayerViewModel` beyond completion (`PlayerViewModelCompletionTest` builds it from the Hilt test
  graph: start there for more), the recovery paths inside `PlayerActivity`, `DownloadWorker.doWork` beyond
  waiting, `ContinueLauncher` and `ContinueRefreshWorker`, the aggregator's buffered-answer read, the
  accept-loop retry, the streaming service's external-start-vs-stale-stop and failed-start paths,
  `ActivityRepository.pastAirings`, the Continue watching cap (inline in ActivityScreen).
- **Ideas not started:** in-app debrid accounts (today via configured addon URLs), MyAnimeList and Kitsu trackers
  behind the same sync outbox, Torznab (Jackett/Prowlarr) sources, casting, a search history, translations (all text is
  inline English), zoom panning, MP4 chapters, fetching a batch's next episode from the playing stream itself (rewrites
  file priorities in the stats loop; needs a device), a measured baseline profile (`baseline-prof.txt` is written by hand).
  The AniList login WebView can't be pulled down to close (Back or its button does).
- **Cleanups worth a branch:** a coordinator `StateFlow` with `stopSelfResult(startId)` for `StreamingService`
  (needs a phone); two rate formatters with different units (`NetworkSpeed.formatRate` decimal, the app's `formatRate` binary; unifying changes
  the numbers shown). Looked at and left (2026-12-13): `shareIn` for `LibraryRepository.library` (only the Library tab
  collects it), the quick stream fetch joining a full one (a full one already serves a quick one);
  2026-12-31: one `configure(handle, role, file)` for every `TorrentEngine` hand-off (they differ in nearly every step). A `stateIn` for
  `SettingsRepository.settings` must keep `current()` reading DataStore (`SettingsRepositoryTest`).

## Decisions (agreed with the owner)

- Phone only, no Android TV. Kotlin + Compose. ExoPlayer with libass, chosen over mpv. Stream sources only via Stremio
  addons, none built in, and none named, linked or recommended in the app or README. AniList as catalog and first
  tracker. GitHub Releases for distribution. GPL, version 3 or later, "Copyright (C) 2026 CyberOwl7" (the owner's
  choice, 2026-12-24); GPL is required because the FFmpeg decoder is GPL-3.0.
- Licences: `THIRD-PARTY-NOTICES.txt` and `LICENSE` go into the APK (`licenceAssets`, shown by `LicencesSheet`). A new
  dependency or native library version needs a look at that file. TMDB's terms want their "not endorsed" sentence in the
  app. Nyaa's tracker stays out of `Swarm.PUBLIC_TRACKERS` (owner); one that comes with a torrent is still used.
- UI: dark theme by default (light optional); tabs Activity, Discover, Library. Chosen without the owner's answer
  (change if asked): tab bar at the bottom (setting for top), metadata from AniList and ani.zip with optional TMDB
  via the user's own key, seasons grouped into one show page.
- Auto-pick the best stream (`StreamRanker.pickBest`: last used, then best non-dead); long press to choose.
- A manual download sticks with the first stream picked while it waits for a busy torrent (owner, 2026-12-14); a failed
  run's retry picks again. Complete next-episode preloads are kept, like downloads (owner).
- Damaged data falls back to an automatic copy rather than starting empty (owner, 2026-12-22; see Data and backups).
- Cleartext HTTP is allowed everywhere: home-network addons use `http://192.168.x.x`, and a domain-config can't name IP
  ranges. Nagare's own services are all HTTPS. Lint's `InsecureBaseConfiguration` warning is expected.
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
- Settings is a hub (`SettingsScreen`) and a page per `SettingsPage` (`SettingsPageScreen`, in SettingsPages.kt); AniList and
  Downloads have their own screens. A new setting goes on its page and its label in that page's `SettingsSection`
  (SettingsSearch.kt), which the search scrolls by. A page's `item(key = …)`s must match its sections, in order, and stay
  string literals: `SettingsSearchTest` reads them from the source. Each page has its own view model.
- **Shared pieces for new UI:** in `ui/components`: `ScreenBar`, `ShowRow` with `RowTime`, `QuietText`, `ConfirmDialog`, `ListHeading`,
  `PosterGrid`, `EvenGrid`, `MessageBox` (empty states), `LoadError` (failed loads), `MenuSheet`, `PlainSlider`; in
  `ui/settings`: `SectionCard`, `SwitchRow`, `ChoiceRow`, `PresetRow`, `SliderRow`, `LinkRow`, `TextSetting`, `CardNote`; in
  home/Bars.kt: `TabStrip` (more pages than `PillTabBar` has room for), `barOutline`, `barScrim`.
- **Look:** accent (primary) is for actions, progress and today; headings and repeated icons are neutral. `Light` in Theme.kt
  must set every container colour it uses, or Material's own pink and purple show. Kept from earlier (owner): one
  header row, an icon-only tab bar.
- **Small screens and large text:** `UiDims.fitting` sets `tight` below 300 dp per text size; there, things side by side go
  underneath and titles may take two lines. Check new rows at 360 dp with 1.3x text. `readableInset()` keeps pages
  640 dp wide on a tablet.
- `AppFormats.airing()` gives lower-case text ("today 20:00"); a label that starts a line capitalizes it itself.
  `Anime.starScore` is how a score is written everywhere.
- **Recomposition:** `app/compose-stability.conf` lists core classes Compose may compare by content; add one only if it's all
  `val`s (`StableClassesTest`). `vm.stats` changes every second and the position four times a second: read them in the
  composable that shows them, while drawing or through `derivedStateOf`, not in `PlayerScreen`.
  The prompts at the bottom of the player go by `PlayerChrome.promptCues`: what the position decides, not the position.
- Themes come from Ultraviolet's `Palettes.kt` (Slimstream's values); Nagare's pink stays the default. The old
  `dynamic_color` key only seeds the colour theme. Spoiler blur covers episode thumbnails and descriptions, not
  titles; Android < 12 can't blur, so a solid colour covers them.
- **Schedule** opens on today (`ScheduleState.today`: aired, "Now", later) and re-anchors there until the user drags.
  Past releases load (newest first, so a page cap drops the oldest) once the `Past` row next to today comes into view, and
  go beyond it without moving the page: `KeepPlace` sets the position itself, as a LazyColumn finds its first row by key
  only within about 100 rows. "All shows" (`scheduleAllShows`) asks without `mediaId_in`: 8 days ahead, at most 10 pages.
  `today = null` keeps the old layout for older tests.
- Direct (HTTP) streams go through `MediaCache`, whose `PinningCacheEvictor` never evicts the playing episode's URL;
  after a process death the saved concrete request is restored, so the player skips the stream search.
- Player lock (`PlayerChrome.locked` → `LockedOverlay`, eats every touch and key but volume) and keep screen on
  (`AppSettings.keepScreenOn`) are in the player's menu (the lock pinned in the top bar). Icon-only buttons show
  their name on a long press (`ui/components/Hint`, a `TooltipBox`).
- `AmbientFrames.capture` blurs on `Dispatchers.Default` under a `Mutex` (a cancelled capture shared its arrays with
  the next); the bitmaps stay on the main thread, where `release()` recycles them.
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
  10 s; end of episode is `onEnded(autoNext = false)`.
- **Subtitle files:** `OpenDocument("*/*")`, MIME from the extension, added as a `SubtitleConfiguration`
  (`PlayerTracks.EXTERNAL_ID`) by re-setting the media item at its position. **Pan:** `PlayerActions.pan`, clamped by
  `panLimits`.
- **Stats** (`ActivityRepository.stats`, every `episode_progress` row): marked-watched episodes without a duration
  count as episodes, not time.
- **Widgets:** `ContinueRefreshWorker` (every 3 h, battery not low, scheduled with UPDATE) refreshes Continue watching and
  Airing today; the Today widget also redraws every 30 min so its marks roll without the app.
- **Show intents** (`ShowIntents`): widgets, shortcuts and notifications carry a data URI (`nagare-app://<from>/<id>`), as
  PendingIntents ignore extras when compared and used to swap shows. Starting an episode needs this install's token
  (`mayPlay`); another app's intent only opens the show page.
- **Subtitles after a seek:** an MKV stores a line once, at its start, so one that began before the keyframe was never read.
  `CatchUpMatroskaExtractor` first fetches the lines still showing (through the index; at most 8 requests and 5 s, which
  `LocalStreamServer.MAX_WAIT_HEADER` enforces for torrents), then goes on at the keyframe. `SubtitleLines` and
  `CatchUpStream` do the same within the buffer for subtitles Media3 draws. `IndexedMatroskaExtractor` gives Media3 only
  the video's index entries. `AssClockRenderer` replaces ass-media's `AssRenderer` and applies the delay.
- **Online subtitles:** the stream's own `subtitles`, and `StreamAggregator.subtitles` asks every enabled addon with every id
  the show has. Subtitle-only addons can be added; the stream search skips them.
- **Faithful translations** (`FaithfulSubtitleRepository`, `FaithfulSubtitles`, `SubtitleText`, `AnimeToshoClient`;
  setting `faithfulSubtitles`, off): AniDB's episode id from ani.zip, then AnimeTosho's extracted tracks. No source
  says how faithful a translation is, so the text is measured: lines with honorifics, minus slang. A show without
  honorifics never has a "better" one; different fan translations are only listed. Times are fitted to the playing
  release's own track, found by hash, name or group; without it nothing is replaced unasked. Releases tag honorifics
  tracks `enm`. AnimeTosho answers about one uncached release every 2 s, hence the order, the early stop and
  `MAX_RELEASES`. ASS fonts aren't fetched. A release of one file lists its tracks at the top of its answer since late
  2026, batches (and older ones) in `files`; both are read. Whole seasons aren't in the episode's list (`eid`), only
  in the show's (`aid`); a file there that may be another episode (`SubtitleTrack.sure`) is only used if its timing
  fits. Small groups often give no language (`und`): the text tells. Where the current subtitles have no honorifics at
  all, three lines with them are enough to be better. `TranslationSearch` carries why nothing was found.
  Unasked, only English subtitles are replaced (`mayReplace`). A list of releases that couldn't be read counts as failed,
  so the answer isn't kept. animetosho.org stopped in May 2026; .net is its successor. Files past 4 MB lose their positioned signs (memory).
- **What counts as watched:** `ProgressRules.isWholeEpisode` judges a file by its length (at least a quarter of AniList's
  episode length, or a minute when that's unknown), so a debrid service's clip isn't taken for the episode:
  `PlayerViewModel` drops every report about a shorter file, and its end is an error that offers the other streams.
  `EpisodeSitting` measures the time really played; before 5 s of it nothing is saved, recorded or preloaded, so an
  episode never goes on closer than 10 s to its end. A shorter file's place is only kept in memory (`clipPosition`), for
  its own stream. The share an episode had to reach is saved with its place (`completionShare`, database version 5;
  null in older rows): on a rewatch, whose rows are watched already, it's what tells "left before the ending" from
  "finished".
  `PlayerUiState.completed` (the seek bar's `completedColor`) goes by the media: seeking back or changing the source keeps
  it, a rewatch starts without it.
- **Skip prompts:** `PlayerChrome.handledSkips` holds every segment used, auto-skipped or swiped away; only `dismissedSkips`
  (swiped) keeps the next-episode prompt back. `SideDoubleTap.SEEK` is 5 s (owner), `SEEK_10` the old step.
- **Sound** (`AudioEffects`): `LoudnessEnhancer` for the boost, `DynamicsProcessing` (API 28+, configured for 2 channels) for
  night mode, on the ExoPlayer audio session. Effects a device refuses are skipped (logged under `NagarePlayer`).
- **Background audio:** the player's ticker stops below STARTED, so a second loop in `PlayerActivity.onCreate` reports
  progress while it plays; auto-skip runs only in the foreground.
- `StepSeekPlayer` is the player the media session sees: its seeks use the current seek step.
- `PlaybackRequest.split(title)` is the one place that takes "Show · Episode N" apart; `sameEpisode` compares requests.
- **Source setup:** `SourceSetupScreen` opens over Home on a launch without a stream source, until closed once
  (`sourceSetupSeen`). `Addon.providesAnime` decides what counts as a source: change it together with
  `StreamQueryPlanner`. `SourceList` is the exported file; it holds debrid keys, as backups do.
- **Update check** (`UpdateChecker`): `releases/latest`, at most every 12 h on start, release builds only.
  It needs the repository public: a 404 reads as "no release yet". `UpdateInstaller` downloads the APK to `cache/updates`, checks it
  against GitHub's size and SHA-256 and that it's Nagare by its package name (Android would install another app beside it), and
  opens Android's installer (`ACTION_VIEW`), which checks the signing key and asks. A debug
  build offers releases only in Settings → About, and installing one updates the release app beside it.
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
  (`core:net` `background {}` → `BackgroundRequests` tag: the workers, sync, the Activity tab's automatic refresh) wait
  until the host has room, leaving up to 2 burst slots free for the user's requests, and queue normally after 20 s.
- `AniListClient` reads anyone may make go through `read()`: identical reads in flight share one request (cancelled
  once every caller leaves) and are kept in memory (browse rows and search 10 min, airings 10 min, recommendations a
  day, genres a day). Discover's rows, pinned genre rows and the genre list come in one aliased request (`feed`), and
  library refreshes (`byIds`) put up to 4 pages of 50 in one request; if AniList refuses either (a 4xx), the client
  falls back to separate requests for the rest of the run (after a 5xx or timeout, for that call only).
  `CatalogRepository.refreshAll` skips shows refreshed in the last 5 min unless forced (Activity's pull to refresh).
  AniList's documented limit is 90/min, 30 while degraded, and the headers don't show the degraded state, so the
  default stays 30.
- **Answers on disk** (`AnswerFiles`, `cacheDir/anilist`, 16 MB): Discover's first pages, genres, show pages and
  recommendations. `savedFeed` and `savedDetails` are for showing meanwhile; `feed` and `details` reuse them only
  within the usual times. File names include `MEDIA_FRAGMENT`, so asking for other fields starts afresh. Details and
  episode metadata dated later than now (saved while the clock was wrong) don't count as fresh.
- `MetadataRepository.quickly` (stream search) takes stored ids however old and renews them behind it; after a failure
  `metadata` makes do with what's stored for 2 minutes. `StreamRanker.hasFavourite` ends the wait for slower addons and
  must agree with `pickBest`.
- **Direct links** (`DirectStreams.kt`): `StreamRedirects` remembers where a link led for 30 minutes; only a refused request
  (4xx/5xx) falls back to the link at once. `DirectPreload` fetches the next episode's first 32 MB and last 2 MB, only for
  streams tagged `CACHED` (an uncached one leads to a "downloading" clip) and never from show pages: opening the link
  starts things at the debrid service. `MediaCache` drops files under 24 MB once they stop playing (that clip).
- `getString` reads at most 16 MB: an OutOfMemoryError is an Error, which `attempt {}` doesn't catch. Addon stream URLs must
  be http(s), as Media3 would open `file://` and `content://` too.
- Coil shares the app client without its HTTP cache (Coil has its own) and with its own OkHttp `Dispatcher` for
  "Artwork downloads at once", set live from Settings. It holds a slot only until the headers arrive, so bodies
  stream in parallel and cached artwork never waits. Shared HTTP helpers (`Call.await`, `HttpException`,
  `USER_AGENT`, lenient JSON readers) live in `core:net`.

## Torrent engine (core:torrent)

- **Local stream server binds `127.0.0.1` explicitly.** Android's `getLoopbackAddress()` always returns `::1`, which
  made unbracketed URLs and was blocked by `network_security_config.xml` (then cleartext only to `127.0.0.1` and
  `localhost`; now allowed everywhere for home-network addons). ExoPlayer showed it as "too few peers". Player errors
  are logged under logcat tag `NagarePlayer`.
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
- **Peers on the home network** (libtorrent's local peer discovery) announce by multicast, which Android's Wi-Fi may drop unless an app
  holds a `MulticastLock`: `DataModule.multicastSwitch` holds one while `owners` isn't empty (`onTorrentsPresent`). Without it
  peers were still found when the other client connects to the phone, but not when only the phone could connect.
- **Changing networks:** libtorrent's Android build can't watch the network (no netlink: `ip_notifier.cpp` answers
  "not supported"), and the session outlives network changes. `NetworkSpeedTracker` calls `TorrentEngine.networkChanged`
  when the default network's addresses change, or DHT, UDP trackers, uTP and local discovery stay on the old address.
  Desktop libtorrent does notice, so the JVM tests can't show it.
- **Preload:** the next-up episode (first 8 MB + last 1 MB) from the show page; at most 2,
  10-minute TTL, unmetered networks only, setting `TorrentSettings.preload`. `open()` and `download()` claim a
  preload under `claimLock` and join its add (concurrent adds of one hash share a metadata waiter, `joinOrAdd`)
  rather than cancel it. Another file of the torrent that's streaming is never preloaded: its pieces went to the
  part file while the file was skipped. Each preload costs one stream-list request per show page (cached 10 min).
- **Whole preload** (`preload(whole = true)`): the entire next episode, from half-way through the current one. In order, not
  rarest first, so a partly fetched one plays from its start. Its own slot (`MAX_WHOLE_PRELOADS`), so a show page's
  preload never evicts it; it takes a plain preload of the same torrent over. Held to a trickle while another torrent
  isn't complete or the network is metered; needs 1 GiB to spare, else it stays head-only; at most 2 h. Once complete it's
  kept and spared by the cache trim; an incomplete one's data goes when something else plays.
- **Leaving the session** always goes through a `Teardown`; files are deleted by renaming them aside under `claimLock` first.
  `inUseHashes` also spares torrents still in the session. `dropLateAdd` watches for an add given up on while pending.
- **Downloads:** `DownloadIndex` (`filesDir/downloads.json`) maps finished ones to their torrent; streams and preloads kept
  aren't listed. Torrents live in `noBackupFilesDir/torrents` (the cache folder is Android's to empty). Ones the user asked for
  are never trimmed (`.nagare-download`: ASKED; STARTED while unfinished, which spares them until a week after they last
  went on); deleting one leaves a batch's other episodes (`deleteEpisode`). `download` checks the disk
  first, less what other downloads still need (no retry) and gives up after 10 min without new bytes (`DownloadWatch`, retried with WorkManager's backoff).
- **`LocalStreamServer`** takes 64 connections at once and 64 headers a request, as any app on the phone can connect.
  WebTorrent trackers (`ws://`, `wss://`) are dropped in `Swarm.trackers`, which keeps peers away from libtorrent4j's WebRTC
  and OpenSSL's DTLS (CVE-2026-84782 in the old version).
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
- `PieceHold` holds start-up pieces in turns: the first piece and the file's last MB (`Swarm.firstReads`, the only ones with
  deadlines), then the rest of the start and the resume point. A jump goes first, with the 2 MB after it. Each turn
  starts from the finished-piece alert, not the next second's stats. With all ~100 held at once, piece 0 of a torrent
  with 128 KiB pieces took 9 s, and the MP4 index before its last two pieces another 9 s.
- **Tuning** lives in `Swarm.kt` (trackers, DHT bootstrap, read-ahead, startup pieces, "looks slow" rule) and is
  unit-tested. `StreamAggregator` stops waiting for slow addons 2.5 s after the first non-empty answer; a partial
  result never replaces a complete cached one.

## AniList and sync (core:anilist, core:data)

- Login looked impossible because builds had no client ID, errors were invisible, and debug and release both claim
  `nagare://anilist-auth`. Now: in-app WebView login (catches any redirect URL), browser login, token paste, and
  import/follow by user name without login. Tokens are checked with `viewer(token)` before saving. `AniListLoginPages`
  takes a token in the in-app login only with this login's `state`, or without one straight from this client's
  authorization page (a link with someone else's token logged Nagare into their account); the WebView stays on
  anilist.co. External `nagare://` logins must follow a browser login started in the last 30 minutes. User guide:
  `docs/guides/anilist.md`.
- Never-synced entries merge by progress, even with a pending local edit; a pending DELETE isn't undone by a pull.
  A SAVE refused (4xx) `MAX_ATTEMPTS = 5` times becomes a `REJECTED` tombstone row (skipped by push, not counted as
  pending; a later edit replaces it), and in a pull AniList's entry wins over it. Outages (5xx, no status,
  IOException) only record `lastError`. A DELETE getting 404 counts as done. `savePlayback` runs under a mutex and
  drops a save older than the row.
- A change kept off AniList leaves one still waiting in the outbox: the row gets `thenLocal` and a copy of the entry to
  send (`waiting`), and becomes `LOCAL` once that's sent, refused for good or moot (database version 4).
- `LibraryRepository` writes an entry and its outbox row in one transaction, and `mark` all of a Save's episode marks in one
  go. `SyncRepository.push` reads both again just before each request; `complete` and `giveUp` go by the row as it is then.
  What's pushed is `SyncDao.outbox()`; `pending()` also has the rows that only mark a show as `LOCAL`.
- A collection without `lists` is an error, never an empty list: the merge deletes what's missing. Never-synced entries with
  equal progress keep the later change.
- `SaveMediaListEntry` takes `scoreRaw` (out of 100); `score` is read in the user's format. A cleared score is stored as 0.0
  so the push clears it on AniList: read scores through `LibraryEntry.rating` (null for 0), not `score`.
- `ProgressRules.watchedUpTo` / `inProgress` are the one rule for "how far watched"; a rewatch counts only the
  list's progress. `StreamRepository.autoPick` is the one auto-play pick. `attempt {}` (core/model `Attempt.kt`) is
  `runCatching` that rethrows cancellation: use it in coroutines instead of a bare `runCatching`.
- `Call.await(read)` reads the body inside OkHttp's callback; reading on the caller's dispatcher put HTTP/1.1 body
  reads on Main (`NetworkOnMainThreadException` on a device, not caught by Robolectric).
- SQLite before 3.32 (API 26–30) allows 999 variables: `AnimeDao.getAll` reads in chunks of 500,
  `EpisodeDao.thumbnails` in chunks of 400 shows (ids plus episode numbers).
- `AnimeDao.cache` reads and writes in one transaction, so `updateMapping` running meanwhile (the show
  page fetches details and, for a cached show, episode metadata at once) aren't overwritten with stale values.
- `ActivityRepository.feed` is shared (`shareIn` on the app scope, replay dropped when unsubscribed): the Continue
  bar, Activity and Schedule used to each re-run the library join and 1,000-row history query on every progress save.
  `SeasonChain.build` walks prequels and sequels concurrently (core:model depends on kotlinx-coroutines-core).
- Release alerts: the first run records each show without alerting, so enabling it doesn't announce a backlog.
- With no alert statuses ticked, "Remind me" shows still alert (`ReleaseAlerts.forReminders`).
- A running sync is never replaced; requests during one add a single follow-up (`SyncScheduler` counts overlapping
  syncs). The pull merges in one transaction; local saves keep the row's sync columns (`LibraryDao.saveKeepingSync`).
  The REPLACE download and the list import each write in one transaction.
- **What may delete from the library in a sync:** only a show missing from a *whole* answer (`AnimeList.whole`, and not in
  `unread`), and not when many go at once (`SyncMerge.looksLikeLoss`): then they stay, with `SyncStatus.notice`, until the
  user replaces the library or logs in again. A REPLACE makes a `SafetyCopy` first, and does nothing without one.
  That notice is also what makes later syncs keep them, so an import must leave it (`recordSuccess(keepNotice = true)`).
- **`everSynced` is only true for the account and list of the last sync.** Whatever brings a library in from elsewhere (a
  restore, an undo, an automatic copy, a login with no record of the last account) must forget it
  (`LibraryDao.forgetRemote` and `SyncDao.forgetRemote`), or the next sync deletes what AniList doesn't have.
- `AniListClient.byIds` fetches pages of 50, at most 4 at a time (AniList's burst limit). Settings push torrent
  settings to the engine only when `TorrentSettings` changed, and trim the cache only when its limit went down.

## Data and backups (core:data)

- **`AutoBackups`** (`noBackupFilesDir/auto-backup`) keeps copies of everything Nagare can't fetch again. Something
  new that's kept in a file goes through its `json()` or `preferences()`, not its own `File`. Preferences and JSON are
  copied with each change; the database 15 s after the start and when the app leaves the screen, at most hourly, if it
  changed, and only once checked whole. `FileBackups` also has a weekly copy, `DatabaseBackups` three from before a
  list replaced the library. A restore keeps the older copies.
- **On damage:** preferences go through DataStore's corruption handler, JSON is checked on reading, the database while
  it opens (`openHelperFactory`) or, found damaged in use, at the next start (`repairAtStart`, after a dialog). The
  damaged database is kept in `auto-backup/damaged`.
- `DatabaseFiles.settleOutbox` keeps changes waiting in an old copy from being sent over newer ones. It runs raw SQL on files
  of any version, so new columns there need a version check.
- The AniList login has no older copy, and logging out replaces the copy at once. Its Tink keyset has a second copy; saving a
  login with an unreadable keyset starts a new one (`AccountStore.startOver`). Caches, artwork, torrent metadata, widget
  entries and logs aren't copied: they're rebuilt.
- **A killed restore** (`BackupManager.applyPending`): `restore-aside` is current data being moved out; it's renamed to
  `restore-replaced` once all of it is out, and only then is the backup moved in.
- Backups are checked by opening them as the next start would (`DatabaseFiles.prepareRestore`, `BackupManager.checkStores`):
  one Nagare can't start with would close it at every start, before any way to undo. New backed-up stores belong there.
- `BackupArchive.write` refuses more than `MAX_UNPACKED_BYTES`, the cap `read` enforces. Android's own backup leaves out the
  WebView, logs and torrent data (past 25 MB Google stops backing up anything).
- `Secrets` (core:model) cuts addresses and tokens out of shared debug logs and crash reports. The log on the phone still
  has them.

## Gotchas

- **libtorrent4j:** never keep handles or `InfoHash.getV1()` from alerts; they point into freed alert memory
  (SIGSEGV, garbage). Look the handle up from the session and use `getBest()`.
- **libtorrent's `have_piece()` and its status' pieces don't mean "in the file"**, whatever its documentation says: they turn
  true once a piece passes its check, which the threaded disk engine does from memory. The stream then read zeros where the
  last blocks weren't written yet. Ask `TorrentEngine.unwrittenPieces` too (a piece leaves the download queue once it's written).
- **Wanting a file libtorrent skipped so far** goes through `TorrentEngine.wantFiles`, never `prioritizeFiles` itself: a
  half-fetched piece at the end of the part file made that fail, and the stream read zeros.
- **Media3 is pinned to 1.8.0** for ass-media 0.5.1 and `org.jellyfin.media3:media3-ffmpeg-decoder:1.8.0+1`
  (ass-media 0.6.0-rc01 targets Media3 1.11). **`compileSdk` 37.2** because current AndroidX needs it.
- **`libass.so` isn't ass-media's own:** `scripts/build-libass.sh` builds libass 0.17.5 with FreeType 2.15.0 into
  `app/src/main/jniLibs`, in place of ass-media 0.5.1's libass 0.17.4 (CVE-2026-61627) and FreeType 2.14.3 (heap overflows
  through a font's own hinting programs, which run on fonts embedded in a video; no ass-kt release has the fix yet). The
  build warns about the two copies and takes the app's; a later Android Gradle Plugin may refuse. Go back to ass-media's
  once it brings both versions or newer.
- **`libffmpegJNI.so` isn't Jellyfin's own:** FFmpeg 8.1.4 with Media3 1.8.0's glue code; the Java side stays Jellyfin's.
  `scripts/ffmpeg-decoder/ffmpeg_jni.patch` fixes a crash still in Media3 1.11.1: the resampler was set up for the first
  frame's channels only, so AC-3 going from 5.1 to stereo, or damaged audio, killed the app. Keep it when updating.
- **FFmpeg's sound has its own audio sink** (`NagareRenderersFactory`) with `SurroundLiftProcessor`: +9 dB for 5.1 and 7.1,
  with a limiter. The phone's Dolby decoder raised AC-3 by about 10 dB over the same sound in DTS and TrueHD; that it
  does so by the file's dialogue level (7 to 11 dB) is from Dolby's documented TV mode, not checked against its code.
- **MainActivity is exported, so its intent can be any app's:** `onCreate` strips it after reading it; anything new read
  from an intent goes through `handleIntent`. (Navigation 2.10 already ignores other apps' deep-link extras.)
- **Updating Gradle:** the wrapper checks `distributionSha256Sum`, so change it together with the version
  (`gradlew wrapper --gradle-version X --gradle-distribution-sha256-sum …`; sums: gradle.org/release-checksums).
- **`URLEncoder.encode(String, Charset)` is API 33;** use the `"UTF-8"` overload (lint doesn't scan JVM modules).
- **Tests run on the desktop JVM,** which doesn't reproduce Android's `java.net` differences (`getLoopbackAddress()`,
  `anyLocalAddress()`). AGP strips the `.so` from the libtorrent4j-linux jar, so the torrent module extracts it and
  passes `-Dlibtorrent4j.jni.path`. Desktop jars exist for Windows x64, Linux x64 and macOS arm64 (none for Linux
  arm64). libtorrent and Robolectric can't share a test JVM (SIGSEGV): keep libtorrent tests in `core:torrent`. That module
  preloads the JDK's libjsig on Linux, since libtorrent replaces the JVM's signal handler; Android chains them by itself.
- **Torrent integration tests all seed the same torrent** and find local peers, so two test JVMs on one machine feed each
  other. Run them one at a time, or each in its own network namespace (`unshare -rn`, loopback up).
- **Replacing a file:** use `Files.move(…, REPLACE_EXISTING, ATOMIC_MOVE)`; `File.renameTo` won't replace one on Windows.
- **App tests run offline:** `FakeNetworkModule` fails every request and `AppSmokeTest` uses Coil's
  `FakeImageLoaderEngine`. Real image decoding under Robolectric aborts the JVM on CI ("Using JNIEnv in the wrong
  thread", SIGABRT). For other test-JVM crashes, pass `-PnagareTestJvmArgs="-Xcheck:jni ..."`.
- **Robolectric starts `NagareApp` unless told otherwise,** and it queues WorkManager work at its start. Work still waiting
  after its test fails whichever `runTest` comes next in that JVM (`UncaughtExceptionsBeforeTest`, now and then; it stopped
  0.7.28's publish). So `app/src/test/resources/robolectric.properties` makes a plain `Application` the default. To find
  such a culprit, read the `Suppressed:` part in `app/build/test-results`, which Gradle's console leaves out.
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
