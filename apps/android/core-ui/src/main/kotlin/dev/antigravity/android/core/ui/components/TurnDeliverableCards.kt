package dev.antigravity.android.core.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.shared.model.SheetRowLine
import dev.antigravity.shared.model.TurnDeliverableCard
import dev.antigravity.shared.model.TurnDeliverableGlyph
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords

private const val TITLE_CHEVRON_INLINE_ID = "turn_card_title_chevron"

/**
 * One deliverable card under a finished turn (`v2-ds-turn-cards`): document, HTML page, or link.
 *
 * - Uses [ReplySurface] (`Corner.REPLY` 12dp, tonal fill, no border), min row height `64dp`.
 * - Single-action cards (`Open`): whole card is one button; the capsule is visual-only.
 * - Waiting plan cards (`Proceed`): two sibling clickables — card body opens Plan Review,
 *   solid `Proceed` button starts execution directly via [ReplyRowButton].
 * - Adaptive room: keeps at least `UeSpec.Cards.WORDS` (`144dp * fontScale`) beside the button;
 *   otherwise moves the button below (at `fontScale >= 1.5f` always alone at the end with 3-line title).
 */
@Composable
public fun PocketIonTurnDeliverableCard(
    card: TurnDeliverableCard,
    onOpen: () -> Unit,
    onProceed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    val density = LocalDensity.current
    val isLargeText = density.fontScale >= 1.5f
    val minWordsDp = (UeSpec.Cards.WORDS * density.fontScale).dp
    val cardTag = if (card.opensPlanReview) "card-artifact-plan" else "turn-card-${card.id}"

    ReplySurface(modifier = modifier) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            // Horizontal padding (32) + glyph slot (24 + 12) + button (~100 + 12) = ~180dp
            val availableForWords = maxWidth - 180.dp
            val useStackedLayout = isLargeText || availableForWords < minWordsDp

            if (card.hasSolidProceedButton) {
                TwoActionPlanCardBody(
                    card = card,
                    cardTag = cardTag,
                    isLargeText = isLargeText,
                    useStackedLayout = useStackedLayout,
                    onOpen = onOpen,
                    onProceed = onProceed,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = ReplyContentMetrics.RowHeight)
                        .padding(horizontal = spacing.s16, vertical = spacing.s12),
                )
            } else {
                SingleActionDeliverableCardBody(
                    card = card,
                    cardTag = cardTag,
                    isLargeText = isLargeText,
                    useStackedLayout = useStackedLayout,
                    onOpen = onOpen,
                )
            }
        }
    }
}

@Composable
private fun SingleActionDeliverableCardBody(
    card: TurnDeliverableCard,
    cardTag: String,
    isLargeText: Boolean,
    useStackedLayout: Boolean,
    onOpen: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    val boxModifier = Modifier
        .fillMaxWidth()
        .heightIn(min = ReplyContentMetrics.RowHeight)
        .clickable(role = Role.Button, onClick = onOpen)
        .padding(horizontal = spacing.s16, vertical = spacing.s12)
        .semantics(mergeDescendants = true) {
            contentDescription = card.accessibilityLabel
            role = Role.Button
        }
        .testTag(cardTag)

    if (useStackedLayout) {
        Column(
            modifier = boxModifier,
            verticalArrangement = Arrangement.spacedBy(spacing.s8),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.s12),
                verticalAlignment = Alignment.Top,
            ) {
                TurnDeliverableLeadingGlyph(glyph = card.glyph)
                TurnDeliverableWordsColumn(
                    card = card,
                    isLargeText = isLargeText,
                    includeSecondLine = isLargeText,
                    modifier = Modifier.weight(1f),
                )
            }
            if (isLargeText) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    VisualCardActionCapsule(card = card)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.weight(1f).padding(end = spacing.s8)) {
                        TurnDeliverableSecondLine(card = card, isLargeText = false)
                    }
                    VisualCardActionCapsule(card = card)
                }
            }
        }
    } else {
        Row(
            modifier = boxModifier,
            horizontalArrangement = Arrangement.spacedBy(spacing.s12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TurnDeliverableLeadingGlyph(glyph = card.glyph)
            TurnDeliverableWordsColumn(
                card = card,
                isLargeText = false,
                includeSecondLine = true,
                modifier = Modifier.weight(1f),
            )
            VisualCardActionCapsule(card = card)
        }
    }
}

