import XCTest
@testable import AntigravityData

/// The same cases as `BranchSheetTest.kt`.
final class BranchSheetTests: XCTestCase {
    private typealias NamePart = BranchSheet.NamePart

    private let noAnswer = SheetListFailure(kind: .noAnswer)
    private let signIn = SheetListFailure(kind: .signIn)
    private let many = snapshot(["main"] + (1...213).map { "feat/part-\($0)" })

    private static func snapshot(_ names: [String]) -> RepoBranchesSnapshot {
        RepoBranchesSnapshot(
            repoUri: "file:///Users/alex/code/ledger-svc",
            branches: names.map { RepoBranchInfo(name: $0, isCurrentBranch: $0 == "main") }
        )
    }

    private static func project(worktrees: [String] = ["main"]) -> ProjectWorkspace {
        ProjectWorkspace(
            id: "ledger-svc",
            name: "ledger-svc",
            pathDisplay: "~/code/ledger-svc",
            workspaceUri: "file:///Users/alex/code/ledger-svc",
            worktrees: worktrees
        )
    }

    private func sheet(
        _ snapshot: RepoBranchesSnapshot? = nil,
        project: ProjectWorkspace = project(),
        needsNoComputer: Bool = false,
        query: String = "",
        shown: Int = 50,
        firstLoadEnded: Bool = true,
        isRetrying: Bool = false,
        isAskingForQuery: Bool = false,
        isOffline: Bool = false,
        failure: SheetListFailure? = nil,
        language: AppLanguage = .english
    ) -> BranchSheet {
        .of(
            project: project,
            snapshot: snapshot,
            needsNoComputer: needsNoComputer,
            query: query,
            shown: shown,
            firstLoadEnded: firstLoadEnded,
            isRetrying: isRetrying,
            isAskingForQuery: isAskingForQuery,
            isOffline: isOffline,
            failure: failure,
            computer: "MacBook Pro",
            language: language
        )
    }

    func testNothingStoredWaitsAtOnceThenSaysWhy() {
        let loading = SheetListState(body: .loading)
        XCTAssertEqual(sheet(firstLoadEnded: false).list, loading)
        XCTAssertEqual(sheet(firstLoadEnded: false, failure: noAnswer).list, loading, "An old failure doesn't hide a new try")
        XCTAssertEqual(sheet(isRetrying: true, isOffline: true, failure: noAnswer).list, loading)
        XCTAssertNil(sheet(firstLoadEnded: false).total)

        func failed(_ message: String) -> SheetListState {
            SheetListState(body: .failed(title: "Couldn’t load branches", message: message))
        }
        XCTAssertEqual(sheet(failure: noAnswer).list, failed("MacBook Pro didn’t answer. You can start on main."))
        XCTAssertEqual(
            sheet(firstLoadEnded: false, isOffline: true).list,
            failed("MacBook Pro is offline. You can start on main.")
        )
        XCTAssertEqual(
            sheet(failure: signIn).list,
            failed("Sign in again on MacBook Pro, then retry. You can start on main.")
        )
        XCTAssertEqual(
            sheet(failure: noAnswer, language: .zhHans).list,
            SheetListState(body: .failed(title: "无法加载分支", message: "MacBook Pro 没有回应。可以先从 main 开始。"))
        )
        XCTAssertEqual(
            sheet(isOffline: true, language: .zhHans).list,
            SheetListState(body: .failed(title: "无法加载分支", message: "MacBook Pro 已离线。可以先从 main 开始。"))
        )
        XCTAssertTrue(sheet(failure: noAnswer).rows.isEmpty)
    }

    func testOneBranchIsOneRow() {
        for one in [sheet(Self.snapshot(["main"])), sheet(), sheet(needsNoComputer: true, firstLoadEnded: false)] {
            XCTAssertEqual(one.rows.map(\.name), ["main"])
            XCTAssertEqual(one.rows.first?.isCurrentBranch, true)
            XCTAssertEqual(one.list, SheetListState(body: .content))
            XCTAssertEqual(one.total, 1)
        }
        XCTAssertEqual(
            sheet(needsNoComputer: true, isOffline: true, failure: noAnswer).list,
            SheetListState(body: .content),
            "Cloud has no computer to wait for"
        )
    }

    func testWhatIsStoredShowsAtOnce() {
        let open = sheet(many, firstLoadEnded: false)
        XCTAssertEqual(open.total, 214)
        XCTAssertEqual(open.rows.first?.name, "main")
        XCTAssertEqual(open.list, SheetListState(body: .content, lastRow: .loading), "More of them come")

        let remembered = sheet(
            project: Self.project(worktrees: ["main", "feat/a", "Repo default", ""]),
            firstLoadEnded: false
        )
        XCTAssertEqual(remembered.rows.map(\.name), ["main", "feat/a"])
        XCTAssertEqual(remembered.list.lastRow, .note("All 2 branches"))
    }

