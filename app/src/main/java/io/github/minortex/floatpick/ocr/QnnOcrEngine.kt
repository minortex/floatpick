package io.github.minortex.floatpick.ocr

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.graphics.Matrix
import android.graphics.RectF
import android.util.Log
import kotlin.math.ceil
import kotlin.math.max

class QnnOcrEngine(context: Context) : OcrEngine {
    private val appContext = context.applicationContext
    private val decoder: CtcDecoder
    private var handle: Long = 0L

    init {
        val dictLines = appContext.assets.open("ppocrv6_dict.txt").bufferedReader(Charsets.UTF_8)
            .use { it.readLines().filter { line -> line.isNotEmpty() } }
        decoder = CtcDecoder.loadDict(dictLines)
        val bytes = appContext.assets.open("ppocrv6_s.bin").use { it.readBytes() }
        handle = QnnOcrNative.nativeInit(bytes, appContext.applicationInfo.nativeLibraryDir)
        if (handle == 0L) {
            Log.e(TAG, "QNN init failed")
            throw IllegalStateException("QNN init failed")
        }
        Log.i(TAG, "QNN ready dict=${dictLines.size}")
    }

    override fun recognize(bitmap: Bitmap): OcrResult {
        if (handle == 0L || bitmap.width <= 0 || bitmap.height <= 0) return OcrResult(emptyList())
        val t0 = SystemClock.elapsedRealtime()
        val prob = QnnOcrNative.nativeDetect(handle, bitmap) ?: return OcrResult(emptyList())
        val boxes = DbPostProcess.boxes(prob, bitmap.width, bitmap.height)
        if (boxes.isEmpty()) {
            Log.i(TAG, "ocr no boxes det=${SystemClock.elapsedRealtime() - t0}ms")
            return OcrResult(emptyList())
        }
        val lines = ArrayList<OcrLine>(boxes.size)
        for (box in boxes) {
            val crop = cropForRec(bitmap, box) ?: continue
            val bucket = chooseBucket(crop.width, crop.height)
            val logits = QnnOcrNative.nativeRecognize(handle, crop, bucket) ?: continue
            val r = decoder.decode(logits)
            if (r.text.isNotBlank()) {
                lines.add(OcrLine(r.text, box, r.score))
            }
        }
        Log.i(TAG, "ocr done boxes=${boxes.size} lines=${lines.size} total=${SystemClock.elapsedRealtime() - t0}ms")
        return OcrResult(lines)
    }

    override fun warmup() {
        // The first native call includes HTP context init; callers can invoke this
        // from a background thread if they want to move that cost off the hot path.
    }

    override fun close() {
        if (handle != 0L) {
            QnnOcrNative.nativeRelease(handle)
            handle = 0L
        }
    }

    private fun cropForRec(bitmap: Bitmap, box: RectF): Bitmap? {
        val l = max(0, box.left.toInt())
        val t = max(0, box.top.toInt())
        val r = minOf(bitmap.width, ceil(box.right.toDouble()).toInt())
        val b = minOf(bitmap.height, ceil(box.bottom.toDouble()).toInt())
        if (r - l < 2 || b - t < 2) return null
        var crop = Bitmap.createBitmap(bitmap, l, t, r - l, b - t)
        if (crop.height.toFloat() / crop.width.toFloat() >= 1.5f) {
            val m = Matrix().apply { postRotate(90f) }
            crop = Bitmap.createBitmap(crop, 0, 0, crop.width, crop.height, m, true)
        }
        return crop
    }

    private fun chooseBucket(w: Int, h: Int): Int {
        val need = ceil(w.toFloat() / h.toFloat() * 48f).toInt().coerceAtLeast(16)
        return when {
            need <= 160 -> 160
            need <= 320 -> 320
            need <= 640 -> 640
            else -> 960
        }
    }

    companion object {
        private const val TAG = "FloatPickQnn"
    }
}
