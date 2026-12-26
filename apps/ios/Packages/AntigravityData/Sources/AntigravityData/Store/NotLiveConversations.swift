import Foundation

extension AntigravitySessionStore {
    /// Conversations that ran or needed you when their computer was lost. They may have moved on, so a list
    /// shows no mark for them. Kept in step with the Kotlin copy (`NotLiveConversations.kt`).
    public var notLiveConversationIds: Set<String> {
        // Many rows belong to one computer: ask for each computer once.
        var lostByOwner: [String: Bool] = [:]
        return summaries.reduce(into: Set<String>()) { ids, summary in
            // Its status was already taken back when the computer went away.
            if summary.wasRunningWhenHostWasLost {
                ids.insert(summary.cascadeId)
                return
            }
            let mark = SidebarTaskStatusHelper.classifyConversation(
                status: summary.status,
                pendingInteractionTitle: summary.pendingInteractionTitle,
                isBackgroundWorking: summary.isBackgroundWorking,
                hasRunningSubagents: summary.hasRunningSubagents
            )
            guard mark == .waiting || mark == .running else { return }
            let owner = "\(isSummaryCloudRuntime(summary))|\(summary.originInstanceUuid ?? "")|\(summary.originHostName ?? "")"
            let isLost = lostByOwner[owner] ?? displaySyncState(for: summary).isConnectionLost
            lostByOwner[owner] = isLost
            if isLost { ids.insert(summary.cascadeId) }
        }
    }
}
