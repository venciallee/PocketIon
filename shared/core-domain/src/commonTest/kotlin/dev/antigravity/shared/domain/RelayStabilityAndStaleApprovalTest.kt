package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.RunCommandInteractionSpec
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.NoopNetworkReachabilityMonitor
import dev.antigravity.shared.platform.StaticPowerStateProvider
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.CloudRelayJspbCodec
import dev.antigravity.shared.protocol.OperationDiagnosticTrace
import dev.antigravity.shared.protocol.currentTimeMillis
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import okio.ByteString.Companion.toByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Domain-level P0 regression tests covering:
 * 1. `forceRefresh` stays strictly bounded on 878-step conversations (never `stepOffset = 0`).
 * 2. Summary-stream errors recycle ONLY the streaming pool (`unaryPoolResetCount == 0`).
 * 3. Monotonic online/offline arbitration rejects stale offline transitions after newer online confirmation.
 * 4. Stale cached `Waiting` approval cards are cleared on superseded `DONE` summary and flagged unverified on sync error.
 * 5. `OperationDiagnosticTrace` L1/L2/miss cache counters are accurately incremented on real calls.
 */
class RelayStabilityAndStaleApprovalTest {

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

    @Test
    fun forceSyncStepsOn878StepChatStaysBoundedAndTracksCacheAndHistoryCounters() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-force-878"
            val instanceUuid = "inst-force-878"
            val requestedOffsets = mutableListOf<Int>()
            val trace = OperationDiagnosticTrace()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$instanceUuid",["demo-mac","2.34.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val payloadB64 = (arr[2] as JsonPrimitive).content
                        val inner = CloudRelayJspbCodec.decodeBase64Flexible(payloadB64) ?: ByteArray(0)
                        val offset = decodeProtoStepOffset(inner)
                        requestedOffsets.add(offset)
                        val b64 = buildBinaryChatSteps(offset until 878).toByteString().base64()
                        respond(
                            content = """["$b64",[["content-type","application/proto"]]]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }
            val client = AntigravityKmpRpcClient(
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
            ).also { it.operationTrace = trace }
            client.resolveCloudRelayInstance()

            val chatStore = CascadeChatDomainStore(
                projectionStorage = InMemoryProjectionStorage(),
                workDispatcher = Dispatchers.Default,
            )

            // 1. forceRefresh = true (simulating user Retry / pull-to-refresh) must STILL stay bounded at 858
            val steps = chatStore.syncSteps(
                client = client,
                cascadeId = cid,
                knownStepCount = 878,
                summaryStatus = CortexStepStatus.DONE,
                forceRefresh = true,
                preferTailOnly = true,
            )
            assertEquals(20, steps.size)
            assertEquals(listOf(858), requestedOffsets, "forceRefresh=true must NEVER fall back to stepOffset=0")
            assertEquals(0L, trace.countersSnapshot().fullHistoryFetchCount)
            assertEquals(1L, trace.countersSnapshot().boundedPageFetchCount)
            assertEquals(1L, trace.countersSnapshot().cacheMisses)

            // 2. Subsequent idle open hits L1 memory cache with 0 network RPCs
            val cachedAgain = chatStore.syncSteps(
                client = client,
                cascadeId = cid,
                knownStepCount = 878,
                summaryStatus = CortexStepStatus.DONE,
                forceRefresh = false,
                preferTailOnly = true,
            )
            assertEquals(20, cachedAgain.size)
            assertEquals(listOf(858), requestedOffsets, "L1 cache hit must not issue a second RPC")
            assertEquals(1L, trace.countersSnapshot().cacheL1Hits)
        }
    }

    @Test
    fun summaryStreamErrorResetsOnlyStreamingPoolAndPreservesHealthyUnaryPool() = runTest {
        withContext(Dispatchers.Default) {
            val instanceUuid = "inst-stream-reset-iso"
            val trace = OperationDiagnosticTrace()
            var streamAttempts = 0
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$instanceUuid",["demo-mac","2.34.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/StreamProxyCommand") -> {
                        streamAttempts += 1
                        respond(
                            content = "Gateway Timeout",
                            status = HttpStatusCode.GatewayTimeout,
                            headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }
            val client = AntigravityKmpRpcClient(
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
            ).also { it.operationTrace = trace }
            client.resolveCloudRelayInstance()

            val syncStore = ConversationSyncStore(
                projectionStorage = InMemoryProjectionStorage(),
                scope = this,
            ).apply {
                singleSubscriptionRebuildDelayMs = 25L
                summaryStreamRetryDelaysMs = longArrayOf(25L, 25L)
            }
            syncStore.startSummarySubscriptionStream(
                client = client,
                host = client.host,
                relayTargets = listOf(instanceUuid to "demo-mac"),
            )

            // Wait for 2 stream error cycles: 1st error performs a single-subscription rebuild,
            // 2nd error requests a streaming pool reset which P0-C suppresses because HTTP 504
            // is a server response, NOT a proven local socket break.
            var waited = 0
            while ((streamAttempts < 2 || client.suppressedPoolResetCount == 0) && waited < 60) {
                delay(25L)
                waited += 1
            }
            syncStore.stopSummarySubscriptionStream()

            assertTrue(streamAttempts >= 2, "Expected at least two summary stream attempts")
            assertTrue(syncStore.summaryStreamSingleRebuildCount >= 1, "1st stream error must perform single-subscription rebuild")
            assertEquals(
                0,
                client.unaryPoolResetCount,
                "Summary stream errors MUST NOT reset the healthy unary HTTP/2 pool",
            )
            assertEquals(
                0,
                client.streamingPoolResetCount,
                "Ordinary HTTP 504 summary stream error MUST NOT reset shared streaming pool (P0-C)",
            )
            assertTrue(
                client.suppressedPoolResetCount >= 1,
                "Expected suppressed non-transport pool reset to be counted in diagnostics",
            )

            // Positive P0-C check: a genuine underlying broken socket resets ONLY the streaming pool
            // while preserving the healthy unary HTTP/2 pool.
            client.resetTransportConnectionPool(
                reason = "summary_stream_error",
                force = false,
                includeStreaming = true,
                includeUnary = false,
                error = RuntimeException("connection reset by peer"),
            )
            assertEquals(1, client.streamingPoolResetCount, "Proven broken socket must reset streaming pool")
            assertEquals(0, client.unaryPoolResetCount, "Streaming-only broken socket reset must preserve unary pool")
            val report = trace.formatReportLines(nowMs = currentTimeMillis()).joinToString("\n")
            assertTrue(report.contains("summary_stream_error(stream)="), "Expected stream-only reset label in report: $report")
        }
    }

    @Test
    fun monotonicOnlineArbitrationRejectsStaleOfflineTransitionAfterNewerOnlineProbe() {
        val store = ConnectionDomainStore(
            secretStore = InMemorySecretStore(),
            preferencesStore = InMemoryPreferencesStore(),
            networkMonitor = NoopNetworkReachabilityMonitor(),
            powerStateProvider = StaticPowerStateProvider(),
            projectionStorage = InMemoryProjectionStorage(),
        )
        val hostId = "inst-demo-monotonic"
        val t0StartedSlowSync = 1_000_000L
        val t1ConfirmedOnline = 1_002_000L

        store.recordConfirmedHostOnline(hostId, timestampMs = t1ConfirmedOnline)
        assertEquals(t1ConfirmedOnline, store.lastConfirmedOnlineAtMs(hostId))

        // Stale offline transition from an older slow sync started at t0 MUST be rejected
        store.markInstanceOffline(
            instanceUuid = hostId,
            errorMessage = "stale sync returned empty",
            failureStartedAtMs = t0StartedSlowSync,
        )
        val diag = store.formatDiagnosticsReport()
        assertTrue(diag.contains("stale-offline-rejected"), "Expected stale-offline-rejected event in diagnostics: $diag")
        assertTrue(
            store.state.value.recentDiagnosticEvents.none { it.code == "instance-offline" },
            "Stale offline must NOT emit instance-offline event: ${store.state.value.recentDiagnosticEvents}",
        )

        // A genuinely newer offline event (started AFTER t1ConfirmedOnline) IS accepted
        store.markInstanceOffline(
            instanceUuid = hostId,
            errorMessage = "confirmed newer offline",
            failureStartedAtMs = t1ConfirmedOnline + 500L,
        )
        assertTrue(
            store.state.value.recentDiagnosticEvents.any { it.code == "instance-offline" },
            "Newer offline transition must be accepted: ${store.state.value.recentDiagnosticEvents}",
        )
    }

    @Test
    fun staleCachedWaitingApprovalIsClearedOnSupersededDoneSummaryAndFlaggedUnverifiedOnError() = runTest {
        val cid = "cas-stale-approval"
        val chatStore = CascadeChatDomainStore(
            projectionStorage = InMemoryProjectionStorage(),
            workDispatcher = Dispatchers.Default,
        )
        val cachedWaitingStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 42,
            type = CortexStepType.RUN_COMMAND,
            status = CortexStepStatus.WAITING,
            runCommand = RunCommandPayload(
                commandId = "cmd-42",
                commandLine = "gh pr merge 101 --squash",
                cwd = "/Users/dev/demo",
            ),
            requestedInteraction = RequestedInteraction(
                kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                runCommand = RunCommandInteractionSpec(
                    proposedCommandLine = "gh pr merge 101 --squash",
                    cwd = "/Users/dev/demo",
                ),
            ),
        )
        chatStore.setActiveCascade(cid)
        chatStore.applyLiveSteps(cid, listOf(cachedWaitingStep))

        // 1. While waiting step is active and step sync failed (504), card is flagged sync-unverified
        assertEquals(1, chatStore.state.value.pendingWaitingStepsFor(cid).size)
        assertFalse(chatStore.state.value.isPendingApprovalSyncUnverified)
        chatStore.setStepLoadError("HTTP 504: ProxyCommand/GetCascadeTrajectorySteps timed out")
        assertTrue(chatStore.state.value.isPendingApprovalSyncUnverified)
        assertTrue(chatStore.state.value.isPendingApprovalSyncUnverifiedFor(cid))

        // 2. When authoritative summary proves Desktop is DONE and advanced past step 42 (stepCount=48),
        //    pendingWaitingStepsFor(cid, summary) filters it immediately and reconcileSupersededCachedWaitingSteps clears it.
        val doneSummary = CascadeSummary(
            cascadeId = cid,
            title = "Merged PR",
            status = CortexStepStatus.DONE,
            workspaceUri = "file:///Users/dev/demo",
            stepCount = 48,
            pendingWaitingSteps = emptyList(),
        )
        assertTrue(
            chatStore.state.value.pendingWaitingStepsFor(cid, doneSummary).isEmpty(),
            "Superseded DONE summary must suppress stale cached waiting step",
        )
        chatStore.reconcileSupersededCachedWaitingSteps(listOf(doneSummary))
        assertTrue(
            chatStore.state.value.pendingWaitingStepsFor(cid).isEmpty(),
            "Reconciling superseded DONE summary must clear stale cached waiting status",
        )
        assertEquals(
            CortexStepStatus.DONE,
            chatStore.state.value.stepsByCascadeId[cid]?.first()?.status,
        )
        assertFalse(chatStore.state.value.isPendingApprovalSyncUnverified)
    }
}
