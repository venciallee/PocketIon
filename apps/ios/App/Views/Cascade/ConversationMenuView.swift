import SwiftUI
import AntigravityData

/// Unified native SwiftUI menu content rendered from `ConversationMenuModel.build(...)`.
/// Used inside `Menu { ... }` (chat header overflow & toolbar) and `.contextMenu { ... }` (Home rows).
public struct ConversationMenuView: View {
    public let groups: [ConversationMenuGroup]
    public let isChinese: Bool
    public let onStop: () -> Void
    public let onOverview: () -> Void
    public let onSyncToNotebookLM: () -> Void
    public let onPinToggle: () -> Void
    public let onUnreadToggle: () -> Void
    public let onRename: () -> Void
    public let onFork: (ForkConversationTarget) -> Void
    public let onBackgroundTasks: () -> Void
    public let onCopyID: () -> Void
    public let onArchiveToggle: () -> Void
    public let onDelete: () -> Void

    public init(
        groups: [ConversationMenuGroup],
        isChinese: Bool,
        onStop: @escaping () -> Void = {},
        onOverview: @escaping () -> Void = {},
        onSyncToNotebookLM: @escaping () -> Void = {},
        onPinToggle: @escaping () -> Void = {},
        onUnreadToggle: @escaping () -> Void = {},
        onRename: @escaping () -> Void = {},
        onFork: @escaping (ForkConversationTarget) -> Void = { _ in },
        onBackgroundTasks: @escaping () -> Void = {},
        onCopyID: @escaping () -> Void = {},
        onArchiveToggle: @escaping () -> Void = {},
        onDelete: @escaping () -> Void = {}
    ) {
        self.groups = groups
        self.isChinese = isChinese
        self.onStop = onStop
        self.onOverview = onOverview
        self.onSyncToNotebookLM = onSyncToNotebookLM
        self.onPinToggle = onPinToggle
        self.onUnreadToggle = onUnreadToggle
        self.onRename = onRename
        self.onFork = onFork
        self.onBackgroundTasks = onBackgroundTasks
        self.onCopyID = onCopyID
        self.onArchiveToggle = onArchiveToggle
        self.onDelete = onDelete
    }

    public var body: some View {
        ForEach(groups) { group in
            Section {
                ForEach(group.items) { item in
                    menuItemView(item)
                }
            }
        }
    }

    @ViewBuilder
    private func menuItemView(_ item: ConversationMenuItem) -> some View {
        let title = item.localizedLabel(isChinese: isChinese)
        if !item.submenu.isEmpty {
            Menu {
                ForEach(item.submenu) { subItem in
                    Button {
                        if let target = subItem.forkTarget {
                            onFork(target)
                        }
                    } label: {
                        Label(
                            subItem.localizedLabel(isChinese: isChinese),
                            systemImage: subItem.iconKey.sfSymbolName
                        )
                    }
                    .disabled(!subItem.enabled)
                    .accessibilityIdentifier("chat-menu-submenu-\(subItem.id)")
                }
            } label: {
                Label(title, systemImage: item.iconKey.sfSymbolName)
            }
            .disabled(!item.enabled)
            .accessibilityIdentifier(accessibilityId(for: item.id))
        } else if let subtitle = item.subtitle, !subtitle.isEmpty {
            Button(role: item.isDestructive ? .destructive : nil) {
                invoke(item.id)
            } label: {
                // Side by side, not in a Label: a system menu makes the second text its second line only then.
                Text(title)
                Text(subtitle)
                Image(systemName: item.iconKey.sfSymbolName)
            }
            .disabled(!item.enabled)
            .accessibilityIdentifier(accessibilityId(for: item.id))
        } else {
            Button(role: item.isDestructive ? .destructive : nil) {
                invoke(item.id)
            } label: {
                Label(title, systemImage: item.iconKey.sfSymbolName)
            }
            .disabled(!item.enabled)
            .accessibilityIdentifier(accessibilityId(for: item.id))
        }
    }

    private func invoke(_ id: ConversationMenuItemID) {
        switch id {
        case .stop: onStop()
        case .overview: onOverview()
        case .syncToNotebookLM: onSyncToNotebookLM()
        case .pinToggle: onPinToggle()
        case .unreadToggle: onUnreadToggle()
        case .rename: onRename()
        case .fork: break
        case .backgroundTasks: onBackgroundTasks()
        case .copyID: onCopyID()
        case .archiveToggle: onArchiveToggle()
        case .delete: onDelete()
        }
    }

    private func accessibilityId(for id: ConversationMenuItemID) -> String {
        switch id {
        case .stop: return PocketIonAccessibilityID.ChatMenu.stop
        case .overview: return PocketIonAccessibilityID.ChatMenu.overview
        case .syncToNotebookLM: return PocketIonAccessibilityID.ChatMenu.syncToNotebookLM
        case .pinToggle: return PocketIonAccessibilityID.ChatMenu.pin
        case .unreadToggle: return PocketIonAccessibilityID.ChatMenu.unread
        case .rename: return PocketIonAccessibilityID.ChatMenu.rename
        case .fork: return PocketIonAccessibilityID.ChatMenu.fork
        case .backgroundTasks: return PocketIonAccessibilityID.ChatMenu.activity
        case .copyID: return PocketIonAccessibilityID.ChatMenu.copyId
        case .archiveToggle: return PocketIonAccessibilityID.ChatMenu.archive
        case .delete: return PocketIonAccessibilityID.ChatMenu.delete
        }
    }
}
