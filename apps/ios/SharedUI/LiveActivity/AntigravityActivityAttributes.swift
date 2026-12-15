import Foundation
#if canImport(ActivityKit)
import ActivityKit
#endif
import AntigravityData

// MARK: - Shared App Group Live Activity Preferences (Board 127 & Board 141)

/// Cross-process preferences mirror between Settings (`ios-settings-auto`),
/// `LiveActivityCoordinator`, and `PocketIonLiveActivity` WidgetKit extension.
/// Uses the shared App Group `UserDefaults` suite with `UserDefaults.standard` fallback.
public enum PocketIonLiveActivityPreferences {
    public static let liveActivitiesEnabledKey = "pocketion.live_activities.enabled.v1"
    public static let showCommandInIslandKey = "pocketion.live_activities.show_command_in_island.v1"

    public static func isLiveActivitiesEnabled(
        suiteName: String = SharedAppGroupBridge.appGroupSuiteName
    ) -> Bool {
        if let suiteDefaults = UserDefaults(suiteName: suiteName),
           suiteDefaults.object(forKey: liveActivitiesEnabledKey) != nil {
            return suiteDefaults.bool(forKey: liveActivitiesEnabledKey)
        }
        if UserDefaults.standard.object(forKey: liveActivitiesEnabledKey) != nil {
            return UserDefaults.standard.bool(forKey: liveActivitiesEnabledKey)
        }
        return true
    }

    public static func setLiveActivitiesEnabled(
        _ enabled: Bool,
        suiteName: String = SharedAppGroupBridge.appGroupSuiteName
    ) {
        if let suiteDefaults = UserDefaults(suiteName: suiteName) {
            suiteDefaults.set(enabled, forKey: liveActivitiesEnabledKey)
        }
        UserDefaults.standard.set(enabled, forKey: liveActivitiesEnabledKey)
    }

    public static func showCommandInDynamicIsland(
        suiteName: String = SharedAppGroupBridge.appGroupSuiteName
    ) -> Bool {
        if let suiteDefaults = UserDefaults(suiteName: suiteName),
           suiteDefaults.object(forKey: showCommandInIslandKey) != nil {
            return suiteDefaults.bool(forKey: showCommandInIslandKey)
        }
        if UserDefaults.standard.object(forKey: showCommandInIslandKey) != nil {
            return UserDefaults.standard.bool(forKey: showCommandInIslandKey)
        }
        return false
    }

    public static func setShowCommandInDynamicIsland(
        _ enabled: Bool,
        suiteName: String = SharedAppGroupBridge.appGroupSuiteName
    ) {
        if let suiteDefaults = UserDefaults(suiteName: suiteName) {
            suiteDefaults.set(enabled, forKey: showCommandInIslandKey)
        }
        UserDefaults.standard.set(enabled, forKey: showCommandInIslandKey)
    }
}

// MARK: - ActivityKit Live Activity Attributes (Board 141 & Board 156)

/// Shared ActivityKit payload for Dynamic Island (`Compact`, `Minimal`, `Expanded`),
/// Lock Screen Single/Multi-Agent Banner, and Apple Watch Smart Stack (`Board 141` / `Board 156`).
public struct AntigravityActivityAttributes: Codable, Sendable, Hashable {
    public enum Phase: String, Codable, Sendable, Hashable {
        case running
        case waitingApproval
        case completed
        case failed
    }

    public enum UserActionKind: String, Codable, Sendable, Hashable {
        case approve
        case deny
        case stop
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

        public init(
            id: String,
            title: String,
            subtitle: String,
            phase: Phase,
            trailingLabel: String,
            currentStepIndex: Int? = nil,
            totalSteps: Int? = nil,
            isCloud: Bool? = nil,
            hostName: String? = nil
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
        }
    }

