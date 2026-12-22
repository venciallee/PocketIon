package dev.antigravity.shared.domain

import dev.antigravity.shared.protocol.AdaptiveCongestionController
import dev.antigravity.shared.protocol.AdaptiveNetworkQualityTracker
import dev.antigravity.shared.protocol.CongestionLevel
import dev.antigravity.shared.protocol.CongestionSignals
import dev.antigravity.shared.protocol.ConnectionPowerPolicy
import dev.antigravity.shared.protocol.NetworkQualityBudget
import dev.antigravity.shared.protocol.NetworkQualityTier
import dev.antigravity.shared.protocol.ScheduledTaskDescriptor
import dev.antigravity.shared.protocol.SchedulerBudgetConfig
import dev.antigravity.shared.protocol.SchedulerPriority
import dev.antigravity.shared.protocol.SchedulerRejectReason
import dev.antigravity.shared.protocol.SchedulerRejectedException
import dev.antigravity.shared.protocol.SchedulerResourceClass
import dev.antigravity.shared.protocol.SchedulerTaskIntent
import dev.antigravity.shared.protocol.UnifiedTaskNetworkScheduler
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UnifiedSchedulerAndBackpressureTest {

    @Test
    fun fiveTierAdaptiveBudgetMatrixPerSessionShrinkLowDataLowPowerAndGradualRecovery() {
        var nowMs = 100_000L
        val tracker = AdaptiveNetworkQualityTracker(clockMs = { nowMs })

        // Verify exact 5-tier spec matrix.
        val excellent = NetworkQualityBudget.forTier(NetworkQualityTier.EXCELLENT_WIFI)
        assertEquals(100, excellent.initialWindowSteps)
        assertEquals(120, excellent.historyPageSteps)
        assertEquals(30, excellent.completedUnreadPreloadSteps)
        assertEquals(20, excellent.runningPreloadSteps)
        assertEquals(8, excellent.maxPreloadCandidates)
        assertEquals(1, excellent.relayPreloadConcurrency)
        assertEquals(15_000L, excellent.runningMinRefreshIntervalMs)
        assertEquals(1_048_576L, excellent.perPreloadMaxBytes)
        assertEquals(8_388_608L, excellent.perMinutePreloadMaxBytes)
        assertEquals(3, excellent.ordinaryReadConcurrency)
        assertEquals(1, excellent.perDesktopBulkConcurrency)

        val normal = NetworkQualityBudget.forTier(NetworkQualityTier.NORMAL_WIFI)
        assertEquals(80, normal.initialWindowSteps)
        assertEquals(90, normal.historyPageSteps)
        assertEquals(20, normal.completedUnreadPreloadSteps)
        assertEquals(15, normal.runningPreloadSteps)
        assertEquals(5, normal.maxPreloadCandidates)
        assertEquals(1, normal.relayPreloadConcurrency)
        assertEquals(30_000L, normal.runningMinRefreshIntervalMs)
        assertEquals(524_288L, normal.perPreloadMaxBytes)
        assertEquals(3_145_728L, normal.perMinutePreloadMaxBytes)
        assertEquals(2, normal.ordinaryReadConcurrency)

        val cellular = NetworkQualityBudget.forTier(NetworkQualityTier.CELLULAR_5G)
        assertEquals(60, cellular.initialWindowSteps)
        assertEquals(60, cellular.historyPageSteps)
        assertEquals(12, cellular.completedUnreadPreloadSteps)
        assertEquals(8, cellular.runningPreloadSteps)
        assertEquals(2, cellular.maxPreloadCandidates)
        assertEquals(1, cellular.relayPreloadConcurrency)
        assertEquals(60_000L, cellular.runningMinRefreshIntervalMs)
        assertEquals(262_144L, cellular.perPreloadMaxBytes)
        assertEquals(1_048_576L, cellular.perMinutePreloadMaxBytes)
        assertEquals(2, cellular.ordinaryReadConcurrency)

        val weak = NetworkQualityBudget.forTier(NetworkQualityTier.WEAK)
        assertEquals(15, weak.initialWindowSteps)
        assertEquals(10, weak.historyPageSteps)
        assertEquals(0, weak.completedUnreadPreloadSteps)
        assertEquals(0, weak.runningPreloadSteps)
        assertEquals(0, weak.maxPreloadCandidates)
        assertEquals(0, weak.relayPreloadConcurrency)
        assertEquals(Long.MAX_VALUE, weak.runningMinRefreshIntervalMs)
        assertEquals(0L, weak.perPreloadMaxBytes)
        assertEquals(0L, weak.perMinutePreloadMaxBytes)
        assertEquals(1, weak.ordinaryReadConcurrency)
        assertFalse(weak.allowBackgroundPreload)

        val veryWeak = NetworkQualityBudget.forTier(NetworkQualityTier.VERY_WEAK)
        assertEquals(8, veryWeak.initialWindowSteps)
        assertEquals(5, veryWeak.historyPageSteps)
        assertEquals(0, veryWeak.completedUnreadPreloadSteps)
        assertEquals(0, veryWeak.runningPreloadSteps)
        assertEquals(0, veryWeak.maxPreloadCandidates)
        assertEquals(0, veryWeak.relayPreloadConcurrency)
        assertEquals(Long.MAX_VALUE, veryWeak.runningMinRefreshIntervalMs)
        assertEquals(0L, veryWeak.perPreloadMaxBytes)
        assertEquals(0L, veryWeak.perMinutePreloadMaxBytes)
        assertEquals(1, veryWeak.ordinaryReadConcurrency)
        assertFalse(veryWeak.allowBackgroundPreload)

        // Low-Data & Low-Power both disable speculative preloads while keeping interactive windows.
        tracker.recordControlRttSample(80L)
        val lowDataBudget = tracker.classify(
            isReachable = true,
            isExpensiveOrCellular = false,
            isConstrainedLowData = true,
            nowMs = nowMs,
        )
        assertFalse(lowDataBudget.allowBackgroundPreload)
        assertEquals(0, lowDataBudget.maxPreloadCandidates)

        val lowPowerBudget = tracker.classify(
            isReachable = true,
            isExpensiveOrCellular = false,
            isConstrainedLowData = false,
            nowMs = nowMs,
            isLowPowerMode = true,
        )
        assertEquals(NetworkQualityTier.EXCELLENT_WIFI, lowPowerBudget.tier)
        assertFalse(lowPowerBudget.allowBackgroundPreload)
        assertEquals(0, lowPowerBudget.maxPreloadCandidates)
        assertEquals(100, lowPowerBudget.initialWindowSteps)

        // Per-session bytes/step dynamic window shrink: heavy media chat shrinks without penalizing text chat.
        repeat(8) {
            tracker.recordPayloadBytesPerStep(payloadBytes = 800_000L, stepCount = 5, cascadeId = "cas-heavy-media")
        }
        repeat(8) {
            tracker.recordPayloadBytesPerStep(payloadBytes = 4_000L, stepCount = 5, cascadeId = "cas-light-text")
        }
        val heavyWindow = tracker.effectiveStepWindow(
            requestedSteps = 50,
            budget = excellent,
            isPreload = false,
            cascadeId = "cas-heavy-media",
        )
        val lightWindow = tracker.effectiveStepWindow(
            requestedSteps = 50,
            budget = excellent,
            isPreload = false,
            cascadeId = "cas-light-text",
        )
        assertTrue(heavyWindow in 5..20, "Heavy 160KB/step session must shrink window, got $heavyWindow")
        assertEquals(50, lightWindow, "Lightweight text session must retain full 50-step window")

        // Congestion fast-drop (stop preloads -> shrink window -> lower concurrency) & gradual 1-step recovery.
        val controller = AdaptiveCongestionController(
            clockMs = { nowMs },
            recoveryHoldDurationMs = 15_000L,
            minHealthySamplesForStepUp = 2,
            initialTier = NetworkQualityTier.EXCELLENT_WIFI,
        )
        val mild = controller.evaluate(
            CongestionSignals(controlRttMs = 90L, queueWaitMs = 300L, frameDropCount = 4),
            nowMs = nowMs,
        )
        assertEquals(CongestionLevel.MILD, mild.congestionLevel)
        assertTrue(mild.speculativePreloadPaused, "Mild congestion must immediately pause speculative preloads")
        assertFalse(mild.effectiveBudget.allowBackgroundPreload)

        val severe = controller.evaluate(
            CongestionSignals(controlRttMs = 2_800L, queueWaitMs = 1_600L, decodeBacklog = 70),
            nowMs = nowMs,
        )
        assertEquals(CongestionLevel.SEVERE, severe.congestionLevel)
        assertEquals(NetworkQualityTier.VERY_WEAK, severe.effectiveTier, "Severe congestion must fast-drop to VERY_WEAK")
        assertEquals(8, severe.effectiveBudget.initialWindowSteps)
        assertEquals(1, severe.ordinaryReadConcurrencyCap)

        // Healthy link returns: MUST step up only 1 tier per sustained stability window.
        val healthy = CongestionSignals(controlRttMs = 70L, throughputBytesPerSec = 5_000_000L)
        nowMs += 1_000L
        assertEquals(NetworkQualityTier.VERY_WEAK, controller.evaluate(healthy, nowMs).effectiveTier)
        nowMs += 10_000L // only 10s elapsed since first healthy sample (< 15s hold)
        assertEquals(NetworkQualityTier.VERY_WEAK, controller.evaluate(healthy, nowMs).effectiveTier)

        nowMs += 5_000L // 15s elapsed -> step 1: VERY_WEAK -> WEAK
        assertEquals(NetworkQualityTier.WEAK, controller.evaluate(healthy, nowMs).effectiveTier)

        // Immediate next sample still stays WEAK (no multi-tier jump).
        nowMs += 1_000L
        assertEquals(NetworkQualityTier.WEAK, controller.evaluate(healthy, nowMs).effectiveTier)

        // Step 2: WEAK -> CELLULAR_5G after another 15s
        nowMs += 15_000L
        assertEquals(NetworkQualityTier.CELLULAR_5G, controller.evaluate(healthy, nowMs).effectiveTier)

        // Step 3: CELLULAR_5G -> NORMAL_WIFI
        nowMs += 1_000L
        controller.evaluate(healthy, nowMs)
        nowMs += 15_000L
        assertEquals(NetworkQualityTier.NORMAL_WIFI, controller.evaluate(healthy, nowMs).effectiveTier)

        // Step 4: NORMAL_WIFI -> EXCELLENT_WIFI
        nowMs += 1_000L
        controller.evaluate(healthy, nowMs)
        nowMs += 15_000L
        val recovered = controller.evaluate(healthy, nowMs)
        assertEquals(NetworkQualityTier.EXCELLENT_WIFI, recovered.effectiveTier)
        assertFalse(recovered.speculativePreloadPaused)
    }

    @Test
    fun backgroundBulkDownloadDoesNotBlockP0SendOrP1UserPageAndTracksRealQueueDelay() = runTest {
        var nowMs = 50_000L
        val scheduler = UnifiedTaskNetworkScheduler(
            clockMs = { nowMs },
            initialTier = NetworkQualityTier.EXCELLENT_WIFI,
        )

        val bulk1Started = CompletableDeferred<Unit>()
        val releaseBulk1 = CompletableDeferred<Unit>()

        // Same RPC ("StreamAgentStateUpdates") carries P3 for background preload vs P1 for user page.
        val bulk1Desc = ScheduledTaskDescriptor(
            intent = SchedulerTaskIntent.RUNNING_INCREMENTAL_PRELOAD,
            rpcMethod = "StreamAgentStateUpdates",
            hostKey = "desktop:mac-a",
            cascadeId = "cas-demo-1",
            consumer = "background-preloader",
            estimatedBytes = 512_000L,
            generation = 1L,
        )
        assertEquals(SchedulerPriority.P3_RUNNING_PRELOAD, bulk1Desc.priority)
        assertEquals(SchedulerResourceClass.BULK_RESPONSE, bulk1Desc.resourceClass)

        val bulk1Job = async {
            scheduler.execute(bulk1Desc) { permit ->
                bulk1Started.complete(Unit)
                releaseBulk1.await()
                permit
            }
        }
        bulk1Started.await()

        // Queue a second bulk download on the same Desktop (per-Desktop bulk concurrency = 1 -> must wait).
        val bulk2Desc = bulk1Desc.copy(cascadeId = "cas-demo-2")
        val bulk2Job = async {
            scheduler.execute(bulk2Desc) { permit -> permit }
        }
        yield()
        assertEquals(1, scheduler.diagnosticsSnapshot(nowMs).queuedCount, "2nd Desktop bulk transfer must queue")

        // User opens the same conversation page (P1 ORDINARY_READ) and sends a message (P0 INTERACTIVE_WRITE).
        val userPageDesc = ScheduledTaskDescriptor(
            intent = SchedulerTaskIntent.USER_PAGE_HISTORY,
            rpcMethod = "StreamAgentStateUpdates",
            hostKey = "desktop:mac-a",
            cascadeId = "cas-demo-1",
            consumer = "chat-screen",
            estimatedBytes = 64_000L,
            generation = 2L,
        )
        assertEquals(SchedulerPriority.P1_ACTIVE_CHAT, userPageDesc.priority)
        assertEquals(SchedulerResourceClass.ORDINARY_READ, userPageDesc.resourceClass)

        val sendDesc = ScheduledTaskDescriptor(
            intent = SchedulerTaskIntent.SEND_MESSAGE,
            rpcMethod = "SendUserCascadeMessage",
            hostKey = "desktop:mac-a",
            cascadeId = "cas-demo-1",
            consumer = "chat-composer",
            idempotencyKey = "msg-demo-1",
            generation = 2L,
        )
        assertEquals(SchedulerPriority.P0_INTERACTIVE_CRITICAL, sendDesc.priority)
        assertEquals(SchedulerResourceClass.INTERACTIVE_WRITE, sendDesc.resourceClass)

        // P0 send and P1 user page MUST complete immediately with 0ms wait despite active + queued bulk downloads.
        val sendPermit = scheduler.execute(sendDesc) { it }
        val pagePermit = scheduler.execute(userPageDesc) { it }
        assertEquals(0L, sendPermit.queueWaitMs, "P0 send must NEVER wait behind background bulk queue")
        assertEquals(0L, pagePermit.queueWaitMs, "P1 active chat page must NOT be blocked by background bulk slot")

        // Long stream runs in its own isolated lane without consuming bulk or ordinary read slots.
        val streamPermit = scheduler.execute(
            ScheduledTaskDescriptor(
                intent = SchedulerTaskIntent.LIVE_STREAM,
                rpcMethod = "StreamAgentStateUpdates",
                hostKey = "desktop:mac-a",
                cascadeId = "cas-demo-1",
            ),
        ) { it }
        assertEquals(SchedulerResourceClass.LONG_STREAM, streamPermit.resourceClass)
        assertEquals(0L, streamPermit.queueWaitMs)

        // Advance virtual clock by 350ms, then release bulk1 -> bulk2 records real 350ms queue wait!
        nowMs += 350L
        releaseBulk1.complete(Unit)
        bulk1Job.await()
        val bulk2Permit = bulk2Job.await()
        assertEquals(350L, bulk2Permit.queueWaitMs, "Queued bulk task must record real monotonic queue delay")

        val diag = scheduler.diagnosticsSnapshot(nowMs)
        assertEquals(350L, diag.maxQueueWaitMs)
        assertEquals(0, diag.queuedCount)
        assertEquals(0L, diag.globalInFlightBytes, "All permits and reserved bytes must release immediately")
    }

    @Test
    fun perDesktopIsolationBackoffPermitReleaseAgePromotionExpiryAndRollbackFlag() = runTest {
        var nowMs = 200_000L
        val scheduler = UnifiedTaskNetworkScheduler(
            clockMs = { nowMs },
            config = SchedulerBudgetConfig(agePromotionIntervalMs = 1_500L),
            initialTier = NetworkQualityTier.EXCELLENT_WIFI,
        )

        // 1. Per-Desktop isolation: degrade mac-a severely; mac-b and cloud:direct remain healthy & unaffected.
        val macADecision = scheduler.updateHostCongestionSignals(
            hostKey = "desktop:mac-a",
            signals = CongestionSignals(controlRttMs = 3_000L, isTunnelDegraded = true),
            nowMs = nowMs,
        )
        val macBDecision = scheduler.updateHostCongestionSignals(
            hostKey = "desktop:mac-b",
            signals = CongestionSignals(controlRttMs = 90L),
            nowMs = nowMs,
        )
        val cloudDecision = scheduler.updateHostCongestionSignals(
            hostKey = "cloud:direct",
            signals = CongestionSignals(controlRttMs = 110L),
            nowMs = nowMs,
        )
        assertEquals(NetworkQualityTier.VERY_WEAK, macADecision.effectiveTier)
        assertEquals(1, macADecision.ordinaryReadConcurrencyCap)
        assertTrue(macADecision.speculativePreloadPaused)

        assertEquals(NetworkQualityTier.EXCELLENT_WIFI, macBDecision.effectiveTier)
        assertEquals(3, macBDecision.ordinaryReadConcurrencyCap)
        assertFalse(macBDecision.speculativePreloadPaused)

        assertEquals(NetworkQualityTier.EXCELLENT_WIFI, cloudDecision.effectiveTier)
        assertEquals(3, cloudDecision.ordinaryReadConcurrencyCap)

        // Speculative preload on degraded mac-a is shed, while mac-b still executes speculative preload cleanly.
        val macAReject = assertFailsWith<SchedulerRejectedException> {
            scheduler.execute(
                ScheduledTaskDescriptor(
                    intent = SchedulerTaskIntent.RUNNING_INCREMENTAL_PRELOAD,
                    rpcMethod = "StreamAgentStateUpdates",
                    hostKey = "desktop:mac-a",
                    cascadeId = "cas-a",
                ),
            ) { it }
        }
        assertEquals(SchedulerRejectReason.CONGESTION_SHED, macAReject.reason)
        val macBPreload = scheduler.execute(
            ScheduledTaskDescriptor(
                intent = SchedulerTaskIntent.RUNNING_INCREMENTAL_PRELOAD,
                rpcMethod = "StreamAgentStateUpdates",
                hostKey = "desktop:mac-b",
                cascadeId = "cas-b",
            ),
        ) { it }
        assertEquals("desktop:mac-b", macBPreload.hostKey)

        // 2. Retry backoff MUST NOT hold a read permit during backoff sleep!
        var permitsDuringBackoff = -1
        val retryResult = scheduler.executeWithBackoff(
            descriptor = ScheduledTaskDescriptor(
                intent = SchedulerTaskIntent.ESSENTIAL_SUMMARY_SYNC,
                rpcMethod = "GetAllCascadeTrajectories",
                hostKey = "desktop:mac-a",
            ),
            maxAttempts = 2,
            backoffDelayMs = { 500L },
            delayFn = { ms ->
                permitsDuringBackoff = scheduler.diagnosticsSnapshot(nowMs).activeByClass[SchedulerResourceClass.ORDINARY_READ] ?: -1
                nowMs += ms
            },
        ) { attempt, _ ->
            if (attempt == 1) throw IllegalStateException("transient failure")
            "ok-attempt-2"
        }
        assertEquals("ok-attempt-2", retryResult)
        assertEquals(0, permitsDuringBackoff, "Read permit MUST be released before sleeping in retry backoff")

        // 3. Age-promotion: occupy mac-a's 1 ordinary read slot, enqueue P4 at t, age +5s, enqueue P2 -> P4 runs first!
        val holdStarted = CompletableDeferred<Unit>()
        val releaseHold = CompletableDeferred<Unit>()
        val holdJob = async {
            scheduler.execute(
                ScheduledTaskDescriptor(
                    intent = SchedulerTaskIntent.OPEN_CHAT_FIRST_SCREEN,
                    rpcMethod = "StreamAgentStateUpdates",
                    hostKey = "desktop:mac-a",
                ),
            ) {
                holdStarted.complete(Unit)
                releaseHold.await()
            }
        }
        holdStarted.await()

        val executionOrder = mutableListOf<String>()
        val p4Job = async {
            scheduler.execute(
                ScheduledTaskDescriptor(
                    intent = SchedulerTaskIntent.LIST_OR_PROJECT_METADATA,
                    rpcMethod = "GetWorkspaceInfos",
                    hostKey = "desktop:mac-a",
                ),
            ) { permit ->
                executionOrder.add("p4")
                permit
            }
        }
        yield()

        // Advance clock by 5s so P4 ages by 3 priority ranks (P4 -> P1)!
        nowMs += 5_000L
        val p2Job = async {
            scheduler.execute(
                ScheduledTaskDescriptor(
                    intent = SchedulerTaskIntent.ESSENTIAL_SUMMARY_SYNC,
                    rpcMethod = "GetAllCascadeTrajectories",
                    hostKey = "desktop:mac-a",
                ),
            ) { permit ->
                executionOrder.add("p2")
                permit
            }
        }
        yield()
        releaseHold.complete(Unit)
        holdJob.await()
        val p4Permit = p4Job.await()
        p2Job.await()
        assertTrue(p4Permit.wasAgePromoted, "Starved essential P4 task must be age-promoted")
        assertEquals(listOf("p4", "p2"), executionOrder, "Age-promoted P4 task must preempt fresher P2")

        // 4. Expired speculative preload dropped automatically while queued.
        val bulkHoldStarted = CompletableDeferred<Unit>()
        val releaseBulkHold = CompletableDeferred<Unit>()
        val bulkHoldJob = async {
            scheduler.execute(
                ScheduledTaskDescriptor(
                    intent = SchedulerTaskIntent.RUNNING_INCREMENTAL_PRELOAD,
                    rpcMethod = "StreamAgentStateUpdates",
                    hostKey = "desktop:mac-b",
                    cascadeId = "cas-b-1",
                ),
            ) {
                bulkHoldStarted.complete(Unit)
                releaseBulkHold.await()
            }
        }
        bulkHoldStarted.await()

        val expiredJob = async {
            assertFailsWith<SchedulerRejectedException> {
                scheduler.execute(
                    ScheduledTaskDescriptor(
                        intent = SchedulerTaskIntent.RUNNING_INCREMENTAL_PRELOAD,
                        rpcMethod = "StreamAgentStateUpdates",
                        hostKey = "desktop:mac-b",
                        cascadeId = "cas-b-expired",
                        deadlineMs = nowMs + 500L,
                    ),
                ) { it }
            }
        }
        yield()
        nowMs += 600L // past deadline
        releaseBulkHold.complete(Unit)
        bulkHoldJob.await()
        assertEquals(SchedulerRejectReason.DEADLINE_EXPIRED, expiredJob.await().reason)
        assertTrue(scheduler.diagnosticsSnapshot(nowMs).expiredSpeculativeDropped >= 1L)

        // 5. Internal rollback flag disables speculative preload while keeping interactive operations intact.
        val previousFlag = ConnectionPowerPolicy.enableSpeculativePreload
        try {
            ConnectionPowerPolicy.enableSpeculativePreload = false
            val disabledErr = assertFailsWith<SchedulerRejectedException> {
                scheduler.execute(
                    ScheduledTaskDescriptor(
                        intent = SchedulerTaskIntent.WAITING_OR_COMPLETED_UNREAD_PREP,
                        rpcMethod = "StreamAgentStateUpdates",
                        hostKey = "desktop:mac-b",
                        cascadeId = "cas-b-spec",
                    ),
                ) { it }
            }
            assertEquals(SchedulerRejectReason.SPECULATIVE_DISABLED, disabledErr.reason)

            // Interactive P0 send & P1 page remain 100% functional!
            val interactiveSend = scheduler.execute(
                ScheduledTaskDescriptor(
                    intent = SchedulerTaskIntent.SEND_MESSAGE,
                    rpcMethod = "SendUserCascadeMessage",
                    hostKey = "desktop:mac-b",
                    cascadeId = "cas-b-1",
                ),
            ) { it }
            assertEquals(SchedulerPriority.P0_INTERACTIVE_CRITICAL, interactiveSend.effectivePriority)
        } finally {
            ConnectionPowerPolicy.enableSpeculativePreload = previousFlag
        }

        // 6. Preload hit rate & wasted bytes tracking.
        scheduler.recordPreloadCompleted("cas-hit", estimatedBytes = 40_000L)
        scheduler.recordPreloadCompleted("cas-miss", estimatedBytes = 60_000L)
        assertTrue(scheduler.recordPreloadConsumedByUser("cas-hit"))
        scheduler.recordPreloadEvictedOrCancelled("cas-miss")
        val finalDiag = scheduler.diagnosticsSnapshot(nowMs)
        assertEquals(1L, finalDiag.preloadHitCount)
        assertEquals(2L, finalDiag.preloadTotalCount)
        assertEquals(60_000L, finalDiag.wastedPreloadBytes)
    }

    @Test
    fun streamBackpressureKeepsQueueBoundedPreservesFullTextDeliversCriticalEventsAndDropsStaleGen() = runTest {
        var nowMs = 10_000L
        val scheduler = UnifiedTaskNetworkScheduler(
            clockMs = { nowMs },
            config = SchedulerBudgetConfig(decodePauseWatermark = 16, decodeResumeWatermark = 8),
            initialTier = NetworkQualityTier.EXCELLENT_WIFI,
        )
        val backpressureEvents = mutableListOf<Pair<Int, Boolean>>()
        val controller = StreamBackpressureController(
            clockMs = { nowMs },
            config = StreamBackpressureConfig(
                uiCommitWindowMs = 32L,
                summaryCommitWindowMs = 200L,
                diskWriteWindowMs = 1_000L,
                maxPendingStepSlots = 24,
                backpressureHighWatermark = 16,
                backpressureLowWatermark = 8,
            ),
            onBackpressureChanged = { pending, pressured ->
                backpressureEvents.add(pending to pressured)
            },
        )

        val cascadeId = "cas-demo-stream"
        controller.advanceGeneration(cascadeId, 1L)

        val deliveredTextByStep = linkedMapOf<Int, StringBuilder>()
        val deliveredCriticals = mutableListOf<DeliveredCriticalEvent>()

        fun consumeBatch(batch: StreamCommitBatch?) {
            if (batch == null) return
            for (d in batch.uiDeltas) {
                deliveredTextByStep.getOrPut(d.stepIndex) { StringBuilder() }.append(d.combinedText)
            }
            deliveredCriticals.addAll(batch.criticalEvents)
        }

        // 1. First readable content delivers IMMEDIATELY with 0ms delay.
        val firstRes = controller.ingest(
            StreamRawEvent(
                cascadeId = cascadeId,
                generation = 1L,
                sequence = 1L,
                channel = StreamEventChannel.ACTIVE_UI_DELTA,
                stepIndex = 10,
                textDelta = "Hello ",
            ),
            nowMs = nowMs,
        )
        assertTrue(firstRes.accepted)
        assertNotNull(firstRes.emittedBatch)
        assertEquals(StreamCriticalEventKind.FIRST_READABLE_CONTENT, firstRes.emittedBatch!!.criticalEvents.single().kind)
        consumeBatch(firstRes.emittedBatch)

        // 2. High-rate burst: 40 deltas across multiple steps arriving faster than 32ms UI consumption.
        val expectedStep10 = StringBuilder("Hello ")
        for (i in 2..20) {
            nowMs += 1L
            val token = "tok$i "
            expectedStep10.append(token)
            val res = controller.ingest(
                StreamRawEvent(
                    cascadeId = cascadeId,
                    generation = 1L,
                    sequence = i.toLong(),
                    channel = StreamEventChannel.ACTIVE_UI_DELTA,
                    stepIndex = 10,
                    textDelta = token,
                ),
                nowMs = nowMs,
            )
            consumeBatch(res.emittedBatch)
        }
        // Trigger reverse backpressure to scheduler once pending backlog hits watermark.
        for (stepIdx in 11..28) {
            val res = controller.ingest(
                StreamRawEvent(
                    cascadeId = cascadeId,
                    generation = 1L,
                    sequence = (100 + stepIdx).toLong(),
                    channel = StreamEventChannel.ACTIVE_UI_DELTA,
                    stepIndex = stepIdx,
                    textDelta = "s$stepIdx",
                ),
                nowMs = nowMs,
            )
            consumeBatch(res.emittedBatch)
            if (res.isBackpressureActive) {
                scheduler.updateDecodeBacklog(res.currentUiBacklog, nowMs = nowMs)
            }
        }
        assertTrue(backpressureEvents.any { it.second }, "Burst faster than UI must activate reverse backpressure")
        assertTrue(scheduler.diagnosticsSnapshot(nowMs).decodeBackpressureActive, "Scheduler must observe reverse decode backpressure")

        // While decode backpressure is active, a new BULK_RESPONSE download pauses while P0 send still runs!
        val pausedBulkStarted = CompletableDeferred<Boolean>()
        val pausedBulkJob = launch {
            scheduler.execute(
                ScheduledTaskDescriptor(
                    intent = SchedulerTaskIntent.WAITING_OR_COMPLETED_UNREAD_PREP,
                    rpcMethod = "StreamAgentStateUpdates",
                    hostKey = "desktop:mac-a",
                    cascadeId = "cas-other",
                ),
            ) {
                pausedBulkStarted.complete(true)
            }
        }
        yield()
        assertFalse(pausedBulkStarted.isCompleted, "New bulk download must pause while decode backpressure is active")
        val p0DuringBackpressure = scheduler.execute(
            ScheduledTaskDescriptor(
                intent = SchedulerTaskIntent.SEND_MESSAGE,
                rpcMethod = "SendUserCascadeMessage",
                hostKey = "desktop:mac-a",
                cascadeId = cascadeId,
            ),
        ) { it }
        assertEquals(0L, p0DuringBackpressure.queueWaitMs)

        // 3. Approval arrives mid-stream: MUST flush pending text immediately & deliver WAITING_APPROVAL with 0ms delay!
        val approvalRes = controller.ingest(
            StreamRawEvent(
                cascadeId = cascadeId,
                generation = 1L,
                sequence = 200L,
                channel = StreamEventChannel.CRITICAL_EVENT,
                stepIndex = 28,
                criticalKind = StreamCriticalEventKind.WAITING_APPROVAL,
                detailTag = "cmd-approval-1",
            ),
            nowMs = nowMs,
        )
        assertNotNull(approvalRes.emittedBatch)
        assertTrue(approvalRes.emittedBatch!!.isImmediateCriticalFlush)
        consumeBatch(approvalRes.emittedBatch)

        // Backlog drained -> notify scheduler -> paused bulk download resumes cleanly!
        scheduler.updateDecodeBacklog(approvalRes.currentUiBacklog, nowMs = nowMs)
        assertTrue(pausedBulkStarted.await(), "Paused bulk download must resume after decode backlog drains")
        pausedBulkJob.join()

        // 4. Disconnect + Reconnect advances generation from 1 -> 2.
        consumeBatch(
            controller.ingest(
                StreamRawEvent(
                    cascadeId = cascadeId,
                    generation = 1L,
                    sequence = 201L,
                    channel = StreamEventChannel.CRITICAL_EVENT,
                    criticalKind = StreamCriticalEventKind.DISCONNECT,
                ),
                nowMs = nowMs,
            ).emittedBatch,
        )
        controller.advanceGeneration(cascadeId, 2L)
        consumeBatch(
            controller.ingest(
                StreamRawEvent(
                    cascadeId = cascadeId,
                    generation = 2L,
                    sequence = 202L,
                    channel = StreamEventChannel.CRITICAL_EVENT,
                    criticalKind = StreamCriticalEventKind.RECONNECT,
                ),
                nowMs = nowMs,
            ).emittedBatch,
        )

        // 5. Late stale-generation delta & stale terminal failure from generation 1 MUST be dropped!
        val staleDelta = controller.ingest(
            StreamRawEvent(
                cascadeId = cascadeId,
                generation = 1L,
                sequence = 203L,
                channel = StreamEventChannel.ACTIVE_UI_DELTA,
                stepIndex = 10,
                textDelta = "STALE_CORRUPTION",
            ),
            nowMs = nowMs,
        )
        val staleError = controller.ingest(
            StreamRawEvent(
                cascadeId = cascadeId,
                generation = 1L,
                sequence = 204L,
                channel = StreamEventChannel.CRITICAL_EVENT,
                criticalKind = StreamCriticalEventKind.TERMINAL_FAILED,
            ),
            nowMs = nowMs,
        )
        assertFalse(staleDelta.accepted)
        assertTrue(staleDelta.droppedAsStale)
        assertFalse(staleError.accepted)
        assertTrue(staleError.droppedAsStale)

        // 6. Generation 2 continues and reaches TERMINAL_DONE -> full text intact & terminal state delivered!
        expectedStep10.append("FINAL_OK")
        consumeBatch(
            controller.ingest(
                StreamRawEvent(
                    cascadeId = cascadeId,
                    generation = 2L,
                    sequence = 205L,
                    channel = StreamEventChannel.ACTIVE_UI_DELTA,
                    stepIndex = 10,
                    textDelta = "FINAL_OK",
                ),
                nowMs = nowMs,
            ).emittedBatch,
        )
        consumeBatch(
            controller.ingest(
                StreamRawEvent(
                    cascadeId = cascadeId,
                    generation = 2L,
                    sequence = 206L,
                    channel = StreamEventChannel.CRITICAL_EVENT,
                    criticalKind = StreamCriticalEventKind.TERMINAL_DONE,
                ),
                nowMs = nowMs,
            ).emittedBatch,
        )

        assertEquals(expectedStep10.toString(), deliveredTextByStep[10]?.toString(), "Full streaming text must be 100% intact with zero dropped deltas or stale corruption")
        val kinds = deliveredCriticals.map { it.kind }
        assertTrue(StreamCriticalEventKind.WAITING_APPROVAL in kinds, "Approval event must NEVER be lost")
        assertTrue(StreamCriticalEventKind.DISCONNECT in kinds, "Disconnect event must be delivered")
        assertTrue(StreamCriticalEventKind.RECONNECT in kinds, "Reconnect event must be delivered")
        assertTrue(StreamCriticalEventKind.TERMINAL_DONE in kinds, "Terminal DONE must NEVER be lost")
        assertFalse(StreamCriticalEventKind.TERMINAL_FAILED in kinds, "Stale generation TERMINAL_FAILED must be dropped")

        val diag = controller.diagnosticsSnapshot()
        assertTrue(diag.staleUpdatesDropped >= 2L, "Expected staleUpdatesDropped >= 2, got ${diag.staleUpdatesDropped}")
        assertTrue(diag.uiBacklogPeak in 1..controller.config.maxPendingStepSlots, "Queue peak must remain strictly bounded: ${diag.uiBacklogPeak}")

        // 7. Verify non-active summary (200ms) and ordinary disk write (1000ms) coalescing windows.
        val s1 = controller.ingest(
            StreamRawEvent(
                cascadeId = "cas-bg-summary",
                generation = 1L,
                sequence = 1L,
                channel = StreamEventChannel.NON_ACTIVE_SUMMARY,
                summaryRevision = 10L,
            ),
            nowMs = nowMs,
        )
        assertNull(s1.emittedBatch, "Summary must coalesce within 200ms window")
        controller.ingest(
            StreamRawEvent(
                cascadeId = "cas-bg-summary",
                generation = 1L,
                sequence = 2L,
                channel = StreamEventChannel.NON_ACTIVE_SUMMARY,
                summaryRevision = 11L,
            ),
            nowMs = nowMs + 100L,
        )
        assertTrue(controller.drainDue(nowMs + 199L).summaryCommits.isEmpty(), "Must not drain summary before 200ms")
        val drainedSummary = controller.drainDue(nowMs + 200L)
        assertEquals(1, drainedSummary.summaryCommits.size)
        assertEquals(11L, drainedSummary.summaryCommits.single().latestSummaryRevision)
        assertEquals(2, drainedSummary.summaryCommits.single().mergedUpdateCount)

        val d1 = controller.ingest(
            StreamRawEvent(
                cascadeId = "cas-bg-disk",
                generation = 1L,
                sequence = 1L,
                channel = StreamEventChannel.ORDINARY_DISK_WRITE,
                payloadBytes = 4_096,
            ),
            nowMs = nowMs,
        )
        assertNull(d1.emittedBatch, "Disk write must coalesce within 1000ms window")
        assertTrue(controller.drainDue(nowMs + 999L).diskWrites.isEmpty(), "Must not flush disk write before 1000ms")
        val drainedDisk = controller.drainDue(nowMs + 1_000L)
        assertEquals(1, drainedDisk.diskWrites.size)
        assertEquals(4_096, drainedDisk.diskWrites.single().totalPayloadBytes)
    }

    @Test
    fun deleteClearsBackpressureQueueWaitRecoversGlobalDecodeClearsHostAndQueuedSpeculativeShedsOnFlagFlip() = runTest {
        var nowMs = 300_000L

        // Fix 1: DELETE on pressured cascade clears uiPendingBatchCount & isBackpressureActive.
        val bpTransitions = mutableListOf<Pair<Int, Boolean>>()
        val bpController = StreamBackpressureController(
            clockMs = { nowMs },
            config = StreamBackpressureConfig(
                maxPendingStepSlots = 32,
                backpressureHighWatermark = 16,
                backpressureLowWatermark = 8,
            ),
            onBackpressureChanged = { backlog, pressured -> bpTransitions.add(backlog to pressured) },
        )
        bpController.advanceGeneration("cas-del", 1L)
        // First readable flushes immediately, then 17 distinct step slots hit high watermark (>= 16).
        bpController.ingest(
            StreamRawEvent("cas-del", 1L, 1L, StreamEventChannel.ACTIVE_UI_DELTA, stepIndex = 0, textDelta = "init"),
            nowMs = nowMs,
        )
        for (s in 1..17) {
            bpController.ingest(
                StreamRawEvent("cas-del", 1L, (s + 1).toLong(), StreamEventChannel.ACTIVE_UI_DELTA, stepIndex = s, textDelta = "x"),
                nowMs = nowMs,
            )
        }
        assertTrue(bpController.diagnosticsSnapshot().isBackpressureActive, "Cascade must be under backpressure before DELETE")

        val delRes = bpController.ingest(
            StreamRawEvent("cas-del", 1L, 100L, StreamEventChannel.CRITICAL_EVENT, criticalKind = StreamCriticalEventKind.DELETE),
            nowMs = nowMs,
        )
        assertTrue(delRes.accepted)
        assertFalse(delRes.isBackpressureActive, "DELETE must immediately clear stuck backpressure")
        assertEquals(0, delRes.currentUiBacklog, "DELETE must clear pending backlog count to 0")
        assertEquals(0 to false, bpTransitions.last(), "Backpressure callback must notify (0, false) on DELETE")

        // Fix 2: Stale host.lastQueueWaitMs spike must NOT trap host in SEVERE congestion forever.
        val scheduler = UnifiedTaskNetworkScheduler(
            clockMs = { nowMs },
            config = SchedulerBudgetConfig(
                congestionRecoveryHoldMs = 15_000L,
                congestionMinHealthySamples = 2,
                decodePauseWatermark = 16,
                decodeResumeWatermark = 8,
            ),
            initialTier = NetworkQualityTier.EXCELLENT_WIFI,
        )
        val b1Start = CompletableDeferred<Unit>()
        val b1Release = CompletableDeferred<Unit>()
        val b1 = async {
            scheduler.execute(
                ScheduledTaskDescriptor(
                    intent = SchedulerTaskIntent.RUNNING_INCREMENTAL_PRELOAD,
                    rpcMethod = "StreamAgentStateUpdates",
                    hostKey = "desktop:mac-a",
                    cascadeId = "cas-1",
                ),
            ) {
                b1Start.complete(Unit)
                b1Release.await()
            }
        }
        b1Start.await()
        val b2 = async {
            scheduler.execute(
                ScheduledTaskDescriptor(
                    intent = SchedulerTaskIntent.RUNNING_INCREMENTAL_PRELOAD,
                    rpcMethod = "StreamAgentStateUpdates",
                    hostKey = "desktop:mac-a",
                    cascadeId = "cas-2",
                ),
            ) { it }
        }
        yield()
        nowMs += 2_000L // causes 2000ms queueWaitMs on mac-a (>= 1500ms SEVERE)
        b1Release.complete(Unit)
        b1.await()
        assertEquals(2_000L, b2.await().queueWaitMs)

        // First congestion evaluation consumes the 2000ms spike -> drops to VERY_WEAK.
        val spikeDec = scheduler.updateHostCongestionSignals(
            hostKey = "desktop:mac-a",
            signals = CongestionSignals(controlRttMs = 80L),
            nowMs = nowMs,
        )
        assertEquals(CongestionLevel.SEVERE, spikeDec.congestionLevel)
        assertEquals(NetworkQualityTier.VERY_WEAK, spikeDec.effectiveTier)

        // Subsequent healthy signals with NO new tasks on mac-a MUST evaluate as NONE and step up!
        nowMs += 1_000L
        val healthyStart = scheduler.updateHostCongestionSignals(
            hostKey = "desktop:mac-a",
            signals = CongestionSignals(controlRttMs = 80L),
            nowMs = nowMs,
        )
        assertEquals(CongestionLevel.NONE, healthyStart.congestionLevel, "Consumed queueWait spike must NOT keep host stuck in SEVERE")
        nowMs += 15_000L
        val steppedUp = scheduler.updateHostCongestionSignals(
            hostKey = "desktop:mac-a",
            signals = CongestionSignals(controlRttMs = 80L),
            nowMs = nowMs,
        )
        assertEquals(NetworkQualityTier.WEAK, steppedUp.effectiveTier, "Host must recover 1 tier after sustained healthy hold")

        // Fix 3: Per-host decodeBacklog(20, "desktop:mac-b") cleared by global updateDecodeBacklog(0, null).
        scheduler.updateDecodeBacklog(20, hostKey = "desktop:mac-b", nowMs = nowMs)
        val pausedBulk = CompletableDeferred<Boolean>()
        val pausedJob = launch {
            scheduler.execute(
                ScheduledTaskDescriptor(
                    intent = SchedulerTaskIntent.RUNNING_INCREMENTAL_PRELOAD,
                    rpcMethod = "StreamAgentStateUpdates",
                    hostKey = "desktop:mac-b",
                    cascadeId = "cas-b-bp",
                ),
            ) {
                pausedBulk.complete(true)
            }
        }
        yield()
        assertFalse(pausedBulk.isCompleted, "Per-host decodeBacklog=20 must pause bulk download on mac-b")
        scheduler.updateDecodeBacklog(0, hostKey = null, nowMs = nowMs)
        assertTrue(pausedBulk.await(), "Global updateDecodeBacklog(0, null) must also clear per-host decodeBacklog and resume mac-b bulk")
        pausedJob.join()

        // Fix 4: Queued speculative task without deadline sheds immediately when enableSpeculativePreload flips false.
        val prevFlag = ConnectionPowerPolicy.enableSpeculativePreload
        try {
            ConnectionPowerPolicy.enableSpeculativePreload = true
            val holdStart = CompletableDeferred<Unit>()
            val holdRelease = CompletableDeferred<Unit>()
            val holdJob = async {
                scheduler.execute(
                    ScheduledTaskDescriptor(
                        intent = SchedulerTaskIntent.RUNNING_INCREMENTAL_PRELOAD,
                        rpcMethod = "StreamAgentStateUpdates",
                        hostKey = "desktop:mac-b",
                        cascadeId = "cas-b-hold",
                    ),
                ) {
                    holdStart.complete(Unit)
                    holdRelease.await()
                }
            }
            holdStart.await()

            val queuedSpec = async {
                assertFailsWith<SchedulerRejectedException> {
                    scheduler.execute(
                        ScheduledTaskDescriptor(
                            intent = SchedulerTaskIntent.RUNNING_INCREMENTAL_PRELOAD,
                            rpcMethod = "StreamAgentStateUpdates",
                            hostKey = "desktop:mac-b",
                            cascadeId = "cas-b-queued",
                            deadlineMs = null,
                        ),
                    ) { it }
                }
            }
            yield()
            assertEquals(1, scheduler.diagnosticsSnapshot(nowMs).queuedCount)

            ConnectionPowerPolicy.enableSpeculativePreload = false
            holdRelease.complete(Unit)
            holdJob.await()

            val rej = queuedSpec.await()
            assertEquals(SchedulerRejectReason.SPECULATIVE_DISABLED, rej.reason, "Queued speculative task must be shed cleanly when rollback flag flips false")
            assertTrue(scheduler.diagnosticsSnapshot(nowMs).speculativeDisabledDrops >= 1L)
        } finally {
            ConnectionPowerPolicy.enableSpeculativePreload = prevFlag
        }
    }

    @Test
    fun nativeInteractiveP1ReadBypassesMetadataStarvationAndP4WaitNeverPoisonsCongestion() = runTest {
        var nowMs = 500_000L
        val scheduler = UnifiedTaskNetworkScheduler(
            clockMs = { nowMs },
            config = SchedulerBudgetConfig(agePromotionIntervalMs = 1_500L),
            initialTier = NetworkQualityTier.EXCELLENT_WIFI,
        )

        // Degrade mac-a to ordinaryReadConcurrencyCap == 1.
        val degraded = scheduler.updateHostCongestionSignals(
            hostKey = "desktop:mac-a",
            signals = CongestionSignals(controlRttMs = 2_800L, timeoutRate = 0.5),
            nowMs = nowMs,
        )
        assertEquals(1, degraded.ordinaryReadConcurrencyCap)

        // 1. Slow P4 metadata RPC (e.g. GetSlashCommands / ReadProject) occupies the 1 base slot.
        val slowMetaStarted = CompletableDeferred<Unit>()
        val releaseSlowMeta = CompletableDeferred<Unit>()
        val slowMetaJob = async {
            scheduler.execute(
                ScheduledTaskDescriptor(
                    intent = SchedulerTaskIntent.LIST_OR_PROJECT_METADATA,
                    rpcMethod = "GetSlashCommands",
                    hostKey = "desktop:mac-a",
                ),
            ) {
                slowMetaStarted.complete(Unit)
                releaseSlowMeta.await()
            }
        }
        slowMetaStarted.await()

        // 2. Another P4 metadata RPC queues behind it and ages +5s (promoting P4 -> P1).
        val queuedMetaStarted = CompletableDeferred<Unit>()
        val queuedMetaJob = async {
            scheduler.execute(
                ScheduledTaskDescriptor(
                    intent = SchedulerTaskIntent.LIST_OR_PROJECT_METADATA,
                    rpcMethod = "ReadProject",
                    hostKey = "desktop:mac-a",
                ),
            ) { permit ->
                queuedMetaStarted.complete(Unit)
                permit
            }
        }
        yield()
        nowMs += 5_000L

        // 3. P4 metadata waiting 5s in queue MUST NOT poison host congestion back into SEVERE when RTT is healthy.
        val healthyCheck = scheduler.updateHostCongestionSignals(
            hostKey = "desktop:mac-a",
            signals = CongestionSignals(controlRttMs = 120L, isTunnelDegraded = false),
            nowMs = nowMs,
        )
        assertEquals(
            CongestionLevel.NONE,
            healthyCheck.congestionLevel,
            "Queued P4 metadata must never trap a healthy link in SEVERE congestion",
        )

        // 4. User taps Add Context -> Files (native P1 ReadDir): must acquire +1 fast-lane headroom immediately
        //    with queueWaitMs == 0ms, never blocked behind the in-flight slow metadata RPC!
        val fastReadStarted = CompletableDeferred<Unit>()
        val releaseFastRead = CompletableDeferred<Unit>()
        val fastReadJob = async {
            scheduler.execute(
                ScheduledTaskDescriptor(
                    intent = SchedulerTaskIntent.OPEN_CHAT_FIRST_SCREEN,
                    rpcMethod = "ReadDir",
                    hostKey = "desktop:mac-a",
                    priority = SchedulerPriority.P1_ACTIVE_CHAT,
                ),
            ) { permit ->
                fastReadStarted.complete(Unit)
                releaseFastRead.await()
                permit
            }
        }
        fastReadStarted.await()

        // 5. While both base + fast-lane slots are occupied, enqueue a second native P1 ReadDir.
        //    When a slot frees up, native P1 MUST preempt the older age-promoted P4 ReadProject!
        val dispatchOrder = mutableListOf<String>()
        val secondFastReadJob = async {
            scheduler.execute(
                ScheduledTaskDescriptor(
                    intent = SchedulerTaskIntent.OPEN_CHAT_FIRST_SCREEN,
                    rpcMethod = "ReadDir",
                    hostKey = "desktop:mac-a",
                    priority = SchedulerPriority.P1_ACTIVE_CHAT,
                ),
            ) { permit ->
                dispatchOrder.add("native-p1-readdir")
                permit
            }
        }
        yield()

        releaseFastRead.complete(Unit)
        val fastReadPermit = fastReadJob.await()
        assertEquals(0L, fastReadPermit.queueWaitMs, "First native P1 ReadDir must bypass in-flight slow P4 metadata with 0ms wait")
        secondFastReadJob.await()
        assertFalse(queuedMetaStarted.isCompleted, "Queued P4 metadata must stay behind base cap while slow P4 still holds slot")

        releaseSlowMeta.complete(Unit)
        slowMetaJob.await()
        val queuedMetaPermit = queuedMetaJob.await()
        dispatchOrder.add("promoted-p4-readproject")

        assertTrue(queuedMetaPermit.wasAgePromoted)
        assertEquals(
            listOf("native-p1-readdir", "promoted-p4-readproject"),
            dispatchOrder,
            "Native interactive P1 ReadDir must always preempt older age-promoted P4 metadata",
        )
    }
}
