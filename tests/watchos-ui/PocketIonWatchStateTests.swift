import XCTest

/// What Home and Computers say while something is missing, in both languages.
final class PocketIonWatchStateTests: PocketIonWatchTestCase {
    private struct Expected {
        let scene: String
        let language: String
        let words: [String]
        /// Whether speaking is offered. Before the first sync there is no computer to speak to.
        var canSpeak = true
    }

    private func check(_ cases: [Expected]) {
        for state in cases {
            let app = launchWatchApp(
                verifyScene: "W01_SESSIONS", language: state.language, extraArguments: ["--watch-scene", state.scene]
            )
            for word in state.words {
                XCTAssertTrue(
                    waitForTextAnywhere(word, in: app, timeout: 8),
                    "\(state.scene) in \(state.language) must say \"\(word)\""
                )
            }
            XCTAssertEqual(app.buttons["watch.home.voiceButton"].exists, state.canSpeak, state.scene)
        }
    }

    func testHomeSaysWhatIsMissing() {
        check([
            Expected(scene: "home-no-iphone", language: "en", words: ["No iPhone", "Queued", "for iPhone", "Needs approval"]),
            Expected(scene: "home-no-iphone", language: "zh-Hans", words: ["无 iPhone", "已排队", "需要确认"]),
            Expected(scene: "home-no-network", language: "en", words: ["No Network", "Queued"]),
            Expected(scene: "home-host-offline", language: "en", words: ["MacBook offline", "Dark mode"]),
        ])
    }

    func testBeforeTheFirstSyncHomeSaysWhatToDo() {
        check([
            Expected(
                scene: "home-first-sync", language: "en",
                words: ["Not synced", "Waiting for iPhone", "Open PocketIon on iPhone to sync."], canSpeak: false
            ),
            Expected(scene: "home-first-sync", language: "zh-Hans", words: ["未同步", "等待 iPhone", "立即同步"], canSpeak: false),
            Expected(
                scene: "home-sign-in", language: "en",
                words: ["Not paired", "Sign in on iPhone", "Open PocketIon on iPhone to sign in or pair."], canSpeak: false
            ),
        ])

        let busy = launchWatchApp(verifyScene: "W01_SESSIONS", extraArguments: ["--watch-scene", "home-first-sync-busy"])
        let sync = busy.buttons["watch.home.syncNow"]
        XCTAssertTrue(sync.waitForExistence(timeout: 8))
        XCTAssertFalse(sync.isEnabled, "It is syncing already")
    }

    func testAnEmptyHomeStillOffersToSpeak() {
        check([
            Expected(scene: "home-empty", language: "en", words: ["No active agents", "Start one by voice."]),
            Expected(scene: "home-empty", language: "zh-Hans", words: ["没有活跃的 Agent", "用语音开始一个。"]),
        ])
    }

