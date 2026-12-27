import XCTest

/// A new conversation and a new automation have no card (`v2-ios-automation-prompt`): a tile, a title and one line stand
/// in the middle between the bar and the two pills, and what doesn't fit scrolls.
extension AntigravityInteractiveUITests {
    private static let draftPage = "chat-pending-draft-card"
    /// A conversation the app has already created, as the "+" of a project does.
    private static let createdPage = "chat-empty-ready-card"
    private static let retry = "btn-draft-recheck-host"

    @MainActor
    func testNewAutomationStandsInTheMiddleWithoutACard() throws {
        let app = openNewPage("UE06_NEW_AUTOMATION")
        XCTAssertEqual(newPagePart("new-page-title", in: app).label, "Say what should run, and when")
        XCTAssertEqual(newPagePart("new-page-line", in: app).label, "The agent sets up the schedule with you.")
        XCTAssertFalse(app.buttons[Self.retry].exists, "Nothing to retry while the computer is there")
        assertOnlyTheNameInTheBar("New automation", in: app)

        let project = pillFrame("draft-project-selector", in: app)
        let computer = pillFrame("draft-host-selector", in: app)
        let box = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.box].firstMatch.frame
        XCTAssertEqual(project.minX, box.minX, accuracy: 0.5, "The pills start where the composer starts")
        XCTAssertEqual(computer.minX - project.maxX, 8, accuracy: 0.5, "8 between the two pills")
        XCTAssertEqual(box.minY - project.maxY, 8, accuracy: 0.5, "8 from the pills to the composer")

        let title = newPagePart("new-page-title", in: app).frame
        let line = newPagePart("new-page-line", in: app).frame
        let bar = app.buttons["btn-back-sessions"].firstMatch.frame
        // The tile and the 16 under it stand above the title.
        let above = title.minY - 16 - 56 - bar.maxY
        let below = project.minY - line.maxY
        XCTAssertEqual(above, below, accuracy: 12, "The middle stands in the middle of the free space")
        XCTAssertEqual(title.midX, app.frame.midX, accuracy: 1)

