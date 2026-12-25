package dev.antigravity.shared.domain

import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals

/** Without a relay in between, a computer tells its version only after the handshake. */
class DirectHostVersionTest {
    private val engine = MockEngine { request ->
        val path = request.url.encodedPath
        val body = when {
            path.endsWith("/GetUserStatus") -> """{"serverInfo":{"version":"$VERSION"},"userStatus":{"name":"Alex Demo"}}"""
            path.endsWith("/GetAllCascadeTrajectories") -> """{"trajectorySummaries":{}}"""
            else -> "{}"
        }
        respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
    }

    @Test
    fun theVersionIsShownOnceTheComputerToldItAndStaysOverAReconnect() = runTest {
        withContext(Dispatchers.Default) {
            val storage = InMemoryProjectionStorage()
            val coordinator = AntigravityCoreCoordinator(
                projectionStorage = storage,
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
                coordinator.connect()
                coordinator.refreshUserProfile()
                assertEquals(VERSION, coordinator.connectionState.value.activeHost?.version)
                assertEquals(listOf(VERSION), coordinator.connectionState.value.knownHosts.map { it.version })
                assertEquals(listOf(VERSION), storage.loadKnownHosts().map { it.version }, "The next start knows it too")

                coordinator.connect()
                assertEquals(VERSION, coordinator.connectionState.value.activeHost?.version, "A reconnect must not forget it")
            } finally {
                coordinator.close()
            }
        }
    }

    private suspend fun AntigravityCoreCoordinator.connect() =
        connectDirectLan("http://127.0.0.1:42100", csrfToken = "test", hostName = "demo-mac", startSummaryStream = false)

    private companion object {
        const val VERSION = "v99.1.0-v2"
    }
}
