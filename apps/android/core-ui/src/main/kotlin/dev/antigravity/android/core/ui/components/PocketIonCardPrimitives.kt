package dev.antigravity.android.core.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.haptics.rememberAntigravityHaptics
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.android.core.ui.theme.wholeLines
import dev.antigravity.shared.model.SheetRowLine

/**
 * Position of a row inside an Android 16 Material 3 Expressive segmented group (Boards 005, 027,
 * 051, 098, 099, 100, 133): outer corners `radii.card`, inner corners `4dp`, separated by `2dp` gaps
 * with zero divider lines.
 */
enum class PocketIonSegmentedPosition {
    SINGLE,
    TOP,
    MIDDLE,
    BOTTOM,
    ;

    companion object {
        fun forIndex(index: Int, count: Int): PocketIonSegmentedPosition = when {
            count <= 1 -> SINGLE
            index == 0 -> TOP
            index >= count - 1 -> BOTTOM
            else -> MIDDLE
        }
    }
}

/**
 * Resolves the exact Android 16 Material 3 Expressive segmented corner shape for [position] using
 * Stage 1 [PocketIonRadii] tokens (`outer = 20dp`, `inner = 4dp`).
 */
@Composable
fun pocketIonSegmentedShape(
    position: PocketIonSegmentedPosition,
    outerRadius: Dp = LocalPocketIonStyle.current.radii.card,
    innerRadius: Dp = LocalPocketIonStyle.current.radii.xs4,
): Shape = when (position) {
    PocketIonSegmentedPosition.SINGLE -> RoundedCornerShape(outerRadius)
    PocketIonSegmentedPosition.TOP -> RoundedCornerShape(
        topStart = outerRadius,
        topEnd = outerRadius,
        bottomStart = innerRadius,
        bottomEnd = innerRadius,
    )
    PocketIonSegmentedPosition.MIDDLE -> RoundedCornerShape(innerRadius)
    PocketIonSegmentedPosition.BOTTOM -> RoundedCornerShape(
        topStart = innerRadius,
        topEnd = innerRadius,
        bottomStart = outerRadius,
        bottomEnd = outerRadius,
    )
}

/**
 * Vertical segmented card container (`2dp` gap, zero dividers, Board 005 Android 16 spec).
 */
@Composable
fun PocketIonSegmentedGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val style = LocalPocketIonStyle.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(style.spacing.androidSegmentedRowGap),
        content = content,
    )
}

/**
 * Solid grouped card container (`radii.card` corners, 1dp hairline border)
 * for classic grouped lists with inset dividers (Board 001 + Board 002).
 */
@Composable
fun PocketIonGroupedCard(
    modifier: Modifier = Modifier,
    containerColor: Color = LocalPocketIonStyle.current.colors.surfaceCard,
    borderColor: Color = LocalPocketIonStyle.current.colors.cardBorder,
    cornerRadius: Dp = LocalPocketIonStyle.current.profile.cardCornerRadius,
    content: @Composable ColumnScope.() -> Unit,
) {
    val style = LocalPocketIonStyle.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(cornerRadius),
        color = containerColor,
        border = if (borderColor.alpha > 0f) BorderStroke(style.metrics.dividerThickness, borderColor) else null,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            content = content,
        )
    }
}

/**
 * Single-source divider inset presets matching Board 005 exact text-edge alignment.
 */
enum class PocketIonDividerInset {
    /** Android 16 M3 row text edge (`16 + 40 + 16 = 72dp`). */
    ANDROID_ROW,

    /** Compact 34×28 capsule badge text edge (`16 + 34 + 12 = 62dp`). */
    CAPSULE_BADGE,

    /** Text-only leading inset (`16dp`). */
    TEXT_ONLY,

    /** Full-width hairline divider (`0dp`). */
    FULL,
}

/**
 * Single-source 1dp inset hairline divider aligned to Board 005 text edges.
 */
@Composable
fun PocketIonInsetDivider(
    modifier: Modifier = Modifier,
    inset: PocketIonDividerInset = PocketIonDividerInset.CAPSULE_BADGE,
    color: Color = LocalPocketIonStyle.current.colors.subtleDivider,
) {
    val style = LocalPocketIonStyle.current
    val startPadding = when (inset) {
        PocketIonDividerInset.ANDROID_ROW -> style.spacing.androidRowTextStartX
        PocketIonDividerInset.CAPSULE_BADGE -> style.spacing.compactRowDividerInset
        PocketIonDividerInset.TEXT_ONLY -> style.spacing.androidRowLeadingInset
        PocketIonDividerInset.FULL -> 0.dp
    }
    HorizontalDivider(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = startPadding),
        thickness = style.metrics.dividerThickness,
        color = color,
    )
}

