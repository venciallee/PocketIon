package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.NoopNetworkReachabilityMonitor
import dev.antigravity.shared.platform.StaticPowerStateProvider
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.CloudRelayJspbCodec
import dev.antigravity.shared.protocol.ConnectEnvelope
import dev.antigravity.shared.protocol.HeartbeatDecisionKind
import dev.antigravity.shared.protocol.HeartbeatNetworkProfile
import dev.antigravity.shared.protocol.NetworkOperationContext
import dev.antigravity.shared.protocol.OperationDiagnosticTrace
import dev.antigravity.shared.protocol.ReadRequestCoordinator
import dev.antigravity.shared.protocol.SchedulerTaskIntent
import dev.antigravity.shared.protocol.SmartHeartbeatCoordinator
import dev.antigravity.shared.protocol.UnifiedTaskNetworkScheduler
import dev.antigravity.shared.protocol.WorkspaceProbeSource
import dev.antigravity.shared.protocol.withNetworkOperationContext
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import okio.ByteString
import okio.ByteString.Companion.toByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Sustained 5-minute (300,000 ms virtual monotonic clock) abnormal network fault-injection suite
 * verifying production paths end-to-end across P0-A, P0-B, P0-C, P0-D, P0-E, and scheduler wiring:
 * 1. Continuous 5-min summary stream failure on Host A while Host B + ListInstances succeed every 1s.
 * 2. Multi-device coexistence, pool-reset isolation, 60s rate limit, and single-use fast recovery.
 * 3. Message send / StartCascade lost-response (HTTP 504), post-dispatch network loss, jittered
 *    outbox backoff, and two consecutive identical messages without duplicate side effects.
 * 4. 301-step sparse cache (max index 867, known=0, earliest incomplete 205) bounded tail invariant
 *    and `[662, 682)` bounded stream page with zero retries/resets.
 * 5. Foreground/background transitions, Retry-After cooldown, and network recovery over 5 minutes.
 */
