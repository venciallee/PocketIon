package dev.antigravity.android.core.ui.components

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.text.format.Formatter
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import dev.antigravity.android.core.ui.icons.toMaterialIcon
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.markdown.AntigravityMarkdownParser
import dev.antigravity.shared.markdown.InlineEmbedSizingPolicy
import dev.antigravity.shared.markdown.MarkdownDesktopOnlyLinkKind
import dev.antigravity.shared.markdown.MarkdownEmbedKind
import dev.antigravity.shared.model.CloudRelayWebNavigationPolicy
import dev.antigravity.shared.model.EmbedFileCategory
import dev.antigravity.shared.model.EmbedResourceSource
import dev.antigravity.shared.model.ResolvedEmbedResource
import dev.antigravity.shared.model.SemanticIcon
import java.io.ByteArrayInputStream
import java.io.File
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Signals to inline rich-media embeds (e.g., pooled HTML/SVG WebViews) that their enclosing
 * `LazyColumn` is actively dragging or flinging so cold WebView content loads defer until scroll
 * settles, while warm pooled signature hits still attach immediately with 0ms delay.
 */
val LocalIsParentListScrolling = compositionLocalOf { false }

/**
 * Bounded in-memory cache of rendered inline PDF thumbnail strips so scrolling off-screen and back
 * never re-writes temp files or re-runs `PdfRenderer` on the same PDF bytes.
 */
object AndroidPdfThumbnailCache {
    private const val MAX_ENTRIES = 24

    internal data class Entry(
        val thumbnails: List<ImageBitmap>,
        val totalPages: Int,
    )

    private val cache = object : LinkedHashMap<String, Entry>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean =
            size > MAX_ENTRIES
    }

    internal fun keyFor(bytes: ByteArray): String {
        val sampleStep = (bytes.size / 64).coerceAtLeast(1)
        var h = bytes.size
        var i = 0
        while (i < bytes.size) {
            h = h * 31 + bytes[i].toInt()
            i += sampleStep
        }
        return "${bytes.size}:$h"
    }

    internal fun peek(key: String): Entry? = synchronized(cache) { cache[key] }

    internal fun put(key: String, entry: Entry) {
        synchronized(cache) {
            cache[key] = entry
        }
    }

    fun clearAll() {
        synchronized(cache) {
            cache.clear()
        }
    }
}

/**
 * Bounded in-memory cache of measured inline HTML/SVG WebView heights (in dp) so recycled chat
 * cells mount at their exact height on Frame 0 without jumping during scroll (1:1 parity with iOS
 * `InlineEmbedHeightCache`).
 */
object AndroidInlineEmbedHeightCache {
    private const val MAX_ENTRIES = 128

    private val cache = object : LinkedHashMap<String, Int>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?): Boolean =
            size > MAX_ENTRIES
    }

    fun height(key: String): Int? = synchronized(cache) { cache[key] }

    fun setHeight(key: String, heightDp: Int) {
        if (heightDp < 40) return
        synchronized(cache) {
            cache[key] = heightDp.coerceAtMost(InlineEmbedSizingPolicy.MAX_MEASURED_CONTENT_HEIGHT)
        }
    }

    fun clearAll() {
        synchronized(cache) {
            cache.clear()
        }
    }
}

/**
 * Injects adaptive Light/Dark Antigravity theme CSS variables, responsive viewport meta, and
 * `ResizeObserver` height + fit-to-width layout bridge into agent-generated HTML/SVG widgets
 * (1:1 parity with iOS `AntigravityEmbedHTMLWrapper`).
 */
object AndroidEmbedHtmlWrapper {
    private const val BRIDGE_MARKER = "data-agy-theme-bridge"

    fun layoutBridgeScript(scaleToFitWidth: Boolean): String {
        val fitFlag = if (scaleToFitWidth) "true" else "false"
        return """
            (function() {
              if (window.__agyLayoutBridgeInstalled) return;
              window.__agyLayoutBridgeInstalled = true;
              var fitToWidth = $fitFlag;
              var lastPosted = -1;
              var lastAppliedScale = 1;
              var measuring = false;
              function measureContentSize(root, body, vw) {
                var cw = Math.max(root.scrollWidth || 0, body.scrollWidth || 0);
                if (fitToWidth && vw > 0) {
                  var minLeft = 0;
                  var maxRight = cw;
                  var queue = [body];
                  var visited = 0;
                  while (queue.length > 0 && visited < 400) {
                    var el = queue.shift();
                    visited++;
                    var cs = window.getComputedStyle(el);
                    if (!cs || cs.display === 'none' || cs.visibility === 'hidden' || cs.opacity === '0') continue;
                    var ox = cs.overflowX;
                    if (el !== body && (ox === 'auto' || ox === 'scroll' || cs.position === 'fixed')) continue;
                    if (el !== body) {
                      var r = el.getBoundingClientRect();
                      if (r.width > 2 && r.height > 2 && r.left >= -vw && r.right <= vw * 4) {
                        if (r.left < minLeft) minLeft = r.left;
                        if (r.right > maxRight) maxRight = r.right;
                      }
                    }
                    var kids = el.children;
                    if (kids) {
                      for (var i = 0; i < kids.length; i++) queue.push(kids[i]);
                    }
                  }
                  cw = Math.max(cw, Math.ceil(maxRight - Math.min(0, minLeft)));
                }
                var bodyRect = body.getBoundingClientRect();
                var bodyStyle = window.getComputedStyle(body);
                var mt = parseFloat(bodyStyle.marginTop) || 0;
                var mb = parseFloat(bodyStyle.marginBottom) || 0;
                var pb = parseFloat(bodyStyle.paddingBottom) || 0;
                var sy = window.scrollY || 0;
                var ch = Math.max(bodyRect.height + mt + mb, body.offsetHeight + mt + mb);
                var bKids = body.children;
                for (var j = 0; j < bKids.length; j++) {
                  var kr = bKids[j].getBoundingClientRect();
                  if (kr.height > 0) {
                    var kcs = window.getComputedStyle(bKids[j]);
                    var kb = kr.bottom + sy + (parseFloat(kcs.marginBottom) || 0) + pb;
                    if (kb > ch) ch = kb;
                  }
                }
                if (ch <= 0) {
                  ch = Math.max(root.scrollHeight || 0, body.scrollHeight || 0);
                }
                return { cw: cw, ch: ch };
              }
              function postHeight(force) {
                if (measuring) return;
                measuring = true;
                try {
                  var root = document.documentElement;
                  var body = document.body;
                  if (!root || !body) return;
                  if (fitToWidth && lastAppliedScale !== 1) {
                    body.style.zoom = '';
                    lastAppliedScale = 1;
                  }
                  var vw = root.clientWidth || window.innerWidth || 0;
                  var size = measureContentSize(root, body, vw);
                  var scale = 1;
                  if (fitToWidth && vw > 0 && size.cw > vw + 2) {
                    scale = Math.max(0.35, Math.min(1, vw / size.cw));
                    if (scale < 0.99) {
                      body.style.zoom = String(scale);
                      lastAppliedScale = scale;
                    }
                  }
                  var h = Math.ceil(size.ch * scale);
                  if (h > 0 && (force || Math.abs(h - lastPosted) > 2) && window.__agyEmbedBridge && typeof window.__agyEmbedBridge.postHeight === 'function') {
                    lastPosted = h;
                    window.__agyEmbedBridge.postHeight(h);
                  }
                } catch (e) {} finally {
                  measuring = false;
                }
              }
              window.__agyPostHeight = function() { postHeight(true); };
              window.addEventListener('load', function() { postHeight(false); });
              window.addEventListener('resize', function() { postHeight(false); });
              window.addEventListener('orientationchange', function() { postHeight(false); });
              if (typeof ResizeObserver !== 'undefined') {
                var ro = new ResizeObserver(function() { postHeight(false); });
                if (document.body) {
                  ro.observe(document.body);
                  postHeight(false);
                } else {
                  document.addEventListener('DOMContentLoaded', function() {
                    if (document.body) ro.observe(document.body);
                    postHeight(false);
                  });
                }
              } else if (document.readyState !== 'loading') {
                postHeight(false);
              }
              setTimeout(function() { postHeight(false); }, 120);
              setTimeout(function() { postHeight(false); }, 450);
            })();
        """.trimIndent()
    }

    private fun themeBridgeInjection(isDarkMode: Boolean, scaleToFitWidth: Boolean): String {
        val background = if (isDarkMode) "#08090A" else "#F4F5F8"
        val card = if (isDarkMode) "#1B1C1E" else "#FFFFFF"
        val popover = if (isDarkMode) "#222326" else "#FFFFFF"
        val foreground = if (isDarkMode) "#F0F1F4" else "#111318"
        val primary = if (isDarkMode) "#6EA4FF" else "#2F66E8"
        val primaryForeground = if (isDarkMode) "#08090A" else "#FFFFFF"
        val secondary = if (isDarkMode) "#1D1E20" else "#E6E9F2"
        val secondaryForeground = if (isDarkMode) "#E0E2E8" else "#1E46A8"
        val muted = if (isDarkMode) "#1D1E20" else "#EEF0F6"
        val mutedForeground = if (isDarkMode) "#969CA8" else "#5B6170"
        val destructive = if (isDarkMode) "#F87171" else "#CF372E"
        val border = if (isDarkMode) "rgba(255,255,255,0.08)" else "rgba(0,0,0,0.08)"
        val input = if (isDarkMode) "rgba(255,255,255,0.12)" else "rgba(0,0,0,0.12)"
        val colorSchemeCss = if (isDarkMode) "dark" else "light"
        val overflowXRule = if (scaleToFitWidth) "hidden" else "auto"
        val layoutBridge = layoutBridgeScript(scaleToFitWidth)

        return """
            <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=3.0">
            <style $BRIDGE_MARKER="$colorSchemeCss">
              :root {
                --background: $background;
                --card: $card;
                --card-foreground: $foreground;
                --popover: $popover;
                --popover-foreground: $foreground;
                --foreground: $foreground;
                --primary: $primary;
                --primary-foreground: $primaryForeground;
                --secondary: $secondary;
                --secondary-foreground: $secondaryForeground;
                --muted: $muted;
                --muted-foreground: $mutedForeground;
                --accent: $secondary;
                --accent-foreground: $foreground;
                --destructive: $destructive;
                --border: $border;
                --input: $input;
                --ring: $primary;
                color-scheme: $colorSchemeCss;
              }
              html, body {
                margin: 0;
                padding: 0;
                background: var(--background);
                color: var(--foreground);
                font-family: -apple-system, BlinkMacSystemFont, Roboto, sans-serif;
                max-width: 100%;
                overflow-x: $overflowXRule;
              }
              svg, img, canvas { max-width: 100%; height: auto; }
            </style>
            <script>
              $layoutBridge
            </script>
        """.trimIndent()
    }

