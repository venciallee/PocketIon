import Foundation

public enum ConversationMenuSurface: String, Sendable, Equatable, Hashable {
    case chat
    case list
}

public enum ConversationMenuGroupID: String, Sendable, Equatable, Hashable, CaseIterable {
    case now
    case go
    case keep
    case edit
    case tools
    case leave
}

public enum ConversationMenuItemID: String, Sendable, Equatable, Hashable {
    case stop
    case overview
    case pinToggle
    case unreadToggle
    case rename
    case fork
    case exportSummary
    case syncLatest
    case backgroundTasks
    case copyID
    case archiveToggle
    case delete
}

public enum ConversationMenuIconKey: String, Sendable, Equatable, Hashable {
    case stop
    case overview
    case pin
    case unpin
    case unread
    case read
    case rename
    case fork
    case exportSummary
    case syncLatest
    case backgroundTasks
    case copyID
    case archive
    case unarchive
    case delete
    case forkCurrentFolder
    case forkNewWorktree

    public var sfSymbolName: String {
        switch self {
        case .stop: return "stop.circle"
        case .overview: return "plus.forwardslash.minus"
        case .pin: return "pin"
        case .unpin: return "pin.slash"
        case .unread: return "circle.inset.filled"
        case .read: return "circle"
        case .rename: return "pencil"
        case .fork: return "arrow.triangle.branch"
        case .exportSummary: return "square.and.arrow.up"
        case .syncLatest: return "arrow.clockwise"
        case .backgroundTasks: return "terminal"
        case .copyID: return "doc.on.doc"
        case .archive: return "archivebox"
        case .unarchive: return "tray.and.arrow.up"
        case .delete: return "trash"
        case .forkCurrentFolder: return "folder"
        case .forkNewWorktree: return "arrow.triangle.branch"
        }
    }
}

public struct ConversationMenuSubmenuItem: Sendable, Equatable, Hashable, Identifiable {
    public let id: String
    public let labelEn: String
    public let labelZh: String
    public let iconKey: ConversationMenuIconKey
    public let forkTarget: ForkConversationTarget?
    public let enabled: Bool

    public init(
        id: String,
        labelEn: String,
        labelZh: String,
        iconKey: ConversationMenuIconKey,
        forkTarget: ForkConversationTarget? = nil,
        enabled: Bool = true
    ) {
        self.id = id
        self.labelEn = labelEn
        self.labelZh = labelZh
        self.iconKey = iconKey
        self.forkTarget = forkTarget
        self.enabled = enabled
    }

    public func localizedLabel(isChinese: Bool) -> String {
        isChinese ? labelZh : labelEn
    }
}

public struct ConversationMenuItem: Sendable, Equatable, Hashable, Identifiable {
    public let id: ConversationMenuItemID
    public let labelEn: String
    public let labelZh: String
    public let iconKey: ConversationMenuIconKey
    public let subtitle: String?
    public let isDestructive: Bool
    public let needsConfirm: Bool
    public let submenu: [ConversationMenuSubmenuItem]
    public let enabled: Bool

    public init(
        id: ConversationMenuItemID,
        labelEn: String,
        labelZh: String,
        iconKey: ConversationMenuIconKey,
        subtitle: String? = nil,
        isDestructive: Bool = false,
        needsConfirm: Bool = false,
        submenu: [ConversationMenuSubmenuItem] = [],
        enabled: Bool = true
    ) {
        self.id = id
        self.labelEn = labelEn
        self.labelZh = labelZh
        self.iconKey = iconKey
        self.subtitle = subtitle
        self.isDestructive = isDestructive
        self.needsConfirm = needsConfirm
        self.submenu = submenu
        self.enabled = enabled
    }

    public func localizedLabel(isChinese: Bool) -> String {
        isChinese ? labelZh : labelEn
    }
}

public struct ConversationMenuGroup: Sendable, Equatable, Hashable, Identifiable {
    public let id: ConversationMenuGroupID
    public let items: [ConversationMenuItem]

    public init(id: ConversationMenuGroupID, items: [ConversationMenuItem]) {
        self.id = id
        self.items = items
    }
}

public struct ConversationMenuConversationState: Sendable, Equatable, Hashable {
    public static let defaultForkTargets: [ForkConversationTarget] = [
        .currentWorkspace,
        .newWorktree,
    ]

    public let cascadeId: String
    public let isRunning: Bool
    public let isPinned: Bool
    public let isUnread: Bool
    public let isArchived: Bool
    public let additions: Int
    public let deletions: Int
    public let hasForkableStep: Bool
    public let forkTargets: [ForkConversationTarget]
    public let isPersisted: Bool
    public let showOverview: Bool

