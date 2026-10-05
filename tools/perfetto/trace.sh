#!/usr/bin/env bash
# 悬浮取词 Lite 框选卡顿抓取脚本
# 用法:  ./trace.sh [录制秒数，默认 30]
set -euo pipefail

DUR="${1:-30}"
PKG="io.github.minortex.floatpick"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CFG="$HERE/floatpick_trace.cfg"
STAMP="$(date +%Y%m%d_%H%M%S)"
DEV_CFG="/data/local/tmp/floatpick_trace.cfg"
DEV_OUT="/data/local/tmp/floatpick_${STAMP}.perfetto-trace"
LOCAL_OUT="$HERE/floatpick_${STAMP}.perfetto-trace"

TMP="$(mktemp)"
sed "s/^duration_ms:.*/duration_ms: $((DUR * 1000))/" "$CFG" > "$TMP"
adb push "$TMP" "$DEV_CFG" >/dev/null
rm -f "$TMP"

echo "==> 录制 ${DUR}s，现在到手机上操作："
echo "    1) 按住悬浮球拖动，停住等出现红色十字"
echo "    2) 继续拖动变成黄框，来回快速拖动框选"
echo "    3) 松手"
adb shell perfetto --txt -c "$DEV_CFG" -o "$DEV_OUT"

adb pull "$DEV_OUT" "$LOCAL_OUT" >/dev/null
adb shell rm -f "$DEV_OUT" "$DEV_CFG" >/dev/null 2>&1 || true

echo "==> 已保存：$LOCAL_OUT"
echo "==> 用 https://ui.perfetto.dev 打开；或直接告诉我文件名，我来分析"