    fun wrapHtml(rawHtml: String, isDarkMode: Boolean, scaleToFitWidth: Boolean = false): String {
        if (rawHtml.contains(BRIDGE_MARKER)) return rawHtml
        val injection = themeBridgeInjection(isDarkMode, scaleToFitWidth)
        val headIdx = rawHtml.indexOf("<head>", ignoreCase = true)
        if (headIdx >= 0) {
            val insertAt = headIdx + "<head>".length
            return rawHtml.substring(0, insertAt) + "\n" + injection + "\n" + rawHtml.substring(insertAt)
        }
        if (rawHtml.contains("<html", ignoreCase = true)) {
            return "$injection\n$rawHtml"
        }
        return "<!doctype html><html><head><meta charset=\"utf-8\">$injection</head><body>$rawHtml</body></html>"
    }

    fun wrapSvg(rawSvg: String, isDarkMode: Boolean, scaleToFitWidth: Boolean = false): String {
        val injection = themeBridgeInjection(isDarkMode, scaleToFitWidth)
        return """
            <!doctype html>
            <html>
            <head><meta charset="utf-8">$injection</head>
            <body style="display:flex;justify-content:center;align-items:center;padding:12px;box-sizing:border-box;">
              $rawSvg
            </body>
            </html>
        """.trimIndent()
    }
}

/**
 * Bounded warm pool of sandboxed inline Android `WebView` instances keyed by content signature,
 * eliminating synchronous Chromium `WebView(ctx)` creation and `destroy()` main-thread hitches
 * when scrolling past multiple `<agent-embed>` HTML/SVG widgets in Compose `LazyColumn`.
 */
object AndroidInlineWebViewPool {
    private const val MAX_IDLE = 4
    private const val HEIGHT_BRIDGE_NAME = "__agyEmbedBridge"
    private val mainHandler = Handler(Looper.getMainLooper())

    internal class DelegatingHeightBridge {
        @Volatile
        var onMeasuredHeight: ((Int) -> Unit)? = null

        @JavascriptInterface
        fun postHeight(rawHeight: Double) {
            if (!rawHeight.isFinite() || rawHeight < 40.0) return
            val targetHeight = (kotlin.math.ceil(rawHeight).toInt() + 4)
                .coerceIn(40, InlineEmbedSizingPolicy.MAX_MEASURED_CONTENT_HEIGHT)
            val callback = onMeasuredHeight ?: return
            mainHandler.post { callback(targetHeight) }
        }
    }

    internal class DelegatingSandboxWebViewClient : WebViewClient() {
        var onExternalUrl: ((String) -> Unit)? = null
        var allowedRemoteUrl: String? = null
        var injectLayoutBridgeOnFinish: Boolean = false

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            if (injectLayoutBridgeOnFinish && view != null) {
                view.evaluateJavascript(
                    AndroidEmbedHtmlWrapper.layoutBridgeScript(scaleToFitWidth = true),
                    null,
                )
            }
        }

        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            val url = request?.url?.toString()
            return when (
                CloudRelayWebNavigationPolicy.decideSandboxedEmbedNavigation(
                    rawUrl = url,
                    isMainFrame = request?.isForMainFrame ?: true,
                    isUserLinkTap = request?.hasGesture() == true,
                    allowedRemoteUrl = allowedRemoteUrl,
                )
            ) {
                CloudRelayWebNavigationPolicy.EmbedNavigationDecision.ALLOW_IN_WEBVIEW -> false
                CloudRelayWebNavigationPolicy.EmbedNavigationDecision.OPEN_EXTERNALLY -> {
                    if (!url.isNullOrBlank()) {
                        onExternalUrl?.invoke(url)
                    }
                    true
                }
                CloudRelayWebNavigationPolicy.EmbedNavigationDecision.BLOCK -> true
            }
        }

        override fun shouldInterceptRequest(
            view: WebView?,
            request: WebResourceRequest?,
        ): WebResourceResponse? {
            val url = request?.url?.toString()
            if (CloudRelayWebNavigationPolicy.shouldBlockSandboxedSubresource(url, allowedRemoteUrl)) {
                return WebResourceResponse(
                    "text/plain",
                    "UTF-8",
                    403,
                    "Forbidden",
                    emptyMap(),
                    ByteArrayInputStream(ByteArray(0)),
                )
            }
            return null
        }
    }

    internal data class PooledEntry(
        val webView: WebView,
        val client: DelegatingSandboxWebViewClient,
        val heightBridge: DelegatingHeightBridge,
        var lastSignature: String? = null,
    )

    private val idlePool = ArrayDeque<PooledEntry>()
    private var hasCreatedEntry = false

    @SuppressLint("SetJavaScriptEnabled")
    internal fun acquire(
        context: Context,
        preferredSignature: String?,
        surfaceBgColor: Int,
        remoteUrl: String?,
        onExternalUrl: (String) -> Unit,
        onMeasuredHeight: ((Int) -> Unit)?,
    ): Pair<PooledEntry, Boolean> {
        val matchIdx = if (preferredSignature != null) {
            idlePool.indexOfLast { it.lastSignature == preferredSignature }
        } else {
            -1
        }
        val (entry, matchedWarm) = when {
            matchIdx >= 0 -> idlePool.removeAt(matchIdx) to true
            idlePool.isNotEmpty() -> idlePool.removeFirst() to false
            else -> createEntry(context.applicationContext) to false
        }
        (entry.webView.parent as? ViewGroup)?.removeView(entry.webView)
        entry.webView.setBackgroundColor(surfaceBgColor)
        entry.client.allowedRemoteUrl = remoteUrl
        entry.client.onExternalUrl = onExternalUrl
        entry.client.injectLayoutBridgeOnFinish = onMeasuredHeight != null
        entry.heightBridge.onMeasuredHeight = onMeasuredHeight
        return entry to matchedWarm
    }

    internal fun release(entry: PooledEntry, loadedSignature: String?) {
        entry.client.onExternalUrl = null
        entry.client.allowedRemoteUrl = null
        entry.client.injectLayoutBridgeOnFinish = false
        entry.heightBridge.onMeasuredHeight = null
        (entry.webView.parent as? ViewGroup)?.removeView(entry.webView)
        entry.lastSignature = loadedSignature
        if (idlePool.size >= MAX_IDLE) {
            val evicted = idlePool.removeFirst()
            destroyEntry(evicted)
        }
        idlePool.addLast(entry)
    }

    fun trimMemory(clearAll: Boolean) {
        val targetSize = if (clearAll) 0 else (MAX_IDLE / 2)
        while (idlePool.size > targetSize) {
            destroyEntry(idlePool.removeFirst())
        }
    }

    /**
     * Creates the first inline `WebView` while a chat is idle. The first one in a process loads
     * Chromium; doing that when a card scrolls into view drops frames.
     */
    fun prewarm(context: Context) {
        if (hasCreatedEntry) return
        idlePool.addLast(createEntry(context.applicationContext))
    }

    internal fun idleCountForTesting(): Int = idlePool.size

    @SuppressLint("SetJavaScriptEnabled")
    private fun createEntry(appContext: Context): PooledEntry {
        hasCreatedEntry = true
        val client = DelegatingSandboxWebViewClient()
        val heightBridge = DelegatingHeightBridge()
        val wv = WebView(appContext).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            isNestedScrollingEnabled = false
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                @Suppress("DEPRECATION")
                allowFileAccessFromFileURLs = false
                @Suppress("DEPRECATION")
                allowUniversalAccessFromFileURLs = false
                builtInZoomControls = false
                displayZoomControls = false
                loadWithOverviewMode = true
                useWideViewPort = true
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }
            runCatching { CookieManager.getInstance().setAcceptThirdPartyCookies(this, false) }
            addJavascriptInterface(heightBridge, HEIGHT_BRIDGE_NAME)
            webViewClient = client
        }
        return PooledEntry(webView = wv, client = client, heightBridge = heightBridge, lastSignature = null)
    }

    private fun destroyEntry(entry: PooledEntry) {
        runCatching {
            entry.client.onExternalUrl = null
            entry.client.injectLayoutBridgeOnFinish = false
            entry.heightBridge.onMeasuredHeight = null
            (entry.webView.parent as? ViewGroup)?.removeView(entry.webView)
            entry.webView.stopLoading()
            entry.webView.loadUrl("about:blank")
            entry.webView.destroy()
        }
    }
}

