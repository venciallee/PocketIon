package dev.antigravity.shared.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class TrackerConcurrencyTest {
    private fun race(action: (Int, Int) -> Unit) = runBlocking {
        val start = CompletableDeferred<Unit>()
        val ready = List(6) { CompletableDeferred<Unit>() }
        ready.forEachIndexed { worker, signal ->
            launch(Dispatchers.Default) {
                signal.complete(Unit)
                start.await()
                repeat(10_000) { action(worker, it) }
            }
        }
        ready.forEach { it.await() }
        start.complete(Unit)
    }

    @Test
    fun timeoutReadersRaceWithSlidingWindowUpdates() {
        val tracker = AdaptiveNetworkQualityTracker()
        repeat(20) { tracker.recordRequestOutcome(true) }
        race { worker, i ->
            if (worker == 0) tracker.recordRequestOutcome(i % 2 == 0)
            else assertTrue(tracker.currentTimeoutRate() in 0.0..1.0)
        }
        assertEquals(0.5, tracker.currentTimeoutRate())
    }

    @Test
    fun concurrentSamplesAreNeverLost() {
        val tracker = AdaptiveNetworkQualityTracker()
        race { _, _ -> tracker.recordControlRttSample(100, "host") }
        assertEquals(60_000, tracker.controlRttSampleCount())
        assertEquals(60_000, tracker.controlRttSampleCount("host"))
    }

    @Test
    fun resetAndEvictionRaceWithTelemetryAndBudgetReads() {
        val tracker = AdaptiveNetworkQualityTracker { 100L }
        race { worker, i ->
            val host = "host-${i % 48}"
            val session = "session-${i % 96}"
            with(tracker) {
                when (worker) {
                    0 -> {
                        recordControlRttSample(120, host)
                        recordRequestOutcome(true, host)
                        recordTunnelDegraded(targetId = host)
                        setTargetTemporarilyUnreachable(host, true)
                    }
                    1 -> {
                        recordPayloadBytesPerStep(4096, 2, session)
                        recordTtfbSample(50)
                        recordBulkTransferSample(1024, 10)
                        recordPreloadBytes(100, i * 1000L)
                    }
                    2 -> if (i % 97 == 0) reset() else recordRequestOutcome(false)
                    else -> {
                        val budget = classifyForTarget(host, true, false, false)
                        assertTrue(currentTimeoutRate(host) in 0.0..1.0)
                        assertTrue(currentTtfbEwmaMs() >= 0)
                        assertTrue(currentThroughputBytesPerSec() >= 0)
                        assertTrue(preloadBytesInLastMinute(i * 1000L) >= 0)
                        isTargetTemporarilyUnreachable(host)
                        effectiveStepWindow(20, budget, false, session)
                        canAffordPreload(5, budget, cascadeId = session)
                    }
                }
            }
        }
        tracker.reset()
        assertEquals(0, tracker.controlRttSampleCount())
        assertEquals(0.0, tracker.currentTimeoutRate())
        assertEquals(0L, tracker.preloadBytesInLastMinute())
        tracker.recordControlRttSample(150)
        assertEquals(150L, tracker.currentControlEwmaRttMs())
    }

    @Test
    fun offlineAndReconnectRaceWithTargetTelemetry() {
        val tracker = AdaptiveNetworkQualityTracker { 100L }
        val host = "sample-host"
        race { worker, i ->
            when (worker) {
                0 -> tracker.setTargetTemporarilyUnreachable(host, true)
                1 -> tracker.recordControlRttSample(100, host)
                2 -> tracker.recordRequestOutcome(i % 2 == 0, host)
                else -> {
                    assertTrue(tracker.currentTimeoutRate(host) in 0.0..1.0)
                    tracker.classifyForTarget(host, true, false, false)
                }
            }
        }
        tracker.setTargetTemporarilyUnreachable(host, true)
        assertEquals(
            NetworkQualityTier.TEMPORARILY_UNREACHABLE,
            tracker.classifyForTarget(host, true, false, false).tier,
        )
        repeat(20) { tracker.recordControlRttSample(100, host) }
        assertEquals(0.0, tracker.currentTimeoutRate(host))
        assertEquals(NetworkQualityTier.EXCELLENT_WIFI, tracker.classifyForTarget(host, true, false, false).tier)
    }
}
