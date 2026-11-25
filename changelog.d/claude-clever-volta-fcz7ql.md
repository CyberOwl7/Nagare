### Fixed

- Torrent streams no longer fail a few seconds after starting with "The torrent may have too few peers". On
  Android the local stream server bound to the IPv6 loopback `::1`, and the player couldn't use the URL it was given.
  It now always uses `127.0.0.1`.

### Changed

- Playback errors are logged with their real cause (logcat tag `NagarePlayer`), since the on-screen message is only
  a guess from the error code.
