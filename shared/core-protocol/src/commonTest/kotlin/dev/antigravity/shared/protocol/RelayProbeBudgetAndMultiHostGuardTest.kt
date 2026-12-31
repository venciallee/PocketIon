@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.antigravity.shared.protocol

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
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Regression tests for Cloud Relay probe budget allocation and multi-host transient-timeout isolation:
 * 1. When cross-host fallback is disabled and an unprobed peer remains CONNECTED in ListInstances,
 *    transient GetWorkspaceInfos timeouts on the selected host throw HTTP 504 instead of poisoning
 *    the selected host to DISCONNECTED (while confirmed TUNNEL_UNAVAILABLE still marks it offline).
 * 2. When ListInstances + Attempt #1 leave less than the meaningful transient retry floor on a
 *    production 8s E2E probe budget, probeHostReachability skips doomed sub-2.5s retry attempts.
 * 3. When ListInstances consumes almost the entire probe budget so Attempt #1 receives < 2s on a
 *    production budget, a starved transient timeout does not increment offline strikes.
 */
class RelayProbeBudgetAndMultiHostGuardTest {

    @Test
    fun testMultiHostSelectedTargetTransientTimeoutThrows504InsteadOfFlippingOffline() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyMULTITRANSIENT0000000000000000000"
            val selectedUuid = "11111111-selected-host-v2"
            val unprobedPeerUuid = "22222222-unprobed-peer-v2"
            val boqTunnelNotFound =
                """[,[9,"tunnel not found",[["type.googleapis.com/google.rpc.ErrorInfo",["TUNNEL_UNAVAILABLE","cloudcode-pa.googleapis.com"]]]]]"""

