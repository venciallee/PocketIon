package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeTimelineCompleteness
import dev.antigravity.shared.protocol.ActivitySilenceProfile
import dev.antigravity.shared.protocol.OperationDeadlineBudget
import dev.antigravity.shared.protocol.OperationDiagnosticTrace
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** One deadline for the reads racing to fill an empty chat. A new visit or explicit retry owns a new one. */
internal class FirstPageDeadline {
    private data class Entry(
        val selection: Long,
        val host: String?,
        val generation: Long,
        val budget: OperationDeadlineBudget,
    )

    private val current = MutableStateFlow<Entry?>(null)

    fun acquire(
        selection: Long,
        host: String?,
        generation: Long,
        retry: Boolean,
        create: () -> OperationDeadlineBudget,
    ): OperationDeadlineBudget {
        while (true) {
            val old = current.value
            if (old != null) {
                if (old.selection > selection || old.generation > generation) return create()
                if (!retry && old.selection == selection && old.host == host && old.generation == generation) {
                    // Once the initial wait is over, a later watchdog cycle can recover a quiet
                    // chat even if no stream frame arrived and the user never tapped Retry.
                    val watchdogMs = ActivitySilenceProfile.ACTIVE_RUNNING_OR_WAITING.ceilingSec * 1_000L
                    if (!old.budget.isExhausted() || old.budget.elapsedMs() < watchdogMs) return old.budget
                }
            }
            val next = Entry(selection, host, generation, create())
            if (current.compareAndSet(old, next)) return next.budget
        }
    }

    fun complete(budget: OperationDeadlineBudget) {
        val old = current.value ?: return
        if (old.budget === budget) current.compareAndSet(old, null)
    }
}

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
 * pollute it. Recording continues past `visible` / `firstRowVisible` until `latestReplyVisible`
 * (or `terminalOutcomeVisible`) + `remoteConfirmedCaughtUp`, or until the user leaves or switches
 * conversations (`leave` / next `select`), while preserving `#575` open correlation (`openId`,
 * `selectionGeneration`, `source`, `sharedTaskId`).
 */
public class ChatOpenTimeline(private val clock: TimeSource = TimeSource.Monotonic) {
    internal data class OpenContext(
        val openId: String,
        val selectionGeneration: Long,
        val conversationTag: String,
    )

    private data class Open(
        val openId: String,
        val selectionGeneration: Long,
        val tag: String,
        val start: TimeMark,
        val source: String? = null,
        val sharedTaskId: Long? = null,
        val stages: Map<String, Long> = emptyMap(),
        val closed: Boolean = false,
        val switchedAwayAtMs: Long? = null,
    )

    private data class TimelineState(
        val nextSeq: Long = 1L,
        val recent: List<Open> = emptyList(),
    )

    private val state = MutableStateFlow(TimelineState())

    public fun mark(
        cascadeId: String,
        stage: String,
        source: String? = null,
        sharedTaskId: Long? = null,
    ) {
        if (stage !in allowed) return
        val tag = OperationDiagnosticTrace.anonymizeTag("c", cascadeId) ?: return
        if (stage == "select") {
            val nowMark = clock.markNow()
            state.update { prev ->
                val entries = prev.recent
                val sealed = if (entries.isNotEmpty()) {
                    val last = entries.last()
                    if (!last.closed && last.switchedAwayAtMs == null) {
                        val elapsed = last.start.elapsedNow().inWholeMilliseconds
                        entries.dropLast(1) + last.copy(closed = true, switchedAwayAtMs = elapsed)
                    } else {
                        entries
                    }
                } else {
                    entries
                }
                val seq = prev.nextSeq
                val open = Open(
                    openId = "open-$seq",
                    selectionGeneration = seq,
                    tag = tag,
                    start = nowMark,
                    source = source?.takeIf { it in allowedSources },
                    sharedTaskId = sharedTaskId,
                )
                prev.copy(
                    nextSeq = seq + 1L,
                    recent = (sealed + open).takeLast(4),
                )
            }
            return
        }
        state.update { prev ->
            val open = prev.recent.lastOrNull() ?: return@update prev
            if (open.tag != tag || open.closed || stage in open.stages || open.stages.size >= 32) {
                return@update prev
            }
            val elapsed = open.start.elapsedNow().inWholeMilliseconds
            val validSource = source?.takeIf { it in allowedSources }
            val nextStages = open.stages + (stage to elapsed)
            val reachedReplyOrTerminal = STAGE_LATEST_REPLY_VISIBLE in nextStages ||
                STAGE_TERMINAL_OUTCOME_VISIBLE in nextStages
            val shouldClose = stage == STAGE_LEAVE ||
                (reachedReplyOrTerminal && STAGE_REMOTE_CONFIRMED_CAUGHT_UP in nextStages)
            val updated = open.copy(
                source = validSource ?: open.source,
                sharedTaskId = sharedTaskId ?: open.sharedTaskId,
                stages = nextStages,
                closed = shouldClose,
            )
            prev.copy(recent = prev.recent.dropLast(1) + updated)
        }
    }

