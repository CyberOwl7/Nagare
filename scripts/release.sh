#!/usr/bin/env bash
# Publishes a release: bumps the version, rolls changelog fragments into CHANGELOG.md, commits, tags vX.Y.Z and
# pushes. The tag triggers .github/workflows/release.yml, which builds signed APKs and creates the GitHub Release.
# Usage: scripts/release.sh [--local] 0.2.0
# With --local, this machine builds the signed APKs (scripts/build-release.sh, with its NAGARE_* variables) and
# publishes the GitHub Release itself through the GitHub CLI (gh); the tag is marked [local-build], so the release
# workflow skips it. Needs gh, logged in (gh auth login).
source "$(dirname "$0")/lib.sh"
version="" local_build=""
for arg in "$@"; do
  case "$arg" in
    --local) local_build=1 ;;
    *) [ -z "$version" ] || die "Usage: scripts/release.sh [--local] X.Y.Z"; version=$arg ;;
  esac
done
[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || die "Usage: scripts/release.sh [--local] X.Y.Z"
command -v git >/dev/null || die "git is required"
command -v node >/dev/null || die "node is required (for scripts/changelog.js)"
[ -z "$(git status --porcelain)" ] || die "Working tree not clean"
branch=$(git rev-parse --abbrev-ref HEAD)
[ "$branch" = main ] || die "Release from main (currently on $branch)"
git rev-parse "v$version" >/dev/null 2>&1 && die "Tag v$version already exists"
tag="v$version"

if [ -n "$local_build" ]; then
  command -v gh >/dev/null || die "the GitHub CLI (gh) is needed to publish from here: install it (https://cli.github.com; Windows: winget install GitHub.cli), then run 'gh auth login'"
  gh auth status >/dev/null 2>&1 || die "the GitHub CLI isn't logged in: run 'gh auth login', then run this again"
  git fetch -q origin main
  [ "$(git rev-parse HEAD)" = "$(git rev-parse origin/main)" ] ||
    die "your main differs from GitHub's main; get it up to date first (git pull --ff-only)"
  for v in NAGARE_KEYSTORE NAGARE_KEYSTORE_PASSWORD NAGARE_KEY_ALIAS NAGARE_KEY_PASSWORD; do
    [ -n "${!v:-}" ] || die "$v is not set (the release key; see scripts/build-release.sh)"
  done
  [ -f "$NAGARE_KEYSTORE" ] || die "Release key not found: $NAGARE_KEYSTORE"
  # The same AniList client ID lookup as app/build.gradle.kts: the ANILIST_CLIENT_ID variable, else the Gradle
  # property nagare.anilistClientId. CI releases have one built in, so a local release must too.
  gradle_props="${GRADLE_USER_HOME:-$HOME/.gradle}/gradle.properties"
  client_id=${ANILIST_CLIENT_ID:-$(printenv ORG_GRADLE_PROJECT_nagare.anilistClientId || true)}
  [ -n "${client_id// /}" ] || client_id=$(grep -hs '^[[:space:]]*nagare\.anilistClientId[[:space:]]*[=:]' "$gradle_props" gradle.properties | head -1 | cut -d= -f2- | tr -d '[:space:]' || true)
  [ -n "$client_id" ] || die "no AniList client ID would be built in (CI releases have one). Export ANILIST_CLIENT_ID=<id>, or add the line nagare.anilistClientId=<id> to $gradle_props, then run this again."
fi

code=$(grep '^nagare.versionCode=' gradle.properties | cut -d= -f2)
sed -i.bak "s/^nagare.versionName=.*/nagare.versionName=$version/; s/^nagare.versionCode=.*/nagare.versionCode=$((code + 1))/" gradle.properties
rm -f gradle.properties.bak
node scripts/changelog.js release "$version"
git add gradle.properties CHANGELOG.md changelog.d
git commit -m "Release $version"
if [ -z "$local_build" ]; then
  git tag -a "$tag" -m "Nagare $version"
  git push origin main "$tag"
  echo "Tagged $tag; the release workflow builds and publishes the APKs."
  exit 0
fi

# The marker line tells .github/workflows/release.yml not to build or publish this tag.
git tag -a "$tag" -m "Nagare $version" -m "[local-build]"
undo() {
  git tag -d "$tag" >/dev/null
  git reset -q --keep HEAD~1
  die "$1, so the release commit and tag $tag were undone. Nothing was pushed."
}
# The unit tests first, as the release workflow runs them.
echo "==> Running the tests"
bash scripts/test.sh || undo "the tests failed"
echo "==> Building signed release APKs here"
rm -f dist/nagare-"$version"-*-release.apk
build_ok=1
NAGARE_PULLED=1 bash scripts/build-release.sh || build_ok=""
shopt -s nullglob
apks=(dist/nagare-"$version"-*-release.apk)
[ -n "$build_ok" ] && [ -f "dist/nagare-$version-universal-release.apk" ] || undo "the build failed (or made no universal APK)"

files=$(printf '"%s" ' "${apks[@]}")
echo "==> Pushing main and the tag"
git push --atomic origin main "$tag" ||
  die "pushing failed. The release commit and tag are still here; to finish, run: git push --atomic origin main $tag  then: gh release create $tag $files--verify-tag --title \"Nagare $tag\" --notes \"Nagare $version\""

# Release notes: this version's CHANGELOG.md section, extracted as the release workflow does.
notes=$(mktemp "${TMPDIR:-/tmp}/nagare-notes.XXXXXX")
awk -v v="$version" '$0 ~ "^## "v" " {f=1; next} /^## / && f {exit} f' CHANGELOG.md > "$notes"
[ -s "$notes" ] || echo "Nagare $version" > "$notes"

echo "==> Publishing the GitHub Release $tag"
gh release create "$tag" "${apks[@]}" --verify-tag --title "Nagare $tag" --notes-file "$notes" ||
  die "the tag is pushed, but creating the GitHub Release failed. Retry with: gh release create $tag $files--verify-tag --title \"Nagare $tag\" --notes-file \"$notes\""
rm -f "$notes"
echo "Published $tag with the APKs built here."
