package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.CloudRelayJspbCodec
import dev.antigravity.shared.protocol.InteractionBuilder
import dev.antigravity.shared.protocol.OperationDeadlineBudget
import dev.antigravity.shared.protocol.OperationDeadlineKind
import dev.antigravity.shared.protocol.OperationDiagnosticTrace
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import okio.ByteString.Companion.toByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource

/**
 * Comprehensive P0-1, P0-2, P0-3 & #567 domain regression suite covering:
 * - Compatible preload sharing (1 wire call) vs stalled 20s preload takeover (bounded detach, fresh read, stale drop)
 * - Partial preload coverage reuse + delta gap fill (3 -> 8 steps)
 * - Rapid A -> B -> A switch generation safety
 * - Decode-first progressive render decoupled from 6s delayed/failing non-critical wire repair
 * - All 4 async repair / live-stream ordering permutations + unverified approval safety gating
 * - Enhanced #567 ChatOpenTimeline tracking `visible`, `readable`, `latestSynced`, `preloadTimeout`, `preloadTakeover`
 */
class ChatFirstOpenP0DomainTest {

    @Test
    fun automaticFollowUpCannotRestartTheFirstPageDeadline() {
        var now = 0L
        val owner = FirstPageDeadline()
        fun read(visit: Long = 1L, retry: Boolean = false, host: String = "a", gen: Long = 1L) =
            owner.acquire(visit, host, gen, retry) {
                OperationDeadlineBudget(OperationDeadlineKind.CHAT_FIRST_OPEN, clockMs = { now })
            }
        val first = read()
        now += 5_000
        assertEquals(2_500L, read().remainingMs())
        now += 2_500
        assertTrue(read().isExhausted())
        val retry = read(retry = true)
        now += 30_000L
        assertFalse(read().isExhausted())
        val manual = read(retry = true)
        owner.complete(first)
        assertTrue(manual === read())
        assertFalse(manual.isExhausted())
        assertTrue(retry.isExhausted())
        assertFalse(manual === read(host = "b"))
        val next = read(visit = 2L)
        assertFalse(next === read(gen = 2L, visit = 2L))
    }

