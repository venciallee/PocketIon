package dev.antigravity.android.core.ui.components

import android.content.Context
import android.content.Intent
import android.graphics.pdf.PdfRenderer
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import android.text.format.Formatter
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import dev.antigravity.android.core.ui.icons.ReplyGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.markdown.AntigravityMarkdownParser
import dev.antigravity.shared.markdown.InlineEmbedHeightMetrics
import dev.antigravity.shared.markdown.InlineEmbedSizingPolicy
import dev.antigravity.shared.markdown.MarkdownBlock
import dev.antigravity.shared.markdown.MarkdownDesktopOnlyLinkKind
import dev.antigravity.shared.markdown.MarkdownEmbedKind
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.DesignArtifactDetector
import dev.antigravity.shared.model.EmbedFileCategory
import dev.antigravity.shared.model.EmbedResourceSource
import dev.antigravity.shared.model.EmbedSignInException
import dev.antigravity.shared.model.FileTypeIconKind
import dev.antigravity.shared.model.FileTypeIconResolver
import dev.antigravity.shared.model.ResolvedEmbedResource
import dev.antigravity.shared.model.TopBarPolicy
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import java.io.File
import java.text.NumberFormat
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * What an agent puts into a reply with `<agent-embed>` (`v2-ds-chat-render`, Android): the thing itself. A page is live
 * and as tall as it is, a video is a picture with Play on it, a sound is one row, and a file is a row that opens.
 */

private val DIAGRAM_LOADING_HEIGHT = 220.dp

/** Callback for launching Sync to NotebookLM pre-scoped to a single artifact URI from any artifact viewer. */
val LocalNotebookLmArtifactSyncHandler = androidx.compose.runtime.staticCompositionLocalOf<((String) -> Unit)?> { null }

/** The caption under a page or a video, and the line with Expand: a loading surface is as tall as both parts. */
private val CAPTION_LINE = 24.dp
private val EXPAND_LINE = 40.dp

// region Loading

/** One file or page of a reply: asked for once, and again only when someone taps Retry. */
@Stable
private class EmbedLoad(initial: ResolvedEmbedResource?) {
    var resource by mutableStateOf(initial)
    var didTry by mutableStateOf(initial != null)

    /** Set if the sign-in was the reason why there is nothing. */
    var refusal by mutableStateOf<EmbedSignInException?>(null)
    var attempt by mutableIntStateOf(0)
        private set

    val isWaiting: Boolean get() = resource == null && !didTry

    fun retry() {
        didTry = false
        attempt += 1
    }
}

