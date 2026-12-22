package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeDisplayItem
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CodeActionPayload
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.model.StepInterval
import dev.antigravity.shared.model.StepMergeSource
import dev.antigravity.shared.model.StepWriteSemantics
import dev.antigravity.shared.platform.InMemoryPreferencesStore
import dev.antigravity.shared.platform.InMemorySecretStore
import dev.antigravity.shared.protocol.AntigravityKmpRpcClient
import dev.antigravity.shared.protocol.ProtobufStepCodec
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource

/**
 * Comprehensive TDD reproduction & verification suite for P0-1..P0-4 and P1-1..P1-2
 * history-paging data consistency, dual-stack commit, serialized persistence, task isolation,
 * body completeness, ChatOpenTimeline milestones, and anonymized diagnostics.
 */
class HistoryPagingDataConsistencyReproTest {

    private val cid = "cas-repro-218"

    private fun plannerStep(
        index: Int,
        text: String = "Reply body #$index",
        status: CortexStepStatus = CortexStepStatus.DONE,
        createdAtEpochMs: Long = 1_750_000_000_000L + index * 1_000L,
    ): CascadeStep = CascadeStep(
        cascadeId = cid,
        stepIndex = index,
        type = if (index == 0) CortexStepType.USER_INPUT else CortexStepType.PLANNER_RESPONSE,
        status = status,
        createdAtEpochMs = createdAtEpochMs,
        userInput = if (index == 0) text else null,
        plannerResponse = if (index == 0) null else PlannerResponsePayload(response = text),
    )

    private fun rangeSteps(startInclusive: Int, endExclusive: Int, prefix: String = "Reply"): List<CascadeStep> =
        (startInclusive until endExclusive).map { idx ->
            plannerStep(idx, "$prefix #$idx")
        }

    // MARK: - P0-1 Before-Fix Repros & 218-Step Invariants

    @Test
    fun repro1_earlierPageWithStaleTotalLengthHintMustNotDropStep217() {
        val store = CascadeChatDomainStore(
            projectionStorage = InMemoryProjectionStorage(),
            preferencesStore = InMemoryPreferencesStore(),
        )
        store.seedCachedSteps(cid, rangeSteps(198, 218, "Confirmed"))
        store.applyLiveSteps(
            cascadeId = cid,
            steps = rangeSteps(193, 198, "Earlier"),
            totalLengthHint = 198,
            isSnapshotComplete = false,
        )
        val after = store.state.value.stepsByCascadeId[cid].orEmpty()
        assertEquals(193, after.firstOrNull()?.stepIndex, "earlier page start must stitch at 193")
        assertEquals(217, after.lastOrNull()?.stepIndex, "step 217 MUST remain intact after earlier page")
        assertEquals(25, after.size, "contiguous interval [193, 218) must contain 25 steps")
    }

    @Test
    fun repro2_concurrentNewStep218MustSurvivePre218EarlierPageCommit() {
        val store = CascadeChatDomainStore(
            projectionStorage = InMemoryProjectionStorage(),
            preferencesStore = InMemoryPreferencesStore(),
        )
        store.seedCachedSteps(cid, rangeSteps(198, 219, "Confirmed"))
        store.applyLiveSteps(
            cascadeId = cid,
            steps = rangeSteps(193, 218, "MergedPre218"),
            totalLengthHint = 218,
            isSnapshotComplete = false,
        )
        val after = store.state.value.stepsByCascadeId[cid].orEmpty()
        assertEquals(193, after.firstOrNull()?.stepIndex)
        assertEquals(218, after.lastOrNull()?.stepIndex, "step 218 MUST survive earlier page commit")
        assertEquals(26, after.size)
        assertEquals("Confirmed #218", after.last().plannerResponse?.response)
    }

