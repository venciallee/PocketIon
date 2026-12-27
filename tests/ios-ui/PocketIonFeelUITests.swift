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

    @MainActor
    func testAMenuPlaysForAnotherValueOnly() throws {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-showcase", "UE06_NEW_CONVERSATION", "--ui-language", "en", "--ui-feel-log"]
        app.launch()
        let project = app.buttons["draft-project-selector"].firstMatch
        XCTAssertTrue(project.waitForExistence(timeout: 15))
        pick("No project", from: project, in: app)
        expect("changed", app)
        pick("No project", from: project, in: app)
        XCTAssertEqual(felt(app), "changed", "It has none already")

        let computer = app.buttons["draft-host-selector"].firstMatch
        pick("MacBook Pro", from: computer, in: app)
        XCTAssertEqual(felt(app), "changed", "It runs there already")
        pick("Office iMac", from: computer, in: app)
        expect("changed changed", app)
    }

    @MainActor
    func testACodeThatIsReadPlaysNothingBeforeItIsConnected() throws {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-showcase", "pair-qr-back-online", "--ui-language", "en", "--ui-feel-log"]
        app.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
        app.launch()
        let retry = app.buttons["btn-qr-retry"].firstMatch
        XCTAssertTrue(retry.waitForExistence(timeout: 15))
        retry.tap()
        XCTAssertTrue(app.staticTexts["showcase-accepted-code"].waitForExistence(timeout: 5))
        RunLoop.current.run(until: Date().addingTimeInterval(0.5))
        XCTAssertEqual(felt(app), "nothing")
    }

    @MainActor
    func testAPermissionThatIsRefusedPlaysOnceHoweverOftenItIsTried() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let app = launch(on: server)
        let sidebar = app.buttons["btn-sidebar"]
        XCTAssertTrue(sidebar.waitForExistence(timeout: 15))
        sidebar.tap()
        let row = app.buttons["drawer-conv-cid-sample-review"]
        XCTAssertTrue(row.waitForExistence(timeout: 15))
        row.tap()
        let add = app.descendants(matching: .any)["composer-btn-add-context"].firstMatch
        XCTAssertTrue(add.waitForExistence(timeout: 15))
        add.tap()
        let permission = app.buttons["ctx-menu-permission"]
        XCTAssertTrue(permission.waitForExistence(timeout: 5))
        permission.tap()
        let turbo = app.buttons["preset-option-turbo"]
        XCTAssertTrue(turbo.waitForExistence(timeout: 5))

        let write = "UpdateConversationAnnotations"
        server.setAnswer(to: write, status: 500)
        let before = requests(write, to: server)
        turbo.tap()
        let failure = app.descendants(matching: .any)["permissions-sheet-sync-error"].firstMatch
        XCTAssertTrue(failure.waitForExistence(timeout: 20))
        expect("changed failed", app)

        let tries = requests(write, to: server)
        XCTAssertGreaterThan(tries, before)
        app.buttons["Retry"].firstMatch.tap()
        let end = Date().addingTimeInterval(20)
        while requests(write, to: server) == tries, Date() < end { RunLoop.current.run(until: Date().addingTimeInterval(0.2)) }
        XCTAssertGreaterThan(requests(write, to: server), tries, "Retry must send it again")
        XCTAssertTrue(failure.waitForExistence(timeout: 20), "It failed again")
        RunLoop.current.run(until: Date().addingTimeInterval(1))
        XCTAssertEqual(felt(app), "changed failed")
    }

    @MainActor
    func testAnAutomationPlaysForItsMenusAndForWhatTheComputerRefuses() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        // It is created, but stays off, so the list offers Resume.
        server.setRefusingToEnableSidecars(true)
        let app = launch(on: server)
        let sidebar = app.buttons["btn-sidebar"]
        XCTAssertTrue(sidebar.waitForExistence(timeout: 15))
        sidebar.tap()
        let automations = app.buttons["drawer-nav-automations"]
        XCTAssertTrue(automations.waitForExistence(timeout: 5))
        automations.tap()
        let new = app.buttons["btn-automations-new"]
        XCTAssertTrue(new.waitForExistence(timeout: 6))
        new.tap()
        let instructions = app.descendants(matching: .any)["field-automation-editor-prompt"].firstMatch
        XCTAssertTrue(instructions.waitForExistence(timeout: 6))
        instructions.tap()
        instructions.typeText("Summarize open reviews")
        XCTAssertEqual(felt(app), "nothing")

        let howOften = app.buttons["picker-automation-editor-repeat"]
        pick("Every week", from: howOften, in: app)
        expect("changed", app)
        pick("Every week", from: howOften, in: app)
        XCTAssertEqual(felt(app), "changed", "It was every week already")

        let create = app.buttons["btn-automation-editor-submit"]
        create.tap()
        let resume = app.buttons["Resume"].firstMatch
        XCTAssertTrue(resume.waitForExistence(timeout: 20))
        // Whether creating it took long enough to be felt is up to the Mac.
        RunLoop.current.run(until: Date().addingTimeInterval(1))
        let before = felt(app)
        XCTAssertFalse(before.contains("failed"), before)
        resume.tap()
        expect(before + " failed", app)
    }

    @MainActor
    private func pick(_ item: String, from menu: XCUIElement, in app: XCUIApplication) {
        XCTAssertTrue(menu.waitForExistence(timeout: 5))
        menu.tap()
        // The button of the menu has the chosen title too.
        let choice = app.buttons.matching(
            NSPredicate(format: "label == %@ AND identifier != %@", item, menu.identifier)
        ).firstMatch
        XCTAssertTrue(choice.waitForExistence(timeout: 5), item)
        choice.tap()
        XCTAssertTrue(choice.waitForNonExistence(timeout: 5), "The menu closes")
    }

    private func requests(_ method: String, to server: EmbeddedDesktopMockServer) -> Int {
        server.requestLogSnapshot(matching: method, last: 400).components(separatedBy: method).count - 1
    }

    private func messagesSent(to server: EmbeddedDesktopMockServer) -> Int { requests("SendUserCascadeMessage", to: server) }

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
