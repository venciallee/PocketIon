import XCTest
@testable import AntigravityData

final class ConversationMenuModelTests: XCTestCase {

    private func sampleSummary(
        id: String = "cascade-001",
        status: CortexStepStatus = .done,
        isPinned: Bool = false,
        isUnread: Bool = false,
        isArchived: Bool = false,
        totalAdditions: Int = 0,
        totalDeletions: Int = 0
    ) -> CascadeSummary {
        CascadeSummary(
            cascadeId: id,
            title: "Refactor menu model",
            projectSlug: "pocketion",
            workspaceUri: "file:///Users/dev/pocketion",
            status: status,
            stepCount: 4,
            isPinned: isPinned,
            isArchived: isArchived,
            isUnread: isUnread,
            totalAdditions: totalAdditions,
            totalDeletions: totalDeletions
        )
    }

    func testChatSurfaceGroupOrderAndItemsWithForkAndDiff() {
        let groups = ConversationMenuModel.build(
            surface: .chat,
            conversation: sampleSummary(totalAdditions: 128, totalDeletions: 14),
            hasForkableStep: true
        )

        XCTAssertEqual(groups.map(\.id), [.go, .keep, .edit, .tools, .leave])

        XCTAssertEqual(groups[0].items.map(\.id), [.overview])
        XCTAssertEqual(groups[0].items[0].labelEn, "Overview")
        XCTAssertEqual(groups[0].items[0].labelZh, "概览")
        XCTAssertEqual(groups[0].items[0].subtitle, "+128 \u{2212}14")

        XCTAssertEqual(groups[1].items.map(\.id), [.pinToggle])
        XCTAssertEqual(groups[1].items[0].labelEn, "Pin")
        XCTAssertEqual(groups[1].items[0].labelZh, "置顶")

        XCTAssertEqual(groups[2].items.map(\.id), [.rename, .fork, .exportSummary])
        let fork = groups[2].items[1]
        XCTAssertEqual(fork.submenu.map(\.labelEn), ["Current folder", "New Git worktree"])
        XCTAssertEqual(fork.submenu.map(\.forkTarget), [.currentWorkspace, .newWorktree])

        XCTAssertEqual(groups[3].items.map(\.id), [.syncLatest, .backgroundTasks, .copyID])
        XCTAssertEqual(groups[3].items[1].labelEn, "Background tasks")
        XCTAssertEqual(groups[3].items[1].labelZh, "后台任务")

        XCTAssertEqual(groups[4].items.map(\.id), [.archiveToggle, .delete])
        XCTAssertFalse(groups[4].items[0].isDestructive)
        XCTAssertTrue(groups[4].items[1].isDestructive)
        XCTAssertTrue(groups[4].items[1].needsConfirm)
    }

    func testChatSurfaceOmitsForkWithoutForkableStepAndOmitsStopEvenWhenRunning() {
        let groups = ConversationMenuModel.build(
            surface: .chat,
            conversation: sampleSummary(status: .inProgress),
            hasForkableStep: false
        )

        XCTAssertFalse(groups.contains(where: { $0.id == .now }))
        let allIds = groups.flatMap(\.items).map(\.id)
        XCTAssertFalse(allIds.contains(.stop))
        XCTAssertFalse(allIds.contains(.fork))
        XCTAssertFalse(allIds.contains(.unreadToggle))
        XCTAssertNil(groups.first(where: { $0.id == .go })?.items.first?.subtitle)
    }