        // 32 high to look at, 44 to touch: a tap 5 above the pill still opens its menu.
        let middle = app.buttons["draft-project-selector"].firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        middle.withOffset(CGVector(dx: 0, dy: -21)).tap()
        XCTAssertTrue(app.buttons["No project"].waitForExistence(timeout: 5), "The menu of the project must open")
    }

    @MainActor
    func testNewAutomationFitsAtTheLargestTextWithTheKeyboardUp() throws {
        let app = openNewPage("UE06_NEW_AUTOMATION_OFFLINE", largestText: true)
        let input = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        XCTAssertTrue(input.waitForExistence(timeout: 5))
        input.tap()
        XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(waitUntilResting(input, for: 0.4, timeout: 6))
        attachScreenshot(named: "UE06_NewAutomation_LargestText_Keyboard")

        XCTAssertTrue(app.buttons["draft-project-selector"].firstMatch.isHittable, "The project stays in reach")
        XCTAssertTrue(app.buttons["draft-host-selector"].firstMatch.isHittable, "The computer stays in reach")
        let retry = app.buttons[Self.retry].firstMatch
        let page = app.scrollViews.containing(.button, identifier: Self.retry).firstMatch
        var drags = 0
        while !retry.isHittable, drags < 6 {
            let from = page.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.7))
            from.press(forDuration: 0.05, thenDragTo: from.withOffset(CGVector(dx: 0, dy: -90)))
            drags += 1
        }
        XCTAssertTrue(retry.isHittable, "What doesn't fit above the composer must scroll into view")
    }

    @MainActor
    func testNewAutomationKeepsTheTextWhileTheComputerIsOffline() throws {
        let app = openNewPage("UE06_NEW_AUTOMATION_OFFLINE")
        XCTAssertEqual(newPagePart("new-page-title", in: app).label, "MacBook Pro is offline")
        XCTAssertEqual(
            newPagePart("new-page-line", in: app).label,
            "Your text is kept. Send it when the computer is back, or pick another one below."
        )
        let retry = app.buttons[Self.retry].firstMatch
        XCTAssertEqual(retry.label, "Retry")
        XCTAssertEqual(retry.frame.height, 44, accuracy: 0.5)
        XCTAssertEqual(app.buttons["draft-host-selector"].firstMatch.value as? String, "Offline")
        let send = app.buttons[PocketIonAccessibilityID.Composer.send].firstMatch
        XCTAssertTrue(send.exists, "Send stays where it is")
        XCTAssertFalse(send.isEnabled, "Nothing can be sent now")
        let input = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        XCTAssertFalse((input.value as? String ?? "").isEmpty, "The text is kept")

        let withoutInternet = openNewPage("UE06_NEW_AUTOMATION_NO_INTERNET")
        XCTAssertEqual(newPagePart("new-page-title", in: withoutInternet).label, "No internet connection")
        XCTAssertEqual(
            newPagePart("new-page-line", in: withoutInternet).label,
            "Your text is kept. Send it when you are back online."
        )
        XCTAssertTrue(withoutInternet.buttons[Self.retry].exists)
    }

    @MainActor
    func testNewConversationAsksWhatToBuildAndGoesWithTheFirstMessage() throws {
        let app = openNewPage("UE06_NEW_CONVERSATION", page: Self.createdPage)
        XCTAssertEqual(newPagePart("new-page-title", in: app).label, "What should we build?")
        XCTAssertFalse(newPagePart("new-page-line", in: app).exists, "The title says it all")
        assertOnlyTheNameInTheBar("New conversation", in: app)
        XCTAssertEqual(app.buttons["draft-project-selector"].firstMatch.label, "Project, ledger-svc")
        XCTAssertEqual(app.buttons["draft-host-selector"].firstMatch.label, "Computer, MacBook Pro")

        let input = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        input.tap()
        input.typeText("A page for refunds")
        app.buttons[PocketIonAccessibilityID.Composer.send].firstMatch.tap()
        XCTAssertTrue(
            newPagePart("new-page-title", in: app).waitForNonExistence(timeout: 5),
            "The middle goes with the first message"
        )
        XCTAssertTrue(app.buttons["btn-chat-header-host-info"].waitForExistence(timeout: 5), "Now the bar says where it runs")
        XCTAssertFalse(app.buttons["draft-project-selector"].exists, "It has gone where it goes")
    }

    @MainActor
    func testNewConversationWaitsForItsComputerAndOneComputerIsNotPicked() throws {
        let app = openNewPage("UE06_NEW_CONVERSATION_OFFLINE", page: Self.createdPage)
        assertItsComputerIsOffline("Your text is kept. Send it when the computer is back, or pick another one below.", in: app)
        XCTAssertEqual(app.buttons["draft-host-selector"].firstMatch.value as? String, "Offline")
        attachScreenshot(named: "UE06_NewConversation_Offline")

        let alone = openNewPage("UE06_NEW_CONVERSATION_ONE_COMPUTER", page: Self.createdPage)
        assertItsComputerIsOffline("Your text is kept. Send it when the computer is back.", in: alone)
        XCTAssertTrue(alone.buttons["draft-project-selector"].exists)
        XCTAssertFalse(alone.buttons["draft-host-selector"].exists, "With one computer there is nothing to pick")
    }

    @MainActor
    func testPlusOfAProjectOpensTheNewConversationPage() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let app = launchLiveApp(serverPort: server.port)
        let sidebar = app.buttons[PocketIonAccessibilityID.Home.sidebarButton]
        XCTAssertTrue(sidebar.waitForExistence(timeout: 10))
        sidebar.tap()
        let plus = app.buttons["btn-add-conv-sample_app_ai"]
        XCTAssertTrue(plus.waitForExistence(timeout: 12))
        plus.tap()

        XCTAssertTrue(app.descendants(matching: .any)[Self.createdPage].firstMatch.waitForExistence(timeout: 6))
        XCTAssertEqual(newPagePart("new-page-title", in: app).label, "What should we build?")
        assertOnlyTheNameInTheBar("New conversation", in: app)
        XCTAssertEqual(app.buttons["draft-project-selector"].firstMatch.label, "Project, sample_app_ai")
        XCTAssertFalse(app.buttons["draft-host-selector"].exists, "With one computer there is nothing to pick")
    }

    @MainActor
    private func assertItsComputerIsOffline(_ line: String, in app: XCUIApplication, at sourceLine: UInt = #line) {
        XCTAssertEqual(newPagePart("new-page-title", in: app).label, "MacBook Pro is offline", line: sourceLine)
        XCTAssertEqual(newPagePart("new-page-line", in: app).label, line, line: sourceLine)
        XCTAssertTrue(app.buttons[Self.retry].exists, line: sourceLine)
        assertOnlyTheNameInTheBar("New conversation", in: app, line: sourceLine)
        let input = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        XCTAssertEqual(input.placeholderValue, "Ask anything…", "A first message can't wait in a queue", line: sourceLine)
        input.tap()
        input.typeText("A page for refunds")
        let send = app.buttons[PocketIonAccessibilityID.Composer.send].firstMatch
        XCTAssertTrue(send.waitForExistence(timeout: 5), line: sourceLine)
        XCTAssertFalse(send.isEnabled, "Nothing can be sent now", line: sourceLine)
    }

    /// The pill as it is drawn. What can be touched around it may count as its frame.
    @MainActor
    private func pillFrame(_ identifier: String, in app: XCUIApplication) -> CGRect {
        let touched = app.buttons[identifier].firstMatch.frame
        return touched.insetBy(dx: 0, dy: (touched.height - 32) / 2)
    }

    @MainActor
    private func openNewPage(_ scene: String, page: String = AntigravityInteractiveUITests.draftPage, largestText: Bool = false) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-showcase", scene]
        if largestText {
            app.launchArguments += ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        }
        app.launch()
        XCTAssertTrue(
            app.descendants(matching: .any)[page].firstMatch.waitForExistence(timeout: 12),
            "\(scene) must show the middle of a page that wasn't sent"
        )
        return app
    }

    @MainActor
    private func newPagePart(_ identifier: String, in app: XCUIApplication) -> XCUIElement {
        app.staticTexts[identifier].firstMatch
    }

    @MainActor
    private func assertOnlyTheNameInTheBar(_ name: String, in app: XCUIApplication, line: UInt = #line) {
        XCTAssertEqual(app.staticTexts["chat-nav-title"].firstMatch.label, name, line: line)
        XCTAssertFalse(app.buttons["btn-chat-header-host-info"].exists, "Nothing under the name until it was sent", line: line)
    }
}
