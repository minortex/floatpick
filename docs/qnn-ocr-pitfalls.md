# QNN PP-OCRv6 替换 ML Kit 踩坑日志

目标：在悬浮取词 Lite 中去掉 ML Kit，改用 Qualcomm QNN + PP-OCRv6 small det/rec，在 SM8750（Hexagon v79）上通过 HTP 跑 OCR。

最终状态：

- QAIRT 2.47 runtime + 2.47 context binary
- 运行库来自 Maven AAR `com.qualcomm.qti:qnn-runtime:2.47.0`
- 每个 APK 只带本架构的 1 组 Stub/Skel，共 6 个 flavor（v68..v81）
- 不打包任何 vendor FastRPC 依赖
- 不改系统文件、不需要 root
- 实测总 OCR 约 200–240ms

---

## 1. QNN 不在 `public.libraries.txt`，不能直接 `System.loadLibrary`

现象：

```text
dlopen failed: library "libQnnHtp.so" not found
```

原因：

- `/vendor/lib64/libQnnHtp.so` 是 vendor 私有库
- 普通 App 的 linker namespace 默认访问不到

结论：

- QNN runtime 必须自带
- 不要试图让普通 App 直接加载 `/vendor/lib64/libQnnHtp.so`

---

## 2. 漏了 `uses-native-library`，FastRPC 用不了

现象：

```text
Failed in loading stub: dlopen failed: library "libcdsprpc.so" not found
```

原因：

- `libcdsprpc.so` / `libadsprpc.so` 虽然在 `/vendor/etc/public.libraries.txt`
- 但 App 仍需要显式声明 `uses-native-library`

修复：

```xml
<application>
    <uses-native-library android:name="libcdsprpc.so" android:required="false" />
    <uses-native-library android:name="libadsprpc.so" android:required="false" />
</application>
```

注意：`uses-native-library` 必须放在 `<application>` 里，不能放在 `<manifest>` 下。

---

## 3. 不要硬塞 vendor FastRPC 依赖链

在加 `uses-native-library` 之前，曾尝试把 vendor 依赖一起打进 APK：

```text
libcdsprpc.so -> libhidlbase.so -> libc++.so -> libbase.so -> libbinder.so -> ...
```

现象：

- 每补一个 so，就暴露下一个缺失
- 最后还会碰到 `libdl_android.so` 这种 linker bootstrap 库

结论：

- 这是错误路线
- 正确做法是用 `uses-native-library` 让系统提供 FastRPC
- APK 只带 QNN runtime，不带 vendor 私有栈

---

## 4. 文件名带 `@` 的 vendor so 会被 Android 安装时漏提取

曾尝试打包：

```text
vendor.qti.hardware.dsp@1.0.so
```

现象：

- APK 里有这个文件
- 安装后 `/data/app/.../lib/arm64/` 里却没有

结论：

- 不要走 vendor 私有库打包路线
- 如果确实要打包，必须 rename + `patchelf --replace-needed`
- 但这属于绕路，最终方案不需要

---

## 5. 必须设置 `ADSP_LIBRARY_PATH`

现象：

```text
Skel lib id mismatch: expected v2.47.0..., detected v2.24.15...
```

原因：

- 没有设置 `ADSP_LIBRARY_PATH`
- DSP 去加载了系统 `/vendor/lib/rfsa/adsp/libQnnHtpV79Skel.so`
- 系统 skel 是 2.24.15，和我们自带的 2.47 runtime 不匹配

修复：

在 JNI 初始化前设置：

```cpp
setenv("ADSP_LIBRARY_PATH", nativeLibraryDir, 1);
```

Kotlin 侧传入：

```kotlin
appContext.applicationInfo.nativeLibraryDir
```

结论：

- runtime、stub、skel 必须是一套
- 设置 `ADSP_LIBRARY_PATH` 后，DSP 才会加载 APK 里自带的 skel

---

## 6. Tensor 必须用 V2，并且 ID 要匹配

现象：

```text
Expected Tensor ID: 1 not found in user-provided tensors
graphExecute failed: 6004
```

原因：

- context binary 里的 tensor 是 `Version: 2`
- JNI 里用了 `QNN_TENSOR_VERSION_1`
- 而且 tensor ID 默认是 0，不是 context 里的 ID

修复：

- 使用 `Qnn_TensorV2_t`
- 设置正确的 `id`
- 对当前 context binary 的固定 ID：

