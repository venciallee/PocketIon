import XCTest

/// A conversation and its questions: what a person reads, taps and sends there.
final class PocketIonWatchConversationTests: PocketIonWatchTestCase {
    /// Rings stand still in samples, or the test would wait for them. `moves` lets them turn, for a recording.
    private func open(_ scene: String, language: String = "en", moves: Bool = false) -> XCUIApplication {
        launchWatchApp(
            verifyScene: "W03_CHAT_STREAM", language: language,
            extraArguments: ["--watch-scene", scene] + (moves ? ["--watch-moves"] : [])
        )
    }

    private func words(_ beginning: String, in app: XCUIApplication) -> XCUIElement {
        app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", beginning)).firstMatch
    }

    private func element(_ id: String, in app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any)[id].firstMatch
    }

    private func bottomOfControls(in app: XCUIApplication) -> CGFloat {
        app.buttons["watch.nav.back"].frame.maxY
    }

    /// The label of a thing that changes in place.
    private func waitForLabel(_ part: String, of element: XCUIElement, timeout: TimeInterval = 5) -> Bool {
        let predicate = NSPredicate(format: "label CONTAINS %@", part)
        return XCTWaiter().wait(
            for: [XCTNSPredicateExpectation(predicate: predicate, object: element)], timeout: timeout
        ) == .completed
    }

    // MARK: - Reading

    func testConversationSaysItsNameTheWorkAndWhatHappensNow() {
        let app = open("chat")
        XCTAssertTrue(words("Burst limits are in", in: app).waitForExistence(timeout: 8))
        XCTAssertEqual(app.staticTexts["watch.frame.pageTitle"].label, "Add rate limiter")
        XCTAssertEqual(app.buttons["watch.chat.voiceFab"].label, "Reply by voice")
        XCTAssertEqual(element("watch.chat.work", in: app).label, "Worked 39 seconds, 1 failed")
        XCTAssertEqual(element("watch.chat.lastStep", in: app).label, "Ran go test ./ratelimit")
        XCTAssertEqual(element("watch.chat.live", in: app).label, "Running load test…")
    }

    func testConversationInChinese() {
        let app = open("chat", language: "zh-Hans")
        XCTAssertTrue(words("Burst limits are in", in: app).waitForExistence(timeout: 8))
        XCTAssertEqual(app.buttons["watch.chat.voiceFab"].label, "用语音回复")
        XCTAssertTrue(element("watch.chat.work", in: app).label.contains("失败"))
    }

    func testConversationOpensAtTheWorkOfTheLastTurn() {
        let app = open("chat-latest")
        let work = element("watch.chat.work", in: app)
        XCTAssertTrue(work.waitForExistence(timeout: 8))
        let gap = work.frame.minY - bottomOfControls(in: app)
        XCTAssertGreaterThanOrEqual(gap, 0, "It isn't under the buttons")
        XCTAssertLessThan(gap, 24, "It is the first thing on the page")
    }

    func testLongReplyEndsInACardThatSaysWhereTheRestIs() {
        let app = open("chat-full-reply")
        let card = app.buttons["watch.chat.fullReply"]
        XCTAssertTrue(card.waitForExistence(timeout: 8))
        XCTAssertTrue(card.label.contains("Full reply") && card.label.contains("1,240 words"), card.label)

        card.tap()
        XCTAssertTrue(waitForLabel("On iPhone or Mac", of: card), card.label)
        XCTAssertEqual(app.staticTexts["watch.frame.pageTitle"].label, "Add rate limiter", "No page opens")
        XCTAssertTrue(waitForLabel("1,240 words", of: card, timeout: 8), "And after three seconds it is as before")
    }

    func testFilesOfAConversationAreCardsAndOpenElsewhere() {
        let app = open("chat-more-files")
        let first = app.buttons.matching(identifier: "watch.chat.fileCard").firstMatch
        XCTAssertTrue(first.waitForExistence(timeout: 8))
        XCTAssertTrue(first.label.contains("batch.go"), first.label)
        first.tap()
        XCTAssertTrue(waitForLabel("On iPhone or Mac", of: first), first.label)

        let more = element("watch.chat.moreFiles", in: app)
        for _ in 0..<4 where !more.isHittable { app.swipeUp() }
        XCTAssertEqual(more.label, "2 more on iPhone")
    }

    func testWithoutIPhoneACardSaysThatNothingOpened() {
        let app = open("chat-done-no-iphone")
        let card = app.buttons.matching(identifier: "watch.chat.fileCard").firstMatch
        XCTAssertTrue(card.waitForExistence(timeout: 8))
        card.tap()
        XCTAssertTrue(waitForLabel("No iPhone", of: card), card.label)
    }

    func testFilesThatDidNotComeSaySo() {
        let app = open("chat-files-fail")
        XCTAssertTrue(app.buttons["watch.chat.retryFiles"].waitForExistence(timeout: 8))
    }

    func testMessagesThatArriveWhileReadingAreAnnounced() {
        let app = open("chat-new")
        let pill = app.buttons["watch.chat.newMessages"]
        XCTAssertTrue(pill.waitForExistence(timeout: 10))
        XCTAssertEqual(pill.label, "2 new")
        pill.tap()
        XCTAssertTrue(pill.waitForNonExistence(timeout: 5))
        XCTAssertTrue(words("The limiter is merged", in: app).waitForExistence(timeout: 5))
    }

    func testEarlierMessagesComeInAboveTheLineBeingRead() {
        let app = open("chat-motion", moves: true)
        let earlier = words("I will add a token bucket", in: app)
        XCTAssertTrue(earlier.waitForExistence(timeout: 10), "They load by themselves")
        let reply = words("The limiter is merged", in: app)
        let gap = reply.frame.minY - bottomOfControls(in: app)
        XCTAssertGreaterThan(gap, 0)
        XCTAssertLessThan(gap, 60, "Only the work of this turn is over it, as when the page opened")

        for _ in 0..<5 where !earlier.isHittable { app.swipeDown(velocity: .slow) }
        XCTAssertTrue(earlier.isHittable, "And further up is what came before")
    }

    func testWalkingInAnsweringAndComingBack() {
        let app = open("flow-motion", moves: true)
        let row = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Add rate limiter")).firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 8))
        row.tap()
        let review = app.buttons["watch.chat.reviewButton"]
        XCTAssertTrue(review.waitForExistence(timeout: 6))
        XCTAssertTrue(words("Tests pass.", in: app).exists)
        review.tap()
        let deny = app.buttons["watch.approval.deny"]
        XCTAssertTrue(deny.waitForExistence(timeout: 6))
        deny.tap()
        XCTAssertTrue(app.buttons["watch.chat.voiceFab"].waitForExistence(timeout: 6), "Tell it what to do instead")
        app.buttons["watch.nav.back"].tap()
        XCTAssertTrue(app.buttons["watch.home.voiceButton"].waitForExistence(timeout: 6))
    }

    func testWithoutIPhoneEarlierMessagesSayWhatTheyNeed() {
        let app = open("chat-earlier-no-iphone")
        XCTAssertTrue(element("watch.chat.earlierNeedsPhone", in: app).waitForExistence(timeout: 8))
        XCTAssertFalse(app.buttons["watch.chat.retryEarlier"].exists)
    }

    // MARK: - Waiting for you

    func testReviewOpensTheApproval() {
        let app = open("chat-ask")
        let review = app.buttons["watch.chat.reviewButton"]
        XCTAssertTrue(review.waitForExistence(timeout: 8))
        XCTAssertGreaterThanOrEqual(review.frame.height, 44, "Review pill must have a real 44 pt vertical hit target")
        XCTAssertTrue(element("watch.chat.need", in: app).label.hasPrefix("Needs approval"))
        XCTAssertFalse(app.buttons["watch.chat.voiceFab"].exists, "One thing to do")
        review.tap()
        XCTAssertTrue(app.buttons["watch.approval.deny"].waitForExistence(timeout: 6))
    }

    func testNeedsApprovalLineOpensTheApproval() {
        let app = open("chat-ask")
        let need = element("watch.chat.need", in: app)
        XCTAssertTrue(need.waitForExistence(timeout: 8))
        XCTAssertTrue(need.label.hasPrefix("Needs approval"))
        need.tap()
        XCTAssertTrue(app.buttons["watch.approval.deny"].waitForExistence(timeout: 6))
    }

    func testWhatOnlyTheComputerCanAnswerSaysSo() {
        let app = open("chat-computer")
        XCTAssertTrue(words("This one can only be answered on your computer.", in: app).waitForExistence(timeout: 8))
        XCTAssertTrue(app.buttons["watch.chat.voiceFab"].exists)
    }

    // MARK: - Questions

    func testATapAnswersAQuestion() {
        let app = open("question")
        let options = app.buttons.matching(identifier: "watch.question.option")
        XCTAssertTrue(options.firstMatch.waitForExistence(timeout: 8))
        XCTAssertEqual(app.staticTexts["watch.question.text"].label, "Which limit for staging?")
        XCTAssertEqual(app.buttons["watch.chat.answerPill"].label, "Hold to answer")
        XCTAssertGreaterThanOrEqual(options.firstMatch.frame.height, 44)
        XCTAssertTrue(options.firstMatch.label.contains("Recommended"))

        options.firstMatch.tap()
        XCTAssertTrue(element("watch.question.answered", in: app).waitForExistence(timeout: 6))
        XCTAssertTrue(element("watch.question.chosen", in: app).label.contains("1,000 a second"))
        XCTAssertEqual(element("watch.chat.live", in: app).label, "Working…")
        XCTAssertTrue(app.buttons["watch.chat.voiceFab"].exists)
        XCTAssertFalse(options.firstMatch.exists)
    }

    func testWithoutIPhoneAQuestionCannotBeAnswered() {
        let app = open("question-no-iphone")
        let blocked = element("watch.question.blocked", in: app)
        XCTAssertTrue(blocked.waitForExistence(timeout: 8))
        XCTAssertEqual(blocked.label, "Needs iPhone to answer")
        XCTAssertFalse(app.buttons.matching(identifier: "watch.question.option").firstMatch.isEnabled)
        XCTAssertFalse(app.buttons["watch.chat.answerPill"].exists)
        XCTAssertTrue(app.buttons["watch.chat.cut"].exists)
    }

    func testQuestionsWithMoreThanTheWatchCanAskGoToTheIPhone() {
        let app = open("question-pick-several")
        XCTAssertTrue(app.buttons["watch.chat.onIPhone"].waitForExistence(timeout: 8))
        XCTAssertEqual(element("watch.question.limit", in: app).label, "Pick any of 6")
        XCTAssertFalse(app.buttons.matching(identifier: "watch.question.option").firstMatch.exists)
    }

    // MARK: - Your own messages

    func testAWaitingMessageSaysForWhat() {
        let app = open("chat-queued")
        XCTAssertTrue(element("watch.chat.queuedTail", in: app).waitForExistence(timeout: 8))
        XCTAssertEqual(element("watch.chat.queuedTail", in: app).label, "Queued · for iPhone")
        XCTAssertEqual(element("watch.chat.cachedLabel", in: app).label, "Cached · 8 minutes ago")
    }

    func testAMessageThatWasNotSentCanBeSentAgain() {
        let app = open("chat-not-sent")
        let again = app.buttons["watch.chat.sendAgain"]
        XCTAssertTrue(again.waitForExistence(timeout: 8))
        XCTAssertGreaterThanOrEqual(again.frame.height, 44)
        again.tap()
        XCTAssertTrue(again.waitForNonExistence(timeout: 6))
        XCTAssertTrue(waitForTextAnywhere("Use the system accent color", in: app))
    }

    func testAStoppedTurnCanBeTriedAgain() {
        let app = open("chat-stopped")
        let retry = app.buttons["watch.chat.retryTurn"]
        XCTAssertTrue(retry.waitForExistence(timeout: 8))
        XCTAssertTrue(words("The model is busy.", in: app).exists)
        retry.tap()
        XCTAssertTrue(retry.waitForNonExistence(timeout: 6))
    }

    // MARK: - Nothing to show

    func testAConversationTheWatchDoesNotHave() {
        let app = open("chat-missing")
        let retry = app.buttons["watch.chat.unavailable.retry"]
        XCTAssertTrue(retry.waitForExistence(timeout: 10))
        XCTAssertEqual(app.staticTexts["watch.frame.pageTitle"].label, "Conversation")
        XCTAssertTrue(words("Can’t show this one", in: app).exists)
        XCTAssertFalse(app.buttons["watch.chat.voiceFab"].exists, "Nobody would hear it")
    }

    func testSignedOutIsNeverAnEmptyConversation() {
        let app = open("chat-sign-in")
        XCTAssertTrue(app.buttons["watch.chat.unavailable.retry"].waitForExistence(timeout: 10))
        XCTAssertTrue(words("Sign in on iPhone", in: app).exists)
        XCTAssertFalse(words("Can’t show this one", in: app).exists)
    }

    func testANewConversationIsEmpty() {
        let app = open("chat-empty")
        XCTAssertTrue(element("watch.chat.empty", in: app).waitForExistence(timeout: 8))
        XCTAssertEqual(element("watch.chat.empty", in: app).label, "No messages yet")
    }
}
