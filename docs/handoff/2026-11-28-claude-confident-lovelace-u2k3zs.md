# 2026-11-28 · claude/confident-lovelace-u2k3zs

Torrent speed-ups, per-network speed and limits, then on-device crashes and corrupt playback, and a debug mode.

## Decisions
- Crash (owner, 2026-11-29: episode loads 2–5 s, then "Media picker keeps stopping" and Nagare closes): torrents
  moved from `externalCacheDir` (served by MediaProvider = "Media picker") to internal `cacheDir`. From symptoms
  + `CrashLog` report: that crash was SIGSEGV in Nagare's process (signaled, foreground).
- Corrupt playback + SIGSEGV again on 0.1.6 (owner): libtorrent's mmap back-end hashes blocks from its store buffer
  and reports a piece finished before they're written; `PieceReader` reads the file, gets zeros (also the Windows
  test failures). 0.1.7's POSIX fallback fixed it but was slow; now `PieceState` serves a piece only once
  `have_piece()` (true once written) says so; POSIX is a debug comparison (`posixDiskIo`). `read_piece` rejected:
  libtorrent4j gives only a native pointer. Untested on the phone.
- Debug mode: `DebugLog` (core:model) → `FileSink` in `filesDir/debug` (2 × 4 MB); `DebugMode.export` adds exits +
  logcat. Debug mode hashes each served piece (`verify:` lines). Settings line leaves out keys on purpose.
- Engine: alert mask cut to what's used; `request_queue_time` 1 s; deadlines only on the next ~8 MB and missing
  start-up pieces, which stay urgent across jumps; `awaitFilePriorities` before piece priorities; reader piece
  state is a `BitSet` from piece-finished alerts. Rejected: 7/6/4 priorities, `set_sequential_range`.
- Networks (owner chose): no location permission, so Wi-Fi/Ethernet/VPN ids hash gateway + subnet + IPv4 DNS +
  search domain (`NetworkIds`); mobile = MCC+MNC. Identical router defaults collide.
- Measuring (owner chose): streams' best 10 s rates (`SustainedRate`) + "Test speed" (speed.cloudflare.com).
- Estimates (`NetworkSpeeds`): capacity = median of last 3 tests, else best stream, else Android's estimate. Swarm
  ≈ k × (seeders + 0.25 leechers)^0.7, k learned (default 300 KB/s). Verdict: ≥2× smooth, ≥1.25 plays, ≥0.9 may buffer.
- Limits: per-network down/up override `TorrentSettings` (`setNetworkLimits`), applied by `NetworkSpeedTracker`
  from `NagareApp`. Suggestions: metered → 64 KiB/s up, 2× top bitrate down; else 80% up / 85% down of measured.

## Untested
- Gradle runs here (`scripts/setup-sdk.sh` + Maven mirror init script): full CI suite passes on Linux.
- Lint's Kotlin analysis crashed now and then (owner's Windows run, once here; never on demand): lint now runs out
  of process (`android.experimental.runLintInProcess=false`), unproven. Swarm constants are guesses.
