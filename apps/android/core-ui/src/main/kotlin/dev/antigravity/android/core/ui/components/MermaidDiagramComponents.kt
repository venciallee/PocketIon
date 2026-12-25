package dev.antigravity.android.core.ui.components

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import dev.antigravity.android.core.ui.icons.LineGlyphs
import dev.antigravity.android.core.ui.icons.ReplyGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.markdown.MermaidDiagramMetadata
import dev.antigravity.shared.markdown.MermaidDocumentBuilder
import dev.antigravity.shared.markdown.MermaidRenderMode
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.TopBarPolicy
import java.io.ByteArrayInputStream
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

private const val MERMAID_VIRTUAL_ORIGIN = "https://antigravity.local/"
private const val MERMAID_SCRIPT_URL = "https://antigravity.local/mermaid.min.js"

/** Provided by virtualized document containers so cold Mermaid WebViews defer loads mid-fling. */
internal val LocalMarkdownScrollingActive = compositionLocalOf<(() -> Boolean)?> { null }

/** Caches the bundled 2.5 MB `assets/mermaid.min.js` bytes once per process so WebViews never re-unzip APK assets. */
private object MermaidAssetScriptCache {
    @Volatile
    private var bytes: ByteArray? = null

    fun readBytes(context: Context): ByteArray? {
        bytes?.let { return it }
        return synchronized(this) {
            bytes?.let { return it }
            runCatching {
                context.applicationContext.assets.open("mermaid.min.js").use { it.readBytes() }
            }.getOrNull()?.also { bytes = it }
        }
    }
}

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
    @Volatile var picture: MermaidPicture? = null,
    @Volatile var onEventJson: ((String) -> Unit)? = null,
    @Volatile var activeSignature: String? = null,
) {
    @JavascriptInterface
    fun onEvent(json: String) {
        val emittedForSignature = activeSignature
        mainHandler.post {
            if (emittedForSignature == activeSignature) {
                onEventJson?.invoke(json)
            }
        }
    }

    /** Megabytes of text for a large diagram, so it stays off the main thread. */
    @JavascriptInterface
    fun onPicture(dataUrl: String) {
        picture?.receive(dataUrl)
    }
}

/**
 * Bounded warm `WebView` pool for inline Mermaid cards so `LazyColumn` scroll recycling reuses
 * already-initialized WebViews (and warm DOM surfaces matching the same diagram signature)
 * instead of cold-creating and destroying Chromium WebViews on every scroll pass.
 */
@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
private object AndroidMermaidWebViewPool {
    private const val MAX_IDLE = 4

    class PooledWebView(
        val contextWrapper: MutableContextWrapper,
        val webView: MermaidPanWebView,
        val bridge: MermaidJsBridge,
        var lastSignature: String? = null,
    )

    private val idlePool = ArrayDeque<PooledWebView>()

    @Synchronized
    fun hasIdleEntry(): Boolean = idlePool.isNotEmpty()

    @Synchronized
    fun acquire(
        context: Context,
        preferredSignature: String,
    ): Pair<PooledWebView, Boolean> {
        val matchIdx = idlePool.indexOfLast { it.lastSignature == preferredSignature }
        val entry: PooledWebView
        val matchedWarm: Boolean
        if (matchIdx >= 0) {
            entry = idlePool.removeAt(matchIdx)
            matchedWarm = true
        } else if (idlePool.isNotEmpty()) {
            entry = idlePool.removeFirst()
            matchedWarm = false
        } else {
            entry = createEntry(context)
            matchedWarm = false
        }
        entry.contextWrapper.baseContext = context
        (entry.webView.parent as? ViewGroup)?.removeView(entry.webView)
        return entry to matchedWarm
    }

    @Synchronized
    fun release(entry: PooledWebView, loadedSignature: String?) {
        entry.bridge.onEventJson = null
        entry.bridge.picture = null
        entry.bridge.activeSignature = null
        entry.webView.alpha = 1f
        entry.webView.setOnLongClickListener(null)
        (entry.webView.parent as? ViewGroup)?.removeView(entry.webView)
        entry.contextWrapper.baseContext = entry.contextWrapper.applicationContext
        entry.lastSignature = loadedSignature
        if (idlePool.size >= MAX_IDLE) {
            val evicted = idlePool.removeFirst()
            destroyEntry(evicted)
        }
        idlePool.addLast(entry)
    }

