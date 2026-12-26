import XCTest

/// Waiting for something, nothing there, and it failed: one ring, one kind of grey bars, one card.
///
/// An extension, so that `verification/ios-simulator-runner.py` can select these tests like the others of the class.
extension AntigravityInteractiveUITests {

    private static let normalText = "UICTContentSizeCategoryL"
    private static let largeText = "UICTContentSizeCategoryAccessibilityL"

    // MARK: The parts

    func testWaitingAndEmptyPartsKeepTheirSizesInLightAndDarkAndWithLargeText() {
        for text in [Self.normalText, Self.largeText] {
            for appearance in ["light", "dark"] {
                let app = launchWaitingAndEmpty(appearance: appearance, text: text)
                let name = "\(appearance)_\(text == Self.normalText ? "100" : "200")"
                assertRings(in: app, name)
                assertBars(in: app, isNormalText: text == Self.normalText, name)
                assertCards(in: app, isNormalText: text == Self.normalText, name)
                attachPictures(of: app, named: "Waiting_And_Empty_\(name)")
                app.terminate()
            }
        }
    }

    private func assertRings(in app: XCUIApplication, _ name: String) {
        for (identifier, size) in [("inline", 14.0), ("row", 16.0), ("alone", 22.0), ("still", 22.0)] {
            let ring = part("showcase-ring-\(identifier)", in: app)
            XCTAssertTrue(ring.waitForExistence(timeout: 10), "\(name): the ring \(identifier)")
            XCTAssertEqual(ring.frame.width, size, accuracy: 0.5, "\(name): the ring \(identifier)")
            XCTAssertEqual(ring.frame.height, size, accuracy: 0.5, "\(name): the ring \(identifier)")
            XCTAssertEqual(ring.label, "Loading files", name)
        }
    }

    /// Five rows, as high as the rows they stand for, and one thing for VoiceOver.
    private func assertBars(in app: XCUIApplication, isNormalText: Bool, _ name: String) {
        for (identifier, row, label) in [("one", 52.0, "Loading branches"), ("two", 60.0, "Loading automations")] {
            let bars = part("showcase-bars-\(identifier)", in: app)
            XCTAssertTrue(bars.waitForExistence(timeout: 5), "\(name): the bars \(identifier)")
            XCTAssertEqual(bars.label, label, name)
            // XCTest lists the shapes too. Only what has a name of its own would be read.
            let named = bars.descendants(matching: .any).matching(NSPredicate(format: "label != ''"))
            XCTAssertEqual(named.count, 0, "\(name): the bars must be read as one thing")
            if isNormalText {
                XCTAssertEqual(bars.frame.height, 5 * row + 2, accuracy: 2, "\(name): five rows of \(row)")
            } else {
                XCTAssertGreaterThan(bars.frame.height, 5 * row + 4, "\(name): the rows must grow with the text")
            }
        }
    }

    private func assertCards(in app: XCUIApplication, isNormalText: Bool, _ name: String) {
        let failed = part("showcase-card-failed", in: app)
        let retrying = part("showcase-card-retrying", in: app)
        XCTAssertTrue(failed.waitForExistence(timeout: 5), name)
        let retry = app.buttons["showcase-btn-retry"].firstMatch
        let working = app.buttons["showcase-btn-retrying"].firstMatch

        XCTAssertEqual(retry.label, "Retry", name)
        XCTAssertEqual(working.label, "Retry", "\(name): it keeps its name while it works")
        XCTAssertEqual(working.value as? String, "Loading Retry", name)
        XCTAssertEqual(working.frame.width, retry.frame.width, accuracy: 0.5, "\(name): the ring must not change the button")
        XCTAssertEqual(working.frame.height, retry.frame.height, accuracy: 0.5, "\(name): the ring must not change the button")
        XCTAssertEqual(retrying.frame.height, failed.frame.height, accuracy: 0.5, "\(name): the card stays as it is")

        let words = failed.staticTexts
            .matching(NSPredicate(format: "label BEGINSWITH %@", "Couldn’t load automations")).firstMatch
        XCTAssertTrue(words.exists, name)
        XCTAssertTrue(words.label.contains("MacBook Pro didn’t answer."), "\(name): the reason is read with it: \(words.label)")
        if isNormalText {
            XCTAssertEqual(words.frame.minY - failed.frame.minY, 16 + 28 + 8, accuracy: 1, "\(name): edge, badge, room")
            XCTAssertEqual(retry.frame.minY - words.frame.maxY, 16, accuracy: 1, "\(name): room above the button")
            XCTAssertEqual(retry.frame.height, 44, accuracy: 0.5, name)
            XCTAssertEqual(failed.frame.maxY - retry.frame.maxY, 16, accuracy: 1, "\(name): room below the button")
        }
        for (card, button) in [
            ("failed", "retry"), ("retrying", "retrying"), ("empty", "new"), ("no-matches", "clear"),
        ] {
            let box = part("showcase-card-\(card)", in: app)
            let action = app.buttons["showcase-btn-\(button)"].firstMatch
            XCTAssertTrue(action.exists, "\(name): the button of \(card)")
            XCTAssertGreaterThanOrEqual(action.frame.height, 44, "\(name): \(card) is too small to touch")
            XCTAssertGreaterThanOrEqual(action.frame.minX, box.frame.minX, "\(name): \(card)")
            XCTAssertLessThanOrEqual(action.frame.maxX, box.frame.maxX, "\(name): \(card)")
            XCTAssertLessThanOrEqual(box.frame.maxX, app.frame.width, "\(name): \(card)")
        }
    }

