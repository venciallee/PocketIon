package dev.antigravity.android.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import dev.antigravity.android.core.ui.components.PocketIonListRow

/** A row of a list to pick from (`v2-ds-sheets`): a tap is the choice, and the chosen one has a check and a stronger name. */
@Composable
internal fun PickRow(
    title: String,
    isChosen: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    titleParts: AnnotatedString? = null,
    titleLines: Int = 1,
    subtitle: String? = null,
    value: String? = null,
    spokenValue: String? = null,
    enabled: Boolean = true,
) {
    PocketIonListRow(
        title = title,
        titleParts = titleParts,
        titleLines = titleLines,
        titleWeight = if (isChosen) FontWeight.Medium else FontWeight.Normal,
        subtitle = subtitle,
        subtitleMaxLines = 1,
        trailingValue = value,
        trailingValueSpoken = spokenValue,
        // The check says it; the box keeps one colour.
        containerColor = Color.Transparent,
        selected = isChosen,
        enabled = enabled,
        onClick = onClick,
        modifier = modifier,
    )
}
