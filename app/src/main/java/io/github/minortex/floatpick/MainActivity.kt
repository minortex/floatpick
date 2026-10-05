package io.github.minortex.floatpick

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.minortex.floatpick.ocr.OcrHardware
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    private var refreshTick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            FloatPickTheme {
                val ctx = LocalContext.current
                val prefs = remember { Prefs.get(ctx) }
                var clipboardPopup by remember { mutableStateOf(prefs.getBoolean(Prefs.CLIPBOARD_POPUP, true)) }
                var pickOnDrag by remember { mutableStateOf(prefs.getBoolean(Prefs.PICK_ON_DRAG_END, true)) }
                var pickCopyShowClipboard by remember { mutableStateOf(prefs.getBoolean(Prefs.PICK_COPY_SHOW_CLIPBOARD, true)) }
                var ocrEnabled by remember { mutableStateOf(prefs.getBoolean(Prefs.OCR_ENABLED, false)) }
                var popupWidthPct by remember { mutableStateOf(prefs.getInt(Prefs.POPUP_WIDTH_PCT, 92)) }
                var popupMaxHeightDp by remember { mutableIntStateOf(prefs.getInt(Prefs.POPUP_MAX_HEIGHT_DP, 320)) }
                var clipboardAutoHideSec by remember { mutableIntStateOf(prefs.getInt(Prefs.CLIPBOARD_AUTO_HIDE_SEC, 3)) }
                var clipboardWidthPct by remember { mutableStateOf(prefs.getInt(Prefs.CLIPBOARD_WIDTH_PCT, 97)) }
                var clipboardHeightDp by remember { mutableIntStateOf(prefs.getInt(Prefs.CLIPBOARD_HEIGHT_DP, 6)) }
                var ballLongPressMs by remember { mutableIntStateOf(prefs.getInt(Prefs.BALL_LONG_PRESS_MS, 500)) }
                var ballSizeDp by remember { mutableIntStateOf(prefs.getInt(Prefs.BALL_SIZE_DP, 62)) }
                var ballAlphaPct by remember { mutableIntStateOf(prefs.getInt(Prefs.BALL_ALPHA_PCT, 92)) }
                var ballEdgeMarginDp by remember { mutableIntStateOf(prefs.getInt(Prefs.BALL_EDGE_MARGIN_DP, -36)) }
                var aimClearanceDp by remember { mutableIntStateOf(prefs.getInt(Prefs.AIM_CLEARANCE_DP, Prefs.AIM_CLEARANCE_DP_DEFAULT)) }
                val status = remember(refreshTick) { readStatus(ctx) }
                MainScreen(
                    status = status,
                    clipboardPopup = clipboardPopup,
                    pickOnDrag = pickOnDrag,
                    pickCopyShowClipboard = pickCopyShowClipboard,
                    ocrEnabled = ocrEnabled,
                    popupWidthPct = popupWidthPct,
                    popupMaxHeightDp = popupMaxHeightDp,
                    clipboardAutoHideSec = clipboardAutoHideSec,
                    clipboardWidthPct = clipboardWidthPct,
                    clipboardHeightDp = clipboardHeightDp,
                    ballLongPressMs = ballLongPressMs,
                    ballSizeDp = ballSizeDp,
                    ballAlphaPct = ballAlphaPct,
                    ballEdgeMarginDp = ballEdgeMarginDp,
                    aimClearanceDp = aimClearanceDp,
                    onClipboardPopupChange = {
                        clipboardPopup = it
                        prefs.edit().putBoolean(Prefs.CLIPBOARD_POPUP, it).apply()
                    },
                    onPickOnDragChange = {
                        pickOnDrag = it
                        prefs.edit().putBoolean(Prefs.PICK_ON_DRAG_END, it).apply()
                    },
                    onPickCopyShowClipboardChange = {
                        pickCopyShowClipboard = it
                        prefs.edit().putBoolean(Prefs.PICK_COPY_SHOW_CLIPBOARD, it).apply()
                    },
                    onOcrEnabledChange = {
                        ocrEnabled = it
                        prefs.edit().putBoolean(Prefs.OCR_ENABLED, it).apply()
                    },
                    onBallLongPressChange = {
                        ballLongPressMs = it
                        prefs.edit().putInt(Prefs.BALL_LONG_PRESS_MS, it).apply()
                    },
                    onBallSizeChange = {
                        ballSizeDp = it
                        prefs.edit().putInt(Prefs.BALL_SIZE_DP, it).apply()
                    },
                    onBallAlphaChange = {
                        ballAlphaPct = it
                        prefs.edit().putInt(Prefs.BALL_ALPHA_PCT, it).apply()
                    },
                    onBallEdgeMarginChange = {
                        ballEdgeMarginDp = it
                        prefs.edit().putInt(Prefs.BALL_EDGE_MARGIN_DP, it).apply()
                    },
                    onAimClearanceChange = {
                        aimClearanceDp = it
                        prefs.edit().putInt(Prefs.AIM_CLEARANCE_DP, it).apply()
                    },
                    onPopupWidthChange = {
                        popupWidthPct = it
                        prefs.edit().putInt(Prefs.POPUP_WIDTH_PCT, it).apply()
                    },
                    onPopupMaxHeightChange = {
                        popupMaxHeightDp = it
                        prefs.edit().putInt(Prefs.POPUP_MAX_HEIGHT_DP, it).apply()
                    },
                    onClipboardAutoHideChange = {
                        clipboardAutoHideSec = it
                        prefs.edit().putInt(Prefs.CLIPBOARD_AUTO_HIDE_SEC, it).apply()
                    },
                    onClipboardWidthChange = {
                        clipboardWidthPct = it
                        prefs.edit().putInt(Prefs.CLIPBOARD_WIDTH_PCT, it).apply()
                    },
                    onClipboardHeightChange = {
                        clipboardHeightDp = it
                        prefs.edit().putInt(Prefs.CLIPBOARD_HEIGHT_DP, it).apply()
                    },
                    onOverlay = { openOverlaySettings(ctx) },
                    onAccessibility = { openAccessibilitySettings(ctx) },
                    onAppDetails = { openAppDetails(ctx) },
                    onBattery = { requestIgnoreBattery(ctx) },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 从无障碍设置返回时，若服务在跑但球没挂上，这里会重试。
        refreshTick++
    }

    private fun readStatus(ctx: Context): Status = Status(
        overlay = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(ctx),
        accessibility = isAccessibilityEnabled(ctx),
        battery = isIgnoringBattery(ctx),
    )
}

