package dev.antigravity.android.ui.chat

import android.os.SystemClock
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.antigravity.android.core.platform.AndroidPowerStateProvider
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.CascadeChatState
import dev.antigravity.shared.domain.ChatHistoryPagingConstants
import dev.antigravity.shared.domain.ChatHistoryTriggerSource
import dev.antigravity.shared.domain.ChatOpenScreenFillState
import dev.antigravity.shared.domain.ChatViewportHistory
import dev.antigravity.shared.domain.ConnectionState
import dev.antigravity.shared.domain.HistoryPaginationPhase
import dev.antigravity.shared.domain.HistoryPaginationTopState
import dev.antigravity.shared.model.CascadeDisplayItem
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CascadeTimelineRow
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PendingDraftConversation
import dev.antigravity.shared.model.StepInterval
import dev.antigravity.shared.protocol.ConnectionPowerPolicy
import dev.antigravity.shared.protocol.NetworkQualityBudget
import dev.antigravity.shared.protocol.NetworkQualityTier
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

@OptIn(ExperimentalMaterial3Api::class)
@Stable
internal class ChatHistoryPagingState(
    val activeCascadeId: String,
    returnPlace: ChatReadingPlace?,
    val powerStateProvider: AndroidPowerStateProvider,
    val remoteLatencyTracker: ChatRemotePrepLatencyTracker,
    val lastValidProjectionCache: ChatLastValidProjectionCache,
    val pullRefreshState: PullToRefreshState,
    val processOnlyInitialBackfillAttemptedScopes: MutableSet<ChatRemotePagingScopeKey>,
    val chatScrollGate: ChatScrollLiveUpdateGate,
    val scope: CoroutineScope,
    val coordinator: AntigravityCoreCoordinator,
) {
    var anchoredTopItemId by mutableStateOf(returnPlace?.topItemId)
    var anchoredHiddenPrefixCount by mutableIntStateOf(returnPlace?.hiddenPrefixCount ?: 0)
    var lastTotalDisplayItemCount by mutableIntStateOf(returnPlace?.totalItemCount ?: 0)
    var isPreparingLocalBatch by mutableStateOf(false)
    var localExpandStartedAtMs by mutableStateOf<Long?>(null)
    var isLocalExpandDelayElapsed by mutableStateOf(false)
    var localExpandDelayTimerJob: Job? = null
    val localExpandDelayTracker = ChatLocalExpandDelayTracker()
    var isLoadingEarlierServerHistory by mutableStateOf(false)
    var isSilentIdlePreloadingEarlierHistory by mutableStateOf(false)
    var wasPromotedFromSilentPrefetch by mutableStateOf(false)
    var activeRemoteRequestRange by mutableStateOf<StepInterval?>(null)
    var isExplicitRemoteRevealPending by mutableStateOf(false)
    var failedEarlierServerHistoryBeforeStepIndex by mutableStateOf<Int?>(null)
    var earlierServerHistoryErrorMessage by mutableStateOf<String?>(null)
    var hasConfirmedReachedEarliestInSession by mutableStateOf(false)
    var isPullRefreshing by mutableStateOf(false)
    var isTimelineContentScrollable by mutableStateOf(true)
    var measuredScrollabilityCascadeId by mutableStateOf("")
    var measuredScrollabilityTotalItems by mutableIntStateOf(-1)
    var measuredScrollabilityOldestStep by mutableIntStateOf(-1)
    var openScreenFillState by mutableStateOf(
        ChatOpenScreenFillState(isSettled = returnPlace != null),
    )
    var hasSettledInitialScroll by mutableStateOf(false)
    var hasExploredHistoryInSession by mutableStateOf(false)
    var boundedWindowFirstVisibleDisplayIndex by mutableIntStateOf(returnPlace?.windowDisplayIndex ?: 0)
    var confirmedStepTrackState by mutableStateOf(ConfirmedStepTrackState())
    var manualDataVersionOffset by mutableLongStateOf(0L)
    val conversationDataVersion: Long
        get() = confirmedStepTrackState.dataVersion + manualDataVersionOffset
    var olderMessagesLoadNonce by mutableIntStateOf(0)
    var activeSpeculativePrefetchJob: Job? = null
    var activeSpeculativePrefetchToken by mutableLongStateOf(0L)
    var activeExplicitEarlierPageJob: Job? = null
    var activeExplicitEarlierPageToken by mutableLongStateOf(0L)

    val viewportScrollTracker = ChatViewportScrollTracker()
    val remoteRelayTracker = ChatRemoteRelaySessionTracker()
    val pagingInstrumentation = ChatHistoryPagingInstrumentation()
    val earlierMessagesTimer = EarlierMessagesTimer()

    var isAppInForeground by mutableStateOf(true)
    var latestQuantizedSignal by mutableStateOf<ChatQuantizedViewportSignal?>(null)
    var wasInLocalTriggerZone by mutableStateOf(false)
    var pendingCommitAnchor by mutableStateOf<ChatCommitTimeAnchor?>(null)
    var pendingCommitTriggerTopDistanceDp by mutableFloatStateOf(0f)
    var pendingCommitPrepLatencyMs by mutableStateOf(0.0)
    var cachedNetworkBudget by mutableStateOf(NetworkQualityBudget.forTier(NetworkQualityTier.NORMAL_WIFI))
    var isSchedulerCircuitBreakerOpen by mutableStateOf(false)

    // Updated every composition so async methods always read fresh values without capturing stale state.
    var latestDensity: Float = 1f
    var latestPagingScopeKey: ChatRemotePagingScopeKey = ChatRemotePagingScopeKey(
        accountKey = "",
        channel = "DIRECT",
        hostId = "default-host",
        cascadeId = activeCascadeId,
        connectionGeneration = 0L,
        dataVersion = 0L,
    )
    var latestContiguousLocalPrefix: ContiguousLocalPrefixMetrics = ContiguousLocalPrefixMetrics(
        oldestLoadedStepIndex = 0,
        oldestContiguousCachedStepIndex = 0,
        contiguousHiddenDisplayItemCount = 0,
        contiguousHiddenRowEstimate = 0,
        estimatedHiddenPrefixHeightDp = 0f,
        hasRemoteGapBeforeContiguousLocal = false,
    )
    var latestHasUnloadedServerPrefix: Boolean = false
    var latestIsCascadeStreaming: Boolean = false
    var latestIsAwaitingHistoricalPrefix: Boolean = false
    var latestConnectionState: ConnectionState = ConnectionState()
    var latestIsHostOnline: Boolean = true
    var latestActiveSummary: CascadeSummary? = null
    var latestPullToRefreshPolicy: ChatPullToRefreshPolicy = ChatPullToRefreshPolicy(
        canSupportPullToRefresh = false,
        isBusy = false,
        canStartRefresh = false,
        isRefreshControlEnabled = false,
    )
    var isAutoScrollPinnedToBottomProvider: () -> Boolean = { true }
    var setAutoScrollPinnedToBottom: (Boolean) -> Unit = {}

    fun cancelSpeculativeIfInFlight(reason: String, recordCancelTelemetry: Boolean) {
        if (!remoteRelayTracker.inFlightIsSpeculative) return
        val cancelledBefore = remoteRelayTracker.inFlightBeforeStepIndex
        val cancelledScope = remoteRelayTracker.inFlightScopeKey
        activeSpeculativePrefetchToken += 1L
        activeSpeculativePrefetchJob?.cancel()
        activeSpeculativePrefetchJob = null
        coordinator.cancelSpeculativeHistoryPrefetch(activeCascadeId, reason = reason)
        isSilentIdlePreloadingEarlierHistory = false
        activeRemoteRequestRange = null
        if (cancelledBefore != null && cancelledScope != null) {
            remoteRelayTracker.completeCancelled(cancelledScope, cancelledBefore)
        }
        if (recordCancelTelemetry) {
            pagingInstrumentation.recordRemotePrefetchCancelled()
        }
    }

    fun resetOnScopeSwitch() {
        activeSpeculativePrefetchToken += 1L
        activeSpeculativePrefetchJob?.cancel()
        activeSpeculativePrefetchJob = null
        activeExplicitEarlierPageToken += 1L
        activeExplicitEarlierPageJob?.cancel()
        activeExplicitEarlierPageJob = null
        isLoadingEarlierServerHistory = false
        isSilentIdlePreloadingEarlierHistory = false
        wasPromotedFromSilentPrefetch = false
        activeRemoteRequestRange = null
        isExplicitRemoteRevealPending = false
        failedEarlierServerHistoryBeforeStepIndex = null
        earlierServerHistoryErrorMessage = null
        hasConfirmedReachedEarliestInSession = false
        localExpandDelayTimerJob?.cancel()
        localExpandDelayTimerJob = null
        localExpandDelayTracker.complete()
        localExpandStartedAtMs = null
        isLocalExpandDelayElapsed = false
    }

    fun triggerPullRefresh() {
        if (!latestPullToRefreshPolicy.canStartRefresh) return
        remoteRelayTracker.clearFailureBoundary()
        failedEarlierServerHistoryBeforeStepIndex = null
        earlierServerHistoryErrorMessage = null
        manualDataVersionOffset += 1L
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            isPullRefreshing = true
            try {
                coordinator.refreshConversationFromPull(activeCascadeId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Sync errors are surfaced via chatStore.stepLoadErrorText.
            } finally {
                isPullRefreshing = false
            }
        }
    }

    fun requestRemoteHistoryPaging(
        triggerSource: ChatHistoryPagingTriggerSource,
        signalOverride: ChatQuantizedViewportSignal? = null,
        isProgrammaticScroll: Boolean = false,
        beforeStepIndexOverride: Int? = null,
        initialRemainingSearchSteps: Int = ChatHistoryPagingConstants.PROCESS_SPAN_SEARCH_BUDGET_STEPS,
        preserveBottomPin: Boolean = false,
    ): Boolean {
        val scopeKey = latestPagingScopeKey
        val targetCid = scopeKey.cascadeId
        if (targetCid.isBlank()) return false
        val signal = signalOverride ?: latestQuantizedSignal ?: defaultIdleViewportSignal()
        val connNow = latestConnectionState
        val budgetNow = cachedNetworkBudget
        val prepEstimateMs = remoteLatencyTracker.estimatedPrepTimeMs(
            channel = scopeKey.channel,
            hostId = scopeKey.hostId,
            tier = budgetNow.tier,
        )
        val summaryNow = latestActiveSummary
        val isCloudNow = coordinator.isSummaryCloudRuntime(targetCid, summaryNow)
        val effectiveContiguousPrefix = resolveEffectiveContiguousPrefix(
            targetCid = targetCid,
            triggerSource = triggerSource,
            beforeStepIndexOverride = beforeStepIndexOverride,
        )
        val decision = evaluateUnifiedRemoteHistoryPaging(
            ChatRemotePagingInput(
                scopeKey = scopeKey,
                triggerSource = triggerSource,
                signal = signal,
                contiguousLocalPrefix = effectiveContiguousPrefix,
                hasSettledInitialScroll = hasSettledInitialScroll,
                hasUnloadedServerHistoryPrefix = latestHasUnloadedServerPrefix,
                isAutoScrollPinnedToBottom = isAutoScrollPinnedToBottomProvider(),
                isProgrammaticScroll = isProgrammaticScroll,
                isPullRefreshing = isPullRefreshing,
                isAwaitingHistoricalPrefix = latestIsAwaitingHistoricalPrefix,
                isCascadeStreaming = latestIsCascadeStreaming,
                isCloudSession = isCloudNow,
                isVerificationMode = coordinator.isVerificationMode,
                isAppInForeground = isAppInForeground,
                enableSpeculativePreload = ConnectionPowerPolicy.enableSpeculativePreload,
                isNetworkReachable = connNow.isDeviceNetworkReachable,
                isNetworkingSuspended = connNow.isNetworkingSuspended,
                isHostOnline = latestIsHostOnline,
                networkBudget = budgetNow,
                isLowPowerMode = powerStateProvider.isLowPowerModeEnabled,
                isThermalThrottled = powerStateProvider.isThermalThrottled,
                isMemoryUnderPressure = powerStateProvider.isMemoryUnderPressure,
                isCircuitBreakerOpen = isSchedulerCircuitBreakerOpen,
                failedBoundaryStepIndex = remoteRelayTracker.failedBoundaryStepIndex,
                hasAlreadyIdlePreloaded = remoteRelayTracker.hasAlreadyIdlePreloaded,
                idlePrefetchedPagesCount = remoteRelayTracker.idlePrefetchedPagesCount,
                inFlightBeforeStepIndex = remoteRelayTracker.inFlightBeforeStepIndex,
                inFlightIsSpeculative = remoteRelayTracker.inFlightIsSpeculative,
                inFlightScopeKey = remoteRelayTracker.inFlightScopeKey,
                prefetchedAheadPagesCount = remoteRelayTracker.prefetchedAheadPagesCount,
                estimatedPrepTimeMs = prepEstimateMs,
            ),
        )
        return when (decision.action) {
            ChatRemotePagingActionKind.NONE -> false
            ChatRemotePagingActionKind.CANCEL_SPECULATIVE -> {
                handleCancelSpeculative(scopeKey, targetCid, budgetNow)
                false
            }
            ChatRemotePagingActionKind.ADOPT_IN_FLIGHT_AS_EXPLICIT -> {
                handleAdoptInFlight(targetCid, decision, preserveBottomPin = preserveBottomPin)
                true
            }
            ChatRemotePagingActionKind.PREFETCH_TO_CACHE,
            ChatRemotePagingActionKind.EXPLICIT_LOAD,
            -> launchRemotePagingJob(
                scopeKey = scopeKey,
                targetCid = targetCid,
                triggerSource = triggerSource,
                decision = decision,
                budgetNow = budgetNow,
                summaryNow = summaryNow,
                isCloudNow = isCloudNow,
                initialRemainingSearchSteps = initialRemainingSearchSteps,
                preserveBottomPin = preserveBottomPin,
            )
        }
    }

    fun revealCachedEarlierHistoryForOpenFill(beforeStepIndex: Int, maxSteps: Int) {
        val targetCid = latestPagingScopeKey.cascadeId
        if (targetCid.isBlank() || beforeStepIndex <= 0 || maxSteps <= 0 || isPreparingLocalBatch) return
        val knownStepCount = latestActiveSummary?.stepCount ?: 0
        isPreparingLocalBatch = true
        isExplicitRemoteRevealPending = true
        scope.launch {
            try {
                val revealed = coordinator.revealCachedEarlierHistoryPage(
                    cascadeId = targetCid,
                    beforeStepIndex = beforeStepIndex,
                    pageSize = minOf(ChatHistoryPagingConstants.PROCESS_SPAN_SEARCH_BUDGET_STEPS, maxSteps),
                    knownStepCount = knownStepCount,
                )
                yield()
                if (revealed.isEmpty()) {
                    openScreenFillState = openScreenFillState.copy(
                        isSettled = true,
                        activeRemotePageBeforeStepIndex = null,
                    )
                }
            } finally {
                isPreparingLocalBatch = false
                isExplicitRemoteRevealPending = false
            }
        }
    }

    private fun defaultIdleViewportSignal(): ChatQuantizedViewportSignal = ChatQuantizedViewportSignal(
        viewportHeightDp = 800f,
        density = latestDensity,
        distanceToLocalTopDp = 0f,
        distanceBandIndex = 0,
        signedUpwardVelocityDpPerSec = 0f,
        velocityBand = ChatScrollVelocityBand.IDLE,
        direction = ChatScrollDirection.IDLE,
        isScrollInProgress = false,
        isUserDragging = false,
        isDecelerating = false,
        estimatedRowHeightDp = viewportScrollTracker.currentEstimatedRowHeightDp,
        firstVisibleContentRowIndex = 0,
        firstVisibleContentRowKey = null,
        firstVisibleContentRowOffsetPx = 0,
        wasChromeAtIndexZero = false,
        nearTopEdge = true,
    )

    private fun resolveEffectiveContiguousPrefix(
        targetCid: String,
        triggerSource: ChatHistoryPagingTriggerSource,
        beforeStepIndexOverride: Int?,
    ): ContiguousLocalPrefixMetrics {
        if (beforeStepIndexOverride != null) {
            return latestContiguousLocalPrefix.copy(
                oldestLoadedStepIndex = beforeStepIndexOverride,
                oldestContiguousCachedStepIndex = beforeStepIndexOverride,
                hasRemoteGapBeforeContiguousLocal = beforeStepIndexOverride > 0,
            )
        }
        if (triggerSource != ChatHistoryPagingTriggerSource.EXPLICIT_TOP_OR_RETRY) {
            val baseGap = latestContiguousLocalPrefix.nextRemoteGapEndExclusive
            val cachedFloor = if (baseGap > 0) coordinator.cachedContiguousFloorBefore(targetCid, baseGap) else baseGap
            if (cachedFloor < baseGap) {
                return latestContiguousLocalPrefix.copy(
                    oldestContiguousCachedStepIndex = cachedFloor,
                    hasRemoteGapBeforeContiguousLocal = cachedFloor > 0,
                )
            }
        }
        return latestContiguousLocalPrefix
    }

    private fun handleCancelSpeculative(
        scopeKey: ChatRemotePagingScopeKey,
        targetCid: String,
        budgetNow: NetworkQualityBudget,
    ) {
        val cancelledBefore = remoteRelayTracker.inFlightBeforeStepIndex
        activeSpeculativePrefetchToken += 1L
        activeSpeculativePrefetchJob?.cancel()
        activeSpeculativePrefetchJob = null
        coordinator.cancelSpeculativeHistoryPrefetch(targetCid, reason = "fast_reversal_cancel")
        isSilentIdlePreloadingEarlierHistory = false
        activeRemoteRequestRange = null
        if (cancelledBefore != null) {
            remoteRelayTracker.completeCancelled(scopeKey, cancelledBefore)
        }
        remoteLatencyTracker.recordCancel(scopeKey.channel, scopeKey.hostId, budgetNow.tier)
        pagingInstrumentation.recordRemotePrefetchCancelled()
    }

    private fun handleAdoptInFlight(
        targetCid: String,
        decision: ChatRemotePagingDecision,
        preserveBottomPin: Boolean = false,
    ) {
        remoteRelayTracker.promoteInFlightToExplicit()
        coordinator.promoteInFlightHistoryPrefetch(
            cascadeId = targetCid,
            beforeStepIndex = decision.beforeStepIndex,
            revealOnCompletion = true,
        )
        if (activeSpeculativePrefetchJob != null) {
            activeExplicitEarlierPageJob = activeSpeculativePrefetchJob
            activeExplicitEarlierPageToken = activeSpeculativePrefetchToken
            activeSpeculativePrefetchJob = null
        }
        if (!preserveBottomPin) {
            setAutoScrollPinnedToBottom(false)
            hasExploredHistoryInSession = true
        }
        isExplicitRemoteRevealPending = true
        isLoadingEarlierServerHistory = true
        isSilentIdlePreloadingEarlierHistory = false
        wasPromotedFromSilentPrefetch = true
        activeRemoteRequestRange = decision.targetRange ?: remoteRelayTracker.inFlightRange
        failedEarlierServerHistoryBeforeStepIndex = null
        earlierServerHistoryErrorMessage = null
        pagingInstrumentation.recordRemotePrefetchHit()
    }

    private fun launchRemotePagingJob(
        scopeKey: ChatRemotePagingScopeKey,
        targetCid: String,
        triggerSource: ChatHistoryPagingTriggerSource,
        decision: ChatRemotePagingDecision,
        budgetNow: NetworkQualityBudget,
        summaryNow: CascadeSummary?,
        isCloudNow: Boolean,
        initialRemainingSearchSteps: Int,
        preserveBottomPin: Boolean = false,
    ): Boolean {
        val isSpeculative = decision.action == ChatRemotePagingActionKind.PREFETCH_TO_CACHE
        if (isSpeculative && triggerSource == ChatHistoryPagingTriggerSource.SCROLL_PROGRESS &&
            !remoteRelayTracker.allowViewportChange(SystemClock.elapsedRealtime())
        ) return false
        val initialBeforeIdx = decision.beforeStepIndex
        if (initialBeforeIdx <= 0) return false
        if (isSpeculative && (
                remoteRelayTracker.isBoundaryAlreadySpeculativelyCached(initialBeforeIdx) ||
                    coordinator.cachedContiguousFloorBefore(targetCid, initialBeforeIdx) < initialBeforeIdx
                )
        ) {
            return false
        }
        if (!isSpeculative && decision.reason == "supersede_incompatible_speculative") {
            val supersededBefore = remoteRelayTracker.inFlightBeforeStepIndex
            val supersededScope = remoteRelayTracker.inFlightScopeKey
            activeSpeculativePrefetchToken += 1L
            activeSpeculativePrefetchJob?.cancel()
            activeSpeculativePrefetchJob = null
            coordinator.cancelSpeculativeHistoryPrefetch(targetCid, reason = "superseded_by_explicit")
            isSilentIdlePreloadingEarlierHistory = false
            if (supersededBefore != null && supersededScope != null) {
                remoteRelayTracker.completeCancelled(supersededScope, supersededBefore)
            }
        }
        val requestToken = maxOf(activeSpeculativePrefetchToken, activeExplicitEarlierPageToken) + 1L
        if (isSpeculative) {
            activeSpeculativePrefetchToken = requestToken
        } else {
            activeExplicitEarlierPageToken = requestToken
        }
        remoteRelayTracker.beginRequest(
            scopeKey = scopeKey,
            beforeStepIndex = initialBeforeIdx,
            isSpeculative = isSpeculative,
            fromIdlePreload = triggerSource == ChatHistoryPagingTriggerSource.POST_ENTRY_IDLE,
            targetRange = decision.targetRange,
        )
        activeRemoteRequestRange = decision.targetRange
        wasPromotedFromSilentPrefetch = false
        if (isSpeculative) {
            isSilentIdlePreloadingEarlierHistory = true
            pagingInstrumentation.recordRemotePrefetchIssued()
        } else {
            if (!preserveBottomPin) {
                setAutoScrollPinnedToBottom(false)
                hasExploredHistoryInSession = true
            }
            isExplicitRemoteRevealPending = true
            isLoadingEarlierServerHistory = true
            failedEarlierServerHistoryBeforeStepIndex = null
            earlierServerHistoryErrorMessage = null
            pagingInstrumentation.recordTopStallStart(SystemClock.elapsedRealtime())
        }
        val job = scope.launch {
            executeRemotePagingJob(
                scopeKey = scopeKey,
                targetCid = targetCid,
                triggerSource = triggerSource,
                isSpeculative = isSpeculative,
                initialBeforeIdx = initialBeforeIdx,
                requestToken = requestToken,
                budgetNow = budgetNow,
                summaryNow = summaryNow,
                isCloudNow = isCloudNow,
                initialRemainingSearchSteps = initialRemainingSearchSteps,
                preserveBottomPin = preserveBottomPin,
            )
        }
        if (isSpeculative) {
            activeSpeculativePrefetchJob = job
        } else {
            activeExplicitEarlierPageJob = job
        }
        return true
    }

    private suspend fun executeRemotePagingJob(
        scopeKey: ChatRemotePagingScopeKey,
        targetCid: String,
        triggerSource: ChatHistoryPagingTriggerSource,
        isSpeculative: Boolean,
        initialBeforeIdx: Int,
        requestToken: Long,
        budgetNow: NetworkQualityBudget,
        summaryNow: CascadeSummary?,
        isCloudNow: Boolean,
        initialRemainingSearchSteps: Int,
        preserveBottomPin: Boolean = false,
    ) {
        val startedAtMs = SystemClock.elapsedRealtime()
        var beforeIdx = initialBeforeIdx
        fun isActiveToken(): Boolean =
            activeSpeculativePrefetchToken == requestToken || activeExplicitEarlierPageToken == requestToken
        try {
            val liveBudget = runCatching { coordinator.currentNetworkBudget() }.getOrElse { budgetNow }
            cachedNetworkBudget = liveBudget
            val effectivePageSize = if (powerStateProvider.isLowPowerModeEnabled ||
                powerStateProvider.isThermalThrottled ||
                powerStateProvider.isMemoryUnderPressure
            ) {
                coordinator.recommendedHistoryPageSize().coerceAtLeast(5)
            } else {
                coordinator.viewportHistoryPageSize(targetCid, beforeIdx, isSpeculative).coerceAtLeast(5)
            }
            val authoritativeKnownStepCount = summaryNow?.stepCount ?: 0
            var contiguousAfter = fetchPrimaryRemoteHistoryPage(
                targetCid = targetCid,
                triggerSource = triggerSource,
                isSpeculative = isSpeculative,
                beforeIdx = beforeIdx,
                effectivePageSize = effectivePageSize,
                authoritativeKnownStepCount = authoritativeKnownStepCount,
                isCloudNow = isCloudNow,
                originInstanceUuid = summaryNow?.originInstanceUuid,
            )
            if (!preserveBottomPin) {
                val followUpResult = runProcessOnlyFollowUpPages(
                    scopeKey = scopeKey,
                    targetCid = targetCid,
                    requestToken = requestToken,
                    initialBeforeIdx = beforeIdx,
                    initialContiguousAfter = contiguousAfter,
                    authoritativeKnownStepCount = authoritativeKnownStepCount,
                    isCloudNow = isCloudNow,
                    originInstanceUuid = summaryNow?.originInstanceUuid,
                    initialRemainingSearchSteps = initialRemainingSearchSteps,
                    isActiveToken = ::isActiveToken,
                )
                beforeIdx = followUpResult.first
                contiguousAfter = followUpResult.second
            }
            completeRemotePagingSuccess(
                scopeKey = scopeKey,
                targetCid = targetCid,
                triggerSource = triggerSource,
                isSpeculative = isSpeculative,
                beforeIdx = beforeIdx,
                contiguousAfter = contiguousAfter,
                elapsedMs = (SystemClock.elapsedRealtime() - startedAtMs).coerceAtLeast(1L),
                liveBudget = liveBudget,
                isActiveToken = isActiveToken(),
            )
        } catch (e: CancellationException) {
            remoteRelayTracker.completeCancelled(scopeKey, beforeIdx)
            remoteLatencyTracker.recordCancel(scopeKey.channel, scopeKey.hostId, budgetNow.tier)
            if (activeExplicitEarlierPageToken == requestToken) {
                isExplicitRemoteRevealPending = false
            }
            throw e
        } catch (t: Throwable) {
            val formatted = ProtocolCompatibilityEngine
                .formatUserFacingRpcError(t)
                .takeIf { it.isNotBlank() }
                ?: "Failed to load earlier messages"
            remoteLatencyTracker.recordFailure(scopeKey.channel, scopeKey.hostId, budgetNow.tier)
            val accepted = remoteRelayTracker.completeFailure(
                requestScopeKey = scopeKey,
                beforeStepIndex = beforeIdx,
                formattedError = formatted,
            )
            if (isActiveToken()) {
                if (activeExplicitEarlierPageToken == requestToken) {
                    isExplicitRemoteRevealPending = false
                }
                if (accepted) {
                    failedEarlierServerHistoryBeforeStepIndex = remoteRelayTracker.failedBoundaryStepIndex
                    earlierServerHistoryErrorMessage = remoteRelayTracker.errorMessage
                }
            }
        } finally {
            if (activeSpeculativePrefetchToken == requestToken) {
                isSilentIdlePreloadingEarlierHistory = false
                activeSpeculativePrefetchJob = null
            }
            if (activeExplicitEarlierPageToken == requestToken) {
                isLoadingEarlierServerHistory = false
                wasPromotedFromSilentPrefetch = false
                pagingInstrumentation.recordTopStallEnd(SystemClock.elapsedRealtime())
                activeExplicitEarlierPageJob = null
            }
            if (activeSpeculativePrefetchToken == requestToken || activeExplicitEarlierPageToken == requestToken) {
                activeRemoteRequestRange = remoteRelayTracker.inFlightRange
            }
        }
    }

    private suspend fun fetchPrimaryRemoteHistoryPage(
        targetCid: String,
        triggerSource: ChatHistoryPagingTriggerSource,
        isSpeculative: Boolean,
        beforeIdx: Int,
        effectivePageSize: Int,
        authoritativeKnownStepCount: Int,
        isCloudNow: Boolean,
        originInstanceUuid: String?,
    ): Int = if (isSpeculative) {
        val sharedTrigger = if (triggerSource == ChatHistoryPagingTriggerSource.POST_ENTRY_IDLE) {
            ChatHistoryTriggerSource.POST_ENTRY_IDLE
        } else {
            ChatHistoryTriggerSource.SCROLL_PROGRESS
        }
        coordinator.prefetchEarlierHistoryPageToCache(
            cascadeId = targetCid,
            beforeStepIndex = beforeIdx,
            pageSize = effectivePageSize,
            knownStepCount = authoritativeKnownStepCount,
            isCloud = isCloudNow,
            instanceUuidOverride = originInstanceUuid,
            triggerSource = sharedTrigger,
        )
        val cachedFloor = coordinator.cachedContiguousFloorBefore(targetCid, beforeIdx)
        if (cachedFloor < beforeIdx && remoteRelayTracker.pendingRevealOnExplicitCompletion) {
            coordinator.revealCachedEarlierHistoryPage(
                cascadeId = targetCid,
                beforeStepIndex = beforeIdx,
                pageSize = effectivePageSize,
                knownStepCount = authoritativeKnownStepCount,
            )
        }
        cachedFloor
    } else {
        val loadedSteps = coordinator.loadEarlierHistoryPage(
            cascadeId = targetCid,
            beforeStepIndex = beforeIdx,
            pageSize = effectivePageSize,
            knownStepCount = authoritativeKnownStepCount,
            isCloud = isCloudNow,
            instanceUuidOverride = originInstanceUuid,
        )
        val effectiveSteps = coordinator.chatState.value.stepsByCascadeId[targetCid]
            ?.takeIf { it.isNotEmpty() }
            ?: loadedSteps
        resolveContiguousFloorAfterEarlierPage(
            stepsAfterLoad = effectiveSteps,
            beforeStepIndex = beforeIdx,
        )
    }

    private suspend fun runProcessOnlyFollowUpPages(
        scopeKey: ChatRemotePagingScopeKey,
        targetCid: String,
        requestToken: Long,
        initialBeforeIdx: Int,
        initialContiguousAfter: Int,
        authoritativeKnownStepCount: Int,
        isCloudNow: Boolean,
        originInstanceUuid: String?,
        initialRemainingSearchSteps: Int,
        isActiveToken: () -> Boolean,
    ): Pair<Int, Int> {
        var beforeIdx = initialBeforeIdx
        var contiguousAfter = initialContiguousAfter
        var remaining = initialRemainingSearchSteps.coerceAtLeast(1)
        for (followUp in 1..ChatHistoryPagingConstants.MAX_PROCESS_SPAN_FOLLOW_UP_PAGES) {
            if (activeExplicitEarlierPageToken != requestToken || latestPagingScopeKey != scopeKey ||
                !isAppInForeground || (isAutoScrollPinnedToBottomProvider() && isTimelineContentScrollable) ||
                contiguousAfter >= beforeIdx ||
                coordinator.chatState.value.activeCascadeId != targetCid ||
                latestQuantizedSignal?.direction == ChatScrollDirection.DOWNWARD_TOWARD_NEWER
            ) break
            val start = ChatViewportHistory.processOnlyPrefix(
                coordinator.chatState.value.activeSteps, beforeIdx, remaining,
            ) ?: break
            if (start != contiguousAfter) break
            val size = coordinator.viewportHistoryPageSize(targetCid, start, false)
                .coerceIn(5, remaining - (beforeIdx - start))
            if (!isActiveToken() || latestPagingScopeKey != scopeKey) break
            remoteRelayTracker.completeSuccess(scopeKey, beforeIdx, start)
            remaining -= beforeIdx - start
            beforeIdx = start
            remoteRelayTracker.beginRequest(scopeKey, beforeIdx, false, false, null)
            coordinator.loadEarlierHistoryPage(
                targetCid, start, size, authoritativeKnownStepCount, isCloudNow, originInstanceUuid,
            )
            contiguousAfter = resolveContiguousFloorAfterEarlierPage(coordinator.chatState.value.activeSteps, start)
        }
        return beforeIdx to contiguousAfter
    }

    private fun completeRemotePagingSuccess(
        scopeKey: ChatRemotePagingScopeKey,
        targetCid: String,
        triggerSource: ChatHistoryPagingTriggerSource,
        isSpeculative: Boolean,
        beforeIdx: Int,
        contiguousAfter: Int,
        elapsedMs: Long,
        liveBudget: NetworkQualityBudget,
        isActiveToken: Boolean,
    ) {
        val accepted = remoteRelayTracker.completeSuccess(
            requestScopeKey = scopeKey,
            beforeStepIndex = beforeIdx,
            newOldestContiguousStepIndex = contiguousAfter,
        )
        var chainNextIdleLead = false
        var chainPostExplicitLead = false
        if (accepted) {
            if (contiguousAfter < beforeIdx) {
                remoteLatencyTracker.recordSuccess(
                    channel = scopeKey.channel,
                    hostId = scopeKey.hostId,
                    tier = liveBudget.tier,
                    durationMs = elapsedMs,
                )
                if (contiguousAfter == 0 && isActiveToken) {
                    hasConfirmedReachedEarliestInSession = true
                }
                if (isActiveToken) {
                    isExplicitRemoteRevealPending = remoteRelayTracker.pendingRevealOnExplicitCompletion
                    if (triggerSource == ChatHistoryPagingTriggerSource.POST_ENTRY_IDLE &&
                        contiguousAfter > 0 &&
                        liveBudget.adjacentPagePrefetchDepth >= 2 &&
                        remoteRelayTracker.idlePrefetchedPagesCount < 2 &&
                        remoteRelayTracker.prefetchedAheadPagesCount < 2 &&
                        !latestIsCascadeStreaming &&
                        coordinator.chatState.value.activeCascadeId == targetCid
                    ) {
                        chainNextIdleLead = true
                    } else if (!isSpeculative &&
                        contiguousAfter > 0 &&
                        !isAutoScrollPinnedToBottomProvider() &&
                        !latestIsCascadeStreaming &&
                        liveBudget.adjacentPagePrefetchDepth > 0 &&
                        remoteRelayTracker.prefetchedAheadPagesCount == 0 &&
                        coordinator.chatState.value.activeCascadeId == targetCid
                    ) {
                        chainPostExplicitLead = true
                    }
                }
            } else {
                remoteLatencyTracker.recordFailure(
                    channel = scopeKey.channel,
                    hostId = scopeKey.hostId,
                    tier = liveBudget.tier,
                )
                if (isActiveToken) {
                    isExplicitRemoteRevealPending = false
                    remoteRelayTracker.clearExplicitRevealLatch()
                }
            }
            if (isActiveToken) {
                failedEarlierServerHistoryBeforeStepIndex = remoteRelayTracker.failedBoundaryStepIndex
                earlierServerHistoryErrorMessage = remoteRelayTracker.errorMessage
            }
        } else if (isActiveToken) {
            isExplicitRemoteRevealPending = false
            remoteRelayTracker.clearExplicitRevealLatch()
        }
        if (chainNextIdleLead || chainPostExplicitLead) {
            val nextTrigger = if (chainNextIdleLead) {
                ChatHistoryPagingTriggerSource.POST_ENTRY_IDLE
            } else {
                ChatHistoryPagingTriggerSource.SCROLL_PROGRESS
            }
            scope.launch {
                yield()
                if (latestPagingScopeKey == scopeKey &&
                    isAppInForeground &&
                    !latestIsCascadeStreaming &&
                    coordinator.chatState.value.activeCascadeId == targetCid
                ) {
                    requestRemoteHistoryPaging(triggerSource = nextTrigger)
                }
            }
        }
    }
}

