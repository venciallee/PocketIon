package dev.antigravity.android.ui.review

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.AntigravityFileIconContainer
import dev.antigravity.android.core.ui.components.PocketIonInkButton
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.isLargeText
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.core.ui.theme.wholeLines
import dev.antigravity.shared.model.ArtifactKind
import dev.antigravity.shared.model.ArtifactSnapshot
import dev.antigravity.shared.model.FilePatchDiff
import dev.antigravity.shared.model.GitHubPullRequestInfo
import dev.antigravity.shared.model.SheetRowLine
import dev.antigravity.shared.model.UeWords
import dev.antigravity.shared.model.changedLines
import dev.antigravity.shared.model.rowLine

/** A document, a picture or a recording. Its badge says what it is, its second line how it stands. */
@Composable
internal fun ArtifactDocumentRow(artifact: ArtifactSnapshot, commentCount: Int, onClick: () -> Unit) {
    val isMedia = artifact.kind == ArtifactKind.IMAGE_ASSET || artifact.kind == ArtifactKind.VIDEO_ASSET
    PocketIonListRow(
        title = artifact.title,
        line = artifact.rowLine(commentCount, LocalAppLanguage.current),
        lineTag = "artifact-row-line-${artifact.artifactPath}",
        onClick = onClick,
        leadingContent = {
            PocketIonLeadingIconBox(
                icon = artifactIcon(artifact.kind),
                slot = if (isMedia) PocketIonAccentSlot.CYAN else PocketIonAccentSlot.VIOLET,
            )
        },
    )
}

private fun artifactIcon(kind: ArtifactKind): ImageVector = when (kind) {
    ArtifactKind.PDF_DOCUMENT -> Icons.Rounded.PictureAsPdf
    ArtifactKind.IMAGE_ASSET -> Icons.Rounded.Image
    ArtifactKind.VIDEO_ASSET -> Icons.Rounded.Movie
    ArtifactKind.GENERATIVE_UI_HTML, ArtifactKind.URL_BOOKMARK -> Icons.Rounded.Public
    ArtifactKind.JUPYTER_NOTEBOOK -> Icons.Rounded.Code
    else -> Icons.Rounded.Description
}

/** A pull request the conversation opened. It opens in the browser. */
@Composable
internal fun ArtifactPullRequestRow(pr: GitHubPullRequestInfo, onClick: () -> Unit) {
    val style = LocalPocketIonStyle.current
    val language = LocalAppLanguage.current
    val state = when (pr.normalizedState) {
        "OPEN" -> UeWords.prOpen(language) to PocketIonAccentSlot.EMERALD
        "MERGED" -> UeWords.prMerged(language) to PocketIonAccentSlot.VIOLET
        "CLOSED" -> UeWords.prClosed(language) to PocketIonAccentSlot.CORAL
        "DRAFT" -> UeWords.draft(language) to PocketIonAccentSlot.NEUTRAL
        else -> null
    }
    val checks = pr.checksStatus.takeIf { it.isNotBlank() }?.let { tr("Checks: $it", "检查：$it") }
    val rest = listOfNotNull(pr.title.takeIf { it.isNotBlank() }, checks).joinToString(SheetRowLine.SEPARATOR)
    val line = buildAnnotatedString {
        if (state != null) withStyle(SpanStyle(color = state.second.textColor(style.colors))) { append(state.first) }
        if (state != null && rest.isNotEmpty()) append(SheetRowLine.SEPARATOR)
        append(rest)
    }
    PocketIonListRow(
        title = listOf(pr.resolvedOwnerRepo, "#${pr.number}").filter { it.isNotBlank() }.joinToString(" "),
        subtitleContent = {
            Text(
                text = line,
                style = style.typography.rowSubtitle.wholeLines(),
                color = style.colors.inkSecondary,
                maxLines = if (isLargeText()) Int.MAX_VALUE else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("artifact-row-line-pr-${pr.number}"),
            )
        },
        onClick = onClick,
        leadingContent = {
            PocketIonLeadingIconBox(
                icon = pullRequestGlyph(pr.normalizedState),
                slot = state?.second ?: PocketIonAccentSlot.NEUTRAL,
            )
        },
        modifier = Modifier.testTag("btn-overview-open-pull-request-${pr.number}"),
    )
}

private fun pullRequestGlyph(normalizedState: String): ImageVector = when (normalizedState) {
    "MERGED" -> LineGlyphs.PrMerged
    "DRAFT" -> LineGlyphs.PrDraft
    "CLOSED" -> LineGlyphs.PrClosed
    else -> LineGlyphs.PrOpen
}

/** A changed file. With large text its numbers go under its name, so that both stay whole. */
@Composable
internal fun ArtifactCodeChangeRow(filePath: String, additions: Int, deletions: Int, onClick: () -> Unit) {
    val style = LocalPocketIonStyle.current
    val path = remember(filePath) { FilePatchDiff.cleanDisplayFilePath(filePath) }
    val folder = path.substringBeforeLast('/', missingDelimiterValue = "")
    val hasCounts = changedLines(additions, deletions) != null
    val isLarge = isLargeText()
    PocketIonListRow(
        title = path.substringAfterLast('/').ifBlank { path },
        subtitleContent = if (folder.isEmpty() && !(isLarge && hasCounts)) {
            null
        } else {
            {
                Column {
                    if (isLarge) ChangedLinesText(additions, deletions)
                    if (folder.isNotEmpty()) {
                        Text(
                            text = folder,
                            style = style.typography.rowSubtitle.wholeLines(),
                            color = style.colors.inkSecondary,
                            maxLines = if (isLarge) Int.MAX_VALUE else 1,
                            // The end of a path says more than its beginning.
                            overflow = TextOverflow.StartEllipsis,
                        )
                    }
                }
            }
        },
        trailingContent = if (hasCounts && !isLarge) {
            { ChangedLinesText(additions, deletions) }
        } else {
            null
        },
        onClick = onClick,
        leadingContent = { AntigravityFileIcon(path = filePath, container = AntigravityFileIconContainer.ANDROID_ROW_BOX) },
    )
}

/** Added lines in green, removed ones in red. Nothing when nobody knows. */
@Composable
internal fun ChangedLinesText(additions: Int, deletions: Int, modifier: Modifier = Modifier) {
    val lines = changedLines(additions, deletions) ?: return
    val style = LocalPocketIonStyle.current
    val added = SpanStyle(color = PocketIonAccentSlot.EMERALD.textColor(style.colors))
    val removed = SpanStyle(color = PocketIonAccentSlot.CORAL.textColor(style.colors))
    Text(
        text = buildAnnotatedString {
            lines.split(' ').forEachIndexed { index, part ->
                if (index > 0) append(' ')
                withStyle(if (part.startsWith('+')) added else removed) { append(part) }
            }
        },
        style = style.typography.mono14,
        maxLines = 1,
        softWrap = false,
        modifier = modifier,
    )
}

@Composable
internal fun ReviewAllChangesButton(onClick: () -> Unit) {
    PocketIonInkButton(
        text = tr("Review all changes", "审查全部变更"),
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().testTag("btn-overview-open-diff-review"),
    )
}
