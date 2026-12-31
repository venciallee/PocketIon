package dev.antigravity.android.core.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.icons.ReplyGlyphs
import dev.antigravity.android.core.ui.icons.SolidGlyphs
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.markdown.AntigravityMarkdownParser
import dev.antigravity.shared.markdown.MarkdownAlertKind
import dev.antigravity.shared.markdown.MarkdownBlock
import dev.antigravity.shared.markdown.MarkdownDesktopOnlyLinkKind
import dev.antigravity.shared.markdown.MarkdownEmbedKind
import dev.antigravity.shared.markdown.MarkdownFrontmatterEntry
import dev.antigravity.shared.markdown.MarkdownInline
import dev.antigravity.shared.markdown.MarkdownListMarker
import dev.antigravity.shared.model.EmbedFileCategory
import dev.antigravity.shared.model.ResolvedEmbedResource
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import kotlin.math.ceil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * The agent's reply (`v2-ds-chat-type`, `v2-ds-chat-render`, Android). Words never get a frame: tables, quotes, notes, folds,
 * formulas, footnotes and properties are set in the reply. What opens gets one plain surface, a picture gets nothing.
 *
 * Here: the blocks and the space between them. The words are in `ReplyText`, tables in `MarkdownTableComponents`, code in
 * `MarkdownCodeComponents`, what an agent embeds in `RichMediaPreviewComponents`.
 */

object AndroidMarkdownAstCache {
    private const val MAX_ENTRIES = 256
    private val cache = object : LinkedHashMap<String, List<MarkdownBlock>>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<MarkdownBlock>>?): Boolean =
            size > MAX_ENTRIES
    }

    fun peek(markdown: String): List<MarkdownBlock>? {
        if (markdown.isEmpty()) return emptyList()
        return synchronized(cache) { cache[markdown] }
    }

    fun put(markdown: String, blocks: List<MarkdownBlock>) {
        if (markdown.isEmpty()) return
        synchronized(cache) { cache[markdown] = blocks }
    }

    fun parse(markdown: String): List<MarkdownBlock> {
        if (markdown.isEmpty()) return emptyList()
        peek(markdown)?.let { return it }
        val parsed = AntigravityMarkdownParser.parse(markdown)
        put(markdown, parsed)
        return parsed
    }

    fun clearAll() {
        synchronized(cache) { cache.clear() }
    }
}

/**
 * Bounded cache for the natural column widths of Markdown tables (in dp; keyed on text, density and text size) so scrolling
 * back past Markdown tables in `LazyColumn` avoids synchronous multi-cell `TextMeasurer` passes.
 */
object AndroidMarkdownTableWidthCache {
    private const val MAX_ENTRIES = 128
    private val cache = object : LinkedHashMap<String, List<Float>>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Float>>?): Boolean =
            size > MAX_ENTRIES
    }

    fun getOrCompute(key: String, compute: () -> List<Float>): List<Float> {
        synchronized(cache) {
            cache[key]?.let { return it }
        }
        val computed = compute()
        synchronized(cache) {
            cache[key] = computed
        }
        return computed
    }

    fun peekForTesting(key: String): List<Float>? = synchronized(cache) { cache[key] }

    fun clearAll() {
        synchronized(cache) {
            cache.clear()
        }
        ReplyTableMeasure.clearAll()
        ReplyEdgeCharacters.clearAll()
    }
}

/**
 * Bounded cross-recomposition cache for syntax-highlighted Markdown code blocks so scrolling
 * back past code cards in `LazyColumn` skips repeated regex tokenization on the main thread.
 */
object AndroidHighlightedCodeCache {
    private const val MAX_ENTRIES = 128
    private val cache = object : LinkedHashMap<String, AnnotatedString>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AnnotatedString>?): Boolean =
            size > MAX_ENTRIES
    }

    fun getOrCompute(
        code: String,
        language: String,
        isDark: Boolean,
        compute: () -> AnnotatedString,
    ): AnnotatedString {
        // Skip caching massive multi-megabyte dumps to preserve memory headroom.
        if (code.length > 32_768) return compute()
        val key = "$isDark|$language|${code.length}|${code.hashCode()}"
        synchronized(cache) {
            cache[key]?.let { cached ->
                if (cached.text == code) return cached
            }
        }
        val computed = compute()
        synchronized(cache) {
            cache[key] = computed
        }
        return computed
    }

    fun clearAll() {
        synchronized(cache) {
            cache.clear()
        }
        ReplyDiffCache.clearAll()
    }
}

@Composable
fun PocketIonMarkdownContentView(
    markdown: String,
    modifier: Modifier = Modifier,
    onLinkClick: ((String) -> Unit)? = null,
    isBlockquote: Boolean = false,
) {
    val style = LocalPocketIonStyle.current
    val language = LocalAppLanguage.current
    val uriHandler = LocalUriHandler.current
    val embedResolver = LocalEmbedResourceResolver.current
    val openSwarmBoardHandler = LocalOpenSwarmBoardHandler.current

    val blocks = remember(markdown) { AndroidMarkdownAstCache.parse(markdown) }
    var inspectedArtifactUri by remember { mutableStateOf<String?>(null) }
    var desktopOnlyLinkNotice by remember { mutableStateOf<MarkdownDesktopOnlyLinkKind?>(null) }

    inspectedArtifactUri?.let { uri ->
        RemoteArtifactPreviewDialog(
            uri = uri,
            onDismiss = { inspectedArtifactUri = null },
        )
    }

    desktopOnlyLinkNotice?.let { DesktopOnlyLinkDialog(kind = it, onDismiss = { desktopOnlyLinkNotice = null }) }

    val effectiveLinkClick: (String, String?) -> Unit = remember(onLinkClick, embedResolver, openSwarmBoardHandler, uriHandler) {
        { target, label ->
            val trimmed = target.trim()
            val desktopKind = MarkdownDesktopOnlyLinkKind.detect(trimmed, label)
            if (desktopKind == MarkdownDesktopOnlyLinkKind.SWARM_UI && openSwarmBoardHandler != null) {
                openSwarmBoardHandler()
            } else if (desktopKind != null) {
                desktopOnlyLinkNotice = desktopKind
            } else if (embedResolver != null && ResolvedEmbedResource.isPreviewableArtifactPath(trimmed)) {
                inspectedArtifactUri = trimmed
            } else if (onLinkClick != null) {
                onLinkClick(target)
            } else {
                val lower = trimmed.lowercase()
                if (lower.startsWith("https://") || lower.startsWith("http://") || lower.startsWith("mailto:")) {
                    runCatching { uriHandler.openUri(trimmed) }
                }
            }
        }
    }

    val colors = style.colors
    PocketIonMarkdownBlockList(
        blocks = blocks,
        modifier = modifier,
        onLinkClick = effectiveLinkClick,
        ink = if (isBlockquote) ReplyInk(text = colors.inkSecondary, strong = colors.inkReading) else replyInk(),
    )
}

