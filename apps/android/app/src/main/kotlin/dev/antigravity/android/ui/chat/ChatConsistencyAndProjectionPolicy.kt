package dev.antigravity.android.ui.chat

import dev.antigravity.shared.model.CascadeDisplayItem
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeTimelineRow
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.StepInterval

/**
 * Pure-Kotlin consistency, completeness, projection-preservation, and sync-trigger policies for
 * Android `CascadeChatScreen` & `AntigravityAppRoot`.
 *
 * Kept UI-framework-free (no Android/Compose runtime dependencies) so every P0/P1 data-consistency,
 * visibility-milestone, anchor-preservation, and mid-list invalidation invariant is deterministically
 * verifiable in fast JVM unit tests.
 */

// -----------------------------------------------------------------------------
// P0-1: Contiguous Floor, Confirmed Rollback Tracking & Safe Fallback Projection
// -----------------------------------------------------------------------------

/**
 * Computes the oldest contiguous server step index connected to [beforeStepIndex] in [stepsAfterLoad].
 *
 * Strictly requires the interval to span/touch [beforeStepIndex] (`beforeStepIndex in startIndex..endIndexExclusive`).
 * Never falls back to `stepsAfterLoad.firstOrNull()?.stepIndex`, which would silently jump across a
 * non-adjacent gap (e.g. `[183, 188)` + `[198, 218)` falsely reporting floor `183` instead of `198`).
 */
internal fun resolveContiguousFloorAfterEarlierPage(
    stepsAfterLoad: List<CascadeStep>,
    beforeStepIndex: Int,
): Int {
    if (beforeStepIndex <= 0 || stepsAfterLoad.isEmpty()) return beforeStepIndex.coerceAtLeast(0)
    val covered = CascadeStep.coveredStepIntervals(stepsAfterLoad)
    return covered
        .lastOrNull { beforeStepIndex in it.startIndex..it.endIndexExclusive }
        ?.startIndex
        ?: beforeStepIndex
}

internal data class ConfirmedStepTrackState(
    val confirmedCount: Int = 0,
    val confirmedMaxStepIndex: Int = -1,
    val dataVersion: Long = 0L,
)

/**
 * Tracks confirmed server steps (excluding optimistic/queued outbox steps) and increments
 * [ConfirmedStepTrackState.dataVersion] ONLY when a genuine server rollback/regeneration shrinks
 * the confirmed timeline — never when optimistic outbox bubbles are added or reconciled.
 */
internal fun advanceConfirmedStepTrackState(
    previous: ConfirmedStepTrackState,
    steps: List<CascadeStep>,
    pendingOptimisticStepIndices: Set<Int> = emptySet(),
): ConfirmedStepTrackState {
    var confirmedCount = 0
    var maxConfirmedIdx = -1
    for (step in steps) {
        if (step.isQueuedInOutbox || step.stepIndex < 0 || step.stepIndex in pendingOptimisticStepIndices) {
            continue
        }
        confirmedCount += 1
        if (step.stepIndex > maxConfirmedIdx) {
            maxConfirmedIdx = step.stepIndex
        }
    }
    val didConfirmedRollback = previous.confirmedCount > 0 && (
        confirmedCount < previous.confirmedCount ||
            (previous.confirmedMaxStepIndex >= 0 && maxConfirmedIdx in 0 until previous.confirmedMaxStepIndex)
        )
    return ConfirmedStepTrackState(
        confirmedCount = confirmedCount,
        confirmedMaxStepIndex = maxConfirmedIdx,
        dataVersion = if (didConfirmedRollback) previous.dataVersion + 1L else previous.dataVersion,
    )
}

/**
 * Computes sorted missing step intervals `[startIndex, endIndexExclusive)` strictly inside `[0, extent)`.
 */
internal fun computeMissingStepGaps(
    coveredIntervals: List<StepInterval>,
    knownTotalStepCount: Int = 0,
): List<StepInterval> {
    if (coveredIntervals.isEmpty()) {
        return if (knownTotalStepCount > 0) {
            listOf(StepInterval(0, knownTotalStepCount))
        } else {
            emptyList()
        }
    }
    val gaps = mutableListOf<StepInterval>()
    var cursor = 0
    for (interval in coveredIntervals) {
        if (interval.startIndex > cursor) {
            gaps.add(StepInterval(cursor, interval.startIndex))
        }
        if (interval.endIndexExclusive > cursor) {
            cursor = interval.endIndexExclusive
        }
    }
    if (knownTotalStepCount > cursor) {
        gaps.add(StepInterval(cursor, knownTotalStepCount))
    }
    return gaps
}

// -----------------------------------------------------------------------------
// P0-3: Auto-Scroll Pinning & Anchor Preservation
// -----------------------------------------------------------------------------

internal data class ChatAutoScrollPinDecision(
    val isPinnedToBottom: Boolean,
    val shouldExpandTrimmedSuffix: Boolean,
)

/**
 * Evaluates whether the viewport should pin/unpin bottom-follow without falsely re-pinning
 * on short viewports while the user is actively loading/revealing earlier history or scrolling
 * upward toward older messages. Also signals [shouldExpandTrimmedSuffix] when the user scrolls
 * to the bottom of a trimmed bounded render window so the latest step is always reachable.
 */