@Composable
private fun rememberEmbedLoad(
    src: String,
    isStreamingIncomplete: Boolean = false,
    initial: ResolvedEmbedResource? = null,
): EmbedLoad {
    val resolver = LocalEmbedResourceResolver.current
    val load = remember(src, initial) { EmbedLoad(initial) }
    LaunchedEffect(load, isStreamingIncomplete, load.attempt) {
        if (isStreamingIncomplete) return@LaunchedEffect
        if (load.attempt == 0 && load.resource != null) return@LaunchedEffect
        val lower = src.trimStart().take(8).lowercase()
        load.refusal = null
        val found = when {
            src.isBlank() -> null
            resolver != null -> try {
                resolver(src)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (refused: EmbedSignInException) {
                load.refusal = refused
                null
            } catch (_: Exception) {
                null
            }
            lower.startsWith("data:") -> ResolvedEmbedResource.decodeDataUri(src)
            lower.startsWith("https://") || lower.startsWith("http://") -> ResolvedEmbedResource(
                uri = src,
                normalizedPath = src,
                mimeType = ResolvedEmbedResource.inferredMimeType(src),
                source = EmbedResourceSource.DIRECT_NETWORK,
            )
            else -> null
        }
        if (found != null) load.resource = found
        load.didTry = true
    }
    return load
}

// endregion

// region Names

private fun isWebAddress(src: String): Boolean {
    val start = src.trimStart().take(8).lowercase()
    return start.startsWith("http://") || start.startsWith("https://")
}

private fun hasNoFileName(src: String): Boolean =
    isWebAddress(src) || src.trimStart().startsWith("data:", ignoreCase = true)

/** `report.html`. An address and data have no file name, so there it is their title. */
internal fun embedName(src: String, explicitTitle: String?): String {
    val title = AntigravityMarkdownParser.humanReadableEmbedTitle(src, explicitTitle)
    if (hasNoFileName(src)) return title
    return ResolvedEmbedResource.fileName(src).ifBlank { title }
}

/** What a file is, in the words people use: "Go", "PDF", "Word". */
internal fun embedTypeName(src: String, language: AppLanguage): String {
    val path = ResolvedEmbedResource.normalizePath(src)
    val extension = path.substringAfterLast('/').substringAfterLast('.', missingDelimiterValue = "").lowercase()
    when (extension) {
        "pdf" -> return "PDF"
        "doc", "docx", "rtf" -> return "Word"
        "xls", "xlsx" -> return "Excel"
        "ppt", "pptx" -> return "PowerPoint"
        "pages" -> return "Pages"
        "numbers" -> return "Numbers"
        "svg" -> return "SVG"
    }
    val kind = FileTypeIconResolver.resolve(path, isDirectory = false)
    return when {
        kind != FileTypeIconKind.GENERIC -> kind.accessibleLabel
        extension.isEmpty() -> language.t("File", "文件")
        else -> extension.uppercase()
    }
}

/** A row of Android's own file list. Known from the name, before anything is loaded. */
internal fun isEmbedFileRow(src: String, title: String?, kind: MarkdownEmbedKind): Boolean = when (kind) {
    MarkdownEmbedKind.PDF, MarkdownEmbedKind.DOCUMENT, MarkdownEmbedKind.MARKDOWN, MarkdownEmbedKind.GENERIC ->
        !src.trimStart().take(8).lowercase().let { it.startsWith("http://") || it.startsWith("https://") } &&
            ResolvedEmbedResource.fileCategory(src) != EmbedFileCategory.MERMAID &&
            MarkdownDesktopOnlyLinkKind.detect(src, title) == null
    MarkdownEmbedKind.HTML_WIDGET, MarkdownEmbedKind.IMAGE, MarkdownEmbedKind.SVG, MarkdownEmbedKind.VIDEO,
    MarkdownEmbedKind.AUDIO, MarkdownEmbedKind.WEB_URL, MarkdownEmbedKind.SIDECAR,
    -> false
}

// endregion

// region Files

/** The second line of a file: "Go · 1,840 lines". */
internal sealed interface EmbedFileDetail {
    data class Lines(val count: Int, val hasMore: Boolean) : EmbedFileDetail
    data class Pages(val count: Int) : EmbedFileDetail
    data class Bytes(val count: Long) : EmbedFileDetail

    fun text(language: AppLanguage, context: Context): String = when (this) {
        is Lines -> {
            val number = NumberFormat.getIntegerInstance().format(count) + if (hasMore) "+" else ""
            if (count == 1 && !hasMore) language.t("1 line", "1 行") else language.t("$number lines", "$number 行")
        }
        is Pages -> if (count == 1) language.t("1 page", "1 页") else language.t("$count pages", "$count 页")
        is Bytes -> Formatter.formatShortFileSize(context, count)
    }

    companion object {
        /** Reads the whole file: never on the main thread. */
        fun read(resource: ResolvedEmbedResource, scratchDirectory: File): EmbedFileDetail? {
            val bytes = resource.binaryData?.takeIf { it.isNotEmpty() }
            if (bytes != null) {
                val pages = when {
                    resource.isPdf -> pdfPageCount(bytes, scratchDirectory)
                    resource.isDocument -> officePageCount(bytes)
                    else -> null
                }
                if (pages != null) return Pages(pages)
            }
            resource.textContent?.takeIf { it.isNotEmpty() }?.let { text ->
                return Lines(countLines(text), resource.hasMoreRemoteBytes)
            }
            return bytes?.let { Bytes(it.size.toLong()) }
        }

        /** A line break at the very end doesn't start another line. */
        fun countLines(text: String): Int {
            var lines = 1
            var at = text.indexOf('\n')
            while (at >= 0 && at < text.length - 1) {
                lines += 1
                at = text.indexOf('\n', at + 1)
            }
            return lines
        }

        /** Android's reader wants a file; no page is drawn. */
        private fun pdfPageCount(bytes: ByteArray, scratchDirectory: File): Int? {
            val file = File(scratchDirectory, "agy-pdf-count-${UUID.randomUUID()}.pdf")
            return try {
                file.writeBytes(bytes)
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                    PdfRenderer(descriptor).use { it.pageCount }
                }.takeIf { it > 0 }
            } catch (_: Exception) {
                null
            } finally {
                file.delete()
            }
        }

        private const val MAX_UNPACKED_BYTES = 32L * 1024 * 1024
        private const val MAX_PROPERTIES_BYTES = 64 * 1024
        private val officePages = Regex("<Pages>\\s*(\\d{1,6})\\s*</Pages>")

        /** Word writes the number of pages beside the text, in `docProps/app.xml`. Other documents don't say. */
        fun officePageCount(bytes: ByteArray): Int? = try {
            ZipInputStream(bytes.inputStream()).use { zip ->
                var budget = MAX_UNPACKED_BYTES
                var pages: Int? = null
                while (budget > 0) {
                    val entry = zip.nextEntry ?: break
                    if (entry.name == "docProps/app.xml") {
                        val properties = ByteArray(MAX_PROPERTIES_BYTES)
                        var length = 0
                        while (length < properties.size) {
                            val read = zip.read(properties, length, properties.size - length)
                            if (read <= 0) break
                            length += read
                        }
                        pages = officePages.find(String(properties, 0, length, Charsets.UTF_8))
                            ?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }
                        break
                    }
                    while (budget > 0) {
                        val skipped = zip.skip(minOf(budget, 64L * 1024))
                        if (skipped <= 0) break
                        budget -= skipped
                    }
                }
                pages
            }
        } catch (_: Exception) {
            null
        }
    }
}

/** How long a file is and what the first picture of a video looks like: read once, not every time a row scrolls in. */
object AndroidEmbedFileDetailCache {
    private val details = LruCache<String, EmbedFileDetail>(128)
    private val posters = LruCache<String, EmbedVideoPoster>(8)

    /** Kept much longer than the pictures: a video that comes back into view has its height at once. */
    private val videoRatios = LruCache<String, Float>(128)

    internal fun key(resource: ResolvedEmbedResource): String =
        "${resource.uri}|${resource.textContent?.length ?: 0}|${resource.binaryData?.size ?: 0}"

    internal fun detail(key: String): EmbedFileDetail? = details.get(key)

    internal fun setDetail(key: String, detail: EmbedFileDetail) {
        details.put(key, detail)
    }

    internal fun poster(key: String): EmbedVideoPoster? = posters.get(key)

    internal fun setPoster(key: String, poster: EmbedVideoPoster) {
        posters.put(key, poster)
    }

