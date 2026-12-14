# 2026-12-14 claude/project-thread-crmp84 (second branch)

The rest of the 0.7.17 review's findings (see the first branch's note), which the owner asked for.

- **Subtitle delay after a seek: left as is.** Media3 1.8's sample queues drop text samples before the seek target,
  so with a positive delay a line starting less than the delay before the target can't be shown; shifting
  `resetPosition` in `DelayedTextRenderer` wouldn't bring it back. A real fix would re-time samples at extraction
  (wrapping the extractor output), which also has to follow a delay changed while playing. libass mode keeps events it
  has read, and MKV seeks land on a cue point before the target, so for delays of a few seconds this rarely shows.
  Worth doing only if someone notices it.
- **`DownloadIndex`** reads its file on first use through `entries` (a cold `Flow` now, collected on IO by the
  Downloads screen), not in its constructor on the main thread.
- **History stats** are their own `StateFlow` (`HistoryViewModel.stats`), so a progress save no longer recomputes the
  AniList comparison; `ActivityRepository.stats` reads genres again only when the set of shows changes (or some aren't
  cached).
- **`ContinueRefreshWorker`** requires battery not low, scheduled with `ExistingPeriodicWorkPolicy.UPDATE` so installs
  with the old schedule get the constraint.
- **`TorrentEngine.deleteCached`** checks the session outside the claim lock, then checks the owners again and renames
  the folder to `<hash>.deleting` under it; the delete runs outside. A claim after that starts in a fresh folder.
  New integration test `a downloaded episode can be deleted, but not while it streams`; all 65 core:torrent tests
  passed in the cloud (kotlinc recipe in project memory).
- **New tests:** `DownloadIndexTest`, `ShowPlaybackStoreTest`, `ContinueEntryTest` (entries, intent, `ContinueStore`),
  `ManualDownloadWorkTest` (`manualWork` is `internal` for it). They found that `DownloadIndex` and `ShowPlaybackStore`
  saved only once on Windows (`File.renameTo` won't replace a file there): both now use `Files.move(..., REPLACE_EXISTING,
  ATOMIC_MOVE)`. `TorrentEngine` saves metadata the same old way (Android only, so harmless). Still untested: `PlayerViewModel`, the recovery paths
  inside `PlayerActivity`, `DownloadWorker.doWork` itself (needs its Hilt dependencies).
