package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Same cases as the Swift copy, `SidebarPinnedRowsTests`. */
class SidebarPinnedRowsTest {
    private val en = AppLanguage.ENGLISH
    private val zh = AppLanguage.ZH_HANS

    @Test
    fun fiveThenARowForTheRest() {
        assertEquals(5, UeSpec.Limit.PINNED)
        val hidden = listOf(0, 1, 5, 6, 7, 14, 30).associateWith { SidebarPinnedRows.hiddenCount(it, isOpen = false) }
        assertEquals(mapOf(0 to 0, 1 to 0, 5 to 0, 6 to 0, 7 to 2, 14 to 9, 30 to 25), hidden)
    }

    @Test
    fun nothingIsHiddenOnceItIsOpen() {
        for (total in listOf(5, 6, 14, 30)) assertEquals(0, SidebarPinnedRows.hiddenCount(total, isOpen = true), "$total")
    }

    @Test
    fun theMoreRowSaysWhatItHides() {
        assertEquals("9 more", UeWords.more(9, en))
        assertEquals("还有 9 条", UeWords.more(9, zh))

        val counts = SidebarTaskStatusCounts(waitingCount = 1, unreadDoneCount = 2)
        assertEquals("9 more pinned conversations, 1 needs you, 2 unread", SidebarPinnedRows.moreVoice(9, counts, en))
        assertEquals("还有 9 条已置顶对话，1 条等你处理，2 条未读", SidebarPinnedRows.moreVoice(9, counts, zh))
        assertEquals("2 more pinned conversations", SidebarPinnedRows.moreVoice(2, SidebarTaskStatusCounts.EMPTY, en))
    }

    @Test
    fun signalsStandInOneOrderAndLeaveOutWhatThereIsNot() {
        val all = SidebarTaskStatusCounts(runningCount = 3, waitingCount = 2, unreadDoneCount = 4, failedCount = 1)
        assertEquals(
            listOf("2 need you", "1 failed", "3 running", "4 unread"),
            SidebarSignal.of(all).map { it.voice(en) },
        )
        assertEquals(
            listOf("2 条等你处理", "1 条失败", "3 条运行中", "4 条未读"),
            SidebarSignal.of(all).map { it.voice(zh) },
        )
        assertEquals(
            listOf(SidebarSignal(SidebarQuickStatusFilter.RUNNING, 1)),
            SidebarSignal.of(SidebarTaskStatusCounts(runningCount = 1)),
        )
        assertEquals(emptyList(), SidebarSignal.of(SidebarTaskStatusCounts.EMPTY))
    }

    @Test
    fun aLostComputerTakesTheMarkOfWhatRanOrWaited() {
        fun mark(status: CortexStepStatus, isUnread: Boolean = false, hasFailedSend: Boolean = false) =
            SidebarTaskStatusHelper.classifyConversation(
                status = status,
                isUnread = isUnread,
                hasFailedSend = hasFailedSend,
                isConnected = false,
            )
        assertNull(mark(CortexStepStatus.IN_PROGRESS))
        assertNull(mark(CortexStepStatus.WAITING))
        assertNull(mark(CortexStepStatus.WAITING, isUnread = true))
        // These can't get old.
        assertEquals(SidebarQuickStatusFilter.UNREAD_DONE, mark(CortexStepStatus.DONE, isUnread = true))
        assertEquals(SidebarQuickStatusFilter.FAILED, mark(CortexStepStatus.IN_PROGRESS, hasFailedSend = true))
    }

    @Test
    fun aConversationThatFailedIsCoralUntilItIsOpened() {
        fun mark(isUnread: Boolean, isConnected: Boolean = true) = SidebarTaskStatusHelper.classifyConversation(
            status = CortexStepStatus.ERROR,
            isUnread = isUnread,
            isConnected = isConnected,
        )
        assertEquals(SidebarQuickStatusFilter.FAILED, mark(isUnread = true))
        // It can't get old.
        assertEquals(SidebarQuickStatusFilter.FAILED, mark(isUnread = true, isConnected = false))
        assertNull(mark(isUnread = false))
    }

    @Test
    fun homeKeepsWhatFailedAmongTheUnread() {
        val failed = row("chat-failed", CortexStepStatus.ERROR, isUnread = true)
        assertTrue(SidebarTaskStatusHelper.isUnreadConversation(failed))
        assertTrue(SidebarTaskStatusHelper.isUnreadConversation(row("chat-done", CortexStepStatus.DONE, isUnread = true)))
        assertFalse(SidebarTaskStatusHelper.isUnreadConversation(row("chat-read", CortexStepStatus.ERROR)))
        assertFalse(SidebarTaskStatusHelper.isUnreadConversation(row("chat-running", CortexStepStatus.IN_PROGRESS, isUnread = true)))
        // A message that was not sent has its own place on Home.
        assertFalse(SidebarTaskStatusHelper.isUnreadConversation(failed, hasFailedSend = true))
        assertFalse(SidebarTaskStatusHelper.isUnreadConversation(failed, isRetryingSend = true))
    }

    @Test
    fun countsKnowEveryKindOfRunningAndFailed() {
        val rows = listOf(
            row("chat-background", CortexStepStatus.DONE).copy(backgroundTaskCount = 1),
            row("chat-subagents", CortexStepStatus.DONE).copy(hasRunningSubagents = true),
            row("chat-failed", CortexStepStatus.ERROR, isUnread = true),
            row("chat-not-sent", CortexStepStatus.DONE),
            row("chat-read", CortexStepStatus.ERROR),
        )
        assertEquals(
            SidebarTaskStatusCounts(runningCount = 2, failedCount = 2),
            SidebarTaskStatusHelper.countStatuses(rows, failedCascadeIds = setOf("chat-not-sent")),
        )
    }

    @Test
    fun countsLeaveOutWhatIsNotLive() {
        val rows = listOf(
            row("chat-running", CortexStepStatus.IN_PROGRESS),
            row("chat-waiting", CortexStepStatus.WAITING),
            row("chat-unread", CortexStepStatus.DONE, isUnread = true),
        )
        assertEquals(
            SidebarTaskStatusCounts(runningCount = 1, waitingCount = 1, unreadDoneCount = 1),
            SidebarTaskStatusHelper.countStatuses(rows),
        )
        assertEquals(
            SidebarTaskStatusCounts(unreadDoneCount = 1),
            SidebarTaskStatusHelper.countStatuses(rows, notLiveCascadeIds = setOf("chat-running", "chat-waiting")),
        )
    }

    private fun row(id: String, status: CortexStepStatus, isUnread: Boolean = false) = CascadeSummary(
        cascadeId = id,
        title = id,
        workspaceUri = "file:///Users/dev/sample-svc",
        status = status,
        stepCount = 1,
        isUnread = isUnread,
    )
}
