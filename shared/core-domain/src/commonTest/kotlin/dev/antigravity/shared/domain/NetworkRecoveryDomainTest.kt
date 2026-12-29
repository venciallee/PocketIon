package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.RunCommandInteractionSpec
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.ConnectEnvelope
import dev.antigravity.shared.protocol.TransportConnectionDeadException
import dev.antigravity.shared.protocol.currentTimeMillis
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import okio.ByteString.Companion.toByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Queued messages, approvals and push streams must survive a short loss of the phone's connection. */
class NetworkRecoveryDomainTest {
    private val hostId = "demo-mac-recovery-v1"
    private val cascadeId = "demo-recovery-chat"
    private val relayKey = "AI" + "zaSyRECOVERY0000000000000000000000000"

    // region Outbox

    private fun queuedMessage(ageMs: Long) = DurableOutboxEntry(
        id = "outbox-recovery-1",
        cascadeId = cascadeId,
        kind = OutboxPayloadKind.USER_MESSAGE,
        messageText = "Hello",
        createdAtEpochMs = currentTimeMillis() - ageMs,
        clientMessageId = "msg-recovery-1",
    )

    private suspend fun CascadeChatDomainStore.replayWhileUnreachable() = replayPendingOutbox(
        client = null,
        incrementRetryOnSkippedUnreachable = true,
        shouldReplayEntry = { false },
        unreachableReasonForEntry = { "No internet connection" },
    )

    @Test
    fun `waiting for a connection does not use up send attempts`() = runTest {
        val storage = InMemoryProjectionStorage()
        val store = CascadeChatDomainStore(storage, preferencesStore = InMemoryPreferencesStore())
        storage.enqueueOutbox(queuedMessage(ageMs = 60_000L))

        repeat(10) { store.replayWhileUnreachable() }

        assertEquals(0, storage.loadPendingOutbox().single().retryCount)
        assertTrue(store.state.value.lastFailedSendByCascadeId.isEmpty())
    }

    @Test
    fun `a message that waited too long is reported as failed`() = runTest {
        val storage = InMemoryProjectionStorage()
        val store = CascadeChatDomainStore(storage, preferencesStore = InMemoryPreferencesStore())
        storage.enqueueOutbox(queuedMessage(ageMs = OutboxRetryPolicy.STALE_OUTBOX_TTL_MS + 1_000L))

        store.replayWhileUnreachable()

        assertTrue(storage.loadPendingOutbox().isEmpty())
        assertEquals("No internet connection", store.state.value.lastFailedSendByCascadeId.getValue(cascadeId).errorMessage)
    }

    @Test
    fun `the wait between checks grows with the age of the message`() {
        val delays = listOf(0L, 3_000L, 10_000L, 60_000L, 500_000L).map { ageMs ->
            OutboxRetryPolicy.waitDelayMs(ageMs) { 0.5 }
        }
        assertEquals(listOf(2_000L, 5_000L, 12_000L, 25_000L, 25_000L), delays)
    }

    // endregion

    // region Approvals

    private fun proxyOk(jsonPayload: String): String =
        """["${jsonPayload.encodeToByteArray().toByteString().base64()}",[["content-type","application/json"]]]"""

    private fun MockRequestHandleScope.json(content: String): HttpResponseData = respond(
        content = content,
        status = HttpStatusCode.OK,
        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
    )

    private fun rpcMethod(request: HttpRequestData): String {
        val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
        val body = Json.parseToJsonElement(bytes.decodeToString()) as JsonArray
        return (body[1] as JsonPrimitive).content.substringAfterLast('/')
    }

    private inner class ApprovalFixture {
        private val lock = Mutex()
        private var approvals = 0

        @kotlin.concurrent.Volatile
        var isListedOnline = true

        private val engine = MockEngine { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/ListInstances") -> {
                    val status = if (isListedOnline) 1 else 2
                    json("""[[["$hostId",["Demo-Mac","2.42.0",true],$status,[1740000000,0]]],5]""")
                }
                path.endsWith("/ProxyCommand") -> {
                    if (rpcMethod(request) == "HandleCascadeUserInteraction") lock.withLock { approvals += 1 }
                    json(proxyOk("""{"workspaceInfos":[],"trajectorySummaries":{}}"""))
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            enablePostConnectHydration = false,
            clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                AntigravityKmpRpcClient(
                    host = host,
                    csrfToken = csrf,
                    sessionCookie = cookie,
                    authUser = authUser,
                    resolvedInstanceUuid = resolvedUuid,
                    relayApiKey = relayApiKey,
                    tlsConfig = tlsConfig,
                    httpClientOverride = HttpClient(engine),
                )
            },
        )

