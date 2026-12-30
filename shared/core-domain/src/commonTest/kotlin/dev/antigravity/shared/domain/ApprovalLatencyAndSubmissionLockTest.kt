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
import dev.antigravity.shared.protocol.ProtobufStepCodec
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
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
    fun freshlyVerifiedMcpApprovalAsksTheHostOnceWithoutFullTailForceSync() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "host-mcp-fast"
            val cid = "cas-mcp-fast"
            var singleStepReadCount = 0
            var tailReadCount = 0
            var interactionCount = 0

            val waitingMcpJson =
                """{"type":"CORTEX_STEP_TYPE_MCP_TOOL_CALL","status":"CORTEX_STEP_STATUS_WAITING","requestedInteraction":{"mcp":{"serverName":"mobile-use","toolName":"mobile_doctor"}}}"""
            val streamResp = singleStepStreamFrame(cid, stepIndex = 110, totalLength = 112, stepJson = waitingMcpJson)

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
                            singleStepReadCount += 1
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
                                tailReadCount += 1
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

                // The host does not compare the tool it is asked to allow, so a recent read is not enough.
                assertEquals(1, singleStepReadCount, "An MCP approval must ask the host for its one step")
                assertEquals(0, tailReadCount, "An MCP approval must NOT wait for a full-tail sync")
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
    fun theStateSaysWhichDecisionIsOnItsWay() {
        val store = CascadeChatDomainStore(InMemoryProjectionStorage())
        val step = CascadeStep(
            cascadeId = "cas-decision-1",
            stepIndex = 3,
            type = CortexStepType.RUN_COMMAND,
            status = CortexStepStatus.WAITING,
            requestedInteraction = RequestedInteraction(
                kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                runCommand = RunCommandInteractionSpec(proposedCommandLine = "echo ok", cwd = "/Users/dev/demo-repo"),
            ),
        )
        fun isDenying() = store.state.value.isSubmittingDenial(step.cascadeId, step)
        fun isSubmitting() = store.state.value.isSubmittingApproval(step.cascadeId, step)

        val denial = store.tryBeginApprovalSubmission(step.cascadeId, step, InteractionDecision.Reject)
        assertTrue(isSubmitting() && isDenying())
        assertNull(
            store.tryBeginApprovalSubmission(step.cascadeId, step, InteractionDecision.AllowOnce),
            "A second tap must not start another decision",
        )
        assertTrue(isDenying(), "A second tap must not change which decision is on its way")

        store.endApprovalSubmission(denial.orEmpty())
        assertFalse(isSubmitting() || isDenying())

        store.tryBeginApprovalSubmission(step.cascadeId, step, InteractionDecision.AllowOnce)
        assertTrue(isSubmitting() && !isDenying())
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
    fun quietTailRunsWithoutHeartbeatAndSkipsBackgroundAndFreshSiblings() = runTest {
        withContext(Dispatchers.Default) {
            val read = CompletableDeferred<ByteArray>()
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                if (path.endsWith("/GetCascadeTrajectorySteps")) {
                    read.complete((request.body as ByteArrayContent).bytes())
                    respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/proto"))
                } else {
                    respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }
            val coordinator = buildCoordinatorWithEngine(engine)
            try {
                coordinator.setAppForeground(false)
                coordinator.connectDirectLan("http://127.0.0.1:42100", "demo", startSummaryStream = false)
                val host = coordinator.connectionState.value.activeHost!!.instanceId
                val rows = listOf("fresh", "quiet").map { id ->
                    CascadeSummary(
                        cascadeId = id, title = id, workspaceUri = "file:///sample", status = CortexStepStatus.IN_PROGRESS,
                        stepCount = 50, originInstanceUuid = host,
                    )
                }
                rows.forEach { coordinator.conversationSyncStore.upsertSummary(it) }
                val approvals = coordinator.approvalSyncCoordinator
                approvals.onSummaryBatchReceived(host, rows)
                for (row in rows) {
                    val step = CascadeStep(row.cascadeId, 49, CortexStepType.PLANNER_RESPONSE, CortexStepStatus.DONE)
                    if (row.cascadeId == "quiet") {
                        approvals.onStepPageReceived(host, row.cascadeId, listOf(step), 49, 50, 50, nowMs = 1L)
                    } else {
                        approvals.onStepPageReceived(host, row.cascadeId, listOf(step), 49, 50, 50)
                    }
                }
                assertFalse(read.isCompleted)
                coordinator.setAppForeground(true)
                val request = withTimeout(8_000) { read.await() }
                assertTrue(request.contentEquals(ProtobufStepCodec.encodeGetStepsRequest("quiet", 48, 50)))
                assertEquals(1L, approvals.state.value.catchUpScheduled)
            } finally {
                coordinator.close()
            }
        }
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
                val before = coordinator.approvalSyncCoordinator.state.value.catchUpScheduled
                coordinator.approvalSyncCoordinator.onSummaryBatchReceived(
                    hostUuid, runningSummaries.map { it.copy(stepCount = it.stepCount + 1) },
                )
                val drained = coordinator.runBoundedRunningApprovalCatchUp(
                    reason = CatchUpReason.STREAM_RECONNECT,
                    targetHostId = hostUuid,
                    maxItems = 2,
                )
                assertEquals(5, drained)
                assertEquals(5L, coordinator.approvalSyncCoordinator.state.value.catchUpScheduled - before)
                val health = coordinator.hostSyncHealthTracker.snapshot(hostUuid)
                assertEquals(0, health.pendingCatchUpCount)
                assertEquals(HostBusinessSyncState.FRESH, health.syncState)
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun failedBackgroundStepReadsDoNotMarkALiveHostDelayed() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "host-failed-reads"
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["Demo-Mac","2.35.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    // Keep the summary stream open so that only the step reads can change the host state.
                    path.endsWith("/StreamProxyCommand") -> awaitCancellation()
                    path.endsWith("/ProxyCommand") -> {
                        val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val method = (arr[1] as JsonPrimitive).content.substringAfterLast('/')
                        if (method == "GetCascadeTrajectorySteps") {
                            respond("", HttpStatusCode.UnsupportedMediaType)
                        } else {
                            respond(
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
                val running = (1..3).map { idx ->
                    CascadeSummary(
                        cascadeId = "cas-failed-read-$idx",
                        title = "Running #$idx",
                        workspaceUri = "file:///Users/dev/demo-repo",
                        status = CortexStepStatus.IN_PROGRESS,
                        stepCount = 20 + idx,
                        originInstanceUuid = hostUuid,
                        originHostName = "Demo-Mac",
                    )
                }
                running.forEach { coordinator.conversationSyncStore.upsertSummary(it) }
                coordinator.approvalSyncCoordinator.onSummaryBatchReceived(hostId = hostUuid, summaries = running)

                val verified = coordinator.runBoundedRunningApprovalCatchUp(
                    reason = CatchUpReason.FOREGROUND_RECOVERY,
                    targetHostId = hostUuid,
                )
                assertEquals(0, verified)
                val health = coordinator.hostSyncHealthTracker.snapshot(hostUuid)
                assertEquals(1, health.consecutiveSyncFailures, "Reads that fail in one pass are one failed attempt")
                assertEquals(HostBusinessSyncState.FRESH, health.syncState)
                // Each conversation still records its own failure and waits for its own retry.
                val records = coordinator.approvalSyncCoordinator.state.value.conversationsByKey.values
                    .filter { it.cascadeId.startsWith("cas-failed-read-") }
                assertEquals(3, records.count { it.consecutiveFailures == 1 && it.nextRetryAtMs != null })
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun runningCloudSummariesDoNotBlockLocalHostFromReachingFresh() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "host-cloud-isolation"
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["Demo-Mac","2.35.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/StreamProxyCommand") -> awaitCancellation()
                    path.endsWith("/ProxyCommand") -> {
                        val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val method = (arr[1] as JsonPrimitive).content.substringAfterLast('/')
                        val body = if (method == "GetCascadeTrajectorySteps") {
                            """{"steps":[{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_IN_PROGRESS","plannerResponse":{"response":"Working"}}]}"""
                        } else {
                            """{"workspaceInfos":[],"trajectorySummaries":{}}"""
                        }
                        respond(
                            content = proxyOk(body),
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
                coordinator.hostSyncHealthTracker.recordStreamFrame(hostId = hostUuid, hasBusinessPayload = true)
                val cloudRunning = listOf(
                    CascadeSummary(
                        cascadeId = "cas-cloud-run-1",
                        title = "Cloud Task 1",
                        workspaceUri = "",
                        status = CortexStepStatus.IN_PROGRESS,
                        stepCount = 0,
                        isCloud = true,
                        originInstanceUuid = null,
                        originHostName = "Antigravity Cloud",
                    ),
                    CascadeSummary(
                        cascadeId = "cas-cloud-run-2",
                        title = "Cloud Task 2",
                        workspaceUri = "",
                        status = CortexStepStatus.IN_PROGRESS,
                        stepCount = 651,
                        isCloud = true,
                        originInstanceUuid = null,
                        originHostName = "Antigravity Cloud",
                    ),
                )
                val localRunning = CascadeSummary(
                    cascadeId = "cas-local-run-1",
                    title = "Local Task",
                    workspaceUri = "file:///Users/dev/demo-repo",
                    status = CortexStepStatus.IN_PROGRESS,
                    stepCount = 12,
                    originInstanceUuid = hostUuid,
                    originHostName = "Demo-Mac",
                )
                (cloudRunning + localRunning).forEach { coordinator.conversationSyncStore.upsertSummary(it) }
                coordinator.approvalSyncCoordinator.onSummaryBatchReceived(hostId = "cloud", summaries = cloudRunning)
                coordinator.approvalSyncCoordinator.onSummaryBatchReceived(hostId = hostUuid, summaries = listOf(localRunning))

                val verified = coordinator.runBoundedRunningApprovalCatchUp(
                    reason = CatchUpReason.RUNNING_STEP_DELTA,
                    targetHostId = hostUuid,
                )
                assertEquals(1, verified)
                val health = coordinator.hostSyncHealthTracker.snapshot(hostUuid)
                assertEquals(0, health.pendingCatchUpCount, "Cloud summaries must never leave queued catch-up debt on local host")
                assertEquals(HostBusinessSyncState.FRESH, health.syncState, "Local host must return to FRESH instead of locking in Delayed")
                val anomalies = coordinator.approvalSyncCoordinator.detectAnomalies(
                    selectedHostId = hostUuid,
                    activeHostId = hostUuid,
                    resolvedHostId = hostUuid,
                    streamHostId = hostUuid,
                    hostHealth = health,
                )
                assertFalse(SyncDiagnosticAnomaly.RECOVERY_INCOMPLETE in anomalies)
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
                    // Each summary-stream open attempt marks the host SYNCING on its own, at any time after connect.
                    startSummaryStream = false,
                )
                // The push stream connects in the background and would mark the host reachable again.
                coordinator.conversationSyncStore.stopSummarySubscriptionStream()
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

    @Test
    fun freshlyLiveVerifiedRunCommandSkipsRedundantPreflightAndNonTrailingWaitingDoesNotLoopReverify() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "host-cmd-fresh-nontrailing"
            val cid = "cas-cmd-fresh-387"
            val counterMutex = Mutex()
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
                            counterMutex.withLock { preflightReadCount += 1 }
                        } else {
                            // Keep the background summary stream open and quiet. If it fails, the host is
                            // correctly marked for re-verification, at a moment this test cannot control.
                            awaitCancellation()
                        }
                        respond("", HttpStatusCode.GatewayTimeout)
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val method = (arr[1] as JsonPrimitive).content.substringAfterLast('/')
                        when (method) {
                            "HandleCascadeUserInteraction" -> {
                                counterMutex.withLock { interactionCount += 1 }
                                respond(
                                    content = proxyOk("{}"),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            "GetCascadeTrajectorySteps" -> {
                                counterMutex.withLock { preflightReadCount += 1 }
                                respond("", HttpStatusCode.GatewayTimeout)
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
                    stepIndex = 387,
                    type = CortexStepType.RUN_COMMAND,
                    status = CortexStepStatus.WAITING,
                    runCommand = RunCommandPayload(commandId = "cmd-387", commandLine = "echo ok", cwd = "/Users/dev/demo-repo"),
                    requestedInteraction = RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                        runCommand = RunCommandInteractionSpec(proposedCommandLine = "echo ok", cwd = "/Users/dev/demo-repo"),
                    ),
                )
                val trailingStep = CascadeStep(
                    cascadeId = cid,
                    stepIndex = 388,
                    type = CortexStepType.CHECKPOINT,
                    status = CortexStepStatus.DONE,
                )
                val waitingSummary = CascadeSummary(
                    cascadeId = cid,
                    title = "Non-trailing Command Approval",
                    status = CortexStepStatus.WAITING,
                    workspaceUri = "file:///Users/dev/demo-repo",
                    stepCount = 389,
                    originInstanceUuid = hostUuid,
                    originHostName = "Demo-Mac",
                )
                coordinator.conversationSyncStore.upsertSummary(waitingSummary)
                coordinator.chatStore.applyLiveSteps(cid, listOf(cmdStep, trailingStep))
                coordinator.approvalSyncCoordinator.onStepPageReceived(
                    hostId = hostUuid,
                    cascadeId = cid,
                    steps = listOf(cmdStep, trailingStep),
                    coveredStartIndex = 359,
                    coveredEndExclusive = 389,
                    totalStepCount = 389,
                    source = ApprovalDiscoverySource.BOUNDED_CATCHUP,
                )
                assertTrue(coordinator.approvalSyncCoordinator.hasPendingApproval(cid, hostUuid))

                // Subsequent unchanged WAITING summary at stepCount=389 (389 > 387+1) must NOT mark stale
                // or trigger a redundant known-approval-reverify loop.
                val triggeredHosts = mutableListOf<String>()
                coordinator.approvalSyncCoordinator.onImmediateVerificationNeeded = { triggeredHosts.add(it) }
                coordinator.approvalSyncCoordinator.onSummaryBatchReceived(
                    hostId = hostUuid,
                    summaries = listOf(waitingSummary),
                    source = ApprovalDiscoverySource.SUMMARY_STREAM,
                )
                assertTrue(
                    triggeredHosts.isEmpty(),
                    "Unchanged WAITING summary with trailing step (387 of 389) must not trigger immediate reverify",
                )
                val catchUpPlan = coordinator.approvalSyncCoordinator.planBoundedCatchUp(
                    hostId = hostUuid,
                    activeCascadeId = null,
                    summaries = listOf(waitingSummary),
                    reason = CatchUpReason.RUNNING_STALE_CHECK,
                )
                assertTrue(
                    catchUpPlan.none { it.cascadeId == cid && it.reason == CatchUpReason.KNOWN_APPROVAL_REVERIFY },
                    "Freshly verified non-trailing waiting step must not loop known-approval-reverify",
                )

                // Tapping Allow immediately dispatches HandleCascadeUserInteraction without a redundant pre-check.
                coordinator.resolveWaitingInteraction(
                    cascadeId = cid,
                    stepIndex = 387,
                    decision = InteractionDecision.AllowOnce,
                    stepOverride = cmdStep,
                    instanceUuidOverride = hostUuid,
                )
                assertEquals(
                    0,
                    counterMutex.withLock { preflightReadCount },
                    "Freshly live-verified RUN_COMMAND approval must skip redundant pre-flight check",
                )
                assertEquals(1, counterMutex.withLock { interactionCount })
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun checkApprovalStepFallsBackToUnaryProtoWhenBoundedStreamTimesOut() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "host-cmd-unary-fallback"
            val cid = "cas-cmd-unary-387"
            val counterMutex = Mutex()
            var streamAttempts = 0
            var unaryAttempts = 0
            var interactionCount = 0

            fun pbVarint(v: Long): ByteArray = ProtobufStepCodec.encodeVarint(v.toULong())
            fun pbLd(field: Int, bytes: ByteArray): ByteArray =
                pbVarint(((field shl 3) or 2).toLong()) + pbVarint(bytes.size.toLong()) + bytes
            fun pbStr(field: Int, text: String): ByteArray = pbLd(field, text.encodeToByteArray())
            fun pbVar(field: Int, value: Long): ByteArray = pbVarint((field shl 3).toLong()) + pbVarint(value)

            val rcPayload = pbStr(2, "/Users/dev/demo-repo") + pbStr(23, "echo ok") + pbStr(25, "echo ok")
            val rcStepBytes = pbVar(1, 21) + pbVar(4, 9) + pbLd(56, pbLd(3, ByteArray(0))) + pbLd(28, rcPayload)
            val protoB64 = pbLd(1, rcStepBytes).toByteString().base64()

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
                            counterMutex.withLock { streamAttempts += 1 }
                        }
                        respond("Stream timed out", HttpStatusCode.GatewayTimeout)
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val method = (arr[1] as JsonPrimitive).content.substringAfterLast('/')
                        when (method) {
                            "GetCascadeTrajectorySteps" -> {
                                counterMutex.withLock { unaryAttempts += 1 }
                                respond(
                                    content = """["$protoB64",[["content-type","application/proto"]]]""",
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            "HandleCascadeUserInteraction" -> {
                                counterMutex.withLock { interactionCount += 1 }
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
                    stepIndex = 387,
                    type = CortexStepType.RUN_COMMAND,
                    status = CortexStepStatus.WAITING,
                    runCommand = RunCommandPayload(commandId = "cmd-387", commandLine = "echo ok", cwd = "/Users/dev/demo-repo"),
                    requestedInteraction = RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                        runCommand = RunCommandInteractionSpec(proposedCommandLine = "echo ok", cwd = "/Users/dev/demo-repo"),
                    ),
                )
                val waitingSummary = CascadeSummary(
                    cascadeId = cid,
                    title = "Unary Fallback Command Approval",
                    status = CortexStepStatus.WAITING,
                    workspaceUri = "file:///Users/dev/demo-repo",
                    stepCount = 389,
                    pendingWaitingSteps = listOf(cmdStep),
                    originInstanceUuid = hostUuid,
                    originHostName = "Demo-Mac",
                )
                coordinator.conversationSyncStore.upsertSummary(waitingSummary)
                // Summary-only discovery (not live-step verified) forces pre-flight checkApprovalStep.
                coordinator.approvalSyncCoordinator.onSummaryBatchReceived(hostUuid, listOf(waitingSummary))
                coordinator.chatStore.applyLiveSteps(cid, listOf(cmdStep))

                coordinator.resolveWaitingInteraction(
                    cascadeId = cid,
                    stepIndex = 387,
                    decision = InteractionDecision.AllowOnce,
                    stepOverride = cmdStep,
                    instanceUuidOverride = hostUuid,
                )

                assertEquals(1, counterMutex.withLock { streamAttempts })
                assertEquals(1, counterMutex.withLock { unaryAttempts })
                assertEquals(1, counterMutex.withLock { interactionCount })
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun runCommandPreflightTimeoutSurfacesClearRetryableDetailWithoutPrefix() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "host-cmd-timeout-msg"
            val cid = "cas-cmd-timeout-msg"

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """[[["$hostUuid",["Demo-Mac","2.35.0",true],1,[1740000000,0]]],5]""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                    path.endsWith("/StreamProxyCommand") -> respond("Gateway Timeout", HttpStatusCode.GatewayTimeout)
                    path.endsWith("/ProxyCommand") -> {
                        val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val method = (arr[1] as JsonPrimitive).content.substringAfterLast('/')
                        when (method) {
                            "GetCascadeTrajectorySteps" -> respond("Gateway Timeout", HttpStatusCode.GatewayTimeout)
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
                    stepIndex = 10,
                    type = CortexStepType.RUN_COMMAND,
                    status = CortexStepStatus.WAITING,
                    runCommand = RunCommandPayload(commandId = "cmd-10", commandLine = "echo ok", cwd = "/Users/dev/demo-repo"),
                    requestedInteraction = RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                        runCommand = RunCommandInteractionSpec(proposedCommandLine = "echo ok", cwd = "/Users/dev/demo-repo"),
                    ),
                )
                coordinator.conversationSyncStore.upsertSummary(
                    CascadeSummary(
                        cascadeId = cid,
                        title = "Timeout Detail Test",
                        status = CortexStepStatus.WAITING,
                        workspaceUri = "file:///Users/dev/demo-repo",
                        stepCount = 12,
                        originInstanceUuid = hostUuid,
                        originHostName = "Demo-Mac",
                    ),
                )
                coordinator.chatStore.applyLiveSteps(cid, listOf(cmdStep))

                val err = runCatching {
                    coordinator.resolveWaitingInteraction(
                        cascadeId = cid,
                        stepIndex = 10,
                        decision = InteractionDecision.AllowOnce,
                        stepOverride = cmdStep,
                        instanceUuidOverride = hostUuid,
                    )
                }.exceptionOrNull()

                val rejected = assertIs<AntigravityRpcError.InteractionRejected>(err)
                assertTrue(rejected.detail.contains("timed out", ignoreCase = true))
                assertFalse(rejected.isUncertainApproval(), "Pre-execution verification timeout must stay immediately retryable")
                val formatted = ProtocolCompatibilityEngine.formatUserFacingRpcError(rejected)
                assertEquals(rejected.detail, formatted)
                assertFalse(formatted.startsWith("Interaction rejected:"))
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun checkApprovalStepRoutesThroughUnifiedSchedulerAndSkipsUnaryFallbackWhenCircuitIsOpen() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "host-cmd-circuit-guard"
            val cid = "cas-cmd-circuit-guard"
            val counterMutex = Mutex()
            var streamAttempts = 0
            var unaryAttempts = 0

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
                            counterMutex.withLock { streamAttempts += 1 }
                        }
                        respond("Gateway Timeout", HttpStatusCode.GatewayTimeout)
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val method = (arr[1] as JsonPrimitive).content.substringAfterLast('/')
                        when (method) {
                            "GetCascadeTrajectorySteps" -> {
                                counterMutex.withLock { unaryAttempts += 1 }
                                respond("Gateway Timeout", HttpStatusCode.GatewayTimeout)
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
                coordinator.conversationSyncStore.upsertSummary(
                    CascadeSummary(
                        cascadeId = cid,
                        title = "Circuit Guard Test",
                        status = CortexStepStatus.WAITING,
                        workspaceUri = "file:///Users/dev/demo-repo",
                        stepCount = 12,
                        originInstanceUuid = hostUuid,
                        originHostName = "Demo-Mac",
                    ),
                )
                val execBefore = coordinator.taskScheduler.diagnosticsSnapshot().totalExecuted
                coordinator.isCircuitOpenOverrideForTesting = { it == hostUuid }

                val err = runCatching {
                    coordinator.checkApprovalStep(
                        cascadeId = cid,
                        sourceCascadeId = cid,
                        index = 10,
                        origin = hostUuid,
                        isCloud = false,
                    )
                }.exceptionOrNull()

                assertIs<AntigravityRpcError.HttpError>(err)
                assertEquals(1, counterMutex.withLock { streamAttempts })
                assertEquals(
                    0,
                    counterMutex.withLock { unaryAttempts },
                    "Open host circuit must skip unary fallback to prevent retry storms on weak/dead hosts",
                )
                val execAfter = coordinator.taskScheduler.diagnosticsSnapshot().totalExecuted
                assertTrue(
                    execAfter > execBefore,
                    "Bounded StreamAgentStateUpdates page must execute through UnifiedTaskNetworkScheduler",
                )
            } finally {
                coordinator.isCircuitOpenOverrideForTesting = null
                coordinator.close()
            }
        }
    }

    @Test
    fun rejectDecisionAndAskQuestionSkipPreflightAndDispatchImmediately() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "host-reject-qa-fast"
            val cid = "cas-reject-qa-fast"
            val counterMutex = Mutex()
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
                            counterMutex.withLock { preflightReadCount += 1 }
                            respond("Gateway Timeout", HttpStatusCode.GatewayTimeout)
                        } else {
                            respond("", HttpStatusCode.NotFound)
                        }
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val method = (arr[1] as JsonPrimitive).content.substringAfterLast('/')
                        when (method) {
                            "HandleCascadeUserInteraction" -> {
                                counterMutex.withLock { interactionCount += 1 }
                                respond(
                                    content = proxyOk("{}"),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            "GetCascadeTrajectorySteps" -> {
                                counterMutex.withLock { preflightReadCount += 1 }
                                respond("Gateway Timeout", HttpStatusCode.GatewayTimeout)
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
                coordinator.conversationSyncStore.upsertSummary(
                    CascadeSummary(
                        cascadeId = cid,
                        title = "Reject & AskQuestion Session",
                        status = CortexStepStatus.WAITING,
                        workspaceUri = "file:///Users/dev/demo-repo",
                        stepCount = 20,
                        originInstanceUuid = hostUuid,
                        originHostName = "Demo-Mac",
                    ),
                )
                val unverifiedCmdStep = CascadeStep(
                    cascadeId = cid,
                    stepIndex = 18,
                    type = CortexStepType.RUN_COMMAND,
                    status = CortexStepStatus.WAITING,
                    runCommand = RunCommandPayload(commandId = "cmd-18", commandLine = "rm -rf /tmp/demo", cwd = "/Users/dev/demo-repo"),
                    requestedInteraction = RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                        runCommand = RunCommandInteractionSpec(proposedCommandLine = "rm -rf /tmp/demo", cwd = "/Users/dev/demo-repo"),
                    ),
                )
                coordinator.resolveWaitingInteraction(
                    cascadeId = cid,
                    stepIndex = 18,
                    decision = InteractionDecision.Reject,
                    stepOverride = unverifiedCmdStep,
                    instanceUuidOverride = hostUuid,
                )

                val unverifiedQuestionStep = CascadeStep(
                    cascadeId = cid,
                    stepIndex = 19,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.WAITING,
                    requestedInteraction = RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.ASK_QUESTION,
                        askQuestion = dev.antigravity.shared.model.AskQuestionInteractionSpec(
                            question = "Proceed?",
                            options = listOf("Yes", "No"),
                        ),
                        rawMemberKey = "askQuestion",
                    ),
                )
                coordinator.resolveWaitingInteraction(
                    cascadeId = cid,
                    stepIndex = 19,
                    decision = InteractionDecision.AnswerQuestion(selectedOptions = listOf("Yes")),
                    stepOverride = unverifiedQuestionStep,
                    instanceUuidOverride = hostUuid,
                )

                assertEquals(
                    0,
                    counterMutex.withLock { preflightReadCount },
                    "Denials and ASK_QUESTION answers must never run pre-flight reads",
                )
                assertEquals(2, counterMutex.withLock { interactionCount })
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun weakNetworkDirectDispatchesRunCommandAndNonCommandApprovalsWithoutPreflightTimeout() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "host-weak-direct-approve"
            val cid = "cas-weak-direct-approve"
            val counterMutex = Mutex()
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
                            counterMutex.withLock { preflightReadCount += 1 }
                            respond("Gateway Timeout", HttpStatusCode.GatewayTimeout)
                        } else {
                            respond("", HttpStatusCode.NotFound)
                        }
                    }
                    path.endsWith("/ProxyCommand") -> {
                        val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                        val method = (arr[1] as JsonPrimitive).content.substringAfterLast('/')
                        when (method) {
                            "HandleCascadeUserInteraction" -> {
                                counterMutex.withLock { interactionCount += 1 }
                                respond(
                                    content = proxyOk("{}"),
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                                )
                            }
                            "GetCascadeTrajectorySteps" -> {
                                counterMutex.withLock { preflightReadCount += 1 }
                                respond("Gateway Timeout", HttpStatusCode.GatewayTimeout)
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
                // Simulate 2 recent step/desktop timeouts on this host so weak-link detection activates.
                val client = coordinator.connectionStore.activeClient()!!
                client.networkQualityTracker.recordRequestOutcome(timedOut = true, targetId = hostUuid)
                client.networkQualityTracker.recordRequestOutcome(timedOut = true, targetId = hostUuid)
                assertTrue(client.isWeakNetworkLink(hostUuid))

                coordinator.conversationSyncStore.upsertSummary(
                    CascadeSummary(
                        cascadeId = cid,
                        title = "Weak Link Multi-Type Approval",
                        status = CortexStepStatus.WAITING,
                        workspaceUri = "file:///Users/dev/demo-repo",
                        stepCount = 4034,
                        originInstanceUuid = hostUuid,
                        originHostName = "Demo-Mac",
                    ),
                )

                val cmdStep = CascadeStep(
                    cascadeId = cid,
                    stepIndex = 4033,
                    type = CortexStepType.RUN_COMMAND,
                    status = CortexStepStatus.WAITING,
                    runCommand = RunCommandPayload(commandId = "cmd-4033", commandLine = "make test", cwd = "/Users/dev/demo-repo"),
                    requestedInteraction = RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                        runCommand = RunCommandInteractionSpec(proposedCommandLine = "make test", cwd = "/Users/dev/demo-repo"),
                    ),
                )
                coordinator.resolveWaitingInteraction(
                    cascadeId = cid,
                    stepIndex = 4033,
                    decision = InteractionDecision.AllowOnce,
                    stepOverride = cmdStep,
                    instanceUuidOverride = hostUuid,
                )

                val permStep = CascadeStep(
                    cascadeId = cid,
                    stepIndex = 4034,
                    type = CortexStepType.MCP_TOOL_CALL,
                    status = CortexStepStatus.WAITING,
                    requestedInteraction = RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.PERMISSION,
                        permission = dev.antigravity.shared.model.PermissionInteractionSpec(
                            action = "run_tool",
                            target = "demo-tool",
                        ),
                        rawMemberKey = "permission",
                    ),
                )
                coordinator.resolveWaitingInteraction(
                    cascadeId = cid,
                    stepIndex = 4034,
                    decision = InteractionDecision.AllowOnce,
                    stepOverride = permStep,
                    instanceUuidOverride = hostUuid,
                )

                assertEquals(
                    0,
                    counterMutex.withLock { preflightReadCount },
                    "On degraded/weak links, approvals with full metadata must dispatch HandleCascadeUserInteraction directly",
                )
                assertEquals(2, counterMutex.withLock { interactionCount })
            } finally {
                coordinator.close()
            }
        }
    }
}
