package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RunCommandPayload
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okio.ByteString.Companion.toByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Comprehensive P0-2 & P0-4 wire-level regression suite verifying:
 * - Priority reserve-protected `RelayReadPriorityGate` (2 blocked 12s background reads never starve chat open)
 * - Queue wait exits cleanly on `OperationDeadlineBudget` expiry with zero permit leaks
 * - Circuit-breaker open & exhausted budget fail fast with zero fallback RPCs
 * - P0-4 unknown total (`known=0` + cached max index 867, sparse 878 cache, negative-index 400 unsupported)
 * - P0-4 shrink-only network budget (`VERY_WEAK` = 8 and `WEAK` = 15 reach the wire on 3701/10000-step chats)
 * - P0-4 `3 -> 8 -> 12` short session legitimate zero-read accounting & grown step reporting
 * - P0-4 `[0, *)` unbounded counting fix (never misclassified as bounded page)
 */
class ChatFirstOpenP0ProtocolTest {

    private val json = Json { ignoreUnknownKeys = true }

    private data class WireCall(
        val method: String,
        val contentType: String,
        val protoStepOffset: Int?,
        val initialStepsPageBounds: JsonObject?,
    )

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

    private fun buildBinaryChatSteps(range: IntRange, toolOnly: Boolean = false): ByteArray {
        var out = ByteArray(0)
        for (i in range) {
            val stepPayload = if (toolOnly) {
                encodeVarint(0x08) + encodeVarint(21) + // RUN_COMMAND
                    encodeVarint(0x20) + encodeVarint(3) + // DONE
                    encodeTagLen(0xEA, encodeTagLen(0x0A, "echo step-$i".encodeToByteArray()))
            } else {
                encodeVarint(0x08) + encodeVarint(15) + // PLANNER_RESPONSE
                    encodeVarint(0x20) + encodeVarint(3) + // DONE
                    encodeTagLen(0xA2, encodeTagLen(0x0A, "Reply #$i".encodeToByteArray()))
            }
            out += encodeTagLen(0x0A, stepPayload)
        }
        return out
    }

