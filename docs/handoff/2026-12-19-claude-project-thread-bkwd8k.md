# 2026-12-19 claude/project-thread-bkwd8k

Owner asked: page bars must show the page actually shown; schedule should open on today; a quick toggle for every
show on the schedule, not only the lists.

- `PillTabBar` (home/Bars.kt): since `Hint` wrapped each entry (c4791c9), `onPlaced` sat on the box inside
  `TooltipBox`, so `positionInParent().x` was always 0 and the drawn highlight stayed on the first entry for every
  bar. Now measured on a `Box` around the `Hint`. Test: `PillTabBarTest` (pixel check).
- Schedule "All shows": `SettingsRepository.scheduleAllShows` (chip in the top bar). `AniListClient.airingsBetween`
  queries `airingSchedules` without `mediaId_in` (the `$ids` variable is dropped too: GraphQL rejects unused
  variables), drops `isAdult`, `sort: TIME` for the coming `ALL_SHOWS_DAYS` (8) days, at most 10 pages of 50.
  Past releases for all shows: `allPastAirings` (newest first, 6 pages). Bells only for shows in `feed.upcoming`.
- `ScheduleList` re-anchors on today's first row until the user drags (`rememberSaveable`), and "Go to today"
  scrolls there.
