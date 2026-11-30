# 2026-11-30 · claude/confident-lovelace-u2k3zs

Slide-only sheets and panels that always leave the way they came; ambient fill in step with the video.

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
  on release past 20 % of the screen (`ACTION_SWIPE_SHARE`). Not added (ideas): long-press for 2× speed, per-direction
  slots, a gestures page inside the player's own panel.
- The back-gesture zoom on pages: Navigation 2.10's NavHost has separate `predictivePopEnter/ExitTransition`
  whose defaults are scaleOut + fade; now set to NavMotion's pop slides. Any new NavHost must set them too.
- Settings jank: it composed the whole page in the slide's first frame and recomposed everything when its Room-backed
  state arrived mid-slide. Now a LazyColumn (one item per section; "Go to section" = item index, keep `SECTIONS` in
  step with the `item(key = …)` blocks) seeded with the app's AppSettings until `SettingsState.loaded`.
- Ambient fill: PixelCopy 96×54 once per video frame (Format.frameRate, 10–60, 30 if unknown), CPU box blur ×3 and a
  70/30 blend with the last frame (calms the shimmer of the tiny copy), drawn stretched (bilinear) and dimmed. The
  old 600 ms Crossfade dimmed between frames (the pulse) and ran a 48 dp RenderEffect blur over two full-screen layers.
- Cost (estimated, not measured on a phone): per frame one GPU-scaled copy + ~20 KB readback, <0.3 ms CPU, and one
  redraw of the app window (one bitmap + a rect), which otherwise stays idle over the video. Expect a few % more
  power while playing; the setting turns it off.

## Untested and open
- Nothing ran on a phone: the new gestures, the predictive-back slides and Settings' smoothness, SlideSheet window flags (no fade/zoom at open, edge-to-edge insets, nav-bar icon colours),
  predictive back inside the sheet's dialog, panel/card swipes vs lists inside, ambient sync and cost.
- App unit tests not run here (Maven Central 429 on Robolectric's jar); `AmbientBlurTest` checked by simulation.
- AlertDialogs still use the platform's centre zoom/fade, and DropdownMenus scale from their anchor; the selection
  tick on posters scales. Not changed: say if they should slide (or appear without animation) too.
- Android 14: leaving the player by back gesture gets the system animation (override works from 15).
- Two notifications while a torrent plays; could merge. Hidden shows still in "See all" grids.
