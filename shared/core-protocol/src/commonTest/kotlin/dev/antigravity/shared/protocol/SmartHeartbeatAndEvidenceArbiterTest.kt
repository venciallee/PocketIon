package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Deterministic virtual-clock regression suite covering all 9 counterexample scenarios from
 * the SmartHeartbeat & Unified Connection Evidence Arbiter specification.
 */
class SmartHeartbeatAndEvidenceArbiterTest {

    private class VirtualClock(var nowMs: Long = 1_000_000L) {
        fun advanceSec(seconds: Long) {
            nowMs += seconds * 1_000L
        }
    }

    @Test
    fun repeatedUnaryTimeoutsRequestOneExactProbeDespiteFreshFrames() = runTest {
        val clock = VirtualClock()
        val arbiter = SmartHeartbeatCoordinator(clockMs = { clock.nowMs })
        val generation = arbiter.currentGeneration
        fun due() = arbiter.evaluateNextSchedule(
            "a", RemoteConnectionChannel.CLOUD_RELAY, HeartbeatNetworkProfile.NORMAL_WIFI,
            isMeteredOrConstrained = false, isLowPowerMode = false, isStreamHealthy = true,
        ).shouldProbeTargetLiveness
        fun miss() = arbiter.recordUnaryTimeout("a", generation, clock.nowMs)
        arbiter.recordTargetBusinessEvidence("a")
        clock.advanceSec(1)
        miss()
        assertFalse(due())
        miss()
        arbiter.recordTargetBusinessEvidence("a", kind = ConnectionEvidenceKind.TARGET_STREAM_FRAME)
        arbiter.recordTargetBusinessEvidence("b")
        assertTrue(due())
        assertFalse(arbiter.shouldBypassFreshEvidenceReuse("b"))
        assertEquals(DeviceHealthState.ONLINE, arbiter.hostSnapshot("a").healthState)
        arbiter.coalesceProbe("a", ProbeStrength.STRONG_E2E) { true }
        assertFalse(due())
        clock.advanceSec(1)
        arbiter.recordTargetBusinessEvidence("a")
        assertFalse(arbiter.hasUnaryStall("a"))
        arbiter.advanceGeneration("switched")
        miss()
        miss()
        assertFalse(arbiter.hasUnaryStall("a"))
        arbiter.close()
    }

