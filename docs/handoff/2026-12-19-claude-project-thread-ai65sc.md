# 2026-12-19 claude/project-thread-ai65sc

Owner asked: keep AniList responsive while sending fewer requests.

- Discover's first load was 7+ requests (5 rows, genres, pinned genres) at 30/min with a ~2.5-request burst, so the
  last rows took ~10 s. Now one aliased request (`AniListClient.feed`, `p0..pN` + `GenreCollection`); each row is
  also kept under its own key (`browse#<row>#1`), so "See all" page 1 opens without a request.
- `read()` in `AniListClient`: in-flight sharing (ref-counted; the last caller leaving cancels it, so a typed-over
  search still frees its pacer slot) and a small LRU of answers (48). Not used for logged-in reads or mutations.
- Background priority: `RequestPacer.acquireBackground`. Used by ReleaseWorker, ContinueRefreshWorker, SyncWorker
  and the Activity tab's automatic refresh on open; its pull to refresh is a normal, forced refresh.
- Combined queries were not checked against the live API from the cloud (AniList is blocked there); if AniList
  refuses them for complexity, the client falls back to the old separate requests automatically.
