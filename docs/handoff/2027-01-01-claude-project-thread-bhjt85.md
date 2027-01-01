# 2027-01-01 claude/project-thread-bhjt85

Owner asked for a bug review of PRs 122 to 124 (ee026cb..52730e3, all in 0.7.32). Three bugs, all in PR 124; none found in
122 (the clean-up) or 123 (peers on the home network).

- Fixed: an unfinished download that was asked for had no mark, so the cache limit took it for streaming's leftovers
  (`Mark.STARTED`); `DownloadWorker.awaitTurn` started the failure count over (`KEY_ATTEMPTS`); `tidy` deleted a download that
  was asked for when its piece list was missing.
- Ruled out by trying: libtorrent having no pieces yet just after a kept torrent is added, which would lose its piece list on a
  quick close, or count its space twice. In 80 tries it always had them.
- Seen, left alone: "Clear" beside "Episodes on disk" (Settings, Storage) deletes downloads the user asked for at one tap,
  without asking. A downloaded episode tapped in Downloads streams instead when another stream of it was played since.
- Not tried on a phone.
