package dev.antigravity.android.core.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords

/**
 * Standardized Android Material 3 Expressive button sizes (`v2-ds-standard`: S 40 / M 56 + 48dp regular).
 * All interactive buttons preserve accessible touch targets (`>= 48dp` via [PocketIonComponentMetrics.minTouchTarget]
 * or enclosing M3 interactive padding).
 */
enum class PocketIonButtonSize {
    /** M 56 (`56dp` visual height, `r28`, `titleMedium 16sp Medium`) — primary / approval CTAs. */
    MEDIUM_56,

    /** Regular (`48dp` visual height, full capsule, `labelLarge 14sp Medium`) — sheet & modal CTAs. */
    REGULAR_48,

    /** S 40 (`40dp` visual height, `r20`, `labelLarge 14sp Medium`) — inline card, header & dialog actions. */
    SMALL_40,
}

/**
 * Primary monochrome capsule CTA (`monochromeCtaBackground` / `monochromeCtaForeground` — Porcelain White
 * on Dark, Obsidian Ink on Light, 18:1 contrast, Board 002 + `v2-ds-standard`).
 */
@Composable
fun PocketIonPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: PocketIonButtonSize = PocketIonButtonSize.REGULAR_48,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    leadingIcon: ImageVector? = null,
    contentDescription: String? = null,
    /** The room beside the label when a board asks for more than [size] gives. */
    horizontalPadding: Dp? = null,
    /** What TalkBack says after the name while [isLoading]. null: `UeWords.loading` with the name. */
    loadingDescription: String? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    PocketIonCapsuleButtonCore(
        text = text,
        onClick = onClick,
        containerColor = if (enabled) colors.monochromeCtaBackground else colors.surfaceWell,
        contentColor = if (enabled) colors.monochromeCtaForeground else colors.inkMuted,
        borderColor = Color.Transparent,
        modifier = modifier,
        size = size,
        enabled = enabled && !isLoading,
        isLoading = isLoading,
        leadingIcon = leadingIcon,
        contentDescription = contentDescription,
        horizontalPadding = horizontalPadding,
        loadingDescription = loadingDescription,
    )
}

/**
 * Tonal secondary capsule CTA (`tonalButtonBackground` / `tonalButtonForeground`, Board 002 + `v2-ds-standard`).
 */
@Composable
fun PocketIonSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: PocketIonButtonSize = PocketIonButtonSize.REGULAR_48,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    leadingIcon: ImageVector? = null,
    contentDescription: String? = null,
    containerColor: Color = LocalPocketIonStyle.current.colors.tonalButtonBackground,
    /** The room beside the label when a board asks for more than [size] gives. */
    horizontalPadding: Dp? = null,
    /** What TalkBack says after the name while [isLoading]. null: `UeWords.loading` with the name. */
    loadingDescription: String? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    PocketIonCapsuleButtonCore(
        text = text,
        onClick = onClick,
        containerColor = containerColor,
        contentColor = if (enabled) colors.tonalButtonForeground else colors.inkMuted,
        borderColor = Color.Transparent,
        modifier = modifier,
        size = size,
        enabled = enabled && !isLoading,
        isLoading = isLoading,
        leadingIcon = leadingIcon,
        contentDescription = contentDescription,
        horizontalPadding = horizontalPadding,
        loadingDescription = loadingDescription,
    )
}

/**
 * Destructive coral capsule CTA (`destructiveSurface` 12% coral wash + `destructiveForeground` WCAG AA
 * `#F48A81` / `#C2352C`, Board 002) or text-only coral action for dialog footers (Board 117).
 */
@Composable
fun PocketIonDestructiveButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: PocketIonButtonSize = PocketIonButtonSize.REGULAR_48,
    textOnly: Boolean = false,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    leadingIcon: ImageVector? = null,
    contentDescription: String? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    PocketIonCapsuleButtonCore(
        text = text,
        onClick = onClick,
        containerColor = if (textOnly) Color.Transparent else colors.destructiveSurface,
        contentColor = if (enabled) colors.destructiveForeground else colors.inkMuted,
        borderColor = Color.Transparent,
        modifier = modifier,
        size = size,
        enabled = enabled && !isLoading,
        isLoading = isLoading,
        leadingIcon = leadingIcon,
        contentDescription = contentDescription,
    )
}

