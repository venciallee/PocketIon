package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.StepInterval
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.ConnectEnvelope
import dev.antigravity.shared.protocol.ConnectEnvelopeFlags
import dev.antigravity.shared.protocol.NetworkQualityTier
import dev.antigravity.shared.protocol.ProtobufStepCodec
import dev.antigravity.shared.protocol.ReadRequestCoordinator
import dev.antigravity.shared.protocol.ReadRequestPriority
import dev.antigravity.shared.protocol.ScheduledTaskDescriptor
import dev.antigravity.shared.protocol.SchedulerTaskIntent
import dev.antigravity.shared.protocol.UnifiedTaskNetworkScheduler
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Deterministic, controllable-clock unit & integration tests for Phase 2 shared history paging:
 * - Strict 3-unit separation (server steps vs local display items vs viewport heights)
 * - Per-(channel, host, tier) P90 latency tracker with isolated failure/cancel counters
 * - Clamped remote prefetch threshold `clamp(v * prepTime, 0.75*H, 4*H)`, hysteresis, zero-velocity safety
 * - 3,701 & 10,000 step exact range progression `[3601,3651)` -> `[3551,3601)`
 * - Stop-no-sweep, last partial page, disjoint cache hole interval subtraction
 * - Idle + scroll + manual concurrent dedup & priority promotion
 * - Rapid reversal cancellation preserving shared explicit P1 consumers
 * - Network / power / thermal / memory / circuit-breaker / offline budgets
 * - Failed boundary pause & recovery, stale generation/version rejection
 * - Server ignoring range (`initialStepsPageBounds` & legacy `stepOffset`) + unknown-total refusal
 * - Cache-only speculative prefetch vs separate controlled reveal
 */
class ChatHistoryPagingPolicyAndEngineTest {
    @Test
    fun expandsOnlyCompleteHiddenBandsAndStopsAtMessagesAndHoles() {
        assertEquals(15, ChatViewportHistory.expansion(10, 10))
        assertEquals(25, ChatViewportHistory.expansion(50, 24))
        assertEquals(50, ChatViewportHistory.expansion(50, 25))
        assertEquals(100, ChatViewportHistory.expansion(50, 50))
        assertEquals(200, ChatViewportHistory.expansion(100, 100))
        assertEquals(400, ChatViewportHistory.expansion(3701, 200))
        val steps = makeSteps("demo", 501 until 841)
        val process = steps.map { it.copy(plannerResponse = null) }
        assertEquals(501, ChatViewportHistory.processOnlyPrefix(process, 531, 400))
        assertEquals(null, ChatViewportHistory.processOnlyPrefix(steps, 531, 400))
        assertEquals(null, ChatViewportHistory.processOnlyPrefix(process, 531, 30))
        assertEquals(null, ChatViewportHistory.processOnlyPrefix(process.filterNot { it.stepIndex == 510 }, 531, 400))
        assertEquals(400, ChatViewportHistory.olderPageSize(process, 501, 30))
        assertEquals(50, ChatViewportHistory.olderPageSize(steps, 501, 30))
        assertEquals(50, ChatViewportHistory.olderPageSize(process.drop(1).take(1) + process.drop(3), 502, 30))
        assertEquals(30, ChatViewportHistory.olderPageSize(process, 499, 30))
    }

    @Test
    fun olderPageSizeBridgesContiguousCachedProcessPrefixAndStopsAtMessagesOrHoles() {
        assertEquals(600, ChatHistoryPagingConstants.PROCESS_SPAN_SEARCH_BUDGET_STEPS)
        assertEquals(3, ChatHistoryPagingConstants.MAX_PROCESS_SPAN_FOLLOW_UP_PAGES)

        val loaded = (406 until 486).map { idx ->
            CascadeStep(
                cascadeId = "demo-22m",
                stepIndex = idx,
                type = if (idx == 482) CortexStepType.PLANNER_RESPONSE else CortexStepType.RUN_COMMAND,
                status = CortexStepStatus.DONE,
                plannerResponse = if (idx == 482) PlannerResponsePayload(response = "Latest reply") else null,
            )
        }
        val cached = (316 until 406).map { idx ->
            CascadeStep(
                cascadeId = "demo-22m",
                stepIndex = idx,
                type = CortexStepType.RUN_COMMAND,
                status = CortexStepStatus.DONE,
            )
        }
        // 90 contiguous cached process steps + 76 loaded process steps = 166 hidden -> expands to 200.
        assertEquals(200, ChatViewportHistory.olderPageSize(loaded, cached, before = 316, fallback = 90))

        // Readable body inside cached range stops hidden scan at 24 steps -> expansion stays at 50 (< 90 base).
        val cachedWithMessage = cached.map { step ->
            if (step.stepIndex == 340) step.copy(type = CortexStepType.USER_INPUT, userInput = "Earlier prompt")
            else step
        }
        assertEquals(50, ChatViewportHistory.olderPageSize(loaded, cachedWithMessage, before = 316, fallback = 90))

        // Hole inside cached bridge refuses to widen and returns fallback.
        val cachedWithHole = cached.filterNot { it.stepIndex == 360 }
        assertEquals(90, ChatViewportHistory.olderPageSize(loaded, cachedWithHole, before = 316, fallback = 90))
    }

    @Test
    fun detectsProcessOnlyInitialTailAndExplicitLoadEarlierPillEligibility() {
        assertFalse(ChatViewportHistory.needsProcessOnlyInitialBackfill(emptyList()))

        val fromZeroProcess = makeSteps("demo", 0 until 20).map { it.copy(plannerResponse = null) }
        assertFalse(ChatViewportHistory.needsProcessOnlyInitialBackfill(fromZeroProcess))

        val processOnlyTail = makeSteps("demo", 319 until 419).map { it.copy(plannerResponse = null) }
        assertTrue(ChatViewportHistory.needsProcessOnlyInitialBackfill(processOnlyTail))

        val tailWithReadablePrompt = listOf(
            CascadeStep(
                cascadeId = "demo",
                stepIndex = 201,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Fix the paging deadlock",
            ),
        ) + processOnlyTail
        assertFalse(ChatViewportHistory.needsProcessOnlyInitialBackfill(tailWithReadablePrompt))

        // Explicit Load Earlier pill shows on short/unscrollable or process-only lists, hidden on tall scrollable chats.
        assertFalse(
            ChatViewportHistory.shouldOfferExplicitLoadEarlierPill(
                hasUnloadedServerHistoryPrefix = false,
                hasReadableBody = false,
                visibleDisplayItemCount = 1,
                isContentScrollable = false,
            ),
        )
        assertTrue(
            ChatViewportHistory.shouldOfferExplicitLoadEarlierPill(
                hasUnloadedServerHistoryPrefix = true,
                hasReadableBody = false,
                visibleDisplayItemCount = 1,
                isContentScrollable = false,
            ),
        )
        assertTrue(
            ChatViewportHistory.shouldOfferExplicitLoadEarlierPill(
                hasUnloadedServerHistoryPrefix = true,
                hasReadableBody = true,
                visibleDisplayItemCount = 2,
                isContentScrollable = false,
            ),
        )
        assertFalse(
            ChatViewportHistory.shouldOfferExplicitLoadEarlierPill(
                hasUnloadedServerHistoryPrefix = true,
                hasReadableBody = true,
                visibleDisplayItemCount = 12,
                isContentScrollable = true,
            ),
        )
    }


    private class FakeMonotonicClock(var nowMs: Long = 10_000L) {
        fun advanceBy(deltaMs: Long) {
            nowMs += deltaMs
        }
    }

    private fun makeSteps(cascadeId: String, indices: IntRange, label: String = "Step"): List<CascadeStep> =
        indices.map { idx ->
            CascadeStep(
                cascadeId = cascadeId,
                stepIndex = idx,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                plannerResponse = PlannerResponsePayload(response = "$label #$idx"),
            )
        }

    private fun defaultScope(
        cascadeId: String = "cas-3701",
        channel: String = "cloud-relay",
        hostId: String = "host-demo-1",
        generation: Long = 1L,
        dataVersion: Long = 1L,
    ): ChatPagingScopeKey = ChatPagingScopeKey(
        accountKey = "acct-demo",
        channel = channel,
        hostId = hostId,
        cascadeId = cascadeId,
        connectionGeneration = generation,
        dataVersion = dataVersion,
    )

    private fun healthyWifiEnv(
        tier: NetworkQualityTier = NetworkQualityTier.EXCELLENT_WIFI,
        pageSteps: Int = 50,
    ): ChatPagingEnvironmentState = ChatPagingEnvironmentState(
        networkTier = tier,
        adjacentPagePrefetchDepth = 1,
        recommendedRemotePageSteps = pageSteps,
        isNetworkReachable = true,
        isLowPowerMode = false,
        isThermalThrottled = false,
        isMemoryUnderPressure = false,
        isCircuitBreakerOpen = false,
        enableSpeculativePreload = true,
        isCascadeStreaming = false,
        isCloudSession = false,
        isVerificationMode = false,
        isAppInForeground = true,
    )

    private class FakePagingTransport(
        var scope: ChatPagingScopeKey,
        var env: ChatPagingEnvironmentState,
        val totalServerSteps: Int,
        initialVisible: List<CascadeStep> = emptyList(),
        initialRangeCache: List<CascadeStep> = initialVisible,
        val onFetch: suspend (StepInterval, ReadRequestPriority) -> List<CascadeStep>,
    ) : ChatHistoryPagingTransport {
        val fetchedRanges = mutableListOf<StepInterval>()
        val fetchedPriorities = mutableListOf<ReadRequestPriority>()
        private val fetchLogMutex = Mutex()
        private var visibleByCascade = mutableMapOf(scope.cascadeId to initialVisible)
        private var cacheByCascade = mutableMapOf(scope.cascadeId to initialRangeCache.associateBy { it.stepIndex }.toMutableMap())
        var explicitLoadingTransitions = mutableListOf<Boolean>()

        override suspend fun currentScope(cascadeId: String, instanceUuidOverride: String?, isCloud: Boolean): ChatPagingScopeKey =
            scope.copy(cascadeId = cascadeId)

        override suspend fun currentNetworkTier(): NetworkQualityTier = env.networkTier

        override suspend fun currentEnvironmentState(cascadeId: String, isCloud: Boolean): ChatPagingEnvironmentState = env

        override suspend fun currentRecommendedPageSize(cascadeId: String): Int = env.recommendedRemotePageSteps

        override suspend fun currentEstimatedBytesPerStep(cascadeId: String): Long = 2_048L

        override fun cachedRangeSteps(cascadeId: String): List<CascadeStep> =
            cacheByCascade[cascadeId]?.values?.sortedBy { it.stepIndex }.orEmpty()

        override fun visibleSteps(cascadeId: String): List<CascadeStep> =
            visibleByCascade[cascadeId].orEmpty()

        override fun recordStepsInRangeCache(cascadeId: String, steps: List<CascadeStep>) {
            val map = cacheByCascade.getOrPut(cascadeId) { linkedMapOf() }
            for (s in steps) map[s.stepIndex] = s
        }

        override fun applyMergedStepsToVisibleTimeline(
            cascadeId: String,
            mergedSteps: List<CascadeStep>,
            knownTotalStepCount: Int,
        ): List<CascadeStep> {
            visibleByCascade[cascadeId] = mergedSteps
            return mergedSteps
        }

        override fun onExplicitLoadingStateChanged(cascadeId: String, isLoading: Boolean) {
            explicitLoadingTransitions.add(isLoading)
        }

        override suspend fun fetchBoundedRange(
            scope: ChatPagingScopeKey,
            interval: StepInterval,
            knownStepCount: Int,
            isCloud: Boolean,
            instanceUuidOverride: String?,
            priority: ReadRequestPriority,
            graceMs: Long,
        ): List<CascadeStep> {
            fetchLogMutex.withLock {
                fetchedRanges.add(interval)
                fetchedPriorities.add(priority)
            }
            return onFetch(interval, priority)
        }
    }

