# 2026-11-28 · claude/confident-lovelace-u2k3zs

Torrent speed-ups, per-network speed and limits, then on-device crashes and corrupt playback, and a debug mode.

## Decisions
- Crash ("Media picker keeps stopping"): torrents moved from `externalCacheDir` (MediaProvider) to internal `cacheDir`.
- Corrupt playback + SIGSEGV again on 0.1.6 (owner): libtorrent's mmap back-end hashes blocks from its store buffer
  and reports a piece finished before they're written; `PieceReader` reads the file, gets zeros (also the Windows
  test failures). `PieceState` now serves a piece only once `have_piece()` (true once written) says so. But 0.1.8
  (mmap + that) died of SIGSEGV again, 0.1.7 (POSIX) didn't: POSIX is the default, mmap a debug test (`mappedDiskIo`).
  No tombstone: libtorrent's try_signal replaces debuggerd's handler (exit = signaled). Owner's debug log: no
  `verify:` mismatch, crash again 1 s after a restart: libtorrent-internal. POSIX slow start, from the log: a
  preload took the bandwidth (now held to 4 KiB/s while another torrent plays, `preloadYields`), and 0 whole pieces
  in 26 s at 2 MB/s (now `prioritize_partial_pieces`). 0.1.10 log: piece 0 still 26 s, ~30 pieces in flight, so
  `StartupHold` sets the file's other pieces to 0 until start-up pieces are in (or a jump away, or 45 s); debug
  logs pieces in flight. mmap crashed 3× at once on existing data: off for good. Allowed-fast pieces: unexplored.
- Debug mode: `DebugLog` → `FileSink` (2 × 4 MB) + exits + logcat; hashes served pieces (`verify:`); no keys logged.
- Engine: alert mask cut to what's used; `request_queue_time` 1 s; deadlines only on the next ~8 MB and missing
  start-up pieces, which stay urgent across jumps; `awaitFilePriorities` before piece priorities; reader piece
  state is a `BitSet` from piece-finished alerts. Rejected: 7/6/4 priorities, `set_sequential_range`.
- Networks (owner chose): no location permission; ids hash gateway + subnet + DNS + domain, mobile = MCC+MNC.
- Estimates (`NetworkSpeeds`): capacity = median of last 3 tests, else best stream, else Android's estimate. Swarm
  ≈ k × (seeders + 0.25 leechers)^0.7, k learned (default 300 KB/s). Verdict: ≥2× smooth, ≥1.25 plays, ≥0.9 may buffer.
- Limits: per-network down/up override `TorrentSettings` (`setNetworkLimits`, applied by `NetworkSpeedTracker`).

## Untested
- Gradle runs here (`scripts/setup-sdk.sh` + Maven mirror init script): full CI suite passes on Linux.
- Lint's Kotlin analysis crashed now and then (owner's Windows run, once here; never on demand): lint now runs out
  of process (`android.experimental.runLintInProcess=false`), unproven. Swarm constants are guesses.