    /// Nothing for a moment, then a ring, after two seconds its words, after ten the way out, which starts anew.
    func testWaitingSaysWhatItWaitsForAndThenOffersAWayOut() throws {
        let app = launchWaitingAndEmpty()
        let button = app.buttons["showcase-btn-wait"].firstMatch
        XCTAssertTrue(button.waitForExistence(timeout: 10))
        let content = app.staticTexts["showcase-wait-content"].firstMatch
        XCTAssertTrue(content.exists)
        let ring = part("showcase-wait-ring", in: app)
        let says = app.staticTexts["loading-says"].firstMatch
        let wayOut = app.buttons["btn-loading-way-out"].firstMatch

        let began = Date()
        tapOnScreen(button.frame)
        XCTAssertTrue(ring.waitForExistence(timeout: 5))
        XCTAssertFalse(content.exists, "Never the ring and the content")
        XCTAssertTrue(says.waitForExistence(timeout: 8))
        XCTAssertGreaterThanOrEqual(Date().timeIntervalSince(began), 2, "The words come after two seconds")
        XCTAssertEqual(says.label, "Connecting to MacBook Pro")
        XCTAssertTrue(wayOut.waitForExistence(timeout: 16))
        XCTAssertGreaterThanOrEqual(Date().timeIntervalSince(began), 10, "The way out comes after ten seconds")
        XCTAssertEqual(wayOut.label, "Retry")
        XCTAssertTrue(ring.exists && says.exists, "What came before stays")
        attachScreenshot(named: "Waiting_Way_Out")

        tapOnScreen(wayOut.frame)
        XCTAssertTrue(waitForNonExistence(wayOut, timeout: 5), "It was used: the wait is counted anew")
        XCTAssertTrue(ring.exists, "The ring stays")

        tapOnScreen(button.frame)
        XCTAssertTrue(content.waitForExistence(timeout: 5))
        XCTAssertTrue(waitForNonExistence(ring, timeout: 3))
        XCTAssertFalse(says.exists || wayOut.exists)
    }

    /// The ring says that something goes on, so it turns with Reduce Motion too. The bars then stand still.
    func testRingsTurnAndBarsFollowReduceMotion() throws {
        let app = launchWaitingAndEmpty()
        let ring = part("showcase-ring-alone", in: app)
        XCTAssertTrue(ring.waitForExistence(timeout: 10))
        let bars = part("showcase-bars-one", in: app)
        XCTAssertLessThan(bars.frame.maxY, app.frame.height)
        XCTAssertTrue(waitUntilResting(bars, for: 1))
        func isMoving(_ part: XCUIElement) throws -> Bool {
            let place = part.frame.insetBy(dx: 1, dy: 1)
            let pictures = try (0..<5).map { _ in
                Thread.sleep(forTimeInterval: 0.27)
                return try greysOnScreen(in: place, of: app)
            }
            return Set(pictures).count > 1
        }
        XCTAssertTrue(try isMoving(ring), "The ring must turn")
        XCTAssertFalse(try isMoving(part("showcase-ring-still", in: app)), "Off the screen it stands still")
        XCTAssertEqual(try isMoving(bars), !UIAccessibility.isReduceMotionEnabled)
    }

    // MARK: On the pages

    /// 500 and 403 are never “No automations yet”. The card stays while it is tried again.
    func testAutomationsSayWhyTheyAreNotThere() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.setAnswer(to: "GetSidecars", "ListAutomations", status: 500)
        let app = launchLiveApp(serverPort: server.port)
        openAutomations(in: app)

        let failed = part("automations-not-loaded", in: app)
        XCTAssertTrue(failed.waitForExistence(timeout: 30), server.requestLogSnapshot(last: 12))
        let new = app.buttons["btn-empty-new-automation"].firstMatch
        XCTAssertFalse(new.exists, "A failed answer is not an empty list")
        XCTAssertTrue(text(beginningWith: "Couldn’t load automations", in: failed).exists)
        attachScreenshot(named: "Automations_Failed")

