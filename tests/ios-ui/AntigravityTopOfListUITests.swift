import XCTest

/// What stands on top of the oldest message (`v2-ds-top-of-list`), every state over the same message, on the real screen.
///
/// An extension, so that `verification/ios-simulator-runner.py` can select these tests like the others of the class.
extension AntigravityInteractiveUITests {

    private static let topOfListStates = [
        "nothing", "just-begun", "ring", "getting", "slow", "more", "failed", "offline", "beginning",
    ]

    func testEarlierMessagesTakeTheSameRoomInEveryState() throws {
        for size in ["UICTContentSizeCategoryL", "UICTContentSizeCategoryAccessibilityL"] {
            let app = launchTopOfList(["-UIPreferredContentSizeCategoryName", size])
            let tops = try Self.topOfListStates.map { state in
                let message = app.staticTexts["showcase-message-\(state)"].firstMatch
                XCTAssertTrue(message.waitForExistence(timeout: 10), "\(state) is missing")
                return message.frame.minY
            }
            let rooms = zip(tops.dropFirst(), tops).map { $0 - $1 }
            let least = try XCTUnwrap(rooms.min())
            let most = try XCTUnwrap(rooms.max())
            XCTAssertLessThanOrEqual(most - least, 0.5, "\(size): a state moves the message: \(rooms)")
            attachScreenshot(named: "Top_Of_List_\(size)")
            app.terminate()
        }
    }

    private static let endOfListStates = [
        "online", "trying", "offline", "syncing", "slow", "no-internet", "sign-in",
    ]

    func testEarlierMessagesSayWhatTheyDoAndWhatCanBeDoneIsAButton() {
        let app = launchTopOfList()
        for words in ["Earlier messages", "Couldn’t load earlier messages, Retry"] {
            let button = app.buttons[words].firstMatch
            XCTAssertTrue(button.waitForExistence(timeout: 10), "“\(words)” must be a button")
            XCTAssertGreaterThanOrEqual(button.frame.height, 44, "“\(words)” is too small to touch: \(button.frame)")
        }
        // XCTest also lists the text inside a row, without an identifier. VoiceOver reads the row only.
        func rows(saying words: String) -> Int {
            app.descendants(matching: .any).matching(NSPredicate(format: "identifier != '' AND label == %@", words)).count
        }
        // The ring alone says the same as the ring with its words.
        XCTAssertEqual(rows(saying: "Getting earlier messages"), 2)
        for words in ["Slow connection", "Earlier messages aren’t on this phone", "Beginning"] {
            XCTAssertEqual(rows(saying: words), 1, "“\(words)” must be said once")
            XCTAssertFalse(app.buttons[words].exists, "“\(words)” can’t be tapped")
        }
    }

    func testEndOfConversationStatesKeepTheSameHeight() throws {
        let app = launchTopOfList(["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryL"])
        let tops = try Self.endOfListStates.map { state in
            let message = app.staticTexts["showcase-end-message-\(state)"].firstMatch
            XCTAssertTrue(message.waitForExistence(timeout: 10), "\(state) end message is missing")
            return message.frame.minY
        }
        let rooms = zip(tops.dropFirst(), tops).map { $0 - $1 }
        let least = try XCTUnwrap(rooms.min())
        let most = try XCTUnwrap(rooms.max())
        XCTAssertLessThanOrEqual(most - least, 0.5, "An end state moves the message: \(rooms)")
        attachScreenshot(named: "End_Of_List_States")
    }

    /// Nothing says that a pull worked. One that failed says so once, with Retry.
    func testPullOnHomeSaysOnlyThatItFailed() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let app = launchLiveApp(serverPort: server.port)
        XCTAssertTrue(app.buttons["home-unread-cid-sample-review"].firstMatch.waitForExistence(timeout: 45))
        let toast = app.descendants(matching: .any)["pocketion-action-toast"].firstMatch
        let ring = app.descendants(matching: .any)["antigravity-pull-refresh-orb"].firstMatch

