package dev.antigravity.android.ui.chat

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.PopupPositionProvider
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.TopBarPolicy
import dev.antigravity.shared.model.UeSpec
import kotlin.math.max

/** Where a conversation runs, for the second line of its bar. */
@Immutable
internal data class ConversationBarPlace(
    /** The project and the computer, with the computer's state if it can't be reached. */
    val label: String,
    val project: String,
    /** Its name alone, for TalkBack: next to a branch the line doesn't show it. */
    val computer: String,
    /** Blank if there is none. Then the line is [label]. */
    val branch: String = "",
    val isCloud: Boolean = false,
    /** A word for the computer's state, only if it can't be reached. */
    val state: String? = null,
) {
    val isOffline: Boolean get() = state != null
}

/**
 * What stands in the bar of a conversation in the place of a title: its name, and where it runs. Neither line gets
 * smaller: a name is nearly always too long, so it would always be small.
 *
 * Takes only what the two lines show, so a reply that is being written doesn't compose them again.
 *
 * @param place null until the conversation was sent. Then nothing stands under the name.
 * @param popover what a tap on the second line opens, anchored to it. See [rememberUnderPlaceLine].
 */
@Composable
internal fun ConversationBarTitle(
    name: String,
    place: ConversationBarPlace?,
    isPopoverOpen: Boolean,
    onPlaceClick: () -> Unit,
    popover: @Composable () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val isUnderBar =
        TopBarPolicy.titlePlace(LocalDensity.current.fontScale) == TopBarPolicy.TitlePlace.UNDER_BAR
    Column {
        Text(
            text = name,
            style = style.typography.titleLarge.copy(
                lineHeight = 30.sp,
                lineHeightStyle = ChatWholeLines,
                fontWeight = FontWeight.Medium,
            ),
            color = style.colors.inkReading,
            maxLines = if (isUnderBar) UeSpec.Bar.NAME_LINES else 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .semantics { heading() }
                .testTag("chat-nav-title"),
        )
        if (place != null) {
            // Its highlight reaches out on both sides; the words stand under the name.
            Box(modifier = Modifier.offset(x = -HighlightReach)) {
                PlaceLine(place = place, isUnderBar = isUnderBar, isPopoverOpen = isPopoverOpen, onClick = onPlaceClick)
                if (isPopoverOpen) popover()
            }
        }
    }
}

@Composable
private fun PlaceLine(place: ConversationBarPlace, isUnderBar: Boolean, isPopoverOpen: Boolean, onClick: () -> Unit) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val chevronRotation by animateFloatAsState(
        targetValue = if (isPopoverOpen) 180f else 0f,
        animationSpec = AntigravityMotion.Disclosure.chevronSpec(style.reducedMotion),
        label = "chat-subtitle-chevron",
    )
    val openHighlight = colors.inkReading.copy(alpha = if (colors.isDark) 0.12f else 0.08f)
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(style.radii.md12))
            .background(if (isPopoverOpen) openHighlight else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = HighlightReach, vertical = style.spacing.s2)
            .semantics(mergeDescendants = true) {
                contentDescription = listOf(place.project, place.branch, place.computer)
                    .filter { it.isNotBlank() }
                    .joinToString(", ")
                place.state?.let { stateDescription = it }
            }
            .testTag(if (place.isOffline) "btn-chat-header-reconnect" else "btn-chat-header-host-info"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(style.spacing.s4),
    ) {
        if (place.isOffline) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(colors.slotCoral)
                    .testTag("chat-env-badge"),
            )
        } else if (place.isCloud) {
            Icon(
                imageVector = SolidGlyphs.Cloud,
                contentDescription = null,
                tint = colors.slotIonBlue,
                modifier = Modifier
                    .size(13.dp)
                    .testTag("chat-env-badge"),
            )
        }
        // The arrow is measured first: whatever the names are, it says that the line can be tapped.
        Box(modifier = Modifier.weight(1f, fill = false)) { PlaceWords(place, isUnderBar) }
        Icon(
            imageVector = ChatGlyphs.ChevronDown,
            contentDescription = tr("Where it runs", "运行位置"),
            tint = colors.inkSecondary,
            modifier = Modifier
                .size(14.dp)
                .rotate(chevronRotation),
        )
    }
}

