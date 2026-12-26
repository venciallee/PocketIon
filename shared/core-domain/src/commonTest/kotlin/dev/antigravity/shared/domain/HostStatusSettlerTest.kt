package dev.antigravity.shared.domain

import dev.antigravity.shared.domain.HostFact.BEHIND
import dev.antigravity.shared.domain.HostFact.LATE
import dev.antigravity.shared.domain.HostFact.OFFLINE
import dev.antigravity.shared.domain.HostFact.ONLINE
import dev.antigravity.shared.domain.HostFact.TRYING
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Swift twin: `HostStatusSettlerTests.swift`, same cases. */
class HostStatusSettlerTest {

    @Test
    fun aCheckNowAndThenChangesNothing() {
        val facts = (0L..60_000L step 4_000L).flatMap { listOf(it to BEHIND, it + 700 to ONLINE) }
        assertEquals(listOf(0L to HostShown.ONLINE), changes(listOf(0L to ONLINE) + facts.drop(2)))
    }

    @Test
    fun failingForSixSecondsIsSyncingAndNeverDelayed() {
        val shown = changes(listOf(0L to ONLINE, 1_000L to LATE, 7_000L to ONLINE))
        assertEquals(listOf(0L to HostShown.ONLINE, 3_000L to HostShown.SYNCING, 9_000L to HostShown.ONLINE), shown)
    }

    @Test
    fun failingOnAndOffForFifteenSecondsSaysEachWordOnce() {
        val facts = (1_000L..15_000L step 1_000L).map { it to if (it % 2_000L == 0L) LATE else BEHIND }
        val shown = changes(listOf(0L to ONLINE) + facts)
        assertEquals(listOf(0L to HostShown.ONLINE, 3_000L to HostShown.SYNCING, 12_000L to HostShown.DELAYED), shown)
    }

    @Test
    fun delayedNeverGoesBackToSyncing() {
        val shown = changes(listOf(0L to LATE, 11_000L to BEHIND, 14_000L to LATE, 17_000L to ONLINE))
        assertEquals(
            listOf(0L to HostShown.CATCHING_UP, 2_000L to HostShown.SYNCING, 10_000L to HostShown.DELAYED, 19_000L to HostShown.ONLINE),
            shown,
        )
    }

    @Test
    fun onlineForASecondInBetweenKeepsTheWord() {
        val shown = changes(listOf(0L to ONLINE, 1_000L to BEHIND, 5_000L to ONLINE, 6_000L to BEHIND, 9_000L to ONLINE))
        assertEquals(listOf(0L to HostShown.ONLINE, 3_000L to HostShown.SYNCING, 11_000L to HostShown.ONLINE), shown)
    }

    @Test
    fun offlineForAMomentIsNotShown() {
        assertEquals(listOf(0L to HostShown.ONLINE), changes(listOf(0L to ONLINE, 1_000L to OFFLINE, 1_200L to ONLINE)))
        assertEquals(
            listOf(0L to HostShown.ONLINE, 1_300L to HostShown.OFFLINE, 5_000L to HostShown.ONLINE),
            changes(listOf(0L to ONLINE, 1_000L to OFFLINE, 5_000L to ONLINE)),
        )
    }

    @Test
    fun aRingStaysForHalfASecond() {
        val shown = changes(listOf(0L to OFFLINE, 1_000L to TRYING, 1_100L to ONLINE))
        assertEquals(listOf(0L to HostShown.OFFLINE, 1_000L to HostShown.TRYING, 1_500L to HostShown.ONLINE), shown)
    }

    @Test
    fun theFirstStateIsShownAtOnce() {
        assertEquals(HostShown.ONLINE, HostStatusSettler().next(ONLINE, 0).shown)
        assertEquals(HostShown.TRYING, HostStatusSettler().next(TRYING, 0).shown)
        assertEquals(HostShown.OFFLINE, HostStatusSettler().next(OFFLINE, 0).shown)
        assertEquals(HostShown.CATCHING_UP, HostStatusSettler().next(BEHIND, 0).shown)
        assertEquals(HostShown.CATCHING_UP, HostStatusSettler().next(LATE, 0).shown)
    }

    @Test
    fun aNetworkThatGoesAndComesBackShowsEachStateOnce() {
        val shown = changes(listOf(0L to ONLINE, 10_000L to OFFLINE, 20_000L to TRYING, 21_000L to BEHIND, 22_000L to ONLINE))
        assertEquals(
            listOf(
                0L to HostShown.ONLINE, 10_300L to HostShown.OFFLINE, 20_000L to HostShown.TRYING,
                21_000L to HostShown.CATCHING_UP, 22_000L to HostShown.ONLINE,
            ),
            shown,
        )
    }

    @Test
    fun everyWakeUpIsInTheFutureAndNoneIsLeftOnceItIsOver() {
        for (first in HostFact.entries) for (second in HostFact.entries) for (third in HostFact.entries) {
            var settler = HostStatusSettler()
            var now = 0L
            for ((fact, pause) in listOf(first to 400L, second to 1_100L, third to 0L)) {
                settler = settler.next(fact, now)
                settler.wakeAtMs?.let { assertTrue(it > now, "$first $second $third at $now wakes at $it") }
                now += pause
            }
            var wakeUps = 0
            while (true) {
                now = settler.wakeAtMs ?: break
                settler = settler.next(third, now)
                assertTrue(++wakeUps <= 3, "$first $second $third keeps waking up")
            }
            if (third == ONLINE) assertEquals(HostShown.ONLINE, settler.shown)
            assertNull(settler.wakeAtMs)
        }
    }

    /** Feeds [facts] at their times, asks again at every wake-up, and gives each change with its time. */
    private fun changes(facts: List<Pair<Long, HostFact>>): List<Pair<Long, HostShown>> {
        var settler = HostStatusSettler()
        val shown = mutableListOf<Pair<Long, HostShown>>()
        fun ask(fact: HostFact, now: Long) {
            settler = settler.next(fact, now)
            val state = checkNotNull(settler.shown)
            if (shown.lastOrNull()?.second != state) shown += now to state
        }
        facts.forEachIndexed { index, (at, fact) ->
            ask(fact, at)
            val until = facts.getOrNull(index + 1)?.first ?: Long.MAX_VALUE
            while (true) ask(fact, settler.wakeAtMs?.takeIf { it < until } ?: break)
        }
        return shown
    }
}
