package io.github.minortex.floatpick.ocr

import android.graphics.Bitmap

internal object QnnOcrNative {
    init {
        System.loadLibrary("floatpick_qnn")
    }

    external fun nativeInit(contextBytes: ByteArray, nativeLibDir: String): Long
    external fun nativeRelease(handle: Long)
    external fun nativeHtpInfo(): IntArray?
    external fun nativeDetect(handle: Long, bitmap: Bitmap): FloatArray?
    external fun nativeRecognize(handle: Long, bitmap: Bitmap, bucket: Int): FloatArray?
}
