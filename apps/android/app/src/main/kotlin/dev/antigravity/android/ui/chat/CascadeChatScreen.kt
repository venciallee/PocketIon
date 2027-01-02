package dev.antigravity.android.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.antigravity.android.core.ui.components.AntigravityPullToRefreshIndicator
import dev.antigravity.android.core.ui.components.ComposedOnItsOwn
import dev.antigravity.android.core.ui.components.KeyboardFriendlyBox
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonComposerChrome
import dev.antigravity.android.core.ui.components.antigravityDismissKeyboardOnTap
import dev.antigravity.android.core.ui.components.rememberPocketIonLoadingState
import dev.antigravity.android.core.ui.components.spokenAs
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.LocalGoogleSignIn
import dev.antigravity.android.ui.rememberPageRetry
import dev.antigravity.android.ui.time.LocalPageNow
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.CascadeChatState
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.domain.HostShown
import dev.antigravity.shared.domain.HostStatusReason
import dev.antigravity.shared.domain.HostStatusShown
import dev.antigravity.shared.domain.SettingsState
import dev.antigravity.shared.domain.WorkspaceAndAutomationState
import dev.antigravity.shared.domain.conversationComputerName
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.CascadeDisplayItem
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ComposerDraft
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.ForkConversationTarget
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.LoadingPhase
import dev.antigravity.shared.model.LongText
import dev.antigravity.shared.model.MentionContextEngine
import dev.antigravity.shared.model.MessageDeliveryStrategy
import dev.antigravity.shared.model.PendingDraftConversation
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.QueuedMessageItem
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RepoBranchesSnapshot
import dev.antigravity.shared.model.ThinkingEffortLevel
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeTime
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.barTitle
import dev.antigravity.shared.model.canForkAssistantStep
import dev.antigravity.shared.protocol.DesktopCompatibilityAssessment
import dev.antigravity.shared.protocol.DesktopVersionCompatibilityEvaluator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Pure policy governing pull-to-refresh eligibility on the conversation screen.
 * Mirrors iOS `ChatPullToRefreshPolicy`: disables pull-to-refresh while initial loading,
 * foreground sync, older-message pagination, streaming, or host reconnect is active so
 * state and step data never collide.
 */
internal data class ChatPullToRefreshPolicy(
    val canSupportPullToRefresh: Boolean,
    val isBusy: Boolean,
    val canStartRefresh: Boolean,
    val isRefreshControlEnabled: Boolean,
)

internal fun evaluateChatPullToRefreshPolicy(
    isVerificationMode: Boolean,
    hasPendingDraft: Boolean,
    activeCascadeId: String,
    isUnsentLocalNewConversation: Boolean,
    hasPairedOrConnectedBackend: Boolean,
    isLoadingSteps: Boolean,
    hasInFlightStepSync: Boolean,
    isLoadingOlderMessages: Boolean,
    hiddenPrefixCount: Int,
    isCascadeStreaming: Boolean,
    isConnectingToBackend: Boolean,
    isRefreshingRelayHosts: Boolean,
    isPullRefreshing: Boolean,
    hasUnloadedPrefixOnShortList: Boolean = false,
): ChatPullToRefreshPolicy {
    val canSupport = !isVerificationMode &&
        !hasPendingDraft &&
        activeCascadeId.isNotBlank() &&
        !isUnsentLocalNewConversation &&
        hasPairedOrConnectedBackend
    val busy = isLoadingSteps ||
        hasInFlightStepSync ||
        isLoadingOlderMessages ||
        hiddenPrefixCount > 0 ||
        hasUnloadedPrefixOnShortList ||
        isCascadeStreaming ||
        isConnectingToBackend ||
        isRefreshingRelayHosts
    val canStart = canSupport && !busy && !isPullRefreshing
    val controlEnabled = canSupport && (isPullRefreshing || !busy)
    return ChatPullToRefreshPolicy(
        canSupportPullToRefresh = canSupport,
        isBusy = busy,
        canStartRefresh = canStart,
        isRefreshControlEnabled = controlEnabled,
    )
}

internal const val CHAT_TAIL_WINDOW_DEFAULT_PAGE_SIZE: Int = 60
internal const val CHAT_EARLIER_SERVER_PRELOAD_ITEM_THRESHOLD: Int = 4

internal data class ChatTailWindowResolution(
    val hiddenPrefixCount: Int,
    val nextAnchoredTopItemId: String?,
    val nextAnchoredHiddenPrefixCount: Int,
    val didBackfillHistoryPrepend: Boolean,
)

/**
 * Mirrors iOS `ChatTailWindowPolicy`: pins the top boundary of the rendered slice by
 * [anchoredTopItemId] so appending new messages or streaming steps at the tail never evicts
 * items from the top of `LazyColumn`, while re-anchoring cleanly on history backfill prepends.
 */
internal fun resolveChatTailWindow(
    itemIds: List<String>,
    anchoredTopItemId: String?,
    anchoredHiddenPrefixCount: Int,
    previousTotalCount: Int,
    pageSize: Int = CHAT_TAIL_WINDOW_DEFAULT_PAGE_SIZE,
    disableWindowing: Boolean = false,
    revealPrependedPrefix: Boolean = false,
    isAutoScrollPinnedToBottom: Boolean = true,
): ChatTailWindowResolution {
    val safePageSize = pageSize.coerceAtLeast(1)
    if (itemIds.isEmpty()) {
        return ChatTailWindowResolution(
            hiddenPrefixCount = 0,
            nextAnchoredTopItemId = null,
            nextAnchoredHiddenPrefixCount = 0,
            didBackfillHistoryPrepend = false,
        )
    }
    if (disableWindowing) {
        return ChatTailWindowResolution(
            hiddenPrefixCount = 0,
            nextAnchoredTopItemId = itemIds[0],
            nextAnchoredHiddenPrefixCount = 0,
            didBackfillHistoryPrepend = false,
        )
    }
    if (anchoredTopItemId != null) {
        val foundIdx = itemIds.indexOf(anchoredTopItemId)
        if (foundIdx >= 0) {
            val prependedAboveAnchor = foundIdx - anchoredHiddenPrefixCount
            val previousVisibleCount = (previousTotalCount - anchoredHiddenPrefixCount).coerceAtLeast(0)
            if (revealPrependedPrefix && anchoredHiddenPrefixCount == 0 && prependedAboveAnchor > 0) {
                val startIdx = (foundIdx - safePageSize).coerceAtLeast(0)
                return ChatTailWindowResolution(
                    hiddenPrefixCount = startIdx,
                    nextAnchoredTopItemId = itemIds[startIdx],
                    nextAnchoredHiddenPrefixCount = startIdx,
                    didBackfillHistoryPrepend = false,
                )
            }
            if (isAutoScrollPinnedToBottom &&
                prependedAboveAnchor >= 3 &&
                previousVisibleCount < minOf(safePageSize, 10)
            ) {
                val startIdx = (itemIds.size - safePageSize).coerceAtLeast(0)
                return ChatTailWindowResolution(
                    hiddenPrefixCount = startIdx,
                    nextAnchoredTopItemId = itemIds[startIdx],
                    nextAnchoredHiddenPrefixCount = startIdx,
                    didBackfillHistoryPrepend = true,
                )
            }
            val remainingVisible = itemIds.size - foundIdx
            if (foundIdx > 0 && remainingVisible < minOf(safePageSize, 15) && itemIds.size < previousTotalCount) {
                val startIdx = (itemIds.size - safePageSize).coerceAtLeast(0)
                return ChatTailWindowResolution(
                    hiddenPrefixCount = startIdx,
                    nextAnchoredTopItemId = itemIds[startIdx],
                    nextAnchoredHiddenPrefixCount = startIdx,
                    didBackfillHistoryPrepend = false,
                )
            }
            return ChatTailWindowResolution(
                hiddenPrefixCount = foundIdx,
                nextAnchoredTopItemId = anchoredTopItemId,
                nextAnchoredHiddenPrefixCount = foundIdx,
                didBackfillHistoryPrepend = false,
            )
        }
        val startIdx = (itemIds.size - safePageSize).coerceAtLeast(0)
        val didPrepend = (itemIds.size - previousTotalCount >= 3) && itemIds[0] != anchoredTopItemId
        return ChatTailWindowResolution(
            hiddenPrefixCount = startIdx,
            nextAnchoredTopItemId = itemIds[startIdx],
            nextAnchoredHiddenPrefixCount = startIdx,
            didBackfillHistoryPrepend = didPrepend,
        )
    }
    val startIdx = (itemIds.size - safePageSize).coerceAtLeast(0)
    return ChatTailWindowResolution(
        hiddenPrefixCount = startIdx,
        nextAnchoredTopItemId = itemIds[startIdx],
        nextAnchoredHiddenPrefixCount = startIdx,
        didBackfillHistoryPrepend = false,
    )
}

internal fun expandOlderChatTailWindow(
    itemIds: List<String>,
    currentHiddenPrefixCount: Int,
    pageSize: Int = CHAT_TAIL_WINDOW_DEFAULT_PAGE_SIZE,
): Pair<Int, String?> {
    if (itemIds.isEmpty()) return 0 to null
    val clampedCurrent = currentHiddenPrefixCount.coerceIn(0, itemIds.lastIndex)
    val nextStartIdx = (clampedCurrent - pageSize.coerceAtLeast(1)).coerceAtLeast(0)
    return nextStartIdx to itemIds[nextStartIdx]
}

internal const val CHAT_EARLIER_SERVER_IDLE_PRELOAD_DELAY_MS: Long = 1_200L

internal fun shouldIdlePreloadEarlierServerHistory(
    hasSettledInitialScroll: Boolean,
    hiddenPrefixCount: Int,
    hasUnloadedServerHistoryPrefix: Boolean,
    firstStepIndex: Int,
    isCascadeStreaming: Boolean,
    isLoadingSteps: Boolean,
    isLoadingEarlierServerHistory: Boolean,
    isLoadingOlderMessages: Boolean,
    isPullRefreshing: Boolean,
    isAwaitingHistoricalPrefix: Boolean,
    isNetworkReachable: Boolean,
    isLowPowerMode: Boolean,
    isVerificationMode: Boolean,
    isCloudSession: Boolean,
    hasAlreadyIdlePreloaded: Boolean,
    failedBeforeStepIndex: Int?,
): Boolean {
    if (!hasSettledInitialScroll ||
        hasAlreadyIdlePreloaded ||
        hiddenPrefixCount > 0 ||
        !hasUnloadedServerHistoryPrefix ||
        firstStepIndex <= 0 ||
        isCascadeStreaming ||
        isLoadingSteps ||
        isLoadingEarlierServerHistory ||
        isLoadingOlderMessages ||
        isPullRefreshing ||
        isAwaitingHistoricalPrefix ||
        !isNetworkReachable ||
        isLowPowerMode ||
        isVerificationMode ||
        isCloudSession
    ) {
        return false
    }
    if (failedBeforeStepIndex != null && failedBeforeStepIndex == firstStepIndex) {
        return false
    }
    return true
}

