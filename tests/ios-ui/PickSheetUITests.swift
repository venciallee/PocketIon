import UIKit
import XCTest

/// Search, Branch, Project and Model over Home. `PocketIonSheetUITests.swift` holds them to the margins and heights of
/// every sheet; here is what only they do.
extension AntigravityInteractiveUITests {
    private static let branchCount = 214

    /// One after the other over the same Home: the sheet stops at one place, boxes and text start on the same lines.
    func testPickSheetsStopAndStartOnTheSameLines() throws {
        let app = launchPickHome()
        let opened = [
            ("btn-global-search", Self.globalSearch),
            ("home-branch-selector", Self.branches),
            ("home-project-selector", Self.projects),
        ]
        var first: (top: CGFloat, box: CGFloat, text: CGFloat)?
        for (button, sheet) in opened {
            let opener = app.buttons[button].firstMatch
            XCTAssertTrue(opener.waitForExistence(timeout: 10), button)
            opener.tap()
            let root = app.descendants(matching: .any)[sheet.root].firstMatch
            XCTAssertTrue(root.waitForExistence(timeout: 6), "\(button) must open its sheet")
            waitUntilStill(root)

            let box = root.descendants(matching: .any)["sheet-section-box"].firstMatch.frame
            let text = root.staticTexts[try XCTUnwrap(sheet.row)].firstMatch.frame
            let lines = (top: root.frame.minY, box: box.minX, text: text.minX)
            let expected = first ?? lines
            first = expected
            XCTAssertEqual(lines.top, expected.top, accuracy: 1, "\(sheet.root): where the sheet stops")
            XCTAssertEqual(lines.box, expected.box, accuracy: 0.5, "\(sheet.root): where the boxes start")
            XCTAssertEqual(lines.text, expected.text, accuracy: 0.5, "\(sheet.root): where the text starts")

            swipeDown(root, in: app)
            XCTAssertTrue(waitForNonExistence(root, timeout: 4), "\(sheet.root): a swipe closes it")
        }
        XCTAssertTrue(app.buttons["home-project-selector"].firstMatch.label.contains("ledger-svc"), "And changes nothing")
    }

    func testOnlyBranchShowsGreyRowsAndOnlyWithNothingStored() throws {
        for (sheet, grey) in [
            (Self.globalSearch, "sheet-skeleton"), (Self.projects, "sheet-skeleton"),
            (Self.branches, "branch-picker-skeleton"),
        ] {
            let app = launchShowcase(sheet.showcase)
            XCTAssertTrue(app.descendants(matching: .any)[sheet.root].firstMatch.waitForExistence(timeout: 20))
            // Grey rows stay for half a second at least, so a look right after opening would find them.
            XCTAssertFalse(app.descendants(matching: .any)[grey].exists, "\(sheet.showcase): its rows are on the phone")
            XCTAssertTrue(app.descendants(matching: .any)["sheet-section-box"].firstMatch.exists, sheet.showcase)
        }

        let (app, root) = try openSheet(branchSheet("ue21-branch-loading"))
        let grey = app.descendants(matching: .any)["branch-picker-skeleton"].firstMatch
        XCTAssertTrue(grey.waitForExistence(timeout: 4), "Nothing is stored and the computer hasn't answered")
        XCTAssertEqual(grey.label, "Loading branches")
        XCTAssertEqual(branchField(in: app).placeholderValue, "Search branches", "Nobody has counted them yet")
        XCTAssertTrue(worktreeSwitch(in: app).isHittable, "New worktree doesn't need the list")
        XCTAssertTrue(root.exists)
    }