/**
 * Sandboxed Android `WebView` for interactive HTML/SVG widgets and remote URL previews.
 * Disables local file/content URI access, routes top-level external links to the system browser,
 * and reuses warm pooled inline `WebView` instances via [AndroidInlineWebViewPool] during chat scroll.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SandboxedHtmlWidgetWebView(
    htmlContent: String?,
    remoteUrl: String?,
    isDarkMode: Boolean = isSystemInDarkTheme(),
    allowInternalScroll: Boolean = true,
    onMeasuredHeight: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val style = LocalPocketIonStyle.current
    val isParentListScrolling = LocalIsParentListScrolling.current
    var pooledEntryRef by remember { mutableStateOf<AndroidInlineWebViewPool.PooledEntry?>(null) }
    var standaloneWebViewRef by remember { mutableStateOf<WebView?>(null) }
    val signature = remember(htmlContent, remoteUrl, isDarkMode) {
        "$isDarkMode|${htmlContent.orEmpty().length}|${htmlContent.orEmpty().hashCode()}|${remoteUrl.orEmpty()}"
    }
    val surfaceBgColor = style.colors.canvasObsidian.toArgb()
    var lastLoadedSignature by remember { mutableStateOf("") }
    val openExternalUrl: (String) -> Unit = { url ->
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    DisposableEffect(allowInternalScroll) {
        onDispose {
            val pooled = pooledEntryRef
            if (pooled != null) {
                pooledEntryRef = null
                AndroidInlineWebViewPool.release(
                    entry = pooled,
                    loadedSignature = lastLoadedSignature.takeIf { it.isNotEmpty() },
                )
            }
            val standalone = standaloneWebViewRef
            if (standalone != null) {
                standaloneWebViewRef = null
                runCatching {
                    standalone.stopLoading()
                    standalone.loadUrl("about:blank")
                    standalone.destroy()
                }
            }
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            if (!allowInternalScroll) {
                val (entry, matchedWarm) = AndroidInlineWebViewPool.acquire(
                    context = ctx,
                    preferredSignature = signature,
                    surfaceBgColor = surfaceBgColor,
                    remoteUrl = remoteUrl,
                    onExternalUrl = openExternalUrl,
                    onMeasuredHeight = onMeasuredHeight,
                )
                pooledEntryRef = entry
                if (matchedWarm) {
                    lastLoadedSignature = signature
                    if (onMeasuredHeight != null) {
                        entry.webView.evaluateJavascript("window.__agyPostHeight && window.__agyPostHeight()", null)
                    }
                }
                entry.webView
            } else {
                WebView(ctx).apply {
                    setBackgroundColor(surfaceBgColor)
                    overScrollMode = View.OVER_SCROLL_NEVER
                    isVerticalScrollBarEnabled = true
                    isHorizontalScrollBarEnabled = true
                    isNestedScrollingEnabled = true
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        @Suppress("DEPRECATION")
                        allowFileAccessFromFileURLs = false
                        @Suppress("DEPRECATION")
                        allowUniversalAccessFromFileURLs = false
                        builtInZoomControls = true
                        displayZoomControls = false
                        loadWithOverviewMode = true
                        useWideViewPort = true
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    }
                    runCatching { CookieManager.getInstance().setAcceptThirdPartyCookies(this, false) }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val url = request?.url?.toString()
                            return when (
                                CloudRelayWebNavigationPolicy.decideSandboxedEmbedNavigation(
                                    rawUrl = url,
                                    isMainFrame = request?.isForMainFrame ?: true,
                                    isUserLinkTap = request?.hasGesture() == true,
                                    allowedRemoteUrl = remoteUrl,
                                )
                            ) {
                                CloudRelayWebNavigationPolicy.EmbedNavigationDecision.ALLOW_IN_WEBVIEW -> false
                                CloudRelayWebNavigationPolicy.EmbedNavigationDecision.OPEN_EXTERNALLY -> {
                                    if (!url.isNullOrBlank()) {
                                        openExternalUrl(url)
                                    }
                                    true
                                }
                                CloudRelayWebNavigationPolicy.EmbedNavigationDecision.BLOCK -> true
                            }
                        }

                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): WebResourceResponse? {
                            val url = request?.url?.toString()
                            if (CloudRelayWebNavigationPolicy.shouldBlockSandboxedSubresource(url, remoteUrl)) {
                                return WebResourceResponse(
                                    "text/plain",
                                    "UTF-8",
                                    403,
                                    "Forbidden",
                                    emptyMap(),
                                    ByteArrayInputStream(ByteArray(0)),
                                )
                            }
                            return null
                        }
                    }
                    standaloneWebViewRef = this
                }
            }
        },
        update = { wv ->
            wv.setBackgroundColor(surfaceBgColor)
            wv.isVerticalScrollBarEnabled = allowInternalScroll
            wv.isHorizontalScrollBarEnabled = allowInternalScroll
            wv.isNestedScrollingEnabled = allowInternalScroll
            pooledEntryRef?.let { entry ->
                entry.client.allowedRemoteUrl = remoteUrl
                entry.client.onExternalUrl = openExternalUrl
                entry.client.injectLayoutBridgeOnFinish = onMeasuredHeight != null
                entry.heightBridge.onMeasuredHeight = onMeasuredHeight
            }
            if (lastLoadedSignature != signature && (allowInternalScroll || !isParentListScrolling)) {
                lastLoadedSignature = signature
                when {
                    !htmlContent.isNullOrEmpty() -> {
                        wv.loadDataWithBaseURL(
                            "https://antigravity.local/",
                            htmlContent,
                            "text/html",
                            "utf-8",
                            null,
                        )
                    }
                    !remoteUrl.isNullOrEmpty() -> {
                        wv.loadUrl(remoteUrl)
                    }
                }
            }
        },
    )
}

/**
 * Native Android `VideoView` player backed by scoped cache file for binary video bytes or direct URL.
 */
@Composable
fun SandboxedVideoPreviewPlayer(
    binaryData: ByteArray?,
    remoteUrl: String?,
    fileNameHint: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var playableUri by remember(binaryData, remoteUrl) { mutableStateOf<Uri?>(null) }
    var tempFile by remember { mutableStateOf<File?>(null) }

    LaunchedEffect(binaryData, remoteUrl, fileNameHint) {
        tempFile?.delete()
        tempFile = null
        if (!remoteUrl.isNullOrBlank()) {
            playableUri = Uri.parse(remoteUrl)
            return@LaunchedEffect
        }
        val bytes = binaryData
        if (bytes == null || bytes.isEmpty()) {
            playableUri = null
            return@LaunchedEffect
        }
        val file = withContext(Dispatchers.IO) {
            val ext = fileNameHint.substringAfterLast('.', "mp4").lowercase()
            val safeExt = if (ext in setOf("mp4", "mov", "m4v", "webm", "mp3", "wav", "m4a", "aac", "ogg")) ext else "mp4"
            val f = File(context.cacheDir, "agy-video-${UUID.randomUUID()}.$safeExt")
            f.writeBytes(bytes)
            f
        }
        tempFile = file
        playableUri = Uri.fromFile(file)
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { tempFile?.delete() }
            tempFile = null
        }
    }

    val uri = playableUri
    if (uri == null) {
        Box(
            modifier = modifier.background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            PocketIonBrandRingSpinner(size = 24.dp)
        }
    } else {
        AndroidView(
            modifier = modifier.background(Color.Black),
            factory = { ctx ->
                VideoView(ctx).apply {
                    val controller = MediaController(ctx)
                    controller.setAnchorView(this)
                    setMediaController(controller)
                    setVideoURI(uri)
                    setOnPreparedListener { mp ->
                        mp.isLooping = false
                        start()
                    }
                }
            },
            update = { vv ->
                if (vv.tag != uri.toString()) {
                    vv.tag = uri.toString()
                    vv.setVideoURI(uri)
                }
            },
        )
    }
}

/**
 * Compact audio player card with deterministic 24-bar waveform and native Android [MediaPlayer]
 * playback (Board 086).
 */
