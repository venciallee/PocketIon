package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.platform.SecretStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** The launch picture lies over Home until the coordinator says that what is stored on the phone is read. */
class LaunchDataReadyTest {
    private val hostId = "00000000-0000-0000-0000-000000000010"
    private val host = RemoteHostInstance(
        instanceId = hostId,
        hostname = "demo-mac",
        endpointUrl = "https://antigravity.google.com/r/$hostId",
    )

    private suspend fun filledStorage() = InMemoryProjectionStorage().apply {
        saveKnownHosts(listOf(host))
        saveHostShards(
            listOf(
                HostProjectionShard(
                    hostKey = "host:$hostId",
                    instanceId = hostId,
                    hostname = "demo-mac",
                    summaries = listOf(
                        CascadeSummary(
                            cascadeId = "chat-1",
                            title = "Fix the build",
                            projectSlug = "SampleApp",
                            workspaceUri = "file:///demo/SampleApp",
                            status = CortexStepStatus.DONE,
                            stepCount = 1,
                            isUnread = true,
                            originInstanceUuid = hostId,
                            originHostName = "demo-mac",
                        ),
                    ),
                    projects = listOf(
                        ProjectWorkspace(
                            id = "repo-1",
                            name = "SampleApp",
                            pathDisplay = "~/SampleApp",
                            workspaceUri = "file:///demo/SampleApp",
                            hostName = "demo-mac",
                            originInstanceUuid = hostId,
                        ),
                    ),
                ),
            ),
        )
    }

    private suspend fun savedSecrets() = InMemorySecretStore().apply {
        saveCredentials(
            SavedBackendCredentials(
                endpointUrlString = "https://antigravity.google.com/r/$hostId",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                hostname = "demo-mac",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                authUser = "0",
                resolvedInstanceUuid = hostId,
                relayApiKey = "AI" + "zaSyLAUNCHDATATEST0000000000000000000",
            ),
        )
    }

    private fun withCoordinator(
        secrets: suspend () -> SecretStore,
        storage: suspend () -> ProjectionStoragePort,
        engine: MockEngine = MockEngine { respond("{}", HttpStatusCode.ServiceUnavailable) },
        block: suspend CoroutineScope.(AntigravityCoreCoordinator) -> Unit,
    ) = runTest {
        withContext(Dispatchers.Default) {
            val coordinator = AntigravityCoreCoordinator(
                secretStore = secrets(),
                projectionStorage = storage(),
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
                clientFactory = { h, csrf, cookie, authUser, uuid, key, tls ->
                    AntigravityKmpRpcClient(
                        host = h,
                        csrfToken = csrf,
                        sessionCookie = cookie,
                        authUser = authUser,
                        resolvedInstanceUuid = uuid,
                        relayApiKey = key,
                        tlsConfig = tls,
                        httpClientOverride = HttpClient(engine),
                    )
                },
            )
            try {
                block(coordinator)
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun aPhoneWithoutAComputerIsReadyWithoutCredentials() =
        withCoordinator({ InMemorySecretStore() }, { InMemoryProjectionStorage() }) { coordinator ->
            assertFalse(coordinator.isLaunchDataReady.value)
            coordinator.hydrateOfflineCache()
            assertFalse(coordinator.isLaunchDataReady.value, "The computers are not read yet")
            assertEquals(null, coordinator.restoreSavedSession())
            assertTrue(coordinator.isLaunchDataReady.value)
        }

    @Test
    fun theTwoHalvesMayComeInAnyOrder() =
        withCoordinator({ InMemorySecretStore() }, { InMemoryProjectionStorage() }) { coordinator ->
            coordinator.restoreSavedSession()
            assertFalse(coordinator.isLaunchDataReady.value, "The cache is not read yet")
            coordinator.hydrateOfflineCache()
            assertTrue(coordinator.isLaunchDataReady.value)
        }

    @Test
    fun aFilledStoreIsReadyWithItsProjectAndListsBeforeTheComputerAnswers() {
        val asked = CompletableDeferred<Unit>()
        val answer = CompletableDeferred<Unit>()
        val engine = MockEngine {
            asked.complete(Unit)
            answer.await()
            respond("{}", HttpStatusCode.ServiceUnavailable)
        }
        withCoordinator({ savedSecrets() }, { filledStorage() }, engine) { coordinator ->
            coordinator.hydrateOfflineCache()
            assertFalse(coordinator.isLaunchDataReady.value)
            val restore = async { runCatching { coordinator.restoreSavedSession(startSummaryStream = false) } }
            withTimeout(10_000) { coordinator.isLaunchDataReady.first { it } }
            assertTrue(coordinator.connectionState.value.hasPairedBackend)
            assertEquals(listOf("demo-mac"), coordinator.connectionState.value.knownHosts.map { it.hostname })
            assertEquals(listOf("Fix the build"), coordinator.syncState.value.summaries.map { it.title })
            assertEquals(listOf("SampleApp"), coordinator.syncState.value.projects.map { it.name })
            withTimeout(10_000) { asked.await() }
            assertFalse(coordinator.connectionState.value.isConnected, "Nothing waits for the network")
            answer.complete(Unit)
            restore.cancelAndJoin()
        }
    }

    @Test
    fun credentialsThatCannotBeReadDoNotKeepTheCoverUp() {
        val broken = object : SecretStore by InMemorySecretStore() {
            override suspend fun loadCredentials(): SavedBackendCredentials? = throw IllegalStateException("Keystore is locked")
        }
        withCoordinator({ broken }, { InMemoryProjectionStorage() }) { coordinator ->
            coordinator.hydrateOfflineCache()
            assertFailsWith<IllegalStateException> { coordinator.restoreSavedSession() }
            assertTrue(coordinator.isLaunchDataReady.value)
        }
    }

    @Test
    fun aCacheThatCannotBeReadDoesNotKeepTheCoverUp() {
        val broken = object : ProjectionStoragePort by InMemoryProjectionStorage() {
            override suspend fun loadAllHostShards(): List<HostProjectionShard> = throw IllegalStateException("Disk is full")
        }
        withCoordinator({ InMemorySecretStore() }, { broken }) { coordinator ->
            assertFailsWith<IllegalStateException> { coordinator.hydrateOfflineCache() }
            assertFalse(coordinator.isLaunchDataReady.value, "The computers are not read yet")
            assertFailsWith<IllegalStateException> { coordinator.restoreSavedSession() }
            assertTrue(coordinator.isLaunchDataReady.value)
        }
    }

    @Test
    fun aStagedSceneDoesNotWait() =
        withCoordinator({ InMemorySecretStore() }, { InMemoryProjectionStorage() }) { coordinator ->
            coordinator.isVerificationMode = true
            assertTrue(coordinator.isLaunchDataReady.value)
            coordinator.isVerificationMode = false
            assertTrue(coordinator.isLaunchDataReady.value)
        }
}
