package dev.antigravity.android.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.wholeLines
import dev.antigravity.shared.model.UeWords

/** From here a title gets a second line instead of being cut. */
@Composable
fun isLargeText(): Boolean = LocalDensity.current.fontScale >= LocalPocketIonStyle.current.typography.largeTextFrom

/**
 * The first line of a sheet, with the room above it and half of the room under it. The other half is the list's, so that
 * what stands at its top can be touched around its edge.
 */
@Composable
internal fun SheetHeaderRow(
    header: SheetHeader,
    action: SheetAction?,
    hasHandle: Boolean,
    tags: SheetTags,
    onFieldFocus: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalPocketIonStyle.current.spacing
    val hasButton = action != null || (header as? SheetHeader.Title)?.onBack != null
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PocketIonPopupSpec.edge)
            // The handle brings its own room.
            .padding(top = if (hasHandle) 0.dp else spacing.s16, bottom = PocketIonPopupSpec.underHeader / 2)
            // A title alone is as high as its text on every board.
            .then(if (hasButton) Modifier.heightIn(min = PocketIonPopupSpec.headerHeight) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s4),
    ) {
        when (header) {
            is SheetHeader.Title -> SheetTitle(header, tags, Modifier.weight(1f))
            is SheetHeader.Search -> SheetSearchField(header, tags, onFieldFocus, Modifier.weight(1f))
        }
        if (action != null) SheetActionButton(action, tags.action)
    }
}

/** A word or a glyph that ends where the boxes do, or the ring in its place. All are the same button to a screen reader. */
@Composable
private fun SheetActionButton(action: SheetAction, tag: String) {
    val style = LocalPocketIonStyle.current
    val beside = (PocketIonPopupSpec.headerHeight - style.iconSizes.androidBar) / 2
    if (action.isLoading) {
        Box(
            modifier = Modifier
                .overhangEnd(beside)
                .testTag(tag)
                .size(PocketIonPopupSpec.headerHeight)
                .semantics(mergeDescendants = true) {
                    contentDescription = action.text
                    role = Role.Button
                    disabled()
                },
            contentAlignment = Alignment.Center,
        ) {
            PocketIonBrandRingSpinner(
                size = style.iconSizes.toolbar,
                strokeWidth = style.spacing.s2,
                tint = style.colors.inkSecondary,
            )
        }
    } else if (action.icon == null) {
        PocketIonTextActionButton(
            text = action.text,
            onClick = action.onClick,
            enabled = action.enabled,
            size = PocketIonButtonSize.REGULAR_48,
            horizontalPadding = style.spacing.s12,
            modifier = Modifier.overhangEnd(style.spacing.s12).testTag(tag),
        )
    } else {
        PocketIonTopBarIconButton(
            icon = action.icon,
            contentDescription = action.text,
            onClick = action.onClick,
            enabled = action.enabled,
            iconSize = style.iconSizes.androidBar,
            modifier = Modifier.overhangEnd(beside).testTag(tag),
        )
    }
}

@Composable
private fun SheetTitle(header: SheetHeader.Title, tags: SheetTags, modifier: Modifier) {
    val style = LocalPocketIonStyle.current
    val lines = if (isLargeText()) 2 else 1
    if (header.onBack != null) {
        val beside = (PocketIonPopupSpec.headerHeight - style.iconSizes.androidBar) / 2
        AntigravityBackButton(
            onClick = header.onBack,
            modifier = Modifier.overhangStart(beside).testTag(tags.back),
        )
    }
    Column(modifier = modifier) {
        Text(
            text = header.title,
            style = style.typography.titleLarge.wholeLines(),
            color = style.colors.inkReading,
            maxLines = lines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { heading() }.testTag(tags.title),
        )
        if (!header.subtitle.isNullOrBlank()) {
            Text(
                text = header.subtitle,
                style = style.typography.bodyMedium.wholeLines(),
                color = style.colors.inkSecondary,
                maxLines = lines,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The field that searches the sheet's own list. It stands where the title would. */
@Composable
private fun SheetSearchField(
    header: SheetHeader.Search,
    tags: SheetTags,
    onFocus: (Boolean) -> Unit,
    modifier: Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val textStyle = style.typography.bodyLarge
    val keyboard = LocalSoftwareKeyboardController.current
    Row(
        modifier = modifier
            .heightIn(min = PocketIonPopupSpec.fieldHeight)
            .background(
                if (colors.isDark) colors.surfacePopover else colors.surfaceElevated,
                RoundedCornerShape(PocketIonPopupSpec.fieldHeight / 2),
            )
            // The cross ends as far from the side as the glass starts.
            .padding(
                start = if (header.onBack == null) spacing.s16 else spacing.s4,
                end = if (header.query.isEmpty()) spacing.s16 else spacing.s4,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (header.onBack == null) spacing.s16 else spacing.s4),
    ) {
        if (header.onBack != null) {
            AntigravityBackButton(onClick = header.onBack, modifier = Modifier.testTag(tags.back))
        } else {
            Icon(
                imageVector = LineGlyphs.Search,
                contentDescription = null,
                tint = colors.inkSecondary,
                modifier = Modifier.size(style.iconSizes.androidBar),
            )
        }
        BasicTextField(
            value = header.query,
            onValueChange = header.onQueryChange,
            singleLine = true,
            textStyle = textStyle.copy(color = colors.inkReading),
            cursorBrush = SolidColor(colors.accentPeriwinkle),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { onFocus(it.isFocused) }
                .testTag(tags.searchField),
            decorationBox = { field ->
                Box(
                    // The whole height takes the tap, not only the line.
                    modifier = Modifier.heightIn(min = PocketIonPopupSpec.fieldHeight),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (header.query.isEmpty()) {
                        Text(
                            text = header.placeholder,
                            style = textStyle,
                            color = colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    field()
                }
            },
        )
        if (header.query.isNotEmpty()) {
            PocketIonTopBarIconButton(
                icon = LineGlyphs.Close,
                contentDescription = UeWords.clearSearch(LocalAppLanguage.current),
                onClick = { header.onQueryChange("") },
                tint = colors.inkSecondary,
                iconSize = style.iconSizes.androidBar,
                modifier = Modifier.testTag(tags.searchClear),
            )
        }
    }
}
