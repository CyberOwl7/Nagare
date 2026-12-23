# 2026-12-23 claude/project-thread-ci34ui

Owner asked for a "further attempt to improve loading and caching behavior". Torrent code wasn't touched (the native
libraries were being replaced in another thread).

- **AniList answers on disk** (`AnswerFiles`, `cacheDir/anilist`, 16 MB): Discover's first pages, genres, show pages and
  recommendations. The file name includes `MEDIA_FRAGMENT`, so asking for other fields starts afresh. `savedFeed` /
  `savedDetails` are for showing meanwhile; `feed` and `details` reuse them only while within the usual times. Season
  links of finished shows are reused for 3 days. Recommendations are kept a day (was 30 minutes).
- **`MetadataRepository`**: `quickly` (streams) takes stored ids however old and renews them behind it; `metadata` shares
  requests, and after a failure makes do with what's stored for 2 minutes.
- **`StreamRanker.hasFavourite`** must agree with `pickBest`: it ends the wait for slower addons.
- **Direct links** (`DirectStreams.kt`): `StreamRedirects` remembers where a link led for 30 minutes; only a refused
  request (a 4xx/5xx) falls back to the link at once, other errors are the player's retry. `DirectPreload` fetches the
  first 32 MB and last 2 MB of the next episode into `MediaCache`, only for streams tagged `CACHED`: an uncached one
  leads to a "downloading" clip. Never from show pages: opening the link starts things at the debrid service.
- `MediaCache` drops files under 24 MB once they're no longer playing (that clip, kept under the episode's link).
- Not tried on a device or with a real debrid account: the time saved is unmeasured.
- Built, tested and linted in the cloud, which reaches `dl.google.com` now.
