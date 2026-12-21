# 2026-12-21 claude/project-thread-6rq3n0

Owner asked: loading the previous schedule must be smooth and not move the page.

- The `Past` row (spinner, then the "Earlier" divider) now sits next to today in `scheduleRows`, with past days beyond
  it. It used to be the list's far end, so they went in between it and today, and `ScheduleList` then scrolled to the
  latest of them. That scroll is gone. The row has one height in every state.
- `KeepPlace` in ScheduleScreen.kt: a LazyColumn finds its first visible row again by key only within about 100 rows
  of its old index, and "All shows" loads hundreds. Then the position is set with `requestScrollToItem` before layout.
  Smaller loads are left to the list, because that call stops a scroll in progress.
