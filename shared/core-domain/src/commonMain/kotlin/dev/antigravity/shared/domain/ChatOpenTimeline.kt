package dev.antigravity.shared.domain

import dev.antigravity.shared.protocol.OperationDiagnosticTrace
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Only the newest selection accepts milestones. Late work for other chats cannot close it. */
internal class ChatOpenTimeline(private val clock: TimeSource = TimeSource.Monotonic) {
    private data class Open(
        val tag: String,
        val start: TimeMark,
        val stages: Map<String, Long> = emptyMap(),
    )

    private val recent = MutableStateFlow(emptyList<Open>())

    fun mark(cascadeId: String, stage: String) {
        if (stage !in allowed) return
        val tag = OperationDiagnosticTrace.anonymizeTag("c", cascadeId) ?: return
        if (stage == "select") {
            val open = Open(tag, clock.markNow())
            recent.update { (it + open).takeLast(4) }
            return
        }
        recent.update { entries ->
            val open = entries.lastOrNull() ?: return@update entries
            if (open.tag != tag || stage in open.stages || "visible" in open.stages) return@update entries
            val elapsed = open.start.elapsedNow().inWholeMilliseconds
            entries.dropLast(1) + open.copy(stages = open.stages + (stage to elapsed))
        }
    }

    fun report(): String = recent.value.asReversed().joinToString("\n") { open ->
        val age = open.start.elapsedNow().inWholeMilliseconds
        val stages = open.stages.entries.joinToString(" ") { (key, value) -> "$key@$value" }
        "Chat open ${open.tag} selectAgo=${age}ms (+ms): $stages"
    }

    private companion object {
        val allowed = setOf("select", "disk", "diskHit", "diskMiss", "preloadWait", "preloadHit",
            "preloadEmpty", "sync", "partial", "merged", "bridgeReturn", "visible")
    }
}
