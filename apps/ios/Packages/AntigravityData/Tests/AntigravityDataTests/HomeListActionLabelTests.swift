import Foundation
import Testing
@testable import AntigravityData

@Suite("Home list buttons: labels and held rows")
struct HomeListActionLabelTests {
    @Test
    func approveButtonMatchesAllSevenRowsOfTruthTable() {
        // Row 1: all Now (2 or more), 0 Later, 0 Other -> solid Approve all / 全部批准
        #expect(HomeListActionLabel.approveButton(now: 2, later: 0, other: 0, language: .english) == .solid("Approve all"))
        #expect(HomeListActionLabel.approveButton(now: 5, later: 0, other: 0, language: .zhHans) == .solid("全部批准"))

        // Row 2: 1 Now (the only row), 0 Later, 0 Other -> solid Approve / 批准
        #expect(HomeListActionLabel.approveButton(now: 1, later: 0, other: 0, language: .english) == .solid("Approve"))
        #expect(HomeListActionLabel.approveButton(now: 1, later: 0, other: 0, language: .zhHans) == .solid("批准"))

        // Row 3: n Now, any Later/Other with more rows than n -> solid Approve n (including Approve 1) / 批准 n 项
        #expect(HomeListActionLabel.approveButton(now: 2, later: 1, other: 1, language: .english) == .solid("Approve 2"))
        #expect(HomeListActionLabel.approveButton(now: 2, later: 1, other: 1, language: .zhHans) == .solid("批准 2 项"))
        #expect(HomeListActionLabel.approveButton(now: 1, later: 1, other: 0, language: .english) == .solid("Approve 1"))
        #expect(HomeListActionLabel.approveButton(now: 1, later: 1, other: 0, language: .zhHans) == .solid("批准 1 项"))
        #expect(HomeListActionLabel.approveButton(now: 1, later: 0, other: 1, language: .english) == .solid("Approve 1"))

        // Row 4: 0 Now, all Later (2 or more), 0 Other -> off Approve all / 全部批准
        #expect(HomeListActionLabel.approveButton(now: 0, later: 2, other: 0, language: .english) == .off("Approve all"))
        #expect(HomeListActionLabel.approveButton(now: 0, later: 3, other: 0, language: .zhHans) == .off("全部批准"))

        // Row 5: 0 Now, 1 Later (the only row), 0 Other -> off Approve / 批准
        #expect(HomeListActionLabel.approveButton(now: 0, later: 1, other: 0, language: .english) == .off("Approve"))
        #expect(HomeListActionLabel.approveButton(now: 0, later: 1, other: 0, language: .zhHans) == .off("批准"))

        // Row 6: 0 Now, n Later, 1 or more Other -> off Approve n / 批准 n 项
        #expect(HomeListActionLabel.approveButton(now: 0, later: 3, other: 1, language: .english) == .off("Approve 3"))
        #expect(HomeListActionLabel.approveButton(now: 0, later: 3, other: 1, language: .zhHans) == .off("批准 3 项"))
        #expect(HomeListActionLabel.approveButton(now: 0, later: 1, other: 1, language: .english) == .off("Approve 1"))
        #expect(HomeListActionLabel.approveButton(now: 0, later: 1, other: 1, language: .zhHans) == .off("批准 1 项"))

        // Row 7: 0 Now, 0 Later, any Other -> hidden
        #expect(HomeListActionLabel.approveButton(now: 0, later: 0, other: 0, language: .english) == .hidden)
        #expect(HomeListActionLabel.approveButton(now: 0, later: 0, other: 2, language: .english) == .hidden)
        #expect(HomeListActionLabel.approveButton(now: 0, later: 0, other: 2, language: .zhHans) == .hidden)
    }

