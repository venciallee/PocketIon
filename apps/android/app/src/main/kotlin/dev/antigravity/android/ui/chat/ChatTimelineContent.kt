package dev.antigravity.android.ui.chat

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.AndroidInlineWebViewPool
import dev.antigravity.android.core.ui.components.AntigravityScrollOcclusionMetrics
import dev.antigravity.android.core.ui.components.AntigravityScrollToBottomOverlay
import dev.antigravity.android.core.ui.components.DesignCanvasOpenRequest
import dev.antigravity.android.core.ui.components.EmbedHost
import dev.antigravity.android.core.ui.components.LocalEmbedHost
import dev.antigravity.android.core.ui.components.LocalEmbedResourceMoreLoader
import dev.antigravity.android.core.ui.components.LocalEmbedResourceResolver
import dev.antigravity.android.core.ui.components.LocalIsParentListScrolling
import dev.antigravity.android.core.ui.components.LocalOpenDesignCanvas
import dev.antigravity.android.core.ui.components.LocalOpenSwarmBoardHandler
import dev.antigravity.android.core.ui.components.RemoteArtifactPreviewDialog
import dev.antigravity.android.core.ui.components.animateScrollToBottom
import dev.antigravity.android.core.ui.components.keepsEndInView
import dev.antigravity.android.core.ui.components.rememberIsLazyListContentOccludedBelow
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.antigravityInteractiveScrollDismissIme
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.design.DesignCanvasModalScreen
import dev.antigravity.android.ui.rememberShownHostStatus
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.CascadeChatState
import dev.antigravity.shared.domain.ChatHistoryPagingConstants
import dev.antigravity.shared.domain.ChatOpenScreenFillAction
import dev.antigravity.shared.domain.ChatOpenScreenFillInput
import dev.antigravity.shared.domain.ChatOpenScreenFillPolicy
import dev.antigravity.shared.domain.ChatViewportHistory
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.domain.HistoryPaginationPhase
import dev.antigravity.shared.domain.HostShown
import dev.antigravity.shared.domain.HostStatusShown
import dev.antigravity.shared.markdown.AntigravityMarkdownParser
import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.CascadeDisplayItem
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CascadeTimelineRow
import dev.antigravity.shared.model.ComposerDraft
import dev.antigravity.shared.model.ComposerDraftPart
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.DesignArtifactDetector
import dev.antigravity.shared.model.ForkConversationTarget
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.PendingDraftConversation
import dev.antigravity.shared.model.QueuedMessageItem
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.ResolvedEmbedResource
import dev.antigravity.shared.model.ThinkingEffortLevel
import dev.antigravity.shared.model.TopBarPolicy
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.UnsentQueuedTombstone
import dev.antigravity.shared.protocol.MessageDeliveryAnomalyKind
import dev.antigravity.shared.protocol.MessageDeliveryDiagnostics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ceil

internal data class ChatTimelineScrollCounts(
    val renderedRowCount: Int,
    val hiddenPrefixCount: Int,
    val hasTopLoadEarlierItem: Boolean = hiddenPrefixCount > 0,
    val subagentWaitingItemCount: Int,
    val hasTrailingLiveRunningLine: Boolean = false,
    val hasTrailingQueuedBubbles: Boolean = false,
    val hasTrailingOfflineLiveLine: Boolean = false,
    val hasTrailingBackgroundTasks: Boolean = false,
) {
    val expectedLastIndex: Int
        get() = (renderedRowCount - 1) +
            (if (hasTopLoadEarlierItem) 1 else 0) +
            subagentWaitingItemCount +
            (if (hasTrailingLiveRunningLine) 1 else 0) +
            (if (hasTrailingQueuedBubbles) 1 else 0) +
            (if (hasTrailingOfflineLiveLine) 1 else 0) +
            (if (hasTrailingBackgroundTasks) 1 else 0)
}

internal class ChatScrollJobController(
    val listState: LazyListState,
    private val scope: CoroutineScope,
    private val pagingState: ChatHistoryPagingState,
    private val isUserDraggingProvider: () -> Boolean,
    private val latestScrollCounts: State<ChatTimelineScrollCounts>,
) {
    var programmaticScrollDepth by mutableIntStateOf(0)
    var scrollToBottomJob: Job? = null
    var autoSnapJob: Job? = null
    var activeSnapInterruptsScroll: Boolean = false
    var lastScrollToBottomTapMs by mutableLongStateOf(0L)

    fun cancelAllScrollJobs() {
        autoSnapJob?.cancel()
        autoSnapJob = null
        activeSnapInterruptsScroll = false
        scrollToBottomJob?.cancel()
        scrollToBottomJob = null
    }

    suspend fun snapListToBottom(
        maxPasses: Int = 2,
        requiredSettledFrames: Int = 1,
        interruptActiveScroll: Boolean = false,
    ) {
        val effectiveInterrupt = interruptActiveScroll || activeSnapInterruptsScroll
        val previousSnap = autoSnapJob
        if (effectiveInterrupt) {
            scrollToBottomJob?.cancel()
            scrollToBottomJob = null
        }
        programmaticScrollDepth += 1
        if (effectiveInterrupt) {
            activeSnapInterruptsScroll = true
        }
        var snapJob: Job? = null
        try {
            val launched = scope.launch {
                previousSnap?.cancelAndJoin()
                var consecutiveSettledFrames = 0
                for (pass in 0 until maxPasses) {
                    if (isUserDraggingProvider()) break
                    if (!effectiveInterrupt && listState.isScrollInProgress) break
                    val counts = latestScrollCounts.value
                    if (counts.renderedRowCount <= 0) return@launch
                    val expectedLastIdx = counts.expectedLastIndex
                    val layoutLastIdx = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                    val targetIdx = maxOf(expectedLastIdx, layoutLastIdx)
                    listState.scrollToItem(targetIdx)
                    val remainingPx = AntigravityScrollOcclusionMetrics.lazyListDistanceFromBottomPx(listState.layoutInfo)
                    if (remainingPx in 1 until Int.MAX_VALUE) {
                        listState.scrollBy(remainingPx.toFloat())
                    }
                    if (pass + 1 < maxPasses) {
                        withFrameNanos { }
                        val updatedExpectedLastIdx = latestScrollCounts.value.expectedLastIndex
                        val settledRemainingPx = AntigravityScrollOcclusionMetrics.lazyListDistanceFromBottomPx(listState.layoutInfo)
                        val viewportMeasured = listState.layoutInfo.viewportEndOffset > 0
                        val hasTargetItem = listState.layoutInfo.totalItemsCount > updatedExpectedLastIdx
                        if (viewportMeasured && hasTargetItem && settledRemainingPx <= 1) {
                            consecutiveSettledFrames += 1
                            if (consecutiveSettledFrames >= requiredSettledFrames) {
                                break
                            }
                        } else {
                            consecutiveSettledFrames = 0
                        }
                    }
                }
            }
            snapJob = launched
            autoSnapJob = launched
            launched.join()
        } finally {
            if (snapJob != null && autoSnapJob === snapJob) {
                snapJob.cancel()
                autoSnapJob = null
                activeSnapInterruptsScroll = false
            }
            programmaticScrollDepth = (programmaticScrollDepth - 1).coerceAtLeast(0)
            pagingState.viewportScrollTracker.markLayoutCompensationApplied()
        }
    }
}

/**
 * Primary timeline list canvas. NEVER reads [draftState.text] during composition so typing in
 * the composer never recomposes this list or `rememberIsLazyListContentOccludedBelow`.
 */
