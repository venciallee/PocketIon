package dev.antigravity.android

import dev.antigravity.android.ui.chat.ChatTurnFoldSession
import dev.antigravity.shared.model.CascadeDisplayItem
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.RunCommandPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatTurnFoldSessionTest {
    private val cid = "cas-fold"

    private fun user(index: Int) = CascadeStep(
        cascadeId = cid, stepIndex = index, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE,
        userInput = "Question $index",
    )

    private fun say(index: Int, text: String = "Note $index.") = CascadeStep(
        cascadeId = cid, stepIndex = index, type = CortexStepType.PLANNER_RESPONSE, status = CortexStepStatus.DONE,
        plannerResponse = PlannerResponsePayload(response = text),
    )

    private fun command(index: Int, status: CortexStepStatus = CortexStepStatus.DONE) = CascadeStep(
        cascadeId = cid, stepIndex = index, type = CortexStepType.RUN_COMMAND, status = status,
        runCommand = RunCommandPayload(commandId = "c$index", commandLine = "make $index", cwd = "~", durationMs = 1_000, exitCode = 0),
    )

    /** Question, note, command, note, command, answer: six steps from [from]. */
    private fun turn(from: Int) =
        listOf(user(from), say(from + 1), command(from + 2), say(from + 3), command(from + 4), say(from + 5, "Answer."))

    private fun items(steps: List<CascadeStep>) = CascadeDisplayItem.buildDisplayItems(steps)

    private fun ChatTurnFoldSession.show(
        steps: List<CascadeStep>,
        isActive: Boolean = false,
        isConnectionLost: Boolean = false,
        isReaderAtTail: Boolean = true,
        openGroups: Set<String> = emptySet(),
    ) = resolve(
        items = items(steps),
        isTrailingTurnActive = isActive,
        isConnectionLost = isConnectionLost,
        isReaderAtTail = isReaderAtTail,
        isGroupOpen = { it in openGroups },
    )

    private fun List<CascadeDisplayItem>.shape() = joinToString(" ") { item ->
        when (item) {
            is CascadeDisplayItem.Single -> item.step.stepIndex.toString()
            is CascadeDisplayItem.EvidenceGroup ->
                if (item.segments.isEmpty()) "[${item.steps.size}]" else "{${item.segments.size}}"
        }
    }

    @Test
    fun aFinishedTurnIsItsQuestionOneLineAndTheAnswer() {
        assertEquals("0 {4} 5", ChatTurnFoldSession().show(turn(0)).shape())
    }

    @Test
    fun aRunningTurnIsNotFoldedAndFoldsWhenItEnds() {
        val session = ChatTurnFoldSession()
        assertEquals("0 {4} 5 6 7 [1] 9 [1]", session.show(turn(0) + turn(6).dropLast(1), isActive = true).shape())
        assertTrue(session.didTrailingTurnRunHere)
        assertEquals("0 {4} 5 6 {4} 11", session.show(turn(0) + turn(6)).shape())
    }

    @Test
    fun aConversationOpenedWhenAllIsDoneDidNotRunHere() {
        val session = ChatTurnFoldSession()
        session.show(turn(0))
        assertFalse(session.didTrailingTurnRunHere)
    }

    @Test
    fun aTurnStaysOpenForAReaderWhoScrolledUp() {
        val session = ChatTurnFoldSession()
        session.show(turn(0), isActive = true)
        assertEquals("0 1 [1] 3 [1] 5", session.show(turn(0), isReaderAtTail = false).shape())
        // Going back to the end doesn't fold it under the reader's eyes; opening the conversation again does.
        assertEquals("0 1 [1] 3 [1] 5", session.show(turn(0)).shape())
        assertEquals("0 {4} 5", ChatTurnFoldSession().show(turn(0)).shape())
    }

    @Test
    fun aTurnStaysOpenWhileItsWorkIsOpen() {
        val session = ChatTurnFoldSession()
        val group = session.show(turn(0), isActive = true).filterIsInstance<CascadeDisplayItem.EvidenceGroup>().first()
        assertEquals("0 1 [1] 3 [1] 5", session.show(turn(0), openGroups = setOf(group.id)).shape())
    }

    @Test
    fun workOpenInAnEarlierTurnDoesNotHoldTheLastOne() {
        val session = ChatTurnFoldSession()
        val earlier = session.show(turn(0) + turn(6), isActive = true)
            .filterIsInstance<CascadeDisplayItem.EvidenceGroup>().first()
        assertEquals("0 {4} 5 6 {4} 11", session.show(turn(0) + turn(6), openGroups = setOf(earlier.id)).shape())
    }

    @Test
    fun whatWasFoldedStaysFoldedWhenATaskWakesTheAgent() {
        val session = ChatTurnFoldSession()
        session.show(turn(0), isActive = true)
        session.show(turn(0))
        val woken = turn(0) + say(6, "The task ended.") + command(7, CortexStepStatus.IN_PROGRESS)
        assertEquals("0 {4} 5 6 [1]", session.show(woken, isActive = true).shape())
        val settled = turn(0) + say(6, "The task ended.") + command(7) + say(8, "All green.")
        assertEquals("0 {7} 8", session.show(settled).shape())
    }

    @Test
    fun aLostConnectionDoesNotEndATurn() {
        val session = ChatTurnFoldSession()
        session.show(turn(0), isActive = true)
        assertEquals("0 1 [1] 3 [1] 5", session.show(turn(0), isConnectionLost = true).shape())
        assertEquals("0 {4} 5", session.show(turn(0)).shape())
    }

    @Test
    fun aHeldTurnIsStillHeldWhenOlderHistoryBringsItsQuestion() {
        val session = ChatTurnFoldSession()
        val withoutQuestion = turn(6).drop(1)
        session.show(withoutQuestion, isActive = true)
        assertEquals("7 [1] 9 [1] 11", session.show(withoutQuestion, isReaderAtTail = false).shape())
        assertEquals("0 {4} 5 6 7 [1] 9 [1] 11", session.show(turn(0) + turn(6)).shape())
    }

    @Test
    fun theSameStepsAreNotFoldedTwice() {
        val session = ChatTurnFoldSession()
        val steps = turn(0) + turn(6)
        val first = session.show(steps + user(12), isActive = true)
        val second = session.show(steps + user(12) + say(13), isActive = true)
        assertSame(first[1], second[1])
        assertSame(first[4], second[4])
    }

    @Test
    fun nothingToFoldGivesTheSameList() {
        val raw = items(listOf(user(0), say(1)))
        val shown = ChatTurnFoldSession().resolve(raw, false, false, true) { false }
        assertSame(raw, shown)
    }

    @Test
    fun aLongConversationFoldsItsEndAtOnceAndTheRestInTheBackground() {
        val session = ChatTurnFoldSession(syncItemBudget = 12)
        val steps = (0 until 4).flatMap { turn(it * 6) }
        assertEquals("0 1 [1] 3 [1] 5 6 7 [1] 9 [1] 11 12 {4} 17 18 {4} 23", session.show(steps).shape())
        assertEquals(2, session.pendingTurns.size)
        session.install(session.pendingTurns.map { it.fold() })
        assertEquals("0 {4} 5 6 {4} 11 12 {4} 17 18 {4} 23", session.show(steps).shape())
        assertTrue(session.pendingTurns.isEmpty())
    }

    @Test
    fun oneVeryLongTurnIsNeverFoldedOnTheMainThread() {
        val session = ChatTurnFoldSession(syncItemBudget = 5)
        assertEquals("0 1 [1] 3 [1] 5", session.show(turn(0)).shape())
        assertEquals(1, session.pendingTurns.size)
    }
}
