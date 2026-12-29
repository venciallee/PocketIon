import AVFoundation
import UIKit
import XCTest

/// Pictures, videos, files and tables in a reply, in the real app: the system's share sheet, a video that loops, a refused
/// sign-in, a finger on a diagram, and a table that moves as one.
///
/// An extension, so that `verification/ios-simulator-runner.py` can select these tests like the others of the class.
extension AntigravityInteractiveUITests {

    // MARK: Share

    func testShareDiagramAsPictureThroughSystemShareSheet() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        defer { printRequestsIfFailed(server) }
        seedChat(server, lastReply: Self.diagramReply)
        let app = launchLiveApp(serverPort: server.port)
        try openChat(in: app)
        try openDiagram(in: app)

        let share = app.buttons["mermaid-fullscreen-share"].firstMatch
        try require(share.waitForExistence(timeout: 15), "A drawn diagram must have a Share button")
        share.tap()

        let save = try XCTUnwrap(
            saveImageAction(in: app),
            "The system share sheet must offer to save the picture (alert: \(app.alerts.firstMatch.exists))"
        )
        attachScreenshot(named: "Diagram_Share_Sheet")
        save.tap()
        // The runner grants Photos before the tests, so this prompt may not come.
        dismissSpringboardAlerts(maxRounds: 1, firstAlertTimeout: 6)

        XCTAssertTrue(
            waitUntilCondition(timeout: 20) {
                app.state == .runningForeground && !save.exists && share.exists && share.isHittable
            },
            "Saving the picture must lead back to the diagram (app state \(app.state.rawValue), "
                + "sheet still there: \(save.exists))"
        )
        XCTAssertFalse(app.alerts.firstMatch.exists, "Sharing must not end in an alert")

