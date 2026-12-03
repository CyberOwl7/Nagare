# 2026-12-03 · chat/one-click-scripts

Windows `scripts\` reduced to four double-click files (Build, Rebuild (all), Send APK to phone, Publish release),
the same set as Ultraviolet's.

- Decision: `Publish release.cmd` = `release.ps1 -Local` (builds here, `[local-build]` tag). `release.ps1` without
  `-Local` stays for CLAUDE.md's release step (CI builds); `release.sh` is unchanged.
- Decision: the release commit and tag are made locally *before* the tests and build (as before), so the APK's build
  ID is the release commit; a failed test/build undoes them (`git reset --keep HEAD~1`), nothing is pushed.
- Decision: the `windows-scripts` CI job now runs `Build Nagare.cmd debug` + `scripts\check.ps1` (the two .cmd files
  it ran are gone). `setup-sdk.ps1`, `make-keystore.ps1`, `pick-branch.*`, `build-debug.ps1`, `build-release.ps1`
  removed; key creation moved to `New-ReleaseKey` in `lib.ps1` (never replaces a key; `make-keystore.sh` stays).
- Not verified anywhere: everything interactive on Windows (see docs/HANDOFF.md, Windows scripts), PowerShell 5.1
  parsing of the changed `.ps1` files (no PowerShell here; reviewed by reading only).
- Transition: an old `Build Nagare (debug|release).cmd` double-clicked once after this merges pulls, finds itself
  deleted and closes; the new files work from then on.
