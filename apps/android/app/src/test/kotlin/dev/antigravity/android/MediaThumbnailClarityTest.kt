package dev.antigravity.android

import android.graphics.Bitmap
import android.util.Base64
import androidx.compose.ui.graphics.asImageBitmap
import dev.antigravity.android.core.ui.components.AntigravityAndroidImageCache
import dev.antigravity.android.core.ui.components.ImagePreviewItem
import dev.antigravity.shared.model.EmbedResourceSource
import dev.antigravity.shared.model.ResolvedEmbedResource
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MediaThumbnailClarityTest {

    @Before
    fun setUp() {
        AntigravityAndroidImageCache.trimMemory(clearAll = true)
    }

    @After
    fun tearDown() {
        AntigravityAndroidImageCache.trimMemory(clearAll = true)
    }

    private fun makePngBytes(width: Int, height: Int): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val out = ByteArrayOutputStream()
        try {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        } finally {
            bmp.recycle()
        }
        return out.toByteArray()
    }

    private fun makePngBase64(width: Int, height: Int): String =
        Base64.encodeToString(makePngBytes(width, height), Base64.NO_WRAP)

    @Test
    fun thumbnailLoadPrefersInlineFullDataOverTinyServerThumbnail() = runBlocking {
        val tinyThumbB64 = makePngBase64(64, 32)
        val fullInlineB64 = makePngBase64(640, 480)
        var remoteFetches = 0

        val item = ImagePreviewItem(
            id = "media-prefer-inline",
            title = "capture.png",
            mimeType = "image/png",
            inlineBase64Data = fullInlineB64,
            thumbnailBase64Data = tinyThumbB64,
            uri = "file:///Users/dev/demo/capture.png",
        )

        val decoded = AntigravityAndroidImageCache.loadImageBitmap(
            item = item,
            isThumbnail = true,
            resolveEmbedResource = {
                remoteFetches += 1
                null
            },
            targetWidthPx = 630,
            targetHeightPx = 450,
        )

        assertNotNull(decoded)
        assertEquals(0, remoteFetches)
        assertTrue("Expected crisp inline bitmap (>= 600px wide), got ${decoded!!.width}x${decoded.height}", decoded.width >= 600)
        assertTrue("Expected crisp inline bitmap (>= 450px tall), got ${decoded.width}x${decoded.height}", decoded.height >= 450)
    }

    @Test
    fun tinyServerThumbnailAutoUpgradesFromHostUri() = runBlocking {
        val tinyThumbB64 = makePngBase64(96, 48)
        val fullRemotePng = makePngBytes(1200, 800)
        var remoteFetches = 0

        val item = ImagePreviewItem(
            id = "media-upgrade-uri",
            title = "desktop-shot.png",
            mimeType = "image/png",
            inlineBase64Data = null,
            thumbnailBase64Data = tinyThumbB64,
            uri = "file:///Users/dev/demo/desktop-shot.png",
        )

        val decoded = AntigravityAndroidImageCache.loadImageBitmap(
            item = item,
            isThumbnail = true,
            resolveEmbedResource = { uri ->
                remoteFetches += 1
                ResolvedEmbedResource(
                    uri = uri,
                    mimeType = "image/png",
                    binaryData = fullRemotePng,
                    source = EmbedResourceSource.REMOTE_HOST,
                )
            },
            targetWidthPx = 630,
            targetHeightPx = 450,
        )

        assertNotNull(decoded)
        assertEquals(1, remoteFetches)
        assertTrue("Expected upgraded bitmap (>= 600px wide), got ${decoded!!.width}x${decoded.height}", decoded.width >= 600)
        assertTrue("Expected upgraded bitmap (>= 400px tall), got ${decoded.width}x${decoded.height}", decoded.height >= 400)
    }

    @Test
    fun tinyServerThumbnailFallsBackGracefullyWhenHostOffline() = runBlocking {
        val tinyThumbB64 = makePngBase64(96, 48)
        var remoteFetches = 0

        val item = ImagePreviewItem(
            id = "media-offline-fallback",
            title = "offline-shot.png",
            mimeType = "image/png",
            inlineBase64Data = null,
            thumbnailBase64Data = tinyThumbB64,
            uri = "file:///Users/dev/demo/offline-shot.png",
        )

        val decoded = AntigravityAndroidImageCache.loadImageBitmap(
            item = item,
            isThumbnail = true,
            resolveEmbedResource = {
                remoteFetches += 1
                null
            },
            targetWidthPx = 630,
            targetHeightPx = 450,
        )

        assertNotNull(decoded)
        assertEquals(1, remoteFetches)
        assertEquals(96, decoded!!.width)
        assertEquals(48, decoded.height)
    }

    @Test
    fun identityCacheNeverDowngradesHighResThumbnailWithTinyPlaceholder() {
        val highRes = Bitmap.createBitmap(640, 480, Bitmap.Config.ARGB_8888).asImageBitmap()
        val lowRes = Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888).asImageBitmap()

        AntigravityAndroidImageCache.cacheThumbnailIdentity(
            bitmap = highRes,
            itemId = "media-no-downgrade",
            rawUri = "file:///Users/dev/demo/shot.png",
        )
        AntigravityAndroidImageCache.cacheThumbnailIdentity(
            bitmap = lowRes,
            itemId = "media-no-downgrade",
            rawUri = "file:///Users/dev/demo/shot.png",
        )

        val cached = AntigravityAndroidImageCache.peekCachedIdentityThumbnail(
            itemId = "media-no-downgrade",
            rawUri = "file:///Users/dev/demo/shot.png",
        )
        assertNotNull(cached)
        assertEquals(640, cached!!.width)
        assertEquals(480, cached.height)
    }
}