internal fun shouldAutoLoadEarlierServerHistory(
    hasSettledInitialScroll: Boolean,
    hiddenPrefixCount: Int,
    hasUnloadedServerHistoryPrefix: Boolean,
    firstStepIndex: Int,
    isAutoScrollPinnedToBottom: Boolean,
    firstVisibleItemIndex: Int,
    preloadItemThreshold: Int = CHAT_EARLIER_SERVER_PRELOAD_ITEM_THRESHOLD,
    isLoadingSteps: Boolean,
    isLoadingEarlierServerHistory: Boolean,
    isLoadingOlderMessages: Boolean,
    isPullRefreshing: Boolean,
    isProgrammaticScroll: Boolean,
    isAwaitingHistoricalPrefix: Boolean,
    isNetworkReachable: Boolean,
    failedBeforeStepIndex: Int?,
): Boolean {
    if (!hasSettledInitialScroll ||
        hiddenPrefixCount > 0 ||
        !hasUnloadedServerHistoryPrefix ||
        firstStepIndex <= 0 ||
        isAutoScrollPinnedToBottom ||
        !isNetworkReachable ||
        isLoadingSteps ||
        isLoadingEarlierServerHistory ||
        isLoadingOlderMessages ||
        isPullRefreshing ||
        isProgrammaticScroll ||
        isAwaitingHistoricalPrefix
    ) {
        return false
    }
    if (failedBeforeStepIndex != null && failedBeforeStepIndex == firstStepIndex) {
        return false
    }
    return firstVisibleItemIndex <= preloadItemThreshold.coerceAtLeast(0)
}

internal fun resolveChatTopPrependAnchorId(
    previousContentIds: List<String>,
    newContentIds: List<String>,
    visibleOrderedContentIds: List<String>,
    isAutoScrollPinnedToBottom: Boolean,
): String? {
    if (isAutoScrollPinnedToBottom) return null
    val topVisibleId = visibleOrderedContentIds.firstOrNull() ?: return null
    val oldContentIdx = previousContentIds.indexOf(topVisibleId)
    val newContentIdx = newContentIds.indexOf(topVisibleId)
    if (oldContentIdx < 0 || newContentIdx <= oldContentIdx) return null
    return topVisibleId
}

