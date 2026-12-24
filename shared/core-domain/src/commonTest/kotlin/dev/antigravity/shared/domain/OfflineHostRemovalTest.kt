package dev.antigravity.shared.domain

import dev.antigravity.shared.model.ActionFeedbackTone
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.RelayInstanceInfo
import dev.antigravity.shared.protocol.RelayInstanceStatus
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Removing an offline computer must stick, and a removal that fails must say so. */
class OfflineHostRemovalTest {

    private class Relay {
        val secrets = InMemorySecretStore()
        val deleteStatus = MutableStateFlow(HttpStatusCode.OK)
        val listStatus = MutableStateFlow(HttpStatusCode.OK)

        /** While set, `ListInstances` has read the old list but its answer is still on the way. */
        val heldList = MutableStateFlow<CompletableDeferred<Unit>?>(null)
        val listsOnTheWay = MutableStateFlow(0)

        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            val json = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            when {
                path.endsWith("/ListInstances") -> {
                    heldList.value?.let { held ->
                        listsOnTheWay.value += 1
                        held.await()
                    }
                    respond(OLD_LIST, listStatus.value, json)
                }
                path.endsWith("/DeleteInstance") -> respond("[]", deleteStatus.value, json)
                path.endsWith("/ProxyCommand") ->
                    respond("""["e30=",[["content-type","application/json"]]]""", HttpStatusCode.OK, json)
                else -> respond("{}", HttpStatusCode.OK)
            }
        }
    }

    /** A fresh handshake, as on launch. Connecting strips the cookie from the saved session, so save it again. */
    private suspend fun Relay.connectFromSavedSession(coordinator: AntigravityCoreCoordinator, id: String, name: String) {
        secrets.saveCredentials(savedSession(id, name))
        coordinator.restoreSavedSession(startSummaryStream = false)
    }

    private fun withConnectedCoordinator(
        block: suspend (AntigravityCoreCoordinator, Relay, InMemoryProjectionStorage) -> Unit,
    ) = runTest {
        withContext(Dispatchers.Default) {
            val relay = Relay()
            val storage = InMemoryProjectionStorage()
            storage.saveHostShards(listOf(offlineShard))
            val coordinator = AntigravityCoreCoordinator(
                secretStore = relay.secrets,
                projectionStorage = storage,
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
                clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                    AntigravityKmpRpcClient(
                        host = host,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = authUser,
                        resolvedInstanceUuid = resolvedUuid,
                        relayApiKey = relayApiKey,
                        tlsConfig = tlsConfig,
                        httpClientOverride = HttpClient(relay.engine),
                    )
                },
            )
            coordinator.actionFeedbackAutoDismissEnabled = false
            try {
                coordinator.hydrateOfflineCache()
                relay.connectFromSavedSession(coordinator, id = "uuid-online", name = "demo-mac")
                assertTrue(coordinator.lists("uuid-offline"))
                assertTrue(coordinator.conversationSyncStore.state.value.projects.any { it.id == "offline-repo" })
                block(coordinator, relay, storage)
            } finally {
                relay.heldList.value?.complete(Unit)
                coordinator.close()
            }
        }
    }

    private fun AntigravityCoreCoordinator.lists(id: String): Boolean {
        val conn = connectionState.value
        return conn.availableRelayInstances.any { it.uuid == id } || conn.knownHosts.any { it.instanceId == id }
    }

    private fun assertRemovalSurvivesLateList(refresh: suspend (AntigravityCoreCoordinator, Relay) -> Unit) =
        withConnectedCoordinator { coordinator, relay, storage ->
            val held = CompletableDeferred<Unit>()
            relay.heldList.value = held
            coroutineScope {
                val lateRefresh = async { refresh(coordinator, relay) }
                withTimeout(10_000) { relay.listsOnTheWay.first { it > 0 } }

                assertTrue(coordinator.deleteOfflineHost("uuid-offline"))
                held.complete(Unit)
                lateRefresh.await()
            }

            assertFalse(coordinator.lists("uuid-offline"), "A list requested before the removal brought it back")
            assertFalse(storage.loadKnownHosts().any { it.instanceId == "uuid-offline" })
            assertFalse(storage.loadAllHostShards().any { it.instanceId == "uuid-offline" })
            val synced = coordinator.conversationSyncStore.state.value
            assertFalse(synced.projects.any { it.originInstanceUuid == "uuid-offline" })
            assertFalse(synced.summaries.any { it.originInstanceUuid == "uuid-offline" })
            assertTrue(coordinator.lists("uuid-online"))
        }

    @Test
    fun hostRefreshAlreadyRunningDoesNotBringARemovedComputerBack() =
        assertRemovalSurvivesLateList { coordinator, _ -> coordinator.refreshAvailableRelayHosts(verifyEndToEnd = false) }

    @Test
    fun fullSyncAlreadyRunningDoesNotBringARemovedComputerBack() =
        assertRemovalSurvivesLateList { coordinator, _ -> coordinator.refreshWorkspacesAndSummaries(skipRelayListRefresh = false) }

    @Test
    fun reconnectAlreadyRunningDoesNotBringARemovedComputerBack() =
        assertRemovalSurvivesLateList { coordinator, _ -> coordinator.reconnectNow() }

    @Test
    fun newConnectionAlreadyRunningDoesNotBringARemovedComputerBack() =
        assertRemovalSurvivesLateList { coordinator, relay ->
            relay.connectFromSavedSession(coordinator, id = "uuid-online", name = "demo-mac")
        }

    @Test
    fun newConnectionToTheRemovedComputerEndsOnAnotherOne() =
        assertRemovalSurvivesLateList { coordinator, relay ->
            relay.connectFromSavedSession(coordinator, id = "uuid-offline", name = "demo-pc")
            assertEquals("uuid-online", coordinator.connectionState.value.activeHost?.instanceId)
        }

    @Test
    fun newConnectionThatFailsDoesNotReturnToTheRemovedComputer() = withConnectedCoordinator { coordinator, relay, _ ->
        val held = CompletableDeferred<Unit>()
        relay.heldList.value = held
        coroutineScope {
            val failing = async {
                runCatching { relay.connectFromSavedSession(coordinator, id = "uuid-offline", name = "demo-pc") }
            }
            withTimeout(10_000) { relay.listsOnTheWay.first { it > 0 } }

            assertTrue(coordinator.deleteOfflineHost("uuid-offline"))
            relay.listStatus.value = HttpStatusCode.InternalServerError
            held.complete(Unit)
            assertTrue(failing.await().isFailure)
        }

        assertEquals("uuid-online", coordinator.connectionState.value.activeHost?.instanceId)
        assertFalse(coordinator.lists("uuid-offline"))
    }

    /** The removal dialog promises this. */
    @Test
    fun removedComputerReturnsWhenRemoteControlIsTurnedBackOn() = withConnectedCoordinator { coordinator, _, _ ->
        assertTrue(coordinator.deleteOfflineHost("uuid-offline"))

        coordinator.connectionStore.syncRelayInstances(roster(RelayInstanceStatus.CONNECTED))
        assertTrue(coordinator.lists("uuid-offline"))

        coordinator.connectionStore.syncRelayInstances(roster(RelayInstanceStatus.DISCONNECTED))
        assertTrue(coordinator.lists("uuid-offline"), "It is a normal offline computer again")
    }

    @Test
    fun removedComputerReturnsWhenTheUserPairsItAgain() = withConnectedCoordinator { coordinator, relay, _ ->
        assertTrue(coordinator.deleteOfflineHost("uuid-offline"))

        val again = savedSession(id = "uuid-offline", name = "demo-pc")
        runCatching {
            coordinator.connectCloudRelay(
                relayUrlString = again.endpointUrlString,
                sessionCookie = again.sessionCookie.orEmpty(),
                authUser = again.authUser,
                resolvedInstanceUuid = again.resolvedInstanceUuid,
                relayApiKey = again.relayApiKey,
                hostName = again.hostname,
                startSummaryStream = false,
            )
        }

        assertTrue(coordinator.lists("uuid-offline"))
    }

    @Test
    fun failedRemovalSaysWhyAndASyncDoesNotHideIt() = withConnectedCoordinator { coordinator, relay, _ ->
        relay.deleteStatus.value = HttpStatusCode.InternalServerError

        assertFailsWith<AntigravityRpcError.HttpError> { coordinator.deleteOfflineHost("uuid-offline") }
        coordinator.connectionStore.syncRelayInstances(roster(RelayInstanceStatus.DISCONNECTED), cloudSucceeded = true)

        val feedback = assertNotNull(coordinator.currentActionFeedback.value)
        assertEquals(ActionFeedbackTone.ERROR, feedback.tone)
        assertEquals("Couldn't remove demo-pc · Google returned an error (500)", feedback.textEn)
        assertEquals("移除 demo-pc 失败 · Google 服务返回错误（500）", feedback.textZh)
        assertTrue(coordinator.lists("uuid-offline"))
        assertNull(coordinator.connectionState.value.errorText, "The connection itself is fine")

        relay.deleteStatus.value = HttpStatusCode.OK
        coordinator.invokeCurrentActionFeedbackAction()
        withTimeout(10_000) {
            coordinator.connectionState.first { conn -> conn.availableRelayInstances.none { it.uuid == "uuid-offline" } }
        }
        assertNull(coordinator.currentActionFeedback.value)
    }

    @Test
    fun expiredSignInAsksForSignInInsteadOfRetry() = withConnectedCoordinator { coordinator, relay, _ ->
        relay.deleteStatus.value = HttpStatusCode.Unauthorized

        assertFailsWith<AntigravityRpcError.Unauthorized> { coordinator.deleteOfflineHost("uuid-offline") }

        val feedback = assertNotNull(coordinator.currentActionFeedback.value)
        assertEquals("Couldn't remove demo-pc · Google sign-in expired", feedback.textEn)
        assertNull(feedback.action)
        assertTrue(coordinator.lists("uuid-offline"))
    }

    @Test
    fun computerThatCameOnlineMeanwhileIsKeptAndExplained() = withConnectedCoordinator { coordinator, _, _ ->
        assertFailsWith<IllegalStateException> { coordinator.deleteOfflineHost("uuid-online") }

        val feedback = assertNotNull(coordinator.currentActionFeedback.value)
        assertEquals("Couldn't remove demo-mac · Turn off Remote Control on it first", feedback.textEn)
        assertNull(feedback.action)
        assertTrue(coordinator.lists("uuid-online"))
    }

    private val offlineShard = HostProjectionShard(
        hostKey = "host:uuid-offline",
        instanceId = "uuid-offline",
        hostname = "demo-pc",
        summaries = listOf(
            CascadeSummary(
                cascadeId = "cid-offline",
                title = "Offline task",
                projectSlug = "offline-repo",
                workspaceUri = "file:///demo/offline-repo",
                status = CortexStepStatus.DONE,
                stepCount = 1,
                statusSubtitle = "Done",
                originInstanceUuid = "uuid-offline",
                originHostName = "demo-pc",
            ),
        ),
        projects = listOf(
            ProjectWorkspace(
                id = "offline-repo",
                name = "offline-repo",
                pathDisplay = "/demo/offline-repo",
                workspaceUri = "file:///demo/offline-repo",
                runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
                hostName = "demo-pc",
                originInstanceUuid = "uuid-offline",
            ),
        ),
    )

    private fun savedSession(id: String, name: String) = SavedBackendCredentials(
        endpointUrlString = "https://antigravity.google.com/r/$id",
        channel = RemoteConnectionChannel.CLOUD_RELAY,
        hostname = name,
        sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
        authUser = "0",
        resolvedInstanceUuid = id,
        relayApiKey = "AI" + "zaSyTESTHOSTREMOVAL0000000000000000",
    )

    private fun roster(offlineStatus: RelayInstanceStatus) = listOf(
        RelayInstanceInfo(uuid = "uuid-online", name = "demo-mac", status = RelayInstanceStatus.CONNECTED),
        RelayInstanceInfo(uuid = "uuid-offline", name = "demo-pc", status = offlineStatus),
    )

    private companion object {
        const val OLD_LIST =
            """[[["uuid-online",["demo-mac","2.42.0",1],1,[1794406100,0]],["uuid-offline",["demo-pc","2.42.0",1],2,[1794406000,0]]],5]"""
    }
}
