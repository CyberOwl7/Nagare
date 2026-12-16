# 2026-12-16 claude/project-thread-vbfo04

Ratings, volume boost and night mode, Airing today widget, Planning pick. Written in the cloud (no dl.google.com);
`PlanningPickTest` ran there with kotlinc. Nothing here has run on a device.

- **Scores:** `LibraryRepository.setScore` (library entries only). Local scores stay AniList's POINT_10_DECIMAL; a
  cleared score is stored as **0.0** so the push sends `scoreRaw: 0` (which clears it on AniList); AniList then reports
  none and the pull brings null. Read scores through `LibraryEntry.rating` (null for 0), not `score`. The "Rate it?"
  card shows for COMPLETED entries without a rating until rated or Not now (`RatingPrompts`, SharedPreferences, 500 ids).
- **Sound:** `player/AudioEffects.kt` on the ExoPlayer audio session (`onAudioSessionIdChanged` re-attaches):
  `LoudnessEnhancer` for the boost (300/600/1000 mB), `DynamicsProcessing` (API 28+) for night mode: one full-range MBC
  band 4:1 above −32 dB, +9 dB make-up, limiter at −2 dB. Config is built for 2 channels; untested with 5.1 tracks and
  the FFmpeg decoder. Effects a device refuses are skipped (logged under `NagarePlayer`).
- **Airing today widget:** `launcher/TodayWidget.kt`, layout `widget_today.xml` (6 rows), `updatePeriodMillis` 30 min so
  the day and "out" marks roll without the app. `ContinueRefreshWorker` stores today's aired episodes
  (`airedSince(start of day)`, kept from the last run when offline) plus each show's next airing. `TodayEntry.forDay`
  keeps the coming ones first on a busy day. Times use the system's 12/24-hour format, not the app's region override.
- **Planning pick:** `core/model/PlanningPick.kt`: weight = (score/100)² × (1 + 0.5 per favourite genre); favourites
  are `WatchStats.topGenres`. "Another" avoids the show just offered.
