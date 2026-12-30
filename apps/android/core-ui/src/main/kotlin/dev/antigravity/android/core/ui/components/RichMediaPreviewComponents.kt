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
import android.util.LruCache
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.antigravity.android.core.ui.icons.ReplyGlyphs
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.markdown.EmbedHtmlWrapper
import dev.antigravity.shared.markdown.InlineEmbedSizingPolicy
import dev.antigravity.shared.model.CloudRelayWebNavigationPolicy
import dev.antigravity.shared.model.EmbedSubresourceProxyPolicy
import dev.antigravity.shared.model.ResolvedEmbedResource
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeTime
import dev.antigravity.shared.model.UeWords
import java.io.ByteArrayInputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Signals to inline rich-media embeds (e.g., pooled HTML/SVG WebViews) that their enclosing
 * `LazyColumn` is actively dragging or flinging so cold WebView content loads defer until scroll
 * settles, while warm pooled signature hits still attach immediately with 0ms delay.
 */
val LocalIsParentListScrolling = compositionLocalOf { false }

/** What this cache was called when a PDF in a reply was a strip of pages; `AppGraph` clears it by this name. */
typealias AndroidPdfThumbnailCache = AndroidEmbedFileDetailCache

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

    private val pageColors = LruCache<String, Int>(MAX_ENTRIES)

    /** What a page is drawn on, so its bottom fades into its own colour. */
    internal fun pageColor(key: String): Int? = pageColors.get(key)

    internal fun setPageColor(key: String, color: Int) {
        pageColors.put(key, color)
    }

    fun clearAll() {
        synchronized(cache) {
            cache.clear()
        }
        pageColors.evictAll()
    }
}

/**
 * Injects adaptive Light/Dark Antigravity theme CSS variables, responsive viewport meta, and
 * inline height or full-screen mobile scroll bridges into agent-generated HTML/SVG widgets
 * (1:1 parity with iOS `AntigravityEmbedHTMLWrapper`, backed by KMP `EmbedHtmlWrapper`).
 */
object AndroidEmbedHtmlWrapper {
    fun layoutBridgeScript(scaleToFitWidth: Boolean): String = if (scaleToFitWidth) {
        EmbedHtmlWrapper.inlineLayoutBridgeScript(
            scaleToFitWidth = true,
            platform = EmbedHtmlWrapper.Platform.ANDROID,
        )
    } else {
        EmbedHtmlWrapper.fullScreenMobileAdaptScript()
    }

    fun wrapHtml(rawHtml: String, isDarkMode: Boolean, scaleToFitWidth: Boolean = false): String =
        EmbedHtmlWrapper.wrapHtml(
            rawHtml = rawHtml,
            isDarkMode = isDarkMode,
            scaleToFitWidth = scaleToFitWidth,
            platform = EmbedHtmlWrapper.Platform.ANDROID,
        )

    fun wrapSvg(rawSvg: String, isDarkMode: Boolean, scaleToFitWidth: Boolean = false): String =
        EmbedHtmlWrapper.wrapSvg(
            rawSvg = rawSvg,
            isDarkMode = isDarkMode,
            scaleToFitWidth = scaleToFitWidth,
            platform = EmbedHtmlWrapper.Platform.ANDROID,
        )

    /**
     * Prepends a strict `<meta http-equiv="Content-Security-Policy">` tag right inside `<head>`
     * when a host-backed subresource proxy session is active.
     */
    fun injectSandboxCsp(csp: String, html: String): String {
        val escaped = csp.replace("\"", "&quot;")
        val meta = "<meta http-equiv=\"Content-Security-Policy\" content=\"$escaped\">"
        val headIdx = html.indexOf("<head>", ignoreCase = true)
        if (headIdx >= 0) {
            val insertAt = headIdx + "<head>".length
            return html.substring(0, insertAt) + "\n" + meta + "\n" + html.substring(insertAt)
        }
        return "$meta\n$html"
    }
}

/**
 * Process-local `shouldInterceptRequest` router for PocketIon's same-origin HTML subresource proxy
 * (1:1 parity with iOS `EmbedSubresourceSchemeRouter`).
 *
 * Serves both the entry HTML document and validated relative subresources (`styles.css`, `app.js`,
 * local images/fonts/audio) over `https://<random-token>.embed.pocketion.invalid/...` by routing
 * cache-missed assets through the frozen preview session's `LocalEmbedResourceResolver`.
 */
