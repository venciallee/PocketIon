@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import okio.ByteString.Companion.toByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Deterministic virtual-time tests for the HALF_OPEN single-probe gate across both
 * unary `ProxyCommand` (`callCloudRelayProxyCommandWithTarget`) and step/stream
 * (`fetchStepsFromSingleInstance`) gates.
 */
class HalfOpenSingleProbeGateTest {

    private val json = Json { ignoreUnknownKeys = true }

    private data class WireCall(
        val targetUuid: String,
        val rpcMethod: String,
        val path: String,
    )

    private class Harness(
        val client: AntigravityKmpRpcClient,
        val arbiter: SmartHeartbeatCoordinator,
        private val callsFlow: MutableStateFlow<List<WireCall>>,
    ) {
        val calls: List<WireCall> get() = callsFlow.value
        fun callsOf(method: String, targetUuid: String? = null): List<WireCall> =
            calls.filter { it.rpcMethod == method && (targetUuid == null || it.targetUuid == targetUuid) }

        fun clearCalls() {
            callsFlow.value = emptyList()
        }

        fun close() {
            client.close()
            arbiter.close()
        }
    }

    private fun encodeVarint(value: Int): ByteArray {
        var v = value
        val out = mutableListOf<Byte>()
        while (v > 0x7F) {
            out.add(((v and 0x7F) or 0x80).toByte())
            v = v ushr 7
        }
        out.add((v and 0x7F).toByte())
        return out.toByteArray()
    }

    private fun encodeTagLen(tag: Int, payload: ByteArray): ByteArray =
        encodeVarint(tag) + encodeVarint(payload.size) + payload

    private fun buildBinaryChatSteps(indices: IntRange): ByteArray {
        val out = mutableListOf<Byte>()
        for (idx in indices) {
            val inner = if (idx % 2 == 0) {
                val text = "User turn #$idx".encodeToByteArray()
                byteArrayOf(0x08, 0x0E, 0x10, 0x03) + encodeTagLen((19 shl 3) or 2, encodeTagLen(0x0A, text))
            } else {
                val text = "Assistant reply #$idx".encodeToByteArray()
                byteArrayOf(0x08, 0x0F, 0x10, 0x03) + encodeTagLen((20 shl 3) or 2, encodeTagLen(0x0A, text))
            }
            for (b in encodeTagLen(0x0A, inner)) out.add(b)
        }
        return out.toByteArray()
    }

    private fun buildStepsResponseBody(indices: IntRange = 0 until 5): String {
        val b64 = buildBinaryChatSteps(indices).toByteString().base64()
        return """["$b64",[["content-type","application/proto"]]]"""
    }

    private fun buildListInstancesBody(instances: List<Pair<String, String>>): String {
        val entries = instances.joinToString(",") { (uuid, name) ->
            """["$uuid",["$name","2.38.0",true],1,[1740000000,0]]"""
        }
        return """[[$entries],5]"""
    }

    private fun parseRelayCall(path: String, bodyBytes: ByteArray): WireCall {
        val arr = json.parseToJsonElement(bodyBytes.decodeToString()) as JsonArray
        val targetUuid = (arr[0] as JsonPrimitive).content
        val rpcPath = (arr[1] as JsonPrimitive).content
        val method = rpcPath.substringAfterLast('/')
        return WireCall(targetUuid = targetUuid, rpcMethod = method, path = path)
    }

    private fun TestScope.virtualClockMs(): Long = EPOCH_MS + testScheduler.currentTime

