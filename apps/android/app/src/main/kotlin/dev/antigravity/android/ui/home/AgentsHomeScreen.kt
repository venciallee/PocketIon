package dev.antigravity.android.ui.home

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityMaterialSearchBarPill
import dev.antigravity.android.core.ui.components.AntigravityMaterialSheetContainer
import dev.antigravity.android.core.ui.components.AntigravityPullToRefreshIndicator
import dev.antigravity.android.core.ui.components.PocketIonBrandMark
import dev.antigravity.android.core.ui.components.PocketIonBrandMarkStatus
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonRowRhythm
import dev.antigravity.android.core.ui.components.PocketIonSegmentedGroup
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonStateCard
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.components.pocketIonSegmentedShape
import dev.antigravity.android.core.ui.components.antigravityDismissKeyboardOnTap
import dev.antigravity.android.core.ui.icons.toMaterialIcon
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.AntigravityExtendedColors
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.ui.hostStatusSlot
import dev.antigravity.android.ui.hostStatusText
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.antigravityColors
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.chat.ComposerAttachmentsStrip
import dev.antigravity.android.ui.chat.SlashCommandHighlightVisualTransformation
import dev.antigravity.android.ui.chat.resolvePromptCapsuleColors
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.PromptCapsuleKind
import dev.antigravity.shared.model.RemoteConnectionChannel
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Public
import dev.antigravity.android.ui.chat.AddContextSheetScreen
import dev.antigravity.android.ui.chat.ComposerModelAssistChip
import dev.antigravity.android.ui.chat.MentionAutocompletePopup
import dev.antigravity.android.ui.chat.SlashCommandAutocompletePopup
import dev.antigravity.android.ui.chat.VoiceComposerInputCard
import dev.antigravity.android.ui.chat.VoiceLanguageDropdownMenu
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonConfirmDialog
import dev.antigravity.android.core.ui.components.PocketIonModalDialog
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import androidx.compose.material3.OutlinedTextField
import dev.antigravity.android.ui.chat.ConversationMenuDropdown
import dev.antigravity.shared.model.ConversationMenuModel
import dev.antigravity.shared.model.ConversationMenuSurface
import dev.antigravity.shared.model.HomeSectionRowBudget
import dev.antigravity.shared.model.SidebarQuickStatusFilter
import dev.antigravity.android.ui.chat.formatComposerModelPillParts
import dev.antigravity.android.ui.chat.isComposerExpandedState
import dev.antigravity.android.ui.chat.rememberVoiceDictationController
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.DeviceSwitchEntryPoint
import dev.antigravity.shared.domain.ApprovalRiskClassifier
import dev.antigravity.shared.domain.BatchApprovalItemOutcome
import dev.antigravity.shared.domain.WorkspaceAndAutomationStore
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.SidebarTaskStatusCounts
import dev.antigravity.shared.model.SidebarTaskStatusHelper
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AppLocalizationFormatter
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ConversationSearchMatcher
import dev.antigravity.shared.model.ConversationSortField
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.DeviceGroupingHelper
import dev.antigravity.shared.model.DisplayGroupBy
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RepoBranchesSnapshot
import dev.antigravity.shared.model.SlashCommandExecutionKind
import dev.antigravity.shared.model.SlashCommandItem
import dev.antigravity.shared.model.UserGreetingFormatter
import dev.antigravity.shared.model.localizedTitle
import dev.antigravity.shared.protocol.ConnectionLifecyclePhase
import dev.antigravity.shared.protocol.ConnectionPowerPolicy
import dev.antigravity.shared.protocol.HostBusinessSyncState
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
    onOpenReSignIn: () -> Unit = {},
    onExitDemoMode: () -> Unit = {},
    composerDraftOverride: String? = null,
    highlightAddContextButton: Boolean = false,
    highlightPermissionsPill: Boolean = false,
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
    val homeDraftInputText by remember(coordinator) {
        coordinator.chatState.map { it.homeDraftInputText }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) { coordinator.chatState.value.homeDraftInputText },
    )
    val composerWorkflowCommand by remember(coordinator) {
        coordinator.chatState.map { it.composerWorkflowCommand }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(coordinator) { coordinator.chatState.value.composerWorkflowCommand },
    )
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
    var projectMenuExpanded by remember { mutableStateOf(false) }
    var isBranchSheetOpen by rememberSaveable { mutableStateOf(false) }
    var isSearchOpen by rememberSaveable(initialSearchOpen) { mutableStateOf(initialSearchOpen) }
    LaunchedEffect(searchOpenTriggerNonce) {
        if (searchOpenTriggerNonce > 0) {
            isSearchOpen = true
        }
    }
    val pendingChecks by coordinator.pendingApprovalChecks.collectAsStateWithLifecycle()
    val hostScope = connectionState.selectedHostScope
    var isBatchApproving by remember(hostScope) { mutableStateOf(false) }
    var approvingCascadeIds by remember(hostScope) { mutableStateOf<Set<String>>(emptySet()) }
    val failedApprovalReasons = remember(hostScope) { mutableStateMapOf<String, String>() }
    val collapsingApprovedRows = remember(hostScope) { mutableStateMapOf<String, CascadeSummary>() }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var overrideDraftText by rememberSaveable(composerDraftOverride) {
        mutableStateOf(composerDraftOverride ?: "")
    }
    val draftText = if (composerDraftOverride != null) overrideDraftText else homeDraftInputText
    fun updateHomeDraft(updated: String) {
        if (composerDraftOverride != null) {
            overrideDraftText = updated
        } else {
            coordinator.chatStore.setHomeDraftInputText(updated)
        }
    }

    val pairedLocalHosts = remember(
        connectionState.knownHosts,
        connectionState.availableRelayInstances,
        connectionState.activeHost,
        connectionState.selectedHostScope,
    ) {
        val authoritativeRelayIds = if (connectionState.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY &&
            connectionState.availableRelayInstances.isNotEmpty()
        ) {
            connectionState.availableRelayInstances.map { it.uuid }.toSet()
        } else {
            null
        }
        val selectedLocalId = (connectionState.selectedHostScope as? AgentsHostFilterScope.LocalHost)?.id
        connectionState.knownHosts
            .filter {
                it.instanceId != "unpaired" &&
                    it.instanceId != "antigravity-cloud" &&
                    !it.hostname.equals("cloud", ignoreCase = true) &&
                    (authoritativeRelayIds == null ||
                        it.channel != RemoteConnectionChannel.CLOUD_RELAY ||
                        it.instanceId in authoritativeRelayIds ||
                        it.instanceId == connectionState.activeHost?.instanceId ||
                        it.instanceId == selectedLocalId)
            }
            .distinctBy { it.instanceId }
    }

    val allProjects = remember(
        workspaceState.projects,
        syncState.projects,
        hostScope,
        connectionState.knownHosts,
        connectionState.activeHost,
    ) {
        (workspaceState.projects + syncState.projects)
            .distinctBy { it.id }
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
        isCloudOnlyOnline,
    ) {
        if (isExplicitNoProjectSelected) {
            null
        } else {
            allProjects.firstOrNull { it.id == workspaceState.selectedProjectId }
                ?: when {
                    hostScope is AgentsHostFilterScope.AntigravityCloud ||
                        (hostScope is AgentsHostFilterScope.AllHosts && isCloudOnlyOnline) ->
                        allProjects.firstOrNull { it.runtime == ProjectRuntimeTarget.CLOUD }
                    else ->
                        allProjects.firstOrNull { it.runtime != ProjectRuntimeTarget.CLOUD }
                            ?: allProjects.firstOrNull()
                }
        }
    }
    val isCloudScopedForProjectPlaceholder = hostScope is AgentsHostFilterScope.AntigravityCloud ||
        (hostScope is AgentsHostFilterScope.AllHosts && isCloudOnlyOnline)
    val isShowingProjectLoadingPlaceholder = selectedProject == null &&
        !isExplicitNoProjectSelected &&
        !coordinator.isVerificationMode &&
        syncState.isRefreshing &&
        !(isCloudScopedForProjectPlaceholder && syncState.lastSyncedAtEpochMs > 0L)
    val selectedProjectName = when {
        isExplicitNoProjectSelected -> tr("No Project", "无项目")
        selectedProject != null -> selectedProject.name
        isShowingProjectLoadingPlaceholder -> tr("Loading...", "加载中…")
        coordinator.isVerificationMode -> "ledger-svc"
        else -> tr("No Project", "无项目")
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
    val isCurrentHostOnline = coordinator.isVerificationMode || !connectionState.hasPairedBackend || connectionState.isHostScopeOnline(hostScope)

    var isHomePullRefreshing by remember { mutableStateOf(false) }
    val homePullRefreshState = rememberPullToRefreshState()
    val isHomePullToRefreshEnabled = !coordinator.isVerificationMode && connectionState.hasPairedBackend

    fun triggerHomePullRefresh() {
        if (isHomePullRefreshing || !isHomePullToRefreshEnabled) return
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            isHomePullRefreshing = true
            try {
                if (isHostOnline) {
                    coordinator.refreshAvailableRelayHosts(verifyEndToEnd = true)
                    coordinator.refreshWorkspacesAndSummaries(skipRelayListRefresh = true)
                } else {
                    coordinator.reconnectNow()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Connection and sync errors are surfaced via connectionState / syncState.
            } finally {
                isHomePullRefreshing = false
            }
        }
    }

    fun appendSyncSuffix(base: String): String {
        if (coordinator.isVerificationMode || !connectionState.hasPairedBackend || !isHostOnline || isConnectingToHost) {
            return base
        }
        return when (activeTargetSyncState) {
            HostBusinessSyncState.SYNCING -> lang.t("$base · Syncing", "$base · 正在同步")
            HostBusinessSyncState.STALE, HostBusinessSyncState.DEGRADED -> lang.t("$base · Sync delayed", "$base · 同步延迟")
            HostBusinessSyncState.UNAVAILABLE -> lang.t("$base · Offline", "$base · 离线")
            HostBusinessSyncState.FRESH, HostBusinessSyncState.UNKNOWN -> base
        }
    }

    val hostDisplayName = remember(hostScope, connectionState, pairedLocalHosts, isHostOnline, isConnectingToHost, isCloudOnlyOnline, activeTargetSyncState, lang, coordinator.isVerificationMode) {
        if (!coordinator.isVerificationMode && connectionState.hasPairedBackend && !connectionState.isDeviceNetworkReachable) {
            return@remember lang.t("No Network", "无网络")
        }
        when (hostScope) {
            AgentsHostFilterScope.AntigravityCloud -> {
                if (!coordinator.isVerificationMode && connectionState.hasPairedBackend && !isConnectingToHost && !isHostOnline) {
                    lang.t("Cloud · Offline", "云端 · 离线")
                } else {
                    appendSyncSuffix(lang.t("Cloud", "云端"))
                }
            }
            is AgentsHostFilterScope.LocalHost -> {
                val baseName = hostScope.name.ifBlank { lang.t("Desktop", "桌面设备") }
                if (!coordinator.isVerificationMode && connectionState.hasPairedBackend && !isConnectingToHost && !isHostOnline) {
                    lang.t("$baseName · Offline", "$baseName · 离线")
                } else {
                    appendSyncSuffix(baseName)
                }
            }
            AgentsHostFilterScope.AllHosts -> {
                if (coordinator.isVerificationMode) {
                    connectionState.activeHost?.hostname?.takeIf { it.isNotBlank() } ?: lang.t("Desktop", "桌面设备")
                } else if (connectionState.hasPairedBackend) {
                    if (!isConnectingToHost && isCloudOnlyOnline) {
                        lang.t("Cloud Only", "仅云端")
                    } else if (pairedLocalHosts.size > 1) {
                        if (isConnectingToHost) {
                            lang.t("All Hosts", "全部主机")
                        } else if (isHostOnline) {
                            appendSyncSuffix(lang.t("All Hosts", "全部主机"))
                        } else {
                            lang.t("All Hosts · Offline", "全部主机 · 离线")
                        }
                    } else {
                        val activeName = connectionState.activeHost?.hostname?.takeIf { it.isNotBlank() } ?: lang.t("Desktop", "桌面设备")
                        if (isConnectingToHost) {
                            activeName
                        } else if (isHostOnline) {
                            appendSyncSuffix(activeName)
                        } else {
                            lang.t("$activeName · Offline", "$activeName · 离线")
                        }
                    }
                } else {
                    lang.t("Desktop", "桌面设备")
                }
            }
        }
    }

    val hostDotColor = activeTargetSyncState.hostStatusSlot(
        cloud = hostScope == AgentsHostFilterScope.AntigravityCloud ||
            (hostScope == AgentsHostFilterScope.AllHosts && isCloudOnlyOnline),
    ).fillColor(colors)

    var openList by remember(hostScope) { mutableStateOf<HomeList?>(null) }
    var selectedConversation by remember(hostScope) { mutableStateOf<String?>(null) }
    LaunchedEffect(openList, selectedConversation) {
        if (openList == null) selectedConversation?.let { id ->
            selectedConversation = null
            onOpenConversation(id)
        }
    }
    val workingLabel = tr("Working…", "正在处理…")
    fun runningSubtitle(runtime: String, summary: CascadeSummary, focus: String?): String {
        if (summary.isBackgroundWorking) {
            val bgCount = summary.effectiveRunningBackgroundTaskCount
            val bgLabel = lang.t(
                if (bgCount == 1) "1 task running" else "$bgCount tasks running",
                "$bgCount 个后台任务运行中",
            )
            return if (hostScope is AgentsHostFilterScope.AllHosts) "$runtime · $bgLabel" else bgLabel
        }
        val raw = (focus ?: summary.statusSubtitle).trim()
        val action = if (raw.isBlank() || raw.equals("Running", true) || raw == "运行中" ||
            raw.startsWith("Step ", true) || raw.contains(" · Step ", true)) workingLabel else raw
        return if (hostScope is AgentsHostFilterScope.AllHosts) "$runtime · $action" else action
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
                    SidebarTaskStatusHelper.classifyConversation(
                        status = summary.status,
                        pendingInteractionTitle = summary.pendingInteractionTitle,
                        isUnread = summary.isUnread,
                        hasFailedSend = summary.cascadeId in failedSendCascadeIds,
                        isRetryingSend = summary.cascadeId in retryingSendCascadeIds,
                        isBackgroundWorking = summary.isBackgroundWorking,
                        hasRunningSubagents = summary.hasRunningSubagents,
                    ) == SidebarQuickStatusFilter.UNREAD_DONE
            }
            .sortedByDescending { it.updatedAtEpochMs }
    }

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
    val view = LocalView.current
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

    val homeSlashMatches = remember(
        draftText,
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
        if (composerDraftOverride != null || isSlashPopupDismissed) {
            emptyList()
        } else if (isSlashPopupForced) {
            coordinator.filteredSlashCommands(
                draft = "/",
                isRemoteAgent = isSelectedProjectCloud,
                isNewConversation = true,
            )
        } else {
            coordinator.filteredSlashCommands(
                draft = draftText,
                isRemoteAgent = isSelectedProjectCloud,
                isNewConversation = true,
            )
        }
    }

    // Also stays open, with a loading line, while a typed `/query` waits for skills that are still loading.
    val isHomeSlashPopupOpen = homeSlashMatches.isNotEmpty() || (
        composerDraftOverride == null &&
            !isSlashPopupDismissed &&
            settingsState.isRefreshingSlashCommands &&
            coordinator.isAwaitingSlashMatches(
                draft = draftText,
                hasMatches = false,
                isRemoteAgent = isSelectedProjectCloud,
            )
        )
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

    val homeMentionContext = remember(draftText, composerDraftOverride, isMentionPopupDismissed, isHomeSlashPopupOpen) {
        if (composerDraftOverride != null || isMentionPopupDismissed || isHomeSlashPopupOpen) {
            null
        } else {
            dev.antigravity.shared.model.MentionContextEngine.activeMentionContext(draftText)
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
        updateHomeDraft("")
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
        val latestDraft = if (composerDraftOverride != null) {
            overrideDraftText
        } else {
            coordinator.chatState.value.homeDraftInputText
        }
        val rawText = latestDraft.trim()
        val workflowPrefix = coordinator.chatState.value.composerWorkflowCommand?.trim().orEmpty()
        val attachments = workspaceState.attachedComposerChips
        if (rawText.isEmpty() && attachments.isEmpty() && workflowPrefix.isEmpty()) return
        val text = when {
            workflowPrefix.isEmpty() -> rawText
            rawText.isEmpty() -> workflowPrefix
            rawText.startsWith(workflowPrefix, ignoreCase = true) -> rawText
            else -> "$workflowPrefix $rawText"
        }
        if (workflowPrefix.isEmpty()) {
            val clientAction = SlashCommandItem.matchImmediateClientAction(text)
            if (clientAction != null && handleHomeClientSlashAction(clientAction, rawDraftForArgs = text)) {
                return
            }
        }
        coordinator.chatStore.setComposerWorkflowCommand(null)
        if (coordinator.isVerificationMode) {
            updateHomeDraft("")
            coordinator.workspaceStore.clearComposerChips()
            coordinator.chatStore.setActiveCascade("cas-rate-limiter")
            effectiveSendScope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    coordinator.sendMessage(
                        cascadeId = "cas-rate-limiter",
                        message = text,
                        attachments = attachments,
                        modelId = settingsState.selectedModelId,
                        effort = settingsState.selectedEffort,
                        mode = settingsState.selectedMode,
                        agentPersona = settingsState.selectedAgentPersona,
                        isCloud = isSelectedProjectCloud,
                        permissionPreset = activePermissionPreset,
                        isOptimisticDraft = false,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Surfaced via chatStore.stepLoadErrorText
                }
            }
            onOpenConversation("cas-rate-limiter")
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
        updateHomeDraft("")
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

    fun performBatchHaptic(isSuccess: Boolean) {
        val constant = if (isSuccess) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                HapticFeedbackConstants.CONFIRM
            } else {
                HapticFeedbackConstants.KEYBOARD_TAP
            }
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                HapticFeedbackConstants.REJECT
            } else {
                HapticFeedbackConstants.LONG_PRESS
            }
        }
        view.performHapticFeedback(constant)
    }

    fun launchBatchApprovals(
        targetSummaries: List<CascadeSummary>,
        isSingleRetry: Boolean,
    ) {
        if (!isCurrentHostOnline) return
        if (!isSingleRetry && isBatchApproving) return
        val items = coordinator.buildBatchApprovalItems(targetSummaries)
            .filter { !it.isQuestionOnly && it.cascadeId !in pendingChecks }
        val targets = items.map { it.toTarget() }
        if (targets.isEmpty()) return

        if (!isSingleRetry) {
            isBatchApproving = true
        }
        val targetIds = targets.map { it.cascadeId }.toSet()
        val snapshotById = targetSummaries.associateBy { it.cascadeId }
        approvingCascadeIds = approvingCascadeIds + targetIds
        targetIds.forEach { failedApprovalReasons.remove(it) }
        val isZh = lang == AppLanguage.ZH_HANS

        effectiveSendScope.launch {
            var approvedCount = 0
            var failedCount = 0
            coordinator.resolveBatchApprovals(
                targets = targets,
                maxConcurrency = 4,
                onItemResolved = { cid, outcome ->
                    approvingCascadeIds = approvingCascadeIds - cid
                    when (outcome) {
                        BatchApprovalItemOutcome.Approved -> {
                            approvedCount += 1
                            failedApprovalReasons.remove(cid)
                            if (!style.reducedMotion) {
                                snapshotById[cid]?.let { snapshot ->
                                    collapsingApprovedRows[cid] = snapshot
                                }
                            }
                        }
                        is BatchApprovalItemOutcome.Failed -> {
                            failedCount += 1
                            failedApprovalReasons[cid] = ApprovalRiskClassifier.conciseFailureReason(
                                rawReason = outcome.message,
                                isChinese = isZh,
                            )
                        }
                        BatchApprovalItemOutcome.Changed -> {
                            failedCount += 1
                            failedApprovalReasons[cid] = if (isZh) "内容已变化" else "action changed"
                        }
                        BatchApprovalItemOutcome.Checking -> { failedApprovalReasons.remove(cid) }
                        BatchApprovalItemOutcome.SkippedQuestion -> Unit
                    }
                },
            )
            if (!isSingleRetry) {
                isBatchApproving = false
            }
            approvingCascadeIds = approvingCascadeIds - targetIds

            if (failedCount > 0) {
                performBatchHaptic(isSuccess = false)
            } else if (approvedCount > 0) {
                performBatchHaptic(isSuccess = true)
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

    val renderWaiting: @Composable (CascadeSummary, PocketIonSegmentedPosition, Int, Boolean) -> Unit = { summary, pos, idx, inSheet ->
        val relTime = AppLocalizationFormatter.localizeRelativeTime(summary.relativeTimeLabel, lang)
        val isQuestionOnly = coordinator.isWaitingConversationQuestionOnly(summary)
        val request = coordinator.buildBatchApprovalItems(listOf(summary)).firstOrNull()
        val action = when {
            isQuestionOnly -> tr("Answer a question", "回答问题")
            request?.isCommandPreview == true -> tr("Run a command", "运行命令")
            waitingIconForSummary(summary) == Icons.Rounded.Public -> tr("Open a page", "打开页面")
            else -> tr("Review request", "查看请求")
        }
        val waitingReason = if (request?.riskLevel == dev.antigravity.shared.domain.ApprovalRiskLevel.HIGH) {
            action + tr(" · risky", " · 高风险")
        } else action
        val failureReason = failedApprovalReasons[summary.cascadeId]
        val subtitleText = when {
            summary.cascadeId in pendingChecks -> tr("Approval unconfirmed", "审批结果待核对")
            !isCurrentHostOnline -> tr("Host offline", "主机离线")
            failureReason != null -> tr("Failed · $failureReason", "失败 · $failureReason")
            relTime.isNotBlank() -> "$waitingReason · $relTime"
            else -> waitingReason
        }
        HomeNeedsYouSegmentedRow(
            title = coordinator.displayTitleForSummary(summary),
            subtitle = subtitleText,
            isWaiting = true,
            waitingIcon = waitingIconForSummary(summary),
            animated = !coordinator.isVerificationMode,
            segmentPosition = pos,
            isOffline = !isCurrentHostOnline,
            isApproving = summary.cascadeId in approvingCascadeIds,
            failureReason = failureReason,
            onCheckClick = if (summary.cascadeId in pendingChecks) {
                { coordinator.requestApprovalCheck(summary.cascadeId) }
            } else null,
            onRetryClick = if (failureReason != null && isCurrentHostOnline) {
                {
                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    launchBatchApprovals(
                        targetSummaries = listOf(summary),
                        isSingleRetry = true,
                    )
                }
            } else {
                null
            },
            cascadeIdForTags = summary.cascadeId,
            onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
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

    val renderRunning: @Composable (CascadeSummary, PocketIonSegmentedPosition, Boolean) -> Unit = { summary, pos, inSheet ->
        val activity by remember(coordinator, summary.cascadeId) {
            coordinator.chatState.map { state ->
                val steps = state.stepsByCascadeId[summary.cascadeId].orEmpty()
                val user = steps.lastOrNull { it.type == dev.antigravity.shared.model.CortexStepType.USER_INPUT }
                val focus = steps.asReversed().asSequence().takeWhile { it !== user }
                    .mapNotNull { it.focusUpdate?.trim()?.takeIf(String::isNotEmpty) }.firstOrNull()
                focus to user?.takeUnless { it.isQueuedInOutbox || it.isOptimisticLocal }?.createdAtEpochMs
            }.distinctUntilChanged()
        }.collectAsStateWithLifecycle(initialValue = Pair<String?, Long?>(null, null))
        val runtimePrefix = if (summary.isCloud) {
            tr("Cloud", "云端")
        } else {
            summary.originHostName?.takeIf { it.isNotBlank() } ?: tr("Desktop", "桌面设备")
        }
        val isStaleRunning = !coordinator.isVerificationMode &&
            (activeTargetSyncState == HostBusinessSyncState.STALE ||
                activeTargetSyncState == HostBusinessSyncState.DEGRADED)
        val runningRowSubtitle = if (isStaleRunning) {
            val relTime = AppLocalizationFormatter.localizeRelativeTime(summary.relativeTimeLabel, lang)
            if (relTime.isNotBlank()) {
                tr("Updated $relTime · Syncing", "上次更新 $relTime · 正在恢复同步")
            } else {
                tr("Syncing latest status", "正在恢复同步")
            }
        } else {
            runningSubtitle(runtimePrefix, summary, activity.first)
        }
        HomeNeedsYouSegmentedRow(
            title = coordinator.displayTitleForSummary(summary),
            subtitle = runningRowSubtitle,
            startedAt = activity.second?.takeUnless { isStaleRunning },
            isWaiting = false,
            waitingIcon = Icons.Rounded.Terminal,
            animated = !coordinator.isVerificationMode,
            segmentPosition = pos,
            onClick = { openHomeRow(summary.cascadeId, inSheet) },
            modifier = Modifier.testTag(if (inSheet) "sheet-running-${summary.cascadeId}" else "home-running-item-${summary.cascadeId}"),
        )
    }

    val renderUnread: @Composable (CascadeSummary, PocketIonSegmentedPosition, Boolean) -> Unit = { summary, pos, inSheet ->
        val isError = summary.status == CortexStepStatus.ERROR
        val runtimePrefix = if (summary.isCloud) {
            tr("Cloud", "云端")
        } else {
            summary.originHostName?.takeIf { it.isNotBlank() } ?: tr("Desktop", "桌面设备")
        }
        val rawPreview = summary.lastMessagePreview?.trim().orEmpty()
        val bodyText = when {
            rawPreview.isNotEmpty() -> rawPreview
            isError -> tr("Failed", "执行失败")
            summary.statusSubtitle.isNotBlank() -> summary.statusSubtitle.trim()
            else -> tr("Completed", "已完成")
        }
        val unreadSubtitle = if (hostScope == AgentsHostFilterScope.AllHosts) {
            "$runtimePrefix · $bodyText"
        } else {
            bodyText
        }
        val relTime = AppLocalizationFormatter.localizeRelativeTime(summary.relativeTimeLabel, lang)
        HomeUnreadSegmentedRow(
            title = coordinator.displayTitleForSummary(summary),
            subtitle = unreadSubtitle,
            isError = isError,
            trailingTime = relTime.takeIf { it.isNotBlank() },
            segmentPosition = pos,
            onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                openHomeRow(summary.cascadeId, inSheet)
            },
            modifier = Modifier.testTag(
                if (inSheet) "sheet-unread-${summary.cascadeId}" else "home-unread-item-${summary.cascadeId}",
            ),
        )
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
            // Top bar: Hamburger · Bounded Centered Host Pill · Search
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .antigravityDismissKeyboardOnTap()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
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
                            modifier = Modifier.size(24.dp),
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

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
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
                                .semantics {
                                    stateDescription = when {
                                        isConnectingToHost -> lang.t("Connecting", "连接中")
                                        !coordinator.isVerificationMode &&
                                            connectionState.hasPairedBackend &&
                                            !connectionState.isDeviceNetworkReachable -> lang.t("No Network", "无网络")
                                        !coordinator.isVerificationMode &&
                                            connectionState.hasPairedBackend &&
                                            !isHostOnline -> lang.t("Offline", "离线")
                                        else -> activeTargetSyncState.hostStatusText(lang)
                                    }
                                }
                                .testTag("host-switcher-pill"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(radii.chip),
                                color = Color.Transparent,
                                border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .height(style.metrics.filterPillHeight)
                                        .padding(start = spacing.s10, end = if (showHostChevron) spacing.s8 else spacing.s12),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                                ) {
                                    if (isConnectingToHost) {
                                        PocketIonBrandRingSpinner(
                                            size = style.iconSizes.inline,
                                            animated = !coordinator.isVerificationMode,
                                            modifier = Modifier.testTag("host-switcher-loading-indicator"),
                                        )
                                    } else {
                                        StatusDot(
                                            color = hostDotColor,
                                            size = style.metrics.statusDotSize,
                                            glow = false,
                                        )
                                    }
                                    Text(
                                        text = hostDisplayName,
                                        style = style.typography.labelLarge,
                                        color = colors.inkReading,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (showHostChevron) {
                                        Icon(
                                            imageVector = Icons.Rounded.KeyboardArrowDown,
                                            contentDescription = tr("Switch host", "切换主机"),
                                            tint = colors.inkSecondary,
                                            modifier = Modifier.size(style.iconSizes.row),
                                        )
                                    }
                                }
                            }
                        }

                        DropdownMenu(
                            expanded = hostMenuExpanded,
                            onDismissRequest = { hostMenuExpanded = false },
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            if (!coordinator.isVerificationMode && connectionState.hasPairedBackend && !isHostOnline) {
                                if (!isConnectingToHost) {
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
                                    val offlineReason = ConnectionPowerPolicy.formatConciseOfflineReason(
                                        isDeviceNetworkReachable = connectionState.isDeviceNetworkReachable,
                                        requiresCloudSignIn = connectionState.requiresCloudSignIn,
                                        errorText = connectionState.errorText,
                                        isChinese = isZh,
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
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                            .testTag("host-menu-offline-reason"),
                                    )
                                }
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (connectionState.requiresCloudSignIn) {
                                                tr("Sign in with Google", "重新登录 Google")
                                            } else {
                                                tr("Reconnect Now", "立即重连")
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
                                        tr("All Hosts (Cloud & Local)", "所有主机（云端与本地）"),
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
                                        tr("Antigravity (Cloud)", "Antigravity（云端）"),
                                        color = colors.inkReading,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (isCloudSelected) Icons.Rounded.Cloud else Icons.Outlined.Cloud,
                                        contentDescription = null,
                                        tint = hostScopeMenuIconTint(colors = colors, isSelected = isCloudSelected),
                                    )
                                },
                                onClick = {
                                    val clickedAt = coordinator.deviceSwitchTelemetry.nowMs()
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
                                val status = connectionState.displaySyncState(
                                    AgentsHostFilterScope.LocalHost(host.instanceId, host.hostname),
                                    hostSyncHealthMap, coordinator.isVerificationMode,
                                )
                                val hostOnline = status != HostBusinessSyncState.UNAVAILABLE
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
                                            val versionBadge = RemoteHostInstance.formatHostVersionBadge(host.version, lang)
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            ) {
                                                Text(
                                                    text = stateLabel,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = status.hostStatusSlot().fillColor(colors),
                                                    maxLines = 1,
                                                )
                                                if (versionBadge != null) {
                                                    Text(
                                                        text = "·",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = colors.inkMuted,
                                                    )
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Outlined.Sell,
                                                            contentDescription = null,
                                                            tint = colors.inkMuted,
                                                            modifier = Modifier.size(11.dp),
                                                        )
                                                        Text(
                                                            text = versionBadge,
                                                            style = MaterialTheme.typography.labelSmall.copy(
                                                                fontFamily = FontFamily.Monospace,
                                                            ),
                                                            color = colors.inkSecondary,
                                                            maxLines = 1,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    leadingIcon = {
                                        HostDeviceMenuIcon(
                                            isOnline = hostOnline,
                                            status = status,
                                            isSelected = isSelectedHost,
                                        )
                                    },
                                    onClick = {
                                        val clickedAt = coordinator.deviceSwitchTelemetry.nowMs()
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

                if (showSearchAction) {
                    IconButton(
                        onClick = { isSearchOpen = !isSearchOpen },
                        modifier = Modifier
                            .size(AntigravityDesignTokens.MinTouchTarget)
                            .testTag("btn-search"),
                    ) {
                        Icon(
                            imageVector = if (isSearchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = tr("Search conversations", "搜索会话"),
                            tint = colors.inkReading,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.size(AntigravityDesignTokens.MinTouchTarget))
                }
            }

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                    val homeOverlayCanvasHeight = maxHeight
                    Column(modifier = Modifier.fillMaxSize()) {
                        val approvalCount = waitingApprovalSummaries.size
                        val unreadCount = unreadSummaries.size
                        val runningCount = runningSummaries.size
                        val activeHomeListCount =
                            (if (approvalCount > 0) 1 else 0) +
                                (if (unreadCount > 0) 1 else 0) +
                                (if (runningCount > 0) 1 else 0)
                        val hasBothHomeLists = showNeedsApprovalBanner && activeHomeListCount >= 2
                        val disableHomeLayoutMotion = style.reducedMotion || coordinator.isVerificationMode
                        val homeSpatialSpec = remember(disableHomeLayoutMotion) {
                            AntigravityMotion.Springs.defaultSpatial<IntSize>(reducedMotion = disableHomeLayoutMotion)
                        }
                        val homeFadeSpec = remember(disableHomeLayoutMotion) {
                            AntigravityMotion.Springs.defaultEffects<Float>(reducedMotion = disableHomeLayoutMotion)
                        }
                        val homeSectionEnter = remember(homeFadeSpec, homeSpatialSpec) {
                            fadeIn(animationSpec = homeFadeSpec) +
                                expandVertically(animationSpec = homeSpatialSpec, expandFrom = Alignment.Top)
                        }
                        val homeSectionExit = remember(homeFadeSpec, homeSpatialSpec) {
                            fadeOut(animationSpec = homeFadeSpec) +
                                shrinkVertically(animationSpec = homeSpatialSpec, shrinkTowards = Alignment.Top)
                        }
                        val homeScrollState = rememberScrollState()
                        val showHomeStatusBanners = connectionState.isDemoMode ||
                            shouldShowHomeCloudReauthBanner(
                                isVerificationMode = coordinator.isVerificationMode,
                                connectionState = connectionState,
                                isConnectingToHost = isConnectingToHost,
                            ) ||
                            (!syncState.errorText.isNullOrBlank() &&
                                syncState.errorText!!.contains("Cloud state sync failed"))

                        // Material 3 / M3 Expressive native pull-to-refresh wrapping the scrollable Home canvas
                        BoxWithConstraints(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .pullToRefresh(
                                    isRefreshing = isHomePullRefreshing,
                                    state = homePullRefreshState,
                                    enabled = isHomePullToRefreshEnabled &&
                                        homeSlashMatches.isEmpty() &&
                                        homeMentionContext == null,
                                    onRefresh = ::triggerHomePullRefresh,
                                )
                                .testTag("home-pull-refresh"),
                        ) {
                            val viewportHeight = maxHeight
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(homeScrollState)
                                    .antigravityDismissKeyboardOnTap(
                                        enabled = homeSlashMatches.isEmpty() && homeMentionContext == null,
                                    ),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = viewportHeight),
                                    verticalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    // Top slot: contextual status banners (plus compact hero when both lists are active)
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        if (connectionState.isDemoMode) {
                                            Surface(
                                                onClick = onExitDemoMode,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                                                    .testTag("home-demo-mode-banner"),
                                                shape = RoundedCornerShape(14.dp),
                                                color = colors.surfaceCard,
                                                border = BorderStroke(1.dp, colors.accentPeriwinkle.copy(alpha = 0.35f)),
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    StatusDot(color = colors.accentPeriwinkle, size = 8.dp, glow = false)
                                                    Text(
                                                        text = tr(
                                                            "Offline Demo · Sample data",
                                                            "离线演示模式 · 本地示例数据",
                                                        ),
                                                        style = MaterialTheme.typography.bodySmall.copy(
                                                            fontSize = 13.sp,
                                                            fontWeight = FontWeight.Medium,
                                                        ),
                                                        color = colors.inkReading,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                    Text(
                                                        text = tr("Pair Host", "配对主机"),
                                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                        color = colors.accentPeriwinkle,
                                                        modifier = Modifier.testTag("btn-exit-demo-mode"),
                                                    )
                                                    Icon(
                                                        imageVector = Icons.Rounded.ChevronRight,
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
                                                    .padding(horizontal = 16.dp, vertical = 6.dp)
                                                    .testTag("home-google-reauth-banner"),
                                                shape = RoundedCornerShape(16.dp),
                                                color = colors.surfaceAmberTint,
                                                border = BorderStroke(1.dp, colors.statusWaiting.copy(alpha = 0.35f)),
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    StatusDot(color = colors.statusWaiting, size = 8.dp, glow = false)
                                                    Text(
                                                        text = tr(
                                                            "Google sign-in session required. Tap to sign in.",
                                                            "需要登录 Google 会话，点击立即登录。",
                                                        ),
                                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                                                        color = colors.inkReading,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                    Icon(
                                                        imageVector = Icons.Rounded.ChevronRight,
                                                        contentDescription = null,
                                                        tint = colors.accentPeriwinkle,
                                                        modifier = Modifier.size(20.dp),
                                                    )
                                                }
                                            }
                                        } else if (!syncState.errorText.isNullOrBlank() &&
                                            syncState.errorText!!.contains("Cloud state sync failed")
                                        ) {
                                            Surface(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 16.dp, vertical = 6.dp)
                                                    .testTag("home-cloud-sync-error-banner"),
                                                shape = RoundedCornerShape(14.dp),
                                                color = colors.surfaceCard,
                                                border = BorderStroke(1.dp, colors.statusError.copy(alpha = 0.35f)),
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    StatusDot(color = colors.statusError, size = 7.dp, glow = false)
                                                    Text(
                                                        text = tr(
                                                            syncState.errorText.orEmpty(),
                                                            "Antigravity 云端状态同步重试 3 次后失败，请点击重试或下拉刷新。",
                                                        ),
                                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                                                        color = colors.inkReading,
                                                        maxLines = 3,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                    TextButton(
                                                        onClick = {
                                                            scope.launch {
                                                                try {
                                                                    coordinator.refreshWorkspacesAndSummaries(skipRelayListRefresh = true)
                                                                } catch (e: CancellationException) {
                                                                    throw e
                                                                } catch (_: Throwable) {
                                                                    // Error state remains visible in syncState.errorText.
                                                                }
                                                            }
                                                        },
                                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                        modifier = Modifier.testTag("btn-home-cloud-sync-retry"),
                                                    ) {
                                                        Text(
                                                            text = tr("Retry", "重试"),
                                                            style = MaterialTheme.typography.labelMedium,
                                                            color = colors.accentPeriwinkle,
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        AnimatedVisibility(
                                            visible = hasBothHomeLists,
                                            enter = homeSectionEnter,
                                            exit = homeSectionExit,
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .antigravityDismissKeyboardOnTap(
                                                        enabled = homeSlashMatches.isEmpty() && homeMentionContext == null,
                                                    )
                                                    .padding(horizontal = spacing.s20)
                                                    .then(
                                                        if (hasBothHomeLists) {
                                                            Modifier.testTag("home-hero-canvas")
                                                        } else {
                                                            Modifier
                                                        },
                                                    ),
                                                contentAlignment = Alignment.TopStart,
                                            ) {
                                                if (showGreeting) {
                                                    val greetingDisplayName = if (coordinator.isVerificationMode) {
                                                        connectionState.userDisplayName ?: "Alex"
                                                    } else {
                                                        connectionState.userDisplayName
                                                    }
                                                    val heroGreetingText = remember(greetingDisplayName, lang) {
                                                        UserGreetingFormatter.homeHeroGreeting(greetingDisplayName, language = lang)
                                                    }
                                                    val busyPartsEn = buildList {
                                                        if (approvalCount > 0) {
                                                            add(if (approvalCount == 1) "1 needs you" else "$approvalCount need you")
                                                        }
                                                        if (unreadCount > 0) {
                                                            add("$unreadCount unread")
                                                        }
                                                        if (runningCount > 0) {
                                                            add("$runningCount running")
                                                        }
                                                    }
                                                    val busyPartsZh = buildList {
                                                        if (approvalCount > 0) add("$approvalCount 项待处理")
                                                        if (unreadCount > 0) add("$unreadCount 项未读")
                                                        if (runningCount > 0) add("$runningCount 项运行中")
                                                    }
                                                    val busyHeadlineText = tr(
                                                        busyPartsEn.joinToString(" · "),
                                                        busyPartsZh.joinToString(" · "),
                                                    )
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(spacing.s12),
                                                        modifier = Modifier.padding(vertical = spacing.s8),
                                                    ) {
                                                        PocketIonBrandMark(size = 40.dp, tint = colors.inkReading)
                                                        Column(Modifier.weight(1f)) {
                                                            Text(
                                                                text = heroGreetingText,
                                                                style = style.typography.bodyMedium,
                                                                color = colors.inkSecondary,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.testTag("home-greeting"),
                                                            )
                                                            Text(
                                                                text = busyHeadlineText,
                                                                style = style.typography.titleMedium,
                                                                color = colors.inkReading,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.testTag("home-greeting-subtitle"),
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        if (!hasBothHomeLists && !showHomeStatusBanners) {
                                            Spacer(modifier = Modifier.height(0.dp))
                                        }
                                    }

                                    // Middle slot (Board 027 Calm / Single List): vertically centered Hero Canvas
                                    AnimatedVisibility(
                                        visible = !hasBothHomeLists,
                                        enter = homeSectionEnter,
                                        exit = homeSectionExit,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .antigravityDismissKeyboardOnTap(
                                                    enabled = homeSlashMatches.isEmpty() && homeMentionContext == null,
                                                )
                                                .padding(horizontal = spacing.s24, vertical = spacing.s16)
                                                .then(
                                                    if (!hasBothHomeLists) {
                                                        Modifier.testTag("home-hero-canvas")
                                                    } else {
                                                        Modifier
                                                    },
                                                ),
                                            contentAlignment = Alignment.CenterStart,
                                        ) {
                                            if (showGreeting) {
                                                val greetingDisplayName = if (coordinator.isVerificationMode) {
                                                    connectionState.userDisplayName ?: "Alex"
                                                } else {
                                                    connectionState.userDisplayName
                                                }
                                                val heroGreetingText = remember(greetingDisplayName, lang) {
                                                    UserGreetingFormatter.homeHeroGreeting(greetingDisplayName, language = lang)
                                                }
                                                val heroHeadlineText = tr(
                                                    "I’m PocketIon, your Personal Dev Agent.",
                                                    "我是 PocketIon，你的个人助理。",
                                                )
                                                Column(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalAlignment = Alignment.Start,
                                                ) {
                                                    Surface(
                                                        modifier = Modifier.size(spacing.s48),
                                                        shape = RoundedCornerShape(radii.md12),
                                                        color = colors.surfacePopover,
                                                        border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
                                                    ) {
                                                        Box(contentAlignment = Alignment.Center) {
                                                            PocketIonBrandMark(
                                                                size = spacing.s28,
                                                                tint = colors.inkReading,
                                                            )
                                                        }
                                                    }
                                                    Spacer(modifier = Modifier.height(spacing.s12))
                                                    Text(
                                                        text = heroGreetingText,
                                                        style = style.typography.bodyLarge,
                                                        color = colors.inkSecondary,
                                                        modifier = Modifier.testTag("home-greeting"),
                                                    )
                                                    Spacer(modifier = Modifier.height(spacing.s2))
                                                    Text(
                                                        text = heroHeadlineText,
                                                        style = style.typography.headlineMedium.copy(
                                                            fontSize = 30.sp,
                                                            lineHeight = 38.sp,
                                                            fontWeight = FontWeight.Medium,
                                                        ),
                                                        color = colors.inkReading,
                                                        modifier = Modifier.testTag("home-greeting-subtitle"),
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // Bottom slot (Boards 027 & 033): Segmented `Needs you`, `Unread`, & `Running` stack directly above composer
                                    if (homeSlashMatches.isEmpty() && homeMentionContext == null && showNeedsApprovalBanner) {
                            val rowBudget = HomeSectionRowBudget.allocate(
                                needsYouCount = waitingApprovalSummaries.size,
                                unreadCount = unreadSummaries.size,
                                runningCount = runningSummaries.size,
                            )
                            val topWaiting = waitingApprovalSummaries.take(rowBudget.needsYouLimit)
                            val visibleUnread = unreadSummaries.take(rowBudget.unreadLimit)
                            val visibleRunning = runningSummaries.take(rowBudget.runningLimit)
                            val activeWaitingIds = waitingApprovalSummaries.mapTo(HashSet()) { it.cascadeId }
                            val collapsingVisibleRows = collapsingApprovedRows.values.filter {
                                it.cascadeId !in activeWaitingIds
                            }
                            val overflowItems = waitingApprovalSummaries.drop(topWaiting.size)
                            val overflowCount = overflowItems.size
                            val totalWaitingRows = topWaiting.size + if (overflowCount > 0) 1 else 0
                            val overflowIsApproving = overflowItems.any { it.cascadeId in approvingCascadeIds }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = spacing.s16),
                                verticalArrangement = Arrangement.spacedBy(spacing.s8),
                            ) {
                                val approvableCount = waitingApprovalSummaries.count {
                                    !coordinator.isWaitingConversationQuestionOnly(it) && it.cascadeId !in pendingChecks
                                }
                                val showApproveAll = (approvableCount >= 1 && isCurrentHostOnline) || isBatchApproving
                                val showNeedsYouSection = totalWaitingRows > 0 || showApproveAll || collapsingVisibleRows.isNotEmpty()
                                AnimatedVisibility(
                                    visible = showNeedsYouSection,
                                    enter = homeSectionEnter,
                                    exit = homeSectionExit,
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(spacing.s8),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = spacing.s4),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = tr("Needs you", "待你处理"),
                                                style = style.typography.titleSmall,
                                                color = colors.inkSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier
                                                    .weight(1f, fill = false)
                                                    .testTag("home-needs-approval-count"),
                                            )
                                            if (showApproveAll) {
                                                Spacer(modifier = Modifier.width(spacing.s8))
                                                Surface(
                                                    shape = CircleShape,
                                                    color = colors.tonalButtonBackground,
                                                    contentColor = colors.tonalButtonForeground,
                                                    modifier = Modifier
                                                        .height(36.dp)
                                                        .clip(CircleShape)
                                                        .alpha(if (isBatchApproving) 0.42f else 1f)
                                                        .clickable(enabled = !isBatchApproving) {
                                                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                                            launchBatchApprovals(
                                                                targetSummaries = waitingApprovalSummaries,
                                                                isSingleRetry = false,
                                                            )
                                                        }
                                                        .testTag("btn-approve-all-home"),
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(start = 12.dp, end = 16.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Check,
                                                            contentDescription = null,
                                                            tint = colors.tonalButtonForeground,
                                                            modifier = Modifier.size(16.dp),
                                                        )
                                                        Text(
                                                            text = tr("Approve all", "全部批准"),
                                                            style = style.typography.labelLarge.copy(
                                                                fontSize = 14.sp,
                                                                fontWeight = FontWeight.Medium,
                                                            ),
                                                            color = colors.tonalButtonForeground,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        if (totalWaitingRows > 0 || collapsingVisibleRows.isNotEmpty()) {
                                            PocketIonSegmentedGroup(
                                                modifier = Modifier.animateContentSize(
                                                    animationSpec = homeSpatialSpec,
                                                ),
                                            ) {
                                                topWaiting.forEachIndexed { idx, summary ->
                                                    key(summary.cascadeId) {
                                                        val pos = PocketIonSegmentedPosition.forIndex(idx, totalWaitingRows)
                                                        renderWaiting(summary, pos, idx, false)
                                                    }
                                                }
                                                collapsingVisibleRows.forEach { collapsingSummary ->
                                                    key("collapsing-${collapsingSummary.cascadeId}") {
                                                        val visibleState = remember {
                                                            MutableTransitionState(true).apply { targetState = false }
                                                        }
                                                        LaunchedEffect(visibleState.isIdle, visibleState.currentState) {
                                                            if (visibleState.isIdle && !visibleState.currentState) {
                                                                collapsingApprovedRows.remove(collapsingSummary.cascadeId)
                                                            }
                                                        }
                                                        AnimatedVisibility(
                                                            visibleState = visibleState,
                                                            exit = fadeOut(animationSpec = tween(250)) +
                                                                shrinkVertically(animationSpec = tween(250)),
                                                        ) {
                                                            HomeNeedsYouSegmentedRow(
                                                                title = coordinator.displayTitleForSummary(collapsingSummary),
                                                                subtitle = tr("Processing request…", "正在处理请求…"),
                                                                isWaiting = true,
                                                                waitingIcon = waitingIconForSummary(collapsingSummary),
                                                                animated = false,
                                                                segmentPosition = PocketIonSegmentedPosition.MIDDLE,
                                                                isOffline = false,
                                                                isApproving = true,
                                                                onClick = {},
                                                            )
                                                        }
                                                    }
                                                }
                                                if (overflowCount > 0) {
                                                    PocketIonListRow(
                                                        title = tr("$overflowCount more waiting", "还有 $overflowCount 项待处理"),
                                                        rhythm = PocketIonRowRhythm.ANDROID_M3,
                                                        segmentPosition = PocketIonSegmentedPosition.BOTTOM,
                                                        showChevron = !overflowIsApproving,
                                                        onClick = {
                                                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                                            openList = HomeList.WAITING
                                                        },
                                                        modifier = Modifier.testTag("home-needs-approval-overflow"),
                                                        leadingContent = {
                                                            Box(
                                                                modifier = Modifier.size(style.metrics.androidIconBoxSize),
                                                                contentAlignment = Alignment.Center,
                                                            ) {
                                                                StatusDot(
                                                                    color = colors.slotAmber,
                                                                    size = style.metrics.statusDotSize,
                                                                    glow = false,
                                                                )
                                                            }
                                                        },
                                                        trailingContent = if (overflowIsApproving) {
                                                            {
                                                                PocketIonBrandRingSpinner(
                                                                    size = 18.dp,
                                                                    animated = !coordinator.isVerificationMode,
                                                                    modifier = Modifier.testTag("home-needs-approval-overflow-spinner"),
                                                                )
                                                            }
                                                        } else {
                                                            null
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                val visibleUnreadIds = remember(visibleUnread) { visibleUnread.map { it.cascadeId } }
                                LaunchedEffect(visibleUnreadIds, connectionState.isConnected, coordinator.isVerificationMode) {
                                    if (coordinator.isVerificationMode || !connectionState.isConnected || visibleUnreadIds.isEmpty()) {
                                        return@LaunchedEffect
                                    }
                                    delay(150L)
                                    coordinator.prioritizeConversationPreloads(visibleUnreadIds)
                                }
                                AnimatedVisibility(
                                    visible = unreadSummaries.isNotEmpty(),
                                    enter = homeSectionEnter,
                                    exit = homeSectionExit,
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(spacing.s8),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = spacing.s4, end = spacing.s4, top = spacing.s4),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = tr("Unread · ${unreadSummaries.size}", "未读 · ${unreadSummaries.size}"),
                                                style = style.typography.titleSmall,
                                                color = colors.inkSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier
                                                    .weight(1f, fill = false)
                                                    .testTag("home-unread-count"),
                                            )
                                            Spacer(modifier = Modifier.width(spacing.s8))
                                            Surface(
                                                shape = CircleShape,
                                                color = colors.tonalButtonBackground,
                                                contentColor = colors.tonalButtonForeground,
                                                modifier = Modifier
                                                    .height(36.dp)
                                                    .clip(CircleShape)
                                                    .clickable {
                                                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                                        coordinator.markHomeUnreadReadWithUndo(unreadSummaries)
                                                    }
                                                    .testTag("btn-mark-all-read-home"),
                                            ) {
                                                Box(
                                                    modifier = Modifier.padding(horizontal = 16.dp),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text(
                                                        text = tr("Mark all read", "全部标为已读"),
                                                        style = style.typography.labelLarge.copy(
                                                            fontSize = 14.sp,
                                                            fontWeight = FontWeight.Medium,
                                                        ),
                                                        color = colors.tonalButtonForeground,
                                                    )
                                                }
                                            }
                                        }
                                        PocketIonSegmentedGroup(
                                            modifier = Modifier.animateContentSize(
                                                animationSpec = homeSpatialSpec,
                                            ),
                                        ) {
                                            val unreadOverflow = unreadSummaries.size - visibleUnread.size
                                            val totalUnreadRows = visibleUnread.size + if (unreadOverflow > 0) 1 else 0
                                            visibleUnread.forEachIndexed { idx, summary ->
                                                key(summary.cascadeId) {
                                                    renderUnread(
                                                        summary,
                                                        PocketIonSegmentedPosition.forIndex(idx, totalUnreadRows),
                                                        false,
                                                    )
                                                }
                                            }
                                            if (unreadOverflow > 0) {
                                                PocketIonListRow(
                                                    title = tr("$unreadOverflow more unread", "还有 $unreadOverflow 项未读"),
                                                    rhythm = PocketIonRowRhythm.ANDROID_M3,
                                                    segmentPosition = PocketIonSegmentedPosition.BOTTOM,
                                                    showChevron = true,
                                                    onClick = {
                                                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                                        openList = HomeList.UNREAD
                                                    },
                                                    modifier = Modifier.testTag("home-unread-overflow"),
                                                    leadingContent = {
                                                        Box(
                                                            modifier = Modifier.size(style.metrics.androidIconBoxSize),
                                                            contentAlignment = Alignment.Center,
                                                        ) {
                                                            StatusDot(
                                                                color = colors.slotEmerald,
                                                                size = style.metrics.statusDotSize,
                                                                glow = false,
                                                            )
                                                        }
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                                AnimatedVisibility(
                                    visible = runningSummaries.isNotEmpty(),
                                    enter = homeSectionEnter,
                                    exit = homeSectionExit,
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(spacing.s8),
                                    ) {
                                        Text(
                                            text = tr("Running · ${runningSummaries.size}", "运行中 · ${runningSummaries.size}"),
                                            style = style.typography.titleSmall,
                                            color = colors.inkSecondary,
                                            modifier = Modifier.padding(start = spacing.s4, end = spacing.s4, top = spacing.s4),
                                        )
                                        PocketIonSegmentedGroup(
                                            modifier = Modifier.animateContentSize(
                                                animationSpec = homeSpatialSpec,
                                            ),
                                        ) {
                                            val runningOverflow = runningSummaries.size - visibleRunning.size
                                            val total = visibleRunning.size + if (runningOverflow > 0) 1 else 0
                                            visibleRunning.forEachIndexed { idx, summary ->
                                                key(summary.cascadeId) {
                                                    renderRunning(summary, PocketIonSegmentedPosition.forIndex(idx, total), false)
                                                }
                                            }
                                            if (runningOverflow > 0) {
                                                PocketIonListRow(
                                                    title = tr("$runningOverflow more running", "还有 $runningOverflow 项运行中"),
                                                    rhythm = PocketIonRowRhythm.ANDROID_M3,
                                                    segmentPosition = PocketIonSegmentedPosition.BOTTOM,
                                                    showChevron = true,
                                                    onClick = { openList = HomeList.RUNNING },
                                                    modifier = Modifier.testTag("home-running-overflow"),
                                                    leadingContent = {
                                                        Box(Modifier.size(style.metrics.androidIconBoxSize), contentAlignment = Alignment.Center) {
                                                            PocketIonBrandRingSpinner(size = 18.dp, animated = !coordinator.isVerificationMode)
                                                        }
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                                    } else {
                                        Spacer(modifier = Modifier.height(0.dp))
                                    }
                                }
                            }

                            AntigravityPullToRefreshIndicator(
                                state = homePullRefreshState,
                                isRefreshing = isHomePullRefreshing,
                                animated = !coordinator.isVerificationMode,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .testTag("home-pull-refresh-indicator"),
                            )
                        }

                        // Unboxed Home Project/Branch Capsules + Single Machined Obsidian Composer
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp)
                                .padding(bottom = 8.dp)
                                .onSizeChanged { size ->
                                    if (size.height > 0 && homeComposerHeightPx != size.height) {
                                        homeComposerHeightPx = size.height
                                    }
                                }
                                .testTag("home-composer-card"),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                                .padding(top = spacing.s8, start = 2.dp, end = 2.dp),
                            spacing = 8.dp,
                        ) {
                            Box {
                                val isNoProjectActive = isExplicitNoProjectSelected ||
                                    (selectedProject == null && !coordinator.isVerificationMode && !isShowingProjectLoadingPlaceholder)
                                Surface(
                                    onClick = { projectMenuExpanded = true },
                                    shape = RoundedCornerShape(radii.chip),
                                    color = Color.Transparent,
                                    border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
                                    modifier = Modifier.testTag("home-project-picker"),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .height(style.metrics.filterPillHeight)
                                            .padding(start = spacing.s8, end = spacing.s8),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(spacing.s6),
                                    ) {
                                        Icon(
                                            imageVector = when {
                                                selectedProject == null -> Icons.Rounded.FolderOff
                                                isSelectedProjectCloud -> Icons.Rounded.Cloud
                                                else -> Icons.Rounded.Folder
                                            },
                                            contentDescription = when {
                                                selectedProject == null -> tr("No Project", "无项目")
                                                isSelectedProjectCloud -> tr("Cloud project", "云端项目")
                                                else -> tr("Local project", "本地项目")
                                            },
                                            tint = if (selectedProject != null && isSelectedProjectCloud) colors.slotIonBlue else colors.inkSecondary,
                                            modifier = Modifier.size(style.iconSizes.row),
                                        )
                                        Text(
                                            text = selectedProjectName,
                                            style = style.typography.labelLarge,
                                            color = colors.inkReading,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.KeyboardArrowDown,
                                            contentDescription = null,
                                            tint = colors.inkSecondary,
                                            modifier = Modifier.size(style.iconSizes.badge),
                                        )
                                    }
                                }

                                DropdownMenu(
                                    expanded = projectMenuExpanded,
                                    onDismissRequest = { projectMenuExpanded = false },
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(16.dp),
                                ) {
                                    DropdownMenuItem(
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Rounded.FolderOff,
                                                contentDescription = null,
                                                tint = colors.inkSecondary,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        },
                                        text = {
                                            Text(
                                                tr("No Project", "无项目"),
                                                color = colors.inkReading,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                        trailingIcon = {
                                            if (isNoProjectActive) {
                                                Icon(
                                                    Icons.Rounded.Check,
                                                    contentDescription = null,
                                                    tint = colors.accentPeriwinkle,
                                                )
                                            }
                                        },
                                        onClick = {
                                            projectMenuExpanded = false
                                            coordinator.selectProjectForCurrentScope(
                                                AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME,
                                            )
                                        },
                                        modifier = Modifier.testTag("home-project-option-no-project"),
                                    )
                                    HorizontalDivider(
                                        color = colors.subtleDivider,
                                        modifier = Modifier.padding(vertical = 4.dp),
                                    )
                                    if (allProjects.isEmpty() && !coordinator.isVerificationMode) {
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = if (syncState.isRefreshing) {
                                                        tr("Syncing repositories...", "正在同步仓库…")
                                                    } else {
                                                        tr(
                                                            "No repositories on $hostDisplayName",
                                                            "$hostDisplayName 上暂无仓库",
                                                        )
                                                    },
                                                    color = colors.inkSecondary,
                                                )
                                            },
                                            enabled = false,
                                            onClick = {},
                                        )
                                        DropdownMenuItem(
                                            text = { Text(tr("Sync Repositories", "同步仓库"), color = colors.inkReading) },
                                            leadingIcon = {
                                                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = colors.accentPeriwinkle)
                                            },
                                            onClick = {
                                                projectMenuExpanded = false
                                                scope.launch {
                                                    try {
                                                        coordinator.refreshWorkspacesAndSummaries(
                                                            hostScope = hostScope,
                                                            skipRelayListRefresh = false,
                                                        )
                                                    } catch (e: CancellationException) {
                                                        throw e
                                                    } catch (_: Throwable) {
                                                        // Best-effort manual refresh; error state is tracked in syncStore.
                                                    }
                                                }
                                            },
                                        )
                                    } else {
                                        val localProjects = allProjects.filter { it.runtime != ProjectRuntimeTarget.CLOUD }
                                        val cloudProjects = allProjects.filter { it.runtime == ProjectRuntimeTarget.CLOUD }
                                        val duplicateLocalProjectNames = DeviceGroupingHelper.duplicateLocalProjectNames(localProjects)
                                        if (localProjects.isNotEmpty()) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                                    .testTag("home-project-section-local"),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Computer,
                                                    contentDescription = null,
                                                    tint = colors.statusDone,
                                                    modifier = Modifier.size(13.dp),
                                                )
                                                Text(
                                                    text = tr("Local", "本地"),
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 11.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                    ),
                                                    color = colors.inkMuted,
                                                )
                                            }
                                            localProjects.forEach { project ->
                                                val isDuplicateName = project.name.trim().lowercase() in duplicateLocalProjectNames
                                                val hostSuffix = if (isDuplicateName) {
                                                    DeviceGroupingHelper.cleanDeviceLabel(project.hostName, fallback = "")
                                                } else {
                                                    ""
                                                }
                                                val pickerDisplayName = if (hostSuffix.isNotEmpty()) {
                                                    "${project.name} · $hostSuffix"
                                                } else {
                                                    project.name
                                                }
                                                DropdownMenuItem(
                                                    leadingIcon = {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Folder,
                                                            contentDescription = null,
                                                            tint = colors.inkSecondary,
                                                            modifier = Modifier.size(16.dp),
                                                        )
                                                    },
                                                    text = {
                                                        Text(
                                                            pickerDisplayName,
                                                            color = colors.inkReading,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    },
                                                    trailingIcon = {
                                                        if (project.id == selectedProject?.id) {
                                                            Icon(
                                                                Icons.Rounded.Check,
                                                                contentDescription = null,
                                                                tint = colors.accentPeriwinkle,
                                                            )
                                                        }
                                                    },
                                                    onClick = {
                                                        projectMenuExpanded = false
                                                        coordinator.selectProjectForCurrentScope(project.id)
                                                    },
                                                    modifier = Modifier.testTag("home-project-option-${project.id}"),
                                                )
                                            }
                                        }
                                        if (localProjects.isNotEmpty() && cloudProjects.isNotEmpty()) {
                                            HorizontalDivider(
                                                color = colors.subtleDivider,
                                                modifier = Modifier.padding(vertical = 4.dp),
                                            )
                                        }
                                        if (cloudProjects.isNotEmpty()) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                                    .testTag("home-project-section-cloud"),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Cloud,
                                                    contentDescription = null,
                                                    tint = colors.accentPeriwinkle,
                                                    modifier = Modifier.size(13.dp),
                                                )
                                                Text(
                                                    text = tr("Cloud", "云端"),
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 11.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                    ),
                                                    color = colors.accentPeriwinkle.copy(alpha = 0.88f),
                                                )
                                            }
                                            cloudProjects.forEach { project ->
                                                DropdownMenuItem(
                                                    leadingIcon = {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Cloud,
                                                            contentDescription = null,
                                                            tint = colors.accentPeriwinkle.copy(alpha = 0.88f),
                                                            modifier = Modifier.size(16.dp),
                                                        )
                                                    },
                                                    text = {
                                                        Text(
                                                            project.name,
                                                            color = colors.inkReading,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    },
                                                    trailingIcon = {
                                                        if (project.id == selectedProject?.id) {
                                                            Icon(
                                                                Icons.Rounded.Check,
                                                                contentDescription = null,
                                                                tint = colors.accentPeriwinkle,
                                                            )
                                                        }
                                                    },
                                                    onClick = {
                                                        projectMenuExpanded = false
                                                        coordinator.selectProjectForCurrentScope(project.id)
                                                    },
                                                    modifier = Modifier.testTag("home-project-option-${project.id}"),
                                                )
                                            }
                                        }
                                    }
                                }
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
                                Surface(
                                    onClick = { isBranchSheetOpen = true },
                                    shape = RoundedCornerShape(radii.chip),
                                    color = Color.Transparent,
                                    border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
                                    modifier = Modifier.testTag("home-branch-picker"),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .height(style.metrics.filterPillHeight)
                                            .padding(start = spacing.s8, end = spacing.s8),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(spacing.s6),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AccountTree,
                                            contentDescription = null,
                                            tint = colors.inkSecondary,
                                            modifier = Modifier.size(style.iconSizes.row),
                                        )
                                        Text(
                                            text = localizedBranchLabel,
                                            style = style.typography.labelLarge,
                                            color = colors.inkReading,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.KeyboardArrowDown,
                                            contentDescription = null,
                                            tint = colors.inkSecondary,
                                            modifier = Modifier.size(style.iconSizes.badge),
                                        )
                                    }
                                }
                            }
                        }
                        }

                        // Two-state Android 16 Material 3 Expressive Home Composer (`v2-ds-composer-budget`)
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
                        var homeEditHandoffHighlight by remember { mutableStateOf(false) }
                        var homeVoiceMenuExpanded by remember { mutableStateOf(false) }
                        val hasHomeContent = draftText.isNotBlank() ||
                            workspaceState.attachedComposerChips.isNotEmpty() ||
                            !composerWorkflowCommand.isNullOrBlank()
                        val isHomeComposerExpanded = isComposerExpandedState(
                            isInputFocused = isHomeInputFocused,
                            draftText = draftText,
                            hasAttachments = workspaceState.attachedComposerChips.isNotEmpty(),
                            workflowCommand = composerWorkflowCommand,
                        )
                        val isHomeRimElevated = isHomeComposerExpanded || voiceController.isVoiceSessionUiActive
                        val homeEditHighlightBgState = animateColorAsState(
                            targetValue = if (homeEditHandoffHighlight) {
                                colors.inkReading.copy(alpha = 0.12f)
                            } else {
                                Color.Transparent
                            },
                            animationSpec = tween(durationMillis = if (homeEditHandoffHighlight) 160 else 320),
                            label = "home-voice-edit-handoff",
                        )
                        val homeComposerShape = RoundedCornerShape(radii.xxl28)
                        val homeBorderColor by animateColorAsState(
                            targetValue = if (isHomeRimElevated) colors.slotIonBlue else colors.cardBorder,
                            animationSpec = tween(durationMillis = if (style.reducedMotion) 0 else 160),
                            label = "home-composer-border",
                        )
                        val homeBorderWidth by animateDpAsState(
                            targetValue = if (isHomeRimElevated) spacing.s2 else style.metrics.dividerThickness,
                            animationSpec = tween(durationMillis = if (style.reducedMotion) 0 else 160),
                            label = "home-composer-border-width",
                        )
                        val homeToolbarAlphaState = animateFloatAsState(
                            targetValue = if (isHomeComposerExpanded) 1f else 0f,
                            animationSpec = AntigravityMotion.Composer.toolbarFadeSpec(
                                expanding = isHomeComposerExpanded,
                                reducedMotion = style.reducedMotion,
                            ),
                            label = "home-composer-toolbar-alpha",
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

                        if (voiceController.isVoiceSessionUiActive) {
                            VoiceComposerInputCard(
                                preDictationPrefix = voiceController.preDictationDraftPrefix,
                                confirmedTranscript = voiceController.confirmedTranscript,
                                tentativeTranscript = voiceController.tentativeTranscript,
                                fallbackDraftText = draftText,
                                startedElapsedMs = voiceController.recordingStartedElapsedMs,
                                samples = voiceController.waveformSamples,
                                feed = voiceController.waveformFeed,
                                isStarting = voiceController.isStarting,
                                isRecording = voiceController.isRecording,
                                isFinishingForSend = voiceController.isFinishingForSend,
                                onCancel = {
                                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                    voiceController.cancelRecordingAndRestoreDraft()
                                },
                                onStopToEdit = {
                                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                    voiceController.stopRecordingAndKeepDraft()
                                    if (draftText.isNotBlank() || voiceController.confirmedTranscript.isNotBlank()) {
                                        runCatching { homeInputFocusRequester.requestFocus() }
                                        scope.launch {
                                            homeEditHandoffHighlight = true
                                            delay(260L)
                                            homeEditHandoffHighlight = false
                                        }
                                    }
                                },
                                modifier = Modifier.testTag("home-composer-shell"),
                            )
                        } else {
                            val homeActionInteraction = remember { MutableInteractionSource() }
                            val homeActionPressed by homeActionInteraction.collectIsPressedAsState()
                            val homeActionCornerRadius by animateDpAsState(
                                targetValue = if (homeActionPressed) {
                                    AntigravityMotion.Composer.AndroidActionPressedRadius
                                } else {
                                    AntigravityMotion.Composer.AndroidActionIdleRadius
                                },
                                animationSpec = AntigravityMotion.Composer.shapeMorphSpec(style.reducedMotion),
                                label = "home-composer-action-radius",
                            )
                            val placeholderCopy = tr(
                                "Ask anything, @ files, / actions",
                                "输入任何问题，@ 引用文件，/ 快捷操作",
                            )
                            val homeInputSlashPalette = resolvePromptCapsuleColors(PromptCapsuleKind.SLASH_COMMAND, colors)
                            val homeSlashVisual = remember(homeInputSlashPalette) {
                                SlashCommandHighlightVisualTransformation(
                                    accentColor = homeInputSlashPalette.foreground,
                                    chipBgColor = homeInputSlashPalette.fill,
                                )
                            }
                            val triggerHomeAddContext: () -> Unit = {
                                keyboardController?.hide()
                                if (coordinator.isVerificationMode) {
                                    onOpenAddContext()
                                } else {
                                    isAddContextOverlayOpen = true
                                }
                            }
                            val triggerHomeVoice: () -> Unit = {
                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                voiceController.toggleRecording(
                                    existingDraft = draftText,
                                    appLanguage = lang,
                                    contextTextHint = homeVoiceContextHint,
                                ) { updated ->
                                    updateHomeDraft(updated)
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .pointerInput(Unit) {
                                            detectTapGestures {
                                                runCatching { homeInputFocusRequester.requestFocus() }
                                                keyboardController?.show()
                                            }
                                        }
                                        .animateContentSize(
                                            animationSpec = AntigravityMotion.Composer.heightSpec(style.reducedMotion),
                                        )
                                        .testTag("home-composer-shell"),
                                    shape = homeComposerShape,
                                    color = colors.surfacePopover,
                                    border = BorderStroke(homeBorderWidth, homeBorderColor),
                                    tonalElevation = 0.dp,
                                    shadowElevation = 0.dp,
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        if (workspaceState.attachedComposerChips.isNotEmpty()) {
                                            ComposerAttachmentsStrip(
                                                chips = workspaceState.attachedComposerChips,
                                                onRemoveChip = { coordinator.workspaceStore.removeComposerChip(it) },
                                                onOpenPastedText = { activeHomePastedTextChip = it },
                                                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp),
                                            )
                                        }

                                        val cleanHomeWorkflow = composerWorkflowCommand?.trim().orEmpty()
                                        if (cleanHomeWorkflow.isNotEmpty()) {
                                            val workflowName = cleanHomeWorkflow.removePrefix("/")
                                            val workflowDisplay = "/$workflowName"
                                            val homeSlashPalette = resolvePromptCapsuleColors(PromptCapsuleKind.SLASH_COMMAND, colors)
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 12.dp, end = 12.dp, top = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Surface(
                                                    onClick = { coordinator.chatStore.setComposerWorkflowCommand(null) },
                                                    shape = CircleShape,
                                                    color = homeSlashPalette.fill,
                                                    border = BorderStroke(0.9.dp, homeSlashPalette.border),
                                                    modifier = Modifier.testTag("composer-workflow-chip"),
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                    ) {
                                                        Icon(
                                                            imageVector = when (workflowName.lowercase()) {
                                                                "automation" -> Icons.Rounded.Schedule
                                                                "browser" -> Icons.Rounded.Public
                                                                else -> Icons.Rounded.AutoAwesome
                                                            },
                                                            contentDescription = null,
                                                            tint = homeSlashPalette.iconTint,
                                                            modifier = Modifier.size(13.dp),
                                                        )
                                                        Text(
                                                            text = workflowDisplay,
                                                            style = MaterialTheme.typography.labelMedium.copy(
                                                                fontSize = 13.sp,
                                                                fontWeight = FontWeight.SemiBold,
                                                            ),
                                                            color = homeSlashPalette.foreground,
                                                        )
                                                        Icon(
                                                            imageVector = Icons.Rounded.Close,
                                                            contentDescription = tr("Remove workflow", "移除工作流"),
                                                            tint = homeSlashPalette.foreground.copy(alpha = 0.75f),
                                                            modifier = Modifier.size(12.dp),
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        voiceController.errorMessage?.let { voiceErr ->
                                            Text(
                                                text = voiceErr,
                                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                                color = colors.statusWaiting,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 16.dp, end = 16.dp, top = 8.dp)
                                                    .clickable { voiceController.clearError() }
                                                    .testTag("home-voice-error"),
                                            )
                                        }

                                        // Single persistent input row (BasicTextField never unmounts across collapsed <-> expanded)
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .defaultMinSize(minHeight = if (isHomeComposerExpanded) 32.dp else 56.dp)
                                                .padding(
                                                    start = if (isHomeComposerExpanded) 18.dp else 4.dp,
                                                    end = if (isHomeComposerExpanded) 18.dp else 4.dp,
                                                    top = if (isHomeComposerExpanded) 12.dp else 0.dp,
                                                    bottom = if (isHomeComposerExpanded) 4.dp else 0.dp,
                                                ),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            if (!isHomeComposerExpanded) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(style.metrics.minTouchTarget)
                                                        .clip(CircleShape)
                                                        .background(
                                                            if (highlightAddContextButton) colors.surfaceActiveTab else Color.Transparent,
                                                        )
                                                        .clickable(
                                                            role = Role.Button,
                                                            onClickLabel = tr("Add context and permissions", "添加上下文与权限"),
                                                            onClick = triggerHomeAddContext,
                                                        )
                                                        .testTag("btn-add-context"),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Add,
                                                        contentDescription = tr("Add context and permissions", "添加上下文与权限"),
                                                        tint = colors.inkSecondary,
                                                        modifier = Modifier.size(style.iconSizes.composer),
                                                    )
                                                    if (activePermissionPreset == AgentPermissionPreset.TURBO) {
                                                        Box(
                                                            modifier = Modifier
                                                                .align(Alignment.TopEnd)
                                                                .padding(top = 11.dp, end = 11.dp)
                                                                .size(6.dp)
                                                                .clip(CircleShape)
                                                                .background(colors.slotAmber),
                                                        )
                                                    }
                                                }
                                            }

                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(style.radii.sm8))
                                                    .drawBehind { drawRect(homeEditHighlightBgState.value) }
                                                    .padding(vertical = if (isHomeComposerExpanded) 2.dp else 0.dp),
                                                contentAlignment = if (isHomeComposerExpanded) Alignment.TopStart else Alignment.CenterStart,
                                            ) {
                                                val homeInputMinHeight = if (isHomeComposerExpanded) 28.dp else 40.dp
                                                var homeFieldValue by remember {
                                                    mutableStateOf(
                                                        TextFieldValue(
                                                            text = draftText,
                                                            selection = TextRange(draftText.length),
                                                        ),
                                                        policy = neverEqualPolicy(),
                                                    )
                                                }
                                                val resolvedHomeFieldValue = if (homeFieldValue.text == draftText) {
                                                    homeFieldValue
                                                } else {
                                                    TextFieldValue(
                                                        text = draftText,
                                                        selection = TextRange(draftText.length),
                                                    )
                                                }
                                                SideEffect {
                                                    if (homeFieldValue.text != draftText) {
                                                        homeFieldValue = resolvedHomeFieldValue
                                                    }
                                                }
                                                BasicTextField(
                                                    value = resolvedHomeFieldValue,
                                                    onValueChange = { nextFieldValue ->
                                                        val updated = nextFieldValue.text
                                                        if (isHomeAutocompleteOpen &&
                                                            dev.antigravity.shared.model.MentionContextEngine.isAutocompleteReturnInsertion(
                                                                previous = draftText,
                                                                updated = updated,
                                                            ) &&
                                                            homeAutocompleteActionHolder.selectHighlighted?.invoke() == true
                                                        ) {
                                                            return@BasicTextField
                                                        }
                                                        val extraction = dev.antigravity.shared.model.LongText.extractLongPaste(
                                                            previous = draftText,
                                                            updated = updated,
                                                            columns = dev.antigravity.shared.model.LongText.DEFAULT_COLUMNS,
                                                            limit = homeLongTextLimit,
                                                        )
                                                        if (extraction != null) {
                                                            coordinator.workspaceStore.addComposerChip(
                                                                ComposerAttachmentChip.pastedText(
                                                                    id = "pasted-${System.nanoTime()}",
                                                                    text = extraction.card.text,
                                                                ),
                                                            )
                                                            val clampedCursor = extraction.cursorOffset.coerceIn(0, extraction.remainingText.length)
                                                            homeFieldValue = TextFieldValue(
                                                                text = extraction.remainingText,
                                                                selection = TextRange(clampedCursor),
                                                            )
                                                            voiceController.handleUserDraftChanged(extraction.remainingText)
                                                            updateHomeDraft(extraction.remainingText)
                                                            return@BasicTextField
                                                        }
                                                        homeFieldValue = nextFieldValue
                                                        voiceController.handleUserDraftChanged(updated)
                                                        updateHomeDraft(updated)
                                                        isSlashPopupDismissed = false
                                                        isSlashPopupForced = false
                                                        isMentionPopupDismissed = false
                                                    },
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .defaultMinSize(minHeight = homeInputMinHeight)
                                                        .focusRequester(homeInputFocusRequester)
                                                        .onFocusChanged { isHomeInputFocused = it.isFocused }
                                                        .onPreviewKeyEvent { keyEvent ->
                                                            if (isHomeAutocompleteOpen &&
                                                                keyEvent.type == KeyEventType.KeyDown &&
                                                                (keyEvent.key == Key.Enter || keyEvent.key == Key.NumPadEnter) &&
                                                                homeAutocompleteActionHolder.selectHighlighted?.invoke() == true
                                                            ) {
                                                                true
                                                            } else {
                                                                false
                                                            }
                                                        }
                                                        .testTag("home-composer-input"),
                                                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                                                        fontSize = 16.sp,
                                                        lineHeight = 22.sp,
                                                        color = colors.inkReading,
                                                    ),
                                                    visualTransformation = homeSlashVisual,
                                                    cursorBrush = SolidColor(colors.slotIonBlue),
                                                    maxLines = 6,
                                                    decorationBox = { inner ->
                                                        Box(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .defaultMinSize(minHeight = homeInputMinHeight),
                                                            contentAlignment = if (isHomeComposerExpanded) Alignment.TopStart else Alignment.CenterStart,
                                                        ) {
                                                            if (draftText.isEmpty()) {
                                                                Text(
                                                                    text = placeholderCopy,
                                                                    style = MaterialTheme.typography.bodyLarge.copy(
                                                                        fontSize = 16.sp,
                                                                        lineHeight = 22.sp,
                                                                    ),
                                                                    color = colors.inkMuted,
                                                                    maxLines = 1,
                                                                    overflow = TextOverflow.Ellipsis,
                                                                )
                                                            }
                                                            inner()
                                                        }
                                                    },
                                                )
                                            }

                                            if (!isHomeComposerExpanded && !hasHomeContent) {
                                                Box {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(style.metrics.minTouchTarget)
                                                            .clip(CircleShape)
                                                            .combinedClickable(
                                                                role = Role.Button,
                                                                onClickLabel = tr("Dictate message", "语音听写"),
                                                                onClick = triggerHomeVoice,
                                                                onLongClick = { homeVoiceMenuExpanded = true },
                                                            )
                                                            .testTag("btn-voice-mode"),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Mic,
                                                            contentDescription = tr("Dictate message", "语音听写"),
                                                            tint = colors.inkSecondary,
                                                            modifier = Modifier.size(style.iconSizes.composer),
                                                        )
                                                    }
                                                    VoiceLanguageDropdownMenu(
                                                        expanded = homeVoiceMenuExpanded,
                                                        selectedLanguage = voiceController.preferredLanguage,
                                                        onDismiss = { homeVoiceMenuExpanded = false },
                                                        onSelect = { chosen ->
                                                            homeVoiceMenuExpanded = false
                                                            voiceController.selectLanguage(
                                                                language = chosen,
                                                                appLanguage = lang,
                                                                existingDraft = draftText,
                                                                contextTextHint = homeVoiceContextHint,
                                                                onDraftUpdated = { updateHomeDraft(it) },
                                                            )
                                                        },
                                                    )
                                                }
                                            }
                                        }

                                        // Expanded bottom 48dp toolbar (`+ · ModelChip · Spacer · Mic` when empty)
                                        if (isHomeComposerExpanded) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 4.dp, end = 4.dp, bottom = 4.dp)
                                                    .height(style.metrics.minTouchTarget)
                                                    .graphicsLayer { alpha = homeToolbarAlphaState.value },
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(style.metrics.minTouchTarget)
                                                        .clip(CircleShape)
                                                        .background(
                                                            if (highlightAddContextButton) colors.surfaceActiveTab else Color.Transparent,
                                                        )
                                                        .clickable(
                                                            role = Role.Button,
                                                            onClickLabel = tr("Add context and permissions", "添加上下文与权限"),
                                                            onClick = triggerHomeAddContext,
                                                        )
                                                        .testTag("btn-add-context"),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Add,
                                                        contentDescription = tr("Add context and permissions", "添加上下文与权限"),
                                                        tint = colors.inkSecondary,
                                                        modifier = Modifier.size(style.iconSizes.composer),
                                                    )
                                                    if (activePermissionPreset == AgentPermissionPreset.TURBO) {
                                                        Box(
                                                            modifier = Modifier
                                                                .align(Alignment.TopEnd)
                                                                .padding(top = 11.dp, end = 11.dp)
                                                                .size(6.dp)
                                                                .clip(CircleShape)
                                                                .background(colors.slotAmber),
                                                        )
                                                    }
                                                }

                                                Box(
                                                    modifier = Modifier.weight(1f),
                                                    contentAlignment = Alignment.CenterStart,
                                                ) {
                                                    ComposerModelAssistChip(
                                                        parts = modelPillParts,
                                                        onClick = {
                                                            keyboardController?.hide()
                                                            focusManager.clearFocus()
                                                            onOpenModelPicker()
                                                        },
                                                        modifier = Modifier.testTag("btn-model-picker"),
                                                    )
                                                }

                                                if (!hasHomeContent) {
                                                    Box {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(style.metrics.minTouchTarget)
                                                                .clip(CircleShape)
                                                                .combinedClickable(
                                                                    role = Role.Button,
                                                                    onClickLabel = tr("Dictate message", "语音听写"),
                                                                    onClick = triggerHomeVoice,
                                                                    onLongClick = { homeVoiceMenuExpanded = true },
                                                                )
                                                                .testTag("btn-voice-mode"),
                                                            contentAlignment = Alignment.Center,
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Rounded.Mic,
                                                                contentDescription = tr("Dictate message", "语音听写"),
                                                                tint = colors.inkSecondary,
                                                                modifier = Modifier.size(style.iconSizes.composer),
                                                            )
                                                        }
                                                        VoiceLanguageDropdownMenu(
                                                            expanded = homeVoiceMenuExpanded,
                                                            selectedLanguage = voiceController.preferredLanguage,
                                                            onDismiss = { homeVoiceMenuExpanded = false },
                                                            onSelect = { chosen ->
                                                                homeVoiceMenuExpanded = false
                                                                voiceController.selectLanguage(
                                                                    language = chosen,
                                                                    appLanguage = lang,
                                                                    existingDraft = draftText,
                                                                    contextTextHint = homeVoiceContextHint,
                                                                    onDraftUpdated = { updateHomeDraft(it) },
                                                                )
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                // External 48×48dp Send button when draft or attachment is present
                                if (hasHomeContent) {
                                    val homeActionShape = RoundedCornerShape(homeActionCornerRadius)
                                    val homeSendCd = tr("Send", "发送")
                                    Box(
                                        modifier = Modifier
                                            .size(style.metrics.minTouchTarget)
                                            .clip(homeActionShape)
                                            .background(colors.monochromeCtaBackground)
                                            .clickable(
                                                interactionSource = homeActionInteraction,
                                                indication = null,
                                                role = Role.Button,
                                                onClickLabel = homeSendCd,
                                                onClick = {
                                                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                                    submitHomePrompt()
                                                    keyboardController?.hide()
                                                    focusManager.clearFocus()
                                                },
                                            )
                                            .semantics { contentDescription = homeSendCd }
                                            .testTag("btn-home-send"),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ArrowUpward,
                                            contentDescription = homeSendCd,
                                            tint = colors.monochromeCtaForeground,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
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
                        val composerOffsetDp = with(density) { homeComposerHeightPx.toDp() }.coerceAtLeast(100.dp)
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
                            val hasActiveHomeSlashQuery = !isSlashPopupForced &&
                                !SlashCommandItem.activeSlashContext(draftText)?.query.isNullOrEmpty()
                            val canRetryHomeSlash = !isSelectedProjectCloud &&
                                !coordinator.isVerificationMode &&
                                connectionState.isConnected &&
                                !settingsState.isRefreshingSlashCommands &&
                                (settingsState.liveSlashCommands.isNullOrEmpty() || coordinator.isLastSlashCommandsFetchIncomplete())
                            SlashCommandAutocompletePopup(
                                commands = homeSlashMatches,
                                maxHeight = homePopupMaxHeight,
                                hasActiveQuery = hasActiveHomeSlashQuery,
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
                                        updateHomeDraft(SlashCommandItem.applySelection(cmd, draftText))
                                    }
                                },
                                onTopCommandChanged = { topCmd ->
                                    homeAutocompleteActionHolder.selectHighlighted = topCmd?.let { cmd ->
                                        {
                                            isSlashPopupForced = false
                                            if (cmd.insertsDraftOnSelection || !handleHomeClientSlashAction(cmd)) {
                                                updateHomeDraft(SlashCommandItem.applySelection(cmd, draftText))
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
                                        start = 12.dp,
                                        end = 12.dp,
                                        top = 8.dp,
                                        bottom = composerOffsetDp + 8.dp,
                                    ),
                            )
                        } else if (homeMentionContext != null) {
                            MentionAutocompletePopup(
                                query = homeMentionContext.query,
                                candidates = homeMentionCandidates,
                                isCloudSession = isSelectedProjectCloud,
                                isSearchingHostFiles = isSearchingMentionHostFiles,
                                hostSearchUnsupportedMessage = mentionHostSearchResult.unsupportedMessage,
                                hostSearchErrorMessage = mentionHostSearchResult.errorMessage,
                                hostDisplayName = effectiveHomeHostDisplayName,
                                maxHeight = homePopupMaxHeight,
                                onSelectCandidate = { candidate ->
                                    val chip = dev.antigravity.shared.model.MentionContextEngine.toAttachmentChip(
                                        candidate = candidate,
                                        workspaceUri = selectedProject?.workspaceUri.orEmpty(),
                                    )
                                    coordinator.workspaceStore.addComposerChip(chip)
                                    updateHomeDraft(dev.antigravity.shared.model.MentionContextEngine.applySelection(draftText))
                                },
                                isGoogleDriveEnabled = isGoogleDriveEnabled,
                                onSelectGoogleDrive = {
                                    if (isGoogleDriveEnabled) {
                                        val base = dev.antigravity.shared.model.MentionContextEngine.applySelection(draftText)
                                        updateHomeDraft(
                                            dev.antigravity.shared.model.MentionContextEngine.appendMentionTrigger(
                                                base,
                                                token = "@drive:",
                                            ),
                                        )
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
                                            val chip = dev.antigravity.shared.model.MentionContextEngine.toAttachmentChip(
                                                candidate = candidate,
                                                workspaceUri = selectedProject?.workspaceUri.orEmpty(),
                                            )
                                            coordinator.workspaceStore.addComposerChip(chip)
                                            updateHomeDraft(dev.antigravity.shared.model.MentionContextEngine.applySelection(draftText))
                                            true
                                        }
                                    }
                                },
                                onDismiss = { isMentionPopupDismissed = true },
                                onRetryHostSearch = { mentionSearchRetryNonce += 1 },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(
                                        start = 12.dp,
                                        end = 12.dp,
                                        top = 8.dp,
                                        bottom = composerOffsetDp + 8.dp,
                                    ),
                            )
                        }
                    }
            }
        }

        openList?.let { section ->
            val source = when (section) {
                HomeList.WAITING -> waitingApprovalSummaries
                HomeList.UNREAD -> unreadSummaries
                HomeList.RUNNING -> runningSummaries
            }
            val trailingAction: Pair<String, () -> Unit>? = when (section) {
                HomeList.WAITING -> {
                    val allowBatch = isCurrentHostOnline && !isBatchApproving &&
                        source.count { !coordinator.isWaitingConversationQuestionOnly(it) && it.cascadeId !in pendingChecks } >= 1
                    if (allowBatch) tr("Approve all", "全部批准") to { launchBatchApprovals(source, false) } else null
                }
                HomeList.UNREAD, HomeList.RUNNING -> null
            }
            HomeSectionSheet(
                section = section,
                summaries = source,
                trailingActionText = trailingAction?.first,
                onTrailingAction = trailingAction?.second,
                onDismiss = { openList = null },
            ) { summary, position, index ->
                when (section) {
                    HomeList.WAITING -> renderWaiting(summary, position, index, true)
                    HomeList.UNREAD -> renderUnread(summary, position, true)
                    HomeList.RUNNING -> renderRunning(summary, position, true)
                }
            }
        }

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
                    val existing = draftText
                    val updated = if (existing.isEmpty()) {
                        decoded
                    } else {
                        "$decoded\n\n$existing"
                    }
                    updateHomeDraft(updated)
                    activeHomePastedTextChip = null
                },
            )
        }

        if (isAddContextOverlayOpen) {
            AddContextSheetScreen(
                coordinator = coordinator,
                onDismiss = { isAddContextOverlayOpen = false },
                showHomeBackdrop = false,
                isCloudSessionOverride = isSelectedProjectCloud,
                isNewConversationContext = true,
                workspaceUriOverride = selectedProject?.workspaceUri.orEmpty(),
                instanceUuidOverride = selectedProject?.originInstanceUuid,
                onTriggerMentions = { token ->
                    isSlashPopupForced = false
                    updateHomeDraft(
                        dev.antigravity.shared.model.MentionContextEngine.appendMentionTrigger(
                            draftText,
                            token = token,
                        ),
                    )
                    isMentionPopupDismissed = false
                },
                onTriggerActions = {
                    isMentionPopupDismissed = true
                    isSlashPopupDismissed = false
                    val prepared = dev.antigravity.shared.model.MentionContextEngine.prepareSlashTriggerDraft(draftText)
                    if (prepared != null) {
                        updateHomeDraft(prepared)
                        isSlashPopupForced = false
                    } else {
                        isSlashPopupForced = true
                    }
                },
                onActivateBrowserWorkflow = {
                    coordinator.chatStore.setComposerWorkflowCommand("/browser")
                },
                onOpenDriveSetup = onOpenCustomizations,
                onOpenModelSheet = {
                    isAddContextOverlayOpen = false
                    onOpenModelPicker()
                },
                onOpenPermissionsSheet = {
                    isAddContextOverlayOpen = false
                    onOpenPermissionsPreset(isSelectedProjectCloud)
                },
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
            val lastErrCode by coordinator.lastRecordedErrorCode.collectAsStateWithLifecycle()
            val lastErrTs by coordinator.lastRecordedErrorEpochMs.collectAsStateWithLifecycle()
            val activeHost = connectionState.activeHost
            val connLabel = when {
                !connectionState.hasPairedBackend -> "Offline"
                activeHost?.channel == dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY -> "Cloud relay"
                else -> "LAN"
            }
            val relTime = lastErrTs?.let { ts ->
                val sec = ((dev.antigravity.shared.protocol.currentTimeMillis() - ts) / 1000L).coerceAtLeast(0L)
                when {
                    sec < 60L -> "${sec}s ago"
                    sec < 3600L -> "${sec / 60L}m ago"
                    else -> "${sec / 3600L}h ago"
                }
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
                    lastErrorRelativeTime = relTime,
                ),
                initialTitle = feedbackInitialTitle,
                onCompleted = { outcome ->
                    updateHomeDraft("")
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
                onDismiss = {
                    isFeedbackSheetOpen = false
                },
            )
        }

        if (isSearchOpen) {
            GlobalSearchModalSheet(
                coordinator = coordinator,
                query = searchQuery,
                onQueryChange = { searchQuery = it },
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

private fun waitingIconForSummary(summary: CascadeSummary): androidx.compose.ui.graphics.vector.ImageVector {
    val reason = summary.pendingInteractionTitle.orEmpty().lowercase()
    return when {
        reason.contains("browser") || reason.contains("url") || reason.contains("navigate") -> Icons.Rounded.Public
        reason.contains("question") || reason.contains("reply") || reason.contains("ask") -> Icons.Rounded.ChatBubbleOutline
        else -> Icons.Rounded.Terminal
    }
}

@Composable
private fun HomeNeedsYouSegmentedRow(
    title: String,
    subtitle: String,
    isWaiting: Boolean,
    waitingIcon: androidx.compose.ui.graphics.vector.ImageVector,
    animated: Boolean,
    segmentPosition: PocketIonSegmentedPosition,
    onClick: () -> Unit,
    startedAt: Long? = null,
    isOffline: Boolean = false,
    isApproving: Boolean = false,
    failureReason: String? = null,
    onCheckClick: (() -> Unit)? = null,
    onRetryClick: (() -> Unit)? = null,
    cascadeIdForTags: String? = null,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val shape = pocketIonSegmentedShape(segmentPosition)
    val isCoral = isWaiting && failureReason != null

    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = spacing.androidRowTwoLineHeight),
        shape = shape,
        color = colors.surfaceElevated,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = spacing.androidRowLeadingInset,
                    end = spacing.androidRowTrailingInset,
                    top = spacing.s12,
                    bottom = spacing.s12,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.androidRowLeadToTextGap),
        ) {
            if (isWaiting) {
                PocketIonLeadingIconBox(
                    icon = waitingIcon,
                    slot = if (isCoral) PocketIonAccentSlot.CORAL else PocketIonAccentSlot.AMBER,
                )
            } else {
                PocketIonLeadingIconBox(slot = PocketIonAccentSlot.NEUTRAL) {
                    PocketIonBrandRingSpinner(
                        size = style.iconSizes.row,
                        animated = animated,
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(spacing.s2),
            ) {
                Text(
                    text = title,
                    style = style.typography.rowTitle.copy(fontWeight = FontWeight.Medium),
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = style.typography.rowSubtitle,
                    color = when {
                        !isWaiting -> colors.inkSecondary
                        isOffline -> colors.inkSecondary
                        isCoral -> colors.slotCoralText
                        else -> colors.slotAmberText
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (startedAt != null && startedAt > 1_000_000_000_000L && startedAt <= currentTimeMillis()) {
                val minutes by produceState((currentTimeMillis() - startedAt) / 60_000, startedAt) {
                    while (true) {
                        val elapsed = (currentTimeMillis() - startedAt).coerceAtLeast(0L)
                        value = elapsed / 60_000
                        delay(60_000 - elapsed % 60_000)
                    }
                }
                Text(
                    if (minutes == 0L) tr("<1m", "不到 1 分钟") else tr("${minutes}m", "${minutes} 分钟"),
                    style = style.typography.bodySmall,
                    color = colors.inkSecondary,
                )
            }
            when {
                isApproving -> {
                    PocketIonBrandRingSpinner(
                        size = 18.dp,
                        animated = animated,
                        modifier = if (cascadeIdForTags != null) {
                            Modifier.testTag("home-needs-approval-spinner-$cascadeIdForTags")
                        } else {
                            Modifier
                        },
                    )
                }
                onCheckClick != null -> {
                    TextButton(onClick = onCheckClick, enabled = !isOffline) {
                        Text(tr("Check status", "核对状态"))
                    }
                }
                failureReason != null && onRetryClick != null && !isOffline -> {
                    TextButton(
                        onClick = onRetryClick,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = if (cascadeIdForTags != null) {
                            Modifier
                                .height(36.dp)
                                .testTag("btn-retry-approval-$cascadeIdForTags")
                        } else {
                            Modifier.height(36.dp)
                        },
                    ) {
                        Text(
                            text = tr("Retry", "重试"),
                            style = style.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                            color = colors.inkReading,
                        )
                    }
                }
                else -> {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = tr("Open conversation", "打开会话"),
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(style.iconSizes.toolbar),
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeUnreadSegmentedRow(
    title: String,
    subtitle: String,
    isError: Boolean,
    trailingTime: String?,
    segmentPosition: PocketIonSegmentedPosition,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val shape = pocketIonSegmentedShape(segmentPosition)

    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = spacing.androidRowTwoLineHeight),
        shape = shape,
        color = colors.surfaceElevated,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = spacing.androidRowLeadingInset,
                    end = spacing.androidRowTrailingInset,
                    top = spacing.s12,
                    bottom = spacing.s12,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.androidRowLeadToTextGap),
        ) {
            PocketIonLeadingIconBox(slot = PocketIonAccentSlot.NEUTRAL) {
                StatusDot(
                    color = if (isError) colors.slotCoral else colors.slotEmerald,
                    size = style.metrics.statusDotSize,
                    glow = false,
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
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = style.typography.rowSubtitle,
                    color = if (isError) colors.slotCoralText else colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (trailingTime != null) {
                Text(
                    text = trailingTime,
                    style = style.typography.bodySmall,
                    color = colors.inkSecondary,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = tr("Open conversation", "打开会话"),
                tint = colors.inkSecondary,
                modifier = Modifier.size(style.iconSizes.toolbar),
            )
        }
    }
}

private enum class HomeList { WAITING, UNREAD, RUNNING }

@Composable
private fun HomeSectionSheet(
    section: HomeList,
    summaries: List<CascadeSummary>,
    trailingActionText: String?,
    onTrailingAction: (() -> Unit)?,
    onDismiss: () -> Unit,
    row: @Composable (CascadeSummary, PocketIonSegmentedPosition, Int) -> Unit,
) {
    val spacing = LocalPocketIonStyle.current.spacing
    var order by remember(section) { mutableStateOf(summaries.map { it.cascadeId }) }
    val sorted = remember(order, summaries) {
        val ranks = order.withIndex().associate { it.value to it.index }
        summaries.sortedBy { ranks[it.cascadeId] ?: Int.MAX_VALUE }
    }
    LaunchedEffect(sorted) {
        if (sorted.isEmpty()) onDismiss() else order = sorted.map { it.cascadeId }
    }
    val sheetTitle = when (section) {
        HomeList.WAITING -> tr("Needs you", "待你处理")
        HomeList.UNREAD -> tr("Unread", "未读")
        HomeList.RUNNING -> tr("Running", "运行中")
    }
    val closeTag = when (section) {
        HomeList.WAITING -> "btn-close-approvals-sheet"
        HomeList.UNREAD -> "btn-close-unread-sheet"
        HomeList.RUNNING -> "btn-close-running-sheet"
    }
    val sheetTag = when (section) {
        HomeList.WAITING -> "home-pending-approvals-sheet"
        HomeList.UNREAD -> "home-unread-sheet"
        HomeList.RUNNING -> "home-running-sheet"
    }
    val scrimTag = when (section) {
        HomeList.WAITING -> "home-pending-approvals-scrim"
        HomeList.UNREAD -> "home-unread-scrim"
        HomeList.RUNNING -> "home-running-scrim"
    }
    PocketIonModalSheet(
        title = "$sheetTitle · ${sorted.size}",
        trailingActionText = trailingActionText,
        onTrailingActionClick = onTrailingAction,
        onDismiss = onDismiss,
        showCloseButton = true,
        closeTestTag = closeTag,
        sheetModifier = Modifier.testTag(sheetTag),
        scrimTestTag = scrimTag,
        contentPadding = PaddingValues(start = spacing.s16, end = spacing.s16, bottom = spacing.s20),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(spacing.androidSegmentedRowGap),
        ) {
            itemsIndexed(sorted, key = { _, item -> item.cascadeId }) { index, summary ->
                Box(Modifier.animateItem()) {
                    row(summary, PocketIonSegmentedPosition.forIndex(index, sorted.size), index)
                }
            }
        }
    }
}

private data class GlobalSearchResultPayload(
    val chats: List<CascadeSummary> = emptyList(),
    val projects: List<ProjectWorkspace> = emptyList(),
    val projectNamesById: Map<String, String> = emptyMap(),
)

@Composable
private fun GlobalSearchModalSheet(
    coordinator: AntigravityCoreCoordinator,
    query: String,
    onQueryChange: (String) -> Unit,
    summaries: List<CascadeSummary>,
    projects: List<ProjectWorkspace>,
    onSelectConversation: (String) -> Unit,
    onSelectProject: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    val colorScheme = MaterialTheme.colorScheme
    val lang = LocalAppLanguage.current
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
    val trimmedQuery = query.trim()
    fun computeSearchResults(
        snapshot: List<CascadeSummary>,
        projectSnapshot: List<ProjectWorkspace>,
        qRaw: String,
    ): GlobalSearchResultPayload {
        val nonArchived = snapshot
            .distinctBy { it.cascadeId }
            .filter { !it.isArchived && !coordinator.isUnsentLocalNewConversation(it.cascadeId) }
        val resolvedProjectNames = HashMap<String, String>(nonArchived.size)
        for (s in nonArchived) {
            ConversationSearchMatcher.resolveProjectDisplayName(s, projectSnapshot)?.let {
                resolvedProjectNames[s.cascadeId] = it
            }
        }
        val tokens = ConversationSearchMatcher.tokenize(qRaw)
        if (tokens.isEmpty()) {
            return GlobalSearchResultPayload(
                chats = nonArchived.take(12),
                projects = emptyList(),
                projectNamesById = resolvedProjectNames,
            )
        }
        val normalizedQuery = tokens.joinToString(" ")
        val matchedChats = nonArchived.mapNotNull { s ->
            val score = ConversationSearchMatcher.scoreConversationTokens(
                title = coordinator.displayTitleForSummary(s),
                projectDisplayName = resolvedProjectNames[s.cascadeId],
                normalizedQuery = normalizedQuery,
                tokens = tokens,
            ) ?: return@mapNotNull null
            s to score
        }.sortedWith(
            compareByDescending<Pair<CascadeSummary, Int>> { it.second }
                .thenByDescending { it.first.updatedAtEpochMs }
                .thenBy { it.first.cascadeId },
        ).map { it.first }

        val matchedProjects = projectSnapshot
            .filter { !it.isNoProject }
            .mapNotNull { proj ->
                val score = ConversationSearchMatcher.scoreProjectTokens(
                    name = proj.name,
                    normalizedQuery = normalizedQuery,
                    tokens = tokens,
                ) ?: return@mapNotNull null
                proj to score
            }
            .sortedWith(
                compareByDescending<Pair<ProjectWorkspace, Int>> { it.second }
                    .thenBy { it.first.name.lowercase() }
                    .thenBy { it.first.id },
            )
            .map { it.first }

        return GlobalSearchResultPayload(
            chats = matchedChats,
            projects = matchedProjects,
            projectNamesById = resolvedProjectNames,
        )
    }
    val shouldOffloadSearch = !coordinator.isVerificationMode && (summaries.size > 40 || trimmedQuery.isNotEmpty())
    val searchResults by produceState(
        initialValue = if (shouldOffloadSearch && trimmedQuery.isNotEmpty()) {
            GlobalSearchResultPayload()
        } else {
            computeSearchResults(summaries, projects, trimmedQuery)
        },
        key1 = summaries,
        key2 = projects,
        key3 = trimmedQuery to coordinator.isVerificationMode,
    ) {
        val snapshot = summaries
        val projectSnapshot = projects
        val q = trimmedQuery
        if (coordinator.isVerificationMode || (q.isEmpty() && snapshot.size <= 40)) {
            value = computeSearchResults(snapshot, projectSnapshot, q)
        } else {
            if (q.isNotEmpty()) {
                delay(120)
            }
            value = withContext(Dispatchers.Default) {
                computeSearchResults(snapshot, projectSnapshot, q)
            }
        }
    }
    val filtered = searchResults.chats
    val matchedProjects = searchResults.projects
    val visibleChatIds = remember(filtered) { filtered.mapTo(HashSet(filtered.size)) { it.cascadeId } }
    val listState = rememberLazyListState()
    LaunchedEffect(listState, visibleChatIds, coordinator.isVerificationMode) {
        if (coordinator.isVerificationMode) return@LaunchedEffect
        snapshotFlow { listState.isScrollInProgress }
            .collect { scrolling ->
                if (!scrolling) {
                    for (item in listState.layoutInfo.visibleItemsInfo) {
                        val key = item.key as? String ?: continue
                        if (key in visibleChatIds) {
                            coordinator.prioritizeConversationPreload(key)
                        }
                    }
                }
            }
    }

    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    AntigravityMaterialSheetContainer(
        onDismiss = onDismiss,
        modifier = modifier,
        containerColor = colors.surfaceSheetContainer,
        sheetModifier = Modifier
            .fillMaxHeight(0.84f)
            .testTag("global-search-sheet"),
        scrimTestTag = "global-search-scrim",
        shadowElevation = 0.dp,
    ) {
        AntigravityMaterialSearchBarPill(
            query = query,
            onQueryChange = onQueryChange,
            placeholder = tr("Search conversations & projects", "搜索会话与项目"),
            inputTestTag = "search-input",
            onBackClick = onDismiss,
            modifier = Modifier
                .padding(horizontal = spacing.s16)
                .padding(bottom = spacing.s12),
        )

        if (filtered.isEmpty() && matchedProjects.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = spacing.s16, vertical = spacing.s24),
                contentAlignment = Alignment.TopCenter,
            ) {
                PocketIonStateCard(
                    title = if (trimmedQuery.isEmpty()) {
                        tr("No recent conversations", "暂无最近会话")
                    } else {
                        tr("No results for \"$trimmedQuery\"", "未找到与“$trimmedQuery”匹配的内容")
                    },
                    icon = Icons.Rounded.Search,
                    iconSlot = PocketIonAccentSlot.NEUTRAL,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(
                    start = spacing.s16,
                    end = spacing.s16,
                    bottom = spacing.s24,
                ),
                verticalArrangement = Arrangement.spacedBy(spacing.androidSegmentedRowGap),
            ) {
                if (matchedProjects.isNotEmpty()) {
                    item(key = "section-projects") {
                        Text(
                            text = tr("Projects", "项目"),
                            style = style.typography.titleSmall,
                            color = colors.inkSecondary,
                            modifier = Modifier.padding(
                                start = spacing.s4,
                                end = spacing.s4,
                                top = spacing.s4,
                                bottom = spacing.s6,
                            ),
                        )
                    }
                    itemsIndexed(matchedProjects, key = { _, proj -> "search-project-${proj.id}" }) { index, proj ->
                        val segmentPos = PocketIonSegmentedPosition.forIndex(index, matchedProjects.size)
                        PocketIonListRow(
                            title = proj.name,
                            subtitle = proj.pathDisplay,
                            rhythm = PocketIonRowRhythm.ANDROID_M3,
                            segmentPosition = segmentPos,
                            showChevron = true,
                            onClick = { onSelectProject(proj.id) },
                            modifier = Modifier.testTag("search-project-${proj.id}"),
                            leadingContent = {
                                PocketIonLeadingIconBox(slot = PocketIonAccentSlot.NEUTRAL) {
                                    Icon(
                                        imageVector = if (proj.runtime == ProjectRuntimeTarget.CLOUD) {
                                            Icons.Rounded.Cloud
                                        } else {
                                            Icons.Rounded.Folder
                                        },
                                        contentDescription = null,
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(style.iconSizes.row),
                                    )
                                }
                            },
                        )
                    }
                }

                if (filtered.isNotEmpty()) {
                    item(key = "section-chats") {
                        Text(
                            text = if (trimmedQuery.isEmpty()) {
                                tr("Recent", "最近")
                            } else {
                                tr("Chats (${filtered.size})", "对话（${filtered.size}）")
                            },
                            style = style.typography.titleSmall,
                            color = colors.inkSecondary,
                            modifier = Modifier.padding(
                                start = spacing.s4,
                                end = spacing.s4,
                                top = if (matchedProjects.isNotEmpty()) spacing.s12 else spacing.s4,
                                bottom = spacing.s6,
                            ),
                        )
                    }
                    itemsIndexed(filtered, key = { _, item -> item.cascadeId }) { index, item ->
                        val displayTitle = coordinator.displayTitleForSummary(item)
                        val displayProject = searchResults.projectNamesById[item.cascadeId]
                            ?: AntigravityCloudDetector.displayProjectLabel(
                                rawSlug = item.projectSlug,
                                fallback = tr(AntigravityCloudDetector.NO_PROJECT_DISPLAY_NAME, "最近"),
                            )
                        val segmentPos = PocketIonSegmentedPosition.forIndex(index, filtered.size)

                        PocketIonListRow(
                            title = displayTitle,
                            subtitle = "$displayProject · ${item.statusSubtitle}",
                            trailingValue = AppLocalizationFormatter.localizeRelativeTime(item.relativeTimeLabel, lang),
                            rhythm = PocketIonRowRhythm.ANDROID_M3,
                            segmentPosition = segmentPos,
                            onClick = { onSelectConversation(item.cascadeId) },
                            modifier = Modifier.testTag("search-result-${item.cascadeId}"),
                            leadingContent = {
                                PocketIonLeadingIconBox(slot = PocketIonAccentSlot.NEUTRAL) {
                                    when {
                                        item.cascadeId in failedCascadeIds -> {
                                            DrawerFailedSendDot(
                                                cascadeId = item.cascadeId,
                                                tagPrefix = "search-failed-dot",
                                                outerSize = style.iconSizes.row,
                                            )
                                        }
                                        item.cascadeId in retryingCascadeIds -> {
                                            PocketIonBrandRingSpinner(
                                                size = style.iconSizes.row,
                                                tint = colors.slotAmber,
                                                animated = !coordinator.isVerificationMode,
                                            )
                                        }
                                        item.status == CortexStepStatus.WAITING || item.status == CortexStepStatus.BLOCKED -> {
                                            StatusDot(color = colors.slotAmber, size = style.metrics.statusDotSize, glow = false)
                                        }
                                        item.isBackgroundWorking -> {
                                            Icon(
                                                imageVector = Icons.Rounded.Terminal,
                                                contentDescription = tr("Background task running", "后台任务运行中"),
                                                tint = colors.inkSecondary,
                                                modifier = Modifier.size(style.iconSizes.row),
                                            )
                                        }
                                        item.status == CortexStepStatus.IN_PROGRESS ||
                                            item.status == CortexStepStatus.PENDING ||
                                            item.hasRunningSubagents -> {
                                            PocketIonBrandRingSpinner(
                                                size = style.iconSizes.row,
                                                animated = !coordinator.isVerificationMode,
                                            )
                                        }
                                        item.isUnread -> {
                                            StatusDot(color = colors.slotEmerald, size = style.metrics.statusDotSize, glow = false)
                                        }
                                        else -> {
                                            Icon(
                                                imageVector = if (item.isCloud) Icons.Outlined.Cloud else Icons.Rounded.ChatBubbleOutline,
                                                contentDescription = null,
                                                tint = colors.inkSecondary,
                                                modifier = Modifier.size(style.iconSizes.row),
                                            )
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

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

    Box(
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

        // Left-docked Android 16 Material 3 Navigation Drawer sheet (`r28` topEnd/bottomEnd, `#1B1C1E` surface, zero border)
        Surface(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.84f)
                .align(Alignment.CenterStart)
                .testTag("sidebar-drawer"),
            shape = RoundedCornerShape(
                topEnd = style.radii.xxl28,
                bottomEnd = style.radii.xxl28,
            ),
            color = colors.surfaceElevated,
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
    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val displayOptions = workspaceState.displayOptions
    val drawerHealth by coordinator.hostSyncHealthFlow.collectAsStateWithLifecycle()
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
    var renameMenuTarget by remember { mutableStateOf<CascadeSummary?>(null) }
    var renameMenuDraft by remember { mutableStateOf("") }
    var deleteMenuTarget by remember { mutableStateOf<CascadeSummary?>(null) }
    val isDrawerSyncing = !coordinator.isVerificationMode &&
        connectionState.hasPairedBackend &&
        (connectionState.isConnecting || syncState.isRefreshing || isPullRefreshing)

    fun triggerDrawerPullRefresh() {
        if (isPullRefreshing || coordinator.isVerificationMode || !connectionState.hasPairedBackend) return
        scope.launch {
            isPullRefreshing = true
            try {
                if (connectionState.isConnected || connectionState.isCloudOnline) {
                    coordinator.refreshWorkspacesAndSummaries(skipRelayListRefresh = false)
                } else {
                    coordinator.reconnectNow()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Errors are surfaced via connectionState / syncState.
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
    ) {
        (workspaceState.projects + syncState.projects)
            .distinctBy { it.id }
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
    val rulesSkillsCount = settingsState.customizations.rules.size + settingsState.customizations.skills.size

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(top = spacing.s8),
    ) {
        // Board 028 Top Brand Header (`32×32 r9` brand tile + `"PocketIon"` + `48dp` Search icon)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(spacing.androidRowSingleLineHeight)
                .padding(start = spacing.s16, end = spacing.s8),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s10),
        ) {
            Surface(
                modifier = Modifier.size(spacing.s32),
                shape = RoundedCornerShape(radii.chip),
                color = colors.surfacePopover,
                border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    PocketIonBrandMark(
                        size = style.iconSizes.row,
                        tint = colors.inkReading,
                    )
                }
            }
            Text(
                text = "PocketIon",
                style = style.typography.titleLarge,
                color = colors.inkReading,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (onOpenSearch != null) {
                PocketIonTopBarIconButton(
                    icon = Icons.Rounded.Search,
                    contentDescription = tr("Search conversations", "搜索会话"),
                    onClick = onOpenSearch,
                    tint = colors.inkReading,
                    iconSize = style.iconSizes.composer,
                    modifier = Modifier.testTag("drawer-btn-search"),
                )
            }
        }

        Spacer(modifier = Modifier.height(spacing.s8))

        // Board 028 M3 Extended FAB pill: `New conversation` (`56dp`, `r16`, `surfacePopover`)
        Surface(
            onClick = { onNewConversation("") },
            shape = RoundedCornerShape(radii.fab),
            color = colors.surfacePopover,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier
                .padding(horizontal = spacing.s12)
                .defaultMinSize(minHeight = style.metrics.buttonMediumHeight)
                .testTag("btn-new-conversation"),
        ) {
            Row(
                modifier = Modifier
                    .height(style.metrics.buttonMediumHeight)
                    .padding(horizontal = spacing.s20),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s12),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = null,
                    tint = colors.inkReading,
                    modifier = Modifier.size(style.iconSizes.toolbar),
                )
                Text(
                    text = tr("New conversation", "新建会话"),
                    style = style.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.inkReading,
                    maxLines = 1,
                )
            }
        }

        Spacer(modifier = Modifier.height(spacing.s8))

        // Board 028 Top nav shortcuts: Automations (Violet) & Rules & skills (Cyan)
        DrawerNavItem(
            icon = Icons.Rounded.Schedule,
            iconTint = colors.slotViolet,
            label = tr("Automations", "自动化"),
            trailingCount = automationsCount.takeIf { it > 0 },
            onClick = onOpenAutomations,
            modifier = Modifier.testTag("drawer-automations"),
        )
        DrawerNavItem(
            icon = Icons.Rounded.Extension,
            iconTint = colors.slotCyan,
            label = tr("Rules & skills", "规则与技能"),
            trailingCount = rulesSkillsCount.takeIf { it > 0 },
            onClick = onOpenCustomizations,
            modifier = Modifier.testTag("drawer-customizations"),
        )

        Spacer(modifier = Modifier.height(spacing.s6))

        // Scrollable Pinned & Projects list — memoized so drawer open/close state transitions
        // never recompute project grouping on the settle-animation frame.
        val clipboardManager = LocalClipboardManager.current
        val isChineseLang = LocalAppLanguage.current.isChinese
        var expandedMenuCascadeId by remember { mutableStateOf<String?>(null) }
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
                    val isSingleLocalDevice = localDeviceBuckets.size <= 1
                    buildList {
                        localDeviceBuckets.entries.forEach { (hostKey, groupsInDevice) ->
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
        val pinnedEntryCount = pinnedItems.size + pinnedProjectGroups.size
        val pinnedStatusCounts = remember(pinnedItems, pinnedProjectGroups, failedCascadeIds, retryingCascadeIds) {
            var total = SidebarTaskStatusHelper.countStatuses(
                summaries = pinnedItems,
                failedCascadeIds = failedCascadeIds,
                retryingCascadeIds = retryingCascadeIds,
            )
            for ((_, items) in pinnedProjectGroups) {
                total += SidebarTaskStatusHelper.countStatuses(
                    summaries = items,
                    failedCascadeIds = failedCascadeIds,
                    retryingCascadeIds = retryingCascadeIds,
                )
            }
            total
        }
        val recentsStatusCounts = remember(recentsItems, failedCascadeIds, retryingCascadeIds) {
            SidebarTaskStatusHelper.countStatuses(
                summaries = recentsItems,
                failedCascadeIds = failedCascadeIds,
                retryingCascadeIds = retryingCascadeIds,
            )
        }

        // Memoize flat item list + sticky-section index map so drawer recompositions never
        // rebuild the full entry list or invalidate LazyColumn/sticky overlay keys.
        val (drawerListEntries, stickyIndexMap) = remember(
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
        ) {
            val entries = mutableListOf<DrawerListEntry>()
            val stickySectionRanges = mutableListOf<DrawerStickySectionRange>()
            val stickyProjectRanges = mutableListOf<DrawerStickyProjectRange>()

            fun appendProjectGroupEntries(
                project: ProjectWorkspace,
                projectItems: List<CascadeSummary>,
                nestedUnderRuntime: Boolean,
                isLastProjectInSection: Boolean,
                isPinnedGroup: Boolean,
            ) {
                val isCollapsed = project.id in workspaceState.collapsedProjectIds
                val headerIndex = entries.size
                val showHostDisambiguation = project.runtime != ProjectRuntimeTarget.CLOUD &&
                    project.name.trim().lowercase() in sections.duplicateLocalProjectNames
                val statusCounts = SidebarTaskStatusHelper.countStatuses(
                    summaries = projectItems,
                    failedCascadeIds = failedCascadeIds,
                    retryingCascadeIds = retryingCascadeIds,
                )
                entries += DrawerListEntry.ProjectHeader(
                    project = project,
                    projectItems = projectItems,
                    statusCounts = statusCounts,
                    isCollapsed = isCollapsed,
                    nestedUnderRuntime = nestedUnderRuntime,
                    isLastProjectInSection = isLastProjectInSection,
                    isPinnedGroup = isPinnedGroup,
                    showHostDisambiguation = showHostDisambiguation,
                )
                if (!isCollapsed && projectItems.isNotEmpty()) {
                    projectItems.forEachIndexed { index, summary ->
                        entries += DrawerListEntry.ProjectConversation(
                            project = project,
                            summary = summary,
                            nestedUnderRuntime = nestedUnderRuntime,
                            isLastRowInSection = isLastProjectInSection && index == projectItems.lastIndex,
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
                    pinnedItems.forEach { summary ->
                        entries += DrawerListEntry.PinnedConversation(summary)
                    }
                    pinnedProjectGroups.forEach { (project, projectItems) ->
                        appendProjectGroupEntries(
                            project = project,
                            projectItems = projectItems,
                            nestedUnderRuntime = false,
                            isLastProjectInSection = false,
                            isPinnedGroup = true,
                        )
                    }
                }
                entries += DrawerListEntry.SectionSpacer(key = "spacer-before-projects", heightDp = 8)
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
                            isLastProjectInSection = false,
                            isPinnedGroup = false,
                        )
                    }
                }

                DisplayGroupBy.HOST -> {
                    runtimeProjectSections.forEachIndexed { sectionIndex, deviceSection ->
                        entries += DrawerListEntry.RuntimeSectionHeader(
                            sectionKey = deviceSection.sectionKey,
                            title = deviceSection.title,
                            isCloud = deviceSection.isCloud,
                            scope = deviceSection.scope,
                            testTag = deviceSection.testTag,
                            isFirstSection = sectionIndex == 0,
                        )
                        deviceSection.projectGroups.forEachIndexed { projectIndex, (project, projectItems) ->
                            appendProjectGroupEntries(
                                project = project,
                                projectItems = projectItems,
                                nestedUnderRuntime = true,
                                isLastProjectInSection = projectIndex == deviceSection.projectGroups.lastIndex,
                                isPinnedGroup = false,
                            )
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
                entries += DrawerListEntry.SectionSpacer(key = "spacer-before-recents", heightDp = 10)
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
            )
        }
        val listState = rememberLazyListState()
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

        val hasAnyVisibleDrawerContent = pinnedItems.isNotEmpty() ||
            pinnedProjectGroups.isNotEmpty() ||
            if (groupBy == DisplayGroupBy.NONE) {
                flatItems.isNotEmpty()
            } else {
                unpinnedGroups.isNotEmpty() || recentsItems.isNotEmpty()
            }

        PullToRefreshBox(
            isRefreshing = isPullRefreshing,
            onRefresh = ::triggerDrawerPullRefresh,
            state = pullRefreshState,
            indicator = {
                AntigravityPullToRefreshIndicator(
                    state = pullRefreshState,
                    isRefreshing = isPullRefreshing,
                    animated = !coordinator.isVerificationMode,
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
                contentPadding = PaddingValues(bottom = 12.dp),
            ) {
                items(
                    items = drawerListEntries,
                    key = { it.key },
                    contentType = { it::class },
                ) { entry ->
                    when (entry) {
                        is DrawerListEntry.PinnedSectionHeader -> {
                            DrawerPinnedSectionHeader(
                                isCollapsed = entry.isCollapsed,
                                entryCount = entry.entryCount,
                                statusCounts = entry.statusCounts,
                                isSticky = false,
                                coordinator = coordinator,
                                modifier = Modifier.onSizeChanged { size ->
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
                                indentLevel = 0,
                                displayTitle = coordinator.displayTitleForSummary(entry.summary),
                                animated = !coordinator.isVerificationMode,
                                onClick = { onOpenConversation(entry.summary.cascadeId) },
                                isMenuExpanded = expandedMenuCascadeId == entry.summary.cascadeId,
                                onLongClick = { expandedMenuCascadeId = entry.summary.cascadeId },
                                menuContent = {
                                    val rowGroups = remember(
                                        entry.summary,
                                        connectionState.activeHost,
                                    ) {
                                        ConversationMenuModel.build(
                                            surface = ConversationMenuSurface.LIST,
                                            conversation = entry.summary,
                                            host = connectionState.activeHost,
                                            isRunningOverride = entry.summary.isEffectivelyRunning,
                                        )
                                    }
                                    ConversationMenuDropdown(
                                        expanded = expandedMenuCascadeId == entry.summary.cascadeId,
                                        groups = rowGroups,
                                        isChinese = isChineseLang,
                                        onDismissRequest = { expandedMenuCascadeId = null },
                                        menuTestTag = "home-row-context-menu",
                                        onStop = { coordinator.stopConversation(entry.summary.cascadeId) },
                                        onPinToggle = { coordinator.toggleConversationPinned(entry.summary.cascadeId) },
                                        onUnreadToggle = { coordinator.toggleConversationUnread(entry.summary.cascadeId) },
                                        onRename = {
                                            renameMenuDraft = coordinator.displayTitleForSummary(entry.summary)
                                            renameMenuTarget = entry.summary
                                        },
                                        onCopyId = {
                                            clipboardManager.setText(AnnotatedString(entry.summary.cascadeId))
                                            coordinator.notifyConversationIdCopied(entry.summary.cascadeId)
                                        },
                                        onArchiveToggle = {
                                            coordinator.setConversationArchived(
                                                entry.summary.cascadeId,
                                                isArchived = !entry.summary.isArchived,
                                            )
                                        },
                                        onDelete = { deleteMenuTarget = entry.summary },
                                    )
                                },
                            )
                        }

                        is DrawerListEntry.SectionSpacer -> {
                            Spacer(modifier = Modifier.height(entry.heightDp.dp))
                        }

                        is DrawerListEntry.ProjectsSectionHeader -> {
                            DrawerProjectsSectionHeader(
                                groupBy = entry.groupBy,
                                isSticky = false,
                                onOpenDisplayOptions = onOpenDisplayOptions,
                                onOpenNewProject = onOpenNewProject,
                                modifier = Modifier.onSizeChanged { size ->
                                    if (size.height > 0 && sectionHeaderHeightsPx[DrawerStickySectionKind.PROJECTS] != size.height) {
                                        sectionHeaderHeightsPx[DrawerStickySectionKind.PROJECTS] = size.height
                                    }
                                },
                            )
                        }

                        is DrawerListEntry.RuntimeSectionHeader -> {
                            val status = connectionState.displaySyncState(entry.scope, drawerHealth, coordinator.isVerificationMode)
                            val headerIconTint = status.hostStatusSlot(entry.isCloud).fillColor(colors)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = 20.dp,
                                        end = 12.dp,
                                        top = if (entry.isFirstSection) 6.dp else 12.dp,
                                        bottom = 3.dp,
                                    ),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag(entry.testTag),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = if (entry.isCloud) Icons.Rounded.Cloud else Icons.Rounded.Computer,
                                        contentDescription = null,
                                        tint = headerIconTint,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = entry.title,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = if (entry.isCloud) {
                                            colors.accentPeriwinkle.copy(alpha = 0.92f)
                                        } else {
                                            colors.inkSecondary
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (status != HostBusinessSyncState.FRESH) {
                                        Text(
                                            text = status.hostStatusText(lang),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium,
                                            ),
                                            color = headerIconTint,
                                        )
                                    }
                                }
                            }
                        }

                        is DrawerListEntry.ProjectHeader -> {
                            DrawerProjectHeaderRow(
                                project = entry.project,
                                projectItems = entry.projectItems,
                                statusCounts = entry.statusCounts,
                                isCollapsed = entry.isCollapsed,
                                nestedUnderRuntime = entry.nestedUnderRuntime,
                                isLastProjectInSection = entry.isLastProjectInSection,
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
                                modifier = Modifier.onSizeChanged { size ->
                                    if (size.height > 0 && projectHeaderHeightsPx[entry.project.id] != size.height) {
                                        projectHeaderHeightsPx[entry.project.id] = size.height
                                    }
                                },
                            )
                        }

                        is DrawerListEntry.ProjectConversation -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (entry.nestedUnderRuntime) {
                                            Modifier.runtimeTreeGuide(
                                                lineColor = colors.cardBorder,
                                                xOffset = 27.dp,
                                                isLastInGroup = entry.isLastRowInSection,
                                            )
                                        } else {
                                            Modifier
                                        },
                                    ),
                            ) {
                                DrawerConversationRow(
                                    summary = entry.summary,
                                    isSelected = entry.summary.cascadeId == activeHighlightCascadeId,
                                    hasFailedSend = entry.summary.cascadeId in failedCascadeIds,
                                    isRetryingSend = entry.summary.cascadeId in retryingCascadeIds,
                                    indentLevel = if (entry.nestedUnderRuntime) 2 else 1,
                                    displayTitle = coordinator.displayTitleForSummary(entry.summary),
                                    animated = !coordinator.isVerificationMode,
                                    onClick = { onOpenConversation(entry.summary.cascadeId) },
                                    isMenuExpanded = expandedMenuCascadeId == entry.summary.cascadeId,
                                onLongClick = { expandedMenuCascadeId = entry.summary.cascadeId },
                                menuContent = {
                                    val rowGroups = remember(
                                        entry.summary,
                                        connectionState.activeHost,
                                    ) {
                                        ConversationMenuModel.build(
                                            surface = ConversationMenuSurface.LIST,
                                            conversation = entry.summary,
                                            host = connectionState.activeHost,
                                            isRunningOverride = entry.summary.isEffectivelyRunning,
                                        )
                                    }
                                    ConversationMenuDropdown(
                                        expanded = expandedMenuCascadeId == entry.summary.cascadeId,
                                        groups = rowGroups,
                                        isChinese = isChineseLang,
                                        onDismissRequest = { expandedMenuCascadeId = null },
                                        menuTestTag = "home-row-context-menu",
                                        onStop = { coordinator.stopConversation(entry.summary.cascadeId) },
                                        onPinToggle = { coordinator.toggleConversationPinned(entry.summary.cascadeId) },
                                        onUnreadToggle = { coordinator.toggleConversationUnread(entry.summary.cascadeId) },
                                        onRename = {
                                            renameMenuDraft = coordinator.displayTitleForSummary(entry.summary)
                                            renameMenuTarget = entry.summary
                                        },
                                        onCopyId = {
                                            clipboardManager.setText(AnnotatedString(entry.summary.cascadeId))
                                            coordinator.notifyConversationIdCopied(entry.summary.cascadeId)
                                        },
                                        onArchiveToggle = {
                                            coordinator.setConversationArchived(
                                                entry.summary.cascadeId,
                                                isArchived = !entry.summary.isArchived,
                                            )
                                        },
                                        onDelete = { deleteMenuTarget = entry.summary },
                                    )
                                },
                                )
                            }
                        }

                        is DrawerListEntry.FlatConversation -> {
                            DrawerConversationRow(
                                summary = entry.summary,
                                isSelected = entry.summary.cascadeId == activeHighlightCascadeId,
                                hasFailedSend = entry.summary.cascadeId in failedCascadeIds,
                                isRetryingSend = entry.summary.cascadeId in retryingCascadeIds,
                                indentLevel = 0,
                                displayTitle = coordinator.displayTitleForSummary(entry.summary),
                                animated = !coordinator.isVerificationMode,
                                onClick = { onOpenConversation(entry.summary.cascadeId) },
                                isMenuExpanded = expandedMenuCascadeId == entry.summary.cascadeId,
                                onLongClick = { expandedMenuCascadeId = entry.summary.cascadeId },
                                menuContent = {
                                    val rowGroups = remember(
                                        entry.summary,
                                        connectionState.activeHost,
                                    ) {
                                        ConversationMenuModel.build(
                                            surface = ConversationMenuSurface.LIST,
                                            conversation = entry.summary,
                                            host = connectionState.activeHost,
                                            isRunningOverride = entry.summary.isEffectivelyRunning,
                                        )
                                    }
                                    ConversationMenuDropdown(
                                        expanded = expandedMenuCascadeId == entry.summary.cascadeId,
                                        groups = rowGroups,
                                        isChinese = isChineseLang,
                                        onDismissRequest = { expandedMenuCascadeId = null },
                                        menuTestTag = "home-row-context-menu",
                                        onStop = { coordinator.stopConversation(entry.summary.cascadeId) },
                                        onPinToggle = { coordinator.toggleConversationPinned(entry.summary.cascadeId) },
                                        onUnreadToggle = { coordinator.toggleConversationUnread(entry.summary.cascadeId) },
                                        onRename = {
                                            renameMenuDraft = coordinator.displayTitleForSummary(entry.summary)
                                            renameMenuTarget = entry.summary
                                        },
                                        onCopyId = {
                                            clipboardManager.setText(AnnotatedString(entry.summary.cascadeId))
                                            coordinator.notifyConversationIdCopied(entry.summary.cascadeId)
                                        },
                                        onArchiveToggle = {
                                            coordinator.setConversationArchived(
                                                entry.summary.cascadeId,
                                                isArchived = !entry.summary.isArchived,
                                            )
                                        },
                                        onDelete = { deleteMenuTarget = entry.summary },
                                    )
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
                                modifier = Modifier.onSizeChanged { size ->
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
                                indented = false,
                                displayTitle = coordinator.displayTitleForSummary(entry.summary),
                                animated = !coordinator.isVerificationMode,
                                onClick = { onOpenConversation(entry.summary.cascadeId) },
                                isMenuExpanded = expandedMenuCascadeId == entry.summary.cascadeId,
                                onLongClick = { expandedMenuCascadeId = entry.summary.cascadeId },
                                menuContent = {
                                    val rowGroups = remember(
                                        entry.summary,
                                        connectionState.activeHost,
                                    ) {
                                        ConversationMenuModel.build(
                                            surface = ConversationMenuSurface.LIST,
                                            conversation = entry.summary,
                                            host = connectionState.activeHost,
                                            isRunningOverride = entry.summary.isEffectivelyRunning,
                                        )
                                    }
                                    ConversationMenuDropdown(
                                        expanded = expandedMenuCascadeId == entry.summary.cascadeId,
                                        groups = rowGroups,
                                        isChinese = isChineseLang,
                                        onDismissRequest = { expandedMenuCascadeId = null },
                                        menuTestTag = "home-row-context-menu",
                                        onStop = { coordinator.stopConversation(entry.summary.cascadeId) },
                                        onPinToggle = { coordinator.toggleConversationPinned(entry.summary.cascadeId) },
                                        onUnreadToggle = { coordinator.toggleConversationUnread(entry.summary.cascadeId) },
                                        onRename = {
                                            renameMenuDraft = coordinator.displayTitleForSummary(entry.summary)
                                            renameMenuTarget = entry.summary
                                        },
                                        onCopyId = {
                                            clipboardManager.setText(AnnotatedString(entry.summary.cascadeId))
                                            coordinator.notifyConversationIdCopied(entry.summary.cascadeId)
                                        },
                                        onArchiveToggle = {
                                            coordinator.setConversationArchived(
                                                entry.summary.cascadeId,
                                                isArchived = !entry.summary.isArchived,
                                            )
                                        },
                                        onDelete = { deleteMenuTarget = entry.summary },
                                    )
                                },
                            )
                        }
                    }
                }
                if (isDrawerSyncing && !hasAnyVisibleDrawerContent) {
                    if (!isPullRefreshing) {
                        item(key = "sidebar-loading-state") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 36.dp)
                                    .testTag("sidebar-loading-state"),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                PocketIonBrandRingSpinner(
                                    size = style.iconSizes.composer,
                                    animated = !coordinator.isVerificationMode,
                                )
                                Text(
                                    text = tr("Loading conversations...", "正在加载对话..."),
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = colors.inkSecondary,
                                )
                            }
                        }
                    }
                } else if (!hasAnyVisibleDrawerContent && (displayOptions.archivedOnly || displayOptions.filterScopeLabel != "All conversations")) {
                    item(key = "sidebar-empty-filter-state") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 36.dp, horizontal = 16.dp)
                                .testTag("sidebar-empty-filter-state"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = if (displayOptions.archivedOnly) {
                                    tr("No archived conversations", "暂无已归档对话")
                                } else {
                                    tr("No matching conversations", "暂无符合条件的对话")
                                },
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = colors.inkSecondary,
                            )
                            TextButton(
                                onClick = {
                                    coordinator.workspaceStore.updateDisplayOptions {
                                        it.copy(archivedOnly = false, filterScopeLabel = "All conversations")
                                    }
                                },
                                modifier = Modifier.testTag("btn-sidebar-clear-filter"),
                            ) {
                                Text(
                                    text = tr("Show all conversations", "显示全部对话"),
                                    color = colors.accentPeriwinkle,
                                )
                            }
                        }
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

        // Board 028 Bottom Host Identity & Settings Footer (`56dp`, status dot + 2-line host + 48dp Settings gear)
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = spacing.s16),
            color = colors.subtleDivider,
        )
        val drawerState = connectionState.displaySyncState(hostScope, drawerHealth, coordinator.isVerificationMode)
        val drawerCloud = hostScope == AgentsHostFilterScope.AntigravityCloud ||
            (hostScope == AgentsHostFilterScope.AllHosts && connectionState.isCloudOnlyOnline)
        val drawerHostTitle = when (hostScope) {
            AgentsHostFilterScope.AntigravityCloud -> tr("Cloud", "云端")
            is AgentsHostFilterScope.LocalHost -> hostScope.name.ifBlank { tr("Desktop", "桌面设备") }
            AgentsHostFilterScope.AllHosts -> if (drawerCloud) tr("Cloud Only", "仅云端") else tr("All Hosts", "全部主机")
        }
        val drawerHostStatusText = when {
            !connectionState.isDeviceNetworkReachable -> tr("No Network", "无网络")
            drawerState != HostBusinessSyncState.FRESH -> drawerState.hostStatusText(lang)
            drawerCloud -> tr("Online · Cloud", "在线 · 云端")
            else -> tr("Online · Desktop", "在线 · 桌面设备")
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = spacing.androidRowSingleLineHeight)
                .clickable(onClick = onOpenSettings)
                .padding(start = spacing.s20, end = spacing.s8, top = spacing.s6, bottom = spacing.s6)
                .testTag("drawer-settings"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s12),
        ) {
            StatusDot(
                color = drawerState.hostStatusSlot(drawerCloud).fillColor(colors),
                size = style.metrics.statusDotSize,
                glow = false,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(spacing.s2),
            ) {
                Text(
                    text = drawerHostTitle,
                    style = style.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = drawerHostStatusText,
                    style = style.typography.bodySmall,
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            PocketIonTopBarIconButton(
                icon = Icons.Rounded.Settings,
                contentDescription = tr("Settings", "设置"),
                onClick = onOpenSettings,
                tint = colors.inkSecondary,
                iconSize = style.iconSizes.composer,
            )
        }
    }

    renameMenuTarget?.let { target ->
        val trimmed = renameMenuDraft.trim()
        PocketIonModalDialog(
            title = tr("Rename conversation", "重命名会话"),
            onDismiss = { renameMenuTarget = null },
            dialogTestTag = "dialog-home-rename-conversation",
            actions = {
                PocketIonTextActionButton(
                    text = tr("Cancel", "取消"),
                    onClick = { renameMenuTarget = null },
                )
                PocketIonPrimaryButton(
                    text = tr("Save", "保存"),
                    enabled = trimmed.isNotEmpty(),
                    size = PocketIonButtonSize.SMALL_40,
                    onClick = {
                        coordinator.renameConversation(target.cascadeId, trimmed)
                        renameMenuTarget = null
                    },
                    modifier = Modifier.testTag("rename-dialog-save"),
                )
            },
        ) {
            OutlinedTextField(
                value = renameMenuDraft,
                onValueChange = { renameMenuDraft = it },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("rename-dialog-input"),
            )
        }
    }

    deleteMenuTarget?.let { target ->
        PocketIonConfirmDialog(
            title = tr("Delete conversation?", "删除此会话？"),
            message = tr(
                "This conversation will be permanently deleted.",
                "此会话将被永久删除，无法恢复。",
            ),
            confirmText = tr("Delete", "删除"),
            cancelText = tr("Cancel", "取消"),
            isDestructive = true,
            onDismiss = { deleteMenuTarget = null },
            onConfirm = {
                coordinator.deleteConversation(target.cascadeId)
                deleteMenuTarget = null
            },
            dialogTestTag = "dialog-home-delete-conversation",
            confirmTestTag = "delete-dialog-confirm",
        )
    }
}

private data class DrawerDeviceSection(
    val sectionKey: String,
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
            .defaultMinSize(minHeight = spacing.androidRowSingleLineHeight)
            .clip(RoundedCornerShape(style.radii.xxl28))
            .clickable(onClick = onClick)
            .padding(horizontal = spacing.s16, vertical = spacing.s12),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s14),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(style.iconSizes.composer),
        )
        Text(
            text = label,
            style = style.typography.rowTitle.copy(fontWeight = FontWeight.Medium),
            color = colors.inkReading,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailingCount != null) {
            Text(
                text = "$trailingCount",
                style = style.typography.labelMedium,
                color = colors.inkSecondary,
                maxLines = 1,
            )
        }
    }
}

private fun Modifier.runtimeTreeGuide(
    lineColor: Color,
    xOffset: Dp = 27.dp,
    isLastInGroup: Boolean = false,
): Modifier = drawBehind {
    val x = xOffset.toPx()
    val strokeWidth = 1.dp.toPx()
    val endY = if (isLastInGroup) (size.height - 6.dp.toPx()).coerceAtLeast(0f) else size.height
    drawLine(
        color = lineColor,
        start = Offset(x, 0f),
        end = Offset(x, endY),
        strokeWidth = strokeWidth,
    )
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

    data class SectionSpacer(override val key: String, val heightDp: Int) : DrawerListEntry

    data class ProjectsSectionHeader(val groupBy: DisplayGroupBy) : DrawerListEntry {
        override val key: String = "section-projects"
    }

    data class RuntimeSectionHeader(
        val sectionKey: String,
        val title: String,
        val isCloud: Boolean,
        val scope: AgentsHostFilterScope,
        val testTag: String,
        val isFirstSection: Boolean,
    ) : DrawerListEntry {
        override val key: String = "section-projects-$sectionKey"
    }

    data class ProjectHeader(
        val project: ProjectWorkspace,
        val projectItems: List<CascadeSummary>,
        val statusCounts: SidebarTaskStatusCounts = SidebarTaskStatusCounts.EMPTY,
        val isCollapsed: Boolean,
        val nestedUnderRuntime: Boolean,
        val isLastProjectInSection: Boolean,
        val isPinnedGroup: Boolean,
        val showHostDisambiguation: Boolean = false,
    ) : DrawerListEntry {
        override val key: String = if (isPinnedGroup) "pinned-project-header-${project.id}" else "project-header-${project.id}"
    }

    data class ProjectConversation(
        val project: ProjectWorkspace,
        val summary: CascadeSummary,
        val nestedUnderRuntime: Boolean,
        val isLastRowInSection: Boolean,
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
private fun DrawerCollapsedStatusSignals(
    counts: SidebarTaskStatusCounts,
    tagPrefix: String,
    tagSuffix: String = "",
) {
    if (!counts.hasAny) return
    val colors = MaterialTheme.antigravityColors
    val suffix = if (tagSuffix.isEmpty()) "" else "-$tagSuffix"
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(end = 2.dp),
    ) {
        if (counts.failedCount > 0) {
            val failedDesc = if (counts.failedCount == 1) {
                tr("1 failed send", "1 条发送失败")
            } else {
                tr("${counts.failedCount} failed sends", "${counts.failedCount} 条发送失败")
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.5.dp),
                modifier = Modifier
                    .semantics(mergeDescendants = true) { contentDescription = failedDesc }
                    .testTag("$tagPrefix-failed$suffix"),
            ) {
                StatusDot(color = colors.statusError, size = 6.dp, glow = false)
                Text(
                    text = "${counts.failedCount}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum",
                    ),
                    color = colors.statusError,
                )
            }
        }
        if (counts.waitingCount > 0) {
            val waitingDesc = if (counts.waitingCount == 1) {
                tr("1 task needs confirmation", "1 个任务待确认")
            } else {
                tr("${counts.waitingCount} tasks need confirmation", "${counts.waitingCount} 个任务待确认")
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.5.dp),
                modifier = Modifier
                    .semantics(mergeDescendants = true) { contentDescription = waitingDesc }
                    .testTag("$tagPrefix-waiting$suffix"),
            ) {
                StatusDot(color = colors.statusWaiting, size = 6.dp, glow = false)
                Text(
                    text = "${counts.waitingCount}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum",
                    ),
                    color = colors.statusWaiting,
                )
            }
        }
        if (counts.runningCount > 0) {
            val runningDesc = if (counts.runningCount == 1) {
                tr("1 running task", "1 个任务运行中")
            } else {
                tr("${counts.runningCount} running tasks", "${counts.runningCount} 个任务运行中")
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.5.dp),
                modifier = Modifier
                    .semantics(mergeDescendants = true) { contentDescription = runningDesc }
                    .testTag("$tagPrefix-running$suffix"),
            ) {
                StatusDot(color = colors.statusRunning, size = 6.dp, glow = false)
                Text(
                    text = "${counts.runningCount}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum",
                    ),
                    color = colors.statusRunning,
                )
            }
        }
        if (counts.unreadDoneCount > 0) {
            val doneDesc = if (counts.unreadDoneCount == 1) {
                tr("1 newly completed task", "1 个新完成任务")
            } else {
                tr("${counts.unreadDoneCount} newly completed tasks", "${counts.unreadDoneCount} 个新完成任务")
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.5.dp),
                modifier = Modifier
                    .semantics(mergeDescendants = true) { contentDescription = doneDesc }
                    .testTag("$tagPrefix-done$suffix"),
            ) {
                StatusDot(color = colors.statusDone, size = 6.dp, glow = false)
                Text(
                    text = "${counts.unreadDoneCount}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum",
                    ),
                    color = colors.statusDone,
                )
            }
        }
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
    val view = LocalView.current
    val pinnedLabel = tr("Pinned", "已置顶")
    val togglePinned = {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        val collapsing = !isCollapsed
        coordinator.workspaceStore.togglePinnedSectionCollapsed(
            persist = !coordinator.isVerificationMode,
        )
        if (collapsing && isSticky) {
            onCollapseFromSticky?.invoke()
        }
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = togglePinned)
            .padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 4.dp)
            .semantics {
                stateDescription = if (isCollapsed) "collapsed" else "expanded"
            }
            .testTag(if (isSticky) "sticky-section-pinned" else "sidebar-section-pinned"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 34.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = pinnedLabel,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (isCollapsed) {
                Surface(
                    shape = RoundedCornerShape(100.dp),
                    color = colors.surfaceActiveTab,
                    modifier = Modifier.testTag(
                        if (isSticky) "sticky-pinned-collapsed-count" else "sidebar-pinned-collapsed-count",
                    ),
                ) {
                    Text(
                        text = "$entryCount",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = colors.inkMuted,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
        }
        if (isCollapsed) {
            DrawerCollapsedStatusSignals(
                counts = statusCounts,
                tagPrefix = if (isSticky) "sticky-sidebar-pinned-collapsed" else "sidebar-pinned-collapsed",
            )
        }
        IconButton(
            onClick = togglePinned,
            modifier = Modifier
                .size(34.dp)
                .testTag(if (isSticky) "sticky-btn-toggle-pinned" else "btn-toggle-pinned"),
        ) {
            Icon(
                imageVector = if (isCollapsed) Icons.Rounded.ChevronRight else Icons.Rounded.KeyboardArrowDown,
                contentDescription = if (isCollapsed) {
                    tr("Expand $pinnedLabel", "展开 $pinnedLabel")
                } else {
                    tr("Collapse $pinnedLabel", "收起 $pinnedLabel")
                },
                tint = colors.inkMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun DrawerProjectsSectionHeader(
    groupBy: DisplayGroupBy,
    isSticky: Boolean,
    onOpenDisplayOptions: () -> Unit,
    onOpenNewProject: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 12.dp, top = 4.dp, bottom = 4.dp)
            .testTag(if (isSticky) "sticky-section-projects" else "sidebar-section-projects"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (groupBy == DisplayGroupBy.NONE) {
                    tr("Conversations", "对话")
                } else {
                    tr("Projects", "项目")
                },
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = colors.inkSecondary,
            )
        }
        IconButton(
            onClick = onOpenDisplayOptions,
            modifier = Modifier
                .size(AntigravityDesignTokens.MinTouchTarget)
                .testTag(if (isSticky) "sticky-btn-display-options" else "btn-display-options"),
        ) {
            Icon(
                imageVector = Icons.Rounded.FilterList,
                contentDescription = tr("Display options", "显示选项"),
                tint = colors.inkSecondary,
                modifier = Modifier.size(20.dp),
            )
        }
        IconButton(
            onClick = onOpenNewProject,
            modifier = Modifier
                .size(AntigravityDesignTokens.MinTouchTarget)
                .testTag(if (isSticky) "sticky-btn-create-project" else "btn-create-project"),
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = tr("New project", "新建项目"),
                tint = colors.inkSecondary,
                modifier = Modifier.size(22.dp),
            )
        }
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
    val colors = MaterialTheme.antigravityColors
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
                .padding(start = 20.dp, end = 12.dp, top = 4.dp, bottom = 4.dp)
                .testTag(if (isSticky) "sticky-section-recents" else "project-header-$recentsGroupId"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = recentsLabel,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isRecentsCollapsed) {
                    Surface(
                        shape = RoundedCornerShape(100.dp),
                        color = colors.surfaceActiveTab,
                        modifier = Modifier.testTag(
                            if (isSticky) "sticky-project-collapsed-count-$recentsGroupId" else "project-collapsed-count-$recentsGroupId",
                        ),
                    ) {
                        Text(
                            text = "$recentsCount",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = colors.inkMuted,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            if (isRecentsCollapsed) {
                DrawerCollapsedStatusSignals(
                    counts = statusCounts,
                    tagPrefix = if (isSticky) "sticky-project-collapsed" else "project-collapsed",
                    tagSuffix = recentsGroupId,
                )
            }
            IconButton(
                onClick = toggleRecents,
                modifier = Modifier
                    .size(34.dp)
                    .testTag(if (isSticky) "sticky-project-toggle-$recentsGroupId" else "project-toggle-$recentsGroupId"),
            ) {
                Icon(
                    imageVector = if (isRecentsCollapsed) Icons.Rounded.ChevronRight else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = if (isRecentsCollapsed) {
                        tr("Expand $recentsLabel", "展开 $recentsLabel")
                    } else {
                        tr("Collapse $recentsLabel", "收起 $recentsLabel")
                    },
                    tint = colors.inkMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(
                onClick = { onNewConversation(recentsTargetProjectId) },
                modifier = Modifier
                    .size(34.dp)
                    .testTag(if (isSticky) "sticky-project-add-$recentsGroupId" else "project-add-$recentsGroupId"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = tr("New conversation", "新建会话"),
                    tint = colors.inkLabel,
                    modifier = Modifier.size(19.dp),
                )
            }
        }

        if (recentsMenuExpanded) {
            DropdownMenu(
                expanded = true,
                onDismissRequest = { recentsMenuExpanded = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.testTag(if (isSticky) "sticky-project-context-menu-$recentsGroupId" else "project-context-menu-$recentsGroupId"),
            ) {
                DropdownMenuItem(
                    text = { Text(tr("New conversation", "新建会话"), color = colors.inkReading) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Add,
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
            Triple(stickyState.activeSection, stickyState.activeProject, stickyState.tier1HeightPx)
        }
    }
    val activeSection = stickyHeaderIdentity.first ?: return
    val activeProjectRange = stickyHeaderIdentity.second
    val tier1HeightPx = stickyHeaderIdentity.third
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
                    .background(colors.surfaceElevated)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .zIndex(0f),
            ) {
                DrawerProjectHeaderRow(
                    project = project,
                    projectItems = projectItems,
                    isCollapsed = false,
                    nestedUnderRuntime = activeProjectRange.nestedUnderRuntime,
                    isLastProjectInSection = false,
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
                .background(colors.surfaceElevated)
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DrawerProjectHeaderRow(
    project: ProjectWorkspace,
    projectItems: List<CascadeSummary>,
    statusCounts: SidebarTaskStatusCounts = SidebarTaskStatusCounts.EMPTY,
    isCollapsed: Boolean,
    nestedUnderRuntime: Boolean,
    isLastProjectInSection: Boolean,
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
    val colors = MaterialTheme.antigravityColors
    val isCloudProject = project.runtime == ProjectRuntimeTarget.CLOUD
    val isLocalProject = !isCloudProject
    val hasVisibleItems = !isCollapsed && projectItems.isNotEmpty()
    val displayProjectName = if (coordinator.isVerificationMode && isCloudProject && !project.name.contains("/")) {
        "acme/${project.name}"
    } else {
        project.name
    }
    var projectMenuExpanded by remember(project.id, isSticky) { mutableStateOf(false) }
    val leadingIcon = when {
        nestedUnderRuntime -> Icons.Rounded.Folder
        isCloudProject -> Icons.Rounded.Cloud
        else -> Icons.Rounded.Computer
    }
    val leadingTint = if (isCloudProject) {
        colors.accentPeriwinkle.copy(alpha = 0.88f)
    } else {
        colors.inkSecondary
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (nestedUnderRuntime) {
                    Modifier.runtimeTreeGuide(
                        lineColor = colors.cardBorder,
                        xOffset = 27.dp,
                        isLastInGroup = !isSticky && isLastProjectInSection && !hasVisibleItems,
                    )
                } else {
                    Modifier
                },
            )
            .padding(start = if (nestedUnderRuntime) 38.dp else 20.dp, end = 12.dp),
    ) {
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
                .padding(top = 6.dp, bottom = 4.dp)
                .semantics {
                    stateDescription = if (isCloudProject) "cloud" else "local"
                }
                .testTag(if (isSticky) "sticky-project-header-${project.id}" else "project-header-${project.id}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = leadingTint,
                modifier = Modifier
                    .size(17.dp)
                    .semantics {
                        stateDescription = if (isCloudProject) "cloud" else "local"
                    }
                    .testTag(if (isSticky) "sticky-project-runtime-icon-${project.id}" else "project-runtime-icon-${project.id}"),
            )
            val hostSubline = if (!nestedUnderRuntime && !isCloudProject && showHostDisambiguation) {
                DeviceGroupingHelper.cleanDeviceLabel(project.hostName, fallback = "")
            } else {
                ""
            }
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = displayProjectName,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (hostSubline.isNotEmpty()) {
                        Text(
                            text = hostSubline,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                            color = colors.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag(
                                if (isSticky) "sticky-project-host-subline-${project.id}" else "project-host-subline-${project.id}",
                            ),
                        )
                    }
                }
                if (isPinnedGroup) {
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = tr("Pinned project", "已置顶项目"),
                        tint = colors.accentPeriwinkle.copy(alpha = 0.88f),
                        modifier = Modifier
                            .size(13.dp)
                            .testTag(if (isSticky) "sticky-project-pinned-badge-${project.id}" else "project-pinned-badge-${project.id}"),
                    )
                }
                if (isCollapsed && projectItems.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(100.dp),
                        color = colors.surfaceActiveTab,
                        modifier = Modifier.testTag(if (isSticky) "sticky-project-collapsed-count-${project.id}" else "project-collapsed-count-${project.id}"),
                    ) {
                        Text(
                            text = "${projectItems.size}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = colors.inkMuted,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            if (isCollapsed && projectItems.isNotEmpty()) {
                DrawerCollapsedStatusSignals(
                    counts = statusCounts,
                    tagPrefix = if (isSticky) "sticky-project-collapsed" else "project-collapsed",
                    tagSuffix = project.id,
                )
            }
            if (projectItems.isNotEmpty()) {
                IconButton(
                    onClick = {
                        coordinator.workspaceStore.toggleProjectExpanded(
                            projectId = project.id,
                            persist = !coordinator.isVerificationMode,
                        )
                    },
                    modifier = Modifier
                        .size(34.dp)
                        .testTag(if (isSticky) "sticky-project-toggle-${project.id}" else "project-toggle-${project.id}"),
                ) {
                    Icon(
                        imageVector = if (isCollapsed) Icons.Rounded.ChevronRight else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = if (isCollapsed) {
                            tr("Expand ${project.name}", "展开 ${project.name}")
                        } else {
                            tr("Collapse ${project.name}", "收起 ${project.name}")
                        },
                        tint = colors.inkMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            IconButton(
                onClick = { onNewConversation(project.id) },
                modifier = Modifier
                    .size(34.dp)
                    .testTag(if (isSticky) "sticky-project-add-${project.id}" else "project-add-${project.id}"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = tr("New conversation in ${project.name}", "在 ${project.name} 中新建会话"),
                    tint = colors.inkLabel,
                    modifier = Modifier.size(19.dp),
                )
            }
        }

        if (projectMenuExpanded) {
            DropdownMenu(
                expanded = true,
                onDismissRequest = { projectMenuExpanded = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(16.dp),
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
                            imageVector = Icons.Rounded.PushPin,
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
                            imageVector = Icons.Rounded.ContentCopy,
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
                    text = { Text(tr("New conversation in project", "在项目中新建会话"), color = colors.inkReading) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Add,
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
                                imageVector = Icons.Rounded.Computer,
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DrawerConversationRow(
    summary: CascadeSummary,
    isSelected: Boolean,
    hasFailedSend: Boolean = false,
    isRetryingSend: Boolean = false,
    indented: Boolean = false,
    indentLevel: Int = if (indented) 1 else 0,
    displayTitle: String = summary.title,
    animated: Boolean = true,
    isMenuExpanded: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    menuContent: @Composable () -> Unit = {},
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val outerStartPadding = if (indentLevel >= 2) spacing.s32 else spacing.s12
    val innerStartPadding = when {
        indentLevel >= 2 -> spacing.s24
        indentLevel == 1 -> spacing.s40
        else -> spacing.s16
    }
    val activePillBg = colors.slotIonBlue.copy(alpha = if (colors.isDark) 0.16f else 0.14f)
    val pressedPillBg = colors.inkReading.copy(alpha = if (colors.isDark) 0.12f else 0.08f)
    val containerModifier = Modifier
        .fillMaxWidth()
        .padding(start = outerStartPadding, end = spacing.s12, top = spacing.s2, bottom = spacing.s2)
        .clip(RoundedCornerShape(style.radii.drawer))
        .let { base ->
            when {
                isMenuExpanded -> base.background(pressedPillBg)
                isSelected -> base.background(activePillBg)
                else -> base
            }
        }

    Box(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = containerModifier
                .defaultMinSize(minHeight = style.metrics.minTouchTarget)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(
                    start = innerStartPadding,
                    end = spacing.s14,
                    top = spacing.s12,
                    bottom = spacing.s12,
                )
                .testTag("conversation-row-${summary.cascadeId}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s10),
        ) {
            Text(
                text = displayTitle,
                style = style.typography.rowTitle.copy(
                    fontWeight = if (isSelected || summary.isUnread) FontWeight.Medium else FontWeight.Normal,
                ),
                color = colors.inkReading,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            DrawerConversationTrailingIndicator(
                summary = summary,
                hasFailedSend = hasFailedSend,
                isRetryingSend = isRetryingSend,
                animated = animated,
            )
        }
        menuContent()
    }
}

@Composable
internal fun DrawerConversationTrailingIndicator(
    summary: CascadeSummary,
    hasFailedSend: Boolean = false,
    isRetryingSend: Boolean = false,
    animated: Boolean = true,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    when {
        hasFailedSend -> {
            DrawerFailedSendDot(
                cascadeId = summary.cascadeId,
                tagPrefix = "drawer-failed-dot",
                outerSize = style.iconSizes.row,
            )
        }

        isRetryingSend -> {
            val retryingDesc = tr("Retrying send", "正在重试发送")
            Box(
                modifier = Modifier
                    .semantics { contentDescription = retryingDesc }
                    .testTag("drawer-retrying-${summary.cascadeId}"),
                contentAlignment = Alignment.Center,
            ) {
                PocketIonBrandRingSpinner(
                    size = style.metrics.progressRingInlineSize,
                    tint = colors.slotAmber,
                    animated = animated,
                )
            }
        }

        summary.pendingInteractionTitle != null ||
            summary.status == CortexStepStatus.WAITING ||
            summary.status == CortexStepStatus.BLOCKED -> {
            PocketIonBrandMark(
                size = style.iconSizes.badge + style.spacing.s2,
                tint = colors.inkSecondary,
                status = PocketIonBrandMarkStatus.NEEDS_YOU,
                dotKnockoutColor = colors.surfaceElevated,
            )
        }

        summary.isBackgroundWorking -> {
            val bgCount = summary.effectiveRunningBackgroundTaskCount
            Icon(
                imageVector = Icons.Rounded.Terminal,
                contentDescription = tr(
                    if (bgCount == 1) "1 task running" else "$bgCount tasks running",
                    "$bgCount 个后台任务运行中",
                ),
                tint = colors.inkSecondary,
                modifier = Modifier
                    .size(style.metrics.progressRingInlineSize)
                    .testTag("drawer-background-task-${summary.cascadeId}"),
            )
        }

        summary.status == CortexStepStatus.IN_PROGRESS ||
            summary.status == CortexStepStatus.PENDING ||
            summary.hasRunningSubagents -> {
            PocketIonBrandRingSpinner(
                size = style.metrics.progressRingInlineSize,
                animated = animated,
            )
        }

        summary.isUnread -> {
            StatusDot(color = colors.slotEmerald, size = style.metrics.statusDotSize, glow = false)
        }

        else -> {
            Text(
                text = AppLocalizationFormatter.localizeRelativeTime(summary.relativeTimeLabel, lang),
                style = style.typography.bodySmall,
                color = colors.inkMuted,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun DrawerFailedSendDot(
    cascadeId: String,
    tagPrefix: String,
    outerSize: Dp = 18.dp,
) {
    val colors = MaterialTheme.antigravityColors
    val failedDesc = tr("Send failed", "发送失败")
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

@Composable
internal fun MiniProgressRing(
    color: Color,
    trackColor: Color,
    size: Dp = 15.dp,
) {
    Canvas(modifier = Modifier.size(size)) {
        val stroke = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(color = trackColor, style = stroke)
        drawArc(
            color = color,
            startAngle = -90f,
            sweepAngle = 120f,
            useCenter = false,
            style = stroke,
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
    isOnline: Boolean,
    status: HostBusinessSyncState,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.antigravityColors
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
private fun HomeSelectorPillRow(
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