    // -------------------------------------------------------------------------
    // Scenario 1: Same Desktop emits valid messages every 3s for 5 minutes ->
    // 0 extra target liveness probes, Relay list updates on its own clock,
    // learning success count stays 0 (no inflation from passive traffic).
    // -------------------------------------------------------------------------
    @Test
    fun scenario1_passiveMessagesEvery3sFor5Minutes_zeroExtraTargetProbesAndIndependentRelayList() {
        val clock = VirtualClock(10_000L)
        val arbiter = SmartHeartbeatCoordinator(clockMs = { clock.nowMs })
        val hostId = "demo-desktop-1"

        arbiter.recordTargetBusinessEvidence(
            hostId = hostId,
            kind = ConnectionEvidenceKind.TARGET_STREAM_FRAME,
            nowMs = clock.nowMs,
        )
        arbiter.recordRelayListEvidence(
            reachableHostIds = setOf(hostId),
            nowMs = clock.nowMs,
        )

        var targetLivenessProbes = 0
        var relayListRefreshes = 0

        // Simulate 5 minutes (300s) with valid Desktop messages arriving every 3s.
        for (sec in 3L..300L step 3L) {
            clock.advanceSec(3L)
            arbiter.recordTargetBusinessEvidence(
                hostId = hostId,
                kind = ConnectionEvidenceKind.TARGET_STREAM_FRAME,
                nowMs = clock.nowMs,
            )
            val decision = arbiter.evaluateNextSchedule(
                hostId = hostId,
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                networkProfile = HeartbeatNetworkProfile.GOOD_WIFI,
                isMeteredOrConstrained = false,
                isLowPowerMode = false,
                isStreamHealthy = true,
                activityProfile = ActivitySilenceProfile.ACTIVE_RUNNING_OR_WAITING,
                isHostPickerOpen = true,
                nowMs = clock.nowMs,
            )
            if (decision.shouldProbeTargetLiveness) {
                targetLivenessProbes += 1
            }
            if (decision.shouldRefreshRelayList) {
                relayListRefreshes += 1
                arbiter.recordRelayListEvidence(
                    reachableHostIds = setOf(hostId),
                    nowMs = clock.nowMs,
                )
            }
            // Even if a caller mistakenly tried to record passive traffic as an idle probe outcome,
            // elapsedSinceLastRealEvidenceMs (0ms) < requiredIdleWindowMs prevents inflation.
            arbiter.recordIdleProbeOutcome(
                hostId = hostId,
                profile = HeartbeatNetworkProfile.GOOD_WIFI,
                isMeteredOrConstrained = false,
                isSuccess = true,
                elapsedSinceLastRealEvidenceMs = 0L,
                requiredIdleWindowMs = decision.effectiveIntervalSec * 1_000L,
            )
        }

        val bucket = arbiter.learningBucket(
            arbiter.learningBucketKey(hostId, HeartbeatNetworkProfile.GOOD_WIFI, false),
        )
        assertEquals(0, targetLivenessProbes, "Passive traffic must suppress all extra target E2E probes")
        assertTrue(relayListRefreshes >= 15, "Relay list must continue updating on its independent 15s clock (got $relayListRefreshes)")
        assertEquals(0, bucket.totalLearningSuccesses, "Passive traffic must NEVER inflate interval learning counts")
        assertTrue(arbiter.skippedPassiveCount > 0, "Diagnostics must record passive skips")
    }

    // -------------------------------------------------------------------------
    // Scenario 2: Success on another Desktop or Direct Cloud must NOT recover
    // a failing Desktop or clear its Retry-After; cache hits and headers-only
    // responses are never counted as E2E evidence.
    // -------------------------------------------------------------------------
    @Test
    fun scenario2_crossHostDirectCloudAndCacheHitsNeverCrossContaminateOrClearRetryAfter() {
        val clock = VirtualClock(50_000L)
        val arbiter = SmartHeartbeatCoordinator(clockMs = { clock.nowMs })
        val failingHost = "demo-desktop-a"
        val healthyPeer = "demo-desktop-b"

        arbiter.recordTargetBusinessEvidence(hostId = failingHost, nowMs = clock.nowMs)
        val retryDeadlineMs = clock.nowMs + 25_000L
        arbiter.recordRetryAfter(hostId = failingHost, retryAfterMs = 25_000L, nowMs = clock.nowMs)
        val stateAfterStrike1 = arbiter.recordTargetFailure(
            hostId = failingHost,
            isStrongAnomaly = false,
            nowMs = clock.nowMs,
        )
        assertEquals(DeviceHealthState.NOT_RESPONDING, stateAfterStrike1)
        val seqBeforeOtherTraffic = arbiter.currentEvidenceSeq(failingHost)

        // Peer Desktop succeeds & Direct Cloud succeeds & Relay List succeeds.
        clock.advanceSec(2L)
        arbiter.recordTargetBusinessEvidence(hostId = healthyPeer, nowMs = clock.nowMs)
        arbiter.recordDirectCloudEvidence(success = true, nowMs = clock.nowMs)
        arbiter.recordRelayListEvidence(reachableHostIds = setOf(failingHost, healthyPeer), nowMs = clock.nowMs)

        // Cache hit and stream headers-only on failingHost must be rejected.
        assertNull(
            arbiter.recordTargetBusinessEvidence(
                hostId = failingHost,
                isCacheHit = true,
                nowMs = clock.nowMs,
            ),
        )
        assertNull(
            arbiter.recordTargetBusinessEvidence(
                hostId = failingHost,
                kind = ConnectionEvidenceKind.TARGET_STREAM_FRAME,
                isHeadersOnly = true,
                nowMs = clock.nowMs,
            ),
        )

        val snapA = arbiter.hostSnapshot(failingHost)
        assertEquals(DeviceHealthState.NOT_RESPONDING, snapA.healthState)
        assertEquals(seqBeforeOtherTraffic, snapA.evidenceSeq)
        assertEquals(retryDeadlineMs, arbiter.retryAfterUntilMs(failingHost))
        assertEquals(DeviceHealthState.ONLINE, arbiter.hostSnapshot(healthyPeer).healthState)
    }

