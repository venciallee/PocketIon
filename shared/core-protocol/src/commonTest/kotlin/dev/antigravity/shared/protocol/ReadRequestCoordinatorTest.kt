package dev.antigravity.shared.protocol

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ReadRequestCoordinatorTest {

    private fun demoKey(
        method: String = "GetAllCascadeTrajectories",
        hostId: String = "demo-mac-1",
        accountId: String = "demo-acct-1",
        channel: String = "relay",
        resourceId: String = "cas-demo-1",
        params: CanonicalRequestParams = CanonicalRequestParams.empty(),
        responseFormat: String = "application/json",
        fieldsSignature: String = "fields=default",
        protocolCapabilitySignature: String = "v2.40|proto=true",
        connectionGeneration: Long = 1L,
    ): ReadRequestKey = ReadRequestKey(
        accountContextHash = ReadRequestKey.hashAccountContext(accountId = accountId, authUser = "0"),
        channel = channel,
        targetHostId = hostId,
        resourceId = resourceId,
        method = method,
        params = params,
        responseFormat = responseFormat,
        fieldsSignature = fieldsSignature,
        protocolCapabilitySignature = protocolCapabilitySignature,
        connectionGeneration = connectionGeneration,
    )

    @Test
    fun firstInteractiveReadDispatchesWithZeroArtificialDebounce() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val trace = OperationDiagnosticTrace()
        val coordinator = ReadRequestCoordinator(
            monotonicClockMs = { testScheduler.currentTime },
            operationTrace = trace,
            dispatcher = dispatcher,
            delayProvider = { ms -> delay(ms) },
        )
        var dispatchedAtMs = -1L
        val deferred = async(dispatcher) {
            coordinator.executeWithOutcome(
                key = demoKey(method = "GetWorkspaceInfos"),
                options = ReadExecutionOptions(
                    ttlMs = ReadTtlPolicy.WORKSPACES_MS,
                    priority = ReadRequestPriority.P0_INTERACTIVE,
                ),
            ) {
                dispatchedAtMs = testScheduler.currentTime
                "workspaces-ok"
            }
        }
        runCurrent()
        assertEquals(0L, dispatchedAtMs, "1st interactive read must dispatch immediately at 0ms with zero debounce")
        val outcome = deferred.await()
        assertEquals("workspaces-ok", outcome.value)
        assertEquals(ReadHitKind.DISPATCHED_FRESH, outcome.hitKind)
        coordinator.close()
    }

    @Test
    fun fiveConcurrentIdenticalReadersShareSingleUpstreamCallAndSingleDecode() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val trace = OperationDiagnosticTrace()
        val coordinator = ReadRequestCoordinator(
            monotonicClockMs = { testScheduler.currentTime },
            operationTrace = trace,
            dispatcher = dispatcher,
            delayProvider = { ms -> delay(ms) },
        )
        var upstreamCalls = 0
        var decodeCalls = 0
        val gate = CompletableDeferred<Unit>()
        val key = demoKey(method = "GetAllCascadeTrajectories")

        val readers = List(5) {
            async(dispatcher) {
                coordinator.executeWithOutcome(
                    key = key,
                    options = ReadExecutionOptions(ttlMs = ReadTtlPolicy.SUMMARIES_MS),
                ) {
                    upstreamCalls += 1
                    gate.await()
                    decodeCalls += 1
                    listOf("cas-demo-1", "cas-demo-2")
                }
            }
        }

        runCurrent()
        assertEquals(1, upstreamCalls, "5 concurrent identical readers must trigger exactly 1 upstream read")
        gate.complete(Unit)
        val outcomes = readers.awaitAll()

        assertEquals(1, upstreamCalls)
        assertEquals(1, decodeCalls, "Decode must execute once and share decoded result across all 5 readers")
        assertTrue(outcomes.all { it.value == listOf("cas-demo-1", "cas-demo-2") })
        assertEquals(1, outcomes.count { it.hitKind == ReadHitKind.DISPATCHED_FRESH })
        assertEquals(4, outcomes.count { it.hitKind == ReadHitKind.IN_FLIGHT_COALESCED })

        val stats = coordinator.statsSnapshot()
        assertEquals(4L, stats.sharedReadHits)
        assertEquals(4L, stats.inFlightCoalescedHits)
        assertEquals(0L, stats.duplicateDecodeCount)
        assertEquals(0L, stats.wrongReuseCount)
        assertEquals(4L, trace.countersSnapshot().sharedReadHits)
        assertTrue(
            trace.formatReportLines(nowMs = 1_000L).any { it.contains("Read Coalescing: sharedHits=4") },
            "Diagnostics report must surface anonymized read coalescing counters",
        )
        coordinator.close()
    }

    @Test
    fun graceWindowHalfOpenBoundary299Rejoins300And301StartFresh() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val trace = OperationDiagnosticTrace()
        val coordinator = ReadRequestCoordinator(
            monotonicClockMs = { testScheduler.currentTime },
            operationTrace = trace,
            dispatcher = dispatcher,
            delayProvider = { ms -> delay(ms) },
        )
        val key = demoKey(method = "GetWorkspaceInfos")

        // Case A: Rejoin at 299ms (inside half-open [0, 300ms)) -> rejoins SAME in-flight task!
        var dispatches = 0
        var gate1 = CompletableDeferred<String>()
        val waiter1 = async(dispatcher) {
            coordinator.executeWithOutcome(
                key = key,
                options = ReadExecutionOptions(
                    ttlMs = 0L,
                    graceMs = LastConsumerGracePolicy.SHORT_300MS.graceMs,
                    estimatedResponseBytes = 4_096L,
                ),
            ) {
                dispatches += 1
                gate1.await()
            }
        }
        runCurrent()
        assertEquals(1, dispatches)

        // Last consumer departs at t = 100ms
        advanceTimeBy(100L)
        runCurrent()
        waiter1.cancel()
        runCurrent()

        // Advance 299ms -> t = 399ms (still < 400ms expiry)
        advanceTimeBy(299L)
        runCurrent()
        val waiter2 = async(dispatcher) {
            coordinator.executeWithOutcome(
                key = key,
                options = ReadExecutionOptions(
                    ttlMs = 0L,
                    graceMs = LastConsumerGracePolicy.SHORT_300MS.graceMs,
                    estimatedResponseBytes = 4_096L,
                ),
            ) {
                dispatches += 1
                "unexpected-fresh"
            }
        }
        runCurrent()
        assertEquals(1, dispatches, "Waiter arriving at 299ms must rejoin existing task during 300ms grace")
        gate1.complete("rejoined-payload")
        val outcome2 = waiter2.await()
        assertEquals("rejoined-payload", outcome2.value)
        assertEquals(ReadHitKind.GRACE_REJOIN, outcome2.hitKind)
        assertEquals(1L, coordinator.statsSnapshot().graceRejoinHits)
        assertEquals(1L, trace.countersSnapshot().graceRejoinHits)
        assertEquals(0L, coordinator.statsSnapshot().wastedCancelBytes)

        // Case B: Exact boundary 300ms (half-open expired) -> starts FRESH task without resurrecting dead task!
        var cancelledOld = false
        val gate2 = CompletableDeferred<String>()
        val waiter3 = async(dispatcher) {
            coordinator.executeWithOutcome(
                key = key,
                options = ReadExecutionOptions(
                    ttlMs = 0L,
                    graceMs = LastConsumerGracePolicy.SHORT_300MS.graceMs,
                    estimatedResponseBytes = 8_192L,
                ),
            ) {
                dispatches += 1
                try {
                    gate2.await()
                } catch (ce: CancellationException) {
                    cancelledOld = true
                    throw ce
                }
            }
        }
        runCurrent()
        assertEquals(2, dispatches)

        // Last consumer departs -> grace starts at currentTime
        waiter3.cancel()
        runCurrent()

        // Advance exact 300ms boundary
        advanceTimeBy(300L)
        val waiter4 = async(dispatcher) {
            coordinator.executeWithOutcome(
                key = key,
                options = ReadExecutionOptions(
                    ttlMs = 0L,
                    graceMs = LastConsumerGracePolicy.SHORT_300MS.graceMs,
                ),
            ) {
                dispatches += 1
                "fresh-at-300ms"
            }
        }
        runCurrent()
        val outcome4 = waiter4.await()
        assertEquals(3, dispatches, "Arrival at exact 300ms boundary must NOT rejoin; must start fresh")
        assertEquals("fresh-at-300ms", outcome4.value)
        assertEquals(ReadHitKind.DISPATCHED_FRESH, outcome4.hitKind)
        assertTrue(cancelledOld, "Expired task must be cancelled and never resurrected")
        assertEquals(8_192L, coordinator.statsSnapshot().wastedCancelBytes)
        assertEquals(8_192L, trace.countersSnapshot().wastedCancelBytes)

        // Case C: 301ms after departure -> grace timer already fired, fresh task starts cleanly
        val gate3 = CompletableDeferred<String>()
        val waiter5 = async(dispatcher) {
            coordinator.executeWithOutcome(
                key = key,
                options = ReadExecutionOptions(
                    ttlMs = 0L,
                    graceMs = LastConsumerGracePolicy.SHORT_300MS.graceMs,
                    estimatedResponseBytes = 2_048L,
                ),
            ) {
                dispatches += 1
                gate3.await()
            }
        }
        runCurrent()
        assertEquals(4, dispatches)
        waiter5.cancel()
        runCurrent()
        advanceTimeBy(301L)
        runCurrent()
        assertEquals(0, coordinator.activeInFlightCount(), "Expired task must be cleaned up by 301ms")
        val outcome6 = async(dispatcher) {
            coordinator.executeWithOutcome(
                key = key,
                options = ReadExecutionOptions(ttlMs = 0L),
            ) {
                dispatches += 1
                "fresh-at-301ms"
            }
        }.await()
        assertEquals(5, dispatches)
        assertEquals("fresh-at-301ms", outcome6.value)
        assertEquals(ReadHitKind.DISPATCHED_FRESH, outcome6.hitKind)
        coordinator.close()
    }

    @Test
    fun immediateCancelOnHeavyResponseCongestionAccountSwitchAndSuspend() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val coordinator = ReadRequestCoordinator(
            monotonicClockMs = { testScheduler.currentTime },
            operationTrace = OperationDiagnosticTrace(),
            dispatcher = dispatcher,
            delayProvider = { ms -> delay(ms) },
        )

        // 1. Heavy response cancels immediately (0ms grace) on last-consumer departure
        var heavyCancelled = false
        val heavyJob = async(dispatcher) {
            coordinator.execute(
                key = demoKey(method = "GetCascadeTrajectorySteps", resourceId = "cas-heavy"),
                options = ReadExecutionOptions(
                    graceMs = LastConsumerGracePolicy.LONG_1000MS.graceMs,
                    isHeavyResponse = true,
                    estimatedResponseBytes = 1_048_576L,
                ),
            ) {
                try {
                    CompletableDeferred<String>().await()
                } catch (ce: CancellationException) {
                    heavyCancelled = true
                    throw ce
                }
            }
        }
        runCurrent()
        heavyJob.cancel()
        runCurrent()
        assertTrue(heavyCancelled, "Heavy response must cancel immediately on last-consumer departure")
        assertEquals(0, coordinator.activeInFlightCount())

        // 2. Severe congestion cancels immediately on last-consumer departure
        coordinator.setSevereCongestion(true)
        var congestedCancelled = false
        val congestedJob = async(dispatcher) {
            coordinator.execute(
                key = demoKey(method = "GetWorkspaceInfos"),
                options = ReadExecutionOptions(graceMs = LastConsumerGracePolicy.MEDIUM_500MS.graceMs),
            ) {
                try {
                    CompletableDeferred<String>().await()
                } catch (ce: CancellationException) {
                    congestedCancelled = true
                    throw ce
                }
            }
        }
        runCurrent()
        congestedJob.cancel()
        runCurrent()
        assertTrue(congestedCancelled, "Severe congestion must bypass grace window and cancel immediately")
        coordinator.setSevereCongestion(false)

        // 3. ACCOUNT_SWITCH cancels in-flight immediately even with active waiter
        var accountSwitchCancelled = false
        val activeJob = launch(dispatcher) {
            runCatching {
                coordinator.execute(
                    key = demoKey(method = "GetUserStatus"),
                    options = ReadExecutionOptions(graceMs = LastConsumerGracePolicy.LONG_1000MS.graceMs),
                ) {
                    try {
                        CompletableDeferred<String>().await()
                    } catch (ce: CancellationException) {
                        accountSwitchCancelled = true
                        throw ce
                    }
                }
            }
        }
        runCurrent()
        coordinator.invalidateAll(ReadInvalidationReason.ACCOUNT_SWITCH)
        runCurrent()
        assertTrue(accountSwitchCancelled, "Account switch must immediately cancel active in-flight reads")
        activeJob.join()
        coordinator.close()
    }

    @Test
    fun monotonicTtlHalfOpenBoundary499Hit500And501MissAndNoTtlExtension() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val coordinator = ReadRequestCoordinator(
            monotonicClockMs = { testScheduler.currentTime },
            operationTrace = OperationDiagnosticTrace(),
            dispatcher = dispatcher,
            delayProvider = { ms -> delay(ms) },
        )
        val key = demoKey(method = "GetAllCascadeTrajectories")
        var fetchCount = 0

        // Complete at t = 1000ms with TTL = 500ms
        advanceTimeBy(1_000L)
        val r0 = coordinator.executeWithOutcome(
            key = key,
            options = ReadExecutionOptions(ttlMs = 500L),
        ) {
            fetchCount += 1
            "snap-$fetchCount"
        }
        assertEquals("snap-1", r0.value)
        assertEquals(ReadHitKind.DISPATCHED_FRESH, r0.hitKind)

        // Hit at t = 1200ms (age = 200ms) -> HIT, MUST NOT extend TTL!
        advanceTimeBy(200L)
        val rMid = coordinator.executeWithOutcome(
            key = key,
            options = ReadExecutionOptions(ttlMs = 500L),
        ) {
            fetchCount += 1
            "snap-$fetchCount"
        }
        assertEquals("snap-1", rMid.value)
        assertEquals(ReadHitKind.COMPLETED_CACHE, rMid.hitKind)
        assertEquals(1, fetchCount)

        // Hit at t = 1499ms (age = 499ms < 500ms) -> HIT!
        advanceTimeBy(299L)
        val r499 = coordinator.executeWithOutcome(
            key = key,
            options = ReadExecutionOptions(ttlMs = 500L),
        ) {
            fetchCount += 1
            "snap-$fetchCount"
        }
        assertEquals("snap-1", r499.value)
        assertEquals(ReadHitKind.COMPLETED_CACHE, r499.hitKind)
        assertEquals(1, fetchCount)

        // Exact boundary t = 1500ms (age = 500ms == TTL) -> MUST re-validate!
        advanceTimeBy(1L)
        val r500 = coordinator.executeWithOutcome(
            key = key,
            options = ReadExecutionOptions(ttlMs = 500L),
        ) {
            fetchCount += 1
            "snap-$fetchCount"
        }
        assertEquals("snap-2", r500.value)
        assertEquals(ReadHitKind.DISPATCHED_FRESH, r500.hitKind)
        assertEquals(2, fetchCount)

        // Advance 501ms past completion (t = 2001ms) -> MUST re-validate!
        advanceTimeBy(501L)
        val r501 = coordinator.executeWithOutcome(
            key = key,
            options = ReadExecutionOptions(ttlMs = 500L),
        ) {
            fetchCount += 1
            "snap-$fetchCount"
        }
        assertEquals("snap-3", r501.value)
        assertEquals(ReadHitKind.DISPATCHED_FRESH, r501.hitKind)
        assertEquals(3, fetchCount)

        // TTL = 0 still coalesces concurrent in-flight reads, but does NOT cache after completion
        val ttl0Key = demoKey(method = "GetWorkspaceInfos")
        var ttl0Calls = 0
        val gate = CompletableDeferred<Unit>()
        val c1 = async(dispatcher) {
            coordinator.executeWithOutcome(ttl0Key, ReadExecutionOptions(ttlMs = 0L)) {
                ttl0Calls += 1
                gate.await()
                "live-$ttl0Calls"
            }
        }
        val c2 = async(dispatcher) {
            coordinator.executeWithOutcome(ttl0Key, ReadExecutionOptions(ttlMs = 0L)) {
                ttl0Calls += 1
                "unexpected"
            }
        }
        runCurrent()
        gate.complete(Unit)
        val res1 = c1.await()
        val res2 = c2.await()
        assertEquals(1, ttl0Calls, "TTL=0 must still coalesce concurrent in-flight reads")
        assertEquals(ReadHitKind.IN_FLIGHT_COALESCED, res2.hitKind)
        assertEquals(res1.value, res2.value)

        val afterTtl0 = coordinator.executeWithOutcome(ttl0Key, ReadExecutionOptions(ttlMs = 0L)) {
            ttl0Calls += 1
            "live-$ttl0Calls"
        }
        assertEquals(2, ttl0Calls, "TTL=0 must not serve completed cache after completion")
        assertEquals(ReadHitKind.DISPATCHED_FRESH, afterTtl0.hitKind)
        coordinator.close()
    }

    @Test
    fun midFlightInvalidationPreventsStaleLateResponseFromOverwritingNewerRevision() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val coordinator = ReadRequestCoordinator(
            monotonicClockMs = { testScheduler.currentTime },
            operationTrace = OperationDiagnosticTrace(),
            dispatcher = dispatcher,
            delayProvider = { ms -> delay(ms) },
        )
        val key = demoKey(method = "GetCascadeTrajectory", resourceId = "cas-demo-rev")
        val staleGate = CompletableDeferred<String>()
        val freshGate = CompletableDeferred<String>()
        var dispatches = 0

        // 1. Stale read dispatches at rev 0 (t = 0)
        val staleReader = async(dispatcher) {
            coordinator.executeWithOutcome(key, ReadExecutionOptions(ttlMs = 5_000L)) {
                dispatches += 1
                staleGate.await()
            }
        }
        runCurrent()
        assertEquals(1, dispatches)

        // 2. Mid-flight new message invalidates resource -> rev 1 (t = 100ms)
        advanceTimeBy(100L)
        coordinator.invalidateResource(
            targetHostId = "demo-mac-1",
            resourceId = "cas-demo-rev",
            reason = ReadInvalidationReason.NEW_MESSAGE,
        )

        // 3. New caller arrives at t = 100ms -> MUST NOT join stale rev-0 task; starts rev-1 task
        val freshReader = async(dispatcher) {
            coordinator.executeWithOutcome(key, ReadExecutionOptions(ttlMs = 5_000L)) {
                dispatches += 1
                freshGate.await()
            }
        }
        runCurrent()
        assertEquals(2, dispatches, "Caller after mid-flight invalidation must dispatch fresh read")

        // 4. Fresh task completes at t = 150ms and populates cache with rev-1
        advanceTimeBy(50L)
        freshGate.complete("fresh-rev-1")
        assertEquals("fresh-rev-1", freshReader.await().value)

        // 5. Stale rev-0 task finishes late at t = 3000ms -> MUST NOT overwrite rev-1 cache or refresh TTL!
        advanceTimeBy(2_850L)
        staleGate.complete("stale-rev-0")
        assertEquals("stale-rev-0", staleReader.await().value)

        // 6. Reader at t = 3000ms still gets "fresh-rev-1" from cache (not stale-rev-0!)
        val verifyFresh = coordinator.executeWithOutcome(key, ReadExecutionOptions(ttlMs = 5_000L)) {
            dispatches += 1
            "unexpected-refetch"
        }
        assertEquals("fresh-rev-1", verifyFresh.value)
        assertEquals(ReadHitKind.COMPLETED_CACHE, verifyFresh.hitKind)
        assertTrue(coordinator.statsSnapshot().staleWritePreventedCount >= 1L)
        assertEquals(0L, coordinator.statsSnapshot().wrongReuseCount)

        // 7. Advance to t = 5150ms (5000ms after fresh completed at t = 150ms):
        //    If stale-rev-0 at t = 3000ms had refreshed TTL, this would wrongly hit cache; it MUST miss!
        advanceTimeBy(2_150L)
        val afterFreshTtl = coordinator.executeWithOutcome(key, ReadExecutionOptions(ttlMs = 5_000L)) {
            dispatches += 1
            "rev-1-revalidated"
        }
        assertEquals("rev-1-revalidated", afterFreshTtl.value)
        assertEquals(ReadHitKind.DISPATCHED_FRESH, afterFreshTtl.hitKind)
        assertEquals(3, dispatches)
        coordinator.close()
    }

    @Test
    fun waiterTimeoutAndCancellationAreIsolatedAndPriorityPromotes() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val coordinator = ReadRequestCoordinator(
            monotonicClockMs = { testScheduler.currentTime },
            operationTrace = OperationDiagnosticTrace(),
            dispatcher = dispatcher,
            delayProvider = { ms -> delay(ms) },
        )
        val key = demoKey(method = "GetWorkspaceInfos")
        val gate = CompletableDeferred<String>()
        val promotedLanes = mutableListOf<ReadRequestPriority>()
        var dispatches = 0

        // Waiter 1: P3 preload with short 150ms deadline
        val waiter1 = async(dispatcher) {
            runCatching {
                coordinator.executeWithOutcome(
                    key = key,
                    options = ReadExecutionOptions(
                        ttlMs = 0L,
                        priority = ReadRequestPriority.P3_PRELOAD,
                        waiterDeadlineMs = 150L,
                        onPriorityPromoted = { promotedLanes.add(it) },
                    ),
                ) {
                    dispatches += 1
                    gate.await()
                }
            }
        }
        runCurrent()

        // Waiter 2: P0 interactive with 1000ms deadline -> joins and promotes priority!
        val waiter2 = async(dispatcher) {
            coordinator.executeWithOutcome(
                key = key,
                options = ReadExecutionOptions(
                    ttlMs = 0L,
                    priority = ReadRequestPriority.P0_INTERACTIVE,
                    waiterDeadlineMs = 1_000L,
                ),
            ) {
                dispatches += 1
                "unexpected"
            }
        }
        // Waiter 3: cancelled explicitly at t = 50ms
        val waiter3 = async(dispatcher) {
            coordinator.executeWithOutcome(
                key = key,
                options = ReadExecutionOptions(ttlMs = 0L, priority = ReadRequestPriority.P2_ESSENTIAL_SYNC),
            ) {
                dispatches += 1
                "unexpected"
            }
        }
        runCurrent()
        assertEquals(1, dispatches)
        assertEquals(listOf(ReadRequestPriority.P0_INTERACTIVE), promotedLanes)
        assertEquals(1L, coordinator.statsSnapshot().priorityPromotionsCount)

        // Cancel waiter 3 at t = 50ms -> does NOT disturb waiter 1 or 2
        advanceTimeBy(50L)
        waiter3.cancel()
        runCurrent()

        // Advance to t = 150ms -> waiter 1 times out independently, waiter 2 keeps waiting!
        advanceTimeBy(100L)
        runCurrent()
        val res1 = waiter1.await()
        assertTrue(res1.exceptionOrNull() is ReadWaiterTimeoutException, "Waiter 1 must time out independently at 150ms")

        // Complete shared task at t = 400ms -> waiter 2 succeeds cleanly!
        advanceTimeBy(250L)
        gate.complete("shared-success")
        val out2 = waiter2.await()
        assertEquals("shared-success", out2.value)
        assertEquals(ReadHitKind.IN_FLIGHT_COALESCED, out2.hitKind)
        assertEquals(1, dispatches)
        coordinator.close()
    }

    @Test
    fun strongProbeAndForceRefreshNeverUseStaleCacheOrDowngrade() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val coordinator = ReadRequestCoordinator(
            monotonicClockMs = { testScheduler.currentTime },
            operationTrace = OperationDiagnosticTrace(),
            dispatcher = dispatcher,
            delayProvider = { ms -> delay(ms) },
        )
        val key = demoKey(method = "GetWorkspaceInfos")
        var dispatches = 0

        // Seed business micro-cache via STANDARD read
        val initial = coordinator.executeWithOutcome(
            key = key,
            options = ReadExecutionOptions(ttlMs = 10_000L, strength = ReadRequestStrength.STANDARD),
        ) {
            dispatches += 1
            "cached-biz"
        }
        assertEquals("cached-biz", initial.value)
        assertEquals(1, dispatches)

        // STRONG_PROBE MUST bypass ordinary business micro-cache
        val probe = coordinator.executeWithOutcome(
            key = key,
            options = ReadExecutionOptions(ttlMs = 10_000L, strength = ReadRequestStrength.STRONG_PROBE),
        ) {
            dispatches += 1
            "live-probe"
        }
        assertEquals("live-probe", probe.value)
        assertEquals(ReadHitKind.DISPATCHED_FRESH, probe.hitKind)
        assertEquals(2, dispatches)

        // STRONG_PROBE MUST NOT join a weaker in-flight STANDARD task
        val weakGate = CompletableDeferred<String>()
        val weakKey = demoKey(method = "GetAllCascadeTrajectories")
        val weakTask = async(dispatcher) {
            coordinator.executeWithOutcome(
                key = weakKey,
                options = ReadExecutionOptions(ttlMs = 1_000L, strength = ReadRequestStrength.WEAK_BACKGROUND),
            ) {
                dispatches += 1
                weakGate.await()
            }
        }
        runCurrent()
        val strongTask = async(dispatcher) {
            coordinator.executeWithOutcome(
                key = weakKey,
                options = ReadExecutionOptions(ttlMs = 0L, strength = ReadRequestStrength.STRONG_PROBE),
            ) {
                dispatches += 1
                "strong-direct"
            }
        }
        runCurrent()
        assertEquals("strong-direct", strongTask.await().value)
        assertEquals(4, dispatches, "Strong probe must never downgrade to an in-flight weak task")
        weakGate.complete("weak-done")
        assertEquals("weak-done", weakTask.await().value)

        // FORCE_REFRESH skips cached entry and refreshes cache
        val forced = coordinator.executeWithOutcome(
            key = key,
            options = ReadExecutionOptions(ttlMs = 10_000L, strength = ReadRequestStrength.FORCE_REFRESH),
        ) {
            dispatches += 1
            "forced-fresh"
        }
        assertEquals("forced-fresh", forced.value)
        assertEquals(ReadHitKind.DISPATCHED_FRESH, forced.hitKind)
        coordinator.close()
    }

    @Test
    fun sharedFailureDoesNotMultiplyRetriesAndNeverPopulatesSuccessCache() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val coordinator = ReadRequestCoordinator(
            monotonicClockMs = { testScheduler.currentTime },
            operationTrace = OperationDiagnosticTrace(),
            dispatcher = dispatcher,
            delayProvider = { ms -> delay(ms) },
        )
        val key = demoKey(method = "ListInstances")
        val gate = CompletableDeferred<Unit>()
        var dispatches = 0

        val waiters = List(5) {
            async(dispatcher) {
                runCatching {
                    coordinator.execute(key, ReadExecutionOptions(ttlMs = 2_000L)) {
                        dispatches += 1
                        gate.await()
                        throw AntigravityRpcError.HttpError(503, "Relay temporarily unavailable")
                    }
                }
            }
        }
        runCurrent()
        assertEquals(1, dispatches, "5 concurrent readers must share 1 attempt")
        gate.complete(Unit)
        val results = waiters.awaitAll()
        assertTrue(results.all { it.isFailure }, "All 5 waiters must receive the shared failure")
        assertEquals(1, dispatches, "Failure must NOT trigger multiplied retries per waiter")

        // Next call immediately after failure MUST dispatch fresh (failed requests NEVER populate cache)
        val recovered = coordinator.executeWithOutcome(key, ReadExecutionOptions(ttlMs = 2_000L)) {
            dispatches += 1
            "recovered-list"
        }
        assertEquals("recovered-list", recovered.value)
        assertEquals(ReadHitKind.DISPATCHED_FRESH, recovered.hitKind)
        assertEquals(2, dispatches)
        coordinator.close()
    }

    @Test
    fun emptyAndPartialPagesLeaveMissingStepsRetryable() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val coordinator = ReadRequestCoordinator(
            monotonicClockMs = { testScheduler.currentTime },
            operationTrace = OperationDiagnosticTrace(),
            dispatcher = dispatcher,
            delayProvider = { ms -> delay(ms) },
        )
        val scope = StepRangeScopeKey(
            accountContextHash = ReadRequestKey.hashAccountContext("demo-acct-1"),
            channel = "relay",
            targetHostId = "demo-mac-1",
            resourceId = "cas-demo-long",
            method = "GetCascadeTrajectorySteps",
            responseFormat = "application/proto",
            connectionGeneration = 1L,
        )

        val page = StepInterval(30, 35)
        val options = ReadExecutionOptions(ttlMs = 30_000L)
        for (indices in listOf(emptyList(), listOf(34, 30, 34, 33))) {
            val result = coordinator.executeStepRange(
                scopeKey = scope, requestedInterval = page, options = options,
                stepIndexOf = { it: Int -> it },
            ) { _, _ -> indices }
            assertEquals(listOf(page), result.dispatchedDeltas)
        }
        val retry = coordinator.executeStepRange(
            scopeKey = scope, requestedInterval = page, options = options,
            stepIndexOf = { it: Int -> it },
        ) { delta, _ -> (delta.startInclusive until delta.endExclusive).toList() }
        assertEquals(listOf(StepInterval(31, 33)), retry.dispatchedDeltas)
        assertEquals((30 until 35).toList(), retry.steps)
        coordinator.close()
    }

    @Test
    fun intervalSubtractionReuse50CachedPlus50InFlightAnd120RequestFetchesOnly20Delta() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val coordinator = ReadRequestCoordinator(
            monotonicClockMs = { testScheduler.currentTime },
            operationTrace = OperationDiagnosticTrace(),
            dispatcher = dispatcher,
            delayProvider = { ms -> delay(ms) },
        )
        val scope = StepRangeScopeKey(
            accountContextHash = ReadRequestKey.hashAccountContext("demo-acct-1"),
            channel = "relay",
            targetHostId = "demo-mac-1",
            resourceId = "cas-demo-long",
            method = "GetCascadeTrajectorySteps",
            responseFormat = "application/proto",
            connectionGeneration = 1L,
        )

        data class FakeStep(val stepIndex: Int, val body: String)

        val dispatchedIntervals = mutableListOf<StepInterval>()

        // 1. Seed cached interval [3651, 3701) (50 steps)
        val cachedOutcome = coordinator.executeStepRange(
            scopeKey = scope,
            requestedInterval = StepInterval(3651, 3701),
            options = ReadExecutionOptions(ttlMs = 5_000L),
            stepIndexOf = { it.stepIndex },
        ) { delta, _ ->
            dispatchedIntervals.add(delta)
            (delta.startInclusive until delta.endExclusive).map { FakeStep(it, "cached-$it") }
        }
        assertEquals(50, cachedOutcome.steps.size)
        assertEquals(listOf(StepInterval(3651, 3701)), dispatchedIntervals)

        // 2. Start in-flight interval [3601, 3651) (50 steps), held open on a gate
        val inFlightGate = CompletableDeferred<Unit>()
        val inFlightReader = async(dispatcher) {
            coordinator.executeStepRange(
                scopeKey = scope,
                requestedInterval = StepInterval(3601, 3651),
                options = ReadExecutionOptions(ttlMs = 5_000L),
                stepIndexOf = { it.stepIndex },
            ) { delta, _ ->
                dispatchedIntervals.add(delta)
                inFlightGate.await()
                (delta.startInclusive until delta.endExclusive).map { FakeStep(it, "inflight-$it") }
            }
        }
        runCurrent()
        assertEquals(listOf(StepInterval(3651, 3701), StepInterval(3601, 3651)), dispatchedIntervals)

        // 3. Request [3581, 3701) (120 steps):
        //    Subtract cached [3651, 3701) + in-flight [3601, 3651) -> MUST dispatch ONLY [3581, 3601) (20 steps)!
        val wideReader = async(dispatcher) {
            coordinator.executeStepRange(
                scopeKey = scope,
                requestedInterval = StepInterval(3581, 3701),
                options = ReadExecutionOptions(ttlMs = 5_000L),
                stepIndexOf = { it.stepIndex },
            ) { delta, _ ->
                dispatchedIntervals.add(delta)
                (delta.startInclusive until delta.endExclusive).map { FakeStep(it, "delta-$it") }
            }
        }
        runCurrent()

        // Release in-flight [3601, 3651)
        inFlightGate.complete(Unit)
        val inFlightOut = inFlightReader.await()
        val wideOut = wideReader.await()

        assertEquals(50, inFlightOut.steps.size)
        assertEquals(120, wideOut.steps.size, "Merged range must contain all 120 steps [3581, 3701)")
        assertEquals((3581 until 3701).toList(), wideOut.steps.map { it.stepIndex })
        assertEquals(listOf(StepInterval(3581, 3601)), wideOut.dispatchedDeltas, "Must dispatch ONLY missing 20-step delta")
        assertEquals(listOf(StepInterval(3651, 3701)), wideOut.cachedIntervalsUsed)
        assertEquals(listOf(StepInterval(3601, 3651)), wideOut.inFlightIntervalsJoined)
        assertEquals(
            listOf(StepInterval(3651, 3701), StepInterval(3601, 3651), StepInterval(3581, 3601)),
            dispatchedIntervals,
            "Never widens to full history [0, 3701)",
        )
        coordinator.close()
    }

    @Test
    fun crossHostAccountFieldCapabilityGenerationAndBinaryProtobufNeverShare() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val coordinator = ReadRequestCoordinator(
            monotonicClockMs = { testScheduler.currentTime },
            operationTrace = OperationDiagnosticTrace(),
            dispatcher = dispatcher,
            delayProvider = { ms -> delay(ms) },
        )

        // Binary Protobuf payloads that would both collapse to U+FFFD if UTF-8 stringified!
        val protoBytesA = byteArrayOf(0x08, 0x80.toByte(), 0xFF.toByte(), 0x01)
        val protoBytesB = byteArrayOf(0x08, 0xFE.toByte(), 0xC0.toByte(), 0x01)
        val paramsA = CanonicalRequestParams.fromProtobuf(protoBytesA)
        val paramsB = CanonicalRequestParams.fromProtobuf(protoBytesB)
        assertNotEquals(paramsA, paramsB, "Distinct arbitrary binary Protobuf bytes must never collide")
        assertFalse(paramsA.toString().contains("secret-token"))

        // Privacy check: raw credentials never appear in key or anonymized tag
        val secretKey = ReadRequestKey(
            accountContextHash = ReadRequestKey.hashAccountContext(
                accountId = "user@demo.invalid",
                authUser = "0",
                credentialFingerprintSeed = "SAPISID=super-secret-cookie-value",
            ),
            channel = "relay",
            targetHostId = "demo-mac-host",
            resourceId = "cas-secret-1",
            method = "GetCascadeTrajectorySteps",
            params = paramsA,
        )
        assertFalse(secretKey.accountContextHash.contains("super-secret-cookie-value"))
        assertFalse(secretKey.anonymizedTag().contains("demo-mac-host"))
        assertFalse(secretKey.anonymizedTag().contains("cas-secret-1"))

        val distinctKeys = listOf(
            demoKey(hostId = "demo-mac-1", accountId = "acct-1", fieldsSignature = "f=a", protocolCapabilitySignature = "cap=1", connectionGeneration = 1L, params = paramsA),
            demoKey(hostId = "demo-mac-2", accountId = "acct-1", fieldsSignature = "f=a", protocolCapabilitySignature = "cap=1", connectionGeneration = 1L, params = paramsA),
            demoKey(hostId = "demo-mac-1", accountId = "acct-2", fieldsSignature = "f=a", protocolCapabilitySignature = "cap=1", connectionGeneration = 1L, params = paramsA),
            demoKey(hostId = "demo-mac-1", accountId = "acct-1", fieldsSignature = "f=b", protocolCapabilitySignature = "cap=1", connectionGeneration = 1L, params = paramsA),
            demoKey(hostId = "demo-mac-1", accountId = "acct-1", fieldsSignature = "f=a", protocolCapabilitySignature = "cap=2", connectionGeneration = 1L, params = paramsA),
            demoKey(hostId = "demo-mac-1", accountId = "acct-1", fieldsSignature = "f=a", protocolCapabilitySignature = "cap=1", connectionGeneration = 2L, params = paramsA),
            demoKey(hostId = "demo-mac-1", accountId = "acct-1", fieldsSignature = "f=a", protocolCapabilitySignature = "cap=1", connectionGeneration = 1L, params = paramsB),
            demoKey(hostId = "demo-mac-1", accountId = "acct-1", channel = "direct", fieldsSignature = "f=a", protocolCapabilitySignature = "cap=1", connectionGeneration = 1L, params = paramsA),
            demoKey(hostId = "demo-mac-1", accountId = "acct-1", responseFormat = "application/proto", fieldsSignature = "f=a", protocolCapabilitySignature = "cap=1", connectionGeneration = 1L, params = paramsA),
        )

        val gate = CompletableDeferred<Unit>()
        var dispatches = 0
        val jobs = distinctKeys.mapIndexed { idx, k ->
            async(dispatcher) {
                coordinator.executeWithOutcome(k, ReadExecutionOptions(ttlMs = 10_000L)) {
                    dispatches += 1
                    gate.await()
                    "res-$idx"
                }
            }
        }
        runCurrent()
        assertEquals(distinctKeys.size, dispatches, "Every distinct host/account/channel/field/cap/gen/proto key must execute separately")
        gate.complete(Unit)
        val outcomes = jobs.awaitAll()
        assertEquals(distinctKeys.indices.map { "res-$it" }, outcomes.map { it.value })
        assertTrue(outcomes.all { it.hitKind == ReadHitKind.DISPATCHED_FRESH })
        coordinator.close()
    }

    @Test
    fun identicalWriteRpcsNeverCoalesceAndRollbackFlagDisablesCoalescingCleanly() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val coordinator = ReadRequestCoordinator(
            monotonicClockMs = { testScheduler.currentTime },
            operationTrace = OperationDiagnosticTrace(),
            dispatcher = dispatcher,
            delayProvider = { ms -> delay(ms) },
        )

        // Two identical concurrent user text sends MUST remain two separate messages!
        val sendParams = CanonicalRequestParams.fromKeyValues(
            mapOf("cascadeId" to "cas-demo-1", "text" to "continue"),
        )
        val sendKey = demoKey(method = "SendUserCascadeMessage", params = sendParams)
        var sendExecutions = 0
        val sendGate = CompletableDeferred<Unit>()
        val send1 = async(dispatcher) {
            coordinator.executeWithOutcome(sendKey, ReadExecutionOptions(ttlMs = 60_000L)) {
                val id = ++sendExecutions
                sendGate.await()
                "msg-$id"
            }
        }
        val send2 = async(dispatcher) {
            coordinator.executeWithOutcome(sendKey, ReadExecutionOptions(ttlMs = 60_000L)) {
                val id = ++sendExecutions
                sendGate.await()
                "msg-$id"
            }
        }
        runCurrent()
        assertEquals(2, sendExecutions, "Two identical SendUserCascadeMessage calls must NEVER coalesce")
        sendGate.complete(Unit)
        val out1 = send1.await()
        val out2 = send2.await()
        assertEquals(ReadHitKind.BYPASSED_UNLISTED_OR_DISABLED, out1.hitKind)
        assertEquals(ReadHitKind.BYPASSED_UNLISTED_OR_DISABLED, out2.hitKind)
        assertNotEquals(out1.value, out2.value)

        // Verify all mutating write methods are strictly excluded from whitelist
        val forbiddenWrites = listOf(
            "SendUserCascadeMessage",
            "HandleCascadeUserInteraction",
            "CancelCascadeInvocation",
            "DeleteCascadeTrajectory",
            "StartCascade",
            "CreateProject",
            "RenameCascadeTrajectory",
            "RenameProject",
            "JetboxWriteState",
        )
        for (writeMethod in forbiddenWrites) {
            assertFalse(
                ReadRequestPolicy.isWhitelistedReadOnlyMethod(writeMethod),
                "$writeMethod must never be in read-only whitelist",
            )
            assertTrue(
                ReadRequestPolicy.isMutatingWriteMethod(writeMethod),
                "$writeMethod must be classified as mutating write",
            )
        }

        // Rollback flag ConnectionPowerPolicy.enableReadRequestCoalescing = false disables coalescing cleanly
        val readKey = demoKey(method = "GetWorkspaceInfos")
        try {
            ConnectionPowerPolicy.enableReadRequestCoalescing = false
            var calls = 0
            val r1 = coordinator.executeWithOutcome(readKey, ReadExecutionOptions(ttlMs = 20_000L)) {
                calls += 1
                "v$calls"
            }
            val r2 = coordinator.executeWithOutcome(readKey, ReadExecutionOptions(ttlMs = 20_000L)) {
                calls += 1
                "v$calls"
            }
            assertEquals(2, calls, "Rollback flag=false must bypass read caching/coalescing")
            assertEquals(ReadHitKind.BYPASSED_UNLISTED_OR_DISABLED, r1.hitKind)
            assertEquals(ReadHitKind.BYPASSED_UNLISTED_OR_DISABLED, r2.hitKind)
        } finally {
            ConnectionPowerPolicy.enableReadRequestCoalescing = true
        }
        coordinator.close()
    }

    @Test
    fun overlappingInFlightStepRangesJoinStrongestOnlyWithoutRedundantWeakerJoin() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val coordinator = ReadRequestCoordinator(
            monotonicClockMs = { testScheduler.currentTime },
            operationTrace = OperationDiagnosticTrace(),
            dispatcher = dispatcher,
            delayProvider = { ms -> delay(ms) },
        )
        val scope = StepRangeScopeKey(
            accountContextHash = ReadRequestKey.hashAccountContext("demo-acct-1"),
            channel = "relay",
            targetHostId = "demo-mac-1",
            resourceId = "cas-demo-overlap",
            method = "GetCascadeTrajectorySteps",
            responseFormat = "application/proto",
            connectionGeneration = 1L,
        )

        data class FakeStep(val stepIndex: Int, val source: String)

        val weakGate = CompletableDeferred<Unit>()
        val standardGate = CompletableDeferred<Unit>()
        var dispatches = 0

        // 1. Start WEAK_BACKGROUND task for [3601, 3651)
        val weakReader = async(dispatcher) {
            coordinator.executeStepRange(
                scopeKey = scope,
                requestedInterval = StepInterval(3601, 3651),
                options = ReadExecutionOptions(ttlMs = 0L, strength = ReadRequestStrength.WEAK_BACKGROUND),
                stepIndexOf = { it.stepIndex },
            ) { delta, _ ->
                dispatches += 1
                weakGate.await()
                (delta.startInclusive until delta.endExclusive).map { FakeStep(it, "weak") }
            }
        }
        runCurrent()

        // 2. Start STANDARD task for the SAME [3601, 3651) -> cannot downgrade to weak, dispatches fresh
        val standardReader = async(dispatcher) {
            coordinator.executeStepRange(
                scopeKey = scope,
                requestedInterval = StepInterval(3601, 3651),
                options = ReadExecutionOptions(ttlMs = 0L, strength = ReadRequestStrength.STANDARD),
                stepIndexOf = { it.stepIndex },
            ) { delta, _ ->
                dispatches += 1
                standardGate.await()
                (delta.startInclusive until delta.endExclusive).map { FakeStep(it, "standard") }
            }
        }
        runCurrent()
        assertEquals(2, dispatches)

        // 3. New WEAK_BACKGROUND caller arrives -> MUST join ONLY the strongest (STANDARD) task!
        //    When standardGate completes while weakGate is STILL pending, weakFollower MUST return immediately.
        val weakFollower = async(dispatcher) {
            coordinator.executeStepRange(
                scopeKey = scope,
                requestedInterval = StepInterval(3601, 3651),
                options = ReadExecutionOptions(ttlMs = 0L, strength = ReadRequestStrength.WEAK_BACKGROUND),
                stepIndexOf = { it.stepIndex },
            ) { delta, _ ->
                dispatches += 1
                (delta.startInclusive until delta.endExclusive).map { FakeStep(it, "unexpected") }
            }
        }
        runCurrent()
        assertEquals(2, dispatches, "Follower must reuse existing in-flight range without dispatching")
        assertEquals(1L, coordinator.statsSnapshot().inFlightCoalescedHits, "Follower must join only 1 strongest task, not both")

        standardGate.complete(Unit)
        val followerOut = weakFollower.await()
        assertEquals(50, followerOut.steps.size)
        assertTrue(followerOut.steps.all { it.source == "standard" })
        assertEquals(50, standardReader.await().steps.size)

        weakGate.complete(Unit)
        assertEquals(50, weakReader.await().steps.size)
        coordinator.close()
    }

    private fun demoStepScope(): StepRangeScopeKey = StepRangeScopeKey(
        accountContextHash = ReadRequestKey.hashAccountContext("demo-acct-1"),
        channel = "relay",
        targetHostId = "demo-mac-1",
        resourceId = "cas-demo-long",
        method = "GetCascadeTrajectorySteps",
        responseFormat = "application/proto",
        connectionGeneration = 1L,
    )

    /**
     * Cancels the first reader at the one moment when its read is registered but not started yet: another
     * read has taken the lock in between. A second reader of the same data must still get an answer.
     */
    private fun assertReadSurvivesCancelledFirstReader(
        read: suspend (ReadRequestCoordinator, onFetch: () -> Unit) -> Unit,
    ) = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var onNextLock: (() -> Unit)? = null
        val coordinator = ReadRequestCoordinator(
            // The coordinator reads the clock while it holds its lock.
            monotonicClockMs = {
                onNextLock?.also { onNextLock = null }?.invoke()
                testScheduler.currentTime
            },
            operationTrace = OperationDiagnosticTrace(),
            dispatcher = dispatcher,
            delayProvider = { ms -> delay(ms) },
        )
        var fetches = 0
        lateinit var firstReader: Job
        onNextLock = {
            launch(dispatcher, start = CoroutineStart.UNDISPATCHED) {
                coordinator.execute(key = demoKey(method = "GetWorkspaceInfos")) { "other" }
            }
            onNextLock = { firstReader.cancel() }
        }
        firstReader = launch(dispatcher) { read(coordinator) { fetches += 1 } }
        runCurrent()
        assertTrue(firstReader.isCancelled)

        val secondReader = launch(dispatcher) { read(coordinator) { fetches += 1 } }
        advanceUntilIdle()

        assertTrue(secondReader.isCompleted, "The second reader must not wait for a read that never started")
        assertEquals(1, fetches)
        secondReader.cancel()
        coordinator.close()
    }

    @Test
    fun readIsStartedEvenIfItsFirstReaderIsCancelledBeforeLaunch() =
        assertReadSurvivesCancelledFirstReader { coordinator, onFetch ->
            coordinator.execute(key = demoKey(), options = ReadExecutionOptions(ttlMs = ReadTtlPolicy.SUMMARIES_MS)) {
                onFetch()
                "summaries"
            }
        }

    @Test
    fun stepRangeReadIsStartedEvenIfItsFirstReaderIsCancelledBeforeLaunch() =
        assertReadSurvivesCancelledFirstReader { coordinator, onFetch ->
            coordinator.executeStepRange(
                scopeKey = demoStepScope(),
                requestedInterval = StepInterval(0, 3),
                options = ReadExecutionOptions(ttlMs = ReadTtlPolicy.COMPLETED_LATEST_MS),
                stepIndexOf = { it: Int -> it },
            ) { delta, _ ->
                onFetch()
                (delta.startInclusive until delta.endExclusive).toList()
            }
        }
}
