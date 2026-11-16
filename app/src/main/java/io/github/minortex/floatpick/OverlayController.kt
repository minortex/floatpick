package io.github.minortex.floatpick

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.ComponentCallbacks
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.Trace
import android.provider.Settings
import android.util.Log
import android.text.TextUtils
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import androidx.compose.ui.platform.ComposeView
import io.github.minortex.floatpick.ocr.OcrHardware
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlin.math.roundToInt

/**
 * 悬浮球 / 准星 / 框选 / 弹窗 / 剪贴板监听 的宿主。
 *
 * 以前它是个前台服务（必须有常驻通知）；现在由 [PickAccessibilityService] 持有，
 * 借无障碍服务的系统绑定保活，所以不需要通知、也不需要前台服务。
 */
class OverlayController(private val ctx: Context) {

    // 下面这些原本是 Service（本身就是 Context）自带的能力，
    // 现在显式转发给构造进来的 Context，正文基本不用改。
    private fun getSystemService(name: String): Any? = ctx.getSystemService(name)
    private val resources get() = ctx.resources

    private lateinit var wm: WindowManager
    private lateinit var clipboard: ClipboardManager
    private val handler = Handler(Looper.getMainLooper())
    private val overlayOwner = OverlayOwner()

    /** 无障碍服务的 WindowManager（支持 TYPE_ACCESSIBILITY_OVERLAY）。拖动时被高频调用，缓存下来。 */
    private var overlayWmRef: WindowManager? = null

