package dev.antigravity.android.core.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import kotlinx.coroutines.launch

/**
 * Material Design 3 Expressive Modal Bottom Sheet overlay container following PocketIon v2 tokens
 * (Board 001, Board 002, Board 153, `v2-ds-standard`):
 * - Tonal surface ([AntigravityExtendedColors.surfaceSheetContainer]) + 1dp hairline border with
 *   `shadowElevation = 0.dp` by default (zero offscreen shadow overdraw per Perf Guardrails)
 * - Single-source adaptive top corner radius (`28dp` Android 12–16, `24dp` Android 10–11)
 * - Centered drag handle with velocity-preserving swipe-to-dismiss (`> 600dp/s` or `>= 40%` drag)
 * - Board 153 motion: expressive spring / emphasized-decelerate entry, scrim fade (`250ms`), and
 *   instant / `150ms` cross-fade under Android Remove Animations / Reduce Motion
 * - Built-in system [BackHandler], navigation bar, and IME inset handling
 * - Renders inside the caller's composition root so live devices and Compose/Roborazzi UI tests
 *   observe unified bounds and semantics cleanly.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AntigravityMaterialSheetContainer(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    sheetModifier: Modifier = Modifier,
    scrimTestTag: String? = null,
    onScrimClick: (() -> Unit)? = null,
    enableBackHandler: Boolean = true,
    showDragHandle: Boolean = true,
    containerColor: Color = LocalAntigravityColors.current.surfaceSheetContainer,
    shadowElevation: Dp = 0.dp,
    backdrop: (@Composable BoxScope.() -> Unit)? = null,
    showBorder: Boolean = true,
    animated: Boolean = true,
    scrimColor: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val profile = style.profile
    val metrics = style.metrics
    val spacing = style.spacing
    val glass = style.glass
    val reducedMotion = style.reducedMotion

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val minDismissThresholdPx = with(density) { (metrics.minTouchTarget + spacing.s40).toPx() }
    val dismissVelocityPxPerSec = with(density) { AntigravityMotion.Sheet.DISMISS_VELOCITY_DP_PER_SEC.dp.toPx() }
    val fallbackSlideDistancePx = with(density) { (spacing.s48 * 6).toPx() }

    var sheetHeightPx by remember { mutableFloatStateOf(0f) }
    val dragOffsetY = remember { Animatable(0f) }
    val enterProgress = remember { Animatable(if (animated) 0f else 1f) }
    val scrimProgress = remember { Animatable(if (animated) 0f else 1f) }

    LaunchedEffect(animated, reducedMotion) {
        if (!animated) {
            enterProgress.snapTo(1f)
            scrimProgress.snapTo(1f)
        } else {
            launch {
                scrimProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = AntigravityMotion.Sheet.scrimSpec(reducedMotion),
                )
            }
            enterProgress.animateTo(
                targetValue = 1f,
                animationSpec = AntigravityMotion.Sheet.enterSpec(profile, reducedMotion),
            )
        }
    }

    BackHandler(enabled = enableBackHandler) {
        onDismiss()
    }
    PocketIonToastCover()

    val resolvedScrimColor = scrimColor ?: glass.sheetScrimColor
    val sheetRadius = profile.sheetCornerRadius
    val sheetShape = RoundedCornerShape(topStart = sheetRadius, topEnd = sheetRadius)
    val sheetBorder = if (showBorder) BorderStroke(metrics.dividerThickness, colors.cardBorder) else null

    Box(modifier = modifier.fillMaxSize()) {
        backdrop?.invoke(this)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val threshold = if (sheetHeightPx > 0f) {
                        (sheetHeightPx * AntigravityMotion.Sheet.DISMISS_FRACTION_THRESHOLD)
                            .coerceAtLeast(minDismissThresholdPx)
                    } else {
                        minDismissThresholdPx
                    }
                    val dragFraction = (dragOffsetY.value / (threshold * 2.5f)).coerceIn(0f, 0.7f)
                    alpha = (scrimProgress.value * (1f - dragFraction)).coerceIn(0f, 1f)
                }
                .background(resolvedScrimColor)
                .then(if (scrimTestTag != null) Modifier.testTag(scrimTestTag) else Modifier)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onScrimClick ?: onDismiss,
                ),
        )

        Surface(
            modifier = sheetModifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { size ->
                    if (size.height > 0) {
                        sheetHeightPx = size.height.toFloat()
                    }
                }
                .graphicsLayer {
                    if (reducedMotion) {
                        alpha = enterProgress.value.coerceIn(0f, 1f)
                        translationY = dragOffsetY.value
                    } else {
                        val travelPx = if (sheetHeightPx > 0f) sheetHeightPx else fallbackSlideDistancePx
                        translationY = (1f - enterProgress.value) * travelPx + dragOffsetY.value
                    }
                },
            shape = sheetShape,
            color = containerColor,
            border = sheetBorder,
            tonalElevation = 0.dp,
            shadowElevation = shadowElevation,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                if (showDragHandle) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .draggable(
                                orientation = Orientation.Vertical,
                                state = rememberDraggableState { delta ->
                                    scope.launch {
                                        val next = (dragOffsetY.value + delta).coerceAtLeast(0f)
                                        dragOffsetY.snapTo(next)
                                    }
                                },
                                onDragStopped = { velocity ->
                                    val threshold = if (sheetHeightPx > 0f) {
                                        (sheetHeightPx * AntigravityMotion.Sheet.DISMISS_FRACTION_THRESHOLD)
                                            .coerceAtLeast(minDismissThresholdPx)
                                    } else {
                                        minDismissThresholdPx
                                    }
                                    if (dragOffsetY.value > threshold || velocity > dismissVelocityPxPerSec) {
                                        onDismiss()
                                    } else {
                                        scope.launch {
                                            dragOffsetY.animateTo(
                                                targetValue = 0f,
                                                initialVelocity = velocity,
                                                animationSpec = AntigravityMotion.Springs.defaultSpatial(
                                                    reducedMotion = reducedMotion,
                                                ),
                                            )
                                        }
                                    }
                                },
                            )
                            .padding(top = spacing.s16, bottom = spacing.s14),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(metrics.sheetHandleWidth)
                                .height(metrics.sheetHandleHeight)
                                .clip(RoundedCornerShape(style.radii.full))
                                .background(colors.sheetHandle),
                        )
                    }
                }
                CompositionLocalProvider(LocalIsOnSheet provides true) {
                    content()
                }
            }
        }
    }
}

/** Rows on a sheet are one step lighter than rows on a page. */
internal val LocalIsOnSheet = staticCompositionLocalOf { false }

