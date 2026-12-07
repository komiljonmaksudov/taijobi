#!/bin/bash
# Build libtaijobi.so (+ the JNI shim, once the app exists) for arm64 Android.
# Same pattern as wimg: Zig cross-compiles against the NDK sysroot, no CMake.
# F-Droid runs this script too, so nothing it produces is committed.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
LIB="$ROOT/libtaijobi"
OUT="$LIB/build-android/arm64-v8a"
JNI_C="$ROOT/taijobi-android/app/src/main/cpp/taijobi_jni.c"
JNILIBS="$ROOT/taijobi-android/app/src/main/jniLibs/arm64-v8a"
API=29

if [ -n "${ANDROID_NDK_HOME:-}" ]; then
  NDK="$ANDROID_NDK_HOME"
elif [ -n "${ANDROID_HOME:-}" ] && [ -d "$ANDROID_HOME/ndk" ]; then
  NDK="$(ls -d "$ANDROID_HOME/ndk/"* | sort -V | tail -1)"
elif [ -d "$HOME/Library/Android/sdk/ndk" ]; then
  NDK="$(ls -d "$HOME/Library/Android/sdk/ndk/"* | sort -V | tail -1)"
else
  echo "Android NDK not found. Set ANDROID_NDK_HOME." >&2
  exit 1
fi
PREBUILT="$(ls -d "$NDK/toolchains/llvm/prebuilt/"* | head -1)"
SYSROOT="$PREBUILT/sysroot"
echo "NDK: $NDK"

rm -rf "$OUT"
mkdir -p "$OUT"
LIBC_TXT="$LIB/build-android/android-libc.txt"
cat > "$LIBC_TXT" <<LIBC
include_dir=$SYSROOT/usr/include
sys_include_dir=$SYSROOT/usr/include/aarch64-linux-android
crt_dir=$SYSROOT/usr/lib/aarch64-linux-android/$API
msvc_lib_dir=
kernel32_lib_dir=
cc_dir=$SYSROOT/usr/lib/aarch64-linux-android/$API
darwin_sdk_dir=
LIBC

cd "$LIB"
zig build -Dtarget=aarch64-linux-android --release=small -Dlibc="$LIBC_TXT" --prefix "$LIB/build-android/zig-out"
cp "$LIB/build-android/zig-out/lib/libtaijobi.so" "$OUT/"

if [ -f "$JNI_C" ]; then
  ZIG_LIBC="$LIBC_TXT" zig cc -target aarch64-linux-android -shared -fPIC -Os -s \
    -Wl,-soname,libtaijobi-jni.so -I"$LIB/include" \
    "$JNI_C" -L"$OUT" -ltaijobi -o "$OUT/libtaijobi-jni.so"
  mkdir -p "$JNILIBS"
  cp "$OUT/"*.so "$JNILIBS/"
fi

ls -lh "$OUT/"*.so
