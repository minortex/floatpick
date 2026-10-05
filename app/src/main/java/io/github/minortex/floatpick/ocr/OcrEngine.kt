package io.github.minortex.floatpick.ocr

import android.graphics.Bitmap
import android.graphics.RectF

data class OcrLine(
    val text: String,
    val box: RectF,
    val score: Float,
)

data class OcrResult(
    val lines: List<OcrLine>,
)

interface OcrEngine : AutoCloseable {
    fun recognize(bitmap: Bitmap): OcrResult
    fun warmup()
    override fun close()
}
