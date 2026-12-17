package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeExecutionMode
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.InteractionDecision
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.RemoteConnectionChannel
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.RunCommandInteractionSpec
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.model.StepInterval
import dev.antigravity.shared.model.StepMediaAttachment
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Comprehensive P0-4 regression suite covering Section 8.1 invariants:
 * 1. Value-tiered cache protection (S/A/B/C/D/E + durable outbox) & real user access isolation
 * 2. Eviction order, separated byte footprints, progressive shrinking (50 -> 20 -> final) with
 *    persist-before-release, restart recovery, and strict delete/account/host isolation
 * 3. Absolute tail-cache stepIndex `[3601..3700]`, gaps, page merge, same-step update, revert,
 *    and early-step approval discovery
 * 4. Same-text-twice vs lost-ACK reconciliation (including Direct Cloud & probe failure),
 *    echo-before-ACK, ordered A/B/C commands (StartCascade, follow-up, approval, cancel),
 *    and kill-restart recovery.
 */
class CacheValueTierAndReliabilityTest {

    private fun makeTailSteps(
        cascadeId: String,
        startIndex: Int,
        endIndexInclusive: Int,
        nonTerminalAt: Map<Int, CortexStepStatus> = emptyMap(),
        waitingCommandAt: Int? = null,
        payloadBytesPerStep: Int = 64,
    ): List<CascadeStep> {
        val filler = "x".repeat(payloadBytesPerStep)
        return (startIndex..endIndexInclusive).map { idx ->
            when {
                idx == waitingCommandAt -> CascadeStep(
                    cascadeId = cascadeId,
                    stepIndex = idx,
                    type = CortexStepType.RUN_COMMAND,
                    status = CortexStepStatus.WAITING,
                    runCommand = RunCommandPayload(
                        commandId = "cmd-$idx",
                        commandLine = "echo step-$idx",
                        cwd = "/Users/dev/demo",
                    ),
                    requestedInteraction = RequestedInteraction(
                        kind = RequestedInteraction.MemberKind.RUN_COMMAND,
                        runCommand = RunCommandInteractionSpec(
                            proposedCommandLine = "echo step-$idx",
                            cwd = "/Users/dev/demo",
                        ),
                    ),
                )
                idx == startIndex || idx % 10 == 0 -> CascadeStep(
                    cascadeId = cascadeId,
                    stepIndex = idx,
                    type = CortexStepType.USER_INPUT,
                    status = nonTerminalAt[idx] ?: CortexStepStatus.DONE,
                    userInput = "Prompt #$idx $filler",
                )
                else -> CascadeStep(
                    cascadeId = cascadeId,
                    stepIndex = idx,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = nonTerminalAt[idx] ?: CortexStepStatus.DONE,
                    plannerResponse = PlannerResponsePayload(response = "Reply #$idx $filler"),
                )
            }
        }
    }

    private fun makeTestClient(engine: MockEngine, channel: RemoteConnectionChannel = RemoteConnectionChannel.DIRECT_HOST): AntigravityKmpRpcClient =
        AntigravityKmpRpcClient(
            host = RemoteHostInstance(
                instanceId = "demo-mac-1",
                hostname = "demo-mac",
                version = "2.38.0",
                channel = channel,
                endpointUrl = "http://127.0.0.1:42429",
                isOnline = true,
            ),
            csrfToken = "csrf-demo",
            httpClientOverride = HttpClient(engine),
        )

    // MARK: - 1. 2h Running + 100 Read Chats + State Transitions + No Preload/Summary Access Bump