/**
 * Transparent capsule text button (`S 40` default, `Cancel` / `Done` / `Details` / `Retry`, `v2-ds-standard`).
 */
@Composable
fun PocketIonTextActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: PocketIonButtonSize = PocketIonButtonSize.SMALL_40,
    enabled: Boolean = true,
    tint: Color = LocalPocketIonStyle.current.colors.inkReading,
    leadingIcon: ImageVector? = null,
    contentDescription: String? = null,
    /** The room beside the label when a board asks for another than [size] gives. */
    horizontalPadding: Dp? = null,
) {
    val style = LocalPocketIonStyle.current
    PocketIonCapsuleButtonCore(
        text = text,
        onClick = onClick,
        containerColor = Color.Transparent,
        contentColor = if (enabled) tint else style.colors.inkMuted,
        borderColor = Color.Transparent,
        modifier = modifier,
        size = size,
        enabled = enabled,
        isLoading = false,
        leadingIcon = leadingIcon,
        contentDescription = contentDescription,
        horizontalPadding = horizontalPadding,
    )
}

/** A quiet button in a wash of the text's own colour: Retry, and what is pinned to a sheet. */
@Composable
fun PocketIonInkButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: PocketIonButtonSize = PocketIonButtonSize.REGULAR_48,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    loadingDescription: String? = null,
) {
    val style = LocalPocketIonStyle.current
    PocketIonSecondaryButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        size = size,
        enabled = enabled,
        isLoading = isLoading,
        containerColor = style.colors.buttonOnSheet,
        horizontalPadding = if (size == PocketIonButtonSize.SMALL_40) style.spacing.s16 else style.spacing.s24,
        loadingDescription = loadingDescription,
    )
}

