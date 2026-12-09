# 2026-12-09 · claude/exciting-hawking-8wnffj

Player resume, lock and keep-screen-on buttons, History sync button, hold-for-name on icon buttons.

## What changed and why

- **Player closed when coming back to the app.** `MainActivity` was `singleTask`: tapping the launcher icon after
  going home routed the launch to it and cleared every activity above it in the task, the player included, so the
  episode started over (stream search, new torrent, buffering). It's `singleTop` now; the launcher just brings the
  task back with the player on top. Side effect: a release notification or a `stremio://` link opened while the
  player is up opens the start screen over the player (Back returns to it) instead of closing the player.
- **Episode kept whole.** Direct (HTTP) streams go through `MediaCache`; its evictor is now `PinningCacheEvictor`
  (LRU, but never the playing episode's URL), so a long episode isn't evicted from its own start while it plays.
  Unpinned when it ends or the player finishes. Torrents were already on disk until closed.
- After a process death the saved (concrete) request is restored, so the player skips the stream search; with the
  pinned cache a direct stream resumes from disk.
- **Lock**: first top-bar action. `PlayerChrome.locked` swaps the gestures, controls, prompts and panels for
  `LockedOverlay`, which eats every touch; a touch shows the unlock button for 3 s. Back and keys (but volume) are
  swallowed too.
- **Keep screen on**: `AppSettings.keepScreenOn` (DataStore `keep_screen_on`, default off), toggled from the player's
  top bar. On: the window keeps the screen on while the player is open, paused included.
- **History sync**: `HistoryActions` in the Activity header while the History page shows (account linked only);
  runs `SyncRepository.sync()` directly, toasts the outcome, then reloads AniList's side.
- **Hold for name**: `ui/components/Hint` (Material 3 `TooltipBox`) around icon-only buttons: `BarButton`, the pill
  tab bars when icons only (main tabs, Library's lists), player top bar, seek ring and panels, and the app's other
  `IconButton`s.

## Untested on a device

All of it: the launcher-icon behaviour, the evictor under real playback, the lock overlay's touch handling over the
video, tooltips' long-press next to the player's own touch-and-hold gesture.

## Open

- A paused direct stream in the background has no foreground service (the media notification's service leaves the
  foreground when paused), so Android may still kill the process; the restore path above then applies.
