import Foundation
import Testing
@testable import AntigravityData

@Suite("Chat History Paging Policy & Continuous Scroll")
struct ChatHistoryPagingPolicyTests {

    @Test("Pure-local offline continuous scroll across 0/1/59/60/61/300 hidden items without drag/deceleration/isLoadingSteps blocking")
    func pureLocalOfflineContinuousScrollAllSizes() {
        let engine = ChatHistoryScrollPagingEngine()
        let scope = ChatPagingScopeKey(channel: "direct_lan", hostId: "host-local", cascadeId: "cas-offline")
        let offlineAndBusyEnv = ChatPagingEnvironmentState(
            networkTier: .veryWeak,
            isNetworkReachable: false,
            isCascadeStreaming: true,
            isInitialStepsLoading: true
        )

        // 0 hidden items with confirmed beginning (`knownTotalStepCount == 40`) -> never expands locally, emits exhaustedEarliest
        let decision0 = engine.evaluate(
            scope: scope,
            viewport: ViewportScrollSignals(
                viewportHeightPts: 800,
                distanceToLocalTopPts: 100,
                upwardVelocityPtsPerSec: 1800,
                isDragging: true,
                isDecelerating: true,
                hasSettledInitialScroll: true
            ),
            steps: StepWindowMetrics(
                oldestLoadedStepIndex: 0,
                oldestContiguousCachedStepIndex: 0,
                knownTotalStepCount: 40,
                hasUnloadedServerHistoryPrefix: false
            ),
            localWindow: LocalDisplayWindowMetrics(totalLocalDisplayItemCount: 40, hiddenLocalPrefixItemCount: 0, estimatedHiddenPrefixHeightPts: 0),
            env: offlineAndBusyEnv
        )
        #expect(!decision0.localExpandPlan.shouldExpand)
        #expect(decision0.topFeedbackState.kind == .endOfHistory)
        #expect(decision0.topState.phase == .exhaustedEarliest)

        // Unknown total (`knownTotalStepCount == 0`, unconfirmed beginning) must NEVER emit exhaustedEarliest
        let decisionUnknownTotal = engine.evaluate(
            scope: scope,
            viewport: ViewportScrollSignals(
                viewportHeightPts: 800,
                distanceToLocalTopPts: 100,
                upwardVelocityPtsPerSec: 1800,
                isDragging: true,
                isDecelerating: true,
                hasSettledInitialScroll: true
            ),
            steps: StepWindowMetrics(
                oldestLoadedStepIndex: 0,
                oldestContiguousCachedStepIndex: 0,
                knownTotalStepCount: 0,
                hasUnloadedServerHistoryPrefix: false
            ),
            localWindow: LocalDisplayWindowMetrics(totalLocalDisplayItemCount: 40, hiddenLocalPrefixItemCount: 0, estimatedHiddenPrefixHeightPts: 0),
            env: ChatPagingEnvironmentState(networkTier: .excellentWiFi, isNetworkReachable: true)
        )
        #expect(decisionUnknownTotal.topState.phase == .idle)
        #expect(!decisionUnknownTotal.topState.shouldShowExhaustedEarliest)

        // 1, 59, 60, 61, 300 hidden items: expand smoothly offline during active drag & deceleration AND while isInitialStepsLoading == true
        for hiddenCount in [1, 59, 60, 61, 300] {
            let decision = engine.evaluate(
                scope: scope,
                viewport: ViewportScrollSignals(
                    viewportHeightPts: 800,
                    distanceToLocalTopPts: 1_800, // 2.25H — inside fast 2.5H threshold (2000pt)
                    upwardVelocityPtsPerSec: 1_800,
                    isDragging: false,
                    isDecelerating: true,
                    hasSettledInitialScroll: true
                ),
                steps: StepWindowMetrics(oldestLoadedStepIndex: 0, oldestContiguousCachedStepIndex: 0, hasUnloadedServerHistoryPrefix: false),
                localWindow: LocalDisplayWindowMetrics(
                    totalLocalDisplayItemCount: hiddenCount + 60,
                    hiddenLocalPrefixItemCount: hiddenCount,
                    estimatedHiddenPrefixHeightPts: Double(hiddenCount) * 92.0
                ),
                env: offlineAndBusyEnv
            )
            #expect(decision.localExpandPlan.shouldExpand, "Expected local expand for hiddenCount=\(hiddenCount)")
            #expect(decision.localExpandPlan.targetHiddenPrefixCount == max(0, hiddenCount - 60))
            #expect(decision.remotePrefetchPlan.action == .none)
            #expect(decision.topFeedbackState.kind == .none)
        }
    }

