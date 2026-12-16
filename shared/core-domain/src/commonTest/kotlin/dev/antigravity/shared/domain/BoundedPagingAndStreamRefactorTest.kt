package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.StepInterval
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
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
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BoundedPagingAndStreamRefactorTest {

    private data class RecordedPageRequest(
        val method: String,
        val requestedStartIndex: Int?,
        val requestedEndExclusive: Int?,
        val returnedStartIndex: Int,
        val returnedCount: Int,
        val responseBytes: Int,
    )

    private fun buildAgentStateStreamFrame(
        cascadeId: String,
        totalLength: Int,
        startIndex: Int,
        endExclusive: Int,
    ): ByteArray {
        val clampedStart = startIndex.coerceIn(0, totalLength)
        val clampedEnd = endExclusive.coerceIn(clampedStart, totalLength)
        val indices = (clampedStart until clampedEnd).toList()
        val stepsJson = indices.joinToString(",") { idx ->
            if (idx == 0) {
                """{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"Initial task prompt"}]}}"""
            } else {
                """{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Step #$idx payload content for bounded pagination verification."}}"""
            }
        }
        val indicesJson = indices.joinToString(",")
        val frameJson = """{"update":{"conversationId":"$cascadeId","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[$indicesJson],"steps":[$stepsJson],"totalLength":$totalLength}}}}"""
        fun encodeConnectFrame(flags: Int, payload: ByteArray): ByteArray {
            val len = payload.size
            val header = byteArrayOf(
                flags.toByte(),
                ((len ushr 24) and 0xFF).toByte(),
                ((len ushr 16) and 0xFF).toByte(),
                ((len ushr 8) and 0xFF).toByte(),
                (len and 0xFF).toByte(),
            )
            return header + payload
        }
        val dataFrame = encodeConnectFrame(flags = 0, payload = frameJson.encodeToByteArray())
        val endFrame = encodeConnectFrame(flags = 2, payload = "{}".encodeToByteArray())
        return dataFrame + endFrame
    }

    private fun parseBoundsFromConnectRequest(rawBytes: ByteArray): Pair<Int?, Int?> {
        val jsonText = if (rawBytes.size >= 5 && rawBytes[0].toInt() in 0..3) {
            val len = ((rawBytes[1].toInt() and 0xFF) shl 24) or
                ((rawBytes[2].toInt() and 0xFF) shl 16) or
                ((rawBytes[3].toInt() and 0xFF) shl 8) or
                (rawBytes[4].toInt() and 0xFF)
            if (5 + len <= rawBytes.size) {
                rawBytes.copyOfRange(5, 5 + len).decodeToString()
            } else {
                rawBytes.decodeToString()
            }
        } else {
            rawBytes.decodeToString()
        }
        val root = runCatching { Json.parseToJsonElement(jsonText).jsonObject }.getOrNull() ?: return null to null
        val bounds = root["initialStepsPageBounds"]?.jsonObject ?: return null to null
        val start = bounds["startIndex"]?.jsonPrimitive?.intOrNull
        val end = bounds["endIndexExclusive"]?.jsonPrimitive?.intOrNull
        return start to end
    }

    private suspend fun runLongChatBoundedPagingScenario(
        cascadeId: String,
        totalSteps: Int,
        pageSize: Int = 50,
        consecutiveScrollPages: Int = 10,
    ): List<RecordedPageRequest> {
        val logMutex = Mutex()
        val recorded = mutableListOf<RecordedPageRequest>()
        var fullBackfillRequests = 0
        var legacyStepsRequests = 0

        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            val reqBytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
            when {
                path.endsWith("/GetWorkspaceInfos") -> respond(
                    content = """{"workspaceInfos":[]}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                path.endsWith("/GetAllCascadeTrajectories") -> respond(
                    content = """{"trajectorySummaries":{}}""",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                path.endsWith("/RequestAgentStatePageUpdate") -> {
                    fullBackfillRequests += 1
                    respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
                path.endsWith("/GetCascadeTrajectorySteps") -> {
                    legacyStepsRequests += 1
                    respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/proto"))
                }
                path.endsWith("/StreamAgentStateUpdates") -> {
                    val (reqStart, reqEnd) = parseBoundsFromConnectRequest(reqBytes)
                    val resolvedStart = when {
                        reqStart == null -> 0
                        reqStart < 0 -> (totalSteps + reqStart).coerceAtLeast(0)
                        else -> reqStart.coerceIn(0, totalSteps)
                    }
                    val resolvedEnd = reqEnd?.coerceIn(resolvedStart, totalSteps) ?: totalSteps
                    val frameBytes = buildAgentStateStreamFrame(
                        cascadeId = cascadeId,
                        totalLength = totalSteps,
                        startIndex = resolvedStart,
                        endExclusive = resolvedEnd,
                    )
                    logMutex.withLock {
                        recorded.add(
                            RecordedPageRequest(
                                method = "StreamAgentStateUpdates",
                                requestedStartIndex = reqStart,
                                requestedEndExclusive = reqEnd,
                                returnedStartIndex = resolvedStart,
                                returnedCount = resolvedEnd - resolvedStart,
                                responseBytes = frameBytes.size,
                            ),
                        )
                    }
                    respond(
                        content = frameBytes,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/connect+json"),
                    )
                }
                else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }

        val coordinator = AntigravityCoreCoordinator(
            projectionStorage = InMemoryProjectionStorage(),
            preferencesStore = InMemoryPreferencesStore(),
            secretStore = InMemorySecretStore(),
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
            coordinator.connectDirectLan(
                endpointUrlString = "http://127.0.0.1:42111",
                csrfToken = "csrf-long-paging",
                hostName = "demo-mac",
                startSummaryStream = false,
            )
            coordinator.conversationSyncStore.seedFixtureData(
                workspaces = emptyList(),
                projects = emptyList(),
                summaries = listOf(
                    CascadeSummary(
                        cascadeId = cascadeId,
                        title = "Long Session $totalSteps",
                        projectSlug = "demo",
                        workspaceUri = "file:///Users/dev/demo",
                        status = CortexStepStatus.DONE,
                        stepCount = totalSteps,
                        updatedAtEpochMs = 1_750_000_000_000L,
                        hasResolvedTitle = true,
                    ),
                ),
            )
            val client = coordinator.connectionStore.activeClient()!!
            val initialTail = client.fetchBoundedHistoryPage(
                cascadeId = cascadeId,
                startIndex = (totalSteps - pageSize).coerceAtLeast(0),
                endIndexExclusive = totalSteps,
                knownStepCount = totalSteps,
            )
            assertEquals(pageSize.coerceAtMost(totalSteps), initialTail.size)
            coordinator.chatStore.seedCachedSteps(cascadeId, initialTail)
            coordinator.chatStore.setActiveCascade(cascadeId)

            var currentFirstIdx = initialTail.first().stepIndex
            for (pageNum in 1..consecutiveScrollPages) {
                if (currentFirstIdx <= 0) break
                val expectedStart = (currentFirstIdx - pageSize).coerceAtLeast(0)
                val merged = coordinator.loadEarlierHistoryPage(
                    cascadeId = cascadeId,
                    beforeStepIndex = currentFirstIdx,
                    pageSize = pageSize,
                    knownStepCount = totalSteps,
                )
                assertEquals(
                    expectedStart,
                    merged.first().stepIndex,
                    "page #$pageNum must advance strictly by at most $pageSize steps",
                )
                assertEquals(totalSteps - 1, merged.last().stepIndex)
                currentFirstIdx = merged.first().stepIndex
            }
            assertEquals(0, fullBackfillRequests, "never trigger RequestAgentStatePageUpdate(0..N) full backfill")
            assertEquals(0, legacyStepsRequests, "never fall back to unbounded GetCascadeTrajectorySteps")
            return logMutex.withLock { recorded.toList() }
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun testLongChats3701And10000StayStrictlyBoundedAcross10ScrollPages() = runTest {
        withContext(Dispatchers.Default) {
            val log3701 = runLongChatBoundedPagingScenario(
                cascadeId = "cas-3701-steps",
                totalSteps = 3701,
                pageSize = 50,
                consecutiveScrollPages = 10,
            )
            // 1 initial tail + 10 scroll pages = 11 requests, EVERY single one strictly 50 steps!
            assertEquals(11, log3701.size)
            for ((idx, req) in log3701.withIndex()) {
                assertEquals(50, req.returnedCount, "3701-step request #$idx must return strictly 50 steps")
                assertNotNull(req.requestedStartIndex)
                assertNotNull(req.requestedEndExclusive)
                assertEquals(50, req.requestedEndExclusive - req.requestedStartIndex)
                assertTrue(req.responseBytes < 16_000, "3701-step page #$idx payload must stay < 16KB, got ${req.responseBytes}B")
            }
            assertEquals(3651 to 3701, log3701[0].requestedStartIndex to log3701[0].requestedEndExclusive)
            assertEquals(3601 to 3651, log3701[1].requestedStartIndex to log3701[1].requestedEndExclusive)
            assertEquals(3151 to 3201, log3701[10].requestedStartIndex to log3701[10].requestedEndExclusive)

            val log10000 = runLongChatBoundedPagingScenario(
                cascadeId = "cas-10000-steps",
                totalSteps = 10_000,
                pageSize = 50,
                consecutiveScrollPages = 10,
            )
            assertEquals(11, log10000.size)
            for ((idx, req) in log10000.withIndex()) {
                assertEquals(50, req.returnedCount, "10000-step request #$idx must return strictly 50 steps")
                assertEquals(50, req.requestedEndExclusive!! - req.requestedStartIndex!!)
                assertTrue(req.responseBytes < 16_000, "10000-step page #$idx payload must stay < 16KB, got ${req.responseBytes}B")
            }
            assertEquals(9950 to 10_000, log10000[0].requestedStartIndex to log10000[0].requestedEndExclusive)
            assertEquals(9900 to 9950, log10000[1].requestedStartIndex to log10000[1].requestedEndExclusive)
            assertEquals(9450 to 9500, log10000[10].requestedStartIndex to log10000[10].requestedEndExclusive)
        }
    }

    @Test
    fun testBoundaryConversationLengths10_50_51_1000StayStrictlyBounded() = runTest {
        withContext(Dispatchers.Default) {
            val log10 = runLongChatBoundedPagingScenario("cas-len-10", totalSteps = 10, pageSize = 50, consecutiveScrollPages = 2)
            assertEquals(1, log10.size)
            assertEquals(0 to 10, log10[0].requestedStartIndex to log10[0].requestedEndExclusive)

            val log50 = runLongChatBoundedPagingScenario("cas-len-50", totalSteps = 50, pageSize = 50, consecutiveScrollPages = 2)
            assertEquals(1, log50.size)
            assertEquals(0 to 50, log50[0].requestedStartIndex to log50[0].requestedEndExclusive)

            val log51 = runLongChatBoundedPagingScenario("cas-len-51", totalSteps = 51, pageSize = 50, consecutiveScrollPages = 2)
            assertEquals(2, log51.size)
            assertEquals(1 to 51, log51[0].requestedStartIndex to log51[0].requestedEndExclusive)
            assertEquals(0 to 1, log51[1].requestedStartIndex to log51[1].requestedEndExclusive)

            val log1000 = runLongChatBoundedPagingScenario("cas-len-1000", totalSteps = 1000, pageSize = 50, consecutiveScrollPages = 3)
            assertEquals(4, log1000.size)
            assertEquals(950 to 1000, log1000[0].requestedStartIndex to log1000[0].requestedEndExclusive)
            assertEquals(900 to 950, log1000[1].requestedStartIndex to log1000[1].requestedEndExclusive)
            assertEquals(850 to 900, log1000[2].requestedStartIndex to log1000[2].requestedEndExclusive)
            assertEquals(800 to 850, log1000[3].requestedStartIndex to log1000[3].requestedEndExclusive)
        }
    }

    @Test
    fun testDisjointRangeCacheBridgesOnlyMissingGapAndServesCachedPrefixWithZeroRtt() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-disjoint-range-3701"
            val totalSteps = 3701
            val reqMutex = Mutex()
            val requestedRanges = mutableListOf<Pair<Int?, Int?>>()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val reqBytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond("""{"workspaceInfos":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    path.endsWith("/GetAllCascadeTrajectories") -> respond("""{"trajectorySummaries":{}}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    path.endsWith("/StreamAgentStateUpdates") -> {
                        val (s, e) = parseBoundsFromConnectRequest(reqBytes)
                        reqMutex.withLock { requestedRanges.add(s to e) }
                        val resolvedStart = (s ?: 0).coerceAtLeast(0)
                        val resolvedEnd = (e ?: totalSteps).coerceAtMost(totalSteps)
                        respond(
                            content = buildAgentStateStreamFrame(cid, totalSteps, resolvedStart, resolvedEnd),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/connect+json"),
                        )
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                projectionStorage = InMemoryProjectionStorage(),
                preferencesStore = InMemoryPreferencesStore(),
                secretStore = InMemorySecretStore(),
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
                coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:42112",
                    csrfToken = "csrf-disjoint-cache",
                    hostName = "demo-mac",
                    startSummaryStream = false,
                )
                // Previously cached [3500, 3574) before disconnect
                val oldCachedInterval = (3500 until 3574).map { idx ->
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = idx,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = PlannerResponsePayload(response = "Cached Prefix #$idx"),
                    )
                }
                coordinator.chatStore.seedCachedSteps(cid, oldCachedInterval)
                coordinator.chatStore.setActiveCascade(cid)

                // Reconnect brings fresh tail [3651, 3701) -> visible timeline adopts clean contiguous
                // tail [3651, 3701) (no silent hole in UI), while Range Cache retains BOTH intervals!
                val freshTail = (3651 until 3701).map { idx ->
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = idx,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = PlannerResponsePayload(response = "Fresh Tail #$idx"),
                    )
                }
                coordinator.chatStore.applyLiveSteps(
                    cascadeId = cid,
                    steps = freshTail,
                    totalLengthHint = totalSteps,
                    isSnapshotComplete = true,
                )
                assertEquals(3651, coordinator.chatState.value.stepsByCascadeId[cid]?.first()?.stepIndex)
                assertEquals(
                    listOf(StepInterval(3500, 3574), StepInterval(3651, 3701)),
                    coordinator.chatStore.cachedCoveredIntervals(cid),
                )

                // Scroll 1: before 3651 -> fetches [3601, 3651) (50 steps)
                val p1 = coordinator.loadEarlierHistoryPage(cid, beforeStepIndex = 3651, pageSize = 50, knownStepCount = totalSteps)
                assertEquals(3601, p1.first().stepIndex)
                assertEquals(listOf(3601 to 3651), reqMutex.withLock { requestedRanges.toList() })

                // Scroll 2: before 3601 -> [3551, 3574) is ALREADY in Range Cache, so ONLY the 27-step gap [3574, 3601) is fetched!
                val p2 = coordinator.loadEarlierHistoryPage(cid, beforeStepIndex = 3601, pageSize = 50, knownStepCount = totalSteps)
                assertEquals(3551, p2.first().stepIndex)
                assertEquals("Cached Prefix #3551", p2.first().plannerResponse?.response)
                assertEquals(
                    listOf(3601 to 3651, 3574 to 3601),
                    reqMutex.withLock { requestedRanges.toList() },
                )

                // Scroll 3: before 3551 -> [3501, 3551) is 100% in Range Cache -> 0-RTT hit (ZERO new network requests!)
                val p3 = coordinator.loadEarlierHistoryPage(cid, beforeStepIndex = 3551, pageSize = 50, knownStepCount = totalSteps)
                assertEquals(3501, p3.first().stepIndex)
                assertEquals("Cached Prefix #3501", p3.first().plannerResponse?.response)
                assertEquals(
                    2,
                    reqMutex.withLock { requestedRanges.size },
                    "already-cached [3501, 3551) must be served from Range Cache with 0 network RPCs",
                )
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun testAbsoluteServerStepIndexUsedForInProgressStepInTailWindow() {
        val cid = "cas-abs-index-3701"
        val tailSteps = (3601 until 3701).map { idx ->
            CascadeStep(
                cascadeId = cid,
                stepIndex = idx,
                type = CortexStepType.PLANNER_RESPONSE,
                status = if (idx == 3651) CortexStepStatus.IN_PROGRESS else CortexStepStatus.DONE,
                plannerResponse = PlannerResponsePayload(response = "Step #$idx"),
            )
        }
        // Array position is 50, but absolute server stepIndex is 3651!
        assertEquals(50, CascadeStep.earliestNonTerminalStepIndex(tailSteps))
        assertEquals(3651, CascadeStep.earliestNonTerminalServerStepIndex(tailSteps))
    }

    @Test
    fun testConcurrentDuplicateEarlierPageRequestsCoalesceToSingleRpc() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-dedup-page"
            val totalSteps = 500
            var rpcCount = 0
            val gate = CompletableDeferred<Unit>()
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val reqBytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond("""{"workspaceInfos":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    path.endsWith("/GetAllCascadeTrajectories") -> respond("""{"trajectorySummaries":{}}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    path.endsWith("/StreamAgentStateUpdates") -> {
                        rpcCount += 1
                        gate.await()
                        val (s, e) = parseBoundsFromConnectRequest(reqBytes)
                        respond(
                            content = buildAgentStateStreamFrame(cid, totalSteps, s ?: 0, e ?: totalSteps),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/connect+json"),
                        )
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val coordinator = AntigravityCoreCoordinator(
                projectionStorage = InMemoryProjectionStorage(),
                preferencesStore = InMemoryPreferencesStore(),
                secretStore = InMemorySecretStore(),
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
                coordinator.connectDirectLan("http://127.0.0.1:42113", "csrf-dedup", "demo-mac", startSummaryStream = false)
                val tail = (450 until 500).map { idx ->
                    CascadeStep(cid, idx, CortexStepType.PLANNER_RESPONSE, CortexStepStatus.DONE, plannerResponse = PlannerResponsePayload("T$idx"))
                }
                coordinator.chatStore.seedCachedSteps(cid, tail)
                coordinator.chatStore.setActiveCascade(cid)

                val jobs = (1..3).map {
                    async { coordinator.loadEarlierHistoryPage(cid, beforeStepIndex = 450, pageSize = 50, knownStepCount = totalSteps) }
                }
                delay(80)
                gate.complete(Unit)
                val results = jobs.awaitAll()
                assertEquals(1, rpcCount, "3 concurrent requests for the same (cid, 400..450) page must coalesce to 1 RPC")
                results.forEach { assertEquals(400, it.first().stepIndex) }
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun testCloudRelayReadCapAllowsP0InteractiveWriteAndSkipsPoolResetOn503() = runTest {
        withContext(Dispatchers.Default) {
            val hostUuid = "demo-relay-p0-write"
            val validKey = "AI" + "zaSyP0WRITEBYPASS000000000000000000000"
            val holdReads = CompletableDeferred<Unit>()
            val readsStarted = CompletableDeferred<Unit>()
            var startedReadCount = 0
            val countMutex = Mutex()
            var read503Once = false

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyText = (request.body as? ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
                when {
                    path.endsWith("/ListInstances") -> respond(
                        content = """{"instances":[{"name":"users/me/instances/$hostUuid","displayName":"demo-mac","status":"CONNECTED"}]}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/ProxyCommand") && bodyText.contains("GetUserStatus") -> {
                        if (!read503Once) {
                            read503Once = true
                            respond("upstream overload", HttpStatusCode.ServiceUnavailable)
                        } else {
                            respond("""["e30="]""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                        }
                    }
                    path.endsWith("/ProxyCommand") && bodyText.contains("GetCascadeTrajectorySteps") -> {
                        val c = countMutex.withLock {
                            startedReadCount += 1
                            startedReadCount
                        }
                        if (c >= 2) readsStarted.complete(Unit)
                        holdReads.await()
                        respond("""[""]""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                    }
                    path.endsWith("/ProxyCommand") && bodyText.contains("SendUserCascadeMessage") -> {
                        respond("""["e30="]""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                    }
                    else -> respond("""["e30="]""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json+protobuf"))
                }
            }

            val client = AntigravityKmpRpcClient(
                host = dev.antigravity.shared.model.RemoteHostInstance(
                    instanceId = hostUuid,
                    hostname = "demo-mac",
                    endpointUrl = "https://antigravity.google.com",
                    channel = dev.antigravity.shared.model.RemoteConnectionChannel.CLOUD_RELAY,
                ),
                csrfToken = "",
                sessionCookie = "SAPISID=test; __Secure-1PAPISID=test",
                authUser = "0",
                resolvedInstanceUuid = hostUuid,
                relayApiKey = validKey,
                httpClientOverride = HttpClient(engine),
            )
            try {
                // 1. Google-returned HTTP 503 must NOT trigger a healthy unary HTTP/2 pool reset.
                val resetsBefore = client.unaryPoolResetCount
                runCatching { client.fetchUserProfile(instanceUuidOverride = hostUuid) }
                assertEquals(
                    resetsBefore,
                    client.unaryPoolResetCount,
                    "HTTP 503 returned by Google must not tear down the healthy phone<->Google HTTP/2 pool",
                )

                // 2. Saturate both Cloud Relay read permits (2 slow GetCascadeTrajectorySteps reads).
                val r1 = async {
                    runCatching {
                        client.fetchTrajectoryStepsProtobuf(cascadeId = "cas-slow-1", startIndex = 0, instanceUuidOverride = hostUuid)
                    }
                }
                val r2 = async {
                    runCatching {
                        client.fetchTrajectoryStepsProtobuf(cascadeId = "cas-slow-2", startIndex = 0, instanceUuidOverride = hostUuid)
                    }
                }
                withTimeout(3_000L) { readsStarted.await() }

                // P0 interactive write (SendUserCascadeMessage) MUST bypass the saturated 2-permit read semaphore!
                withTimeout(2_000L) {
                    client.sendUserCascadeMessage(
                        cascadeId = "cas-p0-write",
                        message = "priority message",
                        instanceUuidOverride = hostUuid,
                    )
                }
                holdReads.complete(Unit)
                r1.await()
                r2.await()
            } finally {
                client.close()
            }
        }
    }
}
