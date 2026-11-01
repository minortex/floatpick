package io.github.minortex.floatpick

import androidx.compose.foundation.Image
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.layout.ContentScale
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** 卡片外围留给阴影的 padding(dp)，OverlayController 需要按它算窗口大小。 */
const val POPUP_SHADOW_PADDING_DP = 26

// 取词卡片的 tab 序号（框选模式下依次是 无障碍文字 / OCR / 图片）。
private const val TAB_TEXT = 0
private const val TAB_OCR = 1
private const val TAB_IMAGE = 2

/** 复制后 / 取词后弹出的 MD3 操作卡片。 */
@Composable
fun PopupCard(
    /** 每次弹出递增：用于重置倒计时 / tab 等随卡片复用的状态。 */
    popupId: Long = 0L,
    text: String,
    fromClipboard: Boolean,
    /** OCR 兜底时带回来的裁剪图；非 null 时取词卡片提供「文字/图片」切换。 */
    image: ImageBitmap? = null,
    /**
     * 框选模式：非 null 时显示「文字 / OCR / 图片」三个 tab。
     * 点选取词时为 null，只显示「文字（/ 图片）」。
     */
    ocrText: String? = null,
    /** 截图 / OCR 失败原因；非 null 时在「OCR」「图片」栏显示原因文字，而不是黑图 / 空白。 */
    error: String? = null,
    /** OCR 兜底时先弹占位卡片：true 表示正在识别，文字区显示「识别中…」并禁用按钮。 */
    recognizing: Boolean = false,
    /** 复制弹窗自动关闭秒数；<= 0 时不自动关闭、也不显示倒计时。 */
    autoHideSeconds: Int = 5,
    /** 复制弹窗额外高度：卡片上下各加的 dp。 */
    clipboardHeightDp: Int = 4,
    /** 取词弹窗文字区最大高度(dp)：超过就在卡片内滚动，不截断。 */
    maxTextHeightDp: Int = 320,
    onCopyText: (String) -> Unit,
    onSearchText: (String) -> Unit,
    onShareText: (String) -> Unit,
    /** 文字里的链接被点按：用浏览器打开该 url。 */
    onOpenUrl: (String) -> Unit,
    /** 有图片时：把图片本身复制进剪贴板；null 表示当前不能复制图片。 */
    onCopyImage: (() -> Unit)? = null,
    /** 有图片时：分享图片本身；null 表示当前不能分享图片。 */
    onShareImage: (() -> Unit)? = null,
    /** 有图片时：以图搜图；null 表示当前不可用。 */
    onSearchImage: (() -> Unit)? = null,
    /** 剪贴板弹窗：点文字区域时展开成完整取词卡片；null 表示不可点。 */
    onOpenClipboardText: (() -> Unit)? = null,
    /** 功能按钮的排序 + 开关配置。 */
    actions: PopupActionConfig = PopupActionConfig(),
    onClose: () -> Unit,
) {
    Box(
        modifier = Modifier
            // 给阴影留出绘制空间，否则会被 ComposeView 裁掉（看起来"啪一下"没阴影）。
            .padding(POPUP_SHADOW_PADDING_DP.dp)
            .fillMaxWidth()
            .shadow(
                elevation = 16.dp,
                shape = MaterialTheme.shapes.large,
                clip = false,
            )
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surface),
    ) {
        if (fromClipboard) {
            ClipboardBar(
                popupId = popupId,
                text = text,
                autoHideSeconds = autoHideSeconds,
                clipboardHeightDp = clipboardHeightDp,
                onOpenText = onOpenClipboardText,
                onSearch = { onSearchText(text) },
                onShare = { onShareText(text) },
                actions = actions,
                onClose = onClose,
            )
        } else {
            PickBody(
                popupId = popupId,
                text = text,
                image = image,
                ocrText = ocrText,
                error = error,
                recognizing = recognizing,
                maxTextHeightDp = maxTextHeightDp,
                onCopyText = onCopyText,
                onSearchText = onSearchText,
                onShareText = onShareText,
                onOpenUrl = onOpenUrl,
                onCopyImage = onCopyImage,
                onSearchImage = onSearchImage,
                onShareImage = onShareImage,
                actions = actions,
                onClose = onClose,
            )
        }
    }
}

