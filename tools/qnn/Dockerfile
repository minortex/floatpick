# Toolchain for converting PP-OCRv6 ONNX -> per-arch QNN HTP context binaries (v68..v81).
# Base image mirrors Qualcomm's own qidk qairt_docker (ubuntu 22.04 + python 3.10).
FROM ubuntu:22.04

ENV DEBIAN_FRONTEND=noninteractive
RUN apt-get update && apt-get install -y --no-install-recommends \
        python3.10 python3.10-venv python3-pip \
        clang libc++-dev libc++abi-dev \
        ca-certificates unzip make file \
    && rm -rf /var/lib/apt/lists/*

RUN python3.10 -m venv /opt/venv
ENV PATH=/opt/venv/bin:$PATH
RUN pip install --no-cache-dir --upgrade pip \
 && pip install --no-cache-dir \
        numpy==1.26.4 pyyaml==6.0.3 packaging==24.0 six==1.16.0 \
        typing-extensions==4.14.0 jsonschema==4.19.0 decorator==4.4.2 \
        mako==1.2.0 scipy==1.15.3 pillow==10.2.0 attrs==23.2.0 \
        aenum==3.1.15 absl-py==2.1.0 rich==13.9.4 tabulate==0.9.0 \
        safetensors==0.4.3 pathlib2==2.3.6 \
 && pip install --no-cache-dir --no-deps protobuf==3.19.6 onnx==1.16.1

WORKDIR /work
