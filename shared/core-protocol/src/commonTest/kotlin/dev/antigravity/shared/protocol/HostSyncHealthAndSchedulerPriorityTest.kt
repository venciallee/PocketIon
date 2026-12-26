package dev.antigravity.shared.protocol

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HostSyncHealthAndSchedulerPriorityTest {

    @Test
    fun t18_approvalDiscoveryAndSubmissionAreNeverStarvedBySaturatedPreloadAndOrdinaryReads() = runTest {
        var nowMs = 10_000L
        val scheduler = UnifiedTaskNetworkScheduler(
            clockMs = { nowMs },
            config = SchedulerBudgetConfig(
                maxPerHostInteractive = 2,
                globalInteractiveCap = 4,
                maxPerHostBulk = 1,
                globalBulkCap = 2,
                globalOrdinaryReadCap = 3,
            ),
        )

        // Saturate Host A's bulk preload lane AND ordinary read lane with slow background requests.
        val bulkHold = CompletableDeferred<Unit>()
        val readHolds = List(3) { CompletableDeferred<Unit>() }
        val bulkEntered = CompletableDeferred<Unit>()
        val readsEntered = List(3) { CompletableDeferred<Unit>() }

        val bulkJob = async {
            scheduler.execute(
                ScheduledTaskDescriptor(
                    intent = SchedulerTaskIntent.RUNNING_INCREMENTAL_PRELOAD,
                    rpcMethod = "GetCascadeTrajectorySteps",
                    hostKey = "host-a",
                ),
            ) {
                bulkEntered.complete(Unit)
                bulkHold.await()
            }
        }
        val readJobs = readHolds.indices.map { i ->
            async {
                scheduler.execute(
                    ScheduledTaskDescriptor(
                        intent = SchedulerTaskIntent.LIST_OR_PROJECT_METADATA,
                        rpcMethod = "GetWorkspaceInfos",
                        hostKey = "host-a",
                    ),
                ) {
                    readsEntered[i].complete(Unit)
                    readHolds[i].await()
                }
            }
        }

        bulkEntered.await()
        readsEntered.forEach { it.await() }
        yield()

        // While bulk + ordinary reads are 100% saturated, P0-Sync APPROVAL_DISCOVERY_SYNC MUST acquire immediately!
        var discoveryExecuted = false
        var discoveryWaitMs = -1L
        scheduler.execute(
            ScheduledTaskDescriptor(
                intent = SchedulerTaskIntent.APPROVAL_DISCOVERY_SYNC,
                rpcMethod = "GetCascadeTrajectorySteps",
                hostKey = "host-a",
            ),
        ) { permit ->
            discoveryExecuted = true
            discoveryWaitMs = permit.queueWaitMs
        }
        assertTrue(discoveryExecuted, "Approval discovery must never starve behind saturated preloads or metadata reads")
        assertEquals(0L, discoveryWaitMs)

        // And P0-Interactive APPROVAL submission MUST also acquire immediately!
        var approvalSubmitted = false
        scheduler.execute(
            ScheduledTaskDescriptor(
                intent = SchedulerTaskIntent.APPROVAL,
                rpcMethod = "HandleCascadeUserInteraction",
                hostKey = "host-a",
            ),
        ) {
            approvalSubmitted = true
        }
        assertTrue(approvalSubmitted)

        // Clean up background holders
        bulkHold.complete(Unit)
        readHolds.forEach { it.complete(Unit) }
        bulkJob.await()
        readJobs.forEach { it.await() }

        val snap = scheduler.diagnosticsSnapshot(nowMs)
        assertTrue(snap.totalExecuted >= 6L, "Scheduler diagnostics must record real executions (never stay at 0)")
    }

    @Test
    fun hostSyncHealthInvariants_heartbeatListAndCacheNeverForgeBusinessFreshness() {
        var nowMs = 100_000L
        val tracker = HostSyncHealthTracker(clockMs = { nowMs })

        tracker.recordHostListOnlineHint("host-a")
        assertNotEquals(HostBusinessSyncState.FRESH, tracker.snapshot("host-a").syncState)
        assertNull(tracker.snapshot("host-a").lastSummaryVerifiedAt)
        assertNull(tracker.snapshot("host-a").lastApprovalVerifiedAt)

        tracker.recordHeartbeatProbeSuccess("host-a", nowMs = nowMs)
        assertNull(tracker.snapshot("host-a").lastSummaryVerifiedAt)
        assertNull(tracker.snapshot("host-a").lastApprovalVerifiedAt)

        // Cache hit ignored
        tracker.recordSummaryVerified("host-a", fromCache = true, nowMs = nowMs)
        tracker.recordApprovalVerified("host-a", fromCache = true, nowMs = nowMs)
        assertNull(tracker.snapshot("host-a").lastSummaryVerifiedAt)
        assertNull(tracker.snapshot("host-a").lastApprovalVerifiedAt)

        // Host B success never updates Host A
        tracker.recordSummaryVerified("host-b", fromCache = false, nowMs = nowMs)
        tracker.recordApprovalVerified("host-b", fromCache = false, nowMs = nowMs)
        assertEquals(HostBusinessSyncState.FRESH, tracker.snapshot("host-b").syncState)
        assertNotEquals(HostBusinessSyncState.FRESH, tracker.snapshot("host-a").syncState)

        // Auth invalidation marks host unavailable
        tracker.recordSyncFailure("host-a", reason = "auth-invalid", isAuthInvalidated = true)
        assertTrue(tracker.snapshot("host-a").authInvalidated)
        assertEquals(HostBusinessSyncState.UNAVAILABLE, tracker.snapshot("host-a").syncState)
    }

    @Test
    fun aComputerWasLastHeardWhenItLastAnsweredAnything() {
        var nowMs = 100_000L
        val tracker = HostSyncHealthTracker(clockMs = { nowMs })
        assertNull(tracker.snapshot("host-a").lastHeardAt)

        tracker.recordSummaryVerified("host-a", fromCache = false, nowMs = nowMs)
        assertEquals(100_000L, tracker.snapshot("host-a").lastHeardAt)

        nowMs = 160_000L
        tracker.recordApprovalVerified("host-a", fromCache = false, nowMs = nowMs)
        tracker.recordSyncFailure("host-a", reason = "timeout")
        assertEquals(160_000L, tracker.snapshot("host-a").lastHeardAt)
        assertNull(tracker.snapshot("host-b").lastHeardAt)
    }

    @Test
    fun singleFailedReadKeepsLiveHostFreshAndRepeatedFailureMarksItDelayed() {
        val nowMs = 1_000_000L
        val tracker = HostSyncHealthTracker(clockMs = { nowMs })
        fun state() = tracker.snapshot("host-a").syncState

        // Nothing verified yet: still syncing, not delayed.
        tracker.recordSyncStarted("host-a")
        tracker.recordSyncFailure("host-a", reason = "http-504")
        assertEquals(HostBusinessSyncState.UNKNOWN, state())

        tracker.recordStreamFrame("host-a", hasBusinessPayload = true, nowMs = nowMs)
        tracker.recordSyncStarted("host-a")
        tracker.recordSyncFailure("host-a", reason = "http-504")
        assertEquals(HostBusinessSyncState.FRESH, state())
        tracker.recordSyncStarted("host-a")
        tracker.recordSyncFailure("host-a", reason = "http-504")
        assertEquals(HostBusinessSyncState.STALE, state())

        // A host whose stream dropped, or whose evidence is old, is still reported as delayed at once.
        tracker.recordStreamFrame("host-a", hasBusinessPayload = true, nowMs = nowMs)
        tracker.recordSyncFailure("host-a", reason = "http-504", nowMs = nowMs + 600_000L)
        assertEquals(HostBusinessSyncState.DEGRADED, state())
        tracker.recordStreamFrame("host-a", hasBusinessPayload = true, nowMs = nowMs)
        tracker.recordStreamDisconnected("host-a")
        tracker.recordSyncFailure("host-a", reason = "http-504")
        assertEquals(HostBusinessSyncState.DEGRADED, state())
    }

    @Test
    fun perHostNetworkQualityIsolationPreventsHostAFailureFromDegradingHostB() {
        var nowMs = 50_000L
        val quality = AdaptiveNetworkQualityTracker(clockMs = { nowMs })

        quality.recordControlRttSample(rttMs = 60L, targetId = "host-b")
        quality.recordControlRttSample(rttMs = 70L, targetId = "host-b")
        quality.recordTunnelDegraded(nowMs = nowMs, targetId = "host-a")
        quality.recordRequestOutcome(timedOut = true, targetId = "host-a")
        quality.recordRequestOutcome(timedOut = true, targetId = "host-a")

        assertTrue(quality.isTunnelRecentlyDegraded(nowMs = nowMs, targetId = "host-a"))
        assertFalse(quality.isTunnelRecentlyDegraded(nowMs = nowMs, targetId = "host-b"))
        assertEquals(0.0, quality.currentTimeoutRate(targetId = "host-b"))
        assertTrue(quality.currentTimeoutRate(targetId = "host-a") > 0.5)
    }

    @Test
    fun backgroundApprovalDiscoveryNeverStarvesExplicitUserApprovalWrite() = runTest {
        val scheduler = UnifiedTaskNetworkScheduler(
            clockMs = { 20_000L },
            config = SchedulerBudgetConfig(
                maxPerHostInteractive = 2,
                globalInteractiveCap = 4,
            ),
        )
        val firstDiscoveryEntered = CompletableDeferred<Unit>()
        val releaseDiscovery = CompletableDeferred<Unit>()

        // Launch two concurrent background APPROVAL_DISCOVERY_SYNC catch-ups on host-a.
        val discovery1 = async {
            scheduler.execute(
                ScheduledTaskDescriptor(
                    intent = SchedulerTaskIntent.APPROVAL_DISCOVERY_SYNC,
                    rpcMethod = "GetCascadeTrajectorySteps",
                    hostKey = "host-a",
                ),
            ) {
                firstDiscoveryEntered.complete(Unit)
                releaseDiscovery.await()
            }
        }
        firstDiscoveryEntered.await()
        val discovery2 = async {
            scheduler.execute(
                ScheduledTaskDescriptor(
                    intent = SchedulerTaskIntent.APPROVAL_DISCOVERY_SYNC,
                    rpcMethod = "GetCascadeTrajectorySteps",
                    hostKey = "host-a",
                ),
            ) {
                Unit
            }
        }
        yield()

        // Explicit user APPROVAL write must immediately acquire the reserved interactive slot (0ms wait).
        var approvalExecuted = false
        var approvalWaitMs = -1L
        scheduler.execute(
            ScheduledTaskDescriptor(
                intent = SchedulerTaskIntent.APPROVAL,
                rpcMethod = "HandleCascadeUserInteraction",
                hostKey = "host-a",
            ),
        ) { permit ->
            approvalExecuted = true
            approvalWaitMs = permit.queueWaitMs
        }
        assertTrue(approvalExecuted, "Explicit user Allow write must never block behind background discovery")
        assertEquals(0L, approvalWaitMs)

        releaseDiscovery.complete(Unit)
        discovery1.await()
        discovery2.await()
    }

    @Test
    fun approvalAndCancelNeverBlockBehindSaturatedSendMessageCalls() = runTest {
        val scheduler = UnifiedTaskNetworkScheduler(
            clockMs = { 30_000L },
            config = SchedulerBudgetConfig(
                maxPerHostInteractive = 2,
                globalInteractiveCap = 4,
            ),
        )
        val send1Entered = CompletableDeferred<Unit>()
        val send2Entered = CompletableDeferred<Unit>()
        val releaseSends = CompletableDeferred<Unit>()

        val send1 = async {
            scheduler.execute(
                ScheduledTaskDescriptor(
                    intent = SchedulerTaskIntent.SEND_MESSAGE,
                    rpcMethod = "SendUserCascadeMessage",
                    hostKey = "host-slow",
                ),
            ) {
                send1Entered.complete(Unit)
                releaseSends.await()
            }
        }
        val send2 = async {
            scheduler.execute(
                ScheduledTaskDescriptor(
                    intent = SchedulerTaskIntent.SEND_MESSAGE,
                    rpcMethod = "SendUserCascadeMessage",
                    hostKey = "host-slow",
                ),
            ) {
                send2Entered.complete(Unit)
                releaseSends.await()
            }
        }
        send1Entered.await()
        send2Entered.await()
        assertTrue(scheduler.hasActiveInteractiveWritesUnsafe("host-slow"))

        // Even with maxPerHostInteractive (2) slow SEND_MESSAGE calls active, explicit APPROVAL
        // and CANCEL_OPERATION must immediately enter the reserved fast-lane with 0ms wait.
        var approvalWaitMs = -1L
        scheduler.execute(
            ScheduledTaskDescriptor(
                intent = SchedulerTaskIntent.APPROVAL,
                rpcMethod = "HandleCascadeUserInteraction",
                hostKey = "host-slow",
            ),
        ) { permit ->
            approvalWaitMs = permit.queueWaitMs
        }
        assertEquals(0L, approvalWaitMs, "Explicit APPROVAL must never queue behind slow SendUserCascadeMessage")

        var cancelWaitMs = -1L
        scheduler.execute(
            ScheduledTaskDescriptor(
                intent = SchedulerTaskIntent.CANCEL_OPERATION,
                rpcMethod = "CancelCascadeInvocation",
                hostKey = "host-slow",
            ),
        ) { permit ->
            cancelWaitMs = permit.queueWaitMs
        }
        assertEquals(0L, cancelWaitMs, "Explicit CANCEL_OPERATION must never queue behind slow SendUserCascadeMessage")

        releaseSends.complete(Unit)
        send1.await()
        send2.await()
        assertFalse(scheduler.hasActiveInteractiveWritesUnsafe("host-slow"))
    }
}
