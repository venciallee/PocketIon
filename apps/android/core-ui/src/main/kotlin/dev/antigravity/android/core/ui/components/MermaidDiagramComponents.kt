package dev.antigravity.android.core.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.markdown.MermaidDiagramMetadata
import dev.antigravity.shared.markdown.MermaidDocumentBuilder
import dev.antigravity.shared.markdown.MermaidRenderMode
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.ByteArrayInputStream
import kotlin.math.abs
import kotlin.math.roundToInt

private const val MERMAID_VIRTUAL_ORIGIN = "https://antigravity.local/"
private const val MERMAID_SCRIPT_URL = "https://antigravity.local/mermaid.min.js"

internal data class CachedAndroidMermaidDiagram(
    val svg: String,
    val naturalWidth: Double,
    val naturalHeight: Double,
    val containerHeightDp: Int,
    val canScrollX: Boolean,
)

/**
 * Bounded LRU cache of rendered Mermaid SVGs keyed by `(source, isDarkMode)` so scrolling
 * chat history or opening fullscreen never re-runs Mermaid JS layout.
 */
internal object RenderedMermaidSvgCache {
    private const val MAX_ENTRIES = 64
    private val storage = LinkedHashMap<String, CachedAndroidMermaidDiagram>(32, 0.75f, true)

    private fun key(source: String, isDarkMode: Boolean): String =
        "${if (isDarkMode) "D" else "L"}|${source.length}|${source.hashCode()}"

    @Synchronized
    fun get(source: String, isDarkMode: Boolean): CachedAndroidMermaidDiagram? =
        storage[key(source, isDarkMode)]

    @Synchronized
    fun put(source: String, isDarkMode: Boolean, value: CachedAndroidMermaidDiagram) {
        storage[key(source, isDarkMode)] = value
        if (storage.size > MAX_ENTRIES) {
            val eldest = storage.entries.iterator().next().key
            storage.remove(eldest)
        }
    }
}

private enum class AndroidMermaidZoomAction {
    ZOOM_IN,
    ZOOM_OUT,
    FIT,
    RESET_100,
}

private data class AndroidMermaidZoomCommand(
    val id: Long,
    val action: AndroidMermaidZoomAction,
)

/**
 * Custom `WebView` with horizontal-only gesture disambiguation for Option A inline cards:
 * horizontal drags pan the wide flowchart smoothly, while vertical drags pass through to the
 * enclosing Compose `LazyColumn`.
 */
private class MermaidPanWebView(context: Context) : WebView(context) {
    var horizontalPanEnabled: Boolean = false
    var fullscreenMode: Boolean = false
    private var downX: Float = 0f
    private var downY: Float = 0f

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (fullscreenMode) {
            parent?.requestDisallowInterceptTouchEvent(true)
            return super.onTouchEvent(event)
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                if (horizontalPanEnabled) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(event.x - downX)
                val dy = abs(event.y - downY)
                if (horizontalPanEnabled && dx > dy * 1.15f) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                } else if (dy > dx * 1.15f) {
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }
        return super.onTouchEvent(event)
    }
}

private class MermaidJsBridge(
    private val mainHandler: Handler,
    private val onEventJson: (String) -> Unit,
) {
    @JavascriptInterface
    fun onEvent(json: String) {
        mainHandler.post { onEventJson(json) }
    }
}

/**
 * Offline sandboxed Android `WebView` rendering Mermaid diagrams with bundled `assets/mermaid.min.js`.
 * Serves `mermaid.min.js` via `shouldInterceptRequest` from APK assets while keeping
 * `allowFileAccess = false` and blocking all external network traffic.
 */
