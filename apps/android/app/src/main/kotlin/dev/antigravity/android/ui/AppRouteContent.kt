package dev.antigravity.android.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.haptics.AntigravityHaptics
import dev.antigravity.android.ui.automations.AutomationDetailScreen
import dev.antigravity.android.ui.automations.AutomationEditScreen
import dev.antigravity.android.ui.automations.AutomationNewScreen
import dev.antigravity.android.ui.automations.AutomationsScreen
import dev.antigravity.android.ui.chat.AddContextSheetScreen
import dev.antigravity.android.ui.chat.CascadeChatScreen
import dev.antigravity.android.ui.chat.ChatReadingPlaceKeeper
import dev.antigravity.android.ui.chat.ConversationActivitySheet
import dev.antigravity.android.ui.chat.ConversationOverviewSheet
import dev.antigravity.android.ui.chat.ModelAndModeSheetScreen
import dev.antigravity.android.ui.chat.PermissionsPresetOverlayScreen
import dev.antigravity.android.ui.chat.SideQuestionSheet
import dev.antigravity.android.ui.chat.SlashMenuOverlayScreen
import dev.antigravity.android.ui.chat.StructuredQuestionScreen
import dev.antigravity.android.ui.chat.SwarmBoardSheet
import dev.antigravity.android.ui.home.AgentsHomeScreen
import dev.antigravity.android.ui.home.ConversationContextSheetScreen
import dev.antigravity.android.ui.home.DisplayOptionsOverlayScreen
import dev.antigravity.android.ui.liveprogress.AndroidLiveUpdatesSpecGallery
import dev.antigravity.android.ui.liveprogress.defaultLiveProgressSpecSnapshot
import dev.antigravity.android.ui.pairing.CloudRelaySignInScreen
import dev.antigravity.android.ui.pairing.SettingsAndCustomizationsScreen
import dev.antigravity.android.ui.pairing.WelcomeAndPairingScreen
import dev.antigravity.android.ui.projects.CreateProjectScreen
import dev.antigravity.android.ui.projects.ProjectRulesAndSkillsScreen
import dev.antigravity.android.ui.review.ImplementationPlanReviewScreen
import dev.antigravity.android.ui.review.RichArtifactViewerSheet
import dev.antigravity.android.ui.review.SingleFileDiffSheet
import dev.antigravity.android.ui.review.TurnDiffReviewScreen
import dev.antigravity.android.ui.showcase.TopBarShowcase
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.connectingComputerName
import dev.antigravity.shared.domain.signInComputerName
import dev.antigravity.shared.model.ArtifactSnapshot
import dev.antigravity.shared.model.MentionContextEngine
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.protocol.SapisidHashGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@Composable
internal fun AppRouteContent(
    route: AppRoute,
    currentRoute: AppRoute,
    coordinator: AntigravityCoreCoordinator,
    initialShowcaseScene: AndroidShowcaseScene?,
    startsWithSidebarOpen: Boolean,
    isPairedOrVerifyMode: Boolean,
    chatOriginRoute: AppRoute,
    pageBehindSignIn: AppRoute?,
    lastCloudRelayTargetUrl: String?,
    homeSearchOpenTriggerNonce: Int,
    activeChatOverlay: ChatOverlaySheet,
    chatMentionTriggerNonce: Int,
    chatSlashTriggerNonce: Int,
    chatForceSlashPopupNonce: Int,
    previewFileDiffTarget: Pair<String, Int?>?,
    previewArtifactSnapshot: ArtifactSnapshot?,
    chatReadingPlaceKeeper: ChatReadingPlaceKeeper,
    automationForms: SaveableStateHolder,
    haptics: AntigravityHaptics,
    scope: CoroutineScope,
    onDismissKeyboard: () -> Unit,
    onOpenDrawer: () -> Unit,
    onReturnToSidebarDrawer: () -> Unit,
    onOpenConversation: (String) -> Unit,
    onReturnToChat: (OpenedInChat) -> Unit,
    onLeaveAutomationEdit: (AppRoute.AutomationEdit) -> Unit,
    onNavigateTo: (AppRoute) -> Unit,
    onNavigateBack: () -> Unit,
    onOpenReSignIn: () -> Unit,
    onSetActiveChatOverlay: (ChatOverlaySheet) -> Unit,
    onSetPreviewFileDiffTarget: (Pair<String, Int?>?) -> Unit,
    onSetPreviewArtifactSnapshot: (ArtifactSnapshot?) -> Unit,
    onTriggerChatMention: () -> Unit,
    onTriggerChatSlash: () -> Unit,
    onTriggerChatForceSlash: () -> Unit,
    onRetryLoadSteps: () -> Unit,
    onShowRemoteLinkDialog: () -> Unit,
    onSetUserExplicitlyOpenedPairing: (Boolean) -> Unit,
    onSetLastCloudRelayTargetUrl: (String) -> Unit,
    onBiometricPrompt: (title: String, onSuccess: () -> Unit) -> Unit,
    onRequestNotificationPermission: (forceFromUserToggle: Boolean) -> Unit,
) {
    when (route) {
        AppRoute.NewConversationHome,
        AppRoute.ModelAndMode,
        AppRoute.AddContext,
        is AppRoute.PermissionsPreset,
        is AppRoute.SlashMenu,
        -> HomeRouteContent(
            coordinator = coordinator,
            currentRoute = currentRoute,
            initialShowcaseScene = initialShowcaseScene,
            startsWithSidebarOpen = startsWithSidebarOpen,
            homeSearchOpenTriggerNonce = homeSearchOpenTriggerNonce,
            scope = scope,
            onOpenDrawer = onOpenDrawer,
            onOpenConversation = onOpenConversation,
            onNavigateTo = onNavigateTo,
            onOpenReSignIn = onOpenReSignIn,
            onSetUserExplicitlyOpenedPairing = onSetUserExplicitlyOpenedPairing,
        )

        is AppRoute.CascadeChat -> CascadeChatRouteContent(
            route = route,
            coordinator = coordinator,
            chatOriginRoute = chatOriginRoute,
            activeChatOverlay = activeChatOverlay,
            chatMentionTriggerNonce = chatMentionTriggerNonce,
            chatSlashTriggerNonce = chatSlashTriggerNonce,
            chatForceSlashPopupNonce = chatForceSlashPopupNonce,
            previewFileDiffTarget = previewFileDiffTarget,
            previewArtifactSnapshot = previewArtifactSnapshot,
            chatReadingPlaceKeeper = chatReadingPlaceKeeper,
            scope = scope,
            onDismissKeyboard = onDismissKeyboard,
            onNavigateBack = onNavigateBack,
            onNavigateTo = onNavigateTo,
            onOpenConversation = onOpenConversation,
            onSetActiveChatOverlay = onSetActiveChatOverlay,
            onSetPreviewFileDiffTarget = onSetPreviewFileDiffTarget,
            onSetPreviewArtifactSnapshot = onSetPreviewArtifactSnapshot,
            onTriggerChatMention = onTriggerChatMention,
            onTriggerChatSlash = onTriggerChatSlash,
            onTriggerChatForceSlash = onTriggerChatForceSlash,
            onRetryLoadSteps = onRetryLoadSteps,
            onBiometricPrompt = onBiometricPrompt,
        )

        is AppRoute.Automations,
        is AppRoute.AutomationDetail,
        is AppRoute.AutomationEdit,
        AppRoute.AutomationNew,
        -> AutomationsRouteContent(
            route = route,
            coordinator = coordinator,
            automationForms = automationForms,
            scope = scope,
            onOpenDrawer = onOpenDrawer,
            onNavigateTo = onNavigateTo,
            onNavigateBack = onNavigateBack,
            onOpenConversation = onOpenConversation,
            onReturnToChat = onReturnToChat,
            onLeaveAutomationEdit = onLeaveAutomationEdit,
            onOpenReSignIn = onOpenReSignIn,
        )

        AppRoute.Pairing -> PairingRouteContent(
            coordinator = coordinator,
            initialShowcaseScene = initialShowcaseScene,
            lastCloudRelayTargetUrl = lastCloudRelayTargetUrl,
            haptics = haptics,
            scope = scope,
            currentRoute = { currentRoute },
            onShowRemoteLinkDialog = onShowRemoteLinkDialog,
            onSetLastCloudRelayTargetUrl = onSetLastCloudRelayTargetUrl,
            onSetUserExplicitlyOpenedPairing = onSetUserExplicitlyOpenedPairing,
            onNavigateTo = onNavigateTo,
        )

        is AppRoute.CloudRelaySignIn -> CloudRelaySignInRouteContent(
            route = route,
            coordinator = coordinator,
            isPairedOrVerifyMode = isPairedOrVerifyMode,
            pageBehindSignIn = pageBehindSignIn,
            haptics = haptics,
            scope = scope,
            currentRoute = { currentRoute },
            onSetLastCloudRelayTargetUrl = onSetLastCloudRelayTargetUrl,
            onSetUserExplicitlyOpenedPairing = onSetUserExplicitlyOpenedPairing,
            onNavigateTo = onNavigateTo,
        )

        else -> SecondaryRouteContent(
            route = route,
            coordinator = coordinator,
            isPairedOrVerifyMode = isPairedOrVerifyMode,
            scope = scope,
            onReturnToSidebarDrawer = onReturnToSidebarDrawer,
            onNavigateTo = onNavigateTo,
            onNavigateBack = onNavigateBack,
            onShowRemoteLinkDialog = onShowRemoteLinkDialog,
            onSetUserExplicitlyOpenedPairing = onSetUserExplicitlyOpenedPairing,
            onRequestNotificationPermission = onRequestNotificationPermission,
            onOpenReSignIn = onOpenReSignIn,
        )
    }
}

