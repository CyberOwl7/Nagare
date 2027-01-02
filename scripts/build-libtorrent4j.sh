#!/usr/bin/env bash
# Builds libtorrent4j's Android native library (libtorrent4j.so) with thread-safe OpenSSL, into
# core/torrent/src/main/jniLibs/<abi>/. Linux x86_64 only; Nagare's normal builds use the committed libraries.
#
# Why: upstream's release builds configure OpenSSL with no-threads, so its locks do nothing and its reference counts
# aren't atomic. libtorrent hashes through OpenSSL's shared, reference-counted digests, and the fast disk engine
# hashes on several threads at once: double frees, then a crash in evp_md_init_internal (owner's tombstones).
# Everything else matches upstream's .github/workflows/android.yml at the pinned tag.
#
# Usage: scripts/build-libtorrent4j.sh [abi ...]   (default: arm64-v8a)
# Downloads (NDK ~0.7 GB from dl.google.com; the rest from GitHub: Boost, OpenSSL, sources) and builds go to $NAGARE_LT4J_WORK (default ~/.cache/nagare-lt4j);
# re-running reuses them. About 20-30 minutes per ABI on 4 cores.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
die() { echo "error: $*" >&2; exit 1; }

# The tag must match the Java bindings' version (libtorrent4j in gradle/libs.versions.toml): the JNI glue is the same.
LT4J_TAG=v2.1.0-39
NDK_VERSION=r29
BOOST_DOT_VERSION=1.90.0
BOOST_SHA256=e848446c6fec62d8a96b44ed7352238b3de040b8b9facd4d6963b32f541e00f5
OPENSSL_VERSION=3.5.10
OPENSSL_SHA256=809c73022dfbda5dc7c6c6908cb838d59cbbace61c02f4e6b5cbf0b3c456ca03
# Upstream's options without no-threads.
OPENSSL_OPTS="no-deprecated no-shared no-makedepend no-static-engine no-stdio no-posix-io no-ui-console no-zlib
  no-zlib-dynamic -fno-strict-aliasing -fvisibility=hidden -O3"

[ "$(uname -s)-$(uname -m)" = "Linux-x86_64" ] || die "Builds on Linux x86_64 only (the NDK's host tools)."
for tool in git curl sha256sum unzip tar make perl c++ cmake strings xz; do command -v "$tool" >/dev/null 2>&1 || die "$tool is required."; done

WORK="${NAGARE_LT4J_WORK:-$HOME/.cache/nagare-lt4j}"
JOBS="$(nproc)"
mkdir -p "$WORK"

fetch() { # url file [sha256]
  [ -s "$2" ] && return
  echo "Downloading $1"
  curl -fL --retry 3 -o "$2.part" "$1"
  if [ -n "${3:-}" ]; then echo "$3  $2.part" | sha256sum -c --quiet || die "$1 isn't the file expected"; fi
  mv "$2.part" "$2"
}

NDK="$WORK/android-ndk-$NDK_VERSION"
if [ ! -d "$NDK" ]; then
  fetch "https://dl.google.com/android/repository/android-ndk-$NDK_VERSION-linux.zip" "$WORK/ndk-$NDK_VERSION.zip"
  unzip -qq -d "$WORK" "$WORK/ndk-$NDK_VERSION.zip"
fi
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64"

BOOST="$WORK/boost-$BOOST_DOT_VERSION"
if [ ! -x "$BOOST/b2" ]; then
  fetch "https://github.com/boostorg/boost/releases/download/boost-$BOOST_DOT_VERSION/boost-$BOOST_DOT_VERSION-b2-nodocs.tar.gz" \
    "$BOOST.tar.gz" "$BOOST_SHA256"
  rm -rf "$BOOST" && tar xzf "$BOOST.tar.gz" -C "$WORK"
  (cd "$BOOST" && ./bootstrap.sh >/dev/null)
fi

SRC="$WORK/libtorrent4j-$LT4J_TAG"
if [ ! -f "$SRC/swig/deps/libtorrent/include/libtorrent/version.hpp" ]; then
  rm -rf "$SRC"
  git clone -q --depth 1 --branch "$LT4J_TAG" --recurse-submodules --shallow-submodules \
    https://github.com/aldenml/libtorrent4j.git "$SRC"
fi

OPENSSL_TGZ="$WORK/openssl-$OPENSSL_VERSION.tar.gz"
fetch "https://github.com/openssl/openssl/releases/download/openssl-$OPENSSL_VERSION/openssl-$OPENSSL_VERSION.tar.gz" \
  "$OPENSSL_TGZ" "$OPENSSL_SHA256"

