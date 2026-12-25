package dev.antigravity.android.ui.pairing

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.antigravity.android.core.platform.AndroidHeadlessCookieRenewer
import dev.antigravity.android.core.platform.CloudRelayCookieBridge
import dev.antigravity.android.core.ui.components.PocketIonBannerTone
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonModalDialog
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonStatusBanner
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.components.keepsItsDrags
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CloudRelayWebNavigationPolicy
import dev.antigravity.shared.model.RemoteControlPairingGuide
import dev.antigravity.shared.model.RemoteHostInstance
import dev.antigravity.shared.protocol.SapisidHashGenerator
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Result captured from an authenticated Google Cloud Relay WebView session on Android.
 */
data class CloudRelayCapturedSession(
    val cookieHeader: String,
    val relayApiKey: String? = null,
    val authUser: String? = null,
    val finalUrl: String? = null,
)

private data class WebViewLoadErrorMeta(
    val errorCode: Int?,
    val rawDescription: String?,
)

/**
 * Full-screen Material 3 Google Cloud Relay WebView sign-in modal with 1:1 feature parity
 * against iOS `CloudRelaySignInSheet`:
 * - Strips Android WebView `; wv)` UA marker so Google OAuth never rejects with `disallowed_useragent`.
 * - Injects a `fetch`/`XMLHttpRequest` interceptor capturing the exact `ApiService` `X-Goog-Api-Key`,
 *   `X-Goog-AuthUser`, and `?key=` query parameter while ignoring unrelated telemetry hosts.
 * - Normalizes `antigravity.google` -> `antigravity.google.com` for cookie extraction.
 * - Applies two-phase capture timers (8s loading ceiling + 2.5s post-load grace) so slow VPN loads never dismiss early or stall login.
 * - Surfaces actionable bilingual navigation errors, collapses the bottom progress strip on failure,
 *   and automatically retries when network/VPN connectivity recovers or the app resumes.
 */
