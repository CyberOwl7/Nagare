# 2026-11-30 · claude/confident-lovelace-u2k3zs

Cards, pages, menus and dialogs only slide (from the bottom); frame-synced ambient fill; customizable player gestures.

## Decisions
- `SlideSheet` (ui/components/Sheets.kt) replaces M3's ModalBottomSheet (it shrank on a back gesture, vanished when
  closed from code): a Dialog with window animation and dim off, own veil and slide. `DismissDrag` + `DismissBack`
  (swipe / back gesture follows the finger) also drive player panels and floating cards. `MenuSheet`/`MenuItem`
  replace every DropdownMenu (same parameters). `SlideAlertDialog` (ui/components/Dialogs.kt) wraps AlertDialog and
  sets its window to `NagareDialogAnimation` from inside its content (`DialogWindowEffect`): use it for new dialogs.
  Not done: a theme-wide `windowAnimationStyle` (would also touch activity transitions; needs a device check).
- Owner: every page comes up from the bottom (`Page` in Navigation.kt); nothing sideways. CardFrame paints the
  background in its clip (screens without one let the page below show through).
- Navigation 2.10's NavHost has separate `predictivePopEnter/ExitTransition`, default scaleOut + fade: set them.
- Settings: a LazyColumn, one item per section (`SECTIONS` must match the `item(key = …)` blocks), seeded with the
  app's AppSettings until `SettingsState.loaded`. Deeper fix not done: an app-scoped settings StateFlow to seed every VM.
- Player gestures: `PlayerGestures` (Settings.kt; `swipes` is the old `player_gestures` key), `swipeKind` (PlayerControls.kt),
  `GestureLabels.choices` = the list both pages show. Defaults = old behaviour; close/episodes/hold opt-in. Episode/close swipes act on release past
  20 % of the screen. Hold uses onLongPress (only when on; otherwise a long press still counts as a tap).
- Ambient fill: PixelCopy 96×54 per video frame, CPU blur + 70/30 blend, no Crossfade (it caused the pulse).
  Cost estimated only: one small GPU copy, <0.3 ms CPU and one light window redraw per frame.

## Untested and open
- Nothing here ran on a phone. Most doubtful: setting a dialog window's animation from its content (taken before
  the first frame?). The player never opens window-based sheets (its ⋮ is the in-tree More panel: windows bring
  the system bars back and show in PiP); hold pauses swipes until released.
- App unit tests not run (Maven Central 429 on Robolectric's jar); they compile.
- Android 14: leaving the player by back gesture gets the system animation (override works from 15).
- AniList login (a WebView) can't be pulled down to close; Back or its button closes it.
- Two notifications while a torrent plays (streaming + media); could merge.
