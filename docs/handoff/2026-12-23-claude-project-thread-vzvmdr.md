# 2026-12-23 claude/project-thread-vzvmdr

Owner asked to fix the open bugs. GitHub had no open issues; the one known bug was the outbox's (see 7tbi72, 58vfra).

- Database version 4: `pending_sync` gained `thenLocal` and `waiting_*` (a whole library entry). HANDOFF.md, "AniList and
  sync", says how they work. `DatabaseFiles.settleOutbox` runs on files of any version, so it checks for them.
- `LibraryRepository` writes the entry and its outbox row in one transaction. `SyncRepository.push` reads both again
  just before each request, so an edit made while others were being sent isn't mixed up with the one queued.
- `SyncDao.complete` and `giveUp` go by the row as it is now, so a change made during a request keeps its own mark.
- Not tried on a phone.
