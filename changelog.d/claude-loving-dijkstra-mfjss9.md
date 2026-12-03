### Added

### Changed

- Scripts: `run.ps1 publish` suggests gradle.properties' version as is when it is newer than every tag (PRs bump it ahead of a release), instead of skipping past it; otherwise a patch bump of the newest tag. CI parses `scripts/run.ps1` on ubuntu before anything else runs. (Revert: `git revert` the commit "Scripts: publish suggests the unreleased gradle.properties version"; `run.ps1`, `ci.yml` and README only.)

### Fixed

- Scripts: `run.ps1 publish -Ci` now pulls and checks that main matches GitHub's before tagging, and pushes main and the tag atomically, so a rejected push of main can no longer start a release build of a tag that isn't on main. `run.ps1 help` shows its full usage again (the last line was cut off). `build-libtorrent4j.sh` checks for `strings` up front instead of failing after the build. (Revert: `git revert` this branch's commit; scripts and `release.yml` only.)
