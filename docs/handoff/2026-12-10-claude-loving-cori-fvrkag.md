# 2026-12-10 · claude/loving-cori-fvrkag
Whole-file pre-download of the next episode from half-way through the current one. Combines PRs #63 (base), #64 and
#62, which built the same feature; #62 and #64 were closed in favour of this one.

## Decisions
- `TorrentEngine.preload(whole = true, allowed)`: the whole file, `SEQUENTIAL_DOWNLOAD`, start-up pieces (first 8 MB
  + end) at top priority. In order rather than rarest first (#64): pressing "Next episode" before it's complete
  still plays from the start without waiting.
- Held to a trickle like any preload while another torrent opens or streams and isn't complete, and also while
  `allowed()` is false (the coordinator passes `!isMetered()`).
- Needs the file's remaining bytes + 1 GiB free (`MIN_FREE_BYTES`), else it stays a head-only preload.
- Its own slot (`MAX_WHOLE_PRELOADS` = 1, on top of `MAX_PRELOADS`), so a show page's preload never evicts it.
  It takes a plain preload of the same torrent over (claim, join its add, then cancel its job).
- Stays in the session until complete (cap `WHOLE_PRELOAD_MAX_MS`, 2 h; `wholePreloadMaxMs` in tests), then the
  plain 10-minute TTL. Once complete, its files are kept and spared by the cache trim (`spare = true`), like a
  `download()`.
- `PlayerViewModel` triggers at `durationMs / 2` (`preloadAtMs`), remembers the request and `cancelPreload`s it when
  another episode or source plays, or in `onCleared`. A retry or source switch of the same episode keeps it. A
  cancelled complete one is kept; only an incomplete one's data goes (unless files are kept).
- Not taken from #62: the next episode of the same batch torrent fetched by the playing stream (`nextFile`). It
  rewrites file priorities in the stream's stats loop, near the old part-file bug; worth its own PR, tested on a device.
- Direct (HTTP/debrid) streams are still not pre-downloaded (would need a Media3 `CacheWriter`).

## Untested
- On a device: all of the above (metered switch, disk check, real swarm speeds).