data class Status(val overlay: Boolean, val accessibility: Boolean, val battery: Boolean)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScreen(
    status: Status,
    clipboardPopup: Boolean,
    pickOnDrag: Boolean,
    pickCopyShowClipboard: Boolean,
    ocrEnabled: Boolean,
    popupWidthPct: Int,
    popupMaxHeightDp: Int,
    clipboardAutoHideSec: Int,
    clipboardWidthPct: Int,
    clipboardHeightDp: Int,
    ballLongPressMs: Int,
    ballSizeDp: Int,
    ballAlphaPct: Int,
    ballEdgeMarginDp: Int,
    aimClearanceDp: Int,
    onClipboardPopupChange: (Boolean) -> Unit,
    onPickOnDragChange: (Boolean) -> Unit,
    onPickCopyShowClipboardChange: (Boolean) -> Unit,
    onOcrEnabledChange: (Boolean) -> Unit,
    onPopupWidthChange: (Int) -> Unit,
    onPopupMaxHeightChange: (Int) -> Unit,
    onClipboardAutoHideChange: (Int) -> Unit,
    onClipboardWidthChange: (Int) -> Unit,
    onClipboardHeightChange: (Int) -> Unit,
    onBallLongPressChange: (Int) -> Unit,
    onBallSizeChange: (Int) -> Unit,
    onBallAlphaChange: (Int) -> Unit,
    onBallEdgeMarginChange: (Int) -> Unit,
    onAimClearanceChange: (Int) -> Unit,
    onOverlay: () -> Unit,
    onAccessibility: () -> Unit,
    onAppDetails: () -> Unit,
    onBattery: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("悬浮取词 Lite") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
    ) { inner ->
        Column(
            modifier = Modifier
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "只保留两个功能：悬浮球取词、复制后弹窗。全部在本机处理。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            SectionTitle("状态与系统")
            StatusCard(
                status = status,
                onOverlay = onOverlay,
                onAccessibility = onAccessibility,
                onBattery = onBattery,
                onAppDetails = onAppDetails,
            )

            SectionTitle("悬浮球")
            SettingsCard {
                SettingSliderRow(
                    title = "长按判定",
                    valueText = "%.1fs".format(ballLongPressMs / 1000f),
                    supportingText = "按住且基本没移动超过该时长 -> 移动悬浮球；未到就拖动 -> 取词",
                    icon = LocalIcons.TouchApp,
                    value = ballLongPressMs.toFloat(),
                    onValueChange = { onBallLongPressChange(it.roundToInt()) },
                    valueRange = 300f..2000f,
                    steps = 16,
                )
                SettingSliderRow(
                    title = "悬浮球大小",
                    valueText = "${ballSizeDp}dp",
                    icon = Icons.Rounded.Settings,
                    value = ballSizeDp.toFloat(),
                    onValueChange = { onBallSizeChange(it.roundToInt()) },
                    valueRange = 32f..80f,
                    steps = 23,
                )
                SettingSliderRow(
                    title = "悬浮球透明度",
                    valueText = "${ballAlphaPct}%",
                    icon = Icons.Rounded.Settings,
                    value = ballAlphaPct.toFloat(),
                    onValueChange = { onBallAlphaChange(it.roundToInt()) },
                    valueRange = 0f..100f,
                    steps = 0,
                )
                SettingSliderRow(
                    title = "悬浮球贴边",
                    valueText = if (ballEdgeMarginDp >= 0) "留白 ${ballEdgeMarginDp}dp" else "嵌入 ${-ballEdgeMarginDp}dp",
                    supportingText = "向左拉到负值可以让球嵌进屏幕边缘；0 = 完全贴边",
                    icon = Icons.Rounded.Settings,
                    value = ballEdgeMarginDp.toFloat(),
                    onValueChange = { onBallEdgeMarginChange(it.roundToInt()) },
                    valueRange = -40f..24f,
                    steps = 31,
                )
            }

            SectionTitle("取词")
            SettingsCard {
                SettingSwitchRow(
                    title = "拖动悬浮球松手时取词",
                    supportingText = "未长按就拖=取词(球弹回)；长按后拖=移动球",
                    icon = LocalIcons.Accessibility,
                    checked = pickOnDrag,
                    onCheckedChange = onPickOnDragChange,
                )
                SettingSliderRow(
                    title = "准星离球心距离",
                    valueText = "${aimClearanceDp}dp",
                    supportingText = "取词准星中心到悬浮球中心的距离；太小会压到球上",
                    icon = Icons.Rounded.Search,
                    value = aimClearanceDp.toFloat(),
                    onValueChange = { onAimClearanceChange(it.roundToInt()) },
                    valueRange = 40f..160f,
                    steps = 23,
                )
                SettingSwitchRow(
                    title = "OCR 兜底识别",
                    supportingText = "无障碍取不到文字时截图识别。当前仅适配骁龙 8 Elite",
                    icon = Icons.Rounded.Search,
                    checked = ocrEnabled,
                    enabled = OcrHardware.isSupported(),
                    onCheckedChange = onOcrEnabledChange,
                )
                SettingSliderRow(
                    title = "取词弹窗宽度",
                    valueText = "$popupWidthPct%",
                    icon = Icons.Rounded.Settings,
                    value = popupWidthPct.toFloat(),
                    onValueChange = { onPopupWidthChange(it.roundToInt()) },
                    valueRange = 60f..100f,
                    steps = 0,
                )
                SettingSliderRow(
                    title = "取词弹窗最大高度",
                    valueText = "${popupMaxHeightDp}dp",
                    supportingText = "文字超过该高度就在卡片内滚动（不截断），并可长按选中",
                    icon = Icons.Rounded.Settings,
                    value = popupMaxHeightDp.toFloat(),
                    onValueChange = { onPopupMaxHeightChange(it.roundToInt()) },
                    valueRange = 120f..560f,
                    steps = 21,
                )
            }

            SectionTitle("复制弹窗")
            SettingsCard {
                SettingSwitchRow(
                    title = "复制文字后弹出操作菜单",
                    supportingText = "监听剪贴板变化",
                    icon = LocalIcons.TouchApp,
                    checked = clipboardPopup,
                    onCheckedChange = onClipboardPopupChange,
                )
                SettingSwitchRow(
                    title = "取词复制也弹剪贴板窗",
                    supportingText = "取词卡片里点「复制」后，再弹一次复制悬浮窗",
                    icon = LocalIcons.ContentCopy,
                    checked = pickCopyShowClipboard,
                    onCheckedChange = onPickCopyShowClipboardChange,
                )
                SettingSliderRow(
                    title = "复制弹窗宽度",
                    valueText = "$clipboardWidthPct%",
                    icon = Icons.Rounded.Settings,
                    value = clipboardWidthPct.toFloat(),
                    onValueChange = { onClipboardWidthChange(it.roundToInt()) },
                    valueRange = 40f..100f,
                    steps = 0,
                )
                SettingSliderRow(
                    title = "复制弹窗高度",
                    valueText = "${clipboardHeightDp}dp",
                    icon = Icons.Rounded.Settings,
                    value = clipboardHeightDp.toFloat(),
                    onValueChange = { onClipboardHeightChange(it.roundToInt()) },
                    valueRange = 0f..24f,
                    steps = 23,
                )
                SettingSliderRow(
                    title = "复制弹窗自动关闭",
                    valueText = if (clipboardAutoHideSec <= 0) "不自动关闭" else "${clipboardAutoHideSec}s",
                    icon = Icons.Rounded.Settings,
                    value = clipboardAutoHideSec.toFloat(),
                    onValueChange = { onClipboardAutoHideChange(it.roundToInt()) },
                    valueRange = 0f..30f,
                    steps = 29,
                )
            }

            UsageCard()
            Spacer(Modifier.height(8.dp))
        }
    }
}

