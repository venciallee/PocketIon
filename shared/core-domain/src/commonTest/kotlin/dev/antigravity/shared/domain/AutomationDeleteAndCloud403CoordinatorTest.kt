package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AntigravityCloudDetector
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.BackendHandshakeResult
import dev.antigravity.shared.protocol.ProtobufStepCodec
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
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

class AutomationDeleteAndCloud403CoordinatorTest {

    private fun pbVarint(field: Int, value: Long): ByteArray =
        ProtobufStepCodec.encodeVarint(((field shl 3) or 0).toULong()) + ProtobufStepCodec.encodeVarint(value.toULong())

    private fun pbLen(field: Int, payload: ByteArray): ByteArray =
        ProtobufStepCodec.encodeVarint(((field shl 3) or 2).toULong()) +
            ProtobufStepCodec.encodeVarint(payload.size.toULong()) + payload

    private fun pbStr(field: Int, text: String): ByteArray =
        pbLen(field, text.encodeToByteArray())

    private fun buildCloudConversationEntry(
        id: String,
        title: String,
        updatedEpochSec: Long,
    ): ByteArray = pbStr(1, title) +
        pbVarint(2, 5L) +
        pbLen(3, pbVarint(1, updatedEpochSec)) +
        pbStr(4, id) +
        pbVarint(5, 1L)

    @Test
    fun testPoisonedLocalCacheSummarySelfHealsOnHydrateAndReconcilesLocalProject() = runTest {
        val localProjUuid = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"
        val storage = InMemoryProjectionStorage()
        storage.saveHostShards(
            listOf(
                HostProjectionShard(
                    hostKey = "host:mac-dev-01",
                    instanceId = "mac-dev-01",
                    hostname = "dev-mac",
                    isCloud = false,
                    summaries = listOf(
                        CascadeSummary(
                            cascadeId = "local-poisoned-01",
                            title = "Evening Hydration Reminder",
                            workspaceUri = "cloud://$localProjUuid",
                            projectSlug = localProjUuid,
                            branchName = "",
                            status = CortexStepStatus.DONE,
                            stepCount = 6,
                            updatedAtEpochMs = 1_740_000_200_000L,
                            isCloud = true,
                            cloudProjectId = localProjUuid,
                            originInstanceUuid = "mac-dev-01",
                            originHostName = "dev-mac",
                        ),
                    ),
                    projects = listOf(
                        ProjectWorkspace(
                            id = "sample-svc",
                            name = "sample-svc",
                            pathDisplay = "/Users/dev/sample-svc",
                            workspaceUri = "file:///Users/dev/sample-svc",
                            runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
                            hostName = "dev-mac",
                            activeBranch = "main",
                            localProjectId = localProjUuid,
                            originInstanceUuid = "mac-dev-01",
                        ),
                    ),
                ),
            ),
        )

        val syncStore = ConversationSyncStore(scope = this, projectionStorage = storage)
        syncStore.hydrateFromCache()

        val healed = syncStore.state.value.summaries.firstOrNull { it.cascadeId == "local-poisoned-01" }
        assertTrue(healed != null, "Healed summary should be hydrated from local shard")
        assertFalse(healed.isCloud, "Poisoned local summary must self-heal to isCloud=false")
        assertNull(healed.cloudProjectId)
        assertEquals(localProjUuid, healed.localProjectId)
        assertEquals("sample-svc", healed.projectSlug, "Local projectId should resolve to local project display name")
        assertEquals("file:///Users/dev/sample-svc", healed.workspaceUri)
        assertFalse(
            syncStore.state.value.projects.any { it.name == localProjUuid },
            "Raw UUID must never appear as a reconciled project",
        )
    }