@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
private fun MermaidInteractiveWebView(
    source: String,
    isDarkMode: Boolean,
    canvasColor: Color,
    transparentBackground: Boolean = false,
    mode: MermaidRenderMode,
    cachedDiagram: CachedAndroidMermaidDiagram?,
    zoomCommand: AndroidMermaidZoomCommand? = null,
    onReady: (CachedAndroidMermaidDiagram) -> Unit,
    onScrollEdgeChange: (Boolean, Boolean) -> Unit,
    onZoomChange: (Double) -> Unit = {},
    onRequestFullscreen: () -> Unit = {},
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isInspection = LocalInspectionMode.current
    val canvasArgb = if (transparentBackground) android.graphics.Color.TRANSPARENT else canvasColor.toArgb()
    val signature = remember(source, isDarkMode, mode) {
        "$mode|$isDarkMode|${source.length}|${source.hashCode()}"
    }

    if (isInspection) {
        Box(modifier = modifier.background(if (transparentBackground) Color.Transparent else canvasColor))
        return
    }

    var webViewRef by remember { mutableStateOf<MermaidPanWebView?>(null) }
    var lastLoadedSignature by remember { mutableStateOf("") }
    var lastZoomCommandId by remember { mutableLongStateOf(-1L) }
    var canScrollXState by remember { mutableStateOf(cachedDiagram?.canScrollX ?: false) }

    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val latestOnReady = remember { mutableStateOf(onReady) }.apply { value = onReady }
    val latestOnScrollEdge = remember { mutableStateOf(onScrollEdgeChange) }.apply { value = onScrollEdgeChange }
    val latestOnZoom = remember { mutableStateOf(onZoomChange) }.apply { value = onZoomChange }
    val latestOnFullscreen = remember { mutableStateOf(onRequestFullscreen) }.apply { value = onRequestFullscreen }
    val latestOnError = remember { mutableStateOf(onError) }.apply { value = onError }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                webViewRef?.removeJavascriptInterface("AntigravityMermaidBridge")
                webViewRef?.stopLoading()
                webViewRef?.loadUrl("about:blank")
                webViewRef?.destroy()
            }
            webViewRef = null
        }
    }

    val isFullscreen = mode == MermaidRenderMode.FULLSCREEN_INTERACTIVE

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            MermaidPanWebView(ctx).apply {
                setBackgroundColor(canvasArgb)
                overScrollMode = View.OVER_SCROLL_NEVER
                fullscreenMode = isFullscreen
                horizontalPanEnabled = canScrollXState
                isVerticalScrollBarEnabled = isFullscreen
                isHorizontalScrollBarEnabled = true
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    @Suppress("DEPRECATION")
                    allowFileAccessFromFileURLs = false
                    @Suppress("DEPRECATION")
                    allowUniversalAccessFromFileURLs = false
                    setSupportZoom(false)
                    builtInZoomControls = false
                    displayZoomControls = false
                    useWideViewPort = true
                    loadWithOverviewMode = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                }
                val bridge = MermaidJsBridge(mainHandler) { rawJson ->
                    runCatching {
                        val obj = JSONObject(rawJson)
                        when (obj.optString("type")) {
                            "ready" -> {
                                val natW = obj.optDouble("naturalWidth", 0.0)
                                val natH = obj.optDouble("naturalHeight", 0.0)
                                val containerH = obj.optDouble("containerHeight", 240.0)
                                    .roundToInt()
                                    .coerceIn(148, 340)
                                val canScrollX = obj.optBoolean("canScrollX", false)
                                val atRightEdge = obj.optBoolean("atRightEdge", !canScrollX)
                                val svg = obj.optString("svg", "")
                                if (obj.has("zoom")) {
                                    latestOnZoom.value(obj.optDouble("zoom", 1.0))
                                }
                                canScrollXState = canScrollX
                                horizontalPanEnabled = canScrollX
                                latestOnReady.value(
                                    CachedAndroidMermaidDiagram(
                                        svg = svg,
                                        naturalWidth = natW,
                                        naturalHeight = natH,
                                        containerHeightDp = containerH,
                                        canScrollX = canScrollX,
                                    ),
                                )
                                latestOnScrollEdge.value(canScrollX, atRightEdge)
                            }
                            "scroll" -> {
                                val canScrollX = obj.optBoolean("canScrollX", false)
                                val atRightEdge = obj.optBoolean("atRightEdge", !canScrollX)
                                canScrollXState = canScrollX
                                horizontalPanEnabled = canScrollX
                                latestOnScrollEdge.value(canScrollX, atRightEdge)
                            }
                            "zoom" -> {
                                latestOnZoom.value(obj.optDouble("zoom", 1.0))
                            }
                            "requestFullscreen" -> {
                                latestOnFullscreen.value()
                            }
                            "error" -> {
                                latestOnError.value(obj.optString("message", "Mermaid render failed"))
                            }
                        }
                    }
                }
                addJavascriptInterface(bridge, "AntigravityMermaidBridge")
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val url = request?.url?.toString() ?: return true
                        return url != "about:blank" && !url.startsWith(MERMAID_VIRTUAL_ORIGIN)
                    }

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? {
                        val url = request?.url?.toString() ?: return null
                        if (url == MERMAID_SCRIPT_URL) {
                            return runCatching {
                                WebResourceResponse(
                                    "application/javascript",
                                    "UTF-8",
                                    ctx.assets.open("mermaid.min.js"),
                                )
                            }.getOrElse {
                                WebResourceResponse(
                                    "text/plain",
                                    "UTF-8",
                                    404,
                                    "Not Found",
                                    emptyMap(),
                                    ByteArrayInputStream(ByteArray(0)),
                                )
                            }
                        }
                        if (url.startsWith(MERMAID_VIRTUAL_ORIGIN) || url == "about:blank" || url.startsWith("data:")) {
                            return null
                        }
                        return WebResourceResponse(
                            "text/plain",
                            "UTF-8",
                            403,
                            "Forbidden",
                            emptyMap(),
                            ByteArrayInputStream(ByteArray(0)),
                        )
                    }
                }
                webViewRef = this
            }
        },
        update = { wv ->
            wv.setBackgroundColor(canvasArgb)
            wv.fullscreenMode = isFullscreen
            wv.horizontalPanEnabled = canScrollXState
            if (lastLoadedSignature != signature) {
                lastLoadedSignature = signature
                val cached = cachedDiagram
                val html = MermaidDocumentBuilder.buildHtmlDocument(
                    source = source,
                    isDarkMode = isDarkMode,
                    mode = mode,
                    cachedSvg = cached?.svg,
                    cachedNaturalWidth = cached?.naturalWidth ?: 0.0,
                    cachedNaturalHeight = cached?.naturalHeight ?: 0.0,
                    scriptSrc = if (cached == null) "mermaid.min.js" else null,
                )
                wv.loadDataWithBaseURL(MERMAID_VIRTUAL_ORIGIN, html, "text/html", "UTF-8", null)
            }
            if (zoomCommand != null && lastZoomCommandId != zoomCommand.id) {
                lastZoomCommandId = zoomCommand.id
                val js = when (zoomCommand.action) {
                    AndroidMermaidZoomAction.ZOOM_IN -> "window.__agyMermaidZoom && window.__agyMermaidZoom.step(0.25);"
                    AndroidMermaidZoomAction.ZOOM_OUT -> "window.__agyMermaidZoom && window.__agyMermaidZoom.step(-0.20);"
                    AndroidMermaidZoomAction.FIT -> "window.__agyMermaidZoom && window.__agyMermaidZoom.fit();"
                    AndroidMermaidZoomAction.RESET_100 -> "window.__agyMermaidZoom && window.__agyMermaidZoom.reset100();"
                }
                wv.evaluateJavascript(js, null)
            }
        },
    )
}

