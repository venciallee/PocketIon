package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.StepInterval
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The message was sent when the conversation had steps 0 to 4, so it can only be at step 5 or later. */
class DeliveryCheckTest {
    private val reads = mutableListOf<String>()

    private fun steps(range: IntRange, messageAt: Int? = null) = range.map {
        CascadeStep(
            cascadeId = "demo-chat",
            stepIndex = it,
            type = if (it == messageAt) CortexStepType.USER_INPUT else CortexStepType.PLANNER_RESPONSE,
            status = CortexStepStatus.DONE,
        )
    }

    private suspend fun check(
        onPhone: List<CascadeStep>,
        firstStepIndex: Int = 5,
        newest: List<CascadeStep>? = emptyList(),
        page: (StepInterval) -> List<CascadeStep>? = { steps(it.startIndex until it.endIndexExclusive) },
    ) = DeliveryCheck(
        firstStepIndex = firstStepIndex,
        isMessage = { it.type == CortexStepType.USER_INPUT },
        readNewest = { newest.also { reads += "newest" } },
        readPage = { range -> page(range).also { reads += "${range.startIndex}-${range.endIndexExclusive}" } },
    ).run(onPhone).evidence

    @Test
    fun `a message that the phone already has costs no request`() = runTest {
        assertEquals(DeliveryEvidence.ARRIVED, check(steps(0..9, messageAt = 6)))
        assertEquals(emptyList(), reads)
    }

    @Test
    fun `an older message with the same text does not count`() = runTest {
        assertEquals(DeliveryEvidence.MISSING, check(steps(0..9, messageAt = 3), newest = steps(0..9, messageAt = 3)))
    }

    @Test
    fun `without a gap only the newest steps are read`() = runTest {
        assertEquals(DeliveryEvidence.MISSING, check(steps(0..9), newest = steps(8..12)))
        assertEquals(listOf("newest"), reads)
    }

    @Test
    fun `reading stops as soon as the message is found`() = runTest {
        val found = check(steps(0..4) + steps(200..240), page = { steps(it.startIndex until it.endIndexExclusive, messageAt = 7) })

        assertEquals(DeliveryEvidence.ARRIVED, found)
        assertEquals(listOf("5-45"), reads)
    }

    @Test
    fun `newest steps that leave a gap are not the whole story`() = runTest {
        assertEquals(DeliveryEvidence.MISSING, check(emptyList(), newest = steps(30..50)))
        assertEquals(listOf("newest", "5-30"), reads)
    }

    @Test
    fun `half a page counts as half a page`() = runTest {
        val evidence = check(
            steps(0..4) + steps(45..60),
            newest = steps(45..60),
            page = { if (it.count > 20) steps(25..44) else steps(it.startIndex until it.endIndexExclusive, messageAt = 7) },
        )

        assertEquals(DeliveryEvidence.ARRIVED, evidence)
        assertEquals(listOf("5-45", "5-25"), reads)
    }

    @Test
    fun `an empty answer proves nothing`() = runTest {
        assertEquals(DeliveryEvidence.UNCLEAR, check(steps(0..4) + steps(45..60), page = { emptyList() }))
        assertEquals(DeliveryEvidence.UNCLEAR, check(steps(0..9), newest = emptyList()))
    }

    @Test
    fun `an empty conversation does not have its first message`() = runTest {
        assertEquals(DeliveryEvidence.MISSING, check(emptyList(), firstStepIndex = 0, newest = emptyList()))
    }

    @Test
    fun `no answer proves nothing`() = runTest {
        assertEquals(DeliveryEvidence.UNCLEAR, check(steps(0..9), newest = null))
        assertEquals(DeliveryEvidence.UNCLEAR, check(steps(0..4) + steps(45..60), page = { null }))
    }

    @Test
    fun `one check reads four times at most`() = runTest {
        assertEquals(DeliveryEvidence.UNCLEAR, check(steps(0..4) + steps(900..940)))
        assertEquals(listOf("5-45", "45-85", "85-125", "125-165"), reads)
    }

    @Test
    fun `firstUncoveredGap finds skipped step 0 behind a tail slice and returns null when covered`() {
        assertEquals(
            StepInterval(0, 40),
            DeliveryCheck.firstUncoveredGap(firstStepIndex = 0, stepsOnPhone = steps(40..79), extent = 80),
        )
        assertEquals(
            null,
            DeliveryCheck.firstUncoveredGap(firstStepIndex = 5, stepsOnPhone = steps(0..9), extent = 10),
        )
        assertEquals(
            StepInterval(5, 30),
            DeliveryCheck.firstUncoveredGap(firstStepIndex = 5, stepsOnPhone = steps(0..4) + steps(30..59), extent = 60),
        )
    }
}
