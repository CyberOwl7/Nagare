# 2026-12-22 claude/project-thread-kj1skv

Player controls: swipeable prompts, 5 s side double tap, calmer look.

- `SkipPrompt` and `NextPrompt` share `PromptPill` and `SwipeAway` (sideways drag). A swiped skip goes into
  `PlayerChrome.handledSkips`, like a used one; while the position is inside a handled segment the next-episode prompt
  stays away. Both reset per episode, not on a reconnect.
- `SideDoubleTap.SEEK` now means 5 s, so installs that had saved it move to 5 s as well; `SEEK_10` is the old step.
- `PlayerMenuAction.pinned` decides what the top bar shows; the More panel always lists everything.
- The ring of seek buttons and the keyboard steps are as they were.
