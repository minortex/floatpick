package io.github.minortex.floatpick

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    const val NAME = "floatpick"
    const val CLIPBOARD_POPUP = "clipboard_popup"

    /** 取词卡片里点「复制」后，是否也弹一次剪贴板悬浮窗。 */
    const val PICK_COPY_SHOW_CLIPBOARD = "pick_copy_show_clipboard"
    const val PICK_ON_DRAG_END = "pick_on_drag_end"
    const val AUTO_HIDE_MS = "auto_hide_ms"

    /**
     * OCR 兜底开关。当前 QNN / PP-OCR 管线只适配了骁龙 8 Elite，
     * 其他机型可能崩溃或结果异常，所以默认关闭：
     * 无障碍取不到文字时直接放弃，不再截图 OCR。
     */
    const val OCR_ENABLED = "ocr_enabled"
    /** 取词弹窗宽度（屏宽百分比）。 */
    const val POPUP_WIDTH_PCT = "popup_width_pct"

    /** 取词弹窗文字区最大高度(dp)：超过就在卡片内滚动，不再截断。 */
    const val POPUP_MAX_HEIGHT_DP = "popup_max_height_dp"

    /** 复制弹窗宽度（屏宽百分比）。 */
    const val CLIPBOARD_WIDTH_PCT = "clipboard_width_pct"

    /** 复制弹窗额外高度：卡片上下各加的 dp（0 = 最紧凑）。 */
    const val CLIPBOARD_HEIGHT_DP = "clipboard_height_dp"

    /** 复制弹窗自动关闭秒数；0 = 不自动关闭。 */
    const val CLIPBOARD_AUTO_HIDE_SEC = "clipboard_auto_hide_sec"
    /** 悬浮球长按阈值(ms)：按住这么久且基本没动 -> 进入移动悬浮球分支。 */
    const val BALL_LONG_PRESS_MS = "ball_long_press_ms"

    /** 悬浮球直径(dp)。 */
    const val BALL_SIZE_DP = "ball_size_dp"

    /** 悬浮球不透明度(0-100)。 */
    const val BALL_ALPHA_PCT = "ball_alpha_pct"

    /** 停靠时离屏幕边的留白(dp)：正=留白，0=贴边，负=嵌入屏内。 */
    const val BALL_EDGE_MARGIN_DP = "ball_edge_margin_dp"

    /** 取词准星中心到悬浮球中心的距离(dp)。 */
    const val AIM_CLEARANCE_DP = "aim_clearance_dp"

    /** 取词准星离球心距离默认值(dp)。 */
    const val AIM_CLEARANCE_DP_DEFAULT = 56

    /**
     * 悬浮球停靠位置：贴边侧 + y 在可移动区间内的比例。
     * 用比例而不是绝对像素，横竖屏切换 / 换分辨率时都能落在同一边的相同相对位置。
     */
    const val BALL_SIDE_RIGHT = "ball_side_right"
    const val BALL_Y_RATIO = "ball_y_ratio"

    // 旧版保存的绝对像素坐标，仅用于迁移到上面的「侧 + 比例」格式。
    const val BALL_X = "ball_x"
    const val BALL_Y = "ball_y"

    fun get(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)
}
