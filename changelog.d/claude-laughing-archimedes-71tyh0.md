### Changed

- The ambient backdrop blurs frames off the main thread, so it no longer loads the UI thread during playback.
- Settings search and a few library reads do less work.

### Fixed

- Leaving a show page or the player no longer leaves some background lookups running.
- Retrying a torrent episode could have its files removed by a late close of the previous attempt.
- Clearing the cache while a torrent was opening could delete its files.