internal fun resolveNextAutoScrollPinnedState(
    currentlyPinnedToBottom: Boolean,
    isContentOccludedBelowComposer: Boolean,
    trimmedSuffixCount: Int,
    isScrolling: Boolean,
    isUserDragging: Boolean,
    isProgrammaticScroll: Boolean,
    isLoadingEarlierServerHistory: Boolean,
    isExplicitRemoteRevealPending: Boolean,
    isPreparingLocalBatch: Boolean,
    scrollDirection: ChatScrollDirection,
): ChatAutoScrollPinDecision {
    if (!isContentOccludedBelowComposer && trimmedSuffixCount > 0) {
        // User scrolled down to the bottom edge of a bounded render window: restore suffix first
        // so they can continue scrolling all the way to the true latest step.
        return ChatAutoScrollPinDecision(
            isPinnedToBottom = false,
            shouldExpandTrimmedSuffix = true,
        )
    }
    if (!isContentOccludedBelowComposer && trimmedSuffixCount == 0) {
        val isActivelyReadingEarlier = isLoadingEarlierServerHistory ||
            isExplicitRemoteRevealPending ||
            isPreparingLocalBatch ||
            scrollDirection == ChatScrollDirection.UPWARD_TOWARD_OLDER
        if (isActivelyReadingEarlier && !currentlyPinnedToBottom) {
            return ChatAutoScrollPinDecision(
                isPinnedToBottom = false,
                shouldExpandTrimmedSuffix = false,
            )
        }
        return ChatAutoScrollPinDecision(
            isPinnedToBottom = true,
            shouldExpandTrimmedSuffix = false,
        )
    }
    if (isUserDragging || (isScrolling && !isProgrammaticScroll)) {
        return ChatAutoScrollPinDecision(
            isPinnedToBottom = false,
            shouldExpandTrimmedSuffix = false,
        )
    }
    return ChatAutoScrollPinDecision(
        isPinnedToBottom = currentlyPinnedToBottom,
        shouldExpandTrimmedSuffix = false,
    )
}

/**
 * Decides whether a tail-follow emission may snap the list to bottom.
 * Never snaps if the user has already unpinned to read earlier history — even if initial sync
 * hadn't finished anchoring yet.
 */
internal fun shouldSnapListToBottomOnTailFollow(
    isVerificationMode: Boolean,
    hasRenderedRows: Boolean,
    isInitialAnchor: Boolean,
    didBackfillHistoryPrepend: Boolean,
    isAutoScrollPinnedToBottom: Boolean,
    isPreparingLocalBatch: Boolean,
    isLoadingEarlierServerHistory: Boolean,
    isExplicitRemoteRevealPending: Boolean,
    isOpenScreenFillActive: Boolean = false,
): Boolean {
    if (isVerificationMode || !hasRenderedRows) return false
    if (!isAutoScrollPinnedToBottom) return false
    if (isPreparingLocalBatch) return false
    if (!isOpenScreenFillActive && (isLoadingEarlierServerHistory || isExplicitRemoteRevealPending)) return false
    return isInitialAnchor || didBackfillHistoryPrepend || isAutoScrollPinnedToBottom
}

/**
 * The chats of the pictures never tail-follow, and they render the approval card inline (live chats dock it above the
 * composer). Open those chats at the bottom so neither the composer nor the scroll-to-bottom arrow covers Deny / Allow.
 */
internal fun shouldOpenDemoChatAtInlineApproval(
    isVerificationMode: Boolean,
    hasPendingApproval: Boolean,
    hasRenderedRows: Boolean,
): Boolean = isVerificationMode && hasPendingApproval && hasRenderedRows

// -----------------------------------------------------------------------------
// P0-4: Separated Body Completeness Predicates & Extended ChatOpenTimeline Tracker
// -----------------------------------------------------------------------------

internal data class ChatBodyCompletenessSnapshot(
    val hasAnyDisplayRow: Boolean,
    val hasReadableBody: Boolean,
    val hasCurrentTurnAgentReply: Boolean,
    val hasTerminalOutcome: Boolean,
    val hasPendingInteraction: Boolean,
    val isRemoteCaughtUp: Boolean,
    val isLegitimateProcessOnlySession: Boolean,
    val lastConfirmedStepIndex: Int?,
    val latestReadableBodyStepIndex: Int?,
    val latestCurrentTurnAgentReplyStepId: String?,
    val coveredIntervals: List<StepInterval>,
    val missingGaps: List<StepInterval>,
)

/**
 * Returns `true` when [step] carries human-readable conversational/outcome body text rather than
 * being a bare process/tool/thinking header. Does NOT alter `CascadeStep.hasRenderableChatContent`,
 * so tool groups, errors, and approvals remain visible as before.
 */