@Composable
private fun PocketIonCapsuleButtonCore(
    text: String,
    onClick: () -> Unit,
    containerColor: Color,
    contentColor: Color,
    borderColor: Color,
    modifier: Modifier,
    size: PocketIonButtonSize,
    enabled: Boolean,
    isLoading: Boolean,
    leadingIcon: ImageVector?,
    contentDescription: String?,
    horizontalPadding: Dp? = null,
    loadingDescription: String? = null,
) {
    val style = LocalPocketIonStyle.current
    val metrics = style.metrics
    val spacing = style.spacing
    val radii = style.radii
    val interactionSource = remember { MutableInteractionSource() }

    val visualHeight = when (size) {
        PocketIonButtonSize.MEDIUM_56 -> metrics.buttonMediumHeight
        PocketIonButtonSize.REGULAR_48 -> metrics.ctaHeight
        PocketIonButtonSize.SMALL_40 -> metrics.buttonSmallHeight
    }
    val sidePadding = horizontalPadding ?: when (size) {
        PocketIonButtonSize.MEDIUM_56 -> metrics.buttonMediumHorizontalPadding
        PocketIonButtonSize.REGULAR_48 -> metrics.ctaHorizontalPadding
        PocketIonButtonSize.SMALL_40 -> metrics.buttonSmallHorizontalPadding
    }
    val textStyle = when (size) {
        PocketIonButtonSize.MEDIUM_56 -> style.typography.titleMedium
        PocketIonButtonSize.REGULAR_48,
        PocketIonButtonSize.SMALL_40 -> style.typography.labelLarge
    }
    val iconSize = when (size) {
        PocketIonButtonSize.MEDIUM_56 -> style.iconSizes.toolbar
        PocketIonButtonSize.REGULAR_48 -> style.iconSizes.row
        PocketIonButtonSize.SMALL_40 -> style.iconSizes.row
    }
    val cornerRadius = when (size) {
        PocketIonButtonSize.MEDIUM_56 -> radii.buttonMedium
        PocketIonButtonSize.REGULAR_48 -> radii.capsule
        PocketIonButtonSize.SMALL_40 -> radii.buttonSmall
    }

    val loadingState = if (isLoading) {
        loadingDescription ?: UeWords.loading(contentDescription ?: text, LocalAppLanguage.current)
    } else {
        null
    }

    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        modifier = modifier
            .defaultMinSize(minHeight = visualHeight)
            .antigravityTactilePress(interactionSource = interactionSource)
            .then(
                if (contentDescription != null) {
                    Modifier.semantics { this.contentDescription = contentDescription }
                } else {
                    Modifier
                },
            )
            .then(if (loadingState != null) Modifier.semantics { stateDescription = loadingState } else Modifier),
        shape = RoundedCornerShape(cornerRadius),
        color = containerColor,
        contentColor = contentColor,
        border = if (borderColor.alpha > 0f) BorderStroke(metrics.dividerThickness, borderColor) else null,
    ) {
        PocketIonLabelOrRing(isWorking = isLoading, ringTint = contentColor) {
            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = visualHeight)
                    .padding(horizontal = sidePadding),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s8, Alignment.CenterHorizontally),
            ) {
                if (leadingIcon != null) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(iconSize),
                    )
                }
                Text(
                    text = text,
                    style = textStyle,
                    color = contentColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * While a button works, the ring takes the place of its [label]. The label keeps its room but is not drawn, so the
 * button keeps its width and its height, and TalkBack still reads its name.
 */
@Composable
fun PocketIonLabelOrRing(
    isWorking: Boolean,
    ringTint: Color,
    modifier: Modifier = Modifier,
    animated: Boolean = true,
    label: @Composable () -> Unit,
) {
    Box(modifier = modifier, propagateMinConstraints = true) {
        Box(
            modifier = Modifier.drawWithContent { if (!isWorking) drawContent() },
            propagateMinConstraints = true,
        ) {
            label()
        }
        if (isWorking) {
            Box(modifier = Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
                PocketIonBrandRingSpinner(size = UeSpec.Ring.ROW.dp, tint = ringTint, animated = animated)
            }
        }
    }
}

/**
 * Standardized two-button Approval CTA bar (Board 002, Board 051, `v2-ds-standard`):
 * - Leading tonal `Deny` capsule (`minWidth = 120dp`, `M 56`)
 * - Flexible primary monochrome `Allow` capsule (`weight(1f)`, `M 56`, optional biometric/shield icon)
 */
@Composable
fun PocketIonApprovalActionBar(
    denyText: String,
    allowText: String,
    onDeny: () -> Unit,
    onAllow: () -> Unit,
    modifier: Modifier = Modifier,
    allowIcon: ImageVector? = null,
    enabled: Boolean = true,
    isAllowLoading: Boolean = false,
    allowContentDescription: String? = null,
) {
    val style = LocalPocketIonStyle.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(style.spacing.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PocketIonSecondaryButton(
            text = denyText,
            onClick = onDeny,
            size = PocketIonButtonSize.MEDIUM_56,
            enabled = enabled && !isAllowLoading,
            modifier = Modifier.widthIn(min = style.metrics.buttonMediumDenyMinWidth),
        )
        PocketIonPrimaryButton(
            text = allowText,
            onClick = onAllow,
            size = PocketIonButtonSize.MEDIUM_56,
            enabled = enabled,
            isLoading = isAllowLoading,
            leadingIcon = allowIcon,
            contentDescription = allowContentDescription,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * Compact 7-slot semantic status pill / badge (e.g. `"High risk"`, `"Online"`, `"Queued · 2"`, Board 100).
 */
@Composable
fun PocketIonStatusPill(
    text: String,
    slot: PocketIonAccentSlot,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    showLeadingDot: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val bgColor = if (slot == PocketIonAccentSlot.NEUTRAL) {
        colors.surfaceWell
    } else {
        slot.fillColor(colors).copy(alpha = if (colors.isDark) 0.15f else 0.12f)
    }
    val fgColor = slot.textColor(colors)
    val shape = RoundedCornerShape(style.radii.capsule)

    val pillContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(horizontal = spacing.s10, vertical = spacing.s4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s6),
        ) {
            if (showLeadingDot) {
                StatusDot(color = slot.fillColor(colors), size = spacing.s6)
            }
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = fgColor,
                    modifier = Modifier.size(style.iconSizes.inline),
                )
            }
            Text(
                text = text,
                style = style.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = fgColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = shape,
            color = bgColor,
        ) {
            pillContent()
        }
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = bgColor,
        ) {
            pillContent()
        }
    }
}