    // -------------------------------------------------------------------------
    // Scenario 3: Probe A starts -> Business B succeeds -> Probe A times out ->
    // older failing probe cannot overwrite healthy state or reset healthy pool.
    // -------------------------------------------------------------------------
    @Test
    fun scenario3_olderProbeTimeoutAfterNewerBusinessSuccessIsRejected() {
        val clock = VirtualClock(100_000L)
        val arbiter = SmartHeartbeatCoordinator(clockMs = { clock.nowMs })
        val hostId = "demo-desktop-race"

        val gen = arbiter.currentGeneration
        val seqAtProbeAStart = arbiter.recordTargetBusinessEvidence(hostId = hostId, nowMs = clock.nowMs)!!

        // Business RPC B succeeds while Probe A is still in flight.
        clock.advanceSec(1L)
        val seqAfterBusinessB = arbiter.recordTargetBusinessEvidence(
            hostId = hostId,
            kind = ConnectionEvidenceKind.TARGET_SEND_ACK,
            nowMs = clock.nowMs,
        )!!
        assertTrue(seqAfterBusinessB > seqAtProbeAStart)

        // Probe A finishes later with a timeout/failure carrying its older sequence number.
        clock.advanceSec(4L)
        assertFalse(arbiter.isEvidenceFailureCurrent(hostId, gen, seqAtProbeAStart))
        val resultingState = arbiter.recordTargetFailure(
            hostId = hostId,
            generation = gen,
            startedAtSeq = seqAtProbeAStart,
            isStrongAnomaly = true,
            isConfirmedUnregistered = true,
            nowMs = clock.nowMs,
        )

        assertEquals(DeviceHealthState.ONLINE, resultingState)
        assertEquals(DeviceHealthState.ONLINE, arbiter.hostSnapshot(hostId).healthState)
        assertEquals(1, arbiter.staleRejectedCount)
    }

    // -------------------------------------------------------------------------
    // Scenario 4: Concurrent probes coalesce per (host, generation, strength);
    // weak probes never satisfy strong callers; cancelling one waiter does not
    // cancel other waiters awaiting the same probe.
    // -------------------------------------------------------------------------
    @Test
    fun scenario4_inFlightProbeCoalescingWeakStrongSeparationAndCancelIsolation() = runTest {
        val arbiter = SmartHeartbeatCoordinator(probeScope = backgroundScope)
        val hostId = "demo-desktop-coalesce"
        val strongGate = CompletableDeferred<Unit>()
        val weakGate = CompletableDeferred<Unit>()
        var strongExecutions = 0
        var weakExecutions = 0

        // 3 concurrent STRONG_E2E callers (heartbeat + refresh + chat open) + 1 WEAK_LIST caller.
        val waiter1 = async {
            arbiter.coalesceProbe(hostId, ProbeStrength.STRONG_E2E) {
                strongExecutions += 1
                strongGate.await()
                "strong-ok"
            }
        }
        val waiter2 = async {
            arbiter.coalesceProbe(hostId, ProbeStrength.STRONG_E2E) {
                strongExecutions += 1
                strongGate.await()
                "strong-ok"
            }
        }
        val waiter3 = async {
            arbiter.coalesceProbe(hostId, ProbeStrength.STRONG_E2E) {
                strongExecutions += 1
                strongGate.await()
                "strong-ok"
            }
        }
        val weakCaller = async {
            arbiter.coalesceProbe(hostId, ProbeStrength.WEAK_LIST) {
                weakExecutions += 1
                weakGate.await()
                "weak-ok"
            }
        }

        delay(20L)
        // Cancel waiter1 while the shared strong probe is still running.
        waiter1.cancelAndJoin()

        strongGate.complete(Unit)
        weakGate.complete(Unit)

        assertEquals("strong-ok", waiter2.await())
        assertEquals("strong-ok", waiter3.await())
        assertEquals("weak-ok", weakCaller.await())
        assertEquals(1, strongExecutions, "All 3 concurrent STRONG_E2E callers must share 1 underlying probe")
        assertEquals(1, weakExecutions, "WEAK_LIST must stay strictly separate from STRONG_E2E")
        assertEquals(2, arbiter.coalescedProbeCount)
    }

