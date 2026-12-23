# 2026-12-23 claude/project-thread-72tkag

Owner asked for a code review of all recent changes at high effort: PRs 95 to 99, `a5dd695..02bcbf7`.

- `DetailsState.openAtEpisode` decides which fifty episodes a long show opens on; `nextEpisode` stays the play button's,
  which falls back to 1 once everything is watched. `rangeAt` puts an episode past the list in the last range.
- `nextEpisode` and `openAtEpisode` go through all of the show's progress on each read: read them once, in a `remember`.
- `SyncRepository.importLocked` keeps a waiting removal's `remoteId`, as `LibraryRepository.save` does.
- `Secrets` cuts `udp://` addresses, and a cookie header to the end of its line.

Left as is: the in-app AniList login takes a token from any address (`AniListLoginScreen.intercept`), since a client can
have any redirect URL. A link with someone else's token, tapped on a page of AniList's own site inside that login, would
log Nagare into their account. Taking tokens only from pages opened without a tap isn't a fix: the redirect after
"Approve" may count as tapped. It needs trying against the real login on a phone.
