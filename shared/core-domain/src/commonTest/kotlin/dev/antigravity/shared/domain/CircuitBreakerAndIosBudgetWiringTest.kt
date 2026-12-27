package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.NoopNetworkReachabilityMonitor
import dev.antigravity.shared.platform.StaticPowerStateProvider
import dev.antigravity.shared.protocol.AdaptiveCongestionController
import dev.antigravity.shared.protocol.AdaptiveNetworkQualityTracker
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.CongestionSignals
import dev.antigravity.shared.protocol.HostCircuitState
import dev.antigravity.shared.protocol.NetworkQualityTier
import dev.antigravity.shared.protocol.RelayInstanceInfo
import dev.antigravity.shared.protocol.RelayInstanceStatus
import dev.antigravity.shared.protocol.SmartHeartbeatCoordinator
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class CircuitBreakerAndIosBudgetWiringTest {

    private class VirtualClock(var nowMs: Long = 1_000_000L) {
        fun advance(ms: Long) {
            nowMs += ms
        }
    }

    @Test
    fun hostACircuitLifecycleSheddingOpenHalfOpenCoalescedProbeWhileHostBAndCloudStayHealthy() = runTest {
        withContext(Dispatchers.Default) {
            val clock = VirtualClock(1_000_000L)
            val arbiter = SmartHeartbeatCoordinator(
                clockMs = { clock.nowMs },
                jitterFactorProvider = { 1.0 },
            )
            val hostA = "demo-mac-a"
            val hostB = "demo-mac-b"

            // Baseline: Host A, Host B, and Direct Cloud are all healthy.
            arbiter.recordTargetBusinessEvidence(hostA, nowMs = clock.nowMs)
            arbiter.recordTargetBusinessEvidence(hostB, nowMs = clock.nowMs)
            arbiter.recordDirectCloudEvidence(success = true, nowMs = clock.nowMs)
            assertEquals(HostCircuitState.HEALTHY, arbiter.effectiveCircuitState(hostA, clock.nowMs))
            assertTrue(arbiter.shouldAdmitRequest(hostA, isInteractiveOrEssential = true, nowMs = clock.nowMs))
            assertTrue(arbiter.shouldAdmitRequest(hostA, isInteractiveOrEssential = false, nowMs = clock.nowMs))

            // 1st independent failure on Host A -> SHEDDING (interactive allowed, auxiliary shed).
            val gen = arbiter.currentGeneration
            val seqA = arbiter.currentEvidenceSeq(hostA)
            arbiter.recordTargetFailure(
                hostId = hostA,
                generation = gen,
                startedAtSeq = seqA,
                requestId = "req-a-1",
                failureStartedAtMs = clock.nowMs,
                nowMs = clock.nowMs,
            )
            assertEquals(HostCircuitState.SHEDDING, arbiter.effectiveCircuitState(hostA, clock.nowMs))
            assertTrue(arbiter.shouldAdmitRequest(hostA, isInteractiveOrEssential = true, nowMs = clock.nowMs))
            assertFalse(
                arbiter.shouldAdmitRequest(hostA, isInteractiveOrEssential = false, nowMs = clock.nowMs),
                "SHEDDING must pause auxiliary/speculative traffic for Host A",
            )
            // Peer Host B stays 100% unaffected.
            assertEquals(HostCircuitState.HEALTHY, arbiter.effectiveCircuitState(hostB, clock.nowMs))
            assertTrue(arbiter.shouldAdmitRequest(hostB, isInteractiveOrEssential = false, nowMs = clock.nowMs))

            // 2nd independent failure on Host A -> CIRCUIT_OPEN (2s backoff), zero auxiliary traffic.
            val oldFailureStartedAtMs = clock.nowMs
            arbiter.recordTargetFailure(
                hostId = hostA,
                generation = gen,
                startedAtSeq = seqA,
                requestId = "req-a-2",
                failureStartedAtMs = oldFailureStartedAtMs,
                nowMs = clock.nowMs,
            )
            assertEquals(HostCircuitState.CIRCUIT_OPEN, arbiter.effectiveCircuitState(hostA, clock.nowMs))
            assertFalse(arbiter.shouldAdmitRequest(hostA, isInteractiveOrEssential = false, nowMs = clock.nowMs))
            assertFalse(arbiter.shouldAdmitRequest(hostA, isInteractiveOrEssential = true, nowMs = clock.nowMs))
            // Anonymized diagnostics include circuit=circuit-open without leaking raw host ID.
            val diagOpen = arbiter.formatDiagnosticsLine(hostA, nowMs = clock.nowMs)
            assertTrue(diagOpen.contains("circuit=circuit-open"), diagOpen)
            assertFalse(diagOpen.contains(hostA), "Diagnostics must remain anonymized: $diagOpen")

            // Host B & Direct Cloud stay 100% healthy while Host A circuit is open!
            assertEquals(HostCircuitState.HEALTHY, arbiter.effectiveCircuitState(hostB, clock.nowMs))
            assertTrue(arbiter.shouldAdmitRequest(hostB, isInteractiveOrEssential = true, nowMs = clock.nowMs))
            assertTrue(arbiter.shouldAdmitRequest(hostB, isInteractiveOrEssential = false, nowMs = clock.nowMs))

            // Cooldown expiry (2s) -> HALF_OPEN: auxiliary still blocked, max 1 coalesced E2E probe admitted.
            clock.advance(2_000L)
            assertEquals(HostCircuitState.HALF_OPEN, arbiter.effectiveCircuitState(hostA, clock.nowMs))
            assertFalse(arbiter.shouldAdmitRequest(hostA, isInteractiveOrEssential = false, nowMs = clock.nowMs))
            assertTrue(arbiter.shouldAdmitRequest(hostA, isInteractiveOrEssential = true, nowMs = clock.nowMs))

            val probeGate = CompletableDeferred<Unit>()
            val probeStarted = CompletableDeferred<Unit>()
            var wireProbeCalls = 0
            val p1 = async {
                arbiter.coalesceHalfOpenProbe(hostA, nowMs = clock.nowMs) {
                    wireProbeCalls += 1
                    probeStarted.complete(Unit)
                    probeGate.await()
                    "probe-ok"
                }
            }
            probeStarted.await()
            // While half-open probe is in flight, additional non-coalesced admission is denied and siblings share p1.
            assertFalse(arbiter.shouldAdmitRequest(hostA, isInteractiveOrEssential = true, nowMs = clock.nowMs))
            val p2 = async {
                arbiter.coalesceHalfOpenProbe(hostA, nowMs = clock.nowMs) {
                    wireProbeCalls += 1
                    "should-not-run"
                }
            }
            val p3 = async {
                arbiter.coalesceHalfOpenProbe(hostA, nowMs = clock.nowMs) {
                    wireProbeCalls += 1
                    "should-not-run-2"
                }
            }
            delay(30L)
            probeGate.complete(Unit)
            assertEquals("probe-ok", p1.await())
            assertEquals("probe-ok", p2.await())
            assertEquals("probe-ok", p3.await())
            assertEquals(1, wireProbeCalls, "HALF_OPEN must emit at most 1 coalesced real target E2E probe")

            // Failure in HALF_OPEN re-opens CIRCUIT_OPEN with next backoff step (4s -> 8s).
            arbiter.recordTargetFailure(
                hostId = hostA,
                generation = gen,
                startedAtSeq = seqA,
                requestId = "req-a-half-open-fail",
                nowMs = clock.nowMs,
            )
            assertEquals(HostCircuitState.CIRCUIT_OPEN, arbiter.effectiveCircuitState(hostA, clock.nowMs))
            assertEquals(clock.nowMs + 4_000L, arbiter.hostSnapshot(hostA, clock.nowMs).circuitOpenUntilMs)

            // Explicit user reconnect immediately transitions CIRCUIT_OPEN -> HALF_OPEN.
            arbiter.notifyExplicitUserReconnect(hostA, nowMs = clock.nowMs)
            assertEquals(HostCircuitState.HALF_OPEN, arbiter.effectiveCircuitState(hostA, clock.nowMs))

            // Real target E2E success recovers Host A -> HEALTHY.
            clock.advance(500L)
            val recoveryAtMs = clock.nowMs
            arbiter.recordTargetBusinessEvidence(hostA, nowMs = recoveryAtMs)
            assertEquals(HostCircuitState.HEALTHY, arbiter.effectiveCircuitState(hostA, clock.nowMs))
            assertTrue(arbiter.shouldAdmitRequest(hostA, isInteractiveOrEssential = false, nowMs = clock.nowMs))

            // Late old failure from Host A (started before recovery) MUST be rejected!
            val staleBefore = arbiter.staleRejectedCount
            arbiter.recordTargetFailure(
                hostId = hostA,
                generation = gen,
                startedAtSeq = seqA,
                requestId = "req-a-late-old",
                failureStartedAtMs = oldFailureStartedAtMs,
                isConfirmedUnregistered = true,
                nowMs = clock.nowMs,
            )
            assertEquals(staleBefore + 1, arbiter.staleRejectedCount)
            assertEquals(HostCircuitState.HEALTHY, arbiter.effectiveCircuitState(hostA, clock.nowMs))
        }
    }

    @Test
    fun singleRequestWithThreeRetriesOrCallbacksCountsAsOneIndependentFailure() {
        val clock = VirtualClock(2_000_000L)
        val arbiter = SmartHeartbeatCoordinator(clockMs = { clock.nowMs }, jitterFactorProvider = { 1.0 })
        val hostA = "demo-mac-retries"
        arbiter.recordTargetBusinessEvidence(hostA, nowMs = clock.nowMs)

        val gen = arbiter.currentGeneration
        val seq = arbiter.currentEvidenceSeq(hostA)
        // Same logical request fails 3 times (retries + duplicate error callback) -> counts as 1!
        repeat(3) {
            arbiter.recordTargetFailure(
                hostId = hostA,
                generation = gen,
                startedAtSeq = seq,
                requestId = "logical-req-42",
                nowMs = clock.nowMs,
            )
        }
        val afterOneLogical = arbiter.hostSnapshot(hostA, clock.nowMs)
        assertEquals(1, afterOneLogical.consecutiveIndependentE2eFailures)
        assertEquals(HostCircuitState.SHEDDING, afterOneLogical.circuitState, "Single request retries must NOT trip CIRCUIT_OPEN")

        // A distinct 2nd independent request trips CIRCUIT_OPEN.
        arbiter.recordTargetFailure(
            hostId = hostA,
            generation = gen,
            startedAtSeq = seq,
            requestId = "logical-req-43",
            nowMs = clock.nowMs,
        )
        val afterTwoLogical = arbiter.hostSnapshot(hostA, clock.nowMs)
        assertEquals(2, afterTwoLogical.consecutiveIndependentE2eFailures)
        assertEquals(HostCircuitState.CIRCUIT_OPEN, afterTwoLogical.circuitState)
    }

    @Test
    fun backoffScheduleCovers2To60SecondsAndRespectsJitterBounds() {
        val arbiter = SmartHeartbeatCoordinator()
        val expected = listOf(2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 60_000L, 60_000L)
        expected.forEachIndexed { attempt, baseMs ->
            assertEquals(baseMs, arbiter.circuitBackoffDelayMs(attempt, applyJitter = false))
            val jittered = arbiter.circuitBackoffDelayMs(attempt, applyJitter = true)
            val minBound = (baseMs * 0.85).toLong()
            val maxBound = (baseMs * 1.15).toLong()
            assertTrue(jittered in minBound..maxBound, "Expected $jittered in $minBound..$maxBound")
        }
    }

    @Test
    fun connectionDomainStoreEnforcesStaleOfflineGuardsAndSingleHostIsolation() = runTest {
        withContext(Dispatchers.Default) {
            val store = ConnectionDomainStore(
                secretStore = InMemorySecretStore(),
                networkMonitor = NoopNetworkReachabilityMonitor(),
                powerStateProvider = StaticPowerStateProvider(),
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = InMemoryProjectionStorage(),
            )
            val hostA = RemoteHostInstance(
                instanceId = "demo-mac-a",
                hostname = "Demo Mac A",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/demo-mac-a",
                isOnline = true,
            )
            val hostB = RemoteHostInstance(
                instanceId = "demo-mac-b",
                hostname = "Demo Mac B",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/demo-mac-b",
                isOnline = true,
            )
            store.seedVerificationConnection(activeHost = hostA, knownHosts = listOf(hostA, hostB), isCloudOnline = true)
            store.syncRelayInstances(
                instances = listOf(
                    RelayInstanceInfo("demo-mac-a", "Demo Mac A", "2.40.0", status = RelayInstanceStatus.CONNECTED),
                    RelayInstanceInfo("demo-mac-b", "Demo Mac B", "2.40.0", status = RelayInstanceStatus.CONNECTED),
                ),
            )

            // Record confirmed online timestamp & evidence seq on Host A (monotonic after syncRelayInstances).
            val tOnline = dev.antigravity.shared.protocol.currentTimeMillis() + 10_000L
            store.recordConfirmedHostOnline("demo-mac-a", timestampMs = tOnline)
            val seqAfterSuccess = store.heartbeatArbiter.recordTargetBusinessEvidence("demo-mac-a", nowMs = tOnline)!!
            val currentGen = store.heartbeatArbiter.currentGeneration

            // 1. Stale failureStartedAtMs rejected.
            store.markInstanceOffline(
                instanceUuid = "demo-mac-a",
                errorMessage = "old timeout",
                failureStartedAtMs = tOnline - 1_000L,
                expectedGeneration = currentGen,
                startedAtSeq = seqAfterSuccess,
            )
            assertTrue(store.state.value.isLocalHostOnline("demo-mac-a", "Demo Mac A"))

            // 2. Stale startedAtSeq rejected.
            store.markInstanceOffline(
                instanceUuid = "demo-mac-a",
                errorMessage = "old seq timeout",
                failureStartedAtMs = tOnline + 500L,
                expectedGeneration = currentGen,
                startedAtSeq = seqAfterSuccess - 1L,
            )
            assertTrue(store.state.value.isLocalHostOnline("demo-mac-a", "Demo Mac A"))

            // 3. Stale generation rejected.
            store.markInstanceOffline(
                instanceUuid = "demo-mac-a",
                errorMessage = "old gen timeout",
                failureStartedAtMs = tOnline + 500L,
                expectedGeneration = currentGen - 1L,
                startedAtSeq = seqAfterSuccess,
            )
            assertTrue(store.state.value.isLocalHostOnline("demo-mac-a", "Demo Mac A"))

            // 4. Single-host INSTANCE_NOT_REGISTERED passed to markAllChannelHostsOffline MUST isolate Host A
            //    and keep healthy peer Host B 100% online!
            store.markAllChannelHostsOffline(
                error = AntigravityRpcError.HttpError(400, "INSTANCE_NOT_REGISTERED"),
                failureStartedAtMs = tOnline + 1_000L,
                expectedGeneration = currentGen,
                startedAtSeq = seqAfterSuccess,
            )
            assertFalse(store.state.value.isLocalHostOnline("demo-mac-a", "Demo Mac A"))
            assertTrue(
                store.state.value.isLocalHostOnline("demo-mac-b", "Demo Mac B"),
                "Single-host error on Host A must NEVER mark healthy peer Host B offline",
            )
        }
    }

    @Test
    fun singleSubscriptionRebuildAvoidsStreamingPoolResetOnFirstFailureThenResetsOnlyStreamingOnRepeatedFailure() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "demo-mac-stream"
            val validKey = "AI" + "zaSySTREAMTESTKEY00000000000000000000"
            val listBody = """[[["$hostUuid",["demo-mac","2.40.0",true],1,[1740000000,0]]],5]"""
            val framePayload = """{"summaries":[]}"""
            val healthyEnvelope = """["${okio.ByteString.of(*framePayload.encodeToByteArray()).base64()}",[["content-type","application/json"]]]"""

            // Part A: 1st subscription error fails once, 2nd attempt succeeds -> ZERO streaming pool resets!
            val lockA = Mutex()
            var attemptsA = 0
            val openChannelsA = mutableListOf<ByteChannel>()
            val engineA = MockEngine { req ->
                val url = req.url.toString()
                when {
                    url.contains("ApiService/ListInstances") -> respond(
                        content = listBody,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    url.contains("ProxyCommand") -> {
                        val attempt = lockA.withLock {
                            attemptsA += 1
                            attemptsA
                        }
                        if (attempt == 1) {
                            respond("Gateway Timeout", HttpStatusCode.GatewayTimeout)
                        } else {
                            val ch = ByteChannel(autoFlush = true)
                            lockA.withLock { openChannelsA.add(ch) }
                            ch.writeFully("[$healthyEnvelope".encodeToByteArray())
                            respond(
                                content = ch,
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }
            val host = RemoteHostInstance(
                instanceId = hostUuid,
                hostname = "demo-mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostUuid",
                isOnline = true,
            )
            val clientA = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engineA),
            )
            val scopeA = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val storeA = ConversationSyncStore(scope = scopeA, projectionStorage = InMemoryProjectionStorage()).apply {
                singleSubscriptionRebuildDelayMs = 30L
                summaryStreamRetryDelaysMs = longArrayOf(30L, 30L)
            }
            try {
                storeA.startSummarySubscriptionStream(
                    client = clientA,
                    host = host,
                    relayTargets = listOf(hostUuid to "demo-mac"),
                )
                val deadline = dev.antigravity.shared.protocol.currentTimeMillis() + 3_000L
                while (dev.antigravity.shared.protocol.currentTimeMillis() < deadline && !storeA.state.value.isStreamHealthy) {
                    delay(20L)
                }
                assertTrue(storeA.state.value.isStreamHealthy, "Rebuilt single subscription must recover cleanly")
                assertEquals(1, storeA.summaryStreamSingleRebuildCount, "1st stream error must trigger single-subscription rebuild")
                assertEquals(0, clientA.streamingPoolResetCount, "1st stream error must NOT reset whole streaming pool")
                assertEquals(0, clientA.unaryPoolResetCount, "Stream error must NEVER reset unary pool")
            } finally {
                storeA.stopSummarySubscriptionStream()
                scopeA.cancel()
                lockA.withLock { openChannelsA.forEach { it.cancel(null) } }
                clientA.close()
            }

            // Part B1: Repeated ordinary HTTP 504 (GatewayTimeout) must NOT reset either pool (P0-C).
            val engineBHttp = MockEngine { req ->
                val url = req.url.toString()
                when {
                    url.contains("ApiService/ListInstances") -> respond(
                        content = listBody,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    else -> respond("Gateway Timeout", HttpStatusCode.GatewayTimeout)
                }
            }
            val clientBHttp = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engineBHttp),
            )
            val scopeBHttp = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val storeBHttp = ConversationSyncStore(scope = scopeBHttp, projectionStorage = InMemoryProjectionStorage()).apply {
                singleSubscriptionRebuildDelayMs = 25L
                summaryStreamRetryDelaysMs = longArrayOf(25L, 25L)
            }
            try {
                storeBHttp.startSummarySubscriptionStream(
                    client = clientBHttp,
                    host = host,
                    relayTargets = listOf(hostUuid to "demo-mac"),
                )
                val deadline = dev.antigravity.shared.protocol.currentTimeMillis() + 3_000L
                while (dev.antigravity.shared.protocol.currentTimeMillis() < deadline && clientBHttp.suppressedPoolResetCount == 0) {
                    delay(20L)
                }
                assertTrue(storeBHttp.summaryStreamSingleRebuildCount >= 1)
                assertTrue(clientBHttp.suppressedPoolResetCount >= 1, "HTTP 504 stream error must be suppressed by P0-C pool reset gate")
                assertEquals(0, clientBHttp.streamingPoolResetCount, "HTTP 504 must NOT reset streaming pool")
                assertEquals(0, clientBHttp.unaryPoolResetCount, "HTTP 504 must NEVER reset unary pool")
            } finally {
                storeBHttp.stopSummarySubscriptionStream()
                scopeBHttp.cancel()
                clientBHttp.close()
            }

            // Part B2: Repeated (>= 2) genuine transport/socket failures reset ONLY the streaming pool (still NEVER unary pool).
            val engineB = MockEngine { req ->
                val url = req.url.toString()
                when {
                    url.contains("ApiService/ListInstances") -> respond(
                        content = listBody,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    else -> throw RuntimeException("Connection reset by peer")
                }
            }
            val clientB = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engineB),
            )
            val scopeB = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val storeB = ConversationSyncStore(scope = scopeB, projectionStorage = InMemoryProjectionStorage()).apply {
                singleSubscriptionRebuildDelayMs = 25L
                summaryStreamRetryDelaysMs = longArrayOf(25L, 25L)
            }
            try {
                storeB.startSummarySubscriptionStream(
                    client = clientB,
                    host = host,
                    relayTargets = listOf(hostUuid to "demo-mac"),
                )
                val deadline = dev.antigravity.shared.protocol.currentTimeMillis() + 3_000L
                while (dev.antigravity.shared.protocol.currentTimeMillis() < deadline &&
                    (clientB.streamingPoolResetCount == 0 || storeB.summaryStreamPoolResetCount == 0)
                ) {
                    delay(20L)
                }
                assertTrue(storeB.summaryStreamSingleRebuildCount >= 1)
                assertTrue(storeB.summaryStreamPoolResetCount >= 1)
                assertTrue(clientB.streamingPoolResetCount >= 1, "Repeated genuine socket failures must reset streaming pool")
                assertEquals(0, clientB.unaryPoolResetCount, "Repeated socket failures must STILL never reset unary pool")
            } finally {
                storeB.stopSummarySubscriptionStream()
                scopeB.cancel()
                clientB.close()
            }
        }
    }

    @Test
    fun conservativeColdStartAndCanonicalNetworkSampleMatrixMatchIosParity() {
        var nowMs = 5_000_000L
        val tracker = AdaptiveNetworkQualityTracker(clockMs = { nowMs })

        // 1. 0 samples / 0ms starts conservatively at NORMAL_WIFI (NEVER EXCELLENT_WIFI!).
        assertEquals(0L, tracker.currentControlEwmaRttMs())
        assertEquals(0, tracker.controlRttSampleCount())
        tracker.recordControlRttSample(0L)
        assertEquals(0, tracker.controlRttSampleCount(), "0ms unmeasured RTT must be ignored and must not fabricate a sample")
        assertEquals(0L, tracker.currentControlEwmaRttMs())
        val coldStart = tracker.classify(
            isReachable = true,
            isExpensiveOrCellular = false,
            isConstrainedLowData = false,
            nowMs = nowMs,
        )
        assertEquals(NetworkQualityTier.NORMAL_WIFI, coldStart.tier, "0ms/0-sample cold start must be NORMAL_WIFI")
        assertNotEquals(NetworkQualityTier.EXCELLENT_WIFI, coldStart.tier)
        assertEquals(80, coldStart.initialWindowSteps)
        assertEquals(90, coldStart.historyPageSteps)
        assertEquals(2, coldStart.ordinaryReadConcurrency)

        // Congestion controller with 0ms default signal also stays conservatively at NORMAL_WIFI.
        val controller = AdaptiveCongestionController(clockMs = { nowMs })
        val coldDecision = controller.evaluate(CongestionSignals(controlRttMs = 0L), nowMs = nowMs)
        assertEquals(NetworkQualityTier.NORMAL_WIFI, coldDecision.rawTargetTier)
        assertEquals(NetworkQualityTier.NORMAL_WIFI, coldDecision.effectiveTier)

        // 2. Canonical injected sample matrix (mirrored 1:1 in Swift CircuitBreakerAndIosBudgetWiringTests):
        tracker.recordControlRttSample(120L, targetId = "demo-mac-b")
        val fastWifi = tracker.classifyForTarget(
            targetId = "demo-mac-b",
            isReachable = true,
            isExpensiveOrCellular = false,
            isConstrainedLowData = false,
            nowMs = nowMs,
        )
        assertEquals(NetworkQualityTier.EXCELLENT_WIFI, fastWifi.tier)
        assertEquals(100, fastWifi.initialWindowSteps)
        assertEquals(120, fastWifi.historyPageSteps)
        assertEquals(3, fastWifi.ordinaryReadConcurrency)

        val cellular = tracker.classifyForTarget(
            targetId = "demo-mac-b",
            isReachable = true,
            isExpensiveOrCellular = true,
            isConstrainedLowData = false,
            nowMs = nowMs,
        )
        assertEquals(NetworkQualityTier.CELLULAR_5G, cellular.tier)
        assertEquals(60, cellular.initialWindowSteps)
        assertEquals(60, cellular.historyPageSteps)
        assertEquals(2, cellular.ordinaryReadConcurrency)

        tracker.recordControlRttSample(1_500L, targetId = "demo-mac-slow")
        val weak = tracker.classifyForTarget(
            targetId = "demo-mac-slow",
            isReachable = true,
            isExpensiveOrCellular = false,
            isConstrainedLowData = false,
            nowMs = nowMs,
        )
        assertEquals(NetworkQualityTier.WEAK, weak.tier)
        assertEquals(15, weak.initialWindowSteps)
        assertEquals(10, weak.historyPageSteps)
        assertEquals(1, weak.ordinaryReadConcurrency)
        assertFalse(weak.allowBackgroundPreload)

        // 3. Per-target TEMPORARILY_UNREACHABLE -> cache-only until half-open probe succeeds; peer Host B stays EXCELLENT_WIFI.
        tracker.setTargetTemporarilyUnreachable("demo-mac-a", unreachable = true)
        val unreachableA = tracker.classifyForTarget(
            targetId = "demo-mac-a",
            isReachable = true,
            isExpensiveOrCellular = false,
            isConstrainedLowData = false,
            nowMs = nowMs,
        )
        assertEquals(NetworkQualityTier.TEMPORARILY_UNREACHABLE, unreachableA.tier)
        assertTrue(unreachableA.isCacheOnly)
        assertEquals(0, unreachableA.ordinaryReadConcurrency)
        assertFalse(unreachableA.allowBackgroundPreload)

        val stillHealthyB = tracker.classifyForTarget(
            targetId = "demo-mac-b",
            isReachable = true,
            isExpensiveOrCellular = false,
            isConstrainedLowData = false,
            nowMs = nowMs,
        )
        assertEquals(NetworkQualityTier.EXCELLENT_WIFI, stillHealthyB.tier)

        // Half-open probe succeeds with 180ms RTT -> Host A exits TEMPORARILY_UNREACHABLE.
        tracker.recordControlRttSample(180L, targetId = "demo-mac-a")
        val recoveredA = tracker.classifyForTarget(
            targetId = "demo-mac-a",
            isReachable = true,
            isExpensiveOrCellular = false,
            isConstrainedLowData = false,
            nowMs = nowMs,
        )
        assertEquals(NetworkQualityTier.EXCELLENT_WIFI, recoveredA.tier)
        assertFalse(recoveredA.isCacheOnly)
    }

    @Test
    fun auxiliaryMetadataSheddingFallbackGuardAndStaleRunningCopyWithErrorClearOnRecovery() = runTest {
        withContext(Dispatchers.Default) {
            // 1. Auxiliary metadata shedding policy: hidden screen / SHEDDING / CIRCUIT_OPEN / pressure all shed.
            assertFalse(WorkspaceAndAutomationStore.shouldShedAuxiliaryMetadata(isScreenVisible = true, circuitState = HostCircuitState.HEALTHY, isUnderPressure = false))
            assertTrue(WorkspaceAndAutomationStore.shouldShedAuxiliaryMetadata(isScreenVisible = false, circuitState = HostCircuitState.HEALTHY, isUnderPressure = false))
            assertTrue(WorkspaceAndAutomationStore.shouldShedAuxiliaryMetadata(isScreenVisible = true, circuitState = HostCircuitState.SHEDDING, isUnderPressure = false))
            assertTrue(WorkspaceAndAutomationStore.shouldShedAuxiliaryMetadata(isScreenVisible = true, circuitState = HostCircuitState.CIRCUIT_OPEN, isUnderPressure = false))
            assertTrue(WorkspaceAndAutomationStore.shouldShedAuxiliaryMetadata(isScreenVisible = true, circuitState = HostCircuitState.HEALTHY, isUnderPressure = true))

            // Verify zero GetRepoInfos RPCs fired when screen is hidden or host is CIRCUIT_OPEN.
            var repoInfoRpcCalls = 0
            val engine = MockEngine {
                repoInfoRpcCalls += 1
                respond("""{"repoInfos":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
            val arbiter = SmartHeartbeatCoordinator()
            val host = RemoteHostInstance(
                instanceId = "demo-mac-a",
                hostname = "Demo Mac A",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                endpointUrl = "http://127.0.0.1:42999",
                isOnline = true,
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                csrfToken = "demo-csrf",
                httpClientOverride = HttpClient(engine),
            ).also { it.heartbeatArbiter = arbiter }

            val workspaceStore = WorkspaceAndAutomationStore()
            try {
                // Hidden screen sheds GetRepoInfos (0 calls).
                workspaceStore.fetchRepoBranches(
                    client = client,
                    repoUri = "file:///Users/dev/workspace/demo-repo",
                    isScreenVisible = false,
                )
                assertEquals(0, repoInfoRpcCalls, "Hidden screen must shed GetRepoInfos")

                // Open circuit sheds even forceRefresh GetRepoInfos (0 calls).
                arbiter.recordTargetFailure("demo-mac-a", isConfirmedTunnelFailure = true)
                workspaceStore.fetchRepoBranches(
                    client = client,
                    repoUri = "file:///Users/dev/workspace/demo-repo",
                    forceRefresh = true,
                    isScreenVisible = true,
                )
                assertEquals(0, repoInfoRpcCalls, "CIRCUIT_OPEN must shed GetRepoInfos")
            } finally {
                client.close()
            }

            // 2. Empty-vs-Unsupported fallback guard: ONLY CAPABILITY_UNSUPPORTED allows fallback.
            assertFalse(
                WorkspaceAndAutomationStore.classifyFallbackOutcome(isCapabilitySupported = true, returnedEmpty = true).allowsFallback,
                "EMPTY_DATA must NOT trigger duplicate fallback RPC",
            )
            assertFalse(
                WorkspaceAndAutomationStore.classifyFallbackOutcome(
                    isCapabilitySupported = true,
                    error = AntigravityRpcError.HttpError(504, "Gateway Timeout"),
                ).allowsFallback,
                "TEMPORARY_FAILURE must NOT trigger duplicate fallback RPC",
            )
            assertTrue(
                WorkspaceAndAutomationStore.classifyFallbackOutcome(
                    isCapabilitySupported = false,
                    returnedEmpty = true,
                ).allowsFallback,
                "CAPABILITY_UNSUPPORTED may use verified fallback",
            )
            assertTrue(
                WorkspaceAndAutomationStore.classifyFallbackOutcome(
                    isCapabilitySupported = true,
                    error = AntigravityRpcError.HttpError(501, "unimplemented"),
                ).allowsFallback,
            )

            // 3. Stale-sync running copy (EN + ZH) when host is offline & auto-clear errors on recovery.
            val runningSummary = CascadeSummary(
                cascadeId = "cas-running-offline",
                title = "Build Verification",
                projectSlug = "demo-repo",
                workspaceUri = "file:///Users/dev/workspace/demo-repo",
                status = CortexStepStatus.IN_PROGRESS,
                stepCount = 12,
                statusSubtitle = "Running · Step 12",
                originInstanceUuid = "demo-mac-a",
                originHostName = "Demo Mac A",
            )
            assertEquals(
                "Last synced while running",
                ConversationSyncStore.formatStaleRunningStatusSubtitle(runningSummary, isHostOnline = false, preferChinese = false),
            )
            assertEquals(
                "上次同步时任务正在运行",
                ConversationSyncStore.formatStaleRunningStatusSubtitle(runningSummary, isHostOnline = false, preferChinese = true),
            )
            assertEquals(
                "Running · Step 12",
                ConversationSyncStore.formatStaleRunningStatusSubtitle(runningSummary, isHostOnline = true, preferChinese = false),
            )

            val syncStore = ConversationSyncStore(scope = this, projectionStorage = InMemoryProjectionStorage())
            syncStore.seedFixtureData(
                workspaces = emptyList(),
                projects = emptyList(),
                summaries = listOf(runningSummary),
            )
            syncStore.applyHostOfflineStaleRunningCopy(offlineHostId = "demo-mac-a", preferChinese = false)
            val demoted = syncStore.state.value.summaries.first()
            assertEquals(CortexStepStatus.UNSPECIFIED, demoted.status)
            assertEquals("Last synced while running", demoted.statusSubtitle)

            syncStore.clearStaleSyncErrorOnRecovery()
            assertEquals(null, syncStore.state.value.errorText)
            workspaceStore.clearStaleErrorsOnRecovery()
            assertEquals(null, workspaceStore.state.value.lastCapabilityError)
            assertTrue(workspaceStore.state.value.repoBranchFailureByKey.isEmpty())
        }
    }
}
