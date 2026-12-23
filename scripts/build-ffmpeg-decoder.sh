#!/usr/bin/env bash
# Builds the FFmpeg audio decoder's native library (libffmpegJNI.so) into app/src/main/jniLibs/<abi>/. Linux x86_64 only;
# Nagare's normal builds use the committed libraries.
#
# Why: the Jellyfin decoder's Java side fits the Media3 Nagare uses, but its own library is FFmpeg 6.0, and every newer
# one needs a newer Media3. The app's library wins over the one in Jellyfin's AAR. ffmpeg-decoder/ffmpeg_jni.patch also
# fixes a crash of Media3's glue code on audio whose channels change midway.
# The decoders and options match Jellyfin's build.sh and Media3's build_ffmpeg.sh.
#
# Usage: scripts/build-ffmpeg-decoder.sh [abi ...]   (default: all four)
# Downloads (NDK ~0.7 GB from dl.google.com, the rest from GitHub) and builds go to $NAGARE_LT4J_WORK (default
# ~/.cache/nagare-lt4j), shared with build-libtorrent4j.sh. A few minutes per ABI on 4 cores.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
die() { echo "error: $*" >&2; exit 1; }

FFMPEG_TAG=n8.1.4
FFMPEG_COMMIT=b591b1fc0f69af869a2462963b96ef8aeeb456b6
# Must match media3 in gradle/libs.versions.toml: the glue code's functions are the ones the Java side calls.
MEDIA3_TAG=1.8.0
MEDIA3_COMMIT=b7bbc6e2bc3e45ff3ed99884c114c50f03bba5c9
NDK_VERSION=r29
MIN_SDK=26
DECODERS=(flac alac pcm_mulaw pcm_alaw mp3 aac ac3 eac3 dca mlp truehd)

[ "$(uname -s)-$(uname -m)" = "Linux-x86_64" ] || die "Builds on Linux x86_64 only (the NDK's host tools)."
for tool in git curl unzip make cmake patch awk; do command -v "$tool" >/dev/null 2>&1 || die "$tool is required."; done

WORK="${NAGARE_LT4J_WORK:-$HOME/.cache/nagare-lt4j}"
JOBS="$(nproc)"
mkdir -p "$WORK"

NDK="$WORK/android-ndk-$NDK_VERSION"
if [ ! -d "$NDK" ]; then
  zip="$WORK/ndk-$NDK_VERSION.zip"
  if [ ! -s "$zip" ]; then
    curl -fL --retry 3 -o "$zip.part" "https://dl.google.com/android/repository/android-ndk-$NDK_VERSION-linux.zip"
    mv "$zip.part" "$zip"
  fi
  unzip -qq -d "$WORK" "$zip"
fi
BIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"

clone() { # url tag commit dir [sparse path]
  if [ ! -d "$4" ]; then
    rm -rf "$4.part"
    git -c advice.detachedHead=false clone -q --depth 1 --branch "$2" ${5:+--filter=blob:none --sparse} "$1" "$4.part"
    if [ -n "${5:-}" ]; then git -C "$4.part" sparse-checkout set "$5"; fi
    mv "$4.part" "$4"
  fi
  [ "$(git -C "$4" rev-parse HEAD)" = "$3" ] || die "$2 of $1 isn't the commit expected"
}
FFMPEG="$WORK/ffmpeg-$FFMPEG_TAG"
MEDIA3="$WORK/media3-$MEDIA3_TAG"
clone https://github.com/FFmpeg/FFmpeg.git "$FFMPEG_TAG" "$FFMPEG_COMMIT" "$FFMPEG"
clone https://github.com/androidx/media.git "$MEDIA3_TAG" "$MEDIA3_COMMIT" "$MEDIA3" libraries/decoder_ffmpeg

# Media3's CMakeLists.txt expects FFmpeg's headers in ffmpeg/ and its libraries in ffmpeg/android-libs/<abi>/.
JNI="$WORK/ffmpeg-jni"
rm -rf "$JNI" && mkdir -p "$JNI/ffmpeg/android-libs"
cp "$MEDIA3"/libraries/decoder_ffmpeg/src/main/jni/{CMakeLists.txt,ffmpeg_jni.cc} "$JNI"
patch -s -d "$JNI" -p1 <"$ROOT/scripts/ffmpeg-decoder/ffmpeg_jni.patch"

