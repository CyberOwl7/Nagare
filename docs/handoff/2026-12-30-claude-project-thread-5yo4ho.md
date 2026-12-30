# Player: quicker controls, centring, "Skip opening" without marks (2026-12-30)

- **Taps:** `playerGestures` hides the controls as the finger lifts (`PlayerActions.hideControls`); showing them still waits for a
  possible second tap, 200 ms instead of Android's 300 (`PlayerTouchArea` overrides `ViewConfiguration`). Showing at once
  would put buttons and the seek bar under the second tap. So a double tap with the controls up also hides them.
- **Fades** are in `PlayerLook.kt` (`QuickShow`, `QuickHide`); Compose's default springs take about half a second.
- **Centring:** `evenSafePadding` uses the larger inset on both sides, as the picture is centred on the whole screen. Side
  panels keep the plain insets.
- **`UsualOpening`** (core:model): 85 s jump, offered up to 6:00 in files of at least 15 min that aren't films, once chapters
  and AniSkip answered or after 5 s (`PlayerUiState.usualOpening`). Marks that come later replace it. Never automatic, even with
  "Skip automatically". The times are from how TV openings usually are, not measured.
- **Not tried on a phone:** whether 200 ms is long enough for the owner's double taps, and a real cut-out.
