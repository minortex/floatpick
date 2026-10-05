package io.github.minortex.floatpick

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

/**
 * 设置页统一骨架：返回箭头 TopAppBar + 可滚动内容列。
 * 每个设置分类一个独立 Activity，返回交给系统处理。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScaffold(
    title: String,
    onBack: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = { Text(title) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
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
            content = content,
        )
    }
}

@Composable
fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(content = content)
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 4.dp),
    )
}

/**
 * 让点击水波纹跟随圆角（Material 3 state layer 规范：状态层要裁剪到组件形状）。
 *
 * Compose 里 `Modifier.clickable` 的 ripple 会按自身矩形边界绘制，必须先用
 * 同一个 shape 做 `clip`，波纹才会是圆角。这里统一用卡片形状 CornerMedium。
 */
@Composable
fun Modifier.settingsRowClickable(onClick: () -> Unit): Modifier {
    val shape = MaterialTheme.shapes.medium
    return this.clip(shape).clickable(onClick = onClick)
}

/** 设置首页的分类入口：图标 + 标题 + 当前值摘要 + 箭头。 */
@Composable
fun SettingsCategoryRow(
    title: String,
    summary: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    ListItem(
        modifier = Modifier.settingsRowClickable(onClick),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        headlineContent = { Text(title) },
        supportingContent = { Text(summary) },
        leadingContent = { Icon(icon, null) },
        trailingContent = { Icon(LocalIcons.ChevronRight, null) },
    )
}

/**
 * 动作行：点一下执行一个操作（导出/导入等），不是进入子页，所以不画右箭头。
 */
@Composable
fun SettingActionRow(
    title: String,
    supportingText: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    ListItem(
        modifier = Modifier.settingsRowClickable(onClick),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        headlineContent = { Text(title) },
        supportingContent = { Text(supportingText) },
        leadingContent = { Icon(icon, null) },
    )
}

@Composable
fun SettingSwitchRow(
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

/**
 * 数值设置行：行内只显示当前值，点击弹出带滑条的对话框。
 *
 * 用对话框而不是内联滑条，是为了从结构上消除「在可滚动列表里点滑条
 * 触发 tap-to-seek 误改值」的问题——对话框里没有外层滚动容器。
 */
@Composable
fun SettingSliderRow(
    title: String,
    icon: ImageVector,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
    valueText: (Float) -> String,
    supportingText: String? = null,
) {
    var showDialog by remember { mutableStateOf(false) }
    val supporting: (@Composable () -> Unit)? = supportingText?.let { text -> { Text(text) } }
    ListItem(
        modifier = Modifier.settingsRowClickable { showDialog = true },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        headlineContent = { Text(title) },
        supportingContent = supporting,
        leadingContent = { Icon(icon, null) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = valueText(value),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Icon(LocalIcons.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
    if (showDialog) {
        SettingValueDialog(
            title = title,
            value = value,
            valueRange = valueRange,
            steps = steps,
            supportingText = supportingText,
            valueText = valueText,
            onValueChange = onValueChange,
            onDismiss = { showDialog = false },
        )
    }
}

/** 数值设置对话框：拖动实时写入，单个「完成」按钮关闭。 */
@Composable
private fun SettingValueDialog(
    title: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    supportingText: String?,
    valueText: (Float) -> String,
    onValueChange: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    var sliderValue by remember { mutableFloatStateOf(value) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(
                    text = valueText(sliderValue),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Slider(
                    value = sliderValue,
                    onValueChange = {
                        sliderValue = it
                        onValueChange(it)
                    },
                    valueRange = valueRange,
                    steps = steps,
                    modifier = Modifier.padding(top = 8.dp),
                )
                if (supportingText != null) {
                    Text(
                        supportingText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        },
    )
}

/** 功能按钮列表：右侧手柄按住上下拖动即可排序。 */
@Composable
fun PopupActionList(
    config: PopupActionConfig,
    onChange: (PopupActionConfig) -> Unit,
) {
    val density = LocalDensity.current
    val fallbackRowPx = with(density) { 56.dp.toPx() }
    var rowHeightPx by remember { mutableFloatStateOf(0f) }
    val step = if (rowHeightPx > 0f) rowHeightPx else fallbackRowPx

    var dragging by remember { mutableStateOf<PopupAction?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val currentConfig by rememberUpdatedState(config)
    val currentOnChange by rememberUpdatedState(onChange)

    Column {
        config.order.forEach { action ->
            key(action.id) {
                val isDragging = dragging == action
                PopupActionRow(
                    action = action,
                    enabled = config.isEnabled(action),
                    dragging = isDragging,
                    onToggle = { onChange(config.toggled(action)) },
                    modifier = Modifier
                        .onSizeChanged { if (rowHeightPx <= 0f) rowHeightPx = it.height.toFloat() }
                        .zIndex(if (isDragging) 1f else 0f)
                        .offset { IntOffset(0, if (isDragging) dragOffset.roundToInt() else 0) }
                        .graphicsLayer {
                            if (isDragging) {
                                scaleX = 1.03f
                                scaleY = 1.03f
                            }
                        },
                    dragModifier = Modifier.pointerInput(action.id) {
                        var accumulated = 0f
                        detectDragGestures(
                            onDragStart = {
                                dragging = action
                                dragOffset = 0f
                                accumulated = 0f
                            },
                            onDragEnd = {
                                dragging = null
                                dragOffset = 0f
                            },
                            onDragCancel = {
                                dragging = null
                                dragOffset = 0f
                            },
                        ) { change, dragAmount ->
                            change.consume()
                            accumulated += dragAmount.y
                            dragOffset = accumulated
                            val shift = (accumulated / step).roundToInt()
                            if (shift != 0) {
                                val orderNow = currentConfig.order
                                val from = orderNow.indexOf(action)
                                val to = (from + shift).coerceIn(0, orderNow.lastIndex)
                                if (from >= 0 && from != to) {
                                    val moved = orderNow.toMutableList().apply {
                                        removeAt(from)
                                        add(to, action)
                                    }
                                    currentOnChange(currentConfig.copy(order = moved))
                                    accumulated -= (to - from) * step
                                    dragOffset = accumulated
                                }
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun PopupActionRow(
    action: PopupAction,
    enabled: Boolean,
    dragging: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    dragModifier: Modifier = Modifier,
) {
    ListItem(
        modifier = modifier,
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        headlineContent = { Text(action.label) },
        leadingContent = { Icon(popupActionIcon(action), null) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = enabled, onCheckedChange = onToggle)
                Spacer(Modifier.width(4.dp))
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(MaterialTheme.shapes.small)
                        .then(dragModifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Menu,
                        contentDescription = "拖动排序",
                        tint = if (dragging) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
    )
}

private fun popupActionIcon(action: PopupAction): ImageVector = when (action) {
    PopupAction.Copy -> LocalIcons.ContentCopy
    PopupAction.Search -> Icons.Rounded.Search
    PopupAction.Share -> Icons.Rounded.Share
    PopupAction.Close -> Icons.Rounded.Close
}
