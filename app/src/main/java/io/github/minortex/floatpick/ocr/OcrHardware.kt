package io.github.minortex.floatpick.ocr

import io.github.minortex.floatpick.BuildConfig

/**
 * OCR 的硬件预检：直接向 QNN 查询本机 HTP 架构，再和当前 APK flavor
 * （[BuildConfig.HTP_ARCH]）比对。
 *
 * 查询走 QNN 的 `QnnDevice_getPlatformInfo`：只需要架构无关的
 * `libQnnHtp.so`，不需要当前 flavor 专属的 Stub/Skel，所以查询本身
 * 不会因为装错版本而崩。查不到（非高通 / 驱动不可用）时不放行。
 */
object OcrHardware {

    enum class OcrSupport {
        /** 当前 APK 的架构与本机一致，可以加载 OCR。 */
        SUPPORTED,

        /** 本机架构已知，但和当前 APK 不一致 —— 用户装错了版本。 */
        WRONG_FLAVOR,

        /** QNN 查不到本机 HTP 架构。 */
        UNKNOWN_DEVICE,
    }

    data class OcrDeviceInfo(
        /** 当前 APK 携带的架构，例如 "v73"。 */
        val htpArch: String,
        /** QNN 查询到的本机架构，未知时为 null。 */
        val deviceArch: String?,
        /** QNN 查询到的原始信息，便于排查。 */
        val identifiers: List<String>,
    )

    // QNN 查询只在进程内做一次，结果缓存，避免取词热路径反复 dlopen。
    private val cachedInfo: OcrDeviceInfo by lazy { query() }

    /** 当前 APK 携带的 HTP 架构。 */
    fun htpArch(): String = BuildConfig.HTP_ARCH

    /** 当前设备是否能使用本 APK 的 OCR。 */
    fun isSupported(): Boolean = support() == OcrSupport.SUPPORTED

    /** 当前设备相对本 APK 的支持状态。 */
    fun support(): OcrSupport = when (cachedInfo.deviceArch) {
        null -> OcrSupport.UNKNOWN_DEVICE
        BuildConfig.HTP_ARCH -> OcrSupport.SUPPORTED
        else -> OcrSupport.WRONG_FLAVOR
    }

    /** 诊断信息，用于设置页展示与问题反馈。 */
    fun info(): OcrDeviceInfo = cachedInfo

    /** 本机 HTP 架构，未知时返回 null。 */
    fun deviceArch(): String? = cachedInfo.deviceArch

    private fun query(): OcrDeviceInfo {
        val raw = runCatching { QnnOcrNative.nativeHtpInfo() }.getOrNull()
        val archNum = raw?.getOrNull(0)?.takeIf { it > 0 }
        val socNum = raw?.getOrNull(1)?.takeIf { it > 0 }
        val ids = ArrayList<String>(3)
        ids.add("qnn")
        archNum?.let { ids.add("arch=$it") }
        socNum?.let { ids.add("soc=$it") }
        return OcrDeviceInfo(
            htpArch = BuildConfig.HTP_ARCH,
            deviceArch = archNum?.let { "v$it" },
            identifiers = ids,
        )
    }
}
