package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.HostBusinessSyncState
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import okio.ByteString.Companion.toByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Asking one computer whether it is back must never make it the target of what the user does on another one. */
class ReconnectKeepsSelectedHostTest {

    private val dropped = "host-dropped"
    private val chosen = "host-chosen"
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json+protobuf")

    /** The host list goes on saying that both computers are online, as it did when the tunnel dropped for two seconds. */
    private inner class TwoHostRelay {
        val isDroppedHostUp = MutableStateFlow(true)
        val asksToDroppedHost = MutableStateFlow(0)

        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            val body = (request.body as? ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
            when {
                path.endsWith("/ListInstances") -> respond(
                    """[[["$dropped",["Desk-A","2.35.0",true],1,[1740000000,0]],["$chosen",["Desk-B","2.35.0",true],1,[1740000000,0]]],5]""",
                    HttpStatusCode.OK, jsonHeaders,
                )
                path.endsWith("/ProxyCommand") -> {
                    val isDropped = ((json.parseToJsonElement(body) as JsonArray)[0] as JsonPrimitive).content == dropped
                    if (isDropped) asksToDroppedHost.update { it + 1 }
                    if (isDropped && !isDroppedHostUp.value) {
                        respond("""[9,"instance not registered"]""", HttpStatusCode.BadRequest, jsonHeaders)
                    } else {
                        val answer = """{"workspaceInfos":[],"trajectorySummaries":{}}""".encodeToByteArray().toByteString().base64()
                        respond("""["$answer",[["content-type","application/json"]]]""", HttpStatusCode.OK, jsonHeaders)
                    }
                }
                else -> respond("", HttpStatusCode.NotFound)
            }
        }
    }

    private fun coordinatorFor(relay: TwoHostRelay) = AntigravityCoreCoordinator(
        autoPreloadConversations = false,
        enableForegroundHeartbeatLoop = false,
        enablePostConnectHydration = false,
        clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
            AntigravityKmpRpcClient(
                host = host, csrfToken = csrf, sessionCookie = cookie, authUser = authUser, resolvedInstanceUuid = resolvedUuid,
                relayApiKey = relayApiKey, tlsConfig = tlsConfig, httpClientOverride = HttpClient(relay.engine),
            )
        },
    )

    private suspend fun AntigravityCoreCoordinator.connectToDroppedHost() {
        connectCloudRelay(
            relayUrlString = "https://antigravity.google.com/r/$dropped",
            sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
            strictTargetMatch = false,
            startSummaryStream = false,
        )
        connectionStore.selectHostScope(AgentsHostFilterScope.LocalHost(dropped, "Desk-A"))
    }

    private suspend fun AntigravityCoreCoordinator.switchToChosenHost() {
        selectHostScope(AgentsHostFilterScope.LocalHost(chosen, "Desk-B"))
        withTimeout(10_000L) { while (targetOfNextCall() != chosen) delay(20L) }
    }

    private suspend fun AntigravityCoreCoordinator.targetOfNextCall() = connectionStore.activeClient()?.currentResolvedInstanceUuid()

    private fun AntigravityCoreCoordinator.stateOf(hostId: String, name: String) =
        connectionState.value.displaySyncState(AgentsHostFilterScope.LocalHost(hostId, name), hostSyncHealthFlow.value)

    @Test
    fun hostTheUserLeftIsAskedWithoutBecomingTheTargetAgain() = runTest {
        withContext(Dispatchers.Default) {
            val relay = TwoHostRelay()
            val coordinator = coordinatorFor(relay)
            try {
                coordinator.connectToDroppedHost()
                relay.isDroppedHostUp.value = false
                coordinator.hostSyncHealthTracker.recordSyncFailure(dropped, reason = "tunnel-unavailable", isTunnelUnavailable = true)
                coordinator.switchToChosenHost()
                val asksBefore = relay.asksToDroppedHost.value

                withTimeout(15_000L) { relay.asksToDroppedHost.first { it >= asksBefore + 2 } }
                assertEquals(HostBusinessSyncState.RECONNECTING, coordinator.stateOf(dropped, "Desk-A"))
                assertEquals(chosen, coordinator.targetOfNextCall())

                relay.isDroppedHostUp.value = true
                withTimeout(20_000L) { coordinator.hostSyncHealthFlow.first { it[dropped]?.reconnecting == false } }
                assertTrue(!coordinator.stateOf(dropped, "Desk-A").isConnectionLost, "It answered, so it is not offline")
                assertEquals(chosen, coordinator.targetOfNextCall())
                assertEquals(chosen, coordinator.connectionState.value.activeHost?.instanceId)
            } finally {
                coordinator.close()
            }
        }
    }
}