/**
 * 防误触：Material3 Slider 默认 tap-to-seek（点轨道直接跳值），
 * 在可滚动的设置页里滚动时很容易点到就变。
 *
 * 这里在 Initial 阶段先判定拖动方向：
 * - 纯点击：吃掉抬手事件，避免 tap-to-seek；
 * - 水平明显占优：退出拦截，让 Slider 接管；
 * - 垂直占优：退出拦截且不消费事件，交给父级滚动容器。
 */
private fun Modifier.ignoreTapToSeek(): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var directionDecided = false
        var totalDx = 0f
        var totalDy = 0f
        var lastX = down.position.x
        var lastY = down.position.y

        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break

            val dx = change.position.x - lastX
            val dy = change.position.y - lastY
            lastX = change.position.x
            lastY = change.position.y
            totalDx += dx
            totalDy += dy

            if (!directionDecided) {
                val absX = abs(totalDx)
                val absY = abs(totalDy)
                if (maxOf(absX, absY) > viewConfiguration.touchSlop) {
                    directionDecided = absX > absY * DOMINANCE_RATIO ||
                        absY > absX * DOMINANCE_RATIO
                }
            }

            if (directionDecided) return@awaitEachGesture

            if (change.changedToUpIgnoreConsumed()) {
                change.consume()
                break
            }
        }
    }
}