        suspend fun approvalCount(): Int = lock.withLock { approvals }

        suspend fun connectThenLoseHost() {
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostId",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = relayKey,
                strictTargetMatch = false,
            )
            coordinator.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = cascadeId,
                    title = "Recovery",
                    status = CortexStepStatus.WAITING,
                    workspaceUri = "file:///Users/dev/demo",
                    stepCount = 5,
                    originInstanceUuid = hostId,
                    originHostName = "Demo-Mac",
                ),
            )
            coordinator.connectionStore.markInstanceOffline(instanceUuid = hostId, errorMessage = "timed out")
            assertFalse(coordinator.connectionStore.state.value.isLocalHostOnline(hostId, null))
        }

        suspend fun deny() = coordinator.resolveWaitingInteraction(
            cascadeId = cascadeId,
            stepIndex = 4,
            decision = InteractionDecision.Reject,
            instanceUuidOverride = hostId,
            stepOverride = CascadeStep(
                cascadeId = cascadeId,
                stepIndex = 4,
                type = CortexStepType.RUN_COMMAND,
                status = CortexStepStatus.WAITING,
                runCommand = RunCommandPayload(commandId = "cmd-4", commandLine = "git status", cwd = "/Users/dev/demo"),
                requestedInteraction = RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                    runCommand = RunCommandInteractionSpec(proposedCommandLine = "git status", cwd = "/Users/dev/demo"),
                ),
            ),
        )
    }

    @Test
    fun `an outdated offline status does not refuse a decision`() = runTest {
        withContext(Dispatchers.Default) {
            val fixture = ApprovalFixture()
            try {
                fixture.connectThenLoseHost()
                fixture.deny()
                assertEquals(1, fixture.approvalCount())
                assertTrue(fixture.coordinator.connectionStore.state.value.isLocalHostOnline(hostId, null))
            } finally {
                fixture.coordinator.close()
            }
        }
    }

    @Test
    fun `a decision for a host that is really offline is refused before sending`() = runTest {
        withContext(Dispatchers.Default) {
            val fixture = ApprovalFixture()
            try {
                fixture.connectThenLoseHost()
                fixture.isListedOnline = false
                val error = runCatching { fixture.deny() }.exceptionOrNull()
                assertFalse(assertIs<AntigravityRpcError.InteractionRejected>(error).isUncertainApproval())
                assertEquals(0, fixture.approvalCount())
                assertFalse(cascadeId in fixture.coordinator.pendingApprovalChecks.value, "the decision must stay available")
                val chat = fixture.coordinator.chatState.value
                assertEquals(
                    listOf("Demo-Mac is offline. Your decision was not sent."),
                    chat.approvalFailureByKey.values.toList(),
                )
                assertTrue(chat.submittingApprovalKeys.isEmpty())
            } finally {
                fixture.coordinator.close()
            }
        }
    }

    @Test
    fun `an unverified probe does not flash an offline host online or reset backoff`() = runTest {
        withContext(Dispatchers.Default) {
            var proxyShouldRespond = true
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") ->
                        json("""[[["$hostId",["Demo-Mac","2.42.0",true],1,[1740000000,0]]],5]""")
                    path.endsWith("/ProxyCommand") -> {
                        if (proxyShouldRespond) {
                            json(proxyOk("""{"workspaceInfos":[],"trajectorySummaries":{}}"""))
                        } else {
                            respond("timeout", HttpStatusCode.GatewayTimeout)
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }
            val coordinator = AntigravityCoreCoordinator(
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
                enablePostConnectHydration = false,
                clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                    AntigravityKmpRpcClient(
                        host = host,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = authUser,
                        resolvedInstanceUuid = resolvedUuid,
                        relayApiKey = relayApiKey,
                        tlsConfig = tlsConfig,
                        httpClientOverride = HttpClient(engine),
                    )
                },
            )
            try {
                coordinator.connectCloudRelay(
                    relayUrlString = "https://antigravity.google.com/r/$hostId",
                    sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                    relayApiKey = relayKey,
                    strictTargetMatch = false,
                )
                coordinator.connectionStore.markInstanceOffline(instanceUuid = hostId, errorMessage = "tunnel not found")
                coordinator.connectionStore.heartbeatArbiter.recordTargetFailure(
                    hostId = hostId,
                    isStrongAnomaly = true,
                    isConfirmedUnregistered = true,
                    isConfirmedTunnelFailure = true,
                )
                coordinator.connectionStore.incrementReconnectAttempt()
                coordinator.connectionStore.incrementReconnectAttempt()
                assertEquals(2, coordinator.connectionStore.currentReconnectAttempt())

                // Stale ListInstances still reports CONNECTED while E2E ProxyCommand fails with 504.
                proxyShouldRespond = false
                val unverified = coordinator.connectionStore.probeHostReachabilityInternal(
                    allowCrossHostFallback = false,
                    verifyEndToEnd = false,
                    targetHostId = hostId,
                )
                assertFalse(unverified.isSelectedHostOnline, "Unverified probe must not recover offline host")
                assertFalse(coordinator.connectionStore.state.value.isConnected)
                assertFalse(coordinator.connectionStore.state.value.activeHost?.isOnline == true)
                assertEquals(2, coordinator.connectionStore.currentReconnectAttempt(), "Reconnect backoff must not reset to 0")
                assertTrue(
                    coordinator.connectionStore.state.value.recentDiagnosticEvents.none { it.code == "probe-recovered" },
                    "Unverified probe must not log probe-recovered",
                )

                // Once E2E ProxyCommand genuinely answers, both ConnectionState and SmartHeartbeat recover together.
                proxyShouldRespond = true
                val recovered = coordinator.connectionStore.probeHostReachabilityInternal(
                    allowCrossHostFallback = false,
                    verifyEndToEnd = true,
                    targetHostId = hostId,
                )
                assertTrue(recovered.isSelectedHostOnline)
                assertTrue(recovered.targetVerified)
                assertTrue(coordinator.connectionStore.state.value.isConnected)
                assertTrue(coordinator.connectionStore.state.value.activeHost?.isOnline == true)
                assertEquals(0, coordinator.connectionStore.currentReconnectAttempt())
                assertFalse(coordinator.connectionStore.heartbeatArbiter.isHostOfflineOrCircuitOpen(hostId))
            } finally {
                coordinator.close()
            }
        }
    }

    // endregion

    // region Push stream

    @Test
    fun `a replaced connection reopens the summary stream without backing off`() = runTest {
        withContext(Dispatchers.Default) {
            val lock = Mutex()
            var opens = 0
            val live = CompletableDeferred<ByteChannel>()
            val engine = MockEngine { request ->
                if (!request.url.encodedPath.endsWith("/StreamProxyCommand")) return@MockEngine respond("", HttpStatusCode.NotFound)
                if (lock.withLock { opens += 1; opens } <= 3) throw TransportConnectionDeadException("summary stream")
                val summary = """{"updates":{"$cascadeId":{"summary":"Task","status":"CASCADE_RUN_STATUS_RUNNING","stepCount":2}}}"""
                val frame = ConnectEnvelope.encode(summary.encodeToByteArray()).toByteString().base64()
                val channel = ByteChannel(autoFlush = true)
                channel.writeFully("""[["$frame",[["content-type","application/connect+json"]]],""".encodeToByteArray())
                live.complete(channel)
                respond(channel, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
            }
            val host = RemoteHostInstance(
                instanceId = hostId,
                hostname = "Demo-Mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$hostId",
                isOnline = true,
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                authUser = "0",
                resolvedInstanceUuid = hostId,
                relayApiKey = relayKey,
                httpClientOverride = HttpClient(engine),
            )
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val store = ConversationSyncStore(scope = scope, projectionStorage = InMemoryProjectionStorage())
            val reportedError = CompletableDeferred<Throwable>()
            try {
                store.startSummarySubscriptionStream(
                    client = client,
                    host = host,
                    relayTargets = listOf(hostId to "Demo-Mac"),
                    onStreamError = { reportedError.complete(it) },
                )
                assertNotNull(withTimeout(4_000L) { store.state.first { it.isStreamHealthy } })
                assertFalse(reportedError.isCompleted, "a replaced phone connection says nothing about the host")
            } finally {
                store.stopSummarySubscriptionStream()
                scope.cancel()
                if (live.isCompleted) live.await().cancel(null)
                client.close()
            }
        }
    }

    // endregion
}
