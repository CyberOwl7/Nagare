### Fixed

- Torrent streams no longer fail a few seconds after starting with "The torrent may have too few peers". On
  Android the local stream server bound to the IPv6 loopback `::1`, and the player couldn't use the URL it was given.
  It now always uses `127.0.0.1`.
- Retry, and the next episode of the same batch torrent, no longer break the stream. Reopening a torrent right after
  closing it used to race its removal: the old torrent's files could be deleted under the new stream.
- Opening a torrent no longer reports every failure as "no reachable peers". Only a metadata timeout says that.
  Torrent errors show their own message, and a cancelled open is no longer shown as an error.

### Changed

- Playback errors are logged with their real cause (logcat tag `NagarePlayer`), since the on-screen message is only
  a guess from the error code.
- A closed torrent stays in the session for 3 seconds, so reopening it reuses it, and the swarm's seeds stay
  connected after the episode finishes downloading.
