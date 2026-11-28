### Changed

- Torrent streams download much faster on fast connections: disk writes and hash checks no longer run on the thread
  that talks to peers, and libtorrent no longer reports every downloaded block.
- Streams start and seek sooner: only the next few seconds are requested with deadlines, sequential download fetches
  the rest in order, and the pieces a player reads before the first frame stay first in line while it jumps between
  the file's start and end.

### Fixed

- The start of an episode wasn't always fetched first, and a preloaded next episode could fetch nothing: piece
  priorities set right after choosing the file were overwritten when libtorrent applied the file priorities.
