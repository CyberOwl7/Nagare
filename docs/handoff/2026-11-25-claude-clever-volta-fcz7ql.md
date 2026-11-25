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

## Seen in passing, not fixed

- `TorrentEngine.open`'s metadata `catch (e: Exception)` reports *any* failure, including a torrent error alert or a
  cancellation, as "no reachable peers".
- `TorrentEngine.close` deletes `saveDir/<hash>` 2 s later on a coroutine. Reopening the same torrent within that
  window (Retry, or the next episode from the same batch) races the delete and the asynchronous `session.remove`.
