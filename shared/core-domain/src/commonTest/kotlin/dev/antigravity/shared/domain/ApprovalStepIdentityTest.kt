package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.LiveProgressSnapshot
import dev.antigravity.shared.model.McpToolCallPayload
import dev.antigravity.shared.model.PermissionInteractionSpec
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.RunCommandInteractionSpec
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.ConnectEnvelope
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import io.ktor.util.encodeBase64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

/** A decision that names a step may only ever act on that step. */
class ApprovalStepIdentityTest {

    @Test
    fun decisionForAnotherStepIsRefusedAndNothingIsSent() = runTest {
        withConnectedCoordinator { coordinator, writes ->
            seedWaitingSteps(coordinator, waitingStep(stepIndex = 3))

            listOf(InteractionDecision.AllowOnce, InteractionDecision.Reject).forEach { decision ->
                assertFailsWith<AntigravityRpcError.InteractionRejected> {
                    coordinator.resolveWaitingInteraction(CASCADE_ID, stepIndex = 4, decision = decision)
                }
            }

            assertEquals(0, writes.value, "Step 4 was named, so waiting step 3 must stay untouched")
        }
    }

    @Test
    fun decisionForAnotherStepNeverReachesAWaitingSubagent() = runTest {
        withConnectedCoordinator { coordinator, writes ->
            seedWaitingSteps(coordinator, waitingStep(stepIndex = 3, sourceCascadeId = "subagent-1"))

            assertFailsWith<AntigravityRpcError.InteractionRejected> {
                coordinator.resolveWaitingInteraction(CASCADE_ID, stepIndex = 4, decision = InteractionDecision.Reject)
            }

            assertEquals(0, writes.value)
        }
    }

    @Test
    fun decisionForTheWaitingStepIsSent() = runTest {
        withConnectedCoordinator { coordinator, writes ->
            seedWaitingSteps(coordinator, waitingStep(stepIndex = 3))

            val payload = coordinator.resolveWaitingInteraction(
                cascadeId = CASCADE_ID,
                stepIndex = 3,
                decision = InteractionDecision.Reject,
            )

            assertEquals(3, payload.stepIndex)
            assertEquals(1, writes.value)
        }
    }

    @Test
    fun decisionIsRefusedWhenMainAgentAndSubagentWaitAtTheSameNumber() = runTest {
        withConnectedCoordinator { coordinator, writes ->
            seedWaitingSteps(
                coordinator,
                waitingStep(stepIndex = 5),
                waitingStep(stepIndex = 5, sourceCascadeId = "subagent-1"),
            )

            assertFailsWith<AntigravityRpcError.InteractionRejected> {
                coordinator.resolveWaitingInteraction(CASCADE_ID, stepIndex = 5, decision = InteractionDecision.AllowOnce)
            }

            assertEquals(0, writes.value, "The number alone cannot tell the two requests apart")
        }
    }

    @Test
    fun allowIsSentPromptlyWhenTheConfirmationReadHangs() = runTest {
        withConnectedCoordinator(stepReadDelayMs = 20_000L) { coordinator, writes ->
            val step = waitingStep(stepIndex = 3)
            seedWaitingSteps(coordinator, step)

            val elapsed = measureTime {
                coordinator.resolveWaitingInteraction(
                    cascadeId = CASCADE_ID,
                    stepIndex = 3,
                    decision = InteractionDecision.AllowOnce,
                    stepOverride = step,
                )
            }

            assertEquals(1, writes.value)
            assertTrue(elapsed < 5.seconds, "A hanging read must not hold the decision back (took $elapsed)")
        }
    }

    @Test
    fun homeDecisionForAnotherStepIsNotApplied() = runTest {
        withConnectedCoordinator { coordinator, writes ->
            seedWaitingSteps(coordinator, waitingStep(stepIndex = 3))

            assertFalse(coordinator.resolveHomeApproval(CASCADE_ID, allow = true, preferredStepIndex = 4))

            assertEquals(0, writes.value)
        }
    }

