package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.HostBusinessSyncState
import dev.antigravity.shared.protocol.HostCircuitState
import dev.antigravity.shared.protocol.currentTimeMillis
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The desktop answers status checks while its conversation list fails, then it recovers. */
@OptIn(ExperimentalCoroutinesApi::class)
class ConversationListRecoveryTest {

    @Test
    fun aFailedListIsNotRecordedAsSynced() = runTest {
        Fixture(this).use { fixture ->
            fixture.isListFailing.value = true

            fixture.refresh()

            assertNull(
                fixture.coordinator.syncState.value.confirmedSyncedAtByHostKey["host:$HOST_ID"],
                "Only the project list arrived, but the host was stamped as synced",
            )
        }
    }

    @Test
    fun theListIsPulledAgainAsSoonAsTheHostAnswers() = runTest {
        Fixture(this).use { fixture ->
            fixture.isListFailing.value = true
            fixture.refresh()
            fixture.isListFailing.value = false
            val requestsBefore = fixture.listRequests.value

            fixture.hostAnswersAnotherRequest()
            advanceTimeBy(5_000L)
            runCurrent()

            assertTrue(fixture.listRequests.value > requestsBefore, "Nobody asked for the list again")
            assertEquals(listOf(CHAT_ID), fixture.coordinator.syncState.value.summaries.map { it.cascadeId })
        }
    }

    @Test
    fun aSilentHostIsLeftAloneUntilItAnswersSomething() = runTest {
        Fixture(this).use { fixture ->
            fixture.isHostSilent.value = true
            runCatching { fixture.refresh() }
            val requestsBefore = fixture.listRequests.value

            advanceTimeBy(60_000L)
            runCurrent()
            assertEquals(requestsBefore, fixture.listRequests.value, "A host that answers nothing was asked again")

            fixture.isHostSilent.value = false
            fixture.hostAnswersAnotherRequest()
            advanceTimeBy(1_000L)
            runCurrent()

            assertEquals(listOf(CHAT_ID), fixture.coordinator.syncState.value.summaries.map { it.cascadeId })
            assertTrue(fixture.coordinator.syncState.value.failedListStartedAtByHostKey.isEmpty())
        }
    }

    @Test
    fun aListThatKeepsFailingIsAskedForLessAndLessOften() = runTest {
        Fixture(this).use { fixture ->
            fixture.isListFailing.value = true
            val requestsAtStart = fixture.listRequests.value
            fixture.refresh()
            val requestsPerRefresh = fixture.listRequests.value - requestsAtStart

            advanceTimeBy(600_000L)
            runCurrent()

            assertEquals(
                7 * requestsPerRefresh,
                fixture.listRequests.value - requestsAtStart,
                "One refresh and six more attempts",
            )
        }
    }

    @Test
    fun aHostNobodyLooksAtIsNotAskedAgain() = runTest {
        Fixture(this).use { fixture ->
            fixture.isListFailing.value = true
            fixture.refresh()
            fixture.isListFailing.value = false
            fixture.coordinator.syncSelectedHostScope(AgentsHostFilterScope.LocalHost(id = "demo-other", name = "demo-other"))
            val requestsBefore = fixture.listRequests.value

            advanceTimeBy(60_000L)
            runCurrent()

            assertEquals(requestsBefore, fixture.listRequests.value)
        }
    }

    @Test
    fun aListThatFailedIsNotCalledFresh() = runTest {
        Fixture(this).use { fixture ->
            val health = fixture.coordinator.hostSyncHealthTracker
            health.advanceGeneration(HOST_ID, markSyncing = true)
            fixture.isListFailing.value = true
            fixture.refresh()
            assertEquals(HostBusinessSyncState.SYNCING, health.snapshot(HOST_ID).syncState)

            fixture.isListFailing.value = false
            fixture.refresh()
            assertEquals(HostBusinessSyncState.FRESH, health.snapshot(HOST_ID).syncState)
        }
    }

    @Test
    fun aListThatArrivesLateLeavesTheUsersProjectAlone() = runTest {
        Fixture(this).use { fixture ->
            fixture.isListFailing.value = true
            fixture.refresh()
            fixture.isListFailing.value = false
            fixture.listDelayMs.value = 5_000L
            val requestsBefore = fixture.listRequests.value
            advanceTimeBy(4_000L)
            runCurrent()
            assertEquals(requestsBefore + 1, fixture.listRequests.value, "The list must be on its way for this check")

            fixture.pickProjectOnOtherComputer()
            advanceTimeBy(10_000L)
            runCurrent()

            assertEquals(listOf(CHAT_ID), fixture.coordinator.syncState.value.summaries.map { it.cascadeId })
            assertEquals(OTHER_PROJECT_ID, fixture.coordinator.workspaceStore.state.value.selectedProjectId)
        }
    }