| graph | input id | output id |
|---|---:|---:|
| det_960 | 1 | 646 |
| rec_160 | 647 | 1184 |
| rec_320 | 1185 | 1722 |
| rec_640 | 1723 | 2260 |
| rec_960 | 2261 | 2798 |

结论：

- QNN `graphExecute` 不是只按名字匹配
- tensor 的 version 和 id 都必须对上

---

## 7. `libQnnHtpPrepare.so` 不需要打包

测试 APK 带了 85MB 的 `libQnnHtpPrepare.so`，一开始以为 HTP 需要它。

验证结果：

- 加上它：HTP 能跑
- 去掉它：HTP 仍然能跑

结论：

- 预编译 context binary 运行时不需要 `libQnnHtpPrepare.so`
- 去掉后 APK 从 80MB+ 降到约 43MB

---

## 8. 确保 QNN so 不被 strip

QNN skel 比较特殊，建议保留调试符号，避免 strip 破坏：

```kotlin
packaging {
    jniLibs {
        useLegacyPackaging = true
        keepDebugSymbols.add("**/*.so")
    }
}
```

另外要确保 native libs 被真实解压出来，skel 需要真实路径。

---

## 9. CPU backend 的额外坑

如果走 QNN CPU backend：

- CPU backend 不支持 fp16 Conv
- 必须用 fp32 模型
- `det_960` 太慢，约 0.5–1.2s
- `det_320` 很快，约 0.14s
- `rec_320` 约 0.18s

所以 CPU backend 只适合：

- 点选跳过 det，直接 rec
- 框选使用 det_320

最终没有采用 CPU backend，而是继续走 HTP。

---

## 10. 版本匹配结论

设备：

- SM8750 / Hexagon v79
- 系统 vendor QNN：2.24.15

公开包：

- QAIRT 2.24.0：没有 V79，不能用
- Maven QNN runtime 从 2.26.0 开始公开
- 2.28.0 有 V79，但如果不设置 `ADSP_LIBRARY_PATH`，会错误加载系统 2.24.15 skel

最终可用组合：

- QAIRT 2.47 runtime（Maven AAR）
- QAIRT 2.47 context binary（逐架构生成）
- 同一套 QAIRT 2.47 的 stub + skel
- `uses-native-library` 使用系统 FastRPC
- JNI 设置 `ADSP_LIBRARY_PATH`

多架构下这套结论对每个 flavor 单独成立：runtime / stub / skel / context
binary 必须是同一套版本，且 context binary 的 Hexagon 架构要与设备匹配。

---

## 11. 多架构：一个 APK 只带一个 Hexagon 架构

最初只支持 v79（SM8750）。要覆盖更多机型，难点不是"打包多个 QNN so"，
而是 **context binary 是按 Hexagon 架构离线编译的**：v68 的 context binary
放到 v73 设备上属于未定义行为。

官方在 QAIRT 2.47 提供了 multi-SoC DLC（一份 DLC 内嵌多份 context binary，
运行时后端自动选，见第 15 节），但它要求 DLC 输入工作流，而且通用 APK 要把
v68..v81 六个 skel 全带上（未压缩约 90MB）。本项目选择更简单的路线：

- 用 Gradle product flavor 拆出 `v68/v69/v73/v75/v79/v81` 六个 APK；
- 每个 flavor 只保留自己那一组 `libQnnHtpVxxStub.so` + `libQnnHtpVxxSkel.so`；
- 每个 flavor 只带自己那份 `assets/ppocrv6_s.bin`；
- `BuildConfig.HTP_ARCH` 标记当前包架构，`OcrHardware` 用它和本机机型做匹配。

这样单包体积可控（约 37–40MB），运行时也不需要"在多个版本之间选择"。
代价是用户必须装对版本；装错时设置页会提示需要哪个架构。

Gradle 侧用 AGP 的 variant API 按 flavor 过滤 jniLibs：

```kotlin
androidComponents {
    onVariants { variant ->
        val arch = variant.flavorName ?: return@onVariants
        val excludes = mutableListOf(
            "**/libQnnHtpPrepare.so", "**/libQnnDsp*.so", "**/libQnnGpu.so",
        )
        for (other in htpArchs) {
            if (other == arch) continue
            excludes += "**/libQnnHtpV${other.removePrefix("v")}Stub.so"
            excludes += "**/libQnnHtpV${other.removePrefix("v")}Skel.so"
        }
        variant.packaging.jniLibs.excludes.addAll(excludes)
    }
}
```

flavor 的 assets 放在 `app/src/<flavor>/assets/`，AGP 会自动合并进对应 variant。

