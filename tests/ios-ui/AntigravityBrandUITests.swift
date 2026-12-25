import CoreGraphics
import XCTest

/// The mark on its tile, where it stands for the app: blue and gold in its ring, on a tile that follows the appearance.
final class AntigravityBrandUITests: XCTestCase {
    override func setUp() {
        super.setUp()
        continueAfterFailure = false
    }

    @MainActor
    func testWelcomeDrawsTheMarkInItsColours() throws {
        for appearance in ["dark", "light"] {
            let app = launch(["--ui-showcase", "UE00_WELCOME", "--ui-appearance", appearance])
            let name = app.staticTexts["PocketIon"].firstMatch
            XCTAssertTrue(name.waitForExistence(timeout: 15), "Welcome must show the app's name")
            // 88 wide, in the middle above the name.
            let tile = CGRect(x: name.frame.midX - 44, y: name.frame.minY - 20 - 88, width: 88, height: 88)
            try assertMark(in: app, on: tile, isDark: appearance == "dark", what: "Welcome, \(appearance)")
            XCTAssertFalse(
                app.images.allElementsBoundByIndex.contains { $0.frame.intersects(tile.insetBy(dx: 20, dy: 20)) },
                "VoiceOver passes over the tile, the name under it says it all"
            )
            app.terminate()
        }
    }

    @MainActor
    func testSidebarDrawsTheMarkInItsColours() throws {
        for appearance in ["dark", "light"] {
            let app = launch(["--ui-verify", "UE01B_SIDEBAR_DRAWER", "--ui-appearance", appearance])
            // The tile and the name are one button that closes the sidebar.
            let head = app.buttons["btn-close-sidebar"].firstMatch
            XCTAssertTrue(head.waitForExistence(timeout: 15), "The sidebar must start with the app's tile and name")
            // 30 wide, at the button's left edge.
            let tile = CGRect(x: head.frame.minX, y: head.frame.midY - 15, width: 30, height: 30)
            try assertMark(in: app, on: tile, isDark: appearance == "dark", what: "Sidebar, \(appearance)")
            app.terminate()
        }
    }

    @MainActor
    private func launch(_ arguments: [String]) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = arguments
        app.launch()
        return app
    }

    /// Looks again for a few seconds: the page may still be fading in.
    @MainActor
    private func assertMark(in app: XCUIApplication, on tile: CGRect, isDark: Bool, what: String) throws {
        let deadline = Date().addingTimeInterval(8)
        var share = Share()
        repeat {
            let picture = try XCTUnwrap(XCUIScreen.main.screenshot().image.cgImage)
            share = try Self.share(of: picture, in: tile, scale: CGFloat(picture.width) / app.frame.width)
            if share.blue > 0.03, share.gold > 0.006, isDark ? share.white < 0.1 : share.white > 0.3 { return }
            RunLoop.current.run(until: Date().addingTimeInterval(0.5))
        } while Date() < deadline

        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = what
        attachment.lifetime = .keepAlways
        add(attachment)
        XCTFail("\(what): the ring must be blue and gold, on a \(isDark ? "dark" : "white") tile, was \(share)")
    }

    /// How much of a part of the screen has the ring's blue, its gold, and white, from 0 to 1.
    private struct Share {
        var blue = 0.0
        var gold = 0.0
        var white = 0.0
    }

    private static func share(of image: CGImage, in frame: CGRect, scale: CGFloat) throws -> Share {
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
        return Share(blue: Double(blue) / all, gold: Double(gold) / all, white: Double(white) / all)
    }
}
