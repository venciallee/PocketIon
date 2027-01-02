package dev.antigravity.android.core.platform

import dev.antigravity.shared.model.ConversationNotificationEvent
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.LiveActionGuard
import dev.antigravity.shared.model.LiveActionGuardResult
import dev.antigravity.shared.model.LiveActionRejectionReason
import dev.antigravity.shared.model.LiveProgressPhase
import dev.antigravity.shared.model.LiveProgressSnapshot
import dev.antigravity.shared.model.LiveQueue
import dev.antigravity.shared.model.LiveQueueAction
import dev.antigravity.shared.model.LiveQueueActionKind
import dev.antigravity.shared.model.LiveQueueGroup
import dev.antigravity.shared.model.LiveQueueItem
import dev.antigravity.shared.model.LiveQueueState

/**
 * Presentation mode for the Android Live Queue notification lifecycle, complying with
 * Google's Android 16 Live Update policy:
 * - Only start / maintain a promoted foreground service while active work (`NEEDS_YOU` or `RUNNING`) exists.
 * - Demote to a normal swipeable notification when the last active item finishes into unread/failed.
 * - Post a normal swipeable notification directly (never starting FGS) when backgrounding with only unread/failed.
 */
enum class LiveQueuePresentationMode {
    START_OR_UPDATE_FOREGROUND,
    DEMOTE_TO_NORMAL_NOTIFICATION,
    POST_NORMAL_NOTIFICATION,
    CANCEL_AND_STOP,
}

data class LiveQueuePresentationDecision(
    val mode: LiveQueuePresentationMode,
    val snapshot: LiveProgressSnapshot?,
    val shouldAlertSound: Boolean,
    val shouldKeepBackgroundSync: Boolean,
)

/**
 * Snapshot of a dismissed queue entry used to keep a swiped-away card dismissed until
 * something NEW needs the user or finishes (or the user opens the app).
 */
data class DismissedQueueSignature(
    val cascadeId: String,
    val group: LiveQueueGroup,
    val updatedAtEpochMs: Long,
    val pendingApprovalStepIndex: Int?,
)

/**
 * Tracks swiped-away Live Queue cards so polling/sync updates do not re-post the card
 * until a genuinely new ask, finish, or error arrives — or the user re-enters the app.
 */
class LiveQueueDismissTracker {
    private val lock = Any()
    private val dismissedByCascade = mutableMapOf<String, DismissedQueueSignature>()

    fun recordDismissedQueue(state: LiveQueueState?, fallbackCascadeId: String? = null) {
        synchronized(lock) {
            dismissedByCascade.clear()
            if (state != null && state.items.isNotEmpty()) {
                for (item in state.items) {
                    dismissedByCascade[item.cascadeId] = DismissedQueueSignature(
                        cascadeId = item.cascadeId,
                        group = item.group,
                        updatedAtEpochMs = item.updatedAtEpochMs,
                        pendingApprovalStepIndex = item.pendingApprovalStepIndex,
                    )
                }
            } else if (!fallbackCascadeId.isNullOrBlank()) {
                dismissedByCascade[fallbackCascadeId] = DismissedQueueSignature(
                    cascadeId = fallbackCascadeId,
                    group = LiveQueueGroup.UNREAD,
                    updatedAtEpochMs = Long.MAX_VALUE,
                    pendingApprovalStepIndex = null,
                )
            }
        }
    }

    /**
     * Returns `true` if the card should stay dismissed for [state].
     * Automatically clears the dismissal record and returns `false` as soon as something NEW
     * needs you or finishes (new conversation, new approval step, running -> waiting/unread/failed,
     * or a newer reply timestamp).
     */
    fun isSuppressed(state: LiveQueueState): Boolean = synchronized(lock) {
        if (dismissedByCascade.isEmpty()) return false
        if (state.isEmpty) return true

        val hasSomethingNew = state.items.any { item ->
            val prior = dismissedByCascade[item.cascadeId] ?: return@any true
            when {
                item.group == LiveQueueGroup.NEEDS_YOU ->
                    prior.group != LiveQueueGroup.NEEDS_YOU ||
                        item.pendingApprovalStepIndex != prior.pendingApprovalStepIndex
                item.group == LiveQueueGroup.FAILED || item.group == LiveQueueGroup.UNREAD ->
                    (prior.group != item.group) ||
                        (prior.updatedAtEpochMs != Long.MAX_VALUE && item.updatedAtEpochMs > prior.updatedAtEpochMs)
                else -> false
            }
        }

        if (hasSomethingNew) {
            dismissedByCascade.clear()
            false
        } else {
            true
        }
    }