internal fun isReadableBodyStep(step: CascadeStep): Boolean {
    return when (step.type) {
        CortexStepType.USER_INPUT -> !step.userInput.isNullOrBlank() || step.attachedMedia.isNotEmpty()
        CortexStepType.PLANNER_RESPONSE,
        CortexStepType.NOTIFY_USER -> !step.plannerResponse?.response.isNullOrBlank() ||
            !step.fallbackSummary.isNullOrBlank()
        CortexStepType.ERROR_MESSAGE -> !step.errorMessage?.message.isNullOrBlank() ||
            !step.errorMessage?.detail.isNullOrBlank() ||
            !step.fallbackSummary.isNullOrBlank() ||
            !step.plannerResponse?.response.isNullOrBlank()
        else -> step.isErrorMessageStep && (
            !step.errorMessage?.message.isNullOrBlank() ||
                !step.errorMessage?.detail.isNullOrBlank() ||
                !step.fallbackSummary.isNullOrBlank()
            )
    }
}

/**
 * Returns `true` when [step] is an assistant prose reply (`PLANNER_RESPONSE` / `NOTIFY_USER`) with
 * non-blank readable response text (not merely thinking or tool execution).
 */
internal fun isReadableAgentReplyStep(step: CascadeStep): Boolean =
    (step.type == CortexStepType.PLANNER_RESPONSE || step.type == CortexStepType.NOTIFY_USER) &&
        !step.plannerResponse?.response.isNullOrBlank()

internal fun isReadableBodyRow(row: CascadeTimelineRow): Boolean = when (row) {
    is CascadeTimelineRow.SingleStep -> isReadableBodyStep(row.step)
    is CascadeTimelineRow.EvidenceNoteRow -> isReadableBodyStep(row.step)
    is CascadeTimelineRow.EvidenceGroupHeader,
    is CascadeTimelineRow.ToolGroup,
    is CascadeTimelineRow.EvidenceWorkRow,
    is CascadeTimelineRow.EvidenceStepRow,
    is CascadeTimelineRow.EvidenceShowMoreRow,
    is CascadeTimelineRow.EvidenceLiveStatusRow,
    is CascadeTimelineRow.EvidenceWaitingRow -> false
}

internal fun isAnyDisplayContentRow(row: CascadeTimelineRow): Boolean = when (row) {
    is CascadeTimelineRow.SingleStep,
    is CascadeTimelineRow.EvidenceGroupHeader,
    is CascadeTimelineRow.ToolGroup,
    is CascadeTimelineRow.EvidenceNoteRow,
    is CascadeTimelineRow.EvidenceWorkRow,
    is CascadeTimelineRow.EvidenceStepRow,
    is CascadeTimelineRow.EvidenceLiveStatusRow,
    is CascadeTimelineRow.EvidenceWaitingRow -> true
    is CascadeTimelineRow.EvidenceShowMoreRow -> false
}

/**
 * Evaluates separated body-completeness predicates for Android chat UI without conflating
 * process-group headers with readable prose or current-turn agent replies.
 */
internal fun evaluateAndroidChatBodyCompleteness(
    steps: List<CascadeStep>,
    displayItems: List<CascadeDisplayItem>,
    summaryStatus: CortexStepStatus?,
    knownStepCount: Int,
    pendingWaitingSteps: List<CascadeStep>,
    isLoadingSteps: Boolean,
    isSyncingLatestSteps: Boolean,
    isForegroundSyncInFlight: Boolean,
    isAwaitingHistoricalPrefix: Boolean,
    isCascadeStreaming: Boolean,
    pendingOptimisticStepIndices: Set<Int> = emptySet(),
): ChatBodyCompletenessSnapshot {
    val coveredIntervals = CascadeStep.coveredStepIntervals(steps)
    val extent = CascadeStep.coveredStepExtent(steps)
    val missingGaps = computeMissingStepGaps(coveredIntervals, knownTotalStepCount = maxOf(knownStepCount, extent))

    val hasAnyDisplayRow = displayItems.isNotEmpty()
    val hasReadableBody = steps.any { isReadableBodyStep(it) }

    val lastUserIdx = steps.indexOfLast {
        it.type == CortexStepType.USER_INPUT && !it.isQueuedInOutbox && it.stepIndex !in pendingOptimisticStepIndices
    }
    val currentTurnTail = if (lastUserIdx >= 0) steps.subList(lastUserIdx + 1, steps.size) else steps
    val latestCurrentTurnReply = currentTurnTail.lastOrNull { isReadableAgentReplyStep(it) }
    val hasCurrentTurnAgentReply = latestCurrentTurnReply != null

    val hasPendingInteraction = pendingWaitingSteps.any { it.isWaitingForUser } ||
        steps.any { it.isWaitingForUser && it.stepIndex !in pendingOptimisticStepIndices }

    val hasUnansweredUserTurn = CascadeStep.hasUnansweredLatestUserTurn(steps)
    val summaryIsTerminal = summaryStatus == CortexStepStatus.DONE ||
        summaryStatus == CortexStepStatus.ERROR ||
        summaryStatus == CortexStepStatus.CANCELLED
    val hasTerminalOutcome = CascadeStep.hasTerminalTurnOutcome(steps) ||
        (summaryIsTerminal && !isCascadeStreaming && !hasPendingInteraction && !hasUnansweredUserTurn && steps.isNotEmpty())

    val isRemoteCaughtUp = !isLoadingSteps &&
        !isSyncingLatestSteps &&
        !isForegroundSyncInFlight &&
        !isAwaitingHistoricalPrefix &&
        !isCascadeStreaming &&
        (knownStepCount <= 0 || extent >= knownStepCount)

    val isLegitimateProcessOnlySession = hasAnyDisplayRow &&
        !hasCurrentTurnAgentReply &&
        isRemoteCaughtUp &&
        (hasPendingInteraction || hasTerminalOutcome || summaryIsTerminal)

    val lastConfirmedStepIndex = steps
        .asSequence()
        .filter { !it.isQueuedInOutbox && it.stepIndex >= 0 && it.stepIndex !in pendingOptimisticStepIndices }
        .maxOfOrNull { it.stepIndex }
    val latestReadableBodyStepIndex = steps
        .asSequence()
        .filter { isReadableBodyStep(it) && it.stepIndex >= 0 }
        .maxOfOrNull { it.stepIndex }

    return ChatBodyCompletenessSnapshot(
        hasAnyDisplayRow = hasAnyDisplayRow,
        hasReadableBody = hasReadableBody,
        hasCurrentTurnAgentReply = hasCurrentTurnAgentReply,
        hasTerminalOutcome = hasTerminalOutcome,
        hasPendingInteraction = hasPendingInteraction,
        isRemoteCaughtUp = isRemoteCaughtUp,
        isLegitimateProcessOnlySession = isLegitimateProcessOnlySession,
        lastConfirmedStepIndex = lastConfirmedStepIndex,
        latestReadableBodyStepIndex = latestReadableBodyStepIndex,
        latestCurrentTurnAgentReplyStepId = latestCurrentTurnReply?.id,
        coveredIntervals = coveredIntervals,
        missingGaps = missingGaps,
    )
}

