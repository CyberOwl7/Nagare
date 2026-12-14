### Fixed

- A stream that hiccups (a dropped connection, a read that timed out, a torrent piece slow to land, a few bad bytes)
  no longer stops with an error that Retry then plays past. The player retries a failed load quietly for longer,
  prepares the media again where it was, and if that keeps failing opens the stream again ("Reconnecting…"), as
  Retry does; the error shows only when all of that fails.
- A torrent piece that's in but not in the file yet no longer cuts the stream's response short.