private const val ASYNC_MARKDOWN_PARSE_CHAR_THRESHOLD = 32_768

/**
 * Virtualized full-document Markdown reader backed by [LazyColumn] so opening and scrolling long
 * Markdown files (with Mermaid diagrams, wide tables, code blocks, and dense inline code chips)
 * composes only visible blocks on Frame 0, parses large cold documents off the main thread, and
 * shares scroll-activity state with inline WebViews to defer cold loads mid-fling.
 */
@Composable
fun PocketIonMarkdownDocumentLazyList(
    markdown: String,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(LocalPocketIonStyle.current.spacing.s16),
    onLinkClick: ((String) -> Unit)? = null,
    isBlockquote: Boolean = false,
    header: (LazyListScope.() -> Unit)? = null,
    footer: (LazyListScope.() -> Unit)? = null,
) {
    val style = LocalPocketIonStyle.current
    val language = LocalAppLanguage.current
    val uriHandler = LocalUriHandler.current
    val embedResolver = LocalEmbedResourceResolver.current
    val openSwarmBoardHandler = LocalOpenSwarmBoardHandler.current

    val initialPlaces = remember(markdown) {
        val cached = AndroidMarkdownAstCache.peek(markdown)
        when {
            cached != null -> AndroidMarkdownReplyPlanCache.places(markdown, cached)
            markdown.length <= ASYNC_MARKDOWN_PARSE_CHAR_THRESHOLD ->
                AndroidMarkdownReplyPlanCache.places(markdown)
            else -> null
        }
    }
    var places by remember(markdown) { mutableStateOf(initialPlaces) }

    LaunchedEffect(markdown) {
        if (places != null) return@LaunchedEffect
        val parsed = withContext(Dispatchers.Default) {
            val blocks = AntigravityMarkdownParser.parse(markdown)
            blocks to replyPlaces(blocks)
        }
        AndroidMarkdownAstCache.put(markdown, parsed.first)
        AndroidMarkdownReplyPlanCache.put(markdown, parsed.second)
        places = parsed.second
    }

    var inspectedArtifactUri by remember { mutableStateOf<String?>(null) }
    var desktopOnlyLinkNotice by remember { mutableStateOf<MarkdownDesktopOnlyLinkKind?>(null) }

    inspectedArtifactUri?.let { uri ->
        RemoteArtifactPreviewDialog(
            uri = uri,
            onDismiss = { inspectedArtifactUri = null },
        )
    }

    desktopOnlyLinkNotice?.let { kind ->
        PocketIonModalDialog(
            title = kind.alertTitle(language),
            onDismiss = { desktopOnlyLinkNotice = null },
            icon = SolidGlyphs.Laptop,
            iconSlot = PocketIonAccentSlot.ION_BLUE,
            dialogTestTag = "dialog-desktop-only-link",
            actions = {
                PocketIonPrimaryButton(
                    text = tr("OK", "知道了"),
                    onClick = { desktopOnlyLinkNotice = null },
                    size = PocketIonButtonSize.SMALL_40,
                    modifier = Modifier.testTag("btn-desktop-only-link-ok"),
                )
            },
        ) {
            Text(
                text = kind.alertMessage(language),
                style = style.typography.bodyMedium,
                color = style.colors.inkSecondary,
            )
        }
    }

    val effectiveLinkClick: (String, String?) -> Unit = remember(onLinkClick, embedResolver, openSwarmBoardHandler, uriHandler) {
        { target, label ->
            val trimmed = target.trim()
            val desktopKind = MarkdownDesktopOnlyLinkKind.detect(trimmed, label)
            if (desktopKind == MarkdownDesktopOnlyLinkKind.SWARM_UI && openSwarmBoardHandler != null) {
                openSwarmBoardHandler()
            } else if (desktopKind != null) {
                desktopOnlyLinkNotice = desktopKind
            } else if (embedResolver != null && ResolvedEmbedResource.isPreviewableArtifactPath(trimmed)) {
                inspectedArtifactUri = trimmed
            } else if (onLinkClick != null) {
                onLinkClick(target)
            } else {
                val lower = trimmed.lowercase()
                if (lower.startsWith("https://") || lower.startsWith("http://") || lower.startsWith("mailto:")) {
                    runCatching { uriHandler.openUri(trimmed) }
                }
            }
        }
    }

    val activePlaces = places
    if (activePlaces == null) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            PocketIonBrandRingSpinner(
                size = UeSpec.Ring.ALONE.dp,
                label = UeWords.loading(tr("the document", "文档"), language),
            )
        }
        return
    }

    val listState = rememberLazyListState()
    val context = LocalContext.current
    val hasMermaidBlock = remember(activePlaces) {
        activePlaces.any { place ->
            place.block is MarkdownBlock.Mermaid ||
                (place.block is MarkdownBlock.CodeBlock && place.block.isMermaidDiagram)
        }
    }
    LaunchedEffect(hasMermaidBlock) {
        if (!hasMermaidBlock) return@LaunchedEffect
        kotlinx.coroutines.delay(300L)
        prewarmMermaidRuntimeAssets(context)
    }
    val colors = style.colors
    val type = style.reply
    val ink = if (isBlockquote) ReplyInk(text = colors.inkSecondary, strong = colors.inkReading) else replyInk()

    CompositionLocalProvider(
        LocalMarkdownScrollingActive provides { listState.isScrollInProgress },
    ) {
        LazyColumn(
            state = listState,
            contentPadding = contentPadding,
            modifier = modifier.fillMaxSize(),
        ) {
            header?.invoke(this)
            itemsIndexed(
                items = activePlaces,
                key = { index, place -> "${place.block.id}#$index" },
                contentType = { _, place -> place.contentTypeKey },
            ) { _, place ->
                val above = when (place.above) {
                    MarkdownReplyGap.NONE -> 0.dp
                    MarkdownReplyGap.BLOCK -> type.blockGap
                    MarkdownReplyGap.ITEM -> type.itemGap
                    MarkdownReplyGap.ABOVE_HEADING -> type.aboveHeading
                    MarkdownReplyGap.BELOW_HEADING -> type.belowHeading
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (above > 0.dp) Spacer(modifier = Modifier.height(above))
                    val files = place.files
                    if (files != null) {
                        MarkdownEmbedFileRows(files = files)
                    } else {
                        PocketIonMarkdownBlockItem(place = place, onLinkClick = effectiveLinkClick, ink = ink)
                    }
                }
            }
            footer?.invoke(this)
        }
    }
}