OPTIONS=(--target-os=android --enable-cross-compile --enable-static --disable-shared --enable-pic --disable-doc
  --disable-programs --disable-everything --disable-autodetect --disable-avdevice --disable-avformat --disable-swscale
  --disable-avfilter --disable-symver --enable-swresample --disable-v4l2-m2m --disable-vulkan)
for decoder in "${DECODERS[@]}"; do OPTIONS+=("--enable-decoder=$decoder"); done

build_abi() {
  local abi="$1" triple
  local -a flags
  case "$abi" in
    arm64-v8a)   triple=aarch64-linux-android;    flags=(--arch=aarch64 --cpu=armv8-a) ;;
    armeabi-v7a) triple=armv7a-linux-androideabi; flags=(--arch=arm --cpu=armv7-a "--extra-cflags=-march=armv7-a -mfloat-abi=softfp") ;;
    x86_64)      triple=x86_64-linux-android;     flags=(--arch=x86_64 --cpu=x86-64 --disable-asm) ;;
    x86)         triple=i686-linux-android;       flags=(--arch=x86 --cpu=i686 --disable-asm) ;;
    *) die "Unknown ABI $abi (arm64-v8a, armeabi-v7a, x86_64, x86)" ;;
  esac
  local build="$WORK/ffmpeg-build-$abi" log="$WORK/ffmpeg-$abi.log" inst="$WORK/ffmpeg-out-$abi"
  echo "== $abi (log: $log)"
  rm -rf "$build" "$inst" "$build-jni" && mkdir -p "$build"
  (cd "$build" && "$FFMPEG/configure" --prefix="$inst" --cc="$BIN/$triple$MIN_SDK-clang" --cxx="$BIN/$triple$MIN_SDK-clang++" \
    --nm="$BIN/llvm-nm" --ar="$BIN/llvm-ar" --ranlib="$BIN/llvm-ranlib" --strip="$BIN/llvm-strip" \
    "${flags[@]}" "${OPTIONS[@]}" && make -j"$JOBS" && make install) >"$log" 2>&1 \
    || { tail -n 30 "$log"; die "$abi: FFmpeg build failed"; }
  rm -rf "$JNI/ffmpeg/android-libs/$abi" "$JNI"/ffmpeg/lib{avcodec,avutil,swresample}
  cp -r "$inst/lib" "$JNI/ffmpeg/android-libs/$abi"
  cp -r "$inst"/include/* "$JNI/ffmpeg/"
  (cmake -S "$JNI" -B "$build-jni" -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$abi" -DANDROID_PLATFORM="android-$MIN_SDK" -DCMAKE_BUILD_TYPE=Release \
    && cmake --build "$build-jni") >>"$log" 2>&1 || { tail -n 30 "$log"; die "$abi: glue code build failed"; }

  local so="$build-jni/libffmpegJNI.so" dest="$ROOT/app/src/main/jniLibs/$abi"
  # 16 KB pages: every segment that's loaded must be aligned to 0x4000 or more.
  "$BIN/llvm-readelf" -lW "$so" | awk '$1 == "LOAD" && $NF !~ /^0x[4-9a-f]000$|^0x[0-9a-f]+0000$/ { bad = 1 } END { exit bad }' \
    || die "$abi: $so isn't aligned for 16 KB pages"
  mkdir -p "$dest"
  "$BIN/llvm-strip" --strip-unneeded -o "$dest/libffmpegJNI.so" "$so"
  echo "$abi: $(du -h "$dest/libffmpegJNI.so" | cut -f1) → ${dest#"$ROOT"/}"
}

abis=("$@")
[ ${#abis[@]} -gt 0 ] || abis=(arm64-v8a armeabi-v7a x86 x86_64)
for abi in "${abis[@]}"; do build_abi "$abi"; done