    // -------------------------------------------------------------------------
    // Scenario 5: Bulk history timeout & stream first-frame timeout must NOT
    // pollute learning or flip healthy Desktop offline; stream-only pool reset
    // scope is preserved; genuine non-bulk E2E failures still recover.
    // -------------------------------------------------------------------------
    @Test
    fun scenario5_bulkHistoryAndStreamFirstFrameTimeoutsDoNotPolluteHostOrLearning() {
        val clock = VirtualClock(200_000L)
        val arbiter = SmartHeartbeatCoordinator(clockMs = { clock.nowMs })
        val hostId = "demo-desktop-bulk"
        val profile = HeartbeatNetworkProfile.GOOD_WIFI

        arbiter.recordTargetBusinessEvidence(hostId = hostId, nowMs = clock.nowMs)

        // Bulk history timeout + 429 rate-limit + stream-only pool reset (unary untouched).
        arbiter.recordTargetFailure(hostId = hostId, isBulkOrPreload = true, nowMs = clock.nowMs)
        arbiter.recordTargetFailure(hostId = hostId, isRateLimit429 = true, retryAfterMs = 10_000L, nowMs = clock.nowMs)
        arbiter.recordIdleProbeOutcome(
            hostId = hostId,
            profile = profile,
            isMeteredOrConstrained = false,
            isSuccess = false,
            elapsedSinceLastRealEvidenceMs = 30_000L,
            requiredIdleWindowMs = 30_000L,
            isExcludedSample = true,
        )
        arbiter.recordPoolReset(
            reason = "summary_stream_first_frame_timeout",
            includeUnary = false,
            includeStreaming = true,
            hostId = hostId,
        )

        val snap = arbiter.hostSnapshot(hostId)
        val bucket = arbiter.learningBucket(arbiter.learningBucketKey(hostId, profile, false))
        assertEquals(DeviceHealthState.ONLINE, snap.healthState)
        assertEquals("stream", snap.lastPoolResetScope)
        assertEquals(0, bucket.totalLearningFailures, "Excluded bulk/429/stream samples must not pollute learning")

        // Genuine non-bulk E2E failure still transitions NOT_RESPONDING -> OFFLINE on strike 2.
        assertEquals(DeviceHealthState.NOT_RESPONDING, arbiter.recordTargetFailure(hostId = hostId, nowMs = clock.nowMs))
        assertEquals(DeviceHealthState.OFFLINE, arbiter.recordTargetFailure(hostId = hostId, nowMs = clock.nowMs))
    }

