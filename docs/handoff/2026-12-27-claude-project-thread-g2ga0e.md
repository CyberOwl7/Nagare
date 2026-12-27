# Refresher of the previous episode (2026-12-27)

- **What it is:** starting episode N from its beginning, at least `refresherAfterHours` (12; 0 = off) after N-1 was watched,
  the player offers "Refresher of episode N-1". It plays scenes of that episode, then N. "Quickly view" was read as
  scenes from all through it, not only its end: about 2 min for a 24-min episode.
- **Rules** are pure and tested: `Refresher` (core:model) decides when it's due, which scenes, and what to do at a position.
  Scenes are chosen once the chapters and AniSkip answered, or after 6 s; the first scene is the episode's start, so
  waiting isn't seen. Without a known ending the last tenth counts as credits.
- **Player:** `PlayerViewModel.refresher` (`RefresherRun`) with `Published.isRefresher`: its reports never reach the saved
  progress, History or completion. Another source, a retry or a reconnect keep it; another episode ends it; anything
  that can't play goes on to the episode with a notice. The saved request is the episode's, so after process death that
  one opens. `PlayerActivity.playRefresher` does the jumps, also in the background.
- **Limits:** none across seasons (episode 1 has no previous one), none in an external player, and an episode that was never
  marked watched in Nagare (only on AniList) has no time to go by.
- **Not tried on a phone:** how fast the jumps are on a torrent that isn't on disk (each waits for its pieces) and on
  debrid links; subtitles right after a jump.
