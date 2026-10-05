# 第三方声明 / Third-Party Notices

本应用（悬浮取词 Lite）包含或依赖以下第三方组件。各组件版权归其各自所有者所有。

This application includes or depends on the following third-party components.
All copyrights remain with their respective owners.

---

## 0. 本应用自身代码 / This application's own code

**许可 / License:** GNU General Public License v3.0 (GPL-3.0)
**附加许可 / Additional permission:** GPL-3.0 Linking Exception

本仓库中由本项目作者编写的源码（Kotlin / C++ / 构建脚本等）以 GPL-3.0 开源，
并附加一项 GPLv3 §7 的链接例外（Linking Exception）。

- GPL-3.0 全文：仓库根目录 `LICENSE`，或 `licenses/GPL-3.0.txt`
  （官方：https://www.gnu.org/licenses/gpl-3.0.txt）
- 链接例外全文：仓库根目录 `LICENSE-EXCEPTION`，或 `licenses/GPL-3.0-Linking-Exception.txt`

**链接例外大意：** 作为特殊例外，版权持有者允许将本项目与独立模块（independent
modules）链接/组合以产生可执行文件，无论这些独立模块采用何种许可；并允许以你选择的
条款分发所产生的可执行文件。前提是仍需满足每个独立模块自身的许可条款。
"独立模块"指不是从本项目派生、也不基于本项目的模块。

> 该例外解决了 GPL-3.0 与随包分发的专有 Qualcomm QNN 运行库之间的兼容性问题：
> QNN 作为独立模块，其专有许可不受 GPL copyleft 影响。该例外不改变 QNN 自身的许可义务。
> 下列第三方组件各自适用其自己的许可，不属于本项目的 GPL-3.0 授权范围。

---

## 1. Qualcomm QNN / QAIRT（专有软件）

**组件 / Component:** Qualcomm AI Engine Direct (QNN), part of the Qualcomm AI Runtime (QAIRT)
**版本 / Version:** 运行库来自 Maven `com.qualcomm.qti:qnn-runtime:2.47.0`；
模型转换使用 QAIRT SDK 2.47.0.260601。
**使用方式 / Usage:** QNN 运行库仅以 object code 形式内嵌于本应用。所有 flavor 都包含
`libQnnHtp.so`、`libQnnSystem.so`；每个 flavor 只包含与其 Hexagon 架构匹配的一组
`libQnnHtpV{68,69,73,75,79,81}Stub.so` + `libQnnHtpV{68,69,73,75,79,81}Skel.so`。
PP-OCRv6 ONNX 模型经 QAIRT 工具链按架构分别转换为 QNN context binary
（`app/src/<arch>/assets/ppocrv6_s.bin`）。

**许可 / License:** Qualcomm AI Stack License（专有，非开源 / Proprietary, not open source）

Copyright (c) Qualcomm Technologies, Inc. and/or its subsidiaries. All Rights Reserved.
Confidential and Proprietary - Qualcomm Technologies, Inc.

**许可要点：**
- 授予非独占、不可转让、可撤销、免版税的有限许可，仅授予版权与商业秘密权利。
- 允许将软件以 **object code 形式、作为本应用的一部分** 进行分发和再许可。
- **禁止** 以独立形式分发或再许可该软件（no standalone distribution）。
- **禁止** 反编译、反汇编、逆向工程。
- **不得移除或修改** 软件中的版权、专有或受限权利声明。
- **不授予任何专利许可**（no patent grant）。
- 受出口管制（EAR）约束；禁止用于 Unacceptable Risk Applications，High-Risk 场景另有约束。
- Qualcomm 可随时终止该许可；终止后须销毁所有副本。

**完整许可全文 / Full license text:**
- 官方链接 / Official: https://softwarecenter.qualcomm.com/api/download/software/licenses/ai_model_hub/v1/LICENSE.pdf
- `licenses/qualcomm-qnn-AI-Stack-License.pdf`（SDK 内随附的权威版本 / authoritative copy from SDK）
- `licenses/qualcomm-qnn-AI-Stack-License.txt`（由 PDF 提取的文本版 / extracted text）

**第三方声明 / Third-party notices:**
- `licenses/qualcomm-qnn-NOTICE.txt`

该 NOTICE 文件包含 Qualcomm 要求随软件提供的第三方组件声明（包括但不限于 Caffe SSD、LLVM、
libc++、protobuf、TensorFlow、PyTorch、TVM、safetensors、tiktoken 等）。根据 AI Stack License
第 10.h 条，用户 **必须原样保留** 该 Notice File，并遵守其中所有第三方许可。

---

## 2. PaddlePaddle PP-OCRv6（模型与字典）

**组件 / Components:**
- PP-OCRv6 small det ONNX 模型 — `PaddlePaddle/PP-OCRv6_small_det_onnx`（HuggingFace）
- PP-OCRv6 small rec ONNX 模型 — `PaddlePaddle/PP-OCRv6_small_rec_onnx`（HuggingFace）
- PP-OCRv6 字典 — `wanghanmin/simple_ppocr6`（GitHub）
- 衍生文件：QNN context binary `app/src/<arch>/assets/ppocrv6_s.bin`（每个架构一份）

**许可 / License:** Apache License 2.0

**版权 / Copyright:** PaddlePaddle Authors / PP-OCRv6 模型作者及贡献者

**修改说明 / Modifications:** 本应用对原始模型做了以下修改，并据此生成衍生文件：
1. 固定 ONNX 图输入 shape（det: 1x3x960x960；rec: 1x3x48x{160,320,640,960}）；
2. 经 Qualcomm QAIRT 工具链按 Hexagon 架构分别转换为 QNN context binary（`ppocrv6_s.bin`），供 HTP 推理使用。

**完整许可全文 / Full license text:**
- 官方链接 / Official: https://www.apache.org/licenses/LICENSE-2.0
- `licenses/Apache-2.0.txt`

---

## 3. AndroidX / Jetpack Compose

**许可 / License:** Apache License 2.0
**完整许可全文 / Full license text:** `licenses/Apache-2.0.txt`

---

## 合规说明 / Compliance Notes

1. QNN 为 Qualcomm 专有软件，是本应用合规的主要约束项。本应用仅以 object code 内嵌方式随包分发
   QNN 运行库，不单独提供 QNN 下载，不移除其专有声明，不进行逆向工程。
2. QNN 运行库对应的第三方声明（`qualcomm-qnn-NOTICE.txt`）与许可全文随应用一并提供，不得移除。
3. PP-OCRv6 模型/字典为 Apache-2.0，随应用提供许可全文，保留版权归属，并声明所做的修改。
4. 本应用不得用于 Qualcomm AI Stack License 所列的 Unacceptable Risk Applications。
5. 用户应自行遵守适用的出口管制法律法规。
6. **许可兼容性**：本项目自身代码采用 GPL-3.0，并附加 GPLv3 §7 链接例外
   （见 `LICENSE-EXCEPTION`）。该例外允许本项目与 QNN 等独立模块链接，并以自选条款
   分发产生的可执行文件，从而避免 GPL copyleft 与专有 QNN 的冲突。
   注意：该例外仅由本项目的版权持有者授予，且只适用于本项目自身代码；它不改变
   Qualcomm QNN 自身的许可义务。

---

*本文件为合规性说明，不构成法律意见。如有疑问请咨询专业法律顾问。*
