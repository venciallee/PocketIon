@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okio.ByteString.Companion.toByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BackgroundListTest {
    @Test
    fun scopeBeforeDeduplication() {
        val response = Json.parseToJsonElement("""{"tasks":[
            {"conversationId":"other","task":{"taskId":"same","description":"other"}},
            {"conversationId":"demo","task":{"taskId":"same","toolSummary":"Watching checks"}},
            {"conversationId":"demo","task":{"taskId":"same","description":"duplicate"}},
            {"conversationId":"demo","task":{"description":"missing ID"}}
        ]}""").jsonObject
        val result = V233RpcPayloadCodec.runningTasks(response, "demo")
        assertEquals("Watching checks", result.single().title)
        assertEquals("", result.single().commandOrKind)
        assertEquals(emptyList(), V233RpcPayloadCodec.runningTasks(response, ""))
    }

    private fun TestScope.makeRelayClient(
        hostUuid: String = "mac-bg-1",
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): AntigravityKmpRpcClient {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val baseEpochMs = currentTimeMillis()
        val virtualClockMs = { baseEpochMs + testScheduler.currentTime }
        val engine = MockEngine(
            MockEngineConfig().apply {
                dispatcher = testDispatcher
                addHandler(handler)
            },
        )
        val host = RemoteHostInstance(
            instanceId = hostUuid,
            hostname = "demo-mac",
            version = "2.38.0",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$hostUuid",
            isOnline = true,
        )
        return AntigravityKmpRpcClient(
            host = host,
            csrfToken = "",
            sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
            resolvedInstanceUuid = hostUuid,
            relayApiKey = "AI" + "zaSyTESTKEY0000000000000000000000000",
            httpClientOverride = HttpClient(engine),
        ).apply {
            transportRetryDelayMs = 0L
            transientTunnelRetryDelayMs = 0L
            enableReadMicroCache = false
            metadataSheddingCooldownMs = 30_000L
            clockMsProvider = virtualClockMs
            monotonicClockMs = { testScheduler.currentTime }
            taskScheduler = UnifiedTaskNetworkScheduler(clockMs = virtualClockMs)
            overrideReadRequestCoordinatorForTesting(
                ReadRequestCoordinator(
                    monotonicClockMs = { testScheduler.currentTime },
                    dispatcher = testDispatcher,
                ),
            )
            relaySegmentProbeScopeOverride = backgroundScope
        }
    }

    @Test
    fun relayListRunningTasksAllowsSlowAnswersUpToTenSeconds() = runTest {
        val hostUuid = "mac-bg-slow"
        val listBody = """[[["$hostUuid",["demo-mac","2.38.0",true],1,[1740000000,0]]],5]"""
        val tasksPayload = """{"tasks":[{"conversationId":"cas-slow","task":{"taskId":"t-1","toolSummary":"Slow relay task"}}]}"""
        val proxyResp = """["${tasksPayload.encodeToByteArray().toByteString().base64()}",[["content-type","application/json"]]]"""

        val client = makeRelayClient(hostUuid = hostUuid) { req ->
            val url = req.url.toString()
            when {
                url.contains("ApiService/ListInstances") -> respond(
                    content = listBody,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                url.contains("ProxyCommand") && url.contains("ListBackgroundTasks") -> {
                    // Under the old 5s timeout, a 7s relay reply timed out with HTTP 504
                    // ("ProxyCommand/ListBackgroundTasks timed out") before the answer arrived.
                    delay(7_000L)
                    respond(
                        content = proxyResp,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
                else -> respond(
                    content = """["e30=",[["content-type","application/json"]]]""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
            }
        }
        try {
            client.resolveCloudRelayInstance()
            val tasks = client.listRunningTasks(conversationId = "cas-slow", instanceUuid = hostUuid)
            assertEquals(1, tasks.size)
            assertEquals("t-1", tasks[0].id)
            assertEquals("Slow relay task", tasks[0].title)
        } finally {
            client.close()
        }
    }

    @Test
    fun relayListBackgroundTasksFailuresNeverCountAsTransportFailuresOrMarkHostDead() = runTest {
        val hostUuid = "mac-bg-health"
        val listBody = """[[["$hostUuid",["demo-mac","2.38.0",true],1,[1740000000,0]]],5]"""
        var failWithClientTimeout = false

        val client = makeRelayClient(hostUuid = hostUuid) { req ->
            val url = req.url.toString()
            when {
                url.contains("ApiService/ListInstances") -> respond(
                    content = listBody,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                url.contains("ProxyCommand") && url.contains("ListBackgroundTasks") -> {
                    if (failWithClientTimeout) {
                        delay(15_000L)
                    }
                    respond(
                        content = """[4,"deadline_exceeded: timed out"]""",
                        status = HttpStatusCode.GatewayTimeout,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
                else -> respond(
                    content = """["e30=",[["content-type","application/json"]]]""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
            }
        }
        try {
            client.resolveCloudRelayInstance()

            // Repeated server 504s and client timeouts must never poison host health or mark it dead.
            repeat(3) {
                assertFailsWith<AntigravityRpcError.HttpError> {
                    client.listRunningTasks(conversationId = "cas-fail", instanceUuid = hostUuid)
                }
            }
            failWithClientTimeout = true
            repeat(2) {
                assertFailsWith<AntigravityRpcError.HttpError> {
                    client.listRunningTasks(conversationId = "cas-fail", instanceUuid = hostUuid)
                }
            }

            assertFalse(
                client.isMetadataSheddingActive(hostUuid),
                "ListBackgroundTasks failures must never trip metadata shedding",
            )
            assertEquals(
                0,
                client.transportPoolResetCount,
                "ListBackgroundTasks timeouts must never reset the transport pool",
            )
            assertEquals(
                hostUuid,
                client.selectReachableRelayUuid(hostUuid, allowCrossHostFailover = false),
                "ListBackgroundTasks failures must never mark the host dead",
            )
            assertFalse(
                client.isRelayInstanceInTimeoutCooldown(hostUuid),
                "ListBackgroundTasks failures must never put the host in timeout cooldown",
            )
            val inst = client.currentCachedRelayInstances().firstOrNull { it.uuid == hostUuid }
            assertNotNull(inst)
            assertTrue(inst.status.isReachable)
            assertTrue("ListBackgroundTasks" in AntigravityKmpRpcClient.NON_CRITICAL_METADATA_RPC_METHODS)
            assertFalse("ListBackgroundTasks" in AntigravityKmpRpcClient.HOST_HEALTH_VOTER_PROXY_METHODS)
        } finally {
            client.close()
        }
    }
}