/**
 * Android 16 Material 3 Expressive `40×40dp` `r12` leading icon container (Board 005 + `v2-ds-standard`)
 * with custom glyph content slot. Uses [PocketIonAccentSlot.androidIconBoxFill] (`16%` dark / `12%` light,
 * or neutral `androidIconBoxNeutral`).
 */
@Composable
fun PocketIonLeadingIconBox(
    slot: PocketIonAccentSlot,
    modifier: Modifier = Modifier,
    containerColor: Color? = null,
    content: @Composable () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val shape = RoundedCornerShape(style.radii.androidIconBox)
    val resolvedBg = containerColor ?: if (slot == PocketIonAccentSlot.NEUTRAL) neutralIconBoxColor() else slot.androidIconBoxFill(colors)

    Box(
        modifier = modifier
            .size(style.metrics.androidIconBoxSize)
            .clip(shape)
            .background(resolvedBg),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/**
 * Android 16 Material 3 Expressive `40×40dp` `r12` leading icon container with a `20dp` glyph
 * tinted in the slot's WCAG AA foreground color.
 */
@Composable
fun PocketIonLeadingIconBox(
    icon: ImageVector,
    slot: PocketIonAccentSlot,
    modifier: Modifier = Modifier,
    iconSize: Dp = LocalPocketIonStyle.current.metrics.androidIconBoxGlyphSize,
    containerColor: Color? = null,
    iconTint: Color? = null,
) {
    val colors = LocalPocketIonStyle.current.colors
    PocketIonLeadingIconBox(
        slot = slot,
        modifier = modifier,
        containerColor = containerColor,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint ?: slot.textColor(colors),
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * Row layout rhythm mode matching Board 005:
 * - [ANDROID_M3]: `16dp` inset, `40dp` lead slot, `16dp` gap (`text x = 72dp`), `56dp` / `72dp` height.
 * - [COMPACT_CAPSULE]: `16dp` inset, `34dp` lead slot, `12dp` gap (`text x = 62dp`), `54dp` / `60dp` height.
 */
enum class PocketIonRowRhythm {
    ANDROID_M3,
    COMPACT_CAPSULE,
}

/** The box of an icon without a colour of its own. On a sheet the row already has that colour, so there it is a wash. */
@Composable
internal fun neutralIconBoxColor(): Color {
    val colors = LocalPocketIonStyle.current.colors
    return if (LocalIsOnSheet.current) colors.iconBoxOnSheet else colors.androidIconBoxNeutral
}

/**
 * Unified PocketIon v2 list row enforcing Board 005 vertical text-edge alignment and exact M3 heights:
 * - Guarantees a single lead slot width down an entire stack (`40dp` Android M3 or `34dp` compact capsule)
 * - Supports segmented card position ([segmentPosition]), selected surface highlight ([selected]),
 *   destructive coral title ([isDestructive]), trailing value + chevron, or custom trailing content
 * - Tactile spring press scale honoring `LocalReducedMotion`.
 */
@Composable
fun PocketIonListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleMaxLines: Int = 2,
    /** Two for names that differ only at their end, a branch for example, or where large text must not be cut off. */
    titleLines: Int = 1,
    /** The state's dot in front of [subtitle], which then begins with the state. */
    subtitleDot: Color? = null,
    /** The second line in pieces, each in the colour of what it says. It takes the place of [subtitle]. */
    line: SheetRowLine? = null,
    lineTag: String? = null,
    trailingValue: String? = null,
    /** Only for a value that asks for something; a plain fact stays grey. */
    trailingValueColor: Color? = null,
    rhythm: PocketIonRowRhythm = PocketIonRowRhythm.ANDROID_M3,
    segmentPosition: PocketIonSegmentedPosition? = null,
    containerColor: Color? = null,
    selected: Boolean = false,
    isDestructive: Boolean = false,
    showChevron: Boolean = false,
    /** On a sheet the row that is [selected] has its check without asking. */
    showCheckmark: Boolean = selected && LocalIsOnSheet.current,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
    titleWeight: FontWeight? = null,
    subtitleContent: (@Composable () -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    /** [title] as it is drawn, with colours and places where it may break. [title] stays what is read aloud. */
    titleParts: AnnotatedString? = null,
    /** [trailingValue] as it is read aloud: "2 hours ago" for "2h". */
    trailingValueSpoken: String? = null,
    /** The test tag of [trailingValue], wherever it stands. */
    trailingValueTag: String? = null,
    /** For a title or a subtitle with a time in it, what TalkBack says: `5 minutes ago` for `5m ago`. See [TimedLine]. */
    titleSpoken: String? = null,
    subtitleSpoken: String? = null,
    /** The colour of a state in the title, `Failed · 3h ago`. The time after it stays as it is. */
    titleWordsColor: Color? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val reducedMotion = style.reducedMotion
    val isOnSheet = LocalIsOnSheet.current
    // The boards draw 24 over 20. A page keeps the closer lines it has.
    fun lineStyle(text: TextStyle): TextStyle = if (isOnSheet) text.wholeLines() else text

    val hasSubtitle = subtitleContent != null || line != null || !subtitle.isNullOrBlank()
    // M3 list item: two and three line rows breathe 12dp above and below, with no gap between the lines.
    val isRoomy = hasSubtitle && rhythm == PocketIonRowRhythm.ANDROID_M3
    val verticalPadding = if (isRoomy) spacing.s12 else spacing.s8
    val leadingInset = when (rhythm) {
        PocketIonRowRhythm.ANDROID_M3 -> spacing.androidRowLeadingInset
        PocketIonRowRhythm.COMPACT_CAPSULE -> spacing.compactRowLeadingInset
    }
    val trailingInset = when (rhythm) {
        PocketIonRowRhythm.ANDROID_M3 -> spacing.androidRowTrailingInset
        PocketIonRowRhythm.COMPACT_CAPSULE -> spacing.compactRowTrailingInset
    }
    val leadSlotWidth = when (rhythm) {
        PocketIonRowRhythm.ANDROID_M3 -> spacing.androidRowLeadSlotWidth
        PocketIonRowRhythm.COMPACT_CAPSULE -> spacing.compactRowLeadSlotWidth
    }
    val leadGap = when (rhythm) {
        PocketIonRowRhythm.ANDROID_M3 -> spacing.androidRowLeadToTextGap
        PocketIonRowRhythm.COMPACT_CAPSULE -> spacing.compactRowLeadToTextGap
    }
    val minHeight = when (rhythm) {
        PocketIonRowRhythm.ANDROID_M3 ->
            if (hasSubtitle) spacing.androidRowTwoLineHeight else spacing.androidRowSingleLineHeight
        PocketIonRowRhythm.COMPACT_CAPSULE ->
            if (hasSubtitle) spacing.compactRowTwoLineHeight else spacing.compactRowSingleLineHeight
    }

    val resolvedBg by animateColorAsState(
        targetValue = when {
            containerColor != null -> containerColor
            selected -> colors.surfaceRowSelected
            segmentPosition != null -> if (isOnSheet) colors.surfacePopover else colors.surfaceRowBox
            else -> Color.Transparent
        },
        animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = reducedMotion),
        label = "listRowBg",
    )

    val titleColor = when {
        !enabled -> colors.inkMuted
        isDestructive -> colors.destructiveForeground
        else -> colors.inkReading
    }

    val rowShape = segmentPosition?.let { pocketIonSegmentedShape(it) }
    val baseModifier = modifier
        .fillMaxWidth()
        .defaultMinSize(minHeight = minHeight)
        .semantics {
            // Not "not selected" on every row that can't be: only a list to pick from has a selected one.
            if (selected) this.selected = true
            if (!enabled) disabled()
        }
        .then(if (rowShape != null) Modifier.clip(rowShape) else Modifier)
        .background(resolvedBg)
        .then(
            if (onClick != null) {
                Modifier
                    .combinedClickable(
                        enabled = enabled,
                        interactionSource = null,
                        indication = ripple(),
                        role = Role.Button,
                        onLongClickLabel = onLongClickLabel,
                        onLongClick = onLongClick,
                        onClick = onClick,
                    )
            } else {
                Modifier
            },
        )
        .padding(
            start = leadingInset,
            end = trailingInset,
            top = verticalPadding,
            bottom = verticalPadding,
        )

    val titleStyle = lineStyle(style.typography.rowTitle).copy(
        fontWeight = titleWeight ?: when {
            rhythm == PocketIonRowRhythm.COMPACT_CAPSULE -> FontWeight.SemiBold
            isOnSheet -> if (selected) FontWeight.SemiBold else FontWeight.Normal
            else -> FontWeight.Medium
        },
    )
    val value = trailingValue?.takeIf { it.isNotBlank() }
    val valueStyle = listRowValueStyle(asks = trailingValueColor != null, isTime = trailingValueSpoken != null)
    val valueColor = if (enabled) trailingValueColor ?: colors.inkSecondary else colors.inkMuted
    val valueModifier = if (trailingValueTag != null) Modifier.testTag(trailingValueTag) else Modifier
    // From here on nothing is cut; what stood beside the texts goes under them.
    val isLarge = isLargeText()
    val trailingGap = if (rhythm == PocketIonRowRhythm.ANDROID_M3) spacing.s16 else spacing.s4
    val checkSize = if (isOnSheet) style.iconSizes.androidBar else style.iconSizes.row
    val nameToFit = if (isOnSheet && !isLarge && value != null && titleLines > 1) {
        ListRowName(
            name = titleParts ?: AnnotatedString(title),
            nameStyle = titleStyle,
            lines = titleLines,
            value = value,
            valueStyle = valueStyle,
            taken = leadGap + (if (leadingContent != null) leadSlotWidth + leadGap else 0.dp) +
                (if (showCheckmark) checkSize + trailingGap else 0.dp),
        )
    } else {
        null
    }

    ListRowValuePlace(modifier = baseModifier, name = nameToFit, isUnder = isLarge) { rowModifier, valueIsUnder ->
        Row(
            modifier = rowModifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(leadGap),
        ) {
            if (leadingContent != null) {
                Box(
                    modifier = Modifier.width(leadSlotWidth),
                    contentAlignment = Alignment.Center,
                ) {
                    leadingContent()
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = if (isRoomy) Arrangement.Top else Arrangement.spacedBy(spacing.s2),
            ) {
                if (titleSpoken != null || titleWordsColor != null) {
                    TimedLine(
                        text = title,
                        spoken = titleSpoken,
                        style = titleStyle,
                        color = titleColor,
                        maxLines = if (isLarge) Int.MAX_VALUE else titleLines,
                        wordsColor = titleWordsColor,
                    )
                } else {
                    ListRowTitle(
                        title = title,
                        parts = titleParts,
                        style = titleStyle,
                        color = titleColor,
                        maxLines = if (isLarge) Int.MAX_VALUE else titleLines,
                    )
                }
                if (subtitleContent != null) {
                    subtitleContent()
                } else if (line != null) {
                    Text(
                        text = line.annotated(),
                        style = lineStyle(style.typography.rowSubtitle),
                        color = colors.inkSecondary,
                        maxLines = if (isLarge) Int.MAX_VALUE else 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (lineTag != null) Modifier.testTag(lineTag) else Modifier,
                    )
                } else if (hasSubtitle) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.s6),
                    ) {
                        if (subtitleDot != null) {
                            PocketIonStateDot(subtitleDot)
                        }
                        val subtitleStyle = lineStyle(style.typography.rowSubtitle)
                        if (subtitleSpoken != null) {
                            TimedLine(
                                text = subtitle.orEmpty(),
                                spoken = subtitleSpoken,
                                style = subtitleStyle,
                                color = colors.inkSecondary,
                                maxLines = if (isLarge) Int.MAX_VALUE else subtitleMaxLines,
                            )
                        } else {
                            Text(
                                text = subtitle.orEmpty(),
                                style = subtitleStyle,
                                color = colors.inkSecondary,
                                maxLines = if (isLarge) Int.MAX_VALUE else subtitleMaxLines,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (value != null && valueIsUnder) {
                    ListRowValue(value, trailingValueSpoken, valueColor, valueStyle, valueModifier, wraps = isLarge)
                }
            }

            val valueBeside = value?.takeIf { !valueIsUnder }
            if (trailingContent != null || valueBeside != null || showCheckmark || showChevron) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(trailingGap),
                ) {
                    if (valueBeside != null) ListRowValue(valueBeside, trailingValueSpoken, valueColor, valueStyle, valueModifier)
                    if (trailingContent != null) {
                        trailingContent()
                    }
                    if (showCheckmark) {
                        Icon(
                            imageVector = LineGlyphs.Tick,
                            contentDescription = null,
                            tint = colors.inkReading,
                            modifier = Modifier.size(checkSize),
                        )
                    }
                    if (showChevron) {
                        PocketIonRowChevron()
                    }
                }
            }
        }
    }
}

/** How something stands, in a sheet's page: a [SheetRowLine] that isn't in a row. */
@Composable
fun SheetRowLineText(line: SheetRowLine, modifier: Modifier = Modifier) {
    val style = LocalPocketIonStyle.current
    Text(
        text = line.annotated(),
        style = style.typography.rowSubtitle.wholeLines(),
        color = style.colors.inkSecondary,
        modifier = modifier,
    )
}

/** One text, so that it is read as one and cut only at its end. */
@Composable
private fun SheetRowLine.annotated(): AnnotatedString {
    val style = LocalPocketIonStyle.current
    val command = style.typography.mono12.toSpanStyle()
    return buildAnnotatedString {
        parts.forEachIndexed { index, part ->
            if (index > 0) append(SheetRowLine.SEPARATOR)
            val look = when (part.tone) {
                SheetRowLine.Tone.QUIET -> SpanStyle()
                SheetRowLine.Tone.COMMAND -> command
                SheetRowLine.Tone.NEEDS_YOU -> SpanStyle(color = PocketIonAccentSlot.AMBER.textColor(style.colors))
                SheetRowLine.Tone.FAILED -> SpanStyle(color = PocketIonAccentSlot.CORAL.textColor(style.colors))
            }
            withStyle(look) { append(part.text) }
        }
    }
}

/**
 * Nested surface card (Board 002, Board 051, Board 054): outer tonal elevated card (`surfacePopover` /
 * `surfaceElevated`, `24dp` or `radii.card` outer radius, 1dp hairline border, zero offscreen shadow) enclosing
 * a header slot, nested inner well/code surface (`surfaceCodeBlock` / `surfaceWell`, `12dp`/`14dp`),
 * and optional footer action slot.
 */
@Composable
fun PocketIonNestedSurfaceCard(
    modifier: Modifier = Modifier,
    outerContainerColor: Color = LocalPocketIonStyle.current.colors.surfacePopover,
    innerContainerColor: Color = LocalPocketIonStyle.current.colors.surfaceCodeBlock,
    borderColor: Color = LocalPocketIonStyle.current.colors.cardBorder,
    outerCornerRadius: Dp = LocalPocketIonStyle.current.radii.drawer,
    innerCornerRadius: Dp = LocalPocketIonStyle.current.radii.codeBlock,
    contentPadding: PaddingValues = PaddingValues(LocalPocketIonStyle.current.spacing.s16),
    header: (@Composable ColumnScope.() -> Unit)? = null,
    innerContent: (@Composable ColumnScope.() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(outerCornerRadius),
        color = outerContainerColor,
        border = if (borderColor.alpha > 0f) BorderStroke(style.metrics.dividerThickness, borderColor) else null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(spacing.s12),
        ) {
            if (header != null) {
                header()
            }
            if (innerContent != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(innerCornerRadius),
                    color = innerContainerColor,
                    border = BorderStroke(style.metrics.dividerThickness, style.colors.cardBorder),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        content = innerContent,
                    )
                }
            }
            if (footer != null) {
                footer()
            }
        }
    }
}