@Composable
private fun SandboxedAudioPreviewRow(
    binaryData: ByteArray?,
    remoteUrl: String?,
    fileNameHint: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    var tempFile by remember { mutableStateOf<File?>(null) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var isReady by remember { mutableStateOf(false) }
    var durationMs by remember { mutableIntStateOf(0) }
    var positionMs by remember { mutableIntStateOf(0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val bars = remember(fileNameHint, binaryData?.size) {
        val seed = (fileNameHint.hashCode() xor (binaryData?.size ?: 0)).let { if (it == 0) 37 else it }
        List(24) { idx ->
            val v = abs((seed * (idx + 5) * 31) % 100)
            0.22f + (v / 100f) * 0.78f
        }
    }

    val unableToDecodeAudioLabel = tr("Unable to decode audio", "无法解码音频")

    LaunchedEffect(binaryData, remoteUrl, fileNameHint) {
        isReady = false
        isPlaying = false
        errorMessage = null
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
        runCatching { tempFile?.delete() }
        tempFile = null

        val prepared = withContext(Dispatchers.IO) {
            try {
                val mp = MediaPlayer()
                if (!remoteUrl.isNullOrBlank()) {
                    mp.setDataSource(context, Uri.parse(remoteUrl))
                } else {
                    val bytes = binaryData ?: return@withContext null
                    val ext = fileNameHint.substringAfterLast('.', "m4a").lowercase()
                    val safeExt = if (ext in setOf("mp3", "wav", "m4a", "aac", "ogg", "flac")) ext else "m4a"
                    val f = File(context.cacheDir, "agy-audio-${UUID.randomUUID()}.$safeExt").apply {
                        writeBytes(bytes)
                    }
                    tempFile = f
                    mp.setDataSource(f.absolutePath)
                }
                mp.prepare()
                mp
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
        }
        if (prepared != null) {
            prepared.setOnCompletionListener {
                isPlaying = false
                positionMs = 0
            }
            mediaPlayer = prepared
            durationMs = prepared.duration.coerceAtLeast(0)
            isReady = true
        } else {
            errorMessage = unableToDecodeAudioLabel
        }
    }

    LaunchedEffect(isPlaying, mediaPlayer) {
        while (isPlaying) {
            val mp = mediaPlayer ?: break
            positionMs = runCatching { mp.currentPosition }.getOrDefault(positionMs)
            delay(120L)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { mediaPlayer?.stop() }
            runCatching { mediaPlayer?.release() }
            mediaPlayer = null
            runCatching { tempFile?.delete() }
            tempFile = null
        }
    }

    val progress = if (durationMs > 0) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    val activeBarColor = PocketIonAccentSlot.ION_BLUE.fillColor(colors)
    val inactiveBarColor = colors.inkMuted.copy(alpha = 0.35f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = colors.monochromeCtaBackground,
                modifier = Modifier
                    .size(36.dp)
                    .clickable(
                        enabled = isReady,
                        role = Role.Button,
                    ) {
                        val mp = mediaPlayer ?: return@clickable
                        if (isPlaying) {
                            runCatching { mp.pause() }
                            isPlaying = false
                        } else {
                            runCatching { mp.start() }
                            isPlaying = true
                        }
                    },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) tr("Pause audio", "暂停音频") else tr("Play audio", "播放音频"),
                        tint = colors.monochromeCtaForeground,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .height(28.dp),
            ) {
                val barCount = bars.size
                val gap = 3.dp.toPx()
                val barWidth = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(2.dp.toPx())
                val activeCutoff = (progress * barCount).toInt()
                bars.forEachIndexed { index, amp ->
                    val h = (size.height * amp).coerceAtLeast(4.dp.toPx())
                    val x = index * (barWidth + gap)
                    val y = (size.height - h) / 2f
                    drawRoundRect(
                        color = if (index <= activeCutoff && (isPlaying || positionMs > 0)) activeBarColor else inactiveBarColor,
                        topLeft = Offset(x, y),
                        size = Size(barWidth, h),
                        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
                    )
                }
            }

            Text(
                text = if (durationMs > 0) {
                    "${formatAudioDuration(positionMs)} / ${formatAudioDuration(durationMs)}"
                } else {
                    "0:00"
                },
                style = style.typography.mono.copy(
                    fontSize = 11.5.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = colors.inkSecondary,
            )
        }
        errorMessage?.let { err ->
            Text(
                text = err,
                style = style.typography.bodySmall,
                color = colors.statusError,
            )
        }
    }
}

private fun formatAudioDuration(ms: Int): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

/**
 * Compact horizontal 4-page PDF thumbnail strip for inline chat cards (Board 086).
 */
@Composable
private fun PdfInlineThumbnailStrip(
    pdfBytes: ByteArray,
    onOpenFullScreen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val pdfCacheKey = remember(pdfBytes) { AndroidPdfThumbnailCache.keyFor(pdfBytes) }
    val initialCached = remember(pdfCacheKey) { AndroidPdfThumbnailCache.peek(pdfCacheKey) }
    var thumbnails by remember(pdfCacheKey) { mutableStateOf(initialCached?.thumbnails ?: emptyList()) }
    var totalPages by remember(pdfCacheKey) { mutableIntStateOf(initialCached?.totalPages ?: 0) }
    var isRendering by remember(pdfCacheKey) { mutableStateOf(initialCached == null) }
    val sizeLabel = remember(pdfBytes.size) {
        Formatter.formatShortFileSize(context, pdfBytes.size.toLong())
    }

    LaunchedEffect(pdfCacheKey) {
        val cached = AndroidPdfThumbnailCache.peek(pdfCacheKey)
        if (cached != null) {
            thumbnails = cached.thumbnails
            totalPages = cached.totalPages
            isRendering = false
            return@LaunchedEffect
        }
        isRendering = true
        val (thumbs, count) = withContext(Dispatchers.IO) {
            var tempFile: File? = null
            var pfd: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            try {
                tempFile = File(context.cacheDir, "agy-pdf-strip-${UUID.randomUUID()}.pdf").apply {
                    writeBytes(pdfBytes)
                }
                pfd = ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY)
                renderer = PdfRenderer(pfd)
                val count = renderer.pageCount
                val limit = count.coerceAtMost(4)
                val out = ArrayList<ImageBitmap>(limit)
                for (i in 0 until limit) {
                    renderer.openPage(i).use { page ->
                        val targetW = 156
                        val aspect = page.height.toFloat() / page.width.coerceAtLeast(1).toFloat()
                        val targetH = (targetW * aspect).toInt().coerceIn(120, 220)
                        val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(AndroidColor.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        out.add(bmp.asImageBitmap())
                    }
                }
                out to count
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                emptyList<ImageBitmap>() to 0
            } finally {
                runCatching { renderer?.close() }
                runCatching { pfd?.close() }
                runCatching { tempFile?.delete() }
            }
        }
        if (thumbs.isNotEmpty() && count > 0) {
            AndroidPdfThumbnailCache.put(pdfCacheKey, AndroidPdfThumbnailCache.Entry(thumbs, count))
        }
        thumbnails = thumbs
        totalPages = count
        isRendering = false
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenFullScreen)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (isRendering) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PocketIonBrandRingSpinner(size = 18.dp)
                Text(
                    text = tr("Rendering PDF preview…", "正在渲染 PDF 预览…"),
                    style = style.typography.secondary,
                    color = colors.inkSecondary,
                )
            }
        } else if (thumbnails.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                thumbnails.forEachIndexed { idx, bitmap ->
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Color.White,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        modifier = Modifier.size(width = 52.dp, height = 60.dp),
                    ) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = tr("Page ${idx + 1}", "第 ${idx + 1} 页"),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                if (totalPages > thumbnails.size) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = colors.surfaceWell,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        modifier = Modifier.size(width = 52.dp, height = 60.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "+${totalPages - thumbnails.size}",
                                style = style.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = colors.inkSecondary,
                            )
                        }
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (totalPages > 0) {
                    tr("$totalPages pages · $sizeLabel", "$totalPages 页 · $sizeLabel")
                } else {
                    sizeLabel
                },
                style = style.typography.bodySmall,
                color = colors.inkSecondary,
            )
            Text(
                text = tr("Tap to read", "点击阅读"),
                style = style.typography.labelMedium,
                color = PocketIonAccentSlot.ION_BLUE.textColor(colors),
            )
        }
    }
}

/**
 * Native Android `PdfRenderer` page viewer for binary PDF bytes.
 */
@Composable
fun SandboxedPdfPreviewView(
    pdfBytes: ByteArray,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    var renderedPages by remember(pdfBytes) { mutableStateOf<List<ImageBitmap>>(emptyList()) }
    var isRendering by remember(pdfBytes) { mutableStateOf(true) }
    var totalPages by remember(pdfBytes) { mutableIntStateOf(0) }

    LaunchedEffect(pdfBytes) {
        isRendering = true
        val (pages, count) = withContext(Dispatchers.IO) {
            var tempFile: File? = null
            var pfd: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            try {
                tempFile = File(context.cacheDir, "agy-pdf-${UUID.randomUUID()}.pdf").apply {
                    writeBytes(pdfBytes)
                }
                pfd = ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY)
                renderer = PdfRenderer(pfd)
                val pageCount = renderer.pageCount
                val limit = pageCount.coerceAtMost(20)
                val out = ArrayList<ImageBitmap>(limit)
                for (i in 0 until limit) {
                    renderer.openPage(i).use { page ->
                        val scale = (1080f / page.width.coerceAtLeast(1)).coerceIn(1f, 2f)
                        val w = (page.width * scale).toInt().coerceAtLeast(1)
                        val h = (page.height * scale).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(AndroidColor.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        out.add(bmp.asImageBitmap())
                    }
                }
                out to pageCount
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                emptyList<ImageBitmap>() to 0
            } finally {
                runCatching { renderer?.close() }
                runCatching { pfd?.close() }
                runCatching { tempFile?.delete() }
            }
        }
        renderedPages = pages
        totalPages = count
        isRendering = false
    }

    when {
        isRendering -> {
            Box(
                modifier = modifier.fillMaxWidth().height(200.dp),
                contentAlignment = Alignment.Center,
            ) {
                PocketIonBrandRingSpinner(size = 24.dp)
            }
        }
        renderedPages.isEmpty() -> {
            Box(
                modifier = modifier.fillMaxWidth().padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = tr("Unable to render PDF document.", "无法渲染 PDF 文档。"),
                    style = style.typography.secondary,
                    color = colors.inkSecondary,
                )
            }
        }
        else -> {
            Column(
                modifier = modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (totalPages > renderedPages.size) {
                    Text(
                        text = tr(
                            "Showing first ${renderedPages.size} of $totalPages pages",
                            "显示前 ${renderedPages.size} / $totalPages 页",
                        ),
                        style = style.typography.bodySmall,
                        color = colors.inkMuted,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
                renderedPages.forEachIndexed { idx, bitmap ->
                    Image(
                        bitmap = bitmap,
                        contentDescription = tr("PDF page ${idx + 1}", "PDF 第 ${idx + 1} 页"),
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White),
                    )
                }
            }
        }
    }
}

/**
 * Hands an Office / iWork document to another app through a read-only, single-file
 * [ArtifactPreviewFileProvider] grant. Android has no built-in Office renderer, so the user explicitly
 * picks the viewer in the system chooser (parity with iOS `QuickLookDocumentLauncher`).
 */
