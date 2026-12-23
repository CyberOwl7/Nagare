### Changed
- Downloads and the player's title bar show a movie's name on one line and "Movie" on the next, like episodes.
- The card for saving staged episode marks explains what its AniList switch does.
### Fixed
- Playing an episode from a torrent that also has movies or OVAs no longer picks "Movie 2" or "OVA 2" for episode 2.
- A score or status set before the first sync, or waiting in a restored backup, is kept when AniList has the same progress but an older change.
- Chinese dates close to today no longer start with a stray 年, and more languages leave the year out.
- Episode titles and pictures still load when Kitsu can't be reached but AniZip can.
- A passing Android Keystore failure no longer throws away the stored login's key.
- Skipping to another episode of the same torrent and leaving before it starts stops the download made ahead.
- Streams looked up while an addon or a stream setting changes are no longer kept from before the change.
- "1 change waiting" instead of "1 changes waiting", and Settings search finds "Stremio addons".