@Composable
private fun HomeRouteContent(
    coordinator: AntigravityCoreCoordinator,
    currentRoute: AppRoute,
    initialShowcaseScene: AndroidShowcaseScene?,
    startsWithSidebarOpen: Boolean,
    homeSearchOpenTriggerNonce: Int,
    scope: CoroutineScope,
    onOpenDrawer: () -> Unit,
    onOpenConversation: (String) -> Unit,
    onNavigateTo: (AppRoute) -> Unit,
    onOpenReSignIn: () -> Unit,
    onSetUserExplicitlyOpenedPairing: (Boolean) -> Unit,
) {
    AgentsHomeScreen(
        coordinator = coordinator,
        onOpenSidebar = onOpenDrawer,
        onOpenConversation = onOpenConversation,
        onOpenAddContext = { onNavigateTo(AppRoute.AddContext) },
        onOpenModelPicker = { onNavigateTo(AppRoute.ModelAndMode) },
        onOpenPermissionsPreset = { isRemote ->
            onNavigateTo(AppRoute.PermissionsPreset(isRemote = isRemote))
        },
        onOpenSlashMenu = { onNavigateTo(AppRoute.SlashMenu(includeSideQuestionPreview = false)) },
        onOpenCustomizations = {
            onNavigateTo(
                AppRoute.RulesAndSkills(
                    projectName = "",
                    isGlobalCustomizations = true,
                ),
            )
        },
        onOpenSettings = { onNavigateTo(AppRoute.Settings) },
        onOpenReSignIn = onOpenReSignIn,
        onExitDemoMode = {
            scope.launch {
                runCatching { coordinator.exitInteractiveDemoMode() }
                onNavigateTo(AppRoute.Pairing)
                onSetUserExplicitlyOpenedPairing(true)
            }
        },
        showNeedsApprovalBanner = !startsWithSidebarOpen,
        initialSearchOpen = initialShowcaseScene == AndroidShowcaseScene.GLOBAL_SEARCH,
        searchOpenTriggerNonce = homeSearchOpenTriggerNonce,
        sendScope = scope,
        composerDraftOverride = if (currentRoute is AppRoute.SlashMenu) "/" else null,
        highlightAddContextButton = currentRoute == AppRoute.AddContext,
    )
    if (initialShowcaseScene?.isPickSheet == true) {
        PickSheetShowcase(initialShowcaseScene, coordinator)
    }
    if (currentRoute.opensOverHome) {
        HomeRouteOverlay(
            overHome = currentRoute,
            coordinator = coordinator,
            initialShowcaseScene = initialShowcaseScene,
            scope = scope,
            onNavigateTo = onNavigateTo,
        )
    }
}

