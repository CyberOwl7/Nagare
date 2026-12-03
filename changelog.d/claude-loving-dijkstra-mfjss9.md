### Added

### Changed

### Fixed

- Scripts: `run.ps1 publish -Ci` now pulls and checks that main matches GitHub's before tagging, and pushes main and the tag atomically, so a rejected push of main can no longer start a release build of a tag that isn't on main. `run.ps1 help` shows its full usage again (the last line was cut off). `build-libtorrent4j.sh` checks for `strings` up front instead of failing after the build. (Revert: `git revert` this branch's commit; scripts and `release.yml` only.)
