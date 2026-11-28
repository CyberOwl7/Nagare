#!/usr/bin/env bash
# Shared helpers for the build scripts. Sourced, not run.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SELF="$(cd "$(dirname "$0")" && pwd)/$(basename "$0")"  # the script that sourced this, for pull_latest's re-run
cd "$ROOT"

die() { echo "error: $*" >&2; exit 1; }

require_java() {
  command -v java >/dev/null 2>&1 || die "Java 17+ is required (install a JDK, e.g. Temurin 21, and put it on PATH)."
  local v
  v=$(java -version 2>&1 | grep -Eo 'version "[0-9]+' | grep -Eo '[0-9]+$' | head -1)
  [ -n "$v" ] && [ "$v" -ge 17 ] || die "Java 17+ is required, found: $(java -version 2>&1 | head -1)"
}

require_sdk() {
  if [ -z "${ANDROID_HOME:-}" ] && [ -z "${ANDROID_SDK_ROOT:-}" ] && ! grep -qs '^sdk.dir=' local.properties; then
    die "Android SDK not found. Run scripts/setup-sdk.sh, or set ANDROID_HOME."
  fi
}

adb_bin() {
  local sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$(grep -s '^sdk.dir=' local.properties | cut -d= -f2-)}}"
  if command -v adb >/dev/null 2>&1; then echo adb
  elif [ -x "$sdk/platform-tools/adb" ]; then echo "$sdk/platform-tools/adb"
  else die "adb not found. Run scripts/setup-sdk.sh."
  fi
}

require_device() {
  local adb; adb=$(adb_bin)
  [ "$("$adb" devices | sed 1d | grep -c 'device$')" -ge 1 ] || die "No device or emulator connected (check 'adb devices', enable USB debugging)."
}

# Build scripts call this first, so they always build the latest pull: gets the checked-out branch's newest commits
# from GitHub (fast-forward only) and, if that changed anything, runs the calling script again so its new version is
# used. Skips quietly without git, outside a git checkout or on a detached HEAD. If the pull fails (offline, local
# commits, uncommitted changes in the way), it warns and builds the local copy; it never stashes, resets or discards.
# A function, so bash has read all of it before git can rewrite the running script.
pull_latest() {
  [ -z "${NAGARE_PULLED:-}" ] || return 0
  export NAGARE_PULLED=1
  command -v git >/dev/null 2>&1 && [ -e "$ROOT/.git" ] || return 0
  local branch before out why=""
  branch=$(git symbolic-ref --short -q HEAD 2>/dev/null) || return 0
  before=$(git rev-parse HEAD)
  echo "==> Getting the latest $branch from GitHub"
  if ! out=$(git pull --ff-only origin "$branch" 2>&1); then
    case "$out" in
      *"would be overwritten"*|*"commit your changes"*) why=" (you have uncommitted changes in files it would update)" ;;
      *"fast-forward"*|*"diverg"*) why=" (this branch has local commits that aren't on GitHub)" ;;
      *"couldn't find remote ref"*) why=" (the branch isn't on GitHub)" ;;
      *"resolve host"*|*"unable to access"*|*"Could not read from remote"*) why=" (GitHub couldn't be reached; offline?)" ;;
    esac
    echo "warning: couldn't get the latest $branch from GitHub$why." >&2
    echo "warning: building the local copy, which may not be the latest. Git said:" >&2
    printf '%s\n' "$out" | sed '/^hint:/d' | tail -n 5 | sed 's/^/  /' >&2
    return 0
  fi
  if [ "$(git rev-parse HEAD)" = "$before" ]; then echo "Already up to date."; return 0; fi
  echo "Updated to $(git log -1 --format='%h %s'). Restarting with the new scripts."
  exec "$BASH" "$SELF" "$@"
}

gradle() { ./gradlew --console=plain "$@"; }

# APKs for the device's ABI, falling back to the universal one.
device_apk() {
  local variant=$1 adb abi apk
  adb=$(adb_bin)
  abi=$("$adb" shell getprop ro.product.cpu.abi | tr -d '\r')
  apk=$(ls app/build/outputs/apk/"$variant"/app-"$abi"-"$variant"*.apk 2>/dev/null | head -1 || true)
  [ -n "$apk" ] || apk=$(ls app/build/outputs/apk/"$variant"/app-universal-"$variant"*.apk | head -1)
  echo "$apk"
}

copy_to_dist() {
  local variant=$1
  mkdir -p dist
  local version; version=$(grep '^nagare.versionName=' gradle.properties | cut -d= -f2)
  for apk in app/build/outputs/apk/"$variant"/*.apk; do
    local name; name=$(basename "$apk" | sed "s/^app-/nagare-$version-/; s/-unsigned//")
    cp "$apk" "dist/$name"
  done
  local id; id=$(grep -rho 'BUILD_ID = "[^"]*"' app/build/generated/source/buildConfig/"$variant" 2>/dev/null | head -1 | cut -d'"' -f2)
  echo "Nagare $version (build ${id:-unknown})"
  echo "APKs in $ROOT/dist:"; ls -1 dist | sed 's/^/  /'
}
