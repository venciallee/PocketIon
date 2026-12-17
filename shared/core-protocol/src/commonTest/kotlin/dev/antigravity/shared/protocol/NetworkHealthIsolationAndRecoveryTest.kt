package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class NetworkHealthIsolationAndRecoveryTest {

    private fun makeRelayClient(engine: MockEngine, instanceUuid: String = "mac-a"): AntigravityKmpRpcClient {
        val host = RemoteHostInstance(
            instanceId = instanceUuid,
            hostname = "demo-mac",
            version = "2.38.0",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$instanceUuid",
            isOnline = true,
        )
        return AntigravityKmpRpcClient(
            host = host,
            csrfToken = "",
            sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
            resolvedInstanceUuid = instanceUuid,
            relayApiKey = "AI" + "zaSyTESTKEY0000000000000000000000000",
            httpClientOverride = HttpClient(engine),
        ).apply {
            transportRetryDelayMs = 0L
            enableReadMicroCache = false
            metadataSheddingCooldownMs = 30_000L
        }
    }

    @Test
    fun bulkTransferSampleTracksThroughputWithoutPollutingControlEwmaRtt() {
        val tracker = AdaptiveNetworkQualityTracker()
        tracker.recordControlRttSample(180L)
        tracker.recordControlRttSample(220L)
        val rttBeforeBulk = tracker.currentControlEwmaRttMs()
        assertTrue(rttBeforeBulk in 150L..250L, "Expected lightweight RTT near 200ms, got $rttBeforeBulk")

        // Simulate a 16 MiB trajectory download taking 12 seconds.
        tracker.recordBulkTransferSample(bytes = 16L * 1024L * 1024L, elapsedMs = 12_000L)

        assertEquals(rttBeforeBulk, tracker.currentControlEwmaRttMs(), "Bulk download must NOT pollute control RTT EWMA")
        assertTrue(tracker.currentThroughputBytesPerSec() > 1_000_000L, "Throughput should reflect ~1.3 MiB/s")
        val budget = tracker.classify(
            isReachable = true,
            isExpensiveOrCellular = false,
            isConstrainedLowData = false,
        )
        assertEquals(NetworkQualityTier.EXCELLENT_WIFI, budget.tier)
    }

    @Test
    fun listInstancesDoesNotClearDesktopSheddingAndPerDesktopHealthIsIsolated() = runTest {
        withContext(Dispatchers.Default) {
        var failMacAWorkspace = true
        val listBody = """[[["mac-a",["mac-a","2.38.0",true],1,[1740000000,0]],["mac-b",["mac-b","2.38.0",true],1,[1740000000,0]]],5]"""
        val wsPayload = """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/demo"}]}"""
        val wsResp = """["${okio.ByteString.of(*wsPayload.encodeToByteArray()).base64()}",[["content-type","application/json"]]]"""
        val engine = MockEngine { req ->
            val url = req.url.toString()
            when {
                url.contains("ApiService/ListInstances") -> respond(
                    content = listBody,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                url.contains("ProxyCommand") && url.contains("GetWorkspaceInfos") -> {
                    val bodyText = req.body.toByteArray().decodeToString()
                    if (bodyText.contains("mac-a") && failMacAWorkspace) {
                        respond("Desktop tunnel timeout", HttpStatusCode.GatewayTimeout)
                    } else {
                        respond(
                            content = wsResp,
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                }
                else -> respond(
                    content = wsResp,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
            }
        }

        val client = makeRelayClient(engine, instanceUuid = "mac-a")
        // Seed reachable relay instances.
        assertEquals(2, client.listRelayInstances().size)

        // 1. Two Desktop failures on mac-a open mac-a shedding ONLY.
        runCatching { client.getWorkspaceInfos(instanceUuidOverride = "mac-a") }
        assertFalse(client.isMetadataSheddingActive("mac-a"))
        runCatching { client.getWorkspaceInfos(instanceUuidOverride = "mac-a") }
        assertTrue(client.isMetadataSheddingActive("mac-a"), "2 Desktop failures on mac-a must enable shedding for mac-a")
        assertFalse(client.isMetadataSheddingActive("mac-b"), "mac-a degradation must NOT shed healthy mac-b")

        // 2. Relay control-plane ListInstances succeeding MUST NOT clear Desktop mac-a shedding.
        assertEquals(2, client.listRelayInstances().size)
        assertTrue(client.isMetadataSheddingActive("mac-a"), "ListInstances success must NOT clear Desktop mac-a shedding")

        // 3. Gradual step-up recovery: 1st Desktop success is not enough; 2nd consecutive clears shedding.
        failMacAWorkspace = false
        client.getWorkspaceInfos(instanceUuidOverride = "mac-a")
        assertTrue(client.isMetadataSheddingActive("mac-a"), "1st Desktop success should not immediately lift Desktop shedding")
        client.getWorkspaceInfos(instanceUuidOverride = "mac-a")
        assertFalse(client.isMetadataSheddingActive("mac-a"), "2nd consecutive Desktop success should lift Desktop shedding")
        assertTrue(client.lastEffectiveDesktopTrafficAtMs("mac-a") > 0L)
        assertNotNull(client.currentRelayControlEwmaRttMs())
        assertNotNull(client.currentDesktopEwmaRttMs("mac-a"))
        client.close()
        }
    }

    @Test
    fun serverRetryAfterCooldownIsNotClearedByUnrelatedRpcSuccess() = runTest {
        withContext(Dispatchers.Default) {
        var return429OnList = true
        val listBody = """[[["mac-a",["mac-a","2.38.0",true],1,[1740000000,0]]],5]"""
        val wsPayload = """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/demo"}]}"""
        val wsResp = """["${okio.ByteString.of(*wsPayload.encodeToByteArray()).base64()}",[["content-type","application/json"]]]"""
        val engine = MockEngine { req ->
            val url = req.url.toString()
            when {
                url.contains("ApiService/ListInstances") && return429OnList -> respond(
                    content = "Too Many Requests",
                    status = HttpStatusCode.TooManyRequests,
                    headers = headersOf(HttpHeaders.RetryAfter, "30"),
                )
                url.contains("ApiService/ListInstances") -> respond(
                    content = listBody,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                else -> respond(
                    content = wsResp,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
            }
        }

        val client = makeRelayClient(engine, instanceUuid = "mac-a")
        runCatching { client.listRelayInstances() }
        assertTrue(client.isMetadataSheddingActive("mac-a"), "429 Retry-After must activate shedding")

        // Subsequent successful ListInstances + 2x Desktop RPCs must NOT clear server Retry-After cooldown.
        return429OnList = false
        client.listRelayInstances()
        client.getWorkspaceInfos(instanceUuidOverride = "mac-a")
        client.getWorkspaceInfos(instanceUuidOverride = "mac-a")
        assertTrue(
            client.isMetadataSheddingActive("mac-a"),
            "Server-mandated Retry-After cooldown must remain active despite unrelated RPC successes",
        )
        client.close()
        }
    }
}
