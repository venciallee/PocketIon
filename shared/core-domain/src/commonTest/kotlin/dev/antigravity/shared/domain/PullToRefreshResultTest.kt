package dev.antigravity.shared.domain

import dev.antigravity.shared.model.ActionFeedbackTone
import dev.antigravity.shared.model.AgentsHostFilterScope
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
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a pull on Home, in the sidebar and in Artifacts says when it ends. Swift twin: `PullToRefreshResultTests`. */
class PullToRefreshResultTest {

    private class Computer {
        /** The relay still lists it, but it answers with an error. */
        var fails = false
        var cloudFails = false
        var calls = 0

        val engine = MockEngine { request ->
            val json = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            when {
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

        /** The start of a session, and a reconnect, go on in the background. Until then a count says nothing. */
        suspend fun untilNobodyAsks() = withTimeout(5_000L) {
            do {
                val before = calls
                delay(300L)
            } while (calls != before)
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
    fun aFailedPullOfArtifactsLeavesTheWordsToTheSheet() = runTest {
        withContext(Dispatchers.Default) {
            val computer = Computer()
            val coordinator = coordinatorFor(computer)
            computer.fails = true
            coordinator.refreshArtifactsFromPull("cas-artifacts")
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
        val SCOPES = listOf(AgentsHostFilterScope.AllHosts, AgentsHostFilterScope.LocalHost("uuid-online", "demo-mac"))
    }
}