/**
 * Floating bottom-right fullscreen expand pill (Board 079: `height 34dp`, `px 12dp`, `r17`,
 * `tonalButtonBackground`, auto-morphs to circular `⤢` after 2.8s).
 */
@Composable
private fun MermaidExpandMorphPill(
    label: String,
    resetToken: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    var isExpanded by remember(resetToken) { mutableStateOf(true) }

    LaunchedEffect(resetToken) {
        isExpanded = true
        delay(2800L)
        isExpanded = false
    }

    Surface(
        modifier = modifier
            .testTag("mermaid-expand-fullscreen-pill")
            .animateContentSize(
                animationSpec = AntigravityMotion.Springs.defaultSpatial(reducedMotion = style.reducedMotion),
            ),
        shape = CircleShape,
        color = colors.tonalButtonBackground,
        border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .height(34.dp)
                .padding(horizontal = if (isExpanded) spacing.s12 else spacing.s10),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.OpenInFull,
                contentDescription = label,
                tint = colors.inkReading,
                modifier = Modifier.size(style.iconSizes.badge),
            )
            AnimatedVisibility(
                visible = isExpanded,
                enter = fadeIn() + expandHorizontally(),
                exit = fadeOut() + shrinkHorizontally(),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(modifier = Modifier.width(spacing.s6))
                    Text(
                        text = label,
                        style = style.typography.eyebrow,
                        color = colors.inkReading,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * PocketIon v2 Mermaid Diagram Card (Board 079):
 * - `r16`, `surfaceElevated`, `1dp cardBorder`
 * - `46dp` header with Ion Blue diagram icon, `"Mermaid · N groups"`, neutral `30dp` `Code` & `Copy` pills
 * - `surfaceObsidian` canvas with `46dp` right-edge fade mask, bottom-left horizontal scroll thumb,
 *   and bottom-right `Expand` morphing pill
 * - Hint footer: `"← Drag inside the card"` | `"Text stays 1:1"`
 */
@Composable
internal fun MermaidDiagramCard(
    source: String,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    val isDarkMode = colors.isDark
    val isChinese = LocalAppLanguage.current == AppLanguage.ZH_HANS
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val metadata = remember(source) { MermaidDocumentBuilder.inspect(source) }
    val cachedInitial = remember(source, isDarkMode) { RenderedMermaidSvgCache.get(source, isDarkMode) }

    var showCode by remember(source) { mutableStateOf(false) }
    var didCopy by remember { mutableStateOf(false) }
    var diagramHeightDp by remember(source, isDarkMode) {
        mutableIntStateOf(cachedInitial?.containerHeightDp ?: 240)
    }
    var canScrollHorizontally by remember(source, isDarkMode) {
        mutableStateOf(cachedInitial?.canScrollX ?: false)
    }
    var atRightEdge by remember(source, isDarkMode) {
        mutableStateOf(!(cachedInitial?.canScrollX ?: false))
    }
    var isRendering by remember(source, isDarkMode) {
        mutableStateOf(cachedInitial == null)
    }
    var renderError by remember(source, isDarkMode) {
        mutableStateOf<String?>(null)
    }
    var cachedDiagram by remember(source, isDarkMode) {
        mutableStateOf(cachedInitial)
    }
    var showFullScreen by remember { mutableStateOf(false) }

    val canvasColor = colors.surfaceObsidian
    val displayingCode = showCode || !renderError.isNullOrEmpty()
    val headerSubtitle = remember(metadata, isChinese) {
        if (metadata.subgraphCount > 0) {
            if (isChinese) "· ${metadata.subgraphCount} 分组" else "· ${metadata.subgraphCount} groups"
        } else {
            "· ${metadata.kind.localizedLabel(isChinese = isChinese)}"
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("mermaid-diagram-card"),
        shape = RoundedCornerShape(radii.lg16),
        color = colors.surfaceElevated,
        border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 46dp Card Header (Board 079)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .padding(start = spacing.s14, end = spacing.s8),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s8),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AccountTree,
                    contentDescription = tr("Mermaid Diagram", "Mermaid 图表"),
                    tint = PocketIonAccentSlot.ION_BLUE.textColor(colors),
                    modifier = Modifier.size(style.iconSizes.row),
                )
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.s4),
                ) {
                    Text(
                        text = "Mermaid",
                        style = style.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.inkReading,
                        maxLines = 1,
                    )
                    Text(
                        text = headerSubtitle,
                        style = style.typography.secondary.copy(fontWeight = FontWeight.Medium),
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (renderError == null) {
                    Surface(
                        shape = RoundedCornerShape(radii.attachmentChip),
                        color = colors.surfaceWell,
                        modifier = Modifier
                            .height(style.metrics.attachmentChipHeight)
                            .clip(RoundedCornerShape(radii.attachmentChip))
                            .clickable { showCode = !showCode },
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = spacing.s12),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (showCode) tr("Diagram", "图表") else tr("Code", "源码"),
                                style = style.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.inkReading,
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(radii.attachmentChip),
                    color = colors.surfaceWell,
                    modifier = Modifier
                        .height(style.metrics.attachmentChipHeight)
                        .clip(RoundedCornerShape(radii.attachmentChip))
                        .clickable {
                            clipboard.setText(AnnotatedString(source))
                            didCopy = true
                            scope.launch {
                                delay(1600L)
                                didCopy = false
                            }
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = spacing.s12),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.s4),
                    ) {
                        Icon(
                            imageVector = if (didCopy) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            contentDescription = tr("Copy", "复制"),
                            tint = if (didCopy) PocketIonAccentSlot.EMERALD.textColor(colors) else colors.inkReading,
                            modifier = Modifier.size(style.iconSizes.inline),
                        )
                        Text(
                            text = if (didCopy) tr("Copied", "已复制") else tr("Copy", "复制"),
                            style = style.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (didCopy) PocketIonAccentSlot.EMERALD.textColor(colors) else colors.inkReading,
                        )
                    }
                }
            }

            HorizontalDivider(
                thickness = style.metrics.dividerThickness,
                color = colors.subtleDivider,
            )

            if (displayingCode) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceCodeBlock),
                ) {
                    if (renderError != null) {
                        Row(
                            modifier = Modifier.padding(start = spacing.s12, end = spacing.s12, top = spacing.s8),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.s6),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = colors.inkSecondary,
                                modifier = Modifier.size(style.iconSizes.inline),
                            )
                            Text(
                                text = tr(
                                    "Showing Mermaid source (diagram syntax couldn't be rendered)",
                                    "已回退为源码展示（当前图表语法暂无法渲染）",
                                ),
                                style = style.typography.bodySmall,
                                color = colors.inkSecondary,
                            )
                        }
                    }
                    SelectionContainer {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(spacing.s12),
                        ) {
                            Text(
                                text = source.trim(),
                                style = style.typography.mono,
                                color = colors.inkBody,
                            )
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(diagramHeightDp.coerceIn(148, 340).dp)
                        .background(canvasColor),
                ) {
                    MermaidInteractiveWebView(
                        source = source,
                        isDarkMode = isDarkMode,
                        canvasColor = canvasColor,
                        mode = MermaidRenderMode.INLINE_READABLE_PAN,
                        cachedDiagram = cachedDiagram,
                        onReady = { rendered ->
                            if (rendered.svg.isNotEmpty()) {
                                RenderedMermaidSvgCache.put(source, isDarkMode, rendered)
                                cachedDiagram = rendered
                            }
                            if (abs(diagramHeightDp - rendered.containerHeightDp) > 2) {
                                diagramHeightDp = rendered.containerHeightDp
                            }
                            canScrollHorizontally = rendered.canScrollX
                            atRightEdge = !rendered.canScrollX
                            isRendering = false
                            renderError = null
                        },
                        onScrollEdgeChange = { canScroll, rightEdge ->
                            canScrollHorizontally = canScroll
                            atRightEdge = rightEdge
                        },
                        onRequestFullscreen = {
                            showFullScreen = true
                        },
                        onError = { err ->
                            renderError = err
                            isRendering = false
                        },
                        modifier = Modifier.fillMaxSize(),
                    )

                    // Right-edge 46dp fade mask signaling horizontal overflow (Board 079)
                    if (canScrollHorizontally && !atRightEdge && !isRendering) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxHeight()
                                .width(46.dp)
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(Color.Transparent, canvasColor),
                                    ),
                                ),
                        )
                    }

                    // Bottom-left subtle horizontal scroll cue thumb (Board 079)
                    if (canScrollHorizontally && !isRendering) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = spacing.s10, bottom = spacing.s6)
                                .width(120.dp)
                                .height(spacing.s4)
                                .clip(RoundedCornerShape(radii.xs4))
                                .background(colors.inkReading.copy(alpha = 0.28f)),
                        )
                    }

                    if (isRendering && cachedDiagram == null) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(canvasColor),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            PocketIonBrandRingSpinner(size = style.metrics.progressRingInlineSize)
                            Spacer(modifier = Modifier.width(spacing.s8))
                            Text(
                                text = tr("Rendering diagram…", "正在渲染流程图…"),
                                style = style.typography.secondary,
                                color = colors.inkSecondary,
                            )
                        }
                    }

                    if (!isRendering || cachedDiagram != null) {
                        MermaidExpandMorphPill(
                            label = tr("Expand", "全屏缩放"),
                            resetToken = "${source.hashCode()}-$isDarkMode-$showCode",
                            onClick = { showFullScreen = true },
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = spacing.s10, bottom = spacing.s12),
                        )
                    }
                }

                // Bottom pan-hint footer (Board 079: "← Drag inside the card" | "Text stays 1:1")
                if (canScrollHorizontally && !isRendering) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = spacing.s14, vertical = spacing.s8),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = tr("← Drag inside the card", "← 在卡片内左右拖动"),
                            style = style.typography.bodySmall,
                            color = colors.inkSecondary,
                        )
                        Text(
                            text = tr("Text stays 1:1", "文字保持 1:1 清晰"),
                            style = style.typography.bodySmall,
                            color = colors.inkSecondary,
                        )
                    }
                }
            }
        }
    }

    if (showFullScreen) {
        MermaidFullScreenDialog(
            source = source,
            metadata = metadata,
            cachedDiagram = RenderedMermaidSvgCache.get(source, isDarkMode) ?: cachedDiagram,
            onDismiss = { showFullScreen = false },
        )
    }
}