    private fun createRelayClient(
        instanceUuid: String,
        recorded: MutableList<WireCall>,
        trace: OperationDiagnosticTrace = OperationDiagnosticTrace(),
        handler: suspend (WireCall) -> Pair<HttpStatusCode, String>,
    ): AntigravityKmpRpcClient {
        val mutex = Mutex()
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            val bodyBytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
            val bodyText = bodyBytes.decodeToString()
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = """[[["$instanceUuid",["demo-mac","2.36.0",true],1,[1740000000,0]]],5]""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/ProxyCommand") -> {
                    val arr = json.parseToJsonElement(bodyText) as JsonArray
                    val method = (arr[1] as JsonPrimitive).content.substringAfterLast('/')
                    val b64 = (arr[2] as JsonPrimitive).content
                    val rawInner = CloudRelayJspbCodec.decodeBase64Flexible(b64) ?: ByteArray(0)
                    val hdrs = arr.getOrNull(3)?.toString().orEmpty()
                    val ct = if ("application/proto" in hdrs) "application/proto" else "application/json"
                    val offset = if (method == "GetCascadeTrajectorySteps" && ct == "application/proto") {
                        decodeProtoStepOffset(rawInner)
                    } else {
                        null
                    }
                    val call = WireCall(method, ct, offset, null)
                    mutex.withLock { recorded.add(call) }
                    val (status, resp) = handler(call)
                    respond(
                        content = resp,
                        status = status,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
                path.endsWith("/StreamProxyCommand") -> {
                    val arr = json.parseToJsonElement(bodyText) as JsonArray
                    val method = (arr[1] as JsonPrimitive).content.substringAfterLast('/')
                    val b64 = (arr[2] as JsonPrimitive).content
                    val rawInner = CloudRelayJspbCodec.decodeBase64Flexible(b64) ?: ByteArray(0)
                    val innerJsonText = if (rawInner.size > 5 && rawInner[0].toInt() == 0) {
                        rawInner.copyOfRange(5, rawInner.size).decodeToString()
                    } else {
                        rawInner.decodeToString()
                    }
                    val innerJson = runCatching {
                        json.parseToJsonElement(innerJsonText) as? JsonObject
                    }.getOrNull()
                    val bounds = innerJson?.get("initialStepsPageBounds") as? JsonObject
                    val call = WireCall(method, "application/connect+json", null, bounds)
                    mutex.withLock { recorded.add(call) }
                    val (status, resp) = handler(call)
                    respond(
                        content = resp,
                        status = status,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
                else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        return AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = instanceUuid,
                hostname = "demo-mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$instanceUuid",
                isOnline = true,
            ),
            sessionCookie = "SAPISID=test-sapisid; __Secure-1PSID=test-sid",
            relayApiKey = "AIzaSyTEST000000000000000000000000000000",
            httpClientOverride = HttpClient(engine),
        ).also { it.operationTrace = trace }
    }

    @Test
    fun p02TwoBlockedLowPriorityReadsNeverStarveActiveChatOpenAndQueueRespectsDeadline() = runTest {
        withContext(Dispatchers.Default) {
            val gate = RelayReadPriorityGate(
                maxTotalPermits = 3,
                maxBackgroundPermits = 2,
                maxForegroundPermits = 2,
            )
            val bg1Entered = CompletableDeferred<Unit>()
            val bg2Entered = CompletableDeferred<Unit>()
            val releaseBg = CompletableDeferred<Unit>()

            // Two low-priority background reads occupy both background slots for a long stall.
            val bg1 = async {
                gate.withPermit("GetAllCascadeTrajectories", SchedulerPriority.P4_METADATA) {
                    bg1Entered.complete(Unit)
                    releaseBg.await()
                }
            }
            val bg2 = async {
                gate.withPermit("GetWorkspaceInfos", SchedulerPriority.P3_RUNNING_PRELOAD) {
                    bg2Entered.complete(Unit)
                    releaseBg.await()
                }
            }
            bg1Entered.await()
            bg2Entered.await()

            // A 3rd low-priority read MUST queue and exit cleanly when its deadline expires.
            val bg3Budget = OperationDeadlineBudget(
                kind = OperationDeadlineKind.CHAT_FIRST_OPEN,
                totalBudgetMs = 80L,
            )
            assertFailsWith<RelayQueueDeadlineExceededException> {
                gate.withPermit(
                    method = "GetCascadeTrajectorySteps",
                    priority = SchedulerPriority.P3_RUNNING_PRELOAD,
                    deadlineBudget = bg3Budget,
                ) {
                    "should-not-run"
                }
            }

            // Active chat first-open (P1_ACTIVE_CHAT) MUST immediately acquire the reserved foreground slot!
            var fgQueueWaitMs = -1L
            val fgBudget = OperationDeadlineBudget(
                kind = OperationDeadlineKind.CHAT_FIRST_OPEN,
                totalBudgetMs = 2_000L,
            )
            val fgResult = gate.withPermit(
                method = "GetCascadeTrajectorySteps",
                priority = SchedulerPriority.P1_ACTIVE_CHAT,
                deadlineBudget = fgBudget,
                onAcquired = { waited -> fgQueueWaitMs = waited },
            ) {
                "foreground-ok"
            }
            assertEquals("foreground-ok", fgResult)
            assertTrue(fgQueueWaitMs in 0L..100L, "Expected immediate reserved slot for P1_ACTIVE_CHAT, got ${fgQueueWaitMs}ms")

            // Foreground step reads are STILL bounded (maxForegroundPermits = 2, NOT unconditionally bypassed).
            val fgHold1Entered = CompletableDeferred<Unit>()
            val releaseFgHold = CompletableDeferred<Unit>()
            val fgHold1 = async {
                gate.withPermit("GetCascadeTrajectorySteps", SchedulerPriority.P1_ACTIVE_CHAT) {
                    fgHold1Entered.complete(Unit)
                    releaseFgHold.await()
                }
            }
            fgHold1Entered.await()
            // Total slots now 3/3 (2 bg + 1 fg): a 2nd foreground read queues and exits on tight budget.
            val fg2Budget = OperationDeadlineBudget(
                kind = OperationDeadlineKind.CHAT_FIRST_OPEN,
                totalBudgetMs = 60L,
            )
            assertFailsWith<RelayQueueDeadlineExceededException> {
                gate.withPermit("GetCascadeTrajectorySteps", SchedulerPriority.P1_ACTIVE_CHAT, deadlineBudget = fg2Budget) {
                    "should-timeout"
                }
            }

            releaseFgHold.complete(Unit)
            releaseBg.complete(Unit)
            fgHold1.await()
            bg1.await()
            bg2.await()

            val snap = gate.snapshot()
            assertEquals(0, snap.activeForeground, "Zero leaked foreground permits")
            assertEquals(0, snap.activeBackground, "Zero leaked background permits")
            assertEquals(0, snap.queuedCount, "Zero stuck waiters")
            assertTrue(snap.totalQueueTimeouts >= 2L)
        }
    }

    @Test
    fun p02OpenCircuitBreakerAndExhaustedBudgetFailFastWithZeroWireFallbacks() = runTest {
        withContext(Dispatchers.Default) {
            val trace = OperationDiagnosticTrace()
            val calls = mutableListOf<WireCall>()
            val client = createRelayClient("inst-cb-1", calls, trace) {
                val b64 = buildBinaryChatSteps(0..2).toByteString().base64()
                HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
            }
            client.resolveCloudRelayInstance()
            calls.clear()

            // 1. Open circuit breaker -> fail fast with 0 HTTP calls.
            client.isHostCircuitOpenCheck = { true }
            val cbErr = assertFailsWith<AntigravityRpcError.HttpError> {
                client.fetchAllTrajectorySteps(cascadeId = "cas-cb", knownStepCount = 8)
            }
            assertTrue(OperationDeadlineBudget.isCircuitOpenError(cbErr))
            assertEquals(0, calls.size, "Open circuit breaker must dispatch zero wire calls")

            // 2. Exhausted CHAT_FIRST_OPEN deadline budget -> fail fast with 0 HTTP calls & record budgetExpired.
            client.isHostCircuitOpenCheck = { false }
            var nowMs = 10_000L
            val exhaustedBudget = OperationDeadlineBudget(
                kind = OperationDeadlineKind.CHAT_FIRST_OPEN,
                totalBudgetMs = 7_500L,
                clockMs = { nowMs },
            )
            nowMs += 7_500L
            val timeoutErr = assertFailsWith<AntigravityRpcError.HttpError> {
                client.fetchAllTrajectorySteps(
                    cascadeId = "cas-expired",
                    knownStepCount = 8,
                    deadlineBudget = exhaustedBudget,
                )
            }
            assertEquals(504, timeoutErr.statusCode)
            assertEquals(0, calls.size, "Exhausted budget must dispatch zero wire calls")
            assertTrue(trace.countersSnapshot().budgetExpiredCount >= 1L)
            assertFalse(exhaustedBudget.evaluateOutcomeDisposition().shouldMarkHostOffline)
        }
    }

    @Test
    fun p04VeryWeak8AndWeak15ReachWireWithoutLongSession20Inflation() = runTest {
        withContext(Dispatchers.Default) {
            for (total in listOf(3701, 10000)) {
                // VERY_WEAK (initialWindowSteps = 8) must reach the wire as offset = total - 8!
                val veryWeakCalls = mutableListOf<WireCall>()
                val veryWeakClient = createRelayClient("inst-vw-$total", veryWeakCalls) { call ->
                    val off = call.protoStepOffset ?: 0
                    val b64 = buildBinaryChatSteps(off until total).toByteString().base64()
                    HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
                }
                veryWeakClient.resolveCloudRelayInstance()
                // Drive Cloud Relay tracker into VERY_WEAK (relay-calibrated timeoutRate >= 0.45 / RTT >= 4500ms).
                repeat(4) { veryWeakClient.networkQualityTracker.recordControlRttSample(4_800L) }
                repeat(5) { veryWeakClient.networkQualityTracker.recordRequestOutcome(timedOut = true) }
                assertEquals(NetworkQualityTier.VERY_WEAK, veryWeakClient.currentNetworkBudget().tier)
                assertEquals(8, veryWeakClient.currentNetworkBudget().initialWindowSteps)

                val vwSteps = veryWeakClient.fetchAllTrajectorySteps(
                    cascadeId = "cas-vw-$total",
                    knownStepCount = total,
                    preferTailOnly = true,
                )
                assertEquals(8, vwSteps.size)
                assertEquals(total - 8, vwSteps.first().stepIndex)
                assertEquals(listOf(total - 8), veryWeakCalls.mapNotNull { it.protoStepOffset })

                // WEAK (initialWindowSteps = 15) must reach the wire as offset = total - 15 (NOT inflated to 20)!
                val weakCalls = mutableListOf<WireCall>()
                val weakClient = createRelayClient("inst-w-$total", weakCalls) { call ->
                    val off = call.protoStepOffset ?: 0
                    val b64 = buildBinaryChatSteps(off until total).toByteString().base64()
                    HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
                }
                weakClient.resolveCloudRelayInstance()
                // Drive Cloud Relay tracker into WEAK (relay-calibrated WEAK RTT >= 2500ms, < 4500ms).
                repeat(8) { weakClient.networkQualityTracker.recordControlRttSample(2_800L) }
                assertEquals(NetworkQualityTier.WEAK, weakClient.currentNetworkBudget().tier)
                assertEquals(15, weakClient.currentNetworkBudget().initialWindowSteps)

                val wSteps = weakClient.fetchAllTrajectorySteps(
                    cascadeId = "cas-w-$total",
                    knownStepCount = total,
                    preferTailOnly = true,
                )
                assertEquals(15, wSteps.size)
                assertEquals(total - 15, wSteps.first().stepIndex)
                assertEquals(listOf(total - 15), weakCalls.mapNotNull { it.protoStepOffset })
            }
        }
    }

    @Test
    fun p04UnknownTotalWithCachedMaxIndex867AndNegativeIndexUnsupportedNeverRequestsZero() = runTest {
        withContext(Dispatchers.Default) {
            // 1. known=0 with cached max index 867 -> effectiveKnown=868 -> bounded tail, ZERO offset=0!
            val trace1 = OperationDiagnosticTrace()
            val calls1 = mutableListOf<WireCall>()
            val client1 = createRelayClient("inst-unk-867", calls1, trace1) { call ->
                val off = call.protoStepOffset ?: 0
                val b64 = buildBinaryChatSteps(off until 868).toByteString().base64()
                HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
            }
            client1.resolveCloudRelayInstance()
            val cachedSparse = listOf(
                CascadeStep(
                    cascadeId = "cas-unk-867",
                    stepIndex = 867,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = PlannerResponsePayload(response = "Cached tail 867"),
                ),
            )
            val res1 = client1.fetchAllTrajectorySteps(
                cascadeId = "cas-unk-867",
                knownStepCount = 0,
                existingSteps = cachedSparse,
                preferTailOnly = true,
            )
            assertTrue(res1.isNotEmpty())
            assertTrue(calls1.none { it.protoStepOffset == 0 }, "known=0 + cachedMax=867 must NEVER request stepOffset=0")
            assertTrue(calls1.all { (it.protoStepOffset ?: 1) >= 848 }, "Expected bounded tail >= 848, got $calls1")
            assertEquals(0L, trace1.countersSnapshot().unboundedAttemptCount)

            // 2. Truly unknown total (known=0, empty cache) + negative-index HTTP 400 unsupported ->
            //    must BLOCK unbounded fallback (zero offset=0, zero GetCascadeTrajectory, unboundedBlockedCount > 0).
            val trace2 = OperationDiagnosticTrace()
            val calls2 = mutableListOf<WireCall>()
            val client2 = createRelayClient("inst-unk-neg400", calls2, trace2) { call ->
                if (call.method == "StreamAgentStateUpdates") {
                    HttpStatusCode.BadRequest to """[3,"negative page bounds unsupported"]"""
                } else {
                    HttpStatusCode.OK to """["e30=",[["content-type","application/json"]]]"""
                }
            }
            client2.resolveCloudRelayInstance()
            assertFailsWith<AntigravityRpcError.HttpError> {
                client2.fetchAllTrajectorySteps(
                    cascadeId = "cas-unk-empty",
                    knownStepCount = 0,
                    existingSteps = emptyList(),
                    preferTailOnly = true,
                    stepCountKnowledge = StepCountKnowledge.UNKNOWN,
                )
            }
            assertTrue(calls2.none { it.protoStepOffset == 0 }, "Must NEVER fall back to stepOffset=0 when negative slice is 400")
            assertTrue(calls2.none { it.method == "GetCascadeTrajectory" }, "Must NEVER fall back to unbounded GetCascadeTrajectory")
            assertTrue(calls2.none { it.method == "StreamAgentStateUpdates" && it.initialStepsPageBounds == null }, "Must NEVER retry StreamAgentStateUpdates without bounds")
            assertTrue(trace2.countersSnapshot().unboundedBlockedCount >= 1L, "Must record blocked unbounded attempt")
        }
    }

    @Test
    fun p04ShortSession3To8To12AndToolOnlyTailAndZeroStarCounting() = runTest {
        withContext(Dispatchers.Default) {
            // 1. Short session 3 -> 8 -> 12: legitimate short zero read, zero missing content, grown=4 logged.
            val trace = OperationDiagnosticTrace()
            val calls = mutableListOf<WireCall>()
            val client = createRelayClient("inst-short-12", calls, trace) { call ->
                // Server grew to 12 steps while summary still reports 8.
                val b64 = buildBinaryChatSteps(0 until 12).toByteString().base64()
                HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
            }
            client.resolveCloudRelayInstance()
            val shortSteps = client.fetchAllTrajectorySteps(
                cascadeId = "cas-short-3-8-12",
                knownStepCount = 8,
                preferTailOnly = true,
            )
            assertEquals(12, shortSteps.size)
            assertEquals(0, shortSteps.first().stepIndex)
            assertEquals(11, shortSteps.last().stepIndex)
            val counters = trace.countersSnapshot()
            assertEquals(1L, counters.legitimateShortZeroReadCount)
            assertEquals(0L, counters.unboundedAttemptCount)
            assertTrue(trace.recordsSnapshot().any { (it.stateTransition ?: "").contains("grown=4") })

            // 2. Direct unbounded `[0, *)` (`endIndex = 0`) MUST be counted as unboundedAttempt + fullHistory even on failure.
            val traceUnb = OperationDiagnosticTrace()
            val callsUnb = mutableListOf<WireCall>()
            val clientUnb = createRelayClient("inst-unb-count", callsUnb, traceUnb) {
                HttpStatusCode.GatewayTimeout to """[4,"timeout"]"""
            }
            clientUnb.resolveCloudRelayInstance()
            assertFailsWith<AntigravityRpcError.HttpError> {
                clientUnb.fetchTrajectoryStepsProtobuf("cas-unb", startIndex = 0, endIndex = 0)
            }
            assertEquals(1L, traceUnb.countersSnapshot().unboundedAttemptCount)
            assertTrue(traceUnb.countersSnapshot().rejectedCount >= 1L)
            assertEquals(0L, traceUnb.countersSnapshot().fullResponseCount)
            assertEquals(0L, traceUnb.countersSnapshot().boundedPageFetchCount)

            // 3. Tool-only tail on long session stays bounded and hasReadableConversationText == false.
            val toolCalls = mutableListOf<WireCall>()
            val toolClient = createRelayClient("inst-tool-tail", toolCalls) { call ->
                val off = call.protoStepOffset ?: 0
                val b64 = buildBinaryChatSteps(off until 300, toolOnly = true).toByteString().base64()
                HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
            }
            toolClient.resolveCloudRelayInstance()
            val toolSteps = toolClient.fetchAllTrajectorySteps("cas-tool-300", knownStepCount = 300)
            assertTrue(toolSteps.isNotEmpty())
            assertTrue(toolCalls.none { it.protoStepOffset == 0 })
            assertTrue(toolSteps.none { it.hasReadableConversationText }, "Tool-only steps must NOT be counted as readable conversation text")
        }
    }

    @Test
    fun chatFirstOpenReservesBudgetForBoundedStreamFallbackWhenUnaryTailAndCompactTimeOut() = runTest {
        withContext(Dispatchers.Default) {
            fun encodeStreamSnapshotResponse(cascadeId: String, indices: IntRange, totalLength: Int): String {
                val idxStr = indices.joinToString(",")
                val stepsStr = indices.joinToString(",") { idx ->
                    """{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Stream step #$idx"}}"""
                }
                val frame = """{"update":{"conversationId":"$cascadeId","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[$idxStr],"totalLength":$totalLength,"steps":[$stepsStr]}}}}"""
                val framed = ConnectEnvelope.encode(frame.encodeToByteArray()) +
                    ConnectEnvelope.encode("{}".encodeToByteArray(), flags = ConnectEnvelopeFlags.END_STREAM)
                return """["${framed.toByteString().base64()}",[["content-type","application/connect+json"]]]"""
            }

