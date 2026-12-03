# 2026-12-03 · claude/loving-dijkstra-mfjss9

Static review of the build/release scripts (no pwsh or Android SDK in the session; Maven Central answered 429, so
Gradle didn't run either).

- Found: GitHub Actions hasn't run any job since 26 November (jobs not started: account payment/spending limit). So
  CI has never run `run.ps1` from #47: it is still unparsed and unrun anywhere. The Status note "the
  `windows-scripts` CI job runs ..." describes the workflow, not a result.
- Fixed: `publish -Ci` skipped the pull/up-to-date check of main and pushed non-atomically; help text truncated;
  `build-libtorrent4j.sh` didn't check for `strings`; dead `event_name` check in `release.yml`.
- Fixed (second PR): `publish` now suggests gradle.properties' version as is when it is newer than every tag (0.7.2
  now), else a patch bump of the newest tag. New first step of the CI `check` job: pwsh parse check of `run.ps1`.
  Neither run here (no pwsh); the parse check proves itself on the PR's first CI run, once Actions runs again.
- Open: `CHANGELOG.md`'s header still names the removed `scripts/release.sh`. Left alone: its header says not to edit
  it on a branch. Fix it on main (point it at `scripts/run.ps1 publish` / "Publish release").
