package dev.antigravity.shared.protocol

import kotlin.time.TimeSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Ordered, cumulative offsets from the start of one protobuf read. No request bodies or user data. */
internal class StepReadTiming(
    private val start: TimeSource = TimeSource.Monotonic,
) {
    private val origin = start.markNow()
    private val marks = MutableStateFlow(emptyList<String>())

    fun mark(stage: String) {
        val elapsed = origin.elapsedNow().inWholeMilliseconds
        marks.update { if (it.size < 40) it + "$stage@$elapsed" else it }
    }

    fun line(): String = marks.value.joinToString(" ")
}
