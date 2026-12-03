### Added

### Changed

### Fixed

- Streaming: preloading the next episode of the batch that's playing no longer fetches it into libtorrent's part file, which could make that episode play zeros; opening it reuses the torrent instead.
- Streaming: reading a torrent episode's chapters no longer makes every player read look like a seek (deadlines cleared, the player's window dropped), so playback doesn't stall while chapters load.
- Streaming: the buffered-ahead figure counts from where playback is, not from the start of the current piece, so it no longer shows a full piece as buffered at its end.
- AniList: "Download from AniList" (Merge) while logged out or needing a new login says so without first importing a followed public list.
- AniList: a change AniList keeps refusing is given up on for good (until it's edited again), instead of being queued again by every later sync.
- Scripts: `run.ps1 publish -Ci` says how to drop the local release commit and tag when the push fails, and `publish` puts gradle.properties, CHANGELOG.md and changelog.d back when rolling the changelog or the release commit fails.
