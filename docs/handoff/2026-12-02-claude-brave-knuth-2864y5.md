# 2026-12-02 · claude/brave-knuth-2864y5
Fixed the three `:app:lintDebug` errors (NewApi in `swatchOf`, the SessionResult typedef in `PlayerSession`); lint passes.

## Decisions
- The NewApi error was a lint false positive: `swatchOf` already went through `resolvedColour`, which turns a stored
  Material You into Nagare's theme below Android 12, so Android 8–11 never crashed. The explicit `SDK_INT >= S` guard
  (shaped like `colourScheme`'s) is for lint. `SwatchTest` (Robolectric, sdk 30) pins the fallback; it would pass
  without the guard too.
- `SessionError.ERROR_NOT_SUPPORTED` and the old `SessionResult.RESULT_ERROR_NOT_SUPPORTED` are both -6 in Media3
  1.8.0: behaviour unchanged.

## Gotchas (for HANDOFF.md's Gotchas at the next release)
- The 429 mirror init script needs more than the settings repos:
  - Put the mirror first in project repos too, in `afterEvaluate` and only where a project already has repos (the main
    build is FAIL_ON_PROJECT_REPOS). `buildSrc/build.gradle.kts` declares `mavenCentral()`, which wins over settings repos.
  - Add `gradlePluginPortal()` to `pluginManagement` only when the mirror is its only repo (that's buildSrc, which
    otherwise loses its default portal). Never put the portal ahead of `google()`: it redirects to Maven Central, and
    its 429 stops resolution instead of falling through to the next repo.
  - For Robolectric's android-all jars, set the `robolectric.dependency.repo.url` system property to the mirror on
    Test tasks.
- A fresh cloud container has no Android SDK. Run `scripts/setup-sdk.sh` (about 2 minutes).

## Open
- `PalettesTest.schemes keep text readable` fails on the plain JVM: `android.graphics.Color.red` isn't mocked
  (`ColorUtils.colorToHSL` via `turned` in `Palettes.kt`). The failure predates this branch, and `scripts/check.sh`
  fails at `test` because of it.
