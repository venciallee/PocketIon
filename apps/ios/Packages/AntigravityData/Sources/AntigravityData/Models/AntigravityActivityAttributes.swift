import Foundation

// MARK: - Live Activity Layout Budget Constants (v2-ds-live-queue, 393×852 HIG First)

/// Shared layout budget constants enforced across `AntigravityLiveActivityWidget` and automated layout tests.
public enum LiveActivityLayoutBudget {
    /// Consistent `.bottom` card height in Expanded Dynamic Island so nothing shifts under the finger as you flip.
    public static let expandedBottomCardHeight: Double = 77
    /// Hard HIG cap for Expanded Dynamic Island `.bottom`.
    public static let expandedBottomMaxHeight: Double = 81
    /// Hard HIG cap for Lock Screen Live Activity banners.
    public static let lockScreenMaxHeight: Double = 160
    /// Target height for Lock Screen single-unread / single-failed card (no progress bar).
    public static let lockScreenSingleUnreadTargetHeight: Double = 105
    /// Fixed row height for Lock Screen multi-agent grouped card (up to 3 rows).
    public static let lockScreenGroupedRowHeight: Double = 38
    /// Header height for Lock Screen multi-agent grouped card.
    public static let lockScreenGroupedHeaderHeight: Double = 17
    /// Maximum rows in Lock Screen multi-agent grouped card.
    public static let lockScreenGroupedMaxRows: Int = 3
    /// Switcher pill (`2/3 ›`) dimensions in Expanded `.trailing`.
    public static let switcherWidth: Double = 60
    public static let switcherHeight: Double = 32
    /// Action capsule heights (`Mark read` / `Allow` / `Deny`).
    public static let expandedActionButtonHeight: Double = 30
    public static let lockScreenSingleActionButtonHeight: Double = 34
    public static let lockScreenGroupedActionButtonHeight: Double = 30
}

// MARK: - ActivityKit Live Activity Attributes (Board 141, Board 156 & v2-ds-live-queue)

/// Shared ActivityKit payload for Dynamic Island (`Compact`, `Minimal`, `Expanded`),
/// Lock Screen Single/Multi-Agent Banner, and Apple Watch Smart Stack.
public struct AntigravityActivityAttributes: Codable, Sendable, Hashable {
    public enum Phase: String, Codable, Sendable, Hashable {
        case running
        case waitingApproval
        case completed
        case failed
        case unread

        public init(from decoder: Decoder) throws {
            let container = try decoder.singleValueContainer()
            let raw = (try? container.decode(String.self)) ?? ""
            self = Phase(rawValue: raw) ?? .completed
        }
    }

    public enum UserActionKind: String, Codable, Sendable, Hashable {
        case approve
        case deny
        case stop
        case markRead
        case next

        public init(from decoder: Decoder) throws {
            let container = try decoder.singleValueContainer()
            let raw = (try? container.decode(String.self)) ?? ""
            self = UserActionKind(rawValue: raw) ?? .next
        }
    }

    public struct AgentSummaryItem: Codable, Sendable, Hashable, Identifiable {
        public var id: String
        public var title: String
        public var subtitle: String
        public var phase: Phase
        public var trailingLabel: String
        public var currentStepIndex: Int?
        public var totalSteps: Int?
        public var isCloud: Bool?
        public var hostName: String?
        /// Lets a running row count up by itself, without an update for every tick.
        public var startedAt: Date?
        public var finishedAt: Date?
        public var isJustRead: Bool?
        public var shownAt: Date?

        public init(
            id: String,
            title: String,
            subtitle: String,
            phase: Phase,
            trailingLabel: String,
            currentStepIndex: Int? = nil,
            totalSteps: Int? = nil,
            isCloud: Bool? = nil,
            hostName: String? = nil,
            startedAt: Date? = nil,
            finishedAt: Date? = nil,
            isJustRead: Bool? = nil,
            shownAt: Date? = nil
        ) {
            self.id = id
            self.title = title
            self.subtitle = subtitle
            self.phase = phase
            self.trailingLabel = trailingLabel
            self.currentStepIndex = currentStepIndex
            self.totalSteps = totalSteps
            self.isCloud = isCloud
            self.hostName = hostName
            self.startedAt = startedAt
            self.finishedAt = finishedAt
            self.isJustRead = isJustRead
            self.shownAt = shownAt
        }
    }

    public struct ContentState: Codable, Sendable, Hashable {
        /// ActivityKit hard payload limit is 4 KB; keep serialized `ContentState` strictly below this cap.
        public static let maxPayloadBytes: Int = 4096