    @Test
    fun testLatencyTrackerP90IsolatedFromFailuresAndCancelsWithColdDefaults() {
        val clock = FakeMonotonicClock(1_000L)
        val tracker = ChatPagingLatencyTracker(monotonicClockMs = { clock.nowMs })

        // Cold defaults vary conservatively by channel and tier.
        val lanCold = tracker.estimatePrepTimeMs("direct-lan", "host-a", NetworkQualityTier.EXCELLENT_WIFI)
        val relayCold = tracker.estimatePrepTimeMs("cloud-relay", "host-a", NetworkQualityTier.EXCELLENT_WIFI)
        val weakCold = tracker.estimatePrepTimeMs("cloud-relay", "host-a", NetworkQualityTier.WEAK)
        assertTrue(lanCold < relayCold, "LAN cold default ($lanCold) must be lower than Relay ($relayCold)")
        assertTrue(relayCold < weakCold, "Relay Wi-Fi cold default ($relayCold) must be lower than Weak ($weakCold)")

        // Record 10 success samples: 9x 200ms network (+100ms decode/layout = 300ms) and 1x 900ms (+100ms = 1000ms).
        repeat(9) {
            tracker.recordSuccess("cloud-relay", "host-a", NetworkQualityTier.EXCELLENT_WIFI, networkMs = 200L)
        }
        tracker.recordSuccess("cloud-relay", "host-a", NetworkQualityTier.EXCELLENT_WIFI, networkMs = 900L)
        val warmBeforeErrors = tracker.bucketStats("cloud-relay", "host-a", NetworkQualityTier.EXCELLENT_WIFI)
        // Nearest-rank P90 of 10 items = index 8 (9th item) = 300ms + 180ms safety = 480ms.
        assertEquals(10, warmBeforeErrors.successSampleCount)
        assertEquals(300L, warmBeforeErrors.p90PrepTimeMs)
        assertEquals(480L, warmBeforeErrors.estimatedPrepTimeWithMarginMs)

        // Add a second 900ms outlier (11 samples -> ceil(0.9 * 11) - 1 = 9 -> 1000ms).
        tracker.recordSuccess("cloud-relay", "host-a", NetworkQualityTier.EXCELLENT_WIFI, networkMs = 900L)
        val warmWithSecondOutlier = tracker.bucketStats("cloud-relay", "host-a", NetworkQualityTier.EXCELLENT_WIFI)
        assertEquals(1_000L, warmWithSecondOutlier.p90PrepTimeMs)
        assertEquals(1_180L, warmWithSecondOutlier.estimatedPrepTimeWithMarginMs)

        // Failures and cancellations MUST be tracked separately without perturbing P90.
        clock.advanceBy(500L)
        tracker.recordFailure("cloud-relay", "host-a", NetworkQualityTier.EXCELLENT_WIFI)
        tracker.recordFailure("cloud-relay", "host-a", NetworkQualityTier.EXCELLENT_WIFI)
        tracker.recordCancel("cloud-relay", "host-a", NetworkQualityTier.EXCELLENT_WIFI)

        val afterErrors = tracker.bucketStats("cloud-relay", "host-a", NetworkQualityTier.EXCELLENT_WIFI)
        assertEquals(11, afterErrors.successSampleCount)
        assertEquals(1_000L, afterErrors.p90PrepTimeMs)
        assertEquals(2L, afterErrors.failureCount)
        assertEquals(2, afterErrors.consecutiveFailures)
        assertEquals(1L, afterErrors.cancelCount)
        assertEquals(1_500L, afterErrors.lastFailureAtMonotonicMs)
    }

    @Test
    fun testThresholdClampingZeroVelocitySafetyAndHysteresis() {
        val clock = FakeMonotonicClock(5_000L)
        val tracker = ChatPagingLatencyTracker(monotonicClockMs = { clock.nowMs })
        // Fix prepTimeMs = 1000ms (network 720 + decode 60 + layout 40 + safety 180 = 1000ms).
        tracker.recordSuccess("cloud-relay", "host-1", NetworkQualityTier.EXCELLENT_WIFI, networkMs = 720L)
        assertEquals(1_000L, tracker.estimatePrepTimeMs("cloud-relay", "host-1", NetworkQualityTier.EXCELLENT_WIFI))

        val policy = ChatHistoryPagingPolicy(latencyTracker = tracker, monotonicClockMs = { clock.nowMs })
        val scope = defaultScope(hostId = "host-1")
        val env = healthyWifiEnv()
        val H = 800.0
        val steps = StepWindowMetrics(
            oldestLoadedStepIndex = 3651,
            oldestContiguousCachedStepIndex = 3651,
            knownTotalStepCount = 3701,
            hasUnloadedServerHistoryPrefix = true,
        )
        val localEmpty = LocalDisplayWindowMetrics(
            totalLocalDisplayItemCount = 40,
            hiddenLocalPrefixItemCount = 0,
            estimatedHiddenPrefixHeightPts = 0.0,
        )

        // 1. Zero-velocity safety: NO div-by-zero, ETA == null, NO speculative remote scroll prefetch.
        val zeroDec = policy.evaluate(
            scope = scope,
            viewport = ViewportScrollSignals(viewportHeightPts = H, distanceToLocalTopPts = 100.0, upwardVelocityPtsPerSec = 0.0),
            steps = steps,
            localWindow = localEmpty,
            env = env,
            triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
        )
        assertNull(zeroDec.remotePlan.etaToLocalBoundaryMs)
        assertNull(zeroDec.remotePlan.etaToRemoteGapMs)
        assertEquals(RemotePagingAction.NONE, zeroDec.remotePlan.action)
        assertEquals(0.75 * H, zeroDec.remotePlan.remoteThresholdPts, 0.01)

        // 2. Low velocity (200 pt/s * 1.0s = 200 < 0.75 * 800 = 600) clamps to 0.75 * H = 600.
        val slowDec = policy.evaluate(
            scope = scope,
            viewport = ViewportScrollSignals(viewportHeightPts = H, distanceToLocalTopPts = 700.0, upwardVelocityPtsPerSec = 200.0),
            steps = steps,
            localWindow = localEmpty,
            env = env,
            triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
        )
        assertEquals(600.0, slowDec.remotePlan.remoteThresholdPts, 0.01)
        assertEquals(RemotePagingAction.NONE, slowDec.remotePlan.action)

        // 3. Mid velocity (1800 pt/s * 1.0s = 1800, within [600, 3200]) triggers when approaching remote gap.
        val midDec = policy.evaluate(
            scope = scope,
            viewport = ViewportScrollSignals(viewportHeightPts = H, distanceToLocalTopPts = 1_500.0, upwardVelocityPtsPerSec = 1_800.0),
            steps = steps,
            localWindow = localEmpty,
            env = env,
            triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
        )
        assertEquals(1_800.0, midDec.remotePlan.remoteThresholdPts, 0.01)
        assertEquals(RemotePagingAction.PREFETCH_TO_CACHE, midDec.remotePlan.action)
        assertEquals(StepInterval(3601, 3651), midDec.remotePlan.targetRange)
        assertEquals(ReadRequestPriority.P3_PRELOAD, midDec.remotePlan.priority)

        // 4. Extreme velocity (5000 pt/s * 1.0s = 5000 > 4 * 800 = 3200) clamps to 4 * H = 3200.
        val fastDec = policy.evaluate(
            scope = scope,
            viewport = ViewportScrollSignals(viewportHeightPts = H, distanceToLocalTopPts = 3_100.0, upwardVelocityPtsPerSec = 5_000.0),
            steps = steps,
            localWindow = localEmpty,
            env = env,
            triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
        )
        assertEquals(3_200.0, fastDec.remotePlan.remoteThresholdPts, 0.01)
    }

    @Test
    fun testPrefetchAllowedWhileHiddenLocalPrefixNonZeroWhenApproachingRemoteGapAndStrictUnitSeparation() {
        val clock = FakeMonotonicClock()
        val tracker = ChatPagingLatencyTracker(monotonicClockMs = { clock.nowMs })
        tracker.recordSuccess("cloud-relay", "host-1", NetworkQualityTier.EXCELLENT_WIFI, networkMs = 720L) // prep = 1000ms
        val policy = ChatHistoryPagingPolicy(latencyTracker = tracker, monotonicClockMs = { clock.nowMs })
        val scope = defaultScope(hostId = "host-1")
        val env = healthyWifiEnv(pageSteps = 50)

        // 60 display items might map to 180 server steps (NEVER equate 60 display items to 60 steps!).
        // Here 12 hidden local display items remain (~480pt height) before remote gap at step 3651.
        val steps = StepWindowMetrics(
            oldestLoadedStepIndex = 3651,
            oldestContiguousCachedStepIndex = 3651,
            knownTotalStepCount = 3701,
            hasUnloadedServerHistoryPrefix = true,
        )
        val localWithHidden = LocalDisplayWindowMetrics(
            totalLocalDisplayItemCount = 72,
            hiddenLocalPrefixItemCount = 12,
            estimatedHiddenPrefixHeightPts = 480.0,
        )
        val viewport = ViewportScrollSignals(
            viewportHeightPts = 800.0,
            distanceToLocalTopPts = 500.0, // total distance to remote gap = 500 + 480 = 980pt
            upwardVelocityPtsPerSec = 1_500.0, // remote threshold = 1500pt -> 980 <= 1500!
            isDragging = true,
        )

        val decision = policy.evaluate(
            scope = scope,
            viewport = viewport,
            steps = steps,
            localWindow = localWithHidden,
            env = env,
            triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
        )
        // Both local expansion (pure local) AND remote prefetch (approaching actual remote gap despite hiddenPrefix > 0) fire!
        assertTrue(decision.localPlan.shouldExpand)
        assertEquals(12, decision.localPlan.targetRevealItems)
        assertEquals(RemotePagingAction.PREFETCH_TO_CACHE, decision.remotePlan.action)
        assertEquals(StepInterval(3601, 3651), decision.remotePlan.targetRange)
        assertEquals(980.0, decision.remotePlan.distanceToRemoteGapPts, 0.01)
    }

