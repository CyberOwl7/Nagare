# 2026-11-26 · claude/clever-volta-fcz7ql

The branch was restarted from `main` after PR #6 merged. The owner asked for two things:
1. Faster, higher-bandwidth downloading and buffering, with the video starting as soon as possible.
2. Better AniList sync: login "appears impossible", more ways to integrate, letting the local library download
   AniList progress, and guides.

## Streaming (core:torrent, core:sources, core:data, app/player)

- **Preload** (`TorrentEngine.preload`):
  - `DetailsViewModel.preloadNextUp` resolves the episode the play button would start, with the same rule as the
    player's auto-pick (`StreamRanker.pickBest` over the quick results, so the infohash matches). It then
    preloads the episode's first 8 MB plus its last 1 MB (`Swarm.PRELOAD_HEAD_BYTES`), all other files IGNORE.
  - `PlayerViewModel.preloadNext` does the same for the next episode, in the last 5 minutes or last fifth of an
    episode, using the same `pickNext` as `playNext`.
  - If the next episode is in the torrent already streaming (a batch), `preloadInActive` only raises that file's
    startup pieces.
  - `open()` claims a preload under `claimLock` (`Preload.claimed`). After that the preload never touches the
    handle, and its `finally` doesn't remove the torrent.
  - An open that arrives while the preload is still fetching metadata joins its waiter: `addTorrent` uses
    `metadataWaiters.putIfAbsent`. Before, two concurrent adds overwrote each other's waiter and one hung until
    timeout.
  - Limits: 2 preloads (oldest evicted), 10-minute TTL (`preloadTtlMs`, shortened in tests), unmetered networks
    only (`PlaybackCoordinator.preload`), and the setting `TorrentSettings.preload` (Settings → Torrents).
- **Metadata cache:** `filesDir/torrent-metadata/<hash>.torrent`, at most 300 files.
  - Written with `write_torrent_file` and `allow_missing_piece_layer`, because magnet-fetched hybrid torrents have
    no piece layers.
  - Added synchronously with `add_torrent`. The params need `setInfo_hashes(ti.info_hashes())`, otherwise
    libtorrent fails with "mismatching info-hash" for hybrids.
- **Readers keyed by `handle.infoHash()`** (`TorrentStream.alertKey`), the hash `PieceFinishedAlert` carries.
  For hybrid torrents added with full metadata it isn't the v1 hash.
- `Swarm.startupPieces` now takes the file offset and length in bytes:
  - order: first piece, the last 1 MB, then the rest of the first 4 MB;
  - at most 64 pieces;
  - `startupDeadlineMs(i) = i * 40`.
- Session tuning: `piece_timeout` 8, `request_timeout` 10, `peer_timeout` 60, `max_failcount` 2,
  `strict_end_game_mode` false.
- `StreamAggregator.fetch(settleMs)` stops waiting for slow addons 2.5 s after the first non-empty answer
  (`StreamResults.complete = false`, the slow addons listed as "Still loading").
- `StreamRepository`:
  - `quick = true` for auto-pick, `playNext` and the preloads;
  - shares requests in flight (`inFlight`, run in the app scope);
  - never replaces a complete cached result with a partial one.
- The player's source list refetches complete results in the background when the pick came from a partial one.

## AniList

Why login looked impossible: no client ID in the builds (the button only showed a toast), no visible errors, and
the debug and release apps both claim `nagare://anilist-auth`.

- **In-app login** (`AniListLoginScreen`): a WebView on AniList's authorize page that catches the redirect to
  any URL (`AniListAuth.parseCallback`). Works whatever the client's redirect URL is.
- **Browser login** (Custom Tab, as before) and **token paste** (`AniListAuth.extractToken`): a bare JWT, or the
  `…/oauth/pin#access_token=` address; the expiry comes from the JWT `exp`.
- Tokens are checked with `viewer(token)` before they're saved. Before, `userId = -1` was saved first.
- **Import by user name, no login:**
  - `AniListClient.animeListOf` reads `MediaListCollection(userName:)`.
  - `SyncRepository.importFrom` applies `ListImport.plan` (core:model, MERGE/REPLACE, tested).
  - Logged out, nothing is queued and entries stay `everSynced = false`, so a later login merges them by
    progress.
  - Logged in, imported changes are queued: that's what copying a list means.
- **Follow:** `AccountStore.followedUser`. `sync()` imports the followed list (MERGE) when logged out, which
  gives `SyncOutcome.Imported`.
- **Download while logged in:** `downloadFromAniList(REPLACE)` drops the outbox and copies AniList exactly.
  MERGE is a normal sync.
- **Status:** `AccountStore.syncStatus` (last success, last error). Every sync/import goes through `recorded`;
  `describe(e)` gives the readable reason.
- UI:
  - `AniListScreen` (Settings → AniList, the Library cloud icon, and the empty Library's "Bring my AniList list");
  - `AniListViewModel`;
  - Settings now only shows a summary row. `Section`, `SwitchRow` and `TextSetting` became `internal` for reuse.
- Guide: `docs/guides/anilist.md`, linked from the README and the screen's help icon (GitHub URL on `main`; it
  404s until this branch merges).

## How it was checked

- `./gradlew test lintDebug assembleDebug` passes. The Maven Central mirror init script from the 2026-11-25 note
  needed `name = "gcsMirror"` and `repos.remove(r); repos.add(0, r)`, because `repos.maven {}` already adds it.
- New tests:
  - `TorrentEngineIntegrationTest`: saved metadata opens with no peers; preload then immediate open (joins the
    metadata wait); a preload fetches the file's start and leaves after its TTL.
  - `SwarmTest` startup order.
  - `ListImportTest`.
  - `AniListClientTest`: callbacks, token paste, client id, public and private lists.
  - `SyncRepositoryTest`: public import, follow, replace download, recorded failure.
  - `AppSmokeTest` opens the AniList screen and writes screenshot `09-anilist`.
- **Not verified on a device:**
  - real start-up times, and the Gigabit throughput;
  - AniList's real login page in the WebView (captcha, cookies);
  - the real `MediaListCollection(userName:)` error text for private users. The test assumes it contains
    "Private".

## Gotchas

- `reopening a torrent right after closing it reuses it` timed out once in a full run and passed on every rerun.
  It may be flaky under load; watch it.
- A preload costs one stream-list request per show page opened (cached for 10 minutes). It's skipped when
  auto-pick is off or no addons are enabled.
