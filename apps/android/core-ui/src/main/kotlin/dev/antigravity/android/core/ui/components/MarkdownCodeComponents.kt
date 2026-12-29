package dev.antigravity.android.core.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.icons.ReplyGlyphs
import dev.antigravity.android.core.ui.theme.AntigravityExtendedColors
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import kotlinx.coroutines.delay

private const val COPIED_SHOWN_MS = 1_500L

/**
 * One surface: its name and Copy, then the code. Long lines scroll; wrapping them is in the menu of holding it.
 * A `diff` tints its lines and is named after its file.
 */
@Composable
fun PocketIonMarkdownCodeBlockCard(
    language: String?,
    code: String,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val clipboard = LocalClipboardManager.current
    val normalized = language?.trim()?.takeIf { it.isNotEmpty() }?.lowercase() ?: "code"
    val source = remember(code) { code.trimEnd('\n') }
    val diff = if (normalized == "diff" || normalized == "patch") {
        remember(source, colors) { ReplyDiffCache.diff(source, colors) }
    } else {
        null
    }

    var wrapsLines by remember { mutableStateOf(false) }
    var isCopied by remember { mutableStateOf(false) }
    LaunchedEffect(isCopied) {
        if (isCopied) {
            delay(COPIED_SHOWN_MS)
            isCopied = false
        }
    }
    val copy = {
        clipboard.setText(AnnotatedString(source))
        isCopied = true
    }
    val holdActions = listOf(
        ReplyHoldAction(tr("Copy code", "复制代码"), tag = "markdown-code-copy-action", onAction = copy),
        ReplyHoldAction(
            label = if (wrapsLines) tr("Don’t wrap lines", "不换行") else tr("Wrap lines", "自动换行"),
            tag = "markdown-code-wrap-action",
        ) { wrapsLines = !wrapsLines },
    )

    // Holding the code copies all of it, so its words are not selected one by one.
    DisableSelection {
        ReplySurface(modifier = modifier.testTag("markdown-code-card")) {
            ReplyHoldMenu(actions = holdActions, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    CodeHeader(name = diff?.fileName ?: normalized, isCopied = isCopied, onCopy = copy)
                    if (diff != null) {
                        DiffLines(diff, wrapsLines)
                    } else {
                        CodeLines(source, normalized, wrapsLines)
                    }
                }
            }
        }
    }
}

@Composable
private fun CodeHeader(name: String, isCopied: Boolean, onCopy: () -> Unit) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = ReplyContentMetrics.CodeHeader)
            .padding(start = ReplyContentMetrics.SurfacePadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = name,
            style = style.reply.note,
            color = colors.inkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .testTag("markdown-code-copy")
                .width(ReplyContentMetrics.TouchTarget)
                .height(ReplyContentMetrics.CodeHeader)
                .clickable(role = Role.Button, onClick = onCopy),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isCopied) ReplyGlyphs.Check else ReplyGlyphs.Copy,
                contentDescription = if (isCopied) tr("Copied", "已复制") else tr("Copy code", "复制代码"),
                tint = colors.inkMuted,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun CodeLines(source: String, language: String, wrapsLines: Boolean) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val highlighted = remember(source, language, colors) {
        AndroidHighlightedCodeCache.getOrCompute(code = source, language = language, isDark = colors.isDark) {
            highlightCode(source, language, colors)
        }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (wrapsLines) Modifier else Modifier.horizontalScroll(rememberScrollState()))
            .padding(horizontal = ReplyContentMetrics.SurfacePadding)
            .padding(bottom = style.spacing.s16),
    ) {
        Text(text = highlighted, style = style.reply.code, color = colors.inkBody, softWrap = wrapsLines)
    }
}

/** Where each part of a change ends, for the tint behind it. Written and read within one layout and draw. */
private class PartHeights {
    var px: IntArray = IntArray(0)
}