    @Test
    fun homeDecisionIsRefusedWhenMainAgentAndSubagentWaitAtTheSameNumber() = runTest {
        withConnectedCoordinator { coordinator, writes ->
            seedWaitingSteps(
                coordinator,
                waitingStep(stepIndex = 5),
                waitingStep(stepIndex = 5, sourceCascadeId = "subagent-1"),
            )

            assertFailsWith<AntigravityRpcError.InteractionRejected> {
                coordinator.resolveHomeApproval(CASCADE_ID, allow = true, preferredStepIndex = 5)
            }

            assertEquals(0, writes.value)
        }
    }

    @Test
    fun shownRequestIsTheOnlyOneDecided() = runTest {
        withConnectedCoordinator { coordinator, writes ->
            val main = waitingStep(stepIndex = 5)
            val subagent = waitingStep(stepIndex = 5, sourceCascadeId = "subagent-1")
            seedWaitingSteps(coordinator, main, subagent)

            val payload = coordinator.resolveShownApproval(
                cascadeId = CASCADE_ID,
                requestId = ApprovalRequestReference.of(subagent).encoded,
                decision = InteractionDecision.Reject,
            )

            assertEquals("subagent-1", payload.cascadeId)
            assertEquals(1, writes.value)
        }
    }

    @Test
    fun shownRequestIsRefusedWhenAnotherCommandNowWaitsAtItsStep() = runTest {
        withConnectedCoordinator { coordinator, writes ->
            val shown = ApprovalRequestReference.of(waitingStep(stepIndex = 3)).encoded
            seedWaitingSteps(coordinator, waitingStep(stepIndex = 3, command = "make clean"))

            listOf(shown, "", null, "$CASCADE_ID||3|short").forEach { requestId ->
                listOf(InteractionDecision.AllowOnce, InteractionDecision.Reject).forEach { decision ->
                    assertFailsWith<AntigravityRpcError> {
                        coordinator.resolveShownApproval(CASCADE_ID, requestId, decision)
                    }
                }
            }

            assertEquals(0, writes.value)
        }
    }

    /** A rewind reuses step numbers, so reading the number again says nothing about the request shown before. */
    @Test
    fun aRecentReadOfAnotherRequestDoesNotConfirmTheShownOne() = runTest {
        listOf(
            permissionStep("read") to permissionStep("delete"),
            waitingStep(stepIndex = 3) to waitingStep(stepIndex = 3, command = "make clean"),
        ).forEach { (shown, waitingNow) ->
            withConnectedCoordinator { coordinator, writes ->
                seedShownAndRead(coordinator, shown = shown, readFromHost = listOf(shown, waitingNow))

                assertFailsWith<AntigravityRpcError> { coordinator.allowShown(shown) }

                assertEquals(0, writes.value)
            }
        }
    }

    @Test
    fun aSlowFailedReadDoesNotLetTheShownCommandThroughOnceAnotherOneWaits() = runTest {
        withConnectedCoordinator(stepReadDelayMs = 4_000L) { coordinator, writes ->
            val shown = waitingStep(stepIndex = 3)
            val waitingNow = waitingStep(stepIndex = 3, command = "make clean")
            seedShownAndRead(coordinator, shown = shown, readFromHost = listOf(shown, waitingNow))

            assertFailsWith<AntigravityRpcError.InteractionRejected> { coordinator.allow(shown) }

            assertEquals(0, writes.value)
        }
    }

    @Test
    fun aStaleCopyOfTheShownRequestDecidesNothingOnceTheListNamesAnotherOne() = runTest {
        listOf(null, "subagent-1").forEach { asker ->
            val shown = waitingStep(stepIndex = 3, sourceCascadeId = asker)
            val waitingNow = waitingStep(stepIndex = 3, sourceCascadeId = asker, command = "make clean")
            withConnectedCoordinator(liveStep = waitingNow) { coordinator, writes ->
                seedStaleCopy(coordinator, stale = shown, listed = waitingNow)

                listOf(InteractionDecision.AllowOnce, InteractionDecision.Reject).forEach { decision ->
                    assertFailsWith<AntigravityRpcError.InteractionRejected> {
                        coordinator.resolveShownApproval(CASCADE_ID, ApprovalRequestReference.of(shown).encoded, decision)
                    }
                }

                assertEquals(0, writes.value, "asked by ${asker ?: "the main agent"}")
            }
        }
    }

