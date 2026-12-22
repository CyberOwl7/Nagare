# 2026-12-22 claude/project-thread-vv1yqh

Owner asked for a code review; it covers PRs 88 and 89 (0.7.24).

- `PlayerChrome.dismissedSkips` holds the skip prompts swiped away; only those keep the next-episode prompt back
  (`inDismissedSkip`). `handledSkips` still holds every one used, auto-skipped or swiped.
- `Light` in `Theme.kt` needs each container colour it uses set: what's left out falls back to Material's own pink/purple.
