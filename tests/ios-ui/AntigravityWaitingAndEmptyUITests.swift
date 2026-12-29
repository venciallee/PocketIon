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
        for (identifier, height, label) in [("one", 52.0, "Loading branches"), ("two", 60.0, "Loading automations")] {
            let bars = part("showcase-bars-\(identifier)", in: app)
            XCTAssertTrue(bars.waitForExistence(timeout: 5), "\(name): the bars \(identifier)")
            XCTAssertEqual(bars.label, label, name)
            // XCTest lists the shapes too. Only what has a name of its own would be read.
            let named = bars.descendants(matching: .any).matching(NSPredicate(format: "label != ''"))
            XCTAssertEqual(named.count, 0, "\(name): the bars must be read as one thing")
            let row = part("showcase-row-\(identifier)", in: app).frame.height
            // One large line still has room in the lowest row, two don't.
            if isNormalText || identifier == "one" {
                XCTAssertEqual(row, height, accuracy: 0.5, "\(name): the row \(identifier)")
            } else {
                XCTAssertGreaterThan(row, height + 1, "\(name): the row must grow with its text")
            }
            XCTAssertEqual(bars.frame.height, 5 * row + 2, accuracy: 3, "\(name): five rows as high as the real one")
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
        XCTAssertEqual(working.value as? String, "Retrying", name)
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

    /// With messages on the page the same wait stands in a capsule over them. A long name gets shorter, Retry doesn't.
    func testTheCapsuleOverAChatOffersRetryBesideALongName() throws {
        let app = launchWaitingAndEmpty()
        let button = app.buttons["showcase-btn-wait"].firstMatch
        XCTAssertTrue(button.waitForExistence(timeout: 10))
        let capsule = part("showcase-wait-capsule", in: app)
        XCTAssertFalse(capsule.exists)
        let retry = app.buttons["btn-pill-retry"].firstMatch

        let began = Date()
        tapOnScreen(button.frame)
        XCTAssertTrue(capsule.waitForExistence(timeout: 5))
        XCTAssertEqual(capsule.label, "Connecting to MacBook Pro in the Small Studio Downstairs")
        XCTAssertFalse(retry.exists)
        XCTAssertGreaterThanOrEqual(
            capsule.frame.width,
            capsule.frame.height - 0.5,
            "Ring-only floating loading pill must stay circular instead of becoming a vertical capsule"
        )
        if Date().timeIntervalSince(began) < 1.8 {
            XCTAssertEqual(
                capsule.frame.width,
                capsule.frame.height,
                accuracy: 1.0,
                "Ring-only floating loading pill must be a circle"
            )
        }
        XCTAssertTrue(retry.waitForExistence(timeout: 16))
        XCTAssertGreaterThanOrEqual(Date().timeIntervalSince(began), 10, "The way out comes after ten seconds")
        XCTAssertEqual(retry.label, "Retry")
        XCTAssertTrue(waitUntilResting(retry))
        XCTAssertGreaterThanOrEqual(capsule.frame.minX, 16)
        XCTAssertLessThanOrEqual(capsule.frame.maxX, app.frame.width - 16)
        XCTAssertLessThan(retry.frame.maxX, capsule.frame.maxX)
        XCTAssertGreaterThanOrEqual(retry.frame.height, 44)
        XCTAssertGreaterThanOrEqual(retry.frame.width, 44)
        attachScreenshot(named: "Waiting_Capsule_Retry")

        tapOnScreen(retry.frame)
        XCTAssertTrue(waitForNonExistence(retry, timeout: 5), "It was used: the wait is counted anew")
        tapOnScreen(button.frame)
        XCTAssertTrue(waitForNonExistence(capsule, timeout: 5))
    }

    /// The word is only half as wide as in English.
    @MainActor
    func testRetryInTheCapsuleIsAsEasyToHitInChinese() throws {
        let app = launchWaitingAndEmpty(language: "zh-Hans")
        let button = app.buttons["showcase-btn-wait"].firstMatch
        XCTAssertTrue(button.waitForExistence(timeout: 10))
        tapOnScreen(button.frame)
        let retry = app.buttons["btn-pill-retry"].firstMatch
        XCTAssertTrue(retry.waitForExistence(timeout: 16))
        XCTAssertEqual(retry.label, "重试")
        XCTAssertGreaterThanOrEqual(retry.frame.height, 44)
        XCTAssertGreaterThanOrEqual(retry.frame.width, 44)
        attachScreenshot(named: "Waiting_Capsule_Retry_Chinese")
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
        let words = text(beginningWith: "Couldn’t load automations", in: failed)
        XCTAssertTrue(words.label.contains("MacBook-Pro-Live answered with an error."), words.label)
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
            waitUntilCondition(timeout: 3) { retry.exists && (retry.value as? String) == "Retrying" },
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
        let words = text(beginningWith: "Couldn’t load the conversation", in: card)
        XCTAssertTrue(words.exists)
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
                return waitUntilCondition(timeout: 1.5) { (try? retry.snapshot())?.value as? String == "Retrying" }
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

    /// Grey bars in the shape of messages, and what the page waits for. Never the bars and the messages.
    func testAConversationThatIsReadForTheFirstTimeShowsGreyBars() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let reads = ["GetCascadeTrajectory", "StreamAgentStateUpdates"]
        reads.forEach { server.setAnswer(to: $0, status: 500) }
        let app = launchLiveApp(serverPort: server.port)
        XCTAssertTrue(app.buttons["home-unread-cid-sample-review"].firstMatch.waitForExistence(timeout: 45))
        reads.forEach { server.setAnswer(to: $0, status: 200, after: 5) }
        XCTAssertTrue(openSampleReviewFromHome(in: app))

        let bars = part("chat-loading-messages", in: app)
        XCTAssertTrue(bars.waitForExistence(timeout: 10), server.requestLogSnapshot(last: 12))
        XCTAssertEqual(bars.label, "Loading messages")
        XCTAssertFalse(part("chat-loading-steps", in: app).exists, "The page waits, so no capsule says it once more")
        attachScreenshot(named: "Conversation_Loading")
        XCTAssertTrue(part("step-user-0", in: app).waitForExistence(timeout: 40), server.requestLogSnapshot(last: 12))
        XCTAssertFalse(bars.exists)
    }

    func testAConversationOfAComputerThatIsGoneSaysThatItIsOffline() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let reads = ["GetCascadeTrajectory", "StreamAgentStateUpdates"]
        reads.forEach { server.setAnswer(to: $0, status: 500) }
        let app = launchLiveApp(serverPort: server.port)
        let hostPill = app.buttons["host-switcher-pill"].firstMatch
        XCTAssertTrue(app.buttons["home-unread-cid-sample-review"].firstMatch.waitForExistence(timeout: 45))
        server.setSimulatedOffline(true)
        XCTAssertTrue(waitUntilCondition(timeout: 70) { (hostPill.value as? String) == "Offline" })
        XCTAssertTrue(openSampleReviewFromHome(in: app))

        let card = part("chat-offline-card", in: app)
        XCTAssertTrue(card.waitForExistence(timeout: 15), server.requestLogSnapshot(last: 12))
        XCTAssertTrue(text(beginningWith: "MacBook-Pro-Live is offline", in: card).exists)
        XCTAssertFalse(part("chat-offline-reconnecting-line", in: app).exists, "Once is enough")
        XCTAssertFalse(part("chat-empty-history-card", in: app).exists, "Nobody knows whether it is empty")
        attachScreenshot(named: "Conversation_Offline")

        server.setSimulatedOffline(false)
        reads.forEach { server.setAnswer(to: $0, status: 200) }
        // The app also looks for the computer by itself and may be faster than the tap.
        if let button = try? app.buttons["btn-chat-load-retry"].firstMatch.snapshot() { tapOnScreen(button.frame) }
        XCTAssertTrue(part("step-user-0", in: app).waitForExistence(timeout: 60), server.requestLogSnapshot(last: 12))
        XCTAssertFalse(card.exists)

        // With messages on the page the line at their end says it, and nothing above the composer repeats it.
        server.setSimulatedOffline(true)
        XCTAssertTrue(part("chat-offline-reconnecting-line", in: app).waitForExistence(timeout: 70), server.requestLogSnapshot(last: 12))
        XCTAssertFalse(app.buttons["chat-inline-error-retry"].firstMatch.waitForExistence(timeout: 6), "Once is enough")
        attachScreenshot(named: "Conversation_Offline_WithMessages")
    }

    func testBranchesThatFailedSayWhyAndAreTriedAgain() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.setBranches(["main", "feat/a"])
        server.setAnswer(to: "GetRepoInfos", status: 500)
        let app = launchLiveApp(serverPort: server.port)
        let project = part("home-project-selector", in: app)
        XCTAssertTrue(project.waitForExistence(timeout: 30))
        // No computer is asked about a cloud project.
        selectHomeProject("sample_app_ai", selector: project, in: app)
        let branch = part("home-branch-selector", in: app)
        XCTAssertTrue(branch.waitForExistence(timeout: 5))
        XCTAssertTrue(waitUntilResting(branch))
        branch.tap()
        assertCardStaysUntilTheAnswer(FailedPage(
            requests: ["GetRepoInfos"],
            card: "branch-picker-error-row",
            says: "Couldn’t load branches",
            retry: "branch-picker-retry-button",
            comes: "home-branch-option-feat/a"
        ), server: server, in: app)
    }

    func testPluginsThatFailedSayWhyAndAreTriedAgain() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.setAnswer(to: "GetAllPlugins", "GetCustomizationsCatalog", status: 500)
        let app = launchLiveApp(serverPort: server.port)
        let sidebar = app.buttons[PocketIonAccessibilityID.Home.sidebarButton]
        XCTAssertTrue(sidebar.waitForExistence(timeout: 20))
        sidebar.tap()
        let plugins = app.buttons["drawer-nav-customizations"]
        XCTAssertTrue(plugins.waitForExistence(timeout: 5))
        plugins.tap()
        assertCardStaysUntilTheAnswer(FailedPage(
            requests: ["GetAllPlugins", "GetCustomizationsCatalog"],
            card: "customizations-status-card",
            says: "Couldn’t load plugins",
            comes: "plugin-row-plugin-github"
        ), server: server, in: app)
    }

    func testFoldersThatFailedSayWhyAndAreTriedAgain() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.setAnswer(to: "ReadDir", status: 500)
        let app = launchLiveApp(serverPort: server.port)
        XCTAssertTrue(app.buttons["home-unread-cid-sample-review"].firstMatch.waitForExistence(timeout: 45))
        app.buttons[PocketIonAccessibilityID.Home.sidebarButton].tap()
        let newProject = app.buttons["btn-new-project"].firstMatch
        XCTAssertTrue(newProject.waitForExistence(timeout: 5))
        newProject.tap()
        let browse = app.buttons["btn-browse-folder"].firstMatch
        XCTAssertTrue(browse.waitForExistence(timeout: 10))
        browse.tap()
        assertCardStaysUntilTheAnswer(FailedPage(
            requests: ["ReadDir"],
            card: "folder-picker-error-state",
            says: "Couldn’t load folders",
            retry: "btn-sheet-last-row-retry",
            hasRingInButton: false,
            comes: "folder-picker-empty-state"
        ), server: server, in: app)
    }

    func testChangesThatFailedSayWhyAndAreTriedAgain() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.setAnswer(to: "GetTrajectoryFileDiffs", "GetTurnDiff", status: 500)
        let app = launchLiveApp(serverPort: server.port)
        XCTAssertTrue(openSampleReviewFromHome(in: app))
        try openLink("pocketion://changes/cid-sample-review")
        assertCardStaysUntilTheAnswer(FailedPage(
            requests: ["GetTrajectoryFileDiffs", "GetTurnDiff"],
            card: "diff-load-failed",
            says: "Couldn’t load",
            retry: "btn-diff-retry",
            comes: "diff-empty-state"
        ), server: server, in: app)
    }

    /// Once its text is on the page, a plan stays readable without the computer.
    func testAPlanThatFailedIsTriedAgainAndItsTextStaysWithoutTheComputer() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let reads = ["ReadFile", "ReadArtifactFile", "GetRevisionArtifact"]
        server.setArtifacts(["implementation_plan.md"])
        server.addFile(
            Data("# Ledger plan\n\nMove the balances first.".utf8), uri: "file:///demo/brain/implementation_plan.md"
        )
        reads.forEach { server.setAnswer(to: $0, status: 500) }
        let app = launchLiveApp(serverPort: server.port)
        XCTAssertTrue(openSampleReviewFromHome(in: app))
        try openLink("pocketion://plan/cid-sample-review")

        let card = part("plan-load-failed", in: app)
        XCTAssertTrue(card.waitForExistence(timeout: 30), server.requestLogSnapshot(last: 12))
        XCTAssertTrue(text(beginningWith: "Couldn’t load the plan", in: card).exists)
        attachScreenshot(named: "Plan_Failed")
        reads.forEach { server.setAnswer(to: $0, status: 200, after: 2) }
        tapRetryAndSeeItWork("btn-plan-retry", in: app)
        XCTAssertTrue(card.exists, "The card stays while it is tried again")
        XCTAssertTrue(
            waitForTextContaining("Move the balances first.", in: app, timeout: 30), server.requestLogSnapshot(last: 12)
        )
        XCTAssertFalse(card.exists)

        server.setSimulatedOffline(true)
        XCUIDevice.shared.press(.home)
        app.activate()
        XCTAssertFalse(card.waitForExistence(timeout: 20), "What is on the page stays")
        XCTAssertTrue(waitForTextContaining("Move the balances first.", in: app, timeout: 5))
        attachScreenshot(named: "Plan_Offline")
    }

    func testBackgroundTasksThatFailedAreNotCalledEmpty() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.setAnswer(to: "ListBackgroundTasks", status: 500)
        let app = launchLiveApp(serverPort: server.port)
        XCTAssertTrue(openSampleReviewFromHome(in: app))
        app.buttons[PocketIonAccessibilityID.ChatMenu.moreButton].firstMatch.tap()
        let entry = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Background tasks")).firstMatch
        XCTAssertTrue(entry.waitForExistence(timeout: 5))
        entry.tap()
        assertCardStaysUntilTheAnswer(FailedPage(
            requests: ["ListBackgroundTasks"],
            card: "activity-failed",
            says: "Couldn’t load background tasks",
            retry: "btn-sheet-retry",
            comes: "activity-empty-state"
        ), server: server, in: app)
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
        server.setAnswer(to: "GetArtifactSnapshots", status: 200, after: 3)
        tapRetryAndSeeItWork("btn-sheet-retry", in: app)
        XCTAssertTrue(part("artifacts-failed", in: app).exists, "The card stays while it is tried again")
        XCTAssertFalse(part("sheet-skeleton", in: app).exists, "Never the card and the bars")
        XCTAssertTrue(empty.waitForExistence(timeout: 15), "An answer without artifacts is an empty list")
        XCTAssertFalse(retry.exists)
    }

    /// Typing cuts the read after Retry short. Then the next answer ends the wait.
    func testRetryInAddContextAlsoEndsWhenYouTypeMeanwhile() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.setAnswer(to: "ReadDir", "SearchWorkspaceFiles", status: 500)
        let app = launchLiveApp(serverPort: server.port)
        let project = part("home-project-selector", in: app)
        XCTAssertTrue(project.waitForExistence(timeout: 30))
        // No computer is asked about a cloud project.
        selectHomeProject("sample_app_ai", selector: project, in: app)
        XCTAssertTrue(openAddContextMenu(part(PocketIonAccessibilityID.Composer.addContext, in: app), in: app))
        app.buttons[PocketIonAccessibilityID.AddContext.files].tap()
        let card = part("ctx-workspace-error-banner", in: app)
        XCTAssertTrue(card.waitForExistence(timeout: 30), server.requestLogSnapshot(last: 12))

        // XCTest only types when nothing moves, and the ring does. So the key is tapped where it was.
        app.textFields["context-search-input"].firstMatch.tap()
        let key = app.keyboards.keys.matching(NSPredicate(format: "label ==[c] 'z'")).firstMatch
        XCTAssertTrue(key.waitForExistence(timeout: 5))
        XCTAssertTrue(waitUntilResting(key))
        let place = key.frame
        server.setAnswer(to: "ReadDir", "SearchWorkspaceFiles", status: 200, after: 4)
        tapRetryAndSeeItWork("btn-ctx-workspace-retry", in: app)
        tapOnScreen(place)
        let empty = part("ctx-workspace-empty-state", in: app)
        XCTAssertTrue(empty.waitForExistence(timeout: 20), server.requestLogSnapshot(last: 12))
        XCTAssertTrue(text(beginningWith: "No matches for", in: empty).exists)
        XCTAssertFalse(card.exists)

        server.setAnswer(to: "ReadDir", "SearchWorkspaceFiles", status: 500)
        tapOnScreen(place)
        XCTAssertTrue(card.waitForExistence(timeout: 20), server.requestLogSnapshot(last: 12))
        server.setAnswer(to: "ReadDir", "SearchWorkspaceFiles", status: 200, after: 3)
        tapRetryAndSeeItWork("btn-ctx-workspace-retry", in: app)
        XCTAssertTrue(empty.waitForExistence(timeout: 20), "Retry takes the next tap, too")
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

    private struct FailedPage {
        /// What it asks the computer for. All of it fails at first.
        let requests: [String]
        let card: String
        let says: String
        var retry = "btn-state-action"
        /// In the last row of a sheet the ring takes the place of the words and the button.
        var hasRingInButton = true
        /// What an answer brings.
        let comes: String
    }

    /// The card says why, stays with a ring in its button while it is tried again, and goes when the answer is there.
    private func assertCardStaysUntilTheAnswer(
        _ page: FailedPage, server: EmbeddedDesktopMockServer, in app: XCUIApplication
    ) {
        let card = part(page.card, in: app)
        XCTAssertTrue(card.waitForExistence(timeout: 30), server.requestLogSnapshot(last: 12))
        let words = text(beginningWith: page.says, in: card)
        XCTAssertTrue(words.exists, page.says)
        XCTAssertTrue(words.label.contains("MacBook-Pro-Live answered with an error."), words.label)
        let answer = part(page.comes, in: app)
        XCTAssertFalse(answer.exists, "A failed answer is not an empty one")
        attachScreenshot(named: "Failed_\(page.card)")

        page.requests.forEach { server.setAnswer(to: $0, status: 200, after: 3) }
        if page.hasRingInButton {
            tapRetryAndSeeItWork(page.retry, in: app)
        } else {
            let retry = app.buttons[page.retry].firstMatch
            XCTAssertEqual(retry.label, "Retry")
            XCTAssertTrue(waitUntilResting(retry, for: 0.6))
            tapOnScreen(retry.frame)
            let ring = card.descendants(matching: .any).matching(NSPredicate(format: "label == 'Loading'")).firstMatch
            XCTAssertTrue(ring.waitForExistence(timeout: 2.5), "The row must say that it works")
        }
        XCTAssertTrue(card.exists, "The card stays while it is tried again")
        XCTAssertTrue(answer.waitForExistence(timeout: 30), server.requestLogSnapshot(last: 12))
        XCTAssertFalse(card.exists)
        attachScreenshot(named: "Answered_\(page.card)")
    }

    private func tapRetryAndSeeItWork(_ identifier: String, in app: XCUIApplication) {
        let retry = app.buttons[identifier].firstMatch
        XCTAssertEqual(retry.label, "Retry")
        XCTAssertTrue(waitUntilResting(retry, for: 0.6))
        tapOnScreen(retry.frame)
        XCTAssertTrue(
            waitUntilCondition(timeout: 2.5) { (try? retry.snapshot())?.value as? String == "Retrying" },
            "The button must say that it works"
        )
    }

    /// As a widget or the Live Activity does it: the app that runs gets the link.
    private func openLink(_ link: String) throws {
        XCUIDevice.shared.system.open(try XCTUnwrap(URL(string: link)))
    }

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
        text: String = AntigravityInteractiveUITests.normalText,
        language: String = "en"
    ) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = [
            "--ui-showcase", "waiting-and-empty", "--ui-appearance", appearance, "--ui-language", language,
            "-UIPreferredContentSizeCategoryName", text,
        ]
        app.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
        app.launch()
        return app
    }
}
