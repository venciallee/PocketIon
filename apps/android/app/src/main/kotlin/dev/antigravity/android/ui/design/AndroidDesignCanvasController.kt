package dev.antigravity.android.ui.design

import dev.antigravity.shared.domain.DesignCanvasBridge
import dev.antigravity.shared.domain.DesignCanvasOfflineCache
import dev.antigravity.shared.domain.DesignWorkspaceFileReader
import dev.antigravity.shared.model.DesignArtifactDetection
import dev.antigravity.shared.model.DesignArtifactKind
import dev.antigravity.shared.model.DesignBoardSummary
import dev.antigravity.shared.model.DesignCameraState
import dev.antigravity.shared.model.DesignExportArtifact
import dev.antigravity.shared.model.DesignExportFormat
import dev.antigravity.shared.model.DesignWorkspaceManifest
import dev.antigravity.shared.model.EmbedSignInException
import dev.antigravity.shared.model.ResolvedEmbedResource
import java.util.Base64
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

/** Visual load lifecycle state for the embedded AGY Design Android `WebView`. */
enum class DesignCanvasLoadPhase {
    LOADING,
    READY,
    FAILED,
}

/** Single-source modal sheet enum inside `DesignCanvasModalScreen` (prevents stacked sheets). */
sealed interface DesignCanvasActiveSheet {
    data object Comment : DesignCanvasActiveSheet
    data object ExportPicker : DesignCanvasActiveSheet
}

/** Immutable UI snapshot emitted by [AndroidDesignCanvasSession]. */
data class DesignCanvasUiState(
    val title: String,
    val subtitle: String,
    val boardCount: Int = 0,
    val revision: Int = 1,
    val pendingOpCount: Int = 0,
    val boards: List<DesignBoardSummary> = emptyList(),
    val canvasHtml: String? = null,
    val bridgeInjectionScript: String = "",
    val loadPhase: DesignCanvasLoadPhase = DesignCanvasLoadPhase.LOADING,
    val failureReason: String? = null,
    val authRefusal: EmbedSignInException? = null,
    val reloadGeneration: Int = 0,
    val savedCamera: DesignCameraState = DesignCameraState(),
)

/**
 * Bridges KMP [DesignWorkspaceFileReader] strictly to PocketIon's verified
 * `LocalEmbedResourceResolver` (`LanguageServerService/ReadFile`) without inventing RPCs.
 * Auth refusals (`EmbedSignInException`) are propagated via [onAuthRefusal] instead of swallowed.
 */