/**
 * Stage constants aligned 1:1 with shared `ChatOpenTimeline` contract (`#37`):
 * all stage names are passed through `coordinator.recordChatOpenStage(cascadeId, stage)`.
 */
internal object AndroidChatOpenStages {
    const val LEGACY_VISIBLE: String = "visible"
    const val FIRST_ROW_VISIBLE: String = "firstRowVisible"
    const val FIRST_READABLE_BODY_VISIBLE: String = "firstReadableBodyVisible"
    const val LATEST_REPLY_VISIBLE: String = "latestReplyVisible"
    const val TERMINAL_OUTCOME_VISIBLE: String = "terminalOutcomeVisible"
    const val REMOTE_CONFIRMED_CAUGHT_UP: String = "remoteConfirmedCaughtUp"
    const val LEAVE: String = "leave"
}

internal data class ChatOpenVisibilitySnapshot(
    val cascadeId: String,
    val firstRowVisibleMs: Long? = null,
    val firstReadableBodyVisibleMs: Long? = null,
    val latestReplyVisibleMs: Long? = null,
    val terminalOutcomeVisibleMs: Long? = null,
    val remoteConfirmedCaughtUpMs: Long? = null,
    /**
     * Elapsed ms spent showing ONLY process-group / tool chrome before readable body or latest reply
     * became visible. Remains `null` (unobserved) if the user leaves before body/reply arrives —
     * NEVER falsely recorded as `0ms`!
     */
    val processOnlyDurationMs: Long? = null,
    val unobservedMilestones: Set<String> = emptySet(),
    val wasLeftBeforeCompletion: Boolean = false,
)

/**
 * Continuous per-open visibility milestone tracker for Android `CascadeChatScreen`.
 *
 * Unlike legacy single-shot `"visible"` (which closed the timeline on the first `EvidenceGroupHeader`),
 * this tracker continues observing viewport frames until readable body, latest reply / terminal
 * outcome, and remote caught-up are observed — or until the user leaves/switches chats.
 */