/**
 * Material Design 3 Elevated Popup / Menu container (`surfacePopover`, 1dp hairline border,
 * zero heavy blur on Android 10–11) used by anchored menus, slash command autocomplete, and sort dropdowns.
 */
@Composable
fun AntigravityMaterialElevatedPopupSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = LocalPocketIonStyle.current.radii.popover,
    containerColor: Color = LocalAntigravityColors.current.surfaceMenu,
    tonalElevation: Dp = 0.dp,
    shadowElevation: Dp = if (LocalPocketIonStyle.current.profile.supportsSurfaceBlur) 6.dp else 4.dp,
    content: @Composable () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(cornerRadius),
        color = containerColor,
        // White on white needs its edge; on dark the lighter fill is enough.
        border = if (style.colors.isDark) null else BorderStroke(style.metrics.dividerThickness, style.colors.cardBorder),
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        content = content,
    )
}

/**
 * Material Design 3 Tonal Section Card (`surfaceSheetGroup`, `20dp` Android radius, crisp hairline rim)
 * designed for grouped rows inside M3 bottom sheets.
 */
@Composable
fun AntigravityMaterialSheetGroupCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = LocalPocketIonStyle.current.radii.card,
    containerColor: Color = LocalAntigravityColors.current.surfaceSheetGroup,
    borderColor: Color = LocalAntigravityColors.current.cardBorder,
    content: @Composable () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(cornerRadius),
        color = containerColor,
        border = BorderStroke(style.metrics.dividerThickness, borderColor),
        tonalElevation = 0.dp,
        content = content,
    )
}

/**
 * Authentic Material Design 3 `56dp` Pill Search Bar (`CircleShape`, `surfaceWell` / `surfacePopover`,
 * leading back/search affordance, clear icon button, `48dp` touch targets).
 */
@Composable
fun AntigravityMaterialSearchBarPill(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    inputTestTag: String,
    modifier: Modifier = Modifier,
    onBackClick: (() -> Unit)? = null,
    onSubmit: (() -> Unit)? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val metrics = style.metrics
    val icons = style.iconSizes

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = metrics.buttonMediumHeight),
        shape = CircleShape,
        color = colors.surfacePopover,
        border = BorderStroke(metrics.dividerThickness, colors.cardBorder),
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = if (onBackClick != null) spacing.s4 else spacing.s16,
                    end = spacing.s6,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s8),
        ) {
            if (onBackClick != null) {
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier
                        .size(metrics.minTouchTarget)
                        .testTag("btn-close-search"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = tr("Close search", "关闭搜索"),
                        tint = colors.inkReading,
                        modifier = Modifier.size(icons.composer),
                    )
                }
            } else {
                Icon(
                    imageVector = LineGlyphs.Search,
                    contentDescription = null,
                    tint = colors.inkSecondary,
                    modifier = Modifier.size(icons.composer),
                )
            }

            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = spacing.s14)
                    .testTag(inputTestTag),
                singleLine = true,
                textStyle = style.typography.bodyLarge.copy(
                    color = colors.inkReading,
                ),
                cursorBrush = SolidColor(colors.accentPeriwinkle),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit?.invoke() }),
                decorationBox = { innerTextField ->
                    if (query.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = style.typography.bodyLarge,
                            color = colors.inkMuted,
                            maxLines = 1,
                        )
                    }
                    innerTextField()
                },
            )

            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier
                        .size(metrics.minTouchTarget)
                        .testTag("btn-clear-search"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = tr("Clear search", "清除搜索内容"),
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(icons.toolbar),
                    )
                }
            }
        }
    }
}
