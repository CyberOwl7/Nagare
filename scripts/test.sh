#!/usr/bin/env bash
# Runs all unit tests (JVM + Robolectric, including the local-seeder torrent test).
source "$(dirname "$0")/lib.sh"
require_java; require_sdk
gradle test "$@"
