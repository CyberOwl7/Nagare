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

### Fixed

- Logging in to AniList as a different account no longer deletes the library: the old account is logged out
  first and the library merges into the new one.
- An edit made while a sync is pulling the list is no longer overwritten.
- Torrents: smoother playback on fast lines, because moving forward no longer re-requests the whole read-ahead
  window for every piece. The end of the file (the seek index) is also fetched at start-up as intended, and the
  local stream server recovers from a failed connection instead of stopping.
- A stream addon that errors on one id (e.g. Kitsu) is still asked with the others (IMDb), and answers that
  already arrived are no longer reported as "Still loading".
- After the app is killed in the background, the player comes back to the episode it was on, not the one it was
  opened with. A slow "Next episode" lookup no longer replaces a source picked in the meantime.
- The screen can turn off again while the player is paused or shows an error (it stays on while a stream is
  being found).
- Less work while playing: the library no longer reloads every 5 s and the Activity tab at most once a minute,
  and the player screen no longer redraws everything four times a second. New-episode checks run several addons' lookups at once.
- A possible crash when a stream was stopped right after it started (switching sources quickly, backing out at
  once) is fixed.
- After a seek, the torrent stops spending bandwidth on the part of the video it jumped away from, and a stream
  abandoned by a seek frees its connection within a second instead of up to two minutes.
- An AniList edit made during a sync no longer restarts it from scratch; one more sync follows instead.
- "Downloaded" notifications no longer replace each other for different shows or long-running episodes, and
  tapping one opens the right episode.
- Start-up no longer waits up to a second on the image cache setting.
