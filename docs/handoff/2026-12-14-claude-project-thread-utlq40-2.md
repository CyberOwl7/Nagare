# 2026-12-14 claude/project-thread-utlq40 (second branch)

The three issues the PR 74 review found outside it.

- **Batch downloads hours apart:** every manual download after the first of a batch torrent found it busy and
  returned `Result.retry()`, under a 15-minute exponential backoff (and each wait counted towards `MAX_ATTEMPTS`).
  `DownloadWorker.requeue` now enqueues a copy of itself with a 1-minute initial delay, appended to its own unique work
  (`APPEND_OR_REPLACE`), and returns success: no backoff, a fresh attempt count, no notification flash. An in-worker
  wait was tried first and dropped in review (it ate WorkManager's 10-minute budget and showed rows as "Starting…").
  Untested on a device.
- **Downloads screen sizes:** `keptDownloads` (DownloadsScreen.kt, `KeptDownloadsTest`) shows each episode of a
  its recorded `sizeBytes` (an older entry without one: what the torrent holds beyond the others' sizes) and counts
  each torrent once in the header. The delete dialog says when other listed
  episodes go with it (deleting deletes the whole torrent).
- **Handoff notes:** the 2026-12-13 vbfo04 notes and PR 74's are folded into docs/HANDOFF.md, as CLAUDE.md asks
  before a release.
