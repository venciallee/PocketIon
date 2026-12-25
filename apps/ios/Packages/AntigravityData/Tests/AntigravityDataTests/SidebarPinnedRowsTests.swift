import XCTest
@testable import AntigravityData

/// Same cases as the Kotlin copy, `SidebarPinnedRowsTest`.
final class SidebarPinnedRowsTests: XCTestCase {
    func testFiveThenARowForTheRest() {
        XCTAssertEqual(PocketIonSpec.Limit.pinned, 5)
        let totals = [0, 1, 5, 6, 7, 14, 30]
        XCTAssertEqual(totals.map { SidebarPinnedRows.hiddenCount(total: $0, isOpen: false) }, [0, 0, 0, 0, 2, 9, 25])
    }

    func testNothingIsHiddenOnceItIsOpen() {
        for total in [5, 6, 14, 30] {
            XCTAssertEqual(SidebarPinnedRows.hiddenCount(total: total, isOpen: true), 0, "\(total)")
        }
    }

    func testTheMoreRowSaysWhatItHides() {
        XCTAssertEqual(PocketIonWords.more(9, .english), "9 more")
        XCTAssertEqual(PocketIonWords.more(9, .zhHans), "还有 9 条")

        let counts = SidebarTaskStatusCounts(waitingCount: 1, unreadDoneCount: 2)
        XCTAssertEqual(
            SidebarPinnedRows.moreVoice(hiddenCount: 9, counts: counts, .english),
            "9 more pinned conversations, 1 needs you, 2 unread"
        )
        XCTAssertEqual(
            SidebarPinnedRows.moreVoice(hiddenCount: 9, counts: counts, .zhHans),
            "还有 9 条已置顶对话，1 条等你处理，2 条未读"
        )
        XCTAssertEqual(SidebarPinnedRows.moreVoice(hiddenCount: 2, counts: .empty, .english), "2 more pinned conversations")
    }

    func testSignalsStandInOneOrderAndLeaveOutWhatThereIsNot() {
        let all = SidebarTaskStatusCounts(runningCount: 3, waitingCount: 2, unreadDoneCount: 4, failedCount: 1)
        XCTAssertEqual(SidebarSignal.of(all).map { $0.voice(.english) }, ["2 need you", "1 failed", "3 running", "4 unread"])
        XCTAssertEqual(SidebarSignal.of(all).map { $0.voice(.zhHans) }, ["2 条等你处理", "1 条失败", "3 条运行中", "4 条未读"])
        XCTAssertEqual(SidebarSignal.of(SidebarTaskStatusCounts(runningCount: 1)), [SidebarSignal(filter: .running, count: 1)])
        XCTAssertTrue(SidebarSignal.of(.empty).isEmpty)
    }

    func testALostComputerTakesTheMarkOfWhatRanOrWaited() {
        func mark(_ status: CortexStepStatus, isUnread: Bool = false, hasFailedSend: Bool = false) -> SidebarQuickStatusFilter? {
            SidebarTaskStatusHelper.classifyConversation(
                status: status, hasPendingInteraction: false, isUnread: isUnread, hasFailedSend: hasFailedSend, isConnected: false
            )
        }
        XCTAssertNil(mark(.inProgress))
        XCTAssertNil(mark(.waiting))
        XCTAssertNil(mark(.waiting, isUnread: true))
        // These can't get old.
        XCTAssertEqual(mark(.done, isUnread: true), .unreadDone)
        XCTAssertEqual(mark(.inProgress, hasFailedSend: true), .failed)
    }

    func testAConversationThatFailedIsCoralUntilItIsOpened() {
        func mark(isUnread: Bool, isConnected: Bool = true) -> SidebarQuickStatusFilter? {
            SidebarTaskStatusHelper.classifyConversation(
                status: .error, hasPendingInteraction: false, isUnread: isUnread, isConnected: isConnected
            )
        }
        XCTAssertEqual(mark(isUnread: true), .failed)
        // It can't get old.
        XCTAssertEqual(mark(isUnread: true, isConnected: false), .failed)
        XCTAssertNil(mark(isUnread: false))
    }

    func testHomeKeepsWhatFailedAmongTheUnread() {
        let failed = row("chat-failed", .error, isUnread: true)
        XCTAssertTrue(SidebarTaskStatusHelper.isUnreadConversation(failed))
        XCTAssertTrue(SidebarTaskStatusHelper.isUnreadConversation(row("chat-done", .done, isUnread: true)))
        XCTAssertFalse(SidebarTaskStatusHelper.isUnreadConversation(row("chat-read", .error)))
        XCTAssertFalse(SidebarTaskStatusHelper.isUnreadConversation(row("chat-running", .inProgress, isUnread: true)))
        // A message that was not sent has its own place on Home.
        XCTAssertFalse(SidebarTaskStatusHelper.isUnreadConversation(failed, hasFailedSend: true))
        XCTAssertFalse(SidebarTaskStatusHelper.isUnreadConversation(failed, isRetryingSend: true))
    }

    func testCountsKnowEveryKindOfRunningAndFailed() {
        var background = row("chat-background", .done)
        background.backgroundTaskCount = 1
        var subagents = row("chat-subagents", .done)
        subagents.hasRunningSubagents = true
        let rows = [
            background, subagents, row("chat-failed", .error, isUnread: true), row("chat-not-sent", .done), row("chat-read", .error),
        ]
        XCTAssertEqual(
            SidebarTaskStatusHelper.countStatuses(rows, failedCascadeIds: ["chat-not-sent"]),
            SidebarTaskStatusCounts(runningCount: 2, failedCount: 2)
        )
    }

    func testCountsLeaveOutWhatIsNotLive() {
        let rows = [row("chat-running", .inProgress), row("chat-waiting", .waiting), row("chat-unread", .done, isUnread: true)]
        XCTAssertEqual(
            SidebarTaskStatusHelper.countStatuses(rows),
            SidebarTaskStatusCounts(runningCount: 1, waitingCount: 1, unreadDoneCount: 1)
        )
        // The sidebar's rows know their computer; they are counted by the marks they show.
        let marks = rows.map {
            SidebarTaskStatusHelper.classifyConversation(
                status: $0.status, hasPendingInteraction: false, isUnread: $0.isUnread, isConnected: false
            )
        }
        XCTAssertEqual(SidebarTaskStatusHelper.counts(of: marks), SidebarTaskStatusCounts(unreadDoneCount: 1))
    }

    private func row(_ id: String, _ status: CortexStepStatus, isUnread: Bool = false) -> CascadeSummary {
        CascadeSummary(
            cascadeId: id,
            title: id,
            workspaceUri: "file:///Users/dev/sample-svc",
            status: status,
            stepCount: 1,
            updatedAt: Date(timeIntervalSince1970: 1_750_000_000),
            isUnread: isUnread
        )
    }
}