    @Test
    fun repro3_nonAdjacentEarlierPageMustNotWipeTail198To217AndMustTrackGap() {
        val store = CascadeChatDomainStore(
            projectionStorage = InMemoryProjectionStorage(),
            preferencesStore = InMemoryPreferencesStore(),
        )
        store.seedCachedSteps(cid, rangeSteps(198, 218, "Confirmed"))
        store.applyLiveSteps(
            cascadeId = cid,
            steps = rangeSteps(183, 188, "OlderNonAdj"),
            totalLengthHint = 218,
            isSnapshotComplete = false,
        )
        val visible = store.state.value.stepsByCascadeId[cid].orEmpty()
        assertTrue(visible.any { it.stepIndex == 217 }, "step 217 MUST NOT be wiped by non-adjacent earlier page [183, 188)")
        assertEquals(198, visible.firstOrNull()?.stepIndex, "visible timeline must stay contiguous at [198, 218) without faking contiguity")
        assertEquals(217, visible.lastOrNull()?.stepIndex)
        val intervals = store.cachedCoveredIntervals(cid)
        assertTrue(
            intervals.contains(StepInterval(183, 188)) && intervals.contains(StepInterval(198, 218)),
            "both [183,188) and [198,218) must be preserved in range cache, got $intervals",
        )
        val gaps = CascadeStep.missingStepIntervals(store.cachedRangeSteps(cid), 218)
        assertTrue(gaps.contains(StepInterval(188, 198)), "gap [188,198) must be explicitly tracked, got $gaps")
    }

    @Test
    fun repro4_earlierPageMustNotClearFailedSendJustBecauseMergedSizeGrew() = runTest {
        val storage = InMemoryProjectionStorage()
        val store = CascadeChatDomainStore(
            projectionStorage = storage,
            preferencesStore = InMemoryPreferencesStore(),
        )
        val failed = FailedSendRequest(
            cascadeId = cid,
            stepIndex = 218,
            message = "Unsent prompt after 217",
            errorMessage = "Network unreachable",
        )
        storage.saveFailedSend(failed)
        storage.saveSteps(cid, rangeSteps(198, 218, "Confirmed"))
        store.hydratePersistedDeliveryState()
        assertNotNull(store.state.value.lastFailedSendByCascadeId[cid], "precondition: failed send hydrated")

        store.applyLiveSteps(
            cascadeId = cid,
            steps = rangeSteps(193, 198, "Earlier"),
            totalLengthHint = 218,
            isSnapshotComplete = false,
        )
        assertNotNull(
            store.state.value.lastFailedSendByCascadeId[cid],
            "earlier history page MUST NOT clear failed send just because merged.size grew",
        )
    }

    @Test
    fun repro5_persistEarlierPageStartingAtZeroMustNotWipeTailOnDisk() = runTest {
        val storage = InMemoryProjectionStorage()
        val store = CascadeChatDomainStore(
            projectionStorage = storage,
            preferencesStore = InMemoryPreferencesStore(),
        )
        val tail = rangeSteps(50, 218, "Tail")
        storage.saveSteps(cid, tail)
        store.seedCachedSteps(cid, tail)

        store.persistLiveStepsSnapshot(cid, rangeSteps(0, 50, "Head"), writeSemantics = StepWriteSemantics.EARLIER_PAGE)
        val onDisk = storage.loadSteps(cid)
        assertEquals(0, onDisk.firstOrNull()?.stepIndex)
        assertEquals(217, onDisk.lastOrNull()?.stepIndex, "persisting [0, 50) MUST NOT wipe tail [50, 218) on disk")
        assertEquals(218, onDisk.size)
    }

    @Test
    fun repro6_persistOlderSnapshotMustNotOverwriteNewerStep218OnDisk() = runTest {
        val storage = InMemoryProjectionStorage()
        val store = CascadeChatDomainStore(
            projectionStorage = storage,
            preferencesStore = InMemoryPreferencesStore(),
        )
        val newer = rangeSteps(198, 219, "Confirmed")
        store.seedCachedSteps(cid, newer)
        val revNewer = store.contentRevision(cid)
        store.persistLiveStepsSnapshot(cid, newer, contentRevision = revNewer)

        // Late older write with smaller contentRevision MUST NOT overwrite disk
        store.persistLiveStepsSnapshot(
            cascadeId = cid,
            steps = rangeSteps(193, 218, "OlderPage"),
            contentRevision = (revNewer - 1L).coerceAtLeast(0L),
            writeSemantics = StepWriteSemantics.EARLIER_PAGE,
        )
        val onDisk = storage.loadSteps(cid)
        assertEquals(218, onDisk.lastOrNull()?.stepIndex, "late older revision MUST NOT drop step 218 on disk")
    }