    func testListSurfaceShowsStopOnlyWhenRunningAndIncludesUnreadToggle() {
        let runningGroups = ConversationMenuModel.build(
            surface: .list,
            conversation: sampleSummary(
                status: .inProgress,
                isPinned: true,
                isUnread: true,
                isArchived: true
            ),
            hasForkableStep: true
        )

        XCTAssertEqual(runningGroups.map(\.id), [.now, .keep, .edit, .tools, .leave])
        XCTAssertEqual(runningGroups[0].items.map(\.id), [.stop])
        XCTAssertEqual(runningGroups[1].items[0].labelEn, "Unpin")
        XCTAssertEqual(runningGroups[1].items[0].labelZh, "取消置顶")
        XCTAssertEqual(runningGroups[1].items[1].labelEn, "Mark as read")
        XCTAssertEqual(runningGroups[1].items[1].labelZh, "标为已读")
        XCTAssertEqual(runningGroups[2].items.map(\.id), [.rename, .exportSummary])
        XCTAssertEqual(runningGroups[3].items.map(\.id), [.copyID])
        XCTAssertEqual(runningGroups[4].items[0].labelEn, "Unarchive")
        XCTAssertEqual(runningGroups[4].items[0].labelZh, "取消归档")

        let idleGroups = ConversationMenuModel.build(
            surface: .list,
            conversation: sampleSummary(status: .done)
        )
        XCTAssertEqual(idleGroups.map(\.id), [.keep, .edit, .tools, .leave])
        XCTAssertEqual(idleGroups[0].items[1].labelEn, "Mark as unread")
        XCTAssertEqual(idleGroups[0].items[1].labelZh, "标为未读")
    }

    func testEmptyGroupsArePrunedForUnpersistedDraft() {
        let groups = ConversationMenuModel.build(
            surface: .chat,
            conversation: nil,
            showOverview: false
        )
        XCTAssertEqual(groups.map(\.id), [.tools])
        XCTAssertEqual(groups[0].items.map(\.id), [.backgroundTasks])
        XCTAssertTrue(groups.allSatisfy { !$0.items.isEmpty })
    }

    func testActionFeedbackBuildersMatchExactCopyAndDurations() {
        let pinned = ActionFeedback.confirmedPin(id: "1", isPinned: true)
        XCTAssertEqual(pinned.textEn, "Pinned to the top")
        XCTAssertEqual(pinned.textZh, "已置顶")
        XCTAssertEqual(pinned.autoDismissMilliseconds, 2000)

        let archived = ActionFeedback.confirmedArchive(id: "2", isArchived: true)
        XCTAssertEqual(archived.textEn, "Archived")
        XCTAssertEqual(archived.textZh, "已归档")
        XCTAssertEqual(archived.action?.labelEn, "Undo")
        XCTAssertEqual(archived.action?.labelZh, "撤销")
        XCTAssertEqual(archived.autoDismissMilliseconds, 4000)

        let unarchived = ActionFeedback.confirmedArchive(id: "3", isArchived: false)
        XCTAssertEqual(unarchived.textEn, "Moved back to the list")
        XCTAssertEqual(unarchived.textZh, "已移回列表")
        XCTAssertNil(unarchived.action)
        XCTAssertEqual(unarchived.autoDismissMilliseconds, 2000)

        let offlineReason = ActionFeedback.resolveFailureReason(
            hostName: "MacBook",
            isHostOffline: true,
            isMethodUnimplemented: false
        )
        XCTAssertEqual(offlineReason.en, "MacBook is offline")
        let failed = ActionFeedback.failedPin(
            id: "4",
            isPinning: true,
            reasonEn: offlineReason.en,
            reasonZh: offlineReason.zh
        )
        XCTAssertEqual(failed.textEn, "Couldn't pin \u{00B7} MacBook is offline")
        XCTAssertEqual(failed.action?.labelEn, "Try again")
        XCTAssertEqual(failed.autoDismissMilliseconds, 4000)

        let unimplementedReason = ActionFeedback.resolveFailureReason(
            hostName: "MacBook",
            isHostOffline: false,
            isMethodUnimplemented: true
        )
        XCTAssertEqual(unimplementedReason.en, "Needs a newer Antigravity")

        let syncing = ActionFeedback.syncing(id: "5")
        XCTAssertNil(syncing.autoDismissMilliseconds)
        XCTAssertEqual(syncing.textEn, "Syncing\u{2026}")
    }
}
