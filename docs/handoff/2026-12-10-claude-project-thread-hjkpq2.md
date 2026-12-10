# 2026-12-10 · claude/project-thread-hjkpq2
Whole-file pre-download of the next episode from halfway through the current one.

## Decisions
- `TorrentEngine.preload(whole = true, allowed)`: the whole file, sequential, start-up pieces at top priority. Same
  hold rule as head preloads (trickle while another torrent opens or streams and isn't complete), so the episode
  being watched always comes first; also held while `allowed()` is false (the coordinator passes `!isMetered()`).
- A head-only preload of the same torrent (the show page's) is upgraded in place, not replaced: cancelling it would
  race its own removal.
- Complete: `AUTO_MANAGED` off and paused until played; TTL 60 min (`WHOLE_PRELOAD_TTL_MS`) instead of 10.
- Disk: needs the file's remaining bytes plus 1 GiB (`MIN_FREE_BYTES`) free, else it stays head-only.
- Same-torrent batch: the streaming torrent gets `TorrentStream.nextFile`; once the playing file is complete the stats
  loop sets both files' priorities (rewriting piece priorities then costs playback nothing). The next open reclaims
  the handle within the 3 s grace.
- `PlayerViewModel` triggers at `durationMs / 2` (was the last 5 min or fifth), remembers the request, and
  `cancelPreload`s it when another episode or source plays, or in `onCleared`. A retry or source switch of the same
  episode keeps it. `cancelPreload` only touches a `Preload` owner, never a stream.
- Direct (HTTP/debrid) streams are not pre-downloaded: they'd need a Media3 `CacheWriter` into `MediaCache`
  (512 MB, one pinned URL). Not started.

## Untested
- Not compiled in this session: the cloud container couldn't reach dl.google.com. New integration tests in
  `TorrentEngineIntegrationTest` (whole preload, upgrade, held while not allowed, cancel, batch next file).
- On a device: everything above.
