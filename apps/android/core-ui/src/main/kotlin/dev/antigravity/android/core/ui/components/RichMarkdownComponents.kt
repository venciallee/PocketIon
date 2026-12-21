package dev.antigravity.android.core.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.IndeterminateCheckBox
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.WrapText
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.icons.toMaterialIcon
import dev.antigravity.android.core.ui.theme.AntigravityExtendedColors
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
import dev.antigravity.shared.markdown.MarkdownInline
import dev.antigravity.shared.markdown.MarkdownListMarker
import dev.antigravity.shared.markdown.MarkdownTableAlignment
import dev.antigravity.shared.model.ResolvedEmbedResource
import kotlinx.coroutines.delay

/**
 * PocketIon v2 Rich Markdown renderer covering Boards 081, 084, 085, and 157:
 * - Flat-header non-zebra tables with tabular numeric alignment (`081`)
 * - Syntax-tinted code cards with MIT file-type icon, Wrap toggle, and Copy (`081`)
 * - 5 semantic alert callouts with 9% tint + 3dp left bar (`084`)
 * - Centered serif italic LaTeX math display block (`084`)
 * - Spring-animated collapsible `<details>` disclosures (`081`, `157`)
 * - HorizontalPager carousels with dot indicators (`085`)
 * - Cyan plugin cards with Desktop-managed info modal (`085`)
 * - Superscript Ion Blue footnotes (`084`)
 */
object AndroidMarkdownAstCache {
    private val cache = android.util.LruCache<String, List<MarkdownBlock>>(256)

    fun parse(markdown: String): List<MarkdownBlock> {
        if (markdown.isEmpty()) return emptyList()
        cache.get(markdown)?.let { return it }
        val parsed = AntigravityMarkdownParser.parse(markdown)
        cache.put(markdown, parsed)
        return parsed
    }

    fun clearAll() {
        cache.evictAll()
    }
}

