### Added
- Automatic copies of everything Nagare keeps: library, progress, history, addons, settings, network profiles, the AniList login, player choices per show and the list of downloads. If something gets damaged, Nagare goes back to the newest good copy by itself and says so.
- The show page has a Retry button when it couldn't be loaded.
- Settings search finds "Fill black bars", "Count as watched after", "Fewest seeders" and "Media notification".

### Changed
- With sound playing in the background, the next episode starts there too, instead of waiting for the app to be opened.
- Playing an episode pauses other apps' music, and calls or unplugged headphones pause the episode.
- When the next episode can't be started, a message says so over the one still playing, instead of an error in its place.
- Setting a completed show to Rewatching starts its progress over.

### Fixed
- A damaged settings file no longer keeps Nagare from opening, and a damaged database is no longer deleted.
- Restoring an old backup no longer sends the AniList changes that were waiting in it over newer ones.
- Changes saved without AniList ("only here") are no longer undone by the next sync.
- An incomplete answer from AniList no longer empties the library.
- Playing an episode right after its batch torrent was dropped (e.g. a cancelled preload) no longer fails with "Torrent metadata missing".
- Going to the next episode of the same batch no longer throws away what was already preloaded of the torrent.
- Opening another show at the same episode number no longer resumes at the previous show's position.
- Auto-play no longer picks a torrent nobody seeds only because the episode before came from the same release.
- Changing stream settings or addons takes effect at once, not after up to 10 minutes.
- Episodes are recognised in more file names of batch torrents ("Show 05.mkv", "05 - Title.mkv").
- A restore interrupted half way (phone off, app killed) carries on at the next start, without losing data.
- Muting a show's alerts also stops its "before it airs" reminders.
- A download that finds no torrent says so instead of ending silently.
- Discover: a genre with no shows, or one that couldn't be loaded, no longer shimmers forever.
- A show whose ids couldn't be looked up because Kitsu was down is asked for again soon.
- Refreshing addons no longer brings back one that was removed meanwhile.
- Debug mode: a full disk ends the log instead of crashing the app.
