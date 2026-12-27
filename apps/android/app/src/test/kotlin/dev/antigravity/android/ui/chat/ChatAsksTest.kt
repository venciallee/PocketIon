package dev.antigravity.android.ui.chat

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AskQuestionInteractionSpec
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PermissionInteractionSpec
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.protocol.DesktopCompatibilityAction
import dev.antigravity.shared.protocol.DesktopCompatibilityAssessment
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** While the agent asks something, only one thing at a time stands over the box to write in. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class ChatAsksTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val coordinator = AntigravityCoreCoordinator(
        autoPreloadConversations = false,
        enableForegroundHeartbeatLoop = false,
    ).apply { isVerificationMode = false }

    @After
    fun close() = runBlocking { coordinator.close() }

    private fun openChat(asked: RequestedInteraction) {
        val step = CascadeStep(
            cascadeId = CONVERSATION,
            stepIndex = 4,
            type = CortexStepType.GENERIC,
            status = CortexStepStatus.WAITING,
            requestedInteraction = asked,
        )
        coordinator.chatStore.setActiveCascade(CONVERSATION)
        coordinator.chatStore.applyLiveSteps(CONVERSATION, listOf(step))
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
                    onBiometricPrompt = { _, _ -> },
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun type(text: String) {
        composeRule.onNodeWithTag("composer-text-input").performTextReplacement(text)
        composeRule.waitForIdle()
    }

    private fun assertStepsAsideForSuggestions(card: String) {
        composeRule.onNodeWithTag(card).assertIsDisplayed()
        type("/")
        composeRule.onNodeWithTag("composer-slash-popup").assertIsDisplayed()
        composeRule.onNodeWithTag(card).assertDoesNotExist()
        type("")
        composeRule.onNodeWithTag("composer-slash-popup").assertDoesNotExist()
        composeRule.onNodeWithTag(card).assertIsDisplayed()
    }

    @Test
    fun `a request to approve steps aside for suggestions and comes back`() {
        openChat(
            RequestedInteraction(
                kind = RequestedInteraction.MemberKind.PERMISSION,
                permission = PermissionInteractionSpec(
                    action = "unsandboxed",
                    target = "git status -sb",
                    actionDescription = "Run unsandboxed command",
                ),
                rawMemberKey = "permission",
            ),
        )
        assertStepsAsideForSuggestions(card = "card-generic-gate-4")
    }

    @Test
    fun `a question steps aside for suggestions and comes back with what was picked`() {
        openChat(
            RequestedInteraction(
                kind = RequestedInteraction.MemberKind.ASK_QUESTION,
                askQuestion = AskQuestionInteractionSpec(question = "Which colour?", options = listOf("Blue (recommended)", "Gold")),
                rawMemberKey = "askQuestion",
            ),
        )
        val recommended = composeRule.onNodeWithTag("q-opt-live-0-0")
        val other = composeRule.onNodeWithTag("q-opt-live-0-1")
        recommended.assertIsSelected()
        other.performClick()
        other.assertIsSelected()

        assertStepsAsideForSuggestions(card = "card-docked-question-4")
        other.assertIsSelected()
        recommended.assertIsNotSelected()
    }

    @Test
    fun `the bar about an old Antigravity steps aside while the agent asks and comes back`() {
        val old = DesktopCompatibilityAssessment(
            action = DesktopCompatibilityAction.RequireDesktopUpgrade(serverVersion = "2.31.4", minRequiredVersion = "2.34.0"),
            serverVersion = "2.31.4",
            dismissKey = "old",
        )
        assertTrue(showsVersionBanner(old, dismissedKeys = emptySet(), isAgentAsking = false))
        assertFalse(showsVersionBanner(old, dismissedKeys = emptySet(), isAgentAsking = true))
        assertFalse(showsVersionBanner(old, dismissedKeys = setOf("old"), isAgentAsking = false))
    }

    @Test
    fun `an opened command leaves room for the buttons over the keyboard`() {
        assertEquals(450.dp, roomForWholeCommand(screen = 900.dp, keyboard = 0.dp))
        assertEquals(300.dp, roomForWholeCommand(screen = 900.dp, keyboard = 300.dp))
        assertEquals(96.dp, roomForWholeCommand(screen = 400.dp, keyboard = 300.dp))
    }

    private companion object {
        const val CONVERSATION = "chat-that-asks"
    }
}
