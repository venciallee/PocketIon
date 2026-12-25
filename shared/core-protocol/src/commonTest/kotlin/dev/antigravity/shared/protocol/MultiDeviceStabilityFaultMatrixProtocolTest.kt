package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import okio.ByteString.Companion.toByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Multi-device stability & sync fault-matrix protocol tests (P0-1, P0-3, P0-4, P1).
 * Establishes deterministic repros against the unfixed baseline and stays permanently green as a regression gate.
 */
class MultiDeviceStabilityFaultMatrixProtocolTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun decodeProtoStepOffset(req: ByteArray): Int {
        var pos = 0
        while (pos < req.size) {
            val tag = req[pos++].toInt() and 0xFF
            val fieldNum = tag ushr 3
            val wireType = tag and 0x07
            when (wireType) {
                2 -> {
                    var len = 0
                    var shift = 0
                    while (pos < req.size) {
                        val b = req[pos++].toInt() and 0xFF
                        len = len or ((b and 0x7F) shl shift)
                        if ((b and 0x80) == 0) break
                        shift += 7
                    }
                    pos += len
                }
                0 -> {
                    var v = 0
                    var shift = 0
                    while (pos < req.size) {
                        val b = req[pos++].toInt() and 0xFF
                        v = v or ((b and 0x7F) shl shift)
                        if ((b and 0x80) == 0) break
                        shift += 7
                    }
                    if (fieldNum == 2) return v
                }
                else -> return 0
            }
        }
        return 0
    }

    @Test
    fun p0_1_perHostDiagnosticsLineDoesNotLeakPeerSchedulingDecisions() {
        var nowMs = 100_000L
        val arbiter = SmartHeartbeatCoordinator(clockMs = { nowMs })
        val hostA = "host-a-uuid"
        val hostB = "host-b-uuid"

        arbiter.recordTargetBusinessEvidence(hostId = hostA, nowMs = nowMs)
        arbiter.recordTargetBusinessEvidence(hostId = hostB, nowMs = nowMs)
        arbiter.recordRelayListEvidence(reachableHostIds = setOf(hostA, hostB), nowMs = nowMs)
        arbiter.recordTargetFailure(
            hostId = hostA,
            isStrongAnomaly = true,
            isConfirmedUnregistered = true,
            nowMs = nowMs + 1_000L,
        )
        nowMs += 2_000L

        // Evaluate Host B (online, passive-fresh) first, then Host A (offline backoff).
        arbiter.evaluateNextSchedule(
            hostId = hostB,
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            networkProfile = HeartbeatNetworkProfile.GOOD_WIFI,
            isMeteredOrConstrained = false,
            isLowPowerMode = false,
            isStreamHealthy = true,
            nowMs = nowMs,
        )
        arbiter.evaluateNextSchedule(
            hostId = hostA,
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            networkProfile = HeartbeatNetworkProfile.GOOD_WIFI,
            isMeteredOrConstrained = false,
            isLowPowerMode = false,
            isStreamHealthy = false,
            nowMs = nowMs,
        )

        val lineA = arbiter.formatDiagnosticsLine(hostA, nowMs)
        val lineB = arbiter.formatDiagnosticsLine(hostB, nowMs)

        assertTrue(lineA.contains("state=offline"), "Host A line must show offline: $lineA")
        assertTrue(lineA.contains("next=offline-backoff"), "Host A line must show its own offline-backoff trigger: $lineA")
        assertTrue(lineB.contains("state=online"), "Host B line must show online: $lineB")
        assertTrue(
            lineB.contains("next=passive-fresh"),
            "Host B diagnostics must NOT leak Host A's offline-backoff trigger: $lineB",
        )
        assertFalse(
            lineB.contains("offline-backoff"),
            "Host B diagnostics must NOT contain Host A's offline-backoff: $lineB",
        )
    }

    @Test
    fun p0_1_duplicateDisplayNameDevicesNeverSilentlyRouteHostAToHostB() = runTest {
        withContext(Dispatchers.Default) {
            val hostAUuid = "11111111-1111-1111-1111-111111111111"
            val hostBUuid = "22222222-2222-2222-2222-222222222222"
            val proxiedTargets = mutableListOf<String>()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyBytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        // Two separate physical machines with identical plain display name "MacBook Pro":
                        // A is DISCONNECTED (status=2), B is CONNECTED (status=1).
                        content = """[[["$hostAUuid",["MacBook Pro","2.35.0",true],2,[1740000000,0]],["$hostBUuid",["MacBook Pro","2.35.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val arr = json.parseToJsonElement(bodyBytes.decodeToString()) as JsonArray
                        val target = (arr[0] as JsonPrimitive).content
                        proxiedTargets.add(target)
                        val respB64 = """{"workspaceInfos":[]}""".encodeToByteArray().toByteString().base64()
                        respond(
                            content = """["$respB64",[["content-type","application/json"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = hostAUuid,
                    hostname = "MacBook Pro",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$hostAUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            )
            client.resolveCloudRelayInstance(preferredIdentifier = hostAUuid, allowCrossHostFallback = false)

            assertFailsWith<Throwable>(
                "Strict request to offline Host A must fail instead of silently routing to same-name Host B",
            ) {
                client.callUnaryJson(
                    method = "GetWorkspaceInfos",
                    instanceUuidOverride = hostAUuid,
                    allowCrossHostFailover = false,
                )
            }
            assertFalse(
                hostBUuid in proxiedTargets,
                "Host B must NEVER receive a strict RPC targeted at same-name Host A: targets=$proxiedTargets",
            )
        }
    }

    @Test
    fun p0_3_relayNetworkTraceNeverMasksExplicitHostTunnelDownBehindSlowPhoneLink() {
        val trace = RelayNetworkTrace().apply { isSegmentProbeEnabled = true }
        val triggerSample = RelayRequestSample(
            method = "GetWorkspaceInfos",
            startedAtEpochMs = 10_000L,
            durationMs = 2_400L,
            outcome = RelayRequestOutcome.SERVER_ERROR,
            httpStatus = 503,
            isHostTunnelUnavailable = true,
        )
        // Phone-to-Relay RTT is slow (1800ms >= 1000ms) AND Desktop explicitly returned TUNNEL_UNAVAILABLE.
        val verdict = RelayNetworkTrace.classify(
            relayRttMs = 1_800L,
            relayHostStatus = RelayInstanceStatus.CONNECTED,
            hostRttMs = null,
            isHostTunnelUnavailable = true,
        )
        assertEquals(
            RelaySegmentVerdict.HOST_TUNNEL_DOWN,
            verdict,
            "Explicit isHostTunnelUnavailable=true must NEVER be masked as PHONE_TO_RELAY_SLOW",
        )

        val claim = trace.tryBeginProbe(triggerSample, nowMs = 10_000L)
        assertNotNull(claim)
        trace.finishProbe(
            claim = claim,
            result = RelaySegmentProbeResult(
                trigger = triggerSample,
                probedAtEpochMs = 10_500L,
                relayRttMs = 1_800L,
                relayHostStatus = RelayInstanceStatus.CONNECTED,
                hostRttMs = null,
                isHostTunnelUnavailable = true,
                verdict = verdict,
            ),
        )
        val report = trace.formatReportLines(nowMs = 12_000L).joinToString("\n")
        assertTrue(
            report.contains("host-tunnel-down=1"),
            "Report must count host-tunnel-down=1 instead of masking it as 0:\n$report",
        )
        assertTrue(
            report.contains("phone-relay-slow=1"),
            "Report must ALSO preserve the simultaneous slow phone-to-relay fact:\n$report",
        )
    }

    @Test
    fun p0_3_getRepoInfosIsClassifiedAsNonCriticalReadOnlyMethod() {
        assertTrue(
            ReadRequestPolicy.isWhitelistedReadOnlyMethod("GetRepoInfos"),
            "GetRepoInfos must be whitelisted as read-only so it does not invalidate host read caches",
        )
        assertFalse(
            ReadRequestPolicy.isMutatingWriteMethod("GetRepoInfos"),
            "GetRepoInfos must NOT be classified as a mutating write method",
        )
    }

    @Test
    fun p0_4_unknownTotalStepCountWithCachedTailNeverFallsBackToUnboundedZeroOn404() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-unknown-total-2715"
            val hostAUuid = "inst-unknown-2715"
            val wireOffsets = mutableListOf<Int>()
            val wireMethods = mutableListOf<String>()
            val trace = OperationDiagnosticTrace()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostAUuid",["demo-mac","2.35.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val methodPath = (arr[1] as JsonPrimitive).content
                        val method = methodPath.substringAfterLast('/')
                        wireMethods.add(method)
                        val payloadB64 = (arr[2] as JsonPrimitive).content
                        val inner = CloudRelayJspbCodec.decodeBase64Flexible(payloadB64) ?: ByteArray(0)
                        if (method == "GetCascadeTrajectorySteps") {
                            wireOffsets.add(decodeProtoStepOffset(inner))
                            val errB64 = """{"code":"not_found","message":"trajectory not found"}"""
                                .encodeToByteArray().toByteString().base64()
                            respond(
                                content = """["$errB64",[["content-type","application/json"],["x-http-status","404"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else if (method == "GetAllCascadeTrajectories") {
                            val respB64 = """{"trajectorySummaries":{}}""".encodeToByteArray().toByteString().base64()
                            respond(
                                content = """["$respB64",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            val errB64 = """{"code":"not_found","message":"trajectory not found"}"""
                                .encodeToByteArray().toByteString().base64()
                            respond(
                                content = """["$errB64",[["content-type","application/json"],["x-http-status","404"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = hostAUuid,
                    hostname = "demo-mac",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$hostAUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                httpClientOverride = HttpClient(engine),
            ).also { it.operationTrace = trace }
            client.resolveCloudRelayInstance()

            val cachedTail = (2669 until 2693).map { idx ->
                CascadeStep(
                    cascadeId = cid,
                    stepIndex = idx,
                    type = if (idx % 2 == 0) CortexStepType.USER_INPUT else CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    userInput = if (idx % 2 == 0) "u-$idx" else null,
                    plannerResponse = if (idx % 2 != 0) PlannerResponsePayload(response = "a-$idx") else null,
                )
            }

            // Summary is missing -> knownStepCount == 0 (UNKNOWN total!), while cache holds [2669, 2693).
            runCatching {
                client.fetchAllTrajectorySteps(
                    cascadeId = cid,
                    knownStepCount = 0,
                    isCloud = false,
                    instanceUuidOverride = hostAUuid,
                    existingSteps = cachedTail,
                    preferTailOnly = true,
                    allowFullHistory = false,
                )
            }

            assertFalse(
                0 in wireOffsets,
                "Unknown-total chat with cached tail [2669, 2693) MUST NEVER issue unbounded stepOffset=0! wireOffsets=$wireOffsets methods=$wireMethods",
            )
            assertFalse(
                "GetCascadeTrajectory" in wireMethods,
                "Unknown-total bounded open MUST NEVER fall back to unbounded GetCascadeTrajectory! methods=$wireMethods",
            )
            assertTrue(
                trace.countersSnapshot().unboundedBlockedCount >= 1L,
                "Blocked unbounded fallback must increment unboundedBlockedCount: ${trace.countersSnapshot()}",
            )
            assertEquals(
                0L,
                trace.countersSnapshot().unboundedAttemptCount,
                "Zero unbounded wire attempts must be issued on unknown-total cached tail: ${trace.countersSnapshot()}",
            )
        }
    }

    @Test
    fun p0_3_monotonicOperationDeadlineDeductsSingleBudgetWithoutResetting() {
        var virtualNowMs = 50_000L
        val deadline = MonotonicOperationDeadline(
            operationId = "op-budget-test",
            startedAtMs = virtualNowMs,
            totalBudgetMs = 4_500L,
        )
        assertEquals(4_500L, deadline.remainingMs(virtualNowMs))
        assertEquals(4_500L, deadline.clampTimeoutMs(10_000L, nowMs = virtualNowMs))

        // Attempt 1 consumes 2_800ms; remaining budget must shrink to 1_700ms (never reset to 10_000ms).
        virtualNowMs += 2_800L
        assertEquals(1_700L, deadline.remainingMs(virtualNowMs))
        assertEquals(1_700L, deadline.clampTimeoutMs(10_000L, nowMs = virtualNowMs))

        // Backoff + Attempt 2 consumes 1_500ms; only 200ms left (< 500ms minRequired) -> stops cleanly.
        virtualNowMs += 1_500L
        assertEquals(200L, deadline.remainingMs(virtualNowMs))
        assertEquals(null, deadline.clampTimeoutMs(10_000L, minRequiredMs = 500L, nowMs = virtualNowMs))

        virtualNowMs += 250L
        assertTrue(deadline.isExpired(virtualNowMs))
    }

    @Test
    fun p0_1_coalesceProbeSeparatesIncompatibleSemanticsAndIsolatesPerHostCircuitBreaker() = runTest {
        var nowMs = 200_000L
        // Both probes run on the test's own thread: "calls" is a plain counter.
        val arbiter = SmartHeartbeatCoordinator(clockMs = { nowMs }, probeScope = backgroundScope)
        val hostA = "breaker-host-a"
        val hostB = "breaker-host-b"

        arbiter.recordTargetBusinessEvidence(hostId = hostA, nowMs = nowMs)
        arbiter.recordTargetBusinessEvidence(hostId = hostB, nowMs = nowMs)

        // Two independent failures open Host A's circuit breaker ONLY; Host B stays closed & online.
        arbiter.recordTargetFailure(hostId = hostA, isStrongAnomaly = true, nowMs = nowMs)
        arbiter.recordTargetFailure(hostId = hostA, isStrongAnomaly = true, nowMs = nowMs + 100L)
        assertTrue(arbiter.isCircuitBreakerOpen(hostA, nowMs = nowMs + 200L), "Host A breaker must open after 2 independent failures")
        assertFalse(arbiter.isCircuitBreakerOpen(hostB, nowMs = nowMs + 200L), "Host B breaker must remain closed")
        assertEquals(HostCircuitState.CIRCUIT_OPEN, arbiter.hostSnapshot(hostA).circuitState)
        assertEquals(DeviceHealthState.NOT_RESPONDING, arbiter.hostSnapshot(hostA).healthState)
        assertEquals(HostCircuitState.HEALTHY, arbiter.hostSnapshot(hostB).circuitState)
        assertEquals(DeviceHealthState.ONLINE, arbiter.hostSnapshot(hostB).healthState)

        // Advance past breaker cooldown: strictly ONE half-open probe acquires the slot.
        nowMs += 60_000L
        assertTrue(arbiter.tryAcquireHalfOpenProbe(hostA, nowMs = nowMs), "First half-open probe must acquire slot")
        assertFalse(arbiter.tryAcquireHalfOpenProbe(hostA, nowMs = nowMs), "Second concurrent half-open probe must be gated")
        arbiter.releaseHalfOpenProbe(hostA, succeeded = true, nowMs = nowMs)
        assertFalse(arbiter.isCircuitBreakerOpen(hostA, nowMs = nowMs))

        // Coalescing compatibility: allowCrossHostFallback=false NEVER joins allowCrossHostFallback=true.
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val strictCall = async {
            arbiter.coalesceProbe(
                hostId = hostA,
                strength = ProbeStrength.STRONG_E2E,
                allowCrossHostFallback = false,
                preserveLiveCacheOnOffline = true,
            ) {
                calls += 1
                gate.await()
                "strict"
            }
        }
        val fallbackCall = async {
            arbiter.coalesceProbe(
                hostId = hostA,
                strength = ProbeStrength.STRONG_E2E,
                allowCrossHostFallback = true,
                preserveLiveCacheOnOffline = true,
            ) {
                calls += 1
                gate.await()
                "fallback"
            }
        }
        yield()
        gate.complete(Unit)
        assertEquals("strict", strictCall.await())
        assertEquals("fallback", fallbackCall.await())
        assertEquals(2, calls, "Incompatible allowCrossHostFallback callers must NEVER share one coalesced probe")
    }
}
