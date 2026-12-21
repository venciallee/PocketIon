package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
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
import kotlin.test.assertNotNull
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

            // 2. Live backend failure must NOT remove the host locally and must surface errorText
            failDelete = true
            assertFailsWith<AntigravityRpcError.HttpError> {
                coordinator.deleteOfflineHost("uuid-offline")
            }
            assertTrue(coordinator.connectionState.value.availableRelayInstances.any { it.uuid == "uuid-offline" })
            assertNotNull(coordinator.connectionState.value.errorText)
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
}
