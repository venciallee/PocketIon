package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.AutomationSetupIssue
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.DirectOnePlatformCodec
import dev.antigravity.shared.protocol.AntigravityRpcError
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext

class AutomationFailureReportingTest {
    @Test
    fun automationsOfAHostThatFailsAreKeptAndTheHostIsNamed() = runTest {
        withContext(Dispatchers.Default) {
            val failsHostB = MutableStateFlow(false)
            val store = WorkspaceAndAutomationStore()
            val client = relayClient(failsHostB = failsHostB)

            store.refreshAutomations(client = client, includeAllOnlineLocalHosts = true)
            assertEquals(setOf("auto-a", "auto-b"), store.automationIds())
            assertTrue(store.state.value.unavailableAutomationHostNames.isEmpty())

            failsHostB.value = true
            store.refreshAutomations(
                client = relayClient(failsHostB = failsHostB),
                includeAllOnlineLocalHosts = true,
            )

            assertEquals(setOf("auto-a", "auto-b"), store.automationIds())
            assertEquals(listOf("beta-mac"), store.state.value.unavailableAutomationHostNames)
            assertTrue(store.state.value.hasLoadedAutomations)
        }
    }

    @Test
    fun runHistoryIsKeptWhenReadingItFails() = runTest {
        withContext(Dispatchers.Default) {
            val failsEvents = MutableStateFlow(false)
            val client = directClient(failsEvents = failsEvents)
            client.setReadMicroCacheEnabledForTesting(false)

            val first = client.listAutomations().single()
            assertEquals("cas-run-1", first.lastRunCascadeId)

            failsEvents.value = true
            val second = client.listAutomations().single()

            assertEquals(first.recentRuns.map { it.id }, second.recentRuns.map { it.id })
            assertEquals("cas-run-1", second.lastRunCascadeId)
        }
    }

    @Test
    fun acceptedRunWithoutARunRecordStaysVisible() = runTest {
        withContext(Dispatchers.Default) {
            val store = WorkspaceAndAutomationStore()
            store.seedAutomation("auto-a")

            store.runAutomationNow(
                client = directClient(failsEvents = MutableStateFlow(true)),
                automationId = "auto-a",
                followUpPollDelaysMs = listOf(1L, 1L),
            )

            val item = store.state.value.automations.single()
            assertFalse(item.isRunningNow)
            assertTrue(item.isAwaitingRunReport)
        }
    }

    @Test
    fun runningACloudAutomationReadsOnlyCloudAndKeepsTheOthers() = runTest {
        withContext(Dispatchers.Default) {
            val requests = MutableStateFlow(emptyList<String>())
            val store = WorkspaceAndAutomationStore()
            val client = relayClient(failsHostB = MutableStateFlow(false), requests = requests, cloudTriggers = CLOUD_TRIGGERS)
            client.setReadMicroCacheEnabledForTesting(false)
            store.refreshAutomations(client = client, includeAllOnlineLocalHosts = true)
            assertEquals(setOf("auto-a", "auto-b", "auto-cloud"), store.automationIds())
            requests.value = emptyList()

            store.runAutomationNow(client = client, automationId = "auto-cloud", followUpPollDelaysMs = listOf(1L, 1L))

            assertEquals(3, store.state.value.automations.size, "Polling must not repeat or drop automations")
            assertEquals(setOf("auto-a", "auto-b", "auto-cloud"), store.automationIds())
            assertFalse(store.state.value.automations.single { it.id == "auto-cloud" }.isRunningNow)
            assertTrue(requests.value.none { it.contains("/GetSidecars") }, "Only Cloud must be polled")
        }
    }

    @Test
    fun anOfflineHostLeavesTheListIncompleteWithoutCountingAsAFailure() = runTest {
        withContext(Dispatchers.Default) {
            val store = WorkspaceAndAutomationStore()

            store.refreshAutomations(
                client = relayClient(failsHostB = MutableStateFlow(false), roster = ROSTER_WITH_HOST_B_OFFLINE),
                includeAllOnlineLocalHosts = true,
            )

            assertTrue(store.state.value.hasLoadedAutomations)
            assertFalse(store.state.value.hasCompleteAutomationList)
            assertEquals(listOf("beta-mac"), store.state.value.offlineAutomationHostNames)
            assertTrue(store.state.value.unavailableAutomationHostNames.isEmpty())
        }
    }

