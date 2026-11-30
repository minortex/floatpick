package io.github.minortex.floatpick

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.inputmethod.InputMethodManager
import android.view.textclassifier.TextClassifier
import android.widget.EditText
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlin.math.abs

/** 卡片外围留给阴影的 padding(dp)，OverlayController 需要按它算窗口大小。 */
const val POPUP_SHADOW_PADDING_DP = 26

// 取词卡片的 tab 序号（框选模式下依次是 无障碍文字 / OCR / 图片）。
private const val TAB_TEXT = 0
private const val TAB_OCR = 1
private const val TAB_IMAGE = 2

/** 剪贴板悬浮条：复制后自动弹出的单行卡片。 */
@Composable
fun ClipboardCard(
    /** 每次弹出递增：用于重置倒计时。 */
    popupId: Long = 0L,
    text: String,
    /** 自动关闭秒数；<= 0 时不自动关闭、也不显示倒计时。 */
    autoHideSeconds: Int = 5,
    /** 卡片上下各加的 dp。 */
    clipboardHeightDp: Int = 4,
    /** 点文字区域时展开成完整取词 Activity；null 表示不可点。 */
    onOpenText: (() -> Unit)? = null,
    onSearch: () -> Unit,
    onShare: () -> Unit,
    /** 功能按钮的排序 + 开关配置。 */
    actions: PopupActionConfig = PopupActionConfig(),
    onClose: () -> Unit,
) {
    CardSurface {
        ClipboardBar(
            popupId = popupId,
            text = text,
            autoHideSeconds = autoHideSeconds,
            clipboardHeightDp = clipboardHeightDp,
            onOpenText = onOpenText,
            onSearch = onSearch,
            onShare = onShare,
            actions = actions,
            onClose = onClose,
        )
    }
}

/**
 * 取词卡片：[PickActivity] 的全屏半透明窗口里居中显示。
 * 点选=文字(+图片)；框选=文字 / OCR / 图片 三个 tab。
 */
@Composable
fun PickCard(
    /** 每次取词递增：用于重置 tab / 文字选择等随卡片复用的状态。 */
    popupId: Long = 0L,
    text: String,
    /** OCR 兜底时带回来的裁剪图；非 null 时提供「文字/图片」切换。 */
    image: ImageBitmap? = null,
    /**
     * 框选模式：非 null 时显示「文字 / OCR / 图片」三个 tab。
     * 点选取词时为 null，只显示「文字（/ 图片）」。
     */
    ocrText: String? = null,
    /** 截图 / OCR 失败原因；非 null 时在「OCR」「图片」栏显示原因文字，而不是黑图 / 空白。 */
    error: String? = null,
    /** OCR 进行中：文字区显示「识别中…」并禁用按钮。 */
    recognizing: Boolean = false,
    /** 文字区最大高度(dp)：超过就在卡片内滚动，不截断。 */
    maxTextHeightDp: Int = 320,
    onCopyText: (String) -> Unit,
    onSearchText: (String) -> Unit,
    onShareText: (String) -> Unit,
    /** 图片 tab 的动作；没有图片时按钮会由 [PickBody] 禁用。 */
    onCopyImage: () -> Unit,
    onShareImage: () -> Unit,
    onSearchImage: () -> Unit,
    /** 功能按钮的排序 + 开关配置。 */
    actions: PopupActionConfig = PopupActionConfig(),
    onClose: () -> Unit,
) {
    CardSurface {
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
            onCopyImage = onCopyImage,
            onSearchImage = onSearchImage,
            onShareImage = onShareImage,
            actions = actions,
            onClose = onClose,
        )
    }
}

