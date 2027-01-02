### Changed
- Updated libraries: Android Gradle plugin 9.5.3, Hilt 2.61, Activity 1.13.1, Core 1.20.0, XZ 1.13.

### Fixed
- A full phone no longer closes Nagare when you change a setting or a list: a message says the change couldn't be saved.
- A subtitle file that can't be loaded (a dead link from an addon, say) is taken out again with a message, and your earlier
  subtitles come back. It used to say "Subtitles loaded" and show nothing.
- Changing many shows at once, or closing a show's page right after a change, no longer stops the change halfway.
- Downloads from a batch that nobody shares give up after a few tries, as others do, instead of trying forever.
- Starting Nagare offline no longer puts off the check for a new version by 12 hours, nor does a phone clock that was wrong.
- Progress that arrives from AniList at the moment you change a show is no longer overwritten.
