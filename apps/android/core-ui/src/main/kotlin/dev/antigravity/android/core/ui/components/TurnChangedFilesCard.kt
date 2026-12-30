package dev.antigravity.android.core.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.TurnChangeFileSummary
import dev.antigravity.shared.model.TurnChangesFormatting
import dev.antigravity.shared.model.TurnChangesSummary
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Inline per-turn Changed Files card (`v2-ds-turn-changes`, `v2-and-chat-changes*`), placed
 * between a completed turn's answer and its footer actions (`16dp` above, `8dp` below).
 *
 * - Uses [ReplySurface] (`Corner.REPLY` 12dp, tonal fill, no border, no divider under header).
 * - Header toggle and `Review` (`Retry` when offline) are sibling clickables, never nested.
 * - Measures 1-line vs 2-line overflow cleanly (`SubcomposeLayout`): when too wide (320dp,
 *   large counts, 200% text), count + arrow stay on line 1 while `+A −D` and `Review` wrap
 *   to line 2 (start and end) so nothing is cut or shrunk.
 * - Expands in place with a lazy scrollable file list capped at `UeSpec.Changes.LIST` (`292dp`)
 *   and alpha-masked over `UeSpec.Changes.FADE` (`32dp`) wherever rows are clipped.
 */
@Composable
public fun PocketIonTurnChangedFilesCard(
    summary: TurnChangesSummary,
    projectRoot: String?,
    isExpanded: Boolean,
    offlineComputerName: String?,
    onToggleExpand: () -> Unit,
    onReview: () -> Unit,
    onSelectFile: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val lang = LocalAppLanguage.current
    val reducedMotion = style.reducedMotion

    val countText = remember(summary.fileCount, lang) {
        TurnChangesFormatting.formatFilesChanged(summary.fileCount, lang)
    }
    val additionsText = remember(summary.totalAdditions) {
        TurnChangesFormatting.formatAdditions(summary.totalAdditions)
    }
    val deletionsText = remember(summary.totalDeletions) {
        TurnChangesFormatting.formatDeletions(summary.totalDeletions)
    }
    val headerA11y = remember(summary.fileCount, summary.totalAdditions, summary.totalDeletions, lang) {
        TurnChangesFormatting.formatAccessibilityHeader(
            fileCount = summary.fileCount,
            additions = summary.totalAdditions,
            deletions = summary.totalDeletions,
            language = lang,
        )
    }
    val expandStateA11y = remember(isExpanded, lang) {
        TurnChangesFormatting.formatAccessibilityExpandState(isExpanded, lang)
    }
    val reviewButtonText = if (offlineComputerName == null) {
        UeWords.review(lang)
    } else {
        UeWords.retry(lang)
    }

    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 90f else 0f,
        animationSpec = if (isExpanded) {
            AntigravityMotion.Springs.defaultSpatial(reducedMotion = reducedMotion)
        } else {
            AntigravityMotion.Springs.fastSpatial(reducedMotion = reducedMotion)
        },
        label = "turn_changes_chevron",
    )

    ReplySurface(
        modifier = modifier.testTag("turn-changes-card-${summary.requestStepIndex}"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            TurnChangesMeasuredHeader(
                stepIndex = summary.requestStepIndex,
                countText = countText,
                additionsText = additionsText,
                deletionsText = deletionsText,
                reviewButtonText = reviewButtonText,
                isExpanded = isExpanded,
                chevronRotation = chevronRotation,
                reducedMotion = reducedMotion,
                headerA11y = headerA11y,
                expandStateA11y = expandStateA11y,
                onToggleExpand = onToggleExpand,
                onReview = onReview,
            )

            if (offlineComputerName != null) {
                Text(
                    text = UeWords.isOffline(offlineComputerName, lang),
                    style = style.reply.note,
                    color = colors.inkMuted,
                    modifier = Modifier
                        .padding(horizontal = spacing.s16)
                        .padding(bottom = spacing.s12)
                        .testTag("turn-changes-offline-${summary.requestStepIndex}"),
                )
            }

            if (reducedMotion) {
                AnimatedVisibility(
                    visible = isExpanded,
                    enter = fadeIn(animationSpec = tween(durationMillis = 200)),
                    exit = fadeOut(animationSpec = tween(durationMillis = 150)),
                ) {
                    TurnChangesFileList(
                        stepIndex = summary.requestStepIndex,
                        files = summary.files,
                        projectRoot = projectRoot,
                        onSelectFile = onSelectFile,
                    )
                }
            } else {
                AnimatedVisibility(
                    visible = isExpanded,
                    enter = expandVertically(
                        animationSpec = AntigravityMotion.Springs.defaultSpatial(
                            reducedMotion = false,
                            visibilityThreshold = androidx.compose.ui.unit.IntSize.VisibilityThreshold,
                        ),
                        expandFrom = Alignment.Top,
                    ) + fadeIn(animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = false)),
                    exit = shrinkVertically(
                        animationSpec = AntigravityMotion.Springs.fastSpatial(
                            reducedMotion = false,
                            visibilityThreshold = androidx.compose.ui.unit.IntSize.VisibilityThreshold,
                        ),
                        shrinkTowards = Alignment.Top,
                    ) + fadeOut(animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = false)),
                ) {
                    TurnChangesFileList(
                        stepIndex = summary.requestStepIndex,
                        files = summary.files,
                        projectRoot = projectRoot,
                        onSelectFile = onSelectFile,
                    )
                }
            }
        }
    }
}

