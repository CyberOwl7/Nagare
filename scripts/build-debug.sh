#!/usr/bin/env bash
# Builds debug APKs (arm64-v8a) into dist/.
source "$(dirname "$0")/lib.sh"
pull_latest "$@"
require_java; require_sdk
gradle assembleDebug
copy_to_dist debug