/**
 * Filter pill (`v2-ds-standard`: `32dp` visual height, `r16`, `padH 13dp`, active monochrome fill vs
 * inactive `surfaceWell`, e.g. `"All 8"`, `"Docs 3"`).
 */
@Composable
fun PocketIonFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    count: Int? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val metrics = style.metrics
    val interactionSource = remember { MutableInteractionSource() }

    val bgColor by animateColorAsState(
        targetValue = if (selected) colors.monochromeCtaBackground else colors.surfaceWell,
        animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = style.reducedMotion),
        label = "filterPillBg",
    )
    val fgColor by animateColorAsState(
        targetValue = if (selected) colors.monochromeCtaForeground else colors.inkReading,
        animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = style.reducedMotion),
        label = "filterPillFg",
    )
    val displayText = if (count != null) "$label $count" else label

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier
            .defaultMinSize(minHeight = metrics.filterPillHeight)
            .antigravityTactilePress(interactionSource = interactionSource),
        shape = RoundedCornerShape(style.radii.filterPill),
        color = bgColor,
    ) {
        Box(
            modifier = Modifier
                .height(metrics.filterPillHeight)
                .padding(horizontal = metrics.filterPillHorizontalPadding),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = displayText,
                style = style.typography.eyebrow,
                color = fgColor,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * Android M3 outlined inline chip (`32dp` visual height, `r8` corner radius, 1dp hairline border)
 * used for Host switcher, Project/Branch selectors, and Chat diff badge (Boards 027, 051).
 */
@Composable
fun PocketIonOutlinedChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingDotSlot: PocketIonAccentSlot? = null,
    leadingIcon: ImageVector? = null,
    showDropdownChevron: Boolean = false,
    contentDescription: String? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val interactionSource = remember { MutableInteractionSource() }

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier
            .defaultMinSize(minHeight = style.metrics.filterPillHeight)
            .antigravityTactilePress(interactionSource = interactionSource)
            .then(
                if (contentDescription != null) {
                    Modifier.semantics { this.contentDescription = contentDescription }
                } else {
                    Modifier
                },
            ),
        shape = RoundedCornerShape(style.radii.chip),
        color = Color.Transparent,
        border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
    ) {
        Row(
            modifier = Modifier
                .height(style.metrics.filterPillHeight)
                .padding(start = spacing.s8, end = if (showDropdownChevron) spacing.s8 else spacing.s12),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s6),
        ) {
            if (leadingDotSlot != null) {
                StatusDot(
                    color = leadingDotSlot.fillColor(colors),
                    size = style.metrics.statusDotSize,
                )
            }
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(style.iconSizes.row),
                )
            }
            Text(
                text = label,
                style = style.typography.labelLarge,
                color = colors.inkReading,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            if (showDropdownChevron) {
                Icon(
                    imageVector = LineGlyphs.ChevronDown,
                    contentDescription = null,
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(style.iconSizes.badge),
                )
            }
        }
    }
}

/**
 * Floating-layer glass control pill (`v2-ds-standard` + Board 002: `36dp` height, directional glass
 * gradient, 1dp crystal rim, top specular highlight, zero expensive RenderEffect blur).
 */
