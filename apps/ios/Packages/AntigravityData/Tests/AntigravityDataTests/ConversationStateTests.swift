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
        let summary = CascadeSummary(
            cascadeId: "cas-1",
            title: "Fix flaky test",
            projectSlug: "ledger-svc",
            workspaceUri: "file:///Users/dev/code/ledger-svc",
            status: status,
            stepCount: 3,
            currentStepIndex: 3,
            totalSteps: 5,
            updatedAt: Date(timeIntervalSince1970: 1_760_000_000),
            isUnread: isUnread
        )
        #expect(AntigravityActivityAttributes.Phase(of: summary) == phase)
    }

    @Test("The mark is grey only without a connection and without a dot")
    func greyMark() {
        let grey = PocketIonConversationState.allCases.filter { $0.hasGreyMark(isConnected: false) }
        #expect(grey == [.running, .read, .notConnected])
        #expect(PocketIonConversationState.allCases.allSatisfy { !$0.hasGreyMark(isConnected: true) })
    }
}
