package dev.antigravity.shared.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveQueueAndGuardTest {
    private val baseNowMs: Long = 1_750_000_000_000L

    private fun makeSummary(
        id: String,
        status: CortexStepStatus = CortexStepStatus.DONE,
        isUnread: Boolean = false,
        isArchived: Boolean = false,
        updatedAtMs: Long = baseNowMs - 60_000L,
        isBackgroundWorking: Boolean = false,
        hasRunningSubagents: Boolean = false,
        waitingStepIndex: Int? = null,
        hostName: String = "studio-box",
    ): CascadeSummary = CascadeSummary(
        cascadeId = id,
        title = "Task $id",
        projectSlug = "sample-repo",
        workspaceUri = "file:///workspace/sample-repo",
        branchName = "main",
        status = status,
        stepCount = 5,
        currentStepIndex = waitingStepIndex ?: 4,
        totalSteps = 5,
        updatedAtEpochMs = updatedAtMs,
        isUnread = isUnread,
        isArchived = isArchived,
        originHostName = hostName,
        notFullyIdle = isBackgroundWorking,
        hasRunningSubagents = hasRunningSubagents,
        pendingWaitingSteps = if (waitingStepIndex != null) {
            listOf(
                CascadeStep(
                    cascadeId = id,
                    stepIndex = waitingStepIndex,
                    type = CortexStepType.RUN_COMMAND,
                    status = CortexStepStatus.WAITING,
                ),
            )
        } else {
            emptyList()
        },
    )

    @Test
    fun namesTheRequestWhoseTextTheCardShows() {
        fun waiting(id: String, vararg steps: CascadeStep) =
            makeSummary(id, status = CortexStepStatus.WAITING, waitingStepIndex = 3)
                .copy(pendingInteractionTitle = "an older request", pendingWaitingSteps = steps.toList())
        fun step(index: Int, command: String?, status: CortexStepStatus = CortexStepStatus.WAITING) = CascadeStep(
            cascadeId = "any",
            stepIndex = index,
            type = CortexStepType.RUN_COMMAND,
            status = status,
            runCommand = command?.let { RunCommandPayload(commandId = "cmd-$index", commandLine = it, proposedCommandLine = it, cwd = "/workspace") },
        )

        val items = LiveQueue.buildItems(
            summaries = listOf(
                waiting("newest-of-two", step(3, "npm test"), step(4, "npm publish")),
                waiting("nothing-to-name"),
                waiting("already-settled", step(5, "ls", status = CortexStepStatus.DONE)),
            ),
            isHostOnline = { true },
            nowEpochMs = baseNowMs,
            requestIdOf = { "step-${it.stepIndex}" },
        ).associateBy { it.cascadeId }

        val shown = items.getValue("newest-of-two")
        assertTrue(shown.pendingApprovalCommand.orEmpty().contains("npm publish"))
        assertEquals("step-4", shown.pendingApprovalRequestId)
        assertEquals("an older request", items.getValue("nothing-to-name").pendingApprovalCommand)
        assertNull(items.getValue("nothing-to-name").pendingApprovalRequestId)
        assertNull(items.getValue("already-settled").pendingApprovalRequestId)
    }

    @Test
    fun ordersGroupsNeedsYouRunningFailedUnreadNewestFirstAndExcludesArchived() {
        val summaries = listOf(
            makeSummary("unread-old", status = CortexStepStatus.DONE, isUnread = true, updatedAtMs = baseNowMs - 20_000L),
            makeSummary("unread-new", status = CortexStepStatus.DONE, isUnread = true, updatedAtMs = baseNowMs - 5_000L),
            makeSummary("failed-old", status = CortexStepStatus.ERROR, isUnread = true, updatedAtMs = baseNowMs - 30_000L),
            makeSummary("failed-new", status = CortexStepStatus.ERROR, isUnread = true, updatedAtMs = baseNowMs - 10_000L),
            makeSummary("running-old", status = CortexStepStatus.IN_PROGRESS, updatedAtMs = baseNowMs - 40_000L),
            makeSummary("running-bg", status = CortexStepStatus.DONE, isBackgroundWorking = true, updatedAtMs = baseNowMs - 8_000L),
            makeSummary("needs-old", status = CortexStepStatus.WAITING, updatedAtMs = baseNowMs - 15_000L, waitingStepIndex = 3),
            makeSummary("needs-new", status = CortexStepStatus.BLOCKED, updatedAtMs = baseNowMs - 2_000L, waitingStepIndex = 4),
            makeSummary("archived-wait", status = CortexStepStatus.WAITING, isArchived = true, updatedAtMs = baseNowMs - 1_000L),
            makeSummary("read-done", status = CortexStepStatus.DONE, isUnread = false, updatedAtMs = baseNowMs - 1_000L),
        )

        val state = LiveQueue.update(
            previous = LiveQueueState(),
            summaries = summaries,
            isHostOnline = { true },
            nowEpochMs = baseNowMs,
        )

        assertEquals(
            listOf(
                "needs-new",
                "needs-old",
                "running-bg",
                "running-old",
                "failed-new",
                "failed-old",
                "unread-new",
                "unread-old",
            ),
            state.items.map { it.cascadeId },
        )
        assertEquals(LiveQueueGroup.NEEDS_YOU, state.items[0].group)
        assertEquals(LiveQueueGroup.RUNNING, state.items[2].group)
        assertEquals(LiveQueueGroup.FAILED, state.items[4].group)
        assertEquals(LiveQueueGroup.UNREAD, state.items[6].group)
        assertEquals("needs-new", state.front?.cascadeId)
        assertEquals("needs-new", state.focus?.cascadeId)
    }

    @Test
    fun capsTenConversationsAtNine() {
        val summaries = (1..10).map { i ->
            makeSummary(
                id = "conv-$i",
                status = CortexStepStatus.DONE,
                isUnread = true,
                updatedAtMs = baseNowMs - (11 - i) * 1_000L,
            )
        }

        val state = LiveQueue.update(
            previous = LiveQueueState(),
            summaries = summaries,
            isHostOnline = { true },
            nowEpochMs = baseNowMs,
        )

        assertEquals(9, state.size)
        // Newest 9 kept: conv-10 down to conv-2; oldest conv-1 dropped
        assertEquals("conv-10", state.items.first().cascadeId)
        assertEquals("conv-2", state.items.last().cascadeId)
        assertFalse(state.items.any { it.cascadeId == "conv-1" })
    }

    @Test
    fun nextWrapsAroundAndLeavesIsUnreadUntouched() {
        val summaries = listOf(
            makeSummary("c1", status = CortexStepStatus.IN_PROGRESS, isUnread = false, updatedAtMs = baseNowMs - 1_000L),
            makeSummary("c2", status = CortexStepStatus.ERROR, isUnread = true, updatedAtMs = baseNowMs - 2_000L),
            makeSummary("c3", status = CortexStepStatus.DONE, isUnread = true, updatedAtMs = baseNowMs - 3_000L),
        )
        var state = LiveQueue.update(LiveQueueState(), summaries, { true }, baseNowMs)
        assertEquals("c1", state.focus?.cascadeId)

        state = LiveQueue.next(state, baseNowMs + 1_000L)
        assertEquals("c2", state.focus?.cascadeId)
        assertEquals(baseNowMs + 1_000L, state.lastTapAtEpochMs)
        assertEquals(baseNowMs + 1_000L, state.shownAtEpochMs)

        state = LiveQueue.next(state, baseNowMs + 2_000L)
        assertEquals("c3", state.focus?.cascadeId)

        state = LiveQueue.next(state, baseNowMs + 3_000L)
        assertEquals("c1", state.focus?.cascadeId)

        // Flipping never mutates isUnread on any item
        assertEquals(listOf(false, true, true), state.items.map { it.isUnread })
    }

    @Test
    fun removalOfFirstMiddleLastAndOnlyItemTakesOverCorrectly() {
        val s1 = makeSummary("a", status = CortexStepStatus.DONE, isUnread = true, updatedAtMs = baseNowMs - 1_000L)
        val s2 = makeSummary("b", status = CortexStepStatus.DONE, isUnread = true, updatedAtMs = baseNowMs - 2_000L)
        val s3 = makeSummary("c", status = CortexStepStatus.DONE, isUnread = true, updatedAtMs = baseNowMs - 3_000L)

        // 1. Remove first while focused on first -> second takes over
        val initial = LiveQueue.update(LiveQueueState(), listOf(s1, s2, s3), { true }, baseNowMs)
        assertEquals("a", initial.focus?.cascadeId)
        val afterFirstRemoved = LiveQueue.update(initial, listOf(s2, s3), { true }, baseNowMs + 1_000L)
        assertEquals("b", afterFirstRemoved.focus?.cascadeId)

        // 2. Remove middle while focused on middle -> third takes over
        val onMiddle = LiveQueue.next(initial, baseNowMs + 500L)
        assertEquals("b", onMiddle.focus?.cascadeId)
        val afterMiddleRemoved = LiveQueue.update(onMiddle, listOf(s1, s3), { true }, baseNowMs + 1_000L)
        assertEquals("c", afterMiddleRemoved.focus?.cascadeId)

        // 3. Remove last while focused on last -> first takes over
        val onLast = LiveQueue.next(onMiddle, baseNowMs + 800L)
        assertEquals("c", onLast.focus?.cascadeId)
        val afterLastRemoved = LiveQueue.update(onLast, listOf(s1, s2), { true }, baseNowMs + 1_200L)
        assertEquals("a", afterLastRemoved.focus?.cascadeId)

        // 4. Remove only item -> null focus and empty queue
        val single = LiveQueue.update(LiveQueueState(), listOf(s1), { true }, baseNowMs)
        assertEquals("a", single.focus?.cascadeId)
        val afterOnlyRemoved = LiveQueue.update(single, emptyList(), { true }, baseNowMs + 1_000L)
        assertTrue(afterOnlyRemoved.isEmpty)
        assertNull(afterOnlyRemoved.focus)
        assertNull(afterOnlyRemoved.focusCascadeId)
    }

    @Test
    fun newAskTakesFocusOnceWhileOnUnreadCardAndNonAskJoinsWithoutMovingFocus() {
        val run1 = makeSummary("r1", status = CortexStepStatus.IN_PROGRESS, updatedAtMs = baseNowMs - 2_000L)
        val unread1 = makeSummary("u1", status = CortexStepStatus.DONE, isUnread = true, updatedAtMs = baseNowMs - 5_000L)

        // Start on r1, flip to u1
        var state = LiveQueue.update(LiveQueueState(), listOf(run1, unread1), { true }, baseNowMs)
        state = LiveQueue.next(state, baseNowMs + 1_000L)
        assertEquals("u1", state.focus?.cascadeId)

        // A new running conversation joins its group without moving focus away from u1
        val run2 = makeSummary("r2", status = CortexStepStatus.IN_PROGRESS, updatedAtMs = baseNowMs - 1_000L)
        state = LiveQueue.update(state, listOf(run1, run2, unread1), { true }, baseNowMs + 2_000L)
        assertEquals("u1", state.focus?.cascadeId)
        assertEquals("r2", state.front?.cascadeId)

        // A brand-new needsYou ask arrives -> takes focus once
        val ask1 = makeSummary("ask1", status = CortexStepStatus.WAITING, updatedAtMs = baseNowMs, waitingStepIndex = 7)
        state = LiveQueue.update(state, listOf(ask1, run1, run2, unread1), { true }, baseNowMs + 3_000L)
        assertEquals("ask1", state.focus?.cascadeId)
        assertEquals(baseNowMs + 3_000L, state.shownAtEpochMs)

        // User flips away from ask1 to r2; subsequent update with same ask1 does NOT steal focus again
        state = LiveQueue.next(state, baseNowMs + 4_000L)
        assertEquals("r2", state.focus?.cascadeId)
        state = LiveQueue.update(state, listOf(ask1, run1, run2, unread1), { true }, baseNowMs + 5_000L)
        assertEquals("r2", state.focus?.cascadeId)
    }

    @Test
    fun offlineHostIncludesFailedAndUnreadButExcludesNeedsYouAndRunning() {
        val summaries = listOf(
            makeSummary("wait-off", status = CortexStepStatus.WAITING, updatedAtMs = baseNowMs - 1_000L),
            makeSummary("run-off", status = CortexStepStatus.IN_PROGRESS, updatedAtMs = baseNowMs - 2_000L),
            makeSummary("fail-off", status = CortexStepStatus.ERROR, isUnread = true, updatedAtMs = baseNowMs - 3_000L),
            makeSummary("unread-off", status = CortexStepStatus.DONE, isUnread = true, updatedAtMs = baseNowMs - 4_000L),
        )

        val state = LiveQueue.update(
            previous = LiveQueueState(),
            summaries = summaries,
            isHostOnline = { false },
            nowEpochMs = baseNowMs,
        )

        assertEquals(listOf("fail-off", "unread-off"), state.items.map { it.cascadeId })
        assertEquals(LiveQueueGroup.FAILED, state.items[0].group)
        assertEquals(LiveQueueGroup.UNREAD, state.items[1].group)
    }

    @Test
    fun finishedWindowExcludes25HourOldAndIncludesUnder24Hours() {
        val twentyThreeHoursMs = 23L * 3_600_000L
        val twentyFiveHoursMs = 25L * 3_600_000L
        val summaries = listOf(
            makeSummary("unread-23h", status = CortexStepStatus.DONE, isUnread = true, updatedAtMs = baseNowMs - twentyThreeHoursMs),
            makeSummary("unread-25h", status = CortexStepStatus.DONE, isUnread = true, updatedAtMs = baseNowMs - twentyFiveHoursMs),
            makeSummary("failed-23h", status = CortexStepStatus.ERROR, isUnread = true, updatedAtMs = baseNowMs - twentyThreeHoursMs),
            makeSummary("failed-25h", status = CortexStepStatus.ERROR, isUnread = true, updatedAtMs = baseNowMs - twentyFiveHoursMs),
        )

        val state = LiveQueue.update(LiveQueueState(), summaries, { false }, baseNowMs)

        assertEquals(listOf("failed-23h", "unread-23h"), state.items.map { it.cascadeId })
    }

    @Test
    fun tenSecondTapTimeoutResetsFocusBackToFront() {
        val run1 = makeSummary("r1", status = CortexStepStatus.IN_PROGRESS, updatedAtMs = baseNowMs - 1_000L)
        val unread1 = makeSummary("u1", status = CortexStepStatus.DONE, isUnread = true, updatedAtMs = baseNowMs - 2_000L)

        var state = LiveQueue.update(LiveQueueState(), listOf(run1, unread1), { true }, baseNowMs)
        state = LiveQueue.next(state, baseNowMs + 1_000L)
        assertEquals("u1", state.focus?.cascadeId)

        // At +9.9 s since tap: still stays on u1
        state = LiveQueue.update(state, listOf(run1, unread1), { true }, baseNowMs + 10_900L)
        assertEquals("u1", state.focus?.cascadeId)

        // At +10.0 s since tap: resets back to front (r1) and clears lastTapAt
        state = LiveQueue.update(state, listOf(run1, unread1), { true }, baseNowMs + 11_000L)
        assertEquals("r1", state.focus?.cascadeId)
        assertNull(state.lastTapAtEpochMs)
        assertEquals(baseNowMs + 11_000L, state.shownAtEpochMs)
    }

    @Test
    fun jsonRoundTripPreservesStateAndDecodesMinimalLegacyPayload() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val summaries = listOf(
            makeSummary("ask1", status = CortexStepStatus.WAITING, updatedAtMs = baseNowMs - 1_000L, waitingStepIndex = 5),
            makeSummary("u1", status = CortexStepStatus.DONE, isUnread = true, updatedAtMs = baseNowMs - 2_000L),
        )
        val initial = LiveQueue.next(
            LiveQueue.update(LiveQueueState(), summaries, { true }, baseNowMs),
            baseNowMs + 1_500L,
        )

        val encoded = json.encodeToString(initial)
        val decoded = json.decodeFromString<LiveQueueState>(encoded)
        assertEquals(initial, decoded)

        // Minimal payload with missing optional fields still decodes cleanly
        val legacyJson = """{"items":[{"cascadeId":"legacy-1"}],"focusCascadeId":"legacy-1"}"""
        val legacyDecoded = json.decodeFromString<LiveQueueState>(legacyJson)
        assertEquals(1, legacyDecoded.size)
        assertEquals("legacy-1", legacyDecoded.focus?.cascadeId)
        assertEquals(LiveQueueGroup.UNREAD, legacyDecoded.items.first().group)
    }

    @Test
    fun lateTapGuardRejectsUnder700msAcceptsOver700msAlwaysAcceptsNextAndChecksAskValidity() {
        val shownAt = baseNowMs
        val waitingItem = LiveQueueItem(
            cascadeId = "ask1",
            title = "Approve command",
            group = LiveQueueGroup.NEEDS_YOU,
            status = CortexStepStatus.WAITING,
            pendingApprovalStepIndex = 7,
        )
        val unreadItem = LiveQueueItem(
            cascadeId = "u1",
            title = "Finished task",
            group = LiveQueueGroup.UNREAD,
            status = CortexStepStatus.DONE,
            isUnread = true,
        )

        // 0.3 s (300 ms) rejected for allow, deny, stop, markRead
        for (kind in listOf(
            LiveQueueActionKind.ALLOW,
            LiveQueueActionKind.DENY,
            LiveQueueActionKind.STOP,
            LiveQueueActionKind.MARK_READ,
        )) {
            val action = LiveQueueAction(kind = kind, cascadeId = "ask1", stepIndex = 7, shownAtEpochMs = shownAt)
            val result = LiveActionGuard.evaluate(action, waitingItem, nowEpochMs = shownAt + 300L)
            assertEquals(
                LiveActionGuardResult.Rejected(LiveActionRejectionReason.LATE_TAP_TOO_SOON),
                result,
            )
        }

        // 0.8 s (800 ms) accepted
        val allowAction = LiveQueueAction(LiveQueueActionKind.ALLOW, "ask1", stepIndex = 7, shownAtEpochMs = shownAt)
        assertTrue(LiveActionGuard.evaluate(allowAction, waitingItem, nowEpochMs = shownAt + 800L).isAccepted)

        val markReadAction = LiveQueueAction(LiveQueueActionKind.MARK_READ, "u1", shownAtEpochMs = shownAt)
        assertTrue(LiveActionGuard.evaluate(markReadAction, unreadItem, nowEpochMs = shownAt + 800L).isAccepted)

        // `next` accepted even at 0.1 s (100 ms)
        val nextAction = LiveQueueAction(LiveQueueActionKind.NEXT, "ask1", shownAtEpochMs = shownAt)
        assertTrue(LiveActionGuard.evaluate(nextAction, waitingItem, nowEpochMs = shownAt + 100L).isAccepted)

        // `allow`/`deny` rejected when the ask was answered elsewhere (item is now running/unread or absent)
        val answeredItem = waitingItem.copy(group = LiveQueueGroup.RUNNING, status = CortexStepStatus.IN_PROGRESS)
        assertEquals(
            LiveActionGuardResult.Rejected(LiveActionRejectionReason.ASK_NO_LONGER_WAITING),
            LiveActionGuard.evaluate(allowAction, answeredItem, nowEpochMs = shownAt + 1_000L),
        )
        val denyAction = LiveQueueAction(LiveQueueActionKind.DENY, "ask1", stepIndex = 7, shownAtEpochMs = shownAt)
        assertEquals(
            LiveActionGuardResult.Rejected(LiveActionRejectionReason.ASK_NO_LONGER_WAITING),
            LiveActionGuard.evaluate(denyAction, currentItem = null, nowEpochMs = shownAt + 1_000L),
        )

        // `allow`/`deny` rejected on step mismatch
        val staleStepAction = LiveQueueAction(LiveQueueActionKind.ALLOW, "ask1", stepIndex = 6, shownAtEpochMs = shownAt)
        assertEquals(
            LiveActionGuardResult.Rejected(LiveActionRejectionReason.STEP_MISMATCH),
            LiveActionGuard.evaluate(staleStepAction, waitingItem, nowEpochMs = shownAt + 1_000L),
        )

        // Summary overload also verifies waiting state
        val waitingSummary = makeSummary("ask1", status = CortexStepStatus.WAITING, waitingStepIndex = 7)
        assertNotNull(waitingSummary.pendingWaitingSteps.firstOrNull())
        assertTrue(
            LiveActionGuard.evaluate(allowAction, waitingSummary, isHostOnline = true, nowEpochMs = shownAt + 800L).isAccepted,
        )
        val doneSummary = makeSummary("ask1", status = CortexStepStatus.DONE)
        assertEquals(
            LiveActionGuardResult.Rejected(LiveActionRejectionReason.ASK_NO_LONGER_WAITING),
            LiveActionGuard.evaluate(allowAction, doneSummary, isHostOnline = true, nowEpochMs = shownAt + 800L),
        )
    }
}