    @Test
    fun testCoordinatorSyncSteps403KeepsCloudSessionOnlineWhile401MarksReauthRequired() = runTest {
        withContext(Dispatchers.Default) {
            var getConvStatus = HttpStatusCode.Forbidden
            val cloudCid = "projects/demo-proj/locations/global/conversations/cid-deleted-403"
            val macUuid = "mac-dev-01"
            val pb403Status = pbVarint(1, 7L) + pbStr(2, "The caller does not have permission")
            val pb401Status = pbVarint(1, 16L) + pbStr(2, "Request had invalid authentication credentials.")

            val engine = MockEngine { req ->
                val url = req.url.toString()
                val method = req.url.encodedPath.substringAfterLast('/')
                when {
                    url.contains("ApiService/ListInstances") -> respond(
                        content = """[[["$macUuid",["dev-mac","2.36.0",true],2,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    req.url.host == "aicode.clients6.google.com" && method == "GetConversation" -> {
                        val payload = if (getConvStatus == HttpStatusCode.Unauthorized) pb401Status else pb403Status
                        respond(payload, getConvStatus, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                    }
                    req.url.host == "aicode.clients6.google.com" -> respond(
                        content = ByteArray(0),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                    )
                    else -> respond("Desktop offline", HttpStatusCode.ServiceUnavailable)
                }
            }

            val coordinator = AntigravityCoreCoordinator(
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
                        httpClientOverride = HttpClient(engine),
                    )
                },
            )

            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$macUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                startSummaryStream = false,
            )
            assertTrue(coordinator.connectionStore.state.value.isCloudOnline)
            assertFalse(coordinator.connectionStore.state.value.requiresCloudSignIn)

            // 1. Resource-level 403 on GetConversation throws HttpError(403) WITHOUT triggering requiresCloudSignIn
            val err403 = assertFailsWith<AntigravityRpcError.HttpError> {
                coordinator.syncSteps(cascadeId = cloudCid, isCloud = true)
            }
            assertEquals(403, err403.statusCode)
            assertFalse(
                coordinator.connectionStore.state.value.requiresCloudSignIn,
                "Resource-level 403 must NOT kick out Google Sign-In",
            )
            assertTrue(coordinator.connectionStore.state.value.isCloudOnline)

            // 2. Genuine HTTP 401 still throws Unauthorized and marks requiresCloudSignIn=true
            getConvStatus = HttpStatusCode.Unauthorized
            assertFailsWith<AntigravityRpcError.Unauthorized> {
                coordinator.syncSteps(cascadeId = cloudCid, isCloud = true)
            }
            assertTrue(
                coordinator.connectionStore.state.value.requiresCloudSignIn,
                "Genuine HTTP 401 must still trigger Google Sign-In re-authentication",
            )
        }
    }

    @Test
    fun testCoordinatorDeleteCloudTriggerAutomationEvictsStaleLinkedConversationAndRefreshes() = runTest {
        withContext(Dispatchers.Default) {
            var deleteTriggerCalls = 0
            var failDelete = false
            val macUuid = "mac-dev-01"
            val triggerId = "projects/demo-proj/locations/global/triggers/trig-water"
            val qualifiedCid = "projects/demo-proj/locations/global/conversations/cid-water-01"
            val bareCid = "cid-water-01"
            val survivorCid = "projects/demo-proj/locations/global/conversations/cid-keep-02"
            val survivorListResp = pbLen(
                1,
                buildCloudConversationEntry(
                    id = survivorCid,
                    title = "Active Project Chat",
                    updatedEpochSec = 1_740_000_800L,
                ),
            )

            val engine = MockEngine { req ->
                val url = req.url.toString()
                val method = req.url.encodedPath.substringAfterLast('/')
                when {
                    url.contains("ApiService/ListInstances") -> respond(
                        content = """[[["$macUuid",["dev-mac","2.36.0",true],2,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    req.url.host == "aicode.clients6.google.com" && method == "DeleteTrigger" -> {
                        deleteTriggerCalls += 1
                        if (failDelete) {
                            respond("Server error", HttpStatusCode.InternalServerError)
                        } else {
                            respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                        }
                    }
                    req.url.host == "aicode.clients6.google.com" && method == "ListConversations" -> respond(
                        content = survivorListResp,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                    )
                    req.url.host == "aicode.clients6.google.com" -> respond(
                        content = ByteArray(0),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                    )
                    else -> respond("Desktop offline", HttpStatusCode.ServiceUnavailable)
                }
            }

            val coordinator = AntigravityCoreCoordinator(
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
                        httpClientOverride = HttpClient(engine),
                    )
                },
            )

            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$macUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                startSummaryStream = false,
            )

            val triggerItem = AutomationItem(
                id = triggerId,
                title = "Evening Hydration Reminder",
                projectSlug = "Antigravity Cloud",
                scheduleSummary = "Every day at 20:00",
                section = AutomationSectionKind.SCHEDULED,
                nextRunText = "Today 20:00",
                lastRunText = "Yesterday",
                lastRunCascadeId = qualifiedCid,
                originInstanceUuid = "cloud:aicode",
            )
            coordinator.workspaceStore.seedFixture(
                projects = emptyList(),
                automations = listOf(triggerItem),
                availableRepos = emptyList(),
                contextCandidates = emptyList(),
            )
            val host = coordinator.connectionStore.state.value.activeHost!!
            coordinator.conversationSyncStore.applyHandshake(
                host = host,
                handshake = BackendHandshakeResult(
                    latencyMs = 10,
                    workspaces = emptyList(),
                    summaries = listOf(
                        CascadeSummary(
                            cascadeId = bareCid,
                            title = "Evening Hydration Reminder",
                            workspaceUri = "",
                            projectSlug = "Recents",
                            branchName = "",
                            status = CortexStepStatus.DONE,
                            stepCount = 3,
                            updatedAtEpochMs = 1_740_000_100_000L,
                            isCloud = true,
                            originHostName = "Antigravity",
                        ),
                    ),
                    isSelectedHostOnline = true,
                    isCloudReachable = true,
                    initialSyncCompleted = true,
                ),
            )

            // 1. If DeleteTrigger fails (500 with 3x backoff retry) and rolls back, summary must NOT be evicted
            failDelete = true
            coordinator.deleteAutomation(triggerId)
            val callsAfterFailure = deleteTriggerCalls
            assertTrue(callsAfterFailure >= 1, "DeleteTrigger must be attempted at least once")
            assertTrue(coordinator.workspaceStore.state.value.automations.any { it.id == triggerId })
            assertTrue(
                coordinator.conversationSyncStore.state.value.summaries.any {
                    AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, qualifiedCid)
                },
            )

            // 2. When DeleteTrigger succeeds, automation + stale linked conversation are evicted and survivor refreshes
            failDelete = false
            coordinator.deleteAutomation(triggerId)
            assertEquals(callsAfterFailure + 1, deleteTriggerCalls)
            assertFalse(coordinator.workspaceStore.state.value.automations.any { it.id == triggerId })
            assertFalse(
                coordinator.conversationSyncStore.state.value.summaries.any {
                    AntigravityCloudDetector.matchesCascadeIdentifier(it.cascadeId, qualifiedCid)
                },
                "Deleted Cloud Trigger's stale linked conversation must be evicted from summaries/search",
            )
            assertTrue(
                coordinator.conversationSyncStore.state.value.summaries.any { it.cascadeId == survivorCid },
                "Surviving Cloud conversations must be synced after deleteAutomation",
            )
        }
    }

