package dev.antigravity.shared.model

/**
 * Pinned in the sidebar: the first conversations, and one row for the rest.
 * Kept in step with the Swift copy (`SidebarPinnedRows.swift`).
 */
public object SidebarPinnedRows {
    /** How many conversations "9 more" stands for. 0: every one has its own row. */
    public fun hiddenCount(total: Int, isOpen: Boolean): Int =
        if (isOpen || total <= UeSpec.Limit.PINNED + 1) 0 else total - UeSpec.Limit.PINNED

    /** What TalkBack says for that row: "9 more pinned conversations, 1 needs you, 2 unread". */
    public fun moreVoice(hiddenCount: Int, counts: SidebarTaskStatusCounts, language: AppLanguage): String =
        (listOf(UeWords.morePinned(hiddenCount, language)) + SidebarSignal.of(counts).map { it.voice(language) })
            .joinToString(language.t(", ", "，"))
}

/** One mark with its number on a line that hides conversations: the "more" row and a folded title. */
public data class SidebarSignal(
    public val filter: SidebarQuickStatusFilter,
    public val count: Int,
) {
    public fun voice(language: AppLanguage): String = when (filter) {
        SidebarQuickStatusFilter.WAITING -> UeWords.conversationsNeedYou(count, language)
        SidebarQuickStatusFilter.FAILED -> UeWords.conversationsFailed(count, language)
        SidebarQuickStatusFilter.RUNNING -> UeWords.conversationsRunning(count, language)
        SidebarQuickStatusFilter.UNREAD_DONE -> UeWords.conversationsUnread(count, language)
    }

    public companion object {
        private val order = listOf(
            SidebarQuickStatusFilter.WAITING,
            SidebarQuickStatusFilter.FAILED,
            SidebarQuickStatusFilter.RUNNING,
            SidebarQuickStatusFilter.UNREAD_DONE,
        )

        /** Only what there is, from left to right. */
        public fun of(counts: SidebarTaskStatusCounts): List<SidebarSignal> =
            order.map { SidebarSignal(it, counts.count(it)) }.filter { it.count > 0 }
    }
}
