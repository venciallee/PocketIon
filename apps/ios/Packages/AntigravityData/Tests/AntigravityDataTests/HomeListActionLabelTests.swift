import Foundation
import Testing
@testable import AntigravityData

@Suite("Home list buttons: labels and held rows")
struct HomeListActionLabelTests {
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