@Composable
private fun HomeRouteOverlay(
    overHome: AppRoute,
    coordinator: AntigravityCoreCoordinator,
    initialShowcaseScene: AndroidShowcaseScene?,
    scope: CoroutineScope,
    onNavigateTo: (AppRoute) -> Unit,
) {
    when (overHome) {
        AppRoute.ModelAndMode -> ModelAndModeSheetScreen(
            coordinator = coordinator,
            onDismiss = { onNavigateTo(AppRoute.NewConversationHome) },
            initialShowUsagePage = initialShowcaseScene == AndroidShowcaseScene.MODEL_USAGE,
        )

        is AppRoute.PermissionsPreset -> PermissionsPresetOverlayScreen(
            coordinator = coordinator,
            onDismiss = { onNavigateTo(AppRoute.NewConversationHome) },
            onOpenSettings = { onNavigateTo(AppRoute.Settings) },
            isRemote = overHome.isRemote,
            isGlobalSettings = true,
            actionScope = scope,
        )

        AppRoute.AddContext -> {
            val wsState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
            val selectedHomeProject = wsState.projects.firstOrNull { it.id == wsState.selectedProjectId }
            AddContextSheetScreen(
                coordinator = coordinator,
                onDismiss = { onNavigateTo(AppRoute.NewConversationHome) },
                isCloudSessionOverride = selectedHomeProject?.runtime == ProjectRuntimeTarget.CLOUD,
                isNewConversationContext = true,
                onOpenDriveSetup = {
                    onNavigateTo(
                        AppRoute.RulesAndSkills(
                            projectName = "",
                            isGlobalCustomizations = true,
                        ),
                    )
                },
                onOpenSettings = { onNavigateTo(AppRoute.Settings) },
                actionScope = scope,
            )
        }

        is AppRoute.SlashMenu -> SlashMenuOverlayScreen(
            coordinator = coordinator,
            onSelectCommand = { cmd ->
                coordinator.chatStore.setDraftInputText("$cmd ")
                coordinator.chatStore.setHomeDraftInputText("$cmd ")
                onNavigateTo(AppRoute.NewConversationHome)
            },
            onDismiss = { onNavigateTo(AppRoute.NewConversationHome) },
            includeSideQuestionPreview = overHome.includeSideQuestionPreview,
            isNewConversation = true,
        )

        else -> Unit
    }
}

