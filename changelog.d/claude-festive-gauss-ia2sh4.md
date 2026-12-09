### Fixed

- A stream with an unknown seeder count is no longer rated Smooth or Good just because the network has a download
  limit; only a line or limit too slow for it is certain.
- Automatic downloads no longer fail with "Torrent vanished from the session" when they take over a preload that's
  still being added, and are retried later instead of dropped when the torrent is streaming or another of its
  episodes is downloading.
- Clearing the cache no longer deletes the files of a torrent that is just leaving the session.
- Release notifications of shows with large AniList ids, or of episode 1001 and up, no longer replace other ones.
- "Remind me" shows still notify when every list status is unticked in the release alerts.
- Chapters of an MKV file with an unusual header no longer fail to load with an error; they're skipped.
- Sizes written with a decimal comma ("1,45 GB") are read as 1.45 GB, not 145 GB.
- Continue watching and the show page's play button use the "Count as watched" threshold from Settings on a rewatch.
- The notification's, headset's and picture-in-picture seek buttons follow a seek step changed during playback.
- Restoring a damaged or oversized backup stops at 512 MB instead of filling the storage.
