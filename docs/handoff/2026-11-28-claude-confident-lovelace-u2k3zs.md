# 2026-11-30 · claude/confident-lovelace-u2k3zs

Slide-only sheets and panels that always leave the way they came; ambient fill in step with the video.

## Decisions
- Material's ModalBottomSheet replaced by `SlideSheet` (ui/components/Sheets.kt): a Compose Dialog with its window
  animation and dim turned off (set from inside the content), own veil and slide. M3's sheet shrinks on a predictive
  back gesture and vanished at once when closed from code. `DismissDrag` + `DismissBack` (swipe / back gesture
  follows the finger, then the caller's exit slide continues from there) also used by the player panels and the
  floating cards (multi-select actions, unsaved marks). Sheets stay composed while sliding away (`rememberLast`).
- Ambient fill: PixelCopy 96×54 once per video frame (Format.frameRate, 10–60, 30 if unknown), CPU box blur ×3 and a
  70/30 blend with the last frame (calms the shimmer of the tiny copy), drawn stretched (bilinear) and dimmed. The
  old 600 ms Crossfade dimmed between frames (the pulse) and ran a 48 dp RenderEffect blur over two full-screen layers.
- Cost (estimated, not measured on a phone): per frame one GPU-scaled copy + ~20 KB readback, <0.3 ms CPU, and one
  redraw of the app window (one bitmap + a rect), which otherwise stays idle over the video. Expect a few % more
  power while playing; the setting turns it off.

## Untested and open
- Nothing ran on a phone: SlideSheet window flags (no fade/zoom at open, edge-to-edge insets, nav-bar icon colours),
  predictive back inside the sheet's dialog, panel/card swipes vs lists inside, ambient sync and cost.
- App unit tests not run here (Maven Central 429 on Robolectric's jar); `AmbientBlurTest` checked by simulation.
- AlertDialogs still use the platform's centre zoom/fade, and DropdownMenus scale from their anchor; the selection
  tick on posters scales. Not changed: say if they should slide (or appear without animation) too.
- Two notifications while a torrent plays (streaming + media); could merge. Hidden shows still in "See all" grids.
