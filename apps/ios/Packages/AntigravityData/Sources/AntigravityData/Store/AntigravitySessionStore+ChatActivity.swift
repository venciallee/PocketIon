import Foundation

/// The button for tasks in the chat's top bar.
public struct ChatActivityButton: Sendable, Equatable {
    /// Tasks, or the members of the swarm when there are no tasks.
    public let count: Int
    public let isSwarmOnly: Bool

    /// `nil` when there is nothing to open: no tasks and no swarm.
    internal init?(_ activity: ConversationActivitySnapshot) {
        guard activity.hasAnyActivity else { return nil }
        count = activity.badgeCount
        isSwarmOnly = activity.hasSwarm && !activity.hasTasks
    }
}

/// The snapshot goes through the whole conversation, and the steps change with every piece of an answer. So it is built off
/// the main thread, once for all changes that came meanwhile, and the bar is only told when the button changes.
extension AntigravitySessionStore {
    /// `nil` when the open conversation has neither tasks nor a swarm.
    public var chatActivityButton: ChatActivityButton? {
        guard let shown = shownChatActivity, shown.cascadeId == activeCascadeId else { return nil }
        return shown.button
    }

    internal struct ShownChatActivity: Sendable, Equatable {
        let cascadeId: String
        let button: ChatActivityButton?
    }

    /// The steps, the overview or the swarm of the open conversation changed, or another conversation was opened.
    internal func refreshChatActivityButton() {
        isChatActivityOutdated = true
        guard chatActivityTask == nil else { return }
        chatActivityTask = Task(priority: .utility) { [weak self] in
            while let build = self?.nextChatActivityBuild() {
                let shown = await Task.detached(priority: .utility, operation: build).value
                self?.showChatActivity(shown)
            }
        }
    }

    // MARK: - Private

    /// The work to do away from the main thread, or `nil` when the button is up to date.
    private func nextChatActivityBuild() -> (@Sendable () -> ShownChatActivity)? {
        guard isChatActivityOutdated else {
            chatActivityTask = nil
            return nil
        }
        isChatActivityOutdated = false
        let cascadeId = activeCascadeId
        let steps = activeSteps
        let overview = conversationOverview
        let liveBoard = liveSwarmBoardByCascadeId[cascadeId]
        return {
            ShownChatActivity(
                cascadeId: cascadeId,
                button: ChatActivityButton(ConversationActivitySnapshot.build(
                    steps: steps,
                    overview: overview,
                    fallbackSwarmBoard: liveBoard
                ))
            )
        }
    }

    private func showChatActivity(_ next: ShownChatActivity) {
        guard shownChatActivity != next else { return }
        shownChatActivity = next
    }
}
