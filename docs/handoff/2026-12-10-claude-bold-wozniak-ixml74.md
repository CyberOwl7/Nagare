# 2026-12-10 · claude/bold-wozniak-ixml74
Folds what was left of #65 into the whole next-episode preload merged with #63 (#65 closed).

## Decisions
- Taken from #65: the test `a head-only preload that has its start becomes whole when asked for all of it` (the
  takeover when the torrent is already in the session), the stale `Swarm.PRELOAD_HEAD_BYTES` and
  `TorrentSettings.preload` docs, and the threaded-disk flakiness note in HANDOFF.
- Not taken: #65's in-place upgrade (main's takeover by a new job is tested and works), rarest-first order (main
  downloads in order so a partly fetched episode plays from its start), deleting an unplayed whole episode (the
  owner wants complete ones kept in the cache), and its eviction order (main gives whole preloads their own slot).
- `docs/HANDOFF.md`'s Preload bullet still describes the old head-only preload; fold
  `2026-12-10-claude-loving-cori-fvrkag.md` into it at the next release.

## Tested
- `test :app:lintDebug` on Linux: all tests pass, lint 0 errors.
