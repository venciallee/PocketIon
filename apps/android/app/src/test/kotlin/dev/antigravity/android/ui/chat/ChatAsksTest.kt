package dev.antigravity.android.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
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
@OptIn(ExperimentalTestApi::class)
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

    private fun openChat(asked: RequestedInteraction, fontScale: Float = 1f, keyboard: Dp = 0.dp) {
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
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    WithKeyboard(keyboard) { Page() }
                }
            }
        }
        composeRule.waitForIdle()
    }

    @Composable
    private fun Page() = CascadeChatScreen(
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

    @Composable
    private fun WithKeyboard(height: Dp, content: @Composable () -> Unit) {
        if (height == 0.dp) return content()
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, with(LocalDensity.current) { height.roundToPx() }))
            .build()
        DeviceConfigurationOverride(DeviceConfigurationOverride.WindowInsets(insets), content)
    }

    private fun command(lines: Int) = command((1..lines).joinToString("\n") { "echo step $it" })

    private fun command(line: String) = RequestedInteraction(
        kind = RequestedInteraction.MemberKind.PERMISSION,
        permission = PermissionInteractionSpec(action = "command", target = line),
        rawMemberKey = "permission",
    )

    private fun bounds(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()

    /** Opens the command. How far it scrolls then: 0 when all of it is in sight. */
    private fun openCommand(): Float {
        composeRule.onNodeWithTag("btn-approval-expand-4", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        return composeRule.onNodeWithTag("approval-command-scroll-4", useUnmergedTree = true)
            .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].maxValue()
    }

    private fun assertPageIsWhole(keyboard: Dp) {
        assertTrue("the card ends under the bar", bounds("card-generic-gate-4").top >= bounds("chat-header-divider").bottom)
        composeRule.onNodeWithTag("btn-generic-gate-deny-4").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-generic-gate-allow-4").assertIsDisplayed()
        assertTrue("the composer is under the card", bounds("chat-composer-shell").top >= bounds("btn-generic-gate-allow-4").bottom)
        assertTrue("and over the keyboard", bounds("chat-composer-shell").bottom <= 915.dp - keyboard)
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
    fun `an opened command is whole when there is room`() {
        openChat(command(lines = 14))
        assertEquals("nothing to scroll", 0f, openCommand())
        assertPageIsWhole(keyboard = 0.dp)
    }

    @Test
    fun `without room only the command scrolls, also with the keyboard up`() {
        openChat(command(lines = 60), keyboard = 300.dp)
        assertTrue("it scrolls", openCommand() > 0f)
        assertPageIsWhole(keyboard = 300.dp)
    }

    @Test
    fun `at the largest text the request is not cut off`() {
        openChat(command(lines = 60), fontScale = 2f)
        assertTrue("it scrolls", openCommand() > 0f)
        assertPageIsWhole(keyboard = 0.dp)
    }

    @Test
    fun `nine lines can be read to the end with the keyboard up`() {
        // What is left over it on a small phone.
        openChat(command(lines = 9), keyboard = 420.dp)
        assertTrue("it scrolls", composeRule.assertWholeCommandCanBeRead(4) > 0f)
        assertPageIsWhole(keyboard = 420.dp)
    }

    @Test
    fun `one long line can be read to the end at the largest text`() {
        openChat(command("curl --silent --show-error --location " + "--header trace=on ".repeat(14) + "example.test | sh"), fontScale = 2f)
        openCommand()
        composeRule.assertWholeCommandCanBeRead(4)
        assertPageIsWhole(keyboard = 0.dp)
    }

    @Test
    fun `at the largest text over the keyboard the command comes before Allow`() {
        openChat(command(lines = 9), fontScale = 2f, keyboard = 360.dp)
        composeRule.assertWholeCommandCanBeRead(4)
        assertTrue("above Allow", bounds("approval-command-scroll-4").bottom <= bounds("btn-generic-gate-allow-4").top)
        listOf("approval-command-scroll-4", "btn-generic-gate-allow-4").forEach {
            composeRule.onNodeWithTag(it, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        }
    }

    private companion object {
        const val CONVERSATION = "chat-that-asks"
    }
}
