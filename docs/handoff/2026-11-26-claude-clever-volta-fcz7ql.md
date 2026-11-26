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

## Follow-up: code check (same branch, same day)

The owner asked to check and optimize the code and fix every error. The build, tests and lint were already green.
Everything below came from reading the code: one review per module, and every finding checked against the code
before fixing. Each module has its own commit.

### core:torrent

- **Hybrid v1/v2 torrents never opened from a magnet.**
  - Cause: once a hybrid torrent's metadata arrives, `handle.infoHash()` returns the truncated v2 hash, but the
    metadata waiter is keyed by the magnet's v1 hash. The open waited the full timeout and reported "no reachable
    peers".
  - `loadMetadata` compared against the same "best" hash, so a hybrid torrent's saved metadata was deleted instead of
    used.
  - Fix: `hashesOf(info)` gives both hashes. `TorrentInfo.infoHashes()` is a non-owning view into native memory, so
    the helper keeps the `TorrentInfo` reachable while reading it.
  - The integration tests used to build magnets from `info.infoHash()` (the v2 hash), which is why they passed.
    `seedBatch()` now seeds hybrid torrents (libtorrent's default) and opens them by their v1 hash, as addons do;
    `seedBatch(v1Only = true)` covers v1. Six of the eight tests fail on the old engine.
- **Preloads vs open:**
  - `opening` (guarded by `claimLock`) keeps `preload()` off a torrent that `open()` is opening. Before, such a
    preload could set every file to IGNORE and, after its TTL, remove the stream being watched.
  - `close()` moves the torrent from `active` to `teardowns` in one step.
- `joinOrAdd`: an add that joined another takes over the wait when that one gives up. The owner now completes or
  cancels its waiter on every path; before, a joiner could hang until its own timeout.
- Smaller fixes:
  - A torrent with nothing playable is removed instead of left downloading.
  - `open()` closes a stream whose caller was cancelled just as it became ready.
  - Stats use `fileProgress(PIECE_GRANULARITY)`.
  - `trimCache` measures each folder once.

### core:model, core:sources, core:anilist

- **Scores:** `SaveMediaListEntry` takes `scoreRaw` (out of 100). `score` is read in the user's own format.
- **`Call.await(read)`** reads and parses the body inside OkHttp's callback.
  - Before, `await()` resumed on the caller's dispatcher, and view models call from Main. HTTP/1.1 bodies were then
    read on Main: StrictMode throws `NetworkOnMainThreadException` on a device, and Robolectric doesn't catch it.
  - Cancelling now aborts a body that stalls halfway too.
- `AnimeMappingClient.fetch` throws when neither ani.zip nor Kitsu answered. `AnimeMetadata.complete` is false when
  only Kitsu answered.
- `MetadataRepository` keeps known ids and doesn't stamp an incomplete answer as fresh.
- `AniListException.status` carries the HTTP/GraphQL status. A stored token that AniList rejects falls back to an
  anonymous request for public reads.
- `ProgressRules.watchedUpTo` / `inProgress` are the one rule for "how far watched / what's partway". The Activity
  feed and the show page's play button both use them. A rewatch (REPEATING) counts only the list's progress.
- Also fixed:
  - quality ranking bands;
  - resolution parsing (needs the `p`, the name first, no stats line);
  - batch heuristics;
  - season finales (FINISHED with no next airing);
  - reminders (last check before they're due);
  - the extras regex (not on the root folder);
  - `.5` recaps;
  - `idPrefixes` (`startsWith`);
  - the TMDB cached miss.

### core:data

- **`SyncMerge`:**
  - A never-synced entry merges by progress even when a local edit is pending. Before, the push ran first and
    overwrote AniList.
  - A pending DELETE isn't undone by the pull.
- **`SyncRepository`:**
  - The first `push(holdNeverSynced = true)` leaves never-synced saves for after the pull.
  - A per-entry `AniListException` with a status below 500 is skipped (`rejected`) and dropped after
    `MAX_ATTEMPTS = 5`. A DELETE that gets 404 counts as done.
  - An entry removed while its save was in flight queues a DELETE.
  - An expired or undecryptable token marks `needsReauth` and throws.
  - `logout()` runs under the sync mutex, with one `UPDATE` (`LibraryDao.forgetRemote`).
- `CatalogRepository.cache` reads in chunks of 500. SQLite before 3.32 (API 26-30) allows 999 variables.
- `savePlayback` calls `onEpisodeFinished` whenever an episode finishes; it's a no-op when the list is already past
  that episode. That's what lets a rewatch move on.
- `ReleaseRepository`:
  - A `Mutex` keeps checks from overlapping.
  - Posted keys are pruned against all library shows, not only those with a snapshot.
  - Keys are merged inside `edit`.
- The `@ApplicationScope` scope has a logging `CoroutineExceptionHandler`. `AddonRepository.refreshAll` rethrows
  cancellation.
- `AccountRepository`:
  - `loginUrl()` records `loginStartedAt`.
  - `completeExternalLogin` (MainActivity's `nagare://`) needs a login started in the last 30 minutes.
  - `completeLogin` (the WebView) consumes the marker.

### app

- **Player:** progress, the end and errors are tagged with the media generation.
  - `PlayerViewModel.published` is the generation and the request it plays. Before, the old episode's progress was
    saved under the next episode's request.
  - The activity `unload()`s (saves, then stops) when the state's media goes null, i.e. when another episode or
    source is being prepared.
  - `startPosition(media)` resumes from the live position after recreation.
  - `onNewIntent` calls `vm.play()`.
  - `onStop` always pauses.
- **`PlaybackCoordinator`:**
  - Streams have an owner (the player VM, or `EXTERNAL`). `release(owner)` and `stopAll()` cancel an open that's in
    flight (it surfaces as "Streaming was stopped").
  - The service isn't stopped between two torrents.
  - `engine.start` runs on IO.
  - `StreamingService` runs external opens and Stop in the application scope.
- **MainActivity:**
  - Pending routes navigate from a `LaunchedEffect` after `currentBackStackEntryFlow.first()`. The NavHost is in the
    Scaffold's subcomposed content, so navigating during the first composition hit "setGraph() before getGraph()".
  - Launch intents aren't replayed when there's saved state or `FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY`.
  - Formats are rebuilt on resume.
- **Navigation:** `go()` / `back()` only act when the current entry is RESUMED, which drops double taps during
  transitions. Tab selection is left as is.
- **Details:**
  - Autoplay runs once (`SavedStateHandle`), before the details requests.
  - `toggleWatched` also moves list progress back.
  - `setProgress` turns COMPLETED into CURRENT when moving back.
- **Other screens:**
  - Browse: a Retry footer.
  - Discover: the query is Compose state (`vm.query`); the genre collector does `drop(1)`, and refresh keeps the rows.
  - The login WebView keeps its state in a saveable `Bundle`, and `canGoBack` is observable.
- **Warnings:** the deprecated Material3 calls were moved to their replacements:
  - `ListItem` content lambda;
  - `SwipeToDismissBox(onDismiss)` + `reset()`;
  - `rememberBottomSheetState`;
  - `SliderState`;
  - the v2 compose test rule.

  The PiP params also get `setSourceRectHint`.

### Left as is

- `ExistingWorkPolicy.REPLACE` for the one-time sync: cancelling a running sync is harmless (saves are idempotent and
  the op stays queued), and the alternatives drop edits (KEEP) or chain a full sync per edit (APPEND).
- Lint `OldTargetApi` (targetSdk 36; 37 exists): raising it changes platform behaviour and needs a device test.
- Lint `DiscouragedApi` (`sensorLandscape` on the player): it's ignored on large screens from Android 16, which is
  fine.
- Lint `PictureInPictureIssue` stays, although `setSourceRectHint` is now set: lint wants `setAutoEnterEnabled(true)`,
  and the player enables auto-enter only while it plays (`pipParams(autoEnter = isPlaying)`), on purpose.
- Clearing a score isn't sent: nothing in the app clears one, and sending 0 for null could wipe a score set on the
  website.

### How it was checked

- `./gradlew test lintDebug assembleDebug --rerun-tasks` passes: no Kotlin warnings, 125 tests (1 skipped: IPv6,
  which this container lacks), lint 0 errors and the 3 warnings above.
- New tests cover:
  - hybrid torrents;
  - `scoreRaw`;
  - the token fallback;
  - mapping failures;
  - ranking bands;
  - parser cases;
  - finales and reminders;
  - extras and recaps;
  - `idPrefixes`;
  - the TMDB cache;
  - rewatches;
  - merge order;
  - outbox rejection;
  - expired tokens;
  - logout.
- **Not verified on a device:**
  - the player changes (generation tagging, PiP pause, `onNewIntent`);
  - the cold-start navigation crash;
  - the login redirect check;
  - the swipe-to-mark gesture on the new `SwipeToDismissBox` API.

  The Robolectric smoke test passes, but it doesn't exercise those paths.

### Gotchas

- `./gradlew -q` hides Kotlin warnings (they're logged at WARN). Check them without `-q`, with `--rerun-tasks`.
- **Android lint crashes on `AppSmokeTest.kt` if `coil3.annotation.DelicateCoilApi` is imported**
  (`lintAnalyzeDebugUnitTest`, "Unexpected failure during lint analysis", a FIR resolve error). The class's
  `@OptIn` names it in full instead. Cached lint results hide this: run with `--rerun-tasks`.
- Kotlin can't smart-cast a property from another module (`e.status`): bind it to a local first.
- `DiscoverViewModel.query` is a Compose `var`, so its setter clashes with a `setQuery()` function. The function is
  `onQueryChange`.
