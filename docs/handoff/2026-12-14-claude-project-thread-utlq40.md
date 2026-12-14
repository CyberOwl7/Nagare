# 2026-12-14 claude/project-thread-utlq40

Streams stopping with an error that Retry played past. No device logs were available, so the exact trigger isn't
confirmed; the fix makes every layer ride out transient failures instead.

- **Why Retry worked:** Media3's `DefaultLoadErrorHandlingPolicy` retries a failed load only 3 times, 0/1/2 s apart,
  then the error stops playback. Any hiccup lasting a few seconds (a debrid server dropping a connection, the local
  server's response cut short, a piece reported but not in the file yet) surfaced as an error; pressing Retry a
  moment later found it gone. On Android a body shorter than its Content-Length is an error (OkHttp's
  `unexpected end of stream`), not a quiet end.
- **Load retries:** `StreamLoadErrorPolicy` (rules in `LoadRetry`): 20 retries, 0..4 s apart, the count starting
  over once a retry makes progress; a 4xx refusal (not 408/429) only 3. Parse errors stay fatal at once, as in Media3.
- **Player recovery:** `PlaybackRecovery`, from `PlayerActivity.recover`: an error that's still recoverable (I/O,
  malformed container, decoding failed, resources reclaimed) is prepared again at its position (3 per minute), then
  the stream is reopened once per 5 min (`PlayerViewModel.reconnect`, Retry without the error, "Reconnecting…"),
  then the error shows. Manual Retry resets it.
- **PieceReader:** a read of a piece that's in but past the file's end (not flushed yet) reads again for up to 5 s
  instead of returning -1 mid-file (which cut the server's response short); then it throws.
- Debug mode now logs each player error with its cause chain and every load retry: if errors still show, a debug
  log should name the trigger.
- Untested on a device: the recovery paths. Tested: `PlaybackRecoveryTest`, `PieceReaderTest` (2 new), and
  core:torrent's tests including `TorrentEngineIntegrationTest` on Linux (kotlinc + Maven Central jars, no Gradle).
