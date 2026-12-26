package dev.antigravity.android.ui.review

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonBannerTone
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonLeadingIconBox
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonSkeletonBox
import dev.antigravity.android.core.ui.components.PocketIonSkeletonListCard
import dev.antigravity.android.core.ui.components.PocketIonStateCard
import dev.antigravity.android.core.ui.components.PocketIonStatusBanner
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.domain.DiffLoadFailure
import dev.antigravity.shared.model.ComputerWords
import dev.antigravity.shared.model.UeWords

// Loading, syncing, stale/fallback, failure, empty, and hunk-gap states shared by
// `TurnDiffReviewScreen` and `SingleFileDiffSheet` (Board 116 + Board 154).
// iOS parity: `DiffLoadStateViews.swift`.

private val SkeletonWidthFractions = floatArrayOf(0.68f, 0.42f, 0.76f, 0.54f, 0.80f, 0.46f, 0.64f, 0.36f)

/** Shimmering placeholder code rows shown while a single file's patch lines are loading. */
@Composable
internal fun DiffSkeletonRows(
    rowCount: Int,
    modifier: Modifier = Modifier,
    seed: Int = 0,
) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics { },
        verticalArrangement = Arrangement.spacedBy(spacing.s4),
    ) {
        repeat(rowCount) { idx ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(spacing.s20)
                    .padding(horizontal = spacing.s16),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s12),
            ) {
                PocketIonSkeletonBox(
                    modifier = Modifier
                        .width(spacing.s24)
                        .height(spacing.s8),
                    cornerRadius = style.radii.xs4,
                )
                PocketIonSkeletonBox(
                    modifier = Modifier
                        .fillMaxWidth(SkeletonWidthFractions[(idx + seed) % SkeletonWidthFractions.size])
                        .height(spacing.s8),
                    cornerRadius = style.radii.xs4,
                )
            }
        }
    }
}

/** The lines of one file are on their way: bars where they will be, and a word only for TalkBack. */
@Composable
internal fun DiffLinesLoadingRows(modifier: Modifier = Modifier) {
    val what = UeWords.loading(tr("the changes of this file", "此文件的变更"), LocalAppLanguage.current)
    Box(
        modifier = modifier
            .testTag("diff-file-lines-loading")
            .semantics { contentDescription = what },
    ) {
        DiffSkeletonRows(rowCount = 4, seed = 2)
    }
}

/**
 * Board 116 `LOADING` card (`PocketIonSkeletonListCard` with shimmering file rows). It shows no word;
 * TalkBack says [contentDescription].
 */
@Composable
internal fun DiffLoadingSkeleton(
    contentDescription: String,
    modifier: Modifier = Modifier,
    rowCount: Int = 3,
) {
    val spacing = LocalPocketIonStyle.current.spacing
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.s12, vertical = spacing.s12)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.TopCenter,
    ) {
        PocketIonSkeletonListCard(rowCount = rowCount.coerceIn(2, 5))
    }
}

/** Board 116 `SYNCING` strip shown while fresher changes load behind already-visible content. */
@Composable
internal fun DiffSyncStrip(computerName: String?, modifier: Modifier = Modifier) {
    val spacing = LocalPocketIonStyle.current.spacing
    PocketIonStatusBanner(
        title = ComputerWords.fill(
            tr("Syncing changes from {name}", "正在从 {name} 同步变更"),
            computerName,
            LocalAppLanguage.current,
        ),
        tone = PocketIonBannerTone.SYNCING,
        modifier = modifier
            .padding(horizontal = spacing.s12, vertical = spacing.s6)
            .testTag("diff-sync-strip"),
    )
}

/** The Google sign-in has run out, so no computer was asked and none refused anything. */
private val DiffLoadFailure.needsGoogleSignIn: Boolean
    get() = kind == DiffLoadFailure.Kind.AUTH && listFailure?.isHostRefusal == false

@Composable
private fun defaultFailureTitle(failure: DiffLoadFailure, computerName: String?): String {
    val lang = LocalAppLanguage.current
    return when {
        failure.kind == DiffLoadFailure.Kind.UNSUPPORTED ->
            ComputerWords.fill(tr("{name} can’t load changes", "{name} 无法加载变更"), computerName, lang)
        failure.kind == DiffLoadFailure.Kind.AUTH && !failure.needsGoogleSignIn -> ComputerWords.refusedAccess(computerName, lang)
        else -> UeWords.couldnt(tr("load changes", "加载变更"), lang)
    }
}

