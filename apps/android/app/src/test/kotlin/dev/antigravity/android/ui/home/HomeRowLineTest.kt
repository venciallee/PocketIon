package dev.antigravity.android.ui.home

import dev.antigravity.shared.domain.ApprovalRiskLevel
import dev.antigravity.shared.domain.BatchApprovalItem
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeRowLineTest {

    private val en = AppLanguage.ENGLISH

    @Test
    fun `an unread row says its state first and the computer only when it is given`() {
        val summary = summary(preview = "Added the limiter")
        assertEquals("New reply · Added the limiter", HomeRowLine.unread(summary, place = null, en))
        assertEquals("New reply · Mac mini · Added the limiter", HomeRowLine.unread(summary, place = "Mac mini", en))
    }

    @Test
    fun `the state is not said a second time`() {
        val done = summary(status = "Done · New reply · 18 steps", steps = 18)
        assertEquals("New reply · 18 steps", HomeRowLine.unread(done, place = null, en))
        assertEquals("New reply", HomeRowLine.unread(summary(status = "Done", steps = 0), place = null, en))
    }

    @Test
    fun `a failed row says so and keeps the reason`() {
        val failed = summary(status = "Error · exit 1", steps = 4).copy(status = CortexStepStatus.ERROR)
        assertEquals("Failed · exit 1", HomeRowLine.unread(failed, place = null, en))
    }

    @Test
    fun `a running row begins with its work`() {
        assertEquals("Reading files · Cloud", HomeRowLine.running("Reading files", place = "Cloud"))
        assertEquals("Reading files", HomeRowLine.running("Reading files", place = null))
    }

    @Test
    fun `mark and words of a waiting row come from the same request`() {
        // The title names a question, the request is a command: the row is one of a command.
        val waiting = summary().copy(pendingInteractionTitle = "Ask before running")
        assertEquals(HomeAsk.COMMAND, HomeAsk.of(waiting, request(isCommand = true)))
        assertEquals(HomeAsk.QUESTION, HomeAsk.of(waiting, request(isQuestion = true)))
        assertEquals(HomeAsk.PAGE, HomeAsk.of(waiting, request(preview = "https://example.com")))
        assertEquals(HomeAsk.OTHER, HomeAsk.of(waiting, null))
        assertEquals("Run a command", HomeAsk.COMMAND.words(en))
    }

    private fun request(isCommand: Boolean = false, isQuestion: Boolean = false, preview: String = "") = BatchApprovalItem(
        cascadeId = "c-1",
        title = "Add rate limiter",
        stepIndex = 3,
        commandPreview = preview,
        isCommandPreview = isCommand,
        isQuestionOnly = isQuestion,
        riskLevel = ApprovalRiskLevel.LOW,
        riskReason = null,
        isPreselected = false,
        updatedAtEpochMs = 0L,
    )

    private fun summary(preview: String? = null, status: String = "", steps: Int = 0) = CascadeSummary(
        cascadeId = "c-1",
        title = "Add rate limiter",
        workspaceUri = "",
        status = CortexStepStatus.DONE,
        lastMessagePreview = preview,
        statusSubtitle = status,
        stepCount = steps,
    )
}