/** 带阴影的 MD3 卡片外壳：剪贴板条和取词卡片共用。 */
@Composable
private fun CardSurface(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            // 给阴影留出绘制空间，否则会被窗口裁掉（看起来"啪一下"没阴影）。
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
        content()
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
    val clickHaptic = rememberClickHaptic()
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
                // 用户配置的高度基础上再加 1dp（上下共 +2dp），图标不显得挤。
                top = clipboardHeightDp.coerceAtLeast(0).dp + 1.dp,
                bottom = clipboardHeightDp.coerceAtLeast(0).dp + 1.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 图标 + 文字整块可点：点开就是完整取词卡片（可滚动 / 可选中 / 可复制）。
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(MaterialTheme.shapes.small)
                .clickable(enabled = onOpenText != null) {
                    clickHaptic()
                    onOpenText?.invoke()
                }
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
                PopupAction.Close -> CompactAction(onClose, Icons.Rounded.Close, "关闭")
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
    onCopyImage: () -> Unit,
    onSearchImage: () -> Unit,
    onShareImage: () -> Unit,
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
    // 用户没手动切过 tab 时跟随 preferredTab：OCR 结果晚到时（点选先显示图片）
    // 自动回到文字栏，而不是把用户留在裁剪图上。
    var userPickedTab by remember(popupId) { mutableStateOf(false) }
    var pickedTab by remember(popupId) { mutableIntStateOf(preferredTab) }
    val current = when {
        !userPickedTab -> preferredTab
        pickedTab in tabs -> pickedTab
        else -> preferredTab
    }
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
    // 持有当前的系统 EditText，点「复制」时读选中片段 / 用户改过的全文。
    val textHolder = remember { TextEditorHolder() }
    // 底部按钮点击统一给一下系统轻触反馈。
    val clickHaptic = rememberClickHaptic()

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
                    TabChip(tabLabel(t), current == t) {
                        userPickedTab = true
                        pickedTab = t
                    }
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
            else -> SystemTextEditor(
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
                // 占位文案（识别中 / 没有文字）不允许编辑，有内容时才是可编辑的系统输入框。
                editable = hasContent,
                holder = textHolder,
                // 只给最大高度，滚动交给 EditText 自己：
                // 这样拖动选区手柄到边缘时，文本框会跟着自动滚动。
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .heightIn(max = maxTextHeightDp.dp),
            )
        }

        if (!onImage && textHolder.editing) {
            // 编辑态：底部按钮换成撤销 / 重做 / 取消编辑 / 确认。
            Row(
                modifier = Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                EditAction(LocalIcons.Undo, "撤销", textHolder.canUndo) { textHolder.undo() }
                EditAction(LocalIcons.Redo, "重做", textHolder.canRedo) { textHolder.redo() }
                EditAction(Icons.Rounded.Close, "取消编辑", true) { textHolder.cancelEdit() }
                EditAction(Icons.Rounded.Check, "确认", true) { textHolder.confirmEdit() }
            }
        } else {
            Row(
                modifier = Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                // 按用户配置的顺序 / 开关渲染功能按钮。
                actions.visible.forEach { action ->
                    when (action) {
                        PopupAction.Copy -> TextButton(
                            enabled = hasContent && !(recognizing && current == TAB_OCR),
                            onClick = {
                                clickHaptic()
                                if (onImage) {
                                    onCopyImage()
                                } else {
                                    // 有选中就只复制选中的部分，没选就复制整段（含用户改过的内容）。
                                    onCopyText(textHolder.selectedOrAll().ifEmpty { currentText })
                                }
                            },
                        ) {
                            Icon(if (onImage) LocalIcons.Image else LocalIcons.ContentCopy, null)
                            Spacer(Modifier.width(4.dp))
                            Text(copyLabel)
                        }

                        PopupAction.Search -> TextButton(
                            enabled = hasContent && !(recognizing && current == TAB_OCR),
                            onClick = {
                                clickHaptic()
                                if (onImage) {
                                    onSearchImage()
                                } else {
                                    // 有选中就搜选中的部分，没选就搜整段（含用户改过的内容）。
                                    onSearchText(textHolder.selectedOrAll().ifEmpty { currentText })
                                }
                            },
                        ) {
                            Icon(Icons.Rounded.Search, null)
                            Spacer(Modifier.width(4.dp))
                            Text(searchLabel)
                        }

                        PopupAction.Share -> TextButton(
                            enabled = hasContent && !(recognizing && current == TAB_OCR),
                            onClick = {
                                clickHaptic()
                                if (onImage) {
                                    onShareImage()
                                } else {
                                    // 有选中就分享选中的部分，没选就分享整段（含用户改过的内容）。
                                    onShareText(textHolder.selectedOrAll().ifEmpty { currentText })
                                }
                            },
                        ) {
                            Icon(Icons.Rounded.Share, null)
                            Spacer(Modifier.width(4.dp))
                            Text(shareLabel)
                        }

                        PopupAction.Close -> TextButton(onClick = {
                            clickHaptic()
                            onClose()
                        }) {
                            Icon(Icons.Rounded.Close, null)
                        }
                    }
                }
            }
        }
    }
}

