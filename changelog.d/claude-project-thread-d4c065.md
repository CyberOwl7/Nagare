### Added
- Downloaded episodes play straight from disk without looking for streams first, so they start at once and also play offline, or on mobile data with torrents set to Wi-Fi only.
- Deleting one downloaded episode of a season torrent leaves the season's other episodes alone.

### Changed
- Episodes you download yourself stay until you delete them. They no longer count towards the episode cache limit, which still covers automatic downloads and what streaming keeps; what isn't a download goes first.
- Three episodes download at a time instead of a whole season at once, so the first ones are ready sooner.
- Downloads moved out of the folder Android empties when storage runs low. What's already on the phone moves along.

### Fixed
- Downloading a long season deleted its earlier episodes once it was past the cache limit.
- Several downloads together could fill the storage, as each checked the free space without counting the others.
- A download interrupted by Nagare being closed fetched again what it already had.
- Opening a kept episode of a season torrent could re-check the whole torrent first.
- Half-fetched episodes counted at their full size towards the cache limit and in "Episodes on disk".
- Streams left behind by a crash stayed on disk; they're deleted after a day.
- A long direct (debrid) stream could fill the storage; its oldest part now makes room.
