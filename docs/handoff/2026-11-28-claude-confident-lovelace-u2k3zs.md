# 2026-11-30 · claude/confident-lovelace-u2k3zs

Slide-only cards and pages that leave the way they came; frame-synced ambient fill; customizable player gestures.

## Decisions
- Material's ModalBottomSheet replaced by `SlideSheet` (ui/components/Sheets.kt): a Compose Dialog with its window
  animation and dim turned off (set from inside the content), own veil and slide. M3's sheet shrinks on a predictive
  back gesture and vanished at once when closed from code. `DismissDrag` + `DismissBack` (swipe / back gesture
  follows the finger, then the caller's exit slide continues from there) also used by the player panels and the
  floating cards (multi-select actions, unsaved marks). Sheets stay composed while sliding away (`rememberLast`).
- Owner: every page comes up from the bottom (`Page` in Navigation.kt: CardFrame + PullToDismiss); nothing sideways.
- See-through cards: screens don't all paint a background; CardFrame now paints colorScheme.background in its clip.
- Player gestures (`PlayerGestures` in Settings.kt, `swipeKind` in PlayerControls.kt): per-slot choices, defaults =
  old behaviour, close/episodes opt-in; `playerGestures` stays the master switch for swipes. Episode/close swipes act
  on release past 20 % of the screen (`ACTION_SWIPE_SHARE`).
- The back-gesture zoom on pages: Navigation 2.10's NavHost has separate `predictivePopEnter/ExitTransition`
  whose defaults are scaleOut + fade; now set to NavMotion's pop slides. Any new NavHost must set them too.
- Settings jank: it composed the whole page in the slide's first frame and recomposed everything when its Room-backed
  state arrived mid-slide. Now a LazyColumn (one item per section; "Go to section" = item index, keep `SECTIONS` in
  step with the `item(key = …)` blocks) seeded with the app's AppSettings until `SettingsState.loaded`.
- Ambient fill: PixelCopy 96×54 per video frame, CPU blur + 70/30 blend, no Crossfade (it caused the pulse).
  Cost estimated only: one small GPU copy, <0.3 ms CPU and one light window redraw per frame.

## Untested and open
- Nothing ran on a phone: the new gestures, the predictive-back slides and Settings' smoothness, SlideSheet window flags (no fade/zoom at open, edge-to-edge insets, nav-bar icon colours),
  predictive back inside the sheet's dialog, panel/card swipes vs lists inside, ambient sync and cost.
- App unit tests not run here (Maven Central 429 on Robolectric's jar); `AmbientBlurTest` checked by simulation.
- Dialogs, DropdownMenus and the poster selection tick still zoom/scale: ask if they should slide.
- Gesture ideas not done: long-press for 2× speed, a gestures page inside the player's own panel.
- Android 14: leaving the player by back gesture gets the system animation (override works from 15).
- Two notifications while a torrent plays; could merge. Hidden shows still in "See all" grids.
