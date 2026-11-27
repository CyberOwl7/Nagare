# 2026-11-27 · claude/busy-volta-7dn22i

New Compose player controls (tracks, subtitle style, chapters, skip prompts, gestures, zoom, frame capture),
background downloads of new episodes, and torrent/caching speed-ups.

## Decisions

- **Own controls instead of PlayerView's.** `PlayerView.useController = false`; the UI is in `PlayerControls.kt`
  (bars, seek bar, gestures, pop-ups) and `PlayerPanels.kt` (side panels). `PlayerChrome` holds the UI state;
  `PlayerActivity` implements `PlayerActions`.
- **Fits any window:** the top bar folds actions it can't fit (48 dp each, ≥140 dp left for the title) into a
  menu; the seek buttons size from the width and scroll below ~280 dp; under 220 dp of height only ±10 s stay.
  Panels open on the right when the window is wider than tall and ≥480 dp, else from the bottom (max 80% height).
  `PlayerControlsTest` asserts every control is displayed at 891×411, 320×560 and 1280×800 dp and writes
  screenshots `10-12-player-*`.
- **"Side tabs for quick scroll"** was read as touch zones on the sides: double tap left/right third seeks
  ±10 s (adding up), middle plays/pauses; swipes seek (full width = 90 s), left half brightness, right half volume.
  Swipes can be turned off in the Playback panel. If the owner meant something else (e.g. a side episode list),
  that's still open.
- **Zoom** scales `playerView.videoSurfaceView` only, so subtitles (in the content frame's SubtitleView/libass
  overlay) stay put. Zoom is per session; the fit mode is saved (`AppSettings.videoFit`). No panning.
- **Chapters:** Media3 doesn't expose MKV chapters, so `MkvChapters` (core:model) parses EBML: the file's first
  256 KB, then the SeekHead's Chapters offset. `ChapterReader` (core:sources) does the ranged HTTP reads, on the
  local torrent server or the direct link. Ordered editions that pull parts from other files are skipped (their
  times don't match what plays). MP4 chapters aren't read.
- **Skip times:** chapters named Opening/OP/Intro, Ending/ED/Credits, Preview, Recap (`Chapters.classify`) win;
  AniSkip (`AniSkipClient`, by MAL id, cached per session) fills in missing types. `SkipMode` OFF/ASK/AUTO;
  AUTO shows "Skipped … · Undo". Both are fetched once per media generation in `PlayerViewModel.onReady`.
- **Subtitle style** applies through `SubtitleView` (`CaptionStyleCompat`, fractional size, bottom padding).
  A non-default style also turns off embedded cue styles. libass-rendered ASS keeps its own styling; the panel
  says to use the "Static" renderer to restyle ASS.
- **Frame capture:** `PixelCopy` from the SurfaceView at the video's resolution (≤4K), PNG to
  `Pictures/Nagare` via MediaStore on 10+, the app's own pictures folder plus a FileProvider share on 8-9 (no
  storage permission). Subtitles aren't in the picture.
- **Background downloads:** `ReleaseAlertSettings.autoDownload` makes the watcher look for streams even with the
  "ready" notification off (`checksStreams`); a `Streamable` alert queues `DownloadWorker` (unique per episode,
  KEEP, unmetered + storage/battery not low, optional charging). `TorrentEngine.download` fetches the file whole
  (rarest first, not auto-managed), pauses while something else streams, keeps the files and is claimed by
  `open()` if the user starts watching. On success `LibraryRepository.rememberStream` makes auto-pick choose it.
  Turning the setting on also turns on "keep files", or closing the stream would delete the download.
- **Resume without re-check:** removing a kept torrent writes `<hash>/.nagare-pieces` (piece bitfield); adding it
  again with saved metadata passes it as `have_pieces`.
- **Swarm tuning:** rate-based choker, fastest-upload seed choker, `send_buffer_watermark_factor` 150,
  `mixed_mode_algorithm` peer_proportional, 8 MiB peer receive buffer, DHT upload limit 64 KB/s, multiple
  connections per IP.
- **Direct streams** go through a 512 MB `SimpleCache` (`MediaCache`, in `cacheDir/media`); torrents don't.

## Untested (no device here)

- Everything on a real device: gestures vs. the system back gesture at the screen edges, PixelCopy with libass
  overlay modes, `SurfaceView` scaling on old Android versions, PiP aspect ratio, key handling on TV remotes.
- Track selection with ass-media (assumed its ASS tracks are ordinary text tracks).
- AniSkip's real responses (parsed per its v2 docs; the test uses a recorded-style body).
- `setForeground` from the background on Android 12+ may be refused; the worker then runs without it and
  WorkManager stops it after 10 minutes. The next attempt resumes from the kept pieces.
- Real throughput gains from the swarm settings.
- `a background download holds while another torrent opens…` wasn't run: Maven Central returned 429 and the
  mirror init script was refused in that session. It may race if the seeder sends the whole file in the ms
  between metadata and the first pause.

## Gotchas

- `reopening a torrent right after closing it reuses it` timed out in 2 of 7 runs of the integration tests
  during this work, then passed 3 in a row; it was already flaky before (see the 2026-11-26 note).
- A KSP crash ("Unexpected owner function: null") in `:core:data:kspDebugKotlin` happened once and passed on the
  next run.

## Open

- Subtitle delay (Media3 has no offset API for text cues), panning a zoomed picture, MP4 chapters.
- A downloads screen (list, cancel, delete) — today there's only the notification's Cancel and the setting.
- While a background download runs, a stream of another torrent pauses it (from the moment its `open()` starts,
  woken by `streamChanges`, not polled); there's no bandwidth split.

## Review pass (PR #21)

- `PieceReader`: the first read is not a seek (keeps `stream()`'s start-up deadlines); a forward step re-requests
  only `piece..piece+2` plus pieces that entered the window. `bufferedAheadBytes` scans at most 192 MB.
- `finishLogin` logs out first when the AniList user id changes; `SyncRepository.pull` merges in one Room
  transaction (`SyncRepository` now takes `NagareDatabase`).
- Also fixed after review, untested on a device: `StreamingService.stop` counts starts not yet delivered and,
  while one is pending, stops through a queued `stop_self` intent instead of `stopService` (crash otherwise);
  `PieceAccess.deprioritize` lowers the old window after a jump; reads poll `clientGone` (1 ms socket read) at
  most every 400 ms while waiting. `SyncScheduler` no longer replaces a running sync: requests meanwhile append
  one more. Download notifications: negative ids, "done" ones by tag. Coil reads the cache size in its lazy
  disk-cache initializer (off the main thread).
- Tests ran via an uncommitted init script pointing at Google's Maven Central mirror (Central returned 429).
