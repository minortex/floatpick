#!/usr/bin/env bash
# Copy QAIRT runtime libs, headers, and generated OCR assets into the App.
#
# Usage:
#   QAIRT_SDK_ROOT=/path/to/qairt/2.47.0.260601 tools/qnn/install_runtime.sh
#   tools/qnn/install_runtime.sh /path/to/qairt/2.47.0.260601
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
SDK="${QAIRT_SDK_ROOT:-${1:-}}"
if [[ -z "$SDK" ]]; then
  echo "usage: QAIRT_SDK_ROOT=/path/to/qairt tools/qnn/install_runtime.sh" >&2
  exit 1
fi
if [[ ! -d "$SDK/include/QNN" ]]; then
  echo "not a QAIRT SDK root: $SDK" >&2
  exit 1
fi

JNI_DIR="$ROOT/app/src/main/jniLibs/arm64-v8a"
CPP_INC="$ROOT/app/src/main/cpp/qnn_include"
ASSETS="$ROOT/app/src/main/assets"
BUILD_OUT="$ROOT/tools/qnn/build/out/ppocrv6_s.bin"
DICT="$ROOT/tools/qnn/models/ppocrv6_dict.txt"

mkdir -p "$JNI_DIR" "$CPP_INC" "$ASSETS"
rm -rf "$CPP_INC"
mkdir -p "$CPP_INC"
cp -a "$SDK/include/QNN/." "$CPP_INC/"

cp "$SDK/lib/aarch64-android/libQnnHtp.so" "$JNI_DIR/"
cp "$SDK/lib/aarch64-android/libQnnSystem.so" "$JNI_DIR/"
cp "$SDK/lib/aarch64-android/libQnnHtpV79Stub.so" "$JNI_DIR/"
cp "$SDK/lib/hexagon-v79/unsigned/libQnnHtpV79Skel.so" "$JNI_DIR/"

if [[ ! -f "$BUILD_OUT" ]]; then
  echo "missing generated context binary: $BUILD_OUT" >&2
  echo "run tools/qnn/build_models.sh first" >&2
  exit 1
fi
cp "$BUILD_OUT" "$ASSETS/ppocrv6_s.bin"
cp "$DICT" "$ASSETS/ppocrv6_dict.txt"

echo "installed QAIRT runtime from: $SDK"
ls -lh "$JNI_DIR" "$ASSETS/ppocrv6_s.bin" "$ASSETS/ppocrv6_dict.txt"