    public init(
        cascadeId: String,
        isRunning: Bool = false,
        isPinned: Bool = false,
        isUnread: Bool = false,
        isArchived: Bool = false,
        additions: Int = 0,
        deletions: Int = 0,
        hasForkableStep: Bool = false,
        forkTargets: [ForkConversationTarget] = Self.defaultForkTargets,
        isPersisted: Bool? = nil,
        showOverview: Bool = true
    ) {
        self.cascadeId = cascadeId
        self.isRunning = isRunning
        self.isPinned = isPinned
        self.isUnread = isUnread
        self.isArchived = isArchived
        self.additions = additions
        self.deletions = deletions
        self.hasForkableStep = hasForkableStep
        self.forkTargets = forkTargets
        self.isPersisted = isPersisted ?? !cascadeId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        self.showOverview = showOverview
    }

    public static func fromSummary(
        _ summary: CascadeSummary?,
        isRunningOverride: Bool? = nil,
        additionsOverride: Int? = nil,
        deletionsOverride: Int? = nil,
        hasForkableStep: Bool = false,
        forkTargets: [ForkConversationTarget] = Self.defaultForkTargets,
        isPersistedOverride: Bool? = nil,
        showOverview: Bool = true
    ) -> ConversationMenuConversationState {
        let cascadeId = summary?.cascadeId ?? ""
        let running = isRunningOverride ?? (summary?.status == .inProgress)
        return ConversationMenuConversationState(
            cascadeId: cascadeId,
            isRunning: running,
            isPinned: summary?.isPinned ?? false,
            isUnread: summary?.isUnread ?? false,
            isArchived: summary?.isArchived ?? false,
            additions: additionsOverride ?? (summary?.totalAdditions ?? 0),
            deletions: deletionsOverride ?? (summary?.totalDeletions ?? 0),
            hasForkableStep: hasForkableStep,
            forkTargets: forkTargets,
            isPersisted: isPersistedOverride ?? !cascadeId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
            showOverview: showOverview
        )
    }
}

/// Single cross-platform source of truth for conversation menus (Chat header overflow and Home list long-press).
/// Parity-aligned with `shared/core-model/.../ConversationMenuModel.kt`.
public enum ConversationMenuModel {

    public static func formatDiffSubtitle(additions: Int, deletions: Int) -> String? {
        let safeAdditions = max(0, additions)
        let safeDeletions = max(0, deletions)
        if safeAdditions == 0 && safeDeletions == 0 {
            return nil
        }
        var parts: [String] = []
        if safeAdditions > 0 {
            parts.append("+\(safeAdditions)")
        }
        if safeDeletions > 0 {
            parts.append("\u{2212}\(safeDeletions)")
        }
        return parts.joined(separator: " ")
    }

    public static func build(
        surface: ConversationMenuSurface,
        conversation: CascadeSummary?,
        host: RemoteHostInstance? = nil,
        isRunningOverride: Bool? = nil,
        additionsOverride: Int? = nil,
        deletionsOverride: Int? = nil,
        hasForkableStep: Bool = false,
        forkTargets: [ForkConversationTarget] = ConversationMenuConversationState.defaultForkTargets,
        isPersistedOverride: Bool? = nil,
        showOverview: Bool = true
    ) -> [ConversationMenuGroup] {
        build(
            surface: surface,
            conversation: ConversationMenuConversationState.fromSummary(
                conversation,
                isRunningOverride: isRunningOverride,
                additionsOverride: additionsOverride,
                deletionsOverride: deletionsOverride,
                hasForkableStep: hasForkableStep,
                forkTargets: forkTargets,
                isPersistedOverride: isPersistedOverride,
                showOverview: showOverview
            ),
            host: host
        )
    }

