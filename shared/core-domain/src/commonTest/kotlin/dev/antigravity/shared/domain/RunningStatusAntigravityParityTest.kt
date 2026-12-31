package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.AgentsQuickFilter
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.LiveProgressPhase
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.SidebarQuickStatusFilter
import dev.antigravity.shared.model.SidebarTaskStatusHelper
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.SavedBackendCredentials
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.DirectOnePlatformCodec
import dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder
import dev.antigravity.shared.protocol.ProtobufStepCodec
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RunningStatusAntigravityParityTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun cascadeRunStatusNumericCodesMatchUpstreamV242() {
        assertEquals(CortexStepStatus.UNSPECIFIED, CortexStepStatus.fromCascadeRunStatusCode(0))
        assertEquals(CortexStepStatus.UNSPECIFIED, CortexStepStatus.fromCascadeRunStatusCode(1))
        assertEquals(CortexStepStatus.IN_PROGRESS, CortexStepStatus.fromCascadeRunStatusCode(2))
        assertEquals(CortexStepStatus.CANCELLED, CortexStepStatus.fromCascadeRunStatusCode(3))
        assertEquals(CortexStepStatus.IN_PROGRESS, CortexStepStatus.fromCascadeRunStatusCode(4))
    }

    @Test
    fun jetboxDecodeCapturesBackgroundTaskActivityAndSuppressesUnread() {
        val payload = json.parseToJsonElement(
            """
            {
              "updates": {
                "cid-bg-1": {
                  "summary": "Background CI watch",
                  "status": "CASCADE_RUN_STATUS_IDLE",
                  "stepCount": 184,
                  "lastModifiedTime": "2026-12-21T23:55:34Z",
                  "notFullyIdle": true,
                  "hasActivity": true,
                  "backgroundTaskCount": 2,
                  "annotations": {
                    "title": "Background CI watch",
                    "lastUserViewTime": "2026-12-21T23:40:00Z"
                  },
                  "workspaces": [{"workspaceFolderAbsoluteUri": "file:///Users/dev/sample-svc"}]
                },
                "cid-killed": {
                  "summary": "Killed background run",
                  "status": "CASCADE_RUN_STATUS_IDLE",
                  "stepCount": 12,
                  "killed": true,
                  "notFullyIdle": true,
                  "backgroundTaskCount": 1,
                  "workspaces": [{"workspaceFolderAbsoluteUri": "file:///Users/dev/sample-svc"}]
                }
              }
            }
            """.trimIndent(),
        ).jsonObject

        val event = JsonStepAndSummaryDecoder.decodeJetboxSummariesEvent(payload)
        val bg = event.summaries.first { it.cascadeId == "cid-bg-1" }
        assertEquals(CortexStepStatus.UNSPECIFIED, bg.status)
        assertTrue(bg.notFullyIdle)
        assertTrue(bg.hasActivity)
        assertEquals(2, bg.backgroundTaskCount)
        assertTrue(bg.hasAuthoritativeActivityState)
        assertTrue(bg.isBackgroundWorking)
        assertTrue(bg.isEffectivelyRunning)
        assertEquals(2, bg.effectiveRunningBackgroundTaskCount)
        assertFalse(bg.isUnread)
        assertEquals("2 tasks running", bg.statusSubtitle)

        val killed = event.summaries.first { it.cascadeId == "cid-killed" }
        assertFalse(killed.notFullyIdle)
        assertEquals(0, killed.backgroundTaskCount)
        assertFalse(killed.isBackgroundWorking)
        assertFalse(killed.isEffectivelyRunning)
    }

    @Test
    fun childSubagentActiveRunRollsUpAsWorkingOnParent() {
        val payload = json.parseToJsonElement(
            """
            {
              "updates": {
                "cid-parent": {
                  "summary": "Parent coordinator",
                  "status": "CASCADE_RUN_STATUS_IDLE",
                  "stepCount": 14,
                  "lastModifiedTime": "2026-12-21T23:55:00Z",
                  "workspaces": [{"workspaceFolderAbsoluteUri": "file:///Users/dev/sample-svc"}]
                },
                "cid-child": {
                  "summary": "Research helper",
                  "status": "CASCADE_RUN_STATUS_RUNNING",
                  "notFullyIdle": true,
                  "stepCount": 5,
                  "trajectoryMetadata": {
                    "parentConversationId": "cid-parent",
                    "rootConversationId": "cid-parent",
                    "subagentSpec": {"role": "Researcher", "typeName": "research"}
                  }
                }
              }
            }
            """.trimIndent(),
        ).jsonObject

        val event = JsonStepAndSummaryDecoder.decodeJetboxSummariesEvent(payload)
        assertEquals(1, event.summaries.size)
        val parent = event.summaries.single()
        assertEquals("cid-parent", parent.cascadeId)
        assertTrue(parent.hasRunningSubagents)
        assertTrue(parent.isActivelyWorking)
        assertFalse(parent.isBackgroundWorking)
        assertTrue(parent.isEffectivelyRunning)
        assertFalse(parent.isUnread)
    }

    @Test
    fun nonAuthoritativeSnapshotPreservesJetboxBackgroundStateUntilJetboxClearsIt() = runTest {
        val transitions = mutableListOf<SummaryStatusTransition>()
        val store = ConversationSyncStore(
            scope = backgroundScope,
            projectionStorage = InMemoryProjectionStorage(),
            onSummaryTransitions = { batch, _ -> transitions.addAll(batch) },
        )

        val initialJetbox = JsonStepAndSummaryDecoder.decodeJetboxSummariesEvent(
            json.parseToJsonElement(
                """
                {
                  "updates": {
                    "cid-bg": {
                      "summary": "Merge & sync",
                      "status": "CASCADE_RUN_STATUS_IDLE",
                      "stepCount": 386,
                      "lastModifiedTime": "2026-12-21T23:49:37Z",
                      "notFullyIdle": true,
                      "hasActivity": true,
                      "backgroundTaskCount": 1,
                      "workspaces": [{"workspaceFolderAbsoluteUri": "file:///Users/dev/sample-svc"}]
                    }
                  }
                }
                """.trimIndent(),
            ).jsonObject,
        )
        store.applyStreamEvent(initialJetbox)
        val afterJetbox = store.state.value.summaries.single { it.cascadeId == "cid-bg" }
        assertTrue(afterJetbox.isBackgroundWorking)
        assertTrue(afterJetbox.isEffectivelyRunning)
        assertEquals(1, afterJetbox.effectiveRunningBackgroundTaskCount)

        // Simulate GetAllCascadeTrajectories snapshot (no notFullyIdle / backgroundTaskCount fields)
        val (snapshotSummaries, _) = JsonStepAndSummaryDecoder.decodeTrajectorySummariesResponse(
            json.parseToJsonElement(
                """
                {
                  "trajectorySummaries": {
                    "cid-bg": {
                      "summary": "Merge & sync",
                      "status": "CASCADE_RUN_STATUS_IDLE",
                      "stepCount": 386,
                      "lastModifiedTime": "2026-12-21T23:50:00Z",
                      "workspaces": [{"workspaceFolderAbsoluteUri": "file:///Users/dev/sample-svc"}]
                    }
                  }
                }
                """.trimIndent(),
            ).jsonObject,
        )
        assertFalse(snapshotSummaries.single().hasAuthoritativeActivityState)
        val mergedAfterSnapshot = store.mergeIncomingSummary(
            existing = afterJetbox,
            incoming = snapshotSummaries.single(),
        )
        assertTrue(
            mergedAfterSnapshot.isBackgroundWorking,
            "Non-authoritative snapshot must not wipe Jetbox background state",
        )
        assertTrue(mergedAfterSnapshot.isEffectivelyRunning)
        assertEquals(1, mergedAfterSnapshot.effectiveRunningBackgroundTaskCount)

        // Now authoritative Jetbox frame clears notFullyIdle / backgroundTaskCount when task finishes
        transitions.clear()
        val clearedJetbox = JsonStepAndSummaryDecoder.decodeJetboxSummariesEvent(
            json.parseToJsonElement(
                """
                {
                  "updates": {
                    "cid-bg": {
                      "summary": "Merge & sync",
                      "status": "CASCADE_RUN_STATUS_IDLE",
                      "stepCount": 391,
                      "lastModifiedTime": "2026-12-21T23:52:35Z",
                      "workspaces": [{"workspaceFolderAbsoluteUri": "file:///Users/dev/sample-svc"}]
                    }
                  }
                }
                """.trimIndent(),
            ).jsonObject,
        )
        store.applyStreamEvent(clearedJetbox)

        val afterClear = store.state.value.summaries.single { it.cascadeId == "cid-bg" }
        assertFalse(afterClear.isBackgroundWorking)
        assertFalse(afterClear.isEffectivelyRunning)
        assertEquals(0, afterClear.effectiveRunningBackgroundTaskCount)
        assertTrue(
            transitions.any { it.updated.cascadeId == "cid-bg" && !it.updated.isEffectivelyRunning },
            "Clearing background-working state must emit a transition even when status stayed IDLE",
        )
    }

    @Test
    fun filtersSidebarCountsLiveProgressAndComposerStreamingAlignWithV242() = runTest {
        val mockHttp = HttpClient(
            MockEngine {
                respond(
                    content = "{}",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        val secrets = InMemorySecretStore()
        secrets.saveCredentials(
            SavedBackendCredentials(
                endpointUrlString = "http://localhost:42111",
                channel = RemoteConnectionChannel.DIRECT_HOST,
                hostname = "dev-host-a",
                resolvedInstanceUuid = "inst-active",
            ),
        )
        val coordinator = AntigravityCoreCoordinator(
            secretStore = secrets,
            projectionStorage = InMemoryProjectionStorage(),
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
                AntigravityKmpRpcClient(
                    host = host.copy(isOnline = true),
                    csrfToken = csrf,
                    sessionCookie = cookie,
                    authUser = authUser,
                    resolvedInstanceUuid = resolvedUuid,
                    relayApiKey = relayApiKey,
                    tlsConfig = tlsConfig,
                    httpClientOverride = mockHttp,
                )
            },
        )
        try {
            coordinator.restoreSavedSession(startSummaryStream = false)
            val runningMain1 = CascadeSummary(
                cascadeId = "cid-main-1",
                title = "Active turn 1",
                workspaceUri = "file:///Users/dev/sample-svc",
                status = CortexStepStatus.IN_PROGRESS,
                stepCount = 10,
                originInstanceUuid = "inst-active",
                originHostName = "dev-host-a",
                notFullyIdle = true,
                hasActivity = true,
            )
            val runningMain2 = CascadeSummary(
                cascadeId = "cid-main-2",
                title = "Active turn 2",
                workspaceUri = "file:///Users/dev/sample-svc",
                status = CortexStepStatus.IN_PROGRESS,
                stepCount = 8,
                originInstanceUuid = "inst-active",
                originHostName = "dev-host-a",
                notFullyIdle = true,
                hasActivity = true,
            )
            val bgTask1 = CascadeSummary(
                cascadeId = "cid-bg-1",
                title = "Watching CI 1",
                workspaceUri = "file:///Users/dev/sample-svc",
                status = CortexStepStatus.UNSPECIFIED,
                stepCount = 184,
                originInstanceUuid = "inst-active",
                originHostName = "dev-host-a",
                notFullyIdle = true,
                hasActivity = true,
                backgroundTaskCount = 1,
                hasAuthoritativeActivityState = true,
            )
            val bgTask2 = CascadeSummary(
                cascadeId = "cid-bg-2",
                title = "Watching CI 2",
                workspaceUri = "file:///Users/dev/sample-svc",
                status = CortexStepStatus.UNSPECIFIED,
                stepCount = 446,
                originInstanceUuid = "inst-active",
                originHostName = "dev-host-a",
                notFullyIdle = true,
                hasActivity = true,
                backgroundTaskCount = 1,
                hasAuthoritativeActivityState = true,
            )
            val subagentParent = CascadeSummary(
                cascadeId = "cid-sub-parent",
                title = "Subagent parent",
                workspaceUri = "file:///Users/dev/sample-svc",
                status = CortexStepStatus.UNSPECIFIED,
                stepCount = 40,
                originInstanceUuid = "inst-active",
                originHostName = "dev-host-a",
                hasRunningSubagents = true,
                hasAuthoritativeActivityState = true,
            )
            val settledIdle = CascadeSummary(
                cascadeId = "cid-idle",
                title = "Finished chat",
                workspaceUri = "file:///Users/dev/sample-svc",
                status = CortexStepStatus.UNSPECIFIED,
                stepCount = 20,
                originInstanceUuid = "inst-active",
                originHostName = "dev-host-a",
            )

            val all = listOf(runningMain1, runningMain2, bgTask1, bgTask2, subagentParent, settledIdle)
            coordinator.conversationSyncStore.seedFixtureData(
                workspaces = emptyList(),
                projects = emptyList(),
                summaries = all,
            )

            // 2 main-turn + 2 background-working + 1 running-subagent = 5 running total
            val counts = SidebarTaskStatusHelper.countStatuses(all)
            assertEquals(5, counts.runningCount)
            assertEquals(
                SidebarQuickStatusFilter.RUNNING,
                SidebarTaskStatusHelper.classifyConversation(
                    status = bgTask1.status,
                    isBackgroundWorking = bgTask1.isBackgroundWorking,
                    hasRunningSubagents = bgTask1.hasRunningSubagents,
                ),
            )

            val filteredRunning = coordinator.conversationSyncStore.filteredSummaries(
                hostScope = AgentsHostFilterScope.AllHosts,
                quickFilter = AgentsQuickFilter.RUNNING,
            )
            assertEquals(5, filteredRunning.size)

            val snapshot = coordinator.liveProgressSnapshot()
            assertNotNull(snapshot)
            assertEquals(5, snapshot.runningTaskCount)
            assertEquals(LiveProgressPhase.RUNNING, snapshot.phase)

            // Inside a background-working chat whose last step is a completed assistant reply,
            // composer streaming remains false so the user can still reply freely (matching v2.42.0).
            coordinator.chatStore.seedFixtureSteps(
                stepsByCascade = mapOf(
                    "cid-bg-1" to listOf(
                        CascadeStep(
                            stepIndex = 0,
                            cascadeId = "cid-bg-1",
                            type = CortexStepType.USER_INPUT,
                            status = CortexStepStatus.DONE,
                            userInput = "Merge PR",
                        ),
                        CascadeStep(
                            stepIndex = 1,
                            cascadeId = "cid-bg-1",
                            type = CortexStepType.PLANNER_RESPONSE,
                            status = CortexStepStatus.DONE,
                            plannerResponse = PlannerResponsePayload(response = "PR merged, syncing local main in background."),
                        ),
                    ),
                ),
                questions = emptyList(),
            )
            coordinator.chatStore.setActiveCascade("cid-bg-1")
            assertFalse(coordinator.isCascadeActivelyStreaming("cid-bg-1"))

            // Offline host scrub clears transient background-working flags too.
            coordinator.conversationSyncStore.applyHostOfflineStaleRunningCopy()
            val afterOffline = coordinator.conversationSyncStore.state.value.summaries.first { it.cascadeId == "cid-bg-1" }
            assertFalse(afterOffline.isEffectivelyRunning)
            assertEquals(0, afterOffline.backgroundTaskCount)
        } finally {
            coordinator.close()
            mockHttp.close()
        }
    }

    @Test
    fun cloudListConversationsProto3OmittedActivityClearsStuckBackgroundLoading() = runTest {
        fun pbVarint(field: Int, value: Long): ByteArray =
            ProtobufStepCodec.encodeVarint((field.toULong() shl 3) or 0UL) + ProtobufStepCodec.encodeVarint(value.toULong())
        fun pbLen(field: Int, payload: ByteArray): ByteArray =
            ProtobufStepCodec.encodeVarint((field.toULong() shl 3) or 2UL) +
                ProtobufStepCodec.encodeVarint(payload.size.toULong()) +
                payload
        fun pbStr(field: Int, text: String): ByteArray = pbLen(field, text.encodeToByteArray())

        val cloudId = "v1/default/jetski_remote_agents_3p_devbox/cloud-proto3-clear-kmp"
        val runningEntry = pbStr(1, "Sync repo changes") +
            pbVarint(2, 18L) +
            pbStr(4, cloudId) +
            pbVarint(5, 2L) + // RUNNING
            pbVarint(21, 1L) + // not_fully_idle = true
            pbVarint(26, 1L) // has_activity = true
        val runningSummary = DirectOnePlatformCodec.decodeListConversationsResponse(pbLen(1, runningEntry))
            .summaries
            .single()
        assertTrue(runningSummary.hasAuthoritativeActivityState)
        assertTrue(runningSummary.notFullyIdle)

        // Task finishes on Cloud: status = 1 (DONE) and proto3 omits all false/0 activity fields.
        val doneEntry = pbStr(1, "Sync repo changes") +
            pbVarint(2, 19L) +
            pbStr(4, cloudId) +
            pbVarint(5, 1L) // DONE
        val doneSummary = DirectOnePlatformCodec.decodeListConversationsResponse(pbLen(1, doneEntry))
            .summaries
            .single()
        assertTrue(doneSummary.hasAuthoritativeActivityState)
        assertFalse(doneSummary.notFullyIdle)
        assertFalse(doneSummary.isBackgroundWorking)
        assertEquals(0, doneSummary.effectiveRunningBackgroundTaskCount)

        val store = ConversationSyncStore(
            scope = backgroundScope,
            projectionStorage = InMemoryProjectionStorage(),
        )
        val merged = store.mergeIncomingSummary(existing = runningSummary, incoming = doneSummary)
        assertEquals(CortexStepStatus.DONE, merged.status)
        assertFalse(merged.notFullyIdle)
        assertFalse(merged.hasActivity)
        assertEquals(0, merged.backgroundTaskCount)
        assertFalse(merged.isBackgroundWorking)
        assertEquals(0, merged.effectiveRunningBackgroundTaskCount)
        assertFalse(merged.isEffectivelyRunning)
    }

    @Test
    fun terminalErrorCancelAndStalePeerIdlePreserveActivityInvariants() = runTest {
        val store = ConversationSyncStore(
            scope = backgroundScope,
            projectionStorage = InMemoryProjectionStorage(),
        )
        val activeBg = CascadeSummary(
            cascadeId = "cid-peer-bg",
            title = "Background test watch",
            workspaceUri = "file:///Users/dev/sample-svc",
            status = CortexStepStatus.DONE,
            stepCount = 30,
            originInstanceUuid = "host-owner",
            originHostName = "Dev Mac",
            notFullyIdle = true,
            hasActivity = true,
            backgroundTaskCount = 2,
            hasAuthoritativeActivityState = true,
        )

        // Terminal error / cancel summaries never report a positive background task count.
        assertEquals(0, activeBg.copy(status = CortexStepStatus.ERROR).effectiveRunningBackgroundTaskCount)
        assertEquals(0, activeBg.copy(status = CortexStepStatus.CANCELLED).effectiveRunningBackgroundTaskCount)

        // A stale peer window's IDLE frame at <= stepCount must not wipe the owning window's active background run.
        val stalePeerIdle = CascadeSummary(
            cascadeId = "cid-peer-bg",
            title = "Background test watch",
            workspaceUri = "file:///Users/dev/sample-svc",
            status = CortexStepStatus.DONE,
            stepCount = 30,
            originInstanceUuid = "host-other-window",
            originHostName = "Other Window",
            notFullyIdle = false,
            hasActivity = false,
            backgroundTaskCount = 0,
            hasAuthoritativeActivityState = true,
        )
        val afterStalePeer = store.mergeIncomingSummary(existing = activeBg, incoming = stalePeerIdle)
        assertTrue(afterStalePeer.isBackgroundWorking)
        assertEquals(2, afterStalePeer.effectiveRunningBackgroundTaskCount)
        assertEquals("host-owner", afterStalePeer.originInstanceUuid)

        // Marking conversation cancelled clears transient activity flags too.
        store.upsertSummary(activeBg)
        store.markConversationCancelled("cid-peer-bg")
        val afterCancel = store.state.value.summaries.single { it.cascadeId == "cid-peer-bg" }
        assertEquals(CortexStepStatus.CANCELLED, afterCancel.status)
        assertFalse(afterCancel.notFullyIdle)
        assertFalse(afterCancel.hasActivity)
        assertFalse(afterCancel.hasRunningSubagents)
        assertEquals(0, afterCancel.backgroundTaskCount)
        assertEquals(0, afterCancel.effectiveRunningBackgroundTaskCount)
    }

    @Test
    fun getAllCascadeTrajectoriesProto3OmittedActivityClearsPreviousGactBackgroundState() = runTest {
        val store = ConversationSyncStore(
            scope = backgroundScope,
            projectionStorage = InMemoryProjectionStorage(),
        )
        val (runningGact, _) = JsonStepAndSummaryDecoder.decodeTrajectorySummariesResponse(
            json.parseToJsonElement(
                """
                {
                  "trajectorySummaries": {
                    "cid-gact-bg": {
                      "summary": "Background build watch",
                      "status": "CASCADE_RUN_STATUS_IDLE",
                      "stepCount": 42,
                      "lastModifiedTime": "2026-12-21T23:50:00Z",
                      "notFullyIdle": true,
                      "hasActivity": true,
                      "backgroundTaskCount": 1,
                      "workspaces": [{"workspaceFolderAbsoluteUri": "file:///Users/dev/sample-svc"}]
                    }
                  }
                }
                """.trimIndent(),
            ).jsonObject,
        )
        val first = runningGact.single()
        assertFalse(
            first.hasAuthoritativeActivityState,
            "Non-authoritative GetAllCascadeTrajectories must not latch hasAuthoritativeActivityState=true from present-only proto3 fields",
        )
        assertTrue(first.isBackgroundWorking)
        assertEquals(1, first.effectiveRunningBackgroundTaskCount)

        // When the background task finishes, proto3 JSON omits default false/0 activity fields.
        val (clearedGact, _) = JsonStepAndSummaryDecoder.decodeTrajectorySummariesResponse(
            json.parseToJsonElement(
                """
                {
                  "trajectorySummaries": {
                    "cid-gact-bg": {
                      "summary": "Background build watch",
                      "status": "CASCADE_RUN_STATUS_IDLE",
                      "stepCount": 42,
                      "lastModifiedTime": "2026-12-21T23:51:00Z",
                      "workspaces": [{"workspaceFolderAbsoluteUri": "file:///Users/dev/sample-svc"}]
                    }
                  }
                }
                """.trimIndent(),
            ).jsonObject,
        )
        val merged = store.mergeIncomingSummary(existing = first, incoming = clearedGact.single())
        assertFalse(merged.notFullyIdle)
        assertFalse(merged.hasActivity)
        assertEquals(0, merged.backgroundTaskCount)
        assertFalse(merged.isBackgroundWorking)
        assertFalse(merged.isEffectivelyRunning)
    }

    @Test
    fun peerBackgroundWorkingTriggersAuthoritativeJetboxSnapshotOnAutoRefreshAndReportsPeerHealth() = runTest {
        val activeId = "host-active-bg-heal"
        val peerId = "host-peer-bg-heal"
        val instancesPayload =
            """[[["$activeId",["active-mac","2.42.0",true],1,[1740000000,0]],["$peerId",["peer-mac","2.42.0",true],1,[1740000000,0]]],5]"""
        val jspb = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
        val lock = kotlinx.coroutines.sync.Mutex()
        var peerJetboxSnapshots = 0

        fun base64(raw: String): String = okio.ByteString.of(*raw.encodeToByteArray()).base64()

        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            val body = (request.body as? io.ktor.http.content.ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
            when {
                path.endsWith("/ListInstances") -> respond(instancesPayload, HttpStatusCode.OK, jspb)
                path.endsWith("/StreamProxyCommand") -> {
                    val isPeer = body.contains(peerId)
                    if (isPeer) {
                        lock.withLock { peerJetboxSnapshots += 1 }
                    }
                    val updatesJson = if (isPeer) {
                        """{"updates":{"cid-peer-stuck":{"summary":"Peer build watch","status":"CASCADE_RUN_STATUS_IDLE","stepCount":24,"lastModifiedTime":"2026-12-21T23:55:00Z","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]}}}"""
                    } else {
                        """{"updates":{"cid-active-ok":{"summary":"Active chat","status":"CASCADE_RUN_STATUS_IDLE","stepCount":4,"lastModifiedTime":"2026-12-21T23:55:00Z","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]}}}"""
                    }
                    val frame = dev.antigravity.shared.protocol.ConnectEnvelope.encode(updatesJson.encodeToByteArray())
                    val boqBody = """[["${okio.ByteString.of(*frame).base64()}",[["content-type","application/connect+json"]]]]"""
                    respond(boqBody, HttpStatusCode.OK, jspb)
                }
                path.endsWith("/ProxyCommand") -> {
                    val isPeer = body.contains(peerId)
                    val payload = when {
                        body.contains("GetWorkspaceInfos") ->
                            """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/sample-svc"}]}"""
                        body.contains("GetAllCascadeTrajectories") && isPeer ->
                            """{"trajectorySummaries":{"cid-peer-stuck":{"summary":"Peer build watch","status":"CASCADE_RUN_STATUS_IDLE","stepCount":24,"lastModifiedTime":"2026-12-21T23:55:00Z","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]}}}"""
                        body.contains("GetAllCascadeTrajectories") ->
                            """{"trajectorySummaries":{"cid-active-ok":{"summary":"Active chat","status":"CASCADE_RUN_STATUS_IDLE","stepCount":4,"lastModifiedTime":"2026-12-21T23:55:00Z","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/sample-svc"}]}}}"""
                        else -> "{}"
                    }
                    respond("""["${base64(payload)}",[]]""", HttpStatusCode.OK, jspb)
                }
                else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        val coordinator = AntigravityCoreCoordinator(
            secretStore = InMemorySecretStore(),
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
                ).also { it.readRequestCoordinator.shutdownNow() }
            },
        )
        try {
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$activeId",
                sessionCookie = "SAPISID=test; __Secure-1PAPISID=test",
                authUser = "0",
                resolvedInstanceUuid = activeId,
                relayApiKey = "AI" + "zaSyPEERBGHEAL000000000000000000000",
                startSummaryStream = false,
            )
            // Seed a Jetbox-authoritative stale background-working item on the peer host while
            // both hosts report healthy summary streams.
            val stalePeerBg = CascadeSummary(
                cascadeId = "cid-peer-stuck",
                title = "Peer build watch",
                workspaceUri = "file:///Users/dev/sample-svc",
                status = CortexStepStatus.UNSPECIFIED,
                stepCount = 24,
                originInstanceUuid = peerId,
                originHostName = "peer-mac",
                notFullyIdle = true,
                hasActivity = true,
                backgroundTaskCount = 1,
                hasAuthoritativeActivityState = true,
            )
            coordinator.conversationSyncStore.upsertSummary(stalePeerBg)
            coordinator.approvalSyncCoordinator.onSummaryBatchReceived(
                hostId = peerId,
                summaries = listOf(stalePeerBg),
                source = ApprovalDiscoverySource.SUMMARY_STREAM,
            )
            val beforeDiag = coordinator.approvalSyncCoordinator.formatDiagnosticsLines(
                hostHealthTracker = coordinator.hostSyncHealthTracker,
                selectedHostId = null,
                activeHostId = activeId,
                resolvedHostId = activeId,
                streamHostId = activeId,
            ).joinToString("\n")
            assertTrue(
                beforeDiag.contains("[peer]") && beforeDiag.contains("bg=1"),
                "All-computers Host Sync Health diagnostics must expose peer background-working count: $beforeDiag",
            )

            coordinator.conversationSyncStore.healthySummaryStreamTargetsOverrideForTesting = setOf(activeId, peerId)
            coordinator.refreshWorkspacesAndSummaries(
                hostScope = AgentsHostFilterScope.AllHosts,
                skipRelayListRefresh = true,
                userInitiated = false,
            )

            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val deadline = dev.antigravity.shared.protocol.currentTimeMillis() + 5_000L
                while (dev.antigravity.shared.protocol.currentTimeMillis() < deadline) {
                    val peerSummary = coordinator.syncState.value.summaries.firstOrNull { it.cascadeId == "cid-peer-stuck" }
                    val verifiedAt = coordinator.hostSyncHealthTracker.snapshot(peerId).lastSummaryVerifiedAt
                    if (peerSummary != null && !peerSummary.isBackgroundWorking && verifiedAt != null) break
                    kotlinx.coroutines.delay(30L)
                }
            }

            assertTrue(
                lock.withLock { peerJetboxSnapshots } >= 1,
                "Auto refresh must request authoritative Jetbox snapshot for peer host carrying background-working items",
            )
            val healed = coordinator.syncState.value.summaries.first { it.cascadeId == "cid-peer-stuck" }
            assertFalse(healed.isBackgroundWorking, "Authoritative Jetbox snapshot must clear stale peer background-working state")
            assertFalse(healed.isEffectivelyRunning)
            assertEquals(0, healed.backgroundTaskCount)
            assertNotNull(
                coordinator.hostSyncHealthTracker.snapshot(peerId).lastSummaryVerifiedAt,
                "Background peer refresh must record summary verification in HostSyncHealthTracker",
            )
        } finally {
            coordinator.conversationSyncStore.healthySummaryStreamTargetsOverrideForTesting = null
            coordinator.close()
        }
    }
}
