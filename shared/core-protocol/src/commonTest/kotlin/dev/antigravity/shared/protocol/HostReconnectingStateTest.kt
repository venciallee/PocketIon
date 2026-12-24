package dev.antigravity.shared.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A dropped tunnel is "reconnecting" until the host answers again or is confirmed offline. */
class HostReconnectingStateTest {

    private class Events(tracker: HostSyncHealthTracker) {
        val reconnecting = mutableListOf<String>()
        val reachable = mutableListOf<String>()

        init {
            tracker.onReconnectStarted = { reconnecting += it }
            tracker.onHostReachable = { reachable += it }
        }
    }

    private fun HostSyncHealthTracker.loseTunnel(hostId: String = "host-a") =
        recordSyncFailure(hostId, reason = "tunnel-unavailable", isTunnelUnavailable = true)

    private fun liveTracker() = HostSyncHealthTracker(clockMs = { 1_000_000L }).apply { recordSummaryVerified("host-a") }

    @Test
    fun tunnelLossOnALiveHostStartsReconnectingOnce() {
        val tracker = liveTracker()
        val events = Events(tracker)

        tracker.loseTunnel()
        tracker.loseTunnel()

        assertTrue(tracker.snapshot("host-a").reconnecting)
        assertEquals(HostBusinessSyncState.UNAVAILABLE, tracker.snapshot("host-a").syncState)
        assertEquals(listOf("host-a"), events.reconnecting)
        assertFalse(tracker.snapshot("host-b").reconnecting)
    }

    @Test
    fun hostThatNeverAnsweredGoesStraightToUnavailable() {
        val tracker = HostSyncHealthTracker()
        val events = Events(tracker)

        tracker.recordHostListOnlineHint("host-a")
        tracker.loseTunnel()

        assertFalse(tracker.snapshot("host-a").reconnecting)
        assertEquals(HostBusinessSyncState.UNAVAILABLE, tracker.snapshot("host-a").syncState)
        assertTrue(events.reconnecting.isEmpty())
    }

    @Test
    fun hostListCallingALiveHostOfflineStartsReconnectingUntilTheCheckEnds() {
        val tracker = liveTracker()
        val events = Events(tracker)

        tracker.recordHostListOfflineHint("host-a")
        assertTrue(tracker.snapshot("host-a").reconnecting)

        tracker.confirmOffline("host-a")
        tracker.recordHostListOfflineHint("host-a")
        assertFalse(tracker.snapshot("host-a").reconnecting)
        assertEquals(HostBusinessSyncState.UNAVAILABLE, tracker.snapshot("host-a").syncState)

        // A host that never answered has nothing to reconnect to.
        tracker.recordHostListOfflineHint("host-b")
        assertFalse(tracker.snapshot("host-b").reconnecting)
        assertEquals(listOf("host-a"), events.reconnecting)
    }

    @Test
    fun weakEvidenceNeverEndsReconnecting() {
        val tracker = liveTracker()
        val events = Events(tracker)
        tracker.loseTunnel()

        tracker.recordHostListOnlineHint("host-a")
        tracker.recordHostListOfflineHint("host-a")
        tracker.recordStreamConnected("host-a")
        tracker.recordSyncStarted("host-a")
        tracker.recordStreamDisconnected("host-a")
        repeat(3) { tracker.recordSyncFailure("host-a", reason = "http-504") }
        tracker.recordSummaryVerified("host-a", fromCache = true)
        tracker.recordSummaryVerified("host-b")

        assertTrue(tracker.snapshot("host-a").reconnecting)
        assertEquals(listOf("host-b"), events.reachable)
    }

    @Test
    fun anyRealAnswerEndsReconnectingAndReportsTheHostReachable() {
        val answers = listOf<(HostSyncHealthTracker) -> Unit>(
            { it.recordHeartbeatProbeSuccess("host-a") },
            { it.recordStreamFrame("host-a") },
            { it.recordSummaryVerified("host-a") },
            { it.recordApprovalVerified("host-a") },
            { it.recordTransportState("host-a", HostTransportState.ONLINE) },
            { it.recordTargetRpcSuccess(TargetContext(hostId = "host-a", generation = 0L, requestPurpose = RequestPurpose.APPROVAL_VERIFY)) },
        )
        for (answer in answers) {
            val tracker = liveTracker()
            val events = Events(tracker)
            tracker.loseTunnel()
            answer(tracker)
            answer(tracker)
            assertFalse(tracker.snapshot("host-a").reconnecting)
            assertEquals(listOf("host-a"), events.reachable, "A host that stays reachable is reported once")
        }
    }

    @Test
    fun confirmedOfflineEndsReconnectingAndLaterFailuresDoNotRestartIt() {
        val tracker = liveTracker()
        val events = Events(tracker)
        tracker.loseTunnel()

        tracker.confirmOffline("host-a")
        tracker.loseTunnel()
        tracker.recordHostListOnlineHint("host-a")
        tracker.loseTunnel()

        assertFalse(tracker.snapshot("host-a").reconnecting)
        assertEquals(HostBusinessSyncState.UNAVAILABLE, tracker.snapshot("host-a").syncState)
        assertEquals(1, events.reconnecting.size)
        assertTrue(events.reachable.isEmpty())
    }

    @Test
    fun hostThatAnsweredIsNotConfirmedOfflineByALateCheck() {
        val tracker = liveTracker()
        tracker.loseTunnel()
        tracker.recordSummaryVerified("host-a")

        tracker.confirmOffline("host-a")

        assertEquals(HostBusinessSyncState.FRESH, tracker.snapshot("host-a").syncState)
        tracker.recordHostListOfflineHint("host-a")
        assertEquals(HostBusinessSyncState.UNAVAILABLE, tracker.snapshot("host-a").syncState)
    }

    @Test
    fun invalidSignInIsNeverShownAsReconnecting() {
        val tracker = liveTracker()
        tracker.loseTunnel()
        tracker.recordSyncFailure("host-a", reason = "auth-invalid", isAuthInvalidated = true)
        assertFalse(tracker.snapshot("host-a").reconnecting)

        tracker.loseTunnel()
        assertFalse(tracker.snapshot("host-a").reconnecting)
    }
}