    public struct ContentState: Codable, Sendable, Hashable {
        public var statusRaw: String
        public var currentStepIndex: Int
        public var totalSteps: Int
        public var activeToolAction: String
        public var pendingApprovalCommand: String?
        public var pendingApprovalStepIndex: Int?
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
        /// Up to 2 urgency-sorted agents for the grouped Lock Screen card (Board 141).
        public var topAgents: [AgentSummaryItem]?
        /// Privacy gate synced from Board 127 (`Show command in Dynamic Island`, default `false`).
        /// Lock Screen NEVER shows raw commands regardless of this setting.
        public var showCommandInDynamicIsland: Bool?
        /// True when the pending approval is a shell command (used for privacy-safe Lock Screen copy even when command text is stripped).
        public var hasPendingCommandApproval: Bool?
        /// Transient 4-second checkmark state immediately following an `Allow` action (Board 156).
        public var isJustAllowed: Bool?

        public init(
            statusRaw: String,
            currentStepIndex: Int,
            totalSteps: Int,
            activeToolAction: String,
            pendingApprovalCommand: String? = nil,
            pendingApprovalStepIndex: Int? = nil,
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
            isJustAllowed: Bool? = nil
        ) {
            self.statusRaw = statusRaw
            self.currentStepIndex = currentStepIndex
            self.totalSteps = totalSteps
            self.activeToolAction = activeToolAction
            self.pendingApprovalCommand = pendingApprovalCommand
            self.pendingApprovalStepIndex = pendingApprovalStepIndex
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
        }