    @Test
    fun twoHourRunningAndCompletedUnreadSurvive100ReadChatsAndRespectStateTransitions() {
        val nowMs = 50_000_000L
        val twoHoursAgo = nowMs - 2L * 3600L * 1_000L
        val thirtyHoursAgo = nowMs - 30L * 3600L * 1_000L

        val runningSignal = ConversationCacheSignals(
            cascadeId = "cas-running-2h",
            isRunning = true,
            lastRealUserAccessEpochMs = twoHoursAgo,
            stepCount = 40,
            estimatedMemoryBytes = 120_000L,
        )
        val completedUnreadSignal = ConversationCacheSignals(
            cascadeId = "cas-done-unread",
            isCompletedUnread = true,
            lastRealUserAccessEpochMs = twoHoursAgo,
            stepCount = 30,
            estimatedMemoryBytes = 90_000L,
        )
        val failedUnreadSignal = ConversationCacheSignals(
            cascadeId = "cas-failed-unread",
            isFailedUnread = true,
            lastRealUserAccessEpochMs = twoHoursAgo,
            stepCount = 20,
            estimatedMemoryBytes = 60_000L,
        )
        val outboxSignal = ConversationCacheSignals(
            cascadeId = "cas-durable-outbox",
            hasPendingOutboxOrFailed = true,
            lastRealUserAccessEpochMs = thirtyHoursAgo,
            stepCount = 12,
            estimatedMemoryBytes = 40_000L,
        )
        val archivedRunningConflict = ConversationCacheSignals(
            cascadeId = "cas-archived-running",
            isArchived = true,
            isRunning = true,
            lastRealUserAccessEpochMs = thirtyHoursAgo,
            stepCount = 16,
            estimatedMemoryBytes = 50_000L,
        )
        val pureArchived = ConversationCacheSignals(
            cascadeId = "cas-pure-archived",
            isArchived = true,
            lastRealUserAccessEpochMs = twoHoursAgo,
            stepCount = 16,
            estimatedMemoryBytes = 50_000L,
        )

        // Verify tier assignments including Tier E (archived) and archived-running conflict protection.
        assertEquals(CacheValueTier.TIER_A, CacheValueTierPolicy.resolveTier(runningSignal, nowMs))
        assertEquals(CacheValueTier.TIER_A, CacheValueTierPolicy.resolveTier(completedUnreadSignal, nowMs))
        assertEquals(CacheValueTier.TIER_A, CacheValueTierPolicy.resolveTier(failedUnreadSignal, nowMs))
        assertEquals(CacheValueTier.PINNED_DURABLE, CacheValueTierPolicy.resolveTier(outboxSignal, nowMs))
        assertEquals(CacheValueTier.TIER_A, CacheValueTierPolicy.resolveTier(archivedRunningConflict, nowMs))
        assertEquals(CacheValueTier.TIER_E, CacheValueTierPolicy.resolveTier(pureArchived, nowMs))

        // Open 100 ordinary read conversations after the 2h Running chat.
        val entries = mutableListOf(
            runningSignal,
            completedUnreadSignal,
            failedUnreadSignal,
            outboxSignal,
            archivedRunningConflict,
            pureArchived,
        )
        for (i in 1..100) {
            entries.add(
                ConversationCacheSignals(
                    cascadeId = "cas-read-$i",
                    lastRealUserAccessEpochMs = twoHoursAgo + i * 1_000L,
                    userVisitCount = 1,
                    stepCount = 25,
                    estimatedMemoryBytes = 80_000L,
                ),
            )
        }

        val plan = CacheValueTierPolicy.planEviction(entries, CacheBudgetConfig.NORMAL, nowMs)
        val evicted = plan.cascadeIdsToEvict.toSet()

        assertFalse("cas-running-2h" in evicted, "2h Running chat must survive 100 ordinary read opens")
        assertFalse("cas-done-unread" in evicted, "Completed+Unread must survive 100 ordinary read opens")
        assertFalse("cas-failed-unread" in evicted, "Failed+Unread must survive 100 ordinary read opens")
        assertFalse("cas-durable-outbox" in evicted, "Pending outbox must never enter eviction")
        assertFalse("cas-archived-running" in evicted, "Archived conflicting with Running must keep protection")
        assertTrue("cas-pure-archived" in evicted, "Pure archived Tier E must be evicted first")
        assertEquals("cas-pure-archived", plan.cascadeIdsToEvict.first(), "Tier E archived evicted before Tier C read")

        // State transitions: Running -> Waiting (elevates A -> S)
        assertEquals(
            CacheValueTier.TIER_S,
            CacheValueTierPolicy.resolveTier(runningSignal.copy(isRunning = false, isWaitingApproval = true), nowMs),
        )
        // Running -> Completed(Unread) stays A even hours later
        assertEquals(
            CacheValueTier.TIER_A,
            CacheValueTierPolicy.resolveTier(runningSignal.copy(isRunning = false, isCompletedUnread = true), nowMs + 7_200_000L),
        )
        // Only after explicit user read (isCompletedUnread = false) does it demote (C within 24h, D after 24h)
        assertEquals(
            CacheValueTier.TIER_C,
            CacheValueTierPolicy.resolveTier(runningSignal.copy(isRunning = false, isCompletedUnread = false), nowMs),
        )
        assertEquals(
            CacheValueTier.TIER_D,
            CacheValueTierPolicy.resolveTier(
                runningSignal.copy(isRunning = false, isCompletedUnread = false, lastRealUserAccessEpochMs = thirtyHoursAgo),
                nowMs,
            ),
        )
        // Re-run elevates back to TIER_A immediately
        assertEquals(
            CacheValueTier.TIER_A,
            CacheValueTierPolicy.resolveTier(
                runningSignal.copy(isRunning = true, isCompletedUnread = false, lastRealUserAccessEpochMs = thirtyHoursAgo),
                nowMs,
            ),
        )
    }

