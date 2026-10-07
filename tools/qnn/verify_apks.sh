#!/usr/bin/env bash
# Verify each per-arch APK ships exactly one QNN Stub/Skel pair, its own model
# asset, and none of the arch-independent libs we deliberately exclude.
#
# Usage: verify_apks.sh [apk_output_dir] [variant]
# variant defaults to debug; use release to check signed release APKs (falls
# back to release-unsigned when the signed APK is absent).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
APK_DIR="${1:-$ROOT/app/build/outputs/apk}"
VARIANT="${2:-debug}"

python3 - "$APK_DIR" "$VARIANT" <<'PY'
import os
import sys
import zipfile

apk_dir = sys.argv[1]
variant = sys.argv[2]
archs = ["v68", "v69", "v73", "v75", "v79", "v81"]
failed = False

for arch in archs:
    apk = os.path.join(apk_dir, arch, variant, f"app-{arch}-{variant}.apk")
    if variant == "release" and not os.path.exists(apk):
        apk = os.path.join(apk_dir, arch, variant, f"app-{arch}-release-unsigned.apk")
    if not os.path.exists(apk):
        print(f"[FAIL] {arch}: missing {apk}")
        failed = True
        continue

    names = zipfile.ZipFile(apk).namelist()
    libs = [n for n in names if n.startswith("lib/arm64-v8a/")]
    problems = []

    for other in archs:
        num = other[1:]
        pair = [n for n in libs if f"libQnnHtpV{num}Stub.so" in n or f"libQnnHtpV{num}Skel.so" in n]
        if other == arch and len(pair) != 2:
            problems.append(f"expected exactly 2 {other} libs, found {len(pair)}")
        elif other != arch and pair:
            problems.append(f"unexpected {other} libs: {pair}")

    for junk in ("libQnnHtpPrepare.so", "libQnnDsp", "libQnnGpu.so"):
        hits = [n for n in libs if junk in n]
        if hits:
            problems.append(f"unexpected {junk}: {hits}")

    for required in ("assets/ppocrv6_s.bin", "assets/ppocrv6_dict.txt"):
        if not any(n.endswith(required) for n in names):
            problems.append(f"missing {required}")

    if problems:
        print(f"[FAIL] {arch}:")
        for p in problems:
            print(f"        - {p}")
        failed = True
    else:
        print(f"[ OK ] {arch}: exactly one QNN arch pair + model asset")

sys.exit(1 if failed else 0)
PY
