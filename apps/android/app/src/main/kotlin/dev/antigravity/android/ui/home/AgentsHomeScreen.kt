package dev.antigravity.android.ui.home

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityPullToRefreshIndicator
import dev.antigravity.android.core.ui.components.ComposedOnItsOwn
import dev.antigravity.android.core.ui.components.KeyboardFriendlyBox
import dev.antigravity.android.core.ui.components.LocalPocketIonToast
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonBrandTile
import dev.antigravity.android.core.ui.components.PocketIonComposerChrome
import dev.antigravity.android.core.ui.components.PocketIonDoneCheckMorph
import dev.antigravity.android.core.ui.components.PocketIonHostMark
import dev.antigravity.android.core.ui.components.PocketIonHostPill
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonRowRhythm
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonSkeletonListCard
import dev.antigravity.android.core.ui.components.PocketIonStateCard
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.PocketIonTopAppBar
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.components.PocketIonWaitingRoom
import dev.antigravity.android.core.ui.components.PocketIonWayOut
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.isLargeText
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.components.TimedLine
import dev.antigravity.android.core.ui.components.antigravityDismissKeyboardOnTap
import dev.antigravity.android.core.ui.components.rememberIsScreenReaderOn
import dev.antigravity.android.core.ui.components.rememberPocketIonLoadingState
import dev.antigravity.android.core.ui.components.toastGround
import dev.antigravity.android.core.ui.haptics.ended
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.AntigravityExtendedColors
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.antigravityColors
import dev.antigravity.android.core.ui.theme.isAccessibilityTextSize
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.chat.AddContextSheetScreen
import dev.antigravity.android.ui.chat.COMPOSER_MAX_LINES
import dev.antigravity.android.ui.chat.ChatGlyphs
import dev.antigravity.android.ui.chat.ComposerActionSlot
import dev.antigravity.android.ui.chat.ComposerActionState
import dev.antigravity.android.ui.chat.ComposerAttachmentsStrip
import dev.antigravity.android.ui.chat.ComposerFieldFrame
import dev.antigravity.android.ui.chat.ComposerInlineTextField
import dev.antigravity.android.ui.chat.ComposerLeadingSlot
import dev.antigravity.android.ui.chat.ComposerModelLine
import dev.antigravity.android.ui.chat.ComposerProjectMark
import dev.antigravity.android.ui.chat.ComposerRowMiddle
import dev.antigravity.android.ui.chat.ComposerTargetPill
import dev.antigravity.android.ui.chat.ComposerTextArea
import dev.antigravity.android.ui.chat.LocalKnownCommands
import dev.antigravity.android.ui.chat.MentionAutocompletePopup
import dev.antigravity.android.ui.chat.SlashCommandAutocompletePopup
import dev.antigravity.android.ui.chat.formatComposerModelPillParts
import dev.antigravity.android.ui.chat.isComposerExpandedState
import dev.antigravity.android.ui.chat.rememberDictationHandoff
import dev.antigravity.android.ui.chat.rememberVoiceDictationController
import dev.antigravity.android.ui.connectionLostText
import dev.antigravity.android.ui.hostPillMark
import dev.antigravity.android.ui.hostPillWord
import dev.antigravity.android.ui.hostStatusSlot
import dev.antigravity.android.ui.hostStatusText
import dev.antigravity.android.ui.hostStatusWord
import dev.antigravity.android.ui.isSignInNeeded
import dev.antigravity.android.ui.launch.LocalLaunchMotion
import dev.antigravity.android.ui.launch.isFirstTryOpen
import dev.antigravity.android.ui.launch.launchMark
import dev.antigravity.android.ui.launch.launchRingColor
import dev.antigravity.android.ui.rememberIsSavingPower
import dev.antigravity.android.ui.rememberShownHostStatus
import dev.antigravity.android.ui.selectedHostStatusText
import dev.antigravity.android.ui.steadyHostPillWords
import dev.antigravity.android.ui.text
import dev.antigravity.android.ui.time.LocalPageNow
import dev.antigravity.android.ui.time.PageSeconds
import dev.antigravity.android.ui.time.RowTime
import dev.antigravity.android.ui.time.RunningClock
import dev.antigravity.android.ui.time.rememberPageSeconds
import dev.antigravity.android.ui.time.rowTimeTag
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.ApprovalRiskClassifier
import dev.antigravity.shared.domain.BatchApprovalItemOutcome
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.domain.DeviceSwitchEntryPoint
import dev.antigravity.shared.domain.HomeRunningRowState
import dev.antigravity.shared.domain.HostShown
import dev.antigravity.shared.domain.HostStatusReason
import dev.antigravity.shared.domain.HostStatusShown
import dev.antigravity.shared.domain.PulledList
import dev.antigravity.shared.domain.WorkspaceAndAutomationStore
import dev.antigravity.shared.domain.defaultProject
import dev.antigravity.shared.domain.homeRunningRowState
import dev.antigravity.shared.domain.notLiveConversationIds
import dev.antigravity.shared.model.ActionFeedback
import dev.antigravity.shared.model.ActionFeedbackAction
import dev.antigravity.shared.model.ActionFeedbackKind
import dev.antigravity.shared.model.ActionFeedbackNeed
import dev.antigravity.shared.model.ActionFeedbackTone
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ActiveComposerTrigger
import dev.antigravity.shared.model.ComposerDraft
import dev.antigravity.shared.model.ComposerDraftPart
import dev.antigravity.shared.model.ComposerNameRef
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.ConversationSortField
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.DeviceGroupingHelper
import dev.antigravity.shared.model.DisplayGroupBy
import dev.antigravity.shared.model.HomeApproveButtonState
import dev.antigravity.shared.model.HomeApproveOfflineReason
import dev.antigravity.shared.model.HomeListActionLabel
import dev.antigravity.shared.model.HomeOffApproveThrottle
import dev.antigravity.shared.model.HomeSectionRowBudget
import dev.antigravity.shared.model.LaunchMarkKind
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.PromptCapsule
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RepoBranchesSnapshot
import dev.antigravity.shared.model.SidebarPinnedRows
import dev.antigravity.shared.model.SidebarQuickStatusFilter
import dev.antigravity.shared.model.SidebarTaskStatusCounts
import dev.antigravity.shared.model.SidebarTaskStatusHelper
import dev.antigravity.shared.model.SlashCommandExecutionKind
import dev.antigravity.shared.model.SlashCommandItem
import dev.antigravity.shared.model.UeConversationState
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeTime
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.UserGreetingFormatter
import dev.antigravity.shared.model.workOf
import dev.antigravity.shared.protocol.ConnectionErrorWords
import dev.antigravity.shared.protocol.ConnectionLifecyclePhase
import dev.antigravity.shared.protocol.ConnectionPowerPolicy
import dev.antigravity.shared.protocol.HostBusinessSyncState
import dev.antigravity.shared.protocol.HostSyncHealth
import dev.antigravity.shared.protocol.currentTimeMillis
import kotlin.math.ceil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * UE01_AGENTS_HOME (`and-new.png`): Native Material 3 New Conversation Home with top hamburger,
 * host switcher pill, search action, centered greeting, needs-approval banner, and bottom
 * project-scoped composer card.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentsHomeScreen(
    coordinator: AntigravityCoreCoordinator,
    onOpenSidebar: () -> Unit,
    onOpenConversation: (String) -> Unit,
    onOpenAddContext: () -> Unit = {},
    onOpenModelPicker: () -> Unit = {},
    onOpenPermissionsPreset: (Boolean) -> Unit = {},
    onOpenSlashMenu: () -> Unit = {},
    onOpenVoiceMode: () -> Unit = {},
    onOpenCustomizations: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenReSignIn: () -> Unit = {},
    onExitDemoMode: () -> Unit = {},
    composerDraftOverride: String? = null,
    highlightAddContextButton: Boolean = false,
    showGreeting: Boolean = true,
    showNeedsApprovalBanner: Boolean = true,
    showSearchAction: Boolean = true,
    showHostChevron: Boolean = true,
    initialSearchOpen: Boolean = false,
    searchOpenTriggerNonce: Int = 0,
    sendScope: CoroutineScope? = null,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    val lang = LocalAppLanguage.current
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val syncState by coordinator.syncState.collectAsStateWithLifecycle()
    val failedSendCascadeIds by remember(coordinator) {
        coordinator.chatState.map { it.lastFailedSendByCascadeId.keys }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) { coordinator.chatState.value.lastFailedSendByCascadeId.keys },
    )
    val retryingSendCascadeIds by remember(coordinator) {
        coordinator.chatState.map { it.retryingOutboxByCascadeId.keys }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) { coordinator.chatState.value.retryingOutboxByCascadeId.keys },
    )
    val unsentLocalDraftIds by remember(coordinator) {
        combine(
            coordinator.chatState.map { it.stepsByCascadeId.keys }.distinctUntilChanged(),
            coordinator.syncState,
        ) { _, sync ->
            sync.summaries.asSequence()
                .map { it.cascadeId }
                .filter { coordinator.isUnsentLocalNewConversation(it) }
                .toSet()
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) {
            coordinator.syncState.value.summaries.asSequence()
                .map { it.cascadeId }
                .filter { coordinator.isUnsentLocalNewConversation(it) }
                .toSet()
        },
    )
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val effectiveSendScope = sendScope ?: scope

    var hostMenuExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(hostMenuExpanded) {
        coordinator.setHostPickerVisible(hostMenuExpanded)
    }
    var isProjectSheetOpen by rememberSaveable { mutableStateOf(false) }
    var isBranchSheetOpen by rememberSaveable { mutableStateOf(false) }
    var isSearchOpen by rememberSaveable(initialSearchOpen) { mutableStateOf(initialSearchOpen) }
    LaunchedEffect(searchOpenTriggerNonce) {
        if (searchOpenTriggerNonce > 0) {
            isSearchOpen = true
        }
    }
    val pendingChecks by coordinator.pendingApprovalChecks.collectAsStateWithLifecycle()
    val approvalCheckProgress by coordinator.approvalCheckProgress.collectAsStateWithLifecycle()
    val hostScope = connectionState.selectedHostScope
    val approvals = remember(hostScope) { HomeApprovals() }
    val readWave = remember(hostScope) { HomeReadWave() }
    val failedApprovalReasons = remember(hostScope) { mutableStateMapOf<String, String>() }
    val launchMotion = LocalLaunchMotion.current
    val isStoreRead by coordinator.isLaunchDataReady.collectAsStateWithLifecycle()
    val homeMotion = when {
        coordinator.isPictureMode -> HomeMotion.NONE
        style.reducedMotion -> HomeMotion.FADE
        else -> HomeMotion.FULL
    }
    var overrideDraft by remember(composerDraftOverride) {
        mutableStateOf(ComposerDraft.plain(composerDraftOverride ?: ""))
    }
    var overrideSelection by remember(composerDraftOverride) {
        mutableStateOf(TextRange((composerDraftOverride ?: "").length))
    }
    val homeDraft = rememberHomeDraft(coordinator.chatStore)
    // The page doesn't read the text and what follows from it here, only where it is shown: a letter composes the input
    // box again and not all of Home.
    val currentHomeDraft by remember(homeDraft, composerDraftOverride) {
        derivedStateOf { if (composerDraftOverride != null) overrideDraft else homeDraft.draft }
    }
    val currentHomeSelection by remember(homeDraft, composerDraftOverride) {
        derivedStateOf { if (composerDraftOverride != null) overrideSelection else homeDraft.selection }
    }
    val draftText by remember(homeDraft, composerDraftOverride) {
        derivedStateOf { currentHomeDraft.plainText }
    }
    fun updateHomeDraft(updated: ComposerDraft, selection: TextRange? = null) {
        if (composerDraftOverride != null) {
            overrideDraft = updated
            overrideSelection = selection ?: TextRange(updated.toInlineTextSnapshot().text.length)
        } else {
            homeDraft.put(updated, selection)
        }
    }
    fun updateHomeDraftFromEdit(nextDraft: ComposerDraft, nextSelection: TextRange) {
        if (composerDraftOverride != null) {
            overrideDraft = nextDraft
            overrideSelection = nextSelection
        } else {
            homeDraft.type(nextDraft, nextSelection)
        }
    }

    val pairedLocalHosts = remember(
        connectionState.knownHosts,
        connectionState.availableRelayInstances,
        connectionState.activeHost,
        connectionState.selectedHostScope,
    ) { connectionState.pairedComputers() }

    val allProjects = remember(
        workspaceState.projects,
        syncState.projects,
        hostScope,
        connectionState.knownHosts,
        connectionState.activeHost,
        coordinator.isVerificationMode,
    ) {
        mergeAuthoritativeProjects(
            syncedProjects = syncState.projects,
            workspaceProjects = workspaceState.projects,
            preferWorkspaceFixtures = coordinator.isVerificationMode,
        )
            .filter { project ->
                !project.isNoProject && coordinator.projectMatchesHostScope(project, hostScope)
            }
    }
    val isExplicitNoProjectSelected = AntigravityCloudDetector.isExplicitNoProjectSelection(
        workspaceState.selectedProjectId,
    )
    val isCloudOnlyOnline = !coordinator.isVerificationMode && connectionState.isCloudOnlyOnline
    val selectedProject = remember(
        allProjects,
        workspaceState.selectedProjectId,
        hostScope,
        isExplicitNoProjectSelected,
        connectionState,
    ) {
        if (isExplicitNoProjectSelected) {
            null
        } else {
            allProjects.firstOrNull { it.id == workspaceState.selectedProjectId }
                ?: connectionState.defaultProject(allProjects, hostScope)
        }
    }
    fun pickHomeCommand(command: SlashCommandItem) {
        val (nextDraft, nextSel) = applyHomeInlinePick(
            draft = currentHomeDraft,
            cursor = currentHomeSelection.end,
            hasTouched = homeDraft.hasTouched,
            ref = ComposerNameRef.fromSlashCommand(command),
            replaceSlashOnly = true,
        )
        updateHomeDraft(nextDraft, nextSel)
    }
    fun pickHomeMention(candidate: dev.antigravity.shared.model.ContextCandidateItem) {
        val (nextDraft, nextSel) = applyHomeInlinePick(
            draft = currentHomeDraft,
            cursor = currentHomeSelection.end,
            hasTouched = homeDraft.hasTouched,
            ref = ComposerNameRef.fromMentionCandidate(candidate, workspaceUri = selectedProject?.workspaceUri.orEmpty()),
            replaceSlashOnly = false,
        )
        updateHomeDraft(nextDraft, nextSel)
    }
    val isCloudScopedForProjectPlaceholder = hostScope is AgentsHostFilterScope.AntigravityCloud ||
        (hostScope is AgentsHostFilterScope.AllHosts && isCloudOnlyOnline)
    val isShowingProjectLoadingPlaceholder = selectedProject == null &&
        !isExplicitNoProjectSelected &&
        !coordinator.isVerificationMode &&
        syncState.isRefreshing &&
        !(isCloudScopedForProjectPlaceholder && syncState.lastSyncedAtEpochMs > 0L)
    val selectedProjectName = when {
        isExplicitNoProjectSelected -> UeWords.noProject(LocalAppLanguage.current)
        selectedProject != null -> selectedProject.name
        isShowingProjectLoadingPlaceholder -> null
        coordinator.isVerificationMode -> "ledger-svc"
        else -> UeWords.noProject(LocalAppLanguage.current)
    }
    val isSelectedProjectCloud = selectedProject?.let { it.runtime == ProjectRuntimeTarget.CLOUD }
        ?: (hostScope is AgentsHostFilterScope.AntigravityCloud ||
            (hostScope is AgentsHostFilterScope.AllHosts && isCloudOnlyOnline))
    LaunchedEffect(selectedProject?.id, hostScope, isExplicitNoProjectSelected) {
        if (isExplicitNoProjectSelected) {
            if (workspaceState.selectedProjectId != AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME) {
                coordinator.workspaceStore.selectProject(
                    projectId = AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
                    hostScope = hostScope,
                    persist = false,
                    isFallback = false,
                )
            }
            return@LaunchedEffect
        }
        val targetProject = selectedProject
        if (targetProject != null && workspaceState.selectedProjectId != targetProject.id) {
            coordinator.workspaceStore.selectProject(
                projectId = targetProject.id,
                hostScope = hostScope,
                persist = false,
                isFallback = true,
            )
        }
    }
    val isConnectingToHost = !coordinator.isVerificationMode &&
        connectionState.hasPairedBackend &&
        connectionState.isDeviceNetworkReachable &&
        (
            connectionState.verifyingTargetHostId != null ||
                (
                    !connectionState.isConnected &&
                        !(hostScope is AgentsHostFilterScope.AntigravityCloud && connectionState.isCloudOnline && !connectionState.requiresCloudSignIn) &&
                        (connectionState.isConnecting || connectionState.lifecyclePhase is ConnectionLifecyclePhase.Connecting)
                    )
            )

    val hostSyncHealthMap by coordinator.hostSyncHealthFlow.collectAsStateWithLifecycle()
    val approvalSyncState by coordinator.approvalSyncCoordinator.state.collectAsStateWithLifecycle()

    val activeTargetSyncState = connectionState.displaySyncState(hostScope, hostSyncHealthMap, coordinator.isVerificationMode)
    val isHostOnline = activeTargetSyncState != HostBusinessSyncState.UNAVAILABLE
    // A computer that is only reconnecting keeps its name in the header.
    val showsCloudOnly = isCloudOnlyOnline && activeTargetSyncState != HostBusinessSyncState.RECONNECTING

    var isHomePullRefreshing by remember { mutableStateOf(false) }
    val homePullRefreshState = rememberPullToRefreshState()
    val isHomePullToRefreshEnabled = !coordinator.isPictureMode && connectionState.hasPairedBackend

    fun triggerHomePullRefresh() {
        if (isHomePullRefreshing || !isHomePullToRefreshEnabled) return
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            isHomePullRefreshing = true
            try {
                coordinator.refreshFromPull(PulledList.HOME)
            } finally {
                isHomePullRefreshing = false
            }
        }
    }

    val shownHostStatus = rememberShownHostStatus(coordinator)
    val shownStatus = shownHostStatus(hostScope)
    val isPaired = connectionState.hasPairedBackend && !coordinator.isVerificationMode
    val capsuleSaysCloud = hostScope is AgentsHostFilterScope.AntigravityCloud ||
        (hostScope == AgentsHostFilterScope.AllHosts && isPaired && showsCloudOnly && shownStatus.state != HostShown.TRYING)
    val capsuleSaysAll = hostScope == AgentsHostFilterScope.AllHosts && (isPaired || coordinator.isInteractiveDemoMode) &&
        !capsuleSaysCloud && pairedLocalHosts.size > 1
    val hostName = when {
        capsuleSaysCloud -> UeWords.cloud(lang)
        capsuleSaysAll -> UeWords.allComputers(lang)
        hostScope is AgentsHostFilterScope.LocalHost -> ComputerWords.label(hostScope.name, lang)
        else -> ComputerWords.label(
            connectionState.activeHost?.hostname?.takeIf { it.isNotBlank() && (isPaired || coordinator.isVerificationMode) },
            lang,
        )
    }

    /** Where a conversation runs, for its row. Null where the capsule says it already. */
    fun placeOf(summary: CascadeSummary): String? = when {
        summary.isCloud -> UeWords.cloud(lang).takeUnless { capsuleSaysCloud }
        capsuleSaysAll -> ComputerWords.label(summary.originHostName, lang)
        else -> null
    }

    var openList by remember(hostScope) { mutableStateOf<HomeList?>(null) }
    var selectedConversation by remember(hostScope) { mutableStateOf<String?>(null) }
    LaunchedEffect(openList, selectedConversation) {
        if (openList == null) selectedConversation?.let { id ->
            selectedConversation = null
            onOpenConversation(id)
        }
    }
    fun runningWork(summary: CascadeSummary, focus: String?): String {
        if (summary.isBackgroundWorking) {
            val bgCount = summary.effectiveRunningBackgroundTaskCount
            return lang.t(
                if (bgCount == 1) "1 task running" else "$bgCount tasks running",
                "$bgCount 个后台任务运行中",
            )
        }
        return workOf(focus ?: summary.statusSubtitle, lang)
    }
    val scopedSummaries = remember(
        syncState.summaries,
        unsentLocalDraftIds,
        hostScope,
        connectionState.knownHosts,
        connectionState.activeHost,
    ) {
        syncState.summaries.filter {
            it.cascadeId !in unsentLocalDraftIds &&
                coordinator.summaryMatchesHostScope(it, hostScope)
        }
    }

    val waitingApprovalSummaries = remember(scopedSummaries, approvalSyncState) {
        coordinator.approvalSyncCoordinator.waitingApprovalSummaries(scopedSummaries)
    }
    LaunchedEffect(waitingApprovalSummaries) {
        coordinator.recordHomeRenderedApprovals(
            renderedCascadeIds = waitingApprovalSummaries.mapTo(HashSet()) { it.cascadeId },
        )
    }
    val runningSummaries = remember(scopedSummaries, waitingApprovalSummaries) {
        val waitingIds = waitingApprovalSummaries.mapTo(HashSet()) { it.cascadeId }
        scopedSummaries
            .filter {
                !it.isArchived &&
                    it.cascadeId !in waitingIds &&
                    it.isEffectivelyRunning
            }
            .sortedByDescending { it.updatedAtEpochMs }
    }
    val unreadSummaries = remember(scopedSummaries, waitingApprovalSummaries, failedSendCascadeIds, retryingSendCascadeIds) {
        val waitingIds = waitingApprovalSummaries.mapTo(HashSet()) { it.cascadeId }
        scopedSummaries
            .filter { summary ->
                !summary.isArchived &&
                    summary.cascadeId !in waitingIds &&
                    SidebarTaskStatusHelper.isUnreadConversation(
                        summary = summary,
                        hasFailedSend = summary.cascadeId in failedSendCascadeIds,
                        isRetryingSend = summary.cascadeId in retryingSendCascadeIds,
                    )
            }
            .sortedByDescending { it.updatedAtEpochMs }
    }

    val waitingBreakdown = remember(
        waitingApprovalSummaries,
        pendingChecks,
        connectionState,
        hostSyncHealthMap,
        coordinator.isVerificationMode,
        lang,
    ) {
        computeWaitingApprovalBreakdown(
            summaries = waitingApprovalSummaries,
            pendingChecks = pendingChecks.keys,
            connectionState = connectionState,
            hostSyncHealthMap = hostSyncHealthMap,
            isVerificationMode = coordinator.isVerificationMode,
            isQuestionOnly = { coordinator.isWaitingConversationQuestionOnly(it) },
            language = lang,
        )
    }
    var waitingTouchHeld by remember(hostScope) { mutableStateOf<List<CascadeSummary>?>(null) }
    val offApproveThrottle = remember(hostScope) { HomeOffApproveThrottle() }
    LaunchedEffect(waitingBreakdown.button.isOff) {
        if (!waitingBreakdown.button.isOff) offApproveThrottle.reset()
    }
    val toast = LocalPocketIonToast.current
    val hostView = LocalView.current
    val isScreenReaderOn = rememberIsScreenReaderOn()
    val currentIsScreenReaderOn by rememberUpdatedState(isScreenReaderOn)

    // What the lists show while one of their buttons is at work or under a finger; otherwise online first, then offline.
    val waitingRows = remember(
        waitingApprovalSummaries,
        approvals.held,
        approvals.kept,
        waitingBreakdown.offlineIds,
        waitingTouchHeld,
    ) {
        val touchHeld = waitingTouchHeld
        homeWaitingRows(
            held = if (approvals.kept.isNotEmpty()) approvals.held else touchHeld.orEmpty(),
            kept = approvals.kept,
            live = waitingApprovalSummaries,
            offlineIds = waitingBreakdown.offlineIds,
            freezeOrder = touchHeld != null,
        )
    }
    val currentWaitingRows by rememberUpdatedState(waitingRows)
    LaunchedEffect(readWave, unreadSummaries) { readWave.onStoreRows(unreadSummaries) }
    val unreadRows = if (readWave.isRunning) readWave.rows else unreadSummaries
    val isApproveButtonBusy by remember(approvals) {
        derivedStateOf { approvals.button != HomeApproveState.Idle }
    }
    val showApproveButton = waitingBreakdown.button.isVisible || isApproveButtonBusy

    val hasFailedSend = remember(scopedSummaries, failedSendCascadeIds, workspaceState.displayOptions.archivedOnly) {
        if (failedSendCascadeIds.isEmpty()) {
            false
        } else {
            val archivedOnly = workspaceState.displayOptions.archivedOnly
            scopedSummaries.any { summary ->
                summary.cascadeId in failedSendCascadeIds &&
                    (if (archivedOnly) summary.isArchived else !summary.isArchived)
            }
        }
    }

    val voiceController = rememberVoiceDictationController()
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val haptics = rememberAntigravityHaptics()
    val modelPillParts = formatComposerModelPillParts(
        model = settingsState.selectedModel,
        selectedEffort = settingsState.selectedEffort,
    )
    val activePermissionPreset = settingsState.effectivePermissionPresetFor(
        cascadeId = null,
        isRemote = isSelectedProjectCloud,
    )

    var isSlashPopupDismissed by remember { mutableStateOf(false) }
    var isSlashPopupForced by remember { mutableStateOf(false) }
    var isMentionPopupDismissed by remember { mutableStateOf(false) }
    var isAddContextOverlayOpen by remember { mutableStateOf(false) }
    val homeLongTextLimit = dev.antigravity.android.ui.chat.LongTextDeviceThreshold.rememberLimit()
    var activeHomePastedTextChip by remember { mutableStateOf<ComposerAttachmentChip?>(null) }
    var isFeedbackSheetOpen by remember { mutableStateOf(false) }
    var feedbackInitialTitle by remember { mutableStateOf<String?>(null) }
    var mentionBrowseFilter by remember { mutableStateOf<dev.antigravity.shared.model.MentionBrowseCategory?>(null) }
    var mentionHostSearchResult by remember { mutableStateOf(dev.antigravity.shared.model.WorkspaceFileSearchResult.empty) }
    var isSearchingMentionHostFiles by remember { mutableStateOf(false) }
    var mentionSearchScope by remember { mutableStateOf<Pair<String?, String?>?>(null) }
    var mentionSearchRetryNonce by remember { mutableStateOf(0) }
    var homeComposerHeightPx by remember { mutableIntStateOf(0) }
    val homeAutocompleteActionHolder = remember {
        object {
            var selectHighlighted: (() -> Boolean)? = null
        }
    }
    val density = LocalDensity.current
    val isGoogleDriveEnabled = remember(settingsState.customizations.plugins) {
        dev.antigravity.shared.model.MentionContextEngine.hasGoogleDrivePluginEnabled(settingsState.customizations.plugins)
    }

    val homeActiveTrigger by remember(homeDraft, composerDraftOverride) {
        derivedStateOf {
            if (composerDraftOverride != null) {
                null
            } else {
                val snap = currentHomeDraft.toInlineTextSnapshot()
                ComposerDraft.activeTriggerInInlineText(snap, currentHomeSelection.end)
            }
        }
    }

    val homeSlashMatches by remember(
        homeDraft,
        composerDraftOverride,
        isSlashPopupDismissed,
        isSlashPopupForced,
        isSelectedProjectCloud,
        settingsState.customizations,
        settingsState.hasLiveCustomizationsCatalog,
        settingsState.liveSlashCommands,
        connectionState.hasPairedBackend,
        connectionState.isConnected,
    ) {
        derivedStateOf {
            if (composerDraftOverride != null || isSlashPopupDismissed) {
                emptyList<SlashCommandItem>()
            } else {
                val trigger = homeActiveTrigger
                if (!isSlashPopupForced && trigger !is ActiveComposerTrigger.Slash) {
                    emptyList()
                } else {
                    val snap = currentHomeDraft.toInlineTextSnapshot()
                    val filterDraft = if (isSlashPopupForced) {
                        val prefix = currentHomeDraft.plainText.trimEnd()
                        if (prefix.isEmpty()) "/" else "$prefix /"
                    } else {
                        val slashTrigger = trigger as ActiveComposerTrigger.Slash
                        ComposerDraft.copyTextInInlineText(snap, 0, slashTrigger.endExclusive)
                    }
                    coordinator.filteredSlashCommands(
                        draft = filterDraft,
                        isRemoteAgent = isSelectedProjectCloud,
                        isNewConversation = true,
                    )
                }
            }
        }
    }

    // Stays open while a `/query` is typed on, also when nothing matches it.
    val homeSlashQuery by remember(homeDraft, composerDraftOverride, isSlashPopupForced) {
        derivedStateOf {
            if (isSlashPopupForced) "" else (homeActiveTrigger as? ActiveComposerTrigger.Slash)?.query.orEmpty()
        }
    }
    val isHomeSlashPopupOpen = composerDraftOverride == null &&
        !isSlashPopupDismissed &&
        (isSlashPopupForced || homeActiveTrigger is ActiveComposerTrigger.Slash)
    LaunchedEffect(
        isHomeSlashPopupOpen,
        isSelectedProjectCloud,
        connectionState.isConnected,
        selectedProject?.workspaceUri,
        selectedProject?.originInstanceUuid,
    ) {
        val wsUris = selectedProject?.workspaceUri?.takeIf { it.isNotBlank() }?.let(::listOf).orEmpty()
        val hostOverride = selectedProject?.originInstanceUuid
        if (isHomeSlashPopupOpen && !isSelectedProjectCloud && !connectionState.isConnected) {
            coordinator.showSavedSlashCommands(workspaceUris = wsUris, instanceUuidOverride = hostOverride)
        } else if (isHomeSlashPopupOpen &&
            !coordinator.isVerificationMode &&
            !isSelectedProjectCloud &&
            coordinator.needsSlashCommandsRefresh(
                workspaceUris = wsUris,
                instanceUuidOverride = hostOverride,
            )
        ) {
            try {
                coordinator.refreshSlashCommands(
                    workspaceUris = wsUris,
                    instanceUuidOverride = hostOverride,
                    force = false,
                    userInitiated = true,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
    }

    val homeMentionContext by remember(homeDraft, composerDraftOverride, isMentionPopupDismissed, isHomeSlashPopupOpen) {
        derivedStateOf {
            if (composerDraftOverride != null || isMentionPopupDismissed || isHomeSlashPopupOpen) {
                null
            } else {
                (homeActiveTrigger as? ActiveComposerTrigger.Mention)?.let { trigger ->
                    dev.antigravity.shared.model.MentionMatchContext(
                        query = trigger.query,
                        tokenStartIndex = trigger.start,
                    )
                }
            }
        }
    }
    val isHomeAutocompleteOpen = isHomeSlashPopupOpen || homeMentionContext != null
    LaunchedEffect(isHomeAutocompleteOpen) {
        if (!isHomeAutocompleteOpen) {
            homeAutocompleteActionHolder.selectHighlighted = null
        }
    }

    fun handleHomeClientSlashAction(cmd: SlashCommandItem, rawDraftForArgs: String? = null): Boolean {
        if (cmd.executionKind != SlashCommandExecutionKind.CLIENT_ACTION) return false
        isSlashPopupDismissed = false
        if (cmd.command.equals("/feedback", ignoreCase = true)) {
            feedbackInitialTitle = rawDraftForArgs?.let { SlashCommandItem.extractFeedbackInitialTitle(it) }
            keyboardController?.hide()
            focusManager.clearFocus()
            isFeedbackSheetOpen = true
            return true
        }
        updateHomeDraft(ComposerDraft.EMPTY, TextRange.Zero)
        when (cmd.command.lowercase()) {
            "/model" -> onOpenModelPicker()
            "/permissions" -> onOpenPermissionsPreset(isSelectedProjectCloud)
            "/new" -> coordinator.workspaceStore.clearComposerChips()
            else -> return false
        }
        return true
    }

    fun submitHomePrompt() {
        voiceController.stopRecording()
        val submittedDraft = currentHomeDraft
        val text = submittedDraft.plainText.trim()
        val draftParts = if (submittedDraft.hasNames) submittedDraft.parts else emptyList()
        val attachments = workspaceState.attachedComposerChips
        if (submittedDraft.isBlank && attachments.isEmpty()) return
        if (!submittedDraft.hasNames) {
            val clientAction = SlashCommandItem.matchImmediateClientAction(text)
            if (clientAction != null && handleHomeClientSlashAction(clientAction, rawDraftForArgs = text)) {
                return
            }
        }
        if (coordinator.isVerificationMode) {
            updateHomeDraft(ComposerDraft.EMPTY, TextRange.Zero)
            coordinator.workspaceStore.clearComposerChips()
            val target = if (coordinator.isInteractiveDemoMode) {
                coordinator.startDemoConversation(
                    title = text.take(48).ifBlank { attachments.firstOrNull()?.label.orEmpty() },
                    project = selectedProject,
                    isCloud = isSelectedProjectCloud,
                )
            } else {
                "cas-rate-limiter"
            }
            coordinator.chatStore.setActiveCascade(target)
            effectiveSendScope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    coordinator.sendMessage(
                        cascadeId = target,
                        message = text,
                        attachments = attachments,
                        modelId = settingsState.selectedModelId,
                        effort = settingsState.selectedEffort,
                        mode = settingsState.selectedMode,
                        agentPersona = settingsState.selectedAgentPersona,
                        isCloud = isSelectedProjectCloud,
                        permissionPreset = activePermissionPreset,
                        isOptimisticDraft = false,
                        draftParts = draftParts,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Surfaced via chatStore.stepLoadErrorText
                }
            }
            onOpenConversation(target)
            return
        }
        val titleCandidate = text.take(48).ifBlank { attachments.firstOrNull()?.label ?: "New Conversation" }
        val targetProjectSlug = selectedProject?.id ?: if (isSelectedProjectCloud) {
            "cloud:${AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME}"
        } else {
            AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
        }
        val targetOriginUuid = if (isSelectedProjectCloud) {
            selectedProject?.originInstanceUuid
        } else {
            selectedProject?.originInstanceUuid
                ?: (hostScope as? AgentsHostFilterScope.LocalHost)?.id?.takeIf { it.isNotBlank() && it != "unpaired" && it != "auto" }
                ?: connectionState.activeHost?.instanceId?.takeIf { it.isNotBlank() && it != "unpaired" && it != "auto" }
        }
        val targetOriginHostName = if (isSelectedProjectCloud) {
            "Antigravity"
        } else {
            selectedProject?.hostName?.takeIf { it.isNotBlank() && it != "Cloud" }
                ?: (hostScope as? AgentsHostFilterScope.LocalHost)?.name?.takeIf { it.isNotBlank() }
                ?: connectionState.activeHost?.hostname
        }
        val selectedProjectBranchSelection = selectedProject?.let { project ->
            workspaceState.homeBranchSelectionByProjectId[project.id]
        }
        val resolvedBranchNameForSend = selectedProject?.let { project ->
            val explicit = selectedProjectBranchSelection?.branchName?.trim()?.takeIf { it.isNotEmpty() }
            if (explicit != null && explicit != ProjectWorkspace.NEW_WORKTREE_OPTION) {
                explicit
            } else {
                val cachedSnap = workspaceState.repoBranchesByKey[
                    RepoBranchesSnapshot.cacheKey(project.workspaceUri, targetOriginUuid),
                ] ?: workspaceState.repoBranchesByKey[
                    RepoBranchesSnapshot.cacheKey(project.workspaceUri, project.originInstanceUuid),
                ] ?: workspaceState.repoBranchesByKey[
                    RepoBranchesSnapshot.cacheKey(project.workspaceUri, null),
                ]
                cachedSnap?.currentBranchName?.trim()?.takeIf { it.isNotEmpty() }
                    ?: project.activeBranch.trim().takeIf { it.isNotEmpty() }
            }
        }
        val shouldCreateNewWorktreeForSend = !isSelectedProjectCloud &&
            (selectedProjectBranchSelection?.createNewWorktree == true)
        val draftId = coordinator.createLocalDraftConversation(
            workspaceUri = selectedProject?.workspaceUri.orEmpty(),
            projectSlug = targetProjectSlug,
            title = titleCandidate,
            isCloud = isSelectedProjectCloud,
            cloudProjectId = selectedProject?.cloudProjectId,
            originInstanceUuid = targetOriginUuid,
            originHostName = targetOriginHostName,
            branchName = resolvedBranchNameForSend,
            localProjectId = if (isSelectedProjectCloud) null else selectedProject?.localProjectId,
        )
        updateHomeDraft(ComposerDraft.EMPTY, TextRange.Zero)
        coordinator.workspaceStore.clearComposerChips()
        // Navigate to the newly created draft BEFORE launching `sendMessage` so a fast `StartCascade`
        // migration on the background thread cannot be overwritten back to `draftId` by `openConversation`.
        onOpenConversation(draftId)
        effectiveSendScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                coordinator.sendMessage(
                    cascadeId = draftId,
                    message = text,
                    workspaceUri = selectedProject?.workspaceUri.orEmpty(),
                    attachments = attachments,
                    modelId = settingsState.selectedModelId,
                    effort = settingsState.selectedEffort,
                    mode = settingsState.selectedMode,
                    agentPersona = settingsState.selectedAgentPersona,
                    isCloud = isSelectedProjectCloud,
                    cloudProjectId = selectedProject?.cloudProjectId,
                    permissionPreset = activePermissionPreset,
                    instanceUuidOverride = targetOriginUuid,
                    isOptimisticDraft = true,
                    localProjectId = if (isSelectedProjectCloud) null else selectedProject?.localProjectId,
                    selectedBranchName = resolvedBranchNameForSend,
                    createNewWorktree = shouldCreateNewWorktreeForSend,
                    draftParts = draftParts,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Surfaced via chatStore.stepLoadErrorText / Durable Outbox
            }
        }
    }

    // Maintain on-demand single-repository periodic branch refresh for the selected local repo on Home.
    val homeBranchRefreshUri = selectedProject
        ?.takeIf {
            it.runtime != ProjectRuntimeTarget.CLOUD &&
                !it.isNoProject &&
                it.workspaceUri.isNotBlank() &&
                !AntigravityCloudDetector.isCloudWorkspaceUri(it.workspaceUri)
        }
        ?.workspaceUri
        .orEmpty()
    val homeBranchRefreshInstanceUuid = selectedProject?.originInstanceUuid?.takeIf { it.isNotBlank() }
        ?: (hostScope as? AgentsHostFilterScope.LocalHost)?.id?.takeIf { it.isNotBlank() && it != "unpaired" && it != "auto" }
    LaunchedEffect(homeBranchRefreshUri, homeBranchRefreshInstanceUuid, coordinator.isVerificationMode) {
        if (!coordinator.isVerificationMode && homeBranchRefreshUri.isNotBlank()) {
            coordinator.startPeriodicRepoBranchRefresh(
                repoUri = homeBranchRefreshUri,
                instanceUuidOverride = homeBranchRefreshInstanceUuid,
                intervalMs = RepoBranchesSnapshot.DEFAULT_PERIODIC_REFRESH_INTERVAL_MS,
                immediateIfStale = true,
            )
        } else {
            coordinator.stopPeriodicRepoBranchRefresh()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            coordinator.stopPeriodicRepoBranchRefresh()
        }
    }

    val currentHostScope by rememberUpdatedState(hostScope)

    fun handleOffApproveTap(reason: HomeApproveOfflineReason, inSheet: Boolean) {
        val spokenSentence = reason.toastText(lang)
        if (!inSheet) {
            if (offApproveThrottle.shouldShowToast(reason, SystemClock.elapsedRealtime())) {
                toast.show(
                    ActionFeedback(
                        id = "approve-offline-${SystemClock.elapsedRealtime()}",
                        kind = ActionFeedbackKind.NOTICE,
                        textEn = reason.toastText(AppLanguage.ENGLISH),
                        textZh = reason.toastText(AppLanguage.ZH_HANS),
                        action = if (reason.needsSignIn) {
                            ActionFeedbackAction(
                                id = "approve_offline_sign_in",
                                labelEn = UeWords.signInToGoogle(AppLanguage.ENGLISH),
                                labelZh = UeWords.signInToGoogle(AppLanguage.ZH_HANS),
                            )
                        } else {
                            null
                        },
                        tone = ActionFeedbackTone.NEUTRAL,
                        autoDismissMs = ActionFeedback.AUTO_DISMISS_NOTICE_MS,
                        needs = ActionFeedbackNeed.NOTHING,
                    ),
                    onAction = if (reason.needsSignIn) onOpenReSignIn else null,
                )
            } else if (isScreenReaderOn) {
                hostView.announceForAccessibility(spokenSentence)
            }
        } else if (isScreenReaderOn) {
            hostView.announceForAccessibility(spokenSentence)
        }
        if (!coordinator.isVerificationMode &&
            connectionState.hasPairedBackend &&
            connectionState.isDeviceNetworkReachable &&
            !reason.needsSignIn
        ) {
            scope.launch {
                try {
                    coordinator.reconnectNow()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Silent probe: status updates flow through connectionState / hostSyncHealthFlow.
                }
            }
        }
    }

    fun launchBatchApprovals(
        targetSummaries: List<CascadeSummary>,
        isSingleRetry: Boolean,
    ) {
        if (!isSingleRetry && approvals.button != HomeApproveState.Idle) return
        val reachableTargets = targetSummaries.filter { it.cascadeId !in waitingBreakdown.offlineIds }
        val items = coordinator.buildBatchApprovalItems(reachableTargets)
            .filter { !it.isQuestionOnly && it.cascadeId !in pendingChecks }
        val targets = items.map { it.toTarget() }
        if (targets.isEmpty()) return

        val isBatch = !isSingleRetry
        val targetIds = targets.map { it.cascadeId }.toSet()
        val computers = reachableTargets.associate { it.cascadeId to if (it.isCloud) UeWords.cloud(lang) else it.originHostName }
        val launchedHostScope = hostScope
        val launchedApprovals = approvals
        val launchedFailedReasons = failedApprovalReasons
        launchedApprovals.begin(ids = targetIds, live = waitingRows, isBatch = isBatch)
        targetIds.forEach { launchedFailedReasons.remove(it) }

        val askedAtMs = SystemClock.elapsedRealtime()
        effectiveSendScope.launch {
            val approvedIds = HashSet<String>()
            val unanswered = targetIds.toHashSet()
            var reachableFailedCount = 0
            var completedNormally = false
            try {
                coordinator.resolveBatchApprovals(
                    targets = targets,
                    maxConcurrency = 4,
                    onItemResolved = { cid, outcome ->
                        unanswered.remove(cid)
                        launchedApprovals.answer(cid, isApproved = outcome == BatchApprovalItemOutcome.Approved, isBatch = isBatch)
                        val isDroppedHost = isSummaryConnectionLostNow(coordinator, cid, lang)
                        when (outcome) {
                            BatchApprovalItemOutcome.Approved -> {
                                approvedIds += cid
                                launchedFailedReasons.remove(cid)
                            }
                            is BatchApprovalItemOutcome.Failed -> {
                                if (isDroppedHost) {
                                    launchedFailedReasons.remove(cid)
                                } else {
                                    reachableFailedCount += 1
                                    launchedFailedReasons[cid] = ApprovalRiskClassifier.conciseFailureReason(
                                        rawReason = outcome.message,
                                        computer = computers[cid],
                                        language = lang,
                                        isCloudRelay = coordinator.connectionState.value.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY,
                                    )
                                }
                            }
                            BatchApprovalItemOutcome.Changed -> {
                                if (isDroppedHost) {
                                    launchedFailedReasons.remove(cid)
                                } else {
                                    reachableFailedCount += 1
                                    launchedFailedReasons[cid] = lang.t("The request has changed", "请求已变化")
                                }
                            }
                            BatchApprovalItemOutcome.Checking -> { launchedFailedReasons.remove(cid) }
                            BatchApprovalItemOutcome.SkippedQuestion -> Unit
                        }
                    },
                )
                unanswered.forEach { launchedApprovals.answer(it, isApproved = false, isBatch = isBatch) }
                if (isBatch) launchedApprovals.finishBatch(isAllApproved = approvedIds.size == targetIds.size)

                val isFelt = if (reachableFailedCount > 0) true else approvedIds.isNotEmpty()
                if (isFelt && currentHostScope == launchedHostScope) {
                    haptics.ended(hasWorked = reachableFailedCount == 0, waitedMs = SystemClock.elapsedRealtime() - askedAtMs)
                }
                if (isBatch && approvedIds.isNotEmpty() && currentIsScreenReaderOn) {
                    val remaining = coordinator.approvalSyncCoordinator.waitingApprovalSummaries(
                        coordinator.syncState.value.summaries.filter {
                            it.cascadeId !in unsentLocalDraftIds &&
                                coordinator.summaryMatchesHostScope(it, launchedHostScope)
                        },
                    ).size
                    if (remaining > 0) {
                        hostView.announceForAccessibility(
                            HomeListActionLabel.batchPartialAnnouncement(approvedIds.size, remaining, lang),
                        )
                    }
                }

                // "Approved" for half a second, then the approved rows leave together.
                if (homeMotion != HomeMotion.NONE) delay(HomeListTiming.THROUGH_HOLD_MS.toLong())
                launchedApprovals.release(approvedIds)
                if (homeMotion != HomeMotion.NONE) delay(HomeListTiming.leaveMs(homeMotion).toLong())
                launchedApprovals.forget(approvedIds, isBatch = isBatch)
                completedNormally = true
            } finally {
                if (!completedNormally) {
                    launchedApprovals.abort(targetIds, isBatch = isBatch)
                }
            }
        }
    }

    fun openHomeRow(id: String, inSheet: Boolean) {
        if (inSheet) {
            selectedConversation = id
            openList = null
        } else {
            onOpenConversation(id)
        }
    }

    val rowMenu = rememberConversationRowMenuState()

    val renderWaiting: @Composable (CascadeSummary, PocketIonSegmentedPosition?, Int, Boolean) -> Unit = { summary, pos, idx, inSheet ->
        val now = LocalPageNow.current
        val request = coordinator.buildBatchApprovalItems(listOf(summary)).firstOrNull()
        val ask = HomeAsk.of(request)
        val action = ask.words(lang)
        val isRisky = ask != HomeAsk.QUESTION && request?.riskLevel == dev.antigravity.shared.domain.ApprovalRiskLevel.HIGH
        val waitingReason = if (isRisky) action + tr(" · risky", " · 高风险") else action
        val mark by remember(approvals, summary.cascadeId) {
            derivedStateOf { approvals.markOf(summary.cascadeId) }
        }
        val computer = if (summary.isCloud) UeWords.cloud(lang) else summary.originHostName
        val syncState = connectionState.displaySyncState(summary, hostSyncHealthMap, coordinator.isVerificationMode)
        val connectionLostText = syncState.connectionLostText(
            lang,
            connectionState,
            summary.originInstanceUuid?.let { hostSyncHealthMap[it] },
            computer,
        )
        val isOffline = summary.cascadeId in waitingBreakdown.offlineIds
        val isTryingHost = syncState == HostBusinessSyncState.RECONNECTING || shownStatus.state == HostShown.TRYING
        val isMutedLater = isOffline && !isTryingHost
        val failureReason = if (isOffline) null else failedApprovalReasons[summary.cascadeId]
        val isCheckPending = summary.cascadeId in pendingChecks
        val checkProgress = approvalCheckProgress[summary.cascadeId]
        val place = placeOf(summary)
        val failedText = failureReason?.let {
            listOfNotNull(UeConversationState.FAILED.word(lang), it.ifEmpty { null }).joinToString(" · ")
        }
        val (displaySubtitle, spokenSubtitle) = when {
            isOffline && isCheckPending && connectionLostText != null -> connectionLostText to null
            isOffline -> {
                if (place != null) {
                    val prefix = HomeListActionLabel.whatOffline(place, lang)
                    "$prefix · $waitingReason" to tr("$prefix, $waitingReason", "$prefix，$waitingReason")
                } else {
                    now.after(waitingReason, summary.updatedAtEpochMs, lang) to
                        now.spokenAfter(waitingReason, summary.updatedAtEpochMs, lang)
                }
            }
            isCheckPending -> checkProgress.text(lang, computer) to null
            failedText != null -> failedText to null
            place != null -> "$waitingReason · $place" to null
            else -> now.after(waitingReason, summary.updatedAtEpochMs, lang) to
                now.spokenAfter(waitingReason, summary.updatedAtEpochMs, lang)
        }
        HomeNeedsYouSegmentedRow(
            coordinator = coordinator,
            menu = rowMenu,
            rowKey = homeRowKey(summary, inSheet),
            summary = summary,
            title = coordinator.displayTitleForSummary(summary),
            subtitle = displaySubtitle,
            spokenSubtitle = spokenSubtitle,
            isWaiting = true,
            waitingIcon = ask.glyph,
            motion = homeMotion,
            segmentPosition = pos,
            isOffline = isMutedLater,
            isRisky = isRisky && !isCheckPending && !isOffline,
            isChecking = isCheckPending && !isOffline && checkProgress?.isChecking == true,
            mark = mark,
            failureReason = failureReason,
            onCheckClick = if (isCheckPending && !isOffline) {
                { coordinator.requestApprovalCheck(summary.cascadeId) }
            } else null,
            onRetryClick = if (failureReason != null && !isOffline) {
                {
                    launchBatchApprovals(
                        targetSummaries = listOf(summary),
                        isSingleRetry = true,
                    )
                }
            } else {
                null
            },
            cascadeIdForTags = summary.cascadeId,
            launchOrder = if (inSheet) null else idx + 1,
            onClick = {
                openHomeRow(summary.cascadeId, inSheet)
            },
            modifier = if (inSheet) {
                Modifier.testTag("home-approval-item-${summary.cascadeId}")
            } else if (idx == 0) {
                Modifier.testTag("home-needs-approval-banner")
            } else {
                Modifier.testTag("home-needs-approval-item-${summary.cascadeId}")
            },
        )
    }

    val homeSeconds = rememberPageSeconds()
    fun runningRowState(summary: CascadeSummary) =
        connectionState.displaySyncState(summary, hostSyncHealthMap, coordinator.isVerificationMode).homeRunningRowState()

    val renderRunning: @Composable (CascadeSummary, PocketIonSegmentedPosition?, Boolean) -> Unit = { summary, pos, inSheet ->
        val activity by remember(coordinator, summary.cascadeId) {
            coordinator.chatState.map { state ->
                val steps = state.stepsByCascadeId[summary.cascadeId].orEmpty()
                val user = steps.lastOrNull { it.type == dev.antigravity.shared.model.CortexStepType.USER_INPUT }
                val focus = steps.asReversed().asSequence().takeWhile { it !== user }
                    .mapNotNull { it.focusUpdate?.trim()?.takeIf(String::isNotEmpty) }.firstOrNull()
                focus to user?.takeUnless { it.isQueuedInOutbox || it.isOptimisticLocal }?.createdAtEpochMs
            }.distinctUntilChanged()
        }.collectAsStateWithLifecycle(initialValue = Pair<String?, Long?>(null, null))
        val rowState = runningRowState(summary)
        // Only a row whose computer is late says when it last heard from it.
        val now = if (rowState == HomeRunningRowState.LIVE) null else LocalPageNow.current
        fun lateSubtitle(style: UeTime.Style): String? =
            rowState.subtitle(now?.ago(summary.updatedAtEpochMs, lang, style).orEmpty(), lang)
        val saysWhen = rowState != HomeRunningRowState.OFFLINE && now?.isKnown(summary.updatedAtEpochMs) == true
        HomeNeedsYouSegmentedRow(
            coordinator = coordinator,
            menu = rowMenu,
            rowKey = homeRowKey(summary, inSheet),
            summary = summary,
            title = coordinator.displayTitleForSummary(summary),
            subtitle = lateSubtitle(UeTime.Style.LINE)
                ?: HomeRowLine.running(runningWork(summary, activity.first), placeOf(summary)),
            spokenSubtitle = if (saysWhen) lateSubtitle(UeTime.Style.VOICE) else null,
            seconds = homeSeconds,
            startedAt = activity.second?.takeIf { rowState.showsElapsedTime && it > 1_000_000_000_000L },
            showsRunningRing = rowState.showsRing,
            isWaiting = false,
            waitingIcon = HomeRowGlyphs.Command,
            motion = homeMotion,
            segmentPosition = pos,
            cascadeIdForTags = if (inSheet) "sheet-${summary.cascadeId}" else summary.cascadeId,
            onClick = { openHomeRow(summary.cascadeId, inSheet) },
            modifier = Modifier.testTag(if (inSheet) "sheet-running-${summary.cascadeId}" else "home-running-item-${summary.cascadeId}"),
        )
    }

    val renderUnread: @Composable (CascadeSummary, PocketIonSegmentedPosition?, Modifier, Int?) -> Unit = { summary, pos, dotModifier, launchOrder ->
        // A row on Home has its place among the marks of the launch, one in a sheet has none.
        val inSheet = launchOrder == null
        val isError = summary.status == CortexStepStatus.ERROR
        HomeUnreadSegmentedRow(
            coordinator = coordinator,
            menu = rowMenu,
            rowKey = homeRowKey(summary, inSheet),
            summary = summary,
            title = coordinator.displayTitleForSummary(summary),
            subtitle = HomeRowLine.unread(summary, placeOf(summary), lang),
            isError = isError,
            segmentPosition = pos,
            launchOrder = launchOrder,
            dotModifier = dotModifier,
            onClick = {
                openHomeRow(summary.cascadeId, inSheet)
            },
            modifier = Modifier.testTag(
                if (inSheet) "sheet-unread-${summary.cascadeId}" else "home-unread-item-${summary.cascadeId}",
            ),
        )
    }

    val approveButton: @Composable (Modifier, Boolean) -> Unit = { buttonModifier, inSheet ->
        val isOff = waitingBreakdown.button.isOff && !isApproveButtonBusy
        HomeApproveButton(
            state = { approvals.button },
            buttonState = waitingBreakdown.button,
            motion = homeMotion,
            offReason = if (isOff) waitingBreakdown.offlineReason?.shortText(lang) else null,
            isWide = inSheet,
            onClick = {
                if (isOff) {
                    waitingBreakdown.offlineReason?.let { handleOffApproveTap(it, inSheet = inSheet) }
                } else {
                    launchBatchApprovals(targetSummaries = waitingApprovalSummaries, isSingleRetry = false)
                }
            },
            modifier = buttonModifier,
        )
    }

    val renderMore: @Composable (HomeListSection, HomeListEntry.More, PocketIonSegmentedPosition, Int) -> Unit =
        { section, more, pos, index ->
            val mark by remember(approvals, section.list, more) {
                derivedStateOf {
                    if (section.list == HomeList.WAITING) {
                        homeMarkOfAll(more.rows.map { approvals.markOf(it.cascadeId) })
                    } else {
                        null
                    }
                }
            }
            val n = more.rows.size
            val waitingOverflow = if (section.list == HomeList.WAITING) {
                HomeListActionLabel.waitingOverflow(
                    total = n,
                    offline = more.rows.count { it.cascadeId in waitingBreakdown.offlineIds },
                    language = lang,
                )
            } else {
                null
            }
            PocketIonListRow(
                title = when (section.list) {
                    HomeList.WAITING -> waitingOverflow?.fullText ?: UeWords.moreWaiting(n, lang)
                    HomeList.UNREAD -> tr("$n more unread", "还有 $n 项未读")
                    HomeList.RUNNING -> tr("$n more running", "还有 $n 项运行中")
                },
                rhythm = PocketIonRowRhythm.ANDROID_M3,
                segmentPosition = pos,
                trailingContent = { if (mark == null) HomeRowChevron(contentDescription = null) },
                onClick = {
                    // After Mark all read there is nothing left to list.
                    if (section.wave == null) openList = section.list
                },
                modifier = Modifier.testTag(
                    when (section.list) {
                        HomeList.WAITING -> "home-needs-approval-overflow"
                        HomeList.UNREAD -> "home-unread-overflow"
                        HomeList.RUNNING -> "home-running-overflow"
                    },
                ),
                leadingContent = {
                    when (section.list) {
                        HomeList.WAITING -> HomeWaitingMark(
                            mark = mark,
                            motion = homeMotion,
                            spinnerTag = "home-needs-approval-overflow-spinner",
                        ) {
                            PocketIonLeadingIconBox(slot = PocketIonAccentSlot.NEUTRAL) {
                                StatusDot(
                                    color = if (waitingOverflow?.isAllOffline == true) colors.inkMuted else colors.slotAmber,
                                    size = style.metrics.statusDotSize,
                                    glow = false,
                                )
                            }
                        }
                        HomeList.UNREAD -> PocketIonLeadingIconBox(slot = PocketIonAccentSlot.NEUTRAL) {
                            StatusDot(
                                color = colors.slotEmerald,
                                size = HomeUnreadDotSize,
                                glow = false,
                                modifier = section.wave.dotModifier(index, homeMotion),
                            )
                        }
                        HomeList.RUNNING -> HomeRunningMark(
                            showsRing = more.rows.any { runningRowState(it).showsRing },
                            motion = homeMotion,
                            ringTint = colors.inkSecondary,
                            ringTag = "home-running-overflow-ring",
                            dotTag = "home-running-overflow-dot",
                        )
                    }
                },
            )
        }

    val homeSection: @Composable (HomeListSection) -> Unit = { section ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (section.list == HomeList.WAITING) {
                        Modifier.pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitPointerEvent(PointerEventPass.Initial)
                                if (down.changes.any { it.pressed }) {
                                    waitingTouchHeld = currentWaitingRows
                                    try {
                                        do {
                                            val event = awaitPointerEvent(PointerEventPass.Initial)
                                        } while (event.changes.any { it.pressed })
                                    } finally {
                                        waitingTouchHeld = null
                                    }
                                }
                            }
                        }
                    } else {
                        Modifier
                    },
                ),
            verticalArrangement = Arrangement.spacedBy(spacing.androidSegmentedRowGap),
        ) {
            when (section.list) {
                HomeList.WAITING -> HomeListHead(
                    title = UeWords.needsYou(LocalAppLanguage.current),
                    count = section.count,
                    countColor = if (waitingBreakdown.hasAnyReachable) colors.slotAmberText else colors.inkMuted,
                    titleModifier = Modifier.testTag("home-needs-approval-count"),
                    action = {
                        AnimatedVisibility(
                            visible = section.hasAction,
                            enter = if (homeMotion == HomeMotion.NONE) {
                                EnterTransition.None
                            } else {
                                fadeIn(tween(HomeListTiming.changeInMs(homeMotion)))
                            },
                            exit = if (homeMotion == HomeMotion.NONE) {
                                ExitTransition.None
                            } else {
                                fadeOut(tween(HomeListTiming.changeOutMs(homeMotion)))
                            },
                        ) {
                            approveButton(Modifier.testTag("btn-approve-all-home"), false)
                        }
                    },
                )
                HomeList.UNREAD -> HomeListHead(
                    title = UeConversationState.UNREAD.voice(LocalAppLanguage.current).orEmpty(),
                    count = section.count,
                    countColor = colors.slotEmeraldText,
                    titleModifier = Modifier.testTag("home-unread-count"),
                    action = {
                        HomeMarkReadButton(
                            isRead = section.wave != null,
                            motion = homeMotion,
                            onClick = {
                                // The store writes at once; only the picture takes its time.
                                if (homeMotion != HomeMotion.NONE) readWave.start(unreadSummaries)
                                coordinator.markHomeUnreadReadWithUndo(unreadSummaries)
                            },
                            modifier = Modifier.testTag("btn-mark-all-read-home"),
                        )
                    },
                )
                HomeList.RUNNING -> HomeListHead(
                    title = UeConversationState.RUNNING.voice(LocalAppLanguage.current).orEmpty(),
                    count = section.count,
                    countColor = colors.inkMuted,
                    titleModifier = Modifier.testTag("home-running-count"),
                )
            }
            HomeFoldingColumn(
                items = section.entries,
                idOf = { it.id },
                motion = homeMotion,
                gap = spacing.androidSegmentedRowGap,
            ) { entry, index, count ->
                val pos = PocketIonSegmentedPosition.forIndex(index, count)
                when (entry) {
                    is HomeListEntry.Row -> when (section.list) {
                        HomeList.WAITING -> renderWaiting(entry.summary, pos, index, false)
                        HomeList.UNREAD -> renderUnread(
                            entry.summary,
                            pos,
                            section.wave.dotModifier(index, homeMotion),
                            section.launchOrder + index,
                        )
                        HomeList.RUNNING -> renderRunning(entry.summary, pos, false)
                    }
                    is HomeListEntry.More -> renderMore(section, entry, pos, index)
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            PocketIonTopAppBar(
                title = "",
                titleStaysInBar = true,
                modifier = Modifier.antigravityDismissKeyboardOnTap(),
                navigationIcon = {
                    IconButton(
                        onClick = onOpenSidebar,
                        modifier = Modifier
                            .size(AntigravityDesignTokens.MinTouchTarget)
                            .testTag("btn-sidebar"),
                    ) {
                        Box {
                            Icon(
                                imageVector = Icons.Rounded.Menu,
                                contentDescription = tr("Open sidebar", "打开侧边栏"),
                                tint = colors.inkReading,
                                modifier = Modifier.size(style.iconSizes.androidBar),
                            )
                            if (hasFailedSend) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 2.dp, y = (-2).dp)
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(colors.statusError)
                                        .testTag("sidebar-trigger-failed-dot"),
                                )
                            }
                        }
                    }
                },
                titleContent = {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        // Anchor `DropdownMenu` directly to this fixed-bounds center slot instead of
                        // a wrap-content wrapper around the pill so live host status changes ("All Hosts"
                        // ↔ "All Hosts · Syncing/Offline") never shift the open popup horizontally.
                        var lastPassiveRecoveryAtMs by remember { mutableStateOf(0L) }
                        DisposableEffect(hostMenuExpanded) {
                            coordinator.setHostPickerVisible(hostMenuExpanded)
                            onDispose {
                                if (hostMenuExpanded) {
                                    coordinator.setHostPickerVisible(false)
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = AntigravityDesignTokens.MinTouchTarget)
                                .clickable {
                                    hostMenuExpanded = true
                                    if (!coordinator.isVerificationMode && connectionState.hasPairedBackend) {
                                        val nowMs = currentTimeMillis()
                                        val shouldAccelerateBackoff =
                                            connectionState.lifecyclePhase is ConnectionLifecyclePhase.OfflineBackoff &&
                                                connectionState.isDeviceNetworkReachable &&
                                                !connectionState.requiresCloudSignIn &&
                                                !connectionState.isConnecting &&
                                                (nowMs - lastPassiveRecoveryAtMs) >= 3_000L
                                        if (shouldAccelerateBackoff) {
                                            lastPassiveRecoveryAtMs = nowMs
                                        }
                                        scope.launch {
                                            try {
                                                if (shouldAccelerateBackoff) {
                                                    coordinator.reconnectNow()
                                                } else {
                                                    coordinator.refreshAvailableRelayHostsIfStale(
                                                        minIntervalMs = 5_000L,
                                                        verifyEndToEnd = false,
                                                    )
                                                }
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (_: Throwable) {
                                                // Best-effort live host status refresh when opening switcher.
                                            }
                                        }
                                    }
                                }
                                .semantics { stateDescription = shownStatus.selectedHostStatusText(lang) }
                                .testTag("host-switcher-pill"),
                            contentAlignment = Alignment.Center,
                        ) {
                            val hostSlot = shownStatus.hostStatusSlot()
                            // The ion doesn't go through the colours of a computer that nobody has asked yet.
                            val isRingAtLaunch = shownStatus.hostPillMark == PocketIonHostMark.RING ||
                                connectionState.isFirstTryOpen(isStoreRead)
                            PocketIonHostPill(
                                name = if (shownStatus.reason == HostStatusReason.NO_NETWORK) UeWords.noNetwork(lang) else hostName,
                                spokenName = hostName,
                                word = shownStatus.hostPillWord(lang),
                                mark = shownStatus.hostPillMark,
                                slot = hostSlot,
                                markModifier = Modifier.launchMark(
                                    color = if (isRingAtLaunch) launchRingColor() else hostSlot.fillColor(colors),
                                    order = 0,
                                    kind = if (isRingAtLaunch) LaunchMarkKind.ICON else LaunchMarkKind.DOT,
                                ),
                                steadyWords = steadyHostPillWords(lang),
                                switchLabel = if (showHostChevron) UeWords.switchComputer(lang) else null,
                                allowsHalo = !rememberIsSavingPower().value,
                                animated = !coordinator.isPictureMode,
                            )
                        }

                        DropdownMenu(
                            expanded = hostMenuExpanded,
                            onDismissRequest = { hostMenuExpanded = false },
                            containerColor = MaterialTheme.antigravityColors.surfaceMenu,
                            shape = RoundedCornerShape(style.radii.card),
                        ) {
                            if (shownStatus.state == HostShown.OFFLINE) {
                                var menuRemainingSec by remember(hostMenuExpanded, connectionState.nextReconnectAtEpochMs) {
                                    mutableStateOf(
                                        connectionState.nextReconnectAtEpochMs?.let { nextAt ->
                                            ceil((nextAt - currentTimeMillis()).coerceAtLeast(0L) / 1000.0).toInt()
                                        },
                                    )
                                }
                                LaunchedEffect(hostMenuExpanded, connectionState.nextReconnectAtEpochMs) {
                                    val targetAt = connectionState.nextReconnectAtEpochMs ?: return@LaunchedEffect
                                    var rem = ceil((targetAt - currentTimeMillis()).coerceAtLeast(0L) / 1000.0).toInt()
                                    menuRemainingSec = rem
                                    while (hostMenuExpanded && rem > 0) {
                                        delay(1_000L)
                                        val wallRem = ceil((targetAt - currentTimeMillis()).coerceAtLeast(0L) / 1000.0).toInt()
                                        rem = minOf(rem - 1, wallRem).coerceAtLeast(0)
                                        menuRemainingSec = rem
                                    }
                                }
                                val isZh = (lang == AppLanguage.ZH_HANS)
                                val offlineReason = ConnectionErrorWords.reason(
                                    note = connectionState.errorText,
                                    isDeviceNetworkReachable = connectionState.isDeviceNetworkReachable,
                                    requiresCloudSignIn = connectionState.requiresCloudSignIn,
                                    language = lang,
                                )
                                val retrySuffix = if (connectionState.isDeviceNetworkReachable && !connectionState.requiresCloudSignIn) {
                                    val remSec = menuRemainingSec
                                        ?: (connectionState.lifecyclePhase as? ConnectionLifecyclePhase.OfflineBackoff)?.let { phase ->
                                            ceil(phase.nextRetrySeconds).toInt()
                                        }
                                    remSec?.let {
                                        " · " + ConnectionPowerPolicy.formatRetryCountdownLabel(it, isChinese = isZh)
                                    }.orEmpty()
                                } else {
                                    ""
                                }
                                Text(
                                    text = "$offlineReason$retrySuffix",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.inkSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .padding(horizontal = spacing.s12, vertical = spacing.s6)
                                        .testTag("host-menu-offline-reason"),
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (connectionState.requiresCloudSignIn) {
                                                UeWords.signInToGoogle(lang)
                                            } else {
                                                UeWords.reconnect(lang)
                                            },
                                            color = colors.accentPeriwinkle,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            tint = colors.accentPeriwinkle,
                                        )
                                    },
                                    onClick = {
                                        hostMenuExpanded = false
                                        if (connectionState.requiresCloudSignIn) {
                                            onOpenReSignIn()
                                            return@DropdownMenuItem
                                        }
                                        scope.launch {
                                            try {
                                                coordinator.reconnectNow()
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (_: Throwable) {
                                                // Error state is reflected in connectionState.
                                            }
                                            if (coordinator.connectionState.value.requiresCloudSignIn) {
                                                onOpenReSignIn()
                                            }
                                        }
                                    },
                                    modifier = Modifier.testTag("host-option-reconnect"),
                                )
                                HorizontalDivider(color = colors.subtleDivider)
                            }
                            val isAllHostsSelected = hostScope is AgentsHostFilterScope.AllHosts
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        UeWords.allComputers(lang),
                                        color = colors.inkReading,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (isAllHostsSelected) Icons.Rounded.Layers else Icons.Outlined.Layers,
                                        contentDescription = null,
                                        tint = hostScopeMenuIconTint(colors = colors, isSelected = isAllHostsSelected),
                                    )
                                },
                                onClick = {
                                    val clickedAt = coordinator.deviceSwitchTelemetry.nowMs()
                                    if (!isAllHostsSelected) haptics.changed()
                                    hostMenuExpanded = false
                                    coordinator.selectHostScope(
                                        targetScope = AgentsHostFilterScope.AllHosts,
                                        entryPoint = DeviceSwitchEntryPoint.HOME_MENU,
                                        clickedAtMonotonicMs = clickedAt,
                                    )
                                },
                                modifier = Modifier
                                    .testTag("host-option-all")
                                    .semantics { selected = isAllHostsSelected },
                            )
                            val isCloudSelected = hostScope is AgentsHostFilterScope.AntigravityCloud
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        UeWords.cloud(lang),
                                        color = colors.inkReading,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (isCloudSelected) SolidGlyphs.Cloud else Icons.Outlined.Cloud,
                                        contentDescription = null,
                                        tint = hostScopeMenuIconTint(colors = colors, isSelected = isCloudSelected),
                                    )
                                },
                                onClick = {
                                    val clickedAt = coordinator.deviceSwitchTelemetry.nowMs()
                                    if (!isCloudSelected) haptics.changed()
                                    hostMenuExpanded = false
                                    coordinator.selectHostScope(
                                        targetScope = AgentsHostFilterScope.AntigravityCloud,
                                        entryPoint = DeviceSwitchEntryPoint.HOME_MENU,
                                        clickedAtMonotonicMs = clickedAt,
                                    )
                                },
                                modifier = Modifier
                                    .testTag("host-option-cloud")
                                    .semantics { selected = isCloudSelected },
                            )
                            pairedLocalHosts.forEach { host ->
                                val isSelectedHost = hostScope is AgentsHostFilterScope.LocalHost &&
                                    (hostScope.id == host.instanceId || (hostScope.id.isBlank() && hostScope.name == host.hostname))
                                val status = shownHostStatus(AgentsHostFilterScope.LocalHost(host.instanceId, host.hostname))
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(
                                                host.hostname,
                                                color = colors.inkReading,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            val stateLabel = status.hostStatusText(lang)
                                            Text(
                                                text = stateLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = status.hostStatusSlot().fillColor(colors),
                                                maxLines = 1,
                                            )
                                        }
                                    },
                                    leadingIcon = {
                                        HostDeviceMenuIcon(
                                            status = status,
                                            isSelected = isSelectedHost,
                                        )
                                    },
                                    onClick = {
                                        val clickedAt = coordinator.deviceSwitchTelemetry.nowMs()
                                        if (!isSelectedHost) haptics.changed()
                                        hostMenuExpanded = false
                                        coordinator.selectHostScope(
                                            targetScope = AgentsHostFilterScope.LocalHost(host.instanceId, host.hostname),
                                            entryPoint = DeviceSwitchEntryPoint.HOME_MENU,
                                            clickedAtMonotonicMs = clickedAt,
                                        )
                                    },
                                    modifier = Modifier
                                        .testTag("host-option-${host.instanceId}")
                                        .semantics { selected = isSelectedHost },
                                )
                            }
                        }
                    }
                },
                actions = {
                    if (showSearchAction) {
                        IconButton(
                            onClick = { isSearchOpen = true },
                            modifier = Modifier
                                .size(AntigravityDesignTokens.MinTouchTarget)
                                .testTag("btn-search"),
                        ) {
                            Icon(
                                imageVector = LineGlyphs.Search,
                                contentDescription = UeWords.searchConversations(lang),
                                tint = colors.inkReading,
                                modifier = Modifier.size(style.iconSizes.androidBar),
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.size(AntigravityDesignTokens.MinTouchTarget))
                    }
                },
            )

            KeyboardFriendlyBox(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) { homeOverlayCanvasHeightPx ->
                    Column(modifier = Modifier.fillMaxSize()) {
                        val approvalCount = waitingApprovalSummaries.size
                        val unreadCount = unreadSummaries.size
                        val runningCount = runningSummaries.size
                        // What the lists show. A list that was just approved or read stays until its picture is done;
                        // the numbers above are the store's.
                        val rowBudget = HomeSectionRowBudget.allocate(
                            needsYouCount = waitingRows.size,
                            unreadCount = unreadRows.size,
                            runningCount = runningCount,
                        )
                        val waitingEntries = remember(waitingRows, rowBudget.needsYouLimit) {
                            homeListEntries(waitingRows, rowBudget.needsYouLimit)
                        }
                        val unreadEntries = remember(unreadRows, rowBudget.unreadLimit) {
                            homeListEntries(unreadRows, rowBudget.unreadLimit)
                        }
                        val runningEntries = remember(runningSummaries, rowBudget.runningLimit) {
                            homeListEntries(runningSummaries, rowBudget.runningLimit)
                        }
                        LaunchedEffect(readWave, readWave.isRunning) {
                            if (readWave.isRunning) readWave.run(dots = unreadEntries.size, motion = homeMotion)
                        }
                        val visibleUnreadIds = remember(unreadSummaries, rowBudget.unreadLimit) {
                            unreadSummaries.take(rowBudget.unreadLimit).map { it.cascadeId }
                        }
                        LaunchedEffect(visibleUnreadIds, connectionState.isConnected, coordinator.isVerificationMode) {
                            if (coordinator.isVerificationMode || !connectionState.isConnected || visibleUnreadIds.isEmpty()) {
                                return@LaunchedEffect
                            }
                            delay(150L)
                            coordinator.prioritizeConversationPreloads(visibleUnreadIds)
                        }
                        val homeSections = buildList {
                            if (waitingEntries.isNotEmpty()) {
                                add(
                                    HomeListSection(
                                        list = HomeList.WAITING,
                                        entries = waitingEntries,
                                        count = approvalCount,
                                        hasAction = showApproveButton,
                                    ),
                                )
                            }
                            if (unreadEntries.isNotEmpty()) {
                                add(
                                    HomeListSection(
                                        list = HomeList.UNREAD,
                                        entries = unreadEntries,
                                        count = unreadCount,
                                        wave = readWave.takeIf { it.isRunning },
                                        launchOrder = 1 + waitingEntries.count { it is HomeListEntry.Row },
                                    ),
                                )
                            }
                            if (runningEntries.isNotEmpty()) {
                                add(HomeListSection(list = HomeList.RUNNING, entries = runningEntries, count = runningCount))
                            }
                        }
                        val isGreetingSmall = showNeedsApprovalBanner && homeSections.size >= 2
                        // The first picture is already the right one: nothing moves until Home has its first data or the
                        // launch picture has opened on a Home without it, and nothing moves between two computers.
                        val isHomeSettled = syncState.summaries.isNotEmpty() || syncState.lastSyncedAtEpochMs > 0L ||
                            launchMotion?.hasGone == true
                        val homeSettleKey = hostScope to isHomeSettled
                        val homeScrollState = rememberScrollState()

                        // Material 3 / M3 Expressive native pull-to-refresh wrapping the scrollable Home canvas
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .pullToRefresh(
                                    isRefreshing = isHomePullRefreshing,
                                    state = homePullRefreshState,
                                    enabled = isHomePullToRefreshEnabled && !isHomeAutocompleteOpen,
                                    onRefresh = ::triggerHomePullRefresh,
                                )
                                .testTag("home-pull-refresh"),
                        ) {
                            // The canvas is never shorter than what is visible of it.
                            Box(
                                propagateMinConstraints = true,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(homeScrollState)
                                    .antigravityDismissKeyboardOnTap(
                                        enabled = !isHomeAutocompleteOpen,
                                    ),
                            ) {
                                HomeCanvas(
                                    isSmall = isGreetingSmall,
                                    greeting = if (showGreeting) {
                                        val greetingDisplayName = if (coordinator.isVerificationMode) {
                                            connectionState.userDisplayName ?: "Alex"
                                        } else {
                                            connectionState.userDisplayName
                                        }
                                        HomeGreetingText(
                                            hello = remember(greetingDisplayName, lang) {
                                                UserGreetingFormatter.homeHeroGreeting(greetingDisplayName, language = lang)
                                            },
                                            headline = tr(
                                                "I’m PocketIon, your Personal Dev Agent.",
                                                "我是 PocketIon，你的个人助理。",
                                            ),
                                        )
                                    } else {
                                        null
                                    },
                                    motion = homeMotion,
                                    settleKey = homeSettleKey,
                                    banners = {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.s16),
                                        verticalArrangement = Arrangement.spacedBy(spacing.s6),
                                    ) {
                                        // A banner that can be tapped is as high as its touch area, else it is drawn in the middle of it.
                                        if (connectionState.isDemoMode) {
                                            Surface(
                                                onClick = onExitDemoMode,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(bottom = spacing.s4)
                                                    .heightIn(min = AntigravityDesignTokens.MinTouchTarget)
                                                    .testTag("home-demo-mode-banner"),
                                                shape = RoundedCornerShape(style.radii.card),
                                                color = colors.surfaceCard,
                                                border = BorderStroke(1.dp, colors.accentPeriwinkle.copy(alpha = 0.35f)),
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = spacing.s16, vertical = spacing.s12),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                                                ) {
                                                    StatusDot(color = colors.accentPeriwinkle, size = 8.dp, glow = false)
                                                    Text(
                                                        text = tr(
                                                            "Offline demo · Sample data",
                                                            "离线演示 · 示例数据",
                                                        ),
                                                        style = style.typography.bodyMedium.copy(
                                                            fontWeight = FontWeight.Medium,
                                                        ),
                                                        color = colors.inkReading,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                    Text(
                                                        text = UeWords.pairComputer(lang),
                                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                        color = colors.accentPeriwinkle,
                                                        modifier = Modifier.testTag("btn-exit-demo-mode"),
                                                    )
                                                    Icon(
                                                        imageVector = LineGlyphs.ChevronRight,
                                                        contentDescription = null,
                                                        tint = colors.accentPeriwinkle,
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                }
                                            }
                                        }

                                        if (shouldShowHomeCloudReauthBanner(
                                                isVerificationMode = coordinator.isVerificationMode,
                                                connectionState = connectionState,
                                                isConnectingToHost = isConnectingToHost,
                                            )
                                        ) {
                                            Surface(
                                                onClick = onOpenReSignIn,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(bottom = spacing.s6)
                                                    .heightIn(min = AntigravityDesignTokens.MinTouchTarget)
                                                    .testTag("home-google-reauth-banner"),
                                                shape = RoundedCornerShape(style.radii.card),
                                                color = colors.surfaceAmberTint,
                                                border = BorderStroke(1.dp, colors.statusWaiting.copy(alpha = 0.35f)),
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = spacing.s16, vertical = spacing.s12),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                                                ) {
                                                    StatusDot(color = colors.statusWaiting, size = 8.dp, glow = false)
                                                    Text(
                                                        text = tr(
                                                            "Google sign-in expired · Tap to sign in again",
                                                            "Google 登录已过期 · 点击重新登录",
                                                        ),
                                                        style = style.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                                        color = colors.inkReading,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                    Icon(
                                                        imageVector = LineGlyphs.ChevronRight,
                                                        contentDescription = null,
                                                        tint = colors.accentPeriwinkle,
                                                        modifier = Modifier.size(20.dp),
                                                    )
                                                }
                                            }
                                        }

                                    }
                                    },
                                    lists = {
                                        if (!isHomeAutocompleteOpen && showNeedsApprovalBanner) {
                                            key(homeSettleKey) {
                                                HomeFoldingColumn(
                                                    items = homeSections,
                                                    idOf = { it.list.name },
                                                    motion = homeMotion,
                                                    gap = spacing.androidSegmentedRowGap,
                                                    modifier = Modifier.padding(horizontal = HomeGreetingMetrics.Edge),
                                                ) { section, _, _ -> homeSection(section) }
                                            }
                                        }
                                    },
                                )
                            }

                            AntigravityPullToRefreshIndicator(
                                state = homePullRefreshState,
                                isRefreshing = isHomePullRefreshing,
                                animated = !coordinator.isPictureMode,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .testTag("home-pull-refresh-indicator"),
                            )
                        }

                        // Unboxed Home Project/Branch Capsules + Single Machined Obsidian Composer
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = HomeGreetingMetrics.Edge)
                                .toastGround()
                                .padding(bottom = spacing.s8)
                                .onSizeChanged { size ->
                                    if (size.height > 0 && homeComposerHeightPx != size.height) {
                                        homeComposerHeightPx = size.height
                                    }
                                }
                                .testTag("home-composer-card"),
                            // The chips are 32dp in a 48dp touch target, so 4dp here is 12dp to the input box.
                            verticalArrangement = Arrangement.spacedBy(spacing.s4),
                        ) {
                        // Top project + branch lightweight capsules (step aside while @ or / list is open)
                        if (!isHomeAutocompleteOpen) {
                        HomeSelectorPillRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateContentSize(
                                    animationSpec = AntigravityMotion.Springs.defaultSpatial(
                                        reducedMotion = style.reducedMotion,
                                    ),
                                )
                                .padding(top = spacing.s8),
                            spacing = 8.dp,
                        ) {
                            ComposerTargetPill(
                                title = selectedProjectName,
                                loadingWhat = tr("project", "项目"),
                                onClick = { isProjectSheetOpen = true },
                                modifier = Modifier.testTag("home-project-picker"),
                            ) {
                                ComposerProjectMark(
                                    hasProject = selectedProject != null,
                                    isCloud = isSelectedProjectCloud,
                                )
                            }

                            AnimatedVisibility(
                                visible = selectedProject != null,
                                enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.96f, animationSpec = tween(180)),
                                exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.96f, animationSpec = tween(150)),
                            ) {
                                val projectForBranch = selectedProject
                                val selection = projectForBranch?.let { workspaceState.homeBranchSelectionByProjectId[it.id] }
                                val isCloudBranchProject = projectForBranch?.runtime == ProjectRuntimeTarget.CLOUD ||
                                    (projectForBranch != null && AntigravityCloudDetector.isCloudWorkspaceUri(projectForBranch.workspaceUri))
                                val cachedBranchSnap = projectForBranch?.let { proj ->
                                    workspaceState.repoBranchesByKey[
                                        RepoBranchesSnapshot.cacheKey(proj.workspaceUri, proj.originInstanceUuid),
                                    ] ?: workspaceState.repoBranchesByKey[
                                        RepoBranchesSnapshot.cacheKey(proj.workspaceUri, null),
                                    ]
                                }
                                val baseBranchLabel = selection?.branchName?.trim()?.takeIf { it.isNotEmpty() }
                                    ?: cachedBranchSnap?.currentBranchName
                                    ?: projectForBranch?.defaultBranchName
                                    ?: "main"
                                val newWorktreeSuffix = tr("new worktree", "新建 Worktree")
                                val localizedBranchLabel = if (!isCloudBranchProject && selection?.createNewWorktree == true) {
                                    "$baseBranchLabel · $newWorktreeSuffix"
                                } else {
                                    baseBranchLabel
                                }
                                ComposerTargetPill(
                                    title = localizedBranchLabel,
                                    onClick = { isBranchSheetOpen = true },
                                    modifier = Modifier.testTag("home-branch-picker"),
                                ) {
                                    Icon(
                                        imageVector = ChatGlyphs.Branch,
                                        contentDescription = null,
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(style.iconSizes.row),
                                    )
                                }
                            }
                        }
                        }

                        // The composer: the same box and the same row as in a conversation (`v2-ds-composer-model`)
                        ComposedOnItsOwn {
                        val homeInputFocusRequester = remember { FocusRequester() }
                        var isHomeInputFocused by remember { mutableStateOf(false) }
                        val homePrewarmOriginUuid = selectedProject?.originInstanceUuid?.takeIf { it.isNotBlank() }
                            ?: (hostScope as? AgentsHostFilterScope.LocalHost)?.id?.takeIf { it.isNotBlank() }
                        // Loads what `@`, Files, Folders, and `/` show first, once the keyboard has settled.
                        LaunchedEffect(
                            isHomeInputFocused,
                            isSelectedProjectCloud,
                            connectionState.isConnected,
                            selectedProject?.workspaceUri,
                            homePrewarmOriginUuid,
                        ) {
                            if (!isHomeInputFocused || isSelectedProjectCloud || !connectionState.isConnected) {
                                return@LaunchedEffect
                            }
                            kotlinx.coroutines.delay(dev.antigravity.android.ui.chat.COMPOSER_PREWARM_DELAY_MS)
                            coordinator.prewarmComposerContext(
                                workspaceUri = selectedProject?.workspaceUri,
                                isCloudSession = isSelectedProjectCloud,
                                instanceUuidOverride = homePrewarmOriginUuid,
                            )
                        }
                        val homeDictationHandoff = rememberDictationHandoff(homeInputFocusRequester)
                        val isHomeVoiceActive = voiceController.isVoiceSessionUiActive
                        val homeAboveChips = remember(workspaceState.attachedComposerChips) {
                            workspaceState.attachedComposerChips.filter { it.isAboveTextAttachment }
                        }
                        val hasHomeContent = !currentHomeDraft.isBlank || homeAboveChips.isNotEmpty()
                        val isHomeComposerExpanded = isHomeVoiceActive || isComposerExpandedState(
                            isInputFocused = isHomeInputFocused,
                            draftText = if (currentHomeDraft.isEmpty) "" else draftText.ifEmpty { "x" },
                            hasAttachments = homeAboveChips.isNotEmpty() || currentHomeDraft.hasNames,
                            workflowCommand = null,
                        )
                        val homeVoiceContextHint = remember(draftText, scopedSummaries) {
                            buildList {
                                draftText.trim().takeIf { it.isNotEmpty() }?.let(::add)
                                scopedSummaries.take(3)
                                    .map { it.title.trim() }
                                    .filter { it.isNotEmpty() && it != "New Conversation" }
                                    .forEach(::add)
                            }.joinToString(" ").ifBlank { null }
                        }

                        val placeholderCopy = tr(
                            "Ask anything, @ files, / actions",
                            "输入任何问题，@ 引用文件，/ 快捷操作",
                        )
                        val knownCommands = LocalKnownCommands.current
                        val triggerHomeAddContext: () -> Unit = {
                            keyboardController?.hide()
                            if (coordinator.isVerificationMode) {
                                onOpenAddContext()
                            } else {
                                isAddContextOverlayOpen = true
                            }
                        }
                        val triggerHomeVoice: () -> Unit = {
                            val baseSnap = currentHomeDraft.toInlineTextSnapshot()
                            val baseCursor = currentHomeSelection.end.coerceIn(0, baseSnap.text.length)
                            voiceController.toggleRecording(
                                existingDraft = "",
                                appLanguage = lang,
                                contextTextHint = homeVoiceContextHint,
                            ) { dictatedChunk ->
                                val cleaned = dictatedChunk.trim()
                                if (cleaned.isEmpty()) {
                                    updateHomeDraft(ComposerDraft.fromInlineTextSnapshot(baseSnap), TextRange(baseCursor))
                                } else {
                                    val needsLeading = baseCursor > 0 && !baseSnap.text[baseCursor - 1].isWhitespace()
                                    val needsTrailing = baseCursor < baseSnap.text.length && !baseSnap.text[baseCursor].isWhitespace()
                                    val insertion = (if (needsLeading) " " else "") + cleaned + (if (needsTrailing) " " else "")
                                    val res = ComposerDraft.insertingTextInInlineText(baseSnap, baseCursor, insertion)
                                    updateHomeDraft(res.draft, TextRange(res.selectionStart, res.selectionEnd))
                                }
                            }
                        }

                        val openHomeModel: () -> Unit = {
                            keyboardController?.hide()
                            focusManager.clearFocus()
                            onOpenModelPicker()
                        }

                        PocketIonComposerChrome(
                            isExpanded = isHomeComposerExpanded,
                            isActive = isHomeComposerExpanded,
                            onTapEmptySpace = {
                                if (!isHomeVoiceActive) {
                                    runCatching { homeInputFocusRequester.requestFocus() }
                                    keyboardController?.show()
                                }
                            },
                            modifier = Modifier.testTag("home-composer-shell"),
                            rowModifier = if (isHomeVoiceActive) Modifier.testTag("composer-voice-recording-bar") else Modifier,
                            leading = {
                                ComposerLeadingSlot(
                                    isVoiceActive = isHomeVoiceActive,
                                    permissionPreset = activePermissionPreset,
                                    onAddContext = triggerHomeAddContext,
                                    onCancelVoice = voiceController::cancelRecordingAndRestoreDraft,
                                    addTestTag = "btn-add-context",
                                    isHighlighted = highlightAddContextButton,
                                )
                            },
                            middle = {
                                ComposerRowMiddle(
                                    isExpanded = isHomeComposerExpanded,
                                    voiceController = voiceController,
                                    model = modelPillParts,
                                    modelTestTag = "btn-model-picker",
                                    onOpenModel = openHomeModel,
                                )
                            },
                            action = {
                                ComposerActionSlot(
                                    state = ComposerActionState(
                                        hasContent = hasHomeContent,
                                        isVoiceActive = isHomeVoiceActive,
                                        isVoiceFinishing = voiceController.isFinishingForSend,
                                    ),
                                    dictationLanguage = voiceController.preferredLanguage,
                                    onSelectDictationLanguage = { chosen ->
                                        val baseSnap = currentHomeDraft.toInlineTextSnapshot()
                                        val baseCursor = currentHomeSelection.end.coerceIn(0, baseSnap.text.length)
                                        voiceController.selectLanguage(
                                            language = chosen,
                                            appLanguage = lang,
                                            existingDraft = "",
                                            contextTextHint = homeVoiceContextHint,
                                            onDraftUpdated = { dictatedChunk ->
                                                val cleaned = dictatedChunk.trim()
                                                if (cleaned.isEmpty()) {
                                                    updateHomeDraft(ComposerDraft.fromInlineTextSnapshot(baseSnap), TextRange(baseCursor))
                                                } else {
                                                    val needsLeading = baseCursor > 0 && !baseSnap.text[baseCursor - 1].isWhitespace()
                                                    val needsTrailing = baseCursor < baseSnap.text.length && !baseSnap.text[baseCursor].isWhitespace()
                                                    val insertion = (if (needsLeading) " " else "") + cleaned + (if (needsTrailing) " " else "")
                                                    val res = ComposerDraft.insertingTextInInlineText(baseSnap, baseCursor, insertion)
                                                    updateHomeDraft(res.draft, TextRange(res.selectionStart, res.selectionEnd))
                                                }
                                            },
                                        )
                                    },
                                    onDictate = triggerHomeVoice,
                                    onStopDictation = {
                                        voiceController.stopRecordingAndKeepDraft()
                                        if (!currentHomeDraft.isBlank || voiceController.confirmedTranscript.isNotBlank()) {
                                            homeDictationHandoff.start()
                                        }
                                    },
                                    onSend = {
                                        submitHomePrompt()
                                        keyboardController?.hide()
                                        focusManager.clearFocus()
                                    },
                                    dictateTestTag = "btn-voice-mode",
                                    sendTestTag = "btn-home-send",
                                )
                            },
                        ) {
                            if (!isHomeVoiceActive) {
                                ComposerAttachmentsStrip(
                                    chips = homeAboveChips,
                                    onRemoveChip = { coordinator.workspaceStore.removeComposerChip(it) },
                                    onOpenPastedText = { activeHomePastedTextChip = it },
                                    modifier = Modifier
                                        .padding(horizontal = style.metrics.composerTextInset)
                                        .padding(top = style.metrics.composerTextInset),
                                )
                            }

                            voiceController.errorMessage?.let { voiceErr ->
                                Text(
                                    text = voiceErr,
                                    style = style.typography.bodySmall,
                                    color = colors.statusWaiting,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = spacing.s16, end = spacing.s16, top = spacing.s8)
                                        .clickable { voiceController.clearError() }
                                        .testTag("home-voice-error"),
                                )
                            }

                            ComposerTextArea(
                                isExpanded = isHomeComposerExpanded,
                                isLit = homeDictationHandoff.isLit,
                                voiceController = voiceController,
                                draftText = draftText,
                                isUnderChips = homeAboveChips.isNotEmpty(),
                            ) { minHeight ->
                                ComposerInlineTextField(
                                    draft = currentHomeDraft,
                                    selection = currentHomeSelection,
                                    onDraftAndSelectionChange = { nextDraft, nextSelection ->
                                        voiceController.handleUserDraftChanged(nextDraft.plainText)
                                        updateHomeDraftFromEdit(nextDraft, nextSelection)
                                        isSlashPopupDismissed = false
                                        isSlashPopupForced = false
                                        isMentionPopupDismissed = false
                                    },
                                    isExpanded = isHomeComposerExpanded,
                                    minHeight = minHeight,
                                    placeholder = placeholderCopy,
                                    focusRequester = homeInputFocusRequester,
                                    knownCommands = knownCommands,
                                    longTextLimit = homeLongTextLimit,
                                    maxLines = COMPOSER_MAX_LINES,
                                    testTagName = "home-composer-input",
                                    onAddPastedTextChip = { coordinator.workspaceStore.addComposerChip(it) },
                                    onSelectHighlightedAutocomplete = {
                                        isHomeAutocompleteOpen && homeAutocompleteActionHolder.selectHighlighted?.invoke() == true
                                    },
                                    onDismissAutocomplete = {
                                        if (isHomeAutocompleteOpen) {
                                            isSlashPopupDismissed = true
                                            isSlashPopupForced = false
                                            isMentionPopupDismissed = true
                                            true
                                        } else {
                                            false
                                        }
                                    },
                                    onFocusChanged = { isHomeInputFocused = it },
                                    onTouched = { homeDraft.hasTouched = true },
                                )
                            }
                            if (isHomeComposerExpanded && !isHomeVoiceActive) {
                                ComposerModelLine(modelPillParts, modelTestTag = "btn-model-picker", onOpenModel = openHomeModel)
                            }
                        }
                        }
                    }
                    }

                    val effectiveHomeMentionOriginUuid = selectedProject?.originInstanceUuid?.takeIf { it.isNotBlank() }
                        ?: (hostScope as? AgentsHostFilterScope.LocalHost)?.id?.takeIf { it.isNotBlank() }

                    LaunchedEffect(
                        homeMentionContext?.query,
                        selectedProject?.workspaceUri,
                        isSelectedProjectCloud,
                        effectiveHomeMentionOriginUuid,
                        mentionSearchRetryNonce,
                    ) {
                        val ctx = homeMentionContext
                        if (ctx == null || isSelectedProjectCloud) {
                            isSearchingMentionHostFiles = false
                            mentionHostSearchResult = dev.antigravity.shared.model.WorkspaceFileSearchResult.empty
                            if (ctx == null || mentionBrowseFilter == dev.antigravity.shared.model.MentionBrowseCategory.PLUGINS) {
                                mentionBrowseFilter = null
                            }
                            return@LaunchedEffect
                        }
                        isSearchingMentionHostFiles = true
                        val searchScope = selectedProject?.workspaceUri to effectiveHomeMentionOriginUuid
                        if (mentionSearchScope != searchScope) {
                            mentionSearchScope = searchScope
                            mentionHostSearchResult = dev.antigravity.shared.model.WorkspaceFileSearchResult.empty
                        }
                        mentionHostSearchResult = try {
                            coordinator.searchWorkspaceFilesForMentionWithProgress(
                                query = ctx.query,
                                workspaceUri = selectedProject?.workspaceUri,
                                isCloudSession = isSelectedProjectCloud,
                                instanceUuidOverride = effectiveHomeMentionOriginUuid,
                                previousFiles = mentionHostSearchResult.files,
                                typingDebounceMs = if (ctx.query.isEmpty()) 0L else 180L,
                                onPartialResult = { mentionHostSearchResult = it },
                            )
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (err: Throwable) {
                            dev.antigravity.shared.model.WorkspaceFileSearchResult(
                                files = mentionHostSearchResult.files,
                                errorMessage = dev.antigravity.shared.protocol.ProtocolCompatibilityEngine.formatUserFacingRpcError(err),
                            )
                        }
                        isSearchingMentionHostFiles = false
                    }
                    val homeMentionCandidates = remember(
                        homeMentionContext,
                        isSelectedProjectCloud,
                        selectedProject?.workspaceUri,
                        mentionHostSearchResult,
                        mentionBrowseFilter,
                        syncState.summaries,
                        syncState.workspaces,
                        settingsState.customizations,
                        workspaceState.contextCandidates,
                    ) {
                        val ctx = homeMentionContext ?: return@remember emptyList()
                        coordinator.filteredMentionCandidates(
                            query = ctx.query,
                            isCloudSession = isSelectedProjectCloud,
                            workspaceUri = selectedProject?.workspaceUri.orEmpty(),
                            hostSearchFiles = mentionHostSearchResult.files,
                            activeCascadeId = "",
                            browseFilter = null,
                        )
                    }

                    val effectiveHomeHostDisplayName = selectedProject?.hostName?.takeIf { it.isNotBlank() }
                        ?: (hostScope as? AgentsHostFilterScope.LocalHost)?.name?.takeIf { it.isNotBlank() }
                        ?: connectionState.activeHost?.hostname

                    // Floating `/` Slash Command & Skill or `@` Mention Autocomplete anchored 8dp above the composer
                    if (isHomeAutocompleteOpen) {
                        val shownMention = homeMentionContext
                        val composerOffsetDp = with(density) { homeComposerHeightPx.toDp() }.coerceAtLeast(100.dp)
                        val homeOverlayCanvasHeight = with(density) { homeOverlayCanvasHeightPx.intValue.toDp() }
                        val homePopupMaxHeight = (homeOverlayCanvasHeight - composerOffsetDp - 16.dp).coerceAtLeast(120.dp)

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(bottom = composerOffsetDp)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    if (isHomeSlashPopupOpen) {
                                        isSlashPopupDismissed = true
                                        isSlashPopupForced = false
                                    } else {
                                        isMentionPopupDismissed = true
                                    }
                                }
                                .testTag("home-autocomplete-dismiss-backdrop"),
                        )

                        if (isHomeSlashPopupOpen) {
                            val canRetryHomeSlash = !isSelectedProjectCloud &&
                                !coordinator.isVerificationMode &&
                                connectionState.isConnected &&
                                !settingsState.isRefreshingSlashCommands &&
                                (settingsState.liveSlashCommands.isNullOrEmpty() || coordinator.isLastSlashCommandsFetchIncomplete())
                            SlashCommandAutocompletePopup(
                                commands = homeSlashMatches,
                                maxHeight = homePopupMaxHeight,
                                query = homeSlashQuery,
                                isLoading = !isSelectedProjectCloud && settingsState.isRefreshingSlashCommands,
                                onRetry = if (canRetryHomeSlash) {
                                    {
                                        val wsUris = selectedProject?.workspaceUri?.takeIf { it.isNotBlank() }?.let(::listOf).orEmpty()
                                        val hostOverride = selectedProject?.originInstanceUuid
                                        scope.launch {
                                            try {
                                                coordinator.refreshSlashCommands(
                                                    workspaceUris = wsUris,
                                                    instanceUuidOverride = hostOverride,
                                                    force = true,
                                                    userInitiated = true,
                                                )
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (_: Throwable) {
                                            }
                                        }
                                    }
                                } else {
                                    null
                                },
                                onSelectCommand = { cmd ->
                                    isSlashPopupForced = false
                                    if (cmd.insertsDraftOnSelection || !handleHomeClientSlashAction(cmd)) {
                                        pickHomeCommand(cmd)
                                    }
                                },
                                onTopCommandChanged = { topCmd ->
                                    homeAutocompleteActionHolder.selectHighlighted = topCmd?.let { cmd ->
                                        {
                                            isSlashPopupForced = false
                                            if (cmd.insertsDraftOnSelection || !handleHomeClientSlashAction(cmd)) {
                                                pickHomeCommand(cmd)
                                            }
                                            true
                                        }
                                    }
                                },
                                onDismiss = {
                                    isSlashPopupDismissed = true
                                    isSlashPopupForced = false
                                },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = 8.dp,
                                        bottom = composerOffsetDp + 8.dp,
                                    ),
                            )
                        } else if (shownMention != null) {
                            MentionAutocompletePopup(
                                query = shownMention.query,
                                candidates = homeMentionCandidates,
                                isCloudSession = isSelectedProjectCloud,
                                isSearchingHostFiles = isSearchingMentionHostFiles,
                                hostSearchUnsupportedMessage = mentionHostSearchResult.unsupportedMessage,
                                hostSearchErrorMessage = mentionHostSearchResult.errorMessage,
                                hostDisplayName = effectiveHomeHostDisplayName,
                                maxHeight = homePopupMaxHeight,
                                onSelectCandidate = { candidate ->
                                    pickHomeMention(candidate)
                                },
                                isGoogleDriveEnabled = isGoogleDriveEnabled,
                                onSelectGoogleDrive = {
                                    if (isGoogleDriveEnabled) {
                                        val snap = currentHomeDraft.toInlineTextSnapshot()
                                        val trigger = ComposerDraft.activeTriggerInInlineText(snap, currentHomeSelection.end)
                                        val res = if (trigger is ActiveComposerTrigger.Mention) {
                                            val stripped = snap.text.removeRange(trigger.start, trigger.endExclusive)
                                            val delta = -(trigger.endExclusive - trigger.start)
                                            val newSpans = snap.spans.mapNotNull { span ->
                                                when {
                                                    span.endExclusive <= trigger.start -> span
                                                    span.start >= trigger.endExclusive -> span.copy(start = span.start + delta, endExclusive = span.endExclusive + delta)
                                                    else -> null
                                                }
                                            }
                                            ComposerDraft.insertingTextInInlineText(
                                                dev.antigravity.shared.model.InlineTextSnapshot(stripped, newSpans),
                                                trigger.start,
                                                "@drive:",
                                            )
                                        } else {
                                            ComposerDraft.insertingTextInInlineText(snap, currentHomeSelection.end, "@drive:")
                                        }
                                        updateHomeDraft(res.draft, TextRange(res.selectionStart, res.selectionEnd))
                                        isMentionPopupDismissed = false
                                    } else {
                                        isMentionPopupDismissed = true
                                        keyboardController?.hide()
                                        onOpenCustomizations()
                                    }
                                },
                                onTopCandidateChanged = { topCandidate ->
                                    homeAutocompleteActionHolder.selectHighlighted = topCandidate?.let { candidate ->
                                        {
                                            pickHomeMention(candidate)
                                            true
                                        }
                                    }
                                },
                                onDismiss = { isMentionPopupDismissed = true },
                                onRetryHostSearch = { mentionSearchRetryNonce += 1 },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(
                                        start = 16.dp,
                                        end = 16.dp,
                                        top = 8.dp,
                                        bottom = composerOffsetDp + 8.dp,
                                    ),
                            )
                        }
                    }
            }
        }

        openList?.let { section ->
            HomeSectionSheet(
                section = section,
                summaries = when (section) {
                    HomeList.WAITING -> waitingRows
                    HomeList.UNREAD -> unreadSummaries
                    HomeList.RUNNING -> runningSummaries
                },
                count = when (section) {
                    HomeList.WAITING -> waitingApprovalSummaries.size
                    HomeList.UNREAD -> unreadSummaries.size
                    HomeList.RUNNING -> runningSummaries.size
                },
                // Mark all read stays on Home; only Needs you has its full-width button pinned under the list.
                pinned = if (section == HomeList.WAITING && showApproveButton) {
                    {
                        HomeWaitingSheetPinned(
                            breakdown = waitingBreakdown,
                            isBatchRunning = isApproveButtonBusy,
                            onSignInClick = {
                                openList = null
                                onOpenReSignIn()
                            },
                            button = { approveButton(Modifier.testTag("btn-approve-all-sheet"), true) },
                        )
                    }
                } else {
                    null
                },
                isAsking = rowMenu.isAsking,
                // Inside the sheet's window, or they would open behind it.
                dialogs = { ConversationRowMenuDialogs(coordinator, rowMenu) },
                onDismiss = { openList = null },
            ) { summary, index ->
                when (section) {
                    HomeList.WAITING -> renderWaiting(summary, null, index, true)
                    HomeList.UNREAD -> renderUnread(summary, null, Modifier, null)
                    HomeList.RUNNING -> renderRunning(summary, null, true)
                }
            }
        }
        if (openList == null) ConversationRowMenuDialogs(coordinator, rowMenu)

        activeHomePastedTextChip?.let { chip ->
            val decoded = chip.decodedPastedText().orEmpty()
            val card = dev.antigravity.shared.model.LongTextCard(
                index = 0,
                text = decoded,
                title = chip.label,
                size = dev.antigravity.shared.model.LongText.size(decoded, lineThreshold = homeLongTextLimit),
                layout = dev.antigravity.shared.model.LongText.layout(decoded, monoLineThreshold = homeLongTextLimit),
            )
            dev.antigravity.android.ui.chat.LongTextViewerOverlay(
                presentation = dev.antigravity.android.ui.chat.LongTextViewerPresentation(
                    sourceId = "home-paste-${chip.id}",
                    card = card,
                ),
                onDismiss = { activeHomePastedTextChip = null },
                onEdit = {
                    coordinator.workspaceStore.removeComposerChip(chip.id)
                    val merged = if (currentHomeDraft.isBlank) {
                        ComposerDraft.plain(decoded)
                    } else {
                        ComposerDraft.of(listOf(ComposerDraftPart.Text("$decoded\n\n")) + currentHomeDraft.parts)
                    }
                    updateHomeDraft(merged)
                    activeHomePastedTextChip = null
                },
            )
        }

        if (isAddContextOverlayOpen) {
            AddContextSheetScreen(
                coordinator = coordinator,
                onDismiss = { isAddContextOverlayOpen = false },
                isCloudSessionOverride = isSelectedProjectCloud,
                isNewConversationContext = true,
                workspaceUriOverride = selectedProject?.workspaceUri.orEmpty(),
                instanceUuidOverride = selectedProject?.originInstanceUuid,
                onInsertInlineNames = { refs ->
                    var snap = currentHomeDraft.toInlineTextSnapshot()
                    var cursor = currentHomeSelection.end
                    val touched = homeDraft.hasTouched
                    for (ref in refs) {
                        val res = ComposerDraft.insertingFromSheetInInlineText(snap, cursor, touched, ref)
                        snap = res.snapshot
                        cursor = res.selectionEnd
                    }
                    updateHomeDraft(ComposerDraft.fromInlineTextSnapshot(snap), TextRange(cursor))
                },
                onTriggerMentions = { token ->
                    isSlashPopupForced = false
                    val snap = currentHomeDraft.toInlineTextSnapshot()
                    val c = currentHomeSelection.end.coerceIn(0, snap.text.length)
                    val needsSpace = c > 0 && !snap.text[c - 1].isWhitespace()
                    val res = ComposerDraft.insertingTextInInlineText(snap, c, (if (needsSpace) " " else "") + token)
                    updateHomeDraft(res.draft, TextRange(res.selectionStart, res.selectionEnd))
                    isMentionPopupDismissed = false
                },
                onTriggerActions = {
                    isMentionPopupDismissed = true
                    isSlashPopupDismissed = false
                    val snap = currentHomeDraft.toInlineTextSnapshot()
                    val c = currentHomeSelection.end.coerceIn(0, snap.text.length)
                    val needsSpace = c > 0 && !snap.text[c - 1].isWhitespace()
                    val res = ComposerDraft.insertingTextInInlineText(snap, c, if (needsSpace) " /" else "/")
                    updateHomeDraft(res.draft, TextRange(res.selectionStart, res.selectionEnd))
                    isSlashPopupForced = false
                },
                onActivateBrowserWorkflow = {
                    val ref = ComposerNameRef.fromCommandToken("/browser", coordinator.knownCommands())
                        ?: ComposerNameRef(
                            kind = dev.antigravity.shared.model.PromptCapsuleKind.SLASH_COMMAND,
                            label = "/browser",
                            address = "browser",
                            scopeKind = dev.antigravity.shared.model.ContextScopeKind.SLASH_COMMAND,
                        )
                    val snap = currentHomeDraft.toInlineTextSnapshot()
                    val res = ComposerDraft.insertingFromSheetInInlineText(
                        snap,
                        currentHomeSelection.end,
                        homeDraft.hasTouched,
                        ref,
                    )
                    updateHomeDraft(res.draft, TextRange(res.selectionStart, res.selectionEnd))
                },
                onOpenDriveSetup = onOpenCustomizations,
                onOpenSettings = onOpenSettings,
                actionScope = effectiveSendScope,
            )
        }

        if (isProjectSheetOpen) {
            HomeProjectPickerSheet(
                coordinator = coordinator,
                projects = allProjects,
                choice = when {
                    selectedProject != null -> ProjectChoice.Project(selectedProject.id)
                    isExplicitNoProjectSelected ||
                        !(coordinator.isVerificationMode || isShowingProjectLoadingPlaceholder) -> ProjectChoice.NoProject
                    else -> ProjectChoice.Unknown
                },
                noRepositories = if (coordinator.isVerificationMode) {
                    null
                } else {
                    NoRepositories(
                        computer = hostName,
                        isSyncing = syncState.isRefreshing,
                        onSync = {
                            scope.launch {
                                try {
                                    coordinator.refreshWorkspacesAndSummaries(
                                        hostScope = hostScope,
                                        skipRelayListRefresh = false,
                                        userInitiated = true,
                                    )
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Throwable) {
                                    // Best-effort manual refresh; error state is tracked in syncStore.
                                }
                            }
                        },
                    )
                },
                onSelectNoProject = {
                    isProjectSheetOpen = false
                    coordinator.selectProjectForCurrentScope(AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME)
                },
                onSelectProject = { projectId ->
                    isProjectSheetOpen = false
                    coordinator.selectProjectForCurrentScope(projectId)
                },
                onDismiss = { isProjectSheetOpen = false },
            )
        }

        if (isBranchSheetOpen && selectedProject != null) {
            val activeSelection = workspaceState.homeBranchSelectionByProjectId[selectedProject.id]
            val cachedSnap = workspaceState.repoBranchesByKey[
                RepoBranchesSnapshot.cacheKey(selectedProject.workspaceUri, selectedProject.originInstanceUuid),
            ] ?: workspaceState.repoBranchesByKey[
                RepoBranchesSnapshot.cacheKey(selectedProject.workspaceUri, null),
            ]
            val initialBranch = activeSelection?.branchName
                ?: cachedSnap?.currentBranchName
                ?: selectedProject.defaultBranchName
            HomeBranchPickerSheet(
                coordinator = coordinator,
                project = selectedProject,
                initialSelectedBranch = initialBranch,
                initialCreateNewWorktree = activeSelection?.createNewWorktree == true,
                onSelect = { chosenBranch, createWorktree ->
                    coordinator.setHomeBranchSelection(
                        projectId = selectedProject.id,
                        branchName = chosenBranch,
                        createNewWorktree = createWorktree,
                    )
                    isBranchSheetOpen = false
                },
                onDismiss = { isBranchSheetOpen = false },
            )
        }

        if (isFeedbackSheetOpen) {
            HomeFeedbackSheetHost(
                coordinator = coordinator,
                connectionState = connectionState,
                initialTitle = feedbackInitialTitle,
                onClearDraft = { updateHomeDraft(ComposerDraft.EMPTY) },
                onDismiss = { isFeedbackSheetOpen = false },
            )
        }

        if (isSearchOpen) {
            GlobalSearchSheet(
                coordinator = coordinator,
                summaries = scopedSummaries,
                projects = allProjects,
                onSelectConversation = { cascadeId ->
                    isSearchOpen = false
                    onOpenConversation(cascadeId)
                },
                onSelectProject = { projectId ->
                    isSearchOpen = false
                    coordinator.selectProjectForCurrentScope(projectId)
                },
                onDismiss = { isSearchOpen = false },
            )
        }
    }
}