    /** Width by height of the video at this address. */
    internal fun videoRatio(src: String): Float? = videoRatios.get(src.trim())

    internal fun setVideoRatio(src: String, ratio: Float) {
        videoRatios.put(src.trim(), ratio)
    }

    fun clearAll() {
        details.evictAll()
        posters.evictAll()
        videoRatios.evictAll()
    }
}

/** Files one after another share one surface, like a grouped list. */
@Composable
internal fun MarkdownEmbedFileRows(files: List<MarkdownBlock.AgentEmbed>, modifier: Modifier = Modifier) {
    ReplySurface(modifier = modifier) {
        Column {
            files.forEachIndexed { index, file ->
                if (index > 0) ReplyRowDivider()
                EmbedFileRow(src = file.src, explicitTitle = file.title)
            }
        }
    }
}

@Composable
private fun EmbedFileRow(src: String, explicitTitle: String?) {
    val context = LocalContext.current
    val language = LocalAppLanguage.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val load = rememberEmbedLoad(src)
    val resource = load.resource
    val isMissing = resource == null && !load.isWaiting
    val name = remember(src, explicitTitle) { embedName(src, explicitTitle) }
    val type = remember(src, language) { embedTypeName(src, language) }

    val detailKey = resource?.let { AndroidEmbedFileDetailCache.key(it) }
    var detail by remember(detailKey) { mutableStateOf(detailKey?.let { AndroidEmbedFileDetailCache.detail(it) }) }
    LaunchedEffect(detailKey) {
        if (resource == null || detailKey == null || detail != null) return@LaunchedEffect
        val found = withContext(Dispatchers.IO) { EmbedFileDetail.read(resource, context.cacheDir) }
        if (found != null) {
            AndroidEmbedFileDetailCache.setDetail(detailKey, found)
            detail = found
        }
    }

    var showsFile by rememberSaveable(src) { mutableStateOf(false) }
    var showsMenu by remember(src) { mutableStateOf(false) }
    if (showsFile) {
        EmbedFullScreen(load = load, uri = src, explicitTitle = explicitTitle, onDismiss = { showsFile = false })
    }

    val copyPath = ReplyHoldAction(label = tr("Copy path", "复制路径"), tag = "embed-copy-path") {
        clipboard.setText(AnnotatedString(ResolvedEmbedResource.normalizePath(src)))
    }
    if (isMissing) {
        ReplyHoldMenu(actions = listOf(copyPath)) {
            ReplyRow(
                name = name,
                detail = embedHostReason(load.refusal),
                wrapsDetail = true,
                modifier = Modifier.testTag("embed-file-row"),
                trailing = if (LocalEmbedResourceResolver.current != null) {
                    {
                        ReplyBlueAction(
                            text = UeWords.retry(LocalAppLanguage.current),
                            onClick = load::retry,
                            modifier = Modifier.testTag("reply-retry"),
                        )
                    }
                } else {
                    null
                },
                icon = { EmbedFileGlyph(src) },
            )
        }
        return
    }

    val toast = LocalPocketIonToast.current
    val shareTitle = tr("Share", "分享")
    val openWithTitle = tr("Open with", "打开方式")
    val share = ReplyHoldAction(label = shareTitle, tag = "embed-share") {
        if (resource != null) toast.shareEmbed(context, resource, name, shareTitle)
    }
    Box {
        ReplyRow(
            name = name,
            detail = detail?.let { "$type · ${it.text(language, context)}" } ?: type,
            modifier = Modifier.testTag("embed-file-row"),
            onClick = {
                val document = resource?.takeIf { it.isDocument }?.binaryData?.takeIf { it.isNotEmpty() }
                if (document == null) {
                    showsFile = true
                } else {
                    // Android shows no Office file by itself: the reader picks the app that does.
                    scope.launch {
                        if (openWithOtherApp(context, embedShareFileName(resource, name), resource.mimeType, document, openWithTitle) != OpenWithResult.OPENED) {
                            showsFile = true
                        }
                    }
                }
            },
            onHold = { showsMenu = true },
            holdLabel = tr("Share or copy its path", "分享或复制路径"),
            icon = { EmbedFileGlyph(src) },
        )
        if (showsMenu) {
            ReplyActionMenu(
                actions = if (resource?.hasSomethingToShare == true) listOf(share, copyPath) else listOf(copyPath),
                onDismiss = { showsMenu = false },
            )
        }
    }
}

@Composable
private fun EmbedFileGlyph(src: String) {
    val colors = LocalPocketIonStyle.current.colors
    val tint = when (ResolvedEmbedResource.fileCategory(src)) {
        EmbedFileCategory.PDF -> PocketIonAccentSlot.CORAL.textColor(colors)
        EmbedFileCategory.DOCUMENT -> PocketIonAccentSlot.ION_BLUE.textColor(colors)
        else -> null
    }
    if (tint != null) {
        Icon(
            imageVector = ReplyGlyphs.Document,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(ReplyContentMetrics.RowIcon),
        )
    } else {
        AntigravityFileIcon(path = src, size = ReplyContentMetrics.RowIcon, container = AntigravityFileIconContainer.BARE)
    }
}

private val ResolvedEmbedResource.hasSomethingToShare: Boolean
    get() = isWebAddress(uri) || !textContent.isNullOrEmpty() || binaryData?.isNotEmpty() == true

private fun PocketIonToast.shareEmbed(context: Context, resource: ResolvedEmbedResource, name: String, title: String) =
    attempt(whatEn = "share this file", whatZh = "分享这个文件") {
        sendEmbed(context, resource, name, title)
    }

