import CoreGraphics
import XCTest

/// Real watchOS Interactive XCUITest E2E Suite covering all 8 Apple Watch companion screens (`W01`..`W08`),
/// interactive journeys (`WTC-01`..`WTC-09`), wrist-unlock approval gating (`WTC-13`),
/// and top-right Voice New Task dispatch (`WTC-14`) on Apple Watch Simulator (`PocketIonWatch.app`).
@MainActor
final class PocketIonWatchUITests: XCTestCase {
    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    private func launchWatchApp(
        verifyScene: String,
        wristLocked: Bool = false,
        voiceInterrupted: Bool = false,
        approvalRisk: String? = nil,
        approvalCase: String? = nil,
        deepLink: String? = nil,
        extraArguments: [String] = []
    ) -> XCUIApplication {
        let app = XCUIApplication()
        var args = ["--watch-verify", verifyScene] + extraArguments
        if wristLocked {
            args.append("--watch-wrist-locked")
            app.launchEnvironment["POCKETION_WATCH_WRIST_LOCKED"] = "1"
        }
        if voiceInterrupted {
            args.append("--watch-voice-interrupted")
            app.launchEnvironment["POCKETION_WATCH_VOICE_INTERRUPTED"] = "1"
        }
        if let approvalRisk {
            args.append(contentsOf: ["--watch-approval-risk", approvalRisk])
            app.launchEnvironment["POCKETION_WATCH_APPROVAL_RISK"] = approvalRisk
        }
        if let approvalCase {
            args.append(contentsOf: ["--watch-approval-case", approvalCase])
            app.launchEnvironment["POCKETION_WATCH_APPROVAL_CASE"] = approvalCase
        }
        if let deepLink {
            args.append(contentsOf: ["--watch-deeplink", deepLink])
            app.launchEnvironment["POCKETION_WATCH_DEEPLINK"] = deepLink
        }
        app.launchArguments = args
        app.launchEnvironment["POCKETION_WATCH_VERIFY"] = verifyScene
        app.launch()
        return app
    }

    private func waitForTextAnywhere(
        _ substring: String,
        in app: XCUIApplication,
        timeout: TimeInterval = 5
    ) -> Bool {
        let predicate = NSPredicate(format: "label CONTAINS[c] %@", substring)
        return app.descendants(matching: .any).matching(predicate).firstMatch.waitForExistence(timeout: timeout)
    }

