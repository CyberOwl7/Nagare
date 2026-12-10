### Changed
- From halfway through an episode, the next one is downloaded whole instead of only its first megabytes, so it
  starts at once and plays from disk. It waits until the episode being watched is fully downloaded, pauses on
  metered networks, skips itself when the disk is short of space (1 GB stays free), and is deleted if you play
  something else or leave the player (unless "Keep downloaded episodes" is on). The next episode of a batch
  torrent is fetched the same way by the stream itself.