    @Test
    fun testStopNoSweepAndMaxLeadOnePageAfterPrefetchArrives() {
        val clock = FakeMonotonicClock()
        val policy = ChatHistoryPagingPolicy(monotonicClockMs = { clock.nowMs })
        val scope = defaultScope()
        val env = healthyWifiEnv(pageSteps = 50)
        val localEmpty = LocalDisplayWindowMetrics(40, 0, 0.0)

        // User scrolls upward toward gap 3651 -> dispatches [3601, 3651).
        val stepState1 = StepWindowMetrics(3651, 3651, 3701, true)
        val dec1 = policy.evaluate(
            scope = scope,
            viewport = ViewportScrollSignals(800.0, 400.0, 1_200.0, isDecelerating = true),
            steps = stepState1,
            localWindow = localEmpty,
            env = env,
        )
        assertEquals(RemotePagingAction.PREFETCH_TO_CACHE, dec1.remotePlan.action)
        assertEquals(StepInterval(3601, 3651), dec1.remotePlan.targetRange)

        policy.onRemoteRequestStarted(scope, StepInterval(3601, 3651), ChatHistoryTriggerSource.SCROLL_PROGRESS)
        policy.onRemotePageArrived(scope, StepInterval(3601, 3651), networkMs = 300L, tier = env.networkTier)

        // Now [3601, 3651) is buffered in cache ahead of oldestLoadedStepIndex=3651 -> bufferedAheadSteps = 50 == maxLead (1 page)!
        // Even if list updates or scroll callback re-fires, MUST NOT auto-replenish [3551, 3601)!
        val stepStateBuffered = StepWindowMetrics(
            oldestLoadedStepIndex = 3651,
            oldestContiguousCachedStepIndex = 3601,
            knownTotalStepCount = 3701,
            hasUnloadedServerHistoryPrefix = true,
        )
        val decAfterArrive = policy.evaluate(
            scope = scope,
            viewport = ViewportScrollSignals(800.0, 400.0, 1_200.0, isDecelerating = true),
            steps = stepStateBuffered,
            localWindow = localEmpty,
            env = env,
        )
        assertEquals(RemotePagingAction.NONE, decAfterArrive.remotePlan.action)
        assertEquals("max_lead_buffered_in_cache", decAfterArrive.remotePlan.reason)

        // User stops scrolling after revealing [3601, 3651): oldestLoadedStepIndex advances to 3601, velocity = 0 -> STOP-NO-SWEEP!
        val stepStateRevealed = StepWindowMetrics(3601, 3601, 3701, true)
        val decStopped = policy.evaluate(
            scope = scope,
            viewport = ViewportScrollSignals(800.0, 200.0, 0.0, isDragging = false, isDecelerating = false),
            steps = stepStateRevealed,
            localWindow = localEmpty,
            env = env,
        )
        assertEquals(RemotePagingAction.NONE, decStopped.remotePlan.action)
        assertEquals("zero_or_downward_velocity", decStopped.remotePlan.reason)

        // Only when user resumes scrolling upward toward older history does [3551, 3601) trigger!
        val decResumed = policy.evaluate(
            scope = scope,
            viewport = ViewportScrollSignals(800.0, 150.0, 900.0, isDragging = true),
            steps = stepStateRevealed,
            localWindow = localEmpty,
            env = env,
        )
        assertEquals(RemotePagingAction.PREFETCH_TO_CACHE, decResumed.remotePlan.action)
        assertEquals(StepInterval(3551, 3601), decResumed.remotePlan.targetRange)
    }

    @Test
    fun testNetworkPowerPressureAndOfflineBudgetsWithExplicitOnlineStillWorking() {
        val policy = ChatHistoryPagingPolicy()
        val scope = defaultScope()
        val steps = StepWindowMetrics(3651, 3651, 3701, true)
        val localEmpty = LocalDisplayWindowMetrics(40, 0, 0.0)
        val scrollUp = ViewportScrollSignals(800.0, 200.0, 1_200.0, isDragging = true)

        val blockedEnvs = listOf(
            "weak" to healthyWifiEnv(tier = NetworkQualityTier.WEAK, pageSteps = 10),
            "very_weak" to healthyWifiEnv(tier = NetworkQualityTier.VERY_WEAK, pageSteps = 5),
            "low_power" to healthyWifiEnv().copy(isLowPowerMode = true),
            "thermal" to healthyWifiEnv().copy(isThermalThrottled = true),
            "memory_pressure" to healthyWifiEnv().copy(isMemoryUnderPressure = true),
            "circuit_breaker" to healthyWifiEnv().copy(isCircuitBreakerOpen = true),
            "verification" to healthyWifiEnv().copy(isVerificationMode = true),
            "speculative_off" to healthyWifiEnv().copy(enableSpeculativePreload = false),
            "offline" to healthyWifiEnv().copy(isNetworkReachable = false),
        )

        // Healthy Wi-Fi (depth 2 on EXCELLENT_WIFI, 1 on NORMAL_WIFI) and 5G (depth 1) permit speculative prefetch.
        assertEquals(2, healthyWifiEnv(tier = NetworkQualityTier.EXCELLENT_WIFI).copy(adjacentPagePrefetchDepth = 2).effectiveAdjacentPagePrefetchDepth)
        assertEquals(1, healthyWifiEnv(tier = NetworkQualityTier.NORMAL_WIFI).copy(adjacentPagePrefetchDepth = 1).effectiveAdjacentPagePrefetchDepth)
        assertEquals(1, healthyWifiEnv(tier = NetworkQualityTier.CELLULAR_5G, pageSteps = 60).copy(adjacentPagePrefetchDepth = 1).effectiveAdjacentPagePrefetchDepth)

        for ((label, env) in blockedEnvs) {
            assertEquals(0, env.effectiveAdjacentPagePrefetchDepth, "$label must clamp prefetch depth to 0")
            val scrollDec = policy.evaluate(scope, scrollUp, steps, localEmpty, env, ChatHistoryTriggerSource.SCROLL_PROGRESS)
            assertEquals(RemotePagingAction.NONE, scrollDec.remotePlan.action, "$label must disable speculative scroll prefetch")

            val idleDec = policy.evaluate(scope, scrollUp, steps, localEmpty, env, ChatHistoryTriggerSource.POST_ENTRY_IDLE)
            assertEquals(RemotePagingAction.NONE, idleDec.remotePlan.action, "$label must disable idle prefetch")

            val explicitDec = policy.evaluate(scope, scrollUp, steps, localEmpty, env, ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY)
            if (env.isNetworkReachable) {
                assertEquals(
                    RemotePagingAction.EXPLICIT_LOAD,
                    explicitDec.remotePlan.action,
                    "$label must still allow explicit top/manual load when online",
                )
            } else {
                assertEquals(RemotePagingAction.NONE, explicitDec.remotePlan.action)
                assertEquals(ChatHistoryTopFeedbackKind.OFFLINE_CACHED_ONLY, explicitDec.topFeedback.kind)
            }
        }

        // Offline pure-local expansion MUST still succeed even while offline!
        val offlineWithLocal = LocalDisplayWindowMetrics(120, 60, 2_400.0)
        val offlineLocalDec = policy.evaluate(
            scope = scope,
            viewport = ViewportScrollSignals(800.0, 300.0, 600.0, isDragging = true),
            steps = steps,
            localWindow = offlineWithLocal,
            env = healthyWifiEnv().copy(isNetworkReachable = false),
            triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
        )
        assertTrue(offlineLocalDec.localPlan.shouldExpand, "Pure-local expand must never be blocked offline")
        assertEquals(60, offlineLocalDec.localPlan.targetRevealItems)
        assertEquals(ChatHistoryTopFeedbackKind.NONE, offlineLocalDec.topFeedback.kind)
    }

    @Test
    fun testFailedBoundaryPausesAutoRetryUntilExplicitRetryVersionChangeOrRecovery() {
        val clock = FakeMonotonicClock(10_000L)
        val policy = ChatHistoryPagingPolicy(monotonicClockMs = { clock.nowMs })
        val scope = defaultScope(generation = 1L, dataVersion = 1L)
        val env = healthyWifiEnv(pageSteps = 50)
        val steps = StepWindowMetrics(3651, 3651, 3701, true)
        val localEmpty = LocalDisplayWindowMetrics(40, 0, 0.0)
        val scrollUp = ViewportScrollSignals(800.0, 200.0, 1_200.0, isDragging = true)

        policy.onRemotePageFailed(scope, StepInterval(3601, 3651), env.networkTier, "Gateway timeout (504)")

        // Both scroll and idle auto-retry stay paused at failed boundary 3651.
        val scrollBlocked = policy.evaluate(scope, scrollUp, steps, localEmpty, env, ChatHistoryTriggerSource.SCROLL_PROGRESS)
        assertEquals(RemotePagingAction.NONE, scrollBlocked.remotePlan.action)
        assertEquals("paused_at_failed_boundary", scrollBlocked.remotePlan.reason)
        assertEquals(ChatHistoryTopFeedbackKind.RETRYABLE_ERROR, scrollBlocked.topFeedback.kind)
        assertEquals(3651, scrollBlocked.topFeedback.failedBeforeStepIndex)

        val idleBlocked = policy.evaluate(scope, scrollUp, steps, localEmpty, env, ChatHistoryTriggerSource.POST_ENTRY_IDLE)
        assertEquals(RemotePagingAction.NONE, idleBlocked.remotePlan.action)

        // 1. Explicit manual retry ALWAYS works.
        val explicitRetry = policy.evaluate(scope, scrollUp, steps, localEmpty, env, ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY)
        assertEquals(RemotePagingAction.EXPLICIT_LOAD, explicitRetry.remotePlan.action)

        // 2. dataVersion change (e.g., rollback/regenerate) clears failure pause.
        val scopeNewVersion = scope.copy(dataVersion = 2L)
        val afterVersionChange = policy.evaluate(scopeNewVersion, scrollUp, steps, localEmpty, env, ChatHistoryTriggerSource.SCROLL_PROGRESS)
        // First evaluate after scope change triggers cancelSpeculativePrefetch; subsequent scroll proceeds cleanly.
        val afterVersionChangeNext = policy.evaluate(scopeNewVersion, scrollUp.copy(distanceToLocalTopPts = 150.0), steps, localEmpty, env, ChatHistoryTriggerSource.SCROLL_PROGRESS)
        assertEquals(RemotePagingAction.PREFETCH_TO_CACHE, afterVersionChangeNext.remotePlan.action)

        // 3. Re-fail and verify connectionGeneration recovery clears failure pause.
        policy.onRemotePageFailed(scopeNewVersion, StepInterval(3601, 3651), env.networkTier, "Offline")
        val scopeReconnected = scopeNewVersion.copy(connectionGeneration = 2L)
        policy.evaluate(scopeReconnected, scrollUp, steps, localEmpty, env, ChatHistoryTriggerSource.SCROLL_PROGRESS)
        val afterReconnect = policy.evaluate(scopeReconnected, scrollUp.copy(distanceToLocalTopPts = 120.0), steps, localEmpty, env, ChatHistoryTriggerSource.SCROLL_PROGRESS)
        assertEquals(RemotePagingAction.PREFETCH_TO_CACHE, afterReconnect.remotePlan.action)
    }

