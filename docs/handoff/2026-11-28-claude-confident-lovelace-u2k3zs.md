# 2026-11-28 · claude/confident-lovelace-u2k3zs

Torrent speed-ups, per-network speed and limits, then on-device crashes and corrupt playback, and a debug mode.

## Decisions
- "Media picker keeps stopping": torrents moved from `externalCacheDir` to internal `cacheDir`.
- Fast engine SIGSEGV (0.1.8, 0.1.11; POSIX fine), no tombstone: libtorrent's try_signal handler (set on first
  mapped-file access) replaces debuggerd's. libtorrent4j 2.1.0-39 = libtorrent master "2.1.0.0". The threaded
  back-end now has `mmap_file_size_cutoff` = max, `disk_write_mode` = always_pwrite: nothing mapped, try_signal never
  set, so a remaining crash leaves a backtrace. Cause unproven; hardened_malloc (GrapheneOS) logged 4 double frees on
  DefaultDispatcher threads (11-29), unexplained. Setting renamed `threadedDiskIo` (same DataStore key).
- Zeros on 0.1.11 (owner's log): a preload set its file to IGNORE, so blocks went to libtorrent's part file; open()
  re-wanted it, `part_file::export_file` hit EOF on a half-filled last slot (`partfile_write`), the file stayed at
  priority 0 and later blocks went to the part file too. Both back-ends export that way. Preloads now keep the file
  wanted and skip pieces; stream()/download() re-want all its pieces (unchanged file priorities keep piece ones).
- Slow start (logs): preloads held to 4 KiB/s while another torrent plays; `prioritize_partial_pieces`; `StartupHold`
  keeps the file's other pieces at 0 until start-up pieces are in (or a jump, or 45 s).
- Debug mode: `DebugLog` → `FileSink` (2 × 4 MB) + exits + logcat; hashes served pieces (`verify:`).
- Engine: alert mask cut to what's used; `request_queue_time` 1 s; deadlines only on the next ~8 MB and missing
  start-up pieces; `awaitFilePriorities` before piece priorities. Rejected: 7/6/4 priorities, `set_sequential_range`.
- Networks (owner chose): no location permission; ids hash gateway + subnet + DNS + domain, mobile = MCC+MNC; their
  limits override `TorrentSettings`. `NetworkSpeeds`: capacity = median of last 3 tests, else best stream, else
  Android's; swarm ≈ k × (seeders + 0.25 leechers)^0.7, k learned. Verdict: ≥2× smooth, ≥1.25 plays, ≥0.9 may buffer.

## Untested and open
- Threaded engine without mmap: only desktop tests; make it the default once it holds up on the phone.
- `preloadInActive` still asks for pieces of a skipped file (part file); the stats loop overwrites the ERROR a
  `TorrentErrorAlert` sets, hiding file errors.
- Lint runs out of process (it crashed now and then in Gradle's), unproven; Swarm constants are guesses.