/** 编辑态下的小图标按钮：撤销 / 重做 / 取消编辑 / 确认。 */
@Composable
private fun EditAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val clickHaptic = rememberClickHaptic()
    IconButton(
        onClick = {
            clickHaptic()
            onClick()
        },
        enabled = enabled,
        // 和旁边的 TextButton 一致：可用时用主题主色，禁用时按内容色置灰。
        colors = IconButtonDefaults.iconButtonColors(
            contentColor = MaterialTheme.colorScheme.primary,
            disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        ),
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(22.dp))
    }
}

private fun tabLabel(tab: Int): String = when (tab) {
    TAB_OCR -> "OCR"
    TAB_IMAGE -> "图片"
    else -> "文字"
}

/**
 * 持有当前的系统 EditText：点「复制」时读取选中片段 / 用户改过的全文，
 * 同时把「正在编辑 / 能否撤销重做」暴露成 Compose 状态，好切换底部按钮。
 *
 * 撤销 / 重做自己维护一份文本快照栈（EditText 的撤销历史没有公开的查询接口，
 * 拿不到「现在能不能撤销」），按钮因此能正确置灰。
 */
private class TextEditorHolder {
    var editor: EditText? = null

    /** 外部最后一次写入的原文；「取消编辑」时用它还原。 */
    private var original: String = ""
    private var lastCommitted: String = ""
    private val undoStack = ArrayDeque<String>()
    private val redoStack = ArrayDeque<String>()

    var editing by mutableStateOf(false)
    var canUndo by mutableStateOf(false)
    var canRedo by mutableStateOf(false)

    fun currentText(): String = editor?.text?.toString().orEmpty()

    /** 有选中就返回选中文字，否则返回全文。 */
    fun selectedOrAll(): String {
        val et = editor ?: return ""
        val t = et.text ?: return ""
        val start = et.selectionStart
        val end = et.selectionEnd
        if (start in 0 until end && end <= t.length) return t.subSequence(start, end).toString()
        return t.toString()
    }

    /** 外部写入新内容（切 tab / 新取词 / OCR 结果）：重置编辑历史。须在 setText 之前调用。 */
    fun setOriginal(text: String) {
        original = text
        lastCommitted = text
        undoStack.clear()
        redoStack.clear()
        refresh()
    }

    /** 用户编辑产生的文本变化：记一条撤销快照。 */
    fun onTextChanged(newText: String) {
        if (newText == lastCommitted) return
        // 文字真的变了才进入编辑态（例如用系统工具条粘贴 / 硬件键盘输入）。
        editing = true
        undoStack.addLast(lastCommitted)
        while (undoStack.size > MAX_HISTORY) undoStack.removeFirst()
        redoStack.clear()
        lastCommitted = newText
        refresh()
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(lastCommitted)
        apply(prev)
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(lastCommitted)
        apply(next)
    }