    // -------------------------------------------------------------------------
    // Scenario 6: Relay reports CONNECTED while Desktop unresponsive, then
    // INSTANCE_NOT_REGISTERED -> enters NOT_RESPONDING, bypasses 120s reuse,
    // confirms OFFLINE, and verifies recovery priority order.
    // -------------------------------------------------------------------------
    @Test
    fun scenario6_relayConnectedWithUnresponsiveDesktopAndStrongAnomalyBypass() {
        val clock = VirtualClock(300_000L)
        val arbiter = SmartHeartbeatCoordinator(clockMs = { clock.nowMs })
        val hostId = "demo-desktop-stuck"

        arbiter.recordTargetBusinessEvidence(hostId = hostId, nowMs = clock.nowMs)
        arbiter.recordRelayListEvidence(reachableHostIds = setOf(hostId), nowMs = clock.nowMs)
        assertFalse(arbiter.shouldBypassFreshEvidenceReuse(hostId))

        // Strong anomaly arrives only 5s after last success (well inside 120s window).
        clock.advanceSec(5L)
        val afterAnomaly = arbiter.recordTargetFailure(
            hostId = hostId,
            isStrongAnomaly = true,
            isConfirmedUnregistered = false,
            nowMs = clock.nowMs,
        )
        assertEquals(DeviceHealthState.NOT_RESPONDING, afterAnomaly)
        assertTrue(
            arbiter.shouldBypassFreshEvidenceReuse(hostId),
            "Strong anomaly must bypass 120s fresh-evidence reuse for immediate E2E verification",
        )

        val decision = arbiter.evaluateNextSchedule(
            hostId = hostId,
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            networkProfile = HeartbeatNetworkProfile.GOOD_WIFI,
            isMeteredOrConstrained = false,
            isLowPowerMode = false,
            isStreamHealthy = true,
            nowMs = clock.nowMs,
        )
        assertEquals(HeartbeatDecisionKind.PROBE_TARGET_E2E, decision.kind)
        assertEquals(ProbeSource.ANOMALY, decision.probeSource)
        assertEquals(0L, decision.nextDelayMs)

        // Confirmed unregistered -> OFFLINE; recovery priority order matches spec.
        val confirmedOffline = arbiter.recordTargetFailure(
            hostId = hostId,
            isStrongAnomaly = true,
            isConfirmedUnregistered = true,
            nowMs = clock.nowMs,
        )
        assertEquals(DeviceHealthState.OFFLINE, confirmedOffline)
        assertEquals(
            listOf(
                RecoveryPriorityStage.TARGET_AND_PENDING_APPROVALS,
                RecoveryPriorityStage.ACTIVE_CHAT,
                RecoveryPriorityStage.SUMMARIES,
                RecoveryPriorityStage.PEER_HOSTS,
                RecoveryPriorityStage.BACKGROUND_PRELOADS,
            ),
            SmartHeartbeatCoordinator.recoveryPriorityOrder(),
        )
    }