/**
 * Reusable collapsible disclosure container matching Board 157 (Expand & Collapse):
 * - Header stays anchored in place; chevron rotates `0° → 180°` in `200ms` (`Disclosure.chevronSpec`)
 * - Body height expands with Material's `defaultSpatial` (`expandEnterTransition`) and collapses with its
 *   `fastSpatial` (`collapseExitTransition`)
 * - Under `LocalReducedMotion`, height snaps cleanly and revealed content takes the one fade.
 */
@Composable
fun PocketIonCollapsibleDisclosureCard(
    expanded: Boolean,
    onToggle: () -> Unit,
    header: @Composable RowScope.() -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = LocalPocketIonStyle.current.colors.surfaceRowBox,
    borderColor: Color = LocalPocketIonStyle.current.colors.cardBorder,
    cornerRadius: Dp = LocalPocketIonStyle.current.radii.card,
    showDividerWhenExpanded: Boolean = true,
    toggleContentDescription: String = if (expanded) tr("Collapse", "收起") else tr("Expand", "展开"),
    expandedContent: @Composable ColumnScope.() -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val profile = style.profile
    val reducedMotion = style.reducedMotion

    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = AntigravityMotion.Disclosure.chevronSpec(reducedMotion = reducedMotion),
        label = "disclosureChevronRotation",
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(cornerRadius),
        color = containerColor,
        border = if (borderColor.alpha > 0f) BorderStroke(style.metrics.dividerThickness, borderColor) else null,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = spacing.androidRowSingleLineHeight)
                    .clickable(role = Role.Button, onClick = onToggle)
                    .padding(horizontal = spacing.s16, vertical = spacing.s10),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s12),
            ) {
                header()
                Icon(
                    imageVector = LineGlyphs.ChevronDown,
                    contentDescription = toggleContentDescription,
                    tint = colors.inkSecondary,
                    modifier = Modifier
                        .size(style.iconSizes.toolbar)
                        .graphicsLayer { rotationZ = chevronRotation },
                )
            }

            AnimatedVisibility(
                visible = expanded,
                enter = AntigravityMotion.Disclosure.expandEnterTransition(profile, reducedMotion),
                exit = AntigravityMotion.Disclosure.collapseExitTransition(reducedMotion),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (showDividerWhenExpanded) {
                        HorizontalDivider(
                            thickness = style.metrics.dividerThickness,
                            color = colors.subtleDivider,
                        )
                    }
                    expandedContent()
                }
            }
        }
    }
}