@Composable
fun DocumentOpenWithCard(
    documentBytes: ByteArray,
    fileName: String,
    mimeType: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val scope = rememberCoroutineScope()
    var errorText by remember(documentBytes) { mutableStateOf<String?>(null) }
    val chooserTitle = tr("Open with", "打开方式")
    val noAppText = tr("No installed app can open this document.", "没有可打开此文档的已安装应用。")
    val failedText = tr("Couldn't prepare the document.", "无法准备该文档。")
    val sizeLabel = remember(documentBytes.size) { Formatter.formatShortFileSize(context, documentBytes.size.toLong()) }

    Column(
        modifier = modifier.fillMaxWidth().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AntigravityFileIcon(
                path = fileName,
                size = 20.dp,
                container = AntigravityFileIconContainer.ANDROID_ROW_BOX,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = fileName,
                    style = style.typography.titleSmall,
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = sizeLabel,
                    style = style.typography.bodySmall,
                    color = colors.inkSecondary,
                )
            }
            Surface(
                shape = CircleShape,
                color = colors.surfaceWell,
                border = BorderStroke(1.dp, colors.cardBorder),
                modifier = Modifier
                    .defaultMinSize(minHeight = 32.dp)
                    .testTag("button-open-document-with")
                    .clickable {
                        scope.launch {
                            errorText = try {
                                val file = withContext(Dispatchers.IO) {
                                    ArtifactPreviewFileProvider.writeShareableFile(context, fileName, documentBytes)
                                }
                                val uri = FileProvider.getUriForFile(context, ArtifactPreviewFileProvider.authority(context), file)
                                val viewIntent = Intent(Intent.ACTION_VIEW)
                                    .setDataAndType(uri, mimeType)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                val chooser = Intent.createChooser(viewIntent, chooserTitle)
                                val activity = context.findActivity()
                                if (activity == null) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                (activity ?: context).startActivity(chooser)
                                null
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: ActivityNotFoundException) {
                                noAppText
                            } catch (_: Exception) {
                                failedText
                            }
                        }
                    },
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = tr("Open with…", "用其他应用打开…"),
                        style = style.typography.labelMedium,
                        color = colors.inkReading,
                    )
                }
            }
        }
        errorText?.let { message ->
            Text(
                text = message,
                style = style.typography.bodySmall,
                color = colors.inkSecondary,
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Interactive `<agent-embed>` & host-artifact preview card supporting HTML/SVG widgets,
 * images, videos, audio, PDFs, Markdown, and source-code inspection (Boards 082, 086).
 */
@Composable
fun MarkdownAgentEmbedCard(
    src: String,
    explicitTitle: String?,
    kind: MarkdownEmbedKind,
    isStreamingIncomplete: Boolean,
    allowFullScreenButton: Boolean = true,
    expandedHeightMode: Boolean = false,
    initialResolved: ResolvedEmbedResource? = null,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val resolver = LocalEmbedResourceResolver.current
    val moreLoader = LocalEmbedResourceMoreLoader.current
    val isDark = isSystemInDarkTheme()
    val configuration = LocalConfiguration.current
    val inlineMaxHeightDp = InlineEmbedSizingPolicy.maxInlineHeight(
        viewportHeight = configuration.screenHeightDp.toDouble(),
        isCompactVertical = configuration.screenHeightDp in 1 until 500,
        isExpandedWorkbench = configuration.screenWidthDp >= 600 && configuration.screenHeightDp >= 600,
    )
    val inlinePlaceholderHeightDp = InlineEmbedSizingPolicy.placeholderHeight(inlineMaxHeightDp)
    val heightCacheKey = remember(src) { "embed|${src.trim()}" }
    var measuredWebHeightDp by remember(heightCacheKey) {
        mutableStateOf(AndroidInlineEmbedHeightCache.height(heightCacheKey))
    }
    val onInlineMeasuredHeight: (Int) -> Unit = { newHeight ->
        val previous = measuredWebHeightDp
        if (previous == null || abs(previous - newHeight) > 2) {
            measuredWebHeightDp = newHeight
            if (src.isNotBlank()) {
                AndroidInlineEmbedHeightCache.setHeight(heightCacheKey, newHeight)
            }
        }
    }
    val inlineWebHeightMetrics = InlineEmbedSizingPolicy.resolveDisplayHeight(
        measuredHeight = measuredWebHeightDp?.toDouble(),
        maxInlineHeight = inlineMaxHeightDp,
    )

    val displayTitle = remember(src, explicitTitle) {
        AntigravityMarkdownParser.humanReadableEmbedTitle(src, explicitTitle)
    }
    val shortName = remember(src) {
        ResolvedEmbedResource.normalizePath(src).trimEnd('/').substringAfterLast('/')
    }
    val workspaceUri = LocalEmbedWorkspaceUri.current
    val displayPath = remember(src, workspaceUri) { ResolvedEmbedResource.displayPath(src, workspaceUri) }
    var didCopyPath by remember(src) { mutableStateOf(false) }
    LaunchedEffect(didCopyPath) {
        if (didCopyPath) {
            delay(1_500)
            didCopyPath = false
        }
    }
    val copyPathLabel = tr("Copy Path", "复制路径")
    val copyFullPath = {
        clipboard.setText(AnnotatedString(ResolvedEmbedResource.normalizePath(src)))
        didCopyPath = true
    }

    var resolved by remember(src, initialResolved) { mutableStateOf(initialResolved) }
    var isLoading by remember(src) { mutableStateOf(false) }
    var reloadNonce by remember(src) { mutableIntStateOf(0) }
    var showSourceCode by remember(src) { mutableStateOf(false) }
    var showFullScreen by remember(src) { mutableStateOf(false) }
    var showImageLightbox by remember(src) { mutableStateOf(false) }
    var playVideoInline by remember(src) { mutableStateOf(expandedHeightMode) }

    LaunchedEffect(src, isStreamingIncomplete, reloadNonce) {
        if (isStreamingIncomplete || src.isBlank()) return@LaunchedEffect
        if (reloadNonce == 0 && resolved != null) return@LaunchedEffect
        isLoading = true
        resolved = try {
            val lower = src.trim().lowercase()
            when {
                resolver != null -> resolver(src)
                lower.startsWith("data:") -> ResolvedEmbedResource.decodeDataUri(src)
                lower.startsWith("https://") || lower.startsWith("http://") -> ResolvedEmbedResource(
                    uri = src,
                    normalizedPath = src,
                    mimeType = ResolvedEmbedResource.inferredMimeType(src),
                    textContent = null,
                    binaryData = null,
                    source = EmbedResourceSource.DIRECT_NETWORK,
                )
                else -> null
            }
        } finally {
            isLoading = false
        }
    }

    val res = resolved
    val canExpand = res != null && (
        (!res.textContent.isNullOrEmpty() && (res.isHtml || res.isSvg)) ||
            res.source == EmbedResourceSource.DIRECT_NETWORK ||
            (res.isImage && res.binaryData != null) ||
            (res.isVideo && (res.binaryData != null || res.source == EmbedResourceSource.DIRECT_NETWORK)) ||
            (res.isPdf && res.binaryData != null) ||
            !res.textContent.isNullOrEmpty()
        )

    if (showFullScreen) {
        RemoteArtifactPreviewDialog(
            uri = src,
            explicitTitle = explicitTitle,
            initialResolved = res,
            onDismiss = { showFullScreen = false },
        )
    }

    if (showImageLightbox && res != null && res.isImage && res.binaryData != null) {
        FullScreenImagePreviewDialog(
            items = listOf(
                ImagePreviewItem(
                    id = "embed-img-$src",
                    title = displayTitle,
                    mimeType = res.mimeType,
                    binaryData = res.binaryData,
                    uri = src,
                ),
            ),
            initialIndex = 0,
            onDismiss = { showImageLightbox = false },
        )
    }

    val fillsDialogHeight = expandedHeightMode && ResolvedEmbedResource.fileCategory(src) == EmbedFileCategory.TEXT
    val badgeShortLabel = when (kind) {
        MarkdownEmbedKind.HTML_WIDGET -> "HTML"
        MarkdownEmbedKind.SVG -> "SVG"
        MarkdownEmbedKind.PDF -> "PDF"
        MarkdownEmbedKind.VIDEO -> tr("Video", "视频")
        MarkdownEmbedKind.AUDIO -> tr("Audio", "音频")
        MarkdownEmbedKind.WEB_URL -> tr("Web", "网页")
        else -> kind.displayBadge
    }
    val useFileIcon = kind == MarkdownEmbedKind.GENERIC || kind == MarkdownEmbedKind.DOCUMENT || kind == MarkdownEmbedKind.MARKDOWN
    val headerAccentSlot = when (kind) {
        MarkdownEmbedKind.HTML_WIDGET, MarkdownEmbedKind.SVG, MarkdownEmbedKind.PDF -> PocketIonAccentSlot.CORAL
        MarkdownEmbedKind.AUDIO -> PocketIonAccentSlot.VIOLET
        MarkdownEmbedKind.VIDEO, MarkdownEmbedKind.WEB_URL -> PocketIonAccentSlot.ION_BLUE
        else -> PocketIonAccentSlot.NEUTRAL
    }

    Surface(
        modifier = if (fillsDialogHeight) modifier.fillMaxSize() else modifier.fillMaxWidth(),
        shape = RoundedCornerShape(style.radii.card),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.cardBorder),
        shadowElevation = 0.dp,
    ) {
        Column(modifier = if (fillsDialogHeight) Modifier.fillMaxSize() else Modifier.fillMaxWidth()) {
            // Board 082 / 086: 46dp header with semantic icon, title · badge, and Open Preview pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 46.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (useFileIcon) {
                    AntigravityFileIcon(
                        path = src.ifBlank { displayTitle },
                        size = 18.dp,
                        container = AntigravityFileIconContainer.BARE,
                    )
                } else {
                    val iconVector = when (kind) {
                        MarkdownEmbedKind.PDF -> Icons.Rounded.PictureAsPdf
                        MarkdownEmbedKind.VIDEO -> Icons.Rounded.Videocam
                        MarkdownEmbedKind.AUDIO -> Icons.Rounded.GraphicEq
                        else -> kind.semanticIcon.toMaterialIcon()
                    }
                    Icon(
                        imageVector = iconVector,
                        contentDescription = badgeShortLabel,
                        tint = headerAccentSlot.fillColor(colors),
                        modifier = Modifier.size(18.dp),
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (displayPath.isEmpty()) {
                                Modifier
                            } else {
                                Modifier
                                    .pointerInput(src) { detectTapGestures(onLongPress = { copyFullPath() }) }
                                    .semantics { onLongClick(label = copyPathLabel) { copyFullPath(); true } }
                            },
                        ),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = displayTitle,
                            style = style.typography.titleSmall.copy(fontSize = 14.sp),
                            color = colors.inkReading,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Text(
                            text = "· $badgeShortLabel",
                            style = style.typography.bodySmall,
                            color = colors.inkSecondary,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    if (didCopyPath || displayPath.isNotEmpty()) {
                        Text(
                            text = if (didCopyPath) tr("Path copied", "已复制路径") else displayPath,
                            style = style.typography.mono.copy(fontSize = 11.sp),
                            color = if (didCopyPath) colors.statusDone else colors.inkMuted,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.MiddleEllipsis,
                            modifier = Modifier.testTag("embed-display-path"),
                        )
                    }
                }

                if (res != null && !res.textContent.isNullOrEmpty() && (res.isHtml || res.isSvg) && expandedHeightMode) {
                    Surface(
                        shape = CircleShape,
                        color = colors.surfaceWell,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 30.dp)
                            .clickable(role = Role.Button) { showSourceCode = !showSourceCode },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = if (showSourceCode) Icons.Rounded.Visibility else Icons.Rounded.Code,
                                contentDescription = tr("Toggle source", "切换源码"),
                                tint = colors.inkReading,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = if (showSourceCode) tr("Preview", "预览") else tr("Code", "代码"),
                                style = style.typography.labelMedium,
                                color = colors.inkReading,
                            )
                        }
                    }
                }

                if (allowFullScreenButton && canExpand) {
                    Surface(
                        shape = CircleShape,
                        color = colors.surfaceWell,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 30.dp)
                            .clickable(role = Role.Button) {
                                if (res?.isImage == true && res.binaryData != null) {
                                    showImageLightbox = true
                                } else {
                                    showFullScreen = true
                                }
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.OpenInFull,
                                contentDescription = tr("Open Preview", "全屏预览"),
                                tint = colors.inkReading,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = tr("Open Preview", "全屏预览"),
                                style = style.typography.labelMedium,
                                color = colors.inkReading,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = colors.subtleDivider)

            // Body
            when {
                isStreamingIncomplete -> {
                    // Centered streaming placeholder sized near the inline cap to minimize height jump
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(inlinePlaceholderHeightDp.dp)
                            .background(colors.surfaceObsidian),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            PocketIonBrandRingSpinner(size = 22.dp)
                            Text(
                                text = tr("Streaming interactive embed…", "正在流式接收交互式组件…"),
                                style = style.typography.secondary,
                                color = colors.inkSecondary,
                            )
                        }
                    }
                }

                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(inlinePlaceholderHeightDp.dp)
                            .background(colors.surfaceObsidian),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PocketIonBrandRingSpinner(size = 20.dp)
                            Text(
                                text = tr(
                                    "Loading ${shortName.ifEmpty { "artifact" }}…",
                                    "正在加载 ${shortName.ifEmpty { "产物" }}…",
                                ),
                                style = style.typography.secondary,
                                color = colors.inkSecondary,
                            )
                        }
                    }
                }

                showSourceCode && res?.textContent != null -> {
                    val rawSource = res.textContent.orEmpty()
                    ProgressiveCodePreviewBox(
                        text = rawSource,
                        hasMoreRemoteBytes = res.hasMoreRemoteBytes,
                        loadedByteCount = res.nextByteOffset ?: rawSource.encodeToByteArray().size.toLong(),
                        initialLineLimit = if (expandedHeightMode) 300 else 160,
                        fillsAvailableHeight = fillsDialogHeight,
                        onLoadMoreRemote = if (moreLoader != null && res.hasMoreRemoteBytes) {
                            {
                                val updated = moreLoader(res)
                                if (updated != null) {
                                    resolved = updated
                                    true
                                } else {
                                    false
                                }
                            }
                        } else {
                            null
                        },
                        modifier = if (fillsDialogHeight) {
                            Modifier.fillMaxWidth().weight(1f)
                        } else {
                            Modifier.fillMaxWidth().heightIn(max = if (expandedHeightMode) 520.dp else 280.dp)
                        },
                    )
                }

                res != null && (res.isHtml || res.isSvg) && !res.textContent.isNullOrEmpty() -> {
                    val scaleToFitWidth = !expandedHeightMode
                    val docHtml = remember(res.textContent, res.isSvg, isDark, scaleToFitWidth) {
                        if (res.isSvg) {
                            AndroidEmbedHtmlWrapper.wrapSvg(res.textContent!!, isDark, scaleToFitWidth)
                        } else {
                            AndroidEmbedHtmlWrapper.wrapHtml(res.textContent!!, isDark, scaleToFitWidth)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (expandedHeightMode) 560.dp else inlineWebHeightMetrics.displayHeight.dp)
                            .background(colors.surfaceObsidian),
                    ) {
                        SandboxedHtmlWidgetWebView(
                            htmlContent = docHtml,
                            remoteUrl = null,
                            isDarkMode = isDark,
                            allowInternalScroll = expandedHeightMode,
                            onMeasuredHeight = if (expandedHeightMode) null else onInlineMeasuredHeight,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (!expandedHeightMode && inlineWebHeightMetrics.isTruncated) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .height(36.dp)
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(Color.Transparent, colors.surfaceObsidian),
                                        ),
                                    ),
                            )
                        }
                    }
                }

                res != null && res.source == EmbedResourceSource.DIRECT_NETWORK && !res.isVideo && !res.isAudio -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (expandedHeightMode) 560.dp else inlineWebHeightMetrics.displayHeight.dp)
                            .background(colors.surfaceObsidian),
                    ) {
                        SandboxedHtmlWidgetWebView(
                            htmlContent = null,
                            remoteUrl = res.uri,
                            isDarkMode = isDark,
                            allowInternalScroll = expandedHeightMode,
                            onMeasuredHeight = if (expandedHeightMode) null else onInlineMeasuredHeight,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (!expandedHeightMode && inlineWebHeightMetrics.isTruncated) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .height(36.dp)
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(Color.Transparent, colors.surfaceObsidian),
                                        ),
                                    ),
                            )
                        }
                    }
                }

                res != null && res.isImage && res.binaryData != null -> {
                    val imgBytes = res.binaryData!!
                    val imgCacheKey = "embed:${src}:${imgBytes.size}"
                    var bitmap by remember(imgCacheKey) {
                        mutableStateOf(
                            AntigravityAndroidImageCache.peekCachedKey(
                                cacheKey = imgCacheKey,
                                isThumbnail = false,
                            ),
                        )
                    }
                    var decodeFailed by remember(imgCacheKey) { mutableStateOf(false) }
                    LaunchedEffect(imgCacheKey) {
                        if (bitmap == null) {
                            val decoded = withContext(Dispatchers.Default) {
                                AntigravityAndroidImageCache.decodeBytesSync(
                                    cacheKey = imgCacheKey,
                                    bytes = imgBytes,
                                    isThumbnail = false,
                                )
                            }
                            if (decoded != null) {
                                bitmap = decoded
                                decodeFailed = false
                            } else {
                                decodeFailed = true
                            }
                        }
                    }
                    val renderedBitmap = bitmap
                    if (renderedBitmap != null) {
                        Image(
                            bitmap = renderedBitmap,
                            contentDescription = displayTitle,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = if (expandedHeightMode) 520.dp else 260.dp)
                                .background(colors.surfaceCodeBlock)
                                .clickable { showImageLightbox = true },
                        )
                    } else if (decodeFailed) {
                        EmbedUnavailableFooter(
                            src = src,
                            reason = tr("Could not decode image data.", "无法解码图片数据。"),
                            canRetry = resolver != null,
                            onRetry = { reloadNonce += 1 },
                            onCopyPath = copyFullPath,
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (expandedHeightMode) 280.dp else 180.dp)
                                .background(colors.surfaceCodeBlock),
                        )
                    }
                }

                res != null && res.isVideo && (res.binaryData != null || res.source == EmbedResourceSource.DIRECT_NETWORK) -> {
                    if (playVideoInline || expandedHeightMode) {
                        SandboxedVideoPreviewPlayer(
                            binaryData = res.binaryData,
                            remoteUrl = if (res.source == EmbedResourceSource.DIRECT_NETWORK) res.uri else null,
                            fileNameHint = shortName.ifEmpty { "video.mp4" },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (expandedHeightMode) 420.dp else 200.dp),
                        )
                    } else {
                        // Board 086: 120dp r12 video poster with 46dp centered play button
                        val sizeHint = remember(res.binaryData?.size) {
                            res.binaryData?.size?.let { Formatter.formatShortFileSize(context, it.toLong()) }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp)
                                .height(120.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.surfaceCodeBlock)
                                .clickable(role = Role.Button) { playVideoInline = true },
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = colors.monochromeCtaBackground.copy(alpha = 0.92f),
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .size(46.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = tr("Play video", "播放视频"),
                                        tint = colors.monochromeCtaForeground,
                                        modifier = Modifier.size(26.dp),
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = shortName.ifEmpty { displayTitle },
                                    style = style.typography.bodySmall,
                                    color = colors.inkReading,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (!sizeHint.isNullOrBlank()) {
                                    Text(
                                        text = sizeHint,
                                        style = style.typography.mono.copy(fontSize = 11.sp),
                                        color = colors.inkSecondary,
                                    )
                                }
                            }
                        }
                    }
                }

                res != null && res.isAudio && (res.binaryData != null || res.source == EmbedResourceSource.DIRECT_NETWORK) -> {
                    SandboxedAudioPreviewRow(
                        binaryData = res.binaryData,
                        remoteUrl = if (res.source == EmbedResourceSource.DIRECT_NETWORK) res.uri else null,
                        fileNameHint = shortName.ifEmpty { "audio.m4a" },
                    )
                }

                res != null && res.isPdf && res.binaryData != null -> {
                    if (expandedHeightMode) {
                        SandboxedPdfPreviewView(
                            pdfBytes = res.binaryData!!,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                        )
                    } else {
                        PdfInlineThumbnailStrip(
                            pdfBytes = res.binaryData!!,
                            onOpenFullScreen = { showFullScreen = true },
                        )
                    }
                }

                res != null && !res.textContent.isNullOrEmpty() && res.isMermaid -> {
                    MermaidDiagramCard(
                        source = res.textContent!!,
                        modifier = Modifier.padding(10.dp),
                    )
                }

                res != null && !res.textContent.isNullOrEmpty() && kind == MarkdownEmbedKind.MARKDOWN -> {
                    PocketIonMarkdownContentView(
                        markdown = res.textContent!!,
                        modifier = Modifier.padding(12.dp),
                    )
                }

                res != null && !res.textContent.isNullOrEmpty() -> {
                    val rawText = res.textContent.orEmpty()
                    ProgressiveCodePreviewBox(
                        text = rawText,
                        hasMoreRemoteBytes = res.hasMoreRemoteBytes,
                        loadedByteCount = res.nextByteOffset ?: rawText.encodeToByteArray().size.toLong(),
                        initialLineLimit = if (expandedHeightMode) 300 else 140,
                        fillsAvailableHeight = fillsDialogHeight,
                        onLoadMoreRemote = if (moreLoader != null && res.hasMoreRemoteBytes) {
                            {
                                val updated = moreLoader(res)
                                if (updated != null) {
                                    resolved = updated
                                    true
                                } else {
                                    false
                                }
                            }
                        } else {
                            null
                        },
                        modifier = if (fillsDialogHeight) {
                            Modifier.fillMaxWidth().weight(1f)
                        } else {
                            Modifier.fillMaxWidth().heightIn(max = if (expandedHeightMode) 640.dp else 260.dp)
                        },
                    )
                }

                res != null && res.isDocument && res.binaryData?.isNotEmpty() == true -> {
                    DocumentOpenWithCard(
                        documentBytes = res.binaryData!!,
                        fileName = shortName.ifEmpty { "document" },
                        mimeType = res.mimeType,
                    )
                }

                res?.binaryData?.isNotEmpty() == true -> {
                    EmbedUnavailableFooter(
                        src = src,
                        reason = tr(
                            "Preview isn't available for this file type. Copy the path to open it on your computer.",
                            "暂不支持预览此文件类型。可复制路径后在电脑上打开。",
                        ),
                        canRetry = false,
                        onRetry = {},
                        onCopyPath = copyFullPath,
                    )
                }

                else -> {
                    val desktopKind = MarkdownDesktopOnlyLinkKind.detect(src, explicitTitle)
                    val isDesktopOnlyPanel = kind == MarkdownEmbedKind.SIDECAR || desktopKind != null
                    EmbedUnavailableFooter(
                        src = src,
                        reason = if (isDesktopOnlyPanel) {
                            (desktopKind ?: MarkdownDesktopOnlyLinkKind.DESKTOP_PANEL).alertMessage(LocalAppLanguage.current)
                        } else {
                            null
                        },
                        canRetry = resolver != null && !isDesktopOnlyPanel,
                        onRetry = { reloadNonce += 1 },
                        onCopyPath = copyFullPath,
                    )
                }
            }
        }
    }
}

