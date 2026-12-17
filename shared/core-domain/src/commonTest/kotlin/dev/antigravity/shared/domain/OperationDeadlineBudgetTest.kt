package dev.antigravity.shared.domain

import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.CloudRelayJspbCodec
import dev.antigravity.shared.protocol.OperationDeadlineBudget
import dev.antigravity.shared.protocol.OperationDeadlineKind
import dev.antigravity.shared.protocol.ProtobufStepCodec
import dev.antigravity.shared.protocol.ShrinkRetrySkipReason
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import io.ktor.util.encodeBase64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class OperationDeadlineBudgetTest {

    private companion object {
        const val CASCADE_ID = "cascade-deadline-budget-300"
        const val SERVER_STEP_COUNT = 300
        const val CACHED_TAIL_START = 250
        const val PAGE_SIZE = 80
        const val EXPECTED_PAGE_OFFSET = CACHED_TAIL_START - PAGE_SIZE
        const val VALID_KEY = "AI" + "zaSyDEADLINEBUDGET000000000000000000"
    }

    private fun varintField(fieldNumber: Int, value: Int): ByteArray =
        ProtobufStepCodec.encodeVarint(((fieldNumber shl 3) or 0).toULong()) +
            ProtobufStepCodec.encodeVarint(value.toULong())

    private fun lengthDelimited(fieldNumber: Int, payload: ByteArray): ByteArray =
        ProtobufStepCodec.encodeVarint(((fieldNumber shl 3) or 2).toULong()) +
            ProtobufStepCodec.encodeVarint(payload.size.toULong()) +
            payload

    private fun binarySteps(range: IntRange): ByteArray =
        range.fold(ByteArray(0)) { acc, index ->
            val step = if (index == 0) {
                varintField(1, 14) + varintField(4, 3) +
                    lengthDelimited(19, lengthDelimited(1, "Start task".encodeToByteArray()))
            } else {
                varintField(1, 15) + varintField(4, 3) +
                    lengthDelimited(20, lengthDelimited(1, "Wire Reply #$index".encodeToByteArray()))
            }
            acc + lengthDelimited(1, step)
        }

    private fun requestedOffset(bytes: ByteArray): Int {
        val cursor = intArrayOf(0)
        while (cursor[0] < bytes.size) {
            val tag = ProtobufStepCodec.readVarint(bytes, cursor)?.toInt() ?: break
            when (tag and 0x7) {
                0 -> {
                    val value = ProtobufStepCodec.readVarint(bytes, cursor) ?: break
                    if (tag ushr 3 == 2) return value.toInt()
                }
                2 -> {
                    val length = ProtobufStepCodec.readVarint(bytes, cursor)?.toInt() ?: break
                    cursor[0] += length
                }
                5 -> cursor[0] += 4
                1 -> cursor[0] += 8
                else -> break
            }
        }
        return 0
    }

    private fun TestScope.createVirtualClockCoordinator(
        handler: MockRequestHandler,
    ): AntigravityCoreCoordinator {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val engine = MockEngine(
            MockEngineConfig().apply {
                this.dispatcher = dispatcher
                addHandler(handler)
            },
        )
        val coordinatorScope = CoroutineScope(
            SupervisorJob() + dispatcher + CoroutineExceptionHandler { _, _ -> },
        )
        return AntigravityCoreCoordinator(
            projectionStorage = InMemoryProjectionStorage(),
            preferencesStore = InMemoryPreferencesStore(),
            secretStore = InMemorySecretStore(),
            scope = coordinatorScope,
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
                ).also { client ->
                    // Keep all virtual-clock test RPCs strictly on StandardTestDispatcher(testScheduler)
                    // without hopping to ReadRequestCoordinator's real Dispatchers.Default thread pool.
                    client.readRequestCoordinator.shutdownNow()
                    client.monotonicClockMs = { testScheduler.currentTime }
                }
            },
        ).also { coord ->
            coord.deadlineClockMs = { testScheduler.currentTime }
        }
    }

    private fun seedTailHydratedState(
        coordinator: AntigravityCoreCoordinator,
        hostUuid: String,
    ) {
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = emptyList(),
            summaries = listOf(
                CascadeSummary(
                    cascadeId = CASCADE_ID,
                    title = "Deadline Budget Chat",
                    projectSlug = "demo",
                    workspaceUri = "file:///Users/dev/demo",
                    status = CortexStepStatus.DONE,
                    stepCount = SERVER_STEP_COUNT,
                    updatedAtEpochMs = 1_750_000_000_000L,
                    hasResolvedTitle = true,
                    originInstanceUuid = hostUuid,
                    originHostName = "demo-mac-a",
                ),
            ),
        )
        coordinator.chatStore.seedCachedSteps(
            CASCADE_ID,
            (CACHED_TAIL_START until SERVER_STEP_COUNT).map { index ->
                CascadeStep(
                    cascadeId = CASCADE_ID,
                    stepIndex = index,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = PlannerResponsePayload(response = "Cached Tail #$index"),
                )
            },
        )
        coordinator.chatStore.setActiveCascade(CASCADE_ID)
    }

    @Test
    fun testPresetBudgetsMonotonicRemainingAndShrinkRetryGatingMatrix() {
        var nowMs = 10_000L
        val clock = { nowMs }

        val verifyBudget = OperationDeadlineBudget(OperationDeadlineKind.FOREGROUND_LIGHTWEIGHT_VERIFY, clockMs = clock)
        assertEquals(4_000L, verifyBudget.totalBudgetMs)
        assertEquals(14_000L, verifyBudget.deadlineAtMs)

        val reconnectBudget = OperationDeadlineBudget(OperationDeadlineKind.USER_MANUAL_RECONNECT, clockMs = clock)
        assertEquals(6_500L, reconnectBudget.totalBudgetMs)

        val waitHintBudget = OperationDeadlineBudget(OperationDeadlineKind.WAIT_LATEST_DATA_HINT, clockMs = clock)
        assertEquals(2_000L, waitHintBudget.uxHintAfterMs)
        assertFalse(waitHintBudget.shouldShowUxHint())
        nowMs += 2_000L
        assertTrue(waitHintBudget.shouldShowUxHint())
        val hintDisposition = waitHintBudget.evaluateOutcomeDisposition()
        assertTrue(hintDisposition.showUxHint)
        assertFalse(hintDisposition.budgetExhausted)
        assertFalse(hintDisposition.shouldMarkHostOffline, "UX soft hint must NEVER flip host offline")

        nowMs = 50_000L
        val pageBudget = OperationDeadlineBudget(OperationDeadlineKind.HISTORY_PAGE_LOAD, clockMs = clock)
        assertEquals(9_000L, pageBudget.totalBudgetMs)
        assertEquals(6_000L, pageBudget.singleStageCapMs)
        assertEquals(3_500L, pageBudget.uxHintAfterMs)
        assertEquals(6_000L, pageBudget.nextStageTimeoutMs())

        // After 6_000ms first stage, only 3_000ms remains -> nextStageTimeoutMs is 3_000ms, never 6_000ms or 12_000ms.
        nowMs += 6_000L
        assertEquals(3_000L, pageBudget.remainingMs())
        assertEquals(3_000L, pageBudget.nextStageTimeoutMs())
        assertTrue(pageBudget.shouldShowUxHint())
        assertFalse(pageBudget.isExhausted())

        // Skip checks: speculative preload, tunnel unavailable, circuit open, unhealthy, consecutive timeouts, non-shrunk window.
        assertEquals(
            ShrinkRetrySkipReason.SPECULATIVE_PRELOAD,
            pageBudget.evaluateShrinkRetry(80, 40, true, false, false, true, 0).skipReason,
        )
        assertEquals(
            ShrinkRetrySkipReason.TUNNEL_UNAVAILABLE,
            pageBudget.evaluateShrinkRetry(80, 40, true, true, false, false, 0).skipReason,
        )
        assertEquals(
            ShrinkRetrySkipReason.CIRCUIT_OPEN,
            pageBudget.evaluateShrinkRetry(80, 40, true, false, true, false, 0).skipReason,
        )
        assertEquals(
            ShrinkRetrySkipReason.TARGET_UNHEALTHY,
            pageBudget.evaluateShrinkRetry(80, 40, false, false, false, false, 0).skipReason,
        )
        assertEquals(
            ShrinkRetrySkipReason.CONSECUTIVE_LIGHT_TIMEOUTS,
            pageBudget.evaluateShrinkRetry(80, 40, true, false, false, false, 2).skipReason,
        )
        assertEquals(
            ShrinkRetrySkipReason.WINDOW_NOT_MEANINGFULLY_SHRUNK,
            pageBudget.evaluateShrinkRetry(80, 80, true, false, false, false, 0).skipReason,
        )

        // Healthy shrink retry allowed ONCE using ONLY remaining 3_000ms.
        assertTrue(pageBudget.shouldAllowShrinkRetry(80, 40, true, false, false, false, 0))
        val firstConsume = pageBudget.consumeShrinkRetry(80, 40, true, false, false, false, 0)
        assertTrue(firstConsume.allowed)
        assertEquals(3_000L, firstConsume.nextStageTimeoutMs)

        // Second shrink retry MUST be rejected (max 1 shrink retry per operation).
        val secondConsume = pageBudget.evaluateShrinkRetry(40, 20, true, false, false, false, 0)
        assertFalse(secondConsume.allowed)
        assertEquals(ShrinkRetrySkipReason.MAX_SHRINK_RETRIES_REACHED, secondConsume.skipReason)

        // Insufficient remaining budget (< 1_500ms) skips shrink retry immediately.
        val lowBudget = OperationDeadlineBudget(OperationDeadlineKind.HISTORY_PAGE_LOAD, clockMs = clock)
        nowMs += 7_600L // 1_400ms remaining < 1_500ms
        val lowDecision = lowBudget.consumeShrinkRetry(80, 40, true, false, false, false, 0)
        assertFalse(lowDecision.allowed)
        assertEquals(ShrinkRetrySkipReason.INSUFFICIENT_REMAINING_BUDGET, lowDecision.skipReason)

        // Exhaustion never marks host offline.
        nowMs += 2_000L
        assertTrue(lowBudget.isExhausted())
        assertEquals(0L, lowBudget.nextStageTimeoutMs())
        val exhaustedDisp = lowBudget.evaluateOutcomeDisposition()
        assertTrue(exhaustedDisp.budgetExhausted)
        assertTrue(exhaustedDisp.shouldDelegateRecoveryToScheduler)
        assertFalse(exhaustedDisp.shouldMarkHostOffline)
    }

    @Test
    fun testTwoTwelveSecondSerialPagingWaitsCappedUnderNineSecondsAndPreservesOnlineState() = runTest {
        val hostUuid = "demo-relay-deadline-01"
        val offsetsMutex = Mutex()
        val offsets = mutableListOf<Int>()
        val coordinator = createVirtualClockCoordinator { request ->
            val path = request.url.encodedPath
            val bodyText = (request.body as? ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = """[[["$hostUuid",["demo-mac-a","2.36.0",true],1,[1740000000,0]]],5]""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/ProxyCommand") -> {
                    val parsed = Json.parseToJsonElement(bodyText) as JsonArray
                    val rpcPath = (parsed[1] as JsonPrimitive).content
                    if (rpcPath.endsWith("/GetCascadeTrajectorySteps")) {
                        val reqBytes = CloudRelayJspbCodec.decodeBase64Flexible((parsed[2] as JsonPrimitive).content) ?: ByteArray(0)
                        offsetsMutex.withLock { offsets.add(requestedOffset(reqBytes)) }
                        // Simulate a 12s hung Relay response on every attempt.
                        delay(12_000L)
                        respond("late timeout", HttpStatusCode.GatewayTimeout)
                    } else {
                        val b64 = "{}".encodeToByteArray().encodeBase64()
                        respond("""["$b64",[]]""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                    }
                }
                else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        try {
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostUuid",
                sessionCookie = "SAPISID=test; __Secure-1PAPISID=test",
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = VALID_KEY,
                startSummaryStream = false,
            )
            seedTailHydratedState(coordinator, hostUuid)
            offsetsMutex.withLock { offsets.clear() }

            val startVirtualMs = testScheduler.currentTime
            val err = assertFailsWith<AntigravityRpcError.HttpError> {
                coordinator.loadEarlierHistoryPage(
                    cascadeId = CASCADE_ID,
                    beforeStepIndex = CACHED_TAIL_START,
                    pageSize = PAGE_SIZE,
                    knownStepCount = SERVER_STEP_COUNT,
                )
            }
            val totalElapsedMs = testScheduler.currentTime - startVirtualMs

            assertEquals(504, err.statusCode)
            assertTrue(
                totalElapsedMs in 8_500L..9_500L,
                "Two 12s serial waits MUST be capped at <= 9-10s (got ${totalElapsedMs}ms)",
            )
            val telemetry = assertNotNull(coordinator.lastHistoryPageDeadlineTelemetry.value)
            assertTrue(telemetry.exhausted, "Budget must be exhausted after 6s + 3s")
            assertEquals(0L, telemetry.remainingBudgetMs)
            assertEquals(true, telemetry.shrinkRetryAllowed)
            assertEquals(1, telemetry.shrinkRetriesUsed)
            assertEquals(2, telemetry.attempts.size)
            assertEquals(6_000L, telemetry.attempts[0].stageTimeoutMs, "Attempt 1 must use 6s stage cap")
            assertEquals(3_000L, telemetry.attempts[1].stageTimeoutMs, "Shrink retry must use ONLY remaining 3s, never 12s")
            assertFalse(telemetry.didMarkHostOffline)
            assertTrue(telemetry.uxHintTriggered, "3.5s UX retry hint must have triggered during 9s budget")

            // Cached steps & host online status MUST remain untouched on budget exhaustion.
            val cachedSteps = coordinator.chatState.value.stepsByCascadeId[CASCADE_ID].orEmpty()
            assertEquals(CACHED_TAIL_START, cachedSteps.first().stepIndex)
            assertEquals(SERVER_STEP_COUNT - CACHED_TAIL_START, cachedSteps.size)
            assertFalse(coordinator.chatState.value.isLoadingSteps)
            assertTrue(
                coordinator.connectionState.value.isConnected,
                "Budget exhaustion / UX hint must NEVER falsely mark host offline",
            )
            assertTrue(coordinator.connectionState.value.isLocalHostOnline(hostUuid, "demo-mac-a"))
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun testShrinkRetrySkippedImmediatelyOnTunnelUnavailableCircuitOpenAndSpeculativePreload() = runTest {
        val hostUuid = "demo-relay-skip-01"
        var responseMode = "TUNNEL_UNAVAILABLE"
        val attemptsMutex = Mutex()
        var stepRequestCount = 0

        val coordinator = createVirtualClockCoordinator { request ->
            val path = request.url.encodedPath
            val bodyText = (request.body as? ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = """[[["$hostUuid",["demo-mac-a","2.36.0",true],1,[1740000000,0]]],5]""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/ProxyCommand") -> {
                    val parsed = Json.parseToJsonElement(bodyText) as JsonArray
                    val rpcPath = (parsed[1] as JsonPrimitive).content
                    if (rpcPath.endsWith("/GetCascadeTrajectorySteps")) {
                        attemptsMutex.withLock { stepRequestCount += 1 }
                        when (responseMode) {
                            "TUNNEL_UNAVAILABLE" -> respond(
                                content = """[,[9,"tunnel not found",[["type.googleapis.com/google.rpc.ErrorInfo",["TUNNEL_UNAVAILABLE","cloudcode-pa.googleapis.com"]]]]]""",
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                            "CIRCUIT_OPEN" -> respond(
                                content = "CIRCUIT_OPEN for target host",
                                status = HttpStatusCode.BadRequest,
                                headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                            )
                            else -> respond(
                                content = "ProxyCommand timed out",
                                status = HttpStatusCode.GatewayTimeout,
                                headers = headersOf(HttpHeaders.ContentType, "text/plain"),
                            )
                        }
                    } else {
                        val b64 = "{}".encodeToByteArray().encodeBase64()
                        respond("""["$b64",[]]""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                    }
                }
                else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        try {
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostUuid",
                sessionCookie = "SAPISID=test; __Secure-1PAPISID=test",
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = VALID_KEY,
                startSummaryStream = false,
            )
            seedTailHydratedState(coordinator, hostUuid)

            // 1. CIRCUIT_OPEN skips shrink retry immediately (exactly 1 attempt).
            responseMode = "TIMEOUT"
            coordinator.isCircuitOpenOverrideForTesting = { true }
            attemptsMutex.withLock { stepRequestCount = 0 }
            assertFailsWith<Throwable> {
                coordinator.loadEarlierHistoryPage(CASCADE_ID, CACHED_TAIL_START, PAGE_SIZE, SERVER_STEP_COUNT)
            }
            coordinator.isCircuitOpenOverrideForTesting = null
            assertEquals(1, attemptsMutex.withLock { stepRequestCount })
            val circuitTelemetry = assertNotNull(coordinator.lastHistoryPageDeadlineTelemetry.value)
            assertEquals(1, circuitTelemetry.attempts.size)
            assertEquals(false, circuitTelemetry.shrinkRetryAllowed)
            assertEquals(ShrinkRetrySkipReason.CIRCUIT_OPEN, circuitTelemetry.shrinkRetrySkippedReason)

            // 2. Speculative preload skips shrink retry immediately even on 504 timeout.
            responseMode = "TIMEOUT"
            attemptsMutex.withLock { stepRequestCount = 0 }
            assertFailsWith<Throwable> {
                coordinator.loadEarlierHistoryPageInternal(
                    cascadeId = CASCADE_ID,
                    beforeStepIndex = CACHED_TAIL_START,
                    pageSize = PAGE_SIZE,
                    knownStepCount = SERVER_STEP_COUNT,
                    isSpeculativePreload = true,
                )
            }
            assertEquals(1, attemptsMutex.withLock { stepRequestCount })
            val specTelemetry = assertNotNull(coordinator.lastHistoryPageDeadlineTelemetry.value)
            assertEquals(false, specTelemetry.shrinkRetryAllowed)
            assertEquals(ShrinkRetrySkipReason.SPECULATIVE_PRELOAD, specTelemetry.shrinkRetrySkippedReason)

            // 3. TUNNEL_UNAVAILABLE skips shrink retry immediately (exactly 1 coordinator budget stage, 0 shrink retries).
            responseMode = "TUNNEL_UNAVAILABLE"
            attemptsMutex.withLock { stepRequestCount = 0 }
            assertFailsWith<Throwable> {
                coordinator.loadEarlierHistoryPage(CASCADE_ID, CACHED_TAIL_START, PAGE_SIZE, SERVER_STEP_COUNT)
            }
            val tunnelTelemetry = assertNotNull(coordinator.lastHistoryPageDeadlineTelemetry.value)
            assertEquals(1, tunnelTelemetry.attempts.size, "TUNNEL_UNAVAILABLE must not run a second budget stage")
            assertEquals(0, tunnelTelemetry.shrinkRetriesUsed)
            assertEquals(false, tunnelTelemetry.shrinkRetryAllowed)
            assertEquals(ShrinkRetrySkipReason.TUNNEL_UNAVAILABLE, tunnelTelemetry.shrinkRetrySkippedReason)
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun testMultiHostSlowPeerDoesNotBlockActiveHostSummaryPublicationOrUserActions() = runTest {
        val activeUuid = "host-active-fast-01"
        val slowPeerUuid = "host-slow-peer-02"
        val slowPeerStartedMutex = Mutex()
        var slowPeerStarted = false
        val seenPeerTargets = mutableListOf<String>()
        var simulateSlowPeerHang = false

        val coordinator = createVirtualClockCoordinator { request ->
            val path = request.url.encodedPath
            val bodyText = (request.body as? ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = """[[["$activeUuid",["demo-fast-mac","2.36.0",true],1,[1740000000,0]],["$slowPeerUuid",["demo-slow-mac","2.36.0",true],1,[1740000000,0]]],5]""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/ProxyCommand") -> {
                    val parsed = Json.parseToJsonElement(bodyText) as JsonArray
                    val targetUuid = (parsed[0] as JsonPrimitive).content
                    val rpcPath = (parsed[1] as JsonPrimitive).content
                    if (simulateSlowPeerHang) {
                        slowPeerStartedMutex.withLock { seenPeerTargets.add("$targetUuid:$rpcPath") }
                    }
                    if (targetUuid == slowPeerUuid && simulateSlowPeerHang) {
                        slowPeerStartedMutex.withLock { slowPeerStarted = true }
                        // Slow peer hangs 15s!
                        delay(15_000L)
                        respond("peer timed out", HttpStatusCode.GatewayTimeout)
                    } else {
                        // Healthy active host responds in 100ms!
                        delay(100L)
                        val jsonPayload = when {
                            rpcPath.endsWith("/GetAllCascadeTrajectories") ->
                                """{"trajectorySummaries":{"active-chat-1":{"summary":"Active Host Ready","stepCount":12,"status":"CASCADE_RUN_STATUS_IDLE","workspaces":[{"workspaceFolderAbsoluteUri":"file:///Users/dev/fast"}]}}}"""
                            rpcPath.endsWith("/GetWorkspaceInfos") ->
                                """{"workspaceInfos":[{"workspaceUri":"file:///Users/dev/fast"}]}"""
                            else -> "{}"
                        }
                        val b64 = jsonPayload.encodeToByteArray().encodeBase64()
                        respond("""["$b64",[]]""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                    }
                }
                else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        try {
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$activeUuid",
                sessionCookie = "SAPISID=test; __Secure-1PAPISID=test",
                authUser = "0",
                resolvedInstanceUuid = activeUuid,
                relayApiKey = VALID_KEY,
                startSummaryStream = false,
            )
            // Seed local-first cached steps for an active conversation.
            seedTailHydratedState(coordinator, activeUuid)
            simulateSlowPeerHang = true

            val refreshStartMs = testScheduler.currentTime
            val syncResult = coordinator.refreshWorkspacesAndSummaries(
                hostScope = AgentsHostFilterScope.AllHosts,
                skipRelayListRefresh = true,
            )
            val refreshElapsedMs = testScheduler.currentTime - refreshStartMs

            // Active host published IMMEDIATELY without waiting 15s for the slow peer!
            assertTrue(
                refreshElapsedMs < 1_000L,
                "Active host MUST publish immediately (~100ms) without waiting 15s for slow peer (got ${refreshElapsedMs}ms)",
            )
            assertTrue(activeUuid in syncResult.succeededInstanceUuids)
            assertTrue(
                coordinator.syncState.value.summaries.any { it.cascadeId == "active-chat-1" },
                "Active host summaries must already be published in syncState",
            )
            assertTrue(coordinator.connectionState.value.isConnected)

            // Local-first invariant: cached steps are readable & editable immediately while slow peer is still running.
            assertEquals(SERVER_STEP_COUNT - CACHED_TAIL_START, coordinator.chatState.value.stepsByCascadeId[CASCADE_ID]?.size)
            coordinator.chatStore.setDraftInputText("Draft while peer is slow")
            assertEquals("Draft while peer is slow", coordinator.chatState.value.draftInputText)

            // Let background slow peer start, then exit cleanly via close() without hanging 15s.
            assertEquals(
                2,
                coordinator.connectionState.value.availableRelayInstances.count { it.status.isReachable },
                "Both active host and slow peer should be registered as reachable",
            )
            advanceTimeBy(300L)
            runCurrent()
            val seenSnapshot = slowPeerStartedMutex.withLock { seenPeerTargets.toList() }
            val peerKeys = coordinator.activePeerSyncJobKeysForTesting()
            assertTrue(
                slowPeerStartedMutex.withLock { slowPeerStarted },
                "Slow peer refresh should run asynchronously in background (peerKeys=$peerKeys, seen=$seenSnapshot)",
            )
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun testExplicitRetryCreatesFreshBudgetCoalescesConcurrentWorkAndForegroundExitCancelsStaleRetries() = runTest {
        val hostUuid = "demo-relay-retry-coalesce-01"
        var shouldFailHang = true
        val requestCountMutex = Mutex()
        var requestCount = 0

        val coordinator = createVirtualClockCoordinator { request ->
            val path = request.url.encodedPath
            val bodyText = (request.body as? ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = """[[["$hostUuid",["demo-mac-a","2.36.0",true],1,[1740000000,0]]],5]""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/ProxyCommand") -> {
                    val parsed = Json.parseToJsonElement(bodyText) as JsonArray
                    val rpcPath = (parsed[1] as JsonPrimitive).content
                    if (rpcPath.endsWith("/GetCascadeTrajectorySteps")) {
                        val reqBytes = CloudRelayJspbCodec.decodeBase64Flexible((parsed[2] as JsonPrimitive).content) ?: ByteArray(0)
                        val offset = requestedOffset(reqBytes)
                        requestCountMutex.withLock { requestCount += 1 }
                        if (shouldFailHang) {
                            delay(12_000L)
                            respond("hung", HttpStatusCode.GatewayTimeout)
                        } else {
                            delay(400L)
                            val b64 = binarySteps(offset until SERVER_STEP_COUNT).encodeBase64()
                            respond(
                                content = """["$b64",[["content-type","application/proto"]]]""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                            )
                        }
                    } else {
                        val b64 = "{}".encodeToByteArray().encodeBase64()
                        respond("""["$b64",[]]""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                    }
                }
                else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        try {
            coordinator.connectCloudRelay(
                relayUrlString = "https://antigravity.google.com/r/$hostUuid",
                sessionCookie = "SAPISID=test; __Secure-1PAPISID=test",
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = VALID_KEY,
                startSummaryStream = false,
            )
            seedTailHydratedState(coordinator, hostUuid)

            // 1. Foreground exit cancels an in-flight hung paging attempt cleanly without waiting 9s or flipping offline.
            shouldFailHang = true
            requestCountMutex.withLock { requestCount = 0 }
            val exitJob = async {
                coordinator.loadEarlierHistoryPage(CASCADE_ID, CACHED_TAIL_START, PAGE_SIZE, SERVER_STEP_COUNT)
            }
            advanceTimeBy(1_000L)
            runCurrent()
            coordinator.cancelInFlightEarlierHistoryPages(CASCADE_ID)
            assertFailsWith<CancellationException> { exitJob.await() }
            assertEquals(1, requestCountMutex.withLock { requestCount }, "Foreground exit must cancel before any shrink retry starts")
            assertTrue(coordinator.connectionState.value.isConnected)

            // 2. First explicit load exhausts budget (9s), host remains online.
            assertFailsWith<AntigravityRpcError.HttpError> {
                coordinator.loadEarlierHistoryPage(CASCADE_ID, CACHED_TAIL_START, PAGE_SIZE, SERVER_STEP_COUNT)
            }
            val exhaustedTelemetry = assertNotNull(coordinator.lastHistoryPageDeadlineTelemetry.value)
            assertTrue(exhaustedTelemetry.exhausted)
            assertTrue(coordinator.connectionState.value.isConnected)

            // 3. Explicit user retry creates a FRESH budget while coalescing two compatible concurrent callers into 1 RPC!
            shouldFailHang = false
            requestCountMutex.withLock { requestCount = 0 }
            val retry1 = async {
                coordinator.loadEarlierHistoryPage(CASCADE_ID, CACHED_TAIL_START, PAGE_SIZE, SERVER_STEP_COUNT)
            }
            val retry2 = async {
                coordinator.loadEarlierHistoryPage(CASCADE_ID, CACHED_TAIL_START, PAGE_SIZE, SERVER_STEP_COUNT)
            }
            val result1 = retry1.await()
            val result2 = retry2.await()
            assertEquals(1, requestCountMutex.withLock { requestCount }, "Compatible concurrent retries must coalesce onto 1 RPC")
            assertEquals(EXPECTED_PAGE_OFFSET, result1.first().stepIndex)
            assertEquals(result1.size, result2.size)
            val freshTelemetry = assertNotNull(coordinator.lastHistoryPageDeadlineTelemetry.value)
            assertFalse(freshTelemetry.exhausted)
            assertTrue(freshTelemetry.startedAtMs > exhaustedTelemetry.startedAtMs, "Explicit retry must allocate a fresh budget")
        } finally {
            coordinator.close()
        }
    }
}