        public var phase: Phase {
            let lower = statusRaw.lowercased()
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

        public var effectiveRunningCount: Int {
            max(0, runningTaskCount ?? (phase == .running ? 1 : 0))
        }

        public var effectiveWaitingCount: Int {
            max(0, waitingTaskCount ?? (phase == .waitingApproval ? 1 : 0))
        }

        public var effectiveCompletedCount: Int {
            max(0, completedTaskCount ?? (phase == .completed ? 1 : 0))
        }

        public var effectiveStaleTaskCount: Int {
            max(1, effectiveWaitingCount + effectiveRunningCount)
        }

        public var hasCompletedAndActiveBatch: Bool {
            effectiveCompletedCount > 0 && (effectiveRunningCount > 0 || effectiveWaitingCount > 0)
        }

        public var hasTaskPortfolioBreakdown: Bool {
            let total = effectiveWaitingCount + effectiveRunningCount + effectiveCompletedCount
            return hasCompletedAndActiveBatch || total > 1
        }

        public var isGroupedMultiAgentLockScreen: Bool {
            (topAgents?.count ?? 0) >= 2
        }

        /// True when the agent has a finite planned step total (e.g. from `TaskBoundary`
        /// or explicit `stepIndex < stepTotal`); false during open-ended runs where only
        /// historical cumulative `stepCount` is known.
        public var hasDeterminateTotal: Bool {
            guard totalSteps > 0 else { return false }
            if phase == .running && currentStepIndex >= totalSteps && totalSteps > 12 {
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

        /// Index of the currently active in-progress/waiting segment (`#F0F1F4` when running, `#F2B866` when waiting), or `nil` if completed/failed.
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

        /// Strict Board 141 compact trailing label (`<= 3` glyphs for 393-class `52.33pt` HIG budget).
        /// Returns `nil` when the widget should render a dedicated glyph (amber terminal badge for waiting,
        /// emerald checkmark for done/just-allowed, coral dot for failed).
        public func compactTrailingText(isChinese: Bool) -> String? {
            if isJustAllowed == true {
                return nil
            }
            switch phase {
            case .waitingApproval, .completed, .failed:
                return nil
            case .running:
                if hasCompletedAndActiveBatch {
                    let batchTotal = effectiveCompletedCount + effectiveRunningCount
                    return "\(effectiveCompletedCount)/\(batchTotal)"
                }
                if hasDeterminateTotal {
                    return "\(currentStepIndex)/\(totalSteps)"
                }
                if effectiveRunningCount > 1 {
                    return "\(effectiveRunningCount)"
                }
                return nil
            }
        }

        /// Compact Dynamic Island trailing text taking staleness into account (kept <= 3 glyphs).
        public func effectiveCompactTrailingText(isChinese: Bool, isStale: Bool) -> String? {
            if isStale && phase != .completed && phase != .failed {
                let count = effectiveStaleTaskCount
                return "\(count)"
            }
            return compactTrailingText(isChinese: isChinese)
        }

        /// Step fraction label shown on Expanded Running trailing line (`"5 of 7"` / `"第 5/7 步"`).
        public func expandedStepCounterLabel(isChinese: Bool) -> String? {
            guard hasDeterminateTotal else { return nil }
            let activeStep = min(totalSteps, max(1, currentStepIndex + (phase == .running && currentStepIndex < totalSteps ? 1 : 0)))
            return isChinese ? "\(activeStep)/\(totalSteps)" : "\(activeStep) of \(totalSteps)"
        }

        /// Privacy-checked command text for Expanded Dynamic Island ONLY.
        /// Returns `nil` unless `showCommandInDynamicIsland == true` (Board 127 default OFF).
        public var dynamicIslandVisibleCommand: String? {
            guard showCommandInDynamicIsland == true else { return nil }
            let trimmed = pendingApprovalCommand?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            return trimmed.isEmpty ? nil : trimmed
        }

        /// Localizes generic fallback status subtitles while preserving real tool commands verbatim.
        public func localizedToolAction(isChinese: Bool) -> String {
            let trimmed = activeToolAction.trimmingCharacters(in: .whitespacesAndNewlines)
            let lower = trimmed.lowercased()
            if trimmed.isEmpty || lower == "running" || lower == "working..." || lower == "in progress" {
                switch phase {
                case .waitingApproval:
                    return isChinese ? "等待你的确认" : "Waiting for approval"
                case .completed:
                    return isChinese ? "任务已完成" : "Done"
                case .failed:
                    return isChinese ? "运行失败" : "Failed"
                case .running:
                    return isChinese ? "任务执行中..." : "Working..."
                }
            }
            if isChinese {
                switch lower {
                case "needs your confirmation", "waiting for approval", "waiting for your confirmation":
                    return "等待你的确认"
                case "completed", "done":
                    return "任务已完成"
                case "failed", "error":
                    return "运行失败"
                case "idle":
                    return "空闲"
                default:
                    return trimmed
                }
            }
            return trimmed
        }

        /// Scannable portfolio header for Lock Screen multi-agent card (`PocketIon · 2 running · 1 needs you`).
        public func portfolioSummaryLabel(isChinese: Bool) -> String? {
            var parts: [String] = []
            let activeTotal = effectiveRunningCount + effectiveWaitingCount
            if activeTotal > 0 {
                parts.append(isChinese ? "\(activeTotal) 运行中" : "\(activeTotal) running")
            }
            if effectiveWaitingCount > 0 {
                parts.append(isChinese ? "\(effectiveWaitingCount) 等你处理" : "\(effectiveWaitingCount) needs you")
            }
            if effectiveCompletedCount > 0 && activeTotal == 0 {
                parts.append(isChinese ? "\(effectiveCompletedCount) 已完成" : "\(effectiveCompletedCount) done")
            }
            let total = effectiveWaitingCount + effectiveRunningCount + effectiveCompletedCount
            if total <= 1 && effectiveCompletedCount == 0 {
                return nil
            }
            return parts.isEmpty ? nil : parts.joined(separator: " · ")
        }

        public func expandedProgressSubtitle(isChinese: Bool) -> String {
            if let portfolio = portfolioSummaryLabel(isChinese: isChinese) {
                return portfolio
            }
            if hasDeterminateTotal {
                return isChinese
                    ? "已完成 \(currentStepIndex)/\(totalSteps)"
                    : "\(currentStepIndex) of \(totalSteps) done"
            }
            switch phase {
            case .waitingApproval:
                return isChinese ? "需要你确认" : "needs approval"
            case .completed:
                return isChinese ? "已完成" : "done"
            case .failed:
                return isChinese ? "运行失败" : "failed"
            case .running:
                return isChinese ? "进行中" : "running"
            }
        }

        /// True when a real `startedAt` timestamp is present and the activity is actively running/waiting (not stale).
        public func shouldShowLiveTimer(isStale: Bool) -> Bool {
            !isStale && startedAt != nil && (phase == .running || phase == .waitingApproval)
        }

        /// STRICTLY PRIVACY-SAFE Lock Screen & Watch Smart Stack subtitle (Board 141 & Board 143).
        /// NEVER renders raw `pendingApprovalCommand` text on the Lock Screen.
        public func lockScreenDetailSubtitle(
            hostName: String,
            isChinese: Bool,
            isStale: Bool = false
        ) -> String {
            if isStale && phase != .completed && phase != .failed {
                return isChinese ? "后台未实时同步 · 点击查看" : "Not live in background · Tap to check"
            }
            if let feedback = actionFeedback?.trimmingCharacters(in: .whitespacesAndNewlines), !feedback.isEmpty {
                return feedback
            }
            switch phase {
            case .waitingApproval:
                if hasPendingCommandApproval == true || pendingApprovalCommand != nil {
                    return isChinese ? "执行命令？\n解锁以查看" : "Run a command?\nUnlock to see it"
                }
                return isChinese ? "需要你的确认\n解锁以查看" : "Needs your approval\nUnlock to see it"
            case .completed:
                return isChinese ? "\(hostName) · 已完成" : "\(hostName) · Done"
            case .failed:
                return isChinese ? "\(hostName) · 运行失败" : "\(hostName) · Failed"
            case .running:
                if hasDeterminateTotal {
                    let stepLabel = isChinese
                        ? "已完成 \(currentStepIndex)/\(totalSteps)"
                        : "\(currentStepIndex) of \(totalSteps) done"
                    return "\(hostName) · \(stepLabel)"
                }
                return "\(hostName) · \(localizedToolAction(isChinese: isChinese))"
            }
        }

        /// Deterministic immediate Live Activity state transition after the user taps Allow, Deny,
        /// or Stop directly inside Dynamic Island / Lock Screen / Watch Smart Stack.
        public func applyingUserAction(
            _ action: UserActionKind,
            isChinese: Bool,
            rpcSucceeded: Bool,
            now: Date = Date()
        ) -> ContentState {
            var next = self
            let currentWaiting = effectiveWaitingCount
            let currentRunning = effectiveRunningCount
            next.actionFeedbackIsError = !rpcSucceeded

            switch action {
            case .approve:
                let remainingWaiting = max(0, currentWaiting - 1)
                let nextRunning = currentRunning + 1
                next.waitingTaskCount = remainingWaiting
                next.runningTaskCount = nextRunning
                next.pendingApprovalCommand = nil
                next.pendingApprovalStepIndex = nil
                next.hasPendingCommandApproval = false
                next.isJustAllowed = rpcSucceeded
                next.statusRaw = "CORTEX_STEP_STATUS_IN_PROGRESS"
                next.startedAt = next.startedAt ?? now
                let label = rpcSucceeded
                    ? (isChinese ? "已允许" : "Allowed")
                    : (isChinese ? "已排队确认 · 打开 App 同步" : "Approval queued · Open app to sync")
                next.actionFeedback = label
                next.activeToolAction = label

            case .deny:
                let remainingWaiting = max(0, currentWaiting - 1)
                next.waitingTaskCount = remainingWaiting
                next.pendingApprovalCommand = nil
                next.pendingApprovalStepIndex = nil
                next.hasPendingCommandApproval = false
                next.isJustAllowed = false
                if currentRunning > 0 {
                    next.statusRaw = "CORTEX_STEP_STATUS_IN_PROGRESS"
                } else {
                    next.statusRaw = "CORTEX_STEP_STATUS_DONE"
                    next.startedAt = nil
                }
                let label = rpcSucceeded
                    ? (isChinese ? "已拒绝" : "Denied")
                    : (isChinese ? "已排队拒绝 · 打开 App 同步" : "Deny queued · Open app to sync")
                next.actionFeedback = label
                next.activeToolAction = label

            case .stop:
                let remainingRunning = max(0, currentRunning - 1)
                next.runningTaskCount = remainingRunning
                next.pendingApprovalCommand = nil
                next.pendingApprovalStepIndex = nil
                next.hasPendingCommandApproval = false
                next.isJustAllowed = false
                if remainingRunning == 0 && currentWaiting == 0 {
                    next.statusRaw = "CORTEX_STEP_STATUS_DONE"
                    next.startedAt = nil
                }
                let label = rpcSucceeded
                    ? (isChinese ? "已停止" : "Stopped")
                    : (isChinese ? "已排队停止 · 打开 App 同步" : "Stop queued · Open app to sync")
                next.actionFeedback = label
                next.activeToolAction = label
            }
            return next
        }

        public var formattedElapsed: String {
            let mins = max(0, elapsedSeconds) / 60
            let secs = max(0, elapsedSeconds) % 60
            return String(format: "%d:%02d", mins, secs)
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

#if canImport(ActivityKit)
extension AntigravityActivityAttributes: ActivityAttributes {}
#endif

// MARK: - iOS Home Screen / Lock Screen Widget & Share Destination Snapshot (Board 143 & v2-ios-share)

/// Privacy-safe conversation summary persisted for iOS WidgetKit (`.systemSmall`, `.systemMedium`,
/// `.accessoryCircular`, `.accessoryRectangular`, `.accessoryInline`).
/// NEVER stores raw shell commands or credentials.
public struct PocketIonWidgetConversationItem: Codable, Sendable, Hashable, Identifiable {
    public var id: String
    public var title: String
    public var shortTitle: String
    public var phase: AntigravityActivityAttributes.Phase
    public var currentStepIndex: Int
    public var totalSteps: Int
    public var isCloud: Bool
    public var hostName: String
    public var workspaceName: String
    public var updatedAt: Date

    public init(
        id: String,
        title: String,
        shortTitle: String? = nil,
        phase: AntigravityActivityAttributes.Phase,
        currentStepIndex: Int,
        totalSteps: Int,
        isCloud: Bool,
        hostName: String,
        workspaceName: String,
        updatedAt: Date = Date()
    ) {
        self.id = id
        self.title = title
        self.shortTitle = shortTitle ?? title
        self.phase = phase
        self.currentStepIndex = currentStepIndex
        self.totalSteps = totalSteps
        self.isCloud = isCloud
        self.hostName = hostName
        self.workspaceName = workspaceName
        self.updatedAt = updatedAt
    }

    public var stepFractionText: String? {
        guard totalSteps > 0 else { return nil }
        return "\(min(currentStepIndex, totalSteps))/\(totalSteps)"
    }
}

/// Cached destination project/host option for `PocketIonShare` Extension (`v2-ios-share.png`).
public struct PocketIonShareDestination: Codable, Sendable, Hashable, Identifiable {
    public var id: String
    public var workspaceName: String
    public var hostName: String
    public var isCloud: Bool

    public init(
        id: String,
        workspaceName: String,
        hostName: String,
        isCloud: Bool = false
    ) {
        self.id = id
        self.workspaceName = workspaceName
        self.hostName = hostName
        self.isCloud = isCloud
    }
}

/// Credential-free snapshot shared between the main `PocketIon` app, `PocketIonLiveActivity` widgets,
/// and `PocketIonShare` extension via the App Group container.
public struct PocketIonWidgetSnapshot: Codable, Sendable, Hashable {
    public var generatedAt: Date
    public var activeHostName: String
    public var isHostOnline: Bool
    public var hostOfflineSince: Date?
    public var runningCount: Int
    public var waitingCount: Int
    public var items: [PocketIonWidgetConversationItem]
    public var destinations: [PocketIonShareDestination]
    public var preferredLanguageCode: String?

    public init(
        generatedAt: Date = Date(),
        activeHostName: String,
        isHostOnline: Bool,
        hostOfflineSince: Date? = nil,
        runningCount: Int,
        waitingCount: Int,
        items: [PocketIonWidgetConversationItem],
        destinations: [PocketIonShareDestination] = [],
        preferredLanguageCode: String? = nil
    ) {
        self.generatedAt = generatedAt
        self.activeHostName = activeHostName
        self.isHostOnline = isHostOnline
        self.hostOfflineSince = hostOfflineSince
        self.runningCount = runningCount
        self.waitingCount = waitingCount
        self.items = items
        self.destinations = destinations
        self.preferredLanguageCode = preferredLanguageCode
    }

    public static var samplePreview: PocketIonWidgetSnapshot {
        let now = Date()
        return PocketIonWidgetSnapshot(
            generatedAt: now,
            activeHostName: "MacBook Pro",
            isHostOnline: true,
            hostOfflineSince: nil,
            runningCount: 2,
            waitingCount: 1,
            items: [
                PocketIonWidgetConversationItem(
                    id: "cas-rate-limiter",
                    title: "Add rate limiter",
                    shortTitle: "Rate limiter",
                    phase: .waitingApproval,
                    currentStepIndex: 4,
                    totalSteps: 7,
                    isCloud: false,
                    hostName: "MacBook Pro",
                    workspaceName: "ledger-svc",
                    updatedAt: now
                ),
                PocketIonWidgetConversationItem(
                    id: "cas-dark-settings",
                    title: "Dark mode for settings",
                    shortTitle: "Dark settings",
                    phase: .running,
                    currentStepIndex: 2,
                    totalSteps: 5,
                    isCloud: true,
                    hostName: "Cloud",
                    workspaceName: "pocketion",
                    updatedAt: now.addingTimeInterval(-120)
                ),
                PocketIonWidgetConversationItem(
                    id: "cas-flaky-test",
                    title: "Fix flaky test",
                    shortTitle: "Flaky test",
                    phase: .completed,
                    currentStepIndex: 5,
                    totalSteps: 5,
                    isCloud: false,
                    hostName: "MacBook Pro",
                    workspaceName: "ledger-svc",
                    updatedAt: now.addingTimeInterval(-360)
                )
            ],
            destinations: [
                PocketIonShareDestination(id: "dest-ledger", workspaceName: "ledger-svc", hostName: "MacBook Pro", isCloud: false)
            ],
            preferredLanguageCode: nil
        )
    }
}

/// Synchronous, credential-free snapshot store bridging `PocketIon`, `PocketIonAgentsWidget`,
/// and `PocketIonShare`. Extension-safe, zero credentials, `< 8 KB` payload.
public enum PocketIonWidgetSnapshotStore {
    public static let snapshotKey = "pocketion.ios.widget_snapshot.v2"

    public static func save(
        _ snapshot: PocketIonWidgetSnapshot,
        suiteName: String = SharedAppGroupBridge.appGroupSuiteName
    ) {
        guard let data = try? JSONEncoder().encode(snapshot) else { return }
        if let groupURL = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: suiteName) {
            let fileURL = groupURL.appendingPathComponent("\(snapshotKey).json")
            try? data.write(to: fileURL, options: .atomic)
        }
        if let suiteDefaults = UserDefaults(suiteName: suiteName) {
            suiteDefaults.set(data, forKey: snapshotKey)
        }
        UserDefaults.standard.set(data, forKey: snapshotKey)
    }

    public static func load(
        suiteName: String = SharedAppGroupBridge.appGroupSuiteName
    ) -> PocketIonWidgetSnapshot? {
        if let groupURL = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: suiteName) {
            let fileURL = groupURL.appendingPathComponent("\(snapshotKey).json")
            if let data = try? Data(contentsOf: fileURL),
               let decoded = try? JSONDecoder().decode(PocketIonWidgetSnapshot.self, from: data) {
                return decoded
            }
        }
        if let suiteDefaults = UserDefaults(suiteName: suiteName),
           let data = suiteDefaults.data(forKey: snapshotKey),
           let decoded = try? JSONDecoder().decode(PocketIonWidgetSnapshot.self, from: data) {
            return decoded
        }
        if let data = UserDefaults.standard.data(forKey: snapshotKey),
           let decoded = try? JSONDecoder().decode(PocketIonWidgetSnapshot.self, from: data) {
            return decoded
        }
        return nil
    }
}
