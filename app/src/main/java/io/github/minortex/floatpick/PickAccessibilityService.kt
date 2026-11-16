package io.github.minortex.floatpick

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Trace
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import android.text.TextUtils
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import io.github.minortex.floatpick.ocr.OcrEngine
import io.github.minortex.floatpick.ocr.OcrHardware
import io.github.minortex.floatpick.ocr.QnnOcrEngine

/**
 * 悬浮取词的无障碍层。
 *
 * 关键点：**不**在拖动时遍历无障碍树，而是把屏幕上的
 * 文本矩形预先收集成一个列表缓存起来；拖动时只在这个列表里做坐标命中
 * （纯本地运算，几千个矩形也很快），这样拖动才不会掉帧。
 */
class PickAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())

    // 树遍历很重，放到后台线程，避免拖悬浮球时主线程被卡住（表现为旧帧/卡顿）。
    private val bgThread = HandlerThread("floatpick-a11y").apply { start() }
    private val bg = Handler(bgThread.looper)

    /**
     * 截屏回调的执行器。之前用 mainExecutor，导致「硬件位图读回 + 裁剪 + PNG 编码 + 喂给 OCR」
     * 全跑在主线程上（实测单次 Bitmap.compress 高达 300ms）→ 框选松手后卡一下。
     * 放到独立后台线程处理。
     */
    private val shotExecutor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "floatpick-shot")
    }

    /** 悬浮球 / 弹窗 / 剪贴板监听的宿主（借无障碍服务保活，不需要前台服务通知）。 */
    private var overlay: OverlayController? = null

    /**
     * 当前缓存的不可变快照：文本节点 / 无文本矩形节点 + 各自的网格索引。
     * 整块替换，保证读到的一定是自洽的一组。
     */
    @Volatile
    private var snap = Snapshot(emptyList(), emptyList(), TextGrid(), TextGrid())

    /** 网格查询去重用的自增标记（只在主线程查询时使用）。 */
    private var queryStamp = 0

    /** 复用的查询区域，避免每次命中都 new Rect。 */
    private val queryRect = Rect()

    /**
     * 最近一次"需要取词"的时间（轻点/拖动开始时刷新）。
     * 无障碍事件只有在这个时间窗内才触发重建 —— 空闲时不再反复遍历整棵树。
     */
    private var lastDemandAt = 0L

    /**
     * OCR 引擎。惰性创建；一旦创建失败就永久标记不可用，不再重试 ——
     * 反复初始化既慢，又可能触发 native 崩溃。引擎只在真正要跑识别时才创建。
     */
    private var ocrEngine: OcrEngine? = null
    private var ocrInitFailed = false

    private fun ocrOrNull(): OcrEngine? {
        ocrEngine?.let { return it }
        if (ocrInitFailed) return null
        return runCatching { QnnOcrEngine(this) }
            .onFailure {
                ocrInitFailed = true
                Log.w(TAG, "QNN OCR init failed; disabled for this session", it)
            }
            .getOrNull()
            ?.also { ocrEngine = it }
    }

    private val refreshRunnable = Runnable { rebuildCache() }

    class TextNode(
        val text: String,
        val rect: Rect,
        val fromText: Boolean,
        val depth: Int,
    ) {
        /** 网格查询去重标记；只在主线程查询时修改。 */
        var stamp: Int = 0
    }

    private class Snapshot(
        val texts: List<TextNode>,
        val rects: List<TextNode>,
        val textGrid: TextGrid,
        val rectGrid: TextGrid,
    )

    /**
     * 均匀网格索引：把节点按外框登记进 128px 的格子。
     * 命中 / 取词只扫相关格子，避免拖动时每次都对整份节点列表线性扫描。
     * 只被主线程查询，故用可变的 stamp 对「跨多格」的节点做去重。
     */
    private class TextGrid(private val cell: Int = 128) {
        private val buckets = HashMap<Long, ArrayList<TextNode>>()
        private val spanning = ArrayList<TextNode>()  // 跨格太多的超大节点，退化为线性扫描

        fun build(nodes: List<TextNode>) {
            buckets.clear()
            spanning.clear()
            for (n in nodes) insert(n)
        }

        private fun insert(n: TextNode) {
            val r = n.rect
            val x0 = Math.floorDiv(r.left, cell)
            val x1 = Math.floorDiv(r.right, cell)
            val y0 = Math.floorDiv(r.top, cell)
            val y1 = Math.floorDiv(r.bottom, cell)
            val span = (x1 - x0 + 1).toLong() * (y1 - y0 + 1)
            if (span > 64) {
                spanning.add(n)
                return
            }
            for (cx in x0..x1) {
                for (cy in y0..y1) {
                    buckets.getOrPut(key(cx, cy)) { ArrayList(4) }.add(n)
                }
            }
        }

        /** 遍历与 region 相交格子里的所有节点（含超大节点），每个节点只回调一次。 */
        fun forEachIn(region: Rect, stamp: Int, visit: (TextNode) -> Unit) {
            for (n in spanning) {
                if (n.stamp != stamp) {
                    n.stamp = stamp
                    visit(n)
                }
            }
            val x0 = Math.floorDiv(region.left, cell)
            val x1 = Math.floorDiv(region.right, cell)
            val y0 = Math.floorDiv(region.top, cell)
            val y1 = Math.floorDiv(region.bottom, cell)
            for (cx in x0..x1) {
                for (cy in y0..y1) {
                    val b = buckets[key(cx, cy)] ?: continue
                    for (n in b) {
                        if (n.stamp != stamp) {
                            n.stamp = stamp
                            visit(n)
                        }
                    }
                }
            }
        }

        private fun key(cx: Int, cy: Int): Long =
            (cx.toLong() shl 32) xor (cy.toLong() and 0xffffffffL)
    }

    class NodeHit(val text: String, val bounds: Rect?)

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        serviceInfo?.let { info ->
            info.flags = info.flags or
                    AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                    AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
            info.eventTypes = AccessibilityEvent.TYPE_VIEW_CLICKED or
                    AccessibilityEvent.TYPE_VIEW_LONG_CLICKED or
                    AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED or
                    AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or
                    AccessibilityEvent.TYPE_WINDOWS_CHANGED or
                    AccessibilityEvent.TYPE_VIEW_SCROLLED
            info.notificationTimeout = 80
            serviceInfo = info
        }
        lastDemandAt = android.os.SystemClock.uptimeMillis()
        bg.post(refreshRunnable)
        // 无障碍刚打开：挂上悬浮球（借无障碍服务保活，不需要前台服务通知）。
        overlay?.detach()
        overlay = OverlayController(this).also { it.attach() }
    }

    override fun onDestroy() {
        handler.removeCallbacks(refreshRunnable)
        bg.removeCallbacks(refreshRunnable)
        bgThread.quitSafely()
        shotExecutor.shutdownNow()
        ocrEngine?.let { runCatching { it.close() } }
        ocrEngine = null
        // 无障碍关掉：拆掉所有悬浮窗。
        overlay?.detach()
        overlay = null
        instance = null
        super.onDestroy()
    }

    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED, AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> {
                val text = event.text?.firstOrNull()
                if (looksLikeCopy(text)) {
                    overlay?.checkClipboardSoon(250L)
                }
            }
        }
        // 我们自己的悬浮窗（球 / 准星 / 框选层 / 弹窗）在拖动时会不断产生
        // TYPE_WINDOWS_CHANGED / TYPE_WINDOW_CONTENT_CHANGED，若照单全收，后台会
        // 反复遍历整棵无障碍树、和拖动抢 CPU。这里直接忽略自家事件。
        if (event.packageName == packageName) return
        // 只有"最近交互过"才重建：空闲刷屏/动画时不再反复遍历整棵无障碍树。
        if (android.os.SystemClock.uptimeMillis() - lastDemandAt > DEMAND_WINDOW_MS) return
        // 事件驱动地重建缓存（去抖，后台线程），不放在拖动路径上。
        bg.removeCallbacks(refreshRunnable)
        bg.postDelayed(refreshRunnable, 150L)
    }

    private fun looksLikeCopy(text: CharSequence?): Boolean {
        val s = text?.toString()?.trim()?.lowercase() ?: return false
        return s == "复制" || s == "拷贝" || s == "copy" || s == "复制文字"
    }

    /** 立刻刷新缓存（例如拖动开始前调用）。 */
    fun requestRefresh() {
        lastDemandAt = android.os.SystemClock.uptimeMillis()
        bg.removeCallbacks(refreshRunnable)
        bg.post(refreshRunnable)
    }

    // ------------------------------------------------------------------ 取词 Activity 的桥

    /** 取词 Activity 在前台：收起悬浮球（overlay 层级永远在 Activity 之上）。 */
    fun hideBallForPick() {
        overlay?.hideBallForPick()
    }

    /** 取词 Activity 关掉后挂回悬浮球。 */
    fun restoreBallAfterPick() {
        overlay?.restoreBallAfterPick()
    }

    /** 用户关掉取词 Activity：作废进行中的截图 / OCR。 */
    fun dismissPick(sessionId: Long) {
        overlay?.dismissPick(sessionId)
    }

    /** 取词卡片复制了文字：按设置决定要不要再弹剪贴板条。 */
    fun noteOwnClipboardCopy(text: String) {
        overlay?.noteOwnClipboardCopy(text)
    }

    /** 取词卡片复制了图片：别让剪贴板监听再弹一次文字卡片。 */
    fun noteOwnClipboardImageCopy() {
        overlay?.noteOwnClipboardImageCopy()
    }

    // ------------------------------------------------------------------ 缓存

    private fun rebuildCache() {
        Trace.beginSection("floatpick.rebuildCache")
        try {
        // 按上一份快照的大小预分配，减少反复扩容带来的分配/拷贝。
        val prev = snap
        val out = ArrayList<TextNode>(maxOf(64, prev.texts.size + 32))
        val rects = ArrayList<TextNode>(maxOf(32, prev.rects.size + 16))
        // 节点预算：getChild 是逐节点 binder IPC，树很大时一次遍历能到上百毫秒。
        // 到上限就停，宁可漏掉极深的内容，也不要拖着一个后台线程狂跑。
        val budget = intArrayOf(MAX_NODES)
        try {
            val ws = windows ?: return
            ws.forEach { w ->
                val root = w?.root ?: return@forEach
                // 跳过自家 overlay（全屏框选层 / 悬浮球 / 弹窗）：它们会被当成普通节点
                // 收进缓存，既浪费遍历，又可能让取词命中到我们自己的控件。
                // 但自家 Activity（设置页）要保留，否则在本应用界面里拖动悬浮球
                // 只会画十字、不出黄框（缓存为空 -> nodeAt 返回 null）。
                if (root.packageName == packageName &&
                    w.type != AccessibilityWindowInfo.TYPE_APPLICATION
                ) {
                    return@forEach
                }
                collect(root, 0, out, rects, budget)
            }
        } catch (_: Throwable) {
        }
        snap = Snapshot(
            out,
            rects,
            TextGrid().apply { build(out) },
            TextGrid().apply { build(rects) },
        )
        } finally {
            Trace.endSection()
        }
    }

    private fun collect(
        node: AccessibilityNodeInfo?,
        depth: Int,
        out: MutableList<TextNode>,
        rects: MutableList<TextNode>,
        budget: IntArray,
    ) {
        node ?: return
        if (budget[0] <= 0) return
        budget[0]--
        try {
            if (node.isVisibleToUser) {
                val r = Rect()
                node.getBoundsInScreen(r)
                if (r.width() > 0 && r.height() > 0) {
                    val text = node.text?.toString()
                    val desc = node.contentDescription?.toString()
                    val pick = if (!text.isNullOrEmpty()) text else desc
                    if (!pick.isNullOrEmpty()) {
                        out.add(TextNode(pick, r, !text.isNullOrEmpty(), depth))
                    } else if (node.childCount == 0 && r.width() > 4 && r.height() > 4) {
                        rects.add(TextNode("", r, false, depth))
                    }
                }
            }
            for (i in 0 until node.childCount) {
                if (budget[0] <= 0) break
                val c = node.getChild(i) ?: continue
                collect(c, depth + 1, out, rects, budget)
            }
        } catch (_: Throwable) {
        }
    }

    private fun area(n: TextNode): Long = n.rect.width().toLong() * n.rect.height().toLong()

    /** 命中优先级：真文本优先，其次越深越优先，同深度取面积小的。 */
    private fun prefer(a: TextNode, b: TextNode?): Boolean {
        if (b == null) return true
        return when {
            a.fromText && !b.fromText -> true
            !a.fromText && b.fromText -> false
            a.depth != b.depth -> a.depth > b.depth
            else -> area(a) < area(b)
        }
    }

    /** 本地命中：真文本优先，其次越深越优先，同深度取面积小的。 */
    private fun bestAt(x: Int, y: Int): TextNode? {
        val grid = snap.textGrid
        val stamp = ++queryStamp
        queryRect.set(x, y, x, y)
        var best: TextNode? = null
        grid.forEachIn(queryRect, stamp) { n ->
            if (n.rect.contains(x, y) && prefer(n, best)) best = n
        }
        return best
    }

    /** 命中的那个文本节点（整段文本 + 外框），用于“停下来自动选中一条”。 */
    fun nodeAt(x: Int, y: Int): NodeHit? {
        Trace.beginSection("floatpick.nodeAt")
        try {
        val result = run {
            bestAt(x, y)?.let {
                val text = it.text.trim()
                if (text.isNotEmpty()) return@run NodeHit(text, it.rect)
            }
            rectAt(x, y)?.let { NodeHit("", it.rect) }
        }
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Debug.d(TAG, "nodeAt ($x,$y) text='${result?.text}' bounds=${result?.bounds}")
        }
        return result
        } finally {
            Trace.endSection()
        }
    }

    /** 无文本控件命中：越深、越小越优先。 */
    private fun rectAt(x: Int, y: Int): TextNode? {
        val grid = snap.rectGrid
        val stamp = ++queryStamp
        queryRect.set(x, y, x, y)
        var best: TextNode? = null
        grid.forEachIn(queryRect, stamp) { n ->
            if (!n.rect.contains(x, y)) return@forEachIn
            val b = best
            if (b == null || n.depth > b.depth || (n.depth == b.depth && area(n) < area(b))) {
                best = n
            }
        }
        return best
    }

    /** 取一个矩形范围内的文字（用缓存列表，本地运算）。 */
    fun pickTextInRect(sel: Rect?): String {
        Trace.beginSection("floatpick.pickTextInRect")
        try {
        if (sel == null || sel.width() < 2 || sel.height() < 2) return ""
        val hits = ArrayList<TextNode>()
        val grid = snap.textGrid
        val stamp = ++queryStamp
        grid.forEachIn(sel, stamp) { n ->
            if (Rect.intersects(n.rect, sel) && !TextUtils.isEmpty(n.text)) hits.add(n)
        }
        if (hits.isEmpty()) return ""
        // 去掉"包含别的命中节点"的容器节点，只留最具体的。
        val leaves = ArrayList<TextNode>()
        for (a in hits) {
            var isContainer = false
            for (b in hits) {
                if (a === b) continue
                if (a.rect.contains(b.rect) && area(b) < area(a)) {
                    isContainer = true
                    break
                }
            }
            if (!isContainer) leaves.add(a)
        }
        val use = if (leaves.isEmpty()) hits else leaves
        use.sortWith(Comparator { a, b ->
            val dy = a.rect.top - b.rect.top
            if (kotlin.math.abs(dy) > a.rect.height().coerceAtLeast(8) / 2) dy else a.rect.left - b.rect.left
        })
        val sb = StringBuilder()
        var last = ""
        use.forEach { n ->
            val sliced = sliceByRect(n.text, n.rect, sel, n.fromText)
            val t = sliced.trim()
            if (t.isNotEmpty() && t != last) {
                last = t
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(t)
            }
        }
        return sb.toString()
        } finally {
            Trace.endSection()
        }
    }

    /** 按矩形和节点宽度的比例，估算节点文字被框住的部分。 */
    private fun sliceByRect(text: String, node: Rect, sel: Rect, fromText: Boolean): String {
        if (!fromText) return text
        if (sel.contains(node)) return text
        val len = text.length
        if (len == 0) return ""
        val w = maxOf(1, node.width()).toFloat()
        val left = maxOf(node.left, sel.left)
        val right = minOf(node.right, sel.right)
        var start = kotlin.math.floor((left - node.left) / w * len).toInt()
        var end = kotlin.math.ceil((right - node.left) / w * len).toInt()
        start = start.coerceIn(0, len - 1)
        end = end.coerceIn(start + 1, len)
        return text.substring(start, end)
    }

    /**
     * 取一个屏幕坐标下的词。命中点取不到时，在附近找最近的节点兜底。
     *
     * 旧实现按两圈（半径 r、2r）逐像素采样，每个采样点都调用一次 pickExact，
     * 而 pickExact 会全表扫描节点列表 —— 一圈 r 就有约 8r 次全表扫描，
     * 在 400+ 节点时是几十万次 rect 判断，且跑在主线程上（点悬浮球会掉帧）。
     * 现在借助网格索引只扫附近格子，取「点到矩形」切比雪夫距离最小的节点。
     */
    fun pickTextAt(x: Int, y: Int): String {
        Trace.beginSection("floatpick.pickTextAt")
        try {
        pickExact(x, y).let { if (it.isNotEmpty()) return it }
        val r = maxOf(8, (10 * resources.displayMetrics.density).toInt())
        val maxD = r * 2
        val grid = snap.textGrid
        val stamp = ++queryStamp
        queryRect.set(x - maxD, y - maxD, x + maxD, y + maxD)
        var best: TextNode? = null
        var bestD = Int.MAX_VALUE
        grid.forEachIn(queryRect, stamp) { n ->
            val dx = when {
                x < n.rect.left -> n.rect.left - x
                x > n.rect.right -> x - n.rect.right
                else -> 0
            }
            val dy = when {
                y < n.rect.top -> n.rect.top - y
                y > n.rect.bottom -> y - n.rect.bottom
                else -> 0
            }
            val d = maxOf(dx, dy)
            if (d <= maxD && (d < bestD || (d == bestD && prefer(n, best)))) {
                best = n
                bestD = d
            }
        }
        val n = best ?: return ""
        if (TextUtils.isEmpty(n.text)) return ""
        if (!n.fromText) return n.text.trim()
        val cx = x.coerceIn(n.rect.left, n.rect.right)
        val relX = (cx - n.rect.left).toFloat().coerceIn(0f, n.rect.width().toFloat())
        return wordAt(n.text, relX, maxOf(1f, n.rect.width().toFloat())).trim()
        } finally {
            Trace.endSection()
        }
    }

    /**
     * 异步取词：无障碍文本优先；取不到就用截屏 OCR 兜底。
     * OCR 分支会同时把裁剪图带回来，UI 可以「文字/图片」切换。
     *
     * 需要走 OCR 时会先回调 [onPending]，让 UI 立刻弹出「识别中」占位卡片，
     * 而不是让用户盯着屏幕等 OCR 完成；识别结果再通过 [onResult] 原地更新。
     */
    fun pickTextAtAsync(
        x: Int,
        y: Int,
        onPending: () -> Unit,
        onShot: (Bitmap) -> Unit,
        onResult: (String, Bitmap?, String?) -> Unit,
    ) {
        val sync = pickTextAt(x, y)
        Debug.d(TAG, "pickTextAtAsync ($x,$y) a11y=$sync")
        if (sync.isNotEmpty()) {
            onResult(sync, null, null)
            return
        }
        // 无障碍取不到文字 -> 截图。OCR 关闭时只把裁剪图回给 UI（图片栏），不做识别。
        val doOcr = ocrEnabled()
        // 只有真跑 OCR 才弹「识别中」占位（OCR 慢）；纯截图很快，不占位。
        if (doOcr) onPending()
        val hit = nodeAt(x, y)
        // 严格用命中的控件框，不加 padding —— 保证截图就是你按住时框住的矩形。
        val region = hit?.bounds?.let { Rect(it) }
            ?: Rect(x - dp(200), y - dp(90), x + dp(200), y + dp(90))
        Debug.d(TAG, "shot region=$region node=${hit?.bounds} doOcr=$doOcr")
        ocrRegion(region, x, y, false, doOcr, onShot, onResult)
    }

    /**
     * 框选：同时给出「无障碍节点文字 / OCR 文字 / 裁剪图」，
     * 供卡片做三个 tab 切换。
     *
     * 无障碍文字先通过 [onPending] 带出去，UI 立刻弹卡片（文字 tab 先显示 a11y 结果，
     * OCR tab 显示「识别中」），OCR 完成后再用 [onResult] 原地更新。
     */
    fun pickRectAsync(
        sel: Rect,
        onPending: (String) -> Unit,
        onShot: (Bitmap) -> Unit,
        onResult: (String, String, Bitmap?, String?) -> Unit,
    ) {
        val a11y = pickTextInRect(sel)
        Debug.d(TAG, "pickRectAsync $sel a11y='$a11y'")
        // 无论是否 OCR，都要截图（图片栏）。OCR 关闭时跳过识别，只回无障碍文字 + 图片。
        val doOcr = ocrEnabled()
        if (doOcr) onPending(a11y)
        ocrRegion(sel, sel.centerX(), sel.centerY(), true, doOcr, onShot) { ocrText, bmp, err ->
            onResult(a11y, ocrText, bmp, err)
        }
    }

    /**
     * 轻点悬浮球时，在 [x],[y] 注入一次合成点击（tap），把这一下透传给下面的 App。
     *
     * 用合成手势而不是节点点击：节点点击只对"声明自己可点击"的无障碍节点有效，
     * 对触摸驱动的自绘控件（抽屉字母定位栏、地图、游戏等）无效。合成手势走输入系统，
     * 与真实手指无差别。
     *
     * 调用方（OverlayController）必须先把球窗口设为不可触摸，否则注入的触摸会重新落到球上。
     * [onDone] 在手势结束/取消/立即失败时都会回调一次，用于恢复球的触摸属性。
     */
    fun tapAt(x: Int, y: Int, onDone: () -> Unit): Boolean {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, TAP_MS))
            .build()
        val cb = object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) = onDone()
            override fun onCancelled(gestureDescription: GestureDescription?) = onDone()
        }
        return try {
            dispatchGesture(gesture, cb, null).also {
                if (!it) onDone()
            }
        } catch (_: Throwable) {
            onDone()
            false
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    /**
     * OCR 兜底是否可用：开关打开 **且** 硬件在支持列表里。
     * 硬件不支持时即便用户开了开关也不加载引擎，直接降级为「截图 + 无障碍文字」。
     */
    private fun ocrEnabled(): Boolean =
        Prefs.ocrEnabled(this) && OcrHardware.isSupported()

    private fun ocrRegion(
        region: Rect,
        x: Int,
        y: Int,
        full: Boolean,
        doOcr: Boolean,
        onShot: (Bitmap) -> Unit,
        onResult: (String, Bitmap?, String?) -> Unit,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Debug.d(TAG, "screenshot skip: sdk<30")
            onResult("", null, "系统版本过低，无法截图识别")
            return
        }
        // Android 14+：优先只截"目标 App 窗口"，不会把我们的 overlay(球/准星/弹窗)截进去。
        val win = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) appWindowAt(x, y) else null
        Debug.d(TAG, "ocrRegion win=${win?.id} type=${win?.type}")
        if (win != null) {
            runCatching {
                takeScreenshotOfWindow(
                    win.id,
                    shotExecutor,
                    shotCallback(region, x, y, win, full, doOcr, onShot, onResult),
                )
            }.onFailure {
                Log.w(TAG, "takeScreenshotOfWindow threw: ${it.message}")
                onResult("", null, "截图调用失败：${it.message}")
            }
        } else {
            // 只能整屏截图（Android < 14，或找不到目标窗口）：
            // 先把自己的 overlay 藏起来，否则黄框 / 十字会被拍进图里。
            takeFullScreenshot(region, x, y, full, doOcr, onShot, onResult)
        }
    }

    /**
     * 整屏截图。截图前隐藏自家 overlay（球 / 准星 / 黄框），截完在回调里恢复。
     * 这是 Android 14 以下唯一的兜底路径。
     */
    private fun takeFullScreenshot(
        region: Rect,
        x: Int,
        y: Int,
        full: Boolean,
        doOcr: Boolean,
        onShot: (Bitmap) -> Unit,
        onResult: (String, Bitmap?, String?) -> Unit,
    ) {
        val shoot: () -> Unit = {
            runCatching {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    shotExecutor,
                    shotCallback(region, x, y, null, full, doOcr, onShot, onResult),
                )
            }.onFailure {
                overlay?.restoreAfterScreenshot()
                Log.w(TAG, "takeScreenshot threw: ${it.message}")
                onResult("", null, "整屏截图失败：${it.message}")
            }
            Unit
        }
        val ov = overlay
        if (ov == null) shoot() else ov.hideForScreenshot(shoot)
    }

    private fun shotCallback(
        region: Rect,
        x: Int,
        y: Int,
        win: AccessibilityWindowInfo?,
        full: Boolean,
        doOcr: Boolean,
        onShot: (Bitmap) -> Unit,
        onResult: (String, Bitmap?, String?) -> Unit,
    ): TakeScreenshotCallback = object : TakeScreenshotCallback {
        override fun onSuccess(result: ScreenshotResult) {
            // 整屏截图（win == null）结束后恢复被隐藏的 overlay。
            if (win == null) overlay?.restoreAfterScreenshot()
            val hw = result.hardwareBuffer
            val bmp = Bitmap.wrapHardwareBuffer(hw, result.colorSpace)
            hw.close()
            if (bmp == null) {
                onResult("", null, "截图数据无效")
                return
            }
            val soft = if (bmp.config == Bitmap.Config.HARDWARE) {
                bmp.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                bmp
            }
            val originX: Int
            val originY: Int
            val spanW: Int
            val spanH: Int
            if (win != null) {
                val wb = Rect()
                win.getBoundsInScreen(wb)
                originX = wb.left
                originY = wb.top
                spanW = wb.width()
                spanH = wb.height()
            } else {
                originX = 0
                originY = 0
                val d = displayBounds()
                spanW = d[0]
                spanH = d[1]
            }
            handleShot(soft, region, originX, originY, spanW, spanH, x, y, full, doOcr, onShot, onResult)
        }

        override fun onFailure(errorCode: Int) {
            val reason = shotErrorReason(errorCode)
            Log.w(TAG, "takeScreenshot failed: code=$errorCode win=${win?.id} -> $reason")
            // 安全窗口（FLAG_SECURE）连整屏截图都是黑图，回退没意义，直接把原因回给 UI。
            if (win != null && errorCode != ERROR_TAKE_SCREENSHOT_SECURE_WINDOW) {
                // 窗口截图失败 -> 退回整屏截图（takeFullScreenshot 会先藏 overlay）。
                takeFullScreenshot(region, x, y, full, doOcr, onShot, onResult)
            } else {
                overlay?.restoreAfterScreenshot()
                onResult("", null, reason)
            }
        }
    }

    /** 把系统截图错误码翻译成用户能看懂的原因，写进卡片而不是给一张黑图。 */
    private fun shotErrorReason(code: Int): String = when (code) {
        ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR -> "截图失败：系统内部错误"
        ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS -> "截图失败：无障碍权限被拒绝"
        ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> "截图失败：操作太频繁，请稍后再试"
        ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY -> "截图失败：显示器无效"
        ERROR_TAKE_SCREENSHOT_INVALID_WINDOW -> "截图失败：目标窗口无效"
        ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> "此窗口禁止截屏（FLAG_SECURE）"
        else -> "截图失败（错误码 $code）"
    }

    private fun displayBounds(): IntArray {
        val wm = getSystemService(WINDOW_SERVICE) as? android.view.WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
            val b = wm.currentWindowMetrics.bounds
            intArrayOf(b.width(), b.height())
        } else {
            intArrayOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        }
    }

    /** 找到触点所在的"应用窗口"（排除无障碍 overlay），用于只截该窗口。 */
    private fun appWindowAt(x: Int, y: Int): AccessibilityWindowInfo? {
        val wins = try {
            windows
        } catch (_: Throwable) {
            null
        } ?: return null
        var best: AccessibilityWindowInfo? = null
        var bestArea = Long.MAX_VALUE
        for (w in wins) {
            if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val b = Rect()
            w.getBoundsInScreen(b)
            if (!b.contains(x, y)) continue
            val area = b.width().toLong() * b.height().toLong()
            if (area in 1 until bestArea) {
                bestArea = area
                best = w
            }
        }
        return best
    }

    private fun handleShot(
        soft: Bitmap,
        region: Rect,
        originX: Int,
        originY: Int,
        spanW: Int,
        spanH: Int,
        x: Int,
        y: Int,
        full: Boolean,
        doOcr: Boolean,
        onShot: (Bitmap) -> Unit,
        onResult: (String, Bitmap?, String?) -> Unit,
    ) {
        val sx = soft.width.toFloat() / spanW.coerceAtLeast(1)
        val sy = soft.height.toFloat() / spanH.coerceAtLeast(1)
        val l = ((region.left - originX) * sx).toInt().coerceIn(0, soft.width - 1)
        val t = ((region.top - originY) * sy).toInt().coerceIn(0, soft.height - 1)
        val r = ((region.right - originX) * sx).toInt().coerceIn(l + 1, soft.width)
        val b = ((region.bottom - originY) * sy).toInt().coerceIn(t + 1, soft.height)
        val sub = Bitmap.createBitmap(soft, l, t, r - l, b - t)
        Debug.d(TAG, "soft=${soft.width}x${soft.height} origin=($originX,$originY) span=${spanW}x${spanH} region=$region crop=[$l,$t,$r,$b] scale=$sx/$sy")
        // 调试：把实际交给 OCR 的裁剪图存到 cache，方便用 adb 拉出来看。
        // 默认关闭（需要时 setprop log.tag.FloatPickOcr DEBUG）；PNG 编码很贵，别在正常路径上做。
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            runCatching {
                java.io.File(cacheDir, "ocr_last.png").outputStream().use {
                    sub.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            }
        }
        if (doOcr) {
            // 图片先交给 UI，OCR 继续在后台跑，避免识别慢时图片 tab 一直出不来。
            onShot(sub)
            runOcr(sub, sx, sy, l, t, originX, originY, x, y, full, onResult)
        } else {
            // 只截图不识别：直接把裁剪图回给 UI（用于「图片」栏）。
            onResult("", sub, null)
        }
    }

    private fun runOcr(
        sub: Bitmap,
        sx: Float,
        sy: Float,
        offsetX: Int,
        offsetY: Int,
        originX: Int,
        originY: Int,
        x: Int,
        y: Int,
        full: Boolean,
        onResult: (String, Bitmap?, String?) -> Unit,
    ) {
        val engine = ocrOrNull()
        if (engine == null) {
            // 引擎不可用（初始化失败）：只回截图，不报错。
            onResult("", sub, null)
            return
        }
        runCatching { engine.recognize(sub) }
            .onSuccess { result ->
                if (full) {
                    val sb = StringBuilder()
                    for (line in result.lines) {
                        val t = line.text.trim()
                        if (t.isNotEmpty()) {
                            if (sb.isNotEmpty()) sb.append('\n')
                            sb.append(t)
                        }
                    }
                    Log.i(TAG, "ocr full lines=${result.lines.size} len=${sb.length}")
                    onResult(sb.toString(), sub, null)
                    return@onSuccess
                }
                var best: String? = null
                var bestD = Float.MAX_VALUE
                for (line in result.lines) {
                    val cx = originX + (offsetX + line.box.centerX()) / sx
                    val cy = originY + (offsetY + line.box.centerY()) / sy
                    val dx = cx - x
                    val dy = cy - y
                    val d = dx * dx + dy * dy
                    if (d < bestD) {
                        bestD = d
                        best = line.text
                    }
                }
                Log.i(TAG, "ocr lines=${result.lines.size} best=$best")
                onResult(best?.trim() ?: "", sub, null)
            }
            .onFailure {
                Debug.d(TAG, "ocr fail: ${it.message}")
                onResult("", sub, "OCR 识别失败：${it.message}")
            }
    }

    private fun pickExact(x: Int, y: Int): String {
        val n = bestAt(x, y) ?: return ""
        if (TextUtils.isEmpty(n.text)) return ""
        if (!n.fromText) return n.text.trim()
        val relX = (x - n.rect.left).toFloat().coerceIn(0f, n.rect.width().toFloat())
        return wordAt(n.text, relX, maxOf(1f, n.rect.width().toFloat())).trim()
    }

    companion object {
        private const val TAG = "FloatPickOcr"

        /** 一次遍历最多收集的节点数。 */
        private const val MAX_NODES = 4000

        /** 距上次"需要取词"多久内，无障碍事件才触发重建。 */
        private const val DEMAND_WINDOW_MS = 20_000L

        /** 合成点击的手势时长(ms)。太短可能被判定为抖动，几十毫秒最接近真实轻点。 */
        private const val TAP_MS = 40L

        @Volatile
        private var instance: PickAccessibilityService? = null

        fun get(): PickAccessibilityService? = instance

        /** 取中文串 / 英文单词 / 数字串。 */
        fun wordAt(text: String, relX: Float, width: Float): String {
            if (text.isEmpty()) return ""
            val len = text.length
            var idx = kotlin.math.floor(relX / width * len).toInt()
            idx = idx.coerceIn(0, len - 1)
            val c = text[idx]
            if (isCjk(c)) {
                var s = idx
                var e = idx + 1
                while (s > 0 && isCjk(text[s - 1])) s--
                while (e < len && isCjk(text[e])) e++
                return text.substring(s, e)
            }
            if (Character.isLetterOrDigit(c) || c == '_' || c == '\'' || c == '-') {
                var s = idx
                var e = idx + 1
                while (s > 0 && isWordChar(text[s - 1])) s--
                while (e < len && isWordChar(text[e])) e++
                return text.substring(s, e)
            }
            return text
        }

        private fun isWordChar(c: Char): Boolean =
            Character.isLetterOrDigit(c) || c == '_' || c == '\'' || c == '-'

        private fun isCjk(c: Char): Boolean =
            (c in '\u4E00'..'\u9FFF') || (c in '\u3400'..'\u4DBF') || (c in '\uF900'..'\uFAFF')
    }
}
