#!/usr/bin/env python3
"""Download PP-OCRv6 ONNX models and pin their input shapes for QNN.

QNN needs static shapes. We only rewrite the graph *input* dims and let the
QAIRT converter fold the Shape/Slice/Reshape chains itself -- onnxsim's
overwrite_input_shapes mis-folds the batch dim on the rec model, so do NOT use it.
"""
import argparse
import os
import urllib.request

import onnx

HF = "https://huggingface.co/PaddlePaddle"
REVISIONS = {
    "det": "28fe5895c24fd108c19eb3e8479f4ab385fbfc62",
    "rec": "b8f84f0b80c529de40b4fbb3544b84fa7233a513",
    "dict": "9972c9f1de9c08e233a6f2092ae4df2881264964",
}
MODELS = {
    "det": f"{HF}/PP-OCRv6_small_det_onnx/resolve/{REVISIONS['det']}/inference.onnx",
    "rec": f"{HF}/PP-OCRv6_small_rec_onnx/resolve/{REVISIONS['rec']}/inference.onnx",
    "rec_yml": f"{HF}/PP-OCRv6_small_rec_onnx/raw/{REVISIONS['rec']}/inference.yml",
    "dict": f"https://raw.githubusercontent.com/wanghanmin/simple_ppocr6/{REVISIONS['dict']}/models/ppocr6_dict.txt",
}
REC_WIDTHS = (160, 320, 640, 960)
DET_SIZE = 960


def fetch(url, path):
    if os.path.exists(path) and os.path.getsize(path) > 0:
        return
    os.makedirs(os.path.dirname(path), exist_ok=True)
    print("download", url)
    urllib.request.urlretrieve(url, path)


def pin_input(src, dst, dims):
    m = onnx.load(src)
    for inp in m.graph.input:
        if inp.name == "x":
            tt = inp.type.tensor_type
            del tt.shape.dim[:]
            for d in dims:
                tt.shape.dim.add().dim_value = d
    m = onnx.shape_inference.infer_shapes(m, strict_mode=False)
    onnx.checker.check_model(m)
    onnx.save(m, dst)
    outs = [[d.dim_value if d.HasField("dim_value") else d.dim_param
             for d in o.type.tensor_type.shape.dim] for o in m.graph.output]
    print(f"{os.path.basename(dst)} -> {outs}")


def main():
    here = os.path.dirname(os.path.abspath(__file__))
    ap = argparse.ArgumentParser()
    ap.add_argument("--models-dir", default=os.path.join(here, "models"))
    ap.add_argument("--build-dir", default=os.path.join(here, "build"))
    ap.add_argument("--skip-download", action="store_true")
    args = ap.parse_args()

    det_src = os.path.join(args.models_dir, "ppocrv6_s_det.onnx")
    rec_src = os.path.join(args.models_dir, "ppocrv6_s_rec.onnx")
    if not args.skip_download:
        fetch(MODELS["det"], det_src)
        fetch(MODELS["rec"], rec_src)
        fetch(MODELS["rec_yml"], os.path.join(args.models_dir, "ppocrv6_s_rec.yml"))
        fetch(MODELS["dict"], os.path.join(args.models_dir, "ppocrv6_dict.txt"))

    os.makedirs(args.build_dir, exist_ok=True)
    pin_input(det_src, os.path.join(args.build_dir, "det_960.onnx"),
              [1, 3, DET_SIZE, DET_SIZE])
    for w in REC_WIDTHS:
        pin_input(rec_src, os.path.join(args.build_dir, f"rec_{w}.onnx"),
                  [1, 3, 48, w])


if __name__ == "__main__":
    main()