    internal fun currentOpenContext(cascadeId: String): OpenContext? {
        val tag = OperationDiagnosticTrace.anonymizeTag("c", cascadeId) ?: return null
        val open = state.value.recent.lastOrNull() ?: return null
        if (open.tag != tag) return null
        return OpenContext(
            openId = open.openId,
            selectionGeneration = open.selectionGeneration,
            conversationTag = open.tag,
        )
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

    private fun toSnapshot(open: Open): ChatOpenTimelineSnapshot {
        val age = open.start.elapsedNow().inWholeMilliseconds
        val firstRow = open.stages[STAGE_FIRST_ROW_VISIBLE] ?: open.stages[STAGE_VISIBLE]
        val firstBody = open.stages[STAGE_FIRST_READABLE_BODY_VISIBLE] ?: open.stages["readable"]
        val latestReply = open.stages[STAGE_LATEST_REPLY_VISIBLE]
        val caughtUp = open.stages[STAGE_REMOTE_CONFIRMED_CAUGHT_UP] ?: open.stages["latestSynced"]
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
        return ChatOpenTimelineSnapshot(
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

    public fun snapshots(): List<ChatOpenTimelineSnapshot> = state.value.recent.asReversed().map(::toSnapshot)

    public fun report(): String = state.value.recent.asReversed().joinToString("\n") { open ->
        val snap = toSnapshot(open)
        val stages = snap.stagesMs.entries.joinToString(" ") { (key, value) -> "$key@$value" }
        val meta = buildString {
            append(" ${open.openId} sel#${open.selectionGeneration}")
            open.source?.let { append(" src=$it") }
            open.sharedTaskId?.let { append(" shared=#$it") }
        }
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
        "Chat open ${snap.conversationTag}$meta selectAgo=${snap.selectAgoMs}ms (+ms): $stages$suffix"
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
            "select",
            "memHit",
            "disk",
            "diskHit",
            "diskMiss",
            "preloadWait",
            "preloadHit",
            "preloadEmpty",
            "preloadTakeover",
            "preloadTimeout",
            "preloadCancel",
            "sync",
            "partial",
            "partialMissed",
            "merged",
            "bridgeReturn",
            STAGE_VISIBLE,
            "readable",
            "latestSynced",
            "budgetHint",
            "budgetExpired",
            "streamStart",
            "streamFirstFrame",
            "repairStart",
            "repairDone",
            "cancelled",
            "error",
            STAGE_FIRST_ROW_VISIBLE,
            STAGE_FIRST_READABLE_BODY_VISIBLE,
            STAGE_LATEST_REPLY_VISIBLE,
            STAGE_REMOTE_CONFIRMED_CAUGHT_UP,
            STAGE_TERMINAL_OUTCOME_VISIBLE,
            STAGE_LEAVE,
        )
        private val allowedSources = setOf(
            "mem",
            "disk",
            "preload",
            "snapshot",
            "tail",
            "compact",
            "delta",
            "stream",
        )
    }
}
