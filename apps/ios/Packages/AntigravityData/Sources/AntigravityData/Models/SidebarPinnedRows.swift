import Foundation

/// Pinned in the sidebar: the first conversations, and one row for the rest.
/// Kept in step with the Kotlin copy (`SidebarPinnedRows.kt`).
public enum SidebarPinnedRows {
    /// How many conversations "9 more" stands for. 0: every one has its own row.
    public static func hiddenCount(total: Int, isOpen: Bool) -> Int {
        isOpen || total <= PocketIonSpec.Limit.pinned + 1 ? 0 : total - PocketIonSpec.Limit.pinned
    }

    /// What VoiceOver says for that row: "9 more pinned conversations, 1 needs you, 2 unread".
    public static func moreVoice(hiddenCount: Int, counts: SidebarTaskStatusCounts, _ language: AppLanguage) -> String {
        ([PocketIonWords.morePinned(hiddenCount, language)] + SidebarSignal.of(counts).map { $0.voice(language) })
            .joined(separator: language.t(", ", "，"))
    }
}

/// One mark with its number on a line that hides conversations: the "more" row and a folded title.
public struct SidebarSignal: Identifiable, Sendable, Equatable {
    public let filter: SidebarQuickStatusFilter
    public let count: Int

    public init(filter: SidebarQuickStatusFilter, count: Int) {
        self.filter = filter
        self.count = count
    }

    public var id: SidebarQuickStatusFilter { filter }

    public func voice(_ language: AppLanguage) -> String {
        switch filter {
        case .waiting: PocketIonWords.conversationsNeedYou(count, language)
        case .failed: PocketIonWords.conversationsFailed(count, language)
        case .running: PocketIonWords.conversationsRunning(count, language)
        case .unreadDone: PocketIonWords.conversationsUnread(count, language)
        }
    }

    private static let order: [SidebarQuickStatusFilter] = [.waiting, .failed, .running, .unreadDone]

    /// Only what there is, from left to right.
    public static func of(_ counts: SidebarTaskStatusCounts) -> [SidebarSignal] {
        order.map { SidebarSignal(filter: $0, count: counts.count(for: $0)) }.filter { $0.count > 0 }
    }
}
