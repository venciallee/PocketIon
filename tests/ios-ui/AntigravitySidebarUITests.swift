import XCTest

/// Pinned in the sidebar is five rows, and nothing important hides behind "9 more".
/// The made-up sidebar has fourteen pinned conversations; Android has the same tests in `AndroidSidebarPinnedTest`.
final class AntigravitySidebarUITests: XCTestCase {
    private let shown = ["token-bucket", "ledger-export", "search-index", "settings-page", "release-notes"]
    private let hidden = ["invoice-rounding", "webhook-retries", "onboarding-copy"]

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
    }

    @MainActor
    func testFourteenPinnedShowFiveAndOpenInPlace() {
        let app = launchSidebar("sidebar-pinned")
        let more = app.buttons["sidebar-pinned-more"]
        XCTAssertTrue(more.waitForExistence(timeout: 10))
        shown.forEach { XCTAssertTrue(row($0, app).exists, "\($0) is one of the five") }
        hidden.forEach { XCTAssertFalse(row($0, app).exists, "\($0) is behind the more row") }
        XCTAssertEqual(more.label, "9 more pinned conversations, 1 needs you, 2 unread")
        XCTAssertTrue(app.buttons["sidebar-section-pinned"].label.contains("14"), "The open title keeps its number")

        more.tap()
        XCTAssertTrue(more.waitForNonExistence(timeout: 4), "The row and its amber 1 go away when it is opened")
        XCTAssertTrue(row("invoice-rounding", app).waitForExistence(timeout: 4))

        let fold = app.buttons["btn-toggle-pinned"]
        fold.tap()
        XCTAssertTrue(row("token-bucket", app).waitForNonExistence(timeout: 4))
        fold.tap()
        XCTAssertTrue(more.waitForExistence(timeout: 4), "Folding the section closes the rest again")
        XCTAssertFalse(row("invoice-rounding", app).exists)
    }

    @MainActor
    func testProjectsAreOnTheFirstScreenOfASmallerPhone() {
        let app = launchSidebar("sidebar-pinned")
        let projects = app.descendants(matching: .any)["sidebar-section-projects"].firstMatch
        XCTAssertTrue(projects.waitForExistence(timeout: 10))
        let footer = app.descendants(matching: .any)["drawer-footer-host-status"].firstMatch
        XCTAssertTrue(footer.exists)
        // What this phone is higher than 390 x 844 doesn't count.
        let spare = max(0, app.frame.height - 844)
        XCTAssertLessThan(projects.frame.maxY, footer.frame.minY - spare)
    }

    @MainActor
    func testNamesShareTheLeftEdgeOfTheirTitle() {
        let app = launchSidebar("sidebar-pinned")
        XCTAssertTrue(app.buttons["sidebar-pinned-more"].waitForExistence(timeout: 10))
        let edge = text("Pinned", app).frame.minX
        XCTAssertEqual(edge, 16, accuracy: 0.5)
        XCTAssertEqual(text("Search index rebuild", app).frame.minX, edge, accuracy: 0.5)
        XCTAssertEqual(text("9 more", app).frame.minX, edge, accuracy: 0.5)
        XCTAssertEqual(text("ledger-svc", app).frame.minX, 62, accuracy: 0.5)
        XCTAssertEqual(text("Upgrade to Go 1.25", app).frame.minX, 62, accuracy: 0.5)

        app.swipeUp()
        XCTAssertTrue(text("Shell setup on a new computer", app).waitForExistence(timeout: 4))
        XCTAssertEqual(text("Shell setup on a new computer", app).frame.minX, edge, accuracy: 0.5)
        // Open, the word is all there is in the button and has no frame of its own. Closed, the number stands next to it.
        app.buttons["btn-toggle-project-Recents"].tap()
        XCTAssertTrue(text("Recents", app).waitForExistence(timeout: 4))
        XCTAssertEqual(text("Recents", app).frame.minX, edge, accuracy: 0.5)
    }

    @MainActor
    func testEverythingOnTheRightEndsOnOneLine() throws {
        let app = launchSidebar("sidebar-pinned")
        let more = app.buttons["sidebar-pinned-more"]
        XCTAssertTrue(more.waitForExistence(timeout: 10))
        XCTAssertEqual(text("2 hours ago", app).frame.maxX, Self.rightLine, accuracy: 0.5)
        XCTAssertEqual(text("yesterday", app).frame.maxX, Self.rightLine, accuracy: 0.5)

        // Of a glyph the drawn line counts, not its box: read it from the screen.
        let fold = app.buttons["btn-toggle-pinned"]
        let glyphs: [(String, XCUIElement)] = [
            ("ring", row("token-bucket", app)), ("dot", row("ledger-export", app)), ("open title", fold), ("9 more", more),
            ("new project", app.buttons["btn-new-project"]), ("+ of a project", app.buttons["btn-add-conv-ledger-svc"]),
        ]
        try assertInkEndsOnTheLine(glyphs, app)
        fold.tap()
        XCTAssertTrue(more.waitForNonExistence(timeout: 4))
        // The arrow has turned.
        RunLoop.current.run(until: Date().addingTimeInterval(1))
        try assertInkEndsOnTheLine([("closed title", fold)], app)
    }

    @MainActor
    func testAFailedConversationIsSaidInItsRowAndInTheFoldedProject() {
        let app = launchSidebar("sidebar-pinned")
        XCTAssertTrue(app.buttons["sidebar-pinned-more"].waitForExistence(timeout: 10))
        XCTAssertTrue(row("ledger-export", app).label.contains("Needs approval"))
        app.swipeUp()
        let failed = row("statement-import", app)
        XCTAssertTrue(failed.waitForExistence(timeout: 4))
        XCTAssertTrue(failed.label.contains("Failed"), failed.label)

        app.buttons["project-header-ledger-svc"].tap()
        XCTAssertTrue(failed.waitForNonExistence(timeout: 4))
        let title = app.buttons["project-header-ledger-svc"].label
        for signal in ["1 failed", "1 running", "1 unread"] { XCTAssertTrue(title.contains(signal), title) }
        // The name gets the width that is left: next to its number lie the gap of 8 and at most a letter that didn't fit.
        let count = app.staticTexts["project-collapsed-count-ledger-svc"].firstMatch.frame
        let first = app.descendants(matching: .any)["project-collapsed-failed-ledger-svc"].firstMatch.frame
        XCTAssertGreaterThanOrEqual(first.minX - count.maxX, 7.5)
        XCTAssertLessThan(first.minX - count.maxX, 20)
    }

    @MainActor
    func testLargeTextKeepsTheWordsOfANameAndPutsTheTimeUnderIt() {
        let app = launchSidebar("sidebar-pinned", isLargeText: true)
        let name = text("Move the settings to one page", app)
        XCTAssertTrue(name.waitForExistence(timeout: 10))
        // Three words on the first line: what is left is shorter and fits on the second.
        let traits = UITraitCollection(preferredContentSizeCategory: .accessibilityLarge)
        let font = UIFontMetrics(forTextStyle: .callout).scaledFont(for: .systemFont(ofSize: 16), compatibleWith: traits)
        let firstLine = ("Move the settings" as NSString).size(withAttributes: [.font: font]).width
        XCTAssertGreaterThan(name.frame.width, firstLine - 4, "The name is not cut")
        let time = text("yesterday", app)
        XCTAssertGreaterThanOrEqual(time.frame.minY, name.frame.maxY - 1)
        XCTAssertEqual(time.frame.minX, name.frame.minX, accuracy: 0.5)
    }

    @MainActor
    func testLargeTextGivesTheNumberAndTheSignalsOfAFoldedProjectTheirOwnLine() {
        let app = launchSidebar("sidebar-folded", isLargeText: true)
        let title = app.buttons["project-header-ledger-svc"]
        XCTAssertTrue(title.waitForExistence(timeout: 10))
        let name = text("ledger-svc", app)
        let count = app.staticTexts["project-collapsed-count-ledger-svc"].firstMatch
        XCTAssertEqual(count.label, "5")
        XCTAssertGreaterThanOrEqual(count.frame.minY, name.frame.maxY - 1)
        XCTAssertEqual(count.frame.minX, name.frame.minX, accuracy: 0.5)
        XCTAssertTrue(title.label.contains("1 failed"), title.label)
    }

    @MainActor
    func testStickyTitleLiesOnTheOneItTakesOver() {
        let app = launchSidebar("sidebar-pinned")
        let more = app.buttons["sidebar-pinned-more"]
        XCTAssertTrue(more.waitForExistence(timeout: 10))
        more.tap()
        XCTAssertTrue(more.waitForNonExistence(timeout: 4))
        let title = app.buttons["sidebar-section-pinned"].frame
        let fold = app.buttons["btn-toggle-pinned"].frame

        let from = row("release-notes", app).coordinate(withNormalizedOffset: CGVector(dx: 0.4, dy: 0.5))
        from.press(forDuration: 0.05, thenDragTo: from.withOffset(CGVector(dx: 0, dy: -180)), withVelocity: .slow, thenHoldForDuration: 0.3)
        let sticky = app.buttons["sticky-sidebar-section-pinned"]
        XCTAssertTrue(sticky.waitForExistence(timeout: 4))
        XCTAssertEqual(sticky.frame.minX, title.minX, accuracy: 0.5)
        XCTAssertEqual(sticky.frame.minY, title.minY, accuracy: 0.5)
        XCTAssertEqual(sticky.frame.height, title.height, accuracy: 0.5)
        XCTAssertEqual(app.buttons["sticky-btn-toggle-pinned"].frame.maxX, fold.maxX, accuracy: 0.5)
    }

    @MainActor
    func testLostComputerShowsNoMarkForWhatRanOrWaited() {
        let app = launchSidebar("sidebar-offline")
        let more = app.buttons["sidebar-pinned-more"]
        XCTAssertTrue(more.waitForExistence(timeout: 10))
        XCTAssertEqual(more.label, "9 more pinned conversations, 2 unread")
        XCTAssertTrue(row("token-bucket", app).label.contains("Not live"))
        XCTAssertTrue(row("ledger-export", app).label.contains("Not live"))
        XCTAssertFalse(row("ledger-export", app).label.contains("Needs"))
    }

    @MainActor
    func testTheRestIsClosedAgainAfterTheSidebarCloses() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.seedPinnedSessions(count: 7)
        let app = XCUIApplication()
        app.launchEnvironment = [
            "ANTIGRAVITY_BACKEND_URL": "http://127.0.0.1:\(server.port)",
            "ANTIGRAVITY_CSRF_TOKEN": "uitest-csrf-token",
            "ANTIGRAVITY_HOST_NAME": "MacBook-Pro-Live",
            "ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT": "1",
            "ANTIGRAVITY_UITEST_RESET_STATE": "1",
            "NO_PROXY": "127.0.0.1,localhost,::1",
            "no_proxy": "127.0.0.1,localhost,::1"
        ]
        app.launch()

        let open = app.buttons["btn-sidebar"]
        XCTAssertTrue(open.waitForExistence(timeout: 15))
        open.tap()
        let more = app.buttons["sidebar-pinned-more"]
        XCTAssertTrue(more.waitForExistence(timeout: 15))
        XCTAssertEqual(more.label, "2 more pinned conversations")
        more.tap()
        XCTAssertTrue(app.buttons["drawer-conv-cid-pinned-7"].waitForExistence(timeout: 4))
        XCTAssertFalse(more.exists)

        app.coordinate(withNormalizedOffset: CGVector(dx: 0.94, dy: 0.5)).tap()
        XCTAssertTrue(app.descendants(matching: .any)["sidebar-drawer-panel"].firstMatch.waitForNonExistence(timeout: 5))
        open.tap()
        XCTAssertTrue(more.waitForExistence(timeout: 5), "Closing the sidebar closes the rest again")
    }

    /// Only the first rows of a long project move when it opens. All of them have to be there afterwards.
    @MainActor
    func testALongProjectClosesAndOpensWithAllItsRows() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.seedExtraUnreadCompletedSessions(count: 44)
        let app = XCUIApplication()
        app.launchEnvironment = [
            "ANTIGRAVITY_BACKEND_URL": "http://127.0.0.1:\(server.port)",
            "ANTIGRAVITY_CSRF_TOKEN": "uitest-csrf-token",
            "ANTIGRAVITY_HOST_NAME": "MacBook-Pro-Live",
            "ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT": "1",
            "ANTIGRAVITY_UITEST_RESET_STATE": "1",
            "NO_PROXY": "127.0.0.1,localhost,::1",
            "no_proxy": "127.0.0.1,localhost,::1"
        ]
        app.launch()
        let open = app.buttons["btn-sidebar"]
        XCTAssertTrue(open.waitForExistence(timeout: 15))
        open.tap()

        let projectHeader = app.buttons["project-header-sample_app_ai"]
        let first = app.buttons["drawer-conv-cid-extra-unread-1"]
        XCTAssertTrue(projectHeader.waitForExistence(timeout: 15))
        XCTAssertTrue(first.waitForExistence(timeout: 10))
        let last = app.buttons["drawer-conv-cid-extra-unread-44"]

        projectHeader.tap()
        XCTAssertTrue(first.waitForNonExistence(timeout: 4))
        projectHeader.tap()
        XCTAssertTrue(first.waitForExistence(timeout: 4))
        for _ in 0..<12 where !(last.exists && last.isHittable) { app.swipeUp() }
        XCTAssertTrue(last.isHittable, "The rows that did not move are there")

        // The title sticks now: what is on the screen goes at once.
        app.buttons["sticky-project-header-sample_app_ai"].tap()
        XCTAssertTrue(last.waitForNonExistence(timeout: 4))
        XCTAssertTrue(app.staticTexts["project-collapsed-count-sample_app_ai"].waitForExistence(timeout: 4))
    }

    /// The sidebar is 320 wide, everything in it ends 16 before that.
    private static let rightLine: CGFloat = 304

    /// `glyphs`: what it is, and the button it is the last thing in.
    @MainActor
    private func assertInkEndsOnTheLine(_ glyphs: [(String, XCUIElement)], _ app: XCUIApplication) throws {
        let screenshot = XCUIScreen.main.screenshot()
        let image = try XCTUnwrap(screenshot.image.cgImage)
        let scale = CGFloat(image.width) / app.frame.width
        for (what, element) in glyphs {
            let end = try inkEnd(in: element.frame.insetBy(dx: 0, dy: 8), of: image, scale: scale)
            if abs(end - Self.rightLine) > 0.7 {
                let attachment = XCTAttachment(screenshot: screenshot)
                attachment.name = what
                attachment.lifetime = .keepAlways
                add(attachment)
            }
            XCTAssertEqual(end, Self.rightLine, accuracy: 0.7, what)
        }
    }

    /// Where the last drawn point of a row is, searched from the sidebar's edge to the left.
    private func inkEnd(in frame: CGRect, of image: CGImage, scale: CGFloat) throws -> CGFloat {
        let searched = CGRect(x: Self.rightLine - 40, y: frame.minY, width: 52, height: frame.height)
        let part = searched.applying(CGAffineTransform(scaleX: scale, y: scale)).integral
        let crop = try XCTUnwrap(image.cropping(to: part), "It must be on the screen")
        let width = crop.width, height = crop.height
        var bytes = [UInt8](repeating: 0, count: width * height * 4)
        let isDrawn = bytes.withUnsafeMutableBytes { buffer -> Bool in
            guard let space = CGColorSpace(name: CGColorSpace.sRGB), let context = CGContext(
                data: buffer.baseAddress,
                width: width,
                height: height,
                bitsPerComponent: 8,
                bytesPerRow: width * 4,
                space: space,
                bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue
            ) else { return false }
            context.draw(crop, in: CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        XCTAssertTrue(isDrawn, "Could not read the screen")

        func color(_ x: Int, _ y: Int) -> [Int] { (0..<3).map { Int(bytes[(y * width + x) * 4 + $0]) } }
        let page = color(width - 1, height / 2)
        let last = (0..<width).reversed().first { x in
            (0..<height).contains { y in zip(color(x, y), page).reduce(0) { $0 + abs($1.0 - $1.1) } > 120 }
        }
        return (part.minX + CGFloat(try XCTUnwrap(last, "Nothing is drawn here") + 1)) / scale
    }

    @MainActor
    private func launchSidebar(_ scene: String, isLargeText: Bool = false) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-showcase", scene, "-antigravity.ios.appLanguage", "en"]
        if isLargeText {
            app.launchArguments += ["-UIPreferredContentSizeCategoryName", UIContentSizeCategory.accessibilityLarge.rawValue]
        }
        app.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
        app.launch()
        return app
    }

    @MainActor
    private func row(_ id: String, _ app: XCUIApplication) -> XCUIElement { app.buttons["drawer-conv-\(id)"] }

    @MainActor
    private func text(_ label: String, _ app: XCUIApplication) -> XCUIElement { app.staticTexts[label].firstMatch }
}
