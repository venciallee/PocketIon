package dev.antigravity.android.ui.review

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Info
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
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonBannerTone
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonSkeletonBar
import dev.antigravity.android.core.ui.components.PocketIonSkeletonBox
import dev.antigravity.android.core.ui.components.PocketIonSkeletonListCard
import dev.antigravity.android.core.ui.components.PocketIonStateCard
import dev.antigravity.android.core.ui.components.PocketIonStateCardPlace
import dev.antigravity.android.core.ui.components.PocketIonStatusBanner
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.ui.LoadFailedCard
import dev.antigravity.android.ui.StateCardRoom
import dev.antigravity.android.ui.isFailure
import dev.antigravity.shared.domain.DiffLoadFailure
import dev.antigravity.shared.model.PageContent
import dev.antigravity.shared.model.SheetListFailure
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords

// Loading, syncing, stale/fallback, failure, empty, and hunk-gap states shared by
// `TurnDiffReviewScreen` and `SingleFileDiffSheet` (Board 116 + Board 154).
// iOS parity: `DiffLoadStateViews.swift`.

/**
 * Grey bars where the lines of one file will be: a line number, and code of different lengths.
 *
 * @param label what is loading, for TalkBack
 */
@Composable
internal fun DiffSkeletonRows(
    label: String,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalPocketIonStyle.current.spacing
    val description = UeWords.loading(label, LocalAppLanguage.current)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = description },
        verticalArrangement = Arrangement.spacedBy(spacing.s4),
    ) {
        repeat(UeSpec.Limit.SKELETON_ROWS) { index ->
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
                        .height(UeSpec.Bars.LINE.dp),
                    cornerRadius = UeSpec.Bars.LINE.dp / 2,
                )
                PocketIonSkeletonBar(
                    share = UeSpec.Bars.oneWidths[index % UeSpec.Bars.oneWidths.size],
                    height = UeSpec.Bars.LINE.dp,
                )
            }
        }
    }
}

/** Grey rows where the changed files will be. */
@Composable
internal fun DiffLoadingSkeleton(modifier: Modifier = Modifier) {
    val spacing = LocalPocketIonStyle.current.spacing
    PocketIonSkeletonListCard(
        label = tr("changed files", "变更文件"),
        lines = 2,
        hasLead = true,
        modifier = modifier.padding(horizontal = spacing.s12, vertical = spacing.s4),
    )
}

/** Board 116 `SYNCING` strip shown while fresher changes load behind already-visible content. */
@Composable
internal fun DiffSyncStrip(computerName: String, modifier: Modifier = Modifier) {
    val spacing = LocalPocketIonStyle.current.spacing
    PocketIonStatusBanner(
        title = tr("Syncing changes from $computerName", "正在从 $computerName 同步变更"),
        tone = PocketIonBannerTone.SYNCING,
        modifier = modifier
            .padding(horizontal = spacing.s12, vertical = spacing.s6)
            .testTag("diff-sync-strip"),
    )
}

/** The same for a card. A computer that has no such request says so itself. */
internal val DiffLoadFailure.reason: SheetListFailure
    get() = listFailure ?: SheetListFailure(SheetListFailure.Kind.OTHER, detail)

/** Why one file didn't come, for the card that says why changes didn't. */
internal fun SheetListFailure.asDiffFailure(): DiffLoadFailure = DiffLoadFailure(
    kind = if (kind == SheetListFailure.Kind.SIGN_IN) DiffLoadFailure.Kind.AUTH else DiffLoadFailure.Kind.OTHER,
    detail = detail,
    listFailure = this,
)

/**
 * No changes to show: why, or what comes here.
 *
 * @param failure why the last read failed. It stays while it is tried again
 * @param what "load changes" · "加载变更"
 */
@Composable
internal fun DiffNothingToReview(
    content: PageContent,
    failure: DiffLoadFailure?,
    computerName: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    what: String = tr("load changes", "加载变更"),
    place: PocketIonStateCardPlace = PocketIonStateCardPlace.PAGE,
    isTryingAgain: Boolean = false,
) {
    val spacing = LocalPocketIonStyle.current.spacing
    StateCardRoom(modifier = modifier.padding(horizontal = spacing.s12)) {
        when {
            !content.isFailure -> PocketIonStateCard(
                title = UeWords.noneYet(tr("changed files", "变更文件"), LocalAppLanguage.current),
                subtitle = tr("Edits show up here as the agent makes them.", "Agent 修改文件后会显示在这里。"),
                icon = Icons.Rounded.Description,
                place = place,
                modifier = Modifier.testTag("diff-empty-state"),
            )
            // It would fail the same way again, so there is no Retry.
            content == PageContent.FAILED && failure?.kind == DiffLoadFailure.Kind.UNSUPPORTED -> PocketIonStateCard(
                title = tr("This computer can’t load changes", "这台电脑不支持加载变更"),
                subtitle = failure.detail,
                icon = Icons.Rounded.WarningAmber,
                place = place,
                modifier = Modifier.testTag("diff-load-failed"),
            )
            else -> LoadFailedCard(
                content = content,
                computerName = computerName,
                what = what,
                place = place,
                failure = failure?.reason,
                isTryingAgain = isTryingAgain,
                onRetry = onRetry,
                retryTestTag = "btn-diff-retry",
                modifier = Modifier.testTag("diff-load-failed"),
            )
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
    computerName: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val isFallback = failure.kind == DiffLoadFailure.Kind.UNSUPPORTED
    val text = when (failure.kind) {
        DiffLoadFailure.Kind.AUTH ->
            tr("$computerName refused access · these may not be the latest changes", "$computerName 拒绝了访问，当前显示的可能不是最新变更")
        DiffLoadFailure.Kind.UNSUPPORTED ->
            tr("Full diff unavailable · showing edits recorded in this conversation", "这台电脑不支持完整对比，以下是对话中记录的编辑")
        DiffLoadFailure.Kind.OTHER ->
            tr("Couldn’t refresh · these may not be the latest changes", "未能刷新，当前显示的可能不是最新变更")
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
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!isFallback) {
                PocketIonSecondaryButton(
                    text = tr("Retry", "重试"),
                    onClick = onRetry,
                    size = PocketIonButtonSize.SMALL_40,
                    modifier = Modifier.testTag("btn-diff-banner-retry"),
                )
            }
        }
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
                    .height(spacing.s28 + spacing.s2)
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
