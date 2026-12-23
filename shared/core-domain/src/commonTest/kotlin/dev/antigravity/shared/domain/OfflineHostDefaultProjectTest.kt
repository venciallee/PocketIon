package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.RelayInstanceInfo
import dev.antigravity.shared.protocol.RelayInstanceStatus
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The composer's default project must land on a computer that can take work, and a paired direct
 * (LAN) computer that is gone must be removable. Neither may touch a project the user picked.
 */
class OfflineHostDefaultProjectTest {

    private val directHost = RemoteHostInstance(
        instanceId = "direct-127.0.0.1",
        hostname = "demo-lan",
        channel = RemoteConnectionChannel.DIRECT_HOST,
        endpointUrl = "http://127.0.0.1:18799",
        isOnline = false,
    )
    private val relayHost = RemoteHostInstance(
        instanceId = "uuid-online",
        hostname = "demo-mac",
        channel = RemoteConnectionChannel.CLOUD_RELAY,
        endpointUrl = "https://antigravity.google.com/r/uuid-online",
        isOnline = true,
    )

    /** Cached before origin ids existed: only the host name ties it to its computer. */
    private val offlineProject = ProjectWorkspace(
        id = "lan-repo",
        name = "lan-repo",
        pathDisplay = "/demo/lan-repo",
        workspaceUri = "file:///demo/lan-repo",
        runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
        hostName = "demo-lan",
    )
    private val onlineProject = ProjectWorkspace(
        id = "online-repo",
        name = "online-repo",
        pathDisplay = "/demo/online-repo",
        workspaceUri = "file:///demo/online-repo",
        runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
        hostName = "demo-mac",
        originInstanceUuid = "uuid-online",
    )

    private suspend fun AntigravityCoreCoordinator.seedHosts(relayStatus: RelayInstanceStatus) {
        val online = relayStatus.isReachable
        connectionStore.seedVerificationConnection(
            activeHost = relayHost.copy(isOnline = online),
            knownHosts = listOf(directHost, relayHost.copy(isOnline = online)),
            isCloudOnline = online,
        )
        connectionStore.syncRelayInstances(
            instances = listOf(RelayInstanceInfo(uuid = "uuid-online", name = "demo-mac", status = relayStatus)),
            latencyMs = 12,
            cloudSucceeded = online,
        )
    }

