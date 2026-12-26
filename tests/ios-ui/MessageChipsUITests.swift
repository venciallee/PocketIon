import XCTest

/// What you add to a message is a quiet chip in the box, and part of the sentence once it is sent.
extension AntigravityInteractiveUITests {
    private static let commandChip = "composer-workflow-chip"

    private func startWithBrowserChip(_ server: EmbeddedDesktopMockServer) -> XCUIApplication {
        let app = launchLiveApp(serverPort: server.port)
        addBrowserChip(in: app)
        return app
    }

    private func addBrowserChip(in app: XCUIApplication, line: UInt = #line) {
        let add = app.buttons[PocketIonAccessibilityID.Composer.addContext].firstMatch
        XCTAssertTrue(add.waitForExistence(timeout: 12), line: line)
        add.tap()
        let browser = app.buttons[PocketIonAccessibilityID.AddContext.browser].firstMatch
        XCTAssertTrue(browser.waitForExistence(timeout: 6), line: line)
        browser.tap()
        XCTAssertTrue(app.buttons[Self.commandChip].waitForExistence(timeout: 6), line: line)
    }

    /// A line of a sent message, not the same words in the title above.
    private func sentLine(_ words: String, in app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH %@", "step-user-"))
            .descendants(matching: .any)
            .matching(NSPredicate(format: "label == %@", words))
            .firstMatch
    }

    private func chipName(in app: XCUIApplication) -> XCUIElement {
        app.staticTexts["\(Self.commandChip)-name"].firstMatch
    }

    @MainActor
    func testOnlyTheCrossOfAChipRemovesIt() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let app = startWithBrowserChip(server)
        let cross = app.buttons[Self.commandChip].firstMatch
        let name = chipName(in: app)
        XCTAssertEqual(name.label, "/browser, command")
        XCTAssertEqual(cross.label, "Remove /browser")
        XCTAssertTrue(waitUntilResting(cross, for: 0.4, timeout: 6))

