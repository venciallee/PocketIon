import Foundation

/// State of Home's Approve button derived from the three per-item counts:
/// - `now`: approvable asks whose computer can be reached right now
/// - `later`: approvable asks whose computer cannot be reached right now
/// - `other`: questions or asks waiting for a status check (`approvalNeedsCheck`)
///
/// Kept in step with the Kotlin copy (`shared/core-model` `HomeApproveButtonState`).
public enum HomeApproveButtonState: Sendable, Equatable, Hashable {
    /// Nothing can be batch-approved (only questions or status checks, or empty).
    case hidden
    /// At least one ask can go now.
    case solid(String)
    /// Approvable asks exist, but none of their computers can be reached right now.
    case off(String)

    public var isVisible: Bool {
        self != .hidden
    }

    public var isOff: Bool {
        if case .off = self { return true }
        return false
    }

    public var label: String? {
        switch self {
        case .hidden: return nil
        case .solid(let text), .off(let text): return text
        }
    }
}

/// Prioritized reason why offline asks cannot be approved right now.
///
/// Priority order: no internet -> sign-in needed -> single computer offline -> multiple computers offline.
public enum HomeApproveOfflineReason: Sendable, Equatable, Hashable {
    case noInternet
    case signInNeeded
    case computerOffline(String?)
    case computersOffline(Int)

    public var needsSignIn: Bool {
        self == .signInNeeded
    }

    /// Short reason phrase used in sheet notes and accessibility values.
    public func shortText(_ language: AppLanguage = .english) -> String {
        switch self {
        case .noInternet:
            return PocketIonWords.noInternet(language)
        case .signInNeeded:
            return PocketIonWords.signInNeeded(language)
        case .computerOffline(let name):
            return PocketIonComputerWords.isOffline(name, language)
        case .computersOffline(let count):
            return PocketIonWords.computersOffline(count, language)
        }
    }

    /// Full two-sentence toast / VoiceOver explanation (`approveLater`).
    public func toastText(_ language: AppLanguage = .english) -> String {
        PocketIonWords.approveLater(shortText(language), language)
    }

    /// Note shown above the full-width button inside the Waiting sheet.
    public func sheetNote(
        laterCount: Int,
        hasNow: Bool,
        _ language: AppLanguage = .english
    ) -> String {
        let reason = shortText(language)
        guard hasNow, laterCount > 0 else { return reason }
        return "\(reason) · \(PocketIonWords.moreLater(laterCount, language))"
    }
}

/// Copy and dot state for the folded `N more …` row under Needs you.
public struct HomeWaitingOverflow: Sendable, Equatable, Hashable {
    public let primary: String
    public let offlineSuffix: String?
    public let isAllOffline: Bool

    public init(primary: String, offlineSuffix: String?, isAllOffline: Bool) {
        self.primary = primary
        self.offlineSuffix = offlineSuffix
        self.isAllOffline = isAllOffline
    }

    public var fullText: String {
        if let offlineSuffix { return "\(primary) · \(offlineSuffix)" }
        return primary
    }
}

/// Throttles repeat toasts when tapping an Off Approve button to once per `cooldownSeconds` (`Wait.hintAgain`, 30 s),
/// unless the reason changes.
public struct HomeOffApproveThrottle: Sendable, Equatable {
    private let cooldownSeconds: TimeInterval
    private var lastReason: HomeApproveOfflineReason?
    private var lastShownAtSeconds: TimeInterval?

    public init(cooldownSeconds: TimeInterval = PocketIonSpec.Wait.hintAgain) {
        self.cooldownSeconds = cooldownSeconds
    }

    /// Returns `true` when the visual toast should be shown now.
    public mutating func shouldShowToast(
        reason: HomeApproveOfflineReason,
        nowSeconds: TimeInterval
    ) -> Bool {
        if lastReason == reason,
           let prevAt = lastShownAtSeconds,
           (nowSeconds - prevAt) < cooldownSeconds {
            return false
        }
        lastReason = reason
        lastShownAtSeconds = nowSeconds
        return true
    }

    public mutating func reset() {
        lastReason = nil
        lastShownAtSeconds = nil
    }
}

/// The words on Home's two list buttons (`Approve all`, `Mark all read`) in every state.
///
/// The label is true: it says "all" only when every conversation of the list can be approved, and
/// how many when some of them need an answer instead. Kept in step with the Kotlin copy
/// (`shared/core-model` `HomeListActionLabel`).
public enum HomeListActionLabel {
    /// Pure button state & label from the three per-item counts (`now`, `later`, `other`):
    /// - `now > 0`: solid (`Approve all` / `Approve` / `Approve n`)
    /// - `now == 0 && later > 0`: off (`Approve all` / `Approve` / `Approve n`)
    /// - `now == 0 && later == 0`: hidden
    public static func approveButton(
        now: Int,
        later: Int,
        other: Int,
        language: AppLanguage = .english
    ) -> HomeApproveButtonState {
        let n = max(0, now)
        let l = max(0, later)
        let o = max(0, other)
        let total = n + l + o
        if n > 0 {
            return .solid(approve(approvable: n, total: total, language: language))
        }
        if l > 0 {
            return .off(approve(approvable: l, total: total, language: language))
        }
        return .hidden
    }