@Composable
fun PocketIonFloatingGlassPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = LocalPocketIonStyle.current.metrics.toolbarPillHeight,
    horizontalPadding: Dp = LocalPocketIonStyle.current.metrics.glassPillHorizontalPadding,
    contentDescription: String? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val glass = style.glass
    val shape = RoundedCornerShape(style.radii.capsule)
    val interactionSource = remember { MutableInteractionSource() }

    val bgBrush = Brush.verticalGradient(
        colors = listOf(glass.controlTopFill, glass.controlBottomFill),
    )
    val specularBrush = Brush.verticalGradient(
        colors = listOf(glass.controlSpecularTop, Color.Transparent),
    )

    Row(
        modifier = modifier
            .defaultMinSize(minHeight = height)
            .clip(shape)
            .background(bgBrush)
            .border(style.metrics.glassBorderWidth, glass.controlBorder, shape)
            .padding(0.5.dp)
            .border(0.5.dp, specularBrush, shape)
            .antigravityTactilePress(interactionSource = interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .then(
                if (contentDescription != null) {
                    Modifier.semantics { this.contentDescription = contentDescription }
                } else {
                    Modifier
                },
            )
            .padding(horizontal = horizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(style.spacing.s6),
        content = content,
    )
}

/**
 * Single morphing trailing action state for PocketIon's 3-stage composer (Boards 002, 051, 057, 158):
 * `MIC` (idle empty) → `SEND` (has draft text/attachments) → `STOP` (agent running with empty draft).
 */
enum class PocketIonComposerActionMode {
    MIC,
    SEND,
    STOP,
}

/**
 * Reusable 3-stage composer chrome (`+` │ text + attachment chips │ single morphing action) matching
 * Boards 002, 027, 051, 057, and 158:
 * - Single-line capsule (`56dp` Android M3 height) that springs smoothly as lines or chips are added
 * - Optional `2dp` `slotIonBlue` focus border when focused/expanded
 * - Android 16 M3 Expressive `48×48dp` rounded-square external Send/Stop button (`16dp → 12dp` press
 *   shape morph per Board 158), or inline `48dp` mic icon when idle
 * - Respects `LocalReducedMotion` cleanly.
 */
@Composable
fun PocketIonComposerChrome(
    actionMode: PocketIonComposerActionMode,
    onAddClick: () -> Unit,
    onActionClick: () -> Unit,
    modifier: Modifier = Modifier,
    isFocused: Boolean = false,
    isExpanded: Boolean = false,
    addContentDescription: String = tr("Add context", "添加上下文"),
    micContentDescription: String = tr("Voice input", "语音输入"),
    sendContentDescription: String = tr("Send", "发送"),
    stopContentDescription: String = tr("Stop agent", "停止代理"),
    onActionLongClick: (() -> Unit)? = null,
    attachmentChips: (@Composable RowScope.() -> Unit)? = null,
    inputContent: @Composable BoxScope.() -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    val metrics = style.metrics
    val reducedMotion = style.reducedMotion

    val showExternalActionButton = actionMode != PocketIonComposerActionMode.MIC
    val borderColor by animateColorAsState(
        targetValue = if (isFocused) colors.slotIonBlue else colors.cardBorder,
        animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = reducedMotion),
        label = "composerBorderColor",
    )
    val borderWidth = if (isFocused) spacing.s2 else metrics.dividerThickness
    val containerRadius = if (isExpanded || attachmentChips != null) radii.composerExpanded else radii.xxl28

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(spacing.s8),
    ) {
        Surface(
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = metrics.buttonMediumHeight)
                .animateContentSize(
                    animationSpec = AntigravityMotion.Composer.heightSpec(reducedMotion = reducedMotion),
                ),
            shape = RoundedCornerShape(containerRadius),
            color = colors.surfacePopover,
            border = BorderStroke(borderWidth, borderColor),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = spacing.s4,
                        vertical = if (attachmentChips != null) spacing.s4 else 0.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(spacing.s4),
            ) {
                if (attachmentChips != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = spacing.s8, end = spacing.s8, top = spacing.s4),
                        horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                        verticalAlignment = Alignment.CenterVertically,
                        content = attachmentChips,
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = metrics.buttonMediumHeight),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.s2),
                ) {
                    IconButton(
                        onClick = onAddClick,
                        modifier = Modifier.size(metrics.minTouchTarget),
                    ) {
                        Icon(
                            imageVector = LineGlyphs.Plus,
                            contentDescription = addContentDescription,
                            tint = colors.inkReading,
                            modifier = Modifier.size(style.iconSizes.composer),
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(
                                end = if (showExternalActionButton) spacing.s12 else spacing.s4,
                            ),
                        contentAlignment = Alignment.CenterStart,
                        content = inputContent,
                    )

                    if (!showExternalActionButton) {
                        IconButton(
                            onClick = onActionClick,
                            modifier = Modifier.size(metrics.minTouchTarget),
                        ) {
                            Icon(
                                imageVector = LineGlyphs.Mic,
                                contentDescription = micContentDescription,
                                tint = colors.inkSecondary,
                                modifier = Modifier.size(style.iconSizes.composer),
                            )
                        }
                    }
                }
            }
        }

        if (showExternalActionButton) {
            PocketIonComposerMorphingActionButton(
                mode = actionMode,
                onClick = onActionClick,
                onLongClick = onActionLongClick,
                sendContentDescription = sendContentDescription,
                stopContentDescription = stopContentDescription,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PocketIonComposerMorphingActionButton(
    mode: PocketIonComposerActionMode,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    sendContentDescription: String,
    stopContentDescription: String,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val metrics = style.metrics
    val reducedMotion = style.reducedMotion
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val targetRadius = when {
        isPressed && style.profile.supportsShapeMorph && !reducedMotion ->
            AntigravityMotion.Composer.AndroidActionPressedRadius
        else -> AntigravityMotion.Composer.AndroidActionIdleRadius
    }
    val cornerRadius by animateDpAsState(
        targetValue = targetRadius,
        animationSpec = AntigravityMotion.Composer.shapeMorphSpec(reducedMotion = reducedMotion),
        label = "composerActionCornerMorph",
    )
    val bgColor by animateColorAsState(
        targetValue = when (mode) {
            PocketIonComposerActionMode.SEND -> colors.monochromeCtaBackground
            PocketIonComposerActionMode.STOP -> colors.surfacePopover
            PocketIonComposerActionMode.MIC -> colors.surfacePopover
        },
        animationSpec = AntigravityMotion.Springs.fastEffects(reducedMotion = reducedMotion),
        label = "composerActionBg",
    )
    val border = if (mode == PocketIonComposerActionMode.STOP) {
        BorderStroke(metrics.dividerThickness, colors.cardBorder)
    } else {
        null
    }
    val shape = RoundedCornerShape(cornerRadius)
    val description = if (mode == PocketIonComposerActionMode.STOP) stopContentDescription else sendContentDescription

    Surface(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(metrics.composerAndroidActionSize)
            .antigravityTactilePress(interactionSource = interactionSource)
            .clip(shape)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .semantics {
                this.contentDescription = description
                this.role = Role.Button
            },
        shape = shape,
        color = bgColor,
        border = border,
    ) {
        Box(contentAlignment = Alignment.Center) {
            AnimatedContent(
                targetState = mode,
                transitionSpec = { AntigravityMotion.Composer.actionSlotTransition(reducedMotion = reducedMotion) },
                label = "composerActionIconMorph",
            ) { activeMode ->
                when (activeMode) {
                    PocketIonComposerActionMode.SEND -> {
                        Icon(
                            imageVector = Icons.Rounded.ArrowUpward,
                            contentDescription = null,
                            tint = colors.monochromeCtaForeground,
                            modifier = Modifier.size(style.iconSizes.composer),
                        )
                    }

                    PocketIonComposerActionMode.STOP -> {
                        Box(
                            modifier = Modifier
                                .size(metrics.composerStopSquareSize + style.spacing.s2)
                                .clip(RoundedCornerShape(style.radii.xs4))
                                .background(colors.composerStopIcon),
                        )
                    }

                    PocketIonComposerActionMode.MIC -> {
                        Icon(
                            imageVector = LineGlyphs.Mic,
                            contentDescription = null,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(style.iconSizes.composer),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Attachment chip inside the composer (Board 002 `30dp` glass-on-glass / Board 057 Android `32dp r8`
 * with leading MIT file icon or custom icon, monospace filename, and remove `×` action).
 */
@Composable
fun PocketIonAttachmentChip(
    label: String,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    filePath: String? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    useCapsuleShape: Boolean = false,
    removeContentDescription: String = tr("Remove attachment", "移除附件"),
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val metrics = style.metrics
    val shape = RoundedCornerShape(
        if (useCapsuleShape) style.radii.attachmentChip else style.radii.chip,
    )
    val bgColor = if (useCapsuleShape) style.glass.nestedChipFill else colors.tonalButtonBackground
    val borderColor = if (useCapsuleShape) style.glass.nestedChipBorder else colors.cardBorder
    val height = if (useCapsuleShape) metrics.attachmentChipHeight else metrics.filterPillHeight

    Surface(
        modifier = modifier.height(height),
        shape = shape,
        color = bgColor,
        border = BorderStroke(metrics.dividerThickness, borderColor),
    ) {
        Row(
            modifier = Modifier.padding(start = spacing.s8, end = spacing.s6),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s6),
        ) {
            when {
                leadingIcon != null -> leadingIcon()
                filePath != null -> AntigravityFileIcon(
                    path = filePath,
                    size = style.iconSizes.row,
                    container = AntigravityFileIconContainer.BARE,
                )
            }
            Text(
                text = label,
                style = style.typography.mono12.copy(fontWeight = FontWeight.Medium),
                color = colors.inkReading,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            Box(
                modifier = Modifier
                    .size(metrics.attachmentChipCloseSize)
                    .clip(CircleShape)
                    .clickable(
                        role = Role.Button,
                        onClick = onRemove,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = removeContentDescription,
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(style.iconSizes.inline),
                )
            }
        }
    }
}

/**
 * Lightweight Canvas RMS voice waveform (Board 159: `3dp` bars in primary `slotIonBlue`, trailing 7-bar
 * fade-out; collapses cleanly to a single smooth level meter bar when `LocalReducedMotion` is enabled).
 */
@Composable
fun PocketIonVoiceWaveform(
    amplitudes: List<Float>,
    modifier: Modifier = Modifier,
    barColor: Color = LocalPocketIonStyle.current.colors.slotIonBlue,
    trackColor: Color = LocalPocketIonStyle.current.colors.ringTrack,
    height: Dp = LocalPocketIonStyle.current.spacing.s20,
) {
    val style = LocalPocketIonStyle.current
    val reducedMotion = style.reducedMotion
    val barWidth = AntigravityMotion.Voice.WaveformBarWidth
    val barGap = AntigravityMotion.Voice.WaveformBarGap
    val trailingFadeCount = AntigravityMotion.Voice.WAVEFORM_TRAILING_FADE_BARS

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height),
    ) {
        if (reducedMotion) {
            val level = (amplitudes.lastOrNull() ?: 0.2f).coerceIn(0.08f, 1f)
            val barH = size.height * 0.35f
            val topY = (size.height - barH) / 2f
            val corner = CornerRadius(barH / 2f, barH / 2f)
            drawRoundRect(
                color = trackColor,
                topLeft = Offset(0f, topY),
                size = Size(size.width, barH),
                cornerRadius = corner,
            )
            drawRoundRect(
                color = barColor,
                topLeft = Offset(0f, topY),
                size = Size(size.width * level, barH),
                cornerRadius = corner,
            )
            return@Canvas
        }

        val wPx = barWidth.toPx()
        val gapPx = barGap.toPx()
        val stride = (wPx + gapPx).coerceAtLeast(1f)
        val maxBars = ((size.width + gapPx) / stride).toInt().coerceAtLeast(1)
        val count = minOf(maxBars, amplitudes.size.coerceAtLeast(1))
        val minBarH = wPx.coerceAtLeast(2f)
        val corner = CornerRadius(wPx / 2f, wPx / 2f)

        for (i in 0 until count) {
            val sampleIdx = (amplitudes.size - count + i).coerceIn(0, (amplitudes.size - 1).coerceAtLeast(0))
            val amp = amplitudes.getOrElse(sampleIdx) { 0.15f }.coerceIn(0.12f, 1f)
            val barH = (size.height * amp).coerceAtLeast(minBarH)
            val topY = (size.height - barH) / 2f
            val x = i * stride
            val distanceFromStart = i
            val fadeAlpha = if (distanceFromStart < trailingFadeCount && count > trailingFadeCount) {
                0.28f + 0.72f * ((distanceFromStart + 1).toFloat() / trailingFadeCount.toFloat())
            } else {
                1f
            }
            drawRoundRect(
                color = barColor.copy(alpha = fadeAlpha),
                topLeft = Offset(x, topY),
                size = Size(wPx, barH),
                cornerRadius = corner,
            )
        }
    }
}
