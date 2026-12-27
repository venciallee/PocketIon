package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LoadingPhaseTest {
    @Test
    fun eachPhaseStartsAtItsTime() {
        val phases = listOf(
            0L to LoadingPhase.NOTHING, 299L to LoadingPhase.NOTHING,
            300L to LoadingPhase.SHOWS, 1_999L to LoadingPhase.SHOWS,
            2_000L to LoadingPhase.SAYS, 9_999L to LoadingPhase.SAYS,
            10_000L to LoadingPhase.WAY_OUT, 60_000L to LoadingPhase.WAY_OUT,
        )
        phases.forEach { (waitedMs, phase) -> assertEquals(phase, LoadingPhase.at(waitedMs), "$waitedMs ms") }
    }

    @Test
    fun inASheetTheBarsAreThereAtOnceAndTheRestIsTheSame() {
        assertEquals(LoadingPhase.SHOWS, LoadingPhase.at(0L, atOnce = true))
        assertEquals(LoadingPhase.SHOWS, LoadingPhase.at(1_999L, atOnce = true))
        assertEquals(LoadingPhase.SAYS, LoadingPhase.at(2_000L, atOnce = true))
        assertEquals(LoadingPhase.WAY_OUT, LoadingPhase.at(10_000L, atOnce = true))
    }

    @Test
    fun theEndOfAPhaseIsTheStartOfTheNext() {
        LoadingPhase.entries.forEach { phase ->
            val end = phase.endsAtMs ?: return@forEach
            assertEquals(phase, LoadingPhase.at(end - 1L))
            assertEquals(LoadingPhase.entries[phase.ordinal + 1], LoadingPhase.at(end))
        }
        assertNull(LoadingPhase.WAY_OUT.endsAtMs)
    }

    @Test
    fun whatShowsStaysForHalfASecond() {
        assertEquals(0L, LoadingPhase.holdMs(null))
        assertEquals(500L, LoadingPhase.holdMs(0L))
        assertEquals(380L, LoadingPhase.holdMs(120L))
        assertEquals(0L, LoadingPhase.holdMs(500L))
        assertEquals(0L, LoadingPhase.holdMs(4_000L))
        // A clock that was set back must not hold it for longer.
        assertEquals(500L, LoadingPhase.holdMs(-60_000L))
    }
}
