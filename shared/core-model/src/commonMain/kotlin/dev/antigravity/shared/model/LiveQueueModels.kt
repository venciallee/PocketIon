package dev.antigravity.shared.model

import kotlinx.serialization.Serializable

/**
 * Priority-ordered groups for the unified Live Queue (`needsYou -> running -> failed -> unread`).
 */
@Serializable(with = LiveQueueGroupSerializer::class)
public enum class LiveQueueGroup(public val priorityRank: Int) {
    NEEDS_YOU(0),
    RUNNING(1),
    FAILED(2),
    UNREAD(3),
}

public object LiveQueueGroupSerializer : ResilientEnumSerializer<LiveQueueGroup>(
    serialName = "dev.antigravity.shared.model.LiveQueueGroup",
    entriesProvider = { LiveQueueGroup.entries },
    fallbackProvider = { LiveQueueGroup.UNREAD },
)

/**
 * Snapshot of a single conversation inside the persisted [LiveQueueState].
 *
 * All non-essential fields carry defaults so payloads written by older versions
 * decode cleanly without throwing.
 */
@Serializable
public data class LiveQueueItem(
    public val cascadeId: String,
    public val title: String = "",
    public val group: LiveQueueGroup = LiveQueueGroup.UNREAD,
    public val status: CortexStepStatus = CortexStepStatus.UNSPECIFIED,
    public val updatedAtEpochMs: Long = 0L,
    public val hostName: String = "",
    public val workspaceName: String = "",
    public val branchName: String = "",
    public val currentStepIndex: Int = 0,
    public val totalSteps: Int = 0,
    public val pendingApprovalStepIndex: Int? = null,
    public val pendingApprovalCommand: String? = null,
    /** Names the request that [pendingApprovalCommand] shows, for a Deny action to send back. Null when it is unknown. */
    public val pendingApprovalRequestId: String? = null,
    public val activeToolAction: String = "",
    public val isHostOnline: Boolean = true,
    public val isUnread: Boolean = false,
    public val isCloud: Boolean = false,
)

/**
 * Persisted Live Queue state shared between live sync and cold-start Live Activity / Notification taps.
 *
 * - [focusCascadeId] is the conversation currently displayed on the card.
 * - [front] is always the first item in [items] (highest priority, newest first).
 * - [lastTapAtEpochMs] records when the user last tapped `next()`; after [LiveQueue.TAP_TIMEOUT_MS]
 *   (10 s), the next queue update resets focus back to [front].
 * - [shownAtEpochMs] records when the current focused card appeared (drives the 0.7 s late-tap guard).
 */
@Serializable
public data class LiveQueueState(
    public val items: List<LiveQueueItem> = emptyList(),
    public val focusCascadeId: String? = null,
    public val lastTapAtEpochMs: Long? = null,
    public val shownAtEpochMs: Long = 0L,
    public val updatedAtEpochMs: Long = 0L,
) {
    /** The highest-priority item at the head of the queue, or null if empty. */
    public val front: LiveQueueItem?
        get() = items.firstOrNull()

    /** The item currently displayed on the card, falling back to [front] if absent. */
    public val focus: LiveQueueItem?
        get() = focusCascadeId?.let { id -> items.firstOrNull { it.cascadeId == id } } ?: front

    /** Zero-based index of [focus] inside [items], or null if the queue is empty. */
    public val focusIndex: Int?
        get() {
            val current = focus ?: return null
            val idx = items.indexOfFirst { it.cascadeId == current.cascadeId }
            return idx.takeIf { it >= 0 }
        }

    public val isEmpty: Boolean
        get() = items.isEmpty()

    public val size: Int
        get() = items.size
}

/**
 * Pure state machine building and advancing the unified Live Queue (`needsYou -> running -> failed -> unread`).
 */
public object LiveQueue {
    /** Maximum number of conversations retained in the live queue. */
    public const val MAX_ITEMS: Int = 9

    /** Maximum age (24 hours) for finished `failed` and `unread` conversations to enter the queue. */
    public const val MAX_FINISHED_AGE_MS: Long = 86_400_000L

