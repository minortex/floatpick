#!/usr/bin/env bash
# Install QNN headers, the per-arch OCR context binaries and the dict into the App.
#
# QNN runtime .so files now come from the Maven AAR
# (com.qualcomm.qti:qnn-runtime:2.47.0), so this script only handles headers and
# model assets.
#
# Usage:
#   QAIRT_SDK_ROOT=/path/to/qairt/2.47.0.260601 tools/qnn/install_models.sh
#   tools/qnn/install_models.sh /path/to/qairt/2.47.0.260601
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
SDK="${QAIRT_SDK_ROOT:-${1:-}}"
if [[ -z "$SDK" ]]; then
  echo "usage: QAIRT_SDK_ROOT=/path/to/qairt tools/qnn/install_models.sh" >&2
  exit 1
fi
if [[ ! -d "$SDK/include/QNN" ]]; then
  echo "not a QAIRT SDK root: $SDK" >&2
  exit 1
fi

CPP_INC="$ROOT/app/src/main/cpp/qnn_include"
ASSETS="$ROOT/app/src/main/assets"
BUILD_OUT="$ROOT/tools/qnn/build/out"
DICT="$ROOT/tools/qnn/models/ppocrv6_dict.txt"
ARCHS=(v68 v69 v73 v75 v79 v81)

mkdir -p "$CPP_INC" "$ASSETS"
rm -rf "$CPP_INC"
mkdir -p "$CPP_INC"
cp -a "$SDK/include/QNN/." "$CPP_INC/"

# The old single-arch asset must not leak into every flavor.
rm -f "$ASSETS/ppocrv6_s.bin"
cp "$DICT" "$ASSETS/ppocrv6_dict.txt"

for arch in "${ARCHS[@]}"; do
  src="$BUILD_OUT/$arch/ppocrv6_s.bin"
  if [[ ! -f "$src" ]]; then
    echo "missing generated context binary: $src" >&2
    echo "run tools/qnn/build_models.sh first" >&2
    exit 1
  fi
  dst="$ROOT/app/src/$arch/assets"
  mkdir -p "$dst"
  cp "$src" "$dst/ppocrv6_s.bin"
done

echo "installed QNN headers from: $SDK"
echo "installed per-arch OCR models:"
for arch in "${ARCHS[@]}"; do
  ls -lh "$ROOT/app/src/$arch/assets/ppocrv6_s.bin"
done
ls -lh "$ASSETS/ppocrv6_dict.txt"
