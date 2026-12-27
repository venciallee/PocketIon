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

    /// The composer of a conversation gets higher with more lines. Neither the list of commands nor a toast may cover it.
    func testSuggestionsAndToastKeepClearOfAHighComposer() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let app = launchLiveApp(serverPort: server.port)
        XCTAssertTrue(openSampleReviewFromHome(in: app))
        let input = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        let box = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.box].firstMatch
        XCTAssertTrue(input.waitForExistence(timeout: 8))
        input.tap()
        input.typeText("one\ntwo\nthree\n/zzz")
        let list = app.descendants(matching: .any)["composer-slash-popup"].firstMatch
        XCTAssertTrue(list.waitForExistence(timeout: 5))
        settle()
        XCTAssertEqual(box.frame.minY - list.frame.maxY, 8, accuracy: 1, "The list stands 8 above the composer")
        XCTAssertEqual(list.frame.minX, 16, accuracy: 1)

        input.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 4))
        XCTAssertTrue(waitForNonExistence(list, timeout: 4))
        app.buttons[PocketIonAccessibilityID.ChatMenu.moreButton].tap()
        let pin = app.buttons["Pin"].firstMatch
        XCTAssertTrue(pin.waitForExistence(timeout: 5))
        settle()
        pin.tap()
        let toast = app.descendants(matching: .any)["pocketion-action-toast"].firstMatch
        XCTAssertTrue(toast.waitForExistence(timeout: 5))
        XCTAssertLessThanOrEqual(toast.frame.maxY, box.frame.minY, "The toast must not cover what is being written")
        attachScreenshot(named: "Popup_Toast_Above_High_Composer")
    }

    func testAToastOnHomeKeepsClearOfTheComposer() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let app = launchLiveApp(serverPort: server.port)
        let row = app.buttons["home-unread-cid-sample-review"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 45), "Home must list the conversation")
        _ = app.buttons["home-running-cid-arch-research"].firstMatch.waitForExistence(timeout: 10)
        XCTAssertTrue(waitUntilResting(row))
        row.press(forDuration: 1.2)
        let pin = app.buttons["Pin"].firstMatch
        XCTAssertTrue(pin.waitForExistence(timeout: 5))
        settle()
        pin.tap()

        // It stays for three seconds, and the tap waits until nothing moves: measured at once, and only once.
        let toast = app.descendants(matching: .any)["pocketion-action-toast"].firstMatch
        var place = CGRect.null
        XCTAssertTrue(waitUntilCondition(timeout: 5) {
            guard let shown = try? toast.snapshot() else { return false }
            place = shown.frame
            return true
        })
        let box = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.box].firstMatch
        XCTAssertTrue(box.exists)
        XCTAssertLessThan(place.maxY, box.frame.minY, "The toast must not cover the composer")
        attachScreenshot(named: "Popup_Toast_On_Home")
    }

    // MARK: Banner

    func testABannerHasOneButtonAndAWayToCloseIt() {
        let app = launchPopup("banners")
        let banner = app.descendants(matching: .any)["showcase-banner-warning"].firstMatch
        XCTAssertTrue(banner.waitForExistence(timeout: 8))
        let words = banner.staticTexts.firstMatch
        XCTAssertTrue(
            words.label.contains("runs an older version") && words.label.contains("Some actions may not work"),
            "VoiceOver must read both lines in one go (\(words.label))"
        )
        let action = banner.buttons["How to update"].firstMatch
        let close = banner.buttons["Close"].firstMatch
        XCTAssertTrue(action.exists && close.exists)
        XCTAssertEqual(banner.buttons.count, 2, "One button, and ×")
        XCTAssertEqual(banner.frame.minX, 16, accuracy: 1)
        // Drawn 36 high; what a finger can hit is 44, and that is the frame a test sees.
        XCTAssertGreaterThanOrEqual(action.frame.height, 43.5)
        XCTAssertGreaterThanOrEqual(close.frame.width, 43.5)
        XCTAssertGreaterThanOrEqual(close.frame.height, 43.5)
        attachScreenshot(named: "Popup_Banners")
    }

    func testATapOnTheVersionBannerLeadsToTheDiagnostics() {
        let app = launchPopup("banners")
        let banner = app.descendants(matching: .any)["banner-desktop-version-compat"].firstMatch
        XCTAssertTrue(banner.waitForExistence(timeout: 8))
        XCTAssertEqual(banner.buttons["btn-compat-banner-action"].firstMatch.label, "Retry")
        XCTAssertEqual(banner.buttons["btn-compat-banner-dismiss"].firstMatch.label, "Close")
        XCTAssertFalse(app.buttons["Copy diagnostics"].exists, "A banner has one button")
        settle()
        banner.buttons["banner-desktop-version-compat-open"].firstMatch.tap()

        let copy = app.buttons["btn-compat-sheet-copy-diagnostics"].firstMatch
        XCTAssertTrue(copy.waitForExistence(timeout: 5), "The words of the banner open the versions")
        XCTAssertEqual(app.buttons["btn-sheet-action"].firstMatch.label, "Check again")
        settle()
        attachScreenshot(named: "Popup_Banner_Versions")
        copy.tap()
        XCTAssertTrue(waitForNonExistence(copy, timeout: 5), "The sheet closes, so that the toast is seen")
        let toast = app.descendants(matching: .any)["pocketion-action-toast"].firstMatch
        XCTAssertTrue(toast.waitForExistence(timeout: 5))
        XCTAssertTrue(toast.label.contains("Copied") || toast.staticTexts["Copied"].exists)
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
        let list = app.descendants(matching: .any)["composer-slash-popup"].firstMatch
        let box = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.box].firstMatch
        settle()
        XCTAssertEqual(box.frame.minY - list.frame.maxY, 8, accuracy: 1, "The list stands 8 above the composer")
        attachScreenshot(named: "Popup_Suggestions_Empty")

        input.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 3))
        XCTAssertTrue(waitForNonExistence(empty, timeout: 4), "With the letters gone the commands are back")
        XCTAssertTrue(list.exists)

        input.typeText(XCUIKeyboardKey.delete.rawValue)
        XCTAssertTrue(waitForNonExistence(list, timeout: 4), "Deleting the / closes the list")
    }

    // MARK: Full screen

    func testEveryFullScreenViewHasCloseAtTheLeftAndShareAtTheRight() {
        let views: [(popup: String, close: String, share: String)] = [
            ("table", "markdown-table-close", "markdown-table-share"),
            ("long-text", "btn-long-text-close", "btn-long-text-share"),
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
                // It has no bar at the bottom, and once nothing was left for the rows: they existed without being seen.
                let row = app.descendants(matching: .any)["markdown-table-full-row-5"].firstMatch
                XCTAssertTrue(row.waitForExistence(timeout: 4), "The rows of the table must be there")
                XCTAssertGreaterThan(row.frame.minY, close.frame.maxY, "The rows stand under the bar")
                XCTAssertGreaterThan(row.frame.height, 20)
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

    /// Opened from the conversation it grows out of its card, and the system has a swipe of its own for that.
    func testATableOpenedFromTheChatClosesByASwipeOnlyFromItsTop() {
        let app = launchScene(["--ui-showcase", "table-names"])
        let expand = app.buttons["markdown-table-expand"].firstMatch
        XCTAssertTrue(expand.waitForExistence(timeout: 10))
        XCTAssertTrue(waitUntilResting(expand))
        expand.tap()
        let close = app.buttons["markdown-table-close"].firstMatch
        XCTAssertTrue(close.waitForExistence(timeout: 8))
        let row = app.descendants(matching: .any)["markdown-table-full-row-0"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 4), "The table must be drawn")
        XCTAssertGreaterThan(row.frame.minY, close.frame.maxY, "Its rows stand under the bar")
        settle()

        app.coordinate(withNormalizedOffset: CGVector(dx: 0.8, dy: 0.5))
            .press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.2, dy: 0.5)))
        settle()
        XCTAssertTrue(close.exists, "Moving the table sideways must not close it")

        drag(app, from: 0.35, to: 0.80)
        XCTAssertTrue(waitForNonExistence(close, timeout: 6), "At its top a swipe down closes the table")
        XCTAssertTrue(waitUntilCondition(timeout: 6) { expand.isHittable }, "It must lead back to the conversation")
    }

    func testCopyingAPictureSaysSoOverThePicture() {
        let app = launchPopup("picture")
        let more = app.buttons["image-preview-more"].firstMatch
        XCTAssertTrue(more.waitForExistence(timeout: 8))
        settle()
        more.tap()
        let copy = app.buttons["Copy file name"].firstMatch
        XCTAssertTrue(copy.waitForExistence(timeout: 5))
        settle()
        copy.tap()
        XCTAssertTrue(
            app.descendants(matching: .any)["pocketion-action-toast"].firstMatch.waitForExistence(timeout: 4),
            "The app's toast must show over a full-screen view"
        )
        XCTAssertTrue(app.buttons["image-preview-close"].firstMatch.exists)
    }

    /// In a sheet the toast would wait until the sheet is closed.
    func testAPictureOpenedFromALinkShowsTheToastOverIt() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let folder = "file:///Users/dev/sample_app_ai/"
        server.addFile(
            UIGraphicsImageRenderer(size: CGSize(width: 300, height: 200)).pngData { context in
                UIColor.systemTeal.setFill()
                context.fill(CGRect(x: 0, y: 0, width: 300, height: 200))
            },
            uri: folder + "Chart.png"
        )
        server.injectPCMessage(
            cascadeId: "cid-sample-review",
            userText: "Where is the chart?",
            assistantReply: "[Sample.xcodeproj](\(folder)Sample.xcodeproj)\n\n[Chart.png](\(folder)Chart.png)"
        )
        let app = launchLiveApp(serverPort: server.port, environment: ["ANTIGRAVITY_UITEST_KEEP_TOASTS": "1"])
        XCTAssertTrue(openSampleReviewFromHome(in: app))

        // What can't be shown is copied, and the app's one toast says so.
        let project = link("Sample.xcodeproj", in: app)
        XCTAssertTrue(project.waitForExistence(timeout: 15))
        XCTAssertTrue(waitUntilResting(project))
        tapStart(of: project)
        XCTAssertTrue(toast("Sample.xcodeproj", in: app).waitForExistence(timeout: 4), "Copying a path must say so")

        tapStart(of: link("Chart.png", in: app))
        let more = app.buttons["image-preview-more"].firstMatch
        XCTAssertTrue(more.waitForExistence(timeout: 20), "The link must open the picture")
        settle()
        more.tap()
        let copy = app.buttons["Copy path"].firstMatch
        XCTAssertTrue(copy.waitForExistence(timeout: 5))
        settle()
        copy.tap()
        XCTAssertTrue(toast("Path copied", in: app).waitForExistence(timeout: 4), "The toast must show over the picture")
        attachScreenshot(named: "Popup_Linked_Picture_Toast")
        app.buttons["image-preview-close"].firstMatch.tap()
        XCTAssertTrue(waitUntilCondition(timeout: 6) { project.isHittable }, "Close must lead back to the conversation")
    }

    private func link(_ name: String, in app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", name)).firstMatch
    }

    private func toast(_ words: String, in app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any)["pocketion-action-toast"].firstMatch
            .staticTexts.matching(NSPredicate(format: "label CONTAINS %@", words)).firstMatch
    }

    /// The text around a link can be as wide as the screen.
    private func tapStart(of element: XCUIElement) {
        element.coordinate(withNormalizedOffset: CGVector(dx: 0, dy: 0.5)).withOffset(CGVector(dx: 24, dy: 0)).tap()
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