@Composable
private fun failureMessage(failure: DiffLoadFailure, computerName: String?): String {
    val lang = LocalAppLanguage.current
    return when (failure.kind) {
        DiffLoadFailure.Kind.AUTH ->
            if (failure.needsGoogleSignIn) {
                UeWords.googleSignInExpired(lang)
            } else {
                ComputerWords.signInAgain(computerName, lang)
            }
        DiffLoadFailure.Kind.UNSUPPORTED, DiffLoadFailure.Kind.OTHER -> failure.detail
    }
}

/**
 * Board 116 `ERROR · 401 / 403` & general failure state card (`r16 surfaceElevated`, centered
 * `40×40dp r12` Coral Lock / Warning icon box, monochrome primary `"Retry"` capsule with refresh
 * icon), used when there is nothing else to show.
 */
@Composable
internal fun DiffLoadFailureView(
    failure: DiffLoadFailure,
    computerName: String?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = spacing.s12, vertical = spacing.s16)
            .testTag("diff-load-failed"),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(style.radii.card),
            color = colors.surfaceElevated,
            border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.s16, vertical = spacing.s20),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(spacing.s8),
            ) {
                PocketIonLeadingIconBox(
                    slot = PocketIonAccentSlot.CORAL,
                ) {
                    Icon(
                        imageVector = if (failure.kind == DiffLoadFailure.Kind.AUTH) {
                            Icons.Rounded.Lock
                        } else {
                            Icons.Rounded.WarningAmber
                        },
                        contentDescription = null,
                        tint = PocketIonAccentSlot.CORAL.textColor(colors),
                        modifier = Modifier.size(style.iconSizes.toolbar),
                    )
                }
                Text(
                    text = title ?: defaultFailureTitle(failure, computerName),
                    style = style.typography.bodyEmphasis,
                    color = colors.inkReading,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = failureMessage(failure, computerName),
                    style = style.typography.secondary,
                    color = colors.inkSecondary,
                    textAlign = TextAlign.Center,
                )
                if (failure.kind == DiffLoadFailure.Kind.AUTH && failure.detail.isNotBlank()) {
                    Text(
                        text = failure.detail,
                        style = style.typography.monoCompact,
                        color = colors.inkMuted,
                        textAlign = TextAlign.Center,
                    )
                }
                if (failure.kind != DiffLoadFailure.Kind.UNSUPPORTED) {
                    PocketIonPrimaryButton(
                        text = UeWords.retry(LocalAppLanguage.current),
                        onClick = onRetry,
                        size = PocketIonButtonSize.SMALL_40,
                        leadingIcon = Icons.Rounded.Refresh,
                        modifier = Modifier
                            .padding(top = spacing.s4)
                            .testTag("btn-diff-retry"),
                    )
                }
            }
        }
    }
}

/**
 * Board 116 `STALE · REFRESH FAILED` (amber tint + tonal Retry capsule) and `FALLBACK` (neutral
 * elevated card + info icon) banner shown above already-visible diff content.
 */