@Composable
private fun CascadeChatRouteContent(
    route: AppRoute.CascadeChat,
    coordinator: AntigravityCoreCoordinator,
    chatOriginRoute: AppRoute,
    activeChatOverlay: ChatOverlaySheet,
    chatMentionTriggerNonce: Int,
    chatSlashTriggerNonce: Int,
    chatForceSlashPopupNonce: Int,
    previewFileDiffTarget: Pair<String, Int?>?,
    previewArtifactSnapshot: ArtifactSnapshot?,
    chatReadingPlaceKeeper: ChatReadingPlaceKeeper,
    scope: CoroutineScope,
    onDismissKeyboard: () -> Unit,
    onNavigateBack: () -> Unit,
    onNavigateTo: (AppRoute) -> Unit,
    onOpenConversation: (String) -> Unit,
    onSetActiveChatOverlay: (ChatOverlaySheet) -> Unit,
    onSetPreviewFileDiffTarget: (Pair<String, Int?>?) -> Unit,
    onSetPreviewArtifactSnapshot: (ArtifactSnapshot?) -> Unit,
    onTriggerChatMention: () -> Unit,
    onTriggerChatSlash: () -> Unit,
    onTriggerChatForceSlash: () -> Unit,
    onRetryLoadSteps: () -> Unit,
    onBiometricPrompt: (title: String, onSuccess: () -> Unit) -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        CascadeChatScreen(
            coordinator = coordinator,
            readingPlaceKeeper = chatReadingPlaceKeeper,
            onBack = onNavigateBack,
            onOpenDiffReview = { onNavigateTo(AppRoute.TurnDiffReview) },
            onOpenPlanReview = { onNavigateTo(AppRoute.PlanReview) },
            onOpenFileDiff = { path, stepIndex ->
                onDismissKeyboard()
                onSetPreviewFileDiffTarget(path to stepIndex)
            },
            onOpenAddContext = {
                onDismissKeyboard()
                onSetActiveChatOverlay(ChatOverlaySheet.ADD_CONTEXT)
            },
            onOpenModelAndMode = {
                onDismissKeyboard()
                onSetActiveChatOverlay(ChatOverlaySheet.MODEL_AND_MODE)
            },
            onOpenPermissionsPreset = {
                onDismissKeyboard()
                onSetActiveChatOverlay(ChatOverlaySheet.PERMISSIONS_PRESET)
            },
            onOpenOverview = {
                onDismissKeyboard()
                onSetActiveChatOverlay(ChatOverlaySheet.OVERVIEW)
            },
            onOpenArtifact = { artifact ->
                onDismissKeyboard()
                onSetPreviewArtifactSnapshot(artifact)
            },
            onOpenSideQuestion = {
                onDismissKeyboard()
                onSetActiveChatOverlay(ChatOverlaySheet.SIDE_QUESTION)
            },
            onOpenSwarmBoard = {
                onDismissKeyboard()
                onSetActiveChatOverlay(ChatOverlaySheet.SWARM_BOARD)
            },
            onOpenActivityCenter = {
                onDismissKeyboard()
                onSetActiveChatOverlay(ChatOverlaySheet.ACTIVITY_CENTER)
            },
            onOpenCustomizations = {
                onDismissKeyboard()
                onSetActiveChatOverlay(ChatOverlaySheet.NONE)
                onNavigateTo(
                    AppRoute.RulesAndSkills(
                        projectName = "",
                        isGlobalCustomizations = true,
                    ),
                )
            },
            onOpenConversation = onOpenConversation,
            onOpenAutomation = { automation ->
                val chat = OpenedInChat(coordinator.chatState.value.activeCascadeId, chatOriginRoute)
                val computer = automation.originInstanceUuid.orEmpty()
                coordinator.workspaceStore.selectAutomation(automation.id)
                onNavigateTo(AppRoute.AutomationDetail(automation.id, computer, chat))
            },
            onEditAutomation = { automation ->
                val chat = OpenedInChat(coordinator.chatState.value.activeCascadeId, chatOriginRoute)
                val computer = automation.originInstanceUuid.orEmpty()
                coordinator.workspaceStore.selectAutomation(automation.id)
                onNavigateTo(AppRoute.AutomationEdit(automation.id, computer, chat, isOverDetail = false))
            },
            mentionTriggerNonce = chatMentionTriggerNonce,
            slashTriggerNonce = chatSlashTriggerNonce,
            forceSlashPopupNonce = chatForceSlashPopupNonce,
            onBiometricPrompt = onBiometricPrompt,
            onRetryLoadSteps = onRetryLoadSteps,
            sendScope = scope,
        )

        if (activeChatOverlay != ChatOverlaySheet.NONE) {
            ChatOverlayContent(
                cascadeId = route.cascadeId,
                activeChatOverlay = activeChatOverlay,
                coordinator = coordinator,
                scope = scope,
                onDismissKeyboard = onDismissKeyboard,
                onDismissOverlay = { onSetActiveChatOverlay(ChatOverlaySheet.NONE) },
                onNavigateTo = onNavigateTo,
                onOpenConversation = onOpenConversation,
                onSetPreviewFileDiffTarget = onSetPreviewFileDiffTarget,
                onSetPreviewArtifactSnapshot = onSetPreviewArtifactSnapshot,
                onTriggerChatMention = onTriggerChatMention,
                onTriggerChatSlash = onTriggerChatSlash,
                onTriggerChatForceSlash = onTriggerChatForceSlash,
            )
        }

        if (previewFileDiffTarget != null || previewArtifactSnapshot != null) {
            ChatPreviewSheets(
                coordinator = coordinator,
                previewFileDiffTarget = previewFileDiffTarget,
                previewArtifactSnapshot = previewArtifactSnapshot,
                onDismissFileDiff = { onSetPreviewFileDiffTarget(null) },
                onDismissArtifact = { onSetPreviewArtifactSnapshot(null) },
                onOpenFullReview = {
                    onSetPreviewFileDiffTarget(null)
                    coordinator.clearTurnDiffReviewScope()
                    onNavigateTo(AppRoute.TurnDiffReview)
                },
            )
        }
    }
}

