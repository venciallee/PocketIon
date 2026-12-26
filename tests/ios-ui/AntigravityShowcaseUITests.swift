import CoreGraphics
import XCTest

/// Tests of the `--ui-showcase` scenes: the gallery of button parts, and the opt-in capture of the Dynamic Island.
final class AntigravityShowcaseUITests: XCTestCase {
    /// Normalized screen region, measured on real captures (the idle island is not drawn in screenshots).
    private struct Region {
        let x: ClosedRange<Double>
        let y: ClosedRange<Double>

        /// The compact pill around the camera cutout.
        static let compactPill = Region(x: 0.30...0.70, y: 0.022...0.052)
        /// Compact leading / trailing content on either side of the cutout.
        static let compactLeading = Region(x: 0.28...0.38, y: 0.022...0.052)
        static let compactTrailing = Region(x: 0.62...0.72, y: 0.022...0.052)
        /// The expanded card, which covers the first row of Home Screen icons.
        static let expandedCard = Region(x: 0.06...0.94, y: 0.03...0.18)
    }

    // MARK: - Button parts (`UE18_PARTS_BUTTONS`)

    private static let largestText = "UICTContentSizeCategoryAccessibilityXXXL"
    private static let saveSizes = ["large", "regular", "compact"]

    @MainActor
    private func openButtonGallery(
        appearance: String = "light",
        contentSize: String = "UICTContentSizeCategoryL",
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
        return app
    }

    /// All buttons are there and inside the screen.
    @MainActor
    func testButtonGalleryInLightAndDarkAndWithTheLargestText() {
        let buttons = Self.saveSizes.flatMap { size in ["", "-working", "-off"].map { "save-\(size)\($0)" } }
            + ["retry", "delete", "refresh", "full"].flatMap { [$0, $0 + "-working"] }
            + ["long", "in-row-working"]
        for appearance in ["light", "dark"] {
            for contentSize in ["UICTContentSizeCategoryL", Self.largestText] {
                let app = openButtonGallery(appearance: appearance, contentSize: contentSize)
                attachScreen("buttons-\(appearance)-\(contentSize)")
                let screen = app.windows.firstMatch.frame
                for name in buttons {
                    let button = app.buttons["parts-button-\(name)"].firstMatch
                    XCTAssertTrue(button.exists, "\(name) is missing")
                    let frame = button.frame
                    XCTAssertGreaterThanOrEqual(frame.minX, screen.minX, "\(name) is cut off at the left")
                    XCTAssertLessThanOrEqual(frame.maxX, screen.maxX, "\(name) is cut off at the right")
                    XCTAssertGreaterThanOrEqual(frame.height, 35.5, "\(name) is lower than the small size")
                }
                if contentSize == Self.largestText {
                    XCTAssertGreaterThan(
                        app.buttons["parts-button-long"].firstMatch.frame.height,
                        app.buttons["parts-button-retry"].firstMatch.frame.height,
                        "A long title takes a second line instead of being cut"
                    )
                    app.swipeUp()
                    attachScreen("buttons-\(appearance)-\(contentSize)-end")
                }
            }
        }
    }

