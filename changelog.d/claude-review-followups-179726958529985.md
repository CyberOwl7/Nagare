### Fixed

- Deleting a download at the moment it starts again no longer leaves that download without its files.
- Per-show track and subtitle-delay choices, and the Downloads list, are saved reliably after the first change (saving replaced the old file in one step only on some systems).

### Changed

- History's numbers no longer redo the whole AniList comparison on every progress save, and read the shows' genres only when the shows change.
- The Downloads list reads its record off the main thread.
- The Continue watching widget's refresh waits while the battery is low.
