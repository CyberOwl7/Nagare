# 2026-12-14 claude/project-thread-crmp84

A code review, gap check and performance check of 0.7.17, focused on what changed since the last performance pass
(0.7.13, PR 70): downloads, the Continue widget and shortcuts, stream recovery, subtitle delay and files, track
memory, the sleep timer, History stats, the schedule's today section.

## Fixed here

- **Background audio saved no progress:** the player's 250 ms ticker (position, progress saves, the next episode's
  preload from half-way, markers) runs under `repeatOnLifecycle(STARTED)`. With `BackgroundPlay.AUDIO` the sound goes on
  after `onStop`, so nothing was saved until the user came back (an auto-played next episode not at all), and the next
  episode never preloaded. A second loop in `PlayerActivity.onCreate` reports progress every second while the activity
  is below STARTED and the player is playing (`onProgress` still saves at most every 5 s). Markers (auto-skip) still
  only run in the foreground. Untested on a device.
- **Schedule past midnight:** `ScheduleViewModel.airedToday` is read once when the screen opens, while `today` is taken
  on every feed update, so after midnight yesterday's releases showed under today. `scheduleRows` now keeps only what
  aired on `today` (test in `ScheduleScreenTest`).
- **Downloads delete:** `DownloadIndex.prune` writes its JSON file; after a delete it ran on the main thread. Now inside
  the IO block.
- **Manual downloads kept re-picking their stream:** a download waiting on a busy torrent (a season batch) was requeued
  every minute naming only the episode, so each run asked the addons again and could switch to another release. The
  owner decided (2026-12-14) that it sticks with the first pick: `requeue` now passes the picked `PlaybackRequest` to
  `manualWork` (`KEY_REQUEST` next to `KEY_MANUAL`). A failed run's WorkManager retry still picks again, as before.

## Found, not changed (worth a branch)

- **Subtitle delay after a seek:** `DelayedTextRenderer` shifts `render()` but not `resetPosition()`. With a positive
  delay, a line that starts less than the delay before the seek target may not show. Check on a device first.
- **`DownloadIndex` reads its file in its constructor**, which runs on the main thread when `DownloadsViewModel` is
  first created. Small file; a lazy load on IO would be cleaner.
- **`ActivityRepository.stats`** reads the whole `episode_progress` table and every show's genres on each progress
  save while History is collected (only visible behind a PiP window during playback). Cheap today; share it or debounce
  it if History grows.
- **`ContinueRefreshWorker`** runs every 3 hours with no constraints and refreshes the whole library from AniList.
  Consider `setRequiresBatteryNotLow(true)`; offline it already gives up within 60 s.
- **`deleteCached`** checks `inUseHashes()` and deletes without holding `claimLock`: a download that claims the
  torrent in between loses its files. Rare (the user would have to start one at the same moment).

## Gaps

- No tests for `ShowPlaybackStore`, `DownloadIndex`, `ContinueLauncher`/`ContinueRefreshWorker`, the manual path of
  `DownloadWorker` (`manualRequest`, `requeue`), or `PlaybackRecovery` wired into the player (the class itself is
  tested). `PlayerViewModel` is still untested (see HANDOFF).
- No baseline profile of the app's own (only the AndroidX libraries' own profiles apply); generating one
  needs a device or emulator with Macrobenchmark.
- Not in the app yet, beyond the ideas listed in HANDOFF: casting (Chromecast), a search history, translations (all
  text is inline English).