    @Test
    fun testExplicitRefreshLatestStepsBypassesDirectCloudMissingCacheWhilePreloadHonorsIt() = runTest {
        withContext(Dispatchers.Default) {
            val bareCloudUuid = "11111111-2222-3333-4444-555555555555"
            val macUuid = "mac-dev-01"
            var getConvCalls = 0
            val pb404Status = pbVarint(1, 5L) + pbStr(2, "Conversation not found")

            val engine = MockEngine { req ->
                val url = req.url.toString()
                val method = req.url.encodedPath.substringAfterLast('/')
                when {
                    url.contains("ApiService/ListInstances") -> respond(
                        content = """[[["$macUuid",["dev-mac","2.36.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    req.url.host == "aicode.clients6.google.com" && method == "GetConversation" -> {
                        getConvCalls += 1
                        respond(pb404Status, HttpStatusCode.NotFound, headersOf(HttpHeaders.ContentType, "application/x-protobuf"))
                    }
                    req.url.host == "aicode.clients6.google.com" -> respond(
                        content = ByteArray(0),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/x-protobuf"),
                    )
                    else -> respond("Desktop offline", HttpStatusCode.ServiceUnavailable)
                }
            }

            val coordinator = AntigravityCoreCoordinator(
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
                        httpClientOverride = HttpClient(engine),
                    )
                },
            )

            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$macUuid",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                startSummaryStream = false,
            )

            // 1. Initial sync hits Direct Cloud -> 404 -> marks bareCloudUuid missing in cache
            val firstErr = assertFailsWith<AntigravityRpcError.HttpError> {
                coordinator.syncSteps(cascadeId = bareCloudUuid, isCloud = true)
            }
            assertEquals(404, firstErr.statusCode)
            val callsAfterFirst = getConvCalls
            assertTrue(callsAfterFirst >= 1, "Initial fetch must probe GetConversation")

            // 2. Background preload must honor directCloudMissingCascadeIds (0 extra HTTP probes)
            runCatching {
                coordinator.preloadSteps(cascadeId = bareCloudUuid, isCloud = true)
            }
            assertEquals(callsAfterFirst, getConvCalls, "Background preload must stay short-circuited by missing cache")

            // 3. Explicit user retry (`refreshLatestSteps`) must clear missing cache and re-probe Cloud
            val retryErr = assertFailsWith<AntigravityRpcError.HttpError> {
                coordinator.refreshLatestSteps(cascadeId = bareCloudUuid, isCloud = true)
            }
            assertEquals(404, retryErr.statusCode)
            assertTrue(
                getConvCalls > callsAfterFirst,
                "Explicit Retry (refreshLatestSteps) must clear directCloudMissingCascadeIds and probe GetConversation again",
            )
        }
    }

    @Test
    fun testLocalFileWorkspaceNeverHijackedBySameNameCloudProjectOrStaleCloudHint() = runTest {
        withContext(Dispatchers.Default) {
            val localCid = "22222222-3333-4444-5555-666666666666"
            val macUuid = "mac-dev-01"
            val cloudProj = ProjectWorkspace(
                id = "cloud:sample-repo",
                name = "SampleRepo",
                pathDisplay = "Antigravity Cloud",
                workspaceUri = "cloud://sample-repo",
                runtime = ProjectRuntimeTarget.CLOUD,
                hostName = "Antigravity Cloud",
                cloudProjectId = "projects/demo/locations/global/projects/sample-repo",
            )
            val localProj = ProjectWorkspace(
                id = "local:sample-repo",
                name = "SampleRepo",
                pathDisplay = "~/code/SampleRepo",
                workspaceUri = "file:///Users/dev/code/SampleRepo",
                runtime = ProjectRuntimeTarget.MAC_BOOK_PRO,
                hostName = "dev-mac",
                originInstanceUuid = macUuid,
            )
            val localSummary = CascadeSummary(
                cascadeId = localCid,
                title = "Network Troubleshooting",
                workspaceUri = "file:///Users/dev/code/SampleRepo",
                projectSlug = "SampleRepo",
                branchName = "main",
                status = CortexStepStatus.IN_PROGRESS,
                stepCount = 4,
                updatedAtEpochMs = 1_740_000_200_000L,
                isCloud = false,
                originInstanceUuid = macUuid,
                originHostName = "dev-mac",
            )

            val coordinator = AntigravityCoreCoordinator(
                projectionStorage = InMemoryProjectionStorage(),
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
                enablePostConnectHydration = false,
            )
            coordinator.workspaceStore.seedFixture(
                projects = listOf(cloudProj, localProj),
                automations = emptyList(),
                availableRepos = emptyList(),
                contextCandidates = emptyList(),
            )
            val host = RemoteHostInstance(
                instanceId = macUuid,
                hostname = "dev-mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$macUuid",
                isOnline = true,
            )
            coordinator.conversationSyncStore.applyHandshake(
                host = host,
                handshake = BackendHandshakeResult(
                    latencyMs = 10,
                    workspaces = emptyList(),
                    summaries = listOf(localSummary),
                ),
            )
            // Even if a caller passes a stale `isCloud = true` hint to startLiveChatStream, the concrete local
            // `file://` summary must stay local and never be classified as Cloud.
            coordinator.startLiveChatStream(cascadeId = localCid, isCloud = true, instanceUuidOverride = macUuid)
            coordinator.stopLiveChatStream()

            assertFalse(
                coordinator.isSummaryCloudRuntime(localCid, localSummary),
                "Concrete local file:// summary must never be hijacked by a same-name Cloud project or stale Cloud hint",
            )
        }
    }
}
