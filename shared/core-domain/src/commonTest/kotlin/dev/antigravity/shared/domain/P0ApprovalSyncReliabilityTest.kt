package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.RunCommandInteractionSpec
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.protocol.AntigravityRpcError
import dev.antigravity.shared.protocol.HostBusinessSyncState
import dev.antigravity.shared.protocol.HostSyncHealthTracker
import dev.antigravity.shared.protocol.HostTransportState
import dev.antigravity.shared.protocol.ProtocolCompatibilityEngine
import dev.antigravity.shared.protocol.RequestPurpose
import dev.antigravity.shared.protocol.TargetContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class P0ApprovalSyncReliabilityTest {

    private fun makeSummary(
        cascadeId: String,
        hostId: String = "host-a",
        hostName: String = "Dev Mac A",
        status: CortexStepStatus = CortexStepStatus.IN_PROGRESS,
        stepCount: Int = 110,
        updatedAtMs: Long = 1_700_000_000_000L,
        pendingTitle: String? = null,
        pendingWaitingSteps: List<CascadeStep> = emptyList(),
        isUnread: Boolean = false,
    ): CascadeSummary = CascadeSummary(
        cascadeId = cascadeId,
        title = "Sample Task $cascadeId",
        projectSlug = "sample-svc",
        workspaceUri = "file:///Users/dev/sample-svc",
        branchName = "main",
        status = status,
        stepCount = stepCount,
        currentStepIndex = maxOf(1, stepCount),
        totalSteps = maxOf(1, stepCount),
        updatedAtEpochMs = updatedAtMs,
        statusSubtitle = if (status == CortexStepStatus.IN_PROGRESS) "Running · Step $stepCount" else "$stepCount steps",
        isUnread = isUnread,
        originInstanceUuid = hostId,
        originHostName = hostName,
        pendingInteractionTitle = pendingTitle,
        pendingWaitingSteps = pendingWaitingSteps,
        hasResolvedTitle = true,
    )

    private fun makeWaitingStep(
        cascadeId: String,
        stepIndex: Int,
        commandLine: String = "gradle test",
        isSubagent: Boolean = false,
        subagentCascadeId: String? = null,
    ): CascadeStep = CascadeStep(
        cascadeId = cascadeId,
        stepIndex = stepIndex,
        type = CortexStepType.RUN_COMMAND,
        status = CortexStepStatus.WAITING,
        runCommand = RunCommandPayload(
            commandId = "cmd-$stepIndex",
            commandLine = commandLine,
            proposedCommandLine = commandLine,
            cwd = "~/sample-svc",
        ),
        requestedInteraction = RequestedInteraction(
            kind = RequestedInteraction.MemberKind.RUN_COMMAND,
            runCommand = RunCommandInteractionSpec(
                proposedCommandLine = commandLine,
                cwd = "~/sample-svc",
            ),
            rawMemberKey = "runCommand",
        ),
        sourceCascadeId = if (isSubagent) (subagentCascadeId ?: "$cascadeId-sub-1") else null,
        sourceStepIndex = if (isSubagent) stepIndex else null,
        subagentRole = if (isSubagent) "Test Runner" else null,
    )

    private fun makeDoneStep(
        cascadeId: String,
        stepIndex: Int,
        type: CortexStepType = CortexStepType.PLANNER_RESPONSE,
    ): CascadeStep = CascadeStep(
        cascadeId = cascadeId,
        stepIndex = stepIndex,
        type = type,
        status = CortexStepStatus.DONE,
        plannerResponse = if (type == CortexStepType.PLANNER_RESPONSE) PlannerResponsePayload(response = "Done") else null,
    )

    @Test
    fun originalIncidentRepro_hostBHealthyDoesNotMaskHostA_andBoundedCatchUpFindsStep121() {
        var nowMs = 1_700_000_000_000L
        val healthTracker = HostSyncHealthTracker(clockMs = { nowMs })
        val approvalCoordinator = ApprovalSyncCoordinator(clockMs = { nowMs })
        val cid = "cas-incident-122"

        // Seed stale phone state (stepCount = 110, localMax = 109) on Host A
        approvalCoordinator.onStepPageReceived(
            hostId = "host-a",
            cascadeId = cid,
            steps = listOf(makeDoneStep(cid, 109)),
            coveredStartIndex = 100,
            coveredEndExclusive = 110,
            totalStepCount = 110,
            nowMs = nowMs - 469_000L,
        )
        healthTracker.recordSyncFailure("host-a", reason = "tunnel-unavailable", isTunnelUnavailable = true)
        healthTracker.recordHostListOnlineHint("host-a")

        // Host B has healthy heartbeat + push stream
        healthTracker.recordHeartbeatProbeSuccess("host-b", nowMs = nowMs)
        healthTracker.recordStreamFrame("host-b", hasBusinessPayload = true, nowMs = nowMs)
        assertEquals(HostBusinessSyncState.FRESH, healthTracker.snapshot("host-b").syncState)

        // 1. Host B online must NOT mask Host A sync problem
        val hostABefore = healthTracker.evaluateStaleness("host-a", hasRunningConversations = true, nowMs = nowMs)
        assertNotEquals(HostBusinessSyncState.FRESH, hostABefore.syncState)

        // Foreground resume after Desktop advanced to stepCount = 122 while still reporting RUNNING
        approvalCoordinator.markHostCatchUpDebt("host-a", reason = "app-background", nowMs = nowMs)
        nowMs += 5_000L
        val runningAt122 = makeSummary(cid, hostId = "host-a", status = CortexStepStatus.IN_PROGRESS, stepCount = 122, updatedAtMs = nowMs)
        approvalCoordinator.onSummaryBatchReceived("host-a", listOf(runningAt122), source = ApprovalDiscoverySource.SUMMARY_RPC, nowMs = nowMs)

        // 2 & 3. Plan bounded catch-up without opening the chat (activeCascadeId = null)
        val plan = approvalCoordinator.planBoundedCatchUp(
            hostId = "host-a",
            activeCascadeId = null,
            summaries = listOf(runningAt122),
            reason = CatchUpReason.FOREGROUND_RECOVERY,
            nowMs = nowMs,
        )
        assertEquals(1, plan.size)
        assertEquals(cid, plan[0].cascadeId)
        assertEquals(108, plan[0].fetchStartIndex, "Must fetch bounded delta [108, 122), never offset=0")
        assertEquals(14, plan[0].fetchCount)

        // 4 & 5. Bounded delta returns Step 121 = WAITING -> projected onto Home approval list
        val step121 = makeWaitingStep(cid, stepIndex = 121, commandLine = "pytest -q")
        approvalCoordinator.onStepPageReceived(
            hostId = "host-a",
            cascadeId = cid,
            steps = listOf(step121),
            coveredStartIndex = 108,
            coveredEndExclusive = 122,
            totalStepCount = 122,
            nowMs = nowMs,
        )
        val projected = approvalCoordinator.projectSummaryWithTrackedApprovals(runningAt122, hostId = "host-a")
        assertEquals(CortexStepStatus.WAITING, projected.status)
        assertEquals("pytest -q", projected.pendingInteractionTitle)
        assertEquals(listOf(cid), approvalCoordinator.waitingApprovalSummaries(listOf(projected)).map { it.cascadeId })
    }

    @Test
    fun oneFailedConversationDoesNotRequeueSixFreshTails() {
        val now = 1_700_000_000_000L
        val coordinator = ApprovalSyncCoordinator(clockMs = { now })
        val running = (1..7).map { makeSummary("task-$it", stepCount = 40) }
        coordinator.onSummaryBatchReceived("host-a", running)
        coordinator.markHostCatchUpDebt("host-a", "disconnect")
        val first = coordinator.planBoundedCatchUp("host-a", null, running, CatchUpReason.STREAM_RECONNECT)
        assertEquals(6, first.size)
        coordinator.recordCatchUpOutcome("host-a", "task-7", succeeded = false)
        first.forEach { item ->
            val id = item.cascadeId
            coordinator.onStepPageReceived("host-a", id, listOf(makeDoneStep(id, 39)), 16, 40, 40)
            coordinator.recordCatchUpOutcome("host-a", id, succeeded = true)
        }
        fun plan(rows: List<CascadeSummary>, delay: Long = 500) =
            coordinator.planBoundedCatchUp("host-a", null, rows, CatchUpReason.RUNNING_STEP_DELTA, nowMs = now + delay)
                .map { it.cascadeId }
        assertTrue(plan(running).isEmpty())
        assertEquals(listOf("task-1"), plan(running.drop(1) + running.first().copy(stepCount = 41)))
        assertEquals(listOf("task-2"), plan(running.drop(2) + running[1].copy(status = CortexStepStatus.WAITING)))
        assertEquals(listOf("task-7"), plan(running.takeLast(1), 20_000))
        assertEquals(6, plan(running, 31_000).size)
    }

    @Test
    fun jetboxOwnsDiscoveryAndOnlyRechecksTheDisappearingApproval() {
        val start = 1_700_000_000_000L
        val sync = ApprovalSyncCoordinator(clockMs = { start })
        val host = "host-a"
        sync.hasApprovalPush = { it == host }
        val item = makeWaitingStep("task-a", 3)
        val running = makeSummary("task-a", stepCount = 4)
        val waiting = running.copy(status = CortexStepStatus.WAITING, pendingWaitingSteps = listOf(item))
        val other = makeSummary("task-b", stepCount = 200)
        fun emit(row: CascadeSummary, ms: Long) = sync.onSummaryBatchReceived(
            host, listOf(row), source = ApprovalDiscoverySource.SUMMARY_STREAM, nowMs = start + ms,
        )
        fun plan(row: CascadeSummary, ms: Long) = sync.planBoundedCatchUp(
            host, other.cascadeId, listOf(row, other), nowMs = start + ms,
        )
        emit(other, 0)
        emit(waiting, 100)
        emit(waiting, 200)
        assertEquals(1, sync.activePendingApprovals(host).size)
        assertTrue(plan(waiting, 40_000).isEmpty(), "No age-based read for a complete pushed approval or running sibling")
        assertTrue(sync.planBoundedCatchUp(host, null, listOf(other), CatchUpReason.RUNNING_STEP_DELTA).isEmpty())
        val verify = mutableListOf<String>()
        sync.onImmediateVerificationNeeded = { verify.add(it) }
        emit(running, 40_100)
        assertEquals(listOf(host), verify)
        assertTrue(sync.hasPendingApproval(running.cascadeId, host), "An omitted field alone must not clear an approval")
        val check = plan(running, 40_101).single()
        assertEquals(running.cascadeId, check.cascadeId)
        assertEquals(3, check.targetApprovalStepIndex)
        sync.onStepPageReceived(host, running.cascadeId, listOf(makeDoneStep("task-a", 3)), 3, 4, 4, nowMs = start + 40_110)
        assertFalse(sync.hasPendingApproval(running.cascadeId, host))
        assertTrue(plan(running, 90_000).isEmpty())
        assertNull(sync.nextQuietTail(host, listOf(running), start + 90_000))
        sync.hasApprovalPush = { false }
        assertNotNull(sync.nextQuietTail(host, listOf(running), start + 90_000))
    }

    @Test
    fun jetboxCoverageIsScopedAndIncompleteApprovalsCanStillFetch() {
        val sync = ApprovalSyncCoordinator()
        sync.hasApprovalPush = { it == "host-a" }
        val a = makeSummary("task-a", stepCount = 9)
        val b = makeSummary("task-b", hostId = "host-b", stepCount = 11)
        val rows = listOf(a, b)
        assertTrue(sync.planBoundedCatchUp("host-a", null, rows).isEmpty())
        assertEquals("task-b", sync.planBoundedCatchUp("host-b", null, rows).single().cascadeId)
        val incomplete = a.copy(status = CortexStepStatus.WAITING)
        assertEquals("task-a", sync.planBoundedCatchUp("host-a", null, listOf(incomplete)).single().cascadeId)
        assertTrue(sync.planBoundedCatchUp("host-a", null, rows, CatchUpReason.FOREGROUND_RECOVERY).isEmpty())
        assertTrue(sync.planBoundedCatchUp("host-a", null, rows, CatchUpReason.STREAM_RECONNECT).isNotEmpty())
        val cold = makeSummary("never-opened", stepCount = 800)
        sync.onSummaryBatchReceived("host-a", listOf(cold), source = ApprovalDiscoverySource.SUMMARY_STREAM)
        assertNull(sync.nextQuietTail("host-a", listOf(cold)))
        sync.hasApprovalPush = { false }
        sync.markHostCatchUpDebt("host-a", "stream-error")
        val fallback = assertNotNull(sync.nextQuietTail("host-a", listOf(cold)))
        assertEquals(798, fallback.fetchStartIndex)
        assertEquals(2, fallback.fetchCount)
    }

    @Test
    fun sameLengthApprovalChecksFollowOneHintThenRotateWithoutHostDebt() {
        val start = 1_700_000_000_000L
        val coordinator = ApprovalSyncCoordinator(clockMs = { start })
        val rows = (1..6).map { makeSummary("task-$it", stepCount = 40) }
        coordinator.onSummaryBatchReceived("host-a", rows)
        fun verified(cid: String, time: Long) {
            coordinator.onStepPageReceived("host-a", cid, listOf(makeDoneStep(cid, 39)), 16, 40, 40, nowMs = time)
        }
        rows.forEach { verified(it.cascadeId, start) }
        fun due(ms: Long) = coordinator.nextQuietTail("host-a", rows, start + ms)
        coordinator.recordCatchUpOutcome("host-a", "failed-sibling", succeeded = false)
        coordinator.onSummaryBatchReceived("host-a", rows, nowMs = start + 2_000)
        assertNull(due(2_000), "A batch refresh must not invalidate all tails")
        val target = rows[4]
        coordinator.onSummaryBatchReceived("host-a", listOf(target), nowMs = start + 2_001)
        val probe = assertNotNull(due(2_002))
        assertEquals(target.cascadeId, probe.cascadeId)
        assertEquals(38, probe.fetchStartIndex)
        assertEquals(2, probe.fetchCount)
        assertNull(coordinator.nextQuietTail("host-b", rows, start + 8_000))
        coordinator.recordQuietTailCheck(probe, start + 2_002)
        verified(target.cascadeId, start + 2_100)
        coordinator.onSummaryBatchReceived("host-a", listOf(target), nowMs = start + 4_000)
        assertNull(due(4_500), "Repeated hints must not defeat the per-conversation cooldown")
        val visited = mutableSetOf<String>()
        for (tick in 6L..11L) {
            val item = assertNotNull(due(tick * 1000))
            assertTrue(visited.add(item.cascadeId))
            coordinator.recordQuietTailCheck(item, start + tick * 1000)
            verified(item.cascadeId, start + tick * 1000 + 50)
        }
        assertEquals(6, visited.size)
    }

    @Test
    fun unchangedTailBacksOffUntilProgressOrAFocusedUpdate() {
        val start = 1_700_000_000_000L
        val coordinator = ApprovalSyncCoordinator(clockMs = { start })
        val row = makeSummary("task", stepCount = 40)
        coordinator.onSummaryBatchReceived("host-a", listOf(row))
        fun verify(count: Int, ms: Long) {
            coordinator.onStepPageReceived(
                "host-a", "task", listOf(makeDoneStep("task", count - 1)), count - 2, count, count, nowMs = start + ms,
            )
        }
        fun due(ms: Long, summary: CascadeSummary = row) =
            coordinator.nextQuietTail("host-a", listOf(summary), start + ms)
        verify(40, 0)
        assertNull(due(5_999))
        coordinator.recordQuietTailCheck(assertNotNull(due(6_000)), start + 6_000)
        verify(40, 6_100)
        assertNull(due(18_099))
        assertNotNull(due(18_100))
        val advanced = row.copy(stepCount = 41)
        coordinator.onSummaryBatchReceived("host-a", listOf(advanced), nowMs = start + 18_200)
        verify(41, 18_300)
        assertNull(due(24_299, advanced))
        assertNotNull(due(24_300, advanced))
    }

    @Test
    fun quietTailChecksExcludeIneligibleAndAlreadyCoveredApprovals() {
        val now = 1_700_000_000_000L
        val coordinator = ApprovalSyncCoordinator(clockMs = { now })
        val row = makeSummary("task", stepCount = 40)
        fun due(s: CascadeSummary) = coordinator.nextQuietTail("host-a", listOf(s), now + 7_000)
        coordinator.onSummaryBatchReceived("host-a", listOf(row))
        assertNull(due(row))
        coordinator.onStepPageReceived("host-a", "task", listOf(makeDoneStep("task", 39)), 16, 40, 40)
        assertNotNull(due(row))
        assertNull(due(row.copy(isArchived = true)))
        assertNull(due(row.copy(isCloud = true)))
        assertNull(due(row.copy(stepCount = 41)))
        assertNull(due(row.copy(status = CortexStepStatus.DONE)))
        coordinator.recordCatchUpOutcome("host-a", "task", succeeded = false)
        assertNull(due(row))
        coordinator.onStepPageReceived("host-a", "task", listOf(makeWaitingStep("task", 39)), 38, 40, 40)
        assertNull(due(row))
    }

    @Test
    fun t03_unchangedStepCountMutatingToWaitingIsScheduledAfter30s() {
        var nowMs = 1_700_000_000_000L
        val coordinator = ApprovalSyncCoordinator(clockMs = { nowMs })
        val cid = "cas-t03"
        val summary = makeSummary(cid, hostId = "host-a", status = CortexStepStatus.IN_PROGRESS, stepCount = 40, updatedAtMs = nowMs)
        coordinator.onSummaryBatchReceived("host-a", listOf(summary), nowMs = nowMs)
        coordinator.onStepPageReceived("host-a", cid, listOf(makeDoneStep(cid, 39)), 30, 40, 40, nowMs = nowMs)

        assertTrue(coordinator.planBoundedCatchUp("host-a", cid, listOf(summary), nowMs = nowMs + 5_000).isEmpty())
        assertEquals(1, coordinator.planBoundedCatchUp("host-a", cid, listOf(summary.copy(stepCount = 41)), nowMs = nowMs + 6_000).size)
        assertEquals(1, coordinator.planBoundedCatchUp("host-a", cid, listOf(summary), nowMs = nowMs + 16_000).size)
        nowMs += 35_000L
        val plan = coordinator.planBoundedCatchUp("host-a", activeCascadeId = null, summaries = listOf(summary), nowMs = nowMs)
        assertEquals(1, plan.size)
        assertEquals(CatchUpReason.RUNNING_STALE_CHECK, plan[0].reason)
        assertTrue(plan[0].fetchStartIndex > 0)
    }

    @Test
    fun t09_t20_rapidHostSwitchAndGenerationIsolationPreventContamination() {
        var nowMs = 1_700_000_000_000L
        val tracker = HostSyncHealthTracker(clockMs = { nowMs })
        val coordinator = ApprovalSyncCoordinator(clockMs = { nowMs })

        val genA1 = tracker.advanceGeneration("host-a")
        val genB1 = tracker.advanceGeneration("host-b")
        val genA2 = tracker.advanceGeneration("host-a")

        val staleCtx = TargetContext(hostId = "host-a", generation = genA1, requestPurpose = RequestPurpose.SUMMARY_SYNC)
        assertFalse(staleCtx.matchesTarget("host-a", genA2))
        tracker.recordTargetRpcSuccess(staleCtx, nowMs = nowMs)
        assertNull(tracker.snapshot("host-a").lastTargetRpcSuccessAt)

        coordinator.onStepPageReceived("host-a", "cas-a", listOf(makeWaitingStep("cas-a", 8)), 0, 9, 9, generation = genA2, nowMs = nowMs)
        val rec = coordinator.activePendingApprovals(hostId = "host-a").first()
        assertTrue(coordinator.activePendingApprovals(hostId = "host-b").isEmpty())

        assertTrue(coordinator.beginSubmission(rec.identity, activeHostId = "host-b", currentGeneration = genB1) is ApprovalSubmissionGuardResult.HostMismatch)
        assertTrue(coordinator.beginSubmission(rec.identity, activeHostId = "host-a", currentGeneration = genA1) is ApprovalSubmissionGuardResult.HostMismatch)
    }

    @Test
    fun t10_t11_t12_t24_antiOverwriteProtectsKnownApprovalsAgainstRunningSummariesPartialPagesAndOffTail() {
        val nowMs = 1_700_000_000_000L
        val coordinator = ApprovalSyncCoordinator(clockMs = { nowMs })
        val cid = "cas-anti-overwrite"
        val ws50 = makeWaitingStep(cid, stepIndex = 50, commandLine = "make check")
        coordinator.onStepPageReceived("host-a", cid, listOf(ws50), 45, 51, 51, nowMs = nowMs)

        // T10: Ordinary RUNNING summary with empty waiting list MUST NOT clear approval
        val runningSummary = makeSummary(cid, hostId = "host-a", status = CortexStepStatus.IN_PROGRESS, stepCount = 51, updatedAtMs = nowMs + 1_000L)
        coordinator.onSummaryBatchReceived("host-a", listOf(runningSummary), nowMs = nowMs + 1_000L)
        assertTrue(coordinator.hasPendingApproval(cid, hostId = "host-a"))
        assertEquals(CortexStepStatus.WAITING, coordinator.projectSummaryWithTrackedApprovals(runningSummary, "host-a").status)

        // T11: Historical page [0..20) with no WAITING steps MUST NOT clear step 50
        val hist = (0 until 20).map { makeDoneStep(cid, it) }
        coordinator.onStepPageReceived("host-a", cid, hist, 0, 20, 51, isSnapshotComplete = false, nowMs = nowMs + 2_000L)
        assertTrue(coordinator.hasPendingApproval(cid, hostId = "host-a"))

        // T24: Tail page [80..100) not covering step 50 retains it as staleUnverified & plans targeted verify [48..54)
        val tail = (80 until 100).map { makeDoneStep(cid, it, type = CortexStepType.VIEW_FILE) }
        coordinator.onStepPageReceived("host-a", cid, tail, 80, 100, 100, isSnapshotComplete = false, nowMs = nowMs + 3_000L)
        val retained = coordinator.activePendingApprovals(hostId = "host-a", cascadeId = cid).single()
        assertTrue(retained.isStaleUnverified)
        val plan = coordinator.planBoundedCatchUp("host-a", null, listOf(makeSummary(cid, "host-a", stepCount = 100)), nowMs = nowMs + 4_000L)
        assertEquals(CatchUpReason.OFF_TAIL_APPROVAL_VERIFY, plan.first().reason)
        assertEquals(48, plan.first().fetchStartIndex)
        assertEquals(50, plan.first().targetApprovalStepIndex)

        // T12: Empty summary batch NEVER clears approval
        coordinator.onSummaryBatchReceived("host-a", emptyList(), nowMs = nowMs + 5_000L)
        assertTrue(coordinator.hasPendingApproval(cid, hostId = "host-a"))
    }

    @Test
    fun t13_t14_t15_t16_t17_t19_t21_t23_fullLifecycleDedupeBounded3701And504Reconcile() {
        var nowMs = 1_700_000_000_000L
        val coordinator = ApprovalSyncCoordinator(clockMs = { nowMs })

        // T13, T14, T15, T21: Multi-session + subagent + 100x dedupe
        val w1 = makeWaitingStep("cas-1", 10, "git status")
        val sub1 = makeWaitingStep("cas-1", 4, "cargo test", isSubagent = true, subagentCascadeId = "cas-1-sub")
        val sum1 = makeSummary("cas-1", "host-a", status = CortexStepStatus.IN_PROGRESS, stepCount = 11, pendingWaitingSteps = listOf(w1, sub1))
        repeat(100) { idx ->
            coordinator.onSummaryBatchReceived("host-a", listOf(sum1), nowMs = nowMs + idx * 100L)
        }
        assertEquals(2, coordinator.activePendingApprovals("host-a", "cas-1").size)
        assertTrue(coordinator.state.value.suppressedDuplicates >= 198L)

        // T17: Submit -> double-tap blocked -> 504 -> RECONCILING -> Desktop resolved removes it (T16)
        val rec = coordinator.activePendingApprovals("host-a", "cas-1").first { !it.identity.isSubagent }
        assertTrue(coordinator.beginSubmission(rec.identity, "host-a", 0L, "git status") is ApprovalSubmissionGuardResult.Proceed)
        assertEquals(ApprovalSubmissionGuardResult.AlreadySubmitting, coordinator.beginSubmission(rec.identity, "host-a", 0L, "git status"))
        assertTrue(coordinator.beginSubmission(rec.identity, "host-a", 0L, "rm -rf /") is ApprovalSubmissionGuardResult.AlreadySubmitting)

        coordinator.markSubmissionResultUnknown(rec.identity, "http-504", nowMs = nowMs + 10_000L)
        val reconciling = coordinator.activePendingApprovals("host-a", "cas-1").first { it.identity == rec.identity }
        assertEquals(ApprovalLifecycleState.RECONCILING, reconciling.state)

        // Desktop resolved step 10 + 409 matcher recognizes Desktop resolution
        coordinator.onStepPageReceived("host-a", "cas-1", listOf(makeDoneStep("cas-1", 10)), 8, 12, 12, nowMs = nowMs + 11_000L)
        assertTrue(coordinator.activePendingApprovals("host-a", "cas-1").none { it.identity == rec.identity })
        assertTrue(
            ProtocolCompatibilityEngine.isInteractionInputNotRegisteredError(
                AntigravityRpcError.HttpError(409, "This approval was already resolved on Desktop."),
            ),
        )

        // T19 & T23: 3701-step conversation stays strictly bounded & backs off on failure
        val sum3701 = makeSummary("cas-3701", "host-a", status = CortexStepStatus.IN_PROGRESS, stepCount = 3701, updatedAtMs = nowMs)
        coordinator.onStepPageReceived("host-a", "cas-3701", listOf(makeDoneStep("cas-3701", 299)), 280, 300, 3701, nowMs = nowMs)
        val plan3701 = coordinator.planBoundedCatchUp("host-a", null, listOf(sum3701), CatchUpReason.FOREGROUND_RECOVERY, nowMs = nowMs + 1_000L)
        val item3701 = plan3701.first { it.cascadeId == "cas-3701" }
        assertEquals(3701 - ApprovalSyncCoordinator.DEFAULT_MAX_BOUNDED_CATCHUP_STEPS, item3701.fetchStartIndex)
        assertEquals(ApprovalSyncCoordinator.DEFAULT_MAX_BOUNDED_CATCHUP_STEPS, item3701.fetchCount)

        coordinator.recordCatchUpOutcome("host-a", "cas-3701", succeeded = false, failureReason = "http-504", nowMs = nowMs + 2_000L)
        val suppressed = coordinator.planBoundedCatchUp("host-a", null, listOf(sum3701), CatchUpReason.RUNNING_STALE_CHECK, nowMs = nowMs + 6_000L)
        assertTrue(suppressed.none { it.cascadeId == "cas-3701" }, "Backoff must prevent retry storm")
    }

    @Test
    fun section11_diagnosticsAreAnonymizedAndDetectAnomalies() {
        val nowMs = 1_700_000_000_000L
        val tracker = HostSyncHealthTracker(clockMs = { nowMs })
        val coordinator = ApprovalSyncCoordinator(clockMs = { nowMs })

        val ws = makeWaitingStep("cas-raw-sample", 121, commandLine = "sample-cli --flag demo-arg-999")
        coordinator.onStepPageReceived("host-raw-sample", "cas-raw-sample", listOf(ws), 110, 122, 122, nowMs = nowMs)
        coordinator.recordHomeRenderedApprovals("host-raw-sample", emptySet(), nowMs = nowMs)
        tracker.recordHeartbeatProbeSuccess("host-raw-sample", nowMs = nowMs)
        val stale = tracker.evaluateStaleness("host-raw-sample", hasRunningConversations = true, nowMs = nowMs + 120_000L)

        val anomalies = coordinator.detectAnomalies(
            selectedHostId = "host-raw-sample",
            activeHostId = "host-raw-sample",
            resolvedHostId = "host-other",
            streamHostId = "host-other",
            hostHealth = stale,
            nowMs = nowMs + 120_000L,
        )
        assertTrue(SyncDiagnosticAnomaly.TARGET_MISMATCH in anomalies)
        assertTrue(SyncDiagnosticAnomaly.SYNC_STALE in anomalies)
        assertTrue(SyncDiagnosticAnomaly.APPROVAL_RENDER_MISSING in anomalies)

        val report = coordinator.formatDiagnosticsLines(
            hostHealthTracker = tracker,
            selectedHostId = "host-raw-sample",
            activeHostId = "host-raw-sample",
            resolvedHostId = "host-other",
            streamHostId = "host-other",
            nowMs = nowMs + 120_000L,
        ).joinToString("\n")
        assertTrue(report.contains("Host Sync Health:"))
        assertTrue(report.contains("Approval Sync:"))
        assertTrue(report.contains("TARGET_MISMATCH"))
        assertFalse(report.contains("demo-arg-999"))
        assertFalse(report.contains("sample-cli"))
        assertFalse(report.contains("host-raw-sample"))
        assertFalse(report.contains("cas-raw-sample"))
        assertNotNull(stale.lastTargetRpcSuccessAt)
    }

    @Test
    fun cloudRunningSummariesNeverPolluteLocalHostCatchUpOrDebt() {
        val nowMs = 1_700_000_000_000L
        val coordinator = ApprovalSyncCoordinator(clockMs = { nowMs })
        val cloudZero = makeSummary(
            cascadeId = "cas-cloud-0",
            hostId = "",
            hostName = "Antigravity Cloud",
            status = CortexStepStatus.IN_PROGRESS,
            stepCount = 0,
            updatedAtMs = nowMs,
        ).copy(originInstanceUuid = null, isCloud = true)
        val cloudActive = makeSummary(
            cascadeId = "cas-cloud-active",
            hostId = "",
            hostName = "Antigravity Cloud",
            status = CortexStepStatus.IN_PROGRESS,
            stepCount = 651,
            updatedAtMs = nowMs,
        ).copy(originInstanceUuid = null, isCloud = true)
        val localRunning = makeSummary(
            cascadeId = "cas-local-run",
            hostId = "host-a",
            status = CortexStepStatus.IN_PROGRESS,
            stepCount = 42,
            updatedAtMs = nowMs,
        )

        coordinator.onSummaryBatchReceived("cloud", listOf(cloudZero, cloudActive), nowMs = nowMs)
        coordinator.onSummaryBatchReceived("host-a", listOf(localRunning), nowMs = nowMs)

        val localPlan = coordinator.planBoundedCatchUp(
            hostId = "host-a",
            activeCascadeId = null,
            summaries = listOf(cloudZero, cloudActive, localRunning),
            reason = CatchUpReason.RUNNING_STEP_DELTA,
            nowMs = nowMs,
        )
        assertEquals(listOf("cas-local-run"), localPlan.map { it.cascadeId })
        val hostAConvs = coordinator.state.value.conversationsByKey.values.filter { it.hostId == "host-a" }
        assertTrue(hostAConvs.none { it.cascadeId.startsWith("cas-cloud-") })
    }

    @Test
    fun freshlyVerifiedWaitingSummaryDoesNotLoopCatchUpUntilStaleOrStepAdvance() {
        val baseMs = 1_700_000_000_000L
        val coordinator = ApprovalSyncCoordinator(clockMs = { baseMs })
        val cid = "cas-waiting-cooldown"
        val waitingStep = makeWaitingStep(cid, stepIndex = 370, commandLine = "make check")
        val waitingSummary = makeSummary(
            cascadeId = cid,
            hostId = "host-a",
            status = CortexStepStatus.WAITING,
            stepCount = 371,
            updatedAtMs = baseMs,
        )

        // Before any tracked approval exists, a WAITING summary must be scheduled immediately.
        val discoveryPlan = coordinator.planBoundedCatchUp(
            hostId = "host-a",
            activeCascadeId = null,
            summaries = listOf(waitingSummary),
            reason = CatchUpReason.RUNNING_STALE_CHECK,
            nowMs = baseMs,
        )
        assertEquals(listOf(cid), discoveryPlan.map { it.cascadeId })

        // Once live steps confirm step 370 at stepCount=371, repeated checks within 30s must not loop.
        coordinator.onStepPageReceived(
            hostId = "host-a",
            cascadeId = cid,
            steps = listOf(waitingStep),
            coveredStartIndex = 369,
            coveredEndExclusive = 371,
            totalStepCount = 371,
            nowMs = baseMs,
        )
        coordinator.onSummaryBatchReceived("host-a", listOf(waitingSummary), nowMs = baseMs + 1_000L)

        assertTrue(
            coordinator.planBoundedCatchUp(
                hostId = "host-a",
                activeCascadeId = null,
                summaries = listOf(waitingSummary),
                reason = CatchUpReason.RUNNING_STALE_CHECK,
                nowMs = baseMs + 12_000L,
            ).isEmpty(),
            "Freshly verified WAITING conversation with unchanged stepCount must not be refetched every 12s",
        )
        assertTrue(
            coordinator.planBoundedCatchUp(
                hostId = "host-a",
                activeCascadeId = cid,
                summaries = listOf(waitingSummary),
                reason = CatchUpReason.RUNNING_STALE_CHECK,
                nowMs = baseMs + 5_000L,
            ).isEmpty(),
            "Active WAITING conversation with freshly verified approval must respect approvalDue cooldown",
        )

        // After 30s staleness window, periodic re-verification resumes.
        val stalePlan = coordinator.planBoundedCatchUp(
            hostId = "host-a",
            activeCascadeId = null,
            summaries = listOf(waitingSummary),
            reason = CatchUpReason.RUNNING_STALE_CHECK,
            nowMs = baseMs + 35_000L,
        )
        assertEquals(listOf(cid), stalePlan.map { it.cascadeId })
    }

    @Test
    fun terminalSummaryClearsQueuedAndFailedCatchUpDebt() {
        val baseMs = 1_700_000_000_000L
        val coordinator = ApprovalSyncCoordinator(clockMs = { baseMs })
        val cid = "cas-done-clears-debt"
        val running = makeSummary(cid, hostId = "host-a", status = CortexStepStatus.IN_PROGRESS, stepCount = 20, updatedAtMs = baseMs)
        coordinator.onSummaryBatchReceived("host-a", listOf(running), nowMs = baseMs)
        coordinator.recordCatchUpOutcome("host-a", cid, succeeded = false, failureReason = "client-timeout", nowMs = baseMs + 1_000L)
        assertTrue("host-a" in coordinator.state.value.pendingDebtHostIds)

        val done = running.copy(status = CortexStepStatus.DONE, stepCount = 21, updatedAtEpochMs = baseMs + 2_000L)
        coordinator.onSummaryBatchReceived("host-a", listOf(done), nowMs = baseMs + 2_000L)

        val record = coordinator.state.value.conversationsByKey["host-a|$cid"]
        assertEquals(ConversationCatchUpState.DONE, record?.catchUpState)
        assertNull(record?.lastFailure)
        assertFalse("host-a" in coordinator.state.value.pendingDebtHostIds)
    }
}
