# 2026-12-23 claude/project-thread-7tbi72

Owner asked for a simplify and code review at extra effort; it covers PRs 91-93.

- `PlaybackRequest.split(title)` is the one place that takes "Show · Episode N" apart; `sameEpisode` compares requests.
- `AppFormats.airing()` always gives lower-case text ("today 20:00"); a label that starts a line capitalizes it itself.
- `ShowRow(button = …)` is a slot for the button at a row's end, instead of a flag for its spacing.
- `AddonDao` does installs, updates, switches and moves in transactions; `AddonRepository` only calls them.
- `PendingSyncEntity.TO_PUSH` / `SyncDao.outbox()`: what's pushed. `pending()` also has the rows that only mark a show.
- `SyncMerge`: never-synced entries with equal progress keep the later change (it was always AniList's).
- `AccountStore.startOver()` puts the old keyset back when no new one can be made. `StreamRepository.basis` counts
  addon and stream setting changes, so an answer asked for before one isn't kept.
- Left as is: `pending_sync` has one row a show, so a change kept off AniList replaces one still waiting to be sent; the
  next change that syncs carries it. Fixing it needs the waiting entry's own columns (a migration): do it with the next
  schema change.
- Not tried on a phone.
