#!/usr/bin/env bash
# 在电脑上离线验证描述符长度 / HID 报文 / Switch 子命令 / 体感输出数学，不需要手机
set -euo pipefail
cd "$(dirname "$0")"
CC="${CC:-gcc}"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

$CC -O1 -Wall -I . -o "$TMP/test_profiles" test_profiles.c profiles.c -lm
"$TMP/test_profiles"

$CC -O1 -Wall -I . -o "$TMP/test_curve" test_curve.c profiles.c evdev.c uhid.c -lm
"$TMP/test_curve"