    @MainActor
    func testButtonKeepsItsSizeWhileItWorks() {
        for contentSize in ["UICTContentSizeCategoryL", Self.largestText] {
            let app = openButtonGallery(contentSize: contentSize)
            for name in Self.saveSizes.map({ "save-\($0)" }) + ["retry", "delete", "refresh", "full"] {
                let idle = app.buttons["parts-button-\(name)"].firstMatch.frame
                let working = app.buttons["parts-button-\(name)-working"].firstMatch.frame
                XCTAssertGreaterThan(idle.width, 0, "\(name) is missing")
                XCTAssertEqual(idle.width, working.width, accuracy: 0.5, "\(name) changes its width at \(contentSize)")
                XCTAssertEqual(idle.height, working.height, accuracy: 0.5, "\(name) changes its height at \(contentSize)")
            }
        }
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

    @MainActor
    private func attachScreen(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    // MARK: - Dynamic Island

    /// Opt-in, used by `ios-simulator-runner.py --mode full` to capture the real iOS System Dynamic Island
    /// (Compact & Expanded) on SpringBoard Home Screen.
    ///
    /// Fails when the Live Activity does not start or when either capture does not visibly show the island,
    /// so a blank Home Screen can never pass as a showcase image.
    @MainActor
    func testShowcaseSystemDynamicIsland() throws {
        let env = ProcessInfo.processInfo.environment
        try XCTSkipUnless(
            env["ANTIGRAVITY_CAPTURE_LIVE_DI"] == "1",
            "Opt-in real Dynamic Island showcase capture only"
        )
        continueAfterFailure = false

        let app = XCUIApplication()
        app.launchArguments = ["--ui-showcase", "UE13B_LIVE_ACTIVITY_LIVE", "--ui-appearance", "dark"]
        app.launch()

        let status = app.descendants(matching: .any)["showcase-live-activity-status"].firstMatch
        XCTAssertTrue(status.waitForExistence(timeout: 20), "The Live Activity showcase scene did not open")
        let settled = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label != 'pending'"), object: status)
        _ = XCTWaiter.wait(for: [settled], timeout: 15)
        XCTAssertEqual(status.label, "active", "The showcase Live Activity did not start")

        // Transition to real iOS Home Screen so ActivityKit surfaces the Compact Dynamic Island pill.
        XCUIDevice.shared.press(.home)
        let outDir = env["ANTIGRAVITY_DI_OUT_DIR"]
        try capture("UE13B_DYNAMIC_ISLAND_COMPACT", outDir: outDir) { image in
            let pill = try Self.measure(image, .compactPill)
            let leading = try Self.measure(image, .compactLeading)
            let trailing = try Self.measure(image, .compactTrailing)
            return (
                pill.black >= 0.6 && leading.bright >= 0.01 && trailing.bright >= 0.01,
                "pill=\(pill) leading=\(leading) trailing=\(trailing)"
            )
        }

        // Press-and-hold the real top Dynamic Island capsule on SpringBoard to expand it.
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.032)).press(forDuration: 0.9)
        try capture("UE13C_DYNAMIC_ISLAND_EXPANDED", outDir: outDir) { image in
            let card = try Self.measure(image, .expandedCard)
            return (card.black >= 0.4 && card.bright >= 0.05, "card=\(card)")
        }

        springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.65)).tap()
    }

    /// Screenshots until `isVisible` accepts a frame, lets the animation settle, then saves the final frame.
    /// On timeout the last frame is attached to the test report but never written to `outDir`.
    @MainActor
    private func capture(
        _ name: String,
        outDir: String?,
        isVisible: (CGImage) throws -> (Bool, String)
    ) throws {
        let deadline = Date().addingTimeInterval(8)
        var result: (visible: Bool, detail: String)
        var shot: XCUIScreenshot
        repeat {
            RunLoop.current.run(until: Date().addingTimeInterval(1.5))
            shot = XCUIScreen.main.screenshot()
            result = try isVisible(XCTUnwrap(shot.image.cgImage))
        } while !result.visible && Date() < deadline

        if result.visible {
            RunLoop.current.run(until: Date().addingTimeInterval(1.0))
            shot = XCUIScreen.main.screenshot()
            result = try isVisible(XCTUnwrap(shot.image.cgImage))
        }

        let attachment = XCTAttachment(screenshot: shot)
        attachment.name = result.visible ? name : "NOT_VISIBLE_\(name)"
        attachment.lifetime = .keepAlways
        add(attachment)

        XCTAssertTrue(result.visible, "\(name): no Live Activity is visible in the Dynamic Island (\(result.detail))")
        if let outDir, !outDir.isEmpty {
            let url = URL(fileURLWithPath: outDir).appendingPathComponent("\(name).png")
            try shot.pngRepresentation.write(to: url, options: .atomic)
        }
    }

    /// Share of pure-black (island background) and bright (island content) pixels in `region`.
    private static func measure(_ image: CGImage, _ region: Region) throws -> (black: Double, bright: Double) {
        let full = CGRect(x: 0, y: 0, width: image.width, height: image.height)
        let rect = CGRect(
            x: full.width * region.x.lowerBound,
            y: full.height * region.y.lowerBound,
            width: full.width * (region.x.upperBound - region.x.lowerBound),
            height: full.height * (region.y.upperBound - region.y.lowerBound)
        ).integral
        let crop = try XCTUnwrap(image.cropping(to: rect))
        let width = crop.width
        let height = crop.height
        var pixels = [UInt8](repeating: 0, count: width * height * 4)
        let drawn = pixels.withUnsafeMutableBytes { buffer -> Bool in
            guard let context = CGContext(
                data: buffer.baseAddress,
                width: width,
                height: height,
                bitsPerComponent: 8,
                bytesPerRow: width * 4,
                space: CGColorSpaceCreateDeviceRGB(),
                bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue
            ) else { return false }
            context.draw(crop, in: CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        XCTAssertTrue(drawn, "Could not read screenshot pixels")

        var black = 0
        var bright = 0
        for index in stride(from: 0, to: pixels.count, by: 4) {
            let peak = max(pixels[index], pixels[index + 1], pixels[index + 2])
            if peak <= 8 { black += 1 }
            if peak >= 120 { bright += 1 }
        }
        let total = Double(width * height)
        return (Double(black) / total, Double(bright) / total)
    }
}

/// The sign-in page at each of its stages, and Welcome while it connects. The scenes have fixed values and a drawn page in
/// Google's place: never a web view, never a network, nobody signs in.
final class SignInPageUITests: XCTestCase {
    private struct Scene {
        let name: String
        /// Both lines on the cover as VoiceOver says them, `nil` when Google's page shows.
        let words: String?
        var button: String?
        var smallPrint: String?
    }

    private static let scenes = [
        Scene(
            name: "UE00K_SIGN_IN_OPENING",
            words: "Opening Google, This can take a few seconds.",
            smallPrint: "signin-note"
        ),
        Scene(
            name: "UE00L_SIGN_IN_SLOW",
            words: "Still opening, Check your network or your VPN.",
            smallPrint: "signin-note"
        ),
        Scene(name: "UE00M_SIGN_IN_PAGE", words: nil),
        Scene(name: "UE00R_SIGN_IN_RETURNING", words: "Connecting to MacBook Pro"),
        Scene(name: "UE00N_SIGN_IN_DONE", words: "Signed in, Connecting to MacBook Pro"),
        Scene(
            name: "UE00O_SIGN_IN_CONTINUE",
            words: "Signed in, Connecting to MacBook Pro",
            button: "btn-signin-continue"
        ),
        Scene(
            name: "UE00P_SIGN_IN_ERROR",
            words: "Google can’t be reached, Check your network or your VPN. It tries again by itself when the network is back.",
            button: "btn-signin-retry",
            smallPrint: "signin-error-code"
        ),
    ]

    /// Words of the inside that nobody has to know.
    private static let insideWords = ["Step 1 of 3", "API key", "session", "cookie", "relay", "redirect"]

    override func setUp() {
        super.setUp()
        continueAfterFailure = false
    }

    @MainActor
    func testEveryStageSaysItsWordsAndCoversGooglesPage() {
        for scene in Self.scenes {
            let app = launch(scene.name)
            checkBar(in: app, scene.name)
            checkCover(scene, in: app)
            checkButtonsAndSmallPrint(scene, in: app)
            checkInsideWords(in: app, scene.name)
        }
    }

    @MainActor
    func testTheBarAndItsMenu() {
        let app = launch("UE00M_SIGN_IN_PAGE")
        let taps = element("showcase-signin-taps", in: app)

        openMenu(in: app)
        XCTAssertEqual(app.collectionViews.buttons.allElementsBoundByIndex.map(\.label), ["Reload", "Use another account"])
        app.buttons["Reload"].tap()
        XCTAssertTrue(waitForLabel("reload", of: taps))
        openMenu(in: app)
        app.buttons["Use another account"].tap()
        XCTAssertTrue(waitForLabel("reload another-account", of: taps))

        // It closes with its X and never by a swipe.
        let title = app.staticTexts["Sign in with Google"]
        title.press(forDuration: 0.05, thenDragTo: app.windows.firstMatch)
        XCTAssertTrue(title.waitForExistence(timeout: 2) && title.isHittable, "A swipe must not close the page")
        app.buttons["btn-signin-cancel"].tap()
        XCTAssertTrue(waitForLabel("reload another-account close", of: taps))
    }

    @MainActor
    func testWelcomeSaysWhichComputerItConnectsTo() {
        let app = launch("UE00Q_WELCOME_CONNECTING")
        XCTAssertTrue(app.staticTexts["Connecting to MacBook Pro"].waitForExistence(timeout: 10))
        for word in ["Pairing", "Cloud Relay"] {
            XCTAssertEqual(elements(saying: word, in: app).count, 0, "Welcome says \"\(word)\"")
        }

        let cancel = app.buttons["btn-welcome-cancel-connecting"]
        XCTAssertEqual(cancel.label, "Cancel")
        XCTAssertGreaterThanOrEqual(cancel.frame.height, 44)
        cancel.tap()
        XCTAssertTrue(app.buttons["btn-welcome-get-started"].waitForExistence(timeout: 5), "Cancel must stop connecting")
    }

    // MARK: Checks

    @MainActor
    private func checkBar(in app: XCUIApplication, _ scene: String) {
        XCTAssertTrue(app.staticTexts["Sign in with Google"].waitForExistence(timeout: 10), "\(scene): no title")
        XCTAssertEqual(element("signin-address", in: app).label, "Address accounts.google.com", scene)
        for (id, label) in [("btn-signin-cancel", "Close"), ("btn-signin-more", "More options")] {
            let button = app.buttons[id].firstMatch
            XCTAssertEqual(button.label, label, scene)
            XCTAssertTrue(button.isHittable, "\(scene): \(id) can't be tapped")
            XCTAssertGreaterThanOrEqual(button.frame.height, 44, "\(scene): \(id)")
            XCTAssertGreaterThanOrEqual(button.frame.width, 44, "\(scene): \(id)")
        }
    }

    @MainActor
    private func checkCover(_ scene: Scene, in app: XCUIApplication) {
        let cover = element("signin-cover", in: app)
        let page = element("showcase-signin-page", in: app)
        let taps = element("showcase-signin-taps", in: app)
        guard let words = scene.words else {
            XCTAssertFalse(cover.exists, "\(scene.name): a cover lies over Google's page")
            page.tap()
            XCTAssertTrue(waitForLabel("page", of: taps), "\(scene.name): the page can't be tapped")
            return
        }
        XCTAssertEqual(element("signin-words", in: app).label, words, scene.name)
        XCTAssertFalse(page.exists && page.isHittable, "\(scene.name): the page under the cover can be tapped")
        // Where the page has its button, in the middle and near the edges, but nothing of the cover.
        for place in [CGVector(dx: 0.5, dy: 0.15), CGVector(dx: 0.1, dy: 0.5), CGVector(dx: 0.9, dy: 0.7)] {
            cover.coordinate(withNormalizedOffset: place).tap()
        }
        XCTAssertEqual(taps.label, "none", "\(scene.name): a tap went through the cover")
    }

    @MainActor
    private func checkButtonsAndSmallPrint(_ scene: Scene, in app: XCUIApplication) {
        for id in ["btn-signin-continue", "btn-signin-retry"] {
            let button = app.buttons[id]
            XCTAssertEqual(button.exists, id == scene.button, "\(scene.name): \(id)")
            guard button.exists else { continue }
            XCTAssertGreaterThanOrEqual(button.frame.height, 44, "\(scene.name): \(id)")
            button.tap()
            XCTAssertTrue(
                waitForLabel(id.replacingOccurrences(of: "btn-signin-", with: ""), of: element("showcase-signin-taps", in: app)),
                "\(scene.name): \(id) does nothing"
            )
        }
        for id in ["signin-note", "signin-error-code"] {
            XCTAssertEqual(element(id, in: app).exists, id == scene.smallPrint, "\(scene.name): \(id)")
        }
        if scene.smallPrint == "signin-error-code" {
            XCTAssertEqual(element("signin-error-code", in: app).label, "Code -1001")
        }
    }

    @MainActor
    private func checkInsideWords(in app: XCUIApplication, _ scene: String) {
        for word in Self.insideWords {
            XCTAssertEqual(elements(saying: word, in: app).count, 0, "\(scene) says \"\(word)\"")
        }
    }

    // MARK: Helpers

    @MainActor
    private func launch(_ scene: String) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-showcase", scene, "--ui-appearance", "dark"]
        app.launch()
        return app
    }

    @MainActor
    private func element(_ id: String, in app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any)[id].firstMatch
    }

    @MainActor
    private func elements(saying word: String, in app: XCUIApplication) -> XCUIElementQuery {
        app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS[c] %@", word))
    }

    @MainActor
    private func openMenu(in app: XCUIApplication) {
        app.buttons["btn-signin-more"].firstMatch.tap()
        XCTAssertTrue(app.buttons["Reload"].waitForExistence(timeout: 5), "The menu did not open")
    }

    @MainActor
    private func waitForLabel(_ label: String, of element: XCUIElement) -> Bool {
        let matches = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label == %@", label), object: element)
        return XCTWaiter.wait(for: [matches], timeout: 5) == .completed
    }
}
