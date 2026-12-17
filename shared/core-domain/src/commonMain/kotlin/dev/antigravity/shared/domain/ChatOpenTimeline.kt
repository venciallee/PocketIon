package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeTimelineCompleteness
import dev.antigravity.shared.protocol.OperationDiagnosticTrace
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * Anonymized structured timing snapshot for a single chat-open lifecycle tracked by [ChatOpenTimeline].
 *
 * Separates first displayed row (which may be a process-group header) from readable body text,
 * latest agent reply, and remote caught-up confirmation. Unobserved milestones on leave/switch
 * remain `null` and are listed in [unobservedMilestones] rather than being fabricated as `0ms`.
 */
public data class ChatOpenTimelineSnapshot(
    public val conversationTag: String,
    public val selectAgoMs: Long,
    public val stagesMs: Map<String, Long>,
    public val firstRowVisibleMs: Long?,
    public val firstReadableBodyVisibleMs: Long?,
    public val latestReplyVisibleMs: Long?,
    public val remoteConfirmedCaughtUpMs: Long?,
    public val terminalOutcomeVisibleMs: Long? = null,
    public val processOnlyDurationMs: Long? = null,
    public val unobservedMilestones: Set<String> = emptySet(),
    public val wasLeftBeforeCompletion: Boolean = false,
)

/**
 * Tracks anonymized chat-open lifecycle timings for the most recently selected conversations.
 *
 * Only the newest open accepts live milestones, so late work for other conversations cannot
 * pollute it. Unlike the legacy first-row-only cutoff, recording continues past `visible` /
 * `firstRowVisible` until `latestReplyVisible` (or `terminalOutcomeVisible`) + `remoteConfirmedCaughtUp`,
 * or until the user leaves or switches conversations (`leave` / next `select`).
 */
public class ChatOpenTimeline(private val clock: TimeSource = TimeSource.Monotonic) {
    private data class Open(
        val tag: String,
        val start: TimeMark,
        val stages: Map<String, Long> = emptyMap(),
        val closed: Boolean = false,
        val switchedAwayAtMs: Long? = null,
    )

    private val recent = MutableStateFlow(emptyList<Open>())

    public fun mark(cascadeId: String, stage: String) {
        if (stage !in allowed) return
        val tag = OperationDiagnosticTrace.anonymizeTag("c", cascadeId) ?: return
        if (stage == "select") {
            val nowMark = clock.markNow()
            recent.update { entries ->
                val sealed = if (entries.isNotEmpty()) {
                    val prev = entries.last()
                    if (!prev.closed && prev.switchedAwayAtMs == null) {
                        val elapsed = prev.start.elapsedNow().inWholeMilliseconds
                        entries.dropLast(1) + prev.copy(closed = true, switchedAwayAtMs = elapsed)
                    } else {
                        entries
                    }
                } else {
                    entries
                }
                val open = Open(tag, nowMark)
                (sealed + open).takeLast(4)
            }
            return
        }
        recent.update { entries ->
            val open = entries.lastOrNull() ?: return@update entries
            if (open.tag != tag || open.closed || stage in open.stages) return@update entries
            val elapsed = open.start.elapsedNow().inWholeMilliseconds
            val nextStages = open.stages + (stage to elapsed)
            val reachedReplyOrTerminal = STAGE_LATEST_REPLY_VISIBLE in nextStages ||
                STAGE_TERMINAL_OUTCOME_VISIBLE in nextStages
            val shouldClose = stage == STAGE_LEAVE ||
                (reachedReplyOrTerminal && STAGE_REMOTE_CONFIRMED_CAUGHT_UP in nextStages)
            entries.dropLast(1) + open.copy(
                stages = nextStages,
                closed = shouldClose,
            )
        }
    }

    /** Records separated completeness milestones derived from [CascadeTimelineCompleteness]. */
    public fun markCompleteness(cascadeId: String, completeness: CascadeTimelineCompleteness) {
        if (completeness.hasAnyDisplayRow) {
            mark(cascadeId, STAGE_FIRST_ROW_VISIBLE)
        }
        if (completeness.hasReadableBody) {
            mark(cascadeId, STAGE_FIRST_READABLE_BODY_VISIBLE)
        }
        if (completeness.hasCurrentTurnAgentReply) {
            mark(cascadeId, STAGE_LATEST_REPLY_VISIBLE)
        }
        if (completeness.hasTerminalOutcome) {
            mark(cascadeId, STAGE_TERMINAL_OUTCOME_VISIBLE)
        }
        if (completeness.isRemoteCaughtUp) {
            mark(cascadeId, STAGE_REMOTE_CONFIRMED_CAUGHT_UP)
        }
    }

    /** Explicitly seals the active open entry when the user leaves the chat screen. */
    public fun markLeave(cascadeId: String) {
        mark(cascadeId, STAGE_LEAVE)
    }