/**
 * UE07_CHAT_AND_COMPOSER: Primary Cascade Chat screen featuring Material 3 TopAppBar with
 * `•••` overflow menu (Artifacts with diff counts as the first row), trajectory `LazyColumn`,
 * and docked Material 3 `ChatComposer`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CascadeChatScreen(
    coordinator: AntigravityCoreCoordinator,
    onBack: () -> Unit,
    onOpenDiffReview: () -> Unit,
    onOpenPlanReview: () -> Unit,
    onOpenFileDiff: (filePath: String, stepIndex: Int?) -> Unit = { _, _ -> },
    onOpenAddContext: () -> Unit,
    onOpenModelAndMode: () -> Unit,
    onOpenPermissionsPreset: () -> Unit = {},
    onOpenOverview: () -> Unit,
    onOpenArtifact: (dev.antigravity.shared.model.ArtifactSnapshot) -> Unit = {},
    onOpenSideQuestion: () -> Unit,
    onOpenSwarmBoard: () -> Unit,
    onOpenActivityCenter: () -> Unit = {},
    onOpenVoiceMode: () -> Unit = {},
    onOpenCustomizations: () -> Unit = {},
    onOpenConversation: (String) -> Unit = {},
    onOpenAutomation: (AutomationItem) -> Unit = {},
    onEditAutomation: (AutomationItem) -> Unit = {},
    mentionTriggerNonce: Int = 0,
    slashTriggerNonce: Int = 0,
    forceSlashPopupNonce: Int = 0,
    onBiometricPrompt: (title: String, onSuccess: () -> Unit) -> Unit,
    onRetryLoadSteps: () -> Unit = {},
    onLookForComputer: suspend () -> Unit = coordinator::lookForUnsentPageComputer,
    sendScope: CoroutineScope? = null,
    readingPlaceKeeper: ChatReadingPlaceKeeper? = null,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val connectionState by coordinator.connectionState.collectAsStateWithLifecycle()
    val chatScrollGate = remember(coordinator) { ChatScrollLiveUpdateGate() }
    val chatState by remember(coordinator, chatScrollGate) {
        chatScrollGate.gatedFlow(
            source = coordinator.chatState,
            isVerificationMode = { coordinator.isVerificationMode },
        )
    }.collectAsStateWithLifecycle(initialValue = remember(coordinator) { coordinator.chatState.value })
    val workspaceState by coordinator.workspaceStore.state.collectAsStateWithLifecycle()
    val settingsState by coordinator.settingsStore.state.collectAsStateWithLifecycle()
    val orchState by coordinator.orchestrationStore.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val effectiveSendScope = sendScope ?: scope
    val haptics = rememberAntigravityHaptics()

    val activePendingDraft = if (chatState.activeCascadeId.isBlank()) chatState.pendingDraftConversation else null
    val activeCascadeId = if (activePendingDraft != null) "" else chatState.activeCascadeId.ifBlank { "cas-rate-limiter" }
    val draftState = remember(activeCascadeId) { ChatDraftInputState(chatState.draft) }
    val autocompleteState = remember(activeCascadeId) { ChatAutocompleteUiState() }
    val dialogState = remember(activeCascadeId) { ChatDialogUiState() }

    ChatDraftSyncEffects(
        coordinator = coordinator,
        activeCascadeId = activeCascadeId,
        storedDraft = chatState.draft,
        draftState = draftState,
        autocompleteState = autocompleteState,
        mentionTriggerNonce = mentionTriggerNonce,
        slashTriggerNonce = slashTriggerNonce,
        forceSlashPopupNonce = forceSlashPopupNonce,
    )

    val hostSnapshot = rememberChatHeaderAndHostSnapshot(
        coordinator = coordinator,
        connectionState = connectionState,
        workspaceState = workspaceState,
        activePendingDraft = activePendingDraft,
        activeCascadeId = activeCascadeId,
    )
    val isLiveOrPaired = hostSnapshot.isLiveOrPaired
    val activeSummary = hostSnapshot.activeSummary
    val resolvedIsCloud = hostSnapshot.resolvedIsCloud
    val unsentPage = hostSnapshot.unsentPage
    val rawTitle = hostSnapshot.rawTitle
    val headerTitle = hostSnapshot.headerTitle
    val cleanHostLabel = hostSnapshot.cleanHostLabel
    val isActiveSessionHostOnline = hostSnapshot.isActiveSessionHostOnline
    val isUnsentPageSendBlocked = hostSnapshot.isUnsentPageSendBlocked
    val hostNameInSentences = hostSnapshot.hostNameInSentences
    val isCloudRelay = hostSnapshot.isCloudRelay
    val computerLabel = hostSnapshot.computerLabel
    val pairedLocalHosts = hostSnapshot.pairedLocalHosts
    val draftSelectableProjects = hostSnapshot.draftSelectableProjects
    val canReplayQueuedNow = hostSnapshot.canReplayQueuedNow
    val computerName = hostSnapshot.computerName
    val headerHostState = hostSnapshot.headerHostState
    val displayHeaderProject = hostSnapshot.displayHeaderProject
    val headerSubtitle = hostSnapshot.headerSubtitle
    val totalAdditions = hostSnapshot.totalAdditions
    val totalDeletions = hostSnapshot.totalDeletions
    val matchedHostForPopover = hostSnapshot.matchedHostForPopover
    val branchForPopover = hostSnapshot.branchForPopover
    val workspacePathForPopover = hostSnapshot.workspacePathForPopover
    val isHeaderHostOffline = hostSnapshot.isHeaderHostOffline
    val isNoInternetTopLevel = hostSnapshot.isNoInternetTopLevel
    val isOfflinePairedTopLevel = hostSnapshot.isOfflinePairedTopLevel
    val isOfflineReconnectingTopLevel = hostSnapshot.isOfflineReconnectingTopLevel
    val activeComputerId = hostSnapshot.activeComputerId
    val automationsComputer = hostSnapshot.automationsComputer

    var isLookingForComputer by remember(activeCascadeId) { mutableStateOf(false) }
    val lookForComputer: () -> Unit = {
        if (!isLookingForComputer) {
            isLookingForComputer = true
            scope.launch {
                try {
                    onLookForComputer()
                } finally {
                    isLookingForComputer = false
                }
            }
        }
    }

    val storeDisplayItems = chatState.activeDisplayItems
    val rawDisplayItems = remember(
        activeCascadeId,
        chatState.activeTimelineRevision,
        System.identityHashCode(chatState.activeSteps),
        chatState.activeSteps.size,
        System.identityHashCode(storeDisplayItems),
        storeDisplayItems.size,
    ) {
        ChatRawDisplayItems(
            resolveEffectiveDisplayItems(
                steps = chatState.activeSteps,
                storeDisplayItems = storeDisplayItems,
            ),
        )
    }
    val scopedModelCascadeId = activeCascadeId.ifBlank { null }
    val effectiveModelId = settingsState.effectiveModelIdFor(scopedModelCascadeId)
    val effectiveEffort = settingsState.effectiveEffortFor(scopedModelCascadeId)
    val modelPillParts = formatComposerModelPillParts(
        model = settingsState.effectiveModelFor(scopedModelCascadeId),
        selectedEffort = effectiveEffort,
    )
    val activePermissionPreset = settingsState.effectivePermissionPresetFor(
        cascadeId = activeCascadeId,
        isRemote = resolvedIsCloud,
        summaryOverride = activeSummary?.permissionPreset,
    )
    val voiceController = rememberVoiceDictationController()
    val returnPlace = remember(activeCascadeId) { readingPlaceKeeper?.placeFor(activeCascadeId) }
    val isReturningToPlaceState = remember(activeCascadeId) { mutableStateOf(returnPlace != null) }
    val isAutoScrollPinnedToBottomState = remember(activeCascadeId) { mutableStateOf(returnPlace == null) }
    LaunchedEffect(isAutoScrollPinnedToBottomState.value) {
        chatScrollGate.setPinnedToBottom(isAutoScrollPinnedToBottomState.value)
    }
    var userSendScrollNonce by remember(activeCascadeId) { mutableIntStateOf(0) }
    var isForkUnsupported by remember(activeCascadeId, activeSummary?.originInstanceUuid) { mutableStateOf(false) }

    val streamingIdleGrace by coordinator.streamingIdleGraceState.collectAsStateWithLifecycle()
    val isCascadeStreaming = coordinator.isCascadeActivelyStreaming(activeCascadeId)
    val isMidTurnStreaming = coordinator.isMidTurnStreamingForComposer(activeCascadeId)
    val isCascadeStreamingForDisplay = streamingIdleGrace.let {
        coordinator.isCascadeStreamingForDisplay(activeCascadeId)
    }
    val isMidTurnStreamingForDisplay = streamingIdleGrace.let {
        coordinator.isMidTurnStreamingForComposerDisplay(activeCascadeId)
    }
    val pendingOptimisticStepIndices = remember(
        chatState.pendingOptimisticStepIndicesByCascadeId,
        activeCascadeId,
    ) {
        chatState.pendingOptimisticStepIndicesByCascadeId[activeCascadeId].orEmpty()
    }
    val pendingExtraWaitingSteps = rememberSame(remember(
        chatState.activeSteps,
        pendingOptimisticStepIndices,
        chatState.pendingSubagentWaitingStepsByCascadeId,
        activeSummary?.pendingWaitingSteps,
        activeCascadeId,
    ) {
        val mainKeys = CascadeStep.activeMainWaitingSteps(chatState.activeSteps, pendingOptimisticStepIndices)
            .mapTo(HashSet()) { it.waitingInteractionKey }
        val fromChat = chatState.pendingSubagentWaitingStepsByCascadeId[activeCascadeId].orEmpty()
        val fromSummary = activeSummary?.pendingWaitingSteps.orEmpty()
        (fromChat + fromSummary)
            .filter { ws ->
                ws.isWaitingForUser &&
                    !CascadeStep.isResolvedOrSupersededMainWaitingStep(ws, chatState.activeSteps, pendingOptimisticStepIndices) &&
                    (ws.isSubagentWaitingStep || ws.waitingInteractionKey !in mainKeys)
            }
            .distinctBy { it.waitingInteractionKey }
    })
    val pendingSubagentWaitingSteps = remember(pendingExtraWaitingSteps) {
        pendingExtraWaitingSteps.filter { it.isSubagentWaitingStep }
    }
    val allPendingWaitingSteps = rememberSame(remember(
        chatState.activeSteps,
        pendingOptimisticStepIndices,
        pendingExtraWaitingSteps,
    ) {
        (pendingExtraWaitingSteps + CascadeStep.activeMainWaitingSteps(chatState.activeSteps, pendingOptimisticStepIndices))
            .distinctBy { it.waitingInteractionKey }
    })
    val pendingWaitingStep = allPendingWaitingSteps.firstOrNull { !it.asksOnlyForReview }
    val pendingWaitingCount = allPendingWaitingSteps.count { !it.asksOnlyForReview }
    val terminalExpansionOverrides = remember(activeCascadeId) {
        returnPlace?.terminalExpansion ?: mutableStateMapOf<String, Boolean>()
    }

    FailedMessageHaptic(activeCascadeId, chatState.lastFailedSendByCascadeId[activeCascadeId])

    val activeQueuedMessages = rememberSame(remember(orchState.queuedMessages, activeCascadeId, chatState.activeSteps) {
        val queuedHere = orchState.queuedMessagesFor(activeCascadeId)
        if (queuedHere.isEmpty()) return@remember queuedHere
        val activeClientIds = chatState.activeSteps.mapNotNull { it.clientMessageId }.toSet()
        queuedHere.filterNot { queued ->
            val explicitClientId = queued.clientMessageId?.takeIf { it.isNotBlank() }
            (explicitClientId != null && explicitClientId in activeClientIds) ||
                "msg-queued-${queued.id}" in activeClientIds
        }
    })
    val activeEditingQueuedId = orchState.editingQueuedMessageId?.takeIf {
        orchState.isEditingQueuedMessageFor(activeCascadeId)
    }
    val activeUnsentSlots = remember(orchState.unsentQueuedTombstones, activeCascadeId) {
        orchState.unsentTombstonesFor(activeCascadeId).map { tombstone ->
            UnsentQueuedMessageSlot(
                id = tombstone.id,
                item = QueuedMessageItem(
                    id = tombstone.id,
                    text = tombstone.text,
                    attachments = tombstone.attachments,
                    cascadeId = tombstone.cascadeId,
                ),
                originalIndex = tombstone.slotIndex,
            )
        }
    }
    val hasQueuedOutboxSteps = remember(chatState.activeSteps) {
        chatState.activeSteps.any { it.isQueuedInOutbox }
    }
    val hasPendingOrFailedSendForActive = chatState.retryingOutboxByCascadeId.containsKey(activeCascadeId) ||
        chatState.lastFailedSendByCascadeId.containsKey(activeCascadeId) ||
        hasQueuedOutboxSteps

    ChatSessionEffects(
        coordinator = coordinator,
        connectionState = connectionState,
        settingsState = settingsState,
        activeCascadeId = activeCascadeId,
        activeSummary = activeSummary,
        unsentPage = unsentPage,
        isForkingConversation = chatState.isForkingConversation,
        isCascadeStreaming = isCascadeStreaming,
        isHeaderHostOffline = isHeaderHostOffline,
        isActiveSessionHostOnline = isActiveSessionHostOnline,
        resolvedIsCloud = resolvedIsCloud,
        pendingWaitingStep = pendingWaitingStep,
        activeQueuedMessagesCount = activeQueuedMessages.size,
        activeEditingQueuedId = activeEditingQueuedId,
        hasPendingOrFailedSendForActive = hasPendingOrFailedSendForActive,
        effectiveModelId = effectiveModelId,
        effectiveEffort = effectiveEffort,
        activePermissionPreset = activePermissionPreset,
        lastStepOfEndedTurn = chatState.activeSteps.lastOrNull()?.stepIndex
            .takeIf { !isCascadeStreaming && pendingWaitingStep == null && !isHeaderHostOffline },
        automationLosses = workspaceState.automationLosses,
        voiceController = voiceController,
        dialogState = dialogState,
        onForkUnsupportedChanged = { isForkUnsupported = it },
    )

    val turnFoldSession = remember(activeCascadeId) {
        returnPlace?.turnFoldSession ?: ChatTurnFoldSession(
            syncItemBudget = if (coordinator.isVerificationMode) {
                Int.MAX_VALUE
            } else {
                ChatTurnFoldSession.DEFAULT_SYNC_ITEM_BUDGET
            },
        )
    }
    var turnFoldRevision by remember(activeCascadeId) { mutableIntStateOf(0) }
    val isTurnOpenOnHost = remember(rawDisplayItems, activeSummary?.status) {
        when (activeSummary?.status) {
            CortexStepStatus.IN_PROGRESS,
            CortexStepStatus.PENDING,
            CortexStepStatus.WAITING,
            CortexStepStatus.BLOCKED,
            -> when (CascadeStep.latestTurnTerminalStatus(chatState.activeSteps)) {
                CortexStepStatus.ERROR, CortexStepStatus.CANCELLED -> false
                else -> true
            }
            else -> false
        }
    }
    val isTrailingTurnActive = isCascadeStreamingForDisplay ||
        isCascadeStreaming ||
        pendingWaitingStep != null ||
        isTurnOpenOnHost ||
        (coordinator.isVerificationMode &&
            (rawDisplayItems.items.lastOrNull() as? CascadeDisplayItem.EvidenceGroup)?.isRunningWork == true)
    val displayItems = remember(
        turnFoldSession,
        rawDisplayItems,
        isTrailingTurnActive,
        isOfflineReconnectingTopLevel,
        turnFoldRevision,
    ) {
        turnFoldSession.resolve(
            items = rawDisplayItems.items,
            isTrailingTurnActive = isTrailingTurnActive,
            isConnectionLost = isOfflineReconnectingTopLevel,
            isReaderAtTail = Snapshot.withoutReadObservation { isAutoScrollPinnedToBottomState.value },
            isGroupOpen = { groupId -> groupId in chatState.expandedEvidenceGroupIds },
        )
    }
    val pendingTurnFolds = turnFoldSession.pendingTurns
    if (pendingTurnFolds.isNotEmpty()) {
        LaunchedEffect(turnFoldSession, pendingTurnFolds) {
            val foldedTurns = withContext(Dispatchers.Default) { pendingTurnFolds.map { it.fold() } }
            turnFoldSession.install(foldedTurns)
            turnFoldRevision += 1
        }
    }
    val isBrandNewEmptyTopLevel = activeCascadeId.startsWith("cascade-new-") ||
        (activeSummary == null && chatState.activeSteps.isEmpty()) ||
        (activeSummary != null &&
            activeSummary.stepCount == 0 &&
            activeSummary.needsTitleHydration &&
            chatState.activeSteps.isEmpty())
    val latestForkableStepIndex by remember(coordinator.isVerificationMode, resolvedIsCloud, isCascadeStreaming, isForkUnsupported) {
        derivedStateOf {
            if (coordinator.isVerificationMode || isForkUnsupported) {
                null
            } else {
                chatState.activeSteps.lastOrNull { step ->
                    canForkAssistantStep(
                        step = step,
                        isCloudConversation = resolvedIsCloud,
                        isStepActivelyStreaming = isCascadeStreaming &&
                            (step.status == CortexStepStatus.IN_PROGRESS || step.status == CortexStepStatus.PENDING),
                    )
                }?.stepIndex
            }
        }
    }
    val lastQuestions by remember(activeCascadeId) {
        derivedStateOf {
            chatState.activeSteps.asReversed().asSequence()
                .mapNotNull { it.userInput?.trim()?.takeIf(String::isNotEmpty) }
                .take(2)
                .toList()
                .asReversed()
        }
    }
    val longTextLineLimit = LongTextDeviceThreshold.rememberLimit()

    val hideKeyboard: () -> Unit = {
        keyboardController?.hide()
        focusManager.clearFocus()
    }
    val pinAndScrollForSend: () -> Unit = {
        isAutoScrollPinnedToBottomState.value = true
        userSendScrollNonce += 1
    }
    val onFork: (Int, ForkConversationTarget) -> Unit = { atStepIndex, target ->
        forkChatConversation(
            coordinator = coordinator,
            scope = scope,
            haptics = haptics,
            activeCascadeId = activeCascadeId,
            activeSummary = activeSummary,
            resolvedIsCloud = resolvedIsCloud,
            atStepIndex = atStepIndex,
            target = target,
            onOpenConversation = onOpenConversation,
        )
    }
    val onEditFailedSend: () -> Unit = {
        editChatFailedSend(
            coordinator = coordinator,
            scope = scope,
            activeCascadeId = activeCascadeId,
            activeEditingQueuedId = activeEditingQueuedId,
            draftState = draftState,
            onBack = onBack,
        )
    }
    val onDispatchWaitingDecision: (CascadeStep, InteractionDecision, String?) -> Unit = { step, decision, feedback ->
        dispatchChatWaitingInteractionDecision(
            coordinator = coordinator,
            scope = scope,
            effectiveSendScope = effectiveSendScope,
            haptics = haptics,
            activeCascadeId = activeCascadeId,
            activeSummary = activeSummary,
            resolvedIsCloud = resolvedIsCloud,
            effectiveModelId = effectiveModelId,
            effectiveEffort = effectiveEffort,
            activePermissionPreset = activePermissionPreset,
            draftState = draftState,
            step = step,
            decision = decision,
            denialFeedback = feedback,
            onPinAndScrollForSend = pinAndScrollForSend,
            onRetryLoadSteps = onRetryLoadSteps,
        )
    }

    Box(modifier = modifier.fillMaxSize()) {
        CompositionLocalProvider(
            LocalOpenLongTextViewer provides { presentation ->
                dialogState.activeLongTextPresentation = presentation
            },
            LocalOpenMessageTextSelection provides { presentation ->
                dialogState.activeMessageTextSelection = presentation
            },
        ) {
            val topBarHeight = remember { mutableIntStateOf(0) }
            val chatLoadRetry = rememberChatLoadRetry(coordinator.chatState, activeCascadeId)
            Scaffold(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.canvasObsidian),
                containerColor = colors.canvasObsidian,
                topBar = {
                    ChatTopBarSection(
                        coordinator = coordinator,
                        headerTitle = headerTitle,
                        rawTitle = rawTitle,
                        hasUnsentPage = unsentPage != null,
                        headerSubtitle = headerSubtitle,
                        displayHeaderProject = displayHeaderProject,
                        computerName = computerName,
                        branchForPopover = branchForPopover,
                        resolvedIsCloud = resolvedIsCloud,
                        headerHostState = headerHostState,
                        activeCascadeId = activeCascadeId,
                        activePendingDraft = activePendingDraft,
                        activeSummary = activeSummary,
                        activeHost = connectionState.activeHost,
                        totalAdditions = totalAdditions,
                        totalDeletions = totalDeletions,
                        latestForkableStepIndex = latestForkableStepIndex,
                        isCascadeStreamingForDisplay = isCascadeStreamingForDisplay,
                        dialogState = dialogState,
                        onTopBarHeightChanged = { topBarHeight.intValue = it },
                        onBack = onBack,
                        onOpenOverview = onOpenOverview,
                        onOpenActivityCenter = onOpenActivityCenter,
                        onFork = onFork,
                    )
                },
                bottomBar = {
                    ChatBottomBarSection(
                        coordinator = coordinator,
                        connectionState = connectionState,
                        chatState = chatState,
                        chatLoadRetry = chatLoadRetry,
                        activeCascadeId = activeCascadeId,
                        activePendingDraft = activePendingDraft,
                        unsentPage = unsentPage,
                        activeSummary = activeSummary,
                        displayItems = displayItems,
                        lastQuestions = lastQuestions,
                        pendingWaitingStep = pendingWaitingStep,
                        pendingWaitingCount = pendingWaitingCount,
                        resolvedIsCloud = resolvedIsCloud,
                        isUnsentPageSendBlocked = isUnsentPageSendBlocked,
                        isHeaderHostOffline = isHeaderHostOffline,
                        isNoInternetTopLevel = isNoInternetTopLevel,
                        isOfflinePairedTopLevel = isOfflinePairedTopLevel,
                        isOfflineReconnectingTopLevel = isOfflineReconnectingTopLevel,
                        isCloudRelay = isCloudRelay,
                        hostNameInSentences = hostNameInSentences,
                        computerLabel = computerLabel,
                        displayHeaderProject = displayHeaderProject,
                        branchForPopover = branchForPopover,
                        pairedLocalHosts = pairedLocalHosts,
                        draftSelectableProjects = draftSelectableProjects,
                        activePermissionPreset = activePermissionPreset,
                        modelPillParts = modelPillParts,
                        voiceController = voiceController,
                        isCascadeStreamingForDisplay = isCascadeStreamingForDisplay,
                        isMidTurnStreamingForDisplay = isMidTurnStreamingForDisplay,
                        attachedComposerChips = workspaceState.attachedComposerChips,
                        activeEditingQueuedId = activeEditingQueuedId,
                        draftState = draftState,
                        autocompleteState = autocompleteState,
                        dialogState = dialogState,
                        topBarHeightProvider = { topBarHeight.intValue },
                        haptics = haptics,
                        scope = scope,
                        effectiveSendScope = effectiveSendScope,
                        onHideKeyboard = hideKeyboard,
                        onBack = onBack,
                        onOpenAddContext = onOpenAddContext,
                        onOpenModelAndMode = onOpenModelAndMode,
                        onRetryLoadSteps = onRetryLoadSteps,
                        onPinAndScrollForSend = pinAndScrollForSend,
                        onEditFailedSend = onEditFailedSend,
                        onCancelQueuedEdit = { cancelEditingChatQueued(coordinator, draftState) },
                        onConfirmQueuedEdit = { confirmEditingChatQueued(coordinator, activeEditingQueuedId, draftState) },
                        onDispatchWaitingDecision = onDispatchWaitingDecision,
                        onSubmitDraft = { strategyOverride ->
                            submitChatComposerDraft(
                                coordinator = coordinator,
                                scope = scope,
                                effectiveSendScope = effectiveSendScope,
                                haptics = haptics,
                                voiceController = voiceController,
                                activePendingDraft = activePendingDraft,
                                activeCascadeId = activeCascadeId,
                                activeSummary = activeSummary,
                                resolvedIsCloud = resolvedIsCloud,
                                isLiveOrPaired = isLiveOrPaired,
                                isUnsentPageSendBlocked = isUnsentPageSendBlocked,
                                isMidTurnStreaming = isMidTurnStreaming,
                                pendingWaitingStep = pendingWaitingStep,
                                effectiveModelId = effectiveModelId,
                                effectiveEffort = effectiveEffort,
                                activePermissionPreset = activePermissionPreset,
                                draftState = draftState,
                                autocompleteState = autocompleteState,
                                dialogState = dialogState,
                                strategyOverride = strategyOverride,
                                onHideKeyboard = hideKeyboard,
                                onOpenModelAndMode = onOpenModelAndMode,
                                onOpenPermissionsPreset = onOpenPermissionsPreset,
                                onOpenConversation = onOpenConversation,
                                onPinAndScrollForSend = pinAndScrollForSend,
                                onRetryLoadSteps = onRetryLoadSteps,
                            )
                        },
                    )
                },
            ) { innerPadding ->
                ChatScreenBodyCanvas(
                    innerPadding = innerPadding,
                    coordinator = coordinator,
                    chatLoadRetry = chatLoadRetry,
                    connectionState = connectionState,
                    chatState = chatState,
                    settingsState = settingsState,
                    workspaceState = workspaceState,
                    activeCascadeId = activeCascadeId,
                    activePendingDraft = activePendingDraft,
                    unsentPage = unsentPage,
                    activeSummary = activeSummary,
                    displayItems = displayItems,
                    turnFoldSession = turnFoldSession,
                    returnPlace = returnPlace,
                    chatScrollGate = chatScrollGate,
                    isReturningToPlaceState = isReturningToPlaceState,
                    isAutoScrollPinnedToBottomState = isAutoScrollPinnedToBottomState,
                    userSendScrollNonce = userSendScrollNonce,
                    isCascadeStreaming = isCascadeStreaming,
                    isCascadeStreamingForDisplay = isCascadeStreamingForDisplay,
                    isNoInternetTopLevel = isNoInternetTopLevel,
                    isBrandNewEmptyTopLevel = isBrandNewEmptyTopLevel,
                    isOfflineReconnectingTopLevel = isOfflineReconnectingTopLevel,
                    isActiveSessionHostOnline = isActiveSessionHostOnline,
                    isUnsentPageSendBlocked = isUnsentPageSendBlocked,
                    isLookingForComputer = isLookingForComputer,
                    resolvedIsCloud = resolvedIsCloud,
                    isCloudRelay = isCloudRelay,
                    isForkUnsupported = isForkUnsupported,
                    canReplayQueuedNow = canReplayQueuedNow,
                    hostNameInSentences = hostNameInSentences,
                    cleanHostLabel = cleanHostLabel,
                    computerLabel = computerLabel,
                    computerName = computerName,
                    pairedLocalHostCount = pairedLocalHosts.size,
                    matchedHostForPopover = matchedHostForPopover,
                    pendingWaitingStep = pendingWaitingStep,
                    allPendingWaitingSteps = allPendingWaitingSteps,
                    pendingSubagentWaitingSteps = pendingSubagentWaitingSteps,
                    pendingOptimisticStepIndices = pendingOptimisticStepIndices,
                    activeQueuedMessages = activeQueuedMessages,
                    activeEditingQueuedId = activeEditingQueuedId,
                    activeUnsentSlots = activeUnsentSlots,
                    automationsComputer = automationsComputer,
                    activeComputerId = activeComputerId,
                    effectiveModelId = effectiveModelId,
                    effectiveEffort = effectiveEffort,
                    activePermissionPreset = activePermissionPreset,
                    longTextLineLimit = longTextLineLimit,
                    terminalExpansionOverrides = terminalExpansionOverrides,
                    readingPlaceKeeper = readingPlaceKeeper,
                    draftState = draftState,
                    autocompleteState = autocompleteState,
                    dialogState = dialogState,
                    scope = scope,
                    onHideKeyboard = hideKeyboard,
                    onLookForComputer = lookForComputer,
                    onPinAndScrollForSend = pinAndScrollForSend,
                    onOpenPlanReview = onOpenPlanReview,
                    onOpenDiffReview = onOpenDiffReview,
                    onOpenOverview = onOpenOverview,
                    onOpenArtifact = onOpenArtifact,
                    onOpenFileDiff = onOpenFileDiff,
                    onOpenModelAndMode = onOpenModelAndMode,
                    onOpenPermissionsPreset = onOpenPermissionsPreset,
                    onOpenCustomizations = onOpenCustomizations,
                    onOpenSwarmBoard = onOpenSwarmBoard,
                    onOpenActivityCenter = onOpenActivityCenter,
                    onOpenConversation = onOpenConversation,
                    onOpenAutomation = onOpenAutomation,
                    onEditAutomation = onEditAutomation,
                    onRetryLoadSteps = onRetryLoadSteps,
                    onBack = onBack,
                    onEditFailedSend = onEditFailedSend,
                    onFork = onFork,
                    onDispatchWaitingDecision = { step, decision -> onDispatchWaitingDecision(step, decision, null) },
                    onBeginEditingQueued = { queued ->
                        beginEditingChatQueued(coordinator, activeEditingQueuedId, draftState, queued)
                    },
                    onRestoreBoxFromBeforeEditing = { restoreChatBoxFromBeforeEditing(coordinator, draftState) },
                    onSendAllQueuedNow = {
                        sendAllChatQueuedNow(
                            coordinator = coordinator,
                            effectiveSendScope = effectiveSendScope,
                            activeCascadeId = activeCascadeId,
                            activeSummary = activeSummary,
                            resolvedIsCloud = resolvedIsCloud,
                            effectiveModelId = effectiveModelId,
                            effectiveEffort = effectiveEffort,
                            activePermissionPreset = activePermissionPreset,
                            onPinAndScrollForSend = pinAndScrollForSend,
                        )
                    },
                )
            }

            ChatScreenDialogsAndSheets(
                coordinator = coordinator,
                connectionState = connectionState,
                chatState = chatState,
                activeCascadeId = activeCascadeId,
                activeSummary = activeSummary,
                unsentPage = unsentPage,
                resolvedIsCloud = resolvedIsCloud,
                isCloudRelay = isCloudRelay,
                hostNameInSentences = hostNameInSentences,
                computerName = computerName,
                displayHeaderProject = displayHeaderProject,
                workspacePathForPopover = workspacePathForPopover,
                branchForPopover = branchForPopover,
                matchedHostForPopover = matchedHostForPopover,
                longTextLineLimit = longTextLineLimit,
                draftState = draftState,
                dialogState = dialogState,
                scope = scope,
                onRetryLoadSteps = onRetryLoadSteps,
                onBack = onBack,
            )
        }

        ChatLongTextOverlays(
            coordinator = coordinator,
            longTextLineLimit = longTextLineLimit,
            draftState = draftState,
            dialogState = dialogState,
        )
    }
}

@Composable
private fun ChatDraftSyncEffects(
    coordinator: AntigravityCoreCoordinator,
    activeCascadeId: String,
    storedDraft: ComposerDraft,
    draftState: ChatDraftInputState,
    autocompleteState: ChatAutocompleteUiState,
    mentionTriggerNonce: Int,
    slashTriggerNonce: Int,
    forceSlashPopupNonce: Int,
) {
    LaunchedEffect(storedDraft) {
        val currentStored = coordinator.chatState.value.draft
        if (currentStored == draftState.ownStoredDraft) return@LaunchedEffect
        draftState.ownStoredDraft = null
        if (currentStored != draftState.draft) {
            draftState.updateDraft(currentStored)
            draftState.hasPendingLocalEdit = false
        }
    }
    ComposedOnItsOwn {
        LaunchedEffect(draftState.draft, coordinator.isVerificationMode) {
            val currentStored = coordinator.chatState.value.draft
            if (draftState.draft == currentStored) {
                draftState.hasPendingLocalEdit = false
                return@LaunchedEffect
            }
            if (!draftState.hasPendingLocalEdit) {
                draftState.updateDraft(currentStored)
                return@LaunchedEffect
            }
            if (draftState.draft.isEmpty || coordinator.isVerificationMode) {
                draftState.storeLocalDraft(coordinator)
                draftState.hasPendingLocalEdit = false
            } else {
                delay(180)
                if (coordinator.chatState.value.activeCascadeId == activeCascadeId &&
                    draftState.draft != coordinator.chatState.value.draft
                ) {
                    draftState.storeLocalDraft(coordinator)
                }
                draftState.hasPendingLocalEdit = false
            }
        }
    }
    DisposableEffect(activeCascadeId) {
        onDispose {
            if (draftState.hasPendingLocalEdit &&
                coordinator.chatState.value.activeCascadeId == activeCascadeId &&
                draftState.draft != coordinator.chatState.value.draft
            ) {
                coordinator.chatStore.setDraft(draftState.draft)
            }
        }
    }
    LaunchedEffect(mentionTriggerNonce) {
        if (mentionTriggerNonce > 0) {
            autocompleteState.isMentionPopupDismissed = false
            autocompleteState.isSlashPopupForced = false
        }
    }
    LaunchedEffect(slashTriggerNonce) {
        if (slashTriggerNonce > 0) {
            autocompleteState.isSlashPopupDismissed = false
            autocompleteState.isMentionPopupDismissed = true
        }
    }
    LaunchedEffect(forceSlashPopupNonce) {
        if (forceSlashPopupNonce > 0) {
            autocompleteState.isSlashPopupDismissed = false
            autocompleteState.isMentionPopupDismissed = true
            autocompleteState.isSlashPopupForced = true
        }
    }
}

@Composable
private fun ChatSessionEffects(
    coordinator: AntigravityCoreCoordinator,
    connectionState: ConnectionState,
    settingsState: SettingsState,
    activeCascadeId: String,
    activeSummary: CascadeSummary?,
    unsentPage: PendingDraftConversation?,
    isForkingConversation: Boolean,
    isCascadeStreaming: Boolean,
    isHeaderHostOffline: Boolean,
    isActiveSessionHostOnline: Boolean,
    resolvedIsCloud: Boolean,
    pendingWaitingStep: CascadeStep?,
    activeQueuedMessagesCount: Int,
    activeEditingQueuedId: String?,
    hasPendingOrFailedSendForActive: Boolean,
    effectiveModelId: String,
    effectiveEffort: ThinkingEffortLevel,
    activePermissionPreset: AgentPermissionPreset,
    lastStepOfEndedTurn: Int?,
    automationLosses: Int,
    voiceController: VoiceDictationController,
    dialogState: ChatDialogUiState,
    onForkUnsupportedChanged: (Boolean) -> Unit,
) {
    LaunchedEffect(
        activeCascadeId,
        activeSummary?.originInstanceUuid,
        connectionState.isConnected,
        isForkingConversation,
    ) {
        val client = coordinator.connectionStore.activeClient()
        onForkUnsupportedChanged(
            client?.capabilityProfile(activeSummary?.originInstanceUuid)
                ?.isMethodKnownUnsupported("ForkConversation") == true,
        )
    }
    LaunchedEffect(activeCascadeId) {
        voiceController.stopRecording()
    }
    LaunchedEffect(
        unsentPage != null,
        connectionState.hasPairedBackend,
        connectionState.isDeviceNetworkReachable,
    ) {
        if (unsentPage != null &&
            !coordinator.isVerificationMode &&
            connectionState.hasPairedBackend &&
            connectionState.isDeviceNetworkReachable &&
            connectionState.activeHost?.channel == RemoteConnectionChannel.CLOUD_RELAY
        ) {
            try {
                coordinator.refreshAvailableRelayHostsIfStale(
                    minIntervalMs = 3_000L,
                    verifyEndToEnd = false,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
    }
    LaunchedEffect(pendingWaitingStep?.waitingInteractionKey) {
        if (pendingWaitingStep == null) {
            dialogState.isDockedApprovalExpanded = false
        }
    }
    LaunchedEffect(
        activeCascadeId,
        isCascadeStreaming,
        pendingWaitingStep != null,
        activeSummary?.status,
        isActiveSessionHostOnline,
        connectionState.isDeviceNetworkReachable,
        activeQueuedMessagesCount,
        activeEditingQueuedId,
        hasPendingOrFailedSendForActive,
    ) {
        if (coordinator.isVerificationMode) return@LaunchedEffect
        if (activeEditingQueuedId != null) return@LaunchedEffect
        if (activeCascadeId.isBlank() || isCascadeStreaming || !connectionState.isDeviceNetworkReachable) return@LaunchedEffect
        if (hasPendingOrFailedSendForActive || coordinator.chatStore.hasInFlightSend(activeCascadeId)) return@LaunchedEffect
        if (pendingWaitingStep != null ||
            activeSummary?.status == CortexStepStatus.WAITING ||
            activeSummary?.status == CortexStepStatus.BLOCKED ||
            activeSummary?.status == CortexStepStatus.PENDING ||
            activeSummary?.status == CortexStepStatus.ERROR
        ) return@LaunchedEffect
        if (connectionState.hasPairedBackend && !isActiveSessionHostOnline) return@LaunchedEffect
        if (activeQueuedMessagesCount > 0) {
            try {
                coordinator.flushNextQueuedMessageIfIdle(
                    cascadeId = activeCascadeId,
                    workspaceUri = activeSummary?.workspaceUri.orEmpty(),
                    modelId = effectiveModelId,
                    effort = effectiveEffort,
                    mode = settingsState.selectedMode,
                    agentPersona = settingsState.selectedAgentPersona,
                    isCloud = resolvedIsCloud,
                    cloudProjectId = activeSummary?.cloudProjectId,
                    permissionPreset = activePermissionPreset,
                    instanceUuidOverride = activeSummary?.originInstanceUuid,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
    }
    LaunchedEffect(activeCascadeId, lastStepOfEndedTurn, automationLosses) {
        if (lastStepOfEndedTurn != null) coordinator.readAutomationsNamedInReplies(activeCascadeId)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatScreenBodyCanvas(
    innerPadding: PaddingValues,
    coordinator: AntigravityCoreCoordinator,
    chatLoadRetry: ChatLoadRetry,
    connectionState: ConnectionState,
    chatState: CascadeChatState,
    settingsState: SettingsState,
    workspaceState: WorkspaceAndAutomationState,
    activeCascadeId: String,
    activePendingDraft: PendingDraftConversation?,
    unsentPage: PendingDraftConversation?,
    activeSummary: CascadeSummary?,
    displayItems: List<CascadeDisplayItem>,
    turnFoldSession: ChatTurnFoldSession,
    returnPlace: ChatReadingPlace?,
    chatScrollGate: ChatScrollLiveUpdateGate,
    isReturningToPlaceState: MutableState<Boolean>,
    isAutoScrollPinnedToBottomState: MutableState<Boolean>,
    userSendScrollNonce: Int,
    isCascadeStreaming: Boolean,
    isCascadeStreamingForDisplay: Boolean,
    isNoInternetTopLevel: Boolean,
    isBrandNewEmptyTopLevel: Boolean,
    isOfflineReconnectingTopLevel: Boolean,
    isActiveSessionHostOnline: Boolean,
    isUnsentPageSendBlocked: Boolean,
    isLookingForComputer: Boolean,
    resolvedIsCloud: Boolean,
    isCloudRelay: Boolean,
    isForkUnsupported: Boolean,
    canReplayQueuedNow: Boolean,
    hostNameInSentences: String,
    cleanHostLabel: String,
    computerLabel: String,
    computerName: String,
    pairedLocalHostCount: Int,
    matchedHostForPopover: RemoteHostInstance?,
    pendingWaitingStep: CascadeStep?,
    allPendingWaitingSteps: List<CascadeStep>,
    pendingSubagentWaitingSteps: List<CascadeStep>,
    pendingOptimisticStepIndices: Set<Int>,
    activeQueuedMessages: List<QueuedMessageItem>,
    activeEditingQueuedId: String?,
    activeUnsentSlots: List<UnsentQueuedMessageSlot>,
    automationsComputer: String?,
    activeComputerId: String?,
    effectiveModelId: String,
    effectiveEffort: ThinkingEffortLevel,
    activePermissionPreset: AgentPermissionPreset,
    longTextLineLimit: Int,
    terminalExpansionOverrides: SnapshotStateMap<String, Boolean>,
    readingPlaceKeeper: ChatReadingPlaceKeeper?,
    draftState: ChatDraftInputState,
    autocompleteState: ChatAutocompleteUiState,
    dialogState: ChatDialogUiState,
    scope: CoroutineScope,
    onHideKeyboard: () -> Unit,
    onLookForComputer: () -> Unit,
    onPinAndScrollForSend: () -> Unit,
    onOpenPlanReview: () -> Unit,
    onOpenDiffReview: () -> Unit,
    onOpenOverview: () -> Unit,
    onOpenArtifact: (dev.antigravity.shared.model.ArtifactSnapshot) -> Unit,
    onOpenFileDiff: (String, Int?) -> Unit,
    onOpenModelAndMode: () -> Unit,
    onOpenPermissionsPreset: () -> Unit,
    onOpenCustomizations: () -> Unit,
    onOpenSwarmBoard: () -> Unit,
    onOpenActivityCenter: () -> Unit,
    onOpenConversation: (String) -> Unit,
    onOpenAutomation: (AutomationItem) -> Unit,
    onEditAutomation: (AutomationItem) -> Unit,
    onRetryLoadSteps: () -> Unit,
    onBack: () -> Unit,
    onEditFailedSend: () -> Unit,
    onFork: (Int, ForkConversationTarget) -> Unit,
    onDispatchWaitingDecision: (CascadeStep, InteractionDecision) -> Unit,
    onBeginEditingQueued: (QueuedMessageItem) -> Unit,
    onRestoreBoxFromBeforeEditing: () -> Unit,
    onSendAllQueuedNow: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val pagingState = rememberChatHistoryPagingState(
        coordinator = coordinator,
        activeCascadeId = activeCascadeId,
        returnPlace = returnPlace,
        chatScrollGate = chatScrollGate,
        scope = scope,
        isAutoScrollPinnedToBottomProvider = { isAutoScrollPinnedToBottomState.value },
        setAutoScrollPinnedToBottom = { isAutoScrollPinnedToBottomState.value = it },
    )
    val pagingSnapshot = computeChatPagingDerivedSnapshot(
        pagingState = pagingState,
        coordinator = coordinator,
        connectionState = connectionState,
        chatState = chatState,
        activeCascadeId = activeCascadeId,
        activePendingDraft = activePendingDraft,
        activeSummary = activeSummary,
        displayItems = displayItems,
        allPendingWaitingSteps = allPendingWaitingSteps,
        pendingOptimisticStepIndices = pendingOptimisticStepIndices,
        isCascadeStreaming = isCascadeStreaming,
        isActiveSessionHostOnline = isActiveSessionHostOnline,
        isAutoScrollPinnedToBottom = isAutoScrollPinnedToBottomState.value,
    )

    val timeoutSince = chatState.stepReadTimeoutSinceMs
    val delayedRead by produceState(false, activeCascadeId, timeoutSince) {
        value = false
        if (timeoutSince != null) {
            delay((UeSpec.Wait.WAY_OUT - (System.currentTimeMillis() - timeoutSince)).coerceIn(0L, UeSpec.Wait.WAY_OUT))
            value = true
        }
    }
    val floatingPillKind = resolveAndroidChatFloatingPillKind(
        isPullRefreshing = pagingState.isPullRefreshing,
        isOfflineReconnectingTopLevel = isOfflineReconnectingTopLevel,
        hasPendingDraft = activePendingDraft != null,
        isVerificationMode = coordinator.isVerificationMode,
        isUnsentLocalDraft = pagingSnapshot.isUnsentLocalDraft,
        hasPairedOrConnectedBackend = connectionState.hasPairedBackend || connectionState.isConnected,
        isConnected = connectionState.isConnected,
        isConnecting = connectionState.isConnecting,
        isLoadingInitialChat = chatState.isLoadingInitialChat,
        isSyncingLatestSteps = chatState.isSyncingLatestSteps,
        isCascadeStreaming = isCascadeStreaming,
        hasPendingWaitingStep = pendingWaitingStep != null,
        hasDisplayItems = displayItems.isNotEmpty(),
        isAwaitingHistoricalPrefix = pagingSnapshot.isAwaitingHistoricalPrefix,
        isReadDelayed = delayedRead && timeoutSince != null && activeCascadeId !in chatState.lastFailedSendByCascadeId,
        isSendingActiveMessage = activeCascadeId in chatState.inFlightSendCascadeIds,
    )
    val chatLoadProblem = chatLoadRetry.retried ?: chatState.stepLoadErrorText
        ?.takeIf { it.isNotBlank() }
        ?.let { ChatLoadProblem(failure = chatState.stepLoadFailure, text = it) }
    val isShowingHistoryLoadPill = floatingPillKind != AndroidChatFloatingPillKind.NONE &&
        chatLoadRetry.retried == null

    KeyboardFriendlyBox(
        modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)
            .pullToRefresh(
                isRefreshing = pagingState.isPullRefreshing,
                state = pagingState.pullRefreshState,
                enabled = pagingSnapshot.pullToRefreshPolicy.isRefreshControlEnabled,
                onRefresh = pagingState::triggerPullRefresh,
            )
            .testTag("chat-pull-refresh"),
    ) { chatCanvasHeightPx ->
        val activeFailedSend = chatState.lastFailedSendByCascadeId[activeCascadeId]
        val isOfflineReconnecting = isOfflineReconnectingTopLevel

        val hadEmptyCanvasBeforeContentState = remember(activeCascadeId) {
            mutableStateOf(displayItems.isEmpty())
        }
        val readStepsAgain: () -> Unit = {
            coordinator.chatStore.clearStepLoadError()
            onRetryLoadSteps()
        }
        val offlineRetry = rememberPageRetry(coordinator, activeCascadeId)
        val isOfflineCardShown = displayItems.isEmpty() && (isOfflineReconnecting || offlineRetry.isRunning)
        val firstLoad = rememberPocketIonLoadingState(
            isLoading = displayItems.isEmpty() &&
                unsentPage == null &&
                isShowingHistoryLoadPill &&
                chatLoadProblem == null &&
                !isOfflineCardShown,
            of = activeCascadeId,
        )
        val isUnwrittenConversation = unsentPage == null &&
            !coordinator.isVerificationMode &&
            !isShowingHistoryLoadPill &&
            !isOfflineReconnecting &&
            activeFailedSend == null &&
            chatLoadProblem == null &&
            (activeSummary?.stepCount ?: 0) == 0 &&
            (isBrandNewEmptyTopLevel || !(connectionState.hasPairedBackend || connectionState.isConnected))
        val hasNewPageMiddle = displayItems.isEmpty() && (unsentPage != null || isUnwrittenConversation)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (firstLoad.isComingIn) {
                        Modifier.graphicsLayer { alpha = firstLoad.contentAlpha }
                    } else {
                        Modifier
                    },
                )
                .antigravityDismissKeyboardOnTap(enabled = !autocompleteState.isAutocompleteVisible),
        ) {
            if (hasNewPageMiddle) {
                // Rendered by ChatUnsentNewPageMiddleHost below so it can fade out cleanly.
            } else if (firstLoad.isWaiting && displayItems.isEmpty()) {
                // Rendered by ChatFirstLoadBars below.
            } else if (displayItems.isEmpty()) {
                ChatEmptyOrErrorCanvas(
                    coordinator = coordinator,
                    connectionState = connectionState,
                    activeCascadeId = activeCascadeId,
                    activeFailedSend = activeFailedSend,
                    isShowingHistoryLoadPill = isShowingHistoryLoadPill,
                    isOfflineCardShown = isOfflineCardShown,
                    isNoInternet = isNoInternetTopLevel,
                    isActiveSessionHostOnline = isActiveSessionHostOnline,
                    isBrandNewEmpty = isBrandNewEmptyTopLevel,
                    hasActiveSteps = chatState.activeSteps.isNotEmpty(),
                    knownStepCount = activeSummary?.stepCount ?: 0,
                    chatLoadProblem = chatLoadProblem,
                    chatLoadRetry = chatLoadRetry,
                    offlineRetry = offlineRetry,
                    computerName = computerName,
                    hostNameInSentences = hostNameInSentences,
                    isCloudRelay = isCloudRelay,
                    scope = scope,
                    onEditFailedSend = onEditFailedSend,
                    onPinAndScrollForSend = onPinAndScrollForSend,
                    onRetryLoadSteps = onRetryLoadSteps,
                    onReadStepsAgain = readStepsAgain,
                    onBack = onBack,
                )
            } else {
                ChatTimelineListContent(
                    coordinator = coordinator,
                    connectionState = connectionState,
                    chatState = chatState,
                    activeCascadeId = activeCascadeId,
                    activePendingDraft = activePendingDraft,
                    activeSummary = activeSummary,
                    displayItems = displayItems,
                    pagingState = pagingState,
                    pagingSnapshot = pagingSnapshot,
                    turnFoldSession = turnFoldSession,
                    returnPlace = returnPlace,
                    isReturningToPlaceState = isReturningToPlaceState,
                    isAutoScrollPinnedToBottomState = isAutoScrollPinnedToBottomState,
                    hadEmptyCanvasBeforeContentState = hadEmptyCanvasBeforeContentState,
                    userSendScrollNonce = userSendScrollNonce,
                    isUnderBars = firstLoad.isWaiting,
                    isCascadeStreaming = isCascadeStreaming,
                    isCascadeStreamingForDisplay = isCascadeStreamingForDisplay,
                    isOfflineReconnecting = isOfflineReconnecting,
                    isNoInternet = isNoInternetTopLevel,
                    isActiveSessionHostOnline = isActiveSessionHostOnline,
                    resolvedIsCloud = resolvedIsCloud,
                    isCloudRelay = isCloudRelay,
                    isForkUnsupported = isForkUnsupported,
                    canReplayQueuedNow = canReplayQueuedNow,
                    hostNameInSentences = hostNameInSentences,
                    cleanHostLabel = cleanHostLabel,
                    computerName = computerName,
                    matchedHostForPopover = matchedHostForPopover,
                    pendingWaitingStep = pendingWaitingStep,
                    pendingSubagentWaitingSteps = pendingSubagentWaitingSteps,
                    pendingOptimisticStepIndices = pendingOptimisticStepIndices,
                    activeQueuedMessages = activeQueuedMessages,
                    activeEditingQueuedId = activeEditingQueuedId,
                    activeUnsentSlots = activeUnsentSlots,
                    automations = workspaceState.automations,
                    automationsComputer = automationsComputer,
                    activeComputerId = activeComputerId,
                    effectiveModelId = effectiveModelId,
                    effectiveEffort = effectiveEffort,
                    activePermissionPreset = activePermissionPreset,
                    longTextLineLimit = longTextLineLimit,
                    terminalExpansionOverrides = terminalExpansionOverrides,
                    readingPlaceKeeper = readingPlaceKeeper,
                    draftState = draftState,
                    dialogState = dialogState,
                    scope = scope,
                    onPinAndScrollForSend = onPinAndScrollForSend,
                    onOpenPlanReview = onOpenPlanReview,
                    onOpenDiffReview = onOpenDiffReview,
                    onOpenOverview = onOpenOverview,
                    onOpenArtifact = onOpenArtifact,
                    onOpenFileDiff = onOpenFileDiff,
                    onOpenSwarmBoard = onOpenSwarmBoard,
                    onOpenActivityCenter = onOpenActivityCenter,
                    onOpenConversation = onOpenConversation,
                    onOpenAutomation = onOpenAutomation,
                    onEditAutomation = onEditAutomation,
                    onRetryLoadSteps = onRetryLoadSteps,
                    onBack = onBack,
                    onEditFailedSend = onEditFailedSend,
                    onFork = onFork,
                    onDispatchWaitingDecision = onDispatchWaitingDecision,
                    onBeginEditingQueued = onBeginEditingQueued,
                    onRestoreBoxFromBeforeEditing = onRestoreBoxFromBeforeEditing,
                    onSendAllQueuedNow = onSendAllQueuedNow,
                )
            }

            if (!hasNewPageMiddle && firstLoad.isWaiting) {
                ChatFirstLoadBars(
                    loading = firstLoad,
                    says = if (floatingPillKind == AndroidChatFloatingPillKind.CONNECTING) {
                        ComputerWords.connectingTo(computerName, lang)
                    } else {
                        UeWords.syncing(lang)
                    },
                    onRetry = readStepsAgain,
                )
            }
            ChatUnsentNewPageMiddleHost(
                coordinator = coordinator,
                connectionState = connectionState,
                unsentPage = unsentPage,
                isEmptyCanvas = displayItems.isEmpty(),
                isUnwrittenConversation = isUnwrittenConversation,
                hasActivePendingDraft = activePendingDraft != null,
                resolvedIsCloud = resolvedIsCloud,
                isUnsentPageSendBlocked = isUnsentPageSendBlocked,
                computerLabel = computerLabel,
                hostNameInSentences = hostNameInSentences,
                pairedLocalHostCount = pairedLocalHostCount,
                isLookingForComputer = isLookingForComputer,
                onRetry = onLookForComputer,
            )
        }

        if (pagingSnapshot.pullToRefreshPolicy.canSupportPullToRefresh) {
            AntigravityPullToRefreshIndicator(
                state = pagingState.pullRefreshState,
                isRefreshing = pagingState.isPullRefreshing,
                animated = !coordinator.isPictureMode,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .testTag("chat-pull-refresh-indicator"),
            )
        }

        // Board 055: Dim transcript backdrop when docked approval command is expanded
        AnimatedVisibility(
            visible = dialogState.isDockedApprovalExpanded,
            enter = fadeIn(animationSpec = AntigravityMotion.Sheet.scrimSpec(style.reducedMotion)),
            exit = fadeOut(animationSpec = AntigravityMotion.Sheet.scrimSpec(style.reducedMotion)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Color.Black.copy(
                            alpha = if (colors.isDark) 0.45f else 0.22f,
                        ),
                    )
                    .testTag("chat-approval-expanded-scrim"),
            )
        }

        ChatAutocompleteOverlayHost(
            coordinator = coordinator,
            connectionState = connectionState,
            settingsState = settingsState,
            workspaceState = workspaceState,
            activeCascadeId = activeCascadeId,
            activeSummary = activeSummary,
            activePendingDraft = activePendingDraft,
            resolvedIsCloud = resolvedIsCloud,
            isBrandNewEmpty = isBrandNewEmptyTopLevel,
            hostNameInSentences = hostNameInSentences,
            draftState = draftState,
            autocompleteState = autocompleteState,
            dialogState = dialogState,
            chatCanvasHeightPx = chatCanvasHeightPx,
            scope = scope,
            onHideKeyboard = onHideKeyboard,
            onOpenModelAndMode = onOpenModelAndMode,
            onOpenPermissionsPreset = onOpenPermissionsPreset,
            onOpenCustomizations = onOpenCustomizations,
            onOpenConversation = onOpenConversation,
        )
    }
}

/** The box of a conversation that doesn't exist yet. Home has a box of its own. */
private const val NEW_CONVERSATION_BOX = "new-conversation"

