#!/usr/bin/env bash
# 编译 padgyrod（arm64-v8a）。产出一个 PIE 可执行文件，但以 libpadgyrod.so 的名字
# 打包进 APK（AGP 只打包 .so），运行时先复制到 /data/local/tmp 再 exec。
set -euo pipefail
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
NDK="${ANDROID_NDK_HOME:-$(ls -d "$SDK"/ndk/* 2>/dev/null | sort -V | tail -1)}"
[ -n "${NDK:-}" ] || { echo "未找到 NDK，请设置 ANDROID_NDK_HOME"; exit 1; }
CC="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android26-clang"
[ -x "$CC" ] || CC="$NDK/toolchains/llvm/prebuilt/darwin-x86_64/bin/aarch64-linux-android26-clang"
STRIP="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
[ -x "$STRIP" ] || STRIP="$NDK/toolchains/llvm/prebuilt/darwin-x86_64/bin/llvm-strip"
OUT="$(cd "$(dirname "$0")" && pwd)/../app/src/main/jniLibs/arm64-v8a/libpadgyrod.so"
mkdir -p "$(dirname "$OUT")"
"$CC" -O2 -Wall -Wextra -fPIE -pie -Wl,-z,max-page-size=16384 \
      -o "$OUT" "$(dirname "$0")"/main.c "$(dirname "$0")"/uhid.c \
      "$(dirname "$0")"/evdev.c "$(dirname "$0")"/profiles.c -lm
"$STRIP" --strip-unneeded "$OUT" 2>/dev/null || true
echo "built: $OUT"
file "$OUT"