    /// The v2 changes screen title is the file count ("4 files changed"), not "Changes".
    private func changesHeadline(in app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any)["watch.changes.headline"]
    }

    private func waitForLabel(
        of element: XCUIElement,
        toDifferFrom label: String,
        timeout: TimeInterval = 5
    ) -> Bool {
        let predicate = NSPredicate(format: "label != %@", label)
        return XCTWaiter().wait(
            for: [XCTNSPredicateExpectation(predicate: predicate, object: element)],
            timeout: timeout
        ) == .completed
    }

    /// Toasts clear after a few seconds, which a loaded runner can spend between a tap and the
    /// first query. In verification mode the app also records every toast in `watch.toast.log`,
    /// so check that record as well as the banner on screen.
    private func waitForToast(
        _ text: String,
        in app: XCUIApplication,
        timeout: TimeInterval = 5
    ) -> Bool {
        let log = app.staticTexts["watch.toast.log"]
        let banner = app.staticTexts.matching(NSPredicate(format: "label CONTAINS[c] %@", text)).firstMatch
        let deadline = Date().addingTimeInterval(timeout)
        repeat {
            if log.exists, let value = log.value as? String,
               value.range(of: text, options: .caseInsensitive) != nil {
                print("[WATCH-UITEST] toast \"\(text)\" seen in toast log")
                return true
            }
            if banner.exists {
                print("[WATCH-UITEST] toast \"\(text)\" seen on banner; toast log exists \(log.exists)")
                return true
            }
            RunLoop.current.run(until: Date().addingTimeInterval(0.25))
        } while Date() < deadline
        print("[WATCH-UITEST] toast \"\(text)\" not seen; toast log exists \(log.exists), value \(String(describing: log.exists ? log.value : nil))")
        return false
    }

    /// The toast sits over the bottom CTA dock for a few seconds; wait for it so a tap
    /// meant for a CTA isn't taken by the toast.
    private func waitForToastToClear(in app: XCUIApplication, timeout: TimeInterval = 6) {
        let toast = app.staticTexts["watch.toast.banner"]
        guard toast.exists else { return }
        let gone = NSPredicate(format: "exists == false")
        _ = XCTWaiter().wait(
            for: [XCTNSPredicateExpectation(predicate: gone, object: toast)],
            timeout: timeout
        )
    }

    /// The CI runner only echoes lines that carry a `[WATCH-UITEST` tag, so tag every line.
    private func dumpHierarchy(of app: XCUIApplication) {
        for line in app.debugDescription.split(separator: "\n").prefix(150) {
            print("[WATCH-UITEST-HIERARCHY] \(line)")
        }
    }

    /// v2 floats a CTA dock over the bottom of the scroll content. A control at the end of the
    /// content sits under the dock until the content is scrolled, and a tap there lands on the
    /// dock. Swipe the scroll view (its centre is above the dock) until the control is clear,
    /// let the scroll settle, then tap.
    private func tapClearOfDock(
        _ element: XCUIElement,
        dock: XCUIElement,
        in app: XCUIApplication,
        file: StaticString = #filePath,
        line: UInt = #line
    ) {
        let scrollView = app.scrollViews.firstMatch
        let content = scrollView.children(matching: .any).firstMatch
        func covered() -> Bool { dock.exists && element.frame.maxY > dock.frame.minY }
        print("[WATCH-UITEST] before scroll: \(element.identifier) \(element.frame), dock \(dock.frame), scroll view \(scrollView.frame), content \(content.frame)")
        var swipes = 0
        while covered() && swipes < 3 && scrollView.exists {
            scrollView.swipeUp()
            swipes += 1
            Thread.sleep(forTimeInterval: 1.0)
            print("[WATCH-UITEST] after swipe \(swipes): \(element.identifier) \(element.frame), content \(content.frame)")
        }
        // Swipes on a watchOS scroll view are not always delivered in the simulator; the
        // Digital Crown scrolls the focused scroll view the way people usually do on a watch.
        var crownTurns = 0
        while covered() && crownTurns < 3 {
            XCUIDevice.shared.rotateDigitalCrown(delta: 0.5)
            crownTurns += 1
            Thread.sleep(forTimeInterval: 1.0)
            print("[WATCH-UITEST] after crown turn \(crownTurns): \(element.identifier) \(element.frame), content \(content.frame)")
        }
        XCTAssertFalse(
            dock.exists && element.frame.maxY > dock.frame.minY,
            "\(element.identifier) is still under the dock after \(swipes) swipes and \(crownTurns) crown turns",
            file: file,
            line: line
        )
        element.tap()
    }

    private func ensureVisible(
        _ element: XCUIElement,
        in app: XCUIApplication,
        maxSwipes: Int = 4,
        timeout: TimeInterval = 4
    ) -> Bool {
        if element.waitForExistence(timeout: timeout) && element.isHittable {
            return true
        }
        for _ in 0..<maxSwipes {
            app.swipeUp()
            if element.exists && element.isHittable {
                return true
            }
        }
        return element.waitForExistence(timeout: 2)
    }

    private func tapScrollingIfNeeded(
        _ element: XCUIElement,
        in app: XCUIApplication,
        maxSwipes: Int = 4,
        file: StaticString = #filePath,
        line: UInt = #line
    ) {
        XCTAssertTrue(
            ensureVisible(element, in: app, maxSwipes: maxSwipes),
            "Expected element \(element) to become visible",
            file: file,
            line: line
        )
        element.tap()
    }

    /// The name that Home shows for 3 s. Identifier and text are matched in one query, because the name can fold
    /// away between finding it and reading it.
    private func activeDeviceLabel(_ name: String, in app: XCUIApplication) -> XCUIElement {
        app.buttons
            .matching(identifier: "watch.home.activeDeviceLabel")
            .matching(NSPredicate(format: "label CONTAINS[c] %@", name))
            .firstMatch
    }

    /// The names that Home has shown so far, from the app's own record.
    private func shownHostNames(in app: XCUIApplication) -> [String] {
        let log = app.staticTexts["watch.home.name.log"]
        guard log.exists, let value = log.value as? String else { return [] }
        return value.split(separator: "\n").map(String.init)
    }

    /// The name folds away after 3 s, which a loaded runner can spend between a tap and the first query.
    /// In verification mode the app also records each name when it comes on screen, so a name that was
    /// added to that record after `earlier` counts as well.
    private func waitForHostName(
        _ name: String,
        after earlier: [String],
        in app: XCUIApplication,
        timeout: TimeInterval
    ) -> Bool {
        let label = activeDeviceLabel(name, in: app)
        let deadline = Date().addingTimeInterval(timeout)
        repeat {
            let added = shownHostNames(in: app).dropFirst(earlier.count)
            if added.contains(where: { $0.localizedCaseInsensitiveContains(name) }) || label.exists { return true }
            RunLoop.current.run(until: Date().addingTimeInterval(0.25))
        } while Date() < deadline
        print("[WATCH-UITEST] name \"\(name)\" not seen; before \(earlier), now \(shownHostNames(in: app))")
        dumpHierarchy(of: app)
        return false
    }

    /// A tap opens Devices only while Home shows the active name; after 3 s it just shows the name again.
    /// A slow simulator can miss that window, so this gets a second, quicker try.
    private func openDevicesFromHome(
        in app: XCUIApplication,
        file: StaticString = #filePath,
        line: UInt = #line
    ) {
        let title = app.staticTexts["Devices"]
        let button = app.buttons["watch.home.devicesButton"]
        button.tap()
        if !title.waitForExistence(timeout: 4) {
            // The name has folded again by now: one tap shows it, the next one opens Devices.
            button.tap()
            button.tap()
        }
        XCTAssertTrue(title.waitForExistence(timeout: 6), "Expected Devices to open from Home", file: file, line: line)
    }

    // MARK: - WTC-01 & WTC-02: Sessions Home & Online Devices Switching

    func testWTC01_WTC02_HomeSessionsAndDeviceSwitching() {
        let app = launchWatchApp(verifyScene: "W01_SESSIONS", extraArguments: ["--watch-offline-computer"])

        let homeTitle = app.staticTexts["watch.home.title"]
        XCTAssertTrue(homeTitle.waitForExistence(timeout: 8))
        XCTAssertEqual(homeTitle.label, "PocketIon")
        XCTAssertTrue(app.staticTexts["PocketIon"].exists)
        XCTAssertTrue(app.buttons["watch.home.devicesButton"].exists)
        XCTAssertTrue(app.buttons["watch.home.voiceButton"].exists)

        // MacBook Pro is active initially: MacBook Pro sessions show, Cloud session is filtered out.
        let rateLimiterBtn = app.buttons["watch.home.session.cas-rate-limiter"]
        XCTAssertTrue(rateLimiterBtn.waitForExistence(timeout: 5))
        XCTAssertTrue(rateLimiterBtn.label.localizedCaseInsensitiveContains("Add rate limiter"))
        XCTAssertTrue(rateLimiterBtn.label.localizedCaseInsensitiveContains("Approve command"))
        XCTAssertFalse(app.buttons["watch.home.session.cas-dark-mode-settings"].exists)

        // Tap 1 on top-left Devices button expands Name out; Tap 2 opens W02_DEVICES.
        let namesBeforeTap = shownHostNames(in: app)
        app.buttons["watch.home.devicesButton"].tap()
        XCTAssertTrue(
            waitForHostName("MacBook Pro", after: namesBeforeTap, in: app, timeout: 4),
            "Expected Home to show MacBook Pro as the active device"
        )
        openDevicesFromHome(in: app)
        XCTAssertTrue(app.buttons["watch.devices.back"].exists)
        XCTAssertTrue(app.buttons["watch.devices.row.all"].exists)
        XCTAssertTrue(app.buttons["watch.devices.row.macbook-pro"].exists)
        XCTAssertTrue(ensureVisible(app.buttons["watch.devices.row.cloud"], in: app, maxSwipes: 2))
        XCTAssertTrue(ensureVisible(app.buttons["watch.devices.row.office-imac"], in: app, maxSwipes: 3))

        // Tapping offline host keeps Devices open and shows offline toast.
        tapScrollingIfNeeded(app.buttons["watch.devices.row.office-imac"], in: app)
        XCTAssertTrue(waitForToast("Office iMac is offline", in: app))
        XCTAssertTrue(app.staticTexts["Devices"].exists)
        waitForToastToClear(in: app)

        // Select Cloud -> returns to W01_SESSIONS, expands Name out for Cloud, and filters list to Cloud.
        let namesBeforePick = shownHostNames(in: app)
        tapScrollingIfNeeded(app.buttons["watch.devices.row.cloud"], in: app)
        XCTAssertTrue(
            waitForHostName("Cloud", after: namesBeforePick, in: app, timeout: 6),
            "Expected Home to show Cloud as the active device after picking it"
        )
        XCTAssertTrue(app.staticTexts["PocketIon"].waitForExistence(timeout: 6))
        XCTAssertTrue(app.buttons["watch.home.session.cas-dark-mode-settings"].waitForExistence(timeout: 4))
        XCTAssertFalse(app.buttons["watch.home.session.cas-rate-limiter"].exists)

        // Open Devices again and select All hosts.
        openDevicesFromHome(in: app)
        tapScrollingIfNeeded(app.buttons["watch.devices.row.all"], in: app)
        XCTAssertTrue(app.staticTexts["PocketIon"].waitForExistence(timeout: 6))
        XCTAssertTrue(app.buttons["watch.home.session.cas-rate-limiter"].waitForExistence(timeout: 4))
        XCTAssertTrue(app.buttons["watch.home.session.cas-dark-mode-settings"].waitForExistence(timeout: 4))
    }

    // MARK: - The mark in the list: the ring keeps its colours, the dot in its gap says the state

    func testHomeMarkHasADotOnlyWhereSomethingIsLeftToDo() throws {
        let app = launchWatchApp(verifyScene: "W01_SESSIONS", extraArguments: ["--watch-finished"])
        let dots: [(session: String, dot: MarkDot)] = [
            ("cas-rate-limiter", .amber),
            ("cas-upgrade-go-125", .emerald),
            ("cas-config-keys", .none),
            ("cas-flaky-test", .coral),
            ("cas-ledger-migration", .none),
        ]
        for (session, dot) in dots {
            let row = app.buttons["watch.home.session.\(session)"]
            XCTAssertTrue(ensureVisible(row, in: app), "\(session) must be in the list")
            Thread.sleep(forTimeInterval: 1)  // The list comes to rest.
            XCTAssertEqual(try markDot(in: row, of: app), dot, "The dot of \(session)")
        }
    }

    func testHomeMarkWithoutIPhoneKeepsOnlyWhatIsStillTrue() throws {
        let app = launchWatchApp(
            verifyScene: "W01_SESSIONS",
            extraArguments: ["--watch-finished", "--watch-link-state", "no-iphone"]
        )
        let dots: [(session: String, dot: MarkDot)] = [
            ("cas-rate-limiter", .none), ("cas-upgrade-go-125", .emerald), ("cas-config-keys", .none),
            ("cas-flaky-test", .coral), ("cas-ledger-migration", .none),
        ]
        for (session, dot) in dots {
            let row = app.buttons["watch.home.session.\(session)"]
            XCTAssertTrue(ensureVisible(row, in: app), "\(session) must be in the list")
            Thread.sleep(forTimeInterval: 1)  // The list comes to rest.
            XCTAssertEqual(try markDot(in: row, of: app), dot, "The dot of \(session) without the iPhone")
            XCTAssertEqual(try hasColourfulRing(in: row, of: app), dot != .none, "The ring of \(session) without the iPhone")
            if session == "cas-flaky-test" {
                XCTAssertTrue(row.label.contains("Failed"), "It still says that it failed: \(row.label)")
            }
        }
    }

    func testOpeningAConversationPutsItsDotOut() throws {
        let app = launchWatchApp(verifyScene: "W01_SESSIONS", extraArguments: ["--watch-finished"])
        for (session, dot) in [("cas-upgrade-go-125", MarkDot.emerald), ("cas-flaky-test", .coral)] {
            let row = app.buttons["watch.home.session.\(session)"]
            XCTAssertTrue(ensureVisible(row, in: app), "\(session) must be in the list")
            Thread.sleep(forTimeInterval: 1)  // The list comes to rest.
            XCTAssertEqual(try markDot(in: row, of: app), dot, "The dot of \(session) before it is opened")
            row.tap()
            let back = app.buttons["watch.nav.back"]
            XCTAssertTrue(back.waitForExistence(timeout: 6), "\(session) must open")
            back.tap()
            XCTAssertTrue(ensureVisible(row, in: app), "\(session) must still be in the list")
            Thread.sleep(forTimeInterval: 1)  // The list comes to rest.
            XCTAssertEqual(try markDot(in: row, of: app), MarkDot.none, "The dot of \(session) after it was opened")
        }
    }

    private enum MarkDot: String {
        case amber, emerald, coral, none
    }

    /// The mark is 24 points large and 10 from the row's edge (`WatchMetrics.shapeEdge`), and accessibility doesn't see it.
    private func markDot(in row: XCUIElement, of app: XCUIApplication) throws -> MarkDot {
        let (red, green, blue) = try pixel(ofMarkIn: row, at: CGPoint(x: 17.05, y: 5.54), of: app)
        print("[WATCH-UITEST] dot \(red) \(green) \(blue)")
        guard max(red, green, blue) - min(red, green, blue) > 60 else { return .none }
        if green > red { return .emerald }
        return green - blue > 40 ? .amber : .coral
    }

    /// The lowest point of the ring, blue unless the whole mark is grey.
    private func hasColourfulRing(in row: XCUIElement, of app: XCUIApplication) throws -> Bool {
        let (red, green, blue) = try pixel(ofMarkIn: row, at: CGPoint(x: 12, y: 20.2), of: app)
        print("[WATCH-UITEST] ring \(red) \(green) \(blue)")
        return max(red, green, blue) - min(red, green, blue) > 40
    }

    /// Reads the screen at a place in the 24 square of the mark.
    private func pixel(
        ofMarkIn row: XCUIElement, at spot: CGPoint, of app: XCUIApplication
    ) throws -> (red: Int, green: Int, blue: Int) {
        let picture = try XCTUnwrap(XCUIScreen.main.screenshot().image.cgImage)
        let scale = CGFloat(picture.width) / app.frame.width
        let place = CGPoint(x: row.frame.minX + 10 + spot.x, y: row.frame.midY - 12 + spot.y)
        let pixel = try XCTUnwrap(picture.cropping(to: CGRect(
            x: (place.x * scale).rounded(.down), y: (place.y * scale).rounded(.down), width: 1, height: 1
        )))
        var bytes = [UInt8](repeating: 0, count: 4)
        let isDrawn = bytes.withUnsafeMutableBytes { buffer -> Bool in
            guard let context = CGContext(
                data: buffer.baseAddress,
                width: 1,
                height: 1,
                bitsPerComponent: 8,
                bytesPerRow: 4,
                space: CGColorSpaceCreateDeviceRGB(),
                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
            ) else { return false }
            context.draw(pixel, in: CGRect(x: 0, y: 0, width: 1, height: 1))
            return true
        }
        XCTAssertTrue(isDrawn, "Could not read the screen")
        return (Int(bytes[0]), Int(bytes[1]), Int(bytes[2]))
    }

    // MARK: - Long conversation: opens at the latest message, earlier ones load on scroll

    func testLongChatOpensAtLatestAndLoadsEarlierWithoutJumping() {
        let app = launchWatchApp(verifyScene: "W03_CHAT_STREAM", extraArguments: ["--watch-long-chat"])
        let newest = message(33, in: app)
        XCTAssertTrue(newest.waitForExistence(timeout: 8))
        XCTAssertTrue(newest.isHittable, "Opens on the latest message")

        let firstOfPage = message(24, in: app)
        XCTAssertFalse(message(23, in: app).exists, "Earlier pages are not loaded up front")
        for _ in 0..<12 where !message(23, in: app).exists { app.swipeDown(velocity: .slow) }
        XCTAssertTrue(message(23, in: app).waitForExistence(timeout: 4), "Earlier page loads by itself")
        XCTAssertTrue(firstOfPage.exists)
        XCTAssertLessThan(
            message(14, in: app).frame.maxY, 0,
            "The new page is added above the screen, not under the reader"
        )

        for _ in 0..<40 where !message(0, in: app).isHittable { app.swipeDown() }
        XCTAssertTrue(message(0, in: app).isHittable, "Can go all the way back to the first message")
        XCTAssertFalse(app.descendants(matching: .any)["watch.chat.loadingEarlier"].exists)
    }

    func testEarlierPageArrivingMidScrollKeepsPlace() {
        let app = launchWatchApp(
            verifyScene: "W03_CHAT_STREAM", extraArguments: ["--watch-long-chat", "--watch-quick-history"]
        )
        XCTAssertTrue(message(33, in: app).waitForExistence(timeout: 8))
        var didLoad = false
        for _ in 0..<8 where !didLoad {
            app.swipeDown(velocity: .fast)
            didLoad = message(23, in: app).waitForExistence(timeout: 2)
        }
        XCTAssertTrue(didLoad)
        XCTAssertLessThan(
            message(14, in: app).frame.maxY, 0,
            "The new page waits for the scroll to stop, then is added above the screen"
        )
    }

    func testChatWithCardsOpensAtStartOfLastReply() {
        let app = launchWatchApp(verifyScene: "W03_CHAT_STREAM")
        let reply = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "Load test passed.")).firstMatch
        XCTAssertTrue(reply.waitForExistence(timeout: 8))
        let controlRow = app.otherElements["watch.frame.controlRow"].frame
        XCTAssertGreaterThanOrEqual(reply.frame.minY, controlRow.maxY, "The reply starts below the buttons")
        XCTAssertLessThan(reply.frame.minY, controlRow.maxY + 40, "It is the first thing to read, with the cards below")
        XCTAssertTrue(ensureVisible(app.buttons["watch.chat.diffPill"], in: app, maxSwipes: 3))
    }

    func testLongChatShowsRetryWhenEarlierPageFails() {
        let app = launchWatchApp(verifyScene: "W03_CHAT_STREAM", extraArguments: ["--watch-long-chat-fails"])
        XCTAssertTrue(message(33, in: app).waitForExistence(timeout: 8))
        let retry = app.buttons["watch.chat.retryEarlier"]
        for _ in 0..<14 where !(retry.exists && retry.isHittable) { app.swipeDown() }
        XCTAssertTrue(retry.waitForExistence(timeout: 6))
        XCTAssertFalse(message(23, in: app).exists)

        retry.tap()
        XCTAssertTrue(message(23, in: app).waitForExistence(timeout: 6))
    }

    private func message(_ index: Int, in app: XCUIApplication) -> XCUIElement {
        let prefix = index.isMultiple(of: 2) ? "Question \(index)" : "Reply \(index)."
        let format = index.isMultiple(of: 2) ? "label == %@" : "label BEGINSWITH %@"
        return app.staticTexts.matching(NSPredicate(format: format, prefix)).firstMatch
    }

    // MARK: - WTC-03 & WTC-04: Chat Stream -> Artifact Walkthrough -> See Changes

    func testWTC03_WTC04_ChatStreamAndArtifactWalkthrough() {
        let app = launchWatchApp(verifyScene: "W03_CHAT_STREAM")

        XCTAssertTrue(app.staticTexts["Add rate limiter"].waitForExistence(timeout: 8))
        XCTAssertTrue(app.buttons["watch.nav.back"].exists)
        XCTAssertTrue(app.buttons["watch.chat.voiceFab"].exists)

        let artifactCard = app.buttons["watch.chat.artifactCard"]
        XCTAssertTrue(ensureVisible(artifactCard, in: app, maxSwipes: 4))
        XCTAssertTrue(ensureVisible(app.buttons["watch.chat.diffPill"], in: app, maxSwipes: 2))

        // Tap Walkthrough card -> W04_ARTIFACT_SUMMARY (<= 3 key points + single primary CTA)
        tapScrollingIfNeeded(artifactCard, in: app)
        XCTAssertTrue(app.staticTexts["Per-tenant token bucket"].waitForExistence(timeout: 6))
        XCTAssertTrue(app.buttons["watch.artifact.openOnPhone"].exists)
        XCTAssertTrue(app.buttons["watch.artifact.seeChanges"].exists)

        // Trigger iPhone Handoff button -> shows toast confirmation.
        // v2 puts "Open on iPhone" at the end of the scroll content. At rest it sits under the
        // floating "See changes" dock, and a tap there opens Changes instead, so scroll it
        // clear of the dock first.
        let openOnPhone = app.buttons["watch.artifact.openOnPhone"]
        var sawHandoffToast = false
        for attempt in 1...2 {
            guard openOnPhone.waitForExistence(timeout: 2) else {
                print("[WATCH-UITEST] Open on iPhone is gone before tap \(attempt); changes screen shown: \(changesHeadline(in: app).exists)")
                dumpHierarchy(of: app)
                break
            }
            tapClearOfDock(openOnPhone, dock: app.buttons["watch.artifact.seeChanges"], in: app)
            sawHandoffToast = waitForToast("Opened on iPhone", in: app)
            if sawHandoffToast { break }
            print("[WATCH-UITEST] Open on iPhone tap \(attempt) showed no toast; button exists \(openOnPhone.exists), changes screen shown: \(changesHeadline(in: app).exists)")
            dumpHierarchy(of: app)
        }
        XCTAssertTrue(sawHandoffToast, "Expected the Opened on iPhone toast after tapping Open on iPhone")
        XCTAssertTrue(app.buttons["watch.artifact.seeChanges"].exists)

        // Tap See changes -> navigates to W05_CHANGED_FILES_COMPACT
        waitForToastToClear(in: app)
        app.buttons["watch.artifact.seeChanges"].tap()
        XCTAssertTrue(changesHeadline(in: app).waitForExistence(timeout: 6))
        XCTAssertTrue(app.buttons["watch.changes.acceptAll"].waitForExistence(timeout: 5))
    }

    // MARK: - WTC-05: Compact Changed Files (<= 5 files, zero risk items) & Accept All

    func testWTC05_CompactChangedFilesAndAcceptAll() {
        let app = launchWatchApp(verifyScene: "W05_CHANGED_FILES_COMPACT")

        XCTAssertTrue(changesHeadline(in: app).waitForExistence(timeout: 8))
        XCTAssertTrue(
            app.descendants(matching: .any)["watch.changes.file.ratelimit.go"].exists
                || waitForTextAnywhere("ratelimit.go", in: app, timeout: 5)
        )
        XCTAssertTrue(app.buttons["watch.changes.openOnPhone"].exists)
        let acceptAll = app.buttons["watch.changes.acceptAll"]
        XCTAssertTrue(acceptAll.waitForExistence(timeout: 5))

        // v2: the CTA reads "Mark reviewed" and changes to "Reviewed" once tapped.
        let labelBefore = acceptAll.label
        acceptAll.tap()
        XCTAssertTrue(
            waitForLabel(of: acceptAll, toDifferFrom: labelBefore),
            "Mark reviewed should change after the tap, still \(acceptAll.label)"
        )
    }

    // MARK: - WTC-06: Large / Risky Intent-Grouped Changed Files & iPhone Handoff

    func testWTC06_GroupedChangedFilesTriageAndPhoneHandoff() {
        let app = launchWatchApp(verifyScene: "W06_CHANGED_FILES_GROUPED")

        XCTAssertTrue(changesHeadline(in: app).waitForExistence(timeout: 8))
        // v2: "Worth a look" is a collapsible section, collapsed by default.
        let worthALookHeader = app.buttons
            .matching(NSPredicate(format: "label BEGINSWITH[c] %@", "Worth a look"))
            .firstMatch
        XCTAssertTrue(ensureVisible(worthALookHeader, in: app, maxSwipes: 2, timeout: 5))
        XCTAssertTrue(worthALookHeader.label.contains("2"), "Worth a look should count 2 files: \(worthALookHeader.label)")
        worthALookHeader.tap()
        XCTAssertTrue(
            app.descendants(matching: .any)["watch.changes.worthALook.audit/writer.go"].waitForExistence(timeout: 4)
                || waitForTextAnywhere("audit/writer.go", in: app, timeout: 4)
        )
        XCTAssertTrue(
            app.descendants(matching: .any)["watch.changes.worthALook.go.mod"].exists
                || waitForTextAnywhere("go.mod", in: app, timeout: 4)
        )
        XCTAssertFalse(app.buttons["watch.changes.acceptAll"].exists)

        let groupCard = app.buttons["watch.changes.group.grp-callsites"]
        if ensureVisible(groupCard, in: app, maxSwipes: 3, timeout: 3) {
            XCTAssertTrue(waitForTextAnywhere("Call sites", in: app, timeout: 3))
            groupCard.tap()
        }

        let phoneButton = app.buttons["watch.changes.handoffIPhone"]
        XCTAssertTrue(phoneButton.waitForExistence(timeout: 5))
        phoneButton.tap()
        XCTAssertTrue(waitForToast("Opened on iPhone", in: app))
    }

    // MARK: - WTC-07: Voice Input Target Cycling, Stop & Send

    func testWTC07_VoiceInputTargetSwitchAndSend() {
        let app = launchWatchApp(verifyScene: "W07_VOICE_INPUT")

        XCTAssertTrue(app.buttons["watch.voice.close"].waitForExistence(timeout: 8))
        let targetSelector = app.buttons["watch.voice.targetSelector"]
        XCTAssertTrue(targetSelector.exists)
        XCTAssertTrue(
            app.staticTexts["watch.voice.transcript"].exists
                || app.staticTexts["Double tap to send"].exists
        )
        XCTAssertTrue(app.buttons["watch.voice.stopButton"].exists)
        let sendButton = app.buttons["watch.voice.sendButton"]
        XCTAssertTrue(sendButton.exists)

        // Cycle target session & send
        targetSelector.tap()
        app.buttons["watch.voice.stopButton"].tap()
        sendButton.tap()

        XCTAssertTrue(app.staticTexts["PocketIon"].waitForExistence(timeout: 6))
    }

    // MARK: - WTC-08 & WTC-09: Approval Notification Allow / Deny / Reply by Voice

    func testWTC08_WTC09_ApprovalNotificationAllowDenyAndReplyByVoice() {
        // Branch 1: Allow (Watch unlocked on wrist)
        let appAllow = launchWatchApp(verifyScene: "W08_APPROVAL_NOTIFICATION")
        XCTAssertTrue(appAllow.staticTexts["watch.approval.title"].waitForExistence(timeout: 8))
        XCTAssertTrue(appAllow.staticTexts["watch.approval.command"].exists)
        XCTAssertTrue(appAllow.buttons["watch.approval.deny"].exists)
        tapScrollingIfNeeded(appAllow.buttons["watch.approval.allow"], in: appAllow)
        XCTAssertTrue(appAllow.staticTexts["PocketIon"].waitForExistence(timeout: 6))

        // Branch 2: Reply by voice transitions straight into W07_VOICE_INPUT
        let appReply = launchWatchApp(verifyScene: "W08_APPROVAL_NOTIFICATION")
        XCTAssertTrue(appReply.staticTexts["watch.approval.title"].waitForExistence(timeout: 8))
        tapScrollingIfNeeded(appReply.buttons["watch.approval.replyByVoice"], in: appReply)
        XCTAssertTrue(appReply.buttons["watch.voice.sendButton"].waitForExistence(timeout: 6))
    }

    // MARK: - WTC-13: Locked / Off-Wrist Apple Watch Blocks Approval Actions

    func testWTC13_WristLockedBlocksApprovals() {
        // 1. Approval notification Allow is blocked when Watch is locked or off-wrist
        let appLockedApproval = launchWatchApp(verifyScene: "W08_APPROVAL_NOTIFICATION", wristLocked: true)
        XCTAssertTrue(appLockedApproval.staticTexts["watch.approval.title"].waitForExistence(timeout: 8))
        tapScrollingIfNeeded(appLockedApproval.buttons["watch.approval.allow"], in: appLockedApproval)
        XCTAssertTrue(waitForToast("Unlock Watch on wrist to approve", in: appLockedApproval))
        // Pending approval sheet stays open (not dismissed!)
        XCTAssertTrue(appLockedApproval.buttons["watch.approval.allow"].exists)

        // 2. Compact changes Accept all is also blocked when Watch is locked or off-wrist
        let appLockedChanges = launchWatchApp(verifyScene: "W05_CHANGED_FILES_COMPACT", wristLocked: true)
        let acceptAll = appLockedChanges.buttons["watch.changes.acceptAll"]
        XCTAssertTrue(acceptAll.waitForExistence(timeout: 8))
        acceptAll.tap()
        XCTAssertTrue(waitForToast("Unlock Watch on wrist to approve", in: appLockedChanges))
        // Still not reviewed: the CTA keeps its "Mark reviewed" label.
        XCTAssertTrue(
            acceptAll.label.localizedCaseInsensitiveContains("Mark reviewed"),
            "Locked Watch should not mark changes reviewed, label is \(acceptAll.label)"
        )
    }

    // MARK: - WTC-14: Top-Right Mic Button Creates New Voice Task

    func testWTC14_HomeTopRightVoiceCreatesNewTask() {
        let app = launchWatchApp(verifyScene: "W01_SESSIONS")
        XCTAssertTrue(app.buttons["watch.home.voiceButton"].waitForExistence(timeout: 8))

        // Top-right mic opens Voice Input targeting "To: New task"
        app.buttons["watch.home.voiceButton"].tap()
        let targetSelector = app.buttons["watch.voice.targetSelector"]
        XCTAssertTrue(targetSelector.waitForExistence(timeout: 6))
        XCTAssertTrue(
            targetSelector.label.localizedCaseInsensitiveContains("New task")
                || waitForTextAnywhere("New task", in: app, timeout: 5)
        )

        app.buttons["watch.voice.sendButton"].tap()
        XCTAssertTrue(app.staticTexts["PocketIon"].waitForExistence(timeout: 6))
        XCTAssertTrue(waitForTextAnywhere("Fix flaky webhook retries", in: app, timeout: 5))
    }

    // MARK: - WTC-15: Watch Face Complication Deep-Link Opens Launch-to-Listen New Voice Task

    func testWTC15_ComplicationDeepLinkOpensVoiceNewTask() {
        let app = launchWatchApp(
            verifyScene: "W01_SESSIONS",
            deepLink: "pocketion-watch://voice"
        )

        let targetSelector = app.buttons["watch.voice.targetSelector"]
        XCTAssertTrue(targetSelector.waitForExistence(timeout: 8))
        XCTAssertTrue(
            targetSelector.label.localizedCaseInsensitiveContains("New task")
                || waitForTextAnywhere("New task", in: app, timeout: 5)
        )
        XCTAssertTrue(app.buttons["watch.voice.muteButton"].exists)
        XCTAssertTrue(app.buttons["watch.voice.speakerToggle"].exists)
        XCTAssertTrue(app.buttons["watch.voice.sendButton"].exists)
        XCTAssertTrue(waitForTextAnywhere("Listening", in: app, timeout: 4))
    }

    // MARK: - WTC-16: Voice Audio Interruption Shows Paused State & Explicit Resume Recovery

    func testWTC16_VoiceAudioInterruptionShowsPausedAndResume() {
        let app = launchWatchApp(
            verifyScene: "W07_VOICE_INPUT",
            voiceInterrupted: true
        )

        let resumeBtn = app.buttons["watch.voice.resumeButton"]
        XCTAssertTrue(resumeBtn.waitForExistence(timeout: 8))
        XCTAssertTrue(waitForTextAnywhere("Paused", in: app, timeout: 5))

        resumeBtn.tap()
        XCTAssertTrue(app.buttons["watch.voice.sendButton"].waitForExistence(timeout: 6))
        XCTAssertTrue(waitForTextAnywhere("Listening", in: app, timeout: 5))
    }

    // MARK: - WTC-17: Approval Whole-Command Visibility (`ViewThatFits`) & Post-Action Navigation

    func testWTC17_ApprovalWholeCommandVisibilityAndNavigation() {
        // 1. 4-line command: fits on 46mm (shows Hold to allow), omitted on smaller 40-42mm watches
        let appFourLine = launchWatchApp(verifyScene: "W08_APPROVAL_NOTIFICATION", approvalCase: "four-line")
        XCTAssertTrue(appFourLine.staticTexts["watch.approval.title"].waitForExistence(timeout: 8))
        XCTAssertTrue(appFourLine.buttons["watch.nav.back"].exists)
        XCTAssertTrue(appFourLine.buttons["watch.approval.deny"].exists)
        XCTAssertTrue(appFourLine.buttons["watch.approval.openOnPhone"].exists)
        XCTAssertFalse(appFourLine.buttons["watch.approval.showDetails"].exists)
        XCTAssertFalse(appFourLine.buttons["watch.approval.alwaysAllow"].exists)
        XCTAssertFalse(appFourLine.buttons["watch.approval.voiceConfirm"].exists)

        let isLargeWatch = appFourLine.frame.height >= 240
        if isLargeWatch {
            XCTAssertTrue(
                appFourLine.buttons["watch.approval.allow"].waitForExistence(timeout: 4),
                "4-line command must fit and show Hold to allow on 46mm Watch"
            )
        } else {
            XCTAssertFalse(
                appFourLine.buttons["watch.approval.allow"].exists,
                "4-line command must hide Hold to allow on smaller 40-42mm Watches where it cannot fit whole"
            )
        }

        // 2. 8-line command: NEVER shows Hold to allow; shows Deny, On iPhone, and Too long here.
        let appLong = launchWatchApp(verifyScene: "W08_APPROVAL_NOTIFICATION", approvalCase: "long")
        XCTAssertTrue(appLong.staticTexts["watch.approval.title"].waitForExistence(timeout: 8))
        XCTAssertFalse(appLong.buttons["watch.approval.allow"].exists)
        XCTAssertTrue(appLong.buttons["watch.approval.deny"].exists)
        XCTAssertTrue(appLong.buttons["watch.approval.openOnPhone"].exists)
        XCTAssertTrue(waitForTextAnywhere("Too long here.", in: appLong, timeout: 4))

        // 3. Non-command approval: NEVER shows Hold to allow; shows Deny and On iPhone
        let appNonCommand = launchWatchApp(verifyScene: "W08_APPROVAL_NOTIFICATION", approvalCase: "non-command")
        XCTAssertTrue(appNonCommand.staticTexts["watch.approval.title"].waitForExistence(timeout: 8))
        XCTAssertFalse(appNonCommand.buttons["watch.approval.allow"].exists)
        XCTAssertTrue(appNonCommand.buttons["watch.approval.deny"].exists)
        XCTAssertTrue(appNonCommand.buttons["watch.approval.openOnPhone"].exists)

        // 4. Deny navigates to the conversation
        appNonCommand.buttons["watch.approval.deny"].tap()
        XCTAssertTrue(appNonCommand.buttons["watch.chat.voiceFab"].waitForExistence(timeout: 6))
        XCTAssertTrue(appNonCommand.staticTexts["Add rate limiter"].exists)

        // 5. Allow returns to where you came from (PocketIon home)
        let appAllow = launchWatchApp(verifyScene: "W08_APPROVAL_NOTIFICATION")
        XCTAssertTrue(appAllow.buttons["watch.approval.allow"].waitForExistence(timeout: 8))
        appAllow.buttons["watch.approval.allow"].tap()
        XCTAssertTrue(appAllow.staticTexts["PocketIon"].waitForExistence(timeout: 6))
    }

    // MARK: - WTC-18: Watch v4 Frame Layout & Snapshot Verification (Clock Band + Control Row Non-Overlap)

    func testWTC18_AllScenesFrameLayoutNoClockOrControlRowOverlap() {
        let scenes = [
            "W01_SESSIONS",
            "W02_DEVICES",
            "W03_CHAT_STREAM",
            "W04_ARTIFACT_SUMMARY",
            "W05_CHANGED_FILES_COMPACT",
            "W06_CHANGED_FILES_GROUPED",
            "W07_VOICE_INPUT",
            "W08_APPROVAL_NOTIFICATION",
        ]

        for scene in scenes {
            let app = launchWatchApp(verifyScene: scene)
            let controlRow = app.otherElements["watch.frame.controlRow"]
            XCTAssertTrue(
                controlRow.waitForExistence(timeout: 8),
                "Scene \(scene) must render pinned WatchFrame control row"
            )

            let screenshot = XCTAttachment(screenshot: app.screenshot())
            screenshot.name = "layout-\(scene)"
            screenshot.lifetime = .keepAlways
            add(screenshot)

            let controlFrame = controlRow.frame
            XCTAssertGreaterThanOrEqual(
                controlFrame.minY,
                24,
                "Scene \(scene) control row minY (\(controlFrame.minY)) overlaps top clock band"
            )

            let pageTitleId = (scene == "W01_SESSIONS") ? "watch.home.title" : "watch.frame.pageTitle"
            let pageTitle = app.staticTexts[pageTitleId]
            XCTAssertTrue(
                pageTitle.waitForExistence(timeout: 6),
                "Scene \(scene) must render clock-band pageTitle (\(pageTitleId))"
            )
            XCTAssertLessThanOrEqual(
                pageTitle.frame.maxY,
                controlFrame.minY + 2,
                "Scene \(scene) page title maxY (\(pageTitle.frame.maxY)) overlaps control row minY (\(controlFrame.minY))"
            )
            XCTAssertLessThanOrEqual(
                pageTitle.frame.maxX,
                app.frame.width - 44,
                "Scene \(scene) page title maxX (\(pageTitle.frame.maxX)) overlaps system clock (width \(app.frame.width))"
            )

            let body = app.descendants(matching: .any)["watch.frame.body"].firstMatch
            XCTAssertTrue(
                body.waitForExistence(timeout: 6),
                "Scene \(scene) must render WatchFrame body container"
            )
            if scene == "W03_CHAT_STREAM" {
                // A chat opens at its latest message. The gap below the control row is at its start.
                for _ in 0..<6 where body.frame.minY < controlFrame.maxY - 2 { app.swipeDown() }
            }
            XCTAssertGreaterThanOrEqual(
                body.frame.minY,
                controlFrame.maxY - 2,
                "Scene \(scene) body content minY (\(body.frame.minY)) overlaps pinned control row maxY (\(controlFrame.maxY))"
            )
        }
    }
}