/** What the words of a list of blocks are drawn in. Bold, code and keys are in [strong]. */
@Immutable
private data class ReplyInk(val text: Color, val strong: Color)

enum class MarkdownReplyGap { NONE, BLOCK, ITEM, ABOVE_HEADING, BELOW_HEADING }

/** What is drawn for one place in a reply: one block, or several files that share one surface. */
@Immutable
data class MarkdownReplyPlace(
    val block: MarkdownBlock,
    val above: MarkdownReplyGap,
    val files: List<MarkdownBlock.AgentEmbed>? = null,
    /** Digits of the longest number in this item's list, so the text of 9 and 10 starts at one edge. */
    val digits: Int = 0,
    /** The heading a table stands under: its title when it fills the screen. */
    val title: String? = null,
) {
    val contentTypeKey: String
        get() = when {
            files != null -> "md_files"
            block is MarkdownBlock.Mermaid -> "md_mermaid"
            block is MarkdownBlock.CodeBlock && block.isMermaidDiagram -> "md_mermaid"
            block is MarkdownBlock.Table -> "md_table"
            block is MarkdownBlock.AgentEmbed -> "md_embed"
            block is MarkdownBlock.CodeBlock -> "md_code"
            else -> "md_prose"
        }
}

/**
 * Bounded synchronized LRU cache for precomputed [MarkdownReplyPlace] render plans so scrolling
 * through chat timelines and Markdown documents never re-runs `replyPlaces(...)` on unchanged prose.
 */
object AndroidMarkdownReplyPlanCache {
    private const val MAX_ENTRIES = 192
    private data class Entry(val source: String, val places: List<MarkdownReplyPlace>)

    private val cache = object : LinkedHashMap<String, Entry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean =
            size > MAX_ENTRIES
    }

    fun places(markdown: String, preParsedBlocks: List<MarkdownBlock>? = null): List<MarkdownReplyPlace> {
        if (markdown.isEmpty()) return emptyList()
        val key = "${markdown.length}|${markdown.hashCode()}"
        synchronized(cache) {
            val hit = cache[key]
            if (hit != null && hit.source == markdown) {
                return hit.places
            }
        }
        val blocks = preParsedBlocks ?: AndroidMarkdownAstCache.parse(markdown)
        val built = replyPlaces(blocks)
        put(markdown, built)
        return built
    }

    fun put(markdown: String, places: List<MarkdownReplyPlace>) {
        if (markdown.isEmpty()) return
        val key = "${markdown.length}|${markdown.hashCode()}"
        synchronized(cache) {
            cache[key] = Entry(markdown, places)
        }
    }

    fun clearAll() {
        synchronized(cache) {
            cache.clear()
        }
    }
}

/** Renders a single virtualized [MarkdownReplyPlace] inside an enclosing chat [LazyColumn]. */
@Composable
fun PocketIonMarkdownReplyPlaceView(
    place: MarkdownReplyPlace,
    modifier: Modifier = Modifier,
    onLinkClick: ((String) -> Unit)? = null,
) {
    val style = LocalPocketIonStyle.current
    val type = style.reply
    val uriHandler = LocalUriHandler.current
    val embedResolver = LocalEmbedResourceResolver.current
    val openSwarmBoardHandler = LocalOpenSwarmBoardHandler.current

    var inspectedArtifactUri by remember { mutableStateOf<String?>(null) }
    var desktopOnlyLinkNotice by remember { mutableStateOf<MarkdownDesktopOnlyLinkKind?>(null) }

    inspectedArtifactUri?.let { uri ->
        RemoteArtifactPreviewDialog(
            uri = uri,
            onDismiss = { inspectedArtifactUri = null },
        )
    }

    desktopOnlyLinkNotice?.let { DesktopOnlyLinkDialog(kind = it, onDismiss = { desktopOnlyLinkNotice = null }) }

    val effectiveLinkClick: (String, String?) -> Unit = remember(onLinkClick, embedResolver, openSwarmBoardHandler, uriHandler) {
        { target, label ->
            val trimmed = target.trim()
            val desktopKind = MarkdownDesktopOnlyLinkKind.detect(trimmed, label)
            if (desktopKind == MarkdownDesktopOnlyLinkKind.SWARM_UI && openSwarmBoardHandler != null) {
                openSwarmBoardHandler()
            } else if (desktopKind != null) {
                desktopOnlyLinkNotice = desktopKind
            } else if (embedResolver != null && ResolvedEmbedResource.isPreviewableArtifactPath(trimmed)) {
                inspectedArtifactUri = trimmed
            } else if (onLinkClick != null) {
                onLinkClick(target)
            } else {
                val lower = trimmed.lowercase()
                if (lower.startsWith("https://") || lower.startsWith("http://") || lower.startsWith("mailto:")) {
                    runCatching { uriHandler.openUri(trimmed) }
                }
            }
        }
    }

    val above = when (place.above) {
        MarkdownReplyGap.NONE -> 0.dp
        MarkdownReplyGap.BLOCK -> type.blockGap
        MarkdownReplyGap.ITEM -> type.itemGap
        MarkdownReplyGap.ABOVE_HEADING -> type.aboveHeading
        MarkdownReplyGap.BELOW_HEADING -> type.belowHeading
    }
    Column(modifier = modifier.fillMaxWidth()) {
        if (above > 0.dp) Spacer(modifier = Modifier.height(above))
        val files = place.files
        if (files != null) {
            MarkdownEmbedFileRows(files = files)
        } else {
            PocketIonMarkdownBlockItem(place = place, onLinkClick = effectiveLinkClick, ink = replyInk())
        }
    }
}

