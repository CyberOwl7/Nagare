### Changed

- Discover opens with the rows it showed last time, also offline, and swaps in the new ones when AniList answers.
- Show pages open with the related shows, recommendations and seasons they had last time, also offline. Going back to a show with several seasons takes one AniList request instead of one per season.
- Episode titles and pictures already on the device show at once while newer ones load.
- Playing an episode no longer waits for a show's episode list to be renewed when the one on the device already knows the episode, nor for slow addons once the stream it would pick (the one played last, or the same release as the episode before) is listed.
- Debrid and other direct links start and seek sooner: the player goes straight to the file instead of through the addon's link each time.
- From half-way through an episode, the start of the next one is fetched ahead for cached debrid links too (unmetered networks, Preload setting on).

### Fixed

- A debrid service's "being downloaded" clip is no longer kept and played again in place of the episode once that is ready.
- When the episode info service is down, show pages and stream searches no longer wait for it each time.