    func testTheLastRow() {
        func last(
            query: String = "",
            shown: Int = 214,
            isRetrying: Bool = false,
            isAsking: Bool = false,
            isOffline: Bool = false,
            failure: SheetListFailure? = nil,
            language: AppLanguage = .english
        ) -> SheetListState.LastRow? {
            sheet(
                many,
                query: query,
                shown: shown,
                isRetrying: isRetrying,
                isAskingForQuery: isAsking,
                isOffline: isOffline,
                failure: failure,
                language: language
            ).list.lastRow
        }

        XCTAssertEqual(last(), .note("All 214 branches"))
        XCTAssertEqual(last(language: .zhHans), .note("共 214 个分支"))
        XCTAssertEqual(last(shown: 200), .loading)
        XCTAssertEqual(
            last(shown: 200, failure: noAnswer), .failed("Couldn’t load more"), "Said at once, not after the last page"
        )
        XCTAssertEqual(last(shown: 50, isOffline: true), .note("MacBook Pro is offline"))
        XCTAssertEqual(last(shown: 200, isRetrying: true, failure: noAnswer), .loading)
        XCTAssertEqual(last(failure: noAnswer), .failed("Couldn’t load more"))
        XCTAssertEqual(last(failure: noAnswer, language: .zhHans), .failed("无法加载更多"))
        XCTAssertEqual(last(failure: signIn), .failed("Sign in again on MacBook Pro, then retry."))
        XCTAssertEqual(last(isRetrying: true, failure: noAnswer), .loading)
        XCTAssertEqual(last(isOffline: true, failure: noAnswer), .note("MacBook Pro is offline"))
        XCTAssertNil(last(query: "part-1"))
        XCTAssertEqual(last(query: "part-1", isAsking: true), .loading)
        XCTAssertEqual(last(query: "part-1", isOffline: true), .note("MacBook Pro is offline"))
    }

    func testAQueryNarrowsWhatIsThereThenWaitsForTheComputer() {
        let some = RepoBranchesSnapshot(repoUri: "file:///r", branches: [
            RepoBranchInfo(name: "main", isCurrentBranch: true),
            RepoBranchInfo(name: "fix/clock", worktreePath: "/Users/alex/code/ledger-svc-wt"),
            RepoBranchInfo(name: "feat/Clock-face"),
        ])
        XCTAssertEqual(sheet(some, query: " clock ").rows.map(\.name), ["fix/clock", "feat/Clock-face"])
        XCTAssertEqual(sheet(some, query: "~/code/ledger-svc-wt").rows.map(\.name), ["fix/clock"])
        XCTAssertEqual(sheet(some, query: "clock").total, 3, "The field keeps counting all")
        XCTAssertEqual(
            sheet(some, query: "payroll", isAskingForQuery: true).list,
            SheetListState(body: .content, lastRow: .loading)
        )
        XCTAssertEqual(sheet(some, query: "payroll").list, SheetListState(body: .empty))
    }

    func testNothingFitsIsOnlySaidWhenTheComputerWasAsked() {
        func list(
            isRetrying: Bool = false,
            isAsking: Bool = false,
            isOffline: Bool = false,
            failure: SheetListFailure? = nil,
            language: AppLanguage = .english
        ) -> BranchSheet {
            sheet(
                many,
                query: "payroll",
                isRetrying: isRetrying,
                isAskingForQuery: isAsking,
                isOffline: isOffline,
                failure: failure,
                language: language
            )
        }
        func failed(_ message: String) -> SheetListState {
            SheetListState(body: .failed(title: "Couldn’t load branches", message: message))
        }
        XCTAssertEqual(list().list, SheetListState(body: .empty))
        XCTAssertEqual(list(failure: noAnswer).list, failed("MacBook Pro didn’t answer. You can start on main."))
        XCTAssertEqual(list(isOffline: true).list, failed("MacBook Pro is offline. You can start on main."))
        XCTAssertEqual(
            list(failure: signIn).list,
            failed("Sign in again on MacBook Pro, then retry. You can start on main.")
        )
        XCTAssertEqual(
            list(failure: noAnswer, language: .zhHans).list,
            SheetListState(body: .failed(title: "无法加载分支", message: "MacBook Pro 没有回应。可以先从 main 开始。"))
        )
        XCTAssertEqual(list(failure: noAnswer).total, 214, "The field keeps counting all")

        let waits = SheetListState(body: .content, lastRow: .loading)
        XCTAssertEqual(list(isRetrying: true, failure: noAnswer).list, waits, "Retry shows the ring")
        XCTAssertEqual(list(isAsking: true, failure: noAnswer).list, waits, "An old failure doesn't hide a new question")
        XCTAssertEqual(
            sheet(needsNoComputer: true, query: "payroll", failure: noAnswer).list,
            SheetListState(body: .empty),
            "Cloud asks nobody"
        )
    }

