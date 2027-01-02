@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okio.ByteString.Companion.toByteString
import kotlin.time.TimeSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Virtual-clock & wire-level regression suite proving P0-1 invariants:
 * 1. Unknown-total (`known=0`) 2715-step incident with cached `[2669, 2693)` + delta 404 + LoadTrajectory 500
 *    emits ZERO unbounded `[0, *)` wire requests and keeps `unboundedAttemptCount == 0`.
 * 2. 878-step holey cache, 3701 & 10000-step cold/warm/reconnect, and unknown-total negative slice / summary recovery.
 * 3. Strict session/host ownership: blocks drift on missing summary, active cooldown, plain display name collision,
 *    or another online host; writes NEVER speculatively switch hosts; anonymized target-selection trace recorded.
 * 4. `OperationDiagnosticTrace.unboundedAttemptCount` counts open-ended `[0, *)` at dispatch (even on 404/500/cancel)
 *    with explicit caller `DiagnosticReadIntent`.
 * 5. `GetRepoInfos` 24.6s timeout never votes toward host offline strikes.
 * 6. `fetchBoundedHistoryPage` shares ONE monotonic deadline budget (`<= 10s`, never 2x12s) with gated shrink retry,
 *    and `probeHostReachability` stays bounded (`<= 5s/8s`) without blocking active host behind a 15s slow peer.
 */
class UnknownTotalAndHostOwnershipTest {

    private val json = Json { ignoreUnknownKeys = true }

