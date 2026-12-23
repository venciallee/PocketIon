package dev.antigravity.shared.domain

import dev.antigravity.shared.model.ActionFeedbackTone
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.NoopNetworkReachabilityMonitor
import dev.antigravity.shared.platform.StaticPowerStateProvider
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OfflineHostDeletionDomainTest {

    @Test
    fun deleteOfflineHostCallsDeleteInstancePrunesStateAndRejectsOnlineHost() = runTest {
        withContext(Dispatchers.Default) {
            val deletedIds = mutableListOf<String>()
            var failDelete = false
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["uuid-online",["demo-mac","2.42.0",1],1,[1794406100,0]],["uuid-offline",["demo-pc","2.42.0",1],2,[1794406000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                    path.endsWith("/DeleteInstance") -> {
                        val bodyText = (request.body as? ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
                        if (failDelete) {
                            respond(content = "server error", status = HttpStatusCode.InternalServerError)
                        } else {
                            deletedIds.add(bodyText)
                            respond(
                                content = "[]",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                            )
                        }
                    }
                    path.endsWith("/ProxyCommand") -> respond(
                        content = """["e30=",[["content-type","application/json"]]]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                    else -> respond(content = "{}", status = HttpStatusCode.OK)
                }
            }

            val storage = InMemoryProjectionStorage()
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

            coordinator.restoreSavedSession(startSummaryStream = false)
            assertEquals(2, coordinator.connectionState.value.availableRelayInstances.size)

            // 1. Online host cannot be removed
            assertFailsWith<IllegalStateException> {
                coordinator.deleteOfflineHost("uuid-online")
            }
            assertTrue(deletedIds.isEmpty())

            // 2. Live backend failure must NOT remove the host locally and must tell the user
            failDelete = true
            assertFailsWith<AntigravityRpcError.HttpError> {
                coordinator.deleteOfflineHost("uuid-offline")
            }
            assertTrue(coordinator.connectionState.value.availableRelayInstances.any { it.uuid == "uuid-offline" })
            assertEquals(ActionFeedbackTone.ERROR, coordinator.currentActionFeedback.value?.tone)
            assertTrue(coordinator.connectionState.value.deletingHostIds.isEmpty())

            // 3. Succeeding DeleteInstance removes host from availableRelayInstances, knownHosts, and storage
            failDelete = false
            val deleted = coordinator.deleteOfflineHost("uuid-offline")
            assertTrue(deleted)
            assertEquals(listOf("""["uuid-offline"]"""), deletedIds)
            val stateAfter = coordinator.connectionState.value
            assertFalse(stateAfter.availableRelayInstances.any { it.uuid == "uuid-offline" })
            assertFalse(stateAfter.knownHosts.any { it.instanceId == "uuid-offline" })
            assertFalse(storage.loadKnownHosts().any { it.instanceId == "uuid-offline" })
            assertEquals(listOf("uuid-online"), stateAfter.availableRelayInstances.map { it.uuid })
        }
    }

    @Test
    fun deletingSelectedOfflineHostFallsBackToOnlinePeerWithoutLosingSession() = runTest {
        withContext(Dispatchers.Default) {
            val store = ConnectionDomainStore(
                secretStore = InMemorySecretStore(),
                networkMonitor = NoopNetworkReachabilityMonitor(),
                powerStateProvider = StaticPowerStateProvider(),
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = InMemoryProjectionStorage(),
            )
            val onlineHost = RemoteHostInstance(
                instanceId = "uuid-online",
                hostname = "demo-mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/uuid-online",
                isOnline = true,
            )
            val offlineHost = RemoteHostInstance(
                instanceId = "uuid-offline",
                hostname = "demo-pc",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/uuid-offline",
                isOnline = false,
            )
            store.seedVerificationConnection(
                activeHost = offlineHost,
                knownHosts = listOf(offlineHost, onlineHost),
                isCloudOnline = true,
            )
            store.selectHostScope(AgentsHostFilterScope.LocalHost("uuid-offline", "demo-pc"))

            val deleted = store.deleteOfflineHost("uuid-offline", isVerificationMode = true)
            assertTrue(deleted)
            val after = store.state.value
            assertEquals("uuid-online", after.activeHost?.instanceId)
            assertEquals(AgentsHostFilterScope.LocalHost("uuid-online", "demo-mac"), after.selectedHostScope)
            assertEquals(listOf("uuid-online"), after.knownHosts.map { it.instanceId })
        }
    }

    @Test
    fun deletingOfflineHostPurgesMemoryDiskShardsAndDoesNotResurrectOnColdStart() = runTest {
        withContext(Dispatchers.Default) {
            val storage = InMemoryProjectionStorage()
            val fileScheme = "file" + ":///"
            val cloudScheme = "cloud" + "://"
            val onlineProj = ProjectWorkspace(
                id = "proj-online",
                name = "online-repo",
                pathDisplay = "/demo/online-repo",
                workspaceUri = fileScheme + "demo/online-repo",
                runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
                hostName = "demo-mac",
                activeBranch = "main",
                originInstanceUuid = "uuid-online",
            )
            val offlineProj = ProjectWorkspace(
                id = "proj-offline",
                name = "offline-repo",
                pathDisplay = "/demo/offline-repo",
                workspaceUri = fileScheme + "demo/offline-repo",
                runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
                hostName = "demo-pc",
                activeBranch = "main",
                originInstanceUuid = "uuid-offline",
            )
            val cloudProj = ProjectWorkspace(
                id = "proj-cloud",
                name = "cloud-repo",
                pathDisplay = "cloud-repo",
                workspaceUri = cloudScheme + "cloud-repo",
                runtime = ProjectRuntimeTarget.CLOUD,
                hostName = "Antigravity",
                activeBranch = "main",
            )
            val onlineSum = CascadeSummary(
                cascadeId = "cid-online",
                title = "Online task",
                projectSlug = "online-repo",
                workspaceUri = onlineProj.workspaceUri,
                status = CortexStepStatus.DONE,
                stepCount = 1,
                statusSubtitle = "Done",
                originInstanceUuid = "uuid-online",
                originHostName = "demo-mac",
            )
            val offlineSum = CascadeSummary(
                cascadeId = "cid-offline",
                title = "Offline task",
                projectSlug = "offline-repo",
                workspaceUri = offlineProj.workspaceUri,
                status = CortexStepStatus.DONE,
                stepCount = 1,
                statusSubtitle = "Done",
                originInstanceUuid = "uuid-offline",
                originHostName = "demo-pc",
            )
            val cloudSum = CascadeSummary(
                cascadeId = "cid-cloud",
                title = "Cloud task",
                projectSlug = "cloud-repo",
                workspaceUri = cloudProj.workspaceUri,
                status = CortexStepStatus.DONE,
                stepCount = 1,
                statusSubtitle = "Done",
                isCloud = true,
            )
            storage.saveHostShards(
                listOf(
                    HostProjectionShard(
                        hostKey = "host:uuid-online",
                        instanceId = "uuid-online",
                        hostname = "demo-mac",
                        summaries = listOf(onlineSum),
                        projects = listOf(onlineProj),
                    ),
                    HostProjectionShard(
                        hostKey = "host:uuid-offline",
                        instanceId = "uuid-offline",
                        hostname = "demo-pc",
                        summaries = listOf(offlineSum),
                        projects = listOf(offlineProj),
                    ),
                    HostProjectionShard(
                        hostKey = "cloud",
                        instanceId = null,
                        hostname = "Antigravity",
                        isCloud = true,
                        summaries = listOf(cloudSum),
                        projects = listOf(cloudProj),
                    ),
                ),
            )
            storage.saveSteps(
                "cid-offline",
                listOf(
                    CascadeStep(
                        cascadeId = "cid-offline",
                        stepIndex = 0,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "hello",
                    ),
                ),
            )

            val coordinator = AntigravityCoreCoordinator(
                scope = backgroundScope,
                secretStore = InMemorySecretStore(),
                networkMonitor = NoopNetworkReachabilityMonitor(),
                powerStateProvider = StaticPowerStateProvider(),
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = storage,
            )
            coordinator.isVerificationMode = true
            val relayScheme = "https" + "://"
            val onlineHost = RemoteHostInstance(
                instanceId = "uuid-online",
                hostname = "demo-mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = relayScheme + "antigravity.google.com/r/uuid-online",
                isOnline = true,
            )
            val offlineHost = RemoteHostInstance(
                instanceId = "uuid-offline",
                hostname = "demo-pc",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = relayScheme + "antigravity.google.com/r/uuid-offline",
                isOnline = false,
            )
            coordinator.connectionStore.seedVerificationConnection(
                activeHost = onlineHost,
                knownHosts = listOf(onlineHost, offlineHost),
                isCloudOnline = true,
            )
            coordinator.conversationSyncStore.hydrateFromCache()
            assertTrue(coordinator.conversationSyncStore.state.value.projects.any { it.name == "offline-repo" && it.originInstanceUuid == "uuid-offline" })
            assertTrue(coordinator.conversationSyncStore.state.value.summaries.any { it.cascadeId == "cid-offline" })

            val deleted = coordinator.deleteOfflineHost("uuid-offline")
            assertTrue(deleted)

            // In-memory purge verified
            assertFalse(coordinator.conversationSyncStore.state.value.projects.any { it.originInstanceUuid == "uuid-offline" })
            assertFalse(coordinator.conversationSyncStore.state.value.summaries.any { it.originInstanceUuid == "uuid-offline" })
            assertTrue(coordinator.conversationSyncStore.state.value.projects.any { it.name == "online-repo" && it.originInstanceUuid == "uuid-online" })
            assertTrue(coordinator.conversationSyncStore.state.value.projects.any { it.name == "cloud-repo" && it.runtime == ProjectRuntimeTarget.CLOUD })

            // Disk shard and step cache purge verified
            assertFalse(storage.loadAllHostShards().any { it.hostKey == "host:uuid-offline" })
            assertTrue(storage.loadSteps("cid-offline").isEmpty())

            // Cold-start rehydration on a fresh coordinator must NOT resurrect deleted host data
            val coldCoordinator = AntigravityCoreCoordinator(
                scope = backgroundScope,
                secretStore = InMemorySecretStore(),
                networkMonitor = NoopNetworkReachabilityMonitor(),
                powerStateProvider = StaticPowerStateProvider(),
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = storage,
            )
            coldCoordinator.isVerificationMode = true
            coldCoordinator.conversationSyncStore.hydrateFromCache()
            assertFalse(coldCoordinator.conversationSyncStore.state.value.projects.any { it.originInstanceUuid == "uuid-offline" })
            assertFalse(coldCoordinator.conversationSyncStore.state.value.summaries.any { it.originInstanceUuid == "uuid-offline" })
            assertTrue(coldCoordinator.conversationSyncStore.state.value.projects.any { it.name == "online-repo" && it.originInstanceUuid == "uuid-online" })
            assertTrue(coldCoordinator.conversationSyncStore.state.value.projects.any { it.name == "cloud-repo" && it.runtime == ProjectRuntimeTarget.CLOUD })
        }
    }

    @Test
    fun orphanedCloudRelayHostPrunedWhileRetainedOfflineDirectAndCloudSurvive() = runTest {
        withContext(Dispatchers.Default) {
            val storage = InMemoryProjectionStorage()
            val fileScheme = "file" + ":///"
            val cloudScheme = "cloud" + "://"
            val onlineProj = ProjectWorkspace(id = "p-online", name = "online-repo", pathDisplay = "/demo/online", workspaceUri = fileScheme + "demo/online", runtime = ProjectRuntimeTarget.MAC_BOOK_PRO, hostName = "demo-mac", activeBranch = "main", originInstanceUuid = "uuid-online")
            val offlineProj = ProjectWorkspace(id = "p-offline", name = "offline-repo", pathDisplay = "/demo/offline", workspaceUri = fileScheme + "demo/offline", runtime = ProjectRuntimeTarget.MAC_BOOK_PRO, hostName = "demo-pc", activeBranch = "main", originInstanceUuid = "uuid-offline")
            val orphanProj = ProjectWorkspace(id = "p-orphan", name = "orphan-repo", pathDisplay = "/demo/orphan", workspaceUri = fileScheme + "demo/orphan", runtime = ProjectRuntimeTarget.MAC_BOOK_PRO, hostName = "demo-orphan", activeBranch = "main", originInstanceUuid = "uuid-orphan")
            val directProj = ProjectWorkspace(id = "p-direct", name = "lan-repo", pathDisplay = "/demo/lan", workspaceUri = fileScheme + "demo/lan", runtime = ProjectRuntimeTarget.MAC_BOOK_PRO, hostName = "demo-lan", activeBranch = "main", originInstanceUuid = "direct-demo-lan")
            val cloudProj = ProjectWorkspace(id = "p-cloud", name = "cloud-repo", pathDisplay = "cloud-repo", workspaceUri = cloudScheme + "cloud-repo", runtime = ProjectRuntimeTarget.CLOUD, hostName = "Antigravity", activeBranch = "main")

            val offlineSum = CascadeSummary(cascadeId = "c-offline", title = "Offline retained", projectSlug = "offline-repo", workspaceUri = offlineProj.workspaceUri, status = CortexStepStatus.DONE, stepCount = 1, statusSubtitle = "Done", originInstanceUuid = "uuid-offline", originHostName = "demo-pc")
            val orphanSum = CascadeSummary(cascadeId = "c-orphan", title = "Orphan stale", projectSlug = "orphan-repo", workspaceUri = orphanProj.workspaceUri, status = CortexStepStatus.DONE, stepCount = 1, statusSubtitle = "Done", originInstanceUuid = "uuid-orphan", originHostName = "demo-orphan")
            val directSum = CascadeSummary(cascadeId = "c-direct", title = "LAN retained", projectSlug = "lan-repo", workspaceUri = directProj.workspaceUri, status = CortexStepStatus.DONE, stepCount = 1, statusSubtitle = "Done", originInstanceUuid = "direct-demo-lan", originHostName = "demo-lan")
            val cloudSum = CascadeSummary(cascadeId = "c-cloud", title = "Cloud retained", projectSlug = "cloud-repo", workspaceUri = cloudProj.workspaceUri, status = CortexStepStatus.DONE, stepCount = 1, statusSubtitle = "Done", isCloud = true)

            storage.saveHostShards(
                listOf(
                    HostProjectionShard(hostKey = "host:uuid-online", instanceId = "uuid-online", hostname = "demo-mac", summaries = emptyList(), projects = listOf(onlineProj)),
                    HostProjectionShard(hostKey = "host:uuid-offline", instanceId = "uuid-offline", hostname = "demo-pc", summaries = listOf(offlineSum), projects = listOf(offlineProj)),
                    HostProjectionShard(hostKey = "host:uuid-orphan", instanceId = "uuid-orphan", hostname = "demo-orphan", summaries = listOf(orphanSum), projects = listOf(orphanProj)),
                    HostProjectionShard(hostKey = "host:direct-demo-lan", instanceId = "direct-demo-lan", hostname = "demo-lan", summaries = listOf(directSum), projects = listOf(directProj)),
                    HostProjectionShard(hostKey = "cloud", instanceId = null, hostname = "Antigravity", isCloud = true, summaries = listOf(cloudSum), projects = listOf(cloudProj)),
                ),
            )

            val syncStore = ConversationSyncStore(
                scope = backgroundScope,
                projectionStorage = storage,
            )
            syncStore.hydrateFromCache()

            // Authoritative ListInstances includes online + disconnected offline host, omits uuid-orphan
            val pruned = syncStore.pruneOrphanedCloudRelayHosts(
                authoritativeRelayUuids = setOf("uuid-online", "uuid-offline"),
                authoritativeRelayHostnames = setOf("demo-mac", "demo-pc"),
                activeDirectHostIds = setOf("direct-demo-lan"),
                activeDirectHostnames = setOf("demo-lan"),
            )

            assertEquals(setOf("uuid-orphan"), pruned.purgedInstanceUuids)
            assertEquals(setOf("c-orphan"), pruned.purgedCascadeIds)

            val state = syncStore.state.value
            assertFalse(state.projects.any { it.id == "p-orphan" })
            assertFalse(state.summaries.any { it.cascadeId == "c-orphan" })

            // Retained online, retained offline (disconnected), Direct LAN, and Cloud all survive
            assertTrue(state.projects.any { it.name == "online-repo" && it.originInstanceUuid == "uuid-online" })
            assertTrue(state.projects.any { it.name == "offline-repo" && it.originInstanceUuid == "uuid-offline" })
            assertTrue(state.summaries.any { it.cascadeId == "c-offline" })
            assertTrue(state.projects.any { it.name == "lan-repo" && it.originInstanceUuid == "direct-demo-lan" })
            assertTrue(state.summaries.any { it.cascadeId == "c-direct" })
            assertTrue(state.projects.any { it.name == "cloud-repo" && it.runtime == ProjectRuntimeTarget.CLOUD })
            assertTrue(state.summaries.any { it.cascadeId == "c-cloud" })

            val shardsAfter = storage.loadAllHostShards()
            assertFalse(shardsAfter.any { it.hostKey == "host:uuid-orphan" })
            assertTrue(shardsAfter.any { it.hostKey == "host:uuid-offline" })
            assertTrue(shardsAfter.any { it.hostKey == "host:direct-demo-lan" })
            assertTrue(shardsAfter.any { it.hostKey == "cloud" })
        }
    }
}