    @Test
    fun emptyChatAutomaticReadCannotStartAnotherWireBudgetButRetryCan() = runTest {
        withContext(Dispatchers.Default) {
            val mac = DemoMac()
            val coordinator = coordinatorFor(mac)
            try {
                val id = "demo-first-page"
                coordinator.recordChatOpenStage(id, "select")
                coordinator.firstOpenBudgetTotalMsOverrideForTesting = 0
                val before = mac.stepReads
                assertTrue(runCatching { coordinator.syncSteps(id, 24, false, DEMO_MAC) }.isFailure)
                coordinator.firstOpenBudgetTotalMsOverrideForTesting = null
                assertTrue(runCatching { coordinator.syncSteps(id, 24, false, DEMO_MAC) }.isFailure)
                assertEquals(before, mac.stepReads)
                assertNotNull(coordinator.chatState.value.stepLoadErrorText)
                assertFalse(coordinator.chatState.value.isLoadingSteps)
                runCatching { coordinator.refreshLatestSteps(id, 24, false, DEMO_MAC) }
                assertTrue(mac.stepReads > before)
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun reconnectBackfillYieldsButAnApprovalIsStillVerified() {
        val item = ApprovalCatchUpPlanItem("c", "h", 3, 4, 2, CatchUpReason.STREAM_RECONNECT)
        assertTrue(item.shouldDefer(foregroundBusy = true, stalled = false, waiting = false))
        assertTrue(item.shouldDefer(foregroundBusy = false, stalled = true, waiting = false))
        assertFalse(item.shouldDefer(foregroundBusy = false, stalled = false, waiting = false))
        assertFalse(item.shouldDefer(foregroundBusy = true, stalled = true, waiting = true))
        assertFalse(item.copy(priority = 0).shouldDefer(foregroundBusy = true, stalled = true, waiting = false))
    }

    private val json = Json { ignoreUnknownKeys = true }

    private fun encodeVarint(value: Int): ByteArray {
        var v = value
        val out = mutableListOf<Byte>()
        while (v > 0x7F) {
            out.add(((v and 0x7F) or 0x80).toByte())
            v = v ushr 7
        }
        out.add((v and 0x7F).toByte())
        return out.toByteArray()
    }

    private fun encodeTagLen(tag: Int, payload: ByteArray): ByteArray =
        encodeVarint(tag) + encodeVarint(payload.size) + payload

    private fun decodeProtoStepOffset(req: ByteArray): Int {
        var pos = 0
        while (pos < req.size) {
            val tag = req[pos++].toInt() and 0xFF
            val fieldNum = tag ushr 3
            val wireType = tag and 0x07
            when (wireType) {
                2 -> {
                    var len = 0
                    var shift = 0
                    while (pos < req.size) {
                        val b = req[pos++].toInt() and 0xFF
                        len = len or ((b and 0x7F) shl shift)
                        if ((b and 0x80) == 0) break
                        shift += 7
                    }
                    pos += len
                }
                0 -> {
                    var v = 0
                    var shift = 0
                    while (pos < req.size) {
                        val b = req[pos++].toInt() and 0xFF
                        v = v or ((b and 0x7F) shl shift)
                        if ((b and 0x80) == 0) break
                        shift += 7
                    }
                    if (fieldNum == 2) return v
                }
                else -> return 0
            }
        }
        return 0
    }

    private fun buildBinaryPlannerSteps(range: IntRange, prefix: String = "Msg"): ByteArray {
        var out = ByteArray(0)
        for (i in range) {
            val stepPayload = encodeVarint(0x08) + encodeVarint(15) + // PLANNER_RESPONSE
                encodeVarint(0x20) + encodeVarint(3) + // DONE
                encodeTagLen(0xA2, encodeTagLen(0x0A, "$prefix #$i".encodeToByteArray()))
            out += encodeTagLen(0x0A, stepPayload)
        }
        return out
    }

    private fun buildBinaryWithUnrecognizedWireStep(stepCount: Int): ByteArray {
        var out = ByteArray(0)
        // Step 0: Readable planner response
        val readable = encodeVarint(0x08) + encodeVarint(15) +
            encodeVarint(0x20) + encodeVarint(3) +
            encodeTagLen(0xA2, encodeTagLen(0x0A, "First readable answer".encodeToByteArray()))
        out += encodeTagLen(0x0A, readable)
        // Remaining steps: unrecognized forward wire step type (999) requiring JSON wire repair
        for (i in 1 until stepCount) {
            val unknown = encodeVarint(0x08) + encodeVarint(999) +
                encodeVarint(0x20) + encodeVarint(3)
            out += encodeTagLen(0x0A, unknown)
        }
        return out
    }

    private fun createRelayClient(
        instanceUuid: String,
        trace: OperationDiagnosticTrace = OperationDiagnosticTrace(),
        onProxy: suspend (method: String, contentType: String, stepOffset: Int, callSeq: Int) -> Pair<HttpStatusCode, String>,
    ): AntigravityKmpRpcClient {
        val mutex = Mutex()
        var seq = 0
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            val bodyBytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
            val bodyText = bodyBytes.decodeToString()
            when {
                path.endsWith("/ListInstances") -> respond(
                    content = """[[["$instanceUuid",["demo-mac","2.36.0",true],1,[1740000000,0]]],5]""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                )
                path.endsWith("/ProxyCommand") -> {
                    val arr = json.parseToJsonElement(bodyText) as JsonArray
                    val method = (arr[1] as JsonPrimitive).content.substringAfterLast('/')
                    val b64 = (arr[2] as JsonPrimitive).content
                    val rawInner = CloudRelayJspbCodec.decodeBase64Flexible(b64) ?: ByteArray(0)
                    val hdrs = arr.getOrNull(3)?.toString().orEmpty()
                    val ct = if ("application/proto" in hdrs) "application/proto" else "application/json"
                    val offset = if (method == "GetCascadeTrajectorySteps" && ct == "application/proto") {
                        decodeProtoStepOffset(rawInner)
                    } else {
                        0
                    }
                    val callNum = mutex.withLock { seq += 1; seq }
                    val (status, resp) = onProxy(method, ct, offset, callNum)
                    respond(
                        content = resp,
                        status = status,
                        headers = headersOf(HttpHeaders.ContentType, "application/json+protobuf"),
                    )
                }
                else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        return AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = instanceUuid,
                hostname = "demo-mac",
                channel = RemoteConnectionChannel.CLOUD_RELAY,
                endpointUrl = "https://antigravity.google.com/r/$instanceUuid",
                isOnline = true,
            ),
            sessionCookie = "SAPISID=test-sapisid; __Secure-1PSID=test-sid",
            relayApiKey = "AIzaSyTEST000000000000000000000000000000",
            httpClientOverride = HttpClient(engine),
        ).also { it.operationTrace = trace }
    }

    @Test
    fun p01HealthyCompatiblePreloadSharesSingleWireCallAndRecordsStages() = runTest {
        withContext(Dispatchers.Default) {
            val preloadStarted = CompletableDeferred<Unit>()
            val releasePreload = CompletableDeferred<Unit>()
            val callCountMutex = Mutex()
            var wireCalls = 0

            val client = createRelayClient("inst-p01-share") { method, ct, _, _ ->
                if (method == "GetCascadeTrajectorySteps" && ct == "application/proto") {
                    callCountMutex.withLock { wireCalls += 1 }
                    preloadStarted.complete(Unit)
                    releasePreload.await()
                    val b64 = buildBinaryPlannerSteps(0 until 6, prefix = "Shared").toByteString().base64()
                    HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
                } else {
                    HttpStatusCode.OK to """["e30=",[["content-type","application/json"]]]"""
                }
            }
            client.resolveCloudRelayInstance()

            val chatStore = CascadeChatDomainStore(projectionStorage = InMemoryProjectionStorage(), workDispatcher = Dispatchers.Default)
            chatStore.preloadTakeoverWaitCapMs = 500L
            val stages = mutableListOf<String>()

            val preloadJob = async {
                chatStore.preloadSteps(client = client, cascadeId = "cas-share", knownStepCount = 6)
            }
            preloadStarted.await()

            val fgJob = async {
                chatStore.syncSteps(
                    client = client,
                    cascadeId = "cas-share",
                    knownStepCount = 6,
                    onOpenStage = { stage, _, _ -> stages.add(stage) },
                )
            }
            delay(30L)
            releasePreload.complete(Unit)

            val fgSteps = fgJob.await()
            preloadJob.await()

            assertEquals(6, fgSteps.size)
            assertEquals(1, callCountMutex.withLock { wireCalls }, "Compatible healthy preload must share a single wire RPC")
            assertTrue("preloadWait" in stages, "Expected preloadWait in $stages")
            assertTrue("preloadHit" in stages, "Expected preloadHit in $stages")
        }
    }

    @Test
    fun p01Stalled20sPreloadDetachesWithinCapTakesOverForGrown8StepsAndDropsStaleLateResult() = runTest {
        withContext(Dispatchers.Default) {
            val preloadEntered = CompletableDeferred<Unit>()
            val releaseStalledPreload = CompletableDeferred<Unit>()
            val mutex = Mutex()
            var protoCalls = 0
            val trace = OperationDiagnosticTrace()

            val client = createRelayClient("inst-p01-stall", trace) { method, ct, _, callSeq ->
                if (method == "GetCascadeTrajectorySteps" && ct == "application/proto") {
                    val callIdx = mutex.withLock { protoCalls += 1; protoCalls }
                    if (callIdx == 1) {
                        // Simulate 20s stalled 3-step background preload
                        preloadEntered.complete(Unit)
                        releaseStalledPreload.await()
                        val staleB64 = buildBinaryPlannerSteps(0 until 3, prefix = "StalePreload").toByteString().base64()
                        HttpStatusCode.OK to """["$staleB64",[["content-type","application/proto"]]]"""
                    } else {
                        // Fresh foreground read returns grown 8-step conversation quickly
                        val freshB64 = buildBinaryPlannerSteps(0 until 8, prefix = "FreshFg").toByteString().base64()
                        HttpStatusCode.OK to """["$freshB64",[["content-type","application/proto"]]]"""
                    }
                } else {
                    HttpStatusCode.OK to """["e30=",[["content-type","application/json"]]]"""
                }
            }
            client.resolveCloudRelayInstance()

            val chatStore = CascadeChatDomainStore(projectionStorage = InMemoryProjectionStorage(), workDispatcher = Dispatchers.Default)
            chatStore.preloadTakeoverWaitCapMs = 60L // tight cap for fast deterministic test
            val stages = mutableListOf<String>()

            val preloadJob = async {
                chatStore.preloadSteps(client = client, cascadeId = "cas-stall", knownStepCount = 3)
            }
            preloadEntered.await()

            val fgStartMs = OperationDeadlineBudget.defaultMonotonicClockMs()
            val fgSteps = chatStore.syncSteps(
                client = client,
                cascadeId = "cas-stall",
                knownStepCount = 8,
                deadlineBudget = OperationDeadlineBudget(OperationDeadlineKind.CHAT_FIRST_OPEN),
                onOpenStage = { stage, _, _ -> stages.add(stage) },
            )
            val fgElapsedMs = OperationDeadlineBudget.defaultMonotonicClockMs() - fgStartMs

            assertEquals(8, fgSteps.size, "Foreground takeover must deliver all 8 grown steps")
            assertEquals("FreshFg #7", fgSteps.last().plannerResponse?.response)
            assertTrue(fgElapsedMs < 2_000L, "Foreground must NOT wait 20s for stalled preload (got ${fgElapsedMs}ms)")
            assertTrue("preloadTimeout" in stages && "preloadTakeover" in stages, "Expected takeover stages, got $stages")
            assertEquals(2, mutex.withLock { protoCalls }, "Foreground must dispatch fresh call without re-coalescing onto stalled preload")

            // Now let the abandoned 3-step preload resolve late: it MUST NOT overwrite the displayed 8 steps!
            releaseStalledPreload.complete(Unit)
            val preloadReturn = preloadJob.await()
            assertTrue(preloadReturn.isEmpty(), "Taken-over background preload must suppress stale persistence")
            val stored = chatStore.state.value.stepsByCascadeId["cas-stall"].orEmpty()
            assertEquals(8, stored.size, "Late stalled preload must NEVER clobber displayed 8 steps")
            assertEquals("FreshFg #7", stored.last().plannerResponse?.response)
        }
    }

    @Test
    fun p01PreloadCompletingWith3StepsReusesPrefixAndFetchesOnlyGapTo8() = runTest {
        withContext(Dispatchers.Default) {
            val preloadEntered = CompletableDeferred<Unit>()
            val releasePreload = CompletableDeferred<Unit>()
            val mutex = Mutex()
            val offsets = mutableListOf<Int>()

            val client = createRelayClient("inst-p01-gap") { method, ct, offset, _ ->
                if (method == "GetCascadeTrajectorySteps" && ct == "application/proto") {
                    val idx = mutex.withLock { offsets.add(offset); offsets.size }
                    if (idx == 1) {
                        preloadEntered.complete(Unit)
                        releasePreload.await()
                        val b64 = buildBinaryPlannerSteps(0 until 3, prefix = "Msg").toByteString().base64()
                        HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
                    } else {
                        val b64 = buildBinaryPlannerSteps(offset until 8, prefix = "Msg").toByteString().base64()
                        HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
                    }
                } else {
                    HttpStatusCode.OK to """["e30=",[["content-type","application/json"]]]"""
                }
            }
            client.resolveCloudRelayInstance()

            val chatStore = CascadeChatDomainStore(projectionStorage = InMemoryProjectionStorage(), workDispatcher = Dispatchers.Default)
            chatStore.preloadTakeoverWaitCapMs = 500L
            val partialCounts = mutableListOf<Int>()

            val preloadJob = async {
                chatStore.preloadSteps(client = client, cascadeId = "cas-gap", knownStepCount = 3)
            }
            preloadEntered.await()

            val fgJob = async {
                chatStore.syncSteps(
                    client = client,
                    cascadeId = "cas-gap",
                    knownStepCount = 8,
                    onPartialSteps = { partialCounts.add(it.size) },
                )
            }
            delay(20L)
            releasePreload.complete(Unit)

            val finalSteps = fgJob.await()
            preloadJob.await()

            assertTrue(3 in partialCounts, "Covered 3 steps from preload must display immediately before gap fill: $partialCounts")
            assertEquals(8, finalSteps.size, "Final state must contain all 8 steps")
            val observedOffsets = mutex.withLock { offsets.toList() }
            assertEquals(listOf(0, 2), observedOffsets, "Gap fill must fetch delta starting at anchor offset 2 (not 0 again)")
        }
    }

    @Test
    fun p03DecodeFirstDeliversReadableTextBefore6sDelayedAndFailingRepair() = runTest {
        withContext(Dispatchers.Default) {
            val repairRpcStarted = CompletableDeferred<Unit>()
            val client = createRelayClient("inst-p03-repair") { method, ct, _, _ ->
                if (method == "GetCascadeTrajectorySteps" && ct == "application/proto") {
                    val b64 = buildBinaryWithUnrecognizedWireStep(stepCount = 6).toByteString().base64()
                    HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
                } else if (method == "GetCascadeTrajectorySteps" && ct == "application/json") {
                    repairRpcStarted.complete(Unit)
                    delay(6_000L) // Simulate 6-second slow failing non-critical repair
                    HttpStatusCode.GatewayTimeout to """[4,"repair timed out"]"""
                } else {
                    HttpStatusCode.OK to """["e30=",[["content-type","application/json"]]]"""
                }
            }
            client.resolveCloudRelayInstance()

            val chatStore = CascadeChatDomainStore(projectionStorage = InMemoryProjectionStorage(), workDispatcher = Dispatchers.Default)
            var deferredCandidates: List<CascadeStep> = emptyList()
            val startMs = OperationDeadlineBudget.defaultMonotonicClockMs()
            val steps = chatStore.syncSteps(
                client = client,
                cascadeId = "cas-p03-fast",
                knownStepCount = 6,
                deferNonCriticalWireRepair = true,
                onDeferredRepairCandidates = { cands, _ -> deferredCandidates = cands },
            )
            val firstScreenMs = OperationDeadlineBudget.defaultMonotonicClockMs() - startMs

            assertTrue(firstScreenMs < 1_000L, "First screen must NOT wait for 6s delayed repair (got ${firstScreenMs}ms)")
            assertTrue(steps.any { it.hasReadableConversationText }, "First readable text must be delivered immediately")
            assertEquals("First readable answer", steps.first().plannerResponse?.response)
            assertEquals(6, deferredCandidates.size, "Deferred repair candidates must be handed off asynchronously")
            assertFalse(repairRpcStarted.isCompleted, "Repair RPC must not have blocked first-screen return")

            // Run bounded background repair with injected failure: first-screen content must remain intact!
            val failBudget = OperationDeadlineBudget(
                kind = OperationDeadlineKind.BACKGROUND_WIRE_REPAIR,
                totalBudgetMs = 100L,
            )
            val repairedDelta = runCatching {
                client.repairDeferredWireSteps(
                    steps = deferredCandidates,
                    cascadeId = "cas-p03-fast",
                    deadlineBudget = failBudget,
                )
            }.getOrDefault(emptyList())
            assertTrue(repairedDelta.isEmpty())
            val stillVisible = chatStore.state.value.stepsByCascadeId["cas-p03-fast"].orEmpty()
            assertEquals(6, stillVisible.size, "Failed background repair must NEVER clear first-screen steps")
            assertEquals("First readable answer", stillVisible.first().plannerResponse?.response)
        }
    }

    @Test
    fun p03FourOrderingPermutationsStreamFirstRepairFirstLateAfterSwitchAndApprovalGating() = runTest {
        val chatStore = CascadeChatDomainStore(projectionStorage = InMemoryProjectionStorage(), workDispatcher = Dispatchers.Default)

        // Setup initial decoded steps for chat A (step 0 readable, step 1 unrecognized, step 2 waiting with missing interaction args)
        val cidA = "cas-order-a"
        val cidB = "cas-order-b"
        val initialA = listOf(
            CascadeStep(
                cascadeId = cidA,
                stepIndex = 0,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                plannerResponse = PlannerResponsePayload(response = "Readable initial answer"),
            ),
            CascadeStep(
                cascadeId = cidA,
                stepIndex = 1,
                type = CortexStepType.UNSPECIFIED,
                status = CortexStepStatus.IN_PROGRESS,
                rawTypeName = "WIRE_TYPE_999",
            ),
            CascadeStep(
                cascadeId = cidA,
                stepIndex = 2,
                type = CortexStepType.RUN_COMMAND,
                status = CortexStepStatus.WAITING,
                requestedInteraction = RequestedInteraction(
                    kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                    rawWireFieldNumber = 42,
                ),
            ),
        )
        chatStore.setActiveCascade(cidA)
        chatStore.applyLiveSteps(cidA, initialA)

        // Permutation 4: Approval with missing/unrecognized interaction args MUST refuse unsafe execution until repaired!
        val unverifiedWaiting = chatStore.state.value.stepsByCascadeId[cidA]!![2]
        assertTrue(unverifiedWaiting.requestedInteraction!!.isUnrecognizedWireMember)
        assertNull(
            InteractionBuilder.buildPayload(
                step = unverifiedWaiting,
                decision = InteractionDecision.AllowOnce,
            ),
            "Unverified approval with isUnrecognizedWireMember=true must refuse building interaction payload",
        )

        // Permutation 1: Live stream frame arrives BEFORE repair and advances step 1 to DONE with richer text.
        chatStore.applyLiveSteps(
            cascadeId = cidA,
            steps = listOf(
                CascadeStep(
                    cascadeId = cidA,
                    stepIndex = 1,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = PlannerResponsePayload(response = "Streamed final reply"),
                ),
            ),
        )
        // Late repair attempts to patch step 1 back to IN_PROGRESS + empty text AND repair step 2 approval args.
        val patched = chatStore.applyRepairedStepsPatch(
            cascadeId = cidA,
            repairedDeltaSteps = listOf(
                CascadeStep(
                    cascadeId = cidA,
                    stepIndex = 1,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.IN_PROGRESS,
                    plannerResponse = PlannerResponsePayload(response = ""),
                ),
                CascadeStep(
                    cascadeId = cidA,
                    stepIndex = 2,
                    type = CortexStepType.RUN_COMMAND,
                    status = CortexStepStatus.WAITING,
                    runCommand = RunCommandPayload(commandId = "cmd-1", commandLine = "echo safe", cwd = "/tmp"),
                    requestedInteraction = RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                        rawMemberKey = "runCommand",
                    ),
                ),
            ),
        )
        assertTrue(patched)
        val afterP1 = chatStore.state.value.stepsByCascadeId[cidA]!!
        assertEquals(CortexStepStatus.DONE, afterP1[1].status, "Repair must NEVER downgrade DONE streamed step back to IN_PROGRESS")
        assertEquals("Streamed final reply", afterP1[1].plannerResponse?.response, "Repair must NEVER erase richer streamed text")
        assertFalse(afterP1[2].requestedInteraction!!.isUnrecognizedWireMember, "Verified approval args must patch in cleanly")
        assertNotNull(
            InteractionBuilder.buildPayload(
                step = afterP1[2],
                decision = InteractionDecision.AllowOnce,
            ),
            "Once repaired, approval interaction payload must build cleanly",
        )

        // Permutation 2: Repair arrives BEFORE live stream on chat B.
        chatStore.setActiveCascade(cidB)
        chatStore.applyLiveSteps(
            cidB,
            listOf(
                CascadeStep(cascadeId = cidB, stepIndex = 0, type = CortexStepType.UNSPECIFIED, status = CortexStepStatus.DONE, rawTypeName = "WIRE_77"),
            ),
        )
        assertTrue(
            chatStore.applyRepairedStepsPatch(
                cidB,
                listOf(
                    CascadeStep(
                        cascadeId = cidB,
                        stepIndex = 0,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = PlannerResponsePayload(response = "Repaired step 0"),
                    ),
                ),
            ),
        )
        chatStore.applyLiveSteps(
            cidB,
            listOf(
                CascadeStep(
                    cascadeId = cidB,
                    stepIndex = 1,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = PlannerResponsePayload(response = "Streamed step 1"),
                ),
            ),
        )
        val afterP2 = chatStore.state.value.stepsByCascadeId[cidB]!!
        assertEquals(2, afterP2.size)
        assertEquals("Repaired step 0", afterP2[0].plannerResponse?.response)
        assertEquals("Streamed step 1", afterP2[1].plannerResponse?.response)

        // Permutation 3: User switches away from A to B; late repair for A must NOT mutate active B or loading state.
        assertEquals(cidB, chatStore.state.value.activeCascadeId)
        chatStore.applyRepairedStepsPatch(
            cascadeId = cidA,
            repairedDeltaSteps = listOf(
                CascadeStep(
                    cascadeId = cidA,
                    stepIndex = 0,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = PlannerResponsePayload(response = "Updated A after switch"),
                ),
            ),
            expectedGeneration = 999L, // mismatched generation
        )
        assertEquals(cidB, chatStore.state.value.activeCascadeId)
        assertEquals("Readable initial answer", chatStore.state.value.stepsByCascadeId[cidA]!![0].plannerResponse?.response)
    }

    @Test
    fun diagnosticsTimelineTracksReadableAndLatestSyncedAfterVisibleWithCorrelation() {
        val clock = TestTimeSource()
        val timeline = ChatOpenTimeline(clock)
        timeline.mark("demo-chat-1", "select")
        timeline.mark("demo-chat-1", "disk")
        clock += 12.milliseconds
        timeline.mark("demo-chat-1", "diskMiss")
        timeline.mark("demo-chat-1", "preloadWait", sharedTaskId = 7L)
        clock += 400.milliseconds
        timeline.mark("demo-chat-1", "preloadTimeout")
        timeline.mark("demo-chat-1", "preloadTakeover")
        timeline.mark("demo-chat-1", "sync", source = "snapshot")
        clock += 350.milliseconds
        timeline.mark("demo-chat-1", "partial")
        clock += 15.milliseconds
        timeline.mark("demo-chat-1", "visible") // e.g., tool group visible first
        clock += 25.milliseconds
        timeline.mark("demo-chat-1", "readable") // genuine user/agent text visible
        clock += 120.milliseconds
        timeline.mark("demo-chat-1", "latestSynced")

        val report = timeline.report()
        assertTrue(report.contains("open-1 sel#1"), report)
        assertTrue(report.contains("src=snapshot"), report)
        assertTrue(report.contains("shared=#7"), report)
        assertTrue(report.contains("preloadTimeout@412 preloadTakeover@412"), report)
        assertTrue(report.contains("visible@777 readable@802 latestSynced@922"), report)
        assertFalse(report.contains("demo-chat-1"), "Raw cascadeId must never leak into diagnostics")
    }

    @Test
    fun backgroundSyncPreservesFailedReadCardWithoutFlashingAndClearsOnRecovery() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-failed-no-flash"
            val enteredSecondRead = CompletableDeferred<Unit>()
            val releaseSecondRead = CompletableDeferred<Unit>()
            val callCountMutex = Mutex()
            var readAttempts = 0

            val client = createRelayClient("inst-no-flash") { method, ct, _, _ ->
                if (method == "GetCascadeTrajectorySteps" && ct == "application/proto") {
                    val attempt = callCountMutex.withLock { readAttempts += 1; readAttempts }
                    when (attempt) {
                        1 -> HttpStatusCode.GatewayTimeout to """[4,"first open timed out"]"""
                        2 -> {
                            enteredSecondRead.complete(Unit)
                            releaseSecondRead.await()
                            HttpStatusCode.GatewayTimeout to """[4,"background retry timed out"]"""
                        }
                        else -> {
                            val b64 = buildBinaryPlannerSteps(0 until 2, prefix = "Recovered").toByteString().base64()
                            HttpStatusCode.OK to """["$b64",[["content-type","application/proto"]]]"""
                        }
                    }
                } else {
                    HttpStatusCode.OK to """["e30=",[["content-type","application/json"]]]"""
                }
            }
            client.resolveCloudRelayInstance()

            val chatStore = CascadeChatDomainStore(
                projectionStorage = InMemoryProjectionStorage(),
                workDispatcher = Dispatchers.Default,
            )
            chatStore.setActiveCascade(cid)

            // 1. Initial open fails and surfaces the failed-read card.
            runCatching {
                chatStore.syncSteps(client = client, cascadeId = cid, knownStepCount = 2)
            }
            val initialError = chatStore.state.value.stepLoadErrorText
            val initialFailure = chatStore.state.value.stepLoadFailure
            assertNotNull(initialError)
            assertNotNull(initialFailure)
            assertFalse(chatStore.state.value.isLoadingSteps)

            // 2. A background retry (preserveEmptyLoadError = true) must NOT erase the error card
            //    or toggle isLoadingSteps while in flight, nor mutate the card if it fails again.
            val bgJob = async {
                runCatching {
                    chatStore.syncSteps(
                        client = client,
                        cascadeId = cid,
                        knownStepCount = 2,
                        preserveEmptyLoadError = true,
                    )
                }
            }
            enteredSecondRead.await()
            assertFalse(chatStore.state.value.isLoadingSteps, "Background retry must not flash loading state")
            assertEquals(initialError, chatStore.state.value.stepLoadErrorText)
            assertEquals(initialFailure, chatStore.state.value.stepLoadFailure)
            releaseSecondRead.complete(Unit)
            bgJob.await()
            assertFalse(chatStore.state.value.isLoadingSteps)
            assertEquals(initialError, chatStore.state.value.stepLoadErrorText)
            assertEquals(initialFailure, chatStore.state.value.stepLoadFailure)

            // 3. Once a subsequent background retry delivers steps, the error card clears cleanly.
            val recovered = chatStore.syncSteps(
                client = client,
                cascadeId = cid,
                knownStepCount = 2,
                preserveEmptyLoadError = true,
            )
            assertEquals(2, recovered.size)
            assertEquals(null, chatStore.state.value.stepLoadErrorText)
            assertEquals(null, chatStore.state.value.stepLoadFailure)
            assertFalse(chatStore.state.value.isLoadingSteps)
        }
    }

    @Test
    fun emptyWaitingChatLiveStreamRecoversAfterInitialFrameTimeoutWithoutResettingSummaryPool() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-waiting-initial-stall"
            val hostUuid = "inst-waiting-stall"
            val mutex = Mutex()
            var streamOpens = 0
            val firstStreamEntered = CompletableDeferred<Unit>()
            val releaseHungFirstStream = CompletableDeferred<Unit>()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond(
                        content = """{"workspaceInfos":[]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/GetAllCascadeTrajectories") -> respond(
                        content = """{"trajectorySummaries":{"$cid":{"summary":"Update And Commit UE","stepCount":60,"status":"CASCADE_RUN_STATUS_WAITING"}}}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/StreamAgentStateUpdates") -> {
                        val openNum = mutex.withLock { streamOpens += 1; streamOpens }
                        if (openNum == 1) {
                            firstStreamEntered.complete(Unit)
                            releaseHungFirstStream.await()
                            respond(
                                content = ByteArray(0),
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/connect+json"),
                            )
                        } else {
                            val frame = """{"update":{"conversationId":"$cid","status":"CASCADE_RUN_STATUS_WAITING","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[58,59],"totalLength":60,"steps":[{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Recovered step 58"}},{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Recovered step 59"}}]}}}}"""
                            val framed = dev.antigravity.shared.protocol.ConnectEnvelope.encode(frame.encodeToByteArray()) +
                                dev.antigravity.shared.protocol.ConnectEnvelope.encode(
                                    "{}".encodeToByteArray(),
                                    flags = dev.antigravity.shared.protocol.ConnectEnvelopeFlags.END_STREAM,
                                )
                            respond(
                                content = framed,
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/connect+json"),
                            )
                        }
                    }
                    else -> respond(
                        content = "{}",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            }

            val coordinator = AntigravityCoreCoordinator(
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
            try {
                coordinator.liveStreamActiveStallPollMsOverride = 50L
                coordinator.liveStreamInitialFrameTimeoutMsOverride = 120L

                coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:42431",
                    csrfToken = "test-csrf",
                    startSummaryStream = false,
                )
                coordinator.refreshWorkspacesAndSummaries(userInitiated = true)
                coordinator.chatStore.setActiveCascade(cid)
                // Simulate failed initial open leaving an empty chat with a WAITING summary (stepCount = 60).
                assertTrue(coordinator.chatState.value.stepsByCascadeId[cid].isNullOrEmpty())

                coordinator.startLiveChatStream(cascadeId = cid)
                firstStreamEntered.await()

                var recovered = emptyList<CascadeStep>()
                for (i in 0 until 80) {
                    recovered = coordinator.chatState.value.stepsByCascadeId[cid].orEmpty()
                    if (recovered.size >= 2) break
                    delay(25L)
                }
                assertEquals(2, recovered.size, "Watchdog must reconnect hung initial stream for empty WAITING chat")
                assertEquals("Recovered step 59", recovered.last().plannerResponse?.response)
                assertTrue(mutex.withLock { streamOpens } >= 2, "Expected watchdog reconnect to open a 2nd stream")
                val activeClient = coordinator.connectionStore.activeClient()
                assertEquals(
                    0,
                    activeClient?.streamingPoolResetCount,
                    "Live chat stream stall must NOT reset the summary streaming pool",
                )
                assertTrue(
                    (activeClient?.interactiveStreamPoolResetCount ?: 0) >= 1,
                    "Live chat stream stall must reset only the interactive stream pool",
                )
            } finally {
                releaseHungFirstStream.complete(Unit)
                coordinator.close()
            }
        }
    }
}
