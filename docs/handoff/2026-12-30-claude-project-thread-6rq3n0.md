# 2026-12-30 claude/project-thread-6rq3n0

Owner asked: "Run another fix on the schedule display. Ensure the current day loads first."

- "All shows" used to wait for up to 10 pages (8 days) before showing anything. `ScheduleViewModel.loadAll` now asks for
  today (`allToday`), shows it, then asks for the rest (`allLater`; `ScheduleState.later` while loading or failed, drawn
  as the `Later` row after the last day). A retry only asks for the part that's missing.
- Only the shown schedule's today is asked for on opening: with "All shows" on, the lists' aired-today request waits
  until the user turns back to the lists.
- `airingAt_greater` is exclusive, so ranges start one second before midnight (`startOf`).
- `KeepPlace` takes an anchor: until the user scrolls, every change of rows puts the list back on today before layout. A
  short today can't fill the screen, so the `Past` row shows without being scrolled to; it doesn't load past releases
  while the coming days are still on their way.
