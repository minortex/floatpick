package io.github.minortex.floatpick.ocr

import android.os.Build

/**
 * QNN / PP-OCRv6 目前只针对骁龙 8 Elite（SM8750 / Hexagon v79）编译。
 *
 * 在其它 SoC 上，QNN HTP 初始化可能失败（可捕获），也可能直接 native 崩溃
 * （SIGSEGV 之类，Java 侧 try/catch 救不回来，会连带整个进程一起挂）。
 * 所以这里用 SoC 型号做一次保守预检：只有明确命中的设备才允许加载引擎。
 *
 * 要支持新 SoC，往 [SUPPORTED_SOC] 里加对应型号（小写、子串匹配）即可。
 */
object OcrHardware {

    private val SUPPORTED_SOC = listOf("sm8750")

    /** 当前设备是否在 OCR 支持列表里。 */
    fun isSupported(): Boolean {
        val soc = socModel().lowercase()
        if (soc.isEmpty()) return false
        return SUPPORTED_SOC.any { soc.contains(it) }
    }

    private fun socModel(): String {
        // SOC_MODEL 需要 API 31；更老的系统退回 HARDWARE / BOARD。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val model = Build.SOC_MODEL
            if (!model.isNullOrBlank() && model != Build.UNKNOWN) return model
        }
        if (!Build.HARDWARE.isNullOrBlank() && Build.HARDWARE != Build.UNKNOWN) return Build.HARDWARE
        return Build.BOARD.orEmpty()
    }
}
