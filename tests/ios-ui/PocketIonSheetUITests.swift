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

        var showcase: String
        /// The scenes of the whole app start with `--ui-verify`.
        var argument = "--ui-showcase"
        let root: String
        let kind: Kind
        var wayOut = "btn-sheet-close"
        var list = "sheet-list"
        /// The title of a row, and where it starts: 32 without an icon, 78 with one. In a button it has to be a row
        /// with a second line: a text that is alone in a button has the frame of the whole row. `nil` where a row is
        /// one element for VoiceOver.
        var row: String?
        var rowStart: CGFloat = 32
        var hasPinned = false
        var action: String?
        /// What is lowest, where that isn't a box: the words under it.
        var lowest: String?
        /// What to tap for the sheet to open, where the scene is the page below it.
        var opener: String?
        /// Something as wide as a box, in a sheet that has none.
        var box = "sheet-section-box"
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
            action: "btn-sheet-action"
        ),
        activity,
        location,
        addContext,
        SheetCase(
            showcase: "ue22-permissions",
            root: "permissions-preset-popover",
            kind: .short,
            wayOut: "btn-permissions-done",
            row: "Request Review",
            rowStart: 78,
            lowest: "permissions-note"
        ),
        SheetCase(
            showcase: "ue22-display-options",
            root: "display-options-sheet",
            kind: .short,
            wayOut: "sheet-done-btn",
            row: "Auto pin",
            rowStart: 78,
            action: "sheet-reset-btn"
        ),
        SheetCase(
            showcase: "ue22-compat",
            root: "sheet-desktop-version-compat",
            kind: .short,
            wayOut: "btn-compat-sheet-done",
            row: "Minimum Antigravity version",
            action: "btn-sheet-action"
        ),
        SheetCase(
            showcase: "UE05_CREATE_PROJECT",
            argument: "--ui-verify",
            root: "create-project-page",
            kind: .form,
            wayOut: "btn-cancel-project",
            action: "btn-submit-create-project"
        ),
        SheetCase(
            showcase: "UE06C_AUTOMATION_EDIT",
            argument: "--ui-verify",
            root: "automation-edit-sheet",
            kind: .form,
            wayOut: "btn-cancel-automation-edit",
            action: "btn-save-automation-edit"
        ),
        SheetCase(showcase: "UE08B_SLASH_MENU", argument: "--ui-verify", root: "slash-menu-card", kind: .list),
        SheetCase(
            showcase: "UE03_CONTEXT_MENU_PIN",
            argument: "--ui-verify",
            root: "sheet-context-preview",
            kind: .short,
            wayOut: "btn-close-context-preview"
        ),
        SheetCase(
            showcase: "UE22_SIDE_QUESTION",
            root: "sheet_side_question",
            kind: .few,
            wayOut: "btn_close_side_question",
            hasPinned: true,
            box: "btn_insert_btw_into_main"
        ),
        SheetCase(showcase: "UE22_AGENT_QUESTION", root: "sheet-agent-question", kind: .few),
        SheetCase(
            showcase: "UE22_NEW_QUESTION",
            root: "sheet-agent-question",
            kind: .form,
            wayOut: "btn-sheet-cancel"
        ),
        SheetCase(showcase: "UE22_FEEDBACK", root: "sheet-feedback-github", kind: .form, wayOut: "btn-feedback-close"),
        SheetCase(
            showcase: "UE22_COMMAND_OUTPUT",
            root: "sheet-command-output-fullscreen",
            kind: .form,
            wayOut: "btn-command-output-close",
            action: "btn-command-output-copy"
        ),
        SheetCase(
            showcase: "UE22_FILE_CHANGES",
            root: "sheet-single-file-diff",
            kind: .form,
            wayOut: "btn-single-file-done",
            action: "btn-single-file-copy"
        ),
        SheetCase(
            showcase: "UE22_LICENCES",
            root: "sheet-license",
            kind: .list,
            hasPinned: true,
            opener: "row-license-kotlin-multiplatform"
        ),
        SheetCase(
            showcase: "UE22_APP_UPDATE",
            root: "sheet-app-update",
            kind: .few,
            hasPinned: true,
            opener: "row-about-check-update"
        ),
        folderMissing,
        SheetCase(
            showcase: "UE12_TURN_DIFF_REVIEW",
            argument: "--ui-verify",
            root: "diff-file-switcher",
            kind: .few,
            wayOut: "btn-close-go-to-file",
            opener: "diff-summary-pill"
        ),
        SheetCase(
            showcase: "settings",
            argument: "--ui-verify",
            root: "sheet-rate-pocketion",
            kind: .short,
            hasPinned: true,
            opener: "row-settings-rate",
            box: "btn-about-rate-github"
        ),
    ]

    private static let activity = SheetCase(
        showcase: "ue22-activity",
        root: "sheet_activity_center",
        kind: .list,
        wayOut: "btn-activity-close",
        row: "Run the race tests",
        rowStart: 78
    )

    private static let folderMissing = SheetCase(
        showcase: "UE22_FOLDER_MISSING",
        root: "folder-picker-page",
        kind: .form,
        wayOut: "btn-back-folder-picker",
        hasPinned: true,
        box: "btn-confirm-select-folder"
    )

    private static let location = SheetCase(
        showcase: "ue22-location",
        root: "chat-host-info-popover",
        kind: .short
    )

    private static let addContext = SheetCase(
        showcase: "ue22-context",
        root: "add-context-live-menu",
        kind: .short,
        wayOut: "btn-close-add-context",
        row: "Files",
        rowStart: 78
    )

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
        // One sheet that is off must not hide the next.
        continueAfterFailure = true
        var half: CGFloat?
        for sheet in Self.sheets {
            let (app, root) = try openSheet(sheet)
            assertBoxes(in: app, of: root, sheet, at: 16)

            if let title = sheet.row {
                let row = root.staticTexts[title].firstMatch
                XCTAssertEqual(
                    (row.frame.minX - root.frame.minX) / drawnScale(of: root, in: app),
                    sheet.rowStart,
                    accuracy: 1,
                    "\(sheet.showcase): text of a row"
                )
            }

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
            if let id = sheet.action {
                let action = app.buttons[id].firstMatch
                XCTAssertEqual(action.frame.height / scale, 44, accuracy: 1, "\(sheet.showcase): the action")
            }
            wayOut.tap()
            XCTAssertTrue(waitForNonExistence(root, timeout: 4), "\(sheet.showcase): closes")
        }
    }

    /// One number moves the boxes of every sheet: none of them has a margin of its own.
    func testSheetMarginIsOneNumber() throws {
        continueAfterFailure = true
        for sheet in Self.sheets {
            let (app, root) = try openSheet(sheet, extraArguments: ["--ui-sheet-edge", "24"])
            assertBoxes(in: app, of: root, sheet, at: 24)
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
        list.staticTexts["Walkthrough · v2.3"].firstMatch.tap()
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
        XCTAssertTrue(root.staticTexts["ledger-svc-wt"].firstMatch.waitForExistence(timeout: 10))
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
        XCTAssertTrue(said("Couldn’t load artifacts", in: app).waitForExistence(timeout: 4))
        XCTAssertTrue(said("MacBook Pro didn’t answer.", in: app).exists)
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

    // MARK: - Background tasks, Artifacts, Where it runs, Add Context

    /// Their rows are already on the phone, so grey bars would only hide them.
    func testSheetsWithRowsNeverShowGreyBars() throws {
        for sheet in [Self.activity, Self.addContext, Self.artifacts] {
            let app = XCUIApplication()
            app.launchArguments = ["--ui-showcase", sheet.showcase, "--ui-language", "en"]
            app.launch()
            let root = app.descendants(matching: .any)[sheet.root].firstMatch
            XCTAssertTrue(root.waitForExistence(timeout: 20), "\(sheet.showcase) must open its sheet")
            let bars = app.descendants(matching: .any)["sheet-skeleton"].firstMatch
            XCTAssertFalse(waitUntilCondition(timeout: 3) { bars.exists }, "\(sheet.showcase): right after opening")
            XCTAssertTrue(app.descendants(matching: .any)["sheet-section-box"].firstMatch.exists, sheet.showcase)
        }
        let loading = SheetCase(showcase: "ue07c-loading", root: Self.artifacts.root, kind: .list)
        let (app, _) = try openSheet(loading)
        XCTAssertTrue(
            app.descendants(matching: .any)["sheet-skeleton"].firstMatch.waitForExistence(timeout: 4),
            "With nothing stored there is something to wait for"
        )
    }

    /// What failed stays while it is tried again. Before the first answer about a swarm there are grey bars.
    func testOnlyASwarmWaitsWithGreyBars() throws {
        var failed = Self.activity
        failed.showcase = "UE22_ACTIVITY_FAILED"
        let (app, root) = try openSheet(failed)
        let card = app.descendants(matching: .any)["activity-failed"].firstMatch
        XCTAssertTrue(card.waitForExistence(timeout: 4))
        XCTAssertTrue(said("Couldn’t load background tasks", in: app).exists)
        let height = root.frame.height
        app.buttons["btn-sheet-retry"].firstMatch.tap()
        let bars = app.descendants(matching: .any)["sheet-skeleton"].firstMatch
        XCTAssertFalse(waitUntilCondition(timeout: 2) { bars.exists }, "Retry shows its ring on the button")
        XCTAssertTrue(card.exists, "What failed stays until the answer")
        XCTAssertEqual(root.frame.height, height, accuracy: 1, "Retry must not move the sheet")

        var swarm = Self.activity
        swarm.showcase = "UE22_SWARM_LOADING"
        let (swarmApp, _) = try openSheet(swarm)
        let swarmBars = swarmApp.descendants(matching: .any)["sheet-skeleton"].firstMatch
        XCTAssertTrue(swarmBars.waitForExistence(timeout: 4), "Nobody knows yet whether there is a swarm")
        XCTAssertFalse(swarmApp.descendants(matching: .any)["activity-empty-state"].exists)
        XCTAssertTrue(swarmApp.buttons["btn-swarm-refresh"].firstMatch.exists)
    }

    func testAFolderThatCannotBeReadLeavesThePath() throws {
        let (app, _) = try openSheet(Self.folderMissing)
        let failed = app.descendants(matching: .any)["folder-picker-error-state"].firstMatch
        XCTAssertTrue(failed.waitForExistence(timeout: 4))
        XCTAssertTrue(app.staticTexts["Couldn’t load folders. MacBook Pro answered with an error."].exists)
        app.buttons["btn-sheet-last-row-retry"].firstMatch.tap()
        XCTAssertTrue(failed.waitForExistence(timeout: 4), "It is still not there")

        let pencil = app.buttons["btn-manual-path-toggle"].firstMatch
        for button in [pencil, app.buttons["btn-new-folder"].firstMatch] {
            XCTAssertGreaterThanOrEqual(button.frame.width.rounded(), 44)
            XCTAssertGreaterThanOrEqual(button.frame.height.rounded(), 44)
        }
        pencil.tap()
        let field = app.textFields["input-folder-picker-manual-path"].firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 4))
        XCTAssertEqual(field.value as? String, "/Users/dev/gone", "The folder that failed, to put right")
        let cancel = app.buttons["Cancel typing a path"].firstMatch
        XCTAssertGreaterThanOrEqual(cancel.frame.width.rounded(), 44)
        XCTAssertGreaterThanOrEqual(cancel.frame.height.rounded(), 44)

        field.coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: 0.5)).tap()
        field.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: "/gone".count))
        // The page has taken in what was typed once it stands above the button.
        XCTAssertTrue(app.staticTexts["MacBook Pro · /Users/dev"].waitForExistence(timeout: 4))
        app.buttons["btn-folder-picker-go"].firstMatch.tap()
        XCTAssertTrue(app.buttons["folder-row-workspace"].firstMatch.waitForExistence(timeout: 4))
        XCTAssertFalse(failed.exists)
        XCTAssertFalse(field.exists, "The path stands above its folders again")
    }

    func testFinishedTasksCloseAndOpen() throws {
        let (app, root) = try openSheet(Self.activity)
        XCTAssertTrue(app.staticTexts["Needs you · 1"].exists)
        XCTAssertTrue(app.staticTexts["Running · 1"].exists)
        scrollToFull(app, root, Self.activity)
        let header = app.descendants(matching: .any)["activity-section-finished"].firstMatch
        XCTAssertTrue(header.waitForExistence(timeout: 4))
        XCTAssertTrue(header.label.contains("Finished · 5"), header.label)
        XCTAssertGreaterThanOrEqual(header.frame.height.rounded(), 44, "Easy to touch")
        let done = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Build with bundle analysis'")).firstMatch
        XCTAssertTrue(done.exists, "It starts open")
        XCTAssertTrue(done.label.contains("Failed · exit 1"), done.label)
        header.tap()
        XCTAssertTrue(waitForNonExistence(done, timeout: 4), "Closed")
        XCTAssertTrue(header.exists)
        header.tap()
        XCTAssertTrue(done.waitForExistence(timeout: 4), "Open again")
    }

    func testBackgroundTasksOfAComputerThatIsOffline() throws {
        var offline = Self.activity
        offline.showcase = "ue22-activity-offline"
        let (app, root) = try openSheet(offline)
        let running = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Run the race tests'")).firstMatch
        XCTAssertTrue(running.waitForExistence(timeout: 4), "What is stored stays")
        XCTAssertTrue(running.label.contains("Not live"), running.label)
        scrollToFull(app, root, offline)
        app.descendants(matching: .any)["sheet-list"].firstMatch.swipeUp()
        XCTAssertTrue(app.staticTexts["MacBook Pro is offline"].waitForExistence(timeout: 4))
    }

    /// 60 characters, on as many lines as they need. Copied is the branch, without the breaks that only the eye needs.
    func testLongBranchIsThereInFullAndCopiesExactly() throws {
        let branch = "feature/payments-ledger-rate-limiter-with-token-bucket-retry"
        XCTAssertEqual(branch.count, 60)
        let (short, _) = try openSheet(Self.location)
        let shortRow = short.buttons["btn-host-popover-copy-branch"].firstMatch
        XCTAssertTrue(shortRow.waitForExistence(timeout: 4))
        let oneLine = shortRow.frame.height

        var long = Self.location
        long.showcase = "ue22-location-long"
        let (app, root) = try openSheet(long)
        let row = app.buttons["btn-host-popover-copy-branch"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 4))
        XCTAssertEqual(row.label, "Branch, \(branch)")
        XCTAssertGreaterThan(row.frame.height, oneLine + 10, "On a second line, not cut off")
        XCTAssertLessThanOrEqual(row.frame.maxY, root.frame.maxY)

        let top = root.frame.minY
        row.tap()
        XCTAssertTrue(waitUntilCondition(timeout: 2) { (row.value as? String) == "Branch copied" }, "The row says it")
        XCTAssertEqual(root.frame.minY, top, accuracy: 1, "Nothing moves")
        XCTAssertTrue(root.exists, "The sheet stays open")

        // Pasted in the app: iOS would ask before the test itself may read what was copied.
        app.buttons["btn-sheet-close"].firstMatch.tap()
        XCTAssertTrue(waitForNonExistence(root, timeout: 4))
        let input = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        XCTAssertTrue(input.waitForExistence(timeout: 4))
        input.tap()
        let draft = (input.value as? String) ?? ""
        input.press(forDuration: 1)
        let paste = app.menuItems["Paste"].firstMatch
        XCTAssertTrue(paste.waitForExistence(timeout: 4))
        paste.tap()
        XCTAssertTrue(
            waitUntilCondition {
                (input.value as? String)?.replacingOccurrences(of: draft, with: "")
                    .trimmingCharacters(in: .whitespaces) == branch
            },
            "Pasted \(String(describing: input.value))"
        )
    }

    func testWhereItRunsWithoutTheComputer() throws {
        var offline = Self.location
        offline.showcase = "ue22-location-offline"
        let (app, root) = try openSheet(offline)
        let computer = app.descendants(matching: .any)["chat-host-popover-hostname"].firstMatch
        XCTAssertTrue(computer.waitForExistence(timeout: 4))
        XCTAssertEqual(computer.label, "MacBook Pro")
        XCTAssertEqual(computer.value as? String, "Offline · Last seen 2 hours ago")
        let reconnect = app.buttons["btn-host-popover-reconnect"].firstMatch
        XCTAssertTrue(reconnect.isHittable)
        XCTAssertGreaterThanOrEqual(reconnect.frame.minY.rounded(), computer.frame.maxY.rounded() - 1, "Under the computer")
        XCTAssertTrue(root.exists)

        let (online, _) = try openSheet(Self.location)
        XCTAssertFalse(online.buttons["btn-host-popover-reconnect"].exists, "Nothing to reconnect")
    }

    /// With large text the numbers go first. VoiceOver says them all the same.
    func testArtifactTabsHaveNoNumbersWithTheLargestText() throws {
        let (app, _) = try openSheet(Self.artifacts)
        XCTAssertTrue(app.buttons["artifacts-filter-docs"].firstMatch.waitForExistence(timeout: 4))
        let normal = app.buttons["artifacts-filter-docs"].firstMatch.frame.height

        let (large, _) = try openSheet(
            Self.artifacts,
            extraArguments: ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        )
        let tabs = large.descendants(matching: .any)["artifacts-filter-strip"].firstMatch
        XCTAssertTrue(tabs.waitForExistence(timeout: 4))
        let docs = large.buttons["artifacts-filter-docs"].firstMatch
        XCTAssertGreaterThan(docs.frame.height, normal, "It grows with the text")
        XCTAssertNotNil(docs.label.range(of: #"\d"#, options: .regularExpression), "VoiceOver: \(docs.label)")
        let seen = tabs.staticTexts.allElementsBoundByIndex.map(\.label)
        XCTAssertFalse(seen.contains { $0.rangeOfCharacter(from: .decimalDigits) != nil }, "\(seen)")
    }

    /// What opens inside leads back, and Close is there again.
    func testAddContextGoesDeeperInTheSameSheet() throws {
        let (app, _) = try openSheet(Self.addContext)
        let pages = [
            ("ctx-menu-files", "add-context-workspace-picker"),
            ("ctx-menu-mentions", "add-context-mentions"),
            ("ctx-menu-actions", "slash-menu-card"),
            ("ctx-menu-permission", "permissions-preset-popover"),
        ]
        for (row, page) in pages {
            let button = app.buttons[row].firstMatch
            XCTAssertTrue(button.waitForExistence(timeout: 4), row)
            button.tap()
            let opened = app.descendants(matching: .any)[page].firstMatch
            XCTAssertTrue(opened.waitForExistence(timeout: 4), page)
            XCTAssertTrue(waitUntilCondition { opened.frame.minY < app.frame.height * 0.15 }, "\(page): full")
            let back = app.buttons["btn-add-context-back"].firstMatch
            XCTAssertTrue(back.waitForExistence(timeout: 4), "\(page): Back")
            back.tap()
            XCTAssertTrue(app.buttons["btn-close-add-context"].firstMatch.waitForExistence(timeout: 4), "\(page): back")
        }
    }

    func openSheet(
        _ sheet: SheetCase,
        extraArguments: [String] = []
    ) throws -> (app: XCUIApplication, root: XCUIElement) {
        let app = XCUIApplication()
        app.launchArguments = [sheet.argument, sheet.showcase, "--ui-language", "en"]
            + ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
            + extraArguments
        app.launch()
        if let id = sheet.opener {
            let opener = app.descendants(matching: .any)[id].firstMatch
            XCTAssertTrue(opener.waitForExistence(timeout: 20), "\(sheet.showcase): \(id)")
            opener.tap()
        }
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
    private func assertBoxes(in app: XCUIApplication, of root: XCUIElement, _ sheet: SheetCase, at edge: CGFloat) {
        let name = sheet.showcase
        let box = app.descendants(matching: .any)[sheet.box].firstMatch
        XCTAssertTrue(box.waitForExistence(timeout: 4), "\(name): a box")
        let scale = drawnScale(of: root, in: app)
        XCTAssertEqual((box.frame.minX - root.frame.minX) / scale, edge, accuracy: 1, "\(name): left of the box")
        XCTAssertEqual((root.frame.maxX - box.frame.maxX) / scale, edge, accuracy: 1, "\(name): right of the box")
    }

    /// Home's three lists are one function, and only a computer with enough unread conversations can open one.
    func assertHomeListFrame(_ root: XCUIElement, in app: XCUIApplication) {
        waitUntilStill(root)
        let list = SheetCase(showcase: "home-unread-sheet", root: "home-unread-sheet", kind: .list)
        assertBoxes(in: app, of: root, list, at: 16)
        XCTAssertGreaterThanOrEqual(root.frame.minY / app.frame.height, 0.465, "Home's list opens at half or less")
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
        } else if let id = sheet.lowest {
            lowest = app.descendants(matching: .any)[id].firstMatch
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