        public var statusRaw: String
        public var currentStepIndex: Int
        public var totalSteps: Int
        public var activeToolAction: String
        public var pendingApprovalCommand: String?
        public var pendingApprovalStepIndex: Int?
        /// Names the request shown on the card (see `ApprovalRequestReference`) for Allow and Deny to send back.
        public var pendingApprovalRequestId: String?
        public var elapsedSeconds: Int
        public var additions: Int
        public var deletions: Int
        public var runningTaskCount: Int?
        public var waitingTaskCount: Int?
        public var completedTaskCount: Int?
        public var startedAt: Date?
        public var focusTitle: String?
        public var focusCascadeId: String?
        public var actionFeedback: String?
        public var actionFeedbackIsError: Bool?
        public var preferredLanguageCode: String?
        /// Up to 3 urgency-sorted agents for the grouped Lock Screen card (`v2-ios-live-lock`).
        public var topAgents: [AgentSummaryItem]?
        /// Privacy gate synced from Board 127 (`Show command in Dynamic Island`, default `false`).
        /// Lock Screen NEVER shows raw commands regardless of this setting.
        public var showCommandInDynamicIsland: Bool?
        /// True when the pending approval is a shell command (used for privacy-safe Lock Screen copy even when command text is stripped).
        public var hasPendingCommandApproval: Bool?
        /// Transient checkmark state immediately following an `Allow` action (Board 156).
        public var isJustAllowed: Bool?

        // MARK: - Live Queue PR 2 Optional Fields (Backward-Compatible)

        /// Focused conversation's workspace/project label (overrides static `attributes.workspaceName`).
        public var focusWorkspaceName: String?
        /// Focused conversation's host label (overrides static `attributes.hostName`).
        public var focusHostName: String?
        /// Zero-based index of the focused card inside the live queue.
        public var focusIndex: Int?
        /// Total number of conversations in the live queue (`1...9`).
        public var queueCount: Int?
        /// Count of unread (and failed) finished conversations in the live queue.
        public var unreadCount: Int?
        /// Completion timestamp for `unread` / `failed` focus cards (rendered via live relative `Text`).
        public var finishedAt: Date?
        /// Transient `"✓ Read"` state immediately following a `Mark read` tap.
        public var isJustRead: Bool?
        /// Timestamp when the currently focused card was first shown (for the 0.7 s late-tap guard).
        public var shownAt: Date?
        /// Highest-priority conversation ID at the front of the queue (drives Compact/Minimal + fallback deep link).
        public var frontCascadeId: String?
        /// Highest-priority phase at the front of the queue (Compact/Minimal never hide an ask behind a flipped unread card).
        public var frontPhase: Phase?
        /// Optional step index of the front conversation when `frontPhase == .running`.
        public var frontCurrentStepIndex: Int?
        /// Optional total steps of the front conversation when `frontPhase == .running`.
        public var frontTotalSteps: Int?
        /// True when `activeToolAction` is a monospaced command fallback (only when command display is opted in).
        public var activeToolActionIsMonospaced: Bool?
        /// The answer that is on its way to the computer. Set from the tap until the computer has replied.
        public var processingAction: UserActionKind?
        /// `LiveQueueState.noticeCount`. When it changes, the mark in the Dynamic Island goes round once.
        public var noticeCount: Int?
        /// Timestamp of the last live answer from the computer; shown as relative age when Not live.
        public var syncedAt: Date?

