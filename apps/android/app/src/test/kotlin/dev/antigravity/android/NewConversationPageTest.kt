package dev.antigravity.android

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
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
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import dev.antigravity.shared.protocol.RelayInstanceInfo
import dev.antigravity.shared.protocol.RelayInstanceStatus
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A new conversation and a new automation have no card (`v2-android-automation-prompt`): a tile, a title and one line
 * stand in the middle between the bar and the two pills, and what doesn't fit scrolls.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class NewConversationPageTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val macBook = computer("host-mbp", "MacBook Pro")
    private val macMini = computer("host-mini", "Mac mini")

    private fun computer(id: String, name: String) = RemoteHostInstance(
        instanceId = id,
        hostname = name,
        version = "2.36.0",
        channel = RemoteConnectionChannel.CLOUD_RELAY,
        endpointUrl = "https://antigravity.google.com/r/$id",
        isOnline = true,
    )

    /** The page of a draft for the MacBook Pro, which the cloud reports as online or not. */
    private fun open(
        computers: List<RemoteHostInstance> = listOf(macBook, macMini),
        isOnline: Boolean = true,
        hasInternet: Boolean = true,
        isAutomation: Boolean = true,
        language: AppLanguage = AppLanguage.ENGLISH,
        isDark: Boolean = true,
        fontScale: Float = 1f,
    ): AntigravityCoreCoordinator {
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false, enableForegroundHeartbeatLoop = false)
        val hosts = computers.map { if (it == macBook) it.copy(isOnline = isOnline) else it }
        coordinator.connectionStore.seedVerificationConnection(activeHost = hosts.first(), knownHosts = hosts, isCloudOnline = true)
        coordinator.isVerificationMode = false
        runBlocking {
            coordinator.connectionStore.syncRelayInstances(
                instances = hosts.map { host ->
                    RelayInstanceInfo(
                        uuid = host.instanceId,
                        name = host.hostname,
                        version = host.version,
                        supportsChunking = true,
                        status = if (host.isOnline) RelayInstanceStatus.CONNECTED else RelayInstanceStatus.DISCONNECTED,
                    )
                },
                latencyMs = 24,
                succeededInstanceUuids = hosts.filter { it.isOnline }.map { it.instanceId },
                allowCrossHostPromotion = false,
                cloudSucceeded = true,
            )
        }
        coordinator.connectionStore.selectHostScope(AgentsHostFilterScope.LocalHost(macBook.instanceId, macBook.hostname))
        if (isAutomation) {
            coordinator.openAutomationPromptDraft()
        } else {
            coordinator.chatStore.setPendingDraftConversation(
                draft = PendingDraftConversation(originInstanceUuid = macBook.instanceId, originHostName = macBook.hostname),
                workflowCommand = null,
                draftText = "A page for refunds",
            )
        }
        if (!hasInternet) coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
        composeRule.setContent {
            AntigravityTheme(darkTheme = isDark) {
                CompositionLocalProvider(
                    LocalAppLanguage provides language,
                    LocalDensity provides Density(LocalDensity.current.density, fontScale),
                ) {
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

    private fun node(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true)

    private fun bounds(tag: String): DpRect = node(tag).getUnclippedBoundsInRoot()

    private fun assertDp(expected: Dp, actual: Dp, what: String) =
        assertEquals("$what should be $expected", expected.value, actual.value, 0.6f)

    private fun picture(name: String) = composeRule.onRoot().captureRoboImage(File("$Pictures/$name.png"))

    private fun assertWords(title: String, line: String?) {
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
    fun `while the computer is offline the text waits and Retry looks again`() {
        val coordinator = open(isOnline = false)
        picture("offline")
        assertWords(
            "MacBook Pro is offline",
            "Your text is kept. Send it when the computer is back, or pick another one below.",
        )
        node("btn-draft-recheck-host").assertIsDisplayed()
        val retry = bounds("btn-draft-recheck-host")
        assertDp(48.dp, retry.bottom - retry.top, "Retry")
        assertDp(UeSpec.NewPage.ABOVE_BUTTON.dp, retry.top - bounds("new-page-line").bottom, "from the line to Retry")
        composeRule.onNodeWithTag("composer-btn-send").assertIsNotEnabled()
        assertTrue("the text is kept", coordinator.chatStore.state.value.draftInputText.isNotBlank())
        node("draft-host-selector").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Offline"))
    }

    @Test
    fun `without internet the page says so in Chinese and in light`() {
        open(hasInternet = false, language = AppLanguage.ZH_HANS, isDark = false)
        picture("no-internet-zh-light")
        assertWords("无网络连接", "文字会保留，联网后再发送。")
        node("btn-draft-recheck-host").assertIsDisplayed()
        composeRule.onNodeWithTag("composer-btn-send").assertIsNotEnabled()
    }

    @Test
    fun `a new conversation asks what to build`() {
        open(isAutomation = false, language = AppLanguage.ZH_HANS)
        picture("conversation-zh")
        assertWords("要做点什么？", line = null)
        node("btn-draft-recheck-host").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w360dp-h480dp-xhdpi")
    fun `at the largest text with little room everything can be scrolled to`() {
        open(isOnline = false, fontScale = 2f)
        picture("offline-largest-text")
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
            repeat(3) { composeRule.mainClock.advanceTimeByFrame() }
            node("page").assertDoesNotExist()
        }
        send()
        node("page-leaving").assertDoesNotExist()

        isReduced = true
        middle = NewPageMiddle.Conversation
        repeat(3) { composeRule.mainClock.advanceTimeByFrame() }
        node("page").assertIsDisplayed()
        send()
        composeRule.mainClock.advanceTimeBy(UeSpec.Motion.Base.FADE / 2L)
        node("page-leaving").assertExists()
        composeRule.mainClock.advanceTimeBy(UeSpec.Motion.Base.FADE.toLong())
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
        composeRule.mainClock.advanceTimeBy(AntigravityMotion.Loading.SHOW_DELAY_MS * 2L)
        assertEquals(before, bounds("retry"))
        composeRule.onNodeWithTag("retry").assertIsNotEnabled().assertTextEquals("Retry")
        composeRule.onNodeWithTag("retry").captureRoboImage(File("$Pictures/retry-looking.png"))
    }

    private companion object {
        const val Pictures = "build/outputs/android_ue/new-page"
        val ScreenWidth = 412.dp
    }
}