    @Test
    fun theShownRequestIsDecidedWhenTheHostStillAsksForItDespiteAStaleCopyOfAnother() = runTest {
        listOf(null, "subagent-1").forEach { asker ->
            val shown = waitingStep(stepIndex = 3, sourceCascadeId = asker)
            val stale = waitingStep(stepIndex = 3, sourceCascadeId = asker, command = "make clean")
            withConnectedCoordinator(liveStep = shown) { coordinator, writes ->
                seedStaleCopy(coordinator, stale = stale, listed = shown)

                val payload = coordinator.allowShown(shown)

                assertEquals(asker ?: CASCADE_ID, payload.cascadeId)
                assertEquals(1, writes.value)
            }
        }
    }

    @Test
    fun aCopyFromBeforeTheStepWaitedDoesNotHoldAllowBack() = runTest {
        withConnectedCoordinator(stepReadDelayMs = 20_000L) { coordinator, writes ->
            val shown = waitingStep(stepIndex = 3)
            seedStaleCopy(coordinator, stale = shown.copy(status = CortexStepStatus.IN_PROGRESS), listed = shown)

            val elapsed = measureTime { coordinator.allowShown(shown) }

            assertEquals(1, writes.value)
            assertTrue(elapsed < 5.seconds, "A step that was still running says nothing about the request (took $elapsed)")
        }
    }

    @Test
    fun aFolderTheListLeftOutDoesNotRefuseTheCommand() = runTest {
        val shown = waitingStep(stepIndex = 3, cwd = "/workspace")
        withConnectedCoordinator(liveStep = waitingStep(stepIndex = 3, cwd = "/demo")) { coordinator, writes ->
            coordinator.conversationSyncStore.updateSummaries { listOf(summary(stepCount = 6, waiting = listOf(shown))) }

            coordinator.allowShown(shown)

            assertEquals(1, writes.value)
        }
    }

    @Test
    fun aRecentReadOfTheShownRequestNeedsNoFurtherCheck() = runTest {
        listOf(permissionStep("read"), waitingStep(stepIndex = 3)).forEach { shown ->
            withConnectedCoordinator { coordinator, writes ->
                seedShownAndRead(coordinator, shown = shown, readFromHost = listOf(shown))

                coordinator.allowShown(shown)

                assertEquals(1, writes.value)
            }
        }
    }

    private suspend fun AntigravityCoreCoordinator.allowShown(shown: CascadeStep) =
        resolveShownApproval(CASCADE_ID, ApprovalRequestReference.of(shown).encoded, InteractionDecision.AllowOnce)

    /** The iOS app finds the shown request itself and hands the step over. */
    private suspend fun AntigravityCoreCoordinator.allow(shown: CascadeStep) =
        resolveWaitingInteraction(CASCADE_ID, shown.stepIndex, InteractionDecision.AllowOnce, stepOverride = shown)

    /** The open chat still holds [stale] while the newer conversation list names [listed]. */
    private fun seedStaleCopy(coordinator: AntigravityCoreCoordinator, stale: CascadeStep, listed: CascadeStep) {
        coordinator.conversationSyncStore.updateSummaries { listOf(summary(stepCount = 6, waiting = listOf(listed))) }
        if (stale.isSubagentWaitingStep) {
            coordinator.chatStore.applySubagentWaitingSteps(CASCADE_ID, listOf(stale))
        } else {
            coordinator.chatStore.applyLiveSteps(CASCADE_ID, listOf(stale))
        }
    }

    /** The conversation list still names [shown] while the host was just read, newest answer last. */
    private fun seedShownAndRead(
        coordinator: AntigravityCoreCoordinator,
        shown: CascadeStep,
        readFromHost: List<CascadeStep>,
    ) {
        coordinator.conversationSyncStore.updateSummaries { listOf(summary(stepCount = 6, waiting = listOf(shown))) }
        readFromHost.forEach { step ->
            coordinator.chatStore.applyLiveSteps(CASCADE_ID, listOf(step))
            coordinator.approvalSyncCoordinator.onStepPageReceived(
                hostId = HOST_ID,
                cascadeId = CASCADE_ID,
                steps = listOf(step),
                coveredStartIndex = step.stepIndex,
                coveredEndExclusive = step.stepIndex + 1,
                totalStepCount = 6,
                generation = 0L,
                source = ApprovalDiscoverySource.BOUNDED_CATCHUP,
            )
        }
    }

