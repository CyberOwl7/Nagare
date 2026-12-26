# False completions, and the completed state in the player

- Closes the open point of 2026-12-25 (a debrid clip counted as the episode). `ProgressRules.isWholeEpisode` judges a file by
  its length: at least a quarter of AniList's episode length, or a minute when that's unknown. `PlayerViewModel` drops every
  report about a shorter file, so nothing about it is saved; its end is an error that offers the other streams.
- `EpisodeSitting` measures the time really played. Before 5 s of it, nothing is saved, recorded or preloaded.
- `PlayerUiState.completed` drives the seek bar's colour (`completedColor`). It goes by the media: seeking back or changing
  the source keeps it, a rewatch starts without it.
- `PlayerViewModelCompletionTest` is the first test of the view model; it builds it from the Hilt test graph.
- Not tried: a phone, and a real debrid clip. An episode that really is under a quarter of the usual length has to be marked
  by hand. Episodes counted wrongly before this stay marked.
