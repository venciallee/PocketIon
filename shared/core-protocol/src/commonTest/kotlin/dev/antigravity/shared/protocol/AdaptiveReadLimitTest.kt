package dev.antigravity.shared.protocol

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AdaptiveReadLimitTest {

    @Test
    fun aNetworkThatIsAlwaysSlowIsNotMistakenForAJam() {
        val limit = AdaptiveReadLimit().answered(times = 20, serviceMs = 3_000L)

        assertEquals(4, limit.sharedPlaces)
    }

    @Test
    fun answersMuchSlowerThanUsualTakePlacesAwayButNeverTheLastOne() {
        val healthy = AdaptiveReadLimit().answered(times = 20, serviceMs = 500L)

        val first = healthy.after(answer(3_000L), competingReads = 4, nowMs = 100_000L)
        val jammed = (1..6).fold(first) { limit, i ->
            limit.after(answer(3_000L), competingReads = 4, nowMs = 100_000L + i * 5_000L)
        }

        assertEquals(2, first.sharedPlaces)
        assertEquals(1, jammed.sharedPlaces, "A read must always be able to go out")
        assertEquals(0, jammed.backgroundPlaces, "Preloading gives way first")
    }

    @Test
    fun oneJamReportedByManyReadsCountsOnce() {
        val healthy = AdaptiveReadLimit().answered(times = 20, serviceMs = 500L)

        val afterBurst = (0..3).fold(healthy) { limit, i ->
            limit.after(ReadOutcome.Failed, competingReads = 4, nowMs = 100_000L + i * 100L)
        }

        assertEquals(2, afterBurst.sharedPlaces)
    }

    @Test
    fun theLastWorkingLevelReturnsWithinAFewAnswers() {
        val jammed = AdaptiveReadLimit().answered(times = 20, serviceMs = 500L)
            .after(ReadOutcome.Failed, competingReads = 4, nowMs = 100_000L)
            .after(ReadOutcome.Failed, competingReads = 4, nowMs = 105_000L)

        assertEquals(1, jammed.sharedPlaces)
        assertEquals(4, jammed.answered(times = 3, serviceMs = 500L).sharedPlaces)
    }

    @Test
    fun aFailureWithNothingElseRunningIsNotAJam() {
        val limit = AdaptiveReadLimit().after(ReadOutcome.Failed, competingReads = 1, nowMs = 1_000L)

        assertEquals(AdaptiveReadLimit(), limit)
    }

    @Test
    fun aLongListDownloadSaysNothingAboutTheNetwork() {
        val healthy = AdaptiveReadLimit().answered(times = 20, serviceMs = 500L)
        val list = ReadOutcome.Answered("GetAllCascadeTrajectories", serviceMs = 40_000L, responseBytes = 900_000L)

        assertEquals(4, healthy.after(list, competingReads = 4, nowMs = 100_000L).sharedPlaces)
    }

    @Test
    fun openingAChatNeverWaitsBehindAnOlderPageStillLoading() = runTest {
        val scheduler = UnifiedTaskNetworkScheduler()
        val started = mutableListOf<String>()
        val release = CompletableDeferred<Unit>()
        repeat(3) { start(scheduler, folder("folder-$it"), started, release) }
        start(scheduler, page("older-page"), started, release)

        start(scheduler, openChat("open-chat"), started, release)

        assertEquals(listOf("folder-0", "folder-1", "older-page", "open-chat"), started)
        release.complete(Unit)
    }

    @Test
    fun preloadingWaitsUntilTheListHasArrived() = runTest {
        val scheduler = UnifiedTaskNetworkScheduler()
        val started = mutableListOf<String>()
        val listDone = CompletableDeferred<Unit>()
        start(scheduler, task(SchedulerTaskIntent.ESSENTIAL_SUMMARY_SYNC, "GetAllCascadeTrajectories"), started, listDone)
        start(scheduler, task(SchedulerTaskIntent.RUNNING_INCREMENTAL_PRELOAD, "preload"), started, listDone)

        assertEquals(listOf("GetAllCascadeTrajectories"), started)
        listDone.complete(Unit)
        runCurrent()

        assertTrue("preload" in started)
    }

    @Test
    fun waitingInOurOwnLineIsNotReportedAsABadNetwork() = runTest {
        var nowMs = 10_000L
        val scheduler = UnifiedTaskNetworkScheduler(clockMs = { nowMs })
        val release = CompletableDeferred<Unit>()
        repeat(4) { start(scheduler, folder("folder-$it"), mutableListOf(), release) }
        nowMs += 5_000L

        val decision = scheduler.updateHostCongestionSignals(HOST, CongestionSignals(controlRttMs = 200L), nowMs)

        assertEquals(CongestionLevel.NONE, decision.congestionLevel)
        release.complete(Unit)
    }

    @Test
    fun changingNetworksForgetsTheOldMeasurements() = runTest {
        val scheduler = UnifiedTaskNetworkScheduler()
        scheduler.updateHostCongestionSignals(HOST, CongestionSignals(controlRttMs = 3_000L, isTunnelDegraded = true))
        assertTrue(scheduler.hostCongestionDecision(HOST).speculativePreloadPaused)

        scheduler.resetNetworkMeasurements()

        assertEquals(false, scheduler.hostCongestionDecision(HOST).speculativePreloadPaused)
    }

    private fun answer(serviceMs: Long) = ReadOutcome.Answered("ReadDir", serviceMs, responseBytes = 4_000L)

    private fun AdaptiveReadLimit.answered(times: Int, serviceMs: Long): AdaptiveReadLimit =
        (1..times).fold(this) { limit, i -> limit.after(answer(serviceMs), competingReads = 1, nowMs = i * 1_000L) }

    private fun TestScope.start(
        scheduler: UnifiedTaskNetworkScheduler,
        task: ScheduledTaskDescriptor,
        started: MutableList<String>,
        release: CompletableDeferred<Unit>,
    ) {
        launch {
            scheduler.execute(task) {
                started += task.rpcMethod
                release.await()
            }
        }
        runCurrent()
    }

    private fun folder(name: String) = task(SchedulerTaskIntent.LIST_OR_PROJECT_METADATA, name)

    private fun page(name: String) = task(SchedulerTaskIntent.USER_PAGE_HISTORY, name)

    private fun openChat(name: String) = task(SchedulerTaskIntent.OPEN_CHAT_FIRST_SCREEN, name)

    private fun task(intent: SchedulerTaskIntent, method: String) =
        ScheduledTaskDescriptor(intent = intent, rpcMethod = method, hostKey = HOST)

    private companion object {
        const val HOST = "demo-mac"
    }
}
