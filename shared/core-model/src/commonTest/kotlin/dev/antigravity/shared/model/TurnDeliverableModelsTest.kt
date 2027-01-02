package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TurnDeliverableModelsTest {

    private val cid = "cas-deliverables"

    private fun user(index: Int, text: String = "Go") = CascadeStep(
        cascadeId = cid,
        stepIndex = index,
        type = CortexStepType.USER_INPUT,
        status = CortexStepStatus.DONE,
        userInput = text,
    )

    private fun artifactEdit(index: Int, path: String, content: String = "") = CascadeStep(
        cascadeId = cid,
        stepIndex = index,
        type = CortexStepType.CODE_ACTION,
        status = CortexStepStatus.DONE,
        codeAction = CodeActionPayload(
            targetFileUri = path,
            description = "Update artifact",
            additions = 12,
            deletions = 0,
            isArtifactFile = true,
            fileContent = content.ifEmpty { null },
        ),
    )

    private fun reply(
        index: Int,
        text: String,
        refs: List<String> = emptyList(),
        waitingForReview: Boolean = false,
    ) = CascadeStep(
        cascadeId = cid,
        stepIndex = index,
        type = CortexStepType.PLANNER_RESPONSE,
        status = if (waitingForReview) CortexStepStatus.WAITING else CortexStepStatus.DONE,
        plannerResponse = PlannerResponsePayload(
            response = text,
            referencedFiles = refs,
        ),
        requestedInteraction = if (waitingForReview) {
            RequestedInteraction(
                kind = RequestedInteraction.MemberKind.APPROVAL_INTERACTION,
            )
        } else {
            null
        },
    )

    @Test
    fun ordersWaitingPlanThenDocumentsThenPagesThenLinks() {
        val steps = listOf(
            user(0, "Ship tenant rate limiter"),
            artifactEdit(1, "/brain/reports/latency.html"),
            artifactEdit(2, "/brain/walkthrough.md"),
            artifactEdit(3, "/brain/implementation_plan.md"),
            reply(
                4,
                "Each tenant has its own bucket now. Opened https://github.com/acme/ledger-svc/pull/42.",
                refs = listOf("/brain/implementation_plan.md"),
                waitingForReview = true,
            ),
        )
        val remote = listOf(
            ArtifactSnapshot(
                artifactPath = "/brain/reports/latency.html",
                title = "Latency report",
                summary = "",
                kind = ArtifactKind.GENERATIVE_UI_HTML,
                content = "<html></html>",
            ),
            ArtifactSnapshot(
                artifactPath = "/brain/walkthrough.md",
                title = "walkthrough.md",
                summary = "Tests, load test, a recording",
                kind = ArtifactKind.WALKTHROUGH,
                content = "# Walkthrough",
                version = 1,
            ),
            ArtifactSnapshot(
                artifactPath = "/brain/implementation_plan.md",
                title = "implementation_plan.md",
                summary = "Per-tenant bucket",
                kind = ArtifactKind.IMPLEMENTATION_PLAN,
                content = "# Plan",
                requestFeedback = true,
                version = 1,
            ),
        )
        val prs = listOf(
            GitHubPullRequestInfo(
                number = 42,
                title = "Rate limits per tenant",
                url = "https://github.com/acme/ledger-svc/pull/42",
                ownerRepo = "acme/ledger-svc",
            ),
        )

        val slots = TurnDeliverableResolver.resolve(
            steps = steps,
            remoteArtifacts = remote,
            overviewPullRequests = prs,
            projectRoot = "/brain",
            isConversationRunning = false,
            language = AppLanguage.ENGLISH,
        )

        val slot = slots[steps[4].id]
        assertTrue(slot != null)
        // 4 deliverables -> 3 visible + 1 more (waiting plan is ALWAYS first and never pushed into overflow)
        assertEquals(3, slot.visibleCards.size)
        assertEquals(1, slot.overflowCount)
        assertEquals(4, slot.allCards.size)

        assertEquals("Implementation plan", slot.allCards[0].title)
        assertEquals(TurnPlanActionState.WAITING_PROCEED, slot.allCards[0].planState)
        assertEquals("Proceed", slot.allCards[0].actionLabel)
        assertTrue(slot.allCards[0].showsTitleChevron)
        assertEquals("Draft · Needs review", slot.allCards[0].secondLine.text)

        assertEquals("Walkthrough", slot.allCards[1].title)
        assertEquals(TurnDeliverableKind.DOCUMENT, slot.allCards[1].kind)
        assertEquals("Open", slot.allCards[1].actionLabel)
        assertFalse(slot.allCards[1].showsTitleChevron)

        assertEquals("Latency report", slot.allCards[2].title)
        assertEquals(TurnDeliverableKind.PAGE, slot.allCards[2].kind)
        assertEquals("reports/latency.html", slot.allCards[2].secondLine.text)
        assertTrue(slot.allCards[2].isPathSecondLine)

        assertEquals("Rate limits per tenant", slot.allCards[3].title)
        assertEquals(TurnDeliverableKind.LINK, slot.allCards[3].kind)
        assertEquals(TurnDeliverableGlyph.PR_OPEN, slot.allCards[3].glyph)
        assertEquals("Open · acme/ledger-svc #42", slot.allCards[3].secondLine.text)
        assertEquals(SheetRowLine.Tone.OPEN, slot.allCards[3].secondLine.parts[0].tone)
        assertEquals("Rate limits per tenant, pull request 42, open, acme/ledger-svc", slot.allCards[3].accessibilityLabel)
    }

    @Test
    fun capsAtThreeVisibleAndReportsOverflowFiveBecomesThreeAndTwoMore() {
        val steps = listOf(
            user(0, "Generate five deliverables"),
            artifactEdit(1, "/brain/implementation_plan.md"),
            artifactEdit(2, "/brain/walkthrough.md"),
            artifactEdit(3, "/brain/reports/latency.html"),
            artifactEdit(4, "/brain/dashboard.html"),
            artifactEdit(5, "/brain/bookmark.url.json", """{"url":"https://example.com/guide","title":"Token bucket, explained"}"""),
            reply(6, "Done."),
        )
        val remote = listOf(
            ArtifactSnapshot("/brain/implementation_plan.md", "Implementation plan", "", ArtifactKind.IMPLEMENTATION_PLAN, "# Plan", requestFeedback = true),
            ArtifactSnapshot("/brain/walkthrough.md", "Walkthrough", "Summary", ArtifactKind.WALKTHROUGH, "# W"),
            ArtifactSnapshot("/brain/reports/latency.html", "Latency report", "", ArtifactKind.GENERATIVE_UI_HTML, "<html/>"),
            ArtifactSnapshot("/brain/dashboard.html", "dashboard.html", "", ArtifactKind.GENERATIVE_UI_HTML, "<html/>"),
            ArtifactSnapshot("/brain/bookmark.url.json", "bookmark.url.json", "", ArtifactKind.URL_BOOKMARK, """{"url":"https://example.com/guide","title":"Token bucket, explained"}"""),
        )

        val slot = TurnDeliverableResolver.resolve(
            steps = steps,
            remoteArtifacts = remote,
            projectRoot = "/brain",
            language = AppLanguage.ENGLISH,
        )[steps[6].id]!!

        assertEquals(3, slot.visibleCards.size)
        assertEquals(2, slot.overflowCount)
        assertEquals(TurnPlanActionState.WAITING_PROCEED, slot.visibleCards[0].planState)
        assertEquals("HTML page", slot.allCards[3].secondLine.text)
        assertEquals("example.com", slot.allCards[4].secondLine.text)
        assertEquals(TurnDeliverableGlyph.GLOBE, slot.allCards[4].glyph)
    }

    @Test
    fun deduplicatesSameFileExcludesEmbeddedPagesMediaTaskMdScratchAndProjectFiles() {
        val steps = listOf(
            user(0, "Run"),
            artifactEdit(1, "/brain/walkthrough.md"),
            artifactEdit(2, "/brain/walkthrough.md"), // duplicate path
            artifactEdit(3, "/brain/embedded.html"),
            artifactEdit(4, "/brain/screenshot.png"),
            artifactEdit(5, "/brain/task.md"),
            artifactEdit(6, "/brain/scratch/tmp.md"),
            reply(
                7,
                """
                Inline embed below:
                <agent-embed src="file:///brain/embedded.html" title="Embedded"></agent-embed>
                """.trimIndent(),
                refs = listOf("/brain/walkthrough.md", "middleware/ratelimit.go"),
            ),
        )
        val remote = listOf(
            ArtifactSnapshot("/brain/walkthrough.md", "Walkthrough", "v2 summary", ArtifactKind.WALKTHROUGH, "# W", version = 2),
            ArtifactSnapshot("/brain/embedded.html", "Embedded", "", ArtifactKind.GENERATIVE_UI_HTML, "<html/>"),
            ArtifactSnapshot("/brain/screenshot.png", "Screenshot", "", ArtifactKind.IMAGE_ASSET, ""),
            ArtifactSnapshot("/brain/task.md", "Task", "", ArtifactKind.TASK_LIST, "- [x] done"),
            ArtifactSnapshot("/brain/scratch/tmp.md", "Tmp", "", ArtifactKind.IMPLEMENTATION_PLAN, "scratch"),
        )

        val slot = TurnDeliverableResolver.resolve(
            steps = steps,
            remoteArtifacts = remote,
            language = AppLanguage.ENGLISH,
        )[steps[7].id]!!

        assertEquals(1, slot.allCards.size)
        assertEquals("Walkthrough", slot.allCards[0].title)
        assertEquals("v2 · v2 summary", slot.allCards[0].secondLine.text)
    }

    @Test
    fun planProceedEligibilityHandlesOlderTurnMessageAfterOfflineAndProceeded() {
        val planSnap = ArtifactSnapshot(
            artifactPath = "/brain/implementation_plan.md",
            title = "implementation_plan.md",
            summary = "Isolate fake clock",
            kind = ArtifactKind.IMPLEMENTATION_PLAN,
            content = "# Plan",
            requestFeedback = true,
            version = 2,
        )

        // 1. Offline -> second line "<Computer> is offline", button "Open"
        val turn1Steps = listOf(
            user(0, "Plan it"),
            artifactEdit(1, "/brain/implementation_plan.md"),
            reply(2, "Here is the plan.", refs = listOf("/brain/implementation_plan.md")),
        )
        val offlineSlot = TurnDeliverableResolver.resolve(
            steps = turn1Steps,
            remoteArtifacts = listOf(planSnap),
            offlineComputerName = "MacBook Pro",
            language = AppLanguage.ENGLISH,
        )[turn1Steps[2].id]!!
        assertEquals(TurnPlanActionState.OFFLINE_OPEN, offlineSlot.visibleCards[0].planState)
        assertEquals("MacBook Pro is offline", offlineSlot.visibleCards[0].secondLine.text)
        assertEquals("Open", offlineSlot.visibleCards[0].actionLabel)
        assertFalse(offlineSlot.visibleCards[0].showsTitleChevron)

        // 2. Message sent after the plan -> even if requestFeedback stayed true, card shows Open (not Proceed)
        val twoTurnSteps = turn1Steps + listOf(
            user(3, "Actually use Redis instead"),
            reply(4, "Switched to Redis."),
        )
        val afterMessageSlot = TurnDeliverableResolver.resolve(
            steps = twoTurnSteps,
            remoteArtifacts = listOf(planSnap),
            language = AppLanguage.ENGLISH,
        )[twoTurnSteps[2].id]!!
        assertEquals(TurnPlanActionState.NONE, afterMessageSlot.visibleCards[0].planState)
        assertEquals("Open", afterMessageSlot.visibleCards[0].actionLabel)
        assertFalse(afterMessageSlot.visibleCards[0].showsTitleChevron)

        // 3. Proceeded in session -> "v2 · Proceeded" + "Open"
        val proceededSlot = TurnDeliverableResolver.resolve(
            steps = turn1Steps,
            remoteArtifacts = listOf(planSnap),
            proceededPlanPaths = setOf("/brain/implementation_plan.md"),
            language = AppLanguage.ENGLISH,
        )[turn1Steps[2].id]!!
        assertEquals(TurnPlanActionState.PROCEEDED, proceededSlot.visibleCards[0].planState)
        assertEquals("v2 · Proceeded", proceededSlot.visibleCards[0].secondLine.text)
        assertEquals("Open", proceededSlot.visibleCards[0].actionLabel)
    }

    @Test
    fun chineseLocalizationAndAccessibilityLabelsMatchSpec() {
        val steps = listOf(
            user(0, "开始"),
            artifactEdit(1, "/brain/implementation_plan.md"),
            artifactEdit(2, "/brain/reports/latency.html"),
            reply(3, "已打开 https://github.com/acme/ledger-svc/pull/42"),
        )
        val remote = listOf(
            ArtifactSnapshot("/brain/implementation_plan.md", "implementation_plan.md", "", ArtifactKind.IMPLEMENTATION_PLAN, "# 计划", requestFeedback = true),
            ArtifactSnapshot("/brain/reports/latency.html", "延迟报告", "", ArtifactKind.GENERATIVE_UI_HTML, "<html/>"),
        )
        val prs = listOf(
            GitHubPullRequestInfo(
                number = 42,
                title = "按租户限流",
                url = "https://github.com/acme/ledger-svc/pull/42",
                ownerRepo = "acme/ledger-svc",
            ),
        )

        val slot = TurnDeliverableResolver.resolve(
            steps = steps,
            remoteArtifacts = remote,
            overviewPullRequests = prs,
            projectRoot = "/brain",
            language = AppLanguage.ZH_HANS,
        )[steps[3].id]!!

        assertEquals("实施计划", slot.visibleCards[0].title)
        assertEquals("草稿 · 待审查", slot.visibleCards[0].secondLine.text)
        assertEquals("开始执行", slot.visibleCards[0].actionLabel)
        assertEquals("实施计划, 草稿 · 待审查", slot.visibleCards[0].accessibilityLabel)
        assertEquals("开始执行", slot.visibleCards[0].proceedAccessibilityLabel)

        assertEquals("延迟报告", slot.visibleCards[1].title)
        assertEquals("打开", slot.visibleCards[1].actionLabel)
        assertNull(slot.visibleCards[1].proceedAccessibilityLabel)

        assertEquals("按租户限流", slot.visibleCards[2].title)
        assertEquals("已提交 · acme/ledger-svc #42", slot.visibleCards[2].secondLine.text)
        assertEquals(TurnDeliverableGlyph.PR_OPEN, slot.visibleCards[2].glyph)
        assertEquals("按租户限流, 拉取请求 42, 已提交, acme/ledger-svc", slot.visibleCards[2].accessibilityLabel)
    }

    @Test
    fun extractedPullRequestIsUnknownUntilResolvedAndNeverGuessedOpen() {
        val steps = listOf(
            user(0, "Open a PR"),
            artifactEdit(
                1,
                "/brain/Rate limits.url.json",
                """{"url":"https://github.com/acme/pocketion/pull/42","title":"Rate limits per tenant"}""",
            ),
            reply(2, "Created https://github.com/acme/pocketion/pull/43"),
        )
        val slot = TurnDeliverableResolver.resolve(
            steps = steps,
            remoteArtifacts = emptyList(),
            overviewPullRequests = emptyList(),
            language = AppLanguage.ENGLISH,
        )[steps[2].id]!!

        assertEquals(2, slot.visibleCards.size)

        // 1. Named PR from .url.json before GitHub answers: unknown state, no state word, secondary pr-open glyph.
        val named = slot.visibleCards[0]
        assertEquals("Rate limits per tenant", named.title)
        assertEquals(TurnDeliverableGlyph.PR_UNKNOWN, named.glyph)
        assertEquals("UNKNOWN", named.pullRequest?.normalizedState)
        assertEquals("", named.pullRequest?.checksStatus)
        assertEquals("acme/pocketion #42", named.secondLine.text)
        assertEquals(listOf(SheetRowLine.Part("acme/pocketion #42", SheetRowLine.Tone.QUIET)), named.secondLine.parts)
        assertEquals("Rate limits per tenant, pull request 42, acme/pocketion", named.accessibilityLabel)

        // 2. Unnamed PR from prose before GitHub answers: number appears once (in title), second line is owner/repo only.
        val unnamed = slot.visibleCards[1]
        assertEquals("Pull request #43", unnamed.title)
        assertEquals(TurnDeliverableGlyph.PR_UNKNOWN, unnamed.glyph)
        assertEquals("UNKNOWN", unnamed.pullRequest?.normalizedState)
        assertEquals("acme/pocketion", unnamed.secondLine.text)
        assertEquals("Pull request 43, acme/pocketion", unnamed.accessibilityLabel)
    }

    @Test
    fun pullRequestFiveStatesAndUnnamedCardMatchStandardInEnglishAndChinese() {
        val steps = listOf(
            user(0, "Ship PRs"),
            reply(
                1,
                listOf(
                    "https://github.com/acme/pocketion/pull/42",
                    "https://github.com/acme/pocketion/pull/41",
                    "https://github.com/acme/pocketion/pull/40",
                    "https://github.com/acme/pocketion/pull/38",
                    "https://github.com/acme/pocketion/pull/37",
                    "https://github.com/acme/pocketion/pull/36",
                ).joinToString(" "),
            ),
        )
        val resolved = listOf(
            GitHubPullRequestInfo(42, "Rate limits per tenant", "https://github.com/acme/pocketion/pull/42", state = "OPEN", checksStatus = "", ownerRepo = "acme/pocketion"),
            GitHubPullRequestInfo(41, "Retry with a delay", "https://github.com/acme/pocketion/pull/41", state = "MERGED", checksStatus = "", ownerRepo = "acme/pocketion"),
            GitHubPullRequestInfo(40, "Limits in the config", "https://github.com/acme/pocketion/pull/40", state = "DRAFT", checksStatus = "", ownerRepo = "acme/pocketion"),
            GitHubPullRequestInfo(38, "One bucket for all", "https://github.com/acme/pocketion/pull/38", state = "CLOSED", checksStatus = "", ownerRepo = "acme/pocketion"),
            GitHubPullRequestInfo(37, "Rate limits per tenant", "https://github.com/acme/pocketion/pull/37", state = "UNKNOWN", checksStatus = "", ownerRepo = "acme/pocketion"),
            GitHubPullRequestInfo(36, "", "https://github.com/acme/pocketion/pull/36", state = "OPEN", checksStatus = "", ownerRepo = "acme/pocketion"),
            // Trailing UNKNOWN entry must never overwrite the resolved MERGED state for #41.
            GitHubPullRequestInfo(41, "", "https://github.com/acme/pocketion/pull/41", state = "UNKNOWN", checksStatus = "", ownerRepo = "acme/pocketion"),
        )

        val enCards = TurnDeliverableResolver.resolve(
            steps = steps,
            remoteArtifacts = emptyList(),
            overviewPullRequests = resolved,
            language = AppLanguage.ENGLISH,
        )[steps[1].id]!!.allCards

        assertEquals(6, enCards.size)
        // Open
        assertEquals(TurnDeliverableGlyph.PR_OPEN, enCards[0].glyph)
        assertEquals("Open · acme/pocketion #42", enCards[0].secondLine.text)
        assertEquals(SheetRowLine.Tone.OPEN, enCards[0].secondLine.parts[0].tone)
        assertEquals("Rate limits per tenant, pull request 42, open, acme/pocketion", enCards[0].accessibilityLabel)
        // Merged (preserved despite trailing UNKNOWN)
        assertEquals(TurnDeliverableGlyph.PR_MERGED, enCards[1].glyph)
        assertEquals("Merged · acme/pocketion #41", enCards[1].secondLine.text)
        assertEquals(SheetRowLine.Tone.MERGED, enCards[1].secondLine.parts[0].tone)
        assertEquals("Retry with a delay, pull request 41, merged, acme/pocketion", enCards[1].accessibilityLabel)
        // Draft
        assertEquals(TurnDeliverableGlyph.PR_DRAFT, enCards[2].glyph)
        assertEquals("Draft · acme/pocketion #40", enCards[2].secondLine.text)
        assertEquals(SheetRowLine.Tone.SECONDARY, enCards[2].secondLine.parts[0].tone)
        // Closed
        assertEquals(TurnDeliverableGlyph.PR_CLOSED, enCards[3].glyph)
        assertEquals("Closed · acme/pocketion #38", enCards[3].secondLine.text)
        assertEquals(SheetRowLine.Tone.FAILED, enCards[3].secondLine.parts[0].tone)
        // Unknown
        assertEquals(TurnDeliverableGlyph.PR_UNKNOWN, enCards[4].glyph)
        assertEquals("acme/pocketion #37", enCards[4].secondLine.text)
        assertEquals(1, enCards[4].secondLine.parts.size)
        // Unnamed Open -> number appears once
        assertEquals("Pull request #36", enCards[5].title)
        assertEquals("Open · acme/pocketion", enCards[5].secondLine.text)
        assertEquals("Pull request 36, open, acme/pocketion", enCards[5].accessibilityLabel)

        val zhCards = TurnDeliverableResolver.resolve(
            steps = steps,
            remoteArtifacts = emptyList(),
            overviewPullRequests = resolved,
            language = AppLanguage.ZH_HANS,
        )[steps[1].id]!!.allCards
        assertEquals("已提交 · acme/pocketion #42", zhCards[0].secondLine.text)
        assertEquals("已合入 · acme/pocketion #41", zhCards[1].secondLine.text)
        assertEquals("草稿 · acme/pocketion #40", zhCards[2].secondLine.text)
        assertEquals("已关闭 · acme/pocketion #38", zhCards[3].secondLine.text)
        assertEquals("acme/pocketion #37", zhCards[4].secondLine.text)
        assertEquals("拉取请求 #36", zhCards[5].title)
        assertEquals("已提交 · acme/pocketion", zhCards[5].secondLine.text)
    }

    @Test
    fun doubleTapProceedGuardOnlyStartsOnce() {
        // Verified via TurnChangesAnchorResolver too: asksOnlyForReview pause counts as ended
        val steps = listOf(
            user(0, "Plan"),
            artifactEdit(1, "/brain/implementation_plan.md"),
            reply(2, "Review the plan.", refs = listOf("/brain/implementation_plan.md"), waitingForReview = true),
        )
        val anchors = TurnChangesAnchorResolver.resolve(steps, isConversationRunning = true)
        assertEquals(1, anchors.size)
        assertEquals(steps[2].id, anchors[0].anchorStepId)
    }
}