/** Applies an inline slash command or mention pick into the Home composer draft. */
private fun applyHomeInlinePick(
    draft: ComposerDraft,
    cursor: Int,
    hasTouched: Boolean,
    ref: ComposerNameRef,
    replaceSlashOnly: Boolean,
): Pair<ComposerDraft, TextRange> {
    val snap = draft.toInlineTextSnapshot()
    val trigger = ComposerDraft.activeTriggerInInlineText(snap, cursor)
    val matchesTrigger = if (replaceSlashOnly) {
        trigger is ActiveComposerTrigger.Slash
    } else {
        trigger is ActiveComposerTrigger.Mention
    }
    val res = if (matchesTrigger && trigger != null) {
        ComposerDraft.pickingInInlineText(snap, trigger.start, trigger.endExclusive, ref)
    } else {
        ComposerDraft.insertingFromSheetInInlineText(snap, cursor, hasTouched, ref)
    }
    return res.draft to TextRange(res.selectionStart, res.selectionEnd)
}

@Composable
private fun HomeFeedbackSheetHost(
    coordinator: AntigravityCoreCoordinator,
    connectionState: ConnectionState,
    initialTitle: String?,
    onClearDraft: () -> Unit,
    onDismiss: () -> Unit,
) {
    val lastErrCode by coordinator.lastRecordedErrorCode.collectAsStateWithLifecycle()
    val lastErrTs by coordinator.lastRecordedErrorEpochMs.collectAsStateWithLifecycle()
    val activeHost = connectionState.activeHost
    val connLabel = when {
        !connectionState.hasPairedBackend -> "Offline"
        activeHost?.channel == dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY -> "Cloud relay"
        else -> "LAN"
    }
    val feedbackUriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    dev.antigravity.android.ui.feedback.FeedbackIssueSheet(
        environment = dev.antigravity.shared.model.FeedbackEnvironmentSnapshot(
            deviceModel = android.os.Build.MODEL ?: "Android",
            osVersion = "Android ${android.os.Build.VERSION.RELEASE ?: ""}".trim(),
            appVersion = dev.antigravity.android.BuildConfig.VERSION_NAME,
            appBuild = dev.antigravity.android.BuildConfig.VERSION_CODE.toString(),
            desktopVersion = activeHost?.version,
            connectionLabel = connLabel,
            lastErrorCode = lastErrCode,
        ),
        lastErrorAtMs = lastErrTs,
        initialTitle = initialTitle,
        onCompleted = { outcome ->
            onClearDraft()
            when (outcome) {
                is dev.antigravity.shared.model.FeedbackSubmissionOutcome.Posted -> {
                    coordinator.postActionFeedback(
                        dev.antigravity.shared.model.ActionFeedback.feedbackPosted(
                            id = "feedback-posted-${outcome.issue.number}",
                            issueNumber = outcome.issue.number,
                        ),
                    ) {
                        runCatching { feedbackUriHandler.openUri(outcome.issue.htmlUrl) }
                    }
                }
                is dev.antigravity.shared.model.FeedbackSubmissionOutcome.OpenedInBrowser -> {
                    if (outcome.bodyCopiedSeparately) {
                        coordinator.postActionFeedback(
                            dev.antigravity.shared.model.ActionFeedback.feedbackBodyCopied(
                                id = "feedback-body-copied",
                            ),
                        )
                    }
                }
            }
        },
        onDismiss = onDismiss,
    )
}

