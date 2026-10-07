# Toolchain for converting PP-OCRv6 ONNX -> per-arch QNN HTP context binaries (v68..v81).
# Base image mirrors Qualcomm's own qidk qairt_docker (ubuntu 22.04 + python 3.10).
FROM ubuntu:22.04

ENV DEBIAN_FRONTEND=noninteractive
RUN apt-get update && apt-get install -y --no-install-recommends \
        python3.10 python3.10-venv libpython3.10 \
        clang libc++-dev libc++abi-dev \
        ca-certificates unzip make file \
    && rm -rf /var/lib/apt/lists/*

# uv from the official image (used instead of pip).
COPY --from=ghcr.io/astral-sh/uv:latest /uv /uvx /bin/

ENV VIRTUAL_ENV=/opt/venv
RUN uv venv "$VIRTUAL_ENV" --python python3.10
ENV PATH=/opt/venv/bin:$PATH
RUN uv pip install --no-cache \
        numpy==1.26.4 pyyaml==6.0.3 packaging==24.0 six==1.16.0 \
        typing-extensions==4.14.0 jsonschema==4.19.0 decorator==4.4.2 \
        mako==1.2.0 scipy==1.15.3 pillow==10.2.0 attrs==23.2.0 \
        aenum==3.1.15 absl-py==2.1.0 rich==13.9.4 tabulate==0.9.0 \
        safetensors==0.4.3 pathlib2==2.3.6 \
        pandas==2.3.3 onnxruntime==1.18.0 onnx-simplifier==0.4.36 \
 && uv pip install --no-cache --no-deps protobuf==3.20.3 onnx==1.16.1

WORKDIR /work
