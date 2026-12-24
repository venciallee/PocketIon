package dev.antigravity.android

import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.chat.CascadeChatScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A reply that is being written changes many times a second. The name and the place in the bar above it don't. */
@OptIn(InternalComposeTracingApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class ConversationBarStreamingTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val cid = "cas-bar-streaming"
    private var isCounting = false
    private val open = ArrayDeque<String>()

    /** What was composed, and for a text the part of the page that it is in. */
    private val composed = mutableMapOf<String, Int>()

    @After
    fun stopCounting() {
        isCounting = false
    }

    @Test
    fun aReplyThatIsWrittenDoesNotComposeTheTwoLines() {
        Composer.setTracer(
            object : CompositionTracer {
                override fun isTraceInProgress(): Boolean = isCounting
                override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                    val place = if (MATERIAL_TEXT in info) "text in ${open.lastOrNull { "/chat/" in it || ".ui.chat." in it }}" else info
                    composed.merge(place, 1, Int::plus)
                    open.addLast(info)
                }
                override fun traceEventEnd() {
                    open.removeLastOrNull()
                }
            },
        )
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        coordinator.isVerificationMode = false
        coordinator.chatStore.setActiveCascade(cid)
        coordinator.write(words = 1)
        composeRule.setContent {
            AntigravityTheme {
                CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onBiometricPrompt = { _, _ -> },
                )
            }
        }
        settle()
        composeRule.onNodeWithText("Fix limiter race").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-chat-more").assertIsDisplayed()

        isCounting = true
        (2..TICKS + 1).forEach { words ->
            coordinator.write(words)
            settle()
        }
        isCounting = false
        composeRule.onNodeWithText("word ${TICKS + 1}", substring = true).assertExists()

        println("BAR_STREAMING $TICKS changes: ${composed.entries.sortedByDescending { it.value }.filter { CHAT in it.key }.joinToString("\n  ", "\n  ")}")
        assertTrue("Nothing was counted", composed.isNotEmpty())
        assertEquals(emptyMap<String, Int>(), composed.filterKeys { TWO_LINES in it })
    }

    private fun settle() {
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
    }

    private fun AntigravityCoreCoordinator.write(words: Int) {
        val startedAt = 1_760_000_000_000L
        val steps = listOf(
            CascadeStep(
                cascadeId = cid,
                stepIndex = 0,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                createdAtEpochMs = startedAt,
                userInput = "Fix the race",
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 1,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.IN_PROGRESS,
                createdAtEpochMs = startedAt,
                plannerResponse = PlannerResponsePayload(response = (1..words).joinToString(" ") { "word $it" }),
            ),
        )
        conversationSyncStore.reconcileLiveRunStatus(cascadeId = cid, steps = steps, runStatus = "CASCADE_RUN_STATUS_RUNNING")
        chatStore.applyLiveSteps(cid, steps)
        conversationSyncStore.upsertSummary(
            CascadeSummary(
                cascadeId = cid,
                title = "Fix limiter race",
                workspaceUri = "file:///Users/dev/demo-repo",
                status = CortexStepStatus.IN_PROGRESS,
                stepCount = steps.size,
            ),
        )
    }

    private companion object {
        const val TICKS = 12
        const val MATERIAL_TEXT = "androidx.compose.material3.Text ("
        const val CHAT = "ui.chat"
        const val TWO_LINES = "ConversationBarTitle"
    }
}