    fun clear() {
        synchronized(lock) {
            dismissedByCascade.clear()
        }
    }
}

sealed class LiveQueueMarkReadOutcome {
    data class Ignored(val reason: LiveActionRejectionReason) : LiveQueueMarkReadOutcome()
    data class Applied(
        val readItem: LiveQueueItem,
        val remainingState: LiveQueueState,
        val justReadSnapshot: LiveProgressSnapshot,
        val nextSnapshot: LiveProgressSnapshot?,
        val followUpDelayMs: Long,
        val shouldCancelAfterDelay: Boolean,
        val remainingHasActiveWork: Boolean,
    ) : LiveQueueMarkReadOutcome()
}

sealed class LiveQueueTargetedActionOutcome {
    data class Ignored(val reason: LiveActionRejectionReason) : LiveQueueTargetedActionOutcome()
    data class Accepted(
        val remainingState: LiveQueueState,
        val nextSnapshot: LiveProgressSnapshot?,
        val remainingHasActiveWork: Boolean,
    ) : LiveQueueTargetedActionOutcome()
}

/**
 * Pure-Kotlin Live Queue mapper & lifecycle policy shared by `AgentProgressForegroundService`,
 * `LiveProgressActionReceiver`, `AndroidNotificationDispatcher`, and `MainActivity`.
 * Keeping all transition rules here makes every Android Live Queue behavior 100% JVM unit-testable.
 */
object AndroidLiveQueuePolicy {
    const val MARK_READ_NEXT_CARD_DELAY_MS: Long = 400L
    const val MARK_READ_LAST_ITEM_CANCEL_DELAY_MS: Long = 1_000L

    fun LiveQueueGroup.toLiveProgressPhase(): LiveProgressPhase = when (this) {
        LiveQueueGroup.NEEDS_YOU -> LiveProgressPhase.WAITING_APPROVAL
        LiveQueueGroup.RUNNING -> LiveProgressPhase.RUNNING
        LiveQueueGroup.FAILED -> LiveProgressPhase.FAILED
        LiveQueueGroup.UNREAD -> LiveProgressPhase.UNREAD
    }

    fun hasActiveWork(state: LiveQueueState): Boolean =
        state.items.any { it.group == LiveQueueGroup.NEEDS_YOU || it.group == LiveQueueGroup.RUNNING }

    fun toLiveProgressSnapshot(
        state: LiveQueueState,
        nowEpochMs: Long,
    ): LiveProgressSnapshot? {
        val focus = state.focus ?: return null
        val front = state.front ?: focus
        val focusIndex = state.focusIndex ?: 0
        val waitingCount = state.items.count { it.group == LiveQueueGroup.NEEDS_YOU }
        val runningCount = state.items.count { it.group == LiveQueueGroup.RUNNING }
        val unreadCount = state.items.count { it.group == LiveQueueGroup.UNREAD || it.group == LiveQueueGroup.FAILED }
        val focusPhase = focus.group.toLiveProgressPhase()
        val frontPhase = front.group.toLiveProgressPhase()
        val isFinishedFocus = focus.group == LiveQueueGroup.UNREAD || focus.group == LiveQueueGroup.FAILED

        return LiveProgressSnapshot(
            cascadeId = focus.cascadeId,
            cascadeTitle = focus.title,
            hostName = focus.hostName,
            workspaceName = focus.workspaceName,
            branchName = focus.branchName,
            phase = focusPhase,
            currentStepIndex = focus.currentStepIndex,
            totalSteps = focus.totalSteps,
            activeToolAction = focus.activeToolAction,
            pendingApprovalCommand = focus.pendingApprovalCommand,
            runningTaskCount = runningCount,
            waitingTaskCount = waitingCount,
            completedTaskCount = 0,
            isStale = false,
            lastUpdatedAtEpochMs = nowEpochMs,
            focusIndex = focusIndex,
            queueCount = state.size.coerceAtLeast(1),
            unreadCount = unreadCount,
            finishedAtEpochMs = if (isFinishedFocus) focus.updatedAtEpochMs else 0L,
            isJustRead = false,
            shownAtEpochMs = state.shownAtEpochMs.takeIf { it > 0L } ?: nowEpochMs,
            frontCascadeId = front.cascadeId,
            frontPhase = frontPhase,
            frontCurrentStepIndex = front.currentStepIndex,
            frontTotalSteps = front.totalSteps,
            frontWaitingTaskCount = waitingCount,
            frontRunningTaskCount = runningCount,
            pendingApprovalStepIndex = focus.pendingApprovalStepIndex,
            pendingApprovalRequestId = focus.pendingApprovalRequestId,
        )
    }