            var selectedMode = "ok"
            var peerProbeCalls = 0
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$selectedUuid",["host-alpha","2.34.0",true],1,[1740000000,0]],["$unprobedPeerUuid",["host-beta","2.34.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val body = (request.body as? ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
                        if (body.contains(unprobedPeerUuid)) {
                            peerProbeCalls += 1
                            respond(
                                content = """["e30=",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            when (selectedMode) {
                                "ok" -> respond(
                                    content = """["e30=",[["content-type","application/json"]]]""",
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                                "504" -> respond(
                                    content = "gateway timeout",
                                    status = HttpStatusCode.GatewayTimeout,
                                    headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                                )
                                "tunnel-down" -> respond(
                                    content = boqTunnelNotFound,
                                    status = HttpStatusCode.BadRequest,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                                else -> respond("", HttpStatusCode.InternalServerError)
                            }
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = selectedUuid,
                    hostname = "host-alpha",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$selectedUuid",
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                resolvedInstanceUuid = selectedUuid,
                httpClientOverride = HttpClient(engine),
            )

            // Warm up as a known-live host with cross-host fallback disabled (pinned LocalHost scope).
            val initial = client.probeHostReachability(
                allowCrossHostFallback = false,
                verifyEndToEnd = true,
                preferredTargetUuid = selectedUuid,
            )
            assertTrue(initial.isSelectedHostOnline)
            assertEquals(0, peerProbeCalls, "Pinned single-host probe must not probe unprobed peer")

            // Two consecutive transient 504s on the selected host while peer remains CONNECTED in ListInstances:
            // Strike 1 stays online; Strike 2 must throw transient HTTP 504 instead of poisoning selectedUuid offline.
            selectedMode = "504"
            val strike1 = client.probeHostReachability(
                allowCrossHostFallback = false,
                verifyEndToEnd = true,
                preferredTargetUuid = selectedUuid,
            )
            assertTrue(strike1.isSelectedHostOnline, "Strike 1 transient timeout must keep known-live host online")

            var strike2Error: AntigravityRpcError.HttpError? = null
            try {
                client.probeHostReachability(
                    allowCrossHostFallback = false,
                    verifyEndToEnd = true,
                    preferredTargetUuid = selectedUuid,
                )
            } catch (e: AntigravityRpcError.HttpError) {
                strike2Error = e
            }
            assertEquals(
                504,
                strike2Error?.statusCode,
                "Transient timeout on pinned selected host with an unprobed peer must throw transient 504, not downgrade to DISCONNECTED",
            )
            assertEquals(
                RelayInstanceStatus.CONNECTED,
                client.currentCachedRelayInstances().first { it.uuid == selectedUuid }.status,
                "Transient timeout must not poison selected host to DISCONNECTED in cache",
            )

            // Confirmed TUNNEL_UNAVAILABLE must still genuinely mark the selected host offline.
            selectedMode = "tunnel-down"
            val confirmedOffline = client.probeHostReachability(
                allowCrossHostFallback = false,
                verifyEndToEnd = true,
                preferredTargetUuid = selectedUuid,
            )
            assertFalse(confirmedOffline.isSelectedHostOnline, "Confirmed TUNNEL_UNAVAILABLE must still report host offline")
            assertEquals(
                RelayInstanceStatus.DISCONNECTED,
                confirmedOffline.availableRelayInstances.first { it.uuid == selectedUuid }.status,
            )
        }
    }

    @Test
    fun testExplicitProbeSkipsDoomedSubTwoAndHalfSecondRetryAfterSlowListAndFirstTimeout() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSyPROBEBUDGET0000000000000000000000"
            val selectedUuid = "33333333-slow-vpn-host-v2"
            var monoNowMs = 1_000_000L
            var workspaceProbeCalls = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        // Simulate 1.8s VPN control-plane RTT.
                        monoNowMs += 1_800L
                        respond(
                            content = """[[["$selectedUuid",["host-alpha","2.34.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        workspaceProbeCalls += 1
                        // Simulate 5.0s attempt #1 timeout, leaving only 1.2s total before 8.0s deadline
                        // (< 1.0s delay + 2.5s min transient retry budget).
                        monoNowMs += 5_000L
                        respond(
                            content = "gateway timeout",
                            status = HttpStatusCode.GatewayTimeout,
                            headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = selectedUuid,
                    hostname = "host-alpha",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$selectedUuid",
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                resolvedInstanceUuid = selectedUuid,
                httpClientOverride = HttpClient(engine),
            ).apply {
                monotonicClockMs = { monoNowMs }
                clockMsProvider = { monoNowMs }
            }

            var thrownStatus: Int? = null
            try {
                client.probeHostReachability(
                    allowCrossHostFallback = false,
                    verifyEndToEnd = true,
                    preferredTargetUuid = selectedUuid,
                )
            } catch (e: AntigravityRpcError.HttpError) {
                thrownStatus = e.statusCode
            }

            assertEquals(504, thrownStatus)
            assertEquals(
                1,
                workspaceProbeCalls,
                "Must skip doomed sub-2.5s explicit-verify retry when ListInstances + Attempt #1 leave only ~1.2s",
            )
        }
    }

    @Test
    fun testStarvedFirstAttemptUnderProductionBudgetDoesNotCountAsHostOfflineStrike() = runTest {
        withContext(Dispatchers.Default) {
            val validKey = "AI" + "zaSySTARVEDPROBE000000000000000000000"
            val selectedUuid = "44444444-starved-host-v2"
            var monoNowMs = 2_000_000L
            var mode = "ok"

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        if (mode == "starved") {
                            // Slow ListInstances consumes 6.8s of an 8.0s probe budget, leaving only 1.2s (< 2.0s floor).
                            monoNowMs += 6_800L
                        }
                        respond(
                            content = """[[["$selectedUuid",["host-alpha","2.34.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        if (mode == "ok") {
                            respond(
                                content = """["e30=",[["content-type","application/json"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond(
                                content = "gateway timeout",
                                status = HttpStatusCode.GatewayTimeout,
                                headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val client = AntigravityKmpRpcClient(
                host = RemoteHostInstance(
                    instanceId = selectedUuid,
                    hostname = "host-alpha",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    endpointUrl = "https://antigravity.google.com/r/$selectedUuid",
                ),
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = validKey,
                resolvedInstanceUuid = selectedUuid,
                httpClientOverride = HttpClient(engine),
            ).apply {
                monotonicClockMs = { monoNowMs }
                clockMsProvider = { monoNowMs }
            }

            // Establish known-live baseline.
            assertTrue(client.probeHostReachability(allowCrossHostFallback = false, verifyEndToEnd = true).isSelectedHostOnline)

            // Repeated starved probes (< 2.0s left after slow ListInstances) must NOT downgrade host or throw 504 strike-out.
            mode = "starved"
            repeat(3) {
                val res = client.probeHostReachability(
                    allowCrossHostFallback = false,
                    verifyEndToEnd = true,
                    preferredTargetUuid = selectedUuid,
                )
                assertTrue(
                    res.isSelectedHostOnline,
                    "Starved <2s GetWorkspaceInfos probe after slow ListInstances must not accumulate offline strikes",
                )
            }
        }
    }
}
