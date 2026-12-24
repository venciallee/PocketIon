import XCTest
@testable import AntigravityData

final class MermaidDocumentBuilderTests: XCTestCase {
    func testInspectDetectsFlowchartSubgraphsAndHorizontalDirection() {
        let source = """
        %%{init: {"theme": "base"}}%%
        flowchart LR
          subgraph G1["Dynamic Callback Routing"]
            A["1. Initial Payment (/pay/order)"] -->|"notify_url"| B["/api/v1/billing/pay-notify"]
          end
          subgraph G2["Cancellation Paths"]
            C["Cancel in App"] --> D["Sync Cancel"]
          end
        """

        let meta = MermaidDocumentBuilder.inspect(source)
        XCTAssertEqual(meta.kind, .flowchart)
        XCTAssertEqual(meta.subgraphCount, 2)
        XCTAssertTrue(meta.isHorizontalFlow)
        XCTAssertEqual(meta.compactBadge(isChinese: true), "流程图 · 2 分组")
        XCTAssertEqual(meta.compactBadge(isChinese: false), "Flowchart · 2 groups")
    }

    func testInspectHandlesYamlFrontmatterAndSequenceDiagram() {
        let source = """
        ---
        title: Auth Handshake
        ---
        sequenceDiagram
          Client->>Server: Request Token
          Server-->>Client: 200 OK
        """
        let meta = MermaidDocumentBuilder.inspect(source)
        XCTAssertEqual(meta.kind, .sequence)
        XCTAssertEqual(meta.subgraphCount, 0)
        XCTAssertFalse(meta.isHorizontalFlow)
        XCTAssertEqual(meta.compactBadge(isChinese: true), "时序图")
    }

    func testComputeInlineMetricsWideDiagramEnablesHorizontalPan() {
        let metrics = MermaidDocumentBuilder.computeInlineMetrics(
            naturalWidth: 860,
            naturalHeight: 350,
            viewportWidth: 358
        )
        XCTAssertTrue(metrics.isHorizontallyScrollable)
        XCTAssertGreaterThanOrEqual(metrics.scale, 0.75)
        XCTAssertGreaterThan(metrics.displayWidth, 600)
        XCTAssertGreaterThanOrEqual(metrics.containerHeight, 260)
        XCTAssertLessThanOrEqual(metrics.containerHeight, 360)
    }

    func testComputeInlineMetricsNarrowDiagramFitsCentered() {
        let metrics = MermaidDocumentBuilder.computeInlineMetrics(
            naturalWidth: 280,
            naturalHeight: 140,
            viewportWidth: 358
        )
        XCTAssertFalse(metrics.isHorizontallyScrollable)
        XCTAssertEqual(metrics.scale, 1.0)
        XCTAssertEqual(metrics.displayWidth, 280)
        XCTAssertGreaterThanOrEqual(metrics.containerHeight, 148)
    }

    func testBuildHtmlDocumentEnforcesStrictSecurityAndEscapesScriptBreakout() {
        let adversarial = "flowchart LR\n  A[\"</script><img src=x onerror=alert(1)>\"] --> B[Safe]"
        let html = MermaidDocumentBuilder.buildHtmlDocument(
            source: adversarial,
            isDarkMode: false,
            mode: .inlineReadablePan
        )
        XCTAssertTrue(html.contains("securityLevel: 'strict'"))
        XCTAssertFalse(html.contains("</script><img"))
        XCTAssertTrue(html.contains("\\u003C/script\\u003E"))
        XCTAssertTrue(html.contains("wrappingWidth: 240"))
        XCTAssertTrue(html.contains("useMaxWidth: false"))
    }

    func testBuildFullscreenHtmlUsesUnifiedPinchZoomWithoutLeftEdgeClipping() {
        let html = MermaidDocumentBuilder.buildHtmlDocument(
            source: "flowchart LR\n  A --> B --> C --> D --> E",
            isDarkMode: true,
            mode: .fullscreenInteractive
        )
        XCTAssertTrue(html.contains("user-scalable=no"))
        XCTAssertTrue(html.contains("width: max-content"))
        XCTAssertTrue(html.contains("finishPinchIfNeeded"))
        XCTAssertTrue(html.contains("window.scrollBy"))
    }

    func testBuildHtmlDocumentLetsThePageScrollAndShowsWholeArrowLabels() {
        for mode in [MermaidRenderMode.inlineReadablePan, .fullscreenInteractive] {
            let html = MermaidDocumentBuilder.buildHtmlDocument(
                source: "flowchart LR\n  A -->|yes| B",
                isDarkMode: false,
                mode: mode
            )
            func rule(_ selector: String) -> String {
                guard let start = html.range(of: selector + " {"),
                      let end = html[start.upperBound...].firstIndex(of: "}") else { return "" }
                return String(html[start.upperBound..<end])
            }
            // The script follows the page's scrolling, so the body must not scroll by itself.
            XCTAssertFalse(rule("html, body").contains("overflow"))
            XCTAssertTrue(rule("\n    html").contains("overflow-x: auto"))
            // In the conversation nothing is left to scroll below the card, or it would take the drags.
            XCTAssertEqual(rule("\n    body").contains("height: 100vh; overflow-y: clip;"), mode == .inlineReadablePan)
            XCTAssertTrue(rule(".edgeLabel foreignObject").contains("overflow: visible"))
            XCTAssertTrue(rule("span.edgeLabel").contains("display: inline-block"))
        }
    }
}
