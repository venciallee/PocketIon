import XCTest

/// Every sheet that stands on `PocketIonModalSheet`, held against the numbers of `v2-ds-sheets`. A change that moves
/// another sheet onto it adds a line to `sheets`.
///
/// An extension, so that `verification/ios-simulator-runner.py` can select these tests like the others of the class.
extension AntigravityInteractiveUITests {
    private struct SheetCase {
        enum Kind { case list, short, form }

        let showcase: String
        let root: String
        let kind: Kind
        var wayOut = "btn-sheet-close"
        /// The title of a row, and where it starts: 32 without an icon, 78 with one. In a button it has to be a row
        /// with a second line: a text that is alone in a button has the frame of the whole row.
        var row: String
        var rowStart: CGFloat = 32
    }

    private static let sheets = [
        artifacts,
        search,
        SheetCase(showcase: "ue20-short", root: "sheet_showcase_short", kind: .short, row: "feat/ratelimit"),
        SheetCase(
            showcase: "ue20-form",
            root: "sheet_showcase_form",
            kind: .form,
            wayOut: "btn-sheet-cancel",
            row: "main"
        ),
    ]

    private static let artifacts = SheetCase(
        showcase: "ue07c",
        root: "sheet_conversation_overview",
        kind: .list,
        wayOut: "btn-close-overview",
        row: "Walkthrough · v2.3",
        rowStart: 78
    )

    private static let search = SheetCase(
        showcase: "ue20-search",
        root: "sheet_showcase_search",
        kind: .list,
        row: "feat/transfer-rate-limiter"
    )

    func testSheetsHaveTheSameMarginsAndHeights() throws {
        for sheet in Self.sheets {
            let (app, root) = try openSheet(sheet)
            assertBoxes(in: app, of: root, at: 16, sheet.showcase)

            let row = root.staticTexts[sheet.row].firstMatch
            XCTAssertEqual(
                (row.frame.minX - root.frame.minX) / drawnScale(of: root, in: app),
                sheet.rowStart,
                accuracy: 1,
                "\(sheet.showcase): text of a row"
            )

            let screen = app.frame
            switch sheet.kind {
            case .list:
                XCTAssertGreaterThan(root.frame.minY, screen.height * 0.45, "\(sheet.showcase): opens half or lower")
                app.descendants(matching: .any)["sheet-list"].firstMatch.swipeUp()
                XCTAssertTrue(
                    waitUntilCondition { root.frame.minY < screen.height * 0.15 },
                    "\(sheet.showcase): full after a scroll, not at \(root.frame.minY)"
                )
            case .short:
                XCTAssertGreaterThan(root.frame.minY, screen.height * 0.45, "\(sheet.showcase): as tall as its content")
            case .form:
                XCTAssertLessThan(root.frame.minY, screen.height * 0.15, "\(sheet.showcase): full from the start")
            }

            let wayOut = app.buttons[sheet.wayOut].firstMatch
            XCTAssertTrue(wayOut.waitForExistence(timeout: 4), "\(sheet.showcase): the way out")
            let scale = drawnScale(of: root, in: app)
            XCTAssertEqual(wayOut.frame.height / scale, 44, accuracy: 1, "\(sheet.showcase): the way out")
            if sheet.kind != .form {
                XCTAssertEqual(wayOut.frame.width / scale, 44, accuracy: 1, "\(sheet.showcase): the way out")
            }
            wayOut.tap()
            XCTAssertTrue(waitForNonExistence(root, timeout: 4), "\(sheet.showcase): closes")
        }
    }

    /// One number moves the boxes of every sheet: none of them has a margin of its own.
    func testSheetMarginIsOneNumber() throws {
        for sheet in Self.sheets {
            let (app, root) = try openSheet(sheet, extraArguments: ["--ui-sheet-edge", "24"])
            assertBoxes(in: app, of: root, at: 24, sheet.showcase)
        }
    }

    /// The field and what is opened inside need the room. Back returns to the list, in the same sheet.
    func testSheetGoesFullForItsFieldAndForWhatOpensInside() throws {
        let (app, root) = try openSheet(Self.search)
        XCTAssertFalse(app.buttons["btn-sheet-close"].exists, "At half the field has the whole row")
        app.textFields["sheet-search-field"].firstMatch.tap()
        XCTAssertTrue(waitUntilCondition { root.frame.minY < app.frame.height * 0.15 }, "Full while someone types")
        XCTAssertTrue(app.buttons["btn-sheet-close"].firstMatch.waitForExistence(timeout: 4), "Close joins the field")

        let (artifacts, list) = try openSheet(Self.artifacts)
        list.staticTexts[Self.artifacts.row].firstMatch.tap()
        let back = artifacts.buttons["btn-artifact-viewer-close"].firstMatch
        XCTAssertTrue(back.waitForExistence(timeout: 4), "The document opens in the same sheet")
        XCTAssertTrue(waitUntilCondition { list.frame.minY < artifacts.frame.height * 0.15 }, "What opens inside is full")
        back.tap()
        XCTAssertTrue(
            artifacts.buttons["btn-close-overview"].firstMatch.waitForExistence(timeout: 4),
            "Back returns to the list"
        )
    }