object AndroidEmbedSubresourceProxyRouter {
    private const val SUBRESOURCE_TIMEOUT_MS = 12_000L

    data class RegisteredSession(
        val token: String,
        val entryUrl: String,
    )

    private data class CachedSubresource(
        val statusCode: Int,
        val reasonPhrase: String,
        val mimeBase: String,
        val encoding: String?,
        val bytes: ByteArray,
    )

    private class PreviewSession(
        val token: String,
        val jail: EmbedSubresourceProxyPolicy.SubresourceJail,
        val entryPath: String,
        val entryHtmlBytes: ByteArray,
        val virtualOrigin: String,
        val cspHeader: String,
        val resolver: suspend (String) -> ResolvedEmbedResource?,
    ) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val rpcSemaphore = Semaphore(EmbedSubresourceProxyPolicy.MAX_CONCURRENT_REQUESTS_PER_SESSION)
        val cache = ConcurrentHashMap<String, CachedSubresource>()
        val inFlight = ConcurrentHashMap<String, CompletableDeferred<CachedSubresource>>()
        val uniquePaths = ConcurrentHashMap.newKeySet<String>()
        val totalBytesServed = AtomicLong(0L)
        val revoked = AtomicBoolean(false)

        fun revoke() {
            if (revoked.compareAndSet(false, true)) {
                scope.cancel()
                val expired = errorResult(403, "Forbidden")
                inFlight.values.forEach { it.complete(expired) }
                inFlight.clear()
            }
        }
    }

    private val sessions = ConcurrentHashMap<String, PreviewSession>()

    fun registerSession(
        wrappedHtml: String,
        jail: EmbedSubresourceProxyPolicy.SubresourceJail,
        resolver: suspend (String) -> ResolvedEmbedResource?,
    ): RegisteredSession {
        val token = UUID.randomUUID().toString().replace("-", "").lowercase()
        val entryUrl = EmbedSubresourceProxyPolicy.buildAndroidEntryUrl(token, jail)
        val virtualOrigin = "https://$token${EmbedSubresourceProxyPolicy.ANDROID_VIRTUAL_HOST_SUFFIX}"
        val csp = EmbedSubresourceProxyPolicy.buildSandboxCsp(virtualOrigin)
        val securedHtml = AndroidEmbedHtmlWrapper.injectSandboxCsp(csp, wrappedHtml)
        val entryPath = EmbedSubresourceProxyPolicy.buildEntryPath(jail)
        val session = PreviewSession(
            token = token,
            jail = jail,
            entryPath = entryPath,
            entryHtmlBytes = securedHtml.toByteArray(Charsets.UTF_8),
            virtualOrigin = virtualOrigin,
            cspHeader = csp,
            resolver = resolver,
        )
        sessions[token] = session
        return RegisteredSession(token = token, entryUrl = entryUrl)
    }

    fun unregisterSession(token: String) {
        sessions.remove(token)?.revoke()
    }

    /**
     * Intercepts requests to `https://<token>.embed.pocketion.invalid/...`.
     * Returns `null` only for unrelated origins; virtual-origin requests are ALWAYS handled in-process
     * and never fall through to the network stack.
     */
    fun intercept(rawUrl: String?): WebResourceResponse? {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val host = EmbedSubresourceProxyPolicy.extractAndroidVirtualHost(trimmed) ?: return null

        val token = EmbedSubresourceProxyPolicy.extractAndroidSessionToken(host)
            ?: return toWebResourceResponse(errorResult(403, "Forbidden"))
        val session = sessions[token]?.takeIf { !it.revoked.get() }
            ?: return toWebResourceResponse(errorResult(403, "Forbidden"))

        val rawPath = extractRawPath(trimmed)
        if (rawPath == session.entryPath) {
            return WebResourceResponse(
                "text/html",
                "utf-8",
                200,
                "OK",
                mapOf(
                    "Content-Security-Policy" to session.cspHeader,
                    "X-Content-Type-Options" to "nosniff",
                    "Cache-Control" to "no-store",
                ),
                ByteArrayInputStream(session.entryHtmlBytes),
            )
        }

        return when (val resolution = EmbedSubresourceProxyPolicy.resolveRequest(session.jail, rawPath)) {
            is EmbedSubresourceProxyPolicy.SubresourceResolution.Blocked ->
                toWebResourceResponse(errorResult(resolution.httpStatus, reasonForStatus(resolution.httpStatus)))

            is EmbedSubresourceProxyPolicy.SubresourceResolution.Allowed -> {
                val cached = session.cache[resolution.relativePath]
                if (cached != null) {
                    toWebResourceResponse(cached, origin = session.virtualOrigin)
                } else {
                    val fetched = fetchSubresourceBlocking(session, resolution)
                    toWebResourceResponse(fetched, origin = session.virtualOrigin)
                }
            }
        }
    }

    private fun fetchSubresourceBlocking(
        session: PreviewSession,
        allowed: EmbedSubresourceProxyPolicy.SubresourceResolution.Allowed,
    ): CachedSubresource {
        if (session.revoked.get()) return errorResult(403, "Forbidden")
        session.cache[allowed.relativePath]?.let { return it }

        val candidate = CompletableDeferred<CachedSubresource>()
        val existing = session.inFlight.putIfAbsent(allowed.relativePath, candidate)
        if (existing != null) {
            return runCatching {
                runBlocking { withTimeoutOrNull(SUBRESOURCE_TIMEOUT_MS) { existing.await() } }
            }.getOrNull() ?: errorResult(504, "Gateway Timeout")
        }

        val outcome = try {
            val isNewPath = session.uniquePaths.add(allowed.relativePath)
            if (isNewPath && session.uniquePaths.size > EmbedSubresourceProxyPolicy.MAX_SUBRESOURCES_PER_SESSION) {
                session.uniquePaths.remove(allowed.relativePath)
                errorResult(429, "Too Many Requests")
            } else {
                runBlocking {
                    withTimeoutOrNull(SUBRESOURCE_TIMEOUT_MS) {
                        session.rpcSemaphore.withPermit {
                            if (session.revoked.get()) {
                                errorResult(403, "Forbidden")
                            } else {
                                val resolved = withContext(session.scope.coroutineContext) {
                                    runCatching { session.resolver(allowed.hostUri) }.getOrNull()
                                }
                                buildCachedResponse(session, allowed, resolved)
                            }
                        }
                    } ?: errorResult(504, "Gateway Timeout")
                }
            }
        } catch (_: CancellationException) {
            errorResult(403, "Forbidden")
        } catch (_: Throwable) {
            errorResult(502, "Bad Gateway")
        } finally {
            session.inFlight.remove(allowed.relativePath, candidate)
        }

        if (outcome.statusCode == 200) {
            session.cache[allowed.relativePath] = outcome
        }
        candidate.complete(outcome)
        return outcome
    }

    private fun buildCachedResponse(
        session: PreviewSession,
        allowed: EmbedSubresourceProxyPolicy.SubresourceResolution.Allowed,
        resolved: ResolvedEmbedResource?,
    ): CachedSubresource {
        if (resolved == null) return errorResult(404, "Not Found")
        val bytes = resolved.binaryData ?: resolved.textContent?.toByteArray(Charsets.UTF_8)
            ?: return errorResult(404, "Not Found")
        if (resolved.isTruncated || bytes.size > EmbedSubresourceProxyPolicy.MAX_SINGLE_SUBRESOURCE_BYTES) {
            return errorResult(413, "Payload Too Large")
        }
        val newTotal = session.totalBytesServed.addAndGet(bytes.size.toLong())
        if (newTotal > EmbedSubresourceProxyPolicy.MAX_TOTAL_SESSION_BYTES) {
            session.totalBytesServed.addAndGet(-bytes.size.toLong())
            return errorResult(413, "Payload Too Large")
        }
        val mimeBase = allowed.mimeType.substringBefore(';').trim()
        return CachedSubresource(
            statusCode = 200,
            reasonPhrase = "OK",
            mimeBase = mimeBase,
            encoding = if (allowed.isText) "utf-8" else null,
            bytes = bytes,
        )
    }

    private fun extractRawPath(rawUrl: String): String {
        val noFrag = rawUrl.substringBefore('#')
        val noQuery = noFrag.substringBefore('?')
        val schemeIdx = noQuery.indexOf("://")
        if (schemeIdx < 0) return "/"
        val afterScheme = noQuery.substring(schemeIdx + 3)
        val slashIdx = afterScheme.indexOf('/')
        return if (slashIdx < 0) "/" else afterScheme.substring(slashIdx)
    }

    private fun errorResult(statusCode: Int, reason: String): CachedSubresource = CachedSubresource(
        statusCode = statusCode,
        reasonPhrase = reason,
        mimeBase = "text/plain",
        encoding = "utf-8",
        bytes = ByteArray(0),
    )

    private fun reasonForStatus(statusCode: Int): String = when (statusCode) {
        400 -> "Bad Request"
        403 -> "Forbidden"
        404 -> "Not Found"
        413 -> "Payload Too Large"
        429 -> "Too Many Requests"
        else -> "Error"
    }

    private fun toWebResourceResponse(
        cached: CachedSubresource,
        origin: String? = null,
    ): WebResourceResponse {
        val headers = buildMap {
            put("X-Content-Type-Options", "nosniff")
            put("Cache-Control", if (cached.statusCode == 200) "private, max-age=300" else "no-store")
            if (!origin.isNullOrEmpty()) {
                put("Access-Control-Allow-Origin", origin)
            }
        }
        return WebResourceResponse(
            cached.mimeBase,
            cached.encoding,
            cached.statusCode,
            cached.reasonPhrase,
            headers,
            ByteArrayInputStream(cached.bytes),
        )
    }
}

