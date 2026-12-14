# 2026-12-14 claude/project-thread-utlq40 (second branch)

The three issues the PR 74 review found outside it.

- **Batch downloads hours apart:** every manual download after the first of a batch torrent found it busy and
  returned `Result.retry()`, under a 15-minute exponential backoff. `DownloadWorker.awaitTorrentFree` now waits up to
  8 min (polling every 5 s, no notification) before retrying, and manual downloads back off linearly in 2-minute
  steps. Several waiting workers race when the torrent frees up; the losers retry (2, 4, 6… min). Untested on a device.
- **Downloads screen sizes:** `keptDownloads` (DownloadsScreen.kt, `KeptDownloadsTest`) shows each episode of a
  batch its recorded `sizeBytes` and counts each torrent once in the header. The delete dialog says when other listed
  episodes go with it (deleting deletes the whole torrent).
- **Handoff notes:** the 2026-12-13 vbfo04 notes and PR 74's are folded into docs/HANDOFF.md, as CLAUDE.md asks
  before a release.