    @Test
    fun testEngineExact3701And10000PaginationLastPartialPageAndCacheHoleIntervalSubtraction() = runTest {
        withContext(Dispatchers.Default) {
            val clock = FakeMonotonicClock(1_000L)
            val engine = ChatHistoryScrollPagingEngine(
                policy = ChatHistoryPagingPolicy(monotonicClockMs = { clock.nowMs }),
                readCoordinator = ReadRequestCoordinator(monotonicClockMs = { clock.nowMs }),
                taskScheduler = UnifiedTaskNetworkScheduler(clockMs = { clock.nowMs }),
                monotonicClockMs = { clock.nowMs },
            )
            try {
                for ((total, before, size) in listOf(Triple(275, 245, 10), Triple(841, 691, 30), Triple(841, 691, 10))) {
                    val cid = "demo-page-$total-$size"
                    val transport = FakePagingTransport(
                        scope = defaultScope(cascadeId = cid),
                        env = healthyWifiEnv(pageSteps = size),
                        totalServerSteps = total,
                        initialVisible = makeSteps(cid, before until total),
                    ) { interval, _ -> makeSteps(cid, interval.startIndex until interval.endIndexExclusive) }
                    for (boundary in listOf(before, before, before - size)) {
                        val out = engine.requestEarlierHistoryPage(ChatHistoryPageRequest(cid, boundary, size, total), transport)
                        assertEquals((boundary - size until boundary).toList(), out.pageSteps.map { it.stepIndex })
                        assertEquals((boundary - size until total).toList(), transport.visibleSteps(cid).map { it.stepIndex })
                    }
                    assertEquals(2, transport.fetchedRanges.size)
                }

                // 1. 3,701-step conversation: exact ranges [3601, 3651) then [3551, 3601), cache-only prefetch -> 0-RTT reveal!
                val cid3701 = "cas-3701-engine"
                val transport3701 = FakePagingTransport(
                    scope = defaultScope(cascadeId = cid3701),
                    env = healthyWifiEnv(pageSteps = 50),
                    totalServerSteps = 3701,
                    initialVisible = makeSteps(cid3701, 3651 until 3701),
                ) { interval, _ ->
                    clock.advanceBy(180L)
                    makeSteps(cid3701, interval.startIndex until interval.endIndexExclusive)
                }

                // Speculative scroll prefetch writes ONLY to range cache (visible timeline untouched at 3651..3700!).
                val prefetch1 = engine.requestEarlierHistoryPage(
                    ChatHistoryPageRequest(
                        cascadeId = cid3701,
                        beforeStepIndex = 3651,
                        pageSize = 50,
                        knownStepCount = 3701,
                        triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
                        applyToVisibleTimeline = false,
                    ),
                    transport3701,
                )
                assertEquals(ChatHistoryPageSource.REMOTE_FETCHED, prefetch1.source)
                assertFalse(prefetch1.appliedToVisibleTimeline)
                assertEquals(3651, transport3701.visibleSteps(cid3701).first().stepIndex, "Speculative prefetch must not dump into scrolling list")
                assertEquals(3601, CascadeStep.contiguousFloorBefore(transport3701.cachedRangeSteps(cid3701), 3651))
                assertEquals(listOf(StepInterval(3601, 3651)), transport3701.fetchedRanges)

                // Separate controlled reveal brings [3601, 3651) into visible timeline with 0 network RPCs!
                val revealed = engine.revealCachedEarlierPage(transport3701, cid3701, beforeStepIndex = 3651, pageSize = 50, knownStepCount = 3701)
                assertEquals(3601, revealed.first().stepIndex)
                assertEquals(1, transport3701.fetchedRanges.size)

                // Second page requests exact [3551, 3601).
                val page2 = engine.requestEarlierHistoryPage(
                    ChatHistoryPageRequest(
                        cascadeId = cid3701,
                        beforeStepIndex = 3601,
                        pageSize = 50,
                        knownStepCount = 3701,
                        triggerSource = ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY,
                        applyToVisibleTimeline = true,
                    ),
                    transport3701,
                )
                assertEquals(ChatHistoryPageSource.REMOTE_FETCHED, page2.source)
                assertEquals(3551, page2.steps.first().stepIndex)
                assertEquals(listOf(StepInterval(3601, 3651), StepInterval(3551, 3601)), transport3701.fetchedRanges)

                // 2. 10,000-step conversation: exact [9900, 9950) then [9850, 9900).
                val cid10k = "cas-10000-engine"
                val transport10k = FakePagingTransport(
                    scope = defaultScope(cascadeId = cid10k),
                    env = healthyWifiEnv(pageSteps = 50),
                    totalServerSteps = 10_000,
                    initialVisible = makeSteps(cid10k, 9950 until 10_000),
                ) { interval, _ ->
                    makeSteps(cid10k, interval.startIndex until interval.endIndexExclusive)
                }
                engine.requestEarlierHistoryPage(
                    ChatHistoryPageRequest(cid10k, beforeStepIndex = 9950, pageSize = 50, knownStepCount = 10_000),
                    transport10k,
                )
                engine.requestEarlierHistoryPage(
                    ChatHistoryPageRequest(cid10k, beforeStepIndex = 9900, pageSize = 50, knownStepCount = 10_000),
                    transport10k,
                )
                assertEquals(listOf(StepInterval(9900, 9950), StepInterval(9850, 9900)), transport10k.fetchedRanges)

                // 3. Last partial page: beforeStepIndex = 23 with pageSize = 50 -> exact [0, 23).
                val cidPartial = "cas-partial-23"
                val transportPartial = FakePagingTransport(
                    scope = defaultScope(cascadeId = cidPartial),
                    env = healthyWifiEnv(pageSteps = 50),
                    totalServerSteps = 73,
                    initialVisible = makeSteps(cidPartial, 23 until 73),
                ) { interval, _ ->
                    makeSteps(cidPartial, interval.startIndex until interval.endIndexExclusive)
                }
                val partialOut = engine.requestEarlierHistoryPage(
                    ChatHistoryPageRequest(cidPartial, beforeStepIndex = 23, pageSize = 50, knownStepCount = 73),
                    transportPartial,
                )
                assertEquals(listOf(StepInterval(0, 23)), transportPartial.fetchedRanges)
                assertEquals(0, partialOut.steps.first().stepIndex)
                assertEquals(73, partialOut.steps.size)

                // 4. Disjoint cache hole: cached [3500, 3574) + [3601, 3701) -> beforeStepIndex=3601, pageSize=50 fetches ONLY [3574, 3601)!
                val cidHole = "cas-hole-3701"
                val transportHole = FakePagingTransport(
                    scope = defaultScope(cascadeId = cidHole),
                    env = healthyWifiEnv(pageSteps = 50),
                    totalServerSteps = 3701,
                    initialVisible = makeSteps(cidHole, 3601 until 3701, label = "Tail"),
                    initialRangeCache = makeSteps(cidHole, 3500 until 3574, label = "OldCache") +
                        makeSteps(cidHole, 3601 until 3701, label = "Tail"),
                ) { interval, _ ->
                    makeSteps(cidHole, interval.startIndex until interval.endIndexExclusive, label = "Bridge")
                }
                val holeOut = engine.requestEarlierHistoryPage(
                    ChatHistoryPageRequest(cidHole, beforeStepIndex = 3601, pageSize = 50, knownStepCount = 3701),
                    transportHole,
                )
                assertEquals(listOf(StepInterval(3574, 3601)), transportHole.fetchedRanges)
                assertEquals(3551, holeOut.steps.first().stepIndex)
                assertEquals("OldCache #3551", holeOut.steps.first().plannerResponse?.response)
            } finally {
                engine.close()
            }
        }
    }

    @Test
    fun testConcurrentIdleScrollManualDedupAndRapidReversalPreservesSharedExplicitWaiter() = runTest {
        withContext(Dispatchers.Default) {
            val clock = FakeMonotonicClock(2_000L)
            val engine = ChatHistoryScrollPagingEngine(
                policy = ChatHistoryPagingPolicy(monotonicClockMs = { clock.nowMs }),
                readCoordinator = ReadRequestCoordinator(monotonicClockMs = { clock.nowMs }),
                taskScheduler = UnifiedTaskNetworkScheduler(clockMs = { clock.nowMs }),
                monotonicClockMs = { clock.nowMs },
            )
            try {
                // Scenario A: Idle + Scroll + Manual converge on [3601, 3651) -> strictly ONE RPC!
                val cid = "cas-dedup-3way"
                val fetchEntered = CompletableDeferred<Unit>()
                val releaseFetch = CompletableDeferred<Unit>()
                val transport = FakePagingTransport(
                    scope = defaultScope(cascadeId = cid),
                    env = healthyWifiEnv(pageSteps = 50),
                    totalServerSteps = 3701,
                    initialVisible = makeSteps(cid, 3651 until 3701),
                ) { interval, _ ->
                    fetchEntered.complete(Unit)
                    releaseFetch.await()
                    makeSteps(cid, interval.startIndex until interval.endIndexExclusive)
                }

                val idleJob = async {
                    engine.requestEarlierHistoryPage(
                        ChatHistoryPageRequest(cid, 3651, 50, 3701, triggerSource = ChatHistoryTriggerSource.POST_ENTRY_IDLE, applyToVisibleTimeline = false),
                        transport,
                    )
                }
                fetchEntered.await()

                val scrollJob = async {
                    engine.requestEarlierHistoryPage(
                        ChatHistoryPageRequest(cid, 3651, 50, 3701, triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS, applyToVisibleTimeline = false),
                        transport,
                    )
                }
                val explicitJob = async {
                    engine.requestEarlierHistoryPage(
                        ChatHistoryPageRequest(cid, 3651, 50, 3701, triggerSource = ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY, applyToVisibleTimeline = true),
                        transport,
                    )
                }

                // Deterministically wait until both scrollJob and explicitJob have joined the shared in-flight task!
                var spins = 0
                while ((engine.activeSpeculativeJobCount(cid) < 2 || engine.readCoordinatorStats().inFlightCoalescedHits < 2L) && spins < 500) {
                    kotlinx.coroutines.delay(5L)
                    spins += 1
                }
                assertEquals(2, engine.activeSpeculativeJobCount(cid), "Both idle and scroll speculative waiters must be registered")
                assertTrue(engine.readCoordinatorStats().inFlightCoalescedHits >= 2L, "Both scroll and explicit callers must have coalesced onto the in-flight RPC")

                // Rapid downward reversal cancels ONLY speculative waiters (idle + scroll), while explicit P1 waiter MUST finish!
                val reversalDecision = engine.evaluateScrollUpdate(
                    scope = transport.scope,
                    viewport = ViewportScrollSignals(800.0, 900.0, upwardVelocityPtsPerSec = -1_400.0, isDragging = true),
                    steps = StepWindowMetrics(3651, 3651, 3701, true),
                    localWindow = LocalDisplayWindowMetrics(40, 0, 0.0),
                    env = transport.env,
                )
                assertTrue(reversalDecision.cancelSpeculativePrefetch)
                assertEquals(RemotePagingAction.CANCEL_SPECULATIVE, reversalDecision.remotePlan.action)
                engine.cancelSpeculativePrefetch(cid, reason = "fast_downward_reversal")

                releaseFetch.complete(Unit)
                val explicitOutcome = explicitJob.await()
                assertEquals(3601, explicitOutcome.steps.first().stepIndex)
                assertTrue(explicitOutcome.appliedToVisibleTimeline)
                assertEquals(1, transport.fetchedRanges.size, "Idle + scroll + manual must share ONE single wire RPC")
                // Speculative jobs were cancelled without hurting the explicit P1 waiter.
                assertFailsWith<CancellationException> { idleJob.await() }
                assertFailsWith<CancellationException> { scrollJob.await() }

                // Scenario B: Sole speculative prefetch with NO explicit waiter IS cancelled immediately on fast reversal!
                val cidSolo = "cas-solo-reversal"
                val soloStarted = CompletableDeferred<Unit>()
                val soloCancelled = CompletableDeferred<Boolean>()
                val soloTransport = FakePagingTransport(
                    scope = defaultScope(cascadeId = cidSolo),
                    env = healthyWifiEnv(pageSteps = 50),
                    totalServerSteps = 3701,
                    initialVisible = makeSteps(cidSolo, 3651 until 3701),
                ) { interval, _ ->
                    soloStarted.complete(Unit)
                    try {
                        CompletableDeferred<Unit>().await()
                        makeSteps(cidSolo, interval.startIndex until interval.endIndexExclusive)
                    } catch (ce: CancellationException) {
                        soloCancelled.complete(true)
                        throw ce
                    }
                }
                val soloJob = launch {
                    engine.requestEarlierHistoryPage(
                        ChatHistoryPageRequest(cidSolo, 3651, 50, 3701, triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS, applyToVisibleTimeline = false),
                        soloTransport,
                    )
                }
                soloStarted.await()
                engine.cancelSpeculativePrefetch(cidSolo, reason = "fast_downward_reversal")
                assertTrue(soloCancelled.await(), "Underlying RPC must be cancelled when sole speculative consumer departs")
                soloJob.join()
            } finally {
                engine.close()
            }
        }
    }

