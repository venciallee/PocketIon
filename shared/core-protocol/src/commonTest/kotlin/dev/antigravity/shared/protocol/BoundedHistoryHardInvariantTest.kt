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
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okio.ByteString.Companion.toByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Wire-level P0 regression suite proving that normal chat open, refresh, retry, reconnect,
 * discontinuous/non-terminal cache gaps, tool-only tails, empty/504/404/unsupported responses,
 * and 3,701 / 10,000-step chats NEVER bypass bounded windows to issue `stepOffset = 0`.
 *
 * Every test inspects the actual outgoing wire RPC methods, Protobuf `stepOffset`,
 * `initialStepsPageBounds`, rich `StepSync` diagnostics, and `OperationDiagnosticTrace` live counters.
 */
class BoundedHistoryHardInvariantTest {

    private val json = Json { ignoreUnknownKeys = true }

    private data class RecordedWireCall(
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

    private fun buildBinaryToolOnlySteps(indices: IntRange): ByteArray {
        val out = mutableListOf<Byte>()
        for (idx in indices) {
            // CORTEX_STEP_TYPE_RUN_COMMAND = 21 (0x15), CORTEX_STEP_STATUS_DONE = 3 (0x03)
            val cmdText = "echo step-$idx".encodeToByteArray()
            val runCmdPayload = encodeTagLen(0x0A, cmdText)
            val inner = byteArrayOf(0x08, 0x15, 0x10, 0x03) + encodeTagLen(0xAA, runCmdPayload)
            for (b in encodeTagLen(0x0A, inner)) out.add(b)
        }
        return out.toByteArray()
    }

    private fun buildCachedSteps(
        indices: List<Int>,
        cascadeId: String,
        nonTerminalIndex: Int? = null,
    ): List<CascadeStep> = indices.map { idx ->
        val status = if (idx == nonTerminalIndex) CortexStepStatus.IN_PROGRESS else CortexStepStatus.DONE
        if (idx % 2 == 0) {
            CascadeStep(
                cascadeId = cascadeId,
                stepIndex = idx,
                type = CortexStepType.USER_INPUT,
                status = status,
                userInput = "User turn #$idx",
            )
        } else {
            CascadeStep(
                cascadeId = cascadeId,
                stepIndex = idx,
                type = CortexStepType.PLANNER_RESPONSE,
                status = status,
                plannerResponse = PlannerResponsePayload(response = "Assistant reply #$idx"),
            )
        }
    }

    private fun parseRelayCall(path: String, bodyBytes: ByteArray): RecordedWireCall {
        val bodyText = bodyBytes.decodeToString()
        val arr = json.parseToJsonElement(bodyText) as JsonArray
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
            val bounds = innerObj?.get("initialStepsPageBounds") as? JsonObject
            return RecordedWireCall(
                rpcMethod = method,
                contentType = ct,
                protoStepOffset = null,
                initialStepsPageBounds = bounds,
                rawBodyText = innerJsonText,
            )
        }

        val stepOffset = if (method == "GetCascadeTrajectorySteps" && ct.contains("proto", ignoreCase = true)) {
            decodeProtoStepOffset(innerBytes)
        } else {
            null
        }
        return RecordedWireCall(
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

    private fun createRelayClient(
        instanceUuid: String,
        recorded: MutableList<RecordedWireCall>,
        trace: OperationDiagnosticTrace = OperationDiagnosticTrace(),
        onProxy: (RecordedWireCall) -> Pair<HttpStatusCode, String>,
    ): AntigravityKmpRpcClient {
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = """[[["$instanceUuid",["demo-mac","2.34.0",true],1,[1740000000,0]]],5]""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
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
                instanceId = instanceUuid,
                hostname = "demo-mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$instanceUuid",
                isOnline = true,
            ),
            sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
            httpClientOverride = HttpClient(engine),
        ).also {
            it.operationTrace = trace
            it.postWakeSettleDelayMs = 0L
        }
    }

    @Test
    fun relayStepTimingIncludesPostDecodeWorkAndFailureWithoutLeakingContent() = runTest {
        // The shared read producer runs on Dispatchers.Default. Use its real clock for waiter
        // deadlines too, otherwise runTest advances the entire timeout before the producer runs.
        withContext(Dispatchers.Default) {
            val trace = OperationDiagnosticTrace()
            val calls = mutableListOf<RecordedWireCall>()
            val client = createRelayClient("demo-instance", calls, trace) { call ->
                if (call.protoStepOffset == 3) {
                    HttpStatusCode.GatewayTimeout to """[5,"private error"]"""
                } else {
                    val data = buildBinaryChatSteps(0..2).toByteString().base64()
                    HttpStatusCode.OK to """["$data",[["content-type","application/proto"]]]"""
                }
            }
            client.resolveCloudRelayInstance()
            client.fetchAllTrajectorySteps("private-conversation", knownStepCount = 3, isBackgroundPreload = true)
            assertFailsWith<AntigravityRpcError.HttpError> {
                client.fetchTrajectoryStepsProtobuf("private-conversation", startIndex = 3)
            }
            val lines = trace.formatReportLines(nowMs = 0L).filter { "stages (+ms)" in it }
            assertEquals(2, lines.size)
            val success = lines.single { "status200@" in it }
            assertTrue("preload@" in success && "queue@" in success && "permit@" in success)
            assertTrue("decoded@" in success && "repair@" in success && "end@" in success)
            assertTrue(lines.any { "status504@" in it && "end@" in it })
            assertTrue(lines.none { "private" in it || "demo-instance" in it })
        }
    }

    @Test
    fun scenario878StepsWith301CachedContiguousDiscontinuousAndNonTerminalNeverRequestsZero() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-878-repro"
            val total = 878
            val instanceUuid = "inst-demo-878"

            // Case 1A: 878 steps, 301 cached contiguous [0..300] (large stale gap > 24)
            run {
                val calls = mutableListOf<RecordedWireCall>()
                val trace = OperationDiagnosticTrace()
                val client = createRelayClient(instanceUuid, calls, trace) { call ->
                    assertEquals("GetCascadeTrajectorySteps", call.rpcMethod)
                    val offset = call.protoStepOffset ?: 0
                    val b64 = buildBinaryChatSteps(offset until total).toByteString().base64()
                    HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
                }
                client.resolveCloudRelayInstance()
                val cached = buildCachedSteps((0..300).toList(), cid)
                val result = client.fetchAllTrajectorySteps(
                    cascadeId = cid,
                    knownStepCount = total,
                    existingSteps = cached,
                    preferTailOnly = true,
                )
                assertTrue(result.isNotEmpty())
                val stepCalls = calls.filter { it.rpcMethod == "GetCascadeTrajectorySteps" }
                assertTrue(stepCalls.isNotEmpty())
                assertTrue(stepCalls.none { it.protoStepOffset == 0 }, "Contiguous [0..300] gap must NEVER send stepOffset=0: $stepCalls")
                assertEquals(listOf(858), stepCalls.map { it.protoStepOffset })
                val counters = trace.countersSnapshot()
                assertEquals(0L, counters.fullHistoryFetchCount)
                assertTrue(counters.boundedPageFetchCount >= 1L)
            }

            // Case 1B: 878 steps, 301 cached contiguous [577..877] -> delta from 877 succeeds, never 0
            run {
                val calls = mutableListOf<RecordedWireCall>()
                val trace = OperationDiagnosticTrace()
                val client = createRelayClient(instanceUuid, calls, trace) { call ->
                    val offset = call.protoStepOffset ?: 0
                    val b64 = buildBinaryChatSteps(offset until total).toByteString().base64()
                    HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
                }
                client.resolveCloudRelayInstance()
                val cached = buildCachedSteps((577..877).toList(), cid)
                val result = client.fetchAllTrajectorySteps(
                    cascadeId = cid,
                    knownStepCount = total,
                    existingSteps = cached,
                    preferTailOnly = true,
                )
                assertTrue(result.isNotEmpty())
                val stepCalls = calls.filter { it.rpcMethod == "GetCascadeTrajectorySteps" }
                assertTrue(stepCalls.none { it.protoStepOffset == 0 }, "Contiguous tail [577..877] must NEVER send stepOffset=0: $stepCalls")
                assertEquals(listOf(877), stepCalls.map { it.protoStepOffset })
                assertEquals(0L, trace.countersSnapshot().fullHistoryFetchCount)
                assertEquals(1L, trace.countersSnapshot().boundedPageFetchCount)
            }

            // Case 2 (EXACT SMOKING-GUN REPRO): 878 steps, 301 cached DISCONTINUOUS with max index 877
            // ([0..199] + [777..877] => existingCoveredExtent == 878, contiguous == false)
            run {
                val calls = mutableListOf<RecordedWireCall>()
                val trace = OperationDiagnosticTrace()
                val client = createRelayClient(instanceUuid, calls, trace) { call ->
                    val offset = call.protoStepOffset ?: 0
                    val b64 = buildBinaryChatSteps(offset until total).toByteString().base64()
                    HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
                }
                client.resolveCloudRelayInstance()
                val discontIndices = (0..199).toList() + (777..877).toList()
                assertEquals(301, discontIndices.size)
                val cached = buildCachedSteps(discontIndices, cid)
                val result = client.fetchAllTrajectorySteps(
                    cascadeId = cid,
                    knownStepCount = total,
                    existingSteps = cached,
                    preferTailOnly = true,
                )
                assertEquals(20, result.size)
                val stepCalls = calls.filter { it.rpcMethod == "GetCascadeTrajectorySteps" }
                assertEquals(listOf(858), stepCalls.map { it.protoStepOffset }, "Discontinuous cache with coveredExtent=878 must fetch bounded tail 858, NEVER 0")
                val diagLines = client.recentProtocolDiagnosticsSnapshot().joinToString("\n")
                assertTrue(diagLines.contains("existingFirst=0"), "Missing existingFirst in diag: $diagLines")
                assertTrue(diagLines.contains("existingLast=877"), "Missing existingLast in diag: $diagLines")
                assertTrue(diagLines.contains("coveredExtent=878"), "Missing coveredExtent in diag: $diagLines")
                assertTrue(diagLines.contains("contiguous=false"), "Missing contiguous=false in diag: $diagLines")
                assertTrue(diagLines.contains("deltaSkip=non_contiguous"), "Missing deltaSkip=non_contiguous in diag: $diagLines")
                assertTrue(diagLines.contains("actualStepOffset=858"), "Missing actualStepOffset=858 in diag: $diagLines")
                assertEquals(0L, trace.countersSnapshot().fullHistoryFetchCount)
                assertEquals(1L, trace.countersSnapshot().boundedPageFetchCount)
            }

            // Case 2B (EXACT SINGLE-OUTLIER REPRO): 878 steps, 301 cached = step 144 + contiguous [578..877]
            run {
                val calls = mutableListOf<RecordedWireCall>()
                val trace = OperationDiagnosticTrace()
                val client = createRelayClient(instanceUuid, calls, trace) { call ->
                    val offset = call.protoStepOffset ?: 0
                    val b64 = buildBinaryChatSteps(offset until total).toByteString().base64()
                    HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
                }
                client.resolveCloudRelayInstance()
                val outlierIndices = listOf(144) + (578..877).toList()
                assertEquals(301, outlierIndices.size)
                val cached = buildCachedSteps(outlierIndices, cid)
                val result = client.fetchAllTrajectorySteps(
                    cascadeId = cid,
                    knownStepCount = total,
                    existingSteps = cached,
                    preferTailOnly = true,
                )
                assertEquals(20, result.size)
                val stepCalls = calls.filter { it.rpcMethod == "GetCascadeTrajectorySteps" }
                assertEquals(listOf(858), stepCalls.map { it.protoStepOffset }, "Step 144 + [578..877] discontinuous cache must fetch bounded tail 858, NEVER 0")
                val diagLines = client.recentProtocolDiagnosticsSnapshot().joinToString("\n")
                assertTrue(diagLines.contains("existingFirst=144"))
                assertTrue(diagLines.contains("existingLast=877"))
                assertTrue(diagLines.contains("coveredExtent=878"))
                assertTrue(diagLines.contains("contiguous=false"))
                assertEquals(0L, trace.countersSnapshot().fullHistoryFetchCount)
            }

            // Case 3: 878 steps, 301 cached contiguous [577..877] with an EARLIER non-terminal step at 600 (span > 24)
            run {
                val calls = mutableListOf<RecordedWireCall>()
                val trace = OperationDiagnosticTrace()
                val client = createRelayClient(instanceUuid, calls, trace) { call ->
                    val offset = call.protoStepOffset ?: 0
                    val b64 = buildBinaryChatSteps(offset until total).toByteString().base64()
                    HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
                }
                client.resolveCloudRelayInstance()
                val cached = buildCachedSteps((577..877).toList(), cid, nonTerminalIndex = 600)
                val result = client.fetchAllTrajectorySteps(
                    cascadeId = cid,
                    knownStepCount = total,
                    existingSteps = cached,
                    preferTailOnly = true,
                )
                assertEquals(20, result.size)
                val stepCalls = calls.filter { it.rpcMethod == "GetCascadeTrajectorySteps" }
                assertEquals(listOf(858), stepCalls.map { it.protoStepOffset }, "Earlier non-terminal step span > 24 must fall to bounded tail 858, NEVER 0")
                val diagLines = client.recentProtocolDiagnosticsSnapshot().joinToString("\n")
                assertTrue(diagLines.contains("earliestNonTerm=600"), "Missing earliestNonTerm=600 in diag: $diagLines")
                assertTrue(diagLines.contains("deltaSkip=non_terminal_span_exceeded"), "Missing deltaSkip in diag: $diagLines")
                assertEquals(0L, trace.countersSnapshot().fullHistoryFetchCount)
            }

            // Case 4: forceRefresh = true on 878-step chat must STILL stay bounded (NEVER stepOffset=0)
            run {
                val calls = mutableListOf<RecordedWireCall>()
                val trace = OperationDiagnosticTrace()
                val client = createRelayClient(instanceUuid, calls, trace) { call ->
                    val offset = call.protoStepOffset ?: 0
                    val b64 = buildBinaryChatSteps(offset until total).toByteString().base64()
                    HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
                }
                client.resolveCloudRelayInstance()
                val result = client.fetchAllTrajectorySteps(
                    cascadeId = cid,
                    knownStepCount = total,
                    existingSteps = emptyList(),
                    preferTailOnly = true,
                    forceRefresh = true,
                )
                assertEquals(20, result.size)
                val stepCalls = calls.filter { it.rpcMethod == "GetCascadeTrajectorySteps" }
                assertEquals(listOf(858), stepCalls.map { it.protoStepOffset }, "forceRefresh=true must still stay bounded at 858")
                val diagLines = client.recentProtocolDiagnosticsSnapshot().joinToString("\n")
                assertTrue(diagLines.contains("forceRefresh=true"))
                assertEquals(0L, trace.countersSnapshot().fullHistoryFetchCount)
            }
        }
    }

    @Test
    fun scenarioToolOnlyTailEmptyTimeout404AndProtocolUnsupportedNeverFallBackToZero() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-878-edge"
            val total = 878
            val instanceUuid = "inst-demo-edge"

            // Case A: Last 20 steps are ALL tool calls (0 renderable chat text) -> must return tail immediately, NEVER stepOffset=0
            run {
                val calls = mutableListOf<RecordedWireCall>()
                val trace = OperationDiagnosticTrace()
                val client = createRelayClient(instanceUuid, calls, trace) { call ->
                    val offset = call.protoStepOffset ?: 0
                    val b64 = buildBinaryToolOnlySteps(offset until total).toByteString().base64()
                    HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
                }
                client.resolveCloudRelayInstance()
                val result = client.fetchAllTrajectorySteps(cascadeId = cid, knownStepCount = total)
                assertEquals(20, result.size)
                assertFalse(result.any { it.hasRenderableChatContent })
                val stepCalls = calls.filter { it.rpcMethod == "GetCascadeTrajectorySteps" }
                assertEquals(listOf(858), stepCalls.map { it.protoStepOffset }, "Tool-only tail MUST return bounded tail and NEVER fall back to stepOffset=0")
                assertEquals(0L, trace.countersSnapshot().fullHistoryFetchCount)
            }

            // Case B: Tail returns empty (dormant) -> wakes via LoadTrajectory, retries bounded tail 858, NEVER stepOffset=0
            run {
                val calls = mutableListOf<RecordedWireCall>()
                val trace = OperationDiagnosticTrace()
                var woke = false
                val client = createRelayClient(instanceUuid, calls, trace) { call ->
                    when (call.rpcMethod) {
                        "LoadTrajectory" -> {
                            woke = true
                            HttpStatusCode.OK to """["e30=",[["content-type","application/json"]]]"""
                        }
                        "GetCascadeTrajectorySteps" -> {
                            val offset = call.protoStepOffset ?: 0
                            if (!woke) {
                                HttpStatusCode.OK to """["",[["content-type","application/proto"]]]"""
                            } else {
                                val b64 = buildBinaryChatSteps(offset until total).toByteString().base64()
                                HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
                            }
                        }
                        else -> HttpStatusCode.NotFound to ""
                    }
                }
                client.resolveCloudRelayInstance()
                val result = client.fetchAllTrajectorySteps(cascadeId = cid, knownStepCount = total)
                assertEquals(20, result.size)
                assertTrue(calls.any { it.rpcMethod == "LoadTrajectory" })
                val stepCalls = calls.filter { it.rpcMethod == "GetCascadeTrajectorySteps" }
                assertTrue(stepCalls.all { it.protoStepOffset == 858 }, "Empty tail wake must retry ONLY 858, got: $stepCalls")
                assertEquals(0L, trace.countersSnapshot().fullHistoryFetchCount)
            }

            // Case C: Tail times out (504) -> shrinks to compact tail 868 -> if 868 also times out, tries bounded StreamAgentStateUpdates [868,878), NEVER stepOffset=0 or JSON
            run {
                val calls = mutableListOf<RecordedWireCall>()
                val trace = OperationDiagnosticTrace()
                val client = createRelayClient(instanceUuid, calls, trace) { call ->
                    when (call.rpcMethod) {
                        "GetCascadeTrajectorySteps" -> HttpStatusCode.GatewayTimeout to "Gateway Timeout"
                        "StreamAgentStateUpdates" -> HttpStatusCode.OK to buildStreamSnapshotBoq(cid, 868 until total, total)
                        else -> HttpStatusCode.NotFound to ""
                    }
                }
                client.resolveCloudRelayInstance()
                val result = client.fetchAllTrajectorySteps(cascadeId = cid, knownStepCount = total)
                assertEquals(10, result.size)
                val stepCalls = calls.filter { it.rpcMethod == "GetCascadeTrajectorySteps" }
                assertEquals(listOf(858, 868), stepCalls.map { it.protoStepOffset }, "504 tail must shrink 858->868 and NEVER send 0")
                val streamCalls = calls.filter { it.rpcMethod == "StreamAgentStateUpdates" }
                assertEquals(1, streamCalls.size)
                val bounds = streamCalls.first().initialStepsPageBounds
                assertNotNull(bounds, "Stream fallback MUST include explicit initialStepsPageBounds")
                assertEquals(868, (bounds["startIndex"] as? JsonPrimitive)?.intOrNull)
                assertEquals(878, (bounds["endIndexExclusive"] as? JsonPrimitive)?.intOrNull)
                assertTrue(calls.none { it.rpcMethod == "GetCascadeTrajectory" })
                val counters = trace.countersSnapshot()
                assertEquals(0L, counters.fullHistoryFetchCount)
                assertTrue(counters.boundedPageFetchCount >= 3L)
                assertTrue(counters.streamFrameCount >= 1L, "Stream frames counter must be wired in production")
            }

            // Case D: Tail returns 404 -> LoadTrajectory -> bounded retry 858 -> never 0
            run {
                val calls = mutableListOf<RecordedWireCall>()
                val trace = OperationDiagnosticTrace()
                var woke = false
                val client = createRelayClient(instanceUuid, calls, trace) { call ->
                    when (call.rpcMethod) {
                        "LoadTrajectory" -> {
                            woke = true
                            HttpStatusCode.OK to """["e30=",[["content-type","application/json"]]]"""
                        }
                        "GetCascadeTrajectorySteps" -> {
                            if (!woke) {
                                val errB64 = """{"code":"not_found","message":"trajectory not found"}""".encodeToByteArray().toByteString().base64()
                                HttpStatusCode.OK to """["$errB64",[["content-type","application/json"]],404]"""
                            } else {
                                val offset = call.protoStepOffset ?: 0
                                val b64 = buildBinaryChatSteps(offset until total).toByteString().base64()
                                HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
                            }
                        }
                        else -> HttpStatusCode.NotFound to ""
                    }
                }
                client.resolveCloudRelayInstance()
                val result = client.fetchAllTrajectorySteps(cascadeId = cid, knownStepCount = total)
                assertEquals(20, result.size)
                val stepCalls = calls.filter { it.rpcMethod == "GetCascadeTrajectorySteps" }
                assertEquals(listOf(858, 858), stepCalls.map { it.protoStepOffset })
                assertEquals(0L, trace.countersSnapshot().fullHistoryFetchCount)
            }

            // Case E: Protocol unsupported (proto 415 AND StreamAgentStateUpdates 501) -> throws 501, NEVER falls back to unbounded JSON or stepOffset=0
            run {
                val calls = mutableListOf<RecordedWireCall>()
                val trace = OperationDiagnosticTrace()
                val client = createRelayClient(instanceUuid, calls, trace) { call ->
                    when (call.rpcMethod) {
                        "GetCascadeTrajectorySteps" -> {
                            val errB64 = """{"code":"unimplemented","message":"application/proto unsupported"}""".encodeToByteArray().toByteString().base64()
                            HttpStatusCode.OK to """["$errB64",[["content-type","application/json"]],415]"""
                        }
                        "StreamAgentStateUpdates" -> {
                            val errB64 = """{"code":"unimplemented","message":"method not found"}""".encodeToByteArray().toByteString().base64()
                            HttpStatusCode.OK to """["$errB64",[["content-type","application/json"]],501]"""
                        }
                        else -> HttpStatusCode.NotFound to ""
                    }
                }
                client.resolveCloudRelayInstance()
                val err = assertFailsWith<AntigravityRpcError.HttpError> {
                    client.fetchAllTrajectorySteps(cascadeId = cid, knownStepCount = total)
                }
                assertEquals(501, err.statusCode)
                assertTrue(calls.none { it.protoStepOffset == 0 }, "Unsupported host must NEVER send stepOffset=0")
                assertTrue(calls.none { it.rpcMethod == "GetCascadeTrajectory" }, "Unsupported host must NEVER call GetCascadeTrajectory")
                assertTrue(calls.none { it.rpcMethod == "GetCascadeTrajectorySteps" && it.contentType.contains("json") })
                assertEquals(0L, trace.countersSnapshot().fullHistoryFetchCount)
            }
        }
    }

    @Test
    fun scenario3701And10000StepColdWarmAndReconnectNeverRequestsZero() = runTest {
        withContext(Dispatchers.Default) {
            for (total in listOf(3_701, 10_000)) {
                val cid = "cas-giant-$total"
                val instanceUuid = "inst-giant-$total"
                val calls = mutableListOf<RecordedWireCall>()
                val trace = OperationDiagnosticTrace()
                val client = createRelayClient(instanceUuid, calls, trace) { call ->
                    assertEquals("GetCascadeTrajectorySteps", call.rpcMethod)
                    val offset = call.protoStepOffset ?: 0
                    val b64 = buildBinaryChatSteps(offset until total).toByteString().base64()
                    HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
                }
                client.resolveCloudRelayInstance()

                // 1. Cold open (no cache)
                val cold = client.fetchAllTrajectorySteps(cascadeId = cid, knownStepCount = total)
                assertEquals(20, cold.size)
                assertEquals(total - 20, cold.first().stepIndex)

                // 2. Warm open with discontinuous cache (old prefix + recent tail)
                val warmCache = buildCachedSteps((0..49).toList(), cid) + cold
                val warm = client.fetchAllTrajectorySteps(
                    cascadeId = cid,
                    knownStepCount = total,
                    existingSteps = warmCache,
                )
                assertEquals(20, warm.size)

                // 3. Reconnect with forceRefresh = true after pool reset
                client.resetTransportConnectionPool(reason = "reconnect_test", force = true, includeStreaming = true, includeUnary = false)
                assertEquals(0, client.unaryPoolResetCount, "Stream-only pool reset must NEVER increment unaryPoolResetCount")
                assertEquals(1, client.streamingPoolResetCount)

                val reconnected = client.fetchAllTrajectorySteps(
                    cascadeId = cid,
                    knownStepCount = total,
                    existingSteps = warm,
                    forceRefresh = true,
                )
                assertEquals(20, reconnected.size)

                val stepCalls = calls.filter { it.rpcMethod == "GetCascadeTrajectorySteps" }
                assertEquals(3, stepCalls.size)
                assertTrue(
                    stepCalls.all { (it.protoStepOffset ?: 0) == total - 20 },
                    "All cold/warm/reconnect calls on $total-step chat must stay at ${total - 20}, got: $stepCalls",
                )
                val counters = trace.countersSnapshot()
                assertEquals(0L, counters.fullHistoryFetchCount)
                assertEquals(3L, counters.boundedPageFetchCount)
                val report = trace.formatReportLines(nowMs = currentTimeMillis()).joinToString("\n")
                assertTrue(report.contains("boundedPages=3 fullHistory=0"), "Report missing live counters: $report")
                assertTrue(report.contains("reconnect_test(stream)=1"), "Report missing stream-only reset label: $report")
            }
        }
    }
}