        app.buttons["mermaid-fullscreen-done"].firstMatch.tap()
        XCTAssertTrue(diagramButton(in: app).waitForExistence(timeout: 8), "Close must lead back to the conversation")
    }

    // MARK: Video

    func testVideoInlineHeightFullScreenLoopBackgroundAndRotation() throws {
        let wideClip = try TestClip.make(width: 640, height: 360)
        let tallClip = try TestClip.make(width: 360, height: 640)
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        defer { printRequestsIfFailed(server) }
        let wideName = "wide.\(wideClip.fileExtension)"
        let tallName = "tall.\(tallClip.fileExtension)"
        server.addFile(wideClip.data, uri: Self.fileAddress(wideName))
        server.addFile(tallClip.data, uri: Self.fileAddress(tallName))
        seedChat(server, lastReply: "Two clips:\n\n\(Self.embed(tallName))\n\n\(Self.embed(wideName))")
        let app = launchLiveApp(serverPort: server.port)
        // The two videos fill the screen: the question above them is out of sight.
        try openChat(in: app, showing: "Two clips:")

        // 1. In the reply: as tall as its own proportions say, from 140 pt to a third of the window.
        let wide = app.buttons["Play video \(wideName)"].firstMatch
        let tall = app.buttons["Play video \(tallName)"].firstMatch
        let length = "0:0\(TestClip.seconds)"
        try require(
            waitUntilCondition(timeout: 30) {
                wide.exists && tall.exists && wide.value as? String == length && tall.value as? String == length
            },
            "Both videos must show their first picture and their length (\(length))"
        )
        let tallest = min(420, max(240, (app.frame.height / 3).rounded()))
        let wideHeight = min(tallest, max(140, (wide.frame.width * 9 / 16).rounded(.up)))
        XCTAssertTrue(
            waitUntilCondition(timeout: 5) {
                abs(wide.frame.height - wideHeight) <= 2 && abs(tall.frame.height - tallest) <= 2
            },
            "Expected heights of \(wideHeight) and \(tallest) pt in a window of \(app.frame.height) pt, "
                + "got \(wide.frame) and \(tall.frame)"
        )
        XCTAssertTrue(
            waitUntilCondition(timeout: 5) { (ScreenPixels(of: app)?.share(of: .red, in: wide.frame) ?? 0) > 0.5 },
            "The reply must show the clip's first picture, which is red"
        )
        attachScreenshot(named: "Video_Inline")

        // 2. Full screen: it plays by itself, and from the start again after its end (blue, then red), and goes on.
        wide.tap()
        let done = app.buttons["embed-fullscreen-done"].firstMatch
        try require(done.waitForExistence(timeout: 10), "Tapping the video must open it in full screen")
        let loop = watchClip(for: [.blue, .red, .green], timeout: 60)
        XCTAssertTrue(loop.didSee, "The video must start over after its end; the colours shown were \(loop.seen)")
        attachScreenshot(named: "Video_Full_Screen")

        // 3. Away and back. The app pauses the video when it leaves, so Play may have to be tapped.
        XCUIDevice.shared.press(.home)
        XCTAssertTrue(
            waitUntilCondition(timeout: 10) { app.state != .runningForeground },
            "Home must send the app to the background"
        )
        RunLoop.current.run(until: Date().addingTimeInterval(2))
        app.activate()
        try require(app.wait(for: .runningForeground, timeout: 15), "The app must come back from the background")
        try require(done.waitForExistence(timeout: 8), "The video must still be open after coming back")
        let playedByItself = isClipPlaying()
        XCTAssertTrue(
            playedByItself || playClip(in: app, below: done),
            "The video must play again after coming back from the background"
        )

        // 4. Turned and turned back.
        defer { XCUIDevice.shared.orientation = .portrait }
        for orientation in [UIDeviceOrientation.landscapeLeft, .portrait] {
            XCUIDevice.shared.orientation = orientation
            XCTAssertTrue(
                waitUntilCondition(timeout: 10) {
                    app.state == .runningForeground
                        && (app.frame.width > app.frame.height) == (orientation == .landscapeLeft)
                },
                "The screen must turn with the phone (orientation \(orientation.rawValue), window \(app.frame))"
            )
            XCTAssertTrue(done.waitForExistence(timeout: 5), "Turning the phone must not close the video")
            XCTAssertTrue(isClipPlaying(), "Turning the phone must not stop the video (\(orientation.rawValue))")
            attachScreenshot(named: orientation == .portrait ? "Video_Turned_Back" : "Video_Landscape")
        }

        done.tap()
        XCTAssertTrue(waitForNonExistence(done, timeout: 8), "Close must close the video")
        XCTAssertTrue(wide.waitForExistence(timeout: 8), "Close must lead back to the conversation")
        print(
            "[UITEST-DIAG] video: .\(wideClip.fileExtension), window \(app.frame.size), "
                + "wide \(wide.frame.size), tall \(tall.frame.size), "
                + "colours \(loop.seen), resumed by itself \(playedByItself)"
        )
    }

    // MARK: Refused sign-in

    /// On the local network the computer itself refuses.
    func testRefusedSignInOnFilesAndRetryOnLocalNetwork() throws {
        try checkRefusedSignIn(reason: "refused access") { launchLiveApp(serverPort: $0.port) }
    }

    /// Through the relay it is Google that refuses.
    func testExpiredGoogleSignInOnFilesAndRetryThroughRelay() throws {
        try checkRefusedSignIn(reason: "Your Google sign-in has expired") { server in
            let app = XCUIApplication()
            app.launchEnvironment["ANTIGRAVITY_RELAY_URL"] =
                "http://127.0.0.1:\(server.port)/r/\(EmbeddedDesktopMockServer.relayInstanceId)"
            app.launchEnvironment["ANTIGRAVITY_RELAY_COOKIE"] = "SAPISID=uitest; SID=uitest"
            app.launchEnvironment["ANTIGRAVITY_RELAY_API_KEY"] = "uitest-relay-key"
            app.launchEnvironment["ANTIGRAVITY_HOST_NAME"] = "MacBook-Pro-Live"
            app.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
            app.launchEnvironment["ANTIGRAVITY_UITEST_RESET_STATE"] = "1"
            app.launch()
            return app
        }
    }

    private func checkRefusedSignIn(
        reason: String,
        launch: (EmbeddedDesktopMockServer) -> XCUIApplication
    ) throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        defer { printRequestsIfFailed(server) }
        let pageAddress = Self.fileAddress("report.html")
        let codeAddress = Self.fileAddress("main.go")
        // A page that is one green block: a screenshot tells whether it is drawn.
        let page = "<!doctype html><html><body><div style=\"height:200px;background:#00ff00\"></div></body></html>"
        server.addFile(Data(page.utf8), uri: pageAddress)
        server.addFile(Data("package main\n\nfunc main() {}\n".utf8), uri: codeAddress)
        server.setRefusesFileReads(true)
        seedChat(server, lastReply: "Two files:\n\n\(Self.embed("main.go"))\n\n\(Self.embed("report.html"))")
        let app = launch(server)
        try openChat(in: app)

        // 1. Both say why. Through the relay the app first tries to renew the sign-in, which takes a while.
        let anything = app.descendants(matching: .any)
        let pageReason = anything.matching(
            NSPredicate(format: "label CONTAINS 'report.html' AND label CONTAINS %@", reason)
        ).firstMatch
        let codeName = app.staticTexts["main.go"].firstMatch
        // The page's own reason is a text of its own as well: only its place tells whose it is.
        func codeReason() -> XCUIElement? {
            guard codeName.exists else { return nil }
            let below = codeName.frame.maxY
            return app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", reason))
                .allElementsBoundByIndex.first { abs($0.frame.minY - below) <= 12 }
        }
        let asked = Date()
        try require(pageReason.waitForExistence(timeout: 90), "The page must say '\(reason)'")
        XCTAssertTrue(waitUntilCondition(timeout: 60) { codeReason() != nil }, "The file must say '\(reason)'")
        let waited = Date().timeIntervalSince(asked)
        attachScreenshot(named: "Refused_Sign_In")

        // 2. Retry really asks again, and says the same while the answer is the same.
        let readsBefore = server.fileReadCount(uri: pageAddress)
        retryButton(beside: pageReason, in: app).tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 30) { server.fileReadCount(uri: pageAddress) > readsBefore },
            "Retry must ask for the page again"
        )
        XCTAssertTrue(pageReason.waitForExistence(timeout: 90), "Still refused, the page must say '\(reason)' again")

        // 3. Accepted again: Retry shows what it was about. The page comes last, as it grows.
        server.setRefusesFileReads(false)
        let waiting = try XCTUnwrap(codeReason(), "The file must wait for Retry")
        retryButton(beside: waiting, in: app).tap()
        let codeRow = anything.matching(NSPredicate(format: "label CONTAINS '3 lines'")).firstMatch
        XCTAssertTrue(codeRow.waitForExistence(timeout: 45), "Retry must show the file once the sign-in is accepted")
        XCTAssertNil(codeReason(), "The reason must be gone once the file is there")
        try require(pageReason.exists, "The page must wait for its own Retry")
        retryButton(beside: pageReason, in: app).tap()
        XCTAssertTrue(waitForNonExistence(pageReason, timeout: 10), "Retry must take the reason away")
        var isDrawn = false
        for _ in 0..<4 where !isDrawn {
            isDrawn = waitUntilCondition(timeout: 10) { (ScreenPixels(of: app)?.share(of: .green) ?? 0) > 0.1 }
            // It may have grown below the edge.
            if !isDrawn { app.swipeUp() }
        }
        XCTAssertTrue(isDrawn, "Retry must show the page once the sign-in is accepted")
        XCTAssertFalse(pageReason.exists, "The reason must be gone once the page is there")
        attachScreenshot(named: "Accepted_Sign_In")
        print("[UITEST-DIAG] refused sign-in: '\(reason)' after \(String(format: "%.1f", waited)) s")
    }

    // MARK: A finger on a diagram

    func testDragOnDiagramScrollsConversationAndFullScreenPansAndZooms() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        defer { printRequestsIfFailed(server) }
        seedChat(server, lastReply: Self.diagramReply)
        let app = launchLiveApp(serverPort: server.port)
        try openChat(in: app)
        let expand = diagramButton(in: app)
        try require(expand.waitForExistence(timeout: 30), "A diagram that is cut must have a button to expand it")
        RunLoop.current.run(until: Date().addingTimeInterval(1))

        // 1. In the reply: a drag that starts on the diagram moves the conversation, down and up again. Every time:
        // one in several drags used to be lost.
        let start = expand.frame
        let onDiagram = CGPoint(x: start.minX - 120, y: start.minY - 120)
        // The page in the card is taller than the card, and must stay where it is: what it scrolls, the conversation loses.
        let firstStep = app.staticTexts["Order received"].firstMatch
        try require(firstStep.waitForExistence(timeout: 20), "The words of the diagram must be in the card")
        let place = start.minY - firstStep.frame.minY
        func assertDiagramStays(_ moment: String) {
            let moved = expand.frame.minY - firstStep.frame.minY - place
            XCTAssertLessThan(abs(moved), 2, "The diagram must not scroll inside of its card (\(moment))")
        }
        var moves: [String] = []
        for round in 1...3 {
            let before = expand.frame.minY
            drag(in: app, from: onDiagram, by: CGVector(dx: 0, dy: 140))
            let movedDown = expand.frame.minY - before
            XCTAssertTrue(
                (84...160).contains(movedDown),
                "The conversation must move with a finger that starts on the diagram: 140 pt, not \(movedDown) (\(round))"
            )
            assertDiagramStays("\(round), down")
            drag(in: app, from: onDiagram, by: CGVector(dx: 0, dy: -140))
            let movedBack = expand.frame.minY - before
            XCTAssertLessThan(abs(movedBack), 40, "The same drag upwards must lead back (\(round))")
            assertDiagramStays("\(round), up")
            moves.append("\(movedDown) and back to \(movedBack)")
        }
        XCTAssertFalse(
            app.buttons["mermaid-fullscreen-done"].firstMatch.exists,
            "A drag is no tap: it must not open the diagram"
        )

        // 2. Full screen. The red step in the middle of the diagram tells where the page is and how large.
        try openDiagram(in: app)
        let fit = try settledMarker(in: app, "The diagram must be drawn in full screen")
        let zoomIn = app.buttons["Zoom in"].firstMatch
        try require(zoomIn.waitForExistence(timeout: 5), "The full screen must have a Zoom in button")
        for _ in 0..<3 {
            zoomIn.tap()
            RunLoop.current.run(until: Date().addingTimeInterval(0.4))
        }
        let zoomed = try settledMarker(in: app, "The middle of the diagram must stay in view while zooming in")
        XCTAssertGreaterThan(zoomed.width, fit.width * 1.5, "Zoom in must enlarge the diagram")

        let middle = CGPoint(x: app.frame.midX, y: app.frame.midY)
        drag(in: app, from: middle, by: CGVector(dx: 0, dy: -80))
        let afterUp = try settledMarker(in: app, "The step must still be in view after a drag upwards")
        let movedUp = zoomed.midY - afterUp.midY
        XCTAssertTrue((48...92).contains(movedUp), "The page must move up with the finger: 80 pt, not \(movedUp)")
        XCTAssertLessThan(abs(afterUp.midX - zoomed.midX), 12, "A drag upwards must not move the page sideways")

        drag(in: app, from: middle, by: CGVector(dx: -60, dy: 0))
        let afterLeft = try settledMarker(in: app, "The step must still be in view after a drag to the left")
        let movedLeft = afterUp.midX - afterLeft.midX
        XCTAssertTrue((32...70).contains(movedLeft), "The page must move left with the finger: 60 pt, not \(movedLeft)")
        attachScreenshot(named: "Diagram_Zoomed_And_Moved")

        // 3. Two fingers.
        app.buttons["Fit"].firstMatch.tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 5) { abs((marker(in: app)?.width ?? 0) - fit.width) <= 6 },
            "Fit must show the whole diagram again (\(fit.width) pt wide step, not \(marker(in: app)?.width ?? 0))"
        )
        let canvas = app.webViews.allElementsBoundByIndex.max {
            $0.frame.width * $0.frame.height < $1.frame.width * $1.frame.height
        } ?? app
        canvas.pinch(withScale: 2, velocity: 2)
        let pinched = try settledMarker(in: app, "The step must still be in view after a pinch")
        XCTAssertGreaterThan(pinched.width, fit.width * 1.3, "Two fingers moving apart must enlarge the diagram")
        attachScreenshot(named: "Diagram_Pinched")

        // 4. Back in the conversation, where it was.
        app.buttons["mermaid-fullscreen-done"].firstMatch.tap()
        XCTAssertTrue(waitForNonExistence(zoomIn, timeout: 6), "The full screen must close")
        XCTAssertTrue(expand.isHittable, "The diagram must be back in the conversation")
        print(
            "[UITEST-DIAG] diagram: conversation of 140 pt \(moves.joined(separator: ", ")); "
                + "full screen \(movedUp) of 80 pt up, \(movedLeft) of 60 pt left; "
                + "step \(fit.width) pt wide, \(zoomed.width) by button, \(pinched.width) by two fingers"
        )
    }

    // MARK: Code in a sentence

    /// SwiftUI breaks the lines of a text with a `displayPadding` later than those of any other text, so lines with a grey
    /// chip ran up to 14 pt into the margin.
    func testCodeInSentencesStaysInsideTheMargins() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        defer { printRequestsIfFailed(server) }
        seedChat(server, lastReply: Self.codeReply)
        let app = launchLiveApp(serverPort: server.port)
        try openChat(in: app, showing: "Last line")

        let first = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'First line'")).firstMatch
        let last = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Last line'")).firstMatch
        try require(first.exists && last.exists, "The first and the last line of the reply must be on the screen")
        try require(waitUntilResting(last), "The conversation must come to rest")
        let rows = Int(first.frame.maxY)...Int(last.frame.minY)
        try require(rows.count > 200, "The whole reply must fit on the screen (rows \(rows))")

        let margin = 16, width = Int(app.frame.width)
        var used: ClosedRange<Int>?
        // The scroll indicator and the edge effects of the screen need a moment to go.
        let isInside = waitUntilCondition(timeout: 6) {
            used = ScreenPixels(of: app)?.usedColumns(inRows: rows)
            guard let used else { return false }
            return used.lowerBound >= margin - 1 && used.upperBound <= width - margin
        }
        let left = (used?.lowerBound ?? 0) - margin, right = width - margin - 1 - (used?.upperBound ?? 0)
        print("[UITEST-DIAG] code in sentences: \(left) pt to the left margin, \(right) pt to the right margin")
        attachScreenshot(named: "Code_In_Sentences")
        XCTAssertTrue(isInside, "Text and chips must stay inside the margins (left \(left) pt, right \(right) pt)")
        XCTAssertLessThan(right, 14, "Full lines must still reach the right margin (\(right) pt left)")

        // The chip of a line that is nothing but code is wider than the text it is drawn with: it must not be cut.
        let code = app.staticTexts.matching(NSPredicate(format: "label == 'swift test'")).firstMatch
        try require(code.exists, "The line of code must be on the screen")
        let line = Int(code.frame.minY)...Int(code.frame.maxY)
        let pixels = try XCTUnwrap(ScreenPixels(of: app))
        let chip = try XCTUnwrap(pixels.usedColumns(inRows: line), "The chip must be drawn")
        let letters = try XCTUnwrap(pixels.usedColumns(inRows: line, contrast: 160), "The code must be drawn")
        let before = letters.lowerBound - chip.lowerBound, after = chip.upperBound - letters.upperBound
        print("[UITEST-DIAG] chip alone: \(before) pt before the letters, \(after) pt after them")
        XCTAssertTrue((4...8).contains(before), "The chip must begin 4 pt before the code, not \(before)")
        XCTAssertTrue((4...8).contains(after), "The chip must end 4 pt after the code, not \(after)")
    }

    // MARK: Tables

    /// The agent wrote the area once for two rows. It stands above them, and what it leaves is enough for the numbers.
    @MainActor
    func testTableWithOneNameForSeveralRowsNeedsNoSwipe() throws {
        let app = launchTables("table-groups")
        let names = [0, 2, 4].map { app.descendants(matching: .any)["markdown-table-name-\($0)"].firstMatch }
        try require(names[0].waitForExistence(timeout: 10), "The first area must stand above its rows")
        try require(waitUntilResting(names[0]), "The conversation must come to rest")
        attachScreenshot(named: "Table_Groups")
        XCTAssertEqual(names.map(\.label), ["Area: Build", "Area: Load", "Area: Code"])
        XCTAssertFalse(app.descendants(matching: .any)["markdown-table-name-1"].exists)
        XCTAssertFalse(app.staticTexts["Area"].exists, "The column of the areas is gone, with its head")
        XCTAssertFalse(app.buttons["markdown-table-expand"].exists, "It fits, so there is nothing to expand")

        let rows = (0..<6).map { app.descendants(matching: .any)["markdown-table-row-\($0)"].firstMatch.frame }
        XCTAssertLessThanOrEqual(names[0].frame.maxY, rows[0].minY + 1)
        XCTAssertLessThanOrEqual(rows[1].maxY, names[1].frame.minY + 1)
        XCTAssertLessThanOrEqual(names[1].frame.maxY, rows[2].minY + 1)
        for change in ["−31%", "−53%", "−35%", "−92%", "−13%", "−89%"] {
            let number = app.staticTexts[change].firstMatch
            XCTAssertTrue(number.isHittable, "\(change) must be in view without a swipe")
            XCTAssertLessThanOrEqual(number.frame.maxX, app.frame.width - 15, "\(change) must stay inside the margin")
        }

        app.staticTexts["Image size"].firstMatch.press(forDuration: 1.2)
        let copy = app.buttons["Copy table"].firstMatch
        try require(copy.waitForExistence(timeout: 5), "Holding a table must offer to copy it")
        copy.tap()
        try require(waitForNonExistence(copy, timeout: 5), "The menu must close")
        // The runner can't read the pasteboard of the app, so the app shows what is in it.
        let input = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        input.tap()
        input.press(forDuration: 1.0)
        let paste = app.menuItems["Paste"].firstMatch
        try require(paste.waitForExistence(timeout: 5), "The table must be on the pasteboard")
        paste.tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 6) {
                let text = input.value as? String ?? ""
                return text.hasPrefix("Area\tCheck\tBefore\tNow\tChange\nBuild\tImage size\t412 MB")
                    && text.contains("\n\tCold start, first request\t1.9 s")
            },
            "The table must be copied as it was written (\(input.value as? String ?? "nothing"))"
        )
    }

    @MainActor
    func testWideTableMovesAsOneWithItsNames() throws {
        let app = launchTables("table-wide")
        let expand = app.buttons["markdown-table-expand"].firstMatch
        try require(expand.waitForExistence(timeout: 10), "Eight columns must offer to expand")
        try require(waitUntilResting(expand), "The conversation must come to rest")
        XCTAssertTrue(app.staticTexts["1–3 of 8 columns"].exists)
        let name = app.staticTexts["acme"].firstMatch
        XCTAssertTrue(name.isHittable)
        swipeToTheEnd(ofTableAt: app.staticTexts["globex"].firstMatch, in: app)
        XCTAssertTrue(app.staticTexts["5–8 of 8 columns"].waitForExistence(timeout: 4), "The end must count four columns")
        attachScreenshot(named: "Table_Wide_End")
        XCTAssertFalse(name.exists && name.isHittable, "The names must move away with their table")

        // Full screen scrolls the whole table together too: column 0 is no longer frozen.
        expand.tap()
        let fullRow = app.descendants(matching: .any)["markdown-table-full-row-0"].firstMatch
        try require(fullRow.waitForExistence(timeout: 6), "Full screen table must open")
        let fullFirst = app.staticTexts["acme"].firstMatch
        try require(fullFirst.waitForExistence(timeout: 4), "The first column must appear full screen")
        let fullFirstBefore = fullFirst.frame.minX
        swipeToTheEnd(ofTableAt: fullFirst, in: app)
        XCTAssertLessThan(fullFirst.frame.minX, fullFirstBefore - 20, "The first column must scroll with the rest full screen")
        attachScreenshot(named: "Table_Wide_Full_End")
        app.buttons["markdown-table-close"].firstMatch.tap()
        XCTAssertTrue(waitForNonExistence(fullRow, timeout: 6))
    }

    @MainActor
    func testNameOfSeveralRowsHoldsStillWhileItsTableMoves() throws {
        let app = launchTables("table-names")
        let name = app.descendants(matching: .any)["markdown-table-name-0"].firstMatch
        try require(name.waitForExistence(timeout: 10), "The tenant must stand above its rows")
        try require(waitUntilResting(name), "The conversation must come to rest")
        XCTAssertTrue(app.staticTexts["1–3 of 7 columns"].exists, "The tenants are no column any more")
        let place = name.frame
        XCTAssertEqual(place.minX, 16, accuracy: 1)
        swipeToTheEnd(ofTableAt: app.staticTexts["Tuesday"].firstMatch, in: app)
        XCTAssertTrue(app.staticTexts["4–7 of 7 columns"].waitForExistence(timeout: 4))
        attachScreenshot(named: "Table_Names_End")
        XCTAssertTrue(name.isHittable)
        XCTAssertEqual(name.frame.minX, place.minX, accuracy: 1, "A name must hold still at the left edge")
        let left = try XCTUnwrap(leftmostInk(of: name, in: app), "The name must be drawn")
        XCTAssertLessThanOrEqual(left, 18, "The left edge of the table must not fade its names")

        // Away and back: the conversation keeps the table's cell for another message meanwhile.
        for _ in 0..<8 where name.exists && name.isHittable { app.swipeDown() }
        try require(!(name.exists && name.isHittable), "The tables must be scrolled out of view")
        for _ in 0..<8 where !(name.exists && name.isHittable) { app.swipeUp() }
        try require(waitUntilResting(name), "The tables must be back in view")
        swipeToTheEnd(ofTableAt: app.staticTexts["Tuesday"].firstMatch, in: app)
        XCTAssertTrue(app.staticTexts["4–7 of 7 columns"].waitForExistence(timeout: 4))
        attachScreenshot(named: "Table_Names_Back")
        XCTAssertEqual(leftmostInk(of: name, in: app), left, "The left edge must not fade the names of a table that came back")

        app.buttons.matching(identifier: "markdown-table-expand").element(boundBy: 1).tap()
        let wide = app.descendants(matching: .any)["markdown-table-full-name-2"].firstMatch
        try require(wide.waitForExistence(timeout: 6), "The names must stand above their rows full screen too")
        XCTAssertEqual(wide.label, "Tenant: globex")
        XCTAssertTrue(waitForTextContaining("7 columns", in: app, timeout: 4))
        let widePlace = wide.frame
        let firstFullCell = app.staticTexts["Monday"].firstMatch
        try require(firstFullCell.waitForExistence(timeout: 4), "The first column must be visible full screen")
        swipeToTheEnd(ofTableAt: firstFullCell, in: app)
        XCTAssertEqual(wide.frame.minX, widePlace.minX, accuracy: 1, "Group names must still hold still full screen")
        let wideLeft = try XCTUnwrap(leftmostInk(of: wide, in: app), "The full-screen group name must be drawn")
        XCTAssertLessThanOrEqual(wideLeft, 18, "The left edge fade full screen must not fade its names")
        attachScreenshot(named: "Table_Names_Full_Screen")
        app.buttons["markdown-table-close"].firstMatch.tap()
        XCTAssertTrue(waitForNonExistence(wide, timeout: 6))
    }

    /// The first point from the left where a letter of `element` is drawn nearly in full.
    @MainActor
    private func leftmostInk(of element: XCUIElement, in app: XCUIApplication) -> Int? {
        let middle = Int(element.frame.midY)
        return ScreenPixels(of: app)?.usedColumns(inRows: (middle - 6)...(middle + 6), contrast: 300)?.lowerBound
    }

    @MainActor
    private func launchTables(_ showcase: String) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-showcase", showcase, "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        return app
    }

    @MainActor
    private func swipeToTheEnd(ofTableAt cell: XCUIElement, in app: XCUIApplication) {
        let y = cell.frame.midY
        let origin = app.coordinate(withNormalizedOffset: .zero)
        for _ in 0..<5 {
            origin.withOffset(CGVector(dx: app.frame.width * 0.85, dy: y))
                .press(forDuration: 0.05, thenDragTo: origin.withOffset(CGVector(dx: app.frame.width * 0.2, dy: y)))
        }
    }

    // MARK: What the conversation says

    /// Taller than a reply may be, so it is cut there. Its middle step is plain red.
    private static let diagramReply = """
        The steps of an order:

        ```mermaid
        flowchart TD
          A[Order received] --> B1[Check stock]
          A --> B2[Check payment]
          A --> B3[Check address]
          B1 --> C[Reserve items]
          B2 --> C
          B3 --> C
          C --> M[Approve order]
          M --> D[Create parcel]
          D --> E1[Print label]
          D --> E2[Send invoice]
          D --> E3[Tell customer]
          E1 --> F[Ship]
          E2 --> F
          E3 --> F
          style M fill:#ff0000,stroke:#ff0000,color:#ff0000
        ```
        """

    /// Full lines, a chip at the start of a line, one that breaks, and one alone.
    private static let codeReply = """
        First line, without code.

        修复已经合入 `main`，把 `isReadInLinearTime` 放进 `HtmlTagsTest`，然后运行 `gradlew jvmTest` 看结果；另外 `chipPadding` \
        现在是四点，右边的 `trailingKern` 也算在字宽里，所以 `width` 要小一点。

        `viewportHistoryPageSize` reads `AdaptivePreload` after a `leftover` request, so `measureTime` was off by `400`.

        - 列表里的 `code` 也一样，要在 `margin` 之前换行，不管 `chip` 前后有没有空格，也不管它有多长。
        - Run `tool -project Demo.xcodeproj -scheme Demo build-for-testing -derivedDataPath .build/DerivedData` twice.

        `swift test`

        Last line, without code.
        """

    private static func fileAddress(_ name: String) -> String { "file:///Users/dev/sample_app_ai/\(name)" }

    private static func embed(_ name: String) -> String { "<agent-embed src=\"\(fileAddress(name))\"></agent-embed>" }

    /// Enough above the last reply to scroll.
    private func seedChat(_ server: EmbeddedDesktopMockServer, lastReply: String) {
        for turn in 1...4 {
            server.injectPCMessage(
                cascadeId: "cid-sample-review",
                userText: "Synthetic context turn \(turn)",
                assistantReply: "Acknowledged synthetic context turn \(turn) with sufficient height to make the chat scrollable."
            )
        }
        server.injectPCMessage(cascadeId: "cid-sample-review", userText: "Show it here", assistantReply: lastReply)
    }

    // MARK: Steps

    /// Ends the test here if `condition` is false: what follows would only repeat the failure.
    private func require(
        _ condition: Bool,
        _ message: String,
        file: StaticString = #filePath,
        line: UInt = #line
    ) throws {
        _ = try XCTUnwrap(condition ? true : nil, message, file: file, line: line)
    }

    /// Batch E2E only exposes the text log.
    private func printRequestsIfFailed(_ server: EmbeddedDesktopMockServer) {
        guard let testRun, testRun.totalFailureCount > 0 else { return }
        print("[UITEST-DIAG] \(name) requests: \(server.requestLogSnapshot(last: 150))")
    }

    private func openChat(in app: XCUIApplication, showing text: String = "Show it here") throws {
        try require(openSampleReviewFromHome(in: app), "The seeded conversation must open from Home")
        try require(waitForTextContaining(text, in: app, timeout: 30), "The conversation must open at its end")
    }

    private func diagramButton(in app: XCUIApplication) -> XCUIElement {
        app.buttons["mermaid-expand-fullscreen-pill"].firstMatch
    }

    private func openDiagram(in app: XCUIApplication) throws {
        let expand = diagramButton(in: app)
        try require(expand.waitForExistence(timeout: 30), "A diagram that is cut must have a button to expand it")
        expand.tap()
        try require(
            app.buttons["mermaid-fullscreen-done"].firstMatch.waitForExistence(timeout: 10),
            "The button must open the diagram in full screen"
        )
    }

    /// The share sheet is the system's: its rows may be further down or behind "View More".
    private func saveImageAction(in app: XCUIApplication) -> XCUIElement? {
        let isSave = NSPredicate(format: "label == 'Save Image' OR label == 'Save to Photos'")
        let save = app.descendants(matching: .any).matching(isSave).firstMatch
        if save.waitForExistence(timeout: 30) && save.isHittable { return save }
        for _ in 0..<3 {
            let more = app.descendants(matching: .any).matching(NSPredicate(format: "label == 'View More'")).firstMatch
            if more.exists && more.isHittable {
                more.tap()
            } else {
                app.swipeUp()
            }
            if save.waitForExistence(timeout: 4) && save.isHittable { return save }
        }
        return save.exists ? save : nil
    }

    private func retryButton(beside row: XCUIElement, in app: XCUIApplication) -> XCUIElement {
        let middle = row.frame.midY
        return app.buttons.matching(NSPredicate(format: "label == 'Retry'")).allElementsBoundByIndex.min {
            abs($0.frame.midY - middle) < abs($1.frame.midY - middle)
        } ?? app.buttons["Retry"].firstMatch
    }

    /// One finger, slowly, resting at the end so that nothing rolls on.
    private func drag(in app: XCUIApplication, from start: CGPoint, by distance: CGVector) {
        let finger = app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: start.x, dy: start.y))
        finger.press(
            forDuration: 0.05,
            thenDragTo: finger.withOffset(distance),
            withVelocity: .slow,
            thenHoldForDuration: 0.3
        )
        RunLoop.current.run(until: Date().addingTimeInterval(0.5))
    }

    // MARK: What the screen shows

    private func marker(in app: XCUIApplication) -> CGRect? {
        ScreenPixels(of: app)?.box(of: .red)
    }

    /// Where the red step is, once it is there and rests.
    private func settledMarker(in app: XCUIApplication, _ message: String) throws -> CGRect {
        var last: CGRect?
        var isSettled = false
        _ = waitUntilCondition(timeout: 15) {
            let now = marker(in: app)
            isSettled = now != nil && now == last
            last = now
            return isSettled
        }
        return try XCTUnwrap(isSettled ? last : nil, message)
    }

    /// Watches the open video until these colours have come by, one right after the other.
    private func watchClip(
        for order: [ScreenPixels.Colour],
        timeout: TimeInterval
    ) -> (didSee: Bool, seen: String) {
        var seen: [ScreenPixels.Colour] = []
        let didSee = waitUntilCondition(timeout: timeout) {
            if let colour = ScreenPixels.clipColour(), colour != seen.last { seen.append(colour) }
            return Array(seen.suffix(order.count)) == order
        }
        return (didSee, seen.map { "\($0)" }.joined(separator: ", "))
    }

    /// Each colour lasts three seconds, so a video that plays has another one soon.
    private func isClipPlaying() -> Bool {
        var first: ScreenPixels.Colour?
        return waitUntilCondition(timeout: 8) {
            guard let colour = ScreenPixels.clipColour() else { return false }
            guard let known = first else {
                first = colour
                return false
            }
            return colour != known
        }
    }

    /// Taps the system player's Play. The first tap may only bring its buttons back.
    private func playClip(in app: XCUIApplication, below bar: XCUIElement) -> Bool {
        let play = app.buttons.matching(
            NSPredicate(format: "label == 'Play' OR label == 'Play/Pause' OR identifier == 'Play/Pause'")
        ).firstMatch
        let middle = app.coordinate(withNormalizedOffset: .zero)
            .withOffset(CGVector(dx: app.frame.midX, dy: (bar.frame.maxY + app.frame.maxY) / 2))
        for _ in 0..<4 {
            if !play.waitForExistence(timeout: 1) {
                middle.tap()
                _ = play.waitForExistence(timeout: 1.5)
            }
            // The player hides its buttons again after a few seconds. A tap by place still lands then, on the picture.
            if let frame = (try? play.snapshot())?.frame, !frame.isEmpty {
                app.coordinate(withNormalizedOffset: .zero)
                    .withOffset(CGVector(dx: frame.midX, dy: frame.midY))
                    .tap()
            } else {
                middle.tap()
            }
            if isClipPlaying() { return true }
        }
        return false
    }
}

