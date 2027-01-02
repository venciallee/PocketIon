package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.platform.NoopNetworkReachabilityMonitor
import dev.antigravity.shared.platform.StaticPowerStateProvider
import dev.antigravity.shared.protocol.AgentStateLiveUpdate
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.CloudRelayJspbCodec
import dev.antigravity.shared.protocol.ConnectEnvelope
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.headersOf
import io.ktor.util.encodeBase64
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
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
import okio.ByteString
import okio.ByteString.Companion.toByteString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Verifies P0-B Tail-Delta-First, Stream-as-Accelerator ownership for open Cloud Relay
 * conversations and strict per-host push-health scoping.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class IdleRelayTailConvergenceTest {

    @Test
    fun idlePeerChatConvergesWithoutPush() = runTest {
        val fixture = Fixture(this, serverStepCount = 763)
        fixture.use {
            // Host A (primary) push is healthy; Host B (peer) push is down.
            fixture.setHealthyPushTargets(setOf(HOST_A))
            fixture.seedConversationOnHostB(
                cachedIndices = 708 until 759,
                summaryStepCount = 759,
                summaryStatus = CortexStepStatus.DONE,
            )

            fixture.coordinator.startLiveChatStream(
                cascadeId = CASCADE_ID,
                isCloud = false,
                instanceUuidOverride = HOST_B,
            )
            advanceTimeBy(2 * AntigravityCoreCoordinator.CLOUD_RELAY_IDLE_TAIL_PROBE_INTERVAL_MS)
            runCurrent()

            val covered = fixture.coveredExtent()
            val stepReqs = fixture.snapshotStepRequests()
            val streamOpens = fixture.snapshotStreamOpens()
            assertEquals(763, covered, "Idle peer chat must converge to 763 without a summary push")
            assertEquals(0, streamOpens.size, "Idle large relay chat must not open StreamAgentStateUpdates")
            assertTrue(stepReqs.isNotEmpty(), "Expected bounded GetCascadeTrajectorySteps fetch")
            assertTrue(stepReqs.all { it.hostUuid == HOST_B }, "All tail fetches must target peer host B: $stepReqs")
            assertTrue(
                stepReqs.all { it.startIndex >= 750 },
                "Tail fetch must start near the cached tail, never at 0: $stepReqs",
            )
        }
    }

    @Test
    fun healthyPushUsesGuardInterval() = runTest {
        val fixture = Fixture(this, serverStepCount = 763)
        fixture.use {
            fixture.setHealthyPushTargets(setOf(HOST_A, HOST_B))
            fixture.seedConversationOnHostB(
                cachedIndices = 708 until 759,
                summaryStepCount = 759,
                summaryStatus = CortexStepStatus.DONE,
            )

            fixture.coordinator.startLiveChatStream(
                cascadeId = CASCADE_ID,
                isCloud = false,
                instanceUuidOverride = HOST_B,
            )

            val beforeGuardMs = AntigravityCoreCoordinator.CLOUD_RELAY_IDLE_TAIL_GUARD_INTERVAL_MS - 1_500L
            advanceTimeBy(beforeGuardMs)
            runCurrent()
            assertTrue(
                fixture.snapshotStepRequests().isEmpty(),
                "Healthy push must not issue any step RPC before guard interval elapses",
            )
            assertEquals(759, fixture.coveredExtent())

            advanceTimeBy(3_000L)
            runCurrent()
            assertEquals(763, fixture.coveredExtent(), "Conversation must converge once guard interval elapses")
            assertEquals(0, fixture.snapshotStreamOpens().size)
            val stepReqs = fixture.snapshotStepRequests()
            assertTrue(stepReqs.isNotEmpty())
            assertTrue(stepReqs.all { it.startIndex >= 750 }, "Guard probe must stay bounded near tail: $stepReqs")
        }
    }

    @Test
    fun unseenStepsAreClosedByDeltaNotByStream() = runTest {
        val fixture = Fixture(this, serverStepCount = 759)
        fixture.use {
            fixture.setHealthyPushTargets(setOf(HOST_A, HOST_B))
            fixture.seedConversationOnHostB(
                cachedIndices = 708 until 759,
                summaryStepCount = 759,
                summaryStatus = CortexStepStatus.DONE,
            )

            fixture.coordinator.startLiveChatStream(
                cascadeId = CASCADE_ID,
                isCloud = false,
                instanceUuidOverride = HOST_B,
            )
            advanceTimeBy(1_500L)
            runCurrent()
            assertTrue(fixture.snapshotStepRequests().isEmpty())

            // Server grows and summary advances to 763 while the chat stays idle.
            fixture.setServerStepCount(763)
            fixture.updateSummaryOnHostB(stepCount = 763, status = CortexStepStatus.DONE)

            advanceTimeBy(3_000L)
            runCurrent()
            assertEquals(763, fixture.coveredExtent(), "Unseen summary steps must be closed immediately by tail delta")
            assertEquals(0, fixture.snapshotStreamOpens().size, "Unseen steps on an idle chat must not open stream")
            val stepReqs = fixture.snapshotStepRequests()
            assertEquals(1, stepReqs.size, "Expected one bounded tail delta read: $stepReqs")
            assertTrue(stepReqs.first().startIndex >= 750, "Delta fetch must start near tail: $stepReqs")
        }
    }

    @Test
    fun runningChatStillStreams() = runTest {
        val fixture = Fixture(this, serverStepCount = 759)
        fixture.use {
            fixture.setHealthyPushTargets(setOf(HOST_A, HOST_B))
            fixture.seedConversationOnHostB(
                cachedIndices = 708 until 759,
                summaryStepCount = 759,
                summaryStatus = CortexStepStatus.IN_PROGRESS,
            )

            fixture.coordinator.startLiveChatStream(
                cascadeId = CASCADE_ID,
                isCloud = false,
                instanceUuidOverride = HOST_B,
            )
            advanceTimeBy(1_500L)
            runCurrent()

            val streamOpens = fixture.snapshotStreamOpens()
            assertTrue(streamOpens.isNotEmpty(), "Running conversation must open StreamAgentStateUpdates")
            assertEquals(HOST_B, streamOpens.first(), "Stream must target the conversation's own host B")
        }
    }

    @Test
    fun failedProbesBackOff() = runTest {
        val fixture = Fixture(
            this,
            serverStepCount = 763,
            stepErrorStatus = HttpStatusCode.GatewayTimeout,
        )
        fixture.use {
            fixture.setHealthyPushTargets(setOf(HOST_A))
            fixture.seedConversationOnHostB(
                cachedIndices = 708 until 759,
                summaryStepCount = 763,
                summaryStatus = CortexStepStatus.DONE,
            )

            fixture.coordinator.startLiveChatStream(
                cascadeId = CASCADE_ID,
                isCloud = false,
                instanceUuidOverride = HOST_B,
            )
            advanceTimeBy(60_000L)
            runCurrent()

            val attemptsIn60s = fixture.snapshotStepRequests()
            assertTrue(
                attemptsIn60s.size in 1..4,
                "Failing idle tail probes must back off (8s/16s/32s/60s) with at most 4 attempts in 60s, got ${attemptsIn60s.size}: $attemptsIn60s",
            )
            if (attemptsIn60s.size >= 4) {
                assertTrue(attemptsIn60s[1].atMs - attemptsIn60s[0].atMs >= 8_000L)
                assertTrue(attemptsIn60s[2].atMs - attemptsIn60s[1].atMs >= 16_000L)
                assertTrue(attemptsIn60s[3].atMs - attemptsIn60s[2].atMs >= 32_000L)
            }
            assertEquals(0, fixture.snapshotStreamOpens().size, "Failing tail probe must not fall back to StreamAgentStateUpdates")

            // Once the host recovers and backoff elapses, backoff resets and the tail converges.
            fixture.setStepErrorStatus(null)
            advanceTimeBy(65_000L)
            runCurrent()
            assertEquals(763, fixture.coveredExtent(), "Conversation must converge once tail RPC recovers")
        }
    }

    @Test
    fun primaryHealthIsNotBorrowed() = runTest {
        // Case 1: A healthy, B unhealthy -> conversation on B uses short probe interval.
        val fixtureAHealthyBDown = Fixture(this, serverStepCount = 763)
        fixtureAHealthyBDown.use {
            fixtureAHealthyBDown.setHealthyPushTargets(setOf(HOST_A))
            fixtureAHealthyBDown.seedConversationOnHostB(
                cachedIndices = 708 until 759,
                summaryStepCount = 759,
                summaryStatus = CortexStepStatus.DONE,
            )
            fixtureAHealthyBDown.coordinator.startLiveChatStream(
                cascadeId = CASCADE_ID,
                isCloud = false,
                instanceUuidOverride = HOST_B,
            )
            advanceTimeBy(2 * AntigravityCoreCoordinator.CLOUD_RELAY_IDLE_TAIL_PROBE_INTERVAL_MS)
            runCurrent()
            assertEquals(
                763,
                fixtureAHealthyBDown.coveredExtent(),
                "Host B must NOT borrow primary host A's healthy push status",
            )
            assertEquals(0, fixtureAHealthyBDown.snapshotStreamOpens().size)
        }

        // Case 2: A unhealthy, B healthy -> conversation on B uses guard interval.
        val fixtureADownBHealthy = Fixture(this, serverStepCount = 763)
        fixtureADownBHealthy.use {
            fixtureADownBHealthy.setHealthyPushTargets(setOf(HOST_B))
            fixtureADownBHealthy.seedConversationOnHostB(
                cachedIndices = 708 until 759,
                summaryStepCount = 759,
                summaryStatus = CortexStepStatus.DONE,
            )
            fixtureADownBHealthy.coordinator.startLiveChatStream(
                cascadeId = CASCADE_ID,
                isCloud = false,
                instanceUuidOverride = HOST_B,
            )
            advanceTimeBy(AntigravityCoreCoordinator.CLOUD_RELAY_IDLE_TAIL_GUARD_INTERVAL_MS - 1_500L)
            runCurrent()
            assertTrue(
                fixtureADownBHealthy.snapshotStepRequests().isEmpty(),
                "Healthy host B must use guard interval even when primary host A is unhealthy",
            )

            advanceTimeBy(3_000L)
            runCurrent()
            assertEquals(
                763,
                fixtureADownBHealthy.coveredExtent(),
                "Healthy host B must converge after guard interval elapses",
            )
            assertEquals(0, fixtureADownBHealthy.snapshotStreamOpens().size)
        }
    }

    @Test
    fun largeGapAndSparseCacheStayBoundedWithoutStream() = runTest {
        // Case 1: Large tail gap (>24 steps) stays strictly bounded to a 20-step tail slice.
        val largeGapFixture = Fixture(this, serverStepCount = 810)
        largeGapFixture.use {
            largeGapFixture.setHealthyPushTargets(setOf(HOST_A, HOST_B))
            largeGapFixture.seedConversationOnHostB(
                cachedIndices = 708 until 759,
                summaryStepCount = 810,
                summaryStatus = CortexStepStatus.DONE,
            )
            largeGapFixture.coordinator.startLiveChatStream(
                cascadeId = CASCADE_ID,
                isCloud = false,
                instanceUuidOverride = HOST_B,
            )
            advanceTimeBy(3_000L)
            runCurrent()

            assertEquals(810, largeGapFixture.coveredExtent())
            assertEquals(0, largeGapFixture.snapshotStreamOpens().size)
            val reqs = largeGapFixture.snapshotStepRequests()
            assertEquals(1, reqs.size, "Expected single bounded tail read for >24 gap: $reqs")
            assertEquals(790, reqs.first().startIndex, "Large gap must fetch bounded tail [790, 810), never from 0")
        }

        // Case 2: Sparse non-contiguous cache stays strictly bounded and heals its tail.
        val sparseFixture = Fixture(this, serverStepCount = 763)
        sparseFixture.use {
            sparseFixture.setHealthyPushTargets(setOf(HOST_A))
            sparseFixture.seedConversationOnHostB(
                cachedIndices = listOf(0, 1, 758),
                summaryStepCount = 759,
                summaryStatus = CortexStepStatus.DONE,
            )
            sparseFixture.coordinator.startLiveChatStream(
                cascadeId = CASCADE_ID,
                isCloud = false,
                instanceUuidOverride = HOST_B,
            )
            advanceTimeBy(2 * AntigravityCoreCoordinator.CLOUD_RELAY_IDLE_TAIL_PROBE_INTERVAL_MS)
            runCurrent()

            assertEquals(763, sparseFixture.coveredExtent())
            assertEquals(0, sparseFixture.snapshotStreamOpens().size)
            val reqs = sparseFixture.snapshotStepRequests()
            assertTrue(reqs.isNotEmpty())
            assertTrue(reqs.all { it.startIndex >= 739 }, "Sparse cache probe must fetch bounded tail, never 0: $reqs")
        }
    }

    @Test
    fun unauthorizedTailCheckEndsLiveLoop() = runTest {
        val fixture = Fixture(
            this,
            serverStepCount = 763,
            stepErrorStatus = HttpStatusCode.Unauthorized,
        )
        fixture.use {
            fixture.setHealthyPushTargets(setOf(HOST_A))
            fixture.seedConversationOnHostB(
                cachedIndices = 708 until 759,
                summaryStepCount = 759,
                summaryStatus = CortexStepStatus.DONE,
            )
            fixture.coordinator.startLiveChatStream(
                cascadeId = CASCADE_ID,
                isCloud = false,
                instanceUuidOverride = HOST_B,
            )
            advanceTimeBy(2 * AntigravityCoreCoordinator.CLOUD_RELAY_IDLE_TAIL_PROBE_INTERVAL_MS)
            runCurrent()

            val attemptsAfterAuthFail = fixture.snapshotStepRequests().size
            assertEquals(1, attemptsAfterAuthFail, "Expected single probe before Unauthorized breaks loop")
            assertNull(
                fixture.coordinator.activeLiveChatStreamCascadeId,
                "Unauthorized tail check must terminate the live chat loop instead of retrying",
            )

            advanceTimeBy(60_000L)
            runCurrent()
            assertEquals(
                attemptsAfterAuthFail,
                fixture.snapshotStepRequests().size,
                "Terminated loop must not keep probing after Unauthorized",
            )
        }
    }

    @Test
    fun idleProbeSurfacingRunningTailTransitionsToStream() = runTest {
        val fixture = Fixture(
            this,
            serverStepCount = 761,
            trailingStepRunning = true,
        )
        fixture.use {
            fixture.setHealthyPushTargets(setOf(HOST_A))
            fixture.seedConversationOnHostB(
                cachedIndices = 708 until 759,
                summaryStepCount = 759,
                summaryStatus = CortexStepStatus.DONE,
            )

            fixture.coordinator.startLiveChatStream(
                cascadeId = CASCADE_ID,
                isCloud = false,
                instanceUuidOverride = HOST_B,
            )
            advanceTimeBy(2 * AntigravityCoreCoordinator.CLOUD_RELAY_IDLE_TAIL_PROBE_INTERVAL_MS)
            runCurrent()

            assertEquals(761, fixture.coveredExtent(), "Tail probe must apply the newly discovered running step")
            val streamOpens = fixture.snapshotStreamOpens()
            assertTrue(
                streamOpens.isNotEmpty() && streamOpens.first() == HOST_B,
                "Once tail probe surfaces a running step, the next iteration must open StreamAgentStateUpdates on host B",
            )
        }
    }

    @Test
    fun watchdogPathEmitsServerConfirmedStepsOnly() = runTest {
        val fixture = Fixture(this, serverStepCount = 763)
        fixture.use {
            fixture.setHealthyPushTargets(setOf(HOST_A, HOST_B))
            fixture.seedConversationOnHostB(
                cachedIndices = 708 until 759,
                summaryStepCount = 759,
                summaryStatus = CortexStepStatus.IN_PROGRESS,
                lastCachedRunning = true,
            )
            fixture.attachOptimisticLocalTailBubble(stepIndex = 759, message = "Pending local message")
            fixture.coordinator.liveStreamActiveStallPollMsOverride = 0L
            fixture.coordinator.liveStreamIdleCatchUpPollMsOverride = 0L
            fixture.coordinator.liveStreamInitialFrameTimeoutMsOverride = 600_000L

            val emittedUpdates = mutableListOf<AgentStateLiveUpdate>()
            val collectorJob = backgroundScope.launch(fixture.dispatcher, start = CoroutineStart.UNDISPATCHED) {
                fixture.coordinator.liveChatUpdates.collect { emittedUpdates.add(it) }
            }
            try {
                fixture.clearRecordedSaves()
                fixture.coordinator.startLiveChatStream(
                    cascadeId = CASCADE_ID,
                    isCloud = false,
                    instanceUuidOverride = HOST_B,
                )
                advanceTimeBy(100L)
                runCurrent()

                // Verify the optimistic local step is still retained in stepsByCascadeId while
                // watchdog emission and persistence strictly contain server-confirmed steps only.
                val visibleSteps = fixture.coordinator.chatState.value.stepsByCascadeId[CASCADE_ID].orEmpty()
                assertTrue(
                    visibleSteps.any { it.isOptimisticLocal },
                    "Test precondition: optimistic local step must be present at the tail in stepsByCascadeId",
                )
                val watchdogEmit = emittedUpdates.firstOrNull { it.isSnapshotComplete }
                assertTrue(watchdogEmit != null, "Expected stream watchdog catch-up emission")
                assertEquals((708 until 763).toList(), watchdogEmit.steps.map { it.stepIndex })
                assertTrue(
                    watchdogEmit.steps.none { it.isOptimisticLocal },
                    "Stream watchdog emission must never include optimistic local steps",
                )
                val firstSaved = fixture.snapshotRecordedSaves().firstOrNull()
                assertTrue(firstSaved != null, "Expected watchdog catch-up to persist steps snapshot")
                assertEquals((708 until 763).toList(), firstSaved.map { it.stepIndex })
                assertTrue(
                    firstSaved.none { it.isOptimisticLocal },
                    "Stream watchdog persistence must never write optimistic local steps",
                )
            } finally {
                collectorJob.cancel()
            }
        }
    }

    @Test
    fun tailWindowCatchUpEmitsMergedConfirmedSteps() = runTest {
        val fixture = Fixture(this, serverStepCount = 785)
        fixture.use {
            fixture.setHealthyPushTargets(setOf(HOST_A))
            // Sparse confirmed cache [0, 1, 2, 3, 765] forces the idle bounded TailWindow branch
            // which fetches only the 20-step window [765, 785) and merges it with confirmed [0..3].
            fixture.seedConversationOnHostB(
                cachedIndices = listOf(0, 1, 2, 3, 765),
                summaryStepCount = 785,
                summaryStatus = CortexStepStatus.DONE,
            )
            fixture.attachOptimisticLocalTailBubble(stepIndex = 766, message = "Failed local message")

            val emittedUpdates = mutableListOf<AgentStateLiveUpdate>()
            val collectorJob = backgroundScope.launch(fixture.dispatcher, start = CoroutineStart.UNDISPATCHED) {
                fixture.coordinator.liveChatUpdates.collect { emittedUpdates.add(it) }
            }
            try {
                fixture.clearRecordedSaves()
                fixture.coordinator.startLiveChatStream(
                    cascadeId = CASCADE_ID,
                    isCloud = false,
                    instanceUuidOverride = HOST_B,
                )
                advanceTimeBy(3_000L)
                runCurrent()

                assertEquals(0, fixture.snapshotStreamOpens().size, "Tail-window idle catch-up must not open stream")
                val visibleSteps = fixture.coordinator.chatState.value.stepsByCascadeId[CASCADE_ID].orEmpty()
                assertTrue(
                    visibleSteps.any { it.isOptimisticLocal },
                    "Test precondition: optimistic local step must still be present in stepsByCascadeId",
                )
                val emitted = emittedUpdates.firstOrNull { it.isSnapshotComplete }
                assertTrue(emitted != null, "Expected live update emission from tail-window catch-up")
                val expectedMergedIndices = listOf(0, 1, 2, 3) + (765 until 785).toList()
                assertEquals(
                    expectedMergedIndices,
                    emitted.steps.map { it.stepIndex },
                    "Tail-window catch-up must emit merged confirmedServerSteps, not just the 20-step window",
                )
                assertTrue(
                    emitted.steps.none { it.isOptimisticLocal },
                    "Tail-window emission must never include optimistic local steps",
                )
                val saved = fixture.snapshotRecordedSaves().firstOrNull()
                assertTrue(saved != null, "Expected tail-window catch-up to persist confirmed steps")
                assertTrue(
                    saved.none { it.isOptimisticLocal },
                    "Tail-window persistence must never include optimistic local steps",
                )
            } finally {
                collectorJob.cancel()
            }
        }
    }

    @Test
    fun unmergeableBoundedAnswerEscalatesOnce() = runTest {
        val fixture = Fixture(
            this,
            serverStepCount = 763,
            stepTextPrefix = "Diverged #",
            streamDeliversSnapshotAndCloses = true,
        )
        fixture.use {
            fixture.setHealthyPushTargets(setOf(HOST_A))
            fixture.seedConversationOnHostB(
                cachedIndices = 708 until 759,
                summaryStepCount = 759,
                summaryStatus = CortexStepStatus.DONE,
            )

            fixture.coordinator.startLiveChatStream(
                cascadeId = CASCADE_ID,
                isCloud = false,
                instanceUuidOverride = HOST_B,
            )
            // First idle probe hits anchor mismatch -> Unresolved -> escalates once to stream and converges.
            advanceTimeBy(2 * AntigravityCoreCoordinator.CLOUD_RELAY_IDLE_TAIL_PROBE_INTERVAL_MS)
            runCurrent()

            assertEquals(1, fixture.snapshotStreamOpens().size, "Unmergeable bounded answer must escalate once")
            assertEquals(HOST_B, fixture.snapshotStreamOpens().first())
            assertEquals(763, fixture.coveredExtent(), "Escalation must converge the diverged conversation to 763")
            val latestResponse = fixture.coordinator.chatState.value.stepsByCascadeId[CASCADE_ID]
                ?.lastOrNull()
                ?.plannerResponse
                ?.response
            assertEquals("Diverged #762", latestResponse)

            // Even if the server diverges again immediately, no second escalation may occur within
            // CLOUD_RELAY_IDLE_TAIL_BACKOFF_MAX_MS while bounded probes continue at normal idle pace.
            fixture.setStepTextPrefix("DivergedAgain #")
            val probesBeforeWindow = fixture.snapshotStepRequests().size
            advanceTimeBy(AntigravityCoreCoordinator.CLOUD_RELAY_IDLE_TAIL_BACKOFF_MAX_MS - 10_000L)
            runCurrent()

            assertEquals(
                1,
                fixture.snapshotStreamOpens().size,
                "Must not escalate a second time within CLOUD_RELAY_IDLE_TAIL_BACKOFF_MAX_MS",
            )
            assertTrue(
                fixture.snapshotStepRequests().size > probesBeforeWindow,
                "Between escalations the loop must keep probing at the normal idle pace",
            )
        }
    }

    @Test
    fun staleSummaryCountDoesNotCauseRepeatedStreams() = runTest {
        val fixture = Fixture(
            this,
            serverStepCount = 759,
            streamDeliversSnapshotAndCloses = true,
        )
        fixture.use {
            fixture.setHealthyPushTargets(setOf(HOST_A, HOST_B))
            // Summary claims 763 steps, but the server only ever has 759 steps.
            fixture.seedConversationOnHostB(
                cachedIndices = 708 until 759,
                summaryStepCount = 763,
                summaryStatus = CortexStepStatus.DONE,
            )

            fixture.coordinator.startLiveChatStream(
                cascadeId = CASCADE_ID,
                isCloud = false,
                instanceUuidOverride = HOST_B,
            )

            // Check #1 runs immediately at t=0 and merges nothing: must not escalate on first check.
            advanceTimeBy(3_000L)
            runCurrent()
            assertEquals(1, fixture.snapshotStepRequests().size)
            assertEquals(0, fixture.snapshotStreamOpens().size, "First empty/unchanged check must not escalate yet")

            // Check #2 runs after one probe interval and also merges nothing -> triggers 1 escalation.
            advanceTimeBy(AntigravityCoreCoordinator.CLOUD_RELAY_IDLE_TAIL_PROBE_INTERVAL_MS)
            runCurrent()
            assertEquals(1, fixture.snapshotStreamOpens().size, "Second consecutive no-progress check must escalate once")

            // Across the rest of the rate-limit window, no second escalation and no hot loop.
            val windowRemainderMs = AntigravityCoreCoordinator.CLOUD_RELAY_IDLE_TAIL_BACKOFF_MAX_MS - 6_000L
            advanceTimeBy(windowRemainderMs)
            runCurrent()
            assertEquals(
                1,
                fixture.snapshotStreamOpens().size,
                "Stale summary count must trigger at most one escalation per CLOUD_RELAY_IDLE_TAIL_BACKOFF_MAX_MS window",
            )
            val totalProbes = fixture.snapshotStepRequests().size
            assertTrue(
                totalProbes in 3..10,
                "Expected normal idle probe cadence without a hot loop, got $totalProbes probes",
            )
        }
    }

    @Test
    fun healthyDirectHostDoesNotRunIdleFallbackProbes() = runTest {
        val fixture = DirectHostFixture(
            testScope = this,
            serverStepCount = 763,
            summaryStreamHealthy = true,
        )
        fixture.use { directHostId ->
            assertTrue(
                fixture.coordinator.syncState.value.isStreamHealthy,
                "Direct host summary stream must report healthy after first frame",
            )
            assertTrue(
                fixture.coordinator.conversationSyncStore.hasHealthySummaryStreamForTarget(directHostId),
                "Per-host registry must report healthy for direct host $directHostId without test override",
            )
            fixture.seedConversation(
                directHostId = directHostId,
                cachedIndices = 708 until 759,
                summaryStepCount = 759,
                summaryStatus = CortexStepStatus.DONE,
            )

            fixture.coordinator.startLiveChatStream(
                cascadeId = CASCADE_ID,
                isCloud = false,
                instanceUuidOverride = directHostId,
            )
            // Advance 5 minutes of virtual time: healthy direct-host push must keep the idle
            // fallback loop quiescent with zero bounded tail reads.
            advanceTimeBy(300_000L)
            runCurrent()

            assertTrue(
                fixture.snapshotStepRequests().isEmpty(),
                "Healthy direct host must not send idle fallback tail reads: ${fixture.snapshotStepRequests()}",
            )
            assertTrue(
                fixture.coordinator.conversationSyncStore.hasHealthySummaryStreamForTarget(directHostId),
                "Direct host summary stream must remain healthy across idle window",
            )
        }
    }

    @Test
    fun directHostIdleBannerSuppressionUnchanged() = runTest {
        // Note: `suppressTransientTimeoutBanner` passed from `syncStepsInternal` into
        // `CascadeChatDomainStore.syncSteps` is currently unused inside `CascadeChatDomainStore`
        // (passive timeout suppression depends only on `hasServerSteps && isTransientTimeout`),
        // so there is no stream-health-keyed banner rule on this path. Pin both the unhealthy
        // direct-host idle fallback probe cadence (15 s) and unchanged timeout banner suppression.
        val fixture = DirectHostFixture(
            testScope = this,
            serverStepCount = 763,
            summaryStreamHealthy = false,
        )
        fixture.use { directHostId ->
            assertTrue(
                !fixture.coordinator.conversationSyncStore.hasHealthySummaryStreamForTarget(directHostId),
                "Unhealthy direct host must report unhealthy per-host summary stream without test override",
            )
            fixture.seedConversation(
                directHostId = directHostId,
                cachedIndices = 708 until 759,
                summaryStepCount = 759,
                summaryStatus = CortexStepStatus.DONE,
            )

            fixture.coordinator.startLiveChatStream(
                cascadeId = CASCADE_ID,
                isCloud = false,
                instanceUuidOverride = directHostId,
            )

            // Before the 15 s idle fallback poll interval elapses, no tail probe runs.
            advanceTimeBy(14_000L)
            runCurrent()
            assertTrue(
                fixture.snapshotStepRequests().isEmpty(),
                "Unhealthy direct host must wait for the 15 s idle fallback pace before probing",
            )

            // Once the 15 s idle fallback interval elapses, bounded tail probe runs and converges.
            advanceTimeBy(3_000L)
            runCurrent()
            val reqs = fixture.snapshotStepRequests()
            assertTrue(reqs.isNotEmpty(), "Unhealthy direct host idle chat must run bounded fallback probe")
            assertTrue(
                reqs.all { it.startIndex >= 750 },
                "Direct host idle fallback probe must stay bounded near tail, never 0: $reqs",
            )
            assertEquals(763, fixture.coveredExtent(), "Unhealthy direct host idle chat must converge to 763")

            // Passive transient timeout on a cached direct-host chat still suppresses stepLoadErrorText.
            fixture.coordinator.stopLiveChatStream()
            fixture.setStepErrorStatus(HttpStatusCode.GatewayTimeout)
            runCatching {
                fixture.coordinator.syncSteps(
                    cascadeId = CASCADE_ID,
                    knownStepCount = 764,
                    isCloud = false,
                    instanceUuidOverride = directHostId,
                )
            }
            assertNull(
                fixture.coordinator.chatState.value.stepLoadErrorText,
                "Transient timeout on a cached direct-host chat must remain banner-suppressed",
            )
        }
    }

    private class DirectHostFixture(
        private val testScope: TestScope,
        serverStepCount: Int,
        private val summaryStreamHealthy: Boolean,
    ) {
        private val lock = Mutex()
        private var currentServerStepCount = serverStepCount
        private var currentStepErrorStatus: HttpStatusCode? = null
        private val stepRequests = mutableListOf<RecordedStepRequest>()
        private val openSummaryChannels = mutableListOf<ByteChannel>()
        private val dispatcher = StandardTestDispatcher(testScope.testScheduler)

        private val engine = MockEngine(
            MockEngineConfig().apply {
                this.dispatcher = this@DirectHostFixture.dispatcher
                addHandler { request ->
                    val path = request.url.encodedPath
                    val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                    when {
                        path.endsWith("/StreamAgentStateUpdates") ->
                            respond("", HttpStatusCode.NotImplemented)
                        path.endsWith("/JetboxSubscribeToSummaries") -> {
                            if (summaryStreamHealthy) {
                                val ch = ByteChannel(autoFlush = true)
                                ch.writeFully(ConnectEnvelope.encode("{}".encodeToByteArray()))
                                lock.withLock { openSummaryChannels.add(ch) }
                                respond(
                                    content = ch,
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/connect+json"),
                                )
                            } else {
                                respond("unavailable", HttpStatusCode.ServiceUnavailable)
                            }
                        }
                        path.endsWith("/GetWorkspaceInfos") ->
                            respond(
                                """{"workspaceInfos":[{"workspaceUri":"$WORKSPACE_URI"}]}""",
                                HttpStatusCode.OK,
                                headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        path.endsWith("/GetAllCascadeTrajectories") ->
                            respond(
                                """{"trajectorySummaries":{}}""",
                                HttpStatusCode.OK,
                                headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        path.endsWith("/GetCascadeTrajectorySteps") -> {
                            val offset = decodeProtoStepOffset(bytes)
                            val (errStatus, count) = lock.withLock {
                                stepRequests.add(
                                    RecordedStepRequest(
                                        hostUuid = "direct",
                                        startIndex = offset,
                                        atMs = testScope.testScheduler.currentTime,
                                    ),
                                )
                                currentStepErrorStatus to currentServerStepCount
                            }
                            if (errStatus != null) {
                                respond("error", errStatus)
                            } else {
                                val stepsBytes = if (offset < count) {
                                    buildBinaryChatSteps(indices = offset until count)
                                } else {
                                    ByteArray(0)
                                }
                                respond(
                                    content = stepsBytes,
                                    status = HttpStatusCode.OK,
                                    headers = headersOf(HttpHeaders.ContentType, "application/proto"),
                                )
                            }
                        }
                        else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    }
                }
            },
        )

        val coordinator = AntigravityCoreCoordinator(
            secretStore = InMemorySecretStore(),
            networkMonitor = NoopNetworkReachabilityMonitor(),
            powerStateProvider = StaticPowerStateProvider(),
            preferencesStore = InMemoryPreferencesStore(),
            projectionStorage = InMemoryProjectionStorage(),
            scope = CoroutineScope(SupervisorJob() + dispatcher + CoroutineExceptionHandler { _, _ -> }),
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
                    client.readRequestCoordinator.shutdownNow()
                    client.monotonicClockMs = { testScope.testScheduler.currentTime }
                }
            },
        ).also { coord ->
            coord.deadlineClockMs = { testScope.testScheduler.currentTime }
            coord.conversationSyncStore.clockMsProvider = { testScope.testScheduler.currentTime }
        }

        suspend fun use(block: suspend (directHostId: String) -> Unit) {
            try {
                coordinator.connectDirectLan(
                    endpointUrlString = "https://127.0.0.1:42100",
                    csrfToken = "csrf-direct-test",
                    hostName = "direct-mac",
                    startSummaryStream = true,
                )
                testScope.advanceTimeBy(200L)
                testScope.runCurrent()
                val directHostId = coordinator.connectionState.value.activeHost?.instanceId
                    ?: error("Expected active direct host after connectDirectLan")
                block(directHostId)
            } finally {
                coordinator.stopLiveChatStream()
                coordinator.conversationSyncStore.stopSummarySubscriptionStream()
                lock.withLock { openSummaryChannels.forEach { it.cancel(null) } }
                coordinator.close()
            }
        }

        fun seedConversation(
            directHostId: String,
            cachedIndices: Iterable<Int>,
            summaryStepCount: Int,
            summaryStatus: CortexStepStatus,
        ) {
            coordinator.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = CASCADE_ID,
                    title = "Settled Direct Conversation",
                    projectSlug = "demo",
                    workspaceUri = WORKSPACE_URI,
                    status = summaryStatus,
                    stepCount = summaryStepCount,
                    updatedAtEpochMs = 1_750_000_000_000L,
                    hasResolvedTitle = true,
                    originInstanceUuid = directHostId,
                    originHostName = "direct-mac",
                ),
            )
            val steps = cachedIndices.map { idx ->
                CascadeStep(
                    cascadeId = CASCADE_ID,
                    stepIndex = idx,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = PlannerResponsePayload(response = "Step #$idx"),
                )
            }
            coordinator.chatStore.seedCachedSteps(CASCADE_ID, steps)
            coordinator.chatStore.setActiveCascade(CASCADE_ID)
        }

        suspend fun setStepErrorStatus(status: HttpStatusCode?) {
            lock.withLock { currentStepErrorStatus = status }
        }

        suspend fun snapshotStepRequests(): List<RecordedStepRequest> =
            lock.withLock { stepRequests.toList() }

        fun coveredExtent(): Int = CascadeStep.coveredStepExtent(
            coordinator.chatState.value.stepsByCascadeId[CASCADE_ID].orEmpty(),
        )
    }

    private data class RecordedStepRequest(
        val hostUuid: String,
        val startIndex: Int,
        val atMs: Long,
    )

    private class RecordingProjectionStorage(
        private val delegate: InMemoryProjectionStorage = InMemoryProjectionStorage(),
    ) : ProjectionStoragePort by delegate {
        private val lock = Mutex()
        private val savedStepSnapshots = mutableListOf<List<CascadeStep>>()

        override suspend fun saveSteps(cascadeId: String, steps: List<CascadeStep>) {
            lock.withLock { savedStepSnapshots.add(steps.toList()) }
            delegate.saveSteps(cascadeId, steps)
        }

        suspend fun clearRecordedSaves() {
            lock.withLock { savedStepSnapshots.clear() }
        }

        suspend fun snapshotRecordedSaves(): List<List<CascadeStep>> =
            lock.withLock { savedStepSnapshots.toList() }
    }

    private class Fixture(
        private val testScope: TestScope,
        serverStepCount: Int,
        stepErrorStatus: HttpStatusCode? = null,
        private val trailingStepRunning: Boolean = false,
        stepTextPrefix: String = "Step #",
        private val streamDeliversSnapshotAndCloses: Boolean = false,
    ) {
        private val json = Json { ignoreUnknownKeys = true }
        private val jspb = headersOf(HttpHeaders.ContentType, "application/json+protobuf")
        private val lock = Mutex()
        private var currentServerStepCount = serverStepCount
        private var currentStepErrorStatus = stepErrorStatus
        private var currentStepTextPrefix = stepTextPrefix
        private val stepRequests = mutableListOf<RecordedStepRequest>()
        private val streamOpens = mutableListOf<String>()
        val dispatcher = StandardTestDispatcher(testScope.testScheduler)
        val projectionStorage = RecordingProjectionStorage()

        private val engine = MockEngine(
            MockEngineConfig().apply {
                this.dispatcher = this@Fixture.dispatcher
                addHandler { request ->
                    val path = request.url.encodedPath
                    val bytes = (request.body as? ByteArrayContent)?.bytes() ?: ByteArray(0)
                    when {
                        path.endsWith("/ListInstances") -> respond(INSTANCES, HttpStatusCode.OK, jspb)
                        path.endsWith("/StreamProxyCommand") -> {
                            val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                            val targetHost = (arr[0] as JsonPrimitive).content
                            val method = (arr[1] as JsonPrimitive).content
                            if (method.contains("StreamAgentStateUpdates")) {
                                val (count, prefix) = lock.withLock {
                                    streamOpens.add(targetHost)
                                    currentServerStepCount to currentStepTextPrefix
                                }
                                if (streamDeliversSnapshotAndCloses) {
                                    val startIdx = maxOf(0, minOf(708, count))
                                    val indicesJson = (startIdx until count).joinToString(",")
                                    val stepsJson = (startIdx until count).joinToString(",") { idx ->
                                        """{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"$prefix$idx"}}"""
                                    }
                                    val frameJson =
                                        """{"cascadeId":"$CASCADE_ID","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[$indicesJson],"steps":[$stepsJson],"totalLength":$count}},"status":"CASCADE_RUN_STATUS_IDLE"}"""
                                    val connectFrame = ConnectEnvelope.encode(frameJson.encodeToByteArray())
                                    val streamResp =
                                        """[["${ByteString.of(*connectFrame).base64()}",[["content-type","application/connect+json"]]]]"""
                                    respond(streamResp, HttpStatusCode.OK, jspb)
                                } else {
                                    awaitCancellation()
                                }
                            } else {
                                respond("[]", HttpStatusCode.OK, jspb)
                            }
                        }
                        path.endsWith("/ProxyCommand") -> {
                            val arr = json.parseToJsonElement(bytes.decodeToString()) as JsonArray
                            val targetHost = (arr[0] as JsonPrimitive).content
                            val method = (arr[1] as JsonPrimitive).content.substringAfterLast('/')
                            when (method) {
                                "GetWorkspaceInfos" -> {
                                    val b64 = """{"workspaceInfos":[{"workspaceUri":"$WORKSPACE_URI"}]}"""
                                        .encodeToByteArray()
                                        .encodeBase64()
                                    respond("""["$b64",[]]""", HttpStatusCode.OK, jspb)
                                }
                                "GetAllCascadeTrajectories" -> {
                                    val b64 = """{"trajectorySummaries":{}}""".encodeToByteArray().encodeBase64()
                                    respond("""["$b64",[]]""", HttpStatusCode.OK, jspb)
                                }
                                "GetCascadeTrajectorySteps" -> {
                                    val payloadB64 = (arr[2] as JsonPrimitive).content
                                    val inner = CloudRelayJspbCodec.decodeBase64Flexible(payloadB64) ?: ByteArray(0)
                                    val offset = decodeProtoStepOffset(inner)
                                    val (errStatus, count, prefix) = lock.withLock {
                                        stepRequests.add(
                                            RecordedStepRequest(
                                                hostUuid = targetHost,
                                                startIndex = offset,
                                                atMs = testScope.testScheduler.currentTime,
                                            ),
                                        )
                                        Triple(currentStepErrorStatus, currentServerStepCount, currentStepTextPrefix)
                                    }
                                    if (errStatus != null) {
                                        respond("error", errStatus)
                                    } else {
                                        val stepsBytes = if (offset < count) {
                                            buildBinaryChatSteps(
                                                indices = offset until count,
                                                lastRunning = trailingStepRunning,
                                                textPrefix = prefix,
                                            )
                                        } else {
                                            ByteArray(0)
                                        }
                                        val b64 = stepsBytes.toByteString().base64()
                                        respond(
                                            """["$b64",[["content-type","application/proto"]]]""",
                                            HttpStatusCode.OK,
                                            jspb,
                                        )
                                    }
                                }
                                else -> {
                                    val b64 = "{}".encodeToByteArray().encodeBase64()
                                    respond("""["$b64",[]]""", HttpStatusCode.OK, jspb)
                                }
                            }
                        }
                        else -> respond("", HttpStatusCode.NotFound)
                    }
                }
            },
        )

        val coordinator = AntigravityCoreCoordinator(
            secretStore = InMemorySecretStore(),
            networkMonitor = NoopNetworkReachabilityMonitor(),
            powerStateProvider = StaticPowerStateProvider(),
            preferencesStore = InMemoryPreferencesStore(),
            projectionStorage = projectionStorage,
            scope = CoroutineScope(SupervisorJob() + dispatcher + CoroutineExceptionHandler { _, _ -> }),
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
                    client.readRequestCoordinator.shutdownNow()
                    client.monotonicClockMs = { testScope.testScheduler.currentTime }
                }
            },
        ).also { coord ->
            coord.deadlineClockMs = { testScope.testScheduler.currentTime }
        }

        suspend fun use(block: suspend () -> Unit) {
            try {
                coordinator.connectCloudRelay(
                    relayUrlString = "https://antigravity.google.com/r/$HOST_A",
                    sessionCookie = "SAPISID=test_sap; __Secure-1PAPISID=test_sap",
                    authUser = "0",
                    resolvedInstanceUuid = HOST_A,
                    relayApiKey = "AI" + "zaSyIDLETAILCONVERGE000000000000000",
                    startSummaryStream = false,
                )
                block()
            } finally {
                coordinator.conversationSyncStore.healthySummaryStreamTargetsOverrideForTesting = null
                coordinator.close()
            }
        }

        fun setHealthyPushTargets(targets: Set<String>) {
            coordinator.conversationSyncStore.healthySummaryStreamTargetsOverrideForTesting = targets
        }

        suspend fun setServerStepCount(count: Int) {
            lock.withLock { currentServerStepCount = count }
        }

        suspend fun setStepErrorStatus(status: HttpStatusCode?) {
            lock.withLock { currentStepErrorStatus = status }
        }

        suspend fun setStepTextPrefix(prefix: String) {
            lock.withLock { currentStepTextPrefix = prefix }
        }

        suspend fun clearRecordedSaves() = projectionStorage.clearRecordedSaves()

        suspend fun snapshotRecordedSaves(): List<List<CascadeStep>> = projectionStorage.snapshotRecordedSaves()

        suspend fun snapshotStepRequests(): List<RecordedStepRequest> =
            lock.withLock { stepRequests.toList() }

        suspend fun snapshotStreamOpens(): List<String> =
            lock.withLock { streamOpens.toList() }

        suspend fun attachOptimisticLocalTailBubble(stepIndex: Int, message: String) {
            val confirmedBefore = coordinator.chatStore.confirmedServerSteps(CASCADE_ID)
            projectionStorage.saveFailedSend(
                FailedSendRequest(
                    cascadeId = CASCADE_ID,
                    stepIndex = stepIndex,
                    message = message,
                    workspaceUri = WORKSPACE_URI,
                    instanceUuidOverride = HOST_B,
                    clientMessageId = "local-opt-$stepIndex",
                ),
            )
            coordinator.hydratePersistedDeliveryState()
            // Keep persisted disk snapshot free of the optimistic bubble so persistence tests
            // cleanly observe whether the catch-up helper writes optimistic steps to disk.
            projectionStorage.saveSteps(CASCADE_ID, confirmedBefore)
        }

        fun seedConversationOnHostB(
            cachedIndices: Iterable<Int>,
            summaryStepCount: Int,
            summaryStatus: CortexStepStatus,
            lastCachedRunning: Boolean = false,
        ) {
            updateSummaryOnHostB(stepCount = summaryStepCount, status = summaryStatus)
            val indexList = cachedIndices.toList()
            val lastIdx = indexList.lastOrNull()
            val steps = indexList.map { idx ->
                CascadeStep(
                    cascadeId = CASCADE_ID,
                    stepIndex = idx,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = if (lastCachedRunning && idx == lastIdx) {
                        CortexStepStatus.IN_PROGRESS
                    } else {
                        CortexStepStatus.DONE
                    },
                    plannerResponse = PlannerResponsePayload(response = "Step #$idx"),
                )
            }
            coordinator.chatStore.seedCachedSteps(CASCADE_ID, steps)
            coordinator.chatStore.setActiveCascade(CASCADE_ID)
        }

        fun updateSummaryOnHostB(stepCount: Int, status: CortexStepStatus) {
            coordinator.conversationSyncStore.upsertSummary(
                CascadeSummary(
                    cascadeId = CASCADE_ID,
                    title = "Settled Peer Conversation",
                    projectSlug = "demo",
                    workspaceUri = WORKSPACE_URI,
                    status = status,
                    stepCount = stepCount,
                    updatedAtEpochMs = 1_750_000_000_000L,
                    hasResolvedTitle = true,
                    originInstanceUuid = HOST_B,
                    originHostName = "peer-mac-b",
                ),
            )
        }

        fun coveredExtent(): Int = CascadeStep.coveredStepExtent(
            coordinator.chatState.value.stepsByCascadeId[CASCADE_ID].orEmpty(),
        )
    }

    private companion object {
        const val HOST_A = "inst-primary-host-a"
        const val HOST_B = "inst-peer-host-b"
        const val CASCADE_ID = "cas-peer-settled-759"
        const val WORKSPACE_URI = "file:///Users/dev/demo"
        const val INSTANCES =
            """[[["$HOST_A",["primary-mac-a","2.42.0",true],1,[1740000000,0]],["$HOST_B",["peer-mac-b","2.42.0",true],1,[1740000000,0]]],5]"""

        fun encodeVarint(value: Int): ByteArray {
            var v = value
            val out = mutableListOf<Byte>()
            while (v > 0x7F) {
                out.add(((v and 0x7F) or 0x80).toByte())
                v = v ushr 7
            }
            out.add((v and 0x7F).toByte())
            return out.toByteArray()
        }

        fun encodeTagLen(tag: Int, payload: ByteArray): ByteArray =
            encodeVarint(tag) + encodeVarint(payload.size) + payload

        fun decodeProtoStepOffset(req: ByteArray): Int {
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

        fun buildBinaryChatSteps(
            indices: IntRange,
            lastRunning: Boolean = false,
            textPrefix: String = "Step #",
        ): ByteArray {
            val out = mutableListOf<Byte>()
            val lastIdx = indices.last
            for (idx in indices) {
                val text = "$textPrefix$idx".encodeToByteArray()
                val statusByte: Byte = if (lastRunning && idx == lastIdx) 0x02 else 0x03
                // field 1 = 15 (PLANNER_RESPONSE), field 4 = 3 (DONE) or 2 (IN_PROGRESS),
                // field 20 (tag 162) = plannerResponse { field 1 (tag 0x0A) = response }
                val inner = byteArrayOf(0x08, 0x0F, 0x20, statusByte) +
                    encodeTagLen(162, encodeTagLen(0x0A, text))
                for (b in encodeTagLen(0x0A, inner)) out.add(b)
            }
            return out.toByteArray()
        }
    }
}