@Composable
private fun TurnChangesMeasuredHeader(
    stepIndex: Int,
    countText: String,
    additionsText: String,
    deletionsText: String,
    reviewButtonText: String,
    isExpanded: Boolean,
    chevronRotation: Float,
    reducedMotion: Boolean,
    headerA11y: String,
    expandStateA11y: String,
    onToggleExpand: () -> Unit,
    onReview: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val inlineGapPx = with(LocalDensity.current) { spacing.s8.roundToPx() }

    val statsStyle = style.typography.bodyMedium.copy(
        fontWeight = FontWeight.Normal,
        fontFeatureSettings = "tnum",
    )
    val countStyle = style.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)

    SubcomposeLayout(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = UeSpec.Row.ONE.dp)
            .padding(horizontal = spacing.s16, vertical = spacing.s8),
    ) { constraints ->
        val maxWidth = constraints.maxWidth
        val loose = Constraints(minWidth = 0, maxWidth = Constraints.Infinity, minHeight = 0, maxHeight = Constraints.Infinity)

        val probeReview = subcompose("probe_review") {
            Box(modifier = Modifier.clearAndSetSemantics {}) {
                TurnChangesReviewButton(
                    text = reviewButtonText,
                    stepIndex = stepIndex,
                    onClick = onReview,
                    isProbe = true,
                )
            }
        }.first().measure(loose)

        val probeLeft = subcompose("probe_left") {
            Row(
                modifier = Modifier.clearAndSetSemantics {},
                horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = countText, style = countStyle, color = colors.inkReading, maxLines = 1)
                TurnChangesLineCounts(additionsText, deletionsText, statsStyle)
                TurnChangesChevron(isExpanded, chevronRotation, reducedMotion)
            }
        }.first().measure(loose)

        val fitsOnOneLine = probeLeft.width + inlineGapPx + probeReview.width <= maxWidth
        val contentPlaceables = subcompose("content_$fitsOnOneLine") {
            if (fitsOnOneLine) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = UeSpec.Button.BAR.dp)
                            .clickable(onClick = onToggleExpand)
                            .semantics {
                                contentDescription = headerA11y
                                stateDescription = expandStateA11y
                                role = Role.Button
                            }
                            .testTag("turn-changes-header-$stepIndex"),
                        horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = countText,
                            style = countStyle,
                            color = colors.inkReading,
                            maxLines = 1,
                        )
                        TurnChangesLineCounts(additionsText, deletionsText, statsStyle)
                        TurnChangesChevron(isExpanded, chevronRotation, reducedMotion)
                    }
                    TurnChangesReviewButton(
                        text = reviewButtonText,
                        stepIndex = stepIndex,
                        onClick = onReview,
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(spacing.s8),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = UeSpec.Button.BAR.dp)
                            .clickable(onClick = onToggleExpand)
                            .semantics {
                                contentDescription = headerA11y
                                stateDescription = expandStateA11y
                                role = Role.Button
                            }
                            .testTag("turn-changes-header-$stepIndex"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = countText,
                            style = countStyle,
                            color = colors.inkReading,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = spacing.s8),
                        )
                        TurnChangesChevron(isExpanded, chevronRotation, reducedMotion)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TurnChangesLineCounts(additionsText, deletionsText, statsStyle)
                        TurnChangesReviewButton(
                            text = reviewButtonText,
                            stepIndex = stepIndex,
                            onClick = onReview,
                        )
                    }
                }
            }
        }.map { it.measure(constraints.copy(minWidth = maxWidth, maxWidth = maxWidth)) }

        val height = contentPlaceables.maxOfOrNull { it.height } ?: max(probeLeft.height, probeReview.height)
        layout(maxWidth, height) {
            contentPlaceables.forEach { it.placeRelative(0, 0) }
        }
    }
}

