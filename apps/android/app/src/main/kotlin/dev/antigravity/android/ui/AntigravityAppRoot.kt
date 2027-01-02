package dev.antigravity.android.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.LocalPocketIonToast
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.rememberInteractiveImeScrubber
import dev.antigravity.android.core.ui.theme.AntigravityDesignProfile
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.ui.chat.AndroidChatSyncDeduplicator
import dev.antigravity.android.ui.chat.ChatReadingPlaceKeeper
import dev.antigravity.android.ui.chat.LocalKnownCommands
import dev.antigravity.android.ui.home.sidebarDrawerWidth
import dev.antigravity.android.ui.launch.LocalLaunchMotion
import dev.antigravity.android.ui.pairing.PairingLinkDialog
import dev.antigravity.android.ui.time.ProvidePageNow
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.EsddVerificationFixtures
import dev.antigravity.shared.model.AppAppearanceMode
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ArtifactSnapshot
import dev.antigravity.shared.model.EsddVerifySceneCase
import dev.antigravity.shared.model.LaunchPage
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RepoBranchesSnapshot
import dev.antigravity.shared.protocol.SapisidHashGenerator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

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
    TOP_BAR("UE18_TOP_BAR"),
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
    onResolvedDarkThemeChanged: (Boolean) -> Unit = {},
    onBiometricPrompt: (title: String, onSuccess: () -> Unit) -> Unit = { _, onSuccess -> onSuccess() },
    onRequestNotificationPermission: (forceFromUserToggle: Boolean) -> Unit = {},
    onLaunchPageChanged: (LaunchPage) -> Unit = {},
) {
    val knownCommands by remember(coordinator) {
        coordinator.settingsStore.state.map { coordinator.knownCommands() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.knownCommands() })
    CompositionLocalProvider(
        LocalPocketIonToast provides rememberPocketIonToast(coordinator),
        LocalKnownCommands provides knownCommands,
    ) {
        AntigravityAppShell(
            coordinator = coordinator,
            initialVerifyScene = initialVerifyScene,
            initialShowcaseScene = initialShowcaseScene,
            darkThemeOverride = darkThemeOverride,
            deepLinkCascadeId = deepLinkCascadeId,
            deepLinkNavigationNonce = deepLinkNavigationNonce,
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
    onResolvedDarkThemeChanged: (Boolean) -> Unit,
    onBiometricPrompt: (title: String, onSuccess: () -> Unit) -> Unit,
    onRequestNotificationPermission: (forceFromUserToggle: Boolean) -> Unit,
    onLaunchPageChanged: (LaunchPage) -> Unit,
) {
    // Synchronously configure coordinator for deterministic ESDD verification scenes before Frame 0
    remember(coordinator, initialVerifyScene, initialShowcaseScene) {
        configureVerificationOrShowcaseScene(coordinator, initialVerifyScene, initialShowcaseScene)
        initialVerifyScene ?: initialShowcaseScene
    }

    val appearance by remember(coordinator) {
        coordinator.settingsStore.state.map { it.appearance }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.settingsStore.state.value.appearance })
    val hasPairedBackend by remember(coordinator) {
        coordinator.connectionState.map { it.hasPairedBackend }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.connectionState.value.hasPairedBackend })
    val isDeviceNetworkReachable by remember(coordinator) {
        coordinator.connectionState.map { it.isDeviceNetworkReachable }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.connectionState.value.isDeviceNetworkReachable })
    val hasAnySummaries by remember(coordinator) {
        coordinator.syncState.map { it.summaries.isNotEmpty() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.syncState.value.summaries.isNotEmpty() })

    val scope = rememberCoroutineScope()
    val haptics = rememberAntigravityHaptics()
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val interactiveImeScrubber = rememberInteractiveImeScrubber()

    val resolvedDark = darkThemeOverride ?: when (appearance.appearanceMode) {
        AppAppearanceMode.DARK -> true
        AppAppearanceMode.LIGHT -> false
        AppAppearanceMode.SYSTEM -> isSystemInDarkTheme()
    }
    LaunchedEffect(resolvedDark) {
        onResolvedDarkThemeChanged(resolvedDark)
    }

    val startsWithSidebarOpen = initialVerifyScene == EsddVerifySceneCase.SIDEBAR_DRAWER
    var lastCloudRelayTargetUrl by rememberSaveable { mutableStateOf<String?>(null) }
    val defaultStartRoute = remember(initialVerifyScene, initialShowcaseScene, hasPairedBackend, hasAnySummaries) {
        if (initialVerifyScene != null) {
            routeForVerifyScene(initialVerifyScene)
        } else if (initialShowcaseScene != null) {
            routeForShowcaseScene(initialShowcaseScene)
        } else if (!hasPairedBackend && !coordinator.isVerificationMode && !hasAnySummaries) {
            AppRoute.Pairing
        } else {
            AppRoute.NewConversationHome
        }
    }

    var currentRoute by rememberSaveable(initialVerifyScene, initialShowcaseScene, stateSaver = AppRouteSaver) {
        mutableStateOf(defaultStartRoute)
    }
    var previousRoute by rememberSaveable(initialVerifyScene, initialShowcaseScene, stateSaver = AppRouteSaver) {
        mutableStateOf<AppRoute>(AppRoute.NewConversationHome)
    }
    var chatOriginRoute by rememberSaveable(initialVerifyScene, initialShowcaseScene, stateSaver = AppRouteSaver) {
        mutableStateOf<AppRoute>(AppRoute.NewConversationHome)
    }
    var settingsOriginRoute by rememberSaveable(initialVerifyScene, initialShowcaseScene, stateSaver = AppRouteSaver) {
        mutableStateOf<AppRoute>(AppRoute.NewConversationHome)
    }
    var rulesAndSkillsOriginRoute by rememberSaveable(initialVerifyScene, initialShowcaseScene, stateSaver = AppRouteSaver) {
        mutableStateOf<AppRoute>(AppRoute.NewConversationHome)
    }
    var activeChatOverlay by rememberSaveable(initialVerifyScene, initialShowcaseScene) {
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
    var previewFileDiffTarget by rememberSaveable(initialVerifyScene, initialShowcaseScene) { mutableStateOf<Pair<String, Int?>?>(null) }
    // Its text can be longer than what Android keeps for a page, so only its path is kept.
    val artifactSaver = remember(coordinator) {
        Saver<ArtifactSnapshot?, String>(
            save = { it?.artifactPath },
            restore = { path -> coordinator.reviewStore.state.value.artifacts.firstOrNull { it.artifactPath == path } },
        )
    }
    var previewArtifactSnapshot by rememberSaveable(initialVerifyScene, initialShowcaseScene, stateSaver = artifactSaver) {
        mutableStateOf<ArtifactSnapshot?>(null)
    }
    var isDrawerOpen by rememberSaveable(initialVerifyScene, initialShowcaseScene) { mutableStateOf(startsWithSidebarOpen) }
    val drawerProgress = remember(initialVerifyScene, initialShowcaseScene) { Animatable(if (isDrawerOpen) 1f else 0f) }
    var isDraggingDrawer by remember(initialVerifyScene, initialShowcaseScene) { mutableStateOf(false) }
    var dragDrawerProgressValue by remember(initialVerifyScene, initialShowcaseScene) { mutableFloatStateOf(if (isDrawerOpen) 1f else 0f) }
    val drawerAnimJobHolder = remember(initialVerifyScene, initialShowcaseScene) { DrawerAnimationJobHolder() }
    val chatReadingPlaceKeeper = remember(initialVerifyScene, initialShowcaseScene) { ChatReadingPlaceKeeper() }
    val chatPlaceScreen = currentRoute.chatPlaceScreen()
    // The chat that is being covered is still there when this runs, so it can say where the reader is.
    SideEffect { chatReadingPlaceKeeper.onScreen(chatPlaceScreen) }
    var showRemoteLinkDialog by rememberSaveable { mutableStateOf(false) }
    var userExplicitlyOpenedPairing by rememberSaveable { mutableStateOf(false) }
    var stepSyncRetryNonce by remember { mutableStateOf(0) }

    // Android can end the process behind a page and bring the page back later. Then its conversation is opened again, and
    // the welcome page stands where the demo was.
    var wasOnScreen by rememberSaveable { mutableStateOf(false) }
    val isBackAgain = remember { wasOnScreen }
    SideEffect { wasOnScreen = true }

    // The page that asked for the sign-in waits behind it. An automation that is being written is forgotten once it is left for anything else.
    var pageBehindSignIn by rememberSaveable(stateSaver = OptionalAppRouteSaver) { mutableStateOf<AppRoute?>(null) }
    val automationForms = rememberSaveableStateHolder()
    val chatSyncDeduplicator = remember { AndroidChatSyncDeduplicator() }
    val designProfile = remember { AntigravityDesignProfile.forSdkInt() }

    fun dismissKeyboard() {
        keyboardController?.hide()
        focusManager.clearFocus()
    }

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

    AppShellLifecycleEffects(
        coordinator = coordinator,
        initialVerifyScene = initialVerifyScene,
        initialShowcaseScene = initialShowcaseScene,
        currentRoute = currentRoute,
        pageBehindSignIn = pageBehindSignIn,
        isBackAgain = isBackAgain,
        hasAnySummaries = hasAnySummaries,
        isDrawerOpen = isDrawerOpen,
        isDraggingDrawer = isDraggingDrawer,
        drawerProgress = drawerProgress,
        userExplicitlyOpenedPairing = userExplicitlyOpenedPairing,
        automationForms = automationForms,
        onRequestNotificationPermission = onRequestNotificationPermission,
        onAutoOpenCloudReauth = { relayUrl ->
            previousRoute = currentRoute
            pageBehindSignIn = currentRoute.takeIf { it.waitsBehindSignIn }
            currentRoute = AppRoute.CloudRelaySignIn(relayUrl)
        },
        onResetToRoute = { target, clearDrawer ->
            activeChatOverlay = ChatOverlaySheet.NONE
            if (clearDrawer) {
                isDrawerOpen = false
            }
            currentRoute = target
        },
        onAutoLeavePairing = {
            showRemoteLinkDialog = false
            currentRoute = AppRoute.NewConversationHome
        },
    )

    AppActiveChatSyncEffects(
        coordinator = coordinator,
        currentRoute = currentRoute,
        deepLinkCascadeId = deepLinkCascadeId,
        deepLinkNavigationNonce = deepLinkNavigationNonce,
        stepSyncRetryNonce = stepSyncRetryNonce,
        chatSyncDeduplicator = chatSyncDeduplicator,
        onPrepareDeepLinkNavigation = {
            dismissKeyboard()
            isDrawerOpen = false
            isDraggingDrawer = false
            activeChatOverlay = ChatOverlaySheet.NONE
            previewFileDiffTarget = null
            previewArtifactSnapshot = null
        },
        onSetRoute = { currentRoute = it },
    )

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
            userExplicitlyOpenedPairing = coordinator.connectionState.value.hasPairedBackend || coordinator.isVerificationMode
        } else if (destination == AppRoute.NewConversationHome) {
            userExplicitlyOpenedPairing = false
        }
        if (destination is AppRoute.CloudRelaySignIn && currentRoute !is AppRoute.CloudRelaySignIn) {
            pageBehindSignIn = currentRoute.takeIf { it.waitsBehindSignIn }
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
        val wsSnapshot = coordinator.workspaceStore.state.value
        val matchedProject = coordinator.resolveTargetProjectForDraft(projectSlug = projectId)
        val matchedIsCloud = matchedProject?.runtime == ProjectRuntimeTarget.CLOUD
        val resolvedDraftBranch = matchedProject?.let { proj ->
            val explicit = wsSnapshot.homeBranchSelectionByProjectId[proj.id]
                ?.branchName
                ?.trim()
                ?.takeIf { it.isNotEmpty() && it != ProjectWorkspace.NEW_WORKTREE_OPTION }
            explicit ?: if (!matchedIsCloud) {
                wsSnapshot.repoBranchesByKey[
                    RepoBranchesSnapshot.cacheKey(proj.workspaceUri, proj.originInstanceUuid),
                ]?.currentBranchName?.trim()?.takeIf { it.isNotEmpty() }
                    ?: wsSnapshot.repoBranchesByKey[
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
        val conn = coordinator.connectionState.value
        val targetSummary = coordinator.routingSummary(cascadeId)
        val canLoadOverNetwork = conn.isConnected || (
            conn.hasPairedBackend &&
                conn.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
                coordinator.isSummaryCloudRuntime(cascadeId, targetSummary)
            )
        val shouldPreMarkLoading = !coordinator.isVerificationMode &&
            canLoadOverNetwork &&
            conn.isDeviceNetworkReachable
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
        coordinator.markConversationViewed(cascadeId)
        if (coordinator.isVerificationMode && cascadeId == "cas-audit-log-admin") {
            navigateTo(AppRoute.StructuredQuestion)
        } else {
            navigateTo(AppRoute.CascadeChat(cascadeId))
        }
    }

    val isPairedOrVerifyMode = hasPairedBackend || coordinator.isVerificationMode

    fun returnToChat(opened: OpenedInChat) {
        if (opened.cascadeId == coordinator.chatState.value.activeCascadeId) {
            currentRoute = AppRoute.CascadeChat(opened.cascadeId)
        } else {
            openConversation(opened.cascadeId)
        }
        chatOriginRoute = opened.chatOrigin
    }

    fun leaveAutomationEdit(route: AppRoute.AutomationEdit) {
        val chat = route.chatBehind
        if (chat == null) {
            navigateTo(AppRoute.AutomationDetail(route.automationId, route.originInstanceUuid, route.openedInChat))
        } else {
            returnToChat(chat)
        }
    }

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
        currentRoute.chatBehind?.let { chat ->
            returnToChat(chat)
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
            AppRoute.TopBarShowcase,
            -> AppRoute.NewConversationHome

            AppRoute.Pairing -> if (isPairedOrVerifyMode) AppRoute.NewConversationHome else AppRoute.Pairing
            AppRoute.Settings -> if (isPairedOrVerifyMode) settingsOriginRoute else AppRoute.Pairing
            AppRoute.AutomationNew,
            is AppRoute.AutomationDetail,
            -> AppRoute.Automations()
            is AppRoute.AutomationEdit ->
                AppRoute.AutomationDetail(route.automationId, route.originInstanceUuid, route.openedInChat)
            is AppRoute.RulesAndSkills -> rulesAndSkillsOriginRoute
            is AppRoute.CloudRelaySignIn -> pageBehindSignIn ?: AppRoute.Pairing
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
        val relayUrl = coordinator.connectionState.value.activeHost?.endpointUrl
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
    val latestIsDrawerOpen = rememberUpdatedState(isDrawerOpen)
    val latestCanSwipeOpen = rememberUpdatedState(canSwipeOpenDrawer)

    AntigravityThemeAndClock(
        standsStill = coordinator.isPictureMode,
        darkTheme = resolvedDark,
        useDynamicColor = appearance.useDynamicColor,
        language = appearance.language,
        openGoogleSignIn = openReSignIn.takeIf { isDeviceNetworkReachable },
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
                    .appSidebarDrawerGesture(
                        isRtl = isRtl,
                        drawerWidthPx = drawerWidthPx,
                        leadingEdgeBandPx = leadingEdgeBandPx,
                        latestIsDrawerOpen = latestIsDrawerOpen,
                        latestCanSwipeOpen = latestCanSwipeOpen,
                        drawerAnimJobHolder = drawerAnimJobHolder,
                        drawerProgress = drawerProgress,
                        isDraggingDrawer = { isDraggingDrawer },
                        setDraggingDrawer = { isDraggingDrawer = it },
                        dragDrawerProgressValue = { dragDrawerProgressValue },
                        setDragDrawerProgressValue = { dragDrawerProgressValue = it },
                        setDrawerOpen = { isDrawerOpen = it },
                        dismissKeyboard = ::dismissKeyboard,
                        scope = scope,
                        designProfile = designProfile,
                    ),
            ) {
                AnimatedContent(
                    // These open over the Home that is there. As pages of their own they would each need a second one.
                    targetState = if (currentRoute.opensOverHome) AppRoute.NewConversationHome else currentRoute,
                    transitionSpec = {
                        // Under the launch picture Home takes Welcome's place at once, or both would be there when it opens.
                        // CloudRelaySignIn embeds an Android WebView (`AwDrawFn` hardware functor); wrapping its
                        // initial attach in `fadeIn + scaleIn` offscreen `graphicsLayer` causes black-frame compositing
                        // corruption on Android 15/16 (One UI 8 / Chromium WebView).
                        val isLaunchCovering = Snapshot.withoutReadObservation { launchMotion?.isCovering == true }
                        if (!shouldAnimateAppRouteTransition(initialState, targetState, isLaunchCovering)) {
                            ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
                        } else {
                            AntigravityMotion.routeTransition(designProfile, style.reducedMotion)
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .predictiveBackLayer(
                            progress = { if (style.reducedMotion) 0f else predictiveBackProgress },
                        ),
                    label = "antigravityRouteTransition",
                ) { route ->
                    AppRouteContent(
                        route = route,
                        currentRoute = currentRoute,
                        coordinator = coordinator,
                        initialShowcaseScene = initialShowcaseScene,
                        startsWithSidebarOpen = startsWithSidebarOpen,
                        isPairedOrVerifyMode = isPairedOrVerifyMode,
                        chatOriginRoute = chatOriginRoute,
                        pageBehindSignIn = pageBehindSignIn,
                        lastCloudRelayTargetUrl = lastCloudRelayTargetUrl,
                        homeSearchOpenTriggerNonce = homeSearchOpenTriggerNonce,
                        activeChatOverlay = activeChatOverlay,
                        chatMentionTriggerNonce = chatMentionTriggerNonce,
                        chatSlashTriggerNonce = chatSlashTriggerNonce,
                        chatForceSlashPopupNonce = chatForceSlashPopupNonce,
                        previewFileDiffTarget = previewFileDiffTarget,
                        previewArtifactSnapshot = previewArtifactSnapshot,
                        chatReadingPlaceKeeper = chatReadingPlaceKeeper,
                        automationForms = automationForms,
                        haptics = haptics,
                        scope = scope,
                        onDismissKeyboard = ::dismissKeyboard,
                        onOpenDrawer = { openDrawer() },
                        onReturnToSidebarDrawer = ::returnToSidebarDrawer,
                        onOpenConversation = ::openConversation,
                        onReturnToChat = ::returnToChat,
                        onLeaveAutomationEdit = ::leaveAutomationEdit,
                        onNavigateTo = { navigateTo(it) },
                        onNavigateBack = ::navigateBack,
                        onOpenReSignIn = openReSignIn,
                        onSetActiveChatOverlay = { activeChatOverlay = it },
                        onSetPreviewFileDiffTarget = { previewFileDiffTarget = it },
                        onSetPreviewArtifactSnapshot = { previewArtifactSnapshot = it },
                        onTriggerChatMention = { chatMentionTriggerNonce += 1 },
                        onTriggerChatSlash = { chatSlashTriggerNonce += 1 },
                        onTriggerChatForceSlash = { chatForceSlashPopupNonce += 1 },
                        onRetryLoadSteps = { stepSyncRetryNonce += 1 },
                        onShowRemoteLinkDialog = { showRemoteLinkDialog = true },
                        onSetUserExplicitlyOpenedPairing = { userExplicitlyOpenedPairing = it },
                        onSetLastCloudRelayTargetUrl = { lastCloudRelayTargetUrl = it },
                        onBiometricPrompt = onBiometricPrompt,
                        onRequestNotificationPermission = onRequestNotificationPermission,
                    )
                }

                // Interactive Slide-Over Left Sidebar Drawer Overlay (`UE01B_SIDEBAR_DRAWER`)
                val showDrawerLayer by remember(initialVerifyScene) {
                    derivedStateOf {
                        isDrawerOpen || isDraggingDrawer || drawerProgress.value > 0.001f
                    }
                }

                if (showDrawerLayer) {
                    AppSidebarDrawerLayer(
                        coordinator = coordinator,
                        currentRoute = currentRoute,
                        drawerWidth = drawerWidth,
                        drawerWidthPx = drawerWidthPx,
                        isRtl = isRtl,
                        isDrawerOpen = isDrawerOpen,
                        isDraggingDrawer = isDraggingDrawer,
                        dragDrawerProgressValue = dragDrawerProgressValue,
                        drawerProgress = drawerProgress,
                        scope = scope,
                        onCloseDrawer = { closeDrawer(immediate = it) },
                        onOpenNewConversation = ::openNewConversation,
                        onOpenConversation = ::openConversation,
                        onNavigateTo = { navigateTo(it) },
                        onOpenSearch = {
                            if (currentRoute != AppRoute.NewConversationHome) {
                                navigateTo(AppRoute.NewConversationHome)
                            }
                            homeSearchOpenTriggerNonce += 1
                        },
                    )
                }

                AppToastHost(modifier = Modifier.align(Alignment.BottomCenter))
                ToastHaptics(coordinator)

                if (showRemoteLinkDialog) {
                    AppRemoteLinkScannerDialog(
                        coordinator = coordinator,
                        isNetworkReachable = isDeviceNetworkReachable,
                        haptics = haptics,
                        scope = scope,
                        currentRoute = { currentRoute },
                        setLastCloudRelayTargetUrl = { lastCloudRelayTargetUrl = it },
                        setUserExplicitlyOpenedPairing = { userExplicitlyOpenedPairing = it },
                        onNavigateTo = { navigateTo(it) },
                        onDismiss = { showRemoteLinkDialog = false },
                    )
                }

                PairingLinkDialog(coordinator)
            }
        }
    }
}

/**
 * Whether [AnimatedContent] should wrap a route swap in `fadeIn + scaleIn` (`graphicsLayer`).
 *
 * Disabled while the launch cover hides the swap, and whenever [AppRoute.CloudRelaySignIn] is
 * entering or exiting because attaching an Android `WebView` (`AwDrawFn` hardware functor) inside
 * an animating `alpha < 1` / `scale < 1` offscreen `graphicsLayer` causes black-screen compositing
 * corruption on Android 15/16 (One UI 8 / Chromium WebView).
 */
internal fun shouldAnimateAppRouteTransition(
    initialRoute: AppRoute,
    targetRoute: AppRoute,
    isLaunchCovering: Boolean,
): Boolean = !isLaunchCovering &&
    initialRoute !is AppRoute.CloudRelaySignIn &&
    targetRoute !is AppRoute.CloudRelaySignIn

/**
 * Applies the predictive-back scale & rounded clip ONLY while a back gesture is active.
 * When idle (`progress <= 0.001f`), places children directly without allocating a `RenderNode`
 * `graphicsLayer` ancestor over embedded `AndroidView` surfaces such as `WebView`.
 */
private fun Modifier.predictiveBackLayer(progress: () -> Float): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) {
        val p = progress().coerceIn(0f, 1f)
        if (p > 0.001f) {
            placeable.placeWithLayer(0, 0) {
                val minScale = AntigravityMotion.Navigation.PREDICTIVE_BACK_MIN_SCALE
                val s = 1f - (1f - minScale) * p
                scaleX = s
                scaleY = s
                shape = RoundedCornerShape(AntigravityMotion.Navigation.PredictiveBackCornerRadius * p)
                clip = true
            }
        } else {
            placeable.place(0, 0)
        }
    }
}

private fun configureVerificationOrShowcaseScene(
    coordinator: AntigravityCoreCoordinator,
    initialVerifyScene: EsddVerifySceneCase?,
    initialShowcaseScene: AndroidShowcaseScene?,
) {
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
}

/** The theme, and one clock for the page on the screen, its drawer and its sheets. */
@Composable
private fun AntigravityThemeAndClock(
    standsStill: Boolean,
    darkTheme: Boolean,
    useDynamicColor: Boolean,
    language: AppLanguage,
    openGoogleSignIn: (() -> Unit)?,
    content: @Composable () -> Unit,
) {
    // The pictures have a time of their own and stand still at it, so that `1h` is the same on every one.
    val clock: () -> Long = remember(standsStill) {
        if (standsStill) ({ EsddVerificationFixtures.BASE_NOW_EPOCH_MS }) else System::currentTimeMillis
    }
    ProvidePageNow(clock = clock) {
        AntigravityTheme(darkTheme = darkTheme, useDynamicColor = useDynamicColor, language = language) {
            CompositionLocalProvider(LocalGoogleSignIn provides openGoogleSignIn, content = content)
        }
    }
}