        let before = server.trajectoriesRefreshRequestCount()
        pullDown(from: 0.30)
        XCTAssertTrue(waitUntilCondition(timeout: 10) { server.trajectoriesRefreshRequestCount() > before })
        XCTAssertTrue(waitUntilCondition(timeout: 20) { !ring.exists }, "The ring must leave with the refresh")
        XCTAssertFalse(toast.waitForExistence(timeout: 1.5), "Nothing says that it worked")

        server.setConversationListFailing(true)
        pullDown(from: 0.30)
        XCTAssertTrue(
            toast.waitForExistence(timeout: 20),
            "A failed pull must say so (\(server.requestLogSnapshot(last: 12)))"
        )
        XCTAssertTrue(app.staticTexts["Couldn’t refresh"].firstMatch.exists)
        XCTAssertEqual(app.buttons["pocketion-action-toast-button"].firstMatch.label, "Retry")
        attachScreenshot(named: "Home_Refresh_Failed")
    }

    /// The list of a sheet can be pulled too. The sheet stays, and its last row says that it failed.
    func testArtifactsCanBePulledAndSayInTheLastRowThatItFailed() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.setArtifacts(["plan.md", "walkthrough.md"])
        let app = launchLiveApp(serverPort: server.port)
        XCTAssertTrue(openSampleReviewFromHome(in: app))
        app.buttons[PocketIonAccessibilityID.ChatMenu.moreButton].firstMatch.tap()
        let entry = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Artifacts")).firstMatch
        XCTAssertTrue(entry.waitForExistence(timeout: 5))
        entry.tap()
        let sheet = app.descendants(matching: .any)["sheet_conversation_overview"].firstMatch
        XCTAssertTrue(sheet.waitForExistence(timeout: 5))
        let plan = sheet.descendants(matching: .any)
            .matching(NSPredicate(format: "label CONTAINS[c] %@", "plan")).firstMatch
        XCTAssertTrue(plan.waitForExistence(timeout: 10), "The list must be there before it is pulled")
        XCTAssertTrue(waitUntilResting(plan, for: 0.6, timeout: 6))

        func asked() -> Int {
            server.requestLogSnapshot(matching: " GetArtifactSnapshots ", last: 400).components(separatedBy: " | ").count
        }
        server.setArtifacts([], status: 500)
        let before = asked()
        pullDown(from: plan.frame.midY / app.frame.height, by: 0.3)
        XCTAssertTrue(waitUntilCondition(timeout: 10) { asked() > before }, "A pull must ask the computer again")
        XCTAssertTrue(sheet.exists, "A pull must not close the sheet")
        XCTAssertTrue(app.buttons["btn-sheet-last-row-retry"].firstMatch.waitForExistence(timeout: 10))
        XCTAssertTrue(plan.exists, "What was there stays")
        attachScreenshot(named: "Artifacts_Refresh_Failed")

        server.setArtifacts(["plan.md", "walkthrough.md"])
        app.buttons["btn-sheet-last-row-retry"].firstMatch.tap()
        XCTAssertTrue(
            waitForNonExistence(app.buttons["btn-sheet-last-row-retry"].firstMatch, timeout: 10),
            "The next good answer takes the words away"
        )
    }

    /// Sent to SpringBoard, it lands on the app in front all the same: XCTest would wait until the app it was sent to
    /// is still, and by then the ring and the toast are gone.
    func pullDown(from top: CGFloat, by distance: CGFloat = 0.48) {
        let screen = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        screen.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: top)).press(
            forDuration: 0.05,
            thenDragTo: screen.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: min(top + distance, 0.95)))
        )
    }

    private func launchTopOfList(_ arguments: [String] = []) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-showcase", "top-of-list", "--ui-appearance", "dark"] + arguments
        app.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
        app.launch()
        return app
    }
}