@Composable
private fun ChatOverlayContent(
    cascadeId: String,
    activeChatOverlay: ChatOverlaySheet,
    coordinator: AntigravityCoreCoordinator,
    scope: CoroutineScope,
    onDismissKeyboard: () -> Unit,
    onDismissOverlay: () -> Unit,
    onNavigateTo: (AppRoute) -> Unit,
    onOpenConversation: (String) -> Unit,
    onSetPreviewFileDiffTarget: (Pair<String, Int?>?) -> Unit,
    onSetPreviewArtifactSnapshot: (ArtifactSnapshot?) -> Unit,
    onTriggerChatMention: () -> Unit,
    onTriggerChatSlash: () -> Unit,
    onTriggerChatForceSlash: () -> Unit,
) {
    when (activeChatOverlay) {
        ChatOverlaySheet.NONE -> Unit
        ChatOverlaySheet.ADD_CONTEXT -> {
            val summary = remember(coordinator, cascadeId) { coordinator.routingSummary(cascadeId) }
            val chatIsCloud = coordinator.isSummaryCloudRuntime(cascadeId, summary)
            AddContextSheetScreen(
                coordinator = coordinator,
                onDismiss = onDismissOverlay,
                isCloudSessionOverride = chatIsCloud,
                isNewConversationContext = false,
                workspaceUriOverride = summary?.workspaceUri,
                instanceUuidOverride = summary?.originInstanceUuid,
                onTriggerMentions = { token ->
                    val base = coordinator.chatState.value.draft
                    val snap = base.toInlineTextSnapshot()
                    val needsSpace = snap.text.isNotEmpty() && !snap.text.last().isWhitespace()
                    val res = dev.antigravity.shared.model.ComposerDraft.insertingTextInInlineText(
                        snap,
                        snap.text.length,
                        (if (needsSpace) " " else "") + token,
                    )
                    coordinator.chatStore.setDraft(res.draft)
                    onTriggerChatMention()
                },
                onTriggerActions = {
                    val base = coordinator.chatState.value.draft
                    val snap = base.toInlineTextSnapshot()
                    val needsSpace = snap.text.isNotEmpty() && !snap.text.last().isWhitespace()
                    val res = dev.antigravity.shared.model.ComposerDraft.insertingTextInInlineText(
                        snap,
                        snap.text.length,
                        if (needsSpace) " /" else "/",
                    )
                    coordinator.chatStore.setDraft(res.draft)
                    onTriggerChatSlash()
                },
                onActivateBrowserWorkflow = {
                    val ref = dev.antigravity.shared.model.ComposerNameRef.fromCommandToken(
                        "/browser",
                        coordinator.knownCommands(),
                    ) ?: dev.antigravity.shared.model.ComposerNameRef(
                        kind = dev.antigravity.shared.model.PromptCapsuleKind.SLASH_COMMAND,
                        label = "/browser",
                        address = "browser",
                        scopeKind = dev.antigravity.shared.model.ContextScopeKind.SLASH_COMMAND,
                    )
                    val base = coordinator.chatState.value.draft
                    val res = dev.antigravity.shared.model.ComposerDraft.insertingFromSheetInInlineText(
                        base.toInlineTextSnapshot(),
                        null,
                        false,
                        ref,
                    )
                    coordinator.chatStore.setDraft(res.draft)
                },
                onOpenDriveSetup = {
                    onDismissKeyboard()
                    onNavigateTo(
                        AppRoute.RulesAndSkills(
                            projectName = "",
                            isGlobalCustomizations = true,
                        ),
                    )
                },
                onOpenSettings = { onNavigateTo(AppRoute.Settings) },
                actionScope = scope,
            )
        }

        ChatOverlaySheet.MODEL_AND_MODE -> {
            ModelAndModeSheetScreen(
                coordinator = coordinator,
                onDismiss = onDismissOverlay,
                conversationCascadeId = cascadeId,
            )
        }

        ChatOverlaySheet.PERMISSIONS_PRESET -> {
            val summary = remember(coordinator, cascadeId) { coordinator.routingSummary(cascadeId) }
            PermissionsPresetOverlayScreen(
                coordinator = coordinator,
                onDismiss = onDismissOverlay,
                onOpenSettings = { onNavigateTo(AppRoute.Settings) },
                isRemote = coordinator.isSummaryCloudRuntime(cascadeId, summary),
                isGlobalSettings = false,
                cascadeId = cascadeId,
                actionScope = scope,
            )
        }

        ChatOverlaySheet.SLASH_MENU -> {
            val summary = remember(coordinator, cascadeId) { coordinator.routingSummary(cascadeId) }
            val isCloud = coordinator.isSummaryCloudRuntime(cascadeId, summary)
            SlashMenuOverlayScreen(
                coordinator = coordinator,
                onSelectCommand = { cmd ->
                    coordinator.chatStore.setDraftInputText("$cmd ")
                    onDismissOverlay()
                },
                onDismiss = onDismissOverlay,
                includeSideQuestionPreview = isCloud,
            )
        }

        ChatOverlaySheet.OVERVIEW -> {
            ConversationOverviewSheet(
                coordinator = coordinator,
                onDismiss = onDismissOverlay,
                onOpenDiffReview = {
                    coordinator.clearTurnDiffReviewScope()
                    onNavigateTo(AppRoute.TurnDiffReview)
                },
                onOpenFileDiff = { path -> onSetPreviewFileDiffTarget(path to null) },
                onOpenArtifact = { artifact -> onSetPreviewArtifactSnapshot(artifact) },
            )
        }

        ChatOverlaySheet.SIDE_QUESTION -> {
            SideQuestionSheet(
                coordinator = coordinator,
                onDismiss = onDismissOverlay,
            )
        }

        ChatOverlaySheet.SWARM_BOARD -> {
            SwarmBoardSheet(
                coordinator = coordinator,
                onDismiss = onDismissOverlay,
                onOpenConversation = { targetCid ->
                    onDismissOverlay()
                    onOpenConversation(targetCid)
                },
            )
        }

        ChatOverlaySheet.ACTIVITY_CENTER -> {
            ConversationActivitySheet(
                coordinator = coordinator,
                onDismiss = onDismissOverlay,
                onOpenConversation = { targetCid ->
                    onDismissOverlay()
                    onOpenConversation(targetCid)
                },
            )
        }
    }
}