@Composable
internal fun ChatTimelineListContent(
    coordinator: AntigravityCoreCoordinator,
    connectionState: ConnectionState,
    chatState: CascadeChatState,
    activeCascadeId: String,
    activePendingDraft: PendingDraftConversation?,
    activeSummary: CascadeSummary?,
    displayItems: List<CascadeDisplayItem>,
    pagingState: ChatHistoryPagingState,
    pagingSnapshot: ChatPagingDerivedSnapshot,
    turnFoldSession: ChatTurnFoldSession,
    returnPlace: ChatReadingPlace?,
    isReturningToPlaceState: MutableState<Boolean>,
    isAutoScrollPinnedToBottomState: MutableState<Boolean>,
    hadEmptyCanvasBeforeContentState: MutableState<Boolean>,
    userSendScrollNonce: Int,
    isUnderBars: Boolean,
    isCascadeStreaming: Boolean,
    isCascadeStreamingForDisplay: Boolean,
    isOfflineReconnecting: Boolean,
    isNoInternet: Boolean,
    isActiveSessionHostOnline: Boolean,
    resolvedIsCloud: Boolean,
    isCloudRelay: Boolean,
    isForkUnsupported: Boolean,
    canReplayQueuedNow: Boolean,
    hostNameInSentences: String,
    cleanHostLabel: String,
    computerName: String,
    matchedHostForPopover: RemoteHostInstance?,
    pendingWaitingStep: CascadeStep?,
    pendingSubagentWaitingSteps: List<CascadeStep>,
    pendingOptimisticStepIndices: Set<Int>,
    activeQueuedMessages: List<QueuedMessageItem>,
    activeEditingQueuedId: String?,
    activeUnsentSlots: List<UnsentQueuedMessageSlot>,
    automations: List<AutomationItem>,
    automationsComputer: String?,
    activeComputerId: String?,
    effectiveModelId: String,
    effectiveEffort: ThinkingEffortLevel,
    activePermissionPreset: AgentPermissionPreset,
    longTextLineLimit: Int,
    terminalExpansionOverrides: SnapshotStateMap<String, Boolean>,
    readingPlaceKeeper: ChatReadingPlaceKeeper?,
    draftState: ChatDraftInputState,
    dialogState: ChatDialogUiState,
    scope: CoroutineScope,
    onPinAndScrollForSend: () -> Unit,
    onOpenPlanReview: () -> Unit,
    onOpenDiffReview: () -> Unit = {},
    onOpenOverview: () -> Unit = {},
    onOpenArtifact: (dev.antigravity.shared.model.ArtifactSnapshot) -> Unit = {},
    onOpenFileDiff: (String, Int?) -> Unit,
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
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = returnPlace?.listIndex ?: 0,
        initialFirstVisibleItemScrollOffset = returnPlace?.listOffsetPx ?: 0,
    )
    var isChatListScrollingForMedia by remember(activeCascadeId, listState) { mutableStateOf(false) }
    val isContentOccludedBelowComposer by rememberIsLazyListContentOccludedBelow(listState, threshold = RoomBelowMessages)
    val isUserDragging by listState.interactionSource.collectIsDraggedAsState()
    val latestIsUserDragging = rememberUpdatedState(isUserDragging)

    val renderedRows = rememberRenderedTimelineRows(
        coordinator = coordinator,
        chatState = chatState,
        activeCascadeId = activeCascadeId,
        displayItems = displayItems,
        pagingState = pagingState,
        pagingSnapshot = pagingSnapshot,
        pendingWaitingStep = pendingWaitingStep,
        isCascadeStreamingForDisplay = isCascadeStreamingForDisplay,
    )
    val trailingTurnTerminalOutcome = remember(pagingSnapshot.projectionVersionKey, activeSummary?.status) {
        val terminal = CascadeStep.latestTurnTerminalStatus(chatState.activeSteps)
        when {
            terminal == CortexStepStatus.ERROR || activeSummary?.status == CortexStepStatus.ERROR ->
                CascadeDisplayItem.EvidenceGroupOutcome.FAILED
            terminal == CortexStepStatus.CANCELLED || activeSummary?.status == CortexStepStatus.CANCELLED ->
                CascadeDisplayItem.EvidenceGroupOutcome.STOPPED
            else -> CascadeDisplayItem.EvidenceGroupOutcome.COMPLETED
        }
    }
    val inlineSubagentWaitings = remember(
        pendingSubagentWaitingSteps,
        pendingWaitingStep?.waitingInteractionKey,
        coordinator.isVerificationMode,
    ) {
        if (pendingSubagentWaitingSteps.isEmpty()) {
            emptyList()
        } else {
            val dockedWaitingKey = if (!coordinator.isVerificationMode) pendingWaitingStep?.waitingInteractionKey else null
            pendingSubagentWaitingSteps.filter { it.waitingInteractionKey != dockedWaitingKey }
        }
    }
    val subagentWaitingItemCount = if (pendingSubagentWaitingSteps.isNotEmpty()) 1 + inlineSubagentWaitings.size else 0
    val isSendingActiveMessage = chatState.hasInFlightSend(activeCascadeId)
    val trailingLiveStatus = resolveChatTrailingLiveStatus(
        coordinator = coordinator,
        chatState = chatState,
        activeCascadeId = activeCascadeId,
        activeSummary = activeSummary,
        displayItems = displayItems,
        renderedRows = renderedRows,
        isSendingActiveMessage = isSendingActiveMessage,
        isCascadeStreamingForDisplay = isCascadeStreamingForDisplay,
        isOfflineReconnecting = isOfflineReconnecting,
        pendingWaitingStep = pendingWaitingStep,
        runningTaskCount = pagingSnapshot.runningTaskCount,
    )
    val hasTrailingLiveRunningLine = trailingLiveStatus != null
    val hasTrailingQueuedBubbles = activeQueuedMessages.isNotEmpty() || activeUnsentSlots.isNotEmpty()

    val projectionVersionKey = pagingSnapshot.projectionVersionKey
    val lastUserStepIndex = remember(projectionVersionKey) {
        chatState.activeSteps.lastOrNull { it.type == CortexStepType.USER_INPUT }?.stepIndex
    }
    val latestConversationalStepIndex = remember(projectionVersionKey) {
        chatState.activeSteps.lastOrNull {
            it.type == CortexStepType.USER_INPUT ||
                it.type == CortexStepType.PLANNER_RESPONSE ||
                it.type == CortexStepType.NOTIFY_USER
        }?.stepIndex ?: -1
    }
    val assistantFooterEligibleStepIds = remember(projectionVersionKey, isCascadeStreamingForDisplay) {
        CascadeDisplayItem.assistantFooterEligibleStepIds(
            items = displayItems,
            isSessionStreaming = isCascadeStreamingForDisplay,
        )
    }
    val pendingSteerBadgeStepIds = remember(projectionVersionKey, isCascadeStreamingForDisplay) {
        CascadeStep.pendingSteerBadgeStepIds(
            steps = chatState.activeSteps,
            isSessionStreaming = isCascadeStreamingForDisplay,
        )
    }
    val latestAssistantReplyStepId = remember(projectionVersionKey) {
        chatState.activeSteps.lastOrNull {
            (it.type == CortexStepType.PLANNER_RESPONSE || it.type == CortexStepType.NOTIFY_USER) &&
                !it.plannerResponse?.response.isNullOrBlank()
        }?.id
    }
    val activeTurnStartedAtEpochMs = remember(projectionVersionKey) {
        CascadeDisplayItem.activeTurnStartedAtEpochMs(displayItems)
    }
    val runCommandStepsByIndex = remember(projectionVersionKey) {
        val steps = chatState.activeSteps
        val map = HashMap<Int, CascadeStep>()
        for (s in steps) {
            if (s.runCommand != null) map[s.stepIndex] = s
        }
        map
    }
    val terminalErrorStepIndex = remember(projectionVersionKey) {
        val lastRenderable = chatState.activeSteps.lastOrNull { it.hasRenderableChatContent }
        if (lastRenderable != null &&
            (lastRenderable.isErrorMessageStep || lastRenderable.status == CortexStepStatus.ERROR)
        ) {
            lastRenderable.stepIndex
        } else {
            null
        }
    }
    val supersededWaitingStepIds = remember(projectionVersionKey, pendingOptimisticStepIndices) {
        val steps = chatState.activeSteps
        var hasWaiting = false
        for (s in steps) {
            if (s.isWaitingForUser && !s.isSubagentWaitingStep) {
                hasWaiting = true
                break
            }
        }
        if (!hasWaiting) {
            emptySet()
        } else {
            val out = HashSet<String>()
            for (s in steps) {
                if (s.isWaitingForUser && !s.isSubagentWaitingStep &&
                    CascadeStep.isSupersededWaitingStep(s, steps, pendingOptimisticStepIndices)
                ) {
                    out.add(s.id)
                }
            }
            out
        }
    }
    val rowTopGaps = remember(renderedRows, supersededWaitingStepIds, coordinator.isVerificationMode) {
        ChatRowSpacingPolicy.topGapsDp(
            rows = renderedRows,
            isDrawnElsewhere = { step ->
                step.isWaitingForUser && !step.asksOnlyForReview && (
                    step.isToolOrPage || (
                        !coordinator.isVerificationMode &&
                            step.effectiveRequestedInteraction != null &&
                            step.id !in supersededWaitingStepIds
                        )
                    )
            },
        )
    }
    val showStandaloneStoppedLine = remember(
        displayItems,
        trailingTurnTerminalOutcome,
        isSendingActiveMessage,
        isCascadeStreamingForDisplay,
        pendingWaitingStep,
        chatState.lastFailedSendByCascadeId[activeCascadeId],
        trailingLiveStatus,
    ) {
        CascadeDisplayItem.shouldShowStandaloneStoppedLine(
            items = displayItems,
            trailingTurnOutcome = trailingTurnTerminalOutcome,
            isSending = isSendingActiveMessage,
            isCascadeStreaming = isCascadeStreamingForDisplay,
            hasPendingWaitingStep = pendingWaitingStep != null,
            hasFailedSend = chatState.lastFailedSendByCascadeId.containsKey(activeCascadeId),
            hasTrailingLiveStatus = trailingLiveStatus != null,
        )
    }
    val isActionsRowAtTail = turnFoldSession.didTrailingTurnRunHere &&
        !coordinator.isVerificationMode &&
        trailingLiveStatus == null &&
        !showStandaloneStoppedLine &&
        !hasTrailingQueuedBubbles &&
        !isOfflineReconnecting &&
        subagentWaitingItemCount == 0 &&
        pagingSnapshot.runningTaskCount == 0
    val tailActionsRowId = if (isActionsRowAtTail) {
        (renderedRows.lastOrNull() as? CascadeTimelineRow.SingleStep)
            ?.takeIf { it.step.id == latestAssistantReplyStepId && it.step.id in assistantFooterEligibleStepIds }
            ?.id
    } else {
        null
    }
    val firstKnownStepIndex = chatState.activeSteps.firstOrNull()?.stepIndex
    val hasWorkspaceUri = !activeSummary?.workspaceUri.isNullOrBlank()
    val reviewState by coordinator.reviewStore.state.collectAsStateWithLifecycle()
    val orchestrationState by coordinator.orchestrationStore.state.collectAsStateWithLifecycle()
    val turnChangesAnchorsByStepId = remember(chatState.activeSteps, isCascadeStreamingForDisplay) {
        dev.antigravity.shared.model.TurnChangesAnchorResolver.resolve(
            steps = chatState.activeSteps,
            isConversationRunning = isCascadeStreamingForDisplay,
        ).associateBy { it.anchorStepId }
    }
    val turnChangesAnchorStepIds = remember(turnChangesAnchorsByStepId) {
        turnChangesAnchorsByStepId.values.filter { it.hasEditOrCommand }.map { it.anchorStepId }.toHashSet()
    }
    val isHostKnownOfflineForCards = !coordinator.isVerificationMode &&
        coordinator.isConversationHostKnownOffline(activeCascadeId)
    val offlineComputerForCards = if (isHostKnownOfflineForCards) {
        hostNameInSentences.takeIf { it.isNotBlank() }
            ?: dev.antigravity.shared.model.UeWords.thisComputer(lang)
    } else {
        null
    }
    val turnDeliverablesByStepId = remember(
        chatState.activeSteps,
        reviewState.artifacts,
        reviewState.planComments.size,
        reviewState.proceedingPlanPaths,
        reviewState.proceededPlanPaths,
        orchestrationState.overview.linkedPullRequests,
        orchestrationState.resolvedPullRequests,
        activeSummary?.workspaceUri,
        isCascadeStreamingForDisplay,
        offlineComputerForCards,
        lang,
    ) {
        val overviewPrs = buildList {
            addAll(orchestrationState.overview.linkedPullRequests)
            addAll(orchestrationState.resolvedPullRequests.values)
        }
        dev.antigravity.shared.model.TurnDeliverableResolver.resolve(
            steps = chatState.activeSteps,
            remoteArtifacts = reviewState.artifacts,
            overviewPullRequests = overviewPrs,
            projectRoot = activeSummary?.workspaceUri,
            isConversationRunning = isCascadeStreamingForDisplay,
            planCommentCount = reviewState.planComments.size,
            proceedingPlanPaths = reviewState.proceedingPlanPaths,
            proceededPlanPaths = reviewState.proceededPlanPaths,
            offlineComputerName = offlineComputerForCards,
            language = lang,
        )
    }
    val turnDeliverableStepIds = remember(turnDeliverablesByStepId) {
        turnDeliverablesByStepId.keys.toHashSet()
    }
    val virtualEntries = remember(
        renderedRows,
        rowTopGaps,
        tailActionsRowId,
        assistantFooterEligibleStepIds,
        latestAssistantReplyStepId,
        coordinator.isVerificationMode,
        coordinator.isPictureMode,
        isCascadeStreaming,
        resolvedIsCloud,
        isForkUnsupported,
        hasWorkspaceUri,
        activeCascadeId,
        automations,
        automationsComputer,
        activeComputerId,
        firstKnownStepIndex,
        turnChangesAnchorStepIds,
        turnDeliverableStepIds,
    ) {
        flattenChatTimelineEntries(
            renderedRows = renderedRows,
            rowTopGaps = rowTopGaps,
            tailActionsRowId = tailActionsRowId,
            assistantFooterEligibleStepIds = assistantFooterEligibleStepIds,
            latestAssistantReplyStepId = latestAssistantReplyStepId,
            isVerificationMode = coordinator.isVerificationMode,
            isPictureMode = coordinator.isPictureMode,
            isCascadeStreaming = isCascadeStreaming,
            isCloudConversation = resolvedIsCloud,
            isForkUnsupported = isForkUnsupported,
            hasWorkspace = hasWorkspaceUri,
            activeCascadeId = activeCascadeId,
            automations = automations,
            automationsComputer = automationsComputer,
            activeComputerId = activeComputerId,
            firstKnownStepIndex = firstKnownStepIndex,
            stepsProvider = { coordinator.chatState.value.activeSteps },
            turnChangesAnchorStepIds = turnChangesAnchorStepIds,
            turnDeliverableStepIds = turnDeliverableStepIds,
        )
    }
    val renderedRowIds = remember(virtualEntries) { virtualEntries.map { it.key } }
    val renderedRowIdSet = remember(renderedRowIds) { renderedRowIds.toHashSet() }
    val parentRowIdByEntryKey = remember(virtualEntries) {
        val map = HashMap<String, String>(virtualEntries.size)
        for (entry in virtualEntries) {
            map[entry.key] = entry.parentRowId
        }
        map
    }
    val latestScrollCounts = rememberUpdatedState(
        ChatTimelineScrollCounts(
            renderedRowCount = virtualEntries.size,
            hiddenPrefixCount = pagingSnapshot.hiddenPrefixCount,
            hasTopLoadEarlierItem = virtualEntries.isNotEmpty(),
            subagentWaitingItemCount = subagentWaitingItemCount,
            hasTrailingLiveRunningLine = hasTrailingLiveRunningLine,
            hasTrailingQueuedBubbles = hasTrailingQueuedBubbles,
            hasTrailingOfflineLiveLine = isOfflineReconnecting,
            hasTrailingBackgroundTasks = pagingSnapshot.runningTaskCount > 0,
        ),
    )
    val scrollController = remember(activeCascadeId, listState) {
        ChatScrollJobController(
            listState = listState,
            scope = scope,
            pagingState = pagingState,
            isUserDraggingProvider = { latestIsUserDragging.value },
            latestScrollCounts = latestScrollCounts,
        )
    }

    val unreadTailMessageCountState = remember(activeCascadeId) { mutableIntStateOf(returnPlace?.unreadCount ?: 0) }
    val coldRevealAlpha = remember(activeCascadeId) {
        Animatable(if (coordinator.isPictureMode || style.reducedMotion || !hadEmptyCanvasBeforeContentState.value) 1f else 0f)
    }
    val coldRevealOffsetPx = remember(activeCascadeId) {
        Animatable(if (coordinator.isPictureMode || style.reducedMotion || !hadEmptyCanvasBeforeContentState.value) 0f else 18f)
    }

    ChatTimelineScrollFollowEffects(
        coordinator = coordinator,
        chatState = chatState,
        activeCascadeId = activeCascadeId,
        displayItems = displayItems,
        renderedRows = renderedRows,
        renderedRowIds = renderedRowIds,
        renderedRowIdSet = renderedRowIdSet,
        parentRowIdByEntryKey = parentRowIdByEntryKey,
        pagingState = pagingState,
        pagingSnapshot = pagingSnapshot,
        turnFoldSession = turnFoldSession,
        returnPlace = returnPlace,
        isReturningToPlaceState = isReturningToPlaceState,
        isAutoScrollPinnedToBottomState = isAutoScrollPinnedToBottomState,
        hadEmptyCanvasBeforeContentState = hadEmptyCanvasBeforeContentState,
        unreadTailMessageCountState = unreadTailMessageCountState,
        userSendScrollNonce = userSendScrollNonce,
        isUnderBars = isUnderBars,
        isUserDragging = isUserDragging,
        isContentOccludedBelowComposer = isContentOccludedBelowComposer,
        isCascadeStreaming = isCascadeStreaming,
        isCascadeStreamingForDisplay = isCascadeStreamingForDisplay,
        isSendingActiveMessage = isSendingActiveMessage,
        isOfflineReconnecting = isOfflineReconnecting,
        pendingWaitingStep = pendingWaitingStep,
        subagentWaitingItemCount = subagentWaitingItemCount,
        trailingLiveStatus = trailingLiveStatus,
        activeQueuedMessagesCount = activeQueuedMessages.size,
        activeUnsentSlotsCount = activeUnsentSlots.size,
        terminalExpansionOverrides = terminalExpansionOverrides,
        readingPlaceKeeper = readingPlaceKeeper,
        listState = listState,
        scrollController = scrollController,
        coldRevealAlpha = coldRevealAlpha,
        coldRevealOffsetPx = coldRevealOffsetPx,
        onScrollingForMediaChanged = { isChatListScrollingForMedia = it },
    )

    ChatTimelinePagingEffects(
        coordinator = coordinator,
        connectionState = connectionState,
        chatState = chatState,
        activeCascadeId = activeCascadeId,
        displayItems = displayItems,
        renderedRows = renderedRows,
        renderedRowIds = renderedRowIds,
        renderedRowIdSet = renderedRowIdSet,
        pagingState = pagingState,
        pagingSnapshot = pagingSnapshot,
        isAutoScrollPinnedToBottomState = isAutoScrollPinnedToBottomState,
        isUserDragging = isUserDragging,
        isCascadeStreaming = isCascadeStreaming,
        listState = listState,
        scrollController = scrollController,
        scope = scope,
    )
    val noteStyle = remember(style) { evidenceNoteStyle(style) }
    val linkUriHandler = LocalUriHandler.current
    val openLinkInText = remember(coordinator, linkUriHandler) {
        { target: String ->
            val trimmed = target.trim()
            AntigravityMarkdownParser.extractGitHubPRLinks(trimmed)
                .firstOrNull()
                ?.let { coordinator.markPullRequestOpenedExternally(it) }
            val lower = trimmed.lowercase()
            if (lower.startsWith("https://") || lower.startsWith("http://") || lower.startsWith("mailto:")) {
                runCatching { linkUriHandler.openUri(trimmed) }
            }
            Unit
        }
    }
    val embedResourceResolver = remember(coordinator, activeCascadeId) {
        val fn: suspend (String) -> ResolvedEmbedResource? = { uri ->
            coordinator.resolveEmbedResource(uri = uri, cascadeId = activeCascadeId)
        }
        fn
    }
    val embedResourceMoreLoader = remember(coordinator, activeCascadeId) {
        val fn: suspend (ResolvedEmbedResource) -> ResolvedEmbedResource? = { current ->
            coordinator.loadMoreEmbedResource(current = current, cascadeId = activeCascadeId)
        }
        fn
    }
    val embedHostName = if (resolvedIsCloud) {
        UeWords.cloud(lang)
    } else {
        (activePendingDraft?.originHostName ?: activeSummary?.originHostName)
            ?.takeIf { it.isNotBlank() }
            ?.let { cleanHostLabel }
            ?: matchedHostForPopover?.hostname?.takeIf { it.isNotBlank() }
    }
    val isEmbedHostOnline = !connectionState.hasPairedBackend ||
        isActiveSessionHostOnline ||
        (resolvedIsCloud && isCloudRelay && connectionState.isDeviceNetworkReachable && !connectionState.needsGoogleSignIn)
    val isPhoneOnline = connectionState.isDeviceNetworkReachable
    val embedHost = remember(embedHostName, isEmbedHostOnline, isPhoneOnline) {
        EmbedHost(name = embedHostName, isOnline = isEmbedHostOnline, isPhoneOnline = isPhoneOnline)
    }

    val expandedEvidenceGroupIds = chatState.expandedEvidenceGroupIds
    val expandedThinkingStepIds = chatState.expandedThinkingStepIds
    val stepFeedbackByStepId = chatState.stepFeedbackByStepId
    val lastFailedSend = chatState.lastFailedSendByCascadeId[activeCascadeId]
    val retryingOutboxStatus = chatState.retryingOutboxByCascadeId[activeCascadeId]
    val isForkingConversation = chatState.isForkingConversation

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(if (isUnderBars) Modifier.graphicsLayer { alpha = 0f } else Modifier),
    ) {
        CompositionLocalProvider(
            LocalEmbedResourceResolver provides embedResourceResolver,
            LocalEmbedResourceMoreLoader provides embedResourceMoreLoader,
            LocalEmbedHost provides embedHost,
            LocalOpenSwarmBoardHandler provides onOpenSwarmBoard,
            LocalOpenDesignCanvas provides { req ->
                dialogState.inspectedArtifactUri = null
                dialogState.activeDesignCanvas = req
            },
            dev.antigravity.android.core.ui.components.LocalNotebookLmArtifactSyncHandler provides { artifactUri ->
                dialogState.inspectedArtifactUri = null
                dialogState.notebookLmPreselectedArtifactPath = artifactUri
                dialogState.notebookLmOpenSavedNoteDirectly = false
                dialogState.isNotebookLmSheetOpen = true
            },
            LocalIsParentListScrolling provides isChatListScrollingForMedia,
        ) {
            val allowTailRowFadeIn = !coordinator.isPictureMode &&
                !style.reducedMotion &&
                pagingState.hasSettledInitialScroll &&
                isAutoScrollPinnedToBottomState.value &&
                !isUserDragging &&
                !isChatListScrollingForMedia &&
                !pagingState.isPreparingLocalBatch &&
                !pagingState.isLoadingEarlierServerHistory &&
                !pagingState.isExplicitRemoteRevealPending &&
                !isCascadeStreaming

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = coldRevealAlpha.value
                        translationY = coldRevealOffsetPx.value
                    }
                    .keepsEndInView(listState) {
                        !coordinator.isPictureMode &&
                            isAutoScrollPinnedToBottomState.value &&
                            !isUserDragging &&
                            !pagingState.isPreparingLocalBatch
                    }
                    .antigravityInteractiveScrollDismissIme()
                    .testTag("chat-steps-list"),
                contentPadding = PaddingValues(
                    start = style.spacing.screenHorizontal,
                    end = style.spacing.screenHorizontal,
                    top = TopBarPolicy.contentTop().dp,
                    bottom = style.spacing.s4,
                ),
                verticalArrangement = Arrangement.Bottom,
            ) {
                if (renderedRows.isNotEmpty()) {
                    item(key = CHAT_TOP_STATUS_SLOT_KEY) {
                        val requestRemote: () -> Unit = {
                            isAutoScrollPinnedToBottomState.value = false
                            pagingState.remoteRelayTracker.clearFailureBoundary()
                            pagingState.failedEarlierServerHistoryBeforeStepIndex = null
                            pagingState.earlierServerHistoryErrorMessage = null
                            pagingState.requestRemoteHistoryPaging(
                                triggerSource = ChatHistoryPagingTriggerSource.EXPLICIT_TOP_OR_RETRY,
                            )
                        }
                        EarlierMessagesRow(
                            phase = pagingSnapshot.topPaginationState.phase,
                            offersMore = pagingSnapshot.showExplicitLoadEarlierPill,
                            hasHiddenMessages = pagingSnapshot.hiddenPrefixCount > 0,
                            canTap = !pagingState.isPullRefreshing && (!pagingState.isPreparingLocalBatch ||
                                pagingSnapshot.topPaginationState.phase == HistoryPaginationPhase.RETRYABLE_ERROR),
                            computer = computerName,
                            timer = pagingState.earlierMessagesTimer,
                            onLoad = {
                                if (pagingSnapshot.hiddenPrefixCount > 0) {
                                    pagingState.olderMessagesLoadNonce += 1
                                } else {
                                    requestRemote()
                                }
                            },
                            onRetry = requestRemote,
                        )
                    }
                }

                items(
                    items = virtualEntries,
                    key = { it.key },
                    contentType = { it.contentType },
                ) { entry ->
                    val rowAnimationModifier = if (allowTailRowFadeIn) {
                        Modifier.animateItem(
                            fadeInSpec = tween(durationMillis = 200, easing = AntigravityMotion.EaseOutEasing),
                            placementSpec = null,
                            fadeOutSpec = null,
                        )
                    } else {
                        Modifier
                    }
                    Box(modifier = rowAnimationModifier) {
                        if (entry is ChatVirtualTimelineEntry.AssistantMarkdownBlock) {
                            ChatAssistantMarkdownBlockItem(
                                entry = entry,
                                openLinkInText = openLinkInText,
                                onQuoteReply = { text ->
                                    coordinator.workspaceStore.quoteReplyToComposer(
                                        passage = text,
                                        chipId = "quote-${java.util.UUID.randomUUID().toString().lowercase()}",
                                    )
                                },
                            )
                        } else {
                            val resolvedRow = when (entry) {
                                is ChatVirtualTimelineEntry.AssistantReplyTrailing -> entry.row
                                is ChatVirtualTimelineEntry.Row -> entry.row
                                is ChatVirtualTimelineEntry.AssistantMarkdownBlock -> error("unreachable")
                            }
                            val isTrailingChrome = entry is ChatVirtualTimelineEntry.AssistantReplyTrailing
                            ChatTimelineRowItem(
                                row = resolvedRow,
                                coordinator = coordinator,
                                activeCascadeId = activeCascadeId,
                                activeSummary = activeSummary,
                                displayItems = displayItems,
                                expandedEvidenceGroupIds = expandedEvidenceGroupIds,
                                expandedThinkingStepIds = expandedThinkingStepIds,
                                lastFailedSend = lastFailedSend,
                                retryingOutboxStatus = retryingOutboxStatus,
                                stepFeedbackByStepId = stepFeedbackByStepId,
                                pendingOptimisticStepIndices = pendingOptimisticStepIndices,
                                isForkingConversation = isForkingConversation,
                                trailingTurnTerminalOutcome = trailingTurnTerminalOutcome,
                                isCascadeStreaming = isCascadeStreaming,
                                isCascadeStreamingForDisplay = isCascadeStreamingForDisplay,
                                activeTurnStartedAtEpochMs = activeTurnStartedAtEpochMs,
                                runCommandStepsByIndex = runCommandStepsByIndex,
                                terminalExpansionOverrides = terminalExpansionOverrides,
                                noteStyle = noteStyle,
                                openLinkInText = openLinkInText,
                                lastUserStepIndex = lastUserStepIndex,
                                latestConversationalStepIndex = latestConversationalStepIndex,
                                assistantFooterEligibleStepIds = assistantFooterEligibleStepIds,
                                pendingSteerBadgeStepIds = pendingSteerBadgeStepIds,
                                latestAssistantReplyStepId = latestAssistantReplyStepId,
                                terminalErrorStepIndex = terminalErrorStepIndex,
                                supersededWaitingStepIds = supersededWaitingStepIds,
                                rowTopGaps = rowTopGaps,
                                tailActionsRowId = tailActionsRowId,
                                automations = automations,
                                automationsComputer = automationsComputer,
                                activeComputerId = activeComputerId,
                                firstKnownStepIndex = firstKnownStepIndex,
                                resolvedIsCloud = resolvedIsCloud,
                                isCloudRelay = isCloudRelay,
                                isForkUnsupported = isForkUnsupported,
                                canReplayQueuedNow = canReplayQueuedNow,
                                hostNameInSentences = hostNameInSentences,
                                effectiveModelId = effectiveModelId,
                                effectiveEffort = effectiveEffort,
                                activePermissionPreset = activePermissionPreset,
                                longTextLineLimit = longTextLineLimit,
                                draftState = draftState,
                                dialogState = dialogState,
                                scope = scope,
                                onUnpinBottomFollow = { isAutoScrollPinnedToBottomState.value = false },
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
                                renderAssistantProse = !isTrailingChrome,
                                overrideTopGapDp = if (isTrailingChrome) 0 else null,
                                turnDeliverablesSlot = (resolvedRow as? CascadeTimelineRow.SingleStep)?.let {
                                    turnDeliverablesByStepId[it.step.id]
                                },
                                turnChangesAnchor = (resolvedRow as? CascadeTimelineRow.SingleStep)?.let {
                                    turnChangesAnchorsByStepId[it.step.id]
                                },
                                isTimelineScrolling = listState.isScrollInProgress,
                            )
                        }
                    }
                }

                if (pendingSubagentWaitingSteps.isNotEmpty()) {
                    item(key = "chat-subagent-blocked-header") {
                        ChatSubagentBlockedHeaderRow(waitingCount = pendingSubagentWaitingSteps.size)
                    }
                    items(
                        items = inlineSubagentWaitings,
                        key = { "subagent-waiting-${it.waitingInteractionKey}" },
                    ) { subStep ->
                        ChatSubagentWaitingRow(
                            subStep = subStep,
                            isVerificationMode = coordinator.isVerificationMode,
                            onResolve = { decision -> onDispatchWaitingDecision(subStep, decision) },
                            onRefresh = onRetryLoadSteps,
                        )
                    }
                }

                if (trailingLiveStatus != null) {
                    item(
                        key = "chat-live-running-line",
                        contentType = "live_running_turn_line",
                    ) {
                        ChatLiveRunningTurnItem(
                            trailingLiveStatus = trailingLiveStatus,
                            workspaceUri = activeSummary?.workspaceUri,
                            activeTurnStartedAtEpochMs = activeTurnStartedAtEpochMs,
                            animated = !coordinator.isPictureMode,
                        )
                    }
                } else if (showStandaloneStoppedLine) {
                    item(
                        key = "chat-stopped-turn-line",
                        contentType = "stopped_turn_line",
                    ) {
                        ChatStoppedTurnLine()
                    }
                }

                if (hasTrailingQueuedBubbles) {
                    item(
                        key = "queued-inline-bubbles",
                        contentType = "queued_inline_bubbles",
                    ) {
                        QueuedInlineBubblesSection(
                            items = activeQueuedMessages,
                            editingMessageId = activeEditingQueuedId,
                            isHostOnline = isEmbedHostOnline,
                            hostDisplayName = hostNameInSentences,
                            unsentSlots = activeUnsentSlots,
                            onEditItem = onBeginEditingQueued,
                            onUnsendItem = { queued, _ ->
                                val wasEditingThis = activeEditingQueuedId == queued.id
                                coordinator.unsendQueuedMessage(queued.id)
                                if (wasEditingThis) {
                                    onRestoreBoxFromBeforeEditing()
                                }
                            },
                            onSendAllNow = onSendAllQueuedNow,
                            onReEditUnsent = { slot ->
                                val restored = coordinator.reEditUnsentQueuedMessage(
                                    tombstoneId = slot.id,
                                    cascadeId = activeCascadeId,
                                )
                                if (restored != null) {
                                    draftState.updateDraft(coordinator.chatStore.draftOf(activeCascadeId))
                                }
                            },
                            modifier = Modifier.padding(
                                top = (ChatRowSpacingPolicy.TURN_DP - ChatRowSpacingPolicy.WORK_LINE_BOTTOM_DP).dp,
                            ),
                        )
                    }
                }

                if (pagingSnapshot.runningTaskCount > 0) {
                    item(key = "chat-background-tasks", contentType = "background_tasks") {
                        BackgroundTasksLine(
                            count = pagingSnapshot.runningTaskCount,
                            isUnderLiveLine = trailingLiveStatus != null && !hasTrailingQueuedBubbles && !isOfflineReconnecting,
                            animated = !coordinator.isPictureMode,
                            onClick = onOpenActivityCenter,
                            modifier = Modifier.testTag("row-background-tasks"),
                        )
                    }
                }

                if (renderedRows.isNotEmpty() && activePendingDraft == null) {
                    item(
                        key = CHAT_OFFLINE_LIVE_LINE_KEY,
                        contentType = "offline_reconnecting_live_line",
                    ) {
                        ChatEndComputerStateSlot(
                            coordinator = coordinator,
                            connectionState = connectionState,
                            chatState = chatState,
                            activeCascadeId = activeCascadeId,
                            activeSummary = activeSummary,
                            pagingState = pagingState,
                            pagingSnapshot = pagingSnapshot,
                            resolvedIsCloud = resolvedIsCloud,
                            matchedHostForPopover = matchedHostForPopover,
                            computerName = computerName,
                            hostNameInSentences = hostNameInSentences,
                            scope = scope,
                            onRetryLoadSteps = onRetryLoadSteps,
                        )
                    }
                }
            }

            dialogState.inspectedArtifactUri?.let { uri ->
                val detectedDesign = remember(uri) {
                    DesignArtifactDetector.detectFromPath(rawPath = uri)
                }
                if (detectedDesign != null) {
                    LaunchedEffect(uri) {
                        dialogState.activeDesignCanvas = DesignCanvasOpenRequest(detectedDesign)
                        dialogState.inspectedArtifactUri = null
                    }
                } else {
                    RemoteArtifactPreviewDialog(
                        uri = uri,
                        onDismiss = { dialogState.inspectedArtifactUri = null },
                    )
                }
            }
            dialogState.activeDesignCanvas?.let { designRequest ->
                DesignCanvasModalScreen(
                    request = designRequest,
                    hostScopeKey = embedHostName?.takeIf { it.isNotBlank() } ?: "default",
                    onDismiss = { dialogState.activeDesignCanvas = null },
                    onSendFeedbackToChat = { feedback ->
                        val trimmed = feedback.trim()
                        if (trimmed.isNotEmpty()) {
                            val merged = if (draftState.draft.isBlank) {
                                ComposerDraft.plain(trimmed)
                            } else {
                                ComposerDraft.of(draftState.draft.parts + ComposerDraftPart.Text("\n\n$trimmed"))
                            }
                            draftState.updateDraft(merged)
                            coordinator.chatStore.setDraft(merged)
                        }
                    },
                )
            }
        }

        ChatTimelineScrollOverlays(
            coordinator = coordinator,
            pagingState = pagingState,
            pagingSnapshot = pagingSnapshot,
            isAutoScrollPinnedToBottomState = isAutoScrollPinnedToBottomState,
            isContentOccludedBelowComposer = isContentOccludedBelowComposer,
            unreadTailMessageCountState = unreadTailMessageCountState,
            listState = listState,
            scrollController = scrollController,
            scope = scope,
        )
    }
}

