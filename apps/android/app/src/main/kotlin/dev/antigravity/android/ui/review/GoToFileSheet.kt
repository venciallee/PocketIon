package dev.antigravity.android.ui.review

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.AntigravityFileIconContainer
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.SheetContentState
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.shared.model.FilePatchDiff
import dev.antigravity.shared.model.UeWords

/** The files of a review, to go to one of them. What is typed is looked for in the whole path. */
@Composable
internal fun GoToFileSheet(diffs: List<FilePatchDiff>, onSelect: (Int) -> Unit, onDismiss: () -> Unit) {
    val language = LocalAppLanguage.current
    var query by remember { mutableStateOf("") }
    val files = remember(diffs) { diffs.mapIndexed { index, diff -> ReviewFile(index, diff) } }
    val typed = query.trim()
    val found = remember(files, typed) { files.filter { it.path.contains(typed, ignoreCase = true) } }
    PocketIonModalSheet(
        kind = SheetKind.List,
        header = SheetHeader.Search(
            query = query,
            onQueryChange = { query = it },
            placeholder = language.t("Go to file", "跳转到文件"),
        ),
        onDismiss = onDismiss,
        modifier = Modifier.testTag("diff-file-switcher"),
        state = if (found.isEmpty()) {
            SheetContentState.Empty(UeWords.noMatches(typed, language), language.t("Try another word.", "换个词试试。"))
        } else {
            SheetContentState.Content
        },
    ) {
        section(key = "files") {
            items(found, key = { "${it.index}:${it.path}" }) { file -> ReviewFileRow(file) { onSelect(file.index) } }
        }
    }
}

/** @param index in the review, also while only a few are shown. */
private data class ReviewFile(val index: Int, val diff: FilePatchDiff) {
    val path: String = FilePatchDiff.cleanDisplayFilePath(diff.filePath)
    val name: String get() = path.substringAfterLast('/').ifBlank { path }
    val folder: String? get() = path.substringBeforeLast('/', missingDelimiterValue = "").takeIf { it.isNotEmpty() }
}

@Composable
private fun ReviewFileRow(file: ReviewFile, onClick: () -> Unit) {
    PocketIonListRow(
        title = file.name,
        subtitle = file.folder,
        onClick = onClick,
        leadingContent = {
            AntigravityFileIcon(path = file.path, container = AntigravityFileIconContainer.ANDROID_ROW_BOX)
        },
        trailingContent = if (file.diff.additions > 0 || file.diff.deletions > 0) {
            { ChangedLinesText(file.diff.additions, file.diff.deletions) }
        } else {
            null
        },
        modifier = Modifier.testTag("diff-file-row-${file.index}"),
    )
}