@Composable
private fun EmbedUnavailableFooter(
    src: String,
    reason: String?,
    canRetry: Boolean,
    onRetry: () -> Unit,
    onCopyPath: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val isLocalPath = src.lowercase().startsWith("file://") || src.trim().startsWith("/")
    Column(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = reason ?: if (isLocalPath) {
                tr(
                    "Host-local artifact on your paired machine. Tap Retry when Desktop or Cloud host is online, or copy the file path.",
                    "此产物位于已配对主机本地。请在桌面端或云端宿主在线时点击重试，或复制文件路径。",
                )
            } else {
                tr("Interactive embed preview unavailable.", "暂无法预览交互式嵌入内容。")
            },
            style = style.typography.secondary,
            color = colors.inkSecondary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (canRetry) {
                Surface(
                    shape = CircleShape,
                    color = colors.surfaceWell,
                    border = BorderStroke(1.dp, colors.cardBorder),
                    modifier = Modifier.clickable(onClick = onRetry),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = tr("Retry", "重试"),
                            tint = colors.inkReading,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = tr("Retry", "重试"),
                            style = style.typography.labelMedium,
                            color = colors.inkReading,
                        )
                    }
                }
            }
            Surface(
                shape = CircleShape,
                color = colors.surfaceWell,
                border = BorderStroke(1.dp, colors.cardBorder),
                modifier = Modifier.clickable(onClick = onCopyPath),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = tr("Copy Path", "复制路径"),
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = tr("Copy Path", "复制路径"),
                        style = style.typography.labelMedium,
                        color = colors.inkReading,
                    )
                }
            }
        }
    }
}