@Composable
private fun rememberRenderedTimelineRows(
    coordinator: AntigravityCoreCoordinator,
    chatState: CascadeChatState,
    activeCascadeId: String,
    displayItems: List<CascadeDisplayItem>,
    pagingState: ChatHistoryPagingState,
    pagingSnapshot: ChatPagingDerivedSnapshot,
    pendingWaitingStep: CascadeStep?,
    isCascadeStreamingForDisplay: Boolean,
): List<CascadeTimelineRow> {
    val trailingDisplayItemId = displayItems.lastOrNull()?.let { last ->
        if (last is CascadeDisplayItem.Single && last.step.isWaitingForUser) {
            displayItems.dropLast(1).lastOrNull { !(it is CascadeDisplayItem.Single && it.step.isWaitingForUser) }?.id ?: last.id
        } else {
            last.id
        }
    }
    val trailingDockedWaitingForRail = pendingWaitingStep?.takeIf { waiting ->
        val req = waiting.effectiveRequestedInteraction
        req != null &&
            req.kind != RequestedInteraction.MemberKind.ASK_QUESTION &&
            req.kind != RequestedInteraction.MemberKind.ELICITATION
    }
    val renderedItems = pagingSnapshot.renderedItems
    val shouldOffloadRowFlatten = !coordinator.isVerificationMode && renderedItems.size > 120
    val rowsRequest = remember(
        pagingSnapshot.projectionVersionKey,
        pagingSnapshot.boundedWindow.visibleStartIndex,
        pagingSnapshot.boundedWindow.visibleEndIndexExclusive,
        trailingDisplayItemId,
        trailingDockedWaitingForRail?.id,
        chatState.expandedEvidenceGroupIds,
        chatState.collapsedLiveEvidenceGroupIds,
        chatState.additionalEvidenceStepsByGroup,
    ) {
        ChatRowsRequest(
            items = renderedItems,
            expandedGroupIds = chatState.expandedEvidenceGroupIds,
            collapsedLiveGroupIds = chatState.collapsedLiveEvidenceGroupIds,
            additionalStepsByGroup = chatState.additionalEvidenceStepsByGroup,
            trailingItemId = trailingDisplayItemId,
            waitingStep = trailingDockedWaitingForRail,
            conversationItemCount = displayItems.size,
        )
    }
    val rowsMadeHere = remember(shouldOffloadRowFlatten, rowsRequest) {
        if (shouldOffloadRowFlatten) {
            null
        } else {
            pagingState.lastValidProjectionCache.publish(
                cascadeId = activeCascadeId,
                dataVersion = pagingState.conversationDataVersion,
                rows = rowsRequest.makeRows(),
            )
        }
    }
    val newestRowsRequest = rememberUpdatedState(rowsRequest)
    val rowsMadeAside = remember(activeCascadeId, pagingState.conversationDataVersion, shouldOffloadRowFlatten) {
        mutableStateOf<List<CascadeTimelineRow>?>(null)
    }
    LaunchedEffect(rowsMadeAside) {
        if (shouldOffloadRowFlatten) {
            makeChatRowsInTurn(newest = { newestRowsRequest.value }) { rowsMadeAside.value = it }
        }
    }
    val rawRenderedRows = rowsMadeHere ?: pagingState.lastValidProjectionCache.resolveForPendingAsyncFlatten(
        cascadeId = activeCascadeId,
        dataVersion = pagingState.conversationDataVersion,
        asyncRowsForCurrentKey = rowsMadeAside.value,
        hasExpectedItems = renderedItems.isNotEmpty(),
    )
    return remember(rawRenderedRows, isCascadeStreamingForDisplay, coordinator.isVerificationMode, activeCascadeId) {
        val seenIds = HashSet<String>(rawRenderedRows.size)
        var dupCount = 0
        val filtered = ArrayList<CascadeTimelineRow>(rawRenderedRows.size)
        for (row in rawRenderedRows) {
            val keep = if (row is CascadeTimelineRow.EvidenceGroupHeader && row.isTrailingItem) {
                val group = row.group
                val isRunningGroup = isCascadeStreamingForDisplay ||
                    (coordinator.isVerificationMode && group.isRunningWork) ||
                    trailingDockedWaitingForRail != null
                val hasPlan = group.stepPlan?.steps?.isNotEmpty() == true
                !(isRunningGroup && group.steps.isEmpty() && !hasPlan)
            } else {
                true
            }
            if (!keep) continue
            if (!seenIds.add(row.id)) {
                dupCount += 1
                continue
            }
            filtered.add(row)
        }
        if (dupCount > 0) {
            MessageDeliveryDiagnostics.shared.recordAnomaly(
                kind = MessageDeliveryAnomalyKind.DUPLICATE_UI_NODE,
                cascadeId = activeCascadeId,
                detail = "android_lazy_column_$dupCount",
            )
        }
        filtered
    }
}

