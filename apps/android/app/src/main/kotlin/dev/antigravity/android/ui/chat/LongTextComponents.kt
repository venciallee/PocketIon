package dev.antigravity.android.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.antigravity.android.core.ui.components.LocalPocketIonToast
import dev.antigravity.android.core.ui.components.MarkdownContentView
import dev.antigravity.android.core.ui.components.PocketIonFrameButton
import dev.antigravity.android.core.ui.components.PocketIonFrameCopyButton
import dev.antigravity.android.core.ui.components.PocketIonFullScreenFrame
import dev.antigravity.android.core.ui.components.roomAboveHeading
import dev.antigravity.android.core.ui.components.shareText
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.shared.model.LongText
import dev.antigravity.shared.model.LongTextCard
import dev.antigravity.shared.model.LongTextLayout
import dev.antigravity.shared.model.TopBarPolicy
import dev.antigravity.shared.model.UeWords
import kotlin.math.max

/**
 * Computes the device's long-text line limit once from portrait full screen height
 * (`portraitScreenHeight * 0.382`) at default typography scale so keyboard show/hide,
 * rotation, split-screen, or font-scale changes never cause cards to flicker into bubbles.
 */
object LongTextDeviceThreshold {
    @Volatile
    private var cachedLimit: Int? = null

    fun resolve(portraitScreenHeightDp: Double): Int {
        cachedLimit?.let { return it }
        val computed = LongText.lineLimit(
            portraitScreenHeight = portraitScreenHeightDp,
            linePitch = LongText.ANDROID_LINE_PITCH,
        )
        cachedLimit = computed
        return computed
    }

    @Composable
    fun rememberLimit(): Int {
        cachedLimit?.let { return it }
        val config = LocalConfiguration.current
        val portraitHeightDp = max(config.screenHeightDp, config.screenWidthDp).toDouble()
        return remember { resolve(portraitHeightDp) }
    }
}

/**
 * Presentation payload hoisted to [CascadeChatScreen] so long-text reading pages are never
 * presented from inside scrolling [LazyColumn] items and never perturb chat scroll position.
 */
data class LongTextViewerPresentation(
    val sourceId: String,
    val card: LongTextCard,
    /** Where the tapped card is: the page grows out of it. */
    val sourceBoundsInRoot: Rect? = null,
)

val LocalOpenLongTextViewer = staticCompositionLocalOf<((LongTextViewerPresentation) -> Unit)?> { null }

internal val LongTextCardShape = RoundedCornerShape(
    topStart = 20.dp,
    topEnd = 20.dp,
    bottomEnd = 4.dp,
    bottomStart = 20.dp,
)

/**
 * Compact right-aligned card shown in the conversation timeline for long user messages.
 * Never lays out the full body text inside the card.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LongTextMessageCard(
    card: LongTextCard,
    sourceId: String,
    modifier: Modifier = Modifier,
    alpha: Float = 1f,
    borderOverride: BorderStroke? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: (Rect?) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val isChinese = lang.isChinese

    var boundsInRoot by remember(sourceId) { mutableStateOf<Rect?>(null) }

    val sizeLabel = remember(card.size, isChinese) { card.size.formatted(isChinese = isChinese) }
    val subtitleText = remember(card.size, isChinese) { card.size.subtitle(isChinese = isChinese) }
    val a11yDescription = remember(card.title, sizeLabel, isChinese) {
        if (isChinese) {
            "${card.title}。文本，$sizeLabel。"
        } else {
            "${card.title}. Text, $sizeLabel."
        }
    }
    val clickActionLabel = if (isChinese) "打开文本" else "Opens the text"
    Surface(
        shape = LongTextCardShape,
        color = colors.surfaceBubble,
        border = borderOverride,
        modifier = modifier
            .alpha(alpha)
            .widthIn(max = 264.dp)
            .onGloballyPositioned { coords -> boundsInRoot = coords.boundsInRoot() }
            .clip(LongTextCardShape)
            .combinedClickable(
                onClick = { onClick(boundsInRoot) },
                onLongClick = onLongClick,
            )
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = a11yDescription
                onClick(label = clickActionLabel) {
                    onClick(boundsInRoot)
                    true
                }
            }
            .testTag("card-long-text-$sourceId"),
    ) {
        val cardStyle = LocalPocketIonStyle.current
        val spacing = cardStyle.spacing
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = spacing.s12, end = spacing.s16, top = spacing.s12, bottom = spacing.s12),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s12),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(cardStyle.radii.androidIconBox))
                    .background(colors.inkReading.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Description,
                    contentDescription = null,
                    tint = colors.inkReading,
                    modifier = Modifier.size(20.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(spacing.s2),
            ) {
                Text(
                    text = card.title,
                    style = cardStyle.typography.titleMedium.copy(
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = colors.inkReading,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitleText,
                    style = cardStyle.typography.bodyMedium,
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Icon(
                imageVector = LineGlyphs.ChevronRight,
                contentDescription = null,
                tint = colors.inkMuted,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}

/** Between two parts of a long Markdown text. */
private val BetweenParts = 12.dp

internal object LongTextViewerChunker {
    const val DEFAULT_CHUNK_LINES = 50

    data class TextChunk(
        val id: Int,
        val text: String,
    ) {
        val startsWithHeading: Boolean get() = heading.containsMatchIn(text)
    }

    private val heading = Regex("""^\s*#{1,6} """)

    private val markdownLinkRegex = Regex("""\[([^\]]+)]\(([^)\s]+)\)""")