@Composable
private fun TurnChangesLineCounts(
    additionsText: String,
    deletionsText: String,
    textStyle: androidx.compose.ui.text.TextStyle,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = additionsText,
            style = textStyle,
            color = colors.statusDone,
            maxLines = 1,
        )
        Text(
            text = deletionsText,
            style = textStyle,
            color = colors.statusError,
            maxLines = 1,
        )
    }
}

@Composable
private fun TurnChangesChevron(
    isExpanded: Boolean,
    rotation: Float,
    reducedMotion: Boolean,
) {
    val colors = LocalPocketIonStyle.current.colors
    Icon(
        imageVector = if (reducedMotion && isExpanded) LineGlyphs.ChevronDown else LineGlyphs.ChevronRight,
        contentDescription = null,
        tint = colors.inkMuted,
        modifier = Modifier
            .size(12.dp)
            .graphicsLayer {
                if (!reducedMotion) {
                    rotationZ = rotation
                }
            },
    )
}

@Composable
private fun TurnChangesReviewButton(
    text: String,
    stepIndex: Int,
    onClick: () -> Unit,
    isProbe: Boolean = false,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = UeSpec.Button.BAR.dp)
            .then(
                if (isProbe) {
                    Modifier
                } else {
                    Modifier
                        .clickable(role = Role.Button, onClick = onClick)
                        .testTag("turn-changes-review-$stepIndex")
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(colors.surfaceCapsule)
                .heightIn(min = UeSpec.Button.ROW.dp)
                .padding(horizontal = style.spacing.s16),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = style.reply.button,
                color = colors.inkReading,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun TurnChangesFileList(
    stepIndex: Int,
    files: List<TurnChangeFileSummary>,
    projectRoot: String?,
    onSelectFile: (String) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val listState = rememberLazyListState()
    val canScrollBackward by remember { derivedStateOf { listState.canScrollBackward } }
    val canScrollForward by remember { derivedStateOf { listState.canScrollForward } }
    val fadePx = with(LocalDensity.current) { UeSpec.Changes.FADE.dp.toPx() }
    val isLargeText = LocalDensity.current.fontScale >= 1.5f
    val statsStyle = style.typography.bodyMedium.copy(
        fontWeight = FontWeight.Normal,
        fontFeatureSettings = "tnum",
    )

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = UeSpec.Changes.LIST.dp)
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawWithContent {
                drawContent()
                if (canScrollBackward && fadePx > 0f) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black),
                            startY = 0f,
                            endY = fadePx.coerceAtMost(size.height / 2f),
                        ),
                        topLeft = Offset.Zero,
                        size = Size(size.width, fadePx.coerceAtMost(size.height / 2f)),
                        blendMode = BlendMode.DstIn,
                    )
                }
                if (canScrollForward && fadePx > 0f) {
                    val h = fadePx.coerceAtMost(size.height / 2f)
                    val topY = (size.height - h).coerceAtLeast(0f)
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Black, Color.Transparent),
                            startY = topY,
                            endY = size.height,
                        ),
                        topLeft = Offset(0f, topY),
                        size = Size(size.width, h),
                        blendMode = BlendMode.DstIn,
                    )
                }
            }
            .testTag("turn-changes-list-$stepIndex"),
    ) {
        itemsIndexed(
            items = files,
            key = { _, file -> file.uri },
        ) { index, file ->
            if (index > 0) {
                ReplyRowDivider()
            }
            val folder = remember(file.uri, projectRoot) { file.relativeFolder(projectRoot) }
            val displayFolder = remember(folder) { middleTruncateFolder(folder) }
            val a11y = remember(file, folder, lang) {
                TurnChangesFormatting.formatAccessibilityFileRow(
                    fileName = file.fileName,
                    folder = folder,
                    additions = file.additions,
                    deletions = file.deletions,
                    hasLineCounts = file.hasLineCounts,
                    language = lang,
                )
            }
            val addText = remember(file.additions) { TurnChangesFormatting.formatAdditions(file.additions) }
            val delText = remember(file.deletions) { TurnChangesFormatting.formatDeletions(file.deletions) }

            if (isLargeText) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { onSelectFile(file.uri) }
                        .heightIn(min = ReplyContentMetrics.RowHeight)
                        .padding(horizontal = ReplyContentMetrics.SurfacePadding, vertical = style.spacing.s8)
                        .semantics(mergeDescendants = true) {
                            contentDescription = a11y
                            role = Role.Button
                        }
                        .testTag("turn-changes-file-${file.fileName}"),
                    horizontalArrangement = Arrangement.spacedBy(style.spacing.androidRowLeadToTextGap),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(ReplyContentMetrics.RowIconSlot),
                        contentAlignment = Alignment.Center,
                    ) {
                        AntigravityFileIcon(
                            path = file.normalizedPath,
                            size = ReplyContentMetrics.RowIcon,
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(style.spacing.s4),
                    ) {
                        Text(
                            text = file.fileName,
                            style = style.reply.rowTitle,
                            color = colors.inkReading,
                        )
                        if (displayFolder.isNotEmpty()) {
                            Text(
                                text = displayFolder,
                                style = style.reply.note,
                                color = colors.inkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (file.hasLineCounts) {
                            TurnChangesLineCounts(addText, delText, statsStyle)
                        }
                    }
                }
            } else {
                ReplyRow(
                    name = file.fileName,
                    detail = displayFolder,
                    wrapsTitle = true,
                    onClick = { onSelectFile(file.uri) },
                    modifier = Modifier
                        .semantics(mergeDescendants = true) {
                            contentDescription = a11y
                            role = Role.Button
                        }
                        .testTag("turn-changes-file-${file.fileName}"),
                    trailing = if (file.hasLineCounts) {
                        {
                            TurnChangesLineCounts(addText, delText, statsStyle)
                        }
                    } else {
                        null
                    },
                    icon = {
                        AntigravityFileIcon(
                            path = file.normalizedPath,
                            size = ReplyContentMetrics.RowIcon,
                        )
                    },
                )
            }
        }
    }
}

/**
 * Shortens long project-relative folders in the middle (`services/…/transfers/limits/`) so both
 * the top-level module and innermost directory remain visible.
 */
internal fun middleTruncateFolder(folder: String, maxChars: Int = 34): String {
    if (folder.length <= maxChars) return folder
    val trimmed = folder.trimEnd('/')
    val segments = trimmed.split('/').filter { it.isNotEmpty() }
    if (segments.size >= 3) {
        val first = segments.first()
        val tailTwo = segments.takeLast(2).joinToString("/")
        val candidate = "$first/\u2026/$tailTwo/"
        if (candidate.length <= maxChars + 4) return candidate
        val tailOne = segments.last()
        return "$first/\u2026/$tailOne/"
    }
    val headLen = (maxChars - 1) / 2
    val tailLen = maxChars - 1 - headLen
    return folder.take(headLen) + "\u2026" + folder.takeLast(tailLen)
}
