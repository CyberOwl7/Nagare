### Fixed

- Backing out of an episode while it opened, or a failed open, could delete an episode that was downloaded or kept
  on disk; it now stays.
- Episodes downloaded in the background are kept after playing even if "Keep downloaded episodes" was turned off
  afterwards (it stays on while automatic downloads are on).
- A stream from an addon with a malformed torrent hash could crash the app when a show page opened; such streams
  are skipped.
- An episode could be counted twice in History, or its resume position go back, when two saves ran at once.
- A list entry whose change AniList refused for good stopped following AniList; it now takes AniList's entry
  again, including changes and removals made on the website.
- AniList or connection outages no longer count toward giving up on a change AniList refuses.
