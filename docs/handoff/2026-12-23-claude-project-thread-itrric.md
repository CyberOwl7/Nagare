# 2026-12-23 claude/project-thread-itrric

Owner asked for a full optimization pass. Read and measured: start, lists, search, streams, player, torrents, sync,
workers. Queries, stream lists, torrents and sync needed nothing (numbers in 58vfra).

- `app/src/main/baseline-prof.txt` has Android compile Nagare's own code at install; only the libraries had rules.
- `app/compose-stability.conf` lists core classes Compose may compare by content. Without it a rewritten library row
  drew every row again. Add a class only if it's all `val`s (`StableClassesTest` checks).
- Player: `vm.stats` changes every second; read it in the composable that shows it, not in `PlayerScreen`. The position
  ticks four times a second; read it while drawing or through `derivedStateOf`.
- `HistoryState` and `LibrarySearch` sort their lists into days and statuses when built, off the main thread.
- WorkManager starts off the main thread in `NagareApp.onCreate`.
- Not tried on a phone, so start-up time itself is unmeasured.
