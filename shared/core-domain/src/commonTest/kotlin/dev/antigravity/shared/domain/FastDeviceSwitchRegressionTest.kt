package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentPermissionPreset
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.ProjectRuntimeTarget
import dev.antigravity.shared.model.ProjectWorkspace
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.SlashCommandItem
import dev.antigravity.shared.model.WorkspaceInfo
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.KeyValuePreferencesStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.ReadTtlPolicy
import dev.antigravity.shared.protocol.RelayInstanceInfo
import dev.antigravity.shared.protocol.RelayInstanceStatus
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.TimeSource

class FastDeviceSwitchRegressionTest {

    private val hostAUuid = "11111111-aaaa-4444-8888-aaaaaaaaaaaa"
    private val hostBUuid = "22222222-bbbb-4444-8888-bbbbbbbbbbbb"
    private val hostAName = "Host-Alpha"
    private val hostBName = "Host-Beta"
    private val validRelayApiKey = "AI" + "zaSyFASTSWITCHBENCH00000000000000000"

    private fun extractProxyMethod(body: String): String {
        val m = Regex(""""[^"]*/([A-Za-z0-9_]+)"""").find(body)
        return m?.groupValues?.get(1) ?: ""
    }

    private fun extractProxyTargetUuid(body: String): String {
        val m = Regex("""\[\s*"([0-9a-fA-F-]{8,})"""").find(body)
        return m?.groupValues?.get(1) ?: ""
    }

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    private fun wrapProxyJsonResponse(innerJson: String): String {
        val b64 = kotlin.io.encoding.Base64.encode(innerJson.encodeToByteArray())
        return """["$b64",[["content-type","application/json"]]]"""
    }

    @Test
    fun testHotCacheSwitchAtoBNotBlockedBySlowOldRequestOr5sProjectIndexAndMeasures5Milestones() = runTest {
        withContext(Dispatchers.Default) {
            val metricsMutex = Mutex()
            var listInstancesCalls = 0
            var listProjectsCallsB = 0
            var summariesCallsB = 0
            var workspacesCallsB = 0
            val slowOldRequestGate = CompletableDeferred<Unit>()
            val slowProjectIndexGate = CompletableDeferred<Unit>()
            var releaseSlowOldRequest = false

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = (request.body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString()
                    ?: (request.body as? io.ktor.http.content.TextContent)?.text
                    ?: ""
                when {
                    path.endsWith("/ListInstances") -> {
                        metricsMutex.withLock { listInstancesCalls += 1 }
                        respond(
                            content = """[[["$hostAUuid",["$hostAName","2.40.0",true],1,[1740000000,0]],["$hostBUuid",["$hostBName","2.40.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val method = extractProxyMethod(bodyText)
                        val target = extractProxyTargetUuid(bodyText)
                        when {
                            method == "GetWorkspaceInfos" && target == hostAUuid -> {
                                if (!releaseSlowOldRequest) {
                                    // Simulates a 10s slow-cancelling old Host A request during switch
                                    slowOldRequestGate.await()
                                }
                                respond(
                                    content = wrapProxyJsonResponse("""{"workspaces":[{"workspaceUri":"file:///Users/dev/alpha-repo","displayName":"alpha-repo"}]}"""),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            method == "GetAllCascadeTrajectories" && target == hostAUuid -> {
                                respond(
                                    content = wrapProxyJsonResponse("""{"trajectorySummaries":{"cas-a-1":{"summary":"Alpha Task","stepCount":4,"status":"CASCADE_RUN_STATUS_IDLE","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/alpha-repo"}]}}}"""),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            method == "GetWorkspaceInfos" && target == hostBUuid -> {
                                metricsMutex.withLock { workspacesCallsB += 1 }
                                delay(40)
                                respond(
                                    content = wrapProxyJsonResponse("""{"workspaces":[{"workspaceUri":"file:///Users/dev/beta-repo","displayName":"beta-repo"}]}"""),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            method == "GetAllCascadeTrajectories" && target == hostBUuid -> {
                                metricsMutex.withLock { summariesCallsB += 1 }
                                // Section 3.1 synthetic delay: B summaries return in 300ms
                                delay(300)
                                respond(
                                    content = wrapProxyJsonResponse("""{"trajectorySummaries":{"cas-b-fresh":{"summary":"Beta Latest Marker","stepCount":6,"status":"CASCADE_RUN_STATUS_IDLE","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/beta-repo"}]}}}"""),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            method == "ListProjects" && target == hostBUuid -> {
                                metricsMutex.withLock { listProjectsCallsB += 1 }
                                // Section 3.1 synthetic delay: Project index stalled for 5s
                                slowProjectIndexGate.await()
                                respond(
                                    content = wrapProxyJsonResponse("""{"projectIds":["proj-beta-enriched"]}"""),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            method == "ReadProject" && target == hostBUuid -> {
                                respond(
                                    content = wrapProxyJsonResponse("""{"project":{"id":"proj-beta-enriched","name":"Beta Enriched","folders":[{"uri":"file:///Users/dev/beta-repo"}]}}"""),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            else -> respond(
                                content = wrapProxyJsonResponse("{}"),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond(
                        content = "{}",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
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
                        httpClientOverride = HttpClient(engine),
                    )
                },
            )

            // Seed connected Cloud Relay state with cached projections for both Host A and Host B
            releaseSlowOldRequest = true
            val handshake = coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostAUuid",
                sessionCookie = "SID=test; SAPISID=test",
                authUser = "0",
                resolvedInstanceUuid = hostAUuid,
                hostName = hostAName,
                relayApiKey = validRelayApiKey,
                startSummaryStream = false,
            )
            assertTrue(handshake.isSelectedHostOnline, "Initial relay connection should succeed")
            coordinator.connectionStore.syncRelayInstances(
                instances = listOf(
                    RelayInstanceInfo(uuid = hostAUuid, name = hostAName, version = "2.40.0", status = RelayInstanceStatus.CONNECTED),
                    RelayInstanceInfo(uuid = hostBUuid, name = hostBName, version = "2.40.0", status = RelayInstanceStatus.CONNECTED),
                ),
                latencyMs = 20,
                succeededInstanceUuids = listOf(hostAUuid, hostBUuid),
            )
            // Seed cached Host B shard (hot memory cache)
            coordinator.conversationSyncStore.seedFixtureData(
                workspaces = listOf(
                    WorkspaceInfo("file:///Users/dev/alpha-repo", "alpha-repo", originInstanceUuid = hostAUuid, originHostName = hostAName),
                    WorkspaceInfo("file:///Users/dev/beta-repo", "beta-repo", originInstanceUuid = hostBUuid, originHostName = hostBName),
                ),
                projects = listOf(
                    ProjectWorkspace("local:alpha", "alpha-repo", "~/alpha-repo", "file:///Users/dev/alpha-repo", ProjectRuntimeTarget.MAC_BOOK_PRO, hostAName, originInstanceUuid = hostAUuid),
                    ProjectWorkspace("local:beta", "beta-repo", "~/beta-repo", "file:///Users/dev/beta-repo", ProjectRuntimeTarget.MAC_BOOK_PRO, hostBName, originInstanceUuid = hostBUuid),
                ),
                summaries = listOf(
                    CascadeSummary(cascadeId = "cas-a-1", title = "Alpha Cached", status = CortexStepStatus.DONE, stepCount = 4, workspaceUri = "file:///Users/dev/alpha-repo", originInstanceUuid = hostAUuid, originHostName = hostAName),
                    CascadeSummary(cascadeId = "cas-b-cached", title = "Beta Cached", status = CortexStepStatus.DONE, stepCount = 3, workspaceUri = "file:///Users/dev/beta-repo", originInstanceUuid = hostBUuid, originHostName = hostBName),
                ),
            )

            // Start a slow 10s Host A refresh in background, then immediately switch A -> B
            releaseSlowOldRequest = false
            val scopeA = AgentsHostFilterScope.LocalHost(hostAUuid, hostAName)
            val scopeB = AgentsHostFilterScope.LocalHost(hostBUuid, hostBName)
            coordinator.selectHostScope(scopeA, entryPoint = DeviceSwitchEntryPoint.HOME_MENU)
            delay(30)

            val listCallsBeforeSwitch = metricsMutex.withLock { listInstancesCalls }
            val clickedAt = coordinator.deviceSwitchTelemetry.nowMs()
            coordinator.selectHostScope(
                targetScope = scopeB,
                entryPoint = DeviceSwitchEntryPoint.HOME_MENU,
                clickedAtMonotonicMs = clickedAt,
            )

            // 1. Immediate frame-0 invariants: selection visible, cached B ready, interactive ready, NOT blocked by 10s A or 5s index!
            assertEquals(scopeB, coordinator.connectionState.value.selectedHostScope)
            assertEquals(hostBUuid, coordinator.connectionState.value.activeHost?.instanceId)
            assertFalse(coordinator.connectionState.value.isSwitchingHost, "Local switch handover must release isSwitchingHost immediately")
            val immediateRec = coordinator.deviceSwitchTelemetry.latestRecord()
            assertNotNull(immediateRec)
            assertNotNull(immediateRec.selectionVisibleMs)
            assertNotNull(immediateRec.firstContentMs)
            assertNotNull(immediateRec.interactiveReadyMs)
            assertTrue(immediateRec.selectionVisibleMs!! < 200L, "selectionVisibleMs=${immediateRec.selectionVisibleMs} must be < 200ms")
            assertTrue(immediateRec.firstContentMs!! < 200L, "firstContentMs=${immediateRec.firstContentMs} must be < 200ms")
            assertTrue(immediateRec.interactiveReadyMs!! < 300L, "interactiveReadyMs=${immediateRec.interactiveReadyMs} must be < 300ms")
            assertFalse(immediateRec.toTargetHash.contains(hostBName), "Telemetry must anonymize host names")
            assertFalse(immediateRec.toTargetHash.contains(hostBUuid), "Telemetry must anonymize host UUIDs")

            // 2. Wait for B's 300ms summary sync to complete while BOTH 10s old A and 5s B ListProjects remain blocked!
            var reachedLatest = false
            for (i in 0 until 60) {
                if (coordinator.syncState.value.summaries.any { it.cascadeId == "cas-b-fresh" } &&
                    coordinator.deviceSwitchTelemetry.recordForId(immediateRec.switchId)?.latestReadyMs != null
                ) {
                    reachedLatest = true
                    break
                }
                delay(50)
            }
            assertTrue(reachedLatest, "Host B's 300ms summaries must apply without waiting for 10s old A or 5s project index")
            val afterSummaryRec = coordinator.deviceSwitchTelemetry.recordForId(immediateRec.switchId)!!
            assertNotNull(afterSummaryRec.remoteReadyMs)
            assertNotNull(afterSummaryRec.latestReadyMs)
            assertTrue(
                afterSummaryRec.latestReadyMs!! < 2_500L,
                "latestReadyMs=${afterSummaryRec.latestReadyMs} must NOT be blocked by 5s project index",
            )
            // Fast switch to known online relay host skips redundant sequential ListInstances
            assertEquals(
                listCallsBeforeSwitch,
                metricsMutex.withLock { listInstancesCalls },
                "Fast switch to known online host B must skip redundant sequential ListInstances",
            )

            // 3. Unblock background 5s project index and old A request; verify non-destructive completion
            slowProjectIndexGate.complete(Unit)
            slowOldRequestGate.complete(Unit)
            delay(150)
            assertTrue(
                coordinator.syncState.value.summaries.any { it.cascadeId == "cas-b-fresh" },
                "Background project index completion must never clear Host B summaries",
            )
            assertEquals(scopeB, coordinator.connectionState.value.selectedHostScope)
        }
    }

    /** Waits until the most recent device switch has finished its own sync with the target. */
    private suspend fun awaitLatestSwitchReady(coordinator: AntigravityCoreCoordinator) {
        val finished = withTimeoutOrNull(10_000) {
            while (coordinator.deviceSwitchTelemetry.latestRecord()?.latestReadyMs == null) {
                delay(10)
            }
        }
        assertNotNull(
            finished,
            "The switch did not finish: ${coordinator.deviceSwitchTelemetry.latestRecord()}, " +
                "state=${coordinator.connectionState.value.targetVerificationState}",
        )
    }

    @Test
    fun testRapidABASwitchRepeatedClicksAndStaleResponseIsolation() = runTest {
        withContext(Dispatchers.Default) {
            val metricsMutex = Mutex()
            var hostASummaryFetches = 0
            val hostASummaryFetchMarks = mutableListOf<TimeSource.Monotonic.ValueTimeMark>()
            var hostBSummaryFetches = 0
            val lateHostBGate = CompletableDeferred<Unit>()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = (request.body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString()
                    ?: (request.body as? io.ktor.http.content.TextContent)?.text
                    ?: ""
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostAUuid",["$hostAName","2.40.0",true],1,[1740000000,0]],["$hostBUuid",["$hostBName","2.40.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val method = extractProxyMethod(bodyText)
                        val target = extractProxyTargetUuid(bodyText)
                        when {
                            method == "GetAllCascadeTrajectories" && target == hostAUuid -> {
                                metricsMutex.withLock {
                                    hostASummaryFetches += 1
                                    hostASummaryFetchMarks += TimeSource.Monotonic.markNow()
                                }
                                respond(
                                    content = wrapProxyJsonResponse("""{"trajectorySummaries":{"cas-a-live":{"summary":"Alpha Live","stepCount":2,"status":"CASCADE_RUN_STATUS_IDLE","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/alpha-repo"}]}}}"""),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            method == "GetAllCascadeTrajectories" && target == hostBUuid -> {
                                metricsMutex.withLock { hostBSummaryFetches += 1 }
                                lateHostBGate.await()
                                respond(
                                    content = wrapProxyJsonResponse("""{"trajectorySummaries":{"cas-b-late":{"summary":"Beta Late","stepCount":2,"status":"CASCADE_RUN_STATUS_IDLE","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/beta-repo"}]}}}"""),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            method == "GetWorkspaceInfos" && target == hostAUuid -> respond(
                                content = wrapProxyJsonResponse("""{"workspaces":[{"workspaceUri":"file:///Users/dev/alpha-repo","displayName":"alpha-repo"}]}"""),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                            method == "GetWorkspaceInfos" && target == hostBUuid -> respond(
                                content = wrapProxyJsonResponse("""{"workspaces":[{"workspaceUri":"file:///Users/dev/beta-repo","displayName":"beta-repo"}]}"""),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                            else -> respond(
                                content = wrapProxyJsonResponse("{}"),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val prefs = InMemoryPreferencesStore()
            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = prefs,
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
                        httpClientOverride = HttpClient(engine),
                    ).apply {
                        // This test asserts micro-cache reuse, which is off by default with an injected HttpClient.
                        setReadMicroCacheEnabledForTesting(true)
                    }
                },
            )
            val handshake = coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostAUuid",
                sessionCookie = "SID=test; SAPISID=test",
                authUser = "0",
                resolvedInstanceUuid = hostAUuid,
                hostName = hostAName,
                relayApiKey = validRelayApiKey,
                startSummaryStream = false,
            )
            assertTrue(handshake.isSelectedHostOnline)

            val scopeA = AgentsHostFilterScope.LocalHost(hostAUuid, hostAName)
            val scopeB = AgentsHostFilterScope.LocalHost(hostBUuid, hostBName)

            // Switch to A, then repeat-click A -> idempotent (no second switch trace)
            coordinator.selectHostScope(scopeA, entryPoint = DeviceSwitchEntryPoint.HOME_MENU)
            val countAfterFirstA = coordinator.deviceSwitchTelemetry.records.value.size
            coordinator.selectHostScope(scopeA, entryPoint = DeviceSwitchEntryPoint.HOME_MENU)
            assertEquals(countAfterFirstA, coordinator.deviceSwitchTelemetry.records.value.size, "Repeated click on same target must be idempotent")
            // Let the switch's own fetch of A finish (and so fill the micro-cache) before leaving A: leaving
            // while it is in flight cancels it by design, so the return to A would legitimately refetch.
            // A's summaries being visible is not enough, because the handshake already loaded them once.
            awaitLatestSwitchReady(coordinator)

            // Rapid A -> B -> B (repeated) -> A while B is still in flight
            coordinator.selectHostScope(scopeB, entryPoint = DeviceSwitchEntryPoint.HOME_MENU)
            coordinator.selectHostScope(scopeB, entryPoint = DeviceSwitchEntryPoint.HOME_MENU)
            coordinator.selectHostScope(scopeA, entryPoint = DeviceSwitchEntryPoint.HOME_MENU)

            // Release late Host B response after we already returned to A
            lateHostBGate.complete(Unit)
            awaitLatestSwitchReady(coordinator)
            delay(250)

            assertEquals(scopeA, coordinator.connectionState.value.selectedHostScope)
            assertEquals(hostAUuid, coordinator.connectionState.value.activeHost?.instanceId)
            assertEquals("local:$hostAUuid|$hostAName", prefs.getString("antigravity.kmp.selectedHostScope.v1"))
            assertEquals(hostAUuid, coordinator.connectionStore.activeClient()?.currentResolvedInstanceUuid())
            assertTrue(coordinator.verifyMutationTargetBinding(expectedInstanceUuid = hostAUuid))
            // Read micro-cache preserved across A->B->A (A's cache wasn't globally wiped!)
            // Fetches beyond the first two are only legitimate once A's completed-summaries entry has
            // aged past its TTL; a refetch while it is still fresh means A->B->A wiped A's cache. Judging
            // by the gap (not a raw count) keeps this deterministic on slow runners, where the whole
            // sequence can outlive the 750 ms summaries TTL.
            val (aFetches, aFetchGapsMs) = metricsMutex.withLock {
                hostASummaryFetches to hostASummaryFetchMarks.zipWithNext { prev, next -> (next - prev).inWholeMilliseconds }
            }
            val refetchesWhileFresh = aFetchGapsMs.drop(1).filter { it < ReadTtlPolicy.SUMMARIES_MS - 100L }
            assertTrue(
                refetchesWhileFresh.isEmpty(),
                "A->B->A must not repeatedly nuke A's micro-cache (aFetches=$aFetches, gapsMs=$aFetchGapsMs)",
            )
        }
    }

    /** Runs [duringNextWrite] once, after a write has started and before its value lands. */
    private class InterruptiblePreferencesStore : KeyValuePreferencesStore {
        private val saved = InMemoryPreferencesStore()
        var duringNextWrite: (() -> Unit)? = null

        override fun getString(key: String): String? = saved.getString(key)

        override fun putString(key: String, value: String?) {
            duringNextWrite?.also { duringNextWrite = null }?.invoke()
            saved.putString(key, value)
        }
    }

    private fun connectionStoreSavingTo(preferences: KeyValuePreferencesStore): ConnectionDomainStore =
        AntigravityCoreCoordinator(
            preferencesStore = preferences,
            projectionStorage = InMemoryProjectionStorage(),
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        ).connectionStore

    @Test
    fun testDelayedScopeWriteDoesNotReplaceTheNewerSelection() {
        val scopeA = AgentsHostFilterScope.LocalHost(hostAUuid, hostAName)
        val scopeB = AgentsHostFilterScope.LocalHost(hostBUuid, hostBName)
        val preferences = InterruptiblePreferencesStore()
        val connectionStore = connectionStoreSavingTo(preferences)

        val generationB = connectionStore.selectHostScope(scopeB, persistSynchronously = false)
        preferences.duringNextWrite = { connectionStore.selectHostScope(scopeA) }

        val committed = connectionStore.persistSelectedHostScopePreference(scopeB, expectedSelectionGeneration = generationB)

        assertEquals(scopeA, connectionStore.state.value.selectedHostScope)
        assertEquals("local:$hostAUuid|$hostAName", preferences.getString("antigravity.kmp.selectedHostScope.v1"))
        assertFalse(committed, "B was replaced while it was being saved")
    }

    @Test
    fun testRemovingTheSelectedHostDoesNotReplaceASelectionMadeMeanwhile() = runTest {
        val scopeA = AgentsHostFilterScope.LocalHost(hostAUuid, hostAName)
        val hostA = RemoteHostInstance(hostAUuid, hostAName, "2.40.0", RemoteConnectionChannel.CLOUD_RELAY, "https://antigravity.google.com/r/$hostAUuid", isOnline = true)
        val hostB = RemoteHostInstance(hostBUuid, hostBName, "2.40.0", RemoteConnectionChannel.CLOUD_RELAY, "https://antigravity.google.com/r/$hostBUuid", isOnline = false)
        val preferences = InterruptiblePreferencesStore()
        val connectionStore = connectionStoreSavingTo(preferences)
        connectionStore.seedVerificationConnection(activeHost = hostA, knownHosts = listOf(hostA, hostB))
        connectionStore.selectHostScope(AgentsHostFilterScope.LocalHost(hostBUuid, hostBName))
        // Removing B falls back to A. The user picks the cloud while that fallback is being saved.
        preferences.duringNextWrite = {
            assertEquals(scopeA, connectionStore.state.value.selectedHostScope)
            connectionStore.selectHostScope(AgentsHostFilterScope.AntigravityCloud)
        }

        connectionStore.deleteOfflineHost(hostBUuid, isVerificationMode = true)

        assertEquals(AgentsHostFilterScope.AntigravityCloud, connectionStore.state.value.selectedHostScope)
        assertEquals("cloud", preferences.getString("antigravity.kmp.selectedHostScope.v1"))
    }

    @Test
    fun testOfflineHostStaysSelectedPreservesCacheAndBlocksWrongTargetWrites() = runTest {
        withContext(Dispatchers.Default) {
            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = InMemoryProjectionStorage(),
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
            )
            val hostA = RemoteHostInstance(hostAUuid, hostAName, "2.40.0", RemoteConnectionChannel.CLOUD_RELAY, "https://antigravity.google.com/r/$hostAUuid", isOnline = true)
            val hostB = RemoteHostInstance(hostBUuid, hostBName, "2.40.0", RemoteConnectionChannel.CLOUD_RELAY, "https://antigravity.google.com/r/$hostBUuid", isOnline = false)
            coordinator.connectionStore.seedVerificationConnection(
                activeHost = hostA,
                knownHosts = listOf(hostA, hostB),
                statusText = "Connected · $hostAName",
                isCloudOnline = true,
            )
            coordinator.isVerificationMode = false
            coordinator.connectionStore.syncRelayInstances(
                instances = listOf(
                    RelayInstanceInfo(uuid = hostAUuid, name = hostAName, version = "2.40.0", status = RelayInstanceStatus.CONNECTED),
                    RelayInstanceInfo(uuid = hostBUuid, name = hostBName, version = "2.40.0", status = RelayInstanceStatus.DISCONNECTED),
                ),
                latencyMs = 25,
                succeededInstanceUuids = listOf(hostAUuid),
            )
            // Seed cached summary for offline Host B + waiting approval on Host A
            coordinator.conversationSyncStore.seedFixtureData(
                workspaces = emptyList(),
                projects = emptyList(),
                summaries = listOf(
                    CascadeSummary(
                        cascadeId = "cas-a-waiting",
                        title = "Alpha Waiting Approval",
                        status = CortexStepStatus.WAITING,
                        stepCount = 4,
                        workspaceUri = "file:///Users/dev/alpha-repo",
                        originInstanceUuid = hostAUuid,
                        originHostName = hostAName,
                    ),
                    CascadeSummary(
                        cascadeId = "cas-b-offline-cache",
                        title = "Beta Offline Cached",
                        status = CortexStepStatus.DONE,
                        stepCount = 2,
                        workspaceUri = "file:///Users/dev/beta-repo",
                        originInstanceUuid = hostBUuid,
                        originHostName = hostBName,
                    ),
                ),
            )

            // Switch to offline Host B
            val scopeB = AgentsHostFilterScope.LocalHost(hostBUuid, hostBName)
            coordinator.selectHostScope(scopeB, entryPoint = DeviceSwitchEntryPoint.HOME_MENU)
            delay(50)

            // Host B stays selected, cached content preserved, Host A's waiting approval isolated from B
            assertEquals(scopeB, coordinator.connectionState.value.selectedHostScope)
            assertEquals(hostBUuid, coordinator.connectionState.value.activeHost?.instanceId)
            assertTrue(coordinator.connectionState.value.targetVerificationState is HostTargetVerificationState.UnverifiedOffline)
            val scopedForB = coordinator.syncState.value.summaries.filter { coordinator.summaryMatchesHostScope(it, scopeB) }
            assertEquals(listOf("cas-b-offline-cache"), scopedForB.map { it.cascadeId })
            assertFalse(
                coordinator.verifyMutationTargetBinding(expectedInstanceUuid = hostBUuid),
                "Offline Host B must not pass remote mutation target verification",
            )
            // Explicit switchToRelayInstance fails cleanly when no active client is bound (never silently succeeds)
            assertFailsWith<AntigravityRpcError.HttpError> {
                coordinator.switchToRelayInstance(RelayInstanceInfo(uuid = hostBUuid, name = hostBName, version = "2.40.0", status = RelayInstanceStatus.DISCONNECTED))
            }
        }
    }

    @Test
    fun testSummaryStreamDiffReuseAndCloudScopeStopsDesktopStream() = runTest {
        withContext(Dispatchers.Default) {
            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
                projectionStorage = InMemoryProjectionStorage(),
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
            )
            val hostA = RemoteHostInstance(hostAUuid, hostAName, "2.40.0", RemoteConnectionChannel.CLOUD_RELAY, "https://antigravity.google.com/r/$hostAUuid", isOnline = true)
            val dummyClient = AntigravityKmpRpcClient(
                host = hostA,
                httpClientOverride = HttpClient(MockEngine {
                    delay(10_000)
                    respond("", HttpStatusCode.OK)
                }),
            )

            val createdFirst = coordinator.conversationSyncStore.startSummarySubscriptionStream(
                client = dummyClient,
                host = hostA,
                relayTargets = listOf(hostAUuid to hostAName),
            )
            assertFalse(createdFirst, "First subscription must create a new stream")

            val reusedSameTarget = coordinator.conversationSyncStore.startSummarySubscriptionStream(
                client = dummyClient,
                host = hostA,
                relayTargets = listOf(hostAUuid to hostAName),
            )
            assertTrue(reusedSameTarget, "Identical target set must reuse existing active stream without teardown")

            val recreatedDiffTarget = coordinator.conversationSyncStore.startSummarySubscriptionStream(
                client = dummyClient,
                host = hostA,
                relayTargets = listOf(hostBUuid to hostBName),
            )
            assertFalse(recreatedDiffTarget, "Different target set must switch subscription")

            coordinator.conversationSyncStore.stopSummarySubscriptionStream()
            assertFalse(coordinator.conversationSyncStore.hasActiveSummaryStream())
            dummyClient.close()
        }
    }

    @Test
    fun testTelemetryBenchmarkReportPercentilesAndPrivacy() {
        var now = 1_000L
        val recorder = DeviceSwitchTelemetryRecorder(monotonicClockMs = { now })
        val scopeA = AgentsHostFilterScope.LocalHost(hostAUuid, "SecretCorp-MacBook-Pro")
        val scopeB = AgentsHostFilterScope.LocalHost(hostBUuid, "Private-Workstation")

        val latencies = listOf(12L, 18L, 25L, 40L, 85L)
        for ((idx, firstContentDelta) in latencies.withIndex()) {
            now = 1_000L + idx * 1_000L
            val sw = recorder.startSwitch(
                selectionGeneration = idx.toLong() + 1L,
                connectionGeneration = idx.toLong() + 1L,
                cacheVersion = 1L,
                entryPoint = DeviceSwitchEntryPoint.HOME_MENU,
                accountKey = "sensitive-user@example.com",
                fromScope = scopeA,
                toScope = scopeB,
                cacheLayer = DeviceSwitchCacheLayer.MEMORY,
                cacheAgeMs = 1_200L,
                clickedAtMonotonicMs = now,
            )
            now += 5L
            recorder.recordSelectionVisible(sw)
            now += firstContentDelta - 5L
            recorder.recordFirstContent(sw)
            now += 10L
            recorder.recordInteractiveReady(sw)
            now += 280L
            recorder.recordRemoteReady(sw, reusedEvidenceAgeMs = 1_200L)
            recorder.recordLatestReady(sw)
            recorder.incrementCounters(sw, physicalRpcs = 2, subscriptionReused = 1)
        }

        val report = recorder.buildReport()
        assertEquals(5, report.sampleCount)
        assertEquals(25L, report.firstContent.p50Ms)
        assertEquals(85L, report.firstContent.worstMs)
        assertEquals(5, report.totalSubscriptionReused)
        assertEquals(10, report.totalPhysicalRpcs)

        // Privacy guarantee: no raw hostname, UUID, or account email anywhere in trace records
        for (rec in recorder.records.value) {
            assertFalse(rec.accountHash.contains("sensitive-user"))
            assertFalse(rec.fromTargetHash.contains("SecretCorp"))
            assertFalse(rec.toTargetHash.contains("Private-Workstation"))
            assertFalse(rec.fromTargetHash.contains(hostAUuid))
            assertFalse(rec.toTargetHash.contains(hostBUuid))
        }
    }

    @Test
    fun testBeforeVsAfterBenchmarkControlledSyntheticDelays() = runTest {
        withContext(Dispatchers.Default) {
            val metricsMutex = Mutex()
            var listInstancesCalls = 0
            var workspaceCalls = 0
            var summaryCalls = 0
            var projectIndexCalls = 0
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = (request.body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString()
                    ?: (request.body as? io.ktor.http.content.TextContent)?.text
                    ?: ""
                when {
                    path.endsWith("/ListInstances") -> {
                        metricsMutex.withLock { listInstancesCalls += 1 }
                        delay(80)
                        respond(
                            content = """[[["$hostAUuid",["$hostAName","2.40.0",true],1,[1740000000,0]],["$hostBUuid",["$hostBName","2.40.0",true],1,[1740000000,0]]],5]""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val method = extractProxyMethod(bodyText)
                        val target = extractProxyTargetUuid(bodyText)
                        when (method) {
                            "GetWorkspaceInfos" -> {
                                metricsMutex.withLock { workspaceCalls += 1 }
                                delay(40)
                                val repo = if (target == hostAUuid) "alpha-repo" else "beta-repo"
                                respond(
                                    content = wrapProxyJsonResponse("""{"workspaces":[{"workspaceUri":"file:///Users/dev/$repo","displayName":"$repo"}]}"""),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            "GetAllCascadeTrajectories" -> {
                                metricsMutex.withLock { summaryCalls += 1 }
                                delay(300)
                                val cid = if (target == hostAUuid) "cas-a-bench" else "cas-b-bench"
                                val repo = if (target == hostAUuid) "alpha-repo" else "beta-repo"
                                respond(
                                    content = wrapProxyJsonResponse("""{"trajectorySummaries":{"$cid":{"summary":"Bench $cid","stepCount":4,"status":"CASCADE_RUN_STATUS_IDLE","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/$repo"}]}}}"""),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            "ListProjects" -> {
                                metricsMutex.withLock { projectIndexCalls += 1 }
                                // Synthetic slow project index (800ms in benchmark loop to measure before vs after cleanly)
                                delay(800)
                                respond(
                                    content = wrapProxyJsonResponse("""{"projectIds":[]}"""),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            else -> respond(
                                content = wrapProxyJsonResponse("{}"),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            // 1. Measure legacy blocking path (skipRelayListRefresh=false + awaitLocalProjectIndex=true)
            val legacyClient = AntigravityKmpRpcClient(
                host = RemoteHostInstance(hostAUuid, hostAName, "2.40.0", RemoteConnectionChannel.CLOUD_RELAY, "https://antigravity.google.com/r/$hostAUuid", isOnline = true),
                sessionCookie = "SID=test; SAPISID=test",
                relayApiKey = validRelayApiKey,
                resolvedInstanceUuid = hostAUuid,
                httpClientOverride = HttpClient(engine),
            )
            val legacyStart = DeviceSwitchMonotonicClock.nowMs()
            legacyClient.fetchFederatedWorkspacesAndSummaries(
                skipRelayListRefresh = false,
                targetInstanceUuid = hostBUuid,
                includeLocal = true,
                includeCloud = false,
                includeJetboxSnapshot = false,
                awaitLocalProjectIndex = true,
            )
            val legacyTotalMs = DeviceSwitchMonotonicClock.nowMs() - legacyStart
            legacyClient.close()

            // 2. Measure optimized decoupled path across 6 alternating A <-> B switches
            val coordinator = AntigravityCoreCoordinator(
                preferencesStore = InMemoryPreferencesStore(),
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
                        httpClientOverride = HttpClient(engine),
                    )
                },
            )
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostAUuid",
                sessionCookie = "SID=test; SAPISID=test",
                authUser = "0",
                resolvedInstanceUuid = hostAUuid,
                hostName = hostAName,
                relayApiKey = validRelayApiKey,
                startSummaryStream = false,
            )
            coordinator.conversationSyncStore.seedFixtureData(
                workspaces = listOf(
                    WorkspaceInfo("file:///Users/dev/alpha-repo", "alpha-repo", originInstanceUuid = hostAUuid, originHostName = hostAName),
                    WorkspaceInfo("file:///Users/dev/beta-repo", "beta-repo", originInstanceUuid = hostBUuid, originHostName = hostBName),
                ),
                projects = listOf(
                    ProjectWorkspace("local:alpha", "alpha-repo", "~/alpha-repo", "file:///Users/dev/alpha-repo", ProjectRuntimeTarget.MAC_BOOK_PRO, hostAName, originInstanceUuid = hostAUuid),
                    ProjectWorkspace("local:beta", "beta-repo", "~/beta-repo", "file:///Users/dev/beta-repo", ProjectRuntimeTarget.MAC_BOOK_PRO, hostBName, originInstanceUuid = hostBUuid),
                ),
                summaries = listOf(
                    CascadeSummary("cas-a-bench", "Bench A", status = CortexStepStatus.DONE, stepCount = 4, workspaceUri = "file:///Users/dev/alpha-repo", originInstanceUuid = hostAUuid, originHostName = hostAName),
                    CascadeSummary("cas-b-bench", "Bench B", status = CortexStepStatus.DONE, stepCount = 4, workspaceUri = "file:///Users/dev/beta-repo", originInstanceUuid = hostBUuid, originHostName = hostBName),
                ),
            )
            coordinator.deviceSwitchTelemetry.clear()
            metricsMutex.withLock {
                listInstancesCalls = 0
                workspaceCalls = 0
                summaryCalls = 0
                projectIndexCalls = 0
            }

            val scopeA = AgentsHostFilterScope.LocalHost(hostAUuid, hostAName)
            val scopeB = AgentsHostFilterScope.LocalHost(hostBUuid, hostBName)
            val targets = listOf(scopeB, scopeA, scopeB, scopeA, scopeB, scopeA)
            for (target in targets) {
                val clickTs = coordinator.deviceSwitchTelemetry.nowMs()
                coordinator.selectHostScope(target, entryPoint = DeviceSwitchEntryPoint.HOME_MENU, clickedAtMonotonicMs = clickTs)
                val swId = coordinator.deviceSwitchTelemetry.latestRecord()!!.switchId
                for (i in 0 until 40) {
                    if (coordinator.deviceSwitchTelemetry.recordForId(swId)?.latestReadyMs != null) break
                    delay(25)
                }
            }
            val report = coordinator.deviceSwitchTelemetry.buildReport()
            val listAfter = metricsMutex.withLock { listInstancesCalls }
            println(
                "[BENCH_KMP] legacyBlockingMs=$legacyTotalMs samples=${report.sampleCount} " +
                    "selP50=${report.selectionVisible.p50Ms}ms selP95=${report.selectionVisible.p95Ms}ms selWorst=${report.selectionVisible.worstMs}ms " +
                    "firstContentP50=${report.firstContent.p50Ms}ms firstContentP95=${report.firstContent.p95Ms}ms firstContentWorst=${report.firstContent.worstMs}ms " +
                    "interactiveP50=${report.interactiveReady.p50Ms}ms interactiveP95=${report.interactiveReady.p95Ms}ms interactiveWorst=${report.interactiveReady.worstMs}ms " +
                    "remoteP50=${report.remoteReady.p50Ms}ms remoteP95=${report.remoteReady.p95Ms}ms " +
                    "latestP50=${report.latestReady.p50Ms}ms latestP95=${report.latestReady.p95Ms}ms latestWorst=${report.latestReady.worstMs}ms " +
                    "listInstancesDuringSwitches=$listAfter staleDrops=${report.totalStaleDrops} wrongTargetBlocked=${report.totalWrongTargetBlocked}"
            )
            assertTrue(legacyTotalMs >= 800L, "Legacy path must have waited on 800ms project index (was $legacyTotalMs)")
            assertTrue((report.firstContent.p95Ms ?: 999L) <= 200L, "firstContent P95 must be <= 200ms")
            assertTrue((report.interactiveReady.p95Ms ?: 999L) <= 300L, "interactiveReady P95 must be <= 300ms")
            assertTrue((report.latestReady.p95Ms ?: 9999L) < legacyTotalMs, "Decoupled latestReady must beat legacy blocking path")
            assertEquals(0, listAfter, "Zero redundant ListInstances during A<->B switches on known online hosts")
        }
    }
}
