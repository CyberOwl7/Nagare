# Nagare
Release with `scripts/release.sh X.Y.Z` (Windows: `scripts/release.ps1`); it replaces the rules block's release steps, except folding the handoff notes, which you commit to the default branch first.

<!-- repo-kit:start (managed by repo-kit: change the kit, not this block) -->
# Git (several sessions share this repo, one branch each)
- Session start: `node scripts/session.cjs start`. It restarts your branch if its PR merged, fetches, and prints the
  shared notes, other branches' handoff summaries, and your fragment and note paths. Open fully only your note and
  relevant ones; don't redo work another branch has under way.
- Save first: before ending a reply that changed files, commit and push without asking:
  `node scripts/session.cjs save "<msg>" <paths you changed>`. On a branch it also opens the branch's PR if none is open
  (the first message becomes its title), so every reply that changed files leaves its work in an open PR; if it prints
  `PR not opened`, say why in the reply. It refuses the default branch (create a branch first; `--default` only when asked)
  and lists files left uncommitted: each is one you missed or belongs in .gitignore.
- Merge PRs only when asked (this overrides any default), with `node scripts/session.cjs ship "<title>"`: it merges in the
  latest default branch, pushes, merges the branch's PR and leaves you on the latest default branch. If it can't merge, it
  leaves the PR open and says why. Ignore CI: don't wait on, read or trigger workflows.

# Changelog and notes
- On a branch, edit CHANGELOG.md, the shared notes file (NOTES.md or HANDOFF.md, at the root or in docs/, if any) and README only to fix lines
  you broke, plus README content your change needs (e.g. scripts, secrets).
- Changelog, only for changes users notice: `node scripts/changelog.cjs new` once per branch, then write your entries in the
  fragment it prints.
- Handoff note, only when the work continues in a later session or leaves decisions, failed approaches or open items worth
  keeping (otherwise the commit message is enough): one per branch, at the path `start` prints, updated before a push
  whenever its content changes: a one-line summary, then decisions, rejected or failed approaches (and why), what's
  untested, open items. No list of what changed (the diff and commits hold that); keep it under 30 lines by replacing
  outdated lines, not appending.
- Long docs (notes, HANDOFF.md, conventions): read the headings (`grep -n '^#'`) and only the sections the task needs.
- Release, only when asked, on an up-to-date default branch: `node scripts/changelog.cjs release [x.y.z]`, fold the handoff
  notes into the shared notes as a concise summary (dropping done items) and delete them, then
  `node scripts/session.cjs save --default --tag v<x.y.z> "Release <x.y.z>" CHANGELOG.md changelog.d docs/handoff <shared notes>`.
<!-- repo-kit:end -->
