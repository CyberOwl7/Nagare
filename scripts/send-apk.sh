#!/usr/bin/env bash
# Sends the newest built arm64-v8a APK in dist/ to a phone over Wi-Fi: open the link it prints on the phone.
# No USB or debugging needed. Usage: scripts/send-apk.sh [path-to-apk]
source "$(dirname "$0")/lib.sh"
command -v node >/dev/null || die "node is required (install Node.js LTS)"
apk=${1:-$(ls -t dist/nagare-*-arm64-v8a-*.apk 2>/dev/null | head -1 || true)}
[ -n "$apk" ] && [ -f "$apk" ] || die "No APK built yet. Run scripts/build-debug.sh or scripts/build-release.sh first."
echo "Newest APK: $apk"
case "$apk" in *-debug.apk) echo "This is a DEBUG build. It installs as a second Nagare app next to the release one, not over it." ;; esac
exec node scripts/serve-apk.js "$apk"
