# 2026-12-22 claude/project-thread-c6zor1 (2)

Automatic copies of everything Nagare can't fetch again, with a way back when the original is damaged. Owner's ask: "automatic
setting backups and fallbacks", "the same for the database and all other information".

- **`AutoBackups`** (core/data `backup/`) is the one place for it. Something new that's kept in a file goes through `json()` or
  `preferences()`, not its own `File`. Copies are in `noBackupFilesDir/auto-backup`: a newest and an older one.
- **When**: preferences and JSON files with each change; the database 15 s after the start and when the app leaves the
  screen, at most once an hour and only if it changed. Each database copy is checked whole first.
- **What happens on damage**: preferences through DataStore's corruption handler; JSON on reading; the database while it opens
  (`openHelperFactory`, instead of Android deleting the file) or, found damaged while in use or while copying, at the next
  start (`repairAtStart`), with a dialog asking for that restart. The damaged database is kept in `auto-backup/damaged`.
- **An old database copy and AniList**: `DatabaseFiles.settleOutbox` keeps changes that were waiting in the copy from being sent
  over newer ones. Restores from Settings go through it too.
- **The AniList login** has no older copy, and logging out replaces the copy at once. The Tink keyset has a second copy; saving
  a login with an unreadable keyset starts a new one (before, logging in failed until the app's data was cleared).
- **Not copied, on purpose**: caches, artwork, torrent metadata and session state, widget entries, crash and debug logs. All of
  these are rebuilt.

Untested on a device: the keyset's fallback (Robolectric has no Android Keystore) and the two dialogs.
