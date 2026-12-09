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

## Second pass (review of the above)
- Version 0.7.6 (code 27): the PR was merged on the owner's standing auto-merge request.
- `download()` cancels a pending metadata wait only while it still owns the hash (under `claimLock`).
- An add given up on while `async_add_torrent` was pending: `dropLateAdd` watches up to 10 s for the handle and
  hands it to a `Teardown` if nobody owns the hash by then (no alert parsing: hybrid hashes made that risky).
- Busy torrents: `DownloadWorker` checks `TorrentEngine.downloadBusy` before going to the foreground, and busy
  retries aren't capped (backoff tops out at 5 h). Failures still count every attempt, busy ones included.
- Release notifications also cancel the pre-0.7.6 id (tag null) of the same episode; drop that once the next
  release (0.7.7) has shipped.
- The session's player (`SessionPlayer`) tells its listeners when the seek step changes.
- `BackupArchive.write` refuses more than `MAX_UNPACKED_BYTES`, the same cap `read` enforces.
- "Remind me" with no statuses ticked lives in `ReleaseAlerts.forReminders` (tested in `ReleaseAlertsTest`).

## Untested
- On a device: the session/PiP seek step, notification tags, the backup size cap on a real restore.
- Tests added later the same day: a stream taking over a failing download, an add given up on before it landed
  (40 cancels at 0–3 ms; it only fails without the fix when one lands in the add's window), a download of a torrent
  being streamed, and `StepSeekPlayer` (the session's player, moved out of `PlayerActivity` for this). The late-add
  test crashed the test JVM: the add watchers kept calling libtorrent after `TorrentEngine.stop()`. `stop()` now
  cancels the engine's remaining coroutines first, and `findHandle` skips a stopped session (the app never calls
  `stop()`, so only tests saw it).
- Still no test, and why: `DownloadWorker` and `ReleaseNotifier` themselves (libtorrent and Robolectric can't share
  a test JVM, and the app has no mocking library: the engine side of the busy check is tested in core:torrent);
  `inUseHashes` sparing an unowned torrent and `LocalStreamServer`'s interrupt (the first needs a race no test can
  arrange, the second a server stopped mid-read). The completion threshold is tested through `ProgressRules` and
  `ActivityRepository.sameForFeed`; the view-model wiring isn't.
- Version 0.7.7 (code 28): this second PR also changed shipped files after the bump to 0.7.6, which was never
  released.