        public init(
            statusRaw: String,
            currentStepIndex: Int,
            totalSteps: Int,
            activeToolAction: String,
            pendingApprovalCommand: String? = nil,
            pendingApprovalStepIndex: Int? = nil,
            pendingApprovalRequestId: String? = nil,
            elapsedSeconds: Int = 161,
            additions: Int = 128,
            deletions: Int = 14,
            runningTaskCount: Int? = nil,
            waitingTaskCount: Int? = nil,
            completedTaskCount: Int? = nil,
            startedAt: Date? = nil,
            focusTitle: String? = nil,
            focusCascadeId: String? = nil,
            actionFeedback: String? = nil,
            actionFeedbackIsError: Bool? = nil,
            preferredLanguageCode: String? = nil,
            topAgents: [AgentSummaryItem]? = nil,
            showCommandInDynamicIsland: Bool? = nil,
            hasPendingCommandApproval: Bool? = nil,
            isJustAllowed: Bool? = nil,
            focusWorkspaceName: String? = nil,
            focusHostName: String? = nil,
            focusIndex: Int? = nil,
            queueCount: Int? = nil,
            unreadCount: Int? = nil,
            finishedAt: Date? = nil,
            isJustRead: Bool? = nil,
            shownAt: Date? = nil,
            frontCascadeId: String? = nil,
            frontPhase: Phase? = nil,
            frontCurrentStepIndex: Int? = nil,
            frontTotalSteps: Int? = nil,
            activeToolActionIsMonospaced: Bool? = nil,
            processingAction: UserActionKind? = nil,
            noticeCount: Int? = nil,
            syncedAt: Date? = nil
        ) {
            self.statusRaw = statusRaw
            self.currentStepIndex = currentStepIndex
            self.totalSteps = totalSteps
            self.activeToolAction = activeToolAction
            self.pendingApprovalCommand = pendingApprovalCommand
            self.pendingApprovalStepIndex = pendingApprovalStepIndex
            self.pendingApprovalRequestId = pendingApprovalRequestId
            self.elapsedSeconds = elapsedSeconds
            self.additions = additions
            self.deletions = deletions
            self.runningTaskCount = runningTaskCount
            self.waitingTaskCount = waitingTaskCount
            self.completedTaskCount = completedTaskCount
            self.startedAt = startedAt
            self.focusTitle = focusTitle
            self.focusCascadeId = focusCascadeId
            self.actionFeedback = actionFeedback
            self.actionFeedbackIsError = actionFeedbackIsError
            self.preferredLanguageCode = preferredLanguageCode
            self.topAgents = topAgents
            self.showCommandInDynamicIsland = showCommandInDynamicIsland
            self.hasPendingCommandApproval = hasPendingCommandApproval
            self.isJustAllowed = isJustAllowed
            self.focusWorkspaceName = focusWorkspaceName
            self.focusHostName = focusHostName
            self.focusIndex = focusIndex
            self.queueCount = queueCount
            self.unreadCount = unreadCount
            self.finishedAt = finishedAt
            self.isJustRead = isJustRead
            self.shownAt = shownAt
            self.frontCascadeId = frontCascadeId
            self.frontPhase = frontPhase
            self.frontCurrentStepIndex = frontCurrentStepIndex
            self.frontTotalSteps = frontTotalSteps
            self.activeToolActionIsMonospaced = activeToolActionIsMonospaced
            self.processingAction = processingAction
            self.noticeCount = noticeCount
            self.syncedAt = syncedAt
        }

        public var phase: Phase {
            let lower = statusRaw.lowercased()
            if lower == Phase.unread.rawValue || lower.contains("unread") {
                return .unread
            }
            if pendingApprovalCommand != nil || hasPendingCommandApproval == true || lower.contains("wait") || lower.contains("block") {
                return .waitingApproval
            }
            if lower.contains("error") || lower.contains("fail") {
                return .failed
            }
            if lower.contains("done")
                || lower.contains("complete")
                || lower.contains("idle")
                || lower.contains("unspecified")
                || lower.contains("cancel") {
                return .completed
            }
            return .running
        }

        /// Phase of the highest-priority item at the front of the queue (used by Compact & Minimal).
        public var effectiveFrontPhase: Phase {
            frontPhase ?? phase
        }

        /// Conversation ID at the front of the queue (used by Compact & Minimal deep links).
        public func effectiveFrontCascadeId(fallback: String) -> String {
            if let frontCascadeId, !frontCascadeId.isEmpty {
                return frontCascadeId
            }
            if let focusCascadeId, !focusCascadeId.isEmpty {
                return focusCascadeId
            }
            return fallback
        }

        /// Conversation ID for the Island-level fallback `.widgetURL`: waiting conversation if one
        /// exists at the front, otherwise the focused conversation.
        public func effectiveIslandFallbackCascadeId(fallback: String) -> String {
            if effectiveFrontPhase == .waitingApproval {
                return effectiveFrontCascadeId(fallback: fallback)
            }
            if let focusCascadeId, !focusCascadeId.isEmpty {
                return focusCascadeId
            }
            return fallback
        }

        public func effectiveFocusWorkspaceName(fallback: String) -> String {
            if let value = focusWorkspaceName?.trimmingCharacters(in: .whitespacesAndNewlines),
               !value.isEmpty {
                return value
            }
            return fallback
        }

        public func effectiveFocusHostName(fallback: String) -> String {
            if let value = focusHostName?.trimmingCharacters(in: .whitespacesAndNewlines),
               !value.isEmpty {
                return value
            }
            return fallback
        }

        public var effectiveQueueCount: Int {
            max(1, queueCount ?? 1)
        }

        public var effectiveFocusIndex: Int {
            min(max(0, focusIndex ?? 0), max(0, effectiveQueueCount - 1))
        }