        let box = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.box].firstMatch
        let glyphAndGap: CGFloat = 10 + 16 + 6
        XCTAssertEqual(name.frame.minX - box.frame.minX, 16 + glyphAndGap, accuracy: 1, "The chip starts where the text starts")

        name.tap()
        XCTAssertFalse(waitForNonExistence(cross, timeout: 1.5), "Nothing but the ✕ takes a chip away")

        // The ✕ is drawn small and can be touched 22 from its middle.
        let middle = cross.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        middle.withOffset(CGVector(dx: 0, dy: -19)).tap()
        XCTAssertTrue(waitForNonExistence(cross, timeout: 4), "The touch is 44 high")
    }

    @MainActor
    func testAChipAloneCanBeSentAndItsLineIsAsHighAsTheOthers() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let app = startWithBrowserChip(server)
        let send = app.buttons[PocketIonAccessibilityID.Composer.send].firstMatch
        XCTAssertTrue(send.waitForExistence(timeout: 4) && send.isEnabled)
        send.tap()
        XCTAssertTrue(waitUntilCondition(timeout: 8) {
            server.sentMessageBodiesSnapshot().contains { $0.contains("/browser") }
        }, "A command alone is a message")
        let withCommand = sentLine("/browser", in: app)
        XCTAssertTrue(withCommand.waitForExistence(timeout: 8))

        let input = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        input.tap()
        input.typeText("Thanks")
        XCTAssertTrue(send.waitForExistence(timeout: 4))
        send.tap()
        let plain = sentLine("Thanks", in: app)
        XCTAssertTrue(plain.waitForExistence(timeout: 8))
        XCTAssertTrue(waitUntilResting(plain, for: 0.4, timeout: 6))
        XCTAssertTrue(withCommand.exists, "It has the same name once the computer has the message")
        XCTAssertEqual(withCommand.frame.height, plain.frame.height, accuracy: 0.5, "A command never makes a line higher")
        let name = ("/browser" as NSString).size(withAttributes: [.font: UIFont.systemFont(ofSize: 17, weight: .medium)])
        XCTAssertEqual(withCommand.frame.width, 15 + 3 + name.width, accuracy: 1, "The glyph, a gap of 3 and the name")
        attachScreenshot(named: "Chips_In_Sent_Message")
    }

    @MainActor
    func testWhatIsTypedAfterASlashIsBlueWithoutABox() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let app = launchLiveApp(serverPort: server.port)
        let input = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        XCTAssertTrue(input.waitForExistence(timeout: 12))
        input.tap()
        input.typeText("plan this")
        XCTAssertEqual(try bluePixels(in: input, of: app), 0, "Other words stay ink")

        input.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: "plan this".count))
        input.typeText("/plan this")
        XCTAssertTrue(waitUntilCondition(timeout: 4) { ((try? self.bluePixels(in: input, of: app)) ?? 0) > 60 })
        attachScreenshot(named: "Chips_Typed_Command")
    }

    /// Blue pixels in the first letters of the box. The cursor is behind the last one.
    private func bluePixels(in input: XCUIElement, of app: XCUIApplication) throws -> Int {
        let letters = CGRect(x: input.frame.minX, y: input.frame.minY, width: 38, height: input.frame.height)
        let screen = try XCTUnwrap(XCUIScreen.main.screenshot().image.cgImage)
        let scale = CGFloat(screen.width) / app.frame.width
        let part = try XCTUnwrap(
            screen.cropping(to: letters.applying(CGAffineTransform(scaleX: scale, y: scale)).integral)
        )
        var pixels = [UInt8](repeating: 0, count: part.width * part.height * 4)
        try pixels.withUnsafeMutableBytes { buffer in
            let context = try XCTUnwrap(
                CGContext(
                    data: buffer.baseAddress,
                    width: part.width,
                    height: part.height,
                    bitsPerComponent: 8,
                    bytesPerRow: part.width * 4,
                    space: CGColorSpaceCreateDeviceRGB(),
                    bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
                )
            )
            context.draw(part, in: CGRect(x: 0, y: 0, width: part.width, height: part.height))
        }
        return stride(from: 0, to: pixels.count, by: 4).filter { Int(pixels[$0 + 2]) - Int(pixels[$0]) > 60 }.count
    }

    /// The skill was picked, then it went from the computer: the message says so and comes back into the box.
    @MainActor
    func testAMessageWithASkillThatIsGoneCanBeEdited() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.setUserSkills(["go-testing", "release-notes"])
        var app = launchLiveApp(serverPort: server.port)
        var input = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        XCTAssertTrue(input.waitForExistence(timeout: 12))
        // The skills are on the computer, a message to the Cloud doesn't have them.
        let project = app.descendants(matching: .any)["home-project-selector"].firstMatch
        XCTAssertTrue(project.waitForExistence(timeout: 5))
        selectHomeProject("sample_app_ai", selector: project, in: app)
        input.tap()
        input.typeText("/rel")
        let skill = app.buttons["composer-slash-item-release-notes"].firstMatch
        XCTAssertTrue(skill.waitForExistence(timeout: 8))
        skill.tap()
        input.typeText("for version two")
        // The draft is saved a moment after the last letter.
        RunLoop.current.run(until: Date().addingTimeInterval(1.5))

        server.setUserSkills(["go-testing"])
        app.terminate()
        app = XCUIApplication()
        app.launchEnvironment["ANTIGRAVITY_UITEST_RESET_STATE"] = "0"
        app.launchEnvironment["ANTIGRAVITY_BACKEND_URL"] = "http://127.0.0.1:\(server.port)"
        app.launchEnvironment["ANTIGRAVITY_CSRF_TOKEN"] = "uitest-csrf-token"
        app.launchEnvironment["ANTIGRAVITY_HOST_NAME"] = "MacBook-Pro-Live"
        app.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
        app.launch()
        input = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        XCTAssertTrue(input.waitForExistence(timeout: 12))
        XCTAssertTrue(waitUntilCondition(timeout: 6) { (input.value as? String)?.contains("for version two") == true })
        let send = app.buttons[PocketIonAccessibilityID.Composer.send].firstMatch
        XCTAssertTrue(send.waitForExistence(timeout: 8))
        send.tap()

        let edit = app.buttons.matching(
            NSPredicate(format: "identifier IN %@", ["btn-user-failed-edit", "btn-empty-failed-edit"])
        ).firstMatch
        XCTAssertTrue(edit.waitForExistence(timeout: 12))
        XCTAssertEqual(edit.label, "Edit")
        XCTAssertTrue(waitForTextContaining("Couldn’t find /release-notes", in: app, timeout: 4))
        attachScreenshot(named: "Chips_Skill_Is_Gone")
        XCTAssertFalse(
            server.sentMessageBodiesSnapshot().contains { $0.contains("for version two") },
            "A message without its skill must not go out"
        )
        edit.tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 6) { (input.value as? String) == "/release-notes for version two" },
            "The message must be in the box again"
        )
    }
}