    public fun snapshots(): List<ChatOpenTimelineSnapshot> = recent.value.asReversed().map { open ->
        val age = open.start.elapsedNow().inWholeMilliseconds
        val firstRow = open.stages[STAGE_FIRST_ROW_VISIBLE] ?: open.stages[STAGE_VISIBLE]
        val firstBody = open.stages[STAGE_FIRST_READABLE_BODY_VISIBLE]
        val latestReply = open.stages[STAGE_LATEST_REPLY_VISIBLE]
        val caughtUp = open.stages[STAGE_REMOTE_CONFIRMED_CAUGHT_UP]
        val terminal = open.stages[STAGE_TERMINAL_OUTCOME_VISIBLE]
        val leaveAt = open.stages[STAGE_LEAVE] ?: open.switchedAwayAtMs
        val bodyOrReply = listOfNotNull(firstBody, latestReply, terminal).minOrNull()
        val processOnlyDuration = when {
            firstRow == null -> null
            bodyOrReply != null -> (bodyOrReply - firstRow).coerceAtLeast(0L)
            leaveAt != null -> (leaveAt - firstRow).coerceAtLeast(0L)
            else -> null
        }
        val wasLeft = leaveAt != null && (latestReply == null && terminal == null)
        val unobserved = if (leaveAt != null) {
            buildSet {
                if (firstRow == null) add(STAGE_FIRST_ROW_VISIBLE)
                if (firstBody == null) add(STAGE_FIRST_READABLE_BODY_VISIBLE)
                if (latestReply == null) add(STAGE_LATEST_REPLY_VISIBLE)
                if (caughtUp == null) add(STAGE_REMOTE_CONFIRMED_CAUGHT_UP)
            }
        } else {
            emptySet()
        }
        ChatOpenTimelineSnapshot(
            conversationTag = open.tag,
            selectAgoMs = age,
            stagesMs = open.stages,
            firstRowVisibleMs = firstRow,
            firstReadableBodyVisibleMs = firstBody,
            latestReplyVisibleMs = latestReply,
            remoteConfirmedCaughtUpMs = caughtUp,
            terminalOutcomeVisibleMs = terminal,
            processOnlyDurationMs = processOnlyDuration,
            unobservedMilestones = unobserved,
            wasLeftBeforeCompletion = wasLeft,
        )
    }

    public fun report(): String = snapshots().joinToString("\n") { snap ->
        val stages = snap.stagesMs.entries.joinToString(" ") { (key, value) -> "$key@$value" }
        val hasExtendedMilestones = snap.stagesMs.keys.any { it in extendedStages } || snap.wasLeftBeforeCompletion
        val suffix = if (hasExtendedMilestones) {
            buildString {
                snap.processOnlyDurationMs?.let { append(" processOnly=${it}ms") }
                if (snap.unobservedMilestones.isNotEmpty()) {
                    append(" unobserved=${snap.unobservedMilestones.joinToString(",")}")
                }
            }
        } else {
            ""
        }
        "Chat open ${snap.conversationTag} selectAgo=${snap.selectAgoMs}ms (+ms): $stages$suffix"
    }

    public companion object {
        public const val STAGE_VISIBLE: String = "visible"
        public const val STAGE_FIRST_ROW_VISIBLE: String = "firstRowVisible"
        public const val STAGE_FIRST_READABLE_BODY_VISIBLE: String = "firstReadableBodyVisible"
        public const val STAGE_LATEST_REPLY_VISIBLE: String = "latestReplyVisible"
        public const val STAGE_REMOTE_CONFIRMED_CAUGHT_UP: String = "remoteConfirmedCaughtUp"
        public const val STAGE_TERMINAL_OUTCOME_VISIBLE: String = "terminalOutcomeVisible"
        public const val STAGE_LEAVE: String = "leave"

        private val extendedStages = setOf(
            STAGE_FIRST_ROW_VISIBLE,
            STAGE_FIRST_READABLE_BODY_VISIBLE,
            STAGE_LATEST_REPLY_VISIBLE,
            STAGE_REMOTE_CONFIRMED_CAUGHT_UP,
            STAGE_TERMINAL_OUTCOME_VISIBLE,
            STAGE_LEAVE,
        )

        private val allowed = setOf(
            "select", "disk", "diskHit", "diskMiss", "preloadWait", "preloadHit",
            "preloadEmpty", "sync", "partial", "merged", "bridgeReturn", STAGE_VISIBLE,
            STAGE_FIRST_ROW_VISIBLE, STAGE_FIRST_READABLE_BODY_VISIBLE,
            STAGE_LATEST_REPLY_VISIBLE, STAGE_REMOTE_CONFIRMED_CAUGHT_UP,
            STAGE_TERMINAL_OUTCOME_VISIBLE, STAGE_LEAVE,
        )
    }
}
