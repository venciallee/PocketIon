package dev.antigravity.shared.model

import kotlinx.serialization.Serializable

/**
 * Platform-neutral live task execution phase shared by iOS `ActivityKit` Live Activities
 * and Android 16 `NotificationCompat.ProgressStyle` promoted Live Updates (`UE13`).
 */
@Serializable(with = LiveProgressPhaseSerializer::class)
public enum class LiveProgressPhase {
    RUNNING,
    WAITING_APPROVAL,
    COMPLETED,
    UNREAD,
    FAILED,
}

public object LiveProgressPhaseSerializer : ResilientEnumSerializer<LiveProgressPhase>(
    serialName = "dev.antigravity.shared.model.LiveProgressPhase",
    entriesProvider = { LiveProgressPhase.entries },
    fallbackProvider = { LiveProgressPhase.RUNNING },
)

/**
 * Compact per-agent row shown inside expanded multi-agent Live Update / Lock Screen cards.
 */
@Serializable
public data class LiveProgressAgentSummary(
    public val id: String,
    public val title: String,
    public val subtitle: String,
    public val phase: LiveProgressPhase,
    public val trailingLabel: String,
)

/**
 * Platform-neutral snapshot driving both iOS Live Activities and Android 16 promoted Live Updates (`UE13`).
 */
@Serializable
public data class LiveProgressSnapshot(
    public val cascadeId: String,
    public val cascadeTitle: String,
    public val hostName: String,
    public val workspaceName: String,
    public val branchName: String,
    public val phase: LiveProgressPhase,
    public val currentStepIndex: Int,
    public val totalSteps: Int,
    public val activeToolAction: String,
    public val pendingApprovalCommand: String? = null,
    public val elapsedSeconds: Int = 0,
    public val additions: Int = 0,
    public val deletions: Int = 0,
    public val multiAgentItems: List<LiveProgressAgentSummary> = emptyList(),
    public val runningTaskCount: Int = 0,
    public val waitingTaskCount: Int = 0,
    public val completedTaskCount: Int = 0,
    public val startedAtEpochMs: Long = 0L,
    public val isStale: Boolean = false,
    public val lastUpdatedAtEpochMs: Long = 0L,
    public val actionFeedback: String? = null,
    public val focusIndex: Int = 0,
    public val queueCount: Int = 1,
    public val unreadCount: Int = 0,
    public val finishedAtEpochMs: Long = 0L,
    public val isJustRead: Boolean = false,
    public val shownAtEpochMs: Long = 0L,
    public val frontCascadeId: String? = null,
    public val frontPhase: LiveProgressPhase? = null,
    public val frontCurrentStepIndex: Int = 0,
    public val frontTotalSteps: Int = 0,
    public val frontWaitingTaskCount: Int = 0,
    public val frontRunningTaskCount: Int = 0,
    public val pendingApprovalStepIndex: Int? = null,
    /** Names the request shown here, for a Deny action to send back. Null when it is unknown. */
    public val pendingApprovalRequestId: String? = null,
    /** The answer that is on its way to the computer. Set from the tap until the computer has replied. */
    public val processingAction: LiveQueueActionKind? = null,
    /** The last answer, when it did not get through. */
    public val failedAction: LiveQueueActionKind? = null,
) {
    /**
     * Returns true when this active snapshot has explicitly been flagged stale or has exceeded
     * [maxAgeMs] since [lastUpdatedAtEpochMs] without a fresh sync update. Settled snapshots
     * (`COMPLETED`, `UNREAD`, `FAILED`, and `isJustRead`) never transition to stale.
     */
    public fun isStaleAt(
        nowEpochMs: Long,
        maxAgeMs: Long = DEFAULT_STALE_TIMEOUT_MS,
    ): Boolean {
        if (isJustRead ||
            phase == LiveProgressPhase.COMPLETED ||
            phase == LiveProgressPhase.UNREAD ||
            phase == LiveProgressPhase.FAILED
        ) {
            return false
        }
        if (isStale) return true
        if (lastUpdatedAtEpochMs <= 0L || maxAgeMs <= 0L) return false
        return (nowEpochMs - lastUpdatedAtEpochMs) >= maxAgeMs
    }

    public companion object {
        /** Default 5-minute freshness window before local background live progress pauses its timer. */
        public const val DEFAULT_STALE_TIMEOUT_MS: Long = 300_000L
    }
}
