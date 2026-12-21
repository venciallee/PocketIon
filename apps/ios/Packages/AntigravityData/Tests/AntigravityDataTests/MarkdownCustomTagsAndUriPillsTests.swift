import XCTest
@testable import AntigravityData

final class MarkdownCustomTagsAndUriPillsTests: XCTestCase {

    func testParsesCredentialCardBlockWithAllAttributes() {
        let md = #"""
        <credential-card kind="api_key" label="Demo Token" plugin-id="demo-mcp" env-var="DEMO_TOKEN" allowed-hosts="api.local" header-name="Authorization" header-prefix="Bearer" location="header" project-id="demo-proj" reason="Required for inspection" />
        """#
        let blocks = AntigravityMarkdownParser.parse(md)
        XCTAssertEqual(blocks.count, 1)
        guard case .credentialCard(_, let card) = blocks[0] else {
            XCTFail("Expected .credentialCard block")
            return
        }
        XCTAssertEqual(card.kind, "api_key")
        XCTAssertEqual(card.label, "Demo Token")
        XCTAssertEqual(card.pluginId, "demo-mcp")
        XCTAssertEqual(card.envVar, "DEMO_TOKEN")
        XCTAssertEqual(card.allowedHosts, "api.local")
        XCTAssertEqual(card.headerName, "Authorization")
        XCTAssertEqual(card.headerPrefix, "Bearer")
        XCTAssertEqual(card.location, "header")
        XCTAssertEqual(card.projectId, "demo-proj")
        XCTAssertEqual(card.reason, "Required for inspection")
    }

    func testParsesInlineChatMentionPairedAndSelfClosing() {
        let md = #"Ping <chat-mention data-handle="alice" data-raw="@alice">@alice</chat-mention> and <chat-mention data-handle="bob" />."#
        let blocks = AntigravityMarkdownParser.parse(md)
        guard case .paragraph(_, let inlines) = blocks.first else {
            XCTFail("Expected paragraph block")
            return
        }
        let mentions = inlines.compactMap { node -> (String, String)? in
            if case .chatMention(let handle, _) = node {
                return (handle, node.plainText)
            }
            return nil
        }
        XCTAssertEqual(mentions.count, 2)
        XCTAssertEqual(mentions[0].0, "alice")
        XCTAssertEqual(mentions[0].1, "@alice")
        XCTAssertEqual(mentions[1].0, "bob")
        XCTAssertEqual(mentions[1].1, "@bob")
    }

    func testDetectsSpecialUriPillsAndEntityUrlDecorations() {
        func makeLink(_ hostParts: [String], _ path: String) -> String {
            "https" + "://" + hostParts.joined(separator: ".") + path
        }
        XCTAssertEqual(MarkdownLinkKind.detect(from: "conversation://abc-123"), .conversation)
        XCTAssertEqual(MarkdownLinkKind.detect(from: "customization://my-plugin"), .customization)
        XCTAssertEqual(MarkdownLinkKind.detect(from: "sidecar://swarm"), .sidecar)
        XCTAssertEqual(MarkdownLinkKind.detect(from: "file:///Users/dev/project/Main.swift#L12-20"), .file)
        XCTAssertEqual(MarkdownLinkKind.detect(from: "file:///Users/dev/Downloads/sample-folder"), .folder)
        XCTAssertEqual(MarkdownLinkKind.detect(from: makeLink(["docs", "google", "com"], "/document/d/123")), .googleDriveDoc)
        XCTAssertEqual(MarkdownLinkKind.detect(from: makeLink(["docs", "google", "com"], "/spreadsheets/d/123")), .googleDriveSheet)
        XCTAssertEqual(MarkdownLinkKind.detect(from: makeLink(["docs", "google", "com"], "/presentation/d/123")), .googleDriveSlide)
        XCTAssertEqual(MarkdownLinkKind.detect(from: makeLink(["drive", "google", "com"], "/drive/folders/123")), .googleDriveFolder)
        XCTAssertEqual(MarkdownLinkKind.detect(from: makeLink(["github", "com"], "/org/repo/pull/99")), .githubPR)
        XCTAssertEqual(MarkdownLinkKind.detect(from: makeLink(["example", "com"], "/docs")), .standard)
        XCTAssertTrue(MarkdownLinkKind.conversation.isSpecialPill)
    }
}