// MARK: - The screen's colours

/// The screen as it looks. Accessibility tells neither which picture of a video is showing nor where a page has moved.
@MainActor
private struct ScreenPixels {
    /// One channel, and little of the other two: also a picture under the player's shade.
    enum Colour: Int, CaseIterable {
        case red, green, blue
    }

    private let columns: Int
    private let rows: Int
    private let bytes: [UInt8]

    /// A pixel for each point of an upright app, so places are those of `XCUIElement.frame`.
    init?(of app: XCUIApplication) {
        self.init(columns: Int(app.frame.width), rows: Int(app.frame.height))
    }

    private init?(columns: Int, rows: Int) {
        guard columns > 0, rows > 0,
              let picture = XCUIScreen.main.screenshot().image.cgImage,
              let space = CGColorSpace(name: CGColorSpace.sRGB) else { return nil }
        var bytes = [UInt8](repeating: 0, count: columns * rows * 4)
        let isDrawn = bytes.withUnsafeMutableBytes { buffer -> Bool in
            guard let context = CGContext(
                data: buffer.baseAddress,
                width: columns,
                height: rows,
                bitsPerComponent: 8,
                bytesPerRow: columns * 4,
                space: space,
                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
            ) else { return false }
            context.draw(picture, in: CGRect(x: 0, y: 0, width: columns, height: rows))
            return true
        }
        guard isDrawn else { return nil }
        self.columns = columns
        self.rows = rows
        self.bytes = bytes
    }