@Composable
private fun DiffLines(diff: ReplyDiff, wrapsLines: Boolean) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val heights = remember { PartHeights() }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = style.spacing.s16)
            // The tint runs from edge to edge of the surface and stays there while a long line scrolls over it.
            .drawBehind {
                var y = 0f
                diff.parts.forEachIndexed { index, part ->
                    val height = heights.px.getOrElse(index) { 0 }.toFloat()
                    val tint = when (part.kind) {
                        ReplyDiff.Kind.ADDED -> colors.surfaceLineAdded
                        ReplyDiff.Kind.REMOVED -> colors.surfaceLineRemoved
                        ReplyDiff.Kind.SAME -> null
                    }
                    if (tint != null) drawRect(tint, Offset(0f, y), Size(size.width, height))
                    y += height
                }
            }
            .then(if (wrapsLines) Modifier else Modifier.horizontalScroll(rememberScrollState()))
            .padding(horizontal = ReplyContentMetrics.SurfacePadding),
    ) {
        Layout(
            content = {
                for (part in diff.parts) {
                    Text(text = part.text, style = style.reply.code, color = colors.inkBody, softWrap = wrapsLines)
                }
            },
        ) { measurables, constraints ->
            val parts = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
            heights.px = IntArray(parts.size) { parts[it].height }
            layout(parts.maxOfOrNull { it.width } ?: 0, parts.sumOf { it.height }) {
                var y = 0
                for (part in parts) {
                    part.place(0, y)
                    y += part.height
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// A change
// ---------------------------------------------------------------------------------------------------------------------

/** A `diff` block: the file it names, and its lines, neighbours of one kind together. */
internal class ReplyDiff(val fileName: String?, val parts: List<Part>) {
    enum class Kind { ADDED, REMOVED, SAME }

    class Part(val kind: Kind, val text: AnnotatedString)

    companion object {
        private val HEADER_PREFIXES = listOf(
            "diff --git ", "index ", "--- ", "+++ ", "new file mode", "deleted file mode", "similarity index",
            "rename from ", "rename to ", "old mode", "new mode",
        )

        /** Goes over the lines once. */
        fun parse(source: String, colors: AntigravityExtendedColors): ReplyDiff {
            val lines = source.split('\n')
            // The first file's own lines at the top say its name; the head of the surface says it instead.
            var name: String? = null
            var at = 0
            while (at < lines.size && HEADER_PREFIXES.any { lines[at].startsWith(it) }) {
                val line = lines[at]
                if (line.startsWith("+++ ") || (name == null && line.startsWith("--- "))) {
                    val path = line.drop(4).substringBefore('\t').trim()
                    if (path != "/dev/null") name = path.substringAfterLast('/').ifEmpty { null } ?: name
                }
                at += 1
            }

            val added = SpanStyle(color = colors.slotEmeraldText)
            val removed = SpanStyle(color = colors.slotCoralText)
            val muted = SpanStyle(color = colors.inkMuted)
            val parts = ArrayList<Part>()
            while (at < lines.size) {
                val kind = kindOf(lines[at])
                val text = buildAnnotatedString {
                    var isFirst = true
                    while (at < lines.size && kindOf(lines[at]) == kind) {
                        val line = lines[at]
                        if (!isFirst) append('\n')
                        isFirst = false
                        when (kind) {
                            Kind.ADDED -> {
                                val index = pushStyle(added)
                                append('+')
                                pop(index)
                                append(line, 1, line.length)
                            }
                            Kind.REMOVED -> {
                                val index = pushStyle(removed)
                                append('−')
                                pop(index)
                                append(line, 1, line.length)
                            }
                            Kind.SAME -> if (line.startsWith("@@")) {
                                val index = pushStyle(muted)
                                append(line)
                                pop(index)
                            } else {
                                append(line)
                            }
                        }
                        at += 1
                    }
                }
                parts.add(Part(kind, text))
            }
            return ReplyDiff(name, parts)
        }

        private fun kindOf(line: String): Kind = when {
            line.startsWith("+") -> Kind.ADDED
            line.startsWith("-") -> Kind.REMOVED
            else -> Kind.SAME
        }
    }
}

/** Bounded, so scrolling back past a change reads it once. */
internal object ReplyDiffCache {
    private const val MAX_ENTRIES = 48

    private data class Key(val source: String, val isDark: Boolean)

    private val cache = object : LinkedHashMap<Key, ReplyDiff>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, ReplyDiff>?): Boolean = size > MAX_ENTRIES
    }

    fun diff(source: String, colors: AntigravityExtendedColors): ReplyDiff {
        if (source.length > 32_768) return ReplyDiff.parse(source, colors)
        val key = Key(source, colors.isDark)
        synchronized(cache) { cache[key] }?.let { return it }
        val made = ReplyDiff.parse(source, colors)
        synchronized(cache) { cache[key] = made }
        return made
    }

    fun clearAll() = synchronized(cache) { cache.clear() }
}

// ---------------------------------------------------------------------------------------------------------------------
// Three colours
// ---------------------------------------------------------------------------------------------------------------------

/** More than this is a dump; it stays in one colour. */
private const val MAX_HIGHLIGHTED_CHARS = 12_000

private val CODE_KEYWORDS = setOf(
    "func", "let", "var", "val", "fun", "struct", "class", "enum", "actor", "protocol", "extension", "object", "sealed", "data",
    "import", "public", "private", "internal", "fileprivate", "static", "final", "override", "suspend", "when",
    "async", "await", "throws", "throw", "try", "catch", "return", "guard", "if", "else",
    "switch", "case", "default", "for", "while", "in", "where", "do", "break", "continue",
    "defer", "init", "self", "Self", "nil", "null", "true", "false", "some", "any", "nonisolated",
    "package", "type", "interface", "go", "chan", "select", "range", "map", "make", "new",
    "const", "function", "export", "from", "as", "typeof", "keyof", "readonly", "void",
    "def", "lambda", "with", "yield", "pass", "None", "True", "False", "and", "or", "not",
    "fn", "mut", "pub", "impl", "trait", "match", "use", "mod", "crate", "ref",
    "SELECT", "FROM", "WHERE", "INSERT", "INTO", "UPDATE", "DELETE", "CREATE", "TABLE",
    "JOIN", "LEFT", "INNER", "ON", "GROUP", "ORDER", "BY", "LIMIT", "AS", "AND", "OR", "NOT",
)

/** Output and logs: nothing in them is a keyword, and `//` in an address isn't a comment. */
private val PLAIN_LANGUAGES = setOf("code", "text", "txt", "plain", "plaintext", "output", "log", "logs", "console", "csv")
private val MARKUP_LANGUAGES = setOf("html", "xml", "svg", "vue", "xhtml")
private val HASH_COMMENT_LANGUAGES = setOf(
    "python", "py", "bash", "sh", "zsh", "shell", "yaml", "yml", "ruby", "rb", "toml", "dockerfile", "docker", "makefile", "ini",
)

/** One pass over the code: what the language says, strings and comments. The rest keeps the body colour. */
internal fun highlightCode(code: String, language: String, colors: AntigravityExtendedColors): AnnotatedString {
    if (code.length > MAX_HIGHLIGHTED_CHARS || language in PLAIN_LANGUAGES) return AnnotatedString(code)
    val spans = ArrayList<AnnotatedString.Range<SpanStyle>>()
    val keyword = SpanStyle(color = colors.slotVioletText)
    val string = SpanStyle(color = colors.slotEmeraldText)
    val comment = SpanStyle(color = colors.inkMuted)
    val hasHashComments = language in HASH_COMMENT_LANGUAGES
    val isMarkup = language in MARKUP_LANGUAGES
    val isSql = language == "sql"
    val hasSlashComments = !hasHashComments && !isMarkup && !isSql && language != "json"
    val length = code.length

    fun lineEnd(from: Int): Int = code.indexOf('\n', from).let { if (it < 0) length else it }

    var i = 0
    var isInTag = false
    while (i < length) {
        val ch = code[i]
        val next = if (i + 1 < length) code[i + 1] else '\u0000'
        val start = i

        if (isMarkup) {
            if (code.startsWith("<!--", i)) {
                val end = code.indexOf("-->", i + 4)
                i = if (end < 0) length else end + 3
                spans.add(AnnotatedString.Range(comment, start, i))
                continue
            }
            if (ch == '<' && (next.isLetter() || next == '/' || next == '!')) {
                i += 2
                while (i < length && (code[i].isLetterOrDigit() || code[i] == '-')) i += 1
                spans.add(AnnotatedString.Range(keyword, start, i))
                isInTag = true
                continue
            }
            if (isInTag && ch == '>') {
                i += 1
                spans.add(AnnotatedString.Range(keyword, start, i))
                isInTag = false
                continue
            }
            if (!isInTag || (ch != '"' && ch != '\'')) {
                i += 1
                continue
            }
        }

        when {
            (hasSlashComments && ch == '/' && next == '/') || (hasHashComments && ch == '#') || (isSql && ch == '-' && next == '-') -> {
                i = lineEnd(i)
                spans.add(AnnotatedString.Range(comment, start, i))
            }

            hasSlashComments && ch == '/' && next == '*' -> {
                val end = code.indexOf("*/", i + 2)
                i = if (end < 0) length else end + 2
                spans.add(AnnotatedString.Range(comment, start, i))
            }

            ch == '"' || ch == '\'' || (ch == '`' && !hasHashComments) -> {
                i += 1
                while (i < length && code[i] != ch && (code[i] != '\n' || ch == '`')) {
                    i += if (code[i] == '\\' && i + 1 < length) 2 else 1
                }
                if (i < length && code[i] == ch) i += 1
                i = i.coerceAtMost(length)
                spans.add(AnnotatedString.Range(string, start, i))
            }

            ch.isLetterOrDigit() || ch == '_' || ch == '@' -> {
                i += 1
                while (i < length && (code[i].isLetterOrDigit() || code[i] == '_')) i += 1
                val word = code.substring(start, i)
                if (word in CODE_KEYWORDS || (isSql && word.uppercase() in CODE_KEYWORDS)) {
                    spans.add(AnnotatedString.Range(keyword, start, i))
                }
            }

            else -> i += 1
        }
    }
    return AnnotatedString(code, spans)
}