        public var shownAtEpochMs: Int64 {
            guard let shownAt else { return 0 }
            return Int64((shownAt.timeIntervalSince1970 * 1000.0).rounded())
        }

        public var effectiveRunningCount: Int {
            max(0, runningTaskCount ?? (phase == .running ? 1 : 0))
        }

        public var effectiveWaitingCount: Int {
            max(0, waitingTaskCount ?? (phase == .waitingApproval ? 1 : 0))
        }

        public var effectiveCompletedCount: Int {
            max(0, completedTaskCount ?? (phase == .completed ? 1 : 0))
        }

        public var effectiveUnreadCount: Int {
            max(0, unreadCount ?? ((phase == .unread || phase == .failed) ? 1 : 0))
        }

        /// `Unread`, `Failed`, `Completed`, and `Just read` are NEVER shown as stale / "Not live".
        public var canRenderStaleForFocus: Bool {
            isJustRead != true && phase != .completed && phase != .failed && phase != .unread
        }

        /// Compact & Minimal follow the front conversation; `Unread` and `Failed` are never stale.
        public var canRenderStaleForFront: Bool {
            isJustRead != true && effectiveFrontPhase != .completed && effectiveFrontPhase != .failed && effectiveFrontPhase != .unread
        }

        /// True when the focused card is waiting for a fresh answer after tapping `›` while Not live.
        /// `Unread`, `Failed`, `Completed`, and `Just read` never show `Syncing`.
        public var isSyncingFocus: Bool {
            processingAction == .next && canRenderStaleForFocus
        }

        /// True when Compact/Minimal should stay grey while a `›` refresh is in flight.
        public var isSyncingFront: Bool {
            processingAction == .next && canRenderStaleForFront
        }

        public var hasCompletedAndActiveBatch: Bool {
            effectiveCompletedCount > 0 && (effectiveRunningCount > 0 || effectiveWaitingCount > 0)
        }

        public var hasTaskPortfolioBreakdown: Bool {
            let total = effectiveWaitingCount + effectiveRunningCount + effectiveCompletedCount + effectiveUnreadCount
            return hasCompletedAndActiveBatch || total > 1
        }

        public var isGroupedMultiAgentLockScreen: Bool {
            (topAgents?.count ?? 0) >= 2
        }

        /// True when the focused agent has a finite planned step total (e.g. from `TaskBoundary`
        /// or explicit `stepIndex < stepTotal`); false during open-ended runs where only
        /// historical cumulative `stepCount` is known.
        public var hasDeterminateTotal: Bool {
            guard totalSteps > 0 else { return false }
            if phase == .running && currentStepIndex >= totalSteps && totalSteps > 12 {
                return false
            }
            return true
        }

        /// True when the front running conversation has a finite planned step total.
        public var hasFrontDeterminateTotal: Bool {
            let fCurrent = frontCurrentStepIndex ?? (phase == .running ? currentStepIndex : 0)
            let fTotal = frontTotalSteps ?? (phase == .running ? totalSteps : 0)
            guard fTotal > 0 else { return false }
            if effectiveFrontPhase == .running && fCurrent >= fTotal && fTotal > 12 {
                return false
            }
            return true
        }

        public var hasDeterminateProgress: Bool {
            phase == .completed || hasCompletedAndActiveBatch || hasDeterminateTotal
        }

        public var progressFraction: Double {
            guard totalSteps > 0 else { return 0 }
            return min(1.0, max(0.0, Double(currentStepIndex) / Double(totalSteps)))
        }

        /// Visual segment count for the expanded / Lock Screen progress bar (Board 141: 7 segments default, capped at 12).
        public var displaySegmentCount: Int {
            if hasCompletedAndActiveBatch {
                let batchTotal = effectiveCompletedCount + effectiveRunningCount + effectiveWaitingCount
                return min(max(2, batchTotal), 12)
            }
            if hasDeterminateTotal {
                return min(max(1, totalSteps), 12)
            }
            return 7
        }

        /// Number of completed (Ion Blue `#8EB4FF`) segments before the active segment.
        public var displayFilledSegments: Int {
            let count = displaySegmentCount
            if phase == .completed {
                return count
            }
            if hasCompletedAndActiveBatch {
                let batchTotal = max(1, effectiveCompletedCount + effectiveRunningCount + effectiveWaitingCount)
                if batchTotal <= 12 {
                    return min(count, effectiveCompletedCount)
                }
                let ratio = Double(effectiveCompletedCount) / Double(batchTotal)
                return min(count, max(1, Int((ratio * Double(count)).rounded())))
            }
            if hasDeterminateTotal {
                if totalSteps <= 12 {
                    return min(count, max(0, currentStepIndex))
                }
                return min(count, max(1, Int((progressFraction * Double(count)).rounded())))
            }
            return 0
        }