private const val CODE_PREVIEW_LINES_PER_BLOCK = 60
private const val CODE_PREVIEW_PAGE_STEP_LINES = 400

private fun buildCodePreviewChunks(
    rawText: String,
    linesPerBlock: Int = CODE_PREVIEW_LINES_PER_BLOCK,
): Pair<List<String>, Int> {
    if (rawText.isEmpty()) return emptyList<String>() to 0
    val lines = rawText.split('\n')
    val total = lines.size
    val blocks = ArrayList<String>((total + linesPerBlock - 1) / linesPerBlock)
    var start = 0
    while (start < total) {
        val end = minOf(total, start + linesPerBlock)
        blocks.add(lines.subList(start, end).joinToString("\n"))
        start = end
    }
    return blocks to total
}

/**
 * Off-main-thread chunked code/text preview backed by a virtualized [LazyColumn] of 60-line blocks,
 * horizontal scrolling, progressive local "Load more" / "Show all", and 2 MB offset-based remote
 * continuation (1:1 parity with iOS `ProgressiveCodePreviewView`).
 */
@Composable
private fun ProgressiveCodePreviewBox(
    text: String,
    hasMoreRemoteBytes: Boolean,
    loadedByteCount: Long,
    initialLineLimit: Int = 300,
    fillsAvailableHeight: Boolean = false,
    onLoadMoreRemote: (suspend () -> Boolean)? = null,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val horizontalScrollState = rememberScrollState()

    var blocks by remember { mutableStateOf<List<String>>(emptyList()) }
    var totalLines by remember { mutableIntStateOf(0) }
    var isPreparingChunks by remember { mutableStateOf(true) }
    var visibleLineLimit by remember(initialLineLimit) { mutableIntStateOf(initialLineLimit) }
    var isLoadingRemoteMore by remember { mutableStateOf(false) }
    var remoteLoadFailed by remember { mutableStateOf(false) }

    LaunchedEffect(text.length, text.hashCode()) {
        if (blocks.isEmpty()) isPreparingChunks = true
        val (builtBlocks, count) = withContext(Dispatchers.Default) {
            buildCodePreviewChunks(text)
        }
        blocks = builtBlocks
        totalLines = count
        isPreparingChunks = false
    }

    val visibleBlockCount = if (blocks.isEmpty()) {
        0
    } else {
        val needed = (visibleLineLimit + CODE_PREVIEW_LINES_PER_BLOCK - 1) / CODE_PREVIEW_LINES_PER_BLOCK
        minOf(blocks.size, maxOf(1, needed))
    }
    val displayedLineCount = minOf(totalLines, visibleBlockCount * CODE_PREVIEW_LINES_PER_BLOCK)
    val hasMoreLocalLines = displayedLineCount < totalLines
    val shouldShowFooter = !isPreparingChunks && (hasMoreLocalLines || hasMoreRemoteBytes || isLoadingRemoteMore || remoteLoadFailed)
    val formattedSize = remember(loadedByteCount) {
        Formatter.formatShortFileSize(context, loadedByteCount.coerceAtLeast(0L))
    }

    Column(
        modifier = modifier.background(colors.surfaceCodeBlock),
    ) {
        if (isPreparingChunks && blocks.isEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (fillsAvailableHeight) Modifier.weight(1f) else Modifier)
                    .padding(14.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PocketIonBrandRingSpinner(size = 16.dp)
                Text(
                    text = tr("Preparing code preview…", "正在准备代码预览…"),
                    style = style.typography.secondary,
                    color = colors.inkSecondary,
                )
            }
        } else {
            val visibleBlocks = remember(blocks, visibleBlockCount) {
                blocks.take(visibleBlockCount)
            }
            SelectionContainer(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (fillsAvailableHeight) Modifier.weight(1f) else Modifier.weight(1f, fill = false)),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(12.dp),
                ) {
                    itemsIndexed(
                        items = visibleBlocks,
                        key = { index, _ -> index },
                    ) { _, block ->
                        Text(
                            text = block,
                            style = style.typography.mono.copy(
                                fontSize = if (fillsAvailableHeight) 12.sp else 11.5.sp,
                            ),
                            color = colors.inkReading,
                            softWrap = false,
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(horizontalScrollState),
                        )
                    }
                }
            }
        }

        if (shouldShowFooter) {
            HorizontalDivider(thickness = 0.5.dp, color = colors.subtleDivider)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceObsidian)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (hasMoreRemoteBytes) {
                            tr(
                                "$displayedLineCount / $totalLines+ lines · $formattedSize",
                                "已显示 $displayedLineCount / $totalLines+ 行 · $formattedSize",
                            )
                        } else {
                            tr(
                                "$displayedLineCount / $totalLines lines",
                                "已显示 $displayedLineCount / $totalLines 行",
                            )
                        },
                        style = style.typography.mono.copy(fontSize = 11.sp),
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )

                    if (hasMoreLocalLines) {
                        Surface(
                            shape = CircleShape,
                            color = colors.surfaceWell,
                            border = BorderStroke(1.dp, colors.cardBorder),
                            modifier = Modifier
                                .testTag("button-code-load-more")
                                .clickable { visibleLineLimit += CODE_PREVIEW_PAGE_STEP_LINES },
                        ) {
                            Text(
                                text = tr("Load more", "加载更多"),
                                style = style.typography.labelMedium,
                                color = colors.inkReading,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                        if (totalLines - displayedLineCount > CODE_PREVIEW_PAGE_STEP_LINES) {
                            Surface(
                                shape = CircleShape,
                                color = colors.surfaceWell,
                                border = BorderStroke(1.dp, colors.cardBorder),
                                modifier = Modifier
                                    .testTag("button-code-show-all")
                                    .clickable { visibleLineLimit = totalLines },
                            ) {
                                Text(
                                    text = tr("Show all", "显示全部"),
                                    style = style.typography.labelMedium,
                                    color = colors.inkSecondary,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                )
                            }
                        }
                    } else if (hasMoreRemoteBytes && onLoadMoreRemote != null) {
                        Surface(
                            shape = CircleShape,
                            color = colors.surfaceWell,
                            border = BorderStroke(1.dp, colors.cardBorder),
                            modifier = Modifier
                                .testTag("button-code-load-more-remote")
                                .clickable(enabled = !isLoadingRemoteMore) {
                                    isLoadingRemoteMore = true
                                    remoteLoadFailed = false
                                    scope.launch {
                                        val ok = try {
                                            onLoadMoreRemote()
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Throwable) {
                                            false
                                        }
                                        isLoadingRemoteMore = false
                                        if (ok) {
                                            visibleLineLimit += CODE_PREVIEW_PAGE_STEP_LINES
                                        } else {
                                            remoteLoadFailed = true
                                        }
                                    }
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                if (isLoadingRemoteMore) {
                                    PocketIonBrandRingSpinner(size = 11.dp)
                                }
                                Text(
                                    text = if (isLoadingRemoteMore) {
                                        tr("Loading…", "加载中…")
                                    } else {
                                        tr("Load more (+2 MB)", "加载更多 (+2 MB)")
                                    },
                                    style = style.typography.labelMedium,
                                    color = colors.inkReading,
                                )
                            }
                        }
                    }
                }
                if (remoteLoadFailed) {
                    Text(
                        text = tr(
                            "Failed to load next chunk. Tap Load more to retry.",
                            "加载下一分块失败，请点击“加载更多”重试。",
                        ),
                        style = style.typography.bodySmall,
                        color = colors.statusError,
                    )
                }
            }
        }
    }
}

