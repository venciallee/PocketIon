package dev.antigravity.android

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.chat.StructuredQuestionScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AskQuestionInteractionSpec
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RequestedInteraction
import org.junit.Assert.assertEquals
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

    private fun showQuestion(isStillWaiting: Boolean) {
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
                StructuredQuestionScreen(coordinator = coordinator, onBack = { backCount++ })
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
        composeRule.onNodeWithTag("question-submitted-banner").assertDoesNotExist()
        composeRule.onNodeWithTag("question-freeform-input").assertTextContains("Use Postgres")
    }

    @Test
    fun `an answer to a question that no longer waits is not shown as sent`() {
        showQuestion(isStillWaiting = false)

        sendReply("Use Postgres")

        composeRule.onNodeWithTag("question-answer-error").assertIsDisplayed()
        composeRule.onNodeWithTag("question-submitted-banner").assertDoesNotExist()
        composeRule.onNodeWithTag("question-freeform-input").assertTextContains("Use Postgres")
        assertEquals(0, backCount)
    }
}
