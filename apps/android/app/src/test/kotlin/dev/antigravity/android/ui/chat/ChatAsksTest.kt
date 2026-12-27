package dev.antigravity.android.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.InMemoryProjectionStorage
import dev.antigravity.shared.model.AskQuestionInteractionSpec
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PermissionInteractionSpec
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.DesktopCompatibilityAction
import dev.antigravity.shared.protocol.DesktopCompatibilityAssessment
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.util.concurrent.CopyOnWriteArrayList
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

/** Its content is in a window of its own, with the text size of the phone: another size is set inside of it. */
@OptIn(ExperimentalTestApi::class)
@Composable
internal fun WithKeyboard(height: Dp, content: @Composable () -> Unit) {
    if (height == 0.dp) return content()
    val insets = WindowInsetsCompat.Builder()
        .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, with(LocalDensity.current) { height.roundToPx() }))
        .build()
    DeviceConfigurationOverride(DeviceConfigurationOverride.WindowInsets(insets), content)
}

/** While the agent asks something, only one thing at a time stands over the box to write in. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class ChatAsksTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var coordinator = AntigravityCoreCoordinator(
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
                WithKeyboard(keyboard) {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) { Page() }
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

    private fun command(lines: Int) = command((1..lines).joinToString("\n") { "echo step $it" })

    private fun command(line: String) = RequestedInteraction(
        kind = RequestedInteraction.MemberKind.PERMISSION,
        permission = PermissionInteractionSpec(action = "command", target = line),
        rawMemberKey = "permission",
    )

    private fun question(
        words: String = "Which colour?",
        options: List<String> = listOf("Blue (recommended)", "Gold"),
    ) = RequestedInteraction(
        kind = RequestedInteraction.MemberKind.ASK_QUESTION,
        askQuestion = AskQuestionInteractionSpec(question = words, options = options),
        rawMemberKey = "askQuestion",
    )

    private val file = ComposerAttachmentChip(
        id = "file-1",
        kind = ComposerAttachmentChip.Kind.FILE_MENTION,
        label = "ratelimit.go",
        targetUri = "file:///Users/dev/code/ledger-svc/ratelimit.go",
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
        openChat(question())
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

    /** The phone is paired, but its computer isn't there: no answer arrives. */
    private fun pairWithoutConnection() {
        val host = RemoteHostInstance(
            instanceId = "demo-host",
            hostname = "demo-mac",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://relay.example/r/demo-host",
            isOnline = true,
        )
        coordinator.connectionStore.seedVerificationConnection(activeHost = host, knownHosts = listOf(host))
        coordinator.isVerificationMode = false
    }

    private fun sendWithFile(text: String) {
        coordinator.workspaceStore.addComposerChip(file)
        type(text)
        composeRule.onNodeWithTag("composer-btn-send").performClick()
    }

    private fun waitFor(condition: () -> Boolean) = composeRule.waitUntil(10_000) {
        composeRule.waitForIdle()
        condition()
    }

    private fun assertInComposer(text: String) {
        waitFor {
            val chat = coordinator.chatState.value
            chat.draftInputText == text && chat.activeSteps.any { chat.approvalFailureMessage(CONVERSATION, it) != null }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-text-input").assertTextContains(text)
        assertEquals(listOf(file), coordinator.workspaceStore.state.value.attachedComposerChips)
        composeRule.onNodeWithTag("composer-btn-send").assertIsEnabled()
    }

    @Test
    fun `a denial that doesn't arrive leaves its words and files in the box`() {
        pairWithoutConnection()
        openChat(command(lines = 1))
        sendWithFile("Use git mv instead")
        composeRule.onNodeWithTag("btn-generic-gate-deny-4").assertIsDisplayed()
        assertInComposer("Use git mv instead")
    }

    @Test
    fun `a written answer that doesn't arrive is back in the box, the files never left it`() {
        pairWithoutConnection()
        openChat(question())
        sendWithFile("Green, like the logo")
        composeRule.onNodeWithTag("card-docked-question-4").assertIsDisplayed()
        assertInComposer("Green, like the logo")
    }

    @Test
    fun `the files go with the message after a denial`() {
        val messages = CopyOnWriteArrayList<String>()
        val computer = MockEngine { request ->
            if (request.url.encodedPath.endsWith("/SendUserCascadeMessage")) messages += request.body.toByteArray().decodeToString()
            respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        coordinator = AntigravityCoreCoordinator(
            preferencesStore = InMemoryPreferencesStore(),
            projectionStorage = InMemoryProjectionStorage(),
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            enablePostConnectHydration = false,
            clientFactory = { host, csrf, _, _, _, _, _ ->
                AntigravityKmpRpcClient(host = host, csrfToken = csrf, httpClientOverride = HttpClient(computer))
            },
        )
        coordinator.isVerificationMode = false
        runBlocking {
            coordinator.connectDirectLan("http://127.0.0.1:42111", "csrf-demo", hostName = "Demo-Mac", startSummaryStream = false)
        }
        openChat(command(lines = 1))
        sendWithFile("Use git mv instead")
        waitFor { messages.isNotEmpty() }
        assertTrue(messages.single(), "Use git mv instead" in messages.single() && file.label in messages.single())
        composeRule.onNodeWithTag("card-generic-gate-4").assertDoesNotExist()
    }

    @Test
    fun `files alone are no answer to a question`() {
        openChat(question())
        coordinator.workspaceStore.addComposerChip(file)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-btn-send").assertIsNotEnabled()
        type("Green")
        composeRule.onNodeWithTag("composer-btn-send").assertIsEnabled()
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

    /** Deny and Allow are whole, and Allow is never there without the first lines of the command. */
    private fun assertRequestCanBeAnsweredOverTheKeyboard(fontScale: Float) {
        val keyboard = 340.dp
        openChat(command(lines = 60), fontScale, keyboard)
        type("Use git mv instead")
        assertPageIsWhole(keyboard)
        val card = bounds("card-generic-gate-4")
        val allow = bounds("btn-generic-gate-allow-4")
        listOf(bounds("btn-generic-gate-deny-4"), allow).forEach {
            assertEquals("whole", 48f, (it.bottom - it.top).value, 0.5f)
            assertTrue("on the card", it.bottom <= card.bottom)
        }
        val command = allow.top - maxOf(bounds("approval-command-scroll-4").top, card.top)
        assertTrue("two lines of the command are in sight, not $command", command >= (19 * 2 * fontScale).dp)
        composeRule.onNodeWithTag("composer-btn-model").assertDoesNotExist()

        composeRule.onNodeWithTag("btn-approval-expand-4", useUnmergedTree = true).performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.assertWholeCommandCanBeRead(4)
        assertPageIsWhole(keyboard)
        composeRule.onNodeWithTag("menu-approval-allow-chat").performScrollTo().assertIsDisplayed()
        assertTrue("under the buttons", bounds("menu-approval-allow-chat").top >= bounds("btn-generic-gate-allow-4").bottom)
    }

    @Test
    fun `at 150 per cent a request can be answered over the keyboard`() = assertRequestCanBeAnsweredOverTheKeyboard(fontScale = 1.5f)

    @Test
    fun `at 200 per cent a request can be answered over the keyboard`() = assertRequestCanBeAnsweredOverTheKeyboard(fontScale = 2f)

    @Test
    fun `at 200 per cent a question can be answered over the keyboard`() {
        val keyboard = 340.dp
        openChat(
            question(
                words = "Where should the audit events be kept, and who may read them after the first year?",
                options = List(4) { "Choice ${it + 1} — a second line that says what comes with it" },
            ),
            fontScale = 2f,
            keyboard = keyboard,
        )
        val card = bounds("card-docked-question-4")
        assertTrue("the card ends under the bar", card.top >= bounds("chat-header-divider").bottom)
        assertTrue("the box to write in is under the card", bounds("chat-composer-shell").top >= card.bottom)
        assertTrue("and over the keyboard", bounds("chat-composer-shell").bottom <= 915.dp - keyboard)
        composeRule.onNodeWithTag("composer-btn-model").assertDoesNotExist()

        val room = bounds("question-scroll")
        composeRule.onNodeWithTag("q-opt-live-0-3").performScrollTo().assertIsDisplayed().performClick().assertIsSelected()
        assertEquals("only what is asked scrolls", card, bounds("card-docked-question-4"))
        assertTrue("the last answer can be read to its end", bounds("q-opt-live-0-3").bottom <= room.bottom + 1.dp)
    }

    private companion object {
        const val CONVERSATION = "chat-that-asks"
    }
}