        /// Index of the currently active in-progress/waiting segment (`#F0F1F4` when running, `#F2B866` when waiting), or `nil` if completed/failed/unread.
        public var displayActiveSegmentIndex: Int? {
            guard phase == .running || phase == .waitingApproval else { return nil }
            let filled = displayFilledSegments
            guard filled < displaySegmentCount else { return max(0, displaySegmentCount - 1) }
            return filled
        }

        public var ringProgressFraction: Double {
            if phase == .completed {
                return 1.0
            }
            if hasCompletedAndActiveBatch {
                let batchTotal = max(1, effectiveCompletedCount + effectiveRunningCount + effectiveWaitingCount)
                return max(0.14, min(0.95, Double(effectiveCompletedCount) / Double(batchTotal)))
            }
            if hasDeterminateTotal {
                return max(0.08, progressFraction)
            }
            return 0.68
        }

        /// Strict `v2-ds-live-queue` compact trailing label (`<= 3` glyphs for 393-class `52.33pt` HIG budget).
        /// Always reflects the **front** of the queue (`effectiveFrontPhase`), never a flipped unread card.
        /// A number alone is always `min(9, effectiveQueueCount)`, live or not.
        /// Returns `nil` when the widget should render a dedicated glyph (amber terminal badge for waiting,
        /// emerald checkmark for done/just-allowed/just-read, coral dot for failed, subtle dot for indeterminate running).
        public func compactTrailingText(isChinese: Bool) -> String? {
            if isJustAllowed == true || isJustRead == true {
                return nil
            }
            switch effectiveFrontPhase {
            case .waitingApproval, .completed, .failed:
                return nil
            case .unread:
                return "\(min(9, max(1, effectiveUnreadCount)))"
            case .running:
                if hasFrontDeterminateTotal {
                    let fCurrent = frontCurrentStepIndex ?? currentStepIndex
                    let fTotal = frontTotalSteps ?? totalSteps
                    let candidate = "\(fCurrent)/\(fTotal)"
                    if candidate.count <= 3 {
                        return candidate
                    }
                    return "\(min(9, effectiveQueueCount))"
                }
                if effectiveQueueCount > 1 {
                    return "\(min(9, effectiveQueueCount))"
                }
                return nil
            }
        }

        /// Compact Dynamic Island trailing text taking staleness into account (kept <= 3 glyphs).
        /// When Not live with only one card, returns `nil` so the view draws nothing.
        public func effectiveCompactTrailingText(isChinese: Bool, isStale: Bool) -> String? {
            if isStale && canRenderStaleForFront {
                guard effectiveQueueCount > 1 else { return nil }
                return "\(min(9, effectiveQueueCount))"
            }
            return compactTrailingText(isChinese: isChinese)
        }

        /// Step fraction label shown on Expanded Running trailing line (`"4 of 7"` / `"4/7"` — steps done).
        public func expandedStepCounterLabel(isChinese: Bool) -> String? {
            guard hasDeterminateTotal else { return nil }
            let doneSteps = min(totalSteps, max(0, currentStepIndex))
            return isChinese ? "\(doneSteps)/\(totalSteps)" : "\(doneSteps) of \(totalSteps)"
        }

        /// Structured parts for the single-line `Not live` status (`"Not live · 4 of 7, 9m ago"` / `"未实时同步 · 9 分钟前 4/7"`).
        /// When `syncedAt` is nil (older activity payload), `syncedAt` is nil and `formatted(age:)` returns only `"Not live"` / `"未实时同步"`.
        public struct NotLiveLineParts: Sendable, Equatable {
            public let head: String
            public let beforeAge: String
            public let afterAge: String
            public let syncedAt: Date?

            public func formatted(age: String?) -> String {
                guard syncedAt != nil, let age, !age.isEmpty else { return head }
                return "\(head)\(beforeAge)\(age)\(afterAge)"
            }
        }

