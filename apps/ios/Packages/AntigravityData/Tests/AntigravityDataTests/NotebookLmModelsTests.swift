import XCTest
@testable import AntigravityData

final class NotebookLmModelsTests: XCTestCase {

    func testArtifactClassifierCoversEveryPocketIonKind() {
        func snap(_ path: String, kind: ArtifactKind = .unsupportedAsset, content: String = "") -> ArtifactSnapshot {
            ArtifactSnapshot(
                artifactPath: path,
                title: (path as NSString).lastPathComponent,
                summary: "",
                kind: kind,
                content: content
            )
        }

        let md = NotebookLmArtifactClassifier.classify(snap("/brain/kv-cache.md", kind: .walkthrough, content: "# KV"))
        XCTAssertEqual(md.disposition, .markdownText)
        XCTAssertTrue(md.defaultSelected)
        XCTAssertEqual(md.subtitle(.english, markdownImageMode: .mergedIntoNote), "Merged into note")
        XCTAssertEqual(md.subtitle(.english, markdownImageMode: .separateSource), "Separate source")
        XCTAssertEqual(md.subtitle(.zhHans, markdownImageMode: .mergedIntoNote), "合并入笔记")

        let pdf = NotebookLmArtifactClassifier.classify(snap("/brain/survey.pdf", kind: .pdfDocument), sizeBytes: 1_468_006)
        XCTAssertEqual(pdf.disposition, .directDocument)
        XCTAssertFalse(pdf.defaultSelected)
        XCTAssertEqual(pdf.subtitle(.english, markdownImageMode: .mergedIntoNote), "PDF · 1.4 MB")

        let html = NotebookLmArtifactClassifier.classify(snap("/brain/latency.html", kind: .generativeUIHTML))
        XCTAssertEqual(html.disposition, .convertHtmlToPdf)
        XCTAssertTrue(html.defaultSelected)
        XCTAssertEqual(html.subtitle(.english, markdownImageMode: .mergedIntoNote), "HTML · Converts to PDF")

        let svg = NotebookLmArtifactClassifier.classify(snap("/brain/flow.svg"))
        XCTAssertEqual(svg.disposition, .convertSvgToPng)
        XCTAssertEqual(svg.subtitle(.english, markdownImageMode: .mergedIntoNote), "SVG · Converts to PNG")

        let video = NotebookLmArtifactClassifier.classify(snap("/brain/demo.mp4", kind: .videoAsset))
        XCTAssertEqual(video.disposition, .unsupportedVideo)
        XCTAssertFalse(video.isSelectable)

        let xlsx = NotebookLmArtifactClassifier.classify(snap("/brain/results.xlsx"))
        XCTAssertEqual(xlsx.disposition, .unsupportedFormat)
        XCTAssertFalse(xlsx.isSelectable)

        let localBookmark = NotebookLmArtifactClassifier.classify(
            snap("/brain/local.url.json", kind: .urlBookmark, content: #"{"title":"Local","url":"http://localhost:5173"}"#)
        )
        XCTAssertEqual(localBookmark.disposition, .unsupportedLink)
        XCTAssertFalse(localBookmark.isSelectable)

        let huge = NotebookLmArtifactClassifier.classify(snap("/brain/traces.pdf", kind: .pdfDocument), sizeBytes: 250_000_000)
        XCTAssertEqual(huge.disposition, .unsupportedOverLimit)
        XCTAssertFalse(huge.isSelectable)

        let env = NotebookLmArtifactClassifier.classify(snap("/brain/.env"))
        XCTAssertEqual(env.disposition, .unsupportedKind)
        XCTAssertFalse(env.isSelectable)
    }

    func testNoteMarkdownRoundTripAndEditorUndoRedo() {
        let md = """
        ## Abstract

        A KV cache keeps keys and values.

        ![Prefill fills the cache once.](architecture.png)

        - [x] Check memory
        """
        let doc = NotebookLmNoteDocument.fromMarkdown(
            title: "[2026-12-30] KV cache: study notes",
            markdown: md,
            figureLookup: ["architecture.png": "/brain/architecture.png"]
        )
        XCTAssertTrue(doc.hasEmbeddedPictures)
        XCTAssertEqual(doc.blocks.count, 4)
        XCTAssertEqual(doc.blocks[2].kind, .figure)
        XCTAssertEqual(doc.blocks[3].kind, .checklist)
        XCTAssertTrue(doc.blocks[3].checked)

        var history = NotebookLmNoteEditorHistory(doc, focusedBlockId: doc.blocks[1].id)
        history = history.turnBlockInto(doc.blocks[1].id, kind: .bulletedList)
        XCTAssertEqual(history.current.blocks[1].kind, .bulletedList)
        XCTAssertTrue(history.canUndo)
        history = history.toggleBoldOnFocusedBlock()
        XCTAssertTrue(history.current.blocks[1].text.hasPrefix("**"))
        history = history.undo()
        XCTAssertFalse(history.current.blocks[1].text.hasPrefix("**"))
        XCTAssertTrue(history.canRedo)
        history = history.redo()
        XCTAssertTrue(history.current.blocks[1].text.hasPrefix("**"))
    }

    func testRedactorQuickCleanAndOAuthHelpers() {
        let raw = "On MacBook Pro ran /Users/alex/work/app.swift with AIzaSyD1234567890abcdefghijk"
        let clean = NotebookLmRedactor.redact(raw, computerNames: ["MacBook Pro"])
        XCTAssertFalse(clean.contains("MacBook Pro"))
        XCTAssertFalse(clean.contains("/Users/alex"))
        XCTAssertFalse(clean.contains("AIzaSy"))
        XCTAssertTrue(clean.contains("app.swift"))

        XCTAssertEqual(
            NotebookLmOAuthProtocol.redirectScheme(forClientId: "123456-abc.apps.googleusercontent.com"),
            "com.googleusercontent.apps.123456-abc"
        )
        XCTAssertEqual(
            NotebookLmOAuthProtocol.redirectUri(forClientId: "123456-abc.apps.googleusercontent.com"),
            "com.googleusercontent.apps.123456-abc:/oauth2redirect"
        )
        XCTAssertEqual(NotebookLmOAuthProtocol.redirectScheme(forClientId: "client-123"), "pocketion")

        let url = NotebookLmOAuthProtocol.buildAuthorizeUrl(
            clientId: "123456-abc.apps.googleusercontent.com",
            codeChallenge: "chal",
            state: "st-1",
            forceSelectAccount: true
        )
        XCTAssertNotNil(url)
        XCTAssertTrue(url!.absoluteString.contains("auth/notebook"))
        XCTAssertTrue(url!.absoluteString.contains("com.googleusercontent.apps.123456-abc"))
        let parsed = NotebookLmOAuthProtocol.parseRedirectCallback(
            URL(string: "com.googleusercontent.apps.123456-abc:/oauth2redirect?code=xyz&state=st-1")!,
            expectedState: "st-1"
        )
        XCTAssertEqual(parsed.code, "xyz")
        XCTAssertNil(parsed.error)
    }
}