    @Test
    fun requestReferenceSurvivesEncodingAndTellsRequestsApart() {
        val main = waitingStep(stepIndex = 5)
        val subagent = waitingStep(stepIndex = 5, sourceCascadeId = "subagent-1")
        val shown = assertNotNull(ApprovalRequestReference.decode(ApprovalRequestReference.of(subagent).encoded))

        assertTrue(shown.matches(subagent))
        assertFalse(shown.matches(main))
        assertFalse(shown.matches(subagent.copy(status = CortexStepStatus.DONE)))
        assertFalse(shown.matches(waitingStep(stepIndex = 5, sourceCascadeId = "subagent-1", command = "make clean")))
        assertNull(ApprovalRequestReference.decode("not a reference"))
    }

    @Test
    fun requestReferenceCoversWhatThePreviewLeavesOut() {
        val command = waitingStep(stepIndex = 5)
        assertTellsApart(command, waitingStep(stepIndex = 5, cwd = "/production"))
        assertTellsApart(mcpStep("""{"table":"drafts"}"""), mcpStep("""{"table":"orders"}"""))
        assertTellsApart(permissionStep("read_file"), permissionStep("write_file"))
    }

    @Test
    fun aDetailTheHostLeftOutDoesNotMakeItAnotherRequest() {
        val full = waitingStep(stepIndex = 5)
        listOf("", "~", "/workspace").forEach { unknown ->
            val partial = waitingStep(stepIndex = 5, cwd = unknown)
            assertTrue(ApprovalRequestReference.of(partial).matches(full))
            assertTrue(ApprovalRequestReference.of(full).matches(partial))
        }
    }

    /** The iOS app hands over steps without the shown text, which must not block its approvals. */
    @Test
    fun aStepWithoutItsShownTextIsNotAnotherRequest() {
        val kinds = listOf(
            RequestedInteraction.MemberKind.SEND_COMMAND_INPUT,
            RequestedInteraction.MemberKind.READ_URL_CONTENT,
            RequestedInteraction.MemberKind.APPROVAL_INTERACTION,
        )
        kinds.forEach { kind ->
            val live = CascadeStep(
                cascadeId = CASCADE_ID,
                stepIndex = 5,
                type = CortexStepType.GENERIC,
                status = CortexStepStatus.WAITING,
                requestedInteraction = RequestedInteraction(kind = kind, rawSummary = "Type yes to continue"),
            )
            val handedOver = live.copy(requestedInteraction = RequestedInteraction(kind = kind))
            assertFalse(ApprovalRequestReference.isAnotherRequest(expected = handedOver, live = live), "$kind")
        }
        assertFalse(ApprovalRequestReference.isAnotherRequest(mcpStep("{}"), mcpStep("""{"table":"orders"}""")))
    }

    @Test
    fun aDifferentActionIsAnotherRequest() {
        val command = waitingStep(stepIndex = 5)
        listOf(
            waitingStep(stepIndex = 5, command = "make clean"),
            waitingStep(stepIndex = 5, cwd = "/production"),
            permissionStep("write_file"),
            mcpStep("{}"),
        ).forEach { live ->
            assertTrue(ApprovalRequestReference.isAnotherRequest(expected = command, live = live), "$live")
        }
    }

    @Test
    fun onlyAMessageThatWaitsForAGoAheadCountsAsAReview() {
        val review = CascadeStep(
            cascadeId = CASCADE_ID,
            stepIndex = 5,
            type = CortexStepType.NOTIFY_USER,
            status = CortexStepStatus.WAITING,
        )
        assertTrue(review.asksOnlyForReview)

        val url = RequestedInteraction(kind = RequestedInteraction.MemberKind.EXECUTE_URL)
        val unknown = RequestedInteraction(
            kind = RequestedInteraction.MemberKind.APPROVAL_INTERACTION,
            rawMemberKey = "deployInteraction",
        )
        listOf(
            waitingStep(stepIndex = 5),
            mcpStep("{}"),
            permissionStep("write_file"),
            review.copy(type = CortexStepType.GENERIC),
            review.copy(requestedInteraction = url),
            review.copy(requestedInteraction = unknown),
            review.copy(status = CortexStepStatus.DONE),
        ).forEach { assertFalse(it.asksOnlyForReview, "$it") }
    }