    @Test("Velocity-aware local thresholds (0.75H slow / 1.5H normal / 2.5H fast), cold-start exclusion, near-edge drag & manual tap")
    func localVelocityThresholdsAndGuards() {
        #expect(ChatHistoryScrollPagingEngine.localExpandThresholdPts(viewportHeightPts: 800, upwardVelocityPtsPerSec: 100) == 600)
        #expect(ChatHistoryScrollPagingEngine.localExpandThresholdPts(viewportHeightPts: 800, upwardVelocityPtsPerSec: 800) == 1_200)
        #expect(ChatHistoryScrollPagingEngine.localExpandThresholdPts(viewportHeightPts: 800, upwardVelocityPtsPerSec: 2_000) == 2_000)

        let engine = ChatHistoryScrollPagingEngine()
        let scope = ChatPagingScopeKey(channel: "direct_lan", hostId: "h1", cascadeId: "cas-vel")
        let steps = StepWindowMetrics(oldestLoadedStepIndex: 0, oldestContiguousCachedStepIndex: 0, hasUnloadedServerHistoryPrefix: false)
        let local = LocalDisplayWindowMetrics(totalLocalDisplayItemCount: 180, hiddenLocalPrefixItemCount: 120, estimatedHiddenPrefixHeightPts: 11_040)
        let env = ChatPagingEnvironmentState(networkTier: .excellentWiFi)

        // Cold-start / unsettled / programmatic bottom snap -> suppressed
        let cold = engine.evaluate(
            scope: scope,
            viewport: ViewportScrollSignals(
                viewportHeightPts: 800,
                distanceToLocalTopPts: 100,
                upwardVelocityPtsPerSec: 900,
                isProgrammaticOrBottomSnap: true,
                hasSettledInitialScroll: false
            ),
            steps: steps,
            localWindow: local,
            env: env
        )
        #expect(!cold.localExpandPlan.shouldExpand)

        // Pull-to-refresh active -> suppressed
        let ptr = engine.evaluate(
            scope: scope,
            viewport: ViewportScrollSignals(
                viewportHeightPts: 800,
                distanceToLocalTopPts: 0,
                upwardVelocityPtsPerSec: 300,
                isPullToRefreshActive: true,
                hasSettledInitialScroll: true
            ),
            steps: steps,
            localWindow: local,
            env: env
        )
        #expect(!ptr.localExpandPlan.shouldExpand)

        // Low-speed near-edge drag (v = 0, distance = 120pt <= 0.5H) -> still triggers!
        let nearEdge = engine.evaluate(
            scope: scope,
            viewport: ViewportScrollSignals(
                viewportHeightPts: 800,
                distanceToLocalTopPts: 120,
                upwardVelocityPtsPerSec: 0,
                isDragging: true,
                hasSettledInitialScroll: true
            ),
            steps: steps,
            localWindow: local,
            env: env
        )
        #expect(nearEdge.localExpandPlan.shouldExpand)

        // Manual tap (explicitTopOrRetry) works even when pinned or stationary
        let manual = engine.evaluate(
            scope: scope,
            viewport: ViewportScrollSignals(
                viewportHeightPts: 800,
                distanceToLocalTopPts: 2_000,
                upwardVelocityPtsPerSec: 0,
                isPinnedToBottom: true,
                hasSettledInitialScroll: true
            ),
            steps: steps,
            localWindow: local,
            env: env,
            triggerSource: .explicitTopOrRetry
        )
        #expect(manual.localExpandPlan.shouldExpand)
    }

    @Test("Velocity smoother ignores programmatic jumps, layout compensation, bounce, and PTR; quantizer coalesces bands")
    func velocitySmootherAndQuantization() {
        var smoother = ChatScrollVelocitySmoother()
        // Initial reference sample
        _ = smoother.recordSample(distanceFromTopPts: 2_000, timestampSeconds: 10.00, isProgrammaticOrCompensating: false, isPullToRefreshActive: false, isOverscrollBouncing: false)
        // Genuine upward scroll: -100pt in 0.05s = +2000 pt/s
        let v1 = smoother.recordSample(distanceFromTopPts: 1_900, timestampSeconds: 10.05, isProgrammaticOrCompensating: false, isPullToRefreshActive: false, isOverscrollBouncing: false)
        #expect(v1 > 1_500)

        // Programmatic compensation jump (+1500pt) must NOT pollute velocity with fake downward spike
        let vComp = smoother.recordSample(distanceFromTopPts: 3_400, timestampSeconds: 10.06, isProgrammaticOrCompensating: true, isPullToRefreshActive: false, isOverscrollBouncing: false)
        #expect(vComp == 0.0)

        // Overscroll bounce must NOT pollute velocity
        _ = smoother.recordSample(distanceFromTopPts: 100, timestampSeconds: 10.10, isProgrammaticOrCompensating: false, isPullToRefreshActive: false, isOverscrollBouncing: false)
        let vUp = smoother.recordSample(distanceFromTopPts: 50, timestampSeconds: 10.15, isProgrammaticOrCompensating: false, isPullToRefreshActive: false, isOverscrollBouncing: false)
        let vBounce = smoother.recordSample(distanceFromTopPts: 0, timestampSeconds: 10.17, isProgrammaticOrCompensating: false, isPullToRefreshActive: false, isOverscrollBouncing: true)
        #expect(vBounce == vUp)

        // Quantizer emits identical keys within the same coarse distance band & velocity tier (no per-frame spam)
        let q1 = ChatScrollQuantizedKey.quantize(
            signals: ViewportScrollSignals(viewportHeightPts: 800, distanceToLocalTopPts: 900, upwardVelocityPtsPerSec: 600, isDragging: true),
            hiddenPrefixCount: 60,
            oldestLoadedStepIndex: 3651
        )
        let q2 = ChatScrollQuantizedKey.quantize(
            signals: ViewportScrollSignals(viewportHeightPts: 800, distanceToLocalTopPts: 920, upwardVelocityPtsPerSec: 640, isDragging: true),
            hiddenPrefixCount: 60,
            oldestLoadedStepIndex: 3651
        )
        let q3 = ChatScrollQuantizedKey.quantize(
            signals: ViewportScrollSignals(viewportHeightPts: 800, distanceToLocalTopPts: 500, upwardVelocityPtsPerSec: 640, isDragging: true),
            hiddenPrefixCount: 60,
            oldestLoadedStepIndex: 3651
        )
        #expect(q1 == q2)
        #expect(q1 != q3)
    }

