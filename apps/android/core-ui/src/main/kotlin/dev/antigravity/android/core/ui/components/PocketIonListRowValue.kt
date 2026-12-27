package dev.antigravity.android.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.UeSpec

/** The dot of a state in a row's second line (`v2-ds-sheets`). The word after it says the same, so it is silent. */
@Composable
fun PocketIonStateDot(color: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(UeSpec.Row.DOT.dp).background(color, CircleShape))
}

/** The row's title, drawn with [parts] when it has some. A screen reader reads [title] either way. */
@Composable
internal fun ListRowTitle(title: String, parts: AnnotatedString?, style: TextStyle, color: Color, maxLines: Int) {
    if (parts == null) {
        Text(text = title, style = style, color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    } else {
        Text(
            text = parts,
            style = style,
            color = color,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            // Not a description: the name is found and copied without the places where it may break.
            modifier = Modifier.semantics { text = AnnotatedString(title) },
        )
    }
}

/** What is drawn at the end of a [PocketIonListRow], a time for example, and what a screen reader says for it. */
@Composable
internal fun ListRowValue(
    value: String,
    spoken: String?,
    color: Color,
    style: TextStyle,
    modifier: Modifier = Modifier,
    /** Under the texts, with large text: it has the row's whole width and takes the lines it needs. */
    wraps: Boolean = false,
) {
    Text(
        text = value,
        style = style,
        color = color,
        maxLines = if (wraps) Int.MAX_VALUE else 1,
        softWrap = wraps,
        modifier = modifier.spokenAs(value, spoken),
    )
}

/** A name that may take [lines] lines, and the value beside it that must not push it over them. */
internal class ListRowName(
    val name: AnnotatedString,
    val nameStyle: TextStyle,
    val lines: Int,
    val value: String,
    val valueStyle: TextStyle,
    /** What else stands in the row, with the gaps. */
    val taken: Dp,
)

/**
 * Tells [content] whether the row's value has to go under its texts. With [name] it is measured, else it is [isUnder].
 * Measuring costs a second composition, so only a row whose name is as important as its value asks for it.
 */
@Composable
internal fun ListRowValuePlace(
    modifier: Modifier,
    name: ListRowName?,
    isUnder: Boolean,
    content: @Composable (modifier: Modifier, valueIsUnder: Boolean) -> Unit,
) {
    if (name == null) {
        content(modifier, isUnder)
        return
    }
    val measurer = rememberTextMeasurer(cacheSize = 2)
    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.CenterStart) {
        val beside = with(LocalDensity.current) { name.taken.roundToPx() } +
            measurer.measure(name.value, name.valueStyle, maxLines = 1, softWrap = false).size.width
        val room = (constraints.maxWidth - beside).coerceAtLeast(0)
        val lines = measurer.measure(name.name, name.nameStyle, constraints = Constraints(maxWidth = room)).lineCount
        content(Modifier.fillMaxWidth(), lines > name.lines)
    }
}

/** The value's look: a time on a sheet is small, and what asks for something is stronger. */
@Composable
internal fun listRowValueStyle(asks: Boolean, isTime: Boolean): TextStyle {
    val typography = LocalPocketIonStyle.current.typography
    val base = if (isTime && LocalIsOnSheet.current) typography.bodySmall else typography.bodyMedium
    return if (asks) base.copy(fontWeight = FontWeight.SemiBold) else base
}
