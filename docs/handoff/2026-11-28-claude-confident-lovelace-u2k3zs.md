# 2026-11-28 · claude/confident-lovelace-u2k3zs

Torrent speed-ups, per-network speed and limits, then on-device crashes and corrupt playback, and a debug mode.

## Decisions
- "Media picker keeps stopping": torrents moved from `externalCacheDir` to internal `cacheDir`.
- Fast engine crash, from 0.1.12's tombstone (no mmap, so try_signal no longer hid it): pc 0 in OpenSSL 3.5.5
  `evp_md_init_internal` (digest's `newctx` NULL) in libtorrent's hash job, a double free on another thread in the
  same ms. All libtorrent4j releases build OpenSSL `no-threads` (no locks, non-atomic refcounts); this libtorrent
  passes legacy EVP_sha1(), so every hash fetches the shared EVP_MD (≤2.1.0-32 had stateless OpenSSL 1.1.1). Owner
  chose our own build: `scripts/build-libtorrent4j.sh` (upstream's android.yml minus no-threads) → `jniLibs`; Java
  bindings stay upstream, version checked against LT4J_TAG. libtorrent threads are named after the starting one.
- Zeros on 0.1.11 (owner's log): a preload set its file to IGNORE, so blocks went to libtorrent's part file; open()
  re-wanted it, `part_file::export_file` hit EOF on a half-filled last slot (`partfile_write`), the file stayed at
  priority 0 and later blocks went to the part file too. Both back-ends export that way. Preloads now keep the file
  wanted and skip pieces; stream()/download() re-want all its pieces (unchanged file priorities keep piece ones).
- Slow start: preloads held to 4 KiB/s while another plays; `prioritize_partial_pieces`; `StartupHold` (≤45 s).
- Debug mode: `DebugLog` → `FileSink` (2 × 4 MB) + exits + logcat; hashes served pieces (`verify:`).
- Engine: alert mask cut to what's used; `request_queue_time` 1 s; deadlines only on the next ~8 MB and missing
  start-up pieces; `awaitFilePriorities` before piece priorities. Rejected: 7/6/4 priorities, `set_sequential_range`.
- Networks (owner chose): no location permission; ids hash gateway + subnet + DNS + domain, mobile = MCC+MNC; their
  limits override `TorrentSettings`. `NetworkSpeeds`: capacity = median of last 3 tests, else best stream, else
  Android's; swarm ≈ k × (seeders + 0.25 leechers)^0.7, k learned. Verdict: ≥2× smooth, ≥1.25 plays, ≥0.9 may buffer.

## Untested and open
- Self-built libtorrent4j and the threaded engine: untested on a phone; make the engine default once it holds up.
- `preloadInActive` still asks for pieces of a skipped file (part file); the stats loop overwrites the ERROR a
  `TorrentErrorAlert` sets, hiding file errors.
- Lint runs out of process (it crashed now and then in Gradle's), unproven; Swarm constants are guesses.
