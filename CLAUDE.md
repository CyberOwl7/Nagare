# Nagare
Release with `pwsh scripts/run.ps1 publish X.Y.Z` on a machine with the release key: it builds and uploads the APK itself. `-Ci` leaves the build to GitHub Actions, which is turned off, so it would publish a tag with no APK. Fold the handoff notes into `docs/HANDOFF.md` and commit them to the default branch first.