    @Test("Remote prefetch triggers while hiddenPrefixCount > 0 via ETA, obeys stop-no-sweep & exact 3701-step ranges, cancels on fast reversal")
    func remotePrefetchThroughHiddenPrefixStopNoSweepAndReversal() {
        let tracker = ChatHistoryLatencyTracker()
        // Record 900ms network + 60ms decode + 40ms layout + 180ms safety = 1180ms prep time
        tracker.recordSuccess(channel: "cloud_relay", hostId: "host-1", networkTier: .excellentWiFi, networkMs: 900)
        #expect(tracker.estimatedPrepTimeMs(channel: "cloud_relay", hostId: "host-1", networkTier: .excellentWiFi) == 1_180)

        let engine = ChatHistoryScrollPagingEngine(latencyTracker: tracker)
        let scope = ChatPagingScopeKey(channel: "cloud_relay", hostId: "host-1", cascadeId: "cas-3701")
        let wifiEnv = ChatPagingEnvironmentState(
            networkTier: .excellentWiFi,
            adjacentPagePrefetchDepth: 1,
            recommendedRemotePageSteps: 50
        )

        // 1. Zero-velocity safety: stationary viewport never auto-triggers speculative remote scroll prefetch
        let zeroVel = engine.evaluate(
            scope: scope,
            viewport: ViewportScrollSignals(viewportHeightPts: 800, distanceToLocalTopPts: 200, upwardVelocityPtsPerSec: 0.0, hasSettledInitialScroll: true),
            steps: StepWindowMetrics(oldestLoadedStepIndex: 3651, oldestContiguousCachedStepIndex: 3651, knownTotalStepCount: 3701, hasUnloadedServerHistoryPrefix: true),
            localWindow: LocalDisplayWindowMetrics(totalLocalDisplayItemCount: 65, hiddenLocalPrefixItemCount: 5, estimatedHiddenPrefixHeightPts: 460),
            env: wifiEnv
        )
        #expect(zeroVel.remotePrefetchPlan.action == .none)
        #expect(zeroVel.remotePrefetchPlan.etaToRemoteGapMs == nil)

        // 2. Fast upward scroll while hiddenPrefixCount == 5 (estimated hidden height = 460pt, distance to local top = 900pt -> distance to remote gap = 1360pt)
        // Velocity = 2000 pt/s, prepTime = 1.18s -> remoteThreshold = clamp(2360, 600, 3200) = 2360pt >= 1360pt -> PREFETCH [3601, 3651)!
        let prefetchDecision = engine.evaluate(
            scope: scope,
            viewport: ViewportScrollSignals(viewportHeightPts: 800, distanceToLocalTopPts: 900, upwardVelocityPtsPerSec: 2_000, isDecelerating: true, hasSettledInitialScroll: true),
            steps: StepWindowMetrics(oldestLoadedStepIndex: 3651, oldestContiguousCachedStepIndex: 3651, knownTotalStepCount: 3701, hasUnloadedServerHistoryPrefix: true),
            localWindow: LocalDisplayWindowMetrics(totalLocalDisplayItemCount: 65, hiddenLocalPrefixItemCount: 5, estimatedHiddenPrefixHeightPts: 460),
            env: wifiEnv
        )
        #expect(prefetchDecision.remotePrefetchPlan.action == .prefetchToCache)
        #expect(prefetchDecision.remotePrefetchPlan.targetRange == StepInterval(startInclusive: 3601, endExclusive: 3651))

        // Mark prefetch started -> fast downward reversal (-1200 pt/s) MUST cancel speculative prefetch!
        engine.markRemoteRequestStarted(
            scope: scope,
            range: StepInterval(startInclusive: 3601, endExclusive: 3651),
            triggerSource: .scrollProgress,
            oldestLoadedStepIndex: 3651
        )
        let reversal = engine.evaluate(
            scope: scope,
            viewport: ViewportScrollSignals(viewportHeightPts: 800, distanceToLocalTopPts: 1_100, upwardVelocityPtsPerSec: -1_200, isDragging: true, hasSettledInitialScroll: true),
            steps: StepWindowMetrics(oldestLoadedStepIndex: 3651, oldestContiguousCachedStepIndex: 3651, knownTotalStepCount: 3701, hasUnloadedServerHistoryPrefix: true),
            localWindow: LocalDisplayWindowMetrics(totalLocalDisplayItemCount: 65, hiddenLocalPrefixItemCount: 5, estimatedHiddenPrefixHeightPts: 460),
            env: wifiEnv
        )
        #expect(reversal.cancelSpeculativePrefetch)
        #expect(reversal.remotePrefetchPlan.action == .cancelSpeculative)

        // 3. Complete [3601, 3651) into range cache (oldestLoaded is still 3651, oldestContiguousCached is now 3601).
        // Stop-no-sweep: MUST NOT auto-trigger [3551, 3601) while user hasn't consumed [3601, 3651)!
        engine.markRemoteRequestSucceeded(
            scope: scope,
            range: StepInterval(startInclusive: 3601, endExclusive: 3651),
            triggerSource: .scrollProgress,
            networkTier: .excellentWiFi,
            networkMs: 850,
            estimatedBytes: 102_400,
            revealedImmediately: false
        )
        let afterArriveNoSweep = engine.evaluate(
            scope: scope,
            viewport: ViewportScrollSignals(viewportHeightPts: 800, distanceToLocalTopPts: 400, upwardVelocityPtsPerSec: 1_500, isDecelerating: true, hasSettledInitialScroll: true),
            steps: StepWindowMetrics(oldestLoadedStepIndex: 3651, oldestContiguousCachedStepIndex: 3601, knownTotalStepCount: 3701, hasUnloadedServerHistoryPrefix: true),
            localWindow: LocalDisplayWindowMetrics(totalLocalDisplayItemCount: 65, hiddenLocalPrefixItemCount: 0, estimatedHiddenPrefixHeightPts: 4_600),
            env: wifiEnv
        )
        #expect(afterArriveNoSweep.remotePrefetchPlan.action == .none)

        // 4. User reveals [3601, 3651) (oldestLoaded advances to 3601) and scrolls near new boundary -> now unlocks exact next range [3551, 3601)!
        engine.markPrefetchedRangeConsumed(scope: scope, newOldestLoadedStepIndex: 3601)
        let nextPageDecision = engine.evaluate(
            scope: scope,
            viewport: ViewportScrollSignals(viewportHeightPts: 800, distanceToLocalTopPts: 700, upwardVelocityPtsPerSec: 1_600, isDecelerating: true, hasSettledInitialScroll: true),
            steps: StepWindowMetrics(oldestLoadedStepIndex: 3601, oldestContiguousCachedStepIndex: 3601, knownTotalStepCount: 3701, hasUnloadedServerHistoryPrefix: true),
            localWindow: LocalDisplayWindowMetrics(totalLocalDisplayItemCount: 115, hiddenLocalPrefixItemCount: 0, estimatedHiddenPrefixHeightPts: 0),
            env: wifiEnv
        )
        #expect(nextPageDecision.remotePrefetchPlan.action == .prefetchToCache)
        #expect(nextPageDecision.remotePrefetchPlan.targetRange == StepInterval(startInclusive: 3551, endExclusive: 3601))
        #expect(engine.instrumentation.snapshot().remotePrefetchHitCount == 1)
    }

