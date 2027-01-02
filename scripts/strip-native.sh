#!/usr/bin/env bash
# Strips a native library but keeps its function names, compressed, where Android's crash reports look for them
# (.gnu_debugdata, the "mini debug info" Android's own libraries have). The code itself isn't touched. An ordinary
# symbol table made up a third of libtorrent4j.so; this way it's a fortieth.
#
# Usage: scripts/strip-native.sh <dir with llvm-nm and llvm-objcopy> <in.so> <out.so>   (in and out may be the same)
# A library that was stripped before is copied as it is.
set -euo pipefail
[ $# -eq 3 ] || { echo "usage: $0 <llvm bin dir> <in.so> <out.so>" >&2; exit 1; }
BIN="$1" IN="$2" OUT="$3"
command -v xz >/dev/null 2>&1 || { echo "error: xz is required." >&2; exit 1; }
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

# The functions, without those the dynamic symbol table names anyway.
"$BIN/llvm-nm" "$IN" --format=posix --defined-only 2>/dev/null | awk '$2 ~ /^[TtWw]$/ { print $1 }' | LC_ALL=C sort -u > "$TMP/functions"
"$BIN/llvm-nm" -D "$IN" --format=posix --defined-only | awk '{ print $1 }' | LC_ALL=C sort -u > "$TMP/dynamic"
LC_ALL=C comm -23 "$TMP/functions" "$TMP/dynamic" > "$TMP/keep"
if [ ! -s "$TMP/keep" ]; then
  [ "$IN" -ef "$OUT" ] || cp "$IN" "$OUT"
  exit 0
fi
"$BIN/llvm-objcopy" --only-keep-debug "$IN" "$TMP/names"
"$BIN/llvm-objcopy" --strip-all --remove-section=.comment --keep-symbols="$TMP/keep" "$TMP/names"
xz -9e -T1 --check=crc32 "$TMP/names"
"$BIN/llvm-objcopy" --strip-all "$IN" "$TMP/stripped"
"$BIN/llvm-objcopy" --add-section=.gnu_debugdata="$TMP/names.xz" "$TMP/stripped" "$TMP/out"
chmod --reference="$IN" "$TMP/out"
mv "$TMP/out" "$OUT"
