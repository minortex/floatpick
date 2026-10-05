# QNN PP-OCRv6 替换 ML Kit 踩坑日志

目标：在悬浮取词 Lite 中去掉 ML Kit，改用 Qualcomm QNN + PP-OCRv6 small det/rec，在 SM8750（Hexagon v79）上通过 HTP 跑 OCR。

最终状态：

- QAIRT 2.47 runtime + 2.47 context binary
- 只打包 4 个 QNN so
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

- QAIRT 2.47 runtime
- QAIRT 2.47 context binary
- QAIRT 2.47 V79 stub + skel
- `uses-native-library` 使用系统 FastRPC
- JNI 设置 `ADSP_LIBRARY_PATH`

---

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

HTP 能不能跑，不取决于有没有把 QNN so 塞进 APK，而取决于三件事：

1. FastRPC 是否通过 `uses-native-library` 暴露给普通 App
2. `ADSP_LIBRARY_PATH` 是否指向自带 skel
3. runtime、stub、skel、context binary 是否是同一套版本