/** The computers this phone is paired with, without the ones the account's list no longer has. */
private fun ConnectionState.pairedComputers(): List<RemoteHostInstance> {
    val listed = availableRelayInstances.map { it.uuid }.toSet()
        .takeIf { it.isNotEmpty() && activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY }
    val chosen = (selectedHostScope as? AgentsHostFilterScope.LocalHost)?.id
    return knownHosts
        .filter {
            it.instanceId != "unpaired" && it.instanceId != "antigravity-cloud" && !it.hostname.equals("cloud", ignoreCase = true) &&
                (
                    listed == null || it.channel != RemoteConnectionChannel.CLOUD_RELAY || it.instanceId in listed ||
                        it.instanceId == activeHost?.instanceId || it.instanceId == chosen
                    )
        }
        .distinctBy { it.instanceId }
}

/** Android rows of Home's lists and their sheets: a 40 tile with 12 above and below. */
internal val HomeRowMinHeight = 64.dp
private val HomeUnreadDotSize = 9.dp

@Composable
private fun HomeRowChevron(contentDescription: String? = tr("Open conversation", "打开对话")) {
    val style = LocalPocketIonStyle.current
    Icon(
        imageVector = HomeRowGlyphs.Chevron,
        contentDescription = contentDescription,
        tint = style.colors.inkSecondary,
        modifier = Modifier.size(style.iconSizes.toolbar),
    )
}