    /// `approvable` of the `total` conversations that wait can be approved with one tap.
    public static func approve(
        approvable: Int,
        total: Int,
        language: AppLanguage = .english
    ) -> String {
        if total == 1 { return language.t("Approve", "批准") }
        if approvable == total { return PocketIonWords.approveAll(language) }
        return language.t("Approve \(approvable)", "批准 \(approvable) 项")
    }

    /// First true reason why offline asks cannot go now.
    public static func offlineReason(
        isNetworkReachable: Bool,
        needsSignIn: Bool,
        offlineComputerNames: [String?]
    ) -> HomeApproveOfflineReason {
        if !isNetworkReachable { return .noInternet }
        if needsSignIn { return .signInNeeded }
        if offlineComputerNames.count >= 2 { return .computersOffline(offlineComputerNames.count) }
        return .computerOffline(offlineComputerNames.first ?? nil)
    }

    /// Overflow row copy & dot state for folded rows under Needs you.
    public static func waitingOverflow(
        total: Int,
        offline: Int,
        language: AppLanguage = .english
    ) -> HomeWaitingOverflow {
        let clampedTotal = max(0, total)
        let clampedOffline = min(max(0, offline), clampedTotal)
        if clampedTotal > 0, clampedOffline == clampedTotal {
            return HomeWaitingOverflow(
                primary: PocketIonWords.moreOffline(clampedTotal, language),
                offlineSuffix: nil,
                isAllOffline: true
            )
        }
        if clampedOffline > 0 {
            return HomeWaitingOverflow(
                primary: PocketIonWords.moreWaiting(clampedTotal, language),
                offlineSuffix: PocketIonWords.waitingOffline(clampedOffline, language),
                isAllOffline: false
            )
        }
        return HomeWaitingOverflow(
            primary: PocketIonWords.moreWaiting(clampedTotal, language),
            offlineSuffix: nil,
            isAllOffline: false
        )
    }

    /// Multi-computer offline row prefix (`Mac Studio offline` / `Mac Studio 离线`).
    public static func whatOffline(
        _ rawComputer: String?,
        language: AppLanguage = .english
    ) -> String {
        PocketIonComputerWords.fill(
            PocketIonWords.whatOffline(PocketIonComputerWords.place, language),
            rawComputer,
            language
        )
    }

    /// Orders waiting rows: what can be answered now first, then offline rows, preserving relative order
    /// in each group. When `freezeOrder` is true (finger down) or `keptIds` is non-empty (approvals running),
    /// existing rows keep their `heldOrder` positions while newly arrived rows append at the end.
    public static func orderedWaitingIds(
        liveIds: [String],
        offlineIds: Set<String>,
        heldOrder: [String] = [],
        keptIds: Set<String> = [],
        freezeOrder: Bool = false
    ) -> [String] {
        var partitioned: [String] = []
        partitioned.reserveCapacity(liveIds.count)
        for id in liveIds where !offlineIds.contains(id) { partitioned.append(id) }
        for id in liveIds where offlineIds.contains(id) { partitioned.append(id) }
        guard !heldOrder.isEmpty, freezeOrder || !keptIds.isEmpty else {
            return partitioned
        }
        let liveSet = Set(liveIds)
        var seen = Set<String>()
        var result: [String] = []
        result.reserveCapacity(max(heldOrder.count, partitioned.count))
        for id in heldOrder where (liveSet.contains(id) || keptIds.contains(id)) && seen.insert(id).inserted {
            result.append(id)
        }
        for id in partitioned where seen.insert(id).inserted {
            result.append(id)
        }
        return result
    }

    /// Spoken summary after a partial batch when some rows still wait.
    public static func batchPartialAnnouncement(
        approved: Int,
        remaining: Int,
        language: AppLanguage = .english
    ) -> String {
        language.t(
            "\(approved) approved. \(remaining) still wait.",
            "已批准 \(approved) 项，还有 \(remaining) 项等待。"
        )
    }

    /// While the approvals go through: `done` of `total` have an answer.
    public static func busy(done: Int, of total: Int, language: AppLanguage = .english) -> String {
        language.t("\(done) of \(total)", "\(done) / \(total)")
    }

    /// All of them went through.
    public static func through(language: AppLanguage = .english) -> String {
        language.t("Approved", "已批准")
    }

    public static func markAllRead(language: AppLanguage = .english) -> String {
        language.t("Mark all read", "全部标为已读")
    }

    /// After Mark all read, while the dots go out.
    public static func read(language: AppLanguage = .english) -> String {
        language.t("Read", "已读")
    }
}
