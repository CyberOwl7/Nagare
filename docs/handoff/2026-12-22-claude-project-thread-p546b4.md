# 2026-12-22 claude/project-thread-p546b4

Owner asked for a cleaner feel and look; this branch covers everything outside the player (which has its own branch).

- Layout decisions made earlier with the owner stay: one header row, icon-only tab bar, everything slides up from the
  bottom. This changes colour, type, spacing and grouping only.
- `Theme.kt`: Nagare's own `secondary` family was purple; it is now the pink toned down, like `Palette.scheme` derives
  it for the colour themes. Purple is gone from chips and tonal buttons.
- Shared pieces to use for new UI: `ListHeading` (day and group headings in lists), `SectionCard` and `LinkRow`
  (settings pages), `barOutline` and `barScrim` (floating bars on the start screen).
- Accent (primary) is for actions, progress and today; headings and repeated icons are neutral.