@Composable
private fun ChatPreviewSheets(
    coordinator: AntigravityCoreCoordinator,
    previewFileDiffTarget: Pair<String, Int?>?,
    previewArtifactSnapshot: ArtifactSnapshot?,
    onDismissFileDiff: () -> Unit,
    onDismissArtifact: () -> Unit,
    onOpenFullReview: () -> Unit,
) {
    previewFileDiffTarget?.let { (targetPath, targetStepIndex) ->
        SingleFileDiffSheet(
            coordinator = coordinator,
            filePath = targetPath,
            stepIndex = targetStepIndex,
            onDismiss = onDismissFileDiff,
            onOpenFullReview = onOpenFullReview,
        )
    }

    previewArtifactSnapshot?.let { artifact ->
        RichArtifactViewerSheet(
            coordinator = coordinator,
            artifact = artifact,
            onDismiss = onDismissArtifact,
        )
    }
}

@Composable
private fun AutomationsRouteContent(
    route: AppRoute,
    coordinator: AntigravityCoreCoordinator,
    automationForms: SaveableStateHolder,
    scope: CoroutineScope,
    onOpenDrawer: () -> Unit,
    onNavigateTo: (AppRoute) -> Unit,
    onNavigateBack: () -> Unit,
    onOpenConversation: (String) -> Unit,
    onReturnToChat: (OpenedInChat) -> Unit,
    onLeaveAutomationEdit: (AppRoute.AutomationEdit) -> Unit,
    onOpenReSignIn: () -> Unit,
) {
    when (route) {
        is AppRoute.Automations -> AutomationsScreen(
            coordinator = coordinator,
            onOpenSidebar = onOpenDrawer,
            onOpenAutomationDetail = { automation ->
                coordinator.workspaceStore.selectAutomation(automation.id)
                onNavigateTo(AppRoute.AutomationDetail(automation.id, automation.originInstanceUuid.orEmpty()))
            },
            onNewAutomation = { onNavigateTo(AppRoute.AutomationNew) },
            onCreateWithPrompt = { seed ->
                coordinator.openAutomationPromptDraft(prompt = seed)
                onNavigateTo(AppRoute.CascadeChat(""))
            },
            initialExpandedMenuAutomationId = route.expandedMenuId,
        )

        is AppRoute.AutomationDetail -> AutomationDetailScreen(
            coordinator = coordinator,
            automationId = route.automationId,
            originInstanceUuid = route.originInstanceUuid,
            onBack = onNavigateBack,
            onEdit = { aid ->
                onNavigateTo(AppRoute.AutomationEdit(aid, route.originInstanceUuid, route.openedInChat))
            },
            onOpenConversation = onOpenConversation,
            deleteScope = scope,
        )

        is AppRoute.AutomationEdit -> automationForms.SaveableStateProvider(route.toString()) {
            AutomationEditScreen(
                coordinator = coordinator,
                automationId = route.automationId,
                originInstanceUuid = route.originInstanceUuid,
                onDismiss = { onLeaveAutomationEdit(route) },
                onDeleted = { route.chatBehind?.let(onReturnToChat) ?: onNavigateTo(AppRoute.Automations()) },
                onRequestSignIn = onOpenReSignIn,
                saveScope = scope,
            )
        }

        AppRoute.AutomationNew -> automationForms.SaveableStateProvider(route.toString()) {
            AutomationNewScreen(
                coordinator = coordinator,
                onDismiss = { onNavigateTo(AppRoute.Automations()) },
                onCreated = { onNavigateTo(AppRoute.Automations()) },
                onRequestSignIn = onOpenReSignIn,
                saveScope = scope,
            )
        }

        else -> Unit
    }
}