/** `Load test` as a file: data has no name of its own, and other apps go by the ending. */
internal fun embedShareFileName(resource: ResolvedEmbedResource, name: String): String =
    ResolvedEmbedResource.shareableFileName(
        rawPathOrUri = resource.uri,
        mimeType = resource.mimeType,
        fallbackTitle = name,
    )

/** A page on the web is shared as its address, anything else as a file. False when it could not be handed over. */
private suspend fun sendEmbed(context: Context, resource: ResolvedEmbedResource, name: String, title: String): Boolean {
    return try {
        val send = Intent(Intent.ACTION_SEND)
        if (isWebAddress(resource.uri)) {
            send.setType("text/plain").putExtra(Intent.EXTRA_TEXT, resource.uri.trim())
        } else {
            val file = withContext(Dispatchers.IO) {
                val bytes = resource.binaryData ?: resource.textContent?.encodeToByteArray()
                bytes?.let { ArtifactPreviewFileProvider.writeShareableFile(context, embedShareFileName(resource, name), it) }
            } ?: return false
            val uri = FileProvider.getUriForFile(context, ArtifactPreviewFileProvider.authority(context), file)
            send.setType(resource.mimeType)
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startFromPage(Intent.createChooser(send, title))
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }
}

// endregion

// region The thing itself

/**
 * An `<agent-embed>`: a page, a picture, a video, a sound, a diagram or a file, without a frame around it.
 *
 * It asks for its content once. Nothing is asked for while the tag is still being written.
 */
@Composable
fun MarkdownAgentEmbedCard(
    src: String,
    explicitTitle: String?,
    kind: MarkdownEmbedKind,
    isStreamingIncomplete: Boolean,
    modifier: Modifier = Modifier,
) {
    val openDesignCanvas = LocalOpenDesignCanvas.current
    val detectedDesign = remember(src, explicitTitle, isStreamingIncomplete) {
        if (isStreamingIncomplete || src.trimStart().startsWith("data:", ignoreCase = true)) {
            null
        } else {
            DesignArtifactDetector.detectFromPath(rawPath = src, title = explicitTitle)
        }
    }
    if (detectedDesign != null && openDesignCanvas != null) {
        DesignCanvasArtifactCard(
            detection = detectedDesign,
            onOpen = { openDesignCanvas(DesignCanvasOpenRequest(detectedDesign, initialResolved = null)) },
            modifier = modifier,
        )
        return
    }
    val title = remember(src, explicitTitle) { AntigravityMarkdownParser.humanReadableEmbedTitle(src, explicitTitle) }
    Box(modifier = modifier.fillMaxWidth()) {
        when {
            isStreamingIncomplete -> EmbedLoading(src = src, name = embedName(src, explicitTitle), kind = kind)

            kind == MarkdownEmbedKind.SIDECAR || MarkdownDesktopOnlyLinkKind.detect(src, explicitTitle) != null ->
                ReplyFailedRow(name = title, reason = tr("Opens on your computer only", "只能在电脑上打开"))

            kind == MarkdownEmbedKind.IMAGE -> {
                val name = embedName(src, explicitTitle)
                MarkdownInlineImageCard(id = "embed-$name", src = src, caption = name, onFallbackClick = {})
            }

            isEmbedFileRow(src, explicitTitle, kind) -> ReplySurface { EmbedFileRow(src, explicitTitle) }

            else -> EmbedContent(src, explicitTitle, kind)
        }
    }
}

@Composable
private fun EmbedContent(src: String, explicitTitle: String?, kind: MarkdownEmbedKind) {
    val load = rememberEmbedLoad(src)
    val resource = load.resource
    val name = remember(src, explicitTitle) { embedName(src, explicitTitle) }
    var showsFullScreen by rememberSaveable(src) { mutableStateOf(false) }
    if (showsFullScreen) {
        EmbedFullScreen(load = load, uri = src, explicitTitle = explicitTitle, onDismiss = { showsFullScreen = false })
    }

    if (resource == null) {
        if (load.isWaiting) {
            EmbedLoading(src = src, name = name, kind = kind)
        } else {
            val clipboard = LocalClipboardManager.current
            val copyPath = ReplyHoldAction(label = tr("Copy path", "复制路径"), tag = "embed-copy-path") {
                clipboard.setText(AnnotatedString(ResolvedEmbedResource.normalizePath(src)))
            }
            ReplyHoldMenu(actions = listOf(copyPath)) {
                ReplyFailedRow(
                    name = name,
                    reason = embedHostReason(load.refusal),
                    actionLabel = if (LocalEmbedResourceResolver.current != null) UeWords.retry(LocalAppLanguage.current) else null,
                    onAction = load::retry,
                )
            }
        }
        return
    }

    val isOnWeb = resource.source == EmbedResourceSource.DIRECT_NETWORK
    val bytes = resource.binaryData?.takeIf { it.isNotEmpty() }
    val text = resource.textContent?.takeIf { it.isNotEmpty() }
    val openDesignCanvas = LocalOpenDesignCanvas.current
    val detectedFromContent = remember(src, explicitTitle, text) {
        if (text != null && !src.trimStart().startsWith("data:", ignoreCase = true)) {
            DesignArtifactDetector.detectFromPath(rawPath = src, title = explicitTitle, contentHint = text)
        } else {
            null
        }
    }
    if (detectedFromContent != null && openDesignCanvas != null) {
        DesignCanvasArtifactCard(
            detection = detectedFromContent,
            onOpen = { openDesignCanvas(DesignCanvasOpenRequest(detectedFromContent, initialResolved = resource)) },
        )
        return
    }
    when {
        (resource.isHtml || resource.isSvg) && text != null ->
            EmbedPage(src = src, name = name, resource = resource, onExpand = { showsFullScreen = true })

        resource.isImage && bytes != null -> MarkdownInlineImageCard(
            id = "embed-$name",
            src = src,
            caption = name,
            onFallbackClick = {},
            data = bytes,
        )

        resource.isVideo && (bytes != null || isOnWeb) -> Column {
            EmbedVideo(src = src, name = name, bytes = bytes, onPlay = { showsFullScreen = true })
            ReplyCaption(name)
        }

        resource.isAudio && (bytes != null || isOnWeb) -> Column {
            SandboxedAudioPreviewRow(name = name, binaryData = bytes, remoteUrl = resource.uri.takeIf { isOnWeb })
            ReplyCaption(name)
        }

        isOnWeb -> EmbedPage(src = src, name = name, resource = resource, onExpand = { showsFullScreen = true })

        resource.isMermaid && text != null -> MermaidDiagramCard(source = text)

        else -> ReplySurface { EmbedFileRow(src, explicitTitle) }
    }
}

/** As tall as what comes, as far as that is known. */
@Composable
private fun EmbedLoading(src: String, name: String, kind: MarkdownEmbedKind) {
    val videoRatio = if (kind == MarkdownEmbedKind.VIDEO) AndroidEmbedFileDetailCache.videoRatio(src) else null
    if (videoRatio == null) {
        ReplyLoading(name = name, height = loadingHeight(src, kind))
    } else {
        val limit = maxInlineHeight()
        BoxWithConstraints {
            ReplyLoading(name = name, height = videoHeight(maxWidth, videoRatio, limit) + CAPTION_LINE)
        }
    }
}

@Composable
private fun loadingHeight(src: String, kind: MarkdownEmbedKind): Dp = when (kind) {
    MarkdownEmbedKind.HTML_WIDGET, MarkdownEmbedKind.SVG, MarkdownEmbedKind.WEB_URL -> {
        val page = pageMetrics(AndroidInlineEmbedHeightCache.height(pageKey(src)))
        page.displayHeight.dp + if (page.isTruncated) EXPAND_LINE else CAPTION_LINE
    }
    MarkdownEmbedKind.VIDEO -> InlineEmbedSizingPolicy.UNKNOWN_VIDEO_HEIGHT.dp + CAPTION_LINE
    MarkdownEmbedKind.AUDIO -> ReplyContentMetrics.RowHeight + CAPTION_LINE
    MarkdownEmbedKind.IMAGE, MarkdownEmbedKind.SIDECAR -> ReplyContentMetrics.LoadingHeight
    MarkdownEmbedKind.PDF, MarkdownEmbedKind.DOCUMENT, MarkdownEmbedKind.MARKDOWN, MarkdownEmbedKind.GENERIC ->
        if (ResolvedEmbedResource.fileCategory(src) == EmbedFileCategory.MERMAID) {
            DIAGRAM_LOADING_HEIGHT
        } else {
            ReplyContentMetrics.RowHeight
        }
}

// endregion

// region A page

private fun pageKey(src: String): String = "embed|${src.trim()}"

/** The tallest a page or a video may be in a reply: a third of the window. */
@Composable
private fun maxInlineHeight(): Int {
    val window = LocalConfiguration.current
    return InlineEmbedSizingPolicy.maxInlineHeight(
        viewportHeight = window.screenHeightDp.toDouble(),
        isCompactVertical = window.screenHeightDp in 1 until 500,
        isExpandedWorkbench = window.screenWidthDp >= 600 && window.screenHeightDp >= 600,
    )
}

/** As tall as the page is, at least 140 and at most a third of the window. */
@Composable
private fun pageMetrics(measuredHeight: Int?): InlineEmbedHeightMetrics = InlineEmbedSizingPolicy.resolveDisplayHeight(
    measuredHeight = measuredHeight?.toDouble(),
    maxInlineHeight = maxInlineHeight(),
)

/** Live, in its own colours. It never scrolls in here; its links open in the browser; it fades only if it is longer. */
@Composable
private fun EmbedPage(src: String, name: String, resource: ResolvedEmbedResource, onExpand: () -> Unit) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val key = remember(src) { pageKey(src) }
    var measuredHeight by remember(key) { mutableStateOf(AndroidInlineEmbedHeightCache.height(key)) }
    var pageColor by remember(key) { mutableStateOf(AndroidInlineEmbedHeightCache.pageColor(key)) }
    var isReady by remember(key) { mutableStateOf(measuredHeight != null) }
    var didFail by remember(key) { mutableStateOf(false) }

    if (didFail) {
        ReplyFailedRow(
            name = name,
            reason = tr("Couldn’t load this page", "无法加载这个页面"),
            actionLabel = UeWords.retry(LocalAppLanguage.current),
            onAction = {
                isReady = false
                didFail = false
            },
        )
        return
    }

    val shown = pageMetrics(measuredHeight)
    val html = remember(resource.textContent, resource.isSvg, colors.isDark) {
        resource.textContent?.takeIf { it.isNotEmpty() }?.let { raw ->
            if (resource.isSvg) {
                AndroidEmbedHtmlWrapper.wrapSvg(raw, colors.isDark, scaleToFitWidth = true)
            } else {
                AndroidEmbedHtmlWrapper.wrapHtml(raw, colors.isDark, scaleToFitWidth = true)
            }
        }
    }
    Column {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(shown.displayHeight.dp)
                .clip(ReplyContentMetrics.SurfaceShape),
        ) {
            SandboxedHtmlWidgetWebView(
                htmlContent = html,
                remoteUrl = if (html == null) resource.uri else null,
                entrySourceUri = resource.uri,
                isDarkMode = colors.isDark,
                allowInternalScroll = false,
                onMeasuredHeight = { height ->
                    val known = measuredHeight
                    if (known == null || abs(known - height) > 2) {
                        measuredHeight = height
                        AndroidInlineEmbedHeightCache.setHeight(key, height)
                    }
                    isReady = true
                },
                onPageColor = { color ->
                    if (pageColor != color) {
                        pageColor = color
                        AndroidInlineEmbedHeightCache.setPageColor(key, color)
                    }
                },
                onFinished = { isReady = true },
                onFailed = { didFail = true },
                modifier = Modifier.fillMaxSize(),
            )
            if (!isReady) {
                ReplyLoading(name = name, height = shown.displayHeight.dp)
            } else if (shown.isTruncated) {
                val end = pageColor?.let { Color(it) } ?: colors.canvasObsidian
                val fade = remember(end) { Brush.verticalGradient(listOf(end.copy(alpha = 0f), end)) }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(36.dp)
                        .background(fade),
                )
            }
        }
        if (shown.isTruncated) {
            ReplyFootLine(
                onExpand = onExpand,
                expandLabel = tr("Expand $name", "展开 $name"),
                expandTag = "embed-expand",
            ) {
                Text(
                    text = name,
                    style = style.reply.note,
                    color = colors.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            ReplyCaption(name)
        }
    }
}

