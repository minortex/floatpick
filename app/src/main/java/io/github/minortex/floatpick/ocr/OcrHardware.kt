package io.github.minortex.floatpick.ocr

import android.os.Build
import io.github.minortex.floatpick.BuildConfig
import java.io.File

/**
 * 每个 APK flavor 只带一种 Hexagon 架构（[BuildConfig.HTP_ARCH]）的 QNN
 * Stub/Skel 与 context binary。装错版本时 QNN 初始化会失败，甚至可能 native
 * 崩溃，所以这里用机型串做一次保守预检：只有明确命中当前包架构的设备才允许
 * 加载引擎。
 *
 * 命中不了（未知机型）时也不放行 —— 保持"宁可不识别，也别把进程搞崩"的
 * 策略；[info] 会带上识别到的机型串，方便用户反馈后补表。
 */
object OcrHardware {

    enum class OcrSupport {
        /** 当前 APK 的架构与本机一致，可以加载 OCR。 */
        SUPPORTED,

        /** 本机架构已知，但和当前 APK 不一致 —— 用户装错了版本。 */
        WRONG_FLAVOR,

        /** 无法识别本机架构。 */
        UNKNOWN_DEVICE,
    }

    data class OcrDeviceInfo(
        /** 当前 APK 携带的架构，例如 "v73"。 */
        val htpArch: String,
        /** 识别出的本机架构，未知时为 null。 */
        val deviceArch: String?,
        /** 用于识别机型的原始串，便于排查。 */
        val identifiers: List<String>,
    )

    /**
     * 架构 -> 机型标识（小写子串匹配）。同时包含 SM 型号和平台代号，
     * 以便覆盖 API < 31（没有 [Build.SOC_MODEL]）的老设备。
     */
    private val ARCH_DEVICES: Map<String, List<String>> = linkedMapOf(
        "v68" to listOf("sm8350", "sm7325", "lahaina", "shima", "sc8280x", "sc7280x"),
        "v69" to listOf("sm8450", "sm8475", "sm7450", "waipio", "cape", "diwali"),
        "v73" to listOf("sm8550", "sm8635", "kalama", "crow", "qcs8550", "sc8380xp"),
        "v75" to listOf("sm8650", "pineapple", "sa8620p"),
        "v79" to listOf("sm8750"),
        "v81" to listOf("sm8850", "sm8845", "sc8480xp"),
    )

    /** 当前 APK 携带的 HTP 架构。 */
    fun htpArch(): String = BuildConfig.HTP_ARCH

    /** 当前设备是否能使用本 APK 的 OCR。 */
    fun isSupported(): Boolean = support() == OcrSupport.SUPPORTED

    /** 当前设备相对本 APK 的支持状态。 */
    fun support(): OcrSupport = when (deviceArch()) {
        null -> OcrSupport.UNKNOWN_DEVICE
        BuildConfig.HTP_ARCH -> OcrSupport.SUPPORTED
        else -> OcrSupport.WRONG_FLAVOR
    }

    /** 诊断信息，用于设置页展示与问题反馈。 */
    fun info(): OcrDeviceInfo = OcrDeviceInfo(
        htpArch = BuildConfig.HTP_ARCH,
        deviceArch = deviceArch(),
        identifiers = identifiers(),
    )

    // 机型串 / 架构推断结果在整个进程生命周期内不变，缓存起来避免取词热路径
    // 反复做 SystemProperties 反射 + 读 /sys 文件。
    private val cachedIdentifiers: List<String> by lazy { collectIdentifiers() }
    private val cachedDeviceArch: String? by lazy { detectDeviceArch(cachedIdentifiers) }

    /** 本机所属架构，未知时返回 null。 */
    fun deviceArch(): String? = cachedDeviceArch

    private fun detectDeviceArch(ids: List<String>): String? {
        for ((arch, patterns) in ARCH_DEVICES) {
            if (ids.any { id -> patterns.any { pattern -> id.contains(pattern) } }) return arch
        }
        return null
    }

    /** 收集所有可能带机型的串（结果已缓存）。 */
    private fun identifiers(): List<String> = cachedIdentifiers

    /** 收集所有可能带机型的串，全部小写、去重、去掉无意义值。 */
    private fun collectIdentifiers(): List<String> {
        val out = ArrayList<String>(8)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            addIdentifier(out, Build.SOC_MODEL)
        }
        addIdentifier(out, Build.HARDWARE)
        addIdentifier(out, Build.BOARD)
        addIdentifier(out, systemProperty("ro.board.platform"))
        addIdentifier(out, systemProperty("ro.soc.model"))
        addIdentifier(out, readSysFile("/sys/devices/soc0/machine"))
        addIdentifier(out, readSysFile("/sys/devices/soc0/soc_id"))
        return out
    }

    private fun addIdentifier(out: MutableList<String>, raw: String?) {
        val v = raw?.trim()?.lowercase().orEmpty()
        if (v.isEmpty() || v == Build.UNKNOWN.lowercase()) return
        if (!out.contains(v)) out.add(v)
    }

    private fun systemProperty(key: String): String? = runCatching {
        val cls = Class.forName("android.os.SystemProperties")
        val get = cls.getMethod("get", String::class.java)
        get.invoke(null, key) as? String
    }.getOrNull()

    private fun readSysFile(path: String): String? = runCatching {
        val f = File(path)
        if (!f.canRead()) return@runCatching null
        f.readText()
    }.getOrNull()
}
