import Foundation
import Testing
@testable import AntigravityData

/// Same cases as `ConversationStateTest.kt`.
@Suite("The state of a conversation")
struct ConversationStateTests {
    @Test("Every phase has its state and its colour", arguments: [
        (.running, .running, nil),
        (.waitingApproval, .needsYou, .amber),
        (.completed, .read, nil),
        (.unread, .unread, .emerald),
        (.failed, .failed, .coral)
    ] as [(AntigravityActivityAttributes.Phase, PocketIonConversationState, PocketIonConversationState.Accent?)])
    func everyPhaseHasItsState(
        phase: AntigravityActivityAttributes.Phase,
        state: PocketIonConversationState,
        accent: PocketIonConversationState.Accent?
    ) {
        #expect(phase.conversationState() == state)
        #expect(phase.conversationState().accent == accent)
    }

    @Test("Without a connection only what goes on is unknown", arguments: [
        (.running, .notConnected),
        (.waitingApproval, .notConnected),
        (.completed, .read),
        (.unread, .unread),
        (.failed, .failed)
    ] as [(AntigravityActivityAttributes.Phase, PocketIonConversationState)])
    func withoutAConnection(phase: AntigravityActivityAttributes.Phase, state: PocketIonConversationState) {
        #expect(phase.conversationState(isConnected: false) == state)
    }

    @Test("A conversation in the widgets", arguments: [
        (.waiting, true, .waitingApproval),
        (.blocked, false, .waitingApproval),
        (.inProgress, true, .running),
        (.error, true, .failed),
        (.done, true, .unread),
        (.done, false, .completed),
        (.cancelled, false, .completed),
        // Opened: the dot goes out, as in the lists.
        (.error, false, .completed)
    ] as [(CortexStepStatus, Bool, AntigravityActivityAttributes.Phase)])
    func phaseOfAConversation(
        status: CortexStepStatus,
        isUnread: Bool,
        phase: AntigravityActivityAttributes.Phase
    ) {
        #expect(AntigravityActivityAttributes.Phase(of: summary(status, isUnread: isUnread)) == phase)
    }

    private func summary(_ status: CortexStepStatus, isUnread: Bool, change: (inout CascadeSummary) -> Void = { _ in }) -> CascadeSummary {
        var summary = CascadeSummary(
            cascadeId: "cas-1", title: "Fix flaky test", workspaceUri: "file:///w", status: status, stepCount: 3, isUnread: isUnread
        )
        change(&summary)
        return summary
    }

    @Test("A helper that still asks or works counts after a failure", arguments: [CortexStepStatus.error, .cancelled])
    func helpersCount(status: CortexStepStatus) {
        typealias Phase = AntigravityActivityAttributes.Phase
        #expect(Phase(of: summary(status, isUnread: true) { $0.pendingInteractionTitle = "Run the tests" }) == .waitingApproval)
        #expect(Phase(of: summary(status, isUnread: false) { $0.hasRunningSubagents = true }) == .running)
        #expect(Phase(of: summary(.error, isUnread: true) { $0.pendingInteractionTitle = " " }) == .failed)
    }

    @Test("The lists and the widgets say the same")
    func listsAndWidgetsAgree() {
        let filters: [AntigravityActivityAttributes.Phase: SidebarQuickStatusFilter] = [
            .waitingApproval: .waiting, .running: .running, .failed: .failed, .unread: .unreadDone
        ]
        let flags = [true, false]
        for status in CortexStepStatus.allCases {
            for isUnread in flags { for hasHelpers in flags { for asks in flags { for background in flags {
                let summary = summary(status, isUnread: isUnread) {
                    $0.hasRunningSubagents = hasHelpers
                    $0.pendingInteractionTitle = asks ? "Run the tests" : nil
                    $0.backgroundTaskCount = background ? 1 : 0
                }
                let inTheLists = SidebarTaskStatusHelper.classifyConversation(
                    status: summary.status,
                    pendingInteractionTitle: summary.pendingInteractionTitle,
                    isUnread: summary.isUnread,
                    isBackgroundWorking: summary.isBackgroundWorking,
                    hasRunningSubagents: summary.hasRunningSubagents
                )
                let phase = AntigravityActivityAttributes.Phase(of: summary)
                #expect(filters[phase] == inTheLists, "\(status), unread \(isUnread), helpers \(hasHelpers), asks \(asks), background \(background)")
            } } } }
        }
    }

    @Test("The mark is grey only without a connection and without a dot")
    func greyMark() {
        let grey = PocketIonConversationState.allCases.filter { $0.hasGreyMark(isConnected: false) }
        #expect(grey == [.running, .read, .notConnected])
        #expect(PocketIonConversationState.allCases.allSatisfy { !$0.hasGreyMark(isConnected: true) })
    }
}
