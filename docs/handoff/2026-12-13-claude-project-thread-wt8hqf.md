# 2026-12-13 claude/project-thread-wt8hqf

Downloads screen, show-page downloads, subtitle delay, launcher shortcuts and widget, one notification while a
torrent plays, User-Agent everywhere. Compiled and unit-tested on the owner's PC only (the cloud can't reach
dl.google.com); nothing here has run on a device.

- **Subtitle delay** (`player/SubtitleDelay.kt`): `PlayerActivity.buildPlayer` spells out ass-media's
  `buildWithAssSupport` so it can use its own `SubtitleDelayRenderersFactory`: text renderers are wrapped in a
  `ForwardingRenderer` that renders at `position − delay`, and `AssClockRenderer` replaces ass-media's `AssRenderer`
  (it sets `AssHandler.videoTime`, minus the delay). Check after an ass-media upgrade that `buildWithAssSupport`
  still does the same steps. A positive delay right after a seek may miss the cues of the first seconds (their
  samples were before the seek point). Not persisted: kept while the player is open.
- **One notification:** `StreamingService` uses `PlaybackService.NOTIFICATION_ID`. Android keeps a notification
  while any foreground service uses its ID and fills Media3's media notification into it, and `startInForeground`
  reuses the media notification when one is up. Untested on a device: when the media notification is turned off
  mid-stream, the stale media notification may stay until the stream stops.
- **Downloads:** `downloads/DownloadIndex` (filesDir/downloads.json) maps finished downloads to their torrent; the
  cache only knows hashes. Kept streams and whole next-episode preloads aren't listed (only `DownloadWorker`
  records). Show-page downloads are `DownloadWorker.enqueueManual` (tag `TAG_MANUAL`, input names only the episode,
  the stream is picked when it starts, torrents only); turning automatic downloads off cancels only `TAG_ALL`.
  WorkInfo has no input, so queued downloads carry `DownloadTags`. `TorrentEngine.deleteCached` refuses torrents in
  use; deleting one deletes every episode of that torrent (a batch).
- **Launcher:** `AppViewModel` feeds `launcher/ContinueLauncher` (dynamic shortcuts + `ContinueWidget`, plain
  RemoteViews from SharedPreferences) with the Continue list, debounced 2 s. Updates only while the app runs.
- **Settings read-after-write (item 8 of the suggestions):** on a closer look `current()` already reads DataStore
  directly and is correct; the HANDOFF note warned that a `stateIn` cache would break it. `SettingsRepositoryTest`
  now guards it.
- `UserAgentInterceptor` (core:net) on the app's OkHttp client; AniListClient also sets it explicitly.
