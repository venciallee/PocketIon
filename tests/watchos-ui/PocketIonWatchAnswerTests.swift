import XCTest

/// What happens between the finger and the iPhone's word: nothing looks done before it is, and a no is seen.
final class PocketIonWatchAnswerTests: PocketIonWatchTestCase {
    /// Without `--watch-verify` a tap is not enough, as on a wrist.
    private func openForARealHold(_ scene: String, _ arguments: [String] = []) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["--watch-scene", scene] + arguments + ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        return app
    }

    private func waitForValue(_ value: String, of element: XCUIElement, timeout: TimeInterval = 4) -> Bool {
        let predicate = NSPredicate(format: "value == %@", value)
        return XCTWaiter().wait(for: [XCTNSPredicateExpectation(predicate: predicate, object: element)], timeout: timeout) == .completed
    }

    private func element(_ id: String, in app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any)[id].firstMatch
    }

    // MARK: - Hold to allow

    func testARefusedHoldDrainsAndSaysWhy() throws {
        let app = openForARealHold("approve", ["--watch-wrist-locked"])
        let allow = app.buttons["watch.approval.allow"]
        XCTAssertTrue(allow.waitForExistence(timeout: 8))
        allow.press(forDuration: 1.4)
        let toast = app.staticTexts["watch.toast.banner"]
        XCTAssertTrue(toast.waitForExistence(timeout: 4))
        XCTAssertEqual(toast.label, "Unlock your Watch to allow")
        XCTAssertTrue(waitForValue("0%", of: allow), "Green never stays for what was not allowed")
        XCTAssertTrue(try isWhite(allow, of: app))
        XCTAssertTrue(app.buttons["watch.approval.deny"].isEnabled, "You can still say no")
    }

    func testLettingGoEarlyAllowsNothing() {
        let app = openForARealHold("approve")
        let allow = app.buttons["watch.approval.allow"]
        XCTAssertTrue(allow.waitForExistence(timeout: 8))
        allow.press(forDuration: 0.3)
        XCTAssertTrue(waitForValue("0%", of: allow))
        XCTAssertFalse(app.staticTexts["watch.toast.banner"].exists)
        allow.press(forDuration: 1.4)
        XCTAssertTrue(allow.waitForNonExistence(timeout: 6), "A whole hold does")
    }

    /// The answer brings the next request of the same conversation. Nobody has allowed that one.
    func testTheNextRequestStartsFresh() throws {
        let app = openForARealHold("approve", ["--watch-next-ask"])
        let allow = app.buttons["watch.approval.allow"]
        XCTAssertTrue(allow.waitForExistence(timeout: 8))
        allow.press(forDuration: 1.4)
        let next = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "make step-1")).firstMatch
        XCTAssertTrue(next.waitForExistence(timeout: 6), "The next request has its own command")
        XCTAssertTrue(waitForValue("0%", of: allow), "Its button is not green")
        XCTAssertTrue(try isWhite(allow, of: app))
        XCTAssertTrue(app.buttons["watch.approval.deny"].isEnabled)
        allow.press(forDuration: 1.4)
        XCTAssertTrue(allow.waitForNonExistence(timeout: 6), "It can be answered, too")
    }

    func testDenyOfOneIsNotTheDenyOfTheNext() {
        let app = openForARealHold("approve", ["--watch-next-ask"])
        let deny = app.buttons["watch.approval.deny"]
        XCTAssertTrue(deny.waitForExistence(timeout: 8))
        deny.tap()
        let next = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "make step-1")).firstMatch
        XCTAssertTrue(next.waitForExistence(timeout: 6))
        XCTAssertTrue(deny.waitForExistence(timeout: 4))
        XCTAssertTrue(deny.isEnabled, "It is not being sent")
    }

    /// Under a finger that holds, another request takes the page. Neither is allowed.
    func testAHoldDoesNotGoOverToAnotherRequest() {
        let app = openForARealHold("approve", ["--watch-asks-change", "0.5"])
        let allow = app.buttons["watch.approval.allow"]
        XCTAssertTrue(allow.waitForExistence(timeout: 8))
        allow.press(forDuration: 1.6)
        XCTAssertFalse(app.staticTexts["watch.toast.banner"].waitForExistence(timeout: 1.5), "Nothing was allowed")
        XCTAssertTrue(allow.exists)
    }

    func testDenyShowsThatItIsOnItsWay() {
        let app = launchWatchApp(verifyScene: "W08_APPROVAL_NOTIFICATION", extraArguments: ["--watch-answer-delay", "3"])
        let deny = app.buttons["watch.approval.deny"]
        XCTAssertTrue(deny.waitForExistence(timeout: 8))
        deny.tap()
        XCTAssertTrue(waitForValue("Sending", of: deny, timeout: 2.5))
        XCTAssertFalse(deny.isEnabled, "Once is enough")
        XCTAssertTrue(app.buttons["watch.chat.voiceFab"].waitForExistence(timeout: 8))
    }

    /// Who has gone elsewhere is not pulled back by an answer that comes late.
    func testALateDenyLeavesYouWhereYouAre() {
        let app = launchWatchApp(verifyScene: "W08_APPROVAL_NOTIFICATION", extraArguments: ["--watch-answer-delay", "4"])
        XCTAssertTrue(app.buttons["watch.approval.deny"].waitForExistence(timeout: 8))
        app.buttons["watch.approval.deny"].tap()
        app.buttons["watch.nav.back"].tap()
        XCTAssertTrue(app.staticTexts["watch.home.title"].waitForExistence(timeout: 3))
        XCTAssertFalse(app.buttons["watch.chat.voiceFab"].waitForExistence(timeout: 6))
        XCTAssertTrue(app.staticTexts["watch.home.title"].exists)
    }

    func testAFileThatIsWholeOnTheWatchCanBeAllowedHere() {
        for (kind, question) in [("file", "Allow access to this path?"), ("webpage", "Allow fetching this URL?"), ("download", "trace.zip")] {
            let app = launchWatchApp(verifyScene: "W08_APPROVAL_NOTIFICATION", approvalCase: kind)
            let title = app.staticTexts["watch.approval.title"]
            XCTAssertTrue(title.waitForExistence(timeout: 8), kind)
            XCTAssertTrue(title.label.contains(question), "\(kind): \(title.label)")
            XCTAssertTrue(app.buttons["watch.approval.allow"].exists, kind)
        }
        let input = launchWatchApp(verifyScene: "W08_APPROVAL_NOTIFICATION", approvalCase: "non-command")
        XCTAssertTrue(input.staticTexts["watch.approval.title"].waitForExistence(timeout: 8))
        XCTAssertFalse(input.buttons["watch.approval.allow"].exists)
    }

    // MARK: - A question

    func testAQuestionStaysUntilItsAnswerIsConfirmed() {
        let app = launchWatchApp(
            verifyScene: "W03_CHAT_STREAM", extraArguments: ["--watch-scene", "question", "--watch-answer-delay", "3"]
        )
        let options = app.buttons.matching(identifier: "watch.question.option")
        XCTAssertTrue(options.firstMatch.waitForExistence(timeout: 8))
        options.firstMatch.tap()
        XCTAssertFalse(
            element("watch.chat.live", in: app).waitForExistence(timeout: 1.5), "Nobody knows yet that the work goes on"
        )
        XCTAssertTrue(app.staticTexts["watch.question.text"].exists)
        XCTAssertTrue(element("watch.question.answered", in: app).waitForExistence(timeout: 6))
    }

    // MARK: - A refused sign-in

    func testARefusedSignInIsNeitherOfflineNorEmpty() {
        let app = launchWatchApp(verifyScene: "W01_SESSIONS", extraArguments: ["--watch-scene", "home-refused"])
        XCTAssertTrue(waitForTextAnywhere("Sign in needed", in: app, timeout: 8))
        XCTAssertFalse(waitForTextAnywhere("offline,", in: app, timeout: 1))

        let empty = launchWatchApp(verifyScene: "W01_SESSIONS", extraArguments: ["--watch-scene", "home-refused-empty"])
        XCTAssertTrue(waitForTextAnywhere("Sign in on iPhone", in: empty, timeout: 8))
        XCTAssertFalse(waitForTextAnywhere("No active agents", in: empty, timeout: 1))

        let chinese = launchWatchApp(
            verifyScene: "W01_SESSIONS", language: "zh-Hans", extraArguments: ["--watch-scene", "home-refused-empty"]
        )
        XCTAssertFalse(waitForTextAnywhere("没有活跃的 Agent", in: chinese, timeout: 2))
    }

    func testAnApprovalSaysThatTheSignInIsMissing() {
        let app = launchWatchApp(
            verifyScene: "W08_APPROVAL_NOTIFICATION", extraArguments: ["--watch-link-state", "sign-in"]
        )
        let reason = element("watch.approval.blockedReason", in: app)
        XCTAssertTrue(reason.waitForExistence(timeout: 8))
        XCTAssertEqual(reason.label, "Sign in on iPhone")
        XCTAssertFalse(app.buttons["watch.approval.allow"].isEnabled)
    }

    // MARK: - Without an iPhone

    /// Nobody hears you then, so the system's page takes the words, and says what they are for.
    func testWithoutAnIPhoneTheMicOpensTheSystemsPage() {
        let app = launchWatchApp(verifyScene: "W01_SESSIONS", extraArguments: ["--watch-scene", "home-no-iphone"])
        let mic = app.buttons["watch.home.voiceButton"]
        XCTAssertTrue(mic.waitForExistence(timeout: 8))
        mic.tap()
        let words = NSPredicate(format: "placeholderValue == %@", "Say what the agent should do.")
        let field = app.textViews.matching(words).firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 10))
        field.typeText("Add tests")
        // Cancel and Done have the language of the Watch, not of the app.
        app.navigationBars.buttons.element(boundBy: 1).tap()
        XCTAssertTrue(field.waitForNonExistence(timeout: 6))
        XCTAssertTrue(waitForTextAnywhere("Add tests", in: app, timeout: 6), "It waits for the iPhone, in sight")
    }

    // MARK: - VoiceOver

    func testTheTwoControlsOfHomeSayWhatTheyAre() {
        let app = launchWatchApp(verifyScene: "W01_SESSIONS", extraArguments: ["--watch-scene", "home"])
        XCTAssertTrue(app.buttons["watch.home.voiceButton"].waitForExistence(timeout: 8))
        XCTAssertEqual(app.buttons["watch.home.voiceButton"].label, "New task by voice")
        XCTAssertEqual(app.buttons["watch.home.devicesButton"].label, "MacBook Pro, online")
    }
}
