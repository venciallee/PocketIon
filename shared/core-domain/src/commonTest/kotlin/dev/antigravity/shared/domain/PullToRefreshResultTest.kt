package dev.antigravity.shared.domain

import dev.antigravity.shared.model.ActionFeedbackTone
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.WorkspaceInfo
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.FederatedWorkspaceSyncResult
import dev.antigravity.shared.protocol.RelayInstanceInfo
import dev.antigravity.shared.protocol.RelayInstanceStatus
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a pull says when it ends, on every page that has one. Swift twin: `PullToRefreshResultTests`. */
class PullToRefreshResultTest {

    private class Computer {
        /** The relay still lists it, but it answers with an error. */
        var fails = false
        var cloudFails = false
        var listFails = false
        var calls = 0
        val requests = MutableStateFlow(emptyList<String>())

        /** While it is there, the relay doesn't answer which computers are online. */
        var silence: CompletableDeferred<Unit>? = null

        val engine = MockEngine { request ->
            val json = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            val body = when (val content = request.body) {
                is ByteArrayContent -> content.bytes().decodeToString()
                is TextContent -> content.text
                else -> ""
            }
            requests.update { it + (request.url.encodedPath + body) }
            if (request.url.encodedPath.endsWith("/ListInstances")) silence?.await()
            when {
                listFails && request.url.encodedPath.endsWith("/ListInstances") ->
                    respond(content = "server error", status = HttpStatusCode.InternalServerError)
                request.url.encodedPath.endsWith("/ListInstances") -> respond(
                    content = """[[["uuid-online",["demo-mac","2.42.0",1],1,[1794406100,0]]],5]""",
                    headers = json,
                )
                request.url.encodedPath.endsWith("/ProxyCommand") -> {
                    calls += 1
                    if (fails) {
                        respond(content = "server error", status = HttpStatusCode.InternalServerError)
                    } else {
                        respond(content = """["e30=",[["content-type","application/json"]]]""", headers = json)
                    }
                }
                cloudFails -> respond(content = "server error", status = HttpStatusCode.InternalServerError)
                else -> respond(content = "{}")
            }
        }

        fun asked(method: String): Int = requests.value.count { it.contains("/$method") }

        /** The first one when the phone knows how long the conversation is, else the second. */
        val stepReads: Int get() = asked("GetCascadeTrajectorySteps") + asked("StreamAgentStateUpdates")

        /** The start of a session, and a reconnect, go on in the background. Until then a count says nothing. */
        suspend fun untilNobodyAsks() = withTimeout(5_000L) {
            do {
                val before = requests.value.size
                delay(300L)
            } while (requests.value.size != before)
        }
    }

