package dev.antigravity.android.core.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.motion.antigravityTactilePress
import dev.antigravity.android.core.ui.theme.LocalAppLanguage
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.android.core.ui.theme.tr
import dev.antigravity.shared.markdown.MarkdownEmbedKind
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.EmbedFileCategory
import dev.antigravity.shared.model.EmbedResourceSource
import dev.antigravity.shared.model.EmbedSignInException
import dev.antigravity.shared.model.InlineMediaBudget
import dev.antigravity.shared.model.ResolvedEmbedResource
import dev.antigravity.shared.model.StepMediaAttachment
import dev.antigravity.shared.model.UeWords
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Provides optional host-artifact / embed resolution (`file://`, `data:`, `https://`)
 * to Markdown blocks, conversation media thumbnails, and full-screen image previews.
 */
val LocalEmbedResourceResolver = compositionLocalOf<(suspend (String) -> ResolvedEmbedResource?)?> { null }

/** Loads the next 2 MB byte chunk for a truncated remote text/code resource by byte offset. */
val LocalEmbedResourceMoreLoader = compositionLocalOf<(suspend (ResolvedEmbedResource) -> ResolvedEmbedResource?)?> { null }

/**
 * Optional handler provided inside live chat screens so clicking `[Open the Swarm UI](sidecar://swarm/...)`
 * routes directly to the native Swarm sheet instead of showing the Desktop-only fallback alert.
 */
val LocalOpenSwarmBoardHandler = compositionLocalOf<(() -> Unit)?> { null }

data class ImagePreviewItem(
    val id: String,
    val title: String,
    val mimeType: String = "image/jpeg",
    val inlineBase64Data: String? = null,
    val thumbnailBase64Data: String? = null,
    val binaryData: ByteArray? = null,
    val uri: String? = null,
    val sourceStepNumber: Int? = null,
) {
    companion object {
        fun fromComposerChip(chip: ComposerAttachmentChip): ImagePreviewItem = ImagePreviewItem(
            id = chip.id,
            title = chip.label,
            mimeType = chip.mimeType ?: "image/jpeg",
            inlineBase64Data = chip.inlinePayload,
            uri = chip.targetUri?.takeIf {
                it.startsWith("http://", ignoreCase = true) ||
                    it.startsWith("https://", ignoreCase = true) ||
                    it.startsWith("file://", ignoreCase = true) ||
                    it.startsWith("data:", ignoreCase = true)
            },
        )

        fun fromStepMedia(
            media: StepMediaAttachment,
            sourceStepNumber: Int? = null,
        ): ImagePreviewItem = ImagePreviewItem(
            id = media.id,
            title = media.label,
            mimeType = media.mimeType,
            inlineBase64Data = media.inlineBase64Data,
            thumbnailBase64Data = media.thumbnailBase64Data,
            uri = media.uri,
            sourceStepNumber = sourceStepNumber,
        )
    }
}

object AntigravityAndroidImageCache {
    private const val MAX_REMOTE_IMAGE_BYTES = 8 * 1024 * 1024
    private const val THUMBNAIL_CACHE_MAX_KB = 32 * 1024
    private const val FULL_CACHE_MAX_KB = 24 * 1024

    private fun imageSizeKb(bitmap: ImageBitmap): Int {
        val bytes = bitmap.width.toLong() * bitmap.height.toLong() * 4L
        return (bytes / 1024L).toInt().coerceAtLeast(1)
    }