@Composable
private fun PlaceWords(place: ConversationBarPlace, isUnderBar: Boolean) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val textStyle = style.typography.bodyMedium.copy(lineHeightStyle = ChatWholeLines)
    val lines = if (isUnderBar) UeSpec.Bar.SUBTITLE_LINES else 1
    when {
        place.isOffline || place.branch.isBlank() -> Text(
            text = place.label,
            style = textStyle,
            color = if (place.isOffline) colors.slotCoralText else colors.inkSecondary,
            maxLines = lines,
            overflow = TextOverflow.Ellipsis,
        )
        // One text, so that the names go on to the next line where one of them ends.
        isUnderBar -> Text(
            text = buildAnnotatedString {
                append(place.project)
                withStyle(SpanStyle(color = colors.inkMuted)) { append("$NO_BREAK· ") }
                appendInlineContent(BRANCH_GLYPH)
                append(NO_BREAK + place.branch)
            },
            inlineContent = mapOf(
                BRANCH_GLYPH to InlineTextContent(Placeholder(13.sp, 13.sp, PlaceholderVerticalAlign.TextCenter)) {
                    BranchGlyph(Modifier.fillMaxSize())
                },
            ),
            style = textStyle,
            color = colors.inkSecondary,
            maxLines = lines,
            overflow = TextOverflow.Ellipsis,
        )
        else -> SharedLine(
            gap = style.spacing.s4,
            first = { OneLine(place.project, textStyle) },
            second = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(style.spacing.s4),
                ) {
                    Text(text = "·", style = textStyle, color = colors.inkMuted)
                    BranchGlyph(Modifier.size(13.dp))
                    OneLine(place.branch, textStyle, Modifier.weight(1f, fill = false))
                }
            },
        )
    }
}

@Composable
private fun OneLine(text: String, textStyle: TextStyle, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = textStyle,
        color = LocalPocketIonStyle.current.colors.inkSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
private fun BranchGlyph(modifier: Modifier) {
    Icon(
        imageVector = ChatGlyphs.TitleBranch,
        contentDescription = null,
        tint = LocalPocketIonStyle.current.colors.inkSecondary,
        modifier = modifier,
    )
}

/** Two names in one line. If both are long each has half of it, else the long one has all that the short one leaves. */
@Composable
private fun SharedLine(gap: Dp, first: @Composable () -> Unit, second: @Composable () -> Unit) {
    Layout(contents = listOf(first, second)) { (firsts, seconds), constraints ->
        val space = gap.roundToPx()
        val firstWish = firsts.single().maxIntrinsicWidth(constraints.maxHeight)
        val secondWish = seconds.single().maxIntrinsicWidth(constraints.maxHeight)
        val room = if (constraints.hasBoundedWidth) max(0, constraints.maxWidth - space) else firstWish + secondWish
        val one = firsts.single().measure(Constraints(maxWidth = max(room / 2, room - secondWish)))
        val two = seconds.single().measure(Constraints(maxWidth = room - one.width))
        val height = max(one.height, two.height)
        layout(one.width + space + two.width, height) {
            one.placeRelative(0, (height - one.height) / 2)
            two.placeRelative(one.width + space, (height - two.height) / 2)
        }
    }
}

/** Puts a popover directly under the second line, at every text size, and in line with its first word. */
@Composable
internal fun rememberUnderPlaceLine(): PopupPositionProvider {
    val density = LocalDensity.current
    return remember(density) {
        with(density) { UnderLine(start = HighlightReach.roundToPx(), gap = PopoverGap.roundToPx()) }
    }
}

internal data class UnderLine(val start: Int, val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset = IntOffset(
        x = when (layoutDirection) {
            LayoutDirection.Ltr -> anchorBounds.left + start
            LayoutDirection.Rtl -> anchorBounds.right - start - popupContentSize.width
        },
        y = anchorBounds.bottom + gap,
    )
}

private const val BRANCH_GLYPH = "branch"
private const val NO_BREAK = "\u00A0"
private val HighlightReach = 8.dp
private val PopoverGap = 4.dp