/**
 * Bounded cross-recomposition cache for Markdown table column widths (in dp) so scrolling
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

    desktopOnlyLinkNotice?.let { kind ->
        PocketIonModalDialog(
            title = kind.alertTitle(language),
            onDismiss = { desktopOnlyLinkNotice = null },
            icon = Icons.Rounded.Computer,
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
                style = style.typography.secondary,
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

    PocketIonMarkdownBlockList(
        blocks = blocks,
        modifier = modifier,
        onLinkClick = effectiveLinkClick,
        isBlockquote = isBlockquote,
    )
}

@Composable
private fun PocketIonMarkdownBlockList(
    blocks: List<MarkdownBlock>,
    modifier: Modifier = Modifier,
    onLinkClick: (String, String?) -> Unit,
    isBlockquote: Boolean = false,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        blocks.forEachIndexed { index, block ->
            if (index > 0) {
                val prev = blocks[index - 1]
                val gap = when {
                    prev is MarkdownBlock.ListItem && block is MarkdownBlock.ListItem -> if (isBlockquote) 4.dp else 6.dp
                    prev is MarkdownBlock.Heading -> if (isBlockquote) 4.dp else 6.dp
                    block is MarkdownBlock.Heading -> if (block.level <= 2) 16.dp else 13.dp
                    else -> if (isBlockquote) 6.dp else 10.dp
                }
                Spacer(modifier = Modifier.height(gap))
            }
            PocketIonMarkdownBlockItem(
                block = block,
                onLinkClick = onLinkClick,
                isBlockquote = isBlockquote,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PocketIonMarkdownBlockItem(
    block: MarkdownBlock,
    onLinkClick: (String, String?) -> Unit,
    isBlockquote: Boolean = false,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val bodyStyle = if (isBlockquote) {
        style.typography.body.copy(fontSize = 14.5.sp, lineHeight = 21.sp)
    } else {
        style.typography.body
    }
    val bodyColor = if (isBlockquote) colors.inkBody else colors.inkReading
    val inlineCodeSize = pocketIonScaledInlineCodeSize(bodyStyle)

    when (block) {
        is MarkdownBlock.Frontmatter -> {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                block.entries.forEach { entry ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.surfaceWell,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        shadowElevation = 0.dp,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${entry.key}:",
                                style = style.typography.bodySmall,
                                color = colors.inkMuted,
                            )
                            Text(
                                text = entry.value,
                                style = style.typography.bodySmall,
                                color = colors.inkReading,
                            )
                        }
                    }
                }
            }
        }

        is MarkdownBlock.Heading -> {
            val headingStyle = when (block.level) {
                1 -> style.typography.titleLarge.copy(fontSize = 21.sp, lineHeight = 27.sp)
                2 -> style.typography.headline.copy(fontSize = 18.sp, lineHeight = 24.sp)
                3 -> style.typography.titleSmall.copy(fontSize = 16.sp, lineHeight = 22.sp)
                else -> style.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 21.sp)
            }
            val codeSize = pocketIonScaledInlineCodeSize(headingStyle)
            val annotated = remember(block.inlines, colors, onLinkClick, codeSize) {
                buildPocketIonInlineAnnotatedString(block.inlines, colors, onLinkClick, codeSize)
            }
            val inlineContent = if (annotated.hasGitHubPrInlineIcons()) {
                rememberGitHubPrInlineContent(
                    iconTint = colors.inkSecondary,
                    fontSizeSp = headingStyle.fontSize.value,
                )
            } else {
                emptyMap()
            }
            Text(
                text = annotated,
                style = headingStyle,
                color = colors.inkReading,
                inlineContent = inlineContent,
            )
        }

        is MarkdownBlock.Paragraph -> {
            val annotated = remember(block.inlines, colors, onLinkClick, inlineCodeSize) {
                buildPocketIonInlineAnnotatedString(block.inlines, colors, onLinkClick, inlineCodeSize)
            }
            val inlineContent = if (annotated.hasGitHubPrInlineIcons()) {
                rememberGitHubPrInlineContent(
                    iconTint = colors.inkSecondary,
                    fontSizeSp = bodyStyle.fontSize.value,
                )
            } else {
                emptyMap()
            }
            Text(
                text = annotated,
                style = bodyStyle,
                color = bodyColor,
                inlineContent = inlineContent,
            )
        }

        is MarkdownBlock.CodeBlock -> {
            if (block.isMermaidDiagram) {
                MermaidDiagramCard(source = block.code)
            } else {
                PocketIonMarkdownCodeBlockCard(
                    language = block.language,
                    code = block.code,
                )
            }
        }

        is MarkdownBlock.ListItem -> {
            val clampedIndent = block.indentLevel.coerceIn(0, 5)
            val indentDp = (clampedIndent * 16).dp
            val isCompletedTask = (block.marker as? MarkdownListMarker.Task)?.checked == true
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = indentDp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (val marker = block.marker) {
                    MarkdownListMarker.Bullet -> {
                        Box(
                            modifier = Modifier
                                .width(12.dp)
                                .height(if (isBlockquote) 21.dp else 23.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(modifier = Modifier.size(6.dp)) {
                                if (clampedIndent == 0) {
                                    drawCircle(
                                        color = colors.inkSecondary,
                                        radius = 2.4.dp.toPx(),
                                    )
                                } else {
                                    drawCircle(
                                        color = colors.inkMuted,
                                        radius = 2.2.dp.toPx(),
                                        style = Stroke(width = 1.2.dp.toPx()),
                                    )
                                }
                            }
                        }
                    }

                    is MarkdownListMarker.Ordered -> {
                        Text(
                            text = "${marker.number}.",
                            style = bodyStyle.copy(
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = "tnum",
                            ),
                            color = colors.inkSecondary,
                            modifier = Modifier.defaultMinSize(minWidth = 20.dp),
                            textAlign = TextAlign.End,
                        )
                    }

                    is MarkdownListMarker.Task -> {
                        Icon(
                            imageVector = when {
                                marker.checked -> Icons.Rounded.CheckBox
                                marker.inProgress -> Icons.Rounded.IndeterminateCheckBox
                                else -> Icons.Rounded.CheckBoxOutlineBlank
                            },
                            contentDescription = when {
                                marker.checked -> tr("Completed", "已完成")
                                marker.inProgress -> tr("In progress", "进行中")
                                else -> tr("Incomplete", "未完成")
                            },
                            tint = when {
                                marker.checked -> colors.statusDone
                                marker.inProgress -> PocketIonAccentSlot.ION_BLUE.fillColor(colors)
                                else -> colors.inkMuted
                            },
                            modifier = Modifier
                                .padding(top = 3.dp)
                                .size(18.dp),
                        )
                    }
                }
                val annotated = remember(block.inlines, colors, onLinkClick, inlineCodeSize) {
                    buildPocketIonInlineAnnotatedString(block.inlines, colors, onLinkClick, inlineCodeSize)
                }
                val inlineContent = if (annotated.hasGitHubPrInlineIcons()) {
                    rememberGitHubPrInlineContent(
                        iconTint = colors.inkSecondary,
                        fontSizeSp = bodyStyle.fontSize.value,
                    )
                } else {
                    emptyMap()
                }
                Text(
                    text = annotated,
                    style = bodyStyle,
                    color = if (isCompletedTask) colors.inkSecondary else bodyColor,
                    inlineContent = inlineContent,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        is MarkdownBlock.Blockquote -> {
            PocketIonMarkdownCalloutCard(
                alert = block.alert,
                blocks = block.blocks,
                onLinkClick = onLinkClick,
            )
        }

        is MarkdownBlock.Table -> {
            PocketIonMarkdownTableCard(
                table = block,
                onLinkClick = onLinkClick,
            )
        }

        is MarkdownBlock.ThematicBreak -> {
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 4.dp),
                thickness = 0.5.dp,
                color = colors.subtleDivider,
            )
        }

        is MarkdownBlock.MathBlock -> {
            PocketIonMarkdownMathCard(latex = block.latex)
        }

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

        is MarkdownBlock.PluginCard -> {
            PocketIonMarkdownPluginCard(
                catalogId = block.catalogId,
                title = block.title,
            )
        }

        is MarkdownBlock.CredentialCard -> {
            PocketIonMarkdownCredentialCard(card = block)
        }

        is MarkdownBlock.Image -> {
            val label = block.title?.takeIf { it.isNotBlank() }
                ?: block.alt.takeIf { it.isNotBlank() }
                ?: block.src.substringBefore('?').substringAfterLast('/').ifBlank { block.src }
            MarkdownInlineImageCard(
                id = "md-img-${block.id}",
                src = block.src,
                caption = label,
                onFallbackClick = { onLinkClick(block.src, label) },
            )
        }

        is MarkdownBlock.Details -> {
            PocketIonMarkdownDetailsCard(
                block = block,
                onLinkClick = onLinkClick,
            )
        }

        is MarkdownBlock.Carousel -> {
            PocketIonMarkdownCarouselCard(
                slides = block.slides,
                onLinkClick = onLinkClick,
            )
        }

        is MarkdownBlock.Mermaid -> {
            MermaidDiagramCard(source = block.source)
        }

        is MarkdownBlock.FootnoteSection -> {
            PocketIonMarkdownFootnoteSection(
                block = block,
                onLinkClick = onLinkClick,
            )
        }
    }
}

/**
 * Board 081 — Flat-header, non-zebra Markdown table card with tabular monospace numeric cells.
 */
