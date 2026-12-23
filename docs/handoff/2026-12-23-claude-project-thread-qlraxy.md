# 2026-12-23 claude/project-thread-qlraxy

Owner asked to improve or overhaul everything in the UI that needs it, the player included. Built on 7tbi72.

- Settings is a hub (`SettingsScreen`) and a page per `SettingsPage` (`SettingsPageScreen`, in `SettingsPages.kt`). A new
  setting goes on its page and its label in that page's `SettingsSection` (`SettingsSearch.kt`); the `item(key = …)`s of a
  page must match its sections, in order (`SettingsSearchTest`). AniList and Downloads are pages with their own screens.
- `TabStrip` is for more pages than `PillTabBar` has room for (the Library's lists): names and counts, scrolling sideways.
- `MessageBox` takes an icon, a title and a button; `LoadError` is the one for a failed load. Use them for new empty states.
- `MenuSheet(title = …)`, `PlainSlider`, `PresetRow`, `LanguageRow`, `TextSetting` (a row that opens a dialog) are shared.
- `readableInset()` keeps settings-like pages 640 dp wide on a tablet.
- `episodeRanges`: chips of 50 from 61 episodes on. `Anime.starScore` is how a score is written everywhere.
- Player panels: `SourceRow`, `ChipLines` (lines 40 dp apart), `morePanel` as tiles. `CenterControls` grows from 600 dp.
- Not tried on a phone. docs/screenshots is still from November.