private val opaqueRgb = Regex("rgba?\\((\\d{1,3}), ?(\\d{1,3}), ?(\\d{1,3})(?:, ?1(?:\\.0)?)?\\)")

/** A browser's computed colour as ARGB; null if it is see-through or no colour at all. */
internal fun opaqueCssColor(css: String?): Int? {
    if (css == null || css.length > 40) return null
    val parts = opaqueRgb.matchEntire(css.trim())?.groupValues ?: return null
    val (red, green, blue) = parts.drop(1).take(3).map { it.toInt() }
    if (red > 255 || green > 255 || blue > 255) return null
    return AndroidColor.rgb(red, green, blue)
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

        @Volatile
        var onPageColor: ((Int) -> Unit)? = null

        /** `rgb(255, 255, 255)`, as the page's own style says it. Anything else is not a colour to fade into. */
        @JavascriptInterface
        fun postPageColor(css: String?) {
            val color = opaqueCssColor(css) ?: return
            val callback = onPageColor ?: return
            mainHandler.post { callback(color) }
        }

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
        var onFinished: (() -> Unit)? = null
        var onFailed: (() -> Unit)? = null

        override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
            super.onReceivedError(view, request, error)
            if (request?.isForMainFrame == true && allowedRemoteUrl != null) onFailed?.invoke()
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            if (url != "about:blank") onFinished?.invoke()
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
            AndroidEmbedSubresourceProxyRouter.intercept(url)?.let { return it }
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
    private const val PREWARM_TARGET_IDLE = 2

    internal fun hasWarmEntry(signature: String): Boolean =
        idlePool.any { it.lastSignature == signature }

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
        entry.client.onFinished = null
        entry.client.onFailed = null
        entry.heightBridge.onMeasuredHeight = null
        entry.heightBridge.onPageColor = null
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
        if (clearAll) {
            hasCreatedEntry = false
        }
    }

    /**
     * Creates warm inline `WebView` instances while a chat is idle. The first one in a process loads
     * Chromium; doing that when a card scrolls into view drops frames.
     */
    fun prewarm(context: Context) {
        val appContext = context.applicationContext
        while (idlePool.size < PREWARM_TARGET_IDLE && idlePool.size < MAX_IDLE) {
            idlePool.addLast(createEntry(appContext))
        }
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
            entry.client.onFinished = null
            entry.client.onFailed = null
            entry.heightBridge.onMeasuredHeight = null
            entry.heightBridge.onPageColor = null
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
    entrySourceUri: String? = null,
    embedResourceResolver: (suspend (String) -> ResolvedEmbedResource?)? = null,
    isDarkMode: Boolean = isSystemInDarkTheme(),
    allowInternalScroll: Boolean = true,
    onMeasuredHeight: ((Int) -> Unit)? = null,
    onPageColor: ((Int) -> Unit)? = null,
    onFinished: (() -> Unit)? = null,
    onFailed: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val style = LocalPocketIonStyle.current
    val isParentListScrolling = LocalIsParentListScrolling.current
    val effectiveResolver = embedResourceResolver ?: LocalEmbedResourceResolver.current
    val boundHostName = LocalEmbedHost.current?.name
    var pooledEntryRef by remember { mutableStateOf<AndroidInlineWebViewPool.PooledEntry?>(null) }
    var standaloneWebViewRef by remember { mutableStateOf<WebView?>(null) }
    var activeProxyToken by remember { mutableStateOf<String?>(null) }
    val signature = remember(htmlContent, remoteUrl, entrySourceUri, boundHostName, isDarkMode) {
        "$isDarkMode|${EmbedHtmlWrapper.contentFingerprint(htmlContent)}|${remoteUrl.orEmpty()}|${entrySourceUri.orEmpty()}|${boundHostName.orEmpty()}"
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

    // What failed isn't kept as this page: the next attempt loads it again.
    val onPageFailed = {
        lastLoadedSignature = ""
        onFailed?.invoke()
        Unit
    }

    DisposableEffect(allowInternalScroll) {
        onDispose {
            activeProxyToken?.let { token ->
                activeProxyToken = null
                AndroidEmbedSubresourceProxyRouter.unregisterSession(token)
            }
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

    val deferColdWebViewMount = !allowInternalScroll &&
        isParentListScrolling &&
        pooledEntryRef == null &&
        !AndroidInlineWebViewPool.hasWarmEntry(signature)

    if (deferColdWebViewMount) {
        Box(modifier = modifier.background(style.colors.canvasObsidian))
        return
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
                entry.heightBridge.onPageColor = onPageColor
                entry.client.onFinished = onFinished
                entry.client.onFailed = onPageFailed
                if (matchedWarm) {
                    lastLoadedSignature = signature
                    if (onMeasuredHeight != null) {
                        entry.webView.evaluateJavascript("window.__agyPostHeight && window.__agyPostHeight()", null)
                    }
                }
                entry.webView
            } else {
                WebView(ctx).apply {
                    // A page as high as the window (100vh) would be 0 high if the height wrapped its content.
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    setBackgroundColor(surfaceBgColor)
                    overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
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
                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            if (view != null && url != "about:blank") {
                                view.evaluateJavascript(EmbedHtmlWrapper.fullScreenMobileAdaptScript(), null)
                            }
                        }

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
                            AndroidEmbedSubresourceProxyRouter.intercept(url)?.let { return it }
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
                entry.heightBridge.onPageColor = onPageColor
                entry.client.onFinished = onFinished
                entry.client.onFailed = onPageFailed
            }
            if (lastLoadedSignature != signature && (allowInternalScroll || !isParentListScrolling)) {
                activeProxyToken?.let { oldToken ->
                    activeProxyToken = null
                    AndroidEmbedSubresourceProxyRouter.unregisterSession(oldToken)
                }
                lastLoadedSignature = signature
                when {
                    !htmlContent.isNullOrEmpty() -> {
                        val jail = EmbedSubresourceProxyPolicy.deriveJail(entrySourceUri)
                        if (jail != null && effectiveResolver != null) {
                            val registered = AndroidEmbedSubresourceProxyRouter.registerSession(
                                wrappedHtml = htmlContent,
                                jail = jail,
                                resolver = effectiveResolver,
                            )
                            activeProxyToken = registered.token
                            wv.loadUrl(registered.entryUrl)
                        } else {
                            wv.loadDataWithBaseURL(
                                "https://antigravity.local/",
                                htmlContent,
                                "text/html",
                                "utf-8",
                                null,
                            )
                        }
                    }
                    !remoteUrl.isNullOrEmpty() -> {
                        wv.loadUrl(remoteUrl)
                    }
                }
            }
        },
    )
}

/** Where a video is. It outlives the player, which turning the phone replaces. */
private class VideoPlace(private var savedMs: Int) {
    var player: LoopingVideoView? = null
    val milliseconds: Int get() = player?.placeMs ?: savedMs

    fun leave() {
        savedMs = milliseconds
        player = null
    }

    companion object {
        val Saver = Saver<VideoPlace, Int>(save = { it.milliseconds }, restore = { VideoPlace(it) })
    }
}

/** Android's own player, over and over. It stops with the app and stays where it was. */
internal class LoopingVideoView(context: Context) : VideoView(context) {
    private var place = 0
    val placeMs: Int get() = currentPosition.takeIf { it > 0 } ?: place
    private var isLeft = false

    init {
        // Coming back opens the video again: it goes to its place, and waits there for Play.
        setOnPreparedListener { player ->
            player.isLooping = true
            if (place > 0) seekTo(place)
            if (!isLeft) start()
        }
    }

    fun play(uri: Uri, fromMs: Int = 0) {
        place = fromMs
        isLeft = false
        setVideoURI(uri)
    }

    /** Has to come before the system takes the surface away, and the player with it. */
    fun leave() {
        isLeft = true
        place = placeMs
        if (isPlaying) pause()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        if (visibility != View.VISIBLE) leave()
        super.onWindowVisibilityChanged(visibility)
    }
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
    val place = rememberSaveable(fileNameHint, remoteUrl, saver = VideoPlace.Saver) { VideoPlace(0) }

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
            val cleanHint = ResolvedEmbedResource.sanitizeShareFileName(fileNameHint).ifBlank { fileNameHint }
            val ext = cleanHint.substringAfterLast('.', "mp4").lowercase()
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

    // A stopping activity can lose its surfaces before its windows are told that they are gone.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { place.player?.leave() }

    val uri = playableUri
    if (uri == null) {
        Box(
            modifier = modifier.background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            PocketIonBrandRingSpinner(
                size = UeSpec.Ring.ALONE.dp,
                tint = Color.White,
                label = UeWords.loading(tr("the video", "视频"), LocalAppLanguage.current),
            )
        }
    } else {
        AndroidView(
            modifier = modifier.background(Color.Black),
            factory = { ctx ->
                LoopingVideoView(ctx).apply {
                    val controller = MediaController(ctx)
                    controller.setAnchorView(this)
                    setMediaController(controller)
                }
            },
            update = { vv ->
                if (vv.tag != uri.toString()) {
                    vv.tag = uri.toString()
                    vv.play(uri, fromMs = place.milliseconds)
                    place.player = vv
                }
            },
            onRelease = { vv ->
                place.leave()
                vv.setMediaController(null)
                vv.stopPlayback()
            },
        )
    }
}

/** Bars of a sound, in dp. They stand for a recording; they aren't measured from it. */
private val SOUND_BARS = intArrayOf(
    6, 10, 14, 9, 18, 22, 12, 8, 16, 20, 10, 14, 24, 12, 8, 18, 14, 9, 20, 12, 7, 15, 10, 18, 8, 12,
)

/** A sound: one row with Play, bars that fill as it plays, and the time. Its name stands under it. */
@Composable
internal fun SandboxedAudioPreviewRow(
    name: String,
    binaryData: ByteArray?,
    remoteUrl: String?,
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
    val positionMs = remember { mutableIntStateOf(0) }
    var didFail by remember { mutableStateOf(false) }

    LaunchedEffect(binaryData, remoteUrl, name) {
        isReady = false
        isPlaying = false
        didFail = false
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
                    val ext = name.substringAfterLast('.', "m4a").lowercase()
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
                positionMs.intValue = 0
            }
            mediaPlayer = prepared
            durationMs = prepared.duration.coerceAtLeast(0)
            isReady = true
        } else {
            didFail = true
        }
    }

    LaunchedEffect(isPlaying, mediaPlayer) {
        while (isPlaying) {
            val mp = mediaPlayer ?: break
            positionMs.intValue = runCatching { mp.currentPosition }.getOrDefault(positionMs.intValue)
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

    // The bars read the position as they are drawn, the time once a second: playing recomposes nothing else.
    val time by remember {
        derivedStateOf {
            val position = positionMs.intValue
            if (isPlaying || position > 0) formatAudioDuration(position) else formatAudioDuration(durationMs)
        }
    }
    val played = colors.inkReading
    val unplayed = remember(colors) { colors.inkReading.copy(alpha = 0.25f) }
    ReplySurface(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = ReplyContentMetrics.RowHeight)
                .padding(start = style.spacing.s12, end = ReplyContentMetrics.SurfacePadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(style.spacing.s12),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(colors.monochromeCtaBackground)
                    .clickable(enabled = isReady, role = Role.Button) {
                        val mp = mediaPlayer ?: return@clickable
                        if (isPlaying) {
                            runCatching { mp.pause() }
                            isPlaying = false
                        } else {
                            runCatching { mp.start() }
                            isPlaying = true
                        }
                    }
                    .testTag("embed-audio-play"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isPlaying) ReplyGlyphs.Pause else ReplyGlyphs.Play,
                    contentDescription = if (isPlaying) tr("Pause $name", "暂停 $name") else tr("Play $name", "播放 $name"),
                    tint = colors.monochromeCtaForeground,
                    modifier = Modifier.size(16.dp),
                )
            }

            if (didFail) {
                Text(
                    text = UeWords.couldnt(tr("play the audio", "播放音频"), LocalAppLanguage.current),
                    style = style.reply.note,
                    color = colors.inkSecondary,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .height(24.dp)
                        .clipToBounds(),
                ) {
                    val width = 3.dp.toPx()
                    val step = 6.dp.toPx()
                    val position = positionMs.intValue
                    val done = if (durationMs > 0) (SOUND_BARS.size * position.toFloat() / durationMs).roundToInt() else 0
                    val radius = CornerRadius(2.dp.toPx())
                    SOUND_BARS.forEachIndexed { index, bar ->
                        val height = bar.dp.toPx()
                        drawRoundRect(
                            color = if (index < done) played else unplayed,
                            topLeft = Offset(index * step, (size.height - height) / 2f),
                            size = Size(width, height),
                            cornerRadius = radius,
                        )
                    }
                }
                Text(text = time, style = style.reply.noteNumber, color = colors.inkMuted, maxLines = 1)
            }
        }
    }
}

