package dev.antigravity.shared.domain

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.ConnectEnvelope
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okio.ByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StreamSilenceWatchdogTest {

    @Test
    fun approvalCoverageStartsWithARealRowAndStopsOnEndOfStream() = runTest {
        withContext(Dispatchers.Default) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val channel = ByteChannel(autoFlush = true)
            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = "direct-a", hostname = "Desktop",
                    channel = RemoteConnectionChannel.DIRECT_HOST, endpointUrl = "http://127.0.0.1:42100",
                ),
                csrfToken = "test-only",
                httpClientOverride = HttpClient(MockEngine {
                    respond(channel, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/connect+json"))
                }),
            )
            val store = ConversationSyncStore(scope = scope, projectionStorage = InMemoryProjectionStorage())
            try {
                store.startSummarySubscriptionStream(client, client.host)
                channel.writeFully(ConnectEnvelope.encode("{}".encodeToByteArray()))
                withTimeout(5_000) { store.state.first { it.isStreamHealthy } }
                assertTrue(store.approvalPushHosts.value.isEmpty(), "An empty frame cannot establish approval delivery")
                val row = """{"updates":{"task":{"summary":"Task","stepCount":4,"status":"CASCADE_RUN_STATUS_RUNNING"}}}"""
                channel.writeFully(ConnectEnvelope.encode(row.encodeToByteArray()))
                withTimeout(5_000) { store.approvalPushHosts.first { "direct-a" in it } }
                assertEquals(setOf("direct-a"), store.approvalPushHosts.value)
                channel.flushAndClose()
                withTimeout(5_000) { store.approvalPushHosts.first { it.isEmpty() } }
            } finally {
                store.stopSummarySubscriptionStream()
                scope.cancel()
                channel.cancel(null)
                client.close()
            }
        }
    }

    @Test
    fun activeRunningStreamRecyclesOnSilenceAndIdleHealthyStreamStaysOpen() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "demo-mac-stream-watchdog-v1"
            val validKey = "AI" + "zaSySTREAMWATCHDOG000000000000000000"
            val listPayload = """[[["$hostUuid",["demo-mac","2.40.0",true],1,[1740000000,0]]],5]"""
            val wsJson = """{"workspaces":[{"workspaceUri":"file:///Users/dev/sample-svc","displayName":"sample-svc"}]}"""
            val wsResp = """["${ByteString.of(*wsJson.encodeToByteArray()).base64()}",[["content-type","application/json"]]]"""

            fun boqPrefixBytes(statusName: String): ByteArray {
                val summaryJson = """{"updates":{"cas-watchdog-1":{"summary":"Watchdog Task","status":"$statusName","stepCount":2,"lastModifiedTime":"2026-04-01T10:00:00Z","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]}}}"""
                val frame = ConnectEnvelope.encode(summaryJson.encodeToByteArray())
                return """[["${ByteString.of(*frame).base64()}",[["content-type","application/connect+json"]]],""".encodeToByteArray()
            }

            // Case 1: Active RUNNING conversation on silent stream triggers watchdog recycle & reconnect.
            val lock1 = Mutex()
            var streamOpens1 = 0
            val openChannels1 = mutableListOf<ByteChannel>()
            val engine1 = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = listPayload,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/StreamProxyCommand") -> {
                        val ch = ByteChannel(autoFlush = true)
                        ch.writeFully(boqPrefixBytes("CASCADE_RUN_STATUS_RUNNING"))
                        lock1.withLock {
                            streamOpens1 += 1
                            openChannels1.add(ch)
                        }
                        respond(
                            content = ch,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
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
            val client1 = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine1),
            )
            val scope1 = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val store1 = ConversationSyncStore(
                scope = scope1,
                projectionStorage = InMemoryProjectionStorage(),
            ).apply {
                activeStreamSilenceWatchdogMs = 80L
                idleStreamSilenceProbeMs = 5_000L
            }
            try {
                store1.startSummarySubscriptionStream(
                    client = client1,
                    host = host,
                    relayTargets = listOf(hostUuid to "demo-mac"),
                )
                val deadline = dev.antigravity.shared.protocol.currentTimeMillis() + 3_000L
                while (dev.antigravity.shared.protocol.currentTimeMillis() < deadline &&
                    (store1.summaryStreamSilenceRecycleCount < 1 || lock1.withLock { streamOpens1 } < 2)
                ) {
                    delay(40L)
                }
                assertTrue(
                    store1.summaryStreamSilenceRecycleCount >= 1,
                    "Active RUNNING stream silent beyond threshold must be recycled by watchdog",
                )
                assertTrue(
                    client1.streamingPoolResetCount >= 1,
                    "Watchdog recycle must reset streaming connection pool",
                )
                assertTrue(
                    lock1.withLock { streamOpens1 } >= 2,
                    "Watchdog recycle must immediately reconnect summary push stream",
                )
                assertFalse(
                    store1.state.value.isUsingShortPollingFallback,
                    "Watchdog recycle must not degrade stream into short-polling fallback",
                )
            } finally {
                store1.stopSummarySubscriptionStream()
                scope1.cancel()
                lock1.withLock { openChannels1.forEach { it.cancel(null) } }
                client1.close()
            }

            // Case 2: Idle host (DONE status) silent beyond idle probe threshold probes GetWorkspaceInfos
            //         and keeps stream intact when probe succeeds (0 false-positive recycles).
            val lock2 = Mutex()
            var streamOpens2 = 0
            var wsProbes2 = 0
            val openChannels2 = mutableListOf<ByteChannel>()
            val engine2 = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = listPayload,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        lock2.withLock { wsProbes2 += 1 }
                        respond(
                            content = wsResp,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/StreamProxyCommand") -> {
                        val ch = ByteChannel(autoFlush = true)
                        ch.writeFully(boqPrefixBytes("CASCADE_RUN_STATUS_IDLE"))
                        lock2.withLock {
                            streamOpens2 += 1
                            openChannels2.add(ch)
                        }
                        respond(
                            content = ch,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }
            val client2 = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine2),
            )
            val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val store2 = ConversationSyncStore(
                scope = scope2,
                projectionStorage = InMemoryProjectionStorage(),
            ).apply {
                activeStreamSilenceWatchdogMs = 5_000L
                idleStreamSilenceProbeMs = 80L
            }
            try {
                store2.startSummarySubscriptionStream(
                    client = client2,
                    host = host,
                    relayTargets = listOf(hostUuid to "demo-mac"),
                )
                val deadline = dev.antigravity.shared.protocol.currentTimeMillis() + 3_000L
                while (dev.antigravity.shared.protocol.currentTimeMillis() < deadline &&
                    lock2.withLock { wsProbes2 } < 1
                ) {
                    delay(40L)
                }
                assertTrue(
                    lock2.withLock { wsProbes2 } >= 1,
                    "Idle silent stream must run lightweight unary liveness probe",
                )
                assertEquals(
                    0,
                    store2.summaryStreamSilenceRecycleCount,
                    "Healthy idle stream probe must NOT recycle stream",
                )
                assertEquals(
                    1,
                    lock2.withLock { streamOpens2 },
                    "Healthy idle stream must remain open without churn",
                )
            } finally {
                store2.stopSummarySubscriptionStream()
                scope2.cancel()
                lock2.withLock { openChannels2.forEach { it.cancel(null) } }
                client2.close()
            }
        }
    }

    @Test
    fun firstFrameTtfbTimeoutDegradesToShortPollAndFastCoreSuccessesAccelerateRecovery() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "demo-mac-stream-ttfb-v1"
            val validKey = "AI" + "zaSySTREAMTTFB0000000000000000000000"
            val listPayload = """[[["$hostUuid",["demo-mac","2.40.0",true],1,[1740000000,0]]],5]"""
            val healthySummaryJson = """{"updates":{"cas-ttfb-1":{"summary":"Recovered Task","status":"CASCADE_RUN_STATUS_IDLE","stepCount":2,"lastModifiedTime":"2026-04-01T10:00:00Z","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]}}}"""
            val healthyFrame = ConnectEnvelope.encode(healthySummaryJson.encodeToByteArray())
            val healthyPrefix = """[["${ByteString.of(*healthyFrame).base64()}",[["content-type","application/connect+json"]]],""".encodeToByteArray()

            val lock = Mutex()
            var blackholeStream = true
            var streamOpens = 0
            val openChannels = mutableListOf<ByteChannel>()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = listPayload,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/StreamProxyCommand") -> {
                        val ch = ByteChannel(autoFlush = true)
                        val shouldBlackhole = lock.withLock {
                            streamOpens += 1
                            openChannels.add(ch)
                            blackholeStream
                        }
                        if (!shouldBlackhole) {
                            ch.writeFully(healthyPrefix)
                        }
                        respond(
                            content = ch,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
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
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val store = ConversationSyncStore(
                scope = scope,
                projectionStorage = InMemoryProjectionStorage(),
            ).apply {
                streamFirstFrameTimeoutMs = 70L
                activeStreamSilenceWatchdogMs = 5_000L
                idleStreamSilenceProbeMs = 5_000L
                summaryStreamRetryDelaysMs = longArrayOf(20L, 20L)
                summaryStreamDegradedRetryDelayMs = 15_000L
            }

            val reconnectedTargets = mutableListOf<String?>()
            try {
                store.startSummarySubscriptionStream(
                    client = client,
                    host = host,
                    relayTargets = listOf(hostUuid to "demo-mac"),
                    onStreamReconnected = { uuid ->
                        reconnectedTargets.add(uuid)
                    },
                )
                // 1. 3 consecutive 0-byte blackholed streams fail fast via TTFB watchdog into HTTPS short-polling fallback
                val degradeDeadline = dev.antigravity.shared.protocol.currentTimeMillis() + 4_000L
                while (dev.antigravity.shared.protocol.currentTimeMillis() < degradeDeadline &&
                    !store.state.value.isUsingShortPollingFallback
                ) {
                    delay(30L)
                }
                assertTrue(
                    store.summaryStreamFirstFrameTimeoutCount >= 3,
                    "Blackholed 0-byte streams must trigger first-frame TTFB timeout",
                )
                assertTrue(
                    store.state.value.isUsingShortPollingFallback,
                    "3 consecutive first-frame timeouts must degrade cleanly into HTTPS short-polling fallback",
                )

                // 2. Flip stream healthy and record 2 fast (<2s) core HTTPS successes -> must accelerate recovery well before 15s
                lock.withLock { blackholeStream = false }
                client.recordTestEwmaSampleMs(120L)
                client.recordTestEwmaSampleMs(140L)

                val recoverDeadline = dev.antigravity.shared.protocol.currentTimeMillis() + 4_000L
                while (dev.antigravity.shared.protocol.currentTimeMillis() < recoverDeadline &&
                    !store.state.value.isStreamHealthy
                ) {
                    delay(30L)
                }
                assertTrue(
                    store.summaryStreamFastRecoveryCount >= 1,
                    "2 consecutive fast core successes must accelerate recovery out of 15s degraded backoff",
                )
                assertTrue(
                    store.summaryStreamReconnectCatchUpCount >= 1,
                    "Stream reconnect after TTFB timeout/degradation must trigger silent active-chat catch-up",
                )
                assertTrue(reconnectedTargets.contains(hostUuid))
                assertTrue(store.state.value.isStreamHealthy)
                assertFalse(store.state.value.isUsingShortPollingFallback)
            } finally {
                store.stopSummarySubscriptionStream()
                scope.cancel()
                lock.withLock { openChannels.forEach { it.cancel(null) } }
                client.close()
            }
        }
    }

    @Test
    fun passiveBackgroundWorkingUsesIdleProbeInsteadOfActiveSilencePoolReset() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "demo-mac-bg-watchdog-v1"
            val validKey = "AI" + "zaSyBGWATCHDOG000000000000000000000"
            val listPayload = """[[["$hostUuid",["demo-mac","2.42.0",true],1,[1740000000,0]]],5]"""
            val wsJson = """{"workspaces":[{"workspaceUri":"file:///Users/dev/sample-svc","displayName":"sample-svc"}]}"""
            val wsResp = """["${ByteString.of(*wsJson.encodeToByteArray()).base64()}",[["content-type","application/json"]]]"""
            val bgJson = """{"updates":{"cas-bg-1":{"summary":"Background Server","status":"CASCADE_RUN_STATUS_IDLE","notFullyIdle":true,"backgroundTaskCount":1,"stepCount":12,"lastModifiedTime":"2026-04-01T10:00:00Z","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]}}}"""
            val bgFrame = ConnectEnvelope.encode(bgJson.encodeToByteArray())
            val bgBoqPrefix = """[["${ByteString.of(*bgFrame).base64()}",[["content-type","application/connect+json"]]],""".encodeToByteArray()

            val lock = Mutex()
            var streamOpens = 0
            var wsProbes = 0
            val openChannels = mutableListOf<ByteChannel>()
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = listPayload,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        lock.withLock { wsProbes += 1 }
                        respond(
                            content = wsResp,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/StreamProxyCommand") -> {
                        val ch = ByteChannel(autoFlush = true)
                        ch.writeFully(bgBoqPrefix)
                        lock.withLock {
                            streamOpens += 1
                            openChannels.add(ch)
                        }
                        respond(
                            content = ch,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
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
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val store = ConversationSyncStore(
                scope = scope,
                projectionStorage = InMemoryProjectionStorage(),
            ).apply {
                activeStreamSilenceWatchdogMs = 60L
                idleStreamSilenceProbeMs = 120L
            }
            try {
                store.startSummarySubscriptionStream(
                    client = client,
                    host = host,
                    relayTargets = listOf(hostUuid to "demo-mac"),
                )
                val deadline = dev.antigravity.shared.protocol.currentTimeMillis() + 3_000L
                while (dev.antigravity.shared.protocol.currentTimeMillis() < deadline &&
                    lock.withLock { wsProbes } < 1
                ) {
                    delay(30L)
                }
                assertTrue(
                    store.state.value.summaries.any { it.cascadeId == "cas-bg-1" && it.isBackgroundWorking },
                    "Background-working summary must be present on the host",
                )
                assertTrue(
                    lock.withLock { wsProbes } >= 1,
                    "Passive background-working silence must use lightweight idle liveness probe",
                )
                assertEquals(
                    0,
                    store.summaryStreamSilenceRecycleCount,
                    "Passive background-working host must NOT trigger active silence pool reset",
                )
                assertEquals(0, client.streamingPoolResetCount)
                assertEquals(1, lock.withLock { streamOpens })
            } finally {
                store.stopSummarySubscriptionStream()
                scope.cancel()
                lock.withLock { openChannels.forEach { it.cancel(null) } }
                client.close()
            }
        }
    }

    @Test
    fun perTargetStreamHealthDoesNotBorrowPrimaryHostHealth() = runTest {
        withContext(Dispatchers.Default) {
            val primaryUuid = "demo-mac-primary-health"
            val peerUuid = "demo-mac-peer-silent"
            val validKey = "AI" + "zaSyPERTARGETHEALTH0000000000000000"
            val listPayload =
                """[[["$primaryUuid",["primary-mac","2.42.0",true],1,[1740000000,0]],["$peerUuid",["peer-mac","2.42.0",true],1,[1740000000,0]]],5]"""
            val emptyFrame = ConnectEnvelope.encode("{}".encodeToByteArray())
            val primaryPrefix = """[["${ByteString.of(*emptyFrame).base64()}",[["content-type","application/connect+json"]]],""".encodeToByteArray()

            val lock = Mutex()
            val openChannels = mutableListOf<ByteChannel>()
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val body = (request.body as? io.ktor.http.content.ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = listPayload,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/StreamProxyCommand") -> {
                        val ch = ByteChannel(autoFlush = true)
                        if (body.contains(primaryUuid)) {
                            ch.writeFully(primaryPrefix)
                        }
                        lock.withLock { openChannels.add(ch) }
                        respond(
                            content = ch,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }
            val host = RemoteHostInstance(
                instanceId = primaryUuid,
                hostname = "primary-mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$primaryUuid",
                isOnline = true,
            )
            val client = AntigravityKmpRpcClient(
                host = host,
                sessionCookie = "SAPISID=test_sap; SID=test_sid",
                authUser = "0",
                resolvedInstanceUuid = primaryUuid,
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val store = ConversationSyncStore(
                scope = scope,
                projectionStorage = InMemoryProjectionStorage(),
            ).apply {
                activeStreamSilenceWatchdogMs = 0L
                idleStreamSilenceProbeMs = 0L
                streamFirstFrameTimeoutMs = 0L
            }
            try {
                store.startSummarySubscriptionStream(
                    client = client,
                    host = host,
                    relayTargets = listOf(primaryUuid to "primary-mac", peerUuid to "peer-mac"),
                )
                withTimeout(5_000L) { store.state.first { it.isStreamHealthy } }
                assertTrue(
                    store.hasHealthySummaryStreamForTarget(primaryUuid),
                    "Primary target that received its first frame must report healthy",
                )
                assertFalse(
                    store.hasHealthySummaryStreamForTarget(peerUuid),
                    "Peer target that has not delivered a frame must NOT borrow primary host health",
                )
            } finally {
                store.stopSummarySubscriptionStream()
                scope.cancel()
                lock.withLock { openChannels.forEach { it.cancel(null) } }
                client.close()
            }
        }
    }
}