// endregion

// region A video

/** [ratio] is the width of the video by its height. */
internal class EmbedVideoPoster(val picture: ImageBitmap?, val duration: String?, val ratio: Float?)

private fun videoHeight(width: Dp, ratio: Float?, maxInlineHeight: Int): Dp =
    InlineEmbedSizingPolicy.videoHeight(width.value.toDouble(), ratio?.toDouble(), maxInlineHeight).dp

/** As wide as the reply, and as tall as [videoHeight] says for that width. */
private fun Modifier.videoSize(ratio: Float?, maxInlineHeight: Int): Modifier = layout { measurable, constraints ->
    val width = constraints.maxWidth
    val height = videoHeight(width.toDp(), ratio, maxInlineHeight).roundToPx()
    val video = measurable.measure(Constraints.fixed(width, height))
    layout(width, height) { video.place(0, 0) }
}

/** Its first picture with Play on it, in its own proportions within the limits of a page. It plays full screen. */
@Composable
private fun EmbedVideo(src: String, name: String, bytes: ByteArray?, onPlay: () -> Unit) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val key = "$src|${bytes?.size ?: 0}"
    var poster by remember(key) { mutableStateOf(AndroidEmbedFileDetailCache.poster(key)) }
    var ratio by remember(src) { mutableStateOf(AndroidEmbedFileDetailCache.videoRatio(src)) }
    LaunchedEffect(key) {
        // Only from what is already here: a video on the web is not asked for until someone plays it.
        if (poster != null || bytes == null) return@LaunchedEffect
        val found = withContext(Dispatchers.IO) { readVideoPoster(bytes) }
        AndroidEmbedFileDetailCache.setPoster(key, found)
        poster = found
        if (found.ratio != null && found.ratio != ratio) {
            AndroidEmbedFileDetailCache.setVideoRatio(src, found.ratio)
            ratio = found.ratio
        }
    }

    val label = tr("Play video $name", "播放视频 $name")
    val backdrop = remember(colors) { Brush.linearGradient(listOf(colors.videoPosterStart, colors.videoPosterEnd)) }
    val duration = poster?.duration
    Box(
        modifier = Modifier
            .videoSize(ratio, maxInlineHeight())
            .clip(ReplyContentMetrics.SurfaceShape)
            .background(backdrop)
            .clickable(role = Role.Button, onClick = onPlay)
            .semantics {
                contentDescription = label
                if (duration != null) stateDescription = duration
            }
            .testTag("embed-video"),
        contentAlignment = Alignment.Center,
    ) {
        poster?.picture?.let { picture ->
            Image(
                bitmap = picture,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            // Keeps Play and the time readable on a light picture.
            Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.18f)))
        }
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = ReplyGlyphs.Play,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier
                    .padding(start = style.spacing.s2)
                    .size(22.dp),
            )
        }
        if (duration != null) {
            Text(
                text = duration,
                style = style.reply.noteNumber,
                color = Color.White.copy(alpha = 0.85f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = style.spacing.s12, bottom = style.spacing.s12),
            )
        }
    }
}

