### Added

### Changed

- Windows: the `scripts` folder has four double-click files: `Build Nagare.cmd` (asks Release or Debug, Enter = Release), `Rebuild Nagare (all).cmd`, `Send APK to phone.cmd` (offers to build an APK first if there is none) and `Publish release.cmd`, which now builds the release on this PC, suggests the next version, checks the GitHub CLI, `main` and the release key first, and finishes an unfinished release when run again. A missing release key is created by the release build after a warning. Removed: the separate debug/release build files, `Pick branch and build`, `Make new release key`, `Run tests`, `Run all checks (like CI)`, `Set up Android SDK` and the GitHub-builds-it `Publish release` (use `scripts/release.sh X.Y.Z` for that). The first double-click of an old build file after updating gets the new files and then closes; use the new ones. To undo, revert this branch's merge commit.

### Fixed
