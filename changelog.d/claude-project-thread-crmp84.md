### Fixed

- With sound playing in the background, the episode's progress is saved again (and the next episode preloads from half-way), not only when you come back to the player.
- The schedule left open past midnight no longer lists yesterday's releases under today.
- Deleting a download no longer writes to storage on the main thread.
- A downloaded episode waiting for its batch keeps the release it first picked instead of choosing again every minute.