    @Test
    fun aFailedCloudReadKeepsCloudAutomationsAndNamesCloud() = runTest {
        withContext(Dispatchers.Default) {
            val store = WorkspaceAndAutomationStore()
            store.refreshAutomations(
                client = relayClient(failsHostB = MutableStateFlow(false), cloudTriggers = CLOUD_TRIGGERS),
                includeAllOnlineLocalHosts = true,
            )
            assertTrue(store.state.value.hasCompleteAutomationList)

            store.refreshAutomations(
                client = relayClient(failsHostB = MutableStateFlow(false), cloudTriggers = null),
                includeAllOnlineLocalHosts = true,
            )

            assertEquals(setOf("auto-a", "auto-b", "auto-cloud"), store.automationIds())
            assertEquals(listOf("Antigravity Cloud"), store.state.value.unavailableAutomationHostNames)
        }
    }

    @Test
    fun anExpiredSignInIsReportedEvenByAQuietRefresh() = runTest {
        withContext(Dispatchers.Default) {
            val store = WorkspaceAndAutomationStore()
            store.seedAutomation("auto-a")

            store.refreshAutomations(client = rejectingClient(), silent = true)

            assertTrue(!store.state.value.automationsLoadError.isNullOrBlank())
            assertEquals(
                SheetListFailure.Kind.SIGN_IN,
                store.state.value.automationsLoadFailure?.kind,
                "Signing in helps, reading again does not",
            )
            assertEquals(setOf("auto-a"), store.automationIds())
            assertFalse(store.state.value.hasCompleteAutomationList)
        }
    }

    @Test
    fun aPulledListLeavesOnlyAnExpiredSignInToThePage() = runTest {
        withContext(Dispatchers.Default) {
            val store = WorkspaceAndAutomationStore()
            store.seedAutomation("auto-a")
            var timesTold = 0

            store.readAutomations(client = null, onFailureBesideList = { timesTold += 1 })
            assertEquals(1, timesTold)

            store.readAutomations(client = rejectingClient(), onFailureBesideList = { timesTold += 1 })
            assertEquals(1, timesTold)
            assertFalse(store.state.value.automationsLoadError.isNullOrBlank())
        }
    }

    @Test
    fun anActionErrorBelongsToItsAutomationOnly() = runTest {
        withContext(Dispatchers.Default) {
            val toasts = mutableListOf<String>()
            val store = WorkspaceAndAutomationStore(onCapabilityError = toasts::add)
            store.seedAutomation("auto-a")

            store.runAutomationNow(client = rejectingClient(), automationId = "auto-a", followUpPollDelaysMs = listOf(1L))

            assertTrue(!store.state.value.automationActionError("auto-a").isNullOrBlank())
            assertEquals(null, store.state.value.automationActionError("auto-b"))
            assertEquals(null, store.state.value.automationsLoadError)
            assertEquals(emptyList<String>(), toasts, "The page says it, so no toast as well")

            // What another toast has said doesn't take it from the page.
            store.clearToldCapabilityError()
            assertTrue(!store.state.value.anyAutomationActionError.isNullOrBlank())
        }
    }

    @Test
    fun aFailedActionSaysWhatItWasAndWhichComputerRefused() = runTest {
        withContext(Dispatchers.Default) {
            suspend fun failure(language: AppLanguage, act: suspend WorkspaceAndAutomationStore.() -> Unit): String? {
                val store = WorkspaceAndAutomationStore(
                    language = { language },
                    computerName = { uuid -> "beta-mac".takeIf { uuid == HOST_A } },
                )
                store.seedAutomation("auto-a")
                store.act()
                return store.state.value.automationActionError("auto-a")
            }
            val refused = "beta-mac refused this device. Check the pairing token or pair again."
            assertEquals(
                "Couldn’t run the automation · $refused",
                failure(AppLanguage.ENGLISH) { runAutomationNow(rejectingClient(), "auto-a", followUpPollDelaysMs = listOf(1L)) },
            )
            assertEquals(
                "Couldn’t pause the automation · $refused",
                failure(AppLanguage.ENGLISH) { pauseAutomation(rejectingClient(), "auto-a") },
            )
            assertEquals(
                "无法删除自动化 · beta-mac 拒绝了这台设备。请检查配对令牌或重新配对。",
                failure(AppLanguage.ZH_HANS) { deleteAutomation(rejectingClient(), "auto-a") },
            )
        }
    }

