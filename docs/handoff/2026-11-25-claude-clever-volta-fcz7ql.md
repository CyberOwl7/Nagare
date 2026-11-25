# 2026-11-25 · claude/clever-volta-fcz7ql

## What was done

Fixed the owner's report: picking a Torrentio stream starts buffering (with plenty of peers shown), then fails within
seconds with "The stream stopped delivering data. The torrent may have too few peers".

- **Cause:** `LocalStreamServer` bound to `InetAddress.getLoopbackAddress()`. Android's libcore patches that to
  *always* return the IPv6 loopback `::1` (desktop JVMs return `127.0.0.1`). The URL became `http://::1:PORT/...`
  (no brackets), so every request failed with a `MalformedURLException`. Even a bracketed `[::1]` would have been
  blocked, because `network_security_config.xml` only allows cleartext to `127.0.0.1` and `localhost`.
  - ExoPlayer reports that as `ERROR_CODE_IO_NETWORK_CONNECTION_FAILED`, retries 3 times (~3 s) and gives up.
  - `PlayerActivity` maps that code to the "too few peers" text, while the torrent kept downloading fine.
- **Fix:** the server binds `127.0.0.1` explicitly (`LocalStreamServer.IPV4_LOOPBACK`), and `urlHost()` brackets
  IPv6 literals if someone passes one.
- `PlayerActivity` now logs each player error with its real cause (logcat tag `NagarePlayer`).

## How it was checked

- New `LocalStreamServerTest` cases: URLs start with `http://127.0.0.1:`, and IPv6 hosts are bracketed. The
  "serves over ipv6" case is skipped here because this container has no IPv6 loopback.
- Ruled out first, with throwaway tests that weren't committed:
  - The engine streaming a real ffmpeg-made MKV (ASS track, font attachment, Cues at the end) from a local seeder
    throttled to 1.5 MB/s and 250 KB/s.
  - Real ExoPlayer (Robolectric, pass-through renderers) playing that stream over the local HTTP server. No errors at
    either rate. The HTTP / piece-waiting path is sound.
- Not verified on a device (none here).

## Gotchas

- **Tests run on the desktop JVM, which doesn't reproduce Android's `java.net` differences.** Don't rely on
  `getLoopbackAddress()`, `anyLocalAddress()` and similar there.
- **libtorrent and Robolectric can't share a test JVM:** the process died with SIGSEGV. Keep libtorrent tests in
  `core:torrent`.
- **Maven Central rate-limits big Robolectric jars per IP** (429 for `nativeruntime-dist-compat`). In this container,
  a session-only init script (`gradle -I <script>`) that puts
  `https://maven-central.storage-download.googleapis.com/maven2/` first got around it.

## Follow-up: reopen race and error labels (same branch)

The owner asked to fix both problems found while tracking this down.

- **Reopening a torrent right after closing it** (Retry, the next episode of the same batch):
  - Before: `close()` removed the torrent with `delete_files`, which is asynchronous, and deleted `saveDir/<hash>`
    2 s later. A reopen could pick up the handle that was being removed, or have its files deleted under it. The new
    integration test read corrupted data with the old code.
  - Now `close()` schedules a `Teardown` that runs after `REOPEN_GRACE_MS` (3 s). `open()` of the same hash either
    reclaims it (an `AtomicBoolean` decides who wins) and reuses the live handle, or waits for the removal to finish.
  - `removeTorrent()` waits for libtorrent's `torrent_removed_alert`, or `torrent_deleted_alert` /
    `torrent_delete_failed_alert` when deleting files, with a 15 s fallback.
  - `stop()` finishes pending teardowns before it stops the session.
  - `trimCache`/`clearCache` skip torrents that are still leaving the session.
- **`close_redundant_connections` is off.** Once the single wanted file was complete, libtorrent dropped seeds as
  redundant and waited about 60 s before reconnecting, so a reused batch torrent stalled on the next episode.
- **Metadata errors:**
  - Only `TimeoutCancellationException` gives "no reachable peers".
  - Torrent error alerts show their own message.
  - Cancellation is rethrown and clears the stats; before, it was wrapped in an `IOException` and shown as an error.
- **Tests:** in `TorrentEngineIntegrationTest`, with a shared `seedBatch()` helper:
  - reopen right after close, past the grace period;
  - a closed torrent leaves the session and its folder is deleted;
  - timeout vs cancellation labels.

  The old engine fails the reopen and cancellation tests.

