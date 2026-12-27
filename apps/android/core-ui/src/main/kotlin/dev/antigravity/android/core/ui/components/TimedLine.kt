package dev.antigravity.android.core.ui.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints

/** Larger text may take this many lines more before its words are cut. */
private const val MORE_LINES_FOR_LARGER_TEXT = 1

/**
 * Words and then a time, `Run a command · 5m ago`. Only for a text with a time in it: TalkBack says [spoken], with the time
 * in full. What follows the last ` · ` is never cut, the words before it give way. Larger text may take one more line, and
 * the lines are about equally long, so that the time at the end stays in one piece.
 */
@Composable
fun TimedLine(
    text: String,
    spoken: String?,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    /** For the words before the time. Null: like the rest. */
    wordsColor: Color? = null,
) {
    val isLarger = LocalDensity.current.fontScale > 1f
    val lines = if (isLarger && maxLines < Int.MAX_VALUE) maxLines + MORE_LINES_FOR_LARGER_TEXT else maxLines
    val textStyle = if (isLarger) style.copy(lineBreak = LineBreak.Heading) else style
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val width = constraints.maxWidth
        val shown = remember(text, textStyle, lines, width, measurer) { measurer.withWholeTime(text, textStyle, lines, width) }
        Text(
            text = shown.withWordsIn(wordsColor),
            style = textStyle,
            color = color,
            maxLines = lines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.spokenAs(shown, spoken ?: text),
        )
    }
}

/** [text], or as many of its words as leave room for the time at its end: `You allowed git log --all… · 5m ago`. */
private fun TextMeasurer.withWholeTime(text: String, style: TextStyle, lines: Int, width: Int): String {
    val end = text.lastIndexOf(TIME_SEPARATOR)
    if (end <= 0 || width == Constraints.Infinity) return text
    fun layout(candidate: String): TextLayoutResult =
        measure(candidate, style, maxLines = lines, constraints = Constraints(maxWidth = width))
    val whole = layout(text)
    if (!whole.multiParagraph.didExceedMaxLines) return text

    fun cutAt(length: Int): String = text.take(length).trimEnd().removeSplitCharacter() + "…" + text.substring(end)
    var fits = 0
    var tooLong = minOf(end, whole.getLineEnd(whole.lineCount - 1)) + 1
    while (tooLong - fits > 1) {
        val middle = (fits + tooLong) / 2
        if (layout(cutAt(middle)).multiParagraph.didExceedMaxLines) tooLong = middle else fits = middle
    }
    return if (fits > 0) cutAt(fits) else text.substring(end + TIME_SEPARATOR.length)
}

private const val TIME_SEPARATOR = " · "

private fun String.withWordsIn(color: Color?): AnnotatedString {
    val line = this
    val end = line.lastIndexOf(TIME_SEPARATOR).takeIf { it >= 0 } ?: line.length
    return buildAnnotatedString {
        append(line)
        if (color != null) addStyle(SpanStyle(color = color), start = 0, end = end)
    }
}

/** Half of an emoji is not a character. */
private fun String.removeSplitCharacter(): String = if (lastOrNull()?.isHighSurrogate() == true) dropLast(1) else this

/** TalkBack says [spoken] where the page shows the shorter [shown]. */
fun Modifier.spokenAs(shown: String, spoken: String?): Modifier =
    if (spoken == null || spoken == shown) this else semantics { contentDescription = spoken }