    @Test
    fun aNoticeAboutANewAutomationStaysUntilItIsSettled() = runTest {
        withContext(Dispatchers.Default) {
            val store = WorkspaceAndAutomationStore()
            val client = relayClient(failsHostB = MutableStateFlow(false))
            store.reportAutomationSetupIssue(setupIssue("not-listed-yet"))

            store.refreshAutomations(client = client, includeAllOnlineLocalHosts = true)
            assertEquals("not-listed-yet", store.state.value.automationSetupIssue?.automationId, "A list read before the create ended says nothing about it")

            // The list has "auto-a" turned on and without a project.
            store.reportAutomationSetupIssue(setupIssue("auto-a", missingProject = "ledger-svc"))
            store.refreshAutomations(client = client, includeAllOnlineLocalHosts = true)
            assertEquals("ledger-svc", store.state.value.automationSetupIssue?.missingProject)
            assertEquals(false, store.state.value.automationSetupIssue?.isNotEnabled, "It is on by now")

            store.reportAutomationSetupIssue(setupIssue("auto-a"))
            store.refreshAutomations(client = client, includeAllOnlineLocalHosts = true)
            assertEquals(null, store.state.value.automationSetupIssue)
        }
    }

    @Test
    fun theUserSettlesTheNoticeAboutANewAutomation() = runTest {
        val store = WorkspaceAndAutomationStore()
        fun showPaused() {
            store.seedAutomation("auto-a", isEnabled = false)
            store.reportAutomationSetupIssue(setupIssue("auto-a"))
            assertEquals("auto-a", store.state.value.automationSetupIssue?.automationId)
        }

        showPaused()
        store.deleteAutomation(client = null, automationId = "auto-a")
        assertEquals(null, store.state.value.automationSetupIssue, "Deleted")

        showPaused()
        store.dismissAutomationSetupIssue()
        assertEquals(null, store.state.value.automationSetupIssue, "Dismissed")

        showPaused()
        store.resetAutomationReadStatus()
        assertEquals(null, store.state.value.automationSetupIssue, "Another computer is shown")
    }

    @Test
    fun onlyAComputerThatAgreesToResumeSettlesTheNotice() = runTest {
        withContext(Dispatchers.Default) {
            val store = WorkspaceAndAutomationStore()
            store.seedAutomation("auto-a", isEnabled = false)
            store.reportAutomationSetupIssue(setupIssue("auto-a"))

            store.resumeAutomation(client = rejectingClient(), automationId = "auto-a")
            assertEquals("auto-a", store.state.value.automationSetupIssue?.automationId, "Refused again")
            assertEquals(AutomationSectionKind.PAUSED, store.state.value.automations.single().section)

            store.resumeAutomation(client = relayClient(failsHostB = MutableStateFlow(false)), automationId = "auto-a")
            assertEquals(null, store.state.value.automationSetupIssue)
        }
    }

    @Test
    fun aLateNoticeAboutThePreviousComputerIsDropped() = runTest {
        val store = WorkspaceAndAutomationStore()
        val readGeneration = store.state.value.automationsReadGeneration
        store.resetAutomationReadStatus()

        store.reportAutomationSetupIssue(setupIssue("auto-a"), readGeneration)

        assertEquals(null, store.state.value.automationSetupIssue)
    }

    @Test
    fun anExpiredCloudSignInIsNamedWhileTheHostsStillAnswer() = runTest {
        withContext(Dispatchers.Default) {
            val store = WorkspaceAndAutomationStore()

            store.refreshAutomations(client = clientWithExpiredCloudSignIn(), includeAllOnlineLocalHosts = true)

            assertEquals(setOf("auto-a", "auto-b"), store.automationIds())
            assertEquals(listOf("Antigravity Cloud"), store.state.value.signInRequiredAutomationHostNames)
            assertTrue(store.state.value.unavailableAutomationHostNames.isEmpty())
            assertFalse(store.state.value.hasCompleteAutomationList)
        }
    }