    private fun TestScope.createHarness(
        primaryUuid: String = HOST_A,
        instances: List<Pair<String, String>> = listOf(
            HOST_A to "demo-host-a-dark-ray",
            HOST_B to "demo-host-b-blue-sky",
        ),
        onProxy: suspend (WireCall) -> Pair<HttpStatusCode, String>,
    ): Harness {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val callsFlow = MutableStateFlow<List<WireCall>>(emptyList())
        val jspbHeaders = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
        val engine = MockEngine(
            MockEngineConfig().apply {
                dispatcher = testDispatcher
                addHandler { request ->
                    val path = request.url.encodedPath
                    val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                    when {
                        path.endsWith("/ListInstances") -> respond(
                            content = buildListInstancesBody(instances),
                            status = HttpStatusCode.OK,
                            headers = jspbHeaders,
                        )
                        path.endsWith("/ProxyCommand") || path.endsWith("/StreamProxyCommand") -> {
                            val call = parseRelayCall(path, bytes)
                            callsFlow.update { it + call }
                            val (status, content) = onProxy(call)
                            respond(
                                content = content,
                                status = status,
                                headers = jspbHeaders,
                            )
                        }
                        else -> respond("", HttpStatusCode.NotFound)
                    }
                }
            },
        )
        val arbiter = SmartHeartbeatCoordinator(
            clockMs = { virtualClockMs() },
            probeScope = backgroundScope,
            jitterFactorProvider = { 1.0 },
        )
        val client = AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = primaryUuid,
                hostname = "demo-host-a",
                version = "2.38.0",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$primaryUuid",
                isOnline = true,
            ),
            csrfToken = "",
            sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
            resolvedInstanceUuid = primaryUuid,
            relayApiKey = "AI" + "zaSyTESTKEY0000000000000000000000000",
            httpClientOverride = HttpClient(engine),
        )
        client.enableReadMicroCache = false
        client.transportRetryDelayMs = 0L
        client.transientTunnelRetryDelayMs = 0L
        client.clockMsProvider = { virtualClockMs() }
        client.monotonicClockMs = { testScheduler.currentTime }
        client.taskScheduler = UnifiedTaskNetworkScheduler(clockMs = { virtualClockMs() })
        client.overrideReadRequestCoordinatorForTesting(
            ReadRequestCoordinator(
                monotonicClockMs = { testScheduler.currentTime },
                dispatcher = testDispatcher,
            ),
        )
        client.relaySegmentProbeScopeOverride = backgroundScope
        client.heartbeatArbiter = arbiter
        client.isHostCircuitOpenCheck = { target ->
            arbiter.effectiveCircuitState(target) == HostCircuitState.CIRCUIT_OPEN
        }
        return Harness(client = client, arbiter = arbiter, callsFlow = callsFlow)
    }

    /** Trips [hostId] into CIRCUIT_OPEN (2s cooldown, attempt=1) and advances virtual time to HALF_OPEN. */
    private fun TestScope.moveHostToHalfOpen(
        arbiter: SmartHeartbeatCoordinator,
        hostId: String,
    ): HostArbitrationSnapshot {
        arbiter.recordTargetBusinessEvidence(hostId = hostId, nowMs = virtualClockMs())
        val gen = arbiter.currentGeneration
        val seq = arbiter.currentEvidenceSeq(hostId)
        arbiter.recordTargetFailure(
            hostId = hostId,
            generation = gen,
            startedAtSeq = seq,
            requestId = "open-strike-1",
            nowMs = virtualClockMs(),
        )
        arbiter.recordTargetFailure(
            hostId = hostId,
            generation = gen,
            startedAtSeq = seq,
            requestId = "open-strike-2",
            nowMs = virtualClockMs(),
        )
        val openSnap = arbiter.hostSnapshot(hostId, nowMs = virtualClockMs())
        assertEquals(HostCircuitState.CIRCUIT_OPEN, openSnap.circuitState)
        assertEquals(1, openSnap.circuitBackoffAttempt)
        val cooldownMs = openSnap.circuitOpenUntilMs - openSnap.circuitOpenedAtMs
        assertEquals(2_000L, cooldownMs)

        advanceTimeBy(cooldownMs)
        assertEquals(HostCircuitState.HALF_OPEN, arbiter.effectiveCircuitState(hostId))
        return openSnap
    }

    @Test
    fun halfOpenSendsOneProbeForConcurrentReads() = runTest {
        val probeStarted = CompletableDeferred<Unit>()
        val probeRelease = CompletableDeferred<Unit>()
        val harness = createHarness { call ->
            when (call.rpcMethod) {
                "GetWorkspaceInfos" -> {
                    probeStarted.complete(Unit)
                    probeRelease.await()
                    HttpStatusCode.OK to EMPTY_JSON_PROXY_BODY
                }
                "GetCascadeTrajectorySteps" -> HttpStatusCode.OK to buildStepsResponseBody()
                else -> HttpStatusCode.OK to EMPTY_JSON_PROXY_BODY
            }
        }
        try {
            harness.client.resolveCloudRelayInstance()
            moveHostToHalfOpen(harness.arbiter, HOST_A)
            harness.clearCalls()

            val reads = (0 until 5).map { idx ->
                async {
                    harness.client.fetchTrajectoryStepsProtobuf(
                        cascadeId = "cas-half-open-ok-$idx",
                        startIndex = 0,
                        endIndex = 5,
                        instanceUuidOverride = HOST_A,
                        allowCrossHostFailover = false,
                        allowNonCriticalRepair = false,
                        repairUnknownSteps = false,
                    )
                }
            }

            runCurrent()
            probeStarted.await()
            runCurrent()

            assertEquals(
                1,
                harness.callsOf("GetWorkspaceInfos", HOST_A).size,
                "HALF_OPEN must emit exactly 1 GetWorkspaceInfos probe across 5 concurrent reads",
            )
            assertEquals(
                0,
                harness.callsOf("GetCascadeTrajectorySteps", HOST_A).size,
                "Waiting reads must not hit the wire before the half-open probe finishes",
            )
            assertTrue(harness.arbiter.hostSnapshot(HOST_A).halfOpenProbeInFlight)

            probeRelease.complete(Unit)
            val results = reads.awaitAll()

            assertEquals(5, results.size)
            results.forEach { steps -> assertEquals(5, steps.size) }
            assertEquals(1, harness.callsOf("GetWorkspaceInfos", HOST_A).size)
            assertEquals(5, harness.callsOf("GetCascadeTrajectorySteps", HOST_A).size)
            assertEquals(HostCircuitState.HEALTHY, harness.arbiter.effectiveCircuitState(HOST_A))
        } finally {
            harness.close()
        }
    }

    @Test
    fun failedHalfOpenProbeRejectsWaitersAndReopensOnce() = runTest {
        val probeStarted = CompletableDeferred<Unit>()
        val probeRelease = CompletableDeferred<Unit>()
        val harness = createHarness { call ->
            when (call.rpcMethod) {
                "GetWorkspaceInfos" -> {
                    probeStarted.complete(Unit)
                    probeRelease.await()
                    HttpStatusCode.GatewayTimeout to """[4,"deadline_exceeded: timed out"]"""
                }
                "GetCascadeTrajectorySteps" -> HttpStatusCode.OK to buildStepsResponseBody()
                else -> HttpStatusCode.OK to EMPTY_JSON_PROXY_BODY
            }
        }
        try {
            harness.client.resolveCloudRelayInstance()
            val previousOpenSnap = moveHostToHalfOpen(harness.arbiter, HOST_A)
            val previousCooldownMs = previousOpenSnap.circuitOpenUntilMs - previousOpenSnap.circuitOpenedAtMs
            harness.clearCalls()

            val reads = (0 until 5).map { idx ->
                async {
                    runCatching {
                        harness.client.fetchTrajectoryStepsProtobuf(
                            cascadeId = "cas-half-open-fail-$idx",
                            startIndex = 0,
                            endIndex = 5,
                            instanceUuidOverride = HOST_A,
                            allowCrossHostFailover = false,
                            allowNonCriticalRepair = false,
                            repairUnknownSteps = false,
                        )
                    }
                }
            }

            runCurrent()
            probeStarted.await()
            runCurrent()

            assertEquals(1, harness.callsOf("GetWorkspaceInfos", HOST_A).size)
            assertEquals(0, harness.callsOf("GetCascadeTrajectorySteps", HOST_A).size)

            probeRelease.complete(Unit)
            val outcomes = reads.awaitAll()

            assertEquals(5, outcomes.size)
            outcomes.forEach { outcome ->
                val err = outcome.exceptionOrNull() as? AntigravityRpcError.HttpError
                assertTrue(err != null, "Expected HttpError for rejected waiter, got $outcome")
                assertEquals(503, err.statusCode)
                assertTrue(err.body.startsWith("CIRCUIT_OPEN:"), "Expected CIRCUIT_OPEN error, got ${err.body}")
            }
            assertEquals(1, harness.callsOf("GetWorkspaceInfos", HOST_A).size)
            assertEquals(0, harness.callsOf("GetCascadeTrajectorySteps", HOST_A).size)

            val reopenedSnap = harness.arbiter.hostSnapshot(HOST_A)
            assertEquals(HostCircuitState.CIRCUIT_OPEN, reopenedSnap.circuitState)
            assertFalse(reopenedSnap.halfOpenProbeInFlight)
            assertEquals(
                previousOpenSnap.circuitBackoffAttempt + 1,
                reopenedSnap.circuitBackoffAttempt,
                "Failed half-open probe must advance backoff attempt exactly once, not twice",
            )
            val nextCooldownMs = reopenedSnap.circuitOpenUntilMs - reopenedSnap.circuitOpenedAtMs
            assertEquals(2_000L, previousCooldownMs)
            assertEquals(
                4_000L,
                nextCooldownMs,
                "Re-opened circuit cooldown must be exactly one backoff step longer (2s -> 4s)",
            )

            // A follow-up read during the new 4s cooldown must be rejected locally with no new probe.
            val followUpErr = assertFailsWith<AntigravityRpcError.HttpError> {
                harness.client.fetchTrajectoryStepsProtobuf(
                    cascadeId = "cas-after-reopen",
                    startIndex = 0,
                    endIndex = 5,
                    instanceUuidOverride = HOST_A,
                    allowCrossHostFailover = false,
                    allowNonCriticalRepair = false,
                    repairUnknownSteps = false,
                )
            }
            assertEquals(503, followUpErr.statusCode)
            assertTrue(followUpErr.body.startsWith("CIRCUIT_OPEN:"))
            assertEquals(1, harness.callsOf("GetWorkspaceInfos", HOST_A).size)
            assertEquals(0, harness.callsOf("GetCascadeTrajectorySteps", HOST_A).size)
        } finally {
            harness.close()
        }
    }

    @Test
    fun explicitUserWriteBypassesHalfOpenProbe() = runTest {
        val harness = createHarness { call ->
            when (call.rpcMethod) {
                "SendUserCascadeMessage" -> HttpStatusCode.OK to EMPTY_JSON_PROXY_BODY
                else -> HttpStatusCode.OK to EMPTY_JSON_PROXY_BODY
            }
        }
        try {
            harness.client.resolveCloudRelayInstance()
            moveHostToHalfOpen(harness.arbiter, HOST_A)
            harness.clearCalls()

            harness.client.sendUserCascadeMessage(
                cascadeId = "cas-explicit-write",
                message = "hello desktop",
                instanceUuidOverride = HOST_A,
            )

            assertEquals(
                1,
                harness.callsOf("SendUserCascadeMessage", HOST_A).size,
                "Explicit user write must go straight to the wire in HALF_OPEN",
            )
            assertEquals(
                0,
                harness.callsOf("GetWorkspaceInfos", HOST_A).size,
                "Explicit user write must not trigger a half-open liveness probe",
            )
        } finally {
            harness.close()
        }
    }

    @Test
    fun halfOpenOnOneHostDoesNotDelayAnother() = runTest {
        val probeStartedA = CompletableDeferred<Unit>()
        val probeReleaseA = CompletableDeferred<Unit>()
        val harness = createHarness { call ->
            when {
                call.targetUuid == HOST_A && call.rpcMethod == "GetWorkspaceInfos" -> {
                    probeStartedA.complete(Unit)
                    probeReleaseA.await()
                    HttpStatusCode.OK to EMPTY_JSON_PROXY_BODY
                }
                call.rpcMethod == "GetCascadeTrajectorySteps" -> HttpStatusCode.OK to buildStepsResponseBody()
                else -> HttpStatusCode.OK to EMPTY_JSON_PROXY_BODY
            }
        }
        try {
            harness.client.resolveCloudRelayInstance()
            harness.arbiter.recordTargetBusinessEvidence(hostId = HOST_B, nowMs = virtualClockMs())
            moveHostToHalfOpen(harness.arbiter, HOST_A)
            harness.clearCalls()

            val readA = async {
                harness.client.fetchTrajectoryStepsProtobuf(
                    cascadeId = "cas-host-a",
                    startIndex = 0,
                    endIndex = 5,
                    instanceUuidOverride = HOST_A,
                    allowCrossHostFailover = false,
                    allowNonCriticalRepair = false,
                    repairUnknownSteps = false,
                )
            }

            runCurrent()
            probeStartedA.await()

            val readB = async {
                harness.client.fetchTrajectoryStepsProtobuf(
                    cascadeId = "cas-host-b",
                    startIndex = 0,
                    endIndex = 5,
                    instanceUuidOverride = HOST_B,
                    allowCrossHostFailover = false,
                    allowNonCriticalRepair = false,
                    repairUnknownSteps = false,
                )
            }

            runCurrent()
            assertTrue(readB.isCompleted, "Healthy peer Host B read must finish while Host A probe is still in flight")
            assertEquals(5, readB.await().size)
            assertFalse(readA.isCompleted, "Host A read must still be waiting on Host A's half-open probe")
            assertEquals(0, harness.callsOf("GetWorkspaceInfos", HOST_B).size)
            assertEquals(1, harness.callsOf("GetCascadeTrajectorySteps", HOST_B).size)
            assertEquals(1, harness.callsOf("GetWorkspaceInfos", HOST_A).size)
            assertEquals(0, harness.callsOf("GetCascadeTrajectorySteps", HOST_A).size)

            probeReleaseA.complete(Unit)
            assertEquals(5, readA.await().size)
        } finally {
            harness.close()
        }
    }

    @Test
    fun halfOpenWaitIsBoundedByDeadlineBudget() = runTest {
        val neverCompletes = CompletableDeferred<Unit>()
        val harness = createHarness { call ->
            when (call.rpcMethod) {
                "GetWorkspaceInfos" -> {
                    neverCompletes.await()
                    HttpStatusCode.OK to EMPTY_JSON_PROXY_BODY
                }
                else -> HttpStatusCode.OK to buildStepsResponseBody()
            }
        }
        try {
            harness.client.resolveCloudRelayInstance()
            moveHostToHalfOpen(harness.arbiter, HOST_A)
            harness.clearCalls()

            val shortBudgetMs = 800L
            val startedAtVirtualMs = testScheduler.currentTime
            val budget = OperationDeadlineBudget(
                kind = OperationDeadlineKind.CHAT_FIRST_OPEN,
                totalBudgetMs = shortBudgetMs,
                clockMs = { virtualClockMs() },
            )

            val err = assertFailsWith<AntigravityRpcError.HttpError> {
                harness.client.fetchTrajectoryStepsProtobuf(
                    cascadeId = "cas-short-budget",
                    startIndex = 0,
                    endIndex = 5,
                    instanceUuidOverride = HOST_A,
                    allowCrossHostFailover = false,
                    allowNonCriticalRepair = false,
                    repairUnknownSteps = false,
                    deadlineBudget = budget,
                )
            }

            val elapsedVirtualMs = testScheduler.currentTime - startedAtVirtualMs
            assertEquals(504, err.statusCode)
            assertTrue(
                err.body.contains("operation deadline budget exhausted"),
                "Expected deadline-exhausted error, got ${err.body}",
            )
            assertEquals(
                shortBudgetMs,
                elapsedVirtualMs,
                "Read must fail at the exact end of its deadlineBudget ($shortBudgetMs ms), not after probe timeout",
            )
            assertEquals(1, harness.callsOf("GetWorkspaceInfos", HOST_A).size)
            assertEquals(0, harness.callsOf("GetCascadeTrajectorySteps", HOST_A).size)
            // F1: the half-open probe stays owned by the arbiter's scope even after its waiter leaves.
            assertTrue(harness.arbiter.hostSnapshot(HOST_A).halfOpenProbeInFlight)

            // Advancing to the probe's own 5s budget finishes it, re-opens the circuit, and clears in-flight.
            advanceTimeBy(SmartHeartbeatCoordinator.HALF_OPEN_PROBE_BUDGET_INITIAL_MS - shortBudgetMs)
            runCurrent()
            assertFalse(harness.arbiter.hostSnapshot(HOST_A).halfOpenProbeInFlight)
            assertEquals(HostCircuitState.CIRCUIT_OPEN, harness.arbiter.effectiveCircuitState(HOST_A))
            assertEquals(1, harness.callsOf("GetWorkspaceInfos", HOST_A).size)
        } finally {
            harness.close()
        }
    }

    @Test
    fun healthyHostGetsNoExtraProbe() = runTest {
        val harness = createHarness { call ->
            when (call.rpcMethod) {
                "GetCascadeTrajectorySteps" -> HttpStatusCode.OK to buildStepsResponseBody()
                else -> HttpStatusCode.OK to EMPTY_JSON_PROXY_BODY
            }
        }
        try {
            harness.client.resolveCloudRelayInstance()
            harness.arbiter.recordTargetBusinessEvidence(hostId = HOST_A, nowMs = virtualClockMs())
            assertEquals(HostCircuitState.HEALTHY, harness.arbiter.effectiveCircuitState(HOST_A))
            harness.clearCalls()

            val results = (0 until 5).map { idx ->
                async {
                    harness.client.fetchTrajectoryStepsProtobuf(
                        cascadeId = "cas-healthy-$idx",
                        startIndex = 0,
                        endIndex = 5,
                        instanceUuidOverride = HOST_A,
                        allowCrossHostFailover = false,
                        allowNonCriticalRepair = false,
                        repairUnknownSteps = false,
                    )
                }
            }.awaitAll()

            assertEquals(5, results.size)
            results.forEach { steps -> assertEquals(5, steps.size) }
            assertEquals(5, harness.callsOf("GetCascadeTrajectorySteps", HOST_A).size)
            assertEquals(0, harness.callsOf("GetWorkspaceInfos", HOST_A).size)
        } finally {
            harness.close()
        }
    }

    @Test
    fun cancelledWaiterDoesNotCancelSharedProbe() = runTest {
        val probeStarted = CompletableDeferred<Unit>()
        val probeRelease = CompletableDeferred<Unit>()
        var probeWasCancelled = false
        val harness = createHarness { call ->
            when (call.rpcMethod) {
                "GetWorkspaceInfos" -> {
                    probeStarted.complete(Unit)
                    try {
                        probeRelease.await()
                    } catch (e: CancellationException) {
                        probeWasCancelled = true
                        throw e
                    }
                    HttpStatusCode.OK to EMPTY_JSON_PROXY_BODY
                }
                "GetCascadeTrajectorySteps" -> HttpStatusCode.OK to buildStepsResponseBody()
                else -> HttpStatusCode.OK to EMPTY_JSON_PROXY_BODY
            }
        }
        try {
            harness.client.resolveCloudRelayInstance()
            moveHostToHalfOpen(harness.arbiter, HOST_A)
            harness.clearCalls()

            val leaderWaiter = async {
                harness.client.fetchTrajectoryStepsProtobuf(
                    cascadeId = "cas-cancel-0",
                    startIndex = 0,
                    endIndex = 5,
                    instanceUuidOverride = HOST_A,
                    allowCrossHostFailover = false,
                    allowNonCriticalRepair = false,
                    repairUnknownSteps = false,
                )
            }
            val siblingWaiter1 = async {
                harness.client.fetchTrajectoryStepsProtobuf(
                    cascadeId = "cas-cancel-1",
                    startIndex = 0,
                    endIndex = 5,
                    instanceUuidOverride = HOST_A,
                    allowCrossHostFailover = false,
                    allowNonCriticalRepair = false,
                    repairUnknownSteps = false,
                )
            }
            val siblingWaiter2 = async {
                harness.client.fetchTrajectoryStepsProtobuf(
                    cascadeId = "cas-cancel-2",
                    startIndex = 0,
                    endIndex = 5,
                    instanceUuidOverride = HOST_A,
                    allowCrossHostFailover = false,
                    allowNonCriticalRepair = false,
                    repairUnknownSteps = false,
                )
            }

            runCurrent()
            probeStarted.await()
            runCurrent()

            assertEquals(1, harness.callsOf("GetWorkspaceInfos", HOST_A).size)
            assertEquals(2, harness.arbiter.coalescedProbeCount)

            // Cancel the initial caller while sibling waiters are still awaiting the shared probe.
            leaderWaiter.cancelAndJoin()
            runCurrent()

            assertFalse(probeWasCancelled, "Cancelling one waiter must not cancel the shared probe for peers")
            assertEquals(1, harness.callsOf("GetWorkspaceInfos", HOST_A).size)

            probeRelease.complete(Unit)
            assertEquals(5, siblingWaiter1.await().size)
            assertEquals(5, siblingWaiter2.await().size)
            assertFalse(probeWasCancelled)
            assertEquals(1, harness.callsOf("GetWorkspaceInfos", HOST_A).size)
            assertEquals(2, harness.callsOf("GetCascadeTrajectorySteps", HOST_A).size)
            assertEquals(HostCircuitState.HEALTHY, harness.arbiter.effectiveCircuitState(HOST_A))
        } finally {
            harness.close()
        }
    }

    @Test
    fun fetchAllTrajectoryStepsGateCoalescesHalfOpenProbe() = runTest {
        val probeStarted = CompletableDeferred<Unit>()
        val probeRelease = CompletableDeferred<Unit>()
        val harness = createHarness { call ->
            when (call.rpcMethod) {
                "GetWorkspaceInfos" -> {
                    probeStarted.complete(Unit)
                    probeRelease.await()
                    HttpStatusCode.GatewayTimeout to """[4,"deadline_exceeded: timed out"]"""
                }
                "GetCascadeTrajectorySteps" -> HttpStatusCode.OK to buildStepsResponseBody()
                else -> HttpStatusCode.OK to EMPTY_JSON_PROXY_BODY
            }
        }
        try {
            harness.client.resolveCloudRelayInstance()
            val previousOpenSnap = moveHostToHalfOpen(harness.arbiter, HOST_A)
            harness.clearCalls()

            val fetches = (0 until 3).map { idx ->
                async {
                    runCatching {
                        harness.client.fetchAllTrajectorySteps(
                            cascadeId = "cas-stream-gate-$idx",
                            knownStepCount = 5,
                            instanceUuidOverride = HOST_A,
                            preferTailOnly = true,
                        )
                    }
                }
            }

            runCurrent()
            probeStarted.await()
            runCurrent()

            assertEquals(1, harness.callsOf("GetWorkspaceInfos", HOST_A).size)
            assertEquals(0, harness.callsOf("GetCascadeTrajectorySteps", HOST_A).size)

            probeRelease.complete(Unit)
            val outcomes = fetches.awaitAll()

            outcomes.forEach { outcome ->
                val err = outcome.exceptionOrNull() as? AntigravityRpcError.HttpError
                assertTrue(err != null, "Expected HttpError from fetchAllTrajectorySteps gate, got $outcome")
                assertEquals(503, err.statusCode)
                assertTrue(err.body.startsWith("CIRCUIT_OPEN:"), "Expected CIRCUIT_OPEN error, got ${err.body}")
            }
            assertEquals(1, harness.callsOf("GetWorkspaceInfos", HOST_A).size)
            assertEquals(0, harness.callsOf("GetCascadeTrajectorySteps", HOST_A).size)
            val reopenedSnap = harness.arbiter.hostSnapshot(HOST_A)
            assertEquals(HostCircuitState.CIRCUIT_OPEN, reopenedSnap.circuitState)
            assertEquals(previousOpenSnap.circuitBackoffAttempt + 1, reopenedSnap.circuitBackoffAttempt)
        } finally {
            harness.close()
        }
    }

    @Test
    fun halfOpenProbeSurvivesShortBudgetWaitersAndRecovers() = runTest {
        val harness = createHarness { call ->
            when (call.rpcMethod) {
                "GetWorkspaceInfos" -> {
                    delay(3_000L)
                    HttpStatusCode.OK to EMPTY_JSON_PROXY_BODY
                }
                "GetCascadeTrajectorySteps" -> HttpStatusCode.OK to buildStepsResponseBody()
                else -> HttpStatusCode.OK to EMPTY_JSON_PROXY_BODY
            }
        }
        try {
            harness.client.resolveCloudRelayInstance()
            moveHostToHalfOpen(harness.arbiter, HOST_A)
            harness.clearCalls()

            // Five callers with 1s budgets arrive one after another while the host takes 3s.
            // Arrival offsets ensure activeWaiters hits 0 after caller 0 (at 1000ms) before caller 1 joins at 1100ms,
            // and drops back to 0 at 2700ms before the probe finishes at 3000ms.
            val arrivalOffsetsMs = listOf(0L, 1_100L, 1_300L, 1_500L, 1_700L)
            val callerJobs = arrivalOffsetsMs.mapIndexed { idx, offsetMs ->
                async {
                    if (offsetMs > 0L) delay(offsetMs)
                    val budget = OperationDeadlineBudget(
                        kind = OperationDeadlineKind.CHAT_FIRST_OPEN,
                        totalBudgetMs = 1_000L,
                        clockMs = { virtualClockMs() },
                    )
                    runCatching {
                        harness.client.fetchTrajectoryStepsProtobuf(
                            cascadeId = "cas-f1-alive-$idx",
                            startIndex = 0,
                            endIndex = 5,
                            instanceUuidOverride = HOST_A,
                            allowCrossHostFailover = false,
                            allowNonCriticalRepair = false,
                            repairUnknownSteps = false,
                            deadlineBudget = budget,
                        )
                    }
                }
            }

            // All 5 callers time out by 2700ms, while the single probe is still running.
            advanceTimeBy(2_700L)
            runCurrent()
            val outcomes = callerJobs.awaitAll()
            outcomes.forEach { outcome ->
                val err = outcome.exceptionOrNull() as? AntigravityRpcError.HttpError
                assertTrue(err != null, "Expected 504 timeout for short-budget caller, got $outcome")
                assertEquals(504, err.statusCode)
                assertTrue(err.body.contains("operation deadline budget exhausted"), err.body)
            }
            assertEquals(1, harness.callsOf("GetWorkspaceInfos", HOST_A).size)
            assertEquals(0, harness.callsOf("GetCascadeTrajectorySteps", HOST_A).size)
            assertTrue(harness.arbiter.hostSnapshot(HOST_A).halfOpenProbeInFlight)
            assertEquals(HostCircuitState.HALF_OPEN, harness.arbiter.effectiveCircuitState(HOST_A))

            // At 3000ms the orphaned probe finishes ALIVE and closes the circuit to HEALTHY.
            advanceTimeBy(300L)
            runCurrent()
            assertEquals(HostCircuitState.HEALTHY, harness.arbiter.effectiveCircuitState(HOST_A))
            assertFalse(harness.arbiter.hostSnapshot(HOST_A).halfOpenProbeInFlight)
            assertEquals(1, harness.callsOf("GetWorkspaceInfos", HOST_A).size)

            // A caller arriving after recovery goes straight to the wire with no extra probe.
            val steps = harness.client.fetchTrajectoryStepsProtobuf(
                cascadeId = "cas-f1-after-recovery",
                startIndex = 0,
                endIndex = 5,
                instanceUuidOverride = HOST_A,
                allowCrossHostFailover = false,
                allowNonCriticalRepair = false,
                repairUnknownSteps = false,
            )
            assertEquals(5, steps.size)
            assertEquals(1, harness.callsOf("GetWorkspaceInfos", HOST_A).size)
            assertEquals(1, harness.callsOf("GetCascadeTrajectorySteps", HOST_A).size)
        } finally {
            harness.close()
        }
    }

    @Test
    fun halfOpenProbeSurvivesShortBudgetWaitersAndReopensOnFailure() = runTest {
        val harness = createHarness { call ->
            when (call.rpcMethod) {
                "GetWorkspaceInfos" -> {
                    delay(3_000L)
                    HttpStatusCode.ServiceUnavailable to """[14,"unavailable"]"""
                }
                "GetCascadeTrajectorySteps" -> HttpStatusCode.OK to buildStepsResponseBody()
                else -> HttpStatusCode.OK to EMPTY_JSON_PROXY_BODY
            }
        }
        try {
            harness.client.resolveCloudRelayInstance()
            val previousOpenSnap = moveHostToHalfOpen(harness.arbiter, HOST_A)
            harness.clearCalls()

            val arrivalOffsetsMs = listOf(0L, 1_100L, 1_300L, 1_500L, 1_700L)
            val callerJobs = arrivalOffsetsMs.mapIndexed { idx, offsetMs ->
                async {
                    if (offsetMs > 0L) delay(offsetMs)
                    val budget = OperationDeadlineBudget(
                        kind = OperationDeadlineKind.CHAT_FIRST_OPEN,
                        totalBudgetMs = 1_000L,
                        clockMs = { virtualClockMs() },
                    )
                    runCatching {
                        harness.client.fetchTrajectoryStepsProtobuf(
                            cascadeId = "cas-f1-fail-$idx",
                            startIndex = 0,
                            endIndex = 5,
                            instanceUuidOverride = HOST_A,
                            allowCrossHostFailover = false,
                            allowNonCriticalRepair = false,
                            repairUnknownSteps = false,
                            deadlineBudget = budget,
                        )
                    }
                }
            }

            advanceTimeBy(2_700L)
            runCurrent()
            val outcomes = callerJobs.awaitAll()
            outcomes.forEach { outcome ->
                val err = outcome.exceptionOrNull() as? AntigravityRpcError.HttpError
                assertTrue(err != null, "Expected 504 timeout for short-budget caller, got $outcome")
                assertEquals(504, err.statusCode)
            }
            assertEquals(1, harness.callsOf("GetWorkspaceInfos", HOST_A).size)
            assertTrue(harness.arbiter.hostSnapshot(HOST_A).halfOpenProbeInFlight)

            // At 3000ms the single probe fails (no inner HTTP 503 retry) and re-opens the circuit.
            advanceTimeBy(300L)
            runCurrent()
            assertEquals(1, harness.callsOf("GetWorkspaceInfos", HOST_A).size)
            assertEquals(0, harness.callsOf("GetCascadeTrajectorySteps", HOST_A).size)
            val reopenedSnap = harness.arbiter.hostSnapshot(HOST_A)
            assertEquals(HostCircuitState.CIRCUIT_OPEN, reopenedSnap.circuitState)
            assertFalse(reopenedSnap.halfOpenProbeInFlight)
            assertEquals(previousOpenSnap.circuitBackoffAttempt + 1, reopenedSnap.circuitBackoffAttempt)
            assertEquals(
                SmartHeartbeatCoordinator.HALF_OPEN_PROBE_BUDGET_INITIAL_MS,
                harness.arbiter.halfOpenProbeBudgetMs(HOST_A),
                "Fast HTTP 503 refusal must not raise the half-open probe timeout budget",
            )
        } finally {
            harness.close()
        }
    }

    @Test
    fun patientProbeGrowsTo10sForSlowHostAndResetsAfterAlive() = runTest {
        val harness = createHarness { call ->
            when (call.rpcMethod) {
                "GetWorkspaceInfos" -> {
                    delay(8_000L)
                    HttpStatusCode.OK to EMPTY_JSON_PROXY_BODY
                }
                "GetCascadeTrajectorySteps" -> HttpStatusCode.OK to buildStepsResponseBody()
                else -> HttpStatusCode.OK to EMPTY_JSON_PROXY_BODY
            }
        }
        try {
            harness.client.resolveCloudRelayInstance()
            moveHostToHalfOpen(harness.arbiter, HOST_A)
            harness.clearCalls()
            assertEquals(
                SmartHeartbeatCoordinator.HALF_OPEN_PROBE_BUDGET_INITIAL_MS,
                harness.arbiter.halfOpenProbeBudgetMs(HOST_A),
            )

            // Probe 1 uses the initial 5s budget and times out against the 8s host.
            val probe1Start = testScheduler.currentTime
            val err1 = assertFailsWith<AntigravityRpcError.HttpError> {
                harness.client.fetchTrajectoryStepsProtobuf(
                    cascadeId = "cas-f2-slow-1",
                    startIndex = 0,
                    endIndex = 5,
                    instanceUuidOverride = HOST_A,
                    allowCrossHostFailover = false,
                    allowNonCriticalRepair = false,
                    repairUnknownSteps = false,
                )
            }
            assertEquals(503, err1.statusCode)
            assertTrue(err1.body.startsWith("CIRCUIT_OPEN:"))
            assertEquals(
                SmartHeartbeatCoordinator.HALF_OPEN_PROBE_BUDGET_INITIAL_MS,
                testScheduler.currentTime - probe1Start,
            )
            val reopenedSnap = harness.arbiter.hostSnapshot(HOST_A)
            assertEquals(HostCircuitState.CIRCUIT_OPEN, reopenedSnap.circuitState)
            assertEquals(
                SmartHeartbeatCoordinator.HALF_OPEN_PROBE_BUDGET_EXTENDED_MS,
                harness.arbiter.halfOpenProbeBudgetMs(HOST_A),
            )
            assertEquals(1, harness.callsOf("GetWorkspaceInfos", HOST_A).size)
            assertEquals(0, harness.callsOf("GetCascadeTrajectorySteps", HOST_A).size)

            // After the 4s cooldown expires, Probe 2 runs with the 10s budget and succeeds at 8s.
            val cooldownMs = reopenedSnap.circuitOpenUntilMs - reopenedSnap.circuitOpenedAtMs
            assertEquals(4_000L, cooldownMs)
            advanceTimeBy(cooldownMs)
            assertEquals(HostCircuitState.HALF_OPEN, harness.arbiter.effectiveCircuitState(HOST_A))

            val probe2Start = testScheduler.currentTime
            val steps = harness.client.fetchTrajectoryStepsProtobuf(
                cascadeId = "cas-f2-slow-2",
                startIndex = 0,
                endIndex = 5,
                instanceUuidOverride = HOST_A,
                allowCrossHostFailover = false,
                allowNonCriticalRepair = false,
                repairUnknownSteps = false,
            )
            assertEquals(5, steps.size)
            assertEquals(8_000L, testScheduler.currentTime - probe2Start)
            assertEquals(2, harness.callsOf("GetWorkspaceInfos", HOST_A).size)
            assertEquals(1, harness.callsOf("GetCascadeTrajectorySteps", HOST_A).size)
            assertEquals(HostCircuitState.HEALTHY, harness.arbiter.effectiveCircuitState(HOST_A))
            assertEquals(
                SmartHeartbeatCoordinator.HALF_OPEN_PROBE_BUDGET_INITIAL_MS,
                harness.arbiter.halfOpenProbeBudgetMs(HOST_A),
                "Probe budget must reset to 5s once a probe ends ALIVE",
            )
        } finally {
            harness.close()
        }
    }

    @Test
    fun threeHalfOpenProbeTimeoutsStepBudget5s10s20sCap20s() = runTest {
        val harness = createHarness { call ->
            when (call.rpcMethod) {
                "GetWorkspaceInfos" -> awaitCancellation()
                else -> HttpStatusCode.OK to buildStepsResponseBody()
            }
        }
        try {
            harness.client.resolveCloudRelayInstance()
            moveHostToHalfOpen(harness.arbiter, HOST_A)
            harness.clearCalls()

            val expectedBudgetsBefore = listOf(
                SmartHeartbeatCoordinator.HALF_OPEN_PROBE_BUDGET_INITIAL_MS,
                SmartHeartbeatCoordinator.HALF_OPEN_PROBE_BUDGET_EXTENDED_MS,
                SmartHeartbeatCoordinator.HALF_OPEN_PROBE_BUDGET_MAX_MS,
            )
            val expectedBudgetsAfter = listOf(
                SmartHeartbeatCoordinator.HALF_OPEN_PROBE_BUDGET_EXTENDED_MS,
                SmartHeartbeatCoordinator.HALF_OPEN_PROBE_BUDGET_MAX_MS,
                SmartHeartbeatCoordinator.HALF_OPEN_PROBE_BUDGET_MAX_MS,
            )
            val expectedCooldowns = listOf(4_000L, 8_000L, 16_000L)

            for (attempt in 0 until 3) {
                assertEquals(expectedBudgetsBefore[attempt], harness.arbiter.halfOpenProbeBudgetMs(HOST_A))
                val startedAt = testScheduler.currentTime
                val err = assertFailsWith<AntigravityRpcError.HttpError> {
                    harness.client.fetchTrajectoryStepsProtobuf(
                        cascadeId = "cas-f2-cap-$attempt",
                        startIndex = 0,
                        endIndex = 5,
                        instanceUuidOverride = HOST_A,
                        allowCrossHostFailover = false,
                        allowNonCriticalRepair = false,
                        repairUnknownSteps = false,
                    )
                }
                assertEquals(503, err.statusCode)
                assertEquals(
                    expectedBudgetsBefore[attempt],
                    testScheduler.currentTime - startedAt,
                    "Probe attempt #$attempt must wait its full budget without inner clamp",
                )
                assertEquals(attempt + 1, harness.callsOf("GetWorkspaceInfos", HOST_A).size)
                assertEquals(expectedBudgetsAfter[attempt], harness.arbiter.halfOpenProbeBudgetMs(HOST_A))
                val snap = harness.arbiter.hostSnapshot(HOST_A)
                assertEquals(HostCircuitState.CIRCUIT_OPEN, snap.circuitState)
                val cooldownMs = snap.circuitOpenUntilMs - snap.circuitOpenedAtMs
                assertEquals(expectedCooldowns[attempt], cooldownMs)

                if (attempt < 2) {
                    advanceTimeBy(cooldownMs)
                    assertEquals(HostCircuitState.HALF_OPEN, harness.arbiter.effectiveCircuitState(HOST_A))
                }
            }

            // Explicit user reconnect resets the elevated probe budget back to 5s.
            harness.arbiter.notifyExplicitUserReconnect(HOST_A)
            assertEquals(HostCircuitState.HALF_OPEN, harness.arbiter.effectiveCircuitState(HOST_A))
            assertEquals(
                SmartHeartbeatCoordinator.HALF_OPEN_PROBE_BUDGET_INITIAL_MS,
                harness.arbiter.halfOpenProbeBudgetMs(HOST_A),
            )
        } finally {
            harness.close()
        }
    }

    @Test
    fun fastUnregisteredRefusalDoesNotRaiseProbeBudget() = runTest {
        val boqTunnelNotFound =
            """[,[9,"tunnel not found",[["type.googleapis.com/google.rpc.ErrorInfo",["TUNNEL_UNAVAILABLE","cloudcode-pa.googleapis.com"]]]]]"""
        var probeCallIndex = 0
        val harness = createHarness { call ->
            when (call.rpcMethod) {
                "GetWorkspaceInfos" -> {
                    probeCallIndex += 1
                    if (probeCallIndex == 1) {
                        HttpStatusCode.BadRequest to boqTunnelNotFound
                    } else {
                        throw RuntimeException("connection reset by peer")
                    }
                }
                else -> HttpStatusCode.OK to buildStepsResponseBody()
            }
        }
        try {
            harness.client.resolveCloudRelayInstance()
            val previousOpenSnap = moveHostToHalfOpen(harness.arbiter, HOST_A)
            harness.clearCalls()
            assertEquals(
                SmartHeartbeatCoordinator.HALF_OPEN_PROBE_BUDGET_INITIAL_MS,
                harness.arbiter.halfOpenProbeBudgetMs(HOST_A),
            )

            // Fast INSTANCE_NOT_REGISTERED / TUNNEL_UNAVAILABLE refusal re-opens circuit without raising budget.
            val err1 = assertFailsWith<AntigravityRpcError.HttpError> {
                harness.client.fetchTrajectoryStepsProtobuf(
                    cascadeId = "cas-f2-unregistered",
                    startIndex = 0,
                    endIndex = 5,
                    instanceUuidOverride = HOST_A,
                    allowCrossHostFailover = false,
                    allowNonCriticalRepair = false,
                    repairUnknownSteps = false,
                )
            }
            assertEquals(503, err1.statusCode)
            assertTrue(err1.body.startsWith("CIRCUIT_OPEN:"))
            assertEquals(1, harness.callsOf("GetWorkspaceInfos", HOST_A).size)
            val snap1 = harness.arbiter.hostSnapshot(HOST_A)
            assertEquals(HostCircuitState.CIRCUIT_OPEN, snap1.circuitState)
            assertEquals(previousOpenSnap.circuitBackoffAttempt + 1, snap1.circuitBackoffAttempt)
            assertEquals(
                SmartHeartbeatCoordinator.HALF_OPEN_PROBE_BUDGET_INITIAL_MS,
                harness.arbiter.halfOpenProbeBudgetMs(HOST_A),
            )

            // Fast transport error before budget expiry also does not retry or raise the budget.
            advanceTimeBy(snap1.circuitOpenUntilMs - snap1.circuitOpenedAtMs)
            assertEquals(HostCircuitState.HALF_OPEN, harness.arbiter.effectiveCircuitState(HOST_A))

            val err2 = assertFailsWith<AntigravityRpcError.HttpError> {
                harness.client.fetchTrajectoryStepsProtobuf(
                    cascadeId = "cas-f2-transport-err",
                    startIndex = 0,
                    endIndex = 5,
                    instanceUuidOverride = HOST_A,
                    allowCrossHostFailover = false,
                    allowNonCriticalRepair = false,
                    repairUnknownSteps = false,
                )
            }
            assertEquals(503, err2.statusCode)
            assertEquals(
                2,
                harness.callsOf("GetWorkspaceInfos", HOST_A).size,
                "Transport error during half-open probe must not trigger an inner retry",
            )
            assertEquals(
                SmartHeartbeatCoordinator.HALF_OPEN_PROBE_BUDGET_INITIAL_MS,
                harness.arbiter.halfOpenProbeBudgetMs(HOST_A),
            )
        } finally {
            harness.close()
        }
    }

    @Test
    fun phonePathSilentProbeKeepsHalfOpenAndAllowsNextProbe() = runTest {
        var phonePathSilent = true
        val harness = createHarness { call ->
            when (call.rpcMethod) {
                "GetWorkspaceInfos" -> if (phonePathSilent) {
                    HttpStatusCode.GatewayTimeout to
                        "ProxyCommand/GetWorkspaceInfos timed out (${AntigravityRpcError.PHONE_PATH_SILENT_MARKER})"
                } else {
                    HttpStatusCode.OK to EMPTY_JSON_PROXY_BODY
                }
                "GetCascadeTrajectorySteps" -> HttpStatusCode.OK to buildStepsResponseBody()
                else -> HttpStatusCode.OK to EMPTY_JSON_PROXY_BODY
            }
        }
        try {
            harness.client.resolveCloudRelayInstance()
            val openSnapBefore = moveHostToHalfOpen(harness.arbiter, HOST_A)
            val snapBefore = harness.arbiter.hostSnapshot(HOST_A)
            harness.clearCalls()

            val err = assertFailsWith<AntigravityRpcError.HttpError> {
                harness.client.fetchTrajectoryStepsProtobuf(
                    cascadeId = "cas-f3-phone-silent",
                    startIndex = 0,
                    endIndex = 5,
                    instanceUuidOverride = HOST_A,
                    allowCrossHostFailover = false,
                    allowNonCriticalRepair = false,
                    repairUnknownSteps = false,
                )
            }
            assertEquals(503, err.statusCode)
            assertTrue(err.body.startsWith("CIRCUIT_OPEN:"))

            // Circuit stays HALF_OPEN with identical backoff index, failure count, and probe budget.
            val snapAfterSilent = harness.arbiter.hostSnapshot(HOST_A)
            assertEquals(HostCircuitState.HALF_OPEN, snapAfterSilent.circuitState)
            assertFalse(snapAfterSilent.halfOpenProbeInFlight)
            assertEquals(openSnapBefore.circuitBackoffAttempt, snapAfterSilent.circuitBackoffAttempt)
            assertEquals(snapBefore.consecutiveIndependentE2eFailures, snapAfterSilent.consecutiveIndependentE2eFailures)
            assertEquals(
                SmartHeartbeatCoordinator.HALF_OPEN_PROBE_BUDGET_INITIAL_MS,
                harness.arbiter.halfOpenProbeBudgetMs(HOST_A),
            )
            assertEquals(1, harness.callsOf("GetWorkspaceInfos", HOST_A).size)
            assertEquals(0, harness.callsOf("GetCascadeTrajectorySteps", HOST_A).size)

            // Next caller immediately probes again without waiting out a new cooldown.
            phonePathSilent = false
            val steps = harness.client.fetchTrajectoryStepsProtobuf(
                cascadeId = "cas-f3-after-phone-recovers",
                startIndex = 0,
                endIndex = 5,
                instanceUuidOverride = HOST_A,
                allowCrossHostFailover = false,
                allowNonCriticalRepair = false,
                repairUnknownSteps = false,
            )
            assertEquals(5, steps.size)
            assertEquals(2, harness.callsOf("GetWorkspaceInfos", HOST_A).size)
            assertEquals(1, harness.callsOf("GetCascadeTrajectorySteps", HOST_A).size)
            assertEquals(HostCircuitState.HEALTHY, harness.arbiter.effectiveCircuitState(HOST_A))
        } finally {
            harness.close()
        }
    }

    @Test
    fun singleFailedHalfOpenProbeVotesOnceAndAdvancesBackoffOneStep() = runTest {
        var attempt = 0
        val harness = createHarness { call ->
            when (call.rpcMethod) {
                "GetWorkspaceInfos" -> {
                    attempt += 1
                    if (attempt == 1) {
                        awaitCancellation()
                    } else {
                        HttpStatusCode.BadGateway to """[14,"bad gateway"]"""
                    }
                }
                else -> HttpStatusCode.OK to buildStepsResponseBody()
            }
        }
        try {
            harness.client.resolveCloudRelayInstance()
            val initialOpenSnap = moveHostToHalfOpen(harness.arbiter, HOST_A)
            val initialFailures = harness.arbiter.hostSnapshot(HOST_A).consecutiveIndependentE2eFailures
            harness.clearCalls()
            assertEquals(1, initialOpenSnap.circuitBackoffAttempt)
            assertEquals(2_000L, initialOpenSnap.circuitOpenUntilMs - initialOpenSnap.circuitOpenedAtMs)

            // Timeout failure: exactly 1 vote recorded and cooldown steps 2s -> 4s (not 8s).
            assertFailsWith<AntigravityRpcError.HttpError> {
                harness.client.fetchTrajectoryStepsProtobuf(
                    cascadeId = "cas-f4-timeout-vote",
                    startIndex = 0,
                    endIndex = 5,
                    instanceUuidOverride = HOST_A,
                    allowCrossHostFailover = false,
                    allowNonCriticalRepair = false,
                    repairUnknownSteps = false,
                )
            }
            val afterTimeoutSnap = harness.arbiter.hostSnapshot(HOST_A)
            assertEquals(HostCircuitState.CIRCUIT_OPEN, afterTimeoutSnap.circuitState)
            assertEquals(initialFailures + 1, afterTimeoutSnap.consecutiveIndependentE2eFailures)
            assertEquals(2, afterTimeoutSnap.circuitBackoffAttempt)
            assertEquals(4_000L, afterTimeoutSnap.circuitOpenUntilMs - afterTimeoutSnap.circuitOpenedAtMs)
            assertEquals(1, harness.callsOf("GetWorkspaceInfos", HOST_A).size)

            // Fast HTTP 502 failure: still 1 wire request (no inner 502 retry), 1 vote, cooldown 4s -> 8s (not 16s).
            advanceTimeBy(4_000L)
            assertEquals(HostCircuitState.HALF_OPEN, harness.arbiter.effectiveCircuitState(HOST_A))
            assertFailsWith<AntigravityRpcError.HttpError> {
                harness.client.fetchTrajectoryStepsProtobuf(
                    cascadeId = "cas-f4-http502-vote",
                    startIndex = 0,
                    endIndex = 5,
                    instanceUuidOverride = HOST_A,
                    allowCrossHostFailover = false,
                    allowNonCriticalRepair = false,
                    repairUnknownSteps = false,
                )
            }
            val afterHttp502Snap = harness.arbiter.hostSnapshot(HOST_A)
            assertEquals(HostCircuitState.CIRCUIT_OPEN, afterHttp502Snap.circuitState)
            assertEquals(initialFailures + 2, afterHttp502Snap.consecutiveIndependentE2eFailures)
            assertEquals(3, afterHttp502Snap.circuitBackoffAttempt)
            assertEquals(8_000L, afterHttp502Snap.circuitOpenUntilMs - afterHttp502Snap.circuitOpenedAtMs)
            assertEquals(2, harness.callsOf("GetWorkspaceInfos", HOST_A).size)
        } finally {
            harness.close()
        }
    }

    @Test
    fun explicitUserReconnectProbesOnceThenAdmitsRequest() = runTest {
        val harness = createHarness { call ->
            when (call.rpcMethod) {
                "GetWorkspaceInfos" -> {
                    delay(50L)
                    HttpStatusCode.OK to EMPTY_JSON_PROXY_BODY
                }
                "GetCascadeTrajectorySteps" -> HttpStatusCode.OK to buildStepsResponseBody()
                else -> HttpStatusCode.OK to EMPTY_JSON_PROXY_BODY
            }
        }
        try {
            harness.client.resolveCloudRelayInstance()
            harness.arbiter.recordTargetBusinessEvidence(hostId = HOST_A, nowMs = virtualClockMs())
            repeat(5) {
                harness.arbiter.recordTargetFailure(
                    hostId = HOST_A,
                    isConfirmedUnregistered = true,
                    isConfirmedTunnelFailure = true,
                    nowMs = virtualClockMs(),
                )
            }
            assertEquals(HostCircuitState.CIRCUIT_OPEN, harness.arbiter.effectiveCircuitState(HOST_A))
            harness.clearCalls()

            // Before explicit user reconnect, the request is rejected locally while CIRCUIT_OPEN.
            val blockedErr = assertFailsWith<AntigravityRpcError.HttpError> {
                harness.client.fetchTrajectoryStepsProtobuf(
                    cascadeId = "cas-reconnect-blocked",
                    startIndex = 0,
                    endIndex = 5,
                    instanceUuidOverride = HOST_A,
                    allowCrossHostFailover = false,
                    allowNonCriticalRepair = false,
                    repairUnknownSteps = false,
                )
            }
            assertEquals(503, blockedErr.statusCode)
            assertTrue(blockedErr.body.startsWith("CIRCUIT_OPEN:"))
            assertTrue(harness.calls.isEmpty())

            // Explicit user reconnect transitions CIRCUIT_OPEN -> HALF_OPEN immediately;
            // one request runs exactly one GetWorkspaceInfos probe, then sends the request, leaving HEALTHY.
            harness.arbiter.notifyExplicitUserReconnect(HOST_A)
            assertEquals(HostCircuitState.HALF_OPEN, harness.arbiter.effectiveCircuitState(HOST_A))

            val steps = harness.client.fetchTrajectoryStepsProtobuf(
                cascadeId = "cas-reconnect-ok",
                startIndex = 0,
                endIndex = 5,
                instanceUuidOverride = HOST_A,
                allowCrossHostFailover = false,
                allowNonCriticalRepair = false,
                repairUnknownSteps = false,
            )
            assertEquals(5, steps.size)
            assertEquals(
                listOf("GetWorkspaceInfos", "GetCascadeTrajectorySteps"),
                harness.calls.filter { it.targetUuid == HOST_A }.map { it.rpcMethod },
            )
            assertEquals(HostCircuitState.HEALTHY, harness.arbiter.effectiveCircuitState(HOST_A))
        } finally {
            harness.close()
        }
    }

    private companion object {
        const val HOST_A = "inst-half-open-host-a"
        const val HOST_B = "inst-half-open-host-b"
        const val EPOCH_MS = 1_740_000_000_000L
        const val EMPTY_JSON_PROXY_BODY = """["e30=",[["content-type","application/json"]]]"""
    }
}
