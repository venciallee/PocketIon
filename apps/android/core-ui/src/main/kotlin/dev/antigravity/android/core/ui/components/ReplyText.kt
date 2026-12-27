package dev.antigravity.android.core.ui.components

import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.theme.AntigravityExtendedColors
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.markdown.MarkdownInline
import kotlin.math.max
import kotlin.math.min

/*
 * The words of a reply: bold in ink, code and keys on a grey chip, blue with a line under it for what opens.
 *
 * The chip is drawn behind the text and takes its room from the text itself, so nothing is added to what the agent wrote
 * and copying gives it back as it is:
 * - every word of a chip is a placeholder as wide as the word plus the chip's padding before it, and the word is drawn into
 *   it. That keeps the padding also where a line starts, so on each of its lines the chip starts on the text margin;
 * - in the middle of a line the space before a word is narrower by that padding, so the words stand as far apart as typed.
 */

internal val CHIP_PADDING_X = 4.dp
private val CHIP_PADDING_Y = 2.5.dp
private val CHIP_RADIUS = 4.dp
private val CHIP_AIR = 3.dp
private val LINK_LINE_OFFSET = 3.dp
private val LINK_LINE = 1.dp

/** Code in a sentence is a little smaller than the sentence. */
private const val CODE_SCALE = 0.86f
private const val RAISED_SCALE = 0.65f

/** How far raised and lowered characters move, in the ascent of the text they stand in: as far as a browser moves them. */
internal val RAISED = BaselineShift(0.42f)
internal val LOWERED = BaselineShift(-0.28f)

/** What of the em a mark covers above and below the baseline: the characters, not the whole line. */
private const val MARK_ASCENT = 0.93f
private const val MARK_DESCENT = 0.24f

/** What of the em the chip covers above and below the baseline, before its padding. */
private const val CHIP_ASCENT = 0.94f
private const val CHIP_DESCENT = 0.24f

/** A word of code up to this wide moves to the next line whole. A longer one is cut where a path can be cut. */
private val KEEP_WHOLE = 120.dp

/** No piece of a chip is wider than this, so it fits on a line of a list or a callout on a small phone. */
internal val REPLY_WORD_ROOM = 220.dp

private const val INLINE_CONTENT_TAG = "androidx.compose.foundation.text.inlineContent"

/** One chip in the text. */
internal class ReplyChip(
    val fontSizePx: Float,
    val color: Color,
    /** The words, each drawn into its own placeholder. */
    val pieces: List<ReplyChipPiece>,
    /** Which of the text's placeholders is the first of [pieces]; the others follow it. */
    val firstPlaceholder: Int,
    /** The air before the chip, in the room of its first piece. */
    val airBefore: Float,
)

internal class ReplyChipPiece(
    /** Where it starts in the text. */
    val start: Int,
    val glyphs: TextLayoutResult,
    /** What is free before the glyphs: the chip's padding, for the first piece the air as well. */
    val inset: Float,
    /** The next piece follows without a space, and its padding is in the room of this one. */
    val isCut: Boolean,
)

/** The words of one block, ready to be laid out. Built once per text, size and theme. */
internal class ReplyTextContent(
    val text: AnnotatedString,
    val inlineContent: Map<String, InlineTextContent>,
    val chips: List<ReplyChip>,
    val links: List<AnnotatedString.Range<Unit>>,
    val marked: List<AnnotatedString.Range<Unit>> = emptyList(),
) {
    val isPlain: Boolean get() = chips.isEmpty() && links.isEmpty() && marked.isEmpty()

    /** What a `TextMeasurer` needs to measure this text as it will be shown. */
    val placeholders: List<AnnotatedString.Range<Placeholder>> by lazy(LazyThreadSafetyMode.NONE) {
        if (inlineContent.isEmpty()) {
            emptyList()
        } else {
            text.getStringAnnotations(INLINE_CONTENT_TAG, 0, text.length).mapNotNull { range ->
                inlineContent[range.item]?.let { AnnotatedString.Range(it.placeholder, range.start, range.end) }
            }
        }
    }
}

