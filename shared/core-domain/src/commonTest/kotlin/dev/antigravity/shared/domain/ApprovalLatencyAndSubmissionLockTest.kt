package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.McpToolCallPayload
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.RunCommandInteractionSpec
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.ConnectEnvelope
import dev.antigravity.shared.protocol.HostBusinessSyncState
import dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import okio.ByteString
import okio.ByteString.Companion.toByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ApprovalLatencyAndSubmissionLockTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun buildCoordinatorWithEngine(engine: MockEngine): AntigravityCoreCoordinator =
        AntigravityCoreCoordinator(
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

    private fun proxyOk(jsonPayload: String): String {
        val b64 = jsonPayload.encodeToByteArray().toByteString().base64()
        return """["$b64",[["content-type","application/json"]]]"""
    }

    private fun singleStepStreamFrame(cid: String, stepIndex: Int, totalLength: Int, stepJson: String): String {
        val pageFrameJson =
            """{"cascadeId":"$cid","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[$stepIndex],"steps":[$stepJson],"totalLength":$totalLength}}}"""
        val connectFrame = ConnectEnvelope.encode(pageFrameJson.encodeToByteArray())
        return """[["${ByteString.of(*connectFrame).base64()}",[["content-type","application/connect+json"]]]]"""
    }

    @Test
    fun freshlyVerifiedMcpApprovalDispatchesDirectlyWithoutFullTailForceSync() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "host-mcp-fast"
            val cid = "cas-mcp-fast"
            var preflightReadCount = 0
            var interactionCount = 0

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["Demo-Mac","2.35.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/StreamProxyCommand") -> {
                        val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val method = (arr[1] as JsonPrimitive).content.substringAfterLast('/')
                        if (method == "StreamAgentStateUpdates") {
                            preflightReadCount += 1
                        }
                        respond("", HttpStatusCode.NotFound)
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val method = (arr[1] as JsonPrimitive).content.substringAfterLast('/')
                        when (method) {
                            "HandleCascadeUserInteraction" -> {
                                interactionCount += 1
                                respond(
                                    content = proxyOk("{}"),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            "GetCascadeTrajectorySteps" -> {
                                preflightReadCount += 1
                                respond(
                                    content = proxyOk("""{"steps":[]}"""),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            else -> respond(
                                content = proxyOk("""{"workspaceInfos":[],"trajectorySummaries":{}}"""),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val coordinator = buildCoordinatorWithEngine(engine)
            try {
                coordinator.connectCloudRelay(
                    relayUrlString = "https://antigravity.google.com/r/$hostUuid",
                    sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                    relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                    strictTargetMatch = false,
                )
                val mcpStep = CascadeStep(
                    cascadeId = cid,
                    stepIndex = 110,
                    type = CortexStepType.MCP_TOOL_CALL,
                    status = CortexStepStatus.WAITING,
                    mcpToolCall = McpToolCallPayload(serverName = "mobile-use", toolName = "mobile_doctor"),
                    requestedInteraction = RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.MCP,
                        mcpServerName = "mobile-use",
                        mcpToolName = "mobile_doctor",
                        rawMemberKey = "mcp",
                    ),
                )
                coordinator.conversationSyncStore.upsertSummary(
                    CascadeSummary(
                        cascadeId = cid,
                        title = "MCP Session",
                        status = CortexStepStatus.WAITING,
                        workspaceUri = "file:///Users/dev/demo-repo",
                        stepCount = 112,
                        originInstanceUuid = hostUuid,
                        originHostName = "Demo-Mac",
                    ),
                )
                coordinator.chatStore.setActiveCascade(cid)
                coordinator.chatStore.applyLiveSteps(cid, listOf(mcpStep))
                coordinator.approvalSyncCoordinator.onStepPageReceived(
                    hostId = hostUuid,
                    cascadeId = cid,
                    steps = listOf(mcpStep),
                    coveredStartIndex = 110,
                    coveredEndExclusive = 112,
                    totalStepCount = 112,
                )

                coordinator.resolveWaitingInteraction(
                    cascadeId = cid,
                    stepIndex = 110,
                    decision = InteractionDecision.AllowOnce,
                    stepOverride = mcpStep,
                    instanceUuidOverride = hostUuid,
                )

                assertEquals(
                    0,
                    preflightReadCount,
                    "Freshly live-verified MCP approval must NOT waste a pre-flight read RPC",
                )
                assertEquals(1, interactionCount)
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun staleUnverifiedMcpApprovalUsesSingleStepCheckAndRejectsResolvedGate() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "host-mcp-stale"
            val cid = "cas-mcp-stale"
            var interactionCount = 0
            var streamCheckCount = 0
            var unaryTailSyncCount = 0

            val resolvedStepJson =
                """{"type":"CORTEX_STEP_TYPE_MCP_TOOL_CALL","status":"CORTEX_STEP_STATUS_DONE","mcp":{"serverName":"mobile-use","toolName":"mobile_doctor"}}"""
            val streamResp = singleStepStreamFrame(cid, stepIndex = 110, totalLength = 112, stepJson = resolvedStepJson)

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["Demo-Mac","2.35.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/StreamProxyCommand") -> {
                        val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val method = (arr[1] as JsonPrimitive).content.substringAfterLast('/')
                        if (method == "StreamAgentStateUpdates") {
                            streamCheckCount += 1
                            respond(
                                content = streamResp,
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond("", HttpStatusCode.NotFound)
                        }
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val method = (arr[1] as JsonPrimitive).content.substringAfterLast('/')
                        when (method) {
                            "HandleCascadeUserInteraction" -> {
                                interactionCount += 1
                                respond(
                                    content = proxyOk("{}"),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            "GetCascadeTrajectorySteps" -> {
                                unaryTailSyncCount += 1
                                respond(
                                    content = proxyOk("""{"steps":[]}"""),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            else -> respond(
                                content = proxyOk("""{"workspaceInfos":[],"trajectorySummaries":{}}"""),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val coordinator = buildCoordinatorWithEngine(engine)
            try {
                coordinator.connectCloudRelay(
                    relayUrlString = "https://antigravity.google.com/r/$hostUuid",
                    sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                    relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                    strictTargetMatch = false,
                )
                val staleMcpStep = CascadeStep(
                    cascadeId = cid,
                    stepIndex = 110,
                    type = CortexStepType.MCP_TOOL_CALL,
                    status = CortexStepStatus.WAITING,
                    mcpToolCall = McpToolCallPayload(serverName = "mobile-use", toolName = "mobile_doctor"),
                    requestedInteraction = RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.MCP,
                        mcpServerName = "mobile-use",
                        mcpToolName = "mobile_doctor",
                        rawMemberKey = "mcp",
                    ),
                )
                coordinator.conversationSyncStore.upsertSummary(
                    CascadeSummary(
                        cascadeId = cid,
                        title = "Stale MCP Session",
                        status = CortexStepStatus.WAITING,
                        workspaceUri = "file:///Users/dev/demo-repo",
                        stepCount = 112,
                        originInstanceUuid = hostUuid,
                        originHostName = "Demo-Mac",
                    ),
                )
                coordinator.chatStore.setActiveCascade(cid)
                // Intentionally NOT recorded in approvalSyncCoordinator -> simulates unverified cache.
                coordinator.chatStore.applyLiveSteps(cid, listOf(staleMcpStep))

                val err = runCatching {
                    coordinator.resolveWaitingInteraction(
                        cascadeId = cid,
                        stepIndex = 110,
                        decision = InteractionDecision.AllowOnce,
                        stepOverride = staleMcpStep,
                        instanceUuidOverride = hostUuid,
                    )
                }.exceptionOrNull()

                val httpErr = assertIs<AntigravityRpcError.HttpError>(err)
                assertEquals(409, httpErr.statusCode)
                assertEquals(1, streamCheckCount, "Unverified MCP approval must run bounded 1-step checkApprovalStep")
                assertEquals(0, unaryTailSyncCount, "Unverified MCP approval must NOT invoke 48-step forceSyncSteps")
                assertEquals(0, interactionCount, "Already-resolved MCP step must NOT dispatch HandleCascadeUserInteraction")
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun submittingApprovalLockActivatesImmediatelyBeforePreflightVerificationAndBlocksDuplicateTaps() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "host-lock-0"
            val cid = "cas-lock-0"
            val preflightStarted = CompletableDeferred<Unit>()
            val releasePreflight = CompletableDeferred<Unit>()
            var preflightCalls = 0
            var interactionCalls = 0

            val waitingCmdJson =
                """{"type":"CORTEX_STEP_TYPE_RUN_COMMAND","status":"CORTEX_STEP_STATUS_WAITING","runCommand":{"commandLine":"echo ok","cwd":"/Users/dev/demo-repo"},"requestedInteraction":{"runCommand":{"confirm":false,"proposedCommandLine":"echo ok","cwd":"/Users/dev/demo-repo"}}}"""
            val streamResp = singleStepStreamFrame(cid, stepIndex = 5, totalLength = 6, stepJson = waitingCmdJson)

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["Demo-Mac","2.35.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/StreamProxyCommand") -> {
                        val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val method = (arr[1] as JsonPrimitive).content.substringAfterLast('/')
                        if (method == "StreamAgentStateUpdates") {
                            preflightCalls += 1
                            preflightStarted.complete(Unit)
                            releasePreflight.await()
                            respond(
                                content = streamResp,
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        } else {
                            respond("", HttpStatusCode.NotFound)
                        }
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val method = (arr[1] as JsonPrimitive).content.substringAfterLast('/')
                        when (method) {
                            "HandleCascadeUserInteraction" -> {
                                interactionCalls += 1
                                respond(
                                    content = proxyOk("{}"),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            else -> respond(
                                content = proxyOk("""{"workspaceInfos":[],"trajectorySummaries":{}}"""),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val coordinator = buildCoordinatorWithEngine(engine)
            try {
                coordinator.connectCloudRelay(
                    relayUrlString = "https://antigravity.google.com/r/$hostUuid",
                    sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                    relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                    strictTargetMatch = false,
                )
                val cmdStep = CascadeStep(
                    cascadeId = cid,
                    stepIndex = 5,
                    type = CortexStepType.RUN_COMMAND,
                    status = CortexStepStatus.WAITING,
                    runCommand = RunCommandPayload(commandId = "cmd-5", commandLine = "echo ok", cwd = "/Users/dev/demo-repo"),
                    requestedInteraction = RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                        runCommand = RunCommandInteractionSpec(proposedCommandLine = "echo ok", cwd = "/Users/dev/demo-repo"),
                    ),
                )
                coordinator.conversationSyncStore.upsertSummary(
                    CascadeSummary(
                        cascadeId = cid,
                        title = "Command Approval",
                        status = CortexStepStatus.WAITING,
                        workspaceUri = "file:///Users/dev/demo-repo",
                        stepCount = 6,
                        originInstanceUuid = hostUuid,
                        originHostName = "Demo-Mac",
                    ),
                )
                coordinator.chatStore.setActiveCascade(cid)
                coordinator.chatStore.applyLiveSteps(cid, listOf(cmdStep))

                val firstTap = async {
                    coordinator.resolveWaitingInteraction(
                        cascadeId = cid,
                        stepIndex = 5,
                        decision = InteractionDecision.AllowOnce,
                        stepOverride = cmdStep,
                        instanceUuidOverride = hostUuid,
                    )
                }

                preflightStarted.await()
                assertTrue(
                    coordinator.chatState.value.isSubmittingApproval(cid, cmdStep),
                    "isSubmittingApproval must be true immediately during pre-flight verification",
                )

                val duplicateTapError = runCatching {
                    coordinator.resolveWaitingInteraction(
                        cascadeId = cid,
                        stepIndex = 5,
                        decision = InteractionDecision.AllowOnce,
                        stepOverride = cmdStep,
                        instanceUuidOverride = hostUuid,
                    )
                }.exceptionOrNull()
                assertIs<AntigravityRpcError.InteractionRejected>(duplicateTapError)
                assertEquals(1, preflightCalls, "Duplicate tap during pre-flight must not start another verification RPC")

                releasePreflight.complete(Unit)
                firstTap.await()

                assertFalse(
                    coordinator.chatState.value.isSubmittingApproval(cid, cmdStep),
                    "isSubmittingApproval must clear after completion",
                )
                assertEquals(1, interactionCalls)
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun clearResolvedWaitingStepTransitionsHomeToInProgressAndHoldsAgainstStaleWaitingSummaries() = runTest {
        val syncStore = ConversationSyncStore(
            projectionStorage = InMemoryProjectionStorage(),
            scope = this,
        )
        val cid = "cas-home-hold-1"
        val waitingStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 110,
            type = CortexStepType.MCP_TOOL_CALL,
            status = CortexStepStatus.WAITING,
            mcpToolCall = McpToolCallPayload(serverName = "mobile-use", toolName = "mobile_doctor"),
            requestedInteraction = RequestedInteraction(
                kind = RequestedInteraction.MemberKind.MCP,
                mcpServerName = "mobile-use",
                mcpToolName = "mobile_doctor",
                rawMemberKey = "mcp",
            ),
        )
        val initialSummary = CascadeSummary(
            cascadeId = cid,
            title = "Home Hold Test",
            workspaceUri = "file:///Users/dev/demo-repo",
            status = CortexStepStatus.WAITING,
            stepCount = 111,
            pendingInteractionTitle = "mobile_doctor",
            pendingWaitingSteps = listOf(waitingStep),
            originInstanceUuid = "host-home-1",
            originHostName = "Demo-Mac",
        )
        syncStore.upsertSummary(initialSummary)

        // Approving immediately transitions Home summary to IN_PROGRESS (never DONE or lingering WAITING).
        syncStore.clearResolvedWaitingStep(
            cascadeId = cid,
            waitingInteractionKey = waitingStep.waitingInteractionKey,
            approved = true,
        )
        assertEquals(CortexStepStatus.IN_PROGRESS, syncStore.state.value.summaries.first().status)
        assertTrue(syncStore.state.value.summaries.first().pendingWaitingSteps.isEmpty())

        // Stale summary stream event still carrying pre-approval WAITING at the same stepCount must NOT flip Home back.
        syncStore.applyStreamEvent(
            JsonStepAndSummaryDecoder.JetboxDecodedEvent(
                summaries = listOf(initialSummary),
            ),
        )
        assertEquals(
            CortexStepStatus.IN_PROGRESS,
            syncStore.state.value.summaries.first().status,
            "Stale WAITING summary stream frame must not resurrect Needs you on Home after Allow",
        )

        // A newer waiting step (stepCount advanced) immediately retires the hold and surfaces on Home.
        val newerStep = waitingStep.copy(
            stepIndex = 112,
            mcpToolCall = McpToolCallPayload(serverName = "mobile-use", toolName = "mobile_tap"),
            requestedInteraction = waitingStep.requestedInteraction?.copy(mcpToolName = "mobile_tap"),
        )
        syncStore.applyStreamEvent(
            JsonStepAndSummaryDecoder.JetboxDecodedEvent(
                summaries = listOf(
                    initialSummary.copy(
                        stepCount = 113,
                        pendingInteractionTitle = "mobile_tap",
                        pendingWaitingSteps = listOf(newerStep),
                    ),
                ),
            ),
        )
        assertEquals(CortexStepStatus.WAITING, syncStore.state.value.summaries.first().status)
    }

    @Test
    fun markSubmissionConfirmedFallbackMatchesAccountMismatchAndClearsHomeWaiting() {
        val coordinator = ApprovalSyncCoordinator()
        val hostId = "host-acc-mismatch"
        val cid = "cas-acc-mismatch"
        val step = CascadeStep(
            cascadeId = cid,
            stepIndex = 42,
            type = CortexStepType.MCP_TOOL_CALL,
            status = CortexStepStatus.WAITING,
            mcpToolCall = McpToolCallPayload(serverName = "mobile-use", toolName = "mobile_doctor"),
            requestedInteraction = RequestedInteraction(
                kind = RequestedInteraction.MemberKind.MCP,
                mcpServerName = "mobile-use",
                mcpToolName = "mobile_doctor",
                rawMemberKey = "mcp",
            ),
        )
        coordinator.onStepPageReceived(
            hostId = hostId,
            cascadeId = cid,
            steps = listOf(step),
            coveredStartIndex = 42,
            coveredEndExclusive = 43,
            totalStepCount = 43,
            accountId = "default",
        )
        assertTrue(coordinator.hasPendingApproval(cid, hostId))

        // Submission confirms with resolved auth email rather than "default" -> fallback match still clears it!
        coordinator.markSubmissionConfirmed(
            ApprovalIdentity(
                accountId = "dev@example.com",
                hostId = hostId,
                cascadeId = cid,
                stepIndex = 42,
                interactionKey = step.waitingInteractionKey,
            ),
        )
        assertFalse(
            coordinator.hasPendingApproval(cid, hostId),
            "markSubmissionConfirmed must clear matching pending approval even if accountId differs",
        )
        val convRecord = coordinator.state.value.conversationsByKey.values.firstOrNull {
            it.hostId == hostId && it.cascadeId == cid
        }
        assertEquals("running", convRecord?.homePresentation)
    }

    @Test
    fun boundedRunningApprovalCatchUpDrainsFiveRunningSessionsAndClearsSyncingState() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "host-five-running"
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["Demo-Mac","2.35.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val method = (arr[1] as JsonPrimitive).content.substringAfterLast('/')
                        when (method) {
                            "GetCascadeTrajectorySteps" -> respond(
                                content = """["",[["content-type","application/proto"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                            else -> respond(
                                content = proxyOk("""{"workspaceInfos":[],"trajectorySummaries":{}}"""),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val coordinator = buildCoordinatorWithEngine(engine)
            try {
                coordinator.connectCloudRelay(
                    relayUrlString = "https://antigravity.google.com/r/$hostUuid",
                    sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                    relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                    strictTargetMatch = false,
                )
                coordinator.hostSyncHealthTracker.recordStreamFrame(hostId = hostUuid, hasBusinessPayload = true)
                val runningSummaries = (1..5).map { idx ->
                    CascadeSummary(
                        cascadeId = "cas-run-$idx",
                        title = "Running #$idx",
                        workspaceUri = "file:///Users/dev/demo-repo",
                        status = CortexStepStatus.IN_PROGRESS,
                        stepCount = 20 + idx,
                        originInstanceUuid = hostUuid,
                        originHostName = "Demo-Mac",
                    )
                }
                runningSummaries.forEach { coordinator.conversationSyncStore.upsertSummary(it) }
                coordinator.approvalSyncCoordinator.onSummaryBatchReceived(
                    hostId = hostUuid,
                    summaries = runningSummaries,
                )

                val verified = coordinator.runBoundedRunningApprovalCatchUp(
                    reason = CatchUpReason.FOREGROUND_RECOVERY,
                    targetHostId = hostUuid,
                )
                assertEquals(5, verified, "Default bounded catch-up must drain all 5 running sessions in one pass")
                val health = coordinator.hostSyncHealthTracker.snapshot(hostUuid)
                assertEquals(0, health.pendingCatchUpCount)
                assertEquals(HostBusinessSyncState.FRESH, health.syncState)
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun boundedRunningApprovalCatchUpSkipsDispatchWhenHostCircuitIsOpen() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "host-circuit-open-catchup"
            val counterMutex = Mutex()
            var stepRpcCount = 0
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["Demo-Mac","2.35.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val method = (arr[1] as JsonPrimitive).content.substringAfterLast('/')
                        if (method == "GetCascadeTrajectorySteps") {
                            counterMutex.withLock { stepRpcCount += 1 }
                        }
                        respond(
                            content = proxyOk("""{"workspaceInfos":[],"trajectorySummaries":{}}"""),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                        )
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }

            val coordinator = buildCoordinatorWithEngine(engine)
            try {
                coordinator.connectCloudRelay(
                    relayUrlString = "https://antigravity.google.com/r/$hostUuid",
                    sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                    relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                    strictTargetMatch = false,
                )
                val runningSummary = CascadeSummary(
                    cascadeId = "cas-circuit-open-1",
                    title = "Running While Circuit Open",
                    workspaceUri = "file:///Users/dev/demo-repo",
                    status = CortexStepStatus.IN_PROGRESS,
                    stepCount = 42,
                    originInstanceUuid = hostUuid,
                    originHostName = "Demo-Mac",
                )
                coordinator.isCircuitOpenOverrideForTesting = { it == hostUuid }
                coordinator.conversationSyncStore.upsertSummary(runningSummary)
                coordinator.approvalSyncCoordinator.onSummaryBatchReceived(
                    hostId = hostUuid,
                    summaries = listOf(runningSummary),
                )
                coordinator.hostSyncHealthTracker.recordSyncFailure(
                    hostId = hostUuid,
                    reason = "tunnel-unavailable",
                    isTunnelUnavailable = true,
                )
                assertEquals(
                    HostBusinessSyncState.UNAVAILABLE,
                    coordinator.hostSyncHealthTracker.snapshot(hostUuid).syncState,
                )

                val verified = coordinator.runBoundedRunningApprovalCatchUp(
                    reason = CatchUpReason.FOREGROUND_RECOVERY,
                    targetHostId = hostUuid,
                )
                assertEquals(0, verified)
                assertEquals(
                    0,
                    counterMutex.withLock { stepRpcCount },
                    "Background approval catch-up must not dispatch GetCascadeTrajectorySteps while host circuit is open",
                )
                assertEquals(
                    HostBusinessSyncState.UNAVAILABLE,
                    coordinator.hostSyncHealthTracker.snapshot(hostUuid).syncState,
                    "Skipping catch-up on circuit-open host must not transition hostSyncHealthTracker to SYNCING",
                )
            } finally {
                coordinator.isCircuitOpenOverrideForTesting = null
                coordinator.close()
            }
        }
    }

    @Test
    fun desktopApprovedSummaryImmediatelyTriggersVerificationAndClearsHomeWaitingToInProgress() = runTest {
        var nowMs = 1_700_000_000_000L
        val approvalCoordinator = ApprovalSyncCoordinator(clockMs = { nowMs })
        val syncStore = ConversationSyncStore(
            projectionStorage = InMemoryProjectionStorage(),
            scope = backgroundScope,
        )
        syncStore.approvalSyncCoordinator = approvalCoordinator
        val triggeredHosts = mutableListOf<String>()
        approvalCoordinator.onImmediateVerificationNeeded = { triggeredHosts.add(it) }

        val hostId = "host-pc-approve"
        val cid = "cas-pc-approved-01"
        val waitingStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 10,
            type = CortexStepType.RUN_COMMAND,
            status = CortexStepStatus.WAITING,
            runCommand = RunCommandPayload(commandId = "cmd-10", commandLine = "make test", cwd = "/Users/dev/demo"),
            requestedInteraction = RequestedInteraction(
                kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                runCommand = RunCommandInteractionSpec(proposedCommandLine = "make test", cwd = "/Users/dev/demo"),
            ),
        )
        val initialWaitingSummary = CascadeSummary(
            cascadeId = cid,
            title = "PC Approved Session",
            workspaceUri = "file:///Users/dev/demo",
            status = CortexStepStatus.WAITING,
            stepCount = 11,
            pendingInteractionTitle = "make test",
            pendingWaitingSteps = listOf(waitingStep),
            originInstanceUuid = hostId,
            originHostName = "Demo-Mac",
        )
        syncStore.upsertSummary(initialWaitingSummary)
        approvalCoordinator.onSummaryBatchReceived(
            hostId = hostId,
            summaries = listOf(initialWaitingSummary),
            source = ApprovalDiscoverySource.SUMMARY_STREAM,
            nowMs = nowMs,
        )
        assertTrue(approvalCoordinator.hasPendingApproval(cid, hostId))

        // 1s later: User clicks Approve on PC -> Desktop emits SUMMARY_STREAM with IN_PROGRESS & stepCount=12.
        nowMs += 1_000L
        val pcResumedSummary = initialWaitingSummary.copy(
            status = CortexStepStatus.IN_PROGRESS,
            stepCount = 12,
            pendingInteractionTitle = null,
            pendingWaitingSteps = emptyList(),
        )
        approvalCoordinator.onSummaryBatchReceived(
            hostId = hostId,
            summaries = listOf(pcResumedSummary),
            source = ApprovalDiscoverySource.SUMMARY_STREAM,
            nowMs = nowMs,
        )
        assertEquals(
            listOf(hostId),
            triggeredHosts,
            "PC approval advancing stepCount/status out of WAITING must trigger immediate verification without waiting 30s",
        )
        val plan = approvalCoordinator.planBoundedCatchUp(
            hostId = hostId,
            activeCascadeId = null,
            summaries = listOf(pcResumedSummary),
            reason = CatchUpReason.KNOWN_APPROVAL_REVERIFY,
            nowMs = nowMs,
        )
        assertEquals(1, plan.size)
        assertEquals(cid, plan.first().cascadeId)
        assertTrue(plan.first().fetchStartIndex <= 10 && plan.first().fetchStartIndex + plan.first().fetchCount >= 12)

        // Bounded verification fetches live steps: step 10 is DONE, step 11 is IN_PROGRESS (still running!).
        nowMs += 300L
        val liveSteps = listOf(
            waitingStep.copy(status = CortexStepStatus.DONE),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 11,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.IN_PROGRESS,
            ),
        )
        syncStore.applyHydratedStepsMetadata(
            host = null,
            cascadeId = cid,
            steps = liveSteps,
            persist = false,
            coveredStartIndex = 8,
            coveredEndExclusive = 12,
        )
        assertFalse(approvalCoordinator.hasPendingApproval(cid, hostId))
        val updated = syncStore.state.value.summaries.first { it.cascadeId == cid }
        assertEquals(
            CortexStepStatus.IN_PROGRESS,
            updated.status,
            "applyHydratedStepsMetadata must immediately move PC-approved session from WAITING to IN_PROGRESS",
        )
        assertTrue(updated.pendingWaitingSteps.isEmpty(), "Resolved waiting steps must be cleared from summary")
        assertNull(updated.pendingInteractionTitle)

        // Lagging summary stream frame 2s later carrying old step 10 must NOT resurrect the resolved approval.
        nowMs += 2_000L
        approvalCoordinator.onSummaryBatchReceived(
            hostId = hostId,
            summaries = listOf(initialWaitingSummary),
            source = ApprovalDiscoverySource.SUMMARY_STREAM,
            nowMs = nowMs,
        )
        assertFalse(
            approvalCoordinator.hasPendingApproval(cid, hostId),
            "Lagging summary frame within cooldown must not resurrect already-resolved approval",
        )
    }

    @Test
    fun resolveHomeApprovalOnStaleDesktopResolvedRunCommandClearsStateWithoutFailure() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "host-stale-cmd"
            val cid = "cas-stale-cmd-01"
            var writeCount = 0
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["Demo-Mac","2.35.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/StreamProxyCommand") -> respond(
                        content = singleStepStreamFrame(
                            cid = cid,
                            stepIndex = 0,
                            totalLength = 1,
                            stepJson = """{"type":"CORTEX_STEP_TYPE_RUN_COMMAND","status":"CORTEX_STEP_STATUS_DONE","runCommand":{"commandId":"cmd-0","commandLine":"make build"}}""",
                        ),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/ProxyCommand") -> {
                        val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val method = (arr[1] as JsonPrimitive).content.substringAfterLast('/')
                        when (method) {
                            "HandleCascadeUserInteraction" -> {
                                writeCount += 1
                                respond(
                                    content = proxyOk("""{}"""),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            "GetCascadeTrajectorySteps" -> {
                                // Protobuf GetCascadeTrajectoryStepsResponse with 1 step: type=21 (RUN_COMMAND), status=3 (DONE)
                                val protoB64 = byteArrayOf(0x0A, 4, 0x08, 21, 0x20, 3).toByteString().base64()
                                respond(
                                    content = """["$protoB64",[["content-type","application/proto"]]]""",
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            else -> respond(
                                content = proxyOk("""{"workspaceInfos":[],"trajectorySummaries":{}}"""),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    }
                    else -> respond("", HttpStatusCode.NotFound)
                }
            }
            val coordinator = buildCoordinatorWithEngine(engine)
            try {
                coordinator.connectCloudRelay(
                    relayUrlString = "https://antigravity.google.com/r/$hostUuid",
                    sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                    relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                    strictTargetMatch = false,
                )
                val staleStep = CascadeStep(
                    cascadeId = cid,
                    stepIndex = 0,
                    type = CortexStepType.RUN_COMMAND,
                    status = CortexStepStatus.WAITING,
                    runCommand = RunCommandPayload(commandId = "cmd-0", commandLine = "make build", cwd = "/Users/dev/demo"),
                    requestedInteraction = RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                        runCommand = RunCommandInteractionSpec(proposedCommandLine = "make build", cwd = "/Users/dev/demo"),
                    ),
                )
                val waitingSummary = CascadeSummary(
                    cascadeId = cid,
                    title = "Stale Command Approval",
                    workspaceUri = "file:///Users/dev/demo",
                    status = CortexStepStatus.WAITING,
                    stepCount = 1,
                    pendingInteractionTitle = "make build",
                    pendingWaitingSteps = listOf(staleStep),
                    originInstanceUuid = hostUuid,
                    originHostName = "Demo-Mac",
                )
                coordinator.conversationSyncStore.upsertSummary(waitingSummary)
                coordinator.approvalSyncCoordinator.onSummaryBatchReceived(hostUuid, listOf(waitingSummary))
                coordinator.chatStore.applyLiveSteps(cid, listOf(staleStep))

                val homeResult = coordinator.resolveHomeApproval(cascadeId = cid, allow = true, preferredStepIndex = 0)
                assertTrue(homeResult, "Home approval on already-Desktop-resolved command must succeed cleanly without surfacing a failure")
                assertEquals(0, writeCount, "Must NOT dispatch HandleCascadeUserInteraction when Desktop already resolved the command")
                assertFalse(coordinator.approvalSyncCoordinator.hasPendingApproval(cid, hostUuid))
                val updated = coordinator.syncState.value.summaries.first { it.cascadeId == cid }
                assertEquals(CortexStepStatus.IN_PROGRESS, updated.status)
                assertTrue(updated.pendingWaitingSteps.isEmpty())
            } finally {
                coordinator.close()
            }
        }
    }
}
