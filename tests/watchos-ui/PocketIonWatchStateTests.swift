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
            let row = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "watch.devices.row.")).firstMatch
            XCTAssertTrue(row.waitForExistence(timeout: 4))
            XCTAssertFalse(row.isEnabled, "Nothing can be chosen without the iPhone")
        }
    }

    /// With the largest text less fits, so Allow goes before a word of the command does.
    func testWithTheLargestTextTheButtonsStayOnTheGlass() {
        let largest = ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXL"]
        for scene in ["approve", "approve-risk", "approve-long"] {
            let app = launchWatchApp(verifyScene: "W01_SESSIONS", extraArguments: ["--watch-scene", scene] + largest)
            let deny = app.buttons["watch.approval.deny"]
            XCTAssertTrue(deny.waitForExistence(timeout: 8), scene)
            XCTAssertLessThanOrEqual(deny.frame.maxY, app.frame.height - 11, scene)
            XCTAssertFalse(app.buttons["watch.approval.allow"].exists, "\(scene) can't be read whole")
            XCTAssertTrue(app.buttons["watch.approval.openOnPhone"].exists, scene)
        }

        let blocked = launchWatchApp(verifyScene: "W01_SESSIONS", extraArguments: ["--watch-scene", "approve-blocked"] + largest)
        let locked = blocked.buttons["watch.approval.allow"]
        XCTAssertTrue(locked.waitForExistence(timeout: 8))
        XCTAssertFalse(locked.isEnabled)
        XCTAssertLessThanOrEqual(locked.frame.maxY, blocked.frame.height - 11)
    }
}