private fun resolveChatTrailingLiveStatus(
    coordinator: AntigravityCoreCoordinator,
    chatState: CascadeChatState,
    activeCascadeId: String,
    activeSummary: CascadeSummary?,
    displayItems: List<CascadeDisplayItem>,
    renderedRows: List<CascadeTimelineRow>,
    isSendingActiveMessage: Boolean,
    isCascadeStreamingForDisplay: Boolean,
    isOfflineReconnecting: Boolean,
    pendingWaitingStep: CascadeStep?,
    runningTaskCount: Int,
): CascadeDisplayItem.TrailingLiveStatus? {
    val trailingEvidenceHeaderRendersLiveLine = run {
        if (renderedRows.any {
                (it is CascadeTimelineRow.EvidenceStepRow && it.isLiveTail) ||
                    it is CascadeTimelineRow.EvidenceLiveStatusRow ||
                    it is CascadeTimelineRow.EvidenceWaitingRow
            }
        ) {
            return@run true
        }
        val lastHeader = renderedRows.lastOrNull { it is CascadeTimelineRow.EvidenceGroupHeader } as? CascadeTimelineRow.EvidenceGroupHeader
            ?: return@run false
        val isHeaderRunning = lastHeader.isTrailingItem &&
            (isCascadeStreamingForDisplay || (coordinator.isVerificationMode && lastHeader.group.isRunningWork))
        if (!isHeaderRunning) return@run false
        val group = lastHeader.group
        val hasFocus = !group.latestFocus.isNullOrBlank()
        val hasPlan = group.stepPlan?.steps?.isNotEmpty() == true
        group.currentStep != null || hasFocus || hasPlan || group.hasActiveWork
    }
    return CascadeDisplayItem.resolveTrailingLiveStatus(
        items = displayItems,
        steps = chatState.activeSteps,
        isSending = isSendingActiveMessage,
        isCascadeStreaming = isCascadeStreamingForDisplay,
        isOfflineReconnecting = isOfflineReconnecting,
        hasPendingWaitingStep = pendingWaitingStep != null,
        trailingEvidenceHeaderRendersLiveLine = trailingEvidenceHeaderRendersLiveLine,
        hasFailedSend = chatState.lastFailedSendByCascadeId.containsKey(activeCascadeId),
        hasQueuedOutbox = chatState.activeSteps.any { it.isQueuedInOutbox },
        hasRunningSubagents = activeSummary?.hasRunningSubagents == true,
        isBackgroundWorking = activeSummary?.isBackgroundWorking == true && runningTaskCount == 0,
    )
}