/** Colours a run of words is built with. [strong] is for bold, code and keys. */
internal data class ReplyTextColors(
    val strong: Color,
    val muted: Color,
    val link: Color,
) {
    companion object {
        fun of(colors: AntigravityExtendedColors, strong: Color = colors.inkReading) = ReplyTextColors(
            strong = strong,
            muted = colors.inkMuted,
            link = colors.slotIonBlueText,
        )
    }
}

/**
 * The words of chips, laid out once: a reply says the same names again and again. Bounded.
 */
internal class ReplyEdgeCharacters(
    private val resolver: FontFamily.Resolver,
    private val density: Density,
    private val direction: LayoutDirection,
) {
    /** Most text has no code in it. */
    private val measurer by lazy(LazyThreadSafetyMode.NONE) { TextMeasurer(resolver, density, direction, cacheSize = 0) }

    private data class Key(
        val text: String,
        val fontSizePx: Float,
        val density: Float,
        val weight: Int,
        val style: Int,
        val struck: Boolean,
        val mono: Boolean,
    )

    fun layout(text: String, style: SpanStyle): TextLayoutResult {
        val key = Key(
            text = text,
            fontSizePx = with(density) { style.fontSize.toPx() },
            density = density.density,
            weight = style.fontWeight?.weight ?: FontWeight.Normal.weight,
            style = style.fontStyle?.value ?: 0,
            struck = style.textDecoration == TextDecoration.LineThrough,
            mono = style.fontFamily == FontFamily.Monospace,
        )
        synchronized(cache) { cache[key] }?.let { return it }
        val made = measurer.measure(
            text = text,
            style = TextStyle(
                fontFamily = style.fontFamily,
                fontSize = style.fontSize,
                fontWeight = style.fontWeight,
                fontStyle = style.fontStyle,
                textDecoration = style.textDecoration,
            ),
            softWrap = false,
            maxLines = 1,
        )
        synchronized(cache) { cache[key] = made }
        return made
    }

    companion object {
        private const val MAX_ENTRIES = 512
        private val cache = object : LinkedHashMap<Key, TextLayoutResult>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, TextLayoutResult>?): Boolean = size > MAX_ENTRIES
        }

        fun clearAll() = synchronized(cache) { cache.clear() }
    }
}

@Composable
internal fun rememberReplyEdgeCharacters(): ReplyEdgeCharacters {
    val resolver = LocalFontFamilyResolver.current
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    return remember(resolver, density, direction) {
        ReplyEdgeCharacters(resolver, density, direction)
    }
}

/** The words of [inlines] at the size of [style]. */
@Composable
internal fun rememberReplyText(
    inlines: List<MarkdownInline>,
    style: TextStyle,
    onLinkClick: (String, String?) -> Unit,
    strong: Color = LocalPocketIonStyle.current.colors.inkReading,
    wordRoom: Dp = REPLY_WORD_ROOM,
    keepWhole: Dp = KEEP_WHOLE,
): ReplyTextContent {
    val colors = LocalPocketIonStyle.current.colors
    val density = LocalDensity.current
    val glyphs = rememberReplyEdgeCharacters()
    return remember(inlines, colors, strong, onLinkClick, style.fontSize, style.fontWeight, density, glyphs, wordRoom, keepWhole) {
        buildReplyText(inlines, style, ReplyTextColors.of(colors, strong), density, glyphs, onLinkClick, wordRoom, keepWhole)
    }
}

/** A run of words, with its chips and the lines under its links. */
@Composable
internal fun ReplyText(
    inlines: List<MarkdownInline>,
    style: TextStyle,
    color: Color,
    onLinkClick: (String, String?) -> Unit,
    modifier: Modifier = Modifier,
    strong: Color = LocalPocketIonStyle.current.colors.inkReading,
    textAlign: TextAlign? = null,
) {
    ReplyText(
        content = rememberReplyText(inlines, style, onLinkClick, strong),
        style = style,
        color = color,
        modifier = modifier,
        textAlign = textAlign,
    )
}

