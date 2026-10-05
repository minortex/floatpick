#!/usr/bin/env bash
# Run inside the floatpick-qnn container:
#   podman run --rm -v <sdk>:/qairt:ro -v $PWD:/work floatpick-qnn \
#     bash /work/tools/qnn/build_models.sh
#
# Produces one HTP context binary per Hexagon arch under build/out/<arch>/.
set -euo pipefail

QAIRT_SDK_ROOT=${QAIRT_SDK_ROOT:-/qairt}
WORK=${WORK:-/work/tools/qnn}
BUILD="$WORK/build"
# arch:soc_id pairs. soc_id values come from the QAIRT "Supported Snapdragon devices"
# table; dsp_arch drives the generated binary, soc_id tunes it for that platform.
HTP_TARGETS="${HTP_TARGETS:-v68:30 v69:36 v73:43 v75:57 v79:69 v81:87}"

export PYTHONPATH="${PYTHONPATH:-}"
export LD_LIBRARY_PATH="${LD_LIBRARY_PATH:-}"
source "$QAIRT_SDK_ROOT/bin/envsetup.sh" >/dev/null

mkdir -p "$BUILD/lib" "$BUILD/out"
cd "$BUILD"

echo "== 1/5 pin input shapes"
python "$WORK/prepare_models.py" --skip-download

echo "== 2/5 convert ONNX -> QNN model (fp16)"
conv() { # <name> <input_dim>
  echo "-- $1"
  qnn-onnx-converter --input_network "$1.onnx" --input_dim x "$2" \
    --out_node fetch_name_0 --float_bitwidth 16 --output_path "$1.cpp"
}
conv det_960 1,3,960,960
for w in 160 320 640 960; do conv "rec_$w" "1,3,48,$w"; done

echo "== 3/5 build host model libs"
build_lib() {
  mkdir -p "lib/$1"
  qnn-model-lib-generator -c "$1.cpp" -b "$1.bin" \
    -t x86_64-linux-clang -l "$1" -o "lib/$1"
}
build_lib det_960
for w in 160 320 640 960; do build_lib "rec_$w"; done

MODELS="lib/det_960/x86_64-linux-clang/libdet_960.so"
for w in 160 320 640 960; do
  MODELS="$MODELS,lib/rec_$w/x86_64-linux-clang/librec_$w.so"
done

echo "== 4/5 generate per-arch context binaries"
for target in $HTP_TARGETS; do
  arch="${target%%:*}"
  soc="${target##*:}"
  out="$BUILD/out/$arch"
  mkdir -p "$out"

  cat > "$BUILD/htp_backend_extensions_$arch.json" <<JSON_EOF
{
  "graphs": [
    {
      "vtcm_mb": 8,
      "graph_names": ["det_960", "rec_160", "rec_320", "rec_640", "rec_960"],
      "O": 3.0,
      "fp16_relaxed_precision": 1,
      "weights_packing": true,
      "hvx_threads": 4
    }
  ],
  "devices": [
    {
      "soc_id": $soc,
      "dsp_arch": "$arch",
      "cores": [
        { "core_id": 0, "perf_profile": "burst", "rpc_control_latency": 100 }
      ]
    }
  ],
  "context": { "weight_sharing_enabled": true }
}
JSON_EOF

  cat > "$BUILD/context_config_$arch.json" <<JSON_EOF
{
  "backend_extensions": {
    "shared_library_path": "$QAIRT_SDK_ROOT/lib/x86_64-linux-clang/libQnnHtpNetRunExtensions.so",
    "config_file_path": "$BUILD/htp_backend_extensions_$arch.json"
  }
}
JSON_EOF

  echo "-- $arch (soc_id=$soc)"
  qnn-context-binary-generator \
    --model "$MODELS" \
    --backend "$QAIRT_SDK_ROOT/lib/x86_64-linux-clang/libQnnHtp.so" \
    --binary_file ppocrv6_s \
    --config_file "$BUILD/context_config_$arch.json" \
    --output_dir "$out"
done

echo "== 5/5 verify graph names and tensor ids"
bash "$WORK/verify_context_binaries.sh" "$BUILD/out" $HTP_TARGETS

echo "== done"
for target in $HTP_TARGETS; do
  arch="${target%%:*}"
  ls -la "$BUILD/out/$arch"
done
