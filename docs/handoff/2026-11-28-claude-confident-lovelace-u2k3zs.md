# 2026-11-28 · claude/confident-lovelace-u2k3zs

Torrent throughput/start-up/seek fixes, per-network speed, stream outlook and limits, then the "Media picker" crash.

## Decisions
- Crash (owner, 2026-11-29: episode loads 2–5 s, then "Media picker keeps stopping" and Nagare closes): torrents
  moved from `externalCacheDir` (served by MediaProvider = "Media picker") to internal `cacheDir`. From symptoms
  only: if it recurs, `CrashLog`'s start-up report says what happened; fallback: back to POSIX disk I/O.
- Engine: `setDefaultDiskIO` (POSIX back-end did all disk I/O and hashing on the network thread); alert mask cut
  to what's used, re-applied after `session.start`; `request_queue_time` 1 s; deadlines only on the next ~8 MB and
  missing start-up pieces (sequential mode skips top-priority pieces unless they sort first); read-ahead raised only
  past missing pieces; start-up pieces stay urgent across jumps; `awaitFilePriorities` before piece priorities;
  reader piece state is a `BitSet` from piece-finished alerts. Rejected: 7/6/4 priorities, `set_sequential_range`.
- Networks (owner chose): no location permission, so Wi-Fi/Ethernet/VPN ids hash gateway + subnet + IPv4 DNS +
  search domain (`NetworkIds`); mobile = MCC+MNC. Identical router defaults collide.
- Measuring (owner chose): streams' best 10 s rates (`SustainedRate`, ≥ 15 s, capped flag) + "Test speed" against
  speed.cloudflare.com (~25 MB down, 10 MB up, 8 s cap each, no compression/cache); confirm on metered networks.
- Estimates (`NetworkSpeeds`): capacity = median of last 3 tests (60 days), else best stream (a lower bound), else
  Android's link estimate. Swarm ≈ k × (seeders + 0.25 leechers)^0.7, k learned from streams not held back by
  the line (default 300 KB/s). Verdict by expected/needed: ≥2 smooth, ≥1.25 should play, ≥0.9 may buffer.
- Limits: per-network down/up override `TorrentSettings` (`setNetworkLimits`), applied by `NetworkSpeedTracker`
  from `NagareApp`. Suggestions: metered → 64 KiB/s up, 2× top bitrate down; else 80% up / 85% down of measured.

## Untested
- Gradle runs here (`scripts/setup-sdk.sh` + Maven mirror init script): full CI suite passes on Linux.
- Owner's Windows `check.ps1`: 3 integration tests read zeros for finished pieces: `PieceReader` reads the file,
  which Windows doesn't keep in step with libtorrent's mmap writes. Windows now uses POSIX disk I/O
  (`MAPPED_WRITES_VISIBLE_TO_READS`); not rerun there yet. Shared storage on Android likely had the same gap.
- Lint's Kotlin analysis crashed now and then (owner's Windows run, once here; never on demand): lint now runs out
  of process (`android.experimental.runLintInProcess=false`), unproven. Swarm constants are guesses.
