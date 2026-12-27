package dev.antigravity.android

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import com.github.takahirom.roborazzi.captureRoboImage
import dev.antigravity.android.core.ui.components.PocketIonInkButton
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.ui.chat.CascadeChatScreen
import dev.antigravity.android.ui.chat.NewConversationLayer
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.NewPageMiddle
import dev.antigravity.shared.model.PendingDraftConversation
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import dev.antigravity.shared.protocol.RelayInstanceInfo
import dev.antigravity.shared.protocol.RelayInstanceStatus
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A new conversation and a new automation have no card (`v2-and-automation-prompt`): a tile, a title and one line
 * stand in the middle between the bar and the two pills, and what doesn't fit scrolls.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
@OptIn(ExperimentalTestApi::class)
class NewConversationPageTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val macBook = computer("host-mbp", "MacBook Pro")
    private val macMini = computer("host-mini", "Mac mini")
    private val shop = ProjectWorkspace(
        id = "shop",
        name = "shop",
        pathDisplay = "~/demo/shop",
        workspaceUri = "file:///demo/shop",
        runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
        hostName = macBook.hostname,
        activeBranch = "main",
        originInstanceUuid = macBook.instanceId,
    )

    private fun computer(id: String, name: String, channel: RemoteConnectionChannel = RemoteConnectionChannel.CLOUD_RELAY) =
        RemoteHostInstance(
            instanceId = id,
            hostname = name,
            version = "2.36.0",
            channel = channel,
            endpointUrl = if (channel == RemoteConnectionChannel.CLOUD_RELAY) "https://antigravity.google.com/r/$id" else "http://127.0.0.1:18799",
            isOnline = true,
        )

    private enum class Page { AUTOMATION, DRAFT, CREATED }

    /** Says of the MacBook Pro that it is online or not, the way the cloud does. */
    private fun AntigravityCoreCoordinator.report(computers: List<RemoteHostInstance>) = runBlocking {
        connectionStore.syncRelayInstances(
            instances = computers.map { host ->
                RelayInstanceInfo(
                    uuid = host.instanceId,
                    name = host.hostname,
                    version = host.version,
                    supportsChunking = true,
                    status = if (host.isOnline) RelayInstanceStatus.CONNECTED else RelayInstanceStatus.DISCONNECTED,
                )
            },
            latencyMs = 24,
            succeededInstanceUuids = computers.filter { it.isOnline }.map { it.instanceId },
            allowCrossHostPromotion = false,
            cloudSucceeded = true,
        )
    }

    /** A page nobody has sent anything from, for the first of [computers], which is online or not. */
    private fun open(
        computers: List<RemoteHostInstance> = listOf(macBook, macMini),
        isOnline: Boolean = true,
        hasInternet: Boolean = true,
        page: Page = Page.AUTOMATION,
        language: AppLanguage = AppLanguage.ENGLISH,
        isDark: Boolean = true,
        fontScale: Float = 1f,
        keyboard: Dp = 0.dp,
        onLookForComputer: suspend () -> Unit = {},
    ): AntigravityCoreCoordinator {
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false, enableForegroundHeartbeatLoop = false)
        val hosts = listOf(computers.first().copy(isOnline = isOnline)) + computers.drop(1)
        val picked = hosts.first()
        coordinator.connectionStore.seedVerificationConnection(activeHost = picked, knownHosts = hosts, isCloudOnline = true)
        coordinator.isVerificationMode = false
        if (picked.channel == RemoteConnectionChannel.CLOUD_RELAY) coordinator.report(hosts)
        coordinator.connectionStore.selectHostScope(AgentsHostFilterScope.LocalHost(picked.instanceId, picked.hostname))
        coordinator.workspaceStore.seedFixture(
            projects = listOf(shop), automations = emptyList(), availableRepos = emptyList(),
            contextCandidates = emptyList(), selectedProjectId = "",
        )
        when (page) {
            Page.AUTOMATION -> coordinator.openAutomationPromptDraft()
            Page.DRAFT -> coordinator.chatStore.setPendingDraftConversation(
                draft = PendingDraftConversation(originInstanceUuid = picked.instanceId, originHostName = picked.hostname),
                workflowCommand = null,
                draftText = "A page for refunds",
            )
            Page.CREATED -> {
                coordinator.createLocalDraftConversation(projectSlug = shop.id, workspaceUri = shop.workspaceUri)
                coordinator.chatStore.setDraftInputText("A page for refunds")
            }
        }
        if (!hasInternet) coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
        composeRule.setContent {
            AntigravityTheme(darkTheme = isDark) {
                CompositionLocalProvider(
                    LocalAppLanguage provides language,
                    LocalDensity provides Density(LocalDensity.current.density, fontScale),
                ) {
                    WithKeyboard(keyboard) {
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
                            onLookForComputer = onLookForComputer,
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        return coordinator
    }

    @Composable
    private fun WithKeyboard(height: Dp, content: @Composable () -> Unit) {
        if (height == 0.dp) return content()
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, with(LocalDensity.current) { height.roundToPx() }))
            .build()
        DeviceConfigurationOverride(DeviceConfigurationOverride.WindowInsets(insets), content)
    }

    private fun node(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true)

    private fun bounds(tag: String): DpRect = node(tag).getUnclippedBoundsInRoot()

    private fun assertDp(expected: Dp, actual: Dp, what: String) =
        assertEquals("$what should be $expected", expected.value, actual.value, 0.6f)

    /** The keyboard's room is made by a view around the page, which is a root of its own. */
    private fun picture(name: String) = composeRule.onAllNodes(isRoot()).onFirst().captureRoboImage(File("$Pictures/$name.png"))

    /** A computer that is gone is only shown as gone when it stays away for a moment. */
    private fun assertWords(title: String, line: String?) {
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("new-page-title") and hasText(title), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        node("new-page-title").assertTextEquals(title)
        if (line == null) node("new-page-line").assertDoesNotExist() else node("new-page-line").assertTextEquals(line)
    }

    /** The visible pill is in the middle of its 48 dp touch target. */
    private fun pill(tag: String): DpRect = bounds(tag).let { target ->
        val inset = (target.bottom - target.top - UeSpec.Button.CHIP.dp) / 2
        DpRect(target.left, target.top + inset, target.right, target.bottom - inset)
    }

    @Test
    fun `a new automation says what to do in the middle and has no card`() {
        open()
        picture("automation")
        assertWords("Say what should run, and when", "The agent sets up the schedule with you.")
        node("chat-pending-draft-card").assertIsDisplayed()
        node("btn-draft-recheck-host").assertDoesNotExist()
        node("btn-chat-header-host-info").assertDoesNotExist()
        composeRule.onNodeWithTag("composer-btn-send").assertIsEnabled()

        val tile = bounds("new-page-tile")
        val title = bounds("new-page-title")
        assertDp(UeSpec.NewPage.TILE.dp, tile.right - tile.left, "the tile")
        assertDp(UeSpec.NewPage.TILE.dp, tile.bottom - tile.top, "the tile")
        assertDp(UeSpec.NewPage.UNDER_TILE.dp, title.top - tile.bottom, "from the tile to the title")
        assertDp(UeSpec.NewPage.UNDER_TITLE.dp, bounds("new-page-line").top - title.bottom, "from the title to the line")

        val page = bounds("chat-pending-draft-card")
        val room = bounds("chat-pull-refresh")
        assertDp((room.top + room.bottom) / 2, (page.top + page.bottom) / 2, "the middle between the bar and the pills")
        assertDp(ScreenWidth / 2, (tile.left + tile.right) / 2, "the middle of the page")
        assertTrue("the room ends above the pills", room.bottom <= pill("draft-project-selector").top)
    }

    @Test
    fun `the two pills of Home stand at the left above the composer`() {
        open()
        val project = pill("draft-project-selector")
        val computer = pill("draft-host-selector")
        val composer = bounds("chat-composer-shell")
        assertDp(composer.left, project.left, "the left side")
        assertDp(UeSpec.NewPage.PILLS.dp, computer.left - project.right, "between the pills")
        assertDp(UeSpec.NewPage.PILLS.dp, composer.top - project.bottom, "from the pills to the composer")
        node("draft-host-selector").assert(
            SemanticsMatcher("says what a tap does") {
                it.config.getOrNull(SemanticsActions.OnClick)?.label == "Pick another computer"
            },
        )
    }

    @Test
    fun `with one computer there is nothing to pick`() {
        open(computers = listOf(macBook), isOnline = false)
        node("draft-project-selector").assertIsDisplayed()
        node("draft-host-selector").assertDoesNotExist()
        assertWords("MacBook Pro is offline", "Your text is kept. Send it when the computer is back.")
    }

    @Test
    fun `while the computer is offline the text waits and there is Retry`() {
        val coordinator = open(isOnline = false)
        assertWords(
            "MacBook Pro is offline",
            "Your text is kept. Send it when the computer is back, or pick another one below.",
        )
        picture("offline")
        node("btn-draft-recheck-host").assertIsDisplayed()
        val retry = bounds("btn-draft-recheck-host")
        assertDp(48.dp, retry.bottom - retry.top, "Retry")
        assertDp(UeSpec.NewPage.ABOVE_BUTTON.dp, retry.top - bounds("new-page-line").bottom, "from the line to Retry")
        composeRule.onNodeWithTag("composer-btn-send").assertIsNotEnabled()
        assertTrue("the text is kept", coordinator.chatStore.state.value.draftInputText.isNotBlank())
        composeRule.onNodeWithTag("composer-text-input").performTextReplacement("")
        composeRule.waitForIdle()
        // Send is off, so the box must not promise that a message waits.
        composeRule.onNodeWithText("Ask anything…", useUnmergedTree = true).assertIsDisplayed()
        node("draft-host-selector").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Offline"))
    }

    @Test
    fun `without internet the page says so in Chinese and in light`() {
        open(hasInternet = false, language = AppLanguage.ZH_HANS, isDark = false)
        assertWords("无网络连接", "文字会保留，联网后再发送。")
        picture("no-internet-zh-light")
        node("btn-draft-recheck-host").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-btn-send").assertIsNotEnabled()
    }

    @Test
    fun `a new conversation asks what to build`() {
        open(page = Page.DRAFT, language = AppLanguage.ZH_HANS)
        picture("conversation-zh")
        assertWords("要做点什么？", line = null)
        node("btn-draft-recheck-host").assertDoesNotExist()
    }

    /** The "+" of a project in the sidebar: the conversation has a row already, but nothing was sent from it. */
    @Test
    fun `a conversation that was only created is the same page`() {
        val coordinator = open(page = Page.CREATED)
        assertWords("What should we build?", line = null)
        node("chat-empty-ready-card").assertIsDisplayed()
        composeRule.onNodeWithText("New conversation", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("New Conversation", useUnmergedTree = true).assertDoesNotExist()
        node("btn-chat-header-host-info").assertDoesNotExist()
        composeRule.onNodeWithTag("draft-project-selector").assertContentDescriptionContains("Project, shop")
        composeRule.onNodeWithTag("draft-host-selector").assertContentDescriptionContains("Computer, MacBook Pro")
        composeRule.onNodeWithTag("composer-btn-send").assertIsEnabled()

        val id = coordinator.chatState.value.activeCascadeId
        composeRule.onNodeWithTag("draft-host-selector").performClick()
        composeRule.onNodeWithTag("draft-host-option-${macMini.instanceId}").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("draft-host-selector").assertContentDescriptionContains("Computer, Mac mini")
        composeRule.onNodeWithTag("draft-project-selector").assertContentDescriptionContains("Project, No project")
        val row = coordinator.syncState.value.summaries.single { it.cascadeId == id }
        assertEquals(macMini.instanceId, row.originInstanceUuid)
        assertEquals("A page for refunds", coordinator.chatState.value.draftInputText)
        assertNull(coordinator.chatState.value.pendingDraftConversation)
    }

    @Test
    fun `a conversation that was only created waits for its computer`() {
        val coordinator = open(page = Page.CREATED)
        composeRule.onNodeWithTag("composer-btn-send").assertIsEnabled()
        coordinator.report(listOf(macBook.copy(isOnline = false), macMini))
        assertWords(
            "MacBook Pro is offline",
            "Your text is kept. Send it when the computer is back, or pick another one below.",
        )
        picture("conversation-offline")
        node("btn-draft-recheck-host").assertIsDisplayed()
        node("draft-host-selector").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Offline"))
        composeRule.onNodeWithTag("composer-btn-send").assertIsNotEnabled()
        composeRule.onNodeWithText("Reconnecting", substring = true, useUnmergedTree = true).assertDoesNotExist()

        coordinator.report(listOf(macBook, macMini))
        assertWords("What should we build?", line = null)
        composeRule.onNodeWithTag("composer-btn-send").assertIsEnabled()
    }

    @Test
    fun `Retry turns while it looks for a computer over the relay`() = assertRetryLooksOnce(listOf(macBook, macMini))

    @Test
    fun `Retry turns while it looks for a computer on the local network`() =
        assertRetryLooksOnce(listOf(computer("direct-mbp", "MacBook Pro", RemoteConnectionChannel.DIRECT_HOST)))

    private fun assertRetryLooksOnce(computers: List<RemoteHostInstance>) {
        var looks = 0
        val answer = CompletableDeferred<Unit>()
        open(computers = computers, isOnline = false) {
            looks += 1
            answer.await()
        }
        val retry = composeRule.onNodeWithTag("btn-draft-recheck-host")
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("btn-draft-recheck-host").fetchSemanticsNodes().isNotEmpty()
        }
        retry.assertIsEnabled()
        val size = bounds("btn-draft-recheck-host")

        composeRule.mainClock.autoAdvance = false
        retry.performClick()
        composeRule.mainClock.advanceTimeBy(AntigravityMotion.Loading.SHOW_DELAY_MS * 2L)
        retry.assertIsNotEnabled().assertTextEquals("Retry")
        retry.captureRoboImage(File("$Pictures/looking-${computers.size}.png"))
        assertEquals(size, bounds("btn-draft-recheck-host"))
        retry.performClick()
        composeRule.mainClock.advanceTimeByFrame()
        assertEquals("one look at a time", 1, looks)

        composeRule.mainClock.autoAdvance = true
        answer.complete(Unit)
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodes(hasTestTag("btn-draft-recheck-host") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        retry.performClick()
        composeRule.waitUntil(5_000) { looks == 2 }
    }

    @Test
    @Config(qualifiers = "w360dp-h740dp-xhdpi")
    fun `at the largest text over the keyboard everything can be scrolled to`() {
        open(isOnline = false, fontScale = 2f, keyboard = 260.dp)
        picture("offline-largest-text")
        assertTrue("the composer stands over the keyboard", bounds("chat-composer-shell").bottom <= (740 - 260).dp)
        val tile = bounds("new-page-tile")
        assertDp(UeSpec.NewPage.TILE.dp, tile.bottom - tile.top, "the tile keeps its size")
        node("btn-draft-recheck-host").performScrollTo().assertIsDisplayed()
        node("new-page-title").performScrollTo().assertIsDisplayed()
        node("draft-project-selector").assertIsDisplayed()
        node("draft-host-selector").assertIsDisplayed()
    }

    @Test
    fun `the middle goes at once and fades only where movement is reduced`() {
        var middle by mutableStateOf<NewPageMiddle?>(NewPageMiddle.Conversation)
        var isReduced by mutableStateOf(false)
        composeRule.setContent {
            AntigravityTheme(reducedMotionOverride = isReduced) {
                NewConversationLayer(middle = middle, tag = "page", isChecking = false, onRetry = {})
            }
        }
        composeRule.mainClock.autoAdvance = false
        fun send() {
            middle = null
            showChange()
            // As TalkBack reads it. The unmerged tree also lists what was cleared.
            composeRule.onNodeWithTag("page").assertDoesNotExist()
        }
        send()
        node("page").assertDoesNotExist()
        node("page-leaving").assertDoesNotExist()

        isReduced = true
        middle = NewPageMiddle.Conversation
        showChange()
        node("page").assertIsDisplayed()
        send()
        composeRule.mainClock.advanceTimeBy(UeSpec.Motion.Base.FADE / 2L)
        node("page-leaving").assertExists()
        composeRule.mainClock.advanceTimeBy(UeSpec.Motion.Base.FADE.toLong())
        showChange()
        node("page").assertDoesNotExist()
        node("page-leaving").assertDoesNotExist()
    }

    @Test
    fun `Retry keeps its size and its name while it looks and can't be tapped twice`() {
        var isLoading by mutableStateOf(false)
        composeRule.setContent {
            AntigravityTheme {
                PocketIonInkButton(text = "Retry", onClick = {}, isLoading = isLoading, modifier = Modifier.testTag("retry"))
            }
        }
        val before = bounds("retry")
        composeRule.onNodeWithTag("retry").assertIsEnabled()
        composeRule.mainClock.autoAdvance = false
        isLoading = true
        showChange()
        composeRule.mainClock.advanceTimeBy(AntigravityMotion.Loading.SHOW_DELAY_MS * 2L)
        assertEquals(before, bounds("retry"))
        composeRule.onNodeWithTag("retry").assertIsNotEnabled().assertTextEquals("Retry")
        composeRule.onNodeWithTag("retry").captureRoboImage(File("$Pictures/retry-looking.png"))
    }

    /** While the test holds the clock nobody else tells Compose that a value has changed. */
    private fun showChange() = repeat(3) {
        Snapshot.sendApplyNotifications()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
    }

    private companion object {
        const val Pictures = "build/outputs/android_ue/new-page"
        val ScreenWidth = 412.dp
    }
}
