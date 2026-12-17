package dev.antigravity.shared.domain

import dev.antigravity.shared.protocol.OperationDiagnosticTrace
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Only the newest selection accepts milestones. Late work for other chats cannot close it. */
internal class ChatOpenTimeline(private val clock: TimeSource = TimeSource.Monotonic) {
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
    )

    private data class TimelineState(
        val nextSeq: Long = 1L,
        val recent: List<Open> = emptyList(),
    )

    private val state = MutableStateFlow(TimelineState())

    fun mark(
        cascadeId: String,
        stage: String,
        source: String? = null,
        sharedTaskId: Long? = null,
    ) {
        if (stage !in allowed) return
        val tag = OperationDiagnosticTrace.anonymizeTag("c", cascadeId) ?: return
        if (stage == "select") {
            state.update { prev ->
                val seq = prev.nextSeq
                val open = Open(
                    openId = "open-$seq",
                    selectionGeneration = seq,
                    tag = tag,
                    start = clock.markNow(),
                    source = source?.takeIf { it in allowedSources },
                    sharedTaskId = sharedTaskId,
                )
                prev.copy(
                    nextSeq = seq + 1L,
                    recent = (prev.recent + open).takeLast(4),
                )
            }
            return
        }
        state.update { prev ->
            val open = prev.recent.lastOrNull() ?: return@update prev
            if (open.tag != tag || stage in open.stages || open.stages.size >= 32) return@update prev
            val elapsed = open.start.elapsedNow().inWholeMilliseconds
            val validSource = source?.takeIf { it in allowedSources }
            val updated = open.copy(
                source = validSource ?: open.source,
                sharedTaskId = sharedTaskId ?: open.sharedTaskId,
                stages = open.stages + (stage to elapsed),
            )
            prev.copy(recent = prev.recent.dropLast(1) + updated)
        }
    }

    fun currentOpenContext(cascadeId: String): OpenContext? {
        val tag = OperationDiagnosticTrace.anonymizeTag("c", cascadeId) ?: return null
        val open = state.value.recent.lastOrNull() ?: return null
        if (open.tag != tag) return null
        return OpenContext(
            openId = open.openId,
            selectionGeneration = open.selectionGeneration,
            conversationTag = open.tag,
        )
    }

    fun report(): String = state.value.recent.asReversed().joinToString("\n") { open ->
        val age = open.start.elapsedNow().inWholeMilliseconds
        val stages = open.stages.entries.joinToString(" ") { (key, value) -> "$key@$value" }
        val meta = buildString {
            append(" ${open.openId} sel#${open.selectionGeneration}")
            open.source?.let { append(" src=$it") }
            open.sharedTaskId?.let { append(" shared=#$it") }
        }
        "Chat open ${open.tag}$meta selectAgo=${age}ms (+ms): $stages"
    }

    private companion object {
        val allowed = setOf(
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
            "visible",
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
        )
        val allowedSources = setOf(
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