        /// Builds the single-line `Not live` parts from `PocketIonConversationState` (Not connected + last known state).
        public func notLiveLineParts(isChinese: Bool) -> NotLiveLineParts {
            let language: AppLanguage = isChinese ? .zhHans : .english
            let head = PocketIonConversationState.notConnected.word(language) ?? ""
            guard let syncedAt else {
                return NotLiveLineParts(head: head, beforeAge: "", afterAge: "", syncedAt: nil)
            }
            let lastKnown: String? = {
                switch phase {
                case .waitingApproval:
                    return PocketIonConversationState.needsYou.word(language)
                case .running:
                    return expandedStepCounterLabel(isChinese: isChinese)
                case .completed, .failed, .unread:
                    return nil
                }
            }()
            if isChinese {
                let afterAge: String
                if let lastKnown {
                    afterAge = phase == .running ? " \(lastKnown)" : lastKnown
                } else {
                    afterAge = ""
                }
                return NotLiveLineParts(head: head, beforeAge: " · ", afterAge: afterAge, syncedAt: syncedAt)
            } else {
                let beforeAge = lastKnown.map { " · \($0), " } ?? " · "
                return NotLiveLineParts(head: head, beforeAge: beforeAge, afterAge: " ago", syncedAt: syncedAt)
            }
        }

        /// Privacy-checked command text for Expanded Dynamic Island ONLY.
        /// Returns `nil` unless `showCommandInDynamicIsland == true` (Board 127 default OFF).
        public var dynamicIslandVisibleCommand: String? {
            guard showCommandInDynamicIsland == true else { return nil }
            let trimmed = pendingApprovalCommand?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            return trimmed.isEmpty ? nil : trimmed
        }

        /// Localizes generic fallback status subtitles while preserving real tool sentences verbatim.
        public func localizedToolAction(isChinese: Bool) -> String {
            let trimmed = activeToolAction.trimmingCharacters(in: .whitespacesAndNewlines)
            let lower = trimmed.lowercased()
            let language: AppLanguage = isChinese ? .zhHans : .english
            if trimmed.isEmpty || lower == "running" || lower == "working..." || lower == "in progress" {
                return phase == .running ? PocketIonWords.nowWorking(language) : phase.word(language)
            }
            if isChinese {
                switch lower {
                case "needs your confirmation", "waiting for approval", "waiting for your confirmation", "needs approval":
                    return Phase.waitingApproval.word(language)
                case "completed", "done":
                    return Phase.completed.word(language)
                case "failed", "error":
                    return Phase.failed.word(language)
                case "new reply":
                    return Phase.unread.word(language)
                case "idle":
                    return "空闲"
                default:
                    return trimmed
                }
            }
            return trimmed
        }

        /// Scannable portfolio header for Lock Screen multi-agent card (`v2-ds-live-queue` section 9):
        /// e.g. `"1 needs you · 1 running · 1 unread"` / `"1 项等你处理 · 1 项运行中 · 1 项未读"`.
        /// When stale (`Not live`), never counts what runs or waits: `"Not live · 2 unread"` or `"Not live"`.
        public func portfolioSummaryLabel(isChinese: Bool, isStale: Bool = false) -> String? {
            let language: AppLanguage = isChinese ? .zhHans : .english
            let hasStaleActiveWork = isStale && (canRenderStaleForFront || effectiveWaitingCount > 0 || effectiveRunningCount > 0)
            if hasStaleActiveWork {
                let notLive = PocketIonConversationState.notConnected.word(language) ?? ""
                if effectiveUnreadCount > 0 {
                    return "\(notLive) · \(PocketIonWords.unread(effectiveUnreadCount, language))"
                }
                return notLive
            }
            var parts: [String] = []
            if effectiveWaitingCount > 0 {
                parts.append(PocketIonWords.needYou(effectiveWaitingCount, language))
            }
            if effectiveRunningCount > 0 {
                parts.append(PocketIonWords.running(effectiveRunningCount, language))
            }
            if effectiveUnreadCount > 0 {
                parts.append(PocketIonWords.unread(effectiveUnreadCount, language))
            }
            if parts.isEmpty && effectiveCompletedCount > 0 {
                parts.append(PocketIonWords.finishedCount(effectiveCompletedCount, language))
            }
            let total = effectiveWaitingCount + effectiveRunningCount + effectiveUnreadCount + effectiveCompletedCount
            if total <= 1 && (topAgents?.count ?? 0) < 2 {
                return nil
            }
            return parts.isEmpty ? nil : parts.joined(separator: " · ")
        }

        /// True when a real `startedAt` timestamp is present and the activity is actively running/waiting (not stale).
        public func shouldShowLiveTimer(isStale: Bool) -> Bool {
            !isStale && startedAt != nil && (phase == .running || phase == .waitingApproval)
        }

