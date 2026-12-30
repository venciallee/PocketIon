package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UrlArtifactBookmarkTest {

    @Test
    fun parseExtractsUrlTitleAndDescriptionFromUrlJson() {
        val raw = """
            {
              "url": "https://github.com/demo/repo/pull/916",
              "title": "Fix header jump",
              "description": "Keeps project subtitle stationary"
            }
        """.trimIndent()
        val parsed = UrlArtifactBookmark.parse(
            content = raw,
            artifactPath = "/home/user/.gemini/brain/cid/PR #916.url.json",
        )
        assertNotNull(parsed)
        assertEquals("https://github.com/demo/repo/pull/916", parsed.url)
        assertEquals("Fix header jump", parsed.title)
        assertEquals("Keeps project subtitle stationary", parsed.description)
        assertEquals("github.com", parsed.host)
    }

    @Test
    fun parseFallsBackToStrippedFilenameAndRejectsUnsafeSchemes() {
        val fromDirectUrl = UrlArtifactBookmark.parse(
            content = "https://www.example.com/docs/guide",
            artifactPath = "file:///tmp/brain/c1/Guide Doc.url.json",
        )
        assertNotNull(fromDirectUrl)
        assertEquals("Guide Doc", fromDirectUrl.title)
        assertEquals("example.com", fromDirectUrl.host)

        assertNull(
            UrlArtifactBookmark.parse(
                content = """{"url":"javascript:alert(1)","title":"Bad"}""",
                artifactPath = "/brain/c1/bad.url.json",
            ),
        )
        assertNull(
            UrlArtifactBookmark.parse(
                content = """{"url":"file:///etc/passwd","title":"Local"}""",
                artifactPath = "/brain/c1/local.url.json",
            ),
        )
        assertFalse(UrlArtifactBookmark.isUrlArtifactPath("/brain/c1/scratch/temp.url.json"))
    }

    @Test
    fun actionableUrlArtifactPromotesToStandaloneCardAndNeverCountsAsCodeEdit() {
        val steps = listOf(
            CascadeStep(
                cascadeId = "c1",
                stepIndex = 0,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Fix and open PR",
                createdAtEpochMs = 1_750_000_000_000L,
            ),
            CascadeStep(
                cascadeId = "c1",
                stepIndex = 1,
                type = CortexStepType.RUN_COMMAND,
                status = CortexStepStatus.DONE,
                runCommand = RunCommandPayload(
                    commandId = "cmd-1",
                    commandLine = "python3 scripts/ship-pr.py",
                    cwd = "/workspace",
                    exitCode = 0,
                ),
                createdAtEpochMs = 1_750_000_005_000L,
            ),
            CascadeStep(
                cascadeId = "c1",
                stepIndex = 2,
                type = CortexStepType.CODE_ACTION,
                status = CortexStepStatus.DONE,
                codeAction = CodeActionPayload(
                    targetFileUri = "/home/user/.gemini/brain/c1/PR #916.url.json",
                    description = "Bookmark PR #916",
                    additions = 5,
                    deletions = 0,
                    isArtifactFile = true,
                    fileContent = """{"url":"https://github.com/demo/repo/pull/916","title":"PR #916"}""",
                    isUserFacingArtifact = true,
                ),
                createdAtEpochMs = 1_750_000_010_000L,
            ),
            CascadeStep(
                cascadeId = "c1",
                stepIndex = 3,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                plannerResponse = PlannerResponsePayload(response = "Submitted PR #916."),
                createdAtEpochMs = 1_750_000_015_000L,
            ),
        )

        val raw = CascadeDisplayItem.buildDisplayItems(steps)
        assertEquals(4, raw.size)
        val work = raw[1] as CascadeDisplayItem.EvidenceGroup
        assertEquals(0, work.filesChangedCount)
        assertEquals(1, work.commandsCount)

        val card = raw[2] as CascadeDisplayItem.Single
        assertEquals(2, card.step.stepIndex)
        assertTrue(card.step.isStandaloneUrlArtifactCard)

        val folded = TurnFoldPolicy.fold(raw, isTrailingTurnActive = false)
        assertEquals(4, folded.size)
        assertTrue(folded[2] is CascadeDisplayItem.Single)
        assertEquals(2, (folded[2] as CascadeDisplayItem.Single).step.stepIndex)
    }

    @Test
    fun passiveUrlArtifactStaysFoldedAndNeverCountsAsEdit() {
        val steps = listOf(
            CascadeStep(
                cascadeId = "c1",
                stepIndex = 0,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Check docs",
                createdAtEpochMs = 1_750_000_000_000L,
            ),
            CascadeStep(
                cascadeId = "c1",
                stepIndex = 1,
                type = CortexStepType.CODE_ACTION,
                status = CortexStepStatus.DONE,
                codeAction = CodeActionPayload(
                    targetFileUri = "/home/user/.gemini/brain/c1/Reference.url.json",
                    description = "Save reference",
                    additions = 3,
                    deletions = 0,
                    isArtifactFile = true,
                    fileContent = """{"url":"https://example.com/docs","title":"Docs"}""",
                    isUserFacingArtifact = false,
                ),
                createdAtEpochMs = 1_750_000_005_000L,
            ),
            CascadeStep(
                cascadeId = "c1",
                stepIndex = 2,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                plannerResponse = PlannerResponsePayload(response = "Done."),
                createdAtEpochMs = 1_750_000_010_000L,
            ),
        )

        val items = CascadeDisplayItem.buildDisplayItems(steps)
        assertEquals(3, items.size)
        val group = items[1] as CascadeDisplayItem.EvidenceGroup
        assertEquals(0, group.filesChangedCount)
        assertFalse(steps[1].isStandaloneUrlArtifactCard)
    }

    @Test
    fun repeatedWritesToSameUrlArtifactInTurnDeduplicateInPlace() {
        val steps = listOf(
            CascadeStep(
                cascadeId = "c1",
                stepIndex = 0,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Ship",
                createdAtEpochMs = 1_750_000_000_000L,
            ),
            CascadeStep(
                cascadeId = "c1",
                stepIndex = 1,
                type = CortexStepType.CODE_ACTION,
                status = CortexStepStatus.DONE,
                codeAction = CodeActionPayload(
                    targetFileUri = "/home/user/.gemini/brain/c1/PR.url.json",
                    description = "Initial",
                    additions = 3,
                    deletions = 0,
                    isArtifactFile = true,
                    fileContent = """{"url":"https://github.com/demo/repo/pull/916","title":"Draft PR"}""",
                    isUserFacingArtifact = true,
                ),
                createdAtEpochMs = 1_750_000_005_000L,
            ),
            CascadeStep(
                cascadeId = "c1",
                stepIndex = 2,
                type = CortexStepType.CODE_ACTION,
                status = CortexStepStatus.DONE,
                codeAction = CodeActionPayload(
                    targetFileUri = "/home/user/.gemini/brain/c1/PR.url.json",
                    description = "Updated",
                    additions = 3,
                    deletions = 0,
                    isArtifactFile = true,
                    fileContent = """{"url":"https://github.com/demo/repo/pull/916","title":"Ready PR #916"}""",
                    isUserFacingArtifact = true,
                ),
                createdAtEpochMs = 1_750_000_010_000L,
            ),
        )

        val items = CascadeDisplayItem.buildDisplayItems(steps)
        assertEquals(2, items.size)
        val single = items[1] as CascadeDisplayItem.Single
        assertEquals(2, single.step.stepIndex)
        assertEquals("Ready PR #916", single.step.codeAction?.parsedUrlArtifact?.title)
    }

    @Test
    fun synthesizeFromStepsParsesUrlArtifactTitleUrlAndUserFacingFlag() {
        val steps = listOf(
            CascadeStep(
                cascadeId = "c1",
                stepIndex = 1,
                type = CortexStepType.CODE_ACTION,
                status = CortexStepStatus.DONE,
                codeAction = CodeActionPayload(
                    targetFileUri = "/home/user/.gemini/brain/c1/PR #916.url.json",
                    description = "Create URL artifact",
                    additions = 4,
                    deletions = 0,
                    isArtifactFile = true,
                    fileContent = """{"url":"https://github.com/demo/repo/pull/916","title":"Fix header jump","description":"PR ready"}""",
                    isUserFacingArtifact = true,
                ),
                createdAtEpochMs = 1_750_000_005_000L,
            ),
            CascadeStep(
                cascadeId = "c1",
                stepIndex = 2,
                type = CortexStepType.CODE_ACTION,
                status = CortexStepStatus.DONE,
                codeAction = CodeActionPayload(
                    targetFileUri = "/home/user/.gemini/brain/c1/Ref.url.json",
                    description = "Passive ref",
                    additions = 4,
                    deletions = 0,
                    isArtifactFile = true,
                    fileContent = """{"url":"https://example.com/spec","title":"Spec"}""",
                    isUserFacingArtifact = false,
                ),
                createdAtEpochMs = 1_750_000_010_000L,
            ),
        )

        val synthesized = ArtifactSnapshot.synthesizeFromSteps(steps)
        assertEquals(2, synthesized.size)
        val prSnap = synthesized[0]
        assertEquals(ArtifactKind.URL_BOOKMARK, prSnap.kind)
        assertEquals("Fix header jump", prSnap.title)
        assertEquals("https://github.com/demo/repo/pull/916", prSnap.content)
        assertEquals("PR ready", prSnap.summary)
        assertTrue(prSnap.userFacing)

        val refSnap = synthesized[1]
        assertFalse(refSnap.userFacing)
        assertFalse(refSnap.isUserVisibleArtifact)

        val visible = ArtifactSnapshot.mergeUserVisible(remote = emptyList(), steps = steps)
        assertEquals(listOf(prSnap.artifactPath), visible.map { it.artifactPath })
    }
}
