### Added

### Changed

- Scripts: one runner, `scripts/run.ps1` (`build`, `rebuild`, `test`, `publish`, `send-apk`, `setup-sdk`, `new-key`), works on Windows, Linux and macOS; `scripts/` has five entry points as `.cmd` (double-click) and `.sh`: `Build Nagare`, `Rebuild Nagare (all)` (now also runs the unit tests), `Test Nagare` (new), `Publish release` and `Send APK to phone` (now rebuilds an APK older than the latest changes). Linux/macOS need PowerShell 7 (`pwsh`). Removed: `build-debug.sh`, `build-release.sh`, `rebuild.sh`, `run.sh`, `install-release.sh`, `send-apk.sh`, `test.sh`, `check.sh`, `setup-sdk.sh`, `make-keystore.sh` (now `run.ps1 new-key`), `release.sh` (now `run.ps1 publish [X.Y.Z] [-Ci]`) and the separate `.ps1` files.

### Fixed