@Composable
fun PocketIonMarkdownTableCard(
    table: MarkdownBlock.Table,
    onLinkClick: (String, String?) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val columnCount = maxOf(
        table.headers.size,
        table.rows.maxOfOrNull { it.size } ?: 0,
    ).coerceAtLeast(1)

    val headerStyle = style.typography.labelMedium.copy(
        fontSize = 12.5.sp,
        fontWeight = FontWeight.SemiBold,
    )
    val cellStyle = style.typography.secondary.copy(
        fontSize = 13.sp,
        lineHeight = 19.sp,
    )
    val monoCellStyle = style.typography.mono.copy(
        fontSize = 12.sp,
        lineHeight = 19.sp,
        fontFeatureSettings = "tnum",
    )
    val cellCodeSize = 11.5.sp
    val cellHorizontalPadding = 12.dp
    val minColWidth = 56.dp
    val maxColWidth = 240.dp

    val headerTexts = remember(table.headers, colors, onLinkClick) {
        List(columnCount) { col ->
            buildPocketIonInlineAnnotatedString(
                table.headers.getOrNull(col).orEmpty(),
                colors,
                onLinkClick,
                cellCodeSize,
            )
        }
    }
    val rowTexts = remember(table.rows, colors, onLinkClick) {
        table.rows.map { row ->
            List(columnCount) { col ->
                buildPocketIonInlineAnnotatedString(
                    row.getOrNull(col).orEmpty(),
                    colors,
                    onLinkClick,
                    cellCodeSize,
                )
            }
        }
    }
    val numericColumns = remember(table.rows, columnCount) {
        List(columnCount) { col ->
            val values = table.rows.mapNotNull { r -> r.getOrNull(col)?.joinToString("") { it.plainText }?.trim() }
                .filter { it.isNotEmpty() }
            values.isNotEmpty() && values.all { isTabularMetricCell(it) }
        }
    }

    val tableWidthCacheKey = remember(table.headers, table.rows, columnCount, density.density, density.fontScale) {
        buildString {
            append(columnCount)
            append('|')
            append(density.density)
            append('|')
            append(density.fontScale)
            append('|')
            append(table.headers.size)
            append('|')
            append(table.rows.size)
            append('|')
            for (h in table.headers) {
                for (inline in h) append(inline.plainText)
                append('\u001F')
            }
            for (row in table.rows) {
                for (cell in row) {
                    for (inline in cell) append(inline.plainText)
                    append('\u001F')
                }
                append('\u001E')
            }
        }
    }
    val hasTablePrIcons = remember(headerTexts, rowTexts) {
        headerTexts.any { it.hasGitHubPrInlineIcons() } ||
            rowTexts.any { row -> row.any { it.hasGitHubPrInlineIcons() } }
    }
    val tableHeaderInlineContent = if (hasTablePrIcons) {
        rememberGitHubPrInlineContent(iconTint = colors.inkSecondary, fontSizeSp = headerStyle.fontSize.value)
    } else {
        emptyMap()
    }
    val tableCellInlineContent = if (hasTablePrIcons) {
        rememberGitHubPrInlineContent(iconTint = colors.inkSecondary, fontSizeSp = cellStyle.fontSize.value)
    } else {
        emptyMap()
    }
    val columnWidths = remember(tableWidthCacheKey, headerTexts, rowTexts, density, hasTablePrIcons) {
        val headerPlaceholder = githubPrInlineIconPlaceholder(headerStyle.fontSize.value)
        val cellPlaceholder = githubPrInlineIconPlaceholder(cellStyle.fontSize.value)
        AndroidMarkdownTableWidthCache.getOrCompute(tableWidthCacheKey) {
            List(columnCount) { col ->
                val headerW = measureAnnotatedWidthPx(
                    textMeasurer = textMeasurer,
                    text = headerTexts[col],
                    style = headerStyle,
                    placeholders = headerTexts[col].githubPrIconPlaceholderRanges(headerPlaceholder),
                )
                val bodyW = rowTexts.maxOfOrNull { row ->
                    measureAnnotatedWidthPx(
                        textMeasurer = textMeasurer,
                        text = row[col],
                        style = if (numericColumns[col]) monoCellStyle else cellStyle,
                        placeholders = row[col].githubPrIconPlaceholderRanges(cellPlaceholder),
                    )
                } ?: 0f
                val contentDp = with(density) { maxOf(headerW, bodyW).toDp() }
                (contentDp + cellHorizontalPadding * 2 + 8.dp).coerceIn(minColWidth, maxColWidth).value
            }
        }.map { it.dp }
    }
    val totalTableWidth = columnWidths.fold(0.dp) { acc, w -> acc + w }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("markdown-table-card"),
        shape = RoundedCornerShape(style.radii.card),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.cardBorder),
        shadowElevation = 0.dp,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        ) {
            Column(modifier = Modifier.width(totalTableWidth)) {
                // Flat header row
                Row(
                    modifier = Modifier
                        .width(totalTableWidth)
                        .background(colors.surfaceWell)
                        .padding(vertical = 9.dp)
                        .testTag("markdown-table-header"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (col in 0 until columnCount) {
                        val align = table.alignments.getOrNull(col).toComposeTextAlign(defaultNumericRight = numericColumns[col])
                        Text(
                            text = headerTexts[col],
                            style = headerStyle,
                            color = colors.inkSecondary,
                            textAlign = align,
                            inlineContent = if (headerTexts[col].hasGitHubPrInlineIcons()) tableHeaderInlineContent else emptyMap(),
                            modifier = Modifier
                                .width(columnWidths[col])
                                .padding(horizontal = cellHorizontalPadding)
                                .testTag("markdown-table-header-cell-$col"),
                        )
                    }
                }
                HorizontalDivider(
                    modifier = Modifier.width(totalTableWidth),
                    thickness = 0.5.dp,
                    color = colors.subtleDivider,
                )
                // Flat non-zebra data rows
                rowTexts.forEachIndexed { rowIndex, rowCells ->
                    Row(
                        modifier = Modifier
                            .width(totalTableWidth)
                            .padding(vertical = 9.dp)
                            .testTag("markdown-table-row-$rowIndex"),
                        verticalAlignment = Alignment.Top,
                    ) {
                        for (col in 0 until columnCount) {
                            val isNum = numericColumns[col]
                            val align = table.alignments.getOrNull(col).toComposeTextAlign(defaultNumericRight = isNum)
                            Text(
                                text = rowCells[col],
                                style = if (isNum) monoCellStyle else cellStyle,
                                color = colors.inkReading,
                                textAlign = align,
                                inlineContent = if (rowCells[col].hasGitHubPrInlineIcons()) tableCellInlineContent else emptyMap(),
                                modifier = Modifier
                                    .width(columnWidths[col])
                                    .padding(horizontal = cellHorizontalPadding)
                                    .testTag("markdown-table-cell-$rowIndex-$col"),
                            )
                        }
                    }
                    if (rowIndex < rowTexts.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.width(totalTableWidth),
                            thickness = 0.5.dp,
                            color = colors.subtleDivider,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Board 081 — Code block card with 36dp header, MIT file-type icon, Wrap toggle, Copy pill,
 * and DS-tokenized syntax coloring.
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
    val normalizedLang = language?.trim()?.takeIf { it.isNotEmpty() }?.lowercase() ?: "text"
    val syntheticFilePath = remember(normalizedLang) { syntheticFilePathForLanguage(normalizedLang) }
    val trimmedCode = remember(code) { code.trimEnd('\n') }
    val highlighted = remember(trimmedCode, normalizedLang, colors) {
        AndroidHighlightedCodeCache.getOrCompute(
            code = trimmedCode,
            language = normalizedLang,
            isDark = colors.isDark,
        ) {
            highlightCodeAnnotatedString(trimmedCode, normalizedLang, colors)
        }
    }

    var wrapLines by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1_500L)
            copied = false
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(style.radii.card),
        color = colors.surfaceCodeBlock,
        border = BorderStroke(1.dp, colors.cardBorder),
        shadowElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 36dp header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 36.dp)
                    .background(colors.surfaceElevated)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AntigravityFileIcon(
                    path = syntheticFilePath,
                    size = 15.dp,
                    container = AntigravityFileIconContainer.BARE,
                )
                Text(
                    text = normalizedLang,
                    style = style.typography.mono.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = CircleShape,
                    color = if (wrapLines) colors.tonalButtonBackground else colors.surfaceWell,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 26.dp)
                        .clickable(role = Role.Button) { wrapLines = !wrapLines },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WrapText,
                            contentDescription = tr("Wrap lines", "自动换行"),
                            tint = if (wrapLines) colors.inkReading else colors.inkSecondary,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = tr("Wrap", "换行"),
                            style = style.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = if (wrapLines) colors.inkReading else colors.inkSecondary,
                        )
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = colors.surfaceWell,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 26.dp)
                        .clickable(role = Role.Button) {
                            clipboard.setText(AnnotatedString(trimmedCode))
                            copied = true
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            contentDescription = tr("Copy code", "复制代码"),
                            tint = if (copied) colors.statusDone else colors.inkSecondary,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = if (copied) tr("Copied", "已复制") else tr("Copy", "复制"),
                            style = style.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = if (copied) colors.statusDone else colors.inkReading,
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = colors.subtleDivider)
            val codeModifier = if (wrapLines) {
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp)
            } else {
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 12.dp)
            }
            Box(modifier = codeModifier) {
                Text(
                    text = highlighted,
                    style = style.typography.mono.copy(
                        fontSize = 12.5.sp,
                        lineHeight = 19.sp,
                    ),
                    color = colors.inkReading,
                    softWrap = wrapLines,
                )
            }
        }
    }
}