    /// The colour of the test video on the screen, whichever way up the phone is. Nothing else there is as colourful.
    static func clipColour() -> Colour? {
        guard let pixels = ScreenPixels(columns: 100, rows: 100) else { return nil }
        return Colour.allCases.first { pixels.share(of: $0) > 0.1 }
    }

    private func has(_ colour: Colour, x: Int, y: Int) -> Bool {
        let start = (y * columns + x) * 4
        let own = Int(bytes[start + colour.rawValue])
        guard own >= 70 else { return false }
        for channel in 0..<3 where channel != colour.rawValue && Int(bytes[start + channel]) * 100 > own * 45 {
            return false
        }
        return true
    }

    /// How much of `frame` has this colour, from 0 to 1.
    func share(of colour: Colour, in frame: CGRect? = nil) -> Double {
        let screen = CGRect(x: 0, y: 0, width: columns, height: rows)
        let area = (frame ?? screen).intersection(screen).integral.intersection(screen)
        guard !area.isEmpty else { return 0 }
        var count = 0
        for y in Int(area.minY)..<Int(area.maxY) {
            for x in Int(area.minX)..<Int(area.maxX) where has(colour, x: x, y: y) { count += 1 }
        }
        return Double(count) / Double(area.width * area.height)
    }

    /// From the first to the last column that isn't empty in these rows. Empty is what the screen's left edge looks like;
    /// a high `contrast` leaves only letters.
    func usedColumns(inRows range: ClosedRange<Int>, contrast: Int = 12) -> ClosedRange<Int>? {
        var used: ClosedRange<Int>?
        for y in range.clamped(to: 0...(rows - 1)) {
            let row = y * columns * 4
            for x in 0..<columns {
                let difference = (0..<3).reduce(0) { $0 + abs(Int(bytes[row + x * 4 + $1]) - Int(bytes[row + $1])) }
                guard difference > contrast else { continue }
                used = min(used?.lowerBound ?? x, x)...max(used?.upperBound ?? x, x)
            }
        }
        return used
    }