    @Test("Network tier, power, thermal, memory, circuit-breaker budgets gate speculative prefetch while explicit load still works online")
    func networkPowerPressureAndCircuitBreakerBudgets() {
        let engine = ChatHistoryScrollPagingEngine()
        let scope = ChatPagingScopeKey(channel: "cloud_relay", hostId: "h-budget", cascadeId: "cas-10000")
        let steps = StepWindowMetrics(oldestLoadedStepIndex: 9950, oldestContiguousCachedStepIndex: 9950, knownTotalStepCount: 10000, hasUnloadedServerHistoryPrefix: true)
        let local = LocalDisplayWindowMetrics(totalLocalDisplayItemCount: 50, hiddenLocalPrefixItemCount: 0, estimatedHiddenPrefixHeightPts: 0)
        let scrollViewport = ViewportScrollSignals(viewportHeightPts: 800, distanceToLocalTopPts: 150, upwardVelocityPtsPerSec: 1200, isDragging: true, hasSettledInitialScroll: true)

        let gatedEnvs: [ChatPagingEnvironmentState] = [
            ChatPagingEnvironmentState(networkTier: .weak),
            ChatPagingEnvironmentState(networkTier: .veryWeak),
            ChatPagingEnvironmentState(networkTier: .excellentWiFi, isLowPowerMode: true),
            ChatPagingEnvironmentState(networkTier: .excellentWiFi, isThermalThrottled: true),
            ChatPagingEnvironmentState(networkTier: .excellentWiFi, isMemoryUnderPressure: true),
            ChatPagingEnvironmentState(networkTier: .excellentWiFi, isCircuitBreakerOpen: true),
            ChatPagingEnvironmentState(networkTier: .excellentWiFi, enableSpeculativePreload: false),
            ChatPagingEnvironmentState(networkTier: .excellentWiFi, isAppInForeground: false),
            ChatPagingEnvironmentState(networkTier: .excellentWiFi, isVerificationMode: true)
        ]

        #expect(ChatPagingEnvironmentState(networkTier: .excellentWiFi, adjacentPagePrefetchDepth: 2).effectiveAdjacentPagePrefetchDepth == 2)
        #expect(ChatPagingEnvironmentState(networkTier: .normalWiFi, adjacentPagePrefetchDepth: 1).effectiveAdjacentPagePrefetchDepth == 1)
        #expect(ChatPagingEnvironmentState(networkTier: .cellular5G, adjacentPagePrefetchDepth: 1).effectiveAdjacentPagePrefetchDepth == 1)

        for env in gatedEnvs {
            #expect(env.effectiveAdjacentPagePrefetchDepth == 0)
            let spec = engine.evaluate(scope: scope, viewport: scrollViewport, steps: steps, localWindow: local, env: env, triggerSource: .scrollProgress)
            #expect(spec.remotePrefetchPlan.action == .none)

            // Explicit top reach / manual retry STILL works online even when speculative prefetch is 0!
            let explicit = engine.evaluate(scope: scope, viewport: scrollViewport, steps: steps, localWindow: local, env: env, triggerSource: .explicitTopOrRetry)
            #expect(explicit.remotePrefetchPlan.action == .explicitLoad)
            #expect(explicit.remotePrefetchPlan.priority == .p1ActiveChat)
            #expect(explicit.remotePrefetchPlan.targetRange == StepInterval(startInclusive: 9950 - env.recommendedRemotePageSteps, endExclusive: 9950))
        }

        // Offline shows offlineCachedOnly feedback and returns .none for explicit remote load
        let offlineEnv = ChatPagingEnvironmentState(networkTier: .veryWeak, isNetworkReachable: false)
        let offlineDecision = engine.evaluate(scope: scope, viewport: scrollViewport, steps: steps, localWindow: local, env: offlineEnv, triggerSource: .explicitTopOrRetry)
        #expect(offlineDecision.remotePrefetchPlan.action == .none)
        #expect(offlineDecision.topFeedbackState.kind == .offlineCachedOnly)
    }

