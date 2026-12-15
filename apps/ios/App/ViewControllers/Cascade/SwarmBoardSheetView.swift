import SwiftUI
import AntigravityData

/// Native Agent Swarm Board sheet (`/swarm`) backed by the unified partial-detent
/// Liquid Glass `ConversationActivitySheetView` with in-sheet worker & board drill-down.
public struct SwarmBoardSheetView: View {
    @Bindable private var store: AntigravitySessionStore
    private let stepIndex: Int

    public init(store: AntigravitySessionStore, stepIndex: Int) {
        self.store = store
        self.stepIndex = stepIndex
    }

    public var body: some View {
        ConversationActivitySheetView(
            store: store,
            initialTab: .swarm,
            initialTaskId: nil,
            preferredSwarmStepIndex: stepIndex,
            rootAccessibilityId: "sheet_swarm_board"
        )
    }
}