internal fun formatAudioDuration(ms: Int): String = UeTime.clock(ms / 1_000L)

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
                PocketIonBrandRingSpinner(
                    size = UeSpec.Ring.ALONE.dp,
                    label = UeWords.loading(tr("the document", "文档"), LocalAppLanguage.current),
                )
            }
        }
        renderedPages.isEmpty() -> {
            Box(
                modifier = modifier.fillMaxWidth().padding(style.spacing.s16),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = UeWords.couldnt(tr("open the PDF", "打开 PDF"), LocalAppLanguage.current),
                    style = style.typography.bodyMedium,
                    color = colors.inkSecondary,
                )
            }
        }
        else -> {
            Column(
                modifier = modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(style.spacing.s8),
            ) {
                if (totalPages > renderedPages.size) {
                    Text(
                        text = tr(
                            "Showing first ${renderedPages.size} of $totalPages pages",
                            "显示前 ${renderedPages.size} / $totalPages 页",
                        ),
                        style = style.typography.bodySmall,
                        color = colors.inkMuted,
                        modifier = Modifier.padding(horizontal = style.spacing.s12, vertical = style.spacing.s4),
                    )
                }
                renderedPages.forEachIndexed { idx, bitmap ->
                    Image(
                        bitmap = bitmap,
                        contentDescription = tr("PDF page ${idx + 1}", "PDF 第 ${idx + 1} 页"),
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(style.radii.sm8))
                            .background(Color.White),
                    )
                }
            }
        }
    }
}

