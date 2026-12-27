import Foundation

/// Persisted lifecycle state for the Live Queue Live Activity (30-minute unread-only expiry
/// and swipe-dismissal / expiry suppression across app restarts and `BGAppRefreshTask` wakes).
public struct LiveQueueActivityLifecycleState: Codable, Sendable, Equatable, Hashable {
    /// Deadline after which an unread/failed-only Live Activity must end automatically.
    public var unreadExpiryAt: Date?
    /// Fingerprints (`cascadeId -> "GROUP:updatedAtEpochMs"`) of conversations suppressed
    /// after user swipe dismissal or 30-minute expiry.
    public var suppressedItemFingerprints: [String: String]

    public init(
        unreadExpiryAt: Date? = nil,
        suppressedItemFingerprints: [String: String] = [:]
    ) {
        self.unreadExpiryAt = unreadExpiryAt
        self.suppressedItemFingerprints = suppressedItemFingerprints
    }

    private enum CodingKeys: String, CodingKey {
        case unreadExpiryAt
        case suppressedItemFingerprints
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.unreadExpiryAt = try? c.decodeIfPresent(Date.self, forKey: .unreadExpiryAt)
        self.suppressedItemFingerprints = (try? c.decodeIfPresent([String: String].self, forKey: .suppressedItemFingerprints)) ?? [:]
    }
}

/// Decision produced by `LiveQueueActivityPolicy.reconcile` for `LiveActivityCoordinator`.
public enum LiveQueueActivityDecision: Sendable, Equatable {
    /// Queue has no eligible items; end any active Live Activity.
    case endEmpty(updatedLifecycle: LiveQueueActivityLifecycleState)
    /// Only unread/failed items remained and the 30-minute window elapsed; end and suppress.
    case endExpired(updatedLifecycle: LiveQueueActivityLifecycleState)
    /// Current queue matches the previously dismissed/expired set with no new arrivals; stay ended.
    case suppressed(updatedLifecycle: LiveQueueActivityLifecycleState)
    /// Start or update the Live Activity. `unreadExpiryAt` is non-nil only when all items are unread/failed.
    case show(
        updatedLifecycle: LiveQueueActivityLifecycleState,
        unreadExpiryAt: Date?,
        needsBackgroundExpiryRefresh: Bool
    )
}

/// Pure lifecycle policy for the unified Live Queue Live Activity:
/// - Backgrounding with anything in `LiveQueue` (including only `unread`/`failed`) starts the activity.
/// - Only-unread/failed activities expire after 30 minutes (`unreadOnlyExpiryInterval`), persisted across wakes.
/// - User swipe dismissal or 30-minute expiry suppresses the exact same conversation set + timestamps
///   until a new ask, new run, or newly unread/failed conversation arrives.
public enum LiveQueueActivityPolicy {
    /// Background App Refresh task identifier registered in `project.yml` and `Info.plist`.
    public static let bgRefreshTaskIdentifier = "com.thousandtimes.pocketion.live-queue-expiry"

    /// 30-minute expiry window when only `unread` / `failed` items remain in the queue.
    public static let unreadOnlyExpiryInterval: TimeInterval = 30 * 60

    /// Delay after tapping "Mark read" before switching to the next card in the queue.
    public static let markReadNextCardDelay: TimeInterval = 0.4

    /// Delay after tapping "Mark read" on the last card in the queue before ending the activity.
    public static let markReadLastItemEndDelay: TimeInterval = 1.0

    public static func fingerprint(for item: LiveQueueItem) -> String {
        let epochMs = Int64((item.updatedAt.timeIntervalSince1970 * 1000.0).rounded())
        return "\(item.group.rawValue):\(epochMs)"
    }

    public static func fingerprints(for items: [LiveQueueItem]) -> [String: String] {
        var result: [String: String] = [:]
        result.reserveCapacity(items.count)
        for item in items {
            result[item.cascadeId] = fingerprint(for: item)
        }
        return result
    }

    public static func hasOnlyUnreadOrFailed(_ items: [LiveQueueItem]) -> Bool {
        !items.isEmpty && items.allSatisfy { $0.group == .unread || $0.group == .failed }
    }

    public static func hasActiveItems(_ items: [LiveQueueItem]) -> Bool {
        items.contains { $0.group == .needsYou || $0.group == .running }
    }

    /// True when every item currently in `items` was already suppressed with the exact same group and timestamp.
    public static func isSuppressed(
        items: [LiveQueueItem],
        lifecycle: LiveQueueActivityLifecycleState
    ) -> Bool {
        guard !items.isEmpty, !lifecycle.suppressedItemFingerprints.isEmpty else {
            return false
        }
        for item in items {
            guard let suppressedFp = lifecycle.suppressedItemFingerprints[item.cascadeId],
                  suppressedFp == fingerprint(for: item) else {
                return false
            }
        }
        return true
    }