/**
 * PocketIon v2 Mermaid Fullscreen Interactive Canvas (Board 080):
 * - `surfaceCodeBlock` background with subtle `18dp` radial dot grid.
 * - `64dp` M3 top bar (`×` Close | `"Diagram"` | `"Code"` pill | Copy icon button).
 * - Floating bottom `48dp` pill (`−` | `125%` mono | `+` | divider | `Fit`).
 */
@Composable
private fun MermaidFullScreenDialog(
    source: String,
    metadata: MermaidDiagramMetadata,
    cachedDiagram: CachedAndroidMermaidDiagram?,
    onDismiss: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val isDarkMode = colors.isDark
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var showCode by remember { mutableStateOf(false) }
    var didCopy by remember { mutableStateOf(false) }
    var currentZoom by remember { mutableDoubleStateOf(1.0) }
    var zoomCommand by remember { mutableStateOf<AndroidMermaidZoomCommand?>(null) }
    var commandSeq by remember { mutableLongStateOf(0L) }
    var activeCached by remember { mutableStateOf(cachedDiagram) }
    var renderError by remember { mutableStateOf<String?>(null) }

    val canvasColor = colors.surfaceCodeBlock
    val dotColor = colors.inkReading.copy(alpha = if (isDarkMode) 0.07f else 0.08f)
    val zoomPercentText = "${(currentZoom * 100.0).roundToInt()}%"

    fun dispatchZoom(action: AndroidMermaidZoomAction) {
        commandSeq += 1L
        zoomCommand = AndroidMermaidZoomCommand(commandSeq, action)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .testTag("mermaid-fullscreen-dialog"),
            color = canvasColor,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                // 64dp Top App Bar (Board 080: × | Diagram | Code | Copy)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(style.metrics.minTouchTarget + spacing.s16)
                        .background(canvasColor)
                        .padding(horizontal = spacing.s4),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.s4),
                ) {
                    PocketIonTopBarIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = tr("Done", "完成"),
                        onClick = onDismiss,
                        tint = colors.inkReading,
                        iconSize = style.iconSizes.androidBar,
                    )

                    Text(
                        text = tr("Diagram", "流程图"),
                        style = style.typography.titleLarge,
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )

                    PocketIonTextActionButton(
                        text = if (showCode) tr("Diagram", "图表") else tr("Code", "源码"),
                        onClick = { showCode = !showCode },
                        size = PocketIonButtonSize.SMALL_40,
                        tint = colors.inkReading,
                    )

                    PocketIonTopBarIconButton(
                        icon = if (didCopy) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = if (didCopy) tr("Copied", "已复制") else tr("Copy", "复制"),
                        tint = if (didCopy) PocketIonAccentSlot.EMERALD.textColor(colors) else colors.inkReading,
                        iconSize = style.iconSizes.composer,
                        onClick = {
                            clipboard.setText(AnnotatedString(source))
                            didCopy = true
                            scope.launch {
                                delay(1500L)
                                didCopy = false
                            }
                        },
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(canvasColor),
                ) {
                    // Subtle 18dp canvas dot grid (Board 080)
                    if (!showCode && renderError == null) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val stepPx = 18.dp.toPx()
                            val dotRadius = 1.dp.toPx()
                            var y = stepPx / 2f
                            while (y < size.height) {
                                var x = stepPx / 2f
                                while (x < size.width) {
                                    drawCircle(
                                        color = dotColor,
                                        radius = dotRadius,
                                        center = Offset(x, y),
                                    )
                                    x += stepPx
                                }
                                y += stepPx
                            }
                        }
                    }

                    if (showCode || renderError != null) {
                        SelectionContainer {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .horizontalScroll(rememberScrollState())
                                    .padding(spacing.s16),
                            ) {
                                Text(
                                    text = source,
                                    style = style.typography.mono,
                                    color = colors.inkBody,
                                )
                            }
                        }
                    } else {
                        MermaidInteractiveWebView(
                            source = source,
                            isDarkMode = isDarkMode,
                            canvasColor = canvasColor,
                            transparentBackground = true,
                            mode = MermaidRenderMode.FULLSCREEN_INTERACTIVE,
                            cachedDiagram = activeCached,
                            zoomCommand = zoomCommand,
                            onReady = { rendered ->
                                if (rendered.svg.isNotEmpty()) {
                                    RenderedMermaidSvgCache.put(source, isDarkMode, rendered)
                                    activeCached = rendered
                                }
                            },
                            onScrollEdgeChange = { _, _ -> },
                            onZoomChange = { z -> currentZoom = z },
                            onError = { err -> renderError = err },
                            modifier = Modifier.fillMaxSize(),
                        )

                        // Floating 48dp Bottom Zoom Pill (Board 080: − | 125% | + | divider | Fit)
                        Surface(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = spacing.s24),
                            shape = CircleShape,
                            color = colors.tonalButtonBackground,
                            border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
                        ) {
                            Row(
                                modifier = Modifier
                                    .height(style.metrics.minTouchTarget)
                                    .padding(horizontal = spacing.s6),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(spacing.s2),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(style.metrics.buttonSmallHeight)
                                        .clip(CircleShape)
                                        .clickable { dispatchZoom(AndroidMermaidZoomAction.ZOOM_OUT) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Remove,
                                        contentDescription = tr("Zoom Out", "缩小"),
                                        tint = colors.inkReading,
                                        modifier = Modifier.size(style.iconSizes.row),
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .widthIn(min = 52.dp)
                                        .defaultMinSize(minHeight = style.metrics.buttonSmallHeight)
                                        .clip(CircleShape)
                                        .clickable { dispatchZoom(AndroidMermaidZoomAction.RESET_100) }
                                        .padding(horizontal = spacing.s6),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = zoomPercentText,
                                        style = style.typography.mono,
                                        color = colors.inkReading,
                                        textAlign = TextAlign.Center,
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .size(style.metrics.buttonSmallHeight)
                                        .clip(CircleShape)
                                        .clickable { dispatchZoom(AndroidMermaidZoomAction.ZOOM_IN) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = tr("Zoom In", "放大"),
                                        tint = colors.inkReading,
                                        modifier = Modifier.size(style.iconSizes.row),
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .padding(horizontal = spacing.s4)
                                        .width(style.metrics.dividerThickness)
                                        .height(22.dp)
                                        .background(colors.cardBorder),
                                )

                                Box(
                                    modifier = Modifier
                                        .height(style.metrics.toolbarPillHeight)
                                        .clip(CircleShape)
                                        .clickable { dispatchZoom(AndroidMermaidZoomAction.FIT) }
                                        .padding(horizontal = spacing.s14),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = tr("Fit", "适配"),
                                        style = style.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.inkReading,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
