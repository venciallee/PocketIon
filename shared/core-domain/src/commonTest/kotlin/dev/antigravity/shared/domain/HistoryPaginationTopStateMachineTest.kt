package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.StepInterval
import dev.antigravity.shared.model.StepWriteSemantics
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.NetworkQualityTier
import dev.antigravity.shared.protocol.ReadRequestCoordinator
import dev.antigravity.shared.protocol.ReadRequestPriority
import dev.antigravity.shared.protocol.UnifiedTaskNetworkScheduler
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Deterministic controllable-clock unit tests for the unified Chat History Top Loading Feedback
 * state machine (`HistoryPaginationTopState` / `HistoryPaginationPhase`).
 */
class HistoryPaginationTopStateMachineTest {

    private class FakeMonotonicClock(var nowMs: Long = 20_000L) {
        fun advanceBy(deltaMs: Long) {
            nowMs += deltaMs
        }
    }

    private fun makeSteps(cascadeId: String, indices: IntRange, label: String = "Msg"): List<CascadeStep> =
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
        cascadeId: String = "cas-topfb-1",
        generation: Long = 1L,
        dataVersion: Long = 1L,
    ): ChatPagingScopeKey = ChatPagingScopeKey(
        accountKey = "acct-demo",
        channel = "cloud-relay",
        hostId = "host-demo-1",
        cascadeId = cascadeId,
        connectionGeneration = generation,
        dataVersion = dataVersion,
    )

    private fun healthyWifiEnv(
        pageSteps: Int = 50,
        reachable: Boolean = true,
    ): ChatPagingEnvironmentState = ChatPagingEnvironmentState(
        networkTier = NetworkQualityTier.NORMAL_WIFI,
        adjacentPagePrefetchDepth = 1,
        recommendedRemotePageSteps = pageSteps,
        isNetworkReachable = reachable,
        enableSpeculativePreload = true,
        isAppInForeground = true,
    )

    private class RecordingPagingTransport(
        var scope: ChatPagingScopeKey,
        var env: ChatPagingEnvironmentState,
        initialVisible: List<CascadeStep>,
        initialCache: List<CascadeStep> = initialVisible,
        val onFetch: suspend (StepInterval, ReadRequestPriority) -> List<CascadeStep>,
    ) : ChatHistoryPagingTransport {
        private val lock = Mutex()
        private val _fetchedRanges = MutableStateFlow<List<StepInterval>>(emptyList())
        private val _fetchedPriorities = MutableStateFlow<List<ReadRequestPriority>>(emptyList())
        private val _explicitLoadingEvents = MutableStateFlow<List<Boolean>>(emptyList())
        private val _prefetchLoadingEvents = MutableStateFlow<List<Boolean>>(emptyList())
        private val _topStateEvents = MutableStateFlow<List<HistoryPaginationTopState>>(emptyList())
        private val visibleState = MutableStateFlow(CascadeStep.canonicalizeSteps(initialVisible))
        private val rangeCacheState = MutableStateFlow(initialCache.associateBy { it.stepIndex })

        val fetchedRanges: List<StepInterval> get() = _fetchedRanges.value
        val fetchedPriorities: List<ReadRequestPriority> get() = _fetchedPriorities.value
        val explicitLoadingEvents: List<Boolean> get() = _explicitLoadingEvents.value
        val prefetchLoadingEvents: List<Boolean> get() = _prefetchLoadingEvents.value
        val topStateEvents: List<HistoryPaginationTopState> get() = _topStateEvents.value

        override suspend fun currentScope(
            cascadeId: String,
            instanceUuidOverride: String?,
            isCloud: Boolean,
        ): ChatPagingScopeKey = scope.copy(cascadeId = cascadeId)

        override suspend fun currentNetworkTier(): NetworkQualityTier = env.networkTier

        override suspend fun currentEnvironmentState(
            cascadeId: String,
            isCloud: Boolean,
        ): ChatPagingEnvironmentState = env

        override suspend fun currentRecommendedPageSize(cascadeId: String): Int =
            env.recommendedRemotePageSteps

        override suspend fun currentEstimatedBytesPerStep(cascadeId: String): Long = 2_048L

        override fun cachedRangeSteps(cascadeId: String): List<CascadeStep> =
            rangeCacheState.value.values.sortedBy { it.stepIndex }

        override fun visibleSteps(cascadeId: String): List<CascadeStep> = visibleState.value

        override fun recordStepsInRangeCache(cascadeId: String, steps: List<CascadeStep>) {
            rangeCacheState.update { prev ->
                val next = prev.toMutableMap()
                for (s in steps) {
                    next[s.stepIndex] = s
                }
                next
            }
        }

        override fun applyMergedStepsToVisibleTimeline(
            cascadeId: String,
            mergedSteps: List<CascadeStep>,
            knownTotalStepCount: Int,
        ): List<CascadeStep> {
            val canonical = CascadeStep.canonicalizeSteps(mergedSteps)
            visibleState.value = canonical
            recordStepsInRangeCache(cascadeId, canonical)
            return canonical
        }

        override fun onExplicitLoadingStateChanged(cascadeId: String, isLoading: Boolean) {
            _explicitLoadingEvents.update { it + isLoading }
        }

        override fun onPrefetchLoadingStateChanged(cascadeId: String, isPrefetching: Boolean) {
            _prefetchLoadingEvents.update { it + isPrefetching }
        }

        override fun onHistoryPaginationTopStateChanged(cascadeId: String, topState: HistoryPaginationTopState) {
            _topStateEvents.update { it + topState }
        }

        fun appendLiveConfirmedSteps(newSteps: List<CascadeStep>) {
            var updated: List<CascadeStep> = emptyList()
            visibleState.update { prev ->
                updated = CascadeStep.mergeStepSlicesWithSemantics(
                    existing = prev,
                    incoming = newSteps,
                    writeSemantics = StepWriteSemantics.LIVE_DELTA,
                ).steps
                updated
            }
            recordStepsInRangeCache(scope.cascadeId, updated)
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
            lock.withLock {
                _fetchedRanges.update { it + interval }
                _fetchedPriorities.update { it + priority }
            }
            return onFetch(interval, priority)
        }
    }

    @Test
    fun testSlowNetworkSilentAwayFromTopThenShowsLoadingAtTopAndClearsOnArrival() = runTest {
        withContext(Dispatchers.Default) {
            val clock = FakeMonotonicClock(10_000L)
            val policy = ChatHistoryPagingPolicy(monotonicClockMs = { clock.nowMs })
            val engine = ChatHistoryScrollPagingEngine(
                policy = policy,
                monotonicClockMs = { clock.nowMs },
                dispatcher = Dispatchers.Default,
                readCoordinator = ReadRequestCoordinator(monotonicClockMs = { clock.nowMs }, dispatcher = Dispatchers.Default),
                taskScheduler = UnifiedTaskNetworkScheduler(clockMs = { clock.nowMs }),
            )
            try {
                val cid = "cas-slow-net"
                val scope = defaultScope(cascadeId = cid)
                val env = healthyWifiEnv(pageSteps = 50)
                val rpcStarted = CompletableDeferred<Unit>()
                val rpcGate = CompletableDeferred<Unit>()
                val transport = RecordingPagingTransport(
                    scope = scope,
                    env = env,
                    initialVisible = makeSteps(cid, 200 until 250),
                ) { interval, _ ->
                    rpcStarted.complete(Unit)
                    rpcGate.await()
                    clock.advanceBy(1_800L)
                    makeSteps(cid, interval.startIndex until interval.endIndexExclusive)
                }

                // 1. User is scrolled away from top -> start silent background prefetch.
                val prefetchDeferred = async {
                    engine.requestEarlierHistoryPage(
                        ChatHistoryPageRequest(
                            cascadeId = cid,
                            beforeStepIndex = 200,
                            pageSize = 50,
                            knownStepCount = 250,
                            triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
                            applyToVisibleTimeline = false,
                        ),
                        transport,
                    )
                }
                rpcStarted.await()

                // Away from top: phase MUST stay IDLE (silent), with isSilentPrefetchInFlight = true.
                val midScrollDecision = engine.evaluateScrollUpdate(
                    scope = scope,
                    viewport = ViewportScrollSignals(800.0, 260.0, 450.0, isDragging = true, isAtTopBoundary = false),
                    steps = StepWindowMetrics(200, 200, 250, hasUnloadedServerHistoryPrefix = true),
                    localWindow = LocalDisplayWindowMetrics(50, 0, 0.0),
                    env = env,
                    triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
                )
                assertEquals(HistoryPaginationPhase.IDLE, midScrollDecision.topState.phase)
                assertFalse(midScrollDecision.topState.shouldShowTopLoading)
                assertTrue(midScrollDecision.topState.isSilentPrefetchInFlight)
                assertEquals(HistoryPaginationPhase.IDLE, engine.topStateFor(cid).phase)

                // 2. User arrives at top while slow network RPC is still in flight -> switches immediately to LOADING_REMOTE!
                val atTopDecision = engine.evaluateScrollUpdate(
                    scope = scope,
                    viewport = ViewportScrollSignals(800.0, 0.0, 600.0, isDragging = true, isAtTopBoundary = true),
                    steps = StepWindowMetrics(200, 200, 250, hasUnloadedServerHistoryPrefix = true),
                    localWindow = LocalDisplayWindowMetrics(50, 0, 0.0),
                    env = env,
                    triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
                )
                assertEquals(HistoryPaginationPhase.LOADING_REMOTE, atTopDecision.topState.phase)
                assertTrue(atTopDecision.topState.shouldShowTopLoading)
                assertTrue(atTopDecision.topState.wasPromotedFromSilentPrefetch)
                assertEquals(HistoryPaginationPhase.LOADING_REMOTE, engine.topStateFor(cid).phase)

                // 3. Slow network RPC completes -> reveals into visible timeline & clears loading cleanly!
                rpcGate.complete(Unit)
                val outcome = prefetchDeferred.await()

                assertEquals(1, transport.fetchedRanges.size, "Must issue exact 1 RPC total with zero duplicates")
                assertTrue(outcome.wasPromotedFromSilentPrefetch)
                assertTrue(outcome.appliedToVisibleTimeline)
                assertEquals(150, transport.visibleSteps(cid).first().stepIndex)
                assertEquals(HistoryPaginationPhase.IDLE, engine.topStateFor(cid).phase)
                assertFalse(engine.topStateFor(cid).shouldShowTopLoading)
                assertEquals(listOf(true, false), transport.explicitLoadingEvents)
                assertEquals(listOf(true, false), transport.prefetchLoadingEvents)
            } finally {
                engine.close()
            }
        }
    }

    @Test
    fun testHittingTopDuringInFlightSilentPrefetchPromotesWithoutDuplicateRpcAndSurvivesSpeculativeCancel() = runTest {
        withContext(Dispatchers.Default) {
            val clock = FakeMonotonicClock(30_000L)
            val policy = ChatHistoryPagingPolicy(monotonicClockMs = { clock.nowMs })
            val engine = ChatHistoryScrollPagingEngine(
                policy = policy,
                monotonicClockMs = { clock.nowMs },
                dispatcher = Dispatchers.Default,
                readCoordinator = ReadRequestCoordinator(monotonicClockMs = { clock.nowMs }, dispatcher = Dispatchers.Default),
                taskScheduler = UnifiedTaskNetworkScheduler(clockMs = { clock.nowMs }),
            )
            try {
                val cid = "cas-promote-dedup"
                val scope = defaultScope(cascadeId = cid)
                val env = healthyWifiEnv(pageSteps = 50)
                val rpcStarted = CompletableDeferred<Unit>()
                val rpcGate = CompletableDeferred<Unit>()
                val transport = RecordingPagingTransport(
                    scope = scope,
                    env = env,
                    initialVisible = makeSteps(cid, 300 until 350),
                ) { interval, _ ->
                    rpcStarted.complete(Unit)
                    rpcGate.await()
                    clock.advanceBy(400L)
                    makeSteps(cid, interval.startIndex until interval.endIndexExclusive)
                }

                // Start silent idle prefetch for [250, 300).
                val silentJob = async {
                    engine.requestEarlierHistoryPage(
                        ChatHistoryPageRequest(
                            cascadeId = cid,
                            beforeStepIndex = 300,
                            pageSize = 50,
                            knownStepCount = 350,
                            triggerSource = ChatHistoryTriggerSource.POST_ENTRY_IDLE,
                            applyToVisibleTimeline = false,
                        ),
                        transport,
                    )
                }
                rpcStarted.await()
                assertEquals(HistoryPaginationPhase.IDLE, engine.topStateFor(cid).phase)
                assertTrue(engine.topStateFor(cid).isSilentPrefetchInFlight)

                // User hits top -> direct promotion reuses the exact in-flight request!
                val promo = engine.promoteInFlightPrefetchToUserWaiting(
                    cascadeId = cid,
                    beforeStepIndex = 300,
                    revealOnCompletion = true,
                )
                assertTrue(promo.promoted)
                assertEquals(StepInterval(250, 300), promo.activeRange)
                assertEquals(HistoryPaginationPhase.LOADING_REMOTE, promo.topState.phase)
                assertTrue(promo.topState.wasPromotedFromSilentPrefetch)
                assertFalse(promo.topState.isSilentPrefetchInFlight)
                assertTrue(promo.topState.isRemoteLoadInFlight)

                // Even if an explicit request ALSO fires for the same boundary, ReadRequestCoordinator coalesces (0 duplicate RPCs).
                val explicitCoalesced = async {
                    engine.requestEarlierHistoryPage(
                        ChatHistoryPageRequest(
                            cascadeId = cid,
                            beforeStepIndex = 300,
                            pageSize = 50,
                            knownStepCount = 350,
                            triggerSource = ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY,
                            applyToVisibleTimeline = true,
                        ),
                        transport,
                    )
                }

                // Deterministically wait until explicitCoalesced has joined the in-flight RPC before releasing gate.
                var spins = 0
                while (engine.readCoordinatorStats().inFlightCoalescedHits < 1L && spins < 500) {
                    kotlinx.coroutines.delay(5L)
                    spins += 1
                }
                assertTrue(engine.readCoordinatorStats().inFlightCoalescedHits >= 1L)

                // Speculative cancellation after promotion MUST NOT cancel the promoted user-waiting request.
                engine.cancelSpeculativePrefetch(cid, reason = "fast_downward_reversal")
                assertEquals(0, engine.activeSpeculativeJobCount(cid))

                rpcGate.complete(Unit)
                val silentOutcome = silentJob.await()
                val explicitOutcome = explicitCoalesced.await()

                assertEquals(1, transport.fetchedRanges.size, "ZERO duplicate RPCs allowed on top promotion/coalescing")
                assertEquals(StepInterval(250, 300), transport.fetchedRanges.single())
                assertTrue(silentOutcome.wasPromotedFromSilentPrefetch)
                assertTrue(silentOutcome.appliedToVisibleTimeline)
                assertEquals(ChatHistoryPageSource.COALESCED_IN_FLIGHT, explicitOutcome.source)
                assertEquals(250, transport.visibleSteps(cid).first().stepIndex)
                assertEquals(HistoryPaginationPhase.IDLE, engine.topStateFor(cid).phase)
            } finally {
                engine.close()
            }
        }
    }

    @Test
    fun testPromotedPrefetchAndCoalescedExplicitFinishingTogetherAlwaysEndIdle() = runTest {
        // The promoted silent prefetch and the explicit request coalesced onto it finish on different
        // threads at almost the same moment. Whichever publishes last must not leave LOADING_REMOTE
        // behind from a stale view of the in-flight operations.
        withContext(Dispatchers.Default) {
            repeat(40) { iteration ->
                val clock = FakeMonotonicClock(40_000L)
                val engine = ChatHistoryScrollPagingEngine(
                    policy = ChatHistoryPagingPolicy(monotonicClockMs = { clock.nowMs }),
                    monotonicClockMs = { clock.nowMs },
                    dispatcher = Dispatchers.Default,
                    readCoordinator = ReadRequestCoordinator(monotonicClockMs = { clock.nowMs }, dispatcher = Dispatchers.Default),
                    taskScheduler = UnifiedTaskNetworkScheduler(clockMs = { clock.nowMs }),
                )
                try {
                    val cid = "cas-finish-race-$iteration"
                    val rpcStarted = CompletableDeferred<Unit>()
                    val rpcGate = CompletableDeferred<Unit>()
                    val transport = RecordingPagingTransport(
                        scope = defaultScope(cascadeId = cid),
                        env = healthyWifiEnv(pageSteps = 50),
                        initialVisible = makeSteps(cid, 300 until 350),
                    ) { interval, _ ->
                        rpcStarted.complete(Unit)
                        rpcGate.await()
                        makeSteps(cid, interval.startIndex until interval.endIndexExclusive)
                    }
                    fun pageRequest(source: ChatHistoryTriggerSource, apply: Boolean) = ChatHistoryPageRequest(
                        cascadeId = cid,
                        beforeStepIndex = 300,
                        pageSize = 50,
                        knownStepCount = 350,
                        triggerSource = source,
                        applyToVisibleTimeline = apply,
                    )
                    val silentJob = async {
                        engine.requestEarlierHistoryPage(pageRequest(ChatHistoryTriggerSource.POST_ENTRY_IDLE, false), transport)
                    }
                    rpcStarted.await()
                    assertTrue(engine.promoteInFlightPrefetchToUserWaiting(cid, 300, revealOnCompletion = true).promoted)
                    val explicitJob = async {
                        engine.requestEarlierHistoryPage(pageRequest(ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY, true), transport)
                    }
                    var spins = 0
                    while (engine.readCoordinatorStats().inFlightCoalescedHits < 1L && spins < 500) {
                        kotlinx.coroutines.delay(5L)
                        spins += 1
                    }
                    rpcGate.complete(Unit)
                    silentJob.await()
                    explicitJob.await()
                    assertEquals(
                        HistoryPaginationPhase.IDLE,
                        engine.topStateFor(cid).phase,
                        "iteration $iteration left the top state loading after both requests finished",
                    )
                } finally {
                    engine.close()
                }
            }
        }
    }

    @Test
    fun testAPageThatNeverComesEndsInARetryInsteadOfLoadingForever() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val clock = { testScheduler.currentTime }
        val engine = ChatHistoryScrollPagingEngine(
            policy = ChatHistoryPagingPolicy(monotonicClockMs = clock),
            monotonicClockMs = clock,
            dispatcher = dispatcher,
            readCoordinator = ReadRequestCoordinator(monotonicClockMs = clock, dispatcher = dispatcher),
            taskScheduler = UnifiedTaskNetworkScheduler(clockMs = clock),
        )
        try {
            val cid = "cas-stuck-page"
            var isStuck = true
            val transport = RecordingPagingTransport(
                scope = defaultScope(cascadeId = cid),
                env = healthyWifiEnv(pageSteps = 50),
                initialVisible = makeSteps(cid, 200 until 250),
            ) { interval, _ ->
                if (isStuck) awaitCancellation()
                makeSteps(cid, interval.startIndex until interval.endIndexExclusive)
            }
            fun page(source: ChatHistoryTriggerSource) = ChatHistoryPageRequest(
                cascadeId = cid,
                beforeStepIndex = 200,
                pageSize = 50,
                knownStepCount = 250,
                triggerSource = source,
                applyToVisibleTimeline = source == ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY,
            )

            // A silent prefetch that never got its turn leaves nothing behind.
            assertFailsWith<AntigravityRpcError.HttpError> {
                engine.requestEarlierHistoryPage(page(ChatHistoryTriggerSource.SCROLL_PROGRESS), transport)
            }
            assertEquals(HistoryPaginationPhase.IDLE, transport.topStateEvents.last().phase)

            val startedAtMs = testScheduler.currentTime
            val error = assertFailsWith<AntigravityRpcError.HttpError> {
                engine.requestEarlierHistoryPage(page(ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY), transport)
            }
            assertEquals(504, error.statusCode)
            assertEquals(ChatHistoryPagingConstants.PAGE_WAIT_DEADLINE_MS, testScheduler.currentTime - startedAtMs)
            assertEquals(HistoryPaginationPhase.RETRYABLE_ERROR, transport.topStateEvents.last().phase)
            assertEquals(false, transport.explicitLoadingEvents.last())

            // By the time the user taps retry, the stuck request is gone.
            delay(1_000L)
            isStuck = false
            val retried = engine.requestEarlierHistoryPage(page(ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY), transport)
            assertTrue(retried.appliedToVisibleTimeline)
            assertEquals(HistoryPaginationPhase.IDLE, transport.topStateEvents.last().phase)
        } finally {
            engine.close()
        }
    }

    @Test
    fun testLocalExpand150msThresholdInstantRevealZeroFlickerVsDelayedLoading() {
        val clock = FakeMonotonicClock(50_000L)
        val policy = ChatHistoryPagingPolicy(monotonicClockMs = { clock.nowMs })
        val engine = ChatHistoryScrollPagingEngine(
            policy = policy,
            monotonicClockMs = { clock.nowMs },
        )
        val scope = defaultScope(cascadeId = "cas-local-150")
        assertEquals(150L, ChatHistoryPagingConstants.LOCAL_EXPAND_LOADING_DELAY_MS)

        // Case A: Fast local expand completing at <= 150ms -> NEVER emits LOADING_LOCAL_DELAYED.
        val startedFast = engine.beginLocalHistoryExpand(scope, isAtTopBoundary = true, nowMonotonicMs = clock.nowMs)
        assertEquals(HistoryPaginationPhase.IDLE, startedFast.phase)
        assertFalse(startedFast.shouldShowTopLoading)
        assertTrue(startedFast.isLocalExpandPending)

        clock.advanceBy(100L)
        val at100ms = engine.pollLocalHistoryExpandDelay(scope, isAtTopBoundary = true, nowMonotonicMs = clock.nowMs)
        assertEquals(HistoryPaginationPhase.IDLE, at100ms.phase)
        assertFalse(at100ms.shouldShowTopLoading)

        clock.advanceBy(50L) // exact 150ms boundary (<= 150ms)
        val at150ms = engine.pollLocalHistoryExpandDelay(scope, isAtTopBoundary = true, nowMonotonicMs = clock.nowMs)
        assertEquals(HistoryPaginationPhase.IDLE, at150ms.phase, "Exact 150ms must stay IDLE (<= 150ms)")

        val doneFast = engine.completeLocalHistoryExpand(scope, nowMonotonicMs = clock.nowMs)
        assertEquals(HistoryPaginationPhase.IDLE, doneFast.phase)
        assertFalse(doneFast.isLocalExpandPending)

        // Case B: Slow local expand exceeding > 150ms while user at top -> emits LOADING_LOCAL_DELAYED, clears on complete.
        val startedSlow = engine.beginLocalHistoryExpand(scope, isAtTopBoundary = true, nowMonotonicMs = clock.nowMs)
        assertEquals(HistoryPaginationPhase.IDLE, startedSlow.phase)

        clock.advanceBy(151L)
        val at151ms = engine.pollLocalHistoryExpandDelay(scope, isAtTopBoundary = true, nowMonotonicMs = clock.nowMs)
        assertEquals(HistoryPaginationPhase.LOADING_LOCAL_DELAYED, at151ms.phase)
        assertTrue(at151ms.shouldShowTopLoading)
        assertTrue(at151ms.isLocalExpandPending)
        assertEquals(HistoryPaginationPhase.LOADING_LOCAL_DELAYED, engine.topStateFor(scope.cascadeId).phase)

        // Also verified via evaluateScrollUpdate while pending > 150ms.
        val evalDelayed = engine.evaluateScrollUpdate(
            scope = scope,
            viewport = ViewportScrollSignals(800.0, 0.0, 0.0, isAtTopBoundary = true),
            steps = StepWindowMetrics(200, 150, 250, hasUnloadedServerHistoryPrefix = true),
            localWindow = LocalDisplayWindowMetrics(100, 40, 1_600.0),
            env = healthyWifiEnv(),
            triggerSource = ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY,
            nowMonotonicMs = clock.nowMs,
        )
        assertEquals(HistoryPaginationPhase.LOADING_LOCAL_DELAYED, evalDelayed.topState.phase)

        val doneSlow = engine.completeLocalHistoryExpand(scope, nowMonotonicMs = clock.nowMs)
        assertEquals(HistoryPaginationPhase.IDLE, doneSlow.phase)
        assertFalse(doneSlow.shouldShowTopLoading)
        assertFalse(doneSlow.isLocalExpandPending)

        // Case C: Local expand > 150ms while user is NOT at top stays silent (IDLE).
        engine.beginLocalHistoryExpand(scope, isAtTopBoundary = false, nowMonotonicMs = clock.nowMs)
        clock.advanceBy(250L)
        val awayDelayed = engine.pollLocalHistoryExpandDelay(scope, isAtTopBoundary = false, nowMonotonicMs = clock.nowMs)
        assertEquals(HistoryPaginationPhase.IDLE, awayDelayed.phase)
        engine.completeLocalHistoryExpand(scope, nowMonotonicMs = clock.nowMs)
    }

    @Test
    fun testContinuousRapidUpwardScrollAcrossMultiplePagesAndConfirmedExhausted() = runTest {
        withContext(Dispatchers.Default) {
            val clock = FakeMonotonicClock(80_000L)
            val policy = ChatHistoryPagingPolicy(monotonicClockMs = { clock.nowMs })
            val engine = ChatHistoryScrollPagingEngine(
                policy = policy,
                monotonicClockMs = { clock.nowMs },
                dispatcher = Dispatchers.Default,
                readCoordinator = ReadRequestCoordinator(monotonicClockMs = { clock.nowMs }, dispatcher = Dispatchers.Default),
                taskScheduler = UnifiedTaskNetworkScheduler(clockMs = { clock.nowMs }),
            )
            try {
                val cid = "cas-rapid-multi-page"
                val scope = defaultScope(cascadeId = cid)
                val env = healthyWifiEnv(pageSteps = 50)
                val transport = RecordingPagingTransport(
                    scope = scope,
                    env = env,
                    initialVisible = makeSteps(cid, 150 until 200),
                ) { interval, _ ->
                    clock.advanceBy(120L)
                    makeSteps(cid, interval.startIndex until interval.endIndexExclusive)
                }

                // Rapid upward paging across 3 pages down to step 0: [100,150) -> [50,100) -> [0,50)
                val boundaries = listOf(150, 100, 50)
                for (beforeIdx in boundaries) {
                    val outcome = engine.requestEarlierHistoryPage(
                        ChatHistoryPageRequest(
                            cascadeId = cid,
                            beforeStepIndex = beforeIdx,
                            pageSize = 50,
                            knownStepCount = 200,
                            triggerSource = ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY,
                            applyToVisibleTimeline = true,
                        ),
                        transport,
                    )
                    assertEquals(ChatHistoryPageSource.REMOTE_FETCHED, outcome.source)
                    assertTrue(outcome.appliedToVisibleTimeline)
                    assertEquals(beforeIdx - 50, transport.visibleSteps(cid).first().stepIndex)
                    assertEquals(HistoryPaginationPhase.IDLE, engine.topStateFor(cid).phase)
                }

                assertEquals(
                    listOf(StepInterval(100, 150), StepInterval(50, 100), StepInterval(0, 50)),
                    transport.fetchedRanges,
                )
                assertEquals(200, transport.visibleSteps(cid).size)
                assertEquals(0, transport.visibleSteps(cid).first().stepIndex)
                assertEquals(199, transport.visibleSteps(cid).last().stepIndex)

                // Now at step 0 with confirmed beginning, zero gaps, no failure -> emits EXHAUSTED_EARLIEST!
                val exhaustedDecision = engine.evaluateScrollUpdate(
                    scope = scope,
                    viewport = ViewportScrollSignals(800.0, 0.0, 400.0, isDragging = true, isAtTopBoundary = true),
                    steps = StepWindowMetrics(
                        oldestLoadedStepIndex = 0,
                        oldestContiguousCachedStepIndex = 0,
                        knownTotalStepCount = 200,
                        hasUnloadedServerHistoryPrefix = false,
                        hasConfirmedBeginningOfHistory = true,
                        missingGaps = emptyList(),
                        loadedStepsNotEmpty = true,
                    ),
                    localWindow = LocalDisplayWindowMetrics(200, 0, 0.0),
                    env = env,
                    triggerSource = ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY,
                )
                assertEquals(HistoryPaginationPhase.EXHAUSTED_EARLIEST, exhaustedDecision.topState.phase)
                assertTrue(exhaustedDecision.topState.shouldShowExhaustedEarliest)
                assertEquals(ChatHistoryTopFeedbackKind.END_OF_HISTORY, exhaustedDecision.topFeedback.kind)
            } finally {
                engine.close()
            }
        }
    }

    @Test
    fun testPagingFailureEmitsRetryableErrorNeverExhaustedAndRetryRecoversAndOfflineNotice() = runTest {
        withContext(Dispatchers.Default) {
            val clock = FakeMonotonicClock(100_000L)
            val policy = ChatHistoryPagingPolicy(monotonicClockMs = { clock.nowMs })
            val engine = ChatHistoryScrollPagingEngine(
                policy = policy,
                monotonicClockMs = { clock.nowMs },
                dispatcher = Dispatchers.Default,
                readCoordinator = ReadRequestCoordinator(monotonicClockMs = { clock.nowMs }, dispatcher = Dispatchers.Default),
                taskScheduler = UnifiedTaskNetworkScheduler(clockMs = { clock.nowMs }),
            )
            try {
                val cid = "cas-fail-offline"
                val scope = defaultScope(cascadeId = cid)
                val env = healthyWifiEnv(pageSteps = 50)
                var shouldFail = true
                val transport = RecordingPagingTransport(
                    scope = scope,
                    env = env,
                    initialVisible = makeSteps(cid, 100 until 150),
                ) { interval, _ ->
                    if (shouldFail) {
                        throw AntigravityRpcError.HttpError(504, "Gateway timeout")
                    }
                    clock.advanceBy(80L)
                    makeSteps(cid, interval.startIndex until interval.endIndexExclusive)
                }

                // 1. Explicit load fails -> RETRYABLE_ERROR, existing messages preserved, NEVER EXHAUSTED_EARLIEST!
                assertFailsWith<AntigravityRpcError.HttpError> {
                    engine.requestEarlierHistoryPage(
                        ChatHistoryPageRequest(
                            cascadeId = cid,
                            beforeStepIndex = 100,
                            pageSize = 50,
                            knownStepCount = 150,
                            triggerSource = ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY,
                            applyToVisibleTimeline = true,
                        ),
                        transport,
                    )
                }
                val failedTop = engine.topStateFor(cid)
                assertEquals(HistoryPaginationPhase.RETRYABLE_ERROR, failedTop.phase)
                assertTrue(failedTop.shouldShowRetry)
                assertFalse(failedTop.shouldShowExhaustedEarliest)
                assertEquals(100, failedTop.failedBeforeStepIndex)
                assertEquals(50, transport.visibleSteps(cid).size, "Existing messages must remain intact on failure")

                // Even if caller evaluates with step 0 metrics while failedBoundary is active, EXHAUSTED is forbidden!
                val blockedExhausted = engine.evaluateScrollUpdate(
                    scope = scope,
                    viewport = ViewportScrollSignals(800.0, 0.0, 0.0, isAtTopBoundary = true),
                    steps = StepWindowMetrics(
                        oldestLoadedStepIndex = 0,
                        oldestContiguousCachedStepIndex = 0,
                        knownTotalStepCount = 150,
                        hasUnloadedServerHistoryPrefix = false,
                        hasConfirmedBeginningOfHistory = true,
                        missingGaps = emptyList(),
                        loadedStepsNotEmpty = true,
                    ),
                    localWindow = LocalDisplayWindowMetrics(50, 0, 0.0),
                    env = env,
                    triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
                )
                assertEquals(HistoryPaginationPhase.RETRYABLE_ERROR, blockedExhausted.topState.phase)
                assertFalse(blockedExhausted.topState.shouldShowExhaustedEarliest)

                // 2. Retry succeeds -> recovers cleanly back to IDLE and prepends [50, 100).
                shouldFail = false
                val retryOutcome = engine.requestEarlierHistoryPage(
                    ChatHistoryPageRequest(
                        cascadeId = cid,
                        beforeStepIndex = 100,
                        pageSize = 50,
                        knownStepCount = 150,
                        triggerSource = ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY,
                        applyToVisibleTimeline = true,
                    ),
                    transport,
                )
                assertTrue(retryOutcome.appliedToVisibleTimeline)
                assertEquals(50, transport.visibleSteps(cid).first().stepIndex)
                assertEquals(HistoryPaginationPhase.IDLE, engine.topStateFor(cid).phase)

                // 3. Offline with more history remaining -> OFFLINE_CACHED_ONLY.
                transport.env = env.copy(isNetworkReachable = false)
                val offlineDecision = engine.evaluateScrollUpdate(
                    scope = scope,
                    viewport = ViewportScrollSignals(800.0, 0.0, 0.0, isAtTopBoundary = true),
                    steps = StepWindowMetrics(50, 50, 150, hasUnloadedServerHistoryPrefix = true),
                    localWindow = LocalDisplayWindowMetrics(100, 0, 0.0),
                    env = transport.env,
                    triggerSource = ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY,
                )
                assertEquals(HistoryPaginationPhase.OFFLINE_CACHED_ONLY, offlineDecision.topState.phase)
                assertTrue(offlineDecision.topState.shouldShowOfflineNotice)

                assertFailsWith<AntigravityRpcError.HttpError> {
                    engine.requestEarlierHistoryPage(
                        ChatHistoryPageRequest(
                            cascadeId = cid,
                            beforeStepIndex = 50,
                            pageSize = 50,
                            knownStepCount = 150,
                            triggerSource = ChatHistoryTriggerSource.EXPLICIT_TOP_OR_RETRY,
                            applyToVisibleTimeline = true,
                        ),
                        transport,
                    )
                }
                assertEquals(HistoryPaginationPhase.OFFLINE_CACHED_ONLY, engine.topStateFor(cid).phase)
            } finally {
                engine.close()
            }
        }
    }

    @Test
    fun testStrictExhaustedEarliestGuardsRejectUnknownTotalGapsHiddenLocalAndFailures() {
        val policy = ChatHistoryPagingPolicy()
        val scope = defaultScope(cascadeId = "cas-exhausted-guards")
        val env = healthyWifiEnv()
        val atTop = ViewportScrollSignals(800.0, 0.0, 0.0, isAtTopBoundary = true)
        val noLocalHidden = LocalDisplayWindowMetrics(50, 0, 0.0)

        // 1. Unknown total (`knownTotalStepCount == 0`, unconfirmed beginning) MUST NEVER emit EXHAUSTED_EARLIEST.
        val unknownTotal = policy.evaluate(
            scope = scope,
            viewport = atTop,
            steps = StepWindowMetrics(
                oldestLoadedStepIndex = 0,
                oldestContiguousCachedStepIndex = 0,
                knownTotalStepCount = 0,
                hasUnloadedServerHistoryPrefix = false,
            ),
            localWindow = noLocalHidden,
            env = env,
            triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
        )
        assertFalse(unknownTotal.topState.shouldShowExhaustedEarliest, "Unknown total must NEVER emit EXHAUSTED_EARLIEST")
        assertEquals(HistoryPaginationPhase.IDLE, unknownTotal.topState.phase)

        // 2. Offline with unknown total (unconfirmed beginning) -> OFFLINE_CACHED_ONLY, NEVER EXHAUSTED_EARLIEST.
        val offlineUnknown = policy.evaluate(
            scope = scope,
            viewport = atTop,
            steps = StepWindowMetrics(
                oldestLoadedStepIndex = 0,
                oldestContiguousCachedStepIndex = 0,
                knownTotalStepCount = 0,
                hasUnloadedServerHistoryPrefix = false,
            ),
            localWindow = noLocalHidden,
            env = env.copy(isNetworkReachable = false),
            triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
        )
        assertEquals(HistoryPaginationPhase.OFFLINE_CACHED_ONLY, offlineUnknown.topState.phase)

        // 3. Non-empty missingGaps MUST NEVER emit EXHAUSTED_EARLIEST even if oldestLoadedStepIndex == 0.
        val withGap = policy.evaluate(
            scope = scope,
            viewport = atTop,
            steps = StepWindowMetrics(
                oldestLoadedStepIndex = 0,
                oldestContiguousCachedStepIndex = 0,
                knownTotalStepCount = 200,
                hasUnloadedServerHistoryPrefix = false,
                hasConfirmedBeginningOfHistory = true,
                missingGaps = listOf(StepInterval(50, 100)),
                loadedStepsNotEmpty = true,
            ),
            localWindow = noLocalHidden,
            env = env,
            triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
        )
        assertFalse(withGap.topState.shouldShowExhaustedEarliest, "Missing gaps must NEVER emit EXHAUSTED_EARLIEST")
        assertEquals(HistoryPaginationPhase.IDLE, withGap.topState.phase)

        // 4. Hidden local prefix > 0 MUST NEVER emit EXHAUSTED_EARLIEST.
        val withHiddenLocal = policy.evaluate(
            scope = scope,
            viewport = atTop,
            steps = StepWindowMetrics(
                oldestLoadedStepIndex = 0,
                oldestContiguousCachedStepIndex = 0,
                knownTotalStepCount = 200,
                hasUnloadedServerHistoryPrefix = false,
                hasConfirmedBeginningOfHistory = true,
                missingGaps = emptyList(),
                loadedStepsNotEmpty = true,
            ),
            localWindow = LocalDisplayWindowMetrics(200, 40, 1_600.0),
            env = env,
            triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
        )
        assertEquals(HistoryPaginationPhase.IDLE, withHiddenLocal.topState.phase)

        // 5. Confirmed beginning with knownTotal == 0 ONLY when hasConfirmedBeginningOfHistory && loadedStepsNotEmpty.
        val confirmedZeroTotal = policy.evaluate(
            scope = scope,
            viewport = atTop,
            steps = StepWindowMetrics(
                oldestLoadedStepIndex = 0,
                oldestContiguousCachedStepIndex = 0,
                knownTotalStepCount = 0,
                hasUnloadedServerHistoryPrefix = false,
                hasConfirmedBeginningOfHistory = true,
                missingGaps = emptyList(),
                loadedStepsNotEmpty = true,
            ),
            localWindow = noLocalHidden,
            env = env,
            triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
        )
        assertEquals(HistoryPaginationPhase.EXHAUSTED_EARLIEST, confirmedZeroTotal.topState.phase)

        // 6. Confirmed beginning while offline STILL shows EXHAUSTED_EARLIEST (all history already confirmed).
        val confirmedOffline = policy.evaluate(
            scope = scope,
            viewport = atTop,
            steps = StepWindowMetrics(
                oldestLoadedStepIndex = 0,
                oldestContiguousCachedStepIndex = 0,
                knownTotalStepCount = 120,
                hasUnloadedServerHistoryPrefix = false,
                hasConfirmedBeginningOfHistory = true,
                missingGaps = emptyList(),
                loadedStepsNotEmpty = true,
            ),
            localWindow = noLocalHidden,
            env = env.copy(isNetworkReachable = false),
            triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
        )
        assertEquals(HistoryPaginationPhase.EXHAUSTED_EARLIEST, confirmedOffline.topState.phase)
    }

    @Test
    fun testIndependentStateIsolationAndPromotedPrefetchPreservesLatestConfirmedSteps217And218() = runTest {
        withContext(Dispatchers.Default) {
            val store = CascadeChatDomainStore(
                projectionStorage = InMemoryProjectionStorage(),
                preferencesStore = InMemoryPreferencesStore(),
            )
            val cid = "cas-isolation-218"
            store.setActiveCascade(cid, markSyncingLatest = true)
            store.setLoadingSteps(cid, true)

            // Verify strict independence of initial load, latest sync, and earlier-history top state.
            assertTrue(store.state.value.isLoadingInitialChat)
            assertTrue(store.state.value.isSyncingLatestSteps)
            assertEquals(HistoryPaginationPhase.IDLE, store.state.value.activeHistoryPaginationTopState.phase)

            val loadingRemoteState = HistoryPaginationTopState(
                phase = HistoryPaginationPhase.LOADING_REMOTE,
                isAtTopBoundary = true,
                isRemoteLoadInFlight = true,
                wasPromotedFromSilentPrefetch = true,
                activeRequestRange = StepInterval(120, 170),
            )
            store.setHistoryPaginationTopState(cid, loadingRemoteState)
            assertTrue(store.state.value.isLoadingInitialChat, "Setting pagination top state must NOT clear isLoadingInitialChat")
            assertTrue(store.state.value.isSyncingLatestSteps, "Setting pagination top state must NOT clear isSyncingLatestSteps")
            assertEquals(loadingRemoteState, store.state.value.historyPaginationTopStateFor(cid))

            store.setLoadingSteps(cid, false)
            assertFalse(store.state.value.isLoadingInitialChat)
            assertTrue(store.state.value.isSyncingLatestSteps)
            assertEquals(
                HistoryPaginationPhase.LOADING_REMOTE,
                store.state.value.activeHistoryPaginationTopState.phase,
                "Clearing initial load must NOT clobber earlier pagination top state",
            )

            store.setHistoryPaginationTopState(cid, HistoryPaginationTopState.IDLE)
            assertEquals(HistoryPaginationPhase.IDLE, store.state.value.activeHistoryPaginationTopState.phase)
            assertTrue(store.state.value.isSyncingLatestSteps, "Clearing earlier pagination top state must NOT clear isSyncingLatestSteps")

            // Now verify P0-1 preservation: promoted silent prefetch committing [120, 170) NEVER drops
            // or overwrites newly confirmed live steps 217 and 218!
            val clock = FakeMonotonicClock(120_000L)
            val engine = ChatHistoryScrollPagingEngine(
                policy = ChatHistoryPagingPolicy(monotonicClockMs = { clock.nowMs }),
                monotonicClockMs = { clock.nowMs },
                dispatcher = Dispatchers.Default,
                readCoordinator = ReadRequestCoordinator(monotonicClockMs = { clock.nowMs }, dispatcher = Dispatchers.Default),
                taskScheduler = UnifiedTaskNetworkScheduler(clockMs = { clock.nowMs }),
            )
            try {
                val scope = defaultScope(cascadeId = cid)
                val env = healthyWifiEnv(pageSteps = 50)
                val rpcStarted = CompletableDeferred<Unit>()
                val rpcGate = CompletableDeferred<Unit>()
                val transport = RecordingPagingTransport(
                    scope = scope,
                    env = env,
                    initialVisible = makeSteps(cid, 170 until 217, label = "History"),
                ) { interval, _ ->
                    rpcStarted.complete(Unit)
                    rpcGate.await()
                    makeSteps(cid, interval.startIndex until interval.endIndexExclusive, label = "Older")
                }

                val silentPrefetch = async {
                    engine.requestEarlierHistoryPage(
                        ChatHistoryPageRequest(
                            cascadeId = cid,
                            beforeStepIndex = 170,
                            pageSize = 50,
                            knownStepCount = 217,
                            triggerSource = ChatHistoryTriggerSource.SCROLL_PROGRESS,
                            applyToVisibleTimeline = false,
                        ),
                        transport,
                    )
                }
                rpcStarted.await()

                // While silent prefetch is in flight, latest confirmed replies 217 & 218 arrive!
                transport.appendLiveConfirmedSteps(
                    listOf(
                        CascadeStep(
                            cascadeId = cid,
                            stepIndex = 217,
                            type = CortexStepType.PLANNER_RESPONSE,
                            status = CortexStepStatus.DONE,
                            plannerResponse = PlannerResponsePayload(response = "Latest confirmed answer 217"),
                        ),
                        CascadeStep(
                            cascadeId = cid,
                            stepIndex = 218,
                            type = CortexStepType.PLANNER_RESPONSE,
                            status = CortexStepStatus.DONE,
                            plannerResponse = PlannerResponsePayload(response = "Latest confirmed follow-up 218"),
                        ),
                    ),
                )

                // User hits top -> promote silent prefetch -> completes & reveals [120, 170).
                val promo = engine.promoteInFlightPrefetchToUserWaiting(cid, beforeStepIndex = 170, revealOnCompletion = true)
                assertTrue(promo.promoted)
                rpcGate.complete(Unit)
                val outcome = silentPrefetch.await()

                assertTrue(outcome.appliedToVisibleTimeline)
                val finalVisible = transport.visibleSteps(cid)
                assertEquals(120, finalVisible.first().stepIndex)
                assertEquals(218, finalVisible.last().stepIndex)
                assertEquals(
                    "Latest confirmed answer 217",
                    finalVisible.first { it.stepIndex == 217 }.plannerResponse?.response,
                )
                assertEquals(
                    "Latest confirmed follow-up 218",
                    finalVisible.first { it.stepIndex == 218 }.plannerResponse?.response,
                )
            } finally {
                engine.close()
            }
        }
    }
}
