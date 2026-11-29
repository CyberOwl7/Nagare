#!/usr/bin/env bash
# Full rebuild from scratch: deletes every build output and project cache (dist/, all build/ folders, .gradle/,
# .kotlin/, .cxx/), then builds the debug APKs and, when the release key is set up, the signed release APKs into
# dist/, without Gradle's build cache. The release build needs the same variables as build-release.sh; without them
# it is skipped with a message and the script exits with 2 after the debug build.
source "$(dirname "$0")/lib.sh"
pull_latest "$@"
require_java; require_sdk

echo "==> Deleting build outputs and caches"
./gradlew --stop >/dev/null 2>&1 || true
find . -path ./.git -prune -o -type d \( -name build -o -name .gradle -o -name .kotlin -o -name .cxx \
  -o -name .externalNativeBuild \) -prune -print | while read -r d; do echo "  $d"; rm -rf "$d"; done
rm -rf dist

tasks=(assembleDebug) skipped=""
for v in NAGARE_KEYSTORE NAGARE_KEYSTORE_PASSWORD NAGARE_KEY_ALIAS NAGARE_KEY_PASSWORD; do
  [ -n "${!v:-}" ] || { skipped="$v is not set (see the header of build-release.sh)"; break; }
done
[ -n "$skipped" ] || [ -f "$NAGARE_KEYSTORE" ] || skipped="keystore not found: $NAGARE_KEYSTORE"
[ -n "$skipped" ] || tasks+=(assembleRelease)

echo "==> Building ${tasks[*]}"
gradle --no-build-cache "${tasks[@]}"
copy_to_dist debug
if [ -n "$skipped" ]; then
  echo "warning: release build SKIPPED: $skipped" >&2
  exit 2
fi
copy_to_dist release
