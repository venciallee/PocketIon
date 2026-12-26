package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.RunCommandInteractionSpec
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.ConnectEnvelope
import dev.antigravity.shared.protocol.HostBusinessSyncState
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import okio.ByteString
import okio.ByteString.Companion.toByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** A relay blip while an approval is sent: one write, "reconnecting", then an automatic read-only check. */
class ApprovalRecheckAfterReconnectTest {

    private val hostUuid = "host-relay-blip"
    private val cid = "cas-relay-blip"
    private val index = 4
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
    private val tunnelDown =
        """[,[9,"tunnel not found",[["type.googleapis.com/google.rpc.ErrorInfo",["TUNNEL_UNAVAILABLE","cloudcode-pa.googleapis.com"]]]]]"""

    private inner class FakeRelay {
        val isTunnelUp = MutableStateFlow(true)
        val writes = MutableStateFlow(0)
        val checks = MutableStateFlow(0)
        val isListedOnline = MutableStateFlow(true)

        /** Holds the first check open until it completes. That check then fails. */
        var firstCheck: CompletableDeferred<Unit>? = null

        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            val body = (request.body as? ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
            fun method() = ((json.parseToJsonElement(body) as JsonArray)[1] as JsonPrimitive).content.substringAfterLast('/')
            when {
                path.endsWith("/ListInstances") -> respond(
                    """[[["$hostUuid",["Demo-Mac","2.35.0",true],${if (isListedOnline.value) 1 else 2},[1740000000,0]]],5]""", HttpStatusCode.OK, jsonHeaders,
                )
                path.endsWith("/ProxyCommand") && method() == "HandleCascadeUserInteraction" -> {
                    writes.update { it + 1 }
                    // The relay drops the tunnel before the answer arrives.
                    isTunnelUp.value = false
                    respond(tunnelDown, HttpStatusCode.BadRequest, jsonHeaders)
                }
                !isTunnelUp.value -> respond(tunnelDown, HttpStatusCode.BadRequest, jsonHeaders)
                path.endsWith("/StreamProxyCommand") && method() == "StreamAgentStateUpdates" -> {
                    val hold = firstCheck
                    if (writes.value > 0 && checks.updateAndGet { it + 1 } == 1 && hold != null) {
                        hold.await()
                        return@MockEngine respond("", HttpStatusCode.GatewayTimeout)
                    }
                    respond(step(if (writes.value > 0) "DONE" else "WAITING"), HttpStatusCode.OK, jsonHeaders)
                }
                path.endsWith("/ProxyCommand") -> respond(
                    """["${"""{"workspaceInfos":[],"trajectorySummaries":{}}""".encodeToByteArray().toByteString().base64()}",[["content-type","application/json"]]]""",
                    HttpStatusCode.OK, jsonHeaders,
                )
                else -> respond("", HttpStatusCode.NotFound)
            }
        }

        private fun step(status: String): String {
            val frame = ConnectEnvelope.encode(
                """{"cascadeId":"$cid","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[$index],"steps":[{"type":"CORTEX_STEP_TYPE_RUN_COMMAND","status":"CORTEX_STEP_STATUS_$status","runCommand":{"commandLine":"git status"}}],"totalLength":${index + 1}}}}"""
                    .encodeToByteArray(),
            )
            return """[["${ByteString.of(*frame).base64()}",[["content-type","application/connect+json"]]]]"""
        }
    }

    private fun coordinatorFor(relay: FakeRelay) = AntigravityCoreCoordinator(
        autoPreloadConversations = false,
        enableForegroundHeartbeatLoop = true,
        enablePostConnectHydration = false,
        clientFactory = { host, csrf, cookie, authUser, resolvedUuid, relayApiKey, tlsConfig ->
            AntigravityKmpRpcClient(
                host = host, csrfToken = csrf, sessionCookie = cookie, authUser = authUser, resolvedInstanceUuid = resolvedUuid,
                relayApiKey = relayApiKey, tlsConfig = tlsConfig, httpClientOverride = HttpClient(relay.engine),
            )
        },
    )

