# 2026-12-16 claude/project-thread-sh1mki

Fixes from the codebase and gap check, plus the update check and online subtitles. Written in the cloud (no
dl.google.com); core:model, core:sources and `DownloadWatch` tests ran there with kotlinc. Nothing here has run on a
device.

- **Show intents** (`launcher/ShowIntents`): every widget, shortcut and notification intent that opens a show carries a
  data URI `nagare-app://<from>/<id>[/<episode>]`. PendingIntents compare action, data and request code, not extras:
  the Today widget (request code 100000 + id) and the Continue widget (id) could collide and swap extras. Starting an
  episode needs this install's token (`ShowIntents.mayPlay`, SharedPreferences `launch`); MainActivity is exported,
  so another app's intent only opens the show page. Release notifications now carry ACTION_VIEW too.
- **Rating prompts** keep an ordered list (`dismissed_ordered`, oldest first; the old string set is read once), read
  off the main thread; the card stays hidden until it's read.
- **Downloads:** `TorrentEngine.download` checks `fitsOnDisk` first (throws `NotEnoughSpaceException`, which the
  worker turns into a failure and a "Couldn't download" notification, no retry), stops on `status().errorCode()`, and
  gives up after `DOWNLOAD_STALL_MS` (10 min) with no new bytes while not paused for a stream (`DownloadWatch`); those
  retry with WorkManager's backoff, then notify. Needs the Linux torrent tests before merging.
- **Cleartext** is allowed everywhere (`network_security_config.xml` base-config): a domain-config can't name IP
  ranges, and home-network addons use `http://192.168.x.x`. Nagare's own services are all HTTPS.
- **Update check** (`update/UpdateChecker`, `core/sources/GitHubReleaseClient`): `releases/latest` at most every 12 h
  on app start (release builds only), compared with `AppVersion` (core:model); "Skip this version" is stored. Settings
  → About → Check for updates ignores the skip. Download opens the APK link, else the release page.
- **Online subtitles:** `Stream.subtitles` (the stream object's `subtitles`), and `StreamAggregator.subtitles` asks
  every enabled addon's `/subtitles/{type}/{id}.json` for every id the show has (subtitle addons' prefixes aren't
  stored; others answer 404). `Addon.providesSubtitles` is read at install only, so subtitle-only addons
  (OpenSubtitles v3) can be added; the stream aggregator still skips them. Loaded like a file (`addSubtitle`), MIME
  from the URL's extension, SubRip when none. The stream's addon headers (`setDefaultRequestProperties`) are sent to
  the subtitle host too.
- **Media3 stays at 1.8.0:** as of 2026-12-16, ass-media's newest is 0.6.0-rc01 (no stable 0.6.0) and the Jellyfin FFmpeg
  decoder is at 1.9.0+1. Move once ass-media 0.6.0 is stable and a matching decoder exists.
