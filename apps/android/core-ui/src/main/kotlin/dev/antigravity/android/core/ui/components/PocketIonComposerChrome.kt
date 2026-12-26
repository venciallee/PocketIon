package dev.antigravity.android.core.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.UeSpec

/** What the one button of the composer does right now. */
enum class PocketIonComposerActionMode { MIC, SEND, STOP, CONFIRM_EDIT, STOP_VOICE, FINISHING_VOICE }

/** What stands at the other end of the row. */
enum class PocketIonComposerLeadingMode { ADD, CANCEL_VOICE }

/**
 * The composer is one row that never moves (`v2-ds-composer-model`), on Home and in a conversation.
 *
 * The row with [leading], [middle] and [action] is always the same one and stands at the bottom of the box.
 * [content], the text with everything above it, stands in that row while there is one line and goes up when
 * [isExpanded]; the box grows upwards from the row.
 */
@Composable
fun PocketIonComposerChrome(
    isExpanded: Boolean,
    isActive: Boolean,
    onTapEmptySpace: () -> Unit,
    leading: @Composable () -> Unit,
    action: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    rowModifier: Modifier = Modifier,
    middle: @Composable BoxScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val metrics = style.metrics
    val corner = style.radii.composerPill
    val latestOnTapEmptySpace by rememberUpdatedState(onTapEmptySpace)
    val rimSpecMs = if (style.reducedMotion) 0 else AntigravityMotion.Composer.ACTION_SWAP_MS
    val rimColor = animateColorAsState(
        targetValue = if (isActive) colors.slotIonBlue else colors.slotIonBlue.copy(alpha = 0f),
        animationSpec = tween(durationMillis = rimSpecMs),
        label = "composer-rim-color",
    )
    val rimWidth = animateDpAsState(
        targetValue = if (isActive) style.spacing.s2 else metrics.dividerThickness,
        animationSpec = tween(durationMillis = rimSpecMs),
        label = "composer-rim-width",
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(Unit) { detectTapGestures { latestOnTapEmptySpace() } }
            .animatedRim(rimWidth, rimColor, cornerRadius = corner),
        shape = RoundedCornerShape(corner),
        color = colors.surfacePopover,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Box {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(
                        animationSpec = AntigravityMotion.Composer.heightSpec(style.reducedMotion),
                    )
                    .padding(bottom = if (isExpanded) metrics.composerInset + metrics.composerButton else 0.dp),
                content = content,
            )
            Row(
                modifier = rowModifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = metrics.composerInset)
                    .padding(bottom = metrics.composerInset)
                    .height(metrics.composerButton),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                leading()
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = metrics.composerGap),
                    contentAlignment = Alignment.CenterStart,
                    content = middle,
                )
                action()
            }
        }
    }
}

/** The text: between the two buttons with one line, 16 from the sides above them with two, 8 under the chips. */
@Composable
fun PocketIonComposerTextLine(
    isExpanded: Boolean,
    modifier: Modifier = Modifier,
    isUnderChips: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val metrics = style.metrics
    val besideButton = metrics.composerInset + metrics.composerButton + metrics.composerGap
    val top by animateDpAsState(
        targetValue = if (isUnderChips) UeSpec.Distance.INLINE.dp else style.spacing.s14,
        animationSpec = AntigravityMotion.Composer.textPlaceSpec(style.reducedMotion),
        label = "composer-text-top",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = if (isExpanded) 0.dp else metrics.composerHeight)
            .padding(horizontal = if (isExpanded) metrics.composerTextInset else besideButton)
            .padding(
                top = if (isExpanded) top else 0.dp,
                bottom = if (isExpanded) style.spacing.s4 else 0.dp,
            ),
        contentAlignment = if (isExpanded) Alignment.TopStart else Alignment.CenterStart,
        content = content,
    )
}

/** At the largest text sizes the model stands on its own line under the text, not between the two buttons. */
@Composable
@ReadOnlyComposable
fun isComposerModelOnItsOwnLine(): Boolean = LocalDensity.current.fontScale >= OWN_LINE_FONT_SCALE

private const val OWN_LINE_FONT_SCALE = 1.5f

