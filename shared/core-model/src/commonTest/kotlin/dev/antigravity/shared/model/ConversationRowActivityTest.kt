package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ConversationRowActivityTest {

    private fun summary(
        status: CortexStepStatus = CortexStepStatus.DONE,
        isUnread: Boolean = false,
        backgroundTaskCount: Int = 0,
        hasRunningSubagents: Boolean = false,
    ): CascadeSummary = CascadeSummary(
        cascadeId = "cascade-001",
        title = "Rate limiter for transfers",
        projectSlug = "ledger-svc",
        workspaceUri = "file:///Users/dev/ledger-svc",
        status = status,
        stepCount = 412,
        isUnread = isUnread,
        backgroundTaskCount = backgroundTaskCount,
        hasRunningSubagents = hasRunningSubagents,
    )

    @Test
    fun nothingIsSaidWhenNothingIsGoingOn() {
        assertNull(ConversationRowActivity.of(summary(CortexStepStatus.UNSPECIFIED)))
        assertNull(ConversationRowActivity.of(summary(CortexStepStatus.DONE)))
        assertNull(ConversationRowActivity.of(summary(CortexStepStatus.CANCELLED)))
    }

    @Test
    fun saysWhatIsGoingOn() {
        assertEquals(ConversationRowActivity.NEW_REPLY, ConversationRowActivity.of(summary(isUnread = true)))
        assertEquals(ConversationRowActivity.NEEDS_APPROVAL, ConversationRowActivity.of(summary(CortexStepStatus.WAITING)))
        assertEquals(ConversationRowActivity.NEEDS_APPROVAL, ConversationRowActivity.of(summary(CortexStepStatus.BLOCKED)))
        assertEquals(ConversationRowActivity.FAILED, ConversationRowActivity.of(summary(CortexStepStatus.ERROR)))
        assertEquals(ConversationRowActivity.RUNNING, ConversationRowActivity.of(summary(CortexStepStatus.IN_PROGRESS)))
        assertEquals(ConversationRowActivity.RUNNING, ConversationRowActivity.of(summary(CortexStepStatus.PENDING)))
        assertEquals(ConversationRowActivity.RUNNING, ConversationRowActivity.of(summary(hasRunningSubagents = true)))
        assertEquals(ConversationRowActivity.BACKGROUND_TASK, ConversationRowActivity.of(summary(backgroundTaskCount = 1)))
    }

    @Test
    fun troubleComesBeforeWorkAndWorkBeforeNews() {
        val waitingAndUnread = summary(CortexStepStatus.WAITING, isUnread = true)
        assertEquals(ConversationRowActivity.NEEDS_APPROVAL, ConversationRowActivity.of(waitingAndUnread))
        assertEquals(ConversationRowActivity.SEND_FAILED, ConversationRowActivity.of(waitingAndUnread, hasFailedSend = true))
        assertEquals(ConversationRowActivity.RETRYING_SEND, ConversationRowActivity.of(waitingAndUnread, isRetryingSend = true))
        assertEquals(
            ConversationRowActivity.BACKGROUND_TASK,
            ConversationRowActivity.of(summary(isUnread = true, backgroundTaskCount = 2)),
        )
    }

    @Test
    fun labelsFollowTheLanguage() {
        val words = ConversationRowActivity.entries.map { it.label(AppLanguage.ENGLISH) to it.label(AppLanguage.ZH_HANS) }
        assertEquals(
            listOf(
                "Couldn’t send" to "无法发送", "Sending again" to "正在重新发送", "Needs approval" to "需要确认", "Failed" to "失败",
                "Background task running" to "后台任务运行中", "Running" to "运行中", "New reply" to "新回复",
            ),
            words,
        )
    }
}
