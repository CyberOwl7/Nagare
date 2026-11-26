### Added

- Tapping an episode starts the best stream right away (the one used last for it, if still listed). Hold the
  episode, the sources button next to Play, or a Continue watching thumbnail to pick the source yourself.
- The player has a sources button to switch streams mid-episode, resuming where you were. When a stream finds no
  peers or downloads slower than the video needs, it offers the next best one.
- New-episode notifications: when an episode airs, optionally a reminder before it airs, and when a stream meets
  your thresholds (quality, seeders, preferred groups). Mute a show with the bell on its page.
- A Schedule screen: what airs over the next two weeks for shows in your library.
- A customizable Discover feed: show, hide and reorder rows, pin genre rows, and show or hide shows already in
  your library.
- Size options (Compact, Standard, Comfy), a floating tab bar, and a floating Continue watching bar on Discover and
  Library.
- Region settings: 12- or 24-hour clock and the date format, independent of the language.
- Cache limits with presets or a custom value, for kept episodes (including no limit) and for artwork.
- Swipe sideways between Library statuses, and swipe an episode to mark it watched.
- Episodes start almost at once: a show page fetches the first megabytes of the episode its play button would
  start, and near the end of an episode the next one is fetched too. Unmetered networks only, a few MB each, and
  dropped after 10 minutes if unused. Turn it off in Settings → Torrents → Preload the next episode.
- A new AniList screen (Settings → AniList) with three ways to log in: AniList's login page inside the app, which
  works whatever redirect URL the client has; the browser; or a pasted token from AniList's token page.
- Import any public AniList list by user name without logging in, with each show's progress (merge, or replace the
  library), and optionally keep importing it every few hours.
- Download your list from AniList while logged in: merge (a normal sync), or replace the local library with an
  exact copy.
- The AniList screen shows when the last sync finished, what's waiting and why the last attempt failed, plus
  step-by-step client setup with copy buttons. A full guide is in `docs/guides/anilist.md`.

### Fixed

- Torrent streams no longer fail a few seconds after starting with "The torrent may have too few peers". On
  Android the local stream server bound to the IPv6 loopback `::1`, and the player couldn't use the URL it was given.
  It now always uses `127.0.0.1`.
- Retry, and the next episode of the same batch torrent, no longer break the stream. Reopening a torrent right after
  closing it used to race its removal: the old torrent's files could be deleted under the new stream.
- Logging in to AniList with a mistyped client ID, a declined approval or a bad token now says what went wrong,
  instead of failing silently or with "AniList didn't return a token". A token is checked before it's saved, so
  a bad one no longer shows as logged in.
- Opening a torrent no longer reports every failure as "no reachable peers". Only a metadata timeout says that.
  Torrent errors show their own message, and a cancelled open is no longer shown as an error.
- Torrents in the hybrid v1/v2 format (made by qBittorrent and others) now open. Addons send their v1 hash, and
  these failed after 90 seconds with "Couldn't find peers", even with plenty of seeders. Their metadata is also kept
  for reopening now.
- After "Next episode", the episode that was still playing no longer has its position saved as the next one's, which
  marked the next episode watched and moved the list on.
- AniList scores are saved in the right format: a 100-point user's 85 was saved as 8.5 on every progress update.
- Logging in no longer overwrites AniList with older local progress (a rewatch of episode 1 offline turned a completed
  show back to episode 1). The entry with more progress wins.
- One change AniList refuses no longer blocks every later sync; it's skipped, then dropped after five tries.
- An expired AniList login asks to log in again instead of quietly not syncing.
- Lists of more than 1000 shows sync on Android 8 to 11.
- Opening a show offline no longer leaves it without streams for up to a week.
- Network replies are no longer read on the main thread, which could fail with self-hosted addons and froze the UI on
  slow replies. Timeouts now also cut off a reply that stalls halfway.
- Opening the app from a `stremio://` link or a release notification while it wasn't running no longer crashes.
- An episode no longer starts again by itself after Android closed the app in the background, or when reopening it
  from Recents.
- A `nagare://` login link is only accepted after a login was started in the app, so a crafted link can't log the app
  into someone else's account.
- The player plays the episode it's asked for when it's already open (e.g. in picture-in-picture), resumes where it
  was after a configuration change, and no longer shows the replaced stream's error on the new one.
- Closing the picture-in-picture window pauses playback on Android 8 to 13.
- Closing the player no longer stops an episode opened in an external player, and opening a second episode
  externally works.
- The notification's Stop stops a torrent that's still finding peers at once.
- Season finales are announced, reminders go out on time instead of about half the time, and reminders for shows
  before their premiere no longer repeat.
- Rewatches (Repeating) show in Continue watching and move the list on as episodes are finished.
- An episode counted as watched by the list's progress can be marked unwatched.
- The play button no longer resumes an episode abandoned behind the list's progress.
- Quality is no longer guessed from episode numbers or seeder counts ("One Piece - 1080" isn't 1080p), qualities
  above the maximum rank after all those within it, and fewer single episodes are tagged as batches.
- Batch torrents named after their specials pick the episode by its number, and ".5" recaps aren't taken for the
  episode before them.
- Addons that list their id prefixes with a colon (`kitsu:`) are asked for Kitsu ids.
- TMDB backdrops found through the IMDb id don't disappear the second time a show is opened.
- Browsing AniList still works when a stored login is revoked.
- Double-tapping Back or a poster during a page transition no longer empties the screen or opens the page twice.
- See all shows an error with Retry when a page fails to load, instead of just ending.
- The Discover search field no longer drops characters or breaks Japanese and other IME input.
- The in-app AniList login survives rotating the phone, and Back goes back a page inside it.
- Times follow a new time zone or the phone's 24-hour switch when returning to the app.
- "Use the browser" no longer crashes without a browser installed.

### Changed

- Play from Continue watching or a notification starts at once, without waiting for the show page to load.
- Pinned genre rows on Discover load once instead of twice, without flickering.
- Lighter torrent bookkeeping: the once-a-second stats use whole pieces, and the stream parser's patterns are
  compiled once instead of for every stream.

- Faster torrent starts and higher speeds on fast lines: up to 400 connections by default (1000 in Settings),
  quicker connection bursts, every tracker asked at once, deeper request queues, extra public trackers (can be
  turned off), the DHT routing table saved between runs, and the session started when a show page opens.
- The read-ahead window grows with the download rate (24 to 192 MB), and the first 4 MB plus the file's last
  pieces are fetched first. The player buffers up to 150 s and starts after 1.5 s of data.
- "Like the phone" times now follow Android's 24-hour switch; before, English always showed a 12-hour clock.
- A torrent's metadata is kept after the first open, so opening it again (another episode of the same batch, a
  rewatch) starts without waiting for peers to send it.
- The pieces a player reads before the first frame are fetched in the order it reads them (the file's start, its
  end, then the rest of the start), sized in bytes so torrents with large pieces don't wait for 64 MB first.
- Auto-play starts with the streams the fastest addons found, 2.5 s after the first answer, instead of waiting up
  to 20 s for the slowest addon. Requests for the same episode are shared between the show page and the player.
- Peers that sit on a request are given up after 8 s (was 20 s), and missing blocks of a piece are also asked from
  other peers, so one slow peer no longer stalls playback.

- Playback errors are logged with their real cause (logcat tag `NagarePlayer`), since the on-screen message is only
  a guess from the error code.
- A closed torrent stays in the session for 3 seconds, so reopening it reuses it, and the swarm's seeds stay
  connected after the episode finishes downloading.