    /// Records a user swipe dismissal (or manual expiry) for the currently displayed queue items.
    public static func markSuppressed(
        items: [LiveQueueItem],
        previous: LiveQueueActivityLifecycleState = LiveQueueActivityLifecycleState()
    ) -> LiveQueueActivityLifecycleState {
        var merged = previous.suppressedItemFingerprints
        for (id, fp) in fingerprints(for: items) {
            merged[id] = fp
        }
        return LiveQueueActivityLifecycleState(
            unreadExpiryAt: nil,
            suppressedItemFingerprints: merged
        )
    }

    /// Reconciles the current `LiveQueueState` against persisted lifecycle state at `now`.
    public static func reconcile(
        queue: LiveQueueState,
        lifecycle: LiveQueueActivityLifecycleState,
        now: Date
    ) -> LiveQueueActivityDecision {
        guard !queue.items.isEmpty else {
            let cleared = LiveQueueActivityLifecycleState(
                unreadExpiryAt: nil,
                suppressedItemFingerprints: lifecycle.suppressedItemFingerprints
            )
            return .endEmpty(updatedLifecycle: cleared)
        }

        if isSuppressed(items: queue.items, lifecycle: lifecycle) {
            let kept = LiveQueueActivityLifecycleState(
                unreadExpiryAt: nil,
                suppressedItemFingerprints: lifecycle.suppressedItemFingerprints
            )
            return .suppressed(updatedLifecycle: kept)
        }

        // At least one item is new or changed (new ask, new run, or newly unread/failed): clear suppression.
        if hasOnlyUnreadOrFailed(queue.items) {
            let expiryAt = lifecycle.unreadExpiryAt ?? now.addingTimeInterval(unreadOnlyExpiryInterval)
            if now >= expiryAt {
                let suppressed = markSuppressed(items: queue.items)
                return .endExpired(updatedLifecycle: suppressed)
            }
            let updated = LiveQueueActivityLifecycleState(
                unreadExpiryAt: expiryAt,
                suppressedItemFingerprints: [:]
            )
            return .show(
                updatedLifecycle: updated,
                unreadExpiryAt: expiryAt,
                needsBackgroundExpiryRefresh: true
            )
        }

        // Active items (`needsYou` or `running`) clear any unread-only expiry timer.
        let updated = LiveQueueActivityLifecycleState(
            unreadExpiryAt: nil,
            suppressedItemFingerprints: [:]
        )
        return .show(
            updatedLifecycle: updated,
            unreadExpiryAt: nil,
            needsBackgroundExpiryRefresh: false
        )
    }
}

/// Extension-safe persistence helper for `LiveQueueActivityLifecycleState` in the App Group.
public enum LiveQueueActivityLifecycleStore {
    public static let storageKey = "antigravity.live_queue_activity_lifecycle.v1"

    private static func fileURL(
        storageDirectory: URL?,
        suiteName: String
    ) -> URL? {
        if let storageDirectory {
            return storageDirectory.appendingPathComponent("\(storageKey).json")
        }
        if let groupURL = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: suiteName) {
            return groupURL
                .appendingPathComponent("SharedBridge", isDirectory: true)
                .appendingPathComponent("\(storageKey).json")
        }
        return nil
    }

    @discardableResult
    public static func save(
        _ state: LiveQueueActivityLifecycleState,
        suiteName: String = SharedAppGroupBridge.appGroupSuiteName,
        storageDirectory: URL? = nil,
        userDefaults: UserDefaults? = nil
    ) -> Bool {
        guard let data = try? JSONEncoder().encode(state) else { return false }
        var wroteAny = false
        if let url = fileURL(storageDirectory: storageDirectory, suiteName: suiteName) {
            try? FileManager.default.createDirectory(
                at: url.deletingLastPathComponent(),
                withIntermediateDirectories: true
            )
            if (try? data.write(to: url, options: .atomic)) != nil {
                wroteAny = true
            }
        }
        if let userDefaults {
            userDefaults.set(data, forKey: storageKey)
            wroteAny = true
        } else if storageDirectory == nil {
            if let suiteDefaults = UserDefaults(suiteName: suiteName) {
                suiteDefaults.set(data, forKey: storageKey)
                wroteAny = true
            }
            UserDefaults.standard.set(data, forKey: storageKey)
            wroteAny = true
        }
        return wroteAny
    }

    public static func load(
        suiteName: String = SharedAppGroupBridge.appGroupSuiteName,
        storageDirectory: URL? = nil,
        userDefaults: UserDefaults? = nil
    ) -> LiveQueueActivityLifecycleState {
        if let url = fileURL(storageDirectory: storageDirectory, suiteName: suiteName),
           let data = try? Data(contentsOf: url),
           let decoded = try? JSONDecoder().decode(LiveQueueActivityLifecycleState.self, from: data) {
            return decoded
        }
        if let userDefaults {
            if let data = userDefaults.data(forKey: storageKey),
               let decoded = try? JSONDecoder().decode(LiveQueueActivityLifecycleState.self, from: data) {
                return decoded
            }
            return LiveQueueActivityLifecycleState()
        }
        if storageDirectory == nil {
            if let suiteDefaults = UserDefaults(suiteName: suiteName),
               let data = suiteDefaults.data(forKey: storageKey),
               let decoded = try? JSONDecoder().decode(LiveQueueActivityLifecycleState.self, from: data) {
                return decoded
            }
            if let data = UserDefaults.standard.data(forKey: storageKey),
               let decoded = try? JSONDecoder().decode(LiveQueueActivityLifecycleState.self, from: data) {
                return decoded
            }
        }
        return LiveQueueActivityLifecycleState()
    }

    public static func clear(
        suiteName: String = SharedAppGroupBridge.appGroupSuiteName,
        storageDirectory: URL? = nil,
        userDefaults: UserDefaults? = nil
    ) {
        if let url = fileURL(storageDirectory: storageDirectory, suiteName: suiteName) {
            try? FileManager.default.removeItem(at: url)
        }
        if let userDefaults {
            userDefaults.removeObject(forKey: storageKey)
        } else if storageDirectory == nil {
            UserDefaults(suiteName: suiteName)?.removeObject(forKey: storageKey)
            UserDefaults.standard.removeObject(forKey: storageKey)
        }
    }
}

