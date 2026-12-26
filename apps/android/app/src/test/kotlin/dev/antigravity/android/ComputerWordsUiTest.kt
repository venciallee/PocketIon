package dev.antigravity.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.automations.AutomationActionFeedback
import dev.antigravity.android.ui.automations.automationHostLabel
import dev.antigravity.android.ui.chat.DesktopCompatBanner
import dev.antigravity.android.ui.pairing.SettingsAndCustomizationsScreen
import dev.antigravity.android.ui.projects.LiveCustomizationsStateCard
import dev.antigravity.android.ui.projects.ProjectRulesAndSkillsScreen
import dev.antigravity.android.ui.review.DiffLoadFailureView
import dev.antigravity.android.ui.review.DiffLoadingSkeleton
import dev.antigravity.android.ui.review.DiffRefreshFailedBanner
import dev.antigravity.android.ui.review.TurnDiffReviewScreen
import dev.antigravity.android.ui.review.couldntBecause
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.domain.DiffLoadFailure
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CustomizationsLoadPhase
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.DesktopCompatibilityAction
import dev.antigravity.shared.protocol.DesktopCompatibilityAssessment
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What Settings, Plugins and the change review say about a computer: its name, or "your computer", and never a code. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class ComputerWordsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var opened: AntigravityCoreCoordinator? = null

    @After
    fun close() {
        opened?.let { runBlocking { it.close() } }
    }

    private fun liveCoordinator() = AntigravityCoreCoordinator(
        autoPreloadConversations = false,
        enableForegroundHeartbeatLoop = false,
    ).also {
        it.isVerificationMode = false
        opened = it
    }

    /** A paired computer that is offline, with the [hostname] it told the app. */
    private fun offlineCoordinator(hostname: String) = liveCoordinator().also {
        val host = RemoteHostInstance(
            instanceId = "offline-computer",
            hostname = hostname,
            version = "2.36.0",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://relay.example.test/r/offline-computer",
            isOnline = false,
        )
        it.connectionStore.seedVerificationConnection(activeHost = host, knownHosts = listOf(host), isCloudOnline = false)
        it.connectionStore.markAllChannelHostsOffline(
            error = AntigravityRpcError.HttpError(400, "[9,\"instance not registered\"]"),
            preserveCloudOnline = false,
        )
    }

    private fun show(language: AppLanguage = AppLanguage.ENGLISH, fontScale: Float = 1f, content: @Composable () -> Unit) {
        composeRule.setContent {
            AntigravityTheme(language = language) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale), content = content)
            }
        }
        composeRule.waitForIdle()
    }

    private fun assertShown(text: String) = composeRule.onNodeWithText(text, useUnmergedTree = true).assertExists()

    private fun assertNowhere(text: String) =
        composeRule.onAllNodesWithText(text, substring = true, ignoreCase = true, useUnmergedTree = true).assertCountEquals(0)

    private fun assertNotCut(text: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        assertFalse("Cut: $text", layouts.single().hasVisualOverflow)
    }

    @Composable
    private fun PluginsPage(coordinator: AntigravityCoreCoordinator) =
        ProjectRulesAndSkillsScreen(coordinator = coordinator, isGlobalCustomizations = true, onBack = {})

    @Test
    fun `plugins without a computer say so instead of naming one`() {
        val coordinator = liveCoordinator()
        show { PluginsPage(coordinator) }
        composeRule.waitUntil(WAIT_MS) { coordinator.settingsStore.state.value.customizationsLoadPhase == CustomizationsLoadPhase.DISCONNECTED }
        composeRule.waitForIdle()
        assertShown("Not connected")
        assertShown("Connect a computer to see its plugins.")
        assertNowhere("desktop")
        assertNowhere("is offline")
    }

    @Test
    fun `plugins of a computer that is offline name it`() {
        val coordinator = offlineCoordinator("Mac Studio")
        show { PluginsPage(coordinator) }
        composeRule.waitUntil(WAIT_MS) { coordinator.settingsStore.state.value.customizationsLoadPhase == CustomizationsLoadPhase.DISCONNECTED }
        composeRule.waitForIdle()
        assertShown("Mac Studio is offline")
        assertNowhere("Not connected")
    }

    private fun openRefusedChanges(status: HttpStatusCode) {
        val coordinator = liveCoordinator()
        coordinator.conversationSyncStore.upsertSummary(
            CascadeSummary(
                cascadeId = CONVERSATION,
                title = "Tidy the build",
                projectSlug = "sample-svc",
                workspaceUri = "file:///Users/dev/workspace/sample-svc",
                status = CortexStepStatus.DONE,
                stepCount = 1,
                originHostName = "Mac Studio",
            ),
        )
        coordinator.chatStore.setActiveCascade(CONVERSATION, markLoadingIfEmpty = false)
        coordinator.reviewStore.resetForConversation()
        val client = AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "lan-dev",
                hostname = "Mac Studio",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                endpointUrl = "http://127.0.0.1:9",
                isOnline = true,
            ),
            httpClientOverride = HttpClient(MockEngine { respond("HTTP ${status.value}", status) }),
        )
        runBlocking { coordinator.reviewStore.refreshTurnDiff(client = client, cascadeId = CONVERSATION) }
        show { TurnDiffReviewScreen(coordinator = coordinator, onBack = {}) }
        composeRule.onNodeWithTag("diff-load-failed").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-diff-retry").assertIsDisplayed()
        assertShown("Mac Studio refused access")
        assertShown("Sign in again on Mac Studio, then retry.")
        assertNowhere(status.value.toString())
        assertNowhere("http")
    }

    @Test
    fun `changes refused with 401 name the computer and no code`() = openRefusedChanges(HttpStatusCode.Unauthorized)

    @Test
    fun `changes refused with 403 name the computer and no code`() = openRefusedChanges(HttpStatusCode.Forbidden)

    @Test
    fun `waiting shows no word, and TalkBack still says what for`() {
        show {
            Column {
                LiveCustomizationsStateCard(CustomizationsLoadPhase.LOADING, "Mac Studio", null, isGlobalMode = true, onRetry = {})
                DiffLoadingSkeleton(contentDescription = "Loading changed files")
            }
        }
        composeRule.onNodeWithContentDescription("Loading plugins").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Loading changed files").assertIsDisplayed()
        assertNowhere("Loading")
    }

    @Test
    fun `Chinese writes your computer without a space`() {
        val coordinator = offlineCoordinator("Antigravity Desktop")
        show(AppLanguage.ZH_HANS) { SettingsAndCustomizationsScreen(coordinator = coordinator, onOpenPairing = {}) }
        assertShown("你的电脑已离线 · 点按重试或切换电脑")
        composeRule.onNodeWithTag("row-settings-hosts").performClick()
        composeRule.waitForIdle()
        assertShown("你的电脑已离线")
        assertNowhere("主机")
    }

    @Test
    fun `the version notice writes your computer without a space in Chinese`() {
        show(AppLanguage.ZH_HANS) {
            DesktopCompatBanner(
                assessment = DesktopCompatibilityAssessment(
                    action = DesktopCompatibilityAction.RecommendDesktopUpgrade("2.30.0", emptyList()),
                    serverVersion = "2.30.0",
                ),
                hostName = "",
                lang = AppLanguage.ZH_HANS,
                onOpenGuide = {},
                onRetry = {},
                onCopyDiagnostics = {},
                onDismiss = {},
            )
        }
        assertShown("你的电脑当前为 Antigravity 2.30.0")
    }

    @Test
    fun `a run that waits for its report names the computer, in Chinese without a space`() {
        show(AppLanguage.ZH_HANS) {
            Column {
                AutomationActionFeedback(error = null, isAwaitingRunReport = true, computerName = "Mac Studio")
                AutomationActionFeedback(error = null, isAwaitingRunReport = true, computerName = "Desktop")
            }
        }
        assertShown("Mac Studio 已接受本次运行，但还没有上报。开始后会显示在运行记录中。")
        assertShown("你的电脑已接受本次运行，但还没有上报。开始后会显示在运行记录中。")
    }

    @Test
    fun `a plan that could not be approved says why, without a code`() {
        fun sentence(error: Throwable, language: AppLanguage) =
            couldntBecause(language.t("approve the plan", "批准计划"), error, "Mac Studio", isCloudRelay = false, lang = language)

        assertEquals(
            "Couldn’t approve the plan · Mac Studio answered with an error.",
            sentence(AntigravityRpcError.HttpError(500, "HTTP 500"), AppLanguage.ENGLISH),
        )
        assertEquals("无法批准计划 · Mac Studio 拒绝了访问", sentence(AntigravityRpcError.HttpError(403, "HTTP 403"), AppLanguage.ZH_HANS))
    }

    @Test
    fun `automations of a computer without a name are on this computer, and in the cloud on Cloud`() {
        fun label(state: ConnectionState, language: AppLanguage) =
            automationHostLabel(state, pairedHosts = emptyList(), isVerificationMode = false, lang = language).name

        val unnamed = ConnectionState(
            activeHost = RemoteHostInstance(instanceId = "a", hostname = "Antigravity Desktop", endpointUrl = "https://relay.example.test/r/a"),
        )
        assertEquals("This computer", label(unnamed, AppLanguage.ENGLISH))
        assertEquals("这台电脑", label(unnamed, AppLanguage.ZH_HANS))
        assertEquals("云端", label(ConnectionState(isCloudOnline = true), AppLanguage.ZH_HANS))
    }

    @Test
    fun `failed changes are readable in full with the largest text and a long name`() {
        val name = "Alex’s MacBook Pro 16-inch"
        val refused = DiffLoadFailure(DiffLoadFailure.Kind.AUTH, "")
        show(fontScale = 2f) {
            Column {
                DiffRefreshFailedBanner(refused, name, onRetry = {})
                Box(Modifier.height(560.dp)) { DiffLoadFailureView(refused, name, onRetry = {}) }
            }
        }
        assertNotCut("$name refused access · these may not be the latest changes")
        assertNotCut("$name refused access")
        assertNotCut("Sign in again on $name, then retry.")
    }

    @Test
    fun `permissions of a computer that is offline are readable in full with the largest text`() {
        val coordinator = offlineCoordinator("Mac Studio")
        show(fontScale = 2f) { SettingsAndCustomizationsScreen(coordinator = coordinator, onOpenPairing = {}) }
        composeRule.onNodeWithTag("row-settings-permissions").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertNotCut("Mac Studio is offline · Connect to sync")
        assertNotCut("Mac Studio is offline. Connect it to sync permission settings.")
    }

    @Test
    fun `the note under the permissions says whose settings change with it`() {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator().also { opened = it }
        val name = coordinator.connectionState.value.activeHost?.hostname
        show(fontScale = 2f) { SettingsAndCustomizationsScreen(coordinator = coordinator, onOpenPairing = {}) }
        composeRule.onNodeWithTag("row-settings-permissions").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertNotCut("Auto runs only on your own computer. Changing this here also changes Antigravity on $name.")
        composeRule.onNodeWithTag("settings-permissions-scope-remote").performClick()
        composeRule.waitForIdle()
        assertNotCut("Cloud conversations run in an isolated VM. Auto runs only on your own computer.")
    }

    private companion object {
        const val CONVERSATION = "words-review"
        const val WAIT_MS = 5_000L
    }
}
