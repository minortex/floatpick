#!/usr/bin/env bash
# Verify that each generated context binary exposes the same graphs and tensor ids
# the JNI layer hardcodes. Run inside the QAIRT container (envsetup.sh sourced) so
# that qnn-context-binary-utility is on PATH.
#
# Usage: verify_context_binaries.sh <out_dir> [arch:soc_id ...]
set -euo pipefail

OUT_DIR="${1:?usage: verify_context_binaries.sh <out_dir> [arch:soc_id ...]}"
shift || true

python3 - "$OUT_DIR" "$@" <<'PY'
import json
import os
import subprocess
import sys

out_dir = sys.argv[1]
targets = sys.argv[2:]

# graph -> ((input_id, input_name), (output_id, output_name))
EXPECTED = {
    "det_960": ((1, "x"), (646, "fetch_name_0")),
    "rec_160": ((647, "x"), (1184, "fetch_name_0")),
    "rec_320": ((1185, "x"), (1722, "fetch_name_0")),
    "rec_640": ((1723, "x"), (2260, "fetch_name_0")),
    "rec_960": ((2261, "x"), (2798, "fetch_name_0")),
}

util = os.environ.get("QNN_CONTEXT_BINARY_UTILITY", "qnn-context-binary-utility")
failed = False

for target in targets:
    arch = target.split(":", 1)[0]
    bin_path = os.path.join(out_dir, arch, "ppocrv6_s.bin")
    json_path = os.path.join(out_dir, arch, "info.json")

    if not os.path.exists(bin_path):
        print(f"[FAIL] {arch}: missing {bin_path}")
        failed = True
        continue

    proc = subprocess.run(
        [util, "--context_binary", bin_path, "--json_file", json_path],
        capture_output=True,
        text=True,
    )
    if proc.returncode != 0 or not os.path.exists(json_path):
        print(f"[FAIL] {arch}: {util} failed: {proc.stderr.strip() or proc.stdout.strip()}")
        failed = True
        continue

    graphs = {
        g["info"]["graphName"]: g["info"]
        for g in json.load(open(json_path))["info"]["graphs"]
    }

    arch_ok = True
    for name, (exp_in, exp_out) in EXPECTED.items():
        graph = graphs.get(name)
        if graph is None:
            print(f"[FAIL] {arch}: graph {name} missing")
            arch_ok = False
            continue
        got_in = [(t["info"]["id"], t["info"]["name"]) for t in graph["graphInputs"]]
        got_out = [(t["info"]["id"], t["info"]["name"]) for t in graph["graphOutputs"]]
        if got_in != [exp_in] or got_out != [exp_out]:
            print(
                f"[FAIL] {arch}: {name} tensors in={got_in} out={got_out}, "
                f"expected in={[exp_in]} out={[exp_out]}"
            )
            arch_ok = False

    if arch_ok:
        print(f"[ OK ] {arch}: graphs + tensor ids match baseline")
    else:
        failed = True

sys.exit(1 if failed else 0)
PY