    @Test
    fun anExpiredSignInIsNotAnEmptyCloudList() = runTest {
        withContext(Dispatchers.Default) {
            assertFailsWith<AntigravityRpcError.Unauthorized> {
                clientWithExpiredCloudSignIn().loadAutomations(
                    targetInstanceUuid = DirectOnePlatformCodec.CLOUD_TRIGGER_ORIGIN_UUID,
                )
            }
        }
    }

    @Test
    fun anAnswerAboutThePreviousHostsIsDropped() = runTest {
        withContext(Dispatchers.Default) {
            val store = WorkspaceAndAutomationStore()
            val client = relayClient(
                failsHostB = MutableStateFlow(false),
                beforeAnswer = { store.resetAutomationReadStatus() },
            )

            store.refreshAutomations(client = client, includeAllOnlineLocalHosts = true)

            assertTrue(store.automationIds().isEmpty())
            assertFalse(store.state.value.hasLoadedAutomations)
            assertFalse(store.state.value.isLoadingAutomations)
        }
    }

    @Test
    fun everyOnlineHostIsRead() = runTest {
        withContext(Dispatchers.Default) {
            val hosts = (1..9).map { "aaaaaaaa-0000-4000-8000-00000000000$it" }
            val roster = hosts.joinToString(",", prefix = "[[", postfix = "],5]") {
                """["$it",["mac-${it.last()}","2.35.0",true],1,[1740000000,0]]"""
            }
            val store = WorkspaceAndAutomationStore()

            store.refreshAutomations(
                client = relayClient(failsHostB = MutableStateFlow(false), roster = roster),
                includeAllOnlineLocalHosts = true,
            )

            assertEquals(('a'..'i').map { "auto-$it" }.toSet(), store.automationIds())
        }
    }

    private fun clientWithExpiredCloudSignIn() = relayClient(
        failsHostB = MutableStateFlow(false),
        cloudTriggers = null,
        directCloudStatus = HttpStatusCode.Unauthorized,
    )

    private fun rejectingClient(): AntigravityKmpRpcClient = AntigravityKmpRpcClient(
        host = RemoteHostInstance(
            instanceId = HOST_A,
            hostname = "alpha-mac",
            endpointUrl = "http://127.0.0.1:42100",
            channel = RemoteConnectionChannel.DIRECT_HOST,
            isOnline = true,
        ),
        httpClientOverride = HttpClient(MockEngine { respond("{}", HttpStatusCode.Unauthorized, JSON_HEADERS) }),
    )

    private fun WorkspaceAndAutomationStore.automationIds(): Set<String> =
        state.value.automations.map { it.id }.toSet()

    private fun setupIssue(id: String, missingProject: String? = null) =
        AutomationSetupIssue(automationId = id, title = "Nightly check", missingProject = missingProject, isNotEnabled = true)

    private fun WorkspaceAndAutomationStore.seedAutomation(id: String, isEnabled: Boolean = true) = seedFixture(
        projects = emptyList(),
        automations = listOf(
            AutomationItem(
                id = id,
                title = "Nightly check",
                projectSlug = "This Computer",
                scheduleSummary = "Daily 09:00",
                section = if (isEnabled) AutomationSectionKind.SCHEDULED else AutomationSectionKind.PAUSED,
                nextRunText = "Scheduled",
                lastRunText = "Never run",
                originInstanceUuid = HOST_A,
            ),
        ),
        availableRepos = emptyList(),
        contextCandidates = emptyList(),
    )

