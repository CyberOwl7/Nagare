# GUI and usability pass (2027-01-02)

Every screen and player panel was rendered in the cloud (normal, 320 and 360 dp, 1.3x text, tablet, light, landscape)
and compared before and after. Not tried on a phone.

- Player: `Panel.EPISODES` / `episodesPanel`. `PlayerViewModel.episodes` is collected only while the panel is open.
  `playPicked` may replace an episode still being looked for, unlike Next, and ends a refresher.
- `Anime.listed(known)` (core:model) is the one rule for which episodes a show lists; the show page uses it too.
- Settings: `librarySort` is part of `AppSettings`; `recentSearches` is a flow of its own, as `showFlags` is, so typing
  history doesn't recompose whatever reads the settings. A search is kept when a show is opened from its results.
- `MarkedShows.kt` is the only place that lists hidden and ignored shows. Names not on the device are fetched.
- `RemoveShowsDialog` asks before every removal (show page, its "More actions", the selection card).
- Discover: the "note" item above the hero always exists, for the same reason as the hero's slot: an item added above
  the first one in view stays out of sight.
- `heroHeight(max)` limits page-top pictures to 60% of the screen's height.
- `DownloadedMarksViewModel` is separate from `DetailsViewModel`, whose constructor PR 130 changes.

Left as it was: in landscape, the floating "Continue watching" bar and the tab bar together take a good part of the
screen until the list is scrolled.
