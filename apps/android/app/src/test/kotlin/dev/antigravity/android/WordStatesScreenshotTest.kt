package dev.antigravity.android

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import dev.antigravity.android.core.ui.components.rememberPocketIonLoadingState
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.ui.automations.AutomationActionFeedback
import dev.antigravity.android.ui.automations.AutomationsNothing
import dev.antigravity.android.ui.chat.DesktopCompatBanner
import dev.antigravity.android.ui.chat.DesktopCompatUpdateGuideSheet
import dev.antigravity.android.ui.pairing.SettingsAndCustomizationsScreen
import dev.antigravity.android.ui.projects.CustomizationsStateCard
import dev.antigravity.android.ui.review.DiffLoadingSkeleton
import dev.antigravity.android.ui.review.DiffNothingToReview
import dev.antigravity.android.ui.review.DiffRefreshFailedBanner
import dev.antigravity.android.ui.review.DiffSyncStrip
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.DiffLoadFailure
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.CustomizationsLoadPhase
import dev.antigravity.shared.model.PageContent
import dev.antigravity.shared.model.PluginWords
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.DesktopCompatibilityAction
import dev.antigravity.shared.protocol.DesktopCompatibilityAssessment
import dev.antigravity.shared.protocol.HostCapability
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The states without content of Settings, Plugins, the change review, automations and the version notice, in both
 * languages and themes, and once with the largest text. Pictures: `build/outputs/android_ue/words/`.
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h1900dp-xhdpi")
class WordStatesScreenshotTest(private val case: String) {

    @get:Rule
    val composeRule = createComposeRule()

    private val lang = if ("zh" in case) AppLanguage.ZH_HANS else AppLanguage.ENGLISH
    private val named = "MacBook Pro"