/** The mark of a waiting row: its tile, a ring while its ask is being approved, then a check. */
@Composable
private fun HomeWaitingMark(
    mark: HomeApprovalMark?,
    motion: HomeMotion,
    spinnerTag: String?,
    idle: @Composable () -> Unit,
) {
    AnimatedContent(
        targetState = mark,
        transitionSpec = { homeChangeOver(motion) },
        label = "homeWaitingMark",
    ) { shown ->
        when (shown) {
            null -> idle()
            HomeApprovalMark.BUSY -> PocketIonLeadingIconBox(slot = PocketIonAccentSlot.NEUTRAL) {
                PocketIonBrandRingSpinner(
                    size = UeSpec.Ring.ROW.dp,
                    animated = motion != HomeMotion.NONE,
                    modifier = if (spinnerTag != null) Modifier.testTag(spinnerTag) else Modifier,
                )
            }
            HomeApprovalMark.THROUGH -> PocketIonLeadingIconBox(slot = PocketIonAccentSlot.EMERALD) {
                var isDrawn by remember { mutableStateOf(motion == HomeMotion.NONE) }
                LaunchedEffect(Unit) { isDrawn = true }
                PocketIonDoneCheckMorph(
                    completed = isDrawn,
                    size = LocalPocketIonStyle.current.iconSizes.row,
                    strokeWidth = 2.dp,
                    tint = LocalPocketIonStyle.current.colors.slotEmeraldText,
                )
            }
        }
    }
}

/**
 * Mark of a Running row or `N more running`: a turning ring while it works, a muted dot centered
 * in the ring's room while offline, cross-fading in 200 ms (`UeSpec.Motion.Base.FADE`).
 */