    @Synchronized
    fun drainAll() {
        while (idlePool.isNotEmpty()) {
            destroyEntry(idlePool.removeFirst())
        }
    }

    private fun destroyEntry(entry: PooledWebView) {
        runCatching {
            entry.bridge.onEventJson = null
            entry.bridge.picture = null
            entry.webView.removeJavascriptInterface("AntigravityMermaidBridge")
            entry.webView.stopLoading()
            entry.webView.loadUrl("about:blank")
            entry.webView.destroy()
        }
    }

    private fun createEntry(context: Context): PooledWebView {
        val wrapper = MutableContextWrapper(context.applicationContext)
        val bridge = MermaidJsBridge(Handler(Looper.getMainLooper()))
        val webView = MermaidPanWebView(wrapper).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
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
                        val bytes = MermaidAssetScriptCache.readBytes(wrapper)
                        return if (bytes != null) {
                            WebResourceResponse(
                                "application/javascript",
                                "UTF-8",
                                ByteArrayInputStream(bytes),
                            )
                        } else {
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
        }
        return PooledWebView(contextWrapper = wrapper, webView = webView, bridge = bridge)
    }
}

/** Makes a picture of the whole diagram that a web view shows, whatever part of it is on screen. */
private class MermaidPicture {
    var webView: WebView? = null

    @Volatile
    private var pending: CompletableDeferred<String>? = null

    fun receive(dataUrl: String) {
        pending?.complete(dataUrl)
    }

    /** The diagram on [background] as a PNG, or `null` if it can't be made. */
    suspend fun png(background: Color): ByteArray? {
        val view = webView ?: return null
        val drawn = CompletableDeferred<String>()
        pending = drawn
        try {
            val css = "#%06X".format(background.toArgb() and 0xFFFFFF)
            view.evaluateJavascript("$MERMAID_PICTURE_SCRIPT('$css');", null)
            val dataUrl = withTimeoutOrNull(PICTURE_TIMEOUT_MS) { drawn.await() } ?: return null
            if (dataUrl.isEmpty()) return null
            return withContext(Dispatchers.Default) {
                runCatching { Base64.decode(dataUrl.substringAfter("data:image/png;base64,"), Base64.DEFAULT) }.getOrNull()
            }
        } finally {
            pending = null
        }
    }

    private companion object {
        const val PICTURE_TIMEOUT_MS = 10_000L
    }
}

/**
 * Draws the diagram again at its natural size, three pixels to a point, with 24 around it: at most 4096 pixels long and
 * 12 megapixels in all. The page's own styles go along, and nothing is loaded.
 */
private const val MERMAID_PICTURE_SCRIPT = """
(function (background) {
  var MARGIN = 24, DENSITY = 3, MAX_SIDE = 4096, MAX_PIXELS = 12000000;
  var SVG = 'http://www.w3.org/2000/svg';
  function send(dataUrl) { window.AntigravityMermaidBridge.onPicture(dataUrl); }
  try {
    var diagram = document.querySelector('#diagram svg');
    var box = diagram.viewBox.baseVal;
    var width = box.width + MARGIN * 2, height = box.height + MARGIN * 2;
    var scale = Math.min(DENSITY, MAX_SIDE / Math.max(width, height), Math.sqrt(MAX_PIXELS / (width * height)));
    var page = document.createElementNS(SVG, 'svg');
    page.setAttribute('width', width * scale);
    page.setAttribute('height', height * scale);
    page.setAttribute('viewBox', '0 0 ' + width + ' ' + height);
    var style = document.createElementNS(SVG, 'style');
    style.textContent = document.querySelector('head style').textContent;
    page.appendChild(style);
    var holder = document.createElementNS(SVG, 'g');
    holder.setAttribute('id', 'diagram');
    var copy = diagram.cloneNode(true);
    copy.setAttribute('x', MARGIN);
    copy.setAttribute('y', MARGIN);
    copy.setAttribute('width', box.width);
    copy.setAttribute('height', box.height);
    copy.style.width = box.width + 'px';
    copy.style.height = box.height + 'px';
    holder.appendChild(copy);
    page.appendChild(holder);
    var image = new Image();
    image.onerror = function () { send(''); };
    image.onload = function () {
      try {
        var canvas = document.createElement('canvas');
        canvas.width = Math.round(width * scale);
        canvas.height = Math.round(height * scale);
        var context = canvas.getContext('2d');
        context.fillStyle = background;
        context.fillRect(0, 0, canvas.width, canvas.height);
        context.drawImage(image, 0, 0, canvas.width, canvas.height);
        send(canvas.toDataURL('image/png'));
      } catch (error) { send(''); }
    };
    image.src = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(new XMLSerializer().serializeToString(page));
  } catch (error) { send(''); }
})"""