    /// Where this colour is, or nil if there is too little of it.
    func box(of colour: Colour) -> CGRect? {
        var inColumn = [Int](repeating: 0, count: columns)
        var inRow = [Int](repeating: 0, count: rows)
        for y in 0..<rows {
            for x in 0..<columns where has(colour, x: x, y: y) {
                inColumn[x] += 1
                inRow[y] += 1
            }
        }
        guard let left = inColumn.firstIndex(where: { $0 >= 10 }),
              let right = inColumn.lastIndex(where: { $0 >= 10 }),
              let top = inRow.firstIndex(where: { $0 >= 10 }),
              let bottom = inRow.lastIndex(where: { $0 >= 10 }) else { return nil }
        return CGRect(x: left, y: top, width: right - left + 1, height: bottom - top + 1)
    }
}

// MARK: - A video made on the spot

/// Nine seconds: three red, three green, three blue. So a screenshot tells where the video is.
private struct TestClip {
    static let seconds = 9

    let data: Data
    let fileExtension: String

    private struct CannotWrite: Error {
        let reason: String
    }

    /// H.264, or a row of JPEGs where the machine has no H.264 encoder.
    static func make(width: Int, height: Int) throws -> TestClip {
        do {
            return TestClip(data: try write(.h264, .mp4, width, height), fileExtension: "mp4")
        } catch {
            print("[UITEST-DIAG] no H.264 here (\(error)), writing JPEGs instead")
            return TestClip(data: try write(.jpeg, .mov, width, height), fileExtension: "mov")
        }
    }