@Composable
private fun HomeRunningMark(
    showsRing: Boolean,
    motion: HomeMotion,
    ringTint: Color = LocalPocketIonStyle.current.colors.brandRingStroke,
    ringTag: String? = null,
    dotTag: String? = null,
) {
    val colors = LocalPocketIonStyle.current.colors
    PocketIonLeadingIconBox(slot = PocketIonAccentSlot.NEUTRAL) {
        AnimatedContent(
            targetState = showsRing,
            transitionSpec = {
                if (motion == HomeMotion.NONE) {
                    ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
                } else {
                    ContentTransform(
                        targetContentEnter = fadeIn(tween(UeSpec.Motion.Base.FADE)),
                        initialContentExit = fadeOut(tween(UeSpec.Motion.Base.FADE)),
                        sizeTransform = null,
                    )
                }
            },
            contentAlignment = Alignment.Center,
            label = "homeRunningMark",
        ) { isRing ->
            if (isRing) {
                PocketIonBrandRingSpinner(
                    size = UeSpec.Ring.ROW.dp,
                    tint = ringTint,
                    animated = motion != HomeMotion.NONE,
                    modifier = if (ringTag != null) Modifier.testTag(ringTag) else Modifier,
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(UeSpec.Ring.ROW.dp)
                        .then(if (dotTag != null) Modifier.testTag(dotTag) else Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    StatusDot(
                        color = colors.inkMuted,
                        size = HomeUnreadDotSize,
                        glow = false,
                    )
                }
            }
        }
    }
}

/** Marks and words change over in place, out a little quicker than in. */
private fun homeChangeOver(motion: HomeMotion): ContentTransform =
    if (motion == HomeMotion.NONE) {
        ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
    } else {
        ContentTransform(
            targetContentEnter = fadeIn(tween(HomeListTiming.changeInMs(motion))),
            initialContentExit = fadeOut(tween(HomeListTiming.changeOutMs(motion))),
            sizeTransform = null,
        )
    }

@Composable
private fun HomeNeedsYouSegmentedRow(
    coordinator: AntigravityCoreCoordinator,
    menu: ConversationRowMenuState,
    rowKey: String,
    summary: CascadeSummary,
    title: String,
    subtitle: String,
    isWaiting: Boolean,
    waitingIcon: androidx.compose.ui.graphics.vector.ImageVector,
    motion: HomeMotion,
    segmentPosition: PocketIonSegmentedPosition?,
    onClick: () -> Unit,
    /** Only for a subtitle with a time in it. */
    spokenSubtitle: String? = null,
    seconds: PageSeconds? = null,
    startedAt: Long? = null,
    showsRunningRing: Boolean = true,
    isOffline: Boolean = false,
    isRisky: Boolean = false,
    isChecking: Boolean = false,
    mark: HomeApprovalMark? = null,
    failureReason: String? = null,
    onCheckClick: (() -> Unit)? = null,
    onRetryClick: (() -> Unit)? = null,
    cascadeIdForTags: String? = null,
    launchOrder: Int? = null,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val isCoral = isWaiting && (failureReason != null || isRisky)
    val busyLabel = tr("Approving", "正在批准")

    HomeConversationCard(
        coordinator = coordinator,
        menu = menu,
        rowKey = rowKey,
        summary = summary,
        segmentPosition = segmentPosition,
        onClick = onClick,
        modifier = modifier.semantics { if (mark == HomeApprovalMark.BUSY) stateDescription = busyLabel },
    ) {
        if (isWaiting) {
            HomeWaitingMark(
                mark = mark,
                motion = motion,
                spinnerTag = cascadeIdForTags?.let { "home-needs-approval-spinner-$it" },
            ) {
                PocketIonLeadingIconBox(
                    icon = waitingIcon,
                    slot = when {
                        isOffline -> PocketIonAccentSlot.NEUTRAL
                        isCoral -> PocketIonAccentSlot.CORAL
                        else -> PocketIonAccentSlot.AMBER
                    },
                    iconTint = if (isOffline) colors.inkMuted else null,
                    iconSize = style.iconSizes.toolbar,
                    modifier = Modifier.launchMark(
                        color = when {
                            isOffline -> colors.inkMuted
                            isCoral -> colors.slotCoral
                            else -> colors.slotAmber
                        },
                        order = launchOrder,
                        kind = LaunchMarkKind.ICON,
                    ),
                )
            }
        } else {
            HomeRunningMark(
                showsRing = showsRunningRing,
                motion = motion,
                ringTag = cascadeIdForTags?.let { "home-running-ring-$it" },
                dotTag = cascadeIdForTags?.let { "home-running-dot-$it" },
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(spacing.s2),
        ) {
            Text(
                text = title,
                style = style.typography.rowTitle.copy(fontWeight = FontWeight.Medium),
                color = colors.inkReading,
                maxLines = if (isLargeText()) Int.MAX_VALUE else 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (isWaiting) {
                AnimatedContent(
                    targetState = mark == HomeApprovalMark.THROUGH,
                    transitionSpec = { homeChangeOver(motion) },
                    label = "homeWaitingSubtitle",
                ) { isThrough ->
                    HomeRowSubtitle(
                        text = if (isThrough) HomeListActionLabel.through(LocalAppLanguage.current) else subtitle,
                        spoken = spokenSubtitle.takeUnless { isThrough },
                        color = when {
                            isThrough -> colors.slotEmeraldText
                            isOffline -> colors.inkMuted
                            isCoral -> colors.slotCoralText
                            else -> colors.slotAmberText
                        },
                    )
                }
            } else {
                HomeRowSubtitle(text = subtitle, color = colors.inkSecondary, spoken = spokenSubtitle)
            }
        }

        if (seconds != null) {
            RunningClock(startedAtMs = startedAt, seconds = seconds, modifier = Modifier.testTag(rowTimeTag(summary.cascadeId)))
        }
        when {
            // The place of the chevron stays: the words beside it do not move.
            mark != null -> Spacer(Modifier.size(style.iconSizes.toolbar))
            onCheckClick != null -> {
                PocketIonTextActionButton(
                    text = tr("Check status", "核对状态"),
                    onClick = onCheckClick,
                    isLoading = isChecking,
                    modifier = if (isChecking) Modifier.testTag("home-check-approval-spinner-$cascadeIdForTags") else Modifier,
                )
            }
            failureReason != null && onRetryClick != null && !isOffline -> {
                PocketIonTextActionButton(
                    text = UeWords.retry(LocalAppLanguage.current),
                    onClick = onRetryClick,
                    modifier = cascadeIdForTags?.let { Modifier.testTag("btn-retry-approval-$it") } ?: Modifier,
                )
            }
            else -> {
                HomeRowChevron()
            }
        }
    }
}

@Composable
private fun HomeRowSubtitle(text: String, color: Color, spoken: String? = null) {
    val textStyle = LocalPocketIonStyle.current.typography.rowSubtitle
    val lines = if (isLargeText()) Int.MAX_VALUE else 1
    if (spoken != null) {
        TimedLine(text = text, spoken = spoken, style = textStyle, color = color, maxLines = lines)
        return
    }
    Text(
        text = text,
        style = textStyle,
        color = color,
        maxLines = lines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun HomeUnreadSegmentedRow(
    coordinator: AntigravityCoreCoordinator,
    menu: ConversationRowMenuState,
    rowKey: String,
    summary: CascadeSummary,
    title: String,
    subtitle: String,
    isError: Boolean,
    segmentPosition: PocketIonSegmentedPosition?,
    onClick: () -> Unit,
    launchOrder: Int? = null,
    dotModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing

    HomeConversationCard(
        coordinator = coordinator,
        menu = menu,
        rowKey = rowKey,
        summary = summary,
        segmentPosition = segmentPosition,
        onClick = onClick,
        modifier = modifier,
    ) {
        PocketIonLeadingIconBox(slot = PocketIonAccentSlot.NEUTRAL) {
            val dotColor = if (isError) colors.slotCoral else colors.slotEmerald
            StatusDot(
                color = dotColor,
                size = HomeUnreadDotSize,
                glow = false,
                modifier = Modifier.launchMark(dotColor, launchOrder, LaunchMarkKind.DOT).then(dotModifier),
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(spacing.s2),
        ) {
            Text(
                text = title,
                style = style.typography.rowTitle.copy(fontWeight = FontWeight.Medium),
                color = colors.inkReading,
                maxLines = if (isLargeText()) Int.MAX_VALUE else 1,
                overflow = TextOverflow.Ellipsis,
            )
            HomeRowSubtitle(
                text = subtitle,
                color = if (isError) colors.slotCoralText else colors.inkSecondary,
            )
        }

        RowTime(cascadeId = summary.cascadeId, thenMs = summary.updatedAtEpochMs)
        HomeRowChevron()
    }
}

private enum class HomeList { WAITING, UNREAD, RUNNING }

/** A row of one of Home's lists: a conversation, or the ones that did not fit. */
@Immutable
private sealed interface HomeListEntry {
    val id: String

    data class Row(val summary: CascadeSummary) : HomeListEntry {
        override val id: String get() = summary.cascadeId
    }

    data class More(val rows: List<CascadeSummary>) : HomeListEntry {
        override val id: String get() = "more"
    }
}

private fun homeListEntries(rows: List<CascadeSummary>, limit: Int): List<HomeListEntry> = buildList {
    rows.take(limit).forEach { add(HomeListEntry.Row(it)) }
    if (rows.size > limit) add(HomeListEntry.More(rows.drop(limit)))
}

/** What one of Home's lists shows. A list that folds away keeps the last one it had. */
@Immutable
private data class HomeListSection(
    val list: HomeList,
    val entries: List<HomeListEntry>,
    val count: Int,
    val hasAction: Boolean = false,
    /** Set while the dots go out after Mark all read. */
    val wave: HomeReadWave? = null,
    /** The number of its first row among the marks of the launch: 0 is the computer's, then all rows from the top. */
    val launchOrder: Int = 1,
)

/** The sheet that lists more shows a row again that is also on the page behind it. */
private fun homeRowKey(summary: CascadeSummary, inSheet: Boolean): String =
    if (inSheet) "sheet-${summary.cascadeId}" else "home-${summary.cascadeId}"

@Immutable
private data class WaitingApprovalBreakdown(
    val now: List<CascadeSummary>,
    val later: List<CascadeSummary>,
    val other: List<CascadeSummary>,
    val offlineIds: Set<String>,
    val button: HomeApproveButtonState,
    val offlineReason: HomeApproveOfflineReason?,
    val hasAnyReachable: Boolean,
)

private fun computeWaitingApprovalBreakdown(
    summaries: List<CascadeSummary>,
    pendingChecks: Set<String>,
    connectionState: ConnectionState,
    hostSyncHealthMap: Map<String, HostSyncHealth>,
    isVerificationMode: Boolean,
    isQuestionOnly: (CascadeSummary) -> Boolean,
    language: AppLanguage,
): WaitingApprovalBreakdown {
    val now = ArrayList<CascadeSummary>()
    val later = ArrayList<CascadeSummary>()
    val other = ArrayList<CascadeSummary>()
    val offlineIds = HashSet<String>()

    for (summary in summaries) {
        val computer = if (summary.isCloud) UeWords.cloud(language) else summary.originHostName
        val health = summary.originInstanceUuid?.let { hostSyncHealthMap[it] }
        val lostText = connectionState.displaySyncState(summary, hostSyncHealthMap, isVerificationMode)
            .connectionLostText(language, connectionState, health, computer)
        val isOffline = lostText != null
        if (isOffline) offlineIds += summary.cascadeId
        when {
            isQuestionOnly(summary) || summary.cascadeId in pendingChecks -> other += summary
            isOffline -> later += summary
            else -> now += summary
        }
    }

    val button = HomeListActionLabel.approveButton(
        now = now.size,
        later = later.size,
        other = other.size,
        language = language,
    )

    val offlineReason = if (later.isEmpty()) {
        null
    } else {
        val needsSignIn = later.any { summary ->
            val health = summary.originInstanceUuid?.let { hostSyncHealthMap[it] }
            connectionState.isSignInNeeded(health) ||
                (summary.isCloud && connectionState.requiresCloudSignIn)
        }
        val seenHostKeys = HashSet<String>()
        val offlineComputerNames = ArrayList<String?>()
        for (summary in later) {
            val key: String
            val name: String?
            if (summary.isCloud) {
                key = "cloud"
                name = UeWords.cloud(language)
            } else {
                val trimmedId = summary.originInstanceUuid?.trim().orEmpty()
                val label = ComputerWords.label(summary.originHostName, language)
                key = if (trimmedId.isNotEmpty()) "id:$trimmedId" else "name:${label.lowercase()}"
                name = summary.originHostName?.takeIf { it.isNotBlank() } ?: label
            }
            if (seenHostKeys.add(key)) {
                offlineComputerNames += name
            }
        }
        HomeListActionLabel.offlineReason(
            isNetworkReachable = connectionState.isDeviceNetworkReachable,
            needsSignIn = needsSignIn,
            offlineComputerNames = offlineComputerNames,
        )
    }

    val hasAnyReachable = summaries.any { it.cascadeId !in offlineIds }
    return WaitingApprovalBreakdown(
        now = now,
        later = later,
        other = other,
        offlineIds = offlineIds,
        button = button,
        offlineReason = offlineReason,
        hasAnyReachable = hasAnyReachable,
    )
}

private fun isSummaryConnectionLostNow(
    coordinator: AntigravityCoreCoordinator,
    cascadeId: String,
    language: AppLanguage,
): Boolean {
    val summary = coordinator.syncState.value.summaries.firstOrNull { it.cascadeId == cascadeId } ?: return false
    val conn = coordinator.connectionState.value
    val healthMap = coordinator.hostSyncHealthFlow.value
    val computer = if (summary.isCloud) UeWords.cloud(language) else summary.originHostName
    val health = summary.originInstanceUuid?.let { healthMap[it] }
    return conn.displaySyncState(summary, healthMap, coordinator.isVerificationMode)
        .connectionLostText(language, conn, health, computer) != null
}

/** Reason line above the full-width 56 dp Approve button inside the Waiting sheet (no toast in sheet). */
@Composable
private fun HomeWaitingSheetPinned(
    breakdown: WaitingApprovalBreakdown,
    isBatchRunning: Boolean,
    onSignInClick: () -> Unit,
    button: @Composable () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(style.spacing.s8),
    ) {
        val reason = breakdown.offlineReason
        if (!isBatchRunning && reason != null && breakdown.later.isNotEmpty()) {
            val note = reason.sheetNote(
                laterCount = breakdown.later.size,
                hasNow = breakdown.now.isNotEmpty(),
                language = lang,
            )
            if (reason.needsSignIn) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(style.spacing.s6, Alignment.CenterHorizontally),
                    modifier = Modifier.testTag("waiting-sheet-offline-reason"),
                ) {
                    Text(
                        text = note,
                        style = style.typography.bodySmall,
                        color = colors.inkMuted,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = UeWords.signInToGoogle(lang),
                        style = style.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.slotIonBlueText,
                        modifier = Modifier
                            .clickable(role = Role.Button, onClick = onSignInClick)
                            .testTag("btn-waiting-sheet-sign-in"),
                    )
                }
            } else {
                Text(
                    text = note,
                    style = style.typography.bodySmall,
                    color = colors.inkMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("waiting-sheet-offline-reason"),
                )
            }
        }
        button()
    }
}

/** All rows of one list. It closes by itself when nothing is left, but not under a question about one that has gone. */
@Composable
private fun HomeSectionSheet(
    section: HomeList,
    summaries: List<CascadeSummary>,
    count: Int,
    pinned: (@Composable () -> Unit)?,
    isAsking: Boolean,
    dialogs: @Composable () -> Unit,
    onDismiss: () -> Unit,
    row: @Composable (CascadeSummary, Int) -> Unit,
) {
    val language = LocalAppLanguage.current
    var order by remember(section) { mutableStateOf(summaries.map { it.cascadeId }) }
    val sorted = remember(order, summaries) {
        val ranks = order.withIndex().associate { it.value to it.index }
        summaries.sortedBy { ranks[it.cascadeId] ?: Int.MAX_VALUE }
    }
    LaunchedEffect(sorted, isAsking) {
        if (sorted.isNotEmpty()) order = sorted.map { it.cascadeId } else if (!isAsking) onDismiss()
    }
    val (title, tag) = when (section) {
        HomeList.WAITING -> UeWords.needsYou(language) to "home-pending-approvals-sheet"
        HomeList.UNREAD -> UeConversationState.UNREAD.voice(language).orEmpty() to "home-unread-sheet"
        HomeList.RUNNING -> UeConversationState.RUNNING.voice(language).orEmpty() to "home-running-sheet"
    }
    PocketIonModalSheet(
        kind = SheetKind.List,
        header = SheetHeader.Title("$title · $count"),
        onDismiss = onDismiss,
        modifier = Modifier.testTag(tag),
        pinned = pinned,
        dialogs = dialogs,
    ) {
        section(key = "conversations", movesRows = true) {
            items(sorted.withIndex().toList(), key = { it.value.cascadeId }) { (index, summary) -> row(summary, index) }
        }
    }
}

/** What is typed on Home belongs to no conversation. */
private const val HOME_BOX = ""

/**
 * UE01B_SIDEBAR_DRAWER (`and-home.png`): Left Material 3 Modal Navigation Drawer overlay
 * rendered over the dimmed New Conversation Home screen.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AgentsSidebarDrawerOverlay(
    coordinator: AntigravityCoreCoordinator,
    onDismiss: () -> Unit,
    onNewConversation: (projectId: String) -> Unit,
    onOpenAutomations: () -> Unit,
    onOpenCustomizations: () -> Unit,
    onOpenDisplayOptions: () -> Unit,
    onOpenNewProject: () -> Unit,
    onSelectProject: (String) -> Unit = {},
    onOpenProjectCustomizations: (projectId: String, projectName: String) -> Unit = { _, _ -> },
    onRevealProjectInFinder: (String) -> Unit = {},
    onOpenConversation: (String) -> Unit,
    onLongPressConversation: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSearch: (() -> Unit)? = null,
    activeHighlightCascadeId: String = "cas-rate-limiter",
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val scrimColor = style.glass.drawerScrimColor

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvasObsidian),
    ) {
        // Underlying New Conversation Home backdrop visible on the right margin
        AgentsHomeScreen(
            coordinator = coordinator,
            onOpenSidebar = {},
            onOpenConversation = {},
            showNeedsApprovalBanner = false,
            modifier = Modifier.fillMaxSize(),
        )

        // Tap-to-dismiss scrim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(scrimColor)
                .testTag("sidebar-scrim")
                .clickable(onClick = onDismiss),
        )

        // Left-docked Android 16 Material 3 Navigation Drawer sheet (`r28` topEnd/bottomEnd, `#17181A` surface, zero border)
        Surface(
            modifier = Modifier
                .fillMaxHeight()
                .width(sidebarDrawerWidth(maxWidth))
                .align(Alignment.CenterStart)
                .testTag("sidebar-drawer"),
            shape = RoundedCornerShape(
                topEnd = style.radii.xxl28,
                bottomEnd = style.radii.xxl28,
            ),
            color = colors.surfaceDrawer,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            AgentsSidebarDrawerContent(
                coordinator = coordinator,
                onNewConversation = onNewConversation,
                onOpenAutomations = onOpenAutomations,
                onOpenCustomizations = onOpenCustomizations,
                onOpenDisplayOptions = onOpenDisplayOptions,
                onOpenNewProject = onOpenNewProject,
                onSelectProject = onSelectProject,
                onOpenProjectCustomizations = onOpenProjectCustomizations,
                onRevealProjectInFinder = onRevealProjectInFinder,
                onOpenConversation = onOpenConversation,
                onLongPressConversation = onLongPressConversation,
                onOpenSettings = onOpenSettings,
                onOpenSearch = onOpenSearch,
                activeHighlightCascadeId = activeHighlightCascadeId,
            )
        }
    }
}

/** The drawer as drawn on a 412dp screen, and never more than 84% of a narrower one. */
internal fun sidebarDrawerWidth(available: Dp): Dp = minOf(available * 0.84f, 344.dp)

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AgentsSidebarDrawerContent(
    coordinator: AntigravityCoreCoordinator,
    onNewConversation: (projectId: String) -> Unit,
    onOpenAutomations: () -> Unit,
    onOpenCustomizations: () -> Unit,
    onOpenDisplayOptions: () -> Unit,
    onOpenNewProject: () -> Unit,
    onSelectProject: (String) -> Unit = {},
    onOpenProjectCustomizations: (projectId: String, projectName: String) -> Unit = { _, _ -> },
    onRevealProjectInFinder: (String) -> Unit = {},
    onOpenConversation: (String) -> Unit,
    onLongPressConversation: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSearch: (() -> Unit)? = null,
    activeHighlightCascadeId: String = "cas-rate-limiter",
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    val lang = LocalAppLanguage.current
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val syncState by coordinator.syncState.collectAsStateWithLifecycle()
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val displayOptions = workspaceState.displayOptions
    val drawerHealth by coordinator.hostSyncHealthFlow.collectAsStateWithLifecycle()
    val shownHostStatus = rememberShownHostStatus(coordinator)
    val hostScope = connectionState.selectedHostScope
    // Narrow observation to only step-keys + sync summaries so live chat streaming ticks
    // never re-scan summaries or recompose the drawer list during scroll.
    val unsentLocalDraftIds by remember(coordinator) {
        combine(
            coordinator.chatState.map { it.stepsByCascadeId.keys }.distinctUntilChanged(),
            coordinator.syncState,
        ) { _, sync ->
            sync.summaries.asSequence()
                .map { it.cascadeId }
                .filter { coordinator.isUnsentLocalNewConversation(it) }
                .toSet()
        }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) {
            coordinator.syncState.value.summaries.asSequence()
                .map { it.cascadeId }
                .filter { coordinator.isUnsentLocalNewConversation(it) }
                .toSet()
        },
    )
    val failedCascadeIds by remember(coordinator) {
        coordinator.chatState.map { it.lastFailedSendByCascadeId.keys }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) { coordinator.chatState.value.lastFailedSendByCascadeId.keys },
    )
    val retryingCascadeIds by remember(coordinator) {
        coordinator.chatState.map { it.retryingOutboxByCascadeId.keys }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) { coordinator.chatState.value.retryingOutboxByCascadeId.keys },
    )
    val scope = rememberCoroutineScope()
    var isPullRefreshing by remember { mutableStateOf(false) }
    val pullRefreshState = rememberPullToRefreshState()
    val rowMenu = rememberConversationRowMenuState()
    // All pinned conversations instead of the first five. Not saved: the drawer leaves the composition when it closes.
    var isPinnedOpen by remember { mutableStateOf(false) }
    val notLiveIds = remember(syncState.summaries, connectionState, drawerHealth) {
        connectionState.notLiveConversationIds(syncState.summaries, drawerHealth, coordinator.isVerificationMode)
    }
    val isDrawerSyncing = !coordinator.isVerificationMode &&
        connectionState.hasPairedBackend &&
        (connectionState.isConnecting || syncState.isRefreshing || isPullRefreshing)

    fun triggerDrawerPullRefresh() {
        if (isPullRefreshing || coordinator.isPictureMode || !connectionState.hasPairedBackend) return
        scope.launch {
            isPullRefreshing = true
            try {
                coordinator.refreshFromPull(PulledList.SIDEBAR)
            } finally {
                isPullRefreshing = false
            }
        }
    }

    val allProjects = remember(
        workspaceState.projects,
        syncState.projects,
        hostScope,
        connectionState.knownHosts,
        connectionState.activeHost,
        coordinator.isVerificationMode,
    ) {
        mergeAuthoritativeProjects(
            syncedProjects = syncState.projects,
            workspaceProjects = workspaceState.projects,
            preferWorkspaceFixtures = coordinator.isVerificationMode,
        )
            .filter { coordinator.projectMatchesHostScope(it, hostScope) }
    }

    fun computeVisibleSummaries(): List<CascadeSummary> {
        val filtered = syncState.summaries
            .distinctBy { it.cascadeId }
            .filter { s ->
                if (s.cascadeId in unsentLocalDraftIds) return@filter false
                val matchesArchive = if (displayOptions.archivedOnly) s.isArchived else !s.isArchived
                val matchesActiveOnly = displayOptions.filterScopeLabel != "Active only" ||
                    s.isEffectivelyRunning ||
                    s.status == CortexStepStatus.WAITING ||
                    s.status == CortexStepStatus.BLOCKED ||
                    s.cascadeId in failedCascadeIds ||
                    s.cascadeId in retryingCascadeIds
                coordinator.summaryMatchesHostScope(s, hostScope) && matchesArchive && matchesActiveOnly
            }
        val comparator: Comparator<CascadeSummary> = when (displayOptions.sortBy) {
            ConversationSortField.LAST_UPDATED -> compareBy { it.updatedAtEpochMs }
            ConversationSortField.DATE_CREATED -> compareBy { it.updatedAtEpochMs }
            ConversationSortField.TITLE -> compareBy { it.title.lowercase() }
        }
        return if (displayOptions.sortBy == ConversationSortField.TITLE) {
            if (displayOptions.newestFirst) filtered.sortedWith(comparator) else filtered.sortedWith(comparator.reversed())
        } else {
            if (displayOptions.newestFirst) filtered.sortedWith(comparator.reversed()) else filtered.sortedWith(comparator)
        }
    }
    val shouldOffloadDrawerProjection = !coordinator.isVerificationMode && syncState.summaries.size > 40
    val cachedDrawerProjection = remember(coordinator, hostScope) {
        SidebarDrawerProjectionCache.get(coordinator, hostScope)
    }
    val initialVisibleSummaries = remember(coordinator, hostScope) {
        cachedDrawerProjection?.visibleSummaries ?: computeVisibleSummaries()
    }
    val visibleSummaries by produceState(
        initialValue = initialVisibleSummaries,
        syncState.summaries,
        unsentLocalDraftIds,
        failedCascadeIds,
        retryingCascadeIds,
        displayOptions,
        hostScope,
        connectionState.knownHosts,
        connectionState.activeHost,
    ) {
        val next = if (shouldOffloadDrawerProjection) {
            withContext(Dispatchers.Default) { computeVisibleSummaries() }
        } else {
            computeVisibleSummaries()
        }
        value = next
        if (!coordinator.isVerificationMode) {
            SidebarDrawerProjectionCache.putVisibleSummaries(coordinator, hostScope, next)
        }
    }

    // Match `and-home.png` in ESDD mode while showing all pinned items (including the active session) in Pinned in live mode
    val esddProjectAnchoredId = if (coordinator.isVerificationMode) activeHighlightCascadeId else ""
    val pinnedItems = remember(visibleSummaries, esddProjectAnchoredId, displayOptions.archivedOnly) {
        if (displayOptions.archivedOnly) {
            emptyList()
        } else {
            visibleSummaries.filter { it.isPinned && it.cascadeId != esddProjectAnchoredId }
        }
    }

    val automationsCount = workspaceState.automations.size

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(top = spacing.s8),
    ) {
        // UE v5: every icon starts at 28, every name at 64, everything on the right ends 28 from the drawer's edge.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = spacing.androidRowSingleLineHeight)
                .padding(start = UeSpec.NameStart.SECTION.dp, end = spacing.s16),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s12),
        ) {
            PocketIonBrandTile(size = UeSpec.Tile.SIDEBAR.dp, cornerRadius = radii.chip)
            Text(
                text = "PocketIon",
                style = style.typography.titleLarge.copy(fontWeight = FontWeight.Medium),
                color = colors.inkReading,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (onOpenSearch != null) {
                PocketIonTopBarIconButton(
                    icon = LineGlyphs.Search,
                    contentDescription = UeWords.searchConversations(lang),
                    onClick = onOpenSearch,
                    tint = colors.inkReading,
                    iconSize = style.iconSizes.androidBar,
                    modifier = Modifier.testTag("drawer-btn-search"),
                )
            }
        }

        DrawerNavItem(
            icon = Icons.Rounded.Edit,
            iconTint = colors.slotNeutral,
            label = UeWords.newConversation(lang),
            onClick = { onNewConversation("") },
            modifier = Modifier.testTag("btn-new-conversation"),
        )
        DrawerNavItem(
            icon = SolidGlyphs.Clock,
            iconTint = colors.slotViolet,
            label = tr("Automations", "自动化"),
            trailingCount = automationsCount.takeIf { it > 0 },
            onClick = onOpenAutomations,
            modifier = Modifier.testTag("drawer-automations"),
        )
        DrawerNavItem(
            icon = SolidGlyphs.Puzzle,
            iconTint = colors.slotCyan,
            label = tr("Plugins", "插件"),
            onClick = onOpenCustomizations,
            modifier = Modifier.testTag("drawer-customizations"),
        )

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = UeSpec.NameStart.SECTION.dp, vertical = spacing.s8),
            color = colors.subtleDivider,
        )

        // Scrollable Pinned & Projects list — memoized so drawer open/close state transitions
        // never recompute project grouping on the settle-animation frame.
        val clipboardManager = LocalClipboardManager.current
        val groupBy = displayOptions.groupBy
        fun computeDrawerSections(): SidebarDrawerSections {
            return if (groupBy == DisplayGroupBy.NONE) {
                val flatItems = visibleSummaries.filter { s ->
                    displayOptions.archivedOnly || !s.isPinned || s.cascadeId == esddProjectAnchoredId
                }
                SidebarDrawerSections(
                    pinnedProjectGroups = emptyList(),
                    unpinnedGroups = emptyList(),
                    runtimeProjectSections = emptyList(),
                    flatItems = flatItems,
                    recentsItems = emptyList(),
                )
            } else {
                val consumedIds = HashSet<String>(visibleSummaries.size)
                val namedProjects = allProjects.filterNot { project ->
                    project.isNoProject || AntigravityCloudDetector.isNoProjectSlug(project.id)
                }
                val rawGroups = namedProjects.map { project ->
                    val projIsCloud = project.runtime == ProjectRuntimeTarget.CLOUD
                    val projectItems = visibleSummaries.filter { s ->
                        if (s.cascadeId in consumedIds) return@filter false
                        val summaryIsCloud = coordinator.isSummaryCloudRuntime(s.cascadeId, s)
                        if (summaryIsCloud != projIsCloud) return@filter false
                        val sameHostForFallback = projIsCloud ||
                            project.originInstanceUuid.isNullOrBlank() ||
                            s.originInstanceUuid.isNullOrBlank() ||
                            s.originInstanceUuid == project.originInstanceUuid
                        val matchesProject = s.projectSlug == project.id ||
                            (s.projectSlug == project.name && sameHostForFallback)
                        matchesProject && (displayOptions.archivedOnly || !s.isPinned || s.cascadeId == esddProjectAnchoredId)
                    }
                    projectItems.forEach { consumedIds.add(it.cascadeId) }
                    project to projectItems
                }
                val populatedProjectKeys = rawGroups
                    .filter { (_, items) -> items.isNotEmpty() }
                    .map { (proj, _) ->
                        DeviceGroupingHelper.emptyProjectDedupKey(
                            isCloud = proj.runtime == ProjectRuntimeTarget.CLOUD,
                            originInstanceUuid = proj.originInstanceUuid,
                            hostName = proj.hostName,
                            displayName = proj.name,
                        )
                    }
                    .toSet()
                val dedupedGroups = rawGroups
                    .filterNot { (proj, items) ->
                        items.isEmpty() && DeviceGroupingHelper.emptyProjectDedupKey(
                            isCloud = proj.runtime == ProjectRuntimeTarget.CLOUD,
                            originInstanceUuid = proj.originInstanceUuid,
                            hostName = proj.hostName,
                            displayName = proj.name,
                        ) in populatedProjectKeys
                    }
                    .let { groups ->
                        if (displayOptions.sortProjectsOrder == "Alphabetical") {
                            groups.sortedWith(
                                compareBy<Pair<ProjectWorkspace, List<CascadeSummary>>>(
                                    { (proj, _) -> proj.name.lowercase() },
                                    { (proj, _) -> proj.id },
                                ),
                            )
                        } else {
                            groups
                        }
                    }
                val duplicateLocalProjectNames = DeviceGroupingHelper.duplicateLocalProjectNames(
                    dedupedGroups.map { (proj, _) -> proj },
                )
                val pinnedProjectGroups = if (displayOptions.archivedOnly) {
                    emptyList()
                } else {
                    dedupedGroups.filter { (proj, _) -> proj.id in workspaceState.pinnedProjectIds }
                }
                val unpinnedGroups = if (displayOptions.archivedOnly) {
                    dedupedGroups
                } else {
                    dedupedGroups.filterNot { (proj, _) -> proj.id in workspaceState.pinnedProjectIds }
                }
                val runtimeProjectSections = if (groupBy == DisplayGroupBy.HOST) {
                    val localProjectGroups = unpinnedGroups.filter { (proj, _) -> proj.runtime != ProjectRuntimeTarget.CLOUD }
                    val cloudProjectGroups = unpinnedGroups.filter { (proj, _) -> proj.runtime == ProjectRuntimeTarget.CLOUD }
                    // One Mac can list both instance-tagged projects and legacy untagged (host name only)
                    // projects. Fold an untagged project into the tagged device with the same host name so
                    // the drawer never shows that Mac twice (parity with iOS).
                    val instanceKeyByHostName = mutableMapOf<String, String>()
                    for ((proj, _) in localProjectGroups) {
                        val instanceKey = DeviceGroupingHelper.localHostKey(
                            originInstanceUuid = proj.originInstanceUuid,
                            hostName = null,
                        )
                        if (instanceKey == "local") continue
                        val name = (
                            connectionState.knownHosts.firstOrNull { it.instanceId == proj.originInstanceUuid }
                                ?.hostname?.takeIf { it.isNotBlank() }
                                ?: proj.hostName
                            ).trim().lowercase()
                        if (name.isNotEmpty()) instanceKeyByHostName.putIfAbsent(name, instanceKey)
                    }
                    val localDeviceBuckets = linkedMapOf<String, MutableList<Pair<ProjectWorkspace, List<CascadeSummary>>>>()
                    for (entry in localProjectGroups) {
                        val isUntagged = DeviceGroupingHelper.localHostKey(
                            originInstanceUuid = entry.first.originInstanceUuid,
                            hostName = null,
                        ) == "local"
                        val hostKey = (if (isUntagged) {
                            instanceKeyByHostName[entry.first.hostName.trim().lowercase()]
                        } else {
                            null
                        }) ?: DeviceGroupingHelper.localHostKey(
                            originInstanceUuid = entry.first.originInstanceUuid,
                            hostName = entry.first.hostName,
                        )
                        localDeviceBuckets.getOrPut(hostKey) { mutableListOf() }.add(entry)
                    }
                    val hostOrderById = connectionState.knownHosts.mapIndexed { idx, host ->
                        DeviceGroupingHelper.localHostKey(host.instanceId, host.hostname) to idx
                    }.toMap()
                    val hostOrderByName = connectionState.knownHosts.mapIndexed { idx, host ->
                        host.hostname.trim().lowercase() to idx
                    }.toMap()
                    val orderedLocalBuckets = localDeviceBuckets.entries.withIndex().sortedWith(
                        compareBy<IndexedValue<Map.Entry<String, MutableList<Pair<ProjectWorkspace, List<CascadeSummary>>>>>> { ( _, entry) ->
                            val key = entry.key
                            val rep = entry.value.first().first
                            val matched = connectionState.knownHosts.firstOrNull {
                                !rep.originInstanceUuid.isNullOrBlank() && it.instanceId == rep.originInstanceUuid
                            } ?: connectionState.knownHosts.firstOrNull {
                                it.hostname.equals(rep.hostName, ignoreCase = true)
                            }
                            val name = (matched?.hostname?.takeIf { it.isNotBlank() } ?: rep.hostName).trim().lowercase()
                            hostOrderById[key] ?: hostOrderByName[name] ?: Int.MAX_VALUE
                        }.thenBy { it.index },
                    ).map { it.value }
                    val isSingleLocalDevice = orderedLocalBuckets.size <= 1
                    buildList {
                        orderedLocalBuckets.forEach { (hostKey, groupsInDevice) ->
                            val rep = groupsInDevice.first().first
                            val matchedKnownHost = connectionState.knownHosts.firstOrNull {
                                !rep.originInstanceUuid.isNullOrBlank() && it.instanceId == rep.originInstanceUuid
                            } ?: connectionState.knownHosts.firstOrNull {
                                it.hostname.equals(rep.hostName, ignoreCase = true)
                            }
                            val resolvedHostName = matchedKnownHost?.hostname?.takeIf { it.isNotBlank() }
                                ?: rep.hostName
                            val sectionScope = AgentsHostFilterScope.LocalHost(
                                rep.originInstanceUuid ?: matchedKnownHost?.instanceId.orEmpty(), resolvedHostName,
                            )
                            val sanitizedKey = DeviceGroupingHelper.sanitizeTagSegment(hostKey)
                            add(
                                DrawerDeviceSection(
                                    sectionKey = if (isSingleLocalDevice) "local" else "host-$sanitizedKey",
                                    collapseId = DeviceGroupingHelper.computerCollapseId(isCloud = false, hostKey = hostKey),
                                    title = DeviceGroupingHelper.deviceSectionTitle(
                                        isCloud = false,
                                        hostName = resolvedHostName,
                                        language = lang,
                                    ),
                                    isCloud = false,
                                    scope = sectionScope,
                                    testTag = if (isSingleLocalDevice) {
                                        "sidebar-projects-section-local"
                                    } else {
                                        "sidebar-projects-section-host-$sanitizedKey"
                                    },
                                    projectGroups = groupsInDevice,
                                ),
                            )
                        }
                        if (cloudProjectGroups.isNotEmpty()) {
                            add(
                                DrawerDeviceSection(
                                    sectionKey = "cloud",
                                    collapseId = DeviceGroupingHelper.computerCollapseId(isCloud = true, hostKey = "cloud"),
                                    title = DeviceGroupingHelper.deviceSectionTitle(
                                        isCloud = true,
                                        hostName = null,
                                        language = lang,
                                    ),
                                    isCloud = true,
                                    scope = AgentsHostFilterScope.AntigravityCloud,
                                    testTag = "sidebar-projects-section-cloud",
                                    projectGroups = cloudProjectGroups,
                                ),
                            )
                        }
                    }
                } else {
                    emptyList()
                }
                val recentsItems = visibleSummaries.filter { s ->
                    s.cascadeId !in consumedIds && (displayOptions.archivedOnly || !s.isPinned || s.cascadeId == esddProjectAnchoredId)
                }
                SidebarDrawerSections(
                    pinnedProjectGroups = pinnedProjectGroups,
                    unpinnedGroups = unpinnedGroups,
                    runtimeProjectSections = runtimeProjectSections,
                    duplicateLocalProjectNames = duplicateLocalProjectNames,
                    flatItems = emptyList(),
                    recentsItems = recentsItems,
                )
            }
        }
        val initialSections = remember(coordinator, hostScope) {
            cachedDrawerProjection?.sections ?: computeDrawerSections()
        }
        val sections by produceState(
            initialValue = initialSections,
            allProjects,
            visibleSummaries,
            displayOptions,
            workspaceState.pinnedProjectIds,
            esddProjectAnchoredId,
            connectionState.knownHosts,
            connectionState.isCloudOnline,
            lang,
        ) {
            val next = if (shouldOffloadDrawerProjection) {
                withContext(Dispatchers.Default) { computeDrawerSections() }
            } else {
                computeDrawerSections()
            }
            value = next
            if (!coordinator.isVerificationMode) {
                SidebarDrawerProjectionCache.putSections(coordinator, hostScope, next)
            }
        }
        val pinnedProjectGroups = sections.pinnedProjectGroups
        val unpinnedGroups = sections.unpinnedGroups
        val recentsItems = sections.recentsItems
        val recentsGroupId = AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME
        val recentsTargetProjectId = if (hostScope is AgentsHostFilterScope.AntigravityCloud) {
            "cloud:$recentsGroupId"
        } else {
            recentsGroupId
        }
        val runtimeProjectSections = sections.runtimeProjectSections
        val flatItems = sections.flatItems
        val isRecentsCollapsed = recentsGroupId in workspaceState.collapsedProjectIds

        val projectsById = remember(pinnedProjectGroups, unpinnedGroups) {
            (pinnedProjectGroups + unpinnedGroups).associate { (proj, items) -> proj.id to (proj to items) }
        }

        val hasPinnedSection = pinnedItems.isNotEmpty() || pinnedProjectGroups.isNotEmpty()
        val isPinnedCollapsed = WorkspaceAndAutomationStore.PINNED_SECTION_COLLAPSE_ID in workspaceState.collapsedProjectIds
        LaunchedEffect(isPinnedCollapsed) {
            if (isPinnedCollapsed) isPinnedOpen = false
        }
        val pinnedEntryCount = pinnedItems.size + pinnedProjectGroups.size
        fun statusCountsOf(summaries: List<CascadeSummary>) = SidebarTaskStatusHelper.countStatuses(
            summaries = summaries,
            failedCascadeIds = failedCascadeIds,
            retryingCascadeIds = retryingCascadeIds,
            notLiveCascadeIds = notLiveIds,
        )
        val pinnedStatusCounts = remember(pinnedItems, pinnedProjectGroups, failedCascadeIds, retryingCascadeIds, notLiveIds) {
            pinnedProjectGroups.fold(statusCountsOf(pinnedItems)) { total, (_, items) -> total + statusCountsOf(items) }
        }
        val recentsStatusCounts = remember(recentsItems, failedCascadeIds, retryingCascadeIds, notLiveIds) {
            statusCountsOf(recentsItems)
        }

        // Memoize flat item list + sticky-section index map so drawer recompositions never
        // rebuild the full entry list or invalidate LazyColumn/sticky overlay keys.
        val currentDrawerList = remember(
            sections,
            pinnedItems,
            pinnedProjectGroups,
            unpinnedGroups,
            runtimeProjectSections,
            flatItems,
            recentsItems,
            groupBy,
            workspaceState.collapsedProjectIds,
            recentsGroupId,
            recentsTargetProjectId,
            hasPinnedSection,
            isPinnedCollapsed,
            pinnedEntryCount,
            pinnedStatusCounts,
            recentsStatusCounts,
            isRecentsCollapsed,
            failedCascadeIds,
            retryingCascadeIds,
            notLiveIds,
            isPinnedOpen,
        ) {
            val entries = mutableListOf<DrawerListEntry>()
            val stickySectionRanges = mutableListOf<DrawerStickySectionRange>()
            val stickyProjectRanges = mutableListOf<DrawerStickyProjectRange>()
            val stickyComputerRanges = mutableListOf<DrawerStickyComputerRange>()

            fun appendProjectGroupEntries(
                project: ProjectWorkspace,
                projectItems: List<CascadeSummary>,
                nestedUnderRuntime: Boolean,
                isPinnedGroup: Boolean,
            ) {
                val isCollapsed = project.id in workspaceState.collapsedProjectIds
                val headerIndex = entries.size
                val showHostDisambiguation = project.runtime != ProjectRuntimeTarget.CLOUD &&
                    project.name.trim().lowercase() in sections.duplicateLocalProjectNames
                val statusCounts = statusCountsOf(projectItems)
                entries += DrawerListEntry.ProjectHeader(
                    project = project,
                    projectItems = projectItems,
                    statusCounts = statusCounts,
                    isCollapsed = isCollapsed,
                    nestedUnderRuntime = nestedUnderRuntime,
                    isPinnedGroup = isPinnedGroup,
                    showHostDisambiguation = showHostDisambiguation,
                )
                if (!isCollapsed && projectItems.isNotEmpty()) {
                    projectItems.forEach { summary ->
                        entries += DrawerListEntry.ProjectConversation(
                            project = project,
                            summary = summary,
                            isPinnedGroup = isPinnedGroup,
                        )
                    }
                    stickyProjectRanges += DrawerStickyProjectRange(
                        projectId = project.id,
                        section = if (isPinnedGroup) DrawerStickySectionKind.PINNED else DrawerStickySectionKind.PROJECTS,
                        isPinnedGroup = isPinnedGroup,
                        nestedUnderRuntime = nestedUnderRuntime,
                        headerIndex = headerIndex,
                        endIndexInclusive = entries.lastIndex,
                    )
                }
            }

            if (hasPinnedSection) {
                val pinnedHeaderIndex = entries.size
                entries += DrawerListEntry.PinnedSectionHeader(
                    isCollapsed = isPinnedCollapsed,
                    entryCount = pinnedEntryCount,
                    statusCounts = pinnedStatusCounts,
                )
                if (!isPinnedCollapsed) {
                    val hiddenCount = SidebarPinnedRows.hiddenCount(pinnedItems.size, isOpen = isPinnedOpen)
                    pinnedItems.dropLast(hiddenCount).forEach { summary ->
                        entries += DrawerListEntry.PinnedConversation(summary)
                    }
                    if (hiddenCount > 0) {
                        entries += DrawerListEntry.PinnedMore(hiddenCount, statusCountsOf(pinnedItems.takeLast(hiddenCount)))
                    }
                    pinnedProjectGroups.forEach { (project, projectItems) ->
                        appendProjectGroupEntries(
                            project = project,
                            projectItems = projectItems,
                            nestedUnderRuntime = false,
                            isPinnedGroup = true,
                        )
                    }
                }
                // The gap belongs to Pinned, so that the next title pushes the sticky one out.
                entries += DrawerListEntry.SectionSpacer(key = "spacer-before-projects", heightDp = UeSpec.Distance.SECTION)
                if (!isPinnedCollapsed) {
                    stickySectionRanges += DrawerStickySectionRange(
                        kind = DrawerStickySectionKind.PINNED,
                        headerIndex = pinnedHeaderIndex,
                        endIndexInclusive = entries.lastIndex,
                    )
                }
            }

            val projectsHeaderIndex = entries.size
            entries += DrawerListEntry.ProjectsSectionHeader(groupBy = groupBy)

            when (groupBy) {
                DisplayGroupBy.PROJECT -> {
                    unpinnedGroups.forEach { (project, projectItems) ->
                        appendProjectGroupEntries(
                            project = project,
                            projectItems = projectItems,
                            nestedUnderRuntime = false,
                            isPinnedGroup = false,
                        )
                    }
                }

                DisplayGroupBy.HOST -> {
                    runtimeProjectSections.forEachIndexed { sectionIndex, deviceSection ->
                        val isComputerCollapsed = deviceSection.collapseId in workspaceState.collapsedProjectIds
                        val computerStatusCounts = deviceSection.projectGroups.fold(SidebarTaskStatusCounts.EMPTY) { total, (_, items) ->
                            total + statusCountsOf(items)
                        }
                        val computerHeaderIndex = entries.size
                        entries += DrawerListEntry.RuntimeSectionHeader(
                            sectionKey = deviceSection.sectionKey,
                            collapseId = deviceSection.collapseId,
                            title = deviceSection.title,
                            isCloud = deviceSection.isCloud,
                            scope = deviceSection.scope,
                            testTag = deviceSection.testTag,
                            projectCount = deviceSection.projectGroups.size,
                            statusCounts = computerStatusCounts,
                            isCollapsed = isComputerCollapsed,
                        )
                        if (!isComputerCollapsed) {
                            deviceSection.projectGroups.forEach { (project, projectItems) ->
                                appendProjectGroupEntries(
                                    project = project,
                                    projectItems = projectItems,
                                    nestedUnderRuntime = true,
                                    isPinnedGroup = false,
                                )
                            }
                            stickyComputerRanges += DrawerStickyComputerRange(
                                computerId = deviceSection.collapseId,
                                title = deviceSection.title,
                                headerIndex = computerHeaderIndex,
                                endIndexInclusive = entries.lastIndex,
                            )
                            // An open computer has 12 under it; a folded one nothing.
                            if (sectionIndex < runtimeProjectSections.lastIndex) {
                                entries += DrawerListEntry.SectionSpacer(
                                    key = "spacer-after-computer-${deviceSection.sectionKey}",
                                    heightDp = 12,
                                )
                            }
                        }
                    }
                }

                DisplayGroupBy.NONE -> {
                    flatItems.forEach { summary ->
                        entries += DrawerListEntry.FlatConversation(summary)
                    }
                }
            }

            if (recentsItems.isNotEmpty()) {
                entries += DrawerListEntry.SectionSpacer(key = "spacer-before-recents", heightDp = UeSpec.Distance.SECTION)
            }
            stickySectionRanges += DrawerStickySectionRange(
                kind = DrawerStickySectionKind.PROJECTS,
                headerIndex = projectsHeaderIndex,
                endIndexInclusive = entries.lastIndex,
            )

            if (recentsItems.isNotEmpty()) {
                val recentsHeaderIndex = entries.size
                entries += DrawerListEntry.RecentsSectionHeader(
                    recentsGroupId = recentsGroupId,
                    recentsTargetProjectId = recentsTargetProjectId,
                    recentsCount = recentsItems.size,
                    statusCounts = recentsStatusCounts,
                    isCollapsed = isRecentsCollapsed,
                )
                if (!isRecentsCollapsed) {
                    recentsItems.forEach { summary ->
                        entries += DrawerListEntry.RecentsConversation(summary)
                    }
                    stickySectionRanges += DrawerStickySectionRange(
                        kind = DrawerStickySectionKind.RECENTS,
                        headerIndex = recentsHeaderIndex,
                        endIndexInclusive = entries.lastIndex,
                    )
                }
            }

            entries.toList() to DrawerStickyIndexMap(
                sections = stickySectionRanges.toList(),
                projects = stickyProjectRanges.toList(),
                computers = stickyComputerRanges.toList(),
            )
        }
        val hasAnyVisibleDrawerContent = pinnedItems.isNotEmpty() ||
            pinnedProjectGroups.isNotEmpty() ||
            if (groupBy == DisplayGroupBy.NONE) {
                flatItems.isNotEmpty()
            } else {
                unpinnedGroups.isNotEmpty() || recentsItems.isNotEmpty()
            }
        val drawerLoading = rememberPocketIonLoadingState(
            isLoading = isDrawerSyncing && !isPullRefreshing && !hasAnyVisibleDrawerContent,
        )
        val isDrawerFiltered = displayOptions.archivedOnly || displayOptions.filterScopeLabel != "All conversations"
        // Rows that come while the bars have to stay wait with them: until then the list is the one without rows.
        val lastListWithoutRows = remember { DrawerListHolder(currentDrawerList) }
        if (!hasAnyVisibleDrawerContent) lastListWithoutRows.list = currentDrawerList
        val (drawerListEntries, stickyIndexMap) = if (drawerLoading.isWaiting) lastListWithoutRows.list else currentDrawerList
        val rowsComeIn = if (drawerLoading.isComingIn) {
            Modifier.graphicsLayer { alpha = drawerLoading.contentAlpha }
        } else {
            Modifier
        }
        val listState = rememberLazyListState()
        val listMotion = rememberDrawerListMotion(
            folds = workspaceState.collapsedProjectIds to isPinnedOpen,
            rows = drawerListEntries,
            reducedMotion = style.reducedMotion,
        ).takeUnless { coordinator.isVerificationMode }
        val sectionHeaderHeightsPx = remember { mutableStateMapOf<DrawerStickySectionKind, Int>() }
        val projectHeaderHeightsPx = remember { mutableStateMapOf<String, Int>() }

        // Defer visible conversation preloads until vertical scrolling settles so fast flings
        // never launch per-row LaunchedEffects or saturate coordinator preload queues mid-scroll.
        LaunchedEffect(listState, drawerListEntries, coordinator.isVerificationMode) {
            if (coordinator.isVerificationMode) return@LaunchedEffect
            snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
                if (!scrolling) {
                    val visibleItems = listState.layoutInfo.visibleItemsInfo
                    val visibleCascadeIds = buildList(visibleItems.size) {
                        for (item in visibleItems) {
                            val entry = drawerListEntries.getOrNull(item.index) ?: continue
                            val cascadeId = when (entry) {
                                is DrawerListEntry.PinnedConversation -> entry.summary.cascadeId
                                is DrawerListEntry.ProjectConversation -> entry.summary.cascadeId
                                is DrawerListEntry.FlatConversation -> entry.summary.cascadeId
                                is DrawerListEntry.RecentsConversation -> entry.summary.cascadeId
                                else -> null
                            }
                            if (cascadeId != null) {
                                add(cascadeId)
                            }
                        }
                    }
                    if (visibleCascadeIds.isNotEmpty()) {
                        coordinator.prioritizeConversationPreloads(visibleCascadeIds)
                    }
                }
            }
        }

        PullToRefreshBox(
            isRefreshing = isPullRefreshing,
            onRefresh = ::triggerDrawerPullRefresh,
            state = pullRefreshState,
            indicator = {
                AntigravityPullToRefreshIndicator(
                    state = pullRefreshState,
                    isRefreshing = isPullRefreshing,
                    animated = !coordinator.isPictureMode,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("sidebar-pull-refresh"),
        ) {
            LaunchedEffect(
                displayOptions.archivedOnly,
                displayOptions.filterScopeLabel,
                displayOptions.groupBy,
                hostScope,
            ) {
                listState.scrollToItem(0)
            }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("sidebar-drawer-list"),
                contentPadding = PaddingValues(bottom = spacing.s12),
            ) {
                items(
                    items = drawerListEntries,
                    key = { it.key },
                    contentType = { it::class },
                ) { entry ->
                    val rowMotion = drawerRowMotion(listMotion).then(rowsComeIn)
                    when (entry) {
                        is DrawerListEntry.PinnedSectionHeader -> {
                            DrawerPinnedSectionHeader(
                                isCollapsed = entry.isCollapsed,
                                entryCount = entry.entryCount,
                                statusCounts = entry.statusCounts,
                                isSticky = false,
                                coordinator = coordinator,
                                modifier = rowMotion.onSizeChanged { size ->
                                    if (size.height > 0 && sectionHeaderHeightsPx[DrawerStickySectionKind.PINNED] != size.height) {
                                        sectionHeaderHeightsPx[DrawerStickySectionKind.PINNED] = size.height
                                    }
                                },
                            )
                        }
                        is DrawerListEntry.PinnedConversation -> {
                            DrawerConversationRow(
                                summary = entry.summary,
                                isSelected = entry.summary.cascadeId == activeHighlightCascadeId,
                                hasFailedSend = entry.summary.cascadeId in failedCascadeIds,
                                isRetryingSend = entry.summary.cascadeId in retryingCascadeIds,
                                displayTitle = coordinator.displayTitleForSummary(entry.summary),
                                animated = !coordinator.isPictureMode,
                                modifier = rowMotion,
                                nameStart = DrawerNameStart.Section,
                                isNotLive = entry.summary.cascadeId in notLiveIds,
                                onClick = { onOpenConversation(entry.summary.cascadeId) },
                                isMenuExpanded = rowMenu.isOpen(entry.key),
                                onLongClick = { rowMenu.open(entry.key) },
                                menuContent = {
                                    ConversationRowMenu(coordinator, rowMenu, entry.key, entry.summary, drawerRowMenuOffset(DrawerNameStart.Section))
                                },
                            )
                        }

                        is DrawerListEntry.PinnedMore -> {
                            DrawerPinnedMoreRow(
                                hiddenCount = entry.hiddenCount,
                                counts = entry.statusCounts,
                                chevronEnd = DrawerEnd.DisclosureGlyph,
                                onClick = { isPinnedOpen = true },
                                modifier = rowMotion,
                            )
                        }

                        is DrawerListEntry.SectionSpacer -> {
                            Spacer(modifier = rowMotion.height(entry.heightDp.dp))
                        }

                        is DrawerListEntry.ProjectsSectionHeader -> {
                            DrawerProjectsSectionHeader(
                                groupBy = entry.groupBy,
                                isSticky = false,
                                onOpenDisplayOptions = onOpenDisplayOptions,
                                onOpenNewProject = onOpenNewProject,
                                modifier = rowMotion.onSizeChanged { size ->
                                    if (size.height > 0 && sectionHeaderHeightsPx[DrawerStickySectionKind.PROJECTS] != size.height) {
                                        sectionHeaderHeightsPx[DrawerStickySectionKind.PROJECTS] = size.height
                                    }
                                },
                            )
                        }

                        is DrawerListEntry.RuntimeSectionHeader -> {
                            DrawerComputerRow(
                                entry = entry,
                                status = shownHostStatus(entry.scope),
                                animated = !coordinator.isPictureMode,
                                onToggle = {
                                    coordinator.workspaceStore.toggleProjectExpanded(
                                        projectId = entry.collapseId,
                                        persist = !coordinator.isVerificationMode,
                                    )
                                },
                                modifier = rowMotion,
                            )
                        }

                        is DrawerListEntry.ProjectHeader -> {
                            DrawerProjectHeaderRow(
                                project = entry.project,
                                projectItems = entry.projectItems,
                                statusCounts = entry.statusCounts,
                                isCollapsed = entry.isCollapsed,
                                nestedUnderRuntime = entry.nestedUnderRuntime,
                                isPinnedGroup = entry.isPinnedGroup,
                                showHostDisambiguation = entry.showHostDisambiguation,
                                isSticky = false,
                                coordinator = coordinator,
                                onSelectProject = onSelectProject,
                                onNewConversation = onNewConversation,
                                onOpenProjectCustomizations = onOpenProjectCustomizations,
                                onRevealProjectInFinder = onRevealProjectInFinder,
                                onCopyProjectName = { name ->
                                    clipboardManager.setText(AnnotatedString(name))
                                },
                                modifier = rowMotion.onSizeChanged { size ->
                                    if (size.height > 0 && projectHeaderHeightsPx[entry.project.id] != size.height) {
                                        projectHeaderHeightsPx[entry.project.id] = size.height
                                    }
                                },
                            )
                        }

                        is DrawerListEntry.ProjectConversation -> {
                            DrawerConversationRow(
                                summary = entry.summary,
                                isSelected = entry.summary.cascadeId == activeHighlightCascadeId,
                                hasFailedSend = entry.summary.cascadeId in failedCascadeIds,
                                isRetryingSend = entry.summary.cascadeId in retryingCascadeIds,
                                displayTitle = coordinator.displayTitleForSummary(entry.summary),
                                animated = !coordinator.isPictureMode,
                                modifier = rowMotion,
                                nameStart = DrawerNameStart.Project,
                                isNotLive = entry.summary.cascadeId in notLiveIds,
                                onClick = { onOpenConversation(entry.summary.cascadeId) },
                                isMenuExpanded = rowMenu.isOpen(entry.key),
                                onLongClick = { rowMenu.open(entry.key) },
                                menuContent = {
                                    ConversationRowMenu(coordinator, rowMenu, entry.key, entry.summary, drawerRowMenuOffset(DrawerNameStart.Project))
                                },
                            )
                        }

                        is DrawerListEntry.FlatConversation -> {
                            DrawerConversationRow(
                                summary = entry.summary,
                                isSelected = entry.summary.cascadeId == activeHighlightCascadeId,
                                hasFailedSend = entry.summary.cascadeId in failedCascadeIds,
                                isRetryingSend = entry.summary.cascadeId in retryingCascadeIds,
                                displayTitle = coordinator.displayTitleForSummary(entry.summary),
                                animated = !coordinator.isPictureMode,
                                modifier = rowMotion,
                                nameStart = DrawerNameStart.Section,
                                isNotLive = entry.summary.cascadeId in notLiveIds,
                                onClick = { onOpenConversation(entry.summary.cascadeId) },
                                isMenuExpanded = rowMenu.isOpen(entry.key),
                                onLongClick = { rowMenu.open(entry.key) },
                                menuContent = {
                                    ConversationRowMenu(coordinator, rowMenu, entry.key, entry.summary, drawerRowMenuOffset(DrawerNameStart.Section))
                                },
                            )
                        }

                        is DrawerListEntry.RecentsSectionHeader -> {
                            DrawerRecentsSectionHeader(
                                recentsGroupId = entry.recentsGroupId,
                                recentsTargetProjectId = entry.recentsTargetProjectId,
                                recentsCount = entry.recentsCount,
                                statusCounts = entry.statusCounts,
                                isRecentsCollapsed = entry.isCollapsed,
                                isSticky = false,
                                coordinator = coordinator,
                                onNewConversation = onNewConversation,
                                modifier = rowMotion.onSizeChanged { size ->
                                    if (size.height > 0 && sectionHeaderHeightsPx[DrawerStickySectionKind.RECENTS] != size.height) {
                                        sectionHeaderHeightsPx[DrawerStickySectionKind.RECENTS] = size.height
                                    }
                                },
                            )
                        }

                        is DrawerListEntry.RecentsConversation -> {
                            DrawerConversationRow(
                                summary = entry.summary,
                                isSelected = entry.summary.cascadeId == activeHighlightCascadeId,
                                hasFailedSend = entry.summary.cascadeId in failedCascadeIds,
                                isRetryingSend = entry.summary.cascadeId in retryingCascadeIds,
                                displayTitle = coordinator.displayTitleForSummary(entry.summary),
                                animated = !coordinator.isPictureMode,
                                modifier = rowMotion,
                                nameStart = DrawerNameStart.Section,
                                isNotLive = entry.summary.cascadeId in notLiveIds,
                                onClick = { onOpenConversation(entry.summary.cascadeId) },
                                isMenuExpanded = rowMenu.isOpen(entry.key),
                                onLongClick = { rowMenu.open(entry.key) },
                                menuContent = {
                                    ConversationRowMenu(coordinator, rowMenu, entry.key, entry.summary, drawerRowMenuOffset(DrawerNameStart.Section))
                                },
                            )
                        }
                    }
                }
                if (drawerLoading.isWaiting) {
                    item(key = "sidebar-loading-state") {
                        PocketIonWaitingRoom(
                            loading = drawerLoading,
                            wayOut = PocketIonWayOut(UeWords.retry(lang), ::triggerDrawerPullRefresh),
                        ) {
                            PocketIonSkeletonListCard(
                                label = tr("conversations", "对话"),
                                lines = 1,
                                hasLead = false,
                                inBox = false,
                                rowHeight = UeSpec.Row.CONVERSATION.dp,
                                textStart = DrawerNameStart.Section,
                                modifier = Modifier.testTag("sidebar-loading-state"),
                            )
                        }
                    }
                } else if (!hasAnyVisibleDrawerContent && !isDrawerSyncing && isDrawerFiltered) {
                    item(key = "sidebar-empty-filter-state") {
                        PocketIonStateCard(
                            title = if (displayOptions.archivedOnly) {
                                UeWords.noArchived(lang)
                            } else {
                                UeWords.noMatching(lang)
                            },
                            icon = if (displayOptions.archivedOnly) LineGlyphs.Archive else LineGlyphs.Filter,
                            actionText = tr("Show all conversations", "显示全部对话"),
                            actionTestTag = "btn-sidebar-clear-filter",
                            onActionClick = {
                                coordinator.workspaceStore.updateDisplayOptions {
                                    it.copy(archivedOnly = false, filterScopeLabel = "All conversations")
                                }
                            },
                            modifier = Modifier
                                .padding(horizontal = spacing.s12, vertical = spacing.s8)
                                .testTag("sidebar-empty-filter-state"),
                        )
                    }
                }
            }

            DrawerStickyHeaderOverlay(
                listState = listState,
                stickyIndexMap = stickyIndexMap,
                sectionHeaderHeightsPx = sectionHeaderHeightsPx,
                projectHeaderHeightsPx = projectHeaderHeightsPx,
                groupBy = groupBy,
                projectsById = projectsById,
                duplicateLocalProjectNames = sections.duplicateLocalProjectNames,
                collapsedProjectIds = workspaceState.collapsedProjectIds,
                isPinnedCollapsed = isPinnedCollapsed,
                pinnedEntryCount = pinnedEntryCount,
                pinnedStatusCounts = pinnedStatusCounts,
                recentsGroupId = recentsGroupId,
                recentsTargetProjectId = recentsTargetProjectId,
                recentsCount = recentsItems.size,
                recentsStatusCounts = recentsStatusCounts,
                isRecentsCollapsed = isRecentsCollapsed,
                coordinator = coordinator,
                onOpenDisplayOptions = onOpenDisplayOptions,
                onOpenNewProject = onOpenNewProject,
                onSelectProject = onSelectProject,
                onNewConversation = onNewConversation,
                onOpenProjectCustomizations = onOpenProjectCustomizations,
                onRevealProjectInFinder = onRevealProjectInFinder,
                onCopyProjectName = { name ->
                    clipboardManager.setText(AnnotatedString(name))
                },
                modifier = Modifier.align(Alignment.TopStart),
            )
        }

        // UE v5 footer: Settings on the same two lines, and the computer said once as plain text.
        HorizontalDivider(color = colors.subtleDivider)
        val drawerStatus = shownHostStatus(hostScope)
        val drawerCloud = hostScope == AgentsHostFilterScope.AntigravityCloud ||
            (hostScope == AgentsHostFilterScope.AllHosts && connectionState.isCloudOnlyOnline && drawerStatus.state != HostShown.TRYING)
        val pairedComputers = connectionState.pairedComputers()
        val drawerHostTitle = when (hostScope) {
            AgentsHostFilterScope.AntigravityCloud -> UeWords.cloud(lang)
            is AgentsHostFilterScope.LocalHost -> ComputerWords.label(hostScope.name, lang)
            AgentsHostFilterScope.AllHosts -> when {
                drawerCloud -> UeWords.cloud(lang)
                // With one computer it says its name, as the capsule on Home does.
                pairedComputers.size == 1 -> ComputerWords.label(pairedComputers.single().hostname, lang)
                else -> UeWords.allComputers(lang)
            }
        }
        // Online is the normal case and needs no word; anything else is said next to the name.
        val drawerHostProblem = drawerStatus.hostStatusWord(lang)?.let { drawerStatus.selectedHostStatusText(lang) }
        val drawerHostSlot = drawerStatus.hostStatusSlot()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = DrawerFooterHeight)
                .clickable(onClick = onOpenSettings)
                .padding(horizontal = UeSpec.NameStart.SECTION.dp, vertical = spacing.s8)
                .testTag("drawer-settings"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s12),
        ) {
            DrawerLeadingGlyph(icon = SolidGlyphs.Gear, tint = colors.inkReading)
            val title: @Composable () -> Unit = {
                Text(
                    text = tr("Settings", "设置"),
                    style = style.typography.titleMedium,
                    color = colors.inkReading,
                    maxLines = 1,
                )
            }
            val computer: @Composable (Modifier, Alignment.Horizontal) -> Unit = { place, side ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.s6, side),
                    modifier = place.testTag("drawer-host"),
                ) {
                    StatusDot(
                        color = drawerHostSlot.fillColor(colors),
                        size = style.metrics.statusDotSize,
                        glow = false,
                    )
                    Text(
                        text = drawerHostTitle,
                        style = style.typography.bodyMedium,
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (drawerHostProblem != null) {
                        Text(
                            text = drawerHostProblem,
                            style = style.typography.bodyMedium,
                            color = drawerHostSlot.textColor(colors),
                            maxLines = 1,
                        )
                    }
                }
            }
            if (isLargeText()) {
                // Beside a large word there is no room for the computer's name.
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.s2)) {
                    title()
                    computer(Modifier.fillMaxWidth(), Alignment.Start)
                }
            } else {
                // The computer gets what "Settings" leaves, so that a long name is cut and not the button's word.
                title()
                computer(Modifier.weight(1f), Alignment.End)
            }
        }
    }

    ConversationRowMenuDialogs(coordinator, rowMenu)
}