    @Test
    fun anExpiredSignInIsReportedInsteadOfAskingAgain() = runTest {
        Fixture(this).use { fixture ->
            fixture.isListFailing.value = true
            fixture.refresh()
            fixture.isSignInExpired.value = true
            val requestsBefore = fixture.listRequests.value

            advanceTimeBy(300_000L)
            runCurrent()

            assertEquals(requestsBefore + 1, fixture.listRequests.value, "Kept asking with an expired sign-in")
            assertTrue(
                fixture.coordinator.connectionState.value.recentDiagnosticEvents.any { it.code == "stream-drop" },
                "The expired sign-in was not handed over to the check that asks the user to sign in",
            )
        }
    }

    @Test
    fun aRefreshTheUserAsksForReachesAPausedHost() = runTest {
        Fixture(this).use { fixture ->
            fixture.openChat()
            fixture.pauseHost()
            val requestsBefore = fixture.listRequests.value

            runCatching { fixture.refresh() }
            assertEquals(requestsBefore, fixture.listRequests.value, "A background refresh must respect the pause")

            runCatching { fixture.refresh(userInitiated = true) }
            assertTrue(fixture.listRequests.value > requestsBefore, "The refresh was dropped on the phone")
        }
    }

    @Test
    fun refreshingCloudDoesNotWakeAPausedComputer() = runTest {
        Fixture(this).use { fixture ->
            fixture.pauseHost()

            runCatching { fixture.refresh(AgentsHostFilterScope.AntigravityCloud, userInitiated = true) }

            assertEquals(
                HostCircuitState.CIRCUIT_OPEN,
                fixture.coordinator.connectionStore.heartbeatArbiter.effectiveCircuitState(HOST_ID),
            )
        }
    }

    @Test
    fun aRemovedComputerIsNotAskedAgain() = runTest {
        Fixture(this).use { fixture ->
            fixture.coordinator.syncSelectedHostScope(AgentsHostFilterScope.AllHosts)
            fixture.isListFailing.value = true
            fixture.refreshThatOutlivesItsComputer()
            val failedAt = fixture.lastAttemptAtMs(REMOVED_HOST_ID)
            assertNotNull(failedAt, "The late failure must be on record for this check")
            fixture.coordinator.connectionStore.heartbeatArbiter.recordTargetBusinessEvidence(hostId = REMOVED_HOST_ID)

            advanceTimeBy(120_000L)
            runCurrent()

            assertEquals(failedAt, fixture.lastAttemptAtMs(REMOVED_HOST_ID), "Kept asking a computer the user has removed")
        }
    }

    private class Fixture(private val testScope: TestScope) {
        val isListFailing = MutableStateFlow(false)
        val isHostSilent = MutableStateFlow(false)
        val isSignInExpired = MutableStateFlow(false)
        val listDelayMs = MutableStateFlow(0L)
        val listRequests = MutableStateFlow(0)
        private val jspb = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
        private val dispatcher = StandardTestDispatcher(testScope.testScheduler)
        private var client: AntigravityKmpRpcClient? = null
        private val engine = MockEngine(
            MockEngineConfig().apply {
                this.dispatcher = this@Fixture.dispatcher
                addHandler { request ->
                    if (isSignInExpired.value) {
                        if (request.isFor(LIST)) listRequests.update { it + 1 }
                        return@addHandler respond("signed out", HttpStatusCode.Unauthorized, jspb)
                    }
                    if (!request.url.encodedPath.endsWith("/ProxyCommand")) {
                        return@addHandler respond(INSTANCES, HttpStatusCode.OK, jspb)
                    }
                    val body = (request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
                    val command = Json.parseToJsonElement(body) as JsonArray
                    val method = (command[1] as JsonPrimitive).content.substringAfterLast('/')
                    delay(50L)
                    if (method == LIST) {
                        listRequests.update { it + 1 }
                        delay(listDelayMs.value)
                        if (isListFailing.value) return@addHandler respond("list failed", HttpStatusCode.InternalServerError)
                    }
                    if (isHostSilent.value) return@addHandler respond("no answer", HttpStatusCode.GatewayTimeout)
                    respond("""["${payloadFor(method)}",[]]""", HttpStatusCode.OK, jspb)
                }
            },
        )
        val coordinator = AntigravityCoreCoordinator(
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
                ).also {
                    it.readRequestCoordinator.shutdownNow()
                    client = it
                }
            },
        )

