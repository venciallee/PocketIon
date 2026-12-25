import CoreGraphics
import XCTest

/// The mark on its tile, where it stands for the app: blue and gold in its ring, on a tile that follows the appearance.
/// The launch screen is drawn by iOS before any code runs: `scripts/render-brand-icons.py --check` reads its storyboard.
///
/// An extension, so that `verification/ios-simulator-runner.py` can select these tests like the others of the class.
extension AntigravityInteractiveUITests {

    func testWelcomeDrawsTheMarkInItsColours() throws {
        for appearance in ["dark", "light"] {
            let app = launchScene(["--ui-showcase", "UE00_WELCOME"], appearance: appearance)
            let name = app.staticTexts["PocketIon"].firstMatch
            XCTAssertTrue(name.waitForExistence(timeout: 15), "Welcome must show the app's name")
            // 88 wide, in the middle above the name.
            let tile = CGRect(x: name.frame.midX - 44, y: name.frame.minY - 20 - 88, width: 88, height: 88)
            try assertMark(in: app, on: tile, isDark: appearance == "dark", what: "Welcome, \(appearance)")
            app.terminate()
        }
    }

    func testSidebarDrawsTheMarkInItsColours() throws {
        for appearance in ["dark", "light"] {
            let app = launchScene(["--ui-verify", "UE01B_SIDEBAR_DRAWER"], appearance: appearance)
            // The tile and the name are one button that closes the sidebar.
            let head = app.buttons["btn-close-sidebar"].firstMatch
            XCTAssertTrue(head.waitForExistence(timeout: 15), "The sidebar must start with the app's tile and name")
            // 30 wide, at the button's left edge.
            let tile = CGRect(x: head.frame.minX, y: head.frame.midY - 15, width: 30, height: 30)
            try assertMark(in: app, on: tile, isDark: appearance == "dark", what: "Sidebar, \(appearance)")
            app.terminate()
        }
    }

    func testHomeDrawsTheMarkInItsColours() throws {
        for appearance in ["dark", "light"] {
            let app = launchScene(["--ui-verify", "UE01_AGENTS_HOME"], appearance: appearance)
            let hello = app.staticTexts[PocketIonAccessibilityID.Home.heroSubtitle].firstMatch
            XCTAssertTrue(hello.waitForExistence(timeout: 15), "Home must greet")
            // Several lists, so the small one: 40 wide, 12 to the left of the greeting, both start at the same height.
            let tile = CGRect(x: hello.frame.minX - 12 - 40, y: hello.frame.minY, width: 40, height: 40)
            try assertMark(in: app, on: tile, isDark: appearance == "dark", what: "Home, \(appearance)")
            app.terminate()
        }
    }

    func testAboutShowsTheMarkInItsColours() throws {
        for appearance in ["dark", "light"] {
            let app = launchScene(["--ui-verify", "settings"], appearance: appearance)
            let about = app.buttons["row-settings-about"].firstMatch
            XCTAssertTrue(app.buttons["row-settings-language"].waitForExistence(timeout: 15), "Settings must open")
            scrollUntilHittable(about, in: app, maxSwipes: 8)
            about.tap()
            let version = app.buttons["btn-about-copy-version"].firstMatch
            XCTAssertTrue(version.waitForExistence(timeout: 10), "About must show the app's version")
            // The page slides in.
            XCTAssertTrue(waitUntilCondition { abs(version.frame.midX - app.frame.midX) < 1 }, "About must come to rest")
            let name = app.descendants(matching: .any).matching(NSPredicate(format: "label == 'PocketIon'"))
                .allElementsBoundByIndex.map(\.frame).last { $0.maxY <= version.frame.minY && abs($0.midX - app.frame.midX) < 1 }
            let nameTop = try XCTUnwrap(name, "About must show the app's name over the version").minY
            // 72 wide, in the middle above the name.
            let tile = CGRect(x: app.frame.midX - 36, y: nameTop - 10 - 72, width: 72, height: 72)
            try assertMark(in: app, on: tile, isDark: appearance == "dark", what: "About, \(appearance)")
            app.terminate()
        }
    }

    private func launchScene(_ scene: [String], appearance: String) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = scene + ["--ui-appearance", appearance]
        app.launch()
        return app
    }

    /// The colours, and that VoiceOver passes over the tile: the words beside it say it all.
    /// Looks again for a few seconds: the page may still be fading in.
    private func assertMark(in app: XCUIApplication, on tile: CGRect, isDark: Bool, what: String) throws {
        XCTAssertFalse(
            app.images.allElementsBoundByIndex.contains { $0.frame.intersects(tile.insetBy(dx: 4, dy: 4)) },
            "\(what): VoiceOver must pass over the tile"
        )
        let deadline = Date().addingTimeInterval(8)
        var share = MarkColours()
        repeat {
            let picture = try XCTUnwrap(XCUIScreen.main.screenshot().image.cgImage)
            share = try Self.markColours(of: picture, in: tile, scale: CGFloat(picture.width) / app.frame.width)
            if share.blue > 0.03, share.gold > 0.006, isDark ? share.white < 0.1 : share.white > 0.3 { return }
            RunLoop.current.run(until: Date().addingTimeInterval(0.5))
        } while Date() < deadline

        attachScreenshot(named: what)
        XCTFail("\(what): the ring must be blue and gold, on a \(isDark ? "dark" : "white") tile, was \(share)")
    }

    /// How much of a part of the screen has the ring's blue, its gold, and white, from 0 to 1.
    private struct MarkColours {
        var blue = 0.0
        var gold = 0.0
        var white = 0.0
    }

    private static func markColours(of image: CGImage, in frame: CGRect, scale: CGFloat) throws -> MarkColours {
        let part = frame.applying(CGAffineTransform(scaleX: scale, y: scale)).integral
        let crop = try XCTUnwrap(image.cropping(to: part), "The tile must be on the screen")
        let width = crop.width, height = crop.height
        var bytes = [UInt8](repeating: 0, count: width * height * 4)
        let isDrawn = bytes.withUnsafeMutableBytes { buffer -> Bool in
            guard let space = CGColorSpace(name: CGColorSpace.sRGB), let context = CGContext(
                data: buffer.baseAddress,
                width: width,
                height: height,
                bitsPerComponent: 8,
                bytesPerRow: width * 4,
                space: space,
                bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue
            ) else { return false }
            context.draw(crop, in: CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        XCTAssertTrue(isDrawn, "Could not read the screen")

        var blue = 0, gold = 0, white = 0
        for index in stride(from: 0, to: bytes.count, by: 4) {
            let (r, g, b) = (Int(bytes[index]), Int(bytes[index + 1]), Int(bytes[index + 2]))
            if b > 180, b - r > 90 { blue += 1 }
            if r > 210, g > 150, r - b > 90 { gold += 1 }
            if min(r, g, b) > 250 { white += 1 }
        }
        let all = Double(width * height)
        return MarkColours(blue: Double(blue) / all, gold: Double(gold) / all, white: Double(white) / all)
    }
}