    private fun assertTellsApart(shown: CascadeStep, other: CascadeStep) {
        val reference = assertNotNull(ApprovalRequestReference.decode(ApprovalRequestReference.of(shown).encoded))
        assertTrue(reference.matches(shown))
        assertFalse(reference.matches(other))
    }

    private fun mcpStep(arguments: String) = CascadeStep(
        cascadeId = CASCADE_ID,
        stepIndex = 5,
        type = CortexStepType.MCP_TOOL_CALL,
        status = CortexStepStatus.WAITING,
        mcpToolCall = McpToolCallPayload(serverName = "demo-db", toolName = "drop_table", argumentsPreview = arguments),
    )

    private fun permissionStep(action: String) = CascadeStep(
        cascadeId = CASCADE_ID,
        stepIndex = 5,
        type = CortexStepType.CODE_ACTION,
        status = CortexStepStatus.WAITING,
        requestedInteraction = RequestedInteraction(
            kind = RequestedInteraction.MemberKind.PERMISSION,
            permission = PermissionInteractionSpec(action = action, target = "/demo/config", reason = "Update the config"),
        ),
    )

    @Test
    fun liveProgressNamesTheWaitingRequestInsteadOfTheProgressCount() = runTest {
        val waiting = waitingStep(stepIndex = 3)
        val snapshot = liveProgressFor(waiting)

        assertEquals(9, snapshot.currentStepIndex)
        assertEquals(ApprovalRequestReference.of(waiting).encoded, snapshot.pendingApprovalRequestId)
    }

    @Test
    fun liveProgressNamesNoRequestWhenTheWaitingStepIsUnknown() = runTest {
        assertNull(liveProgressFor().pendingApprovalRequestId)
    }

    @Test
    fun liveProgressTextAndItsDenyAreAboutTheSameRequest() = runTest {
        val subagent = waitingStep(stepIndex = 5, sourceCascadeId = "subagent-1", command = "make subagent")
        val snapshot = liveProgressFor(subagent, pendingTitle = "make main")

        assertTrue(snapshot.pendingApprovalCommand.orEmpty().contains("make subagent"), snapshot.pendingApprovalCommand)
        assertEquals(ApprovalRequestReference.of(subagent).encoded, snapshot.pendingApprovalRequestId)
    }

    private suspend fun liveProgressFor(vararg steps: CascadeStep, pendingTitle: String? = null): LiveProgressSnapshot {
        val coordinator = AntigravityCoreCoordinator(autoPreloadConversations = false, enableForegroundHeartbeatLoop = false)
        try {
            seedWaitingSteps(coordinator, *steps, stepCount = 9, pendingTitle = pendingTitle)
            return assertNotNull(coordinator.liveProgressSnapshot())
        } finally {
            coordinator.close()
        }
    }

    private fun waitingStep(
        stepIndex: Int,
        sourceCascadeId: String? = null,
        command: String = "make step-$stepIndex",
        cwd: String = "/demo",
    ) = CascadeStep(
        cascadeId = CASCADE_ID,
        stepIndex = stepIndex,
        type = CortexStepType.RUN_COMMAND,
        status = CortexStepStatus.WAITING,
        runCommand = RunCommandPayload(commandId = "cmd-$stepIndex", commandLine = command, cwd = cwd),
        requestedInteraction = RequestedInteraction(
            kind = RequestedInteraction.MemberKind.RUN_COMMAND,
            runCommand = RunCommandInteractionSpec(proposedCommandLine = command, cwd = cwd),
        ),
        sourceCascadeId = sourceCascadeId,
        sourceTrajectoryId = sourceCascadeId?.let { "$it-trajectory" },
        sourceStepIndex = sourceCascadeId?.let { stepIndex },
    )