    private fun AntigravityCoreCoordinator.seedProjects(vararg projects: ProjectWorkspace) {
        conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = projects.toList(),
            summaries = emptyList(),
        )
    }

    private val AntigravityCoreCoordinator.selectedProjectId: String
        get() = workspaceStore.state.value.selectedProjectId

    private fun withCoordinator(block: suspend AntigravityCoreCoordinator.() -> Unit) = runTest {
        withContext(Dispatchers.Default) {
            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
            )
            try {
                coordinator.block()
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun allHostsDefaultSkipsProjectOnOfflineHost() = withCoordinator {
        seedHosts(RelayInstanceStatus.CONNECTED)
        seedProjects(offlineProject, onlineProject)

        reconcileSelectedProjectForScope(AgentsHostFilterScope.AllHosts)

        assertEquals(onlineProject.id, selectedProjectId)
        assertTrue(workspaceStore.isUsingFallbackProjectSelection())
    }

    @Test
    fun allHostsDefaultStaysEmptyUntilOnlineHostDeliversAProject() = withCoordinator {
        seedHosts(RelayInstanceStatus.CONNECTED)
        seedProjects(offlineProject)
        reconcileSelectedProjectForScope(AgentsHostFilterScope.AllHosts)
        assertEquals("", selectedProjectId, "An offline computer's project must not stand in for the online one")

        seedProjects(offlineProject, onlineProject)
        reconcileSelectedProjectForScope(AgentsHostFilterScope.AllHosts)
        assertEquals(onlineProject.id, selectedProjectId)
    }

    @Test
    fun cachedDefaultMovesToOnlineHostOnceItIsReachable() = withCoordinator {
        seedHosts(RelayInstanceStatus.DISCONNECTED)
        seedProjects(offlineProject, onlineProject)
        reconcileSelectedProjectForScope(AgentsHostFilterScope.AllHosts)
        assertEquals(offlineProject.id, selectedProjectId, "With every host offline the cached default still shows")

        seedHosts(RelayInstanceStatus.CONNECTED)
        reconcileSelectedProjectForScope(AgentsHostFilterScope.AllHosts)
        assertEquals(onlineProject.id, selectedProjectId)
    }

    @Test
    fun projectTheUserPickedSurvivesItsHostBeingOffline() = withCoordinator {
        seedHosts(RelayInstanceStatus.CONNECTED)
        seedProjects(offlineProject, onlineProject)
        selectProjectForCurrentScope(offlineProject.id)

        reconcileSelectedProjectForScope(AgentsHostFilterScope.AllHosts)

        assertEquals(offlineProject.id, selectedProjectId)
        assertFalse(workspaceStore.isUsingFallbackProjectSelection())
    }

    @Test
    fun singleHostScopeStillDefaultsToThatOfflineHost() = withCoordinator {
        seedHosts(RelayInstanceStatus.CONNECTED)
        seedProjects(offlineProject, onlineProject)

        reconcileSelectedProjectForScope(AgentsHostFilterScope.LocalHost(directHost.instanceId, directHost.hostname))

        assertEquals(offlineProject.id, selectedProjectId)
    }

    /** The direct computer in use is the saved session itself; leaving it is "Sign Out & Disconnect". */
    @Test
    fun directHostInUseCannotBeRemoved() = runTest {
        val storage = InMemoryProjectionStorage()
        storage.saveKnownHosts(listOf(directHost, relayHost))
        val inUse = ConnectionState(
            hasPairedBackend = true,
            activeHost = directHost,
            knownHosts = listOf(directHost, relayHost),
        )
        val coordinator = makeCoordinator(InMemorySecretStore(), storage)
        val store = coordinator.connectionStore
        store.seedVerificationConnection(activeHost = directHost, knownHosts = listOf(directHost, relayHost))

        assertFalse(inUse.canRemoveOfflineHost(directHost.instanceId))
        assertTrue(inUse.copy(activeHost = relayHost).canRemoveOfflineHost(directHost.instanceId))
        assertFailsWith<IllegalStateException> { store.deleteOfflineHost(directHost.instanceId) }
        assertTrue(store.state.value.knownHosts.any { it.instanceId == directHost.instanceId })
        coordinator.close()
    }

    @Test
    fun removedDirectHostDoesNotReturnOnNextLaunch() = runTest {
        val storage = InMemoryProjectionStorage()
        storage.saveKnownHosts(listOf(directHost, relayHost))
        val secrets = InMemorySecretStore()
        secrets.saveCredentials(
            SavedBackendCredentials(
                endpointUrlString = "http://127.0.0.1:18799",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                hostname = "demo-lan",
                csrfToken = "demo-token",
            ),
        )
        val coordinator = makeCoordinator(secrets, storage)
        val store = coordinator.connectionStore
        store.seedVerificationConnection(activeHost = relayHost, knownHosts = listOf(directHost, relayHost))

        assertTrue(store.deleteOfflineHost(directHost.instanceId))

        assertNull(secrets.loadCredentials(), "The next launch would reconnect to the removed computer")
        coordinator.close()
    }

    private fun makeCoordinator(secrets: InMemorySecretStore, storage: InMemoryProjectionStorage) =
        AntigravityCoreCoordinator(
            secretStore = secrets,
            projectionStorage = storage,
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )

    @Test
    fun removingDirectHostNeverCallsTheAccountRelay() = runTest {
        withContext(Dispatchers.Default) {
            val deleteCalls = mutableListOf<String>()
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val json = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                when {
                    path.endsWith("/ListInstances") -> respond(
                        """[[["uuid-online",["demo-mac","2.42.0",1],1,[1794406100,0]]],5]""", HttpStatusCode.OK, json,
                    )
                    path.endsWith("/DeleteInstance") -> {
                        deleteCalls.add(path)
                        respond("bad instance id", HttpStatusCode.BadRequest)
                    }
                    path.endsWith("/ProxyCommand") -> respond(
                        """["e30=",[["content-type","application/json"]]]""", HttpStatusCode.OK, json,
                    )
                    else -> respond("{}", HttpStatusCode.OK)
                }
            }
            val storage = InMemoryProjectionStorage()
            storage.saveKnownHosts(listOf(directHost, relayHost))
            storage.saveHostShards(
                listOf(
                    HostProjectionShard(
                        hostKey = "host:demo-lan",
                        instanceId = null,
                        hostname = "demo-lan",
                        projects = listOf(offlineProject),
                    ),
                ),
            )
            val secrets = InMemorySecretStore()
            secrets.saveCredentials(
                SavedBackendCredentials(
                    endpointUrlString = "https://antigravity.google.com/r/uuid-online",
                    channel = RemoteConnectionChannel.CLOUD_RELAY,
                    hostname = "demo-mac",
                    sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                    authUser = "0",
                    resolvedInstanceUuid = "uuid-online",
                    relayApiKey = "AI" + "zaSyTESTDOMAINDELETE0000000000000000",
                ),
            )
            val coordinator = AntigravityCoreCoordinator(
                secretStore = secrets,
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
                        httpClientOverride = HttpClient(engine),
                    )
                },
            )
            try {
                coordinator.restoreSavedSession(startSummaryStream = false)
                assertTrue(coordinator.connectionState.value.knownHosts.any { it.instanceId == directHost.instanceId })

                // Android path
                assertTrue(coordinator.deleteOfflineHost(directHost.instanceId))
                // iOS bridge path, including a host this engine has already forgotten
                coordinator.deleteRelayInstance(directHost.instanceId)

                assertEquals(emptyList(), deleteCalls)
                assertFalse(coordinator.connectionState.value.knownHosts.any { it.instanceId == directHost.instanceId })
                assertFalse(storage.loadKnownHosts().any { it.instanceId == directHost.instanceId })
                assertFalse(storage.loadAllHostShards().any { it.hostKey == "host:demo-lan" })
                assertEquals(RemoteConnectionChannel.CLOUD_RELAY, secrets.loadCredentials()?.channel)
            } finally {
                coordinator.close()
            }
        }
    }
}
