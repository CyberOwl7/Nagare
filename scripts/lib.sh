#!/usr/bin/env bash
# Shared helpers for the build scripts. Sourced, not run.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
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
  echo "APKs in $ROOT/dist:"; ls -1 dist | sed 's/^/  /'
}