            // 1. Default 7.5s CHAT_FIRST_OPEN: tail (3.5s) + compact (2.0s) both time out ->
            //    2.0s reserve remains so bounded StreamAgentStateUpdates succeeds instead of BoundedHardStop.
            var nowMs1 = 10_000L
            val calls1 = mutableListOf<WireCall>()
            val client1 = createRelayClient("inst-reserve-1", calls1) { call ->
                when (call.method) {
                    "GetCascadeTrajectorySteps" -> {
                        if (call.protoStepOffset == 12) {
                            nowMs1 += 3_500L
                        } else {
                            nowMs1 += 2_000L
                        }
                        HttpStatusCode.GatewayTimeout to """[4,"timeout"]"""
                    }
                    "StreamAgentStateUpdates" -> {
                        HttpStatusCode.OK to encodeStreamSnapshotResponse("cas-reserve-1", 50..59, totalLength = 60)
                    }
                    else -> HttpStatusCode.OK to """["e30=",[["content-type","application/json"]]]"""
                }
            }
            client1.resolveCloudRelayInstance()
            calls1.clear()
            val budget1 = OperationDeadlineBudget(
                kind = OperationDeadlineKind.CHAT_FIRST_OPEN,
                totalBudgetMs = 7_500L,
                clockMs = { nowMs1 },
            )
            val steps1 = client1.fetchAllTrajectorySteps(
                cascadeId = "cas-reserve-1",
                knownStepCount = 60,
                preferTailOnly = true,
                deadlineBudget = budget1,
            )
            assertEquals(10, steps1.size, "Bounded stream fallback must recover tail steps after unary timeouts")
            assertEquals(50, steps1.first().stepIndex)
            assertEquals(59, steps1.last().stepIndex)
            val protoOffsets1 = calls1.filter { it.method == "GetCascadeTrajectorySteps" }.mapNotNull { it.protoStepOffset }
            assertEquals(listOf(12, 50), protoOffsets1, "Expected tail [12,60) then compact [50,60)")
            val streamCalls1 = calls1.filter { it.method == "StreamAgentStateUpdates" }
            assertEquals(1, streamCalls1.size, "Bounded StreamAgentStateUpdates fallback must execute within reserved budget")
            assertTrue(streamCalls1.single().initialStepsPageBounds != null, "Stream fallback must stay bounded")
            assertEquals(2_000L, budget1.remainingMs(), "Stream fallback must retain 2_000ms reserve after tail+compact timeouts")

