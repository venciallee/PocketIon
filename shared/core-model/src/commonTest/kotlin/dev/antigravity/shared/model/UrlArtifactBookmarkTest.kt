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
    fun actionableUrlArtifactFoldsIntoWorkedGroupAndSurfacesBelowReply() {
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
                    fileContent = """{"url":"https://github.com/demo/repo/pull/916","title":"Fix header jump (#916)"}""",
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

        // Must stay inside the single Worked group before the reply (never rendered between Worked and prose).
        val raw = CascadeDisplayItem.buildDisplayItems(steps)
        assertEquals(3, raw.size)
        val work = raw[1] as CascadeDisplayItem.EvidenceGroup
        assertEquals(0, work.filesChangedCount)
        assertEquals(1, work.commandsCount)
        assertEquals(listOf(1, 2), work.steps.map { it.stepIndex })

        val folded = TurnFoldPolicy.fold(raw, isTrailingTurnActive = false)
        assertEquals(3, folded.size)
        assertTrue(folded[1] is CascadeDisplayItem.EvidenceGroup)
        assertEquals(3, (folded[2] as CascadeDisplayItem.Single).step.stepIndex)

        // TurnDeliverableResolver surfaces the PR card below the reply step with `#` preserved in filename.
        val slots = TurnDeliverableResolver.resolve(
            steps = steps,
            remoteArtifacts = emptyList(),
            isConversationRunning = false,
            language = AppLanguage.ENGLISH,
        )
        val slot = assertNotNull(slots[steps[3].id])
        assertEquals(1, slot.visibleCards.size)
        val prCard = slot.visibleCards[0]
        assertEquals(TurnDeliverableKind.LINK, prCard.kind)
        assertEquals(TurnDeliverableGlyph.PULL_REQUEST, prCard.glyph)
        assertEquals("Fix header jump (#916)", prCard.title)
        assertEquals("Pull request #916 · github.com", prCard.secondLine.text)
        assertEquals("https://github.com/demo/repo/pull/916", prCard.url)
    }

    @Test
    fun passiveUrlArtifactStaysFoldedAndNeverSurfacesAsTurnDeliverable() {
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

        val slots = TurnDeliverableResolver.resolve(
            steps = steps,
            remoteArtifacts = emptyList(),
            isConversationRunning = false,
            language = AppLanguage.ENGLISH,
        )
        assertTrue(slots.isEmpty())
    }

    @Test
    fun repeatedWritesToSameUrlArtifactAndHashFilenamesResolveCleanlyBelowReply() {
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
                    targetFileUri = "/home/user/.gemini/brain/c1/PR #916.url.json",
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
                    targetFileUri = "/home/user/.gemini/brain/c1/PR #916.url.json",
                    description = "Updated",
                    additions = 3,
                    deletions = 0,
                    isArtifactFile = true,
                    fileContent = """{"url":"https://github.com/demo/repo/pull/916","title":"Ready PR #916"}""",
                    isUserFacingArtifact = true,
                ),
                createdAtEpochMs = 1_750_000_010_000L,
            ),
            CascadeStep(
                cascadeId = "c1",
                stepIndex = 3,
                type = CortexStepType.CODE_ACTION,
                status = CortexStepStatus.DONE,
                codeAction = CodeActionPayload(
                    targetFileUri = "/home/user/.gemini/brain/c1/PR #971.url.json",
                    description = "Second PR",
                    additions = 3,
                    deletions = 0,
                    isArtifactFile = true,
                    fileContent = """{"url":"https://github.com/demo/repo/pull/971","title":"Follow-up PR #971"}""",
                    isUserFacingArtifact = true,
                ),
                createdAtEpochMs = 1_750_000_012_000L,
            ),
            CascadeStep(
                cascadeId = "c1",
                stepIndex = 4,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                plannerResponse = PlannerResponsePayload(response = "Both PRs are ready."),
                createdAtEpochMs = 1_750_000_015_000L,
            ),
        )

        val items = CascadeDisplayItem.buildDisplayItems(steps)
        assertEquals(3, items.size)
        assertTrue(items[1] is CascadeDisplayItem.EvidenceGroup)
        assertEquals(0, (items[1] as CascadeDisplayItem.EvidenceGroup).filesChangedCount)

        // Two distinct `#` filenames (`PR #916.url.json` and `PR #971.url.json`) must not collide.
        val slot = assertNotNull(
            TurnDeliverableResolver.resolve(
                steps = steps,
                remoteArtifacts = emptyList(),
                isConversationRunning = false,
                language = AppLanguage.ENGLISH,
            )[steps[4].id],
        )
        assertEquals(2, slot.visibleCards.size)
        assertEquals("Ready PR #916", slot.visibleCards[0].title)
        assertEquals("Follow-up PR #971", slot.visibleCards[1].title)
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
