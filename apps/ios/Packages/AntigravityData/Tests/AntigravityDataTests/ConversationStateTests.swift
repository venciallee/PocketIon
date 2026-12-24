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

    @Test("The mark is grey only without a connection and without a dot")
    func greyMark() {
        let grey = PocketIonConversationState.allCases.filter { $0.hasGreyMark(isConnected: false) }
        #expect(grey == [.running, .read, .notConnected])
        #expect(PocketIonConversationState.allCases.allSatisfy { !$0.hasGreyMark(isConnected: true) })
    }
}