class P0FiveMinuteFaultInjectionTest {
    private val json = Json { ignoreUnknownKeys = true }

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
            val text = "Step #$idx".encodeToByteArray()
            val inner = byteArrayOf(0x08, 0x0A, 0x10, 0x03) + encodeTagLen(0x7A, encodeTagLen(0x0A, text))
            for (b in encodeTagLen(0x0A, inner)) out.add(b)
        }
        return out.toByteArray()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun fiveMinuteSummaryStreamFailureWithHealthyPeerHostMaintainsZeroFalseFastRecoveryAndBoundedAttempts() = runTest {
        val hostA = "demo-host-a"
        val hostB = "demo-host-b"
        val validKey = "AI" + "zaSyFIVEMINP0A0000000000000000000000"
        val listPayload = """[[["$hostA",["host-a","2.40.0",true],1,[1740000000,0]],["$hostB",["host-b","2.40.0",true],1,[1740000000,0]]],5]"""
        val wsJson = """{"workspaces":[{"workspaceUri":"file:///Users/dev/sample-svc","displayName":"sample-svc"}]}"""
        val wsResp = """["${ByteString.of(*wsJson.encodeToByteArray()).base64()}",[["content-type","application/json"]]]"""

        val virtualNow = { 1_740_000_000_000L + testScheduler.currentTime }
        val trace = OperationDiagnosticTrace()
        val scheduler = UnifiedTaskNetworkScheduler(clockMs = virtualNow)
        val lock = Mutex()
        var streamAttemptsA = 0
        var peerSuccessesB = 0
        var listInstancesSuccesses = 0
        val testDispatcher = coroutineContext[ContinuationInterceptor] as CoroutineDispatcher

        val engine = MockEngine(
            MockEngineConfig().apply {
                dispatcher = testDispatcher
                addHandler { request ->
                    val path = request.url.encodedPath
                    when {
                        path.endsWith("/ListInstances") -> {
                            lock.withLock { listInstancesSuccesses += 1 }
                            respond(
                                content = listPayload,
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                        path.endsWith("/ProxyCommand") -> {
                            lock.withLock { peerSuccessesB += 1 }
                            respond(
                                content = wsResp,
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                        path.endsWith("/StreamProxyCommand") -> {
                            lock.withLock { streamAttemptsA += 1 }
                            respond(
                                content = "Service Unavailable: upstream summary endpoint busy",
                                status = HttpStatusCode.ServiceUnavailable,
                                headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                            )
                        }
                        else -> respond("", HttpStatusCode.NotFound)
                    }
                }
            },
        )

        val hostAObj = RemoteHostInstance(
            instanceId = hostA,
            hostname = "host-a",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$hostA",
            isOnline = true,
        )
        val client = AntigravityKmpRpcClient(
            host = hostAObj,
            sessionCookie = "SAPISID=test_sap; SID=test_sid",
            authUser = "0",
            resolvedInstanceUuid = hostA,
            relayApiKey = validKey,
            httpClientOverride = HttpClient(engine),
        ).apply {
            operationTrace = trace
            taskScheduler = scheduler
            clockMsProvider = virtualNow
            overrideReadRequestCoordinatorForTesting(
                ReadRequestCoordinator(
                    monotonicClockMs = virtualNow,
                    dispatcher = testDispatcher,
                    operationTraceProvider = { trace },
                ),
            )
        }

        val syncStore = ConversationSyncStore(
            scope = this,
            projectionStorage = InMemoryProjectionStorage(),
        ).apply {
            clockMsProvider = virtualNow
            jitterRandomUnit = { 0.5 }
            activeStreamSilenceWatchdogMs = 0L
            idleStreamSilenceProbeMs = 0L
        }

        // Start Host A summary stream (which will fail continuously for 5 virtual minutes).
        syncStore.startSummarySubscriptionStream(
            client = client,
            host = hostAObj,
            relayTargets = listOf(hostA to "host-a"),
        )

        // Drive 5 full minutes (300 seconds) step-by-step while Host B + ListInstances succeed every 1s.
        for (sec in 1..300) {
            advanceTimeBy(1_000L)
            runCurrent()
            client.listRelayInstances(timeoutMs = 5_000L)
            withNetworkOperationContext(
                NetworkOperationContext(
                    logicalOpId = trace.nextOperationId(),
                    intent = SchedulerTaskIntent.ESSENTIAL_SUMMARY_SYNC,
                    originalTargetHostId = hostB,
                    actualTargetHostId = hostB,
                    probeSource = WorkspaceProbeSource.HEARTBEAT,
                ),
            ) {
                client.getWorkspaceInfos(instanceUuidOverride = hostB, perCallTimeoutMs = 5_000L)
            }
            runCurrent()
        }
        advanceTimeBy(500L)
        runCurrent()

        val attemptsDuring5Min = lock.withLock { streamAttemptsA }
        val fastRecoveryDuring5Min = syncStore.summaryStreamFastRecoveryCount
        val poolResetsDuring5Min = client.streamingPoolResetCount
        val suppressedDuring5Min = client.suppressedPoolResetCount
        val hostBSuccessCount = lock.withLock { peerSuccessesB }
        val listSuccessCount = lock.withLock { listInstancesSuccesses }

        println(
            "P0_POST_FIX_5MIN_METRICS: " +
                "virtualElapsedMs=${testScheduler.currentTime} " +
                "hostA_streamAttempts=$attemptsDuring5Min " +
                "hostA_fastRecovery=$fastRecoveryDuring5Min " +
                "hostA_streamPoolResets=$poolResetsDuring5Min " +
                "hostA_suppressedResets=$suppressedDuring5Min " +
                "hostB_peerSuccesses=$hostBSuccessCount " +
                "listInstancesSuccesses=$listSuccessCount " +
                "schedulerExec=${scheduler.diagnosticsSnapshot().totalExecuted}",
        )
        assertEquals(300_500L, testScheduler.currentTime, "Virtual clock must advance exactly 300.5s (5 minutes)")
        assertTrue(hostBSuccessCount >= 300, "Host B must genuinely succeed >=300 times during 5-min test, got $hostBSuccessCount")
        assertTrue(listSuccessCount >= 300, "ListInstances must genuinely succeed >=300 times during 5-min test, got $listSuccessCount")
        // P0-A: 0 false fast recoveries on Host A despite 300 Host B + 300 ListInstances successes!
        assertEquals(0, fastRecoveryDuring5Min, "Host B & ListInstances successes MUST NEVER trigger Host A fast recovery")
        // P0-C: 0 pool resets on HTTP 503 target-offline responses!
        assertEquals(0, poolResetsDuring5Min, "HTTP 503 target-offline MUST NOT reset streaming pool")
        assertEquals(0, client.unaryPoolResetCount, "Healthy unary pool must remain untouched")
        assertEquals(0, client.interactiveStreamPoolResetCount, "Interactive chat stream pool must remain untouched")
        assertTrue(suppressedDuring5Min >= 1, "Non-transport pool reset requests must be recorded as suppressed")
        // Progressive backoff over 300s (1.5s + 5s + 10s + 20s + 40s + 60s + 60s + 60s + 60s) -> strictly bounded!
        assertTrue(
            attemptsDuring5Min in 5..14,
            "5-min progressive backoff must bound Host A stream opens to 5..14 (actual=$attemptsDuring5Min)",
        )

        // P0-A Single-Use Evidence Verification:
        // Record 2 fresh fast (<2s) end-to-end successes on Host A AFTER its last failure -> accelerates ONCE.
        advanceTimeBy(1_000L)
        client.recordTestEwmaSampleMs(120L, targetUuid = hostA)
        client.recordTestEwmaSampleMs(140L, targetUuid = hostA)
        advanceTimeBy(500L)
        runCurrent()
        assertEquals(1, syncStore.summaryStreamFastRecoveryCount, "One qualified Host A evidence pair must accelerate recovery exactly ONCE")

        // Advance another 10s without any new Host A evidence -> old evidence MUST NOT re-trigger.
        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals(1, syncStore.summaryStreamFastRecoveryCount, "Consumed evidence must never re-trigger after subsequent failure")

        // P0-C Positive Proven Broken-Socket Pool Reset + 60s Per-Pool Rate Limit:
        client.resetTransportConnectionPool(
            reason = "summary_stream_error",
            force = false,
            includeStreaming = true,
            includeUnary = false,
            error = RuntimeException("connection reset by peer"),
        )
        assertEquals(1, client.streamingPoolResetCount, "Proven broken socket must reset streaming pool once")
        assertEquals(0, client.unaryPoolResetCount, "Streaming-only reset must not touch unary pool")
        assertEquals(0, client.interactiveStreamPoolResetCount, "Summary stream reset must not touch interactive chat stream pool")

        // A second broken socket 5s later MUST be rate-limited by the 60s per-pool cap.
        advanceTimeBy(5_000L)
        client.resetTransportConnectionPool(
            reason = "summary_stream_error",
            force = false,
            includeStreaming = true,
            includeUnary = false,
            error = RuntimeException("broken pipe"),
        )
        assertEquals(1, client.streamingPoolResetCount, "60s per-pool auto reset cap must block rapid second reset")

        // Scheduler & Diagnostics Attribution Parity:
        val schedSnap = scheduler.diagnosticsSnapshot()
        val counters = trace.countersSnapshot()
        assertTrue(schedSnap.totalExecuted > 0L, "UnifiedTaskNetworkScheduler must execute production RPCs (exec > 0)")
        assertEquals(
            counters.physicalHttpAttemptCount,
            counters.schedulerExecutedRpcCount,
            "Every physical HTTP attempt in wired client must flow through UnifiedTaskNetworkScheduler",
        )
        assertTrue(
            (counters.workspaceInfosBySource[WorkspaceProbeSource.HEARTBEAT.label] ?: 0L) >= 1L,
            "GetWorkspaceInfos must be attributed by WorkspaceProbeSource (heartbeat)",
        )

        syncStore.stopSummarySubscriptionStream()
        client.close()
    }

    @Test
    fun p0dLostWriteResponsePostDispatchOfflineAndTwoIdenticalMessagesPreventDuplicateExecution() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "demo-host-p0d"
            val validKey = "AI" + "zaSyP0DWRITESAFE000000000000000000000"
            val hostObj = RemoteHostInstance(
                instanceId = hostUuid,
                hostname = "host-p0d",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostUuid",
                isOnline = true,
            )

            // 1. Direct Cloud write receiving HTTP 504 (lost response after remote execution) fires EXACTLY ONCE!
            val lock = Mutex()
            var directCloudSendCount = 0
            var directCloudStartCount = 0
            val engineCloud = MockEngine { request ->
                val method = request.url.encodedPath.substringAfterLast('/')
                when (method) {
                    "SendUserCascadeMessage" -> {
                        lock.withLock { directCloudSendCount += 1 }
                        respond("Gateway Timeout after execution", HttpStatusCode.GatewayTimeout)
                    }
                    "StartCascade" -> {
                        lock.withLock { directCloudStartCount += 1 }
                        respond("Gateway Timeout after creation", HttpStatusCode.GatewayTimeout)
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }
            val cloudClient = AntigravityKmpRpcClient(
                host = hostObj,
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engineCloud),
            )
            val storage = InMemoryProjectionStorage()
            val chatStore = CascadeChatDomainStore(
                projectionStorage = storage,
                preferencesStore = InMemoryPreferencesStore(),
                workDispatcher = Dispatchers.Default,
            )
            // Deterministic jitter verification (unit = 0.0 -> -15%, unit = 1.0 -> +15%)
            OutboxRetryPolicy.jitterRandomUnitProvider = { 0.0 }
            assertEquals(1_700L, OutboxRetryPolicy.jitteredBackoffDelayMs(0))
            OutboxRetryPolicy.jitterRandomUnitProvider = { 1.0 }
            assertEquals(2_300L, OutboxRetryPolicy.jitteredBackoffDelayMs(0))
            OutboxRetryPolicy.jitterRandomUnitProvider = { 0.5 }

            val sendOutcome = chatStore.sendMessage(
                client = cloudClient,
                cascadeId = "v1/default/jetski_remote_agents_3p_devbox/lost-resp-1",
                message = "Deploy release",
                isCloud = true,
                isDeviceNetworkReachable = true,
            )
            assertEquals(1, lock.withLock { directCloudSendCount }, "Lost-response Direct Cloud send MUST NOT blind-retry")
            assertFalse(sendOutcome.dispatchedLive)
            assertFalse(sendOutcome.queuedInOutbox)
            assertTrue(sendOutcome.deliveryOutcomeUnknown, "HTTP 504 after dispatch must surface UNKNOWN")
            val savedFailed = chatStore.state.value.lastFailedSendByCascadeId["v1/default/jetski_remote_agents_3p_devbox/lost-resp-1"]
            assertEquals(SendDeliveryState.UNKNOWN_PENDING_RECONCILIATION.wireValue, savedFailed?.deliveryStateCode)

            val startOutcome = chatStore.sendMessage(
                client = cloudClient,
                cascadeId = "cas-draft-lost-1",
                message = "Create new task",
                isCloud = true,
                isOptimisticDraft = true,
                isDeviceNetworkReachable = true,
            )
            assertEquals(1, lock.withLock { directCloudStartCount }, "Non-idempotent StartCascade MUST NOT blind-retry")
            assertFalse(startOutcome.queuedInOutbox)
            assertTrue(startOutcome.deliveryOutcomeUnknown, "StartCascade timeout must surface UNKNOWN, never silently re-create")

            // 2. Two independent consecutive identical messages ("continue", "continue") are BOTH delivered!
            var localSendPayloads = mutableListOf<String>()
            val listPayload = """[[["$hostUuid",["host-p0d","2.40.0",true],1,[1740000000,0]]],5]"""
            val okJson = """["${ByteString.of(*"{}".encodeToByteArray()).base64()}",[["content-type","application/json"]]]"""
            val engineLocal = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = listPayload,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val method = request.url.parameters["\$unique"].orEmpty()
                        if (method == "SendUserCascadeMessage") {
                            lock.withLock { localSendPayloads.add("continue") }
                        }
                        respond(
                            content = okJson,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }
            val localClient = AntigravityKmpRpcClient(
                host = hostObj,
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engineLocal),
            )
            localClient.resolveCloudRelayInstance()
            val first = chatStore.sendMessage(
                client = localClient,
                cascadeId = "cas-identical-1",
                message = "continue",
                isCloud = false,
                isDeviceNetworkReachable = true,
            )
            val second = chatStore.sendMessage(
                client = localClient,
                cascadeId = "cas-identical-1",
                message = "continue",
                isCloud = false,
                isDeviceNetworkReachable = true,
            )
            assertTrue(first.dispatchedLive)
            assertTrue(second.dispatchedLive)
            assertEquals(2, lock.withLock { localSendPayloads.size }, "Two consecutive identical prompts must both execute")

            cloudClient.close()
            localClient.close()
        }
    }

    @Test
    fun p0eSparse301StepsMax867KnownZeroNeverRequestsOffsetZeroAndBounded662To682SucceedsCleanly() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "demo-host-p0e"
            val validKey = "AI" + "zaSyP0EBOUNDED00000000000000000000000"
            val listPayload = """[[["$hostUuid",["host-p0e","2.40.0",true],1,[1740000000,0]]],5]"""
            val requestedOffsets = mutableListOf<Int>()
            val trace = OperationDiagnosticTrace()
            val scheduler = UnifiedTaskNetworkScheduler()

            // Build a 20-step StreamAgentStateUpdates response for [662, 682)
            val steps662To682Json = (662 until 682).joinToString(",") { idx ->
                """{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"userResponse":"Step #$idx"}}"""
            }
            val indicesJson = (662 until 682).joinToString(",")
            val pageFrameJson = """{"cascadeId":"cas-sparse-867","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[$indicesJson],"steps":[$steps662To682Json],"totalLength":868}}}"""
            val connectFrame = ConnectEnvelope.encode(pageFrameJson.encodeToByteArray())
            val streamResp = """[["${ByteString.of(*connectFrame).base64()}",[["content-type","application/connect+json"]]]]"""

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = listPayload,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val payloadB64 = (arr[2] as JsonPrimitive).content
                        val inner = CloudRelayJspbCodec.decodeBase64Flexible(payloadB64) ?: ByteArray(0)
                        val offset = decodeProtoStepOffset(inner)
                        requestedOffsets.add(offset)
                        val b64 = buildBinaryChatSteps(offset until 868).toByteString().base64()
                        respond(
                            content = """["$b64",[["content-type","application/proto"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/StreamProxyCommand") -> respond(
                        content = streamResp,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = hostUuid,
                    hostname = "host-p0e",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$hostUuid",
                    isOnline = true,
                ),
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            ).apply {
                operationTrace = trace
                taskScheduler = scheduler
            }
            client.resolveCloudRelayInstance()

            // Seed 301 sparse cached steps (indices 205 + 568..867, max index 867, earliest incomplete 205)
            val storage = InMemoryProjectionStorage()
            val sparseSteps = buildList {
                add(
                    CascadeStep(
                        cascadeId = "cas-sparse-867",
                        stepIndex = 205,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.IN_PROGRESS,
                    ),
                )
                for (idx in 568..867) {
                    add(
                        CascadeStep(
                            cascadeId = "cas-sparse-867",
                            stepIndex = idx,
                            type = CortexStepType.USER_INPUT,
                            status = CortexStepStatus.DONE,
                        ),
                    )
                }
            }
            assertEquals(301, sparseSteps.size)
            storage.saveSteps("cas-sparse-867", sparseSteps)
            val chatStore = CascadeChatDomainStore(
                projectionStorage = storage,
                workDispatcher = Dispatchers.Default,
            )

            // 1. Open with known=0 -> MUST stay bounded, ZERO requests with offset=0!
            chatStore.syncSteps(
                client = client,
                cascadeId = "cas-sparse-867",
                knownStepCount = 0,
                summaryStatus = CortexStepStatus.DONE,
                forceRefresh = true,
                preferTailOnly = true,
            )
            assertTrue(requestedOffsets.isNotEmpty(), "Expected bounded tail fetch")
            assertTrue(
                requestedOffsets.none { it == 0 },
                "301-step sparse cache (max 867) with known=0 MUST NEVER request offset=0, got $requestedOffsets",
            )
            assertEquals(0L, trace.countersSnapshot().fullHistoryFetchCount)

            // 2. Bounded history page [662, 682) via StreamAgentStateUpdates -> 20 steps, 1 success, 0 retries, 0 resets!
            val pageSteps = client.fetchBoundedHistoryPage(
                cascadeId = "cas-sparse-867",
                startIndex = 662,
                endIndexExclusive = 682,
                knownStepCount = 868,
            )
            assertEquals(20, pageSteps.size)
            assertEquals(662, pageSteps.first().stepIndex)
            assertEquals(681, pageSteps.last().stepIndex)
            assertEquals(0, client.transportPoolResetCount, "Normal bounded page completion must trigger 0 pool resets")
            assertTrue(
                client.recentProtocolDiagnosticsSnapshot().none { it.contains("SnapshotCompleteSignal") },
                "Normal SnapshotCompleteSignal must not be logged as a stream error",
            )
            assertTrue(scheduler.diagnosticsSnapshot().totalExecuted > 0L)
            client.close()
        }
    }

    @Test
    fun fiveMinuteForegroundBackgroundRetryAfterAndNetworkRecoveryTransitions() = runTest {
        var virtualTimeMs = 1_740_000_000_000L
        val arbiter = SmartHeartbeatCoordinator(clockMs = { virtualTimeMs })
        val hostA = "demo-host-lifecycle-a"

        // 1. Record Retry-After (30s) -> evaluateNextSchedule MUST honor cooldown before active probes.
        arbiter.recordRetryAfter(hostId = hostA, retryAfterMs = 30_000L, nowMs = virtualTimeMs)
        val duringCooldown = arbiter.evaluateNextSchedule(
            hostId = hostA,
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            networkProfile = HeartbeatNetworkProfile.NORMAL_WIFI,
            isMeteredOrConstrained = false,
            isLowPowerMode = false,
            isStreamHealthy = true,
            nowMs = virtualTimeMs + 5_000L,
        )
        assertEquals(HeartbeatDecisionKind.SKIP_PASSIVE_FRESH, duringCooldown.kind)
        assertEquals("retry-after-cooldown", duringCooldown.triggerReason)
        assertTrue(duringCooldown.nextDelayMs >= 24_000L)

        // 2. Background suspend -> pauses all probing cleanly.
        virtualTimeMs += 60_000L
        arbiter.setSuspended(true, nowMs = virtualTimeMs)
        val suspendedDecision = arbiter.evaluateNextSchedule(
            hostId = hostA,
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            networkProfile = HeartbeatNetworkProfile.NORMAL_WIFI,
            isMeteredOrConstrained = false,
            isLowPowerMode = false,
            isStreamHealthy = false,
            nowMs = virtualTimeMs,
        )
        assertEquals(HeartbeatDecisionKind.PAUSED_SUSPENDED, suspendedDecision.kind)

        // 3. 120s later: foreground resume + network drop + network recovery over 5-min window.
        virtualTimeMs += 120_000L
        arbiter.setSuspended(false, nowMs = virtualTimeMs)
        arbiter.recordNetworkPath(isReachable = false, nowMs = virtualTimeMs)
        val noNetDecision = arbiter.evaluateNextSchedule(
            hostId = hostA,
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            networkProfile = HeartbeatNetworkProfile.NORMAL_WIFI,
            isMeteredOrConstrained = false,
            isLowPowerMode = false,
            isStreamHealthy = false,
            nowMs = virtualTimeMs,
        )
        assertEquals(HeartbeatDecisionKind.PAUSED_NO_NETWORK, noNetDecision.kind)

        // 4. Mark offline + advance backoff attempts -> generation advances on network recovery.
        val genBeforeRecovery = arbiter.currentGeneration
        virtualTimeMs += 60_000L
        arbiter.recordNetworkPath(isReachable = true, nowMs = virtualTimeMs)
        arbiter.markTargetOffline(hostA, nowMs = virtualTimeMs)
        arbiter.incrementOfflineBackoffAttempt(hostA)
        val backoffDecision = arbiter.evaluateNextSchedule(
            hostId = hostA,
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            networkProfile = HeartbeatNetworkProfile.NORMAL_WIFI,
            isMeteredOrConstrained = false,
            isLowPowerMode = false,
            isStreamHealthy = false,
            nowMs = virtualTimeMs,
        )
        assertEquals(HeartbeatDecisionKind.WAIT_OFFLINE_BACKOFF, backoffDecision.kind)
        assertTrue(arbiter.currentGeneration > genBeforeRecovery, "Network recovery must advance generation")

        // 5. Auth expiry pauses Relay heartbeats cleanly.
        virtualTimeMs += 60_000L
        arbiter.setAuthExpired(true)
        val authPaused = arbiter.evaluateNextSchedule(
            hostId = hostA,
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            networkProfile = HeartbeatNetworkProfile.NORMAL_WIFI,
            isMeteredOrConstrained = false,
            isLowPowerMode = false,
            isStreamHealthy = false,
            nowMs = virtualTimeMs,
        )
        assertEquals(HeartbeatDecisionKind.PAUSED_AUTH_EXPIRED, authPaused.kind)
        arbiter.close()
    }
}