/** Hands the picture to the system's share sheet. `false` if there is no picture or nothing can take it. */
private suspend fun shareMermaidPicture(context: Context, png: ByteArray?, name: String): Boolean {
    if (png == null) return false
    return try {
        val file = withContext(Dispatchers.IO) {
            ArtifactPreviewFileProvider.writeShareableFile(context, "${name.replace('/', '-')}.png", png)
        }
        val uri = FileProvider.getUriForFile(context, ArtifactPreviewFileProvider.authority(context), file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // The share sheet shows the picture itself.
        send.clipData = ClipData.newUri(context.contentResolver, name, uri)
        val chooser = Intent.createChooser(send, name)
        val activity = context.findActivity()
        if (activity == null) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        (activity ?: context).startActivity(chooser)
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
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
    picture: MermaidPicture? = null,
    onReady: (CachedAndroidMermaidDiagram) -> Unit,
    onScrollEdgeChange: (Boolean, Boolean) -> Unit,
    onZoomChange: (Double) -> Unit = {},
    onRequestFullscreen: () -> Unit = {},
    onHold: (() -> Unit)? = null,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isInspection = LocalInspectionMode.current
    val isScrollingActive = LocalMarkdownScrollingActive.current
    val canvasArgb = if (transparentBackground) android.graphics.Color.TRANSPARENT else canvasColor.toArgb()
    val signature = remember(source, isDarkMode, mode) {
        "$mode|$isDarkMode|${source.length}|${source.hashCode()}"
    }

    if (isInspection) {
        Box(modifier = modifier.background(if (transparentBackground) Color.Transparent else canvasColor))
        return
    }

    val isFullscreen = mode == MermaidRenderMode.FULLSCREEN_INTERACTIVE
    var pooledRef by remember { mutableStateOf<AndroidMermaidWebViewPool.PooledWebView?>(null) }
    var lastLoadedSignature by remember { mutableStateOf("") }
    var lastZoomCommandId by remember { mutableLongStateOf(-1L) }
    var canScrollXState by remember { mutableStateOf(cachedDiagram?.canScrollX ?: false) }
    var readyToLoadCold by remember(signature) {
        mutableStateOf(isFullscreen || cachedDiagram != null || isScrollingActive?.invoke() != true)
    }

    val latestSignature = remember { mutableStateOf(signature) }.apply { value = signature }
    val latestOnReady = remember { mutableStateOf(onReady) }.apply { value = onReady }
    val latestOnScrollEdge = remember { mutableStateOf(onScrollEdgeChange) }.apply { value = onScrollEdgeChange }
    val latestOnZoom = remember { mutableStateOf(onZoomChange) }.apply { value = onZoomChange }
    val latestOnFullscreen = remember { mutableStateOf(onRequestFullscreen) }.apply { value = onRequestFullscreen }
    val latestOnHold = remember { mutableStateOf(onHold) }.apply { value = onHold }
    val latestOnError = remember { mutableStateOf(onError) }.apply { value = onError }

    LaunchedEffect(signature, readyToLoadCold) {
        if (readyToLoadCold) return@LaunchedEffect
        repeat(8) {
            delay(90L)
            if (isScrollingActive?.invoke() != true) {
                readyToLoadCold = true
                return@LaunchedEffect
            }
        }
        readyToLoadCold = true
    }

    DisposableEffect(Unit) {
        onDispose {
            picture?.webView = null
            picture?.receive("")
            val entry = pooledRef
            pooledRef = null
            if (entry != null) {
                if (isFullscreen) {
                    runCatching {
                        entry.bridge.onEventJson = null
                        entry.bridge.picture = null
                        entry.webView.removeJavascriptInterface("AntigravityMermaidBridge")
                        entry.webView.stopLoading()
                        entry.webView.loadUrl("about:blank")
                        entry.webView.destroy()
                    }
                } else {
                    AndroidMermaidWebViewPool.release(
                        entry = entry,
                        loadedSignature = lastLoadedSignature.takeIf { it.isNotEmpty() },
                    )
                }
            }
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            val (entry, matchedWarm) = if (isFullscreen) {
                // Fullscreen WebView gets an unpooled instance with isolated lifecycle and PNG capture.
                val fresh = AndroidMermaidWebViewPool.acquire(ctx, "__fullscreen_fresh__").first
                fresh to false
            } else {
                AndroidMermaidWebViewPool.acquire(ctx, signature)
            }
            entry.bridge.picture = picture
            entry.bridge.activeSignature = signature
            entry.bridge.onEventJson = handler@{ rawJson ->
                if (entry.bridge.activeSignature != latestSignature.value) return@handler
                runCatching {
                    val obj = JSONObject(rawJson)
                    when (obj.optString("type")) {
                        "ready" -> {
                            entry.webView.alpha = 1f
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
                            entry.webView.horizontalPanEnabled = canScrollX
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
                            entry.webView.horizontalPanEnabled = canScrollX
                            latestOnScrollEdge.value(canScrollX, atRightEdge)
                        }
                        "zoom" -> {
                            latestOnZoom.value(obj.optDouble("zoom", 1.0))
                        }
                        "requestFullscreen" -> {
                            latestOnFullscreen.value()
                        }
                        "error" -> {
                            entry.webView.alpha = 1f
                            latestOnError.value(obj.optString("message", "Mermaid render failed"))
                        }
                    }
                }
            }
            if (matchedWarm) {
                lastLoadedSignature = signature
                readyToLoadCold = true
                entry.webView.alpha = 1f
            } else if (!isFullscreen && cachedDiagram == null) {
                entry.webView.alpha = 0f
            }
            entry.webView.apply {
                setBackgroundColor(canvasArgb)
                fullscreenMode = isFullscreen
                horizontalPanEnabled = canScrollXState
                isVerticalScrollBarEnabled = isFullscreen
                isHorizontalScrollBarEnabled = true
                if (!isFullscreen) {
                    // The view takes the touch before the reply around it can feel a hold.
                    setOnLongClickListener {
                        latestOnHold.value?.invoke()
                        latestOnHold.value != null
                    }
                } else {
                    setOnLongClickListener(null)
                }
                pooledRef = entry
                picture?.webView = this
            }
        },
        update = { wv ->
            wv.setBackgroundColor(canvasArgb)
            wv.fullscreenMode = isFullscreen
            wv.horizontalPanEnabled = canScrollXState
            pooledRef?.bridge?.activeSignature = signature
            if (lastLoadedSignature != signature && cachedDiagram == null && !isFullscreen) {
                wv.alpha = 0f
            }
            if (lastLoadedSignature != signature && (readyToLoadCold || cachedDiagram != null)) {
                lastLoadedSignature = signature
                val cached = cachedDiagram
                if (cached != null || isFullscreen) {
                    wv.alpha = 1f
                }
                wv.stopLoading()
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

internal suspend fun prewarmMermaidRuntimeAssets(context: Context) {
    val appContext = context.applicationContext
    withContext(Dispatchers.IO) {
        MermaidAssetScriptCache.readBytes(appContext)
    }
}

private val DIAGRAM_EDGE_FADE = 34.dp

/** Wider than the reply, or drawn smaller than it is. */
private val CachedAndroidMermaidDiagram.isCut: Boolean
    get() = canScrollX || naturalHeight + 24 > containerHeightDp + 1

/**
 * A diagram on the one plain surface: drag it sideways, hold it for its source. Expand is there only if it doesn't fit.
 * What can't be drawn is shown as the code it is.
 */
@Composable
internal fun MermaidDiagramCard(
    source: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPocketIonStyle.current.colors
    val isDarkMode = colors.isDark
    val clipboard = LocalClipboardManager.current
    val cachedInitial = remember(source, isDarkMode) { RenderedMermaidSvgCache.get(source, isDarkMode) }
    var diagram by remember(source, isDarkMode) { mutableStateOf(cachedInitial) }
    var diagramHeightDp by remember(source, isDarkMode) {
        mutableIntStateOf(cachedInitial?.containerHeightDp ?: 220)
    }
    var hasMoreAtRight by remember(source, isDarkMode) { mutableStateOf(cachedInitial?.canScrollX ?: false) }
    var didFail by remember(source, isDarkMode) { mutableStateOf(false) }
    var showsMenu by remember { mutableStateOf(false) }
    var showsFullScreen by rememberSaveable { mutableStateOf(false) }
    var startsWithSource by rememberSaveable { mutableStateOf(false) }

    if (didFail) {
        Column(modifier = modifier.testTag("mermaid-diagram-card")) {
            PocketIonMarkdownCodeBlockCard(language = "mermaid", code = source)
            ReplyCaption(tr("This diagram couldn't be drawn", "这张图表无法绘制"))
        }
        return
    }

    val isScrollingActive = LocalMarkdownScrollingActive.current
    var allowColdMount by remember(source, isDarkMode) {
        mutableStateOf(
            cachedInitial != null ||
                isScrollingActive?.invoke() != true ||
                AndroidMermaidWebViewPool.hasIdleEntry(),
        )
    }

    LaunchedEffect(source, isDarkMode, allowColdMount) {
        if (allowColdMount) return@LaunchedEffect
        repeat(8) {
            delay(90L)
            if (isScrollingActive?.invoke() != true || AndroidMermaidWebViewPool.hasIdleEntry()) {
                allowColdMount = true
                return@LaunchedEffect
            }
        }
        allowColdMount = true
    }

    val height = diagramHeightDp.coerceIn(148, 340).dp
    val shown = diagram
    ReplySurface(modifier = modifier.testTag("mermaid-diagram-card")) {
        if (allowColdMount || shown != null) {
            MermaidInteractiveWebView(
                source = source,
                isDarkMode = isDarkMode,
                canvasColor = colors.surfaceReply,
                mode = MermaidRenderMode.INLINE_READABLE_PAN,
                cachedDiagram = shown,
                onReady = { rendered ->
                    if (rendered.svg.isNotEmpty()) {
                        RenderedMermaidSvgCache.put(source, isDarkMode, rendered)
                    }
                    diagram = rendered
                    if (abs(diagramHeightDp - rendered.containerHeightDp) > 2) {
                        diagramHeightDp = rendered.containerHeightDp
                    }
                    hasMoreAtRight = rendered.canScrollX
                },
                onScrollEdgeChange = { canScroll, isAtRightEdge -> hasMoreAtRight = canScroll && !isAtRightEdge },
                onRequestFullscreen = {
                    startsWithSource = false
                    showsFullScreen = true
                },
                onHold = { showsMenu = true },
                onError = { didFail = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(height),
            )
        }
        if (shown == null) {
            ReplyLoading(name = tr("Diagram", "图表"), height = height)
        } else {
            if (hasMoreAtRight) {
                val fade = remember(colors) {
                    Brush.horizontalGradient(listOf(colors.surfaceReply.copy(alpha = 0f), colors.surfaceReply))
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .width(DIAGRAM_EDGE_FADE)
                        .height(height)
                        .background(fade),
                )
            }
            if (shown.isCut) {
                ReplyExpandCapsule(
                    onClick = {
                        startsWithSource = false
                        showsFullScreen = true
                    },
                    label = tr("Expand the diagram", "展开图表"),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp)
                        // Lines of the diagram don't show through the button.
                        .background(colors.surfaceReply, CircleShape)
                        .testTag("mermaid-expand-fullscreen-pill"),
                )
            }
        }
        if (showsMenu) {
            ReplyActionMenu(
                actions = listOf(
                    ReplyHoldAction(tr("View source", "查看源码")) {
                        startsWithSource = true
                        showsFullScreen = true
                    },
                    ReplyHoldAction(tr("Copy source", "复制源码")) { clipboard.setText(AnnotatedString(source)) },
                ),
                onDismiss = { showsMenu = false },
            )
        }
    }

    if (showsFullScreen) {
        MermaidFullScreenDialog(
            source = source,
            metadata = remember(source) { MermaidDocumentBuilder.inspect(source) },
            cachedDiagram = RenderedMermaidSvgCache.get(source, isDarkMode) ?: shown,
            showsSource = startsWithSource,
            onDismiss = { showsFullScreen = false },
        )
    }
}

/**
 * PocketIon v2 Mermaid Fullscreen Interactive Canvas (Board 080):
 * - `surfaceCodeBlock` background with subtle `18dp` radial dot grid.
 * - The bar of everything opened full screen: close, "Diagram" and its kind, its source, and what fits what is shown:
 *   Share for the diagram (a picture of all of it), Copy for the source.
 * - Floating bottom `48dp` pill (`−` | `125%` mono | `+` | divider | `Fit`).
 */
@Composable
private fun MermaidFullScreenDialog(
    source: String,
    metadata: MermaidDiagramMetadata,
    cachedDiagram: CachedAndroidMermaidDiagram?,
    showsSource: Boolean,
    onDismiss: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val isDarkMode = colors.isDark
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picture = remember { MermaidPicture() }
    val kindLabel = metadata.kind.localizedLabel(isChinese = LocalAppLanguage.current == AppLanguage.ZH_HANS)
    val shareFailed = tr("Couldn't share the diagram", "无法分享这张图表")

    var isSharing by remember { mutableStateOf(false) }
    var showCode by remember { mutableStateOf(showsSource) }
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
        PocketIonFullScreenZoomContainer(
            transitionKey = source.hashCode(),
            onDismiss = onDismiss,
        ) { dismissWithTransition ->
            PocketIonDocumentViewerFrame(
                title = tr("Diagram", "图表"),
                subtitle = kindLabel,
                onDismiss = dismissWithTransition,
                containerColor = canvasColor,
                containerTestTag = "mermaid-fullscreen-dialog",
                closeTestTag = "mermaid-fullscreen-close",
                topBarActions = {
                    if (renderError == null) {
                        PocketIonTextActionButton(
                            text = if (showCode) tr("Diagram", "图表") else tr("Code", "源码"),
                            onClick = { showCode = !showCode },
                            size = PocketIonButtonSize.SMALL_40,
                            tint = colors.inkReading,
                        )
                    }
                    if (showCode || renderError != null) {
                        ReplyBarButton(
                            icon = if (didCopy) ReplyGlyphs.Check else ReplyGlyphs.Copy,
                            label = if (didCopy) tr("Copied", "已复制") else tr("Copy", "复制"),
                            onClick = {
                                clipboard.setText(AnnotatedString(source))
                                didCopy = true
                                scope.launch {
                                    delay(1500L)
                                    didCopy = false
                                }
                            },
                        )
                    } else if (!activeCached?.svg.isNullOrEmpty()) {
                        ReplyBarButton(
                            icon = ReplyGlyphs.Share,
                            label = tr("Share", "分享"),
                            onClick = {
                                if (!isSharing) {
                                    isSharing = true
                                    scope.launch {
                                        try {
                                            if (!shareMermaidPicture(context, picture.png(canvasColor), kindLabel)) {
                                                Toast.makeText(context, shareFailed, Toast.LENGTH_SHORT).show()
                                            }
                                        } finally {
                                            isSharing = false
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.testTag("mermaid-fullscreen-share"),
                        )
                    }
                },
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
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
                                    .padding(horizontal = spacing.s16)
                                    .padding(top = TopBarPolicy.contentTop().dp, bottom = spacing.s16),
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
                            picture = picture,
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
                                        imageVector = LineGlyphs.Plus,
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