    private suspend fun AntigravityCoreCoordinator.connect() {
        connectCloudRelay(
            relayUrlString = "https://antigravity.google.com/r/$hostUuid",
            sessionCookie = "SAPISID=test_sapisid; SID=test_sid",
            relayApiKey = "AI" + "zaSyVALIDKEY0000000000000000000000000",
            strictTargetMatch = false,
            startSummaryStream = false,
        )
        connectionStore.selectHostScope(AgentsHostFilterScope.LocalHost(hostUuid, "Demo-Mac"))
    }

    /** Connects, shows one waiting command and allows it while the tunnel drops. */
    private suspend fun AntigravityCoreCoordinator.loseTheApprovalAnswer(stepCount: Int = index + 1) {
        connect()
        conversationSyncStore.upsertSummary(
            CascadeSummary(
                cascadeId = cid, title = "Waiting", workspaceUri = "file:///Users/dev/demo-repo", status = CortexStepStatus.WAITING,
                stepCount = stepCount, originInstanceUuid = hostUuid, originHostName = "Demo-Mac",
            ),
        )
        chatStore.applyLiveSteps(
            cid,
            listOf(
                CascadeStep(
                    cascadeId = cid, stepIndex = index, type = CortexStepType.RUN_COMMAND, status = CortexStepStatus.WAITING,
                    runCommand = RunCommandPayload(commandId = "cmd-1", commandLine = "git status", cwd = "/Users/dev/demo-repo"),
                    requestedInteraction = RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                        runCommand = RunCommandInteractionSpec(proposedCommandLine = "git status", cwd = "/Users/dev/demo-repo"),
                    ),
                ),
            ),
        )
        assertFailsWith<Throwable> { resolveWaitingInteraction(cascadeId = cid, stepIndex = index, decision = InteractionDecision.AllowOnce) }
        assertTrue(cid in pendingApprovalChecks.value)
    }

    private fun AntigravityCoreCoordinator.shownState() =
        connectionState.value.displaySyncState(connectionState.value.selectedHostScope, hostSyncHealthFlow.value)

    @Test
    fun droppedApprovalIsCheckedByItselfOnceTheHostIsBackAndNeverSentAgain() = runTest {
        withContext(Dispatchers.Default) {
            val relay = FakeRelay()
            val coordinator = coordinatorFor(relay)
            try {
                coordinator.loseTheApprovalAnswer()
                assertEquals(HostBusinessSyncState.RECONNECTING, coordinator.shownState())
                assertEquals(0, relay.checks.value)

                // Outlast the check that follows the submission (1.5 s plus jitter): it stops at a host that is still gone,
                // so only the recovery is left to settle the approval.
                delay(2_500L)
                assertEquals(HostBusinessSyncState.RECONNECTING, coordinator.shownState())
                assertEquals(0, relay.checks.value)
                relay.isTunnelUp.value = true
                withTimeout(20_000L) { coordinator.pendingApprovalChecks.first { cid !in it } }

                assertTrue(coordinator.shownState() !in setOf(HostBusinessSyncState.RECONNECTING, HostBusinessSyncState.UNAVAILABLE))
                assertEquals(1, relay.writes.value, "An unconfirmed approval must never be sent a second time")
                assertTrue(coordinator.approvalCheckProgress.value.isEmpty())
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun slowCheckThatFailsAfterTheHostIsBackDoesNotUseUpTheRecovery() = runTest {
        withContext(Dispatchers.Default) {
            val relay = FakeRelay()
            val coordinator = coordinatorFor(relay)
            try {
                // Far from the end of the conversation, so a failed read has no second way to get the step.
                coordinator.loseTheApprovalAnswer(stepCount = index + 40)
                val hold = CompletableDeferred<Unit>().also { relay.firstCheck = it }
                relay.isTunnelUp.value = true
                val slowCheck = async { runCatching { coordinator.checkPendingApproval(cid) } }
                withTimeout(10_000L) { relay.checks.first { it == 1 } }
                withTimeout(20_000L) { coordinator.hostSyncHealthFlow.first { it[hostUuid]?.reconnecting == false } }

                // Longer than all the attempts after a recovery take (0 s, 1.5 s and 4.5 s, plus jitter).
                delay(7_500L)
                hold.complete(Unit)
                slowCheck.await()

                withTimeout(20_000L) { coordinator.pendingApprovalChecks.first { cid !in it } }
                assertEquals(1, relay.writes.value)
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun hostThatOnlyTheListCallsOfflineIsShownAsReconnectingUntilItAnswers() = runTest {
        withContext(Dispatchers.Default) {
            val relay = FakeRelay()
            val coordinator = coordinatorFor(relay)
            try {
                coordinator.connect()
                relay.isListedOnline.value = false
                relay.isTunnelUp.value = false

                coordinator.connectionStore.probeHostReachabilityInternal(allowCrossHostFallback = false, deferOfflineTransition = true)
                assertEquals(HostBusinessSyncState.RECONNECTING, coordinator.shownState())

                relay.isListedOnline.value = true
                relay.isTunnelUp.value = true
                withTimeout(20_000L) { coordinator.hostSyncHealthFlow.first { it[hostUuid]?.reconnecting == false } }
                assertTrue(coordinator.shownState() !in setOf(HostBusinessSyncState.RECONNECTING, HostBusinessSyncState.UNAVAILABLE))
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun refreshPulledDuringTheDropShowsReconnectingInsteadOfOffline() = runTest {
        withContext(Dispatchers.Default) {
            val relay = FakeRelay()
            val coordinator = coordinatorFor(relay)
            try {
                coordinator.connect()
                relay.isListedOnline.value = false
                relay.isTunnelUp.value = false

                coordinator.refreshAvailableRelayHosts(verifyEndToEnd = true)
                assertEquals(HostBusinessSyncState.RECONNECTING, coordinator.shownState())

                relay.isListedOnline.value = true
                relay.isTunnelUp.value = true
                withTimeout(20_000L) { coordinator.hostSyncHealthFlow.first { it[hostUuid]?.reconnecting == false } }
                assertTrue(!coordinator.shownState().isConnectionLost)
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun checkAskedForWhileTheHostIsGoneSaysWhyItFailed() = runTest {
        withContext(Dispatchers.Default) {
            val relay = FakeRelay()
            val coordinator = coordinatorFor(relay)
            try {
                coordinator.loseTheApprovalAnswer()

                coordinator.requestApprovalCheck(cid)

                val progress = withTimeout(10_000L) { coordinator.approvalCheckProgress.first { it[cid]?.failure != null } }
                assertEquals(ApprovalCheckProgress(failure = ApprovalCheckFailure.HOST_UNREACHABLE), progress[cid])
                assertTrue(cid in coordinator.pendingApprovalChecks.value)
                assertEquals(1, relay.writes.value)
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun automaticCheckKeepsTheReasonOnScreenUpToDate() = runTest {
        withContext(Dispatchers.Default) {
            val relay = FakeRelay()
            val coordinator = coordinatorFor(relay)
            try {
                // Far from the end of the conversation, so a failed read has no second way to get the step.
                coordinator.loseTheApprovalAnswer(stepCount = index + 40)
                coordinator.requestApprovalCheck(cid)
                withTimeout(10_000L) { coordinator.approvalCheckProgress.first { it[cid]?.failure == ApprovalCheckFailure.HOST_UNREACHABLE } }

                // The host is back and the automatic check asks it, but the first answer is a timeout.
                val hold = CompletableDeferred<Unit>().also { relay.firstCheck = it }
                relay.isTunnelUp.value = true
                withTimeout(20_000L) { coordinator.approvalCheckProgress.first { it[cid]?.isChecking == true } }
                hold.complete(Unit)

                withTimeout(10_000L) { coordinator.approvalCheckProgress.first { it[cid] == ApprovalCheckProgress(failure = ApprovalCheckFailure.TIMED_OUT) } }
                withTimeout(20_000L) { coordinator.pendingApprovalChecks.first { cid !in it } }
                // The progress is cleared right after the pending check, on another thread than this test's.
                withTimeout(10_000L) { coordinator.approvalCheckProgress.first { it[cid]?.failure == null } }
            } finally {
                coordinator.close()
            }
        }
    }
}