/**
 * Collapsible code/command preview well (Board 054 + Board 157): renders a bottom fade mask and
 * centered `"Show all N lines"` pill when collapsed, revealing full content cleanly when expanded.
 */
@Composable
fun PocketIonCollapsibleCodeWell(
    expanded: Boolean,
    toggleLabel: String,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    showTogglePill: Boolean = true,
    codeContent: @Composable () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val reducedMotion = style.reducedMotion

    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = AntigravityMotion.Disclosure.chevronSpec(reducedMotion = reducedMotion),
        label = "codeWellChevronRotation",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(style.radii.codeBlock))
            .background(colors.surfaceCodeBlock)
            .border(style.metrics.dividerThickness, colors.cardBorder, RoundedCornerShape(style.radii.codeBlock)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = spacing.s12,
                    end = spacing.s12,
                    top = spacing.s10,
                    bottom = if (!expanded && showTogglePill) spacing.s32 else spacing.s10,
                ),
        ) {
            codeContent()
        }

        if (!expanded && showTogglePill) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(spacing.s48)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, colors.surfaceCodeBlock),
                        ),
                    ),
            )
        }

        if (showTogglePill) {
            Surface(
                onClick = onToggle,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = spacing.s8),
                shape = RoundedCornerShape(style.radii.capsule),
                color = colors.tonalButtonBackground.copy(alpha = 0.94f),
                border = BorderStroke(style.metrics.dividerThickness, style.glass.controlBorder),
            ) {
                Row(
                    modifier = Modifier
                        .height(style.metrics.attachmentChipHeight)
                        .padding(horizontal = spacing.s12),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.s6),
                ) {
                    Icon(
                        imageVector = LineGlyphs.ChevronDown,
                        contentDescription = null,
                        tint = colors.inkReading,
                        modifier = Modifier
                            .size(style.iconSizes.badge)
                            .graphicsLayer { rotationZ = chevronRotation },
                    )
                    Text(
                        text = toggleLabel,
                        style = style.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.inkReading,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/**
 * The one segmented radio control: 40dp inside its hairline, one more between the parts, a check before the picked label.
 */
@Composable
fun <T> PocketIonSegmentedControl(
    options: List<T>,
    selectedOption: T?,
    labelFor: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    optionTestTag: ((T) -> String)? = null,
    /** With large text every option gets a line of its own, so that no word is cut. */
    stacksLargeText: Boolean = false,
) {
    val style = LocalPocketIonStyle.current
    val metrics = style.metrics
    val lineColor = style.colors.outlineControl
    val shape = RoundedCornerShape(style.radii.buttonSmall)
    // Four words and a check only just fit a phone.
    val labels = options.map(labelFor)
    val isTight = options.size > 3 && labels.any { it.length > 9 }
    val frame = modifier.fillMaxWidth()
    val outline = Modifier.clip(shape).border(metrics.dividerThickness, lineColor, shape)
    val segment: @Composable (T, Boolean, Modifier) -> Unit = { option, hasLittleRoom, place ->
        PocketIonSegment(
            label = labelFor(option),
            isSelected = option == selectedOption,
            isTight = hasLittleRoom,
            onClick = { onSelect(option) },
            testTag = optionTestTag?.invoke(option),
            modifier = place,
        )
    }

    if (stacksLargeText && isLargeText()) {
        Column(modifier = frame.then(outline)) {
            options.forEachIndexed { index, option ->
                if (index > 0) Box(Modifier.fillMaxWidth().height(metrics.dividerThickness).background(lineColor))
                segment(option, false, Modifier.fillMaxWidth().defaultMinSize(minHeight = metrics.minTouchTarget))
            }
        }
        return
    }
    val shares = if (isTight) segmentShares(labels) else null
    Row(
        modifier = frame
            .height(metrics.buttonSmallHeight + metrics.dividerThickness * 2)
            .then(outline),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { index, option ->
            if (index > 0) Box(Modifier.width(metrics.dividerThickness).fillMaxHeight().background(lineColor))
            segment(option, isTight, Modifier.weight(shares?.get(index) ?: 1f).fillMaxHeight())
        }
    }
}

/** How wide each word is with its check. In equal parts "Extra High" has no room on a small phone, and "Low" too much. */
@Composable
private fun segmentShares(labels: List<String>): List<Float> {
    val style = LocalPocketIonStyle.current
    val measurer = rememberTextMeasurer(cacheSize = labels.size)
    val look = style.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
    val besides = with(LocalDensity.current) { (style.spacing.s16 + style.spacing.s2).toPx() }
    return remember(labels, look, besides, measurer) {
        labels.map { measurer.measure(it, look, softWrap = false, maxLines = 1).size.width + besides }
    }
}

/** One option of a [PocketIonSegmentedControl], with a check while it is the chosen one. */
@Composable
private fun PocketIonSegment(
    label: String,
    isSelected: Boolean,
    isTight: Boolean,
    onClick: () -> Unit,
    testTag: String?,
    modifier: Modifier,
) {
    val style = LocalPocketIonStyle.current
    val haptics = rememberAntigravityHaptics()
    val colors = style.colors
    val spacing = style.spacing
    val colorSpec = AntigravityMotion.Springs.fastEffects<Color>(reducedMotion = style.reducedMotion)
    val background by animateColorAsState(
        targetValue = if (isSelected) colors.surfaceSegmentSelected else Color.Transparent,
        animationSpec = colorSpec,
        label = "segmentedControlBg",
    )
    val foreground by animateColorAsState(
        targetValue = if (isSelected) colors.inkSelected else colors.inkReading,
        animationSpec = colorSpec,
        label = "segmentedControlFg",
    )
    Row(
        modifier = modifier
            .background(background)
            .clickable(role = Role.RadioButton) {
                if (!isSelected) haptics.changed()
                onClick()
            }
            .semantics { selected = isSelected }
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .padding(horizontal = if (isTight) 0.dp else spacing.s2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (isTight) spacing.s2 else spacing.s6, Alignment.CenterHorizontally),
    ) {
        if (isSelected) {
            Icon(
                imageVector = LineGlyphs.Tick,
                contentDescription = null,
                tint = foreground,
                modifier = Modifier.size(spacing.s16),
            )
        }
        Text(
            text = label,
            style = style.typography.labelLarge.copy(
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = foreground,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 3-segment Permission Risk Ramp indicator (Board 001 & Board 100):
 * Emerald (`Request Review`) · Ion Blue (`Auto`) · Amber (`Turbo`).
 */
@Composable
fun PocketIonPermissionRiskRamp(
    modifier: Modifier = Modifier,
    activeIndex: Int? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val rampColors = listOf(colors.slotEmerald, colors.slotIonBlue, colors.slotAmber)

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(style.metrics.progressSegmentGap),
    ) {
        rampColors.forEachIndexed { idx, color ->
            val effectiveAlpha = if (activeIndex == null || activeIndex == idx) 1f else 0.35f
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(style.metrics.progressSegmentHeight)
                    .clip(RoundedCornerShape(style.radii.full))
                    .background(color.copy(alpha = effectiveAlpha)),
            )
        }
    }
}
