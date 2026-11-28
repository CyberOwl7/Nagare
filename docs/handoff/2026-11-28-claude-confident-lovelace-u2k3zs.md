# 2026-11-28 · claude/confident-lovelace-u2k3zs

Torrent throughput/start-up/seek fixes, then per-network speed, stream outlook and limits. Nothing ran on a device.

## Decisions
- Engine: `setDefaultDiskIO` (POSIX back-end did all disk I/O and hashing on the network thread); alert mask cut
  to what's used, re-applied after `session.start`; `request_queue_time` 1 s; deadlines only on the next ~8 MB and
  missing start-up pieces (sequential mode skips top-priority pieces unless they sort first); read-ahead raised only
  past missing pieces; start-up pieces stay urgent across jumps; `awaitFilePriorities` before piece priorities;
  reader piece state is a `BitSet` from piece-finished alerts. Rejected: non-sequential 7/6/4 priorities,
  `set_sequential_range` (semantics unknown), priority 0 behind the read position.
- Networks (owner chose): no location permission, so Wi-Fi/Ethernet/VPN ids hash gateway + subnet + IPv4 DNS +
  search domain (`NetworkIds`); mobile = MCC+MNC. Identical router defaults collide.
- Measuring (owner chose): streams' best 10 s download/upload (`SustainedRate`, ≥ 15 s, marked capped near the
  network's limit) + a "Test speed" button against speed.cloudflare.com (~25 MB down, 10 MB up, 8 s cap each,
  4/3 connections, `Accept-Encoding: identity`, no HTTP cache). Confirm dialog on metered networks.
- Estimates (`NetworkSpeeds`): capacity = median of last 3 tests (60 days), else best stream (a lower bound), else
  Android's link estimate. Swarm ≈ k × (seeders + 0.25 leechers)^0.7, k learned from streams not held back by
  the line (default 300 KB/s). Verdict by expected/needed: ≥2 smooth, ≥1.25 should play, ≥0.9 may buffer.
  Torrentio gives no leechers, so the stream list uses seeders only; the player shows trackers' counts live.
- Limits: per-network download/upload override `TorrentSettings` in the engine (`setNetworkLimits`), applied by
  `NetworkSpeedTracker` (started in `NagareApp`) so background downloads get them too. Suggestions: metered →
  64 KiB/s up, 2× the max quality's bitrate down; else 80% of measured up / 85% of down, none above ~400 Mbit/s.

## Untested
- Gradle blocked (Maven Central 429), no Android SDK. kotlinc 2.4.21: core:model (75), SpeedTestClient (3),
  core:torrent (38) tests pass; store/monitor/tracker type-check against android-36 `android.jar`. Not compiled:
  Compose screens (`NetworksScreen`, Details badge, Settings row), Hilt graph, lint. Run `scripts/check.sh`.
- The swarm model's constants are guesses: compare estimates with real streams, tune `SWARM_EXPONENT`/k.
