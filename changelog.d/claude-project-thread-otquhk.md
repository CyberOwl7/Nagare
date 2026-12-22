### Fixed

- Resuming or seeking in an MKV no longer hangs for minutes, or fails, when the data of an earlier subtitle doesn't
  arrive: playback goes on without that line after about 5 seconds.
- Seeking with subtitles off, or with a subtitle file of your own, no longer loads the video's earlier subtitles first.
- Loading another subtitle file or episode can't show a line left over from the one before.
- Schedule, All shows: no crash when AniList lists the same episode twice, and "Earlier · last N days" says how many
  days it really has.
- Discover loads row by row when AniList can't finish everything in one request, instead of showing an error.
- Pulling to refresh, searching and opening a show no longer wait behind the same or other background refreshes.
- Addons whose answers start with a byte order mark work again.
- A torrent whose removal fails no longer counts as in use until the app restarts, so its files can be cleared.
