package dev.antigravity.android

import dev.antigravity.android.ui.chat.ChatRowSpacingPolicy
import dev.antigravity.shared.model.CascadeDisplayItem
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeTimelineRow
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.RunCommandPayload
import dev.antigravity.shared.model.TurnFoldPolicy
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatRowSpacingPolicyTest {
    private val cid = "cas-space"

    private fun user(index: Int) = CascadeStep(
        cascadeId = cid, stepIndex = index, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE,
        userInput = "Question $index",
    )

    private fun say(index: Int) = CascadeStep(
        cascadeId = cid, stepIndex = index, type = CortexStepType.PLANNER_RESPONSE, status = CortexStepStatus.DONE,
        plannerResponse = PlannerResponsePayload(response = "Words $index."),
    )

    private fun command(index: Int) = CascadeStep(
        cascadeId = cid, stepIndex = index, type = CortexStepType.RUN_COMMAND, status = CortexStepStatus.DONE,
        runCommand = RunCommandPayload(commandId = "c$index", commandLine = "make", cwd = "~", durationMs = 1_000, exitCode = 0),
    )

    private fun rows(steps: List<CascadeStep>, isOpen: Boolean = false): List<CascadeTimelineRow> {
        val items = TurnFoldPolicy.fold(CascadeDisplayItem.buildDisplayItems(steps), isTrailingTurnActive = false)
        val open = if (isOpen) items.filterIsInstance<CascadeDisplayItem.EvidenceGroup>().map { it.id }.toSet() else emptySet()
        return CascadeTimelineRow.flatten(items, open)
    }

    /** The gap above every message, by step index. */
    private fun gaps(rows: List<CascadeTimelineRow>, isDrawnElsewhere: (CascadeStep) -> Boolean = { false }): Map<Int, Int> {
        val gaps = ChatRowSpacingPolicy.topGapsDp(rows, isDrawnElsewhere)
        return rows.filterIsInstance<CascadeTimelineRow.SingleStep>().associate { it.step.stepIndex to (gaps[it.id] ?: 0) }
    }

    @Test
    fun messagesInARowATurnAndTheNextQuestion() {
        val steps = listOf(user(0), say(1), user(2), user(3), say(4), say(5))
        assertEquals(mapOf(0 to 0, 1 to 20, 2 to 32, 3 to 16, 4 to 20, 5 to 16), gaps(rows(steps)))
    }

    @Test
    fun theWorkLineBringsItsOwnSpace() {
        val steps = listOf(user(0), command(1), say(2), user(3))
        assertEquals(mapOf(0 to 0, 2 to 0, 3 to 32), gaps(rows(steps)))
    }

    @Test
    fun theAnswerKeepsItsDistanceFromAnOpenRail() {
        val steps = listOf(user(0), say(1), command(2), say(3), command(4), say(5))
        assertEquals(mapOf(0 to 0, 5 to 0), gaps(rows(steps)))
        assertEquals(mapOf(0 to 0, 5 to 16), gaps(rows(steps, isOpen = true)))
    }

    @Test
    fun aStepShownElsewhereTakesNoSpace() {
        val steps = listOf(user(0), say(1), say(2), say(3))
        assertEquals(mapOf(0 to 0, 1 to 20, 2 to 0, 3 to 16), gaps(rows(steps)) { it.stepIndex == 2 })
    }
}
