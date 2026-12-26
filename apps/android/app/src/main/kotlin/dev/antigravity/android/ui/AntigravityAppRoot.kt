package dev.antigravity.android.ui

import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.platform.CloudRelayCookieBridge
import dev.antigravity.android.core.ui.components.AntigravityTopNoticeBanner
import dev.antigravity.android.core.ui.components.DEFAULT_TOP_NOTICE_AUTO_DISMISS_MS
import dev.antigravity.android.core.ui.components.DefaultTopBarNoticeClearance
import dev.antigravity.android.core.ui.components.LocalOpenSheets
import dev.antigravity.android.core.ui.components.OpenSheets
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.rememberInteractiveImeScrubber
import dev.antigravity.android.core.ui.theme.AntigravityDesignProfile
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.automations.AutomationDetailScreen
import dev.antigravity.android.ui.automations.AutomationEditScreen
import dev.antigravity.android.ui.automations.AutomationNewScreen
import dev.antigravity.android.ui.automations.AutomationsScreen
import dev.antigravity.android.ui.chat.AddContextSheetScreen
import dev.antigravity.android.ui.chat.AndroidChatSyncDeduplicator
import dev.antigravity.android.ui.chat.AndroidChatSyncKey
import dev.antigravity.android.ui.chat.AndroidChatSyncTriggerSource
import dev.antigravity.android.ui.chat.CascadeChatScreen
import dev.antigravity.android.ui.chat.ChatPlaceScreen
import dev.antigravity.android.ui.chat.ChatReadingPlaceKeeper
import dev.antigravity.android.ui.chat.evaluateAndroidChatSyncTrigger
import dev.antigravity.android.ui.chat.ConversationActivitySheet
import dev.antigravity.android.ui.chat.ConversationOverviewSheet
import dev.antigravity.android.ui.chat.LocalKnownCommands
import dev.antigravity.android.ui.chat.ModelAndModeSheetScreen
import dev.antigravity.android.ui.chat.PermissionsPresetOverlayScreen
import dev.antigravity.android.ui.chat.SideQuestionSheet
import dev.antigravity.android.ui.chat.SlashMenuOverlayScreen
import dev.antigravity.android.ui.chat.StructuredQuestionScreen
import dev.antigravity.android.ui.chat.SwarmBoardSheet
import dev.antigravity.android.ui.home.AgentsHomeScreen
import dev.antigravity.android.ui.home.AgentsSidebarDrawerContent
import dev.antigravity.android.ui.home.ConversationContextSheetScreen
import dev.antigravity.android.ui.home.DisplayOptionsOverlayScreen
import dev.antigravity.android.ui.home.sidebarDrawerWidth
import dev.antigravity.android.ui.launch.LocalLaunchMotion
import dev.antigravity.android.ui.liveprogress.AndroidLiveUpdatesSpecGallery
import dev.antigravity.android.ui.liveprogress.AndroidNotificationDispatcher
import dev.antigravity.android.ui.liveprogress.defaultLiveProgressSpecSnapshot
import dev.antigravity.android.ui.pairing.CloudRelaySignInScreen
import dev.antigravity.android.ui.pairing.RemoteControlQrScannerDialog
import dev.antigravity.android.ui.pairing.SettingsAndCustomizationsScreen
import dev.antigravity.android.ui.pairing.WelcomeAndPairingScreen
import dev.antigravity.android.ui.projects.CreateProjectScreen
import dev.antigravity.android.ui.projects.ProjectRulesAndSkillsScreen
import dev.antigravity.android.ui.review.ImplementationPlanReviewScreen
import dev.antigravity.android.ui.review.SingleFileDiffSheet
import dev.antigravity.android.ui.review.TurnDiffReviewScreen
import dev.antigravity.android.ui.time.ProvidePageNow
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.CapabilityNoticeEvent
import dev.antigravity.shared.model.ActionFeedback
import dev.antigravity.shared.model.ActionFeedbackKind
import dev.antigravity.shared.model.ActionFeedbackTone
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.domain.EsddVerificationFixtures
import dev.antigravity.shared.domain.connectingComputerName
import dev.antigravity.shared.domain.signInComputerName
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.AppAppearanceMode
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.EsddVerifySceneCase
import dev.antigravity.shared.model.LaunchPage
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RepoBranchesSnapshot
import dev.antigravity.shared.protocol.SapisidHashGenerator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class DrawerAnimationJobHolder(var job: Job? = null)

private sealed interface AppRoute {
    data object NewConversationHome : AppRoute
    data class DisplayOptions(val expandSortMenu: Boolean = false) : AppRoute
    data class ContextMenu(val cascadeId: String) : AppRoute
    data object CreateProject : AppRoute
    data class Automations(val expandedMenuId: String? = null) : AppRoute
    data class AutomationDetail(val automationId: String) : AppRoute
    data class AutomationEdit(val automationId: String) : AppRoute
    data object AutomationNew : AppRoute
    data class CascadeChat(val cascadeId: String) : AppRoute
    data class PermissionsPreset(val isRemote: Boolean = false) : AppRoute
    data object AddContext : AppRoute
    data class SlashMenu(val includeSideQuestionPreview: Boolean = false) : AppRoute
    data object ModelAndMode : AppRoute
    data object StructuredQuestion : AppRoute
    data object PlanReview : AppRoute
    data object TurnDiffReview : AppRoute
    data object LiveUpdatesSpec : AppRoute
    data class RulesAndSkills(
        val projectName: String = "",
        val workspaceUri: String? = null,
        val originInstanceUuid: String? = null,
        val isCloudProject: Boolean = false,
        val isGlobalCustomizations: Boolean = false,
    ) : AppRoute
    data object Settings : AppRoute
    data object Pairing : AppRoute
    data class CloudRelaySignIn(val targetRelayUrl: String = SapisidHashGenerator.DEFAULT_ORIGIN) : AppRoute

    val isAutomationForm: Boolean get() = this == AutomationNew || this is AutomationEdit
}

private fun AppRoute.chatPlaceScreen(): ChatPlaceScreen = when (this) {
    is AppRoute.CascadeChat -> ChatPlaceScreen.Chat(cascadeId)
    AppRoute.PlanReview,
    AppRoute.TurnDiffReview,
    AppRoute.Settings,
    is AppRoute.RulesAndSkills,
    -> ChatPlaceScreen.OnTopOfChat
    else -> ChatPlaceScreen.Elsewhere
}

private fun AppRoute.launchPage(): LaunchPage = when (this) {
    AppRoute.NewConversationHome -> LaunchPage.HOME
    AppRoute.Pairing -> LaunchPage.WELCOME
    else -> LaunchPage.OTHER
}

private enum class ChatOverlaySheet {
    NONE,
    ADD_CONTEXT,
    MODEL_AND_MODE,
    PERMISSIONS_PRESET,
    SLASH_MENU,
    OVERVIEW,
    SIDE_QUESTION,
    SWARM_BOARD,
    ACTIVITY_CENTER,
}

enum class AndroidShowcaseScene(val rawValue: String) {
    WELCOME("UE00_WELCOME"),
    CONNECT_HOST("UE00B_CONNECT_HOST"),
    GLOBAL_SEARCH("UE01C_GLOBAL_SEARCH"),
    AUTOMATION_NEW("UE06D_AUTOMATION_NEW"),
    CONVERSATION_OVERVIEW("UE07C_CONVERSATION_OVERVIEW"),
    MODEL_USAGE("UE09B_MODEL_USAGE"),
    LIVE_UPDATE_NOTIFICATION("UE13B_LIVE_UPDATE_NOTIFICATION"),
    STEPS_RAIL_RUNNING("UE07E_STEPS_RAIL_RUNNING"),
    STEPS_RAIL_DONE("UE07F_STEPS_RAIL_DONE"),
    STEPS_RAIL_OPEN("UE07G_STEPS_RAIL_OPEN"),
    STEPS_RAIL_WAITING("UE07H_STEPS_RAIL_WAITING"),
    PICK_HOME("UE21_HOME"),
    PICK_SEARCH_NO_MATCHES("UE21_SEARCH_EMPTY"),
    PICK_SEARCH_NOTHING("UE21_SEARCH_NOTHING"),
    PICK_BRANCH("UE21_BRANCH"),
    PICK_BRANCH_LOADING("UE21_BRANCH_LOADING"),
    PICK_BRANCH_FAILED("UE21_BRANCH_ERROR"),
    PICK_BRANCH_OFFLINE("UE21_BRANCH_OFFLINE"),
    PICK_PROJECT("UE21_PROJECT"),
    PICK_MODEL("UE21_MODEL"),
    PICK_MODEL_LOCKED("UE21_MODEL_LOCKED"),
}

/**
 * Root Jetpack Compose application shell routing across all 20 aligned UE states (`UE01`..`UE15`),
 * New Conversation Home + Interactive Left Modal Navigation Drawer (with left-to-right swipe open
 * and right-to-left swipe close), v2.33 orchestration sheets, and pairing/settings flows.
 */
@Composable
fun AntigravityAppRoot(
    coordinator: AntigravityCoreCoordinator,
    initialVerifyScene: EsddVerifySceneCase? = null,
    initialShowcaseScene: AndroidShowcaseScene? = null,
    darkThemeOverride: Boolean? = null,
    deepLinkCascadeId: String? = null,
    deepLinkNavigationNonce: Int = 0,
    noticeAutoDismissMs: Long = DEFAULT_TOP_NOTICE_AUTO_DISMISS_MS,
    onResolvedDarkThemeChanged: (Boolean) -> Unit = {},
    onBiometricPrompt: (title: String, onSuccess: () -> Unit) -> Unit = { _, onSuccess -> onSuccess() },
    onRequestNotificationPermission: (forceFromUserToggle: Boolean) -> Unit = {},
    onLaunchPageChanged: (LaunchPage) -> Unit = {},
) {
    val knownCommands by remember(coordinator) {
        coordinator.settingsStore.state.map { coordinator.knownCommands() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.knownCommands() })
    CompositionLocalProvider(
        LocalOpenSheets provides remember { OpenSheets() },
        LocalKnownCommands provides knownCommands,
    ) {
        AntigravityAppShell(
            coordinator = coordinator,
            initialVerifyScene = initialVerifyScene,
            initialShowcaseScene = initialShowcaseScene,
            darkThemeOverride = darkThemeOverride,
            deepLinkCascadeId = deepLinkCascadeId,
            deepLinkNavigationNonce = deepLinkNavigationNonce,
            noticeAutoDismissMs = noticeAutoDismissMs,
            onResolvedDarkThemeChanged = onResolvedDarkThemeChanged,
            onBiometricPrompt = onBiometricPrompt,
            onRequestNotificationPermission = onRequestNotificationPermission,
            onLaunchPageChanged = onLaunchPageChanged,
        )
    }
}