@Composable
internal fun ReplyText(
    content: ReplyTextContent,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    textAlign: TextAlign? = null,
    softWrap: Boolean = true,
) {
    if (content.isPlain) {
        Text(
            text = content.text,
            style = style,
            color = color,
            textAlign = textAlign,
            softWrap = softWrap,
            modifier = modifier,
        )
        return
    }
    val colors = LocalPocketIonStyle.current.colors
    // Read while drawing only: a new layout redraws the marks and composes nothing.
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text = content.text,
        style = style,
        color = color,
        textAlign = textAlign,
        softWrap = softWrap,
        inlineContent = content.inlineContent,
        onTextLayout = { layout = it },
        modifier = modifier.drawWithCache {
            val marks = layout?.let { replyTextMarks(content, it, size, this) }
            val chipColor = colors.surfaceInlineChip
            val lineColor = colors.linkUnderline
            val markColor = colors.surfaceMarkedText
            val radius = CornerRadius(CHIP_RADIUS.toPx())
            onDrawBehind {
                if (marks == null) return@onDrawBehind
                for (rect in marks.marked) drawRect(markColor, rect.topLeft, rect.size)
                for (rect in marks.chips) drawRoundRect(chipColor, rect.topLeft, rect.size, radius)
                for (rect in marks.links) drawRect(lineColor, rect.topLeft, rect.size)
                for (glyph in marks.glyphs) drawText(glyph.layout, glyph.color, glyph.topLeft)
            }
        },
    )
}

internal class ReplyGlyphMark(val layout: TextLayoutResult, val color: Color, val topLeft: Offset)

internal class ReplyTextMarks(
    val chips: List<Rect>,
    val links: List<Rect>,
    val marked: List<Rect>,
    val glyphs: List<ReplyGlyphMark>,
)

/** Where the chips, their edge characters and the lines under links go in [layout]. One pass over the marked ranges. */
internal fun replyTextMarks(content: ReplyTextContent, layout: TextLayoutResult, size: Size, density: Density): ReplyTextMarks? {
    // The text just changed and its layout is still the old one.
    if (layout.layoutInput.text.text != content.text.text) return null
    val chips = ArrayList<Rect>(content.chips.size + 2)
    val glyphs = ArrayList<ReplyGlyphMark>(content.chips.size * 2)
    val links = ArrayList<Rect>(content.links.size + 2)
    val marked = ArrayList<Rect>(content.marked.size)
    with(density) {
        val textSize = layout.layoutInput.style.fontSize.let { if (it.isSp) it.toPx() else 16.sp.toPx() }
        for (mark in content.marked) {
            layout.forEachLineOf(mark.start, mark.end) { line, from, to ->
                val left = layout.getBoundingBox(from).left
                val right = layout.getBoundingBox(to - 1).right
                val baseline = layout.getLineBaseline(line)
                marked.add(
                    Rect(min(left, right), baseline - textSize * MARK_ASCENT, max(left, right), baseline + textSize * MARK_DESCENT),
                )
            }
        }
        val padX = CHIP_PADDING_X.toPx()
        val padY = CHIP_PADDING_Y.toPx()
        for (chip in content.chips) addChip(chip, layout, size.width, padX, padY, chips, glyphs)
        val offset = LINK_LINE_OFFSET.toPx()
        val thickness = LINK_LINE.toPx()
        for (link in content.links) {
            layout.forEachLineOf(link.start, link.end) { line, from, to ->
                val left = layout.getBoundingBox(from).left
                val right = layout.getBoundingBox(to - 1).right
                val top = layout.getLineBaseline(line) + offset
                links.add(Rect(min(left, right), top, max(left, right), top + thickness))
            }
        }
    }
    return ReplyTextMarks(chips, links, marked, glyphs)
}