@Composable
private fun TwoActionPlanCardBody(
    card: TurnDeliverableCard,
    cardTag: String,
    isLargeText: Boolean,
    useStackedLayout: Boolean,
    onOpen: () -> Unit,
    onProceed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing
    if (useStackedLayout) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(spacing.s8),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = UeSpec.Button.BAR.dp)
                    .clickable(role = Role.Button, onClick = onOpen)
                    .semantics(mergeDescendants = true) {
                        contentDescription = card.accessibilityLabel
                        role = Role.Button
                    }
                    .testTag(cardTag),
                horizontalArrangement = Arrangement.spacedBy(spacing.s12),
                verticalAlignment = Alignment.Top,
            ) {
                TurnDeliverableLeadingGlyph(glyph = card.glyph)
                TurnDeliverableWordsColumn(
                    card = card,
                    isLargeText = isLargeText,
                    includeSecondLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                InteractiveProceedButton(card = card, onProceed = onProceed)
            }
        }
    } else {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(spacing.s12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = UeSpec.Button.BAR.dp)
                    .clickable(role = Role.Button, onClick = onOpen)
                    .semantics(mergeDescendants = true) {
                        contentDescription = card.accessibilityLabel
                        role = Role.Button
                    }
                    .testTag(cardTag),
                horizontalArrangement = Arrangement.spacedBy(spacing.s12),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TurnDeliverableLeadingGlyph(glyph = card.glyph)
                TurnDeliverableWordsColumn(
                    card = card,
                    isLargeText = false,
                    includeSecondLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            InteractiveProceedButton(card = card, onProceed = onProceed)
        }
    }
}

