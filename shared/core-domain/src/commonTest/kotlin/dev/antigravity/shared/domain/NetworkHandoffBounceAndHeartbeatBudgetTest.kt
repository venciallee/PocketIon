@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.antigravity.shared.domain

import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Regression tests for KMP/Android network-handoff single-flight bounce absorption and
 * online relay handoff pool-reset suppression.
 */
class NetworkHandoffBounceAndHeartbeatBudgetTest {

    private suspend fun setupConnectedRelayCoordinator(
        hostUuid: String,
        validKey: String,
        engine: MockEngine,
        settleMs: Long,
    ): AntigravityCoreCoordinator {
        val host = RemoteHostInstance(
            instanceId = hostUuid,
            hostname = "host-alpha",
            channel = RemoteConnectionChannel.CLOUD_RELAY,
            endpointUrl = "https://antigravity.google.com/r/$hostUuid",
            isOnline = true,
        )
        val secrets = InMemorySecretStore().apply {
            saveCredentials(
                SavedBackendCredentials(
                    endpointUrlString = host.endpointUrl,
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    hostname = host.hostname,
                    sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                    authUser = "0",
                    resolvedInstanceUuid = host.instanceId,
                    relayApiKey = validKey,
                ),
            )
        }
        val storage = InMemoryProjectionStorage().apply {
            saveKnownHosts(listOf(host))
        }
        return AntigravityCoreCoordinator(
            secretStore = secrets,
            projectionStorage = storage,
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = true,
            clientFactory = { h, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                AntigravityKmpRpcClient(
                    host = h,
                    csrfToken = csrf,
                    sessionCookie = cookie,
                    authUser = authUser,
                    resolvedInstanceUuid = resolvedUuid,
                    relayApiKey = relayApiKey,
                    tlsConfig = tlsConfig,
                    httpClientOverride = HttpClient(engine),
                )
            },
        ).apply {
            networkHandoffSettleMs = settleMs
        }
    }

    @Test
    fun testTransientVpnInterfaceBounceWithinSettleWindowIsAbsorbedWithoutReconnect() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "11111111-handoff-bounce-v2"
            val validKey = "AI" + "zaSyHANDOFFBOUNCE00000000000000000000"
            var listCallsAfterConnect = 0
            var connected = false

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        if (connected) listCallsAfterConnect += 1
                        respond(
                            content = """[[["$hostUuid",["host-alpha","2.34.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> respond(
                        content = """["e30=",[["content-type","application/json"]]]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val coordinator = setupConnectedRelayCoordinator(
                hostUuid = hostUuid,
                validKey = validKey,
                engine = engine,
                settleMs = 120L,
            )

            try {
                coordinator.connectionStore.onNetworkStatusChanged(
                    NetworkReachabilityStatus.Satisfied(
                        interfaceFingerprint = "wifi+vpn:100",
                        isExpensive = false,
                        isConstrained = false,
                    ),
                )
                coordinator.restoreSavedSession(startSummaryStream = false)
                assertTrue(coordinator.connectionState.value.isConnected)
                val resetsBeforeBounce = coordinator.connectionStore.activeClient()?.transportPoolResetCount ?: 0
                connected = true
                listCallsAfterConnect = 0

                // Bounce A -> B -> A within the 120ms settle window.
                coordinator.connectionStore.onNetworkStatusChanged(
                    NetworkReachabilityStatus.Satisfied(
                        interfaceFingerprint = "wifi+vpn:101",
                        isExpensive = false,
                        isConstrained = false,
                    ),
                )
                delay(25L)
                coordinator.connectionStore.onNetworkStatusChanged(
                    NetworkReachabilityStatus.Satisfied(
                        interfaceFingerprint = "wifi+vpn:100",
                        isExpensive = false,
                        isConstrained = false,
                    ),
                )
                delay(220L)

                val diagCodes = coordinator.connectionStore.state.value.recentDiagnosticEvents.map { it.code }
                assertTrue(
                    "network-handoff-absorbed" in diagCodes,
                    "Expected bounce back to settled fingerprint to emit network-handoff-absorbed, got $diagCodes",
                )
                assertEquals(
                    0,
                    listCallsAfterConnect,
                    "Absorbed interface bounce must not trigger redundant reconnect probes",
                )
                assertEquals(
                    resetsBeforeBounce,
                    coordinator.connectionStore.activeClient()?.transportPoolResetCount ?: 0,
                    "Absorbed interface bounce must not reset the transport pool",
                )
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun testRapidInterfaceFlapsCoalesceSingleFlightAndSkipPoolResetWhenOnlineRelay() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "22222222-handoff-single-v2"
            val validKey = "AI" + "zaSyHANDOFFSINGLE00000000000000000000"
            var listCallsAfterConnect = 0
            var connected = false

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> {
                        if (connected) listCallsAfterConnect += 1
                        respond(
                            content = """[[["$hostUuid",["host-alpha","2.34.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> respond(
                        content = """["e30=",[["content-type","application/json"]]]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val coordinator = setupConnectedRelayCoordinator(
                hostUuid = hostUuid,
                validKey = validKey,
                engine = engine,
                settleMs = 100L,
            )

            try {
                coordinator.connectionStore.onNetworkStatusChanged(
                    NetworkReachabilityStatus.Satisfied(
                        interfaceFingerprint = "wifi",
                        isExpensive = false,
                        isConstrained = false,
                    ),
                )
                coordinator.restoreSavedSession(startSummaryStream = false)
                assertTrue(coordinator.connectionState.value.isConnected)
                val resetsBeforeHandoff = coordinator.connectionStore.activeClient()?.transportPoolResetCount ?: 0
                connected = true
                listCallsAfterConnect = 0

                // Rapid A -> B -> C switches within the settle window must cancel the first job and run once.
                coordinator.connectionStore.onNetworkStatusChanged(
                    NetworkReachabilityStatus.Satisfied(
                        interfaceFingerprint = "wifi+vpn:201",
                        isExpensive = false,
                        isConstrained = false,
                    ),
                )
                delay(20L)
                coordinator.connectionStore.onNetworkStatusChanged(
                    NetworkReachabilityStatus.Satisfied(
                        interfaceFingerprint = "cellular",
                        isExpensive = true,
                        isConstrained = false,
                    ),
                )
                delay(240L)

                assertEquals(
                    1,
                    listCallsAfterConnect,
                    "Rapid handoff flaps must coalesce into a single settled reconnect probe",
                )
                assertEquals(
                    resetsBeforeHandoff,
                    coordinator.connectionStore.activeClient()?.transportPoolResetCount ?: 0,
                    "Online Cloud Relay handoff must not blindly reset the transport connection pool",
                )
            } finally {
                coordinator.close()
            }
        }
    }
}