    private val thumbnailCache = object : LruCache<String, ImageBitmap>(THUMBNAIL_CACHE_MAX_KB) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = imageSizeKb(value)
    }
    private val thumbnailByIdentityCache = object : LruCache<String, ImageBitmap>(THUMBNAIL_CACHE_MAX_KB) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = imageSizeKb(value)
    }
    private val fullCache = object : LruCache<String, ImageBitmap>(FULL_CACHE_MAX_KB) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = imageSizeKb(value)
    }

    fun trimMemory(clearAll: Boolean) {
        if (clearAll) {
            thumbnailCache.evictAll()
            thumbnailByIdentityCache.evictAll()
            fullCache.evictAll()
        } else {
            fullCache.evictAll()
            thumbnailCache.trimToSize(THUMBNAIL_CACHE_MAX_KB / 2)
            thumbnailByIdentityCache.trimToSize(THUMBNAIL_CACHE_MAX_KB / 2)
        }
    }

    private fun normalizedIdentityUri(rawUri: String?): String? {
        val trimmed = rawUri?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val lower = trimmed.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("data:")) {
            return trimmed
        }
        return ResolvedEmbedResource.normalizePath(trimmed).ifEmpty { trimmed }
    }

    private fun stripDataUriBase64Prefix(raw: String?): String? {
        var trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (trimmed.startsWith("data:", ignoreCase = true)) {
            val commaIdx = trimmed.indexOf(',')
            if (commaIdx >= 0) {
                trimmed = trimmed.substring(commaIdx + 1).trim()
            }
        }
        return trimmed.takeIf { it.isNotEmpty() }
    }

    fun cacheThumbnailIdentity(bitmap: ImageBitmap, itemId: String?, rawUri: String?) {
        val newArea = bitmap.width.toLong() * bitmap.height.toLong()
        itemId?.trim()?.takeIf { it.isNotEmpty() }?.let { id ->
            val key = "id:$id"
            val existing = thumbnailByIdentityCache.get(key)
            if (existing == null || existing.width.toLong() * existing.height.toLong() <= newArea) {
                thumbnailByIdentityCache.put(key, bitmap)
            }
        }
        normalizedIdentityUri(rawUri)?.let { norm ->
            val key = "uri:$norm"
            val existing = thumbnailByIdentityCache.get(key)
            if (existing == null || existing.width.toLong() * existing.height.toLong() <= newArea) {
                thumbnailByIdentityCache.put(key, bitmap)
            }
        }
    }

    fun peekCachedIdentityThumbnail(itemId: String?, rawUri: String?): ImageBitmap? {
        itemId?.trim()?.takeIf { it.isNotEmpty() }?.let { id ->
            thumbnailByIdentityCache.get("id:$id")?.let { return it }
        }
        normalizedIdentityUri(rawUri)?.let { norm ->
            thumbnailByIdentityCache.get("uri:$norm")?.let { return it }
        }
        return null
    }

    fun peekBestThumbnail(item: ImagePreviewItem): ImageBitmap? {
        item.id.trim().takeIf { it.isNotEmpty() }?.let { id ->
            thumbnailByIdentityCache.get("id:$id")?.let { return it }
        }
        normalizedIdentityUri(item.uri)?.let { norm ->
            thumbnailByIdentityCache.get("uri:$norm")?.let { return it }
        }
        peekCachedUri(rawUri = item.uri, isThumbnail = true)?.let { return it }
        val thumbB64 = item.thumbnailBase64Data?.takeIf { it.isNotBlank() }
        if (thumbB64 != null) {
            decodeBase64Sync(
                cacheKey = "thumb-preview:${item.id}:${thumbB64.length}",
                base64Data = thumbB64,
                isThumbnail = true,
                maxSidePx = 640,
            )?.let { decoded ->
                cacheThumbnailIdentity(decoded, itemId = item.id, rawUri = item.uri)
                return decoded
            }
        }
        return null
    }

    fun peekFullImage(item: ImagePreviewItem): ImageBitmap? {
        if (item.binaryData != null && item.binaryData.isNotEmpty()) {
            decodeBytesSync(
                cacheKey = "bin:${item.id}:${item.binaryData.size}:2048",
                bytes = item.binaryData,
                isThumbnail = false,
            )?.let { return it }
        }
        if (!item.inlineBase64Data.isNullOrBlank()) {
            decodeBase64Sync(
                cacheKey = "b64:${item.id}:${item.inlineBase64Data.length}",
                base64Data = item.inlineBase64Data,
                isThumbnail = false,
            )?.let { return it }
        }
        peekCachedUri(rawUri = item.uri, isThumbnail = false)?.let { return it }
        val rawUri = item.uri?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (rawUri.startsWith("data:", ignoreCase = true)) {
            val decoded = ResolvedEmbedResource.decodeDataUri(rawUri)?.binaryData ?: return null
            return decodeBytesSync(
                cacheKey = "uri:$rawUri:2048",
                bytes = decoded,
                isThumbnail = false,
                maxSidePx = 2048,
            )
        }
        return null
    }

    fun decodeBase64Sync(
        cacheKey: String,
        base64Data: String?,
        isThumbnail: Boolean,
        maxSidePx: Int = if (isThumbnail) 420 else 2048,
    ): ImageBitmap? {
        val cleaned = stripDataUriBase64Prefix(base64Data) ?: return null
        val cache = if (isThumbnail) thumbnailCache else fullCache
        val key = "$cacheKey:$maxSidePx"
        cache.get(key)?.let { return it }
        val bytes = runCatching { Base64.decode(cleaned, Base64.DEFAULT) }.getOrNull() ?: return null
        return decodeBytesSync(cacheKey = key, bytes = bytes, isThumbnail = isThumbnail, maxSidePx = maxSidePx)
    }

    fun peekCachedIdentity(
        itemId: String?,
        rawUri: String?,
    ): ImageBitmap? = peekCachedIdentityThumbnail(itemId = itemId, rawUri = rawUri)

    fun peekCachedBase64(
        cacheKey: String,
        isThumbnail: Boolean,
        maxSidePx: Int = if (isThumbnail) 420 else 2048,
    ): ImageBitmap? {
        val cache = if (isThumbnail) thumbnailCache else fullCache
        return cache.get("$cacheKey:$maxSidePx")
    }

    fun peekCachedKey(
        cacheKey: String,
        isThumbnail: Boolean,
    ): ImageBitmap? {
        val cache = if (isThumbnail) thumbnailCache else fullCache
        return cache.get(cacheKey)
    }

    fun peekCachedUri(
        rawUri: String?,
        isThumbnail: Boolean,
        maxSidePx: Int = if (isThumbnail) 420 else 2048,
    ): ImageBitmap? {
        val trimmed = rawUri?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val cache = if (isThumbnail) thumbnailCache else fullCache
        return cache.get("uri:$trimmed:$maxSidePx")
    }

    fun peekFillCachedKey(
        cacheKey: String,
        targetWidthPx: Int,
        targetHeightPx: Int,
    ): ImageBitmap? = thumbnailCache.get("$cacheKey:fill:${targetWidthPx}x${targetHeightPx}")

    fun peekFillCachedUri(
        rawUri: String?,
        targetWidthPx: Int,
        targetHeightPx: Int,
    ): ImageBitmap? {
        val trimmed = rawUri?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return thumbnailCache.get("uri:$trimmed:fill:${targetWidthPx}x${targetHeightPx}")
    }

    fun decodeFillBase64Sync(
        cacheKey: String,
        base64Data: String?,
        targetWidthPx: Int,
        targetHeightPx: Int,
        maxCeilingPx: Int = InlineMediaBudget.THUMBNAIL_FILL_MAX_CEILING_PX,
    ): ImageBitmap? {
        val cleaned = stripDataUriBase64Prefix(base64Data) ?: return null
        val fullKey = "$cacheKey:fill:${targetWidthPx}x${targetHeightPx}"
        thumbnailCache.get(fullKey)?.let { return it }
        val bytes = runCatching { Base64.decode(cleaned, Base64.DEFAULT) }.getOrNull() ?: return null
        return decodeFillBytesSync(
            cacheKey = cacheKey,
            bytes = bytes,
            targetWidthPx = targetWidthPx,
            targetHeightPx = targetHeightPx,
            maxCeilingPx = maxCeilingPx,
        )
    }

    fun decodeFillBytesSync(
        cacheKey: String,
        bytes: ByteArray?,
        targetWidthPx: Int,
        targetHeightPx: Int,
        maxCeilingPx: Int = InlineMediaBudget.THUMBNAIL_FILL_MAX_CEILING_PX,
    ): ImageBitmap? {
        if (bytes == null || bytes.isEmpty()) return null
        val fullKey = "$cacheKey:fill:${targetWidthPx}x${targetHeightPx}"
        thumbnailCache.get(fullKey)?.let { return it }
        val bitmap = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val requiredMaxSide = InlineMediaBudget.aspectAwareFillMaxPixelSide(
                sourceWidthPx = bounds.outWidth,
                sourceHeightPx = bounds.outHeight,
                targetWidthPx = targetWidthPx,
                targetHeightPx = targetHeightPx,
                maxCeilingPx = maxCeilingPx,
            )
            var sampleSize = 1
            val largest = max(bounds.outWidth, bounds.outHeight)
            if (largest > requiredMaxSide && requiredMaxSide > 0) {
                while (largest / (sampleSize * 2) >= requiredMaxSide) {
                    sampleSize *= 2
                }
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            (BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                ?: BitmapFactory.decodeByteArray(bytes, 0, bytes.size))?.asImageBitmap()
        }.getOrNull()?.takeIf { it.width > 0 && it.height > 0 } ?: return null
        thumbnailCache.put(fullKey, bitmap)
        return bitmap
    }

    fun decodeBytesSync(
        cacheKey: String,
        bytes: ByteArray?,
        isThumbnail: Boolean,
        maxSidePx: Int = if (isThumbnail) 420 else 2048,
    ): ImageBitmap? {
        if (bytes == null || bytes.isEmpty()) return null
        val cache = if (isThumbnail) thumbnailCache else fullCache
        cache.get(cacheKey)?.let { return it }
        val bitmap = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sampleSize = 1
            val largest = max(bounds.outWidth, bounds.outHeight)
            if (largest > maxSidePx && maxSidePx > 0) {
                while (largest / (sampleSize * 2) >= maxSidePx) {
                    sampleSize *= 2
                }
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            (BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                ?: BitmapFactory.decodeByteArray(bytes, 0, bytes.size))?.asImageBitmap()
        }.getOrNull()?.takeIf { it.width > 0 && it.height > 0 } ?: return null
        cache.put(cacheKey, bitmap)
        return bitmap
    }

    /**
     * Loads the full-resolution image for [FullScreenImagePreviewDialog] without short-circuiting
     * on `thumbnailBase64Data` when a remote/host `uri` is present.
     */
    suspend fun loadFullImageBitmap(
        item: ImagePreviewItem,
        resolveEmbedResource: (suspend (String) -> ResolvedEmbedResource?)?,
    ): ImageBitmap? {
        val maxSide = 2048
        if (item.binaryData != null && item.binaryData.isNotEmpty()) {
            val decoded = withContext(Dispatchers.Default) {
                decodeBytesSync(
                    cacheKey = "bin:${item.id}:${item.binaryData.size}:$maxSide",
                    bytes = item.binaryData,
                    isThumbnail = false,
                    maxSidePx = maxSide,
                )
            }
            if (decoded != null) {
                cacheThumbnailIdentity(decoded, itemId = item.id, rawUri = item.uri)
                return decoded
            }
        }
        val inlineB64 = item.inlineBase64Data?.takeIf { it.isNotBlank() }
        if (inlineB64 != null) {
            val decoded = withContext(Dispatchers.Default) {
                decodeBase64Sync(
                    cacheKey = "b64:${item.id}:${inlineB64.length}",
                    base64Data = inlineB64,
                    isThumbnail = false,
                    maxSidePx = maxSide,
                )
            }
            if (decoded != null) {
                cacheThumbnailIdentity(decoded, itemId = item.id, rawUri = item.uri)
                return decoded
            }
        }

        val rawUri = item.uri?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val uriKey = "uri:$rawUri:$maxSide"
        fullCache.get(uriKey)?.let { return it }

        val lower = rawUri.lowercase()
        if (lower.startsWith("data:")) {
            return withContext(Dispatchers.Default) {
                val decodedBytes = ResolvedEmbedResource.decodeDataUri(rawUri)?.binaryData ?: return@withContext null
                decodeBytesSync(cacheKey = uriKey, bytes = decodedBytes, isThumbnail = false, maxSidePx = maxSide)
            }?.also { cacheThumbnailIdentity(it, itemId = item.id, rawUri = rawUri) }
        }

        if (lower.startsWith("https://") || lower.startsWith("http://")) {
            val bytes = fetchHttpImageBytes(rawUri) ?: return null
            return withContext(Dispatchers.Default) {
                decodeBytesSync(cacheKey = uriKey, bytes = bytes, isThumbnail = false, maxSidePx = maxSide)
            }?.also { cacheThumbnailIdentity(it, itemId = item.id, rawUri = rawUri) }
        }

        val resolved = try {
            resolveEmbedResource?.invoke(rawUri)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        } ?: return null

        val resolvedBytes = resolved.binaryData ?: run {
            if (resolved.source == EmbedResourceSource.DIRECT_NETWORK &&
                (lower.startsWith("https://") || lower.startsWith("http://"))
            ) {
                fetchHttpImageBytes(rawUri)
            } else {
                null
            }
        } ?: return null

        return withContext(Dispatchers.Default) {
            decodeBytesSync(cacheKey = uriKey, bytes = resolvedBytes, isThumbnail = false, maxSidePx = maxSide)
        }?.also { cacheThumbnailIdentity(it, itemId = item.id, rawUri = rawUri) }
    }

    suspend fun loadUriFillThumbnail(
        item: ImagePreviewItem,
        targetWidthPx: Int,
        targetHeightPx: Int,
        resolveEmbedResource: (suspend (String) -> ResolvedEmbedResource?)?,
    ): ImageBitmap? {
        val rawUri = item.uri?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        peekFillCachedUri(rawUri, targetWidthPx, targetHeightPx)?.let {
            cacheThumbnailIdentity(it, itemId = item.id, rawUri = rawUri)
            return it
        }
        val uriBaseKey = "uri:$rawUri"
        val lower = rawUri.lowercase()
        if (lower.startsWith("data:")) {
            return withContext(Dispatchers.Default) {
                val decoded = ResolvedEmbedResource.decodeDataUri(rawUri)?.binaryData ?: return@withContext null
                decodeFillBytesSync(
                    cacheKey = uriBaseKey,
                    bytes = decoded,
                    targetWidthPx = targetWidthPx,
                    targetHeightPx = targetHeightPx,
                )
            }?.also { cacheThumbnailIdentity(it, itemId = item.id, rawUri = rawUri) }
        }
        if (lower.startsWith("https://") || lower.startsWith("http://")) {
            val bytes = fetchHttpImageBytes(rawUri) ?: return null
            return withContext(Dispatchers.Default) {
                decodeFillBytesSync(
                    cacheKey = uriBaseKey,
                    bytes = bytes,
                    targetWidthPx = targetWidthPx,
                    targetHeightPx = targetHeightPx,
                )
            }?.also { cacheThumbnailIdentity(it, itemId = item.id, rawUri = rawUri) }
        }
        val resolved = try {
            resolveEmbedResource?.invoke(rawUri)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        } ?: return null
        val resolvedBytes = resolved.binaryData ?: return null
        return withContext(Dispatchers.Default) {
            decodeFillBytesSync(
                cacheKey = uriBaseKey,
                bytes = resolvedBytes,
                targetWidthPx = targetWidthPx,
                targetHeightPx = targetHeightPx,
            )
        }?.also { cacheThumbnailIdentity(it, itemId = item.id, rawUri = rawUri) }
    }

    suspend fun loadImageBitmap(
        item: ImagePreviewItem,
        isThumbnail: Boolean,
        resolveEmbedResource: (suspend (String) -> ResolvedEmbedResource?)?,
        targetWidthPx: Int = 630,
        targetHeightPx: Int = 450,
    ): ImageBitmap? {
        if (!isThumbnail) {
            loadFullImageBitmap(item = item, resolveEmbedResource = resolveEmbedResource)?.let { return it }
            if (item.uri.isNullOrBlank()) {
                val thumbB64 = item.thumbnailBase64Data?.takeIf { it.isNotBlank() }
                if (thumbB64 != null) {
                    return withContext(Dispatchers.Default) {
                        decodeBase64Sync(
                            cacheKey = "b64:${item.id}:${thumbB64.length}",
                            base64Data = thumbB64,
                            isThumbnail = false,
                            maxSidePx = 2048,
                        )
                    }
                }
            }
            return null
        }

        // Always prefer full inlineBase64Data over tiny server thumbnailBase64Data.
        val inlineB64 = item.inlineBase64Data?.takeIf { it.isNotBlank() }
        val thumbB64 = if (inlineB64 == null) item.thumbnailBase64Data?.takeIf { it.isNotBlank() } else null

        if (item.binaryData != null && item.binaryData.isNotEmpty()) {
            return withContext(Dispatchers.Default) {
                decodeFillBytesSync(
                    cacheKey = "bin:${item.id}:${item.binaryData.size}",
                    bytes = item.binaryData,
                    targetWidthPx = targetWidthPx,
                    targetHeightPx = targetHeightPx,
                )
            }?.also { cacheThumbnailIdentity(it, itemId = item.id, rawUri = item.uri) }
        }
        if (inlineB64 != null) {
            val decoded = withContext(Dispatchers.Default) {
                decodeFillBase64Sync(
                    cacheKey = "b64:inline:${item.id}:${inlineB64.length}",
                    base64Data = inlineB64,
                    targetWidthPx = targetWidthPx,
                    targetHeightPx = targetHeightPx,
                )
            }
            if (decoded != null) {
                cacheThumbnailIdentity(decoded, itemId = item.id, rawUri = item.uri)
                return decoded
            }
        }
        if (thumbB64 != null) {
            val decoded = withContext(Dispatchers.Default) {
                decodeFillBase64Sync(
                    cacheKey = "b64:thumb:${item.id}:${thumbB64.length}",
                    base64Data = thumbB64,
                    targetWidthPx = targetWidthPx,
                    targetHeightPx = targetHeightPx,
                )
            }
            if (decoded != null) {
                cacheThumbnailIdentity(decoded, itemId = item.id, rawUri = item.uri)
                if (!InlineMediaBudget.isThumbnailResolutionInsufficient(
                        imageWidthPx = decoded.width,
                        imageHeightPx = decoded.height,
                        targetWidthPx = targetWidthPx,
                        targetHeightPx = targetHeightPx,
                    ) || item.uri.isNullOrBlank()
                ) {
                    return decoded
                }
                val upgraded = loadUriFillThumbnail(
                    item = item,
                    targetWidthPx = targetWidthPx,
                    targetHeightPx = targetHeightPx,
                    resolveEmbedResource = resolveEmbedResource,
                )
                return if (upgraded != null &&
                    upgraded.width.toLong() * upgraded.height.toLong() > decoded.width.toLong() * decoded.height.toLong()
                ) {
                    upgraded
                } else {
                    decoded
                }
            }
        }
        return loadUriFillThumbnail(
            item = item,
            targetWidthPx = targetWidthPx,
            targetHeightPx = targetHeightPx,
            resolveEmbedResource = resolveEmbedResource,
        )
    }

    private suspend fun fetchHttpImageBytes(urlString: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(urlString).openConnection() as? HttpURLConnection) ?: return@runCatching null
            conn.instanceFollowRedirects = true
            conn.connectTimeout = 8_000
            conn.readTimeout = 10_000
            conn.useCaches = true
            try {
                if (conn.responseCode !in 200..299) return@runCatching null
                conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_REMOTE_IMAGE_BYTES) return@runCatching null
                        out.write(buf, 0, read)
                    }
                    out.toByteArray()
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }
}