    /// A tap on Retry could only fail again.
    @Test("Offline is said before an earlier failure; the failure is back with the computer")
    func offlineComesBeforeAnEarlierFailure() {
        let failure = EarlierHistoryLoadFailure(beforeStepIndex: 50, message: "No answer")
        let steps = StepWindowMetrics(oldestLoadedStepIndex: 50, oldestContiguousCachedStepIndex: 50, knownTotalStepCount: 100, hasUnloadedServerHistoryPrefix: true)
        let local = LocalDisplayWindowMetrics(totalLocalDisplayItemCount: 50, hiddenLocalPrefixItemCount: 0, estimatedHiddenPrefixHeightPts: 0)

        let engine = ChatHistoryScrollPagingEngine()
        let scope = ChatPagingScopeKey(channel: "cloud_relay", hostId: "h-offline", cascadeId: "cas-offline")
        let top = ViewportScrollSignals(viewportHeightPts: 800, distanceToLocalTopPts: 0, upwardVelocityPtsPerSec: 0, hasSettledInitialScroll: true)
        engine.markRemoteRequestFailed(
            scope: scope, range: StepInterval(startInclusive: 0, endExclusive: 50), triggerSource: .explicitTopOrRetry,
            networkTier: .excellentWiFi, message: failure.message, recordFailureBoundary: true
        )
        func phase(isReachable: Bool) -> HistoryPaginationPhase {
            engine.evaluate(
                scope: scope, viewport: top, steps: steps, localWindow: local,
                env: ChatPagingEnvironmentState(networkTier: .excellentWiFi, isNetworkReachable: isReachable)
            ).topState.phase
        }
        #expect(phase(isReachable: true) == .retryableError)
        #expect(phase(isReachable: false) == .offlineCachedOnly)

        func atRest(_ stored: HistoryPaginationPhase, failure: EarlierHistoryLoadFailure?, isOffline: Bool) -> HistoryPaginationPhase {
            HistoryPaginationTopState.atRest(
                stored: HistoryPaginationTopState(phase: stored, isAtTopBoundary: true), failure: failure,
                isOffline: isOffline, saysBeginning: true, steps: steps, localWindow: local
            ).phase
        }
        #expect(atRest(.idle, failure: failure, isOffline: true) == .offlineCachedOnly)
        #expect(atRest(.retryableError, failure: nil, isOffline: true) == .offlineCachedOnly)
        #expect(atRest(.offlineCachedOnly, failure: failure, isOffline: false) == .retryableError)
        #expect(atRest(.retryableError, failure: nil, isOffline: false) == .retryableError)
        #expect(atRest(.offlineCachedOnly, failure: nil, isOffline: false) == .idle)

        // Stale stored retryableError whose failedBeforeStepIndex was surpassed by a wider tail must clear.
        let staleStored = HistoryPaginationTopState(
            phase: .retryableError,
            isAtTopBoundary: true,
            failedBeforeStepIndex: 180,
            errorMessage: "Timed out"
        )
        let advancedSteps = StepWindowMetrics(
            oldestLoadedStepIndex: 159,
            oldestContiguousCachedStepIndex: 159,
            knownTotalStepCount: 209,
            hasUnloadedServerHistoryPrefix: true,
            loadedStepsNotEmpty: true
        )
        #expect(
            HistoryPaginationTopState.atRest(
                stored: staleStored,
                failure: nil,
                isOffline: false,
                saysBeginning: true,
                steps: advancedSteps,
                localWindow: local
            ).phase == .idle
        )
        let matchingSteps = StepWindowMetrics(
            oldestLoadedStepIndex: 180,
            oldestContiguousCachedStepIndex: 180,
            knownTotalStepCount: 209,
            hasUnloadedServerHistoryPrefix: true,
            loadedStepsNotEmpty: true
        )
        #expect(
            HistoryPaginationTopState.atRest(
                stored: staleStored,
                failure: nil,
                isOffline: false,
                saysBeginning: true,
                steps: matchingSteps,
                localWindow: local
            ).phase == .retryableError
        )
    }

    @Test("At rest: the beginning is said also while offline, and an empty conversation says nothing")
    func atRestWithNothingOlder() {
        let local = LocalDisplayWindowMetrics(totalLocalDisplayItemCount: 50, hiddenLocalPrefixItemCount: 0, estimatedHiddenPrefixHeightPts: 0)
        func atRest(_ steps: StepWindowMetrics, isOffline: Bool, saysBeginning: Bool = true) -> HistoryPaginationPhase {
            HistoryPaginationTopState.atRest(
                stored: .idle, failure: nil, isOffline: isOffline, saysBeginning: saysBeginning, steps: steps, localWindow: local
            ).phase
        }
        let whole = StepWindowMetrics(
            oldestLoadedStepIndex: 0, oldestContiguousCachedStepIndex: 0, knownTotalStepCount: 50,
            hasUnloadedServerHistoryPrefix: false, hasConfirmedBeginningOfHistory: true, loadedStepsNotEmpty: true
        )
        #expect(atRest(whole, isOffline: false) == .exhaustedEarliest)
        #expect(atRest(whole, isOffline: true) == .exhaustedEarliest)
        #expect(atRest(whole, isOffline: false, saysBeginning: false) == .idle)
        let empty = StepWindowMetrics(
            oldestLoadedStepIndex: 0, oldestContiguousCachedStepIndex: 0, knownTotalStepCount: 0,
            hasUnloadedServerHistoryPrefix: false, hasConfirmedBeginningOfHistory: false, loadedStepsNotEmpty: false
        )
        #expect(atRest(empty, isOffline: true) == .idle)
    }

    @Test("Failed boundary pauses auto-load until explicit retry or data version change; last partial page clamps to 0")
    func failedBoundaryPauseAndLastPartialPage() {
        let engine = ChatHistoryScrollPagingEngine()
        let scopeV0 = ChatPagingScopeKey(channel: "cloud_relay", hostId: "h-fail", cascadeId: "cas-partial", dataVersion: 0)
        let stepsPartial = StepWindowMetrics(oldestLoadedStepIndex: 35, oldestContiguousCachedStepIndex: 35, knownTotalStepCount: 300, hasUnloadedServerHistoryPrefix: true)
        let local = LocalDisplayWindowMetrics(totalLocalDisplayItemCount: 60, hiddenLocalPrefixItemCount: 0, estimatedHiddenPrefixHeightPts: 0)
        let wifiEnv = ChatPagingEnvironmentState(networkTier: .excellentWiFi, recommendedRemotePageSteps: 50)
        let scrollViewport = ViewportScrollSignals(viewportHeightPts: 800, distanceToLocalTopPts: 120, upwardVelocityPtsPerSec: 900, isDragging: true, hasSettledInitialScroll: true)

        // Last partial page [0, 35) clamps cleanly to 0
        let first = engine.evaluate(scope: scopeV0, viewport: scrollViewport, steps: stepsPartial, localWindow: local, env: wifiEnv)
        #expect(first.remotePrefetchPlan.action == .prefetchToCache)
        #expect(first.remotePrefetchPlan.targetRange == StepInterval(startInclusive: 0, endExclusive: 35))

        // Record failure at boundary 35 -> auto-load pauses and top feedback becomes retryableError
        engine.markRemoteRequestFailed(
            scope: scopeV0,
            range: StepInterval(startInclusive: 0, endExclusive: 35),
            triggerSource: .explicitTopOrRetry,
            networkTier: .excellentWiFi,
            message: "Timeout",
            recordFailureBoundary: true
        )
        let paused = engine.evaluate(scope: scopeV0, viewport: scrollViewport, steps: stepsPartial, localWindow: local, env: wifiEnv)
        #expect(paused.remotePrefetchPlan.action == .none)
        #expect(paused.topFeedbackState.kind == .retryableError)
        #expect(paused.topFeedbackState.failedBeforeStepIndex == 35)

        // Data version bump (e.g. reconnect/rollback) resets failure boundary cleanly
        let scopeV1 = ChatPagingScopeKey(channel: "cloud_relay", hostId: "h-fail", cascadeId: "cas-partial", dataVersion: 1)
        let recovered = engine.evaluate(scope: scopeV1, viewport: scrollViewport, steps: stepsPartial, localWindow: local, env: wifiEnv)
        #expect(recovered.remotePrefetchPlan.action == .prefetchToCache)
        #expect(recovered.remotePrefetchPlan.targetRange == StepInterval(startInclusive: 0, endExclusive: 35))
    }

    @Test("P90 latency tracker isolates buckets and separates failure/cancel counts from success latency")
    func latencyTrackerP90AndIsolation() {
        let tracker = ChatHistoryLatencyTracker()
        let samples: [Int64] = [100, 120, 140, 150, 180, 200, 220, 250, 300, 1_000]
        for s in samples {
            tracker.recordSuccess(channel: "direct_lan", hostId: "lan-1", networkTier: .excellentWiFi, networkMs: s, decodeMergeMs: 50, layoutPrepMs: 30)
        }
        tracker.recordFailure(channel: "direct_lan", hostId: "lan-1", networkTier: .excellentWiFi)
        tracker.recordCancel(channel: "direct_lan", hostId: "lan-1", networkTier: .excellentWiFi)

        let stats = tracker.statsSnapshot(channel: "direct_lan", hostId: "lan-1", networkTier: .excellentWiFi)
        #expect(stats.failureCount == 1)
        #expect(stats.cancelCount == 1)
        // 90th percentile of 10 samples (1-based rank ceil(9)=9 -> index 8 = 300ms) + 50 + 30 + 180 = 560ms
        #expect(tracker.estimatedPrepTimeMs(channel: "direct_lan", hostId: "lan-1", networkTier: .excellentWiFi) == 560)
        // Separate relay bucket uses relay-calibrated cold default (1200 + 60 + 40 + 180 = 1480ms)
        #expect(tracker.estimatedPrepTimeMs(channel: "cloud_relay", hostId: "relay-1", networkTier: .excellentWiFi) == 1_480)
    }

    @Test("Cloud Relay RTT thresholds avoid misclassifying healthy 650-1500ms relay links as WEAK")
    func cloudRelayRttClassificationParity() {
        let tracker = AdaptiveNetworkQualityTracker()
        for _ in 0..<8 {
            tracker.recordControlRttSample(rttMs: 650, targetId: "relay-1")
        }
        let relayExcellent = tracker.classifyForTarget(
            targetId: "relay-1",
            isReachable: true,
            isExpensiveOrCellular: false,
            isConstrainedLowData: false,
            isCloudRelay: true
        )
        #expect(relayExcellent.tier == .excellentWiFi)
        #expect(relayExcellent.adjacentPagePrefetchDepth == 2)

        let lanAt650 = tracker.classifyForTarget(
            targetId: "relay-1",
            isReachable: true,
            isExpensiveOrCellular: false,
            isConstrainedLowData: false,
            isCloudRelay: false
        )
        #expect(lanAt650.tier == .normalWiFi)

        for _ in 0..<16 {
            tracker.recordControlRttSample(rttMs: 1_500, targetId: "relay-1")
        }
        let relayNormal = tracker.classifyForTarget(
            targetId: "relay-1",
            isReachable: true,
            isExpensiveOrCellular: false,
            isConstrainedLowData: false,
            isCloudRelay: true
        )
        #expect(relayNormal.tier == .normalWiFi)
        #expect(relayNormal.adjacentPagePrefetchDepth == 1)

        let lanAt1500 = tracker.classifyForTarget(
            targetId: "relay-1",
            isReachable: true,
            isExpensiveOrCellular: false,
            isConstrainedLowData: false,
            isCloudRelay: false
        )
        #expect(lanAt1500.tier == .weak)
        #expect(lanAt1500.adjacentPagePrefetchDepth == 0)

        for _ in 0..<20 {
            tracker.recordControlRttSample(rttMs: 2_700, targetId: "relay-1")
        }
        let relayWeak = tracker.classifyForTarget(
            targetId: "relay-1",
            isReachable: true,
            isExpensiveOrCellular: false,
            isConstrainedLowData: false,
            isCloudRelay: true
        )
        #expect(relayWeak.tier == .weak)
        #expect(relayWeak.adjacentPagePrefetchDepth == 0)
    }

    @Test("Depth 2 allows 2 lead pages on idle and upward scroll and caps at 2 pages")
    func depthTwoMultiPageLeadConveyorBelt() {
        let engine = ChatHistoryScrollPagingEngine()
        let scope = ChatPagingScopeKey(channel: "cloud_relay", hostId: "h-d2", cascadeId: "cas-d2")
        let env = ChatPagingEnvironmentState(
            networkTier: .excellentWiFi,
            adjacentPagePrefetchDepth: 2,
            recommendedRemotePageSteps: 50,
            isNetworkReachable: true
        )
        let localEmpty = LocalDisplayWindowMetrics(
            totalLocalDisplayItemCount: 30,
            hiddenLocalPrefixItemCount: 0,
            estimatedHiddenPrefixHeightPts: 0
        )
        let idleViewport = ViewportScrollSignals(
            viewportHeightPts: 800,
            distanceToLocalTopPts: 1_600,
            upwardVelocityPtsPerSec: 0,
            isPinnedToBottom: true,
            hasSettledInitialScroll: true
        )

        // Idle page 1: [3601, 3651)
        let p1 = engine.evaluate(
            scope: scope,
            viewport: idleViewport,
            steps: StepWindowMetrics(oldestLoadedStepIndex: 3651, oldestContiguousCachedStepIndex: 3651, hasUnloadedServerHistoryPrefix: true),
            localWindow: localEmpty,
            env: env,
            triggerSource: .postEntryIdle
        )
        #expect(p1.remotePrefetchPlan.action == .prefetchToCache)
        #expect(p1.remotePrefetchPlan.targetRange == StepInterval(startInclusive: 3601, endExclusive: 3651))
        engine.markRemoteRequestStarted(scope: scope, range: StepInterval(startInclusive: 3601, endExclusive: 3651), triggerSource: .postEntryIdle, oldestLoadedStepIndex: 3651)
        engine.markRemoteRequestSucceeded(scope: scope, range: StepInterval(startInclusive: 3601, endExclusive: 3651), triggerSource: .postEntryIdle, networkTier: .excellentWiFi, networkMs: 600, revealedImmediately: false)

        // Idle page 2: [3551, 3601)
        let p2 = engine.evaluate(
            scope: scope,
            viewport: idleViewport,
            steps: StepWindowMetrics(oldestLoadedStepIndex: 3651, oldestContiguousCachedStepIndex: 3601, hasUnloadedServerHistoryPrefix: true),
            localWindow: localEmpty,
            env: env,
            triggerSource: .postEntryIdle
        )
        #expect(p2.remotePrefetchPlan.action == .prefetchToCache)
        #expect(p2.remotePrefetchPlan.targetRange == StepInterval(startInclusive: 3551, endExclusive: 3601))
        engine.markRemoteRequestStarted(scope: scope, range: StepInterval(startInclusive: 3551, endExclusive: 3601), triggerSource: .postEntryIdle, oldestLoadedStepIndex: 3651)
        engine.markRemoteRequestSucceeded(scope: scope, range: StepInterval(startInclusive: 3551, endExclusive: 3601), triggerSource: .postEntryIdle, networkTier: .excellentWiFi, networkMs: 620, revealedImmediately: false)

        // Page 3 blocked because 100 steps == 2 * 50 lead budget
        let p3 = engine.evaluate(
            scope: scope,
            viewport: idleViewport,
            steps: StepWindowMetrics(oldestLoadedStepIndex: 3651, oldestContiguousCachedStepIndex: 3551, hasUnloadedServerHistoryPrefix: true),
            localWindow: localEmpty,
            env: env,
            triggerSource: .postEntryIdle
        )
        #expect(p3.remotePrefetchPlan.action == .none)
    }

    @Test("Summary short-polling fallback does not falsely trip history prefetch circuit breaker")
    @MainActor
    func summaryShortPollingDoesNotTripHistoryPrefetchCircuit() {
        let host = RemoteHostInstance(
            instanceId: "relay-host",
            hostname: "demo-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://relay.example.com")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host)
        store.isDeviceNetworkReachable = true
        store.isNetworkingSuspended = false
        store.isSwiftSummaryStreamInShortPollingFallback = true
        let env = store.currentPagingEnvironmentState(for: "cas-short-poll")
        #expect(env.isCircuitBreakerOpen == false)
        #expect(env.effectiveAdjacentPagePrefetchDepth >= 1)
    }

    @Test("Instrumentation counters record first-trigger distance, prep latency, anchor drift, stalls, and wasted bytes")
    func instrumentationCounters() {
        let inst = ChatHistoryScrollInstrumentation()
        inst.recordLocalExpandTriggered(distanceFromTopPts: 1_450)
        inst.recordLocalExpandTriggered(distanceFromTopPts: 900)
        inst.recordLocalPrepLatency(ms: 4.5)
        inst.recordAnchorDrift(pts: 0.25)
        inst.recordAnchorDrift(pts: 1.5)
        inst.beginTopStallIfNeeded(nowMs: 1_000)
        inst.endTopStallIfActive(nowMs: 1_350)
        inst.recordRemotePrefetchStarted()
        inst.recordRemotePrefetchHit()
        inst.recordRemotePrefetchCancelled(wastedBytes: 40_960)
        inst.recordCoalescedInFlightHit()

        let snap = inst.snapshot()
        #expect(snap.firstTriggerTopDistancePts == 1_450)
        #expect(snap.localExpandTriggerCount == 2)
        #expect(snap.localPrepLatenciesMs == [4.5])
        #expect(snap.maxAnchorDriftPts == 1.5)
        #expect(snap.topStallCount == 1)
        #expect(snap.totalTopStallDurationMs == 350.0)
        #expect(snap.remotePrefetchStartedCount == 1)
        #expect(snap.remotePrefetchHitCount == 1)
        #expect(snap.remotePrefetchCancelledCount == 1)
        #expect(snap.remotePrefetchWastedBytes == 40_960)
        #expect(snap.coalescedInFlightHitCount == 1)
    }

    @Test("Open-screen fill fetches up to 3 pages until scrollable and never restarts while open")
    func openScreenFillPolicyMatchesFullScreenStandard() {
        func makeInput(
            hasMeasuredScrollability: Bool = true,
            isContentScrollable: Bool = false,
            isPinnedToBottom: Bool = true,
            isUserDragging: Bool = false,
            hiddenLocalPrefixCount: Int = 0,
            bufferedCachedSteps: Int = 0,
            hasUnloadedServerHistoryPrefix: Bool = true,
            oldestLoadedStepIndex: Int = 300,
            isConnecting: Bool = false,
            isRemoteLoadInFlight: Bool = false,
            hasFailedBoundary: Bool = false,
            canFetchFromServer: Bool = true
        ) -> ChatOpenScreenFillInput {
            ChatOpenScreenFillInput(
                hasRenderedItems: true,
                hasSettledInitialScroll: true,
                hasMeasuredScrollability: hasMeasuredScrollability,
                isContentScrollable: isContentScrollable,
                isPinnedToBottom: isPinnedToBottom,
                isUserDragging: isUserDragging,
                hiddenLocalPrefixCount: hiddenLocalPrefixCount,
                bufferedCachedSteps: bufferedCachedSteps,
                hasUnloadedServerHistoryPrefix: hasUnloadedServerHistoryPrefix,
                oldestLoadedStepIndex: oldestLoadedStepIndex,
                isInitialStepsLoading: false,
                isAwaitingHistoricalPrefix: false,
                isConnecting: isConnecting,
                isRemoteLoadInFlight: isRemoteLoadInFlight,
                isLocalExpandInFlight: false,
                isPullRefreshing: false,
                hasFailedBoundary: hasFailedBoundary,
                canFetchFromServer: canFetchFromServer,
                isVerificationMode: false
            )
        }

        var state = ChatOpenScreenFillState()
        #expect(ChatOpenScreenFillPolicy.step(state: state, input: makeInput(hasMeasuredScrollability: false)).action == .wait)

        let local = ChatOpenScreenFillPolicy.step(state: state, input: makeInput(hiddenLocalPrefixCount: 4))
        #expect(local.action == .revealLocal)
        #expect(local.nextState.remotePagesFetched == 0)
        state = local.nextState

        let cached = ChatOpenScreenFillPolicy.step(state: state, input: makeInput(bufferedCachedSteps: 25))
        #expect(cached.action == .revealCached)
        #expect(cached.nextState.remotePagesFetched == 0)
        state = cached.nextState

        let p1 = ChatOpenScreenFillPolicy.step(state: state, input: makeInput(oldestLoadedStepIndex: 300))
        #expect(p1.action == .fetchRemotePage)
        #expect(p1.nextState.remotePagesFetched == 1)
        state = p1.nextState

        #expect(ChatOpenScreenFillPolicy.step(state: state, input: makeInput(oldestLoadedStepIndex: 300, isRemoteLoadInFlight: true)).action == .wait)

        let p2 = ChatOpenScreenFillPolicy.step(state: state, input: makeInput(oldestLoadedStepIndex: 220))
        #expect(p2.action == .fetchRemotePage)
        #expect(p2.nextState.remotePagesFetched == 2)
        state = p2.nextState

        let p3 = ChatOpenScreenFillPolicy.step(state: state, input: makeInput(oldestLoadedStepIndex: 140))
        #expect(p3.action == .fetchRemotePage)
        #expect(p3.nextState.remotePagesFetched == 3)
        state = p3.nextState

        let capped = ChatOpenScreenFillPolicy.step(state: state, input: makeInput(oldestLoadedStepIndex: 60))
        #expect(capped.action == .settle)
        #expect(capped.nextState.isSettled)
        state = capped.nextState

        #expect(ChatOpenScreenFillPolicy.step(state: state, input: makeInput(oldestLoadedStepIndex: 60)).action == .settle)

        let started = ChatOpenScreenFillPolicy.step(state: ChatOpenScreenFillState(), input: makeInput(oldestLoadedStepIndex: 200)).nextState
        let filled = ChatOpenScreenFillPolicy.step(state: started, input: makeInput(isContentScrollable: true, oldestLoadedStepIndex: 120))
        #expect(filled.action == .settle)
        #expect(filled.nextState.remotePagesFetched == 1)
        #expect(filled.nextState.isSettled)

        #expect(ChatOpenScreenFillPolicy.step(state: ChatOpenScreenFillState(), input: makeInput(isConnecting: true, canFetchFromServer: false)).action == .wait)
        #expect(ChatOpenScreenFillPolicy.step(state: ChatOpenScreenFillState(), input: makeInput(isConnecting: false, canFetchFromServer: false)).action == .settle)
        let stalled = ChatOpenScreenFillPolicy.step(state: started, input: makeInput(oldestLoadedStepIndex: 200))
        #expect(stalled.action == .settle)
        #expect(stalled.nextState.isSettled)
    }

    @Test("Open screen fill re-arms once when disjoint fresh tail replaces stale cache without restarting on live news")
    func openScreenFillRearmsOnceWhenDisjointFreshTailReplacesStaleCache() {
        func makeInput(
            isContentScrollable: Bool = false,
            oldestLoadedStepIndex: Int = 320,
            hasUnloadedServerHistoryPrefix: Bool = true,
            isPinnedToBottom: Bool = true,
            isUserDragging: Bool = false,
            canFetchFromServer: Bool = true
        ) -> ChatOpenScreenFillInput {
            ChatOpenScreenFillInput(
                hasRenderedItems: true,
                hasSettledInitialScroll: true,
                hasMeasuredScrollability: true,
                isContentScrollable: isContentScrollable,
                isPinnedToBottom: isPinnedToBottom,
                isUserDragging: isUserDragging,
                hiddenLocalPrefixCount: 0,
                bufferedCachedSteps: 0,
                hasUnloadedServerHistoryPrefix: hasUnloadedServerHistoryPrefix,
                oldestLoadedStepIndex: oldestLoadedStepIndex,
                isInitialStepsLoading: false,
                isAwaitingHistoricalPrefix: false,
                isConnecting: false,
                isRemoteLoadInFlight: false,
                isLocalExpandInFlight: false,
                isPullRefreshing: false,
                hasFailedBoundary: false,
                canFetchFromServer: canFetchFromServer,
                isVerificationMode: false
            )
        }

        // 1. Stale cache [0, 120) fills screen on open -> settles remembering floor 0.
        let settledOnCache = ChatOpenScreenFillPolicy.step(
            state: ChatOpenScreenFillState(),
            input: makeInput(isContentScrollable: true, oldestLoadedStepIndex: 0, hasUnloadedServerHistoryPrefix: false)
        )
        #expect(settledOnCache.action == .settle)
        #expect(settledOnCache.nextState.settledAtOldestStepIndex == 0)

        // 2. Normal live update / turn fold at the same floor must NOT restart open-fill.
        let settledAt200 = ChatOpenScreenFillPolicy.step(
            state: ChatOpenScreenFillState(),
            input: makeInput(isContentScrollable: true, oldestLoadedStepIndex: 200)
        ).nextState
        let foldedSameFloor = ChatOpenScreenFillPolicy.step(
            state: settledAt200,
            input: makeInput(isContentScrollable: false, oldestLoadedStepIndex: 200)
        )
        #expect(foldedSameFloor.action == .settle)
        #expect(foldedSameFloor.nextState.isSettled)

        // 3. Disjoint fresh tail [320, 370) replaces stale cache [0, 120) -> floor jumps 0 -> 320.
        #expect(settledOnCache.nextState.canRearmForDisjointTail(
            oldestLoadedStepIndex: 320,
            hasUnloadedServerHistoryPrefix: true,
            isPinnedToBottom: true,
            canFetchFromServer: true
        ))
        let rearmed = ChatOpenScreenFillPolicy.step(
            state: settledOnCache.nextState,
            input: makeInput(isContentScrollable: false, oldestLoadedStepIndex: 320)
        )
        #expect(rearmed.action == .fetchRemotePage)
        #expect(rearmed.nextState.remotePagesFetched == 1)
        #expect(!rearmed.nextState.isSettled)

        // 4. Settling due to user drag/unpin never re-arms on disjoint tail.
        let settledByDrag = ChatOpenScreenFillPolicy.step(
            state: ChatOpenScreenFillState(),
            input: makeInput(oldestLoadedStepIndex: 0, isUserDragging: true)
        ).nextState
        #expect(settledByDrag.settledAtOldestStepIndex == nil)
        #expect(ChatOpenScreenFillPolicy.step(
            state: settledByDrag,
            input: makeInput(oldestLoadedStepIndex: 320)
        ).action == .settle)
    }
}
