package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TurnExpandedAndCommandTest {

    @Test
    fun commandOutputTailSlicesLastSevenLinesAndCountsHiddenLinesAbove() {
        val empty = CommandOutputFormatter.computeTail("")
        assertEquals(0, empty.totalLineCount)
        assertEquals(0, empty.hiddenLineCount)
        assertTrue(empty.tailLines.isEmpty())

        val short = CommandOutputFormatter.computeTail("line 1\nline 2\nline 3\n")
        assertEquals(3, short.totalLineCount)
        assertEquals(0, short.hiddenLineCount)
        assertEquals(listOf("line 1", "line 2", "line 3"), short.tailLines)

        val raw214 = (1..214).joinToString("\n") { "output line $it" } + "\n"
        val longTail = CommandOutputFormatter.computeTail(raw214)
        assertEquals(214, longTail.totalLineCount)
        assertEquals(207, longTail.hiddenLineCount)
        assertEquals(7, longTail.tailLines.size)
        assertEquals("output line 208", longTail.tailLines.first())
        assertEquals("output line 214", longTail.tailLines.last())

        // exit != 0 expands by default; exit == 0 starts collapsed; toggling inverts either state
        assertTrue(CommandOutputFormatter.shouldDefaultExpand(1))
        assertTrue(CommandOutputFormatter.shouldDefaultExpand(127))
        assertFalse(CommandOutputFormatter.shouldDefaultExpand(0))
        assertFalse(CommandOutputFormatter.shouldDefaultExpand(null))
        assertTrue(CommandOutputFormatter.isExpandedByDefaultOrToggle(exitCode = 1, isToggled = false))
        assertFalse(CommandOutputFormatter.isExpandedByDefaultOrToggle(exitCode = 1, isToggled = true))
        assertFalse(CommandOutputFormatter.isExpandedByDefaultOrToggle(exitCode = 0, isToggled = false))
        assertTrue(CommandOutputFormatter.isExpandedByDefaultOrToggle(exitCode = 0, isToggled = true))

        assertEquals("2.4s · 214 lines", CommandOutputFormatter.formatMetadataLine(2400, 214, isChinese = false))
        assertEquals("2.4s · 214 行", CommandOutputFormatter.formatMetadataLine(2400, 214, isChinese = true))
    }

    @Test
    fun summarySubtitleCopyFormatsStepsFilesAndCoralFailedCount() {
        val enWithFiles = CascadeDisplayItem.EvidenceGroup.formatSummarySubtitleParts(
            stepCount = 7,
            filesChangedCount = 2,
            failedCommandCount = 0,
            isChinese = false,
        )
        assertEquals("7 steps · 2 files changed", enWithFiles.baseText)
        assertNull(enWithFiles.failedSuffix)

        val enNoFiles = CascadeDisplayItem.EvidenceGroup.formatSummarySubtitleParts(
            stepCount = 4,
            filesChangedCount = 0,
            failedCommandCount = 0,
            isChinese = false,
        )
        assertEquals("4 steps", enNoFiles.baseText)
        assertNull(enNoFiles.failedSuffix)

        val enWithFailure = CascadeDisplayItem.EvidenceGroup.formatSummarySubtitleParts(
            stepCount = 7,
            filesChangedCount = 2,
            failedCommandCount = 1,
            isChinese = false,
        )
        assertEquals("7 steps · 2 files changed", enWithFailure.baseText)
        assertEquals(" · 1 failed", enWithFailure.failedSuffix)

        val zhWithFilesAndFailure = CascadeDisplayItem.EvidenceGroup.formatSummarySubtitleParts(
            stepCount = 7,
            filesChangedCount = 2,
            failedCommandCount = 1,
            isChinese = true,
        )
        assertEquals("7 个步骤 · 改了 2 个文件", zhWithFilesAndFailure.baseText)
        assertEquals(" · 1 项失败", zhWithFilesAndFailure.failedSuffix)
    }

    @Test
    fun longTurnCapsAtThirtyStepsWithShowMoreRowAndPreservesHostStartedAtClock() {
        val hostStartMs = 1_750_000_000_000L
        val steps = (1..38).map { idx ->
            CascadeStep(
                cascadeId = "cas-long-turn",
                stepIndex = idx,
                type = CortexStepType.RUN_COMMAND,
                status = if (idx == 38) CortexStepStatus.IN_PROGRESS else CortexStepStatus.DONE,
                createdAtEpochMs = hostStartMs + idx * 1_000L,
                runCommand = RunCommandPayload(
                    commandId = "cmd-$idx",
                    commandLine = "go test ./pkg/$idx",
                    cwd = "~/repo",
                    exitCode = if (idx == 5) 1 else if (idx == 38) null else 0,
                ),
            )
        }
        val items = CascadeDisplayItem.buildDisplayItems(steps)
        val group = items.single() as CascadeDisplayItem.EvidenceGroup
        assertEquals(1, group.failedCommandCount)

        // Turn clock anchors strictly to host trailing group startedAt (never resets to now)
        val resolvedStart = CascadeDisplayItem.activeTurnStartedAtEpochMs(items)
        assertEquals(hostStartMs + 1_000L, resolvedStart)
        val elapsedAt11m29s = (((hostStartMs + 1_000L + 689_000L) - resolvedStart!!) / 1000L).toInt()
        assertEquals("11:29", CascadeDisplayItem.EvidenceGroup.formatClockElapsedSeconds(elapsedAt11m29s))

        // Capped at 30 steps + 1 ShowMoreRow (8 remaining)
        val cappedRows = CascadeTimelineRow.flatten(
            items = items,
            expandedEvidenceGroupIds = setOf(group.id),
            maxVisibleStepsPerGroup = CascadeTimelineRow.DEFAULT_MAX_VISIBLE_STEPS_PER_GROUP,
        )
        assertEquals(1 + 30 + 1, cappedRows.size)
        val showMore = cappedRows.last() as CascadeTimelineRow.EvidenceShowMoreRow
        assertEquals(group.id, showMore.groupId)
        assertEquals(8, showMore.hiddenCount)

        // Once revealed, all 38 steps appear with no ShowMoreRow
        val fullRows = CascadeTimelineRow.flatten(
            items = items,
            expandedEvidenceGroupIds = setOf(group.id),
            maxVisibleStepsPerGroup = CascadeTimelineRow.DEFAULT_MAX_VISIBLE_STEPS_PER_GROUP,
            fullyExpandedEvidenceGroupIds = setOf(group.id),
        )
        assertEquals(1 + 38, fullRows.size)
        assertTrue(fullRows.last() is CascadeTimelineRow.EvidenceStepRow)
    }
}