internal class ChatOpenVisibilityTracker(
    private val cascadeId: String,
    private val openedAtMonotonicMs: Long,
) {
    private var firstRowVisibleMs: Long? = null
    private var firstReadableBodyVisibleMs: Long? = null
    private var latestReplyVisibleMs: Long? = null
    private var terminalOutcomeVisibleMs: Long? = null
    private var remoteConfirmedCaughtUpMs: Long? = null
    private var processOnlyStartedAtMs: Long? = null
    private var processOnlyDurationMs: Long? = null
    private var leftBeforeCompletion: Boolean = false
    private var unobservedMilestones: Set<String> = emptySet()

    val isFullyObserved: Boolean
        get() = leftBeforeCompletion || (
            firstRowVisibleMs != null &&
                remoteConfirmedCaughtUpMs != null &&
                (latestReplyVisibleMs != null || terminalOutcomeVisibleMs != null)
            )

    fun observeFrame(
        nowMonotonicMs: Long,
        visibleRowKeys: Set<String>,
        renderedRows: List<CascadeTimelineRow>,
        completeness: ChatBodyCompletenessSnapshot,
    ): List<String> {
        if (leftBeforeCompletion || cascadeId.isBlank()) return emptyList()
        val elapsedMs = (nowMonotonicMs - openedAtMonotonicMs).coerceAtLeast(0L)
        val emitted = mutableListOf<String>()

        var anyRowVisibleNow = false
        var anyReadableBodyVisibleNow = false
        var latestReplyVisibleNow = false
        var terminalRowVisibleNow = false

        val latestReplyStepId = completeness.latestCurrentTurnAgentReplyStepId
        if (visibleRowKeys.isNotEmpty() && renderedRows.isNotEmpty()) {
            for (row in renderedRows) {
                if (row.id !in visibleRowKeys) continue
                if (isAnyDisplayContentRow(row)) {
                    anyRowVisibleNow = true
                }
                if (isReadableBodyRow(row)) {
                    anyReadableBodyVisibleNow = true
                }
                if (row is CascadeTimelineRow.SingleStep) {
                    if (latestReplyStepId != null && row.step.id == latestReplyStepId) {
                        latestReplyVisibleNow = true
                    }
                    if (completeness.hasTerminalOutcome &&
                        (row.step.isErrorMessageStep ||
                            row.step.status == CortexStepStatus.ERROR ||
                            row.step.status == CortexStepStatus.CANCELLED ||
                            (latestReplyStepId != null && row.step.id == latestReplyStepId))
                    ) {
                        terminalRowVisibleNow = true
                    }
                }
            }
        }

        if (anyRowVisibleNow && firstRowVisibleMs == null) {
            firstRowVisibleMs = elapsedMs
            emitted.add(AndroidChatOpenStages.FIRST_ROW_VISIBLE)
            emitted.add(AndroidChatOpenStages.LEGACY_VISIBLE)
            if (!anyReadableBodyVisibleNow && !latestReplyVisibleNow) {
                processOnlyStartedAtMs = nowMonotonicMs
            }
        }

        if (anyReadableBodyVisibleNow && firstReadableBodyVisibleMs == null) {
            firstReadableBodyVisibleMs = elapsedMs
            emitted.add(AndroidChatOpenStages.FIRST_READABLE_BODY_VISIBLE)
            val procStart = processOnlyStartedAtMs
            if (procStart != null && processOnlyDurationMs == null) {
                processOnlyDurationMs = (nowMonotonicMs - procStart).coerceAtLeast(0L)
            }
        }

        if (latestReplyVisibleNow && latestReplyVisibleMs == null) {
            latestReplyVisibleMs = elapsedMs
            emitted.add(AndroidChatOpenStages.LATEST_REPLY_VISIBLE)
            val procStart = processOnlyStartedAtMs
            if (procStart != null && processOnlyDurationMs == null) {
                processOnlyDurationMs = (nowMonotonicMs - procStart).coerceAtLeast(0L)
            }
        }

        if ((terminalRowVisibleNow || (completeness.isLegitimateProcessOnlySession && anyRowVisibleNow)) &&
            completeness.hasTerminalOutcome &&
            terminalOutcomeVisibleMs == null
        ) {
            terminalOutcomeVisibleMs = elapsedMs
            emitted.add(AndroidChatOpenStages.TERMINAL_OUTCOME_VISIBLE)
        }

        if (completeness.isRemoteCaughtUp && remoteConfirmedCaughtUpMs == null) {
            remoteConfirmedCaughtUpMs = elapsedMs
            emitted.add(AndroidChatOpenStages.REMOTE_CONFIRMED_CAUGHT_UP)
        }

        return emitted
    }

    /**
     * Called on screen disposal or conversation switch. If key milestones were never observed,
     * records them in [ChatOpenVisibilitySnapshot.unobservedMilestones] (keeping
     * `processOnlyDurationMs = null` when body never appeared — never fabricating `0ms`) and
     * returns `"leave"` for `recordChatOpenStage`.
     */
    fun recordLeave(): List<String> {
        if (isFullyObserved || cascadeId.isBlank()) return emptyList()
        val missing = linkedSetOf<String>()
        if (firstRowVisibleMs == null) missing.add(AndroidChatOpenStages.FIRST_ROW_VISIBLE)
        if (firstReadableBodyVisibleMs == null) missing.add(AndroidChatOpenStages.FIRST_READABLE_BODY_VISIBLE)
        if (latestReplyVisibleMs == null) missing.add(AndroidChatOpenStages.LATEST_REPLY_VISIBLE)
        if (remoteConfirmedCaughtUpMs == null) missing.add(AndroidChatOpenStages.REMOTE_CONFIRMED_CAUGHT_UP)
        unobservedMilestones = missing
        leftBeforeCompletion = missing.isNotEmpty()
        return if (missing.isNotEmpty()) listOf(AndroidChatOpenStages.LEAVE) else emptyList()
    }

    fun snapshot(): ChatOpenVisibilitySnapshot = ChatOpenVisibilitySnapshot(
        cascadeId = cascadeId,
        firstRowVisibleMs = firstRowVisibleMs,
        firstReadableBodyVisibleMs = firstReadableBodyVisibleMs,
        latestReplyVisibleMs = latestReplyVisibleMs,
        terminalOutcomeVisibleMs = terminalOutcomeVisibleMs,
        remoteConfirmedCaughtUpMs = remoteConfirmedCaughtUpMs,
        processOnlyDurationMs = processOnlyDurationMs,
        unobservedMilestones = unobservedMilestones,
        wasLeftBeforeCompletion = leftBeforeCompletion,
    )
}

// -----------------------------------------------------------------------------
// P1-1: O(1) Monotonic Revision + Identity Key & Last-Valid Projection Preservation
// -----------------------------------------------------------------------------