/// Formats a live running step sentence for the Dynamic Island while respecting the
/// `"Show command in Dynamic Island"` privacy toggle.
public enum LiveQueueStepTextFormatter {
    public struct DisplayLine: Sendable, Equatable {
        public let text: String
        public let isMonospaced: Bool

        public init(text: String, isMonospaced: Bool) {
            self.text = text
            self.isMonospaced = isMonospaced
        }
    }

    private static let commandPrefixes = [
        "go ", "git ", "npm ", "npx ", "pnpm ", "yarn ", "swift ", "cargo ",
        "pytest ", "python ", "python3 ", "bash ", "sh ", "zsh ", "make ",
        "curl ", "docker ", "kubectl ", "xcodebuild ", "vegeta ", "rm ",
        "mv ", "cp ", "ls ", "cat ", "grep ", "rg ", "sed ", "awk ", "./", "/"
    ]

    public static func runningLine(
        step: CascadeStep?,
        fallbackSubtitle: String,
        workspacePath: String? = nil,
        showCommandInDynamicIsland: Bool,
        isChinese: Bool
    ) -> DisplayLine {
        if let step {
            if showCommandInDynamicIsland, let runCommand = step.runCommand {
                let rawCommand = runCommand.commandLine.trimmingCharacters(in: .whitespacesAndNewlines)
                let fallbackCommand = runCommand.proposedCommandLine?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                let commandText = rawCommand.isEmpty ? fallbackCommand : rawCommand
                if !commandText.isEmpty {
                    return DisplayLine(text: commandText, isMonospaced: true)
                }
            }

            let sentence = step.stepSentence(workspacePath: workspacePath, isChinese: isChinese)
            if !showCommandInDynamicIsland {
                if sentence.monoCommandFallback != nil || looksLikeRawCommand(sentence.text) {
                    return DisplayLine(
                        text: isChinese ? "正在运行命令" : "Running a command",
                        isMonospaced: false
                    )
                }
                return DisplayLine(text: sentence.text, isMonospaced: false)
            }

            return DisplayLine(
                text: sentence.text,
                isMonospaced: sentence.monoCommandFallback != nil
            )
        }

        let trimmed = fallbackSubtitle.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty {
            return DisplayLine(
                text: PocketIonWords.nowWorking(isChinese ? .zhHans : .english),
                isMonospaced: false
            )
        }
        if !showCommandInDynamicIsland && looksLikeRawCommand(trimmed) {
            return DisplayLine(
                text: isChinese ? "正在运行命令" : "Running a command",
                isMonospaced: false
            )
        }
        return DisplayLine(
            text: trimmed,
            isMonospaced: showCommandInDynamicIsland && looksLikeRawCommand(trimmed)
        )
    }

    public static func looksLikeRawCommand(_ text: String) -> Bool {
        let lower = text.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if lower.isEmpty { return false }
        if commandPrefixes.contains(where: { lower.hasPrefix($0) }) {
            return true
        }
        if lower.contains(" && ") || lower.contains(" || ") || lower.contains(" | ") || lower.contains(" --") {
            return true
        }
        return false
    }
}
