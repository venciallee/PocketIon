package dev.antigravity.android

import dev.antigravity.android.core.ui.components.AndroidEmbedHtmlWrapper
import dev.antigravity.android.core.ui.components.AndroidInlineEmbedHeightCache
import dev.antigravity.shared.markdown.InlineEmbedSizingPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InlineHtmlEmbedHeightUnitTest {

    @After
    fun tearDown() {
        AndroidInlineEmbedHeightCache.clearAll()
    }

    @Test
    fun inlineEmbedHeightCache_boundsClampsAndClears() {
        AndroidInlineEmbedHeightCache.clearAll()

        AndroidInlineEmbedHeightCache.setHeight("embed|tiny", 20)
        assertNull(AndroidInlineEmbedHeightCache.height("embed|tiny"))

        AndroidInlineEmbedHeightCache.setHeight("embed|normal", 285)
        assertEquals(285, AndroidInlineEmbedHeightCache.height("embed|normal"))

        AndroidInlineEmbedHeightCache.setHeight("embed|huge", 99_999)
        assertEquals(
            InlineEmbedSizingPolicy.MAX_MEASURED_CONTENT_HEIGHT,
            AndroidInlineEmbedHeightCache.height("embed|huge"),
        )

        for (i in 0 until 150) {
            AndroidInlineEmbedHeightCache.setHeight("embed|item-$i", 200 + i)
        }
        assertNull(AndroidInlineEmbedHeightCache.height("embed|normal"))
        assertEquals(349, AndroidInlineEmbedHeightCache.height("embed|item-149"))

        AndroidInlineEmbedHeightCache.clearAll()
        assertNull(AndroidInlineEmbedHeightCache.height("embed|item-149"))
    }

    @Test
    fun androidEmbedHtmlWrapper_injectsLayoutBridgeAndOverflowMode() {
        val inlineWrapped = AndroidEmbedHtmlWrapper.wrapHtml(
            rawHtml = "<div>Hello</div>",
            isDarkMode = false,
            scaleToFitWidth = true,
        )
        assertTrue(inlineWrapped.contains("overflow-x: hidden"))
        assertTrue(inlineWrapped.contains("__agyEmbedBridge"))
        assertTrue(inlineWrapped.contains("measureContentSize"))
        assertTrue(inlineWrapped.contains("var fitToWidth = true;"))

        // Idempotent when already wrapped
        assertEquals(inlineWrapped, AndroidEmbedHtmlWrapper.wrapHtml(inlineWrapped, isDarkMode = true, scaleToFitWidth = false))

        val fullscreenWrapped = AndroidEmbedHtmlWrapper.wrapSvg(
            rawSvg = "<svg width=\"100\" height=\"80\"></svg>",
            isDarkMode = true,
            scaleToFitWidth = false,
        )
        assertTrue(fullscreenWrapped.contains("__agyFullScreenAdaptInstalled"))
        assertTrue(fullscreenWrapped.contains("viewport-fit=cover"))
        assertTrue(!fullscreenWrapped.contains("overflow-x: auto"))
        assertTrue(!fullscreenWrapped.contains("ResizeObserver"))
    }
}
