# 2026-12-31 claude/project-thread-d4c065

Owner asked: "Further improve download and caching logic."

- `Downloads` (app, next to `DownloadIndex`) finds the downloaded copy of an episode; `PlaybackCoordinator.downloaded` hands it to
  the player and the show page. It comes before the stream search unless another stream of the episode was played since;
  then the search goes first and the download is what's left when it finds nothing.
- `DownloadedEpisode.request` and `.asked` are new. Entries from before have neither: their file is looked up from the
  remembered stream key (never guessed), they count as asked for, and deleting one of a batch still takes all of it.
- `TorrentEngine.open(diskOnly = true)` keeps the torrent paused: for networks torrents mustn't use.
- `.nagare-download` in a torrent's folder says ASKED or AUTOMATIC; `trimCache` skips the first and takes unmarked ones first.
- `deleteEpisode` leaves a file of the same length with only the pieces shared with its neighbours (the rest is a hole):
  a shorter one makes libtorrent distrust the torrent and hash all of it.
- Added torrents get file priorities by which files exist. Without them, a piece of an unwanted episode (in the part file)
  counted as a missing file, and libtorrent hashed the whole torrent on each open.
- `DownloadWorker.turns`: three at a time; the rest queue themselves again every 2 minutes.
- Untested on a phone: everything above, above all the move from `cacheDir` to `noBackupFilesDir` with real downloads, playing
  a download in flight mode, and `Os.stat` sizes. `DownloadWorker.doWork` still has no test.
- Not done: downloading direct (debrid) links. Only torrents can be downloaded.
