package io.github.minortex.floatpick

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import kotlin.math.ceil

/**
 * 全屏高亮层：
 * 窗口铺满整屏、从不移动，只重画框矩形 —— 快速拖动时不会像"移动小窗口"那样产生拖影。
 *
 * 注意：`invalidate()` 无参调用会把整块全屏 surface 标记为脏、每帧重绘整屏，
 * 拖动选框时 CPU 很高。这里改成只失效「旧框 ∪ 新框」的区域。
 */
class SelectOverlayView(context: Context) : View(context) {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x22FFC400
    }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = CrosshairView.COLOR_READY
        strokeWidth = context.resources.displayMetrics.density * 2f
    }

    /** 失效区域要包含描边，避免旧框边缘残留。 */
    private val dirtyMargin = ceil(stroke.strokeWidth / 2f).toInt() + 1

    /**
     * 外框颜色：拖动定位阶段用红色，选中/框选阶段用黄色。
     * 填充色跟着外框走（同色相、低透明度），保证整体一致。
     */
    fun setColor(color: Int) {
        if (stroke.color == color) return
        stroke.color = color
        fill.color = (color and 0x00FFFFFF) or 0x22000000
        if (hasRect) invalidateDirty(lastRect)
    }

    private val rectF = RectF()
    private val lastRect = Rect()
    private val dirty = Rect()
    private var hasRect = false

    /** @param rect null 或过小 = 不画。 */
    fun setRect(rect: Rect?) {
        if (rect == null || rect.width() < 2 || rect.height() < 2) {
            if (!hasRect) return
            hasRect = false
            invalidateDirty(lastRect)
            return
        }
        if (hasRect &&
            rectF.left == rect.left.toFloat() && rectF.top == rect.top.toFloat() &&
            rectF.right == rect.right.toFloat() && rectF.bottom == rect.bottom.toFloat()
        ) {
            return // 同一个框不重画
        }
        if (hasRect) {
            // 旧框要擦掉、新框要画上：两个区域的并集才够。
            dirty.set(lastRect)
            dirty.union(rect)
        } else {
            dirty.set(rect)
        }
        lastRect.set(rect)
        rectF.set(rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat())
        hasRect = true
        invalidateDirty(dirty)
    }

    @Suppress("DEPRECATION")
    private fun invalidateDirty(r: Rect) {
        // 用同步的局部失效：能在当前这一帧内重绘。
        // postInvalidateOnAnimation 会推迟到下一帧，快速拖动时框会晚一帧、看起来"拖影"。
        // API 36 把同步的 invalidate(l,t,r,b) 标为 deprecated，但它仍是同帧局部失效的唯一入口。
        invalidate(
            r.left - dirtyMargin,
            r.top - dirtyMargin,
            r.right + dirtyMargin,
            r.bottom + dirtyMargin,
        )
    }

    override fun onDraw(canvas: Canvas) {
        if (!hasRect) return
        canvas.drawRect(rectF, fill)
        canvas.drawRect(rectF, stroke)
    }
}
