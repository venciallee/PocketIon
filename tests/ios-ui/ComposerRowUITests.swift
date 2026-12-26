import XCTest

/// The composer is one row that never moves (`v2-ds-composer-model`): the `+` and the one button stand 25 from the sides
/// and the bottom of the box in every state, and the box is as wide as the page minus its two margins.
extension AntigravityInteractiveUITests {
    private static let centre: CGFloat = 25
    private static let pageMargins: CGFloat = 32
    private static let sixLines = "one\ntwo\nthree\nfour\nfive\nsix"
    /// Every face of the one button.
    private static let actions = [
        PocketIonAccessibilityID.Composer.mic,
        PocketIonAccessibilityID.Composer.send,
        PocketIonAccessibilityID.Composer.stop,
        PocketIonAccessibilityID.Composer.voiceStop,
        PocketIonAccessibilityID.Composer.confirmQueuedEdit,
    ]

    @MainActor
    func testComposerRowNeverMovesOnHome() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let app = launchLiveApp(serverPort: server.port, environment: ["ANTIGRAVITY_UITEST_FAKE_MICROPHONE": "1"])
        let input = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        XCTAssertTrue(input.waitForExistence(timeout: 12))

        assertComposerRow("empty", action: PocketIonAccessibilityID.Composer.mic, in: app)
        input.tap()
        XCTAssertTrue(app.buttons[PocketIonAccessibilityID.Composer.model].firstMatch.waitForExistence(timeout: 4))
        assertComposerRow("focused", action: PocketIonAccessibilityID.Composer.mic, in: app)
        try assertModelStandsBesidePlus(in: app)

        app.buttons[PocketIonAccessibilityID.Composer.mic].firstMatch.tap()
        XCTAssertTrue(app.buttons[PocketIonAccessibilityID.Composer.voiceStop].firstMatch.waitForExistence(timeout: 4))
        assertComposerRow(
            "speaking",
            leading: PocketIonAccessibilityID.Composer.voiceCancel,
            action: PocketIonAccessibilityID.Composer.voiceStop,
            in: app
        )
        app.buttons[PocketIonAccessibilityID.Composer.voiceCancel].firstMatch.tap()
        XCTAssertTrue(app.buttons[PocketIonAccessibilityID.Composer.mic].firstMatch.waitForExistence(timeout: 4))

