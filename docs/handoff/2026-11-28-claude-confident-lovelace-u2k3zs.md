# 2026-11-28 · claude/confident-lovelace-u2k3zs

Torrent speed-ups, per-network speed and limits, then on-device crashes and corrupt playback, and a debug mode.

## Decisions
- "Media picker keeps stopping": torrents moved from `externalCacheDir` to internal `cacheDir`.
- Fast engine crash (0.1.12 tombstone; no mmap, so try_signal no longer hid it): OpenSSL `evp_md_init_internal` in
  a hash job. libtorrent4j builds OpenSSL `no-threads`; libtorrent hashes via shared EVP_MD refcounts on several
  threads. Owner chose our own build: `scripts/build-libtorrent4j.sh` → `jniLibs`; Java bindings stay upstream
  (version checked against LT4J_TAG). libtorrent threads are named after the thread that started them.
- Zeros on 0.1.11: a preload's IGNORE file put blocks in the part file; `export_file` hit EOF on a half-filled last
  slot, the file stayed at 0. Preloads keep the file wanted and skip pieces; stream()/download() re-want all pieces.
- Loading (0.1.13 log: 22 s to the first frame at a 38 s resume; a seek's piece 12 s, a piece 10 s on 2 blocks):
  `PieceHold` sets the file's other pieces to 0 while the player waits (start-up, a jump to a missing piece, 1 s
  waiting), so idle peers re-ask stuck blocks (end-game; ≈ Stremio/torrent-stream's critical pieces + hot-swap,
  enginefs read). Resume: `Swarm.resumePieces` guesses the offset from position/duration. Preloads held to 4 KiB/s.
- Debug mode: `DebugLog` → `FileSink` (2 × 4 MB) + exits + logcat; hashes served pieces (`verify:`).
- Engine: alert mask cut to what's used; `request_queue_time` 1 s; deadlines only on the next ~8 MB and missing
  start-up pieces; `awaitFilePriorities` before piece priorities. Rejected: 7/6/4 priorities, `set_sequential_range`.
- Networks (owner chose): no location permission; ids hash gateway + subnet + DNS + domain, mobile = MCC+MNC. Swarm
  ≈ k × (seeders + 0.25 leechers)^0.7, k learned; verdict ≥2× smooth, ≥1.25 plays, ≥0.9 may buffer.

## Untested and open
- On a phone: `PieceHold` (hold churn? choking by leechers that lack the held pieces), the resume guess, the
  window keep-screen-on flag (cause of the screen going off unconfirmed: was the view's flag). Threaded engine:
  no crash reported on 0.1.13; make it the default once it holds up.
- `preloadInActive` still asks for pieces of a skipped file (part file); the stats loop overwrites the ERROR a
  `TorrentErrorAlert` sets, hiding file errors.
- Lint runs out of process (it crashed now and then in Gradle's), unproven; Swarm constants are guesses.
