# 2026-12-22 claude/project-thread-j8m2f9

Owner asked for a UI improvement and clean-up pass, on top of the two looks before it (player controls, app look). The
layout decisions in the p546b4 note still hold; nothing here goes back on them.

- **Checked by eye, not on a device:** every screen was rendered with made-up data in dark, light, 1.15x and 1.3x text,
  a 360 dp phone and a tablet, before and after. Real artwork, animations and touch weren't covered.
- **Shared pieces to use for new UI** (`ui/components`): `ScreenBar` (a screen's top bar), `ShowRow` with `RowTime`
  (a show in a list: History, Schedule, Downloads, timeline), `QuietText` (the small line under a title),
  `PosterGrid`, `EvenGrid`, `PosterPlaceholder`. In `ui/settings/SettingRows.kt`: `SwitchRow`, `ChoiceRow`,
  `MultiChoiceRow`, `PresetRow`, `SliderRow`, `LinkRow`, `CardNote`.
- **Small screens and large text:** `UiDims.fitting` caps thumbnails by the width left per text size, and sets `tight`
  below 300 dp of it. Where `tight` is set, things that sit side by side go underneath (the show page's square buttons)
  and titles may take two lines. Check new rows at 360 dp with 1.3x text.
- **Dates:** `AppFormats.shortDate` drops the year within half a year of today. `airing(inText = true)` is for
  sentences ("airs tomorrow 18:00"), the plain one for labels.
- History's "Both" pairs the two sides row by row within a day only to line them up; a pair isn't a match. Matches are
  the tags.
- `docs/screenshots` is still from November.
