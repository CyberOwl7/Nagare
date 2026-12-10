### Added

### Changed
- Once an episode is half watched, the next one is downloaded whole in the background (on unmetered networks, with
  "Preload the next episode" on), instead of only its first megabytes near the end, so it starts at once and plays
  without waiting for peers. The episode being watched still comes first: the download is held back while it's
  still downloading.

### Fixed
