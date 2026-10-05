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

OCR 已从 ML Kit 切换为 **Qualcomm QNN + PP-OCRv6 small**：

- det：960×960，HTP
- rec：160/320/640/960 四档，HTP
- 运行时：QAIRT 2.47
- 打包：`libQnnHtp.so` / `libQnnSystem.so` / `libQnnHtpV79Stub.so` / `libQnnHtpV79Skel.so`
- 模型：`app/src/main/assets/ppocrv6_s.bin` + `ppocrv6_dict.txt`
- FastRPC：manifest 通过 `uses-native-library` 使用系统 `libcdsprpc.so` / `libadsprpc.so`

只支持 arm64-v8a，并且目标设备需要具备可用的 Hexagon v79 HTP 与 vendor FastRPC 公共库。

踩坑与版本匹配细节见：[`docs/qnn-ocr-pitfalls.md`](docs/qnn-ocr-pitfalls.md)。

## 构建

QNN runtime、SDK headers、PP-OCRv6 context binary 和 ONNX 模型不进 Git。  
首次构建或模型更新后，需要先准备这些生成物：

```bash
cd <repo>

# 1) 下载 PP-OCRv6 ONNX + 字典
python3 tools/qnn/prepare_models.py

# 2) 转换并生成 QNN context binary（需要 QAIRT SDK / podman）
#    本仓库按 QAIRT 2.47.0.260601 验证
podman run --rm \
  -v /path/to/qairt/2.47.0.260601:/qairt:ro \
  -v "$PWD:/work:rw" -w /work floatpick-qnn \
  bash /work/tools/qnn/build_models.sh

# 3) 把 QNN runtime so、headers、context binary 安装到 App
QAIRT_SDK_ROOT=/path/to/qairt/2.47.0.260601 tools/qnn/install_runtime.sh

# 4) 构建 APK
./gradlew --offline assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

（用 `--offline` 是因为本机 `~/.gradle` 已有 AGP 8.11.1 / Gradle 8.13 缓存，不需要联网。）

## 安装与授权

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

在 App 内按顺序操作：

1. 授予“悬浮窗权限”。
2. 打开“无障碍 / 取词服务”，启用“悬浮取词服务”，悬浮球会自动出现。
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
- QNN HTP 路径只支持 arm64-v8a Qualcomm 设备；非骁龙/非 v79 设备无法使用 OCR。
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
