package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.StepInterval

internal enum class DeliveryEvidence { ARRIVED, MISSING, UNCLEAR }

internal class DeliveryFinding(
    val evidence: DeliveryEvidence,
    /** The newest steps of the host, when they were read. */
    val newestSteps: List<CascadeStep> = emptyList(),
)

/**
 * Looks for a message whose answer was lost in the host's own record of the conversation.
 *
 * It reads as little as possible: nothing when the phone already has the message, otherwise only what came after the
 * steps on the phone, and the pages in between that the phone skipped. The message counts as missing only when every
 * step since it was sent has been seen. The readers return null when the host gave no answer.
 */
internal class DeliveryCheck(
    private val firstStepIndex: Int,
    private val isMessage: (CascadeStep) -> Boolean,
    private val readNewest: suspend () -> List<CascadeStep>?,
    private val readPage: suspend (StepInterval) -> List<CascadeStep>?,
    private val maxReads: Int = MAX_READS,
) {
    suspend fun run(stepsOnPhone: List<CascadeStep>): DeliveryFinding {
        if (stepsOnPhone.any(::isFound)) return DeliveryFinding(DeliveryEvidence.ARRIVED)
        var seen = CascadeStep.coveredStepIntervals(stepsOnPhone)
        var newest: List<CascadeStep>? = null
        repeat(maxReads) {
            val gap = firstGap(seen)
            if (gap == null && newest != null) return DeliveryFinding(DeliveryEvidence.MISSING, newest.orEmpty())
            val steps = if (gap != null) readPage(gap) else readNewest().also { newest = it }
            val isEmptyConversation = steps?.isEmpty() == true && gap == null && firstStepIndex == 0 && stepsOnPhone.isEmpty()
            if (isEmptyConversation) return DeliveryFinding(DeliveryEvidence.MISSING)
            // A host that returns nothing for steps that must exist has not answered either.
            if (steps.isNullOrEmpty()) return DeliveryFinding(DeliveryEvidence.UNCLEAR)
            if (steps.any(::isFound)) return DeliveryFinding(DeliveryEvidence.ARRIVED, newest.orEmpty())
            // A slow link may deliver only a part of the page, so only what arrived counts as seen.
            seen = seen + if (gap != null) listOf(spanOf(steps)) else CascadeStep.coveredStepIntervals(steps)
        }
        val isComplete = newest != null && firstGap(seen) == null
        return DeliveryFinding(if (isComplete) DeliveryEvidence.MISSING else DeliveryEvidence.UNCLEAR, newest.orEmpty())
    }

    private fun isFound(step: CascadeStep) = step.stepIndex >= firstStepIndex && isMessage(step)

    private fun spanOf(steps: List<CascadeStep>) =
        StepInterval(steps.minOf { it.stepIndex }, steps.maxOf { it.stepIndex } + 1)

    private fun firstGap(seen: List<StepInterval>): StepInterval? {
        var next = firstStepIndex
        for (interval in seen.sortedBy { it.startIndex }) {
            if (interval.endIndexExclusive <= next) continue
            if (interval.startIndex > next) {
                return StepInterval(next, minOf(interval.startIndex, next + PAGE_STEPS))
            }
            next = interval.endIndexExclusive
        }
        return null
    }

    internal companion object {
        /** One tap on Retry never costs more than this. What it read is kept, so the next tap goes on from there. */
        const val MAX_READS = 4
        const val PAGE_STEPS = 40

        /**
         * First missing page in `[firstStepIndex, extent)` not covered by [stepsOnPhone], or `null` when
         * every step from [firstStepIndex] up to [extent] is already present locally.
         */
        fun firstUncoveredGap(
            firstStepIndex: Int,
            stepsOnPhone: List<CascadeStep>,
            extent: Int,
            pageSize: Int = PAGE_STEPS,
        ): StepInterval? {
            val floor = maxOf(0, firstStepIndex)
            if (extent <= floor) return null
            var next = floor
            for (interval in CascadeStep.coveredStepIntervals(stepsOnPhone).sortedBy { it.startIndex }) {
                if (interval.endIndexExclusive <= next) continue
                if (interval.startIndex > next) {
                    return StepInterval(next, minOf(interval.startIndex, next + pageSize))
                }
                next = interval.endIndexExclusive
                if (next >= extent) return null
            }
            return if (next < extent) StepInterval(next, minOf(extent, next + pageSize)) else null
        }
    }
}