    /**
     * Snapshot shown immediately when tapping `Next` while the card was Not live: shows the next card
     * from disk, keeps [syncedAtEpochMs] in the header, and marks active cards `Syncing` without
     * Deny/Allow/Stop buttons until the first live answer arrives. Unread/Failed cards stay as always.
     */
    fun toSyncingSnapshot(
        state: LiveQueueState,
        syncedAtEpochMs: Long,
        nowEpochMs: Long,
    ): LiveProgressSnapshot? {
        val base = toLiveProgressSnapshot(state = state, nowEpochMs = nowEpochMs) ?: return null
        return base.copy(
            isStale = false,
            lastUpdatedAtEpochMs = syncedAtEpochMs.takeIf { it > 0L } ?: base.lastUpdatedAtEpochMs,
            processingAction = LiveQueueActionKind.NEXT,
        )
    }

    /**
     * Snapshot shown when flipping offline or when no answer arrives within `UeSpec.Wait.WAY_OUT` (10 s):
     * stays `Not live` with [syncedAtEpochMs] preserved, no chip, no progress bar, and `Next` only.
     */
    fun toStaleSnapshot(
        state: LiveQueueState,
        syncedAtEpochMs: Long,
        nowEpochMs: Long,
    ): LiveProgressSnapshot? {
        val base = toLiveProgressSnapshot(state = state, nowEpochMs = nowEpochMs) ?: return null
        return base.copy(
            isStale = true,
            lastUpdatedAtEpochMs = syncedAtEpochMs.takeIf { it > 0L } ?: base.lastUpdatedAtEpochMs,
            processingAction = null,
        )
    }

    fun buildJustReadSnapshot(
        readItem: LiveQueueItem,
        remainingState: LiveQueueState,
        nowEpochMs: Long,
    ): LiveProgressSnapshot {
        val waitingCount = remainingState.items.count { it.group == LiveQueueGroup.NEEDS_YOU }
        val runningCount = remainingState.items.count { it.group == LiveQueueGroup.RUNNING }
        val unreadCount = remainingState.items.count {
            it.group == LiveQueueGroup.UNREAD || it.group == LiveQueueGroup.FAILED
        }
        val front = remainingState.front
        return LiveProgressSnapshot(
            cascadeId = readItem.cascadeId,
            cascadeTitle = readItem.title,
            hostName = readItem.hostName,
            workspaceName = readItem.workspaceName,
            branchName = readItem.branchName,
            phase = LiveProgressPhase.COMPLETED,
            currentStepIndex = readItem.currentStepIndex,
            totalSteps = readItem.totalSteps,
            activeToolAction = "",
            runningTaskCount = runningCount,
            waitingTaskCount = waitingCount,
            completedTaskCount = 0,
            isStale = false,
            lastUpdatedAtEpochMs = nowEpochMs,
            focusIndex = 0,
            queueCount = remainingState.size.coerceAtLeast(1),
            unreadCount = unreadCount,
            finishedAtEpochMs = readItem.updatedAtEpochMs,
            isJustRead = true,
            shownAtEpochMs = nowEpochMs,
            frontCascadeId = front?.cascadeId,
            frontPhase = front?.group?.toLiveProgressPhase(),
            frontCurrentStepIndex = front?.currentStepIndex ?: 0,
            frontTotalSteps = front?.totalSteps ?: 0,
            frontWaitingTaskCount = waitingCount,
            frontRunningTaskCount = runningCount,
            pendingApprovalStepIndex = null,
        )
    }

    /**
     * Returns `true` when at least one conversation newly transitioned into a finished (`UNREAD` /
     * `FAILED`) or `NEEDS_YOU` state compared to [previousItems], warranting a single alert chime
     * (`setOnlyAlertOnce(false)`) on the queue card itself.
     */
    fun hasNewlyFinishedOrWaitingTransition(
        previousItems: List<LiveQueueItem>,
        nextItems: List<LiveQueueItem>,
    ): Boolean {
        if (nextItems.isEmpty()) return false
        val previousById = previousItems.associateBy { it.cascadeId }
        return nextItems.any { next ->
            val prev = previousById[next.cascadeId]
            when (next.group) {
                LiveQueueGroup.UNREAD, LiveQueueGroup.FAILED ->
                    prev != null && (prev.group == LiveQueueGroup.RUNNING || prev.group == LiveQueueGroup.NEEDS_YOU)
                LiveQueueGroup.NEEDS_YOU ->
                    prev == null ||
                        prev.group != LiveQueueGroup.NEEDS_YOU ||
                        next.pendingApprovalStepIndex != prev.pendingApprovalStepIndex
                LiveQueueGroup.RUNNING -> false
            }
        }
    }

