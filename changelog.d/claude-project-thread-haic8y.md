### Added
- The player says "Episode 6 completed" for a moment when an episode passes the point where it counts as watched, and the
  seek bar changes colour from then on (green, or gold with a green theme).

### Changed
- An episode counts as started only after it has played for 5 seconds. Until then its place, the History and the list stay
  as they were.

### Fixed
- A broken or wrong file, or a debrid service's short "being downloaded" clip, no longer counts as a watched episode when it
  ends (nor on AniList), and no longer starts the next one. The player says the file is too short and offers the other
  streams. Short means under a quarter of the show's episode length, so shows with episodes of a few minutes still count.
