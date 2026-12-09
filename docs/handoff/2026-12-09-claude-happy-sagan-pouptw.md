# 2026-12-09 · claude-happy-sagan-pouptw
Fixes for 7 findings of a whole-codebase review (torrent data loss, addon hash crash, playback saves, AniList outbox).

## Decisions
- Failed or cancelled `open()` keeps the torrent's files when the directory already held data, the torrent was a
  background download, or Keep files is on; only data this open alone fetched is deleted.
- Keep files is effectively on while automatic downloads are on (`Settings.kt`); the switch's hint says so.
- Info hashes must be 40 hex chars (`StreamSource.isInfoHash`): addon streams with others are skipped (base32 isn't
  converted), and the engine refuses them; `findHandle` returns null instead of throwing.
- `savePlayback` runs under a mutex and takes `at` (when the position was read); a save older than the row is dropped.
- A REJECTED outbox row no longer counts as a pending edit in the pull: AniList's entry wins and clears it. A refused
  never-synced entry still isn't queued again.
- Outages (5xx, no status, IOException) only record `lastError` (`SyncDao.noteError`); only 4xx refusals count
  toward `MAX_ATTEMPTS`.

## Untested
- Nothing compiled or run here: Gradle couldn't resolve plugins/dependencies (proxy 429s) and there's no Android
  SDK in the cloud container. New tests: SyncRepositoryTest (refused entry follows AniList, outage not counted,
  stale playback save dropped), StremioAddonClientTest (malformed info hash skipped). Run `test` before releasing.