private class ByteArrayMediaSource(private val bytes: ByteArray) : MediaDataSource() {
    override fun getSize(): Long = bytes.size.toLong()

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position >= bytes.size) return -1
        val count = minOf(size, bytes.size - position.toInt())
        bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
        return count
    }

    override fun close() = Unit
}

/** Width by height as it is seen: a video held upright is stored lying down, with a turn. */
internal fun seenVideoRatio(width: Int?, height: Int?, rotation: Int?): Float? {
    if (width == null || height == null || width <= 0 || height <= 0) return null
    val isTurned = rotation == 90 || rotation == 270
    return if (isTurned) height.toFloat() / width else width.toFloat() / height
}

private fun readVideoPoster(bytes: ByteArray): EmbedVideoPoster {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(ByteArrayMediaSource(bytes))
        fun number(key: Int): Int? = retriever.extractMetadata(key)?.toIntOrNull()
        val length = number(MediaMetadataRetriever.METADATA_KEY_DURATION)
        val picture = retriever.getScaledFrameAtTime(200_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 720, 720)
        EmbedVideoPoster(
            picture = picture?.asImageBitmap(),
            duration = length?.takeIf { it > 0 }?.let { formatAudioDuration(it) },
            ratio = seenVideoRatio(
                width = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH),
                height = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT),
                rotation = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION),
            ) ?: picture?.let { seenVideoRatio(it.width, it.height, rotation = null) },
        )
    } catch (_: Exception) {
        EmbedVideoPoster(picture = null, duration = null, ratio = null)
    } finally {
        runCatching { retriever.release() }
    }
}

