package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TurnChangesModelsTest {

    @Test
    fun formatsFilesChangedForOneTwoTwentyOneAndThousandInEnglishAndChinese() {
        assertEquals("1 file changed", TurnChangesFormatting.formatFilesChanged(1, AppLanguage.ENGLISH))
        assertEquals("2 files changed", TurnChangesFormatting.formatFilesChanged(2, AppLanguage.ENGLISH))
        assertEquals("21 files changed", TurnChangesFormatting.formatFilesChanged(21, AppLanguage.ENGLISH))
        assertEquals("1,000 files changed", TurnChangesFormatting.formatFilesChanged(1_000, AppLanguage.ENGLISH))

        assertEquals("已更改 1 个文件", TurnChangesFormatting.formatFilesChanged(1, AppLanguage.ZH_HANS))
        assertEquals("已更改 2 个文件", TurnChangesFormatting.formatFilesChanged(2, AppLanguage.ZH_HANS))
        assertEquals("已更改 21 个文件", TurnChangesFormatting.formatFilesChanged(21, AppLanguage.ZH_HANS))
        assertEquals("已更改 1,000 个文件", TurnChangesFormatting.formatFilesChanged(1_000, AppLanguage.ZH_HANS))
    }

    @Test
    fun formatsLineStatsReviewSubtitleAndAccessibilityStrings() {
        assertEquals("+1,818", TurnChangesFormatting.formatAdditions(1_818))
        assertEquals("\u221243", TurnChangesFormatting.formatDeletions(43))
        assertEquals(
            "21 files · +1,818 \u221243",
            TurnChangesFormatting.formatTurnReviewSubtitle(21, 1_818, 43, AppLanguage.ENGLISH),
        )
        assertEquals(
            "1 file · +12 \u22123",
            TurnChangesFormatting.formatTurnReviewSubtitle(1, 12, 3, AppLanguage.ENGLISH),
        )
        assertEquals(
            "21 个文件 · +1,818 \u221243",
            TurnChangesFormatting.formatTurnReviewSubtitle(21, 1_818, 43, AppLanguage.ZH_HANS),
        )
        assertEquals(
            "21 files changed, 1,818 additions, 43 deletions",
            TurnChangesFormatting.formatAccessibilityHeader(21, 1_818, 43, AppLanguage.ENGLISH),
        )
        assertEquals(
            "ratelimit.go, internal/middleware, 412 additions, 9 deletions",
            TurnChangesFormatting.formatAccessibilityFileRow(
                fileName = "ratelimit.go",
                folder = "internal/middleware/",
                additions = 412,
                deletions = 9,
                hasLineCounts = true,
                language = AppLanguage.ENGLISH,
            ),
        )
        assertEquals(
            "assets.bin, static",
            TurnChangesFormatting.formatAccessibilityFileRow(
                fileName = "assets.bin",
                folder = "static/",
                additions = 0,
                deletions = 0,
                hasLineCounts = false,
                language = AppLanguage.ENGLISH,
            ),
        )
        assertEquals("Collapsed", TurnChangesFormatting.formatAccessibilityExpandState(false, AppLanguage.ENGLISH))
        assertEquals("Expanded", TurnChangesFormatting.formatAccessibilityExpandState(true, AppLanguage.ENGLISH))
        assertEquals("已收起", TurnChangesFormatting.formatAccessibilityExpandState(false, AppLanguage.ZH_HANS))
        assertEquals("已展开", TurnChangesFormatting.formatAccessibilityExpandState(true, AppLanguage.ZH_HANS))
    }

    @Test
    fun extractsFileNameAndProjectRelativeFolder() {
        val file = TurnChangeFileSummary(
            uri = "file:///Users/dev/ledger-svc/internal/middleware/ratelimit.go",
            additions = 412,
            deletions = 9,
        )
        assertEquals("ratelimit.go", file.fileName)
        assertEquals("internal/middleware/", file.relativeFolder("/Users/dev/ledger-svc"))
        assertEquals("internal/middleware/ratelimit.go", file.displayPath("/Users/dev/ledger-svc"))

        val rootFile = TurnChangeFileSummary(
            uri = "file:///Users/dev/ledger-svc/go.mod",
            additions = 2,
            deletions = 0,
        )
        assertEquals("go.mod", rootFile.fileName)
        assertEquals("", rootFile.relativeFolder("/Users/dev/ledger-svc"))
    }

    @Test
    fun anchorResolverRespectsRunningStoppedReadOnlyAndEditGating() {
        val cid = "cas-turn-test"
        val steps = listOf(
            CascadeStep(
                cascadeId = cid,
                stepIndex = 0,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Add rate limiter",
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 1,
                type = CortexStepType.CODE_ACTION,
                status = CortexStepStatus.DONE,
                codeAction = CodeActionPayload(
                    targetFileUri = "file:///workspace/internal/middleware/ratelimit.go",
                    description = "Add limiter",
                    additions = 12,
                    deletions = 3,
                ),
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 2,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                plannerResponse = PlannerResponsePayload(response = "Added rate limiter."),
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 3,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Check config",
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 4,
                type = CortexStepType.VIEW_FILE,
                status = CortexStepStatus.DONE,
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 5,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                plannerResponse = PlannerResponsePayload(response = "Config looks good."),
            ),
        )

        // Running: only the older ended turn resolves; latest turn is excluded while running.
        val whileRunning = TurnChangesAnchorResolver.resolve(steps, isConversationRunning = true)
        assertEquals(1, whileRunning.size)
        assertEquals(steps[2].id, whileRunning[0].anchorStepId)
        assertEquals(2, whileRunning[0].queryStepIndex) // turn 0 falls back to lastStepIndex (> 0)
        assertTrue(whileRunning[0].hasEditOrCommand)

        // Idle: both turns resolve, but turn 2 has hasEditOrCommand == false.
        val whileIdle = TurnChangesAnchorResolver.resolve(steps, isConversationRunning = false)
        assertEquals(2, whileIdle.size)
        assertTrue(whileIdle[0].hasEditOrCommand)
        assertFalse(whileIdle[1].hasEditOrCommand)
        assertEquals(3, whileIdle[1].queryStepIndex)

        // Read-only: never resolves any anchors.
        val readOnly = TurnChangesAnchorResolver.resolve(steps, isConversationRunning = false, isReadOnly = true)
        assertTrue(readOnly.isEmpty())

        // Stopped/errored turn with edit (conversation idle): resolves.
        val stoppedSteps = listOf(
            CascadeStep(
                cascadeId = cid,
                stepIndex = 0,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Refactor router",
            ),
            CascadeStep(
                cascadeId = cid,
                stepIndex = 1,
                type = CortexStepType.CODE_ACTION,
                status = CortexStepStatus.ERROR,
                codeAction = CodeActionPayload(
                    targetFileUri = "file:///workspace/router.go",
                    description = "Update router",
                    additions = 4,
                    deletions = 1,
                ),
            ),
        )
        val stoppedAnchors = TurnChangesAnchorResolver.resolve(stoppedSteps, isConversationRunning = false)
        assertEquals(1, stoppedAnchors.size)
        assertTrue(stoppedAnchors[0].hasEditOrCommand)
    }
}