    func testBranchNameOfSixtyLettersIsWholeInTwoLines() throws {
        let name = "feat/transfers-idempotency-key-for-partial-refunds-in-ledger"
        XCTAssertEqual(name.count, 60)
        let (app, root) = try openSheet(Self.branches)
        scrollToFull(app, root, Self.branches)
        let oneLine = root.staticTexts["fix/redis-timeout-retry"].firstMatch.frame.height
        let drawn = root.staticTexts[name].firstMatch
        XCTAssertTrue(drawn.waitForExistence(timeout: 4), "It is read as it is, without the places where it may break")

        // What two lines of this width hold. A name that is cut off would need a third one.
        let breakable = name.replacingOccurrences(of: "([-/])", with: "$1\u{200B}", options: .regularExpression)
        // The size the app draws, not the one of the test's own process.
        let font = UIFont.systemFont(ofSize: (oneLine / UIFont.systemFont(ofSize: 100).lineHeight * 100).rounded())
        let needed = breakable.boundingRect(
            with: CGSize(width: drawn.frame.width + 1, height: .greatestFiniteMagnitude),
            options: [.usesLineFragmentOrigin, .usesFontLeading],
            attributes: [.font: font],
            context: nil
        )
        XCTAssertEqual(drawn.frame.height, 2 * oneLine, accuracy: 6, "Two lines")
        XCTAssertLessThanOrEqual(needed.height, 2 * font.lineHeight + 6, "The whole name must fit: \(drawn.frame)")
    }

