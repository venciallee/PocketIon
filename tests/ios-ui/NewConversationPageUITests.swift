import XCTest

/// A new conversation and a new automation have no card (`v2-ios-automation-prompt`): a tile, a title and one line stand
/// in the middle between the bar and the two pills, and what doesn't fit scrolls.
extension AntigravityInteractiveUITests {
    private static let draftPage = "chat-pending-draft-card"
    private static let retry = "btn-draft-recheck-host"

    @MainActor
    func testNewAutomationStandsInTheMiddleWithoutACard() throws {
        let app = openNewPage("UE06_NEW_AUTOMATION")
        XCTAssertEqual(newPagePart("new-page-title", in: app).label, "Say what should run, and when")
        XCTAssertEqual(newPagePart("new-page-line", in: app).label, "The agent sets up the schedule with you.")
        XCTAssertFalse(app.buttons[Self.retry].exists, "Nothing to retry while the computer is there")
        assertOnlyTheNameInTheBar("New automation", in: app)

        let project = app.buttons["draft-project-selector"].firstMatch.frame
        let computer = app.buttons["draft-host-selector"].firstMatch.frame
        let box = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.box].firstMatch.frame
        XCTAssertEqual(project.minX, box.minX, accuracy: 0.5, "The pills start where the composer starts")
        XCTAssertEqual(project.height, 32, accuracy: 0.5)
        XCTAssertEqual(computer.height, 32, accuracy: 0.5)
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
        let app = openNewPage("UE06_NEW_CONVERSATION")
        XCTAssertEqual(newPagePart("new-page-title", in: app).label, "What should we build?")
        XCTAssertFalse(newPagePart("new-page-line", in: app).exists, "The title says it all")
        assertOnlyTheNameInTheBar("New conversation", in: app)

        let input = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        input.tap()
        input.typeText("A page for refunds")
        app.buttons[PocketIonAccessibilityID.Composer.send].firstMatch.tap()
        XCTAssertTrue(
            newPagePart("new-page-title", in: app).waitForNonExistence(timeout: 5),
            "The middle goes with the first message"
        )
        XCTAssertTrue(app.buttons["btn-chat-header-host-info"].waitForExistence(timeout: 5), "Now the bar says where it runs")
    }

    @MainActor
    private func openNewPage(_ scene: String, largestText: Bool = false) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-showcase", scene]
        if largestText {
            app.launchArguments += ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        }
        app.launch()
        XCTAssertTrue(
            app.descendants(matching: .any)[Self.draftPage].firstMatch.waitForExistence(timeout: 12),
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
