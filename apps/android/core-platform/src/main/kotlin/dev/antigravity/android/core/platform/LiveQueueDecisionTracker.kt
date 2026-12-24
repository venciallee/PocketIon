package dev.antigravity.android.core.platform

import dev.antigravity.shared.domain.ApprovalRequestReference
import dev.antigravity.shared.model.LiveProgressPhase
import dev.antigravity.shared.model.LiveProgressSnapshot
import dev.antigravity.shared.model.LiveQueueActionKind

/** One tap on Deny or Stop, and the request that was on the card at that moment. */
data class LiveQueueTap(
    val cascadeId: String,
    val kind: LiveQueueActionKind,
    val stepIndex: Int? = null,
    val requestId: String? = null,
) {
    /** Whether it is certain that what is shown now is not what was tapped. */
    fun isAboutAnotherRequestThan(shownRequestId: String?, shownStepIndex: Int?): Boolean {
        if (requestId != null && shownRequestId != null) {
            return !ApprovalRequestReference.nameSameRequest(requestId, shownRequestId)
        }
        return stepIndex != null && shownStepIndex != null && stepIndex != shownStepIndex
    }
}

/**
 * Remembers a tap on Deny or Stop until the computer has answered, and for a minute after it failed.
 *
 * The card is rebuilt whenever the list changes, also while the answer is on its way. Every rebuild goes
 * through [applyTo], so that it cannot bring the buttons back or wipe the text that says the tap failed.
 */
class LiveQueueDecisionTracker {
    private data class Decision(
        val tap: LiveQueueTap,
        /** Null while the answer is on its way. */
        val failedAtEpochMs: Long? = null,
    )

    private val lock = Any()

    /** The last tap of each conversation. */
    private val decisions = mutableMapOf<String, Decision>()

    /** Whether an earlier tap on the same request is still on its way. */
    fun isSending(tap: LiveQueueTap): Boolean = synchronized(lock) {
        val earlier = decisions[tap.cascadeId]?.takeIf { it.failedAtEpochMs == null }
        earlier != null && !earlier.tap.isAboutAnotherRequestThan(tap.requestId, tap.stepIndex)
    }

    /** Returns `false` when the tap has to be ignored, because the same request is already being answered. */
    fun begin(tap: LiveQueueTap): Boolean = synchronized(lock) {
        if (isSending(tap)) return false
        decisions[tap.cascadeId] = Decision(tap)
        true
    }

    fun fail(tap: LiveQueueTap, nowEpochMs: Long) {
        synchronized(lock) {
            if (isLatest(tap)) decisions[tap.cascadeId] = Decision(tap, failedAtEpochMs = nowEpochMs)
        }
    }

    fun clear(tap: LiveQueueTap) {
        synchronized(lock) {
            if (isLatest(tap)) decisions.remove(tap.cascadeId)
        }
    }

    /** False once a newer request of the same conversation was answered: that tap keeps its place. */
    private fun isLatest(tap: LiveQueueTap): Boolean = decisions[tap.cascadeId]?.tap == tap

    /** The card with its decision on it. A card that shows something else by now comes back unchanged. */
    fun applyTo(snapshot: LiveProgressSnapshot, nowEpochMs: Long): LiveProgressSnapshot {
        val (tap, failedAt) = synchronized(lock) { decisions[snapshot.cascadeId] } ?: return snapshot
        if (tap.isAboutAnotherRequestThan(snapshot.pendingApprovalRequestId, snapshot.pendingApprovalStepIndex)) {
            return snapshot
        }
        // A refresh can say "running" while the reply is still on its way, so the phase does not matter here.
        if (failedAt == null) return snapshot.copy(processingAction = tap.kind)
        val openPhase = if (tap.kind == LiveQueueActionKind.STOP) {
            LiveProgressPhase.RUNNING
        } else {
            LiveProgressPhase.WAITING_APPROVAL
        }
        val isStillOpen = snapshot.phase == openPhase && nowEpochMs - failedAt < FAILURE_VISIBLE_MS
        return if (isStillOpen) snapshot.copy(failedAction = tap.kind) else snapshot
    }

    companion object {
        /** How long the failure text stays before the plain card comes back. */
        const val FAILURE_VISIBLE_MS: Long = 60_000L
    }
}
