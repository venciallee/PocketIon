package dev.antigravity.shared.domain

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What a computer sends without a time still counts, and nobody makes up a time for it. */
class RowWithoutTimeDomainTest {
    private val knownMs = 1_700_000_000_000L

    private fun TestScope.store() = ConversationSyncStore(scope = this, projectionStorage = InMemoryProjectionStorage())

    private fun row(status: CortexStepStatus, updatedAtMs: Long, isUnread: Boolean = false, viewedAtMs: Long? = null) = CascadeSummary(
        cascadeId = "cas-1", title = "Add a test", projectSlug = "demo", workspaceUri = "file:///Users/dev/demo", status = status,
        stepCount = 4, updatedAtEpochMs = updatedAtMs, isUnread = isUnread, lastUserViewTimeEpochMs = viewedAtMs, hasExplicitStatus = true,
    )

    private fun step(index: Int, type: CortexStepType, createdAtMs: Long) =
        CascadeStep(cascadeId = "cas-new", stepIndex = index, type = type, status = CortexStepStatus.DONE, createdAtEpochMs = createdAtMs)

    @Test
    fun aRunThatStartsOrEndsWithoutATimeIsSeen() = runTest {
        val started = store().mergeIncomingSummary(row(CortexStepStatus.DONE, knownMs), row(CortexStepStatus.IN_PROGRESS, 0L))
        assertEquals(CortexStepStatus.IN_PROGRESS, started.status)
        assertEquals(knownMs, started.updatedAtEpochMs)

        val running = row(CortexStepStatus.IN_PROGRESS, knownMs, viewedAtMs = knownMs)
        val ended = store().mergeIncomingSummary(running, row(CortexStepStatus.DONE, 0L, isUnread = true))
        assertEquals(CortexStepStatus.DONE, ended.status)
        assertEquals(knownMs, ended.updatedAtEpochMs)
        assertTrue(ended.isUnread, "its answer is new")
    }

    @Test
    fun anUnreadRowStaysUnreadWithoutATime() = runTest {
        val viewedBefore = knownMs - 5_000L
        val known = row(CortexStepStatus.DONE, knownMs, isUnread = true, viewedAtMs = viewedBefore)
        assertTrue(store().mergeIncomingSummary(known, row(CortexStepStatus.DONE, 0L, isUnread = true)).isUnread)

        val withoutAnyTime = row(CortexStepStatus.DONE, 0L, isUnread = true, viewedAtMs = viewedBefore)
        assertTrue(store().mergeIncomingSummary(withoutAnyTime, row(CortexStepStatus.DONE, 0L, isUnread = true)).isUnread)
    }

    @Test
    fun aReadRowStaysReadWhenItComesAgainWithoutATime() = runTest {
        val read = row(CortexStepStatus.DONE, knownMs, viewedAtMs = knownMs)
        assertFalse(store().mergeIncomingSummary(read, row(CortexStepStatus.DONE, 0L, isUnread = true)).isUnread)
    }

    @Test
    fun aReadRowThatOnlyGetsItsTimeStaysRead() = runTest {
        val read = row(CortexStepStatus.DONE, 0L, viewedAtMs = knownMs + 5_000L)
        val timed = store().mergeIncomingSummary(read, row(CortexStepStatus.DONE, knownMs, isUnread = true))
        assertEquals(knownMs, timed.updatedAtEpochMs)
        assertFalse(timed.isUnread, "it was read after that time")

        val running = row(CortexStepStatus.IN_PROGRESS, 0L, viewedAtMs = knownMs + 5_000L)
        val ended = store().mergeIncomingSummary(running, row(CortexStepStatus.DONE, knownMs, isUnread = true))
        assertTrue(ended.isUnread, "its answer is new")
    }

    @Test
    fun aConversationMadeFromItsStepsTakesTheirLastKnownTimeOrNone() = runTest {
        val untimed = listOf(step(0, CortexStepType.USER_INPUT, 0L), step(1, CortexStepType.PLANNER_RESPONSE, 0L))
        val earlier = listOf(step(0, CortexStepType.USER_INPUT, knownMs), step(1, CortexStepType.PLANNER_RESPONSE, 0L))
        for ((steps, expectedMs) in listOf(untimed to 0L, earlier to knownMs)) {
            val hydrated = store()
            hydrated.applyHydratedStepsMetadata(host = null, cascadeId = "cas-new", steps = steps, persist = false)
            assertEquals(expectedMs, hydrated.state.value.summaries.single().updatedAtEpochMs)

            val live = store()
            live.reconcileLiveRunStatus(cascadeId = "cas-new", steps = steps, runStatus = "CASCADE_RUN_STATUS_RUNNING")
            assertEquals(expectedMs, live.state.value.summaries.single().updatedAtEpochMs)
        }
    }
}