/** Goes over the blocks once: the space above each, and which files stand together. */
private fun replyPlaces(blocks: List<MarkdownBlock>): List<MarkdownReplyPlace> {
    val places = ArrayList<MarkdownReplyPlace>(blocks.size)
    var above: MarkdownBlock? = null
    var heading: String? = null
    var index = 0
    while (index < blocks.size) {
        val block = blocks[index]
        val next = blocks.getOrNull(index + 1)
        // A heading makes its own break, so a rule right before one isn't drawn.
        if (block is MarkdownBlock.ThematicBreak && (next is MarkdownBlock.Heading || next is MarkdownBlock.ThematicBreak)) {
            index += 1
            continue
        }
        val gap = when {
            above == null -> MarkdownReplyGap.NONE
            above is MarkdownBlock.ListItem && block is MarkdownBlock.ListItem ->
                if (startsAnotherList(above, block)) MarkdownReplyGap.BLOCK else MarkdownReplyGap.ITEM
            above is MarkdownBlock.Heading -> MarkdownReplyGap.BELOW_HEADING
            block is MarkdownBlock.Heading -> MarkdownReplyGap.ABOVE_HEADING
            else -> MarkdownReplyGap.BLOCK
        }
        if (isFileRow(block)) {
            val files = ArrayList<MarkdownBlock.AgentEmbed>()
            while (index < blocks.size && isFileRow(blocks[index])) {
                files.add(blocks[index] as MarkdownBlock.AgentEmbed)
                index += 1
            }
            places.add(MarkdownReplyPlace(block, gap, files = files))
            above = files.last()
            continue
        }
        if (block is MarkdownBlock.Heading) heading = block.inlines.joinToString("") { it.plainText }
        places.add(
            MarkdownReplyPlace(
                block = block,
                above = gap,
                digits = if (block is MarkdownBlock.ListItem) orderedDigits(blocks, index) else 0,
                title = if (block is MarkdownBlock.Table) heading else null,
            ),
        )
        above = block
        index += 1
    }
    return places
}

/** Bullets right after numbers are a list of their own. */
private fun startsAnotherList(above: MarkdownBlock.ListItem, item: MarkdownBlock.ListItem): Boolean =
    item.indentLevel == 0 && above.indentLevel == 0 && above.marker::class != item.marker::class

private fun isFileRow(block: MarkdownBlock): Boolean =
    block is MarkdownBlock.AgentEmbed && !block.isStreamingIncomplete && isEmbedFileRow(block.src, block.title, block.kind)

/** It looks at most 99 items away: past that the number itself has three digits. */
private fun orderedDigits(blocks: List<MarkdownBlock>, index: Int): Int {
    val item = blocks[index] as MarkdownBlock.ListItem
    val number = (item.marker as? MarkdownListMarker.Ordered)?.number ?: return 0
    var longest = number
    var next = index + 1
    while (next < blocks.size && next - index < 100 && longest < 100) {
        val other = blocks[next] as? MarkdownBlock.ListItem ?: break
        if (other.indentLevel < item.indentLevel) break
        if (other.indentLevel == item.indentLevel) {
            val otherNumber = (other.marker as? MarkdownListMarker.Ordered)?.number ?: break
            if (otherNumber <= longest) break
            longest = otherNumber
        }
        next += 1
    }
    return longest.toString().length
}

@Composable
private fun PocketIonMarkdownBlockList(
    blocks: List<MarkdownBlock>,
    modifier: Modifier = Modifier,
    onLinkClick: (String, String?) -> Unit,
    ink: ReplyInk = replyInk(),
) {
    val type = LocalPocketIonStyle.current.reply
    val places = remember(blocks) { replyPlaces(blocks) }
    Column(modifier = modifier.fillMaxWidth()) {
        for (place in places) {
            val above = when (place.above) {
                MarkdownReplyGap.NONE -> 0.dp
                MarkdownReplyGap.BLOCK -> type.blockGap
                MarkdownReplyGap.ITEM -> type.itemGap
                MarkdownReplyGap.ABOVE_HEADING -> type.aboveHeading
                MarkdownReplyGap.BELOW_HEADING -> type.belowHeading
            }
            if (above > 0.dp) Spacer(modifier = Modifier.height(above))
            val files = place.files
            if (files != null) {
                MarkdownEmbedFileRows(files = files)
            } else {
                PocketIonMarkdownBlockItem(place = place, onLinkClick = onLinkClick, ink = ink)
            }
        }
    }
}

@Composable
private fun replyInk(): ReplyInk {
    val colors = LocalPocketIonStyle.current.colors
    return ReplyInk(text = colors.inkBody, strong = colors.inkReading)
}