build_abi() {
  local abi="$1" triple ossl_target ossl_flags jam toolset
  case "$abi" in
    arm64-v8a)   triple=aarch64-linux-android28;     ossl_target=linux-aarch64; ossl_flags="-march=armv8-a+crypto"; jam=android-arm64-config.jam;  toolset=clang-arm64 ;;
    armeabi-v7a) triple=armv7a-linux-androideabi28;  ossl_target=linux-armv4;   ossl_flags="-march=armv7-a -mfpu=neon"; jam=android-arm-config.jam; toolset=clang-linux-arm ;;
    x86_64)      triple=x86_64-linux-android28;      ossl_target=linux-x86_64;  ossl_flags="";                       jam=android-x86_64-config.jam; toolset=clang-x86_64 ;;
    x86)         triple=i686-linux-android28;        ossl_target=linux-elf;     ossl_flags="";                       jam=android-x86-config.jam;    toolset=clang-x86 ;;
    *) die "Unknown ABI $abi (arm64-v8a, armeabi-v7a, x86_64, x86)" ;;
  esac
  local out="$WORK/out/$abi" ossl="$WORK/openssl-$OPENSSL_VERSION-$abi"
  echo "== $abi"
  export CC="$TOOLCHAIN/bin/$triple-clang" CXX="$TOOLCHAIN/bin/$triple-clang++" AR="$TOOLCHAIN/bin/llvm-ar" \
    LD="$TOOLCHAIN/bin/ld" RANLIB="$TOOLCHAIN/bin/llvm-ranlib" ANDROID_TOOLCHAIN="$TOOLCHAIN"

  if [ ! -f "$ossl/lib/libcrypto.a" ]; then
    local tree="$WORK/openssl-src-$abi"
    rm -rf "$tree" "$ossl" && mkdir -p "$tree" && tar xzf "$OPENSSL_TGZ" -C "$tree" --strip-components=1
    echo "OpenSSL $OPENSSL_VERSION (log: $WORK/openssl-$abi.log)"
    # shellcheck disable=SC2086 # word splitting intended
    (cd "$tree" && ./Configure "$ossl_target" $OPENSSL_OPTS $ossl_flags -fPIC --prefix="$ossl" \
      && make -j"$JOBS" && make install_sw) >"$WORK/openssl-$abi.log" 2>&1 || { tail -n 30 "$WORK/openssl-$abi.log"; die "$abi: OpenSSL build failed"; }
    if [ -d "$ossl/lib64" ]; then mv "$ossl/lib64" "$ossl/lib"; fi
  fi

  echo "libtorrent4j (log: $WORK/b2-$abi.log)"
  # libdatachannel's Jamfile builds usrsctp and libjuice with CMake inside the source tree, where the first ABI's
  # compiler stays cached (upstream's CI builds each ABI in a fresh checkout).
  rm -rf "$out" "$SRC"/swig/deps/libtorrent/deps/libdatachannel/deps/{usrsctp,libjuice}/build-*
  (cd "$SRC/swig" && BOOST_ROOT="$BOOST" OPENSSL_ROOT="$ossl" LIBTORRENT_ROOT="$SRC/swig/deps/libtorrent" \
    "$BOOST/b2" -j"$JOBS" --user-config="config/$jam" variant=release toolset="$toolset" target-os=android \
    location="$out") >"$WORK/b2-$abi.log" 2>&1 || { grep -m 20 -E 'error|failed' "$WORK/b2-$abi.log"; die "$abi: build failed"; }

  local so="$out/libtorrent4j.so" dest="$ROOT/core/torrent/src/main/jniLibs/$abi"
  [ -f "$so" ] || die "$abi: b2 produced no libtorrent4j.so"
  # The thread-safe build compiles OpenSSL's pthread locking; upstream's has threads_none.c.
  strings "$so" | grep 'threads_pthread\.c' >/dev/null || die "$abi: OpenSSL in $so isn't the threaded build"
  strings "$so" | grep "OpenSSL $OPENSSL_VERSION " >/dev/null || die "$abi: $so doesn't have OpenSSL $OPENSSL_VERSION"
  mkdir -p "$dest"
  # The function names stay, compressed: Android's crash reports then name the functions.
  "$ROOT/scripts/strip-native.sh" "$TOOLCHAIN/bin" "$so" "$dest/libtorrent4j.so"
  echo "$abi: $(du -h "$dest/libtorrent4j.so" | cut -f1) → ${dest#"$ROOT"/}"
}

abis=("$@")
[ ${#abis[@]} -gt 0 ] || abis=(arm64-v8a)
for abi in "${abis[@]}"; do build_abi "$abi"; done