/**
 * Full-screen Material 3 artifact preview dialog (Board 083 — full-bleed HTML/SVG canvas with
 * 64dp `surfaceCodeBlock` top bar, Share sheet, and More menu).
 */
@Composable
fun RemoteArtifactPreviewDialog(
    uri: String,
    explicitTitle: String? = null,
    initialResolved: ResolvedEmbedResource? = null,
    onDismiss: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val resolver = LocalEmbedResourceResolver.current
    val moreLoader = LocalEmbedResourceMoreLoader.current
    val scope = rememberCoroutineScope()
    val isDark = isSystemInDarkTheme()

    val title = remember(uri, explicitTitle) {
        AntigravityMarkdownParser.humanReadableEmbedTitle(uri, explicitTitle)
    }
    val shortName = remember(uri) {
        ResolvedEmbedResource.normalizePath(uri).trimEnd('/').substringAfterLast('/').ifBlank { "preview.html" }
    }
    val kind = remember(uri) { MarkdownEmbedKind.detect(uri) }
    val isFullHeightTextFile = remember(uri) {
        ResolvedEmbedResource.fileCategory(uri) == EmbedFileCategory.TEXT
    }

    var resolved by remember(uri, initialResolved) { mutableStateOf(initialResolved) }
    var reloadNonce by remember(uri) { mutableIntStateOf(0) }
    var showSourceCode by remember(uri) { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }

    LaunchedEffect(uri, reloadNonce) {
        if (reloadNonce == 0 && resolved != null) return@LaunchedEffect
        if (resolver != null && uri.isNotBlank()) {
            resolved = runCatching { resolver(uri) }.getOrNull() ?: resolved
        }
    }

    val res = resolved
    val isDirectHtmlOrWeb = res != null && (
        ((res.isHtml || res.isSvg) && !res.textContent.isNullOrEmpty()) ||
            (res.source == EmbedResourceSource.DIRECT_NETWORK && !res.isVideo && !res.isAudio)
        )
    val canShareArtifact = res != null && (!res.textContent.isNullOrEmpty() || res.binaryData?.isNotEmpty() == true)
    val shareChooserTitle = tr("Share artifact", "分享产物")

    val subtitleText = when {
        res?.isHtml == true || res?.isSvg == true || kind == MarkdownEmbedKind.HTML_WIDGET ->
            tr("Sandboxed preview · no network", "沙盒预览 · 无网络访问")
        res?.isPdf == true || kind == MarkdownEmbedKind.PDF ->
            tr("PDF document", "PDF 文档")
        else -> kind.displayBadge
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
                .testTag("dialog-remote-artifact-preview"),
            color = colors.canvasObsidian,
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding(),
            ) {
                // Board 083: 64dp surfaceCodeBlock top bar (× | Title + subtitle | Share | More)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceCodeBlock)
                        .statusBarsPadding(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = tr("Close", "关闭"),
                                tint = colors.inkReading,
                                modifier = Modifier.size(22.dp),
                            )
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = style.typography.titleMedium.copy(fontSize = 16.sp),
                                color = colors.inkReading,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = subtitleText,
                                style = style.typography.bodySmall,
                                color = colors.inkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        if (canShareArtifact) {
                            IconButton(
                                onClick = {
                                    scope.launch {
                                        runCatching {
                                            val bytes = res?.binaryData ?: res?.textContent?.encodeToByteArray() ?: return@launch
                                            val file = withContext(Dispatchers.IO) {
                                                ArtifactPreviewFileProvider.writeShareableFile(context, shortName, bytes)
                                            }
                                            val shareUri = FileProvider.getUriForFile(
                                                context,
                                                ArtifactPreviewFileProvider.authority(context),
                                                file,
                                            )
                                            val shareIntent = Intent(Intent.ACTION_SEND)
                                                .setType(res?.mimeType ?: "application/octet-stream")
                                                .putExtra(Intent.EXTRA_STREAM, shareUri)
                                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            val chooser = Intent.createChooser(shareIntent, shareChooserTitle)
                                            val activity = context.findActivity()
                                            if (activity == null) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            (activity ?: context).startActivity(chooser)
                                        }
                                    }
                                },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Share,
                                    contentDescription = tr("Share", "分享"),
                                    tint = colors.inkReading,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        Box {
                            IconButton(
                                onClick = { showOverflowMenu = true },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = tr("More options", "更多选项"),
                                    tint = colors.inkReading,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false },
                                containerColor = colors.surfacePopover,
                            ) {
                                if (res != null && !res.textContent.isNullOrEmpty() && (res.isHtml || res.isSvg)) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = if (showSourceCode) {
                                                    tr("Rendered preview", "渲染预览")
                                                } else {
                                                    tr("View source", "查看源码")
                                                },
                                                color = colors.inkReading,
                                            )
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            showSourceCode = !showSourceCode
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(tr("Copy path", "复制路径"), color = colors.inkReading) },
                                    onClick = {
                                        showOverflowMenu = false
                                        clipboard.setText(AnnotatedString(ResolvedEmbedResource.normalizePath(uri)))
                                    },
                                )
                                if (resolver != null) {
                                    DropdownMenuItem(
                                        text = { Text(tr("Reload", "重新加载"), color = colors.inkReading) },
                                        onClick = {
                                            showOverflowMenu = false
                                            reloadNonce += 1
                                        },
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = colors.subtleDivider)
                }

                // Board 083: Full-bleed HTML/SVG WebView directly without double-wrapping card
                when {
                    isDirectHtmlOrWeb && !showSourceCode -> {
                        val docHtml = remember(res?.textContent, res?.isSvg, isDark) {
                            val raw = res?.textContent
                            if (raw.isNullOrEmpty()) {
                                null
                            } else if (res?.isSvg == true) {
                                AndroidEmbedHtmlWrapper.wrapSvg(raw, isDark)
                            } else {
                                AndroidEmbedHtmlWrapper.wrapHtml(raw, isDark)
                            }
                        }
                        SandboxedHtmlWidgetWebView(
                            htmlContent = docHtml,
                            remoteUrl = if (docHtml == null) res?.uri else null,
                            isDarkMode = isDark,
                            allowInternalScroll = true,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .background(colors.canvasObsidian),
                        )
                    }

                    showSourceCode && res?.textContent != null -> {
                        val rawSource = res.textContent.orEmpty()
                        ProgressiveCodePreviewBox(
                            text = rawSource,
                            hasMoreRemoteBytes = res.hasMoreRemoteBytes,
                            loadedByteCount = res.nextByteOffset ?: rawSource.encodeToByteArray().size.toLong(),
                            initialLineLimit = 300,
                            fillsAvailableHeight = true,
                            onLoadMoreRemote = if (moreLoader != null && res.hasMoreRemoteBytes) {
                                {
                                    val updated = moreLoader(res)
                                    if (updated != null) {
                                        resolved = updated
                                        true
                                    } else {
                                        false
                                    }
                                }
                            } else {
                                null
                            },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        )
                    }

                    isFullHeightTextFile -> {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(12.dp),
                        ) {
                            MarkdownAgentEmbedCard(
                                src = uri,
                                explicitTitle = explicitTitle,
                                kind = kind,
                                isStreamingIncomplete = false,
                                allowFullScreenButton = false,
                                expandedHeightMode = true,
                                initialResolved = res,
                            )
                        }
                    }

                    else -> {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp),
                        ) {
                            MarkdownAgentEmbedCard(
                                src = uri,
                                explicitTitle = explicitTitle,
                                kind = kind,
                                isStreamingIncomplete = false,
                                allowFullScreenButton = false,
                                expandedHeightMode = true,
                                initialResolved = res,
                            )
                        }
                    }
                }
            }
        }
    }
}
