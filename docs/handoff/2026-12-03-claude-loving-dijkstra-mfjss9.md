# 2026-12-03 · claude/loving-dijkstra-mfjss9

Static review of the build/release scripts (no pwsh or Android SDK in the session; Maven Central answered 429, so
Gradle didn't run either).

- Found: GitHub Actions hasn't run any job since 26 November (jobs not started: account payment/spending limit). So
  CI has never run `run.ps1` from #47: it is still unparsed and unrun anywhere. The Status note "the
  `windows-scripts` CI job runs ..." describes the workflow, not a result.
- Fixed: `publish -Ci` skipped the pull/up-to-date check of main and pushed non-atomically; help text truncated;
  `build-libtorrent4j.sh` didn't check for `strings`; dead `event_name` check in `release.yml`.
- Open: `publish` suggests a patch bump of max(gradle.properties, tags), so an unreleased version already in
  gradle.properties (0.7.2 now, bumped by a PR) is skipped (suggests 0.7.3). Owner's call whether to suggest it.
- Open: `CHANGELOG.md`'s header still names the removed `scripts/release.sh` (left alone: not edited on branches).
