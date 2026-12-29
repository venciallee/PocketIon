import XCTest
@testable import AntigravityData

final class EmbedHtmlWrapperTests: XCTestCase {

    func testFullScreenWrapAvoidsNestedOverflowTrapAndResizeObserver() {
        let raw = """
        <!doctype html>
        <html lang="zh">
        <head>
          <meta charset="utf-8">
          <style>html, body { height: 100%; overflow: hidden; }</style>
        </head>
        <body><div class="phone" style="width:410px;height:852px">Mockup</div></body>
        </html>
        """

        let wrapped = EmbedHtmlWrapper.wrapHTML(raw, isDarkMode: false, scaleToFitWidth: false)

        XCTAssertTrue(wrapped.hasPrefix("<!doctype html>"))
        XCTAssertTrue(wrapped.contains("viewport-fit=cover"))
        XCTAssertTrue(wrapped.contains("minimum-scale=0.25"))
        XCTAssertTrue(wrapped.contains("maximum-scale=5.0"))
        XCTAssertTrue(wrapped.contains(":where(body)"))
        XCTAssertTrue(wrapped.contains("__agyFullScreenAdaptInstalled"))
        XCTAssertFalse(wrapped.contains("overflow-x: auto"))
        XCTAssertFalse(wrapped.contains("ResizeObserver"))
        XCTAssertFalse(wrapped.contains("svg, img, canvas { max-width: 100%; height: auto; }"))
    }

    func testFullScreenWrapDoesNotDuplicateExistingViewportMetaAndPreservesDoctypeWithHeadAttributes() {
        let raw = """
        <!doctype html>
        <html>
        <head lang="en">
          <meta name="viewport" content="width=device-width, initial-scale=1.0">
        </head>
        <body><p>Hello</p></body>
        </html>
        """

        let wrapped = EmbedHtmlWrapper.wrapHTML(raw, isDarkMode: true, scaleToFitWidth: false)
        let regex = try! NSRegularExpression(pattern: #"<meta\b[^>]*name\s*=\s*["']?viewport["']?"#, options: [.caseInsensitive])
        let range = NSRange(wrapped.startIndex..<wrapped.endIndex, in: wrapped)
        let matches = regex.matches(in: wrapped, options: [], range: range)

        XCTAssertTrue(wrapped.hasPrefix("<!doctype html>"), "head with attributes must not trigger quirks mode")
        XCTAssertEqual(matches.count, 1, "must not inject a duplicate viewport meta tag")
    }

    func testWrapHtmlWithoutHeadPreservesDoctype() {
        let raw = "<!DOCTYPE html><html lang=\"zh\"><body><p>No head</p></body></html>"
        let wrapped = EmbedHtmlWrapper.wrapHTML(raw, isDarkMode: false, scaleToFitWidth: false)

        XCTAssertTrue(wrapped.hasPrefix("<!DOCTYPE html><html lang=\"zh\">\n<head>"))
        XCTAssertTrue(wrapped.contains("</head>\n<body><p>No head</p></body>"))
    }

    func testInlineCardWrapKeepsFitToWidthAndRafCoalescedBridge() {
        let wrapped = EmbedHtmlWrapper.wrapHTML("<div>Card</div>", isDarkMode: false, scaleToFitWidth: true)

        XCTAssertTrue(wrapped.contains("overflow-x: hidden"))
        XCTAssertTrue(wrapped.contains("var fitToWidth = true;"))
        XCTAssertTrue(wrapped.contains("requestAnimationFrame"))
        XCTAssertTrue(wrapped.contains("window.webkit.messageHandlers.embedHeight"))
        XCTAssertEqual(wrapped, EmbedHtmlWrapper.wrapHTML(wrapped, isDarkMode: true, scaleToFitWidth: false))
    }

    func testContentFingerprintDetectsEditsAcrossLargePayloads() {
        XCTAssertEqual(EmbedHtmlWrapper.contentFingerprint(nil), "null")
        let base = String(repeating: "a", count: 20_000)
        let startEdit = "b" + String(base.dropFirst())
        let midIdx = base.index(base.startIndex, offsetBy: 10_000)
        let midEdit = String(base[..<midIdx]) + "c" + String(base[base.index(after: midIdx)...])
        let endEdit = String(base.dropLast()) + "d"

        let fpBase = EmbedHtmlWrapper.contentFingerprint(base)
        XCTAssertEqual(fpBase, EmbedHtmlWrapper.contentFingerprint(base))
        XCTAssertNotEqual(fpBase, EmbedHtmlWrapper.contentFingerprint(startEdit))
        XCTAssertNotEqual(fpBase, EmbedHtmlWrapper.contentFingerprint(midEdit))
        XCTAssertNotEqual(fpBase, EmbedHtmlWrapper.contentFingerprint(endEdit))
    }
}