    private static func write(
        _ codec: AVVideoCodecType,
        _ fileType: AVFileType,
        _ width: Int,
        _ height: Int
    ) throws -> Data {
        let file = FileManager.default.temporaryDirectory.appendingPathComponent("uitest-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: file) }
        let writer = try AVAssetWriter(outputURL: file, fileType: fileType)
        let input = AVAssetWriterInput(
            mediaType: .video,
            outputSettings: [AVVideoCodecKey: codec, AVVideoWidthKey: width, AVVideoHeightKey: height]
        )
        let pictures = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: input, sourcePixelBufferAttributes: nil)
        guard writer.canAdd(input) else { throw CannotWrite(reason: "input refused") }
        writer.add(input)
        guard writer.startWriting() else { throw writer.error ?? CannotWrite(reason: "not started") }
        writer.startSession(atSourceTime: .zero)

        let colours = try [0xFFFF_0000, 0xFF00_FF00, 0xFF00_00FF].map { try picture($0, width, height) }
        let picturesPerSecond = 10
        for index in 0..<(seconds * picturesPerSecond) {
            let limit = Date().addingTimeInterval(10)
            while !input.isReadyForMoreMediaData {
                guard writer.status == .writing, Date() < limit else {
                    throw writer.error ?? CannotWrite(reason: "stuck at picture \(index)")
                }
                usleep(2_000)
            }
            let time = CMTime(value: CMTimeValue(index), timescale: CMTimeScale(picturesPerSecond))
            let colour = colours[index * colours.count / (seconds * picturesPerSecond)]
            guard pictures.append(colour, withPresentationTime: time) else {
                throw writer.error ?? CannotWrite(reason: "picture \(index) refused")
            }
        }
        input.markAsFinished()
        writer.endSession(atSourceTime: CMTime(value: CMTimeValue(seconds), timescale: 1))
        let isFinished = DispatchSemaphore(value: 0)
        writer.finishWriting { isFinished.signal() }
        guard isFinished.wait(timeout: .now() + 30) == .success, writer.status == .completed else {
            throw writer.error ?? CannotWrite(reason: "not finished")
        }
        return try Data(contentsOf: file)
    }

    /// One plain colour, as `0xAARRGGBB`.
    private static func picture(_ colour: UInt32, _ width: Int, _ height: Int) throws -> CVPixelBuffer {
        var made: CVPixelBuffer?
        CVPixelBufferCreate(kCFAllocatorDefault, width, height, kCVPixelFormatType_32BGRA, nil, &made)
        guard let made else { throw CannotWrite(reason: "no picture") }
        CVPixelBufferLockBaseAddress(made, [])
        defer { CVPixelBufferUnlockBaseAddress(made, []) }
        guard let base = CVPixelBufferGetBaseAddress(made) else { throw CannotWrite(reason: "no pixels") }
        let count = CVPixelBufferGetBytesPerRow(made) * height / MemoryLayout<UInt32>.size
        // BGRA in memory is ARGB as a little-endian number.
        base.bindMemory(to: UInt32.self, capacity: count).update(repeating: colour.littleEndian, count: count)
        return made
    }
}