private data class DrawerDeviceSection(
    val sectionKey: String,
    val collapseId: String,
    val title: String,
    val isCloud: Boolean,
    val scope: AgentsHostFilterScope,
    val testTag: String,
    val projectGroups: List<Pair<ProjectWorkspace, List<CascadeSummary>>>,
)

private data class SidebarDrawerSections(
    val pinnedProjectGroups: List<Pair<ProjectWorkspace, List<CascadeSummary>>>,
    val unpinnedGroups: List<Pair<ProjectWorkspace, List<CascadeSummary>>>,
    val runtimeProjectSections: List<DrawerDeviceSection>,
    val duplicateLocalProjectNames: Set<String> = emptySet(),
    val flatItems: List<CascadeSummary>,
    val recentsItems: List<CascadeSummary>,
)

private data class SidebarDrawerProjectionSnapshot(
    val visibleSummaries: List<CascadeSummary>? = null,
    val sections: SidebarDrawerSections? = null,
)

private object SidebarDrawerProjectionCache {
    private val cache = java.util.WeakHashMap<AntigravityCoreCoordinator, MutableMap<AgentsHostFilterScope, SidebarDrawerProjectionSnapshot>>()

    @Synchronized
    fun get(
        coordinator: AntigravityCoreCoordinator,
        hostScope: AgentsHostFilterScope,
    ): SidebarDrawerProjectionSnapshot? = cache[coordinator]?.get(hostScope)

