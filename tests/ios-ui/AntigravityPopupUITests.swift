import XCTest

/// Alerts, toasts, suggestions and full-screen views: what they say, and that they close.
///
/// An extension, so that `verification/ios-simulator-runner.py` can select these tests like the others of the class.
extension AntigravityInteractiveUITests {

    // MARK: Alerts

    func testDeletingAConversationAsksTheSameOnHomeAndInTheChat() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let app = launchLiveApp(serverPort: server.port)

        let row = app.buttons["home-unread-cid-sample-review"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 45), "Home must list the conversation")
        _ = app.buttons["home-running-cid-arch-research"].firstMatch.waitForExistence(timeout: 10)
        _ = waitUntilCondition(timeout: 2) { row.isHittable }
        row.press(forDuration: 1.2)
        let deleteInRowMenu = app.buttons["Delete"].firstMatch
        XCTAssertTrue(deleteInRowMenu.waitForExistence(timeout: 5), "A long press must open the menu of the row")
        settle()
        deleteInRowMenu.tap()
        assertAsksToDeleteTheConversation(app, from: "the row on Home")

        XCTAssertTrue(openSampleReviewFromHome(in: app), "Cancel must leave the conversation in the list")
        app.buttons[PocketIonAccessibilityID.ChatMenu.moreButton].tap()
        let deleteInChatMenu = app.buttons["Delete"].firstMatch
        XCTAssertTrue(deleteInChatMenu.waitForExistence(timeout: 5), "The chat's menu must have Delete")
        settle()
        deleteInChatMenu.tap()
        assertAsksToDeleteTheConversation(app, from: "the chat")
    }

    func testDeletingAnAutomationNamesIt() {
        let app = launchScene(["--ui-verify", "automation-detail"])
        let menu = app.buttons["btn-detail-overflow-automation"].firstMatch
        XCTAssertTrue(menu.waitForExistence(timeout: 10), "The page of an automation must have a menu")
        menu.tap()
        let delete = app.buttons["Delete"].firstMatch
        XCTAssertTrue(delete.waitForExistence(timeout: 5), "The menu must have Delete")
        settle()
        delete.tap()

        let alert = app.alerts["Delete automation?"].firstMatch
        XCTAssertTrue(alert.waitForExistence(timeout: 5), "It must ask with the system's alert")
        let message = alert.staticTexts.matching(
            NSPredicate(format: "label BEGINSWITH '“' AND label ENDSWITH %@", "won’t run again, the conversations it started stay.")
        ).firstMatch
        XCTAssertTrue(message.exists, "The sentence must name the automation")
        assertTwoButtons(of: alert, action: "Delete")
        attachScreenshot(named: "Popup_Alert_Automation")
        alert.buttons["Cancel"].firstMatch.tap()
        XCTAssertTrue(waitForNonExistence(alert, timeout: 4))
        XCTAssertTrue(menu.exists, "Cancel must delete nothing")
    }

    private func assertAsksToDeleteTheConversation(_ app: XCUIApplication, from place: String) {
        let alert = app.alerts["Delete conversation?"].firstMatch
        XCTAssertTrue(alert.waitForExistence(timeout: 5), "Deleting from \(place) must ask first")
        XCTAssertTrue(
            alert.staticTexts["This conversation will be permanently deleted."].exists,
            "Deleting from \(place) must say what is lost"
        )
        assertTwoButtons(of: alert, action: "Delete")
        alert.buttons["Cancel"].firstMatch.tap()
        XCTAssertTrue(waitForNonExistence(alert, timeout: 4))
    }

    /// The system lists each button of an alert twice, one inside the other, so this counts their names.
    private func assertTwoButtons(of alert: XCUIElement, action: String) {
        XCTAssertEqual(Set(alert.buttons.allElementsBoundByIndex.map(\.label)), ["Cancel", action])
    }

    // MARK: Toast

    func testPinningOffersUndoInTheToast() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let app = launchLiveApp(serverPort: server.port)
        XCTAssertTrue(openSampleReviewFromHome(in: app))

        app.buttons[PocketIonAccessibilityID.ChatMenu.moreButton].tap()
        let pin = app.buttons["Pin"].firstMatch
        XCTAssertTrue(pin.waitForExistence(timeout: 5))
        settle()
        pin.tap()

        let undo = app.buttons["pocketion-action-toast-button"].firstMatch
        XCTAssertTrue(undo.waitForExistence(timeout: 5), "Pinning must say so, with Undo")
        XCTAssertEqual(undo.label, "Undo")
        XCTAssertFalse(app.alerts.firstMatch.exists, "What can be undone asks nothing before")
        undo.tap()

        app.buttons[PocketIonAccessibilityID.ChatMenu.moreButton].tap()
        XCTAssertTrue(
            app.buttons["Pin"].firstMatch.waitForExistence(timeout: 5),
            "After Undo the conversation is no longer pinned"
        )
    }

    // MARK: Suggestions

    func testSuggestionsStayOpenWhenNothingMatches() {
        let app = launchScene(["--ui-verify", "agents-home"])
        let input = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        XCTAssertTrue(input.waitForExistence(timeout: 10))
        input.tap()
        input.typeText("/zzz")

        let empty = app.staticTexts["composer-slash-empty"].firstMatch
        XCTAssertTrue(empty.waitForExistence(timeout: 5), "A list without a match must stay and say so")
        XCTAssertEqual(empty.label, "No matches for “zzz”")
        attachScreenshot(named: "Popup_Suggestions_Empty")

        input.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 3))
        XCTAssertTrue(waitForNonExistence(empty, timeout: 4), "With the letters gone the commands are back")
        XCTAssertTrue(app.descendants(matching: .any)["composer-slash-popup"].firstMatch.exists)

        input.typeText(XCUIKeyboardKey.delete.rawValue)
        XCTAssertTrue(
            waitForNonExistence(app.descendants(matching: .any)["composer-slash-popup"].firstMatch, timeout: 4),
            "Deleting the / closes the list"
        )
    }

    // MARK: Full screen

    func testEveryFullScreenViewHasCloseAtTheLeftAndShareAtTheRight() {
        let views: [(popup: String, close: String, share: String)] = [
            ("table", "markdown-table-close", "markdown-table-share"),
            ("long-text", "btn-long-text-close", "btn-long-text-share"),
            ("command-output", "btn-command-output-close", "btn-command-output-share"),
            ("picture", "image-preview-close", "image-preview-share"),
        ]
        for view in views {
            let app = launchPopup(view.popup)
            let close = app.buttons[view.close].firstMatch
            let share = app.buttons[view.share].firstMatch
            XCTAssertTrue(close.waitForExistence(timeout: 8), "\(view.popup) must open")
            XCTAssertTrue(share.waitForExistence(timeout: 4), "\(view.popup) must have Share")
            settle()

            if view.popup == "table" {
                XCTAssertTrue(
                    app.descendants(matching: .any)["markdown-table-full-row-0"].firstMatch.waitForExistence(timeout: 4),
                    "The rows of the table must be there"
                )
            }
            XCTAssertEqual(close.label, "Close")
            XCTAssertEqual(share.label, "Share")
            XCTAssertEqual(close.frame.minX, 16, accuracy: 1, "\(view.popup): Close is 16 from the edge")
            XCTAssertLessThan(close.frame.maxX, share.frame.minX)
            XCTAssertEqual(close.frame.midY, share.frame.midY, accuracy: 1)
            for button in [close, share] {
                XCTAssertGreaterThanOrEqual(button.frame.width, 43.5, "\(view.popup): \(button.label) is 44 wide")
                XCTAssertGreaterThanOrEqual(button.frame.height, 43.5, "\(view.popup): \(button.label) is 44 high")
            }
            attachScreenshot(named: "Popup_Full_Screen_\(view.popup)")
            close.tap()
            XCTAssertTrue(closed(in: app), "\(view.popup) must close by its button")
        }
    }

    func testAFullScreenTextClosesByASwipeOnlyFromItsTop() {
        let app = launchPopup("long-text")
        let close = app.buttons["btn-long-text-close"].firstMatch
        XCTAssertTrue(close.waitForExistence(timeout: 8))
        settle()

        // Down the text and halfway back: that scrolls, and must not close.
        drag(app, from: 0.75, to: 0.30)
        settle()
        drag(app, from: 0.40, to: 0.50)
        settle()
        XCTAssertTrue(close.exists, "Scrolling back up must not close the view")

        for _ in 0..<6 where close.exists {
            drag(app, from: 0.30, to: 0.85)
            settle()
        }
        XCTAssertTrue(closed(in: app), "At the top of the text a swipe down closes the view")
    }

    func testCopyingAPictureSaysSoOverThePicture() {
        let app = launchPopup("picture")
        let more = app.buttons["image-preview-more"].firstMatch
        XCTAssertTrue(more.waitForExistence(timeout: 8))
        settle()
        more.tap()
        let copy = app.buttons["Copy Filename"].firstMatch
        XCTAssertTrue(copy.waitForExistence(timeout: 5))
        settle()
        copy.tap()
        XCTAssertTrue(
            app.descendants(matching: .any)["pocketion-action-toast"].firstMatch.waitForExistence(timeout: 4),
            "The app's toast must show over a full-screen view"
        )
        XCTAssertTrue(app.buttons["image-preview-close"].firstMatch.exists)
    }

    // MARK: Helpers

    private func launchScene(_ arguments: [String]) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = arguments + ["--ui-appearance", "dark"]
        app.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
        app.launch()
        return app
    }

    private func launchPopup(_ popup: String) -> XCUIApplication {
        launchScene(["--ui-showcase", "popups", "--ui-popup", popup])
    }

    private func closed(in app: XCUIApplication) -> Bool {
        let behind = app.staticTexts["showcase-popup-closed"].firstMatch
        return waitUntilCondition(timeout: 6) { behind.exists && behind.isHittable }
    }

    private func drag(_ app: XCUIApplication, from start: CGFloat, to end: CGFloat) {
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: start))
            .press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: end)))
    }

    /// Lets a menu or a view that has just opened come to rest: a tap before that can be dropped.
    private func settle() {
        RunLoop.current.run(until: Date().addingTimeInterval(0.6))
    }
}
