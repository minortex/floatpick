package io.github.minortex.floatpick

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * 设置首页：只列分类 + 当前值摘要，具体配置在各分类子页里。
 * 遵循 AOSP 设置规范：顶层可一眼看清各项当前值，单屏条目不超过 10–15 个。
 */
class SettingsActivity : ComponentActivity() {

    // 从子页返回时 onResume 会触发，用它重读 Prefs 刷新摘要。
    private var refreshTick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        setContent {
            FloatPickTheme {
                val ctx = LocalContext.current
                val summaries = remember(refreshTick) {
                    val buttons = PopupActionConfig.load(ctx).visible
                        .joinToString(" · ") { it.label }
                        .ifEmpty { "全部关闭" }
                    val autoHide = Prefs.clipboardAutoHideSec(ctx)
                    SettingsSummaries(
                        ball = "大小 ${Prefs.ballSizeDp(ctx)}dp · 不透明度 ${Prefs.ballAlphaPct(ctx)}%",
                        pick = "拖动取词 ${onOff(Prefs.pickOnDragEnd(ctx))} · OCR ${onOff(Prefs.ocrEnabled(ctx))}",
                        buttons = buttons,
                        clipboard = if (autoHide <= 0) "不自动关闭" else "自动关闭 ${autoHide}s",
                    )
                }
                SettingsHomeScreen(
                    summaries = summaries,
                    onBack = { finish() },
                    onBall = { ctx.startActivity(Intent(ctx, BallSettingsActivity::class.java)) },
                    onPick = { ctx.startActivity(Intent(ctx, PickSettingsActivity::class.java)) },
                    onButtons = { ctx.startActivity(Intent(ctx, PopupButtonSettingsActivity::class.java)) },
                    onClipboard = { ctx.startActivity(Intent(ctx, ClipboardSettingsActivity::class.java)) },
                    onConfigImported = { refreshTick++ },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshTick++
    }
}

private data class SettingsSummaries(
    val ball: String,
    val pick: String,
    val buttons: String,
    val clipboard: String,
)

private fun onOff(value: Boolean): String = if (value) "开" else "关"

@Composable
private fun SettingsHomeScreen(
    summaries: SettingsSummaries,
    onBack: () -> Unit,
    onBall: () -> Unit,
    onPick: () -> Unit,
    onButtons: () -> Unit,
    onClipboard: () -> Unit,
    onConfigImported: () -> Unit,
) {
    val ctx = LocalContext.current
    var exportMessage by remember { mutableStateOf<String?>(null) }
    var importMessage by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ConfigIO.MIME),
    ) { uri ->
        if (uri != null) {
            exportMessage = runCatching { ConfigIO.exportTo(ctx, uri) }
                .fold(
                    onSuccess = { "已导出配置（$it 字节）\n$uri" },
                    onFailure = { "导出失败：${it.message ?: it}" },
                )
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            importMessage = runCatching { ConfigIO.importFrom(ctx, uri) }
                .fold(
                    onSuccess = {
                        onConfigImported()
                        "已导入 $it 项设置。\n悬浮球 / 取词服务重启后完全生效。"
                    },
                    onFailure = { "导入失败：${it.message ?: it}" },
                )
        }
    }

    SettingsScaffold(title = "设置", onBack = onBack) {
        SettingsCard {
            SettingsCategoryRow(
                title = "悬浮球",
                summary = summaries.ball,
                icon = LocalIcons.TouchApp,
                onClick = onBall,
            )
            SettingsCategoryRow(
                title = "取词",
                summary = summaries.pick,
                icon = LocalIcons.Accessibility,
                onClick = onPick,
            )
            SettingsCategoryRow(
                title = "弹窗按钮",
                summary = summaries.buttons,
                icon = Icons.Rounded.Settings,
                onClick = onButtons,
            )
            SettingsCategoryRow(
                title = "复制弹窗",
                summary = summaries.clipboard,
                icon = LocalIcons.ContentCopy,
                onClick = onClipboard,
            )
        }
        SectionTitle("配置")
        SettingsCard {
            SettingActionRow(
                title = "导出配置",
                supportingText = "把全部设置导出为 JSON 文件",
                icon = Icons.Rounded.Share,
                onClick = { exportLauncher.launch(ConfigIO.suggestedFileName()) },
            )
            SettingActionRow(
                title = "导入配置",
                supportingText = "从 JSON 文件恢复设置",
                icon = LocalIcons.Layers,
                onClick = { importLauncher.launch(arrayOf(ConfigIO.MIME, "text/plain", "*/*")) },
            )
        }
        Spacer(Modifier.height(8.dp))
    }

    exportMessage?.let { ConfigResultDialog(title = "导出配置", message = it) { exportMessage = null } }
    importMessage?.let { ConfigResultDialog(title = "导入配置", message = it) { importMessage = null } }
}

@Composable
private fun ConfigResultDialog(title: String, message: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("好") } },
    )
}
