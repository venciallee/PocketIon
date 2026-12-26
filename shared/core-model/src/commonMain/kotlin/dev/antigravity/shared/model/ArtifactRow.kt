package dev.antigravity.shared.model

/** The tabs of Artifacts, in their order (`v2-ios-artifacts`, `v2-and-artifacts`). Swift twin: `ArtifactRow.swift`. */
public enum class ArtifactTab {
    ALL,
    DOCUMENTS,
    CODE,
    MEDIA,
    PULL_REQUESTS;

    /** "Docs 3". With large text the numbers go first ([showsCount] false), then the tabs scroll. */
    public fun label(count: Int, showsCount: Boolean, language: AppLanguage): String {
        val name = when (this) {
            ALL -> language.t("All", "全部")
            DOCUMENTS -> language.t("Docs", "文档")
            CODE -> language.t("Code", "代码")
            MEDIA -> language.t("Media", "媒体")
            PULL_REQUESTS -> language.t("PRs", "PR")
        }
        return if (showsCount) "$name $count" else name
    }
}

/** "Code changes · 4 files" */
public fun codeChangesTitle(fileCount: Int, language: AppLanguage): String =
    language.t(if (fileCount == 1) "Code changes · 1 file" else "Code changes · $fileCount files", "代码变更 · $fileCount 个文件")

/** "+128 −14", with a real minus. A side without lines is left out; `null` when nothing is known. */
public fun changedLines(additions: Int, deletions: Int): String? = listOfNotNull(
    additions.takeIf { it > 0 }?.let { "+$it" },
    deletions.takeIf { it > 0 }?.let { "−$it" },
).joinToString(" ").ifEmpty { null }

/** Under the title of a document: what it waits for, else its version, its comments and what it is about. */
public fun ArtifactSnapshot.rowLine(commentCount: Int, language: AppLanguage): SheetRowLine {
    if (requestFeedback) {
        return SheetRowLine(
            listOf(
                SheetRowLine.Part(language.t("Draft", "草稿")),
                SheetRowLine.Part(UeWords.needsReview(language), SheetRowLine.Tone.NEEDS_YOU),
            ),
        )
    }
    val about = summary.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
    val isVersioned = kind == ArtifactKind.IMPLEMENTATION_PLAN || kind == ArtifactKind.WALKTHROUGH
    if (!isVersioned) return SheetRowLine(about ?: FilePatchDiff.cleanDisplayFilePath(artifactPath))
    return SheetRowLine(
        listOfNotNull(
            "v$version",
            commentCount.takeIf { it > 0 }
                ?.let { language.t(if (it == 1) "1 comment" else "$it comments", "$it 条评论") },
            about,
        ).map { SheetRowLine.Part(it) },
    )
}