    /** 保留改动，退出编辑态（回到复制 / 搜索 / 分享）。 */
    fun confirmEdit() {
        editor?.let {
            hideIme(it)
            it.clearFocus()
        }
        editing = false
    }

    /** 丢弃改动，还原成取词原文。 */
    fun cancelEdit() {
        editor?.let {
            lastCommitted = original
            it.setText(original)
            it.setSelection(0)
            hideIme(it)
            it.clearFocus()
        }
        undoStack.clear()
        redoStack.clear()
        refresh()
        editing = false
    }

    private fun apply(value: String) {
        // 先更新 lastCommitted，setText 触发的 watcher 才不会把旧值再记一遍。
        lastCommitted = value
        editor?.setText(value)
        editor?.setSelection(value.length)
        refresh()
    }

    private fun refresh() {
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
    }

    private companion object {
        const val MAX_HISTORY = 100
    }
}

private fun hideIme(et: EditText) {
    val imm = et.context.getSystemService(InputMethodManager::class.java)
    imm?.hideSoftInputFromWindow(et.windowToken, 0)
}

private fun editorInputType(editable: Boolean): Int =
    if (!editable) {
        InputType.TYPE_NULL
    } else {
        InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    }

/**
 * 取词卡片自己的 EditText：长按只选字（不弹输入法），单击才弹输入法；
 * 关掉系统智能选择；拖选时补上系统的手柄振动。
 */
private class PickEditText(context: Context) : EditText(context) {
    /** 用户单击文字、准备输入时回调：只有这时才进入编辑态（长按选字不算）。 */
    var onStartEditing: (() -> Unit)? = null

    private var lastHapticAt = 0L

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downAt = 0L
    private var downX = 0f
    private var downY = 0f
    private var tapCandidate = false

    init {
        // 关掉系统智能选择（TextClassifier）。默认情况下长按选词后，Editor 会先把
        // 选中文字丢给 TextClassifier 异步做分词 / 实体识别（超时 200ms，首次初始化
        // 500ms，慢的机型更久），拿到结果才创建 ActionMode 和悬浮工具条——表现就是
        // 选完要等一会菜单才弹出来；识别出的「智能动作」还会按内容增删菜单项（打电话 /
        // 地图 / 翻译…），于是每次菜单的顺序 / 数量都不一样。
        // NO_OP 让 Editor 走同步路径：选完立刻弹菜单，菜单固定为系统自带的
        // 剪切 / 复制 / 粘贴 / 分享 / 全选（顺序由系统的 order 值固定）。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            setTextClassifier(TextClassifier.NO_OP)
        }
        // 原生 EditText 在获得焦点时会弹输入法：长按选词（Editor.startActionModeInternal）
        // 和单击抬手（TextView.onTouchEvent）都会触发，所以长按也在弹。关掉这个自动行为，
        // 长按就只拉选区；单击由下面的 onTouchEvent 显式弹键盘。
        showSoftInputOnFocus = false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        // 先交给 EditText 处理（放光标 / 长按选词 / 滚动），再判断这是不是一次单击。
        val handled = super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downAt = event.eventTime
                downX = event.x
                downY = event.y
                tapCandidate = true
            }
            MotionEvent.ACTION_POINTER_DOWN -> tapCandidate = false
            MotionEvent.ACTION_MOVE -> {
                if (tapCandidate &&
                    (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop)
                ) {
                    tapCandidate = false
                }
            }
            MotionEvent.ACTION_UP -> {
                // 超过长按阈值才抬手的情况（长按选词）不算单击；短按才弹输入法。
                val elapsed = event.eventTime - downAt
                if (tapCandidate && elapsed in 0L until ViewConfiguration.getLongPressTimeout().toLong()) {
                    showIme()
                }
                tapCandidate = false
            }
            MotionEvent.ACTION_CANCEL -> tapCandidate = false
        }
        return handled
    }

    private fun showIme() {
        if (!isFocused) requestFocus()
        if (!isFocused) return
        onStartEditing?.invoke()
        val imm = context.getSystemService(InputMethodManager::class.java) ?: return
        // 和 TextView 自己弹键盘前的处理一致：先告诉 IME 这是一次点击。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) imm.viewClicked(this)
        imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
    }

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        // 拖手柄 / 长按选词时选区非空；点一下只移动光标，不振动。
        if (selStart == selEnd) return
        val now = SystemClock.uptimeMillis()
        if (now - lastHapticAt < HAPTIC_INTERVAL_MS) return
        lastHapticAt = now
        performHapticFeedback(HapticFeedbackConstants.TEXT_HANDLE_MOVE)
    }

    private companion object {
        /** 约 30 次/秒：跟手，但不至于把振动连成一片。 */
        const val HAPTIC_INTERVAL_MS = 30L
    }
}

