#!/usr/bin/env bash
# Publishes a release: bumps the version, rolls changelog fragments into CHANGELOG.md, commits, tags vX.Y.Z and
# pushes. The tag triggers .github/workflows/release.yml, which builds signed APKs and creates the GitHub Release.
# Usage: scripts/release.sh 0.2.0
source "$(dirname "$0")/lib.sh"
version=${1:-}
[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || die "Usage: scripts/release.sh X.Y.Z"
command -v git >/dev/null || die "git is required"
command -v node >/dev/null || die "node is required (for scripts/changelog.js)"
[ -z "$(git status --porcelain)" ] || die "Working tree not clean"
branch=$(git rev-parse --abbrev-ref HEAD)
[ "$branch" = main ] || die "Release from main (currently on $branch)"
git rev-parse "v$version" >/dev/null 2>&1 && die "Tag v$version already exists"

code=$(grep '^nagare.versionCode=' gradle.properties | cut -d= -f2)
sed -i.bak "s/^nagare.versionName=.*/nagare.versionName=$version/; s/^nagare.versionCode=.*/nagare.versionCode=$((code + 1))/" gradle.properties
rm -f gradle.properties.bak
node scripts/changelog.js release "$version"
git add gradle.properties CHANGELOG.md changelog.d
git commit -m "Release $version"
git tag -a "v$version" -m "Nagare $version"
git push origin main "v$version"
echo "Tagged v$version; the release workflow builds and publishes the APKs."
