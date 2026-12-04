### Fixed

- A background download whose torrent finds no peers now fails and retries later instead of looking cancelled.
- A torrent error now stays on the player's overlay instead of vanishing after a second.
- A finished download bigger than the cache limit is no longer deleted as soon as it completes.
- Seeking in a torrent no longer stalls when the old connection reads on for a moment.
- A torrent stream that fails while opening no longer leaves its reader and local URL behind.
