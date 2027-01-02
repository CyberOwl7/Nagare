#!/usr/bin/env bash
# Builds libass (libass.so), which draws styled subtitles, into app/src/main/jniLibs/<abi>/. Linux x86_64 only; Nagare's
# normal builds use the committed libraries.
#
# Why: subtitles bring their own fonts, and FreeType, which reads them, is inside libass.so. FreeType up to 2.14.3 writes
# past its memory on a crafted font (Project Zero, June 2026), and no ass-kt release has a newer one yet. The app's
# library wins over the one in ass-kt's AAR; ass-kt's own libasskt.so calls it, and only through libass's functions.
# The parts and settings are ass-kt's, minus what fonts in subtitles don't need (FreeType's PNG, bzip2 and Brotli).
#
# Usage: scripts/build-libass.sh [abi ...]   (default: all four)
# Needs meson 1.4 or newer (pip install meson), ninja, cmake, gperf and, for x86, nasm.
# Downloads (NDK ~0.7 GB from dl.google.com, the rest from GitHub and SourceForge) and builds go to $NAGARE_LT4J_WORK
# (default ~/.cache/nagare-lt4j), shared with build-libtorrent4j.sh. About a minute per ABI on 4 cores.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
die() { echo "error: $*" >&2; exit 1; }

NDK_VERSION=r29
MIN_SDK=26
LIBASS_VERSION=0.17.5
FREETYPE_VERSION=2.15.0
FONTCONFIG_VERSION=2.18.3

[ "$(uname -s)-$(uname -m)" = "Linux-x86_64" ] || die "Builds on Linux x86_64 only (the NDK's host tools)."
for tool in curl sha256sum unzip tar make cmake ninja meson gperf nasm awk strings; do
  command -v "$tool" >/dev/null 2>&1 || die "$tool is required."
done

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

source_of() { # name url sha256: unpacks it into $WORK/libass-src/<name>
  local file="$WORK/libass-dl/${2##*/}" dir="$WORK/libass-src/$1"
  mkdir -p "$WORK/libass-dl"
  if [ ! -s "$file" ]; then
    echo "Downloading $2"
    curl -fsSL --retry 3 -o "$file.part" "$2"
    mv "$file.part" "$file"
  fi
  echo "$3  $file" | sha256sum -c --quiet || die "$file isn't the file expected"
  rm -rf "$dir" && mkdir -p "$dir"
  tar xf "$file" -C "$dir" --strip-components=1
}
GITHUB=https://github.com
source_of libass "$GITHUB/libass/libass/releases/download/$LIBASS_VERSION/libass-$LIBASS_VERSION.tar.xz" \
  2dca25c0e0c837ddf00b52011b3f82cac1e4ddd3ad018227806b0c2288864acc
source_of freetype "https://download.sourceforge.net/project/freetype/freetype2/$FREETYPE_VERSION/freetype-$FREETYPE_VERSION.tar.xz" \
  93cd47eb719c325107f2d3cf087d06299e944c3b48a40b55537302304dea1dd5
source_of harfbuzz "$GITHUB/harfbuzz/harfbuzz/releases/download/15.0.0/harfbuzz-15.0.0.tar.xz" \
  968536e9abd782f07f7954044c0c4020199fcdd39b41d221ec42d2a3be4a44df
source_of fribidi "$GITHUB/fribidi/fribidi/releases/download/v1.0.16/fribidi-1.0.16.tar.xz" \
  1b1cde5b235d40479e91be2f0e88a309e3214c8ab470ec8a2744d82a5a9ea05c
source_of unibreak "$GITHUB/adah1972/libunibreak/releases/download/libunibreak_7_0/libunibreak-7.0.tar.gz" \
  8c9a6e121736cd0d5c890ae3ae96f3f4010a19aa040f1dbded833a62a87717d3
source_of expat "$GITHUB/libexpat/libexpat/releases/download/R_2_11_0/expat-2.11.0.tar.xz" \
  61e7614b602201c28a189dafee78f5bceaee192bbde46a930752ff09cf5542fa
# Meson's copy of the release: fontconfig's own server isn't reachable from every build machine.
source_of fontconfig "$GITHUB/mesonbuild/wrapdb/releases/download/fontconfig_$FONTCONFIG_VERSION-1/fontconfig-$FONTCONFIG_VERSION.tar.xz" \
  4f7b554a38cdf78c033f666c8871f3749e14a094f65a07f630c91ed0b43d35e3

