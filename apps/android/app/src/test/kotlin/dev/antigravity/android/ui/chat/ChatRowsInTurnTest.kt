package dev.antigravity.android.ui.chat

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import dev.antigravity.shared.model.CascadeDisplayItem
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeTimelineRow
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** The rows of a long conversation while its answer grows faster than one list of rows is made. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatRowsInTurnTest {

    private val newest = mutableStateOf(conversation(answer = 0))
    private val shown = mutableListOf<String>()
    private var made = 0

    @Test
    fun `new text shows while pieces come faster than rows are made`() = runTest {
        val job = launch { makeChatRowsInTurn({ newest.value }, ::slowly) { shown += textOf(it) } }
        piecesArrive(1..10)
        // Two or three pieces come while one list is made. They are left out, the list after it has the newest.
        assertEquals(listOf("piece 0", "piece 2", "piece 4", "piece 7"), shown)

        delay(MakingMs * 2)
        assertEquals(listOf("piece 9", "piece 10"), shown.drop(4))
        job.cancel()
    }

    /** What the screen did before. It shows that [piecesArrive] is a stream in which that rule starves. */
    @Test
    fun `a rule that starts again with each piece shows nothing until the answer pauses`() = runTest {
        val job = launch { snapshotFlow { newest.value }.collectLatest { shown += textOf(slowly(it)) } }
        piecesArrive(1..10)
        assertEquals(emptyList<String>(), shown)

        delay(MakingMs * 2)
        assertEquals(listOf("piece 10"), shown)
        job.cancel()
    }

    @Test
    fun `of the requests that wait only the newest is made`() = runTest {
        val job = launch { makeChatRowsInTurn({ newest.value }, ::slowly) { shown += textOf(it) } }
        runCurrent()
        for (piece in 1..20) becomes(conversation(answer = piece))

        delay(MakingMs * 3)
        assertEquals(2, made)
        assertEquals(listOf("piece 0", "piece 20"), shown)
        job.cancel()
    }

    @Test
    fun `what was taken away doesn't come back for a moment`() = runTest {
        val job = launch { makeChatRowsInTurn({ newest.value }, ::slowly) { shown += textOf(it) } }
        runCurrent()
        becomes(conversation(answer = 1, itemCount = 2))

        delay(MakingMs * 3)
        assertEquals(listOf("piece 1"), shown)
        job.cancel()
    }

    // region Helpers

    private suspend fun slowly(request: ChatRowsRequest): List<CascadeTimelineRow> {
        delay(MakingMs)
        made += 1
        return request.makeRows()
    }

    private suspend fun TestScope.piecesArrive(pieces: IntRange) {
        runCurrent()
        for (piece in pieces) {
            delay(PieceMs)
            becomes(conversation(answer = piece))
        }
    }

    private fun TestScope.becomes(request: ChatRowsRequest) {
        newest.value = request
        Snapshot.sendApplyNotifications()
        runCurrent()
    }

    private fun textOf(rows: List<CascadeTimelineRow>): String =
        (rows.last() as CascadeTimelineRow.SingleStep).step.plannerResponse?.response.orEmpty()

    private fun conversation(answer: Int, itemCount: Int = 4): ChatRowsRequest {
        val items = List(itemCount) { index ->
            CascadeDisplayItem.Single(
                CascadeStep(
                    cascadeId = "rows",
                    stepIndex = index,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = if (index == itemCount - 1) CortexStepStatus.IN_PROGRESS else CortexStepStatus.DONE,
                    plannerResponse = PlannerResponsePayload(response = "piece $answer"),
                ),
            )
        }
        return ChatRowsRequest(
            items = items,
            expandedGroupIds = emptySet(),
            collapsedLiveGroupIds = emptySet(),
            additionalStepsByGroup = emptyMap(),
            trailingItemId = items.last().id,
            waitingStep = null,
            conversationItemCount = items.size,
        )
    }

    // endregion

    private companion object {
        const val PieceMs = 50L
        const val MakingMs = 120L
    }
}