/**
 * Board 084 — Semantic callout card (`NOTE` Ion Blue, `TIP` Emerald, `IMPORTANT` Violet,
 * `WARNING` Amber, `CAUTION` Coral) with 9% tint fill and 3dp left accent bar, or plain quote.
 */
@Composable
fun PocketIonMarkdownCalloutCard(
    alert: MarkdownAlertKind?,
    blocks: List<MarkdownBlock>,
    onLinkClick: (String, String?) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors

    if (alert != null) {
        val slot = when (alert) {
            MarkdownAlertKind.NOTE -> PocketIonAccentSlot.ION_BLUE
            MarkdownAlertKind.TIP -> PocketIonAccentSlot.EMERALD
            MarkdownAlertKind.IMPORTANT -> PocketIonAccentSlot.VIOLET
            MarkdownAlertKind.WARNING -> PocketIonAccentSlot.AMBER
            MarkdownAlertKind.CAUTION -> PocketIonAccentSlot.CORAL
        }
        val accent = slot.fillColor(colors)
        val accentText = slot.textColor(colors)
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = accent.copy(alpha = 0.09f),
            border = BorderStroke(1.dp, accent.copy(alpha = 0.22f)),
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        drawRoundRect(
                            color = accent,
                            topLeft = Offset.Zero,
                            size = Size(3.dp.toPx(), size.height),
                            cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
                        )
                    }
                    .padding(start = 14.dp, top = 11.dp, end = 12.dp, bottom = 11.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = alert.semanticIcon.toMaterialIcon(),
                        contentDescription = alert.displayTitle,
                        tint = accentText,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = alert.displayTitle,
                        style = style.typography.labelMedium.copy(fontSize = 13.sp),
                        color = accentText,
                    )
                }
                PocketIonMarkdownBlockList(
                    blocks = blocks,
                    onLinkClick = onLinkClick,
                    isBlockquote = true,
                )
            }
        }
    } else {
        val barColor = colors.inkMuted.copy(alpha = 0.55f)
        Box(
            modifier = modifier
                .fillMaxWidth()
                .drawBehind {
                    val inset = 2.dp.toPx()
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(0f, inset),
                        size = Size(3.dp.toPx(), (size.height - inset * 2f).coerceAtLeast(1f)),
                        cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
                    )
                }
                .padding(start = 13.dp, top = 2.dp, bottom = 2.dp),
        ) {
            PocketIonMarkdownBlockList(
                blocks = blocks,
                onLinkClick = onLinkClick,
                isBlockquote = true,
            )
        }
    }
}