internal data class ChatPagingDerivedSnapshot(
    val projectionVersionKey: ChatProjectionVersionKey,
    val allItemIds: List<String>,
    val tailWindow: ChatTailWindowResolution,
    val boundedWindow: ChatBoundedRenderWindow,
    val hiddenPrefixCount: Int,
    val renderedItems: List<CascadeDisplayItem>,
    val isUnsentLocalDraft: Boolean,
    val isAwaitingHistoricalPrefix: Boolean,
    val contiguousLocalPrefix: ContiguousLocalPrefixMetrics,
    val hasUnloadedServerHistoryPrefix: Boolean,
    val activeFirstStepIndex: Int,
    val bodyCompleteness: ChatBodyCompletenessSnapshot,
    val isAtTopBoundaryNow: Boolean,
    val topPaginationState: HistoryPaginationTopState,
    val showExplicitLoadEarlierPill: Boolean,
    val pullToRefreshPolicy: ChatPullToRefreshPolicy,
    val currentPagingScopeKey: ChatRemotePagingScopeKey,
    val runningTaskCount: Int,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberChatHistoryPagingState(
    coordinator: AntigravityCoreCoordinator,
    activeCascadeId: String,
    returnPlace: ChatReadingPlace?,
    chatScrollGate: ChatScrollLiveUpdateGate,
    scope: CoroutineScope,
    isAutoScrollPinnedToBottomProvider: () -> Boolean,
    setAutoScrollPinnedToBottom: (Boolean) -> Unit,
): ChatHistoryPagingState {
    val chatContext = LocalContext.current
    val powerStateProvider = remember(chatContext) { AndroidPowerStateProvider(chatContext) }
    val remoteLatencyTracker = remember { ChatRemotePrepLatencyTracker() }
    val lastValidProjectionCache = remember { ChatLastValidProjectionCache() }
    val processOnlyInitialBackfillAttemptedScopes = remember { mutableSetOf<ChatRemotePagingScopeKey>() }
    val pullRefreshState = rememberPullToRefreshState()

    val state = remember(activeCascadeId) {
        ChatHistoryPagingState(
            activeCascadeId = activeCascadeId,
            returnPlace = returnPlace,
            powerStateProvider = powerStateProvider,
            remoteLatencyTracker = remoteLatencyTracker,
            lastValidProjectionCache = lastValidProjectionCache,
            pullRefreshState = pullRefreshState,
            processOnlyInitialBackfillAttemptedScopes = processOnlyInitialBackfillAttemptedScopes,
            chatScrollGate = chatScrollGate,
            scope = scope,
            coordinator = coordinator,
        )
    }
    state.latestDensity = LocalDensity.current.density.coerceAtLeast(1f)
    state.isAutoScrollPinnedToBottomProvider = isAutoScrollPinnedToBottomProvider
    state.setAutoScrollPinnedToBottom = setAutoScrollPinnedToBottom

    LaunchedEffect(state.isExplicitRemoteRevealPending) {
        chatScrollGate.setExplicitRevealPending(state.isExplicitRemoteRevealPending)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, activeCascadeId) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> {
                    state.isAppInForeground = true
                }
                Lifecycle.Event.ON_STOP -> {
                    state.isAppInForeground = false
                    state.cancelSpeculativeIfInFlight(reason = "app_backgrounded", recordCancelTelemetry = true)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (state.remoteRelayTracker.inFlightIsSpeculative) {
                state.activeSpeculativePrefetchToken += 1L
                state.activeSpeculativePrefetchJob?.cancel()
                state.activeSpeculativePrefetchJob = null
                coordinator.cancelSpeculativeHistoryPrefetch(activeCascadeId, reason = "screen_disposed")
            }
        }
    }

    return state
}

