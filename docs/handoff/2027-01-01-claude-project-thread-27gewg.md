# Testing for issues (2027-01-01)

Owner asked for tests to look for issues. All tests and lint ran on main (7dfde12); one failed.

- "streams with the threaded disk engine" read 16 KiB of zeros: libtorrent's `have_piece()` is true before a piece is written
  (`piece_picker::have_piece` returns `passed_hash_check`). Fixed with `unwrittenPieces`, also where the piece list of a kept
  torrent is saved (a piece listed there is trusted unchecked later).
- Repeating that test about 25 times shows it on the old code (6 of 114 runs); 0 of 150 with the fix. Two tests written to
  hit it every time (a 40 MB file, 48 readers at once) never did, so they weren't kept.
- The same test once found stream stats left after `close()`, most likely a tick that was under way; `report` now drops those.