    private suspend fun coordinatorFor(computer: Computer): AntigravityCoreCoordinator {
        val secrets = InMemorySecretStore()
        secrets.saveCredentials(
            SavedBackendCredentials(
                endpointUrlString = "https://antigravity.google.com/r/uuid-online",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                hostname = "demo-mac",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                authUser = "0",
                resolvedInstanceUuid = "uuid-online",
                relayApiKey = "AI" + "zaSyTESTPULLTOREFRESH000000000000000",
            ),
        )
        val coordinator = AntigravityCoreCoordinator(
            secretStore = secrets,
            projectionStorage = InMemoryProjectionStorage(),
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
                    httpClientOverride = HttpClient(computer.engine),
                )
            },
        )
        coordinator.actionFeedbackAutoDismissEnabled = false
        coordinator.restoreSavedSession(startSummaryStream = false)
        computer.untilNobodyAsks()
        return coordinator
    }

    /** For a failed check: what the phone thought of the computer when the pull ended. */
    private fun AntigravityCoreCoordinator.seen(list: PulledList): String = connectionStore.state.value.let {
        val shown = it.displaySyncState(it.selectedHostScope, hostSyncHealthFlow.value)
        "$list, ${it.selectedHostScope}, shown as $shown, cloud ${it.isCloudOnline}, ${it.statusText}, ${it.errorText}"
    }

    /** The phone has read one automation. The computer has none any more, so a list that was read again is empty. */
    private suspend fun AntigravityCoreCoordinator.showAnAutomation() {
        connectionStore.activeClient()?.setReadMicroCacheEnabledForTesting(false)
        workspaceStore.seedFixture(
            projects = emptyList(),
            automations = listOf(
                AutomationItem(
                    id = "auto-nightly",
                    title = "Nightly check",
                    projectSlug = "This Computer",
                    scheduleSummary = "Daily 09:00",
                    section = AutomationSectionKind.SCHEDULED,
                    nextRunText = "Scheduled",
                    lastRunText = "Never run",
                    originInstanceUuid = "uuid-online",
                ),
            ),
            availableRepos = emptyList(),
            contextCandidates = emptyList(),
        )
    }

    private suspend fun waitUntil(condition: () -> Boolean) {
        withTimeout(5_000L) { while (!condition()) delay(10L) }
    }

    @Test
    fun aFailedPullSaysSoOnceAndRetryPullsAgain() = runTest {
        withContext(Dispatchers.Default) {
            for (list in PulledList.entries) for (scope in SCOPES) for (cloudFails in listOf(false, true)) {
                val computer = Computer()
                val coordinator = coordinatorFor(computer)
                coordinator.syncSelectedHostScope(scope)
                computer.fails = true
                computer.cloudFails = cloudFails
                coordinator.refreshFromPull(list)

                val toast = assertNotNull(coordinator.currentActionFeedback.value, "cloud fails: $cloudFails, ${coordinator.seen(list)}")
                assertEquals("Couldn’t refresh", toast.textEn)
                assertEquals("无法刷新", toast.textZh)
                assertEquals("Retry", toast.action?.labelEn)
                assertEquals("重试", toast.action?.labelZh)
                assertEquals(ActionFeedbackTone.ERROR, toast.tone)

                computer.fails = false
                computer.cloudFails = false
                val callsBefore = computer.calls
                coordinator.invokeCurrentActionFeedbackAction()
                waitUntil { computer.calls > callsBefore }
                assertNull(coordinator.currentActionFeedback.value, "$list: nothing says that a refresh worked")
            }
        }
    }

    @Test
    fun aPullThatWorkedSaysNothing() = runTest {
        withContext(Dispatchers.Default) {
            for (list in PulledList.entries) {
                val computer = Computer()
                val coordinator = coordinatorFor(computer)
                val callsBefore = computer.calls
                coordinator.refreshFromPull(list)
                assertTrue(computer.calls > callsBefore, "$list")
                assertNull(coordinator.currentActionFeedback.value, "$list")
            }
        }
    }

    @Test
    fun aPullWithoutANetworkEndsAtOnceAndWithoutAToast() = runTest {
        withContext(Dispatchers.Default) {
            for (list in PulledList.entries) {
                val computer = Computer()
                val coordinator = coordinatorFor(computer)
                coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
                val callsBefore = computer.calls
                coordinator.refreshFromPull(list)
                computer.untilNobodyAsks()
                assertEquals(callsBefore, computer.calls, "$list")
                assertNull(coordinator.currentActionFeedback.value, "$list")
            }
        }
    }

    @Test
    fun theOtherPullsWithoutANetworkEndAtOnceToo() = runTest {
        withContext(Dispatchers.Default) {
            val computer = Computer()
            val coordinator = coordinatorFor(computer)
            coordinator.showAnAutomation()
            coordinator.connectionStore.onNetworkStatusChanged(NetworkReachabilityStatus.Unsatisfied)
            val requestsBefore = computer.requests.value.size
            coordinator.refreshAutomationsFromPull()
            coordinator.refreshArtifactsFromPull(CONVERSATION)
            coordinator.refreshConversationFromPull(CONVERSATION)
            coordinator.refreshHostsFromPull()
            computer.untilNobodyAsks()

            assertEquals(requestsBefore, computer.requests.value.size)
            assertNull(coordinator.currentActionFeedback.value)
            assertNull(coordinator.reviewStore.state.value.artifactsLoadFailure)
            val automations = coordinator.workspaceStore.state.value
            assertFalse(automations.isLoadingAutomations)
            assertNull(automations.automationsLoadError)
            assertEquals(1, automations.automations.size)
        }
    }

    @Test
    fun aFailedPullOfAutomationsKeepsTheListAndSaysSoOnce() = runTest {
        withContext(Dispatchers.Default) {
            val computer = Computer()
            val coordinator = coordinatorFor(computer)
            coordinator.showAnAutomation()
            computer.fails = true
            coordinator.refreshAutomationsFromPull()

            assertEquals("Couldn’t refresh", coordinator.currentActionFeedback.value?.textEn)
            val automations = coordinator.workspaceStore.state.value
            assertEquals(1, automations.automations.size)
            assertNull(automations.automationsLoadError, "the toast has said it")

            computer.fails = false
            coordinator.invokeCurrentActionFeedbackAction()
            waitUntil { coordinator.workspaceStore.state.value.automations.isEmpty() }
            assertNull(coordinator.currentActionFeedback.value)
        }
    }

    @Test
    fun aFailedPullOfNoAutomationsIsSaidOnThePage() = runTest {
        withContext(Dispatchers.Default) {
            val computer = Computer()
            val coordinator = coordinatorFor(computer)
            coordinator.connectionStore.activeClient()?.setReadMicroCacheEnabledForTesting(false)
            computer.fails = true
            coordinator.refreshAutomationsFromPull()

            assertNotNull(coordinator.workspaceStore.state.value.automationsLoadError)
            assertNull(coordinator.currentActionFeedback.value)
        }
    }

    @Test
    fun pullsWhileTheComputerIsOfflineShareOneReconnectAndTheListComesWithIt() = runTest {
        withContext(Dispatchers.Default) {
            val computer = Computer()
            val coordinator = coordinatorFor(computer)
            coordinator.syncSelectedHostScope(SCOPES.last())
            computer.untilNobodyAsks()
            coordinator.showAnAutomation()
            val client = assertNotNull(coordinator.connectionStore.activeClient())
            coordinator.connectionStore.markInstanceOffline()
            val silence = CompletableDeferred<Unit>()
            computer.silence = silence
            val reconnectsBefore = client.transportPoolResetCount

            withTimeout(2_000L) {
                repeat(3) {
                    coordinator.refreshAutomationsFromPull()
                    coordinator.refreshArtifactsFromPull(CONVERSATION)
                    coordinator.refreshFromPull(PulledList.HOME)
                }
            }
            waitUntil { client.transportPoolResetCount > reconnectsBefore }
            delay(300L)
            assertEquals(reconnectsBefore + 1, client.transportPoolResetCount)
            assertFalse(coordinator.workspaceStore.state.value.isLoadingAutomations)
            assertEquals(1, coordinator.workspaceStore.state.value.automations.size)

            silence.complete(Unit)
            waitUntil { coordinator.workspaceStore.state.value.automations.isEmpty() }
            assertNull(coordinator.currentActionFeedback.value)
        }
    }

    @Test
    fun aPulledConversationIsReadNowOrWhenItsComputerIsBack() = runTest {
        withContext(Dispatchers.Default) {
            val computer = Computer()
            val coordinator = coordinatorFor(computer)
            coordinator.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = CONVERSATION,
                    title = "Session cache",
                    status = CortexStepStatus.DONE,
                    workspaceUri = "file:///Users/dev/demo",
                    stepCount = 1,
                    originInstanceUuid = "uuid-online",
                    originHostName = "demo-mac",
                ),
            )
            coordinator.chatStore.setActiveCascade(CONVERSATION)
            coordinator.connectionStore.activeClient()?.setReadMicroCacheEnabledForTesting(false)
            // The computer answers without a step, which is no answer for a conversation that has one.
            runCatching { coordinator.refreshConversationFromPull(CONVERSATION) }
            assertTrue(computer.stepReads > 0)
            computer.untilNobodyAsks()

            coordinator.connectionStore.markInstanceOffline()
            val silence = CompletableDeferred<Unit>()
            computer.silence = silence
            val readsWhileOnline = computer.stepReads
            withTimeout(2_000L) { coordinator.refreshConversationFromPull(CONVERSATION) }
            delay(300L)
            assertEquals(readsWhileOnline, computer.stepReads)

            silence.complete(Unit)
            waitUntil { computer.stepReads > readsWhileOnline }
        }
    }

    @Test
    fun aFailedPullOfTheComputersSaysSo() = runTest {
        withContext(Dispatchers.Default) {
            val computer = Computer()
            val coordinator = coordinatorFor(computer)
            coordinator.refreshHostsFromPull()
            assertNull(coordinator.currentActionFeedback.value)

            computer.listFails = true
            coordinator.refreshHostsFromPull()
            assertEquals("Couldn’t refresh", coordinator.currentActionFeedback.value?.textEn)

            computer.listFails = false
            val listsBefore = computer.asked("ListInstances")
            coordinator.invokeCurrentActionFeedbackAction()
            waitUntil { computer.asked("ListInstances") > listsBefore }
            assertNull(coordinator.currentActionFeedback.value)
        }
    }

    @Test
    fun aFailedPullOfArtifactsLeavesTheWordsToTheSheet() = runTest {
        withContext(Dispatchers.Default) {
            val computer = Computer()
            val coordinator = coordinatorFor(computer)
            computer.fails = true
            coordinator.refreshArtifactsFromPull(CONVERSATION)
            assertNotNull(coordinator.reviewStore.state.value.artifactsLoadFailure)
            assertNull(coordinator.currentActionFeedback.value)
        }
    }

    @Test
    fun onlyTheOneThatWasAskedCounts() {
        val nothing = FederatedWorkspaceSyncResult(workspaces = emptyList<WorkspaceInfo>(), summaries = emptyList())
        val local = nothing.copy(succeededInstanceUuids = listOf("a"))
        val cloud = nothing.copy(cloudSucceeded = true)
        val relay = RemoteHostInstance(instanceId = "a", hostname = "demo-mac", endpointUrl = "https://example.org")
        val mac = AgentsHostFilterScope.LocalHost("a", "demo-mac")

        assertTrue(local.hasReached(mac, relay))
        assertFalse(cloud.hasReached(mac, relay))
        assertTrue(cloud.hasReached(AgentsHostFilterScope.AntigravityCloud, relay))
        assertFalse(local.hasReached(AgentsHostFilterScope.AntigravityCloud, relay))
        assertTrue(local.hasReached(AgentsHostFilterScope.AllHosts, relay))
        assertTrue(cloud.hasReached(AgentsHostFilterScope.AllHosts, relay))
        assertFalse(nothing.hasReached(AgentsHostFilterScope.AllHosts, relay))
        val listed = RelayInstanceInfo(uuid = "a", name = "demo-mac", status = RelayInstanceStatus.CONNECTED)
        val silentMac = cloud.copy(availableRelayInstances = listOf(listed))
        assertFalse(silentMac.hasReached(AgentsHostFilterScope.AllHosts, relay), "the cloud can't answer for the computer")
        assertTrue(silentMac.copy(backgroundSyncInstanceUuids = listOf("a")).hasReached(AgentsHostFilterScope.AllHosts, relay))
        val offlineMac = cloud.copy(availableRelayInstances = listOf(listed.copy(status = RelayInstanceStatus.DISCONNECTED)))
        assertTrue(offlineMac.hasReached(AgentsHostFilterScope.AllHosts, relay))
        val direct = relay.copy(channel = RemoteConnectionChannel.DIRECT_HOST)
        assertTrue(nothing.hasReached(AgentsHostFilterScope.AllHosts, direct))
    }

    private companion object {
        const val CONVERSATION = "cas-pulled"
        val SCOPES = listOf(AgentsHostFilterScope.AllHosts, AgentsHostFilterScope.LocalHost("uuid-online", "demo-mac"))
    }
}
