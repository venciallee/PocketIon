package dev.antigravity.android

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.chat.StructuredQuestionScreen
import dev.antigravity.android.ui.chat.WithKeyboard
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AskQuestionInteractionSpec
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RequestedInteraction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The phone is paired but not connected here, so no answer can reach the host. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class StructuredQuestionAnswerUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val cascadeId = "demo-chat"
    private var backCount = 0

    private fun showQuestion(
        isStillWaiting: Boolean,
        sendScope: CoroutineScope? = null,
        fontScale: Float = 1f,
        keyboard: Dp = 0.dp,
    ) {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val host = RemoteHostInstance(
            instanceId = "demo-host",
            hostname = "demo-mac",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://relay.example/r/demo-host",
            isOnline = true,
        )
        coordinator.connectionStore.seedVerificationConnection(activeHost = host, knownHosts = listOf(host))
        coordinator.isVerificationMode = false
        val question = CascadeStep(
            cascadeId = cascadeId,
            stepIndex = 1,
            type = CortexStepType.GENERIC,
            status = if (isStillWaiting) CortexStepStatus.WAITING else CortexStepStatus.DONE,
            requestedInteraction = RequestedInteraction(
                kind = RequestedInteraction.MemberKind.ASK_QUESTION,
                askQuestion = AskQuestionInteractionSpec(
                    question = "Which storage?",
                    options = listOf("Postgres", "Kafka"),
                ),
                rawMemberKey = "askQuestion",
            ),
        )
        coordinator.chatStore.setActiveCascade(cascadeId)
        coordinator.chatStore.applyLiveSteps(cascadeId, listOf(question))
        composeRule.setContent {
            AntigravityTheme {
                WithKeyboard(keyboard) {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                        StructuredQuestionScreen(coordinator = coordinator, onBack = { backCount++ }, sendScope = sendScope)
                    }
                }
            }
        }
    }

    private fun sendReply(text: String) {
        composeRule.onNodeWithTag("question-freeform-input").performTextInput(text)
        composeRule.onNodeWithTag("btn-question-send").performClick()
        composeRule.waitUntil(5_000) {
            listOf("question-answer-error", "question-submitted-banner").any { tag ->
                composeRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
            }
        }
    }

    @Test
    fun `an answer that could not be sent is kept and not shown as sent`() {
        showQuestion(isStillWaiting = true)

        sendReply("Use Postgres")

        composeRule.onNodeWithTag("question-answer-error").assertIsDisplayed()
            .assertTextContains("Couldn’t send your answer", substring = true)
        composeRule.onNodeWithTag("question-submitted-banner").assertDoesNotExist()
        composeRule.onNodeWithTag("question-freeform-input").assertTextContains("Use Postgres")
    }

    @Test
    fun `an answer to a question that no longer waits is not shown as sent`() {
        showQuestion(isStillWaiting = false)

        sendReply("Use Postgres")

        composeRule.onNodeWithTag("question-answer-error").assertIsDisplayed()
            .assertTextContains("Couldn’t send your answer · It no longer waits for an answer")
        composeRule.onNodeWithTag("question-submitted-banner").assertDoesNotExist()
        composeRule.onNodeWithTag("question-freeform-input").assertTextContains("Use Postgres")
        assertEquals(0, backCount)
    }

    @Test
    fun `the ring is in Submit when Submit sends the answer`() {
        showQuestion(isStillWaiting = true, sendScope = neverSends())

        // The page opens at the second of three questions: this is Next, then Submit.
        repeat(2) { composeRule.onNodeWithTag("btn-question-next").performClick() }

        assertEquals(1, backCount)
        composeRule.onNodeWithTag("btn-question-next").assertIsNotEnabled().assert(hasStateDescription("Working"))
    }

    @Test
    fun `a reply from the field turns Submit off and leaves the ring out of it`() {
        showQuestion(isStillWaiting = true, sendScope = neverSends())

        composeRule.onNodeWithTag("question-freeform-input").performTextInput("Use Postgres")
        composeRule.onNodeWithTag("btn-question-send").performClick()

        composeRule.onNodeWithTag("btn-question-next").assertIsNotEnabled().assert(!hasStateDescription("Working"))
    }

    @Test
    fun `at 200 per cent the question ends under the bar and can be answered over the keyboard`() {
        val keyboard = 340.dp
        showQuestion(isStillWaiting = true, fontScale = 2f, keyboard = keyboard)
        fun bounds(tag: String) = composeRule.onNodeWithTag(tag).getUnclippedBoundsInRoot()

        val card = bounds("structured-question-card")
        assertTrue("under the bar", card.top >= bounds("btn-question-back").bottom)
        assertTrue("Submit is on the card", bounds("btn-question-next").bottom <= card.bottom)
        assertTrue("the field is under the card", bounds("question-freeform-input").top >= card.bottom)
        assertTrue("and over the keyboard", bounds("question-freeform-input").bottom <= 915.dp - keyboard)
        // The last of the four choices of the second question.
        composeRule.onNodeWithTag("question-option-3").performScrollTo().assertIsDisplayed()
        assertEquals("only what is asked scrolls", card, bounds("structured-question-card"))
    }

    /** Its clock stands still, so an answer stays on its way. */
    private fun neverSends() = CoroutineScope(StandardTestDispatcher())
}
