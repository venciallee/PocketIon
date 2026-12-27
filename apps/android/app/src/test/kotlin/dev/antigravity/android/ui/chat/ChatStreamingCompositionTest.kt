package dev.antigravity.android.ui.chat

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A new piece of the last answer composes that answer, not the bar, the composer or the messages above it. */
@OptIn(InternalComposeTracingApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class ChatStreamingCompositionTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false, enableForegroundHeartbeatLoop = false)
    private var isCounting = false
    private val composed = mutableListOf<String>()

    private fun times(name: String) = composed.count { it.startsWith("$name (") }

    @After
    fun close() {
        isCounting = false
        runBlocking { coordinator.close() }
    }

    private fun question(index: Int, text: String) = CascadeStep(
        cascadeId = CONVERSATION,
        stepIndex = index,
        type = CortexStepType.USER_INPUT,
        status = CortexStepStatus.DONE,
        userInput = text,
    )

    private fun answer(index: Int, text: String, status: CortexStepStatus = CortexStepStatus.DONE) = CascadeStep(
        cascadeId = CONVERSATION,
        stepIndex = index,
        type = CortexStepType.PLANNER_RESPONSE,
        status = status,
        plannerResponse = PlannerResponsePayload(response = text),
    )

    private fun letItSettle() {
        composeRule.runOnUiThread { Snapshot.sendApplyNotifications() }
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.waitForIdle()
    }

    private fun arrives(step: CascadeStep) {
        composeRule.runOnUiThread { coordinator.chatStore.injectDebugSteps(listOf(step)) }
        letItSettle()
    }

    private fun openConversation() {
        coordinator.isVerificationMode = false
        coordinator.chatStore.setActiveCascade(CONVERSATION)
        coordinator.chatStore.injectDebugSteps(
            listOf(
                question(0, "Check deployment status"),
                answer(1, "All three services are up."),
                question(2, "And the queue?"),
                answer(3, "The queue", CortexStepStatus.IN_PROGRESS),
            ),
        )
        // A running answer moves without end, so the clock is moved by hand.
        composeRule.mainClock.autoAdvance = false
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
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, ok -> ok() },
                )
            }
        }
        repeat(3) { letItSettle() }
    }

    @Test
    fun `a new piece of the answer leaves the bar, the composer and older messages alone`() {
        Composer.setTracer(
            object : CompositionTracer {
                override fun isTraceInProgress(): Boolean = isCounting
                override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                    composed += info
                }
                override fun traceEventEnd() = Unit
            },
        )
        isCounting = true
        openConversation()
        listOf(BAR, COMPOSER, MESSAGE).forEach { assertTrue("$it has another name in the trace", times(it) > 0) }

        // The first piece may settle what depends on there being an answer at all.
        arrives(answer(3, "The queue is", CortexStepStatus.IN_PROGRESS))
        composed.clear()
        arrives(answer(3, "The queue is empty", CortexStepStatus.IN_PROGRESS))
        isCounting = false

        val names = composed.groupingBy { it.substringBefore(" (").substringAfterLast('.') }.eachCount()
        assertEquals("the bar of $names", 0, times(BAR))
        assertEquals("the composer of $names", 0, times(COMPOSER))
        // Once for its text and at most once more for what stands under it; the three above it would be three more.
        assertTrue("only the message that grew, of $names", times(MESSAGE) in 1..2)
    }

    private companion object {
        const val CONVERSATION = "cascade-streaming-1"
        const val BAR = "dev.antigravity.android.ui.chat.ConversationBarTitle"
        const val COMPOSER = "dev.antigravity.android.ui.chat.ChatComposerCard"
        const val MESSAGE = "dev.antigravity.android.ui.chat.CascadeStepItemView"
    }
}