class AndroidEmbedDesignFileReader(
    private val resolver: (suspend (String) -> ResolvedEmbedResource?)?,
    private val onAuthRefusal: (EmbedSignInException) -> Unit = {},
) : DesignWorkspaceFileReader {

    override suspend fun readTextFile(path: String): String? {
        val activeResolver = resolver ?: return null
        return try {
            val resolved = activeResolver(path) ?: return null
            val text = resolved.textContent?.takeIf { it.isNotEmpty() }
            if (text != null) return text
            val bytes = resolved.binaryData?.takeIf { it.isNotEmpty() } ?: return null
            bytes.decodeToString()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (refused: EmbedSignInException) {
            onAuthRefusal(refused)
            null
        } catch (_: Throwable) {
            null
        }
    }

    override suspend fun readBinaryFile(path: String): ByteArray? {
        val activeResolver = resolver ?: return null
        return try {
            val resolved = activeResolver(path) ?: return null
            resolved.binaryData?.takeIf { it.isNotEmpty() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (refused: EmbedSignInException) {
            onAuthRefusal(refused)
            null
        } catch (_: Throwable) {
            null
        }
    }
}

/**
 * Pure JVM-testable helpers for Android `WebView` JS bridge injection, JS string quoting,
 * camera restoration, and shareable export artifact preparation.
 */
object DesignCanvasHtmlBridgeHelper {
    const val ANDROID_CHANNEL_NAME = "AgyDesignAndroid"
    const val LOCAL_BASE_URL = "https://agy-design.local/"

    private val headOpenTagRegex = Regex("<head\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val htmlOpenTagRegex = Regex("<html\\b[^>]*>", RegexOption.IGNORE_CASE)

    /**
     * Injects [injectionScript] immediately after `<head>` (before any inline scripts run),
     * providing deterministic `documentStart` semantics in Android `WebView`.
     */
    fun injectNativeBridgeScript(html: String, injectionScript: String): String {
        if (injectionScript.isBlank()) return html
        val safeScript = injectionScript.replace("</script>", "<\\/script>", ignoreCase = true)
        val tag = "<script data-agy-native-bridge=\"android\">\n$safeScript\n</script>"
        val headMatch = headOpenTagRegex.find(html)
        if (headMatch != null) {
            val insertAt = headMatch.range.last + 1
            return buildString(html.length + tag.length + 2) {
                append(html, 0, insertAt)
                append('\n')
                append(tag)
                append(html, insertAt, html.length)
            }
        }
        val htmlMatch = htmlOpenTagRegex.find(html)
        if (htmlMatch != null) {
            val insertAt = htmlMatch.range.last + 1
            return buildString(html.length + tag.length + 16) {
                append(html, 0, insertAt)
                append("<head>")
                append(tag)
                append("</head>")
                append(html, insertAt, html.length)
            }
        }
        return "$tag\n$html"
    }

    /** Formats the JS evaluation call that resolves a pending native bridge JSON-RPC promise. */
    fun buildBridgeResolveScript(responseJson: String): String =
        "window.__AGY_NATIVE_BRIDGE_RESOLVE__ && window.__AGY_NATIVE_BRIDGE_RESOLVE__(${quoteJsString(responseJson)});"

    /** Formats the JS evaluation call that restores pan/zoom camera state after renderer recovery. */
    fun buildCameraRestoreScript(camera: DesignCameraState): String? {
        if (camera.tx == 0.0 && camera.ty == 0.0 && camera.z == 1.0) return null
        return "window.__AGY_RESTORE_CAMERA__ && window.__AGY_RESTORE_CAMERA__({tx:${camera.tx},ty:${camera.ty},z:${camera.z}});"
    }

    /** Builds a JSON-RPC request queuing a mobile review comment via `design_app_prompt_agent`. */
    fun buildCommentRpcPayload(requestId: String, prompt: String, boardId: String?): String {
        val idJson = quoteJsString(requestId)
        val promptJson = quoteJsString(prompt)
        val boardClause = boardId?.takeIf { it.isNotBlank() }?.let {
            ""","boardId":${quoteJsString(it)}"""
        }.orEmpty()
        return """{"id":$idJson,"method":"design_app_prompt_agent","params":{"prompt":$promptJson$boardClause}}"""
    }

    /** Formats a human-readable quoted feedback snippet ready to append to the chat composer. */
    fun formatChatFeedbackQuote(
        entryPath: String,
        comment: String,
        boardId: String?,
    ): String {
        val boardPrefix = boardId?.takeIf { it.isNotBlank() }?.let { "[$it] " }.orEmpty()
        val shortTarget = entryPath.substringAfterLast('/').ifBlank { "design" }
        return "Design feedback ($shortTarget): $boardPrefix${comment.trim()}"
    }

    /** Decodes exported artifact payload bytes (either base64 binary or UTF-8 text). */
    fun resolveExportBytes(artifact: DesignExportArtifact): ByteArray? {
        val b64 = artifact.base64Data?.takeIf { it.isNotBlank() }
        if (b64 != null) {
            val decoded = runCatching { Base64.getDecoder().decode(b64) }.getOrNull()
            if (decoded != null && decoded.isNotEmpty()) return decoded
        }
        val text = artifact.textContent?.takeIf { it.isNotEmpty() }
        return text?.encodeToByteArray()
    }

    /** Sanitizes an export file name for `ArtifactPreviewFileProvider.writeShareableFile`. */
    fun sanitizeFileName(raw: String, fallback: String = "design-export.html"): String {
        val stripped = raw
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .filter { it >= ' ' && it != ':' && it != '*' && it != '?' && it != '"' && it != '<' && it != '>' && it != '|' }
            .trim()
        return if (stripped.isBlank() || stripped == "." || stripped == "..") fallback else stripped
    }

    /** Safely quotes a string as a JavaScript/JSON double-quoted literal. */
    fun quoteJsString(value: String): String = buildString(value.length + 16) {
        append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '<' -> append("\\u003C")
                '\u2028' -> append("\\u2028")
                '\u2029' -> append("\\u2029")
                else -> {
                    if (ch.code < 0x20) {
                        append("\\u")
                        append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        append(ch)
                    }
                }
            }
        }
        append('"')
    }
}

/**
 * Pure Kotlin session controller backing `DesignCanvasModalScreen`.
 * Separated from Compose/AndroidView so bridge dispatch, camera recovery, comment queueing,
 * and export packaging are 100% deterministic and JVM unit-testable.
 */
class AndroidDesignCanvasSession(
    val detection: DesignArtifactDetection,
    private val resolver: (suspend (String) -> ResolvedEmbedResource?)?,
    private val initialResolved: ResolvedEmbedResource? = null,
    private val scopeKey: String = "default",
    private val cache: DesignCanvasOfflineCache = DesignCanvasOfflineCache(),
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
) {
    private var latestAuthRefusal: EmbedSignInException? = null
    private val fileReader = AndroidEmbedDesignFileReader(
        resolver = resolver,
        onAuthRefusal = { refusal -> latestAuthRefusal = refusal },
    )
    private val bridge = DesignCanvasBridge(
        fileReader = fileReader,
        mcpToolExecutor = null,
        cache = cache,
        clockEpochMs = clockEpochMs,
    )

    var uiState: DesignCanvasUiState = DesignCanvasUiState(
        title = detection.title,
        subtitle = detection.subtitle,
        boardCount = detection.boardCountHint ?: 0,
    )
        private set

    private var hasLoadedOnce = false

    val externalBrowserUrl: String?
        get() {
            val trimmed = detection.entryPath.trim()
            return if (trimmed.startsWith("https://", ignoreCase = true) ||
                trimmed.startsWith("http://", ignoreCase = true)
            ) {
                trimmed
            } else {
                null
            }
        }

    suspend fun load(
        isDark: Boolean,
        bundledCanvasHtml: String? = null,
        forceReload: Boolean = false,
    ): DesignCanvasUiState {
        if (hasLoadedOnce && !forceReload) return uiState
        hasLoadedOnce = true
        latestAuthRefusal = null
        val theme = if (isDark) "dark" else "light"
        uiState = uiState.copy(
            loadPhase = DesignCanvasLoadPhase.LOADING,
            failureReason = null,
            authRefusal = null,
        )

        return try {
            val manifest: DesignWorkspaceManifest = bridge.loadWorkspace(
                detection = detection,
                scopeKey = scopeKey,
                theme = theme,
            )
            val injectionScript = bridge.buildNativeBridgeInjectionScript(
                platform = "android",
                channelName = DesignCanvasHtmlBridgeHelper.ANDROID_CHANNEL_NAME,
                theme = theme,
            )
            val rawHtml = resolveCanvasHtml(manifest = manifest, bundledCanvasHtml = bundledCanvasHtml)
            val preparedHtml = DesignCanvasHtmlBridgeHelper.injectNativeBridgeScript(
                html = rawHtml,
                injectionScript = injectionScript,
            )
            uiState = uiState.copy(
                title = manifest.projectName,
                subtitle = "${manifest.boards.size} boards · rev ${manifest.rev}",
                boardCount = manifest.boards.size,
                revision = manifest.rev,
                pendingOpCount = bridge.pendingOps().size,
                boards = manifest.boards,
                canvasHtml = preparedHtml,
                bridgeInjectionScript = injectionScript,
                authRefusal = latestAuthRefusal,
                savedCamera = bridge.cameraState(),
                reloadGeneration = if (forceReload) uiState.reloadGeneration + 1 else uiState.reloadGeneration,
            )
            uiState
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            markFailed(error.message ?: "Unable to load design canvas.")
        }
    }

    private suspend fun resolveCanvasHtml(
        manifest: DesignWorkspaceManifest,
        bundledCanvasHtml: String?,
    ): String {
        if (detection.kind != DesignArtifactKind.DESIGN_WORKSPACE) {
            val initialHtml = initialResolved?.textContent?.takeIf {
                it.contains("<html", ignoreCase = true)
            }
            if (initialHtml != null) return initialHtml

            val remoteHtml = fileReader.readTextFile(detection.entryPath)?.takeIf {
                it.contains("<html", ignoreCase = true)
            }
            if (remoteHtml != null) return remoteHtml
        }
        val bundled = bundledCanvasHtml?.takeIf { it.isNotBlank() }
        if (bundled != null) return bundled
        return bridge.buildResponsiveFallbackCanvasHtml(manifest)
    }

    suspend fun handleBridgeMessage(rawRequestJson: String): String {
        val responseJson = bridge.handleJsonRpc(rawRequestJson)
        val manifest = bridge.activeManifest()
        val cam = bridge.cameraState()
        uiState = uiState.copy(
            revision = manifest.rev,
            boardCount = manifest.boards.size,
            boards = manifest.boards,
            pendingOpCount = bridge.pendingOps().size,
            savedCamera = cam,
        )
        return responseJson
    }

    fun markReady(): DesignCanvasUiState {
        uiState = uiState.copy(
            loadPhase = DesignCanvasLoadPhase.READY,
            failureReason = null,
        )
        return uiState
    }

    fun markFailed(reason: String): DesignCanvasUiState {
        val cam = bridge.cameraState()
        uiState = uiState.copy(
            loadPhase = DesignCanvasLoadPhase.FAILED,
            failureReason = reason.ifBlank { "Unable to render design canvas." },
            authRefusal = latestAuthRefusal,
            savedCamera = cam,
        )
        return uiState
    }

    /** Preserves camera state before a WebView crash/error retry reload. */
    fun prepareRetry(): DesignCameraState {
        val cam = uiState.savedCamera
        bridge.updateCameraState(cam)
        uiState = uiState.copy(
            loadPhase = DesignCanvasLoadPhase.LOADING,
            failureReason = null,
            reloadGeneration = uiState.reloadGeneration + 1,
        )
        return cam
    }

    fun updateCamera(camera: DesignCameraState) {
        bridge.updateCameraState(camera)
        uiState = uiState.copy(savedCamera = camera)
    }

    suspend fun submitReviewComment(comment: String, boardId: String?): String? {
        val trimmed = comment.trim()
        if (trimmed.isEmpty()) return null
        val rpc = DesignCanvasHtmlBridgeHelper.buildCommentRpcPayload(
            requestId = "comment-${UUID.randomUUID()}",
            prompt = trimmed,
            boardId = boardId,
        )
        handleBridgeMessage(rpc)
        return DesignCanvasHtmlBridgeHelper.formatChatFeedbackQuote(
            entryPath = detection.entryPath,
            comment = trimmed,
            boardId = boardId,
        )
    }

    fun drainPendingOpsSummary(): String = bridge.drainPendingOpsSummary()

    suspend fun exportArtifact(format: DesignExportFormat): DesignExportArtifact {
        return bridge.exportArtifact(format = format, boardIds = emptyList())
    }

    fun trimMemory() {
        cache.trimForMemoryPressure()
    }
}
