# 2026-11-28 · claude/upbeat-clarke-4a97o7

Whole-codebase cleanup pass (/simplify: reuse, simplification, efficiency, altitude), behavior kept the same.

## Decisions
- Settings changes now push torrent settings to the engine only when `TorrentSettings` changed, and trim the cache
  only when the cache limit went down. Other callers still push settings before using the engine.
- `AniListClient.byIds` fetches pages of 50 at most 4 at a time (AniList burst limit), instead of one after another.
- Discover's main rows, pinned genre rows and "For you" now load in parallel. Each keeps the old copy until its new one arrives.
- The REPLACE download and the list import (`SyncRepository`) each write in one Room transaction.

## Untested
- Nothing was compiled or tested here: Maven Central answered 429 (Too Many Requests) to Gradle's dependency
  downloads all session. Run `scripts/check.sh` before merging. Watch for `ByteArray.toHexString()` in
  `LocalStreamServer` (needs Kotlin 2.2+ stable API) and unused-import warnings.
- `scripts/make-keystore.ps1` now uses `Test-Native`; not run (no PowerShell here).

## Skipped (worth a later branch)
- Torrent ownership: one `owners` map with a sealed `Owner` type in place of `opening`/`active`/`preloads`/
  `downloads`/`teardowns` and their `claimed` flags; `inUseHashes` leaves out `opening`.
- `StreamingService` start/stop counting: replace with a coordinator `StateFlow` and `stopSelfResult(startId)`.
- One `configure(handle, role, file)` for every hand-off in `TorrentEngine` (flags, deadlines, priorities).
- One `StreamRepository.autoPick(...)` for the four auto-pick copies (DetailsViewModel, PlayerViewModel).
- Quick stream fetches cancel slow addons; the full fetch asks every addon again. Let quick join the full fetch.
- `feed`/`library` cold flows run per collector: `shareIn(WhileSubscribed)`. Activity thumbnails: N+1 episode queries.
- A cancellation-safe `attempt {}` helper for the ~30 hand-written `catch`/rethrow sites; ~10 bare `runCatching`
  sites in coroutines also swallow cancellation (a correctness fix, so left out of this pass).
- `Call.await` and JSON helpers are duplicated in `core:anilist` and `core:sources` (needs a shared module).
- `watchForSlowStreams` polls `settings.current()` every second; `candidatesComplete` duplicates `StreamResults.complete`.
