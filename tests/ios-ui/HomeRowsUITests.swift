import XCTest

/// What the rows of Home and of the sidebar say, and that they still say it with text at 200 %.
final class HomeRowsUITests: XCTestCase {
    override func setUp() {
        super.setUp()
        continueAfterFailure = false
    }

    @MainActor
    func testAnUnreadRowStartsWithItsStateAndNamesNoComputer() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.seedExtraUnreadCompletedSessions(count: 2)
        let app = XCUIApplication()
        app.launchEnvironment = [
            "ANTIGRAVITY_BACKEND_URL": "http://127.0.0.1:\(server.port)",
            "ANTIGRAVITY_CSRF_TOKEN": "uitest-csrf-token",
            "ANTIGRAVITY_HOST_NAME": "MacBook-Pro-Live",
            "ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT": "1",
            "ANTIGRAVITY_UITEST_RESET_STATE": "1",
            "NO_PROXY": "127.0.0.1,localhost,::1",
            "no_proxy": "127.0.0.1,localhost,::1",
        ]
        app.launch()

        let row = app.buttons["home-unread-cid-extra-unread-1"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 20))
        // One computer is paired, and the capsule at the top says its name.
        XCTAssertTrue(row.label.contains("Extra Unread Task 1, New reply · 2 steps"), row.label)
        for word in ["Done", "MacBook"] {
            XCTAssertFalse(row.label.contains(word), "\(word): \(row.label)")
        }
    }

    /// It runs and has an open request. Its row stands under Needs you, so its card says the same.
    @MainActor
    func testTheCardOfAWaitingRowSaysThatItWaits() {
        let app = launch(["--ui-verify", "UE01_AGENTS_HOME"])
        let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Add rate limiter to /transfers")).firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 20))
        XCTAssertTrue(row.label.contains("Run a command"), row.label)
        row.press(forDuration: 1.2)
        let line = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Needs approval")).firstMatch
        XCTAssertTrue(line.waitForExistence(timeout: 5), "The card says the state of its row")
        XCTAssertFalse(line.label.contains("Running"), line.label)
    }

    /// The largest text of the phone is 310 %. The sidebar stops at 200 %, where its words are whole.
    @MainActor
    func testTheSidebarIsWholeWithTheLargestText() {
        let app = launch(
            ["--ui-verify", "UE01B_SIDEBAR_DRAWER"], textSize: .accessibilityExtraExtraExtraLarge
        )
        let settings = app.staticTexts["Settings"].firstMatch
        XCTAssertTrue(settings.waitForExistence(timeout: 20))
        let computer = app.descendants(matching: .any)["drawer-footer-host-status"].firstMatch
        XCTAssertGreaterThanOrEqual(computer.frame.minY, settings.frame.maxY - 1, "The computer has a line of its own")
        XCTAssertGreaterThan(computer.frame.width, width(of: "MacBook Pro", size: 13, style: .footnote), "Its name is whole")

        let automations = app.staticTexts["Automations"].firstMatch
        XCTAssertLessThan(automations.frame.height, 48, "One line: the word isn't broken")
        XCTAssertGreaterThan(automations.frame.width, width(of: "Automations", size: 16, style: .callout) - 4)
    }

    /// Two lines of title and one below: they must not touch the edges of the box.
    @MainActor
    func testAWaitingRowKeepsItsDistanceWithLargeText() {
        let app = launch(["--ui-verify", "UE01_AGENTS_HOME"], textSize: .accessibilityLarge)
        let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Add rate limiter to /transfers")).firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 20))
        let title = row.staticTexts["Add rate limiter to /transfers"].firstMatch
        XCTAssertGreaterThan(title.frame.height, 50, "The title wraps")
        XCTAssertGreaterThanOrEqual(title.frame.minY - row.frame.minY, 7)
    }

    /// How wide a word is at 200 %.
    private func width(of word: String, size: CGFloat, style: UIFont.TextStyle) -> CGFloat {
        let traits = UITraitCollection(preferredContentSizeCategory: .accessibilityLarge)
        let font = UIFontMetrics(forTextStyle: style).scaledFont(for: .systemFont(ofSize: size), compatibleWith: traits)
        return (word as NSString).size(withAttributes: [.font: font]).width
    }

    @MainActor
    private func launch(_ scene: [String], textSize: UIContentSizeCategory = .large) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = scene + [
            "-antigravity.ios.appLanguage", "en", "-UIPreferredContentSizeCategoryName", textSize.rawValue,
        ]
        app.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
        app.launch()
        return app
    }
}
