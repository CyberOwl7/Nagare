### Changed

- The build scripts (`Build Nagare (debug|release).cmd`, `build-debug`, `build-release`, `run.sh`) now get the latest
  commits of the checked-out branch from GitHub before building, and restart themselves if that updated them.
  Offline, or with local commits or changes in the way, they warn and build the local copy.