        /// STRICTLY PRIVACY-SAFE Lock Screen & Watch Smart Stack subtitle.
        /// NEVER renders raw `pendingApprovalCommand` or reply text on the Lock Screen.
        public func lockScreenDetailSubtitle(
            hostName: String,
            isChinese: Bool,
            isStale: Bool = false,
            now: Date = Date()
        ) -> String {
            let language: AppLanguage = isChinese ? .zhHans : .english
            let computer = PocketIonComputerWords.label(hostName, language)
            if isJustRead == true {
                return isChinese ? "已读" : "Read"
            }
            if isStale && canRenderStaleForFocus {
                let parts = notLiveLineParts(isChinese: isChinese)
                let age: String? = parts.syncedAt.flatMap { syncedAt in
                    guard PocketIonTime.isKnown(syncedAt, now: now) else { return nil }
                    let seconds = max(0, Int(now.timeIntervalSince(syncedAt)))
                    if seconds < 60 {
                        return isChinese ? "\(seconds) 秒前" : "\(seconds)s"
                    }
                    return PocketIonTime.ago(syncedAt, now: now, style: .row, language)
                }
                return parts.formatted(age: age)
            }
            switch tapStatus(isChinese: isChinese) {
            case .sending(let label), .failed(let label), .confirmed(let label): return label
            case nil: break
            }
            switch phase {
            case .waitingApproval:
                if hasPendingCommandApproval == true || pendingApprovalCommand != nil {
                    return isChinese ? "运行命令？\n解锁以查看" : "Run a command?\nUnlock to see it"
                }
                return phase.word(language) + language.t("\nUnlock to see it", "\n解锁以查看")
            case .unread, .failed:
                return phase.word(language)
            case .completed:
                return "\(computer) · \(phase.word(language))"
            case .running:
                if hasDeterminateTotal {
                    let stepLabel = isChinese
                        ? "已完成 \(currentStepIndex)/\(totalSteps)"
                        : "\(currentStepIndex) of \(totalSteps) done"
                    return "\(computer) · \(stepLabel)"
                }
                return "\(computer) · \(localizedToolAction(isChinese: isChinese))"
            }
        }

        /// Deterministic immediate Live Activity state transition after the user taps Allow, Deny,
        /// Stop, or Mark read directly inside Dynamic Island / Lock Screen / Watch Smart Stack.
        public func applyingUserAction(
            _ action: UserActionKind,
            isChinese: Bool,
            rpcSucceeded: Bool
        ) -> ContentState {
            var next = self
            let currentWaiting = effectiveWaitingCount
            let currentRunning = effectiveRunningCount
            next.actionFeedbackIsError = !rpcSucceeded
            next.processingAction = nil

            switch action {
            case .approve:
                let remainingWaiting = max(0, currentWaiting - 1)
                let nextRunning = currentRunning + 1
                next.waitingTaskCount = remainingWaiting
                next.runningTaskCount = nextRunning
                next.pendingApprovalCommand = nil
                next.pendingApprovalStepIndex = nil
                next.pendingApprovalRequestId = nil
                next.hasPendingCommandApproval = false
                next.isJustAllowed = rpcSucceeded
                next.isJustRead = false
                next.statusRaw = "CORTEX_STEP_STATUS_IN_PROGRESS"
                let label = rpcSucceeded
                    ? action.confirmationLabel(isChinese: isChinese)
                    : (isChinese ? "批准已排队 · 打开应用同步" : "Approval queued · Open the app to sync")
                next.actionFeedback = label
                next.activeToolAction = label

            case .deny:
                let remainingWaiting = max(0, currentWaiting - 1)
                next.waitingTaskCount = remainingWaiting
                next.pendingApprovalCommand = nil
                next.pendingApprovalStepIndex = nil
                next.pendingApprovalRequestId = nil
                next.hasPendingCommandApproval = false
                next.isJustAllowed = false
                next.isJustRead = false
                if currentRunning > 0 {
                    next.statusRaw = "CORTEX_STEP_STATUS_IN_PROGRESS"
                } else {
                    next.statusRaw = "CORTEX_STEP_STATUS_DONE"
                    next.startedAt = nil
                }
                let label = rpcSucceeded
                    ? action.confirmationLabel(isChinese: isChinese)
                    : (isChinese ? "拒绝已排队 · 打开应用同步" : "Deny queued · Open the app to sync")
                next.actionFeedback = label
                next.activeToolAction = label

            case .stop:
                let remainingRunning = max(0, currentRunning - 1)
                next.runningTaskCount = remainingRunning
                next.pendingApprovalCommand = nil
                next.pendingApprovalStepIndex = nil
                next.pendingApprovalRequestId = nil
                next.hasPendingCommandApproval = false
                next.isJustAllowed = false
                next.isJustRead = false
                if remainingRunning == 0 && currentWaiting == 0 {
                    next.statusRaw = "CORTEX_STEP_STATUS_DONE"
                    next.startedAt = nil
                }
                let label = rpcSucceeded
                    ? action.confirmationLabel(isChinese: isChinese)
                    : (isChinese ? "停止已排队 · 打开应用同步" : "Stop queued · Open the app to sync")
                next.actionFeedback = label
                next.activeToolAction = label

            case .markRead:
                next.isJustRead = true
                next.isJustAllowed = false
                next.actionFeedback = action.confirmationLabel(isChinese: isChinese)
                next.actionFeedbackIsError = false

            case .next:
                break
            }
            return next
        }