/** 复制弹窗：单行 —— 图标 + 文字(截断) + 功能按钮(靠右) + 倒计时。 */
@Composable
private fun ClipboardBar(
    popupId: Long,
    text: String,
    autoHideSeconds: Int,
    clipboardHeightDp: Int,
    onOpenText: (() -> Unit)?,
    onSearch: () -> Unit,
    onShare: () -> Unit,
    actions: PopupActionConfig,
    onClose: () -> Unit,
) {
    // 按设置倒计时后自动关闭（0 = 不自动关闭）。
    var secondsLeft by remember(popupId) { mutableStateOf(autoHideSeconds) }
    if (autoHideSeconds > 0) {
        LaunchedEffect(popupId, autoHideSeconds) {
            while (secondsLeft > 0) {
                delay(1000L)
                secondsLeft -= 1
            }
            onClose()
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = 12.dp,
                end = 4.dp,
                top = clipboardHeightDp.coerceAtLeast(0).dp,
                bottom = clipboardHeightDp.coerceAtLeast(0).dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 图标 + 文字整块可点：点开就是完整取词卡片（可滚动 / 可选中 / 可复制）。
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(MaterialTheme.shapes.small)
                .clickable(enabled = onOpenText != null) { onOpenText?.invoke() }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = LocalIcons.ContentCopy,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        // 复制栏没有独立的「复制」按钮（点文字行即可展开完整卡片），
        // 其余按钮按用户配置的顺序 / 开关渲染。
        actions.visible.forEach { action ->
            when (action) {
                PopupAction.Search -> CompactAction(onSearch, Icons.Rounded.Search, "搜索")
                PopupAction.Share -> CompactAction(onShare, Icons.Rounded.Share, "分享")
                PopupAction.Close -> CompactAction(onClose, Icons.Rounded.Close)
                PopupAction.Copy -> Unit
            }
        }
        if (autoHideSeconds > 0) {
            Text(
                text = "${secondsLeft}s",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}

/** 取词卡片：点选=文字(+图片)；框选=文字 / OCR / 图片 三个 tab。 */
@Composable
private fun PickBody(
    popupId: Long,
    text: String,
    image: ImageBitmap?,
    ocrText: String?,
    error: String?,
    recognizing: Boolean,
    maxTextHeightDp: Int,
    onCopyText: (String) -> Unit,
    onSearchText: (String) -> Unit,
    onShareText: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onCopyImage: (() -> Unit)?,
    onSearchImage: (() -> Unit)?,
    onShareImage: (() -> Unit)?,
    actions: PopupActionConfig,
    onClose: () -> Unit,
) {
    val rectMode = ocrText != null
    // tab 集合：文字有内容（或没有别的可显示）时才出现；框选才有 OCR tab；
    // 有截图、或截图/OCR 失败（error != null）时才有图片 tab。
    // OCR 关闭时 ocrText == null，于是没有 OCR tab，但截图回来的图片 tab 仍在。
    val tabs = buildList {
        val hasOther = rectMode || image != null || error != null
        if (text.isNotBlank() || !hasOther) add(TAB_TEXT)
        if (rectMode) add(TAB_OCR)
        if (image != null || error != null) add(TAB_IMAGE)
    }
    val preferredTab = when {
        TAB_TEXT in tabs && text.isNotBlank() -> TAB_TEXT
        TAB_OCR in tabs && (recognizing || !ocrText.isNullOrBlank()) -> TAB_OCR
        // 失败时优先落在能显示原因的 tab 上，别停在黑图。
        error != null && TAB_OCR in tabs -> TAB_OCR
        error != null && TAB_IMAGE in tabs -> TAB_IMAGE
        TAB_IMAGE in tabs -> TAB_IMAGE
        else -> tabs.first()
    }
    // 同一张卡片内保持用户当前 tab；OCR / 截图异步补数据时不要自动切走。
    var pickedTab by remember(popupId) { mutableIntStateOf(preferredTab) }
    val current = if (pickedTab in tabs) pickedTab else preferredTab
    val onImage = current == TAB_IMAGE
    val currentText = when (current) {
        TAB_OCR -> ocrText.orEmpty()
        // 图片 tab 本身没有文字内容；无图时由下面的 error / 占位文案决定，
        // 绝不能回退成文字 tab 的内容。
        TAB_IMAGE -> ""
        else -> text
    }
    val headerLabel = when (current) {
        TAB_OCR -> "OCR"
        TAB_IMAGE -> "图片"
        else -> "取词"
    }
    val copyLabel = if (onImage) "复制图片" else "复制"
    val shareLabel = if (onImage) "分享图片" else "分享"
    val searchLabel = if (onImage) "搜图" else "搜索"
    // 当前 tab 有没有可操作的内容：图片 tab 要有图，文字 / OCR tab 要有文字。
    // 失败态（没图 / 没识别出文字）时按钮应禁用，避免对空内容做操作。
    val hasContent = when (current) {
        TAB_IMAGE -> image != null
        TAB_OCR -> !ocrText.isNullOrBlank()
        else -> text.isNotBlank()
    }
    // 持有当前文字的 TextView，点「复制」时读它有没有选中片段。
    val textHolder = remember { SelectionHolder() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = if (onImage) LocalIcons.Image else Icons.Rounded.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = headerLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            if (recognizing && current == TAB_OCR) {
                Spacer(Modifier.width(6.dp))
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (tabs.size > 1) {
                Spacer(Modifier.weight(1f))
                tabs.forEachIndexed { i, t ->
                    if (i > 0) Spacer(Modifier.width(4.dp))
                    TabChip(tabLabel(t), current == t) { pickedTab = t }
                }
            }
        }

        when {
            onImage && image != null -> Image(
                bitmap = image,
                contentDescription = null,
                // 按宽铺满，但限制最大高度：大截图按原比例太高时会被整体缩到框内，
                // 否则会把下面的功能按钮顶出屏幕。
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .heightIn(max = maxTextHeightDp.dp)
                    .clip(MaterialTheme.shapes.medium),
            )
            else -> SelectableText(
                text = currentText.ifBlank {
                    when {
                        // 截图 / OCR 失败：明确显示原因，而不是空白或黑图。
                        error != null -> error
                        onImage -> "（没有图片）"
                        // 点选只有文字 tab；框选时只有 OCR tab 才代表"识别中"。
                        recognizing && (!rectMode || current == TAB_OCR) -> "识别中…"
                        current == TAB_OCR -> "（未识别到文字）"
                        else -> "（没有文字）"
                    }
                },
                holder = textHolder,
                onOpenLink = onOpenUrl,
                // 只给最大高度，滚动交给 BasicTextField 自己：
                // 这样拖动选区手柄到边缘时，文本框会跟着自动滚动。
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .heightIn(max = maxTextHeightDp.dp),
            )
        }

        Row(
            modifier = Modifier.padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // 按用户配置的顺序 / 开关渲染功能按钮。
            actions.visible.forEach { action ->
                when (action) {
                    PopupAction.Copy -> TextButton(enabled = hasContent && !(recognizing && current == TAB_OCR), onClick = {
                        if (onImage) {
                            onCopyImage?.invoke()
                        } else {
                            // 有选中就只复制选中的部分，没选就复制整段。
                            val selected = textHolder.selectedText()
                            onCopyText(selected.ifEmpty { currentText })
                        }
                    }) {
                        Icon(if (onImage) LocalIcons.Image else LocalIcons.ContentCopy, null)
                        Spacer(Modifier.width(4.dp))
                        Text(copyLabel)
                    }

                    PopupAction.Search -> {
                        val search = if (onImage) onSearchImage else ({ onSearchText(currentText) })
                        if (search != null) {
                            TextButton(enabled = hasContent && !(recognizing && current == TAB_OCR), onClick = search) {
                                Icon(Icons.Rounded.Search, null)
                                Spacer(Modifier.width(4.dp))
                                Text(searchLabel)
                            }
                        }
                    }

                    PopupAction.Share -> TextButton(enabled = hasContent && !(recognizing && current == TAB_OCR), onClick = {
                        if (onImage) onShareImage?.invoke() else onShareText(currentText)
                    }) {
                        Icon(Icons.Rounded.Share, null)
                        Spacer(Modifier.width(4.dp))
                        Text(shareLabel)
                    }

                    PopupAction.Close -> TextButton(onClick = onClose) {
                        Icon(Icons.Rounded.Close, null)
                    }
                }
            }
        }
    }
}

private fun tabLabel(tab: Int): String = when (tab) {
    TAB_OCR -> "OCR"
    TAB_IMAGE -> "图片"
    else -> "文字"
}

/** 记录当前只读文本框的选中范围，好在点「复制」时取出选中的那段。 */
private class SelectionHolder {
    private var text: String = ""
    private var start: Int = -1
    private var end: Int = -1

    fun update(value: TextFieldValue) {
        text = value.text
        start = value.selection.start
        end = value.selection.end
    }

    /** 有选中就返回选中文字，否则返回空串。 */
    fun selectedText(): String {
        if (start < 0 || end <= start || start >= text.length) return ""
        return text.substring(start, end.coerceAtMost(text.length))
    }
}

/**
 * 可长按选中、两端带拖动柄的文字。
 *
 * 用只读的 BasicTextField：Compose 会自己画选中高亮和两端的拖动柄
 * （原生 TextView 挂在 overlay 窗口里不画柄），同时 selection 能从
 * TextFieldValue 里读到，点「复制」就能只复制选中的部分。
 * 高度约束和滚动由外层 Compose Column 负责。
 */
@Composable
private fun SelectableText(
    text: String,
    holder: SelectionHolder,
    onOpenLink: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val linkColor = MaterialTheme.colorScheme.primary
    // 自动识别文字里的链接（http(s):// 或 www. 开头）。
    val links = remember(text) { findLinks(text) }
    // 文字变了（切 tab / 换内容）就重建状态，选中范围一起重置。
    // 链接用 SpanStyle（主题色 + 下划线）高亮，随 TextFieldValue 一起渲染。
    var value by remember(text, links, linkColor) {
        mutableStateOf(TextFieldValue(buildLinkedText(text, links, linkColor)))
    }
    SideEffect { holder.update(value) }

    // 最近一次排版结果，用来把点按坐标换算成字符下标，判断是否点中链接。
    var layout by remember(text) { mutableStateOf<TextLayoutResult?>(null) }

    BasicTextField(
        value = value,
        onValueChange = {
            value = it
            holder.update(it)
        },
        readOnly = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(
            color = MaterialTheme.colorScheme.onSurface,
        ),
        cursorBrush = SolidColor(Color.Transparent),
        onTextLayout = { layout = it },
        modifier = modifier.pointerInput(text) {
            if (links.isEmpty()) return@pointerInput
            // 只拦截「点按落在链接上」这一种手势：抬起时若命中链接，就消费掉这次
            // 抬起（文本框不会把它当成放置光标），改为打开链接；拖动 / 长按选字
            // （移动超过 touchSlop）则不拦截，交给文本框原本的选择逻辑。
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                var isTap = true
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                        isTap = false
                    }
                    if (!change.pressed) {
                        if (isTap) {
                            val lr = layout
                            val link = lr?.linkAt(change.position, links)
                            if (link != null) {
                                onOpenLink(link.url)
                                change.consume()
                            }
                        }
                        break
                    }
                }
            }
        },
    )
}

/** 文本里的一个链接：字符区间 [range] + 实际要打开的 url。 */
private class TextLink(val range: IntRange, val url: String)

/**
 * 点按位置是否真的落在某个链接的**字形包围盒**内。
 *
 * 不能用 [TextLayoutResult.getOffsetForPosition]：它只会给出"最近的字符"，
 * 点在链接右侧空白、或上下紧贴那一行时也会落到链接首尾字符上，导致误触发。
 * 这里逐个字符取包围盒做命中判定，范围就贴在链接本身，不会外扩。
 */
private fun TextLayoutResult.linkAt(position: Offset, links: List<TextLink>): TextLink? {
    val length = layoutInput.text.length
    for (link in links) {
        val start = link.range.first.coerceIn(0, (length - 1).coerceAtLeast(0))
        val end = link.range.last.coerceIn(0, (length - 1).coerceAtLeast(0))
        if (start > end) continue
        for (i in start..end) {
            val box = getBoundingBox(i)
            if (position.x >= box.left && position.x <= box.right &&
                position.y >= box.top && position.y <= box.bottom
            ) {
                return link
            }
        }
    }
    return null
}

// 识别 http(s):// 与 www. 开头的链接。捡词文本里最常见，误报低；
// 排除空白、尖括号、引号以及 CJK 标点 / 全角区，避免把后面中文一起吞进去。
private val LINK_REGEX = Regex(
    """(?i)(?:https?://|www\.)[^\s<>"'\u3000-\u303F\uFF00-\uFFEF]+""",
)

private fun findLinks(text: String): List<TextLink> {
    if (text.isEmpty()) return emptyList()
    return LINK_REGEX.findAll(text).mapNotNull { m ->
        // 去掉链接尾部的标点（句号、逗号、右括号等），这些通常不属于链接本体。
        val raw = m.value.trimEnd(
            '.', ',', ';', ':', '!', '?', ')', ']', '}', '。', '，', '；', '：', '！', '？', '、',
        )
        if (raw.isEmpty()) return@mapNotNull null
        val start = m.range.first
        val url = if (raw.startsWith("www.", ignoreCase = true)) "http://$raw" else raw
        TextLink(start until start + raw.length, url)
    }.toList()
}

/** 把 [text] 原样输出，并给 [links] 区间加上主题色 + 下划线样式（自动高亮）。 */
private fun buildLinkedText(text: String, links: List<TextLink>, linkColor: Color): AnnotatedString =
    buildAnnotatedString {
        append(text)
        links.forEach { link ->
            addStyle(
                SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
                link.range.first,
                link.range.last + 1,
            )
        }
    }

/** 复制栏专用：比 TextButton 矮很多（TextButton 有 48dp 最小触控高度）。 */
@Composable
private fun CompactAction(
    onClick: () -> Unit,
    icon: ImageVector,
    label: String? = null,
) {
    Row(
        modifier = Modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(18.dp))
        if (label != null) {
            Spacer(Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** 取词卡片里的小 tab 胶囊。 */
@Composable
private fun TabChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary
    else MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = fg,
        modifier = Modifier
            .clip(MaterialTheme.shapes.small)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}
