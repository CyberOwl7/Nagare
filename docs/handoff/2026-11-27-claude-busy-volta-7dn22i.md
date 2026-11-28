# 2026-11-27 · claude/busy-volta-7dn22i

Compose player controls, background episode downloads, torrent/caching speed-ups, then a review pass of the app.

## Decisions

- Own player controls that fit any window (`PlayerControlsTest`: 3 sizes); MKV chapters by our own EBML parser
  win over AniSkip for skips. "Side tabs for quick scroll" was read as side touch zones; maybe a side episode list.
- Background downloads (`DownloadWorker`) yield to any stream and are claimed by `open()`.
- Streaming service: stopping it while a `startForegroundService` is undelivered crashes the app, so `stop()`
  then only sets `stopWanted`; the service stops itself once the counted starts have arrived. Rejected: sending a
  stop intent with a second start, which Android 12+ may refuse from the background.
- Sync: a running sync is never replaced; requests during one append a single follow-up (`SyncScheduler` counts
  overlapping periodic and one-time syncs). The pull merges in one transaction, and local saves keep the sync
  columns of the row in their own transaction (`LibraryDao.saveKeepingSync`).
- Torrent reads: the first read isn't a seek (keeps start-up deadlines); a jump lowers the old window; a waiting
  read asks about every 400 ms, outside the lock, whether the player hung up (`clientGone`, 1 ms socket read).

## Untested (no device here)

- All playback, PiP, gestures, frame capture, ass-media tracks, the service's stop-while-starting path,
  keep-screen-on, download notifications, Doze and `setForeground` refusals on 12+.
- Not covered by tests: `PlayerViewModel` (saved request, next-lookup cancel), parallel release checks, the
  aggregator's buffered-answer read, the accept-loop retry. Tests ran through an uncommitted init script pointing
  at Google's Maven Central mirror (Central returned 429).
- Review fixes after PR 22 (feed comparison, external start vs a stale stop, failed start keeps a stop,
  `markSynced`, import via `saveKeepingSync`) not compiled or tested: Central returned 429 again.

## Open

- Subtitle delay, zoom panning, MP4 chapters, a downloads screen. Flaky: `reopening a torrent … reuses it`.