    // -------------------------------------------------------------------------
    // Scenario 7: Internal Feature Flag rollback (enableAdaptiveHeartbeat = false)
    // reverts ONLY interval learning to fixed baseline while preserving passive
    // deferral, 4-evidence isolation, generation isolation, Clock 3 session
    // watchdog, and anonymized diagnostics.
    // -------------------------------------------------------------------------
    @Test
    fun scenario7_featureFlagRollbackPreservesPassiveDeferralIsolationAndClock3() {
        val clock = VirtualClock(400_000L)
        var adaptiveFlag = true
        val arbiter = SmartHeartbeatCoordinator(
            clockMs = { clock.nowMs },
            adaptiveEnabledProvider = { adaptiveFlag },
        )
        val rawHostId = "secret-real-workstation-uuid-9999"
        val profile = HeartbeatNetworkProfile.GOOD_WIFI

        arbiter.recordTargetBusinessEvidence(hostId = rawHostId, nowMs = clock.nowMs)
        arbiter.recordRelayListEvidence(reachableHostIds = setOf(rawHostId), nowMs = clock.nowMs)

        // Learn interval up from 30s -> 45s -> 60s.
        repeat(6) {
            arbiter.recordIdleProbeOutcome(
                hostId = rawHostId,
                profile = profile,
                isMeteredOrConstrained = false,
                isSuccess = true,
                elapsedSinceLastRealEvidenceMs = 60_000L,
                requiredIdleWindowMs = 30_000L,
            )
        }
        val adaptiveDecision = arbiter.evaluateNextSchedule(
            hostId = rawHostId,
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            networkProfile = profile,
            isMeteredOrConstrained = false,
            isLowPowerMode = false,
            isStreamHealthy = true,
            activityProfile = ActivitySilenceProfile.GENERAL_IDLE,
            nowMs = clock.nowMs,
        )
        assertEquals(60, adaptiveDecision.learnedIntervalSec)
        assertEquals(60, adaptiveDecision.effectiveIntervalSec)

        // Flip internal rollback flag OFF -> effective interval immediately returns to fixed 30s baseline.
        adaptiveFlag = false
        clock.advanceSec(5L)
        val rolledBackDecision = arbiter.evaluateNextSchedule(
            hostId = rawHostId,
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            networkProfile = profile,
            isMeteredOrConstrained = false,
            isLowPowerMode = false,
            isStreamHealthy = true,
            activityProfile = ActivitySilenceProfile.GENERAL_IDLE,
            nowMs = clock.nowMs,
        )
        assertEquals(30, rolledBackDecision.effectiveIntervalSec, "Flag OFF must revert to fixed baseline interval")
        assertEquals(
            HeartbeatDecisionKind.SKIP_PASSIVE_FRESH,
            rolledBackDecision.kind,
            "Flag OFF must still preserve passive heartbeat deferral",
        )

        // Clock 3: active Running chat stalls for 31s while host RPCs stay fresh -> triggers session sync verify!
        arbiter.recordActiveChatProgress("cas-running-1", nowMs = clock.nowMs)
        clock.advanceSec(31L)
        arbiter.recordTargetBusinessEvidence(hostId = rawHostId, nowMs = clock.nowMs)
        arbiter.recordRelayListEvidence(reachableHostIds = setOf(rawHostId), nowMs = clock.nowMs)
        val stallDecision = arbiter.evaluateNextSchedule(
            hostId = rawHostId,
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            networkProfile = profile,
            isMeteredOrConstrained = false,
            isLowPowerMode = false,
            isStreamHealthy = true,
            activityProfile = ActivitySilenceProfile.ACTIVE_RUNNING_OR_WAITING,
            hasActiveRunningChat = true,
            activeChatId = "cas-running-1",
            nowMs = clock.nowMs,
        )
        assertEquals(HeartbeatDecisionKind.VERIFY_ACTIVE_SESSION_STALL, stallDecision.kind)
        assertTrue(stallDecision.shouldVerifySessionSync)

        // Anonymized diagnostics check: must contain h#<8-hex> and adaptive=off, NEVER raw host string!
        val diagLine = arbiter.formatDiagnosticsLine(rawHostId, nowMs = clock.nowMs)
        assertTrue(diagLine.contains("adaptive=off"), diagLine)
        assertTrue(diagLine.contains("host=h#"), diagLine)
        assertFalse(diagLine.contains(rawHostId), "Diagnostics must never leak raw host identifiers: $diagLine")
    }

