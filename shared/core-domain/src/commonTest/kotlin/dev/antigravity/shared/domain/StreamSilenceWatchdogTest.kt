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
}
