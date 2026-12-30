package dev.antigravity.android.ui.design

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Html
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import dev.antigravity.android.core.ui.components.ArtifactPreviewFileProvider
import dev.antigravity.android.core.ui.components.DesignCanvasOpenRequest
import dev.antigravity.android.core.ui.components.LocalEmbedResourceResolver
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonFullScreenCanvasHost
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.model.DesignBoardSummary
import dev.antigravity.shared.model.DesignCameraState
import dev.antigravity.shared.model.DesignExportFormat
import dev.antigravity.shared.model.UeWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full-screen Material 3 Expressive AGY Design Viewer modal for Android.
 *
 * 1:1 feature parity with iOS `DesignCanvasModalView`:
 * - Floating tonal `[×]` dismiss button (48×48dp) + `[Comment | Share | More]` capsule pill
 * - Ephemeral Android `WebView` with `@JavascriptInterface` (`AgyDesignAndroid`) wired to KMP
 *   `DesignCanvasBridge.handleJsonRpc` + `window.__AGY_NATIVE_BRIDGE_RESOLVE__`
 * - Explicit `onRenderProcessGone` and `onReceivedError` recovery surface (`Couldn't load` +
 *   `Retry` restoring camera + optional `Open in browser`)
 * - Comment composer sheet (records `design_app_prompt_agent` + forwards quote to conversation composer)
 * - Export format picker sheet wired to Android native `Intent.ACTION_SEND` Share Sheet via
 *   `ArtifactPreviewFileProvider`.
 */