    fun lineChunks(text: String, linesPerChunk: Int = DEFAULT_CHUNK_LINES): List<TextChunk> {
        if (text.isEmpty()) return emptyList()
        val limit = max(1, linesPerChunk)
        val lines = text.split('\n')
        val chunks = ArrayList<TextChunk>((lines.size + limit - 1) / limit)
        var start = 0
        var idx = 0
        while (start < lines.size) {
            val end = minOf(start + limit, lines.size)
            chunks.add(TextChunk(id = idx, text = lines.subList(start, end).joinToString("\n")))
            start = end
            idx++
        }
        return chunks
    }

    fun markdownBlocks(text: String, maxLinesPerBlock: Int = DEFAULT_CHUNK_LINES): List<TextChunk> {
        if (text.isEmpty()) return emptyList()
        val sanitized = sanitizeMarkdownFileLinks(text)
        val lines = sanitized.split('\n')
        val blocks = ArrayList<TextChunk>()
        val current = ArrayList<String>()
        var inFence = false
        var blockIndex = 0

        fun flush() {
            if (current.isEmpty()) return
            val joined = current.joinToString("\n")
            if (joined.isNotBlank()) {
                blocks.add(TextChunk(id = blockIndex++, text = joined))
            }
            current.clear()
        }

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("```")) {
                if (!inFence && current.size >= maxLinesPerBlock / 2) {
                    flush()
                }
                inFence = !inFence
                current.add(line)
                continue
            }
            if (!inFence && trimmed.isEmpty() && current.size >= 8) {
                flush()
                continue
            }
            current.add(line)
            if (!inFence && current.size >= maxLinesPerBlock) {
                flush()
            }
        }
        flush()
        return blocks
    }

    /** Rewrites local file links so only the file name (never the full path) is displayed. */
    fun sanitizeMarkdownFileLinks(text: String): String {
        if (!text.contains("](")) return text
        return markdownLinkRegex.replace(text) { match ->
            val label = match.groupValues[1]
            val url = match.groupValues[2]
            val lower = url.lowercase()
            val isFileTarget = lower.startsWith("file://") ||
                url.startsWith("/") ||
                (!lower.startsWith("http://") &&
                    !lower.startsWith("https://") &&
                    !lower.startsWith("mailto:") &&
                    url.contains('/'))
            if (!isFileTarget) {
                match.value
            } else {
                val fileName = extractFileName(url) ?: extractFileName(label) ?: label
                "`$fileName`"
            }
        }
    }

    private fun extractFileName(raw: String): String? {
        var cleaned = raw.trim()
        if (cleaned.lowercase().startsWith("file://")) {
            cleaned = cleaned.substring("file://".length)
        }
        cleaned = cleaned.substringBefore('#').substringBefore('?')
        val last = cleaned.substringAfterLast('/').trim()
        return last.takeIf { it.isNotEmpty() }
    }
}

/** A long message to read, full screen. The conversation behind it stays where it was. */
@Composable
fun LongTextViewerOverlay(
    presentation: LongTextViewerPresentation,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onEdit: (() -> Unit)? = null,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val lang = LocalAppLanguage.current
    val context = LocalContext.current
    val toast = LocalPocketIonToast.current

    val card = presentation.card

    val chunks = remember(card.text, card.layout) {
        when (card.layout) {
            LongTextLayout.MARKDOWN -> LongTextViewerChunker.markdownBlocks(card.text)
            LongTextLayout.MONO, LongTextLayout.PROSE -> LongTextViewerChunker.lineChunks(card.text)
        }
    }
    val subtitle = remember(card.size, lang.isChinese) {
        card.size.subtitle(isChinese = lang.isChinese)
    }

    fun copyExactText() {
        val mgr = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        mgr?.setPrimaryClip(ClipData.newPlainText(card.title, card.text))
    }

    fun shareExactText() = toast.attempt(whatEn = "share this text", whatZh = "分享这段文本") {
        shareText(context, card.text, chooserTitle = card.title, subject = card.title)
    }

    PocketIonFullScreenFrame(
        title = card.title,
        subtitle = subtitle,
        onClose = onDismiss,
        closeTag = "btn-long-text-close",
        containerTag = "sheet-long-text-viewer",
        onShare = ::shareExactText,
        shareTag = "btn-long-text-share",
        sourceBoundsInRoot = presentation.sourceBoundsInRoot,
        modifier = modifier,
        bottomBar = {
            if (onEdit != null) {
                PocketIonFrameButton(
                    icon = LineGlyphs.Edit,
                    label = UeWords.edit(lang),
                    onClick = {
                        onDismiss()
                        onEdit()
                    },
                    modifier = Modifier.testTag("btn-long-text-edit"),
                )
            }
            PocketIonFrameCopyButton(
                onCopy = ::copyExactText,
                modifier = Modifier.testTag("btn-long-text-copy"),
            )
        },
    ) { innerPadding ->
        SelectionContainer {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .testTag("long-text-viewer-list"),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = TopBarPolicy.contentTop().dp,
                    bottom = 12.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(
                    if (card.layout == LongTextLayout.MARKDOWN) BetweenParts else 0.dp,
                ),
            ) {
                items(items = chunks, key = { it.id }) { chunk ->
                    when (card.layout) {
                        LongTextLayout.MARKDOWN -> {
                            // A part that starts with a heading has the room above it that a heading has inside a part.
                            val above = if (chunk.id > 0 && chunk.startsWithHeading) style.roomAboveHeading - BetweenParts else 0.dp
                            MarkdownContentView(
                                markdown = chunk.text,
                                modifier = Modifier.fillMaxWidth().padding(top = above),
                            )
                        }

                        LongTextLayout.MONO -> {
                            Text(
                                text = chunk.text,
                                style = style.typography.mono14,
                                color = colors.inkReading,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        LongTextLayout.PROSE -> {
                            Text(
                                text = chunk.text,
                                style = style.typography.bodyLarge,
                                color = colors.inkReading,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}
