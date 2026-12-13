# 2026-12-13 claude/project-thread-vbfo04

Per-show track memory, sleep timer, subtitle files, two-finger pan, History stats, widget refresh, schedule from
today, `ServiceStarts`. Written in the cloud without Gradle (no dl.google.com); `TrackMemory`, `WatchStats` and
`ServiceStarts` tests were run there with kotlinc. Nothing here has run on a device.

- **Track memory** (`core/model/TrackMemory.kt`, `player/ShowPlaybackStore.kt` → `filesDir/show-playback.json`, 500
  shows): only picks the user makes in the tracks panel are saved (never automatic ones, never a loaded file).
  `TrackMemory.match` compares normalized language (ISO 639-1/2T/2B), then kind (`MAIN`/`SIGNS`/`COMMENTARY` from the
  label and the forced flag), then the label (letters and digits only); anything ambiguous returns null and the
  ExoPlayer pick (preferred language) stays. Applied once per media generation in `PlayerActivity.applyRemembered`,
  when the first tracks with audio or text show up.
- **Subtitle delay per release:** `PlayerViewModel.releaseOf` = release group (`PlaybackRequest.releaseGroup`, new,
  else parsed from `fileNameHint`), else the info hash. Up to 8 releases per show. A direct link with no group has no
  release id: the delay then behaves as before (kept while the player is open, not saved).
- **Sleep timer:** `SleepTimer` in `PlayerChrome`; `Panel.SLEEP`. Timed: a coroutine on `lifecycleScope` (runs in
  background audio play too), fading `player.volume` over the last 10 s. End of episode: `onEnded(autoNext = false)`.
- **Subtitle file:** `OpenDocument("*/*")` (providers give .ass files odd MIME types), MIME from the extension. Added
  as a `SubtitleConfiguration` (id `PlayerTracks.EXTERNAL_ID`) by re-setting the media item at the current position;
  `mediaItem()` keeps it for that generation so a metadata swap doesn't drop it. Untested: whether ass-media's
  overlay renderers draw a side-loaded ASS file (the parser factory is the media source's, so it should parse).
- **Pan:** `PlayerActions.pan` (default no-op) from the two-finger gesture's `calculatePan`; translation of the
  surface view, clamped by `panLimits` (half of what the zoom adds each way).
- **Stats:** `ActivityRepository.stats` over every `episode_progress` row (new `ProgressDao.observeAll`), genres from
  the anime cache. Marked-watched episodes without a duration count as episodes, not time.
- **Widget:** `ContinueRefreshWorker`, periodic 3 h (KEEP, scheduled in `NagareApp`) and once on `onEnabled`; runs
  `ActivityRepository.refresh()` (60 s cap, failures ignored) and pushes `feed.first()` through `ContinueLauncher`.
- **Schedule:** `ScheduleState.today` / `airedToday` (`ActivityRepository.airedSince(start of day)`, one AniList call
  per open). `scheduleRows` puts today first (aired, "Now", later), drops today from loaded past days, and the list
  opens there. `today = null` keeps the old layout (older tests rely on it).
- **Cleanups looked at and left:** `shareIn` for `LibraryRepository.library` (only the Library tab collects it; the
  other use is a `first()`), the quick stream fetch joining a full one (a full one already serves a quick one),
  one `configure()` for `TorrentEngine` hand-offs (needs the Linux torrent tests), the two rate formatters (changes
  numbers shown).
