package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.NetworkReachabilityStatus
import dev.antigravity.shared.platform.PowerStateProviding
import dev.antigravity.shared.protocol.AdaptiveNetworkQualityTracker
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.JsonStepAndSummaryDecoder
import dev.antigravity.shared.protocol.NetworkQualityTier
import dev.antigravity.shared.protocol.currentTimeMillis
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

class AdaptiveNetworkSmartPreloadTest {

    private class MutablePowerStateProvider(
        override var isLowPowerModeEnabled: Boolean = false,
        override var isThermalThrottled: Boolean = false,
        override var isMemoryUnderPressure: Boolean = false,
    ) : PowerStateProviding

    private fun encodeConnectFrame(flags: Int, payload: ByteArray): ByteArray {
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

    private fun buildStreamFrame(cascadeId: String, totalLength: Int, start: Int, end: Int): ByteArray {
        val s = start.coerceIn(0, totalLength)
        val e = end.coerceIn(s, totalLength)
        val indices = (s until e).toList()
        val stepsJson = indices.joinToString(",") { idx ->
            """{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Step #$idx"}}"""
        }
        val frameJson = """{"update":{"conversationId":"$cascadeId","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[${indices.joinToString(",")}],"steps":[$stepsJson],"totalLength":$totalLength}}}}"""
        return encodeConnectFrame(0, frameJson.encodeToByteArray()) + encodeConnectFrame(2, "{}".encodeToByteArray())
    }

    private fun parseBounds(rawBytes: ByteArray): Pair<Int?, Int?> {
        val text = if (rawBytes.size >= 5 && rawBytes[0].toInt() in 0..3) {
            val len = ((rawBytes[1].toInt() and 0xFF) shl 24) or
                ((rawBytes[2].toInt() and 0xFF) shl 16) or
                ((rawBytes[3].toInt() and 0xFF) shl 8) or
                (rawBytes[4].toInt() and 0xFF)
            if (5 + len <= rawBytes.size) rawBytes.copyOfRange(5, 5 + len).decodeToString() else rawBytes.decodeToString()
        } else {
            rawBytes.decodeToString()
        }
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null to null
        val bounds = root["initialStepsPageBounds"]?.jsonObject ?: return null to null
        return bounds["startIndex"]?.jsonPrimitive?.intOrNull to bounds["endIndexExclusive"]?.jsonPrimitive?.intOrNull
    }

    @Test
    fun testFiveNetworkQualityTiersAndByteBudgetWindowScaling() {
        var nowMs = 1_000_000L
        val tracker = AdaptiveNetworkQualityTracker(clockMs = { nowMs })

        // 1. EXCELLENT_WIFI (fast RTT <= 350ms)
        tracker.recordControlRttSample(120L)
        val excellent = tracker.classify(isReachable = true, isExpensiveOrCellular = false, isConstrainedLowData = false, nowMs = nowMs)
        assertEquals(NetworkQualityTier.EXCELLENT_WIFI, excellent.tier)
        assertEquals(100, excellent.initialWindowSteps)
        assertEquals(120, excellent.historyPageSteps)
        assertEquals(30, excellent.completedUnreadPreloadSteps)
        assertEquals(20, excellent.runningPreloadSteps)
        assertEquals(8, excellent.maxPreloadCandidates)
        assertEquals(15_000L, excellent.runningMinRefreshIntervalMs)
        assertTrue(excellent.allowBackgroundPreload)

        // 2. CELLULAR_5G
        val cellular = tracker.classify(isReachable = true, isExpensiveOrCellular = true, isConstrainedLowData = false, nowMs = nowMs)
        assertEquals(NetworkQualityTier.CELLULAR_5G, cellular.tier)
        assertEquals(60, cellular.initialWindowSteps)
        assertEquals(60, cellular.historyPageSteps)
        assertEquals(12, cellular.completedUnreadPreloadSteps)
        assertEquals(8, cellular.runningPreloadSteps)
        assertEquals(2, cellular.maxPreloadCandidates)
        assertEquals(60_000L, cellular.runningMinRefreshIntervalMs)
        assertTrue(cellular.allowBackgroundPreload)

        // 3. NORMAL_WIFI (RTT 600ms)
        repeat(6) { tracker.recordControlRttSample(650L) }
        val normalWifi = tracker.classify(isReachable = true, isExpensiveOrCellular = false, isConstrainedLowData = false, nowMs = nowMs)
        assertEquals(NetworkQualityTier.NORMAL_WIFI, normalWifi.tier)
        assertEquals(80, normalWifi.initialWindowSteps)
        assertEquals(90, normalWifi.historyPageSteps)
        assertEquals(20, normalWifi.completedUnreadPreloadSteps)
        assertEquals(15, normalWifi.runningPreloadSteps)
        assertEquals(5, normalWifi.maxPreloadCandidates)
        assertEquals(30_000L, normalWifi.runningMinRefreshIntervalMs)

        // 4. WEAK (Low Data Mode pauses preload completely)
        val lowData = tracker.classify(isReachable = true, isExpensiveOrCellular = false, isConstrainedLowData = true, nowMs = nowMs)
        assertEquals(NetworkQualityTier.WEAK, lowData.tier)
        assertEquals(15, lowData.initialWindowSteps)
        assertEquals(10, lowData.historyPageSteps)
        assertFalse(lowData.allowBackgroundPreload)

        // 5. VERY_WEAK (tunnel degraded or high RTT >= 2500ms)
        tracker.recordTunnelDegraded(nowMs)
        val veryWeak = tracker.classify(isReachable = true, isExpensiveOrCellular = false, isConstrainedLowData = false, nowMs = nowMs)
        assertEquals(NetworkQualityTier.VERY_WEAK, veryWeak.tier)
        assertEquals(8, veryWeak.initialWindowSteps)
        assertEquals(5, veryWeak.historyPageSteps)
        assertFalse(veryWeak.allowBackgroundPreload)

        // 6. Media-heavy steps dynamically shrink preload window & enforce 60s rolling byte cap
        nowMs += 30_000L // past tunnel degraded window
        repeat(10) { tracker.recordPayloadBytesPerStep(payloadBytes = 512_000L, stepCount = 10) } // ~51 KB/step
        val shrunk = tracker.effectiveStepWindow(requestedSteps = 20, budget = normalWifi, isPreload = true)
        assertTrue(shrunk in 5..12, "heavy 51KB/step chat must shrink 20-step preload window under 512KB cap, got $shrunk")

        // Exhaust 3MB/min budget -> blocks further preload until 60s window expires
        tracker.recordPreloadBytes(normalWifi.perMinutePreloadMaxBytes, nowMs)
        assertFalse(tracker.canAffordPreload(stepCount = 5, budget = normalWifi, nowMs = nowMs))
        nowMs += 61_000L
        assertTrue(tracker.canAffordPreload(stepCount = 5, budget = normalWifi, nowMs = nowMs))
    }

    @Test
    fun testCompletedUnreadLarge3701ChatPreloadsBoundedTailOnceAndPreservesUnreadState() = runTest {
        withContext(Dispatchers.Default) {
            val cidCompletedUnread = "cas-3701-completed-unread"
            val cidArchived = "cas-archived-skip"
            val totalSteps = 3701
            val reqMutex = Mutex()
            val requestedSlices = mutableListOf<Pair<String, Pair<Int?, Int?>>>()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond("""{"workspaceInfos":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    path.endsWith("/GetAllCascadeTrajectories") -> respond("""{"trajectorySummaries":{}}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    path.endsWith("/StreamAgentStateUpdates") -> {
                        val text = bytes.decodeToString()
                        val targetCid = if (text.contains(cidArchived)) cidArchived else cidCompletedUnread
                        val bounds = parseBounds(bytes)
                        reqMutex.withLock { requestedSlices.add(targetCid to bounds) }
                        val s = (bounds.first ?: 0).coerceAtLeast(0)
                        val e = (bounds.second ?: totalSteps).coerceAtMost(totalSteps)
                        respond(
                            content = buildStreamFrame(targetCid, totalSteps, s, e),
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/connect+json"),
                        )
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val power = MutablePowerStateProvider()
            val coordinator = AntigravityCoreCoordinator(
                projectionStorage = InMemoryProjectionStorage(),
                preferencesStore = InMemoryPreferencesStore(),
                secretStore = InMemorySecretStore(),
                powerStateProvider = power,
                autoPreloadConversations = true,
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
                coordinator.connectDirectLan("http://127.0.0.1:42120", "csrf-smart-preload", "demo-mac", startSummaryStream = false)
                coordinator.conversationSyncStore.seedFixtureData(
                    workspaces = emptyList(),
                    projects = emptyList(),
                    summaries = listOf(
                        CascadeSummary(
                            cascadeId = cidCompletedUnread,
                            title = "Large Completed Unread Session",
                            projectSlug = "demo",
                            workspaceUri = "file:///Users/dev/demo",
                            status = CortexStepStatus.DONE,
                            stepCount = totalSteps,
                            updatedAtEpochMs = 1_750_000_000_000L,
                            isUnread = true,
                            hasResolvedTitle = true,
                        ),
                        CascadeSummary(
                            cascadeId = cidArchived,
                            title = "Archived Session",
                            projectSlug = "demo",
                            workspaceUri = "file:///Users/dev/demo",
                            status = CortexStepStatus.DONE,
                            stepCount = 20,
                            updatedAtEpochMs = 1_750_000_000_000L,
                            isArchived = true,
                            hasResolvedTitle = true,
                        ),
                    ),
                )

                // Phase 6: Thermal throttling, memory pressure, UI busy, or cold-start settling blocks preload.
                power.isThermalThrottled = true
                assertFalse(coordinator.isDeviceResourceIdleForPreload())
                coordinator.scheduleConversationPreload()
                delay(100)
                assertTrue(reqMutex.withLock { requestedSlices.isEmpty() }, "thermal throttling must block background preload")

                power.isThermalThrottled = false
                power.isMemoryUnderPressure = true
                assertFalse(coordinator.isDeviceResourceIdleForPreload())
                power.isMemoryUnderPressure = false
                coordinator.setUiBusyForPreload(true)
                assertFalse(coordinator.isDeviceResourceIdleForPreload())
                coordinator.setUiBusyForPreload(false)
                coordinator.markColdStartSettling(5_000L)
                assertFalse(coordinator.isDeviceResourceIdleForPreload())
                coordinator.coldStartSettlingUntilMs = 0L
                assertTrue(coordinator.isDeviceResourceIdleForPreload())

                // Now idle: schedule preload -> 3,701-step Completed+Unread chat preloads ONLY bounded tail [3671, 3701)!
                coordinator.scheduleConversationPreload()
                for (i in 0 until 80) {
                    if (reqMutex.withLock { requestedSlices.isNotEmpty() }) break
                    delay(25)
                }
                delay(80)
                val firstPass = reqMutex.withLock { requestedSlices.toList() }
                assertEquals(1, firstPass.size, "only the Completed+Unread chat must preload (archived skipped)")
                assertEquals(cidCompletedUnread, firstPass[0].first)
                assertEquals(3671 to 3701, firstPass[0].second, "must preload bounded 30-step tail [3671, 3701), NEVER 0..3701")

                // Unread status MUST remain preserved!
                val summaryAfter = coordinator.syncState.value.summaries.first { it.cascadeId == cidCompletedUnread }
                assertTrue(summaryAfter.isUnread, "smart preload must NEVER mark a Completed+Unread chat as read")

                // Second schedule for the exact same completed version must NOT re-download!
                coordinator.scheduleConversationPreload()
                delay(120)
                assertEquals(1, reqMutex.withLock { requestedSlices.size }, "same completed version must only preload once")
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun testAdaptiveEarlierHistoryPageScalesWithCellularAndLowDataTiers() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-adaptive-page-tier"
            val totalSteps = 500
            val reqMutex = Mutex()
            val requestedRanges = mutableListOf<Pair<Int?, Int?>>()

            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond("""{"workspaceInfos":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    path.endsWith("/GetAllCascadeTrajectories") -> respond("""{"trajectorySummaries":{}}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    path.endsWith("/StreamAgentStateUpdates") -> {
                        val bounds = parseBounds(bytes)
                        reqMutex.withLock { requestedRanges.add(bounds) }
                        val s = (bounds.first ?: 0).coerceAtLeast(0)
                        val e = (bounds.second ?: totalSteps).coerceAtMost(totalSteps)
                        respond(
                            content = buildStreamFrame(cid, totalSteps, s, e),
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
                coordinator.connectDirectLan("http://127.0.0.1:42121", "csrf-tier-page", "demo-mac", startSummaryStream = false)
                val tail = (450 until 500).map { idx ->
                    CascadeStep(cid, idx, CortexStepType.PLANNER_RESPONSE, CortexStepStatus.DONE)
                }
                coordinator.chatStore.seedCachedSteps(cid, tail)
                coordinator.chatStore.setActiveCascade(cid)

                // Cellular 5G -> adaptive page size = 60 -> requests [390, 450)
                coordinator.connectionStore.onNetworkStatusChanged(
                    NetworkReachabilityStatus.Satisfied(
                        interfaceFingerprint = "cell-5g",
                        isExpensive = true,
                        isConstrained = false,
                    ),
                )
                val pCell = coordinator.loadEarlierHistoryPage(cid, beforeStepIndex = 450, pageSize = 0, knownStepCount = totalSteps)
                assertEquals(390, pCell.first().stepIndex)

                // Low Data Mode (WEAK) -> adaptive page size = 10 -> requests [380, 390)
                coordinator.connectionStore.onNetworkStatusChanged(
                    NetworkReachabilityStatus.Satisfied(
                        interfaceFingerprint = "cell-lowdata",
                        isExpensive = true,
                        isConstrained = true,
                    ),
                )
                val pWeak = coordinator.loadEarlierHistoryPage(cid, beforeStepIndex = 390, pageSize = 0, knownStepCount = totalSteps)
                assertEquals(380, pWeak.first().stepIndex)

                assertEquals(
                    listOf(390 to 450, 380 to 390),
                    reqMutex.withLock { requestedRanges.toList() },
                )
            } finally {
                coordinator.close()
            }
        }
    }

    /**
     * Reads something at a round trip of [rttMs]. A request the connect left running may be measured in between, and one
     * of 1 ms pulls the average out of the slow tiers. Then the samples and the read are done again.
     */
    private suspend fun <T> AntigravityKmpRpcClient.readAtRtt(rttMs: Long, samples: Int, read: suspend () -> T): T {
        repeat(100) {
            val before = networkQualityTracker.controlRttSampleCount()
            repeat(samples) { recordTestEwmaSampleMs(rttMs) }
            val value = read()
            if (networkQualityTracker.controlRttSampleCount() == before + samples) return value
            delay(10L)
        }
        fail("Other requests were measured between the samples 100 times in a row")
    }

    @Test
    fun viewportHistoryPageSizeNeverShrinksFastWifiBelowTierBudgetAndStillWidensProcessOnlyPrefix() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-viewport-page-size"
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond("""{"workspaceInfos":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    path.endsWith("/GetAllCascadeTrajectories") -> respond("""{"trajectorySummaries":{}}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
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
                coordinator.connectDirectLan("http://127.0.0.1:42122", "csrf-vp", "demo-mac", startSummaryStream = false)
                val client = coordinator.connectionStore.activeClient()!!
                // Seed readable tail steps [500, 560) — normal chat where first step is readable.
                val readableTail = (500 until 560).map { idx ->
                    CascadeStep(
                        cascadeId = cid,
                        stepIndex = idx,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = dev.antigravity.shared.model.PlannerResponsePayload(response = "Reply #$idx"),
                    )
                }
                coordinator.chatStore.seedCachedSteps(cid, readableTail)
                coordinator.chatStore.setActiveCascade(cid)

                // EXCELLENT_WIFI (fast mock RTT) -> must preserve full 120-step budget (NEVER shrink to 30!).
                for (speculative in listOf(false, true)) {
                    assertEquals(120, client.readAtRtt(40L, samples = 6) { coordinator.viewportHistoryPageSize(cid, before = 500, speculative) })
                }

                // NORMAL_WIFI (slower Wi-Fi RTT) -> must preserve full 90-step budget!
                for (speculative in listOf(false, true)) {
                    assertEquals(90, client.readAtRtt(750L, samples = 16) { coordinator.viewportHistoryPageSize(cid, before = 500, speculative) })
                }

                // Promote back to EXCELLENT_WIFI and verify sparse process-only leading band widens > 120!
                val cidSparse = "cas-viewport-page-size-sparse"
                val processOnlyBand = (500 until 700).map { idx ->
                    CascadeStep(
                        cascadeId = cidSparse,
                        stepIndex = idx,
                        type = CortexStepType.VIEW_FILE,
                        status = CortexStepStatus.DONE,
                    )
                }
                coordinator.chatStore.seedCachedSteps(cidSparse, processOnlyBand)
                coordinator.chatStore.setActiveCascade(cidSparse)
                val widened = client.readAtRtt(40L, samples = 16) {
                    coordinator.viewportHistoryPageSize(cidSparse, before = 500, speculative = false)
                }
                assertTrue(
                    widened > 120,
                    "Process-only leading edge must widen beyond 120-step EXCELLENT_WIFI baseline, got $widened",
                )

                // WEAK tier (1400ms on Direct LAN): explicit sparse-band load still widens past 10 up to <= 30.
                val weakWidened = client.readAtRtt(1_400L, samples = 20) {
                    coordinator.viewportHistoryPageSize(cidSparse, before = 500, speculative = false)
                }
                assertTrue(
                    weakWidened in 11..30,
                    "Explicit WEAK load across sparse process-only band should widen into 11..30, got $weakWidened",
                )

                // History browsing pauses background drawer preloads.
                repeat(20) { client.recordTestEwmaSampleMs(40L) }
                coordinator.coldStartSettlingUntilMs = 0L
                coordinator.setHistoryBrowsingActiveForPreload(true)
                assertEquals(false, coordinator.isDeviceResourceIdleForPreload())
                coordinator.setHistoryBrowsingActiveForPreload(false)
                assertEquals(true, coordinator.isDeviceResourceIdleForPreload())
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun cloudRelayClassificationUsesRelayCalibratedThresholdsWhileLanRemainsStrict() {
        val tracker = AdaptiveNetworkQualityTracker()
        repeat(8) { tracker.recordControlRttSample(rttMs = 650L, targetId = "relay-host") }
        val relayExcellent = tracker.classifyForTarget(
            targetId = "relay-host",
            isReachable = true,
            isExpensiveOrCellular = false,
            isConstrainedLowData = false,
            isCloudRelay = true,
        )
        assertEquals(NetworkQualityTier.EXCELLENT_WIFI, relayExcellent.tier)
        assertEquals(2, relayExcellent.adjacentPagePrefetchDepth)

        val lanAt650 = tracker.classifyForTarget(
            targetId = "relay-host",
            isReachable = true,
            isExpensiveOrCellular = false,
            isConstrainedLowData = false,
            isCloudRelay = false,
        )
        assertEquals(NetworkQualityTier.NORMAL_WIFI, lanAt650.tier)

        repeat(16) { tracker.recordControlRttSample(rttMs = 1_500L, targetId = "relay-host") }
        val relayNormal = tracker.classifyForTarget(
            targetId = "relay-host",
            isReachable = true,
            isExpensiveOrCellular = false,
            isConstrainedLowData = false,
            isCloudRelay = true,
        )
        assertEquals(NetworkQualityTier.NORMAL_WIFI, relayNormal.tier)
        assertEquals(1, relayNormal.adjacentPagePrefetchDepth)

        val lanAt1500 = tracker.classifyForTarget(
            targetId = "relay-host",
            isReachable = true,
            isExpensiveOrCellular = false,
            isConstrainedLowData = false,
            isCloudRelay = false,
        )
        assertEquals(NetworkQualityTier.WEAK, lanAt1500.tier)
        assertEquals(0, lanAt1500.adjacentPagePrefetchDepth)

        repeat(20) { tracker.recordControlRttSample(rttMs = 2_700L, targetId = "relay-host") }
        val relayWeak = tracker.classifyForTarget(
            targetId = "relay-host",
            isReachable = true,
            isExpensiveOrCellular = false,
            isConstrainedLowData = false,
            isCloudRelay = true,
        )
        assertEquals(NetworkQualityTier.WEAK, relayWeak.tier)
        assertEquals(0, relayWeak.adjacentPagePrefetchDepth)
    }

    @Test
    fun testRecoveryQuietWindowDefersAndAutoReschedulesUnreadPreload() = runTest {
        withContext(Dispatchers.Default) {
            val cidUnread = "cas-kmp-quiet-unread"
            val totalSteps = 40
            val reqMutex = Mutex()
            val requestedSlices = mutableListOf<Pair<String, Pair<Int?, Int?>>>()
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond("""{"workspaceInfos":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    path.endsWith("/GetAllCascadeTrajectories") -> respond("""{"trajectorySummaries":{}}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    path.endsWith("/StreamAgentStateUpdates") -> {
                        val bounds = parseBounds(bytes)
                        reqMutex.withLock { requestedSlices.add(cidUnread to bounds) }
                        val s = (bounds.first ?: 0).coerceAtLeast(0)
                        val e = (bounds.second ?: totalSteps).coerceAtMost(totalSteps)
                        respond(
                            content = buildStreamFrame(cidUnread, totalSteps, s, e),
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
                powerStateProvider = MutablePowerStateProvider(),
                autoPreloadConversations = true,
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
                coordinator.connectDirectLan("http://127.0.0.1:42121", "csrf-quiet", "demo-mac", startSummaryStream = false)
                val client = coordinator.connectionStore.activeClient()!!
                repeat(12) { client.recordTestEwmaSampleMs(40L) }
                coordinator.coldStartSettlingUntilMs = 0L
                coordinator.conversationSyncStore.seedFixtureData(
                    workspaces = emptyList(),
                    projects = emptyList(),
                    summaries = listOf(
                        CascadeSummary(
                            cascadeId = cidUnread,
                            title = "Unread after quiet window",
                            projectSlug = "demo",
                            workspaceUri = "file:///Users/dev/demo",
                            status = CortexStepStatus.DONE,
                            stepCount = totalSteps,
                            updatedAtEpochMs = 1_750_000_500_000L,
                            isUnread = true,
                            hasResolvedTitle = true,
                        )
                    ),
                )

                // Set a short recovery quiet window and schedule preload during it.
                coordinator.recoveryPreloadQuietUntilMs = currentTimeMillis() + 120L
                coordinator.scheduleConversationPreload()
                delay(50)
                assertTrue(
                    reqMutex.withLock { requestedSlices.isEmpty() },
                    "Preload must stay quiet while recoveryPreloadQuietUntilMs is active",
                )

                // Must automatically wake up and preload once the quiet window ends.
                for (i in 0 until 80) {
                    if (reqMutex.withLock { requestedSlices.any { it.first == cidUnread } }) break
                    delay(25)
                }
                assertTrue(
                    reqMutex.withLock { requestedSlices.any { it.first == cidUnread } },
                    "Deferred preload timer must automatically preload P1 unread session after quiet window",
                )
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun testPrioritizeConversationPreloadsIncludesLargeAndStaleCachedUnread() = runTest {
        withContext(Dispatchers.Default) {
            val cidLarge = "cas-kmp-large-unread"
            val totalSteps = 260
            val reqMutex = Mutex()
            val requestedSlices = mutableListOf<Pair<String, Pair<Int?, Int?>>>()
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond("""{"workspaceInfos":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    path.endsWith("/GetAllCascadeTrajectories") -> respond("""{"trajectorySummaries":{}}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    path.endsWith("/StreamAgentStateUpdates") -> {
                        val bounds = parseBounds(bytes)
                        reqMutex.withLock { requestedSlices.add(cidLarge to bounds) }
                        val s = (bounds.first ?: 0).coerceAtLeast(0)
                        val e = (bounds.second ?: totalSteps).coerceAtMost(totalSteps)
                        respond(
                            content = buildStreamFrame(cidLarge, totalSteps, s, e),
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
                powerStateProvider = MutablePowerStateProvider(),
                autoPreloadConversations = true,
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
                coordinator.connectDirectLan("http://127.0.0.1:42122", "csrf-large", "demo-mac", startSummaryStream = false)
                val client = coordinator.connectionStore.activeClient()!!
                repeat(12) { client.recordTestEwmaSampleMs(40L) }
                coordinator.coldStartSettlingUntilMs = 0L
                coordinator.recoveryPreloadQuietUntilMs = 0L

                // Seed stale earlier steps (extent 15 < summary stepCount 260).
                coordinator.chatStore.seedCachedSteps(
                    cidLarge,
                    listOf(
                        CascadeStep(
                            cascadeId = cidLarge,
                            stepIndex = 14,
                            type = CortexStepType.PLANNER_RESPONSE,
                            status = CortexStepStatus.DONE,
                        )
                    ),
                )
                coordinator.conversationSyncStore.seedFixtureData(
                    workspaces = emptyList(),
                    projects = emptyList(),
                    summaries = listOf(
                        CascadeSummary(
                            cascadeId = cidLarge,
                            title = "Large unread chat",
                            projectSlug = "demo",
                            workspaceUri = "file:///Users/dev/demo",
                            status = CortexStepStatus.DONE,
                            stepCount = totalSteps,
                            updatedAtEpochMs = 1_750_000_900_000L,
                            isUnread = true,
                            hasResolvedTitle = true,
                        )
                    ),
                )

                coordinator.prioritizeConversationPreloads(listOf(cidLarge))
                for (i in 0 until 80) {
                    if (reqMutex.withLock { requestedSlices.any { it.first == cidLarge } }) break
                    delay(25)
                }
                val fetched = reqMutex.withLock { requestedSlices.firstOrNull { it.first == cidLarge } }
                assertTrue(fetched != null, "Visible large/stale-cached unread conversation must be prioritized for bounded tail preload")
                assertEquals(230 to 260, fetched.second, "Must preload bounded 30-step tail [230, 260)")
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun testLiveSummaryStreamBecomingUnreadTriggersPriorityPreload() = runTest {
        withContext(Dispatchers.Default) {
            val cidStreamUnread = "cas-kmp-stream-unread"
            val totalSteps = 48
            val reqMutex = Mutex()
            val requestedSlices = mutableListOf<Pair<String, Pair<Int?, Int?>>>()
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/GetWorkspaceInfos") -> respond("""{"workspaceInfos":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    path.endsWith("/GetAllCascadeTrajectories") -> respond("""{"trajectorySummaries":{}}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    path.endsWith("/StreamAgentStateUpdates") -> {
                        val bounds = parseBounds(bytes)
                        reqMutex.withLock { requestedSlices.add(cidStreamUnread to bounds) }
                        val s = (bounds.first ?: 0).coerceAtLeast(0)
                        val e = (bounds.second ?: totalSteps).coerceAtMost(totalSteps)
                        respond(
                            content = buildStreamFrame(cidStreamUnread, totalSteps, s, e),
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
                powerStateProvider = MutablePowerStateProvider(),
                autoPreloadConversations = true,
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
                coordinator.connectDirectLan("http://127.0.0.1:42123", "csrf-stream", "demo-mac", startSummaryStream = false)
                val client = coordinator.connectionStore.activeClient()!!
                repeat(12) { client.recordTestEwmaSampleMs(40L) }
                coordinator.coldStartSettlingUntilMs = 0L
                coordinator.recoveryPreloadQuietUntilMs = 0L

                coordinator.conversationSyncStore.seedFixtureData(
                    workspaces = emptyList(),
                    projects = emptyList(),
                    summaries = listOf(
                        CascadeSummary(
                            cascadeId = cidStreamUnread,
                            title = "Idle read chat",
                            projectSlug = "demo",
                            workspaceUri = "file:///Users/dev/demo",
                            status = CortexStepStatus.DONE,
                            stepCount = 12,
                            updatedAtEpochMs = 1_750_000_100_000L,
                            isUnread = false,
                            hasResolvedTitle = true,
                        )
                    ),
                )

                // Deliver a live stream update that stays DONE but advances stepCount & flips isUnread -> true.
                coordinator.conversationSyncStore.applyStreamEvent(
                    JsonStepAndSummaryDecoder.JetboxDecodedEvent(
                        summaries = listOf(
                            CascadeSummary(
                                cascadeId = cidStreamUnread,
                                title = "Idle read chat",
                                projectSlug = "demo",
                                workspaceUri = "file:///Users/dev/demo",
                                status = CortexStepStatus.DONE,
                                stepCount = totalSteps,
                                updatedAtEpochMs = 1_750_000_200_000L,
                                isUnread = true,
                                hasResolvedTitle = true,
                            )
                        )
                    )
                )

                for (i in 0 until 80) {
                    if (reqMutex.withLock { requestedSlices.any { it.first == cidStreamUnread } }) break
                    delay(25)
                }
                assertTrue(
                    reqMutex.withLock { requestedSlices.any { it.first == cidStreamUnread } },
                    "Live summary stream delta flipping a non-active chat to unread must trigger automatic P1 preload",
                )
            } finally {
                coordinator.close()
            }
        }
    }
}
