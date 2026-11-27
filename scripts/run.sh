#!/usr/bin/env bash
# Builds the debug app, installs it on the connected device/emulator and launches it.
source "$(dirname "$0")/lib.sh"
pull_latest "$@"
require_java; require_sdk; require_device
gradle assembleDebug
adb=$(adb_bin)
"$adb" install -r "$(device_apk debug)"
"$adb" shell am start -n io.github.cyberowl7.nagare.debug/io.github.cyberowl7.nagare.MainActivity
