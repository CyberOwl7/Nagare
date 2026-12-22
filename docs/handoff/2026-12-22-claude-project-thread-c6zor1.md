# 2026-12-22 claude/project-thread-c6zor1

Full review of every module (main at 4f1b94a), with the confirmed bugs fixed. What to know beyond the diff:

- **Changes kept off AniList** (`sync = false`) are recorded as `PendingSyncEntity.LOCAL`. The push skips them; the merge
  leaves both sides alone until they match again, then drops the record. Before, the next sync undid the change.
- **`AniListClient`**: a collection without `lists` is an error, never an empty list: the merge deletes what's missing.
- **Torrents**: what leaves the session goes through a `Teardown`; an open or preload of the same torrent takes it back or
  waits until it's really gone. Files are deleted by renaming them aside under the claim lock first.
- **Restore** (`BackupManager.applyPending`): two folders tell a killed restore's state. `restore-aside` is current data
  being moved out; it's renamed to `restore-replaced` once all of it is out, and only then is the backup moved in.
- **Player**: streams load whenever the activity is started *or* plays sound only in the background (`loads`).
- **Reviewed, left alone**: the DataStores have no corruption handler, so a corrupt settings file keeps the app from
  starting. Starting empty instead would log the user out and lose their settings silently; the owner's call.

Untested on a device: audio focus (music, calls), unplugging headphones, playback with the screen off (wake mode), the
next episode starting in the background, the message over the episode when the next one fails.

Torrent integration tests: every test seeds the *same* torrent and the engine looks for local peers, so two test JVMs on
one machine feed each other (seen: `start-up pieces stay first in line` failing because its pieces had arrived). Run
them one at a time, or each in its own network namespace (`unshare -rn`, with loopback brought up).