## More gotchas

- **libtorrent4j `InfoHash.getV1()` on an alert returns garbage:** a reference into freed alert memory. Use
  `getBest()`, which copies and matches `TorrentHandle.infoHash()`.
- **Hybrid v1/v2 torrents (not verified):** if one is opened from a v1 `btih`, the engine's "best" hash keys may stop
  matching the magnet's hash once metadata arrives. Worth a test with a hybrid torrent.

## Follow-up: speed, auto-pick, notifications and UI options (same branch)

The owner asked for: more responsive buffering and enough peers for Gigabit; auto-picking the best stream (long
press to choose, a prompt when loading is slow); locale overrides such as a 24-hour clock; size options and more
floating UI; a customizable Discover feed; side swipes; user-set cache limits; release notifications.

- **"Prompt to select another episode if the loading seems slow"** was read as *another source*. If the owner
  meant something else, revisit `PlayerViewModel.watchForSlowStreams`.
- **Torrent engine** (`core:torrent`):
  - `Swarm.kt` holds the tuning: public trackers, DHT bootstrap nodes, read-ahead sizing, startup pieces and the
    "looks slow" rule. All unit-tested in `SwarmTest`.
  - `TorrentEngine`: session settings for fast swarms, public trackers appended to magnets (`TorrentSettings.publicTrackers`),
    DHT state saved to `filesDir/torrent-session.state` after metadata and on `stop()`, and `warmUp()`
    (called by `DetailsViewModel` through `PlaybackCoordinator.warmUp`, skipped on metered Wi-Fi-only).
  - `PieceReader` takes a `readAhead` provider and only re-requests pieces that entered the window.
  - `StreamStats` gained swarm size, elapsed time and file sizes.
- **Auto-pick:** `PlaybackRequest.auto(...)` has no stream. `PlayerViewModel` resolves it with
  `StreamRanker.pickBest` (last used, then best non-dead), keeps all candidates for the sources sheet and
  "Try next", and resumes from `lastPosition` when switching. `StreamRepository` caches results for 10 minutes;
  the release watcher bypasses it (`fresh = true`).
- **Notifications:** pure rules in `core:model` `ReleaseAlerts` (tested). `ReleaseRepository` (core:data) keeps
  snapshots and posted keys in the settings DataStore. `notify/ReleaseWorker.kt` holds the worker, the scheduler
  (re-applied from `NagareApp` whenever the alert settings change) and the notifier. Notification taps open
  `MainActivity` with `EXTRA_OPEN_ANIME` / `EXTRA_PLAY_EPISODE`.
  - The first run records each show without alerting, so turning it on doesn't announce a backlog.
- **Settings:** all new keys are in `Settings.kt`. `FeedLayout` (core:model) is the Discover feed, stored as one
  string. `AppFormats` / `LocalFormats` replace the old `airingLabel` / `dayLabel` helpers. `ProvideUiSize` scales
  density and provides `LocalUiDims`.
- **Artwork cache:** `NagareApp` is now Coil's `SingletonImageLoader.Factory`. It reads the size once, so a change
  applies after a restart, and keeps Coil's default `image_cache` directory.

### How it was checked

- `./gradlew test lintDebug assembleDebug` passes, with the mirror init script from the gotchas above (Maven Central
  answered 429 again).
- New tests: `SwarmTest`, `PieceReaderTest` (window top-up), `FeedLayoutTest`, `ReleaseAlertsTest`,
  `StreamRankerTest.pickBest`, `AppFormatsTest`.
- `AppSmokeTest` now also walks the schedule, a Library swipe and the new settings sections, and writes
  screenshots `07-schedule` and `08-settings-notifications`.
- **Not verified on a device:** the real throughput gain on Gigabit, the slow-stream prompt's timing, notifications
  firing in the background (Doze can delay WorkManager), the floating bars over real content, and the Compact and
  Comfy scales.

### Gotchas

- `PlayerActivity` imports `androidx.annotation.OptIn` for Media3. Material 3 opt-ins there need
  `@kotlin.OptIn(...)`.
- `performScrollToNode` only works on lazy lists. Settings is a `verticalScroll` column, so the test uses
  `performScrollTo()`.
- `HorizontalPager` composes the neighbouring page (`beyondViewportPageCount = 1`), so "text exists" doesn't prove
  a swipe worked. Assert on the selected chip.