@SuppressLint("SetJavaScriptEnabled", "MissingPermission")
@Composable
fun CloudRelaySignInScreen(
    targetRelayUrl: String = SapisidHashGenerator.DEFAULT_ORIGIN,
    onAuthenticated: (CloudRelayCapturedSession) -> Unit,
    onCancel: () -> Unit,
    hostName: String? = null,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val radii = style.radii
    val metrics = style.metrics
    val lightBrowserColors = remember { AntigravityDesignTokens.extendedColors(darkTheme = false) }
    val lang = LocalAppLanguage.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val normalizedUrl = remember(targetRelayUrl) { normalizeRelayStartUrl(targetRelayUrl) }
    val targetHost = remember(normalizedUrl) {
        runCatching { Uri.parse(normalizedUrl).host }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: "antigravity.google.com"
    }

    var currentUrl by remember { mutableStateOf(normalizedUrl) }
    var isLoading by remember { mutableStateOf(true) }
    var hasCommittedPage by remember { mutableStateOf(false) }
    var loadErrorMeta by remember { mutableStateOf<WebViewLoadErrorMeta?>(null) }
    var transientStatusHint by remember { mutableStateOf<String?>(null) }
    var overflowMenuExpanded by remember { mutableStateOf(false) }
    // Something may be typed into it: from here on only the button and Back close the sheet.
    var isPageTouched by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val loadErrorText = remember(loadErrorMeta, lang) {
        loadErrorMeta?.let { meta ->
            formatCloudRelayWebViewError(meta.errorCode, meta.rawDescription, lang)
        }
    }

    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val autoRetryGate = remember { CloudRelayAndroidAutoRetryGate() }
    var pendingAutoRetryRunnable by remember { mutableStateOf<Runnable?>(null) }
    var pendingLoadStallRunnable by remember { mutableStateOf<Runnable?>(null) }
    val stateHolder = remember(targetHost) {
        CloudRelayWebCaptureState(
            targetHost = targetHost,
            onStatus = { transientStatusHint = it },
            onAuthenticated = onAuthenticated,
        )
    }
    SideEffect {
        stateHolder.appLanguage = lang
    }

    fun cancelPendingAutoRetry() {
        pendingAutoRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingAutoRetryRunnable = null
    }

    fun cancelLoadStallWatchdog() {
        pendingLoadStallRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingLoadStallRunnable = null
    }

    fun scheduleLoadStallWatchdog(host: String) {
        cancelLoadStallWatchdog()
        val target = host.ifBlank { targetHost }
        val runnable = Runnable {
            pendingLoadStallRunnable = null
            if (!stateHolder.hasCompleted && isLoading && loadErrorMeta == null) {
                Log.w(CLOUD_RELAY_SIGNIN_LOG_TAG, "WebView navigation timed out host=$target")
                stateHolder.cancelPendingTimers(mainHandler)
                runCatching { webViewRef?.stopLoading() }
                isLoading = false
                transientStatusHint = null
                loadErrorMeta = WebViewLoadErrorMeta(
                    errorCode = WebViewClient.ERROR_TIMEOUT,
                    rawDescription = "ERR_TIMED_OUT ($target)",
                )
            }
        }
        pendingLoadStallRunnable = runnable
        mainHandler.postDelayed(runnable, NAVIGATION_STALL_TIMEOUT_MS)
    }

    fun triggerReload(resetAutoRetryBudget: Boolean, bypassCache: Boolean = true) {
        cancelPendingAutoRetry()
        if (resetAutoRetryBudget) {
            autoRetryGate.resetAfterManualActionOrSuccess()
        }
        loadErrorMeta = null
        isLoading = true
        val reloadTarget = currentUrl.takeIf {
            it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
        } ?: normalizedUrl
        val reloadHost = runCatching { Uri.parse(reloadTarget).host }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: targetHost
        scheduleLoadStallWatchdog(reloadHost)
        // Abort any stalled pre-VPN request before starting a fresh navigation over the new route.
        runCatching { webViewRef?.stopLoading() }
        if (bypassCache) {
            runCatching { webViewRef?.settings?.cacheMode = WebSettings.LOAD_NO_CACHE }
            webViewRef?.loadUrl(
                reloadTarget,
                mapOf(
                    "Cache-Control" to "no-cache",
                    "Pragma" to "no-cache",
                ),
            )
        } else {
            runCatching { webViewRef?.settings?.cacheMode = WebSettings.LOAD_DEFAULT }
            webViewRef?.loadUrl(reloadTarget)
        }
    }

    fun scheduleCoalescedAutoRetry(reason: String) {
        cancelPendingAutoRetry()
        val runnable = Runnable {
            pendingAutoRetryRunnable = null
            val canRetryFailedLoad = loadErrorMeta != null && !isLoading
            val canRestartStalledInitialLoad = !hasCommittedPage && isLoading
            if (!stateHolder.hasCompleted && (canRetryFailedLoad || canRestartStalledInitialLoad)) {
                Log.i(
                    CLOUD_RELAY_SIGNIN_LOG_TAG,
                    "Auto-retrying WebView load after recovery ($reason, stalledProvisional=$canRestartStalledInitialLoad)",
                )
                triggerReload(resetAutoRetryBudget = false, bypassCache = true)
            }
        }
        pendingAutoRetryRunnable = runnable
        mainHandler.postDelayed(runnable, AUTO_RETRY_SETTLE_DELAY_MS)
    }

    val displayHost = remember(currentUrl, targetHost) {
        runCatching { Uri.parse(currentUrl).host }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: targetHost
    }

    DisposableEffect(lifecycleOwner, context, stateHolder) {
        AndroidHeadlessCookieRenewer.beginInteractiveSignIn()
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> autoRetryGate.recordOnPause()
                Lifecycle.Event.ON_RESUME -> {
                    if (autoRetryGate.shouldAutoRetryOnResume(
                            hasActiveError = loadErrorMeta != null,
                            isLoading = isLoading,
                            isStalledProvisionalLoad = isLoading && !hasCommittedPage,
                            didCompleteCapture = stateHolder.hasCompleted,
                        )
                    ) {
                        scheduleCoalescedAutoRetry("lifecycle-resume")
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val networkCallback = object : ConnectivityManager.NetworkCallback() {
            private fun dispatchCapabilities(network: Network, caps: NetworkCapabilities?) {
                val hasInternet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
                val hasVpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
                val hasWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
                val hasCell = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
                val sig = "$network:$hasInternet:$hasVpn:$hasWifi:$hasCell"
                mainHandler.post {
                    if (autoRetryGate.shouldAutoRetryOnNetworkSignature(
                            isSatisfied = hasInternet,
                            signature = sig,
                            hasActiveError = loadErrorMeta != null,
                            isLoading = isLoading,
                            isStalledProvisionalLoad = isLoading && !hasCommittedPage,
                            didCompleteCapture = stateHolder.hasCompleted,
                        )
                    ) {
                        scheduleCoalescedAutoRetry("network-$sig")
                    }
                }
            }

            override fun onAvailable(network: Network) {
                val caps = runCatching { connectivityManager?.getNetworkCapabilities(network) }.getOrNull()
                dispatchCapabilities(network, caps)
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                dispatchCapabilities(network, networkCapabilities)
            }

            override fun onLost(network: Network) {
                mainHandler.post {
                    autoRetryGate.shouldAutoRetryOnNetworkSignature(
                        isSatisfied = false,
                        signature = "lost:$network",
                        hasActiveError = loadErrorMeta != null,
                        isLoading = isLoading,
                        didCompleteCapture = stateHolder.hasCompleted,
                    )
                }
            }
        }
        val registeredCallback = runCatching {
            connectivityManager?.registerDefaultNetworkCallback(networkCallback) != null
        }.getOrDefault(false)

        onDispose {
            AndroidHeadlessCookieRenewer.endInteractiveSignIn()
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (registeredCallback) {
                runCatching { connectivityManager?.unregisterNetworkCallback(networkCallback) }
            }
            cancelPendingAutoRetry()
            cancelLoadStallWatchdog()
            stateHolder.cancelPendingTimers(mainHandler)
            stateHolder.shutdown()
            webViewRef?.stopLoading()
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    val activeStep = when {
        !transientStatusHint.isNullOrBlank() || stateHolder.hasCompleted -> 3
        hasCommittedPage -> 2
        else -> 1
    }
    val resolvedHostLabel = hostName?.trim()?.takeIf { it.isNotEmpty() }
    val stepCaption = if (lang.isChinese) {
        buildAnnotatedString {
            append("第 $activeStep/3 步 · ")
            append(if (resolvedHostLabel != null) "重新连接 " else "连接 ")
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = colors.inkBody)) {
                append(resolvedHostLabel ?: "电脑主机")
            }
        }
    } else {
        buildAnnotatedString {
            append("Step $activeStep of 3 · ")
            append(if (resolvedHostLabel != null) "Reconnect " else "Connect ")
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = colors.inkBody)) {
                append(resolvedHostLabel ?: "your computer")
            }
        }
    }
    val progressDescription = tr("Step $activeStep of 3", "第 $activeStep 步，共 3 步")

    val dismissSignIn = {
        cancelPendingAutoRetry()
        cancelLoadStallWatchdog()
        stateHolder.cancelPendingTimers(mainHandler)
        onCancel()
    }

    // Board 017: Tall M3 Modal Sheet shell with trailing borderless MoreVert + Close actions
    PocketIonModalSheet(
        title = tr("Sign in with Google", "使用 Google 登录"),
        onDismiss = dismissSignIn,
        isDirty = isPageTouched,
        modifier = modifier,
        sheetModifier = Modifier
            .fillMaxHeight(0.95f)
            .testTag("cloud-relay-signin-screen"),
        showCloseButton = true,
        closeTestTag = "btn-relay-signin-cancel",
        contentPadding = PaddingValues(
            start = spacing.s12,
            end = spacing.s12,
            bottom = spacing.s16,
        ),
        headerTrailingContent = {
            Box {
                PocketIonTopBarIconButton(
                    icon = Icons.Rounded.MoreVert,
                    contentDescription = tr("More options", "更多选项"),
                    onClick = { overflowMenuExpanded = true },
                    iconSize = style.iconSizes.composer,
                    modifier = Modifier.testTag("btn-relay-signin-menu"),
                )

                DropdownMenu(
                    expanded = overflowMenuExpanded,
                    onDismissRequest = { overflowMenuExpanded = false },
                    containerColor = colors.surfaceMenu,
                ) {
                    DropdownMenuItem(
                        text = { Text(tr("Reload Page", "刷新页面"), color = colors.inkReading) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                tint = colors.inkLabel,
                                modifier = Modifier.size(style.iconSizes.row),
                            )
                        },
                        onClick = {
                            overflowMenuExpanded = false
                            triggerReload(resetAutoRetryBudget = true)
                        },
                        modifier = Modifier.testTag("btn-relay-signin-reload"),
                    )
                    DropdownMenuItem(
                        text = { Text(tr("Use Current Session", "使用当前会话"), color = colors.inkReading) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = colors.slotIonBlueText,
                                modifier = Modifier.size(style.iconSizes.row),
                            )
                        },
                        onClick = {
                            overflowMenuExpanded = false
                            stateHolder.updateLatestUrl(currentUrl)
                            val liveHost = runCatching { Uri.parse(currentUrl).host }
                                .getOrNull()
                                ?.takeIf { it.isNotBlank() }
                                ?: targetHost
                            stateHolder.attemptManualCapture(
                                liveHost = liveHost,
                                webView = webViewRef,
                                handler = mainHandler,
                                onNotReady = {
                                    transientStatusHint = lang.t(
                                        "Complete Google Sign-In first.",
                                        "请先完成 Google 登录。",
                                    )
                                },
                            )
                        },
                        modifier = Modifier.testTag("btn-relay-use-session"),
                    )
                    DropdownMenuItem(
                        text = { Text(tr("Reset Cookies", "重置 Cookie"), color = colors.destructiveForeground) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = colors.destructiveForeground,
                                modifier = Modifier.size(style.iconSizes.row),
                            )
                        },
                        onClick = {
                            overflowMenuExpanded = false
                            cancelPendingAutoRetry()
                            cancelLoadStallWatchdog()
                            autoRetryGate.resetAfterManualActionOrSuccess()
                            transientStatusHint = lang.t("Clearing Google cookies...", "正在清除 Google Cookie…")
                            loadErrorMeta = null
                            hasCommittedPage = false
                            isLoading = true
                            CloudRelayCookieBridge.clearGoogleCookies {
                                mainHandler.post {
                                    stateHolder.resetForRetry()
                                    transientStatusHint = lang.t("Cookies cleared. Sign in again.", "Cookie 已清除，请重新登录。")
                                    scheduleLoadStallWatchdog(targetHost)
                                    webViewRef?.loadUrl(normalizedUrl)
                                }
                            }
                        },
                        modifier = Modifier.testTag("btn-relay-signin-clear-cookies"),
                    )
                }
            }
        },
    ) {
        // Board 017: Dynamic 3-step segmented progress bar (1 -> 2 -> 3)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = progressDescription },
            horizontalArrangement = Arrangement.spacedBy(metrics.progressSegmentGap),
        ) {
            for (stepIndex in 1..3) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(metrics.progressSegmentHeight)
                        .clip(RoundedCornerShape(radii.full))
                        .background(
                            if (stepIndex <= activeStep) colors.slotIonBlue else colors.ringTrack,
                        ),
                )
            }
        }

        // Board 017: Dynamic step caption
        Text(
            text = stepCaption,
            style = style.typography.secondary,
            color = colors.inkSecondary,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.s4),
        )

        // Navigation error banner with Retry CTA
        if (!loadErrorText.isNullOrBlank()) {
            PocketIonStatusBanner(
                title = loadErrorText.orEmpty(),
                tone = PocketIonBannerTone.WARNING,
                actionText = tr("Retry", "重试"),
                onActionClick = {
                    triggerReload(resetAutoRetryBudget = true)
                },
            )
        }

        // Board 017: Rounded r16 WebView Card with integrated 36dp verified host bar
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(radii.lg16))
                .background(lightBrowserColors.surfaceCard),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(metrics.toolbarPillHeight)
                    .background(lightBrowserColors.surfaceBubble),
            ) {
                Row(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = spacing.s12),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.s6),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = lightBrowserColors.slotEmerald,
                        modifier = Modifier.size(style.iconSizes.inline - 1.dp),
                    )
                    Text(
                        text = displayHost,
                        style = style.typography.mono12,
                        color = lightBrowserColors.inkBody,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (isLoading) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(spacing.s2),
                        color = colors.slotIonBlue,
                        trackColor = lightBrowserColors.ringTrack,
                    )
                }
            }

            // Embedded Android WebView
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            webViewRef = this
                            keepsItsDrags(onTouch = { isPageTouched = true })
                            val cookieManager = CookieManager.getInstance()
                            cookieManager.setAcceptCookie(true)
                            cookieManager.setAcceptThirdPartyCookies(this, true)

                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                allowFileAccess = false
                                allowContentAccess = false
                                @Suppress("DEPRECATION")
                                allowFileAccessFromFileURLs = false
                                @Suppress("DEPRECATION")
                                allowUniversalAccessFromFileURLs = false
                                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                // Strip `; wv)` token so Google Accounts never blocks embedded login
                                // with `403 disallowed_useragent`.
                                userAgentString = sanitizeGoogleOAuthUserAgent(userAgentString)
                                dev.antigravity.shared.protocol.PlatformRelayUserAgentRegistry.overrideUserAgent =
                                    userAgentString
                            }

                            addJavascriptInterface(
                                object {
                                    @JavascriptInterface
                                    fun postSignal(kind: String?, apiKey: String?, authUser: String?) {
                                        mainHandler.post {
                                            val liveWebUrl = this@apply.url
                                            if (!CloudRelayWebNavigationPolicy.isTrustedRelayBridgeUrl(liveWebUrl)) {
                                                Log.w(
                                                    CLOUD_RELAY_SIGNIN_LOG_TAG,
                                                    "Ignored JS bridge signal from untrusted origin host=${runCatching { Uri.parse(liveWebUrl.orEmpty()).host }.getOrNull() ?: "none"}",
                                                )
                                                return@post
                                            }
                                            val activeUrl = liveWebUrl!!.takeIf { it.isNotBlank() } ?: currentUrl
                                            stateHolder.updateLatestUrl(activeUrl)
                                            stateHolder.onJsSignal(
                                                kind = kind.orEmpty(),
                                                apiKey = apiKey.orEmpty(),
                                                authUser = authUser.orEmpty(),
                                                liveHost = runCatching { Uri.parse(activeUrl).host }
                                                    .getOrNull()
                                                    ?.takeIf { it.isNotBlank() }
                                                    ?: targetHost,
                                                webView = this@apply,
                                                handler = mainHandler,
                                            )
                                        }
                                    }
                                },
                                ANDROID_JS_BRIDGE_NAME,
                            )

                            webChromeClient = WebChromeClient()
                            webViewClient = object : WebViewClient() {
                                private var lastIntentFallbackUrl: String? = null

                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                ): Boolean {
                                    val rawUrl = request?.url?.toString()
                                    val isMainFrame = request?.isForMainFrame ?: true
                                    return when (
                                        val decision = CloudRelayWebNavigationPolicy.decide(
                                            rawUrl = rawUrl,
                                            isMainFrame = isMainFrame,
                                        )
                                    ) {
                                        CloudRelayWebNavigationPolicy.Decision.Allow -> false
                                        CloudRelayWebNavigationPolicy.Decision.Block -> {
                                            Log.i(
                                                CLOUD_RELAY_SIGNIN_LOG_TAG,
                                                "Blocked external-app navigation scheme=${request?.url?.scheme ?: "none"} host=${request?.url?.host ?: "none"} mainFrame=$isMainFrame",
                                            )
                                            true
                                        }
                                        is CloudRelayWebNavigationPolicy.Decision.LoadFallbackUrl -> {
                                            if (lastIntentFallbackUrl != decision.url) {
                                                lastIntentFallbackUrl = decision.url
                                                Log.i(
                                                    CLOUD_RELAY_SIGNIN_LOG_TAG,
                                                    "Redirecting Android intent:// handoff to browser fallback inside WebView",
                                                )
                                                view?.loadUrl(decision.url)
                                            }
                                            true
                                        }
                                    }
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                    super.onPageStarted(view, url, favicon)
                                    cancelPendingAutoRetry()
                                    if (!url.isNullOrBlank()) {
                                        currentUrl = url
                                        stateHolder.updateLatestUrl(url)
                                    }
                                    isLoading = true
                                    loadErrorMeta = null
                                    val liveHost = runCatching { Uri.parse(url.orEmpty()).host }
                                        .getOrNull()
                                        ?.takeIf { it.isNotBlank() }
                                        ?: targetHost
                                    Log.i(CLOUD_RELAY_SIGNIN_LOG_TAG, "WebView onPageStarted host=$liveHost")
                                    scheduleLoadStallWatchdog(liveHost)
                                    if (isRelayHostUrl(url)) {
                                        view?.evaluateJavascript(ANDROID_API_KEY_CAPTURE_JS, null)
                                        stateHolder.scheduleLoadingSafetyCapture(
                                            liveHost = liveHost,
                                            webView = view,
                                            handler = mainHandler,
                                        )
                                    } else {
                                        stateHolder.cancelPendingTimers(mainHandler)
                                    }
                                }

                                override fun onPageCommitVisible(view: WebView?, url: String?) {
                                    super.onPageCommitVisible(view, url)
                                    cancelLoadStallWatchdog()
                                    runCatching { view?.settings?.cacheMode = WebSettings.LOAD_DEFAULT }
                                    if (loadErrorMeta == null) {
                                        hasCommittedPage = true
                                        cancelPendingAutoRetry()
                                    }
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    cancelPendingAutoRetry()
                                    cancelLoadStallWatchdog()
                                    runCatching { view?.settings?.cacheMode = WebSettings.LOAD_DEFAULT }
                                    if (loadErrorMeta == null) {
                                        hasCommittedPage = true
                                        autoRetryGate.resetAfterManualActionOrSuccess()
                                        lastIntentFallbackUrl = null
                                    }
                                    if (!url.isNullOrBlank()) {
                                        currentUrl = url
                                        stateHolder.updateLatestUrl(url)
                                    }
                                    isLoading = false
                                    val liveHost = runCatching { Uri.parse(url.orEmpty()).host }
                                        .getOrNull()
                                        ?.takeIf { it.isNotBlank() }
                                        ?: targetHost
                                    Log.i(CLOUD_RELAY_SIGNIN_LOG_TAG, "WebView onPageFinished host=$liveHost")
                                    if (isRelayHostUrl(url) && loadErrorMeta == null) {
                                        view?.evaluateJavascript(ANDROID_API_KEY_CAPTURE_JS, null)
                                        stateHolder.onRelayPageFinished(
                                            liveHost = liveHost,
                                            webView = view,
                                            handler = mainHandler,
                                        )
                                    }
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: WebResourceError?,
                                ) {
                                    super.onReceivedError(view, request, error)
                                    if (request?.isForMainFrame == true) {
                                        cancelLoadStallWatchdog()
                                        stateHolder.cancelPendingTimers(mainHandler)
                                        isLoading = false
                                        transientStatusHint = null
                                        loadErrorMeta = WebViewLoadErrorMeta(
                                            errorCode = error?.errorCode,
                                            rawDescription = error?.description?.toString(),
                                        )
                                        Log.w(
                                            CLOUD_RELAY_SIGNIN_LOG_TAG,
                                            "WebView onReceivedError code=${error?.errorCode} desc=${error?.description}",
                                        )
                                    }
                                }
                            }

                            scheduleLoadStallWatchdog(targetHost)
                            loadUrl(normalizedUrl)
                        }
                    },
                )
            }
        }

        // Transient status strip only when actively loading/capturing without an active load failure
        if (shouldShowCloudRelayTransientStatus(isLoading, loadErrorText, transientStatusHint)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(radii.md12))
                    .background(colors.surfaceElevated)
                    .padding(horizontal = spacing.s12, vertical = spacing.s8),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s8),
            ) {
                PocketIonBrandRingSpinner(
                    size = metrics.progressRingInlineSize,
                    strokeWidth = metrics.progressRingStrokeWidth,
                )
                Text(
                    text = transientStatusHint.orEmpty(),
                    style = style.typography.secondary,
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * In-window Material 3 overlay dialog for entering or pasting a Desktop Remote Control QR link
 * (`https://antigravity.google.com/r/<uuid>` or `pocketion://pair?...`). Android users can also scan
 * the QR directly with the system camera because `MainActivity` registers `pocketion://` and
 * `https://antigravity.google.com/r/` deep links.
 */
@Composable
fun RemoteControlLinkDialog(
    initialValue: String = "",
    onSubmitLink: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val context = LocalContext.current
    var linkText by rememberSaveable { mutableStateOf(initialValue) }

    PocketIonModalDialog(
        title = tr("Pair via Remote Control Link", "通过 Remote Control 链接配对"),
        onDismiss = onDismiss,
        dialogTestTag = "dialog-remote-control-link",
        icon = Icons.Rounded.QrCodeScanner,
        iconSlot = PocketIonAccentSlot.ION_BLUE,
        actions = {
            PocketIonTextActionButton(
                text = tr("Cancel", "取消"),
                onClick = onDismiss,
                tint = colors.inkSecondary,
            )
            PocketIonPrimaryButton(
                text = tr("Continue", "继续"),
                onClick = { onSubmitLink(linkText.trim()) },
                enabled = linkText.trim().isNotEmpty(),
                size = PocketIonButtonSize.SMALL_40,
                modifier = Modifier.testTag("btn-submit-remote-link"),
            )
        },
        body = {
            val whereTheLinkIs = RemoteControlPairingGuide.pasteLink(LocalAppLanguage.current)
            Text(
                text = whereTheLinkIs,
                style = style.typography.bodyMedium,
                color = colors.inkSecondary,
                modifier = Modifier.semantics {
                    contentDescription = RemoteControlPairingGuide.spoken(whereTheLinkIs)
                },
            )

            OutlinedTextField(
                value = linkText,
                onValueChange = { linkText = it },
                label = { Text(tr("Link", "链接")) },
                placeholder = { Text("https://antigravity.google.com/r/...") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("input-remote-control-link"),
                textStyle = style.typography.mono.copy(color = colors.inkReading),
                shape = RoundedCornerShape(style.radii.md12),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = colors.surfaceInput,
                    unfocusedContainerColor = colors.surfaceInput,
                    focusedBorderColor = colors.slotIonBlue,
                    unfocusedBorderColor = colors.cardBorder,
                    focusedTextColor = colors.inkReading,
                    unfocusedTextColor = colors.inkReading,
                ),
            )

            PocketIonTextActionButton(
                text = tr("Paste from Clipboard", "从剪贴板粘贴"),
                onClick = {
                    val mgr = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                    val pasted = mgr?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                    if (pasted.isNotEmpty()) {
                        linkText = pasted
                    }
                },
                leadingIcon = Icons.Rounded.ContentPaste,
                tint = colors.slotIonBlueText,
                modifier = Modifier.testTag("btn-paste-remote-link"),
            )
        },
    )
}

internal fun formatCloudRelayWebViewError(
    errorCode: Int?,
    rawDescription: String?,
    lang: AppLanguage,
): String {
    val cleanedDesc = rawDescription?.trim().orEmpty()
    val upperDesc = cleanedDesc.uppercase()
    val codeSuffix = errorCode?.toString() ?: cleanedDesc.ifEmpty { "ERR" }

    val isOfflineOrBlocked = upperDesc.contains("INTERNET_DISCONNECTED") ||
        upperDesc.contains("NETWORK_ACCESS_DENIED") ||
        upperDesc.contains("DATA_NOT_ALLOWED")
    if (isOfflineOrBlocked) {
        return lang.t(
            "Network unavailable ($codeSuffix). Check app network permission and your VPN/proxy connection.",
            "当前无法联网（$codeSuffix）。请检查应用的联网权限及 VPN / 代理连接。",
        )
    }

    val isReachabilityOrTimeout = errorCode == WebViewClient.ERROR_HOST_LOOKUP ||
        errorCode == WebViewClient.ERROR_CONNECT ||
        errorCode == WebViewClient.ERROR_TIMEOUT ||
        errorCode == WebViewClient.ERROR_PROXY_AUTHENTICATION ||
        errorCode == WebViewClient.ERROR_IO ||
        upperDesc.contains("ERR_NAME_NOT_RESOLVED") ||
        upperDesc.contains("ERR_CONNECTION_") ||
        upperDesc.contains("ERR_TIMED_OUT") ||
        upperDesc.contains("ERR_ADDRESS_UNREACHABLE") ||
        upperDesc.contains("ERR_PROXY_")
    if (isReachabilityOrTimeout) {
        return lang.t(
            "Cannot reach Google Sign-In ($codeSuffix). Check your VPN/proxy route and tap Retry.",
            "无法连接 Google 登录服务（$codeSuffix）。请检查 VPN / 代理线路是否可达后点击重试。",
        )
    }

    val isTlsError = errorCode == WebViewClient.ERROR_FAILED_SSL_HANDSHAKE ||
        upperDesc.contains("ERR_SSL_") ||
        upperDesc.contains("ERR_CERT_")
    if (isTlsError) {
        return lang.t(
            "Secure connection to Google failed ($codeSuffix). Check VPN/proxy TLS settings or system time.",
            "Google 安全连接验证失败（$codeSuffix）。请检查 VPN / 代理证书设置或系统时间。",
        )
    }

    val detail = cleanedDesc.ifEmpty { lang.t("Network error", "网络错误") }
    return if (errorCode != null) {
        lang.t(
            "Failed to load sign-in page ($errorCode): $detail",
            "登录页面加载失败（$errorCode）：$detail",
        )
    } else {
        lang.t(
            "Failed to load sign-in page: $detail",
            "登录页面加载失败：$detail",
        )
    }
}

internal fun shouldShowCloudRelayTransientStatus(
    isLoading: Boolean,
    loadErrorText: String?,
    statusHintText: String?,
): Boolean {
    if (statusHintText.isNullOrBlank()) return false
    if (!isLoading && !loadErrorText.isNullOrBlank()) return false
    return true
}

/**
 * Bounded, loop-free auto-retry state machine mirroring iOS `CloudRelaySignInUXPolicy.AutoRetryGate`.
 */
internal class CloudRelayAndroidAutoRetryGate {
    var consecutiveAutoRetries: Int = 0
        private set
    private var lastAutoRetryAtMs: Long? = null
    private var hasObservedInitialNetwork: Boolean = false
    private var lastNetworkSignature: String? = null
    private var didPauseWhilePresented: Boolean = false

    fun resetAfterManualActionOrSuccess() {
        consecutiveAutoRetries = 0
        lastAutoRetryAtMs = null
    }

    fun recordOnPause() {
        didPauseWhilePresented = true
    }

    fun shouldAutoRetryOnNetworkSignature(
        isSatisfied: Boolean,
        signature: String,
        hasActiveError: Boolean,
        isLoading: Boolean,
        isStalledProvisionalLoad: Boolean = false,
        didCompleteCapture: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        if (!hasObservedInitialNetwork) {
            hasObservedInitialNetwork = true
            lastNetworkSignature = signature
            return false
        }
        val prev = lastNetworkSignature
        lastNetworkSignature = signature
        if (!isSatisfied || signature == prev) {
            return false
        }
        return tryConsumeSlot(
            hasActiveError = hasActiveError,
            isLoading = isLoading,
            isStalledProvisionalLoad = isStalledProvisionalLoad,
            didCompleteCapture = didCompleteCapture,
            nowMs = nowMs,
        )
    }

    fun shouldAutoRetryOnResume(
        hasActiveError: Boolean,
        isLoading: Boolean,
        isStalledProvisionalLoad: Boolean = false,
        didCompleteCapture: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val wasPaused = didPauseWhilePresented
        didPauseWhilePresented = false
        if (!wasPaused) return false
        return tryConsumeSlot(
            hasActiveError = hasActiveError,
            isLoading = isLoading,
            isStalledProvisionalLoad = isStalledProvisionalLoad,
            didCompleteCapture = didCompleteCapture,
            nowMs = nowMs,
        )
    }

    private fun tryConsumeSlot(
        hasActiveError: Boolean,
        isLoading: Boolean,
        isStalledProvisionalLoad: Boolean,
        didCompleteCapture: Boolean,
        nowMs: Long,
    ): Boolean {
        val canRetryFailed = hasActiveError && !isLoading
        val canRestartStalled = isStalledProvisionalLoad && isLoading
        if ((!canRetryFailed && !canRestartStalled) || didCompleteCapture) return false
        if (consecutiveAutoRetries >= MAX_AUTO_RETRIES_PER_FAILURE) return false
        val last = lastAutoRetryAtMs
        if (last != null && nowMs - last < MIN_AUTO_RETRY_INTERVAL_MS) return false
        consecutiveAutoRetries += 1
        lastAutoRetryAtMs = nowMs
        return true
    }

    companion object {
        const val MAX_AUTO_RETRIES_PER_FAILURE = 3
        const val MIN_AUTO_RETRY_INTERVAL_MS = 1_500L
    }
}

internal fun sanitizeGoogleOAuthUserAgent(rawUserAgent: String?): String {
    val base = rawUserAgent?.trim().orEmpty()
    if (base.isEmpty()) {
        return "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }
    return base
        .replace("; wv)", ")")
        .replace(" wv)", ")")
        .replace(Regex("Version/[0-9.]+\\s*"), "")
}

internal fun normalizeRelayStartUrl(rawUrl: String): String {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return SapisidHashGenerator.DEFAULT_ORIGIN
    val parsed = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return SapisidHashGenerator.DEFAULT_ORIGIN
    val host = parsed.host?.trim().orEmpty()
    if (host.isEmpty()) return trimmed
    val canonicalHost = RemoteHostInstance.canonicalRelayHost(host)
    if (!canonicalHost.equals(host, ignoreCase = true)) {
        return trimmed.replaceFirst(host, canonicalHost, ignoreCase = true)
    }
    return trimmed
}

internal fun isRelayHostUrl(rawUrl: String?): Boolean {
    if (rawUrl.isNullOrBlank()) return false
    val host = runCatching { Uri.parse(rawUrl).host?.lowercase().orEmpty() }.getOrDefault("")
    return host == "antigravity.google.com" ||
        host == "antigravity.google" ||
        host.endsWith(".antigravity.google.com") ||
        host.endsWith(".antigravity.google") ||
        host == "127.0.0.1" ||
        host == "localhost"
}

internal fun parseEvaluateJsStringResult(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true) || trimmed.equals("undefined", ignoreCase = true)) {
        return null
    }
    val unquoted = if (trimmed.length >= 2 && trimmed.first() == '"' && trimmed.last() == '"') {
        trimmed.substring(1, trimmed.length - 1)
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
    } else {
        trimmed
    }.trim()
    return unquoted.takeIf { it.length in 16..128 }
}

private class CloudRelayWebCaptureState(
    private val targetHost: String,
    private val onStatus: (String) -> Unit,
    private val onAuthenticated: (CloudRelayCapturedSession) -> Unit,
) {
    private enum class TimerMode {
        NONE,
        LOADING_CEILING,
        POST_LOAD_GRACE,
        DOM_KEY_VERIFY_GRACE,
        API_KEY_VERIFY_GRACE,
    }

    var appLanguage: AppLanguage = AppLanguage.ENGLISH
    private var didComplete: Boolean = false
    val hasCompleted: Boolean
        get() = didComplete
    private var didObserveApiServiceSuccess: Boolean = false
    private var verifiedApiKey: String? = null
    private var candidateApiKey: String? = null
    private var capturedAuthUser: String? = null
    private var latestUrl: String? = null
    private var pendingTimerMode: TimerMode = TimerMode.NONE
    private var pendingFallbackRunnable: Runnable? = null
    private var pendingInspectTimeoutRunnable: Runnable? = null
    private var pendingKeyInspectRetryRunnable: Runnable? = null
    private var keyInspectRetriesRemaining: Int = 0
    private val cookieIoExecutor = Executors.newSingleThreadExecutor()
    private val isShutdown = AtomicBoolean(false)

    fun shutdown() {
        if (isShutdown.compareAndSet(false, true)) {
            cookieIoExecutor.shutdownNow()
        }
    }

    private fun extractSessionCookieAsync(
        liveHost: String,
        handler: Handler,
        onResult: (String?) -> Unit,
    ) {
        if (isShutdown.get() || didComplete) return
        runCatching {
            cookieIoExecutor.execute {
                if (isShutdown.get()) return@execute
                val cookieHeader = CloudRelayCookieBridge.extractSessionCookieHeaderForHost(liveHost)
                    ?: CloudRelayCookieBridge.extractSessionCookieHeaderForHost(targetHost)
                if (!isShutdown.get()) {
                    handler.post {
                        if (!isShutdown.get() && !didComplete) {
                            onResult(cookieHeader)
                        }
                    }
                }
            }
        }
    }

    fun updateLatestUrl(url: String?) {
        val clean = url?.trim()?.takeIf { it.isNotEmpty() } ?: return
        latestUrl = clean
    }

    fun resetForRetry() {
        didComplete = false
        didObserveApiServiceSuccess = false
        verifiedApiKey = null
        candidateApiKey = null
        capturedAuthUser = null
        latestUrl = null
        pendingTimerMode = TimerMode.NONE
        keyInspectRetriesRemaining = 0
    }

    fun cancelPendingTimers(handler: Handler) {
        pendingFallbackRunnable?.let { handler.removeCallbacks(it) }
        pendingFallbackRunnable = null
        pendingInspectTimeoutRunnable?.let { handler.removeCallbacks(it) }
        pendingInspectTimeoutRunnable = null
        pendingKeyInspectRetryRunnable?.let { handler.removeCallbacks(it) }
        pendingKeyInspectRetryRunnable = null
        keyInspectRetriesRemaining = 0
        pendingTimerMode = TimerMode.NONE
    }

    private fun scheduleBoundedKeyInspectRetriesIfNeeded(
        webView: WebView?,
        handler: Handler,
    ) {
        if (didComplete || didObserveApiServiceSuccess || verifiedApiKey != null || webView == null) return
        if (pendingKeyInspectRetryRunnable != null) return
        keyInspectRetriesRemaining = MAX_KEY_INSPECT_RETRIES
        val retryRunnable = object : Runnable {
            override fun run() {
                if (didComplete || didObserveApiServiceSuccess || verifiedApiKey != null || keyInspectRetriesRemaining <= 0) {
                    pendingKeyInspectRetryRunnable = null
                    return
                }
                keyInspectRetriesRemaining -= 1
                runCatching {
                    webView.evaluateJavascript(ANDROID_API_KEY_INSPECT_JS) { rawResult ->
                        handler.post {
                            if (didComplete || didObserveApiServiceSuccess || verifiedApiKey != null) return@post
                            val inspectedKey = parseEvaluateJsStringResult(rawResult)
                            if (inspectedKey != null && candidateApiKey == null) {
                                candidateApiKey = inspectedKey
                            }
                        }
                    }
                }
                if (keyInspectRetriesRemaining > 0 && !didComplete && !didObserveApiServiceSuccess && verifiedApiKey == null) {
                    handler.postDelayed(this, KEY_INSPECT_RETRY_INTERVAL_MS)
                } else {
                    pendingKeyInspectRetryRunnable = null
                }
            }
        }
        pendingKeyInspectRetryRunnable = retryRunnable
        handler.postDelayed(retryRunnable, KEY_INSPECT_RETRY_INTERVAL_MS)
    }

    fun onJsSignal(
        kind: String,
        apiKey: String,
        authUser: String,
        liveHost: String,
        webView: WebView?,
        handler: Handler,
    ) {
        if (didComplete) return
        val rawCleanKey = apiKey.trim().takeIf { it.length in 16..128 }
        val isLoopback = SapisidHashGenerator.isLoopbackOrigin(latestUrl ?: "https://$targetHost")
        val cleanKey = rawCleanKey?.takeIf { isLoopback || SapisidHashGenerator.isPlausibleGoogleApiKey(it) }
        val cleanUser = authUser.trim().takeIf { it.isNotEmpty() }
        if (cleanUser != null) {
            capturedAuthUser = cleanUser
        }
        Log.i(
            CLOUD_RELAY_SIGNIN_LOG_TAG,
            "JS signal kind=$kind hasKey=${cleanKey != null} authUser=${cleanUser ?: "auto"}",
        )
        when (kind) {
            "apiServiceVerified" -> {
                didObserveApiServiceSuccess = true
                if (cleanKey != null) {
                    verifiedApiKey = cleanKey
                    candidateApiKey = cleanKey
                }
                cancelPendingTimers(handler)
                onStatus(
                    appLanguage.t(
                        "Google session verified — pairing host...",
                        "Google 登录态已验证 — 正在配对主机…",
                    ),
                )
                val flushRunnable = Runnable {
                    tryAutoCaptureIfSignedIn(
                        liveHost = liveHost,
                        webView = webView,
                        handler = handler,
                        allowImmediateWithoutKey = true,
                        reason = "apiServiceVerified",
                    )
                }
                pendingFallbackRunnable = flushRunnable
                handler.postDelayed(flushRunnable, COOKIE_FLUSH_DELAY_MS)
            }

            "apiServiceKey" -> {
                if (cleanKey != null) {
                    verifiedApiKey = cleanKey
                    candidateApiKey = cleanKey
                }
                if (didObserveApiServiceSuccess) {
                    tryAutoCaptureIfSignedIn(
                        liveHost = liveHost,
                        webView = webView,
                        handler = handler,
                        allowImmediateWithoutKey = true,
                        reason = "apiServiceKeyAfterVerified",
                    )
                } else {
                    onStatus(
                        appLanguage.t(
                            "Google session detected — verifying Cloud Relay key...",
                            "已检测到 Google 登录态 — 正在验证配对密钥…",
                        ),
                    )
                    scheduleCaptureTimer(
                        mode = TimerMode.API_KEY_VERIFY_GRACE,
                        delayMs = API_KEY_VERIFY_GRACE_DELAY_MS,
                        liveHost = liveHost,
                        webView = webView,
                        handler = handler,
                        reason = "apiKeyVerifyGrace",
                    )
                }
            }

            else -> {
                if (cleanKey != null && verifiedApiKey == null) {
                    candidateApiKey = cleanKey
                }
            }
        }
    }

    /**
     * Phase 1 timer: while the relay page is still loading over a slow VPN, allow up to 8s
     * before falling back so we never dismiss the WebView prematurely before Google sets cookies
     * or finishes the initial `ApiService` request.
     */
    fun scheduleLoadingSafetyCapture(
        liveHost: String,
        webView: WebView?,
        handler: Handler,
    ) {
        if (didComplete || pendingTimerMode != TimerMode.NONE) return
        scheduleCaptureTimer(
            mode = TimerMode.LOADING_CEILING,
            delayMs = LOADING_SAFETY_CAPTURE_DELAY_MS,
            liveHost = liveHost,
            webView = webView,
            handler = handler,
            reason = "loadingCeiling",
        )
    }

    /**
     * Phase 2 timer: once the relay page finishes loading, complete immediately if `ApiService`
     * already succeeded, wait a short 800ms grace if we already saw the key header, eagerly inspect
     * DOM `WIZ_global_data` (1.2s grace once key is found), or give the SPA 2.5s to fire its
     * initial `ListInstances` call before falling back.
     */
    fun onRelayPageFinished(
        liveHost: String,
        webView: WebView?,
        handler: Handler,
    ) {
        if (didComplete) return
        if (didObserveApiServiceSuccess) {
            tryAutoCaptureIfSignedIn(
                liveHost = liveHost,
                webView = webView,
                handler = handler,
                allowImmediateWithoutKey = true,
                reason = "pageFinishedVerified",
            )
            return
        }
        extractSessionCookieAsync(liveHost = liveHost, handler = handler) { cookieHeader ->
            if (didComplete) return@extractSessionCookieAsync
            if (didObserveApiServiceSuccess) {
                tryAutoCaptureIfSignedIn(
                    liveHost = liveHost,
                    webView = webView,
                    handler = handler,
                    allowImmediateWithoutKey = true,
                    reason = "pageFinishedVerified",
                )
                return@extractSessionCookieAsync
            }
            val hasCookies = !cookieHeader.isNullOrBlank()
            if (hasCookies) {
                onStatus(
                    appLanguage.t(
                        "Google session detected — capturing Cloud Relay API key...",
                        "已检测到 Google 登录态 — 正在获取配对密钥…",
                    ),
                )
            }
            if (verifiedApiKey != null) {
                scheduleCaptureTimer(
                    mode = TimerMode.API_KEY_VERIFY_GRACE,
                    delayMs = API_KEY_VERIFY_GRACE_DELAY_MS,
                    liveHost = liveHost,
                    webView = webView,
                    handler = handler,
                    reason = "pageFinishedKeyGrace",
                )
                return@extractSessionCookieAsync
            }
            if (hasCookies && candidateApiKey != null) {
                if (pendingTimerMode != TimerMode.DOM_KEY_VERIFY_GRACE && pendingTimerMode != TimerMode.API_KEY_VERIFY_GRACE) {
                    scheduleCaptureTimer(
                        mode = TimerMode.DOM_KEY_VERIFY_GRACE,
                        delayMs = DOM_KEY_VERIFY_GRACE_DELAY_MS,
                        liveHost = liveHost,
                        webView = webView,
                        handler = handler,
                        reason = "domKeyVerifyGrace",
                    )
                }
                scheduleBoundedKeyInspectRetriesIfNeeded(webView = webView, handler = handler)
                return@extractSessionCookieAsync
            }
            if (hasCookies && webView != null) {
                runCatching {
                    webView.evaluateJavascript(ANDROID_API_KEY_INSPECT_JS) { rawResult ->
                        handler.post {
                            if (didComplete || didObserveApiServiceSuccess || verifiedApiKey != null) return@post
                            val inspectedKey = parseEvaluateJsStringResult(rawResult)
                            if (inspectedKey != null) {
                                candidateApiKey = inspectedKey
                                if (pendingTimerMode != TimerMode.DOM_KEY_VERIFY_GRACE && pendingTimerMode != TimerMode.API_KEY_VERIFY_GRACE) {
                                    scheduleCaptureTimer(
                                        mode = TimerMode.DOM_KEY_VERIFY_GRACE,
                                        delayMs = DOM_KEY_VERIFY_GRACE_DELAY_MS,
                                        liveHost = liveHost,
                                        webView = webView,
                                        handler = handler,
                                        reason = "domKeyVerifyGrace",
                                    )
                                }
                                scheduleBoundedKeyInspectRetriesIfNeeded(webView = webView, handler = handler)
                            }
                        }
                    }
                }
            }
            if (pendingTimerMode != TimerMode.POST_LOAD_GRACE && pendingTimerMode != TimerMode.DOM_KEY_VERIFY_GRACE) {
                scheduleCaptureTimer(
                    mode = TimerMode.POST_LOAD_GRACE,
                    delayMs = POST_LOAD_FALLBACK_CAPTURE_DELAY_MS,
                    liveHost = liveHost,
                    webView = webView,
                    handler = handler,
                    reason = "postLoadGrace",
                )
                scheduleBoundedKeyInspectRetriesIfNeeded(webView = webView, handler = handler)
            }
        }
    }

    private fun scheduleCaptureTimer(
        mode: TimerMode,
        delayMs: Long,
        liveHost: String,
        webView: WebView?,
        handler: Handler,
        reason: String,
    ) {
        if (didComplete) return
        pendingFallbackRunnable?.let { handler.removeCallbacks(it) }
        pendingTimerMode = mode
        val runnable = Runnable {
            pendingTimerMode = TimerMode.NONE
            tryAutoCaptureIfSignedIn(
                liveHost = liveHost,
                webView = webView,
                handler = handler,
                allowImmediateWithoutKey = true,
                reason = reason,
            )
        }
        pendingFallbackRunnable = runnable
        handler.postDelayed(runnable, delayMs)
    }

    fun tryAutoCaptureIfSignedIn(
        liveHost: String,
        webView: WebView?,
        handler: Handler,
        allowImmediateWithoutKey: Boolean,
        reason: String = "auto",
    ) {
        if (didComplete) return
        extractSessionCookieAsync(liveHost = liveHost, handler = handler) { cookieHeader ->
            if (didComplete || cookieHeader.isNullOrBlank()) return@extractSessionCookieAsync

            val verified = verifiedApiKey
            if (verified != null && (didObserveApiServiceSuccess || allowImmediateWithoutKey)) {
                completeCapture(cookieHeader, verified, "verified", reason, handler)
            } else if (allowImmediateWithoutKey) {
                completeCaptureWithDomInspection(cookieHeader, webView, reason, handler)
            } else {
                onStatus(
                    appLanguage.t(
                        "Google session detected — capturing Cloud Relay API key...",
                        "已检测到 Google 登录态 — 正在获取配对密钥…",
                    ),
                )
                scheduleCaptureTimer(
                    mode = TimerMode.POST_LOAD_GRACE,
                    delayMs = POST_LOAD_FALLBACK_CAPTURE_DELAY_MS,
                    liveHost = liveHost,
                    webView = webView,
                    handler = handler,
                    reason = "fallbackAfterCookie",
                )
            }
        }
    }

    fun attemptManualCapture(
        liveHost: String,
        webView: WebView?,
        handler: Handler,
        onNotReady: () -> Unit = {},
    ) {
        if (didComplete) return
        extractSessionCookieAsync(liveHost = liveHost, handler = handler) { cookieHeader ->
            if (didComplete) return@extractSessionCookieAsync
            if (cookieHeader.isNullOrBlank()) {
                onNotReady()
                return@extractSessionCookieAsync
            }
            val verified = verifiedApiKey
            if (verified != null) {
                completeCapture(cookieHeader, verified, "verified", "manual", handler)
            } else {
                completeCaptureWithDomInspection(cookieHeader, webView, "manual", handler)
            }
        }
    }

    private fun completeCaptureWithDomInspection(
        cookieHeader: String,
        webView: WebView?,
        reason: String,
        handler: Handler,
    ) {
        if (didComplete) return
        if (webView == null) {
            val fallbackKey = verifiedApiKey ?: candidateApiKey
            val keySource = when {
                verifiedApiKey != null -> "verified"
                candidateApiKey != null -> "candidate"
                else -> "none"
            }
            completeCapture(cookieHeader, fallbackKey, keySource, reason, handler)
            return
        }
        pendingInspectTimeoutRunnable?.let { handler.removeCallbacks(it) }
        val timeoutRunnable = Runnable {
            val fallbackKey = verifiedApiKey ?: candidateApiKey
            val keySource = when {
                verifiedApiKey != null -> "verified"
                candidateApiKey != null -> "candidate"
                else -> "none"
            }
            completeCapture(cookieHeader, fallbackKey, keySource, "$reason+inspectTimeout", handler)
        }
        pendingInspectTimeoutRunnable = timeoutRunnable
        handler.postDelayed(timeoutRunnable, DOM_INSPECT_TIMEOUT_MS)
        runCatching {
            webView.evaluateJavascript(ANDROID_API_KEY_INSPECT_JS) { rawResult ->
                handler.post {
                    val inspectedKey = parseEvaluateJsStringResult(rawResult)
                    if (inspectedKey != null && verifiedApiKey == null) {
                        candidateApiKey = inspectedKey
                    }
                    val resolvedKey = verifiedApiKey ?: inspectedKey ?: candidateApiKey
                    val keySource = when {
                        verifiedApiKey != null -> "verified"
                        inspectedKey != null -> "dom"
                        candidateApiKey != null -> "candidate"
                        else -> "none"
                    }
                    completeCapture(
                        cookieHeader = cookieHeader,
                        apiKey = resolvedKey,
                        keySource = keySource,
                        reason = reason,
                        handler = handler,
                    )
                }
            }
        }.onFailure {
            val fallbackKey = verifiedApiKey ?: candidateApiKey
            val keySource = when {
                verifiedApiKey != null -> "verified"
                candidateApiKey != null -> "candidate"
                else -> "none"
            }
            completeCapture(cookieHeader, fallbackKey, keySource, "$reason+inspectErr", handler)
        }
    }

    private fun completeCapture(
        cookieHeader: String,
        apiKey: String?,
        keySource: String,
        reason: String,
        handler: Handler,
    ) {
        if (didComplete) return
        didComplete = true
        cancelPendingTimers(handler)
        val ckSummary = SapisidHashGenerator.summarizeCookieNames(cookieHeader)
        val isLoopback = SapisidHashGenerator.isLoopbackOrigin(latestUrl ?: "https://$targetHost")
        // Avoid passing an unverified generic WIZ_global_data key on production antigravity.google.com
        // (OGS/OneBar keys fail with 403 API_KEY_SERVICE_BLOCKED); allow KMP to reuse cached same-origin
        // key or run fast linear ConfigService.API_KEY discovery cleanly instead.
        val emittedApiKey = if (keySource == "verified" || isLoopback) apiKey else null
        val effectiveKeySource = if (emittedApiKey != null) keySource else if (apiKey != null) "skipped-unverified-$keySource" else "none"
        val keyDesc = emittedApiKey?.let { "$effectiveKeySource(len=${it.length})" } ?: effectiveKeySource
        Log.i(
            CLOUD_RELAY_SIGNIN_LOG_TAG,
            "Capture complete reason=$reason authUser=${capturedAuthUser ?: "auto"} key=$keyDesc ck=$ckSummary",
        )
        onStatus(
            appLanguage.t(
                "Google session verified — pairing host...",
                "Google 登录态已验证 — 正在配对主机…",
            ),
        )
        onAuthenticated(
            CloudRelayCapturedSession(
                cookieHeader = cookieHeader,
                relayApiKey = emittedApiKey,
                authUser = capturedAuthUser,
                finalUrl = latestUrl,
            ),
        )
    }

    companion object {
        internal const val LOADING_SAFETY_CAPTURE_DELAY_MS = 12_000L
        internal const val POST_LOAD_FALLBACK_CAPTURE_DELAY_MS = 5_500L
        internal const val DOM_KEY_VERIFY_GRACE_DELAY_MS = 3_800L
        internal const val API_KEY_VERIFY_GRACE_DELAY_MS = 2_000L
        internal const val KEY_INSPECT_RETRY_INTERVAL_MS = 900L
        internal const val MAX_KEY_INSPECT_RETRIES = 3
        private const val COOKIE_FLUSH_DELAY_MS = 50L
        private const val DOM_INSPECT_TIMEOUT_MS = 600L
    }
}

private const val AUTO_RETRY_SETTLE_DELAY_MS = 350L
internal const val NAVIGATION_STALL_TIMEOUT_MS = 15_000L
private const val CLOUD_RELAY_SIGNIN_LOG_TAG = "CloudRelaySignIn"
private const val ANDROID_JS_BRIDGE_NAME = "__agAndroidBridge"

internal const val ANDROID_API_KEY_INSPECT_JS = """
(function() {
  try {
    if (typeof window.__agApiServiceKey === 'string' && window.__agApiServiceKey.length >= 16) {
      return window.__agApiServiceKey;
    }
    var meta = document.querySelector('meta[name="antigravity-relay-api-key"]');
    if (meta && meta.getAttribute('content')) {
      return meta.getAttribute('content');
    }
    var configServicePattern = new RegExp("ConfigService\\.API_KEY\\s*=\\s*[\"'](AI" + "za[0-9A-Za-z_-]{35})[\"']", "i");
    var inlinePattern = new RegExp("(?:x-goog-api-key|WIu0Nc|QrtxK|P10xbc|apiKey)[\"']?\\s*[:=]\\s*[\"'](AI" + "za[0-9A-Za-z_-]{35})[\"']", "i");
    var scripts = document.scripts || [];
    var inlineFallback = '';
    for (var s = 0; s < scripts.length && s < 24; s++) {
      var text = scripts[s] && scripts[s].textContent ? scripts[s].textContent : '';
      if (text.length > 0 && text.length < 250000) {
        var cm = text.match(configServicePattern);
        if (cm && cm[1]) {
          return cm[1];
        }
        if (!inlineFallback) {
          var m = text.match(inlinePattern);
          if (m && m[1]) {
            var idx = m.index || 0;
            var ctx = text.slice(Math.max(0, idx - 48), Math.min(text.length, idx + m[0].length + 140)).toLowerCase();
            if (ctx.indexOf('feedback_oneplatform_api_key') === -1
              && ctx.indexOf('authdomain') === -1
              && ctx.indexOf('messagingsenderid') === -1) {
              inlineFallback = m[1];
            }
          }
        }
      }
    }
    if (typeof window.__agCapturedRelayApiKey === 'string' && window.__agCapturedRelayApiKey.length >= 16) {
      return window.__agCapturedRelayApiKey;
    }
    var keyPattern = new RegExp("^AI" + "za[0-9A-Za-z_-]{35}${'$'}");
    var wiz = window.WIZ_global_data;
    if (wiz && typeof wiz === 'object') {
      var priorityKeys = ['WIu0Nc', 'QrtxK', 'P10xbc', 'apiKey', 'api_key', 'webApiKey'];
      for (var i = 0; i < priorityKeys.length; i++) {
        var val = wiz[priorityKeys[i]];
        if (typeof val === 'string' && keyPattern.test(val.trim())) {
          return val.trim();
        }
      }
      var allKeys = Object.keys(wiz);
      for (var j = 0; j < allKeys.length; j++) {
        var wizKeyName = String(allKeys[j] || '').toLowerCase();
        if (wizKeyName.indexOf('feedback') !== -1
          || wizKeyName.indexOf('firebase') !== -1
          || wizKeyName.indexOf('analytics') !== -1
          || wizKeyName.indexOf('messaging') !== -1
          || wizKeyName.indexOf('recaptcha') !== -1
          || wizKeyName.indexOf('maps') !== -1) {
          continue;
        }
        var candidate = wiz[allKeys[j]];
        if (typeof candidate === 'string' && keyPattern.test(candidate.trim())) {
          return candidate.trim();
        }
      }
    }
    if (inlineFallback) {
      return inlineFallback;
    }
  } catch (_) {}
  return '';
})();
"""

internal const val ANDROID_API_KEY_CAPTURE_JS = """
(function() {
  var initialHost = (window.location && window.location.hostname ? window.location.hostname : '').toLowerCase();
  var onRelayOrigin = initialHost === 'antigravity.google.com'
    || initialHost === 'antigravity.google'
    || initialHost.endsWith('.antigravity.google.com')
    || initialHost.endsWith('.antigravity.google')
    || initialHost === '127.0.0.1'
    || initialHost === 'localhost';
  if (!onRelayOrigin) { return; }
  if (window.__agRelayApiKeyHookInstalled) { return; }
  window.__agRelayApiKeyHookInstalled = true;
  function isRelayHost() {
    var host = (window.location && window.location.hostname ? window.location.hostname : '').toLowerCase();
    return host === 'antigravity.google.com'
      || host === 'antigravity.google'
      || host.endsWith('.antigravity.google.com')
      || host.endsWith('.antigravity.google')
      || host === '127.0.0.1'
      || host === 'localhost';
  }
  function extractQueryKey(rawUrl) {
    if (!rawUrl || typeof rawUrl !== 'string') { return ''; }
    var m = rawUrl.match(/[?&]key=([A-Za-z0-9_.-]{16,128})/i);
    return m && m[1] ? m[1] : '';
  }
  function isAllowedRelayFallbackUrl(rawUrl) {
    if (!rawUrl || typeof rawUrl !== 'string') { return false; }
    var lower = rawUrl.toLowerCase();
    if (lower.indexOf('firebase') !== -1
      || lower.indexOf('fcmregistrations') !== -1
      || lower.indexOf('feedback-pa') !== -1
      || lower.indexOf('play.google.com') !== -1
      || lower.indexOf('ogs.google.com') !== -1
      || lower.indexOf('ogads-pa') !== -1
      || lower.indexOf('waa-pa') !== -1
      || lower.indexOf('people-pa') !== -1
      || lower.indexOf('notifications-pa') !== -1
      || lower.indexOf('addons-pa') !== -1
      || lower.indexOf('appsgrowthpromo-pa') !== -1
      || lower.indexOf('accounts.google.com') !== -1
      || lower.indexOf('apis.google.com') !== -1
      || lower.indexOf('csp.withgoogle.com') !== -1) {
      return false;
    }
    try {
      var parsed = new URL(rawUrl, window.location.href);
      var host = (parsed.hostname || '').toLowerCase();
      return host === 'antigravity.google.com'
        || host === 'antigravity.google'
        || host.endsWith('.antigravity.google.com')
        || host.endsWith('.antigravity.google')
        || host === 'aicode.clients6.google.com'
        || host === 'aicode.googleapis.com'
        || host === 'staging-aicode-googleapis.sandbox.google.com'
        || host === 'autopush-aicode-googleapis.sandbox.google.com'
        || host === '127.0.0.1'
        || host === 'localhost';
    } catch (_) {
      return rawUrl.charAt(0) === '/';
    }
  }
  function isApiServiceUrl(rawUrl) {
    if (!isAllowedRelayFallbackUrl(rawUrl)) { return false; }
    var lower = rawUrl.toLowerCase();
    if (lower.indexOf('devtools_jetski_boq_api_proto') !== -1
      || lower.indexOf('apiservice/listinstances') !== -1
      || lower.indexOf('apiservice/proxycommand') !== -1
      || lower.indexOf('jetskiremoteagentproxyservice') !== -1) {
      return true;
    }
    if (lower.indexOf('/${'$'}rpc/') !== -1 || lower.indexOf('/%24rpc/') !== -1) {
      return lower.indexOf('feedback') === -1
        && lower.indexOf('onebar') === -1
        && lower.indexOf('people') === -1
        && lower.indexOf('notifications') === -1
        && lower.indexOf('clearcut') === -1
        && lower.indexOf('logservice') === -1;
    }
    return false;
  }
  function postSignal(kind, apiKey, authUser) {
    if (!isRelayHost()) { return; }
    var cleanKey = (typeof apiKey === 'string') ? apiKey.trim() : '';
    var cleanUser = (typeof authUser === 'string') ? authUser.trim() : '';
    if (kind === 'apiServiceKey' || kind === 'apiServiceVerified') {
      if (cleanKey.length >= 16 && cleanKey.length <= 128) {
        window.__agApiServiceKey = cleanKey;
      }
      if (cleanUser.length > 0) {
        window.__agApiServiceAuthUser = cleanUser;
      }
    } else if (cleanKey.length >= 16 && cleanKey.length <= 128) {
      window.__agCapturedRelayApiKey = cleanKey;
    }
    try {
      if (window.__agAndroidBridge && typeof window.__agAndroidBridge.postSignal === 'function') {
        window.__agAndroidBridge.postSignal(kind, cleanKey, cleanUser);
      }
    } catch (_) {}
  }
  function extractHeader(headers, targetLower) {
    if (!headers) { return ''; }
    try {
      if (typeof headers.get === 'function') {
        var direct = headers.get(targetLower);
        if (direct) { return String(direct); }
      }
      if (Array.isArray(headers)) {
        for (var i = 0; i < headers.length; i++) {
          var pair = headers[i];
          if (Array.isArray(pair) && pair.length >= 2 && String(pair[0]).toLowerCase() === targetLower) {
            return String(pair[1]);
          }
        }
      } else if (typeof headers === 'object') {
        var keys = Object.keys(headers);
        for (var j = 0; j < keys.length; j++) {
          if (keys[j].toLowerCase() === targetLower) {
            return String(headers[keys[j]]);
          }
        }
      }
    } catch (_) {}
    return '';
  }
  if (typeof window.XMLHttpRequest === 'function') {
    var origOpen = XMLHttpRequest.prototype.open;
    var origSetHeader = XMLHttpRequest.prototype.setRequestHeader;
    var origSend = XMLHttpRequest.prototype.send;
    XMLHttpRequest.prototype.open = function(method, url) {
      this.__agReqUrl = (typeof url === 'string') ? url : '';
      this.__agReqHeaders = {};
      return origOpen.apply(this, arguments);
    };
    XMLHttpRequest.prototype.setRequestHeader = function(name, value) {
      try {
        if (typeof name === 'string' && typeof value === 'string') {
          var lower = name.toLowerCase();
          if (this.__agReqHeaders) { this.__agReqHeaders[lower] = value; }
          var reqUrl = this.__agReqUrl || '';
          if (lower === 'x-goog-api-key' && isApiServiceUrl(reqUrl)) {
            postSignal('apiServiceKey', value, this.__agReqHeaders['x-goog-authuser'] || '');
          } else if (lower === 'x-goog-api-key' && isAllowedRelayFallbackUrl(reqUrl)) {
            postSignal('candidateKey', value, this.__agReqHeaders['x-goog-authuser'] || '');
          }
        }
      } catch (_) {}
      return origSetHeader.apply(this, arguments);
    };
    XMLHttpRequest.prototype.send = function() {
      var xhr = this;
      try {
        var reqUrl = xhr.__agReqUrl || '';
        if (isApiServiceUrl(reqUrl)) {
          var hdrs = xhr.__agReqHeaders || {};
          var xhrKey = hdrs['x-goog-api-key'] || extractQueryKey(reqUrl);
          if (xhrKey) {
            postSignal('apiServiceKey', xhrKey, hdrs['x-goog-authuser'] || '');
          }
          xhr.addEventListener('load', function() {
            if (xhr.status >= 200 && xhr.status < 300) {
              var h = xhr.__agReqHeaders || {};
              var verifiedKey = h['x-goog-api-key'] || extractQueryKey(reqUrl) || window.__agApiServiceKey || '';
              postSignal('apiServiceVerified', verifiedKey, h['x-goog-authuser'] || window.__agApiServiceAuthUser || '');
            }
          });
        }
      } catch (_) {}
      return origSend.apply(this, arguments);
    };
  }
  if (typeof window.fetch === 'function') {
    var origFetch = window.fetch;
    window.fetch = function(input, init) {
      var reqUrl = '';
      var apiKey = '';
      var authUser = '';
      try {
        reqUrl = (typeof input === 'string') ? input : (input && input.url ? input.url : '');
        if (init && init.headers) {
          apiKey = extractHeader(init.headers, 'x-goog-api-key');
          authUser = extractHeader(init.headers, 'x-goog-authuser');
        }
        if (!apiKey && input && input.headers) {
          apiKey = extractHeader(input.headers, 'x-goog-api-key');
        }
        if (!authUser && input && input.headers) {
          authUser = extractHeader(input.headers, 'x-goog-authuser');
        }
        if (!apiKey) {
          apiKey = extractQueryKey(reqUrl);
        }
        if (apiKey && isApiServiceUrl(reqUrl)) {
          postSignal('apiServiceKey', apiKey, authUser);
        } else if (apiKey && isAllowedRelayFallbackUrl(reqUrl)) {
          postSignal('candidateKey', apiKey, authUser);
        }
      } catch (_) {}
      var promise = origFetch.apply(this, arguments);
      if (isApiServiceUrl(reqUrl) && promise && typeof promise.then === 'function') {
        promise.then(function(resp) {
          if (resp && resp.ok) {
            postSignal('apiServiceVerified', apiKey || window.__agApiServiceKey || '', authUser || window.__agApiServiceAuthUser || '');
          }
        }).catch(function() {});
      }
      return promise;
    };
  }
})();
"""