private const val DOMINANCE_RATIO = 1.5f

@Composable
private fun StatusCard(
    status: Status,
    onOverlay: () -> Unit,
    onAccessibility: () -> Unit,
    onBattery: () -> Unit,
    onAppDetails: () -> Unit,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(vertical = 4.dp)) {
            StatusRow("悬浮窗权限", status.overlay, LocalIcons.Layers, onOverlay)
            StatusRow("取词服务", status.accessibility, LocalIcons.Accessibility, onAccessibility)
            StatusRow(
                "电池优化",
                status.battery,
                LocalIcons.BatteryChargingFull,
                onBattery,
                okText = "已忽略",
                badText = "未忽略",
            )
            ListItem(
                modifier = Modifier.clickable(onClick = onAppDetails),
                headlineContent = { Text("应用详情（MIUI 受限设置）") },
                supportingContent = { Text("系统权限受限时使用") },
                leadingContent = { Icon(Icons.Rounded.Settings, null) },
                trailingContent = { Icon(LocalIcons.ChevronRight, null) },
            )
        }
    }
}

@Composable
private fun StatusRow(
    label: String,
    ok: Boolean,
    icon: ImageVector,
    onClick: () -> Unit,
    okText: String = "已开启",
    badText: String = "未开启",
) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        headlineContent = { Text(label) },
        supportingContent = { Text("点击去设置") },
        leadingContent = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.Close,
                    contentDescription = null,
                    tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    if (ok) okText else badText,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.width(2.dp))
                Icon(
                    imageVector = LocalIcons.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(vertical = 4.dp)) {
            content()
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    supportingText: String,
    icon: ImageVector,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    val color = MaterialTheme.colorScheme.surfaceContainerHigh
    ListItem(
        colors = ListItemDefaults.colors(containerColor = color),
        headlineContent = { Text(title) },
        supportingContent = { Text(supportingText) },
        leadingContent = { Icon(icon, null) },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
            )
        },
    )
}

