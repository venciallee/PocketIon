package dev.antigravity.android

import dev.antigravity.android.core.ui.components.AndroidEmbedSubresourceProxyRouter
import dev.antigravity.shared.model.EmbedResourceSource
import dev.antigravity.shared.model.EmbedSubresourceProxyPolicy
import dev.antigravity.shared.model.ResolvedEmbedResource
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EmbedSubresourceProxyRouterUnitTest {

    @Test
    fun servesEntryHtmlAndSiblingAssetsWithCachingAndSecurityBlocks() {
        val jail = EmbedSubresourceProxyPolicy.deriveJail("file:///Users/alice/rpg/index.html")!!
        val cssBytes = "body { background: #101012; }".toByteArray(Charsets.UTF_8)
        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val fetchCount = AtomicInteger(0)

        val registered = AndroidEmbedSubresourceProxyRouter.registerSession(
            wrappedHtml = "<!doctype html><html><head></head><body><div id=\"app\"></div></body></html>",
            jail = jail,
            resolver = { hostUri ->
                fetchCount.incrementAndGet()
                when (hostUri) {
                    "file:///Users/alice/rpg/styles.css" -> ResolvedEmbedResource(
                        uri = hostUri,
                        mimeType = "text/css",
                        textContent = cssBytes.decodeToString(),
                        binaryData = cssBytes,
                        source = EmbedResourceSource.REMOTE_HOST,
                    )
                    "file:///Users/alice/rpg/assets/icon.png" -> ResolvedEmbedResource(
                        uri = hostUri,
                        mimeType = "image/png",
                        textContent = null,
                        binaryData = pngBytes,
                        source = EmbedResourceSource.REMOTE_HOST,
                    )
                    else -> null
                }
            },
        )

        try {
            val origin = "https://${registered.token}${EmbedSubresourceProxyPolicy.ANDROID_VIRTUAL_HOST_SUFFIX}"

            // 1. Entry HTML served directly from memory with CSP and nosniff
            val entryResp = AndroidEmbedSubresourceProxyRouter.intercept(registered.entryUrl)
            assertNotNull(entryResp)
            assertEquals(200, entryResp!!.statusCode)
            assertEquals("text/html", entryResp.mimeType)
            assertEquals("nosniff", entryResp.responseHeaders["X-Content-Type-Options"])
            assertTrue(entryResp.responseHeaders["Content-Security-Policy"].orEmpty().contains("base-uri 'none'"))
            val entryBody = entryResp.data.readBytes().decodeToString()
            assertTrue(entryBody.contains("http-equiv=\"Content-Security-Policy\""))
            assertEquals(0, fetchCount.get())

            // 2. Sibling CSS served and deduplicated across query variations
            val cssResp1 = AndroidEmbedSubresourceProxyRouter.intercept("$origin/styles.css?v=1")
            assertNotNull(cssResp1)
            assertEquals(200, cssResp1!!.statusCode)
            assertEquals("text/css", cssResp1.mimeType)
            assertEquals("utf-8", cssResp1.encoding)
            assertEquals(origin, cssResp1.responseHeaders["Access-Control-Allow-Origin"])
            assertArrayEquals(cssBytes, cssResp1.data.readBytes())
            assertEquals(1, fetchCount.get())

            val cssResp2 = AndroidEmbedSubresourceProxyRouter.intercept("$origin/styles.css?v=2")
            assertNotNull(cssResp2)
            assertEquals(200, cssResp2!!.statusCode)
            assertArrayEquals(cssBytes, cssResp2.data.readBytes())
            assertEquals(1, fetchCount.get())

            // 3. Binary PNG preserves raw bytes with null text encoding
            val imgResp = AndroidEmbedSubresourceProxyRouter.intercept("$origin/assets/icon.png")
            assertNotNull(imgResp)
            assertEquals(200, imgResp!!.statusCode)
            assertEquals("image/png", imgResp.mimeType)
            assertNull(imgResp.encoding)
            assertArrayEquals(pngBytes, imgResp.data.readBytes())
            assertEquals(2, fetchCount.get())

            // 4. Traversal, hidden files, and disallowed extensions are blocked with 403 & zero RPCs
            for (blocked in listOf("/%2e%2e/secret.js", "/%252e%252e/a.js", "/.env", "/cert.pem", "/nested.html")) {
                val resp = AndroidEmbedSubresourceProxyRouter.intercept("$origin$blocked")
                assertNotNull("Expected 403 for $blocked", resp)
                assertEquals("Expected 403 for $blocked", 403, resp!!.statusCode)
            }
            assertEquals(2, fetchCount.get())

            // 5. Missing file returns 404
            val missing = AndroidEmbedSubresourceProxyRouter.intercept("$origin/missing.js")
            assertNotNull(missing)
            assertEquals(404, missing!!.statusCode)

            // 6. Unrelated external URL is NOT intercepted (returns null)
            assertNull(AndroidEmbedSubresourceProxyRouter.intercept("https://example.com/styles.css"))
        } finally {
            AndroidEmbedSubresourceProxyRouter.unregisterSession(registered.token)
        }

        // 7. After revocation, even the entry URL returns 403
        val revokedResp = AndroidEmbedSubresourceProxyRouter.intercept(registered.entryUrl)
        assertNotNull(revokedResp)
        assertEquals(403, revokedResp!!.statusCode)
    }

    @Test
    fun enforcesTruncatedPayloadLimitAndSessionFileQuota() {
        val jail = EmbedSubresourceProxyPolicy.deriveJail("file:///Users/alice/rpg/index.html")!!
        val registered = AndroidEmbedSubresourceProxyRouter.registerSession(
            wrappedHtml = "<html><head></head><body></body></html>",
            jail = jail,
            resolver = { hostUri ->
                if (hostUri.endsWith("/huge.js")) {
                    ResolvedEmbedResource(
                        uri = hostUri,
                        mimeType = "application/javascript",
                        textContent = "console.log(1);",
                        binaryData = "console.log(1);".toByteArray(),
                        source = EmbedResourceSource.REMOTE_HOST,
                        isTruncated = true,
                        nextByteOffset = 2_097_152L,
                    )
                } else {
                    ResolvedEmbedResource(
                        uri = hostUri,
                        mimeType = "application/javascript",
                        textContent = "1;",
                        binaryData = "1;".toByteArray(),
                        source = EmbedResourceSource.REMOTE_HOST,
                    )
                }
            },
        )
        try {
            val origin = "https://${registered.token}${EmbedSubresourceProxyPolicy.ANDROID_VIRTUAL_HOST_SUFFIX}"

            val truncated = AndroidEmbedSubresourceProxyRouter.intercept("$origin/huge.js")
            assertEquals(413, truncated!!.statusCode)

            // Exhaust the 64-file quota (huge.js already consumed 1 unique path)
            for (i in 1 until EmbedSubresourceProxyPolicy.MAX_SUBRESOURCES_PER_SESSION) {
                val r = AndroidEmbedSubresourceProxyRouter.intercept("$origin/chunk$i.js")
                assertEquals(200, r!!.statusCode)
            }
            val overQuota = AndroidEmbedSubresourceProxyRouter.intercept("$origin/overflow.js")
            assertEquals(429, overQuota!!.statusCode)
        } finally {
            AndroidEmbedSubresourceProxyRouter.unregisterSession(registered.token)
        }
    }
}