@Composable
private fun ChatTimelineScrollFollowEffects(
    coordinator: AntigravityCoreCoordinator,
    chatState: CascadeChatState,
    activeCascadeId: String,
    displayItems: List<CascadeDisplayItem>,
    renderedRows: List<CascadeTimelineRow>,
    renderedRowIds: List<String>,
    renderedRowIdSet: Set<String>,
    parentRowIdByEntryKey: Map<String, String>,
    pagingState: ChatHistoryPagingState,
    pagingSnapshot: ChatPagingDerivedSnapshot,
    turnFoldSession: ChatTurnFoldSession,
    returnPlace: ChatReadingPlace?,
    isReturningToPlaceState: MutableState<Boolean>,
    isAutoScrollPinnedToBottomState: MutableState<Boolean>,
    hadEmptyCanvasBeforeContentState: MutableState<Boolean>,
    unreadTailMessageCountState: androidx.compose.runtime.MutableIntState,
    userSendScrollNonce: Int,
    isUnderBars: Boolean,
    isUserDragging: Boolean,
    isContentOccludedBelowComposer: Boolean,
    isCascadeStreaming: Boolean,
    isCascadeStreamingForDisplay: Boolean,
    isSendingActiveMessage: Boolean,
    isOfflineReconnecting: Boolean,
    pendingWaitingStep: CascadeStep?,
    subagentWaitingItemCount: Int,
    trailingLiveStatus: CascadeDisplayItem.TrailingLiveStatus?,
    activeQueuedMessagesCount: Int,
    activeUnsentSlotsCount: Int,
    terminalExpansionOverrides: SnapshotStateMap<String, Boolean>,
    readingPlaceKeeper: ChatReadingPlaceKeeper?,
    listState: LazyListState,
    scrollController: ChatScrollJobController,
    coldRevealAlpha: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    coldRevealOffsetPx: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    onScrollingForMediaChanged: (Boolean) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val chatContext = LocalContext.current
    var anchoredCascadeId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(activeCascadeId, listState) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { scrolling ->
                onScrollingForMediaChanged(scrolling)
                pagingState.chatScrollGate.setScrolling(scrolling)
            }
    }
    val latestOldestStepIndexState = rememberUpdatedState(chatState.activeSteps.firstOrNull()?.stepIndex ?: 0)
    LaunchedEffect(activeCascadeId, listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            val hasMeasured = info.viewportSize.height > 0 && info.visibleItemsInfo.isNotEmpty()
            val scrollable = listState.canScrollBackward || listState.canScrollForward
            ChatMeasuredScrollability(
                totalItemsCount = info.totalItemsCount,
                hasMeasured = hasMeasured,
                isScrollable = scrollable,
                oldestStepIndex = latestOldestStepIndexState.value,
            )
        }
            .distinctUntilChanged()
            .collect { measured ->
                pagingState.isTimelineContentScrollable = measured.isScrollable
                if (measured.hasMeasured) {
                    pagingState.measuredScrollabilityCascadeId = activeCascadeId
                    pagingState.measuredScrollabilityTotalItems = measured.totalItemsCount
                    pagingState.measuredScrollabilityOldestStep = measured.oldestStepIndex
                }
            }
    }
    DisposableEffect(activeCascadeId, listState) {
        onDispose {
            pagingState.chatScrollGate.setScrolling(false)
            scrollController.cancelAllScrollJobs()
        }
    }
    DisposableEffect(activeCascadeId) {
        onDispose {
            coordinator.chatStore.flushPendingDraftPersistence()
        }
    }
    LaunchedEffect(isUserDragging) {
        if (isUserDragging) {
            scrollController.cancelAllScrollJobs()
        }
    }

    val latestTrimmedSuffixCount by rememberUpdatedState(pagingSnapshot.boundedWindow.trimmedSuffixCount)
    val latestHiddenPrefixCount by rememberUpdatedState(pagingSnapshot.hiddenPrefixCount)
    val latestDisplayItems by rememberUpdatedState(displayItems)
    val latestRows = rememberUpdatedState(renderedRows)
    val latestParentRowIdByEntryKey = rememberUpdatedState(parentRowIdByEntryKey)
    val latestRenderedRowIdSet by rememberUpdatedState(renderedRowIdSet)
    val latestBodyCompleteness = rememberUpdatedState(pagingSnapshot.bodyCompleteness)
    val latestIsOccluded by rememberUpdatedState(isContentOccludedBelowComposer)
    val latestIsUserDragging by rememberUpdatedState(isUserDragging)

    LaunchedEffect(activeCascadeId, listState) {
        snapshotFlow {
            if (isReturningToPlaceState.value) {
                null
            } else {
                Triple(latestIsOccluded, listState.isScrollInProgress, latestIsUserDragging)
            }
        }
            .filterNotNull()
            .distinctUntilChanged()
            .collect { (occluded, scrolling, dragging) ->
                val decision = resolveNextAutoScrollPinnedState(
                    currentlyPinnedToBottom = isAutoScrollPinnedToBottomState.value,
                    isContentOccludedBelowComposer = occluded,
                    trimmedSuffixCount = latestTrimmedSuffixCount,
                    isScrolling = scrolling,
                    isUserDragging = dragging,
                    isProgrammaticScroll = scrollController.programmaticScrollDepth > 0,
                    isLoadingEarlierServerHistory = pagingState.isLoadingEarlierServerHistory,
                    isExplicitRemoteRevealPending = pagingState.isExplicitRemoteRevealPending,
                    isPreparingLocalBatch = pagingState.isPreparingLocalBatch,
                    scrollDirection = pagingState.latestQuantizedSignal?.direction ?: ChatScrollDirection.IDLE,
                )
                if (decision.shouldExpandTrimmedSuffix) {
                    pagingState.boundedWindowFirstVisibleDisplayIndex =
                        (latestDisplayItems.lastIndex - latestHiddenPrefixCount).coerceAtLeast(0)
                }
                isAutoScrollPinnedToBottomState.value = decision.isPinnedToBottom
            }
    }

    LaunchedEffect(activeCascadeId, userSendScrollNonce) {
        if (userSendScrollNonce <= 0) return@LaunchedEffect
        isAutoScrollPinnedToBottomState.value = true
        pagingState.boundedWindowFirstVisibleDisplayIndex = 0
        scrollController.snapListToBottom(maxPasses = 4, interruptActiveScroll = true)
        if (!latestIsUserDragging) {
            isAutoScrollPinnedToBottomState.value = true
        }
        anchoredCascadeId = activeCascadeId
    }

    LaunchedEffect(activeCascadeId, listState) {
        var previousViewportHeight = 0
        snapshotFlow { listState.layoutInfo.viewportSize.height }
            .distinctUntilChanged()
            .collectLatest { currentHeight ->
                val shrank = previousViewportHeight > 0 && currentHeight in 1 until previousViewportHeight
                if (!shrank) {
                    previousViewportHeight = currentHeight
                    return@collectLatest
                }
                delay(KEYBOARD_REST_MS)
                previousViewportHeight = currentHeight
                if (AntigravityScrollOcclusionMetrics.lazyListDistanceFromBottomPx(listState.layoutInfo) > 1 &&
                    !coordinator.isPictureMode &&
                    isAutoScrollPinnedToBottomState.value &&
                    !latestIsUserDragging &&
                    !pagingState.isPreparingLocalBatch &&
                    latestRows.value.isNotEmpty()
                ) {
                    scrollController.snapListToBottom(maxPasses = 3)
                }
            }
    }

    val openVisibilityTracker = remember(activeCascadeId) {
        ChatOpenVisibilityTracker(
            cascadeId = activeCascadeId,
            openedAtMonotonicMs = SystemClock.elapsedRealtime(),
        )
    }
    DisposableEffect(activeCascadeId, openVisibilityTracker) {
        onDispose {
            for (stage in openVisibilityTracker.recordLeave()) {
                coordinator.recordChatOpenStage(activeCascadeId, stage)
            }
        }
    }
    LaunchedEffect(activeCascadeId, listState, chatState.activeSteps.isNotEmpty()) {
        if (coordinator.isVerificationMode) return@LaunchedEffect
        val steps = chatState.activeSteps
        val hasWebPreview = withContext(Dispatchers.Default) {
            steps.any { it.plannerResponse?.response?.contains("<agent-embed") == true }
        }
        if (!hasWebPreview) return@LaunchedEffect
        do {
            delay(400L)
        } while (listState.isScrollInProgress)
        AndroidInlineWebViewPool.prewarm(chatContext)
    }
    LaunchedEffect(activeCascadeId, listState, openVisibilityTracker) {
        if (openVisibilityTracker.isFullyObserved) return@LaunchedEffect
        snapshotFlow {
            val parentMap = latestParentRowIdByEntryKey.value
            val visibleKeys = listState.layoutInfo.visibleItemsInfo
                .mapNotNullTo(HashSet()) { info ->
                    val rawKey = info.key as? String ?: return@mapNotNullTo null
                    parentMap[rawKey] ?: rawKey
                }
            Triple(visibleKeys, latestRows.value, latestBodyCompleteness.value)
        }.first { (visibleKeys, rows, completeness) ->
            val stages = openVisibilityTracker.observeFrame(
                nowMonotonicMs = SystemClock.elapsedRealtime(),
                visibleRowKeys = visibleKeys,
                renderedRows = rows,
                completeness = completeness,
            )
            for (stage in stages) {
                coordinator.recordChatOpenStage(activeCascadeId, stage)
            }
            openVisibilityTracker.isFullyObserved
        }
    }
    LaunchedEffect(activeCascadeId, listState) {
        snapshotFlow {
            val rows = latestRows.value
            val parentMap = latestParentRowIdByEntryKey.value
            listState.layoutInfo.visibleItemsInfo.any { visible ->
                val rawKey = visible.key as? String
                val mappedKey = if (rawKey != null) parentMap[rawKey] ?: rawKey else visible.key
                rows.any {
                    it.id == mappedKey &&
                        it is CascadeTimelineRow.SingleStep &&
                        it.step.hasReadableConversationText
                }
            }
        }.first { it }
        coordinator.recordChatOpenStage(activeCascadeId, "readable")
    }

    val previousUnreadTrackingStepsBox = remember(activeCascadeId) {
        arrayOf<List<CascadeStep>>(returnPlace?.seenSteps ?: chatState.activeSteps)
    }
    DisposableEffect(readingPlaceKeeper, activeCascadeId, listState) {
        val detach = readingPlaceKeeper?.attach {
            val anchor = if (isAutoScrollPinnedToBottomState.value) {
                null
            } else {
                captureCommitTimeAnchor(
                    visibleItems = listState.visibleItemSnapshots(),
                    renderedRowIdSet = latestRenderedRowIdSet,
                    monotonicNowMs = SystemClock.elapsedRealtime(),
                )
            }
            anchor?.let {
                ChatReadingPlace(
                    cascadeId = activeCascadeId,
                    anchor = it,
                    listIndex = listState.firstVisibleItemIndex,
                    listOffsetPx = listState.firstVisibleItemScrollOffset,
                    topItemId = pagingState.anchoredTopItemId,
                    hiddenPrefixCount = pagingState.anchoredHiddenPrefixCount,
                    totalItemCount = pagingState.lastTotalDisplayItemCount,
                    windowDisplayIndex = pagingState.boundedWindowFirstVisibleDisplayIndex,
                    seenSteps = previousUnreadTrackingStepsBox[0],
                    unreadCount = unreadTailMessageCountState.intValue,
                    turnFoldSession = turnFoldSession,
                    terminalExpansion = terminalExpansionOverrides,
                )
            }
        }
        onDispose { detach?.invoke() }
    }
    LaunchedEffect(activeCascadeId, chatState.activeSteps, isAutoScrollPinnedToBottomState.value) {
        if (isAutoScrollPinnedToBottomState.value) {
            if (unreadTailMessageCountState.intValue != 0) {
                unreadTailMessageCountState.intValue = 0
            }
        } else {
            val delta = ChatUnreadTailCounter.computeUnreadTailDelta(
                previousSteps = previousUnreadTrackingStepsBox[0],
                newSteps = chatState.activeSteps,
                isPinnedToBottom = false,
                isSameCascade = true,
            )
            if (delta > 0) {
                unreadTailMessageCountState.intValue = (unreadTailMessageCountState.intValue + delta).coerceAtMost(99)
            }
        }
        previousUnreadTrackingStepsBox[0] = chatState.activeSteps
    }

    LaunchedEffect(
        activeCascadeId,
        renderedRows.isNotEmpty(),
        isUnderBars,
        coordinator.isPictureMode,
        style.reducedMotion,
    ) {
        if (renderedRows.isNotEmpty() && !isUnderBars) {
            hadEmptyCanvasBeforeContentState.value = false
            if (coldRevealAlpha.value < 1f) {
                if (coordinator.isPictureMode || style.reducedMotion) {
                    coldRevealAlpha.snapTo(1f)
                    coldRevealOffsetPx.snapTo(0f)
                } else {
                    withFrameNanos { }
                    launch {
                        coldRevealAlpha.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(durationMillis = 160, easing = AntigravityMotion.EaseOutEasing),
                        )
                    }
                    launch {
                        coldRevealOffsetPx.animateTo(
                            targetValue = 0f,
                            animationSpec = tween(durationMillis = 180, easing = AntigravityMotion.EaseOutEasing),
                        )
                    }
                }
            }
        }
    }

    val lastActiveStep = chatState.activeSteps.lastOrNull()
    val hasRenderedRows = renderedRows.isNotEmpty()
    val lastRenderedRowId = renderedRows.lastOrNull()?.id
    val hasTrailingLiveRunningLine = trailingLiveStatus != null
    val tailFollowSignature = remember(
        chatState.activeSteps.size,
        displayItems.size,
        lastActiveStep?.stepIndex,
        lastActiveStep?.plannerResponse?.response?.length,
        lastActiveStep?.plannerResponse?.thinking?.length,
        lastActiveStep?.userInput?.length,
        lastActiveStep?.runCommand?.outputPreview?.length,
        lastActiveStep?.status,
        pagingSnapshot.renderedItems.lastOrNull()?.id,
        pagingSnapshot.renderedItems.size,
        renderedRows.size,
        lastRenderedRowId,
        hasRenderedRows,
        pagingSnapshot.hiddenPrefixCount > 0,
        subagentWaitingItemCount,
        isCascadeStreamingForDisplay,
        isSendingActiveMessage,
        trailingLiveStatus,
        hasTrailingLiveRunningLine,
        activeQueuedMessagesCount,
        activeUnsentSlotsCount,
        isOfflineReconnecting,
        pagingSnapshot.runningTaskCount > 0,
    ) {
        var h = chatState.activeSteps.size * 31 + displayItems.size
        h = h * 31 + (lastActiveStep?.stepIndex ?: -1)
        h = h * 31 + (lastActiveStep?.plannerResponse?.response?.length ?: 0)
        h = h * 31 + (lastActiveStep?.plannerResponse?.thinking?.length ?: 0)
        h = h * 31 + (lastActiveStep?.userInput?.length ?: 0)
        h = h * 31 + (lastActiveStep?.runCommand?.outputPreview?.length ?: 0)
        h = h * 31 + (lastActiveStep?.status?.ordinal ?: 0)
        h = h * 31 + (pagingSnapshot.renderedItems.lastOrNull()?.id?.hashCode() ?: 0)
        h = h * 31 + pagingSnapshot.renderedItems.size
        h = h * 31 + renderedRows.size
        h = h * 31 + (lastRenderedRowId?.hashCode() ?: 0)
        h = h * 31 + if (hasRenderedRows) 1 else 0
        h = h * 31 + if (pagingSnapshot.hiddenPrefixCount > 0) 1 else 0
        h = h * 31 + subagentWaitingItemCount
        h = h * 31 + if (isCascadeStreamingForDisplay) 1 else 0
        h = h * 31 + if (isSendingActiveMessage) 1 else 0
        h = h * 31 + (trailingLiveStatus?.hashCode() ?: 0)
        h = h * 31 + if (hasTrailingLiveRunningLine) 1 else 0
        h = h * 31 + activeQueuedMessagesCount * 7 + activeUnsentSlotsCount
        h = h * 31 + if (isOfflineReconnecting) 1 else 0
        h = h * 31 + if (pagingSnapshot.runningTaskCount > 0) 1 else 0
        h
    }

    LaunchedEffect(activeCascadeId, tailFollowSignature) {
        val didBackfillHistoryPrepend = pagingSnapshot.tailWindow.didBackfillHistoryPrepend
        val previousDisplayItemCount = pagingState.lastTotalDisplayItemCount
        val newlyAddedDisplayItemCount = (displayItems.size - previousDisplayItemCount).coerceAtLeast(0)
        pagingState.anchoredTopItemId = pagingSnapshot.tailWindow.nextAnchoredTopItemId
        pagingState.anchoredHiddenPrefixCount = pagingSnapshot.tailWindow.nextAnchoredHiddenPrefixCount
        pagingState.lastTotalDisplayItemCount = displayItems.size

        if (isReturningToPlaceState.value && returnPlace != null && renderedRows.isNotEmpty()) {
            scrollController.programmaticScrollDepth += 1
            try {
                listState.returnTo(returnPlace.anchor, renderedRowIds)
            } finally {
                scrollController.programmaticScrollDepth = (scrollController.programmaticScrollDepth - 1).coerceAtLeast(0)
                pagingState.viewportScrollTracker.markLayoutCompensationApplied()
            }
            isReturningToPlaceState.value = false
        }

        if (!coordinator.isPictureMode && renderedRows.isNotEmpty()) {
            val isInitialAnchor = anchoredCascadeId != activeCascadeId
            if (shouldSnapListToBottomOnTailFollow(
                    isVerificationMode = coordinator.isPictureMode,
                    hasRenderedRows = renderedRows.isNotEmpty(),
                    isInitialAnchor = isInitialAnchor,
                    didBackfillHistoryPrepend = didBackfillHistoryPrepend,
                    isAutoScrollPinnedToBottom = isAutoScrollPinnedToBottomState.value,
                    isPreparingLocalBatch = pagingState.isPreparingLocalBatch,
                    isLoadingEarlierServerHistory = pagingState.isLoadingEarlierServerHistory,
                    isExplicitRemoteRevealPending = pagingState.isExplicitRemoteRevealPending,
                    isOpenScreenFillActive = pagingState.openScreenFillState.isActive,
                )
            ) {
                val shouldGlideSmoothly = !isInitialAnchor &&
                    !didBackfillHistoryPrepend &&
                    !pagingState.openScreenFillState.isActive &&
                    pagingState.hasSettledInitialScroll &&
                    !isCascadeStreaming &&
                    !style.reducedMotion &&
                    !pagingState.isPullRefreshing &&
                    newlyAddedDisplayItemCount in 1..ChatTimelineTransitionMode.MAX_INDIVIDUAL_TAIL_ANIMATED_ITEMS
                if (shouldGlideSmoothly) {
                    scrollController.programmaticScrollDepth += 1
                    try {
                        withFrameNanos { }
                        listState.animateScrollToBottom()
                    } finally {
                        scrollController.programmaticScrollDepth = (scrollController.programmaticScrollDepth - 1).coerceAtLeast(0)
                        pagingState.viewportScrollTracker.markLayoutCompensationApplied()
                    }
                } else {
                    scrollController.snapListToBottom(
                        maxPasses = if (didBackfillHistoryPrepend) 4 else 3,
                        requiredSettledFrames = 1,
                    )
                }
                if (!pagingSnapshot.isAwaitingHistoricalPrefix) {
                    anchoredCascadeId = activeCascadeId
                }
            } else if (isInitialAnchor && !isAutoScrollPinnedToBottomState.value) {
                anchoredCascadeId = activeCascadeId
            }
            if (!pagingState.hasSettledInitialScroll &&
                !chatState.isLoadingSteps &&
                (!pagingSnapshot.isAwaitingHistoricalPrefix || pagingSnapshot.renderedItems.isNotEmpty())
            ) {
                pagingState.hasSettledInitialScroll = true
            }
        }
    }

    val opensAtInlineDemoApproval = shouldOpenDemoChatAtInlineApproval(
        isVerificationMode = coordinator.isPictureMode,
        hasPendingApproval = pendingWaitingStep != null,
        hasRenderedRows = renderedRows.isNotEmpty(),
    )
    LaunchedEffect(activeCascadeId, opensAtInlineDemoApproval) {
        if (opensAtInlineDemoApproval && returnPlace == null) {
            scrollController.snapListToBottom(maxPasses = 4, requiredSettledFrames = 2)
        }
    }
}