        server.setAnswer(to: "GetSidecars", "ListAutomations", status: 403)
        let retry = app.buttons["btn-state-action"].firstMatch
        XCTAssertEqual(retry.label, "Retry")
        retry.tap()
        let refused = part("automations-refused-card", in: app)
        XCTAssertTrue(refused.waitForExistence(timeout: 30), server.requestLogSnapshot(last: 12))
        XCTAssertFalse(new.exists, "A refused answer is not an empty list")
        XCTAssertTrue(text(beginningWith: "MacBook-Pro-Live refused access", in: refused).exists)
        attachScreenshot(named: "Automations_Refused")

        server.setAnswer(to: "GetSidecars", "ListAutomations", status: 200, after: 3)
        XCTAssertTrue(waitUntilResting(retry, for: 0.6))
        let place = retry.frame
        tapOnScreen(retry.frame)
        XCTAssertTrue(
            waitUntilCondition(timeout: 3) { retry.exists && (retry.value as? String) == "Loading Retry" },
            "The button must say that it works"
        )
        XCTAssertTrue(refused.exists, "The card stays while it is tried again")
        XCTAssertFalse(part("automations-syncing-indicator", in: app).exists, "Never the card and the bars")
        XCTAssertEqual(retry.frame.width, place.width, accuracy: 0.5)
        attachScreenshot(named: "Automations_Retrying")
        XCTAssertTrue(new.waitForExistence(timeout: 30), "An answer without automations is an empty list")
        XCTAssertFalse(refused.exists)
        attachScreenshot(named: "Automations_Empty")
    }

    func testAutomationsOfAComputerThatIsGoneSayThatItIsOffline() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.setAnswer(to: "GetSidecars", "ListAutomations", status: 500)
        let app = launchLiveApp(serverPort: server.port)
        let hostPill = app.buttons["host-switcher-pill"].firstMatch
        XCTAssertTrue(hostPill.waitForExistence(timeout: 20))
        XCTAssertTrue(waitForTextContaining("MacBook-Pro-Live", in: app, timeout: 10))
        server.setSimulatedOffline(true)
        XCTAssertTrue(waitUntilCondition(timeout: 70) { (hostPill.value as? String) == "Offline" })
        openAutomations(in: app)

        let offline = part("automations-hosts-offline", in: app)
        XCTAssertTrue(offline.waitForExistence(timeout: 20))
        XCTAssertTrue(text(beginningWith: "MacBook-Pro-Live is offline", in: offline).exists)
        XCTAssertEqual(app.buttons["btn-state-action"].firstMatch.label, "Retry")
        XCTAssertFalse(app.buttons["btn-empty-new-automation"].exists, "Nobody knows whether there are any")
        attachScreenshot(named: "Automations_Offline")
    }

    /// A conversation whose messages can't be read is neither a new one nor one without messages. (A computer that
    /// refuses them over the local network counts as lost: that is the capsule's to say.)
    func testAConversationSaysWhyItsMessagesAreNotThere() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let reads = ["GetCascadeTrajectory", "StreamAgentStateUpdates"]
        reads.forEach { server.setAnswer(to: $0, status: 500) }
        let app = launchLiveApp(serverPort: server.port)
        XCTAssertTrue(openSampleReviewFromHome(in: app))

        let card = part("chat-load-failed", in: app)
        XCTAssertTrue(card.waitForExistence(timeout: 30), server.requestLogSnapshot(last: 12))
        XCTAssertTrue(text(beginningWith: "Couldn’t load the conversation", in: card).exists)
        XCTAssertFalse(part("chat-empty-ready-card", in: app).exists, "It isn’t a new conversation")
        XCTAssertFalse(part("chat-empty-history-card", in: app).exists, "A failed answer is not an empty one")
        attachScreenshot(named: "Conversation_Failed")

        // It fails once more, and late. The app also reads by itself: messages would take the card away before the tap.
        reads.forEach { server.setAnswer(to: $0, status: 500, after: 2) }
        let retry = app.buttons["btn-chat-load-retry"].firstMatch
        XCTAssertTrue(
            waitUntilCondition(timeout: 30) {
                guard let button = try? retry.snapshot(), button.label == "Retry" else { return false }
                tapOnScreen(button.frame)
                return waitUntilCondition(timeout: 1.5) { (try? retry.snapshot())?.value as? String == "Loading Retry" }
            },
            "The card stays while it is tried again, and its button says so"
        )
        XCTAssertTrue(
            waitUntilCondition(timeout: 30) {
                guard let button = try? retry.snapshot() else { return false }
                return (button.value as? String ?? "").isEmpty
            },
            "The try is over, and the button can be tapped again"
        )

        reads.forEach { server.setAnswer(to: $0, status: 200) }
        if let button = try? retry.snapshot() { tapOnScreen(button.frame) }
        XCTAssertTrue(
            part("step-user-0", in: app).waitForExistence(timeout: 30),
            "The messages take the place of the card. \(server.requestLogSnapshot(last: 12))"
        )
        XCTAssertFalse(card.exists)
        XCTAssertFalse(part("chat-empty-history-card", in: app).exists)
    }

    func testArtifactsThatWereRefusedAreNotCalledEmpty() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.setArtifacts([], status: 403)
        let app = launchLiveApp(serverPort: server.port)
        XCTAssertTrue(openSampleReviewFromHome(in: app))
        app.buttons[PocketIonAccessibilityID.ChatMenu.moreButton].firstMatch.tap()
        let entry = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Artifacts")).firstMatch
        XCTAssertTrue(entry.waitForExistence(timeout: 5))
        entry.tap()

        let retry = app.buttons["btn-sheet-retry"].firstMatch
        XCTAssertTrue(retry.waitForExistence(timeout: 15), server.requestLogSnapshot(last: 12))
        let empty = part("overview-empty-state", in: app)
        XCTAssertFalse(empty.exists, "A refused answer is not an empty list")
        attachScreenshot(named: "Artifacts_Refused")

        server.setArtifacts([])
        retry.tap()
        XCTAssertTrue(empty.waitForExistence(timeout: 15), "An answer without artifacts is an empty list")
        XCTAssertFalse(retry.exists)
    }

    func testASearchWithoutMatchesNamesWhatWasTypedAndCanBeCleared() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let app = launchLiveApp(serverPort: server.port)
        let sidebar = app.buttons[PocketIonAccessibilityID.Home.sidebarButton]
        XCTAssertTrue(app.buttons["home-unread-cid-sample-review"].firstMatch.waitForExistence(timeout: 45))
        sidebar.tap()
        let search = app.buttons["btn-drawer-search"].firstMatch
        XCTAssertTrue(search.waitForExistence(timeout: 5))
        search.tap()
        let input = app.textFields["drawer-search-input"].firstMatch
        XCTAssertTrue(input.waitForExistence(timeout: 5))
        input.tap()
        input.typeText("zzqx")

        let card = part("sidebar-empty-search-state", in: app)
        XCTAssertTrue(card.waitForExistence(timeout: 5))
        XCTAssertTrue(text(beginningWith: "No matches for “zzqx”", in: card).exists)
        attachScreenshot(named: "Sidebar_No_Matches")
        app.buttons["btn-clear-search"].firstMatch.tap()
        XCTAssertTrue(waitForNonExistence(card, timeout: 5), "Everything is back")
    }

    // MARK: Helpers

    private func part(_ identifier: String, in app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any)[identifier].firstMatch
    }

    private func text(beginningWith words: String, in card: XCUIElement) -> XCUIElement {
        card.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", words)).firstMatch
    }

    private func openAutomations(in app: XCUIApplication) {
        let sidebar = app.buttons[PocketIonAccessibilityID.Home.sidebarButton]
        XCTAssertTrue(sidebar.waitForExistence(timeout: 20))
        sidebar.tap()
        let automations = app.buttons["drawer-nav-automations"]
        XCTAssertTrue(automations.waitForExistence(timeout: 5))
        automations.tap()
    }

    /// Sent to SpringBoard, it lands on the app in front all the same, and at once: XCTest would first wait until the
    /// app it was sent to is still, and a ring never is.
    private func tapOnScreen(_ place: CGRect) {
        XCUIApplication(bundleIdentifier: "com.apple.springboard")
            .coordinate(withNormalizedOffset: .zero)
            .withOffset(CGVector(dx: place.midX, dy: place.midY))
            .tap()
    }

    /// One picture per screen, from the top to the last card.
    private func attachPictures(of app: XCUIApplication, named name: String) {
        let screen = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        let last = part("showcase-card-no-matches", in: app)
        for page in 1...6 {
            attachScreenshot(named: "\(name)_\(page)")
            guard last.frame.maxY > app.frame.height else { return }
            screen.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.85)).press(
                forDuration: 0.05,
                thenDragTo: screen.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.15)),
                withVelocity: .default,
                thenHoldForDuration: 0.3
            )
        }
    }

    private func launchWaitingAndEmpty(
        appearance: String = "dark",
        text: String = AntigravityInteractiveUITests.normalText
    ) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = [
            "--ui-showcase", "waiting-and-empty", "--ui-appearance", appearance, "--ui-language", "en",
            "-UIPreferredContentSizeCategoryName", text,
        ]
        app.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
        app.launch()
        return app
    }
}