/**
 * 系统编辑控件（EditText）。
 *
 * 取词结果以前用只读的 Compose 文本框画选区和拖动柄，编辑体验始终不如原生；
 * 这里直接嵌 [EditText]：选区手柄、复制 / 全选工具条、输入法都是平台的，
 * 取到的文字也能直接改，再点「复制」复制选中片段或整段。
 * 高度约束和滚动由 EditText 自己负责。
 */
@Composable
private fun SystemTextEditor(
    text: String,
    editable: Boolean,
    holder: TextEditorHolder,
    modifier: Modifier = Modifier,
) {
    val textColor = MaterialTheme.colorScheme.onSurface.toArgb()
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            PickEditText(ctx).apply {
                background = null
                setPadding(0, 0, 0, 0)
                includeFontPadding = false
                gravity = android.view.Gravity.TOP or android.view.Gravity.START
                isSingleLine = false
                setTextColor(textColor)
                textSize = 16f
                setLineSpacing(0f, 1.2f)
                isVerticalScrollBarEnabled = true
                holder.editor = this
                // 编辑态由“点击要输入 / 文字被改”驱动，而不是 focus：
                // 长按选字也会 focus，但只应出选区，底部仍是复制 / 搜索 / 分享。
                onStartEditing = { holder.editing = true }
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(s: Editable?) =
                        holder.onTextChanged(s?.toString().orEmpty())
                })
            }
        },
        update = { et ->
            val type = editorInputType(editable)
            if (et.inputType != type) et.inputType = type
            if (et.isFocusable != editable) {
                et.isFocusable = editable
                et.isFocusableInTouchMode = editable
            }
            // 只在内容真的换了（切 tab / 新一次取词 / OCR 结果到达）时重置，
            // 不覆盖用户正在编辑的文字。
            if (et.tag != text) {
                et.tag = text
                holder.setOriginal(text)
                et.setText(text)
            }
        },
    )
}

/**
 * 按钮点击统一用系统的轻触反馈：不需要 VIBRATE 权限，
 * HyperOS 会按系统“触感反馈”开关和强度档位播放。
 */
@Composable
private fun rememberClickHaptic(): () -> Unit {
    val view = LocalView.current
    return remember(view) {
        { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
    }
}

/** 复制栏专用：只显示图标，比 TextButton 矮很多（TextButton 有 48dp 最小触控高度）。 */
@Composable
private fun CompactAction(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String,
) {
    val clickHaptic = rememberClickHaptic()
    Row(
        modifier = Modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .clickable {
                clickHaptic()
                onClick()
            }
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(20.dp))
    }
}

/** 取词卡片里的小 tab 胶囊。 */
@Composable
private fun TabChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary
    else MaterialTheme.colorScheme.onSurfaceVariant
    val clickHaptic = rememberClickHaptic()
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = fg,
        modifier = Modifier
            .clip(MaterialTheme.shapes.small)
            .background(bg)
            .clickable {
                clickHaptic()
                onClick()
            }
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}