    @Test
    func offlineReasonPriorityAndCopyMatchStandard() {
        let noNet = HomeListActionLabel.offlineReason(
            isNetworkReachable: false,
            needsSignIn: true,
            offlineComputerNames: ["MacBook Pro", "Mac Studio"]
        )
        #expect(noNet == .noInternet)
        #expect(!noNet.needsSignIn)
        #expect(noNet.toastText(.english) == "No internet connection. Approve when connected again.")
        #expect(noNet.toastText(.zhHans) == "无网络连接，连上后再批准。")

        let signIn = HomeListActionLabel.offlineReason(
            isNetworkReachable: true,
            needsSignIn: true,
            offlineComputerNames: ["MacBook Pro"]
        )
        #expect(signIn == .signInNeeded)
        #expect(signIn.needsSignIn)
        #expect(signIn.toastText(.english) == "Sign in needed. Approve when connected again.")
        #expect(signIn.toastText(.zhHans) == "需要重新登录，连上后再批准。")

        let oneComputer = HomeListActionLabel.offlineReason(
            isNetworkReachable: true,
            needsSignIn: false,
            offlineComputerNames: ["MacBook Pro"]
        )
        #expect(oneComputer == .computerOffline("MacBook Pro"))
        #expect(oneComputer.shortText(.english) == "MacBook Pro is offline")
        #expect(oneComputer.toastText(.english) == "MacBook Pro is offline. Approve when connected again.")
        #expect(oneComputer.toastText(.zhHans) == "MacBook Pro 已离线，连上后再批准。")
        #expect(oneComputer.sheetNote(laterCount: 3, hasNow: false, .english) == "MacBook Pro is offline")
        #expect(
            oneComputer.sheetNote(laterCount: 1, hasNow: true, .english)
                == "MacBook Pro is offline · 1 more when connected again"
        )
        #expect(
            oneComputer.sheetNote(laterCount: 1, hasNow: true, .zhHans)
                == "MacBook Pro 已离线 · 连上后还有 1 项"
        )

        let twoComputers = HomeListActionLabel.offlineReason(
            isNetworkReachable: true,
            needsSignIn: false,
            offlineComputerNames: ["MacBook Pro", "Mac Studio"]
        )
        #expect(twoComputers == .computersOffline(2))
        #expect(twoComputers.toastText(.english) == "2 computers are offline. Approve when connected again.")
        #expect(twoComputers.toastText(.zhHans) == "2 台电脑已离线，连上后再批准。")
    }

    @Test
    func offApproveThrottleRepeatsOnlyAfterHintAgainOrOnReasonChange() {
        var throttle = HomeOffApproveThrottle(cooldownSeconds: PocketIonSpec.Wait.hintAgain)
        let macOffline = HomeApproveOfflineReason.computerOffline("MacBook Pro")
        let noNet = HomeApproveOfflineReason.noInternet

        // `shouldShowToast` mutates the throttle, and `#expect` cannot call a mutating member
        // on a value it captures, so each answer is taken first.
        let firstShown = throttle.shouldShowToast(reason: macOffline, nowSeconds: 1.0)
        let repeatedSoon = throttle.shouldShowToast(reason: macOffline, nowSeconds: 15.0)
        let repeatedJustBefore = throttle.shouldShowToast(reason: macOffline, nowSeconds: 30.9)
        let repeatedAfterCooldown = throttle.shouldShowToast(reason: macOffline, nowSeconds: 31.0)
        #expect(firstShown)
        #expect(!repeatedSoon)
        #expect(!repeatedJustBefore)
        #expect(repeatedAfterCooldown)

        // Different reason shows immediately even inside the 30 s window.
        let otherReasonShown = throttle.shouldShowToast(reason: noNet, nowSeconds: 35.0)
        let otherReasonRepeated = throttle.shouldShowToast(reason: noNet, nowSeconds: 40.0)
        #expect(otherReasonShown)
        #expect(!otherReasonRepeated)

        throttle.reset()
        let shownAfterReset = throttle.shouldShowToast(reason: noNet, nowSeconds: 41.0)
        #expect(shownAfterReset)
    }

    @Test
    func waitingOverflowHandlesOnlineMixedAndAllOffline() {
        let onlineOnly = HomeListActionLabel.waitingOverflow(total: 2, offline: 0, language: .english)
        #expect(onlineOnly.fullText == "2 more waiting")
        #expect(onlineOnly.offlineSuffix == nil)
        #expect(!onlineOnly.isAllOffline)

        let mixed = HomeListActionLabel.waitingOverflow(total: 3, offline: 2, language: .english)
        #expect(mixed.primary == "3 more waiting")
        #expect(mixed.offlineSuffix == "2 offline")
        #expect(mixed.fullText == "3 more waiting · 2 offline")
        #expect(!mixed.isAllOffline)

        let mixedZh = HomeListActionLabel.waitingOverflow(total: 3, offline: 2, language: .zhHans)
        #expect(mixedZh.fullText == "还有 3 个等待确认 · 2 项离线")

        let allOffline = HomeListActionLabel.waitingOverflow(total: 3, offline: 3, language: .english)
        #expect(allOffline.fullText == "3 more offline")
        #expect(allOffline.offlineSuffix == nil)
        #expect(allOffline.isAllOffline)

        let allOfflineZh = HomeListActionLabel.waitingOverflow(total: 3, offline: 3, language: .zhHans)
        #expect(allOfflineZh.fullText == "还有 3 个离线")
        #expect(allOfflineZh.isAllOffline)
    }

    @Test
    func whatOfflineAndPartialBatchAnnouncementFormatCleanly() {
        #expect(HomeListActionLabel.whatOffline("Mac Studio", language: .english) == "Mac Studio offline")
        #expect(HomeListActionLabel.whatOffline("Mac Studio", language: .zhHans) == "Mac Studio 离线")
        #expect(HomeListActionLabel.batchPartialAnnouncement(approved: 2, remaining: 2, language: .english) == "2 approved. 2 still wait.")
        #expect(HomeListActionLabel.batchPartialAnnouncement(approved: 2, remaining: 2, language: .zhHans) == "已批准 2 项，还有 2 项等待。")
    }

    @Test
    func orderedWaitingIdsPutsOnlineFirstAndFreezesOrderUnderTouchOrBatch() {
        let base = HomeListActionLabel.orderedWaitingIds(
            liveIds: ["off1", "on1", "off2", "on2"],
            offlineIds: ["off1", "off2"]
        )
        #expect(base == ["on1", "on2", "off1", "off2"])

        let frozen = HomeListActionLabel.orderedWaitingIds(
            liveIds: ["off1", "on1", "off2", "on2"],
            offlineIds: ["off1", "off2", "on1"],
            heldOrder: base,
            freezeOrder: true
        )
        #expect(frozen == ["on1", "on2", "off1", "off2"])

        let released = HomeListActionLabel.orderedWaitingIds(
            liveIds: ["off1", "on1", "off2", "on2"],
            offlineIds: ["off1", "off2", "on1"],
            heldOrder: base,
            freezeOrder: false
        )
        #expect(released == ["on2", "off1", "on1", "off2"])
    }

    @Test
    func saysAllOnlyWhenEveryConversationCanBeApproved() {
        #expect(HomeListActionLabel.approve(approvable: 5, total: 5, language: .english) == "Approve all")
        #expect(HomeListActionLabel.approve(approvable: 5, total: 5, language: .zhHans) == "全部批准")
        #expect(HomeListActionLabel.approve(approvable: 2, total: 2, language: .english) == "Approve all")
    }

    @Test
    func saysHowManyWhenOneNeedsAnAnswer() {
        #expect(HomeListActionLabel.approve(approvable: 4, total: 5, language: .english) == "Approve 4")
        #expect(HomeListActionLabel.approve(approvable: 4, total: 5, language: .zhHans) == "批准 4 项")
        #expect(HomeListActionLabel.approve(approvable: 1, total: 2, language: .english) == "Approve 1")
        #expect(HomeListActionLabel.approve(approvable: 1, total: 2, language: .zhHans) == "批准 1 项")
    }

    @Test
    func aSingleAskHasNoAll() {
        #expect(HomeListActionLabel.approve(approvable: 1, total: 1, language: .english) == "Approve")
        #expect(HomeListActionLabel.approve(approvable: 1, total: 1, language: .zhHans) == "批准")
    }

    @Test
    func countsTheAnswersWhileTheyGoThrough() {
        #expect(HomeListActionLabel.busy(done: 1, of: 4, language: .english) == "1 of 4")
        #expect(HomeListActionLabel.busy(done: 1, of: 4, language: .zhHans) == "1 / 4")
        #expect(HomeListActionLabel.through(language: .english) == "Approved")
        #expect(HomeListActionLabel.through(language: .zhHans) == "已批准")
    }

    @Test
    func markAllReadTurnsIntoRead() {
        #expect(HomeListActionLabel.markAllRead(language: .english) == "Mark all read")
        #expect(HomeListActionLabel.markAllRead(language: .zhHans) == "全部标为已读")
        #expect(HomeListActionLabel.read(language: .english) == "Read")
        #expect(HomeListActionLabel.read(language: .zhHans) == "已读")
    }

    @Test
    func approvedRowsKeepTheirPlaceUntilTheListLeaves() {
        // b went through and left the store's list, c needs an answer, d came in meanwhile.
        #expect(
            HomeListHold.displayOrder(held: ["a", "b", "c"], live: ["c", "a", "d"], kept: ["a", "b"])
                == ["a", "b", "c", "d"]
        )
        // Nothing left in the store: the whole list stays.
        #expect(HomeListHold.displayOrder(held: ["a", "b"], live: [], kept: ["a", "b"]) == ["a", "b"])
    }

    @Test
    func aRowThatLeftForAnotherReasonIsNotKept() {
        #expect(HomeListHold.displayOrder(held: ["a", "b"], live: ["a"], kept: ["a"]) == ["a"])
    }

    @Test
    func withoutAHoldTheLiveListIsShownAsItIs() {
        #expect(HomeListHold.displayOrder(held: [], live: ["b", "a"], kept: []) == ["b", "a"])
        #expect(HomeListHold.displayOrder(held: ["a", "b"], live: ["b", "a"], kept: []) == ["b", "a"])
    }

    @Test
    func batchGateResetsOnHostOrViewChangeAndIgnoresStaleCallbacks() {
        var gate = HomeApproveBatchGate()
        let hostABatch = gate.beginBatch()
        #expect(gate.isBatchInFlight)
        #expect(gate.isBatchOnScreen)
        #expect(gate.isCurrent(hostABatch))
        #expect(gate.isCurrentButtonBatch(hostABatch))

        // Switching hosts or leaving Home while batch 1 is in flight must re-enable the button immediately.
        gate.resetForScopeOrViewChange()
        #expect(!gate.isBatchInFlight)
        #expect(!gate.isBatchOnScreen)
        #expect(!gate.isCurrent(hostABatch))
        #expect(!gate.isCurrentButtonBatch(hostABatch))
        let staleEnded = gate.endRequests(batch: hostABatch)
        let staleLeft = gate.finishLeaving(batch: hostABatch, isButtonBatch: true)
        #expect(!staleEnded)
        #expect(!staleLeft)

        // A new batch on Host B must not be clobbered when Host A's stale task finishes.
        let hostBBatch = gate.beginBatch()
        gate.finishIfStuck(batch: hostABatch)
        #expect(gate.isBatchInFlight)
        #expect(gate.isBatchOnScreen)
        #expect(gate.isCurrentButtonBatch(hostBBatch))

        let hostBEnded = gate.endRequests(batch: hostBBatch)
        #expect(hostBEnded)
        #expect(!gate.isBatchInFlight)
        #expect(gate.isBatchOnScreen)
        let hostBLeft = gate.finishLeaving(batch: hostBBatch, isButtonBatch: true)
        #expect(hostBLeft)
        #expect(!gate.isBatchOnScreen)
    }

    @Test
    func batchGateSafetyNetClearsCancelledBatchWithoutTouchingRetries() {
        var gate = HomeApproveBatchGate()
        let batch = gate.beginBatch()
        let retry = gate.beginRetry()
        #expect(gate.isCurrent(retry))
        #expect(!gate.isCurrentButtonBatch(retry))

        // Early exit of the batch task clears the button instead of leaving it disabled.
        gate.finishIfStuck(batch: batch)
        #expect(!gate.isBatchInFlight)
        #expect(!gate.isBatchOnScreen)
        #expect(gate.isCurrent(retry))
    }
}
