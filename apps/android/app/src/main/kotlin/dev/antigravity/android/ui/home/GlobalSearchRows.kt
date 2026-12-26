package dev.antigravity.android.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.StatusDot
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.AntigravityExtendedColors
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.ui.time.LocalPageNow
import dev.antigravity.android.ui.time.RowTime
import dev.antigravity.shared.model.ConversationRowActivity
import dev.antigravity.shared.model.UeSpec

/** A section title on the card's own edge, 8dp above it (the list adds its 2dp row gap). */
@Composable
internal fun SearchSectionTitle(text: String, isFirst: Boolean, modifier: Modifier = Modifier) {
    val style = LocalPocketIonStyle.current
    Text(
        text = text,
        style = style.typography.titleSmall,
        color = style.colors.inkSecondary,
        maxLines = 1,
        modifier = modifier.padding(
            // The list puts its row gap above the title too
            top = if (isFirst) 0.dp else style.spacing.sectionGap - style.spacing.androidSegmentedRowGap,
            bottom = style.spacing.s6,
        ),
    )
}

/**
 * One conversation in Search (UE v5): its name, the project, and a word only when something is going on. The time sits at
 * the top right with the state's mark under it, so the names keep one left edge.
 */
@Composable
internal fun SearchConversationRow(
    cascadeId: String,
    title: String,
    project: String,
    updatedAtMs: Long?,
    activity: ConversationRowActivity?,
    segmentPosition: PocketIonSegmentedPosition,
    animated: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val word = activity?.localizedLabel(LocalAppLanguage.current.isChinese)
    val hasTime = LocalPageNow.current.isKnown(updatedAtMs)
    PocketIonListRow(
        title = title,
        titleWeight = FontWeight.Normal,
        segmentPosition = segmentPosition,
        onClick = onClick,
        modifier = modifier.testTag("search-result-$cascadeId"),
        subtitleContent = {
            Text(
                text = buildAnnotatedString {
                    append(project)
                    if (word != null) {
                        append(" · ")
                        withStyle(SpanStyle(color = activity.wordColor(colors))) { append(word) }
                    }
                },
                style = style.typography.rowSubtitle,
                color = colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = when {
            hasTime -> ({
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.Top) {
                    Box(modifier = Modifier.heightIn(min = style.spacing.s24), contentAlignment = Alignment.CenterEnd) {
                        RowTime(cascadeId = cascadeId, thenMs = updatedAtMs)
                    }
                    Box(modifier = Modifier.height(style.spacing.s20), contentAlignment = Alignment.CenterEnd) {
                        if (activity != null) {
                            SearchActivityMark(cascadeId = cascadeId, activity = activity, animated = animated)
                        }
                    }
                }
            })
            // Without a time the mark is alone and stands in the middle of the row.
            activity != null -> ({ SearchActivityMark(cascadeId = cascadeId, activity = activity, animated = animated) })
            else -> null
        },
    )
}

/** Only what waits for you or went wrong is coloured; the rest is plain. */
private fun ConversationRowActivity.wordColor(colors: AntigravityExtendedColors): Color = when (this) {
    ConversationRowActivity.NEEDS_APPROVAL -> PocketIonAccentSlot.AMBER.textColor(colors)
    ConversationRowActivity.SEND_FAILED, ConversationRowActivity.FAILED -> PocketIonAccentSlot.CORAL.textColor(colors)
    ConversationRowActivity.RETRYING_SEND,
    ConversationRowActivity.BACKGROUND_TASK,
    ConversationRowActivity.RUNNING,
    ConversationRowActivity.NEW_REPLY,
    -> colors.inkSecondary
}

/** The word next to the project already says it, so TalkBack skips the mark. */
@Composable
private fun SearchActivityMark(cascadeId: String, activity: ConversationRowActivity, animated: Boolean) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val quiet = Modifier.clearAndSetSemantics { }
    when (activity) {
        ConversationRowActivity.SEND_FAILED -> StatusDot(
            color = colors.slotCoral,
            size = style.metrics.statusDotSize,
            glow = false,
            modifier = Modifier.testTag("search-failed-dot-$cascadeId"),
        )
        ConversationRowActivity.FAILED ->
            StatusDot(color = colors.slotCoral, size = style.metrics.statusDotSize, glow = false, modifier = quiet)
        ConversationRowActivity.NEEDS_APPROVAL ->
            StatusDot(color = colors.slotAmber, size = style.metrics.statusDotSize, glow = false, modifier = quiet)
        ConversationRowActivity.NEW_REPLY ->
            StatusDot(color = colors.slotEmerald, size = style.metrics.statusDotSize, glow = false, modifier = quiet)
        ConversationRowActivity.BACKGROUND_TASK -> Icon(
            imageVector = LineGlyphs.Terminal,
            contentDescription = null,
            tint = colors.inkSecondary,
            modifier = Modifier.size(style.iconSizes.row),
        )
        ConversationRowActivity.RETRYING_SEND -> PocketIonBrandRingSpinner(
            size = UeSpec.Ring.INLINE.dp,
            tint = colors.slotAmber,
            animated = animated,
            modifier = quiet,
        )
        ConversationRowActivity.RUNNING -> PocketIonBrandRingSpinner(
            size = UeSpec.Ring.INLINE.dp,
            animated = animated,
            modifier = quiet,
        )
    }
}