        input.tap()
        input.typeText("Hello")
        assertComposerRow("one word", action: PocketIonAccessibilityID.Composer.send, in: app)
        input.typeText("\n" + Self.sixLines)
        assertComposerRow("six lines", action: PocketIonAccessibilityID.Composer.send, in: app)
    }

    @MainActor
    func testComposerRowNeverMovesInAConversation() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let app = launchLiveApp(serverPort: server.port)
        let sidebar = app.buttons[PocketIonAccessibilityID.Home.sidebarButton].firstMatch
        XCTAssertTrue(sidebar.waitForExistence(timeout: 12))
        sidebar.tap()
        let running = app.buttons["drawer-conv-cid-arch-research"].firstMatch
        XCTAssertTrue(running.waitForExistence(timeout: 8))
        running.tap()

        let input = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        let send = app.buttons[PocketIonAccessibilityID.Composer.send].firstMatch
        XCTAssertTrue(input.waitForExistence(timeout: 8))
        XCTAssertTrue(app.buttons[PocketIonAccessibilityID.Composer.stop].firstMatch.waitForExistence(timeout: 8))
        assertComposerRow("running, empty", action: PocketIonAccessibilityID.Composer.stop, in: app)

        input.tap()
        assertComposerRow("running, focused", action: PocketIonAccessibilityID.Composer.stop, in: app)
        input.typeText("Then run the tests")
        assertComposerRow("running, with text", action: PocketIonAccessibilityID.Composer.send, in: app)
        send.tap()
        XCTAssertTrue(app.buttons[PocketIonAccessibilityID.Composer.stop].firstMatch.waitForExistence(timeout: 4))
        assertComposerRow("sent, it waits", action: PocketIonAccessibilityID.Composer.stop, in: app)

        let queued = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Then run the tests")).firstMatch
        XCTAssertTrue(queued.waitForExistence(timeout: 6))
        queued.tap()
        let edit = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "btn-queued-bubble-edit-")).firstMatch
        if edit.waitForExistence(timeout: 4) { edit.tap() }
        XCTAssertTrue(app.buttons[PocketIonAccessibilityID.Composer.confirmQueuedEdit].firstMatch.waitForExistence(timeout: 5))
        assertComposerRow("editing a queued message", action: PocketIonAccessibilityID.Composer.confirmQueuedEdit, in: app)
    }

    @MainActor
    func testFailedMessageSaysSoUnderItAndNotInTheComposer() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let app = launchLiveApp(serverPort: server.port)
        let input = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        XCTAssertTrue(input.waitForExistence(timeout: 12))
        server.setRefusingMessages(true)
        input.tap()
        input.typeText("Run the tests")
        app.buttons[PocketIonAccessibilityID.Composer.send].firstMatch.tap()

        let reason = app.staticTexts["step-user-failed-reason"].firstMatch
        XCTAssertTrue(reason.waitForExistence(timeout: 20), "A message that failed must say so")
        XCTAssertTrue(reason.label.hasPrefix("Couldn’t send"), "It says: \(reason.label)")
        let retry = app.buttons["btn-user-failed-retry"].firstMatch
        XCTAssertTrue(retry.exists, "Retry must stand next to what failed")
        let box = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.box].firstMatch
        XCTAssertLessThan(retry.frame.maxY, box.frame.minY, "Retry must stand under the message, not in the composer")
        XCTAssertTrue(app.staticTexts["Run the tests"].firstMatch.exists, "What was typed must still be there")
        assertComposerRow("a message failed", action: PocketIonAccessibilityID.Composer.mic, in: app)

        server.setRefusingMessages(false)
        retry.tap()
        XCTAssertTrue(reason.waitForNonExistence(timeout: 20), "Retry must send it")
    }

    @MainActor
    func testComposerRowKeepsItsPlaceWithAFileAndAtTheLargestText() throws {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-verify", "UE07_CHAT_AND_COMPOSER"]
        app.launch()
        XCTAssertTrue(app.buttons["composer-chip-ratelimit"].firstMatch.waitForExistence(timeout: 10))
        assertComposerRow("with a file", action: PocketIonAccessibilityID.Composer.send, in: app)
        try assertModelStandsBesidePlus(in: app)

        app.launchArguments += ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityL"]
        app.launch()
        let model = app.buttons[PocketIonAccessibilityID.Composer.model].firstMatch
        XCTAssertTrue(model.waitForExistence(timeout: 10))
        assertComposerRow("largest text", action: PocketIonAccessibilityID.Composer.send, in: app)
        let plus = app.buttons[PocketIonAccessibilityID.Composer.addContext].firstMatch
        let input = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        XCTAssertLessThanOrEqual(model.frame.maxY, plus.frame.minY, "The model must stand on its own line above the row")
        XCTAssertGreaterThanOrEqual(model.frame.minY, input.frame.maxY - 1, "The model must stand under the text")
    }

    private func assertModelStandsBesidePlus(in app: XCUIApplication, line: UInt = #line) throws {
        let box = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.box].firstMatch.frame
        let model = app.buttons[PocketIonAccessibilityID.Composer.model].firstMatch.frame
        XCTAssertEqual(model.minX - box.minX, 51, accuracy: 0.5, "The model's capsule must start at 51", line: line)
        let greys = try greysOnScreen(in: model, of: app)
        let contrast = Int(greys.max() ?? 0) - Int(greys.min() ?? 0)
        XCTAssertGreaterThan(contrast, 100, "The model's name must be drawn, not only be there to touch", line: line)
    }

    private func assertComposerRow(
        _ state: String,
        leading: String = PocketIonAccessibilityID.Composer.addContext,
        action: String,
        in app: XCUIApplication,
        line: UInt = #line
    ) {
        let button = app.buttons[action].firstMatch
        XCTAssertTrue(button.waitForExistence(timeout: 4), "\(state): \(action) must be there", line: line)
        XCTAssertTrue(waitUntilResting(button, for: 0.4, timeout: 6), "\(state): the row must come to rest", line: line)
        let shown = Self.actions.filter { app.buttons[$0].exists }
        XCTAssertEqual(shown, [action], "\(state): there must be exactly one button", line: line)

        let box = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.box].firstMatch.frame
        let start = app.buttons[leading].firstMatch.frame
        XCTAssertEqual(box.width, app.frame.width - Self.pageMargins, accuracy: 0.5, "\(state): width of the box", line: line)
        XCTAssertEqual(start.midX - box.minX, Self.centre, accuracy: 0.5, "\(state): + from the side", line: line)
        XCTAssertEqual(box.maxY - start.midY, Self.centre, accuracy: 0.5, "\(state): + from the bottom", line: line)
        XCTAssertEqual(box.maxX - button.frame.midX, Self.centre, accuracy: 0.5, "\(state): button from the side", line: line)
        XCTAssertEqual(box.maxY - button.frame.midY, Self.centre, accuracy: 0.5, "\(state): button from the bottom", line: line)
    }
}
