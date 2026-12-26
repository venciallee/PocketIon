package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ArtifactRowTest {
    private val en = AppLanguage.ENGLISH
    private val zh = AppLanguage.ZH_HANS

    private fun artifact(kind: ArtifactKind, summary: String = "", requestFeedback: Boolean = false, version: Int = 2) = ArtifactSnapshot(
        artifactPath = "/Users/dev/ledger-svc/plan.md",
        title = "Rate limiter design",
        summary = summary,
        kind = kind,
        content = "",
        requestFeedback = requestFeedback,
        version = version,
    )

    @Test
    fun needsReviewIsAnAmberWordInTheSecondLine() {
        val line = artifact(ArtifactKind.IMPLEMENTATION_PLAN, summary = "Token bucket", requestFeedback = true).rowLine(2, en)
        assertEquals(listOf(SheetRowLine.Part("Draft"), SheetRowLine.Part("Needs review", SheetRowLine.Tone.NEEDS_YOU)), line.parts)
        assertEquals("草稿 · 待审查", artifact(ArtifactKind.WALKTHROUGH, requestFeedback = true).rowLine(0, zh).text)
    }

    @Test
    fun aPlanSaysItsVersionItsCommentsAndWhatItIsAbout() {
        val plan = artifact(ArtifactKind.IMPLEMENTATION_PLAN)
        assertEquals("v2", plan.rowLine(0, en).text)
        assertEquals("v2 · 1 comment", plan.rowLine(1, en).text)
        assertEquals("v2 · 2 comments", plan.rowLine(2, en).text)
        assertEquals("v2 · 2 条评论", plan.rowLine(2, zh).text)
        assertEquals("v2 · 2 comments · Token bucket", plan.copy(summary = "\nToken bucket\nwith Redis").rowLine(2, en).text)
    }

    @Test
    fun anythingElseSaysWhatItIsAboutOrWhereItIs() {
        assertEquals("Browser recording", artifact(ArtifactKind.VIDEO_ASSET, summary = "Browser recording").rowLine(0, en).text)
        assertEquals(
            FilePatchDiff.cleanDisplayFilePath("/Users/dev/ledger-svc/plan.md"),
            artifact(ArtifactKind.TASK_LIST).rowLine(0, en).text,
        )
    }

    @Test
    fun tabsLoseTheirNumbersFirst() {
        assertEquals(listOf("All 8", "Docs 8", "Code 8", "Media 8", "PRs 8"), ArtifactTab.entries.map { it.label(8, true, en) })
        assertEquals(listOf("All", "Docs", "Code", "Media", "PRs"), ArtifactTab.entries.map { it.label(8, false, en) })
        assertEquals(listOf("全部 8", "文档 8", "代码 8", "媒体 8", "PR 8"), ArtifactTab.entries.map { it.label(8, true, zh) })
    }

    @Test
    fun codeChanges() {
        assertEquals("Code changes · 1 file", codeChangesTitle(1, en))
        assertEquals("Code changes · 4 files", codeChangesTitle(4, en))
        assertEquals("代码变更 · 4 个文件", codeChangesTitle(4, zh))
        assertEquals("+128 −14", changedLines(128, 14))
        assertEquals("+128", changedLines(128, 0))
        assertEquals("−14", changedLines(0, 14))
        assertNull(changedLines(0, 0))
    }
}
