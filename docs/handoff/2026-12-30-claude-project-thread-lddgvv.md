# Code review of PRs 112-120 (2026-12-30)

- Covers 4910e8b..e29d14a; the next review starts after this branch's merge. Seven bugs found, all fixed here (see the
  changelog fragment); the lasting parts are in HANDOFF.md under "Faithful translations" and "What counts as watched".
- **Database version 5** (`episode_progress.completionShare`), by auto-migration. An older app can't open it, or a backup
  made with it.
- **Not tried on a phone:** the lost connection in a short file, and the subtitle rules with real files.
