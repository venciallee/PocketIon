package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.FederatedWorkspaceSyncResult
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import io.ktor.util.encodeBase64
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** An All Hosts refresh returns after the active host; the other hosts must not look unsynced. */
@OptIn(ExperimentalCoroutinesApi::class)
class MultiHostBackgroundSyncTest {

    @Test
    fun hostsRefreshedInTheBackgroundAreReportedAsSuch() = runTest {
        val fixture = Fixture(this, peerDelayMs = 15_000L)
        fixture.use {
            val result = fixture.refreshAllHosts()

            assertEquals(listOf(PEER_ID), result.backgroundSyncInstanceUuids)
            assertTrue(result.cloudSyncsInBackground)
        }
    }

    @Test
    fun aPeerThatIsStillRefreshingIsNotStartedAgain() = runTest {
        val fixture = Fixture(this, peerDelayMs = 15_000L)
        fixture.use {
            fixture.refreshAllHosts()
            advanceTimeBy(1_000L)
            runCurrent()
            val afterFirst = fixture.peerSummaryRequests.value
            assertTrue(afterFirst > 0, "The peer must refresh in the background")

            repeat(3) {
                fixture.refreshAllHosts()
                advanceTimeBy(1_000L)
                runCurrent()
            }

            assertEquals(afterFirst, fixture.peerSummaryRequests.value, "A running peer refresh must be kept, not restarted")
        }
    }

    @Test
    fun aFailedPeerRefreshIsRetriedOnce() = runTest {
        val fixture = Fixture(this, peerDelayMs = 100L, peerStatus = HttpStatusCode.InternalServerError)
        fixture.use {
            fixture.refreshAllHosts()
            advanceTimeBy(9_000L)
            runCurrent()
            val afterFailure = fixture.peerSummaryRequests.value
            assertTrue(afterFailure > 0)

            advanceTimeBy(20_000L)
            runCurrent()
            val afterRetry = fixture.peerSummaryRequests.value
            assertTrue(afterRetry > afterFailure, "A failed peer must get one more try")

            advanceTimeBy(120_000L)
            runCurrent()
            assertEquals(afterRetry, fixture.peerSummaryRequests.value, "The retry must not turn into a loop")
        }
    }

    @Test
    fun aHostThatKeepsFailingCountsAsNotSyncedUntilItAnswers() = runTest {
        val fixture = Fixture(this, peerDelayMs = 100L, peerStatus = HttpStatusCode.InternalServerError)
        fixture.use {
            fixture.refreshAllHosts()
            advanceTimeBy(60_000L)
            runCurrent()

            assertEquals(emptyList(), fixture.refreshAllHosts().backgroundSyncInstanceUuids)

            fixture.peerStatus.value = HttpStatusCode.OK
            advanceTimeBy(60_000L)
            runCurrent()
            assertEquals(listOf(PEER_ID), fixture.refreshAllHosts().backgroundSyncInstanceUuids)
        }
    }

    @Test
    fun cloudThatKeepsFailingCountsAsNotSynced() = runTest {
        val fixture = Fixture(this, peerDelayMs = 100L, cloudStatus = HttpStatusCode.InternalServerError)
        fixture.use {
            assertTrue(fixture.refreshAllHosts().cloudSyncsInBackground)
            advanceTimeBy(180_000L)
            runCurrent()

            val result = fixture.refreshAllHosts()

            assertFalse(result.cloudSyncsInBackground)
            assertEquals(listOf(PEER_ID), result.backgroundSyncInstanceUuids)
        }
    }

    private class Fixture(
        testScope: TestScope,
        private val peerDelayMs: Long,
        peerStatus: HttpStatusCode = HttpStatusCode.OK,
        private val cloudStatus: HttpStatusCode = HttpStatusCode.OK,
    ) {
        val peerStatus = MutableStateFlow(peerStatus)
        val peerSummaryRequests = MutableStateFlow(0)
        private val isMeasuring = MutableStateFlow(false)
        private val jspb = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
        private val dispatcher = StandardTestDispatcher(testScope.testScheduler)
        private val engine = MockEngine(
            MockEngineConfig().apply {
                this.dispatcher = this@Fixture.dispatcher
                addHandler { request ->
                    val path = request.url.encodedPath
                    val body = (request.body as? ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
                    when {
                        path.endsWith("/ListInstances") -> respond(INSTANCES, HttpStatusCode.OK, jspb)
                        path.endsWith("/ProxyCommand") -> {
                            val command = Json.parseToJsonElement(body) as JsonArray
                            val host = (command[0] as JsonPrimitive).content
                            val method = (command[1] as JsonPrimitive).content.substringAfterLast('/')
                            val isPeer = host == PEER_ID && isMeasuring.value
                            if (isPeer && method == "GetAllCascadeTrajectories") peerSummaryRequests.update { it + 1 }
                            delay(if (isPeer) peerDelayMs else 50L)
                            val status = this@Fixture.peerStatus.value
                            if (isPeer && status != HttpStatusCode.OK) {
                                respond("peer failed", status)
                            } else {
                                respond("""["${payloadFor(host, method)}",[]]""", HttpStatusCode.OK, jspb)
                            }
                        }
                        cloudStatus != HttpStatusCode.OK -> respond("cloud failed", cloudStatus)
                        else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    }
                }
            },
        )
        private val coordinator = AntigravityCoreCoordinator(
            projectionStorage = InMemoryProjectionStorage(),
            preferencesStore = InMemoryPreferencesStore(),
            secretStore = InMemorySecretStore(),
            scope = CoroutineScope(SupervisorJob() + dispatcher + CoroutineExceptionHandler { _, _ -> }),
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            enablePostConnectHydration = false,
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
                ).also { it.readRequestCoordinator.shutdownNow() }
            },
        )

        suspend fun use(block: suspend () -> Unit) {
            try {
                coordinator.connectCloudRelay(
                    relayUrlString = "https://antigravity.google.com/r/$ACTIVE_ID",
                    sessionCookie = "SAPISID=test; __Secure-1PAPISID=test",
                    authUser = "0",
                    resolvedInstanceUuid = ACTIVE_ID,
                    relayApiKey = "AI" + "zaSyMULTIHOSTSYNC0000000000000000000",
                    startSummaryStream = false,
                )
                isMeasuring.value = true
                block()
            } finally {
                coordinator.close()
            }
        }

        suspend fun refreshAllHosts(): FederatedWorkspaceSyncResult = coordinator.refreshWorkspacesAndSummaries(
            hostScope = AgentsHostFilterScope.AllHosts,
            skipRelayListRefresh = true,
        )

        private fun payloadFor(host: String, method: String): String = when (method) {
            "GetAllCascadeTrajectories" ->
                """{"trajectorySummaries":{"chat-$host":{"summary":"Demo","stepCount":2,"status":"CASCADE_RUN_STATUS_IDLE"}}}"""
            "GetWorkspaceInfos" -> """{"workspaceInfos":[{"workspaceUri":"file:///demo/$host"}]}"""
            else -> "{}"
        }.encodeToByteArray().encodeBase64()
    }

    private companion object {
        const val ACTIVE_ID = "host-active-demo"
        const val PEER_ID = "host-peer-demo"
        const val INSTANCES =
            """[[["$ACTIVE_ID",["demo-active","2.36.0",true],1,[1740000000,0]],["$PEER_ID",["demo-peer","2.36.0",true],1,[1740000000,0]]],5]"""
    }
}