/**
 * Board 084 — Display LaTeX math block with centered serif italic symbols and subtle scroll hint.
 */
@Composable
fun PocketIonMarkdownMathCard(
    latex: String,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val formatted = remember(latex) { formatReadableLatex(latex) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(style.radii.card),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.cardBorder),
        shadowElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = formatted,
                    style = style.typography.body.copy(
                        fontFamily = FontFamily.Serif,
                        fontStyle = FontStyle.Italic,
                        fontSize = 16.5.sp,
                        lineHeight = 24.sp,
                    ),
                    color = colors.inkReading,
                    textAlign = TextAlign.Center,
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = colors.subtleDivider)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Text(
                    text = tr("LaTeX · scroll if wider", "LaTeX · 可横向滑动"),
                    style = style.typography.bodySmall,
                    color = colors.inkMuted,
                )
            }
        }
    }
}

/**
 * Boards 081 & 157 — Spring-animated collapsible `<details>` disclosure card with rotating chevron
 * and trailing item count.
 */
@Composable
fun PocketIonMarkdownDetailsCard(
    block: MarkdownBlock.Details,
    onLinkClick: (String, String?) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    var expanded by remember(block.id) { mutableStateOf(block.isOpenByDefault) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = AntigravityMotion.Disclosure.chevronSpec(style.reducedMotion),
        label = "markdown-details-chevron",
    )
    val summaryText = remember(block.summary, colors, onLinkClick) {
        buildPocketIonInlineAnnotatedString(block.summary, colors, onLinkClick, 13.sp)
    }
    val lineCountHint = remember(block.blocks) { estimateMarkdownBlockLines(block.blocks) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(style.radii.card),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.cardBorder),
        shadowElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clickable(role = Role.Button) { expanded = !expanded }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) tr("Collapse", "收起") else tr("Expand", "展开"),
                    tint = colors.inkSecondary,
                    modifier = Modifier
                        .size(18.dp)
                        .rotate(chevronRotation),
                )
                val summaryInlineContent = if (summaryText.hasGitHubPrInlineIcons()) {
                    rememberGitHubPrInlineContent(iconTint = colors.inkSecondary, fontSizeSp = 14f)
                } else {
                    emptyMap()
                }
                Text(
                    text = summaryText,
                    style = style.typography.titleSmall.copy(fontSize = 14.sp),
                    color = colors.inkReading,
                    inlineContent = summaryInlineContent,
                    modifier = Modifier.weight(1f),
                )
                if (lineCountHint > 0) {
                    Text(
                        text = tr("$lineCountHint lines", "$lineCountHint 行"),
                        style = style.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = colors.inkMuted,
                    )
                }
            }
            AnimatedVisibility(
                visible = expanded && block.blocks.isNotEmpty(),
                enter = AntigravityMotion.Disclosure.expandEnterTransition(style.profile, style.reducedMotion),
                exit = AntigravityMotion.Disclosure.collapseExitTransition(style.reducedMotion),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(thickness = 0.5.dp, color = colors.subtleDivider)
                    Box(modifier = Modifier.padding(14.dp)) {
                        PocketIonMarkdownBlockList(
                            blocks = block.blocks,
                            onLinkClick = onLinkClick,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Board 085 — HorizontalPager carousel card with `"Carousel · N"` header, `"i / N"` counter,
 * and 6dp centered pager dots.
 */
@Composable
fun PocketIonMarkdownCarouselCard(
    slides: List<List<MarkdownBlock>>,
    onLinkClick: (String, String?) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    if (slides.isEmpty()) return
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val pagerState = rememberPagerState(pageCount = { slides.size })

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(style.radii.card),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.cardBorder),
        shadowElevation = 0.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = tr("Carousel · ${slides.size}", "轮播 · ${slides.size}"),
                    style = style.typography.labelMedium,
                    color = colors.inkSecondary,
                )
                Text(
                    text = "${pagerState.currentPage + 1} / ${slides.size}",
                    style = style.typography.mono.copy(fontSize = 11.5.sp, fontFeatureSettings = "tnum"),
                    color = colors.inkMuted,
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = colors.subtleDivider)
            HorizontalPager(
                state = pagerState,
                contentPadding = PaddingValues(14.dp),
                pageSpacing = 12.dp,
                modifier = Modifier.fillMaxWidth(),
            ) { page ->
                PocketIonMarkdownBlockList(
                    blocks = slides[page],
                    onLinkClick = onLinkClick,
                )
            }
            if (slides.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(slides.size) { index ->
                        val active = index == pagerState.currentPage
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (active) colors.inkReading else colors.inkMuted.copy(alpha = 0.35f),
                                ),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Board 085 — Cyan plugin card with 40×40dp leading icon box and Desktop info modal on `"Open"`.
 */
@Composable
fun PocketIonMarkdownPluginCard(
    catalogId: String,
    title: String?,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    var showDesktopDialog by remember { mutableStateOf(false) }
    val displayTitle = title?.takeIf { it.isNotBlank() } ?: catalogId

    if (showDesktopDialog) {
        PocketIonModalDialog(
            title = tr("Manage plugins on Desktop", "在电脑端管理插件"),
            onDismiss = { showDesktopDialog = false },
            icon = Icons.Rounded.Extension,
            iconSlot = PocketIonAccentSlot.CYAN,
            actions = {
                PocketIonPrimaryButton(
                    text = tr("Got it", "知道了"),
                    onClick = { showDesktopDialog = false },
                    size = PocketIonButtonSize.SMALL_40,
                )
            },
        ) {
            Text(
                text = tr(
                    "Plugins ($displayTitle) are installed and managed in Antigravity Desktop. Open this conversation on your paired machine to install or configure it.",
                    "插件（$displayTitle）需在电脑端 Antigravity 中安装与管理，请在已配对主机上打开此对话进行配置。",
                ),
                style = style.typography.secondary,
                color = colors.inkSecondary,
            )
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(style.radii.card),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.cardBorder),
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PocketIonLeadingIconBox(
                icon = Icons.Rounded.Extension,
                slot = PocketIonAccentSlot.CYAN,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayTitle,
                    style = style.typography.titleSmall,
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = catalogId,
                    style = style.typography.mono.copy(fontSize = 11.5.sp),
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(
                shape = CircleShape,
                color = colors.surfaceWell,
                border = BorderStroke(1.dp, colors.cardBorder),
                modifier = Modifier
                    .defaultMinSize(minHeight = 32.dp)
                    .clickable(role = Role.Button) { showDesktopDialog = true },
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = tr("Open", "打开"),
                        style = style.typography.labelMedium,
                        color = colors.inkReading,
                    )
                }
            }
        }
    }
}

/**
 * Board 084 — Footnotes section with top divider and Ion Blue superscript numbers.
 */
@Composable
fun PocketIonMarkdownFootnoteSection(
    block: MarkdownBlock.FootnoteSection,
    onLinkClick: (String, String?) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val accentBlue = PocketIonAccentSlot.ION_BLUE.textColor(colors)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        HorizontalDivider(thickness = 0.5.dp, color = colors.subtleDivider)
        block.items.forEach { item ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = item.label,
                    style = style.typography.bodySmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = accentBlue,
                )
                val annotated = remember(item.inlines, colors, onLinkClick) {
                    buildPocketIonInlineAnnotatedString(item.inlines, colors, onLinkClick, 11.5.sp)
                }
                val footnoteInlineContent = if (annotated.hasGitHubPrInlineIcons()) {
                    rememberGitHubPrInlineContent(iconTint = colors.inkSecondary, fontSizeSp = 12.5f)
                } else {
                    emptyMap()
                }
                Text(
                    text = annotated,
                    style = style.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
                    color = colors.inkSecondary,
                    inlineContent = footnoteInlineContent,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

internal const val GITHUB_PR_INLINE_ICON_ID: String = "github-pr-link-icon"
private const val INLINE_CONTENT_ANNOTATION_TAG: String = "androidx.compose.foundation.text.inlineContent"

private fun githubPrInlineIconPlaceholder(fontSizeSp: Float): Placeholder = Placeholder(
    width = (fontSizeSp * 1.0f).coerceAtLeast(12f).sp,
    height = (fontSizeSp * 0.88f).coerceAtLeast(11f).sp,
    placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter,
)

private fun AnnotatedString.hasGitHubPrInlineIcons(): Boolean =
    getStringAnnotations(tag = INLINE_CONTENT_ANNOTATION_TAG, start = 0, end = length)
        .any { it.item == GITHUB_PR_INLINE_ICON_ID }

private fun AnnotatedString.githubPrIconPlaceholderRanges(
    placeholder: Placeholder,
): List<AnnotatedString.Range<Placeholder>> =
    getStringAnnotations(tag = INLINE_CONTENT_ANNOTATION_TAG, start = 0, end = length)
        .mapNotNull { range ->
            if (range.item == GITHUB_PR_INLINE_ICON_ID) {
                AnnotatedString.Range(placeholder, range.start, range.end)
            } else {
                null
            }
        }

@Composable
private fun rememberGitHubPrInlineContent(
    iconTint: Color,
    fontSizeSp: Float,
): Map<String, InlineTextContent> = remember(iconTint, fontSizeSp) {
    mapOf(
        GITHUB_PR_INLINE_ICON_ID to InlineTextContent(
            placeholder = githubPrInlineIconPlaceholder(fontSizeSp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(end = 2.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val strokePx = 1.25.dp.toPx()
                    val stroke = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val radius = (minOf(w, h) * 0.145f).coerceAtLeast(1.4.dp.toPx())
                    val leftX = w * 0.27f
                    val rightX = w * 0.75f
                    val topY = h * 0.24f
                    val bottomY = h * 0.76f

                    drawCircle(color = iconTint, radius = radius, center = Offset(leftX, topY), style = stroke)
                    drawCircle(color = iconTint, radius = radius, center = Offset(leftX, bottomY), style = stroke)
                    drawLine(
                        color = iconTint,
                        start = Offset(leftX, topY + radius),
                        end = Offset(leftX, bottomY - radius),
                        strokeWidth = strokePx,
                        cap = StrokeCap.Round,
                    )

                    drawCircle(color = iconTint, radius = radius, center = Offset(rightX, bottomY), style = stroke)
                    val branchPath = Path().apply {
                        moveTo(rightX, bottomY - radius)
                        lineTo(rightX, h * 0.38f)
                        quadraticTo(rightX, topY, w * 0.60f, topY)
                        lineTo(w * 0.50f, topY)
                    }
                    drawPath(path = branchPath, color = iconTint, style = stroke)

                    val arrowPath = Path().apply {
                        moveTo(w * 0.60f, h * 0.14f)
                        lineTo(w * 0.49f, topY)
                        lineTo(w * 0.60f, h * 0.34f)
                    }
                    drawPath(path = arrowPath, color = iconTint, style = stroke)
                }
            }
        },
    )
}

private fun pocketIonScaledInlineCodeSize(style: TextStyle): TextUnit {
    val baseSp = if (style.fontSize.isSpecified) style.fontSize.value else 15f
    return (baseSp - 1.5f).coerceAtLeast(11.5f).sp
}

private fun buildPocketIonInlineAnnotatedString(
    inlines: List<MarkdownInline>,
    colors: AntigravityExtendedColors,
    onLinkClick: (String, String?) -> Unit,
    codeFontSize: TextUnit,
): AnnotatedString = buildAnnotatedString {
    val linkColor = PocketIonAccentSlot.ION_BLUE.textColor(colors)

    fun appendInlines(nodes: List<MarkdownInline>) {
        for (node in nodes) {
            when (node) {
                is MarkdownInline.Text -> append(node.value)
                MarkdownInline.SoftBreak -> append("\n")
                is MarkdownInline.Code -> {
                    pushStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = codeFontSize,
                            color = colors.inkInlineCode,
                            background = colors.surfaceWell,
                        ),
                    )
                    append(" ${node.value} ")
                    pop()
                }
                is MarkdownInline.Strong -> {
                    pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold))
                    appendInlines(node.children)
                    pop()
                }
                is MarkdownInline.Emphasis -> {
                    pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                    appendInlines(node.children)
                    pop()
                }
                is MarkdownInline.Strikethrough -> {
                    pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = colors.inkMuted))
                    appendInlines(node.children)
                    pop()
                }
                is MarkdownInline.Underline -> {
                    pushStyle(SpanStyle(textDecoration = TextDecoration.Underline))
                    appendInlines(node.children)
                    pop()
                }
                is MarkdownInline.Highlight -> {
                    pushStyle(
                        SpanStyle(
                            background = PocketIonAccentSlot.AMBER.fillColor(colors).copy(alpha = 0.22f),
                            color = colors.inkReading,
                        ),
                    )
                    appendInlines(node.children)
                    pop()
                }
                is MarkdownInline.Superscript -> {
                    pushStyle(SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = 11.sp))
                    append(node.value)
                    pop()
                }
                is MarkdownInline.SubscriptText -> {
                    pushStyle(SpanStyle(baselineShift = BaselineShift.Subscript, fontSize = 11.sp))
                    append(node.value)
                    pop()
                }
                is MarkdownInline.KeyboardKey -> {
                    pushStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = codeFontSize,
                            fontWeight = FontWeight.Medium,
                            color = colors.inkReading,
                            background = colors.tonalButtonBackground,
                        ),
                    )
                    append(" ${node.value} ")
                    pop()
                }
                is MarkdownInline.Link -> {
                    val plainLabel = node.plainText.ifBlank { node.destination }
                    val linkKind = dev.antigravity.shared.markdown.MarkdownLinkKind.detect(node.destination)
                    if (AntigravityMarkdownParser.isGitHubPullRequestUrl(node.destination)) {
                        appendInlineContent(
                            id = GITHUB_PR_INLINE_ICON_ID,
                            alternateText = "\u2060",
                        )
                    }
                    pushLink(
                        LinkAnnotation.Clickable(
                            tag = node.destination,
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = linkColor,
                                    fontWeight = if (linkKind.isSpecialPill) FontWeight.Medium else null,
                                    textDecoration = if (linkKind.isSpecialPill) TextDecoration.None else TextDecoration.Underline,
                                ),
                            ),
                            linkInteractionListener = { onLinkClick(node.destination, plainLabel) },
                        ),
                    )
                    appendInlines(node.label)
                    pop()
                }
                is MarkdownInline.InlineMath -> {
                    pushStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Serif,
                            fontStyle = FontStyle.Italic,
                            color = colors.inkReading,
                        ),
                    )
                    append(formatReadableLatex(node.latex))
                    pop()
                }
                is MarkdownInline.InlineImage -> {
                    pushStyle(SpanStyle(color = linkColor, fontWeight = FontWeight.Medium))
                    append(node.alt.ifBlank { node.src })
                    pop()
                }
                is MarkdownInline.FootnoteRef -> {
                    pushStyle(
                        SpanStyle(
                            baselineShift = BaselineShift.Superscript,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = linkColor,
                        ),
                    )
                    append(node.label)
                    pop()
                }
                is MarkdownInline.ChatMention -> {
                    pushStyle(
                        SpanStyle(
                            fontWeight = FontWeight.SemiBold,
                            color = colors.accentPeriwinkle,
                        ),
                    )
                    append(node.plainText)
                    pop()
                }
            }
        }
    }

    appendInlines(inlines)
}

