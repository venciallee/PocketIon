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

    func testEarlierMessagesSayWhatTheyDoAndWhatCanBeDoneIsAButton() {
        let app = launchTopOfList()
        for words in ["Earlier messages", "Couldn’t load earlier messages, Retry"] {
            let button = app.buttons[words].firstMatch
            XCTAssertTrue(button.waitForExistence(timeout: 10), "“\(words)” must be a button")
            XCTAssertGreaterThanOrEqual(button.frame.height, 44, "“\(words)” is too small to touch: \(button.frame)")
        }
        // The ring alone says the same as the ring with its words.
        XCTAssertEqual(app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Getting earlier messages")).count, 2)
        for words in ["Slow connection", "MacBook Pro is offline", "Beginning"] {
            XCTAssertEqual(app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", words)).count, 1, "“\(words)” must be said once")
            XCTAssertFalse(app.buttons[words].exists, "“\(words)” can’t be tapped")
        }
    }

    private func launchTopOfList(_ arguments: [String] = []) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-showcase", "top-of-list", "--ui-appearance", "dark"] + arguments
        app.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
        app.launch()
        return app
    }
}
