package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Remembers the requests that just replaced another one on the screen, under the finger that decided about the old one. */
internal class UnreadApprovalRequest(private val holdMs: Long, private val nowEpochMs: () -> Long) {
    private class Entry(val cascadeId: String, val request: ApprovalRequestReference, val sinceEpochMs: Long)

    private val entries = MutableStateFlow(emptyList<Entry>())

    fun remember(cascadeId: String, step: CascadeStep) {
        val entry = Entry(cascadeId, ApprovalRequestReference.of(step), nowEpochMs())
        entries.update { known -> known.filter(::isUnread) + entry }
    }

    /** To be told whenever the steps on the screen change from [before] to [after], before they do. */
    fun onStepsChanged(cascadeId: String, before: List<CascadeStep>, after: List<CascadeStep>) {
        val shown = before.filter { it.isWaitingForUser }
        if (shown.isEmpty()) return
        after.filter { step -> step.isWaitingForUser && shown.any { it.wasReplacedBy(step) } }
            .forEach { remember(cascadeId, it) }
    }

    /** Whether nobody can have read the request of [step] yet. */
    fun covers(cascadeId: String, step: CascadeStep): Boolean =
        entries.value.any { it.cascadeId == cascadeId && isUnread(it) && it.request.waitsAtSameStepAs(step) }

    private fun isUnread(entry: Entry): Boolean = nowEpochMs() - entry.sinceEpochMs in 0L until holdMs

    private fun CascadeStep.wasReplacedBy(step: CascadeStep): Boolean =
        stepIndex == step.stepIndex && this != step &&
            ApprovalRequestReference.of(this).waitsAtSameStepAs(step) &&
            ApprovalRequestReference.isAnotherRequest(expected = this, live = step)
}