private fun MarkdownTableAlignment?.toComposeTextAlign(defaultNumericRight: Boolean): TextAlign = when (this) {
    MarkdownTableAlignment.CENTER -> TextAlign.Center
    MarkdownTableAlignment.TRAILING -> TextAlign.End
    MarkdownTableAlignment.LEADING -> if (defaultNumericRight) TextAlign.End else TextAlign.Start
    null -> if (defaultNumericRight) TextAlign.End else TextAlign.Start
}

private val TABULAR_METRIC_REGEX = Regex("""^[+\-~≈<>]?\d[\d.,:_/%a-zA-Z]*(\s*(ms|s|us|ns|KB|MB|GB|TB|B|px|dp|pt|%|x|fps|Hz))?$""")

private fun isTabularMetricCell(value: String): Boolean = TABULAR_METRIC_REGEX.matches(value)

private fun measureAnnotatedWidthPx(
    textMeasurer: androidx.compose.ui.text.TextMeasurer,
    text: AnnotatedString,
    style: TextStyle,
    placeholders: List<AnnotatedString.Range<Placeholder>> = emptyList(),
): Float {
    val result = textMeasurer.measure(
        text = text,
        style = style,
        placeholders = placeholders,
        softWrap = false,
        constraints = Constraints(maxWidth = 10_000),
    )
    var widest = 0f
    for (line in 0 until result.lineCount) {
        val w = result.getLineRight(line) - result.getLineLeft(line)
        if (w > widest) widest = w
    }
    return widest.coerceAtLeast(result.size.width.toFloat())
}

