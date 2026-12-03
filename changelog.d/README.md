# Changelog fragments

Each branch writes its changelog entries to its own file here, so parallel branches never conflict on
`CHANGELOG.md`:

- File name: the branch name with `/` replaced by `-`, e.g. `feature-player-gestures.md`.
- Create it with `node scripts/changelog.js new`.
- Use the headings `### Added`, `### Changed` and `### Fixed`, with one `- ` bullet per change.

Publishing a release (`scripts/run.ps1 publish`, or `node scripts/changelog.js release X.Y.Z`) merges all fragments into a new
`CHANGELOG.md` section and deletes them.
