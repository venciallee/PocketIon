import Foundation
import XCTest
@testable import AntigravityData

final class EmbedSubresourceProxyPolicyTests: XCTestCase {
    func testDerivesStandardDirectoryJailAndResolvesSiblingAssets() throws {
        let jail = try XCTUnwrap(
            EmbedSubresourceProxyPolicy.deriveJail(entrySourceURI: "file:///Users/alice/rpg-demo/index.html")
        )
        XCTAssertEqual(jail.jailRoot, "/Users/alice/rpg-demo")
        XCTAssertEqual(jail.entryRelativeDir, "")
        XCTAssertEqual(jail.entryFileName, "index.html")
        XCTAssertEqual(EmbedSubresourceProxyPolicy.buildEntryPath(jail: jail), "/index.html")

        let css = EmbedSubresourceProxyPolicy.resolveRequest(jail: jail, rawRequestPath: "/styles.css?v=42#top")
        XCTAssertEqual(
            css,
            .allowed(
                hostURI: "file:///Users/alice/rpg-demo/styles.css",
                hostPath: "/Users/alice/rpg-demo/styles.css",
                relativePath: "styles.css",
                mimeType: "text/css; charset=utf-8",
                isText: true
            )
        )

        let img = EmbedSubresourceProxyPolicy.resolveRequest(jail: jail, rawRequestPath: "/assets/sword%20icon.png")
        XCTAssertEqual(
            img,
            .allowed(
                hostURI: "file:///Users/alice/rpg-demo/assets/sword icon.png",
                hostPath: "/Users/alice/rpg-demo/assets/sword icon.png",
                relativePath: "assets/sword icon.png",
                mimeType: "image/png",
                isText: false
            )
        )

        let font = EmbedSubresourceProxyPolicy.resolveRequest(jail: jail, rawRequestPath: "/fonts/rune.woff2")
        XCTAssertEqual(
            font,
            .allowed(
                hostURI: "file:///Users/alice/rpg-demo/fonts/rune.woff2",
                hostPath: "/Users/alice/rpg-demo/fonts/rune.woff2",
                relativePath: "fonts/rune.woff2",
                mimeType: "font/woff2",
                isText: false
            )
        )
    }

    func testWidensDesignPreviewsJailByExactlyOneLevel() throws {
        let jail = try XCTUnwrap(
            EmbedSubresourceProxyPolicy.deriveJail(
                entrySourceURI: "file:///Users/alice/demo/.design/previews/01-dark-rpg.html"
            )
        )
        XCTAssertEqual(jail.jailRoot, "/Users/alice/demo/.design")
        XCTAssertEqual(jail.entryRelativeDir, "previews")
        XCTAssertEqual(jail.entryFileName, "01-dark-rpg.html")
        XCTAssertEqual(EmbedSubresourceProxyPolicy.buildEntryPath(jail: jail), "/previews/01-dark-rpg.html")

        let tokens = EmbedSubresourceProxyPolicy.resolveRequest(jail: jail, rawRequestPath: "/tokens.css")
        XCTAssertEqual(
            tokens,
            .allowed(
                hostURI: "file:///Users/alice/demo/.design/tokens.css",
                hostPath: "/Users/alice/demo/.design/tokens.css",
                relativePath: "tokens.css",
                mimeType: "text/css; charset=utf-8",
                isText: true
            )
        )
    }

    func testRejectsNonHostAndRootEntryURIs() {
        XCTAssertNil(EmbedSubresourceProxyPolicy.deriveJail(entrySourceURI: nil))
        XCTAssertNil(EmbedSubresourceProxyPolicy.deriveJail(entrySourceURI: ""))
        XCTAssertNil(EmbedSubresourceProxyPolicy.deriveJail(entrySourceURI: "data:text/html,<h1>Hi</h1>"))
        XCTAssertNil(EmbedSubresourceProxyPolicy.deriveJail(entrySourceURI: "https://example.com/index.html"))
        XCTAssertNil(EmbedSubresourceProxyPolicy.deriveJail(entrySourceURI: "/index.html"))
        XCTAssertNil(EmbedSubresourceProxyPolicy.deriveJail(entrySourceURI: "C:/index.html"))
        XCTAssertNil(EmbedSubresourceProxyPolicy.deriveJail(entrySourceURI: "/Users/alice/../etc/index.html"))
    }