            // 2. When tail alone consumes 4.2s (leaving 3.3s < 1.5s + 2.0s reserve), skip compact
            //    so bounded StreamAgentStateUpdates receives the full 3.3s remainder.
            var nowMs2 = 20_000L
            val calls2 = mutableListOf<WireCall>()
            val client2 = createRelayClient("inst-reserve-2", calls2) { call ->
                when (call.method) {
                    "GetCascadeTrajectorySteps" -> {
                        nowMs2 += 4_200L
                        HttpStatusCode.GatewayTimeout to """[4,"timeout"]"""
                    }
                    "StreamAgentStateUpdates" -> {
                        HttpStatusCode.OK to encodeStreamSnapshotResponse("cas-reserve-2", 50..59, totalLength = 60)
                    }
                    else -> HttpStatusCode.OK to """["e30=",[["content-type","application/json"]]]"""
                }
            }
            client2.resolveCloudRelayInstance()
            calls2.clear()
            val budget2 = OperationDeadlineBudget(
                kind = OperationDeadlineKind.CHAT_FIRST_OPEN,
                totalBudgetMs = 7_500L,
                clockMs = { nowMs2 },
            )
            val steps2 = client2.fetchAllTrajectorySteps(
                cascadeId = "cas-reserve-2",
                knownStepCount = 60,
                preferTailOnly = true,
                deadlineBudget = budget2,
            )
            assertEquals(10, steps2.size)
            val protoOffsets2 = calls2.filter { it.method == "GetCascadeTrajectorySteps" }.mapNotNull { it.protoStepOffset }
            assertEquals(listOf(12), protoOffsets2, "Compact retry must be skipped when it would dip into the stream fallback reserve")
            assertEquals(1, calls2.count { it.method == "StreamAgentStateUpdates" })
            assertEquals(3_300L, budget2.remainingMs())
        }
    }
}