    /**
     * Decides how Android should present [state] given whether the foreground service is currently
     * running and whether the user previously swiped the card away.
     */
    fun decidePresentation(
        state: LiveQueueState,
        wasForegroundServiceActive: Boolean,
        isDismissed: Boolean,
        previousItems: List<LiveQueueItem>,
        nowEpochMs: Long,
    ): LiveQueuePresentationDecision {
        if (state.isEmpty || isDismissed) {
            return LiveQueuePresentationDecision(
                mode = LiveQueuePresentationMode.CANCEL_AND_STOP,
                snapshot = null,
                shouldAlertSound = false,
                shouldKeepBackgroundSync = false,
            )
        }

        val snapshot = toLiveProgressSnapshot(state = state, nowEpochMs = nowEpochMs)
            ?: return LiveQueuePresentationDecision(
                mode = LiveQueuePresentationMode.CANCEL_AND_STOP,
                snapshot = null,
                shouldAlertSound = false,
                shouldKeepBackgroundSync = false,
            )

        val active = hasActiveWork(state)
        val shouldAlert = hasNewlyFinishedOrWaitingTransition(
            previousItems = previousItems,
            nextItems = state.items,
        )

        return when {
            active -> LiveQueuePresentationDecision(
                mode = LiveQueuePresentationMode.START_OR_UPDATE_FOREGROUND,
                snapshot = snapshot,
                shouldAlertSound = shouldAlert,
                shouldKeepBackgroundSync = true,
            )
            wasForegroundServiceActive -> LiveQueuePresentationDecision(
                mode = LiveQueuePresentationMode.DEMOTE_TO_NORMAL_NOTIFICATION,
                snapshot = snapshot,
                shouldAlertSound = shouldAlert,
                shouldKeepBackgroundSync = false,
            )
            else -> LiveQueuePresentationDecision(
                mode = LiveQueuePresentationMode.POST_NORMAL_NOTIFICATION,
                snapshot = snapshot,
                shouldAlertSound = shouldAlert,
                shouldKeepBackgroundSync = false,
            )
        }
    }

    /**
     * Suppresses duplicate `"Agent finished working"` status alerts from `AndroidNotificationDispatcher`
     * while the background Live Queue card is active so one conversation produces one notification.
     */
    fun shouldSuppressDuplicateStatusAlert(
        event: ConversationNotificationEvent,
        isAppInForeground: Boolean,
        isQueueCardActive: Boolean,
        queueState: LiveQueueState?,
    ): Boolean {
        if (isAppInForeground || !isQueueCardActive) return false
        val isFinishNotification = !event.isApproval &&
            (event.newStatus == CortexStepStatus.DONE ||
                event.newStatus == CortexStepStatus.UNSPECIFIED ||
                event.newStatus == CortexStepStatus.ERROR)
        if (!isFinishNotification) return false
        val inQueue = queueState?.items?.any { it.cascadeId == event.cascadeId } == true
        return inQueue || (queueState != null && !queueState.isEmpty && queueState.size < LiveQueue.MAX_ITEMS)
    }

    fun evaluateMarkRead(
        state: LiveQueueState,
        cascadeId: String,
        shownAtEpochMs: Long,
        nowEpochMs: Long,
    ): LiveQueueMarkReadOutcome {
        val currentItem = state.items.firstOrNull { it.cascadeId == cascadeId }
        val guard = LiveActionGuard.evaluate(
            action = LiveQueueAction(
                kind = LiveQueueActionKind.MARK_READ,
                cascadeId = cascadeId,
                stepIndex = null,
                shownAtEpochMs = shownAtEpochMs,
            ),
            currentItem = currentItem,
            nowEpochMs = nowEpochMs,
        )
        if (guard is LiveActionGuardResult.Rejected) {
            return LiveQueueMarkReadOutcome.Ignored(guard.reason)
        }

        val readItem = currentItem ?: LiveQueueItem(
            cascadeId = cascadeId,
            group = LiveQueueGroup.UNREAD,
            updatedAtEpochMs = nowEpochMs,
            isUnread = true,
        )
        val remainingItems = state.items.filterNot { it.cascadeId == cascadeId }
        val remainingState = LiveQueue.updateFromItems(
            previous = state,
            candidateItems = remainingItems,
            nowEpochMs = nowEpochMs,
        )
        val justReadSnapshot = buildJustReadSnapshot(
            readItem = readItem,
            remainingState = remainingState,
            nowEpochMs = nowEpochMs,
        )
        val isLastItem = remainingState.isEmpty
        return LiveQueueMarkReadOutcome.Applied(
            readItem = readItem,
            remainingState = remainingState,
            justReadSnapshot = justReadSnapshot,
            nextSnapshot = if (isLastItem) null else toLiveProgressSnapshot(remainingState, nowEpochMs),
            followUpDelayMs = if (isLastItem) MARK_READ_LAST_ITEM_CANCEL_DELAY_MS else MARK_READ_NEXT_CARD_DELAY_MS,
            shouldCancelAfterDelay = isLastItem,
            remainingHasActiveWork = hasActiveWork(remainingState),
        )
    }