    private fun directClient(failsEvents: MutableStateFlow<Boolean>): AntigravityKmpRpcClient {
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/GetSidecarEvents") && failsEvents.value ->
                    respond("{}", HttpStatusCode.ServiceUnavailable, JSON_HEADERS)
                path.endsWith("/GetSidecarEvents") -> respond(RUN_EVENTS, HttpStatusCode.OK, JSON_HEADERS)
                path.endsWith("/GetSidecars") -> respond(sidecars("auto-a"), HttpStatusCode.OK, JSON_HEADERS)
                else -> respond("{}", HttpStatusCode.OK, JSON_HEADERS)
            }
        }
        return AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = HOST_A,
                hostname = "alpha-mac",
                endpointUrl = "http://127.0.0.1:42100",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                isOnline = true,
            ),
            httpClientOverride = HttpClient(engine),
        )
    }

    /** A relay with two hosts. [cloudTriggers] is the answer to a Cloud read; `null` makes that read fail. */
    private fun relayClient(
        failsHostB: MutableStateFlow<Boolean>,
        roster: String = ROSTER,
        cloudTriggers: String? = "{}",
        requests: MutableStateFlow<List<String>> = MutableStateFlow(emptyList()),
        directCloudStatus: HttpStatusCode = HttpStatusCode.NotImplemented,
        beforeAnswer: () -> Unit = {},
    ): AntigravityKmpRpcClient {
        val engine = MockEngine { request ->
            val body = when (val content = request.body) {
                is ByteArrayContent -> content.bytes().decodeToString()
                is TextContent -> content.text
                else -> ""
            }
            requests.update { it + body }
            when {
                request.url.encodedPath.endsWith("/ListTriggers") ->
                    respond("not offered", directCloudStatus)
                body.contains("/ListTriggers") && cloudTriggers == null ->
                    respond("bad gateway", HttpStatusCode.BadGateway)
                body.contains("/ListTriggers") ->
                    respond(proxied(cloudTriggers.orEmpty()), HttpStatusCode.OK, PROTOBUF_JSON_HEADERS)
                request.url.encodedPath.endsWith("/ListInstances") ->
                    respond(roster, HttpStatusCode.OK, PROTOBUF_JSON_HEADERS)
                body.contains("/GetSidecars") && body.contains(HOST_B) && failsHostB.value ->
                    respond("bad gateway", HttpStatusCode.BadGateway)
                body.contains("/GetSidecars") -> {
                    beforeAnswer()
                    val hostNumber = HOST_NUMBER.find(body)?.groupValues?.get(1)?.toInt() ?: 1
                    respond(proxied(sidecars("auto-${'a' + hostNumber - 1}")), HttpStatusCode.OK, PROTOBUF_JSON_HEADERS)
                }
                else -> respond(proxied("{}"), HttpStatusCode.OK, PROTOBUF_JSON_HEADERS)
            }
        }
        return AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = HOST_A,
                hostname = "alpha-mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$HOST_A",
                isOnline = true,
            ),
            sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
            resolvedInstanceUuid = HOST_A,
            relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
            httpClientOverride = HttpClient(engine),
        )
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun proxied(json: String): String =
        """["${Base64.encode(json.encodeToByteArray())}",[["content-type","application/json"]]]"""

    private fun sidecars(id: String): String =
        """{"sidecars":[{"sidecarId":"$id","status":"SIDECAR_STATUS_RUNNING","config":{"builtin":"schedule",""" +
            """"displayName":"Nightly check","args":["CRON_TZ=UTC 0 9 * * *","agentapi","new-conversation","--","Check"]},""" +
            """"userConfig":{"enabled":true}}]}"""

    private companion object {
        const val HOST_A = "aaaaaaaa-0000-4000-8000-000000000001"
        const val HOST_B = "bbbbbbbb-0000-4000-8000-000000000002"
        val HOST_NUMBER = Regex("-8000-(\\d{12})")
        const val ROSTER =
            """[[["$HOST_A",["alpha-mac","2.35.0",true],1,[1740000000,0]],["$HOST_B",["beta-mac","2.35.0",true],1,[1740000000,0]]],5]"""
        const val ROSTER_WITH_HOST_B_OFFLINE =
            """[[["$HOST_A",["alpha-mac","2.35.0",true],1,[1740000000,0]],["$HOST_B",["beta-mac","2.35.0",true],2,[1740000000,0]]],5]"""
        const val CLOUD_TRIGGERS =
            """{"triggers":[{"triggerId":"auto-cloud","displayName":"Cloud check","prompt":"Check","state":"TRIGGER_STATE_ACTIVE"}]}"""
        const val RUN_EVENTS =
            """{"events":[{"timestampMs":"1797838226000","payload":{"newConversation":{"conversationId":"cas-run-1","prompt":"Check"}}}]}"""
        val JSON_HEADERS = headersOf(HttpHeaders.ContentType, "application/json")
        val PROTOBUF_JSON_HEADERS = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
    }
}