@Composable
private fun TurnDeliverableLeadingGlyph(glyph: TurnDeliverableGlyph) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val animSpec = if (style.reducedMotion) tween<Float>(0) else tween<Float>(200)
    Box(
        modifier = Modifier
            .size(24.dp)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(
            targetState = glyph,
            animationSpec = animSpec,
            label = "turn_card_glyph",
        ) { target ->
            val (vector, tint) = when (target) {
                TurnDeliverableGlyph.DOCUMENT -> Icons.Rounded.Description to colors.inkSecondary
                TurnDeliverableGlyph.GLOBE -> Icons.Rounded.Language to colors.inkSecondary
                TurnDeliverableGlyph.PR_OPEN -> LineGlyphs.PrOpen to PocketIonAccentSlot.EMERALD.textColor(colors)
                TurnDeliverableGlyph.PR_MERGED -> LineGlyphs.PrMerged to PocketIonAccentSlot.VIOLET.textColor(colors)
                TurnDeliverableGlyph.PR_DRAFT -> LineGlyphs.PrDraft to colors.inkSecondary
                TurnDeliverableGlyph.PR_CLOSED -> LineGlyphs.PrClosed to PocketIonAccentSlot.CORAL.textColor(colors)
                TurnDeliverableGlyph.PR_UNKNOWN -> LineGlyphs.PrOpen to colors.inkSecondary
            }
            Icon(
                imageVector = vector,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun TurnDeliverableWordsColumn(
    card: TurnDeliverableCard,
    isLargeText: Boolean,
    includeSecondLine: Boolean,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val maxLines = if (isLargeText) 3 else 2

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(style.spacing.s2),
    ) {
        if (card.showsTitleChevron) {
            val inlineContent = remember(colors.inkMuted) {
                mapOf(
                    TITLE_CHEVRON_INLINE_ID to InlineTextContent(
                        Placeholder(
                            width = 14.sp,
                            height = 14.sp,
                            placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
                        ),
                    ) {
                        Icon(
                            imageVector = LineGlyphs.ChevronRight,
                            contentDescription = null,
                            tint = colors.inkMuted,
                            modifier = Modifier.size(12.dp),
                        )
                    },
                )
            }
            val annotated = remember(card.title) {
                buildAnnotatedString {
                    append(card.title)
                    append("\u00A0")
                    appendInlineContent(TITLE_CHEVRON_INLINE_ID, "\u203A")
                }
            }
            Text(
                text = annotated,
                inlineContent = inlineContent,
                style = style.typography.bodyLarge,
                color = colors.inkReading,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Text(
                text = card.title,
                style = style.typography.bodyLarge,
                color = colors.inkReading,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (includeSecondLine && card.secondLine.text.isNotEmpty()) {
            TurnDeliverableSecondLine(card = card, isLargeText = isLargeText)
        }
    }
}

@Composable
private fun TurnDeliverableSecondLine(
    card: TurnDeliverableCard,
    isLargeText: Boolean,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val animSpec = if (style.reducedMotion) tween<Float>(0) else tween<Float>(200)

    Crossfade(
        targetState = card.secondLine,
        animationSpec = animSpec,
        label = "turn_card_second_line",
    ) { line ->
        val hasTone = line.parts.any {
            it.tone != SheetRowLine.Tone.QUIET && it.tone != SheetRowLine.Tone.COMMAND
        }
        val hasTrailingNeedsYou = line.parts.any { it.tone == SheetRowLine.Tone.NEEDS_YOU }
        if (hasTone) {
            val annotated = buildAnnotatedString {
                line.parts.forEachIndexed { idx, part ->
                    if (idx > 0) {
                        withStyle(SpanStyle(color = colors.inkMuted)) { append(" · ") }
                    }
                    val color = when (part.tone) {
                        SheetRowLine.Tone.OPEN -> PocketIonAccentSlot.EMERALD.textColor(colors)
                        SheetRowLine.Tone.MERGED -> PocketIonAccentSlot.VIOLET.textColor(colors)
                        SheetRowLine.Tone.SECONDARY -> colors.inkSecondary
                        SheetRowLine.Tone.NEEDS_YOU -> PocketIonAccentSlot.AMBER.textColor(colors)
                        SheetRowLine.Tone.FAILED -> PocketIonAccentSlot.CORAL.textColor(colors)
                        SheetRowLine.Tone.QUIET, SheetRowLine.Tone.COMMAND -> colors.inkMuted
                    }
                    withStyle(SpanStyle(color = color)) { append(part.text) }
                }
            }
            // A state (`Needs review` or PR state) is never cut; PR cards keep one line so height stays stable.
            Text(
                text = annotated,
                style = style.typography.bodySmall,
                maxLines = when {
                    isLargeText -> Int.MAX_VALUE
                    hasTrailingNeedsYou -> 2
                    else -> 1
                },
                overflow = if (isLargeText || hasTrailingNeedsYou) TextOverflow.Clip else TextOverflow.Ellipsis,
            )
        } else {
            val text = if (card.isPathSecondLine && !isLargeText) {
                middleTruncateFolder(line.text, maxChars = 34)
            } else {
                line.text
            }
            Text(
                text = text,
                style = style.typography.bodySmall,
                color = colors.inkMuted,
                maxLines = if (isLargeText) Int.MAX_VALUE else 1,
                overflow = if (isLargeText) TextOverflow.Clip else TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun VisualCardActionCapsule(card: TurnDeliverableCard) {
    val style = LocalPocketIonStyle.current
    val animSpec = if (style.reducedMotion) tween<Float>(0) else tween<Float>(200)
    Crossfade(
        targetState = card.actionLabel to card.hasSolidProceedButton,
        animationSpec = animSpec,
        label = "turn_card_visual_action",
    ) { (label, prominent) ->
        ReplyRowButton(
            text = label,
            onClick = {},
            isWorking = card.isProceeding,
            minHeight = UeSpec.Button.ROW.dp,
            prominent = prominent,
            interactive = false,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

@Composable
private fun InteractiveProceedButton(
    card: TurnDeliverableCard,
    onProceed: () -> Unit,
) {
    ReplyRowButton(
        text = card.actionLabel,
        onClick = onProceed,
        isWorking = card.isProceeding,
        minHeight = UeSpec.Button.ROW.dp,
        prominent = true,
        interactive = true,
        modifier = Modifier.testTag("btn-turn-card-proceed"),
    )
}

/**
 * Overflow row shown when a turn made more than `UeSpec.Limit.CARDS` (3) deliverables (`"2 more ›"`).
 * Tapping opens Artifacts.
 */
@Composable
public fun PocketIonTurnDeliverablesMoreRow(
    overflowCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val label = remember(overflowCount, lang) { UeWords.more(overflowCount, lang) }

    ReplySurface(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = UeSpec.Row.ONE.dp)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = style.spacing.s16, vertical = style.spacing.s8)
                .semantics(mergeDescendants = true) {
                    contentDescription = label
                    role = Role.Button
                }
                .testTag("turn-cards-more"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = style.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = colors.inkReading,
                maxLines = 1,
            )
            Spacer(modifier = Modifier.weight(1f))
            Icon(
                imageVector = LineGlyphs.ChevronRight,
                contentDescription = null,
                tint = colors.inkMuted,
                modifier = Modifier.size(12.dp),
            )
        }
    }
}