/** The instance from before while [value] equals it, so whoever is given it is not composed for a list with the same content. */
@Composable
private fun <T> rememberSame(value: T): T {
    val kept = remember { Kept(value) }
    if (kept.value != value) kept.value = value
    return kept.value
}

private class Kept<T>(var value: T)

@Composable
private fun isKeyboardUp(): Boolean {
    val keyboard = WindowInsets.ime
    val density = LocalDensity.current
    // Its height changes with every frame while it slides.
    val isUp by remember(keyboard, density) { derivedStateOf { keyboard.getBottom(density) > 0 } }
    return isUp
}

/** What stands at the bottom grows as far as the bar at the top and no further, so the composer never goes behind the keyboard. */
internal fun Modifier.endBelow(barHeight: () -> Int): Modifier = layout { measurable, constraints ->
    val room = if (constraints.hasBoundedHeight) {
        (constraints.maxHeight - barHeight()).coerceAtLeast(constraints.minHeight)
    } else {
        constraints.maxHeight
    }
    val placeable = measurable.measure(constraints.copy(maxHeight = room))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/** The bar about an old Antigravity steps aside while the agent asks something, and comes back after the answer. */
internal fun showsVersionBanner(
    assessment: DesktopCompatibilityAssessment,
    dismissedKeys: Set<String>,
    isAgentAsking: Boolean,
): Boolean = !isAgentAsking && DesktopVersionCompatibilityEvaluator.shouldPresent(assessment, dismissedKeys)

/** Kept free under the last message. As long as only this is hidden, the message is in view and needs no button to it. */
internal val RoomBelowMessages = 20.dp

/** How much of the text over the composer fades out (`v2-and-chat-type-open`). */
internal val ComposerEdgeFade = 36.dp

/**
 * The composer of a conversation: [PocketIonComposerChrome] with the text, what is attached to it, and while
 * someone speaks the words that were said. The text field stays the same one with one line and with more, so the
 * keyboard and a half-typed Chinese word survive.
 */
@Composable
internal fun ChatComposerCard(
    draft: ComposerDraft,
    selection: TextRange,
    onDraftAndSelectionChange: (ComposerDraft, TextRange) -> Unit,
    onTouched: () -> Unit = {},
    chips: List<ComposerAttachmentChip>,
    onRemoveChip: (String) -> Unit,
    onAddPastedTextChip: (ComposerAttachmentChip) -> Unit = {},
    onOpenPastedText: (ComposerAttachmentChip) -> Unit = {},
    isSendBlocked: Boolean = false,
    isHostOffline: Boolean = false,
    permissionPreset: AgentPermissionPreset,
    modelPillParts: ComposerModelPillParts = ComposerModelPillParts(name = "Gemini 4 Neon", effort = "High"),
    voiceController: VoiceDictationController,
    voiceContextHint: String? = null,
    isCascadeStreaming: Boolean = false,
    isMidTurnStreaming: Boolean = false,
    isWaitingForApproval: Boolean = false,
    isWaitingForQuestion: Boolean = false,
    canStopWaiting: Boolean = false,
    isExistingChat: Boolean = true,
    isEditingQueuedMessage: Boolean = false,
    onCancelQueuedEdit: () -> Unit = {},
    onConfirmQueuedEdit: () -> Unit = {},
    onAddContext: () -> Unit,
    onOpenModelAndMode: () -> Unit = {},
    onOpenVoice: () -> Unit,
    onStop: () -> Unit = {},
    onSendWithStrategy: (MessageDeliveryStrategy?) -> Unit,
    onSelectHighlightedAutocomplete: (() -> Boolean)? = null,
    onDismissAutocomplete: (() -> Boolean)? = null,
    onInputFocusChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val appLanguage = LocalAppLanguage.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val inputFocusRequester = remember { FocusRequester() }
    val dictationHandoff = rememberDictationHandoff(inputFocusRequester)

    val isVoiceActive = voiceController.isVoiceSessionUiActive
    val voiceErrorMessage = voiceController.errorMessage

    var isInputFocused by remember { mutableStateOf(false) }

    val draftText = draft.plainText
    val aboveChips = remember(chips) { chips.filter { it.isAboveTextAttachment } }
    val hasContent = !draft.isBlank || aboveChips.isNotEmpty()
    val isComposerExpanded = isVoiceActive || isEditingQueuedMessage || isComposerExpandedState(
        isInputFocused = isInputFocused,
        draftText = if (draft.isEmpty) "" else draftText.ifEmpty { "x" },
        hasAttachments = aboveChips.isNotEmpty() || draft.hasNames,
        workflowCommand = null,
    )
    val placeholderText = resolveComposerPlaceholder(
        isRunning = isCascadeStreaming,
        isWaitingForApproval = isWaitingForApproval,
        isWaitingForQuestion = isWaitingForQuestion,
        isExistingChat = isExistingChat,
        canWaitForComputer = isHostOffline && !isSendBlocked,
        isEditingQueuedMessage = isEditingQueuedMessage,
    )

    val knownCommands = LocalKnownCommands.current

    val hideKeyboard: () -> Unit = {
        keyboardController?.hide()
        focusManager.clearFocus()
    }
    val openModel: () -> Unit = {
        hideKeyboard()
        onOpenModelAndMode()
    }

    PocketIonComposerChrome(
        isExpanded = isComposerExpanded,
        isActive = isComposerExpanded,
        onTapEmptySpace = {
            if (!isVoiceActive) {
                runCatching { inputFocusRequester.requestFocus() }
                keyboardController?.show()
            }
        },
        modifier = modifier.testTag("chat-composer-shell"),
        rowModifier = if (isVoiceActive) Modifier.testTag("composer-voice-recording-bar") else Modifier,
        leading = {
            ComposerLeadingSlot(
                isVoiceActive = isVoiceActive,
                permissionPreset = permissionPreset,
                onAddContext = onAddContext,
                onCancelVoice = voiceController::cancelRecordingAndRestoreDraft,
            )
        },
        middle = {
            ComposerRowMiddle(
                isExpanded = isComposerExpanded,
                voiceController = voiceController,
                model = modelPillParts,
                modelTestTag = "composer-btn-model",
                onOpenModel = openModel,
            )
        },
        action = {
            ComposerActionSlot(
                state = ComposerActionState(
                    hasContent = hasContent,
                    isRunning = isCascadeStreaming,
                    isSendBlocked = isSendBlocked,
                    isWaitingForInput = isWaitingForApproval || isWaitingForQuestion,
                    canStopWaiting = canStopWaiting,
                    isHostOffline = isHostOffline,
                    isEditingQueuedMessage = isEditingQueuedMessage,
                    isVoiceActive = isVoiceActive,
                    isVoiceFinishing = voiceController.isFinishingForSend,
                ),
                dictationLanguage = voiceController.preferredLanguage,
                onSelectDictationLanguage = { chosen ->
                    val baseSnap = draft.toInlineTextSnapshot()
                    val baseCursor = selection.end.coerceIn(0, baseSnap.text.length)
                    voiceController.selectLanguage(
                        language = chosen,
                        appLanguage = appLanguage,
                        existingDraft = "",
                        contextTextHint = voiceContextHint,
                        onDraftUpdated = { dictatedChunk ->
                            val cleaned = dictatedChunk.trim()
                            if (cleaned.isEmpty()) {
                                onDraftAndSelectionChange(
                                    ComposerDraft.fromInlineTextSnapshot(baseSnap),
                                    TextRange(baseCursor),
                                )
                            } else {
                                val needsLeading = baseCursor > 0 && !baseSnap.text[baseCursor - 1].isWhitespace()
                                val needsTrailing = baseCursor < baseSnap.text.length && !baseSnap.text[baseCursor].isWhitespace()
                                val insertion = (if (needsLeading) " " else "") + cleaned + (if (needsTrailing) " " else "")
                                val res = ComposerDraft.insertingTextInInlineText(baseSnap, baseCursor, insertion)
                                onDraftAndSelectionChange(res.draft, TextRange(res.selectionStart, res.selectionEnd))
                            }
                        },
                    )
                },
                onDictate = onOpenVoice,
                onStopDictation = {
                    voiceController.stopRecordingAndKeepDraft()
                    if (!draft.isBlank || voiceController.confirmedTranscript.isNotBlank()) {
                        dictationHandoff.start()
                    }
                },
                onSend = {
                    onSendWithStrategy(null)
                    hideKeyboard()
                },
                onQueueSend = {
                    onSendWithStrategy(MessageDeliveryStrategy.WHEN_IDLE)
                    hideKeyboard()
                },
                onSendNow = {
                    onSendWithStrategy(MessageDeliveryStrategy.NEXT_INVOCATION)
                    hideKeyboard()
                },
                onConfirmQueuedEdit = {
                    onConfirmQueuedEdit()
                    hideKeyboard()
                },
                onStop = onStop,
            )
        },
    ) {
        if (isEditingQueuedMessage && !isVoiceActive) {
            V3EditingQueuedMessageBar(onCancel = onCancelQueuedEdit)
        }

        if (!isVoiceActive) {
            ComposerAttachmentsStrip(
                chips = aboveChips,
                onRemoveChip = onRemoveChip,
                onOpenPastedText = onOpenPastedText,
                modifier = Modifier
                    .padding(horizontal = style.metrics.composerTextInset)
                    .padding(top = style.metrics.composerTextInset),
            )
        }

        if (!voiceErrorMessage.isNullOrBlank()) {
            Text(
                text = voiceErrorMessage,
                style = style.typography.labelMedium,
                color = colors.slotAmberText,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = style.spacing.s16, end = style.spacing.s16, top = style.spacing.s8)
                    .clickable(onClick = { voiceController.clearError() })
                    .testTag("composer-voice-error"),
            )
        }

        ComposerTextArea(
            isExpanded = isComposerExpanded,
            isLit = dictationHandoff.isLit,
            voiceController = voiceController,
            draftText = draftText,
            isUnderChips = aboveChips.isNotEmpty(),
        ) { minHeight ->
            val composerLongTextLimit = LongTextDeviceThreshold.rememberLimit()
            ComposerInlineTextField(
                draft = draft,
                selection = selection,
                onDraftAndSelectionChange = onDraftAndSelectionChange,
                isExpanded = isComposerExpanded,
                minHeight = minHeight,
                placeholder = placeholderText,
                focusRequester = inputFocusRequester,
                knownCommands = knownCommands,
                longTextLimit = composerLongTextLimit,
                maxLines = COMPOSER_MAX_LINES,
                testTagName = "composer-text-input",
                onAddPastedTextChip = onAddPastedTextChip,
                onSelectHighlightedAutocomplete = onSelectHighlightedAutocomplete,
                onDismissAutocomplete = onDismissAutocomplete,
                onFocusChanged = { focused ->
                    isInputFocused = focused
                    onInputFocusChanged(focused)
                },
                onTouched = onTouched,
            )
        }
        // What the agent asks needs the room over the keyboard more than the model does.
        val isRoomForAsk = (isWaitingForApproval || isWaitingForQuestion) && isKeyboardUp()
        if (isComposerExpanded && !isVoiceActive && !isRoomForAsk) {
            ComposerModelLine(modelPillParts, modelTestTag = "composer-btn-model", onOpenModel = openModel)
        }
    }
}

