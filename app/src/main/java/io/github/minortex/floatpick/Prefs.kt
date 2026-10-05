package io.github.minortex.floatpick

import android.content.Context
import android.content.SharedPreferences
import io.github.minortex.floatpick.ocr.OcrHardware

object Prefs {
    const val NAME = "floatpick"
    const val CLIPBOARD_POPUP = "clipboard_popup"

    /** 取词卡片里点「复制」后，是否也弹一次剪贴板悬浮窗。 */
    const val PICK_COPY_SHOW_CLIPBOARD = "pick_copy_show_clipboard"
    const val PICK_ON_DRAG_END = "pick_on_drag_end"
    const val AUTO_HIDE_MS = "auto_hide_ms"

    /**
     * OCR 兜底开关。
     *
     * 默认值不是固定值：装了与本机 HTP 架构匹配的 flavor 时默认开启
     * （无障碍取不到文字就截图走 QNN OCR）；装错版本 / 无法识别的机型默认关闭。
     * 用户手动拨过开关之后，以用户的选择为准（见 [ocrEnabled]）。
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

    /** 取词卡片 / 复制栏功能按钮的显示顺序，逗号分隔的按钮 id。 */
    const val POPUP_ACTION_ORDER = "popup_action_order"

    /** 被关闭（不显示）的功能按钮 id 集合。 */
    const val POPUP_ACTIONS_DISABLED = "popup_actions_disabled"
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

    // ---------------------------------------------------------------- 默认值
    // 设置页与 OverlayController 共用同一份默认值，避免多处硬编码漂移。

    const val CLIPBOARD_POPUP_DEFAULT = true
    const val PICK_COPY_SHOW_CLIPBOARD_DEFAULT = true
    const val PICK_ON_DRAG_END_DEFAULT = true
    // OCR 默认值随本机架构匹配情况变化，不能是常量；见 ocrEnabled()。
    const val POPUP_WIDTH_PCT_DEFAULT = 92
    const val POPUP_MAX_HEIGHT_DP_DEFAULT = 320
    const val CLIPBOARD_WIDTH_PCT_DEFAULT = 97
    const val CLIPBOARD_HEIGHT_DP_DEFAULT = 6
    const val CLIPBOARD_AUTO_HIDE_SEC_DEFAULT = 3
    const val BALL_LONG_PRESS_MS_DEFAULT = 500
    const val BALL_SIZE_DP_DEFAULT = 62
    const val BALL_ALPHA_PCT_DEFAULT = 92
    const val BALL_EDGE_MARGIN_DP_DEFAULT = -36

    // ------------------------------------------------------------ 类型化读取

    fun clipboardPopup(ctx: Context): Boolean =
        get(ctx).getBoolean(CLIPBOARD_POPUP, CLIPBOARD_POPUP_DEFAULT)

    fun pickCopyShowClipboard(ctx: Context): Boolean =
        get(ctx).getBoolean(PICK_COPY_SHOW_CLIPBOARD, PICK_COPY_SHOW_CLIPBOARD_DEFAULT)

    fun pickOnDragEnd(ctx: Context): Boolean =
        get(ctx).getBoolean(PICK_ON_DRAG_END, PICK_ON_DRAG_END_DEFAULT)

    /**
     * OCR 开关：用户没设置过时，架构匹配就默认开启。
     *
     * 注意调用方仍应再 `&& OcrHardware.isSupported()`：这样即使用户在装错
     * 版本的机器上手动把开关拨到 true，也不会真的加载 QNN。
     */
    fun ocrEnabled(ctx: Context): Boolean =
        get(ctx).getBoolean(OCR_ENABLED, OcrHardware.isSupported())

    fun popupWidthPct(ctx: Context): Int =
        get(ctx).getInt(POPUP_WIDTH_PCT, POPUP_WIDTH_PCT_DEFAULT)

    fun popupMaxHeightDp(ctx: Context): Int =
        get(ctx).getInt(POPUP_MAX_HEIGHT_DP, POPUP_MAX_HEIGHT_DP_DEFAULT)

    fun clipboardWidthPct(ctx: Context): Int =
        get(ctx).getInt(CLIPBOARD_WIDTH_PCT, CLIPBOARD_WIDTH_PCT_DEFAULT)

    fun clipboardHeightDp(ctx: Context): Int =
        get(ctx).getInt(CLIPBOARD_HEIGHT_DP, CLIPBOARD_HEIGHT_DP_DEFAULT)

    fun clipboardAutoHideSec(ctx: Context): Int =
        get(ctx).getInt(CLIPBOARD_AUTO_HIDE_SEC, CLIPBOARD_AUTO_HIDE_SEC_DEFAULT)

    fun ballLongPressMs(ctx: Context): Int =
        get(ctx).getInt(BALL_LONG_PRESS_MS, BALL_LONG_PRESS_MS_DEFAULT)

    fun ballSizeDp(ctx: Context): Int =
        get(ctx).getInt(BALL_SIZE_DP, BALL_SIZE_DP_DEFAULT)

    fun ballAlphaPct(ctx: Context): Int =
        get(ctx).getInt(BALL_ALPHA_PCT, BALL_ALPHA_PCT_DEFAULT)

    fun ballEdgeMarginDp(ctx: Context): Int =
        get(ctx).getInt(BALL_EDGE_MARGIN_DP, BALL_EDGE_MARGIN_DP_DEFAULT)

    fun get(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)
}
