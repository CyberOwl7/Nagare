### Fixed

- An addon or address that answers with something huge (a video instead of JSON) is refused instead of running the app out of memory.
- Addon stream links that aren't web addresses (file://, content://) are skipped, so an addon can't point the player at Nagare's own files.
- A failure while the torrent engine tidies up in the background (removing or preloading a torrent) no longer closes the app.
- Chapters aren't fetched from servers that ignore partial requests, which downloaded most of the episode first.
