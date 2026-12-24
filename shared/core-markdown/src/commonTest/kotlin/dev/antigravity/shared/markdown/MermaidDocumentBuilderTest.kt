package dev.antigravity.shared.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MermaidDocumentBuilderTest {

    @Test
    fun inspectDetectsFlowchartSubgraphsAndHorizontalDirection() {
        val source = """
            %%{init: {"theme": "base"}}%%
            flowchart LR
              subgraph G1["Dynamic Callback Routing"]
                A["1. Initial Payment (/pay/order)"] -->|"notify_url"| B["/api/v1/billing/pay-notify"]
              end
              subgraph G2["Cancellation Paths"]
                C["Cancel in App"] --> D["Sync Cancel"]
              end
        """.trimIndent()

        val meta = MermaidDocumentBuilder.inspect(source)
        assertEquals(MermaidDiagramKind.FLOWCHART, meta.kind)
        assertEquals(2, meta.subgraphCount)
        assertTrue(meta.isHorizontalFlow)
        assertEquals("流程图 · 2 分组", meta.compactBadge(isChinese = true))
        assertEquals("Flowchart · 2 groups", meta.compactBadge(isChinese = false))
    }

    @Test
    fun inspectHandlesYamlFrontmatterAndOtherDiagramKinds() {
        val sequenceSource = """
            ---
            title: Auth Handshake
            ---
            sequenceDiagram
              Client->>Server: Request Token
              Server-->>Client: 200 OK
        """.trimIndent()

        val meta = MermaidDocumentBuilder.inspect(sequenceSource)
        assertEquals(MermaidDiagramKind.SEQUENCE, meta.kind)
        assertEquals(0, meta.subgraphCount)
        assertFalse(meta.isHorizontalFlow)
        assertEquals("时序图", meta.compactBadge(isChinese = true))
    }

    @Test
    fun computeInlineMetricsEnablesHorizontalScrollForWideFlowchartWhilePreservingReadability() {
        // Wide desktop flowchart (~860x350) on a 358pt mobile card
        val metrics = MermaidDocumentBuilder.computeInlineMetrics(
            naturalWidth = 860.0,
            naturalHeight = 350.0,
            viewportWidth = 358.0,
        )
        assertTrue(metrics.isHorizontallyScrollable)
        assertTrue(metrics.scale >= 0.75, "Wide diagram must preserve readable scale, got ${metrics.scale}")
        assertTrue(metrics.displayWidth > 600)
        assertTrue(metrics.containerHeight in 260..360)
    }

    @Test
    fun computeInlineMetricsCentersNarrowDiagramWithoutHorizontalScroll() {
        val metrics = MermaidDocumentBuilder.computeInlineMetrics(
            naturalWidth = 280.0,
            naturalHeight = 140.0,
            viewportWidth = 358.0,
        )
        assertFalse(metrics.isHorizontallyScrollable)
        assertEquals(1.0, metrics.scale)
        assertEquals(280, metrics.displayWidth)
        assertTrue(metrics.containerHeight >= 148)
    }

    @Test
    fun buildHtmlDocumentEnforcesStrictSecurityAndEscapesScriptBreakout() {
        val adversarial = "flowchart LR\n  A[\"</script><img src=x onerror=alert(1)>\"] --> B[Safe]"
        val html = MermaidDocumentBuilder.buildHtmlDocument(
            source = adversarial,
            isDarkMode = false,
            mode = MermaidRenderMode.INLINE_READABLE_PAN,
            scriptSrc = "mermaid.min.js",
        )
        assertTrue(html.contains("securityLevel: 'strict'"))
        assertTrue(html.contains("<script src=\"mermaid.min.js\"></script>"))
        assertFalse(html.contains("</script><img"))
        assertTrue(html.contains("\\u003C/script\\u003E"))
        assertTrue(html.contains("wrappingWidth: 240"))
        assertTrue(html.contains("useMaxWidth: false"))
    }

    @Test
    fun buildFullscreenHtmlUsesUnifiedPinchZoomWithoutLeftEdgeClipping() {
        val html = MermaidDocumentBuilder.buildHtmlDocument(
            source = "flowchart LR\n  A --> B --> C --> D --> E",
            isDarkMode = true,
            mode = MermaidRenderMode.FULLSCREEN_INTERACTIVE,
        )
        assertTrue(html.contains("user-scalable=no"))
        assertTrue(html.contains("width: max-content"))
        assertTrue(html.contains("finishPinchIfNeeded"))
        assertTrue(html.contains("window.scrollBy"))
    }

    @Test
    fun buildHtmlDocumentLetsThePageScrollAndShowsWholeArrowLabels() {
        for (mode in MermaidRenderMode.entries) {
            val html = MermaidDocumentBuilder.buildHtmlDocument(source = "flowchart LR\n  A -->|yes| B", isDarkMode = false, mode = mode)
            val css = html.substringAfter("<style>").substringBefore("</style>")
            // The script follows the page's scrolling, so the body must not scroll by itself.
            assertFalse(css.substringAfter("html, body {").substringBefore("}").contains("overflow"))
            assertTrue(css.substringAfter("    html {").substringBefore("}").contains("overflow-x: auto"))
            // In the conversation nothing is left to scroll below the card, or it would take the drags.
            assertEquals(
                mode == MermaidRenderMode.INLINE_READABLE_PAN,
                css.substringAfter("    body {").substringBefore("}").contains("height: 100vh; overflow-y: clip;")
            )
            assertTrue(css.substringAfter(".edgeLabel foreignObject {").substringBefore("}").contains("overflow: visible"))
            assertTrue(css.substringAfter("span.edgeLabel {").substringBefore("}").contains("display: inline-block"))
        }
    }
}