/** The ground of [chip] on every line it is on, and its words. */
private fun addChip(
    chip: ReplyChip,
    layout: TextLayoutResult,
    width: Float,
    padX: Float,
    padY: Float,
    chips: MutableList<Rect>,
    glyphs: MutableList<ReplyGlyphMark>,
) {
    val rects = layout.placeholderRects
    var at = 0
    while (at < chip.pieces.size) {
        // Null when it is past the last line that shows.
        val opening = rects.getOrNull(chip.firstPlaceholder + at) ?: return
        val line = layout.getLineForOffset(chip.pieces[at].start)
        val baseline = layout.getLineBaseline(line)
        // At the start of a line no air is needed: what is on this line moves up to the margin.
        val air = if (at == 0) chip.airBefore else 0f
        val unusedAir = if (opening.left < 0.5f) air else 0f
        val left = opening.left + air - unusedAir
        var right = left
        while (at < chip.pieces.size && layout.getLineForOffset(chip.pieces[at].start) == line) {
            val piece = chip.pieces[at]
            val rect = rects.getOrNull(chip.firstPlaceholder + at) ?: break
            val wide = piece.glyphs.size.width
            var x = rect.left + piece.inset - unusedAir
            // Its room is narrower than it. At the end of a line it would reach out of the text.
            if (piece.isCut) x = min(x, max(rect.left, width - wide))
            glyphs.add(ReplyGlyphMark(piece.glyphs, chip.color, Offset(x, baseline - piece.glyphs.firstBaseline)))
            at += 1
            right = (x + wide + padX).let { if (at < chip.pieces.size) min(width, it) else it }
        }
        chips.add(
            Rect(
                left = left,
                top = baseline - chip.fontSizePx * CHIP_ASCENT - padY,
                right = max(left, right),
                bottom = baseline + chip.fontSizePx * CHIP_DESCENT + padY,
            ),
        )
    }
}

private inline fun TextLayoutResult.forEachLineOf(start: Int, end: Int, block: (line: Int, from: Int, to: Int) -> Unit) {
    if (end <= start || start >= layoutInput.text.length) return
    val first = getLineForOffset(start)
    val last = min(getLineForOffset(end - 1), lineCount - 1)
    for (line in first..last) {
        val from = max(start, getLineStart(line))
        val to = min(end, getLineEnd(line, visibleEnd = true))
        if (to > from) block(line, from, to)
    }
}

/** Builds the text once: spans, links, and the room for the chips. */
internal fun buildReplyText(
    inlines: List<MarkdownInline>,
    style: TextStyle,
    colors: ReplyTextColors,
    density: Density,
    glyphs: ReplyEdgeCharacters,
    onLinkClick: (String, String?) -> Unit,
    wordRoom: Dp = REPLY_WORD_ROOM,
    keepWhole: Dp = KEEP_WHOLE,
): ReplyTextContent {
    val builder = ReplyTextBuilder(style, colors, onLinkClick, wordRoom, keepWhole)
    builder.append(inlines, ReplyTextBuilder.Context())
    return builder.build(density, glyphs)
}

