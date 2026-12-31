import SwiftUI
import AntigravityData

/// Values behind one rendering of the chat `•••` menu. A change to any of them replaces an open menu.
struct ChatOverflowMenuSnapshot: Equatable {
    let cascadeId: String
    let isArchived: Bool
    let groups: [ConversationMenuGroup]
    let isChinese: Bool
}

/// Rows of the chat `•••` menu, isolated from `CascadeChatViewController.body`.
///
/// The chat body re-evaluates on every streamed token, sync tick and reconnect. Building the rows
/// inline there handed SwiftUI new closures each time, which replaced the open `UIMenu`; a
/// replacement between touch-down and touch-up drops the tap and leaves the menu open. Comparing by
/// `snapshot` keeps a refresh that changes nothing in the menu from touching it. Use with `.equatable()`.
struct ChatOverflowMenuContent: View, Equatable {
    let snapshot: ChatOverflowMenuSnapshot
    let onSelect: (ConversationMenuItemID, ForkConversationTarget?, ChatOverflowMenuSnapshot) -> Void

    nonisolated static func == (lhs: Self, rhs: Self) -> Bool {
        lhs.snapshot == rhs.snapshot
    }

    var body: some View {
        ConversationMenuView(
            groups: snapshot.groups,
            isChinese: snapshot.isChinese,
            onOverview: { onSelect(.overview, nil, snapshot) },
            onSyncToNotebookLM: { onSelect(.syncToNotebookLM, nil, snapshot) },
            onPinToggle: { onSelect(.pinToggle, nil, snapshot) },
            onRename: { onSelect(.rename, nil, snapshot) },
            onFork: { onSelect(.fork, $0, snapshot) },
            onBackgroundTasks: { onSelect(.backgroundTasks, nil, snapshot) },
            onCopyID: { onSelect(.copyID, nil, snapshot) },
            onArchiveToggle: { onSelect(.archiveToggle, nil, snapshot) },
            onDelete: { onSelect(.delete, nil, snapshot) }
        )
    }
}