@Composable
private fun PocketIonMarkdownBlockItem(
    place: MarkdownReplyPlace,
    onLinkClick: (String, String?) -> Unit,
    ink: ReplyInk,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val type = style.reply

    when (val block = place.block) {
        is MarkdownBlock.Frontmatter -> MarkdownProperties(block.entries)

        is MarkdownBlock.Heading -> ReplyText(
            inlines = block.inlines,
            style = type.heading(block.level),
            color = ink.strong,
            strong = ink.strong,
            onLinkClick = onLinkClick,
            modifier = Modifier.semantics { heading() },
        )

        is MarkdownBlock.Paragraph -> ReplyText(
            inlines = block.inlines,
            style = type.body,
            color = ink.text,
            strong = ink.strong,
            onLinkClick = onLinkClick,
        )

        is MarkdownBlock.CodeBlock -> if (block.isMermaidDiagram) {
            MermaidDiagramCard(source = block.code)
        } else {
            PocketIonMarkdownCodeBlockCard(language = block.language, code = block.code)
        }

        is MarkdownBlock.ListItem -> MarkdownListItem(block, place.digits, onLinkClick, ink)

        is MarkdownBlock.Blockquote -> PocketIonMarkdownCalloutCard(
            alert = block.alert,
            blocks = block.blocks,
            onLinkClick = onLinkClick,
        )

        is MarkdownBlock.Table -> PocketIonMarkdownTableCard(
            table = block,
            onLinkClick = onLinkClick,
            title = place.title,
        )

        is MarkdownBlock.ThematicBreak -> Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = LocalPocketIonStyle.current.spacing.s8)
                .height(1.dp)
                .background(colors.cardBorder),
        )

        is MarkdownBlock.MathBlock -> PocketIonMarkdownMathCard(latex = block.latex)

        is MarkdownBlock.AgentEmbed -> {
            val title = AntigravityMarkdownParser.humanReadableEmbedTitle(block.src, block.title)
            if (block.kind == MarkdownEmbedKind.IMAGE && !block.isStreamingIncomplete) {
                MarkdownInlineImageCard(
                    id = "embed-${block.id}",
                    src = block.src,
                    caption = title,
                    onFallbackClick = { onLinkClick(block.src, title) },
                )
            } else {
                MarkdownAgentEmbedCard(
                    src = block.src,
                    explicitTitle = block.title,
                    kind = block.kind,
                    isStreamingIncomplete = block.isStreamingIncomplete,
                )
            }
        }

        is MarkdownBlock.PluginCard -> PocketIonMarkdownPluginCard(catalogId = block.catalogId, title = block.title)

        is MarkdownBlock.CredentialCard -> PocketIonMarkdownCredentialCard(card = block)

        is MarkdownBlock.Image -> {
            val label = pictureName(block)
            MarkdownInlineImageCard(
                id = "md-img-${block.id}",
                src = block.src,
                caption = label,
                onFallbackClick = { onLinkClick(block.src, label) },
            )
        }

        is MarkdownBlock.Details -> PocketIonMarkdownDetailsCard(block = block, onLinkClick = onLinkClick)

        is MarkdownBlock.Carousel -> PocketIonMarkdownCarouselCard(slides = block.slides, onLinkClick = onLinkClick)

        is MarkdownBlock.Mermaid -> MermaidDiagramCard(source = block.source)

        is MarkdownBlock.FootnoteSection -> PocketIonMarkdownFootnoteSection(block = block, onLinkClick = onLinkClick)
    }
}

private fun pictureName(picture: MarkdownBlock.Image): String =
    picture.title?.takeIf { it.isNotBlank() }
        ?: picture.alt.takeIf { it.isNotBlank() }
        ?: picture.src.substringBefore('?').substringAfterLast('/').ifBlank { picture.src }

// ---------------------------------------------------------------------------------------------------------------------
// Lists
// ---------------------------------------------------------------------------------------------------------------------

private val LIST_TEXT_EDGE = 24.dp
private val TASK_TEXT_EDGE = 30.dp
private val TASK_BOX_SHAPE = RoundedCornerShape(UeSpec.Corner.IN_TEXT.dp)
private const val DEEPEST_LIST_LEVEL = 4

