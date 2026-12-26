import XCTest
@testable import AntigravityData

final class DesignCanvasArtifactDetectionTests: XCTestCase {
    func testDetectsDesignWorkspacePathsAndStripsFileScheme() {
        let detected = DesignCanvasArtifactDetectorSwift.detect(
            path: "file:///workspace/acme-mobile/.design/project.json?rev=2#board-1",
            title: nil
        )
        XCTAssertNotNil(detected)
        XCTAssertEqual(detected?.kind, .designWorkspace)
        XCTAssertEqual(detected?.workspaceRoot, "/workspace/acme-mobile")
        XCTAssertEqual(detected?.entryPath, "/workspace/acme-mobile/.design/project.json")
        XCTAssertEqual(detected?.thumbnailPath, "/workspace/acme-mobile/.design/snapshots/contact-sheet.jpg")
    }

    func testDetectsClaudeCanvasAndStandaloneCanvasExports() {
        let claude = DesignCanvasArtifactDetectorSwift.detect(
            path: "/workspace/acme/.design/exports/claude-canvas-acme.html"
        )
        XCTAssertEqual(claude?.kind, .claudeCanvasHtml)
        XCTAssertEqual(claude?.workspaceRoot, "/workspace/acme")

        let standalone = DesignCanvasArtifactDetectorSwift.detect(
            path: "/workspace/acme/dist/canvas.html",
            title: "Acme Design System"
        )
        XCTAssertEqual(standalone?.kind, .standaloneCanvasHtml)
        XCTAssertEqual(standalone?.title, "Acme Design System")
    }

    func testDetectsHtmlByContentMarkerWithoutFalsePositives() {
        let marked = DesignCanvasArtifactDetectorSwift.detect(
            path: "/workspace/acme/preview.html",
            contentHint: "<section data-agy-board=\"01-home\">Hello</section>"
        )
        XCTAssertEqual(marked?.kind, .standaloneCanvasHtml)

        XCTAssertNil(
            DesignCanvasArtifactDetectorSwift.detect(
                path: "/workspace/acme/README.md",
                contentHint: "# Hello"
            )
        )
        XCTAssertNil(
            DesignCanvasArtifactDetectorSwift.detect(
                path: "/workspace/acme/index.html",
                contentHint: "<html><body>Plain webpage</body></html>"
            )
        )
    }

    func testResolveInvocationSafelyEscapesLineSeparatorsAndQuotes() {
        let raw = #"{"requestId":"nb_1","result":{"text":"Line 1\n\"Quote\""}}"# + "\u{2028}\u{2029}"
        let js = DesignCanvasBridgeJavaScript.resolveInvocation(responseJson: raw)
        XCTAssertTrue(js.hasPrefix("window.__AGY_NATIVE_BRIDGE_RESOLVE__ && window.__AGY_NATIVE_BRIDGE_RESOLVE__(\""))
        XCTAssertTrue(js.contains("\\u2028"))
        XCTAssertTrue(js.contains("\\u2029"))
        XCTAssertFalse(js.contains("\n"))
    }
}
