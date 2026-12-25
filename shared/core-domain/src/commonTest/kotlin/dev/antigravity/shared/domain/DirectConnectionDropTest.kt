package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.HostBusinessSyncState
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A computer without a relay in between gets the same time to come back before the app calls it offline. */
class DirectConnectionDropTest {
    private val status = MutableStateFlow(HttpStatusCode.OK)

    private val engine = MockEngine { request ->
        val body = if (request.url.encodedPath.endsWith("/GetAllCascadeTrajectories")) """{"trajectorySummaries":{}}""" else "{}"
        respond(body, status.value, headersOf(HttpHeaders.ContentType, "application/json"))
    }

    @Test
    fun aShortDropIsShownAsReconnectingUntilTheComputerAnswers() = withConnectedCoordinator {
        assertFalse(shownState().isConnectionLost)

        status.value = HttpStatusCode.ServiceUnavailable
        assertFailsWith<AntigravityRpcError> { probeHostReachability(allowCrossHostFallback = false) }
        assertEquals(HostBusinessSyncState.RECONNECTING, shownState())

        status.value = HttpStatusCode.OK
        withTimeout(20_000L) { hostSyncHealthFlow.first { it[HOST_ID]?.reconnecting == false } }
        assertFalse(shownState().isConnectionLost, "It answered, so it is not offline")
        assertTrue(connectionState.value.isConnected)
    }

    @Test
    fun aFailedListRefreshAlsoStartsTheCheck() = withConnectedCoordinator {
        status.value = HttpStatusCode.ServiceUnavailable
        runCatching { refreshWorkspacesAndSummaries() }

        assertEquals(HostBusinessSyncState.RECONNECTING, shownState())
    }

    @Test
    fun aRejectedSignInIsNoDrop() = withConnectedCoordinator {
        status.value = HttpStatusCode.Unauthorized
        assertFailsWith<AntigravityRpcError.Unauthorized> { probeHostReachability(allowCrossHostFallback = false) }

        assertEquals(HostBusinessSyncState.UNAVAILABLE, shownState())
    }

    private fun withConnectedCoordinator(block: suspend AntigravityCoreCoordinator.() -> Unit) = runTest {
        withContext(Dispatchers.Default) {
            val coordinator = AntigravityCoreCoordinator(
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
                enablePostConnectHydration = false,
                clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                    AntigravityKmpRpcClient(
                        host = host, csrfToken = csrf, sessionCookie = cookie, authUser = authUser, resolvedInstanceUuid = resolvedUuid,
                        relayApiKey = relayApiKey, tlsConfig = tlsConfig, httpClientOverride = HttpClient(engine),
                    )
                },
            )
            try {
                coordinator.connectDirectLan("http://127.0.0.1:42100", csrfToken = "test", hostName = "Demo-Mac", startSummaryStream = false)
                coordinator.connectionStore.selectHostScope(AgentsHostFilterScope.LocalHost(HOST_ID, "Demo-Mac"))
                coordinator.block()
            } finally {
                coordinator.close()
            }
        }
    }

    private fun AntigravityCoreCoordinator.shownState() =
        connectionState.value.displaySyncState(connectionState.value.selectedHostScope, hostSyncHealthFlow.value)

    private companion object {
        const val HOST_ID = "direct-127.0.0.1"
    }
}
