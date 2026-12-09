# 2026-12-09 · claude/festive-gauss-ia2sh4
Fixes for 13 findings of a whole-codebase review; the handoff notes up to 2026-12-09 folded into docs/HANDOFF.md.

## Decisions
- `download()` joins a preload's pending add and cancels the preload only after it (as `open()` does); cancelling
  first left the torrent added later with no owner.
- `DownloadWorker` retries (same cap as failures) when `download()` returns false: busy torrent or taken over.
- `inUseHashes` also spares torrents still in the session, so `clearCache`/`trimCache` can't race an owner's
  release-then-remove.
- Release notifications are keyed by tag `release-<id>[-reminder]` and the episode as id.
- With no alert statuses ticked, "Remind me" shows go into `plan()` as CURRENT and other library shows are muted.
- `ActivityRepository` now takes `SettingsRepository`; the feed rebuilds when the completion threshold changes.
- The media session sees the player through a `ForwardingPlayer` whose seeks use the current seek step.
- Not changed: preload eviction with a null job (every `preload()` runs on the main thread, so older preloads
  always have their job) and `PlaybackCoordinator`'s early release (the only caller, `onCleared`, comes with
  `viewModelScope`'s cancellation, which cancels the prepare at once).

## Untested
- On a device: the session/PiP seek step, notification tags, the backup size cap on a real restore.
- No test for `ReleaseRepository`'s empty-status path, `DownloadWorker`'s retry or the engine changes beyond the
  existing integration tests (the review's races need precise timing).
