package dev.antigravity.android.ui.chat

import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeTimelineRow
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatVirtualTimelineEntriesTest {

    private fun assistantStep(
        stepIndex: Int,
        response: String,
        referencedFiles: List<String> = emptyList(),
    ): CascadeStep = CascadeStep(
        cascadeId = "cas-test",
        stepIndex = stepIndex,
        type = CortexStepType.PLANNER_RESPONSE,
        status = CortexStepStatus.DONE,
        plannerResponse = PlannerResponsePayload(
            response = response,
            referencedFiles = referencedFiles,
        ),
    )

    @Test
    fun singleBlockReplyRemainsMonolithicRow() {
        val step = assistantStep(1, "Short single paragraph answer.")
        val row = CascadeTimelineRow.SingleStep(step = step, isTrailingItem = true)

        val entries = flattenChatTimelineEntries(
            renderedRows = listOf(row),
            rowTopGaps = mapOf(row.id to 16),
            tailActionsRowId = row.id,
            assistantFooterEligibleStepIds = setOf(step.id),
            latestAssistantReplyStepId = step.id,
            isVerificationMode = false,
            isPictureMode = false,
            isCascadeStreaming = false,
            isCloudConversation = false,
            isForkUnsupported = false,
            hasWorkspace = true,
            activeCascadeId = "cas-test",
            automations = emptyList(),
            automationsComputer = null,
            activeComputerId = null,
            firstKnownStepIndex = 0,
            stepsProvider = { listOf(step) },
        )

        assertEquals(1, entries.size)
        assertTrue(entries.single() is ChatVirtualTimelineEntry.Row)
    }

    @Test
    fun multiBlockRichReplySplitsIntoTypedBlocksAndTrailingChrome() {
        val markdown = """
            ## Summary

            First paragraph with `inline_code`.

            ```kotlin
            fun greet() = "hi"
            ```

            <agent-embed src="file:///brain/demo.html" title="Demo" />
        """.trimIndent()
        val step = assistantStep(2, markdown)
        val row = CascadeTimelineRow.SingleStep(step = step, isTrailingItem = true)

        val entries = flattenChatTimelineEntries(
            renderedRows = listOf(row),
            rowTopGaps = mapOf(row.id to 16),
            tailActionsRowId = row.id,
            assistantFooterEligibleStepIds = setOf(step.id),
            latestAssistantReplyStepId = step.id,
            isVerificationMode = false,
            isPictureMode = false,
            isCascadeStreaming = false,
            isCloudConversation = false,
            isForkUnsupported = false,
            hasWorkspace = true,
            activeCascadeId = "cas-test",
            automations = emptyList(),
            automationsComputer = null,
            activeComputerId = null,
            firstKnownStepIndex = 0,
            stepsProvider = { listOf(step) },
        )

        val blocks = entries.filterIsInstance<ChatVirtualTimelineEntry.AssistantMarkdownBlock>()
        assertTrue("Expected >= 4 markdown blocks, got ${blocks.size}", blocks.size >= 4)
        assertEquals(16, blocks.first().topGapDp)
        assertEquals(0, blocks[1].topGapDp)
        assertTrue(blocks.all { it.parentRowId == row.id })
        assertTrue(blocks.any { it.contentType == "md_code" })
        assertTrue(blocks.any { it.contentType == "md_embed" })
        assertTrue(entries.last() is ChatVirtualTimelineEntry.AssistantReplyTrailing)
        assertEquals(entries.map { it.key }.distinct().size, entries.size)
    }

    @Test
    fun olderMultiBlockReplyWithoutChromeOmitsTrailingRow() {
        val markdown = "Paragraph one.\n\nParagraph two."
        val step = assistantStep(1, markdown)
        val row = CascadeTimelineRow.SingleStep(step = step, isTrailingItem = false)

        val entries = flattenChatTimelineEntries(
            renderedRows = listOf(row),
            rowTopGaps = mapOf(row.id to 12),
            tailActionsRowId = null,
            assistantFooterEligibleStepIds = setOf(step.id),
            latestAssistantReplyStepId = "later-step-id",
            isVerificationMode = false,
            isPictureMode = false,
            isCascadeStreaming = false,
            isCloudConversation = false,
            isForkUnsupported = false,
            hasWorkspace = false,
            activeCascadeId = "cas-test",
            automations = emptyList(),
            automationsComputer = null,
            activeComputerId = null,
            firstKnownStepIndex = 0,
            stepsProvider = { listOf(step) },
        )

        assertEquals(2, entries.size)
        assertTrue(entries.all { it is ChatVirtualTimelineEntry.AssistantMarkdownBlock })
    }
}
