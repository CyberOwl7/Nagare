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