    public static func build(
        surface: ConversationMenuSurface,
        conversation: ConversationMenuConversationState,
        host: RemoteHostInstance? = nil
    ) -> [ConversationMenuGroup] {
        _ = host
        var groups: [ConversationMenuGroup] = []
        let isChat = surface == .chat
        let isList = surface == .list
        let isPersisted = conversation.isPersisted

        // 1. Now
        var nowItems: [ConversationMenuItem] = []
        if isList && conversation.isRunning && isPersisted {
            nowItems.append(
                ConversationMenuItem(
                    id: .stop,
                    labelEn: "Stop",
                    labelZh: "停止",
                    iconKey: .stop
                )
            )
        }
        if !nowItems.isEmpty {
            groups.append(ConversationMenuGroup(id: .now, items: nowItems))
        }

        // 2. Go
        var goItems: [ConversationMenuItem] = []
        if isChat && conversation.showOverview {
            goItems.append(
                ConversationMenuItem(
                    id: .overview,
                    labelEn: "Overview",
                    labelZh: "概览",
                    iconKey: .overview,
                    subtitle: formatDiffSubtitle(
                        additions: conversation.additions,
                        deletions: conversation.deletions
                    )
                )
            )
        }
        if !goItems.isEmpty {
            groups.append(ConversationMenuGroup(id: .go, items: goItems))
        }

        // 3. Keep
        var keepItems: [ConversationMenuItem] = []
        if isPersisted {
            keepItems.append(
                ConversationMenuItem(
                    id: .pinToggle,
                    labelEn: conversation.isPinned ? "Unpin" : "Pin",
                    labelZh: conversation.isPinned ? "取消置顶" : "置顶",
                    iconKey: conversation.isPinned ? .unpin : .pin
                )
            )
        }
        if isList && isPersisted {
            keepItems.append(
                ConversationMenuItem(
                    id: .unreadToggle,
                    labelEn: conversation.isUnread ? "Mark as read" : "Mark as unread",
                    labelZh: conversation.isUnread ? "标为已读" : "标为未读",
                    iconKey: conversation.isUnread ? .read : .unread
                )
            )
        }
        if !keepItems.isEmpty {
            groups.append(ConversationMenuGroup(id: .keep, items: keepItems))
        }

        // 4. Edit
        var editItems: [ConversationMenuItem] = []
        if isPersisted {
            editItems.append(
                ConversationMenuItem(
                    id: .rename,
                    labelEn: "Rename",
                    labelZh: "重命名",
                    iconKey: .rename
                )
            )
            if isChat && conversation.hasForkableStep {
                let submenu = buildForkSubmenu(targets: conversation.forkTargets)
                if !submenu.isEmpty {
                    editItems.append(
                        ConversationMenuItem(
                            id: .fork,
                            labelEn: "Fork",
                            labelZh: "分叉对话",
                            iconKey: .fork,
                            submenu: submenu
                        )
                    )
                }
            }
            editItems.append(
                ConversationMenuItem(
                    id: .exportSummary,
                    labelEn: "Export summary",
                    labelZh: "导出摘要",
                    iconKey: .exportSummary
                )
            )
        }
        if !editItems.isEmpty {
            groups.append(ConversationMenuGroup(id: .edit, items: editItems))
        }

        // 5. Tools
        var toolsItems: [ConversationMenuItem] = []
        if isChat && isPersisted {
            toolsItems.append(
                ConversationMenuItem(
                    id: .syncLatest,
                    labelEn: "Sync latest messages",
                    labelZh: "同步最新消息",
                    iconKey: .syncLatest
                )
            )
        }
        if isChat {
            toolsItems.append(
                ConversationMenuItem(
                    id: .backgroundTasks,
                    labelEn: "Background tasks",
                    labelZh: "后台任务",
                    iconKey: .backgroundTasks
                )
            )
        }
        if isPersisted {
            toolsItems.append(
                ConversationMenuItem(
                    id: .copyID,
                    labelEn: "Copy ID",
                    labelZh: "复制 ID",
                    iconKey: .copyID
                )
            )
        }
        if !toolsItems.isEmpty {
            groups.append(ConversationMenuGroup(id: .tools, items: toolsItems))
        }

        // 6. Leave
        var leaveItems: [ConversationMenuItem] = []
        if isPersisted {
            leaveItems.append(
                ConversationMenuItem(
                    id: .archiveToggle,
                    labelEn: conversation.isArchived ? "Unarchive" : "Archive",
                    labelZh: conversation.isArchived ? "取消归档" : "归档",
                    iconKey: conversation.isArchived ? .unarchive : .archive
                )
            )
            leaveItems.append(
                ConversationMenuItem(
                    id: .delete,
                    labelEn: "Delete",
                    labelZh: "删除",
                    iconKey: .delete,
                    isDestructive: true,
                    needsConfirm: true
                )
            )
        }
        if !leaveItems.isEmpty {
            groups.append(ConversationMenuGroup(id: .leave, items: leaveItems))
        }

        return groups
    }

    private static func buildForkSubmenu(targets: [ForkConversationTarget]) -> [ConversationMenuSubmenuItem] {
        var seen: Set<ForkConversationTarget> = []
        var supported: [ForkConversationTarget] = []
        for target in targets where target == .currentWorkspace || target == .newWorktree {
            if seen.insert(target).inserted {
                supported.append(target)
            }
        }
        let effective = supported.isEmpty ? ConversationMenuConversationState.defaultForkTargets : supported
        return effective.map { target in
            switch target {
            case .newWorktree:
                return ConversationMenuSubmenuItem(
                    id: "fork_new_worktree",
                    labelEn: "New Git worktree",
                    labelZh: "新建 Git worktree",
                    iconKey: .forkNewWorktree,
                    forkTarget: .newWorktree
                )
            default:
                return ConversationMenuSubmenuItem(
                    id: "fork_current_folder",
                    labelEn: "Current folder",
                    labelZh: "当前文件夹",
                    iconKey: .forkCurrentFolder,
                    forkTarget: .currentWorkspace
                )
            }
        }
    }
}