    /** Elapsed time (10 seconds) after the last `next()` tap before a queue update resets focus to [LiveQueueState.front]. */
    public const val TAP_TIMEOUT_MS: Long = 10_000L

    /**
     * Classifies a [CascadeSummary] into its [LiveQueueGroup], or returns `null` if it does not qualify.
     *
     * Rules:
     * 1. Archived conversations are always excluded.
     * 2. `NEEDS_YOU`: status is `WAITING` or `BLOCKED` and host is online.
     * 3. `RUNNING`: `isEffectivelyRunning == true` (and not waiting/blocked) and host is online.
     * 4. `FAILED`: status is `ERROR`, `isUnread == true`, finished within the last 24 hours (host may be offline).
     * 5. `UNREAD`: finished (not waiting/blocked/running/error), `isUnread == true`, finished within the last 24 hours (host may be offline).
     */
    public fun classifyGroup(
        summary: CascadeSummary,
        isHostOnline: Boolean,
        nowEpochMs: Long,
    ): LiveQueueGroup? {
        if (summary.isArchived) return null

        val isWaiting = summary.status == CortexStepStatus.WAITING ||
            summary.status == CortexStepStatus.BLOCKED
        if (isWaiting) {
            return if (isHostOnline) LiveQueueGroup.NEEDS_YOU else null
        }

        if (summary.isEffectivelyRunning) {
            return if (isHostOnline) LiveQueueGroup.RUNNING else null
        }

        if (!summary.isUnread) return null

        if (!isWithinFinishedWindow(updatedAtEpochMs = summary.updatedAtEpochMs, nowEpochMs = nowEpochMs)) {
            return null
        }

        return if (summary.status == CortexStepStatus.ERROR) {
            LiveQueueGroup.FAILED
        } else {
            LiveQueueGroup.UNREAD
        }
    }

    /**
     * Builds the canonically ordered, capped list of [LiveQueueItem]s from conversation summaries.
     * Groups are ordered `needsYou -> running -> failed -> unread`, newest first within each group,
     * capped at [maxItems] (default 9).
     *
     * [requestIdOf] names a waiting request, so that a card's Deny reaches the request the card shows.
     */
    public fun buildItems(
        summaries: List<CascadeSummary>,
        isHostOnline: (CascadeSummary) -> Boolean,
        nowEpochMs: Long,
        maxItems: Int = MAX_ITEMS,
        requestIdOf: (CascadeStep) -> String? = { null },
    ): List<LiveQueueItem> {
        if (summaries.isEmpty() || maxItems <= 0) return emptyList()
        val seenIds = HashSet<String>(summaries.size)
        val candidates = ArrayList<LiveQueueItem>(summaries.size)
        for (summary in summaries) {
            if (summary.cascadeId.isBlank() || !seenIds.add(summary.cascadeId)) continue
            val online = isHostOnline(summary)
            val group = classifyGroup(summary = summary, isHostOnline = online, nowEpochMs = nowEpochMs)
                ?: continue
            // The card shows the newest request, so its buttons must be checked against that one.
            val shownWaitingStep = summary.pendingWaitingSteps.lastOrNull { it.isWaitingForUser }
                ?: summary.pendingWaitingSteps.lastOrNull()
            val shownRequestText = shownWaitingStep?.let { WaitingInteractionPreviewFormatter.formatPreview(it) }
            candidates.add(
                LiveQueueItem(
                    cascadeId = summary.cascadeId,
                    title = summary.title,
                    group = group,
                    status = summary.status,
                    updatedAtEpochMs = summary.updatedAtEpochMs,
                    hostName = summary.originHostName.orEmpty(),
                    workspaceName = summary.projectSlug,
                    branchName = summary.branchName,
                    currentStepIndex = summary.currentStepIndex,
                    totalSteps = summary.totalSteps,
                    pendingApprovalStepIndex = shownWaitingStep?.stepIndex,
                    // The card's text and its Deny must be about the same request.
                    pendingApprovalCommand = shownRequestText ?: summary.pendingInteractionTitle,
                    pendingApprovalRequestId = shownWaitingStep
                        ?.takeIf { it.isWaitingForUser && shownRequestText != null }
                        ?.let(requestIdOf),
                    activeToolAction = summary.statusSubtitle,
                    isHostOnline = online,
                    isUnread = summary.isUnread,
                    isCloud = summary.isCloud,
                ),
            )
        }
        return sortAndCap(candidates, maxItems = maxItems)
    }

