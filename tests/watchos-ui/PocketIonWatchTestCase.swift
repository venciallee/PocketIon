import CoreGraphics
import XCTest

/// What all UI tests of the Watch need: opening the app on a sample, and reading the screen.
@MainActor
class PocketIonWatchTestCase: XCTestCase {
    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    func launchWatchApp(
        verifyScene: String,
        wristLocked: Bool = false,
        approvalRisk: String? = nil,
        approvalCase: String? = nil,
        deepLink: String? = nil,
        language: String = "en",
        extraArguments: [String] = []
    ) -> XCUIApplication {
        let app = XCUIApplication()
        var args = ["--watch-verify", verifyScene] + extraArguments
        if wristLocked {
            args.append("--watch-wrist-locked")
            app.launchEnvironment["POCKETION_WATCH_WRIST_LOCKED"] = "1"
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
        // The samples speak the language of the simulator, which is that of the Mac.
        app.launchArguments = args + ["-AppleLanguages", "(\(language))", "-AppleLocale", language == "en" ? "en_US" : "zh_CN"]
        app.launchEnvironment["POCKETION_WATCH_VERIFY"] = verifyScene
        app.launch()
        return app
    }

    func waitForTextAnywhere(
        _ substring: String,
        in app: XCUIApplication,
        timeout: TimeInterval = 5
    ) -> Bool {
        let predicate = NSPredicate(format: "label CONTAINS[c] %@", substring)
        return app.descendants(matching: .any).matching(predicate).firstMatch.waitForExistence(timeout: timeout)
    }

    func pixel(at place: CGPoint, of app: XCUIApplication) throws -> (red: Int, green: Int, blue: Int) {
        let picture = try XCTUnwrap(XCUIScreen.main.screenshot().image.cgImage)
        let scale = CGFloat(picture.width) / app.frame.width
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

    /// The left end of a pill, where no words are.
    func isWhite(_ pill: XCUIElement, of app: XCUIApplication) throws -> Bool {
        let (red, green, blue) = try pixel(at: CGPoint(x: pill.frame.minX + 8, y: pill.frame.midY), of: app)
        print("[WATCH-UITEST] pill \(red) \(green) \(blue)")
        return min(red, green, blue) > 200
    }
}
