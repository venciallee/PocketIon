import XCTest

/// What Plugins, Automations, the change review and the version notice say about a computer: its name, or "your
/// computer", what helps, and never a code. Waiting shows no word, but VoiceOver says one.
///
/// Android twin: `ComputerWordsUiTest.kt`.
extension AntigravityInteractiveUITests {
    private static let loadFailed = "diff-load-failed"

    @MainActor
    func testPluginsSayWhichComputerIsMissingAndWhatHelps() throws {
        var app = openWordState("plugins-offline")
        assertSays(["Studio Mac is offline", "Connect it to see its plugins."], in: app)
        XCTAssertTrue(app.buttons["Retry"].firstMatch.exists)

        app = openWordState("plugins-not-paired")
        assertSays(["Not connected", "Connect a computer to see its plugins."], in: app)

        app = openWordState("plugins-failed", computer: "none", language: "zh-Hans")
        assertSays(["无法加载插件", "你的电脑没有回应。"], in: app)
        XCTAssertTrue(app.buttons["重试"].firstMatch.exists)
    }

    @MainActor
    func testWaitingForPluginsShowsNoWordAndVoiceOverSaysOne() throws {
        let app = openWordState("plugins-waiting")
        let card = app.descendants(matching: .any)["customizations-loading-card"].firstMatch
        XCTAssertTrue(card.waitForExistence(timeout: 10))
        XCTAssertEqual(card.label, "Loading plugins")
        let words = app.staticTexts.matching(NSPredicate(format: "label CONTAINS[c] 'loading'"))
        XCTAssertEqual(words.count, 0, "Only the ring is on the screen")
    }

    @MainActor
    func testAutomationsWaitForTheComputerByItsName() throws {
        var app = openWordState("automations-waiting")
        assertSays(["Connecting to Studio Mac"], in: app)

        app = openWordState("automations-not-paired")
        assertSays(
            ["No computer yet", "Connect one to see and start automations."],
            in: app
        )

        app = openWordState("automations-offline", computer: "none", language: "zh-Hans")
        assertSays(["你的电脑已离线"], in: app)
        XCTAssertTrue(app.buttons["重试"].firstMatch.exists)
    }

    @MainActor
    func testRefusedChangesNameTheComputerAndShowNoCode() throws {
        var app = openWordState("changes-none")
        XCTAssertTrue(app.descendants(matching: .any)[Self.loadFailed].firstMatch.waitForExistence(timeout: 10))
        assertSays(
            ["Studio Mac refused access", "Sign in again on Studio Mac, then retry.", "Studio Mac can’t load changes"],
            in: app
        )
        assertNowhere(["401", "403", "HTTP", "host"], in: app)

        app = openWordState("changes-none", computer: "none", language: "zh-Hans")
        assertSays(["你的电脑拒绝了访问", "请在你的电脑上重新登录，然后重试。", "无法加载变更"], in: app)
        assertNowhere(["主机", "桌面", "你的电脑 "], in: app)
    }

    /// Nobody refused anything when only the Google sign-in of the phone has run out. The button leads to a new one.
    @MainActor
    func testAnExpiredGoogleSignInIsNotCalledARefusal() throws {
        var app = openWordState("changes-old")
        assertSays(["Couldn’t refresh · Your Google sign-in has expired. Sign in again, then retry."], in: app)
        XCTAssertTrue(app.buttons["Sign in to Google"].firstMatch.exists)

        app = openWordState("changes-none")
        assertSays(["Couldn’t load changes", "Your Google sign-in has expired. Sign in again, then retry."], in: app)
        XCTAssertTrue(app.buttons["Sign in to Google"].firstMatch.exists)

        app = openWordState("plugins-sign-in")
        assertSays(["Couldn’t load plugins", "Your Google sign-in has expired. Sign in again, then retry."], in: app)
        XCTAssertTrue(app.buttons["Sign in to Google"].firstMatch.exists)
        assertNowhere(["Studio Mac is offline", "Studio Mac refused"], in: app)
    }

    @MainActor
    func testWaitingForTheLinesOfAFileShowsNoWordAndVoiceOverSaysOne() throws {
        let app = openWordState("changes-old")
        let rows = app.descendants(matching: .any)["diff-file-lines-loading"].firstMatch
        XCTAssertTrue(rows.waitForExistence(timeout: 10))
        XCTAssertEqual(rows.label, "Loading the changes of this file")
        assertNowhere(["Loading", "Fetching"], in: app)
    }

    @MainActor
    func testPermissionsOfCloudAreCalledCloudAndUseTheNamesOfTheirRows() throws {
        var app = openWordState("permissions-cloud")
        assertSays(["Cloud permissions"], in: app)
        assertNowhere(["Remote"], in: app)

        app = openWordState("permissions-cloud", language: "zh-Hans")
        assertSays(["云端权限", "极速", "「极速」会跳过新云端对话的所有命令确认。"], in: app)
        assertNowhere(["远程", "Turbo"], in: app)
    }

