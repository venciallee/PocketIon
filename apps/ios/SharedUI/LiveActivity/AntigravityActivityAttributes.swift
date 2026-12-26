import Foundation
#if canImport(ActivityKit) && os(iOS)
import ActivityKit
#endif
import AntigravityData

#if canImport(ActivityKit) && os(iOS)
extension AntigravityActivityAttributes: @retroactive ActivityAttributes {}
#endif

// MARK: - Shared App Group Live Activity Preferences (Board 127 & Board 141)

/// Cross-process preferences mirror between Settings (`ios-settings-auto`),
/// `LiveActivityCoordinator`, and `PocketIonLiveActivity` WidgetKit extension.
/// Uses the shared App Group `UserDefaults` suite with `UserDefaults.standard` fallback.
///
/// Note: `AntigravityActivityAttributes` and `LiveActivityLayoutBudget` live in `AntigravityData`
/// so they are shared directly with `AntigravityDataTests` as well as `PocketIon` and `PocketIonLiveActivity`.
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

// MARK: - iOS Home Screen / Lock Screen Widget & Share Destination Snapshot (Board 143 & v2-ios-share)

/// Privacy-safe conversation summary persisted for iOS WidgetKit (`.systemSmall`, `.systemMedium`,
/// `.accessoryCircular`, `.accessoryRectangular`, `.accessoryInline`).
/// NEVER stores raw shell commands or credentials.
public struct PocketIonWidgetConversationItem: Codable, Sendable, Hashable, Identifiable {
    public var id: String
    public var title: String
    public var shortTitle: String
    public var phase: AntigravityActivityAttributes.Phase
    /// Opening a failed conversation puts its dot out (`.completed`), but it still didn't get done. Snapshots of
    /// older versions don't have it.
    public var hasFailed: Bool?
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
        hasFailed: Bool? = nil,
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
        self.hasFailed = hasFailed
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
                    phase: .unread,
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
