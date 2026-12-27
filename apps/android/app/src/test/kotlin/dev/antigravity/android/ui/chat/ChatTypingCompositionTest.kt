package dev.antigravity.android.ui.chat

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A letter in the box of a conversation composes the box, not the page and its messages. */
@OptIn(InternalComposeTracingApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class ChatTypingCompositionTest {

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

    private fun openConversation() {
        coordinator.isVerificationMode = false
        coordinator.chatStore.setActiveCascade(CONVERSATION)
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = CONVERSATION,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Check deployment status",
                ),
            ),
        )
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
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(INPUT).performClick()
        composeRule.waitForIdle()
    }

    /** Less than the pause after which the text is stored. */
    private fun type(text: String) {
        composeRule.onNodeWithTag(INPUT).performTextReplacement(text)
        composeRule.runOnUiThread { Snapshot.sendApplyNotifications() }
        composeRule.mainClock.advanceTimeBy(100)
    }

    @Test
    fun `a letter leaves the page and its messages alone`() {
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
        assertTrue("the page has another name in the trace", times(PAGE) > 0)
        assertTrue("the list has another name in the trace", times(IN_THE_LIST) > 0)

        composeRule.mainClock.autoAdvance = false
        type("Retry")
        composeRule.mainClock.advanceTimeBy(1_000)
        composed.clear()
        type("Retry b")
        isCounting = false

        assertTrue("nothing was composed at all", composed.isNotEmpty())
        assertEquals("the page", 0, times(PAGE))
        assertEquals("the messages", 0, times(IN_THE_LIST))
    }

    private companion object {
        const val CONVERSATION = "cascade-typing-1"
        const val INPUT = "composer-text-input"
        const val PAGE = "dev.antigravity.android.ui.chat.CascadeChatScreen"

        /** Composed each time the messages are: it returns a value, so it can't be skipped. */
        const val IN_THE_LIST = "dev.antigravity.android.core.ui.components.rememberIsLazyListContentOccludedBelow"
    }
}
