# Testing for issues (2027-01-01)

Owner asked for tests to look for issues. All tests and lint ran on main (7dfde12); one failed.

- "streams with the threaded disk engine" read 16 KiB of zeros: libtorrent's `have_piece()` is true before a piece is written
  (`piece_picker::have_piece` returns `passed_hash_check`). Fixed with `unwrittenPieces`, also where the piece list of a kept
  torrent is saved (a piece listed there is trusted unchecked later).
- Repeating that test about 25 times shows it on the old code (6 of 114 runs); 0 of 150 with the fix. Two tests written to
  hit it every time (a 40 MB file, 48 readers at once) never did, so they weren't kept.
- The same test once found stream stats left after `close()`, most likely a tick that was under way; `report` now drops those.

## The phone test's issues (same day)

Tried on the owner's Pixel 10 Pro with a debug build; owner: "Fix all and continue testing it all."

- Slow torrent start: measured with 30 seeders of uneven speed (1 MB/s together, 128 KiB pieces) in one network namespace,
  old against new: index read after 13.0 s → 2.9 s, resume point playing after 16.2 s → 8.2 s. With 512 KiB and 1 MiB pieces
  also faster; with 2 MiB pieces and 6 seeders the index took 3.8 s instead of 3.0 s, the whole start 8.6 s instead of 9.8 s.
- DTS and TrueHD level: see HANDOFF.md (`SurroundLiftProcessor`).
- Blurred sides black with "Video effect, GPU": cause not found. The copy is now read as opaque, which is a guess, and debug
  mode logs under `ambient` whether copies fail or are black.
- "Skip opening" on a chapter named Intro, 26 episodes a batch and downloads from torrents only are by design.
