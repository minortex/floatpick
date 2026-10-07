# 悬浮取词 Lite

一个只保留两个功能的轻量 Android 工具：悬浮球取词、复制后弹窗。所有内容都在本机处理，不上传用户数据。

## 功能

1. **悬浮球取词**
   - 一个可拖动的悬浮球。
   - 轻点或拖到文字上松手后，通过无障碍服务读取触点下的 `AccessibilityNodeInfo` 文本。
   - 按坐标估算字符位置，取出一段 CJK / 英文单词 / 数字，弹卡片显示。
   - 卡片支持：复制 / 搜索 / 分享 / 关闭。

2. **复制后弹窗**
   - 注册 `ClipboardManager.OnPrimaryClipChangedListener`。
   - 复制文本后显示剪贴板操作卡片。
   - 支持自动关闭时间、弹窗尺寸等设置。

## OCR 后端

OCR 使用 **Qualcomm QNN + PP-OCRv6 small**：

- det：960×960，HTP
- rec：160/320/640/960 四档，HTP
- 运行时：QAIRT 2.47 / `com.qualcomm.qti:qnn-runtime:2.47.0`（Maven AAR）
- 模型：`app/src/<arch>/assets/ppocrv6_s.bin` + `app/src/main/assets/ppocrv6_dict.txt`
- FastRPC：manifest 通过 `uses-native-library` 使用系统 `libcdsprpc.so` / `libadsprpc.so`

只支持 arm64-v8a。**每个 APK 只带一种 Hexagon 架构**，所以必须安装与手机芯片匹配的版本：

| APK | Hexagon | 典型芯片 |
|---|---|---|
| `app-v68-debug.apk` | v68 | 骁龙 888 / 888+ / 778G |
| `app-v69-debug.apk` | v69 | 骁龙 8 Gen 1 / 8+ Gen 1 / 7 Gen 1 |
| `app-v73-debug.apk` | v73 | 骁龙 8 Gen 2 / 8s Gen 3 |
| `app-v75-debug.apk` | v75 | 骁龙 8 Gen 3 |
| `app-v79-debug.apk` | v79 | 骁龙 8 Elite |
| `app-v81-debug.apk` | v81 | 骁龙 8 Elite Gen 5 |

装错版本时设置页会提示"此机型需要 vXX 版本"，不会尝试加载引擎。

踩坑与版本匹配细节见：[`docs/qnn-ocr-pitfalls.md`](docs/qnn-ocr-pitfalls.md)。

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

## CI / 发布

仓库包含两套 GitHub Actions：

- **CI**（push 分支 / pull request / 手动触发）：只构建 `v79` 的 unsigned release APK，并上传为 workflow artifact，不创建 Release。
- **Release**（push `v*` tag / 手动指定 tag）：构建 6 个 flavor 的 signed release APK，校验 APK 内容与签名，然后创建 GitHub Release，并附带 6 个 APK。

QNN 产物由 CI 自动准备：缓存未命中时从高通官网下载 QAIRT SDK，用 `tools/qnn/Dockerfile` 构建 per-arch context binary，再安装到 App 源码树；缓存命中时直接复用。首次或缓存失效约 30–60 分钟，命中缓存后约 5–10 分钟。缓存 key 覆盖 QAIRT 版本、`tools/qnn/**`、模型 revision 和 `QNN_CACHE_EPOCH`。

在 GitHub 仓库设置中配置：

- Variables：`QAIRT_SDK_VERSION`（默认 `2.47.0.260601`）、`QNN_CACHE_EPOCH`（默认 `1`，改大即可强制重建 QNN 缓存）。
- Environment `release` 的 Secrets：`KEYSTORE_BASE64`、`KEYSTORE_STORE_PASSWORD`、`KEYSTORE_KEY_ALIAS`、`KEYSTORE_KEY_PASSWORD`。建议给 `release` environment 配置 required reviewers，让签名 secret 只在批准后可见。

生成 keystore base64：

```bash
base64 -w0 ~/.key.jks
# macOS / 不带 -w0 的 base64：
base64 < ~/.key.jks | tr -d '\n'
```

> fork PR 可以跑 CI，但拿不到 secrets、token 只读，因此不会签名，也不会创建 Release。

## 安装与授权

按手机芯片选择对应 APK，例如骁龙 8 Elite（v79）：

```bash
adb install -r app/build/outputs/apk/v79/debug/app-v79-debug.apk
```

在 App 内按顺序操作：

1. 授予"悬浮窗权限"。
2. 打开"无障碍 / 取词服务"，启用"悬浮取词服务"，悬浮球会自动出现。
3. （可选）忽略电池优化。

> 架构：悬浮球 / 准星 / 框选 / 弹窗 / 剪贴板监听都由 `OverlayController` 提供，
> 由 `PickAccessibilityService` 持有。因为无障碍服务被系统绑定、进程会一直活着，
> 所以不需要前台服务，也就没有常驻通知。关掉无障碍服务，悬浮球即消失。

## 用法

- 轻点悬浮球：取触点下的文字。
- 按住悬浮球拖到某段文字上松手：取词。
- 正常复制文字：自动弹出剪贴板菜单（复制 / 搜索 / 分享 / 关闭）。

## 已知限制

- 图片里的文字走 QNN PP-OCRv6 识别；普通文本仍优先走无障碍节点。
- QNN HTP 路径只支持 arm64-v8a Qualcomm 设备，且必须安装与芯片架构匹配的 APK。
- 老机型（v68/v69）依赖设备支持 unsigned PD；不支持时 OCR 会优雅降级。
- 无障碍取词的字符定位是按节点宽度估算的，等宽/中文很准，比例字体可能有偏差。
- 若某些 ROM 后台不允许读剪贴板，可配合已有的 `ClipboardDirectWhitelist` LSPosed 模块，
  把本 App 加入白名单。

## 许可

- 本项目自身代码：**GNU GPL v3.0**，见 [`LICENSE`](LICENSE)。
- **GPL-3.0 链接例外（Linking Exception）**：见 [`LICENSE-EXCEPTION`](LICENSE-EXCEPTION)。
  作为 GPLv3 §7 的附加许可，它允许本项目与独立模块（如专有 QNN 运行库）链接，
  并以自选条款分发产生的可执行文件。
- 第三方组件各自适用其自己的许可，见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)
  与 [`licenses/`](licenses/)：
  - Qualcomm QNN / QAIRT：Qualcomm AI Stack License（专有）
  - PaddlePaddle PP-OCRv6 模型/字典：Apache-2.0
  - AndroidX / Jetpack Compose：Apache-2.0

> 该链接例外解决了 GPL-3.0 与随包分发的专有 QNN 运行库之间的兼容性问题。
> 它不改变 Qualcomm QNN 自身的许可义务。
