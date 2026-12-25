# Review of PRs 101-110 (25ca366..ab80252)

- Fixed, each with a test that failed before: the notice about shows a sync kept (`AccountStore.recordSuccess`) is also what
  makes later syncs keep them, and an import cleared it; `CatalogRepository.seasons` dropped an airing season offline;
  details and episode metadata dated later than now counted as fresh.
- Open, older than this range, found by reading: a debrid service's short "being downloaded" clip that plays to its end
  counts as the episode finished (`PlayerViewModel.onEnded` -> `savePlayback`), so it's marked as watched, sent to AniList, and the next
  one starts. `MediaCache.isTooShort` already tells such clips by their size; the watched mark doesn't ask it. Needs a real
  debrid account to see how long the clips are.
