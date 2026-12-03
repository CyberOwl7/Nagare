# 2026-12-03 · claude/overhaul-scripts

All build scripts folded into one runner, `scripts/run.ps1 <command>`, with `.cmd` + `.sh` entry points (Build,
Rebuild (all), Test, Publish release, Send APK to phone).

- Decision: pwsh core (cross-platform) kept 5.1-compatible, so a double-click works on Windows without pwsh; `.sh`
  wrappers now need pwsh on Linux/macOS (the bash-only path is gone).
- Decision: `publish` defaults to the local build (old `release.ps1 -Local`); `-Ci` is the old `release.sh X.Y.Z`
  (tag + push, CI builds). `release.sh --local`'s env-var-only key check is replaced by the ps1 key resolution.
- Decision: `rebuild` now also runs `:buildSrc:test test` (spec: rebuild runs tests). `send-apk` rebuilds when the
  APK is older than HEAD's commit time or an uncommitted change (mtime heuristic).
- Kept: `build-libtorrent4j.sh` (read by `core/torrent/build.gradle.kts` for `LT4J_TAG`; now self-contained),
  `changelog.js`, `serve-apk.js`.
- Not verified: no pwsh in the session container, so `run.ps1` was not even parsed; CI on this PR is the first run
  (ubuntu `setup-sdk` + `Test Nagare.sh`, windows `Build Nagare.cmd debug` + 5.1 `run.ps1 test`). Unverified anywhere:
  everything interactive, `publish`, `send-apk`, `rebuild`, SDK install from scratch on Linux/macOS (unzip path).
