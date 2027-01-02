package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.protocol.DiagnosticChannel
import dev.antigravity.shared.protocol.SessionTrafficStats
import dev.antigravity.shared.protocol.TrafficCategory
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DeveloperOptionsDiagnosticsTest {

    @Test
    fun fiveTapUnlockRequiresRapidTapsAndShowsCountdownOnThreeAndFour() {
        val tracker = DeveloperUnlockTapTracker()
        val t1 = tracker.registerTap(nowMs = 1_000L, alreadyUnlocked = false)
        assertFalse(t1.didUnlockNow)
        assertFalse(t1.shouldShowCountdown)
        assertEquals(4, t1.remainingTaps)

        val t2 = tracker.registerTap(nowMs = 1_400L, alreadyUnlocked = false)
        assertFalse(t2.didUnlockNow)
        assertFalse(t2.shouldShowCountdown)
        assertEquals(3, t2.remainingTaps)

        val t3 = tracker.registerTap(nowMs = 1_800L, alreadyUnlocked = false)
        assertFalse(t3.didUnlockNow)
        assertTrue(t3.shouldShowCountdown)
        assertEquals(2, t3.remainingTaps)

        val t4 = tracker.registerTap(nowMs = 2_100L, alreadyUnlocked = false)
        assertFalse(t4.didUnlockNow)
        assertTrue(t4.shouldShowCountdown)
        assertEquals(1, t4.remainingTaps)

        val t5 = tracker.registerTap(nowMs = 2_400L, alreadyUnlocked = false)
        assertTrue(t5.didUnlockNow)
        assertEquals(0, t5.remainingTaps)

        // Already unlocked never re-triggers countdown or unlock.
        val after = tracker.registerTap(nowMs = 2_500L, alreadyUnlocked = true)
        assertFalse(after.didUnlockNow)
        assertFalse(after.shouldShowCountdown)

        // Gap > 2s resets streak.
        tracker.reset()
        tracker.registerTap(nowMs = 10_000L, alreadyUnlocked = false)
        tracker.registerTap(nowMs = 10_500L, alreadyUnlocked = false)
        val resetTap = tracker.registerTap(nowMs = 13_000L, alreadyUnlocked = false)
        assertEquals(1, resetTap.tapCount)
        assertEquals(4, resetTap.remainingTaps)
    }

    @Test
    fun sessionTrafficStatsAggregatesByChannelAndCategoryAndResets() {
        val stats = SessionTrafficStats()
        stats.record(
            channel = DiagnosticChannel.CLOUD_RELAY,
            method = "GetCascadeTrajectorySteps",
            requestBytes = 256L,
            responseBytes = 1_572_864L, // 1.5 MiB
        )
        stats.record(
            channel = DiagnosticChannel.DIRECT_CLOUD,
            method = "SendUserCascadeMessage",
            requestBytes = 64_000L,
            responseBytes = 128L,
        )
        stats.record(
            channel = DiagnosticChannel.CLOUD_RELAY,
            method = "StreamAgentStateUpdates",
            requestBytes = 512L,
            responseBytes = 4096L,
            isStreaming = true,
        )

        val snap = stats.snapshot()
        assertEquals(3L, snap.requestCount)
        assertEquals(1L, snap.largeTransferCount)
        assertEquals(256L + 64_000L + 512L, snap.uploadBytes)
        assertEquals(1_572_864L + 128L + 4096L, snap.downloadBytes)
        assertEquals(64_000L, snap.maxRequestBytes)
        assertEquals(1_572_864L, snap.maxResponseBytes)
        assertEquals(TrafficCategory.PULL, SessionTrafficStats.classifyMethod("GetCascadeTrajectorySteps(proto)"))
        assertEquals(TrafficCategory.SYNC, SessionTrafficStats.classifyMethod("GetAllCascadeTrajectories"))
        assertEquals(TrafficCategory.SEND, SessionTrafficStats.classifyMethod("SendUserCascadeMessage"))

        val report = stats.formatReportLines().joinToString("\n")
        assertTrue("Session Traffic:" in report, report)
        assertTrue(">=1MB=1" in report, report)
        assertTrue("By Channel:" in report, report)
        assertTrue("By Category:" in report, report)

        stats.reset()
        assertEquals(0L, stats.snapshot().requestCount)
        assertEquals(0L, stats.snapshot().totalBytes)
    }

    @Test
    fun protocolLogFilterMatchesCategoriesAndQuery() {
        val entries = listOf(
            "[-2s] NetTransfer done ch=relay method=GetCascadeTrajectorySteps resp=1.5MB t=800ms",
            "[-5s] StepSync BoundedPage(stream) OK steps=25 wireB=24000 t=180ms",
            "[-8s] ChatSend SendMsg ok c#12345678 ch=relay req=2.4KB t=220ms",
            "[-12s] ProxyCommand fail method=GetWorkspaceInfos err=http-504 t=4000ms",
        )
        assertEquals(4, DeveloperDiagnosticsFormatter.filterProtocolLogs(entries, DeveloperProtocolLogFilter.ALL, "").size)
        assertEquals(1, DeveloperDiagnosticsFormatter.filterProtocolLogs(entries, DeveloperProtocolLogFilter.NET_TRANSFER, "").size)
        assertEquals(1, DeveloperDiagnosticsFormatter.filterProtocolLogs(entries, DeveloperProtocolLogFilter.STEP_SYNC, "").size)
        assertEquals(1, DeveloperDiagnosticsFormatter.filterProtocolLogs(entries, DeveloperProtocolLogFilter.CHAT_SEND, "").size)
        assertEquals(1, DeveloperDiagnosticsFormatter.filterProtocolLogs(entries, DeveloperProtocolLogFilter.ERROR, "").size)
        assertEquals(1, DeveloperDiagnosticsFormatter.filterProtocolLogs(entries, DeveloperProtocolLogFilter.ALL, "504").size)
    }

    @Test
    fun coordinatorPersistsDevOptionsAndClearsOnlyRebuildableCaches() = runTest {
        val prefs = InMemoryPreferencesStore()
        val storage = InMemoryProjectionStorage()
        val host = RemoteHostInstance(
            instanceId = "host-keep-me",
            hostname = "Dev Mac",
            endpointUrl = "https://127.0.0.1:42424",
            channel = RemoteConnectionChannel.DIRECT_HOST,
        )
        storage.saveKnownHosts(listOf(host))
        storage.saveSteps(
            "cid-cached",
            listOf(
                CascadeStep(
                    cascadeId = "cid-cached",
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "hello",
                ),
            ),
        )
        storage.enqueueOutbox(
            DurableOutboxEntry(
                id = "outbox-keep-1",
                cascadeId = "cid-cached",
                kind = OutboxPayloadKind.USER_MESSAGE,
                messageText = "pending",
                createdAtEpochMs = 1_000L,
            ),
        )

        val coordinator = AntigravityCoreCoordinator(
            preferencesStore = prefs,
            projectionStorage = storage,
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
            enablePostConnectHydration = false,
        )
        try {
            assertFalse(coordinator.isDeveloperOptionsEnabled())
            assertFalse(coordinator.isJankMonitorEnabled())

            coordinator.setDeveloperOptionsEnabled(true)
            assertTrue(coordinator.isDeveloperOptionsEnabled())
            assertTrue(coordinator.isJankMonitorEnabled())

            coordinator.setDeveloperRelaySegmentProbeEnabled(true)
            assertTrue(coordinator.isRelaySegmentProbeEnabled())

            val beforeStats = coordinator.localProjectionCacheStats()
            assertEquals(1, beforeStats.inMemoryStepSessions)

            coordinator.clearLocalCachesPreservingSession()

            // Rebuildable steps cleared, durable paired host and pending outbox preserved!
            assertEquals(0, coordinator.localProjectionCacheStats().inMemoryStepSessions)
            assertEquals(1, storage.loadKnownHosts().size)
            assertEquals("host-keep-me", storage.loadKnownHosts().single().instanceId)
            assertEquals(1, storage.loadPendingOutbox().size)
            assertEquals("outbox-keep-1", storage.loadPendingOutbox().single().id)

            val bundle = coordinator.formatSanitizedDiagnosticBundle(
                appVersion = "0.0.3 (1)",
                osVersion = "Android 15",
                memorySummary = "JVM 42/256 MB",
                jankReport = "Jank Monitor: fps=60 jank=0 (0.0%)",
                cacheSummary = "L1=10 L2=2 miss=1 (92%)",
            )
            assertTrue("PocketIon Diagnostic Bundle (Sanitized)" in bundle, bundle)
            assertTrue("App: 0.0.3 (1) | OS: Android 15" in bundle, bundle)
            assertTrue("Jank Monitor: fps=60" in bundle, bundle)
            assertTrue("Session Traffic:" in bundle, bundle)

            // Disabling developer options automatically pauses jank monitoring.
            coordinator.setDeveloperOptionsEnabled(false)
            assertFalse(coordinator.isDeveloperOptionsEnabled())
            assertFalse(coordinator.isJankMonitorEnabled())
        } finally {
            coordinator.close()
        }
    }
}