    /**
     * Reconciles a new set of conversation summaries against [previous] while preserving
     * focus stability, new-ask preemption, removal takeover, and the 10-second tap timeout.
     */
    public fun update(
        previous: LiveQueueState,
        summaries: List<CascadeSummary>,
        isHostOnline: (CascadeSummary) -> Boolean,
        nowEpochMs: Long,
        maxItems: Int = MAX_ITEMS,
        requestIdOf: (CascadeStep) -> String? = { null },
    ): LiveQueueState {
        val nextItems = buildItems(
            summaries = summaries,
            isHostOnline = isHostOnline,
            nowEpochMs = nowEpochMs,
            maxItems = maxItems,
            requestIdOf = requestIdOf,
        )
        return updateFromItems(
            previous = previous,
            candidateItems = nextItems,
            nowEpochMs = nowEpochMs,
            maxItems = maxItems,
        )
    }

    /**
     * Reconciles already-built [candidateItems] against [previous] using the Live Queue
     * focus state machine.
     */
    public fun updateFromItems(
        previous: LiveQueueState,
        candidateItems: List<LiveQueueItem>,
        nowEpochMs: Long,
        maxItems: Int = MAX_ITEMS,
    ): LiveQueueState {
        val nextItems = sortAndCap(candidateItems, maxItems = maxItems)
        if (nextItems.isEmpty()) {
            return LiveQueueState(
                items = emptyList(),
                focusCascadeId = null,
                lastTapAtEpochMs = null,
                shownAtEpochMs = 0L,
                updatedAtEpochMs = nowEpochMs,
            )
        }

        val nextIds = nextItems.mapTo(HashSet(nextItems.size)) { it.cascadeId }
        val previousNeedsYouIds = previous.items
            .asSequence()
            .filter { it.group == LiveQueueGroup.NEEDS_YOU }
            .mapTo(HashSet()) { it.cascadeId }

        // 1. A newly arrived `needsYou` item (not already waiting in previous state) takes focus, once.
        val newlyArrivedAsk = nextItems.firstOrNull {
            it.group == LiveQueueGroup.NEEDS_YOU && it.cascadeId !in previousNeedsYouIds
        }

        val previousFocusId = previous.focusCascadeId
        val tapTimedOut = previous.lastTapAtEpochMs != null &&
            (nowEpochMs - previous.lastTapAtEpochMs) >= TAP_TIMEOUT_MS

        val nextFocusId: String
        val nextLastTapAt: Long?

        when {
            newlyArrivedAsk != null -> {
                nextFocusId = newlyArrivedAsk.cascadeId
                nextLastTapAt = null
            }
            tapTimedOut -> {
                nextFocusId = nextItems.first().cascadeId
                nextLastTapAt = null
            }
            previousFocusId != null && previousFocusId in nextIds -> {
                // Keep the currently viewed card steady while newly arriving non-ask items join their group.
                nextFocusId = previousFocusId
                nextLastTapAt = previous.lastTapAtEpochMs
            }
            previousFocusId != null -> {
                // Focused conversation left the queue: the item after it takes over; if it was last, wrap to first.
                val oldIdx = previous.items.indexOfFirst { it.cascadeId == previousFocusId }
                val successor = if (oldIdx >= 0 && oldIdx + 1 < previous.items.size) {
                    previous.items
                        .subList(oldIdx + 1, previous.items.size)
                        .firstOrNull { it.cascadeId in nextIds }
                } else {
                    null
                }
                nextFocusId = successor?.cascadeId ?: nextItems.first().cascadeId
                nextLastTapAt = previous.lastTapAtEpochMs
            }
            else -> {
                nextFocusId = nextItems.first().cascadeId
                nextLastTapAt = null
            }
        }

        val nextShownAt = if (nextFocusId != previousFocusId || previous.shownAtEpochMs <= 0L) {
            nowEpochMs
        } else {
            previous.shownAtEpochMs
        }

        return LiveQueueState(
            items = nextItems,
            focusCascadeId = nextFocusId,
            lastTapAtEpochMs = nextLastTapAt,
            shownAtEpochMs = nextShownAt,
            updatedAtEpochMs = nowEpochMs,
        )
    }

