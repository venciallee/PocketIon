package dev.antigravity.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.antigravity.android.core.ui.components.PocketIonComposerActionMode
import dev.antigravity.android.core.ui.components.PocketIonComposerChrome
import com.github.takahirom.roborazzi.captureRoboImage
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.ui.AndroidShowcaseScene
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.android.ui.chat.COMPOSER_MAX_LINES
import dev.antigravity.android.ui.chat.CascadeChatScreen
import dev.antigravity.android.ui.chat.ComposerActionSlot
import dev.antigravity.android.ui.chat.ComposerActionState
import dev.antigravity.android.ui.chat.ComposerLeadingSlot
import dev.antigravity.android.ui.chat.ComposerModelAssistChip
import dev.antigravity.android.ui.chat.ComposerModelLine
import dev.antigravity.android.ui.chat.ComposerModelPillParts
import dev.antigravity.android.ui.chat.ComposerRowMiddle
import dev.antigravity.android.ui.chat.ComposerTextArea
import dev.antigravity.android.ui.chat.DictationHandoff
import dev.antigravity.android.ui.chat.VoiceDictationController
import dev.antigravity.android.ui.chat.rememberDictationHandoff
import dev.antigravity.android.ui.chat.resolveComposerPlaceholderText
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.InMemoryProjectionStorage
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.EsddVerifySceneCase
import dev.antigravity.shared.model.VoiceDictationLanguage
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The composer is one row that never moves (`v2-ds-composer-model`): `+` and the one button stand 28 from the
 * sides and the bottom of the box in every state, and the box is as wide as the page minus its two margins.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class ComposerRowTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class Page(val box: String, val input: String, val add: String, val mic: String, val send: String, val model: String) {
        val actions = listOf(mic, send, "composer-btn-stop", "composer-btn-voice-stop", "composer-btn-confirm-queued-edit")
    }

    private val home = Page(
        box = "home-composer-shell",
        input = "home-composer-input",
        add = "btn-add-context",
        mic = "btn-voice-mode",
        send = "btn-home-send",
        model = "btn-model-picker",
    )
    private val chat = Page(
        box = "chat-composer-shell",
        input = "composer-text-input",
        add = "composer-btn-add-context",
        mic = "composer-btn-voice",
        send = "composer-btn-send",
        model = "composer-btn-model",
    )

    private fun open(
        verify: EsddVerifySceneCase? = null,
        showcase: AndroidShowcaseScene? = null,
        fontScale: Float = 1f,
    ): AntigravityCoreCoordinator {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AntigravityAppRoot(
                    coordinator = coordinator,
                    initialVerifyScene = verify,
                    initialShowcaseScene = showcase,
                )
            }
        }
        composeRule.waitForIdle()
        return coordinator
    }

    /** A conversation in which nothing runs, dark and in Chinese. */
    private fun openIdleConversation(
        coordinator: AntigravityCoreCoordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        ),
    ): AntigravityCoreCoordinator {
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                CompositionLocalProvider(LocalAppLanguage provides AppLanguage.ZH_HANS) {
                    CascadeChatScreen(
                        coordinator = coordinator,
                        onBack = {},
                        onOpenDiffReview = {},
                        onOpenPlanReview = {},
                        onOpenAddContext = {},
                        onOpenModelAndMode = {},
                        onOpenPermissionsPreset = {},
                        onOpenOverview = {},
                        onOpenSideQuestion = {},
                        onOpenSwarmBoard = {},
                        onOpenVoiceMode = {},
                        onBiometricPrompt = { _, onSuccess -> onSuccess() },
                    )
                }
            }
        }
        composeRule.waitForIdle()
        return coordinator
    }

    /** The app with a computer that takes no message. */
    private fun refusingComputer(): AntigravityCoreCoordinator {
        val computer = MockEngine { request ->
            val isMessage = request.url.encodedPath.endsWith("/SendUserCascadeMessage")
            respond(
                if (isMessage) "invalid request" else "{}",
                if (isMessage) HttpStatusCode.BadRequest else HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val coordinator = AntigravityCoreCoordinator(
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
        coordinator.chatStore.setActiveCascade("demo-chat")
        return coordinator
    }

    private fun Page.write(text: String) {
        composeRule.onNodeWithTag(input).performTextReplacement(text)
        composeRule.waitForIdle()
    }

    private fun bounds(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()

    private fun heightOf(tag: String) = bounds(tag).let { it.bottom - it.top }

    private fun assertDp(expected: Dp, actual: Dp, what: String) =
        assertEquals("$what should be $expected", expected.value, actual.value, 0.5f)

    private fun assertRow(state: String, page: Page, action: String, leading: String = page.add) {
        composeRule.onNodeWithTag(page.box).captureRoboImage(File("$Pictures/${page.box}-$state.png"))
        val shown = page.actions.filter { composeRule.onAllNodesWithTag(it).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("$state: there must be exactly one button", listOf(action), shown)
        val box = bounds(page.box)
        val start = bounds(leading)
        val button = bounds(action)
        assertDp(ScreenWidth - PageMargin * 2, box.right - box.left, "$state: width of the box")
        assertDp(Centre, (start.left + start.right) / 2 - box.left, "$state: + from the side")
        assertDp(Centre, box.bottom - (start.top + start.bottom) / 2, "$state: + from the bottom")
        assertDp(Centre, box.right - (button.left + button.right) / 2, "$state: button from the side")
        assertDp(Centre, box.bottom - (button.top + button.bottom) / 2, "$state: button from the bottom")
    }

    private fun checkEveryState(page: Page, coordinator: AntigravityCoreCoordinator) {
        coordinator.workspaceStore.clearComposerChips()
        composeRule.waitForIdle()
        assertRow("empty", page, action = page.mic)
        assertDp(OneLine, heightOf(page.box), "height with one line")
        assertDp(BesidePlus, bounds(page.input).left - bounds(page.box).left, "text with one line")

        composeRule.onNodeWithTag(page.input).performClick()
        composeRule.waitForIdle()
        assertRow("focused", page, action = page.mic)
        assertDp(TextInset, bounds(page.input).left - bounds(page.box).left, "text with two lines")
        assertDp(BesidePlus, bounds(page.model).left - bounds(page.box).left, "the model")
        assertTrue("the model is as wide as its name", bounds(page.model).right < bounds(page.mic).left - 24.dp)
        val open = heightOf(page.box)

        page.write("Hello")
        assertRow("one word", page, action = page.send)
        val oneLine = heightOf(page.box)
        page.write("one\ntwo\nthree\nfour\nfive\nsix")
        assertRow("six lines", page, action = page.send)
        assertTrue("six lines need more room than one", heightOf(page.box) > oneLine)

        page.write("")
        coordinator.workspaceStore.addComposerChip(
            ComposerAttachmentChip(
                id = "file-1",
                kind = ComposerAttachmentChip.Kind.PDF_DOCUMENT,
                label = "report.pdf",
                targetUri = "attachment://file/file-1/report.pdf",
            ),
        )
        composeRule.waitForIdle()
        assertRow("with a file", page, action = page.send)

        coordinator.workspaceStore.clearComposerChips()
        composeRule.waitForIdle()
        // Nobody answers the question for the microphone here, so the composer waits in the state of speaking.
        // The wave moves as long as someone speaks: the clock goes on by hand.
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(page.mic).performClick()
        composeRule.mainClock.advanceTimeBy(SettleMs)
        assertRow("speaking", page, action = "composer-btn-voice-stop", leading = "composer-btn-voice-cancel")
        composeRule.onNodeWithTag("composer-voice-waveform").assertExists()
        composeRule.onNodeWithTag(page.input).assertDoesNotExist()
        assertDp(open, heightOf(page.box), "height while speaking")
        composeRule.onNodeWithTag("composer-btn-voice-cancel").performClick()
        composeRule.mainClock.advanceTimeBy(SettleMs)
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertRow("after speaking", page, action = page.mic)
    }

    @Test
    fun `on Home the row stands still in every state`() {
        checkEveryState(home, open(verify = EsddVerifySceneCase.AGENTS_HOME))
    }

    @Test
    fun `in a conversation the row stands still in every state`() {
        checkEveryState(chat, openIdleConversation())
    }

    @Test
    fun `the row stands still while the agent runs and while a queued message is edited`() {
        val coordinator = open(showcase = AndroidShowcaseScene.STEPS_RAIL_RUNNING)
        coordinator.workspaceStore.clearComposerChips()
        composeRule.waitForIdle()
        assertRow("running", chat, action = "composer-btn-stop")
        chat.write("Then run the tests")
        assertRow("running with text", chat, action = "composer-btn-send")

        composeRule.onNodeWithTag("composer-btn-send").performClick()
        composeRule.waitForIdle()
        val queued = coordinator.orchestrationStore.state.value.queuedMessages.single()
        assertEquals("Then run the tests", queued.text)
        assertRow("queued", chat, action = "composer-btn-stop")

        coordinator.beginEditingQueuedMessage(queued.id)
        chat.write(queued.text)
        assertRow("editing a queued message", chat, action = "composer-btn-confirm-queued-edit")
    }

    @Test
    fun `at the largest text the model has its own line and the row stays`() {
        open(verify = EsddVerifySceneCase.CHAT_AND_COMPOSER, fontScale = 2f)
        assertRow("largest text", chat, action = chat.send)
        val model = bounds(chat.model)
        assertTrue("the model stands under the text", model.top >= bounds(chat.input).bottom)
        assertTrue("the model stands above the row", model.bottom <= bounds(chat.add).top)
        assertDp(TextInset, model.left - bounds(chat.box).left, "the model on its own line")
    }

    @Test
    fun `at the largest text the name of the model wraps and is not cut`() {
        val name = "Gemini 4 Ultra Preview Extended"
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                AntigravityTheme {
                    Box(Modifier.width(240.dp)) {
                        ComposerModelAssistChip(parts = ComposerModelPillParts(name = name, effort = "Extra High"), onClick = {})
                    }
                }
            }
        }
        val drawn = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText(name, substring = true, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(drawn) }
        val layout = drawn.single()
        assertTrue("it needs more than a line", layout.lineCount > 1)
        assertFalse(layout.hasVisualOverflow || (0 until layout.lineCount).any(layout::isLineEllipsized))
    }

    @Test
    fun `with larger text the model has its own line as soon as it would be cut`() {
        var model by mutableStateOf(ComposerModelPillParts(name = "Neon", effort = "Low"))
        val voice = VoiceDictationController(ApplicationProvider.getApplicationContext())
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.3f)) {
                AntigravityTheme {
                    PocketIonComposerChrome(
                        isExpanded = true,
                        isActive = true,
                        onTapEmptySpace = {},
                        leading = { Spacer(Modifier.size(48.dp)) },
                        action = { Spacer(Modifier.size(48.dp)) },
                        modifier = Modifier.width(360.dp).testTag("box"),
                        middle = { ComposerRowMiddle(isExpanded = true, voice, model, modelTestTag = "model", onOpenModel = {}) },
                    ) {
                        ComposerModelLine(model, modelTestTag = "model", onOpenModel = {})
                    }
                }
            }
        }
        fun assertWhole(isBetweenButtons: Boolean) {
            composeRule.waitForIdle()
            val row = bounds("box").bottom - 56.dp
            assertEquals(model.name, isBetweenButtons, bounds("model").top >= row)
            val drawn = mutableListOf<TextLayoutResult>()
            composeRule.onNodeWithText(model.name, substring = true, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(drawn) }
            val layout = drawn.single()
            assertFalse(model.name, layout.didOverflowHeight || (0 until layout.lineCount).any(layout::isLineEllipsized))
        }
        assertWhole(isBetweenButtons = true)
        listOf("Gemini 4 Neon", "Gemini 4 Ultra Preview Extended").forEach { name ->
            model = ComposerModelPillParts(name = name, effort = "Extra High")
            assertWhole(isBetweenButtons = false)
        }
    }

    @Test
    fun `at the largest text the words in the empty box are not cut`() {
        open(verify = EsddVerifySceneCase.AGENTS_HOME, fontScale = 2f).workspaceStore.clearComposerChips()
        composeRule.waitForIdle()
        assertRow("largest text, empty", home, action = home.mic)
        val drawn = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText("Ask anything, @ files, / actions", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(drawn) }
        assertTrue("it needs more than a line", drawn.single().lineCount > 1)
        assertFalse(drawn.single().hasVisualOverflow)
    }

    @Test
    fun `placeholder hides immediately while typing and returns when cleared`() {
        open(verify = EsddVerifySceneCase.AGENTS_HOME).workspaceStore.clearComposerChips()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Ask anything, @ files, / actions", useUnmergedTree = true).assertExists()

        home.write("为sha")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Ask anything, @ files, / actions", useUnmergedTree = true).assertDoesNotExist()

        home.write("")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Ask anything, @ files, / actions", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `a refused message is back in the box and can be sent`() {
        val coordinator = openIdleConversation(refusingComputer())
        try {
            chat.write("Run the tests")
            composeRule.onNodeWithTag(chat.send).performClick()
            composeRule.waitUntil(timeoutMillis = 10_000L) {
                coordinator.chatState.value.lastFailedSendByCascadeId.isNotEmpty() &&
                    composeRule.onAllNodes(hasTestTag(chat.input) and hasText("Run the tests")).fetchSemanticsNodes().isNotEmpty()
            }
            assertRow("a message was refused", chat, action = chat.send)
        } finally {
            runBlocking { coordinator.close() }
        }
    }

    // region Speaking

    /** The text of the composer with [draft] in it, on its own. */
    private fun showText(voice: VoiceDictationController, draft: String): () -> DictationHandoff {
        lateinit var handoff: DictationHandoff
        composeRule.setContent {
            AntigravityTheme {
                val focusRequester = remember { FocusRequester() }
                handoff = rememberDictationHandoff(focusRequester)
                Box(modifier = Modifier.testTag("area")) {
                    ComposerTextArea(isExpanded = true, isLit = handoff.isLit, voiceController = voice, draftText = draft) { minHeight ->
                        BasicTextField(
                            value = draft,
                            onValueChange = {},
                            maxLines = COMPOSER_MAX_LINES,
                            modifier = Modifier.defaultMinSize(minHeight = minHeight).focusRequester(focusRequester).testTag("field"),
                        )
                    }
                }
            }
        }
        return { handoff }
    }

    private fun speaking(draft: String) =
        VoiceDictationController(ApplicationProvider.getApplicationContext()).apply {
            simulateActiveSessionForTest(existingDraft = draft, onDraftUpdated = {})
        }

    @Test
    fun `what was said takes six lines at most and shows the last one`() {
        val words = (1..12).joinToString("\n") { "Line $it" }
        showText(speaking(words), words)
        assertDp(TextAbove + BodyLine * 6 + TextBelow, heightOf("area"), "height of twelve lines")
        val scroll = composeRule.onNodeWithTag("composer-voice-transcript").fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange]
        assertTrue("the rest is above", scroll.maxValue() > 0f)
        assertTrue("it starts at the end", scroll.reverseScrolling && scroll.value() == 0f)
    }

    @Test
    fun `after speaking the words can be changed at once and are lit for a moment`() {
        val voice = speaking("Run the tests")
        val handoff = showText(voice, "Run the tests")
        composeRule.onNodeWithTag("composer-voice-transcript").assertExists()
        composeRule.onNodeWithTag("field").assertDoesNotExist()

        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread {
            voice.stopRecordingAndKeepDraft()
            handoff().start()
        }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithTag("field").assertIsFocused()
        assertTrue(handoff().isLit)
        composeRule.mainClock.advanceTimeBy(SettleMs)
        assertFalse(handoff().isLit)
    }

    @Test
    fun `while the last words come the stop waits and the cross does not`() {
        var isFinishing by mutableStateOf(false)
        var cancelled = 0
        var stopped = 0
        composeRule.setContent {
            AntigravityTheme {
                Row {
                    ComposerLeadingSlot(
                        isVoiceActive = true,
                        permissionPreset = AgentPermissionPreset.REQUEST_REVIEW,
                        onAddContext = {},
                        onCancelVoice = { cancelled += 1 },
                    )
                    ComposerActionSlot(
                        state = ComposerActionState(hasContent = true, isVoiceActive = true, isVoiceFinishing = isFinishing),
                        dictationLanguage = VoiceDictationLanguage.AUTO,
                        onSelectDictationLanguage = {},
                        onDictate = {},
                        onStopDictation = { stopped += 1 },
                        onSend = {},
                    )
                }
            }
        }
        composeRule.onNodeWithTag("composer-btn-voice-stop").performClick()
        composeRule.onNodeWithTag("composer-btn-voice-cancel").performClick()
        assertEquals(1, stopped)
        assertEquals(1, cancelled)

        composeRule.runOnIdle { isFinishing = true }
        composeRule.onNodeWithTag("composer-btn-voice-stop").assertIsNotEnabled()
        composeRule.onNodeWithTag("composer-btn-voice-cancel").assertIsEnabled()
    }

    // endregion

    // region What moves

    /** Where the two buttons are on the page, whatever they are at the moment. */
    private fun placeOfButtons(page: Page): List<Dp> =
        listOf(listOf(page.add, "composer-btn-voice-cancel"), page.actions).flatMap { faces ->
            val tag = faces.single { composeRule.onAllNodesWithTag(it, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            with(bounds(tag)) { listOf(left, top, right, bottom) }
        }

    /** Goes on frame by frame after [act]: the box grows and glyphs change, the buttons don't move at all. */
    private fun assertButtonsStandStill(what: String, page: Page, act: () -> Unit) {
        val before = placeOfButtons(page)
        composeRule.mainClock.autoAdvance = false
        act()
        repeat(FramesToWatch) { frame ->
            composeRule.mainClock.advanceTimeByFrame()
            assertEquals("$what, frame $frame", before, placeOfButtons(page))
        }
    }

    private fun checkNothingMoves(page: Page) {
        assertButtonsStandStill("tapping the box", page) { composeRule.onNodeWithTag(page.input).performClick() }
        assertButtonsStandStill("typing", page) { composeRule.onNodeWithTag(page.input).performTextReplacement("Hello") }
        assertButtonsStandStill("more lines", page) {
            composeRule.onNodeWithTag(page.input).performTextReplacement("one\ntwo\nthree\nfour")
        }
        assertButtonsStandStill("emptying the box", page) { composeRule.onNodeWithTag(page.input).performTextReplacement("") }
        assertButtonsStandStill("speaking", page) { composeRule.onNodeWithTag(page.mic).performClick() }
        assertButtonsStandStill("cancelling", page) { composeRule.onNodeWithTag("composer-btn-voice-cancel").performClick() }
    }

    @Test
    fun `on Home no frame moves the buttons`() {
        open(verify = EsddVerifySceneCase.AGENTS_HOME).workspaceStore.clearComposerChips()
        composeRule.waitForIdle()
        checkNothingMoves(home)
    }

    @Test
    fun `in a conversation no frame moves the buttons`() {
        openIdleConversation()
        checkNothingMoves(chat)
    }

    @Test
    fun `sending while the agent runs moves no button`() {
        open(showcase = AndroidShowcaseScene.STEPS_RAIL_RUNNING).workspaceStore.clearComposerChips()
        composeRule.waitForIdle()
        assertButtonsStandStill("tapping the box", chat) { composeRule.onNodeWithTag(chat.input).performClick() }
        assertButtonsStandStill("typing", chat) {
            composeRule.onNodeWithTag(chat.input).performTextReplacement("Then run the tests")
        }
        assertButtonsStandStill("sending", chat) { composeRule.onNodeWithTag("composer-btn-send").performClick() }
    }

    // endregion

    // region What the button does

    @Test
    fun `the button is one thing at a time`() {
        val idle = ComposerActionState(hasContent = false)
        assertEquals(PocketIonComposerActionMode.MIC, idle.mode)
        assertEquals(PocketIonComposerActionMode.SEND, idle.copy(hasContent = true).mode)
        assertEquals(PocketIonComposerActionMode.STOP, idle.copy(isRunning = true).mode)
        assertEquals(PocketIonComposerActionMode.SEND, idle.copy(isRunning = true, hasContent = true).mode)
        val waiting = idle.copy(isWaitingForInput = true, canStopWaiting = true)
        assertEquals("a turn that waits for you isn't over", PocketIonComposerActionMode.STOP, waiting.mode)
        assertEquals(PocketIonComposerActionMode.SEND, waiting.copy(hasContent = true).mode)
        assertEquals("nobody to tell it to", PocketIonComposerActionMode.MIC, waiting.copy(canStopWaiting = false).mode)
        assertEquals(PocketIonComposerActionMode.CONFIRM_EDIT, idle.copy(isRunning = true, isEditingQueuedMessage = true).mode)
        assertEquals(PocketIonComposerActionMode.STOP_VOICE, idle.copy(isRunning = true, isVoiceActive = true).mode)
        assertEquals(
            PocketIonComposerActionMode.FINISHING_VOICE,
            idle.copy(hasContent = true, isVoiceActive = true, isVoiceFinishing = true).mode,
        )
    }

    @Test
    fun `a tap queues only while the agent runs and waits for nothing`() {
        val running = ComposerActionState(hasContent = true, isRunning = true)
        assertTrue(running.queuesOnTap)
        assertFalse(running.copy(isRunning = false).queuesOnTap)
        assertFalse(running.copy(isWaitingForInput = true).queuesOnTap)
        assertFalse(running.copy(isHostOffline = true).queuesOnTap)
        assertFalse(running.copy(isEditingQueuedMessage = true).queuesOnTap)
        assertFalse(running.copy(isSendBlocked = true).isEnabled)
        assertTrue("offline a message can be sent, it waits", running.copy(isHostOffline = true).isEnabled)
    }

    @Test
    fun `the words in the empty box are the iPhone's`() {
        fun words(
            language: AppLanguage,
            isRunning: Boolean = false,
            isOffline: Boolean = false,
            isEditing: Boolean = false,
            isWaiting: Boolean = false,
        ) =
            resolveComposerPlaceholderText(
                isRunning = isRunning,
                isWaitingForApproval = isWaiting,
                isWaitingForQuestion = isWaiting,
                canWaitForComputer = isOffline,
                isEditingQueuedMessage = isEditing,
                language = language,
            )
        assertEquals("Reply…", words(AppLanguage.ENGLISH))
        assertEquals("回复…", words(AppLanguage.ZH_HANS))
        assertEquals("Queue for after this turn…", words(AppLanguage.ENGLISH, isRunning = true))
        assertEquals("本轮结束后发送…", words(AppLanguage.ZH_HANS, isRunning = true))
        assertEquals("Queue a message for when it’s back", words(AppLanguage.ENGLISH, isOffline = true))
        assertEquals("离线排队，恢复连接后自动发送", words(AppLanguage.ZH_HANS, isOffline = true))
        assertEquals("Queue a message for when it’s back", words(AppLanguage.ENGLISH, isOffline = true, isWaiting = true))
        assertEquals("Edit message (empty to unsend)…", words(AppLanguage.ENGLISH, isEditing = true))
        assertEquals("编辑消息（清空即撤回）…", words(AppLanguage.ZH_HANS, isEditing = true))
    }

    // endregion

    private companion object {
        const val SettleMs = 1_000L
        const val FramesToWatch = 30
        const val Pictures = "build/outputs/android_ue/composer"
        val ScreenWidth = 412.dp
        val PageMargin = 16.dp
        val Centre = 28.dp
        val OneLine = 56.dp
        val TextInset = 16.dp
        val TextAbove = 14.dp
        val TextBelow = 4.dp
        val BodyLine = 24.dp
        val BesidePlus = 60.dp
    }
}
