### Added

- Player: new controls with −30/−10/−5 s and +5/+10/+30 s buttons, a seek bar that shows what's buffered,
  chapter marks and skippable parts, and a bubble with the time and chapter while scrubbing.
- Player: pick audio and subtitle tracks (or turn subtitles off), and style subtitles: size, colour, background,
  edges, bold and distance from the bottom.
- Player: chapters from MKV files appear on the seek bar, in a chapter list, and as a short pop-up when a new
  chapter starts.
- Player: "Skip opening/ending/recap" prompts from the file's chapters or from AniSkip, or skipping automatically
  (with Undo).
- Player: double tap the sides to seek 10 s (taps add up), swipe sideways to seek, up and down for brightness
  and volume, pinch to zoom.
- Player: Fit, Fill screen and Stretch, zoom up to 400%, and playback speed from 0.25× to 3×.
- Player: a button that saves the current frame as a PNG (Pictures/Nagare) with a Share action.
- Player: keyboard, remote and media-key controls.
- Background downloads of new episodes (Settings → Notifications): on Wi-Fi, optionally only while charging,
  with a progress notification; downloaded episodes play at once, without peers.

### Changed

- Player: the seek buttons sit on a ring around the play button (forward clockwise from the top, back
  counter-clockwise), and the bars, menus and panels keep more space from the screen's edges and corners.
- The player's controls adapt to the window: actions that don't fit go into a menu, buttons shrink on narrow
  screens and panels open from the side in landscape or from the bottom in portrait, so nothing is clipped.
- Faster torrents: peers that upload are unchoked by upload rate, uTP peers aren't throttled next to TCP ones,
  bigger receive buffers and faster DHT lookups.
- Kept torrents remember which pieces they have, so reopening one doesn't re-check the whole file.
- Direct (debrid) streams are cached on disk (512 MB), so seeking back and rewatching don't download again.
- Background downloads step aside the moment you start playing something else (before its stream is even
  found), resume as soon as you stop, and the notification shows "paused while you watch" right away.