@Composable
internal fun computeChatPagingDerivedSnapshot(
    pagingState: ChatHistoryPagingState,
    coordinator: AntigravityCoreCoordinator,
    connectionState: ConnectionState,
    chatState: CascadeChatState,
    activeCascadeId: String,
    activePendingDraft: PendingDraftConversation?,
    activeSummary: CascadeSummary?,
    displayItems: List<CascadeDisplayItem>,
    allPendingWaitingSteps: List<CascadeStep>,
    pendingOptimisticStepIndices: Set<Int>,
    isCascadeStreaming: Boolean,
    isActiveSessionHostOnline: Boolean,
    isAutoScrollPinnedToBottom: Boolean,
): ChatPagingDerivedSnapshot {
    val activeStepsSnapshot = chatState.activeSteps
    val summaryBgTaskCount = activeSummary?.effectiveRunningBackgroundTaskCount ?: 0
    val commandProbe = remember(activeStepsSnapshot, pagingState.hasSettledInitialScroll, summaryBgTaskCount) {
        if (!pagingState.hasSettledInitialScroll) {
            null
        } else {
            activeStepsSnapshot.takeLast(50).lastOrNull {
                it.runCommand != null && (it.status == CortexStepStatus.IN_PROGRESS || it.status == CortexStepStatus.PENDING)
            }?.id ?: if (summaryBgTaskCount > 0) "summary-bg-$summaryBgTaskCount" else null
        }
    }
    var probedRunningTaskCount by remember(activeCascadeId, activeSummary?.originInstanceUuid) { mutableIntStateOf(0) }
    LaunchedEffect(activeCascadeId, activeSummary?.originInstanceUuid, activeSummary?.isCloud, commandProbe, isCascadeStreaming) {
        probedRunningTaskCount = 0
        if (commandProbe != null && activeSummary?.isCloud == false && !coordinator.isVerificationMode &&
            activeSummary.cascadeId == activeCascadeId
        ) {
            delay(600)
            try {
                probedRunningTaskCount = coordinator.connectionStore.activeClient()
                    ?.listRunningTasks(activeCascadeId, activeSummary.originInstanceUuid)?.size ?: 0
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                probedRunningTaskCount = 0
            }
        }
    }
    val runningTaskCount = maxOf(summaryBgTaskCount, probedRunningTaskCount)

    val projectionVersionKey = ChatProjectionVersionKey.of(
        cascadeId = activeCascadeId,
        dataVersion = pagingState.conversationDataVersion,
        timelineRevision = chatState.activeTimelineRevision,
        steps = activeStepsSnapshot,
        displayItems = displayItems,
    )
    LaunchedEffect(activeCascadeId, projectionVersionKey, pendingOptimisticStepIndices) {
        pagingState.confirmedStepTrackState = advanceConfirmedStepTrackState(
            previous = pagingState.confirmedStepTrackState,
            steps = activeStepsSnapshot,
            pendingOptimisticStepIndices = pendingOptimisticStepIndices,
        )
    }
    LaunchedEffect(
        activeCascadeId,
        connectionState.isConnected,
        connectionState.isDeviceNetworkReachable,
        connectionState.isNetworkExpensive,
        connectionState.isNetworkConstrained,
        connectionState.isNetworkingSuspended,
        connectionState.connectGeneration,
    ) {
        pagingState.cachedNetworkBudget = runCatching { coordinator.currentNetworkBudget() }
            .getOrElse { NetworkQualityBudget.forTier(NetworkQualityTier.NORMAL_WIFI) }
        pagingState.isSchedulerCircuitBreakerOpen = runCatching {
            coordinator.taskScheduler.diagnosticsSnapshot().hosts.any { it.speculativePreloadPaused }
        }.getOrDefault(false)
    }

    val allItemIds = remember(projectionVersionKey) { displayItems.map { it.id } }
    val activeOldestStepIndex = activeStepsSnapshot.firstOrNull()?.stepIndex ?: 0
    val isCloudSessionForOpenFill = coordinator.isSummaryCloudRuntime(activeCascadeId, activeSummary)
    val canFetchOpenFillFromServer = pagingState.isAppInForeground &&
        connectionState.isDeviceNetworkReachable &&
        !connectionState.isNetworkingSuspended &&
        (!connectionState.hasPairedBackend || isActiveSessionHostOnline) &&
        !isCloudSessionForOpenFill &&
        !coordinator.isVerificationMode
    val canRearmOpenFill = pagingState.openScreenFillState.canRearmForDisjointTail(
        oldestLoadedStepIndex = activeOldestStepIndex,
        hasUnloadedServerHistoryPrefix = activeOldestStepIndex > 0 &&
            activePendingDraft == null &&
            !coordinator.isVerificationMode &&
            (connectionState.hasPairedBackend || connectionState.isConnected),
        isPinnedToBottom = isAutoScrollPinnedToBottom,
        canFetchFromServer = canFetchOpenFillFromServer,
    )
    val isOpenFillActive = !coordinator.isVerificationMode &&
        (pagingState.openScreenFillState.isActive || canRearmOpenFill)
    val tailWindow = remember(
        allItemIds,
        pagingState.anchoredTopItemId,
        pagingState.anchoredHiddenPrefixCount,
        pagingState.lastTotalDisplayItemCount,
        coordinator.isVerificationMode,
        isAutoScrollPinnedToBottom,
        pagingState.isExplicitRemoteRevealPending,
        isOpenFillActive,
    ) {
        resolveChatTailWindow(
            itemIds = allItemIds,
            anchoredTopItemId = pagingState.anchoredTopItemId,
            anchoredHiddenPrefixCount = pagingState.anchoredHiddenPrefixCount,
            previousTotalCount = pagingState.lastTotalDisplayItemCount,
            pageSize = CHAT_TAIL_WINDOW_DEFAULT_PAGE_SIZE,
            disableWindowing = coordinator.isVerificationMode,
            revealPrependedPrefix = (!isAutoScrollPinnedToBottom || isOpenFillActive) && pagingState.isExplicitRemoteRevealPending,
            isAutoScrollPinnedToBottom = isAutoScrollPinnedToBottom,
        )
    }
    val isUnderResourcePressure = remember(
        pagingState.powerStateProvider,
        pagingState.boundedWindowFirstVisibleDisplayIndex,
        tailWindow.hiddenPrefixCount,
        isAutoScrollPinnedToBottom,
    ) {
        pagingState.powerStateProvider.isLowPowerModeEnabled ||
            pagingState.powerStateProvider.isThermalThrottled ||
            pagingState.powerStateProvider.isMemoryUnderPressure
    }
    val boundedWindow = remember(
        displayItems.size,
        tailWindow.hiddenPrefixCount,
        pagingState.boundedWindowFirstVisibleDisplayIndex,
        isAutoScrollPinnedToBottom,
        coordinator.isVerificationMode,
        isUnderResourcePressure,
    ) {
        resolveBoundedRenderWindow(
            totalDisplayItemCount = displayItems.size,
            hiddenPrefixCount = tailWindow.hiddenPrefixCount,
            firstVisibleRenderedDisplayIndex = pagingState.boundedWindowFirstVisibleDisplayIndex,
            isAutoScrollPinnedToBottom = isAutoScrollPinnedToBottom,
            disableWindowing = coordinator.isVerificationMode,
            isUnderResourcePressure = isUnderResourcePressure,
        )
    }
    val hiddenPrefixCount = boundedWindow.hiddenPrefixCount
    val renderedItems = remember(
        projectionVersionKey,
        boundedWindow.visibleStartIndex,
        boundedWindow.visibleEndIndexExclusive,
    ) {
        val start = boundedWindow.visibleStartIndex.coerceIn(0, displayItems.size)
        val end = boundedWindow.visibleEndIndexExclusive.coerceIn(start, displayItems.size)
        if (start == 0 && end == displayItems.size) displayItems else displayItems.subList(start, end)
    }

    val isUnsentLocalDraft = activePendingDraft != null || coordinator.isUnsentLocalNewConversation(activeCascadeId)
    val knownHistoryStepCount = activeSummary?.stepCount ?: 0
    val isHydratedTailSlice = CascadeStep.isHydratedTailSlice(activeStepsSnapshot)
    val hasServerHydratedPrefix = isHydratedTailSlice || (
        (activeStepsSnapshot.firstOrNull()?.stepIndex ?: 0) > 0 &&
            !activeStepsSnapshot.all { it.type == CortexStepType.USER_INPUT } &&
            activeStepsSnapshot.any { it.hasRenderableChatContent }
        )
    val isAwaitingHistoricalPrefix = activePendingDraft == null &&
        !coordinator.isVerificationMode &&
        (connectionState.hasPairedBackend || connectionState.isConnected) &&
        !hasServerHydratedPrefix &&
        (knownHistoryStepCount > CascadeStep.coveredStepExtent(activeStepsSnapshot) ||
            (activeStepsSnapshot.firstOrNull()?.stepIndex ?: 0) > 0) &&
        (activeStepsSnapshot.isEmpty() ||
            (activeStepsSnapshot.firstOrNull()?.stepIndex ?: 0) > 0 ||
            (activeStepsSnapshot.all { it.type == CortexStepType.USER_INPUT } &&
                !isCascadeStreaming &&
                activeCascadeId !in chatState.inFlightSendCascadeIds))
    val contiguousLocalPrefixStructure = remember(
        projectionVersionKey,
        hiddenPrefixCount,
        chatState.expandedEvidenceGroupIds,
    ) {
        computeContiguousHiddenLocalStructure(
            allSteps = activeStepsSnapshot,
            displayItems = displayItems,
            hiddenPrefixCount = hiddenPrefixCount,
            expandedEvidenceGroupIds = chatState.expandedEvidenceGroupIds,
            initialExpandedStepLimit = CascadeTimelineRow.DEFAULT_INITIAL_EXPANDED_STEP_LIMIT,
        )
    }
    val contiguousLocalPrefix = contiguousLocalPrefixStructure.toMetrics(
        estimatedRowHeightDp = pagingState.viewportScrollTracker.currentEstimatedRowHeightDp,
    )
    val hasUnloadedServerHistoryPrefix = activePendingDraft == null &&
        !coordinator.isVerificationMode &&
        !isUnsentLocalDraft &&
        (connectionState.hasPairedBackend || connectionState.isConnected) &&
        (hasServerHydratedPrefix || contiguousLocalPrefix.hasRemoteGapBeforeContiguousLocal)
    val activeFirstStepIndex = contiguousLocalPrefix.nextRemoteGapEndExclusive.takeIf { it > 0 }
        ?: (activeStepsSnapshot.firstOrNull()?.stepIndex ?: 0)
    val activeFailedBeforeStepIndex = pagingState.failedEarlierServerHistoryBeforeStepIndex
        ?.takeIf { activeFirstStepIndex > 0 && it == activeFirstStepIndex }
    val activeEarlierServerHistoryError = if (activeFailedBeforeStepIndex != null) {
        pagingState.earlierServerHistoryErrorMessage
    } else {
        null
    }
    val bodyCompleteness = remember(
        projectionVersionKey,
        activeSummary?.status,
        knownHistoryStepCount,
        allPendingWaitingSteps,
        chatState.isLoadingSteps,
        chatState.isSyncingLatestSteps,
        activeCascadeId in chatState.inFlightForegroundSyncCascadeIds,
        isAwaitingHistoricalPrefix,
        isCascadeStreaming,
        pendingOptimisticStepIndices,
    ) {
        evaluateAndroidChatBodyCompleteness(
            steps = activeStepsSnapshot,
            displayItems = displayItems,
            summaryStatus = activeSummary?.status,
            knownStepCount = knownHistoryStepCount,
            pendingWaitingSteps = allPendingWaitingSteps,
            isLoadingSteps = chatState.isLoadingSteps,
            isSyncingLatestSteps = chatState.isSyncingLatestSteps,
            isForegroundSyncInFlight = activeCascadeId in chatState.inFlightForegroundSyncCascadeIds,
            isAwaitingHistoricalPrefix = isAwaitingHistoricalPrefix,
            isCascadeStreaming = isCascadeStreaming,
            pendingOptimisticStepIndices = pendingOptimisticStepIndices,
        )
    }
    LaunchedEffect(
        activeCascadeId,
        activeFirstStepIndex,
        pagingState.failedEarlierServerHistoryBeforeStepIndex,
    ) {
        val failedBefore = pagingState.failedEarlierServerHistoryBeforeStepIndex ?: return@LaunchedEffect
        if (activeCascadeId.isNotBlank() && activeFirstStepIndex < failedBefore) {
            pagingState.remoteRelayTracker.clearFailureBoundary()
            coordinator.clearHistoryPagingFailureBoundary(activeCascadeId)
            pagingState.failedEarlierServerHistoryBeforeStepIndex = null
            pagingState.earlierServerHistoryErrorMessage = null
            pagingState.processOnlyInitialBackfillAttemptedScopes.remove(pagingState.latestPagingScopeKey)
        }
    }
    val isAtTopBoundaryNow = !isAutoScrollPinnedToBottom &&
        !pagingState.isPullRefreshing &&
        (pagingState.latestQuantizedSignal?.isAtTopBoundary == true)
    val hasConfirmedBeginningOfHistory = activeStepsSnapshot.isNotEmpty() &&
        activeFirstStepIndex == 0 &&
        !hasUnloadedServerHistoryPrefix &&
        !isAwaitingHistoricalPrefix &&
        bodyCompleteness.missingGaps.isEmpty() &&
        activeFailedBeforeStepIndex == null &&
        activeEarlierServerHistoryError == null &&
        (knownHistoryStepCount > 0 ||
            pagingState.hasConfirmedReachedEarliestInSession ||
            (!isHydratedTailSlice && bodyCompleteness.isRemoteCaughtUp && !connectionState.hasPairedBackend))
    val isAtTopBoundaryForTopState = isAtTopBoundaryNow ||
        (!pagingState.isTimelineContentScrollable && !pagingState.isPullRefreshing)
    val isPagingHostOnline = !coordinator.chatOfflinePresentationForSummary(
        summary = activeSummary,
        cascadeId = activeCascadeId,
    ).isOfflineShown
    val topPaginationState = resolveHistoryPaginationTopState(
        hiddenPrefixCount = hiddenPrefixCount,
        hasUnloadedServerHistoryPrefix = hasUnloadedServerHistoryPrefix,
        isAtTopBoundary = isAtTopBoundaryForTopState,
        isPreparingLocalBatch = pagingState.isPreparingLocalBatch,
        localExpandStartedAtMonotonicMs = pagingState.localExpandStartedAtMs,
        nowMonotonicMs = SystemClock.elapsedRealtime(),
        isLocalExpandDelayElapsed = pagingState.isLocalExpandDelayElapsed,
        isSilentPrefetchInFlight = pagingState.isSilentIdlePreloadingEarlierHistory || pagingState.remoteRelayTracker.isSilentPrefetchInFlight,
        isExplicitRemoteLoadInFlight = pagingState.isLoadingEarlierServerHistory || pagingState.remoteRelayTracker.isExplicitRemoteLoadInFlight,
        wasPromotedFromSilentPrefetch = pagingState.wasPromotedFromSilentPrefetch || pagingState.remoteRelayTracker.wasPromotedFromSilentPrefetch,
        activeRequestRange = pagingState.activeRemoteRequestRange ?: pagingState.remoteRelayTracker.inFlightRange,
        failedBeforeStepIndex = activeFailedBeforeStepIndex,
        errorMessage = activeEarlierServerHistoryError,
        isNetworkReachable = connectionState.isDeviceNetworkReachable && !connectionState.isNetworkingSuspended,
        isHostOnline = isPagingHostOnline,
        oldestLoadedStepIndex = activeFirstStepIndex,
        knownTotalStepCount = knownHistoryStepCount,
        hasConfirmedBeginningOfHistory = hasConfirmedBeginningOfHistory,
        missingGaps = bodyCompleteness.missingGaps,
        loadedStepsNotEmpty = activeStepsSnapshot.isNotEmpty(),
        totalDisplayItemCount = displayItems.size,
        hasExploredHistory = pagingState.hasExploredHistoryInSession,
        isVerificationMode = coordinator.isVerificationMode,
        isAwaitingHistoricalPrefix = isAwaitingHistoricalPrefix,
        isUnsentLocalDraft = isUnsentLocalDraft,
        isContentScrollable = pagingState.isTimelineContentScrollable,
    )
    LaunchedEffect(activeCascadeId, topPaginationState, isUnsentLocalDraft) {
        if (activeCascadeId.isNotBlank() && !isUnsentLocalDraft) {
            coordinator.chatStore.setHistoryPaginationTopState(activeCascadeId, topPaginationState)
        }
    }
    LaunchedEffect(pagingState.earlierMessagesTimer, topPaginationState.phase) {
        val isLocal = topPaginationState.phase == HistoryPaginationPhase.LOADING_LOCAL_DELAYED
        pagingState.earlierMessagesTimer.follow(topPaginationState.phase, pagingState.localExpandStartedAtMs.takeIf { isLocal })
    }
    val showExplicitLoadEarlierPill = !isOpenFillActive && ChatViewportHistory.shouldOfferExplicitLoadEarlierPill(
        hasUnloadedServerHistoryPrefix = hasUnloadedServerHistoryPrefix,
        hasReadableBody = bodyCompleteness.hasReadableBody,
        visibleDisplayItemCount = renderedItems.size,
        isContentScrollable = pagingState.isTimelineContentScrollable,
    )
    val pullToRefreshPolicy = evaluateChatPullToRefreshPolicy(
        isVerificationMode = coordinator.isPictureMode,
        hasPendingDraft = activePendingDraft != null,
        activeCascadeId = activeCascadeId,
        isUnsentLocalNewConversation = isUnsentLocalDraft,
        hasPairedOrConnectedBackend = connectionState.hasPairedBackend || connectionState.isConnected,
        isLoadingSteps = chatState.isLoadingSteps || pagingState.isLoadingEarlierServerHistory,
        hasInFlightStepSync = activeCascadeId in chatState.inFlightForegroundSyncCascadeIds,
        isLoadingOlderMessages = pagingState.isPreparingLocalBatch,
        hiddenPrefixCount = hiddenPrefixCount,
        isCascadeStreaming = isCascadeStreaming,
        isConnectingToBackend = !connectionState.isConnected && connectionState.isConnecting,
        isRefreshingRelayHosts = connectionState.isRefreshingRelayHosts,
        isPullRefreshing = pagingState.isPullRefreshing,
        hasUnloadedPrefixOnShortList = hasUnloadedServerHistoryPrefix &&
            (!bodyCompleteness.hasReadableBody || !pagingState.isTimelineContentScrollable),
    )

    val activeChannelName = connectionState.activeHost?.channel?.name ?: "DIRECT"
    val activeHostScopeId = activeSummary?.originInstanceUuid?.takeIf { it.isNotBlank() }
        ?: connectionState.activeHost?.instanceId
        ?: "default-host"
    val currentPagingScopeKey = ChatRemotePagingScopeKey(
        accountKey = connectionState.activeAuthUser,
        channel = activeChannelName,
        hostId = activeHostScopeId,
        cascadeId = activeCascadeId,
        connectionGeneration = connectionState.connectGeneration,
        dataVersion = pagingState.conversationDataVersion,
    )
    LaunchedEffect(currentPagingScopeKey) {
        val didSwitch = pagingState.remoteRelayTracker.syncScope(currentPagingScopeKey)
        if (didSwitch) {
            pagingState.resetOnScopeSwitch()
        } else {
            pagingState.failedEarlierServerHistoryBeforeStepIndex = pagingState.remoteRelayTracker.failedBoundaryStepIndex
            pagingState.earlierServerHistoryErrorMessage = pagingState.remoteRelayTracker.errorMessage
        }
    }

    pagingState.latestPagingScopeKey = currentPagingScopeKey
    pagingState.latestContiguousLocalPrefix = contiguousLocalPrefix
    pagingState.latestHasUnloadedServerPrefix = hasUnloadedServerHistoryPrefix
    pagingState.latestIsCascadeStreaming = isCascadeStreaming
    pagingState.latestIsAwaitingHistoricalPrefix = isAwaitingHistoricalPrefix
    pagingState.latestConnectionState = connectionState
    pagingState.latestIsHostOnline = isPagingHostOnline
    pagingState.latestActiveSummary = activeSummary
    pagingState.latestPullToRefreshPolicy = pullToRefreshPolicy

    return ChatPagingDerivedSnapshot(
        projectionVersionKey = projectionVersionKey,
        allItemIds = allItemIds,
        tailWindow = tailWindow,
        boundedWindow = boundedWindow,
        hiddenPrefixCount = hiddenPrefixCount,
        renderedItems = renderedItems,
        isUnsentLocalDraft = isUnsentLocalDraft,
        isAwaitingHistoricalPrefix = isAwaitingHistoricalPrefix,
        contiguousLocalPrefix = contiguousLocalPrefix,
        hasUnloadedServerHistoryPrefix = hasUnloadedServerHistoryPrefix,
        activeFirstStepIndex = activeFirstStepIndex,
        bodyCompleteness = bodyCompleteness,
        isAtTopBoundaryNow = isAtTopBoundaryNow,
        topPaginationState = topPaginationState,
        showExplicitLoadEarlierPill = showExplicitLoadEarlierPill,
        pullToRefreshPolicy = pullToRefreshPolicy,
        currentPagingScopeKey = currentPagingScopeKey,
        runningTaskCount = runningTaskCount,
    )
}
