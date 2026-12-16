package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CacheValueTierAndEvictionTest {

    private fun makeConversationSteps(
        cascadeId: String,
        count: Int,
        trailingStatus: CortexStepStatus = CortexStepStatus.DONE,
        queuedTail: Boolean = false,
    ): List<CascadeStep> = (0 until count).map { idx ->
        if (idx == 0) {
            CascadeStep(
                cascadeId = cascadeId,
                stepIndex = idx,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Prompt for $cascadeId",
            )
        } else {
            val isLast = idx == count - 1
            CascadeStep(
                cascadeId = cascadeId,
                stepIndex = idx,
                type = CortexStepType.PLANNER_RESPONSE,
                status = if (isLast) trailingStatus else CortexStepStatus.DONE,
                isQueuedInOutbox = isLast && queuedTail,
                plannerResponse = PlannerResponsePayload(response = "Response #$idx for $cascadeId"),
            )
        }
    }

    @Test
    fun runningAgentForTwoHoursSurvivesOpening100NormalReadConversations() {
        val nowMs = 10_000_000L
        val twoHoursAgoMs = nowMs - 2L * 3600L * 1000L
        val runningId = "agent-running-2h"
        val unreadDoneId = "agent-done-unread"
        val outboxId = "agent-pending-outbox"

        val entries = mutableListOf<ConversationCacheSignals>()
        entries.add(
            ConversationCacheSignals(
                cascadeId = runningId,
                isRunning = true,
                lastRealUserAccessEpochMs = twoHoursAgoMs,
                stepCount = 40,
                estimatedMemoryBytes = 120_000L,
            ),
        )
        entries.add(
            ConversationCacheSignals(
                cascadeId = unreadDoneId,
                isCompletedUnread = true,
                lastRealUserAccessEpochMs = twoHoursAgoMs,
                stepCount = 30,
                estimatedMemoryBytes = 90_000L,
            ),
        )
        entries.add(
            ConversationCacheSignals(
                cascadeId = outboxId,
                hasPendingOutboxOrFailed = true,
                lastRealUserAccessEpochMs = twoHoursAgoMs,
                stepCount = 10,
                estimatedMemoryBytes = 30_000L,
            ),
        )
        // Simulate user opening 100 ordinary read conversations after the running agent started.
        for (i in 1..100) {
            entries.add(
                ConversationCacheSignals(
                    cascadeId = "read-chat-$i",
                    lastRealUserAccessEpochMs = twoHoursAgoMs + i * 1_000L,
                    userVisitCount = 1,
                    stepCount = 25,
                    estimatedMemoryBytes = 80_000L,
                ),
            )
        }

        val plan = CacheValueTierPolicy.planEviction(
            entries = entries,
            budget = CacheBudgetConfig.NORMAL, // maxConversations = 48
            nowEpochMs = nowMs,
        )
        val evicted = plan.cascadeIdsToEvict.toSet()
        assertFalse(runningId in evicted, "2-hour Running agent must survive 100 read sessions")
        assertFalse(unreadDoneId in evicted, "Completed+Unread session must survive 100 read sessions")
        assertFalse(outboxId in evicted, "Pending outbox session must never be evicted")
        assertEquals(entries.size - CacheBudgetConfig.NORMAL.maxConversations, evicted.size)
        // Oldest read sessions are evicted first.
        assertTrue("read-chat-1" in evicted)
        assertFalse("read-chat-100" in evicted)
    }

    @Test
    fun stateTransitionsUpgradeAndDemoteTiersCorrectly() {
        val nowMs = 20_000_000L
        val oldVisitMs = nowMs - 3L * 3600L * 1000L

        // Running -> Waiting upgrades A -> S
        val runningTier = CacheValueTierPolicy.resolveTier(
            ConversationCacheSignals(cascadeId = "c1", isRunning = true, lastRealUserAccessEpochMs = oldVisitMs),
            nowMs,
        )
        assertEquals(CacheValueTier.TIER_A, runningTier)

        val waitingTier = CacheValueTierPolicy.resolveTier(
            ConversationCacheSignals(cascadeId = "c1", isWaitingApproval = true, lastRealUserAccessEpochMs = oldVisitMs),
            nowMs,
        )
        assertEquals(CacheValueTier.TIER_S, waitingTier)

        // Running -> Completed + Unread stays A even if archived flag conflicts
        val completedUnreadArchivedTier = CacheValueTierPolicy.resolveTier(
            ConversationCacheSignals(
                cascadeId = "c1",
                isCompletedUnread = true,
                isArchived = true,
                lastRealUserAccessEpochMs = oldVisitMs,
            ),
            nowMs,
        )
        assertEquals(CacheValueTier.TIER_A, completedUnreadArchivedTier)

        // Once actually read (isCompletedUnread = false), demotes to C based on old real user access
        val afterReadTier = CacheValueTierPolicy.resolveTier(
            ConversationCacheSignals(
                cascadeId = "c1",
                isCompletedUnread = false,
                lastRealUserAccessEpochMs = oldVisitMs,
            ),
            nowMs,
        )
        assertEquals(CacheValueTier.TIER_C, afterReadTier)

        // Preload-only session stays in TIER_D until real user opens it
        val preloadTier = CacheValueTierPolicy.resolveTier(
            ConversationCacheSignals(cascadeId = "pre-1", isPreloadOnly = true, lastRealUserAccessEpochMs = 0L),
            nowMs,
        )
        assertEquals(CacheValueTier.TIER_D, preloadTier)
    }

    @Test
    fun memoryPressureTrimsStepsPreservingCoreWaitingAndFinalReply() {
        val cid = "heavy-session"
        val steps = (0 until 100).map { idx ->
            CascadeStep(
                cascadeId = cid,
                stepIndex = idx,
                type = when (idx) {
                    0, 95 -> CortexStepType.USER_INPUT
                    else -> CortexStepType.PLANNER_RESPONSE
                },
                status = if (idx == 42) CortexStepStatus.WAITING else CortexStepStatus.DONE,
                userInput = if (idx == 0 || idx == 95) "Turn $idx" else null,
                plannerResponse = if (idx != 0 && idx != 95) PlannerResponsePayload(response = "Reply $idx") else null,
            )
        }
        val trimmed = CacheValueTierPolicy.trimStepsPreservingCore(steps, maxSteps = 20)
        assertTrue(trimmed.size <= 22)
        assertTrue(trimmed.any { it.stepIndex == 42 && it.status == CortexStepStatus.WAITING })
        assertTrue(trimmed.any { it.stepIndex == 95 && it.type == CortexStepType.USER_INPUT })
        assertEquals(99, trimmed.last().stepIndex)
    }

    @Test
    fun coordinatorMemoryPressureProtectsRunningAndUnreadWhileEvictingPreloadsAndReadHistory() = runTest {
        val coordinator = AntigravityCoreCoordinator(
            projectionStorage = InMemoryProjectionStorage(),
            preferencesStore = InMemoryPreferencesStore(),
            secretStore = InMemorySecretStore(),
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        try {
            val summaries = mutableListOf(
                CascadeSummary(
                    cascadeId = "running-core",
                    title = "Running Agent",
                    projectSlug = "demo",
                    workspaceUri = "file:///Users/dev/demo",
                    status = CortexStepStatus.IN_PROGRESS,
                    stepCount = 20,
                    updatedAtEpochMs = 1_000L,
                ),
                CascadeSummary(
                    cascadeId = "done-unread-core",
                    title = "Done Unread",
                    projectSlug = "demo",
                    workspaceUri = "file:///Users/dev/demo",
                    status = CortexStepStatus.DONE,
                    stepCount = 15,
                    updatedAtEpochMs = 1_000L,
                    isUnread = true,
                ),
            )
            for (i in 1..40) {
                summaries.add(
                    CascadeSummary(
                        cascadeId = "preload-read-$i",
                        title = "Read #$i",
                        projectSlug = "demo",
                        workspaceUri = "file:///Users/dev/demo",
                        status = CortexStepStatus.DONE,
                        stepCount = 10,
                        updatedAtEpochMs = 2_000L + i,
                        isUnread = false,
                    ),
                )
            }
            coordinator.conversationSyncStore.seedFixtureData(emptyList(), emptyList(), summaries)
            coordinator.chatStore.seedCachedSteps("running-core", makeConversationSteps("running-core", 20, CortexStepStatus.IN_PROGRESS))
            coordinator.chatStore.seedCachedSteps("done-unread-core", makeConversationSteps("done-unread-core", 15, CortexStepStatus.DONE))
            for (i in 1..40) {
                val cid = "preload-read-$i"
                coordinator.chatStore.recordPreloadInsert(cid)
                coordinator.chatStore.seedCachedSteps(cid, makeConversationSteps(cid, 10, CortexStepStatus.DONE))
            }

            coordinator.handleMemoryPressure(MemoryPressureLevel.CRITICAL.code)
            val remainingKeys = coordinator.chatState.value.stepsByCascadeId.keys
            assertTrue("running-core" in remainingKeys, "Running core must survive critical memory pressure")
            assertTrue("done-unread-core" in remainingKeys, "Completed+Unread core must survive critical memory pressure")
            assertTrue(remainingKeys.size <= CacheBudgetConfig.CRITICAL.maxConversations)
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun fileBackedProjectionStorageEnforcesBoundedFilesAndProtectsHighValueIds() = runTest {
        val files = linkedMapOf<String, String>()
        val blobStore = object : SyncFileBlobStore {
            override fun readTextSync(name: String): String? = files[name]
            override fun writeTextSync(name: String, content: String) {
                files[name] = content
            }
            override fun deleteSync(name: String) {
                files.remove(name)
            }
            override fun clearAllSync() {
                files.clear()
            }
        }
        val storage = FileBackedProjectionStorage(
            blobStore = blobStore,
            maxInMemoryStepCascades = 4,
            maxPersistedStepFiles = 5,
            maxPersistedStepsBytes = 10L * 1024L * 1024L,
        )
        storage.setProtectedCascadeIdsProvider { setOf("running-vip") }
        storage.saveSteps("running-vip", makeConversationSteps("running-vip", 5, CortexStepStatus.IN_PROGRESS))
        for (i in 1..8) {
            storage.saveSteps("ordinary-$i", makeConversationSteps("ordinary-$i", 5, CortexStepStatus.DONE))
        }
        val persistedStepFiles = files.keys.filter { it.startsWith("steps_") }
        assertTrue(persistedStepFiles.size <= 5, "persisted files must stay within maxPersistedStepFiles")
        assertTrue("steps_running-vip.json" in files, "protected Running cascade must survive disk pruning")
        assertTrue(storage.peekCachedSteps("running-vip") != null, "protected Running cascade must survive memory pruning")
    }
}
