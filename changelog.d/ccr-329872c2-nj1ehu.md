### Added

### Changed

- Releases publish only the arm64-v8a APK (64-bit ARM phones); 32-bit, x86 and universal APKs are no longer built.
- "Artwork downloads at once" applies at once, without restarting the app, and artwork already downloaded no longer waits behind new downloads.

### Fixed

- The schedule no longer fetches past releases as soon as it opens, and no longer jumps away from the closest airing when they arrive.
- Coming back to the schedule from a show keeps your place instead of jumping to the latest past release.
- With many shows or a long "Past releases" window, the schedule now leaves out the oldest past releases instead of the most recent ones.
- Searches typed over and artwork scrolled away no longer hold up the next requests, and cached responses are no longer slowed by request limits.
- Artwork no longer fills the app's network cache, so other cached data is kept longer.
