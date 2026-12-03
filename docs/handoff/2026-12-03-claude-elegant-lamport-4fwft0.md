# 2026-12-03 claude/elegant-lamport-4fwft0

Fixes from a whole-codebase review (version 0.7.3, code 24).

- `TorrentEngine.preload` no longer preloads another file of the torrent that's streaming (`preloadInActive` removed): its pieces went to the part file while the file was skipped.
- Side readers: `RangeSource.peek` + `LocalStreamServer.PASSIVE_HEADER` (`X-Nagare-Passive`). `PlayerViewModel` sends it on chapter reads of torrent streams; `PieceReader` then neither moves its read position nor re-prioritizes or focuses.
- `PieceReader.bufferedAheadBytes` counts from `lastReadEnd`.
- `SyncRepository`: a SAVE refused `MAX_ATTEMPTS` times becomes a `REJECTED` tombstone row (skipped by push, not counted by `observeCount`), so the pull's `KeepLocalAndPush` doesn't re-queue it; a later edit replaces it. `downloadFromAniList(MERGE)` checks the login before `sync()`.
- `run.ps1 publish -Ci`: recovery hint when the push fails. A failure in `changelog.js`, `git add` or the release commit restores gradle.properties, CHANGELOG.md and changelog.d from HEAD (`Invoke-ReleaseStep`; the tree is checked clean at the start).