internal enum class OpenWithResult { OPENED, NO_APP, FAILED }

/**
 * Hands a document to another app through a read-only, single-file [ArtifactPreviewFileProvider] grant. Android has no
 * built-in Office renderer, so the user explicitly picks the viewer in the system chooser (parity with iOS
 * `QuickLookDocumentLauncher`).
 */
internal suspend fun openWithOtherApp(
    context: Context,
    fileName: String,
    mimeType: String,
    bytes: ByteArray,
    chooserTitle: String,
): OpenWithResult = try {
    val file = withContext(Dispatchers.IO) { ArtifactPreviewFileProvider.writeShareableFile(context, fileName, bytes) }
    val uri = FileProvider.getUriForFile(context, ArtifactPreviewFileProvider.authority(context), file)
    val viewIntent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, mimeType)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startFromPage(Intent.createChooser(viewIntent, chooserTitle))
    OpenWithResult.OPENED
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: ActivityNotFoundException) {
    OpenWithResult.NO_APP
} catch (_: Exception) {
    OpenWithResult.FAILED
}

/** An Office document opened full screen: its row, and the button that hands it to the app that can show it. */
@Composable
internal fun DocumentOpenWithCard(
    documentBytes: ByteArray,
    fileName: String,
    mimeType: String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var result by remember(documentBytes) { mutableStateOf(OpenWithResult.OPENED) }
    val chooserTitle = tr("Open with", "打开方式")
    ReplySurface(modifier = modifier) {
        ReplyRow(
            name = fileName,
            detail = when (result) {
                OpenWithResult.OPENED -> remember(documentBytes.size) {
                    Formatter.formatShortFileSize(context, documentBytes.size.toLong())
                }
                OpenWithResult.NO_APP -> tr("No installed app can open this document.", "没有可打开此文档的已安装应用。")
                OpenWithResult.FAILED -> tr("Couldn’t prepare the document.", "无法准备该文档。")
            },
            trailing = {
                ReplyRowButton(
                    text = tr("Open with…", "用其他应用打开…"),
                    onClick = {
                        scope.launch {
                            result = openWithOtherApp(context, fileName, mimeType, documentBytes, chooserTitle)
                        }
                    },
                    modifier = Modifier.testTag("button-open-document-with"),
                )
            },
        ) {
            AntigravityFileIcon(
                path = fileName,
                size = ReplyContentMetrics.RowIcon,
                container = AntigravityFileIconContainer.BARE,
            )
        }
    }
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Retry in a toast can come after a rotation, when the activity of the page is gone. */
internal fun Context.startFromPage(intent: Intent) {
    val activity = findActivity()
    if (activity != null && !activity.isDestroyed) {
        activity.startActivity(intent)
    } else {
        (activity?.applicationContext ?: this).startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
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
internal fun ProgressiveCodePreviewBox(
    text: String,
    hasMoreRemoteBytes: Boolean,
    loadedByteCount: Long,
    initialLineLimit: Int = 300,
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
            val loading = UeWords.loading(tr("the file", "文件"), LocalAppLanguage.current)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(style.spacing.s16)
                    .semantics { contentDescription = loading },
            ) {
                PocketIonBrandRingSpinner(size = UeSpec.Ring.INLINE.dp)
            }
        } else {
            val visibleBlocks = remember(blocks, visibleBlockCount) {
                blocks.take(visibleBlockCount)
            }
            SelectionContainer(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(style.spacing.s12),
                ) {
                    itemsIndexed(
                        items = visibleBlocks,
                        key = { index, _ -> index },
                    ) { _, block ->
                        Text(
                            text = block,
                            style = style.typography.mono12,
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
                    .padding(horizontal = style.spacing.s12, vertical = style.spacing.s8),
                verticalArrangement = Arrangement.spacedBy(style.spacing.s6),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(style.spacing.s8),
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
                        style = style.typography.mono12,
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )

                    if (hasMoreLocalLines) {
                        ReplyRowButton(
                            text = tr("Load more", "加载更多"),
                            onClick = { visibleLineLimit += CODE_PREVIEW_PAGE_STEP_LINES },
                            modifier = Modifier.testTag("button-code-load-more"),
                        )
                        if (totalLines - displayedLineCount > CODE_PREVIEW_PAGE_STEP_LINES) {
                            ReplyRowButton(
                                text = tr("Show all", "显示全部"),
                                onClick = { visibleLineLimit = totalLines },
                                modifier = Modifier.testTag("button-code-show-all"),
                            )
                        }
                    } else if (hasMoreRemoteBytes && onLoadMoreRemote != null) {
                        ReplyRowButton(
                            text = tr("Load more (+2 MB)", "加载更多 (+2 MB)"),
                            isWorking = isLoadingRemoteMore,
                            onClick = {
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
                            modifier = Modifier.testTag("button-code-load-more-remote"),
                        )
                    }
                }
                if (remoteLoadFailed) {
                    Text(
                        text = tr(
                            "Couldn’t load more. Tap Load more to retry.",
                            "无法加载更多，点击“加载更多”重试。",
                        ),
                        style = style.typography.bodySmall,
                        color = colors.statusError,
                    )
                }
            }
        }
    }
}