        /// nil when nobody knows when the run began. The card then shows no clock.
        public var formattedElapsed: String? {
            elapsedSeconds > 0 ? PocketIonTime.clock(elapsedSeconds) : nil
        }

        /// Whether both states look the same on screen, so that an unchanged poll sends no update. Clocks
        /// that count up by themselves and `syncedAt` are left out; one that is drawn as text still needs its updates.
        public func semanticBroadcastEquals(_ other: ContentState) -> Bool {
            withoutRunningClocks == other.withoutRunningClocks
        }

        private var withoutRunningClocks: ContentState {
            var copy = self
            copy.shownAt = nil
            copy.syncedAt = nil
            if copy.startedAt != nil { copy.elapsedSeconds = 0 }
            copy.topAgents = copy.topAgents?.map { item in
                var row = item
                row.shownAt = nil
                if row.phase == .running, row.startedAt != nil { row.trailingLabel = "" }
                return row
            }
            return copy
        }

        /// Ensures the serialized JSON payload stays strictly under ActivityKit's 4 KB limit.
        public func trimmedForActivityKitPayload(
            maxBytes: Int = ContentState.maxPayloadBytes
        ) -> ContentState {
            let encoder = JSONEncoder()
            if let data = try? encoder.encode(self), data.count < maxBytes {
                return self
            }

            var trimmed = self
            trimmed.focusTitle = trimmed.focusTitle.map { Self.truncate($0, maxLength: 64) }
            trimmed.focusWorkspaceName = trimmed.focusWorkspaceName.map { Self.truncate($0, maxLength: 40) }
            trimmed.focusHostName = trimmed.focusHostName.map { Self.truncate($0, maxLength: 40) }
            trimmed.activeToolAction = Self.truncate(trimmed.activeToolAction, maxLength: 80)
            trimmed.pendingApprovalCommand = trimmed.pendingApprovalCommand.map { Self.truncate($0, maxLength: 96) }
            trimmed.actionFeedback = trimmed.actionFeedback.map { Self.truncate($0, maxLength: 64) }
            if let agents = trimmed.topAgents {
                trimmed.topAgents = Array(agents.prefix(3)).map { agent in
                    var copy = agent
                    copy.title = Self.truncate(copy.title, maxLength: 52)
                    copy.subtitle = Self.truncate(copy.subtitle, maxLength: 56)
                    copy.trailingLabel = Self.truncate(copy.trailingLabel, maxLength: 20)
                    copy.hostName = copy.hostName.map { Self.truncate($0, maxLength: 32) }
                    return copy
                }
            }
            if let data = try? encoder.encode(trimmed), data.count < maxBytes {
                return trimmed
            }

            // Second pass: drop optional command & trim multi-agent list progressively.
            trimmed.pendingApprovalCommand = nil
            if trimmed.actionFeedbackIsError != true { trimmed.actionFeedback = nil }
            if var agents = trimmed.topAgents {
                while agents.count > 0 {
                    agents.removeLast()
                    trimmed.topAgents = agents.isEmpty ? nil : agents
                    if let data = try? encoder.encode(trimmed), data.count < maxBytes {
                        return trimmed
                    }
                }
            }
            trimmed.activeToolAction = Self.truncate(trimmed.activeToolAction, maxLength: 32)
            trimmed.focusTitle = trimmed.focusTitle.map { Self.truncate($0, maxLength: 32) }
            return trimmed
        }

        private static func truncate(_ value: String, maxLength: Int) -> String {
            guard value.count > maxLength, maxLength > 1 else { return value }
            return String(value.prefix(maxLength - 1)) + "…"
        }
    }

    public var cascadeId: String
    public var cascadeTitle: String
    public var hostName: String
    public var workspaceName: String
    public var branchName: String

    public init(
        cascadeId: String,
        cascadeTitle: String,
        hostName: String,
        workspaceName: String,
        branchName: String
    ) {
        self.cascadeId = cascadeId
        self.cascadeTitle = cascadeTitle
        self.hostName = hostName
        self.workspaceName = workspaceName
        self.branchName = branchName
    }
}