@Composable
private fun ChatTimelinePagingEffects(
    coordinator: AntigravityCoreCoordinator,
    connectionState: ConnectionState,
    chatState: CascadeChatState,
    activeCascadeId: String,
    displayItems: List<CascadeDisplayItem>,
    renderedRows: List<CascadeTimelineRow>,
    renderedRowIds: List<String>,
    renderedRowIdSet: Set<String>,
    pagingState: ChatHistoryPagingState,
    pagingSnapshot: ChatPagingDerivedSnapshot,
    isAutoScrollPinnedToBottomState: MutableState<Boolean>,
    isUserDragging: Boolean,
    isCascadeStreaming: Boolean,
    listState: LazyListState,
    scrollController: ChatScrollJobController,
    scope: CoroutineScope,
) {
    val latestRows = rememberUpdatedState(renderedRows)
    val latestRenderedRowIds by rememberUpdatedState(renderedRowIds)
    val latestRenderedRowIdSet by rememberUpdatedState(renderedRowIdSet)
    val latestAllItemIds by rememberUpdatedState(pagingSnapshot.allItemIds)
    val latestDisplayItems by rememberUpdatedState(displayItems)
    val latestHiddenPrefixCount by rememberUpdatedState(pagingSnapshot.hiddenPrefixCount)
    val latestExpandedEvidenceIds by rememberUpdatedState(chatState.expandedEvidenceGroupIds)
    val latestExtraStepsByGroup by rememberUpdatedState(chatState.additionalEvidenceStepsByGroup)
    val latestIsVerificationMode by rememberUpdatedState(coordinator.isVerificationMode)
    val latestRenderedItemCount by rememberUpdatedState(pagingSnapshot.renderedItems.size)
    val latestIsUserDragging by rememberUpdatedState(isUserDragging)
    val trailingDisplayItemId = displayItems.lastOrNull()?.let { last ->
        if (last is CascadeDisplayItem.Single && last.step.isWaitingForUser) {
            displayItems.dropLast(1).lastOrNull { !(it is CascadeDisplayItem.Single && it.step.isWaitingForUser) }?.id ?: last.id
        } else {
            last.id
        }
    }
    val latestTrailingDisplayItemId by rememberUpdatedState(trailingDisplayItemId)

    var localPrepJob by remember(activeCascadeId) { mutableStateOf<Job?>(null) }
    var inFlightPrepTargetHidden by remember(activeCascadeId) { mutableStateOf<Int?>(null) }

    fun triggerLocalHistoryExpansion(
        triggerTopDistanceDp: Float,
        isManualTap: Boolean,
        preserveBottomPin: Boolean = false,
    ) {
        if (pagingState.isPullRefreshing) return
        val currentHidden = latestHiddenPrefixCount
        if (currentHidden <= 0) return
        val (targetHidden, targetAnchorId) = expandOlderChatTailWindow(
            itemIds = latestAllItemIds,
            currentHiddenPrefixCount = currentHidden,
            pageSize = CHAT_TAIL_WINDOW_DEFAULT_PAGE_SIZE,
        )
        if (targetHidden >= currentHidden) return
        if (pagingState.isPreparingLocalBatch || inFlightPrepTargetHidden == targetHidden) return
        val prepCascadeId = activeCascadeId
        val prepStartNs = SystemClock.elapsedRealtimeNanos()
        val displaySnapshot = latestDisplayItems
        val expandedSnapshot = latestExpandedEvidenceIds
        val revealedSnapshot = latestExtraStepsByGroup
        val trailingIdSnapshot = latestTrailingDisplayItemId
        pagingState.isPreparingLocalBatch = true
        inFlightPrepTargetHidden = targetHidden
        if (!preserveBottomPin) {
            pagingState.hasExploredHistoryInSession = true
        }
        val localExpandStartMs = SystemClock.elapsedRealtime()
        pagingState.localExpandStartedAtMs = localExpandStartMs
        pagingState.isLocalExpandDelayElapsed = false
        pagingState.localExpandDelayTracker.begin(localExpandStartMs)
        pagingState.localExpandDelayTimerJob?.cancel()
        pagingState.localExpandDelayTimerJob = scope.launch {
            delay(AndroidChatHistoryPagingConstants.LOCAL_EXPAND_LOADING_DELAY_MS + 1L)
            if (pagingState.isPreparingLocalBatch && pagingState.localExpandStartedAtMs == localExpandStartMs) {
                pagingState.isLocalExpandDelayElapsed = true
                pagingState.localExpandDelayTracker.poll(
                    nowMonotonicMs = SystemClock.elapsedRealtime(),
                    isAtTopBoundary = !isAutoScrollPinnedToBottomState.value &&
                        !pagingState.isPullRefreshing &&
                        (pagingState.latestQuantizedSignal?.isAtTopBoundary == true),
                )
            }
        }
        localPrepJob = scope.launch {
            try {
                val batchSize = currentHidden - targetHidden
                if (batchSize > 12 && currentHidden <= displaySnapshot.size) {
                    val sliceToPrepare = displaySnapshot.subList(targetHidden, currentHidden)
                    withContext(Dispatchers.Default) {
                        CascadeTimelineRow.flatten(
                            items = sliceToPrepare,
                            expandedEvidenceGroupIds = expandedSnapshot,
                            trailingDisplayItemId = trailingIdSnapshot,
                            additionalEvidenceStepsByGroup = revealedSnapshot,
                            initialExpandedStepLimit = CascadeTimelineRow.DEFAULT_INITIAL_EXPANDED_STEP_LIMIT,
                        )
                    }
                }
                if (prepCascadeId != activeCascadeId || pagingState.isPullRefreshing) return@launch
                val liveHidden = latestHiddenPrefixCount
                if (liveHidden <= targetHidden) return@launch
                val commitVisibleInfos = Snapshot.withoutReadObservation {
                    listState.layoutInfo.visibleItemsInfo.map { info ->
                        ChatVisibleItemSnapshot(
                            index = info.index,
                            key = info.key as? String,
                            offsetPx = info.offset,
                            sizePx = info.size,
                        )
                    }
                }
                val commitAnchor = captureCommitTimeAnchor(
                    visibleItems = commitVisibleInfos,
                    renderedRowIdSet = latestRenderedRowIdSet,
                    monotonicNowMs = SystemClock.elapsedRealtime(),
                )
                if (!preserveBottomPin) {
                    pagingState.pendingCommitAnchor = commitAnchor
                    pagingState.pendingCommitTriggerTopDistanceDp = triggerTopDistanceDp
                    pagingState.pendingCommitPrepLatencyMs = (SystemClock.elapsedRealtimeNanos() - prepStartNs) / 1_000_000.0
                    isAutoScrollPinnedToBottomState.value = false
                }
                pagingState.anchoredTopItemId = targetAnchorId
                pagingState.anchoredHiddenPrefixCount = targetHidden
                pagingState.lastTotalDisplayItemCount = latestDisplayItems.size
                pagingState.remoteRelayTracker.onUserConsumedCachedPrefix()
                if (isManualTap) {
                    pagingState.pagingInstrumentation.recordRemotePrefetchHit()
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                pagingState.localExpandDelayTimerJob?.cancel()
                pagingState.localExpandDelayTimerJob = null
                pagingState.localExpandDelayTracker.complete()
                pagingState.localExpandStartedAtMs = null
                pagingState.isLocalExpandDelayElapsed = false
                pagingState.isPreparingLocalBatch = false
                inFlightPrepTargetHidden = null
            }
        }
    }

    DisposableEffect(activeCascadeId) {
        onDispose {
            localPrepJob?.cancel()
            localPrepJob = null
            pagingState.localExpandDelayTimerJob?.cancel()
            pagingState.localExpandDelayTimerJob = null
            pagingState.localExpandDelayTracker.complete()
        }
    }

    val previousRenderedRowIdsBox = remember(activeCascadeId) { arrayOf<List<String>>(emptyList()) }
    val externalTopPrependAnchor = remember(activeCascadeId, renderedRowIds) {
        val previousIds = previousRenderedRowIdsBox[0]
        previousRenderedRowIdsBox[0] = renderedRowIds
        if (previousIds.isEmpty() ||
            isAutoScrollPinnedToBottomState.value ||
            coordinator.isVerificationMode ||
            pagingState.pendingCommitAnchor != null
        ) {
            null
        } else {
            val visibleInfos = Snapshot.withoutReadObservation {
                listState.layoutInfo.visibleItemsInfo.map { info ->
                    ChatVisibleItemSnapshot(
                        index = info.index,
                        key = info.key as? String,
                        offsetPx = info.offset,
                        sizePx = info.size,
                    )
                }
            }
            val previousIdSet = previousIds.toHashSet()
            val visibleOrderedContentIds = visibleInfos.mapNotNull { info ->
                info.key?.takeIf { it in previousIdSet }
            }
            val anchorId = resolveChatTopPrependAnchorId(
                previousContentIds = previousIds,
                newContentIds = renderedRowIds,
                visibleOrderedContentIds = visibleOrderedContentIds,
                isAutoScrollPinnedToBottom = isAutoScrollPinnedToBottomState.value,
            )
            if (anchorId != null) {
                captureCommitTimeAnchor(
                    visibleItems = visibleInfos,
                    renderedRowIdSet = previousIdSet,
                    monotonicNowMs = SystemClock.elapsedRealtime(),
                )
            } else {
                null
            }
        }
    }

    LaunchedEffect(activeCascadeId, renderedRowIds, pagingState.pendingCommitAnchor, externalTopPrependAnchor) {
        val commitAnchor = pagingState.pendingCommitAnchor ?: externalTopPrependAnchor ?: return@LaunchedEffect
        val wasLocalCommit = pagingState.pendingCommitAnchor != null
        val triggerDistDp = pagingState.pendingCommitTriggerTopDistanceDp
        val prepMs = pagingState.pendingCommitPrepLatencyMs
        pagingState.pendingCommitAnchor = null
        if (pagingState.isExplicitRemoteRevealPending) {
            pagingState.isExplicitRemoteRevealPending = false
            pagingState.remoteRelayTracker.clearExplicitRevealLatch()
        }
        withFrameNanos { }
        if (isAutoScrollPinnedToBottomState.value) return@LaunchedEffect
        val postVisibleInfos = listState.layoutInfo.visibleItemsInfo.map { info ->
            ChatVisibleItemSnapshot(
                index = info.index,
                key = info.key as? String,
                offsetPx = info.offset,
                sizePx = info.size,
            )
        }
        val topChromeCount = if (latestRenderedRowIds.isNotEmpty()) 1 else 0
        val plan = evaluatePostCommitAnchorCorrection(
            anchor = commitAnchor,
            postCommitVisibleItems = postVisibleInfos,
            newRenderedRowIds = latestRenderedRowIds,
            topChromeCount = topChromeCount,
        )
        when (plan) {
            is ChatAnchorCorrectionPlan.NoCorrectionNeeded -> {
                if (wasLocalCommit) {
                    pagingState.pagingInstrumentation.recordLocalExpansion(
                        triggerTopDistanceDp = triggerDistDp,
                        prepLatencyMs = prepMs,
                        preservedFlingWithoutScrollToItem = true,
                        measuredAnchorDriftPx = plan.measuredDriftPx,
                    )
                }
            }
            is ChatAnchorCorrectionPlan.AdjustToItem -> {
                scrollController.programmaticScrollDepth += 1
                pagingState.viewportScrollTracker.markLayoutCompensationApplied()
                try {
                    listState.scrollToItem(
                        index = plan.targetListIndex,
                        scrollOffset = plan.scrollOffsetPx,
                    )
                    if (plan.scrollByPx != 0f) {
                        listState.scrollBy(plan.scrollByPx)
                    }
                } finally {
                    scrollController.programmaticScrollDepth = (scrollController.programmaticScrollDepth - 1).coerceAtLeast(0)
                    pagingState.viewportScrollTracker.markLayoutCompensationApplied()
                }
                if (wasLocalCommit) {
                    pagingState.pagingInstrumentation.recordLocalExpansion(
                        triggerTopDistanceDp = triggerDistDp,
                        prepLatencyMs = prepMs,
                        preservedFlingWithoutScrollToItem = false,
                        measuredAnchorDriftPx = plan.measuredDriftPx,
                    )
                }
            }
        }
    }

    LaunchedEffect(activeCascadeId, pagingState.olderMessagesLoadNonce) {
        if (pagingState.olderMessagesLoadNonce <= 0 || pagingState.isPullRefreshing) return@LaunchedEffect
        val signal = pagingState.latestQuantizedSignal
        triggerLocalHistoryExpansion(
            triggerTopDistanceDp = signal?.distanceToLocalTopDp ?: 0f,
            isManualTap = true,
        )
    }

    LaunchedEffect(activeCascadeId, listState) {
        snapshotFlow {
            val layout = listState.layoutInfo
            ChatViewportSnapshot(
                viewportHeightPx = layout.viewportSize.height,
                density = pagingState.latestDensity,
                totalItemsCount = layout.totalItemsCount,
                firstVisibleItemIndex = listState.firstVisibleItemIndex,
                firstVisibleItemScrollOffsetPx = listState.firstVisibleItemScrollOffset,
                visibleItems = layout.visibleItemsInfo.map { info ->
                    ChatVisibleItemSnapshot(
                        index = info.index,
                        key = info.key as? String,
                        offsetPx = info.offset,
                        sizePx = info.size,
                    )
                },
                isScrollInProgress = listState.isScrollInProgress,
                isUserDragging = latestIsUserDragging,
                isProgrammaticScroll = scrollController.programmaticScrollDepth > 0,
                isPullRefreshing = pagingState.isPullRefreshing,
                isOverscrollBouncing = false,
                isPinnedToBottom = isAutoScrollPinnedToBottomState.value,
                hasSettledInitialScroll = pagingState.hasSettledInitialScroll,
                monotonicNowMs = SystemClock.elapsedRealtime(),
            )
        }.collect { rawSnapshot ->
            if (latestIsVerificationMode) return@collect
            val topChromeCount = if (latestRenderedRowIds.isNotEmpty()) 1 else 0
            val (signal, quantizedChanged) = pagingState.viewportScrollTracker.sample(
                snapshot = rawSnapshot,
                renderedRowIdSet = latestRenderedRowIdSet,
                topChromeCount = topChromeCount,
            )
            if (!quantizedChanged) return@collect
            pagingState.latestQuantizedSignal = signal
            if (!isAutoScrollPinnedToBottomState.value && signal.direction == ChatScrollDirection.UPWARD_TOWARD_OLDER) {
                pagingState.hasExploredHistoryInSession = true
            }
            if (!isAutoScrollPinnedToBottomState.value && latestRenderedItemCount > 0) {
                val approxDisplayIdx = signal.firstVisibleContentRowIndex
                    .coerceIn(0, (latestRenderedItemCount - 1).coerceAtLeast(0))
                if (abs(approxDisplayIdx - pagingState.boundedWindowFirstVisibleDisplayIndex) >= 16) {
                    pagingState.boundedWindowFirstVisibleDisplayIndex = approxDisplayIdx
                }
            }

            val localDecision = evaluateLocalHistoryExpansion(
                signal = signal,
                hiddenPrefixCount = latestHiddenPrefixCount,
                hasSettledInitialScroll = pagingState.hasSettledInitialScroll,
                isAutoScrollPinnedToBottom = isAutoScrollPinnedToBottomState.value,
                isProgrammaticScroll = scrollController.programmaticScrollDepth > 0,
                isPullRefreshing = pagingState.isPullRefreshing,
                isPreparingLocalBatch = pagingState.isPreparingLocalBatch,
                isExplicitManualRequest = false,
                wasInTriggerZone = pagingState.wasInLocalTriggerZone,
            )
            pagingState.wasInLocalTriggerZone = localDecision.nextInTriggerZone
            var cacheRevealTriggeredExplicitFollowUp = false
            if (localDecision.shouldExpand) {
                triggerLocalHistoryExpansion(
                    triggerTopDistanceDp = signal.distanceToLocalTopDp,
                    isManualTap = false,
                )
            } else if (latestHiddenPrefixCount == 0 &&
                pagingState.hasSettledInitialScroll &&
                !isAutoScrollPinnedToBottomState.value &&
                !pagingState.isPullRefreshing &&
                scrollController.programmaticScrollDepth == 0 &&
                signal.direction == ChatScrollDirection.UPWARD_TOWARD_OLDER &&
                signal.distanceToLocalTopDp <= localDecision.enterThresholdDp
            ) {
                val gapStep = pagingState.latestContiguousLocalPrefix.nextRemoteGapEndExclusive
                if (gapStep > 0 && coordinator.cachedContiguousFloorBefore(activeCascadeId, gapStep) < gapStep) {
                    pagingState.isExplicitRemoteRevealPending = true
                    coordinator.revealCachedEarlierHistoryPage(
                        cascadeId = activeCascadeId,
                        beforeStepIndex = gapStep,
                        pageSize = (gapStep - coordinator.cachedContiguousFloorBefore(activeCascadeId, gapStep))
                            .coerceIn(1, ChatHistoryPagingConstants.PROCESS_SPAN_SEARCH_BUDGET_STEPS),
                        knownStepCount = pagingState.latestActiveSummary?.stepCount ?: 0,
                    )
                    pagingState.remoteRelayTracker.onUserConsumedCachedPrefix()
                    pagingState.pagingInstrumentation.recordRemotePrefetchHit()
                    val revealedSteps = coordinator.chatState.value.stepsByCascadeId[activeCascadeId].orEmpty()
                    val nextProcessStart = ChatViewportHistory.processOnlyPrefix(
                        steps = revealedSteps,
                        before = gapStep,
                        remaining = ChatHistoryPagingConstants.PROCESS_SPAN_SEARCH_BUDGET_STEPS,
                    )
                    if (nextProcessStart != null && nextProcessStart > 0) {
                        val remainingAfterCache = (
                            ChatHistoryPagingConstants.PROCESS_SPAN_SEARCH_BUDGET_STEPS -
                                (gapStep - nextProcessStart)
                            ).coerceAtLeast(1)
                        cacheRevealTriggeredExplicitFollowUp = true
                        pagingState.requestRemoteHistoryPaging(
                            triggerSource = ChatHistoryPagingTriggerSource.EXPLICIT_TOP_OR_RETRY,
                            signalOverride = signal,
                            isProgrammaticScroll = false,
                            beforeStepIndexOverride = nextProcessStart,
                            initialRemainingSearchSteps = remainingAfterCache,
                        )
                    }
                }
            }

            if (signal.distanceToLocalTopDp > 5_000f && scrollController.programmaticScrollDepth == 0 &&
                pagingState.hasSettledInitialScroll && signal.direction == ChatScrollDirection.DOWNWARD_TOWARD_NEWER &&
                pagingState.remoteRelayTracker.allowViewportChange(SystemClock.elapsedRealtime())
            ) {
                val guardRows = ceil(3_000f / signal.estimatedRowHeightDp.coerceAtLeast(1f)).toInt()
                val row = latestRows.value.getOrNull(signal.firstVisibleContentRowIndex - guardRows)
                if (row is CascadeTimelineRow.SingleStep) {
                    coordinator.trimHistorySubscription(activeCascadeId, row.step.stepIndex)
                }
            }

            if (!cacheRevealTriggeredExplicitFollowUp) {
                pagingState.requestRemoteHistoryPaging(
                    triggerSource = ChatHistoryPagingTriggerSource.SCROLL_PROGRESS,
                    signalOverride = signal,
                    isProgrammaticScroll = scrollController.programmaticScrollDepth > 0,
                )
            }

            val gapStep = pagingState.latestContiguousLocalPrefix.nextRemoteGapEndExclusive
            val pausedAtFailedBoundary = pagingState.remoteRelayTracker.failedBoundaryStepIndex != null &&
                pagingState.remoteRelayTracker.failedBoundaryStepIndex == gapStep
            if (!cacheRevealTriggeredExplicitFollowUp &&
                latestHiddenPrefixCount == 0 &&
                pagingState.latestHasUnloadedServerPrefix &&
                pagingState.hasSettledInitialScroll &&
                pagingState.isTimelineContentScrollable &&
                !isAutoScrollPinnedToBottomState.value &&
                !pagingState.isPullRefreshing &&
                scrollController.programmaticScrollDepth == 0 &&
                !pausedAtFailedBoundary &&
                signal.direction != ChatScrollDirection.DOWNWARD_TOWARD_NEWER &&
                (signal.isAtTopBoundary || signal.wasChromeAtIndexZero || signal.firstVisibleContentRowIndex <= 1)
            ) {
                pagingState.requestRemoteHistoryPaging(
                    triggerSource = ChatHistoryPagingTriggerSource.EXPLICIT_TOP_OR_RETRY,
                    signalOverride = signal,
                )
            }
        }
    }

    LaunchedEffect(
        activeCascadeId,
        pagingSnapshot.isAtTopBoundaryNow,
        pagingSnapshot.hiddenPrefixCount,
        pagingSnapshot.hasUnloadedServerHistoryPrefix,
        pagingState.hasSettledInitialScroll,
        isAutoScrollPinnedToBottomState.value,
        pagingState.isPullRefreshing,
        pagingState.isSilentIdlePreloadingEarlierHistory,
    ) {
        if (coordinator.isVerificationMode ||
            !pagingState.isTimelineContentScrollable ||
            !pagingState.hasSettledInitialScroll ||
            !pagingSnapshot.isAtTopBoundaryNow ||
            pagingSnapshot.hiddenPrefixCount > 0 ||
            !pagingSnapshot.hasUnloadedServerHistoryPrefix ||
            isAutoScrollPinnedToBottomState.value ||
            pagingState.isPullRefreshing ||
            scrollController.programmaticScrollDepth > 0
        ) {
            return@LaunchedEffect
        }
        val gapStep = pagingState.latestContiguousLocalPrefix.nextRemoteGapEndExclusive
        val pausedAtFailedBoundary = pagingState.remoteRelayTracker.failedBoundaryStepIndex != null &&
            pagingState.remoteRelayTracker.failedBoundaryStepIndex == gapStep
        if (pausedAtFailedBoundary && !pagingState.remoteRelayTracker.isSilentPrefetchInFlight) {
            return@LaunchedEffect
        }
        pagingState.requestRemoteHistoryPaging(
            triggerSource = ChatHistoryPagingTriggerSource.EXPLICIT_TOP_OR_RETRY,
        )
    }

    val previousPinnedRowIdsBox = remember(activeCascadeId) { arrayOf<List<String>>(emptyList()) }
    SideEffect {
        val prevIds = previousPinnedRowIdsBox[0]
        previousPinnedRowIdsBox[0] = renderedRowIds
        if (prevIds.isNotEmpty() &&
            isAutoScrollPinnedToBottomState.value &&
            !isUserDragging &&
            !coordinator.isPictureMode &&
            renderedRowIds.size > prevIds.size &&
            renderedRowIds.lastOrNull() == prevIds.lastOrNull() &&
            renderedRowIds.firstOrNull() != prevIds.firstOrNull()
        ) {
            val targetIdx = maxOf(renderedRowIds.size, listState.layoutInfo.totalItemsCount - 1)
            listState.requestScrollToItem(index = targetIdx, scrollOffset = 0)
        }
    }

    ChatOpenScreenFillEffect(
        coordinator = coordinator,
        connectionState = connectionState,
        chatState = chatState,
        activeCascadeId = activeCascadeId,
        renderedRowCount = renderedRows.size,
        pagingState = pagingState,
        pagingSnapshot = pagingSnapshot,
        isAutoScrollPinnedToBottom = isAutoScrollPinnedToBottomState.value,
        isUserDragging = isUserDragging,
        listState = listState,
        onRevealLocal = {
            triggerLocalHistoryExpansion(
                triggerTopDistanceDp = 0f,
                isManualTap = false,
                preserveBottomPin = true,
            )
        },
    )

    LaunchedEffect(activeCascadeId, pagingSnapshot.hiddenPrefixCount, pagingState.hasSettledInitialScroll) {
        if (pagingSnapshot.hiddenPrefixCount <= 0 || !pagingState.hasSettledInitialScroll || coordinator.isVerificationMode) {
            return@LaunchedEffect
        }
        val signal = pagingState.latestQuantizedSignal ?: return@LaunchedEffect
        val decision = evaluateLocalHistoryExpansion(
            signal = signal,
            hiddenPrefixCount = pagingSnapshot.hiddenPrefixCount,
            hasSettledInitialScroll = pagingState.hasSettledInitialScroll,
            isAutoScrollPinnedToBottom = isAutoScrollPinnedToBottomState.value,
            isProgrammaticScroll = scrollController.programmaticScrollDepth > 0,
            isPullRefreshing = pagingState.isPullRefreshing,
            isPreparingLocalBatch = pagingState.isPreparingLocalBatch,
            isExplicitManualRequest = false,
            wasInTriggerZone = pagingState.wasInLocalTriggerZone,
        )
        if (decision.shouldExpand) {
            triggerLocalHistoryExpansion(
                triggerTopDistanceDp = signal.distanceToLocalTopDp,
                isManualTap = false,
            )
        }
    }

    DisposableEffect(coordinator, activeCascadeId, isAutoScrollPinnedToBottomState.value) {
        coordinator.setHistoryBrowsingActiveForPreload(
            activeCascadeId.isNotEmpty() && !isAutoScrollPinnedToBottomState.value,
        )
        onDispose {
            coordinator.setHistoryBrowsingActiveForPreload(false)
        }
    }

    var previousReachableForHistoryRetry by remember(activeCascadeId) {
        mutableStateOf(
            connectionState.isDeviceNetworkReachable &&
                connectionState.isConnected &&
                (!connectionState.hasPairedBackend || pagingState.latestIsHostOnline),
        )
    }
    LaunchedEffect(
        activeCascadeId,
        connectionState.isDeviceNetworkReachable,
        connectionState.isConnected,
        connectionState.hasPairedBackend,
        pagingState.latestIsHostOnline,
    ) {
        val nowOnline = connectionState.isDeviceNetworkReachable &&
            connectionState.isConnected &&
            (!connectionState.hasPairedBackend || pagingState.latestIsHostOnline)
        val recovered = !previousReachableForHistoryRetry && nowOnline
        previousReachableForHistoryRetry = nowOnline
        if (recovered && !coordinator.isVerificationMode) {
            if (pagingState.openScreenFillState.isActive &&
                (pagingState.failedEarlierServerHistoryBeforeStepIndex != null ||
                    pagingState.remoteRelayTracker.failedBoundaryStepIndex != null)
            ) {
                pagingState.remoteRelayTracker.clearFailureBoundary()
                coordinator.clearHistoryPagingFailureBoundary(activeCascadeId)
                pagingState.failedEarlierServerHistoryBeforeStepIndex = null
                pagingState.earlierServerHistoryErrorMessage = null
            } else if ((!isAutoScrollPinnedToBottomState.value || !pagingSnapshot.bodyCompleteness.hasReadableBody) &&
                pagingSnapshot.hasUnloadedServerHistoryPrefix &&
                pagingSnapshot.hiddenPrefixCount == 0 &&
                !pagingState.isLoadingEarlierServerHistory &&
                (pagingState.failedEarlierServerHistoryBeforeStepIndex != null ||
                    pagingState.remoteRelayTracker.failedBoundaryStepIndex != null)
            ) {
                pagingState.remoteRelayTracker.clearFailureBoundary()
                coordinator.clearHistoryPagingFailureBoundary(activeCascadeId)
                pagingState.failedEarlierServerHistoryBeforeStepIndex = null
                pagingState.earlierServerHistoryErrorMessage = null
                pagingState.requestRemoteHistoryPaging(
                    triggerSource = ChatHistoryPagingTriggerSource.EXPLICIT_TOP_OR_RETRY,
                )
            }
        }
    }

    LaunchedEffect(
        activeCascadeId,
        pagingState.hasSettledInitialScroll,
        pagingSnapshot.hasUnloadedServerHistoryPrefix,
        pagingSnapshot.activeFirstStepIndex,
        isCascadeStreaming,
        pagingState.isPullRefreshing,
        pagingSnapshot.isAwaitingHistoricalPrefix,
        pagingState.isAppInForeground,
        connectionState.isDeviceNetworkReachable,
        connectionState.isNetworkingSuspended,
        connectionState.isNetworkExpensiveOrConstrained,
    ) {
        if (!pagingState.hasSettledInitialScroll ||
            !pagingSnapshot.hasUnloadedServerHistoryPrefix ||
            pagingSnapshot.activeFirstStepIndex <= 0 ||
            isCascadeStreaming ||
            pagingState.isPullRefreshing ||
            pagingSnapshot.isAwaitingHistoricalPrefix ||
            !pagingState.isAppInForeground ||
            coordinator.isVerificationMode ||
            pagingState.remoteRelayTracker.hasAlreadyIdlePreloaded ||
            !connectionState.isDeviceNetworkReachable ||
            connectionState.isNetworkingSuspended ||
            connectionState.isNetworkExpensiveOrConstrained
        ) {
            return@LaunchedEffect
        }
        delay(AndroidChatHistoryPagingConstants.IDLE_PREFETCH_DELAY_MS)
        pagingState.requestRemoteHistoryPaging(
            triggerSource = ChatHistoryPagingTriggerSource.POST_ENTRY_IDLE,
        )
    }
}

@Composable
private fun ChatEndComputerStateSlot(
    coordinator: AntigravityCoreCoordinator,
    connectionState: ConnectionState,
    chatState: CascadeChatState,
    activeCascadeId: String,
    activeSummary: CascadeSummary?,
    pagingState: ChatHistoryPagingState,
    pagingSnapshot: ChatPagingDerivedSnapshot,
    resolvedIsCloud: Boolean,
    matchedHostForPopover: RemoteHostInstance?,
    computerName: String,
    hostNameInSentences: String,
    scope: CoroutineScope,
    onRetryLoadSteps: () -> Unit,
) {
    val shownHostStatus = rememberShownHostStatus(coordinator)
    val hostScope = remember(
        resolvedIsCloud,
        matchedHostForPopover?.instanceId,
        activeSummary?.originInstanceUuid,
        computerName,
    ) {
        if (resolvedIsCloud) {
            AgentsHostFilterScope.AntigravityCloud
        } else {
            val id = matchedHostForPopover?.instanceId
                ?: activeSummary?.originInstanceUuid
                ?: ""
            AgentsHostFilterScope.LocalHost(id = id, name = computerName)
        }
    }
    val hostStatus = if (coordinator.isVerificationMode ||
        !(connectionState.hasPairedBackend || connectionState.isConnected)
    ) {
        HostStatusShown(HostShown.ONLINE)
    } else {
        shownHostStatus(hostScope)
    }
    val timeoutSince = chatState.stepReadTimeoutSinceMs
    val delayedRead by produceState(false, activeCascadeId, timeoutSince) {
        value = false
        if (timeoutSince != null) {
            delay((UeSpec.Wait.WAY_OUT - (System.currentTimeMillis() - timeoutSince)).coerceIn(0L, UeSpec.Wait.WAY_OUT))
            value = true
        }
    }
    val isSendingActive = activeCascadeId in chatState.inFlightSendCascadeIds
    val hasFailedSend = activeCascadeId in chatState.lastFailedSendByCascadeId
    val isSyncingLatest = !coordinator.isVerificationMode &&
        !pagingState.isPullRefreshing &&
        !pagingSnapshot.isUnsentLocalDraft &&
        !isSendingActive &&
        !hasFailedSend &&
        (connectionState.hasPairedBackend || connectionState.isConnected) &&
        chatState.isSyncingLatestSteps
    val isDelayed = !coordinator.isVerificationMode &&
        !pagingState.isPullRefreshing &&
        !isSendingActive &&
        !hasFailedSend &&
        delayedRead &&
        timeoutSince != null
    OfflineReconnectingLiveLine(
        hostStatus = hostStatus,
        hostLabel = hostNameInSentences,
        lastSyncedAtMs = lastSyncedAtMs(chatState.activeSteps, activeSummary),
        animated = !coordinator.isPictureMode,
        isSyncingLatest = isSyncingLatest,
        isDelayedRead = isDelayed,
        syncScopeKey = activeCascadeId,
        onRetry = {
            if (hostStatus.state == HostShown.TRYING) {
                scope.launch { coordinator.reconnectNow() }
            } else {
                onRetryLoadSteps()
            }
        },
    )
}

private data class ChatMeasuredScrollability(
    val totalItemsCount: Int,
    val hasMeasured: Boolean,
    val isScrollable: Boolean,
    val oldestStepIndex: Int,
)

@Composable
private fun ChatOpenScreenFillEffect(
    coordinator: AntigravityCoreCoordinator,
    connectionState: ConnectionState,
    chatState: CascadeChatState,
    activeCascadeId: String,
    renderedRowCount: Int,
    pagingState: ChatHistoryPagingState,
    pagingSnapshot: ChatPagingDerivedSnapshot,
    isAutoScrollPinnedToBottom: Boolean,
    isUserDragging: Boolean,
    listState: LazyListState,
    onRevealLocal: () -> Unit,
) {
    val oldestLoadedStepIndex = chatState.activeSteps.firstOrNull()?.stepIndex ?: 0
    val bufferedCachedSteps = if (activeCascadeId.isNotBlank() && oldestLoadedStepIndex > 0) {
        (oldestLoadedStepIndex - coordinator.cachedContiguousFloorBefore(activeCascadeId, oldestLoadedStepIndex))
            .coerceAtLeast(0)
    } else {
        0
    }
    val isCloudNow = coordinator.isSummaryCloudRuntime(activeCascadeId, pagingState.latestActiveSummary)
    val isConnecting = !connectionState.isConnected && connectionState.isConnecting
    val canFetchFromServer = pagingState.isAppInForeground &&
        connectionState.isDeviceNetworkReachable &&
        !connectionState.isNetworkingSuspended &&
        (!connectionState.hasPairedBackend || pagingState.latestIsHostOnline) &&
        !isCloudNow &&
        !coordinator.isVerificationMode

    LaunchedEffect(
        activeCascadeId,
        pagingState.openScreenFillState,
        renderedRowCount,
        pagingState.hasSettledInitialScroll,
        pagingState.measuredScrollabilityCascadeId,
        pagingState.measuredScrollabilityTotalItems,
        pagingState.measuredScrollabilityOldestStep,
        pagingState.isTimelineContentScrollable,
        isAutoScrollPinnedToBottom,
        isUserDragging,
        pagingSnapshot.hiddenPrefixCount,
        bufferedCachedSteps,
        pagingSnapshot.hasUnloadedServerHistoryPrefix,
        oldestLoadedStepIndex,
        chatState.isLoadingSteps,
        chatState.isSyncingLatestSteps,
        pagingSnapshot.isAwaitingHistoricalPrefix,
        isConnecting,
        pagingState.isLoadingEarlierServerHistory,
        pagingState.isPreparingLocalBatch,
        pagingState.isPullRefreshing,
        pagingState.failedEarlierServerHistoryBeforeStepIndex,
        canFetchFromServer,
    ) {
        if (activeCascadeId.isBlank() || pagingState.openScreenFillState.isSettled) return@LaunchedEffect
        withFrameNanos { }
        val info = listState.layoutInfo
        val hasMeasuredCurrentLayout = pagingState.measuredScrollabilityCascadeId == activeCascadeId &&
            pagingState.measuredScrollabilityOldestStep == oldestLoadedStepIndex &&
            info.viewportSize.height > 0 &&
            info.visibleItemsInfo.isNotEmpty() &&
            info.totalItemsCount >= renderedRowCount + 1
        val isScrollableNow = listState.canScrollBackward || listState.canScrollForward
        val input = ChatOpenScreenFillInput(
            hasRenderedItems = renderedRowCount > 0,
            hasSettledInitialScroll = pagingState.hasSettledInitialScroll,
            hasMeasuredScrollability = hasMeasuredCurrentLayout,
            isContentScrollable = isScrollableNow,
            isPinnedToBottom = isAutoScrollPinnedToBottom,
            isUserDragging = isUserDragging,
            hiddenLocalPrefixCount = pagingSnapshot.hiddenPrefixCount,
            bufferedCachedSteps = bufferedCachedSteps,
            hasUnloadedServerHistoryPrefix = pagingSnapshot.hasUnloadedServerHistoryPrefix,
            oldestLoadedStepIndex = oldestLoadedStepIndex,
            // Wait for newest messages before fetching earlier pages so two rings never turn at once.
            isInitialStepsLoading = chatState.isLoadingSteps || chatState.isSyncingLatestSteps,
            isAwaitingHistoricalPrefix = pagingSnapshot.isAwaitingHistoricalPrefix,
            isConnecting = isConnecting,
            isRemoteLoadInFlight = pagingState.isLoadingEarlierServerHistory,
            isLocalExpandInFlight = pagingState.isPreparingLocalBatch,
            isPullRefreshing = pagingState.isPullRefreshing,
            hasFailedBoundary = pagingState.failedEarlierServerHistoryBeforeStepIndex != null,
            canFetchFromServer = canFetchFromServer,
            isVerificationMode = coordinator.isVerificationMode,
        )
        val decision = ChatOpenScreenFillPolicy.step(pagingState.openScreenFillState, input)
        if (pagingState.openScreenFillState != decision.nextState) {
            pagingState.openScreenFillState = decision.nextState
        }
        when (decision.action) {
            ChatOpenScreenFillAction.WAIT,
            ChatOpenScreenFillAction.SETTLE,
            -> Unit
            ChatOpenScreenFillAction.REVEAL_LOCAL -> onRevealLocal()
            ChatOpenScreenFillAction.REVEAL_CACHED -> pagingState.revealCachedEarlierHistoryForOpenFill(
                beforeStepIndex = oldestLoadedStepIndex,
                maxSteps = bufferedCachedSteps,
            )
            ChatOpenScreenFillAction.FETCH_REMOTE_PAGE -> {
                val started = pagingState.requestRemoteHistoryPaging(
                    triggerSource = ChatHistoryPagingTriggerSource.EXPLICIT_TOP_OR_RETRY,
                    preserveBottomPin = true,
                )
                if (!started) {
                    val connNow = coordinator.connectionState.value
                    val canFetchNow = pagingState.isAppInForeground &&
                        connNow.isDeviceNetworkReachable &&
                        !connNow.isNetworkingSuspended &&
                        (!connNow.hasPairedBackend || pagingState.latestIsHostOnline)
                    pagingState.openScreenFillState = decision.nextState.copy(
                        remotePagesFetched = if (canFetchNow) {
                            decision.nextState.remotePagesFetched
                        } else {
                            (decision.nextState.remotePagesFetched - 1).coerceAtLeast(0)
                        },
                        isSettled = canFetchNow,
                        activeRemotePageBeforeStepIndex = null,
                    )
                }
            }
        }
    }
}

@Composable
private fun BoxScope.ChatTimelineScrollOverlays(
    coordinator: AntigravityCoreCoordinator,
    pagingState: ChatHistoryPagingState,
    pagingSnapshot: ChatPagingDerivedSnapshot,
    isAutoScrollPinnedToBottomState: MutableState<Boolean>,
    isContentOccludedBelowComposer: Boolean,
    unreadTailMessageCountState: androidx.compose.runtime.MutableIntState,
    listState: LazyListState,
    scrollController: ChatScrollJobController,
    scope: CoroutineScope,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val activeUnreadCount = if (isAutoScrollPinnedToBottomState.value) 0 else unreadTailMessageCountState.intValue
    val activeUnreadBadgeLabel = ChatUnreadTailCounter.formattedBadgeLabel(
        count = activeUnreadCount,
        isChinese = lang.isChinese,
    )

    if (isContentOccludedBelowComposer) {
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(ComposerEdgeFade)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            colors.canvasObsidian.copy(alpha = 0f),
                            colors.canvasObsidian,
                        ),
                    ),
                )
                .testTag("chat-composer-fade"),
        )
    }

    AntigravityScrollToBottomOverlay(
        visible = (coordinator.isPictureMode || pagingState.hasSettledInitialScroll || !isAutoScrollPinnedToBottomState.value) &&
            (isContentOccludedBelowComposer || pagingSnapshot.boundedWindow.trimmedSuffixCount > 0) &&
            pagingSnapshot.renderedItems.isNotEmpty(),
        onClick = {
            unreadTailMessageCountState.intValue = 0
            val nowMs = System.currentTimeMillis()
            if (nowMs - scrollController.lastScrollToBottomTapMs < 120L && scrollController.scrollToBottomJob?.isActive == true) {
                return@AntigravityScrollToBottomOverlay
            }
            scrollController.lastScrollToBottomTapMs = nowMs
            scrollController.autoSnapJob?.cancel()
            scrollController.autoSnapJob = null
            scrollController.activeSnapInterruptsScroll = false
            pagingState.cancelSpeculativeIfInFlight(reason = "scroll_to_bottom", recordCancelTelemetry = true)
            isAutoScrollPinnedToBottomState.value = true
            pagingState.boundedWindowFirstVisibleDisplayIndex = 0
            scrollController.scrollToBottomJob?.cancel()
            scrollController.scrollToBottomJob = scope.launch {
                scrollController.programmaticScrollDepth += 1
                try {
                    withFrameNanos { }
                    listState.animateScrollToBottom()
                } finally {
                    scrollController.programmaticScrollDepth = (scrollController.programmaticScrollDepth - 1).coerceAtLeast(0)
                    pagingState.viewportScrollTracker.markLayoutCompensationApplied()
                }
            }
        },
        modifier = Modifier.align(Alignment.BottomCenter),
        animated = !coordinator.isPictureMode,
        unreadCount = activeUnreadCount,
        unreadBadgeLabel = activeUnreadBadgeLabel,
        contentDescription = tr("Scroll to bottom", "滚动到底部"),
        testTag = "btn-scroll-to-bottom",
    )

    Box(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .height(style.spacing.s24)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        colors.canvasObsidian,
                        colors.canvasObsidian.copy(alpha = 0f),
                    ),
                ),
            ),
    )
}