private fun syntheticFilePathForLanguage(lang: String): String = when (lang) {
    "kotlin", "kt", "kts" -> "snippet.kt"
    "swift" -> "snippet.swift"
    "typescript", "ts", "tsx" -> "snippet.ts"
    "javascript", "js", "jsx" -> "snippet.js"
    "python", "py" -> "snippet.py"
    "rust", "rs" -> "snippet.rs"
    "go", "golang" -> "snippet.go"
    "java" -> "snippet.java"
    "json", "jsonc" -> "snippet.json"
    "yaml", "yml" -> "snippet.yaml"
    "toml" -> "snippet.toml"
    "html", "xml", "svg" -> "snippet.html"
    "css", "scss" -> "snippet.css"
    "bash", "sh", "zsh", "shell" -> "snippet.sh"
    "sql" -> "snippet.sql"
    "dockerfile", "docker" -> "Dockerfile"
    "markdown", "md" -> "snippet.md"
    else -> "snippet.txt"
}

private val CODE_KEYWORDS = setOf(
    "fun", "val", "var", "class", "object", "interface", "sealed", "data", "return", "if", "else", "when",
    "for", "while", "suspend", "private", "public", "internal", "override", "import", "package", "try", "catch",
    "func", "let", "struct", "enum", "protocol", "async", "await", "guard", "actor", "def", "from", "class",
    "const", "export", "default", "function", "type", "true", "false", "null", "nil", "SELECT", "FROM", "WHERE",
)