    // -------------------------------------------------------------------------
    // Scenario 8: Network switch Wi-Fi -> NoNetwork -> Cellular, background
    // suspend/resume (0 missed-heartbeat burst), auth expired isolation.
    // -------------------------------------------------------------------------
    @Test
    fun scenario8_networkSwitchBackgroundSuspendResumeAndAuthIsolation() {
        val clock = VirtualClock(500_000L)
        val arbiter = SmartHeartbeatCoordinator(clockMs = { clock.nowMs })
        val hostId = "demo-desktop-net"

        arbiter.recordTargetBusinessEvidence(hostId = hostId, nowMs = clock.nowMs)
        val genWifi = arbiter.currentGeneration

        // Phone loses network: paused with NO_NETWORK, Desktop health NOT misattributed offline.
        arbiter.recordNetworkPath(isReachable = false, nowMs = clock.nowMs)
        assertEquals(DeviceHealthState.ONLINE, arbiter.hostSnapshot(hostId).healthState)
        val noNetDecision = arbiter.evaluateNextSchedule(
            hostId = hostId,
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            networkProfile = HeartbeatNetworkProfile.NORMAL_WIFI,
            isMeteredOrConstrained = false,
            isLowPowerMode = false,
            isStreamHealthy = true,
            nowMs = clock.nowMs,
        )
        assertEquals(HeartbeatDecisionKind.PAUSED_NO_NETWORK, noNetDecision.kind)

        // Switch to Cellular -> advances generation, rejecting stale Wi-Fi failures.
        clock.advanceSec(10L)
        val genCellular = arbiter.recordNetworkPath(isReachable = true, interfaceChanged = true, nowMs = clock.nowMs)
        assertNotEquals(genWifi, genCellular)
        arbiter.recordTargetFailure(hostId = hostId, generation = genWifi, isConfirmedUnregistered = true, nowMs = clock.nowMs)
        assertEquals(DeviceHealthState.ONLINE, arbiter.hostSnapshot(hostId).healthState)

        // Long background suspend (10 minutes) -> 0 active heartbeats; resume recomputes single clean deadline.
        arbiter.setSuspended(true, nowMs = clock.nowMs)
        clock.advanceSec(600L)
        val suspendedDecision = arbiter.evaluateNextSchedule(
            hostId = hostId,
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            networkProfile = HeartbeatNetworkProfile.CELLULAR,
            isMeteredOrConstrained = true,
            isLowPowerMode = false,
            isStreamHealthy = true,
            nowMs = clock.nowMs,
        )
        assertEquals(HeartbeatDecisionKind.PAUSED_SUSPENDED, suspendedDecision.kind)
        assertEquals(Long.MAX_VALUE, suspendedDecision.nextDelayMs)

        arbiter.setSuspended(false, nowMs = clock.nowMs)
        arbiter.recordRelayListEvidence(generation = genCellular, reachableHostIds = setOf(hostId), nowMs = clock.nowMs)
        val resumedDecision = arbiter.evaluateNextSchedule(
            hostId = hostId,
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            networkProfile = HeartbeatNetworkProfile.CELLULAR,
            isMeteredOrConstrained = true,
            isLowPowerMode = false,
            isStreamHealthy = true,
            activityProfile = ActivitySilenceProfile.GENERAL_IDLE,
            nowMs = clock.nowMs,
        )
        assertEquals(
            HeartbeatDecisionKind.SKIP_PASSIVE_FRESH,
            resumedDecision.kind,
            "Resume must recompute next deadline from monotonic clock without replaying missed heartbeats",
        )

        // Auth expired pauses Cloud Relay cleanly without flipping Desktop offline.
        arbiter.recordTargetFailure(hostId = hostId, generation = genCellular, isAuthError = true, nowMs = clock.nowMs)
        val authDecision = arbiter.evaluateNextSchedule(
            hostId = hostId,
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            networkProfile = HeartbeatNetworkProfile.CELLULAR,
            isMeteredOrConstrained = true,
            isLowPowerMode = false,
            isStreamHealthy = true,
            nowMs = clock.nowMs,
        )
        assertEquals(HeartbeatDecisionKind.PAUSED_AUTH_EXPIRED, authDecision.kind)
        assertEquals(DeviceHealthState.ONLINE, arbiter.hostSnapshot(hostId).healthState)
    }

