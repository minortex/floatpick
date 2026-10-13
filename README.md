# 悬浮取词

一个轻量 Android 悬浮球：悬浮球取词、复制后弹窗。

避免了厂商悬浮球过于简陋和 FV 悬浮球功能过于繁杂的问题。

## 安装与授权

按手机芯片选择对应 APK：

|APK | Hexagon | 典型芯片 |
|---|---|---|
| `app-v68-debug.apk` | v68 | 骁龙 888 / 888+ / 778G |
| `app-v69-debug.apk` | v69 | 骁龙 8 Gen 1 / 8+ Gen 1 / 7 Gen 1 |
| `app-v73-debug.apk` | v73 | 骁龙 8 Gen 2 / 8s Gen 3 |
| `app-v75-debug.apk` | v75 | 骁龙 8 Gen 3 |
| `app-v79-debug.apk` | v79 | 骁龙 8 Elite |
| `app-v81-debug.apk` | v81 | 骁龙 8 Elite Gen 5 |

装错版本时设置页会提示"此机型需要 vXX 版本"，不会尝试加载引擎。

安装后在 App 内按指南开启即可。不同手机厂商的操作可能不完全一致。
如果无障碍变灰打不开，自行搜索允许受限制的设置相关的打开办法。

依赖无障碍，只要无障碍打开，那么悬浮球就自动触发，无须手动开启开关。

## 用法

几乎就是参考 FV 悬浮球的操作。

- 轻点悬浮球：把这一下点击传给下面的内容（不会挡住球底下元素的点击）。
- 按住悬浮球拖到某段文字上松手：取词。
- 正常复制文字：自动弹出剪贴板菜单（复制/搜索/分享/关闭）。

## 已知限制

大部分 ROM 后台不允许读剪贴板，可配合已有的 `ClipboardDirectWhitelist` LSPosed 模块，把本 App 加入白名单。

目前暂无用透明浮窗读取剪贴板的计划，那样太脏。

<details>
<summary>技术细节和构建相关</summary>

## OCR 后端

OCR 使用 **Qualcomm QNN + PP-OCRv6 small**：

- det：960×960，HTP
- rec：160/320/640/960 四档，HTP
- 运行时：QAIRT 2.47 / `com.qualcomm.qti:qnn-runtime:2.47.0`（Maven AAR）
- 模型：`app/src/<arch>/assets/ppocrv6_s.bin` + `app/src/main/assets/ppocrv6_dict.txt`
- FastRPC：manifest 通过 `uses-native-library` 使用系统 `libcdsprpc.so` / `libadsprpc.so`

## 构建

QNN SDK headers、per-arch context binary 和 ONNX 模型不进 Git。
首次构建或模型更新后，需要先准备这些生成物：

```bash
cd <repo>

# 1) 下载 PP-OCRv6 ONNX + 字典
uv run python tools/qnn/prepare_models.py

# 2) 转换并为每个 Hexagon 架构生成 QNN context binary（需要 QAIRT SDK / podman）
#    本仓库按 QAIRT 2.47.0.260601 验证
podman run --rm \
  -v /path/to/qairt/2.47.0.260601:/qairt:ro \
  -v "$PWD:/work:rw" -w /work floatpick-qnn \
  bash /work/tools/qnn/build_models.sh

# 3) 把 QNN headers、per-arch context binary、字典安装到 App
QAIRT_SDK_ROOT=/path/to/qairt/2.47.0.260601 tools/qnn/install_models.sh

# 4) 构建 APK（6 个 flavor，一次全部产出）
./gradlew --offline assembleDebug
# 产物：app/build/outputs/apk/<arch>/debug/app-<arch>-debug.apk
```

> QNN 运行库（`libQnnHtp.so` / `libQnnSystem.so` / 各架构 Stub+Skel）由 Maven
> AAR 提供，Gradle 会在每个 flavor 里只保留对应架构的那一对 Stub/Skel。

（用 `--offline` 是因为本机 `~/.gradle` 已有 AGP 8.11.1 / Gradle 8.13 缓存；
首次拉取 `qnn-runtime` AAR 时需要联网一次。）


</details>

## 许可

- 本项目自身代码：GPLv3, 见 [`LICENSE`](LICENSE)。
- GPL-3.0 链接例外：见 [`LICENSE-EXCEPTION`](LICENSE-EXCEPTION)。
  作为 GPLv3 §7 的附加许可，它允许本项目与独立模块（如专有 QNN 运行库）链接，
  并以自选条款分发产生的可执行文件。
- 第三方组件各自适用其自己的许可，见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)
  与 [`licenses/`](licenses/)：
  - Qualcomm QNN / QAIRT：Qualcomm AI Stack License（专有）
  - PaddlePaddle PP-OCRv6 模型/字典：Apache-2.0
  - AndroidX / Jetpack Compose：Apache-2.0
