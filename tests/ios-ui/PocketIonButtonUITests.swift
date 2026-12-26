import XCTest

/// The gallery of button parts (`--ui-showcase parts-buttons`): their sizes, their press, and what they show and say
/// while they work.
///
/// An extension, so that `verification/ios-simulator-runner.py` can select these tests like the others of the class.
extension AntigravityInteractiveUITests {
    private static let normalText = "UICTContentSizeCategoryL"
    /// About 200 %.
    private static let doubleText = "UICTContentSizeCategoryAccessibilityL"
    private static let largestButtonText = "UICTContentSizeCategoryAccessibilityXXXL"
    private static let saveSizes = ["large", "regular", "compact"]
    private static let buttonsWithAWorkingTwin = saveSizes.map { "save-\($0)" }
        + ["retry", "delete", "refresh", "full", "quiet", "quiet-delete"]

    /// Back when the rings of the buttons that work are up: they come after 300 ms.
    @MainActor
    private func openButtonGallery(
        appearance: String = "light",
        contentSize: String = normalText,
        language: String = "en"
    ) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = [
            "--ui-showcase", "parts-buttons",
            "--ui-appearance", appearance,
            "-UIPreferredContentSizeCategoryName", contentSize,
            "-AppleLanguages", "(\(language))"
        ]
        app.launch()
        XCTAssertTrue(
            app.descendants(matching: .any)["parts-buttons-gallery"].firstMatch.waitForExistence(timeout: 20),
            "The gallery of button parts did not open"
        )
        _ = XCTWaiter.wait(for: [XCTestExpectation(description: "the rings are up")], timeout: 1)
        return app
    }

    /// All buttons are there and inside the screen.
    @MainActor
    func testButtonGalleryInLightAndDarkAndWithLargeText() {
        let buttons = Self.buttonsWithAWorkingTwin.flatMap { ["parts-button-\($0)", "parts-button-\($0)-working"] }
            + Self.saveSizes.map { "parts-button-save-\($0)-off" }
            + ["parts-button-long", "parts-button-in-row-working"]
            + ["deny", "allow"].flatMap { ["parts-\($0)-deny", "parts-\($0)-allow"] }
        for appearance in ["light", "dark"] {
            for contentSize in [Self.normalText, Self.doubleText, Self.largestButtonText] {
                let app = openButtonGallery(appearance: appearance, contentSize: contentSize)
                attachScreenshot(named: "buttons-\(appearance)-\(contentSize)")
                let screen = app.windows.firstMatch.frame
                for name in buttons {
                    let button = app.buttons[name].firstMatch
                    XCTAssertTrue(button.exists, "\(name) is missing")
                    let frame = button.frame
                    XCTAssertGreaterThanOrEqual(frame.minX, screen.minX, "\(name) is cut off at the left")
                    XCTAssertLessThanOrEqual(frame.maxX, screen.maxX, "\(name) is cut off at the right")
                    XCTAssertGreaterThanOrEqual(frame.height, 35.5, "\(name) is lower than the small size")
                }
                if contentSize == Self.largestButtonText {
                    XCTAssertGreaterThan(
                        app.buttons["parts-button-long"].firstMatch.frame.height,
                        app.buttons["parts-button-retry"].firstMatch.frame.height,
                        "A long title takes a second line instead of being cut"
                    )
                }
                app.swipeUp()
                attachScreenshot(named: "buttons-\(appearance)-\(contentSize)-end")
            }
        }
    }

    @MainActor
    func testButtonKeepsItsSizeWhileItWorks() {
        for contentSize in [Self.normalText, Self.largestButtonText] {
            let app = openButtonGallery(contentSize: contentSize)
            for name in Self.buttonsWithAWorkingTwin {
                let idle = app.buttons["parts-button-\(name)"].firstMatch.frame
                let working = app.buttons["parts-button-\(name)-working"].firstMatch.frame
                XCTAssertGreaterThan(idle.width, 0, "\(name) is missing")
                XCTAssertEqual(idle.width, working.width, accuracy: 0.5, "\(name) changes its width at \(contentSize)")
                XCTAssertEqual(idle.height, working.height, accuracy: 0.5, "\(name) changes its height at \(contentSize)")
            }
        }
    }

    @MainActor
    func testButtonGetsSmallerUnderAFingerAndARowDoesNot() {
        let app = openButtonGallery()
        func width(_ name: String) -> CGFloat { app.buttons[name].firstMatch.frame.width }
        XCTAssertGreaterThan(width("parts-press-button"), 0)
        XCTAssertEqual(width("parts-press-button-pressed"), width("parts-press-button") * 0.97, accuracy: 0.5)
        XCTAssertGreaterThan(width("parts-press-row"), 0)
        XCTAssertEqual(width("parts-press-row-pressed"), width("parts-press-row"), accuracy: 0.5)
    }

    @MainActor
    func testButtonSaysThatItWorks() {
        for (language, name, state) in [("en", "Save", "Working"), ("zh-Hans", "保存", "正在处理")] {
            let app = openButtonGallery(language: language)
            for size in Self.saveSizes {
                let working = app.buttons["parts-button-save-\(size)-working"].firstMatch
                XCTAssertEqual(working.label, name)
                XCTAssertEqual(working.value as? String, state)
                XCTAssertTrue(working.isEnabled, "A button that works isn't said to be dimmed")
                let idle = app.buttons["parts-button-save-\(size)"].firstMatch
                XCTAssertEqual(idle.label, name)
                XCTAssertEqual(idle.value as? String ?? "", "")
            }
        }
    }

    @MainActor
    func testTheButtonThatWasTappedSaysThatItWorksAndTheOtherIsOff() {
        let app = openButtonGallery()
        for (tapped, other, state) in [("deny", "allow", "Denying…"), ("allow", "deny", "Allowing…")] {
            let working = app.buttons["parts-\(tapped)-\(tapped)"].firstMatch
            XCTAssertEqual(working.value as? String, state)
            XCTAssertTrue(working.isEnabled, "\(tapped) works, so it isn't said to be dimmed")
            let off = app.buttons["parts-\(tapped)-\(other)"].firstMatch
            XCTAssertEqual(off.value as? String ?? "", "", "Nobody tapped \(other)")
            XCTAssertFalse(off.isEnabled, "\(other) can't be tapped any more")
        }
    }

    @MainActor
    func testTapOnAWorkingButtonDoesNothingAndDoesNotReachItsRow() {
        let app = openButtonGallery()
        let button = app.buttons["parts-button-in-row-working"].firstMatch
        let taps = app.staticTexts["parts-buttons-taps"].firstMatch
        if !button.isHittable { app.swipeUp() }
        XCTAssertEqual(taps.label, "0")

        button.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        button.coordinate(withNormalizedOffset: CGVector(dx: 0.2, dy: 0.5)).press(forDuration: 0.2)
        // It is 36 high and takes the finger over 44: 3 above its edge is still the button.
        button.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0)).withOffset(CGVector(dx: 0, dy: -3)).tap()
        XCTAssertEqual(taps.label, "0", "The tap went through to the button or to the row behind it")

        app.staticTexts["parts-buttons-row"].firstMatch.tap()
        XCTAssertEqual(taps.label, "1", "The row itself can be tapped")
    }
}