        suspend fun use(block: suspend (Fixture) -> Unit) {
            try {
                coordinator.connectCloudRelay(
                    relayUrlString = "https://antigravity.google.com/r/$HOST_ID",
                    sessionCookie = "SAPISID=test; __Secure-1PAPISID=test",
                    authUser = "0",
                    resolvedInstanceUuid = HOST_ID,
                    relayApiKey = "AI" + "zaSyLISTRECOVERY000000000000000000",
                    startSummaryStream = false,
                )
                testScope.advanceTimeBy(5_000L)
                testScope.runCurrent()
                coordinator.syncSelectedHostScope(HOST_SCOPE)
                coordinator.conversationSyncStore.clear()
                block(this)
            } finally {
                coordinator.close()
            }
        }

        suspend fun refresh(scope: AgentsHostFilterScope = HOST_SCOPE, userInitiated: Boolean = false) {
            awaitNextMillisecond()
            coordinator.refreshWorkspacesAndSummaries(
                hostScope = scope,
                skipRelayListRefresh = true,
                userInitiated = userInitiated,
            )
        }

        /** A refresh that was on its way when its computer was removed fails afterwards. */
        suspend fun refreshThatOutlivesItsComputer() {
            awaitNextMillisecond()
            val activeHost = checkNotNull(coordinator.connectionState.value.activeHost)
            runCatching {
                coordinator.conversationSyncStore.refreshWorkspacesAndSummaries(
                    client = checkNotNull(client),
                    host = activeHost.copy(instanceId = REMOVED_HOST_ID, hostname = REMOVED_HOST_ID),
                    hostScope = AgentsHostFilterScope.LocalHost(id = REMOVED_HOST_ID, name = REMOVED_HOST_ID),
                    skipRelayListRefresh = true,
                )
            }
        }

        fun lastAttemptAtMs(hostId: String): Long? =
            coordinator.syncState.value.failedListStartedAtByHostKey["host:$hostId"]

        /** The app orders answers and refreshes by the wall clock, which virtual time does not move. */
        private fun awaitNextMillisecond() {
            val nowMs = currentTimeMillis()
            while (currentTimeMillis() == nowMs) Unit
        }

        fun pickProjectOnOtherComputer() {
            val other = AgentsHostFilterScope.LocalHost(id = "demo-other", name = "demo-other")
            coordinator.syncSelectedHostScope(other)
            coordinator.workspaceStore.seedFixture(
                projects = listOf(
                    ProjectWorkspace(
                        id = OTHER_PROJECT_ID,
                        name = "other",
                        pathDisplay = "/demo/other",
                        workspaceUri = "file:///demo/other",
                        hostName = other.name,
                        originInstanceUuid = other.id,
                    ),
                ),
                automations = emptyList(),
                availableRepos = emptyList(),
                contextCandidates = emptyList(),
                selectedProjectId = OTHER_PROJECT_ID,
            )
        }

        private fun HttpRequestData.isFor(method: String): Boolean =
            (body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString().orEmpty().contains("/$method")

        suspend fun hostAnswersAnotherRequest() {
            checkNotNull(client).callUnaryJson(method = "GetWorkingDirectories", instanceUuidOverride = HOST_ID)
        }

        /** The phone only starts honouring a host pause once a chat has been opened. */
        suspend fun openChat() {
            runCatching {
                coordinator.syncSteps(cascadeId = CHAT_ID, knownStepCount = 2, instanceUuidOverride = HOST_ID)
            }
        }

        fun pauseHost() {
            val arbiter = coordinator.connectionStore.heartbeatArbiter
            repeat(5) {
                arbiter.recordTargetFailure(hostId = HOST_ID, isConfirmedUnregistered = true, isConfirmedTunnelFailure = true)
            }
            assertEquals(HostCircuitState.CIRCUIT_OPEN, arbiter.effectiveCircuitState(HOST_ID))
        }

        private fun payloadFor(method: String): String = when (method) {
            LIST -> """{"trajectorySummaries":{"$CHAT_ID":{"summary":"Demo","stepCount":2,"status":"CASCADE_RUN_STATUS_IDLE"}}}"""
            "GetWorkspaceInfos" -> """{"workspaceInfos":[{"workspaceUri":"file:///demo/project"}]}"""
            else -> "{}"
        }.encodeToByteArray().encodeBase64()
    }

    private companion object {
        const val HOST_ID = "demo-mac-list"
        const val REMOVED_HOST_ID = "demo-removed"
        const val CHAT_ID = "demo-chat-1"
        const val LIST = "GetAllCascadeTrajectories"
        const val OTHER_PROJECT_ID = "host:demo-other:other"
        val HOST_SCOPE = AgentsHostFilterScope.LocalHost(id = HOST_ID, name = "demo-mac")
        const val INSTANCES = """[[["$HOST_ID",["demo-mac","2.38.0",true],1,[1740000000,0]]],5]"""
    }
}
