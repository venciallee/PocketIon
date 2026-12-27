import XCTest

/// Speaking: hold it and let go, or tap and go on without the finger. Samples record nothing.
final class PocketIonWatchVoiceTests: PocketIonWatchTestCase {
    // MARK: - WTC-07: Hold to reply

    func testWTC07_HoldToReplySendsWhenTheFingerLifts() {
        let app = launchWatchApp(verifyScene: "W03_CHAT_STREAM")
        let pill = app.buttons["watch.chat.voiceFab"]
        XCTAssertTrue(pill.waitForExistence(timeout: 8))

        pill.press(forDuration: 1.2)
        XCTAssertTrue(
            waitForTextAnywhere("Use one thousand per second", in: app, timeout: 8),
            "What was said becomes a message of this conversation"
        )
        XCTAssertFalse(app.buttons["watch.voice.send"].exists, "The page is back")
        XCTAssertEqual(app.staticTexts["watch.frame.pageTitle"].label, "Add rate limiter")
    }

    func testWTC07_ReplyPageSaysWhomYouSpeakTo() {
        let app = launchWatchApp(verifyScene: "W07_VOICE_INPUT")
        XCTAssertTrue(app.staticTexts["watch.voice.whom"].waitForExistence(timeout: 8))
        XCTAssertEqual(app.staticTexts["watch.voice.whom"].label, "To Add rate limiter")
        XCTAssertEqual(app.staticTexts["watch.voice.heading"].label, "Tap to send")
        XCTAssertEqual(app.staticTexts["watch.voice.help"].label, "Take your time.")
        XCTAssertEqual(app.staticTexts["watch.frame.pageTitle"].label, "Reply")

        app.buttons["watch.voice.cancel"].tap()
        XCTAssertTrue(app.buttons["watch.chat.voiceFab"].waitForExistence(timeout: 4))
        XCTAssertFalse(waitForTextAnywhere("Use one thousand per second", in: app, timeout: 3), "Thrown away")
    }

    // MARK: - WTC-14: Hold to speak on Home

    /// The row of a task that was just spoken.
    private func newTaskRow(in app: XCUIApplication) -> XCUIElement {
        app.buttons
            .matching(NSPredicate(format: "label CONTAINS %@ OR label CONTAINS %@", "New task,", "Health check"))
            .firstMatch
    }

    func testWTC14_HoldToSpeakOnHomeStartsATask() {
        let app = launchWatchApp(verifyScene: "W01_SESSIONS")
        let control = app.buttons["watch.home.voiceButton"]
        XCTAssertTrue(control.waitForExistence(timeout: 8))

        control.press(forDuration: 1.2)
        XCTAssertTrue(waitForTextAnywhere("Health check", in: app, timeout: 8), "The task shows what was said")
        XCTAssertEqual(app.staticTexts["watch.home.title"].label, "PocketIon")
        XCTAssertFalse(app.buttons["watch.voice.send"].exists)
    }

    func testWTC14_TapGoesOnWithoutTheFinger() {
        let app = launchWatchApp(verifyScene: "W01_SESSIONS")
        let control = app.buttons["watch.home.voiceButton"]
        XCTAssertTrue(control.waitForExistence(timeout: 8))

        control.tap()
        let heading = app.staticTexts["watch.voice.heading"]
        XCTAssertTrue(heading.waitForExistence(timeout: 4))
        XCTAssertEqual(heading.label, "Tap to send")
        XCTAssertEqual(app.staticTexts["watch.voice.whom"].label, "On MacBook Pro")
        XCTAssertEqual(app.staticTexts["watch.home.title"].label, "New task")
        app.buttons["watch.voice.send"].tap()
        XCTAssertTrue(waitForTextAnywhere("Health check", in: app, timeout: 8))
    }

    func testWTC14_SlidingOffThrowsItAway() {
        let app = launchWatchApp(verifyScene: "W01_SESSIONS")
        let control = app.buttons["watch.home.voiceButton"]
        XCTAssertTrue(control.waitForExistence(timeout: 8))

        let middle = control.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        middle.press(forDuration: 1, thenDragTo: middle.withOffset(CGVector(dx: 0, dy: 90)))
        XCTAssertFalse(newTaskRow(in: app).waitForExistence(timeout: 3), "Nothing is sent")
        XCTAssertFalse(app.buttons["watch.voice.send"].exists, "The page is back")
        XCTAssertTrue(control.isHittable)
    }

    func testWTC14_SaysWhenNothingWasUnderstood() {
        let app = launchWatchApp(verifyScene: "W01_SESSIONS", extraArguments: ["--watch-voice-outcome", "nothing"])
        let control = app.buttons["watch.home.voiceButton"]
        XCTAssertTrue(control.waitForExistence(timeout: 8))
        control.press(forDuration: 1.2)
        XCTAssertTrue(waitForTextAnywhere("Didn’t catch that", in: app, timeout: 6))
        let gone = NSPredicate(format: "exists == false")
        XCTAssertEqual(
            XCTWaiter().wait(for: [XCTNSPredicateExpectation(predicate: gone, object: newTaskRow(in: app))], timeout: 8),
            .completed,
            "The row goes by itself"
        )
    }

    func testWTC14_WhatWasNotSentCanBeSentAgain() {
        let app = launchWatchApp(verifyScene: "W01_SESSIONS", extraArguments: ["--watch-voice-outcome", "lost"])
        let control = app.buttons["watch.home.voiceButton"]
        XCTAssertTrue(control.waitForExistence(timeout: 8))
        control.press(forDuration: 1.2)
        let lost = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Not sent")).firstMatch
        XCTAssertTrue(lost.waitForExistence(timeout: 6))
        XCTAssertTrue(lost.label.contains("Send again"), lost.label)
        lost.tap()
        XCTAssertTrue(waitForTextAnywhere("Health check", in: app, timeout: 8), "The second time it arrives")
    }

    // MARK: - WTC-15: The complication starts a new task

    func testWTC15_ComplicationDeepLinkOpensVoiceNewTask() {
        let app = launchWatchApp(
            verifyScene: "W01_SESSIONS",
            deepLink: "pocketion-watch://voice"
        )
        let heading = app.staticTexts["watch.voice.heading"]
        XCTAssertTrue(heading.waitForExistence(timeout: 8))
        XCTAssertEqual(heading.label, "Tap to send", "It listens without a finger")
        XCTAssertEqual(app.staticTexts["watch.home.title"].label, "New task")
        XCTAssertTrue(app.buttons["watch.voice.cancel"].exists)
        XCTAssertTrue(app.buttons["watch.voice.send"].exists)
    }

    // MARK: - WTC-16: A call, or the wrist goes down

    func testWTC16_InterruptedRecordingIsKeptAndNotSent() {
        let app = launchWatchApp(verifyScene: "W01_SESSIONS", deepLink: "pocketion-watch://voice")
        XCTAssertTrue(app.staticTexts["watch.voice.heading"].waitForExistence(timeout: 8))

        XCUIDevice.shared.press(.home)
        app.activate()
        XCTAssertTrue(app.staticTexts["watch.voice.heading"].waitForExistence(timeout: 8), "What was said is still there")
        XCTAssertEqual(app.staticTexts["watch.voice.heading"].label, "Tap to send")
        app.buttons["watch.voice.send"].tap()
        XCTAssertTrue(waitForTextAnywhere("Health check", in: app, timeout: 8), "You decide when it goes")
    }
}
