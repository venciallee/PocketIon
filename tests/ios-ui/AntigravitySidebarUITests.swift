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
        // Without a number next to it the word is the whole button, not a text of its own.
        XCTAssertEqual(app.buttons["Recents"].firstMatch.frame.minX, edge, accuracy: 0.5)
        XCTAssertEqual(text("Shell setup on a new computer", app).frame.minX, edge, accuracy: 0.5)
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

    @MainActor
    private func launchSidebar(_ scene: String) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-showcase", scene]
        app.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
        app.launch()
        return app
    }

    @MainActor
    private func row(_ id: String, _ app: XCUIApplication) -> XCUIElement { app.buttons["drawer-conv-\(id)"] }

    @MainActor
    private func text(_ label: String, _ app: XCUIApplication) -> XCUIElement { app.staticTexts[label].firstMatch }
}
