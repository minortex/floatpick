package io.github.minortex.floatpick

import android.content.Context

/** 取词卡片 / 复制栏里可配置的功能按钮。 */
enum class PopupAction(val id: String, val label: String) {
    Copy("copy", "复制"),
    Search("search", "搜索"),
    Share("share", "分享"),
    Close("close", "关闭"),
    ;

    companion object {
        /** 默认显示顺序（也是首次启动 / 迁移旧设置时的顺序）。 */
        val DEFAULT_ORDER: List<PopupAction> = listOf(Copy, Search, Share, Close)

        fun fromId(id: String): PopupAction? = entries.firstOrNull { it.id == id }
    }
}

/**
 * 功能按钮的「排序 + 开关」配置。
 *
 * - [order]：按钮从左到右的显示顺序；
 * - [disabled]：被关掉的按钮（不显示）。
 *
 * 两者都持久化在 [Prefs] 里，[load] 时会补上后续版本新增的按钮，
 * 所以升级 App 不会丢用户的排序。
 */
data class PopupActionConfig(
    val order: List<PopupAction> = PopupAction.DEFAULT_ORDER,
    val disabled: Set<PopupAction> = emptySet(),
) {
    /** 按当前顺序返回需要显示的按钮。 */
    val visible: List<PopupAction>
        get() = order.filterNot { it in disabled }

    fun isEnabled(action: PopupAction): Boolean = action !in disabled

    fun isFirst(action: PopupAction): Boolean = order.firstOrNull() == action

    fun isLast(action: PopupAction): Boolean = order.lastOrNull() == action

    /** 把 [action] 在顺序里上/下移动一格（delta = -1 / +1）。 */
    fun moved(action: PopupAction, delta: Int): PopupActionConfig {
        val from = order.indexOf(action)
        if (from < 0) return this
        val to = (from + delta).coerceIn(0, order.lastIndex)
        if (from == to) return this
        val next = order.toMutableList()
        next.removeAt(from)
        next.add(to, action)
        return copy(order = next)
    }

    /** 打开 / 关闭某个按钮。 */
    fun toggled(action: PopupAction): PopupActionConfig =
        copy(disabled = if (action in disabled) disabled - action else disabled + action)

    companion object {
        fun load(ctx: Context): PopupActionConfig {
            val p = Prefs.get(ctx)
            val saved = p.getString(Prefs.POPUP_ACTION_ORDER, null)
                ?.split(',')
                ?.mapNotNull(PopupAction::fromId)
                .orEmpty()
            // 保存的顺序优先，缺失（新增）的按钮按默认顺序补在后面。
            val order = buildList {
                addAll(saved)
                PopupAction.DEFAULT_ORDER.forEach { if (it !in this) add(it) }
            }
            val disabled = p.getStringSet(Prefs.POPUP_ACTIONS_DISABLED, null)
                ?.mapNotNull(PopupAction::fromId)
                ?.toSet()
                .orEmpty()
            return PopupActionConfig(order, disabled)
        }

        fun save(ctx: Context, config: PopupActionConfig) {
            Prefs.get(ctx).edit()
                .putString(Prefs.POPUP_ACTION_ORDER, config.order.joinToString(",") { it.id })
                .putStringSet(Prefs.POPUP_ACTIONS_DISABLED, config.disabled.map { it.id }.toSet())
                .apply()
        }
    }
}