@Composable
private fun MarkdownListItem(
    item: MarkdownBlock.ListItem,
    digits: Int,
    onLinkClick: (String, String?) -> Unit,
    ink: ReplyInk,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val type = style.reply
    val density = LocalDensity.current
    val isDone = (item.marker as? MarkdownListMarker.Task)?.checked == true
    val lineHeight = with(density) { type.body.lineHeight.toDp() }
    val markerColumn = when (item.marker) {
        MarkdownListMarker.Bullet -> LIST_TEXT_EDGE
        is MarkdownListMarker.Task -> TASK_TEXT_EDGE
        is MarkdownListMarker.Ordered -> {
            // Digits are 0.57 em wide, the point 0.27 em.
            val number = with(density) { type.body.fontSize.toDp() } * (digits * 0.57f + 0.27f)
            maxOf(LIST_TEXT_EDGE, ceil(number.value).dp + 5.dp)
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = LIST_TEXT_EDGE * item.indentLevel.coerceIn(0, DEEPEST_LIST_LEVEL)),
    ) {
        Box(
            modifier = Modifier.width(markerColumn).height(lineHeight),
            contentAlignment = Alignment.CenterStart,
        ) {
            when (val marker = item.marker) {
                MarkdownListMarker.Bullet -> BulletMark(isHollow = item.indentLevel > 0, color = colors.inkMarker)
                is MarkdownListMarker.Ordered -> Text(
                    text = "${marker.number}.",
                    style = type.number,
                    color = colors.inkMuted,
                    maxLines = 1,
                    softWrap = false,
                )
                is MarkdownListMarker.Task -> TaskMark(marker)
            }
        }
        ReplyText(
            inlines = item.inlines,
            style = type.body,
            color = if (isDone) colors.inkMuted else ink.text,
            strong = if (isDone) colors.inkMuted else ink.strong,
            onLinkClick = onLinkClick,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun BulletMark(isHollow: Boolean, color: Color) {
    Spacer(
        modifier = Modifier
            .padding(start = LocalPocketIonStyle.current.spacing.s4)
            .size(5.dp)
            .drawBehind {
                if (isHollow) {
                    val stroke = 1.3.dp.toPx()
                    drawCircle(color, radius = (size.minDimension - stroke) / 2, style = Stroke(stroke))
                } else {
                    drawCircle(color)
                }
            },
    )
}

@Composable
private fun TaskMark(marker: MarkdownListMarker.Task) {
    val colors = LocalPocketIonStyle.current.colors
    val label = when {
        marker.checked -> UeWords.finished(LocalAppLanguage.current)
        marker.inProgress -> tr("In progress", "进行中")
        else -> tr("Not done", "未完成")
    }
    Box(
        modifier = Modifier
            .size(19.dp)
            .semantics { contentDescription = label }
            .then(
                when {
                    marker.checked -> Modifier.background(colors.surfaceTaskDone, TASK_BOX_SHAPE)
                    marker.inProgress -> Modifier
                    else -> Modifier.border(1.6.dp, colors.inkMuted, TASK_BOX_SHAPE)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (marker.checked) {
            Icon(imageVector = ReplyGlyphs.Check, contentDescription = null, tint = colors.inkReading, modifier = Modifier.size(12.dp))
        } else if (marker.inProgress) {
            // Still: a reply keeps saying "in progress" long after the work ended, and nothing would ever stop the spin.
            PocketIonBrandRingSpinner(size = UeSpec.Ring.ROW.dp, tint = colors.inkSecondary, animated = false)
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Quotes and callouts
// ---------------------------------------------------------------------------------------------------------------------

private val BAR = 3.dp
private val BAR_GAP = 13.dp

/** A quote is quieter text behind a bar. A callout has the same shape; its bar, mark and name carry the colour. */
@Composable
fun PocketIonMarkdownCalloutCard(
    alert: MarkdownAlertKind?,
    blocks: List<MarkdownBlock>,
    onLinkClick: (String, String?) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val slot = alert?.let(::calloutSlot)
    val barColor = slot?.fillColor(colors) ?: colors.hairlineStrong
    Column(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind { drawRect(barColor, Offset.Zero, Size(BAR.toPx(), size.height)) }
            .padding(start = BAR + BAR_GAP),
    ) {
        if (alert != null && slot != null) {
            val tint = slot.textColor(colors)
            Row(
                horizontalArrangement = Arrangement.spacedBy(style.spacing.s6),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(imageVector = calloutGlyph(alert), contentDescription = null, tint = tint, modifier = Modifier.size(15.dp))
                Text(text = calloutName(alert), style = style.reply.calloutTitle, color = tint)
            }
        }
        PocketIonMarkdownBlockList(
            blocks = blocks,
            onLinkClick = onLinkClick,
            ink = if (alert == null) ReplyInk(text = colors.inkSecondary, strong = colors.inkReading) else replyInk(),
        )
    }
}

private fun calloutSlot(alert: MarkdownAlertKind): PocketIonAccentSlot = when (alert) {
    MarkdownAlertKind.NOTE -> PocketIonAccentSlot.ION_BLUE
    MarkdownAlertKind.TIP -> PocketIonAccentSlot.EMERALD
    MarkdownAlertKind.IMPORTANT -> PocketIonAccentSlot.VIOLET
    MarkdownAlertKind.WARNING -> PocketIonAccentSlot.AMBER
    MarkdownAlertKind.CAUTION -> PocketIonAccentSlot.CORAL
}

private fun calloutGlyph(alert: MarkdownAlertKind): ImageVector = when (alert) {
    MarkdownAlertKind.NOTE -> ReplyGlyphs.Note
    MarkdownAlertKind.TIP -> ReplyGlyphs.Tip
    MarkdownAlertKind.IMPORTANT -> ReplyGlyphs.Document
    MarkdownAlertKind.WARNING -> ReplyGlyphs.Warning
    MarkdownAlertKind.CAUTION -> ReplyGlyphs.Caution
}

@Composable
private fun calloutName(alert: MarkdownAlertKind): String = when (alert) {
    MarkdownAlertKind.NOTE -> tr("Note", "备注")
    MarkdownAlertKind.TIP -> tr("Tip", "提示")
    MarkdownAlertKind.IMPORTANT -> tr("Important", "重要")
    MarkdownAlertKind.WARNING -> tr("Warning", "警告")
    MarkdownAlertKind.CAUTION -> tr("Caution", "注意")
}

// ---------------------------------------------------------------------------------------------------------------------
// Formula, properties, footnotes
// ---------------------------------------------------------------------------------------------------------------------

/** A formula stands in the middle of the reply, without a frame. A longer one scrolls. */
@Composable
fun PocketIonMarkdownMathCard(
    latex: String,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val formula = remember(latex) { replyMath(latex) }
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(modifier = Modifier.horizontalScroll(rememberScrollState())) {
            Text(text = formula, style = style.reply.formula, color = style.colors.inkReading, softWrap = false)
        }
    }
}

/** The properties at the top of a file: names in one column, values in the other. */
@Composable
private fun MarkdownProperties(entries: List<MarkdownFrontmatterEntry>) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val keyColumn = 72.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
    Column(modifier = Modifier.fillMaxWidth()) {
        for (entry in entries) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = style.spacing.s2),
                horizontalArrangement = Arrangement.spacedBy(style.spacing.s16),
            ) {
                Text(text = entry.key, style = style.reply.cell, color = colors.inkMuted, modifier = Modifier.width(keyColumn))
                Text(text = entry.value, style = style.reply.cell, color = colors.inkBody, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** Footnotes: a short line, then the notes in small type. */
@Composable
fun PocketIonMarkdownFootnoteSection(
    block: MarkdownBlock.FootnoteSection,
    onLinkClick: (String, String?) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(style.spacing.s4)) {
        Spacer(modifier = Modifier.padding(bottom = style.spacing.s8).size(width = 48.dp, height = 1.dp).background(colors.hairlineStrong))
        for (item in block.items) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(style.spacing.s8)) {
                Text(text = item.label, style = style.reply.noteNumber, color = colors.inkMuted)
                ReplyText(
                    inlines = item.inlines,
                    style = style.reply.note,
                    color = colors.inkMuted,
                    onLinkClick = onLinkClick,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Folded section
// ---------------------------------------------------------------------------------------------------------------------

private const val FEWEST_COUNTED_LINES = 5

/** "142 lines", if it hides code or output worth the count. */
private fun hiddenLines(blocks: List<MarkdownBlock>): Int? {
    var total = 0
    for (block in blocks) {
        if (block is MarkdownBlock.CodeBlock) total += block.code.trimEnd('\n').count { it == '\n' } + 1
    }
    return total.takeIf { it >= FEWEST_COUNTED_LINES }
}

/** Reads like a line of the reply: its words, what is inside, a chevron. Opens in place, without a box. */
@Composable
fun PocketIonMarkdownDetailsCard(
    block: MarkdownBlock.Details,
    onLinkClick: (String, String?) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val type = style.reply
    var isOpen by remember(block.id) { mutableStateOf(block.isOpenByDefault) }
    val turn by animateFloatAsState(
        targetValue = if (isOpen) 90f else 0f,
        animationSpec = AntigravityMotion.Disclosure.chevronSpec(style.reducedMotion),
        label = "markdown-details-chevron",
    )
    val lines = remember(block.blocks) { hiddenLines(block.blocks) }
    val state = if (isOpen) tr("Expanded", "已展开") else tr("Collapsed", "已收起")
    val lineHeight = with(LocalDensity.current) { type.fold.lineHeight.toDp() }

    Column(modifier = modifier.fillMaxWidth()) {
        // One line of text high; `clickable` gives it a touch target of 48.
        Row(
            modifier = Modifier
                .testTag("markdown-details-summary")
                .clickable(role = Role.Button) { isOpen = !isOpen }
                .semantics { stateDescription = state },
        ) {
            ReplyText(
                inlines = block.summary,
                style = type.fold,
                color = colors.inkReading,
                onLinkClick = onLinkClick,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (lines != null) {
                Text(
                    text = " · " + tr("$lines lines", "$lines 行"),
                    style = type.number,
                    color = colors.inkMuted,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Box(modifier = Modifier.padding(start = style.spacing.s6).height(lineHeight), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = ReplyGlyphs.ChevronRight,
                    contentDescription = null,
                    tint = colors.inkMuted,
                    modifier = Modifier.size(12.dp).rotate(turn),
                )
            }
        }
        AnimatedVisibility(
            visible = isOpen && block.blocks.isNotEmpty(),
            enter = AntigravityMotion.Disclosure.expandEnterTransition(style.profile, style.reducedMotion),
            exit = AntigravityMotion.Disclosure.collapseExitTransition(style.reducedMotion),
        ) {
            PocketIonMarkdownBlockList(
                blocks = block.blocks,
                onLinkClick = onLinkClick,
                modifier = Modifier.padding(top = style.spacing.s8),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Several pictures, or several slides
// ---------------------------------------------------------------------------------------------------------------------

private val STRIP_PICTURE_WIDTH = 236.dp
private val STRIP_PICTURE_HEIGHT = 132.dp
private val STRIP_GAP = 8.dp
private val STRIP_PEEK = 40.dp

/** The margin of a reply. A strip runs through it to the edge of the screen. */
private val REPLY_MARGIN = 16.dp

/** Side by side; the next one shows at the edge, and one line says which it is. No dots, no card. */
@Composable
fun PocketIonMarkdownCarouselCard(
    slides: List<List<MarkdownBlock>>,
    onLinkClick: (String, String?) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    if (slides.isEmpty()) return
    val style = LocalPocketIonStyle.current
    val pictures = remember(slides) {
        slides.map { it.singleOrNull() as? MarkdownBlock.Image }.takeIf { all -> all.all { it != null } }?.filterNotNull()
    }
    val pager = rememberPagerState(pageCount = { slides.size })
    Column(modifier = modifier.fillMaxWidth()) {
        if (slides.size == 1 && pictures == null) {
            PocketIonMarkdownBlockList(blocks = slides[0], onLinkClick = onLinkClick)
            return@Column
        }
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val pageWidth: Dp = if (pictures != null) STRIP_PICTURE_WIDTH else maxWidth - STRIP_PEEK
            HorizontalPager(
                state = pager,
                pageSize = PageSize.Fixed(pageWidth),
                pageSpacing = STRIP_GAP,
                contentPadding = PaddingValues(horizontal = REPLY_MARGIN),
                snapPosition = SnapPosition.Start,
                verticalAlignment = Alignment.Top,
                modifier = Modifier
                    .testTag("markdown-strip")
                    .bleed(REPLY_MARGIN),
            ) { page ->
                val picture = pictures?.getOrNull(page)
                if (picture != null) {
                    val label = pictureName(picture)
                    MarkdownInlineImageCard(
                        id = "md-img-${picture.id}",
                        src = picture.src,
                        caption = label,
                        onFallbackClick = { onLinkClick(picture.src, label) },
                        stripHeight = STRIP_PICTURE_HEIGHT,
                    )
                } else {
                    PocketIonMarkdownBlockList(blocks = slides[page], onLinkClick = onLinkClick)
                }
            }
        }
        if (slides.size > 1) StripPlace(pager, slides.size)
    }
}

/** On its own, so a swipe composes this line only when the number changes. */
@Composable
private fun StripPlace(pager: PagerState, count: Int) {
    val style = LocalPocketIonStyle.current
    val place by remember(pager, count) {
        // The last one never reaches the start of the row: at the end it is the one that counts.
        derivedStateOf { if (pager.canScrollForward) pager.currentPage + 1 else count }
    }
    Text(
        text = tr("$place of $count", "第 $place 张，共 $count 张"),
        style = style.reply.noteNumber,
        color = style.colors.inkMuted,
        modifier = Modifier.padding(top = ReplyContentMetrics.CaptionGap).testTag("markdown-strip-place"),
    )
}

/** Wider than its place by [margin] on both sides, without moving anything else. */
private fun Modifier.bleed(margin: Dp): Modifier = layout { measurable, constraints ->
    val extra = margin.roundToPx()
    val width = constraints.maxWidth + extra * 2
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
}

// ---------------------------------------------------------------------------------------------------------------------
// A plugin, a key
// ---------------------------------------------------------------------------------------------------------------------

/** Says that a link only opens on the computer. */
@Composable
internal fun DesktopOnlyLinkDialog(kind: MarkdownDesktopOnlyLinkKind, onDismiss: () -> Unit) {
    val language = LocalAppLanguage.current
    PocketIonModalDialog(
        title = kind.alertTitle(language),
        onDismiss = onDismiss,
        icon = SolidGlyphs.Laptop,
        iconSlot = PocketIonAccentSlot.ION_BLUE,
        dialogTestTag = "dialog-desktop-only-link",
        actions = {
            PocketIonDialogButton(
                text = tr("OK", "知道了"),
                onClick = onDismiss,
                tint = LocalPocketIonStyle.current.colors.slotIonBlueText,
                modifier = Modifier.testTag("btn-desktop-only-link-ok"),
            )
        },
    ) {
        PocketIonDialogText(kind.alertMessage(language))
    }
}

/** A plugin only opens on the computer; its button says so. */
@Composable
fun PocketIonMarkdownPluginCard(
    catalogId: String,
    title: String?,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val clipboard = LocalClipboardManager.current
    var showDesktopDialog by remember { mutableStateOf(false) }
    val displayTitle = title?.takeIf { it.isNotBlank() } ?: catalogId
    val computer = LocalEmbedHost.current?.name

    if (showDesktopDialog) {
        PocketIonModalDialog(
            title = tr("Manage plugins on your computer", "在电脑上管理插件"),
            onDismiss = { showDesktopDialog = false },
            icon = ReplyGlyphs.Puzzle,
            iconSlot = PocketIonAccentSlot.CYAN,
            actions = {
                PocketIonDialogButton(
                    text = tr("Got it", "知道了"),
                    onClick = { showDesktopDialog = false },
                    tint = colors.slotIonBlueText,
                )
            },
        ) {
            PocketIonDialogText(
                tr(
                    "Open this conversation in Antigravity on your computer to install or set up $displayTitle.",
                    "请在电脑上的 Antigravity 中打开此对话，安装或设置 $displayTitle。",
                ),
            )
        }
    }

    ReplySurface(modifier = modifier) {
        ReplyHoldMenu(
            actions = listOf(
                ReplyHoldAction(tr("Copy ID", "复制 ID")) { clipboard.setText(AnnotatedString(catalogId)) },
            ),
        ) {
            ReplyRow(
                name = displayTitle,
                detail = if (computer.isNullOrBlank()) {
                    tr("Plugin · Connect on your computer", "插件 · 在电脑上连接")
                } else {
                    tr("Plugin · Connect on $computer", "插件 · 在 $computer 上连接")
                },
                trailing = {
                    ReplyRowButton(
                        text = UeWords.open(LocalAppLanguage.current),
                        onClick = { showDesktopDialog = true },
                        modifier = Modifier.testTag("markdown-plugin-open"),
                    )
                },
            ) {
                Icon(
                    imageVector = ReplyGlyphs.Puzzle,
                    contentDescription = null,
                    tint = colors.slotCyan,
                    modifier = Modifier.size(ReplyContentMetrics.RowIcon),
                )
            }
        }
    }
}

/** Which key the agent asks about. Read-only on the phone. */
@Composable
internal fun PocketIonMarkdownCredentialCard(
    card: MarkdownBlock.CredentialCard,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val name = listOf(card.envVar, card.label, card.pluginId).firstOrNull { !it.isNullOrBlank() } ?: card.kind
    val kind = when {
        !card.envVar.isNullOrBlank() -> tr("Environment", "环境变量")
        !card.headerName.isNullOrBlank() -> listOfNotNull(card.headerPrefix?.takeIf { it.isNotBlank() }, card.headerName).joinToString(" ")
        !card.pluginId.isNullOrBlank() -> UeWords.pluginCard(LocalAppLanguage.current)
        else -> card.kind.replaceFirstChar { it.uppercase() }
    }
    // What doesn't fit the row: why, for which sites, where it lives.
    val notes = listOfNotNull(
        card.reason?.takeIf { it.isNotBlank() },
        card.allowedHosts?.takeIf { it.isNotBlank() }?.let { tr("Sites: $it", "网站：$it") },
        card.location?.takeIf { it.isNotBlank() }?.let { tr("Location: $it", "位置：$it") },
        card.projectId?.takeIf { it.isNotBlank() }?.let { tr("Project: $it", "项目：$it") },
    )
    ReplySurface(modifier = modifier.semantics(mergeDescendants = true) {}) {
        Column(modifier = Modifier.fillMaxWidth()) {
            ReplyRow(name = name, detail = kind + " · " + tr("Read-only", "只读")) {
                Icon(
                    imageVector = ReplyGlyphs.Shield,
                    contentDescription = null,
                    tint = colors.slotAmber,
                    modifier = Modifier.size(ReplyContentMetrics.RowIcon),
                )
            }
            if (notes.isNotEmpty()) {
                Column(
                    modifier = Modifier.padding(
                        start = ReplyContentMetrics.RowTextStart,
                        end = ReplyContentMetrics.SurfacePadding,
                        bottom = 14.dp,
                    ),
                ) {
                    for (note in notes) Text(text = note, style = style.reply.note, color = colors.inkMuted)
                }
            }
        }
    }
}

/**
 * Conversation link card for an actionable `.url.json` URL artifact (for example a GitHub PR
 * or shared document bookmark), rendered on the unified reply surface (`ReplySurface` + `ReplyRow`).
 */
@Composable
fun PocketIonUrlBookmarkCard(
    title: String,
    subtitle: String,
    url: String?,
    leadingIcon: ImageVector,
    leadingTint: Color,
    trailingIcon: ImageVector?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val clipboard = LocalClipboardManager.current
    val copyLabel = tr("Copy link", "复制链接")
    val rowContent: @Composable () -> Unit = {
        ReplyRow(
            name = title,
            detail = subtitle,
            onClick = onClick,
            trailing = trailingIcon?.let { icon ->
                {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = colors.inkMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            },
        ) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = leadingTint,
                modifier = Modifier.size(ReplyContentMetrics.RowIcon),
            )
        }
    }
    ReplySurface(modifier = modifier) {
        if (!url.isNullOrBlank()) {
            ReplyHoldMenu(
                actions = listOf(ReplyHoldAction(copyLabel) { clipboard.setText(AnnotatedString(url)) }),
            ) {
                rowContent()
            }
        } else {
            rowContent()
        }
    }
}

