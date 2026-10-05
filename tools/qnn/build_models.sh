#!/usr/bin/env bash
# Run inside the floatpick-qnn container:
#   podman run --rm -v <sdk>:/qairt:ro -v $PWD:/work floatpick-qnn \
#     bash /work/tools/qnn/build_models.sh
set -euo pipefail

QAIRT_SDK_ROOT=${QAIRT_SDK_ROOT:-/qairt}
WORK=${WORK:-/work/tools/qnn}
BUILD="$WORK/build"
export PYTHONPATH="${PYTHONPATH:-}"
export LD_LIBRARY_PATH="${LD_LIBRARY_PATH:-}"
source "$QAIRT_SDK_ROOT/bin/envsetup.sh" >/dev/null

mkdir -p "$BUILD/lib" "$BUILD/out"
cd "$BUILD"

echo "== 1/4 pin input shapes"
python "$WORK/prepare_models.py" --skip-download

echo "== 2/4 convert ONNX -> QNN model (fp16)"
conv() { # <name> <input_dim>
  echo "-- $1"
  qnn-onnx-converter --input_network "$1.onnx" --input_dim x "$2" \
    --out_node fetch_name_0 --float_bitwidth 16 --output_path "$1.cpp"
}
conv det_960 1,3,960,960
for w in 160 320 640 960; do conv "rec_$w" "1,3,48,$w"; done

echo "== 3/4 build host model libs"
build_lib() {
  mkdir -p "lib/$1"
  qnn-model-lib-generator -c "$1.cpp" -b "$1.bin" \
    -t x86_64-linux-clang -l "$1" -o "lib/$1"
}
build_lib det_960
for w in 160 320 640 960; do build_lib "rec_$w"; done

echo "== 4/4 generate weight-shared context binary"
cp "$WORK/htp_backend_extensions.json" "$BUILD/htp_backend_extensions.json"
cat > context_config.json <<EOF
{
  "backend_extensions": {
    "shared_library_path": "$QAIRT_SDK_ROOT/lib/x86_64-linux-clang/libQnnHtpNetRunExtensions.so",
    "config_file_path": "$BUILD/htp_backend_extensions.json"
  }
}
EOF
MODELS="lib/det_960/x86_64-linux-clang/libdet_960.so"
for w in 160 320 640 960; do
  MODELS="$MODELS,lib/rec_$w/x86_64-linux-clang/librec_$w.so"
done
qnn-context-binary-generator \
  --model "$MODELS" \
  --backend "$QAIRT_SDK_ROOT/lib/x86_64-linux-clang/libQnnHtp.so" \
  --binary_file ppocrv6_s \
  --config_file context_config.json \
  --output_dir "$BUILD/out"

echo "== done"
ls -la "$BUILD/out"