    private fun show(content: @Composable () -> Unit) {
        composeRule.setContent {
            AntigravityTheme(darkTheme = "dark" in case, language = lang) {
                val density = Density(LocalDensity.current.density, if ("large" in case) 2f else 1f)
                CompositionLocalProvider(LocalDensity provides density) {
                    Box(Modifier.fillMaxSize().background(LocalPocketIonStyle.current.colors.canvasObsidian)) { content() }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun capture(name: String) {
        composeRule.waitForIdle()
        captureScreenRoboImage("build/outputs/android_ue/words/$name-$case.png")
    }

    @Composable
    private fun Plugins(
        phase: CustomizationsLoadPhase,
        computer: String,
        message: String? = null,
        failure: SheetListFailure? = null,
    ) = CustomizationsStateCard(phase, computer, failure, message, isRetrying = false, onRetry = {})

    @Test
    fun plugins() {
        show {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Plugins(CustomizationsLoadPhase.DISCONNECTED, named, PluginWords.computerOffline(lang))
                Plugins(CustomizationsLoadPhase.DISCONNECTED, "", PluginWords.notPaired(lang))
                Plugins(CustomizationsLoadPhase.DISCONNECTED, "Cloud", PluginWords.cloudProject(lang))
                Plugins(CustomizationsLoadPhase.DISCONNECTED, "", failure = GOOGLE_SIGN_IN)
                Plugins(CustomizationsLoadPhase.DISCONNECTED, "", PluginWords.noInternet(lang))
                Plugins(CustomizationsLoadPhase.UNSUPPORTED, named)
                Plugins(CustomizationsLoadPhase.ERROR, "")
                Plugins(CustomizationsLoadPhase.LOADED, "")
            }
        }
        capture("plugins")
    }

    @Test
    fun changes() {
        fun failure(error: AntigravityRpcError, channel: RemoteConnectionChannel) =
            DiffLoadFailure.from(error, unsupportedMessage = "", channel = channel, computer = named, language = lang)
        val refused = failure(AntigravityRpcError.HttpError(403, ""), RemoteConnectionChannel.DIRECT_HOST)
        val signedOut = failure(AntigravityRpcError.HttpError(401, ""), RemoteConnectionChannel.CLOUD_RELAY)
        val old = failure(AntigravityRpcError.HttpError(504, ""), RemoteConnectionChannel.CLOUD_RELAY)
        val part = if ("large" in case) 420.dp else 250.dp
        show {
            Column {
                DiffSyncStrip(named)
                DiffRefreshFailedBanner(refused, "Alex’s MacBook Pro 16-inch", onRetry = {})
                DiffRefreshFailedBanner(signedOut, named, onRetry = {})
                DiffRefreshFailedBanner(old, named, onRetry = {})
                DiffRefreshFailedBanner(DiffLoadFailure(DiffLoadFailure.Kind.UNSUPPORTED, ""), named, onRetry = {})
                DiffLoadingSkeleton()
                Box(Modifier.height(part)) { DiffNothingToReview(PageContent.REFUSED, refused, "", onRetry = {}) }
                Box(Modifier.height(part)) { DiffNothingToReview(PageContent.FAILED, signedOut, named, onRetry = {}) }
                Box(Modifier.height(part)) { DiffNothingToReview(PageContent.FAILED, old, named, onRetry = {}) }
                Box(Modifier.height(part)) { DiffNothingToReview(PageContent.EMPTY, null, named, onRetry = {}) }
            }
        }
        capture("changes")
    }

    @Test
    fun versionsAndAutomations() {
        fun assessment(action: DesktopCompatibilityAction) = DesktopCompatibilityAssessment(
            action = action,
            serverVersion = "2.30.0",
            activeProtocolError = (action as? DesktopCompatibilityAction.RecommendMobileUpgrade)?.triggerError,
        )
        show {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf(
                    DesktopCompatibilityAction.RecommendDesktopUpgrade("2.30.0", emptyList()),
                    DesktopCompatibilityAction.RecommendDesktopUpgrade("2.30.0", listOf(HostCapability.CUSTOMIZATIONS_CATALOG, HostCapability.SIDE_QUESTION)),
                    DesktopCompatibilityAction.RequireDesktopUpgrade("2.30.0", "2.33.0"),
                    DesktopCompatibilityAction.RecommendMobileUpgrade("9.0.0", "0.2.0", "unknown field in response"),
                    DesktopCompatibilityAction.VerifyBothSides(null, UeWords.didntAnswer(named, lang)),
                ).forEach {
                    DesktopCompatBanner(assessment(it), named, lang, onOpenGuide = {}, onRetry = {}, onDismiss = {})
                }
                DesktopCompatBanner(
                    assessment(DesktopCompatibilityAction.RecommendDesktopUpgrade("2.30.0", emptyList())),
                    "",
                    lang,
                    onOpenGuide = {},
                    onRetry = {},
                    onDismiss = {},
                )
                AutomationActionFeedback(error = null, isAwaitingRunReport = true, computerName = named)
                AutomationActionFeedback(error = null, isAwaitingRunReport = true, computerName = null)
            }
        }
        capture("versions-automations")
    }

    @Test
    fun automationsWithoutAList() {
        @Composable
        fun state(content: PageContent, computers: List<String>) = AutomationsNothing(
            content = content,
            computers = computers,
            loading = rememberPocketIonLoadingState(isLoading = false),
            onRetry = {},
            onNewAutomation = {},
            hostAccessory = {},
        )
        show {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                state(PageContent.OFFLINE, listOf(named, "Mac Studio"))
                state(PageContent.FAILED, emptyList())
                state(PageContent.EMPTY, listOf(named))
                AutomationActionFeedback(error = ComputerWords.didntAnswer(named, lang), isAwaitingRunReport = false, computerName = named)
            }
        }
        capture("automations")
    }

    @Test
    fun updateTheApp() {
        show {
            DesktopCompatUpdateGuideSheet(
                assessment = DesktopCompatibilityAssessment(
                    action = DesktopCompatibilityAction.RecommendMobileUpgrade("9.0.0", "0.2.0", "unknown field in response"),
                    serverVersion = "9.0.0",
                    activeProtocolError = "unknown field in response",
                ),
                hostName = "",
                appVersion = "0.1.0",
                lang = lang,
                onRetryCheck = {},
                onDismiss = {},
            )
        }
        capture("versions-sheet")
    }

    @Test
    fun settingsWhileOffline() {
        val host = RemoteHostInstance(
            instanceId = "offline-computer",
            hostname = named,
            version = "2.36.0",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://relay.example.test/r/offline-computer",
            isOnline = false,
        )
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false, enableForegroundHeartbeatLoop = false)
        coordinator.isVerificationMode = false
        coordinator.connectionStore.seedVerificationConnection(activeHost = host, knownHosts = listOf(host), isCloudOnline = false)
        coordinator.connectionStore.markAllChannelHostsOffline(
            error = AntigravityRpcError.HttpError(400, "[9,\"instance not registered\"]"),
            preserveCloudOnline = false,
        )
        show { SettingsAndCustomizationsScreen(coordinator = coordinator, onOpenPairing = {}) }
        capture("settings")
        composeRule.onNodeWithTag("row-settings-permissions").performScrollTo().performClick()
        capture("settings-permissions")
        composeRule.onNodeWithTag("btn-settings-subpage-back").performClick()
        composeRule.onNodeWithTag("row-settings-hosts").performScrollTo().performClick()
        capture("settings-computers")
    }

    companion object {
        private val GOOGLE_SIGN_IN = SheetListFailure(SheetListFailure.Kind.SIGN_IN, isHostRefusal = false)

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun cases() = listOf("en-light", "zh-dark", "en-dark-large", "zh-light-large")
    }
}