    private fun summary(
        stepCount: Int,
        waiting: List<CascadeStep> = emptyList(),
        pendingTitle: String? = null,
    ) = CascadeSummary(
        cascadeId = CASCADE_ID,
        title = "Demo approval",
        status = CortexStepStatus.WAITING,
        workspaceUri = "file:///demo",
        stepCount = stepCount,
        currentStepIndex = stepCount,
        pendingInteractionTitle = pendingTitle,
        pendingWaitingSteps = waiting,
        originInstanceUuid = HOST_ID,
        originHostName = "Demo-Mac",
    )

    private fun seedWaitingSteps(
        coordinator: AntigravityCoreCoordinator,
        vararg steps: CascadeStep,
        stepCount: Int = 6,
        pendingTitle: String? = null,
    ) {
        coordinator.conversationSyncStore.updateSummaries { listOf(summary(stepCount, steps.toList(), pendingTitle)) }
        coordinator.chatStore.applyLiveSteps(CASCADE_ID, steps.filterNot { it.isSubagentWaitingStep })
    }

    private suspend fun withConnectedCoordinator(
        stepReadDelayMs: Long = 0L,
        liveStep: CascadeStep? = null,
        block: suspend (AntigravityCoreCoordinator, MutableStateFlow<Int>) -> Unit,
    ) = withContext(Dispatchers.Default) {
        val writes = MutableStateFlow(0)
        val coordinator = coordinatorCountingWrites(writes, stepReadDelayMs, liveStep)
        try {
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$HOST_ID",
                sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
                relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
                strictTargetMatch = false,
            )
            block(coordinator, writes)
        } finally {
            coordinator.close()
        }
    }

    private fun coordinatorCountingWrites(
        writes: MutableStateFlow<Int>,
        stepReadDelayMs: Long,
        liveStep: CascadeStep?,
    ): AntigravityCoreCoordinator {
        val jspb = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            val body = (request.body as? ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
            when {
                path.endsWith("/ListInstances") -> respond(
                    """[[["$HOST_ID",["Demo-Mac","2.35.0",true],1,[1740000000,0]]],5]""",
                    HttpStatusCode.OK,
                    jspb,
                )
                liveStep != null && path.endsWith("/StreamProxyCommand") && body.contains("StreamAgentStateUpdates") ->
                    respond(liveStepFrame(liveStep), HttpStatusCode.OK, jspb)
                path.endsWith("/ProxyCommand") -> {
                    val method = ((Json.parseToJsonElement(body) as JsonArray)[1] as JsonPrimitive).content.substringAfterLast('/')
                    if (method == "HandleCascadeUserInteraction") writes.update { it + 1 }
                    if (method == "GetCascadeTrajectorySteps") {
                        delay(stepReadDelayMs)
                        respond("Gateway Timeout", HttpStatusCode.GatewayTimeout)
                    } else {
                        val payload = """{"workspaceInfos":[],"trajectorySummaries":{}}""".encodeToByteArray().encodeBase64()
                        respond("""["$payload",[["content-type","application/json"]]]""", HttpStatusCode.OK, jspb)
                    }
                }
                else -> {
                    delay(stepReadDelayMs)
                    respond("", HttpStatusCode.NotFound)
                }
            }
        }
        return AntigravityCoreCoordinator(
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
    }

    /** The host's answer to a read of one waiting command. */
    private fun liveStepFrame(step: CascadeStep): String {
        val command = step.runCommand?.commandLine
        val cwd = step.runCommand?.cwd
        val json = """{"type":"CORTEX_STEP_TYPE_RUN_COMMAND","status":"CORTEX_STEP_STATUS_WAITING",""" +
            """"runCommand":{"commandLine":"$command","cwd":"$cwd"},""" +
            """"requestedInteraction":{"runCommand":{"confirm":false,"proposedCommandLine":"$command","cwd":"$cwd"}}}"""
        val update = """{"cascadeId":"${step.sourceCascadeId ?: CASCADE_ID}","mainTrajectoryUpdate":{"stepsUpdate":""" +
            """{"indices":[${step.stepIndex}],"steps":[$json],"totalLength":6}}}"""
        val frame = ConnectEnvelope.encode(update.encodeToByteArray()).encodeBase64()
        return """[["$frame",[["content-type","application/connect+json"]]]]"""
    }

    private companion object {
        const val CASCADE_ID = "cascade-step-identity"
        const val HOST_ID = "host-step-identity"
    }
}
