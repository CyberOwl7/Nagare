# 2026-11-28 · claude/confident-lovelace-u2k3zs

Torrent engine, debug mode, a UI after Ultraviolet's; backups, player notification/background settings, show logos.

## Decisions
- Torrents: own libtorrent4j build (thread-safe OpenSSL, `scripts/build-libtorrent4j.sh`); a native crash in it
  falls back to POSIX (NagareApp). `PieceHold` ≈ Stremio's critical pieces; player buffer = heap/4 (256 MB → OOM).
- UI: one HomeRoute, tabs Discover/Activity/Library (`HomeTab` order = bar order, stored by name). Swipe halves
  (`SwipeZones`); while bars show, their strips claim sideways drags in the Initial pass (`claimSideSwipes`), so
  rails underneath can't take them (vertical drags pass). Bars slide via graphicsLayer, no fades.
- "Fade into the centre" on back was read as the player activity's system close/predictive-back animation:
  `overrideActivityTransition` (34+) / `overridePendingTransition` slide it up/down; the NavHost was already slides.
- Backup (`core:data/backup`): zip of manifest (format, db version, SHA-256 each) + Room's db file (copied inside a
  transaction, log folded in, integrity-checked) + settings/networks DataStore files. Not the account (Keystore
  token). Restore is staged, applied in `NagareApp.attachBaseContext` before anything opens the data; replaced files
  go to `restore-previous/` (undo). Future versions: keep every Room migration (DatabaseMigrationTest), only add
  manifest fields with defaults, bump `FORMAT` only with a reader for older ones.
- Player: Media3 `MediaSession` (`PlayerSession`) shown by `PlaybackService` (MediaSessionService) when the
  notification is on, or always for background sound (Android needs the foreground). PiP buttons are RemoteActions
  via a not-exported receiver. DB v3 adds `logoUrl`/`fanartUrl` from ani.zip (Clearlogo, Fanart; `/icons/` and
  `/blank/` skipped); the 2→3 spec resets `mappingFetchedAt` so cached shows fetch them.

## Untested and open
- Nothing here ran on a phone: swipe strips vs rails, bar slides, player slide transitions with predictive back and
  rotation, the media notification's buttons (Media3 slots), background sound, PiP buttons, the loading screen,
  backup/restore and the restart (`makeRestartActivityTask` + exit).
- Not run (Maven Central 429 on Robolectric's jar): `core:data`/app tests (BackupManagerTest, DatabaseMigrationTest), lint.
- Two notifications while a torrent plays (streaming + media); could merge. Hidden shows still in "See all" grids.
  `core:torrent` tests flaky on desktop (upstream's desktop lib under the threaded engine).
