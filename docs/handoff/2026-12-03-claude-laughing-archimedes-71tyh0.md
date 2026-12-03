# 2026-12-03 claude/laughing-archimedes-71tyh0

`/simplify all`: a whole-codebase cleanup pass (reuse, simplification, efficiency, altitude).

Checked here: `:buildSrc:test test lintDebug` passes (250 tests, 1 skipped). CI has never run on this PR (no check
runs for any commit). Building in a cloud container needs the Android SDK (`run.ps1 setup-sdk`, or the
command-line tools' `android sdk install`) and `local.properties`. Maven Central rate-limits (429) Gradle's parallel
downloads from these containers; a local Gradle init script that points it at Google's Maven Central mirror
(`maven-central.storage-download.googleapis.com/maven2`) works around it.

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

Structural follow-ups (done in this branch, second pass):
- `attempt {}` (core/model `Attempt.kt`): `runCatching` that rethrows cancellation. It replaces the hand-written
  rethrows in view models, repositories and `AnimeMappingClient.kitsuOrNull`, and the bare `runCatching` calls that
  swallowed cancellation (Details preload and init, the player's candidate load and next-episode preload).
  `PlayerViewModel.quietly` is gone (`attempt { withTimeoutOrNull(...) }`). Sites with their own cancellation
  handling stay as they were (`NetworkSpeedTracker`, `DismissBack`, `PlaybackCoordinator.open`, `TorrentEngine`,
  `StreamAggregator`, `MetadataRepository`, the workers' main bodies).
- `StreamRepository.autoPick(id, episode, bingeGroup?)`: the one auto-play pick (quick results, then the same binge
  group, then `StreamRanker.pickBest` with the last-played key). Used by the player's resolve, its next-episode
  preload and next/previous, and the show page's preload.
- New module `core:net`: `Call.await`, `HttpException`, `USER_AGENT`, `getString` and the lenient `JsonObject`
  readers, shared by core:sources and core:anilist (each kept its own copy before).
- `LibraryRepository.statuses` (`LibraryDao.observeStatuses`, id and status only, no anime relation) for Discover,
  Browse and the show actions. `MetadataRepository.cachedThumbnail` (one row) for the Activity feed.
- HomeScreen: the selection's `DismissBack` is composed last instead of guarding every other back handler.
  DiscoverViewModel filters hidden and in-library shows once, in its `combine`.
- `AniListClient.byIds`: no own `Semaphore(4)`; `RequestPacer` paces AniList.
- `PlaybackCoordinator.torrentsAllowed(s, ahead)`: one network gate for prepare, warmUp and preload. The Preload
  setting is checked by the engine only.
- `PlayerViewModel`: `Published` (generation, request, markers asked) and `LastPosition` replace the parallel
  fields and the `published?.first` checks.
- `run.ps1`: `Invoke-NativeLenient` for the native calls that toggled `$ErrorActionPreference` by hand around a
  plain call (winget, `gh auth login`, `adb ... am start`, `gradlew --stop`, both `git push --atomic`). Calls that
  capture or pipe output keep their own handling.

Still not done:
- `TorrentEngine` ownership (one owner map with a sealed `Owner`, and a shared `claimFor` reset). The claim paths are
  race-sensitive. `TorrentEngineIntegrationTest` (18 tests, real libtorrent on the desktop JVM) does run in a cloud
  container and covers the preload and claim hand-offs. The reset steps differ in order: `stream()` awaits the file
  priorities before setting piece priorities, and `download()` runs under `claimLock`, where it can't suspend. So
  `claimFor` can't simply be shared.
- Sharing `SettingsRepository.settings` (`stateIn`): `current()` right after a setter could read the old value.
- Sharing the full `library` flow (`shareIn`): after `statuses`, only Library and the one-shot "For you" read it.
- Two rate formatters with different units: `NetworkSpeed.formatRate` (decimal) and app `formatRate` (binary).
  Unifying them changes the numbers shown.
- A User-Agent interceptor (AniList requests send none). That changes requests, so it's left for a separate change.
- Seasons prequel and sequel walks could run concurrently. Details could start its episode metadata request
  alongside `details()` when the show is already cached.
