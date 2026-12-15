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
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.antigravity.android.core.ui.theme.LocalAntigravityColors
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.markdown.MermaidDiagramMetadata
import dev.antigravity.shared.markdown.MermaidDocumentBuilder
import dev.antigravity.shared.markdown.MermaidRenderMode
import dev.antigravity.shared.model.AppLanguage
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
    val canvasArgb = if (isDarkMode) 0xFF0D0E12.toInt() else 0xFFFBFCFE.toInt()
    val signature = remember(source, isDarkMode, mode) {
        "$mode|$isDarkMode|${source.length}|${source.hashCode()}"
    }

    if (isInspection) {
        Box(modifier = modifier.background(Color(canvasArgb)))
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
                    // Disable native WebView zoom controls so the unified crisp-vector pinch + toolbar zoom never double-scales.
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
                                val containerH = obj.optDouble("containerHeight", 220.0)
                                    .roundToInt()
                                    .coerceIn(148, 384)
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
                        // Strict zero-CDN offline sandbox: block any external network request.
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
 * Floating bottom-right fullscreen zoom pill (`⤢ 全屏缩放` -> compact circular `⤢` after 2.8s).
 */
@Composable
private fun MermaidExpandMorphPill(
    label: String,
    resetToken: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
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
                animationSpec = spring(
                    dampingRatio = 0.84f,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            ),
        shape = CircleShape,
        color = colors.surfaceSheet.copy(alpha = 0.90f),
        border = BorderStroke(1.dp, colors.cardBorder),
        shadowElevation = 2.dp,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .height(32.dp)
                .padding(horizontal = if (isExpanded) 11.dp else 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.OpenInFull,
                contentDescription = label,
                tint = colors.accentPeriwinkle,
                modifier = Modifier.size(14.dp),
            )
            AnimatedVisibility(
                visible = isExpanded,
                enter = fadeIn() + expandHorizontally(),
                exit = fadeOut() + shrinkHorizontally(),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.5.sp,
                        ),
                        color = colors.accentPeriwinkle,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * Option A Mermaid Diagram Card for Android (1:1 parity with iOS `MarkdownMermaidCardView`):
 * - Offline bundled Mermaid.js rendering with subgraph, node auto-wrap & edge-label pills
 * - Readable horizontal panning for wide flowcharts + right-edge soft fade cue
 * - Auto-collapsing floating fullscreen zoom pill (`⤢ 全屏缩放` -> circular `⤢` after 2.8s)
 * - Unified fullscreen interactive zoom/pan canvas
 */
@Composable
internal fun MermaidDiagramCard(
    source: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAntigravityColors.current
    val isDarkMode = isSystemInDarkTheme()
    val isChinese = LocalAppLanguage.current == AppLanguage.ZH_HANS
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val metadata = remember(source) { MermaidDocumentBuilder.inspect(source) }
    val cachedInitial = remember(source, isDarkMode) { RenderedMermaidSvgCache.get(source, isDarkMode) }

    var showCode by remember(source) { mutableStateOf(false) }
    var didCopy by remember { mutableStateOf(false) }
    var diagramHeightDp by remember(source, isDarkMode) {
        mutableIntStateOf(cachedInitial?.containerHeightDp ?: 220)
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

    val canvasColor = if (isDarkMode) Color(0xFF0D0E12) else Color(0xFFFBFCFE)
    val displayingCode = showCode || !renderError.isNullOrEmpty()

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("mermaid-diagram-card"),
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceCodeBlock,
        border = BorderStroke(1.dp, colors.cardBorder),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Compact Card Header (no redundant expand icon; floating morph pill owns fullscreen)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceSelectionTint.copy(alpha = 0.7f))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AccountTree,
                    contentDescription = tr("Mermaid Diagram", "Mermaid 图表"),
                    tint = colors.accentPeriwinkle,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "mermaid",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = colors.inkSecondary,
                    maxLines = 1,
                )
                Surface(
                    shape = CircleShape,
                    color = colors.accentPeriwinkle.copy(alpha = 0.12f),
                ) {
                    Text(
                        text = metadata.compactBadge(isChinese = isChinese),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 10.5.sp,
                        ),
                        color = colors.accentPeriwinkle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                if (renderError == null) {
                    Surface(
                        shape = CircleShape,
                        color = colors.surfaceElevated,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { showCode = !showCode },
                    ) {
                        Text(
                            text = if (showCode) tr("Diagram", "图表") else tr("Code", "源码"),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.inkLabel,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = colors.surfaceElevated,
                    modifier = Modifier
                        .clip(CircleShape)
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
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = if (didCopy) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            contentDescription = tr("Copy", "复制"),
                            tint = if (didCopy) colors.statusDone else colors.accentPeriwinkle,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = if (didCopy) tr("Copied", "已复制") else tr("Copy", "复制"),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (didCopy) colors.statusDone else colors.accentPeriwinkle,
                        )
                    }
                }
            }

            HorizontalDivider(color = colors.subtleDivider)

            if (displayingCode) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (renderError != null) {
                        Row(
                            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = colors.inkSecondary,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = tr(
                                    "Showing Mermaid source (diagram syntax couldn't be rendered)",
                                    "已回退为源码展示（当前图表语法暂无法渲染）",
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.inkSecondary,
                            )
                        }
                    }
                    SelectionContainer {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(12.dp),
                        ) {
                            Text(
                                text = source.trim(),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.5.sp,
                                ),
                                color = colors.inkReading,
                            )
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(diagramHeightDp.coerceIn(148, 384).dp)
                        .background(canvasColor),
                ) {
                    MermaidInteractiveWebView(
                        source = source,
                        isDarkMode = isDarkMode,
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

                    // Right-edge fade mask signaling more horizontal content
                    if (canScrollHorizontally && !atRightEdge && !isRendering) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxHeight()
                                .width(34.dp)
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(Color.Transparent, canvasColor.copy(alpha = 0.92f)),
                                    ),
                                ),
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
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = colors.accentPeriwinkle,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = tr("Rendering diagram…", "正在渲染流程图…"),
                                style = MaterialTheme.typography.labelMedium,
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
                                .padding(end = 10.dp, bottom = 10.dp),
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

@Composable
private fun MermaidFullScreenDialog(
    source: String,
    metadata: MermaidDiagramMetadata,
    cachedDiagram: CachedAndroidMermaidDiagram?,
    onDismiss: () -> Unit,
) {
    val colors = LocalAntigravityColors.current
    val isDarkMode = isSystemInDarkTheme()
    val isChinese = LocalAppLanguage.current == AppLanguage.ZH_HANS
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var showCode by remember { mutableStateOf(false) }
    var didCopy by remember { mutableStateOf(false) }
    var currentZoom by remember { mutableDoubleStateOf(1.0) }
    var zoomCommand by remember { mutableStateOf<AndroidMermaidZoomCommand?>(null) }
    var commandSeq by remember { mutableLongStateOf(0L) }
    var activeCached by remember { mutableStateOf(cachedDiagram) }
    var renderError by remember { mutableStateOf<String?>(null) }

    val canvasColor = if (isDarkMode) Color(0xFF0D0E12) else Color(0xFFFBFCFE)
    val zoomPercentText = "${(currentZoom * 100.0).roundToInt()}%"

    fun dispatchZoom(action: AndroidMermaidZoomAction) {
        commandSeq += 1L
        zoomCommand = AndroidMermaidZoomCommand(commandSeq, action)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = canvasColor,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceCard)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Mermaid ${metadata.kind.localizedLabel(isChinese = isChinese)}",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.inkReading,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!showCode && renderError == null) {
                        Surface(
                            shape = CircleShape,
                            color = colors.surfaceElevated,
                        ) {
                            Text(
                                text = zoomPercentText,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = colors.inkSecondary,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    TextButton(
                        onClick = { showCode = !showCode },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = if (showCode) tr("Diagram", "图表") else tr("Code", "源码"),
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.inkLabel,
                        )
                    }

                    TextButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(source))
                            didCopy = true
                            scope.launch {
                                delay(1500L)
                                didCopy = false
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = if (didCopy) tr("Copied", "已复制") else tr("Copy", "复制"),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (didCopy) colors.statusDone else colors.accentPeriwinkle,
                        )
                    }

                    TextButton(
                        onClick = onDismiss,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = tr("Done", "完成"),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.accentPeriwinkle,
                        )
                    }
                }

                HorizontalDivider(color = colors.subtleDivider)

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(canvasColor),
                ) {
                    if (showCode || renderError != null) {
                        SelectionContainer {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .horizontalScroll(rememberScrollState())
                                    .padding(16.dp),
                            ) {
                                Text(
                                    text = source,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 13.sp,
                                    ),
                                    color = colors.inkReading,
                                )
                            }
                        }
                    } else {
                        MermaidInteractiveWebView(
                            source = source,
                            isDarkMode = isDarkMode,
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

                        // Floating Material 3 Bottom Zoom Toolbar (`−` | `适配` | `100%` | `+`)
                        Surface(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 18.dp),
                            shape = CircleShape,
                            color = colors.surfaceSheet.copy(alpha = 0.92f),
                            border = BorderStroke(1.dp, colors.cardBorder),
                            shadowElevation = 4.dp,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .clickable { dispatchZoom(AndroidMermaidZoomAction.ZOOM_OUT) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Remove,
                                        contentDescription = tr("Zoom Out", "缩小"),
                                        tint = colors.inkReading,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }

                                Surface(
                                    shape = CircleShape,
                                    color = colors.surfaceElevated,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { dispatchZoom(AndroidMermaidZoomAction.FIT) },
                                ) {
                                    Text(
                                        text = tr("Fit", "适配"),
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.inkReading,
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { dispatchZoom(AndroidMermaidZoomAction.RESET_100) }
                                        .padding(horizontal = 9.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "100%",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = colors.accentPeriwinkle,
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .clickable { dispatchZoom(AndroidMermaidZoomAction.ZOOM_IN) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = tr("Zoom In", "放大"),
                                        tint = colors.inkReading,
                                        modifier = Modifier.size(16.dp),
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