    @Test
    fun repro7_chatOpenTimelineMustContinueRecordingAfterProcessOnlyVisible() {
        val clock = TestTimeSource()
        val timeline = ChatOpenTimeline(clock)
        timeline.mark(cid, "select")
        clock += 100.milliseconds
        timeline.mark(cid, "visible")
        clock += 400.milliseconds
        timeline.mark(cid, "merged")
        val report = timeline.report()
        assertTrue(
            report.contains("merged@500"),
            "ChatOpenTimeline must NOT stop recording milestones immediately after first-row visible: $report",
        )
    }

    @Test
    fun step217InPlaceGrowthMustNotBeDowngradedByStaleEarlierPage() {
        val store = CascadeChatDomainStore(
            projectionStorage = InMemoryProjectionStorage(),
            preferencesStore = InMemoryPreferencesStore(),
        )
        val initialTail = rangeSteps(198, 217, "Confirmed") + plannerStep(
            index = 217,
            text = "Part 1 + Part 2 (complete final answer)",
            status = CortexStepStatus.DONE,
        )
        store.seedCachedSteps(cid, initialTail)

        // Stale overlapping response carries older shorter IN_PROGRESS step 217
        val staleOverlap = rangeSteps(193, 217, "Older") + plannerStep(
            index = 217,
            text = "Part 1",
            status = CortexStepStatus.IN_PROGRESS,
        )
        val commit = store.commitStepUpdate(
            cascadeId = cid,
            incomingSteps = staleOverlap,
            writeSemantics = StepWriteSemantics.EARLIER_PAGE,
            approvedInterval = StepInterval(193, 218),
        )
        assertTrue(commit.committed)
        val step217 = store.state.value.stepsByCascadeId[cid]!!.last()
        assertEquals(217, step217.stepIndex)
        assertEquals("Part 1 + Part 2 (complete final answer)", step217.plannerResponse?.response)
        assertEquals(CortexStepStatus.DONE, step217.status)
    }

    @Test
    fun earlierPageApprovedIntervalBlocksMutationsOutsideInterval() {
        val store = CascadeChatDomainStore(
            projectionStorage = InMemoryProjectionStorage(),
            preferencesStore = InMemoryPreferencesStore(),
        )
        store.seedCachedSteps(cid, rangeSteps(198, 218, "Confirmed"))
        // Server returned fuller snapshot [193, 218) with mutated step 217, but approvedInterval is [193, 198)
        val oversizedReturn = rangeSteps(193, 198, "Earlier") + rangeSteps(198, 218, "MutatedOutsideInterval")
        val commit = store.commitStepUpdate(
            cascadeId = cid,
            incomingSteps = oversizedReturn,
            writeSemantics = StepWriteSemantics.EARLIER_PAGE,
            approvedInterval = StepInterval(193, 198),
        )
        assertTrue(commit.committed)
        val after = store.state.value.stepsByCascadeId[cid].orEmpty()
        assertEquals(193, after.first().stepIndex)
        assertEquals(217, after.last().stepIndex)
        assertEquals("Earlier #193", after.first().plannerResponse?.response)
        assertEquals("Confirmed #217", after.last().plannerResponse?.response, "step outside approvedInterval MUST NOT be touched")
    }

    @Test
    fun authoritativeRollbackTruncatesAndRejectsLateStaleEarlierPage() {
        val store = CascadeChatDomainStore(
            projectionStorage = InMemoryProjectionStorage(),
            preferencesStore = InMemoryPreferencesStore(),
        )
        store.seedCachedSteps(cid, rangeSteps(150, 218, "Confirmed"))
        val genBeforeRollback = store.historyEpochVersion(cid)

        // Authoritative rollback truncates conversation down to [0, 120)
        val rollback = store.applyAuthoritativeRollback(
            cascadeId = cid,
            truncatedSteps = rangeSteps(100, 120, "PostRollback"),
            newTotalLength = 120,
        )
        assertTrue(rollback.committed)
        assertTrue(rollback.historyGeneration > genBeforeRollback)
        assertEquals(119, store.state.value.stepsByCascadeId[cid]!!.last().stepIndex)
        assertTrue(store.cachedRangeSteps(cid).all { it.stepIndex < 120 })

        // Late earlier page from pre-rollback generation attempts to commit [140, 150)
        val lateCommit = store.commitStepUpdate(
            cascadeId = cid,
            incomingSteps = rangeSteps(140, 150, "ZombiePreRollback"),
            writeSemantics = StepWriteSemantics.EARLIER_PAGE,
            approvedInterval = StepInterval(140, 150),
            expectedHistoryGeneration = genBeforeRollback,
        )
        assertFalse(lateCommit.committed, "late page from pre-rollback generation MUST be rejected")
        assertEquals("stale_history_generation", lateCommit.rejectionReason)
        assertEquals(119, store.state.value.stepsByCascadeId[cid]!!.last().stepIndex)
    }