    /// The rows come in pages of 50. Fast swipes must not skip a page or load one twice.
    func testEveryBranchIsThereOnceAlsoAfterFastSwipes() throws {
        let (app, root) = try openSheet(Self.branches)
        XCTAssertEqual(branchField(in: app).placeholderValue, "Search 214 branches")
        scrollToFull(app, root, Self.branches)
        let list = app.descendants(matching: .any)["branch-picker-list"].firstMatch
        let end = app.staticTexts["All 214 branches"].firstMatch
        // It exists as soon as the last page is there, which is before the last row is on the screen.
        for _ in 0..<40 where !(end.exists && end.isHittable) { list.swipeUp(velocity: .fast) }
        XCTAssertTrue(end.isHittable, "The list must reach its end")

        var seen = Set<String>()
        for _ in 0..<40 where !seen.contains("main") {
            let names = try branchNames(in: list)
            XCTAssertEqual(Set(names).count, names.count, "A branch stands there twice: \(names)")
            let numbers = names.compactMap { name in
                name.hasPrefix("chore/cleanup-") ? Int(name.dropFirst("chore/cleanup-".count)) : nil
            }
            if let from = numbers.first, let to = numbers.last {
                XCTAssertEqual(numbers, Array(min(from, to)...max(from, to)), "A branch is missing")
            }
            seen.formUnion(names)
            // Without a throw at the end, so that every row is seen.
            let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.28))
            start.press(
                forDuration: 0.05,
                thenDragTo: start.withOffset(CGVector(dx: 0, dy: 420)),
                withVelocity: .default,
                thenHoldForDuration: 0.1
            )
        }
        XCTAssertEqual(seen.count, Self.branchCount)
    }

    func testNewWorktreeMakesABranchOfAnotherWorktreeAvailable() throws {
        let (app, root) = try openSheet(Self.branches)
        let taken = app.buttons["home-branch-option-feat/rate-limiter-per-tenant"].firstMatch
        XCTAssertTrue(taken.waitForExistence(timeout: 4))
        XCTAssertTrue(taken.label.contains("In another worktree · ~/code/ledger-svc-wt"), "It says why: \(taken.label)")
        XCTAssertFalse(taken.isEnabled)
        turn(worktreeSwitch(in: app))
        XCTAssertTrue(waitUntilCondition { taken.isEnabled }, "A new worktree may start on any branch")
        taken.tap()
        XCTAssertTrue(waitForNonExistence(root, timeout: 4), "One tap chooses and closes")
        XCTAssertTrue(chipSays("feat/rate-limiter-per-tenant · new worktree", in: app))
    }

    func testBranchesThatDidNotLoadSayWhyAndNewWorktreeStartsOnMain() throws {
        let (app, root) = try openSheet(branchSheet("ue21-branch-error"))
        XCTAssertTrue(app.staticTexts["Couldn’t load branches"].waitForExistence(timeout: 4))
        XCTAssertTrue(app.staticTexts["MacBook Pro didn’t answer. You can start on main."].exists)
        XCTAssertTrue(app.buttons["branch-picker-retry-button"].firstMatch.isHittable)
        turn(worktreeSwitch(in: app))
        XCTAssertTrue(root.exists, "The switch leaves the sheet open")
        swipeDown(root, in: app)
        XCTAssertTrue(waitForNonExistence(root, timeout: 4))
        XCTAssertTrue(chipSays("main · new worktree", in: app))
    }

    /// The switch counted at once while there was no row to tap. It goes on doing so when the rows are there.
    func testNewWorktreeCanBeTurnedOffAgainAfterRetry() throws {
        let (app, root) = try openSheet(branchSheet("ue21-branch-error"))
        turn(worktreeSwitch(in: app))
        app.buttons["branch-picker-retry-button"].firstMatch.tap()
        XCTAssertTrue(app.buttons["home-branch-option-main"].firstMatch.waitForExistence(timeout: 4))
        turn(worktreeSwitch(in: app))
        swipeDown(root, in: app)
        XCTAssertTrue(waitForNonExistence(root, timeout: 4))
        XCTAssertTrue(chipSays("main", in: app))
        let chip = app.descendants(matching: .any)["home-branch-selector"].firstMatch
        XCTAssertFalse(chip.label.contains("new worktree"), chip.label)
    }

    func testBranchSearchNarrowsWhatIsStoredWhileTheComputerIsOffline() throws {
        let (app, _) = try openSheet(branchSheet("ue21-branch-offline"))
        let field = branchField(in: app)
        field.tap()
        field.typeText("API-error")
        XCTAssertTrue(app.buttons["home-branch-option-docs/api-error-codes"].waitForExistence(timeout: 4))
        XCTAssertTrue(waitForNonExistence(app.buttons["home-branch-option-main"].firstMatch, timeout: 4))
        XCTAssertTrue(app.staticTexts["MacBook Pro is offline"].waitForExistence(timeout: 4), "Said in the last row")
        XCTAssertEqual(field.placeholderValue, "Search 214 branches")

        field.typeText("zz")
        XCTAssertTrue(
            app.staticTexts["Couldn’t load branches"].waitForExistence(timeout: 4), "The computer may know one that fits"
        )
        XCTAssertTrue(app.staticTexts["MacBook Pro is offline. You can start on main."].exists)
        XCTAssertTrue(app.buttons["branch-picker-retry-button"].firstMatch.exists)
        app.buttons["branch-picker-search-clear"].firstMatch.tap()
        XCTAssertTrue(app.buttons["home-branch-option-main"].waitForExistence(timeout: 4), "Without a query the list is back")
        XCTAssertTrue(worktreeSwitch(in: app).exists)
    }

    /// The last row of a long list is far away from the finger that pulled.
    func testAPullOnBranchThatBringsNothingSaysWhyAtTheTop() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.setBranches(["main", "feat/a", "fix/b"])
        let app = launchLiveApp(serverPort: server.port)
        let project = app.descendants(matching: .any)["home-project-selector"].firstMatch
        XCTAssertTrue(project.waitForExistence(timeout: 15))
        selectHomeProject("sample_app_ai", selector: project, in: app)
        app.descendants(matching: .any)["home-branch-selector"].firstMatch.tap()
        let row = app.buttons["home-branch-option-feat/a"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 15), server.requestLogSnapshot(last: 12))
        XCTAssertTrue(waitUntilResting(row, for: 0.6, timeout: 6))

        server.setBranches(["main"], areFailing: true)
        pullDown(from: row.frame.midY / app.frame.height, by: 0.3)
        let failed = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Couldn’t refresh · '")).firstMatch
        XCTAssertTrue(failed.waitForExistence(timeout: 20), server.requestLogSnapshot(last: 12))
        XCTAssertTrue(row.exists, "What was there stays")
        XCTAssertLessThan(failed.frame.maxY, row.frame.minY)
        XCTAssertFalse(app.buttons["branch-picker-retry-button"].exists, "Said once")
        attachScreenshot(named: "Branches_Refresh_Failed")

        server.setBranches(["main", "feat/a", "feat/new"])
        app.buttons["branch-picker-refresh-retry"].firstMatch.tap()
        XCTAssertTrue(app.buttons["home-branch-option-feat/new"].waitForExistence(timeout: 20))
        XCTAssertTrue(waitForNonExistence(failed, timeout: 4), "The next good answer takes the words away")
    }

    func testSearchThatFindsNothingSaysWhereItLooksAndOffersToClear() throws {
        let nothing = SheetCase(showcase: "ue21-search-empty", root: Self.globalSearch.root, kind: .list, row: "")
        let (app, _) = try openSheet(nothing)
        XCTAssertTrue(app.staticTexts["No matches for “payroll”"].waitForExistence(timeout: 4))
        XCTAssertTrue(app.staticTexts["Search looks at titles and project names."].exists)
        let clear = app.buttons["btn-clear-search"].firstMatch
        XCTAssertEqual(clear.label, "Clear search")
        XCTAssertGreaterThanOrEqual(clear.frame.height.rounded(), 44)
        clear.tap()
        XCTAssertTrue(app.staticTexts["Recent"].waitForExistence(timeout: 4), "The newest ones are back")
        XCTAssertTrue(app.staticTexts["Upgrade to Go 1.25"].firstMatch.exists)

        let none = SheetCase(showcase: "ue21-search-nothing", root: Self.globalSearch.root, kind: .list, row: "")
        let (emptyApp, _) = try openSheet(none)
        XCTAssertTrue(emptyApp.staticTexts["No conversations yet"].waitForExistence(timeout: 4))
        XCTAssertFalse(emptyApp.buttons["btn-clear-search"].exists, "Nothing to clear")
        XCTAssertFalse(emptyApp.keyboards.firstMatch.exists, "The keyboard waits for a tap on the field")
    }

    func testProjectIsChosenWithOneTap() throws {
        let (app, root) = try openSheet(Self.projects)
        XCTAssertEqual(app.textFields["project-search-field"].firstMatch.placeholderValue, "Search 9 projects")
        XCTAssertTrue(app.staticTexts["Local"].exists)
        XCTAssertTrue(app.buttons["home-project-option-ledger-svc"].firstMatch.isSelected)
        let twin = app.buttons["home-project-option-archive-payments-gateway"].firstMatch
        XCTAssertTrue(twin.label.contains("~/archive/payments-gateway"), "Two of one name say their folder: \(twin.label)")
        let other = app.buttons["home-project-option-web-console"].firstMatch
        XCTAssertFalse(other.label.contains("~/"), "One of a kind doesn't: \(other.label)")
        other.tap()
        XCTAssertTrue(waitForNonExistence(root, timeout: 4), "One tap chooses and closes")
        let chip = app.buttons["home-project-selector"].firstMatch
        XCTAssertTrue(waitUntilCondition { chip.label.contains("web-console") }, chip.label)

        chip.tap()
        XCTAssertTrue(app.buttons["home-project-option-no-project"].firstMatch.waitForExistence(timeout: 6))
        waitUntilStill(root)
        app.buttons["home-project-option-no-project"].firstMatch.tap()
        XCTAssertTrue(waitUntilCondition { chip.label.contains("No project") }, chip.label)
    }

    /// No sheet opens a sheet: New project and its folder are pages of the Project sheet.
    func testNewProjectAndItsFolderOpenInsideTheProjectSheet() throws {
        let (app, root) = try openSheet(Self.projects, extraArguments: ["--ui-sheet-count"])
        assertOneSheet(in: app, "The list")
        app.buttons["btn-new-project"].firstMatch.tap()
        let submit = app.buttons["btn-submit-create-project"].firstMatch
        XCTAssertTrue(submit.waitForExistence(timeout: 4), "New project opens in the same sheet")
        assertOneSheet(in: app, "New project")
        XCTAssertEqual(app.navigationBars.buttons.count, 0, "One Back, the sheet's own")

        let browse = app.buttons["btn-browse-folder"].firstMatch
        XCTAssertTrue(browse.waitForExistence(timeout: 4))
        browse.tap()
        let use = app.buttons["btn-confirm-select-folder"].firstMatch
        XCTAssertTrue(use.waitForExistence(timeout: 4), "So does its folder")
        assertOneSheet(in: app, "Folder")
        app.buttons["btn-back-folder-picker"].firstMatch.tap()
        XCTAssertTrue(submit.waitForExistence(timeout: 4), "Back leads one page back")

        browse.tap()
        XCTAssertTrue(waitUntilCondition(timeout: 6) { use.exists && use.isEnabled })
        use.tap()
        let path = app.textFields["input-local-folder-path"].firstMatch
        XCTAssertTrue(path.waitForExistence(timeout: 4), "A folder that was picked leads back to the form")
        XCTAssertTrue(waitUntilCondition { (path.value as? String)?.contains("/Users/dev") == true }, "\(path.value ?? "")")
        swipeDown(root, in: app)
        XCTAssertFalse(waitForNonExistence(root, timeout: 2), "A swipe must not drop what the form holds")

        app.buttons["btn-sheet-back"].firstMatch.tap()
        XCTAssertTrue(app.buttons["home-project-option-ledger-svc"].firstMatch.waitForExistence(timeout: 4))
        assertOneSheet(in: app, "The list again")
    }

    /// A tap on a model applies at once and leaves the sheet open for its level. Why a model is locked, and the usage,
    /// are pages of the same sheet.
    func testModelIsChosenWithOneTapAndGoesOnInsideItsSheet() throws {
        let (app, root) = try openSheet(Self.models, extraArguments: ["--ui-sheet-count"])
        scrollToFull(app, root, Self.models)
        let other = app.buttons["model-row-quill-4-flash"].firstMatch
        scrollUntilHittable(other, in: app)
        XCTAssertFalse(other.isSelected)
        other.tap()
        XCTAssertTrue(waitUntilCondition { other.isSelected }, "One tap chooses")
        XCTAssertTrue(app.buttons["effort-chip-low"].firstMatch.waitForExistence(timeout: 4), "And its level can follow")
        // 32 to look at, 44 to touch.
        app.buttons["effort-chip-low"].firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            .withOffset(CGVector(dx: 0, dy: -20)).tap()
        XCTAssertTrue(waitUntilCondition { (other.value as? String) == "Thinking, Low" }, "\(other.value ?? "")")

        let why = app.buttons["btn-disabled-model-info-marble-5-max"].firstMatch
        scrollUntilHittable(why, in: app)
        XCTAssertEqual(why.label, "Marble 5 Max", "The row is one button: its name, and why it is grey")
        XCTAssertEqual(why.value as? String, "Unavailable")
        why.tap()
        let locked = app.descendants(matching: .any)["third-party-subscription-sheet"].firstMatch
        XCTAssertTrue(locked.waitForExistence(timeout: 4), "A locked model says why in the same sheet")
        XCTAssertTrue(app.staticTexts["Marble 5 Max"].firstMatch.exists)
        XCTAssertTrue(app.buttons["btn-sheet-google-app"].firstMatch.exists)
        XCTAssertTrue(app.buttons["btn-sheet-refresh-models"].firstMatch.exists)
        assertOneSheet(in: app, "Locked model")
        XCTAssertEqual(app.navigationBars.buttons.count, 0, "One Back, the sheet's own")
        app.buttons["btn-sheet-back"].firstMatch.tap()
        XCTAssertTrue(waitForNonExistence(locked, timeout: 4), "Back leads one page back")

        let usage = app.buttons["btn-view-usage"].firstMatch
        scrollUntilHittable(usage, in: app)
        usage.tap()
        XCTAssertTrue(app.buttons["btn-usage-back"].firstMatch.waitForExistence(timeout: 4))
        assertOneSheet(in: app, "Usage")
        XCTAssertEqual(app.navigationBars.buttons.count, 0, "One Back, the sheet's own")
        let edge = app.coordinate(withNormalizedOffset: CGVector(dx: 0.005, dy: 0.5))
        edge.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.85, dy: 0.5)))
        XCTAssertTrue(
            waitForNonExistence(app.buttons["btn-usage-back"].firstMatch, timeout: 4),
            "A swipe from the edge is Back"
        )

        let close = app.buttons["btn-close-model"].firstMatch
        XCTAssertTrue(close.waitForExistence(timeout: 4))
        close.tap()
        XCTAssertTrue(waitForNonExistence(root, timeout: 4))
    }

    /// The models that were there stay, and a line says why they aren't newer: in the list, and where the usage has its own
    /// Refresh.
    func testARefreshOfTheModelsThatFailsSaysWhy() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let app = launchLiveApp(serverPort: server.port)
        let input = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        XCTAssertTrue(input.waitForExistence(timeout: 12))
        focusComposerInput(input, in: app)
        let chip = app.buttons[PocketIonAccessibilityID.Composer.model].firstMatch
        XCTAssertTrue(chip.waitForExistence(timeout: 6))
        chip.tap()
        let refresh = app.buttons["btn-refresh-models"].firstMatch
        XCTAssertTrue(refresh.waitForExistence(timeout: 6))
        let own = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Showing the default list'")).firstMatch
        let failed = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Couldn’t refresh models · '")).firstMatch
        XCTAssertTrue(own.waitForExistence(timeout: 15), "This computer has no list of its own")

        server.setModelListFailing(true)
        refresh.tap()
        XCTAssertTrue(failed.waitForExistence(timeout: 20), server.requestLogSnapshot(last: 12))
        XCTAssertTrue(failed.label.hasSuffix("answered with an error."), failed.label)
        XCTAssertTrue(app.buttons["btn-close-model"].firstMatch.exists, "The sheet stays")
        attachScreenshot(named: "Models_Refresh_Failed")

        let usage = app.buttons["btn-view-usage"].firstMatch
        scrollUntilHittable(usage, in: app)
        usage.tap()
        XCTAssertTrue(app.buttons["btn-usage-back"].firstMatch.waitForExistence(timeout: 4))
        XCTAssertTrue(failed.waitForExistence(timeout: 4), "Usage has the same line")
        server.setModelListFailing(false)
        let again = app.buttons["btn-usage-refresh"].firstMatch
        scrollUntilHittable(again, in: app)
        again.tap()
        XCTAssertTrue(waitForNonExistence(failed, timeout: 20), "The next good answer takes the words away")
    }

    // MARK: Parts

    private func launchShowcase(_ name: String) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-showcase", name, "--ui-language", "en"]
            + ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        return app
    }

    private func launchPickHome() -> XCUIApplication {
        launchShowcase("ue21-home")
    }

    private func branchSheet(_ showcase: String) -> SheetCase {
        SheetCase(showcase: showcase, root: Self.branches.root, kind: .list, list: Self.branches.list, row: "")
    }

    private func branchField(in app: XCUIApplication) -> XCUIElement {
        app.textFields["branch-picker-search-field"].firstMatch
    }

    private func worktreeSwitch(in app: XCUIApplication) -> XCUIElement {
        app.switches["home-branch-new-worktree-toggle"].firstMatch
    }

    /// The element is the whole row, and only the switch at its end takes the tap.
    private func turn(_ toggle: XCUIElement) {
        XCTAssertTrue(toggle.waitForExistence(timeout: 4))
        waitUntilStill(toggle)
        let before = toggle.value as? String
        toggle.coordinate(withNormalizedOffset: CGVector(dx: 0.92, dy: 0.5)).tap()
        XCTAssertTrue(waitUntilCondition { (toggle.value as? String) != before }, "The switch must turn")
    }

    private func chipSays(_ words: String, in app: XCUIApplication) -> Bool {
        let chip = app.descendants(matching: .any)["home-branch-selector"].firstMatch
        return waitUntilCondition { chip.exists && chip.label.contains(words) }
    }

    private func branchNames(in list: XCUIElement) throws -> [String] {
        let prefix = "home-branch-option-"
        func rows(_ element: XCUIElementSnapshot) -> [XCUIElementSnapshot] {
            element.elementType == .button && element.identifier.hasPrefix(prefix) ? [element] : element.children.flatMap(rows)
        }
        return rows(try list.snapshot())
            .sorted { $0.frame.minY < $1.frame.minY }
            .map { String($0.identifier.dropFirst(prefix.count)) }
    }

    private func assertOneSheet(in app: XCUIApplication, _ page: String, line: UInt = #line) {
        let count = app.descendants(matching: .any)["sheet-presentation-count"].firstMatch
        XCTAssertTrue(count.waitForExistence(timeout: 4), "\(page): the counter", line: line)
        // It counts ten times a second. A second sheet would be up by then.
        RunLoop.current.run(until: Date().addingTimeInterval(0.5))
        XCTAssertEqual(count.label, "1", "\(page): one sheet and no other on top", line: line)
    }
}
