# 2026-12-01 · claude/wizardly-fermat-q9l9k2
Continue-watching limit, Activity fast-scroll bar, spoiler blur, zebra-striped selection, request pacing, schedule bottom-up with lazily loaded past releases; tab order Activity/Discover/Library; themes, grouped Settings with search.

## Decisions
- "Continue watching" cap hides the rest behind "Show all (N more)"; 0 = all. Fast-scroll bar is Activity-only and on by default.
- Spoiler blur covers episode thumbnails (not banner fallbacks) and descriptions, not titles. Android < 12 can't blur: covered with a solid colour.
- Pacing is one OkHttp interceptor (`core/data/net/RequestPacer`): per-host token bucket (~5 s burst), fair lock so requests leave in order, waits out Retry-After after a 429. AniList API = per-minute limit (default 30); every other host = per-second limit (default 8). Coil now uses the app OkHttp client and a limited fetcher dispatcher (default 2 at once; restart to apply).
- Schedule: past releases come from AniList `airingSchedules` (library shows watching/planning/paused), fetched only when the "past" end of the list becomes visible; a "Now" divider separates them. Bottom-up uses `reverseLayout`; day headings sit above their airings in both directions.
- Relative time ("In 3 hours") is added to the subtitle, clock time kept.
- Themes ported from Ultraviolet's `ui/theme/Palettes.kt` (Slimstream's values) and its theme options (colour, black dark, hemisphere, font, text size). Nagare's own pink stays the default; "black background" doesn't touch it (already near-black). The old `dynamic_color` key only seeds the colour theme (Material You).
- Settings search uses a hand-kept index (`SETTINGS_LAYOUT` in SettingsSearch.kt), like Ultraviolet's: add a new setting's label there. The page's item order must match it (jump menu and search scroll by index).
- Slimstream's repo couldn't be attached (denied); its palettes came via Ultraviolet.

## Untested
- Robolectric/JVM unit tests in core:data and app (incl. new RequestPacerTest, relativeLabel, PalettesTest, SettingsSearchTest) couldn't run: Maven Central 429s on test deps. `:app:compileDebugKotlin` and `:core:anilist:test` pass; lint not run. AppSmokeTest may depend on Discover rows scrolling sideways (now off by default).
- Nothing on a device: blur look, stripes, scroll-to-newest-past after loading, scroll bar drag feel, pacing effect on Discover's first load.
- `airedBetween` query against the real AniList API (field names per AniList docs, no MockWebServer test).

## Open
- Version not bumped (release script sets it).
