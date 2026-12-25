package dev.antigravity.android.ui.liveprogress

import org.junit.Assert.assertEquals
import org.junit.Test

class HostOfflineTimesTest {

    private val nowMs = 1_790_000_000_000L
    private val halfAMinuteAgo = nowMs - 30_000
    private val anHourAgo = nowMs - 3_600_000

    private fun after(before: Map<String, Long>, isOnline: Boolean, heardAtMs: Long?): Map<String, Long> =
        HostOfflineTimes.after(before, mapOf("mac" to isOnline), { heardAtMs }, nowMs)

    @Test
    fun aComputerIsOfflineSinceItWasLastHeard() {
        assertEquals(mapOf("mac" to halfAMinuteAgo), after(emptyMap(), isOnline = false, heardAtMs = halfAMinuteAgo))
    }

    @Test
    fun nobodyKnowsSinceWhenAfterTheAppWasAway() {
        assertEquals(mapOf("mac" to 0L), after(emptyMap(), isOnline = false, heardAtMs = anHourAgo))
        assertEquals(mapOf("mac" to 0L), after(emptyMap(), isOnline = false, heardAtMs = null))
    }

    @Test
    fun whatIsKnownStaysUntilTheComputerIsBack() {
        assertEquals(mapOf("mac" to anHourAgo), after(mapOf("mac" to anHourAgo), isOnline = false, heardAtMs = null))
        assertEquals(mapOf("mac" to 0L), after(mapOf("mac" to 0L), isOnline = false, heardAtMs = halfAMinuteAgo))
        assertEquals(emptyMap<String, Long>(), after(mapOf("mac" to anHourAgo), isOnline = true, heardAtMs = halfAMinuteAgo))
    }

    @Test
    fun aComputerThatIsNoLongerPairedIsForgotten() {
        assertEquals(emptyMap<String, Long>(), after(mapOf("old" to anHourAgo), isOnline = true, heardAtMs = null))
    }
}
