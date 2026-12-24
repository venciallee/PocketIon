package dev.antigravity.android.ui.review

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DeviceHub
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import dev.antigravity.android.core.ui.components.AntigravityFileIcon
import dev.antigravity.android.core.ui.components.AntigravityFileIconContainer
import dev.antigravity.android.core.ui.components.AntigravityFileIconHelpers
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.ArtifactKind
import dev.antigravity.shared.model.ArtifactSnapshot
import dev.antigravity.shared.model.FilePatchDiff
import dev.antigravity.shared.model.GitHubPullRequestInfo

/** Board 111 M3 `r8` `32dp` Filter Chip with leading check icon on selection. */
@Composable
internal fun ArtifactsM3FilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val interactionSource = remember { MutableInteractionSource() }

    val bgColor by animateColorAsState(
        targetValue = if (selected) colors.surfaceActiveTab else Color.Transparent,
        animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = style.reducedMotion),
        label = "artifactsFilterChipBg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) Color.Transparent else colors.cardBorder,
        animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = style.reducedMotion),
        label = "artifactsFilterChipBorder",
    )

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(style.radii.chip),
        color = bgColor,
        border = BorderStroke(style.metrics.dividerThickness, borderColor),
        modifier = modifier
            .antigravityTactilePress(interactionSource = interactionSource)
            .semantics {
                role = Role.RadioButton
                this.selected = selected
            },
    ) {
        Row(
            modifier = Modifier
                .height(style.metrics.filterPillHeight)
                .padding(
                    start = if (selected) spacing.s8 else spacing.s12,
                    end = spacing.s12,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s6),
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = colors.inkReading,
                    modifier = Modifier.size(style.iconSizes.row),
                )
            }
            Text(
                text = label,
                style = style.typography.labelLarge,
                color = colors.inkReading,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/** A document, a picture or a recording. */
@Composable
internal fun ArtifactDocumentRow(artifact: ArtifactSnapshot, commentCount: Int, onClick: () -> Unit) {
    val colors = LocalPocketIonStyle.current.colors
    val lang = LocalAppLanguage.current
    val slot = when {
        artifact.requestFeedback -> PocketIonAccentSlot.AMBER
        artifact.kind == ArtifactKind.IMPLEMENTATION_PLAN -> PocketIonAccentSlot.VIOLET
        artifact.kind == ArtifactKind.WALKTHROUGH || artifact.kind == ArtifactKind.TASK_LIST -> PocketIonAccentSlot.EMERALD
        artifact.kind == ArtifactKind.PDF_DOCUMENT -> PocketIonAccentSlot.CORAL
        artifact.kind == ArtifactKind.GENERATIVE_UI_HTML ||
            artifact.kind == ArtifactKind.JUPYTER_NOTEBOOK ||
            artifact.kind == ArtifactKind.URL_BOOKMARK -> PocketIonAccentSlot.CYAN
        artifact.kind == ArtifactKind.IMAGE_ASSET || artifact.kind == ArtifactKind.VIDEO_ASSET -> PocketIonAccentSlot.ION_BLUE
        else -> PocketIonAccentSlot.NEUTRAL
    }
    val icon: ImageVector = when (artifact.kind) {
        ArtifactKind.PDF_DOCUMENT -> Icons.Rounded.PictureAsPdf
        ArtifactKind.IMAGE_ASSET -> Icons.Rounded.Image
        ArtifactKind.VIDEO_ASSET -> Icons.Rounded.Movie
        ArtifactKind.GENERATIVE_UI_HTML, ArtifactKind.URL_BOOKMARK -> Icons.Rounded.Public
        ArtifactKind.JUPYTER_NOTEBOOK -> Icons.Rounded.Code
        else -> Icons.Rounded.Description
    }
    val subtitle = remember(artifact, commentCount, lang) {
        buildArtifactRowSubtitle(artifact, commentCount, lang.isChinese)
    }
    PocketIonListRow(
        title = artifact.title,
        subtitle = subtitle,
        subtitleMaxLines = 1,
        showChevron = true,
        onClick = onClick,
        leadingContent = {
            PocketIonLeadingIconBox(icon = icon, slot = slot, containerColor = colors.androidIconBoxNeutral)
        },
    )
}

/** A pull request the conversation opened. It opens in the browser. */
@Composable
internal fun ArtifactPullRequestRow(pr: GitHubPullRequestInfo, onClick: () -> Unit) {
    val colors = LocalPocketIonStyle.current.colors
    val state = pr.normalizedState
    val slot = when (state) {
        "OPEN" -> PocketIonAccentSlot.EMERALD
        "MERGED" -> PocketIonAccentSlot.VIOLET
        "CLOSED" -> PocketIonAccentSlot.CORAL
        else -> PocketIonAccentSlot.NEUTRAL
    }
    val checks = pr.checksStatus.takeIf { it.isNotBlank() }?.let { tr("Checks: $it", "检查：$it") }
    PocketIonListRow(
        title = "#${pr.number}" + if (state != "UNKNOWN") " · $state" else "",
        subtitle = listOfNotNull(pr.title.takeIf { it.isNotBlank() }, checks).joinToString(" · "),
        subtitleMaxLines = 1,
        showChevron = true,
        onClick = onClick,
        leadingContent = {
            PocketIonLeadingIconBox(
                icon = Icons.Rounded.DeviceHub,
                slot = slot,
                containerColor = colors.androidIconBoxNeutral,
            )
        },
    )
}

@Composable
internal fun ArtifactCodeChangeRow(
    filePath: String,
    additions: Int,
    deletions: Int,
    onClick: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val displayPath = remember(filePath) { FilePatchDiff.cleanDisplayFilePath(filePath) }
    val fileName = remember(displayPath) { displayPath.substringAfterLast('/').ifBlank { displayPath } }
    val directory = remember(displayPath) {
        displayPath.substringBeforeLast('/', missingDelimiterValue = "").let {
            if (it.isEmpty()) "" else "$it/"
        }
    }
    val isTestFile = remember(filePath) { AntigravityFileIconHelpers.isTestFile(filePath) }

    // Its box is drawn by the sheet. The name keeps its own type and the numbers their place until the rows are done over.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = spacing.androidRowTwoLineHeight)
            .padding(horizontal = spacing.androidRowLeadingInset, vertical = spacing.s8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.androidRowLeadToTextGap),
    ) {
        AntigravityFileIcon(
            path = filePath,
            container = AntigravityFileIconContainer.ANDROID_ROW_BOX,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(spacing.s2),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s6),
            ) {
                Text(
                    text = fileName,
                    style = style.typography.mono14.copy(fontWeight = FontWeight.Medium),
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isTestFile) {
                    Surface(
                        shape = RoundedCornerShape(spacing.s6),
                        color = Color.Transparent,
                        border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
                    ) {
                        Text(
                            text = "test",
                            style = style.typography.labelSmall,
                            color = colors.inkSecondary,
                            modifier = Modifier.padding(horizontal = spacing.s6, vertical = spacing.s2),
                        )
                    }
                }
            }
            if (directory.isNotEmpty()) {
                Text(
                    text = directory,
                    style = style.typography.mono12,
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                )
            }
        }
        if (additions > 0 || deletions > 0) {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.s4)) {
                Text(
                    text = "+$additions",
                    style = style.typography.mono,
                    color = colors.diffAdditionText,
                    maxLines = 1,
                )
                Text(
                    text = "−$deletions",
                    style = style.typography.mono,
                    color = colors.diffDeletionText,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Added and removed lines of all files, at the end of the section's title. */
@Composable
internal fun ArtifactsChangeTotals(additions: Int, deletions: Int) {
    val style = LocalPocketIonStyle.current
    val type = style.typography.mono.copy(fontWeight = FontWeight.SemiBold)
    Row(horizontalArrangement = Arrangement.spacedBy(style.spacing.s6)) {
        Text(text = "+$additions", style = type, color = style.colors.diffAdditionText)
        Text(text = "−$deletions", style = type, color = style.colors.diffDeletionText)
    }
}

@Composable
internal fun ReviewAllChangesButton(onClick: () -> Unit) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(style.radii.buttonSmall),
            color = Color.Transparent,
            modifier = Modifier
                .defaultMinSize(minHeight = style.metrics.minTouchTarget)
                .testTag("btn-overview-open-diff-review"),
        ) {
            Row(
                modifier = Modifier.padding(
                    horizontal = spacing.s16,
                    vertical = spacing.s10,
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s6),
            ) {
                Text(
                    text = tr("Review all changes", "审查全部变更"),
                    style = style.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.inkReading,
                )
                Icon(
                    imageVector = LineGlyphs.ChevronRight,
                    contentDescription = null,
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(style.iconSizes.row),
                )
            }
        }
    }
}

private fun buildArtifactRowSubtitle(
    artifact: ArtifactSnapshot,
    commentCount: Int,
    isChinese: Boolean,
): String {
    if (artifact.summary.isNotBlank()) return artifact.summary
    return when {
        artifact.requestFeedback ->
            if (isChinese) "草稿 · 待你审阅" else "Draft · needs your review"
        artifact.kind == ArtifactKind.IMPLEMENTATION_PLAN -> buildList {
            add("v${artifact.version}")
            if (commentCount > 0) {
                add(if (isChinese) "$commentCount 条评论" else "$commentCount comments")
            }
        }.joinToString(" · ")
        artifact.kind == ArtifactKind.WALKTHROUGH ->
            if (isChinese) "已就绪 · v${artifact.version}" else "Ready · v${artifact.version}"
        else -> FilePatchDiff.cleanDisplayFilePath(artifact.artifactPath)
    }
}