    @Test
    fun preloadSummaryRefreshAndBackgroundUpdatesNeverBumpRealUserAccessOrMarkRead() = runTest {
        val storage = InMemoryProjectionStorage()
        val store = CascadeChatDomainStore(projectionStorage = storage)
        val cid = "cas-unread-preload"
        val steps = makeTailSteps(cid, 0, 10)
        storage.saveSteps(cid, steps)

        val engine = MockEngine {
            respond("{\"steps\":[]}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val client = makeTestClient(engine)
        try {
            // 1. Background preload from disk must NOT bump lastRealUserAccessEpochMs
            store.preloadSteps(client = client, cascadeId = cid, knownStepCount = 11)
            assertEquals(0L, store.lastRealUserAccessEpochMs(cid), "Preload must never bump real user access timestamp")
            assertTrue(store.isPreloadOnly(cid), "Preloaded chat without user open must remain preload-only")

            // 2. Background push / live stream update must NOT bump lastRealUserAccessEpochMs
            store.applyLiveSteps(cid, makeTailSteps(cid, 0, 11))
            assertEquals(0L, store.lastRealUserAccessEpochMs(cid), "Live background update must never bump user access")
            assertTrue(store.isPreloadOnly(cid))

            // 3. Summary metadata refresh (still unread) must NOT bump lastRealUserAccessEpochMs
            var isUnread = true
            store.summaryCacheMetadataProvider = {
                CascadeChatDomainStore.SummaryCacheMetadata(
                    status = CortexStepStatus.DONE,
                    isUnread = isUnread,
                )
            }
            assertTrue(cid in store.protectedHighValueCascadeIds(), "Unread chat must remain protected before user opens")
            assertEquals(0L, store.lastRealUserAccessEpochMs(cid))

            // 4. Only explicit user open (`setActiveCascade`) bumps real user access & clears preloadOnly
            store.setActiveCascade(cid)
            assertTrue(store.lastRealUserAccessEpochMs(cid) > 0L, "Explicit user open must record real user access timestamp")
            assertFalse(store.isPreloadOnly(cid), "Explicit user open must clear preload-only flag")

            // 5. After user reads and switches away, unread clears -> demotes cleanly
            isUnread = false
            store.setActiveCascade("cas-other")
            assertFalse(cid in store.protectedHighValueCascadeIds(), "Read non-active chat must demote after real user read")
        } finally {
            client.close()
            store.clear()
        }
    }

    // MARK: - 2. Eviction Order, Separate Byte Estimates, Progressive Shrink (50 -> 20 -> final), Restart & Isolation

    @Test
    fun evictionOrderFollowsInvalidatedPreloadsOffscreenRendersReadPagesHighValueLast() {
        val now = 100_000_000L
        val twoHoursAgo = now - 2L * 3600L * 1_000L

        val entries = listOf(
            ConversationCacheSignals(
                cascadeId = "cas-invalidated",
                isInvalidated = true,
                stepCount = 10,
                stepsObjectBytes = 50_000L,
            ),
            ConversationCacheSignals(
                cascadeId = "cas-preload-1",
                isPreloadOnly = true,
                lastRealUserAccessEpochMs = 0L,
                stepCount = 20,
                stepsObjectBytes = 100_000L,
                renderedMarkdownBytes = 40_000L,
            ),
            ConversationCacheSignals(
                cascadeId = "cas-read-heavy",
                lastRealUserAccessEpochMs = twoHoursAgo,
                userVisitCount = 2,
                stepCount = 100,
                stepsObjectBytes = 400_000L,
                renderedMarkdownBytes = 250_000L,
            ),
            ConversationCacheSignals(
                cascadeId = "cas-running-core",
                isRunning = true,
                lastRealUserAccessEpochMs = twoHoursAgo,
                stepCount = 80,
                stepsObjectBytes = 350_000L,
                renderedMarkdownBytes = 150_000L,
            ),
            ConversationCacheSignals(
                cascadeId = "cas-outbox-durable",
                hasPendingOutboxOrFailed = true,
                stepCount = 10,
                stepsObjectBytes = 80_000L,
            ),
        )

        // Tight budget that forces: invalidated -> unhit preloads -> offscreen renders -> ordinary read pages
        // while keeping cas-running-core and cas-outbox-durable intact.
        val tightBudget = CacheBudgetConfig(
            maxConversations = 10,
            maxTotalEstimatedBytes = 650_000L,
            maxSingleSessionBytes = 2_000_000L,
            readSessionTrimSteps = 50,
            protectedSessionTrimSteps = 80,
        )
        val plan = CacheValueTierPolicy.planEviction(entries, tightBudget, now)

        assertEquals(listOf("cas-invalidated", "cas-preload-1"), plan.cascadeIdsToEvict)
        assertTrue(plan.dropOffscreenRenderedCaches, "Offscreen rebuildable renders must be dropped before evicting read chats")
        assertTrue(plan.cascadeStepTrimTargets.containsKey("cas-read-heavy"), "Ordinary read older pages trimmed before evicting")
        assertFalse("cas-running-core" in plan.cascadeIdsToEvict)
        assertFalse("cas-outbox-durable" in plan.cascadeIdsToEvict)
        assertEquals(
            listOf("invalidated", "unhit_preloads", "offscreen_renders", "ordinary_read_older_pages"),
            plan.evictionStagesApplied,
        )
    }

    @Test
    fun separatedMemoryFootprintEstimatesObjectsMediaAndRenderedSeparately() {
        val stepsWithImage = listOf(
            CascadeStep(
                cascadeId = "cas-media",
                stepIndex = 0,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Inspect screenshot",
                attachedMedia = listOf(
                    StepMediaAttachment(
                        id = "img-1",
                        mimeType = "image/png",
                        label = "screen.png",
                        inlineBase64Data = "A".repeat(4_000),
                    ),
                ),
            ),
            CascadeStep(
                cascadeId = "cas-media",
                stepIndex = 1,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                plannerResponse = PlannerResponsePayload(response = "Analysis:\n" + "line ".repeat(200)),
            ),
        )
        val rendered = CacheValueTierPolicy.estimateRenderedMarkdownBytes(stepsWithImage)
        val fp = CacheValueTierPolicy.estimateMemoryFootprint(stepsWithImage, renderedMarkdownBytes = rendered)

        assertTrue(fp.stepsObjectBytes > 0L, "steps/objects bytes must be tracked separately")
        assertTrue(fp.mediaEmbedBytes >= 12_000L, "decoded image RAM estimate must exceed compressed/base64 wire size")
        assertTrue(fp.renderedMarkdownBytes > 0L, "markdown/rendered bytes must be tracked separately")
        assertEquals(
            fp.stepsObjectBytes + fp.mediaEmbedBytes + fp.renderedMarkdownBytes,
            fp.totalEstimatedBytes,
        )
    }

    @Test
    fun preloadFloodMemoryPressureProgressiveShrinkPersistsRecoverableStateAndPreservesOutboxAcrossRestart() = runTest {
        val storage = InMemoryProjectionStorage()
        val store = CascadeChatDomainStore(projectionStorage = storage)
        val now = 200_000_000L

        // 1. Seed high-value Running (100 steps) + Completed+Unread (100 steps) + independent Outbox entry
        val runningId = "cas-vip-running"
        val unreadId = "cas-vip-unread"
        val outboxCid = "cas-vip-outbox"
        val runningFull = makeTailSteps(runningId, 0, 99, nonTerminalAt = mapOf(99 to CortexStepStatus.IN_PROGRESS), payloadBytesPerStep = 2_000)
        val unreadFull = makeTailSteps(unreadId, 0, 99, payloadBytesPerStep = 2_000)
        val outboxSteps = makeTailSteps(outboxCid, 0, 5) + CascadeStep(
            cascadeId = outboxCid,
            stepIndex = 6,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = "Unsent outbox command",
            isQueuedInOutbox = true,
        )
        storage.enqueueOutbox(
            DurableOutboxEntry(
                id = "outbox-durable-1",
                cascadeId = outboxCid,
                kind = OutboxPayloadKind.USER_MESSAGE,
                messageText = "Unsent outbox command",
                stepIndex = 6,
                createdAtEpochMs = now,
                clientMessageId = "msg-durable-1",
            ),
        )

        store.summaryCacheMetadataProvider = { cid ->
            when (cid) {
                runningId -> CascadeChatDomainStore.SummaryCacheMetadata(status = CortexStepStatus.IN_PROGRESS)
                unreadId -> CascadeChatDomainStore.SummaryCacheMetadata(status = CortexStepStatus.DONE, isUnread = true)
                else -> CascadeChatDomainStore.SummaryCacheMetadata(status = CortexStepStatus.DONE, isUnread = false)
            }
        }
        // Seed in RAM only (not yet on disk) to prove persist-before-release saves full history before shrinking!
        store.applyLiveSteps(runningId, runningFull)
        store.applyLiveSteps(unreadId, unreadFull)
        store.applyLiveSteps(outboxCid, outboxSteps)
        store.parseMarkdown("# Heavy cached markdown\n" + "- item\n".repeat(50))

        // 2. Flood with 35 unhit preloads
        for (i in 1..35) {
            val pid = "cas-preload-flood-$i"
            store.recordPreloadInsert(pid)
            store.seedCachedSteps(pid, makeTailSteps(pid, 0, 30, payloadBytesPerStep = 1_000))
        }

        val ramBefore = store.memoryFootprintSummary().totalEstimatedBytes
        assertTrue(ramBefore > 1_000_000L)

        // 3. Apply CRITICAL memory pressure with tight hard byte cap forcing progressive shrink (50 -> 20 -> 4)
        val tightCritical = CacheBudgetConfig(
            maxConversations = 12,
            maxTotalEstimatedBytes = 250_000L,
            maxSingleSessionBytes = 2_000_000L,
            readSessionTrimSteps = 8,
            protectedSessionTrimSteps = 20,
        )
        val plan = store.enforceMemoryBudgetPersistingRecoverable(
            pressureLevel = MemoryPressureLevel.CRITICAL,
            nowMs = now,
            budgetOverride = tightCritical,
        )

        val ramAfter = store.memoryFootprintSummary().totalEstimatedBytes
        assertTrue(ramAfter < ramBefore / 3, "Memory footprint must drop sharply under pressure: before=$ramBefore after=$ramAfter")
        assertTrue(plan.cascadeStepTrimTargets.containsKey(runningId) || plan.cascadeStepTrimTargets.containsKey(unreadId))
        // Preloads evicted
        assertTrue((1..35).all { "cas-preload-flood-$it" !in store.state.value.stepsByCascadeId })
        // High-value cores preserved in RAM (trimmed to core final reply + running step)
        val trimmedRunning = store.state.value.stepsByCascadeId[runningId].orEmpty()
        val trimmedUnread = store.state.value.stepsByCascadeId[unreadId].orEmpty()
        assertTrue(trimmedRunning.isNotEmpty() && trimmedRunning.size < runningFull.size)
        assertTrue(trimmedRunning.any { it.stepIndex == 99 && it.status == CortexStepStatus.IN_PROGRESS })
        assertTrue(trimmedUnread.isNotEmpty() && trimmedUnread.size < unreadFull.size)
        assertTrue(trimmedUnread.any { it.stepIndex == 99 }, "Final reply of Completed+Unread must stay in core")
        // Range cache was ALSO trimmed so RAM genuinely dropped
        assertTrue(store.cachedRangeSteps(runningId).size <= trimmedRunning.size)
        // Outbox NEVER evicted
        assertTrue(outboxCid in store.state.value.stepsByCascadeId)
        assertEquals(1, storage.loadPendingOutbox().size)

        // 4. Simulate process kill + cold restart: full recoverable state was persisted BEFORE shrinking!
        val restartedStore = CascadeChatDomainStore(projectionStorage = storage)
        val hasFreshOutbox = restartedStore.hydratePersistedDeliveryState(nowMs = now + 1_000L)
        assertTrue(hasFreshOutbox, "Pending outbox must survive kill-restart")
        assertEquals(1, restartedStore.state.value.pendingOutboxCount)
        assertEquals(100, storage.loadSteps(runningId).size, "Full recoverable Running history must have been persisted before shrink")
        assertEquals(100, storage.loadSteps(unreadId).size, "Full recoverable Completed+Unread history must have been persisted before shrink")
        store.clear()
        restartedStore.clear()
    }

    @Test
    fun explicitDeleteHostUnbindAndAccountSwitchStrictlyIsolateAndOverrideProtection() = runTest {
        val storage = InMemoryProjectionStorage()
        val store = CascadeChatDomainStore(projectionStorage = storage)
        store.setAccountScope("acct-alpha")

        val runningCid = "cas-running-protected"
        val hostBCid = "cas-host-b-running"
        store.summaryCacheMetadataProvider = {
            CascadeChatDomainStore.SummaryCacheMetadata(status = CortexStepStatus.IN_PROGRESS, isUnread = true, isPinned = true)
        }
        store.registerCascadeHostScope(runningCid, "host-a")
        store.registerCascadeHostScope(hostBCid, "host-b")
        store.seedCachedSteps(runningCid, makeTailSteps(runningCid, 0, 10, nonTerminalAt = mapOf(10 to CortexStepStatus.IN_PROGRESS)))
        store.seedCachedSteps(hostBCid, makeTailSteps(hostBCid, 0, 10, nonTerminalAt = mapOf(10 to CortexStepStatus.IN_PROGRESS)))
        storage.saveSteps(runningCid, makeTailSteps(runningCid, 0, 10))
        storage.saveSteps(hostBCid, makeTailSteps(hostBCid, 0, 10))
        storage.enqueueOutbox(
            DurableOutboxEntry(id = "ob-del", cascadeId = runningCid, kind = OutboxPayloadKind.USER_MESSAGE, messageText = "queued"),
        )

        // Cross-host lookup must return empty (zero cross-host cache hits)
        assertTrue(store.cachedStepsForHost(runningCid, "host-a").isNotEmpty())
        assertTrue(store.cachedStepsForHost(runningCid, "host-b").isEmpty(), "Cross-host cache lookup must miss")

        // Explicit delete MUST override Running/Unread/Pinned/Outbox protection
        store.deleteConversationCache(runningCid)
        assertFalse(store.hasCachedSteps(runningCid))
        assertTrue(storage.loadSteps(runningCid).isEmpty())
        assertTrue(storage.loadPendingOutbox().none { it.cascadeId == runningCid })

        // Host unbind purges unbound host's protected caches
        store.unbindHostAndPurgeCache("host-b")
        assertFalse(store.hasCachedSteps(hostBCid))
        assertTrue(storage.loadSteps(hostBCid).isEmpty())

        // Account switch wipes all caches + outbox so Account B gets zero Account A hits
        val acctACid = "cas-acct-a-only"
        store.seedCachedSteps(acctACid, makeTailSteps(acctACid, 0, 5))
        storage.saveSteps(acctACid, makeTailSteps(acctACid, 0, 5))
        storage.enqueueOutbox(
            DurableOutboxEntry(id = "ob-acct-a", cascadeId = acctACid, kind = OutboxPayloadKind.USER_MESSAGE, messageText = "secret A"),
        )
        store.switchAccountScope("acct-beta")
        assertFalse(store.hasCachedSteps(acctACid))
        assertTrue(storage.loadSteps(acctACid).isEmpty())
        assertTrue(storage.loadPendingOutbox().isEmpty(), "Account switch must clear prior account outbox")
        store.clear()
    }

    // MARK: - 3. Tail-Cache Absolute stepIndex [3601..3700] + Gap + Same-Step Update + Revert + Early Approval

    @Test
    fun tailCacheAbsoluteStepIndex3601To3700HandlesAnchorGapUpdateRevertAndEarlyApproval() = runTest {
        val storage = InMemoryProjectionStorage()
        val store = CascadeChatDomainStore(projectionStorage = storage)
        val cid = "cas-tail-3601"

        // Tail cache [3601..3700] (100 steps); array pos 50 == absolute server stepIndex 3651!
        val tailSteps = makeTailSteps(
            cascadeId = cid,
            startIndex = 3601,
            endIndexInclusive = 3700,
            nonTerminalAt = mapOf(3651 to CortexStepStatus.IN_PROGRESS),
        )
        assertEquals(100, tailSteps.size)
        assertEquals(3651, tailSteps[50].stepIndex)

        // 1. Absolute server stepIndex vs array offset audit
        assertEquals(50, CascadeStep.earliestNonTerminalStepIndex(tailSteps))
        assertEquals(3651, CascadeStep.earliestNonTerminalServerStepIndex(tailSteps))
        assertEquals(
            3651,
            CascadeStep.incrementalSyncAnchorServerStepIndex(tailSteps),
            "Incremental anchor must use absolute server stepIndex 3651, never array pos 50",
        )

        store.applyLiveSteps(cid, tailSteps)
        assertEquals(listOf(StepInterval(3601, 3701)), store.cachedCoveredIntervals(cid))

        // 2. Same-step content update at absolute index 3651 (must NOT drop 3601..3700)
        val updated3651 = tailSteps[50].copy(
            status = CortexStepStatus.DONE,
            plannerResponse = PlannerResponsePayload(response = "Updated final text for 3651"),
        )
        store.applyLiveSteps(cid, listOf(updated3651), isSnapshotComplete = false)
        val afterUpdate = store.state.value.stepsByCascadeId[cid].orEmpty()
        assertEquals(100, afterUpdate.size)
        assertEquals(3601, afterUpdate.first().stepIndex)
        assertEquals(3700, afterUpdate.last().stepIndex)
        assertEquals("Updated final text for 3651", afterUpdate.first { it.stepIndex == 3651 }.plannerResponse?.response)
        assertNull(CascadeStep.earliestNonTerminalServerStepIndex(afterUpdate))

        // 3. Early-step approval discovery at 3605 inside tail cache [3601..3700] during an active tool turn
        //    (subsequent steps 3606..3700 are parallel tool/command steps, not a new user turn or final reply).
        val activeTurnTail = (3601..3700).map { idx ->
            when (idx) {
                3601 -> CascadeStep(
                    cascadeId = cid,
                    stepIndex = idx,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Run verification pipeline",
                )
                3605 -> makeTailSteps(cid, 3605, 3605, waitingCommandAt = 3605).first()
                else -> CascadeStep(
                    cascadeId = cid,
                    stepIndex = idx,
                    type = CortexStepType.RUN_COMMAND,
                    status = CortexStepStatus.DONE,
                    runCommand = RunCommandPayload(commandId = "cmd-$idx", commandLine = "echo $idx", cwd = "/Users/dev/demo"),
                )
            }
        }
        store.applyLiveSteps(cid, activeTurnTail, isSnapshotComplete = true)
        val withEarlyApproval = store.state.value.stepsByCascadeId[cid].orEmpty()
        assertEquals(3605, CascadeStep.earliestNonTerminalServerStepIndex(withEarlyApproval))
        assertEquals(3605, CascadeStep.incrementalSyncAnchorServerStepIndex(withEarlyApproval))
        assertEquals(listOf(3605), store.state.value.pendingWaitingStepsFor(cid).map { it.stepIndex })

        // 4. Disjoint earlier page [3500..3550] creates explicit gap [3551, 3601) in range cache
        val disjointEarlier = makeTailSteps(cid, 3500, 3550)
        store.recordConfirmedStepsInRangeCache(cid, disjointEarlier)
        val covered = store.cachedCoveredIntervals(cid)
        assertEquals(listOf(StepInterval(3500, 3551), StepInterval(3601, 3701)), covered)
        val missingBefore3601 = CascadeStep.nextMissingRangeBefore(store.cachedRangeSteps(cid), beforeStepIndex = 3601, pageSize = 50)
        assertEquals(StepInterval(3551, 3601), missingBefore3601)

        // 5. Contiguous earlier page [3551..3600] merges cleanly before [3601..3700] without wiping tail
        val contiguousPage = makeTailSteps(cid, 3551, 3600)
        store.applyLiveSteps(cid, contiguousPage, isSnapshotComplete = false)
        val afterPageMerge = store.state.value.stepsByCascadeId[cid].orEmpty()
        assertEquals(3551, afterPageMerge.first().stepIndex)
        assertEquals(3700, afterPageMerge.last().stepIndex)
        assertEquals(150, afterPageMerge.size)

        // 6. Revert / regeneration shrinks totalLengthHint to 3650 -> trims BOTH visible steps AND range cache
        val regeneratedTail = makeTailSteps(cid, 3640, 3649)
        store.applyLiveSteps(cid, regeneratedTail, totalLengthHint = 3650, isSnapshotComplete = false)
        val afterRevert = store.state.value.stepsByCascadeId[cid].orEmpty()
        assertEquals(3551, afterRevert.first().stepIndex)
        assertEquals(3649, afterRevert.last().stepIndex)
        assertTrue(afterRevert.none { it.stepIndex >= 3650 })
        assertTrue(
            store.cachedRangeSteps(cid).none { it.stepIndex >= 3650 },
            "Range cache must also trim reverted indices >= 3650",
        )
        store.clear()
    }

    // MARK: - 4. Same Text Twice vs Lost-ACK Reconciliation vs Ordered A/B/C Commands + Kill-Restart

    @Test
    fun sameTextSentTwiceProducesTwoDistinctMessagesWhileLostAckReconcilesZeroDuplicates() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-dup-vs-reconcile"
            val dispatchedClientIds = mutableListOf<String>()
            var failThirdSendWith504 = false
            var failProbeWith503 = false
            val serverUserMessages = mutableListOf("Initial prompt")

        val bodyText: (Any) -> String = { body ->
            when (body) {
                is TextContent -> body.text
                is ByteArrayContent -> body.bytes().decodeToString()
                else -> body.toString()
            }
        }
        val engine = MockEngine { req ->
            val path = req.url.encodedPath
            when {
                path.endsWith("/SendUserCascadeMessage") -> {
                    val body = bodyText(req.body)
                    val msgIdMatch = Regex("\"clientMessageId\"\\s*:\\s*\"([^\"]+)\"").find(body)
                        ?: Regex("msg-[a-zA-Z0-9-]+").find(body)
                    val extractedId = if (msgIdMatch != null && msgIdMatch.groupValues.size > 1) {
                        msgIdMatch.groupValues[1]
                    } else {
                        msgIdMatch?.value ?: "missing-${dispatchedClientIds.size}"
                    }
                    dispatchedClientIds.add(extractedId)
                        serverUserMessages.add("continue")
                        if (failThirdSendWith504) {
                            respond("SendUserCascadeMessage timed out", HttpStatusCode.GatewayTimeout)
                        } else {
                            respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                        }
                    }
                    path.endsWith("/GetCascadeTrajectorySteps") -> {
                        val accept = req.headers[HttpHeaders.Accept].orEmpty()
                        if (accept.contains("protobuf")) {
                            respond("", HttpStatusCode.NotFound)
                        } else if (failProbeWith503) {
                            respond("Service Unavailable", HttpStatusCode.ServiceUnavailable)
                        } else {
                            val stepsJson = serverUserMessages.mapIndexed { idx, text ->
                                """{"type":"CORTEX_STEP_TYPE_USER_INPUT","status":"CORTEX_STEP_STATUS_DONE","userInput":{"items":[{"text":"$text"}]}}"""
                            }.joinToString(",")
                            respond(
                                content = """{"steps":[$stepsJson]}""",
                                status = HttpStatusCode.OK,
                                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                            )
                        }
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val client = makeTestClient(engine)
            val storage = InMemoryProjectionStorage()
            val store = CascadeChatDomainStore(projectionStorage = storage)
            try {
                store.syncSteps(client = client, cascadeId = cid, knownStepCount = 1)

                // User intentionally sends the exact same text "continue" TWICE -> must produce 2 distinct sends!
                val send1 = store.sendMessage(client = client, cascadeId = cid, message = "continue", isCloud = true)
                val send2 = store.sendMessage(client = client, cascadeId = cid, message = "continue", isCloud = true)
                assertTrue(send1.dispatchedLive)
                assertTrue(send2.dispatchedLive)
                assertEquals(2, dispatchedClientIds.size, "Two identical user sends must NEVER be coalesced")
                assertNotEquals(dispatchedClientIds[0], dispatchedClientIds[1], "Each send must carry a distinct clientMessageId")

                // Sync confirmed server state (now 3 user turns: Initial + continue #1 + continue #2)
                store.syncSteps(client = client, cascadeId = cid, knownStepCount = 3, forceRefresh = true)

                // Third send hits 504 lost-ACK (Direct Cloud: server executed it, client didn't get ACK)
                failThirdSendWith504 = true
                val send3 = store.sendMessage(client = client, cascadeId = cid, message = "continue", isCloud = true)
                assertFalse(send3.dispatchedLive)
                assertTrue(send3.deliveryOutcomeUnknown)
                assertEquals(3, dispatchedClientIds.size)
                assertEquals(
                    SendDeliveryState.UNKNOWN_PENDING_RECONCILIATION,
                    store.state.value.lastFailedSendByCascadeId[cid]?.deliveryState,
                )

                // If reconciliation probe fails (503), retry MUST conservatively refuse to blind-duplicate!
                failProbeWith503 = true
                val blockedRetry = store.retryLastFailedSend(client = client, cascadeId = cid)
                assertFalse(blockedRetry?.dispatchedLive == true)
                assertTrue(blockedRetry?.deliveryOutcomeUnknown == true)
                assertEquals(3, dispatchedClientIds.size, "Failed probe must NEVER blindly re-send duplicate")
                assertNotNull(store.state.value.lastFailedSendByCascadeId[cid])

                // Once probe succeeds, reconciliation finds the 3rd "continue" past baseline -> 0 duplicate execution!
                failProbeWith503 = false
                val reconciledRetry = store.retryLastFailedSend(client = client, cascadeId = cid)
                assertTrue(reconciledRetry?.dispatchedLive == true)
                assertEquals(3, dispatchedClientIds.size, "Reconciled lost-ACK must result in 0 duplicate execution")
                assertNull(store.state.value.lastFailedSendByCascadeId[cid])
            } finally {
                client.close()
                store.clear()
            }
        }
    }

    @Test
    fun orderedCommandsABCStartCascadeApprovalCancelAndKillRestartRecovery() = runTest {
        withContext(Dispatchers.Default) {
            val wireLog = mutableListOf<String>()
            val firstSendGate = CompletableDeferred<Unit>()
            val firstSendStarted = CompletableDeferred<Unit>()
            var startCascadeCalls = 0
            val allocatedId = "srv-ordered-abc-1"

            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                val body = when (val b = req.body) {
                    is TextContent -> b.text
                    is ByteArrayContent -> b.bytes().decodeToString()
                    else -> b.toString()
                }
                when {
                    path.endsWith("/StartCascade") -> {
                        startCascadeCalls += 1
                        wireLog.add("START#$startCascadeCalls")
                        respond(
                            content = """{"cascadeId":"$allocatedId"}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    path.endsWith("/SendUserCascadeMessage") -> {
                        val label = when {
                            body.contains("CMD_A") -> "SEND_A"
                            body.contains("CMD_B") -> "SEND_B"
                            body.contains("CMD_C") -> "SEND_C"
                            else -> "SEND_OTHER"
                        }
                        wireLog.add(label)
                        if (label == "SEND_A") {
                            firstSendStarted.complete(Unit)
                            firstSendGate.await()
                        }
                        respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    }
                    path.endsWith("/HandleCascadeUserInteraction") -> {
                        wireLog.add("APPROVE")
                        respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    }
                    path.endsWith("/CancelCascadeInvocation") -> {
                        wireLog.add("CANCEL")
                        respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }

            val client = makeTestClient(engine)
            val storage = InMemoryProjectionStorage()
            val store = CascadeChatDomainStore(projectionStorage = storage)
            try {
                val draftId = "cas-draft-ordered"
                store.setActiveCascade(draftId)

                // Launch A, B, C concurrently on the same optimistic draft:
                // A allocates server cascadeId ONCE, B & C wait in strict FIFO order and reuse allocatedId.
                val jobA = async(start = CoroutineStart.UNDISPATCHED) {
                    store.sendMessage(client = client, cascadeId = draftId, message = "CMD_A", isOptimisticDraft = true)
                }
                firstSendStarted.await()
                assertTrue(
                    store.state.value.hasInFlightSend(draftId),
                    "CascadeChatState.inFlightSendCascadeIds must reactively include draftId while send is in flight",
                )
                assertTrue(
                    store.state.value.hasInFlightSend(allocatedId),
                    "CascadeChatState.inFlightSendCascadeIds must reactively include migrated server cascadeId while send is in flight",
                )
                val jobB = async(start = CoroutineStart.UNDISPATCHED) {
                    store.sendMessage(client = client, cascadeId = draftId, message = "CMD_B", isOptimisticDraft = true)
                }
                val jobC = async(start = CoroutineStart.UNDISPATCHED) {
                    store.sendMessage(client = client, cascadeId = draftId, message = "CMD_C", isOptimisticDraft = true)
                }
                delay(50L)
                // B and C must not overtake A while A is in flight
                assertEquals(listOf("START#1", "SEND_A"), wireLog.toList())
                firstSendGate.complete(Unit)

                val outA = jobA.await()
                val outB = jobB.await()
                val outC = jobC.await()
                assertFalse(store.state.value.hasInFlightSend(draftId))
                assertFalse(store.state.value.hasInFlightSend(allocatedId))
                assertTrue(store.state.value.inFlightSendCascadeIds.isEmpty())
                assertEquals(1, startCascadeCalls, "Only 1 StartCascade must execute for queued A/B/C on optimistic draft")
                assertEquals(allocatedId, outA.resolvedCascadeId)
                assertEquals(allocatedId, outB.resolvedCascadeId)
                assertEquals(allocatedId, outC.resolvedCascadeId)
                assertEquals(listOf("START#1", "SEND_A", "SEND_B", "SEND_C"), wireLog)

                // Approval + Cancel execute cleanly without leaving orphan outbox entries
                val waitingStep = makeTailSteps(allocatedId, 4, 4, waitingCommandAt = 4).first()
                store.applyLiveSteps(allocatedId, listOf(waitingStep), isSnapshotComplete = false)
                store.resolveWaitingInteraction(
                    client = client,
                    cascadeId = allocatedId,
                    stepIndex = 4,
                    decision = InteractionDecision.AllowOnce,
                )
                store.cancelActiveTurn(client = client, cascadeId = allocatedId)
                assertEquals(listOf("START#1", "SEND_A", "SEND_B", "SEND_C", "APPROVE", "CANCEL"), wireLog)
                assertTrue(storage.loadPendingOutbox().isEmpty())

                // Kill-restart recovery: stale online-dispatched outbox entry promotes to UNKNOWN_PENDING_RECONCILIATION
                val staleNowMs = 500_000_000L
                storage.enqueueOutbox(
                    DurableOutboxEntry(
                        id = "ob-killed-inflight",
                        cascadeId = allocatedId,
                        kind = OutboxPayloadKind.USER_MESSAGE,
                        messageText = "Killed mid-flight prompt",
                        stepIndex = 10,
                        createdAtEpochMs = staleNowMs - OutboxRetryPolicy.STALE_OUTBOX_TTL_MS - 10_000L,
                        clientMessageId = "msg-killed-1",
                        baselineMaxStepIndex = 9,
                        wasDispatchedOnline = true,
                    ),
                )
                val restarted = CascadeChatDomainStore(projectionStorage = storage)
                val hasFresh = restarted.hydratePersistedDeliveryState(nowMs = staleNowMs)
                assertFalse(hasFresh)
                val promoted = restarted.state.value.lastFailedSendByCascadeId[allocatedId]
                assertNotNull(promoted, "Stale online-dispatched entry must survive kill-restart as FailedSendRequest")
                assertEquals(
                    SendDeliveryState.UNKNOWN_PENDING_RECONCILIATION,
                    promoted.deliveryState,
                    "Dispatched-online outbox entry promoted after kill-restart must require reconciliation before retry",
                )
                restarted.clear()
            } finally {
                client.close()
                store.clear()
            }
        }
    }

    @Test
    fun echoBeforeAckRecoversCleanlyWithoutDuplicateSendEvenAfterStartCascade() = runTest {
        withContext(Dispatchers.Default) {
            val allocatedId = "srv-echo-before-ack"
            val storage = InMemoryProjectionStorage()
            val store = CascadeChatDomainStore(projectionStorage = storage)
            var sendCalls = 0
            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                when {
                    path.endsWith("/StartCascade") -> respond(
                        content = """{"cascadeId":"$allocatedId"}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                    path.endsWith("/SendUserCascadeMessage") -> {
                        sendCalls += 1
                        // Stream echoes the committed user turn BEFORE the unary HTTP send drops with 504!
                        store.applyLiveSteps(
                            cascadeId = allocatedId,
                            steps = listOf(
                                CascadeStep(
                                    cascadeId = allocatedId,
                                    stepIndex = 0,
                                    type = CortexStepType.USER_INPUT,
                                    status = CortexStepStatus.DONE,
                                    userInput = "Echo arrived before HTTP ACK",
                                ),
                            ),
                        )
                        respond("SendUserCascadeMessage timed out", HttpStatusCode.GatewayTimeout)
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }
            val client = makeTestClient(engine)
            try {
                val outcome = store.sendMessage(
                    client = client,
                    cascadeId = "cas-draft-echo",
                    message = "Echo arrived before HTTP ACK",
                    isOptimisticDraft = true,
                )
                assertEquals(1, sendCalls)
                assertEquals(allocatedId, outcome.resolvedCascadeId)
                assertTrue(outcome.dispatchedLive, "Echo-before-ACK must resolve cleanly as dispatchedLive=true")
                assertFalse(outcome.queuedInOutbox)
                assertFalse(outcome.deliveryOutcomeUnknown)
                assertNull(store.state.value.lastFailedSendByCascadeId[allocatedId])
                assertTrue(storage.loadPendingOutbox().isEmpty())
            } finally {
                client.close()
                store.clear()
            }
        }
    }

    @Test
    fun syncStepsTailRevertTruncatesStaleTailAndRangeCacheViaMergeServerPrefix() = runTest {
        withContext(Dispatchers.Default) {
            val cid = "cas-sync-tail-revert"
            val storage = InMemoryProjectionStorage()
            val store = CascadeChatDomainStore(projectionStorage = storage)
            // Pre-seed tail cache [3601..3700]
            val existingTail = makeTailSteps(cid, 3601, 3700)
            val revertedTail = makeTailSteps(cid, 3610, 3649)

            // 1. Direct unit check of mergeServerPrefix with totalLengthHint = 3650
            val mergedDirect = store.mergeServerPrefix(
                existingConfirmed = existingTail,
                incoming = revertedTail,
                totalLengthHint = 3650,
            )
            assertEquals(3601, mergedDirect.first().stepIndex)
            assertEquals(3649, mergedDirect.last().stepIndex)
            assertTrue(mergedDirect.none { it.stepIndex >= 3650 })

            // 2. End-to-end syncSteps over bounded StreamAgentStateUpdates returning reverted tail [3610..3649]
            store.applyLiveSteps(cid, existingTail)
            assertEquals(3700, store.state.value.stepsByCascadeId[cid]?.last()?.stepIndex)
            assertEquals(3700, store.cachedRangeSteps(cid).last().stepIndex)

            val indicesJson = (3610..3649).joinToString(",")
            val stepsJson = (3610..3649).joinToString(",") { idx ->
                """{"type":"CORTEX_STEP_TYPE_PLANNER_RESPONSE","status":"CORTEX_STEP_STATUS_DONE","plannerResponse":{"response":"Reverted step $idx"}}"""
            }
            val streamFrame = dev.antigravity.shared.protocol.ConnectEnvelope.encode(
                """{"update":{"status":"CASCADE_RUN_STATUS_IDLE","mainTrajectoryUpdate":{"stepsUpdate":{"indices":[$indicesJson],"totalLength":3650,"steps":[$stepsJson]}}}}""".encodeToByteArray(),
            )
            val endFrame = dev.antigravity.shared.protocol.ConnectEnvelope.encode(
                "{}".encodeToByteArray(),
                flags = dev.antigravity.shared.protocol.ConnectEnvelopeFlags.END_STREAM,
            )
            val engine = MockEngine { req ->
                val path = req.url.encodedPath
                when {
                    path.endsWith("/StreamAgentStateUpdates") -> respond(
                        content = streamFrame + endFrame,
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/connect+json"),
                    )
                    path.endsWith("/GetCascadeTrajectorySteps") -> respond("", HttpStatusCode.NotFound)
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }
            val client = makeTestClient(engine)
            try {
                val synced = store.syncSteps(
                    client = client,
                    cascadeId = cid,
                    knownStepCount = 3650,
                    forceRefresh = false,
                    bypassIdleCache = true,
                    preferTailOnly = true,
                )
                assertTrue(synced.isNotEmpty(), "syncSteps must return reverted tail [3601..3649]")
                assertEquals(3601, synced.first().stepIndex)
                assertEquals(3649, synced.last().stepIndex)
                assertTrue(
                    synced.none { it.stepIndex >= 3650 },
                    "syncSteps with reverted knownStepCount=3650 must truncate stale [3650..3700]",
                )
                assertTrue(
                    store.state.value.stepsByCascadeId[cid].orEmpty().none { it.stepIndex >= 3650 },
                    "Visible state must not retain reverted tail steps >= 3650",
                )
                assertTrue(
                    store.cachedRangeSteps(cid).none { it.stepIndex >= 3650 },
                    "Range cache must trim reverted tail steps >= 3650",
                )
            } finally {
                client.close()
                store.clear()
            }
        }
    }

    @Test
    fun step1OversizedTrimAndStep3OffscreenRenderDropDoNotDoubleCountRenderBytes() {
        val now = 300_000_000L
        val twoHoursAgo = now - 2L * 3600L * 1_000L
        // Oversized read chat: 100 steps, 1_000_000 total bytes (600_000 stepObj + 400_000 rendered).
        // Step 1 trims 100 -> 50 steps (50% reclaimed -> remaining 500_000 bytes, of which only 200_000 are rendered).
        // If Step 3 erroneously subtracted 400_000 (100% of original renderedMarkdownBytes), remainingBytes would drop
        // to 100_000 (<= 250_000 budget) and skip Step 4 trimming.
        // With proportional scaling (200_000 reclaimed), remainingBytes is 300_000 (> 250_000 budget), so Step 4
        // MUST still fire and trim further (50 -> 20) to satisfy the 250_000 hard cap!
        val oversizedRead = ConversationCacheSignals(
            cascadeId = "cas-oversized-read",
            lastRealUserAccessEpochMs = twoHoursAgo,
            userVisitCount = 1,
            stepCount = 100,
            stepsObjectBytes = 600_000L,
            renderedMarkdownBytes = 400_000L,
        )
        val budget = CacheBudgetConfig(
            maxConversations = 10,
            maxTotalEstimatedBytes = 250_000L,
            maxSingleSessionBytes = 800_000L,
            readSessionTrimSteps = 50,
            protectedSessionTrimSteps = 80,
        )
        val plan = CacheValueTierPolicy.planEviction(listOf(oversizedRead), budget, now)
        assertTrue(plan.dropOffscreenRenderedCaches)
        assertTrue(
            "ordinary_read_older_pages" in plan.evictionStagesApplied,
            "Scaled render deduction must leave remainingBytes > 250_000 so Step 4 still shrinks 50 -> 20",
        )
        assertEquals(20, plan.cascadeStepTrimTargets["cas-oversized-read"])
    }
}