    /**
     * Advances focus to the following item in the queue, wrapping around to the first item.
     * Mutates nothing else — never alters any item's `isUnread` flag.
     */
    public fun next(
        state: LiveQueueState,
        nowEpochMs: Long,
    ): LiveQueueState {
        if (state.items.isEmpty()) return state
        val currentIdx = state.focusIndex ?: 0
        val nextIdx = (currentIdx + 1) % state.items.size
        val nextFocusId = state.items[nextIdx].cascadeId
        val focusChanged = nextFocusId != state.focusCascadeId
        val nextShownAt = if (focusChanged || state.shownAtEpochMs <= 0L) {
            nowEpochMs
        } else {
            state.shownAtEpochMs
        }
        return state.copy(
            focusCascadeId = nextFocusId,
            lastTapAtEpochMs = nowEpochMs,
            shownAtEpochMs = nextShownAt,
            updatedAtEpochMs = nowEpochMs,
        )
    }

    private fun isWithinFinishedWindow(
        updatedAtEpochMs: Long,
        nowEpochMs: Long,
    ): Boolean {
        if (updatedAtEpochMs <= 0L) return false
        val ageMs = nowEpochMs - updatedAtEpochMs
        return ageMs <= MAX_FINISHED_AGE_MS
    }

    private fun sortAndCap(
        items: List<LiveQueueItem>,
        maxItems: Int,
    ): List<LiveQueueItem> {
        if (items.isEmpty() || maxItems <= 0) return emptyList()
        return items
            .sortedWith(
                compareBy<LiveQueueItem> { it.group.priorityRank }
                    .thenByDescending { it.updatedAtEpochMs }
                    .thenBy { it.cascadeId },
            )
            .take(maxItems)
    }
}

/**
 * Action kinds dispatched from Live Activity / Live Update surfaces.
 */
@Serializable(with = LiveQueueActionKindSerializer::class)
public enum class LiveQueueActionKind {
    ALLOW,
    DENY,
    STOP,
    MARK_READ,
    NEXT,
}

public object LiveQueueActionKindSerializer : ResilientEnumSerializer<LiveQueueActionKind>(
    serialName = "dev.antigravity.shared.model.LiveQueueActionKind",
    entriesProvider = { LiveQueueActionKind.entries },
    fallbackProvider = { LiveQueueActionKind.NEXT },
)

/**
 * Payload carried by every live card tap so the late-tap guard can validate timing,
 * conversation identity, and waiting step match.
 */
@Serializable
public data class LiveQueueAction(
    public val kind: LiveQueueActionKind,
    public val cascadeId: String,
    public val stepIndex: Int? = null,
    public val shownAtEpochMs: Long,
)

/**
 * Reason a [LiveQueueAction] was ignored by [LiveActionGuard].
 */
public enum class LiveActionRejectionReason {
    LATE_TAP_TOO_SOON,
    ASK_NO_LONGER_WAITING,
    STEP_MISMATCH,
}

/**
 * Result of evaluating a [LiveQueueAction] against [LiveActionGuard].
 */
public sealed class LiveActionGuardResult {
    public data object Accepted : LiveActionGuardResult()
    public data class Rejected(public val reason: LiveActionRejectionReason) : LiveActionGuardResult()

    public val isAccepted: Boolean
        get() = this is Accepted
}

/**
 * Pure late-tap & stale-ask guard shared across iOS and Android live surfaces.
 *
 * - `NEXT` is always accepted regardless of elapsed time.
 * - `ALLOW`, `DENY`, `STOP`, and `MARK_READ` are ignored when `< 700 ms` have elapsed since `shownAt`.
 * - `ALLOW` and `DENY` are also ignored when the targeted ask is no longer waiting or its step changed.
 */
