# 2026-11-27 · claude/build-latest-pull
Build scripts pull the latest of the checked-out branch (ff-only) before building; helpers `pull_latest` (lib.sh) and `Update-FromGitHub` (lib.ps1).

- Decisions: guard env var `NAGARE_PULLED`. The `.cmd` files pull via `Update-FromGitHub` inside one `( ... )` block and always re-run themselves (cmd reads batch files incrementally); the `.ps1` re-runs only when HEAD moved. Pull failures warn and continue, nothing is stashed or reset.
- Skipped on purpose: install-release.sh and send-apk (install an already built APK), setup-sdk (doesn't build the app), check/test, release, make-keystore, pick-branch (already pulls).
- Untested: the `.cmd`/`.ps1` changes have not run on Windows (no pwsh here either, so not even parse-checked). The bash helper was tried in a temp clone with a local bare origin (ahead, up to date, uncommitted change in the way, diverged, offline, detached, no .git).
