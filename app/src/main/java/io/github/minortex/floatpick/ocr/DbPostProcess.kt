package io.github.minortex.floatpick.ocr

import android.graphics.RectF
import kotlin.math.max
import kotlin.math.min

/**
 * DB post-process for PP-OCRv6 detection output.
 * The model output is a 960x960 probability map. We use 8-connected components
 * and axis-aligned boxes (enough for screen text; rotated text is rare here).
 */
object DbPostProcess {
    private const val DET = 960
    private const val THRESH = 0.2f
    private const val BOX_THRESH = 0.4f
    private const val UNCLIP_RATIO = 1.4f
    private const val MIN_SIZE = 3

    fun boxes(prob: FloatArray, bitmapW: Int, bitmapH: Int): List<RectF> {
        if (prob.size != DET * DET) return emptyList()
        val mask = BooleanArray(DET * DET)
        for (i in prob.indices) mask[i] = prob[i] >= THRESH
        val seen = BooleanArray(DET * DET)
        val queue = IntArray(DET * DET)
        val out = ArrayList<RectF>()
        for (start in 0 until DET * DET) {
            if (!mask[start] || seen[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            seen[start] = true
            var minX = DET; var maxX = -1; var minY = DET; var maxY = -1
            var count = 0; var sum = 0f
            while (head < tail) {
                val idx = queue[head++]
                val x = idx % DET
                val y = idx / DET
                count++
                sum += prob[idx]
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = x + dx
                        val ny = y + dy
                        if (nx !in 0 until DET || ny !in 0 until DET) continue
                        val ni = ny * DET + nx
                        if (!seen[ni] && mask[ni]) {
                            seen[ni] = true
                            queue[tail++] = ni
                        }
                    }
                }
            }
            if (count < MIN_SIZE * MIN_SIZE) continue
            val score = sum / count
            if (score < BOX_THRESH) continue
            var l = minX.toFloat()
            var t = minY.toFloat()
            var r = (maxX + 1).toFloat()
            var b = (maxY + 1).toFloat()
            if (r - l < MIN_SIZE || b - t < MIN_SIZE) continue
            val area = (r - l) * (b - t)
            val perimeter = 2f * ((r - l) + (b - t))
            val offset = if (perimeter > 0f) area * UNCLIP_RATIO / perimeter else 0f
            l -= offset; t -= offset; r += offset; b += offset

            val scale = min(DET.toFloat() / bitmapW, DET.toFloat() / bitmapH)
            val newW = bitmapW * scale
            val newH = bitmapH * scale
            val padX = (DET - newW) / 2f
            val padY = (DET - newH) / 2f
            val left = ((l - padX) / scale).coerceIn(0f, bitmapW.toFloat())
            val top = ((t - padY) / scale).coerceIn(0f, bitmapH.toFloat())
            val right = ((r - padX) / scale).coerceIn(0f, bitmapW.toFloat())
            val bottom = ((b - padY) / scale).coerceIn(0f, bitmapH.toFloat())
            if (right - left >= 2f && bottom - top >= 2f) {
                out.add(RectF(left, top, right, bottom))
            }
        }
        return sortReadingOrder(out)
    }

    private fun sortReadingOrder(boxes: List<RectF>): List<RectF> {
        if (boxes.size <= 1) return boxes
        val avgH = boxes.map { it.height() }.average().toFloat().coerceAtLeast(1f)
        val lineTol = max(8f, avgH * 0.6f)
        val sorted = boxes.sortedWith(compareBy<RectF> { it.centerY() }.thenBy { it.left })
        val out = ArrayList<RectF>(sorted.size)
        var i = 0
        while (i < sorted.size) {
            val line = ArrayList<RectF>()
            val cy = sorted[i].centerY()
            var j = i
            while (j < sorted.size && kotlin.math.abs(sorted[j].centerY() - cy) <= lineTol) {
                line.add(sorted[j]); j++
            }
            line.sortBy { it.left }
            out.addAll(line)
            i = j
        }
        return out
    }
}