    @Synchronized
    fun putVisibleSummaries(
        coordinator: AntigravityCoreCoordinator,
        hostScope: AgentsHostFilterScope,
        summaries: List<CascadeSummary>,
    ) {
        val byScope = cache.getOrPut(coordinator) { linkedMapOf() }
        val current = byScope[hostScope] ?: SidebarDrawerProjectionSnapshot()
        byScope[hostScope] = current.copy(visibleSummaries = summaries)
    }

    @Synchronized
    fun putSections(
        coordinator: AntigravityCoreCoordinator,
        hostScope: AgentsHostFilterScope,
        sections: SidebarDrawerSections,
    ) {
        val byScope = cache.getOrPut(coordinator) { linkedMapOf() }
        val current = byScope[hostScope] ?: SidebarDrawerProjectionSnapshot()
        byScope[hostScope] = current.copy(sections = sections)
    }
}

private val DrawerSectionRowHeight = 40.dp
private val DrawerFooterHeight = 64.dp

/** A row's menu starts under its name and covers the row's lower edge, so it is clear which row it belongs to. */
private fun drawerRowMenuOffset(nameStart: Dp) = DpOffset(x = nameStart, y = (-8).dp)

/** Fills a 24dp slot at the drawer's 28dp line, so the words after it all start at 64. */
@Composable
private fun DrawerLeadingGlyph(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    Box(modifier = Modifier.width(style.spacing.s24), contentAlignment = Alignment.Center) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = modifier.size(style.iconSizes.mark),
        )
    }
}

/** One button on the drawer's right side: 48dp to touch, with the drawn glyph centred in it. */
@Composable
private fun DrawerTrailingButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    glyphSize: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    IconButton(
        onClick = onClick,
        modifier = modifier.size(width = style.metrics.minTouchTarget, height = DrawerSectionRowHeight),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = style.colors.inkSecondary,
            modifier = Modifier.size(glyphSize),
        )
    }
}

/**
 * Expand / collapse on the right side. The chevron is narrower than its box, so [DrawerEnd.disclosure] pulls the button
 * out until the drawn stroke, not the box, ends 28dp from the drawer's edge.
 */
@Composable
private fun DrawerDisclosureButton(
    label: String,
    isCollapsed: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    DrawerTrailingButton(
        icon = if (isCollapsed) LineGlyphs.ChevronRight else LineGlyphs.ChevronDown,
        contentDescription = if (isCollapsed) tr("Expand $label", "展开 $label") else tr("Collapse $label", "收起 $label"),
        glyphSize = LocalPocketIonStyle.current.iconSizes.row,
        onClick = onClick,
        modifier = modifier,
    )
}

/** End padding that puts a trailing glyph's own edge on the 28dp line (its button is 48 wide and centred on it). */
private object DrawerEnd {
    /** Pointing down the chevron is wider than pointing right. */
    fun disclosure(isCollapsed: Boolean) = if (isCollapsed) 7.dp else 9.dp

    /** The same line for the chevron alone, without its 48dp button around it. */
    val DisclosureGlyph = 24.dp
    val NewProject = 13.dp
    val AddConversation = 10.dp

    /** Buttons are 48 wide on a 41-43dp pitch, as on the board: neighbours share a few empty dp between their glyphs. */
    val Overlap = (-6).dp
}

/** The number after `Pinned`, and after `ledger-svc` or `Recents` once that is closed. [isAlone]: on its own line it needs no dot before it. */
@Composable
private fun DrawerCollapsedCount(count: Int, style: TextStyle, tag: String, isAlone: Boolean = false) {
    Text(
        text = if (isAlone) "$count" else " · $count",
        style = style,
        color = LocalPocketIonStyle.current.colors.inkSecondary,
        maxLines = 1,
        modifier = Modifier
            .semantics { contentDescription = "$count" }
            .testTag(tag),
    )
}

@Composable
private fun DrawerNavItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconTint: Color = LocalPocketIonStyle.current.colors.inkLabel,
    trailingCount: Int? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.s12)
            .heightIn(min = spacing.androidRowSingleLineHeight)
            .clip(RoundedCornerShape(style.radii.xxl28))
            .clickable(onClick = onClick)
            .padding(horizontal = spacing.s16, vertical = spacing.s6),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s12),
    ) {
        DrawerLeadingGlyph(icon = icon, tint = iconTint)
        Text(
            text = label,
            style = style.typography.titleMedium,
            color = colors.inkReading,
            maxLines = drawerNameMaxLines(),
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailingCount != null) {
            Text(
                text = "$trailingCount",
                style = style.typography.bodyMedium,
                color = colors.inkSecondary,
                maxLines = 1,
            )
        }
    }
}

private sealed interface DrawerListEntry {
    val key: String

    data class PinnedSectionHeader(
        val isCollapsed: Boolean,
        val entryCount: Int,
        val statusCounts: SidebarTaskStatusCounts = SidebarTaskStatusCounts.EMPTY,
    ) : DrawerListEntry {
        override val key: String = "section-pinned"
    }

    data class PinnedConversation(val summary: CascadeSummary) : DrawerListEntry {
        override val key: String = "pinned-${summary.cascadeId}"
    }

    data class PinnedMore(val hiddenCount: Int, val statusCounts: SidebarTaskStatusCounts) : DrawerListEntry {
        override val key: String = "pinned-more"
    }

    data class SectionSpacer(override val key: String, val heightDp: Int) : DrawerListEntry

    data class ProjectsSectionHeader(val groupBy: DisplayGroupBy) : DrawerListEntry {
        override val key: String = "section-projects"
    }

    data class RuntimeSectionHeader(
        val sectionKey: String,
        val collapseId: String,
        val title: String,
        val isCloud: Boolean,
        val scope: AgentsHostFilterScope,
        val testTag: String,
        val projectCount: Int,
        val statusCounts: SidebarTaskStatusCounts = SidebarTaskStatusCounts.EMPTY,
        val isCollapsed: Boolean = false,
    ) : DrawerListEntry {
        override val key: String = "section-projects-$sectionKey"
    }

    data class ProjectHeader(
        val project: ProjectWorkspace,
        val projectItems: List<CascadeSummary>,
        val statusCounts: SidebarTaskStatusCounts = SidebarTaskStatusCounts.EMPTY,
        val isCollapsed: Boolean,
        val nestedUnderRuntime: Boolean,
        val isPinnedGroup: Boolean,
        val showHostDisambiguation: Boolean = false,
    ) : DrawerListEntry {
        override val key: String = if (isPinnedGroup) "pinned-project-header-${project.id}" else "project-header-${project.id}"
    }

    data class ProjectConversation(
        val project: ProjectWorkspace,
        val summary: CascadeSummary,
        val isPinnedGroup: Boolean,
    ) : DrawerListEntry {
        override val key: String = (if (isPinnedGroup) "pinned-proj-" else "proj-") + "${project.id}-${summary.cascadeId}"
    }

    data class FlatConversation(val summary: CascadeSummary) : DrawerListEntry {
        override val key: String = "flat-${summary.cascadeId}"
    }

    data class RecentsSectionHeader(
        val recentsGroupId: String,
        val recentsTargetProjectId: String,
        val recentsCount: Int,
        val statusCounts: SidebarTaskStatusCounts = SidebarTaskStatusCounts.EMPTY,
        val isCollapsed: Boolean,
    ) : DrawerListEntry {
        override val key: String = "section-recents"
    }

    data class RecentsConversation(val summary: CascadeSummary) : DrawerListEntry {
        override val key: String = "recents-${summary.cascadeId}"
    }
}

@Composable
private fun DrawerPinnedSectionHeader(
    isCollapsed: Boolean,
    entryCount: Int,
    statusCounts: SidebarTaskStatusCounts = SidebarTaskStatusCounts.EMPTY,
    isSticky: Boolean,
    coordinator: AntigravityCoreCoordinator,
    onCollapseFromSticky: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val pinnedLabel = tr("Pinned", "已置顶")
    val togglePinned = {
        val collapsing = !isCollapsed
        coordinator.workspaceStore.togglePinnedSectionCollapsed(
            persist = !coordinator.isVerificationMode,
        )
        if (collapsing && isSticky) {
            onCollapseFromSticky?.invoke()
        }
    }
    val style = LocalPocketIonStyle.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = DrawerSectionRowHeight)
            .clickable(onClick = togglePinned)
            .padding(start = DrawerNameStart.Section, end = DrawerEnd.disclosure(isCollapsed))
            .semantics {
                stateDescription = if (isCollapsed) "collapsed" else "expanded"
            }
            .testTag(if (isSticky) "sticky-section-pinned" else "sidebar-section-pinned"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DrawerTitleLine(
            modifier = Modifier.weight(1f),
            signals = {
                if (isCollapsed) {
                    DrawerStatusSignals(
                        counts = statusCounts,
                        modifier = Modifier.padding(start = UeSpec.Distance.INLINE.dp),
                        tagPrefix = if (isSticky) "sticky-sidebar-pinned-collapsed" else "sidebar-pinned-collapsed",
                    )
                }
            },
        ) {
            Text(
                text = pinnedLabel,
                style = style.typography.titleSmall,
                color = colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            DrawerCollapsedCount(
                count = entryCount,
                style = style.typography.titleSmall,
                tag = if (isSticky) "sticky-pinned-collapsed-count" else "sidebar-pinned-collapsed-count",
            )
        }
        DrawerDisclosureButton(
            label = pinnedLabel,
            isCollapsed = isCollapsed,
            onClick = togglePinned,
            modifier = Modifier.testTag(if (isSticky) "sticky-btn-toggle-pinned" else "btn-toggle-pinned"),
        )
    }
}

@Composable
private fun DrawerProjectsSectionHeader(
    groupBy: DisplayGroupBy,
    isSticky: Boolean,
    onOpenDisplayOptions: () -> Unit,
    onOpenNewProject: () -> Unit,
    titleOverride: String? = null,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val resolvedTitle = titleOverride?.takeIf { it.isNotBlank() }
        ?: if (groupBy == DisplayGroupBy.NONE) tr("Conversations", "对话") else tr("Projects", "项目")
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = DrawerSectionRowHeight)
            .padding(start = DrawerNameStart.Section, end = DrawerEnd.NewProject)
            .testTag(if (isSticky) "sticky-section-projects" else "sidebar-section-projects"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DrawerEnd.Overlap),
    ) {
        Text(
            text = resolvedTitle,
            style = style.typography.titleSmall,
            color = style.colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        DrawerTrailingButton(
            icon = LineGlyphs.Filter,
            contentDescription = tr("Display options", "显示选项"),
            glyphSize = style.iconSizes.toolbar,
            onClick = onOpenDisplayOptions,
            modifier = Modifier.testTag(if (isSticky) "sticky-btn-display-options" else "btn-display-options"),
        )
        DrawerTrailingButton(
            icon = Icons.Outlined.CreateNewFolder,
            contentDescription = UeWords.newProject(LocalAppLanguage.current),
            glyphSize = style.iconSizes.mark,
            onClick = onOpenNewProject,
            modifier = Modifier.testTag(if (isSticky) "sticky-btn-create-project" else "btn-create-project"),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DrawerRecentsSectionHeader(
    recentsGroupId: String,
    recentsTargetProjectId: String,
    recentsCount: Int,
    statusCounts: SidebarTaskStatusCounts = SidebarTaskStatusCounts.EMPTY,
    isRecentsCollapsed: Boolean,
    isSticky: Boolean,
    coordinator: AntigravityCoreCoordinator,
    onNewConversation: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    var recentsMenuExpanded by remember { mutableStateOf(false) }
    val recentsLabel = tr(AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME, "最近")
    val toggleRecents: () -> Unit = {
        coordinator.workspaceStore.toggleProjectExpanded(
            projectId = recentsGroupId,
            persist = !coordinator.isVerificationMode,
        )
    }
    Box(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = toggleRecents,
                    onLongClick = { recentsMenuExpanded = true },
                )
                .heightIn(min = DrawerSectionRowHeight)
                .padding(start = DrawerNameStart.Section, end = DrawerEnd.AddConversation)
                .testTag(if (isSticky) "sticky-section-recents" else "project-header-$recentsGroupId"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DrawerEnd.Overlap),
        ) {
            DrawerTitleLine(
                modifier = Modifier.weight(1f),
                signals = {
                    if (isRecentsCollapsed) {
                        DrawerStatusSignals(
                            counts = statusCounts,
                            modifier = Modifier.padding(start = UeSpec.Distance.INLINE.dp),
                            tagPrefix = if (isSticky) "sticky-project-collapsed" else "project-collapsed",
                            tagSuffix = recentsGroupId,
                        )
                    }
                },
            ) {
                Text(
                    text = recentsLabel,
                    style = style.typography.titleSmall,
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isRecentsCollapsed) {
                    DrawerCollapsedCount(
                        count = recentsCount,
                        style = style.typography.titleSmall,
                        tag = if (isSticky) "sticky-project-collapsed-count-$recentsGroupId" else "project-collapsed-count-$recentsGroupId",
                    )
                }
            }
            DrawerDisclosureButton(
                label = recentsLabel,
                isCollapsed = isRecentsCollapsed,
                onClick = toggleRecents,
                modifier = Modifier.testTag(if (isSticky) "sticky-project-toggle-$recentsGroupId" else "project-toggle-$recentsGroupId"),
            )
            DrawerTrailingButton(
                icon = LineGlyphs.Plus,
                contentDescription = UeWords.newConversation(LocalAppLanguage.current),
                glyphSize = style.iconSizes.toolbar,
                onClick = { onNewConversation(recentsTargetProjectId) },
                modifier = Modifier.testTag(if (isSticky) "sticky-project-add-$recentsGroupId" else "project-add-$recentsGroupId"),
            )
        }

        if (recentsMenuExpanded) {
            DropdownMenu(
                expanded = true,
                onDismissRequest = { recentsMenuExpanded = false },
                containerColor = MaterialTheme.antigravityColors.surfaceMenu,
                shape = RoundedCornerShape(style.radii.card),
                modifier = Modifier.testTag(if (isSticky) "sticky-project-context-menu-$recentsGroupId" else "project-context-menu-$recentsGroupId"),
            ) {
                DropdownMenuItem(
                    text = { Text(UeWords.newConversation(LocalAppLanguage.current), color = colors.inkReading) },
                    leadingIcon = {
                        Icon(
                            imageVector = LineGlyphs.Plus,
                            contentDescription = null,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        recentsMenuExpanded = false
                        onNewConversation(recentsTargetProjectId)
                    },
                    modifier = Modifier.testTag("project-menu-new-conv-$recentsGroupId"),
                )
            }
        }
    }
}

@Composable
private fun DrawerStickyHeaderOverlay(
    listState: androidx.compose.foundation.lazy.LazyListState,
    stickyIndexMap: DrawerStickyIndexMap,
    sectionHeaderHeightsPx: MutableMap<DrawerStickySectionKind, Int>,
    projectHeaderHeightsPx: MutableMap<String, Int>,
    groupBy: DisplayGroupBy,
    projectsById: Map<String, Pair<ProjectWorkspace, List<CascadeSummary>>>,
    duplicateLocalProjectNames: Set<String> = emptySet(),
    collapsedProjectIds: Set<String>,
    isPinnedCollapsed: Boolean,
    pinnedEntryCount: Int,
    pinnedStatusCounts: SidebarTaskStatusCounts = SidebarTaskStatusCounts.EMPTY,
    recentsGroupId: String,
    recentsTargetProjectId: String,
    recentsCount: Int,
    recentsStatusCounts: SidebarTaskStatusCounts = SidebarTaskStatusCounts.EMPTY,
    isRecentsCollapsed: Boolean,
    coordinator: AntigravityCoreCoordinator,
    onOpenDisplayOptions: () -> Unit,
    onOpenNewProject: () -> Unit,
    onSelectProject: (String) -> Unit,
    onNewConversation: (String) -> Unit,
    onOpenProjectCustomizations: (projectId: String, projectName: String) -> Unit,
    onRevealProjectInFinder: (projectId: String) -> Unit,
    onCopyProjectName: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()

    val stickyState by remember(listState, stickyIndexMap) {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val rawVisible = layoutInfo.visibleItemsInfo
            val visibleMetrics = ArrayList<DrawerVisibleItemMetric>(rawVisible.size)
            for (i in rawVisible.indices) {
                val item = rawVisible[i]
                visibleMetrics.add(
                    DrawerVisibleItemMetric(
                        index = item.index,
                        offset = item.offset,
                        size = item.size,
                    ),
                )
            }
            resolveDrawerStickyState(
                indexMap = stickyIndexMap,
                firstVisibleIndex = listState.firstVisibleItemIndex,
                firstVisibleScrollOffset = listState.firstVisibleItemScrollOffset,
                visibleItems = visibleMetrics,
                cachedSectionHeaderHeightsPx = sectionHeaderHeightsPx,
                cachedProjectHeaderHeightsPx = projectHeaderHeightsPx,
            )
        }
    }

    val stickyHeaderIdentity by remember(listState, stickyIndexMap) {
        derivedStateOf {
            listOf(stickyState.activeSection, stickyState.activeProject, stickyState.tier1HeightPx, stickyState.activeComputerTitle)
        }
    }
    val activeSection = stickyHeaderIdentity[0] as? DrawerStickySectionKind ?: return
    val activeProjectRange = stickyHeaderIdentity[1] as? DrawerStickyProjectRange
    val tier1HeightPx = stickyHeaderIdentity[2] as Int
    val activeComputerTitle = stickyHeaderIdentity[3] as? String
    val activeProjectPair = activeProjectRange?.let { projectsById[it.projectId] }
    val showTier2 = activeProjectRange != null &&
        activeProjectPair != null &&
        activeProjectRange.projectId !in collapsedProjectIds

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds()
            .testTag("sticky-drawer-overlay"),
    ) {
        if (showTier2 && activeProjectRange != null && activeProjectPair != null) {
            val (project, projectItems) = activeProjectPair
            val tier1HeightDp = with(density) { tier1HeightPx.coerceAtLeast(0).toDp() }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = tier1HeightDp)
                    .graphicsLayer {
                        val pushOffset = stickyState.tier1OffsetYPx + stickyState.tier2OffsetYPx
                        translationY = pushOffset.toFloat()
                    }
                    .background(colors.surfaceSubtleBox)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .zIndex(0f),
            ) {
                DrawerProjectHeaderRow(
                    project = project,
                    projectItems = projectItems,
                    isCollapsed = false,
                    nestedUnderRuntime = activeProjectRange.nestedUnderRuntime,
                    isPinnedGroup = activeProjectRange.isPinnedGroup,
                    showHostDisambiguation = project.runtime != ProjectRuntimeTarget.CLOUD &&
                        project.name.trim().lowercase() in duplicateLocalProjectNames,
                    isSticky = true,
                    coordinator = coordinator,
                    onSelectProject = onSelectProject,
                    onNewConversation = onNewConversation,
                    onOpenProjectCustomizations = onOpenProjectCustomizations,
                    onRevealProjectInFinder = onRevealProjectInFinder,
                    onCopyProjectName = onCopyProjectName,
                    modifier = Modifier.onSizeChanged { size ->
                        if (size.height > 0 && projectHeaderHeightsPx[project.id] != size.height) {
                            projectHeaderHeightsPx[project.id] = size.height
                        }
                    },
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = colors.subtleDivider,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    translationY = stickyState.tier1OffsetYPx.toFloat()
                }
                .background(colors.surfaceSubtleBox)
                .pointerInput(Unit) { detectTapGestures { } }
                .zIndex(1f),
        ) {
            when (activeSection) {
                DrawerStickySectionKind.PINNED -> {
                    DrawerPinnedSectionHeader(
                        isCollapsed = isPinnedCollapsed,
                        entryCount = pinnedEntryCount,
                        statusCounts = pinnedStatusCounts,
                        isSticky = true,
                        coordinator = coordinator,
                        onCollapseFromSticky = {
                            coroutineScope.launch {
                                listState.scrollToItem(0)
                            }
                        },
                        modifier = Modifier.onSizeChanged { size ->
                            if (size.height > 0 && sectionHeaderHeightsPx[DrawerStickySectionKind.PINNED] != size.height) {
                                sectionHeaderHeightsPx[DrawerStickySectionKind.PINNED] = size.height
                            }
                        },
                    )
                }

                DrawerStickySectionKind.PROJECTS -> {
                    DrawerProjectsSectionHeader(
                        groupBy = groupBy,
                        isSticky = true,
                        onOpenDisplayOptions = onOpenDisplayOptions,
                        onOpenNewProject = onOpenNewProject,
                        titleOverride = activeComputerTitle,
                        modifier = Modifier.onSizeChanged { size ->
                            if (size.height > 0 && sectionHeaderHeightsPx[DrawerStickySectionKind.PROJECTS] != size.height) {
                                sectionHeaderHeightsPx[DrawerStickySectionKind.PROJECTS] = size.height
                            }
                        },
                    )
                }

                DrawerStickySectionKind.RECENTS -> {
                    DrawerRecentsSectionHeader(
                        recentsGroupId = recentsGroupId,
                        recentsTargetProjectId = recentsTargetProjectId,
                        recentsCount = recentsCount,
                        statusCounts = recentsStatusCounts,
                        isRecentsCollapsed = isRecentsCollapsed,
                        isSticky = true,
                        coordinator = coordinator,
                        onNewConversation = onNewConversation,
                        modifier = Modifier.onSizeChanged { size ->
                            if (size.height > 0 && sectionHeaderHeightsPx[DrawerStickySectionKind.RECENTS] != size.height) {
                                sectionHeaderHeightsPx[DrawerStickySectionKind.RECENTS] = size.height
                            }
                        },
                    )
                }
            }
            if (!showTier2) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = colors.subtleDivider,
                )
            }
        }
    }
}

