package dev.antigravity.android.core.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.AntigravityExtendedColors
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot

/*
 * The parts every UE v5 page is made of (`v2-ds-pages`): section titles on the cards' own edge, the computer said once
 * as plain text, and everything on the right ending on one line.
 */

private const val FIELD_OUTLINE_ALPHA = 0.28f
private const val CONTROL_OUTLINE_ALPHA = 0.20f
private const val TONAL_FILL_ALPHA = 0.11f

/** Outline of a text field at rest. */
val AntigravityExtendedColors.fieldOutline: Color get() = inkReading.copy(alpha = FIELD_OUTLINE_ALPHA)

/** Outline of a chip or a picker button. */
val AntigravityExtendedColors.controlOutline: Color get() = inkReading.copy(alpha = CONTROL_OUTLINE_ALPHA)

/** Fill of a quiet button that sits on a card, one step above whatever card that is. */
val AntigravityExtendedColors.tonalFillOnCard: Color get() = inkReading.copy(alpha = TONAL_FILL_ALPHA)

private val SectionTitleMinHeight = 20.dp
private val HostDotSize = 7.dp

/** Empty space a chevron glyph has on each side inside its box; the box is pulled out by this much. */
private val RowChevronOverhang = 6.dp
private val MenuChevronOverhang = 4.dp

/**
 * Keeps the drawn size of small controls (32dp chips, 40dp buttons) as the layout size. Their touch area still grows to
 * 48dp: `clickable` extends it by itself.
 */
@Composable
fun PocketIonDrawnSizeLayout(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified, content = content)
}

/** Title line of a section, with an optional accessory that ends on the cards' right edge. */
@Composable
fun PocketIonPageSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    titleMaxLines: Int = 1,
) {
    val style = LocalPocketIonStyle.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = SectionTitleMinHeight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(style.spacing.s12),
    ) {
        Text(
            text = title,
            style = style.typography.titleSmall,
            color = style.colors.inkSecondary,
            maxLines = if (isLargeText()) Int.MAX_VALUE else titleMaxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        trailing?.invoke()
    }
}

/** A title and what belongs to it, 8dp apart. Sections themselves are `spacing.sectionGap` apart. */
@Composable
fun PocketIonPageSection(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    /** More than one for a sentence that must not be cut off when text is large. */
    titleMaxLines: Int = 1,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(LocalPocketIonStyle.current.spacing.s8),
    ) {
        PocketIonPageSectionHeader(title = title, trailing = trailing, titleMaxLines = titleMaxLines)
        content()
    }
}

/** The one note a page or form may end with. */
@Composable
fun PocketIonPageNote(text: String, modifier: Modifier = Modifier) {
    val style = LocalPocketIonStyle.current
    Text(
        text = text,
        style = style.typography.bodyMedium,
        color = style.colors.inkSecondary,
        modifier = modifier.fillMaxWidth(),
    )
}

/**
 * `● MacBook Pro`: which computer a list belongs to. Plain text, unless [onClick] opens a menu to switch.
 * [problem] is only passed when something is wrong (`Offline`); being online is the normal case and needs no word.
 */
@Composable
fun PocketIonHostLabel(
    name: String,
    slot: PocketIonAccentSlot,
    modifier: Modifier = Modifier,
    problem: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Row(
        modifier = modifier.then(if (onClick != null) Modifier.clickable(role = Role.DropdownList, onClick = onClick) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(style.spacing.s6),
    ) {
        StatusDot(color = slot.fillColor(colors), size = HostDotSize, glow = false)
        Text(
            text = name,
            style = style.typography.bodyMedium,
            color = colors.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (problem != null) {
            Text(
                text = problem,
                style = style.typography.bodyMedium,
                color = slot.textColor(colors),
                maxLines = 1,
            )
        }
        if (onClick != null) {
            Icon(
                imageVector = LineGlyphs.ChevronDown,
                contentDescription = null,
                tint = colors.inkSecondary,
                modifier = Modifier
                    .overhangEnd(MenuChevronOverhang)
                    .size(style.iconSizes.row),
            )
        }
    }
}

/** `›` at the end of a row. Its stroke, not its empty box, ends on the row's 16dp line. */
@Composable
fun PocketIonRowChevron(modifier: Modifier = Modifier) {
    val style = LocalPocketIonStyle.current
    Box(modifier = modifier.overhangEnd(RowChevronOverhang)) {
        Icon(
            imageVector = LineGlyphs.ChevronRight,
            contentDescription = null,
            tint = style.colors.inkMuted,
            modifier = Modifier.size(style.iconSizes.toolbar),
        )
    }
}

/** Lays the element out [amount] narrower than it is drawn, so its empty end side runs over the edge. */
fun Modifier.overhangEnd(amount: Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout((placeable.width - amount.roundToPx()).coerceAtLeast(0), placeable.height) {
        placeable.placeRelative(0, 0)
    }
}

/** The same at the start: the element's empty start side runs over the edge, so what is drawn stands on it. */
fun Modifier.overhangStart(amount: Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val over = amount.roundToPx()
    layout((placeable.width - over).coerceAtLeast(0), placeable.height) {
        placeable.placeRelative(-over, 0)
    }
}
