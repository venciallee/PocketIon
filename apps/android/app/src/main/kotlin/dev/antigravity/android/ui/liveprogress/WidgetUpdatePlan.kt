package dev.antigravity.android.ui.liveprogress

import dev.antigravity.shared.model.UeConversationState

/**
 * Decides when the widget is drawn again. Progress waits for its turn, so that many steps in a row are one drawing. A dot
 * that goes on or out doesn't wait: it has to go out when the conversation is read.
 *
 * Mirrors `WidgetReloadPlan.swift`. Android doesn't count the drawings of a day, so the turn comes much sooner here.
 */
internal class WidgetUpdatePlan private constructor(
    private val shown: GlanceWidgetPresentation?,
    private val drawnAtMs: Long,
) {
    constructor() : this(shown = null, drawnAtMs = 0L)

    /** How long [next] has to wait. 0: draw it now. */
    fun waitMs(next: GlanceWidgetPresentation, nowMs: Long): Long {
        if (shown == null || shown.states() != next.states()) return 0L
        return (drawnAtMs + PROGRESS_INTERVAL_MS - nowMs).coerceIn(0L, PROGRESS_INTERVAL_MS)
    }

    fun showing(presentation: GlanceWidgetPresentation, nowMs: Long): WidgetUpdatePlan =
        WidgetUpdatePlan(shown = presentation, drawnAtMs = nowMs)

    companion object {
        /** Shortest time between two drawings that only move the progress along. */
        const val PROGRESS_INTERVAL_MS = 1_500L
    }
}

private data class ShownStates(
    val isOffline: Boolean,
    val settled: Set<Triple<String, UeConversationState, Boolean>>,
    val runningCount: Int,
)

/**
 * Which conversations are shown, and how they are. Running ones only count: each step puts another one of them first, and
 * that is progress.
 */
private fun GlanceWidgetPresentation.states(): ShownStates {
    val (running, settled) = rows.partition { it.state == UeConversationState.RUNNING }
    return ShownStates(
        isOffline = isOffline,
        settled = settled.map { Triple(it.cascadeId, it.state, it.isGrey) }.toSet(),
        runningCount = running.size,
    )
}