    private data class WireCall(
        val targetUuid: String,
        val rpcMethod: String,
        val contentType: String,
        val protoStepOffset: Int?,
        val initialStepsPageBounds: JsonObject?,
        val rawBodyText: String,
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

    private fun buildCachedSteps(indices: List<Int>, cascadeId: String): List<CascadeStep> =
        indices.map { idx ->
            if (idx % 2 == 0) {
                CascadeStep(
                    cascadeId = cascadeId,
                    stepIndex = idx,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "User turn #$idx",
                )
            } else {
                CascadeStep(
                    cascadeId = cascadeId,
                    stepIndex = idx,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = PlannerResponsePayload(response = "Assistant reply #$idx"),
                )
            }
        }

    private fun parseRelayCall(path: String, bodyBytes: ByteArray): WireCall {
        val arr = json.parseToJsonElement(bodyBytes.decodeToString()) as JsonArray
        val targetUuid = (arr[0] as JsonPrimitive).content
        val rpcPath = (arr[1] as JsonPrimitive).content
        val method = rpcPath.substringAfterLast('/')
        val payloadB64 = (arr[2] as JsonPrimitive).content
        val innerBytes = CloudRelayJspbCodec.decodeBase64Flexible(payloadB64) ?: ByteArray(0)
        val headersArr = arr.getOrNull(3) as? JsonArray
        val ct = headersArr?.firstOrNull { entry ->
            val pair = entry as? JsonArray
            (pair?.getOrNull(0) as? JsonPrimitive)?.contentOrNull?.equals("content-type", ignoreCase = true) == true
        }?.let { ((it as JsonArray)[1] as JsonPrimitive).content } ?: ""

        if (path.endsWith("/StreamProxyCommand")) {
            val innerJsonText = if (innerBytes.size > 5) {
                innerBytes.copyOfRange(5, innerBytes.size).decodeToString()
            } else {
                "{}"
            }
            val innerObj = runCatching { json.parseToJsonElement(innerJsonText) as? JsonObject }.getOrNull()
            return WireCall(
                targetUuid = targetUuid,
                rpcMethod = method,
                contentType = ct,
                protoStepOffset = null,
                initialStepsPageBounds = innerObj?.get("initialStepsPageBounds") as? JsonObject,
                rawBodyText = innerJsonText,
            )
        }

        val stepOffset = if (method == "GetCascadeTrajectorySteps" && ct.contains("proto", ignoreCase = true)) {
            decodeProtoStepOffset(innerBytes)
        } else {
            null
        }
        return WireCall(
            targetUuid = targetUuid,
            rpcMethod = method,
            contentType = ct,
            protoStepOffset = stepOffset,
            initialStepsPageBounds = null,
            rawBodyText = if (ct.contains("json")) innerBytes.decodeToString() else "",
        )
    }

    private fun buildStreamSnapshotBoq(
        cascadeId: String,
        indices: IntRange,
        totalLength: Int,
    ): String {
        val idxStr = indices.joinToString(",")
        val stepsStr = indices.joinToString(",") { idx ->
            """{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Stream step #$idx"}}"""
        }
        val frame = """{"update":{"conversationId":"$cascadeId","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[$idxStr],"totalLength":$totalLength,"steps":[$stepsStr]}}}}"""
        val framed = ConnectEnvelope.encode(frame.encodeToByteArray()) +
            ConnectEnvelope.encode("{}".encodeToByteArray(), flags = ConnectEnvelopeFlags.END_STREAM)
        return """["${framed.toByteString().base64()}",[["content-type","application/connect+json"]]]"""
    }

    private fun buildListInstancesBody(instances: List<Pair<String, String>>): String {
        val entries = instances.joinToString(",") { (uuid, name) ->
            """["$uuid",["$name","2.36.0",true],1,[1740000000,0]]"""
        }
        return """[[$entries],5]"""
    }

    private fun createRelayClient(
        primaryUuid: String,
        primaryName: String = "demo01a2b3-dark-ray",
        instances: List<Pair<String, String>> = listOf(primaryUuid to primaryName),
        recorded: MutableList<WireCall>,
        trace: OperationDiagnosticTrace = OperationDiagnosticTrace(),
        onListInstances: (suspend () -> Pair<HttpStatusCode, String>)? = null,
        onProxy: suspend (WireCall) -> Pair<HttpStatusCode, String>,
    ): AntigravityKmpRpcClient {
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
            when {
                path.endsWith("/ListInstances") -> {
                    val (status, content) = onListInstances?.invoke()
                        ?: (HttpStatusCode.OK to buildListInstancesBody(instances))
                    respond(
                        content = content,
                        status = status,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
                path.endsWith("/ProxyCommand") || path.endsWith("/StreamProxyCommand") -> {
                    val call = parseRelayCall(path, bytes)
                    recorded.add(call)
                    val (status, content) = onProxy(call)
                    respond(
                        content = content,
                        status = status,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }
        return AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = primaryUuid,
                hostname = primaryName,
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$primaryUuid",
                isOnline = true,
            ),
            sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
            resolvedInstanceUuid = primaryUuid,
            httpClientOverride = HttpClient(engine),
        ).also {
            it.operationTrace = trace
            it.postWakeSettleDelayMs = 0L
        }
    }

    @Test
    fun incident2715UnknownTotalWithCached2669To2693Delta404AndLoad500EmitsZeroUnboundedWireRequests() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-2715-incident"
            val hostUuid = "inst-2715-host-a"
            val calls = mutableListOf<WireCall>()
            val trace = OperationDiagnosticTrace()

            val client = createRelayClient(
                primaryUuid = hostUuid,
                recorded = calls,
                trace = trace,
            ) { call ->
                when (call.rpcMethod) {
                    "GetCascadeTrajectorySteps" -> {
                        val errB64 = """{"code":"not_found","message":"trajectory not found"}""".encodeToByteArray().toByteString().base64()
                        HttpStatusCode.OK to """["$errB64",[["content-type","application/json"]],404]"""
                    }
                    "LoadTrajectory" -> {
                        HttpStatusCode.InternalServerError to """[13,"internal: failed to load trajectory"]"""
                    }
                    else -> HttpStatusCode.InternalServerError to """[13,"unexpected"]"""
                }
            }
            client.resolveCloudRelayInstance()

            // Exact field incident: 2715-step chat, missing summary (`knownStepCount = 0`), cached `[2669, 2693)` (24 steps)
            val cached = buildCachedSteps((2669 until 2693).toList(), cid)
            assertEquals(24, cached.size)

            val err = assertFailsWith<AntigravityRpcError.HttpError> {
                client.fetchAllTrajectorySteps(
                    cascadeId = cid,
                    knownStepCount = 0,
                    existingSteps = cached,
                    preferTailOnly = true,
                    totalKnowledge = StepTotalKnowledge.UNKNOWN,
                    readIntent = DiagnosticReadIntent.OPEN,
                )
            }
            assertEquals(500, err.statusCode)

            // ZERO unbounded [0, *) wire requests!
            val stepCalls = calls.filter { it.rpcMethod == "GetCascadeTrajectorySteps" }
            assertTrue(stepCalls.isNotEmpty(), "Expected bounded delta attempt at offset 2692")
            assertTrue(stepCalls.none { (it.protoStepOffset ?: 0) == 0 }, "MUST NEVER send stepOffset=0: $stepCalls")
            assertEquals(listOf(2692), stepCalls.map { it.protoStepOffset })
            assertTrue(calls.none { it.rpcMethod == "GetCascadeTrajectory" }, "MUST NEVER fall back to unbounded GetCascadeTrajectory")
            assertTrue(
                calls.filter { it.rpcMethod == "StreamAgentStateUpdates" }.none { it.initialStepsPageBounds == null },
                "MUST NEVER dispatch unbounded StreamAgentStateUpdates",
            )

            // OperationDiagnosticTrace accounting proves zero unbounded attempts
            val counters = trace.countersSnapshot()
            assertEquals(0L, counters.unboundedAttemptCount, "unboundedAttemptCount must remain 0")
            assertEquals(0L, counters.fullHistoryFetchCount, "fullHistoryFetchCount must remain 0")
            assertTrue(counters.boundedReadCount >= 1L)
            assertEquals(24, cached.size, "Caller cache remains untouched")

            // Verify diagnostic record preserves explicit caller ReadIntent (OPEN, not misclassified as PAGE_EARLIER)
            val stepRecord = trace.recordsSnapshot().firstOrNull { it.method == "GetCascadeTrajectorySteps(proto)" }
            assertNotNull(stepRecord)
            assertEquals(DiagnosticReadIntent.OPEN, stepRecord.readIntent)
            assertEquals(DiagnosticOperationKind.OPEN_CHAT, stepRecord.operationKind)
        }
    }

    @Test
    fun unknownTotalColdAndWarmAndHoley878And3701And10000NeverDispatchUnbounded() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "inst-bounded-scale"

            // A. 878-step holey cache with unknown summary (known=0): cached [0..99] + [850..877] -> lower bound 878 -> bounded tail 858
            run {
                val cid = "cas-878-holey-unknown"
                val calls = mutableListOf<WireCall>()
                val trace = OperationDiagnosticTrace()
                val client = createRelayClient(primaryUuid = hostUuid, recorded = calls, trace = trace) { call ->
                    val offset = call.protoStepOffset ?: 0
                    val b64 = buildBinaryChatSteps(offset until 878).toByteString().base64()
                    HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
                }
                client.resolveCloudRelayInstance()
                val holey = buildCachedSteps((0..99).toList() + (850..877).toList(), cid)
                val result = client.fetchAllTrajectorySteps(
                    cascadeId = cid,
                    knownStepCount = 0,
                    existingSteps = holey,
                    preferTailOnly = true,
                    readIntent = DiagnosticReadIntent.REFRESH,
                )
                assertTrue(result.isNotEmpty())
                val offsets = calls.filter { it.rpcMethod == "GetCascadeTrajectorySteps" }.map { it.protoStepOffset }
                assertEquals(listOf(858), offsets)
                assertEquals(0L, trace.countersSnapshot().unboundedAttemptCount)
            }

            // B. 3701-step cold open with unknown summary (known=0, no cache) -> negative tail slice [-window] on StreamAgentStateUpdates
            run {
                val cid = "cas-3701-cold-unknown"
                val calls = mutableListOf<WireCall>()
                val trace = OperationDiagnosticTrace()
                val client = createRelayClient(primaryUuid = hostUuid, recorded = calls, trace = trace) { call ->
                    when (call.rpcMethod) {
                        "StreamAgentStateUpdates" -> {
                            val start = (call.initialStepsPageBounds?.get("startIndex") as? JsonPrimitive)?.intOrNull
                            assertTrue(start != null && start < 0, "Cold unknown-total must use negative tail slice, got $call")
                            val count = -start
                            HttpStatusCode.OK to buildStreamSnapshotBoq(cid, (3701 - count) until 3701, totalLength = 3701)
                        }
                        else -> HttpStatusCode.InternalServerError to """[13,"should not send proto offset=0"]"""
                    }
                }
                client.resolveCloudRelayInstance()
                val steps = client.fetchAllTrajectorySteps(
                    cascadeId = cid,
                    knownStepCount = 0,
                    existingSteps = emptyList(),
                    preferTailOnly = true,
                )
                assertTrue(steps.isNotEmpty())
                assertTrue(calls.none { it.rpcMethod == "GetCascadeTrajectorySteps" && it.protoStepOffset == 0 })
                assertEquals(0L, trace.countersSnapshot().unboundedAttemptCount)
            }

            // C. 10000-step cold open when negative slice returns 400 -> lightweight summary recovery discovers 10000 -> fetches bounded tail [9980, 10000)
            run {
                val cid = "cas-10000-summary-recovery"
                val calls = mutableListOf<WireCall>()
                val trace = OperationDiagnosticTrace()
                val client = createRelayClient(primaryUuid = hostUuid, recorded = calls, trace = trace) { call ->
                    when (call.rpcMethod) {
                        "StreamAgentStateUpdates" -> {
                            HttpStatusCode.BadRequest to """[3,"invalid negative startIndex"]"""
                        }
                        "GetAllCascadeTrajectories" -> {
                            val summaryJson = """{"trajectorySummaries":{"$cid":{"summary":"Giant 10k session","stepCount":10000,"status":"CASCADE_RUN_STATUS_IDLE"}}}"""
                            val b64 = summaryJson.encodeToByteArray().toByteString().base64()
                            HttpStatusCode.OK to """["$b64",[["content-type","application/json"]]]"""
                        }
                        "GetCascadeTrajectorySteps" -> {
                            val offset = call.protoStepOffset ?: 0
                            assertTrue(offset > 0, "Recovered 10000-step session must fetch bounded tail, not offset=0")
                            val b64 = buildBinaryChatSteps(offset until 10000).toByteString().base64()
                            HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
                        }
                        else -> HttpStatusCode.NotFound to ""
                    }
                }
                client.resolveCloudRelayInstance()
                val steps = client.fetchAllTrajectorySteps(
                    cascadeId = cid,
                    knownStepCount = 0,
                    existingSteps = emptyList(),
                    preferTailOnly = true,
                )
                assertTrue(steps.isNotEmpty())
                assertTrue(steps.first().stepIndex >= 9950)
                assertTrue(calls.none { it.rpcMethod == "GetCascadeTrajectorySteps" && it.protoStepOffset == 0 })
                assertEquals(0L, trace.countersSnapshot().unboundedAttemptCount)
            }
        }
    }

    @Test
    fun operationDiagnosticTraceCountsUnboundedAttemptAtDispatchEvenOnFailure() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-unbounded-dispatch-test"
            val hostUuid = "inst-diag-accounting"
            val calls = mutableListOf<WireCall>()
            val trace = OperationDiagnosticTrace()
            val client = createRelayClient(primaryUuid = hostUuid, recorded = calls, trace = trace) { _ ->
                val errB64 = """{"code":"not_found","message":"trajectory not found"}""".encodeToByteArray().toByteString().base64()
                HttpStatusCode.OK to """["$errB64",[["content-type","application/json"]],404]"""
            }
            client.resolveCloudRelayInstance()

        // Explicit open-ended [0, *) request (startIndex=0, endIndex=0) that fails with 404:
        // previously fullHistoryFetchCount stayed 0 (blind spot!); now unboundedAttemptCount == 1 at dispatch!
        assertFailsWith<AntigravityRpcError.HttpError> {
            client.fetchTrajectoryStepsProtobuf(
                cascadeId = cid,
                startIndex = 0,
                endIndex = 0,
                readIntent = DiagnosticReadIntent.FULL_HISTORY,
            )
        }
        val counters = trace.countersSnapshot()
        assertEquals(1L, counters.unboundedAttemptCount, "Open-ended [0, *) must increment unboundedAttemptCount at dispatch even on 404")
        assertEquals(0L, counters.fullResponseCount, "Failed 404 request must NOT increment fullResponseCount")
        assertEquals(1L, counters.rejectedCount, "404 failure must increment rejectedCount")
        val report = trace.formatReportLines(nowMs = currentTimeMillis()).joinToString("\n")
        assertTrue(report.contains("unboundedAttempts=1"), "Diagnostic report must surface unboundedAttempts=1: $report")
        }
    }

    @Test
    fun strictHostOwnershipBlocksDriftOnCooldownDisplayNameCollisionAndWritesNeverSwitchHost() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-owned-host-a"
            val hostAUuid = "inst-host-a-uuid"
            val hostBUuid = "inst-host-b-uuid"
            val calls = mutableListOf<WireCall>()
            val trace = OperationDiagnosticTrace()

            // Two distinct machines colliding on plain display name "MacBook Pro"
            val client = createRelayClient(
                primaryUuid = hostAUuid,
                primaryName = "MacBook Pro",
                instances = listOf(hostAUuid to "MacBook Pro", hostBUuid to "MacBook Pro"),
                recorded = calls,
                trace = trace,
            ) { call ->
                if (call.rpcMethod == "SendUserCascadeMessage") {
                    val errB64 = """{"code":"not_found","message":"trajectory not found"}""".encodeToByteArray().toByteString().base64()
                    HttpStatusCode.OK to """["$errB64",[["content-type","application/json"]],404]"""
                } else {
                    val b64 = buildBinaryChatSteps(0 until 5).toByteString().base64()
                    HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
                }
            }
            client.resolveCloudRelayInstance()

        // 1. Pin cascade to Host A
        client.recordPinnedInstanceForCascade(cid, hostAUuid)
        assertEquals(hostAUuid, client.pinnedInstanceForCascade(cid))

        // 2. Host A enters dead cooldown while Host B (same display name "MacBook Pro") is online:
        //    pinnedInstanceForCascade MUST retain Host A, and selectReachableRelayUuid MUST return null (NO drift to Host B!).
        client.markRelayInstanceDead(hostAUuid, reasonIsUnregistered = true)
        assertEquals(hostAUuid, client.pinnedInstanceForCascade(cid), "Cooldown must NOT erase cascade pin")
        val selected = client.selectReachableRelayUuid(
            preferred = hostAUuid,
            allowCrossHostFailover = false,
            isWrite = false,
            cascadeId = cid,
            pinnedTarget = hostAUuid,
        )
        assertNull(selected, "MUST NEVER drift to Host B on cooldown or plain display name collision")

        val selectionTraces = trace.targetSelectionRecordsSnapshot()
        assertTrue(selectionTraces.isNotEmpty())
        val lastTrace = selectionTraces.last()
        assertEquals("none", lastTrace.finalTarget)
        assertTrue(lastTrace.selectionReason.contains("cooldown"), "Expected cooldown block reason, got ${lastTrace.selectionReason}")
        assertFalse(lastTrace.originalTarget.contains(hostAUuid), "Target trace must be anonymized")

        // 3. Even when Host A is online and returns 404 on a write (`SendUserCascadeMessage`),
        //    writes MUST NEVER speculatively switch to Host B!
        client.markRelayInstanceVerified(hostAUuid)
        client.resolveCloudRelayInstance()
        calls.clear()
        assertFailsWith<AntigravityRpcError.HttpError> {
            client.sendUserCascadeMessage(
                cascadeId = cid,
                message = "Do not drift this write",
                isCloud = false,
                instanceUuidOverride = hostAUuid,
            )
        }
        val sendTargets = calls.filter { it.rpcMethod == "SendUserCascadeMessage" }.map { it.targetUuid }
        assertTrue(sendTargets.isNotEmpty())
        assertTrue(sendTargets.all { it == hostAUuid }, "Local write MUST NEVER switch to Host B: $sendTargets")
        }
    }

    @Test
    fun getRepoInfosTimeoutNeverVotesTowardHostOfflineStrikes() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "inst-repo-infos-host"
            val calls = mutableListOf<WireCall>()
            val client = createRelayClient(primaryUuid = hostUuid, recorded = calls) { call ->
                if (call.rpcMethod == "GetRepoInfos") {
                    delay(400L)
                    HttpStatusCode.GatewayTimeout to """[4,"deadline_exceeded: timed out"]"""
                } else {
                    val b64 = """{"workspaceInfos":[]}""".encodeToByteArray().toByteString().base64()
                    HttpStatusCode.OK to """["$b64",[["content-type","application/json"]]]"""
                }
            }
            client.resolveCloudRelayInstance()
            assertTrue("GetRepoInfos" in AntigravityKmpRpcClient.NON_CRITICAL_METADATA_RPC_METHODS)

            repeat(3) {
                assertFailsWith<Throwable> {
                    client.callUnaryJson(
                        method = "GetRepoInfos",
                        instanceUuidOverride = hostUuid,
                        perCallTimeoutMs = 150L,
                    )
                }
            }
            // Host must remain 100% online, non-shedding, with 0 pool resets!
            assertEquals(hostUuid, client.selectReachableRelayUuid(hostUuid, allowCrossHostFailover = false))
            assertFalse(client.isMetadataSheddingActive(hostUuid), "GetRepoInfos timeouts must NEVER trip metadata shedding")
            assertEquals(0, client.transportPoolResetCount, "GetRepoInfos timeouts must NEVER reset unary pool")
        }
    }

    @Test
    fun fetchBoundedHistoryPageSharesSingle10sMonotonicBudgetAndGatesShrinkRetry() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-bounded-page-budget"
            val hostUuid = "inst-page-budget"

            // Case 1: Production defaults are 10s total / 6s single attempt (never 12s+12s=24s).
            // The clock jumps to 1.6s before the end of the budget once the first read is out, so a slow machine
            // cannot use up what the shrink retry needs (1.5s). With a budget of its own it would wait for the 30s answer.
            run {
                val calls = mutableListOf<WireCall>()
                val isFirstReadOut = MutableStateFlow(false)
                val client = createRelayClient(primaryUuid = hostUuid, recorded = calls) { call ->
                    if (call.rpcMethod == "StreamAgentStateUpdates") {
                        isFirstReadOut.value = true
                        delay(30_000L)
                    }
                    HttpStatusCode.GatewayTimeout to ""
                }
                assertEquals(10_000L, client.boundedPageTotalBudgetMs)
                assertEquals(6_000L, client.boundedPageSingleAttemptCapMs)
                client.boundedPageTotalBudgetMs = 60_000L
                client.boundedPageSingleAttemptCapMs = 1_000L
                client.resolveCloudRelayInstance()
                val clockStart = client.monotonicClockMs()
                client.monotonicClockMs = { clockStart + if (isFirstReadOut.value) 58_400L else 0L }

                val mark = TimeSource.Monotonic.markNow()
                assertFailsWith<AntigravityRpcError.HttpError> {
                    client.fetchBoundedHistoryPage(
                        cascadeId = cid,
                        startIndex = 100,
                        endIndexExclusive = 120,
                        knownStepCount = 200,
                    )
                }
                val elapsedMs = mark.elapsedNow().inWholeMilliseconds
                assertTrue(elapsedMs <= 15_000L, "Shared budget must cap initial + shrink retry (never 2x full), got ${elapsedMs}ms")
                val streamCalls = calls.filter { it.rpcMethod == "StreamAgentStateUpdates" }
                assertEquals(2, streamCalls.size, "Expected exactly 1 initial fetch + 1 shrunk retry")
                val firstStart = (streamCalls[0].initialStepsPageBounds?.get("startIndex") as? JsonPrimitive)?.intOrNull
                val secondStart = (streamCalls[1].initialStepsPageBounds?.get("startIndex") as? JsonPrimitive)?.intOrNull
                assertEquals(100, firstStart)
                assertEquals(110, secondStart, "Shrink retry must halve window from trailing edge [110, 120)")
            }

            // Case 2: Speculative preload skips shrink retry immediately (only 1 attempt!)
            run {
                val calls = mutableListOf<WireCall>()
                val client = createRelayClient(primaryUuid = hostUuid, recorded = calls) { _ ->
                    delay(5_000L)
                    HttpStatusCode.GatewayTimeout to ""
                }
                client.boundedPageTotalBudgetMs = 2_400L
                client.boundedPageSingleAttemptCapMs = 500L
                client.resolveCloudRelayInstance()

                assertFailsWith<AntigravityRpcError.HttpError> {
                    client.fetchBoundedHistoryPage(
                        cascadeId = cid,
                        startIndex = 100,
                        endIndexExclusive = 120,
                        knownStepCount = 200,
                        isSpeculativePreload = true,
                    )
                }
                assertEquals(1, calls.count { it.rpcMethod == "StreamAgentStateUpdates" }, "Speculative preload must skip shrink retry")
            }

            // Case 3: Tunnel unavailable (INSTANCE_NOT_REGISTERED) skips shrink retry immediately
            run {
                val calls = mutableListOf<WireCall>()
                val boqUnregistered = """[9,"instance not registered",[["type.googleapis.com/google.rpc.ErrorInfo","INSTANCE_NOT_REGISTERED","antigravity.googleapis.com"]]]"""
                val client = createRelayClient(primaryUuid = hostUuid, recorded = calls) { _ ->
                    HttpStatusCode.BadRequest to boqUnregistered
                }
                client.resolveCloudRelayInstance()

                assertFailsWith<AntigravityRpcError.HttpError> {
                    client.fetchBoundedHistoryPage(
                        cascadeId = cid,
                        startIndex = 100,
                        endIndexExclusive = 120,
                        knownStepCount = 200,
                    )
                }
                assertEquals(1, calls.count { it.rpcMethod == "StreamAgentStateUpdates" }, "Tunnel unavailable must skip shrink retry")
            }
        }
    }

    @Test
    fun probeHostReachabilityBounded5s8sAndHealthyActiveHostNotBlockedBy15sSlowPeer() = runTest {
        withContext(Dispatchers.Default) {
            val activeUuid = "inst-active-fast"
            val slowPeerUuid = "inst-peer-15s-slow"
            val calls = mutableListOf<WireCall>()

            // Case 1: Healthy active host answers in 50ms while peer stalls 15s -> active returns fast, NOT blocked!
            run {
                var activePublishedAtMs: Long? = null
                val client = createRelayClient(
                    primaryUuid = activeUuid,
                    primaryName = "mbp01a2b3c-dark-ray",
                    instances = listOf(activeUuid to "mbp01a2b3c-dark-ray", slowPeerUuid to "imac99z8y7-blue-sky"),
                    recorded = calls,
                ) { call ->
                    if (call.targetUuid == slowPeerUuid) {
                        delay(15_000L)
                    } else {
                        delay(50L)
                    }
                    HttpStatusCode.OK to """["e30=",[["content-type","application/json"]]]"""
                }
                assertEquals(5_000L, client.lightweightProbeBudgetMs)
                assertEquals(8_000L, client.explicitProbeBudgetMs)
                val mark = TimeSource.Monotonic.markNow()
                client.onProbeActiveHostResolved = {
                    activePublishedAtMs = mark.elapsedNow().inWholeMilliseconds
                }

                val probe = client.probeHostReachability(
                    allowCrossHostFallback = false,
                    verifyEndToEnd = true,
                )
                val totalElapsedMs = mark.elapsedNow().inWholeMilliseconds
                assertTrue(probe.isSelectedHostOnline, "Healthy active host must be reported online")
                assertNotNull(activePublishedAtMs)
                assertTrue(activePublishedAtMs!! <= 500L, "Active host must publish immediately, got ${activePublishedAtMs}ms")
                assertTrue(totalElapsedMs < 1_500L, "Healthy active host MUST NOT block behind 15s slow peer, took ${totalElapsedMs}ms")
            }

            // Case 2: Slow/failing active host with retries stays strictly within configured lightweight & explicit E2E budgets (never 41.8s!)
            run {
                val client = createRelayClient(
                    primaryUuid = activeUuid,
                    primaryName = "mbp01a2b3c-dark-ray",
                    instances = listOf(activeUuid to "mbp01a2b3c-dark-ray"),
                    recorded = mutableListOf(),
                ) { _ ->
                    delay(15_000L)
                    HttpStatusCode.GatewayTimeout to ""
                }
                client.lightweightProbeBudgetMs = 800L
                client.explicitProbeBudgetMs = 1_200L

                val lightMark = TimeSource.Monotonic.markNow()
                runCatching {
                    client.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = false)
                }
                val lightElapsed = lightMark.elapsedNow().inWholeMilliseconds
                assertTrue(lightElapsed <= 1_400L, "Lightweight probe must stay within budget, got ${lightElapsed}ms")

                val explicitMark = TimeSource.Monotonic.markNow()
                runCatching {
                    client.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = true)
                }
                val explicitElapsed = explicitMark.elapsedNow().inWholeMilliseconds
                assertTrue(explicitElapsed <= 1_800L, "Explicit E2E probe must stay within budget, got ${explicitElapsed}ms")
            }
        }
    }

    @Test
    fun nonVoterTimeoutsNeverPoisonPeerHostOrBlockFollowingStepsRead() = runTest {
        withContext(Dispatchers.Default) {
            val primaryUuid = "inst-voter-primary-a"
            val peerUuid = "inst-voter-peer-b"
            val nonVoterMethods = listOf(
                "UpdateConversationAnnotations",
                "GetTurnDiff",
                "ListBackgroundTasks",
                "GetAllCascadeTrajectories",
            )
            assertFalse(nonVoterMethods.any { it in AntigravityKmpRpcClient.HOST_HEALTH_VOTER_PROXY_METHODS })

            val calls = mutableListOf<WireCall>()
            val arbiter = SmartHeartbeatCoordinator()
            val client = createRelayClient(
                primaryUuid = primaryUuid,
                primaryName = "mbp-primary-a1b2-dark-ray",
                instances = listOf(
                    primaryUuid to "mbp-primary-a1b2-dark-ray",
                    peerUuid to "imac-peer-c3d4-blue-sky",
                ),
                recorded = calls,
            ) { call ->
                when (call.rpcMethod) {
                    in nonVoterMethods ->
                        HttpStatusCode.GatewayTimeout to """[4,"deadline_exceeded: timed out"]"""
                    "GetCascadeTrajectorySteps" -> {
                        val b64 = buildBinaryChatSteps(0 until 5).toByteString().base64()
                        HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
                    }
                    else ->
                        HttpStatusCode.OK to """["e30=",[["content-type","application/json"]]]"""
                }
            }
            client.enableReadMicroCache = false
            client.transportRetryDelayMs = 0L
            client.transientTunnelRetryDelayMs = 0L
            client.heartbeatArbiter = arbiter
            client.isHostCircuitOpenCheck = { target ->
                arbiter.effectiveCircuitState(target) == HostCircuitState.CIRCUIT_OPEN
            }

            try {
                client.resolveCloudRelayInstance()
                assertEquals(primaryUuid, client.currentResolvedInstanceUuid())

                for (method in nonVoterMethods) {
                    calls.clear()
                    repeat(5) {
                        assertFailsWith<AntigravityRpcError.HttpError> {
                            client.callUnaryJson(
                                method = method,
                                instanceUuidOverride = peerUuid,
                                allowCrossHostFailover = false,
                                perCallTimeoutMs = 8_000L,
                            )
                        }
                    }

                    val peerInst = client.currentCachedRelayInstances().firstOrNull { it.uuid == peerUuid }
                    assertNotNull(peerInst, "$method timeouts must keep peer in cached instances")
                    assertTrue(
                        peerInst.status.isReachable,
                        "$method timeouts must keep peer reachable in currentCachedRelayInstances()",
                    )
                    assertFalse(
                        client.isRelayInstanceInTimeoutCooldown(peerUuid),
                        "$method timeouts must never put peer into timeout cooldown",
                    )
                    assertEquals(
                        HostCircuitState.HEALTHY,
                        arbiter.effectiveCircuitState(peerUuid),
                        "$method timeouts must never move peer circuit away from HEALTHY",
                    )

                    val steps = client.fetchTrajectoryStepsProtobuf(
                        cascadeId = "cas-peer-$method",
                        startIndex = 0,
                        endIndex = 5,
                        instanceUuidOverride = peerUuid,
                        allowCrossHostFailover = false,
                        allowNonCriticalRepair = false,
                        repairUnknownSteps = false,
                    )
                    assertEquals(5, steps.size)
                    assertTrue(
                        calls.any { it.rpcMethod == "GetCascadeTrajectorySteps" && it.targetUuid == peerUuid },
                        "GetCascadeTrajectorySteps to peer must be sent on the wire after $method timeouts",
                    )
                }
            } finally {
                client.close()
                arbiter.close()
            }
        }
    }

    @Test
    fun primaryAndPeerShareSingleTransientVoterThreshold() = runTest {
        withContext(Dispatchers.Default) {
            assertEquals(setOf("GetWorkspaceInfos"), AntigravityKmpRpcClient.HOST_HEALTH_VOTER_PROXY_METHODS)
            val primaryUuid = "inst-threshold-primary-a"
            val peerUuid = "inst-threshold-peer-b"

            for (targetUuid in listOf(primaryUuid, peerUuid)) {
                val calls = mutableListOf<WireCall>()
                val arbiter = SmartHeartbeatCoordinator()
                val client = createRelayClient(
                    primaryUuid = primaryUuid,
                    primaryName = "mbp-primary-a1b2-dark-ray",
                    instances = listOf(
                        primaryUuid to "mbp-primary-a1b2-dark-ray",
                        peerUuid to "imac-peer-c3d4-blue-sky",
                    ),
                    recorded = calls,
                ) { _ ->
                    HttpStatusCode.GatewayTimeout to """[4,"deadline_exceeded: timed out"]"""
                }
                client.enableReadMicroCache = false
                client.transportRetryDelayMs = 0L
                client.transientTunnelRetryDelayMs = 0L
                client.heartbeatArbiter = arbiter
                client.isHostCircuitOpenCheck = { target ->
                    arbiter.effectiveCircuitState(target) == HostCircuitState.CIRCUIT_OPEN
                }

                try {
                    client.resolveCloudRelayInstance()
                    assertEquals(primaryUuid, client.currentResolvedInstanceUuid())

                    // Strike 1 on voter method: leaves host out of cooldown and circuit not open.
                    assertFailsWith<AntigravityRpcError.HttpError> {
                        client.callUnaryJson(
                            method = "GetWorkspaceInfos",
                            instanceUuidOverride = targetUuid,
                            allowCrossHostFailover = false,
                            perCallTimeoutMs = 8_000L,
                        )
                    }
                    assertFalse(
                        client.isRelayInstanceInTimeoutCooldown(targetUuid),
                        "1st voter timeout must leave $targetUuid out of cooldown",
                    )
                    assertFalse(
                        arbiter.effectiveCircuitState(targetUuid) == HostCircuitState.CIRCUIT_OPEN,
                        "1st voter timeout must not open circuit for $targetUuid",
                    )

                    // Strike 2 on voter method: enters cooldown and opens circuit equally for primary and peer.
                    assertFailsWith<AntigravityRpcError.HttpError> {
                        client.callUnaryJson(
                            method = "GetWorkspaceInfos",
                            instanceUuidOverride = targetUuid,
                            allowCrossHostFailover = false,
                            perCallTimeoutMs = 8_000L,
                        )
                    }
                    assertTrue(
                        client.isRelayInstanceInTimeoutCooldown(targetUuid),
                        "2nd voter timeout must put $targetUuid into cooldown",
                    )
                    assertEquals(
                        HostCircuitState.CIRCUIT_OPEN,
                        arbiter.effectiveCircuitState(targetUuid),
                        "2nd voter timeout must open circuit for $targetUuid",
                    )
                } finally {
                    client.close()
                    arbiter.close()
                }
            }
        }
    }

    @Test
    fun tunnelUnavailableFromNonVoterImmediatelyMarksHostDisconnected() = runTest {
        withContext(Dispatchers.Default) {
            val primaryUuid = "inst-tunnel-primary-a"
            val peerUuid = "inst-tunnel-peer-b"
            val boqTunnelNotFound =
                """[,[9,"tunnel not found",[["type.googleapis.com/google.rpc.ErrorInfo",["TUNNEL_UNAVAILABLE","cloudcode-pa.googleapis.com"]]]]]"""

            val calls = mutableListOf<WireCall>()
            val arbiter = SmartHeartbeatCoordinator()
            val client = createRelayClient(
                primaryUuid = primaryUuid,
                primaryName = "mbp-primary-a1b2-dark-ray",
                instances = listOf(
                    primaryUuid to "mbp-primary-a1b2-dark-ray",
                    peerUuid to "imac-peer-c3d4-blue-sky",
                ),
                recorded = calls,
            ) { _ ->
                HttpStatusCode.BadRequest to boqTunnelNotFound
            }
            client.enableReadMicroCache = false
            client.transportRetryDelayMs = 0L
            client.transientTunnelRetryDelayMs = 0L
            client.heartbeatArbiter = arbiter

            try {
                client.resolveCloudRelayInstance()
                assertFailsWith<AntigravityRpcError.HttpError> {
                    client.callUnaryJson(
                        method = "UpdateConversationAnnotations",
                        instanceUuidOverride = peerUuid,
                        allowCrossHostFailover = false,
                        perCallTimeoutMs = 8_000L,
                    )
                }

                val peerInst = client.currentCachedRelayInstances().firstOrNull { it.uuid == peerUuid }
                assertNotNull(peerInst)
                assertEquals(
                    RelayInstanceStatus.DISCONNECTED,
                    peerInst.status,
                    "Single TUNNEL_UNAVAILABLE from non-voter must immediately mark peer DISCONNECTED",
                )
                assertFalse(peerInst.status.isReachable)
                assertNull(
                    client.selectReachableRelayUuid(preferred = peerUuid, allowCrossHostFailover = false),
                    "Disconnected peer must not be selected as reachable",
                )
                val primaryInst = client.currentCachedRelayInstances().firstOrNull { it.uuid == primaryUuid }
                assertEquals(RelayInstanceStatus.CONNECTED, primaryInst?.status)
            } finally {
                client.close()
                arbiter.close()
            }
        }
    }

    @Test
    fun slowHostShedsOptionalTrafficButStaysReachable() = runTest {
        withContext(Dispatchers.Default) {
            val primaryUuid = "inst-slow-primary-a"
            val peerUuid = "inst-slow-peer-b"
            val calls = mutableListOf<WireCall>()
            val arbiter = SmartHeartbeatCoordinator()
            val client = createRelayClient(
                primaryUuid = primaryUuid,
                primaryName = "mbp-primary-a1b2-dark-ray",
                instances = listOf(
                    primaryUuid to "mbp-primary-a1b2-dark-ray",
                    peerUuid to "imac-peer-c3d4-blue-sky",
                ),
                recorded = calls,
            ) { call ->
                when (call.rpcMethod) {
                    "GetAllCascadeTrajectories" ->
                        HttpStatusCode.GatewayTimeout to """[4,"deadline_exceeded: timed out"]"""
                    "GetCascadeTrajectorySteps" -> {
                        val b64 = buildBinaryChatSteps(0 until 5).toByteString().base64()
                        HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
                    }
                    else ->
                        HttpStatusCode.OK to """["e30=",[["content-type","application/json"]]]"""
                }
            }
            client.enableReadMicroCache = false
            client.transportRetryDelayMs = 0L
            client.transientTunnelRetryDelayMs = 0L
            client.heartbeatArbiter = arbiter
            client.isHostCircuitOpenCheck = { target ->
                arbiter.effectiveCircuitState(target) == HostCircuitState.CIRCUIT_OPEN
            }

            try {
                client.resolveCloudRelayInstance()
                assertEquals(primaryUuid, client.currentResolvedInstanceUuid())

                repeat(3) {
                    assertFailsWith<AntigravityRpcError.HttpError> {
                        client.callUnaryJson(
                            method = "GetAllCascadeTrajectories",
                            instanceUuidOverride = peerUuid,
                            allowCrossHostFailover = false,
                            perCallTimeoutMs = 8_000L,
                        )
                    }
                }

                // (a) Slowness evidence sheds optional metadata for the slow peer.
                assertTrue(
                    client.isMetadataSheddingActive(peerUuid),
                    "Repeated GetAllCascadeTrajectories 504s must activate metadata shedding for peer",
                )
                // (b) Healthy primary is completely unaffected.
                assertFalse(
                    client.isMetadataSheddingActive(primaryUuid),
                    "Peer slowness must not activate metadata shedding for primary",
                )
                // (c) Peer stays reachable, out of timeout cooldown, and its circuit is not open.
                val peerInst = client.currentCachedRelayInstances().firstOrNull { it.uuid == peerUuid }
                assertNotNull(peerInst)
                assertTrue(peerInst.status.isReachable, "Slow peer must remain reachable")
                assertFalse(
                    client.isRelayInstanceInTimeoutCooldown(peerUuid),
                    "Slow peer must remain out of timeout cooldown",
                )
                assertFalse(
                    arbiter.effectiveCircuitState(peerUuid) == HostCircuitState.CIRCUIT_OPEN,
                    "Slow peer circuit must not open from non-voter timeouts",
                )
                // (d) Essential conversation read to peer still reaches the wire.
                calls.clear()
                val steps = client.fetchTrajectoryStepsProtobuf(
                    cascadeId = "cas-slow-peer",
                    startIndex = 0,
                    endIndex = 5,
                    instanceUuidOverride = peerUuid,
                    allowCrossHostFailover = false,
                    allowNonCriticalRepair = false,
                    repairUnknownSteps = false,
                )
                assertEquals(5, steps.size)
                assertTrue(
                    calls.any { it.rpcMethod == "GetCascadeTrajectorySteps" && it.targetUuid == peerUuid },
                    "Essential GetCascadeTrajectorySteps to slow peer must reach the wire",
                )
            } finally {
                client.close()
                arbiter.close()
            }
        }
    }
}