@Composable
fun DesignCanvasModalScreen(
    request: DesignCanvasOpenRequest,
    onDismiss: () -> Unit,
    onSendFeedbackToChat: ((String) -> Unit)? = null,
    hostScopeKey: String = "default",
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val language = LocalAppLanguage.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val embedResolver = LocalEmbedResourceResolver.current
    val coroutineScope = rememberCoroutineScope()

    val session = remember(request.detection.entryPath, hostScopeKey) {
        AndroidDesignCanvasSession(
            detection = request.detection,
            resolver = embedResolver,
            initialResolved = request.initialResolved,
            scopeKey = hostScopeKey,
        )
    }
    var uiState by remember(session) { mutableStateOf(session.uiState) }
    var activeSheet by remember(session) { mutableStateOf<DesignCanvasActiveSheet?>(null) }
    var showsOverflowMenu by remember(session) { mutableStateOf(false) }
    var isExporting by remember(session) { mutableStateOf(false) }
    var statusNotice by remember(session) { mutableStateOf<String?>(null) }
    var bundledCanvasHtml by remember { mutableStateOf(CachedBundledCanvasAsset.cached) }

    LaunchedEffect(statusNotice) {
        if (statusNotice != null) {
            delay(2400L)
            statusNotice = null
        }
    }

    LaunchedEffect(session, colors.isDark) {
        val loadedAsset = bundledCanvasHtml ?: withContext(Dispatchers.IO) {
            loadBundledAndroidCanvasAsset(context.applicationContext)
        }.also { asset ->
            if (asset != null) bundledCanvasHtml = asset
        }
        uiState = session.load(isDark = colors.isDark, bundledCanvasHtml = loadedAsset)
    }

    DisposableEffect(session) {
        onDispose {
            session.trimMemory()
        }
    }

    fun triggerRetry() {
        session.prepareRetry()
        uiState = session.uiState
        coroutineScope.launch {
            uiState = session.load(
                isDark = colors.isDark,
                bundledCanvasHtml = bundledCanvasHtml,
                forceReload = true,
            )
        }
    }

    fun openExternalUrl(url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun shareFormat(format: DesignExportFormat) {
        if (isExporting) return
        isExporting = true
        activeSheet = null
        coroutineScope.launch {
            try {
                val exported = session.exportArtifact(format)
                val bytes = DesignCanvasHtmlBridgeHelper.resolveExportBytes(exported)
                    ?: uiState.canvasHtml?.encodeToByteArray()
                if (bytes == null || bytes.isEmpty()) {
                    statusNotice = language.t("Nothing to export yet.", "暂时没有可导出的内容。")
                    return@launch
                }
                val safeName = DesignCanvasHtmlBridgeHelper.sanitizeFileName(
                    raw = exported.filename,
                    fallback = "design-export.html",
                )
                val file = withContext(Dispatchers.IO) {
                    ArtifactPreviewFileProvider.writeShareableFile(context, safeName, bytes)
                }
                val contentUri = FileProvider.getUriForFile(
                    context,
                    ArtifactPreviewFileProvider.authority(context),
                    file,
                )
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = exported.mimeType.ifBlank { "*/*" }
                    putExtra(Intent.EXTRA_STREAM, contentUri)
                    putExtra(Intent.EXTRA_SUBJECT, uiState.title)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(
                    sendIntent,
                    language.t("Share ${uiState.title}", "分享 ${uiState.title}"),
                )
                context.startActivity(chooser)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                statusNotice = language.t("Couldn’t share export.", "无法分享导出文件。")
            } finally {
                isExporting = false
            }
        }
    }

    PocketIonFullScreenCanvasHost(
        transitionKey = request.detection.entryPath,
        onDismiss = onDismiss,
    ) { dismissWithTransition ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.canvasObsidian)
                .testTag("design-canvas-modal"),
        ) {
            // 1. Edge-to-edge embedded Android WebView canvas
            val html = uiState.canvasHtml
            if (html != null && uiState.loadPhase != DesignCanvasLoadPhase.FAILED) {
                DesignCanvasAndroidWebView(
                    html = html,
                    reloadGeneration = uiState.reloadGeneration,
                    cameraToRestore = uiState.savedCamera,
                    backgroundArgb = colors.canvasObsidian.toArgb(),
                    allowedRemoteUrl = session.externalBrowserUrl,
                    coroutineScope = coroutineScope,
                    onBridgeMessage = { raw ->
                        val response = session.handleBridgeMessage(raw)
                        uiState = session.uiState
                        response
                    },
                    onReady = {
                        uiState = session.markReady()
                    },
                    onFailure = { reason ->
                        uiState = session.markFailed(reason)
                    },
                    onOpenExternalUrl = { url -> openExternalUrl(url) },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // 2. Spinner-only loading indicator (per PocketIon standard: ring only, no word)
            if (uiState.loadPhase == DesignCanvasLoadPhase.LOADING) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.canvasObsidian.copy(alpha = 0.88f)),
                ) {
                    PocketIonBrandRingSpinner(size = 28.dp)
                }
            }

            // 3. Renderer crash / load failure recovery card
            if (uiState.loadPhase == DesignCanvasLoadPhase.FAILED) {
                DesignCanvasFailureOverlay(
                    title = UeWords.couldntLoad(language),
                    reason = uiState.authRefusal?.let { refusal ->
                        if (refusal.isHostRefusal) {
                            tr(
                                "Your computer rejected access to this design project.",
                                "你的电脑拒绝访问此设计项目。",
                            )
                        } else {
                            tr(
                                "Sign in to open this design project.",
                                "请先登录以打开此设计项目。",
                            )
                        }
                    } ?: (uiState.failureReason ?: tr(
                        "The design canvas renderer stopped unexpectedly.",
                        "设计画布渲染进程意外中断。",
                    )),
                    externalBrowserUrl = session.externalBrowserUrl,
                    onRetry = { triggerRetry() },
                    onOpenInBrowser = { url -> openExternalUrl(url) },
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = spacing.s20),
                )
            }

            // 4. Floating Material 3 Expressive Top Chrome ([×] left + [Comment | Share | More] right)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = spacing.s16, vertical = spacing.s12),
            ) {
                Surface(
                    shape = CircleShape,
                    color = colors.surfaceElevated.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, colors.cardBorder),
                    shadowElevation = 2.dp,
                ) {
                    IconButton(
                        onClick = dismissWithTransition,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("design-canvas-close"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = tr("Close design canvas", "关闭设计画布"),
                            tint = colors.inkReading,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.width(spacing.s8))

                Surface(
                    shape = RoundedCornerShape(style.radii.capsule),
                    color = colors.surfaceElevated.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, colors.cardBorder),
                    shadowElevation = 2.dp,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = spacing.s4),
                    ) {
                        Box {
                            IconButton(
                                onClick = {
                                    showsOverflowMenu = false
                                    activeSheet = DesignCanvasActiveSheet.Comment
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("design-canvas-comment"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ChatBubbleOutline,
                                    contentDescription = tr("Comment on design", "评论设计稿"),
                                    tint = colors.inkReading,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            if (uiState.pendingOpCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = spacing.s8, end = spacing.s8)
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(colors.slotIonBlue),
                                )
                            }
                        }

                        IconButton(
                            onClick = {
                                showsOverflowMenu = false
                                activeSheet = DesignCanvasActiveSheet.ExportPicker
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("design-canvas-share"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = tr("Export or share design", "导出或分享设计稿"),
                                tint = colors.inkReading,
                                modifier = Modifier.size(20.dp),
                            )
                        }

                        Box {
                            IconButton(
                                onClick = { showsOverflowMenu = true },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("design-canvas-more"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = tr("More design options", "更多设计选项"),
                                    tint = colors.inkReading,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            DropdownMenu(
                                expanded = showsOverflowMenu,
                                onDismissRequest = { showsOverflowMenu = false },
                                containerColor = colors.surfacePopover,
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = tr("Reload canvas", "重新加载画布"),
                                            style = style.typography.bodyMedium,
                                            color = colors.inkReading,
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            tint = colors.inkSecondary,
                                        )
                                    },
                                    onClick = {
                                        showsOverflowMenu = false
                                        triggerRetry()
                                    },
                                )
                                if (uiState.pendingOpCount > 0 && onSendFeedbackToChat != null) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = tr(
                                                    "Send ${uiState.pendingOpCount} edits to conversation",
                                                    "发送 ${uiState.pendingOpCount} 项修改到对话",
                                                ),
                                                style = style.typography.bodyMedium,
                                                color = colors.inkReading,
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.Send,
                                                contentDescription = null,
                                                tint = colors.slotIonBlue,
                                            )
                                        },
                                        onClick = {
                                            showsOverflowMenu = false
                                            val summary = session.drainPendingOpsSummary()
                                            if (summary.isNotBlank()) {
                                                onSendFeedbackToChat(summary)
                                                statusNotice = language.t(
                                                    "Added edits to conversation draft",
                                                    "已添加到对话草稿",
                                                )
                                            }
                                        },
                                    )
                                }
                                session.externalBrowserUrl?.let { externalUrl ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = tr("Open in browser", "在浏览器中打开"),
                                                style = style.typography.bodyMedium,
                                                color = colors.inkReading,
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Rounded.OpenInBrowser,
                                                contentDescription = null,
                                                tint = colors.inkSecondary,
                                            )
                                        },
                                        onClick = {
                                            showsOverflowMenu = false
                                            openExternalUrl(externalUrl)
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = tr("Copy path", "复制路径"),
                                            style = style.typography.bodyMedium,
                                            color = colors.inkReading,
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.ContentCopy,
                                            contentDescription = null,
                                            tint = colors.inkSecondary,
                                        )
                                    },
                                    onClick = {
                                        showsOverflowMenu = false
                                        clipboard.setText(AnnotatedString(request.detection.entryPath))
                                        statusNotice = language.t("Path copied", "已复制路径")
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // 5. Ephemeral inline status pill (avoids raw Toast per PocketIon standard)
            AnimatedVisibility(
                visible = statusNotice != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = spacing.s20, vertical = spacing.s16),
            ) {
                statusNotice?.let { notice ->
                    Surface(
                        shape = RoundedCornerShape(style.radii.capsule),
                        color = colors.surfacePopover,
                        border = BorderStroke(1.dp, colors.cardBorder),
                        shadowElevation = 4.dp,
                    ) {
                        Text(
                            text = notice,
                            style = style.typography.bodyMedium,
                            color = colors.inkReading,
                            modifier = Modifier.padding(horizontal = spacing.s16, vertical = spacing.s8),
                        )
                    }
                }
            }

            // 6. Single active PocketIonModalSheet (Comment OR Export Picker)
            when (activeSheet) {
                DesignCanvasActiveSheet.Comment -> {
                    DesignCanvasCommentSheet(
                        title = uiState.title,
                        boards = uiState.boards,
                        onDismiss = { activeSheet = null },
                        onSubmit = { commentText, boardId ->
                            activeSheet = null
                            coroutineScope.launch {
                                val quote = session.submitReviewComment(commentText, boardId)
                                uiState = session.uiState
                                if (quote != null) {
                                    onSendFeedbackToChat?.invoke(quote)
                                    statusNotice = language.t(
                                        "Comment added to conversation draft",
                                        "评论已添加到对话草稿",
                                    )
                                }
                            }
                        },
                    )
                }

                DesignCanvasActiveSheet.ExportPicker -> {
                    DesignCanvasExportPickerSheet(
                        title = uiState.title,
                        onDismiss = { activeSheet = null },
                        onSelectFormat = { format -> shareFormat(format) },
                    )
                }

                null -> Unit
            }
        }
    }
}

