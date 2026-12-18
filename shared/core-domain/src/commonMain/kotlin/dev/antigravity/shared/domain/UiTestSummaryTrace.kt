package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * UI-test-only trace of how new conversations' summaries change inside [ConversationSyncStore].
 * Off unless the iOS app turns it on for UI tests; records nothing otherwise.
 */
public object UiTestSummaryTrace {
    public var enabled: Boolean = false
    private val lines = MutableStateFlow<List<String>>(emptyList())

    public fun snapshot(): List<String> = lines.value

    private fun isTracked(cascadeId: String): Boolean =
        cascadeId.contains("live-created") || cascadeId.startsWith("cas-") || cascadeId.startsWith("cascade-new-")

    private fun describe(s: CascadeSummary): String =
        "${s.projectSlug}|${s.workspaceUri}|cloud=${s.isCloud}|cpid=${s.cloudProjectId ?: "-"}"

    internal fun record(prev: ConversationSyncState, next: ConversationSyncState) {
        if (!enabled || prev.summaries === next.summaries) return
        val before = prev.summaries.associateBy { it.cascadeId }
        val changes = ArrayList<String>()
        for (s in next.summaries) {
            if (!isTracked(s.cascadeId)) continue
            val old = before[s.cascadeId]
            if (old != null && old.isCloud == s.isCloud && old.projectSlug == s.projectSlug && old.workspaceUri == s.workspaceUri) continue
            val from = old?.let(::describe) ?: "new"
            changes.add("kmp ${s.cascadeId}: $from -> ${describe(s)} @ ${callerFrames()}")
        }
        if (changes.isEmpty()) return
        lines.update { (it + changes).takeLast(24) }
    }

    private fun callerFrames(): String {
        val frames = Throwable().stackTraceToString().lineSequence()
            .map { it.trim() }
            .filter { it.contains("ConversationSyncStore") || it.contains("CoreCoordinator") || it.contains("ChatDomainStore") }
            .filterNot { it.contains("UiTestSummaryTrace") }
            .map { line ->
                val kfun = line.substringAfter("kfun:", "")
                val name = if (kfun.isNotEmpty()) kfun else line
                name.substringBefore("(").substringAfterLast('.').take(60)
            }
            .distinct()
            .take(4)
            .toList()
        return frames.joinToString("<").ifEmpty { "?" }
    }
}
