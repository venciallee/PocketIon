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
        assertEquals(2, tools.count)
        val opened = rows(group.id, tools.id)
        assertEquals(steps, opened.filterIsInstance<CascadeTimelineRow.EvidenceStepRow>().map { it.step })
    }
}
