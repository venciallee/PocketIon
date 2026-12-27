import XCTest

/// What a finger can feel. The simulator has no motor: with `--ui-feel-log` the app writes down what it plays, in order.
final class PocketIonFeelUITests: XCTestCase {
    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    @MainActor
    func testOpeningTenConversationsPlaysNothing() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.seedPinnedSessions(count: 10)
        let app = launch(on: server)

        let sidebar = app.buttons["btn-sidebar"]
        XCTAssertTrue(sidebar.waitForExistence(timeout: 15))
        for number in 1...10 {
            sidebar.tap()
            let row = app.buttons["drawer-conv-cid-pinned-\(number)"]
            if number > 5 {
                let more = app.buttons["sidebar-pinned-more"]
                XCTAssertTrue(more.waitForExistence(timeout: 15))
                more.tap()
            }
            XCTAssertTrue(row.waitForExistence(timeout: 15), "Pinned Task \(number)")
            row.tap()
            let title = app.staticTexts["chat-nav-title"].firstMatch
            XCTAssertTrue(title.waitForExistence(timeout: 15))
            XCTAssertEqual(title.label, "Pinned Task \(number)")
            app.buttons["btn-back-sessions"].firstMatch.tap()
            XCTAssertTrue(sidebar.waitForExistence(timeout: 10))
        }
        XCTAssertEqual(felt(app), "nothing")
    }

    @MainActor
    func testASwitchPlaysOnce() throws {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-verify", "display-options", "--ui-feel-log"]
        app.launch()
        let toggle = app.switches["toggle-auto-pin"].firstMatch
        XCTAssertTrue(toggle.waitForExistence(timeout: 15))
        let before = toggle.value as? String
        // The row is one element for the test, its switch is at the end.
        toggle.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.5)).tap()
        expect("changed", app)
        XCTAssertNotEqual(toggle.value as? String, before)
    }

    @MainActor
    func testASegmentPlaysForAnotherValueOnlyAndARowPlaysNothing() throws {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-verify", "settings", "--ui-appearance", "light", "--ui-feel-log"]
        app.launch()
        let row = app.buttons["row-settings-appearance"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 15))
        row.tap()
        let dark = app.buttons["appearance-mode-dark"].firstMatch
        XCTAssertTrue(dark.waitForExistence(timeout: 6))
        XCTAssertEqual(felt(app), "nothing", "A row that opens a page")
        dark.tap()
        expect("changed", app)
        dark.tap()
        RunLoop.current.run(until: Date().addingTimeInterval(0.5))
        XCTAssertEqual(felt(app), "changed", "It was dark already")
        app.buttons["btn-settings-subpage-back"].firstMatch.tap()
        XCTAssertTrue(row.waitForExistence(timeout: 6))
        XCTAssertEqual(felt(app), "changed", "A button that goes back")
    }

    @MainActor
    func testSendingPlaysOnce() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let app = launch(on: server)
        let input = app.descendants(matching: .any)["composer-text-input"].firstMatch
        XCTAssertTrue(input.waitForExistence(timeout: 15))
        input.tap()
        XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: 5))
        input.typeText("Raise the limit")
        let send = app.buttons["composer-btn-send"].firstMatch
        XCTAssertTrue(send.waitForExistence(timeout: 5))
        XCTAssertEqual(felt(app), "nothing", "Typing plays nothing of ours")
        send.tap()
        XCTAssertTrue(app.staticTexts["chat-nav-title"].firstMatch.waitForExistence(timeout: 20))
        expect("sent", app)
    }

    @MainActor
    func testAFailingMessagePlaysFailedOnceHoweverOftenItIsTried() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.setRefusingMessages(true)
        let app = launch(on: server)
        let input = app.descendants(matching: .any)["composer-text-input"].firstMatch
        XCTAssertTrue(input.waitForExistence(timeout: 15))
        input.tap()
        input.typeText("Raise the limit")
        app.buttons["composer-btn-send"].firstMatch.tap()
        let retry = app.buttons["btn-user-failed-retry"].firstMatch
        XCTAssertTrue(retry.waitForExistence(timeout: 20))
        expect("sent failed", app)

        let tries = messagesSent(to: server)
        retry.tap()
        let end = Date().addingTimeInterval(20)
        while messagesSent(to: server) == tries, Date() < end { RunLoop.current.run(until: Date().addingTimeInterval(0.2)) }
        XCTAssertGreaterThan(messagesSent(to: server), tries, "Retry must send it again")
        XCTAssertTrue(retry.waitForExistence(timeout: 20), "It failed again")
        RunLoop.current.run(until: Date().addingTimeInterval(1))
        XCTAssertEqual(felt(app), "sent failed")
    }

    private func messagesSent(to server: EmbeddedDesktopMockServer) -> Int {
        server.requestLogSnapshot(matching: "SendUserCascadeMessage", last: 100)
            .components(separatedBy: "SendUserCascadeMessage").count - 1
    }

    @MainActor
    private func launch(on server: EmbeddedDesktopMockServer) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-feel-log", "-antigravity.ios.appLanguage", "en"]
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
        return app
    }

    @MainActor
    private func felt(_ app: XCUIApplication) -> String {
        let log = app.descendants(matching: .any)["debug-feel-log"].firstMatch
        XCTAssertTrue(log.waitForExistence(timeout: 5), "The app must write down what it plays")
        return log.label
    }

    @MainActor
    private func expect(_ played: String, _ app: XCUIApplication, line: UInt = #line) {
        let end = Date().addingTimeInterval(3)
        while felt(app) != played, Date() < end { RunLoop.current.run(until: Date().addingTimeInterval(0.1)) }
        XCTAssertEqual(felt(app), played, line: line)
    }
}
