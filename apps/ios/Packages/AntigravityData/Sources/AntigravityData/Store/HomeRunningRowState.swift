import Foundation

/// What a Running row on Home may claim, given the state of the computer that runs the conversation.
///
/// The row stays when the computer cannot be reached. A ring never stands still: while the computer
/// is reconnecting the ring keeps turning, and once offline a muted dot takes its place while the
/// elapsed time stops and the line below the title says what is known. Kept in step with the Kotlin
/// copy (`shared/core-domain` `HomeRunningRowState`).
public enum HomeRunningRowState: Sendable, Equatable {
    case live
    /// The computer answers, but its latest status is late.
    case syncing
    case reconnecting
    case offline

    public init(host: HostBusinessSyncState) {
        self = switch host {
        case .unknown, .syncing, .fresh: .live
        case .stale, .degraded: .syncing
        case .reconnecting: .reconnecting
        case .unavailable: .offline
        }
    }

    /// Whether the row shows a turning ring instead of the muted offline dot.
    public var showsRing: Bool { self != .offline }

    /// The ring turns. Always `true` whenever `showsRing` is `true` — no ring stands still.
    public var isAnimated: Bool { showsRing }

    /// How long the turn has been running.
    public var showsElapsedTime: Bool { self == .live }

    /// The line below the title. Nil when the row shows what the run is doing.
    public func subtitle(relativeTime: String, language: AppLanguage = .english) -> String? {
        switch self {
        case .live:
            return nil
        case .offline:
            return language.t(
                AntigravitySessionStore.staleSyncRunningCopyEn,
                AntigravitySessionStore.staleSyncRunningCopyZh
            )
        case .syncing, .reconnecting:
            if relativeTime.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return language.t("Syncing latest status", "正在恢复同步")
            }
            return language.t("Updated \(relativeTime) · Syncing", "上次更新 \(relativeTime) · 正在恢复同步")
        }
    }
}

extension AntigravitySessionStore {
    /// The state of one Running row. A row that was kept while its computer was away goes on syncing
    /// until the computer has said whether the run still goes on.
    public func homeRunningRowState(for summary: CascadeSummary) -> HomeRunningRowState {
        if isVerificationMode { return .live }
        let host = displaySyncState(for: summary)
        if host.isConnectionLost { return HomeRunningRowState(host: host) }
        return !summary.isEffectivelyRunning || isRunningConversationStale(summary) ? .syncing : .live
    }

    /// When the running turn began: with the person's last message. nil when that one isn't loaded or not sent yet.
    public func turnStartedAt(forCascadeId cascadeId: String) -> Date? {
        guard let turn = stepsByCascadeId[cascadeId]?.last(where: { $0.type == .userInput }),
              !turn.isOptimisticLocal, !turn.isQueuedInOutbox, PocketIonTime.isKnown(turn.createdAt) else { return nil }
        return turn.createdAt
    }
}
