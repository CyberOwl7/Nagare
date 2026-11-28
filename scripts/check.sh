#!/usr/bin/env bash
# What CI runs: unit tests, Android lint and a debug build.
source "$(dirname "$0")/lib.sh"
require_java; require_sdk
gradle :buildSrc:test test lintDebug assembleDebug
