package dev.antigravity.shared.domain

/**
 * Which runs the live notification follows. Immutable, because the main thread and the background poller
 * update it at the same time; the owner swaps whole values atomically.
 */
internal data class LiveRunTracking(
    val active: Set<String> = emptySet(),
    val completedWhileAway: Set<String> = emptySet(),
    private val startedAtMs: Map<String, Long> = emptyMap(),
) {
    fun startedAtMs(cascadeId: String): Long = startedAtMs[cascadeId] ?: 0L

    /** Moves runs that are no longer active to [completedWhileAway] when [isCompleted] accepts them. */
    fun observe(activeNow: Set<String>, nowMs: Long, isCompleted: (String) -> Boolean): LiveRunTracking = LiveRunTracking(
        active = activeNow,
        completedWhileAway = (completedWhileAway - activeNow) + (active - activeNow).filter(isCompleted),
        startedAtMs = startTimes(activeNow, nowMs),
    )

    /** The user is back in the app, so finished runs need no reminder any more. */
    fun acknowledge(activeNow: Set<String>, nowMs: Long): LiveRunTracking =
        LiveRunTracking(active = activeNow, startedAtMs = startTimes(activeNow, nowMs))

    private fun startTimes(activeNow: Set<String>, nowMs: Long): Map<String, Long> =
        activeNow.associateWith { startedAtMs[it] ?: nowMs }
}