    fun evaluateDeny(
        state: LiveQueueState,
        cascadeId: String,
        stepIndex: Int,
        shownAtEpochMs: Long,
        nowEpochMs: Long,
    ): LiveQueueTargetedActionOutcome {
        val currentItem = state.items.firstOrNull { it.cascadeId == cascadeId }
        val guard = LiveActionGuard.evaluate(
            action = LiveQueueAction(
                kind = LiveQueueActionKind.DENY,
                cascadeId = cascadeId,
                stepIndex = stepIndex.takeIf { it >= 0 },
                shownAtEpochMs = shownAtEpochMs,
            ),
            currentItem = currentItem,
            nowEpochMs = nowEpochMs,
        )
        if (guard is LiveActionGuardResult.Rejected) {
            return LiveQueueTargetedActionOutcome.Ignored(guard.reason)
        }
        return buildPostRemovalOutcome(state = state, removedCascadeId = cascadeId, nowEpochMs = nowEpochMs)
    }

    fun evaluateStop(
        state: LiveQueueState,
        cascadeId: String,
        shownAtEpochMs: Long,
        nowEpochMs: Long,
    ): LiveQueueTargetedActionOutcome {
        val currentItem = state.items.firstOrNull { it.cascadeId == cascadeId }
        val guard = LiveActionGuard.evaluate(
            action = LiveQueueAction(
                kind = LiveQueueActionKind.STOP,
                cascadeId = cascadeId,
                stepIndex = null,
                shownAtEpochMs = shownAtEpochMs,
            ),
            currentItem = currentItem,
            nowEpochMs = nowEpochMs,
        )
        if (guard is LiveActionGuardResult.Rejected) {
            return LiveQueueTargetedActionOutcome.Ignored(guard.reason)
        }
        return buildPostRemovalOutcome(state = state, removedCascadeId = cascadeId, nowEpochMs = nowEpochMs)
    }

    /**
     * The queue after the computer confirmed [tap]. [state] is the queue as it is now, not as it was at the tap:
     * requests that arrived in between stay, also in the same conversation, and so does one that already moved on.
     */
    fun afterConfirmedDecision(
        state: LiveQueueState,
        tap: LiveQueueTap,
        nowEpochMs: Long,
    ): LiveQueueTargetedActionOutcome.Accepted {
        val answeredGroup = if (tap.kind == LiveQueueActionKind.STOP) LiveQueueGroup.RUNNING else LiveQueueGroup.NEEDS_YOU
        val isStillListed = state.items.any {
            it.cascadeId == tap.cascadeId && it.group == answeredGroup &&
                !tap.isAboutAnotherRequestThan(it.pendingApprovalRequestId, it.pendingApprovalStepIndex)
        }
        return buildPostRemovalOutcome(
            state = state,
            removedCascadeId = tap.cascadeId.takeIf { isStillListed },
            nowEpochMs = nowEpochMs,
        )
    }

    private fun buildPostRemovalOutcome(
        state: LiveQueueState,
        removedCascadeId: String?,
        nowEpochMs: Long,
    ): LiveQueueTargetedActionOutcome.Accepted {
        val remainingItems = state.items.filterNot { it.cascadeId == removedCascadeId }
        val remainingState = LiveQueue.updateFromItems(
            previous = state,
            candidateItems = remainingItems,
            nowEpochMs = nowEpochMs,
        )
        return LiveQueueTargetedActionOutcome.Accepted(
            remainingState = remainingState,
            nextSnapshot = toLiveProgressSnapshot(remainingState, nowEpochMs),
            remainingHasActiveWork = hasActiveWork(remainingState),
        )
    }
}
