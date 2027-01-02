package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.ConnectEnvelope
import dev.antigravity.shared.protocol.HostSyncHealthTracker
import dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder
import dev.antigravity.shared.protocol.ReadRequestCoordinator
import dev.antigravity.shared.protocol.RelayInstanceInfo
import dev.antigravity.shared.protocol.RelayInstanceStatus
import dev.antigravity.shared.protocol.SmartHeartbeatCoordinator
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okio.ByteString
import okio.ByteString.Companion.toByteString
import kotlin.coroutines.ContinuationInterceptor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SummaryStreamReconciliationTest {

    private val hostAUuid = "11111111-aaaa-4444-8888-aaaaaaaaaaaa"
    private val hostBUuid = "22222222-bbbb-4444-8888-bbbbbbbbbbbb"
    private val hostCUuid = "33333333-cccc-4444-8888-cccccccccccc"
    private val hostDUuid = "44444444-dddd-4444-8888-dddddddddddd"
    private val hostAName = "Host-Alpha"
    private val hostBName = "Host-Beta"
    private val hostCName = "Host-Gamma"
    private val hostDName = "Host-Delta"
    private val relayKey = "AI" + "zaSySUMMARYRECONCILE0000000000000000"

    private fun TestScope.testDispatcher(): CoroutineDispatcher =
        coroutineContext[ContinuationInterceptor] as CoroutineDispatcher

    private fun TestScope.virtualClock(): () -> Long = { 1_740_000_000_000L + testScheduler.currentTime }

    private fun TestScope.mockEngine(handler: MockRequestHandler): MockEngine =
        MockEngine(
            MockEngineConfig().apply {
                dispatcher = testDispatcher()
                addHandler(handler)
            },
        )

    private fun extractRequestBody(body: OutgoingContent): String =
        (body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString()
            ?: (body as? io.ktor.http.content.TextContent)?.text
            ?: ""

    private fun boqFirstFrame(summaryJson: String): ByteArray {
        val frame = ConnectEnvelope.encode(summaryJson.encodeToByteArray())
        return """[["${ByteString.of(*frame).base64()}",[["content-type","application/connect+json"]]],""".encodeToByteArray()
    }

    private fun boqNextFrame(summaryJson: String): ByteArray {
        val frame = ConnectEnvelope.encode(summaryJson.encodeToByteArray())
        return """["${ByteString.of(*frame).base64()}",[["content-type","application/connect+json"]]],""".encodeToByteArray()
    }

    private fun summaryRowJson(
        cascadeId: String,
        title: String,
        stepCount: Int = 2,
        status: String = "CASCADE_RUN_STATUS_IDLE",
    ): String =
        """{"updates":{"$cascadeId":{"summary":"$title","status":"$status","stepCount":$stepCount,"lastModifiedTime":"2026-04-01T10:00:00Z"}}}"""

    private fun proxyOk(jsonPayload: String): String =
        """["${jsonPayload.encodeToByteArray().toByteString().base64()}",[["content-type","application/json"]]]"""

    private fun relayHost(uuid: String, name: String): RemoteHostInstance =
        RemoteHostInstance(
            instanceId = uuid,
            hostname = name,
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$uuid",
            isOnline = true,
        )

    private fun TestScope.newRelayClient(
        host: RemoteHostInstance,
        engine: MockEngine,
        heartbeatArbiter: SmartHeartbeatCoordinator? = null,
    ): AntigravityKmpRpcClient =
        AntigravityKmpRpcClient(
            host = host,
            sessionCookie = "SAPISID=test_sap; SID=test_sid",
            authUser = "0",
            resolvedInstanceUuid = host.instanceId,
            relayApiKey = relayKey,
            httpClientOverride = HttpClient(engine),
        ).also {
            it.clockMsProvider = virtualClock()
            it.heartbeatArbiter = heartbeatArbiter
            it.overrideReadRequestCoordinatorForTesting(
                ReadRequestCoordinator(
                    monotonicClockMs = virtualClock(),
                    dispatcher = testDispatcher(),
                    operationTraceProvider = { it.operationTrace },
                ),
            )
        }

    private fun TestScope.newSyncStore(): ConversationSyncStore =
        ConversationSyncStore(
            scope = backgroundScope,
            projectionStorage = InMemoryProjectionStorage(),
        ).apply {
            clockMsProvider = virtualClock()
            jitterRandomUnit = { 0.5 }
            activeStreamSilenceWatchdogMs = 0L
            idleStreamSilenceProbeMs = 0L
            streamFirstFrameTimeoutMs = 0L
        }

    private fun TestScope.newCoordinator(
        engine: MockEngine,
        debounceMs: Long = 300L,
    ): AntigravityCoreCoordinator =
        AntigravityCoreCoordinator(
            preferencesStore = InMemoryPreferencesStore(),
            projectionStorage = InMemoryProjectionStorage(),
            scope = backgroundScope,
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            enablePostConnectHydration = false,
            clientFactory = { host, csrf, cookie, authUser, resolvedUuid, apiKey, tlsConfig ->
                AntigravityKmpRpcClient(
                    host = host,
                    csrfToken = csrf,
                    sessionCookie = cookie,
                    authUser = authUser,
                    resolvedInstanceUuid = resolvedUuid,
                    relayApiKey = apiKey,
                    tlsConfig = tlsConfig,
                    httpClientOverride = HttpClient(engine),
                ).also { client ->
                    client.clockMsProvider = virtualClock()
                    client.overrideReadRequestCoordinatorForTesting(
                        ReadRequestCoordinator(
                            monotonicClockMs = virtualClock(),
                            dispatcher = testDispatcher(),
                            operationTraceProvider = { client.operationTrace },
                        ),
                    )
                }
            },
        ).apply {
            summaryStreamReconcileDebounceMsOverride = debounceMs
            conversationSyncStore.clockMsProvider = virtualClock()
            conversationSyncStore.jitterRandomUnit = { 0.5 }
            conversationSyncStore.activeStreamSilenceWatchdogMs = 0L
            conversationSyncStore.idleStreamSilenceProbeMs = 0L
            conversationSyncStore.streamFirstFrameTimeoutMs = 0L
        }

    // 1. A flapping peer (including eviction + re-add) does not disturb the primary.
    @Test
    fun flappingPeerDoesNotDisturbPrimary() = runTest {
        val listPayload =
            """[[["$hostAUuid",["$hostAName","2.42.0",true],1,[1740000000,0]],["$hostBUuid",["$hostBName","2.42.0",true],1,[1740000000,0]]],5]"""
        var opensA = 0
        var opensB = 0
        val openChannels = mutableListOf<ByteChannel>()
        val primaryErrors = mutableListOf<Throwable>()

        val engine = mockEngine { request ->
            val path = request.url.encodedPath
            val body = extractRequestBody(request.body)
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = listPayload,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/StreamProxyCommand") && body.contains(hostAUuid) -> {
                    val ch = ByteChannel(autoFlush = true)
                    ch.writeFully(boqFirstFrame(summaryRowJson("cas-a-1", "Alpha Task")))
                    opensA += 1
                    openChannels.add(ch)
                    respond(
                        content = ch,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
                path.endsWith("/StreamProxyCommand") && body.contains(hostBUuid) -> {
                    opensB += 1
                    respond(
                        content = "Service Unavailable",
                        status = HttpStatusCode.ServiceUnavailable,
                        headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                    )
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val hostA = relayHost(hostAUuid, hostAName)
        val client = newRelayClient(hostA, engine)
        val store = newSyncStore().apply {
            singleSubscriptionRebuildDelayMs = 20L
            summaryStreamRetryDelaysMs = longArrayOf(20L, 20L)
            summaryStreamBackoffScheduleMs = longArrayOf(50L)
            summaryStreamDegradedRetryDelayMs = 1_000L
        }
        try {
            store.startSummarySubscriptionStream(
                client = client,
                host = hostA,
                relayTargets = listOf(hostAUuid to hostAName, hostBUuid to hostBName),
                onStreamError = { err -> primaryErrors.add(err) },
            )
            runCurrent()
            assertTrue(store.state.value.isStreamHealthy)
            assertTrue(store.hasHealthySummaryStreamForTarget(hostAUuid))

            // Let peer B fail repeatedly across multiple backoff cycles.
            repeat(5) {
                advanceTimeBy(60L)
                runCurrent()
                assertTrue(store.hasHealthySummaryStreamForTarget(hostAUuid))
                assertTrue(store.state.value.isStreamHealthy)
                assertFalse(store.state.value.isUsingShortPollingFallback)
            }
            assertTrue(opensB >= 4, "Peer B should have retried repeatedly (opensB=$opensB)")
            assertEquals(1, opensA, "Primary A must not reopen while peer B flaps")

            // Membership churn around the flapping peer (evict B, then re-add B) must still leave A untouched.
            val opensBBeforeEvict = opensB
            assertFalse(
                store.startSummarySubscriptionStream(
                    client = client,
                    host = hostA,
                    relayTargets = listOf(hostAUuid to hostAName),
                    onStreamError = { err -> primaryErrors.add(err) },
                ),
            )
            advanceTimeBy(200L)
            runCurrent()
            assertEquals(opensBBeforeEvict, opensB, "Evicted flapping peer must stop retrying")
            assertEquals(1, opensA, "Evicting flapping peer must not reopen primary A")
            assertTrue(store.hasHealthySummaryStreamForTarget(hostAUuid))

            assertFalse(
                store.startSummarySubscriptionStream(
                    client = client,
                    host = hostA,
                    relayTargets = listOf(hostAUuid to hostAName, hostBUuid to hostBName),
                    onStreamError = { err -> primaryErrors.add(err) },
                ),
            )
            runCurrent()
            assertTrue(opensB > opensBBeforeEvict, "Re-added peer B must start attempting again")
            assertEquals(1, opensA, "Re-adding flapping peer must not reopen primary A")
            assertTrue(store.hasHealthySummaryStreamForTarget(hostAUuid))
            assertFalse(store.hasHealthySummaryStreamForTarget(hostBUuid))
            assertTrue(primaryErrors.isEmpty(), "Peer stream errors must not trigger primary onStreamError")
        } finally {
            store.stopSummarySubscriptionStream()
            openChannels.forEach { it.cancel(null) }
            client.close()
        }
    }

    // 2. A recovered peer is re-added without touching the primary.
    @Test
    fun recoveredPeerIsReAddedWithoutTouchingPrimary() = runTest {
        val listPayload =
            """[[["$hostAUuid",["$hostAName","2.42.0",true],1,[1740000000,0]],["$hostBUuid",["$hostBName","2.42.0",true],1,[1740000000,0]]],5]"""
        var opensA = 0
        var opensB = 0
        val openChannels = mutableListOf<ByteChannel>()

        val engine = mockEngine { request ->
            val path = request.url.encodedPath
            val body = extractRequestBody(request.body)
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = listPayload,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/StreamProxyCommand") -> {
                    val ch = ByteChannel(autoFlush = true)
                    when {
                        body.contains(hostAUuid) -> {
                            ch.writeFully(boqFirstFrame(summaryRowJson("cas-a-1", "Alpha")))
                            opensA += 1
                        }
                        body.contains(hostBUuid) -> {
                            ch.writeFully(boqFirstFrame(summaryRowJson("cas-b-1", "Beta")))
                            opensB += 1
                        }
                    }
                    openChannels.add(ch)
                    respond(
                        content = ch,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val hostA = relayHost(hostAUuid, hostAName)
        val client = newRelayClient(hostA, engine)
        val store = newSyncStore()
        try {
            assertFalse(
                store.startSummarySubscriptionStream(
                    client = client,
                    host = hostA,
                    relayTargets = listOf(hostAUuid to hostAName),
                ),
            )
            runCurrent()
            assertTrue(store.hasHealthySummaryStreamForTarget(hostAUuid))
            assertEquals(1, opensA)
            assertEquals(0, opensB)

            assertFalse(
                store.startSummarySubscriptionStream(
                    client = client,
                    host = hostA,
                    relayTargets = listOf(hostAUuid to hostAName, hostBUuid to hostBName),
                ),
                "Adding peer B must report that membership changed",
            )
            runCurrent()
            assertTrue(store.hasHealthySummaryStreamForTarget(hostBUuid))
            assertEquals(1, opensB, "Peer B must be opened once")
            assertEquals(1, opensA, "Primary A must not be reopened when peer B is added")
            assertTrue(store.hasHealthySummaryStreamForTarget(hostAUuid))

            assertTrue(
                store.startSummarySubscriptionStream(
                    client = client,
                    host = hostA,
                    relayTargets = listOf(hostAUuid to hostAName, hostBUuid to hostBName),
                ),
                "Reconciling with unchanged targets must return true",
            )
            runCurrent()
            assertEquals(1, opensA)
            assertEquals(1, opensB)
        } finally {
            store.stopSummarySubscriptionStream()
            openChannels.forEach { it.cancel(null) }
            client.close()
        }
    }

    // 3. Removing a target cancels only that target.
    @Test
    fun removingTargetCancelsOnlyThatTarget() = runTest {
        val listPayload =
            """[[["$hostAUuid",["$hostAName","2.42.0",true],1,[1740000000,0]],["$hostBUuid",["$hostBName","2.42.0",true],1,[1740000000,0]]],5]"""
        var opensA = 0
        var opensB = 0
        val channelA = CompletableDeferred<ByteChannel>()
        val channelB = CompletableDeferred<ByteChannel>()
        val openChannels = mutableListOf<ByteChannel>()

        val engine = mockEngine { request ->
            val path = request.url.encodedPath
            val body = extractRequestBody(request.body)
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = listPayload,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/StreamProxyCommand") -> {
                    val ch = ByteChannel(autoFlush = true)
                    when {
                        body.contains(hostAUuid) -> {
                            ch.writeFully(boqFirstFrame(summaryRowJson("cas-a-1", "Alpha 1")))
                            opensA += 1
                            channelA.complete(ch)
                        }
                        body.contains(hostBUuid) -> {
                            ch.writeFully(boqFirstFrame(summaryRowJson("cas-b-1", "Beta 1")))
                            opensB += 1
                            channelB.complete(ch)
                        }
                    }
                    openChannels.add(ch)
                    respond(
                        content = ch,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val hostA = relayHost(hostAUuid, hostAName)
        val client = newRelayClient(hostA, engine)
        val store = newSyncStore().apply {
            singleSubscriptionRebuildDelayMs = 20L
            summaryStreamRetryDelaysMs = longArrayOf(20L, 20L)
        }
        try {
            store.startSummarySubscriptionStream(
                client = client,
                host = hostA,
                relayTargets = listOf(hostAUuid to hostAName, hostBUuid to hostBName),
            )
            runCurrent()
            assertEquals(setOf(hostAUuid, hostBUuid), store.approvalPushHosts.value)
            assertTrue(store.hasHealthySummaryStreamForTarget(hostAUuid))
            assertTrue(store.hasHealthySummaryStreamForTarget(hostBUuid))

            assertFalse(
                store.startSummarySubscriptionStream(
                    client = client,
                    host = hostA,
                    relayTargets = listOf(hostAUuid to hostAName),
                ),
                "Removing target B must report membership changed",
            )
            assertFalse(store.hasHealthySummaryStreamForTarget(hostBUuid), "Removed target B must no longer be healthy")
            assertTrue(store.hasHealthySummaryStreamForTarget(hostAUuid), "Remaining target A must stay healthy")
            assertTrue(store.state.value.isStreamHealthy)
            assertEquals(setOf(hostAUuid), store.approvalPushHosts.value)

            // Cancelling B's channel must not trigger a reconnect since B's job is cancelled.
            channelB.await().cancel(RuntimeException("peer channel closed after removal"))
            channelA.await().writeFully(boqNextFrame(summaryRowJson("cas-a-2", "Alpha 2")))
            advanceTimeBy(200L)
            runCurrent()
            assertTrue(store.state.value.summaries.any { it.cascadeId == "cas-a-2" })
            assertEquals(1, opensA, "Target A must remain on its original stream")
            assertEquals(1, opensB, "Cancelled target B must not reconnect")
        } finally {
            store.stopSummarySubscriptionStream()
            openChannels.forEach { it.cancel(null) }
            client.close()
        }
    }

    // 4. Primary switch without teardown.
    @Test
    fun primarySwitchWithoutTeardownUpdatesHealthAndPrimaryCallbacks() = runTest {
        val listPayload =
            """[[["$hostAUuid",["$hostAName","2.42.0",true],1,[1740000000,0]],["$hostBUuid",["$hostBName","2.42.0",true],1,[1740000000,0]]],5]"""
        var opensA = 0
        var opensB = 0
        var failNextB = false
        val channelA = CompletableDeferred<ByteChannel>()
        val channelB = CompletableDeferred<ByteChannel>()
        val openChannels = mutableListOf<ByteChannel>()

        val engine = mockEngine { request ->
            val path = request.url.encodedPath
            val body = extractRequestBody(request.body)
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = listPayload,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/StreamProxyCommand") && body.contains(hostAUuid) -> {
                    val ch = ByteChannel(autoFlush = true)
                    ch.writeFully(boqFirstFrame(summaryRowJson("cas-a-1", "Alpha Initial")))
                    opensA += 1
                    openChannels.add(ch)
                    channelA.complete(ch)
                    respond(
                        content = ch,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
                path.endsWith("/StreamProxyCommand") && body.contains(hostBUuid) -> {
                    opensB += 1
                    if (failNextB) {
                        respond(
                            content = "Service Unavailable",
                            status = HttpStatusCode.ServiceUnavailable,
                            headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                        )
                    } else {
                        val ch = ByteChannel(autoFlush = true)
                        openChannels.add(ch)
                        channelB.complete(ch)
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

        val hostA = relayHost(hostAUuid, hostAName)
        val hostB = relayHost(hostBUuid, hostBName)
        val arbiter = SmartHeartbeatCoordinator()
        val client = newRelayClient(hostA, engine, heartbeatArbiter = arbiter)
        val store = newSyncStore().apply {
            singleSubscriptionRebuildDelayMs = 20L
            summaryStreamRetryDelaysMs = longArrayOf(20L, 20L)
        }

        var activityA = 0
        var activityB = 0
        val errorsA = mutableListOf<Throwable>()
        val errorsB = mutableListOf<Throwable>()

        try {
            store.startSummarySubscriptionStream(
                client = client,
                host = hostA,
                relayTargets = listOf(hostAUuid to hostAName, hostBUuid to hostBName),
                onStreamActivity = { activityA += 1 },
                onStreamError = { errorsA.add(it) },
            )
            runCurrent()
            assertTrue(store.state.value.isStreamHealthy)
            assertEquals(1, opensA)
            assertEquals(1, opensB)
            assertTrue(activityA >= 1)
            assertFalse(store.hasHealthySummaryStreamForTarget(hostBUuid))

            // Switch primary from A to B without tearing down either stream.
            val activityABeforeSwitch = activityA
            val reused = store.startSummarySubscriptionStream(
                client = client,
                host = hostB,
                relayTargets = listOf(hostBUuid to hostBName, hostAUuid to hostAName),
                onStreamActivity = { activityB += 1 },
                onStreamError = { errorsB.add(it) },
            )
            assertTrue(reused, "Switching primary within the same target set must reuse both streams")
            assertEquals(1, opensA)
            assertEquals(1, opensB)
            assertFalse(
                store.state.value.isStreamHealthy,
                "isStreamHealthy must immediately follow new primary B (no frame yet)",
            )
            assertTrue(store.hasHealthySummaryStreamForTarget(hostAUuid))

            // Frame on old primary A must not fire primary callbacks or flip isStreamHealthy.
            channelA.await().writeFully(boqNextFrame(summaryRowJson("cas-a-2", "Alpha After Switch")))
            runCurrent()
            assertTrue(store.state.value.summaries.any { it.cascadeId == "cas-a-2" })
            assertEquals(activityABeforeSwitch, activityA, "Old primary callback must not fire")
            assertEquals(0, activityB, "New primary callback must not fire for old primary A")
            assertFalse(store.state.value.isStreamHealthy)

            // Frame on new primary B must flip isStreamHealthy and fire the latest primary callback.
            channelB.await().writeFully(boqFirstFrame(summaryRowJson("cas-b-1", "Beta Live")))
            runCurrent()
            assertTrue(store.state.value.isStreamHealthy)
            assertTrue(store.hasHealthySummaryStreamForTarget(hostBUuid))
            assertTrue(activityB >= 1, "Primary-only onStreamActivity must fire for new primary B")
            assertEquals(activityABeforeSwitch, activityA)
            assertEquals(1, opensA)
            assertEquals(1, opensB)

            // Error on new primary B fires latest onStreamError without disturbing A.
            failNextB = true
            channelB.await().cancel(RuntimeException("b dropped"))
            advanceTimeBy(50L)
            runCurrent()
            assertTrue(errorsB.isNotEmpty(), "Primary-only onStreamError must fire for new primary B")
            assertTrue(errorsA.isEmpty(), "Old onStreamError must not fire after reconcile")
            assertFalse(store.state.value.isStreamHealthy)
            assertTrue(store.hasHealthySummaryStreamForTarget(hostAUuid))
            assertEquals(1, opensA)
        } finally {
            store.stopSummarySubscriptionStream()
            openChannels.forEach { it.cancel(null) }
            client.close()
        }
    }

    // 5. Focus host outranks other reachable hosts; selected host is always primary; list order preserved for peers.
    @Test
    fun desiredTargetsFocusHostOutranksOtherReachableHosts() {
        val instA = RelayInstanceInfo(uuid = hostAUuid, name = hostAName, version = "2.42.0", status = RelayInstanceStatus.CONNECTED)
        val instB = RelayInstanceInfo(uuid = hostBUuid, name = hostBName, version = "2.42.0", status = RelayInstanceStatus.CONNECTED)
        val instC = RelayInstanceInfo(uuid = hostCUuid, name = hostCName, version = "2.42.0", status = RelayInstanceStatus.CONNECTED)
        val instD = RelayInstanceInfo(uuid = hostDUuid, name = hostDName, version = "2.42.0", status = RelayInstanceStatus.CONNECTED)

        val result = desiredSummaryStreamTargets(
            selectedHostId = hostAUuid,
            focusHostId = hostCUuid,
            instances = listOf(instA, instB, instC),
            cap = 2,
        )
        assertEquals(listOf(hostAUuid to hostAName, hostCUuid to hostCName), result)

        // When focus == selected, no slot is wasted on a duplicate; other reachable peers follow list order.
        val sameFocus = desiredSummaryStreamTargets(
            selectedHostId = hostAUuid,
            focusHostId = hostAUuid,
            instances = listOf(instA, instD, instB),
            cap = 2,
        )
        assertEquals(listOf(hostAUuid to hostAName, hostDUuid to hostDName), sameFocus)

        // Selected unreachable + focus reachable -> [selected, focus] with selected as primary.
        val instAOffline = instA.copy(status = RelayInstanceStatus.DISCONNECTED)
        val offlineSelected = desiredSummaryStreamTargets(
            selectedHostId = hostAUuid,
            focusHostId = hostCUuid,
            instances = listOf(instAOffline, instB, instC),
            cap = 2,
        )
        assertEquals(listOf(hostAUuid to hostAName, hostCUuid to hostCName), offlineSelected)
    }

    // 6. Selected host is always first; unreachable focus host only fills a slot no reachable host wants.
    @Test
    fun desiredTargetsKeepsSelectedFirstAndUnreachableFocusOnlyInSpareSlot() {
        val instA = RelayInstanceInfo(uuid = hostAUuid, name = hostAName, version = "2.42.0", status = RelayInstanceStatus.CONNECTED)
        val instAOffline = instA.copy(status = RelayInstanceStatus.DISCONNECTED)
        val instBOffline = RelayInstanceInfo(uuid = hostBUuid, name = hostBName, version = "2.42.0", status = RelayInstanceStatus.DISCONNECTED)
        val instC = RelayInstanceInfo(uuid = hostCUuid, name = hostCName, version = "2.42.0", status = RelayInstanceStatus.CONNECTED)
        val instCOffline = instC.copy(status = RelayInstanceStatus.DISCONNECTED)
        val instD = RelayInstanceInfo(uuid = hostDUuid, name = hostDName, version = "2.42.0", status = RelayInstanceStatus.CONNECTED)

        // A and C reachable + B focus offline, cap 2 -> [A, C] (offline focus does not displace reachable peer C).
        val reachablePeerBeatsOfflineFocus = desiredSummaryStreamTargets(
            selectedHostId = hostAUuid,
            focusHostId = hostBUuid,
            instances = listOf(instA, instBOffline, instC),
            cap = 2,
        )
        assertEquals(listOf(hostAUuid to hostAName, hostCUuid to hostCName), reachablePeerBeatsOfflineFocus)

        // A reachable only + B focus offline, cap 2 -> [A, B] (offline focus takes unused slot; offline C excluded).
        val spareSlotForOfflineFocus = desiredSummaryStreamTargets(
            selectedHostId = hostAUuid,
            focusHostId = hostBUuid,
            instances = listOf(instA, instBOffline, instCOffline),
            cap = 2,
        )
        assertEquals(listOf(hostAUuid to hostAName, hostBUuid to hostBName), spareSlotForOfflineFocus)

        // Nothing reachable + focus != selected -> [selected, focus] with selected as primary; offline C excluded.
        val nothingReachable = desiredSummaryStreamTargets(
            selectedHostId = hostAUuid,
            focusHostId = hostBUuid,
            instances = listOf(instAOffline, instBOffline, instCOffline),
            cap = 2,
        )
        assertEquals(listOf(hostAUuid to hostAName, hostBUuid to hostBName), nothingReachable)

        // Selected unreachable + focus offline + C and D reachable -> [A, C] (selected primary, reachable C beats offline B).
        val offlineSelectedAndFocusWithReachablePeers = desiredSummaryStreamTargets(
            selectedHostId = hostAUuid,
            focusHostId = hostBUuid,
            instances = listOf(instAOffline, instBOffline, instC, instD),
            cap = 2,
        )
        assertEquals(listOf(hostAUuid to hostAName, hostCUuid to hostCName), offlineSelectedAndFocusWithReachablePeers)

        // With cap 4 on the same list, offline focus B still gets a slot after all reachable peers -> [A, C, D, B].
        val cap4 = desiredSummaryStreamTargets(
            selectedHostId = hostAUuid,
            focusHostId = hostBUuid,
            instances = listOf(instAOffline, instBOffline, instC, instD),
            cap = 4,
        )
        assertEquals(
            listOf(hostAUuid to hostAName, hostCUuid to hostCName, hostDUuid to hostDName, hostBUuid to hostBName),
            cap4,
        )

        // Unknown focus host (not in known relay instances) is ignored; unreachable non-selected/non-focus hosts never included.
        val withUnknownFocus = desiredSummaryStreamTargets(
            selectedHostId = hostAUuid,
            focusHostId = "99999999-xxxx-4444-8888-xxxxxxxxxxxx",
            instances = listOf(instA, instBOffline, instCOffline),
            cap = 2,
        )
        assertEquals(listOf(hostAUuid to hostAName), withUnknownFocus)

        // Empty instance list returns empty (caller uses existing host.instanceId fallback).
        assertEquals(
            emptyList(),
            desiredSummaryStreamTargets(selectedHostId = hostAUuid, focusHostId = hostBUuid, instances = emptyList()),
        )
    }

    // 7. Declarative trigger re-adds a recovered peer without disturbing the primary (100% virtual time).
    @Test
    fun declarativeTriggerReAddsRecoveredPeerWithoutTouchingPrimary() = runTest {
        var isPeerBOnline = false
        var opensA = 0
        var opensB = 0
        val openChannels = mutableListOf<ByteChannel>()

        val engine = mockEngine { request ->
            val path = request.url.encodedPath
            val body = extractRequestBody(request.body)
            val headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
            when {
                path.endsWith("/ListInstances") -> {
                    val statusB = if (isPeerBOnline) 1 else 2
                    respond(
                        content = """[[["$hostAUuid",["$hostAName","2.42.0",true],1,[1740000000,0]],["$hostBUuid",["$hostBName","2.42.0",true],$statusB,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headers,
                    )
                }
                path.endsWith("/ProxyCommand") -> respond(
                    content = proxyOk("""{"workspaceInfos":[],"trajectorySummaries":{}}"""),
                    status = HttpStatusCode.OK,
                    headers = headers,
                )
                path.endsWith("/StreamProxyCommand") -> {
                    val ch = ByteChannel(autoFlush = true)
                    when {
                        body.contains(hostAUuid) -> {
                            ch.writeFully(boqFirstFrame(summaryRowJson("cas-a-1", "Alpha")))
                            opensA += 1
                        }
                        body.contains(hostBUuid) -> {
                            ch.writeFully(boqFirstFrame(summaryRowJson("cas-b-1", "Beta")))
                            opensB += 1
                        }
                    }
                    openChannels.add(ch)
                    respond(content = ch, status = HttpStatusCode.OK, headers = headers)
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val coordinator = newCoordinator(engine, debounceMs = 300L)
        try {
            val handshake = coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostAUuid",
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                resolvedInstanceUuid = hostAUuid,
                hostName = hostAName,
                relayApiKey = relayKey,
                startSummaryStream = true,
            )
            runCurrent()
            assertTrue(handshake.isSelectedHostOnline)
            assertEquals(AgentsHostFilterScope.AllHosts, coordinator.connectionState.value.selectedHostScope)
            assertTrue(coordinator.conversationSyncStore.hasHealthySummaryStreamForTarget(hostAUuid))
            assertEquals(1, opensA)
            assertEquals(0, opensB)

            // Peer B becomes reachable via passive relay host refresh while primary A's stream stays active.
            // refreshAvailableRelayHosts skips startManagedSummaryStream because A's stream is already active.
            isPeerBOnline = true
            coordinator.refreshAvailableRelayHosts(verifyEndToEnd = false)
            runCurrent()
            // Collector has processed the emission and is deterministically parked in the 300ms virtual debounce.
            advanceTimeBy(299L)
            runCurrent()
            assertEquals(0, opensB, "Peer B must not be opened before the debounce window elapses")

            advanceTimeBy(1L)
            runCurrent()
            assertTrue(coordinator.conversationSyncStore.hasHealthySummaryStreamForTarget(hostBUuid))
            assertEquals(1, opensB, "Recovered peer B must be subscribed automatically once debounce fires")
            assertEquals(1, opensA, "Primary A's open count must stay unchanged")
            assertTrue(coordinator.conversationSyncStore.hasHealthySummaryStreamForTarget(hostAUuid))

            // Guard check: when the stream is deliberately stopped, topology changes after full virtual time never restart it.
            coordinator.stopSummaryStream()
            runCurrent()
            assertFalse(coordinator.hasActiveSummaryStream())
            coordinator.connectionStore.syncRelayInstances(
                instances = listOf(
                    RelayInstanceInfo(uuid = hostAUuid, name = hostAName, version = "2.42.0", status = RelayInstanceStatus.CONNECTED),
                    RelayInstanceInfo(uuid = hostBUuid, name = hostBName, version = "2.42.0", status = RelayInstanceStatus.DISCONNECTED),
                ),
            )
            advanceTimeBy(1_000L)
            runCurrent()
            coordinator.connectionStore.syncRelayInstances(
                instances = listOf(
                    RelayInstanceInfo(uuid = hostAUuid, name = hostAName, version = "2.42.0", status = RelayInstanceStatus.CONNECTED),
                    RelayInstanceInfo(uuid = hostBUuid, name = hostBName, version = "2.42.0", status = RelayInstanceStatus.CONNECTED),
                ),
            )
            advanceTimeBy(1_000L)
            runCurrent()
            assertFalse(
                coordinator.hasActiveSummaryStream(),
                "Declarative collector must not start summary streams when stopped",
            )
            assertEquals(1, opensA)
            assertEquals(1, opensB)
        } finally {
            coordinator.close()
            openChannels.forEach { it.cancel(null) }
        }
    }

    // Review item 1: Guard flip after a membership change still reconciles with the same reachable set.
    @Test
    fun guardFlipAfterMembershipChangeStillReconciles() = runTest {
        var isPeerBOnline = false
        var opensA = 0
        var opensB = 0
        val openChannels = mutableListOf<ByteChannel>()

        val engine = mockEngine { request ->
            val path = request.url.encodedPath
            val body = extractRequestBody(request.body)
            val headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
            when {
                path.endsWith("/ListInstances") -> {
                    val statusB = if (isPeerBOnline) 1 else 2
                    respond(
                        content = """[[["$hostAUuid",["$hostAName","2.42.0",true],1,[1740000000,0]],["$hostBUuid",["$hostBName","2.42.0",true],$statusB,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headers,
                    )
                }
                path.endsWith("/ProxyCommand") -> respond(
                    content = proxyOk("""{"workspaceInfos":[],"trajectorySummaries":{}}"""),
                    status = HttpStatusCode.OK,
                    headers = headers,
                )
                path.endsWith("/StreamProxyCommand") -> {
                    val ch = ByteChannel(autoFlush = true)
                    when {
                        body.contains(hostAUuid) -> {
                            ch.writeFully(boqFirstFrame(summaryRowJson("cas-a-1", "Alpha")))
                            opensA += 1
                        }
                        body.contains(hostBUuid) -> {
                            ch.writeFully(boqFirstFrame(summaryRowJson("cas-b-1", "Beta")))
                            opensB += 1
                        }
                    }
                    openChannels.add(ch)
                    respond(content = ch, status = HttpStatusCode.OK, headers = headers)
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val coordinator = newCoordinator(engine, debounceMs = 200L)
        try {
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostAUuid",
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                resolvedInstanceUuid = hostAUuid,
                hostName = hostAName,
                relayApiKey = relayKey,
                startSummaryStream = true,
            )
            runCurrent()
            assertTrue(coordinator.conversationSyncStore.hasHealthySummaryStreamForTarget(hostAUuid))
            assertEquals(1, opensA)
            assertEquals(0, opensB)

            // Guard turns false (networking suspended) while A's summary stream remains active.
            coordinator.connectionStore.onBackground()
            runCurrent()
            assertTrue(coordinator.connectionState.value.isNetworkingSuspended)

            // Peer B becomes reachable while the guard is false.
            isPeerBOnline = true
            val client = coordinator.connectionStore.activeClient()
            client?.invalidateReadMicroCache()
            val resolved = client?.resolveCloudRelayInstance(
                preferredIdentifier = hostAUuid,
                allowCrossHostFallback = false,
                listTimeoutMs = 5_000L,
            )
            coordinator.connectionStore.syncRelayInstances(instances = resolved?.allInstances.orEmpty())
            assertTrue(
                coordinator.connectionState.value.availableRelayInstances.any {
                    it.uuid == hostBUuid && it.status.isReachable
                },
                "Peer B must be marked reachable in connection state while guard is false",
            )
            advanceTimeBy(500L)
            runCurrent()
            assertEquals(0, opensB, "Collector must not subscribe B while guard is false")

            // Guard turns true again with the exact same reachable set {A, B}.
            coordinator.connectionStore.onForeground()
            assertEquals(
                setOf(hostAUuid, hostBUuid),
                coordinator.connectionState.value.availableRelayInstances
                    .filter { it.status.isReachable }
                    .map { it.uuid }
                    .toSet(),
            )
            advanceTimeBy(199L)
            runCurrent()
            assertEquals(0, opensB, "Collector must respect debounce after guard flip")

            advanceTimeBy(1L)
            runCurrent()
            assertTrue(coordinator.conversationSyncStore.hasHealthySummaryStreamForTarget(hostBUuid))
            assertEquals(1, opensB, "Guard flipping back to true must reconcile and subscribe B")
            assertEquals(1, opensA, "Primary A must remain untouched")
        } finally {
            coordinator.close()
            openChannels.forEach { it.cancel(null) }
        }
    }

    // Review item 3: reconcileOnly refuses atomically to revive a stopped stream; default mode starts it.
    @Test
    fun reconcileOnlyNeverRevivesStoppedStream() = runTest {
        val listPayload =
            """[[["$hostAUuid",["$hostAName","2.42.0",true],1,[1740000000,0]]],5]"""
        var opensA = 0
        val openChannels = mutableListOf<ByteChannel>()

        val engine = mockEngine { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = listPayload,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/StreamProxyCommand") -> {
                    val ch = ByteChannel(autoFlush = true)
                    ch.writeFully(boqFirstFrame(summaryRowJson("cas-a-1", "Alpha")))
                    opensA += 1
                    openChannels.add(ch)
                    respond(
                        content = ch,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val hostA = relayHost(hostAUuid, hostAName)
        val client = newRelayClient(hostA, engine)
        val store = newSyncStore()
        try {
            // Reconcile-only on an empty registry must add nothing.
            assertTrue(
                store.startSummarySubscriptionStream(
                    client = client,
                    host = hostA,
                    relayTargets = listOf(hostAUuid to hostAName),
                    reconcileOnly = true,
                ),
            )
            runCurrent()
            assertFalse(store.hasActiveSummaryStream())
            assertEquals(0, opensA)

            // Start normally, then stop.
            assertFalse(
                store.startSummarySubscriptionStream(
                    client = client,
                    host = hostA,
                    relayTargets = listOf(hostAUuid to hostAName),
                ),
            )
            runCurrent()
            assertTrue(store.hasHealthySummaryStreamForTarget(hostAUuid))
            assertEquals(1, opensA)

            store.stopSummarySubscriptionStream()
            runCurrent()
            assertFalse(store.hasActiveSummaryStream())

            // Reconcile-only after stop must refuse to revive any stream.
            assertTrue(
                store.startSummarySubscriptionStream(
                    client = client,
                    host = hostA,
                    relayTargets = listOf(hostAUuid to hostAName),
                    reconcileOnly = true,
                ),
            )
            runCurrent()
            assertFalse(store.hasActiveSummaryStream())
            assertEquals(1, opensA)

            // Default mode (reconcileOnly = false) starts the target normally.
            assertFalse(
                store.startSummarySubscriptionStream(
                    client = client,
                    host = hostA,
                    relayTargets = listOf(hostAUuid to hostAName),
                ),
            )
            runCurrent()
            assertTrue(store.hasActiveSummaryStream())
            assertTrue(store.hasHealthySummaryStreamForTarget(hostAUuid))
            assertEquals(2, opensA)
        } finally {
            store.stopSummarySubscriptionStream()
            openChannels.forEach { it.cancel(null) }
            client.close()
        }
    }

    // Review item 4: Evicting a target and stopping streams record disconnect in HostSyncHealthTracker.
    @Test
    fun evictedTargetIsRecordedAsNotStreaming() = runTest {
        val listPayload =
            """[[["$hostAUuid",["$hostAName","2.42.0",true],1,[1740000000,0]],["$hostBUuid",["$hostBName","2.42.0",true],1,[1740000000,0]]],5]"""
        val openChannels = mutableListOf<ByteChannel>()

        val engine = mockEngine { request ->
            val path = request.url.encodedPath
            val body = extractRequestBody(request.body)
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = listPayload,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/StreamProxyCommand") -> {
                    val ch = ByteChannel(autoFlush = true)
                    val cid = if (body.contains(hostAUuid)) "cas-a-1" else "cas-b-1"
                    ch.writeFully(boqFirstFrame(summaryRowJson(cid, "Row $cid")))
                    openChannels.add(ch)
                    respond(
                        content = ch,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val hostA = relayHost(hostAUuid, hostAName)
        val client = newRelayClient(hostA, engine)
        val tracker = HostSyncHealthTracker(clockMs = virtualClock())
        val store = newSyncStore().apply {
            hostSyncHealthTracker = tracker
        }
        try {
            store.startSummarySubscriptionStream(
                client = client,
                host = hostA,
                relayTargets = listOf(hostAUuid to hostAName, hostBUuid to hostBName),
            )
            runCurrent()
            assertTrue(tracker.snapshot(hostAUuid).streamHealthy, "Primary A must be marked streamHealthy")
            assertTrue(tracker.snapshot(hostBUuid).streamHealthy, "Peer B must be marked streamHealthy")

            // Evict B: tracker must record B disconnected while leaving A healthy.
            store.startSummarySubscriptionStream(
                client = client,
                host = hostA,
                relayTargets = listOf(hostAUuid to hostAName),
            )
            assertFalse(tracker.snapshot(hostBUuid).streamHealthy, "Evicted target B must be recorded as not streaming")
            assertTrue(tracker.snapshot(hostAUuid).streamHealthy, "Untouched target A must stay streamHealthy")

            // Stopping all streams must record A disconnected too.
            store.stopSummarySubscriptionStream()
            assertFalse(tracker.snapshot(hostAUuid).streamHealthy, "Stopped target A must be recorded as not streaming")
        } finally {
            store.stopSummarySubscriptionStream()
            openChannels.forEach { it.cancel(null) }
            client.close()
        }
    }

    // Review item 5: Primary switch without restart replays onShortPollingFallbackChanged edge-triggered.
    @Test
    fun primarySwitchReplaysFallbackState() = runTest {
        val listPayload =
            """[[["$hostAUuid",["$hostAName","2.42.0",true],1,[1740000000,0]],["$hostBUuid",["$hostBName","2.42.0",true],1,[1740000000,0]]],5]"""
        var opensA = 0
        var opensB = 0
        val openChannels = mutableListOf<ByteChannel>()

        val engine = mockEngine { request ->
            val path = request.url.encodedPath
            val body = extractRequestBody(request.body)
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = listPayload,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/StreamProxyCommand") && body.contains(hostAUuid) -> {
                    val ch = ByteChannel(autoFlush = true)
                    ch.writeFully(boqFirstFrame(summaryRowJson("cas-a-1", "Alpha")))
                    opensA += 1
                    openChannels.add(ch)
                    respond(
                        content = ch,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
                path.endsWith("/StreamProxyCommand") && body.contains(hostBUuid) -> {
                    opensB += 1
                    respond(
                        content = "Service Unavailable",
                        status = HttpStatusCode.ServiceUnavailable,
                        headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                    )
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val hostA = relayHost(hostAUuid, hostAName)
        val hostB = relayHost(hostBUuid, hostBName)
        val client = newRelayClient(hostA, engine)
        val store = newSyncStore().apply {
            singleSubscriptionRebuildDelayMs = 20L
            summaryStreamRetryDelaysMs = longArrayOf(20L, 20L)
            summaryStreamBackoffScheduleMs = longArrayOf(5_000L)
            summaryStreamDegradedRetryDelayMs = 5_000L
        }
        val initialFallbackEvents = mutableListOf<Boolean>()
        val replayedFallbackEvents = mutableListOf<Boolean>()

        try {
            store.startSummarySubscriptionStream(
                client = client,
                host = hostA,
                relayTargets = listOf(hostAUuid to hostAName, hostBUuid to hostBName),
                onShortPollingFallbackChanged = { initialFallbackEvents.add(it) },
            )
            // Drive peer B past STREAM_SHORT_POLL_DEGRADATION_THRESHOLD (3 errors) while A stays healthy.
            repeat(4) {
                advanceTimeBy(30L)
                runCurrent()
            }
            assertTrue(opensB >= 3, "Peer B should have entered degraded short-polling state")
            assertTrue(store.state.value.isStreamHealthy)
            assertFalse(store.state.value.isUsingShortPollingFallback)
            assertTrue(initialFallbackEvents.isEmpty(), "Non-primary peer degradation must not fire primary callback")

            // Switch primary from healthy A to already-degraded B without restart -> replays true once.
            assertTrue(
                store.startSummarySubscriptionStream(
                    client = client,
                    host = hostB,
                    relayTargets = listOf(hostBUuid to hostBName, hostAUuid to hostAName),
                    onShortPollingFallbackChanged = { replayedFallbackEvents.add(it) },
                ),
            )
            assertTrue(store.state.value.isUsingShortPollingFallback)
            assertEquals(listOf(true), replayedFallbackEvents)
            assertEquals(1, opensA)

            // Reconciling with B primary again must not double-fire.
            assertTrue(
                store.startSummarySubscriptionStream(
                    client = client,
                    host = hostB,
                    relayTargets = listOf(hostBUuid to hostBName, hostAUuid to hostAName),
                    onShortPollingFallbackChanged = { replayedFallbackEvents.add(it) },
                ),
            )
            assertEquals(listOf(true), replayedFallbackEvents)

            // Switch primary back to healthy A without restart -> replays false once.
            assertTrue(
                store.startSummarySubscriptionStream(
                    client = client,
                    host = hostA,
                    relayTargets = listOf(hostAUuid to hostAName, hostBUuid to hostBName),
                    onShortPollingFallbackChanged = { replayedFallbackEvents.add(it) },
                ),
            )
            assertFalse(store.state.value.isUsingShortPollingFallback)
            assertEquals(listOf(true, false), replayedFallbackEvents)

            // Repeating the same reconcile must not fire again.
            assertTrue(
                store.startSummarySubscriptionStream(
                    client = client,
                    host = hostA,
                    relayTargets = listOf(hostAUuid to hostAName, hostBUuid to hostBName),
                    onShortPollingFallbackChanged = { replayedFallbackEvents.add(it) },
                ),
            )
            assertEquals(listOf(true, false), replayedFallbackEvents)
            assertTrue(initialFallbackEvents.isEmpty(), "Superseded callback must never fire")
            assertEquals(1, opensA)
        } finally {
            store.stopSummarySubscriptionStream()
            openChannels.forEach { it.cancel(null) }
            client.close()
        }
    }

    // Review item 8: hasHealthySummaryStreamForTarget answers per host id for both direct and relay streams.
    @Test
    fun healthQueryAnswersByHostIdForDirectAndRelayStreams() = runTest {
        val openChannels = mutableListOf<ByteChannel>()

        // Part 1: Direct host stream
        val directEngine = mockEngine {
            val ch = ByteChannel(autoFlush = true)
            ch.writeFully(ConnectEnvelope.encode(summaryRowJson("cas-direct-1", "Direct Task").encodeToByteArray()))
            openChannels.add(ch)
            respond(ch, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/connect+json"))
        }
        val directHostA = RemoteHostInstance(
            instanceId = "direct-host-a",
            hostname = "Direct-A",
            channel = RemoteConnectionChannel.DIRECT_HOST,
            endpointUrl = "http://127.0.0.1:42100",
            isOnline = true,
        )
        val directClient = AntigravityKmpRpcClient(
            host = directHostA,
            csrfToken = "test-only",
            httpClientOverride = HttpClient(directEngine),
        ).also { it.clockMsProvider = virtualClock() }

        val directStore = newSyncStore()
        try {
            directStore.startSummarySubscriptionStream(directClient, directHostA)
            runCurrent()
            assertTrue(
                directStore.hasHealthySummaryStreamForTarget("direct-host-a"),
                "Direct host stream must report healthy for its own instance id",
            )
            assertFalse(
                directStore.hasHealthySummaryStreamForTarget("direct-host-other"),
                "Direct host stream must report false for a different host id",
            )
            assertTrue(directStore.hasHealthySummaryStreamForTarget(null))
            assertTrue(directStore.hasHealthySummaryStreamForTarget(""))

            directStore.stopSummarySubscriptionStream()
            assertFalse(directStore.hasHealthySummaryStreamForTarget("direct-host-a"))
            assertFalse(directStore.hasHealthySummaryStreamForTarget(null))
        } finally {
            directStore.stopSummarySubscriptionStream()
            directClient.close()
        }

        // Part 2: Relay stream (A healthy, B silent/unhealthy, C absent)
        val listPayload =
            """[[["$hostAUuid",["$hostAName","2.42.0",true],1,[1740000000,0]],["$hostBUuid",["$hostBName","2.42.0",true],1,[1740000000,0]]],5]"""
        val relayEngine = mockEngine { request ->
            val path = request.url.encodedPath
            val body = extractRequestBody(request.body)
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = listPayload,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/StreamProxyCommand") -> {
                    val ch = ByteChannel(autoFlush = true)
                    if (body.contains(hostAUuid)) {
                        ch.writeFully(boqFirstFrame(summaryRowJson("cas-a-1", "Alpha")))
                    }
                    openChannels.add(ch)
                    respond(
                        content = ch,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }
        val relayHostA = relayHost(hostAUuid, hostAName)
        val relayClient = newRelayClient(relayHostA, relayEngine)
        val relayStore = newSyncStore()
        try {
            relayStore.startSummarySubscriptionStream(
                client = relayClient,
                host = relayHostA,
                relayTargets = listOf(hostAUuid to hostAName, hostBUuid to hostBName),
            )
            runCurrent()
            assertTrue(relayStore.hasHealthySummaryStreamForTarget(hostAUuid))
            assertFalse(relayStore.hasHealthySummaryStreamForTarget(hostBUuid))
            assertFalse(relayStore.hasHealthySummaryStreamForTarget(hostCUuid))

            // Evicting A turns its health query false.
            relayStore.startSummarySubscriptionStream(
                client = relayClient,
                host = relayHostA,
                relayTargets = listOf(hostBUuid to hostBName),
            )
            assertFalse(relayStore.hasHealthySummaryStreamForTarget(hostAUuid))
            assertFalse(relayStore.hasHealthySummaryStreamForTarget(hostBUuid))
        } finally {
            relayStore.stopSummarySubscriptionStream()
            openChannels.forEach { it.cancel(null) }
            relayClient.close()
        }
    }

    // Client reference change restarts targets using the old client while leaving matching targets reused.
    @Test
    fun clientReferenceChangeRestartsOnlyThatTarget() = runTest {
        val listPayload =
            """[[["$hostAUuid",["$hostAName","2.42.0",true],1,[1740000000,0]],["$hostBUuid",["$hostBName","2.42.0",true],1,[1740000000,0]]],5]"""
        var opensAOnClient1 = 0
        var opensBOnClient1 = 0
        var opensAOnClient2 = 0
        var opensBOnClient2 = 0
        val openChannels = mutableListOf<ByteChannel>()
        val firstClientAChannel = CompletableDeferred<ByteChannel>()

        val engine1 = mockEngine { request ->
            val path = request.url.encodedPath
            val body = extractRequestBody(request.body)
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = listPayload,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/StreamProxyCommand") -> {
                    val ch = ByteChannel(autoFlush = true)
                    if (body.contains(hostAUuid)) {
                        opensAOnClient1 += 1
                        ch.writeFully(boqFirstFrame(summaryRowJson("cas-a-c1", "Alpha C1")))
                        if (opensAOnClient1 == 1) firstClientAChannel.complete(ch)
                    } else if (body.contains(hostBUuid)) {
                        opensBOnClient1 += 1
                        ch.writeFully(boqFirstFrame(summaryRowJson("cas-b-c1", "Beta C1")))
                    }
                    openChannels.add(ch)
                    respond(ch, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }
        val engine2 = mockEngine { request ->
            val path = request.url.encodedPath
            val body = extractRequestBody(request.body)
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = listPayload,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/StreamProxyCommand") -> {
                    val ch = ByteChannel(autoFlush = true)
                    if (body.contains(hostAUuid)) {
                        opensAOnClient2 += 1
                        ch.writeFully(boqFirstFrame(summaryRowJson("cas-a-c2", "Alpha C2")))
                    } else if (body.contains(hostBUuid)) {
                        opensBOnClient2 += 1
                        ch.writeFully(boqFirstFrame(summaryRowJson("cas-b-c2", "Beta C2")))
                    }
                    openChannels.add(ch)
                    respond(ch, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val hostA = relayHost(hostAUuid, hostAName)
        val client1 = newRelayClient(hostA, engine1)
        val client2 = newRelayClient(hostA, engine2)
        val store = newSyncStore()
        try {
            // Start A on client1, then reconcile [A] onto client2 -> A restarts on client2.
            assertFalse(
                store.startSummarySubscriptionStream(
                    client = client1,
                    host = hostA,
                    relayTargets = listOf(hostAUuid to hostAName),
                ),
            )
            runCurrent()
            assertEquals(1, opensAOnClient1)
            assertEquals(0, opensAOnClient2)

            assertFalse(
                store.startSummarySubscriptionStream(
                    client = client2,
                    host = hostA,
                    relayTargets = listOf(hostAUuid to hostAName),
                ),
                "Changing client reference for A must restart A on client2",
            )
            // Cancelling old client1's channel must not trigger a reconnect on client1.
            firstClientAChannel.await().cancel(RuntimeException("old client1 closed"))
            advanceTimeBy(100L)
            runCurrent()
            assertEquals(1, opensAOnClient1)
            assertEquals(1, opensAOnClient2)
            assertTrue(store.hasHealthySummaryStreamForTarget(hostAUuid))

            // Adding B on client2 reuses A on client2 and opens only B on client2.
            assertFalse(
                store.startSummarySubscriptionStream(
                    client = client2,
                    host = hostA,
                    relayTargets = listOf(hostAUuid to hostAName, hostBUuid to hostBName),
                ),
            )
            runCurrent()
            assertEquals(1, opensAOnClient2, "A already uses client2 and must be reused")
            assertEquals(1, opensBOnClient2)
            assertEquals(0, opensBOnClient1)

            // Reconciling [A, B] back with client1 restarts A and B onto client1 without reopening on client2.
            assertFalse(
                store.startSummarySubscriptionStream(
                    client = client1,
                    host = hostA,
                    relayTargets = listOf(hostAUuid to hostAName, hostBUuid to hostBName),
                ),
            )
            runCurrent()
            assertEquals(2, opensAOnClient1)
            assertEquals(1, opensBOnClient1)
            assertEquals(1, opensAOnClient2)
            assertEquals(1, opensBOnClient2)
        } finally {
            store.stopSummarySubscriptionStream()
            openChannels.forEach { it.cancel(null) }
            client1.close()
            client2.close()
        }
    }

    // Concurrent reconciles from multiple threads must start each target exactly once.
    @Test
    fun concurrentReconcilesStartEachTargetOnce() = runTest {
        val listPayload =
            """[[["$hostAUuid",["$hostAName","2.42.0",true],1,[1740000000,0]],["$hostBUuid",["$hostBName","2.42.0",true],1,[1740000000,0]]],5]"""
        val lock = Mutex()
        var opensA = 0
        var opensB = 0
        val openChannels = mutableListOf<ByteChannel>()

        val engine = mockEngine { request ->
            val path = request.url.encodedPath
            val body = extractRequestBody(request.body)
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = listPayload,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/StreamProxyCommand") -> {
                    val ch = ByteChannel(autoFlush = true)
                    when {
                        body.contains(hostAUuid) -> {
                            ch.writeFully(boqFirstFrame(summaryRowJson("cas-a-1", "Alpha")))
                            lock.withLock { opensA += 1 }
                        }
                        body.contains(hostBUuid) -> {
                            ch.writeFully(boqFirstFrame(summaryRowJson("cas-b-1", "Beta")))
                            lock.withLock { opensB += 1 }
                        }
                    }
                    lock.withLock { openChannels.add(ch) }
                    respond(ch, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val hostA = relayHost(hostAUuid, hostAName)
        val client = newRelayClient(hostA, engine)
        val store = newSyncStore()
        try {
            val gate = CompletableDeferred<Unit>()
            val jobs = List(16) {
                async(Dispatchers.Default) {
                    gate.await()
                    store.startSummarySubscriptionStream(
                        client = client,
                        host = hostA,
                        relayTargets = listOf(hostAUuid to hostAName, hostBUuid to hostBName),
                    )
                }
            }
            gate.complete(Unit)
            val results = jobs.awaitAll()
            runCurrent()

            assertEquals(1, results.count { !it }, "Exactly one concurrent reconcile must win and start the targets")
            assertEquals(15, results.count { it }, "All other concurrent reconciles must see reused targets")
            assertEquals(1, lock.withLock { opensA }, "Target A must be opened exactly once")
            assertEquals(1, lock.withLock { opensB }, "Target B must be opened exactly once")
            assertTrue(store.hasHealthySummaryStreamForTarget(hostAUuid))
            assertTrue(store.hasHealthySummaryStreamForTarget(hostBUuid))
        } finally {
            store.stopSummarySubscriptionStream()
            lock.withLock { openChannels.forEach { it.cancel(null) } }
            client.close()
        }
    }

    // 8. Late frames of a cancelled target are dropped while another target keeps applying frames.
    @Test
    fun lateFramesOfCancelledTargetAreDroppedWhileRemainingTargetKeepsDelivering() = runTest {
        val listPayload =
            """[[["$hostAUuid",["$hostAName","2.42.0",true],1,[1740000000,0]],["$hostBUuid",["$hostBName","2.42.0",true],1,[1740000000,0]]],5]"""
        var opensA = 0
        var opensB = 0
        val channelA = CompletableDeferred<ByteChannel>()
        val channelB = CompletableDeferred<ByteChannel>()
        val openChannels = mutableListOf<ByteChannel>()

        val engine = mockEngine { request ->
            val path = request.url.encodedPath
            val body = extractRequestBody(request.body)
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = listPayload,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/StreamProxyCommand") -> {
                    val ch = ByteChannel(autoFlush = true)
                    when {
                        body.contains(hostAUuid) -> {
                            ch.writeFully(boqFirstFrame(summaryRowJson("cas-a-initial", "Alpha Initial")))
                            opensA += 1
                            channelA.complete(ch)
                        }
                        body.contains(hostBUuid) -> {
                            ch.writeFully(boqFirstFrame(summaryRowJson("cas-b-initial", "Beta Initial")))
                            opensB += 1
                            channelB.complete(ch)
                        }
                    }
                    openChannels.add(ch)
                    respond(
                        content = ch,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val hostA = relayHost(hostAUuid, hostAName)
        val client = newRelayClient(hostA, engine)
        val store = newSyncStore()
        val lateFrameIntercepted = CompletableDeferred<Unit>()
        val cancelBOnNextFrame = MutableStateFlow(false)

        try {
            store.startSummarySubscriptionStream(
                client = client,
                host = hostA,
                relayTargets = listOf(hostAUuid to hostAName, hostBUuid to hostBName),
                onTargetStreamActivity = { uuid ->
                    if (uuid == hostBUuid && cancelBOnNextFrame.compareAndSet(expect = true, update = false)) {
                        // Reconcile away B mid-frame (before decode/apply runs) to simulate a late frame race.
                        store.startSummarySubscriptionStream(
                            client = client,
                            host = hostA,
                            relayTargets = listOf(hostAUuid to hostAName),
                        )
                        lateFrameIntercepted.complete(Unit)
                    }
                },
            )
            runCurrent()
            assertTrue(store.state.value.summaries.any { it.cascadeId == "cas-a-initial" })
            assertTrue(store.state.value.summaries.any { it.cascadeId == "cas-b-initial" })

            // Trigger B's late frame; our callback cancels B right before B applies it.
            cancelBOnNextFrame.value = true
            channelB.await().writeFully(boqNextFrame(summaryRowJson("cas-b-late", "Beta Late Should Drop")))
            runCurrent()
            assertTrue(lateFrameIntercepted.isCompleted)

            // Target A must continue applying frames on its untouched stream.
            channelA.await().writeFully(boqNextFrame(summaryRowJson("cas-a-after", "Alpha After B Cancelled")))
            runCurrent()
            assertTrue(store.state.value.summaries.any { it.cascadeId == "cas-a-after" })
            assertFalse(
                store.state.value.summaries.any { it.cascadeId == "cas-b-late" },
                "Late frame from cancelled target B must be dropped",
            )
            assertFalse(store.hasHealthySummaryStreamForTarget(hostBUuid))
            assertTrue(store.hasHealthySummaryStreamForTarget(hostAUuid))
            assertEquals(1, opensA, "Remaining target A must stay on its original stream")
            assertEquals(1, opensB)
        } finally {
            store.stopSummarySubscriptionStream()
            openChannels.forEach { it.cancel(null) }
            client.close()
        }
    }

    @Test
    fun forceRestartReopensDesiredTargetsAndStopInvalidatesLateFrames() = runTest {
        val listPayload =
            """[[["$hostAUuid",["$hostAName","2.42.0",true],1,[1740000000,0]]],5]"""
        var opensA = 0
        val channelsA = mutableListOf<ByteChannel>()
        val secondChannelReady = CompletableDeferred<ByteChannel>()

        val engine = mockEngine { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = listPayload,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/StreamProxyCommand") -> {
                    val ch = ByteChannel(autoFlush = true)
                    opensA += 1
                    channelsA.add(ch)
                    ch.writeFully(boqFirstFrame(summaryRowJson("cas-a-open-$opensA", "Open $opensA")))
                    if (opensA == 2) secondChannelReady.complete(ch)
                    respond(
                        content = ch,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val hostA = relayHost(hostAUuid, hostAName)
        val client = newRelayClient(hostA, engine)
        val store = newSyncStore()
        val stopOnNextFrame = MutableStateFlow(false)
        val stoppedMidFrame = CompletableDeferred<Unit>()

        try {
            store.startSummarySubscriptionStream(
                client = client,
                host = hostA,
                relayTargets = listOf(hostAUuid to hostAName),
            )
            runCurrent()
            assertTrue(store.state.value.summaries.any { it.cascadeId == "cas-a-open-1" })

            assertFalse(
                store.startSummarySubscriptionStream(
                    client = client,
                    host = hostA,
                    relayTargets = listOf(hostAUuid to hostAName),
                    onTargetStreamActivity = {
                        if (stopOnNextFrame.compareAndSet(expect = true, update = false)) {
                            store.stopSummarySubscriptionStream()
                            stoppedMidFrame.complete(Unit)
                        }
                    },
                    forceRestart = true,
                ),
                "forceRestart=true must restart desired targets",
            )
            runCurrent()
            assertTrue(store.state.value.summaries.any { it.cascadeId == "cas-a-open-2" })
            assertEquals(2, opensA)

            // stopSummarySubscriptionStream() must drop late frames from the active target too.
            stopOnNextFrame.value = true
            secondChannelReady.await().writeFully(boqNextFrame(summaryRowJson("cas-a-after-stop", "Should Drop")))
            runCurrent()
            assertTrue(stoppedMidFrame.isCompleted)
            assertFalse(store.hasActiveSummaryStream())
            assertFalse(store.state.value.isStreamHealthy)
            assertFalse(
                store.state.value.summaries.any { it.cascadeId == "cas-a-after-stop" },
                "Late frame after stopSummarySubscriptionStream must be dropped",
            )
        } finally {
            store.stopSummarySubscriptionStream()
            channelsA.forEach { it.cancel(null) }
            client.close()
        }
    }

    @Test
    fun directHostSingleTargetReusesSameHostAndSwitchesToDifferentHost() = runTest {
        var opens = 0
        val openChannels = mutableListOf<ByteChannel>()
        val engine = mockEngine {
            val ch = ByteChannel(autoFlush = true)
            ch.writeFully(ConnectEnvelope.encode(summaryRowJson("cas-direct-1", "Direct Task").encodeToByteArray()))
            opens += 1
            openChannels.add(ch)
            respond(ch, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/connect+json"))
        }
        val directA = RemoteHostInstance(
            instanceId = "direct-a",
            hostname = "Direct-A",
            channel = RemoteConnectionChannel.DIRECT_HOST,
            endpointUrl = "http://127.0.0.1:42100",
            isOnline = true,
        )
        val directB = RemoteHostInstance(
            instanceId = "direct-b",
            hostname = "Direct-B",
            channel = RemoteConnectionChannel.DIRECT_HOST,
            endpointUrl = "http://127.0.0.1:42101",
            isOnline = true,
        )
        val client = AntigravityKmpRpcClient(
            host = directA,
            csrfToken = "test-only",
            httpClientOverride = HttpClient(engine),
        ).also { it.clockMsProvider = virtualClock() }
        val store = newSyncStore()
        try {
            assertFalse(store.startSummarySubscriptionStream(client, directA))
            runCurrent()
            assertTrue(store.state.value.isStreamHealthy)
            assertTrue(store.hasHealthySummaryStreamForTarget("direct-a"))
            assertEquals(1, opens)

            assertTrue(store.startSummarySubscriptionStream(client, directA), "Same direct host must be reused")
            runCurrent()
            assertEquals(1, opens)

            assertFalse(store.startSummarySubscriptionStream(client, directB), "Different direct host must switch")
            runCurrent()
            assertEquals(2, opens)
            assertFalse(store.hasHealthySummaryStreamForTarget("direct-a"))
            assertTrue(store.hasHealthySummaryStreamForTarget("direct-b"))
        } finally {
            store.stopSummarySubscriptionStream()
            openChannels.forEach { it.cancel(null) }
            client.close()
        }
    }

    @Test
    fun declarativeTriggerPromotesFocusHostWhenOpeningConversationOnThirdHost() = runTest {
        var opensA = 0
        var opensB = 0
        var opensC = 0
        val openChannels = mutableListOf<ByteChannel>()
        val listPayload =
            """[[["$hostAUuid",["$hostAName","2.42.0",true],1,[1740000000,0]],["$hostBUuid",["$hostBName","2.42.0",true],1,[1740000000,0]],["$hostCUuid",["$hostCName","2.42.0",true],1,[1740000000,0]]],5]"""

        val engine = mockEngine { request ->
            val path = request.url.encodedPath
            val body = extractRequestBody(request.body)
            val headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
            when {
                path.endsWith("/ListInstances") -> respond(listPayload, HttpStatusCode.OK, headers)
                path.endsWith("/ProxyCommand") -> respond(
                    content = proxyOk("""{"workspaceInfos":[],"trajectorySummaries":{}}"""),
                    status = HttpStatusCode.OK,
                    headers = headers,
                )
                path.endsWith("/StreamProxyCommand") -> {
                    val ch = ByteChannel(autoFlush = true)
                    when {
                        body.contains(hostAUuid) -> {
                            ch.writeFully(boqFirstFrame(summaryRowJson("cas-a-1", "Alpha")))
                            opensA += 1
                        }
                        body.contains(hostBUuid) -> {
                            ch.writeFully(boqFirstFrame(summaryRowJson("cas-b-1", "Beta")))
                            opensB += 1
                        }
                        body.contains(hostCUuid) -> {
                            ch.writeFully(boqFirstFrame(summaryRowJson("cas-c-1", "Gamma")))
                            opensC += 1
                        }
                    }
                    openChannels.add(ch)
                    respond(ch, HttpStatusCode.OK, headers)
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val coordinator = newCoordinator(engine, debounceMs = 250L)
        try {
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostAUuid",
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                resolvedInstanceUuid = hostAUuid,
                hostName = hostAName,
                relayApiKey = relayKey,
                startSummaryStream = true,
            )
            runCurrent()
            assertTrue(coordinator.conversationSyncStore.hasHealthySummaryStreamForTarget(hostAUuid))
            assertTrue(coordinator.conversationSyncStore.hasHealthySummaryStreamForTarget(hostBUuid))
            assertEquals(1, opensA)
            assertEquals(1, opensB)
            assertEquals(0, opensC)

            // Seed a conversation owned by host C and open it on screen.
            coordinator.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = "cas-c-focus",
                    title = "Gamma Focus Chat",
                    workspaceUri = "file:///Users/dev/gamma",
                    status = CortexStepStatus.DONE,
                    stepCount = 3,
                    originInstanceUuid = hostCUuid,
                    originHostName = hostCName,
                ),
            )
            coordinator.chatStore.setActiveCascade("cas-c-focus")
            advanceTimeBy(249L)
            runCurrent()
            assertEquals(0, opensC, "Focus host C must not subscribe before debounce elapses")

            advanceTimeBy(1L)
            runCurrent()
            assertTrue(coordinator.conversationSyncStore.hasHealthySummaryStreamForTarget(hostCUuid))
            assertEquals(1, opensC, "Focus host C must be subscribed")
            assertEquals(1, opensA, "Primary host A must remain untouched")
            assertFalse(
                coordinator.conversationSyncStore.hasHealthySummaryStreamForTarget(hostBUuid),
                "Evicted peer B must no longer be subscribed",
            )
            assertFalse(
                coordinator.hostSyncHealthTracker.snapshot(hostBUuid).streamHealthy,
                "Evicted peer B must be marked not streaming in hostSyncHealthTracker",
            )
        } finally {
            coordinator.close()
            openChannels.forEach { it.cancel(null) }
        }
    }

    // F1: Stopping/cancelling during frame apply never leaves isStreamHealthy=true; non-registry applyStreamEvent stays healthy.
    @Test
    fun stopDuringFrameApplyConvergesStreamHealthyFalseWhileDirectApplyMarksHealthy() = runTest {
        val listPayload =
            """[[["$hostAUuid",["$hostAName","2.42.0",true],1,[1740000000,0]],["$hostBUuid",["$hostBName","2.42.0",true],1,[1740000000,0]]],5]"""
        val channelA = CompletableDeferred<ByteChannel>()
        val channelB = CompletableDeferred<ByteChannel>()
        val openChannels = mutableListOf<ByteChannel>()

        val engine = mockEngine { request ->
            val path = request.url.encodedPath
            val body = extractRequestBody(request.body)
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = listPayload,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/StreamProxyCommand") -> {
                    val ch = ByteChannel(autoFlush = true)
                    if (body.contains(hostAUuid)) {
                        channelA.complete(ch)
                    } else if (body.contains(hostBUuid)) {
                        ch.writeFully(boqFirstFrame(summaryRowJson("cas-b-1", "Beta Row")))
                        channelB.complete(ch)
                    }
                    openChannels.add(ch)
                    respond(ch, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val hostA = relayHost(hostAUuid, hostAName)
        val client = newRelayClient(hostA, engine)
        lateinit var store: ConversationSyncStore
        var observedHealthyDuringSecondaryTransition: Boolean? = null
        var stopOnNextTransition = false
        store = ConversationSyncStore(
            scope = backgroundScope,
            projectionStorage = InMemoryProjectionStorage(),
            onSummaryTransitions = { transitions, _ ->
                if (transitions.any { it.updated.cascadeId == "cas-b-1" }) {
                    observedHealthyDuringSecondaryTransition = store.state.value.isStreamHealthy
                }
                if (stopOnNextTransition) {
                    stopOnNextTransition = false
                    store.stopSummarySubscriptionStream()
                }
            },
        ).apply {
            clockMsProvider = virtualClock()
            jitterRandomUnit = { 0.5 }
            activeStreamSilenceWatchdogMs = 0L
            idleStreamSilenceProbeMs = 0L
            streamFirstFrameTimeoutMs = 0L
        }

        try {
            // Secondary B delivers a frame while primary A is still silent -> isStreamHealthy must never flip true.
            store.startSummarySubscriptionStream(
                client = client,
                host = hostA,
                relayTargets = listOf(hostAUuid to hostAName, hostBUuid to hostBName),
            )
            runCurrent()
            assertEquals(false, observedHealthyDuringSecondaryTransition)
            assertFalse(store.state.value.isStreamHealthy)

            // Primary A delivers a frame and stopSummarySubscriptionStream runs during apply -> must converge to false.
            stopOnNextTransition = true
            channelA.await().writeFully(boqFirstFrame(summaryRowJson("cas-a-1", "Alpha Stop Mid-Apply")))
            runCurrent()
            assertFalse(store.hasActiveSummaryStream())
            assertFalse(
                store.state.value.isStreamHealthy,
                "isStreamHealthy must converge to false when stopped during applyStreamEventInternal",
            )

            // Direct non-registry applyStreamEvent path keeps marking isStreamHealthy = true.
            val directEvent = JsonStepAndSummaryDecoder.JetboxDecodedEvent(
                summaries = listOf(
                    CascadeSummary(
                        cascadeId = "cas-direct-apply",
                        title = "Direct Apply",
                        workspaceUri = "file:///Users/dev/direct",
                        status = CortexStepStatus.DONE,
                        stepCount = 1,
                    ),
                ),
            )
            store.applyStreamEvent(directEvent)
            assertTrue(store.state.value.isStreamHealthy)
        } finally {
            store.stopSummarySubscriptionStream()
            openChannels.forEach { it.cancel(null) }
            client.close()
        }
    }

    // F3: Unexpected throwable in loop body AND in error handler logs diagnostics, respects backoff, and keeps running without disturbing peer.
    @Test
    fun unexpectedThrowableInTargetLoopContinuesAfterBackoffWithoutDisturbingPeer() = runTest {
        val listPayload =
            """[[["$hostAUuid",["$hostAName","2.42.0",true],1,[1740000000,0]],["$hostBUuid",["$hostBName","2.42.0",true],1,[1740000000,0]]],5]"""
        var opensA = 0
        var opensB = 0
        val openChannels = mutableListOf<ByteChannel>()

        val engine = mockEngine { request ->
            val path = request.url.encodedPath
            val body = extractRequestBody(request.body)
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = listPayload,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/StreamProxyCommand") -> {
                    val ch = ByteChannel(autoFlush = true)
                    when {
                        body.contains(hostAUuid) -> {
                            opensA += 1
                            ch.writeFully(boqFirstFrame(summaryRowJson("cas-a-$opensA", "Alpha $opensA")))
                        }
                        body.contains(hostBUuid) -> {
                            opensB += 1
                            ch.writeFully(boqFirstFrame(summaryRowJson("cas-b-$opensB", "Beta $opensB")))
                        }
                    }
                    openChannels.add(ch)
                    respond(ch, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val hostA = relayHost(hostAUuid, hostAName)
        val client = newRelayClient(hostA, engine)
        val recordedDiagnostics = mutableListOf<Pair<String, String>>()
        val store = newSyncStore().apply {
            singleSubscriptionRebuildDelayMs = 200L
            summaryStreamRetryDelaysMs = longArrayOf(200L, 500L)
            onDiagnosticEvent = { code, detail -> recordedDiagnostics.add(code to detail) }
        }
        var throwInActivity = true
        var throwInErrorCallback = true

        try {
            store.startSummarySubscriptionStream(
                client = client,
                host = hostA,
                relayTargets = listOf(hostAUuid to hostAName, hostBUuid to hostBName),
                onStreamActivity = {
                    if (throwInActivity) {
                        throwInActivity = false
                        throw IllegalStateException("unexpected loop boom")
                    }
                },
                onStreamError = {
                    if (throwInErrorCallback) {
                        throwInErrorCallback = false
                        throw IllegalStateException("error handler boom")
                    }
                },
            )
            runCurrent()
            // Attempt 1 threw in onStreamActivity AND in onStreamError; A must stay alive waiting for backoff,
            // with zero hot-loop retries and peer B completely untouched.
            assertEquals(1, opensA)
            assertEquals(1, opensB)
            assertTrue(store.hasHealthySummaryStreamForTarget(hostBUuid))
            assertTrue(
                recordedDiagnostics.any { it.first == "summary-stream-unexpected-error" },
                "Unexpected loop throwable must be recorded as a diagnostic",
            )
            assertTrue(
                recordedDiagnostics.any { it.first == "summary-stream-error-callback-error" },
                "Throwing error callback must be recorded as a diagnostic",
            )

            // No hot loop before ladder delay elapses.
            advanceTimeBy(199L)
            runCurrent()
            assertEquals(1, opensA, "Target A must wait the full ladder delay before retrying")
            assertEquals(1, opensB)

            // After ladder delay, target A retries and resumes healthy streaming while peer B stays untouched.
            advanceTimeBy(1L)
            runCurrent()
            assertEquals(2, opensA, "Target A must keep running and reopen after backoff")
            assertEquals(1, opensB, "Peer B must remain untouched throughout")
            assertTrue(store.hasHealthySummaryStreamForTarget(hostAUuid))
            assertTrue(store.hasHealthySummaryStreamForTarget(hostBUuid))
            assertTrue(store.state.value.isStreamHealthy)
            assertTrue(store.state.value.summaries.any { it.cascadeId == "cas-a-2" })
        } finally {
            store.stopSummarySubscriptionStream()
            openChannels.forEach { it.cancel(null) }
            client.close()
        }
    }

    // F3: ensureSummaryStreamRunning starts the primary when only a secondary is alive.
    @Test
    fun ensureSummaryStreamRunningStartsPrimaryWhenOnlySecondaryAlive() = runTest {
        var opensA = 0
        var opensB = 0
        val openChannels = mutableListOf<ByteChannel>()
        val listPayload =
            """[[["$hostAUuid",["$hostAName","2.42.0",true],1,[1740000000,0]],["$hostBUuid",["$hostBName","2.42.0",true],1,[1740000000,0]]],5]"""

        val engine = mockEngine { request ->
            val path = request.url.encodedPath
            val body = extractRequestBody(request.body)
            val headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
            when {
                path.endsWith("/ListInstances") -> respond(listPayload, HttpStatusCode.OK, headers)
                path.endsWith("/ProxyCommand") -> respond(
                    content = proxyOk("""{"workspaceInfos":[],"trajectorySummaries":{}}"""),
                    status = HttpStatusCode.OK,
                    headers = headers,
                )
                path.endsWith("/StreamProxyCommand") -> {
                    val ch = ByteChannel(autoFlush = true)
                    when {
                        body.contains(hostAUuid) -> {
                            opensA += 1
                            ch.writeFully(boqFirstFrame(summaryRowJson("cas-a-1", "Alpha")))
                        }
                        body.contains(hostBUuid) -> {
                            opensB += 1
                            ch.writeFully(boqFirstFrame(summaryRowJson("cas-b-1", "Beta")))
                        }
                    }
                    openChannels.add(ch)
                    respond(ch, HttpStatusCode.OK, headers)
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val coordinator = newCoordinator(engine, debounceMs = 300L)
        try {
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostAUuid",
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                resolvedInstanceUuid = hostAUuid,
                hostName = hostAName,
                relayApiKey = relayKey,
                startSummaryStream = false,
            )
            runCurrent()
            val client = coordinator.connectionStore.activeClient()
            val host = coordinator.connectionState.value.activeHost
            assertTrue(client != null && host != null)

            // Start ONLY secondary B: hasActiveSummaryStream() is true, but primary A has no live entry.
            coordinator.conversationSyncStore.startSummarySubscriptionStream(
                client = client,
                host = host,
                relayTargets = listOf(hostBUuid to hostBName),
            )
            runCurrent()
            assertTrue(coordinator.hasActiveSummaryStream())
            assertTrue(coordinator.conversationSyncStore.hasHealthySummaryStreamForTarget(hostBUuid))
            assertEquals(0, opensA)
            assertEquals(1, opensB)

            // ensureSummaryStreamRunning must NOT return early when only secondary B is alive; it must start A.
            assertTrue(coordinator.ensureSummaryStreamRunning())
            runCurrent()
            assertEquals(1, opensA, "ensureSummaryStreamRunning must start the missing primary A")
            assertEquals(1, opensB, "Existing secondary B must be kept without teardown")
            assertTrue(coordinator.conversationSyncStore.hasHealthySummaryStreamForTarget(hostAUuid))
            assertTrue(coordinator.conversationSyncStore.hasHealthySummaryStreamForTarget(hostBUuid))
        } finally {
            coordinator.close()
            openChannels.forEach { it.cancel(null) }
        }
    }

    // F4: Throwing onShortPollingFallbackChanged during primary-switch replay still starts new jobs and logs a diagnostic.
    @Test
    fun throwingFallbackReplayCallbackStillStartsNewJobsAndRecordsDiagnostic() = runTest {
        val listPayload =
            """[[["$hostAUuid",["$hostAName","2.42.0",true],1,[1740000000,0]],["$hostBUuid",["$hostBName","2.42.0",true],1,[1740000000,0]],["$hostCUuid",["$hostCName","2.42.0",true],1,[1740000000,0]]],5]"""
        var opensA = 0
        var opensB = 0
        var opensC = 0
        val openChannels = mutableListOf<ByteChannel>()

        val engine = mockEngine { request ->
            val path = request.url.encodedPath
            val body = extractRequestBody(request.body)
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = listPayload,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/StreamProxyCommand") && body.contains(hostAUuid) -> {
                    val ch = ByteChannel(autoFlush = true)
                    ch.writeFully(boqFirstFrame(summaryRowJson("cas-a-1", "Alpha")))
                    opensA += 1
                    openChannels.add(ch)
                    respond(ch, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                }
                path.endsWith("/StreamProxyCommand") && body.contains(hostBUuid) -> {
                    opensB += 1
                    respond(
                        content = "Service Unavailable",
                        status = HttpStatusCode.ServiceUnavailable,
                        headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                    )
                }
                path.endsWith("/StreamProxyCommand") && body.contains(hostCUuid) -> {
                    val ch = ByteChannel(autoFlush = true)
                    ch.writeFully(boqFirstFrame(summaryRowJson("cas-c-1", "Gamma")))
                    opensC += 1
                    openChannels.add(ch)
                    respond(ch, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val hostA = relayHost(hostAUuid, hostAName)
        val hostB = relayHost(hostBUuid, hostBName)
        val client = newRelayClient(hostA, engine)
        val diagnostics = mutableListOf<Pair<String, String>>()
        val store = newSyncStore().apply {
            singleSubscriptionRebuildDelayMs = 20L
            summaryStreamRetryDelaysMs = longArrayOf(20L, 20L)
            summaryStreamBackoffScheduleMs = longArrayOf(5_000L)
            summaryStreamDegradedRetryDelayMs = 5_000L
            onDiagnosticEvent = { code, detail -> diagnostics.add(code to detail) }
        }

        try {
            store.startSummarySubscriptionStream(
                client = client,
                host = hostA,
                relayTargets = listOf(hostAUuid to hostAName, hostBUuid to hostBName),
            )
            repeat(4) {
                advanceTimeBy(30L)
                runCurrent()
            }
            assertTrue(opensB >= 3, "Peer B must be in degraded state")
            assertEquals(1, opensA)

            // Switch primary to degraded B while adding new target C, with a throwing replay callback.
            val reused = store.startSummarySubscriptionStream(
                client = client,
                host = hostB,
                relayTargets = listOf(hostBUuid to hostBName, hostCUuid to hostCName),
                onShortPollingFallbackChanged = { throw IllegalStateException("replay callback boom") },
            )
            assertFalse(reused)
            runCurrent()
            assertEquals(1, opensC, "New target C must be started even when replay callback throws")
            assertTrue(store.hasHealthySummaryStreamForTarget(hostCUuid))
            assertTrue(store.state.value.isUsingShortPollingFallback)
            assertTrue(
                diagnostics.any { it.first == "summary-stream-fallback-replay-error" },
                "Throwing replay callback must be recorded as a diagnostic",
            )
        } finally {
            store.stopSummarySubscriptionStream()
            openChannels.forEach { it.cancel(null) }
            client.close()
        }
    }

    // F6: reconcileOnly keeps a live entry's own client reference and uses the passed client only for newly added targets.
    @Test
    fun reconcileOnlyKeepsLiveEntryClientAndUsesPassedClientOnlyForNewTargets() = runTest {
        val listPayload =
            """[[["$hostAUuid",["$hostAName","2.42.0",true],1,[1740000000,0]],["$hostBUuid",["$hostBName","2.42.0",true],1,[1740000000,0]]],5]"""
        var opensAOnC1 = 0
        var opensBOnC1 = 0
        var opensAOnC2 = 0
        var opensBOnC2 = 0
        val openChannels = mutableListOf<ByteChannel>()

        val engine1 = mockEngine { request ->
            val path = request.url.encodedPath
            val body = extractRequestBody(request.body)
            when {
                path.endsWith("/ListInstances") -> respond(listPayload, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                path.endsWith("/StreamProxyCommand") -> {
                    val ch = ByteChannel(autoFlush = true)
                    if (body.contains(hostAUuid)) {
                        opensAOnC1 += 1
                        ch.writeFully(boqFirstFrame(summaryRowJson("cas-a-c1", "Alpha C1")))
                    } else if (body.contains(hostBUuid)) {
                        opensBOnC1 += 1
                        ch.writeFully(boqFirstFrame(summaryRowJson("cas-b-c1", "Beta C1")))
                    }
                    openChannels.add(ch)
                    respond(ch, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }
        val engine2 = mockEngine { request ->
            val path = request.url.encodedPath
            val body = extractRequestBody(request.body)
            when {
                path.endsWith("/ListInstances") -> respond(listPayload, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                path.endsWith("/StreamProxyCommand") -> {
                    val ch = ByteChannel(autoFlush = true)
                    if (body.contains(hostAUuid)) {
                        opensAOnC2 += 1
                        ch.writeFully(boqFirstFrame(summaryRowJson("cas-a-c2", "Alpha C2")))
                    } else if (body.contains(hostBUuid)) {
                        opensBOnC2 += 1
                        ch.writeFully(boqFirstFrame(summaryRowJson("cas-b-c2", "Beta C2")))
                    }
                    openChannels.add(ch)
                    respond(ch, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val hostA = relayHost(hostAUuid, hostAName)
        val client1 = newRelayClient(hostA, engine1)
        val client2 = newRelayClient(hostA, engine2)
        val store = newSyncStore()
        try {
            // Live entry A starts on client2.
            assertFalse(
                store.startSummarySubscriptionStream(
                    client = client2,
                    host = hostA,
                    relayTargets = listOf(hostAUuid to hostAName),
                ),
            )
            runCurrent()
            assertEquals(1, opensAOnC2)
            assertEquals(0, opensAOnC1)

            // reconcileOnly with stale client1 must keep live A on client2 and open only new B on client1.
            assertFalse(
                store.startSummarySubscriptionStream(
                    client = client1,
                    host = hostA,
                    relayTargets = listOf(hostAUuid to hostAName, hostBUuid to hostBName),
                    reconcileOnly = true,
                ),
            )
            runCurrent()
            assertEquals(1, opensAOnC2, "Live entry A must keep its client2 stream on reconcileOnly")
            assertEquals(0, opensAOnC1, "reconcileOnly must not replace live A onto client1")
            assertEquals(1, opensBOnC1, "Newly added B must open on the passed client1")
            assertEquals(0, opensBOnC2)

            // Repeating reconcileOnly with client1 reuses both entries without teardown.
            assertTrue(
                store.startSummarySubscriptionStream(
                    client = client1,
                    host = hostA,
                    relayTargets = listOf(hostAUuid to hostAName, hostBUuid to hostBName),
                    reconcileOnly = true,
                ),
            )
            runCurrent()
            assertEquals(0, opensAOnC1)
            assertEquals(1, opensAOnC2)
            assertEquals(1, opensBOnC1)

            // Non-reconcile call with client1 replaces A onto client1 while reusing B already on client1.
            assertFalse(
                store.startSummarySubscriptionStream(
                    client = client1,
                    host = hostA,
                    relayTargets = listOf(hostAUuid to hostAName, hostBUuid to hostBName),
                    reconcileOnly = false,
                ),
            )
            runCurrent()
            assertEquals(1, opensAOnC1, "Non-reconcile call must still replace client when different")
            assertEquals(1, opensBOnC1, "Target B already on client1 stays untouched")
        } finally {
            store.stopSummarySubscriptionStream()
            openChannels.forEach { it.cancel(null) }
            client1.close()
            client2.close()
        }
    }

    // F8: Calling stopSummaryStream() while the collector debounce is pending starts no stream afterwards.
    @Test
    fun stopDuringPendingDebounceStartsNoStream() = runTest {
        var isPeerBOnline = false
        var opensA = 0
        var opensB = 0
        val openChannels = mutableListOf<ByteChannel>()

        val engine = mockEngine { request ->
            val path = request.url.encodedPath
            val body = extractRequestBody(request.body)
            val headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
            when {
                path.endsWith("/ListInstances") -> {
                    val statusB = if (isPeerBOnline) 1 else 2
                    respond(
                        content = """[[["$hostAUuid",["$hostAName","2.42.0",true],1,[1740000000,0]],["$hostBUuid",["$hostBName","2.42.0",true],$statusB,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headers,
                    )
                }
                path.endsWith("/ProxyCommand") -> respond(
                    content = proxyOk("""{"workspaceInfos":[],"trajectorySummaries":{}}"""),
                    status = HttpStatusCode.OK,
                    headers = headers,
                )
                path.endsWith("/StreamProxyCommand") -> {
                    val ch = ByteChannel(autoFlush = true)
                    when {
                        body.contains(hostAUuid) -> {
                            opensA += 1
                            ch.writeFully(boqFirstFrame(summaryRowJson("cas-a-1", "Alpha")))
                        }
                        body.contains(hostBUuid) -> {
                            opensB += 1
                            ch.writeFully(boqFirstFrame(summaryRowJson("cas-b-1", "Beta")))
                        }
                    }
                    openChannels.add(ch)
                    respond(ch, HttpStatusCode.OK, headers)
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val coordinator = newCoordinator(engine, debounceMs = 300L)
        try {
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostAUuid",
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                resolvedInstanceUuid = hostAUuid,
                hostName = hostAName,
                relayApiKey = relayKey,
                startSummaryStream = true,
            )
            runCurrent()
            assertEquals(1, opensA)
            assertEquals(0, opensB)

            // Trigger a membership change so the collector enters its 300ms debounce wait.
            isPeerBOnline = true
            coordinator.refreshAvailableRelayHosts(verifyEndToEnd = false)
            advanceTimeBy(150L)
            runCurrent()
            assertEquals(0, opensB)

            // Stop while debounce is pending; advancing past the debounce must start nothing.
            coordinator.stopSummaryStream()
            advanceTimeBy(1_000L)
            runCurrent()
            assertFalse(coordinator.hasActiveSummaryStream(), "No stream may start after stop() during pending debounce")
            assertEquals(1, opensA)
            assertEquals(0, opensB)
        } finally {
            coordinator.close()
            openChannels.forEach { it.cancel(null) }
        }
    }

    // F5: A superseded target loop's disconnect/error never overwrites a newer live stream's streamHealthy in HostSyncHealthTracker.
    @Test
    fun supersededTargetDisconnectDoesNotOverwriteLiveHostHealthTracker() = runTest {
        val listPayload =
            """[[["$hostAUuid",["$hostAName","2.42.0",true],1,[1740000000,0]]],5]"""
        var opensA = 0
        val firstChannelA = CompletableDeferred<ByteChannel>()
        val openChannels = mutableListOf<ByteChannel>()

        val engine = mockEngine { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = listPayload,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/StreamProxyCommand") -> {
                    val ch = ByteChannel(autoFlush = true)
                    opensA += 1
                    ch.writeFully(boqFirstFrame(summaryRowJson("cas-a-open-$opensA", "Alpha $opensA")))
                    if (opensA == 1) firstChannelA.complete(ch)
                    openChannels.add(ch)
                    respond(ch, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        val hostA = relayHost(hostAUuid, hostAName)
        val client = newRelayClient(hostA, engine)
        val tracker = HostSyncHealthTracker(clockMs = virtualClock())
        val store = newSyncStore().apply {
            hostSyncHealthTracker = tracker
        }
        val replaceAndFailOld = MutableStateFlow(false)

        try {
            store.startSummarySubscriptionStream(
                client = client,
                host = hostA,
                relayTargets = listOf(hostAUuid to hostAName),
                onTargetStreamActivity = {
                    if (replaceAndFailOld.compareAndSet(expect = true, update = false)) {
                        // Replace A with a new live entry, then throw in the superseded loop.
                        store.startSummarySubscriptionStream(
                            client = client,
                            host = hostA,
                            relayTargets = listOf(hostAUuid to hostAName),
                            forceRestart = true,
                        )
                        throw IllegalStateException("stale loop disconnect after replacement")
                    }
                },
            )
            runCurrent()
            assertTrue(tracker.snapshot(hostAUuid).streamHealthy)

            replaceAndFailOld.value = true
            firstChannelA.await().writeFully(boqNextFrame(summaryRowJson("cas-a-stale", "Stale Trigger")))
            runCurrent()
            assertEquals(2, opensA)
            assertTrue(store.hasHealthySummaryStreamForTarget(hostAUuid))
            assertTrue(
                tracker.snapshot(hostAUuid).streamHealthy,
                "Superseded target loop must not mark the replaced live host as disconnected",
            )
        } finally {
            store.stopSummarySubscriptionStream()
            openChannels.forEach { it.cancel(null) }
            client.close()
        }
    }
}
