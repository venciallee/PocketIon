package dev.antigravity.shared.domain

import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.HostBusinessSyncState
import dev.antigravity.shared.protocol.HostSyncHealthTracker
import dev.antigravity.shared.protocol.OperationDeadlineBudget
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class HostReconnectSupervisorTest {

    private class Fixture(scope: TestScope, private val answer: suspend Fixture.(probe: Int) -> Unit) {
        val tracker = HostSyncHealthTracker(clockMs = { 1_000_000L })
        val canProbe = MutableStateFlow(true)
        val probedHosts = mutableListOf<String>()
        var budget: OperationDeadlineBudget? = null
            private set
        val supervisor = HostReconnectSupervisor(
            scope = scope,
            dispatcher = StandardTestDispatcher(scope.testScheduler),
            tracker = tracker,
            canProbe = canProbe,
            clockMs = { scope.currentTime },
            probe = { hostId, budget ->
                this.budget = budget
                probedHosts += hostId
                answer(probedHosts.size)
            },
        )

        init {
            tracker.onReconnectStarted = supervisor::start
            tracker.recordSummaryVerified("host-a")
        }

        val isReconnecting get() = tracker.snapshot("host-a").reconnecting
        val syncState get() = tracker.snapshot("host-a").syncState

        fun loseTunnel() = tracker.recordSyncFailure("host-a", reason = "tunnel-unavailable", isTunnelUnavailable = true)
        fun hostAnswers() = tracker.recordHeartbeatProbeSuccess("host-a")
    }

    @Test
    fun stopsAskingAsSoonAsTheHostAnswers() = runTest {
        val fixture = Fixture(this) { probe -> if (probe == 2) hostAnswers() }
        fixture.loseTunnel()
        assertTrue(fixture.isReconnecting)

        advanceUntilIdle()

        assertFalse(fixture.isReconnecting)
        assertEquals(HostBusinessSyncState.STALE, fixture.syncState)
        assertEquals(listOf("host-a", "host-a"), fixture.probedHosts)
    }

    @Test
    fun silentHostIsConfirmedOfflineWithinTheBudget() = runTest {
        val fixture = Fixture(this) { throw AntigravityRpcError.HttpError(504, "timeout") }
        fixture.loseTunnel()

        advanceUntilIdle()

        assertFalse(fixture.isReconnecting)
        assertEquals(HostBusinessSyncState.UNAVAILABLE, fixture.syncState)
        assertEquals(HostReconnectSupervisor.PROBE_DELAYS_MS.size, fixture.probedHosts.size)
        assertTrue(currentTime <= HostReconnectSupervisor.TOTAL_BUDGET_MS, "took $currentTime ms")
    }

    @Test
    fun hostThatNeverAnswersInTimeUsesUpTheSharedBudgetAndNoMore() = runTest {
        val fixture = Fixture(this) { delay(checkNotNull(budget).remainingMs()) }
        fixture.loseTunnel()

        advanceUntilIdle()

        assertEquals(HostBusinessSyncState.UNAVAILABLE, fixture.syncState)
        assertTrue(fixture.probedHosts.size > 1)
        assertTrue(currentTime in HostReconnectSupervisor.TOTAL_BUDGET_MS / 2..HostReconnectSupervisor.TOTAL_BUDGET_MS, "took $currentTime ms")
    }

    @Test
    fun answerFromAnotherRequestEndsTheCheckWithoutAProbe() = runTest {
        val fixture = Fixture(this) { }
        fixture.loseTunnel()
        fixture.tracker.recordSummaryVerified("host-a")

        advanceUntilIdle()

        assertTrue(fixture.probedHosts.isEmpty())
        assertEquals(HostBusinessSyncState.FRESH, fixture.syncState)
    }

    @Test
    fun nothingIsAskedOrConcludedWhileThePhoneHasNoNetwork() = runTest {
        val fixture = Fixture(this) { hostAnswers() }
        fixture.canProbe.value = false
        fixture.loseTunnel()

        advanceTimeBy(10 * HostReconnectSupervisor.TOTAL_BUDGET_MS)
        assertTrue(fixture.isReconnecting)
        assertTrue(fixture.probedHosts.isEmpty())

        fixture.canProbe.value = true
        advanceUntilIdle()
        assertFalse(fixture.isReconnecting)
        assertEquals(1, fixture.probedHosts.size)
    }

    @Test
    fun networkLostDuringTheLastProbeDoesNotCountAgainstTheHost() = runTest {
        val last = HostReconnectSupervisor.PROBE_DELAYS_MS.size
        val fixture = Fixture(this) { probe ->
            if (probe == last) canProbe.value = false
            if (probe == last + 1) hostAnswers()
        }
        fixture.loseTunnel()
        advanceTimeBy(HostReconnectSupervisor.TOTAL_BUDGET_MS)
        assertTrue(fixture.isReconnecting)

        fixture.canProbe.value = true
        advanceUntilIdle()
        assertEquals(HostBusinessSyncState.STALE, fixture.syncState)
    }

    @Test
    fun appFrozenDuringTheCheckAsksAgainInsteadOfCallingTheHostOffline() = runTest {
        val fixture = Fixture(this) {
            assertTrue(isReconnecting)
            hostAnswers()
        }
        fixture.loseTunnel()
        advanceTimeBy(HostReconnectSupervisor.PROBE_DELAYS_MS.first() / 4)
        fixture.canProbe.value = false
        advanceTimeBy(10 * HostReconnectSupervisor.TOTAL_BUDGET_MS)
        assertTrue(fixture.probedHosts.isEmpty())

        fixture.canProbe.value = true
        advanceUntilIdle()

        assertEquals(1, fixture.probedHosts.size)
        assertEquals(HostBusinessSyncState.STALE, fixture.syncState)
    }

    @Test
    fun brokenCheckNeverLeavesTheHostReconnectingForever() = runTest {
        val tracker = HostSyncHealthTracker(clockMs = { 1_000_000L })
        val supervisor = HostReconnectSupervisor(
            scope = this,
            dispatcher = StandardTestDispatcher(testScheduler),
            tracker = tracker,
            canProbe = flow { error("no state") },
            clockMs = { currentTime },
            probe = { _, _ -> },
        )
        tracker.onReconnectStarted = supervisor::start
        tracker.recordSummaryVerified("host-a")
        tracker.recordSyncFailure("host-a", reason = "tunnel-unavailable", isTunnelUnavailable = true)

        advanceUntilIdle()

        assertFalse(tracker.snapshot("host-a").reconnecting)
        assertEquals(HostBusinessSyncState.UNAVAILABLE, tracker.snapshot("host-a").syncState)
    }

    @Test
    fun signOutEndsTheCheck() = runTest {
        val fixture = Fixture(this) { }
        fixture.loseTunnel()

        fixture.supervisor.stopAll()
        advanceUntilIdle()

        assertFalse(fixture.isReconnecting)
        assertTrue(fixture.probedHosts.isEmpty())
    }
}