    // -------------------------------------------------------------------------
    // Scenario 9: Mars-inspired learning lifecycle — stable idle (+15s per 3
    // successes up to cap), weak network backoff (2 failures -> lastStable/half
    // >= min), low power, real offline stops learning + 2/4/8/16/32/60s backoff.
    // -------------------------------------------------------------------------
    @Test
    fun scenario9_marsLearningStepUpBackoffLowPowerAndOfflineStopLearning() {
        val clock = VirtualClock(600_000L)
        val arbiter = SmartHeartbeatCoordinator(clockMs = { clock.nowMs })
        val hostId = "demo-desktop-learn"
        val profile = HeartbeatNetworkProfile.NORMAL_WIFI // init=30, min=15, max=120
        val key = arbiter.learningBucketKey(hostId, profile, false)

        arbiter.recordTargetBusinessEvidence(hostId = hostId, nowMs = clock.nowMs)
        assertEquals(30, arbiter.learningBucket(key).learnedIntervalSec)

        // 3 consecutive valid idle successes -> 30s -> 45s.
        repeat(3) {
            arbiter.recordIdleProbeOutcome(hostId, profile, false, true, 30_000L, 30_000L)
        }
        assertEquals(45, arbiter.learningBucket(key).learnedIntervalSec)
        assertEquals(30, arbiter.learningBucket(key).lastStableIntervalSec)

        // Step up all the way to Normal Wi-Fi cap (120s).
        repeat(30) {
            arbiter.recordIdleProbeOutcome(hostId, profile, false, true, 120_000L, 45_000L)
        }
        assertEquals(120, arbiter.learningBucket(key).learnedIntervalSec)

        // 2 consecutive valid idle failures -> reverts to lastStable (105s), then halves down to min (15s).
        arbiter.recordIdleProbeOutcome(hostId, profile, false, false, 120_000L, 120_000L)
        assertEquals(120, arbiter.learningBucket(key).learnedIntervalSec, "Single failure must not back off yet")
        arbiter.recordIdleProbeOutcome(hostId, profile, false, false, 120_000L, 120_000L)
        assertEquals(105, arbiter.learningBucket(key).learnedIntervalSec)

        repeat(20) {
            arbiter.recordIdleProbeOutcome(hostId, profile, false, false, 120_000L, 15_000L)
        }
        assertEquals(15, arbiter.learningBucket(key).learnedIntervalSec, "Backoff must clamp at profile minSec")

        // Activity silence ceiling overrides larger learned interval during active Running/Waiting.
        val activeCapped = arbiter.evaluateNextSchedule(
            hostId = hostId,
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            networkProfile = HeartbeatNetworkProfile.GOOD_WIFI,
            isMeteredOrConstrained = false,
            isLowPowerMode = true,
            isStreamHealthy = true,
            activityProfile = ActivitySilenceProfile.ACTIVE_RUNNING_OR_WAITING,
            nowMs = clock.nowMs,
        )
        assertEquals(30, activeCapped.effectiveIntervalSec)

        // Real OFFLINE stops interval learning and enters exponential backoff schedule.
        arbiter.recordTargetFailure(hostId = hostId, isStrongAnomaly = true, isConfirmedUnregistered = true, nowMs = clock.nowMs)
        val failCountAtOffline = arbiter.learningBucket(key).totalLearningFailures
        arbiter.recordIdleProbeOutcome(hostId, profile, false, false, 30_000L, 15_000L)
        assertEquals(failCountAtOffline, arbiter.learningBucket(key).totalLearningFailures, "Offline host must stop learning")

        val backoffDecision = arbiter.evaluateNextSchedule(
            hostId = hostId,
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            networkProfile = profile,
            isMeteredOrConstrained = false,
            isLowPowerMode = false,
            isStreamHealthy = false,
            nowMs = clock.nowMs,
        )
        assertEquals(HeartbeatDecisionKind.WAIT_OFFLINE_BACKOFF, backoffDecision.kind)
        assertTrue(backoffDecision.nextDelayMs in 1_000L..3_000L, "Attempt 0 backoff should be ~2s jittered")
    }
}
