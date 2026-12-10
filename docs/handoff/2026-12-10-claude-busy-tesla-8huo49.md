# 2026-12-10 · claude/busy-tesla-8huo49
The player now downloads the next episode whole once the current one is half watched (was: first 8 MB + end,
in the last 5 minutes or fifth).

## Decisions
- `TorrentEngine.preload(..., whole = true)`; `PlaybackCoordinator.preload(request, whole)`;
  `PlayerViewModel.preloadsNext` (position ≥ half the duration) replaces `preloadLeadMs`. The show page still
  preloads only the head.
- Whole preloads: head/tail pieces `TOP_PRIORITY`, the rest `DEFAULT`, no sequential flag (rarest first fills
  fastest; the start is there first in case it's played early). `open()` resets priorities as before.
- TTL 60 min (`PRELOAD_WHOLE_TTL_MS`, test hook `preloadWholeTtlMs`), restarted when a head preload turns whole.
  An unplayed whole preload is deleted like a head one (Keep files decides): it isn't a background download.
- Still held to 4 KB/s while another torrent opens or streams an incomplete file, so the watched episode keeps
  priority; by halfway it is usually complete.
- Eviction (`MAX_PRELOADS` = 2) drops head-only preloads before whole ones.

## Not done
- Batch torrents: the next episode in the same torrent as the one playing is still not preloaded (its file would
  have to be wanted alongside the streaming one; `PieceHold` rewrites whole priority arrays for the streaming
  file). Worth a branch: anime batches are common.

## Untested
- On a device: real disk use and bandwidth sharing with the playing episode, the 60-minute TTL across pauses/PiP.
- Tests: `a whole preload downloads all of the episode, which then plays without peers`, `a preload of the
  episode's start becomes a whole one when asked for all of it` (TorrentEngineIntegrationTest).
- Test runs: all of `test :app:lintDebug` passed except one core:torrent run whose JVM died of SIGSEGV; 5 more
  core:torrent runs: 4 clean, 1 failure in the threaded-disk streaming test (zeros read). Neither involves preloads;
  noted under "Possibly flaky" in HANDOFF.md.