    /// A text that is cut keeps its whole label, so only its height tells.
    @MainActor
    func testSentencesWithALongNameWrapWithTheLargestText() throws {
        let name = "Alexander’s MacBook Pro"
        let sentences = [
            ("automation-run", "Waiting for \(name) to record this run…"),
            ("automation-card", "\(name) refused this device. Check the pairing token or pair again."),
            ("changes-old", "Syncing changes from \(name)"),
        ]
        for (state, sentence) in sentences {
            let app = openWordState(state, computer: name, largeText: true)
            let text = app.staticTexts[sentence].firstMatch
            XCTAssertTrue(text.waitForExistence(timeout: 10), "Missing: \(sentence)")
            XCTAssertGreaterThan(text.frame.height, 28, "One line isn’t enough for: \(sentence)")
        }
    }

    @MainActor
    func testVersionNoticeNamesTheComputerAlsoWithTheLargestText() throws {
        var app = openWordState("versions")
        assertBannerSays(["Studio Mac has Antigravity 2.36.0", "Couldn’t confirm the Antigravity version"], in: app)
        assertBannerSays(["Commit and push · Project file search (@) needs a newer Antigravity"], in: app)
        // No pill says “Needs an update” any more: the notice does, and its button says what helps.
        assertBannerSays(["Studio Mac has Antigravity 2.31.0 (recommended 2.34.0 or later)"], in: app)
        assertBannerButtons(["How to update", "Update PocketIon", "Retry"], in: app)
        assertNowhere(["PC", "desktop"], in: app)

        app = openWordState("versions", computer: "none", language: "zh-Hans", largeText: true)
        assertBannerSays(["你的电脑当前为 Antigravity 2.36.0"], in: app)
        assertBannerButtons(["查看更新步骤", "更新 PocketIon", "重试"], in: app)
        assertNowhere(["桌面端", "电脑端"], in: app)
    }