/**
 * O(1) Compose invalidation key combining monotonic store revision with reference identity hashes
 * and sizes. Eliminates per-frame O(N) deep `List.equals` across 1,000-step conversations while
 * guaranteeing immediate invalidation whenever ANY middle step's body or approval mutates (even if
 * total count, first step, and last step remain unchanged).
 */
internal data class ChatProjectionVersionKey(
    val cascadeId: String,
    val dataVersion: Long,
    val timelineRevision: Long,
    val stepsIdentityHash: Int,
    val stepsCount: Int,
    val displayItemsIdentityHash: Int,
    val displayItemsCount: Int,
) {
    companion object {
        fun of(
            cascadeId: String,
            dataVersion: Long,
            timelineRevision: Long,
            steps: List<CascadeStep>,
            displayItems: List<CascadeDisplayItem>,
        ): ChatProjectionVersionKey = ChatProjectionVersionKey(
            cascadeId = cascadeId,
            dataVersion = dataVersion,
            timelineRevision = timelineRevision,
            stepsIdentityHash = System.identityHashCode(steps),
            stepsCount = steps.size,
            displayItemsIdentityHash = System.identityHashCode(displayItems),
            displayItemsCount = displayItems.size,
        )
    }
}

/**
 * Resolves effective display items without flashing empty if `displayItems` was transiently evicted
 * (e.g. memory pressure dropped offscreen `displayItemsByCascadeId`) while `activeSteps` is still
 * present for the same conversation.
 */
internal fun resolveEffectiveDisplayItems(
    steps: List<CascadeStep>,
    storeDisplayItems: List<CascadeDisplayItem>,
): List<CascadeDisplayItem> {
    if (storeDisplayItems.isNotEmpty() || steps.isEmpty()) {
        return storeDisplayItems
    }
    return CascadeDisplayItem.buildDisplayItems(steps)
}

/**
 * Preserves the last valid flattened timeline rows for the exact `(cascadeId, dataVersion)` family
 * while >120-item off-main `CascadeTimelineRow.flatten` runs, preventing blank flashes when
 * crossing the async flatten threshold — while immediately isolating/clearing on conversation
 * switch, delete, or rollback (`dataVersion` change).
 */
internal class ChatLastValidProjectionCache {
    private var cachedCascadeId: String = ""
    private var cachedDataVersion: Long = -1L
    private var cachedRows: List<CascadeTimelineRow> = emptyList()

    fun publish(
        cascadeId: String,
        dataVersion: Long,
        rows: List<CascadeTimelineRow>,
    ): List<CascadeTimelineRow> {
        if (cascadeId != cachedCascadeId || dataVersion != cachedDataVersion) {
            cachedCascadeId = cascadeId
            cachedDataVersion = dataVersion
            cachedRows = rows
            return rows
        }
        if (rows.isNotEmpty()) {
            cachedRows = rows
        }
        return rows
    }

    fun resolveForPendingAsyncFlatten(
        cascadeId: String,
        dataVersion: Long,
        asyncRowsForCurrentKey: List<CascadeTimelineRow>?,
        hasExpectedItems: Boolean,
    ): List<CascadeTimelineRow> {
        if (cascadeId != cachedCascadeId || dataVersion != cachedDataVersion) {
            // Conversation switch, delete, or rollback: strictly isolate previous chat's projection!
            cachedCascadeId = cascadeId
            cachedDataVersion = dataVersion
            cachedRows = asyncRowsForCurrentKey.orEmpty()
            return cachedRows
        }
        if (!asyncRowsForCurrentKey.isNullOrEmpty()) {
            cachedRows = asyncRowsForCurrentKey
            return asyncRowsForCurrentKey
        }
        if (!hasExpectedItems) {
            cachedRows = emptyList()
            return emptyList()
        }
        return cachedRows
    }

    fun invalidate() {
        cachedCascadeId = ""
        cachedDataVersion = -1L
        cachedRows = emptyList()
    }
}

// -----------------------------------------------------------------------------
// P1-2: Request-Source Tagging, Duplicate Tail-Read Elimination & Anonymized Diagnostics
// -----------------------------------------------------------------------------

internal enum class AndroidChatSyncTriggerSource {
    OPEN_CHAT,
    DEEP_LINK,
    SUMMARY_ADVANCE,
    HOST_RECOVERED,
    MANUAL_RETRY,
    PULL_TO_REFRESH,
    APPROVAL_FOLLOWUP,
}

internal data class AndroidChatSyncTriggerDecision(
    val shouldSync: Boolean,
    val useForceRefreshLatest: Boolean,
    val source: AndroidChatSyncTriggerSource,
    val reason: String,
)

/**
 * Pure policy governing Android's chat tail-sync trigger decisions in `AntigravityAppRoot`:
 * 1. Prevents infinite network loops on legitimate process-only completed sessions
 *    (`summary.status == DONE && summary.stepCount <= loadedCount && !hasUnansweredLatestUserTurn`).
 * 2. Distinguishes forced recovery/retry sources from passive summary advances.
 */
