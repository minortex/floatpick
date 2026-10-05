package io.github.minortex.floatpick

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/**
 * Minimal crosshair used while dragging the floating ball.
 *
 * The visual is intentionally independent: a square canvas, a centered plus,
 * and two state colors. Sizes are expressed in dp so rendering is consistent
 * across densities.
 */
class CrosshairView(context: Context) : View(context) {

    var color: Int = COLOR_LOCATING
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.SQUARE
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val arm = ARM_DP * density
        paint.color = color
        paint.strokeWidth = STROKE_DP * density
        canvas.drawLine(cx, cy - arm, cx, cy + arm, paint)
        canvas.drawLine(cx - arm, cy, cx + arm, cy, paint)
    }

    companion object {
        const val COLOR_LOCATING = 0xFFFF5252.toInt()
        const val COLOR_READY = 0xFFFFB300.toInt()
        const val SIZE_DP = 16
        const val ARM_DP = 6f
        const val STROKE_DP = 2f
    }
}