@Composable
fun StepMediaThumbnailTile(
    media: StepMediaAttachment,
    width: Dp,
    height: Dp,
    cornerRadius: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val density = LocalDensity.current
    val targetWidthPx = remember(width, density) { ceil(with(density) { width.toPx() }).toInt().coerceAtLeast(1) }
    val targetHeightPx = remember(height, density) { ceil(with(density) { height.toPx() }).toInt().coerceAtLeast(1) }
    val resolveEmbed = LocalEmbedResourceResolver.current
    val previewItem = remember(media) { ImagePreviewItem.fromStepMedia(media) }
    val inlineB64 = media.inlineBase64Data?.takeIf { it.isNotBlank() }
    val thumbB64 = if (inlineB64 == null) media.thumbnailBase64Data?.takeIf { it.isNotBlank() } else null
    // Pure O(1) memory cache peek — never decode Base64/Bitmap synchronously on the main thread during scroll.
    val syncBitmap = remember(media.id, inlineB64, thumbB64, media.uri, targetWidthPx, targetHeightPx) {
        when {
            inlineB64 != null -> AntigravityAndroidImageCache.peekFillCachedKey(
                cacheKey = "b64:inline:${media.id}:${inlineB64.length}",
                targetWidthPx = targetWidthPx,
                targetHeightPx = targetHeightPx,
            ) ?: AntigravityAndroidImageCache.peekCachedIdentityThumbnail(media.id, media.uri)
            else -> AntigravityAndroidImageCache.peekFillCachedUri(
                rawUri = media.uri,
                targetWidthPx = targetWidthPx,
                targetHeightPx = targetHeightPx,
            ) ?: AntigravityAndroidImageCache.peekCachedIdentityThumbnail(media.id, media.uri)
                ?: thumbB64?.let {
                    AntigravityAndroidImageCache.peekFillCachedKey(
                        cacheKey = "b64:thumb:${media.id}:${it.length}",
                        targetWidthPx = targetWidthPx,
                        targetHeightPx = targetHeightPx,
                    )
                }
        }
    }
    // Preserve the already-displayed bitmap for the same `media.id` across server-echo metadata
    // upgrades (e.g., `uri` or `thumbnailBase64Data` arriving after an optimistic send/steer)
    // so thumbnails never flash back to a spinner placeholder.
    var loadedBitmap by remember(media.id) {
        mutableStateOf(syncBitmap)
    }
    var isLoading by remember(media.id) {
        mutableStateOf(syncBitmap == null && (inlineB64 != null || thumbB64 != null || !media.uri.isNullOrBlank()))
    }

    LaunchedEffect(media.id, media.uri, inlineB64, thumbB64, targetWidthPx, targetHeightPx) {
        if (loadedBitmap == null && syncBitmap != null) {
            loadedBitmap = syncBitmap
        }
        if (inlineB64 != null) {
            val cacheKey = "b64:inline:${media.id}:${inlineB64.length}"
            val cached = AntigravityAndroidImageCache.peekFillCachedKey(cacheKey, targetWidthPx, targetHeightPx)
            if (cached != null) {
                loadedBitmap = cached
                AntigravityAndroidImageCache.cacheThumbnailIdentity(cached, itemId = media.id, rawUri = media.uri)
                isLoading = false
                return@LaunchedEffect
            }
            if (loadedBitmap == null) isLoading = true
            val decoded = withContext(Dispatchers.Default) {
                AntigravityAndroidImageCache.decodeFillBase64Sync(
                    cacheKey = cacheKey,
                    base64Data = inlineB64,
                    targetWidthPx = targetWidthPx,
                    targetHeightPx = targetHeightPx,
                )
            }
            if (decoded != null) {
                AntigravityAndroidImageCache.cacheThumbnailIdentity(decoded, itemId = media.id, rawUri = media.uri)
                loadedBitmap = decoded
            }
            isLoading = false
            return@LaunchedEffect
        }

        // If only server thumbnailBase64Data is present, render it immediately as a zero-blank placeholder,
        // then seamlessly upgrade from media.uri whenever the thumbnail would be upscaled/blurry.
        if (thumbB64 != null) {
            val current = loadedBitmap
            val needsPlaceholderDecode = current == null
            if (needsPlaceholderDecode) {
                isLoading = true
                val decodedThumb = withContext(Dispatchers.Default) {
                    AntigravityAndroidImageCache.decodeFillBase64Sync(
                        cacheKey = "b64:thumb:${media.id}:${thumbB64.length}",
                        base64Data = thumbB64,
                        targetWidthPx = targetWidthPx,
                        targetHeightPx = targetHeightPx,
                    )
                }
                if (decodedThumb != null) {
                    AntigravityAndroidImageCache.cacheThumbnailIdentity(decodedThumb, itemId = media.id, rawUri = media.uri)
                    loadedBitmap = decodedThumb
                }
                isLoading = false
            }
            val visible = loadedBitmap
            val needsUpgrade = visible == null || InlineMediaBudget.isThumbnailResolutionInsufficient(
                imageWidthPx = visible.width,
                imageHeightPx = visible.height,
                targetWidthPx = targetWidthPx,
                targetHeightPx = targetHeightPx,
            )
            if (needsUpgrade && !media.uri.isNullOrBlank()) {
                val upgraded = AntigravityAndroidImageCache.loadUriFillThumbnail(
                    item = previewItem,
                    targetWidthPx = targetWidthPx,
                    targetHeightPx = targetHeightPx,
                    resolveEmbedResource = resolveEmbed,
                )
                if (upgraded != null &&
                    (visible == null || upgraded.width.toLong() * upgraded.height.toLong() > visible.width.toLong() * visible.height.toLong())
                ) {
                    loadedBitmap = upgraded
                }
            }
            isLoading = false
            return@LaunchedEffect
        }

        if (loadedBitmap == null && !media.uri.isNullOrBlank()) {
            isLoading = true
            loadedBitmap = AntigravityAndroidImageCache.loadUriFillThumbnail(
                item = previewItem,
                targetWidthPx = targetWidthPx,
                targetHeightPx = targetHeightPx,
                resolveEmbedResource = resolveEmbed,
            )
            isLoading = false
        } else {
            isLoading = false
        }
    }

    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier
            .width(width)
            .height(height)
            .antigravityTactilePress(interactionSource = interactionSource, pressedScale = 0.96f)
            .testTag("step-media-thumb-${media.id}"),
        shape = RoundedCornerShape(cornerRadius),
        color = colors.surfaceElevated,
        border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = loadedBitmap ?: syncBitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = tr("Preview image ${media.label}", "预览图片 ${media.label}"),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (isLoading) {
                PocketIonBrandRingSpinner(size = style.iconSizes.row)
            } else {
                Column(
                    modifier = Modifier.padding(horizontal = spacing.s8),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(spacing.s4),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Image,
                        contentDescription = media.label,
                        tint = PocketIonAccentSlot.ION_BLUE.textColor(colors),
                        modifier = Modifier.size(style.iconSizes.toolbar),
                    )
                    Text(
                        text = media.label,
                        style = style.typography.labelSmall,
                        color = colors.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private val PICTURE_SHAPE = RoundedCornerShape(12.dp)
private val PICTURE_MAX_HEIGHT = 360.dp

/** Longest side a picture in a reply is decoded to. */
private const val PICTURE_MAX_PX = 960

/**
 * The picture itself with round corners, and its name under it. Tap to zoom, hold to copy or share.
 *
 * @param stripHeight set for one of several pictures: it fills this height and has no name of its own.
 * @param data the picture itself where it is already here, so it isn't asked for again.
 */
@Composable
internal fun MarkdownInlineImageCard(
    id: String,
    src: String,
    caption: String,
    onFallbackClick: () -> Unit,
    modifier: Modifier = Modifier,
    stripHeight: Dp? = null,
    data: ByteArray? = null,
) {
    val lower = remember(src) { src.trim().take(16).lowercase() }
    val isOnWeb = lower.startsWith("https://") || lower.startsWith("http://")
    if (!isOnWeb && !lower.startsWith("data:") && ResolvedEmbedResource.fileCategory(src) == EmbedFileCategory.SVG) {
        MarkdownAgentEmbedCard(
            src = src,
            explicitTitle = caption,
            kind = MarkdownEmbedKind.SVG,
            isStreamingIncomplete = false,
            modifier = modifier,
        )
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val resolveEmbed = LocalEmbedResourceResolver.current
    val density = LocalDensity.current
    val screenPx = with(density) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
    val targetWidth = screenPx.coerceIn(1, PICTURE_MAX_PX)
    val targetHeight = targetWidth * 2 / 3
    val name = remember(src, caption) { pictureFileName(src, caption) }
    val previewItem = remember(id, src, caption, data) {
        ImagePreviewItem(
            id = id,
            title = caption,
            mimeType = ResolvedEmbedResource.inferredMimeType(src),
            uri = src,
            binaryData = data,
        )
    }
    // Looked up at the size it is stored under, so a picture that comes back into view is there in its first frame.
    var picture by remember(src, targetWidth) {
        mutableStateOf(AntigravityAndroidImageCache.peekFillCachedUri(src, targetWidth, targetHeight))
    }
    var isLoading by remember(src, targetWidth) { mutableStateOf(picture == null && src.isNotBlank()) }
    var attempt by remember(src) { mutableIntStateOf(0) }
    var refusal by remember(src) { mutableStateOf<EmbedSignInException?>(null) }
    var showFullScreen by remember(id) { mutableStateOf(false) }

    LaunchedEffect(previewItem, targetWidth, resolveEmbed, attempt) {
        if (picture == null && src.isNotBlank()) {
            isLoading = true
            refusal = null
            picture = AntigravityAndroidImageCache.loadImageBitmap(
                item = previewItem,
                isThumbnail = true,
                resolveEmbedResource = resolveEmbed?.telling { refusal = it },
                targetWidthPx = targetWidth,
                targetHeightPx = targetHeight,
            )
            isLoading = false
        }
    }

    if (showFullScreen) {
        FullScreenImagePreviewDialog(
            items = listOf(previewItem),
            initialIndex = 0,
            onDismiss = { showFullScreen = false },
        )
    }

    val heightKey = remember(src) { "picture|${src.length}|${src.hashCode()}" }
    val bitmap = picture
    when {
        bitmap != null -> {
            val interactionSource = remember { MutableInteractionSource() }
            val description = tr("Preview image $caption", "预览图片 $caption")
            var showsMenu by remember { mutableStateOf(false) }
            val copyFailed = tr("Couldn’t copy this picture", "无法复制这张图片")
            val holdActions = listOf(
                ReplyHoldAction(tr("Copy picture", "复制图片")) {
                    scope.launch { copyPicture(context, previewItem, bitmap, name, copyFailed, resolveEmbed) }
                },
                ReplyHoldAction(tr("Share", "分享")) {
                    scope.launch {
                        val full = AntigravityAndroidImageCache.loadFullImageBitmap(previewItem, resolveEmbed) ?: bitmap
                        shareImagePreview(context, full, rawBytes = null, fileName = name, mimeType = "image/png")
                    }
                },
            )
            Column(modifier = modifier.fillMaxWidth()) {
                Box {
                    val size = if (stripHeight != null) {
                        Modifier.fillMaxWidth().height(stripHeight)
                    } else {
                        // Whole, at most as wide as it really is and never taller than most of a phone.
                        val ratio = bitmap.width.toFloat() / bitmap.height
                        Modifier
                            .widthIn(max = minOf(bitmap.width.dp, PICTURE_MAX_HEIGHT * ratio))
                            .fillMaxWidth()
                            .aspectRatio(ratio)
                            .onSizeChanged { AndroidInlineEmbedHeightCache.setHeight(heightKey, (it.height / density.density).toInt()) }
                    }
                    Image(
                        bitmap = bitmap,
                        contentDescription = description,
                        contentScale = if (stripHeight != null) ContentScale.Crop else ContentScale.Fit,
                        modifier = size
                            .antigravityTactilePress(interactionSource = interactionSource, pressedScale = 0.98f)
                            .clip(PICTURE_SHAPE)
                            .combinedClickable(
                                interactionSource = interactionSource,
                                indication = null,
                                role = Role.Button,
                                onLongClickLabel = tr("Copy or share", "复制或分享"),
                                onLongClick = { showsMenu = true },
                                onClick = { showFullScreen = true },
                            )
                            .testTag("markdown-image-thumb-$id"),
                    )
                    if (showsMenu) ReplyActionMenu(actions = holdActions, onDismiss = { showsMenu = false })
                }
                if (stripHeight == null && caption.isNotBlank()) ReplyCaption(caption)
            }
        }

        isLoading -> ReplyLoading(
            name = name,
            height = stripHeight
                ?: AndroidInlineEmbedHeightCache.height(heightKey)?.dp
                ?: ReplyContentMetrics.LoadingHeight,
            modifier = modifier,
        )

        isOnWeb || lower.startsWith("data:") -> ReplyFailedRow(
            name = name,
            reason = tr("Couldn’t load this picture", "无法加载这张图片"),
            actionLabel = if (isOnWeb) tr("Open", "打开") else null,
            onAction = onFallbackClick,
            modifier = modifier,
        )

        else -> ReplyFailedRow(
            name = name,
            reason = embedHostReason(refusal),
            actionLabel = if (resolveEmbed != null) UeWords.retry(LocalAppLanguage.current) else null,
            onAction = { attempt += 1 },
            modifier = modifier,
        )
    }
}

/** The loaders of a picture only say that there is none. This passes on that the sign-in was the reason. */
private fun (suspend (String) -> ResolvedEmbedResource?).telling(
    onRefused: (EmbedSignInException) -> Unit,
): suspend (String) -> ResolvedEmbedResource? = { uri ->
    try {
        this(uri)
    } catch (refusal: EmbedSignInException) {
        onRefused(refusal)
        throw refusal
    }
}

/** `load-test-p99.png`, or what the picture is called when its address has no name. */
private fun pictureFileName(src: String, caption: String): String {
    if (src.trimStart().startsWith("data:", ignoreCase = true)) return caption.ifBlank { "picture" }
    return src.substringBefore('?').substringBefore('#').trimEnd('/').substringAfterLast('/').ifBlank { caption }.ifBlank { "picture" }
}

/** The picture goes to the clipboard as a file other apps can read; the system lets them while it is there. */
private suspend fun copyPicture(
    context: Context,
    item: ImagePreviewItem,
    shown: ImageBitmap,
    name: String,
    failed: String,
    resolveEmbedResource: (suspend (String) -> ResolvedEmbedResource?)?,
) {
    try {
        val bitmap = AntigravityAndroidImageCache.loadFullImageBitmap(item, resolveEmbedResource) ?: shown
        val uri = withContext(Dispatchers.IO) {
            val out = ByteArrayOutputStream()
            bitmap.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, out)
            val file = ArtifactPreviewFileProvider.writeShareableFile(
                context,
                name.substringBeforeLast('.') + ".png",
                out.toByteArray(),
            )
            FileProvider.getUriForFile(context, ArtifactPreviewFileProvider.authority(context), file)
        }
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newUri(context.contentResolver, name, uri))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        Toast.makeText(context, failed, Toast.LENGTH_SHORT).show()
    }
}

/**
 * PocketIon v2 full-screen image lightbox (Board 064):
 * - Pure black `#000000` canvas with vertical swipe-down-to-close gesture & smooth background fade.
 * - Top `64dp` M3 app bar (`←` Back | filename | Share | More `⋮`).
 * - Centered bottom caption with live pixel dimensions (`W × H`), optional step attribution,
 *   gesture hint (`pinch to zoom, swipe down to close`), and `7dp` pager dots for multi-image sets.
 */
@Composable
fun FullScreenImagePreviewDialog(
    items: List<ImagePreviewItem>,
    initialIndex: Int = 0,
    onDismiss: () -> Unit,
) {
    if (items.isEmpty()) return
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val safeInitial = initialIndex.coerceIn(0, items.lastIndex)
    val resolveEmbed = LocalEmbedResourceResolver.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        CompositionLocalProvider(LocalEmbedResourceResolver provides resolveEmbed) {
            val pagerState = rememberPagerState(initialPage = safeInitial) { items.size }
            val activeItem = items.getOrNull(pagerState.currentPage) ?: items.first()

            var activeBitmapSize by remember(pagerState.currentPage) { mutableStateOf<IntSize?>(null) }
            var activeLoadedBitmap by remember(pagerState.currentPage) { mutableStateOf<ImageBitmap?>(null) }
            var resetZoomNonce by remember(pagerState.currentPage) { mutableIntStateOf(0) }
            var reloadNonce by remember(pagerState.currentPage) { mutableIntStateOf(0) }
            var showMoreMenu by remember { mutableStateOf(false) }
            var dragDismissFraction by remember { mutableFloatStateOf(0f) }

            val bgAlpha = (1f - dragDismissFraction * 0.55f).coerceIn(0.35f, 1f)
            val lightboxInk = Color.White
            val lightboxSecondary = Color.White.copy(alpha = 0.62f)
            val lightboxMutedDot = Color.White.copy(alpha = 0.44f)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = bgAlpha))
                    .testTag("image-preview-lightbox"),
            ) {
                if (items.size > 1) {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("image-preview-pager"),
                    ) { page ->
                        val isCurrent = pagerState.currentPage == page
                        ZoomableImagePreviewPage(
                            item = items[page],
                            isActivePage = isCurrent,
                            externalResetZoomNonce = if (isCurrent) resetZoomNonce else 0,
                            externalReloadNonce = if (isCurrent) reloadNonce else 0,
                            onBitmapAvailable = { bmp ->
                                if (isCurrent) {
                                    activeLoadedBitmap = bmp
                                    activeBitmapSize = bmp?.let { IntSize(it.width, it.height) }
                                }
                            },
                            onVerticalDismissDrag = { fraction ->
                                if (isCurrent) dragDismissFraction = fraction
                            },
                            onSwipeDownDismiss = onDismiss,
                        )
                    }
                } else {
                    ZoomableImagePreviewPage(
                        item = items.first(),
                        isActivePage = true,
                        externalResetZoomNonce = resetZoomNonce,
                        externalReloadNonce = reloadNonce,
                        onBitmapAvailable = { bmp ->
                            activeLoadedBitmap = bmp
                            activeBitmapSize = bmp?.let { IntSize(it.width, it.height) }
                        },
                        onVerticalDismissDrag = { fraction -> dragDismissFraction = fraction },
                        onSwipeDownDismiss = onDismiss,
                    )
                }

                // Top App Bar (`64dp`: Back | filename | Share | More)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .height(style.metrics.minTouchTarget + spacing.s16)
                        .padding(horizontal = spacing.s4)
                        .align(Alignment.TopCenter),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PocketIonTopBarIconButton(
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = tr("Close preview", "关闭预览"),
                        onClick = onDismiss,
                        tint = lightboxInk,
                        iconSize = style.iconSizes.androidBar,
                        modifier = Modifier.testTag("image-preview-close"),
                    )

                    Text(
                        text = activeItem.title.ifBlank { tr("Image preview", "图片预览") },
                        style = style.typography.titleLarge.copy(
                            fontSize = style.typography.headline.fontSize,
                            fontWeight = FontWeight.Normal,
                        ),
                        color = lightboxInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = spacing.s4)
                            .testTag("image-preview-title"),
                    )

                    PocketIonTopBarIconButton(
                        icon = Icons.Rounded.Share,
                        contentDescription = tr("Share image", "分享图片"),
                        enabled = activeLoadedBitmap != null || activeItem.binaryData != null,
                        tint = lightboxInk,
                        iconSize = style.iconSizes.composer,
                        onClick = {
                            val bmp = activeLoadedBitmap
                            val rawBytes = activeItem.binaryData
                            val fileName = activeItem.title.ifBlank { "image.png" }
                            scope.launch {
                                shareImagePreview(
                                    context = context,
                                    bitmap = bmp,
                                    rawBytes = rawBytes,
                                    fileName = fileName,
                                    mimeType = activeItem.mimeType,
                                )
                            }
                        },
                        modifier = Modifier.testTag("image-preview-share"),
                    )

                    Box {
                        PocketIonTopBarIconButton(
                            icon = Icons.Rounded.MoreVert,
                            contentDescription = tr("More options", "更多选项"),
                            tint = lightboxInk,
                            iconSize = style.iconSizes.composer,
                            onClick = { showMoreMenu = true },
                            modifier = Modifier.testTag("image-preview-more"),
                        )
                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false },
                            containerColor = colors.surfaceMenu,
                            shape = RoundedCornerShape(style.radii.lg16),
                            border = BorderStroke(style.metrics.dividerThickness, colors.cardBorder),
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = tr("Reset zoom", "重置缩放"),
                                        style = style.typography.bodyMedium,
                                        color = colors.inkReading,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.ZoomOutMap,
                                        contentDescription = null,
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(style.iconSizes.row),
                                    )
                                },
                                onClick = {
                                    showMoreMenu = false
                                    resetZoomNonce += 1
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = tr("Copy file name", "复制文件名"),
                                        style = style.typography.bodyMedium,
                                        color = colors.inkReading,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = null,
                                        tint = colors.inkSecondary,
                                        modifier = Modifier.size(style.iconSizes.row),
                                    )
                                },
                                onClick = {
                                    showMoreMenu = false
                                    val mgr = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    mgr?.setPrimaryClip(
                                        ClipData.newPlainText("Image", activeItem.title.ifBlank { activeItem.uri.orEmpty() }),
                                    )
                                },
                            )
                            if (!activeItem.uri.isNullOrBlank()) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = tr("Reload full image", "重新加载原图"),
                                            style = style.typography.bodyMedium,
                                            color = colors.inkReading,
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            tint = colors.inkSecondary,
                                            modifier = Modifier.size(style.iconSizes.row),
                                        )
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        reloadNonce += 1
                                    },
                                )
                            }
                        }
                    }
                }

                // Bottom Centered Caption + Dimensions + Pager Dots (Board 064)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = spacing.s16, vertical = spacing.s24),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(spacing.s6),
                ) {
                    Text(
                        text = activeItem.title.ifBlank { tr("Image preview", "图片预览") },
                        style = style.typography.bodyEmphasis,
                        color = lightboxInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )

                    val metaParts = buildList {
                        activeBitmapSize?.let { sz ->
                            if (sz.width > 0 && sz.height > 0) {
                                add("${sz.width} × ${sz.height}")
                            }
                        }
                        activeItem.sourceStepNumber?.takeIf { it > 0 }?.let { stepNum ->
                            add(tr("from step $stepNum", "来自第 $stepNum 步"))
                        }
                        add(tr("pinch to zoom, swipe down to close", "双指缩放，下滑关闭"))
                    }
                    Text(
                        text = metaParts.joinToString(" · "),
                        style = style.typography.secondary,
                        color = lightboxSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    if (items.size > 1) {
                        Row(
                            modifier = Modifier.padding(top = spacing.s4),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(spacing.s6)) {
                                items.indices.forEach { dotIdx ->
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (dotIdx == pagerState.currentPage) lightboxInk else lightboxMutedDot,
                                            ),
                                    )
                                }
                            }
                            Text(
                                text = "${pagerState.currentPage + 1} / ${items.size}",
                                style = style.typography.monoCompact,
                                color = lightboxSecondary,
                                modifier = Modifier.testTag("image-preview-counter"),
                            )
                        }
                    }
                }
            }
        }
    }
}

