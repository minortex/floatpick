package io.github.minortex.floatpick

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** 一次取词要展示的内容。由 [OverlayController] 写入，[PickActivity] 只负责渲染。 */
data class PickData(
    val sessionId: Long,
    val text: String,
    /** 框选模式非 null：显示「文字 / OCR / 图片」三个 tab。 */
    val ocrText: String? = null,
    val image: Bitmap? = null,
    val error: String? = null,
    val recognizing: Boolean = false,
)

/**
 * 取词结果的中转站。
 *
 * 取词在无障碍服务里异步完成（截图 / OCR），界面在独立的 [PickActivity] 里；
 * 两者同进程，用这个单例传数据，避免把大图塞进 Intent。
 */
object PickPopupState {
    /** null 表示没有进行中的取词（Activity 收到后自行退出）。 */
    val data = mutableStateOf<PickData?>(null)
}

/**
 * 取词结果对话框。
 *
 * 以前和剪贴板条共用同一个 overlay 窗口，选字 / 拖动柄的编辑体验很差；
 * 现在改成独立的半透明 Activity：有正常的窗口焦点、选区和返回键。
 */
class PickActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (PickPopupState.data.value == null) {
            finish()
            return
        }
        // 状态栏 / 导航栏保持透明、图标浅色、手势条可见：和以前的悬浮窗观感一致。
        // 不压暗、不隐藏、不加蒙版；窗口直接铺满，下层 App 透出来。
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        // 悬浮球是 accessibility overlay，层级永远在 Activity 之上，先收起它。
        PickAccessibilityService.get()?.hideBallForPick()
        setContent { PickDialog(this) }
    }

    override fun onStop() {
        super.onStop()
        // 被切到后台（分享 / 搜索 / 回桌面）就不留过期的取词对话框。
        if (!isChangingConfigurations) finish()
    }

    override fun onDestroy() {
        PickPopupState.data.value?.let { PickAccessibilityService.get()?.dismissPick(it.sessionId) }
        PickAccessibilityService.get()?.restoreBallAfterPick()
        super.onDestroy()
    }

    fun copyText(value: String) {
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        runCatching {
            clipboard.setPrimaryClip(ClipData.newPlainText("floatpick", value))
            toast("已复制")
        }
        // 告诉剪贴板监听：这次复制是我们自己写的，别再弹一次剪贴板条。
        PickAccessibilityService.get()?.noteOwnClipboardCopy(value)
        finish()
    }

    fun copyImage(bmp: Bitmap) {
        val uri = imageUri(bmp)
        if (uri == null) {
            toast("复制图片失败")
            finish()
            return
        }
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        runCatching {
            clipboard.setPrimaryClip(ClipData.newUri(contentResolver, "floatpick", uri))
            toast("已复制图片")
        }.onFailure { toast("复制图片失败") }
        PickAccessibilityService.get()?.noteOwnClipboardImageCopy()
        finish()
    }
}

@Composable
private fun PickDialog(activity: PickActivity) {
    FloatPickTheme {
        val data = PickPopupState.data.value
        if (data == null) {
            LaunchedEffect(Unit) { activity.finish() }
            return@FloatPickTheme
        }
        val actions = remember(data.sessionId) { PopupActionConfig.load(activity) }
        val config = LocalConfiguration.current
        val screenW = config.screenWidthDp.dp
        val screenH = config.screenHeightDp.dp
        // 与剪贴板条一致：宽度按屏宽百分比，另外给阴影留出绘制空间。
        val pct = Prefs.popupWidthPct(activity).coerceIn(40, 100)
        val visibleW = (screenW * (pct / 100f)).coerceAtLeast(200.dp)
        val surfaceW = (visibleW + (POPUP_SHADOW_PADDING_DP * 2).dp).coerceAtMost(screenW)
        val maxTextHeightDp = Prefs.popupMaxHeightDp(activity)
            .coerceIn(120, 800)
            .coerceAtMost((screenH.value * 0.6f).toInt().coerceAtLeast(120))

        val density = LocalDensity.current
        val imePx = WindowInsets.ime.getBottom(density)
        val gapPx = with(density) { 12.dp.toPx() }
        var rootHeightPx by remember { mutableIntStateOf(0) }
        var cardHeightPx by remember { mutableIntStateOf(0) }
        // 卡片默认全屏居中；键盘顶到卡片时再往上让，始终和键盘保持 12dp。
        // 位置是 imePx 的连续函数（取「居中」和「贴键盘上方」的较小值），
        // 键盘弹起 / 收起时卡片跟着走，不会先滑到底部再跳回来。
        val cardOffsetPx = if (rootHeightPx > 0 && cardHeightPx > 0) {
            val centeredTop = (rootHeightPx - cardHeightPx) / 2f
            val aboveImeTop = rootHeightPx - imePx - gapPx - cardHeightPx
            minOf(centeredTop, aboveImeTop) - centeredTop
        } else {
            0f
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { rootHeightPx = it.size.height },
        ) {
            // 状态栏透明、图标固定白色；下层可能是白底，所以顶部压一层很淡的渐变蒙版，
            // 保证时间 / 电量始终读得清（不压暗整屏，也不隐藏系统栏）。
            val statusBarPx = WindowInsets.statusBars.getTop(density)
            if (statusBarPx > 0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(with(density) { statusBarPx.toDp() })
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = 0.45f),
                                    Color.Black.copy(alpha = 0.15f),
                                ),
                            ),
                        ),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    // 点卡片外的空白关闭。
                    .pointerInput(Unit) { detectTapGestures { activity.finish() } },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(surfaceW)
                        .onGloballyPositioned { cardHeightPx = it.size.height }
                        .offset { IntOffset(0, cardOffsetPx.roundToInt()) }
                        // 卡片上的空白点击不要冒泡到外层，否则会误关。
                        .pointerInput(Unit) { detectTapGestures { } },
                ) {
                    PickCard(
                        popupId = data.sessionId,
                        text = data.text,
                        image = data.image?.asImageBitmap(),
                        ocrText = data.ocrText,
                        error = data.error,
                        recognizing = data.recognizing,
                        maxTextHeightDp = maxTextHeightDp,
                        onCopyText = activity::copyText,
                        onSearchText = { value ->
                            activity.webSearch(value)
                            activity.finish()
                        },
                        onShareText = { value ->
                            activity.shareText(value)
                            activity.finish()
                        },
                        onCopyImage = { data.image?.let(activity::copyImage) },
                        onSearchImage = {
                            data.image?.let(activity::searchImage)
                            activity.finish()
                        },
                        onShareImage = {
                            data.image?.let(activity::shareImage)
                            activity.finish()
                        },
                        actions = actions,
                        onClose = { activity.finish() },
                    )
                }
            }
        }
    }
}
