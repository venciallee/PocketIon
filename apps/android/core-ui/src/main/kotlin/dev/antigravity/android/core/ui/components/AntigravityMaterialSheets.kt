package dev.antigravity.android.core.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.UeWords

/** The sheets from before [PocketIonModalSheet] with a [SheetKind], drawn by the same frame. It goes in 21 to 23: don't call it. */
@Composable
fun AntigravityMaterialSheetContainer(
    onDismiss: () -> Unit,
    /** For the place behind the sheet. What names or sizes the sheet goes into [sheetModifier]. */
    modifier: Modifier = Modifier,
    sheetModifier: Modifier = Modifier,
    /** Off when [content] has a `BackHandler` of its own. */
    enableBackHandler: Boolean = true,
    /** Something was typed or changed: a swipe or a tap outside doesn't throw it away. Back and the sheet's own button do. */
    isDirty: Boolean = false,
    showDragHandle: Boolean = true,
    containerColor: Color = LocalAntigravityColors.current.surfaceSheetContainer,
    scrimColor: Color = LocalPocketIonStyle.current.glass.sheetScrimColor,
    /** The page behind the sheet, where the caller has none. */
    backdrop: (@Composable BoxScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(modifier = modifier.fillMaxSize()) { backdrop?.invoke(this) }
    PocketIonSheetFrame(
        onDismiss = onDismiss,
        showsHandle = showDragHandle,
        closesByTouch = !isDirty,
        closesByBack = enableBackHandler,
        containerColor = containerColor,
        scrimColor = scrimColor,
    ) {
        Column(modifier = sheetModifier.fillMaxWidth().navigationBarsPadding(), content = content)
    }
}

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
                        contentDescription = UeWords.clearSearch(LocalAppLanguage.current),
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(icons.toolbar),
                    )
                }
            }
        }
    }
}
