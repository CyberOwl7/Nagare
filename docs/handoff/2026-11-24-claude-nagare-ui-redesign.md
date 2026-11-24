# 2026-11-24 · claude/nagare-ui-redesign

## What was done

The UI redesign the owner asked for.

- **Owner's requirements:**
  - Dark theme as the default, light optional.
  - Three tabs (Activity, Discover, Library) at the top or the bottom.
  - Thumbnails, seasons and episodes, with metadata from suitable third parties.
- **Defaults chosen for questions the owner didn't get to answer** (change them if asked):
  - Tab bar at the bottom by default, with a setting for top.
  - Metadata from AniList and ani.zip, with TMDB optional through the user's own key.
  - Seasons grouped into one show page.
- **Data:**
  - `AniListClient.details` (relations, recommendations, studios), `byIds`, `recommendationsFor`, `topRated`,
    `nextSeason`, `byGenre`, `genres`.
  - `SeasonChain` and `ActivityBuilder` in core:model, both pure and unit-tested.
  - `ActivityRepository`, `DiscoverRepository` and `ArtworkRepository`, plus `TmdbClient` in core:sources.
- **UI:**
  - `ui/activity`, `ui/discover` (Discover and Browse), the rewritten `ui/library` and `ui/details`, and
    `ui/components/Media.kt` (cards, pills, rails).
  - `ui/theme/Theme.kt` holds the custom dark palette.
  - `AppViewModel` gives the shell its theme and tab bar settings.
- **Verified:**
  - `scripts/check.sh` passes.
  - `AppSmokeTest` seeds a watch history and walks every screen against `FakeApis`, canned AniList and ani.zip
    answers. It writes `app/build/screenshots`, which are copied to `docs/screenshots`.

## Not verified yet

- On a device: real artwork, the backdrop gradient over real images, the pager swipe feel, pull-to-refresh.
- TMDB lookups against the real API. Only MockWebServer tests cover them.
- Season chains of real long-running shows, e.g. ones with recap specials between seasons. Each season costs one
  AniList request the first time.

## Gotchas

- **Discover list anchoring:**
  - A lazy list skips zero-height items when it picks its scroll anchor.
  - Items inserted above the first visible one later stay out of view.
  - The hero slot therefore shows a hero-sized placeholder while rows load.
  - Keep stable, non-empty slots at the top of Discover.
- **UI tests:** lazy lists only compose what's on screen, so assert with `scrollTo(...)` in `AppSmokeTest`.
  `waitUntil` alone never sees items below the fold. The test saves `failure.png` when it fails.
- **Removed code:** `LibraryRepository.continueWatching` is gone; `ActivityRepository.feed` replaces it and its
  test was moved there.