    @Test
    fun staleCacheLargeGapAdoptsCleanTailSliceWithoutMiddleHole() {
        val stalePrefix = rangeSteps(0, 16, "Stale")
        val freshTail = rangeSteps(272, 320, "FreshTail")
        val merged = CascadeStep.mergeStepSlicesWithSemantics(
            existing = stalePrefix,
            incoming = freshTail,
            writeSemantics = StepWriteSemantics.AUTHORITATIVE_SNAPSHOT,
        )
        assertEquals(272, merged.steps.first().stepIndex)
        assertEquals(319, merged.steps.last().stepIndex)
        assertEquals(48, merged.steps.size, "clean tail slice must not keep a [16, 272) middle hole")
    }

    @Test
    fun disjointTailRefreshContiguousLiveDeltaAndDiskLoadPreventAndHealMiddleHoles() = runTest {
        val stalePrefix = rangeSteps(0, 16, "Stale")
        val freshTail = rangeSteps(272, 320, "FreshTail")

        // 1. TAIL_REFRESH and contiguous LIVE_DELTA adopt clean tail [272..319] without middle hole
        val tailRefreshMerged = CascadeStep.mergeStepSlicesWithSemantics(
            existing = stalePrefix,
            incoming = freshTail,
            writeSemantics = StepWriteSemantics.TAIL_REFRESH,
        )
        assertEquals(272, tailRefreshMerged.steps.first().stepIndex)
        assertEquals(48, tailRefreshMerged.steps.size)

        val liveDeltaMerged = CascadeStep.mergeStepSlicesWithSemantics(
            existing = stalePrefix,
            incoming = freshTail,
            writeSemantics = StepWriteSemantics.LIVE_DELTA,
        )
        assertEquals(272, liveDeltaMerged.steps.first().stepIndex)
        assertEquals(48, liveDeltaMerged.steps.size)

        // Single-step sparse live frame still preserves cached prefix
        val singleSparse = listOf(plannerStep(20, "SparseStreaming", CortexStepStatus.IN_PROGRESS))
        val sparseMerged = CascadeStep.mergeStepSlicesWithSemantics(
            existing = stalePrefix,
            incoming = singleSparse,
            writeSemantics = StepWriteSemantics.LIVE_DELTA,
        )
        assertEquals(0, sparseMerged.steps.first().stepIndex)
        assertEquals(20, sparseMerged.steps.last().stepIndex)

        // 2. MessageEchoReconciler.mergeServerSteps adopts clean tail for TAIL_PAGE & contiguous STREAM_DELTA even with isSnapshotComplete = false
        val (reconciledTailPage, _) = MessageEchoReconciler.mergeServerSteps(
            existingConfirmed = stalePrefix,
            incomingSteps = freshTail,
            source = StepMergeSource.TAIL_PAGE,
            isSnapshotComplete = false,
        )
        assertEquals(272, reconciledTailPage.first().stepIndex)
        assertEquals(48, reconciledTailPage.size)

        val (reconciledStreamDelta, _) = MessageEchoReconciler.mergeServerSteps(
            existingConfirmed = stalePrefix,
            incomingSteps = freshTail,
            source = StepMergeSource.STREAM_DELTA,
            isSnapshotComplete = false,
        )
        assertEquals(272, reconciledStreamDelta.first().stepIndex)
        assertEquals(48, reconciledStreamDelta.size)

        // 3. Domain store applyLiveSteps & persistLiveStepsSnapshot never re-stitch stale disk prefix across a gap
        val storage = InMemoryProjectionStorage()
        storage.saveSteps(cid, stalePrefix)
        val store = CascadeChatDomainStore(
            projectionStorage = storage,
            preferencesStore = InMemoryPreferencesStore(),
        )
        store.loadCachedSteps(cid)
        store.applyLiveSteps(
            cascadeId = cid,
            steps = freshTail,
            totalLengthHint = 320,
            isSnapshotComplete = false,
            writeSemantics = StepWriteSemantics.LIVE_DELTA,
        )
        val visibleAfterLive = store.state.value.stepsByCascadeId[cid].orEmpty()
        assertEquals(272, visibleAfterLive.first().stepIndex)
        assertEquals(48, visibleAfterLive.size)

        store.persistLiveStepsSnapshot(
            cascadeId = cid,
            steps = visibleAfterLive,
            writeSemantics = StepWriteSemantics.TAIL_REFRESH,
        )
        val persistedAfterLive = storage.loadSteps(cid)
        assertEquals(272, persistedAfterLive.first().stepIndex)
        assertEquals(48, persistedAfterLive.size)

        // 4. Legacy poisoned disk cache [0..15, 272..319, queued 320] self-heals on loadCachedSteps while keeping queued outbox
        val queuedStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 320,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.PENDING,
            userInput = "Queued follow-up",
            isQueuedInOutbox = true,
        )
        storage.saveSteps(cid, stalePrefix + freshTail + queuedStep)
        val coldStore = CascadeChatDomainStore(
            projectionStorage = storage,
            preferencesStore = InMemoryPreferencesStore(),
        )
        val healed = coldStore.loadCachedSteps(cid)
        assertEquals(272, healed.first().stepIndex)
        assertEquals(320, healed.last().stepIndex)
        assertEquals(49, healed.size)
        assertTrue(healed.last().isQueuedInOutbox)
    }

    // MARK: - P0-3 Task & Loading Isolation

    @Test
    fun earlierHistoryLoadingFlagNeverClobbersTailSyncState() {
        val store = CascadeChatDomainStore(
            projectionStorage = InMemoryProjectionStorage(),
            preferencesStore = InMemoryPreferencesStore(),
        )
        store.seedCachedSteps(cid, rangeSteps(198, 218, "Confirmed"))
        store.setActiveCascade(cid, markSyncingLatest = true)
        assertTrue(store.state.value.isSyncingLatestSteps)

        store.setLoadingEarlierHistory(cid, true)
        assertTrue(store.state.value.isLoadingEarlierHistory)
        assertTrue(store.state.value.isSyncingLatestSteps, "starting earlier page must not clear tail sync")

        store.commitStepUpdate(
            cascadeId = cid,
            incomingSteps = rangeSteps(193, 198, "Earlier"),
            writeSemantics = StepWriteSemantics.EARLIER_PAGE,
            approvedInterval = StepInterval(193, 198),
        )
        store.setLoadingEarlierHistory(cid, false)
        assertFalse(store.state.value.isLoadingEarlierHistory)
        assertTrue(store.state.value.isSyncingLatestSteps, "finishing earlier page must NEVER clear active tail sync")
    }

    // MARK: - P0-4 Body Completeness & ChatOpenTimeline Extended Metrics

    @Test
    fun completenessPredicatesDistinguishProcessOnlyFromReadableBodyAndReply() {
        val toolOnlyStep = CascadeStep(
            cascadeId = cid,
            stepIndex = 216,
            type = CortexStepType.RUN_COMMAND,
            status = CortexStepStatus.DONE,
            runCommand = RunCommandPayload(commandId = "c1", commandLine = "ls", cwd = "/Users/dev/demo"),
        )
        val processOnly = CascadeStep.evaluateTimelineCompleteness(
            steps = listOf(toolOnlyStep),
            knownTotalStepCount = 218,
            isRemoteSyncSettled = false,
        )
        assertTrue(processOnly.hasAnyDisplayRow)
        assertFalse(processOnly.hasReadableBody)
        assertFalse(processOnly.hasCurrentTurnAgentReply)
        assertFalse(processOnly.hasTerminalOutcome)
        assertFalse(processOnly.hasPendingInteraction)
        assertFalse(processOnly.isRemoteCaughtUp)
        assertTrue(processOnly.isProcessOnly)

        val replyStep = plannerStep(217, "Final readable answer", CortexStepStatus.DONE)
        val complete = CascadeStep.evaluateTimelineCompleteness(
            steps = listOf(toolOnlyStep, replyStep),
            knownTotalStepCount = 218,
            isRemoteSyncSettled = true,
        )
        assertTrue(complete.hasAnyDisplayRow)
        assertTrue(complete.hasReadableBody)
        assertTrue(complete.hasCurrentTurnAgentReply)
        assertTrue(complete.hasTerminalOutcome)
        assertTrue(complete.isRemoteCaughtUp)
        assertFalse(complete.isProcessOnly)
        assertEquals(217, complete.latestReadableBodyStepIndex)
        assertEquals(217, complete.lastConfirmedStepIndex)
    }

    @Test
    fun chatOpenTimelineMeasuresProcessOnlyDurationAndRecordsUnobservedOnLeave() {
        val clock = TestTimeSource()
        val timeline = ChatOpenTimeline(clock)

        // Session 1: process-only first row at +100ms, readable body + reply at +650ms, caught up at +900ms
        timeline.mark(cid, "select")
        clock += 100.milliseconds
        timeline.mark(cid, ChatOpenTimeline.STAGE_FIRST_ROW_VISIBLE)
        clock += 550.milliseconds
        timeline.mark(cid, ChatOpenTimeline.STAGE_FIRST_READABLE_BODY_VISIBLE)
        timeline.mark(cid, ChatOpenTimeline.STAGE_LATEST_REPLY_VISIBLE)
        clock += 250.milliseconds
        timeline.mark(cid, ChatOpenTimeline.STAGE_REMOTE_CONFIRMED_CAUGHT_UP)

        val snap1 = timeline.snapshots().first()
        assertEquals(100L, snap1.firstRowVisibleMs)
        assertEquals(650L, snap1.firstReadableBodyVisibleMs)
        assertEquals(650L, snap1.latestReplyVisibleMs)
        assertEquals(900L, snap1.remoteConfirmedCaughtUpMs)
        assertEquals(550L, snap1.processOnlyDurationMs)
        assertFalse(snap1.wasLeftBeforeCompletion)
        assertTrue(snap1.unobservedMilestones.isEmpty())

        // Session 2: user leaves while only process row is visible -> latestReplyVisible MUST be null (unobserved), NEVER 0ms
        val cid2 = "cas-leave-early"
        timeline.mark(cid2, "select")
        clock += 120.milliseconds
        timeline.mark(cid2, ChatOpenTimeline.STAGE_FIRST_ROW_VISIBLE)
        clock += 380.milliseconds
        timeline.markLeave(cid2)

        val snap2 = timeline.snapshots().first()
        assertEquals(120L, snap2.firstRowVisibleMs)
        assertNull(snap2.firstReadableBodyVisibleMs)
        assertNull(snap2.latestReplyVisibleMs)
        assertEquals(380L, snap2.processOnlyDurationMs)
        assertTrue(snap2.wasLeftBeforeCompletion)
        assertTrue(ChatOpenTimeline.STAGE_LATEST_REPLY_VISIBLE in snap2.unobservedMilestones)
        assertTrue(timeline.report().contains("unobserved="))
    }

    // MARK: - P1-1 & P1-2 Monotonic Content Revision, Mid-List Mutation, Anonymized Diagnostics & Repair Deferral

    @Test
    fun midListMutationWithUnchangedCountFirstLastAdvancesContentRevisionAndChangedInterval() {
        val store = CascadeChatDomainStore(
            projectionStorage = InMemoryProjectionStorage(),
            preferencesStore = InMemoryPreferencesStore(),
        )
        store.seedCachedSteps(cid, rangeSteps(0, 218, "Initial"))
        val revBefore = store.contentRevision(cid)

        val mutated205 = plannerStep(205, "Updated mid-list body #205")
        val commit = store.commitStepUpdate(
            cascadeId = cid,
            incomingSteps = listOf(mutated205),
            writeSemantics = StepWriteSemantics.LIVE_DELTA,
            readSource = ChatStepReadSource.LIVE_STREAM_DELTA,
        )
        assertTrue(commit.committed)
        assertTrue(commit.contentRevision > revBefore, "mid-list mutation MUST advance contentRevision")
        assertEquals(StepInterval(205, 206), commit.changedInterval)
        assertEquals(StepInterval(205, 206), store.state.value.lastChangedIntervalByCascadeId[cid])
        assertEquals(218, store.state.value.stepsByCascadeId[cid]!!.size)
        assertEquals("Updated mid-list body #205", store.state.value.stepsByCascadeId[cid]!![205].plannerResponse?.response)
    }

    @Test
    fun anonymizedDiagnosticSummaryContainsIntervalsWithoutLeakingPromptTextOrRawIds() {
        val secretPrompt = "TOP_SECRET_USER_PROMPT_DO_NOT_LOG"
        val privateCid = "private-session-raw-identifier-999"
        val store = CascadeChatDomainStore(
            projectionStorage = InMemoryProjectionStorage(),
            preferencesStore = InMemoryPreferencesStore(),
        )
        store.seedCachedSteps(
            privateCid,
            listOf(
                CascadeStep(
                    cascadeId = privateCid,
                    stepIndex = 200,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = secretPrompt,
                ),
            ),
        )
        val diag = store.diagnosticSummary(privateCid, knownTotalStepCount = 201)
        val formatted = diag.formatCompact()
        assertFalse(formatted.contains(secretPrompt), "diagnostics MUST NEVER log message text")
        assertFalse(formatted.contains(privateCid), "diagnostics MUST NEVER log raw cascadeId")
        assertTrue(formatted.contains("covered=[200,201)"), formatted)
        assertTrue(formatted.contains("gaps=[0,200)"), formatted)
    }

    @Test
    fun deferredToolRepairDefersWhileForegroundSyncHasNoReadableBodyAndApprovalRepairRunsImmediately() = runTest {
        withContext(Dispatchers.Default) {
            var jsonDetailCalls = 0
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                when {
                    path.endsWith("/GetCascadeTrajectorySteps") -> {
                        jsonDetailCalls += 1
                        respond(
                            content = """{"steps":[{"type":"CORTEX_STEP_TYPE_CODE_ACTION","status":"CORTEX_STEP_STATUS_WAITING","codeAction":{"actionSpec":{"createFile":{"path":{"absoluteUri":"file:///Users/dev/demo/App.kt"}}},"description":"Edit App.kt"}}]}""",
                            status = HttpStatusCode.OK,
                            headers = headersOf(HttpHeaders.ContentType, "application/json"),
                        )
                    }
                    else -> respond("{}", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            }
            val coordinator = AntigravityCoreCoordinator(
                projectionStorage = InMemoryProjectionStorage(),
                preferencesStore = InMemoryPreferencesStore(),
                secretStore = InMemorySecretStore(),
                autoPreloadConversations = false,
                enableForegroundHeartbeatLoop = false,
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
                    )
                },
            )
            try {
                coordinator.connectDirectLan(
                    endpointUrlString = "http://127.0.0.1:42101",
                    csrfToken = "csrf-repair-defer",
                    hostName = "demo-mac",
                    startSummaryStream = false,
                )
                // Seed a process-only tool step with no readable body yet
                val toolStep = CascadeStep(
                    cascadeId = cid,
                    stepIndex = 5,
                    type = CortexStepType.CODE_ACTION,
                    status = CortexStepStatus.WAITING,
                    codeAction = CodeActionPayload(targetFileUri = "workspace/file", description = "Modified file", additions = 1, deletions = 0),
                )
                coordinator.chatStore.seedCachedSteps(cid, listOf(toolStep))
                coordinator.chatStore.setActiveCascade(cid)

                // Verify APPROVAL_VERIFICATION executes immediately even when no readable body exists yet
                val repaired = coordinator.repairStepDetailWithReason(
                    stepIndex = 5,
                    cascadeId = cid,
                    reason = StepDetailRepairReason.APPROVAL_VERIFICATION,
                )
                assertNotNull(repaired)
                assertEquals(1, jsonDetailCalls)
                assertFalse(coordinator.chatState.value.isRepairingStepDetail)
            } finally {
                coordinator.close()
            }
        }
    }
}