    func testFormKeepsWhatWasTypedUntilCancel() throws {
        let typed = SheetCase(showcase: "ue20-form-typed", root: "sheet_showcase_form", kind: .form, row: "main")
        let (app, root) = try openSheet(typed)
        let field = app.textFields["sheet-showcase-name"].firstMatch
        XCTAssertEqual(field.value as? String, "feat/rate-limit")
        swipeDown(root, in: app)
        XCTAssertFalse(waitForNonExistence(root, timeout: 2), "A swipe must not drop what was typed")
        app.buttons["btn-sheet-cancel"].firstMatch.tap()
        XCTAssertTrue(waitForNonExistence(root, timeout: 4), "Cancel closes without asking")

        let empty = SheetCase(showcase: "ue20-form", root: "sheet_showcase_form", kind: .form, row: "main")
        let (emptyApp, emptyRoot) = try openSheet(empty)
        swipeDown(emptyRoot, in: emptyApp)
        XCTAssertTrue(waitForNonExistence(emptyRoot, timeout: 4), "With nothing typed a swipe closes it")
    }

    func testArtifactsSayWhyTheyDidNotLoad() throws {
        let failed = SheetCase(showcase: "ue07c-failed", root: Self.artifacts.root, kind: .list, row: "")
        let (app, root) = try openSheet(failed)
        XCTAssertTrue(app.staticTexts["Couldn’t load artifacts"].waitForExistence(timeout: 4))
        XCTAssertTrue(app.staticTexts["MacBook Pro didn’t answer."].exists)
        XCTAssertTrue(app.buttons["btn-sheet-retry"].firstMatch.isHittable)
        XCTAssertFalse(app.descendants(matching: .any)["overview-empty-state"].exists)
        let height = root.frame.height
        app.buttons["btn-sheet-retry"].firstMatch.tap()
        XCTAssertEqual(root.frame.height, height, accuracy: 1, "Retry must not move the sheet")

        let offline = SheetCase(showcase: "ue07c-offline", root: Self.artifacts.root, kind: .list, row: "")
        let (offlineApp, _) = try openSheet(offline)
        XCTAssertTrue(
            offlineApp.descendants(matching: .any)["sheet-section-box"].firstMatch.exists,
            "What is stored stays when the computer is offline"
        )
        offlineApp.descendants(matching: .any)["sheet-list"].firstMatch.swipeUp()
        offlineApp.descendants(matching: .any)["sheet-list"].firstMatch.swipeUp()
        XCTAssertTrue(offlineApp.staticTexts["MacBook Pro is offline"].waitForExistence(timeout: 4))
    }

    private func openSheet(
        _ sheet: SheetCase,
        extraArguments: [String] = []
    ) throws -> (app: XCUIApplication, root: XCUIElement) {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-showcase", sheet.showcase, "--ui-language", "en"]
            + ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
            + extraArguments
        app.launch()
        let root = app.descendants(matching: .any)[sheet.root].firstMatch
        XCTAssertTrue(root.waitForExistence(timeout: 20), "\(sheet.showcase) must open its sheet")
        // Measured only when it has stopped moving.
        var last = CGRect.null
        _ = waitUntilCondition(timeout: 5) {
            defer { last = root.frame }
            return root.frame == last
        }
        return (app, root)
    }

    /// iOS 26 lays a sheet out as wide as the screen and draws it smaller while it isn't full, to keep it off the
    /// screen's edges. Frames come back as drawn.
    private func drawnScale(of root: XCUIElement, in app: XCUIApplication) -> CGFloat {
        root.frame.width / app.frame.width
    }

    /// Against the sheet and not against the screen: a half sheet has a margin of its own.
    private func assertBoxes(in app: XCUIApplication, of root: XCUIElement, at edge: CGFloat, _ name: String) {
        let box = app.descendants(matching: .any)["sheet-section-box"].firstMatch
        XCTAssertTrue(box.waitForExistence(timeout: 4), "\(name): a box")
        let scale = drawnScale(of: root, in: app)
        XCTAssertEqual((box.frame.minX - root.frame.minX) / scale, edge, accuracy: 1, "\(name): left of the box")
        XCTAssertEqual((root.frame.maxX - box.frame.maxX) / scale, edge, accuracy: 1, "\(name): right of the box")
    }

    private func swipeDown(_ root: XCUIElement, in app: XCUIApplication) {
        let top = app.coordinate(withNormalizedOffset: .zero)
            .withOffset(CGVector(dx: app.frame.midX, dy: root.frame.minY + 30))
        top.press(forDuration: 0.05, thenDragTo: top.withOffset(CGVector(dx: 0, dy: app.frame.height * 0.7)))
    }
}
