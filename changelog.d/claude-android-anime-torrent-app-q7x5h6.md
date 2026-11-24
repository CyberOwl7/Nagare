### Added

- Android app: browse and search anime from AniList, with episode titles and thumbnails from ani.zip.
- Stream sources via the Stremio addon protocol (add by manifest URL or `stremio://` link), queried in parallel
  and ranked by cached/direct links, preferred quality, release groups and seeders.
- Torrent streaming with libtorrent: downloads only the chosen episode (also from batch torrents), prioritizes
  pieces around the play position, and serves it over a loopback HTTP server so seeking and external players work.
- Player: ExoPlayer with libass rendering for ASS/SSA subtitles and an FFmpeg audio decoder, preferred
  audio/subtitle languages, resume, next episode (same release when possible), picture-in-picture.
- Local progress tracking: resume positions, watched marks, Continue Watching, and list status/progress.
- AniList sync: login (OAuth), offline-safe outbox pushed by WorkManager, periodic pull and per-entry merge.
- One-click scripts for SDK setup, debug/release builds, tests, device install/run, signing key and releases
  (`.sh` and `.ps1`), plus CI and tag-triggered GitHub Releases.