    func testAQueryAsksTheComputerOnlyWhenTheListIsOld() {
        let now = Date(timeIntervalSince1970: 1_797_422_400)
        func asks(_ age: TimeInterval?, fits: Bool, hasFailed: Bool = false) -> Bool {
            BranchSheet.asksForQuery(
                fitsSomething: fits,
                fetchedAt: age.map { now.addingTimeInterval(-$0) },
                hasFailed: hasFailed,
                now: now
            )
        }
        XCTAssertFalse(asks(29, fits: true))
        XCTAssertTrue(asks(30, fits: true))
        XCTAssertFalse(asks(4, fits: false), "Each letter after “no matches” would load the whole list again")
        XCTAssertTrue(asks(5, fits: false), "The branch may be new")
        XCTAssertTrue(asks(nil, fits: true))
        XCTAssertTrue(
            BranchSheet.asksForQuery(fitsSomething: true, fetchedAt: Date(timeIntervalSince1970: 0), hasFailed: false, now: now),
            "Remembered, never loaded"
        )
        XCTAssertFalse(asks(3600, fits: false, hasFailed: true), "Retry stands there")
    }

    func testEveryPageIsAskedForOnce() {
        func pages(_ lastVisible: (Int) -> Int) -> [Int] {
            var asked = [50]
            while let shown = asked.last, shown < 214 {
                let at = lastVisible(shown)
                let next = BranchSheet.nextShown(shown: shown, total: 214, lastVisible: at)
                if next == shown { break }
                XCTAssertEqual(
                    BranchSheet.nextShown(shown: next, total: 214, lastVisible: at), next,
                    "The same place doesn't ask twice"
                )
                asked.append(next)
            }
            return asked
        }
        XCTAssertEqual(pages { $0 - 10 }, [50, 100, 150, 200, 214])
        XCTAssertEqual(pages { $0 - 1 }, [50, 100, 150, 200, 214], "A fast scroll runs into the end of what is there")
        XCTAssertEqual(pages { $0 - 11 }, [50])
        XCTAssertEqual(BranchSheet.nextShown(shown: 214, total: 214, lastVisible: 213), 214)
        XCTAssertEqual(BranchSheet.nextShown(shown: 50, total: 9, lastVisible: 8), 50)
    }

    func testNamesAreDrawnInParts() {
        XCTAssertEqual(
            BranchSheet.nameParts("feat/rate-limiter/v2", query: ""),
            [NamePart("feat/", .quiet), NamePart("rate-limiter/v2", .ink)]
        )
        XCTAssertEqual(BranchSheet.nameParts("main", query: " "), [NamePart("main", .ink)])
        XCTAssertEqual(
            BranchSheet.nameParts("fix/Rate-to-rate", query: "rate"),
            [NamePart("fix/", .quiet), NamePart("Rate", .match), NamePart("-to-", .quiet), NamePart("rate", .match)]
        )
        XCTAssertEqual(
            BranchSheet.nameParts("feat/a", query: "ledger-svc-wt"),
            [NamePart("feat/", .quiet), NamePart("a", .ink)],
            "Found by its folder"
        )
        XCTAssertEqual(BranchSheet.breakable("feat/a-b_c.d"), "feat/\u{200B}a-\u{200B}b_\u{200B}c.\u{200B}d")
        XCTAssertEqual(BranchSheet.breakable("main/"), "main/")
    }

    func testTimesFollowTheStandard() throws {
        // Dec 16, 2026, 12:00 UTC
        let now = Date(timeIntervalSince1970: 1_797_422_400)
        let utc = try XCTUnwrap(TimeZone(secondsFromGMT: 0))
        func time(
            _ label: String?,
            asked: Date? = nil,
            style: PocketIonTime.Style = .row,
            language: AppLanguage = .english
        ) -> String? {
            BranchSheet.time(
                RepoBranchInfo(name: "feat/a", lastCommitAgeLabel: label),
                fetchedAt: asked ?? now, now: now, timeZone: utc, style: style, language
            )
        }
        XCTAssertEqual(time("12m"), "12m")
        XCTAssertEqual(time("5h"), "5h")
        XCTAssertEqual(time("1d"), "Yesterday")
        XCTAssertEqual(time("3d ago"), "3d")
        XCTAssertEqual(time("7d"), "Dec 9")
        XCTAssertEqual(time("1w"), "Dec 9")
        XCTAssertEqual(time("1mo"), "Nov 16")
        XCTAssertEqual(time("1y"), "Dec 16, 2025")
        XCTAssertEqual(time("now"), "now")
        XCTAssertEqual(time("3d", language: .zhHans), "3 天前")
        XCTAssertEqual(time("5h", style: .voice), "5 hours ago")
        XCTAssertEqual(time("12m", asked: now.addingTimeInterval(-48 * 60)), "1h", "Stored for 48 minutes")
        XCTAssertEqual(time("12m", asked: Date(timeIntervalSince1970: 0)), "12m")
        XCTAssertEqual(time("last spring"), "last spring")
        XCTAssertNil(time(nil))
        XCTAssertNil(time(" "))
    }
}
