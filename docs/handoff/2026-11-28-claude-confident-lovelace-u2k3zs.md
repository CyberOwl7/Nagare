# 2026-11-28 · claude/confident-lovelace-u2k3zs

Torrent throughput, start-up and seek latency (owner: slow starts/seeks, a few MB/s on Gigabit). Based on reading
libtorrent RC_2_0 sources, not on a device.

## Decisions
- `setDefaultDiskIO` (mmap on 64-bit, POSIX on 32-bit): the POSIX back-end does every block write, piece hash and
  upload read on the network thread, with an fopen/fclose per 16 KiB block.
- Alert mask cut to error/status/storage/piece progress/port mapping, re-applied after `session.start`
  (SessionManager forces all categories there). `request_queue_time` 1 s: deadline requests only go to peers with
  < 2 s queued.
- Deadlines only on the next ~8 MB (`Swarm.urgentPieces`) and missing start-up pieces. Sequential mode skips
  top-priority pieces in its cursor loop and picks them early only if they sort first (availability × (8 − prio)),
  so the old 24–192 MB deadline window was left to libtorrent's once-a-second time-critical pass.
- Read-ahead window raised only while pieces before it are missing (after a forward jump); else sequential order.
- Start-up pieces stay urgent across jumps (ExoPlayer reads header → cues → header). Jumps clear deadlines on
  purpose: libtorrent then cancels stale requests.
- `prioritizeFiles` applies when its disk job returns and rewrites all piece priorities: `awaitFilePriorities`
  waits for `filePriorities()` to match before piece priorities/deadlines (stream, preload).
- Readers' piece state is a `BitSet` fed by piece-finished alerts (`handle.havePiece` blocks on the network
  thread); waiting readers recheck the handle every ~400 ms.

## Rejected
- Non-sequential with priorities 7/6/4: random picks below 4 pieces, priority only weighed against availability.
- `set_sequential_range` (libtorrent4j patch, semantics unknown); priority 0 behind the read position ("finished").

## Untested
- Gradle blocked (Maven Central 429). Built core:model/core:torrent with kotlinc 2.4.21; all 37 core:torrent
  tests pass. Not run: app build, lint, other modules. Run `scripts/check.sh` before merging.
- New preload test fails without the fix (IGNORE, 3/3); the stream-side one passes either way (a blocking call
  there hides the race).
- On a device: throughput, mmap on Android storage, start/seek times; compare with 0.1.1 on the same torrent.
  Upload stays unlimited (a cap may help on asymmetric lines or busy Wi-Fi).