    func testComputersSayWhyNoneCanBeReached() {
        let cases = [
            ("devices-no-iphone", "en", "Bring iPhone nearby."),
            ("devices-no-iphone", "zh-Hans", "把 iPhone 拿近一点。"),
            ("devices-no-network", "en", "Connect iPhone to Wi"),
        ]
        for (scene, language, words) in cases {
            let app = launchWatchApp(
                verifyScene: "W01_SESSIONS", language: language, extraArguments: ["--watch-scene", scene]
            )
            XCTAssertTrue(waitForTextAnywhere(words, in: app, timeout: 8), "\(scene) in \(language)")
            let back = app.buttons["watch.devices.back"]
            XCTAssertTrue(back.waitForExistence(timeout: 4), "\(scene): back button must exist")
            XCTAssertGreaterThanOrEqual(back.frame.width, 43, "\(scene): back button must have a 44pt layout hit width")
            XCTAssertGreaterThanOrEqual(back.frame.height, 43, "\(scene): back button must have a 44pt layout hit height")
            let diagnostic = app.buttons["watch.devices.diagnosticCard"]
            XCTAssertTrue(diagnostic.waitForExistence(timeout: 4), "\(scene): diagnostic card must be tappable to retry sync")
            let row = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "watch.devices.row.")).firstMatch
            XCTAssertTrue(row.waitForExistence(timeout: 4))
            XCTAssertFalse(row.isEnabled, "Nothing can be chosen without the iPhone")
        }
    }

    /// Allow is there only while the whole command and what it breaks stand above it, at every text size.
    func testWithTheLargestTextTheButtonsStayOnTheGlass() {
        let largest = ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXL"]
        for (scene, danger) in [("approve", nil), ("approve-risk", "Deletes files")] as [(String, String?)] {
            let app = launchWatchApp(verifyScene: "W01_SESSIONS", extraArguments: ["--watch-scene", scene] + largest)
            let deny = app.buttons["watch.approval.deny"]
            XCTAssertTrue(deny.waitForExistence(timeout: 8), scene)
            XCTAssertLessThanOrEqual(deny.frame.maxY, app.frame.height - 11, scene)
            let allow = app.buttons["watch.approval.allow"]
            XCTAssertTrue(allow.exists, "\(scene) can be read whole")
            XCTAssertLessThanOrEqual(allow.frame.maxY, app.frame.height - 11, scene)
            XCTAssertEqual(app.scrollViews.count, 0, "\(scene): nothing of it is somewhere else")

            let close = app.buttons["watch.nav.back"]
            XCTAssertTrue(close.exists, scene)
            let command = app.staticTexts["watch.approval.command"]
            XCTAssertGreaterThanOrEqual(command.frame.minY, close.frame.maxY, scene)
            XCTAssertLessThanOrEqual(command.frame.maxY, allow.frame.minY, scene)
            guard let danger else { continue }
            let line = app.staticTexts["watch.approval.danger"]
            XCTAssertEqual(line.label, danger)
            XCTAssertGreaterThanOrEqual(line.frame.minY, command.frame.maxY, scene)
            XCTAssertLessThanOrEqual(line.frame.maxY, allow.frame.minY, scene)
        }

        let long = launchWatchApp(verifyScene: "W01_SESSIONS", extraArguments: ["--watch-scene", "approve-long"] + largest)
        let deny = long.buttons["watch.approval.deny"]
        XCTAssertTrue(deny.waitForExistence(timeout: 8))
        XCTAssertLessThanOrEqual(deny.frame.maxY, long.frame.height - 11)
        XCTAssertFalse(long.buttons["watch.approval.allow"].exists, "It can't be read whole")
        XCTAssertTrue(long.buttons["watch.approval.openOnPhone"].exists)
        let command = long.staticTexts["watch.approval.command"]
        XCTAssertTrue(command.label.contains("more lines"), command.label)
        XCTAssertLessThanOrEqual(command.frame.maxY, deny.frame.minY)
        XCTAssertEqual(long.scrollViews.count, 0, "Why it can't be allowed is there without scrolling")

        let blocked = launchWatchApp(verifyScene: "W01_SESSIONS", extraArguments: ["--watch-scene", "approve-blocked"] + largest)
        let reason = blocked.descendants(matching: .any)["watch.approval.blockedReason"].firstMatch
        XCTAssertTrue(reason.waitForExistence(timeout: 8))
        XCTAssertFalse(blocked.buttons["watch.approval.allow"].exists)
        XCTAssertFalse(blocked.buttons["watch.approval.deny"].exists)
        XCTAssertLessThanOrEqual(reason.frame.maxY, blocked.frame.height - 11)
    }

    /// Speaking news out loud is on until somebody turns it off, and its switch is the last thing on Computers.
    func testTheWatchCanBeToldNotToSpeak() {
        for (language, words) in [("en", "Speak status"), ("zh-Hans", "朗读状态")] {
            let app = launchWatchApp(
                verifyScene: "W01_SESSIONS", language: language, extraArguments: ["--watch-scene", "devices"]
            )
            let speaks = app.switches["watch.devices.speakStatus"]
            for _ in 0..<4 where !(speaks.exists && speaks.isHittable) { app.swipeUp() }
            XCTAssertTrue(speaks.waitForExistence(timeout: 6), "\(language): the switch is on Computers")
            XCTAssertEqual(speaks.label, words)
            let before = speaks.value as? String
            speaks.tap()
            XCTAssertNotEqual(speaks.value as? String, before, "\(language): a tap changes it")
        }
    }
}
