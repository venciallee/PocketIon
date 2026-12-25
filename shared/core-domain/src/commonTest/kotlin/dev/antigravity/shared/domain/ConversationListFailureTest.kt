package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.RelayInstanceInfo
import dev.antigravity.shared.protocol.RelayInstanceStatus
import dev.antigravity.shared.protocol.HostBusinessSyncState
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConversationListFailureTest {
    private val failed = ConversationSyncState(failedListStartedAtByHostKey = mapOf("host:demo-a" to 1L))
    private val connection = ConnectionState(
        hasPairedBackend = true,
        availableRelayInstances = listOf(relay("demo-a"), relay("demo-b")),
    )

    @Test
    fun onlyTheComputerWithoutItsListIsReported() {
        assertTrue(failed.isListMissing(local("demo-a"), HostBusinessSyncState.STALE, connection))
        assertFalse(failed.isListMissing(local("demo-b"), HostBusinessSyncState.FRESH, connection))
        assertFalse(failed.isListMissing(AgentsHostFilterScope.AntigravityCloud, HostBusinessSyncState.FRESH, connection))
    }

    @Test
    fun allComputersReportsOnlyThoseThatAreConnected() {
        val disconnected = connection.copy(
            availableRelayInstances = listOf(relay("demo-a", RelayInstanceStatus.DISCONNECTED), relay("demo-b")),
        )

        assertTrue(failed.isListMissing(AgentsHostFilterScope.AllHosts, HostBusinessSyncState.FRESH, connection))
        assertFalse(failed.isListMissing(AgentsHostFilterScope.AllHosts, HostBusinessSyncState.FRESH, disconnected))
    }

    @Test
    fun allComputersIncludesTheOneConnectedDirectly() {
        val direct = connection.copy(availableRelayInstances = emptyList(), activeHost = DIRECT_HOST)
        val relayed = direct.copy(activeHost = DIRECT_HOST.copy(channel = RemoteConnectionChannel.CLOUD_RELAY))

        assertTrue(failed.isListMissing(AgentsHostFilterScope.AllHosts, HostBusinessSyncState.STALE, direct))
        assertFalse(failed.isListMissing(AgentsHostFilterScope.AllHosts, HostBusinessSyncState.STALE, relayed))
    }

    @Test
    fun anOfflineComputerOrAnExpiredSignInHasItsOwnNotice() {
        val signedOut = connection.copy(requiresCloudSignIn = true)

        assertFalse(failed.isListMissing(local("demo-a"), HostBusinessSyncState.UNAVAILABLE, connection))
        assertFalse(failed.isListMissing(local("demo-a"), HostBusinessSyncState.STALE, signedOut))
    }

    @Test
    fun aComputerThatIsReconnectingHasItsOwnNotice() {
        assertFalse(failed.isListMissing(local("demo-a"), HostBusinessSyncState.RECONNECTING, connection))
        assertFalse(failed.isListMissing(AgentsHostFilterScope.AllHosts, HostBusinessSyncState.RECONNECTING, connection))
    }

    @Test
    fun aRefreshThatFailsLateDoesNotHideAListThatHasArrivedSince() {
        val arrived = ConversationSyncState().withListOutcome(setOf(HOST_A), emptySet(), startedAtMs = 200L, nowMs = 300L)

        val afterOlderFailure = arrived.withListOutcome(emptySet(), setOf(HOST_A), startedAtMs = 100L, nowMs = 400L)
        val afterNewerFailure = arrived.withListOutcome(emptySet(), setOf(HOST_A), startedAtMs = 350L, nowMs = 400L)

        assertTrue(afterOlderFailure.failedListStartedAtByHostKey.isEmpty())
        assertEquals(mapOf(HOST_A to 350L), afterNewerFailure.failedListStartedAtByHostKey)
        assertEquals(300L, afterNewerFailure.confirmedSyncedAtByHostKey[HOST_A])
    }

    @Test
    fun aDirectlyConnectedComputerRecoversEvenWithoutItsExtraSnapshot() = runTest {
        val isListFailing = MutableStateFlow(true)
        val store = ConversationSyncStore(scope = backgroundScope, projectionStorage = InMemoryProjectionStorage())
        val client = directClient(isListFailing)

        runCatching { store.refreshWorkspacesAndSummaries(client = client, host = DIRECT_HOST) }
        assertEquals(setOf(HOST_A), store.state.value.failedListStartedAtByHostKey.keys)

        isListFailing.value = false
        store.refreshWorkspacesAndSummaries(client = client, host = DIRECT_HOST)
        assertTrue(store.state.value.failedListStartedAtByHostKey.isEmpty(), "The list arrived, but is still called missing")
        assertEquals(listOf("demo-chat-1"), store.state.value.summaries.map { it.cascadeId })
    }

    private fun directClient(isListFailing: MutableStateFlow<Boolean>) = AntigravityKmpRpcClient(
        host = DIRECT_HOST,
        httpClientOverride = HttpClient(
            MockEngine { request ->
                val json = headersOf(HttpHeaders.ContentType, "application/json")
                val path = request.url.encodedPath
                when {
                    path.endsWith("/GetAllCascadeTrajectories") && !isListFailing.value -> respond(LIST, HttpStatusCode.OK, json)
                    path.endsWith("/GetWorkspaceInfos") -> respond("{}", HttpStatusCode.OK, json)
                    else -> respond("{}", HttpStatusCode.InternalServerError, json)
                }
            },
        ),
    )

    private fun local(id: String) = AgentsHostFilterScope.LocalHost(id = id, name = id)

    private fun relay(id: String, status: RelayInstanceStatus = RelayInstanceStatus.CONNECTED) =
        RelayInstanceInfo(uuid = id, name = id, status = status)

    private companion object {
        const val HOST_A = "host:demo-a"
        const val LIST =
            """{"trajectorySummaries":{"demo-chat-1":{"summary":"Demo","stepCount":2,"status":"CASCADE_RUN_STATUS_IDLE"}}}"""
        val DIRECT_HOST = RemoteHostInstance(
            instanceId = "demo-a",
            hostname = "demo-a",
            endpointUrl = "http://127.0.0.1:42100",
            channel = RemoteConnectionChannel.DIRECT_HOST,
            isOnline = true,
        )
    }
}
