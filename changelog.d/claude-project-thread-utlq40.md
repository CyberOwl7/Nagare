### Fixed

- A stream that hiccups (a dropped connection, a read that timed out, a torrent piece slow to land, a few bad bytes)
  no longer stops with an error that Retry then plays past. The player retries a failed load quietly for longer,
  prepares the media again where it was, and if that keeps failing opens the stream again ("Reconnecting…"), as
  Retry does; the error shows only when all of that fails.
- A torrent piece that's in but not in the file yet no longer cuts the stream's response short.
- Downloading several episodes of a season batch no longer leaves the later ones waiting hours: each waits for the
  torrent to be free and then goes on.
- The Downloads screen no longer counts a batch torrent's size once per episode; deleting an episode of a batch says
  that the other episodes from it go too.