public object LiveActionGuard {
    /** Minimum time a card must be visible before destructive or state-changing taps are honored. */
    public const val MIN_TAP_DELAY_MS: Long = 700L

    public fun evaluate(
        action: LiveQueueAction,
        currentItem: LiveQueueItem?,
        nowEpochMs: Long,
    ): LiveActionGuardResult {
        if (action.kind == LiveQueueActionKind.NEXT) {
            return LiveActionGuardResult.Accepted
        }

        val elapsedMs = nowEpochMs - action.shownAtEpochMs
        if (elapsedMs < MIN_TAP_DELAY_MS) {
            return LiveActionGuardResult.Rejected(LiveActionRejectionReason.LATE_TAP_TOO_SOON)
        }

        if (action.kind == LiveQueueActionKind.ALLOW || action.kind == LiveQueueActionKind.DENY) {
            if (currentItem == null ||
                currentItem.cascadeId != action.cascadeId ||
                currentItem.group != LiveQueueGroup.NEEDS_YOU
            ) {
                return LiveActionGuardResult.Rejected(LiveActionRejectionReason.ASK_NO_LONGER_WAITING)
            }
            val requestedStep = action.stepIndex
            val currentStep = currentItem.pendingApprovalStepIndex
            if (requestedStep != null && currentStep != null && requestedStep != currentStep) {
                return LiveActionGuardResult.Rejected(LiveActionRejectionReason.STEP_MISMATCH)
            }
        }

        return LiveActionGuardResult.Accepted
    }

    public fun evaluate(
        action: LiveQueueAction,
        currentSummary: CascadeSummary?,
        isHostOnline: Boolean = true,
        nowEpochMs: Long,
    ): LiveActionGuardResult {
        if (action.kind == LiveQueueActionKind.NEXT) {
            return LiveActionGuardResult.Accepted
        }

        val elapsedMs = nowEpochMs - action.shownAtEpochMs
        if (elapsedMs < MIN_TAP_DELAY_MS) {
            return LiveActionGuardResult.Rejected(LiveActionRejectionReason.LATE_TAP_TOO_SOON)
        }

        if (action.kind == LiveQueueActionKind.ALLOW || action.kind == LiveQueueActionKind.DENY) {
            val isWaiting = currentSummary != null &&
                !currentSummary.isArchived &&
                currentSummary.cascadeId == action.cascadeId &&
                isHostOnline &&
                (currentSummary.status == CortexStepStatus.WAITING ||
                    currentSummary.status == CortexStepStatus.BLOCKED)
            if (!isWaiting) {
                return LiveActionGuardResult.Rejected(LiveActionRejectionReason.ASK_NO_LONGER_WAITING)
            }
            val requestedStep = action.stepIndex
            val waitingSteps = currentSummary.pendingWaitingSteps
            if (requestedStep != null && waitingSteps.isNotEmpty()) {
                val matchesWaiting = waitingSteps.any { it.stepIndex == requestedStep }
                if (!matchesWaiting) {
                    return LiveActionGuardResult.Rejected(LiveActionRejectionReason.STEP_MISMATCH)
                }
            }
        }

        return LiveActionGuardResult.Accepted
    }
}

/**
 * Three-state outcome of an idempotent `markRead(cascadeId)` attempt so bridges and callers can
 * distinguish a host-confirmed write from an offline/transiently queued write or an explicit refusal.
 */
@Serializable(with = MarkReadOutcomeSerializer::class)
public enum class MarkReadOutcome {
    CONFIRMED,
    QUEUED_PENDING,
    REFUSED,
}

public object MarkReadOutcomeSerializer : ResilientEnumSerializer<MarkReadOutcome>(
    serialName = "dev.antigravity.shared.model.MarkReadOutcome",
    entriesProvider = { MarkReadOutcome.entries },
    fallbackProvider = { MarkReadOutcome.QUEUED_PENDING },
)

/**
 * Durable offline-sticky mark-read record persisted across syncs and app restarts until
 * either the host confirms the write, the host explicitly refuses it, or a newer reply arrives.
 */