internal fun evaluateAndroidChatSyncTrigger(
    source: AndroidChatSyncTriggerSource,
    cascadeId: String,
    isVerificationMode: Boolean,
    isUnsentLocalNewConversation: Boolean,
    hasFailedSendForLocalPlaceholder: Boolean,
    canReachBackend: Boolean,
    isForegroundSyncInFlight: Boolean,
    isLoadingSteps: Boolean,
    loadedSteps: List<CascadeStep>,
    summaryStepCount: Int?,
    summaryStatus: CortexStepStatus?,
): AndroidChatSyncTriggerDecision {
    if (isVerificationMode || cascadeId.isBlank() || isUnsentLocalNewConversation) {
        return AndroidChatSyncTriggerDecision(false, false, source, "ineligible_cascade")
    }
    val isForced = source == AndroidChatSyncTriggerSource.MANUAL_RETRY ||
        source == AndroidChatSyncTriggerSource.HOST_RECOVERED ||
        source == AndroidChatSyncTriggerSource.PULL_TO_REFRESH ||
        source == AndroidChatSyncTriggerSource.APPROVAL_FOLLOWUP
    if (!isForced && isForegroundSyncInFlight) {
        return AndroidChatSyncTriggerDecision(false, false, source, "foreground_sync_in_flight")
    }
    if (!isForced && hasFailedSendForLocalPlaceholder) {
        return AndroidChatSyncTriggerDecision(false, false, source, "failed_local_placeholder")
    }
    if (!isForced && source != AndroidChatSyncTriggerSource.OPEN_CHAT && !canReachBackend) {
        return AndroidChatSyncTriggerDecision(false, false, source, "backend_unreachable")
    }
    if (isForced || source == AndroidChatSyncTriggerSource.OPEN_CHAT || source == AndroidChatSyncTriggerSource.DEEP_LINK) {
        val forceRefresh = isForced || source == AndroidChatSyncTriggerSource.DEEP_LINK
        return AndroidChatSyncTriggerDecision(true, forceRefresh, source, "explicit_or_open")
    }

    // SUMMARY_ADVANCE path: check whether there is genuinely missing/active server state.
    val loadedCount = CascadeStep.coveredStepExtent(loadedSteps)
    val needsInitialLoad = loadedCount == 0
    if (!needsInitialLoad && isLoadingSteps) {
        return AndroidChatSyncTriggerDecision(false, false, source, "loading_in_progress")
    }
    val summaryIsActiveOrTerminalFailure = summaryStatus == CortexStepStatus.IN_PROGRESS ||
        summaryStatus == CortexStepStatus.PENDING ||
        summaryStatus == CortexStepStatus.WAITING ||
        summaryStatus == CortexStepStatus.BLOCKED ||
        summaryStatus == CortexStepStatus.ERROR ||
        summaryStatus == CortexStepStatus.CANCELLED
    val summaryIsDoneAndCaughtUp = summaryStatus == CortexStepStatus.DONE &&
        (summaryStepCount == null || summaryStepCount <= loadedCount) &&
        !CascadeStep.hasUnansweredLatestUserTurn(loadedSteps)
    if (!needsInitialLoad && summaryIsDoneAndCaughtUp) {
        // Legitimate process-only or completed session with server caught up: never loop sync!
        return AndroidChatSyncTriggerDecision(false, false, source, "done_and_caught_up")
    }
    val hasMoreServerSteps = summaryStepCount != null && summaryStepCount > loadedCount
    val hasUnansweredTurn = loadedSteps.isNotEmpty() && CascadeStep.hasUnansweredLatestUserTurn(loadedSteps)
    if (!needsInitialLoad && !hasMoreServerSteps && !summaryIsActiveOrTerminalFailure && !hasUnansweredTurn) {
        return AndroidChatSyncTriggerDecision(false, false, source, "already_caught_up")
    }
    return AndroidChatSyncTriggerDecision(true, false, source, "summary_advanced_or_active")
}

internal data class AndroidChatSyncKey(
    val cascadeId: String,
    val summaryStepCount: Int,
    val summaryStatus: CortexStepStatus?,
    val summaryUpdatedAtEpochMs: Long,
)

/**
 * Coalesces duplicate compatible tail reads triggered across overlapping Compose `LaunchedEffect`s
 * (e.g., `DEEP_LINK` + `OPEN_CHAT` + `SUMMARY_ADVANCE` firing on the same frame).
 */
internal class AndroidChatSyncDeduplicator(
    private val dedupWindowMs: Long = 1_500L,
) {
    private var lastKey: AndroidChatSyncKey? = null
    private var lastIssuedAtMs: Long = 0L

    fun shouldIssue(
        key: AndroidChatSyncKey,
        source: AndroidChatSyncTriggerSource,
        nowMonotonicMs: Long,
    ): Boolean {
        val bypassDedup = source == AndroidChatSyncTriggerSource.MANUAL_RETRY ||
            source == AndroidChatSyncTriggerSource.HOST_RECOVERED ||
            source == AndroidChatSyncTriggerSource.PULL_TO_REFRESH ||
            source == AndroidChatSyncTriggerSource.APPROVAL_FOLLOWUP
        if (!bypassDedup && lastKey == key && (nowMonotonicMs - lastIssuedAtMs) in 0L until dedupWindowMs) {
            return false
        }
        lastKey = key
        lastIssuedAtMs = nowMonotonicMs
        return true
    }

    fun reset() {
        lastKey = null
        lastIssuedAtMs = 0L
    }
}

