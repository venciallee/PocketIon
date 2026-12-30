import XCTest

/// What you name is a word of the sentence: inline grey capsules inside the composer field,
/// phone files/media/long-text above the text with `✕`, and clean inline names once sent.
/// Sizes come from `specs/ue/ue-spec.json`. The twin on Android is `MessageChipsUiTest`.
extension AntigravityInteractiveUITests {
    // MARK: What the tests share

    private func size(_ group: String, _ name: String) throws -> CGFloat {
        try XCTUnwrap(try iPhoneSizes(group)[name], "\(group).\(name)")
    }

    private func startWithBrowserName(_ server: EmbeddedDesktopMockServer) -> XCUIApplication {
        let app = launchLiveApp(serverPort: server.port)
        addBrowserName(in: app)
        return app
    }

    private func addBrowserName(in app: XCUIApplication, line: UInt = #line) {
        let add = app.buttons[PocketIonAccessibilityID.Composer.addContext].firstMatch
        XCTAssertTrue(add.waitForExistence(timeout: 12), line: line)
        add.tap()
        let browser = app.buttons[PocketIonAccessibilityID.AddContext.browser].firstMatch
        XCTAssertTrue(browser.waitForExistence(timeout: 6), line: line)
        browser.tap()
        let input = textInput(in: app)
        XCTAssertTrue(
            waitUntilCondition(timeout: 6) {
                ((input.value as? String) ?? "").contains("/browser")
            },
            "Adding Browser from + must place /browser inline in the composer field",
            line: line
        )
    }

    /// Files that wait above the text, as if they came from the phone share sheet.
    private func sharedFiles(_ names: [String]) throws -> [String: String] {
        let files = Dictionary(uniqueKeysWithValues: names.map { ($0, Data("Notes".utf8)) })
        return ["ANTIGRAVITY_UITEST_SHARED_FILES": String(decoding: try JSONEncoder().encode(files), as: UTF8.self)]
    }

