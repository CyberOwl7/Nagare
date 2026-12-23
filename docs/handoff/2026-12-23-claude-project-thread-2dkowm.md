# 2026-12-23 claude/project-thread-2dkowm

Closes the hole left in the notes of `claude/project-thread-72tkag`: a link with someone else's token, tapped on
AniList's own site inside the in-app login, logged Nagare into their account.

- `AniListLoginPages` (core:anilist) follows the login's pages. It takes a token only if it carries this login's `state`,
  or has no `state` and comes straight from the authorization page of this client. Anything else is refused with a message.
- AniList's docs don't mention `state`, so it isn't known whether AniList returns it. If a real login shows that it does,
  require it, and ask for it in the browser login too: there, a link without a `state` is still taken for 30 minutes
  after "Use the browser".
- An `error=` in a link no longer ends the login; only AniList's own answer does.

Not tried against the real AniList. On a phone, check the in-app login logged out of AniList (log in, then Approve),
logged in already, and with Decline. "This login didn't come from AniList's approval page" on a normal login means the
page order differs from what `AniListLoginPages` expects.
