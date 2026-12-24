### Added
- Settings → Backup and history → Automatic copies: go back to one of the copies Nagare keeps of the library, history and addons. There's now also one that's up to a week old or more, and one from before a list replaced the library.

### Changed
- "Replace my library" with someone's AniList list asks first, and says when it also removes shows from your AniList account.
- "Backup saved" is only said once the file was read back and is whole. A backup that fails to be made no longer overwrites the file it was to replace.
- Google's backup of Nagare leaves out torrent data it can fetch again: past 25 MB, Google would stop backing up anything.

### Fixed
- Restoring a backup could be undone by the next AniList sync: shows that weren't on AniList any more were removed again. A restored library is now merged with AniList.
- An AniList answer with parts missing, or shows in it that Nagare can't read, no longer removes those shows from the library.
- When a large part of your AniList list is gone at once, Nagare keeps the shows and tells you, instead of removing them all.
- Logging in on a new phone, with a library that Android brought over from the old one, no longer removes shows from it.
- A backup that Nagare couldn't start with is refused. Restored, it would have closed Nagare at every start.
- Watching while the phone's clock was set ahead no longer keeps later progress of that episode from being saved.
- Opening the next episode of a batch right after closing one no longer fails or plays nothing now and then, when some of it had been fetched already.
- Security: the subtitle library is now built with FreeType 2.15.0. The one before could be made to write past its memory by a crafted font inside a video.
- Security: another app on the phone could fill Nagare's memory through its local streaming server.
