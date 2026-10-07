package io.github.minortex.floatpick

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.minortex.floatpick.ocr.OcrHardware
import kotlin.math.roundToInt

private fun ComponentActivity.applyEdgeToEdge() {
    enableEdgeToEdge()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        window.isNavigationBarContrastEnforced = false
    }
}

// ---------------------------------------------------------------- 悬浮球

class BallSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyEdgeToEdge()
        setContent {
            FloatPickTheme {
                val ctx = LocalContext.current
                var longPress by remember { mutableIntStateOf(Prefs.ballLongPressMs(ctx)) }
                var size by remember { mutableIntStateOf(Prefs.ballSizeDp(ctx)) }
                var alpha by remember { mutableIntStateOf(Prefs.ballAlphaPct(ctx)) }
                var edge by remember { mutableIntStateOf(Prefs.ballEdgeMarginDp(ctx)) }
                SettingsScaffold(title = "悬浮球", onBack = { finish() }) {
                    SectionTitle("行为")
                    SettingsCard {
                        SettingSliderRow(
                            title = "长按判定",
                            icon = LocalIcons.TouchApp,
                            value = longPress.toFloat(),
                            valueRange = 300f..2000f,
                            steps = 16,
                            supportingText = "按住且基本没移动超过该时长 -> 移动悬浮球；未到就拖动 -> 取词",
                            valueText = { "%.1fs".format(it / 1000f) },
                            onValueChange = { raw ->
                                val v = raw.roundToInt()
                                longPress = v
                                Prefs.get(ctx).edit().putInt(Prefs.BALL_LONG_PRESS_MS, v).apply()
                            },
                        )
                    }
                    SectionTitle("外观")
                    SettingsCard {
                        SettingSliderRow(
                            title = "悬浮球大小",
                            icon = Icons.Rounded.Settings,
                            value = size.toFloat(),
                            valueRange = 32f..80f,
                            steps = 23,
                            valueText = { "${it.roundToInt()}dp" },
                            onValueChange = { raw ->
                                val v = raw.roundToInt()
                                size = v
                                Prefs.get(ctx).edit().putInt(Prefs.BALL_SIZE_DP, v).apply()
                            },
                        )
                        SettingSliderRow(
                            title = "悬浮球透明度",
                            icon = Icons.Rounded.Settings,
                            value = alpha.toFloat(),
                            valueRange = 0f..100f,
                            steps = 0,
                            valueText = { "${it.roundToInt()}%" },
                            onValueChange = { raw ->
                                val v = raw.roundToInt()
                                alpha = v
                                Prefs.get(ctx).edit().putInt(Prefs.BALL_ALPHA_PCT, v).apply()
                            },
                        )
                        SettingSliderRow(
                            title = "悬浮球贴边",
                            icon = Icons.Rounded.Settings,
                            value = edge.toFloat(),
                            valueRange = -40f..24f,
                            steps = 31,
                            supportingText = "向左拉到负值可以让球嵌进屏幕边缘；0 = 完全贴边",
                            valueText = { raw ->
                                val v = raw.roundToInt()
                                if (v >= 0) "留白 ${v}dp" else "嵌入 ${-v}dp"
                            },
                            onValueChange = { raw ->
                                val v = raw.roundToInt()
                                edge = v
                                Prefs.get(ctx).edit().putInt(Prefs.BALL_EDGE_MARGIN_DP, v).apply()
                            },
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 取词

private val HTP_ARCH_NAMES = mapOf(
    "v68" to "骁龙 888 / 778G",
    "v69" to "骁龙 8 Gen 1 / 8+ Gen 1",
    "v73" to "骁龙 8 Gen 2 / 8s Gen 3",
    "v75" to "骁龙 8 Gen 3",
    "v79" to "骁龙 8 Elite",
    "v81" to "骁龙 8 Elite Gen 5",
)

private fun ocrSupportText(info: OcrHardware.OcrDeviceInfo, support: OcrHardware.OcrSupport): String {
    val arch = info.htpArch
    val name = HTP_ARCH_NAMES[arch] ?: arch
    return when (support) {
        OcrHardware.OcrSupport.SUPPORTED ->
            "无障碍取不到文字时截图识别。当前安装包适配 HTP $arch（$name）"
        OcrHardware.OcrSupport.WRONG_FLAVOR -> {
            val need = info.deviceArch ?: "其它"
            "此机型需要 $need 版本，请安装对应的 APK"
        }
        OcrHardware.OcrSupport.UNKNOWN_DEVICE ->
            "QNN 查询不到本机 HTP 架构，OCR 已停用（${info.identifiers.joinToString("/").ifEmpty { "无" }}）"
    }
}

class PickSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyEdgeToEdge()
        setContent {
            FloatPickTheme {
                val ctx = LocalContext.current
                var pickOnDrag by remember { mutableStateOf(Prefs.pickOnDragEnd(ctx)) }
                var ocr by remember { mutableStateOf(Prefs.ocrEnabled(ctx)) }
                var width by remember { mutableIntStateOf(Prefs.popupWidthPct(ctx)) }
                var maxHeight by remember { mutableIntStateOf(Prefs.popupMaxHeightDp(ctx)) }
                val ocrInfo = remember { OcrHardware.info() }
                val ocrSupport = remember { OcrHardware.support() }
                SettingsScaffold(title = "取词", onBack = { finish() }) {
                    SectionTitle("行为")
                    SettingsCard {
                        SettingSwitchRow(
                            title = "拖动悬浮球松手时取词",
                            supportingText = "未长按就拖=取词(球弹回)；长按后拖=移动球",
                            icon = LocalIcons.Accessibility,
                            checked = pickOnDrag,
                            onCheckedChange = {
                                pickOnDrag = it
                                Prefs.get(ctx).edit().putBoolean(Prefs.PICK_ON_DRAG_END, it).apply()
                            },
                        )
                        SettingSwitchRow(
                            title = "OCR 兜底识别",
                            supportingText = ocrSupportText(ocrInfo, ocrSupport),
                            icon = Icons.Rounded.Search,
                            checked = ocr,
                            enabled = ocrSupport == OcrHardware.OcrSupport.SUPPORTED,
                            onCheckedChange = {
                                ocr = it
                                Prefs.get(ctx).edit().putBoolean(Prefs.OCR_ENABLED, it).apply()
                            },
                        )
                    }
                    SectionTitle("取词弹窗")
                    SettingsCard {
                        SettingSliderRow(
                            title = "取词弹窗宽度",
                            icon = Icons.Rounded.Settings,
                            value = width.toFloat(),
                            valueRange = 60f..100f,
                            steps = 0,
                            valueText = { "${it.roundToInt()}%" },
                            onValueChange = { raw ->
                                val v = raw.roundToInt()
                                width = v
                                Prefs.get(ctx).edit().putInt(Prefs.POPUP_WIDTH_PCT, v).apply()
                            },
                        )
                        SettingSliderRow(
                            title = "取词弹窗最大高度",
                            icon = Icons.Rounded.Settings,
                            value = maxHeight.toFloat(),
                            valueRange = 120f..560f,
                            steps = 21,
                            supportingText = "文字超过该高度就在卡片内滚动（不截断），并可长按选中",
                            valueText = { "${it.roundToInt()}dp" },
                            onValueChange = { raw ->
                                val v = raw.roundToInt()
                                maxHeight = v
                                Prefs.get(ctx).edit().putInt(Prefs.POPUP_MAX_HEIGHT_DP, v).apply()
                            },
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 弹窗按钮

class PopupButtonSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyEdgeToEdge()
        setContent {
            FloatPickTheme {
                val ctx = LocalContext.current
                var config by remember { mutableStateOf(PopupActionConfig.load(ctx)) }
                SettingsScaffold(title = "弹窗按钮", onBack = { finish() }) {
                    SettingsCard {
                        PopupActionList(config = config) {
                            config = it
                            PopupActionConfig.save(ctx, it)
                        }
                    }
                    Text(
                        "按住右侧手柄拖动排序，开关控制按钮是否显示；排序与开关同时作用于取词卡片和复制栏。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 复制弹窗

class ClipboardSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyEdgeToEdge()
        setContent {
            FloatPickTheme {
                val ctx = LocalContext.current
                var popup by remember { mutableStateOf(Prefs.clipboardPopup(ctx)) }
                var pickCopy by remember { mutableStateOf(Prefs.pickCopyShowClipboard(ctx)) }
                var width by remember { mutableIntStateOf(Prefs.clipboardWidthPct(ctx)) }
                var height by remember { mutableIntStateOf(Prefs.clipboardHeightDp(ctx)) }
                var autoHide by remember { mutableIntStateOf(Prefs.clipboardAutoHideSec(ctx)) }
                SettingsScaffold(title = "复制弹窗", onBack = { finish() }) {
                    SectionTitle("行为")
                    SettingsCard {
                        SettingSwitchRow(
                            title = "复制文字后弹出操作菜单",
                            supportingText = "监听剪贴板变化",
                            icon = LocalIcons.TouchApp,
                            checked = popup,
                            onCheckedChange = {
                                popup = it
                                Prefs.get(ctx).edit().putBoolean(Prefs.CLIPBOARD_POPUP, it).apply()
                            },
                        )
                        SettingSwitchRow(
                            title = "取词复制也弹剪贴板窗",
                            supportingText = "取词卡片里点「复制」后，再弹一次复制悬浮窗",
                            icon = LocalIcons.ContentCopy,
                            checked = pickCopy,
                            onCheckedChange = {
                                pickCopy = it
                                Prefs.get(ctx).edit().putBoolean(Prefs.PICK_COPY_SHOW_CLIPBOARD, it).apply()
                            },
                        )
                    }
                    SectionTitle("外观与自动关闭")
                    SettingsCard {
                        SettingSliderRow(
                            title = "复制弹窗宽度",
                            icon = Icons.Rounded.Settings,
                            value = width.toFloat(),
                            valueRange = 40f..100f,
                            steps = 0,
                            valueText = { "${it.roundToInt()}%" },
                            onValueChange = { raw ->
                                val v = raw.roundToInt()
                                width = v
                                Prefs.get(ctx).edit().putInt(Prefs.CLIPBOARD_WIDTH_PCT, v).apply()
                            },
                        )
                        SettingSliderRow(
                            title = "复制弹窗高度",
                            icon = Icons.Rounded.Settings,
                            value = height.toFloat(),
                            valueRange = 0f..24f,
                            steps = 23,
                            valueText = { "${it.roundToInt()}dp" },
                            onValueChange = { raw ->
                                val v = raw.roundToInt()
                                height = v
                                Prefs.get(ctx).edit().putInt(Prefs.CLIPBOARD_HEIGHT_DP, v).apply()
                            },
                        )
                        SettingSliderRow(
                            title = "复制弹窗自动关闭",
                            icon = Icons.Rounded.Settings,
                            value = autoHide.toFloat(),
                            valueRange = 0f..30f,
                            steps = 29,
                            valueText = { raw ->
                                val v = raw.roundToInt()
                                if (v <= 0) "不自动关闭" else "${v}s"
                            },
                            onValueChange = { raw ->
                                val v = raw.roundToInt()
                                autoHide = v
                                Prefs.get(ctx).edit().putInt(Prefs.CLIPBOARD_AUTO_HIDE_SEC, v).apply()
                            },
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}
