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
}
