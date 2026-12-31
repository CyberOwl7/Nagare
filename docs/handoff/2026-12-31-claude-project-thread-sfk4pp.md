# 2026-12-31 claude/project-thread-sfk4pp

Owner asked: "Run a full simplify." Read as every module, for duplication, dead code and needless complexity; no features
and no bug hunt.

- New shared pieces: `ConfirmDialog` (ui/components), `SyncDao.queueSave` / `queueDelete` (the one rule for what waits in the
  outbox), `inParallel` (core:data), `JsonObject.objects` (core:net), `ProgressRules.endings`, `Stream.isInstant`.
- `PullToDismiss` uses the sheets' `DismissDrag`. A page already on its way out no longer follows the finger. Tested by
  `PullToDismissTest`; try the feel on a phone.
- `AddonRepository.refreshAll` asks all sources at once.
- `MediaCache` and `PinningCacheEvictor` have a file of their own. `AnimeDao.updateArt` is part of `updateMapping`.
- Left alone: `StreamingService` (as a plain `Service`, or with a coordinator `StateFlow`): its start and stop paths need a
  phone.
- Seen, not fixed: `MessageBar`'s text goes at once instead of fading with its bar (keeping it would leave its button
  tappable while it fades); the manifest asks for `CHANGE_WIFI_MULTICAST_STATE`, but nothing takes a multicast lock, so
  finding torrent peers on the local network may not work on Wi-Fi.