    func testBlocksPathTraversalHiddenFilesAndDisallowedExtensions() throws {
        let jail = try XCTUnwrap(
            EmbedSubresourceProxyPolicy.deriveJail(entrySourceURI: "/Users/alice/rpg/index.html")
        )

        let traversalCases = [
            "/../secret.js",
            "/assets/../../secret.js",
            "/%2e%2e/secret.js",
            "/%252e%252e/secret.js",
            "/..%2fsecret.js",
            "/./app.js",
        ]
        for path in traversalCases {
            let res = EmbedSubresourceProxyPolicy.resolveRequest(jail: jail, rawRequestPath: path)
            guard case let .blocked(_, status) = res else {
                XCTFail("Expected block for \(path)")
                continue
            }
            XCTAssertEqual(status, 403, "Expected 403 for \(path)")
        }

        let hiddenCases = ["/.env", "/.git/config", "/.ssh/id_rsa", "/assets/.DS_Store"]
        for path in hiddenCases {
            XCTAssertEqual(
                EmbedSubresourceProxyPolicy.resolveRequest(jail: jail, rawRequestPath: path),
                .blocked(reason: .hiddenFile, httpStatus: 403)
            )
        }

        let disallowedExtCases = [
            "/server.key",
            "/cert.pem",
            "/notes.md",
            "/nested.html",
            "/db.sqlite",
            "/id_rsa",
            "/run.sh",
        ]
        for path in disallowedExtCases {
            XCTAssertEqual(
                EmbedSubresourceProxyPolicy.resolveRequest(jail: jail, rawRequestPath: path),
                .blocked(reason: .disallowedExtension, httpStatus: 403)
            )
        }
    }

    func testNavigationPolicyAllowsValidVirtualOriginsAndBlocksSpoofedSchemes() {
        let sessionId = String(repeating: "a", count: 32)
        XCTAssertEqual(
            CloudRelaySignInUXPolicy.decideSandboxedEmbedNavigation(
                url: URL(string: "pocketion-embed://\(sessionId)/index.html"),
                isMainFrame: true,
                isUserLinkTap: false,
                allowedRemoteURL: nil
            ),
            .allowInWebView
        )
        XCTAssertEqual(
            CloudRelaySignInUXPolicy.decideSandboxedEmbedNavigation(
                url: URL(string: "https://\(sessionId).embed.pocketion.invalid/index.html"),
                isMainFrame: true,
                isUserLinkTap: false,
                allowedRemoteURL: nil
            ),
            .allowInWebView
        )
        XCTAssertEqual(
            CloudRelaySignInUXPolicy.decideSandboxedEmbedNavigation(
                url: URL(string: "pocketion-embed://short/index.html"),
                isMainFrame: true,
                isUserLinkTap: true,
                allowedRemoteURL: nil
            ),
            .block
        )
    }

    func testSandboxCSPLocksExfiltrationChannels() {
        let origin = "pocketion-embed://0123456789abcdef0123456789abcdef"
        let csp = EmbedSubresourceProxyPolicy.buildSandboxCSP(virtualOrigin: origin)
        XCTAssertTrue(csp.contains("connect-src 'self' \(origin) data: blob:"))
        XCTAssertTrue(csp.contains("img-src 'self' \(origin) data: blob:"))
        XCTAssertTrue(csp.contains("base-uri 'none'"))
        XCTAssertTrue(csp.contains("form-action 'none'"))
        XCTAssertTrue(csp.contains("object-src 'none'"))
    }
}