private suspend fun shareImagePreview(
    context: Context,
    bitmap: ImageBitmap?,
    rawBytes: ByteArray?,
    fileName: String,
    mimeType: String,
) {
    val bytes = withContext(Dispatchers.IO) {
        if (rawBytes != null && rawBytes.isNotEmpty()) {
            rawBytes
        } else if (bitmap != null) {
            runCatching {
                val out = ByteArrayOutputStream()
                bitmap.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, out)
                out.toByteArray()
            }.getOrNull()
        } else {
            null
        }
    } ?: return

    runCatching {
        val safeName = if (fileName.contains('.')) fileName else "$fileName.png"
        val file = withContext(Dispatchers.IO) {
            ArtifactPreviewFileProvider.writeShareableFile(context, safeName, bytes)
        }
        val uri = FileProvider.getUriForFile(context, ArtifactPreviewFileProvider.authority(context), file)
        val shareIntent = Intent(Intent.ACTION_SEND)
            .setType(mimeType.ifBlank { "image/*" })
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(Intent.createChooser(shareIntent, fileName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private enum class ImagePreviewLoadPhase {
    LOADING,
    LOADED,
    FAILED,
}

@Composable
private fun ZoomableImagePreviewPage(
    item: ImagePreviewItem,
    isActivePage: Boolean = true,
    externalResetZoomNonce: Int = 0,
    externalReloadNonce: Int = 0,
    onBitmapAvailable: (ImageBitmap?) -> Unit = {},
    onVerticalDismissDrag: (Float) -> Unit = {},
    onSwipeDownDismiss: () -> Unit = {},
) {
    val style = LocalPocketIonStyle.current
    val colors = style.colors
    val spacing = style.spacing
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 140.dp.toPx() }
    val resolveEmbed = LocalEmbedResourceResolver.current
    val designProfile = style.profile
    val lang = LocalAppLanguage.current
    val hasFetchableSource = !item.uri.isNullOrBlank()

    val syncFullBitmap = remember(item.id, item.uri, item.inlineBase64Data, item.binaryData) {
        AntigravityAndroidImageCache.peekFullImage(item)
    }
    val syncThumbBitmap = remember(item.id, item.uri, item.thumbnailBase64Data, syncFullBitmap) {
        if (syncFullBitmap == null) AntigravityAndroidImageCache.peekBestThumbnail(item) else null
    }

    var fullBitmap by remember(item.id, item.uri, item.inlineBase64Data, item.binaryData) {
        mutableStateOf(syncFullBitmap)
    }
    var thumbnailBitmap by remember(item.id, item.uri, item.thumbnailBase64Data) {
        mutableStateOf(syncThumbBitmap)
    }
    var loadPhase by remember(item.id, item.uri, item.inlineBase64Data, item.binaryData) {
        mutableStateOf(
            when {
                syncFullBitmap != null -> ImagePreviewLoadPhase.LOADED
                hasFetchableSource -> ImagePreviewLoadPhase.LOADING
                syncThumbBitmap != null -> ImagePreviewLoadPhase.LOADED
                else -> ImagePreviewLoadPhase.FAILED
            },
        )
    }
    var reloadNonce by remember(item.id, item.uri, item.inlineBase64Data, item.binaryData) {
        mutableIntStateOf(0)
    }
    var refusal by remember(item.id, item.uri) { mutableStateOf<EmbedSignInException?>(null) }

    LaunchedEffect(externalReloadNonce) {
        if (externalReloadNonce > 0 && hasFetchableSource) {
            fullBitmap = null
            loadPhase = ImagePreviewLoadPhase.LOADING
            reloadNonce += 1
        }
    }

    LaunchedEffect(isActivePage) {
        if (!isActivePage) return@LaunchedEffect
        if (fullBitmap == null) {
            AntigravityAndroidImageCache.peekFullImage(item)?.let { cached ->
                fullBitmap = cached
                loadPhase = ImagePreviewLoadPhase.LOADED
                return@LaunchedEffect
            }
            if (thumbnailBitmap == null) {
                thumbnailBitmap = AntigravityAndroidImageCache.peekBestThumbnail(item)
            }
            if (hasFetchableSource && loadPhase == ImagePreviewLoadPhase.FAILED) {
                loadPhase = ImagePreviewLoadPhase.LOADING
                reloadNonce += 1
            }
        }
    }

    LaunchedEffect(item.id, item.uri, item.inlineBase64Data, item.binaryData, reloadNonce, resolveEmbed) {
        if (fullBitmap != null) {
            loadPhase = ImagePreviewLoadPhase.LOADED
            return@LaunchedEffect
        }
        AntigravityAndroidImageCache.peekFullImage(item)?.let { cached ->
            fullBitmap = cached
            loadPhase = ImagePreviewLoadPhase.LOADED
            return@LaunchedEffect
        }
        if (thumbnailBitmap == null) {
            thumbnailBitmap = AntigravityAndroidImageCache.peekBestThumbnail(item)
        }
        if (!hasFetchableSource) {
            loadPhase = if (thumbnailBitmap != null) ImagePreviewLoadPhase.LOADED else ImagePreviewLoadPhase.FAILED
            return@LaunchedEffect
        }

        loadPhase = ImagePreviewLoadPhase.LOADING
        refusal = null
        val fetched = AntigravityAndroidImageCache.loadFullImageBitmap(
            item = item,
            resolveEmbedResource = resolveEmbed?.telling { refusal = it },
        )
        if (fetched != null) {
            fullBitmap = fetched
            loadPhase = ImagePreviewLoadPhase.LOADED
        } else {
            loadPhase = ImagePreviewLoadPhase.FAILED
        }
    }

    val displayBitmap = fullBitmap ?: thumbnailBitmap
    LaunchedEffect(isActivePage, displayBitmap) {
        if (isActivePage) {
            onBitmapAvailable(displayBitmap)
        }
    }

    var targetScale by remember(item.id) { mutableFloatStateOf(1f) }
    var offset by remember(item.id) { mutableStateOf(Offset.Zero) }
    var dismissDragY by remember(item.id) { mutableFloatStateOf(0f) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(isActivePage, externalResetZoomNonce) {
        if (!isActivePage || externalResetZoomNonce > 0) {
            targetScale = 1f
            offset = Offset.Zero
            dismissDragY = 0f
            onVerticalDismissDrag(0f)
        }
    }
    val animatedScale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = AntigravityMotion.pressScaleSpring(designProfile),
        label = "imagePreviewZoomScale",
    )
    val animatedDismissY by animateFloatAsState(
        targetValue = dismissDragY,
        animationSpec = AntigravityMotion.Springs.fastSpatial(reducedMotion = style.reducedMotion),
        label = "imagePreviewDismissDragY",
    )

    val overlayPillBg = Color.Black.copy(alpha = 0.78f)
    val overlayBorder = Color.White.copy(alpha = 0.16f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(item.id) {
                detectTapGestures(
                    onDoubleTap = {
                        if (targetScale > 1.05f) {
                            targetScale = 1f
                            offset = Offset.Zero
                        } else {
                            targetScale = 2.5f
                        }
                    },
                )
            }
            .pointerInput(item.id) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var verticalDismissActive = false
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()

                        val isMultiTouchPinch = pressedCount >= 2 && zoomChange != 1f
                        if (isMultiTouchPinch || (pressedCount >= 2 && targetScale > 1.02f)) {
                            verticalDismissActive = false
                            dismissDragY = 0f
                            onVerticalDismissDrag(0f)
                            val nextScale = (targetScale * zoomChange).coerceIn(1f, 4f)
                            targetScale = nextScale
                            if (nextScale <= 1.02f) {
                                offset = Offset.Zero
                            } else {
                                val maxX = max(0f, (containerSize.width * (nextScale - 1f)) / 2f)
                                val maxY = max(0f, (containerSize.height * (nextScale - 1f)) / 2f)
                                offset = Offset(
                                    x = (offset.x + panChange.x).coerceIn(-maxX, maxX),
                                    y = (offset.y + panChange.y).coerceIn(-maxY, maxY),
                                )
                            }
                            event.changes.forEach { change ->
                                if (change.positionChanged()) change.consume()
                            }
                        } else if (targetScale > 1.02f && panChange != Offset.Zero) {
                            val maxX = max(0f, (containerSize.width * (targetScale - 1f)) / 2f)
                            val maxY = max(0f, (containerSize.height * (targetScale - 1f)) / 2f)
                            val atLeftEdgeSwipingPrev = offset.x >= maxX - 1f && panChange.x > 0f
                            val atRightEdgeSwipingNext = offset.x <= -maxX + 1f && panChange.x < 0f
                            val mostlyHorizontal = abs(panChange.x) > abs(panChange.y)
                            if (!((atLeftEdgeSwipingPrev || atRightEdgeSwipingNext) && mostlyHorizontal)) {
                                offset = Offset(
                                    x = (offset.x + panChange.x).coerceIn(-maxX, maxX),
                                    y = (offset.y + panChange.y).coerceIn(-maxY, maxY),
                                )
                                event.changes.forEach { change ->
                                    if (change.positionChanged()) change.consume()
                                }
                            }
                        } else if (targetScale <= 1.02f && pressedCount == 1 && panChange != Offset.Zero) {
                            // Swipe-down-to-close at 1x zoom while leaving horizontal swipes for HorizontalPager
                            val mostlyVerticalDown = panChange.y > 0f && abs(panChange.y) > abs(panChange.x) * 1.2f
                            if (verticalDismissActive || mostlyVerticalDown) {
                                verticalDismissActive = true
                                val nextY = (dismissDragY + panChange.y).coerceAtLeast(0f)
                                dismissDragY = nextY
                                onVerticalDismissDrag((nextY / (dismissThresholdPx * 1.4f)).coerceIn(0f, 1f))
                                event.changes.forEach { change ->
                                    if (change.positionChanged()) change.consume()
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })

                    if (verticalDismissActive) {
                        if (dismissDragY >= dismissThresholdPx) {
                            onSwipeDownDismiss()
                        } else {
                            dismissDragY = 0f
                            onVerticalDismissDrag(0f)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val isShowingThumbnailOnly = fullBitmap == null && thumbnailBitmap != null
        when {
            displayBitmap != null -> {
                Image(
                    bitmap = displayBitmap,
                    contentDescription = item.title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = 64.dp, bottom = 104.dp)
                        .graphicsLayer {
                            scaleX = animatedScale
                            scaleY = animatedScale
                            translationX = offset.x
                            translationY = offset.y + animatedDismissY
                        }
                        .testTag(if (isShowingThumbnailOnly) "image-preview-thumbnail" else "image-preview-full"),
                )

                if (isShowingThumbnailOnly && loadPhase == ImagePreviewLoadPhase.LOADING) {
                    Surface(
                        shape = RoundedCornerShape(style.radii.capsule),
                        color = overlayPillBg,
                        border = BorderStroke(style.metrics.dividerThickness, overlayBorder),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 112.dp)
                            .testTag("image-preview-loading"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = spacing.s14, vertical = spacing.s8),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                        ) {
                            PocketIonBrandRingSpinner(
                                size = style.metrics.progressRingInlineSize,
                                tint = Color.White,
                                trackColor = Color.White.copy(alpha = 0.22f),
                                modifier = Modifier.semantics { contentDescription = UeWords.loading(lang.t("full image", "原图"), lang) },
                            )
                        }
                    }
                } else if (isShowingThumbnailOnly && loadPhase == ImagePreviewLoadPhase.FAILED && hasFetchableSource) {
                    Surface(
                        shape = RoundedCornerShape(style.radii.capsule),
                        color = overlayPillBg,
                        border = BorderStroke(style.metrics.dividerThickness, overlayBorder),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 112.dp)
                            .testTag("image-preview-error"),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = spacing.s14, end = spacing.s8, top = spacing.s6, bottom = spacing.s6),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.s8),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = PocketIonAccentSlot.AMBER.fillColor(colors),
                                modifier = Modifier.size(style.iconSizes.badge),
                            )
                            Text(
                                text = if (refusal != null) {
                                    embedHostReason(refusal)
                                } else {
                                    tr("Full image unavailable", "原图无法显示")
                                },
                                style = style.typography.labelMedium,
                                color = Color.White.copy(alpha = 0.9f),
                            )
                            Surface(
                                onClick = {
                                    loadPhase = ImagePreviewLoadPhase.LOADING
                                    reloadNonce += 1
                                },
                                shape = RoundedCornerShape(style.radii.capsule),
                                color = Color.White.copy(alpha = 0.18f),
                                modifier = Modifier.testTag("image-preview-retry"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = spacing.s10, vertical = spacing.s4),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(spacing.s4),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(style.iconSizes.inline),
                                    )
                                    Text(
                                        text = UeWords.retry(lang),
                                        style = style.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = Color.White,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            loadPhase == ImagePreviewLoadPhase.LOADING -> {
                Surface(
                    shape = RoundedCornerShape(style.radii.lg16),
                    color = overlayPillBg,
                    border = BorderStroke(style.metrics.dividerThickness, overlayBorder),
                    modifier = Modifier.testTag("image-preview-loading"),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = spacing.s24, vertical = spacing.s16),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(spacing.s10),
                    ) {
                        PocketIonBrandRingSpinner(
                            size = style.metrics.progressRingHeroSize,
                            tint = Color.White,
                            trackColor = Color.White.copy(alpha = 0.22f),
                            modifier = Modifier.semantics { contentDescription = UeWords.loading(lang.t("image", "图片"), lang) },
                        )
                    }
                }
            }
            else -> {
                Column(
                    modifier = Modifier
                        .padding(horizontal = spacing.s24)
                        .testTag("image-preview-error"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(spacing.s10),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BrokenImage,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.size(style.spacing.s32),
                    )
                    Text(
                        text = UeWords.couldnt(tr("load the image", "加载图片"), lang),
                        style = style.typography.bodyEmphasis,
                        color = Color.White.copy(alpha = 0.92f),
                        textAlign = TextAlign.Center,
                    )
                    if (item.title.isNotBlank()) {
                        Text(
                            text = item.title,
                            style = style.typography.mono12,
                            color = Color.White.copy(alpha = 0.6f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                    Text(
                        text = when {
                            refusal != null -> embedHostReason(refusal)
                            hasFetchableSource -> tr("Check your computer or the network, then retry.", "请检查电脑或网络连接，然后重试。")
                            else -> tr("Image data is unavailable.", "图片数据不可用。")
                        },
                        style = style.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.58f),
                        textAlign = TextAlign.Center,
                    )
                    if (hasFetchableSource) {
                        val retryInteraction = remember { MutableInteractionSource() }
                        Surface(
                            onClick = {
                                loadPhase = ImagePreviewLoadPhase.LOADING
                                reloadNonce += 1
                            },
                            interactionSource = retryInteraction,
                            shape = RoundedCornerShape(style.radii.capsule),
                            color = Color.White.copy(alpha = 0.16f),
                            border = BorderStroke(style.metrics.dividerThickness, Color.White.copy(alpha = 0.24f)),
                            modifier = Modifier
                                .padding(top = spacing.s4)
                                .antigravityTactilePress(interactionSource = retryInteraction, pressedScale = 0.94f)
                                .testTag("image-preview-retry"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = spacing.s16, vertical = spacing.s10),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(spacing.s6),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(style.iconSizes.row),
                                )
                                Text(
                                    text = UeWords.retry(lang),
                                    style = style.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color.White,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