// endregion

// region Full screen

/** The whole page, file, video or sound: close, its name, share, and its source. */
@Composable
fun RemoteArtifactPreviewDialog(
    uri: String,
    explicitTitle: String? = null,
    initialResolved: ResolvedEmbedResource? = null,
    onDismiss: () -> Unit,
) {
    val openDesignCanvas = LocalOpenDesignCanvas.current
    val detectedDesign = remember(uri, explicitTitle, initialResolved?.textContent) {
        DesignArtifactDetector.detectFromPath(
            rawPath = uri,
            title = explicitTitle,
            contentHint = initialResolved?.textContent,
        )
    }
    if (detectedDesign != null && openDesignCanvas != null) {
        LaunchedEffect(detectedDesign.entryPath) {
            openDesignCanvas(DesignCanvasOpenRequest(detectedDesign, initialResolved))
            onDismiss()
        }
        return
    }
    EmbedFullScreen(
        load = rememberEmbedLoad(src = uri, initial = initialResolved),
        uri = uri,
        explicitTitle = explicitTitle,
        onDismiss = onDismiss,
    )
}

/** It shares what the reply has loaded, so opening it asks for nothing again. */
@Composable
private fun EmbedFullScreen(load: EmbedLoad, uri: String, explicitTitle: String?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val language = LocalAppLanguage.current
    val clipboard = LocalClipboardManager.current
    val toast = LocalPocketIonToast.current
    val resource = load.resource
    val name = remember(uri, explicitTitle) { embedName(uri, explicitTitle) }
    val isAddress = hasNoFileName(uri)
    val hostName = LocalEmbedHost.current?.name
    val mimeType = resource?.mimeType
    val subtitle = remember(uri, language, hostName, mimeType) {
        val address = uri.trimStart()
        if (address.startsWith("http", ignoreCase = true)) {
            address.substringAfter("://").substringBefore('/').substringBefore('?')
        } else {
            // Data has no name; what it is stands in its type: `text/html`, `image/svg+xml`.
            val file = if (isAddress) "data.${mimeType.orEmpty().substringAfterLast('/').substringBefore('+')}" else uri
            listOfNotNull(embedTypeName(file, language), hostName?.takeIf { it.isNotBlank() && !isAddress }).joinToString(" · ")
        }
    }
    var showsSource by remember(uri) { mutableStateOf(false) }
    var showsMenu by remember { mutableStateOf(false) }
    val hasSource = resource != null && !resource.textContent.isNullOrEmpty() && (resource.isHtml || resource.isSvg)
    val shareTitle = tr("Share", "分享")

    PocketIonFullScreenFrame(
        title = name,
        subtitle = subtitle,
        titleOverflow = TextOverflow.MiddleEllipsis,
        onClose = onDismiss,
        closeTag = "embed-close",
        containerTag = "dialog-remote-artifact-preview",
        menu = {
            Box {
                PocketIonFrameButton(
                    icon = ReplyGlyphs.More,
                    label = UeWords.moreOptions(LocalAppLanguage.current),
                    onClick = { showsMenu = true },
                    modifier = Modifier.testTag("embed-more"),
                )
                if (showsMenu) {
                    val share = ReplyHoldAction(
                        label = shareTitle,
                        tag = "embed-share",
                    ) {
                        if (resource != null) toast.shareEmbed(context, resource, name, shareTitle)
                    }
                    val source = ReplyHoldAction(
                        label = if (showsSource) tr("View page", "查看页面") else tr("View source", "查看源码"),
                        tag = "embed-source",
                    ) { showsSource = !showsSource }
                    val copy = ReplyHoldAction(
                        label = if (isAddress) tr("Copy link", "复制链接") else tr("Copy path", "复制路径"),
                        tag = "embed-copy-path",
                    ) {
                        clipboard.setText(
                            AnnotatedString(if (isAddress) uri.trim() else ResolvedEmbedResource.normalizePath(uri)),
                        )
                    }
                    val reload = ReplyHoldAction(label = tr("Reload", "重新加载"), onAction = load::retry)
                    val notebookSyncHandler = LocalNotebookLmArtifactSyncHandler.current
                    val syncToNotebook = notebookSyncHandler?.let { handler ->
                        ReplyHoldAction(
                            label = UeWords.syncTo(UeWords.notebookApp(language), language),
                            tag = "embed-sync-notebooklm",
                        ) {
                            onDismiss()
                            handler(uri)
                        }
                    }
                    ReplyActionMenu(
                        actions = listOfNotNull(
                            share.takeIf { resource?.hasSomethingToShare == true },
                            source.takeIf { hasSource },
                            copy,
                            syncToNotebook,
                            reload.takeIf { LocalEmbedResourceResolver.current != null },
                        ),
                        onDismiss = { showsMenu = false },
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            when {
                resource != null -> EmbedFullScreenContent(
                    uri = uri,
                    name = name,
                    resource = resource,
                    showsSource = showsSource && hasSource,
                    onGrown = { load.resource = it },
                )

                load.isWaiting -> PocketIonBrandRingSpinner(
                    size = UeSpec.Ring.ALONE.dp,
                    label = UeWords.loading(name, LocalAppLanguage.current),
                    modifier = Modifier.align(Alignment.Center),
                )

                else -> ReplyFailedRow(
                    name = name,
                    reason = embedHostReason(load.refusal),
                    actionLabel = if (LocalEmbedResourceResolver.current != null) UeWords.retry(LocalAppLanguage.current) else null,
                    onAction = load::retry,
                    modifier = Modifier
                        .padding(horizontal = LocalPocketIonStyle.current.spacing.screenHorizontal)
                        .padding(top = TopBarPolicy.contentTop().dp, bottom = LocalPocketIonStyle.current.spacing.s16),
                )
            }
        }
    }
}

@Composable
private fun EmbedFullScreenContent(
    uri: String,
    name: String,
    resource: ResolvedEmbedResource,
    showsSource: Boolean,
    onGrown: (ResolvedEmbedResource) -> Unit,
) {
    val colors = LocalPocketIonStyle.current.colors
    val isOnWeb = resource.source == EmbedResourceSource.DIRECT_NETWORK
    val bytes = resource.binaryData?.takeIf { it.isNotEmpty() }
    val text = resource.textContent?.takeIf { it.isNotEmpty() }
    when {
        showsSource && text != null -> EmbedText(text = text, resource = resource, onGrown = onGrown)

        ((resource.isHtml || resource.isSvg) && text != null) || (isOnWeb && !resource.isVideo && !resource.isAudio) -> {
            val html = remember(text, resource.isSvg, colors.isDark) {
                when {
                    text == null -> null
                    resource.isSvg -> AndroidEmbedHtmlWrapper.wrapSvg(text, colors.isDark)
                    else -> AndroidEmbedHtmlWrapper.wrapHtml(text, colors.isDark)
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("embed-full-page"),
            ) {
                HorizontalDivider(thickness = 0.5.dp, color = colors.subtleDivider)
                SandboxedHtmlWidgetWebView(
                    htmlContent = html,
                    remoteUrl = if (html == null) resource.uri else null,
                    entrySourceUri = resource.uri,
                    isDarkMode = colors.isDark,
                    allowInternalScroll = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
            }
        }

        resource.isVideo && (bytes != null || isOnWeb) -> SandboxedVideoPreviewPlayer(
            binaryData = bytes,
            remoteUrl = resource.uri.takeIf { isOnWeb },
            fileNameHint = name,
            modifier = Modifier
                .fillMaxSize()
                .padding(top = TopBarPolicy.contentTop().dp),
        )

        text != null && !resource.isMermaid && ResolvedEmbedResource.fileCategory(uri) != EmbedFileCategory.MARKDOWN ->
            EmbedText(text = text, resource = resource, onGrown = onGrown)

        text != null && !resource.isMermaid && !resource.isImage && !resource.isAudio && !resource.isPdf ->
            PocketIonMarkdownDocumentLazyList(
                markdown = text,
                contentPadding = PaddingValues(
                    start = LocalPocketIonStyle.current.spacing.s16,
                    end = LocalPocketIonStyle.current.spacing.s16,
                    top = TopBarPolicy.contentTop().dp,
                    bottom = LocalPocketIonStyle.current.spacing.s16,
                ),
                modifier = Modifier.fillMaxSize(),
            )

        else -> Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = LocalPocketIonStyle.current.spacing.screenHorizontal)
                .padding(top = TopBarPolicy.contentTop().dp, bottom = LocalPocketIonStyle.current.spacing.s16),
        ) {
            when {
                resource.isImage && bytes != null -> MarkdownInlineImageCard(
                    id = "embed-full-$name",
                    src = uri,
                    caption = name,
                    onFallbackClick = {},
                    data = bytes,
                )

                resource.isAudio && (bytes != null || isOnWeb) ->
                    SandboxedAudioPreviewRow(name = name, binaryData = bytes, remoteUrl = resource.uri.takeIf { isOnWeb })

                resource.isPdf && bytes != null -> SandboxedPdfPreviewView(pdfBytes = bytes)

                text != null && resource.isMermaid -> MermaidDiagramCard(source = text)

                resource.isDocument && bytes != null ->
                    DocumentOpenWithCard(
                        documentBytes = bytes,
                        fileName = embedShareFileName(resource, name),
                        mimeType = resource.mimeType,
                    )

                else -> ReplyFailedRow(
                    name = name,
                    reason = tr(
                        "This kind of file can’t be shown here. Open it on your computer.",
                        "这里不能显示这种文件，请在电脑上打开。",
                    ),
                )
            }
        }
    }
}

@Composable
private fun EmbedText(text: String, resource: ResolvedEmbedResource, onGrown: (ResolvedEmbedResource) -> Unit) {
    val moreLoader = LocalEmbedResourceMoreLoader.current
    ProgressiveCodePreviewBox(
        text = text,
        hasMoreRemoteBytes = resource.hasMoreRemoteBytes,
        loadedByteCount = resource.nextByteOffset ?: text.length.toLong(),
        onLoadMoreRemote = if (moreLoader != null && resource.hasMoreRemoteBytes) {
            {
                val grown = moreLoader(resource)
                if (grown != null) onGrown(grown)
                grown != null
            }
        } else {
            null
        },
        modifier = Modifier.fillMaxSize(),
    )
}

// endregion