    /** 屏幕尺寸极少变化，缓存起来，避免拖动时每帧都查 currentWindowMetrics。 */
    private var cachedScreenRect: Rect? = null
    private val componentCallbacks = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            // 旋转时先按旧屏幕尺寸记录当前「贴哪一侧 + y 比例」，旋转后按新尺寸还原。
            // 这样横竖屏切换后球仍停在同一边的相同相对高度，不会落到屏幕中间/底部。
            val lp = ballLp
            val old = cachedScreenRect
            val preferRight: Boolean?
            val yRatio: Float?
            if (lp != null && old != null) {
                preferRight = lp.x + ballSize / 2 >= old.width() / 2
                val span = (old.height() - ballSize).coerceAtLeast(1)
                yRatio = (lp.y.toFloat() / span).coerceIn(0f, 1f)
            } else {
                preferRight = null
                yRatio = null
            }
            cachedScreenRect = null
            handler.post {
                val v = ball ?: return@post
                val lpNow = ballLp ?: return@post
                val p = Prefs.get(ctx)
                val right = preferRight ?: p.getBoolean(Prefs.BALL_SIDE_RIGHT, false)
                val ratio = yRatio ?: p.getFloat(Prefs.BALL_Y_RATIO, 0.3f)
                val frame = screenRect()
                val span = (frame.height() - ballSize).coerceAtLeast(1)
                lpNow.y = (ratio * span).toInt()
                snapBallToEdge(right)
                runCatching { overlayWm().updateViewLayout(v, lpNow) }
                saveBallPosition()
            }
        }

        override fun onLowMemory() = Unit
    }

    private var ball: View? = null
    private var ballLp: WindowManager.LayoutParams? = null
    private var ballSize = 0

    /**
     * 全屏选择层：选框 / 两个准星 / 拖动中的球都画在这块**永不移动**的窗口里。
     * 拖动时只改子 View 的 x/y + invalidate，不做 WindowManager relayout ——
     * 否则每帧 relayout 要走 binder 到 system_server，是掉帧的主因。
     */
    private var selectOverlay: FrameLayout? = null
    private var selectOverlayLp: WindowManager.LayoutParams? = null

    // 截图前隐藏 overlay 时记录原可见性，截完照原样恢复。
    private var ballVisibleBeforeShot = false
    private var overlayVisibleBeforeShot = false
    private var selectBox: SelectOverlayView? = null
    private var anchorView: CrosshairView? = null
    private var aimView: CrosshairView? = null
    // 调试用：上一次打印过的准星坐标，坐标变化时才打日志，避免每帧刷屏。
    private var lastAimLogRaw = Int.MIN_VALUE
    private var lastAimLogRawY = Int.MIN_VALUE
    private var lastAimLogFinal = Int.MIN_VALUE
    private var lastAimLogFinalY = Int.MIN_VALUE
    private var ghostBall: ImageView? = null

    // 点击透传的序号：每次注入递增，恢复球触摸属性时用它判断这次是否已被后续点击接管。
    private var tapThroughToken = 0

    /** 设为不可触摸后、注入合成点击前的等待(ms)：等窗口标志在系统侧生效。 */
    private val tapDispatchMs = 30L

    /**
     * 恢复球触摸属性的兜底超时(ms)：合成手势通常几十毫秒返回，
     * 但回调可能丢失，超时后必须无条件恢复，否则球会永久不可点。
     */
    private val tapRestoreMs = 400L

    // 弹窗复用同一个 ComposeView + 窗口：只更新内容状态，不再每次 setContent/addView。
    // 这样 ViewRootImpl 与 composition 都是热的，省掉首次组合/relayoutWindow#first=true 的开销。
    private var popup: FrameLayout? = null
    private var popupLp: WindowManager.LayoutParams? = null
    private var popupCard: ComposeView? = null
    private var popupAttached = false
    private var popupId = 0L
    private val popupState = mutableStateOf<PopupData?>(null)

    /**
     * 取词请求令牌。OCR 是异步的：每次取词/框选先自增，
     * 结果回来时令牌不一致就丢弃，避免「用户已关闭卡片 / 又取了一次」
     * 之后旧结果把卡片重新弹出来。
     */
    private var pickRequestId = 0L

    private class PopupData(
        val id: Long,
        val text: String,
        val autoHideSec: Int,
        val clipboardHeightDp: Int,
    )

    /** 取词会话号：每次取词递增，用于让 Activity 重置 tab / 选中。 */
    private var pickSessionId = 0L

    /** 已经为哪个会话拉起过 Activity，避免同一次取词的多次结果重复 startActivity。 */
    private var pickActivitySession = -1L

    private var clipListenerRegistered = false
    private var lastClipText = ""
    private var lastClipShownAt = 0L
    private var suppressClipboardUntil = 0L

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        handler.postDelayed({ checkClipboardNow() }, 120L)
    }

    /** 锁屏 / 息屏时收起悬浮球，解锁后再挂回来。 */
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    // 息屏（通常伴随锁屏）：把悬浮球和它的临时层全部收起。
                    hidePopup()
                    hideAim()
                    hideCrosshair()
                    removeSelectBox()
                    hideBall()
                }
                Intent.ACTION_USER_PRESENT -> {
                    ensureSelectOverlay()
                    ensureBall()
                }
                Intent.ACTION_SCREEN_ON -> if (!isLocked()) {
                    ensureSelectOverlay()
                    ensureBall()
                }
            }
        }
    }

    /** 外观设置实时生效。 */
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        handler.post {
            when (key) {
                Prefs.BALL_SIZE_DP -> applyBallSize()
                Prefs.BALL_ALPHA_PCT -> ball?.alpha = ballAlpha()
                Prefs.BALL_EDGE_MARGIN_DP -> {
                    snapBallToEdge()
                    saveBallPosition()
                    val v = ball ?: return@post
                    val lp = ballLp ?: return@post
                    runCatching { overlayWm().updateViewLayout(v, lp) }
                }
            }
        }
    }

    /** 无障碍服务连上时调用：挂上悬浮球、准星、剪贴板监听。 */
    fun attach() {
        wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        // ctx 就是无障碍服务，它的 WindowManager 才能挂 2032 overlay。
        overlayWmRef = wm
        cachedScreenRect = null
        clipboard = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        ballSize = ballSizePx()
        runCatching { ctx.registerComponentCallbacks(componentCallbacks) }
        Prefs.get(ctx).registerOnSharedPreferenceChangeListener(prefListener)
        overlayOwner.create()
        overlayOwner.resume()
        registerScreenReceiver()
        ensureSelectOverlay()
        ensureBall()
        ensureClipboardListener()
        // 预热弹窗 composition：第一次真弹卡片时 Compose 要现场 VerifyClass/类加载，
        // 实测那一帧能到 200ms+。这里先用一次哑数据把它跑热。
        prewarmPopup()
    }

    /** 无障碍服务断开时调用：拆掉所有窗口。 */
    fun detach() {
        runCatching { Prefs.get(ctx).unregisterOnSharedPreferenceChangeListener(prefListener) }
        runCatching { ctx.unregisterReceiver(screenReceiver) }
        runCatching { ctx.unregisterComponentCallbacks(componentCallbacks) }
        overlayWmRef = null
        cachedScreenRect = null
        saveBallPosition()
        handler.removeCallbacksAndMessages(null)
        destroyPopup()
        hideAim()
        hideCrosshair()
        removeSelectBox()
        if (clipListenerRegistered) {
            clipboard.removePrimaryClipChangedListener(clipListener)
            clipListenerRegistered = false
        }
        ball?.let { runCatching { overlayWm().removeView(it) } }
        ball = null
        ballLp = null
        overlayOwner.destroy()
    }

    /** 无障碍事件里发现"复制"时，稍等再读剪贴板。 */
    fun checkClipboardSoon(delayMs: Long) {
        handler.postDelayed({ checkClipboardNow() }, delayMs.coerceAtLeast(0L))
    }

    // ------------------------------------------------------------------ 锁屏

    private fun registerScreenReceiver() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching {
            ContextCompat.registerReceiver(
                ctx,
                screenReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
    }

    private fun isLocked(): Boolean = try {
        (getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isKeyguardLocked == true
    } catch (_: Throwable) {
        false
    }

    /** 收起悬浮球（保留已保存的位置，解锁后按原位挂回）。 */
    private fun hideBall() {
        saveBallPosition()
        ball?.let { runCatching { overlayWm().removeView(it) } }
        ball = null
        ballLp = null
    }

    // ------------------------------------------------------------------ 悬浮球

    private fun ensureBall() {
        // 锁屏 / 息屏期间不挂悬浮球（解锁由 USER_PRESENT 广播触发重挂）。
        if (isLocked()) return
        val existing = ball
        if (existing != null && existing.isAttachedToWindow) return
        // 之前挂失败、或无障碍关掉导致窗口被系统移除：清掉重建。
        ball = null
        ballLp = null
        val v = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_ball)
            alpha = ballAlpha()
            // 不要设置 foreground 水波纹：球是圆的，但 ImageView 是 56dp 方形，
            // selectableItemBackgroundBorderless 的 ripple 按方形 view 铺开，
            // 长按/移动时会看到"正方形+四个圆角"的边缘。按压反馈只保留下面的缩放。
        }
        // 按压时轻微缩小
        fun pressFx(pressed: Boolean) {
            v.animate().cancel()
            v.animate()
                .scaleX(if (pressed) 0.88f else 1f)
                .scaleY(if (pressed) 0.88f else 1f)
                .setDuration(90L)
                .start()
            runCatching { v.isPressed = pressed }
        }
        val lp = overlayParams(ballSize, ballSize).apply {
            gravity = Gravity.TOP or Gravity.START
            val p = Prefs.get(ctx)
            val frame = screenRect()
            val span = (frame.height() - ballSize).coerceAtLeast(1)
            val sideRight: Boolean
            val yRatio: Float
            if (p.contains(Prefs.BALL_SIDE_RIGHT)) {
                sideRight = p.getBoolean(Prefs.BALL_SIDE_RIGHT, false)
                yRatio = p.getFloat(Prefs.BALL_Y_RATIO, 0.3f)
            } else {
                // 旧版保存的是绝对像素：就地迁移成「侧 + y 比例」。
                val oldX = p.getInt(Prefs.BALL_X, dp(8))
                val oldY = p.getInt(Prefs.BALL_Y, dp(220))
                sideRight = oldX + ballSize / 2 >= frame.width() / 2
                yRatio = (oldY.toFloat() / span).coerceIn(0f, 1f)
            }
            x = dockX(frame.width(), sideRight)
            y = (yRatio * span).toInt()
        }
        ballLp = lp
        // 只允许停在左右两边：把历史保存的位置也归一到边缘。
        snapBallToEdge()
        saveBallPosition()

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        var selecting = false
        var diagonal = false
        var anchorX = 0f
        var anchorY = 0f
        var autoHit: PickAccessibilityService.NodeHit? = null
        var liveHit: PickAccessibilityService.NodeHit? = null
        var lastQueryX = Int.MIN_VALUE
        var lastQueryY = Int.MIN_VALUE
        var lastQueryAt = 0L
        var lastRawX = 0f
        var lastRawY = 0f
        var pauseRawX = 0f
        var pauseRawY = 0f

        // 手指停住一会儿 -> 出现红色 "+" 定位；继续停 -> 变黄，可以拉框。
        val enterSelect = object : Runnable {
            override fun run() {
                val lpNow = ballLp ?: return
                selecting = true
                diagonal = false
                pauseRawX = lastRawX
                pauseRawY = lastRawY
                hideAim()
                val p = aimPoint(lpNow)
                anchorX = p[0].toFloat()
                anchorY = p[1].toFloat()
                showCrosshair(anchorX.toInt(), anchorY.toInt(), false)
                // 停手后先自动选中准星下的整条文本节点，直接绘制节点外框。
                hideSelectBox()
                autoHit = PickAccessibilityService.get()?.nodeAt(p[0], p[1])
                autoHit?.bounds?.takeIf { it.width() > 2 && it.height() > 2 }
                    ?.let { drawSelectBox(it.left, it.top, it.right, it.bottom) }
                setCrosshairReady(true)
            }
        }

        var longPressed = false
        // 长按一会儿 -> 进入"移动悬浮球"模式；松手后停靠到最近的左右边。
        val enterMove = object : Runnable {
            override fun run() {
                longPressed = true
                handler.removeCallbacks(enterSelect)
                v.animate().cancel()
                v.animate().scaleX(1.15f).scaleY(1.15f).setDuration(90L).start()
                runCatching { v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS) }
            }
        }

        // 视觉更新按「屏幕帧」节流：一帧最多应用一次最新的球位置 / 准星 / 框。
        // 这样 60/90/120Hz 屏都能逐帧对齐，不会像固定 60fps 那样在高刷屏上顿挫，
        // 也不会每个 MOVE 事件都去 relayout 窗口。
        val choreographer = Choreographer.getInstance()
        var visualPending = false
        fun applyVisual() {
            visualPending = false
            if (ball !== v) return
            val lpNow = ballLp ?: return
            Trace.beginSection("floatpick.applyVisual")
            try {
                // 只移动 overlay 里的"球"，不 relayout 真实悬浮球窗口。
                Trace.beginSection("floatpick.ghostBall")
                // 手势进行中：球始终不透明，不跟随设定的透明度。
                showGhostBall(lpNow.x + ballSize / 2f, lpNow.y + ballSize / 2f)
                Trace.endSection()
                if (longPressed) return  // 长按移动悬浮球：不动准星、不做命中
                if (selecting) {
                    if (diagonal) {
                        val q = aimPoint(lpNow)
                        showAimRaw(q[0], q[1], CrosshairView.COLOR_READY)
                        drawSelectBox(anchorX.toInt(), anchorY.toInt(), q[0], q[1])
                    }
                    return
                }
                showAim(lpNow)
                val p = aimPoint(lpNow)
                val now = SystemClock.uptimeMillis()
                if (kotlin.math.abs(p[0] - lastQueryX) > 1 ||
                    kotlin.math.abs(p[1] - lastQueryY) > 1 || now - lastQueryAt > 40) {
                    lastQueryX = p[0]
                    lastQueryY = p[1]
                    lastQueryAt = now
                    val hit = PickAccessibilityService.get()?.nodeAt(p[0], p[1])
                    liveHit = hit
                    val b = hit?.bounds
                    if (Log.isLoggable("FloatPick", Log.DEBUG)) {
                        Debug.d("FloatPick", "drag aim=(${p[0]},${p[1]}) box=$b")
                    }
                    if (b != null && b.width() > 2 && b.height() > 2) {
                        drawSelectBox(b.left, b.top, b.right, b.bottom, CrosshairView.COLOR_LOCATING)
                    } else {
                        hideSelectBox()
                    }
                }
            } finally {
                Trace.endSection()
            }
        }
        val frameCallback = Choreographer.FrameCallback { applyVisual() }
        fun requestVisual() {
            if (visualPending) return
            visualPending = true
            choreographer.postFrameCallback(frameCallback)
        }

        v.setOnTouchListener { _, e ->
            val lpNow = ballLp
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    lastRawX = e.rawX
                    lastRawY = e.rawY
                    startX = lpNow!!.x
                    startY = lpNow.y
                    PickAccessibilityService.get()?.requestRefresh()
                    dragging = false
                    selecting = false
                    longPressed = false
                    pressFx(true)
                    // 手势期间隐藏真实悬浮球窗口（不 relayout），改由全屏 overlay 画球。
                    v.alpha = 0f
                    // 按住期间球绘制为完全不透明，作为按压反馈。
                    showGhostBall(lpNow!!.x + ballSize / 2f, lpNow.y + ballSize / 2f)
                    liveHit = null
                    lastQueryX = Int.MIN_VALUE
                    lastQueryY = Int.MIN_VALUE
                    choreographer.removeFrameCallback(frameCallback)
                    visualPending = false
                    hideSelectBox()
                    handler.removeCallbacks(enterSelect)
                    handler.removeCallbacks(enterMove)
                    // 长按阈值可配置(默认 0.5s)：按住且基本没动 -> 移动悬浮球分支。
                    val longPressMs = Prefs.ballLongPressMs(ctx)
                        .coerceIn(300, 2000)
                    handler.postDelayed(enterMove, longPressMs.toLong())
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val slop = ViewConfiguration.get(ctx).scaledTouchSlop
                    if (selecting) {
                        lastRawX = e.rawX
                        lastRawY = e.rawY
                        // 球继续跟手（框选时也别停）。
                        val dx = (e.rawX - downX).toInt()
                        val dy = (e.rawY - downY).toInt()
                        lpNow!!.x = startX + dx
                        lpNow.y = startY + dy
                        clampBall()
                        // 停手不动 = 保留自动选中的整条框；一旦拖动就换成对角线框选。
                        if (!diagonal && (kotlin.math.abs(e.rawX - pauseRawX) > slop ||
                                    kotlin.math.abs(e.rawY - pauseRawY) > slop)) {
                            diagonal = true
                            hideSelectBox()
                        }
                        // 交给按帧节流的 applyVisual：一帧一次，自动匹配屏幕刷新率。
                        requestVisual()
                        return@setOnTouchListener true
                    }
                    lastRawX = e.rawX
                    lastRawY = e.rawY
                    val dx = (e.rawX - downX).toInt()
                    val dy = (e.rawY - downY).toInt()
                    val moved = kotlin.math.abs(dx) > slop || kotlin.math.abs(dy) > slop
                    if (moved) dragging = true

                    if (longPressed) {
                        // 长按后拖动：改变悬浮球位置，松手贴边。
                        handler.removeCallbacks(enterSelect)
                        lpNow!!.x = startX + dx
                        lpNow.y = startY + dy
                        clampBall()
                        requestVisual()
                        return@setOnTouchListener true
                    }

                    if (moved) {
                        // 没等到长按就先移动了 -> 选词分支：取消长按，按原来逻辑拖动取词。
                        handler.removeCallbacks(enterMove)
                        lpNow!!.x = startX + dx
                        lpNow.y = startY + dy
                        clampBall()
                        // 窗口位移 / 准星 / 命中统一交给按帧节流的 applyVisual。
                        requestVisual()
                        // 选词分支里"停住" -> 定位/框选。
                        handler.removeCallbacks(enterSelect)
                        handler.postDelayed(enterSelect, 400L)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(enterSelect)
                    handler.removeCallbacks(enterMove)
                    choreographer.removeFrameCallback(frameCallback)
                    visualPending = false
                    pressFx(false)
                    hideGhostBall()
                    v.alpha = ballAlpha()
                    hideAim()
                    if (selecting) {
                        selecting = false
                        hideCrosshair()
                        hideAim()
                        hideSelectBox()
                        if (!diagonal) {
                            // 只是停了一下：用自动选中的整条文本，直接弹出来。
                            val hit = autoHit
                            if (hit != null && hit.text.isNotBlank()) {
                                showTextPick(hit.text)
                            } else {
                                // 自绘控件没有无障碍文本 -> OCR。
                                pickAtAim()
                            }
                        } else {
                            // 拖动过：按对角线框取词。
                            val dx = (e.rawX - downX).toInt()
                            val dy = (e.rawY - downY).toInt()
                            lpNow!!.x = startX + dx
                            lpNow.y = startY + dy
                            clampBall()
                            runCatching { overlayWm().updateViewLayout(v, lpNow) }
                            val q = aimPoint(lpNow)
                            val sel = rectFrom(anchorX.toInt(), anchorY.toInt(), q[0], q[1])
                            if (sel.width() > dp(16) && sel.height() > dp(16)) {
                                handler.postDelayed({ pickInRect(sel) }, 380L)
                            }
                        }
                        // 选词分支(含停住框选)不改变停靠位置：弹回原位。
                        lpNow!!.x = startX
                        lpNow.y = startY
                        runCatching { overlayWm().updateViewLayout(v, lpNow) }
                        return@setOnTouchListener true
                    }
                    if (longPressed) {
                        // 长按拖动结束：停靠到最近的左右边并保存。
                        snapBallToEdge()
                        runCatching { overlayWm().updateViewLayout(v, lpNow!!) }
                        saveBallPosition()
                        hideSelectBox()
                        return@setOnTouchListener true
                    }
                    if (dragging) {
                        // 松手时按最终手指位置再对齐一次球的位置（随后会弹回原位）。
                        val dx = (e.rawX - downX).toInt()
                        val dy = (e.rawY - downY).toInt()
                        lpNow!!.x = startX + dx
                        lpNow.y = startY + dy
                        clampBall()
                        runCatching { overlayWm().updateViewLayout(v, lpNow) }
                    }
                    val tap = !dragging
                    if (tap) {
                        hideSelectBox()
                        // 轻点：把这一下点击透传给球底下（手指所在位置）的元素，不取词。
                        passTapThrough(e.rawX.toInt(), e.rawY.toInt())
                    } else if (dragging) {
                        // 拖动取词：用松手时的准星位置取。
                        val p = aimPoint(lpNow!!)
                        val hit = PickAccessibilityService.get()?.nodeAt(p[0], p[1]) ?: liveHit
                        hideSelectBox()
                        if (hit != null && hit.text.isNotBlank()) {
                            showTextPick(hit.text)
                        } else {
                            pickAtAim()
                        }
                    }
                    // 普通点击/拖动不改悬浮球停靠位置：弹回原位。
                    lpNow!!.x = startX
                    lpNow.y = startY
                    runCatching { overlayWm().updateViewLayout(v, lpNow) }
                    true
                }
                else -> false
            }
        }
        ball = v
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // 避免系统边缘返回/手势抢走拖动起手。
            val m = dp(50)
            runCatching {
                v.systemGestureExclusionRects = listOf(Rect(-m, -m, ballSize + m, ballSize + m))
            }
        }
        runCatching { overlayWm().addView(v, lp) }.onFailure {
            // 无障碍没开时挂 TYPE_ACCESSIBILITY_OVERLAY 会失败，这里必须清掉，
            // 否则 ensureBall() 会一直 early-return，开了无障碍也不会再挂。
            ball = null
            ballLp = null
            toast("悬浮球不可用：请先开启取词服务(无障碍)")
        }
    }

    private fun ballSizePx(): Int =
        dp(Prefs.ballSizeDp(ctx).coerceIn(32, 80))

    private fun ballAlpha(): Float =
        Prefs.ballAlphaPct(ctx).coerceIn(0, 100) / 100f

    private fun ballEdgeMarginPx(): Int =
        dp(Prefs.ballEdgeMarginDp(ctx).coerceIn(-60, 40))

    private fun applyBallSize() {
        val lp = ballLp ?: return
        ballSize = ballSizePx()
        lp.width = ballSize
        lp.height = ballSize
        snapBallToEdge()
        saveBallPosition()
        val v = ball ?: return
        runCatching { overlayWm().updateViewLayout(v, lp) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val m = dp(50)
            runCatching {
                v.systemGestureExclusionRects = listOf(Rect(-m, -m, ballSize + m, ballSize + m))
            }
        }
        ghostBall?.let { g ->
            val glp = g.layoutParams as? FrameLayout.LayoutParams ?: return@let
            glp.width = ballSize
            glp.height = ballSize
            g.layoutParams = glp
        }
    }

    /** 计算贴左/贴右时悬浮球的 x 坐标。 */
    private fun dockX(frameWidth: Int, right: Boolean): Int {
        // 正=留白，0=贴边，负=嵌入屏幕(部分到屏幕外)。
        val margin = ballEdgeMarginPx()
        val left = margin
        val rightX = (frameWidth - ballSize - margin).coerceAtLeast(margin)
        return if (right) rightX else left
    }

    /**
     * 只允许停在屏幕左/右边缘：取最近的一侧贴边，y 限制在屏内。
     * [preferRight] 非空时强制贴指定的一侧（旋转时用来保持旋转前的那一侧）。
     */
    private fun snapBallToEdge(preferRight: Boolean? = null) {
        val lp = ballLp ?: return
        val frame = screenRect()
        val dockRight = preferRight ?: (lp.x + ballSize / 2 >= frame.width() / 2)
        lp.x = dockX(frame.width(), dockRight)
        val minY = dp(4)
        val maxY = (frame.height() - ballSize - dp(4)).coerceAtLeast(minY)
        lp.y = lp.y.coerceIn(minY, maxY)
    }

    private fun clampBall() {
        val lp = ballLp ?: return
        val frame = screenRect()
        val beforeX = lp.x
        val beforeY = lp.y
        lp.x = lp.x.coerceIn(-ballSize / 4, frame.width() - ballSize * 3 / 4)
        lp.y = lp.y.coerceIn(0, frame.height() - ballSize)
        // 调试：只有真的被夹住时才打，能看到"还没到屏幕边就被挤回来"是不是球被夹了。
        if (lp.x != beforeX || lp.y != beforeY) {
            Debug.d(
                "FloatPick",
                "clampBall requested=($beforeX,$beforeY) clamped=(${lp.x},${lp.y})" +
                    " size=$ballSize screen=(${frame.width()}x${frame.height()})" +
                    " xRange=[${-ballSize / 4}..${frame.width() - ballSize * 3 / 4}]" +
                    " yRange=[0..${frame.height() - ballSize}]",
            )
        }
    }

    private fun saveBallPosition() {
        val lp = ballLp ?: return
        val frame = screenRect()
        val right = lp.x + ballSize / 2 >= frame.width() / 2
        val span = (frame.height() - ballSize).coerceAtLeast(1)
        val yRatio = (lp.y.toFloat() / span).coerceIn(0f, 1f)
        // commit() 同步落盘：覆盖安装/被系统杀进程时不会丢位置。
        Prefs.get(ctx).edit()
            .putBoolean(Prefs.BALL_SIDE_RIGHT, right)
            .putFloat(Prefs.BALL_Y_RATIO, yRatio)
            .commit()
    }

    /**
     * 轻点悬浮球：把这一下点击透传给球底下的元素。
     *
     * 走无障碍合成手势（dispatchGesture），对触摸驱动的自绘控件也有效。
     * 注入前把球窗口临时设为不可触摸，让合成点击能落到下层；注入后立刻恢复。
     * 恢复不依赖手势回调——回调丢失时用 [tapRestoreMs] 超时兜底，避免球永久卡住不可点。
     */
    private fun passTapThrough(x: Int, y: Int) {
        val v = ball ?: return
        val lp = ballLp ?: return
        val svc = PickAccessibilityService.get()
        if (svc == null) {
            toast("请先开启 “悬浮取词服务”")
            return
        }
        val token = ++tapThroughToken
        // 临时不可触摸：合成的点击才不会重新落到球上。
        lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        runCatching { overlayWm().updateViewLayout(v, lp) }
        val restore = Runnable {
            if (token < tapThroughToken) return@Runnable
            lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            runCatching { overlayWm().updateViewLayout(v, lp) }
        }
        // 等窗口标志生效后再注入手势，否则合成点击可能仍落在球上。
        handler.postDelayed({
            svc.tapAt(x, y) { handler.post(restore) }
        }, tapDispatchMs)
        // 兜底：无论回调是否到达，都必须在超时后恢复，否则球会变得不可点。
        handler.postDelayed(restore, tapRestoreMs)
    }

    private fun pickAtPoint(x: Int, y: Int) {
        Debug.d("FloatPick", "pickAtPoint ($x,$y) ball=(${ballLp?.x},${ballLp?.y}) size=$ballSize")
        val svc = PickAccessibilityService.get()
        if (svc == null) {
            toast("请先开启 “悬浮取词服务”")
            return
        }
        val token = ++pickRequestId
        val session = ++pickSessionId
        val ocrOn = ocrEnabled()
        // 无障碍有文本直接用；没有(如 QQ 群名自绘 View)就截图 OCR 兜底。
        svc.pickTextAtAsync(
            x, y,
            // 不在这里弹对话框：Android 14 以下整屏截图会把对话框一起拍进去。
            // 等 onShot / 最终结果回来（截图已完成）再拉起 Activity。
            onPending = {},
            onShot = { image ->
                handler.post {
                    if (token == pickRequestId) {
                        showPick(PickData(session, "", image = image, recognizing = true))
                    }
                }
            },
        ) { text, image, error ->
            handler.post {
                if (token != pickRequestId) return@post
                if (error != null) {
                    // 截图 / OCR 失败：把原因显示在卡片上，而不是给一张黑图。
                    showPick(PickData(session, text, image = image, error = error))
                } else if (text.isBlank() && image == null) {
                    dismissPick(session)
                    toast(
                        when {
                            ocrOn -> "未识别到文字"
                            ocrPrefEnabled() -> "未识别到文字（当前设备不支持 OCR）"
                            else -> "未识别到文字（OCR 兜底已关闭）"
                        },
                    )
                } else {
                    // OCR 场景同时带上裁剪图，卡片里可切换「文字/图片」。
                    showPick(PickData(session, text, image = image))
                }
            }
        }
    }

    private fun pickInRect(sel: Rect) {
        val svc = PickAccessibilityService.get()
        if (svc == null) {
            toast("请先开启 “悬浮取词服务”")
            return
        }
        val token = ++pickRequestId
        val session = ++pickSessionId
        val ocrOn = ocrEnabled()
        var pendingA11y = ""
        svc.pickRectAsync(
            sel,
            onPending = { a11y -> pendingA11y = a11y },
            onShot = { image ->
                handler.post {
                    if (token == pickRequestId) {
                        showPick(
                            PickData(session, pendingA11y, ocrText = "", image = image, recognizing = true),
                        )
                    }
                }
            },
        ) { a11y, ocr, image, error ->
            handler.post {
                if (token != pickRequestId) return@post
                // OCR 关闭时不要显示 OCR tab（此时 service 回的 ocr 恒为空）。
                val ocrText = if (ocrOn) ocr else null
                if (error != null) {
                    // 截图 / OCR 失败：把原因显示在卡片上，而不是给一张黑图。
                    showPick(PickData(session, a11y, ocrText, image, error))
                } else if (a11y.isBlank() && ocrText.isNullOrBlank() && image == null) {
                    dismissPick(session)
                    toast("框选区域内没识别到文字")
                } else {
                    showPick(PickData(session, a11y, ocrText, image))
                }
            }
        }
    }

    // ------------------------------------------------------------------ 定位光标 + 框选

    /**
     * Independent crosshair placement.
     *
     * 指针默认固定在悬浮球的左上（相对位置固定，球怎么动就平移跟着）。
     * 只有"指针自己"越过屏幕横向 50% / 纵向 90% 后，才开始一段连续过渡：
     * 用 smoothstep 在过渡区间内把偏移从 -offset 平滑推到 +offset（左上 -> 右下），
     * 所以越过阈值时不会瞬间跳变。判定只用指针位置，悬浮球不参与。
     *
     * 偏移量先硬编码，方便直接改数值测试（设置里的滑杆已移除）。
     */
    private fun aimPoint(lp: WindowManager.LayoutParams): IntArray {
        val frame = screenRect()
        val width = frame.width().coerceAtLeast(1)
        val height = frame.height().coerceAtLeast(1)
        val centerX = lp.x + ballSize / 2f
        val centerY = lp.y + ballSize / 2f

        // 指针相对球心的固定偏移（硬编码，方便测试）。
        val offset = dp(70).toFloat()

        // 水平：球心从屏幕 60% 到"球可移动的最右端"这段，水平偏移
        // -offset（球左侧）-> +ballSize/4（球右侧）平滑过渡。
        //
        // 结束值取 ballSize/4 而不是 +offset：球到最右时指针中心正好落到 width，
        // 不提前贴边、不浪费球剩下的横向行程；过渡拉长，避免这段过于灵敏。
        val centerXMax = width - ballSize / 4f
        val hStart = width * 0.6f
        val hRaw = ((centerX - hStart) / (centerXMax - hStart)).coerceIn(0f, 1f)
        val hSmooth = hRaw * hRaw * (3f - 2f * hRaw)
        val dxEnd = ballSize / 4f
        val dx = -offset + (offset + dxEnd) * hSmooth

        // 垂直：指针在球上方时，指针自身永远到不了屏幕 90%（球到不了那么低），
        // 所以用球底作为触发量：球底从屏幕 80% 到 100% 这段，垂直偏移
        // -offset（球上方）-> +ballSize/2（球下方）平滑过渡。
        //
        // 结束值取 ballSize/2 而不是 +offset：球到最底时指针中心正好落到 height，
        // 不提前撞底、不浪费球剩下的行程；区间放在底部 20% 内，让指针在 3/4 高度前保持远离手指。
        val ballBottom = lp.y + ballSize
        val vStart = height * 0.8f
        val vRaw = ((ballBottom - vStart) / (height - vStart)).coerceIn(0f, 1f)
        val vSmooth = vRaw * vRaw * (3f - 2f * vRaw)
        val dyEnd = ballSize / 2f
        val dy = -offset + (offset + dyEnd) * vSmooth

        val rawX = centerX + dx
        val rawY = centerY + dy
        val out = intArrayOf(
            rawX.roundToInt().coerceIn(0, width),
            rawY.roundToInt().coerceIn(0, height),
        )

        if (rawX.roundToInt() != lastAimLogRaw || rawY.roundToInt() != lastAimLogRawY ||
            out[0] != lastAimLogFinal || out[1] != lastAimLogFinalY
        ) {
            lastAimLogRaw = rawX.roundToInt()
            lastAimLogRawY = rawY.roundToInt()
            lastAimLogFinal = out[0]
            lastAimLogFinalY = out[1]
            Debug.d(
                "FloatPick",
                "aimPoint ball=(${lp.x},${lp.y}) size=$ballSize screen=(${width}x${height})" +
                    " offset=$offset center=($centerX,$centerY)" +
                    " hRaw=$hRaw vRaw=$vRaw dx=$dx dy=$dy raw=($rawX,$rawY) final=(${out[0]},${out[1]})",
            )
        }
        return out
    }

    /** 拖动球时跟随的准星，位置由 [aimPoint] 决定。 */
    private fun showAim(lp: WindowManager.LayoutParams) {
        val p = aimPoint(lp)
        showAimRaw(p[0], p[1], CrosshairView.COLOR_LOCATING)
    }

    /** 把跟随准星放到屏幕某点（画在全屏 overlay 里，不再单独开窗口）。 */
    private fun showAimRaw(cx: Int, cy: Int, color: Int) {
        Trace.beginSection("floatpick.showAim")
        try {
            ensureSelectOverlay()
            val v = aimView ?: return
            val size = dp(CrosshairView.SIZE_DP)
            v.color = color
            v.x = cx - size / 2f
            v.y = cy - size / 2f
            v.visibility = View.VISIBLE
        } finally {
            Trace.endSection()
        }
    }

    private fun pickAtAim() {
        val lp = ballLp ?: return
        val p = aimPoint(lp)
        Debug.d("FloatPick", "pickAtAim aim=(${p[0]},${p[1]}) ball=(${lp.x},${lp.y})")
        // 统一走 pickAtPoint：无障碍没文本时自动截图 OCR。
        pickAtPoint(p[0], p[1])
    }

    private fun hideAim() {
        aimView?.visibility = View.INVISIBLE
    }

    private fun showCrosshair(cx: Int, cy: Int, ready: Boolean) {
        ensureSelectOverlay()
        val v = anchorView ?: return
        val size = dp(CrosshairView.SIZE_DP)
        v.color = if (ready) CrosshairView.COLOR_READY else CrosshairView.COLOR_LOCATING
        v.x = cx - size / 2f
        v.y = cy - size / 2f
        v.visibility = View.VISIBLE
    }

    private fun setCrosshairReady(ready: Boolean) {
        anchorView?.color = if (ready) CrosshairView.COLOR_READY else CrosshairView.COLOR_LOCATING
    }

    private fun hideCrosshair() {
        anchorView?.visibility = View.INVISIBLE
    }

    /**
     * 拖动/按压时显示的"球"：画在全屏 overlay 上，真实悬浮球窗口隐藏且不动。
     * 只在手势进行中显示，一律 100% 不透明（不跟随设定的透明度）。
     */
    private fun showGhostBall(cx: Float, cy: Float) {
        ensureSelectOverlay()
        val v = ghostBall ?: return
        val half = ballSize / 2f
        v.x = cx - half
        v.y = cy - half
        v.alpha = 1f
        v.visibility = View.VISIBLE
    }

    private fun hideGhostBall() {
        ghostBall?.visibility = View.INVISIBLE
    }

    private fun ensureSelectOverlay() {
        if (selectOverlay != null) return
        val box = SelectOverlayView(ctx)
        val anchor = CrosshairView(ctx).apply { visibility = View.INVISIBLE }
        val aim = CrosshairView(ctx).apply { visibility = View.INVISIBLE }
        val ghost = ImageView(ctx).apply {
            setImageResource(R.drawable.ic_ball)
            visibility = View.INVISIBLE
        }
        val crossSize = dp(CrosshairView.SIZE_DP)
        val host = FrameLayout(ctx).apply {
            addView(box, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ))
            addView(anchor, FrameLayout.LayoutParams(crossSize, crossSize))
            addView(aim, FrameLayout.LayoutParams(crossSize, crossSize))
            addView(ghost, FrameLayout.LayoutParams(ballSize, ballSize))
        }
        val lp = overlayParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        selectOverlay = host
        selectOverlayLp = lp
        selectBox = box
        anchorView = anchor
        aimView = aim
        ghostBall = ghost
        runCatching { overlayWm().addView(host, lp) }
            .onFailure {
                Log.w("FloatPick", "selectOverlay addView failed", it)
                selectOverlay = null
                selectOverlayLp = null
                selectBox = null
                anchorView = null
                aimView = null
                ghostBall = null
            }
    }

    /** 全屏层只改矩形 + invalidate，不动窗口 —— 无拖影。 */
    private fun drawSelectBox(
        x1: Int,
        y1: Int,
        x2: Int,
        y2: Int,
        color: Int = CrosshairView.COLOR_READY,
    ) {
        Trace.beginSection("floatpick.drawBox")
        try {
            // 息屏/锁屏时这一层会被移除，这里兜底重新挂上，否则只剩十字没有黄框。
            ensureSelectOverlay()
            val r = rectFrom(x1, y1, x2, y2)
            if (Log.isLoggable("FloatPick", Log.DEBUG)) {
                Debug.d("FloatPick", "drawSelectBox p1=($x1,$y1) p2=($x2,$y2) rect=$r overlay=${selectOverlay != null}")
            }
            selectBox?.setColor(color)
            selectBox?.setRect(r)
        } finally {
            Trace.endSection()
        }
    }

    private fun hideSelectBox() {
        selectBox?.setRect(null)
    }

    private fun removeSelectBox() {
        selectOverlay?.let { runCatching { overlayWm().removeView(it) } }
        selectOverlay = null
        selectOverlayLp = null
        selectBox = null
        anchorView = null
        aimView = null
        ghostBall = null
    }

    /**
     * 截图前隐藏自家 overlay（悬浮球 / 准星 / 黄框 / ghost ball），等一帧 surface
     * 生效后再回调 [onReady]。
     *
     * Android 14 以下没有"按窗口截图"能力，只能整屏截图；不隐藏的话，
     * 我们画的黄框和十字会被一起拍进去。
     */
    fun hideForScreenshot(onReady: () -> Unit) {
        // 可能在截图回调线程（floatpick-shot）被调用：按窗口截图失败后回退整屏截图就是这条路径。
        // View 操作只能在主线程，所以统一 post 回主线程再执行，避免 CalledFromWrongThreadException。
        handler.post {
            ballVisibleBeforeShot = ball?.visibility == View.VISIBLE
            overlayVisibleBeforeShot = selectOverlay?.visibility == View.VISIBLE
            ball?.visibility = View.INVISIBLE
            selectOverlay?.visibility = View.INVISIBLE
            val v = selectOverlay ?: ball
            if (v == null || !v.isAttachedToWindow) {
                onReady()
                return@post
            }
            // postOnAnimation 在下一帧动画回调执行，再 post 一次确保 traversal 已完成、
            // INVISIBLE 已经提交给 SurfaceFlinger，这时截图才拿得到干净的画面。
            v.postOnAnimation { handler.post { onReady() } }
        }
    }

    /** 截图结束后恢复 overlay 原来的可见性（回调可能在后台线程，这里统一 post 回主线程）。 */
    fun restoreAfterScreenshot() {
        handler.post {
            if (ballVisibleBeforeShot) ball?.visibility = View.VISIBLE
            if (overlayVisibleBeforeShot) selectOverlay?.visibility = View.VISIBLE
        }
    }

    // ------------------------------------------------------------------ 剪贴板

    private fun ensureClipboardListener() {
        if (!clipListenerRegistered) {
            clipboard.addPrimaryClipChangedListener(clipListener)
            clipListenerRegistered = true
        }
    }

    private fun checkClipboardNow() {
        if (!Prefs.clipboardPopup(ctx)) return
        // 我们自己在弹窗里点了"复制"写进去的，不要再弹一次剪贴板。
        if (SystemClock.uptimeMillis() < suppressClipboardUntil) return
        // 有模块把本 App 加入白名单，直接读剪贴板即可，
        // 不再挂 1x1 焦点探测窗（那会抢焦点、折叠输入法）。
        val text = readClipboard()
        if (TextUtils.isEmpty(text)) return
        val t = text.trim()
        if (t.isEmpty()) return
        val now = SystemClock.uptimeMillis()
        if (t == lastClipText && now - lastClipShownAt < 1500L) return
        lastClipText = t
        lastClipShownAt = now
        showClipboardPopup(t)
    }

    private fun readClipboard(): String {
        return try {
            val clip = clipboard.getPrimaryClip() ?: return ""
            if (clip.itemCount == 0) return ""
            val item = clip.getItemAt(0)
            val text = item.text ?: item.htmlText
            text?.toString() ?: ""
        } catch (t: Throwable) {
            ""
        }
    }

    // ------------------------------------------------------------------ 文字卡片

    /**
     * 用一次哑数据把弹窗的 Compose 组合/类加载/文本排版跑一遍，然后隐藏。
     * 之后真正弹卡片时 composition 已是热的，避免首帧 VerifyClass + 冷组合的几百毫秒卡顿。
     */
    private fun prewarmPopup() {
        ensurePopupHost()
        val root = popup ?: return
        popupState.value = PopupData(
            id = -1L,
            text = "",
            autoHideSec = 0,
            clipboardHeightDp = 0,
        )
        if (!popupAttached) {
            val screen = screenRect()
            val lp = overlayParams(screen.width(), (screen.height() * 0.6f).toInt()).apply {
                gravity = Gravity.TOP or Gravity.START
                x = 0
                y = 0
                alpha = 0f
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                }
                flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            }
            popupLp = lp
            runCatching {
                wm.addView(root, lp)
                popupAttached = true
            }.onFailure { Log.w("FloatPick", "prewarm popup failed", it) }
        }
        handler.postDelayed({ hidePopup() }, 500L)
    }

    private fun ensurePopupHost() {
        if (popup != null) return
        val cv = ComposeView(ctx).apply {
            // Compose 会从 window root 往上找 lifecycle owner，必须设上。
            setViewTreeLifecycleOwner(overlayOwner)
            setViewTreeViewModelStoreOwner(overlayOwner)
            setViewTreeSavedStateRegistryOwner(overlayOwner)
            setContent {
                val data = popupState.value ?: return@setContent
                // 每次弹出时读一次功能按钮配置（popupId 变化会重新读取）。
                val actions = remember(data.id) { PopupActionConfig.load(ctx) }
                FloatPickTheme {
                    ClipboardCard(
                        popupId = data.id,
                        text = data.text,
                        autoHideSeconds = data.autoHideSec,
                        clipboardHeightDp = data.clipboardHeightDp,
                        // 点剪贴板小窗里的文字：打开取词 Activity（可滚动 / 选中 / 复制）。
                        onOpenText = { openPick(data.text) },
                        onSearch = { ctx.webSearch(data.text) },
                        onShare = { ctx.shareText(data.text) },
                        actions = actions,
                        onClose = { hidePopup() },
                    )
                }
            }
        }
        val root = FrameLayout(ctx).apply {
            setViewTreeLifecycleOwner(overlayOwner)
            setViewTreeViewModelStoreOwner(overlayOwner)
            setViewTreeSavedStateRegistryOwner(overlayOwner)
            addView(cv)
            // 复制栏只在倒计时期间接住卡片外的触摸并关闭；没开倒计时时窗口外触摸直接穿透。
            setOnTouchListener { _, ev ->
                val data = popupState.value ?: return@setOnTouchListener false
                if (ev.actionMasked != MotionEvent.ACTION_DOWN) return@setOnTouchListener false
                // 倒计时期间窗口铺满全屏，能走到根视图的触摸必然落在卡片外 → 直接关闭。
                if (data.autoHideSec > 0) {
                    hidePopup()
                    true
                } else {
                    false
                }
            }
        }
        popup = root
        popupCard = cv
    }

    /**
     * 剪贴板条：悬浮窗显示，不抢焦点、不打断输入法。
     * 取词结果走独立的 [PickActivity]。
     */
    private fun showClipboardPopup(text: String) {
        val autoHideSec = Prefs.clipboardAutoHideSec(ctx).coerceIn(0, 60)
        val clipboardHeightDp = Prefs.clipboardHeightDp(ctx).coerceIn(0, 24)

        ensurePopupHost()
        val root = popup ?: return
        val cv = popupCard ?: return

        // 没开倒计时时窗口只覆盖卡片本身，配合 FLAG_NOT_TOUCH_MODAL 让卡片外的触摸
        // 直接落到下面的 App / 输入法，复制过程中不会被打断；
        // 开了倒计时则窗口铺满全屏，卡片外的触摸用来立即关闭弹窗。
        val bottomInset = dp(16) // 底部留给 home 手势
        val screen = screenRect()
        val windowW = screen.width()
        val pad = dp(POPUP_SHADOW_PADDING_DP)
        val pct = Prefs.clipboardWidthPct(ctx).coerceIn(40, 100)
        // 直接按屏宽百分比：100% = 顶到屏幕两端（此时左右没有空间画阴影，越窄阴影越明显）。
        val cardW = (windowW * pct / 100).coerceIn(dp(200), windowW)
        val contentW = cardW + pad * 2
        // 让可见卡片(扣掉给阴影预留的 padding)顶到状态栏下沿。
        val cardTopY = maxOf(0, statusBarHeight() - pad)
        val catchOutside = autoHideSec > 0

        val cardLp = if (catchOutside) {
            FrameLayout.LayoutParams(contentW, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
                // 窗口铺满全屏，用边距把卡片摆回原来贴顶居中的位置。
                leftMargin = (windowW - contentW) / 2
                topMargin = cardTopY
            }
        } else {
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        // 复制栏不抢焦点（否则正在输入的输入法会被折叠）。
        root.isFocusable = false
        root.isFocusableInTouchMode = false
        cv.layoutParams = cardLp

        val lp = overlayParams(
            if (catchOutside) windowW else contentW,
            if (catchOutside) screen.height() - bottomInset else FrameLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (catchOutside) 0 else (windowW - contentW) / 2
            y = if (catchOutside) 0 else cardTopY
            // 弹窗用普通应用 overlay，且不盖手势条 → 边缘返回手势仍然归系统。
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            }
            // 保留 overlayParams 里的 FLAG_NOT_FOCUSABLE：
            // 复制栏不成为焦点窗口，输入法键盘不会被折叠。
            // 保留 FLAG_NOT_TOUCH_MODAL：没开倒计时时卡片外的触摸落到下面的 App / 输入法。
        }
        popupLp = lp
        // 更新内容状态（复用 composition，只重组变化的部分）。
        popupId += 1
        popupState.value = PopupData(popupId, text, autoHideSec, clipboardHeightDp)
        runCatching {
            // 弹窗必须用普通服务的 WindowManager 挂（应用 overlay 层），
            // 用无障碍 WM 会落到无障碍图层、盖住系统返回手势。
            if (popupAttached) {
                wm.updateViewLayout(root, lp)
            } else {
                wm.addView(root, lp)
                popupAttached = true
            }
            root.visibility = View.VISIBLE
        }.onFailure {
            Log.w("FloatPick", "showClipboardPopup failed", it)
        }
    }

    // ------------------------------------------------------------------ 取词 Activity

    /** 无障碍直接取到文本：立刻开取词 Activity。 */
    private fun showTextPick(text: String) {
        // 作废进行中的截图 / OCR，避免旧结果回来盖掉这一次。
        pickRequestId++
        showPick(PickData(++pickSessionId, text))
    }

    /** 点剪贴板条展开成完整取词卡片。 */
    private fun openPick(text: String) {
        hidePopup()
        showTextPick(text)
    }

    /**
     * 把结果交给 [PickActivity]。首次数据到来时拉起 Activity，
     * 之后的结果（截图 / OCR 完成）只更新内容，不重复启动。
     *
     * 注意：只在拿到截图或最终结果后才调用，必须等截图完成再显示对话框 ——
     * Android 14 以下是整屏截图，提前弹出的对话框会被拍进自己截的图里。
     */
    private fun showPick(data: PickData) {
        PickPopupState.data.value = data
        if (pickActivitySession == data.sessionId) return
        val launched = runCatching {
            ctx.startActivity(
                Intent(ctx, PickActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            true
        }.getOrDefault(false)
        if (launched) {
            pickActivitySession = data.sessionId
        } else {
            toast("无法打开取词窗口")
        }
    }

    /** 用户关掉取词 Activity：作废进行中的截图 / OCR。 */
    fun dismissPick(sessionId: Long) {
        if (PickPopupState.data.value?.sessionId != sessionId) return
        pickRequestId++
        PickPopupState.data.value = null
        pickActivitySession = -1L
    }

    /** 取词 Activity 在前台：收起悬浮球，免得它盖在对话框上（overlay 层级永远在 Activity 之上）。 */
    fun hideBallForPick() = hideBall()

    /** 取词 Activity 关掉后按原位置挂回悬浮球。 */
    fun restoreBallAfterPick() = ensureBall()

    /** 取词卡片里复制了文字：按设置决定要不要再弹剪贴板条。 */
    fun noteOwnClipboardCopy(text: String) {
        if (Prefs.pickCopyShowClipboard(ctx)) return
        suppressClipboardUntil = SystemClock.uptimeMillis() + 2500L
        lastClipText = text
        lastClipShownAt = SystemClock.uptimeMillis()
    }

    /** 取词卡片里复制了图片：别让剪贴板监听再弹一次文字卡片。 */
    fun noteOwnClipboardImageCopy() {
        suppressClipboardUntil = SystemClock.uptimeMillis() + 2500L
    }

    /** 用户开关是否打开（不代表当前硬件支持）。 */
    private fun ocrPrefEnabled(): Boolean = Prefs.ocrEnabled(ctx)

    /**
     * OCR 兜底是否真正可用：开关打开 **且** 硬件在支持列表里。
     * 硬件不支持时即便开关开着也要降级，避免加载引擎把进程搞崩。
     */
    private fun ocrEnabled(): Boolean = ocrPrefEnabled() && OcrHardware.isSupported()

    private fun hidePopup() {
        val root = popup ?: return
        root.visibility = View.GONE
        root.clearFocus()
        val lp = popupLp ?: return
        // 隐藏时保持窗口挂着（composition 不销毁），只是不可见 + 不接触摸/焦点。
        lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        runCatching { wm.updateViewLayout(root, lp) }
    }

    /** 服务断开时真正移除弹窗窗口，并让还开着的取词 Activity 退出。 */
    private fun destroyPopup() {
        popupState.value = null
        PickPopupState.data.value = null
        pickActivitySession = -1L
        popup?.let { runCatching { wm.removeView(it) } }
        popup = null
        popupLp = null
        popupCard = null
        popupAttached = false
    }

    // ------------------------------------------------------------------ 工具

    /** 取词服务在线时优先用它的 WindowManager，这样能挂 TYPE_ACCESSIBILITY_OVERLAY(2032)。 */
    private fun overlayWm(): WindowManager = overlayWmRef ?: wm

    private fun overlayParams(width: Int, height: Int): WindowManager.LayoutParams {
        // 直接使用无障碍 overlay；不可用时给出明确错误，不回退到普通应用悬浮窗。
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1)
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val lp = WindowManager.LayoutParams(
            width, height, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                    or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // 关键：默认 overlay 会"贴合系统栏"，MATCH_PARENT 会被缩到状态栏以下，
            // 导致全屏层的 canvas(0,0) 不等于屏幕(0,0)。设为 0 后才是真正铺满整屏。
            lp.fitInsetsTypes = 0
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        return lp
    }

    /** 状态栏高度(px)。overlay 用 fitInsetsTypes=0 铺满整屏，y=0 即物理屏顶。 */
    private fun statusBarHeight(): Int {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val top = wm.currentWindowMetrics.windowInsets
                    .getInsets(android.view.WindowInsets.Type.statusBars()).top
                if (top > 0) top else statusBarHeightFromRes()
            } else {
                statusBarHeightFromRes()
            }
        } catch (t: Throwable) {
            statusBarHeightFromRes()
        }
    }

    private fun statusBarHeightFromRes(): Int {
        val resId = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resId > 0) resources.getDimensionPixelSize(resId) else dp(24)
    }

    private fun screenRect(): Rect {
        cachedScreenRect?.let { return it }
        val r = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Rect(wm.currentWindowMetrics.bounds)
            } else {
                Rect(0, 0, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
            }
        } catch (t: Throwable) {
            Rect(0, 0, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        }
        cachedScreenRect = r
        return r
    }

    private fun dp(v: Int): Int = Math.round(v * resources.displayMetrics.density)

    private fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()

    private fun rectFrom(x1: Int, y1: Int, x2: Int, y2: Int) =
        Rect(minOf(x1, x2), minOf(y1, y2), maxOf(x1, x2), maxOf(y1, y2))
}