    @Test
    fun testStaleGenerationAndDataVersionResultsAreRejectedBeforeMutatingCacheOrTimeline() = runTest {
        withContext(Dispatchers.Default) {
            val clock = FakeMonotonicClock(3_000L)
            val engine = ChatHistoryScrollPagingEngine(
                policy = ChatHistoryPagingPolicy(monotonicClockMs = { clock.nowMs }),
                readCoordinator = ReadRequestCoordinator(monotonicClockMs = { clock.nowMs }),
                taskScheduler = UnifiedTaskNetworkScheduler(clockMs = { clock.nowMs }),
                monotonicClockMs = { clock.nowMs },
            )
            try {
                val cid = "cas-stale-gen"
                val entered = CompletableDeferred<Unit>()
                val release = CompletableDeferred<Unit>()
                val transport = FakePagingTransport(
                    scope = defaultScope(cascadeId = cid, generation = 1L, dataVersion = 1L),
                    env = healthyWifiEnv(pageSteps = 50),
                    totalServerSteps = 3701,
                    initialVisible = makeSteps(cid, 3651 until 3701),
                ) { interval, _ ->
                    entered.complete(Unit)
                    release.await()
                    makeSteps(cid, interval.startIndex until interval.endIndexExclusive, label = "StaleOldGen")
                }

                val job = async {
                    engine.requestEarlierHistoryPage(
                        ChatHistoryPageRequest(
                            cascadeId = cid,
                            beforeStepIndex = 3651,
                            pageSize = 50,
                            knownStepCount = 3701,
                            triggerSource = ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY,
                            applyToVisibleTimeline = true,
                            expectedConnectionGeneration = 1L,
                            expectedDataVersion = 1L,
                        ),
                        transport,
                    )
                }
                entered.await()
                // Simulate rollback/regenerate bumping dataVersion mid-flight!
                transport.scope = transport.scope.copy(dataVersion = 2L)
                release.complete(Unit)

                val outcome = job.await()
                assertEquals(ChatHistoryPageSource.SKIPPED_STALE_SCOPE, outcome.source)
                assertFalse(outcome.appliedToVisibleTimeline)
                assertEquals(3651, transport.visibleSteps(cid).first().stepIndex)
                assertEquals(3651, transport.cachedRangeSteps(cid).first().stepIndex, "Stale result must NOT pollute range cache")
            } finally {
                engine.close()
            }
        }
    }

    @Test
    fun testP0InteractivePriorityStrictlyOutranksSpeculativeHistoryPrefetch() = runTest {
        withContext(Dispatchers.Default) {
            val clock = FakeMonotonicClock(1_000L)
            val scheduler = UnifiedTaskNetworkScheduler(clockMs = { clock.nowMs })
            val order = mutableListOf<String>()
            val orderMutex = Mutex()

            // Fill the single per-host bulk slot with a speculative prefetch, then submit P0 interactive send.
            val bulkStarted = CompletableDeferred<Unit>()
            val bulkRelease = CompletableDeferred<Unit>()
            val bulkJob = launch {
                scheduler.execute(
                    ScheduledTaskDescriptor(
                        intent = SchedulerTaskIntent.RUNNING_INCREMENTAL_PRELOAD,
                        rpcMethod = "FetchBoundedHistoryPage",
                        hostKey = "host-p0",
                        cascadeId = "cas-p0",
                    ),
                ) {
                    bulkStarted.complete(Unit)
                    bulkRelease.await()
                    orderMutex.withLock { order.add("speculative_prefetch") }
                }
            }
            bulkStarted.await()

            // P0 interactive write executes IMMEDIATELY without waiting for speculative bulk prefetch!
            scheduler.execute(
                ScheduledTaskDescriptor(
                    intent = SchedulerTaskIntent.SEND_MESSAGE,
                    rpcMethod = "SendUserCascadeMessage",
                    hostKey = "host-p0",
                    cascadeId = "cas-p0",
                ),
            ) {
                orderMutex.withLock { order.add("p0_send") }
            }
            bulkRelease.complete(Unit)
            bulkJob.join()

            assertEquals(listOf("p0_send", "speculative_prefetch"), order)
        }
    }