@Composable
private fun AntigravityAppShell(
    coordinator: AntigravityCoreCoordinator,
    initialVerifyScene: EsddVerifySceneCase?,
    initialShowcaseScene: AndroidShowcaseScene?,
    darkThemeOverride: Boolean?,
    deepLinkCascadeId: String?,
    deepLinkNavigationNonce: Int,
    noticeAutoDismissMs: Long,
    onResolvedDarkThemeChanged: (Boolean) -> Unit,
    onBiometricPrompt: (title: String, onSuccess: () -> Unit) -> Unit,
    onRequestNotificationPermission: (forceFromUserToggle: Boolean) -> Unit,
    onLaunchPageChanged: (LaunchPage) -> Unit,
) {
    // Synchronously configure coordinator for deterministic ESDD verification scenes before Frame 0
    remember(coordinator, initialVerifyScene, initialShowcaseScene) {
        if (initialVerifyScene != null) {
            EsddVerificationFixtures.configureCoordinatorForVerifyScene(coordinator, initialVerifyScene)
        } else if (initialShowcaseScene != null) {
            when (initialShowcaseScene) {
                AndroidShowcaseScene.STEPS_RAIL_RUNNING -> EsddVerificationFixtures.configureStepsRailShowcase(coordinator, "running")
                AndroidShowcaseScene.STEPS_RAIL_DONE -> EsddVerificationFixtures.configureStepsRailShowcase(coordinator, "done")
                AndroidShowcaseScene.STEPS_RAIL_OPEN -> EsddVerificationFixtures.configureStepsRailShowcase(coordinator, "open")
                AndroidShowcaseScene.STEPS_RAIL_WAITING -> EsddVerificationFixtures.configureStepsRailShowcase(coordinator, "waiting")
                else -> {
                    val baseScene = when (initialShowcaseScene) {
                        AndroidShowcaseScene.CONVERSATION_OVERVIEW,
                        AndroidShowcaseScene.LIVE_UPDATE_NOTIFICATION -> EsddVerifySceneCase.CHAT_AND_COMPOSER
                        AndroidShowcaseScene.MODEL_USAGE -> EsddVerifySceneCase.MODEL_AND_MODE
                        AndroidShowcaseScene.AUTOMATION_NEW -> EsddVerifySceneCase.AUTOMATIONS
                        else -> EsddVerifySceneCase.AGENTS_HOME
                    }
                    EsddVerificationFixtures.configureCoordinatorForVerifyScene(coordinator, baseScene)
                    if (initialShowcaseScene.isPickSheet) initialShowcaseScene.setUpPickSheet(coordinator)
                }
            }
        }
        initialVerifyScene ?: initialShowcaseScene
    }

    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val activeCascadeId by remember(coordinator) {
        coordinator.chatState.map { it.activeCascadeId }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.chatState.value.activeCascadeId })
    val lastMigratedCascadeIds by remember(coordinator) {
        coordinator.chatState.map { it.lastMigratedCascadeIds }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.chatState.value.lastMigratedCascadeIds })
    val isLoadingSteps by remember(coordinator) {
        coordinator.chatState.map { it.isLoadingSteps }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.chatState.value.isLoadingSteps })
    val hasStepLoadError by remember(coordinator) {
        coordinator.chatState.map { it.stepLoadErrorText != null }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.chatState.value.stepLoadErrorText != null })
    val inFlightForegroundSyncCascadeIds by remember(coordinator) {
        coordinator.chatState.map { it.inFlightForegroundSyncCascadeIds }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.chatState.value.inFlightForegroundSyncCascadeIds })
    val hasAnySummaries by remember(coordinator) {
        coordinator.syncState.map { it.summaries.isNotEmpty() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.syncState.value.summaries.isNotEmpty() })
    val syncProjects by remember(coordinator) {
        coordinator.syncState.map { it.projects }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.syncState.value.projects })
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val capabilityNotice by coordinator.capabilityNotice.collectAsStateWithLifecycle()
    val currentActionFeedback by coordinator.currentActionFeedback.collectAsStateWithLifecycle()
    val actionSnackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val appContext = LocalContext.current
    val interactiveImeScrubber = rememberInteractiveImeScrubber()

    val appearance = settingsState.appearance
    val resolvedDark = darkThemeOverride ?: when (appearance.appearanceMode) {
        AppAppearanceMode.DARK -> true
        AppAppearanceMode.LIGHT -> false
        AppAppearanceMode.SYSTEM -> isSystemInDarkTheme()
    }
    LaunchedEffect(resolvedDark) {
        onResolvedDarkThemeChanged(resolvedDark)
    }
    LaunchedEffect(connectionState.isConnected, connectionState.activeHost?.instanceId) {
        if (!coordinator.isVerificationMode && connectionState.isConnected && connectionState.activeHost?.isOnline == true) {
            coordinator.markLaunchResumeMilestone("onlineVisible", connectionState.activeHost?.instanceId)
        }
    }
    LaunchedEffect(hasAnySummaries, connectionState.knownHosts.isNotEmpty()) {
        if (!coordinator.isVerificationMode && (hasAnySummaries || connectionState.knownHosts.isNotEmpty())) {
            coordinator.markLaunchResumeMilestone("firstContent", connectionState.activeHost?.instanceId)
            coordinator.markLaunchResumeMilestone("interactive", connectionState.activeHost?.instanceId)
        }
    }
    LaunchedEffect(
        coordinator,
        initialVerifyScene,
        initialShowcaseScene,
    ) {
        coordinator.userTaskDispatchEvents.collect {
            val currentAppearance = coordinator.settingsStore.state.value.appearance
            val currentConnection = coordinator.connectionState.value
            if (initialVerifyScene == null &&
                initialShowcaseScene == null &&
                !coordinator.isVerificationMode &&
                (currentConnection.hasPairedBackend || currentConnection.isConnected) &&
                (currentAppearance.notificationsEnabled || currentAppearance.liveUpdatesEnabled)
            ) {
                onRequestNotificationPermission(false)
            }
        }
    }

    val startsWithSidebarOpen = initialVerifyScene == EsddVerifySceneCase.SIDEBAR_DRAWER
    var lastCloudRelayTargetUrl by rememberSaveable { mutableStateOf<String?>(null) }
    val defaultStartRoute = remember(initialVerifyScene, initialShowcaseScene, connectionState.hasPairedBackend, hasAnySummaries) {
        if (initialVerifyScene != null) {
            routeForVerifyScene(initialVerifyScene)
        } else if (initialShowcaseScene != null) {
            routeForShowcaseScene(initialShowcaseScene)
        } else if (!connectionState.hasPairedBackend && !coordinator.isVerificationMode && !hasAnySummaries) {
            AppRoute.Pairing
        } else {
            AppRoute.NewConversationHome
        }
    }

    var currentRoute by remember(initialVerifyScene, initialShowcaseScene) { mutableStateOf(defaultStartRoute) }
    var previousRoute by remember(initialVerifyScene, initialShowcaseScene) { mutableStateOf<AppRoute>(AppRoute.NewConversationHome) }
    var chatOriginRoute by remember(initialVerifyScene, initialShowcaseScene) { mutableStateOf<AppRoute>(AppRoute.NewConversationHome) }
    var settingsOriginRoute by remember(initialVerifyScene, initialShowcaseScene) { mutableStateOf<AppRoute>(AppRoute.NewConversationHome) }
    var rulesAndSkillsOriginRoute by remember(initialVerifyScene, initialShowcaseScene) { mutableStateOf<AppRoute>(AppRoute.NewConversationHome) }
    var activeChatOverlay by remember(initialVerifyScene, initialShowcaseScene) {
        mutableStateOf(
            if (initialShowcaseScene == AndroidShowcaseScene.CONVERSATION_OVERVIEW) {
                ChatOverlaySheet.OVERVIEW
            } else {
                ChatOverlaySheet.NONE
            },
        )
    }
    val launchPage = if (activeChatOverlay == ChatOverlaySheet.NONE) currentRoute.launchPage() else LaunchPage.OTHER
    SideEffect { onLaunchPageChanged(launchPage) }
    val launchMotion = LocalLaunchMotion.current
    var chatMentionTriggerNonce by remember { mutableStateOf(0) }
    var homeSearchOpenTriggerNonce by remember { mutableIntStateOf(0) }
    var predictiveBackProgress by remember { mutableFloatStateOf(0f) }
    var chatSlashTriggerNonce by remember { mutableStateOf(0) }
    var chatForceSlashPopupNonce by remember { mutableStateOf(0) }
    var previewFileDiffTarget by remember(initialVerifyScene, initialShowcaseScene) { mutableStateOf<Pair<String, Int?>?>(null) }
    var previewArtifactSnapshot by remember(initialVerifyScene, initialShowcaseScene) { mutableStateOf<dev.antigravity.shared.model.ArtifactSnapshot?>(null) }
    var isDrawerOpen by remember(initialVerifyScene, initialShowcaseScene) { mutableStateOf(startsWithSidebarOpen) }
    val drawerProgress = remember(initialVerifyScene, initialShowcaseScene) { Animatable(if (startsWithSidebarOpen) 1f else 0f) }
    var isDraggingDrawer by remember(initialVerifyScene, initialShowcaseScene) { mutableStateOf(false) }
    var dragDrawerProgressValue by remember(initialVerifyScene, initialShowcaseScene) { mutableFloatStateOf(if (startsWithSidebarOpen) 1f else 0f) }
    val drawerAnimJobHolder = remember(initialVerifyScene, initialShowcaseScene) {
        DrawerAnimationJobHolder()
    }
    val chatReadingPlaceKeeper = remember(initialVerifyScene, initialShowcaseScene) { ChatReadingPlaceKeeper() }
    val chatPlaceScreen = currentRoute.chatPlaceScreen()
    // The chat that is being covered is still there when this runs, so it can say where the reader is.
    SideEffect { chatReadingPlaceKeeper.onScreen(chatPlaceScreen) }
    var showRemoteLinkDialog by remember { mutableStateOf(false) }
    var userExplicitlyOpenedPairing by remember { mutableStateOf(false) }
    var hasAutoOpenedCloudReauth by remember { mutableStateOf(false) }
    var stepSyncRetryNonce by remember { mutableStateOf(0) }

    // An automation that is being written waits behind the sign-in page, and is forgotten once it is left for anything else.
    var formBehindSignIn by remember { mutableStateOf<AppRoute?>(null) }
    val automationForms = rememberSaveableStateHolder()
    val openAutomationForm = (if (currentRoute is AppRoute.CloudRelaySignIn) formBehindSignIn else currentRoute)
        ?.takeIf { it.isAutomationForm }
    DisposableEffect(openAutomationForm) {
        onDispose { openAutomationForm?.let { automationForms.removeState(it.toString()) } }
    }

    LaunchedEffect(currentRoute) {
        val chatRoute = currentRoute as? AppRoute.CascadeChat
        if (chatRoute != null && chatRoute.cascadeId.isNotBlank()) {
            AndroidNotificationDispatcher.clearAlertNotification(appContext, chatRoute.cascadeId)
        }
    }

    LaunchedEffect(
        initialVerifyScene,
        connectionState.hasPairedBackend,
        connectionState.requiresCloudSignIn,
        connectionState.isConnecting,
        connectionState.lifecyclePhase,
    ) {
        if (!connectionState.requiresCloudSignIn) {
            hasAutoOpenedCloudReauth = false
        } else if (initialVerifyScene == null &&
            !coordinator.isVerificationMode &&
            connectionState.hasPairedBackend &&
            !connectionState.isConnecting &&
            connectionState.lifecyclePhase !is dev.antigravity.shared.protocol.ConnectionLifecyclePhase.Connecting &&
            !hasAutoOpenedCloudReauth &&
            currentRoute !is AppRoute.CloudRelaySignIn
        ) {
            hasAutoOpenedCloudReauth = true
            val relayUrl = connectionState.activeHost?.endpointUrl
                ?.takeIf { it.startsWith("https://") }
                ?: SapisidHashGenerator.DEFAULT_ORIGIN
            previousRoute = currentRoute
            formBehindSignIn = currentRoute.takeIf { it.isAutomationForm }
            currentRoute = AppRoute.CloudRelaySignIn(relayUrl)
        }
    }

    fun dismissKeyboard() {
        keyboardController?.hide()
        focusManager.clearFocus()
    }

    val designProfile = remember { AntigravityDesignProfile.forSdkInt() }

    fun openDrawer(immediate: Boolean = false) {
        dismissKeyboard()
        isDrawerOpen = true
        isDraggingDrawer = false
        drawerAnimJobHolder.job?.cancel()
        drawerAnimJobHolder.job = scope.launch {
            if (immediate) {
                drawerProgress.snapTo(1f)
            } else {
                drawerProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = AntigravityMotion.drawerOpenSpring(designProfile),
                )
            }
        }
    }

    LaunchedEffect(isDrawerOpen) {
        if (isDrawerOpen && !coordinator.isVerificationMode) {
            // Wait until the settle spring finishes so network & preload work never competes
            // with drawer motion frames on finger release.
            snapshotFlow { !isDraggingDrawer && drawerProgress.value >= 0.99f }.first { it }
            coordinator.scheduleConversationPreload()
            try {
                coordinator.refreshAvailableRelayHostsIfStale(
                    minIntervalMs = 5_000L,
                    verifyEndToEnd = false,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort live host status refresh on drawer open.
            }
            try {
                coordinator.refreshConversationsForDrawerIfNeeded(minIntervalMs = 8_000L)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort conversation list refresh on drawer open.
            }
        }
    }

    fun closeDrawer(immediate: Boolean = false) {
        dismissKeyboard()
        isDrawerOpen = false
        isDraggingDrawer = false
        drawerAnimJobHolder.job?.cancel()
        drawerAnimJobHolder.job = scope.launch {
            if (immediate) {
                drawerProgress.snapTo(0f)
            } else {
                drawerProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = AntigravityMotion.drawerCloseSpring(designProfile),
                )
            }
        }
    }

    LaunchedEffect(
        initialVerifyScene,
        initialShowcaseScene,
        connectionState.hasPairedBackend,
        connectionState.isConnected,
        hasAnySummaries,
    ) {
        if (initialVerifyScene == null &&
            initialShowcaseScene == null &&
            !userExplicitlyOpenedPairing &&
            currentRoute == AppRoute.Pairing &&
            (connectionState.isConnected || connectionState.hasPairedBackend || hasAnySummaries)
        ) {
            showRemoteLinkDialog = false
            currentRoute = AppRoute.NewConversationHome
        }
    }

    fun isCloudConversation(cascadeId: String, summary: CascadeSummary?): Boolean =
        coordinator.isSummaryCloudRuntime(cascadeId, summary)

    val chatSyncDeduplicator = remember { AndroidChatSyncDeduplicator() }

    LaunchedEffect(deepLinkCascadeId, deepLinkNavigationNonce) {
        val targetCid = deepLinkCascadeId?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        if (deepLinkNavigationNonce <= 0 || coordinator.isVerificationMode) return@LaunchedEffect
        dismissKeyboard()
        isDrawerOpen = false
        isDraggingDrawer = false
        activeChatOverlay = ChatOverlaySheet.NONE
        previewFileDiffTarget = null
        previewArtifactSnapshot = null
        val summary = coordinator.routingSummary(targetCid)
        val resolvedCid = summary?.cascadeId ?: targetCid
        val targetIsCloud = isCloudConversation(resolvedCid, summary)
        val conn = coordinator.connectionState.value
        val hasReachableRelay = conn.availableRelayInstances.any { it.status.isReachable }
        val canSyncTargetCloud = targetIsCloud &&
            conn.hasPairedBackend &&
            conn.isDeviceNetworkReachable &&
            conn.activeHost?.channel == dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY
        val canRefreshNow = conn.isConnected || hasReachableRelay || canSyncTargetCloud
        val shouldMarkRefreshing = (conn.hasPairedBackend || conn.isConnected) &&
            conn.isDeviceNetworkReachable &&
            (canRefreshNow || conn.isConnecting)
        coordinator.recordChatOpenStage(resolvedCid, "select")
        coordinator.chatStore.setActiveCascade(
            cascadeId = resolvedCid,
            markLoadingIfEmpty = shouldMarkRefreshing,
            markSyncingLatest = shouldMarkRefreshing,
        )
        currentRoute = AppRoute.CascadeChat(resolvedCid)
        if (!coordinator.isUnsentLocalNewConversation(resolvedCid) && canRefreshNow) {
            val syncKey = AndroidChatSyncKey(
                cascadeId = resolvedCid,
                summaryStepCount = summary?.stepCount ?: 0,
                summaryStatus = summary?.status,
                summaryUpdatedAtEpochMs = summary?.updatedAtEpochMs ?: 0L,
            )
            if (chatSyncDeduplicator.shouldIssue(
                    key = syncKey,
                    source = AndroidChatSyncTriggerSource.DEEP_LINK,
                    nowMonotonicMs = SystemClock.elapsedRealtime(),
                )
            ) {
                try {
                    coordinator.refreshLatestSteps(
                        cascadeId = resolvedCid,
                        knownStepCount = summary?.stepCount ?: 0,
                        isCloud = targetIsCloud,
                        instanceUuidOverride = summary?.originInstanceUuid,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Surfaced via chatStore.stepLoadErrorText
                }
            }
        }
    }

    LaunchedEffect(activeCascadeId, lastMigratedCascadeIds, currentRoute) {
        val route = currentRoute
        if (!coordinator.isVerificationMode && route is AppRoute.CascadeChat) {
            val migratedTarget = lastMigratedCascadeIds[route.cascadeId]
            if (!migratedTarget.isNullOrBlank() && migratedTarget != route.cascadeId) {
                currentRoute = AppRoute.CascadeChat(migratedTarget)
                return@LaunchedEffect
            }
            val activeCid = activeCascadeId
            if (activeCid.isNotBlank() &&
                activeCid != route.cascadeId &&
                !coordinator.chatState.value.stepsByCascadeId.containsKey(route.cascadeId)
            ) {
                currentRoute = AppRoute.CascadeChat(activeCid)
            }
        }
    }

    val activeChatRouteId = (currentRoute as? AppRoute.CascadeChat)?.cascadeId
    val activeChatSummary by remember(coordinator, activeChatRouteId) {
        coordinator.syncState
            .map {
                if (activeChatRouteId.isNullOrBlank()) null
                else coordinator.routingSummary(activeChatRouteId)
            }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator, activeChatRouteId) {
            if (activeChatRouteId.isNullOrBlank()) null
            else coordinator.routingSummary(activeChatRouteId)
        },
    )
    val hasAnyReachableRelayHost = remember(connectionState.availableRelayInstances) {
        connectionState.availableRelayInstances.any { it.status.isReachable }
    }
    val isCloudChatActive = remember(activeChatRouteId, activeChatSummary, syncProjects) {
        activeChatRouteId != null && isCloudConversation(activeChatRouteId, activeChatSummary)
    }
    val canSyncCloudDirectly = isCloudChatActive &&
        connectionState.hasPairedBackend &&
        connectionState.isDeviceNetworkReachable &&
        connectionState.activeHost?.channel == dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY
    val isActiveChatHostOnline = remember(activeChatRouteId, activeChatSummary, isCloudChatActive, connectionState) {
        if (activeChatRouteId.isNullOrBlank()) {
            false
        } else if (isCloudChatActive) {
            connectionState.isHostScopeOnline(dev.antigravity.shared.model.AgentsHostFilterScope.AntigravityCloud)
        } else {
            coordinator.isHostOnlineForSummary(activeChatSummary)
        }
    }
    var lastHandledStepRetryNonce by remember { mutableStateOf(0) }
    var lastInitialSyncedRouteId by remember { mutableStateOf<String?>(null) }
    var wasActiveChatHostOnline by remember(activeChatRouteId) { mutableStateOf(isActiveChatHostOnline) }
    LaunchedEffect(
        activeChatRouteId,
        connectionState.isConnected,
        hasAnyReachableRelayHost,
        isActiveChatHostOnline,
        canSyncCloudDirectly,
        stepSyncRetryNonce,
    ) {
        val cid = activeChatRouteId ?: return@LaunchedEffect
        val recoveredHostOnline = !wasActiveChatHostOnline && isActiveChatHostOnline
        wasActiveChatHostOnline = isActiveChatHostOnline
        if (coordinator.isVerificationMode) return@LaunchedEffect
        if (coordinator.isUnsentLocalNewConversation(cid)) {
            coordinator.chatStore.clearLoadingState(cid)
            return@LaunchedEffect
        }
        val isManualRetry = stepSyncRetryNonce != lastHandledStepRetryNonce
        lastHandledStepRetryNonce = stepSyncRetryNonce
        val source = when {
            isManualRetry -> AndroidChatSyncTriggerSource.MANUAL_RETRY
            recoveredHostOnline -> AndroidChatSyncTriggerSource.HOST_RECOVERED
            else -> AndroidChatSyncTriggerSource.OPEN_CHAT
        }
        val chatSnapshot = coordinator.chatState.value
        val summary = coordinator.routingSummary(cid)
        val decision = evaluateAndroidChatSyncTrigger(
            source = source,
            cascadeId = cid,
            isVerificationMode = coordinator.isVerificationMode,
            isUnsentLocalNewConversation = false,
            hasFailedSendForLocalPlaceholder = cid.startsWith("cas-") && chatSnapshot.lastFailedSendByCascadeId.containsKey(cid),
            canReachBackend = connectionState.isConnected || hasAnyReachableRelayHost || canSyncCloudDirectly || isActiveChatHostOnline,
            isForegroundSyncInFlight = cid in chatSnapshot.inFlightForegroundSyncCascadeIds,
            isLoadingSteps = chatSnapshot.isLoadingSteps,
            loadedSteps = chatSnapshot.stepsByCascadeId[cid].orEmpty(),
            summaryStepCount = summary?.stepCount,
            summaryStatus = summary?.status,
        )
        if (!decision.shouldSync) return@LaunchedEffect
        val syncKey = AndroidChatSyncKey(
            cascadeId = cid,
            summaryStepCount = summary?.stepCount ?: 0,
            summaryStatus = summary?.status,
            summaryUpdatedAtEpochMs = summary?.updatedAtEpochMs ?: 0L,
        )
        if (!chatSyncDeduplicator.shouldIssue(
                key = syncKey,
                source = source,
                nowMonotonicMs = SystemClock.elapsedRealtime(),
            )
        ) {
            return@LaunchedEffect
        }
        val resolvedIsCloud = isCloudConversation(cid, summary)
        lastInitialSyncedRouteId = cid
        try {
            if (isManualRetry) {
                if (!resolvedIsCloud &&
                    !isActiveChatHostOnline &&
                    connectionState.hasPairedBackend
                ) {
                    val probed = if (connectionState.activeHost?.channel == dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY &&
                        connectionState.isDeviceNetworkReachable
                    ) {
                        runCatching { coordinator.refreshAvailableRelayHosts(verifyEndToEnd = false) }.getOrNull()
                    } else {
                        null
                    }
                    if (probed == null) {
                        runCatching { coordinator.reconnectNow() }
                    }
                }
                coordinator.refreshLatestSteps(
                    cascadeId = cid,
                    knownStepCount = summary?.stepCount ?: 0,
                    isCloud = resolvedIsCloud,
                    instanceUuidOverride = summary?.originInstanceUuid,
                )
            } else if (recoveredHostOnline) {
                coordinator.chatStore.clearStepLoadError()
                coordinator.refreshLatestSteps(
                    cascadeId = cid,
                    knownStepCount = summary?.stepCount ?: 0,
                    isCloud = resolvedIsCloud,
                    instanceUuidOverride = summary?.originInstanceUuid,
                )
            } else {
                coordinator.syncSteps(
                    cascadeId = cid,
                    knownStepCount = summary?.stepCount ?: 0,
                    isCloud = resolvedIsCloud,
                    instanceUuidOverride = summary?.originInstanceUuid,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Surfaced via chatStore.stepLoadErrorText
        }
    }
    // P0-B: Uncoordinated 10s UI offline polling loop removed; KMP's unified SmartHeartbeat /
    // offline backoff loop is the single owner for host recovery probes.
    LaunchedEffect(
        activeChatRouteId,
        activeChatSummary?.stepCount,
        activeChatSummary?.status,
        activeChatSummary?.updatedAtEpochMs,
        connectionState.isConnected,
        hasAnyReachableRelayHost,
    ) {
        val cid = activeChatRouteId ?: return@LaunchedEffect
        val chatSnapshot = coordinator.chatState.value
        val summary = activeChatSummary
        val loadedSteps = chatSnapshot.stepsByCascadeId[cid].orEmpty()
        // Deduplicate initial route-open sync: the primary LaunchedEffect above owns initial load.
        if (loadedSteps.isEmpty() && lastInitialSyncedRouteId == cid) {
            return@LaunchedEffect
        }
        val decision = evaluateAndroidChatSyncTrigger(
            source = AndroidChatSyncTriggerSource.SUMMARY_ADVANCE,
            cascadeId = cid,
            isVerificationMode = coordinator.isVerificationMode,
            isUnsentLocalNewConversation = cid.startsWith("cascade-new-"),
            hasFailedSendForLocalPlaceholder = cid.startsWith("cas-") && chatSnapshot.lastFailedSendByCascadeId.containsKey(cid),
            canReachBackend = connectionState.isConnected || hasAnyReachableRelayHost || canSyncCloudDirectly,
            isForegroundSyncInFlight = cid in chatSnapshot.inFlightForegroundSyncCascadeIds,
            isLoadingSteps = chatSnapshot.isLoadingSteps,
            loadedSteps = loadedSteps,
            summaryStepCount = summary?.stepCount,
            summaryStatus = summary?.status,
        )
        if (!decision.shouldSync) return@LaunchedEffect
        if (summary?.status == CortexStepStatus.IN_PROGRESS &&
            coordinator.hasFreshRunningTail(cid, summary.originInstanceUuid, summary.stepCount)
        ) return@LaunchedEffect
        val syncKey = AndroidChatSyncKey(
            cascadeId = cid,
            summaryStepCount = summary?.stepCount ?: 0,
            summaryStatus = summary?.status,
            summaryUpdatedAtEpochMs = summary?.updatedAtEpochMs ?: 0L,
        )
        if (!chatSyncDeduplicator.shouldIssue(
                key = syncKey,
                source = AndroidChatSyncTriggerSource.SUMMARY_ADVANCE,
                nowMonotonicMs = SystemClock.elapsedRealtime(),
            )
        ) {
            return@LaunchedEffect
        }
        val resolvedIsCloud = isCloudConversation(cid, summary)
        try {
            coordinator.syncSteps(
                cascadeId = cid,
                knownStepCount = summary?.stepCount ?: 0,
                isCloud = resolvedIsCloud,
                instanceUuidOverride = summary?.originInstanceUuid,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Surfaced via chatStore.stepLoadErrorText
        }
    }

    val hasLoadedStepsForActiveChat by remember(coordinator, activeChatRouteId) {
        coordinator.chatState
            .map { activeChatRouteId != null && !it.stepsByCascadeId[activeChatRouteId].isNullOrEmpty() }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator, activeChatRouteId) {
            activeChatRouteId != null && !coordinator.chatState.value.stepsByCascadeId[activeChatRouteId].isNullOrEmpty()
        },
    )
    val isForegroundSyncInFlight = activeChatRouteId != null &&
        activeChatRouteId in inFlightForegroundSyncCascadeIds
    val isActiveOrRunningChat = activeChatSummary?.status in setOf(
        dev.antigravity.shared.model.CortexStepStatus.IN_PROGRESS,
        dev.antigravity.shared.model.CortexStepStatus.PENDING,
        dev.antigravity.shared.model.CortexStepStatus.WAITING,
        dev.antigravity.shared.model.CortexStepStatus.BLOCKED,
    )
    // P0-3: Decouple Running live-stream subscription from waiting for non-critical repair / full
    // foreground sync return once initial steps (cached or decode-first partial) are available.
    val isInitialUncachedChatLoad = activeChatRouteId != null &&
        ((isForegroundSyncInFlight && !(isActiveOrRunningChat && hasLoadedStepsForActiveChat)) ||
            (!hasLoadedStepsForActiveChat &&
                (isLoadingSteps ||
                    activeCascadeId != activeChatRouteId ||
                    hasStepLoadError)))
    val shouldRunLiveChatStream = !coordinator.isVerificationMode &&
        !activeChatRouteId.isNullOrBlank() &&
        !activeChatRouteId.startsWith("cascade-new-") &&
        (isActiveChatHostOnline || connectionState.isConnected || canSyncCloudDirectly) &&
        !isInitialUncachedChatLoad

    DisposableEffect(activeChatRouteId, shouldRunLiveChatStream, isActiveChatHostOnline) {
        val cid = activeChatRouteId
        if (shouldRunLiveChatStream && !cid.isNullOrBlank()) {
            val summary = activeChatSummary
            coordinator.startLiveChatStream(
                cascadeId = cid,
                isCloud = isCloudConversation(cid, summary),
                instanceUuidOverride = summary?.originInstanceUuid,
            )
        } else {
            coordinator.stopLiveChatStream()
        }
        onDispose {
            coordinator.stopLiveChatStream()
        }
    }

    fun navigateTo(destination: AppRoute, keepDrawerOpen: Boolean = false) {
        dismissKeyboard()
        val preservesChatDraft = destination is AppRoute.CascadeChat ||
            destination == AppRoute.StructuredQuestion ||
            destination == AppRoute.PlanReview ||
            destination == AppRoute.TurnDiffReview ||
            destination == AppRoute.AddContext ||
            destination is AppRoute.SlashMenu ||
            destination == AppRoute.ModelAndMode ||
            destination is AppRoute.PermissionsPreset ||
            destination is AppRoute.RulesAndSkills
        if (!preservesChatDraft) {
            coordinator.discardPendingDraftConversation()
            coordinator.discardUnsentEmptyLocalDrafts()
        }
        if (destination is AppRoute.CascadeChat || destination == AppRoute.StructuredQuestion) {
            when (currentRoute) {
                AppRoute.NewConversationHome,
                is AppRoute.Automations,
                is AppRoute.AutomationDetail,
                -> chatOriginRoute = currentRoute

                else -> Unit
            }
        }
        if (destination == AppRoute.Settings) {
            settingsOriginRoute = when (currentRoute) {
                AppRoute.NewConversationHome,
                is AppRoute.Automations,
                is AppRoute.AutomationDetail,
                is AppRoute.CascadeChat,
                AppRoute.StructuredQuestion,
                -> currentRoute

                else -> AppRoute.NewConversationHome
            }
        }
        if (destination is AppRoute.RulesAndSkills) {
            rulesAndSkillsOriginRoute = when (currentRoute) {
                AppRoute.NewConversationHome,
                is AppRoute.Automations,
                is AppRoute.AutomationDetail,
                is AppRoute.CascadeChat,
                AppRoute.StructuredQuestion,
                AppRoute.Settings,
                -> currentRoute

                else -> AppRoute.NewConversationHome
            }
        }
        previousRoute = currentRoute
        activeChatOverlay = ChatOverlaySheet.NONE
        previewFileDiffTarget = null
        previewArtifactSnapshot = null
        showRemoteLinkDialog = false
        if (!keepDrawerOpen && (isDrawerOpen || drawerProgress.value > 0.001f)) {
            closeDrawer(immediate = true)
        }
        if (destination == AppRoute.Pairing) {
            userExplicitlyOpenedPairing = connectionState.hasPairedBackend || coordinator.isVerificationMode
        } else if (destination == AppRoute.NewConversationHome) {
            userExplicitlyOpenedPairing = false
        }
        if (destination is AppRoute.CloudRelaySignIn && currentRoute !is AppRoute.CloudRelaySignIn) {
            formBehindSignIn = currentRoute.takeIf { it.isAutomationForm }
        }
        currentRoute = destination
    }

    fun returnToSidebarDrawer() {
        navigateTo(AppRoute.NewConversationHome, keepDrawerOpen = true)
        openDrawer(immediate = true)
    }

    fun openNewConversation(projectId: String = "") {
        coordinator.discardPendingDraftConversation()
        coordinator.discardUnsentEmptyLocalDrafts()
        if (projectId.isBlank() || coordinator.isVerificationMode) {
            if (projectId.isNotBlank()) {
                coordinator.selectProjectForCurrentScope(projectId)
            }
            navigateTo(AppRoute.NewConversationHome)
            return
        }
        coordinator.selectProjectForCurrentScope(projectId)
        val matchedProject = coordinator.resolveTargetProjectForDraft(projectSlug = projectId)
        val matchedIsCloud = matchedProject?.runtime == ProjectRuntimeTarget.CLOUD
        val resolvedDraftBranch = matchedProject?.let { proj ->
            val explicit = workspaceState.homeBranchSelectionByProjectId[proj.id]
                ?.branchName
                ?.trim()
                ?.takeIf { it.isNotEmpty() && it != ProjectWorkspace.NEW_WORKTREE_OPTION }
            explicit ?: if (!matchedIsCloud) {
                workspaceState.repoBranchesByKey[
                    RepoBranchesSnapshot.cacheKey(proj.workspaceUri, proj.originInstanceUuid),
                ]?.currentBranchName?.trim()?.takeIf { it.isNotEmpty() }
                    ?: workspaceState.repoBranchesByKey[
                        RepoBranchesSnapshot.cacheKey(proj.workspaceUri, null),
                    ]?.currentBranchName?.trim()?.takeIf { it.isNotEmpty() }
                    ?: proj.activeBranch.trim().takeIf { it.isNotEmpty() }
            } else {
                proj.activeBranch.trim().takeIf { it.isNotEmpty() }
            }
        }
        val draftId = coordinator.createLocalDraftConversation(
            workspaceUri = matchedProject?.workspaceUri.orEmpty(),
            projectSlug = matchedProject?.id ?: projectId,
            isCloud = if (matchedProject != null) matchedIsCloud else null,
            cloudProjectId = matchedProject?.cloudProjectId,
            originInstanceUuid = matchedProject?.originInstanceUuid,
            originHostName = if (matchedIsCloud) "Antigravity" else matchedProject?.hostName,
            branchName = resolvedDraftBranch,
            localProjectId = if (matchedIsCloud) null else matchedProject?.localProjectId,
        )
        navigateTo(AppRoute.CascadeChat(draftId))
    }

    fun openConversation(cascadeId: String) {
        coordinator.recordChatOpenStage(cascadeId, "select")
        chatSyncDeduplicator.reset()
        if (isDrawerOpen) {
            closeDrawer()
        }
        coordinator.discardPendingDraftConversation()
        coordinator.discardUnsentEmptyLocalDrafts(excludingCascadeId = cascadeId)
        val targetSummary = coordinator.routingSummary(cascadeId)
        val canLoadOverNetwork = connectionState.isConnected || (
            connectionState.hasPairedBackend &&
                connectionState.activeHost?.channel == dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY &&
                coordinator.isSummaryCloudRuntime(cascadeId, targetSummary)
            )
        val shouldPreMarkLoading = !coordinator.isVerificationMode &&
            canLoadOverNetwork &&
            connectionState.isDeviceNetworkReachable
        val didChangeCascade = cascadeId != coordinator.chatState.value.activeCascadeId
        if (didChangeCascade && !coordinator.isVerificationMode) {
            coordinator.reviewStore.resetForConversation()
            coordinator.orchestrationStore.resetForConversation()
            if (!cascadeId.startsWith("cascade-new-")) {
                // Do NOT call `setDraftInputText("")` before `setActiveCascade`: doing so erases
                // the outgoing conversation's saved draft. `setActiveCascade` restores each chat's own draft.
                coordinator.workspaceStore.clearComposerChips()
            }
        }
        previewFileDiffTarget = null
        previewArtifactSnapshot = null
        coordinator.chatStore.setActiveCascade(cascadeId, markLoadingIfEmpty = shouldPreMarkLoading)
        if (coordinator.isVerificationMode && cascadeId == "cas-audit-log-admin") {
            navigateTo(AppRoute.StructuredQuestion)
        } else {
            navigateTo(AppRoute.CascadeChat(cascadeId))
        }
    }

    val isPairedOrVerifyMode = connectionState.hasPairedBackend || coordinator.isVerificationMode

    fun navigateBack() {
        dismissKeyboard()
        if (isDrawerOpen) {
            closeDrawer()
            return
        }
        if (previewArtifactSnapshot != null) {
            previewArtifactSnapshot = null
            return
        }
        if (previewFileDiffTarget != null) {
            previewFileDiffTarget = null
            return
        }
        if (activeChatOverlay != ChatOverlaySheet.NONE) {
            activeChatOverlay = ChatOverlaySheet.NONE
            return
        }
        currentRoute = when (val route = currentRoute) {
            AppRoute.NewConversationHome -> AppRoute.NewConversationHome
            is AppRoute.DisplayOptions,
            is AppRoute.ContextMenu,
            AppRoute.CreateProject,
            is AppRoute.Automations,
            is AppRoute.PermissionsPreset,
            AppRoute.AddContext,
            is AppRoute.SlashMenu,
            AppRoute.ModelAndMode,
            AppRoute.LiveUpdatesSpec,
            -> AppRoute.NewConversationHome

            AppRoute.Pairing,
            -> if (isPairedOrVerifyMode) AppRoute.NewConversationHome else AppRoute.Pairing

            AppRoute.Settings -> if (isPairedOrVerifyMode) settingsOriginRoute else AppRoute.Pairing

            AppRoute.AutomationNew,
            is AppRoute.AutomationDetail,
            -> AppRoute.Automations()

            is AppRoute.AutomationEdit -> AppRoute.AutomationDetail(route.automationId)

            is AppRoute.RulesAndSkills -> rulesAndSkillsOriginRoute

            is AppRoute.CloudRelaySignIn -> formBehindSignIn ?: AppRoute.Pairing

            is AppRoute.CascadeChat,
            AppRoute.StructuredQuestion,
            -> {
                if (coordinator.chatState.value.pendingDraftConversation != null &&
                    coordinator.chatState.value.activeCascadeId.isBlank()
                ) {
                    coordinator.discardPendingDraftConversation()
                }
                coordinator.discardUnsentEmptyLocalDrafts()
                chatOriginRoute
            }

            AppRoute.PlanReview,
            AppRoute.TurnDiffReview,
            -> AppRoute.CascadeChat(coordinator.chatState.value.activeCascadeId.ifBlank { "cas-rate-limiter" })
        }
    }

    PredictiveBackHandler(
        enabled = isDrawerOpen ||
            (currentRoute != AppRoute.NewConversationHome && !(currentRoute == AppRoute.Pairing && !isPairedOrVerifyMode)) ||
            activeChatOverlay != ChatOverlaySheet.NONE ||
            previewFileDiffTarget != null ||
            previewArtifactSnapshot != null,
    ) { backEvents ->
        var startedImeScrub = false
        val scrubbingDrawer = isDrawerOpen
        try {
            backEvents.collect { backEvent ->
                val progress = backEvent.progress.coerceIn(0f, 1f)
                if (!startedImeScrub && progress > 0f) {
                    startedImeScrub = interactiveImeScrubber.beginInteractiveDismissIfVisible()
                }
                if (startedImeScrub) {
                    interactiveImeScrubber.updateDismissProgress(progress)
                }
                if (scrubbingDrawer) {
                    isDraggingDrawer = true
                    dragDrawerProgressValue = (1f - progress).coerceIn(0f, 1f)
                } else {
                    predictiveBackProgress = progress
                }
            }
            if (startedImeScrub) {
                interactiveImeScrubber.finishInteractiveDismiss(dismiss = true)
            }
            if (scrubbingDrawer) {
                isDraggingDrawer = false
            }
            predictiveBackProgress = 0f
            navigateBack()
        } catch (e: CancellationException) {
            if (startedImeScrub) {
                interactiveImeScrubber.finishInteractiveDismiss(dismiss = false)
            }
            if (scrubbingDrawer) {
                isDraggingDrawer = false
            }
            predictiveBackProgress = 0f
            throw e
        }
    }

    val openReSignIn: () -> Unit = {
        val relayUrl = connectionState.activeHost?.endpointUrl
            ?.takeIf { it.startsWith("https://") }
            ?: SapisidHashGenerator.DEFAULT_ORIGIN
        navigateTo(AppRoute.CloudRelaySignIn(relayUrl))
    }

    val canSwipeOpenDrawer = !isDrawerOpen && isPairedOrVerifyMode && when (currentRoute) {
        AppRoute.NewConversationHome,
        is AppRoute.Automations,
        -> true

        else -> false
    }
    val latestIsDrawerOpen by rememberUpdatedState(isDrawerOpen)
    val latestCanSwipeOpen by rememberUpdatedState(canSwipeOpenDrawer)

    AntigravityThemeAndClock(
        isVerificationMode = coordinator.isVerificationMode,
        darkTheme = resolvedDark,
        useDynamicColor = appearance.useDynamicColor,
        language = appearance.language,
    ) {
        val style = LocalPocketIonStyle.current
        val colors = LocalAntigravityColors.current
        val density = LocalDensity.current
        val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.canvasObsidian),
        ) {
            val drawerWidth = sidebarDrawerWidth(maxWidth)
            val drawerWidthPx = remember(drawerWidth, density) {
                with(density) { drawerWidth.toPx().coerceAtLeast(1f) }
            }
            val leadingEdgeBandPx = remember(density) {
                with(density) { 40.dp.toPx() }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(isRtl, drawerWidthPx, leadingEdgeBandPx) {
                        val touchSlop = viewConfiguration.touchSlop
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val drawerOpenAtDown = latestIsDrawerOpen
                            val canOpenAtDown = latestCanSwipeOpen
                            if (!drawerOpenAtDown && !canOpenAtDown) {
                                return@awaitEachGesture
                            }

                            val leadingStartX = if (isRtl) (size.width - down.position.x) else down.position.x
                            val isLeadingEdgeStart = !drawerOpenAtDown && leadingStartX <= leadingEdgeBandPx
                            val detectPass = if (isLeadingEdgeStart) PointerEventPass.Initial else PointerEventPass.Main

                            var locked = false
                            var startDragX = down.position.x
                            var activePointerId = down.id

                            while (true) {
                                val event = awaitPointerEvent(detectPass)
                                val change = event.changes.firstOrNull { it.id == activePointerId } ?: break
                                if (!change.pressed) {
                                    break
                                }
                                if (!isLeadingEdgeStart && change.isConsumed) {
                                    break
                                }
                                val totalDx = change.position.x - down.position.x
                                val totalDy = change.position.y - down.position.y
                                val signedDx = if (isRtl) -totalDx else totalDx

                                if (abs(totalDy) > touchSlop && abs(totalDy) >= abs(totalDx)) {
                                    // Yield immediately to vertical scrolling.
                                    break
                                }
                                if (abs(totalDx) > touchSlop && abs(totalDx) > abs(totalDy) * 1.15f) {
                                    val matchesDirection = if (drawerOpenAtDown) signedDx < 0f else signedDx > 0f
                                    if (!matchesDirection) {
                                        break
                                    }
                                    locked = true
                                    drawerAnimJobHolder.job?.cancel()
                                    drawerAnimJobHolder.job = null
                                    // Anchor at lock position so crossing touchSlop never jumps the drawer.
                                    startDragX = change.position.x
                                    dismissKeyboard()
                                    val baseline = (if (isDraggingDrawer) dragDrawerProgressValue else drawerProgress.value).coerceIn(0f, 1f)
                                    dragDrawerProgressValue = baseline
                                    isDraggingDrawer = true
                                    change.consume()

                                    val velocityTracker = VelocityTracker()
                                    velocityTracker.addPointerInputChange(down)
                                    velocityTracker.addPointerInputChange(change)
                                    var lastPositionX = change.position.x

                                    while (true) {
                                        // Once horizontal swipe is locked, intercept in Initial pass so nested
                                        // LazyColumn scroll or row long-press handlers never compete mid-swipe.
                                        val dragEvent = awaitPointerEvent(PointerEventPass.Initial)
                                        val dragChange = dragEvent.changes.firstOrNull { it.id == activePointerId } ?: break
                                        velocityTracker.addPointerInputChange(dragChange)
                                        lastPositionX = dragChange.position.x
                                        if (!dragChange.pressed) {
                                            dragChange.consume()
                                            break
                                        }
                                        val dragDelta = dragChange.position.x - startDragX
                                        val signedDragDelta = if (isRtl) -dragDelta else dragDelta
                                        val updatedProgress = (baseline + signedDragDelta / drawerWidthPx).coerceIn(0f, 1f)
                                        dragDrawerProgressValue = updatedProgress
                                        dragChange.consume()
                                    }

                                    val rawVx = velocityTracker.calculateVelocity().x
                                    val signedVx = if (isRtl) -rawVx else rawVx
                                    val finalProgress = (if (isDraggingDrawer) dragDrawerProgressValue else drawerProgress.value).coerceIn(0f, 1f)
                                    val totalDragDx = lastPositionX - down.position.x
                                    val signedTotalDx = if (isRtl) -totalDragDx else totalDragDx
                                    val shouldOpen = if (baseline < 0.5f) {
                                        finalProgress >= 0.28f ||
                                            (signedVx >= 600f && (finalProgress > 0.04f || signedTotalDx >= touchSlop * 1.5f))
                                    } else {
                                        !(finalProgress <= 0.72f ||
                                            (signedVx <= -600f && (finalProgress < 0.96f || signedTotalDx <= -touchSlop * 1.5f)))
                                    }
                                    isDrawerOpen = shouldOpen
                                    val normalizedVelocity = (signedVx / drawerWidthPx).coerceIn(-12f, 12f)
                                    drawerAnimJobHolder.job?.cancel()
                                    drawerAnimJobHolder.job = scope.launch {
                                        drawerProgress.snapTo(finalProgress)
                                        isDraggingDrawer = false
                                        drawerProgress.animateTo(
                                            targetValue = if (shouldOpen) 1f else 0f,
                                            initialVelocity = normalizedVelocity,
                                            animationSpec = AntigravityMotion.drawerSettleSpring(
                                                profile = designProfile,
                                                isClosing = !shouldOpen,
                                            ),
                                        )
                                    }
                                    break
                                }
                            }
                            if (!locked) {
                                // Tap or vertical scroll: leave gesture unconsumed.
                            }
                        }
                    },
            ) {
                AnimatedContent(
                    targetState = currentRoute,
                    transitionSpec = {
                        // Under the launch picture Home takes Welcome's place at once, or both would be there when it opens.
                        if (Snapshot.withoutReadObservation { launchMotion?.isCovering == true }) {
                            ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
                        } else {
                            AntigravityMotion.routeTransition(designProfile, style.reducedMotion)
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val p = if (style.reducedMotion) 0f else predictiveBackProgress.coerceIn(0f, 1f)
                            if (p > 0.001f) {
                                val minScale = AntigravityMotion.Navigation.PREDICTIVE_BACK_MIN_SCALE
                                val s = 1f - (1f - minScale) * p
                                scaleX = s
                                scaleY = s
                                shape = RoundedCornerShape(AntigravityMotion.Navigation.PredictiveBackCornerRadius * p)
                                clip = true
                            }
                        },
                    label = "antigravityRouteTransition",
                ) { route ->
                    when (route) {
                    AppRoute.NewConversationHome -> {
                        AgentsHomeScreen(
                            coordinator = coordinator,
                            onOpenSidebar = { openDrawer() },
                            onOpenConversation = { cascadeId -> openConversation(cascadeId) },
                            onOpenAddContext = { navigateTo(AppRoute.AddContext) },
                            onOpenModelPicker = { navigateTo(AppRoute.ModelAndMode) },
                            onOpenPermissionsPreset = { isRemote ->
                                navigateTo(AppRoute.PermissionsPreset(isRemote = isRemote))
                            },
                            onOpenSlashMenu = { navigateTo(AppRoute.SlashMenu(includeSideQuestionPreview = false)) },
                            onOpenCustomizations = {
                                navigateTo(
                                    AppRoute.RulesAndSkills(
                                        projectName = "",
                                        isGlobalCustomizations = true,
                                    ),
                                )
                            },
                            onOpenReSignIn = openReSignIn,
                            onExitDemoMode = {
                                scope.launch {
                                    runCatching { coordinator.exitInteractiveDemoMode() }
                                    navigateTo(AppRoute.Pairing)
                                    userExplicitlyOpenedPairing = true
                                }
                            },
                            showNeedsApprovalBanner = !startsWithSidebarOpen,
                            initialSearchOpen = initialShowcaseScene == AndroidShowcaseScene.GLOBAL_SEARCH,
                            searchOpenTriggerNonce = homeSearchOpenTriggerNonce,
                            sendScope = scope,
                        )
                        if (initialShowcaseScene?.isPickSheet == true) PickSheetShowcase(initialShowcaseScene, coordinator)
                    }

                    is AppRoute.DisplayOptions -> {
                        DisplayOptionsOverlayScreen(
                            coordinator = coordinator,
                            onDismiss = { returnToSidebarDrawer() },
                            initialSortMenuExpanded = route.expandSortMenu,
                        )
                    }

                    is AppRoute.ContextMenu -> {
                        ConversationContextSheetScreen(
                            coordinator = coordinator,
                            targetCascadeId = route.cascadeId,
                            onDismiss = { returnToSidebarDrawer() },
                        )
                    }

                    AppRoute.CreateProject -> {
                        CreateProjectScreen(
                            coordinator = coordinator,
                            onDismiss = { returnToSidebarDrawer() },
                            onCreated = { returnToSidebarDrawer() },
                            createScope = scope,
                        )
                    }

                    is AppRoute.Automations -> {
                        AutomationsScreen(
                            coordinator = coordinator,
                            onOpenSidebar = { openDrawer() },
                            onOpenAutomationDetail = { automationId ->
                                coordinator.workspaceStore.selectAutomation(automationId)
                                navigateTo(AppRoute.AutomationDetail(automationId))
                            },
                            onNewAutomation = { navigateTo(AppRoute.AutomationNew) },
                            onCreateWithPrompt = { seed ->
                                coordinator.openAutomationPromptDraft(prompt = seed)
                                navigateTo(AppRoute.CascadeChat(""))
                            },
                            initialExpandedMenuAutomationId = route.expandedMenuId,
                        )
                    }

                    is AppRoute.AutomationDetail -> {
                        AutomationDetailScreen(
                            coordinator = coordinator,
                            automationId = route.automationId,
                            onBack = { navigateBack() },
                            onEdit = { aid -> navigateTo(AppRoute.AutomationEdit(aid)) },
                            onOpenConversation = { cascadeId -> openConversation(cascadeId) },
                            deleteScope = scope,
                        )
                    }

                    is AppRoute.AutomationEdit -> automationForms.SaveableStateProvider(route.toString()) {
                        AutomationEditScreen(
                            coordinator = coordinator,
                            automationId = route.automationId,
                            onDismiss = { navigateTo(AppRoute.AutomationDetail(route.automationId)) },
                            onDeleted = { navigateTo(AppRoute.Automations()) },
                            onRequestSignIn = openReSignIn,
                            saveScope = scope,
                        )
                    }

                    AppRoute.AutomationNew -> automationForms.SaveableStateProvider(route.toString()) {
                        AutomationNewScreen(
                            coordinator = coordinator,
                            onDismiss = { navigateTo(AppRoute.Automations()) },
                            onCreated = { navigateTo(AppRoute.Automations()) },
                            onRequestSignIn = openReSignIn,
                            saveScope = scope,
                        )
                    }

                    is AppRoute.CascadeChat -> {
                        Box(modifier = Modifier.fillMaxSize()) {
                            CascadeChatScreen(
                                coordinator = coordinator,
                                readingPlaceKeeper = chatReadingPlaceKeeper,
                                onBack = { navigateBack() },
                                onOpenDiffReview = { navigateTo(AppRoute.TurnDiffReview) },
                                onOpenPlanReview = { navigateTo(AppRoute.PlanReview) },
                                onOpenFileDiff = { path, stepIndex ->
                                    dismissKeyboard()
                                    previewFileDiffTarget = path to stepIndex
                                },
                                onOpenAddContext = {
                                    dismissKeyboard()
                                    activeChatOverlay = ChatOverlaySheet.ADD_CONTEXT
                                },
                                onOpenModelAndMode = {
                                    dismissKeyboard()
                                    activeChatOverlay = ChatOverlaySheet.MODEL_AND_MODE
                                },
                                onOpenPermissionsPreset = {
                                    dismissKeyboard()
                                    activeChatOverlay = ChatOverlaySheet.PERMISSIONS_PRESET
                                },
                                onOpenOverview = {
                                    dismissKeyboard()
                                    activeChatOverlay = ChatOverlaySheet.OVERVIEW
                                },
                                onOpenSideQuestion = {
                                    dismissKeyboard()
                                    activeChatOverlay = ChatOverlaySheet.SIDE_QUESTION
                                },
                                onOpenSwarmBoard = {
                                    dismissKeyboard()
                                    activeChatOverlay = ChatOverlaySheet.SWARM_BOARD
                                },
                                onOpenActivityCenter = {
                                    dismissKeyboard()
                                    activeChatOverlay = ChatOverlaySheet.ACTIVITY_CENTER
                                },
                                onOpenCustomizations = {
                                    dismissKeyboard()
                                    activeChatOverlay = ChatOverlaySheet.NONE
                                    navigateTo(
                                        AppRoute.RulesAndSkills(
                                            projectName = "",
                                            isGlobalCustomizations = true,
                                        ),
                                    )
                                },
                                onOpenConversation = { cascadeId -> openConversation(cascadeId) },
                                mentionTriggerNonce = chatMentionTriggerNonce,
                                slashTriggerNonce = chatSlashTriggerNonce,
                                forceSlashPopupNonce = chatForceSlashPopupNonce,
                                onBiometricPrompt = onBiometricPrompt,
                                onRetryLoadSteps = { stepSyncRetryNonce += 1 },
                                sendScope = scope,
                            )

                            when (activeChatOverlay) {
                                ChatOverlaySheet.NONE -> Unit
                                ChatOverlaySheet.ADD_CONTEXT -> {
                                    val chatIsCloud = isCloudConversation(route.cascadeId, activeChatSummary)
                                    AddContextSheetScreen(
                                        coordinator = coordinator,
                                        onDismiss = { activeChatOverlay = ChatOverlaySheet.NONE },
                                        showHomeBackdrop = false,
                                        isCloudSessionOverride = chatIsCloud,
                                        isNewConversationContext = false,
                                        workspaceUriOverride = activeChatSummary?.workspaceUri,
                                        instanceUuidOverride = activeChatSummary?.originInstanceUuid,
                                        onTriggerMentions = { token ->
                                            val updated = dev.antigravity.shared.model.MentionContextEngine.appendMentionTrigger(
                                                coordinator.chatState.value.draftInputText,
                                                token = token,
                                            )
                                            coordinator.chatStore.setDraftInputText(updated)
                                            chatMentionTriggerNonce += 1
                                        },
                                        onTriggerActions = {
                                            val prepared = dev.antigravity.shared.model.MentionContextEngine.prepareSlashTriggerDraft(
                                                coordinator.chatState.value.draftInputText,
                                            )
                                            if (prepared != null) {
                                                coordinator.chatStore.setDraftInputText(prepared)
                                                chatSlashTriggerNonce += 1
                                            } else {
                                                chatForceSlashPopupNonce += 1
                                            }
                                        },
                                        onActivateBrowserWorkflow = {
                                            coordinator.chatStore.setComposerWorkflowCommand("/browser")
                                        },
                                        onOpenDriveSetup = {
                                            dismissKeyboard()
                                            navigateTo(
                                                AppRoute.RulesAndSkills(
                                                    projectName = "",
                                                    isGlobalCustomizations = true,
                                                ),
                                            )
                                        },
                                        onOpenModelSheet = {
                                            activeChatOverlay = ChatOverlaySheet.MODEL_AND_MODE
                                        },
                                        onOpenPermissionsSheet = {
                                            activeChatOverlay = ChatOverlaySheet.PERMISSIONS_PRESET
                                        },
                                    )
                                }

                                ChatOverlaySheet.MODEL_AND_MODE -> {
                                    ModelAndModeSheetScreen(
                                        coordinator = coordinator,
                                        onDismiss = { activeChatOverlay = ChatOverlaySheet.NONE },
                                        conversationCascadeId = route.cascadeId,
                                    )
                                }

                                ChatOverlaySheet.PERMISSIONS_PRESET -> {
                                    PermissionsPresetOverlayScreen(
                                        coordinator = coordinator,
                                        onDismiss = { activeChatOverlay = ChatOverlaySheet.NONE },
                                        onOpenSettings = { navigateTo(AppRoute.Settings) },
                                        isRemote = isCloudConversation(route.cascadeId, activeChatSummary),
                                        isGlobalSettings = false,
                                        cascadeId = route.cascadeId,
                                        showHomeBackdrop = false,
                                        actionScope = scope,
                                    )
                                }

                                ChatOverlaySheet.SLASH_MENU -> {
                                    SlashMenuOverlayScreen(
                                        coordinator = coordinator,
                                        onSelectCommand = { cmd ->
                                            coordinator.chatStore.setDraftInputText("$cmd ")
                                            activeChatOverlay = ChatOverlaySheet.NONE
                                        },
                                        onDismiss = { activeChatOverlay = ChatOverlaySheet.NONE },
                                        showHomeBackdrop = false,
                                    )
                                }

                                ChatOverlaySheet.OVERVIEW -> {
                                    ConversationOverviewSheet(
                                        coordinator = coordinator,
                                        onDismiss = { activeChatOverlay = ChatOverlaySheet.NONE },
                                        onOpenDiffReview = { navigateTo(AppRoute.TurnDiffReview) },
                                        onOpenFileDiff = { path ->
                                            previewFileDiffTarget = path to null
                                        },
                                        onOpenArtifact = { artifact ->
                                            previewArtifactSnapshot = artifact
                                        },
                                    )
                                }

                                ChatOverlaySheet.SIDE_QUESTION -> {
                                    SideQuestionSheet(
                                        coordinator = coordinator,
                                        onDismiss = { activeChatOverlay = ChatOverlaySheet.NONE },
                                    )
                                }

                                ChatOverlaySheet.SWARM_BOARD -> {
                                    SwarmBoardSheet(
                                        coordinator = coordinator,
                                        onDismiss = { activeChatOverlay = ChatOverlaySheet.NONE },
                                        onOpenConversation = { targetCid ->
                                            activeChatOverlay = ChatOverlaySheet.NONE
                                            openConversation(targetCid)
                                        },
                                    )
                                }

                                ChatOverlaySheet.ACTIVITY_CENTER -> {
                                    ConversationActivitySheet(
                                        coordinator = coordinator,
                                        onDismiss = { activeChatOverlay = ChatOverlaySheet.NONE },
                                        onOpenConversation = { targetCid ->
                                            activeChatOverlay = ChatOverlaySheet.NONE
                                            openConversation(targetCid)
                                        },
                                    )
                                }

                            }

                            previewFileDiffTarget?.let { (targetPath, targetStepIndex) ->
                                SingleFileDiffSheet(
                                    coordinator = coordinator,
                                    filePath = targetPath,
                                    stepIndex = targetStepIndex,
                                    onDismiss = { previewFileDiffTarget = null },
                                    onOpenFullReview = {
                                        previewFileDiffTarget = null
                                        navigateTo(AppRoute.TurnDiffReview)
                                    },
                                )
                            }

                            previewArtifactSnapshot?.let { artifact ->
                                dev.antigravity.android.ui.review.RichArtifactViewerSheet(
                                    artifact = artifact,
                                    onDismiss = { previewArtifactSnapshot = null },
                                )
                            }
                        }
                    }

                    is AppRoute.PermissionsPreset -> {
                        PermissionsPresetOverlayScreen(
                            coordinator = coordinator,
                            onDismiss = { navigateTo(AppRoute.NewConversationHome) },
                            onOpenSettings = { navigateTo(AppRoute.Settings) },
                            isRemote = route.isRemote,
                            isGlobalSettings = true,
                            showHomeBackdrop = true,
                            actionScope = scope,
                        )
                    }

                    AppRoute.AddContext -> {
                        val wsState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
                        val selectedHomeProject = wsState.projects.firstOrNull { it.id == wsState.selectedProjectId }
                        val isSelectedHomeProjectCloud =
                            selectedHomeProject?.runtime == dev.antigravity.shared.model.ProjectRuntimeTarget.CLOUD
                        AddContextSheetScreen(
                            coordinator = coordinator,
                            onDismiss = { navigateTo(AppRoute.NewConversationHome) },
                            showHomeBackdrop = true,
                            isCloudSessionOverride = isSelectedHomeProjectCloud,
                            isNewConversationContext = true,
                            onOpenDriveSetup = {
                                navigateTo(
                                    AppRoute.RulesAndSkills(
                                        projectName = "",
                                        isGlobalCustomizations = true,
                                    ),
                                )
                            },
                            onOpenModelSheet = { navigateTo(AppRoute.ModelAndMode) },
                            onOpenPermissionsSheet = {
                                navigateTo(AppRoute.PermissionsPreset(isRemote = isSelectedHomeProjectCloud))
                            },
                        )
                    }

                    is AppRoute.SlashMenu -> {
                        SlashMenuOverlayScreen(
                            coordinator = coordinator,
                            onSelectCommand = { cmd ->
                                coordinator.chatStore.setDraftInputText("$cmd ")
                                coordinator.chatStore.setHomeDraftInputText("$cmd ")
                                navigateTo(AppRoute.NewConversationHome)
                            },
                            onDismiss = { navigateTo(AppRoute.NewConversationHome) },
                            includeSideQuestionPreview = route.includeSideQuestionPreview,
                            showHomeBackdrop = true,
                        )
                    }

                    AppRoute.ModelAndMode -> {
                        // The sheet is a route of its own, so Home behind it is drawn here.
                        AgentsHomeScreen(
                            coordinator = coordinator,
                            onOpenSidebar = {},
                            onOpenConversation = {},
                            showGreeting = false,
                            showNeedsApprovalBanner = false,
                            showSearchAction = false,
                            showHostChevron = false,
                        )
                        ModelAndModeSheetScreen(
                            coordinator = coordinator,
                            onDismiss = { navigateTo(AppRoute.NewConversationHome) },
                            initialShowUsagePage = initialShowcaseScene == AndroidShowcaseScene.MODEL_USAGE,
                        )
                    }

                    AppRoute.StructuredQuestion -> {
                        StructuredQuestionScreen(
                            coordinator = coordinator,
                            onBack = { navigateBack() },
                            sendScope = scope,
                        )
                    }

                    AppRoute.PlanReview -> {
                        ImplementationPlanReviewScreen(
                            coordinator = coordinator,
                            onBack = { navigateBack() },
                            onProceed = { navigateBack() },
                            sendScope = scope,
                        )
                    }

                    AppRoute.TurnDiffReview -> {
                        TurnDiffReviewScreen(
                            coordinator = coordinator,
                            onBack = { navigateBack() },
                        )
                    }

                    AppRoute.LiveUpdatesSpec -> {
                        val liveSummaries by remember(coordinator) {
                            coordinator.syncState.map { it.summaries }.distinctUntilChanged()
                        }.collectAsStateWithLifecycle(
                            initialValue = remember(coordinator) { coordinator.syncState.value.summaries },
                        )
                        val liveSnapshot = remember(liveSummaries) {
                            coordinator.liveProgressSnapshot() ?: defaultLiveProgressSpecSnapshot()
                        }
                        AndroidLiveUpdatesSpecGallery(snapshot = liveSnapshot)
                    }

                    is AppRoute.RulesAndSkills -> {
                        ProjectRulesAndSkillsScreen(
                            coordinator = coordinator,
                            projectName = route.projectName,
                            workspaceUri = route.workspaceUri,
                            originInstanceUuid = route.originInstanceUuid,
                            isCloudProject = route.isCloudProject,
                            isGlobalCustomizations = route.isGlobalCustomizations,
                            onBack = { navigateBack() },
                        )
                    }

                    AppRoute.Settings -> {
                        SettingsAndCustomizationsScreen(
                            coordinator = coordinator,
                            onOpenPairing = {
                                userExplicitlyOpenedPairing = isPairedOrVerifyMode
                                navigateTo(AppRoute.Pairing)
                            },
                            onScanNewQr = { showRemoteLinkDialog = true },
                            onExitDemoMode = {
                                scope.launch {
                                    runCatching { coordinator.exitInteractiveDemoMode() }
                                    userExplicitlyOpenedPairing = false
                                    navigateTo(AppRoute.Pairing)
                                }
                            },
                            onBack = { navigateBack() },
                            onRequestNotificationPermission = { onRequestNotificationPermission(true) },
                        )
                    }

                    AppRoute.Pairing -> {
                        val isWelcomeSessionExpired = connectionState.requiresCloudSignIn ||
                            connectionState.statusText.contains("Expired", ignoreCase = true) ||
                            (connectionState.errorText?.contains("unauthorized", ignoreCase = true) == true) ||
                            (connectionState.errorText?.contains("expired", ignoreCase = true) == true)
                        val retryTargetUrl = lastCloudRelayTargetUrl
                            ?.takeIf { it.isNotBlank() }
                            ?: connectionState.activeHost?.endpointUrl?.takeIf { it.startsWith("https://") }
                        val canDirectRetry = (!connectionState.errorText.isNullOrBlank() || isWelcomeSessionExpired) &&
                            !retryTargetUrl.isNullOrBlank()
                        WelcomeAndPairingScreen(
                            onScanQr = { showRemoteLinkDialog = true },
                            onCloudRelaySignIn = {
                                val relayUrl = retryTargetUrl ?: SapisidHashGenerator.DEFAULT_ORIGIN
                                lastCloudRelayTargetUrl = relayUrl
                                navigateTo(AppRoute.CloudRelaySignIn(relayUrl))
                            },
                            onOpenSettings = { navigateTo(AppRoute.Settings) },
                            onContinueDemo = {
                                coordinator.enterInteractiveDemoMode()
                                userExplicitlyOpenedPairing = false
                                navigateTo(AppRoute.NewConversationHome)
                            },
                            isConnecting = connectionState.isConnecting,
                            statusText = connectionState.statusText,
                            errorText = connectionState.errorText,
                            isSessionExpired = isWelcomeSessionExpired,
                            onCancelConnecting = { coordinator.cancelPendingConnectionAttempt() },
                            onRetryConnection = if (canDirectRetry) {
                                {
                                    val targetStr = retryTargetUrl!!
                                    val parsedTarget = RemoteHostInstance.parseRemoteControlTarget(targetStr)
                                    val canonicalUrl = parsedTarget?.canonicalRelayUrlString ?: targetStr
                                    val relayHost = (parsedTarget?.relayOrigin ?: SapisidHashGenerator.DEFAULT_ORIGIN)
                                        .removePrefix("https://")
                                        .removePrefix("http://")
                                    scope.launch {
                                        val existingCookie = withContext(Dispatchers.IO) {
                                            CloudRelayCookieBridge.extractSessionCookieHeaderForHost(relayHost)
                                        }
                                        if (existingCookie.isNullOrBlank()) {
                                            navigateTo(AppRoute.CloudRelaySignIn(canonicalUrl))
                                        } else {
                                            coordinator.beginOptimisticConnectingSession(
                                                hostName = parsedTarget?.instanceId.orEmpty(),
                                                channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
                                                endpointUrlString = canonicalUrl,
                                                instanceId = parsedTarget?.instanceId,
                                            )
                                            userExplicitlyOpenedPairing = false
                                            navigateTo(AppRoute.NewConversationHome)
                                            val result = runCatching {
                                                coordinator.connectCloudRelay(
                                                    relayUrlString = canonicalUrl,
                                                    sessionCookie = existingCookie,
                                                    authUser = parsedTarget?.authUser,
                                                )
                                            }
                                            val failure = result.exceptionOrNull()
                                            val isApiKeyFailure = failure is dev.antigravity.shared.protocol.AntigravityRpcError.HttpError &&
                                                SapisidHashGenerator.isInvalidApiKeyError(failure.statusCode, failure.body)
                                            if (result.isSuccess) {
                                                if (currentRoute is AppRoute.Pairing) {
                                                    navigateTo(AppRoute.NewConversationHome)
                                                }
                                            } else if (failure is dev.antigravity.shared.protocol.AntigravityRpcError.Unauthorized || isApiKeyFailure) {
                                                navigateTo(AppRoute.CloudRelaySignIn(canonicalUrl))
                                            } else if (!coordinator.connectionState.value.hasPairedBackend) {
                                                navigateTo(AppRoute.Pairing)
                                            }
                                        }
                                    }
                                }
                            } else {
                                null
                            },
                            initialShowConnectSheet = initialShowcaseScene == AndroidShowcaseScene.CONNECT_HOST,
                            hostName = connectionState.connectingComputerName,
                        )
                    }

                    is AppRoute.CloudRelaySignIn -> {
                        CloudRelaySignInScreen(
                            targetRelayUrl = route.targetRelayUrl,
                            hostName = connectionState.signInComputerName(route.targetRelayUrl),
                            onAuthenticated = { captured ->
                                val effectiveUrl = RemoteHostInstance.resolveEffectiveRelayTarget(
                                    scannedInput = route.targetRelayUrl,
                                    webViewFinalUrl = captured.finalUrl,
                                )
                                lastCloudRelayTargetUrl = effectiveUrl
                                val parsedTarget = RemoteHostInstance.parseRemoteControlTarget(effectiveUrl)
                                val ckSummary = SapisidHashGenerator.summarizeCookieNames(captured.cookieHeader)
                                val keySummary = captured.relayApiKey?.let { "len:${it.length}" } ?: "none"
                                Log.i(
                                    "CloudRelay",
                                    "Android handshake start target=$effectiveUrl authUser=${captured.authUser ?: "auto"} key=$keySummary ck=$ckSummary",
                                )
                                coordinator.beginOptimisticConnectingSession(
                                    hostName = parsedTarget?.instanceId.orEmpty(),
                                    channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
                                    endpointUrlString = effectiveUrl,
                                    instanceId = parsedTarget?.instanceId,
                                )
                                userExplicitlyOpenedPairing = false
                                navigateTo(formBehindSignIn ?: AppRoute.NewConversationHome)
                                scope.launch {
                                    val result = runCatching {
                                        coordinator.connectCloudRelay(
                                            relayUrlString = effectiveUrl,
                                            sessionCookie = captured.cookieHeader,
                                            authUser = captured.authUser,
                                            relayApiKey = captured.relayApiKey,
                                        )
                                    }
                                    if (result.isSuccess) {
                                        val hs = result.getOrNull()
                                        Log.i(
                                            "CloudRelay",
                                            "Android handshake OK host=${hs?.resolvedHostname} instances=${hs?.availableRelayInstances?.size} latencyMs=${hs?.latencyMs}",
                                        )
                                        if (currentRoute is AppRoute.Pairing) {
                                            navigateTo(AppRoute.NewConversationHome)
                                        }
                                    } else {
                                        Log.w(
                                            "CloudRelay",
                                            "Android handshake failed: ${result.exceptionOrNull()?.message}",
                                        )
                                        if (!coordinator.connectionState.value.hasPairedBackend) {
                                            navigateTo(AppRoute.Pairing)
                                        }
                                    }
                                }
                            },
                            onCancel = {
                                if (isPairedOrVerifyMode) {
                                    navigateTo(formBehindSignIn ?: AppRoute.NewConversationHome)
                                } else {
                                    navigateTo(AppRoute.Pairing)
                                }
                            },
                        )
                    }
                }
                }

                // Interactive Slide-Over Left Sidebar Drawer Overlay (`UE01B_SIDEBAR_DRAWER`)
                val showDrawerLayer by remember(initialVerifyScene) {
                    derivedStateOf {
                        isDrawerOpen || isDraggingDrawer || drawerProgress.value > 0.001f
                    }
                }

                if (showDrawerLayer) {
                    val scrimInteraction = remember { MutableInteractionSource() }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val progress = if (isDraggingDrawer) dragDrawerProgressValue else drawerProgress.value
                                alpha = progress.coerceIn(0f, 1f)
                            }
                            .background(style.glass.drawerScrimColor)
                            .testTag("sidebar-scrim")
                            .clickable(
                                interactionSource = scrimInteraction,
                                indication = null,
                                onClick = {
                                    val progress = if (isDraggingDrawer) dragDrawerProgressValue else drawerProgress.value
                                    if (isDrawerOpen || progress > 0.05f) {
                                        closeDrawer()
                                    }
                                },
                            ),
                    )

                    Surface(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(drawerWidth)
                            .align(Alignment.CenterStart)
                            .graphicsLayer {
                                val progress = (if (isDraggingDrawer) dragDrawerProgressValue else drawerProgress.value).coerceIn(0f, 1f)
                                val sign = if (isRtl) 1f else -1f
                                translationX = sign * drawerWidthPx * (1f - progress)
                            }
                            .testTag("sidebar-drawer"),
                        shape = RoundedCornerShape(
                            topEnd = style.radii.xxl28,
                            bottomEnd = style.radii.xxl28,
                        ),
                        color = colors.surfaceSubtleBox,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                    ) {
                        AgentsSidebarDrawerContent(
                            coordinator = coordinator,
                            onNewConversation = { projectId ->
                                closeDrawer(immediate = true)
                                openNewConversation(projectId)
                            },
                            onOpenAutomations = {
                                closeDrawer(immediate = true)
                                navigateTo(AppRoute.Automations())
                            },
                            onOpenCustomizations = {
                                closeDrawer(immediate = true)
                                navigateTo(
                                    AppRoute.RulesAndSkills(
                                        projectName = "",
                                        isGlobalCustomizations = true,
                                    ),
                                )
                            },
                            onOpenDisplayOptions = {
                                closeDrawer(immediate = true)
                                navigateTo(AppRoute.DisplayOptions(expandSortMenu = false))
                            },
                            onOpenNewProject = {
                                closeDrawer(immediate = true)
                                navigateTo(AppRoute.CreateProject)
                            },
                            onSelectProject = { projectId ->
                                closeDrawer(immediate = true)
                                coordinator.selectProjectForCurrentScope(projectId)
                                navigateTo(AppRoute.NewConversationHome)
                            },
                            onOpenProjectCustomizations = { projectId, projectName ->
                                closeDrawer(immediate = true)
                                val matchedProject = (workspaceState.projects + syncProjects)
                                    .firstOrNull { it.id == projectId || it.name == projectName }
                                val isCloud = matchedProject?.runtime == ProjectRuntimeTarget.CLOUD ||
                                    (matchedProject?.workspaceUri?.let(AntigravityCloudDetector::isCloudWorkspaceUri) == true)
                                navigateTo(
                                    AppRoute.RulesAndSkills(
                                        projectName = matchedProject?.name ?: projectName,
                                        workspaceUri = matchedProject?.workspaceUri,
                                        originInstanceUuid = matchedProject?.originInstanceUuid,
                                        isCloudProject = isCloud,
                                        isGlobalCustomizations = false,
                                    ),
                                )
                            },
                            onRevealProjectInFinder = { projectId ->
                                scope.launch {
                                    runCatching { coordinator.revealProjectInFinder(projectId) }
                                }
                            },
                            onOpenConversation = { cascadeId ->
                                closeDrawer(immediate = true)
                                openConversation(cascadeId)
                            },
                            onLongPressConversation = { cascadeId ->
                                closeDrawer(immediate = true)
                                navigateTo(AppRoute.ContextMenu(cascadeId))
                            },
                            onOpenSettings = {
                                closeDrawer(immediate = true)
                                navigateTo(AppRoute.Settings)
                            },
                            onOpenSearch = {
                                closeDrawer(immediate = true)
                                if (currentRoute != AppRoute.NewConversationHome) {
                                    navigateTo(AppRoute.NewConversationHome)
                                }
                                homeSearchOpenTriggerNonce += 1
                            },
                            activeHighlightCascadeId = activeChatRouteId
                                ?: (if (coordinator.isVerificationMode) "cas-rate-limiter" else ""),
                        )
                    }
                }

                // A sheet is a window over the page: what the page says under it waits until it is closed, with its whole time.
                val isUnderSheet = LocalOpenSheets.current.isAnyOpen
                DisposableEffect(coordinator, isUnderSheet) {
                    coordinator.setActionFeedbackHeld(isUnderSheet)
                    onDispose { coordinator.setActionFeedbackHeld(false) }
                }

                // Auto-dismissing floating notice toast positioned cleanly below top navigation bars
                val visibleNotice = capabilityNotice?.takeIf {
                    !isUnderSheet && !coordinator.isVerificationMode && it.message.isNotBlank()
                }
                var lastRenderedNotice by remember { mutableStateOf<CapabilityNoticeEvent?>(null) }
                if (visibleNotice != null) {
                    lastRenderedNotice = visibleNotice
                }
                AnimatedVisibility(
                    visible = visibleNotice != null,
                    enter = slideInVertically(
                        initialOffsetY = { -it / 2 },
                        animationSpec = tween(durationMillis = if (designProfile.usesExpressiveMotion) 240 else 190),
                    ) + fadeIn(animationSpec = tween(durationMillis = 180)),
                    exit = slideOutVertically(
                        targetOffsetY = { -it / 2 },
                        animationSpec = tween(durationMillis = if (designProfile.usesExpressiveMotion) 200 else 160),
                    ) + fadeOut(animationSpec = tween(durationMillis = 150)),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(top = DefaultTopBarNoticeClearance, start = 14.dp, end = 14.dp),
                ) {
                    val rendered = visibleNotice ?: lastRenderedNotice
                    if (rendered != null) {
                        AntigravityTopNoticeBanner(
                            message = rendered.message,
                            revision = rendered.revision,
                            autoDismissMs = noticeAutoDismissMs,
                            dismissContentDescription = tr("Dismiss notice", "关闭提示"),
                            onDismiss = { coordinator.dismissCapabilityError() },
                            onAutoDismiss = { finishedRevision ->
                                coordinator.dismissCapabilityErrorIfRevision(finishedRevision)
                            },
                        )
                    }
                }

                val isChineseLocale = settingsState.appearance.language.isChinese
                LaunchedEffect(currentActionFeedback?.id, isChineseLocale, isUnderSheet) {
                    val feedback = currentActionFeedback?.takeIf { !isUnderSheet }
                    if (feedback == null) {
                        actionSnackbarHostState.currentSnackbarData?.dismiss()
                        return@LaunchedEffect
                    }
                    actionSnackbarHostState.currentSnackbarData?.dismiss()
                    val result = actionSnackbarHostState.showSnackbar(
                        message = feedback.localizedText(isChineseLocale),
                        actionLabel = feedback.action?.localizedLabel(isChineseLocale),
                        duration = SnackbarDuration.Indefinite,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        coordinator.invokeCurrentActionFeedbackAction()
                    } else if (result == SnackbarResult.Dismissed && coordinator.currentActionFeedback.value?.id == feedback.id) {
                        coordinator.dismissActionFeedback(id = feedback.id)
                    }
                }

                val snackbarBottomOffset = if (currentRoute is AppRoute.CascadeChat) 84.dp else 16.dp
                SnackbarHost(
                    hostState = actionSnackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = snackbarBottomOffset)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                ) { snackbarData ->
                    val feedback = currentActionFeedback
                    var dragOffsetX by remember(snackbarData) { mutableFloatStateOf(0f) }
                    val style = LocalPocketIonStyle.current
                    val colors = style.colors
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = colors.surfacePopover,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        shadowElevation = 8.dp,
                        modifier = Modifier
                            .offset { IntOffset(dragOffsetX.roundToInt(), 0) }
                            .pointerInput(snackbarData) {
                                detectHorizontalDragGestures(
                                    onDragEnd = {
                                        if (abs(dragOffsetX) > 72f) {
                                            snackbarData.dismiss()
                                            coordinator.dismissActionFeedback(id = feedback?.id)
                                        }
                                        dragOffsetX = 0f
                                    },
                                    onDragCancel = { dragOffsetX = 0f },
                                ) { _, dragAmount ->
                                    dragOffsetX += dragAmount
                                }
                            }
                            .testTag("action-feedback-snackbar"),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(
                                start = 14.dp,
                                end = if (snackbarData.visuals.actionLabel != null) 6.dp else 14.dp,
                                top = 8.dp,
                                bottom = 8.dp,
                            ),
                        ) {
                            when (feedback?.tone) {
                                ActionFeedbackTone.PROGRESS -> {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        color = colors.inkReading,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                ActionFeedbackTone.ERROR -> {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = colors.destructiveForeground,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                else -> {
                                    val icon = when (feedback?.kind) {
                                        ActionFeedbackKind.PIN, ActionFeedbackKind.UNPIN -> Icons.Rounded.PushPin
                                        ActionFeedbackKind.ARCHIVE -> Icons.Rounded.Archive
                                        ActionFeedbackKind.UNARCHIVE -> Icons.Rounded.Unarchive
                                        ActionFeedbackKind.COPY_ID -> Icons.Rounded.ContentCopy
                                        else -> Icons.Rounded.CheckCircle
                                    }
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = colors.inkReading,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            Text(
                                text = snackbarData.visuals.message,
                                style = style.typography.rowTitle.copy(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = colors.inkReading,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            snackbarData.visuals.actionLabel?.let { actionLabel ->
                                TextButton(
                                    onClick = { snackbarData.performAction() },
                                    modifier = Modifier.testTag("action-feedback-snackbar-action"),
                                ) {
                                    Text(
                                        text = actionLabel,
                                        style = style.typography.rowTitle.copy(
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = colors.accentPeriwinkle,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }

                if (showRemoteLinkDialog) {
                    // After signing out nothing watches the network any more, and the scanner has to know.
                    LaunchedEffect(Unit) { coordinator.startNetworkMonitoring() }
                    RemoteControlQrScannerDialog(
                        isNetworkReachable = connectionState.isDeviceNetworkReachable,
                        onSubmitLink = { rawLink ->
                            showRemoteLinkDialog = false
                            val trimmed = rawLink.trim()
                            val relayTarget = RemoteHostInstance.parseRemoteControlTarget(trimmed)
                            if (relayTarget != null) {
                                lastCloudRelayTargetUrl = relayTarget.canonicalRelayUrlString
                                val relayHost = relayTarget.relayOrigin
                                    .removePrefix("https://")
                                    .removePrefix("http://")
                                scope.launch {
                                    val existingCookie = withContext(Dispatchers.IO) {
                                        CloudRelayCookieBridge.extractSessionCookieHeaderForHost(relayHost)
                                    }
                                    if (existingCookie.isNullOrBlank()) {
                                        navigateTo(AppRoute.CloudRelaySignIn(relayTarget.canonicalRelayUrlString))
                                    } else {
                                        coordinator.beginOptimisticConnectingSession(
                                            hostName = relayTarget.instanceId,
                                            channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
                                            endpointUrlString = relayTarget.canonicalRelayUrlString,
                                            instanceId = relayTarget.instanceId,
                                        )
                                        userExplicitlyOpenedPairing = false
                                        navigateTo(AppRoute.NewConversationHome)
                                        val result = runCatching {
                                            coordinator.connectCloudRelay(
                                                relayUrlString = relayTarget.canonicalRelayUrlString,
                                                sessionCookie = existingCookie,
                                                authUser = relayTarget.authUser,
                                            )
                                        }
                                        if (result.isSuccess) {
                                            if (currentRoute is AppRoute.Pairing) {
                                                navigateTo(AppRoute.NewConversationHome)
                                            }
                                        } else if (result.exceptionOrNull() is dev.antigravity.shared.protocol.AntigravityRpcError.Unauthorized) {
                                            navigateTo(AppRoute.CloudRelaySignIn(relayTarget.canonicalRelayUrlString))
                                        } else if (!coordinator.connectionState.value.hasPairedBackend) {
                                            navigateTo(AppRoute.Pairing)
                                        }
                                    }
                                }
                            } else {
                                scope.launch {
                                    runCatching {
                                        coordinator.connectWithPairingUri(trimmed)
                                        navigateTo(AppRoute.NewConversationHome)
                                    }
                                }
                            }
                        },
                        onDismiss = { showRemoteLinkDialog = false },
                    )
                }
            }
        }
    }
}

/** The theme, and one clock for the page on the screen, its drawer and its sheets. */
@Composable
private fun AntigravityThemeAndClock(
    isVerificationMode: Boolean,
    darkTheme: Boolean,
    useDynamicColor: Boolean,
    language: AppLanguage,
    content: @Composable () -> Unit,
) {
    // Made-up data has a time of its own and stands still at it, so that `1h` is the same on every picture.
    val clock: () -> Long = remember(isVerificationMode) {
        if (isVerificationMode) ({ EsddVerificationFixtures.BASE_NOW_EPOCH_MS }) else System::currentTimeMillis
    }
    ProvidePageNow(clock = clock) {
        AntigravityTheme(darkTheme = darkTheme, useDynamicColor = useDynamicColor, language = language, content = content)
    }
}

private fun routeForVerifyScene(scene: EsddVerifySceneCase): AppRoute = when (scene) {
    EsddVerifySceneCase.AGENTS_HOME -> AppRoute.NewConversationHome
    EsddVerifySceneCase.SIDEBAR_DRAWER -> AppRoute.NewConversationHome
    EsddVerifySceneCase.DISPLAY_OPTIONS -> AppRoute.DisplayOptions(expandSortMenu = true)
    EsddVerifySceneCase.CONTEXT_MENU_PIN -> AppRoute.ContextMenu("cas-flaky-settlement")
    EsddVerifySceneCase.CREATE_PROJECT -> AppRoute.CreateProject
    EsddVerifySceneCase.AUTOMATIONS -> AppRoute.Automations()
    EsddVerifySceneCase.AUTOMATION_DETAIL -> AppRoute.AutomationDetail("auto-nightly-audit")
    EsddVerifySceneCase.AUTOMATION_EDIT -> AppRoute.AutomationEdit("auto-nightly-audit")
    EsddVerifySceneCase.CHAT_AND_COMPOSER -> AppRoute.CascadeChat("cas-rate-limiter")
    EsddVerifySceneCase.PERMISSIONS_PRESET -> AppRoute.PermissionsPreset(isRemote = false)
    EsddVerifySceneCase.ADD_CONTEXT -> AppRoute.AddContext
    EsddVerifySceneCase.SLASH_MENU -> AppRoute.SlashMenu(includeSideQuestionPreview = true)
    EsddVerifySceneCase.MODEL_AND_MODE -> AppRoute.ModelAndMode
    EsddVerifySceneCase.STRUCTURED_QUESTION -> AppRoute.StructuredQuestion
    EsddVerifySceneCase.PLAN_REVIEW -> AppRoute.PlanReview
    EsddVerifySceneCase.TURN_DIFF_REVIEW -> AppRoute.TurnDiffReview
    EsddVerifySceneCase.LIVE_ACTIVITY_SPEC -> AppRoute.LiveUpdatesSpec
    EsddVerifySceneCase.RULES_AND_SKILLS -> AppRoute.RulesAndSkills("ledger-svc")
    EsddVerifySceneCase.SETTINGS -> AppRoute.Settings
}

private fun routeForShowcaseScene(scene: AndroidShowcaseScene): AppRoute = when (scene) {
    AndroidShowcaseScene.WELCOME,
    AndroidShowcaseScene.CONNECT_HOST -> AppRoute.Pairing
    AndroidShowcaseScene.GLOBAL_SEARCH,
    AndroidShowcaseScene.PICK_HOME,
    AndroidShowcaseScene.PICK_SEARCH_NO_MATCHES,
    AndroidShowcaseScene.PICK_SEARCH_NOTHING,
    AndroidShowcaseScene.PICK_BRANCH,
    AndroidShowcaseScene.PICK_BRANCH_LOADING,
    AndroidShowcaseScene.PICK_BRANCH_FAILED,
    AndroidShowcaseScene.PICK_BRANCH_OFFLINE,
    AndroidShowcaseScene.PICK_PROJECT,
    AndroidShowcaseScene.PICK_MODEL,
    AndroidShowcaseScene.PICK_MODEL_LOCKED -> AppRoute.NewConversationHome
    AndroidShowcaseScene.CONVERSATION_OVERVIEW,
    AndroidShowcaseScene.LIVE_UPDATE_NOTIFICATION -> AppRoute.CascadeChat("cas-rate-limiter")
    AndroidShowcaseScene.MODEL_USAGE -> AppRoute.ModelAndMode
    AndroidShowcaseScene.AUTOMATION_NEW -> AppRoute.AutomationNew
    AndroidShowcaseScene.STEPS_RAIL_RUNNING -> AppRoute.CascadeChat("steps-rail-running")
    AndroidShowcaseScene.STEPS_RAIL_DONE -> AppRoute.CascadeChat("steps-rail-done")
    AndroidShowcaseScene.STEPS_RAIL_OPEN -> AppRoute.CascadeChat("steps-rail-open")
    AndroidShowcaseScene.STEPS_RAIL_WAITING -> AppRoute.CascadeChat("steps-rail-waiting")
}