build_abi() {
  local abi="$1" triple cpu family
  case "$abi" in
    arm64-v8a)   triple=aarch64-linux-android;    cpu=aarch64; family=aarch64 ;;
    armeabi-v7a) triple=armv7a-linux-androideabi; cpu=armv7a;  family=arm ;;
    x86_64)      triple=x86_64-linux-android;     cpu=x86_64;  family=x86_64 ;;
    x86)         triple=i686-linux-android;       cpu=i686;    family=x86 ;;
    *) die "Unknown ABI $abi (arm64-v8a, armeabi-v7a, x86_64, x86)" ;;
  esac
  local inst="$WORK/libass-out-$abi" build="$WORK/libass-build-$abi" log="$WORK/libass-$abi.log"
  local cc="$BIN/$triple$MIN_SDK-clang"
  echo "== $abi (log: $log)"
  rm -rf "$inst" "$build" && mkdir -p "$inst/lib/pkgconfig" "$build"
  : >"$log"
  # zlib is Android's own.
  printf 'Name: zlib\nDescription: Android zlib\nVersion: 1.2.11\nLibs: -lz\nCflags:\n' >"$inst/lib/pkgconfig/zlib.pc"
  cat >"$build/cross.ini" <<EOF
[binaries]
c = '$cc'
cpp = '$cc++'
ar = '$BIN/llvm-ar'
strip = '$BIN/llvm-strip'
pkg-config = 'pkg-config'
nasm = 'nasm'
[built-in options]
c_args = ['-fstack-protector-strong', '-D_FORTIFY_SOURCE=2']
cpp_args = ['-fstack-protector-strong', '-D_FORTIFY_SOURCE=2']
[properties]
needs_exe_wrapper = true
pkg_config_libdir = '$inst/lib/pkgconfig'
[host_machine]
system = 'android'
cpu_family = '$family'
cpu = '$cpu'
endian = 'little'
EOF
  meson_lib() { # name [option ...]
    local name="$1"; shift
    (meson setup "$build/$name" "$WORK/libass-src/$name" --cross-file "$build/cross.ini" --prefix "$inst" --libdir lib \
      --buildtype release --default-library static -Db_staticpic=true --wrap-mode nofallback "$@" \
      && meson install -C "$build/$name") >>"$log" 2>&1 || { tail -n 30 "$log"; die "$abi: building $name failed"; }
  }
  meson_lib freetype -Dbrotli=disabled -Dbzip2=disabled -Dharfbuzz=disabled -Dpng=disabled -Dzlib=system
  meson_lib harfbuzz --auto-features disabled -Dtests=disabled -Dutilities=disabled -Dsubset=disabled -Draster=disabled \
    -Dvector=disabled -Dgpu=disabled
  meson_lib fribidi -Ddocs=false -Dbin=false -Dtests=false
  (mkdir "$build/unibreak" && cd "$build/unibreak" && "$WORK/libass-src/unibreak/configure" --host="${triple/armv7a/arm}" \
    --prefix="$inst" --disable-shared --with-pic CC="$cc" AR="$BIN/llvm-ar" RANLIB="$BIN/llvm-ranlib" CFLAGS=-O2 \
    && make -j"$JOBS" && make install) >>"$log" 2>&1 || { tail -n 30 "$log"; die "$abi: building unibreak failed"; }
  (cmake -S "$WORK/libass-src/expat" -B "$build/expat" -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$abi" -DANDROID_PLATFORM="android-$MIN_SDK" -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX="$inst" \
    -DEXPAT_SHARED_LIBS=OFF -DEXPAT_BUILD_TOOLS=OFF -DEXPAT_BUILD_EXAMPLES=OFF -DEXPAT_BUILD_TESTS=OFF -DEXPAT_BUILD_DOCS=OFF \
    && cmake --build "$build/expat" -j "$JOBS" --target install) >>"$log" 2>&1 || { tail -n 30 "$log"; die "$abi: building expat failed"; }
  # Android has no fontconfig files: what's built in here is all it goes by. The phone's fonts, and no cache on disk.
  meson_lib fontconfig --auto-features disabled -Dxml-backend=expat -Dcache-build=disabled \
    -Ddefault-fonts-dirs=/system/fonts,/product/fonts -Dcache-dir=/nonexistent/fontconfig --sysconfdir /nonexistent
  # Only libass's own functions are visible from outside, so nothing else in the app can end up using its FreeType.
  meson_lib libass --default-library shared -Dfontconfig=enabled -Dlibunibreak=enabled -Dtest=disabled -Dcompare=disabled \
    -Dprofile=disabled -Dfuzz=disabled -Dcheckasm=disabled \
    -Dc_link_args="-Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384 -Wl,--no-undefined"

  local so="$inst/lib/libass.so" dest="$ROOT/app/src/main/jniLibs/$abi"
  "$BIN/llvm-readelf" -lW "$so" | awk '$1 == "LOAD" && $NF !~ /^0x[4-9a-f]000$|^0x[0-9a-f]+0000$/ { bad = 1 } END { exit bad }' \
    || die "$abi: $so isn't aligned for 16 KB pages"
  mkdir -p "$dest"
  # The function names stay, compressed: Android's crash reports then name the functions.
  "$ROOT/scripts/strip-native.sh" "$BIN" "$so" "$dest/libass.so"
  echo "$abi: $(du -h "$dest/libass.so" | cut -f1) → ${dest#"$ROOT"/}"
}

abis=("$@")
[ ${#abis[@]} -gt 0 ] || abis=(arm64-v8a armeabi-v7a x86 x86_64)
for abi in "${abis[@]}"; do build_abi "$abi"; done
