#!/usr/bin/env bash
# Installs the Android SDK pieces Nagare needs (command-line tools, platform, build tools, platform-tools).
# Idempotent. Uses $ANDROID_HOME, or ~/Android/Sdk by default, and writes local.properties.
source "$(dirname "$0")/lib.sh"
require_java

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
case "$(uname -s)" in
  Linux) OS=linux ;;
  Darwin) OS=mac ;;
  *) die "Unsupported OS for this script; on Windows double-click scripts\Build Nagare.cmd (it sets up the SDK)" ;;
esac

if [ ! -x "$SDK/cmdline-tools/latest/bin/sdkmanager" ]; then
  echo "Downloading Android command-line tools into $SDK ..."
  command -v curl >/dev/null || die "curl is required"
  command -v unzip >/dev/null || die "unzip is required"
  zip=$(curl -fsSL https://dl.google.com/android/repository/repository2-1.xml \
    | grep -Eo "commandlinetools-$OS-[0-9]+_latest\.zip" | sort -t- -k3 -n | tail -1)
  [ -n "$zip" ] || die "Couldn't find the command-line tools download"
  tmp=$(mktemp -d)
  curl -fsSL -o "$tmp/clt.zip" "https://dl.google.com/android/repository/$zip"
  mkdir -p "$SDK/cmdline-tools"
  unzip -q "$tmp/clt.zip" -d "$tmp"
  rm -rf "$SDK/cmdline-tools/latest"
  mv "$tmp/cmdline-tools" "$SDK/cmdline-tools/latest"
  rm -rf "$tmp"
fi

yes | "$SDK/cmdline-tools/latest/bin/sdkmanager" --licenses >/dev/null || true
"$SDK/cmdline-tools/latest/bin/sdkmanager" "platform-tools" "platforms;android-37.2" "build-tools;37.0.0"

if ! grep -qs '^sdk.dir=' local.properties; then
  echo "sdk.dir=$SDK" >> local.properties
fi
echo "Android SDK ready at $SDK"
