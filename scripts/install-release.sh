#!/usr/bin/env bash
# Installs the release APK from dist/ (run build-release.sh first) on the connected device.
source "$(dirname "$0")/lib.sh"
require_device
adb=$(adb_bin)
apk=$(ls -t dist/nagare-*-arm64-v8a-release.apk 2>/dev/null | head -1 || true)
[ -n "$apk" ] || die "No release APK in dist/. Run scripts/build-release.sh first."
"$adb" install -r "$apk"
"$adb" shell am start -n io.github.cyberowl7.nagare/io.github.cyberowl7.nagare.MainActivity