    @Test
    fun testCoordinatorRefusesServerIgnoringBoundsAndUnknownTotalLegacyFallbackWithoutOffsetZeroDump() = runTest {
        withContext(Dispatchers.Default) {
            val json = Json { ignoreUnknownKeys = true }

            // Case 1: StreamAgentStateUpdates ignores `initialStepsPageBounds=[3601,3651)` and dumps steps [0..3701).
            run {
                val cid = "cas-ignore-bounds-stream"
                var getStepsCalled = false
                val engine = MockEngine { request ->
                    val path = request.url.encodedPath
                    when {
                        path.endsWith("/GetWorkspaceInfos") -> respond("""{"workspaceInfos":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                        path.endsWith("/GetAllCascadeTrajectories") -> respond("""{"trajectorySummaries":{}}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                        path.endsWith("/GetCascadeTrajectorySteps") -> {
                            getStepsCalled = true
                            respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/proto"))
                        }
                        path.endsWith("/StreamAgentStateUpdates") -> {
                            // Server ignores bounds and returns steps 0..249 (250 steps starting at 0, > 2*50)!
                            val indices = (0 until 250).joinToString(",")
                            val steps = (0 until 250).joinToString(",") { idx ->
                                """{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Unbounded #$idx"}}"""
                            }
                            val frame = """{"update":{"conversationId":"$cid","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[$indices],"totalLength":3701,"steps":[$steps]}}}}"""
                            val framed = ConnectEnvelope.encode(frame.encodeToByteArray()) +
                                ConnectEnvelope.encode("{}".encodeToByteArray(), flags = ConnectEnvelopeFlags.END_STREAM)
                            respond(framed, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/connect+json"))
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
                            host = host, csrfToken = csrf, sessionCookie = cookie, authUser = authUser,
                            resolvedInstanceUuid = resolvedUuid, relayApiKey = relayApiKey, tlsConfig = tlsConfig,
                            httpClientOverride = HttpClient(engine),
                        )
                    },
                )
                try {
                    coordinator.connectDirectLan("http://127.0.0.1:42131", "csrf-1", "demo-mac", startSummaryStream = false)
                    coordinator.chatStore.seedCachedSteps(cid, makeSteps(cid, 3651 until 3701, label = "Tail"))
                    coordinator.chatStore.setActiveCascade(cid)

                    val err = assertFailsWith<AntigravityRpcError.HttpError> {
                        coordinator.loadEarlierHistoryPage(cid, beforeStepIndex = 3651, pageSize = 50, knownStepCount = 3701)
                    }
                    assertEquals(501, err.statusCode)
                    assertFalse(getStepsCalled, "Must NOT fall back to GetCascadeTrajectorySteps when server ignored bounds")
                    assertEquals(3651, coordinator.chatState.value.stepsByCascadeId[cid]?.first()?.stepIndex)
                } finally {
                    coordinator.close()
                }
            }

            // Case 2: Unknown total (`knownStepCount = 0`) when StreamAgentStateUpdates is unavailable MUST refuse legacy GetCascadeTrajectorySteps!
            run {
                val cid = "cas-unknown-total"
                var getStepsCalled = false
                val engine = MockEngine { request ->
                    val path = request.url.encodedPath
                    when {
                        path.endsWith("/GetWorkspaceInfos") -> respond("""{"workspaceInfos":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                        path.endsWith("/GetAllCascadeTrajectories") -> respond("""{"trajectorySummaries":{}}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                        path.endsWith("/StreamAgentStateUpdates") -> respond("""{"code":"unimplemented","message":"method not found"}""", HttpStatusCode.NotImplemented, headersOf(HttpHeaders.ContentType, "application/json"))
                        path.endsWith("/GetCascadeTrajectorySteps") -> {
                            getStepsCalled = true
                            respond(ByteArray(0), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/proto"))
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
                            host = host, csrfToken = csrf, sessionCookie = cookie, authUser = authUser,
                            resolvedInstanceUuid = resolvedUuid, relayApiKey = relayApiKey, tlsConfig = tlsConfig,
                            httpClientOverride = HttpClient(engine),
                        )
                    },
                )
                try {
                    coordinator.connectDirectLan("http://127.0.0.1:42132", "csrf-2", "demo-mac", startSummaryStream = false)
                    coordinator.chatStore.seedCachedSteps(cid, makeSteps(cid, 120 until 170, label = "Tail"))
                    coordinator.chatStore.setActiveCascade(cid)

                    val err = assertFailsWith<AntigravityRpcError.HttpError> {
                        coordinator.loadEarlierHistoryPage(cid, beforeStepIndex = 120, pageSize = 50, knownStepCount = 0)
                    }
                    assertEquals(501, err.statusCode)
                    assertFalse(getStepsCalled, "Must NEVER call GetCascadeTrajectorySteps when total step count is unknown")
                } finally {
                    coordinator.close()
                }
            }

            // Case 3: Coordinator cache-only prefetch -> separate reveal -> next page on 3,701-step conversation.
            run {
                val cid = "cas-coord-3701-e2e"
                val rangesMutex = Mutex()
                val recordedRanges = mutableListOf<Pair<Int?, Int?>>()
                val engine = MockEngine { request ->
                    val path = request.url.encodedPath
                    val bodyBytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                    when {
                        path.endsWith("/GetWorkspaceInfos") -> respond("""{"workspaceInfos":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                        path.endsWith("/GetAllCascadeTrajectories") -> respond("""{"trajectorySummaries":{}}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                        path.endsWith("/StreamAgentStateUpdates") -> {
                            val jsonText = if (bodyBytes.size > 5) bodyBytes.copyOfRange(5, bodyBytes.size).decodeToString() else "{}"
                            val obj = json.parseToJsonElement(jsonText) as JsonObject
                            val bounds = obj["initialStepsPageBounds"] as? JsonObject
                            val s = (bounds?.get("startIndex") as? JsonPrimitive)?.intOrNull ?: 0
                            val e = (bounds?.get("endIndexExclusive") as? JsonPrimitive)?.intOrNull ?: 3701
                            rangesMutex.withLock { recordedRanges.add(s to e) }
                            val indices = (s until e).joinToString(",")
                            val steps = (s until e).joinToString(",") { idx ->
                                """{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Stream #$idx"}}"""
                            }
                            val frame = """{"update":{"conversationId":"$cid","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[$indices],"totalLength":3701,"steps":[$steps]}}}}"""
                            val framed = ConnectEnvelope.encode(frame.encodeToByteArray()) +
                                ConnectEnvelope.encode("{}".encodeToByteArray(), flags = ConnectEnvelopeFlags.END_STREAM)
                            respond(framed, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/connect+json"))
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
                            host = host, csrfToken = csrf, sessionCookie = cookie, authUser = authUser,
                            resolvedInstanceUuid = resolvedUuid, relayApiKey = relayApiKey, tlsConfig = tlsConfig,
                            httpClientOverride = HttpClient(engine),
                        )
                    },
                )
                try {
                    coordinator.connectDirectLan("http://127.0.0.1:42133", "csrf-3", "demo-mac", startSummaryStream = false)
                    coordinator.chatStore.seedCachedSteps(cid, makeSteps(cid, 3651 until 3701, label = "Tail"))
                    coordinator.chatStore.setActiveCascade(cid)

                    // 1. Speculative idle prefetch writes [3601, 3651) to range cache ONLY (visible stays at 3651!).
                    val idleOut = coordinator.prefetchEarlierHistoryPageToCache(
                        cascadeId = cid,
                        beforeStepIndex = 3651,
                        pageSize = 50,
                        knownStepCount = 3701,
                        triggerSource = ChatHistoryTriggerSource.POST_ENTRY_IDLE,
                    )
                    assertEquals(ChatHistoryPageSource.REMOTE_FETCHED, idleOut.source)
                    assertFalse(idleOut.appliedToVisibleTimeline)
                    assertEquals((3601 until 3651).toList(), idleOut.pageSteps.map { it.stepIndex })
                    assertEquals(3651, coordinator.chatState.value.stepsByCascadeId[cid]?.first()?.stepIndex)
                    assertEquals(3601, coordinator.cachedContiguousFloorBefore(cid, 3651))

                    // 2. Controlled reveal brings [3601, 3651) into visible timeline with 0 new RPCs!
                    val revealed = coordinator.revealCachedEarlierHistoryPage(cid, beforeStepIndex = 3651, pageSize = 50, knownStepCount = 3701)
                    assertEquals(3601, revealed.first().stepIndex)
                    assertEquals(listOf(3601 to 3651), rangesMutex.withLock { recordedRanges.toList() })

                    // 3. Explicit next page fetches [3551, 3601).
                    val nextVisible = coordinator.loadEarlierHistoryPage(cid, beforeStepIndex = 3601, pageSize = 50, knownStepCount = 3701)
                    assertEquals(3551, nextVisible.first().stepIndex)
                    val page = coordinator.loadEarlierHistorySlice(cid, 3551, 10, 3701, false, null)
                    assertEquals((3541 until 3551).toList(), page.map { it.stepIndex })
                    assertEquals(3541, coordinator.chatState.value.stepsByCascadeId[cid]?.first()?.stepIndex)
                    assertEquals(listOf(3601 to 3651, 3551 to 3601, 3541 to 3551), rangesMutex.withLock { recordedRanges.toList() })
                } finally {
                    coordinator.close()
                }
            }

            // Case 4: Legacy GetCascadeTrajectorySteps ignores stepOffset=172 and dumps 0..299 -> fail with 501, no full dump!
            run {
                val cid = "cas-legacy-ignore-offset"
                fun varintField(fn: Int, v: Int): ByteArray =
                    ProtobufStepCodec.encodeVarint(((fn shl 3) or 0).toULong()) + ProtobufStepCodec.encodeVarint(v.toULong())
                fun ld(fn: Int, p: ByteArray): ByteArray =
                    ProtobufStepCodec.encodeVarint(((fn shl 3) or 2).toULong()) + ProtobufStepCodec.encodeVarint(p.size.toULong()) + p
                val full300 = (0 until 300).fold(ByteArray(0)) { acc, idx ->
                    val s = varintField(1, 15) + varintField(4, 3) + ld(20, ld(1, "Reply #$idx".encodeToByteArray()))
                    acc + ld(1, s)
                }
                val engine = MockEngine { request ->
                    val path = request.url.encodedPath
                    when {
                        path.endsWith("/GetWorkspaceInfos") -> respond("""{"workspaceInfos":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                        path.endsWith("/GetAllCascadeTrajectories") -> respond("""{"trajectorySummaries":{}}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                        path.endsWith("/StreamAgentStateUpdates") -> respond("""{"code":"unimplemented"}""", HttpStatusCode.NotImplemented, headersOf(HttpHeaders.ContentType, "application/json"))
                        path.endsWith("/GetCascadeTrajectorySteps") -> respond(full300, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/proto"))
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
                            host = host, csrfToken = csrf, sessionCookie = cookie, authUser = authUser,
                            resolvedInstanceUuid = resolvedUuid, relayApiKey = relayApiKey, tlsConfig = tlsConfig,
                            httpClientOverride = HttpClient(engine),
                        )
                    },
                )
                try {
                    coordinator.connectDirectLan("http://127.0.0.1:42134", "csrf-4", "demo-mac", startSummaryStream = false)
                    coordinator.chatStore.seedCachedSteps(cid, makeSteps(cid, 252 until 300, label = "Tail"))
                    coordinator.chatStore.setActiveCascade(cid)

                    val err = assertFailsWith<AntigravityRpcError.HttpError> {
                        coordinator.loadEarlierHistoryPage(cid, beforeStepIndex = 252, pageSize = 80, knownStepCount = 300)
                    }
                    assertEquals(501, err.statusCode)
                    assertEquals(252, coordinator.chatState.value.stepsByCascadeId[cid]?.first()?.stepIndex)
                } finally {
                    coordinator.close()
                }
            }
        }
    }

    @Test
    fun testEmptyRemoteResponsePausesAutoRetryWithoutOffsetZeroFallback() = runTest {
        withContext(Dispatchers.Default) {
            val clock = FakeMonotonicClock(12_000L)
            val engine = ChatHistoryScrollPagingEngine(
                policy = ChatHistoryPagingPolicy(monotonicClockMs = { clock.nowMs }),
                readCoordinator = ReadRequestCoordinator(monotonicClockMs = { clock.nowMs }),
                taskScheduler = UnifiedTaskNetworkScheduler(clockMs = { clock.nowMs }),
                monotonicClockMs = { clock.nowMs },
            )
            try {
                val cid = "cas-empty-response"
                val scope = defaultScope(cascadeId = cid)
                val env = healthyWifiEnv(pageSteps = 50)
                val transport = FakePagingTransport(
                    scope = scope,
                    env = env,
                    totalServerSteps = 3701,
                    initialVisible = makeSteps(cid, 3651 until 3701),
                ) { _, _ ->
                    // Server returns empty slice for [3601, 3651)
                    emptyList()
                }

                val out = engine.requestEarlierHistoryPage(
                    ChatHistoryPageRequest(
                        cascadeId = cid,
                        beforeStepIndex = 3651,
                        pageSize = 50,
                        knownStepCount = 3701,
                        triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
                        applyToVisibleTimeline = false,
                    ),
                    transport,
                )
                assertTrue(out.steps.isEmpty())
                assertEquals(listOf(StepInterval(3601, 3651)), transport.fetchedRanges)
                assertTrue(transport.fetchedRanges.none { it.startIndex == 0 }, "Empty response must NEVER trigger offset=0 fallback")

                // Subsequent scroll and idle ticks MUST stay paused at boundary 3651 (no tight retry loop!).
                val steps = StepWindowMetrics(3651, 3651, 3701, true)
                val localEmpty = LocalDisplayWindowMetrics(40, 0, 0.0)
                val scrollTick = ViewportScrollSignals(800.0, 120.0, 1_200.0, isDragging = true)
                val nextScroll = engine.evaluateScrollUpdate(scope, scrollTick, steps, localEmpty, env, ChatHistoryTriggerSource.SCROLL_PROGRESS)
                assertEquals(RemotePagingAction.NONE, nextScroll.remotePlan.action)
                assertEquals("paused_at_failed_boundary", nextScroll.remotePlan.reason)
                assertEquals(ChatHistoryTopFeedbackKind.RETRYABLE_ERROR, nextScroll.topFeedback.kind)
                assertEquals(3651, nextScroll.topFeedback.failedBeforeStepIndex)

                val nextIdle = engine.evaluateScrollUpdate(scope, scrollTick, steps, localEmpty, env, ChatHistoryTriggerSource.POST_ENTRY_IDLE)
                assertEquals(RemotePagingAction.NONE, nextIdle.remotePlan.action)

                // Direct speculative request at the same boundary is also blocked by policy!
                val blockedSpec = engine.requestEarlierHistoryPage(
                    ChatHistoryPageRequest(
                        cascadeId = cid,
                        beforeStepIndex = 3651,
                        pageSize = 50,
                        knownStepCount = 3701,
                        triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
                        applyToVisibleTimeline = false,
                    ),
                    transport,
                )
                assertEquals(ChatHistoryPageSource.SKIPPED_POLICY_BLOCKED, blockedSpec.source)
                assertEquals(1, transport.fetchedRanges.size)

                // Explicit manual retry still works!
                val explicitDec = engine.evaluateScrollUpdate(scope, scrollTick, steps, localEmpty, env, ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY)
                assertEquals(RemotePagingAction.EXPLICIT_LOAD, explicitDec.remotePlan.action)
            } finally {
                engine.close()
            }
        }
    }

    @Test
    fun testConcurrentPolicyEvaluateAndLifecycleCallbacksAreLockFreeThreadSafe() = runTest {
        withContext(Dispatchers.Default) {
            val policy = ChatHistoryPagingPolicy()
            val env = healthyWifiEnv(pageSteps = 50)
            val steps = StepWindowMetrics(3651, 3651, 3701, true)
            val localEmpty = LocalDisplayWindowMetrics(40, 0, 0.0)

            val jobs = (0 until 6).map { worker ->
                async {
                    val scope = defaultScope(cascadeId = "cas-thread-$worker")
                    val range = StepInterval(3601, 3651)
                    repeat(150) { i ->
                        policy.evaluate(
                            scope = scope,
                            viewport = ViewportScrollSignals(800.0, (500 - (i % 400)).toDouble(), 900.0, isDragging = true),
                            steps = steps,
                            localWindow = localEmpty,
                            env = env,
                        )
                        when (i % 4) {
                            0 -> policy.onRemoteRequestStarted(scope, range, ChatHistoryTriggerSource.SCROLL_PROGRESS)
                            1 -> policy.onRemotePageArrived(scope, range, networkMs = 200L, tier = env.networkTier)
                            2 -> policy.onRemotePageFailed(scope, range, tier = env.networkTier, errorMessage = "err")
                            3 -> {
                                policy.onRemotePageCancelled(scope, range, tier = env.networkTier)
                                policy.clearFailureBoundary(scope.cascadeId)
                            }
                        }
                        policy.sessionSnapshot(scope)
                    }
                }
            }
            jobs.awaitAll()
            assertNotNull(policy.sessionSnapshot(defaultScope(cascadeId = "cas-thread-0")))
        }
    }

    @Test
    fun testDepthTwoAllowsTwoLeadPagesOnIdleAndScrollAndCapsAtTwoPages() {
        val clock = FakeMonotonicClock()
        val policy = ChatHistoryPagingPolicy(monotonicClockMs = { clock.nowMs })
        val scope = defaultScope(cascadeId = "cas-depth2")
        val env = healthyWifiEnv(tier = NetworkQualityTier.EXCELLENT_WIFI, pageSteps = 50).copy(
            adjacentPagePrefetchDepth = 2,
        )
        val localEmpty = LocalDisplayWindowMetrics(40, 0, 0.0)
        val idleViewport = ViewportScrollSignals(800.0, 900.0, 0.0, isPinnedToBottom = true)

        // 1. Idle prefetch page 1: [3601, 3651)
        val idle1 = policy.evaluate(
            scope = scope,
            viewport = idleViewport,
            steps = StepWindowMetrics(3651, 3651, 3701, true),
            localWindow = localEmpty,
            env = env,
            triggerSource = ChatHistoryTriggerSource.POST_ENTRY_IDLE,
        )
        assertEquals(RemotePagingAction.PREFETCH_TO_CACHE, idle1.remotePlan.action)
        assertEquals(StepInterval(3601, 3651), idle1.remotePlan.targetRange)
        policy.onRemoteRequestStarted(scope, StepInterval(3601, 3651), ChatHistoryTriggerSource.POST_ENTRY_IDLE)
        policy.onRemotePageArrived(scope, StepInterval(3601, 3651), networkMs = 600L, tier = env.networkTier)

        // 2. Idle prefetch page 2: [3551, 3601) allowed because depth == 2 and buffered == 50 < 100
        val idle2 = policy.evaluate(
            scope = scope,
            viewport = idleViewport,
            steps = StepWindowMetrics(3651, 3601, 3701, true),
            localWindow = localEmpty,
            env = env,
            triggerSource = ChatHistoryTriggerSource.POST_ENTRY_IDLE,
        )
        assertEquals(RemotePagingAction.PREFETCH_TO_CACHE, idle2.remotePlan.action)
        assertEquals(StepInterval(3551, 3601), idle2.remotePlan.targetRange)
        policy.onRemoteRequestStarted(scope, StepInterval(3551, 3601), ChatHistoryTriggerSource.POST_ENTRY_IDLE)
        policy.onRemotePageArrived(scope, StepInterval(3551, 3601), networkMs = 620L, tier = env.networkTier)

        // 3. Page 3 is blocked by max_lead_buffered_in_cache (buffered == 100 == 2 * 50)
        val idle3 = policy.evaluate(
            scope = scope,
            viewport = idleViewport,
            steps = StepWindowMetrics(3651, 3551, 3701, true),
            localWindow = localEmpty,
            env = env,
            triggerSource = ChatHistoryTriggerSource.POST_ENTRY_IDLE,
        )
        assertEquals(RemotePagingAction.NONE, idle3.remotePlan.action)
        assertEquals("max_lead_buffered_in_cache", idle3.remotePlan.reason)

        // 4. Scroll progress with only 1 page buffered ahead triggers page 2 immediately without waiting for second gesture.
        val scrollPolicy = ChatHistoryPagingPolicy(monotonicClockMs = { clock.nowMs })
        val scrollScope = defaultScope(cascadeId = "cas-depth2-scroll")
        scrollPolicy.onRemoteRequestStarted(scrollScope, StepInterval(3601, 3651), ChatHistoryTriggerSource.SCROLL_PROGRESS)
        scrollPolicy.onRemotePageArrived(scrollScope, StepInterval(3601, 3651), networkMs = 600L, tier = env.networkTier)
        val scroll2 = scrollPolicy.evaluate(
            scope = scrollScope,
            viewport = ViewportScrollSignals(800.0, 350.0, 900.0, isDragging = true),
            steps = StepWindowMetrics(3651, 3601, 3701, true),
            localWindow = localEmpty,
            env = env,
            triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
        )
        assertEquals(RemotePagingAction.PREFETCH_TO_CACHE, scroll2.remotePlan.action)
        assertEquals(StepInterval(3551, 3601), scroll2.remotePlan.targetRange)
    }

    @Test
    fun staleFailedBoundaryClearsWhenVisibleFloorAdvancesPastIt() {
        val policy = ChatHistoryPagingPolicy()
        val scope = ChatPagingScopeKey(
            accountKey = "acct",
            channel = "cloud_relay",
            hostId = "host-1",
            cascadeId = "cas-stale-boundary",
            connectionGeneration = 1L,
            dataVersion = 0L,
        )
        val env = ChatPagingEnvironmentState(
            networkTier = NetworkQualityTier.CELLULAR_5G,
            isNetworkReachable = true,
            isAppInForeground = true,
            recommendedRemotePageSteps = 60,
            adjacentPagePrefetchDepth = 1,
        )
        val local = LocalDisplayWindowMetrics(
            totalLocalDisplayItemCount = 50,
            hiddenLocalPrefixItemCount = 0,
            estimatedHiddenPrefixHeightPts = 0.0,
        )
        val topViewport = ViewportScrollSignals(
            viewportHeightPts = 800.0,
            distanceToLocalTopPts = 0.0,
            upwardVelocityPtsPerSec = 0.0,
            hasSettledInitialScroll = true,
        )
        val failedRange = StepInterval(120, 180)
        policy.onRemoteRequestStarted(scope, failedRange, ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY)
        policy.onRemotePageFailed(scope, failedRange, NetworkQualityTier.CELLULAR_5G, "Timed out")

        val atFailedBoundary = policy.evaluate(
            scope = scope,
            viewport = topViewport,
            steps = StepWindowMetrics(
                oldestLoadedStepIndex = 180,
                oldestContiguousCachedStepIndex = 180,
                knownTotalStepCount = 209,
                hasUnloadedServerHistoryPrefix = true,
                loadedStepsNotEmpty = true,
            ),
            localWindow = local,
            env = env,
        )
        assertEquals(HistoryPaginationPhase.RETRYABLE_ERROR, atFailedBoundary.topState.phase)

        val afterStreamWidened = policy.evaluate(
            scope = scope,
            viewport = topViewport,
            steps = StepWindowMetrics(
                oldestLoadedStepIndex = 159,
                oldestContiguousCachedStepIndex = 159,
                knownTotalStepCount = 209,
                hasUnloadedServerHistoryPrefix = true,
                loadedStepsNotEmpty = true,
            ),
            localWindow = local,
            env = env,
        )
        assertEquals(HistoryPaginationPhase.IDLE, afterStreamWidened.topState.phase)

        // Clearing the stale boundary when step 0 actually lands allows EXHAUSTED_EARLIEST.
        policy.clearFailureBoundary(scope.cascadeId)
        val afterReachedZero = policy.evaluate(
            scope = scope,
            viewport = topViewport,
            steps = StepWindowMetrics(
                oldestLoadedStepIndex = 0,
                oldestContiguousCachedStepIndex = 0,
                knownTotalStepCount = 209,
                hasUnloadedServerHistoryPrefix = false,
                hasConfirmedBeginningOfHistory = true,
                loadedStepsNotEmpty = true,
            ),
            localWindow = local,
            env = env,
        )
        assertEquals(HistoryPaginationPhase.EXHAUSTED_EARLIEST, afterReachedZero.topState.phase)
    }

    @Test
    fun openScreenFillFillsUpToThreePagesStopsWhenScrollableAndNeverRestartsWhileOpen() {
        fun input(
            hasMeasuredScrollability: Boolean = true,
            isContentScrollable: Boolean = false,
            isPinnedToBottom: Boolean = true,
            isUserDragging: Boolean = false,
            hiddenLocalPrefixCount: Int = 0,
            bufferedCachedSteps: Int = 0,
            hasUnloadedServerHistoryPrefix: Boolean = true,
            oldestLoadedStepIndex: Int = 300,
            isConnecting: Boolean = false,
            isRemoteLoadInFlight: Boolean = false,
            hasFailedBoundary: Boolean = false,
            canFetchFromServer: Boolean = true,
        ) = ChatOpenScreenFillInput(
            hasRenderedItems = true,
            hasSettledInitialScroll = true,
            hasMeasuredScrollability = hasMeasuredScrollability,
            isContentScrollable = isContentScrollable,
            isPinnedToBottom = isPinnedToBottom,
            isUserDragging = isUserDragging,
            hiddenLocalPrefixCount = hiddenLocalPrefixCount,
            bufferedCachedSteps = bufferedCachedSteps,
            hasUnloadedServerHistoryPrefix = hasUnloadedServerHistoryPrefix,
            oldestLoadedStepIndex = oldestLoadedStepIndex,
            isInitialStepsLoading = false,
            isAwaitingHistoricalPrefix = false,
            isConnecting = isConnecting,
            isRemoteLoadInFlight = isRemoteLoadInFlight,
            isLocalExpandInFlight = false,
            isPullRefreshing = false,
            hasFailedBoundary = hasFailedBoundary,
            canFetchFromServer = canFetchFromServer,
            isVerificationMode = false,
        )

        var state = ChatOpenScreenFillState()
        val waitMeasure = ChatOpenScreenFillPolicy.step(state, input(hasMeasuredScrollability = false))
        assertEquals(ChatOpenScreenFillAction.WAIT, waitMeasure.action)
        assertFalse(waitMeasure.nextState.isSettled)

        val revealLocal = ChatOpenScreenFillPolicy.step(state, input(hiddenLocalPrefixCount = 5))
        assertEquals(ChatOpenScreenFillAction.REVEAL_LOCAL, revealLocal.action)
        assertEquals(0, revealLocal.nextState.remotePagesFetched)
        state = revealLocal.nextState

        val revealCached = ChatOpenScreenFillPolicy.step(state, input(bufferedCachedSteps = 30))
        assertEquals(ChatOpenScreenFillAction.REVEAL_CACHED, revealCached.action)
        assertEquals(0, revealCached.nextState.remotePagesFetched)
        state = revealCached.nextState

        val page1 = ChatOpenScreenFillPolicy.step(state, input(oldestLoadedStepIndex = 300))
        assertEquals(ChatOpenScreenFillAction.FETCH_REMOTE_PAGE, page1.action)
        assertEquals(1, page1.nextState.remotePagesFetched)
        state = page1.nextState

        val waitInFlight = ChatOpenScreenFillPolicy.step(state, input(oldestLoadedStepIndex = 300, isRemoteLoadInFlight = true))
        assertEquals(ChatOpenScreenFillAction.WAIT, waitInFlight.action)

        val page2 = ChatOpenScreenFillPolicy.step(state, input(oldestLoadedStepIndex = 220))
        assertEquals(ChatOpenScreenFillAction.FETCH_REMOTE_PAGE, page2.action)
        assertEquals(2, page2.nextState.remotePagesFetched)
        state = page2.nextState

        val page3 = ChatOpenScreenFillPolicy.step(state, input(oldestLoadedStepIndex = 140))
        assertEquals(ChatOpenScreenFillAction.FETCH_REMOTE_PAGE, page3.action)
        assertEquals(3, page3.nextState.remotePagesFetched)
        state = page3.nextState

        val capped = ChatOpenScreenFillPolicy.step(state, input(oldestLoadedStepIndex = 60))
        assertEquals(ChatOpenScreenFillAction.SETTLE, capped.action)
        assertTrue(capped.nextState.isSettled)
        state = capped.nextState

        val afterLiveUpdate = ChatOpenScreenFillPolicy.step(state, input(oldestLoadedStepIndex = 60, isContentScrollable = false))
        assertEquals(ChatOpenScreenFillAction.SETTLE, afterLiveUpdate.action)
        assertTrue(afterLiveUpdate.nextState.isSettled)

        var earlyState = ChatOpenScreenFillState()
        earlyState = ChatOpenScreenFillPolicy.step(earlyState, input(oldestLoadedStepIndex = 200)).nextState
        val filled = ChatOpenScreenFillPolicy.step(earlyState, input(oldestLoadedStepIndex = 120, isContentScrollable = true))
        assertEquals(ChatOpenScreenFillAction.SETTLE, filled.action)
        assertEquals(1, filled.nextState.remotePagesFetched)
        assertTrue(filled.nextState.isSettled)

        val connecting = ChatOpenScreenFillPolicy.step(ChatOpenScreenFillState(), input(isConnecting = true, canFetchFromServer = false))
        assertEquals(ChatOpenScreenFillAction.WAIT, connecting.action)
        assertFalse(connecting.nextState.isSettled)

        // Offline waits (never settles), even when dragging or not pinned to bottom.
        val offline = ChatOpenScreenFillPolicy.step(ChatOpenScreenFillState(), input(isConnecting = false, canFetchFromServer = false))
        assertEquals(ChatOpenScreenFillAction.WAIT, offline.action)
        assertFalse(offline.nextState.isSettled)
        assertEquals(0, offline.nextState.remotePagesFetched)

        val offlineDragging = ChatOpenScreenFillPolicy.step(
            offline.nextState,
            input(isUserDragging = true, canFetchFromServer = false),
        )
        assertEquals(ChatOpenScreenFillAction.WAIT, offlineDragging.action)
        assertFalse(offlineDragging.nextState.isSettled)

        val offlineUnpinned = ChatOpenScreenFillPolicy.step(
            offlineDragging.nextState,
            input(isPinnedToBottom = false, canFetchFromServer = false),
        )
        assertEquals(ChatOpenScreenFillAction.WAIT, offlineUnpinned.action)
        assertFalse(offlineUnpinned.nextState.isSettled)

        // What the phone has locally still reveals immediately while offline.
        val offlineLocal = ChatOpenScreenFillPolicy.step(
            offlineUnpinned.nextState,
            input(hiddenLocalPrefixCount = 3, canFetchFromServer = false),
        )
        assertEquals(ChatOpenScreenFillAction.REVEAL_LOCAL, offlineLocal.action)
        assertFalse(offlineLocal.nextState.isSettled)

        val offlineCached = ChatOpenScreenFillPolicy.step(
            offlineLocal.nextState,
            input(bufferedCachedSteps = 20, canFetchFromServer = false),
        )
        assertEquals(ChatOpenScreenFillAction.REVEAL_CACHED, offlineCached.action)
        assertFalse(offlineCached.nextState.isSettled)

        // When the computer comes back (even an hour later), filling starts again and fetches up to 3 answered pages.
        val resumed1 = ChatOpenScreenFillPolicy.step(
            offlineCached.nextState,
            input(oldestLoadedStepIndex = 300, canFetchFromServer = true),
        )
        assertEquals(ChatOpenScreenFillAction.FETCH_REMOTE_PAGE, resumed1.action)
        assertEquals(1, resumed1.nextState.remotePagesFetched)

        // A page asked for before the computer went away doesn't count as failed or as one of the three.
        val droppedOffline = ChatOpenScreenFillPolicy.step(
            resumed1.nextState,
            input(oldestLoadedStepIndex = 300, hasFailedBoundary = true, canFetchFromServer = false),
        )
        assertEquals(ChatOpenScreenFillAction.WAIT, droppedOffline.action)
        assertFalse(droppedOffline.nextState.isSettled)
        assertEquals(0, droppedOffline.nextState.remotePagesFetched)
        assertEquals(null, droppedOffline.nextState.activeRemotePageBeforeStepIndex)

        // Back online again: all 3 answered pages are still available.
        var recoveredState = droppedOffline.nextState
        for ((expectedCount, oldest) in listOf(1 to 300, 2 to 220, 3 to 140)) {
            val step = ChatOpenScreenFillPolicy.step(recoveredState, input(oldestLoadedStepIndex = oldest, canFetchFromServer = true))
            assertEquals(ChatOpenScreenFillAction.FETCH_REMOTE_PAGE, step.action)
            assertEquals(expectedCount, step.nextState.remotePagesFetched)
            recoveredState = step.nextState
        }
        val cappedAfterRecovery = ChatOpenScreenFillPolicy.step(recoveredState, input(oldestLoadedStepIndex = 60, canFetchFromServer = true))
        assertEquals(ChatOpenScreenFillAction.SETTLE, cappedAfterRecovery.action)
        assertTrue(cappedAfterRecovery.nextState.isSettled)

        // Online failure and zero progress online still settle.
        val failedOnline = ChatOpenScreenFillPolicy.step(
            ChatOpenScreenFillState(),
            input(hasFailedBoundary = true, canFetchFromServer = true),
        )
        assertEquals(ChatOpenScreenFillAction.SETTLE, failedOnline.action)
        assertTrue(failedOnline.nextState.isSettled)

        val noProgressState = ChatOpenScreenFillPolicy.step(ChatOpenScreenFillState(), input(oldestLoadedStepIndex = 200)).nextState
        val stalled = ChatOpenScreenFillPolicy.step(noProgressState, input(oldestLoadedStepIndex = 200))
        assertEquals(ChatOpenScreenFillAction.SETTLE, stalled.action)
        assertTrue(stalled.nextState.isSettled)

        val dragging = ChatOpenScreenFillPolicy.step(ChatOpenScreenFillState(), input(isUserDragging = true))
        assertEquals(ChatOpenScreenFillAction.SETTLE, dragging.action)
    }

    @Test
    fun watchEarlierHistorySliceSucceedsWhileSuspendedBridgesCacheAndLeavesPhoneTimelineAlone() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-watch-bg-history"
            val json = Json { ignoreUnknownKeys = true }
            val rangesMutex = Mutex()
            val recordedRanges = mutableListOf<Pair<Int, Int>>()
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                val bodyBytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                when {
                    path.endsWith("/GetWorkspaceInfos") ->
                        respond("""{"workspaceInfos":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    path.endsWith("/GetAllCascadeTrajectories") ->
                        respond("""{"trajectorySummaries":{}}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    path.endsWith("/StreamAgentStateUpdates") -> {
                        val jsonText = if (bodyBytes.size > 5) bodyBytes.copyOfRange(5, bodyBytes.size).decodeToString() else "{}"
                        val obj = json.parseToJsonElement(jsonText) as JsonObject
                        val bounds = obj["initialStepsPageBounds"] as? JsonObject
                        val s = (bounds?.get("startIndex") as? JsonPrimitive)?.intOrNull ?: 0
                        val e = (bounds?.get("endIndexExclusive") as? JsonPrimitive)?.intOrNull ?: 200
                        rangesMutex.withLock { recordedRanges.add(s to e) }
                        val indices = (s until e).joinToString(",")
                        val steps = (s until e).joinToString(",") { idx ->
                            """{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Watch #$idx"}}"""
                        }
                        val frame = """{"update":{"conversationId":"$cid","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[$indices],"totalLength":200,"steps":[$steps]}}}}"""
                        val framed = ConnectEnvelope.encode(frame.encodeToByteArray()) +
                            ConnectEnvelope.encode("{}".encodeToByteArray(), flags = ConnectEnvelopeFlags.END_STREAM)
                        respond(framed, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/connect+json"))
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
                        host = host, csrfToken = csrf, sessionCookie = cookie, authUser = authUser,
                        resolvedInstanceUuid = resolvedUuid, relayApiKey = relayApiKey, tlsConfig = tlsConfig,
                        httpClientOverride = HttpClient(engine),
                    )
                },
            )
            try {
                coordinator.connectDirectLan("http://127.0.0.1:42139", "csrf-watch", "demo-mac", startSummaryStream = false)
                coordinator.chatStore.seedCachedSteps(cid, makeSteps(cid, 180 until 200, label = "Tail"))
                coordinator.chatStore.setActiveCascade(cid)

                // Suspend iPhone foreground networking (simulates locked / backgrounded iPhone).
                coordinator.onBackground()
                assertTrue(coordinator.connectionStore.state.value.isNetworkingSuspended)

                // Foreground paging still respects suspension, while Watch background paging succeeds.
                assertFailsWith<AntigravityRpcError.HttpError> {
                    coordinator.loadEarlierHistorySlice(cid, 180, 20, 200, false, null)
                }

                val page1 = coordinator.loadWatchEarlierHistorySlice(cid, 180, 20, 200, false, null)
                assertEquals((160 until 180).toList(), page1.map { it.stepIndex })
                // iPhone visible timeline and top-loading state remain completely undisturbed.
                assertEquals(180, coordinator.chatState.value.stepsByCascadeId[cid]?.first()?.stepIndex)
                assertFalse(coordinator.chatState.value.isLoadingEarlierHistory)

                // Partial range-cache overlap: [150, 160) already cached, [140, 150) missing -> returns contiguous [140, 160).
                coordinator.chatStore.recordConfirmedStepsInRangeCache(cid, makeSteps(cid, 150 until 160, label = "Cached"))
                val page2 = coordinator.loadWatchEarlierHistorySlice(cid, 160, 20, 200, false, null)
                assertEquals((140 until 160).toList(), page2.map { it.stepIndex })
                assertEquals(listOf(160 to 180, 140 to 150), rangesMutex.withLock { recordedRanges.toList() })
                assertEquals(180, coordinator.chatState.value.stepsByCascadeId[cid]?.first()?.stepIndex)
            } finally {
                coordinator.close()
            }
        }
    }
}
