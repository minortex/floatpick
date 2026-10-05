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
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {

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
                val status = remember(refreshTick) { readStatus(ctx) }
                MainScreen(
                    status = status,
                    onSettings = { ctx.startActivity(Intent(ctx, SettingsActivity::class.java)) },
                    onOverlay = { openOverlaySettings(ctx) },
                    onAccessibility = { openAccessibilitySettings(ctx) },
                    onBattery = { requestIgnoreBattery(ctx) },
                    onAbout = { ctx.startActivity(Intent(ctx, AboutActivity::class.java)) },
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
    onSettings: () -> Unit,
    onOverlay: () -> Unit,
    onAccessibility: () -> Unit,
    onBattery: () -> Unit,
    onAbout: () -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = { Text("悬浮取词 Lite") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
    ) { inner ->
        Column(
            modifier = Modifier
                .padding(top = inner.calculateTopPadding())
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 16.dp)
                .padding(bottom = inner.calculateBottomPadding() + 16.dp),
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
            )

            SettingsCard {
                ListItem(
                    modifier = Modifier.clickable(onClick = onSettings),
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    headlineContent = { Text("设置") },
                    supportingContent = { Text("悬浮球、取词、弹窗按钮、复制弹窗") },
                    leadingContent = { Icon(Icons.Rounded.Settings, null) },
                    trailingContent = { Icon(LocalIcons.ChevronRight, null) },
                )
            }

            UsageCard()

            SectionTitle("关于")
            SettingsCard {
                ListItem(
                    modifier = Modifier.clickable(onClick = onAbout),
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    headlineContent = { Text("关于 / 开源许可") },
                    supportingContent = { Text("版本、许可与第三方声明") },
                    leadingContent = { Icon(LocalIcons.Layers, null) },
                    trailingContent = { Icon(LocalIcons.ChevronRight, null) },
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun StatusCard(
    status: Status,
    onOverlay: () -> Unit,
    onAccessibility: () -> Unit,
    onBattery: () -> Unit,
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
            Text(
                "若「取词服务」开关打不开：请在系统「应用详情」中开启「允许受限设置」。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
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
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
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