    /// The skills are on the computer, a message to the Cloud doesn't have them.
    private func pickSkill(_ name: String, typing letters: String, in app: XCUIApplication, line: UInt = #line) {
        let project = app.descendants(matching: .any)["home-project-selector"].firstMatch
        XCTAssertTrue(project.waitForExistence(timeout: 12), line: line)
        selectHomeProject("sample_app_ai", selector: project, in: app)
        let input = textInput(in: app)
        input.tap()
        input.typeText(letters)
        let skill = app.buttons["composer-slash-item-\(name)"].firstMatch
        XCTAssertTrue(skill.waitForExistence(timeout: 8), line: line)
        // The list moves with the keyboard, and a tap in that moment misses it.
        XCTAssertTrue(waitUntilResting(skill, for: 0.4, timeout: 6), line: line)
        skill.tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 6) {
                ((input.value as? String) ?? "").contains(name)
            },
            "A picked skill stands inline in the composer field",
            line: line
        )
    }

    private func textInput(in app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
    }

    private func composerBox(in app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.box].firstMatch
    }

    private func send(in app: XCUIApplication, line: UInt = #line) {
        let send = app.buttons[PocketIonAccessibilityID.Composer.send].firstMatch
        XCTAssertTrue(send.waitForExistence(timeout: 8) && send.isEnabled, line: line)
        XCTAssertTrue(waitUntilResting(send, for: 0.4, timeout: 6), line: line)
        send.tap()
    }

    /// A line of a sent message, not the same words in the title above.
    private func sentLine(_ words: String, in app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH %@", "step-user-"))
            .descendants(matching: .any)
            .matching(NSPredicate(format: "label == %@", words))
            .firstMatch
    }

    // MARK: Inline names in the box

    @MainActor
    func testOnlyTheCrossOfAChipRemovesIt() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let app = launchLiveApp(serverPort: server.port)
        let input = textInput(in: app)
        XCTAssertTrue(input.waitForExistence(timeout: 12))
        input.tap()
        input.typeText("文档 ")
        XCTAssertTrue(waitUntilResting(input, for: 0.4, timeout: 6))
        let plainHeight = input.frame.height
        addBrowserName(in: app)
        XCTAssertTrue(waitUntilResting(input, for: 0.4, timeout: 6))

        let spoken = (input.value as? String) ?? ""
        XCTAssertTrue(spoken.contains("/browser, command"), "Read aloud includes name and kind: \(spoken)")
        XCTAssertEqual(input.frame.height, plainHeight, accuracy: 0.5, "An inline name never makes the line higher")

        // Backspace behind the trailing space + Backspace behind the name takes all of `/browser` once.
        input.tap()
        input.coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: 0.5)).tap()
        input.typeText(XCUIKeyboardKey.delete.rawValue + XCUIKeyboardKey.delete.rawValue)
        XCTAssertTrue(
            waitUntilCondition(timeout: 4) {
                !(((input.value as? String) ?? "").contains("/browser"))
            },
            "One Backspace removes the entire inline name"
        )
    }

    @MainActor
    func testAChipHasNoBorderAndNoBlueFillAndASentCommandHasNoFillAtAll() throws {
        for look in ["light", "dark"] {
            let server = try EmbeddedDesktopMockServer()
            defer { server.stop() }
            let app = launchLiveApp(serverPort: server.port, arguments: ["--ui-appearance", look])
            addBrowserName(in: app)
            let input = textInput(in: app)
            XCTAssertTrue(waitUntilResting(input, for: 0.4, timeout: 6))
            attachScreenshot(named: "Chips_In_The_Box_\(look)")

            // Past the leading globe glyph, the capsule fill and label letters `/browser` stay grey/ink (never blue).
            let labelArea = CGRect(x: input.frame.minX + 26, y: input.frame.minY, width: 64, height: input.frame.height)
            let labelBlue = try pixels(in: labelArea, of: app).all.filter { $0.blue - $0.red > 60 }.count
            XCTAssertEqual(labelBlue, 0, "\(look): a picked inline capsule's fill and label must not be blue")

            send(in: app)
            let line = sentLine("/browser", in: app)
            XCTAssertTrue(line.waitForExistence(timeout: 8))
            XCTAssertTrue(waitUntilResting(line, for: 0.6, timeout: 8))
            attachScreenshot(named: "Chips_Sent_\(look)")
            let behindTheWords = try pixels(in: line.frame, of: app).mostFrequent
            let besideThem = try pixels(
                in: CGRect(x: line.frame.minX - 8, y: line.frame.minY, width: 5, height: line.frame.height),
                of: app
            ).mostFrequent
            XCTAssertTrue(behindTheWords.isLike(besideThem), "\(look): \(behindTheWords) behind the words, \(besideThem) beside them")
            app.terminate()
        }
    }

    @MainActor
    func testManyFilesScrollAboveTheTextAndTheNewestIsInView() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let names = (1...12).map { String(format: "release-notes-%02d.txt", $0) }
        let app = launchLiveApp(serverPort: server.port, environment: try sharedFiles(names))
        let oldest = app.buttons["composer-chip-\(names[0])"].firstMatch
        let newest = app.buttons["composer-chip-\(names[11])"].firstMatch
        XCTAssertTrue(newest.waitForExistence(timeout: 20))
        XCTAssertTrue(waitUntilResting(newest, for: 0.6, timeout: 10))
        attachScreenshot(named: "Chips_Many_Files")

        let chip = try size("button", "chip")
        let lines = try CGFloat(designLimit("chipLines"))
        let room = try lines * (chip + size("distance", "inline")) + chip / 2
        let box = composerBox(in: app).frame
        let input = textInput(in: app)
        XCTAssertEqual(
            input.frame.minY - box.minY,
            try size("distance", "inset") + room + size("distance", "inline"),
            accuracy: 1.5,
            "Three lines and a half, then the text"
        )
        XCTAssertGreaterThan(newest.frame.midY, box.minY, "The newest file is in view")
        XCTAssertLessThan(newest.frame.midY, input.frame.minY, "The newest file is in view and not below it")
        XCTAssertLessThan(oldest.frame.maxY, box.minY, "The oldest is scrolled away")

        // The finger stays on the screen, so it needs more than one drag back to the oldest.
        let from = app.coordinate(withNormalizedOffset: .zero)
            .withOffset(CGVector(dx: newest.frame.minX - 40, dy: box.minY + 40))
        for _ in 0..<5 where oldest.frame.midY <= box.minY {
            from.press(forDuration: 0.05, thenDragTo: from.withOffset(CGVector(dx: 0, dy: 160)))
        }
        XCTAssertTrue(waitUntilCondition(timeout: 4) { oldest.frame.midY > box.minY }, "The oldest can be scrolled to")
        XCTAssertEqual(textInput(in: app).frame.minY, input.frame.minY, accuracy: 1, "The text stays where it is")
    }

    @MainActor
    func testChipsGoOnToTheNextLineWithTheLargestTextAndAreReadInChinese() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let file = "quarterly-release-notes-for-the-sample-app.txt"
        let app = launchLiveApp(
            serverPort: server.port,
            environment: try sharedFiles([file]),
            arguments: [
                "-antigravity.ios.appLanguage", "zh-Hans",
                "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL",
            ]
        )
        let crossOfFile = app.buttons["composer-chip-\(file)"].firstMatch
        XCTAssertTrue(crossOfFile.waitForExistence(timeout: 20))
        addBrowserName(in: app)
        let input = textInput(in: app)
        XCTAssertTrue(waitUntilResting(input, for: 0.4, timeout: 6))
        attachScreenshot(named: "Chips_Largest_Text_Chinese")

        let spoken = (input.value as? String) ?? ""
        XCTAssertTrue(spoken.contains("/browser，命令"), "Chinese read-aloud for inline command: \(spoken)")
        XCTAssertEqual(crossOfFile.label, "移除 \(file)")
        XCTAssertLessThan(crossOfFile.frame.maxY, input.frame.minY + 4, "Phone file stands above the inline text")

        let end = composerBox(in: app).frame.maxX - (try size("distance", "inset"))
        let behindTheCross = try size("chip", "removeRoom") / 2 + size("chip", "between")
        XCTAssertLessThanOrEqual(crossOfFile.frame.midX + behindTheCross, end + 0.5, "A long name is shortened, the ✕ stays")

        let name = app.staticTexts["composer-chip-\(file)-name"].firstMatch.frame
        let widthOfALetter = name.height / 1.2 * 0.5
        XCTAssertGreaterThanOrEqual(name.width, try CGFloat(designLimit("chipName")) * widthOfALetter, "Enough of the name is left")
        crossOfFile.tap()
        XCTAssertTrue(waitForNonExistence(crossOfFile, timeout: 4))
    }

    // MARK: Sent

    @MainActor
    func testAChipAloneCanBeSentAndItsLineIsAsHighAsTheOthers() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let app = startWithBrowserName(server)
        send(in: app)
        XCTAssertTrue(waitUntilCondition(timeout: 8) {
            server.sentMessageBodiesSnapshot().contains { $0.contains("/browser") }
        }, "A command alone is a message")
        let withCommand = sentLine("/browser", in: app)
        XCTAssertTrue(withCommand.waitForExistence(timeout: 8))

        let input = textInput(in: app)
        input.tap()
        input.typeText("Thanks")
        send(in: app)
        let plain = sentLine("Thanks", in: app)
        XCTAssertTrue(plain.waitForExistence(timeout: 8))
        XCTAssertTrue(waitUntilResting(plain, for: 0.4, timeout: 6))
        XCTAssertTrue(withCommand.exists, "It has the same name once the computer has the message")
        XCTAssertEqual(withCommand.frame.height, plain.frame.height, accuracy: 0.5, "A command never makes a line higher")
        let name = ("/browser" as NSString).size(withAttributes: [.font: UIFont.systemFont(ofSize: 17, weight: .medium)])
        let glyphAndGap = try size("chip", "inMessage") + size("chip", "inMessageGap")
        XCTAssertEqual(withCommand.frame.width, glyphAndGap + name.width, accuracy: 1, "The glyph, the gap and the name")
        attachScreenshot(named: "Chips_In_Sent_Message")
    }

    @MainActor
    func testAPickedSkillIsAChipAndAWordOfTheLineOnceItIsSent() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.setUserSkills(["go-testing", "release-notes"])
        let app = launchLiveApp(serverPort: server.port)
        pickSkill("release-notes", typing: "/rel", in: app)
        let input = textInput(in: app)
        XCTAssertTrue(((input.value as? String) ?? "").contains("release-notes, skill"))
        input.typeText("for version two")
        XCTAssertTrue(((input.value as? String) ?? "").contains("for version two"))
        attachScreenshot(named: "Chips_Picked_Skill")
        send(in: app)
        XCTAssertTrue(waitUntilCondition(timeout: 8) {
            server.sentMessageBodiesSnapshot().contains { $0.contains("release-notes") && $0.contains("for version two") }
        })
        let skillFirst = sentLine("release-notes for version two", in: app)
        XCTAssertTrue(skillFirst.waitForExistence(timeout: 8))
        XCTAssertTrue(
            waitUntilCondition(timeout: 4) {
                !(((input.value as? String) ?? "").contains("release-notes"))
            },
            "The inline skill leaves the box with the message"
        )

        input.tap()
        input.typeText("Look at /release-notes again")
        send(in: app)
        let skillInside = sentLine("Look at release-notes again", in: app)
        XCTAssertTrue(skillInside.waitForExistence(timeout: 8), "In the middle of a sentence it is a word of it too")
        input.tap()
        input.typeText("Thanks")
        send(in: app)
        let plain = sentLine("Thanks", in: app)
        XCTAssertTrue(plain.waitForExistence(timeout: 8))
        XCTAssertTrue(waitUntilResting(plain, for: 0.4, timeout: 6))
        XCTAssertEqual(skillFirst.frame.height, plain.frame.height, accuracy: 0.5)
        XCTAssertEqual(skillInside.frame.height, plain.frame.height, accuracy: 0.5)
        attachScreenshot(named: "Chips_Skill_In_Sent_Messages")
    }

    @MainActor
    func testASentFileIsAWordOfTheMessageAndOpens() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.injectPCMessage(
            cascadeId: "cid-sample-review",
            userText: "Here are the notes",
            assistantReply: "Thank you, I read them.",
            files: [["displayName": "notes.md", "mimeType": "text/markdown", "uri": "file:///Users/dev/sample_app_ai/notes.md"]]
        )
        let app = launchLiveApp(serverPort: server.port)
        XCTAssertTrue(openSampleReviewFromHome(in: app))
        let file = app.buttons["step-user-file-notes.md"].firstMatch
        XCTAssertTrue(file.waitForExistence(timeout: 12))
        let words = sentLine("Here are the notes", in: app)
        XCTAssertTrue(words.exists)
        XCTAssertTrue(waitUntilResting(file, for: 0.6, timeout: 8))
        attachScreenshot(named: "Chips_Sent_File")
        XCTAssertEqual(file.frame.minX, words.frame.minX, accuracy: 1, "It stands under the words, in the same bubble")
        let behindTheName = try pixels(in: file.frame.insetBy(dx: 0, dy: 8), of: app).mostFrequent
        let behindTheWords = try pixels(in: words.frame, of: app).mostFrequent
        XCTAssertTrue(behindTheName.isLike(behindTheWords), "No box: \(behindTheName) behind the name, \(behindTheWords) behind the words")

        file.tap()
        XCTAssertTrue(waitUntilCondition(timeout: 8) { !file.isHittable }, "A tap opens the file")
    }

    // MARK: Typed

    @MainActor
    func testWhatIsTypedAfterASlashIsBlueWithoutABox() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let app = launchLiveApp(serverPort: server.port)
        let input = textInput(in: app)
        XCTAssertTrue(input.waitForExistence(timeout: 12))
        input.tap()
        input.typeText("plan this")
        XCTAssertEqual(try bluePixels(in: input, of: app), 0, "Other words stay ink")

        input.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: "plan this".count))
        input.typeText("/pl")
        XCTAssertTrue(waitUntilCondition(timeout: 4) { ((try? self.bluePixels(in: input, of: app)) ?? 0) > 20 })
        attachScreenshot(named: "Chips_Typed_Command")
    }

    /// Blue pixels in the first letters of the box. The cursor is behind the last one.
    private func bluePixels(in input: XCUIElement, of app: XCUIApplication) throws -> Int {
        let letters = CGRect(x: input.frame.minX, y: input.frame.minY, width: 42, height: input.frame.height)
        return try pixels(in: letters, of: app).all.filter { $0.blue - $0.red > 60 }.count
    }

    // MARK: Not sent

    /// The skill was picked, then it went from the computer: the message says so and comes back into the box.
    @MainActor
    func testAMessageWithASkillThatIsGoneCanBeEdited() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.setUserSkills(["go-testing", "release-notes"])
        var app = launchLiveApp(serverPort: server.port)
        pickSkill("release-notes", typing: "/rel", in: app)
        textInput(in: app).typeText("for version two")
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
        let input = textInput(in: app)
        XCTAssertTrue(input.waitForExistence(timeout: 12))
        XCTAssertTrue(waitUntilCondition(timeout: 6) { ((input.value as? String) ?? "").contains("for version two") })
        send(in: app)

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
        XCTAssertTrue(waitForNonExistence(edit, timeout: 6), "It is in the box now, not in the conversation")
        XCTAssertTrue(
            waitUntilCondition(timeout: 6) {
                let text = (input.value as? String) ?? ""
                return text.contains("release-notes") && text.contains("for version two")
            },
            "The message and its inline skill must be back in the box: \(input.value ?? "")"
        )
    }
}