## 12. 运行库改用 Maven AAR

官方公开包 `com.qualcomm.qti:qnn-runtime:2.47.0` 内含
`libQnnHtp.so`、`libQnnSystem.so` 和 V68..V81 全部 Stub/Skel。
直接依赖它，再按 flavor 排除掉不需要的架构即可。

注意 AAR 里还带了推理时用不到的 `libQnnHtpPrepare.so`（约 86MB）、
`libQnnDsp*.so`、`libQnnGpu.so`，必须排除，否则 APK 会爆炸。

改用 AAR 后 CMake 不能再链接 `libQnnHtp.so`，JNI 改为 dlopen：

```cpp
h->htpLib = dlopen("libQnnHtp.so", RTLD_NOW | RTLD_LOCAL);
auto getProviders = dlsym(h->htpLib, "QnnInterface_getProviders");
```

这也是 Qualcomm 文档推荐的做法（backend 不要作为 load-time 依赖链接）。

## 13. soc_id / dsp_arch 对照表

生成 context binary 时 `devices[0]` 的 `dsp_arch` 决定二进制架构，
`soc_id` 用于针对该平台做调优。官方 supported-devices 表：

| 芯片 | soc_id | dsp_arch |
|---|---:|---|
| SM8350 (888) | 30 | v68 |
| SM7325 (778G) | 35 | v68 |
| SM8450 (8 Gen 1) | 36 | v69 |
| SM8475 (8+ Gen 1) | 42 | v69 |
| SM7450 (7 Gen 1) | 41 | v69 |
| SM8550 (8 Gen 2) | 43 | v73 |
| SM8635 (8s Gen 3) | 43 | v73 |
| SM8650 (8 Gen 3) | 57 | v75 |
| SM8750 (8 Elite) | 69 | v79 |
| SM8850 (8 Elite Gen 5) | 87 | v81 |

`tools/qnn/build_models.sh` 里的 `HTP_TARGETS` 就是 `arch:soc_id` 列表。

## 14. tensor id 必须逐架构校验

JNI 里 `graphExecute` 的 tensor id 是硬编码的（det `1/646`，
rec `647/1184`…），因为 QNN 的 tensor id 是后端按图顺序分配的，不是按名字哈希。
不同架构重新生成时理论上 id 一致，但不能假设。

`tools/qnn/verify_context_binaries.sh` 会对每份产物跑
`qnn-context-binary-utility --context_binary … --json_file …`，
断言 5 个 graph 名和 10 个 tensor id 与基线一致，不一致直接构建失败。

## 15. 备选：通用 APK + multi-SoC DLC

如果以后不想让用户选包，QAIRT 2.47 的 multi-SoC DLC 可以把 6 份 context
binary 装进一个 `.dlc`，运行时 HTP 后端按 SoC 自动选。关键是
`reference_weight_sharing_enabled`：第一份 context 的权重只存一次，
后面的引用它，避免体积 ×6。

```bash
qnn-context-binary-generator \
  --model "$QNN_SDK_ROOT/lib/x86_64-linux-clang/libQnnModelDlc.so" \
  --backend "$QNN_SDK_ROOT/lib/x86_64-linux-clang/libQnnHtp.so" \
  --dlc_path model.dlc \
  --output_dlc model_multi_soc.dlc \
  --config_file multi_soc_config.json \   # backend_extensions.per_soc_config_file_path
  --output_dir out/
```

运行时 `QnnContext_createFromBinary` 直接吃 DLC buffer，不用改 App 逻辑。
限制：DLBC 与引用权重共享不兼容；多核 binary 不支持跨 SoC；一个 SoC 在
DLC 里只能有一份 context binary。本项目当前没走这条路。

## 最终日志形态

```text
ADSP_LIBRARY_PATH=/data/app/.../lib/arm64
QNN ready dict=18708
detect start 679x62
detect done 80 ms
rec start bucket=640 654x62
rec done bucket=640 39 ms
ocr done boxes=1 lines=1 total=242ms
ocr lines=1 best=...
```

---

## 一句话总结

HTP 能不能跑，不取决于有没有把 QNN so 塞进 APK，而取决于四件事：

1. FastRPC 是否通过 `uses-native-library` 暴露给普通 App
2. `ADSP_LIBRARY_PATH` 是否指向自带 skel
3. runtime、stub、skel、context binary 是否是同一套版本
4. context binary 的 Hexagon 架构是否和设备匹配（本项目用 per-arch flavor 保证）