@Composable
private fun SettingSliderRow(
    title: String,
    valueText: String,
    icon: ImageVector,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    supportingText: String? = null,
) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null)
            Spacer(Modifier.width(12.dp))
            Text(title, modifier = Modifier.weight(1f))
            Text(valueText)
        }
        var sliderValue by remember { mutableFloatStateOf(value) }
        Slider(
            modifier = Modifier.ignoreTapToSeek(),
            value = sliderValue,
            onValueChange = {
                sliderValue = it
                onValueChange(it)
            },
            valueRange = valueRange,
            steps = steps,
        )
        if (supportingText != null) {
            Text(
                supportingText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun UsageCard() {
    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("用法", style = MaterialTheme.typography.titleMedium)
            Text("• 开启「取词服务(无障碍)」后悬浮球自动出现，不需要单独启动")
            Text("• 轻点悬浮球：取触点下的文字")
            Text("• 拖动悬浮球到文字上松手：取词，松手后球弹回原位")
            Text("• 取词拖动时停住：出现 “＋” 定位，可拖框选")
            Text("• 长按悬浮球(默认 0.5s，可设置)再拖动：移动位置，松手自动贴到屏幕左/右边")
            Text("• 复制文字：自动弹出剪贴板菜单")
            Text(
                "MIUI/HyperOS 若取词服务开关打不开：先点“应用详情”，右上角 ⋮ → 允许受限设置。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

// ---------------------------------------------------------------- 系统设置跳转

private fun openOverlaySettings(ctx: Context) {
    val i = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
    runCatching { ctx.startActivity(i) }.onFailure {
        ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
    }
}

private fun openAccessibilitySettings(ctx: Context) {
    ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
}

private fun openAppDetails(ctx: Context) {
    ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
}

private fun requestIgnoreBattery(ctx: Context) {
    // 已忽略时再发「请求忽略」是没反应的，直接打开系统的电池优化列表。
    if (isIgnoringBattery(ctx)) {
        runCatching {
            ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }.onFailure { openAppDetails(ctx) }
        return
    }
    val i = Intent(
        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
        Uri.parse("package:${ctx.packageName}"),
    )
    runCatching { ctx.startActivity(i) }.onFailure {
        runCatching {
            ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }.onFailure { openAppDetails(ctx) }
    }
}

private fun isIgnoringBattery(ctx: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
    val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
    return pm.isIgnoringBatteryOptimizations(ctx.packageName)
}

private fun isAccessibilityEnabled(ctx: Context): Boolean {
    val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
    val full = "${ctx.packageName}/${PickAccessibilityService::class.java.name}"
    val short = "${ctx.packageName}/.PickAccessibilityService"
    return enabled.split(':').any { it.equals(full, true) || it.equals(short, true) }
}
