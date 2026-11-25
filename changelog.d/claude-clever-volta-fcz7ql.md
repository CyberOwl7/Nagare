### Added

- Tapping an episode starts the best stream right away (the one used last for it, if still listed). Hold the
  episode, the sources button next to Play, or a Continue watching thumbnail to pick the source yourself.
- The player has a sources button to switch streams mid-episode, resuming where you were. When a stream finds no
  peers or downloads slower than the video needs, it offers the next best one.
- New-episode notifications: when an episode airs, optionally a reminder before it airs, and when a stream meets
  your thresholds (quality, seeders, preferred groups). Mute a show with the bell on its page.
- A Schedule screen: what airs over the next two weeks for shows in your library.
- A customizable Discover feed: show, hide and reorder rows, pin genre rows, and show or hide shows already in
  your library.
- Size options (Compact, Standard, Comfy), a floating tab bar, and a floating Continue watching bar on Discover and
  Library.
- Region settings: 12- or 24-hour clock and the date format, independent of the language.
- Cache limits with presets or a custom value, for kept episodes (including no limit) and for artwork.
- Swipe sideways between Library statuses, and swipe an episode to mark it watched.

### Fixed

- Torrent streams no longer fail a few seconds after starting with "The torrent may have too few peers". On
  Android the local stream server bound to the IPv6 loopback `::1`, and the player couldn't use the URL it was given.
  It now always uses `127.0.0.1`.
- Retry, and the next episode of the same batch torrent, no longer break the stream. Reopening a torrent right after
  closing it used to race its removal: the old torrent's files could be deleted under the new stream.
- Opening a torrent no longer reports every failure as "no reachable peers". Only a metadata timeout says that.
  Torrent errors show their own message, and a cancelled open is no longer shown as an error.

### Changed

- Faster torrent starts and higher speeds on fast lines: up to 400 connections by default (1000 in Settings),
  quicker connection bursts, every tracker asked at once, deeper request queues, extra public trackers (can be
  turned off), the DHT routing table saved between runs, and the session started when a show page opens.
- The read-ahead window grows with the download rate (24 to 192 MB), and the first 4 MB plus the file's last
  pieces are fetched first. The player buffers up to 150 s and starts after 1.5 s of data.
- "Like the phone" times now follow Android's 24-hour switch; before, English always showed a 12-hour clock.

- Playback errors are logged with their real cause (logcat tag `NagarePlayer`), since the on-screen message is only
  a guess from the error code.
- A closed torrent stays in the session for 3 seconds, so reopening it reuses it, and the swarm's seeds stay
  connected after the episode finishes downloading.
