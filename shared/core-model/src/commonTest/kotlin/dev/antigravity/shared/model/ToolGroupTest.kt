package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class ToolGroupTest {
    @Test
    fun adjacentReadsExpandWithoutHidingStandaloneCommand() {
        val steps = listOf(CortexStepType.VIEW_FILE, CortexStepType.VIEW_FILE, CortexStepType.RUN_COMMAND)
            .mapIndexed { index, type -> CascadeStep("demo", index, type, CortexStepStatus.DONE) }
        val group = CascadeDisplayItem.EvidenceGroup("segment", steps)
        fun rows(vararg ids: String) = CascadeTimelineRow.flatten(listOf(group), ids.toSet())
        assertEquals(1, rows().size)
        val folded = rows(group.id)
        assertEquals(3, folded.size)
        val tools = assertIs<CascadeTimelineRow.ToolGroup>(folded[1])
        assertEquals(2, tools.files)
        val opened = rows(group.id, tools.id)
        assertEquals(steps, opened.filterIsInstance<CascadeTimelineRow.EvidenceStepRow>().map { it.step })
    }

    @Test
    fun activeAndFinishedSegmentsOnlyRevealTailOnTap() {
        for (count in listOf(84, 85, 3701)) {
            for (status in listOf(CortexStepStatus.IN_PROGRESS, CortexStepStatus.DONE)) {
                val steps = (1..count).map {
                    CascadeStep("demo", it, CortexStepType.RUN_COMMAND, if (it == count) status else CortexStepStatus.DONE)
                }
                val group = CascadeDisplayItem.EvidenceGroup("segment", steps)
                assertEquals(1, CascadeTimelineRow.flatten(listOf(group), emptySet()).size)
                for (extra in listOf(0, 30, 60, 90)) {
                    val rows = CascadeTimelineRow.flatten(
                        listOf(group), setOf(group.id), additionalEvidenceStepsByGroup = mapOf(group.id to extra),
                        initialExpandedStepLimit = CascadeTimelineRow.DEFAULT_INITIAL_EXPANDED_STEP_LIMIT,
                    )
                    assertEquals(steps.takeLast(3 + extra), rows.filterIsInstance<CascadeTimelineRow.EvidenceStepRow>().map { it.step })
                }
            }
        }
    }

    @Test
    fun noticesNeverHideUserInput() {
        for (text in listOf("[quota] low", "[board] changed", "[message] internal")) {
            val notice = CascadeStep("demo", 1, CortexStepType.GENERIC, CortexStepStatus.DONE, fallbackSummary = text)
            assertEquals(false, notice.hasRenderableChatContent)
            assertEquals(true, notice.copy(type = CortexStepType.USER_INPUT, userInput = text).hasRenderableChatContent)
        }
    }
}