private class ReplyTextBuilder(
    private val style: TextStyle,
    private val colors: ReplyTextColors,
    private val onLinkClick: (String, String?) -> Unit,
    private val wordRoom: Dp,
    private val keepWhole: Dp,
) {
    data class Context(
        val weight: FontWeight? = null,
        val italic: Boolean = false,
        val struck: Boolean = false,
        val inLink: Boolean = false,
    )

    private var pieceCount = 0

    private class Code(val start: Int, val end: Int, val span: SpanStyle)

    private val out = AnnotatedString.Builder()
    private val plain = StringBuilder()
    private val codes = ArrayList<Code>()
    private val links = ArrayList<AnnotatedString.Range<Unit>>()
    private val marked = ArrayList<AnnotatedString.Range<Unit>>()
    private val baseSize = if (style.fontSize.isSpecified) style.fontSize else 16.sp

    private fun add(text: String) {
        out.append(text)
        plain.append(text)
    }

    private inline fun styled(span: SpanStyle, block: () -> Unit) {
        val index = out.pushStyle(span)
        block()
        out.pop(index)
    }

    fun append(nodes: List<MarkdownInline>, context: Context) {
        for (node in nodes) append(node, context)
    }

    private fun append(node: MarkdownInline, context: Context) {
        when (node) {
            is MarkdownInline.Text -> add(node.value)
            MarkdownInline.SoftBreak -> add("\n")
            is MarkdownInline.Code -> code(node.value, context)
            is MarkdownInline.KeyboardKey -> code(node.value, context)
            is MarkdownInline.Strong -> styled(
                SpanStyle(
                    fontWeight = FontWeight.SemiBold,
                    color = if (context.inLink || context.struck) Color.Unspecified else colors.strong,
                ),
            ) { append(node.children, context.copy(weight = FontWeight.SemiBold)) }

            is MarkdownInline.Emphasis -> styled(SpanStyle(fontStyle = FontStyle.Italic)) {
                append(node.children, context.copy(italic = true))
            }

            is MarkdownInline.Strikethrough -> styled(
                SpanStyle(textDecoration = TextDecoration.LineThrough, color = colors.muted),
            ) { append(node.children, context.copy(struck = true)) }

            is MarkdownInline.Underline -> styled(SpanStyle(textDecoration = TextDecoration.Underline)) {
                append(node.children, context)
            }

            is MarkdownInline.Highlight -> {
                val start = plain.length
                append(node.children, context)
                if (plain.length > start) marked.add(AnnotatedString.Range(Unit, start, plain.length))
            }

            is MarkdownInline.Superscript -> raised(node.value, RAISED, Color.Unspecified)
            is MarkdownInline.SubscriptText -> raised(node.value, LOWERED, Color.Unspecified)
            is MarkdownInline.FootnoteRef -> raised(node.label, RAISED, colors.link)

            is MarkdownInline.Link -> {
                val label = node.plainText
                if (context.inLink || node.destination.isBlank()) {
                    append(node.label, context)
                } else {
                    opens(node.destination, label.ifBlank { node.destination }) {
                        if (label.isBlank()) add(node.destination) else append(node.label, context.copy(inLink = true))
                    }
                }
            }

            // A picture in the middle of a sentence is its name; it opens like a file.
            is MarkdownInline.InlineImage -> {
                val name = node.alt.ifBlank { node.src.substringBefore('?').substringAfterLast('/').ifBlank { node.src } }
                if (context.inLink || node.src.isBlank()) add(name) else opens(node.src, name) { add(name) }
            }

            is MarkdownInline.InlineMath -> styled(
                SpanStyle(fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, color = if (context.struck) Color.Unspecified else colors.strong),
            ) { out.append(replyMath(node.latex).also { plain.append(it.text) }) }

            is MarkdownInline.ChatMention -> {
                val start = plain.length
                styled(SpanStyle(color = colors.link)) { add(node.plainText) }
                if (!context.inLink) links.add(AnnotatedString.Range(Unit, start, plain.length))
            }
        }
    }

    private fun raised(text: String, shift: BaselineShift, color: Color) =
        styled(SpanStyle(baselineShift = shift, fontSize = baseSize * RAISED_SCALE, color = color)) { add(text) }

    private inline fun opens(destination: String, label: String, block: () -> Unit) {
        val start = plain.length
        val index = out.pushLink(
            LinkAnnotation.Clickable(
                tag = destination,
                styles = TextLinkStyles(style = SpanStyle(color = colors.link)),
                linkInteractionListener = { onLinkClick(destination, label) },
            ),
        )
        block()
        out.pop(index)
        if (plain.length > start) links.add(AnnotatedString.Range(Unit, start, plain.length))
    }

    private fun code(value: String, context: Context) {
        if (value.isEmpty()) return
        // What opens keeps the text's own face.
        if (context.inLink) {
            add(value)
            return
        }
        val span = SpanStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = baseSize * CODE_SCALE,
            fontWeight = context.weight ?: FontWeight.Normal,
            fontStyle = if (context.italic) FontStyle.Italic else FontStyle.Normal,
            color = if (context.struck) colors.muted else colors.strong,
            textDecoration = if (context.struck) TextDecoration.LineThrough else null,
        )
        val start = plain.length
        styled(span) { add(value) }
        codes.add(Code(start, plain.length, span))
    }

    fun build(density: Density, glyphs: ReplyEdgeCharacters): ReplyTextContent {
        if (codes.isEmpty()) return ReplyTextContent(out.toAnnotatedString(), emptyMap(), emptyList(), links, marked)
        val content = LinkedHashMap<String, InlineTextContent>()
        val chips = codes.map { code -> chip(code, density, glyphs, content) }
        return ReplyTextContent(out.toAnnotatedString(), content, chips, links, marked)
    }

    private fun chip(code: Code, density: Density, glyphs: ReplyEdgeCharacters, content: MutableMap<String, InlineTextContent>): ReplyChip {
        val pad = with(density) { CHIP_PADDING_X.toPx() }
        val air = with(density) { CHIP_AIR.toPx() }
        val before = plain.getOrNull(code.start - 1)
        val after = plain.getOrNull(code.end)

        // All of it in the chip's own placeholder. Letter spacing on the character before would sit half on its other side
        // and push it away from its neighbour, which shows between Chinese characters.
        val airBefore = if (before != null && needsAir(before)) air else 0f

        val airAfter = if (after != null && needsAir(after)) air else 0f

        val em = with(density) { code.span.fontSize.toPx() }
        val keepWhole = with(density) { minOf(wordRoom, keepWhole).toPx() } / em
        val room = with(density) { wordRoom.toPx() } / em
        val firstPlaceholder = pieceCount
        val pieces = ArrayList<ReplyChipPiece>()
        var start = code.start
        while (start < code.end) {
            val end = pieceEnd(start, code.end, keepWhole, room)
            var next = end
            while (next < code.end && plain[next].isGap()) next += 1
            // Spaces at the end of the code belong to its last word, or the chip would end before them.
            val isLast = next == code.end
            val word = glyphs.layout(plain.substring(start, if (isLast) code.end else end), code.span)
            val isCut = !isLast && next == end
            val inset = pad + if (start == code.start) airBefore else 0f
            val behind = when {
                isLast -> pad + airAfter
                isCut -> -pad
                else -> 0f
            }
            placeholder(start, if (isLast) code.end else end, word.size.width + inset + behind, code.span, density, content)
            pieces.add(ReplyChipPiece(start, word, inset, isCut))
            if (!isLast && !isCut) {
                out.addStyle(SpanStyle(letterSpacing = with(density) { (-pad).toSp() }), next - 1, next)
            }
            start = next
        }
        return ReplyChip(
            fontSizePx = em,
            color = code.span.color,
            pieces = pieces,
            firstPlaceholder = firstPlaceholder,
            airBefore = airBefore,
        )
    }

    /**
     * Where the piece of a chip that starts at [start] ends. A line can break at a placeholder's edges, so a piece is a whole
     * word: `limits` never becomes `l` and `imits`. Only a long path is cut, after a slash or a hyphen.
     */
    private fun pieceEnd(start: Int, end: Int, keepWhole: Float, room: Float): Int {
        var width = 0f
        var cut = -1
        var at = start
        while (at < end && (!plain[at].isGap() || at == start)) {
            width += emWidth(plain[at])
            if (width > keepWhole && cut > 0) return cut
            if (width > room && at > start) return if (plain[at].isLowSurrogate()) at - 1 else at
            at += 1
            if (at < end && at - start > 2 && isBreakBetween(plain[at - 1], plain[at])) cut = at
        }
        return at
    }

    private fun Char.isGap(): Boolean = this == ' ' || this == '\t' || this == '\n'

    private fun isBreakBetween(before: Char, after: Char): Boolean =
        (before in "/-|?&" && after !in "/-|?&.,") || (before.code >= 0x2E80 && !before.isHighSurrogate())

    /** A full-width character is an em, any other in a monospaced face 0.6. */
    private fun emWidth(char: Char): Float = if (char.code >= 0x2E80) 1f else 0.6f

    private fun placeholder(
        start: Int,
        end: Int,
        widthPx: Float,
        span: SpanStyle,
        density: Density,
        content: MutableMap<String, InlineTextContent>,
    ) {
        val id = "reply-chip-${widthPx.toRawBits()}-${span.fontSize.value}"
        content.getOrPut(id) {
            InlineTextContent(
                Placeholder(
                    // Not `toSp`: that follows the curve large text grows by, and a placeholder is scaled by the factor alone.
                    width = (widthPx / (density.density * density.fontScale)).sp,
                    height = span.fontSize,
                    placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
                ),
            ) {}
        }
        out.addStringAnnotation(INLINE_CONTENT_TAG, id, start, end)
        pieceCount += 1
    }

    /** Air goes between a chip and a letter, a digit or a Chinese character. None next to punctuation. */
    private fun needsAir(neighbour: Char): Boolean = neighbour.isLetterOrDigit() || neighbour.isSurrogate()
}

/** The widest line of [content] in px when nothing makes it wrap. */
internal fun measureReplyTextWidthPx(measurer: TextMeasurer, content: ReplyTextContent, style: TextStyle): Float {
    if (content.text.isEmpty()) return 0f
    val result = measurer.measure(
        text = content.text,
        style = style,
        placeholders = content.placeholders,
        softWrap = false,
        constraints = Constraints(),
    )
    return result.size.width.toFloat()
}