@Serializable
public data class PendingMarkReadRecord(
    public val cascadeId: String,
    public val markedAtEpochMs: Long,
    public val baselineUpdatedAtEpochMs: Long = 0L,
    public val baselineStepCount: Int = 0,
    public val instanceUuidOverride: String? = null,
) {
    /**
     * Returns true when [incoming] reflects a newer reply or step progress after this
     * mark-read was recorded, meaning the pending read override must be dropped.
     *
     * Compares against [baselineUpdatedAtEpochMs] when available (falling back to
     * [markedAtEpochMs] only when no server baseline timestamp was recorded) so device-clock
     * skew ahead of the host never masks a genuine newer reply.
     */
    public fun isSupersededBy(incoming: CascadeSummary): Boolean {
        val baselineTs = if (baselineUpdatedAtEpochMs > 0L) baselineUpdatedAtEpochMs else markedAtEpochMs
        if (incoming.updatedAtEpochMs > baselineTs) return true
        if (baselineStepCount > 0 && incoming.stepCount > baselineStepCount) return true
        return false
    }
}

/**
 * Post-confirmation read guard recorded after a remote mark-read / viewed write succeeds.
 *
 * Prevents already-read conversations from bouncing back to unread when:
 * 1. An in-flight or eventually-consistent `ListConversations` / summary poll returns a stale
 *    `lastUserViewTime` (`null` or older than the confirmed write), or
 * 2. The backend bumps `last_modified_time` within a few seconds of `UpsertConversationConfig` /
 *    `UpdateConversationAnnotations` without any new steps (`stepCount` unchanged).
 *
 * Immediately yields when a genuine new reply arrives (`stepCount` advances, `updatedAt` moves
 * past the write-echo tolerance, or status becomes `WAITING`/`BLOCKED`), or when another device
 * explicitly marks the conversation unread (`isMarkedAsUnread == true`).
 */
@Serializable
public data class ConfirmedReadGuard(
    public val cascadeId: String,
    public val confirmedViewedAtEpochMs: Long,
    public val confirmedWallClockMs: Long,
    public val baselineUpdatedAtEpochMs: Long = 0L,
    public val baselineStepCount: Int = 0,
    public val initialServerMarkedAsUnread: Boolean = false,
) {
    public companion object {
        /** Grace window (15s) for an explicit `marked_as_unread = false` write to propagate on Cloud. */
        public const val MARKED_UNREAD_PROPAGATION_GRACE_MS: Long = 15_000L

        /** Tolerance (10s) for config/annotation writes bumping `last_modified_time` with no new steps. */
        public const val WRITE_ECHO_UPDATED_AT_TOLERANCE_MS: Long = 10_000L

        /** Max age (7 days) before a persisted confirmed-read guard is pruned. */
        public const val MAX_AGE_MS: Long = 7L * 86_400_000L

        /** Max persisted entries to keep preferences compact. */
        public const val MAX_ENTRIES: Int = 100
    }

    public fun isSupersededBy(
        incoming: CascadeSummary,
        nowMs: Long,
    ): Boolean {
        if (incoming.status == CortexStepStatus.WAITING || incoming.status == CortexStepStatus.BLOCKED) {
            return true
        }
        if (baselineStepCount > 0 && incoming.stepCount > baselineStepCount) {
            return true
        }
        val effectiveAnchorMs = maxOf(baselineUpdatedAtEpochMs, confirmedViewedAtEpochMs)
        if (effectiveAnchorMs > 0L && incoming.updatedAtEpochMs > effectiveAnchorMs + WRITE_ECHO_UPDATED_AT_TOLERANCE_MS) {
            return true
        }
        if (incoming.isMarkedAsUnread) {
            val withinPropagationGrace = initialServerMarkedAsUnread &&
                confirmedWallClockMs > 0L &&
                (nowMs - confirmedWallClockMs) < MARKED_UNREAD_PROPAGATION_GRACE_MS
            if (!withinPropagationGrace) {
                return true
            }
        }
        return false
    }
}