/** `+`, or `✕` while someone speaks. */
@Composable
fun PocketIonComposerLeadingButton(
    mode: PocketIonComposerLeadingMode,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isHighlighted: Boolean = false,
    dotColor: Color? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    ComposerSlot(
        mode = mode,
        contentDescription = contentDescription,
        onClick = onClick,
        modifier = modifier,
        background = if (isHighlighted) colors.surfaceActiveTab else Color.Transparent,
    ) { shown ->
        when (shown) {
            PocketIonComposerLeadingMode.ADD -> {
                BareGlyph(LineGlyphs.Plus)
                if (dotColor != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = spacing.s10, end = spacing.s10)
                            .size(spacing.s6)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                }
            }

            PocketIonComposerLeadingMode.CANCEL_VOICE -> BareGlyph(LineGlyphs.Close)
        }
    }
}

/** The one button: microphone, send, stop, `✓` of an edited message, or the end of speaking. */
@Composable
fun PocketIonComposerActionButton(
    mode: PocketIonComposerActionMode,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onLongClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    ComposerSlot(
        mode = mode,
        contentDescription = contentDescription,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        onLongClickLabel = onLongClickLabel,
        onLongClick = onLongClick,
    ) { shown ->
        when (shown) {
            PocketIonComposerActionMode.MIC -> BareGlyph(LineGlyphs.Mic)

            PocketIonComposerActionMode.SEND -> ActionCircle(
                color = if (enabled) colors.monochromeCtaBackground else colors.tonalButtonBackground,
            ) {
                CircleGlyph(
                    glyph = Icons.Rounded.ArrowUpward,
                    tint = if (enabled) colors.monochromeCtaForeground else colors.inkMuted,
                )
            }

            PocketIonComposerActionMode.CONFIRM_EDIT -> ActionCircle(colors.monochromeCtaBackground) {
                CircleGlyph(Icons.Rounded.Check, colors.monochromeCtaForeground)
            }

            PocketIonComposerActionMode.STOP -> ActionCircle(colors.tonalButtonBackground) {
                StopSquare(colors.composerStopIcon)
            }

            PocketIonComposerActionMode.STOP_VOICE -> ActionCircle(colors.monochromeCtaBackground) {
                StopSquare(colors.monochromeCtaForeground)
            }

            PocketIonComposerActionMode.FINISHING_VOICE -> ActionCircle(colors.monochromeCtaBackground) {
                PocketIonBrandRingSpinner(size = style.iconSizes.inline, tint = colors.monochromeCtaForeground)
            }
        }
    }
}

/** One place of the row, 48 by 48. What it shows gives way to the next in the same place. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun <Mode> ComposerSlot(
    mode: Mode,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier,
    background: Color = Color.Transparent,
    enabled: Boolean = true,
    onLongClickLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
    face: @Composable BoxScope.(Mode) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val room = style.metrics.composerButton
    Box(
        modifier = modifier
            .size(room)
            .clip(CircleShape)
            .background(background)
            .combinedClickable(
                enabled = enabled,
                role = Role.Button,
                onClickLabel = contentDescription,
                onLongClickLabel = onLongClickLabel,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .semantics { this.contentDescription = contentDescription },
    ) {
        AnimatedContent(
            targetState = mode,
            transitionSpec = { AntigravityMotion.Composer.actionSlotTransition(style.reducedMotion) },
            label = "composer-slot",
        ) { shown ->
            Box(modifier = Modifier.size(room), contentAlignment = Alignment.Center) { face(shown) }
        }
    }
}

@Composable
private fun BareGlyph(glyph: ImageVector) {
    val style = LocalPocketIonStyle.current
    Icon(
        imageVector = glyph,
        contentDescription = null,
        tint = style.colors.inkReading,
        modifier = Modifier.size(style.iconSizes.composer),
    )
}

@Composable
private fun CircleGlyph(glyph: ImageVector, tint: Color) {
    Icon(
        imageVector = glyph,
        contentDescription = null,
        tint = tint,
        modifier = Modifier.size(LocalPocketIonStyle.current.iconSizes.toolbar),
    )
}

@Composable
private fun ActionCircle(color: Color, glyph: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = Modifier
            .size(LocalPocketIonStyle.current.metrics.composerCircle)
            .clip(CircleShape)
            .background(color),
        contentAlignment = Alignment.Center,
        content = glyph,
    )
}

@Composable
private fun StopSquare(color: Color) {
    val style = LocalPocketIonStyle.current
    Box(
        modifier = Modifier
            .size(style.metrics.composerStopSquare)
            .clip(RoundedCornerShape(style.radii.xs4))
            .background(color),
    )
}