/**
 * Ephemeral Android `WebView` hosting AGY Design's responsive canvas with:
 * - `@JavascriptInterface` (`AgyDesignAndroid.postMessage`) dispatching to KMP `DesignCanvasBridge`
 * - `onRenderProcessGone` crash handling (returns `true`, detaches crashed view, triggers recovery UI)
 * - `onReceivedError` main-frame recovery
 * - Camera restoration after reload via `window.__AGY_RESTORE_CAMERA__`
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun DesignCanvasAndroidWebView(
    html: String,
    reloadGeneration: Int,
    cameraToRestore: DesignCameraState,
    backgroundArgb: Int,
    allowedRemoteUrl: String?,
    coroutineScope: CoroutineScope,
    onBridgeMessage: suspend (String) -> String,
    onReady: () -> Unit,
    onFailure: (String) -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val bridgeState = remember {
        DesignCanvasWebViewHolder(
            onBridgeMessage = onBridgeMessage,
            onReady = onReady,
            onFailure = onFailure,
            onOpenExternalUrl = onOpenExternalUrl,
            allowedRemoteUrl = allowedRemoteUrl,
            cameraToRestore = cameraToRestore,
        )
    }
    bridgeState.onBridgeMessage = onBridgeMessage
    bridgeState.onReady = onReady
    bridgeState.onFailure = onFailure
    bridgeState.onOpenExternalUrl = onOpenExternalUrl
    bridgeState.allowedRemoteUrl = allowedRemoteUrl
    bridgeState.cameraToRestore = cameraToRestore

    var activeWebView by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            activeWebView?.let { wv ->
                runCatching {
                    wv.stopLoading()
                    wv.removeJavascriptInterface(DesignCanvasHtmlBridgeHelper.ANDROID_CHANNEL_NAME)
                    wv.destroy()
                }
            }
            activeWebView = null
            bridgeState.webView = null
        }
    }

    AndroidView(
        modifier = modifier.testTag("design-canvas-webview"),
        factory = { context ->
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                setBackgroundColor(backgroundArgb)
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    @Suppress("DEPRECATION")
                    allowFileAccessFromFileURLs = false
                    @Suppress("DEPRECATION")
                    allowUniversalAccessFromFileURLs = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    setSupportZoom(false)
                    builtInZoomControls = false
                    displayZoomControls = false
                    useWideViewPort = true
                    loadWithOverviewMode = true
                }

                val jsBridge = AgyDesignAndroidJsInterface(
                    scope = coroutineScope,
                    holder = bridgeState,
                )
                addJavascriptInterface(jsBridge, DesignCanvasHtmlBridgeHelper.ANDROID_CHANNEL_NAME)

                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        bridgeState.onReady()
                        val restoreJs = DesignCanvasHtmlBridgeHelper.buildCameraRestoreScript(
                            bridgeState.cameraToRestore,
                        )
                        if (restoreJs != null && view != null) {
                            view.evaluateJavascript(restoreJs, null)
                        }
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?,
                    ) {
                        super.onReceivedError(view, request, error)
                        if (request?.isForMainFrame == true) {
                            bridgeState.lastLoadedSignature = null
                            val description = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                error?.description?.toString()
                            } else {
                                null
                            }
                            bridgeState.onFailure(description ?: "Failed to load design canvas.")
                        }
                    }

                    override fun onRenderProcessGone(
                        view: WebView?,
                        detail: RenderProcessGoneDetail?,
                    ): Boolean {
                        bridgeState.lastLoadedSignature = null
                        if (view != null) {
                            runCatching {
                                (view.parent as? ViewGroup)?.removeView(view)
                                view.removeJavascriptInterface(DesignCanvasHtmlBridgeHelper.ANDROID_CHANNEL_NAME)
                                view.destroy()
                            }
                        }
                        if (bridgeState.webView === view) {
                            bridgeState.webView = null
                        }
                        if (activeWebView === view) {
                            activeWebView = null
                        }
                        bridgeState.onFailure("WebView renderer terminated unexpectedly.")
                        return true
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        val uri = request?.url ?: return false
                        val rawUrl = uri.toString()
                        val scheme = uri.scheme?.lowercase().orEmpty()
                        if (rawUrl.startsWith(DesignCanvasHtmlBridgeHelper.LOCAL_BASE_URL, ignoreCase = true) ||
                            scheme == "about" ||
                            scheme == "data"
                        ) {
                            return false
                        }
                        if (scheme == "https" || scheme == "http") {
                            val allowed = bridgeState.allowedRemoteUrl
                            if (allowed != null && rawUrl == allowed) {
                                return false
                            }
                            if (request.hasGesture()) {
                                bridgeState.onOpenExternalUrl(rawUrl)
                            }
                            return true
                        }
                        return true
                    }
                }

                bridgeState.webView = this
                activeWebView = this
            }
        },
        update = { webView ->
            webView.setBackgroundColor(backgroundArgb)
            val signature = "$reloadGeneration|${html.length}|${html.hashCode()}"
            if (bridgeState.lastLoadedSignature != signature) {
                bridgeState.lastLoadedSignature = signature
                webView.loadDataWithBaseURL(
                    DesignCanvasHtmlBridgeHelper.LOCAL_BASE_URL,
                    html,
                    "text/html",
                    "utf-8",
                    null,
                )
            }
        },
    )
}

private class DesignCanvasWebViewHolder(
    var onBridgeMessage: suspend (String) -> String,
    var onReady: () -> Unit,
    var onFailure: (String) -> Unit,
    var onOpenExternalUrl: (String) -> Unit,
    var allowedRemoteUrl: String?,
    var cameraToRestore: DesignCameraState,
) {
    var webView: WebView? = null
    var lastLoadedSignature: String? = null
}

private class AgyDesignAndroidJsInterface(
    private val scope: CoroutineScope,
    private val holder: DesignCanvasWebViewHolder,
) {
    @JavascriptInterface
    fun postMessage(payload: String) {
        scope.launch {
            val responseJson = holder.onBridgeMessage(payload)
            val resolveJs = DesignCanvasHtmlBridgeHelper.buildBridgeResolveScript(responseJson)
            withContext(Dispatchers.Main) {
                holder.webView?.evaluateJavascript(resolveJs, null)
            }
        }
    }
}

@Composable
private fun DesignCanvasFailureOverlay(
    title: String,
    reason: String,
    externalBrowserUrl: String?,
    onRetry: () -> Unit,
    onOpenInBrowser: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing

    Surface(
        shape = RoundedCornerShape(style.radii.lg16),
        color = colors.surfaceCard,
        border = BorderStroke(1.dp, colors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("design-canvas-error-view"),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.s12),
            modifier = Modifier.padding(spacing.s20),
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = colors.statusError,
                modifier = Modifier.size(32.dp),
            )
            Text(
                text = title,
                style = style.typography.titleMedium,
                color = colors.inkReading,
            )
            Text(
                text = reason,
                style = style.typography.bodyMedium,
                color = colors.inkSecondary,
            )
            Spacer(modifier = Modifier.height(spacing.s4))
            PocketIonPrimaryButton(
                text = UeWords.retry(LocalAppLanguage.current),
                onClick = onRetry,
                size = PocketIonButtonSize.REGULAR_48,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("design-canvas-retry"),
            )
            if (externalBrowserUrl != null) {
                PocketIonSecondaryButton(
                    text = tr("Open in browser", "在浏览器中打开"),
                    onClick = { onOpenInBrowser(externalBrowserUrl) },
                    size = PocketIonButtonSize.REGULAR_48,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("design-canvas-open-browser"),
                )
            }
        }
    }
}

@Composable
private fun DesignCanvasCommentSheet(
    title: String,
    boards: List<DesignBoardSummary>,
    onDismiss: () -> Unit,
    onSubmit: (comment: String, boardId: String?) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing

    var selectedBoardId by remember(boards) { mutableStateOf<String?>(null) }
    var commentText by remember { mutableStateOf("") }

    PocketIonModalSheet(
        kind = SheetKind.Short,
        header = SheetHeader.Title(tr("Comment on $title", "评论 $title")),
        onDismiss = onDismiss,
        isDirty = commentText.isNotBlank(),
    ) {
        item(key = "design-canvas-comment-body") {
            Column(
                verticalArrangement = Arrangement.spacedBy(spacing.s12),
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .navigationBarsPadding(),
            ) {
                if (boards.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                    ) {
                        FilterChip(
                            selected = selectedBoardId == null,
                            onClick = { selectedBoardId = null },
                            label = { Text(tr("All boards", "全部画板")) },
                        )
                        boards.forEach { board ->
                            FilterChip(
                                selected = selectedBoardId == board.id,
                                onClick = { selectedBoardId = board.id },
                                label = {
                                    Text(
                                        text = board.label.ifBlank { board.id },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = commentText,
                    onValueChange = { commentText = it },
                    placeholder = {
                        Text(
                            text = tr(
                                "Describe a visual change or note for the agent…",
                                "描述需要调整的视觉细节或反馈…",
                            ),
                            color = colors.inkMuted,
                        )
                    },
                    minLines = 3,
                    maxLines = 6,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.slotIonBlue,
                        unfocusedBorderColor = colors.cardBorder,
                        focusedTextColor = colors.inkReading,
                        unfocusedTextColor = colors.inkReading,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("design-canvas-comment-input"),
                )

                PocketIonPrimaryButton(
                    text = tr("Send to conversation", "发送到对话"),
                    onClick = { onSubmit(commentText, selectedBoardId) },
                    enabled = commentText.isNotBlank(),
                    size = PocketIonButtonSize.REGULAR_48,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("design-canvas-comment-send"),
                )
            }
        }
    }
}

@Composable
private fun DesignCanvasExportPickerSheet(
    title: String,
    onDismiss: () -> Unit,
    onSelectFormat: (DesignExportFormat) -> Unit,
) {
    val style = LocalPocketIonStyle.current
    val spacing = style.spacing

    val options = listOf(
        Triple(
            DesignExportFormat.PURE_SEMANTIC_HTML,
            Icons.Rounded.Code,
            tr("Pure Semantic HTML", "纯语义 HTML") to tr("Clean code with zero runtime wrapper", "无运行时外壳的纯净语义代码"),
        ),
        Triple(
            DesignExportFormat.STANDALONE_HTML,
            Icons.Rounded.Html,
            tr("Standalone Canvas HTML", "单文件交互画布 HTML") to tr("Self-contained interactive canvas bundle", "可离线打开的完整单文件画布"),
        ),
        Triple(
            DesignExportFormat.PNG,
            Icons.Rounded.Image,
            tr("PNG Image", "PNG 图片") to tr("High-resolution artboard preview image", "高清画板预览图片"),
        ),
        Triple(
            DesignExportFormat.PDF,
            Icons.Rounded.PictureAsPdf,
            tr("PDF Document", "PDF 文档") to tr("Multi-page printable review document", "适合评审与打印的多页文档"),
        ),
        Triple(
            DesignExportFormat.PPTX,
            Icons.Rounded.Slideshow,
            tr("PowerPoint Deck (.pptx)", "演示文稿 (.pptx)") to tr("Slide deck package for presentations", "适合汇报的幻灯片包"),
        ),
    )

    PocketIonModalSheet(
        kind = SheetKind.Short,
        header = SheetHeader.Title(tr("Export $title", "导出 $title")),
        onDismiss = onDismiss,
    ) {
        item(key = "design-canvas-export-options") {
            Column(
                verticalArrangement = Arrangement.spacedBy(spacing.s8),
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding(),
            ) {
                options.forEach { (format, icon, labels) ->
                    DesignExportOptionRow(
                        icon = icon,
                        title = labels.first,
                        subtitle = labels.second,
                        onClick = { onSelectFormat(format) },
                        modifier = Modifier.testTag("design-canvas-export-${format.wireValue()}"),
                    )
                }
            }
        }
    }
}

@Composable
private fun DesignExportOptionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing

    Surface(
        shape = RoundedCornerShape(style.radii.md12),
        color = colors.surfaceCard,
        border = BorderStroke(1.dp, colors.cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(style.radii.md12))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "$title, $subtitle" },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s12),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 56.dp)
                .padding(horizontal = spacing.s16, vertical = spacing.s12),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(style.radii.md12))
                    .background(PocketIonAccentSlot.ION_BLUE.androidIconBoxFill(colors)),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = PocketIonAccentSlot.ION_BLUE.textColor(colors),
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(spacing.s2),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = title,
                    style = style.typography.titleSmall,
                    color = colors.inkReading,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = style.typography.bodyMedium,
                    color = colors.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private object CachedBundledCanvasAsset {
    @Volatile
    var cached: String? = null
}

private fun loadBundledAndroidCanvasAsset(context: Context): String? {
    CachedBundledCanvasAsset.cached?.let { return it }
    val candidates = listOf(
        "agy-design-canvas.html",
        "agy-design/canvas.html",
    )
    for (assetPath in candidates) {
        val loaded = runCatching {
            context.assets.open(assetPath).bufferedReader().use { it.readText() }
        }.getOrNull()
        if (!loaded.isNullOrBlank()) {
            CachedBundledCanvasAsset.cached = loaded
            return loaded
        }
    }
    return null
}
