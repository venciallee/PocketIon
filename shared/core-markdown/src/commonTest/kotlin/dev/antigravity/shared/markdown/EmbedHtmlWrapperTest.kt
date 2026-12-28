package dev.antigravity.shared.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class EmbedHtmlWrapperTest {

    @Test
    fun fullScreenWrap_avoidsNestedOverflowTrapAndResizeObserver() {
        val raw = """
            <!doctype html>
            <html lang="zh">
            <head>
              <meta charset="utf-8">
              <style>html, body { height: 100%; overflow: hidden; }</style>
            </head>
            <body><div class="phone" style="width:410px;height:852px">Mockup</div></body>
            </html>
        """.trimIndent()

        val wrapped = EmbedHtmlWrapper.wrapHtml(raw, isDarkMode = false, scaleToFitWidth = false)

        assertTrue(wrapped.startsWith("<!doctype html>"))
        assertTrue(wrapped.contains("viewport-fit=cover"))
        assertTrue(wrapped.contains("minimum-scale=0.25"))
        assertTrue(wrapped.contains("maximum-scale=5.0"))
        assertTrue(wrapped.contains(":where(body)"))
        assertTrue(wrapped.contains("__agyFullScreenAdaptInstalled"))
        assertFalse(wrapped.contains("overflow-x: auto"))
        assertFalse(wrapped.contains("ResizeObserver"))
        assertFalse(wrapped.contains("svg, img, canvas { max-width: 100%; height: auto; }"))
    }

    @Test
    fun fullScreenWrap_doesNotDuplicateExistingViewportMeta() {
        val raw = """
            <!doctype html>
            <html>
            <head lang="en">
              <meta name="viewport" content="width=device-width, initial-scale=1.0">
            </head>
            <body><p>Hello</p></body>
            </html>
        """.trimIndent()

        val wrapped = EmbedHtmlWrapper.wrapHtml(raw, isDarkMode = true, scaleToFitWidth = false)
        val viewportCount = Regex("<meta\\b[^>]*name\\s*=\\s*[\"']?viewport[\"']?", RegexOption.IGNORE_CASE)
            .findAll(wrapped)
            .count()

        assertTrue(wrapped.startsWith("<!doctype html>"), "head with attributes must not trigger quirks mode")
        assertEquals(1, viewportCount, "must not inject a duplicate viewport meta tag")
    }

    @Test
    fun wrapHtml_withoutHeadTag_preservesDoctypeBeforeHtml() {
        val raw = "<!DOCTYPE html><html lang=\"zh\"><body><p>No head</p></body></html>"
        val wrapped = EmbedHtmlWrapper.wrapHtml(raw, isDarkMode = false, scaleToFitWidth = false)

        assertTrue(wrapped.startsWith("<!DOCTYPE html><html lang=\"zh\">\n<head>"))
        assertTrue(wrapped.contains("</head>\n<body><p>No head</p></body>"))
    }

    @Test
    fun inlineCardWrap_keepsFitToWidthAndRafCoalescedBridge() {
        val wrapped = EmbedHtmlWrapper.wrapHtml(
            rawHtml = "<div>Card</div>",
            isDarkMode = false,
            scaleToFitWidth = true,
            platform = EmbedHtmlWrapper.Platform.ANDROID,
        )

        assertTrue(wrapped.contains("overflow-x: hidden"))
        assertTrue(wrapped.contains("var fitToWidth = true;"))
        assertTrue(wrapped.contains("requestAnimationFrame"))
        assertTrue(wrapped.contains("__agyEmbedBridge"))
        assertEquals(wrapped, EmbedHtmlWrapper.wrapHtml(wrapped, isDarkMode = true, scaleToFitWidth = false))
    }

    @Test
    fun contentFingerprint_detectsEditsAcrossLargePayloads() {
        assertEquals("null", EmbedHtmlWrapper.contentFingerprint(null))
        val base = "a".repeat(20_000)
        val startEdit = "b" + base.drop(1)
        val midEdit = base.substring(0, 10_000) + "c" + base.substring(10_001)
        val endEdit = base.dropLast(1) + "d"

        val fpBase = EmbedHtmlWrapper.contentFingerprint(base)
        assertEquals(fpBase, EmbedHtmlWrapper.contentFingerprint(base))
        assertNotEquals(fpBase, EmbedHtmlWrapper.contentFingerprint(startEdit))
        assertNotEquals(fpBase, EmbedHtmlWrapper.contentFingerprint(midEdit))
        assertNotEquals(fpBase, EmbedHtmlWrapper.contentFingerprint(endEdit))
    }
}
