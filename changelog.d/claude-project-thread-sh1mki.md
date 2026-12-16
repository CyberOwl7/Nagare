### Added

- Update check: Nagare looks for a new version on GitHub twice a day at most and offers it (Download, or Skip this
  version); Settings → About has Check for updates.
- Find subtitles online in the player's Audio & subtitles panel: the subtitles your addons offer for the episode,
  including a subtitles addon such as OpenSubtitles, which can now be added in Stream sources.
- A notification when a background download gives up (no room on the phone, or it kept failing).

### Changed

- Stream addons on your home network (plain `http://` addresses) work.
- Background downloads stop when the torrent stops with an error or gets nothing for 10 minutes, and check for free
  space first, instead of waiting until Android stops them.

### Fixed

- A tap on the Airing today or Continue watching widget could open another show when both widgets were placed.
- A show's "Rate it?" card could come back after being closed, once many had been closed.
- Other apps can no longer start an episode through Nagare (opening a show page still works).