@Composable
internal fun DiffRefreshFailedBanner(
    failure: DiffLoadFailure,
    computerName: String?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val isFallback = failure.kind == DiffLoadFailure.Kind.UNSUPPORTED
    val lang = LocalAppLanguage.current
    val text = when (failure.kind) {
        DiffLoadFailure.Kind.AUTH -> if (failure.needsGoogleSignIn) {
            "${UeWords.couldntRefresh(lang)} · ${UeWords.googleSignInExpired(lang)}"
        } else {
            ComputerWords.fill(
                tr(
                    "{name} refused access · these may not be the latest changes",
                    "{name} 拒绝了访问，当前显示的可能不是最新变更",
                ),
                computerName,
                lang,
            )
        }
        DiffLoadFailure.Kind.UNSUPPORTED ->
            tr("Full diff unavailable · showing edits recorded in this conversation", "无法显示完整对比，以下是对话中记录的编辑")
        DiffLoadFailure.Kind.OTHER ->
            tr("Couldn’t refresh · these may not be the latest changes", "无法刷新，当前显示的可能不是最新变更")
    }

    val containerBg = if (isFallback) {
        colors.surfaceElevated
    } else {
        colors.slotAmber.copy(alpha = if (colors.isDark) 0.10f else 0.10f)
    }
    val borderColor = if (isFallback) {
        colors.cardBorder
    } else {
        colors.slotAmber.copy(alpha = 0.24f)
    }
    val textColor = if (isFallback) colors.inkBody else colors.slotAmberText

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = spacing.s12, end = spacing.s12, bottom = spacing.s8)
            .testTag("diff-refresh-failed-banner"),
        shape = RoundedCornerShape(style.radii.card),
        color = containerBg,
        border = BorderStroke(style.metrics.dividerThickness, borderColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = spacing.s14,
                    end = if (isFallback) spacing.s14 else spacing.s10,
                    top = spacing.s10,
                    bottom = spacing.s10,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s10),
        ) {
            Icon(
                imageVector = if (isFallback) Icons.Rounded.Info else Icons.Rounded.Warning,
                contentDescription = null,
                tint = if (isFallback) colors.inkSecondary else colors.slotAmber,
                modifier = Modifier.size(style.iconSizes.badge),
            )
            Text(
                text = text,
                style = style.typography.secondary.copy(fontWeight = FontWeight.Medium),
                color = textColor,
                modifier = Modifier.weight(1f),
            )
            if (!isFallback) {
                PocketIonSecondaryButton(
                    text = UeWords.retry(LocalAppLanguage.current),
                    onClick = onRetry,
                    size = PocketIonButtonSize.SMALL_40,
                    modifier = Modifier.testTag("btn-diff-banner-retry"),
                )
            }
        }
    }
}

/** Board 116 `EMPTY` card (`40×40dp r12` neutral doc icon box + title + subtitle). */
@Composable
internal fun DiffEmptyStateView(modifier: Modifier = Modifier) {
    val spacing = LocalPocketIonStyle.current.spacing
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = spacing.s12, vertical = spacing.s16)
            .testTag("diff-empty-state"),
        contentAlignment = Alignment.Center,
    ) {
        PocketIonStateCard(
            title = tr("No changed files yet", "暂无变更文件"),
            subtitle = tr(
                "Edits show up here as the agent makes them.",
                "Agent 修改文件后会显示在这里。",
            ),
            icon = Icons.Rounded.Description,
            iconSlot = PocketIonAccentSlot.NEUTRAL,
        )
    }
}

/**
 * Board 114 / 115 hunk separator:
 * - Centered `"N unchanged lines"` disclosure bar with chevron when hidden lines sit between hunks
 * - Italic monospace `@@ ... @@` hunk header aligned with the code column (`36dp + 14dp` gutter).
 */
@Composable
internal fun DiffHunkGapRow(
    header: String,
    hiddenLineCount: Int?,
    modifier: Modifier = Modifier,
    onExpandUnchanged: (() -> Unit)? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.surfaceCodeBlock),
    ) {
        if (hiddenLineCount != null && hiddenLineCount > 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = spacing.s28 + spacing.s2)
                    .then(
                        if (onExpandUnchanged != null) {
                            Modifier.clickable(onClick = onExpandUnchanged)
                        } else {
                            Modifier
                        },
                    )
                    .testTag("diff-hunk-gap"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s6, Alignment.CenterHorizontally),
            ) {
                Icon(
                    imageVector = LineGlyphs.ChevronDown,
                    contentDescription = null,
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(style.iconSizes.inline),
                )
                Text(
                    text = if (hiddenLineCount == 1) {
                        tr("1 unchanged line", "1 行未改动")
                    } else {
                        tr("$hiddenLineCount unchanged lines", "$hiddenLineCount 行未改动")
                    },
                    style = style.typography.bodySmall,
                    color = colors.inkSecondary,
                    maxLines = 1,
                )
            }
        }
        if (header.isNotBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = spacing.s12,
                        end = spacing.s12,
                        top = spacing.s4,
                        bottom = spacing.s4,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(modifier = Modifier.width(36.dp + 14.dp))
                Text(
                    text = header,
                    style = style.typography.monoCompact.copy(fontStyle = FontStyle.Italic),
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