private val CODE_TOKEN_REGEX = Regex("""(//[^\n]*|#[^\n]*|"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|\b\d+(?:\.\d+)?\b|\b[A-Za-z_][A-Za-z0-9_]*\b)""")

private fun highlightCodeAnnotatedString(
    code: String,
    language: String,
    colors: AntigravityExtendedColors,
): AnnotatedString = buildAnnotatedString {
    append(code)
    val allowHashComment = language in setOf("python", "py", "bash", "sh", "zsh", "shell", "yaml", "yml", "toml", "dockerfile", "docker")
    for (match in CODE_TOKEN_REGEX.findAll(code)) {
        val token = match.value
        val range = match.range
        val color: Color? = when {
            token.startsWith("//") -> colors.syntaxComment
            token.startsWith("#") && allowHashComment -> colors.syntaxComment
            token.startsWith("\"") || token.startsWith("'") -> colors.syntaxString
            token.first().isDigit() -> colors.syntaxNumber
            token in CODE_KEYWORDS -> colors.syntaxKeyword
            else -> null
        }
        if (color != null) {
            addStyle(SpanStyle(color = color), range.first, range.last + 1)
        }
    }
}

private fun formatReadableLatex(raw: String): String {
    var out = raw.trim()
    val replacements = listOf(
        "\\sum" to "∑",
        "\\prod" to "∏",
        "\\int" to "∫",
        "\\infty" to "∞",
        "\\alpha" to "α",
        "\\beta" to "β",
        "\\gamma" to "γ",
        "\\delta" to "δ",
        "\\Delta" to "Δ",
        "\\lambda" to "λ",
        "\\mu" to "μ",
        "\\pi" to "π",
        "\\sigma" to "σ",
        "\\theta" to "θ",
        "\\omega" to "ω",
        "\\le" to "≤",
        "\\leq" to "≤",
        "\\ge" to "≥",
        "\\geq" to "≥",
        "\\neq" to "≠",
        "\\approx" to "≈",
        "\\times" to "×",
        "\\cdot" to "·",
        "\\pm" to "±",
        "\\rightarrow" to "→",
        "\\to" to "→",
        "\\leftarrow" to "←",
        "\\sqrt" to "√",
    )
    for ((cmd, symbol) in replacements) {
        out = out.replace(cmd, symbol)
    }
    return out
}

private fun estimateMarkdownBlockLines(blocks: List<MarkdownBlock>): Int =
    blocks.sumOf { block ->
        when (block) {
            is MarkdownBlock.CodeBlock -> block.code.lines().size
            is MarkdownBlock.Table -> block.rows.size + 1
            is MarkdownBlock.Details -> estimateMarkdownBlockLines(block.blocks) + 1
            is MarkdownBlock.Blockquote -> estimateMarkdownBlockLines(block.blocks)
            else -> 1
        }
    }

@Composable
internal fun PocketIonMarkdownCredentialCard(
    card: MarkdownBlock.CredentialCard,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val displayTitle = card.label?.takeIf { it.isNotBlank() }
        ?: card.envVar?.takeIf { it.isNotBlank() }
        ?: card.pluginId?.takeIf { it.isNotBlank() }
        ?: card.kind
    val metadataRows = remember(card) {
        buildList {
            card.envVar?.takeIf { it.isNotBlank() }?.let { add("ENV" to it) }
            card.pluginId?.takeIf { it.isNotBlank() }?.let { add("Plugin" to it) }
            card.allowedHosts?.takeIf { it.isNotBlank() }?.let { add("Hosts" to it) }
            card.headerName?.takeIf { it.isNotBlank() }?.let { header ->
                val formatted = card.headerPrefix?.takeIf { it.isNotBlank() }?.let { "$it $header" } ?: header
                add("Header" to formatted)
            }
            card.location?.takeIf { it.isNotBlank() }?.let { add("Location" to it) }
            card.projectId?.takeIf { it.isNotBlank() }?.let { add("Project" to it) }
        }
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(style.radii.card),
        color = colors.surfaceCard,
        border = BorderStroke(1.dp, colors.cardBorder),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AntigravityIconBadge(
                    icon = Icons.Rounded.Lock,
                    tone = AntigravityIconTone.AMBER,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.inkReading,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = card.kind.uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = colors.inkSecondary,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = colors.surfaceWell,
                ) {
                    Text(
                        text = "Read-only",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.inkSecondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            card.reason?.takeIf { it.isNotBlank() }?.let { reason ->
                Text(
                    text = reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.inkSecondary,
                )
            }
            if (metadataRows.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    metadataRows.forEach { (key, value) ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = key,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.inkMuted,
                            )
                            Text(
                                text = value,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = colors.inkReading,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
