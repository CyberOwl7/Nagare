### Added

- Settings → Torrents → Networks & speed: Nagare remembers each network (Wi-Fi by its router, mobile data by carrier,
  no location permission), records the speed streams reach on it, and can test its speed against Cloudflare's
  speed-test servers. It shows how many seeders each quality needs there and suggests download and upload limits,
  which apply whenever that network is in use.
- The stream list estimates how each torrent will play on the network in use (Smooth, Should play, May buffer, Too
  slow) from its seeders, size and the network's speed.
- The player's torrent status shows the swarm's seeders and leechers, and the upload rate.
- After a crash, Nagare shows a report at the next start that can be shared or copied.
- Settings → Debug: a debug mode that records what the player, the torrent engine and the local stream server do
  (and checks each played piece against its hash), and shares it with Android's record of recent crashes.

### Changed

- Torrent streams download much faster on fast connections: disk writes and hash checks no longer run on the thread
  that talks to peers, and libtorrent no longer reports every downloaded block.
- Streams start and seek sooner: only the next few seconds are requested with deadlines, sequential download fetches
  the rest in order, and the pieces a player reads before the first frame stay first in line while it jumps between
  the file's start and end.

### Fixed

- The start of an episode wasn't always fetched first, and a preloaded next episode could fetch nothing: piece
  priorities set right after choosing the file were overwritten when libtorrent applied the file priorities.
- Playing a torrent crashed Nagare and Android's "Media picker" a few seconds after it started loading: torrent
  files are now kept in Nagare's internal storage instead of shared storage, and the old folder is cleared.
- Torrent episodes played a few seconds and then turned corrupt: the disk engine reported pieces finished before
  they were written, and Nagare played them early. It now waits until each piece is in the file, and torrents use
  the plain disk engine again: Nagare crashed with the fast one.
- A stream started slowly while Nagare was fetching the start of another episode in the background: that episode
  now waits while another one plays and still needs data.
- Streams with many peers start sooner: peers finish the pieces they've started before starting new ones, so the
  player gets whole pieces earlier.
- Torrent streams start sooner: until the pieces needed for the first frame are in, Nagare downloads nothing else
  of the episode.
- Settings → Debug → Fast disk engine crashed Nagare: the torrent library's OpenSSL wasn't built for use from
  several threads, and the engine checks pieces on several at once. Nagare now ships its own build of the library
  with thread-safe OpenSSL. The engine also no longer memory-maps files, so any crash shows where it happened.
- A preloaded episode could play as garbage when started while its preload was still downloading: the preload
  now writes straight into the episode's file instead of libtorrent's side file, which failed to move it.
- Torrent episodes start, resume and seek much sooner: while the player waits for part of an episode, every peer
  is put on that part alone, as Stremio's engine does, so it no longer hangs on a few slow peers or competes with
  the rest of the episode. A resumed episode fetches where it resumes along with the file's start.
- The screen could turn off while an episode played.
- Nagare ran out of memory a few minutes into a fast torrent stream: the player's buffer could fill all of Nagare's
  memory. It now takes a quarter of it, about a minute of 1080p video; the rest of a torrent waits on disk.
- Torrent streams start sooner: the episode's first piece and its end, which the player reads first, come before
  the rest of its start, and the place a resumed episode continues from is found more reliably.