@Composable
private fun PairingRouteContent(
    coordinator: AntigravityCoreCoordinator,
    initialShowcaseScene: AndroidShowcaseScene?,
    lastCloudRelayTargetUrl: String?,
    haptics: AntigravityHaptics,
    scope: CoroutineScope,
    currentRoute: () -> AppRoute,
    onShowRemoteLinkDialog: () -> Unit,
    onSetLastCloudRelayTargetUrl: (String) -> Unit,
    onSetUserExplicitlyOpenedPairing: (Boolean) -> Unit,
    onNavigateTo: (AppRoute) -> Unit,
) {
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val isWelcomeSessionExpired = connectionState.requiresCloudSignIn
    val retryTargetUrl = lastCloudRelayTargetUrl
        ?.takeIf { it.isNotBlank() }
        ?: connectionState.activeHost?.endpointUrl?.takeIf { it.startsWith("https://") }
    val canDirectRetry = (!connectionState.errorText.isNullOrBlank() || isWelcomeSessionExpired) &&
        !retryTargetUrl.isNullOrBlank()
    WelcomeAndPairingScreen(
        onScanQr = onShowRemoteLinkDialog,
        onCloudRelaySignIn = {
            val relayUrl = retryTargetUrl ?: SapisidHashGenerator.DEFAULT_ORIGIN
            onSetLastCloudRelayTargetUrl(relayUrl)
            onNavigateTo(AppRoute.CloudRelaySignIn(relayUrl))
        },
        onOpenSettings = { onNavigateTo(AppRoute.Settings) },
        onContinueDemo = {
            coordinator.enterInteractiveDemoMode()
            onSetUserExplicitlyOpenedPairing(false)
            onNavigateTo(AppRoute.NewConversationHome)
        },
        isConnecting = connectionState.isConnecting,
        errorText = connectionState.errorText,
        isDeviceNetworkReachable = connectionState.isDeviceNetworkReachable,
        isSessionExpired = isWelcomeSessionExpired,
        onCancelConnecting = { coordinator.cancelPendingConnectionAttempt() },
        onRetryConnection = if (canDirectRetry) {
            {
                scope.launch {
                    retryCloudRelayConnection(
                        coordinator = coordinator,
                        targetStr = retryTargetUrl!!,
                        haptics = haptics,
                        currentRoute = currentRoute,
                        setUserExplicitlyOpenedPairing = onSetUserExplicitlyOpenedPairing,
                        navigateTo = onNavigateTo,
                    )
                }
            }
        } else {
            null
        },
        initialShowConnectSheet = initialShowcaseScene == AndroidShowcaseScene.CONNECT_HOST,
        hostName = connectionState.connectingComputerName,
    )
}

