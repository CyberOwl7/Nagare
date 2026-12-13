### Added

- The player remembers, per show, the audio and subtitle tracks you pick and whether subtitles are off. Tracks are
  found again by language, kind (full subtitles, signs and songs, commentary) and name, never by position, so another
  release with its tracks in a different order still gets the right one; when no track clearly matches, the automatic
  pick stays.
- The subtitle delay is remembered per show and release (release group, else the torrent); another release starts at 0.
- Sleep timer in the player (top bar or More): end of the episode (the next one doesn't start), or 15 to 90 minutes,
  fading the sound out before pausing.
- Load subtitles from a file on the phone (.ass, .ssa, .srt, .vtt) for the episode playing: Audio & subtitles → Load
  from a file.
- Drag with two fingers to move a zoomed picture.
- History shows time watched, episodes, shows, episodes a week lately and the most watched genres.
- The Continue watching widget and launcher shortcuts refresh every few hours in the background, and when a widget
  is placed.

### Changed

- The schedule starts with today: what already aired today, a "Now" line, then the rest of today and later days.
  When nothing airs today, it says so under Today.
- The streaming service's start and stop bookkeeping moved into its own class, with tests.

### Fixed