/// A part of the screen as it is drawn.
private struct ScreenPixels {
    struct Colour: Hashable {
        let red: Int, green: Int, blue: Int

        /// How far it is from grey.
        var tint: Int { max(red, green, blue) - min(red, green, blue) }

        func isLike(_ other: Colour) -> Bool {
            max(abs(red - other.red), abs(green - other.green), abs(blue - other.blue)) <= 4
        }
    }

    let width: Int
    let all: [Colour]

    func column(_ x: Int) -> [Colour] { stride(from: x, to: all.count, by: width).map { all[$0] } }

    var mostFrequent: Colour {
        Dictionary(all.map { ($0, 1) }, uniquingKeysWith: +).max { $0.value < $1.value }!.key
    }
}

extension AntigravityInteractiveUITests {
    private func pixels(in frame: CGRect, of app: XCUIApplication) throws -> ScreenPixels {
        let screen = try XCTUnwrap(XCUIScreen.main.screenshot().image.cgImage)
        let scale = CGFloat(screen.width) / app.frame.width
        let part = try XCTUnwrap(screen.cropping(to: frame.applying(CGAffineTransform(scaleX: scale, y: scale)).integral))
        var bytes = [UInt8](repeating: 0, count: part.width * part.height * 4)
        try bytes.withUnsafeMutableBytes { buffer in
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
        let colours = stride(from: 0, to: bytes.count, by: 4).map {
            ScreenPixels.Colour(red: Int(bytes[$0]), green: Int(bytes[$0 + 1]), blue: Int(bytes[$0 + 2]))
        }
        return ScreenPixels(width: part.width, all: colours)
    }
}