@Composable
private fun CloudRelaySignInRouteContent(
    route: AppRoute.CloudRelaySignIn,
    coordinator: AntigravityCoreCoordinator,
    isPairedOrVerifyMode: Boolean,
    pageBehindSignIn: AppRoute?,
    haptics: AntigravityHaptics,
    scope: CoroutineScope,
    currentRoute: () -> AppRoute,
    onSetLastCloudRelayTargetUrl: (String) -> Unit,
    onSetUserExplicitlyOpenedPairing: (Boolean) -> Unit,
    onNavigateTo: (AppRoute) -> Unit,
) {
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    CloudRelaySignInScreen(
        targetRelayUrl = route.targetRelayUrl,
        hostName = connectionState.signInComputerName(route.targetRelayUrl),
        onAuthenticated = { captured ->
            scope.launch {
                handleCloudRelayAuthenticated(
                    coordinator = coordinator,
                    routeTargetRelayUrl = route.targetRelayUrl,
                    captured = captured,
                    haptics = haptics,
                    pageBehindSignIn = pageBehindSignIn,
                    currentRoute = currentRoute,
                    setLastCloudRelayTargetUrl = onSetLastCloudRelayTargetUrl,
                    setUserExplicitlyOpenedPairing = onSetUserExplicitlyOpenedPairing,
                    navigateTo = onNavigateTo,
                )
            }
        },
        onCancel = {
            if (isPairedOrVerifyMode) {
                onNavigateTo(pageBehindSignIn ?: AppRoute.NewConversationHome)
            } else {
                onNavigateTo(AppRoute.Pairing)
            }
        },
    )
}

@Composable
private fun SecondaryRouteContent(
    route: AppRoute,
    coordinator: AntigravityCoreCoordinator,
    isPairedOrVerifyMode: Boolean,
    scope: CoroutineScope,
    onReturnToSidebarDrawer: () -> Unit,
    onNavigateTo: (AppRoute) -> Unit,
    onNavigateBack: () -> Unit,
    onShowRemoteLinkDialog: () -> Unit,
    onSetUserExplicitlyOpenedPairing: (Boolean) -> Unit,
    onRequestNotificationPermission: (forceFromUserToggle: Boolean) -> Unit,
    onOpenReSignIn: () -> Unit,
) {
    when (route) {
        is AppRoute.DisplayOptions -> DisplayOptionsOverlayScreen(
            coordinator = coordinator,
            onDismiss = onReturnToSidebarDrawer,
            initialSortMenuExpanded = route.expandSortMenu,
        )

        is AppRoute.ContextMenu -> ConversationContextSheetScreen(
            coordinator = coordinator,
            targetCascadeId = route.cascadeId,
            onDismiss = onReturnToSidebarDrawer,
        )

        AppRoute.CreateProject -> CreateProjectScreen(
            coordinator = coordinator,
            onDismiss = onReturnToSidebarDrawer,
            onCreated = onReturnToSidebarDrawer,
        )

        AppRoute.StructuredQuestion -> StructuredQuestionScreen(
            coordinator = coordinator,
            onBack = onNavigateBack,
            sendScope = scope,
        )

        AppRoute.PlanReview -> ImplementationPlanReviewScreen(
            coordinator = coordinator,
            onBack = onNavigateBack,
            onProceed = onNavigateBack,
            sendScope = scope,
        )

        AppRoute.TurnDiffReview -> TurnDiffReviewScreen(
            coordinator = coordinator,
            onBack = onNavigateBack,
        )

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

        AppRoute.TopBarShowcase -> TopBarShowcase()

        is AppRoute.RulesAndSkills -> ProjectRulesAndSkillsScreen(
            coordinator = coordinator,
            projectName = route.projectName,
            workspaceUri = route.workspaceUri,
            originInstanceUuid = route.originInstanceUuid,
            isCloudProject = route.isCloudProject,
            isGlobalCustomizations = route.isGlobalCustomizations,
            onBack = onNavigateBack,
        )

        AppRoute.Settings -> SettingsAndCustomizationsScreen(
            coordinator = coordinator,
            onOpenPairing = {
                onSetUserExplicitlyOpenedPairing(isPairedOrVerifyMode)
                onNavigateTo(AppRoute.Pairing)
            },
            onScanNewQr = onShowRemoteLinkDialog,
            onExitDemoMode = {
                scope.launch {
                    runCatching { coordinator.exitInteractiveDemoMode() }
                    onSetUserExplicitlyOpenedPairing(false)
                    onNavigateTo(AppRoute.Pairing)
                }
            },
            onBack = onNavigateBack,
            onRequestNotificationPermission = { onRequestNotificationPermission(true) },
            onSignInToGoogle = onOpenReSignIn,
        )

        else -> Unit
    }
}
