package dev.antigravity.android.core.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow

/**
 * Words with a time in them, `Run a command · 5m ago`. TalkBack says [spoken], with the time in full.
 * One line, but larger text takes the lines it needs, so that the time is never cut. The lines are about equally long,
 * so the time at the end stays in one piece.
 */
@Composable
fun TimedLine(
    text: String,
    spoken: String?,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
) {
    val isLarger = LocalDensity.current.fontScale > 1f
    Text(
        text = text,
        style = if (isLarger) style.copy(lineBreak = LineBreak.Heading) else style,
        color = color,
        maxLines = if (isLarger) Int.MAX_VALUE else maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.spokenAs(text, spoken),
    )
}

/** TalkBack says [spoken] where the page shows the shorter [shown]. */
fun Modifier.spokenAs(shown: String, spoken: String?): Modifier =
    if (spoken == null || spoken == shown) this else semantics { contentDescription = spoken }
