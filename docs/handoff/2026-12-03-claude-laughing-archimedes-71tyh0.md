# 2026-12-03 claude/laughing-archimedes-71tyh0

`/simplify all`: a whole-codebase cleanup pass (reuse, simplification, efficiency, altitude). Not built here: this
container has no Android SDK, so CI is the first compile and test run.

Applied:
- `AmbientFrames.capture`: blur, smoothing and the copy into `previous` run on `Dispatchers.Default`. The bitmaps
  (`getPixels`/`setPixels`) stay on the main thread, because `release()` recycles them there.
- `TorrentEngine`: stats loop skips `fileProgress` once `fileComplete`; `intBytes`/`readInt` use `ByteBuffer` (same big-endian format).
- `SettingsSearch.find` folds each label once and hoists the accent regex.
- `SettingsViewModel`: one `DiskUsage` flow instead of three size flows; `SizeRow` in SettingsScreen.
- One-shot library reads (`ActivityRepository.refresh`/`pastAirings`, `ReleaseRepository.check`) use `libraryDao.getAll()`.
- Removed unused `DetailsViewModel.toggleWatched`. `PlayerActivity` drops the redundant `C.TIME_UNSET` checks.
  `ScheduleViewModel` uses `SettingsRepository.current()`.

Review fixes:
- `AmbientFrames.capture` runs under a `Mutex`: a capture cancelled mid-blur would otherwise share its arrays with the next one.
- Stats loop re-reads `fileProgress` every `COMPLETE_RECHECK_TICKS` (10 s) after completion, so lost pieces are noticed
  (`readsFileProgress`, tested in `FileProgressRecheckTest`).
- `PlayerActivity.seekTo` no longer seeks to a negative position on media shorter than 500 ms.

Found but not done (larger, or they change behaviour):
- Share `SettingsRepository.settings` (`stateIn`). Skipped because `current()` right after a setter could then read a stale value.
- A shared cancellation-safe catch (`quietly` in core/model) to replace about 30 hand-written
  `CancellationException` rethrows. Bare `runCatching` around suspend calls swallows cancellation at
  `PlayerViewModel` (stream pick, ~line 420) and `DetailsViewModel` (~line 169).
- Two rate formatters with different units: `NetworkSpeed.formatRate` (decimal) and app `formatRate` (binary).
- `Call.await` and the JSON accessors are duplicated between core/anilist and core/sources. The User-Agent could be
  set by an OkHttp interceptor.
- The "quick streams + lastStreamKey ranking" pick is copied in 4 places (DetailsViewModel, PlayerViewModel). Make
  it one `StreamRepository.pickFor`.
- The library flow is collected about 5 times and re-runs on every anime-table write. Share it, and give Discover,
  Browse and Selection an id/status-only query. ActivityScreen loads every episode of a show to get one
  thumbnail per show (N+1).
- `TorrentEngine`: an owner map (`Owner` sealed class) and a `claimFor` reset instead of per-consumer handle resets.
  `PlayerViewModel`: a per-media `MediaSession` object.
- HomeScreen: compose the selection `DismissBack` last instead of the `!selection.active` guards. Filter hidden
  shows once in DiscoverViewModel. `run.ps1`: an `Invoke-NativeCode` helper for about 15 hand-written
  ErrorActionPreference toggles.
- AniList `Semaphore(4)` duplicates `RequestPacer`. The torrent-allowed gate drifts between prepare, warmUp and preload.
- Seasons prequel and sequel walks could run concurrently. Details could start its episode metadata request
  alongside `details()` when the show is already cached.
