import XCTest

/// Every sheet that stands on `PocketIonModalSheet`, held against the numbers of `v2-ds-sheets`. A change that moves
/// another sheet onto it adds a line to `sheets`.
///
/// An extension, so that `verification/ios-simulator-runner.py` can select these tests like the others of the class.
extension AntigravityInteractiveUITests {
    struct SheetCase {
        enum Kind {
            /// Opens half: more rows than fit.
            case list
            /// A list that needs less than half.
            case few
            case short
            case form
        }

        let showcase: String
        let root: String
        let kind: Kind
        var wayOut = "btn-sheet-close"
        var list = "sheet-list"
        /// The title of a row, and where it starts: 32 without an icon, 78 with one. In a button it has to be a row
        /// with a second line: a text that is alone in a button has the frame of the whole row.
        var row: String
        var rowStart: CGFloat = 32
        var hasPinned = false
        var hasAction = false
    }

    /// The home indicator's strip on every iPhone that has one.
    private static let homeIndicator: CGFloat = 34

    private static let sheets = [
        artifacts,
        search,
        globalSearch,
        branches,
        projects,
        models,
        SheetCase(showcase: "ue20-few", root: "sheet_showcase_few", kind: .few, row: "ledger-svc-wt"),
        SheetCase(showcase: "ue20-short", root: "sheet_showcase_short", kind: .short, row: "feat/ratelimit"),
        SheetCase(
            showcase: "ue20-short-pinned",
            root: "sheet_showcase_short",
            kind: .short,
            row: "feat/ratelimit",
            hasPinned: true
        ),
        SheetCase(
            showcase: "ue20-form",
            root: "sheet_showcase_form",
            kind: .form,
            wayOut: "btn-sheet-cancel",
            row: "main",
            hasAction: true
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
        row: "feat/transfer-rate-limiter",
        hasPinned: true
    )

    static let globalSearch = SheetCase(
        showcase: "ue01c",
        root: "global-search-sheet",
        kind: .list,
        wayOut: "btn-close-global-search",
        row: "Upgrade to Go 1.25"
    )

    static let branches = SheetCase(
        showcase: "ue21-branch",
        root: "home-branch-picker-sheet",
        kind: .list,
        wayOut: "btn-close-branch-picker",
        list: "branch-picker-list",
        row: "feat/rate-limiter-per-tenant",
        hasPinned: true
    )

    static let projects = SheetCase(
        showcase: "ue21-project",
        root: "home-project-sheet",
        kind: .list,
        wayOut: "btn-close-project-picker",
        row: "payments-gateway",
        hasPinned: true
    )

    static let models = SheetCase(
        showcase: "ue21-model",
        root: "model-picker-sheet",
        kind: .list,
        wayOut: "btn-close-model",
        row: "Orchestrator",
        rowStart: 78
    )

    func testSheetsHaveTheSameMarginsAndHeights() throws {
        var half: CGFloat?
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
                assertHalf(root, in: app, sheet.showcase)
                XCTAssertEqual(root.frame.minY, half ?? root.frame.minY, accuracy: 1, "\(sheet.showcase): as every list")
                half = root.frame.minY
                assertLowerEnd(in: app, of: root, sheet, at: 16)
                scrollToFull(app, root, sheet)
                if sheet.hasPinned { assertLowerEnd(in: app, of: root, sheet, at: Self.homeIndicator) }
            case .few:
                XCTAssertGreaterThan(root.frame.minY, screen.height / 2 + 20, "\(sheet.showcase): as high as its rows")
                assertLowerEnd(in: app, of: root, sheet, at: 16)
                scrollToFull(app, root, sheet)
            case .short:
                XCTAssertGreaterThan(root.frame.minY, screen.height * 0.15, "\(sheet.showcase): as tall as its content")
                assertLowerEnd(in: app, of: root, sheet, at: 16)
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
            if sheet.hasAction {
                let action = app.buttons["btn-sheet-action"].firstMatch
                XCTAssertEqual(action.frame.height / scale, 44, accuracy: 1, "\(sheet.showcase): the action")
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

    /// What was typed is still there while another page covers it, so a swipe there must not drop it either.
    func testFormKeepsWhatWasTypedBelowAnotherPage() throws {
        let pages = SheetCase(showcase: "ue20-form-pages", root: "sheet_showcase_form_pages", kind: .form, row: "main")
        let (app, root) = try openSheet(pages)
        app.buttons["sheet-showcase-from"].firstMatch.tap()
        let back = app.buttons["btn-sheet-back"].firstMatch
        XCTAssertTrue(back.waitForExistence(timeout: 4), "The list opens in the same sheet")
        swipeDown(root, in: app)
        XCTAssertFalse(waitForNonExistence(root, timeout: 2), "A swipe must not drop what was typed on the page below")
        back.tap()
        let field = app.textFields["sheet-showcase-name"].firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 4))
        XCTAssertEqual(field.value as? String, "feat/rate-limit")
        app.buttons["btn-sheet-cancel"].firstMatch.tap()
        XCTAssertTrue(waitForNonExistence(root, timeout: 4), "Cancel closes without asking")
    }

    /// Two rows need less than half. A sheet that came up half with grey rows stays there all the same.
    func testListKeepsItsHeightWhenItsRowsCome() throws {
        let loads = SheetCase(showcase: "ue20-few-loads", root: "sheet_showcase_few", kind: .list, row: "ledger-svc-wt")
        let (app, root) = try openSheet(loads)
        assertHalf(root, in: app, "While the rows come")
        let top = root.frame.minY
        XCTAssertTrue(root.staticTexts[loads.row].firstMatch.waitForExistence(timeout: 10))
        XCTAssertFalse(
            waitUntilCondition(timeout: 2) { abs(root.frame.minY - top) > 1 },
            "The rows must not move the sheet, it is at \(root.frame.minY)"
        )
    }

    func testRowThatCannotBePickedDoesNotTakeTheTap() throws {
        let (app, _) = try openSheet(Self.search)
        let taken = app.buttons.matching(NSPredicate(format: "label CONTAINS 'fix/settlement-clock'")).firstMatch
        XCTAssertTrue(taken.waitForExistence(timeout: 4))
        XCTAssertFalse(taken.isEnabled, "The button itself is off, so VoiceOver says so")
        taken.tap()
        let main = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'main'")).firstMatch
        XCTAssertTrue(main.isSelected, "What was picked stays picked")
        XCTAssertFalse(taken.isSelected)
    }

    func testSmallControlsInArtifactsAreBigEnoughToTouch() throws {
        let (app, root) = try openSheet(Self.artifacts)
        scrollToFull(app, root, Self.artifacts)
        let tab = app.buttons["artifacts-filter-docs"].firstMatch
        XCTAssertTrue(tab.waitForExistence(timeout: 4))
        XCTAssertGreaterThanOrEqual(tab.frame.height.rounded(), 44)

        tab.tap()
        let link = app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'btn-overview-open-pull-request-'")).firstMatch
        XCTAssertTrue(link.waitForExistence(timeout: 4), "The pull request is under the documents")
        XCTAssertGreaterThanOrEqual(link.frame.height.rounded(), 44)
        XCTAssertGreaterThanOrEqual(link.frame.width.rounded(), 44)
        XCTAssertTrue(link.label.hasPrefix("Open pull request"), "Not only an arrow: \(link.label)")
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

    func openSheet(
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
        waitUntilStill(root)
        return (app, root)
    }

    /// iOS 26 lays a sheet out as wide as the screen and draws it smaller while it isn't full, to keep it off the
    /// screen's edges. Frames come back as drawn.
    func drawnScale(of root: XCUIElement, in app: XCUIApplication) -> CGFloat {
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

    /// The system's half is a little more than half of the screen: 415 of 874 are left above the sheet.
    private func assertHalf(_ root: XCUIElement, in app: XCUIApplication, _ name: String) {
        XCTAssertEqual(root.frame.minY / app.frame.height, 0.475, accuracy: 0.01, "\(name): opens half")
    }

    /// From what is lowest in the sheet, pinned or the last box, to the sheet's edge.
    ///
    /// The frame of the sheet's element may end above the home indicator, so the edge comes from the screen: a sheet that
    /// isn't full stays as far from its lower end as from its sides.
    private func assertLowerEnd(in app: XCUIApplication, of root: XCUIElement, _ sheet: SheetCase, at distance: CGFloat) {
        let lowest: XCUIElement
        if sheet.hasPinned {
            lowest = app.descendants(matching: .any)["sheet-pinned"].firstMatch
        } else if sheet.kind == .list {
            return // More rows than fit: the last box ends below the sheet's edge.
        } else {
            let boxes = app.descendants(matching: .any).matching(identifier: "sheet-section-box")
            lowest = boxes.element(boundBy: boxes.count - 1)
        }
        let edge = app.frame.maxY - root.frame.minX
        XCTAssertEqual(
            (edge - lowest.frame.maxY) / drawnScale(of: root, in: app),
            distance,
            accuracy: 1.5,
            "\(sheet.showcase): from the lowest thing to the sheet's edge"
        )
    }

    func scrollToFull(_ app: XCUIApplication, _ root: XCUIElement, _ sheet: SheetCase) {
        app.descendants(matching: .any)[sheet.list].firstMatch.swipeUp()
        XCTAssertTrue(
            waitUntilCondition { root.frame.minY < app.frame.height * 0.15 },
            "\(sheet.showcase): full after a scroll, not at \(root.frame.minY)"
        )
        waitUntilStill(root)
    }

    func waitUntilStill(_ root: XCUIElement) {
        var last = CGRect.null
        _ = waitUntilCondition(timeout: 5) {
            defer { last = root.frame }
            return root.frame == last
        }
    }

    func swipeDown(_ root: XCUIElement, in app: XCUIApplication) {
        let top = app.coordinate(withNormalizedOffset: .zero)
            .withOffset(CGVector(dx: app.frame.midX, dy: root.frame.minY + 30))
        top.press(forDuration: 0.05, thenDragTo: top.withOffset(CGVector(dx: 0, dy: app.frame.height * 0.7)))
    }
}