@Composable
private fun DrawerComputerRow(
    entry: DrawerListEntry.RuntimeSectionHeader,
    status: HostStatusShown,
    animated: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val statusWord = status.hostStatusWord(lang)
    val isOnline = statusWord == null && status.state != HostShown.TRYING
    val isTrying = status.state == HostShown.TRYING
    val statusSlot = status.hostStatusSlot()
    val leadingTint = if (isOnline) colors.inkReading else colors.inkSecondary
    val nameColor = if (isOnline) colors.inkReading else colors.inkSecondary
    val voice = DeviceGroupingHelper.computerRowVoice(
        title = entry.title,
        projectCount = entry.projectCount,
        isCollapsed = entry.isCollapsed,
        statusCounts = entry.statusCounts,
        hostStatusWord = statusWord,
        language = lang,
    )
    val stateDesc = if (entry.isCollapsed) tr("Collapsed", "已收起") else tr("Expanded", "已展开")
    val trailingStatus: @Composable () -> Unit = {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(UeSpec.Distance.INLINE.dp),
        ) {
            if (entry.isCollapsed && entry.statusCounts.hasAny) {
                DrawerStatusSignals(
                    counts = entry.statusCounts,
                    tagPrefix = "sidebar-computer-collapsed",
                    tagSuffix = entry.sectionKey,
                )
            }
            if (!isOnline && statusWord != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(style.spacing.s6),
                ) {
                    if (isTrying) {
                        PocketIonBrandRingSpinner(size = UeSpec.Ring.INLINE.dp, animated = animated)
                    } else {
                        StatusDot(
                            color = statusSlot.fillColor(colors),
                            size = UeSpec.Row.DOT.dp,
                            glow = false,
                        )
                    }
                    Text(
                        text = statusWord,
                        style = style.typography.bodySmall,
                        color = if (isTrying) colors.inkSecondary else statusSlot.textColor(colors),
                        maxLines = 1,
                    )
                }
            }
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = UeSpec.Row.ONE.dp)
            .clickable(role = Role.Button, onClick = onToggle)
            .padding(start = DrawerNameStart.Section, end = DrawerEnd.disclosure(entry.isCollapsed))
            .semantics(mergeDescendants = true) {
                contentDescription = voice
                stateDescription = stateDesc
            }
            .testTag(entry.testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DrawerEnd.Overlap),
    ) {
        DrawerLeadingGlyph(
            icon = if (entry.isCloud) SolidGlyphs.Cloud else SolidGlyphs.Laptop,
            tint = leadingTint,
        )
        DrawerTitleLine(
            modifier = Modifier
                .weight(1f)
                .padding(start = style.spacing.s12 - DrawerEnd.Overlap),
            count = {
                if (entry.isCollapsed) {
                    DrawerCollapsedCount(
                        count = entry.projectCount,
                        style = style.typography.bodyLarge,
                        tag = "computer-collapsed-count-${entry.sectionKey}",
                        isAlone = isAccessibilityTextSize(),
                    )
                }
            },
            signals = { trailingStatus() },
        ) {
            Text(
                text = entry.title,
                style = style.typography.titleMedium,
                color = nameColor,
                maxLines = drawerNameMaxLines(),
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        DrawerDisclosureButton(
            label = entry.title,
            isCollapsed = entry.isCollapsed,
            onClick = onToggle,
            modifier = Modifier
                .clearAndSetSemantics {}
                .testTag("computer-toggle-${entry.sectionKey}"),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DrawerProjectHeaderRow(
    project: ProjectWorkspace,
    projectItems: List<CascadeSummary>,
    statusCounts: SidebarTaskStatusCounts = SidebarTaskStatusCounts.EMPTY,
    isCollapsed: Boolean,
    nestedUnderRuntime: Boolean,
    isPinnedGroup: Boolean,
    showHostDisambiguation: Boolean = false,
    isSticky: Boolean,
    coordinator: AntigravityCoreCoordinator,
    onSelectProject: (String) -> Unit,
    onNewConversation: (String) -> Unit,
    onOpenProjectCustomizations: (projectId: String, projectName: String) -> Unit,
    onRevealProjectInFinder: (projectId: String) -> Unit,
    onCopyProjectName: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val isCloudProject = project.runtime == ProjectRuntimeTarget.CLOUD
    val isLocalProject = !isCloudProject
    val displayProjectName = if (coordinator.isVerificationMode && isCloudProject && !project.name.contains("/")) {
        "acme/${project.name}"
    } else {
        project.name
    }
    var projectMenuExpanded by remember(project.id, isSticky) { mutableStateOf(false) }
    val isFolded = isCollapsed && projectItems.isNotEmpty()
    val showsConversations = !isCollapsed && projectItems.isNotEmpty()
    val showInlineCloud = !nestedUnderRuntime && isCloudProject
    val projectVoice = DeviceGroupingHelper.projectRowVoice(
        title = displayProjectName,
        conversationCount = projectItems.size,
        isCollapsed = isFolded,
        statusCounts = statusCounts,
        isCloudInline = showInlineCloud,
        language = lang,
    )
    val projectStateDesc = if (projectItems.isEmpty()) {
        ""
    } else if (isCollapsed) {
        tr("Collapsed", "已收起")
    } else {
        tr("Expanded", "已展开")
    }

    Box(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = {
                        if (projectItems.isNotEmpty()) {
                            coordinator.workspaceStore.toggleProjectExpanded(
                                projectId = project.id,
                                persist = !coordinator.isVerificationMode,
                            )
                        } else {
                            onSelectProject(project.id)
                        }
                    },
                    onLongClick = { projectMenuExpanded = true },
                )
                .heightIn(min = UeSpec.Row.CONVERSATION.dp)
                .padding(start = DrawerNameStart.Section, end = DrawerEnd.AddConversation)
                .semantics {
                    contentDescription = projectVoice
                    if (projectStateDesc.isNotEmpty()) stateDescription = projectStateDesc
                }
                .testTag(if (isSticky) "sticky-project-header-${project.id}" else "project-header-${project.id}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DrawerEnd.Overlap),
        ) {
            Box(
                modifier = Modifier
                    .width(style.spacing.s24)
                    .semantics {
                        stateDescription = if (isCloudProject) "cloud" else "local"
                    }
                    .testTag(if (isSticky) "sticky-project-runtime-icon-${project.id}" else "project-runtime-icon-${project.id}"),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.animation.Crossfade(
                    targetState = showsConversations,
                    animationSpec = tween(if (style.reducedMotion) 0 else 150),
                    label = "drawer_folder_icon",
                ) { isOpen ->
                    Icon(
                        imageVector = if (isOpen) LineGlyphs.FolderOpen else LineGlyphs.Folder,
                        contentDescription = null,
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(style.iconSizes.mark),
                    )
                }
            }
            val hostSubline = if (!nestedUnderRuntime && !isCloudProject && showHostDisambiguation) {
                DeviceGroupingHelper.cleanDeviceLabel(project.hostName, fallback = "")
            } else {
                ""
            }
            DrawerTitleLine(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = style.spacing.s12 - DrawerEnd.Overlap),
                count = {
                    if (isFolded) {
                        DrawerCollapsedCount(
                            count = projectItems.size,
                            style = style.typography.bodyLarge,
                            tag = if (isSticky) "sticky-project-collapsed-count-${project.id}" else "project-collapsed-count-${project.id}",
                            isAlone = isAccessibilityTextSize(),
                        )
                    }
                },
                signals = {
                    if (isFolded) {
                        DrawerStatusSignals(
                            counts = statusCounts,
                            modifier = Modifier.padding(start = UeSpec.Distance.INLINE.dp),
                            tagPrefix = if (isSticky) "sticky-project-collapsed" else "project-collapsed",
                            tagSuffix = project.id,
                        )
                    }
                },
            ) {
                Column(modifier = Modifier.weight(1f, fill = false)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(style.spacing.s6),
                    ) {
                        Text(
                            text = displayProjectName,
                            style = style.typography.titleMedium,
                            color = colors.inkReading,
                            maxLines = drawerNameMaxLines(),
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (showInlineCloud) {
                            Icon(
                                imageVector = LineGlyphs.Cloud,
                                contentDescription = null,
                                tint = colors.inkSecondary,
                                modifier = Modifier
                                    .size(15.dp)
                                    .testTag(if (isSticky) "sticky-project-cloud-mark-${project.id}" else "project-cloud-mark-${project.id}"),
                            )
                        }
                    }
                    if (hostSubline.isNotEmpty()) {
                        Text(
                            text = hostSubline,
                            style = style.typography.bodySmall,
                            color = colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag(
                                if (isSticky) "sticky-project-host-subline-${project.id}" else "project-host-subline-${project.id}",
                            ),
                        )
                    }
                }
            }
            DrawerTrailingButton(
                icon = LineGlyphs.Plus,
                contentDescription = tr("New conversation in ${project.name}", "在 ${project.name} 中新建对话"),
                glyphSize = style.iconSizes.toolbar,
                onClick = { onNewConversation(project.id) },
                modifier = Modifier.testTag(if (isSticky) "sticky-project-add-${project.id}" else "project-add-${project.id}"),
            )
        }

        if (projectMenuExpanded) {
            DropdownMenu(
                expanded = true,
                onDismissRequest = { projectMenuExpanded = false },
                containerColor = MaterialTheme.antigravityColors.surfaceMenu,
                shape = RoundedCornerShape(style.radii.card),
                modifier = Modifier.testTag(if (isSticky) "sticky-project-context-menu-${project.id}" else "project-context-menu-${project.id}"),
            ) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (isPinnedGroup) {
                                tr("Unpin project", "取消置顶项目")
                            } else {
                                tr("Pin entire project", "置顶整个项目")
                            },
                            color = colors.inkReading,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = LineGlyphs.Pin,
                            contentDescription = null,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        projectMenuExpanded = false
                        coordinator.toggleProjectPinned(project.id)
                    },
                    modifier = Modifier.testTag("project-menu-pin-${project.id}"),
                )
                DropdownMenuItem(
                    text = { Text(tr("Copy project name", "复制项目名称"), color = colors.inkReading) },
                    leadingIcon = {
                        Icon(
                            imageVector = LineGlyphs.Copy,
                            contentDescription = null,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        projectMenuExpanded = false
                        onCopyProjectName(displayProjectName)
                    },
                    modifier = Modifier.testTag("project-menu-copy-name-${project.id}"),
                )
                HorizontalDivider(color = colors.subtleDivider)
                DropdownMenuItem(
                    text = { Text(tr("New conversation in project", "在项目中新建对话"), color = colors.inkReading) },
                    leadingIcon = {
                        Icon(
                            imageVector = LineGlyphs.Plus,
                            contentDescription = null,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        projectMenuExpanded = false
                        onNewConversation(project.id)
                    },
                    modifier = Modifier.testTag("project-menu-new-conv-${project.id}"),
                )
                DropdownMenuItem(
                    text = { Text(tr("Project rules & skills", "项目规则与技能"), color = colors.inkReading) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Hub,
                            contentDescription = null,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        projectMenuExpanded = false
                        onOpenProjectCustomizations(project.id, project.name)
                    },
                    modifier = Modifier.testTag("project-menu-rules-skills-${project.id}"),
                )
                if (isLocalProject) {
                    DropdownMenuItem(
                        text = { Text(tr("Reveal in Finder on Mac", "在 Mac 访达中显示"), color = colors.inkReading) },
                        leadingIcon = {
                            Icon(
                                imageVector = SolidGlyphs.Laptop,
                                contentDescription = null,
                                tint = colors.inkSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        onClick = {
                            projectMenuExpanded = false
                            onRevealProjectInFinder(project.id)
                        },
                        modifier = Modifier.testTag("project-menu-reveal-finder-${project.id}"),
                    )
                }
            }
        }
    }
}

/** The rows of the drawer with the places of their sticky headers. */
private class DrawerListHolder(var list: Pair<List<DrawerListEntry>, DrawerStickyIndexMap>)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DrawerConversationRow(
    summary: CascadeSummary,
    isSelected: Boolean,
    hasFailedSend: Boolean = false,
    isRetryingSend: Boolean = false,
    displayTitle: String = summary.title,
    animated: Boolean = true,
    nameStart: Dp,
    isNotLive: Boolean,
    modifier: Modifier = Modifier,
    isMenuExpanded: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    menuContent: @Composable () -> Unit = {},
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val activePillBg = colors.slotIonBlue.copy(alpha = if (colors.isDark) 0.16f else 0.14f)
    val pressedPillBg = colors.inkReading.copy(alpha = if (colors.isDark) 0.12f else 0.08f)
    val containerModifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = spacing.s12)
        .clip(RoundedCornerShape(style.radii.drawer))
        .let { base ->
            when {
                isMenuExpanded -> base.background(pressedPillBg)
                isSelected -> base.background(colors.surfaceSegmentSelected)
                else -> base
            }
        }

    Box(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = containerModifier
                .heightIn(min = UeSpec.Row.CONVERSATION.dp)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(start = nameStart - spacing.s12, end = spacing.s16, top = spacing.s6, bottom = spacing.s6)
                .testTag("conversation-row-${summary.cascadeId}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s8),
        ) {
            val category = SidebarTaskStatusHelper.classifyConversation(
                status = summary.status,
                pendingInteractionTitle = summary.pendingInteractionTitle,
                isUnread = summary.isUnread,
                hasFailedSend = hasFailedSend,
                isRetryingSend = isRetryingSend,
                isBackgroundWorking = summary.isBackgroundWorking,
                hasRunningSubagents = summary.hasRunningSubagents,
                isConnected = !isNotLive,
            )
            // Without a mark it says when it was last heard of. Next to a large name there is no room for that.
            val showsTime = category == null && !isRetryingSend
            val isTextLarge = isAccessibilityTextSize()
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayTitle,
                    style = style.typography.rowTitle.copy(
                        fontWeight = if (isSelected || summary.isUnread) FontWeight.Medium else FontWeight.Normal,
                    ),
                    color = when {
                        isSelected -> colors.inkSelected
                        summary.isUnread -> colors.inkReading
                        else -> colors.inkBody
                    },
                    maxLines = drawerNameMaxLines(),
                    overflow = TextOverflow.Ellipsis,
                )
                if (showsTime && isTextLarge) DrawerRowTime(summary, isNotLive)
            }
            if (!showsTime) {
                DrawerConversationMark(
                    summary = summary,
                    category = category,
                    isRetryingSend = isRetryingSend,
                    hasFailedSend = hasFailedSend,
                    animated = animated,
                )
            } else if (!isTextLarge) {
                DrawerRowTime(summary, isNotLive)
            }
        }
        menuContent()
    }
}

/** What the row says on its right, [category] as the titles count it. */
@Composable
private fun DrawerConversationMark(
    summary: CascadeSummary,
    category: SidebarQuickStatusFilter?,
    hasFailedSend: Boolean,
    isRetryingSend: Boolean,
    animated: Boolean,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    when {
        hasFailedSend -> {
            DrawerFailedSendDot(
                cascadeId = summary.cascadeId,
                tagPrefix = "drawer-failed-dot",
                outerSize = style.iconSizes.row,
            )
        }

        isRetryingSend -> {
            val retryingDesc = UeWords.sendingAgain(LocalAppLanguage.current)
            Box(
                modifier = Modifier
                    .semantics { contentDescription = retryingDesc }
                    .testTag("drawer-retrying-${summary.cascadeId}"),
                contentAlignment = Alignment.Center,
            ) {
                PocketIonBrandRingSpinner(
                    size = UeSpec.Ring.INLINE.dp,
                    tint = colors.slotAmber,
                    animated = animated,
                )
            }
        }

        category == SidebarQuickStatusFilter.WAITING -> DrawerStateDot(UeConversationState.NEEDS_YOU, colors.slotAmber)

        summary.isBackgroundWorking -> {
            val bgCount = summary.effectiveRunningBackgroundTaskCount
            Icon(
                imageVector = LineGlyphs.Terminal,
                contentDescription = tr(
                    if (bgCount == 1) "1 task running" else "$bgCount tasks running",
                    "$bgCount 个后台任务运行中",
                ),
                tint = colors.inkSecondary,
                modifier = Modifier
                    .size(style.iconSizes.row)
                    .testTag("drawer-background-task-${summary.cascadeId}"),
            )
        }

        category == SidebarQuickStatusFilter.RUNNING -> {
            PocketIonBrandRingSpinner(
                size = UeSpec.Ring.INLINE.dp,
                animated = animated,
                modifier = Modifier.saysState(UeConversationState.RUNNING, LocalAppLanguage.current),
            )
        }

        category == SidebarQuickStatusFilter.FAILED -> DrawerStateDot(UeConversationState.FAILED, colors.slotCoral)

        category == SidebarQuickStatusFilter.UNREAD_DONE -> DrawerStateDot(UeConversationState.UNREAD, colors.slotEmerald)
    }
}

@Composable
private fun DrawerStateDot(state: UeConversationState, color: Color) {
    StatusDot(
        color = color,
        size = LocalPocketIonStyle.current.metrics.statusDotSize,
        glow = false,
        modifier = Modifier.saysState(state, LocalAppLanguage.current),
    )
}

private fun Modifier.saysState(state: UeConversationState, language: AppLanguage): Modifier =
    semantics { contentDescription = state.voice(language).orEmpty() }

@Composable
private fun DrawerRowTime(summary: CascadeSummary, isNotLive: Boolean) {
    // Of a lost computer's conversation only this is known: when it was last heard of.
    val state = if (isNotLive) UeConversationState.NOT_CONNECTED else UeConversationState.READ
    RowTime(
        cascadeId = summary.cascadeId,
        thenMs = summary.updatedAtEpochMs,
        state = state.voice(LocalAppLanguage.current),
    )
}

@Composable
private fun DrawerFailedSendDot(
    cascadeId: String,
    tagPrefix: String,
    outerSize: Dp = 18.dp,
) {
    val colors = MaterialTheme.antigravityColors
    val failedDesc = UeWords.couldntSend(LocalAppLanguage.current)
    Box(
        modifier = Modifier
            .size(outerSize)
            .semantics { contentDescription = failedDesc }
            .testTag("$tagPrefix-$cascadeId"),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(outerSize)
                .clip(CircleShape)
                .background(colors.statusError.copy(alpha = 0.22f)),
        )
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(colors.statusError),
        )
    }
}

internal fun hostScopeMenuIconTint(
    colors: AntigravityExtendedColors,
    isSelected: Boolean,
): Color = if (isSelected) colors.accentPeriwinkle else colors.inkSecondary

internal fun hostDeviceMenuGlyphColor(
    colors: AntigravityExtendedColors,
    isOnline: Boolean,
    isSelected: Boolean,
): Color {
    val baseColor = if (isSelected) colors.accentPeriwinkle else colors.inkReading
    val glyphAlpha = if (isOnline) {
        if (isSelected) 1.0f else 0.90f
    } else {
        if (isSelected) 0.82f else 0.48f
    }
    return baseColor.copy(alpha = glyphAlpha)
}

@Composable
private fun HostDeviceMenuIcon(
    status: HostStatusShown,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val isOnline = status.state != HostShown.OFFLINE
    val glyphColor = hostDeviceMenuGlyphColor(
        colors = colors,
        isOnline = isOnline,
        isSelected = isSelected,
    )
    val statusColor = status.hostStatusSlot().fillColor(colors)

    Canvas(
        modifier = modifier
            .size(width = 24.dp, height = 20.dp)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
    ) {
        val strokeWidth = 1.6.dp.toPx()
        val screenLeft = 3.2.dp.toPx()
        val screenTop = 4.6.dp.toPx()
        val screenWidth = 15.1.dp.toPx()
        val screenHeight = 9.8.dp.toPx()
        val screenCorner = CornerRadius(1.8.dp.toPx(), 1.8.dp.toPx())

        if (isSelected) {
            drawRoundRect(
                color = glyphColor,
                topLeft = Offset(screenLeft, screenTop),
                size = Size(screenWidth, screenHeight),
                cornerRadius = screenCorner,
            )
        } else {
            drawRoundRect(
                color = glyphColor,
                topLeft = Offset(screenLeft + strokeWidth / 2f, screenTop + strokeWidth / 2f),
                size = Size(screenWidth - strokeWidth, screenHeight - strokeWidth),
                cornerRadius = screenCorner,
                style = Stroke(width = strokeWidth),
            )
        }

        val baseHeight = 1.8.dp.toPx()
        val baseLeft = 1.2.dp.toPx()
        val baseWidth = 19.1.dp.toPx()
        val baseTop = screenTop + screenHeight + 0.5.dp.toPx()
        drawRoundRect(
            color = glyphColor,
            topLeft = Offset(baseLeft, baseTop),
            size = Size(baseWidth, baseHeight),
            cornerRadius = CornerRadius(baseHeight / 2f, baseHeight / 2f),
        )

        val dotCenter = Offset(19.5.dp.toPx(), 4.8.dp.toPx())
        drawCircle(
            color = Color.Transparent,
            radius = 4.2.dp.toPx(),
            center = dotCenter,
            blendMode = BlendMode.Clear,
        )
        if (isOnline) {
            drawCircle(
                color = statusColor,
                radius = 3.0.dp.toPx(),
                center = dotCenter,
            )
        } else {
            val ringStroke = 1.5.dp.toPx()
            drawCircle(
                color = statusColor,
                radius = 3.0.dp.toPx() - ringStroke / 2f,
                center = dotCenter,
                style = Stroke(width = ringStroke),
            )
        }
    }
}

internal fun shouldShowHomeCloudReauthBanner(
    isVerificationMode: Boolean,
    connectionState: dev.antigravity.shared.domain.ConnectionState,
    isConnectingToHost: Boolean,
): Boolean = !isVerificationMode &&
    connectionState.hasPairedBackend &&
    connectionState.activeHost?.channel == dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY &&
    connectionState.requiresCloudSignIn &&
    !isConnectingToHost &&
    !connectionState.isConnecting &&
    connectionState.lifecyclePhase !is dev.antigravity.shared.protocol.ConnectionLifecyclePhase.Connecting

internal data class BalancedPillWidthAllocation(
    val primaryWidthPx: Int,
    val secondaryWidthPx: Int,
)

/**
 * Pure width-allocation math for a 2-pill horizontal selector row (Home workspace + branch pills)
 * so a long branch name never starves or collapses the workspace pill.
 */
internal fun allocateBalancedPillWidths(
    availableWidthPx: Int,
    spacingPx: Int,
    primaryIdealPx: Int,
    secondaryIdealPx: Int,
): BalancedPillWidthAllocation {
    val safePrimary = primaryIdealPx.coerceAtLeast(0)
    val safeSecondary = secondaryIdealPx.coerceAtLeast(0)
    val effectiveSpacing = if (safeSecondary > 0) spacingPx.coerceAtLeast(0) else 0
    val budget = (availableWidthPx - effectiveSpacing).coerceAtLeast(0)
    if (budget <= 0) return BalancedPillWidthAllocation(0, 0)
    if (safeSecondary == 0) {
        return BalancedPillWidthAllocation(safePrimary.coerceAtMost(budget), 0)
    }
    if (safePrimary + safeSecondary <= budget) {
        return BalancedPillWidthAllocation(safePrimary, safeSecondary)
    }
    val primaryShare = budget / 2
    val secondaryShare = budget - primaryShare
    return when {
        safePrimary <= primaryShare -> BalancedPillWidthAllocation(
            primaryWidthPx = safePrimary,
            secondaryWidthPx = (budget - safePrimary).coerceAtLeast(0),
        )
        safeSecondary <= secondaryShare -> BalancedPillWidthAllocation(
            primaryWidthPx = (budget - safeSecondary).coerceAtLeast(0),
            secondaryWidthPx = safeSecondary,
        )
        else -> BalancedPillWidthAllocation(
            primaryWidthPx = primaryShare,
            secondaryWidthPx = secondaryShare,
        )
    }
}

@Composable
internal fun HomeSelectorPillRow(
    modifier: Modifier = Modifier,
    spacing: Dp = 8.dp,
    content: @Composable () -> Unit,
) {
    Layout(
        content = content,
        modifier = modifier,
    ) { measurables, constraints ->
        if (measurables.isEmpty()) {
            return@Layout layout(constraints.minWidth, constraints.minHeight) {}
        }
        val spacingPx = spacing.roundToPx()
        val childBaseConstraints = constraints.copy(minWidth = 0, minHeight = 0)

        if (measurables.size == 1) {
            val placeable = measurables[0].measure(childBaseConstraints)
            val totalWidth = if (constraints.hasBoundedWidth) {
                constraints.maxWidth.coerceAtLeast(constraints.minWidth)
            } else {
                placeable.width.coerceAtLeast(constraints.minWidth)
            }
            val totalHeight = placeable.height.coerceAtLeast(constraints.minHeight)
            return@Layout layout(totalWidth, totalHeight) {
                placeable.placeRelative(0, (totalHeight - placeable.height) / 2)
            }
        }

        val primaryMeasurable = measurables[0]
        val secondaryMeasurable = measurables[1]
        val intrinsicHeightHint = if (constraints.hasBoundedHeight) constraints.maxHeight else Constraints.Infinity
        val primaryIdeal = primaryMeasurable.maxIntrinsicWidth(intrinsicHeightHint).coerceAtLeast(0)
        val secondaryIdeal = secondaryMeasurable.maxIntrinsicWidth(intrinsicHeightHint).coerceAtLeast(0)

        val allocation = if (constraints.hasBoundedWidth) {
            allocateBalancedPillWidths(
                availableWidthPx = constraints.maxWidth,
                spacingPx = spacingPx,
                primaryIdealPx = primaryIdeal,
                secondaryIdealPx = secondaryIdeal,
            )
        } else {
            BalancedPillWidthAllocation(primaryIdeal, secondaryIdeal)
        }

        val primaryPlaceable = primaryMeasurable.measure(
            childBaseConstraints.copy(maxWidth = allocation.primaryWidthPx.coerceAtLeast(0)),
        )
        val hasSecondary = secondaryIdeal > 0
        val effectiveSpacing = if (hasSecondary) spacingPx else 0
        val remainingForSecondary = if (constraints.hasBoundedWidth) {
            (constraints.maxWidth - effectiveSpacing - primaryPlaceable.width).coerceAtLeast(0)
        } else {
            allocation.secondaryWidthPx
        }
        val secondaryPlaceable = secondaryMeasurable.measure(
            childBaseConstraints.copy(maxWidth = remainingForSecondary.coerceAtLeast(0)),
        )

        val totalWidth = if (constraints.hasBoundedWidth) {
            constraints.maxWidth.coerceAtLeast(constraints.minWidth)
        } else {
            val secondSpan = if (secondaryPlaceable.width > 0) effectiveSpacing + secondaryPlaceable.width else 0
            (primaryPlaceable.width + secondSpan).coerceAtLeast(constraints.minWidth)
        }
        val totalHeight = maxOf(primaryPlaceable.height, secondaryPlaceable.height, constraints.minHeight)

        layout(totalWidth, totalHeight) {
            primaryPlaceable.placeRelative(0, (totalHeight - primaryPlaceable.height) / 2)
            if (secondaryPlaceable.width > 0) {
                secondaryPlaceable.placeRelative(
                    x = primaryPlaceable.width + effectiveSpacing,
                    y = (totalHeight - secondaryPlaceable.height) / 2,
                )
            }
        }
    }
}

/**
 * Merges synced projects (authoritative from KMP `ConversationSyncStore`) with locally created /
 * fixture projects in `WorkspaceAndAutomationStore`, preferring synced projects whenever an entry
 * represents the same project by id, stable `localProjectId`, `cloudProjectId`, or workspace URI.
 */
internal fun mergeAuthoritativeProjects(
    syncedProjects: List<ProjectWorkspace>,
    workspaceProjects: List<ProjectWorkspace>,
    preferWorkspaceFixtures: Boolean = false,
): List<ProjectWorkspace> {
    if (preferWorkspaceFixtures) {
        return (workspaceProjects + syncedProjects).distinctBy { it.id }
    }
    if (syncedProjects.isEmpty()) return workspaceProjects.distinctBy { it.id }
    if (workspaceProjects.isEmpty()) return syncedProjects.distinctBy { it.id }

    fun normalizeUri(uri: String): String = uri.trim().trimEnd('/').lowercase()
    fun hostKey(project: ProjectWorkspace): String = when {
        project.runtime == ProjectRuntimeTarget.CLOUD -> "cloud"
        !project.originInstanceUuid.isNullOrBlank() -> project.originInstanceUuid!!.trim().lowercase()
        else -> project.hostName.trim().lowercase()
    }

    val seenIds = HashSet<String>(syncedProjects.size + workspaceProjects.size)
    val seenLocalIds = HashSet<String>()
    val seenCloudIds = HashSet<String>()
    val seenUris = HashSet<String>()
    val merged = ArrayList<ProjectWorkspace>(syncedProjects.size + workspaceProjects.size)

    fun recordAndAdd(project: ProjectWorkspace, allowDedupeAgainstSynced: Boolean) {
        if (!seenIds.add(project.id)) return
        val hk = hostKey(project)
        val localKey = project.localProjectId?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { "$hk|$it" }
        val cloudKey = project.cloudProjectId?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val uriKey = normalizeUri(project.workspaceUri).takeIf { it.isNotEmpty() }?.let { "$hk|$it" }
        if (allowDedupeAgainstSynced) {
            if (localKey != null && localKey in seenLocalIds) return
            if (cloudKey != null && cloudKey in seenCloudIds) return
            if (uriKey != null && uriKey in seenUris) return
        }
        if (localKey != null) seenLocalIds.add(localKey)
        if (cloudKey != null) seenCloudIds.add(cloudKey)
        if (uriKey != null) seenUris.add(uriKey)
        merged.add(project)
    }

    for (project in syncedProjects) {
        recordAndAdd(project, allowDedupeAgainstSynced = false)
    }
    for (project in workspaceProjects) {
        recordAndAdd(project, allowDedupeAgainstSynced = true)
    }
    return merged
}