/** The newest thing this phone knows of a conversation. `null` when it has no time for it. */
internal fun lastSyncedAtMs(steps: List<CascadeStep>, summary: CascadeSummary?): Long? =
    steps.lastOrNull { it.createdAtEpochMs > 0L }?.createdAtEpochMs ?: summary?.updatedAtEpochMs

private enum class ChatEndComputerStateKind {
    ONLINE,
    TRYING,
    OFFLINE,
    SYNCING_RING_ONLY,
    SYNCING,
    SLOW,
    NO_INTERNET,
    SIGN_IN_NEEDED,
}

/**
 * Fixed-height end-of-conversation computer state line (`v2-ds-top-of-list`, `v2-and-chat-offline`).
 * Always at least [UeSpec.Top.END] (44dp) high whether online (empty) or showing a state,
 * so no computer-state transition moves the messages above.
 */
@Composable
internal fun OfflineReconnectingLiveLine(
    hostStatus: HostStatusShown,
    hostLabel: String,
    lastSyncedAtMs: Long?,
    animated: Boolean,
    modifier: Modifier = Modifier,
    isSyncingLatest: Boolean = false,
    isDelayedRead: Boolean = false,
    syncScopeKey: Any = Unit,
    onRetry: (() -> Unit)? = null,
    onSignIn: (() -> Unit)? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val now = LocalPageNow.current
    val language = LocalAppLanguage.current
    val fallbackSignIn = LocalGoogleSignIn.current

    val needsLocalSyncWait = (hostStatus.state == HostShown.ONLINE || hostStatus.state == HostShown.CATCHING_UP) &&
        isSyncingLatest && !isDelayedRead
    val syncWait = rememberPocketIonLoadingState(isLoading = needsLocalSyncWait, of = syncScopeKey)
    val effectiveSyncPhase = when {
        !needsLocalSyncWait -> LoadingPhase.NOTHING
        animated -> syncWait.phase
        else -> LoadingPhase.SAYS
    }

    val kind = when (hostStatus.state) {
        HostShown.OFFLINE -> when (hostStatus.reason) {
            HostStatusReason.NO_NETWORK -> ChatEndComputerStateKind.NO_INTERNET
            HostStatusReason.SIGN_IN -> ChatEndComputerStateKind.SIGN_IN_NEEDED
            HostStatusReason.NONE, HostStatusReason.RECONNECTING -> ChatEndComputerStateKind.OFFLINE
        }
        HostShown.TRYING -> ChatEndComputerStateKind.TRYING
        HostShown.DELAYED -> ChatEndComputerStateKind.SLOW
        HostShown.SYNCING -> if (isDelayedRead) ChatEndComputerStateKind.SLOW else ChatEndComputerStateKind.SYNCING
        HostShown.ONLINE, HostShown.CATCHING_UP -> when {
            isDelayedRead -> ChatEndComputerStateKind.SLOW
            effectiveSyncPhase == LoadingPhase.NOTHING -> ChatEndComputerStateKind.ONLINE
            effectiveSyncPhase == LoadingPhase.SHOWS -> ChatEndComputerStateKind.SYNCING_RING_ONLY
            effectiveSyncPhase == LoadingPhase.SAYS -> ChatEndComputerStateKind.SYNCING
            else -> ChatEndComputerStateKind.SLOW
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = UeSpec.Top.END.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Crossfade(
            targetState = kind,
            animationSpec = tween(durationMillis = if (animated) UeSpec.Motion.Base.FADE.toInt() else 0),
            label = "chat-end-computer-state",
        ) { target ->
            if (target == ChatEndComputerStateKind.ONLINE) {
                Box(Modifier.fillMaxWidth().heightIn(min = UeSpec.Top.END.dp))
            } else {
                val usesRing = target == ChatEndComputerStateKind.TRYING ||
                    target == ChatEndComputerStateKind.SYNCING_RING_ONLY ||
                    target == ChatEndComputerStateKind.SYNCING ||
                    target == ChatEndComputerStateKind.SLOW
                val usesCoralDot = target == ChatEndComputerStateKind.OFFLINE ||
                    target == ChatEndComputerStateKind.NO_INTERNET ||
                    target == ChatEndComputerStateKind.SIGN_IN_NEEDED

                fun formatPrimary(timeStyle: UeTime.Style): String {
                    fun withLastSynced(base: String): String {
                        val ago = if (now.isKnown(lastSyncedAtMs)) now.ago(lastSyncedAtMs, language, timeStyle) else null
                        return if (ago != null) "$base · ${UeWords.lastSyncedPart(ago, language)}" else base
                    }
                    return when (target) {
                        ChatEndComputerStateKind.ONLINE,
                        ChatEndComputerStateKind.SYNCING_RING_ONLY,
                        -> ""
                        ChatEndComputerStateKind.TRYING ->
                            withLastSynced(ComputerWords.fill(UeWords.reconnectingTo("{name}", language), hostLabel, language))
                        ChatEndComputerStateKind.OFFLINE ->
                            withLastSynced(ComputerWords.isOffline(hostLabel, language))
                        ChatEndComputerStateKind.SYNCING -> UeWords.syncing(language)
                        ChatEndComputerStateKind.SLOW -> UeWords.slowConnection(language)
                        ChatEndComputerStateKind.NO_INTERNET -> withLastSynced(UeWords.noInternet(language))
                        ChatEndComputerStateKind.SIGN_IN_NEEDED -> UeWords.signInNeeded(language)
                    }
                }

                val actionTitle = when (target) {
                    ChatEndComputerStateKind.SLOW -> UeWords.retry(language)
                    ChatEndComputerStateKind.SIGN_IN_NEEDED -> UeWords.signInToGoogle(language)
                    else -> null
                }
                val actionClick: (() -> Unit)? = when (target) {
                    ChatEndComputerStateKind.SLOW -> onRetry?.let { retry ->
                        {
                            syncWait.startAgain()
                            retry()
                        }
                    }
                    ChatEndComputerStateKind.SIGN_IN_NEEDED -> onSignIn ?: fallbackSignIn
                    else -> null
                }
                val lineText = formatPrimary(UeTime.Style.LINE)
                val voiceText = when (target) {
                    ChatEndComputerStateKind.SYNCING_RING_ONLY -> UeWords.syncing(language)
                    ChatEndComputerStateKind.SLOW,
                    ChatEndComputerStateKind.SIGN_IN_NEEDED,
                    -> {
                        val base = formatPrimary(UeTime.Style.VOICE)
                        if (actionTitle != null) "$base${language.t(", ", "，")}$actionTitle" else base
                    }
                    else -> formatPrimary(UeTime.Style.VOICE)
                }

                val rowModifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = UeSpec.Top.END.dp)
                    .then(
                        if (actionClick != null) {
                            Modifier.clickable(role = Role.Button, onClick = actionClick)
                        } else {
                            Modifier
                        },
                    )
                    .testTag("chat-offline-live-line")
                    .semantics(mergeDescendants = true) {
                        contentDescription = voiceText
                        if (voiceText.isNotEmpty()) {
                            liveRegion = LiveRegionMode.Polite
                        }
                    }

                Row(
                    modifier = rowModifier,
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(style.spacing.s8),
                ) {
                    if (usesRing) {
                        PocketIonBrandRingSpinner(
                            size = UeSpec.Top.RING.dp,
                            tint = colors.inkMuted,
                            animated = animated,
                        )
                    } else if (usesCoralDot) {
                        Box(
                            modifier = Modifier
                                .size(UeSpec.Row.DOT.dp)
                                .clip(CircleShape)
                                .background(colors.slotCoral),
                        )
                    }
                    if (target != ChatEndComputerStateKind.SYNCING_RING_ONLY) {
                        if (actionTitle != null) {
                            Text(
                                text = buildAnnotatedString {
                                    withStyle(SpanStyle(color = colors.inkMuted)) { append(lineText) }
                                    append("  ")
                                    withStyle(SpanStyle(color = colors.inkReading, fontWeight = FontWeight.Medium)) {
                                        append(actionTitle)
                                    }
                                },
                                style = style.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            Text(
                                text = lineText,
                                style = style.typography.bodyMedium,
                                color = colors.inkMuted,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}