    /// The cross of the banner in a chat has no word on the screen, only for VoiceOver, and is as big as a finger.
    @MainActor
    func testTheFailureInAChatHasACrossThatClosesIt() throws {
        let app = openWordState("chat-not-loaded")
        assertSays(["Couldn’t load the messages"], in: app)
        XCTAssertTrue(app.buttons["chat-inline-error-retry"].firstMatch.exists)
        let banner = app.descendants(matching: .any)["chat-step-load-error-banner"].firstMatch
        let composer = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.box].firstMatch
        XCTAssertTrue(banner.exists && composer.exists)
        // The 44pt Close hit target overhangs the 36pt card by 4pt top/bottom, so >=4pt container
        // clearance proves the card sits 8pt (PocketIonSpacing.s8) above the composer with zero overlap.
        XCTAssertGreaterThanOrEqual(
            composer.frame.minY - banner.frame.maxY,
            3.5,
            "Chat error banner must stay separated from the composer below it"
        )
        let close = app.buttons["chat-inline-error-dismiss"].firstMatch
        XCTAssertEqual(close.label, "Close")
        XCTAssertGreaterThanOrEqual(min(close.frame.width, close.frame.height), 43.5)
        XCTAssertFalse(app.staticTexts["Close"].exists)
        attachScreenshot(named: "ChatNotLoaded")
        close.tap()
        XCTAssertTrue(waitForNonExistence(close, timeout: 5))
    }

    /// Nobody retries before the first computer is paired, so Welcome says why it didn't work and what to do.
    @MainActor
    func testAFailedPairingSaysWhichComputerAndWhatToDo() throws {
        for (language, reason) in [
            ("en", "Couldn’t connect to Studio Mac · It didn’t answer. Check that Remote Control is on, then retry."),
            ("zh-Hans", "无法连接 Studio Mac · 它没有回应。请确认已开启 Remote Control，然后重试。"),
        ] {
            let app = openWordState("pairing-failed", language: language, largeText: language == "en")
            let said = app.staticTexts["welcome-error-reason"].firstMatch
            XCTAssertTrue(said.waitForExistence(timeout: 10))
            XCTAssertEqual(said.label, reason)
            XCTAssertTrue(app.buttons["btn-welcome-retry-connection"].firstMatch.isHittable)
            attachScreenshot(named: "PairingFailed_\(language)")
        }
    }

    /// Nothing has expired when nobody has signed in yet.
    @MainActor
    func testAPairingWithoutASignInAsksForOne() throws {
        let app = openWordState("pairing-without-sign-in")
        let said = app.staticTexts["welcome-error-reason"].firstMatch
        XCTAssertTrue(said.waitForExistence(timeout: 10))
        XCTAssertEqual(said.label, "Sign in to Google to connect")
        app.buttons["btn-welcome-get-started"].firstMatch.tap()
        assertSays(["Sign in with Google, or scan a new QR code."], in: app)
        XCTAssertTrue(app.buttons["btn-welcome-google-signin"].firstMatch.waitForExistence(timeout: 5))
        assertNowhere(["expired", "again"], in: app)
    }

    @MainActor
    func testAnOfflineComputerIsCalledOfflineOnceInSettings() throws {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-verify", "settings", "--ui-appearance", "dark", "--ui-language", "en"]
        app.launch()
        let computers = app.buttons["row-settings-hosts"].firstMatch
        XCTAssertTrue(computers.waitForExistence(timeout: 10))
        scrollUntilHittable(computers, in: app, maxSwipes: 6)
        computers.tap()
        let row = app.buttons["settings-host-studio-pc-local"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 6))
        XCTAssertTrue(row.label.contains("Offline · Connect to sync"), row.label)
        XCTAssertEqual(row.label.components(separatedBy: "Offline").count, 2, row.label)
        attachScreenshot(named: "OfflineComputer")
    }

    /// The refused answer names the computer, and the answer for the whole conversation has the width its words need.
    /// Where both have no room "Always allow" goes under it.
    @MainActor
    func testARequestSaysItsWholeAnswersAndWhoRefusedOne() throws {
        for (language, here, always, refused) in [
            ("en", "Allow in this conversation", "Always allow", "Couldn’t answer the request · Studio Mac refused access"),
            ("zh-Hans", "本对话内允许", "始终允许", "无法回应这条请求 · Studio Mac 拒绝了访问"),
        ] {
            for largeText in [false, true] {
                let app = openWordState("approvals", language: language, largeText: largeText)
                let first = app.buttons["btn-step-allow-chat-7"].firstMatch
                let second = app.buttons["btn-step-allow-always-7"].firstMatch
                XCTAssertTrue(first.waitForExistence(timeout: 10))
                XCTAssertEqual(first.label, here)
                XCTAssertEqual(second.label, always)
                let isUnder = second.frame.minY >= first.frame.maxY - 1
                XCTAssertTrue(isUnder || first.frame.maxX <= second.frame.minX, "They don't lie on each other")
                if !largeText {
                    for button in [first, second] {
                        XCTAssertGreaterThanOrEqual(button.frame.width, width(of: button.label), "Cut: \(button.label)")
                    }
                }
                assertBannerSays([refused], in: app)
                assertNowhere(["403", "HTTP", "host", "主机"], in: app)
                attachScreenshot(named: "Approvals_\(language)_\(largeText ? "large" : "normal")")
            }
        }
    }

    // MARK: - Helpers

    /// How wide the words of a small button are at the usual text size.
    private func width(of words: String) -> CGFloat {
        (words as NSString).size(withAttributes: [.font: UIFont.systemFont(ofSize: 15, weight: .semibold)]).width
    }

    private func openWordState(
        _ state: String,
        computer: String = "Studio Mac",
        language: String = "en",
        largeText: Bool = false
    ) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = [
            "--ui-showcase", "word-states", "--word-state", state, "--word-computer", computer,
            "--ui-appearance", "dark", "--ui-language", language,
        ]
        if largeText {
            app.launchArguments += ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXL"]
        }
        app.launch()
        return app
    }

    private func assertSays(_ texts: [String], in app: XCUIApplication, line: UInt = #line) {
        for text in texts {
            XCTAssertTrue(said(text, in: app).waitForExistence(timeout: 10), "Missing: \(text)", line: line)
        }
    }

    /// VoiceOver reads both lines of a banner in one go, so one line is only a part of the label.
    private func assertBannerSays(_ texts: [String], in app: XCUIApplication, line: UInt = #line) {
        for text in texts {
            let words = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
            XCTAssertTrue(words.waitForExistence(timeout: 10), "Missing: \(text)", line: line)
        }
    }

    /// The one button of each notice says what helps.
    private func assertBannerButtons(_ titles: [String], in app: XCUIApplication, line: UInt = #line) {
        let buttons = app.buttons.matching(identifier: "btn-compat-banner-action")
        XCTAssertTrue(buttons.firstMatch.waitForExistence(timeout: 10), "No notice has a button", line: line)
        XCTAssertEqual(Set(buttons.allElementsBoundByIndex.map(\.label)), Set(titles), line: line)
    }

    private func assertNowhere(_ parts: [String], in app: XCUIApplication, line: UInt = #line) {
        for part in parts {
            let found = app.staticTexts.matching(NSPredicate(format: "label CONTAINS[c] %@", part))
            XCTAssertEqual(found.count, 0, "On the screen: \(part)", line: line)
        }
    }
}