/**
 * Formats an anonymized, privacy-safe single-line diagnostic summary for Android chat consistency
 * & paging telemetry. Records ONLY structural indices, intervals, gaps, flags, and trigger enums —
 * NEVER logs message bodies, user prompts, file paths, or real account/host identities.
 */
internal fun formatAnonymizedChatDiagnosticSummary(
    cascadeTag: String,
    completeness: ChatBodyCompletenessSnapshot,
    visibility: ChatOpenVisibilitySnapshot?,
    hiddenPrefixCount: Int,
    trimmedSuffixCount: Int,
    isPinnedToBottom: Boolean,
    lastSyncSource: AndroidChatSyncTriggerSource? = null,
): String {
    val safeTag = cascadeTag.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(12).ifEmpty { "c-anon" }
    val intervals = completeness.coveredIntervals.joinToString(",") { "[${it.startIndex},${it.endIndexExclusive})" }
    val gaps = completeness.missingGaps.joinToString(",") { "[${it.startIndex},${it.endIndexExclusive})" }
    val procOnlyMs = visibility?.processOnlyDurationMs?.toString() ?: "unobserved"
    val src = lastSyncSource?.name ?: "NONE"
    return "chat=$safeTag covered=$intervals gaps=$gaps lastConfirmed=${completeness.lastConfirmedStepIndex ?: -1} " +
        "latestBody=${completeness.latestReadableBodyStepIndex ?: -1} anyRow=${completeness.hasAnyDisplayRow} " +
        "body=${completeness.hasReadableBody} reply=${completeness.hasCurrentTurnAgentReply} " +
        "terminal=${completeness.hasTerminalOutcome} pending=${completeness.hasPendingInteraction} " +
        "caughtUp=${completeness.isRemoteCaughtUp} processOnly=${completeness.isLegitimateProcessOnlySession} " +
        "procOnlyMs=$procOnlyMs hidden=$hiddenPrefixCount trimmed=$trimmedSuffixCount pinned=$isPinnedToBottom src=$src"
}

// -----------------------------------------------------------------------------
// P0 Top Loading Feedback: Strict Separation of Initial Load, Latest Sync & Earlier Paging
// -----------------------------------------------------------------------------

internal enum class AndroidChatFloatingPillKind {
    NONE,
    CONNECTING,
    SYNCING_LATEST,
    DELAYED_READ,
    LOADING_INITIAL_CONVERSATION,
    AWAITING_HISTORICAL_PREFIX,
}

/**
 * Resolves the floating top-level status pill for initial chat open and latest-message sync.
 *
 * Intentionally takes ZERO earlier-history pagination flags so earlier paging can NEVER suppress
 * or masquerade as initial load (`isLoadingInitialChat`) or latest sync (`isSyncingLatestSteps`),
 * and vice versa.
 */
internal fun resolveAndroidChatFloatingPillKind(
    isPullRefreshing: Boolean,
    isOfflineReconnectingTopLevel: Boolean,
    hasPendingDraft: Boolean,
    isVerificationMode: Boolean,
    isUnsentLocalDraft: Boolean,
    hasPairedOrConnectedBackend: Boolean,
    isConnected: Boolean,
    isConnecting: Boolean,
    isLoadingInitialChat: Boolean,
    isSyncingLatestSteps: Boolean,
    isCascadeStreaming: Boolean,
    hasPendingWaitingStep: Boolean,
    hasDisplayItems: Boolean,
    isAwaitingHistoricalPrefix: Boolean,
    isReadDelayed: Boolean = false,
    isSendingActiveMessage: Boolean = false,
): AndroidChatFloatingPillKind {
    if (isPullRefreshing ||
        isOfflineReconnectingTopLevel ||
        hasPendingDraft ||
        isVerificationMode ||
        isUnsentLocalDraft ||
        (hasDisplayItems && isSendingActiveMessage)
    ) {
        return AndroidChatFloatingPillKind.NONE
    }
    val isActivelyConnecting = hasPairedOrConnectedBackend && !isConnected && isConnecting
    if (isActivelyConnecting) {
        return AndroidChatFloatingPillKind.CONNECTING
    }
    if (hasDisplayItems && isConnected && isReadDelayed) return AndroidChatFloatingPillKind.DELAYED_READ
    if (hasPairedOrConnectedBackend && isSyncingLatestSteps) {
        return AndroidChatFloatingPillKind.SYNCING_LATEST
    }
    if (!hasDisplayItems && (isConnecting || isLoadingInitialChat)) {
        return AndroidChatFloatingPillKind.LOADING_INITIAL_CONVERSATION
    }
    if (isCascadeStreaming || hasPendingWaitingStep) {
        return AndroidChatFloatingPillKind.NONE
    }
    if (hasDisplayItems && isLoadingInitialChat && isAwaitingHistoricalPrefix) {
        return AndroidChatFloatingPillKind.AWAITING_HISTORICAL_PREFIX
    }
    if (hasDisplayItems && isLoadingInitialChat) {
        return AndroidChatFloatingPillKind.SYNCING_LATEST
    }
    return AndroidChatFloatingPillKind.NONE
}
