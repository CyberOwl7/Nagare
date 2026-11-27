# Changelog fragments

Don't edit CHANGELOG.md on a branch. Each branch writes its entries in its own fragment here:
`node scripts/changelog.cjs new` creates `changelog.d/<branch>.md` and prints its path.
`node scripts/changelog.cjs` shows everything unreleased.

To release, on the up-to-date default branch: run `node scripts/changelog.cjs release [x.y.z]` (the version defaults to
config.xml, then package.json, then Cargo.toml), fold the notes in `docs/handoff/` into the shared notes file and delete them, then
commit and tag `v<x.y.z>`.
