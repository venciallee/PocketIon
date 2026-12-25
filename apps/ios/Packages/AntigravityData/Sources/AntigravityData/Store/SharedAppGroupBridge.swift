import Foundation

/// Queued command submitted by a Live Activity `AppIntent` (Approve / Deny / Stop)
/// when direct background RPC dispatch requires main-app reconciliation.
public struct PendingLiveActivityAction: Codable, Sendable, Equatable, Identifiable {
    public enum ActionKind: String, Codable, Sendable {
        case approveWithFaceID
        case deny
        case stopTurn
        case markRead
        case next
    }

    public var id: String
    public var cascadeId: String
    public var stepIndex: Int
    public var kind: ActionKind
    public var createdAt: Date
    public var shownAt: Date?

    public init(
        id: String = UUID().uuidString,
        cascadeId: String,
        stepIndex: Int = 0,
        kind: ActionKind,
        createdAt: Date = Date(),
        shownAt: Date? = nil
    ) {
        self.id = id
        self.cascadeId = cascadeId
        self.stepIndex = stepIndex
        self.kind = kind
        self.createdAt = createdAt
        self.shownAt = shownAt
    }
}

/// What the share sheet (`PocketIonShare`) leaves for the app to put into the draft of a new conversation.
public struct PendingSharePayload: Codable, Sendable, Equatable, Identifiable {
    public let id: String
    public let text: String
    public let urlString: String?
    /// Copies of the shared files, kept in `SharedFileInbox` until the app has read them.
    public let files: [PendingSharedFile]
    /// The project picked in the share sheet.
    public let targetProjectId: String?
    public let createdAt: Date

    public init(
        id: String = UUID().uuidString.lowercased(),
        text: String,
        urlString: String? = nil,
        files: [PendingSharedFile] = [],
        targetProjectId: String? = nil,
        createdAt: Date = Date()
    ) {
        self.id = id
        self.text = text
        self.urlString = urlString
        self.files = files
        self.targetProjectId = targetProjectId
        self.createdAt = createdAt
    }

    public init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        id = try container.decode(String.self, forKey: .id)
        text = try container.decode(String.self, forKey: .text)
        urlString = try container.decodeIfPresent(String.self, forKey: .urlString)
        // Payloads saved by an earlier version have no files.
        files = try container.decodeIfPresent([PendingSharedFile].self, forKey: .files) ?? []
        targetProjectId = try container.decodeIfPresent(String.self, forKey: .targetProjectId)
        createdAt = try container.decode(Date.self, forKey: .createdAt)
    }
}

/// Credential-free shared queue bridging `PocketIonLiveActivity`, `PocketIonShare`, and the main app.
/// Uses the App Group suite when provisioned and gracefully falls back to a local file store in tests/simulator.
public actor SharedAppGroupBridge {
    public static let shared = SharedAppGroupBridge()
    /// Follows the bundle prefix the app was built with, like the entitlement does.
    public static let appGroupSuiteName: String = {
        let configured = Bundle.main.object(forInfoDictionaryKey: "PocketIonAppGroup") as? String ?? ""
        return configured.hasPrefix("group.") ? configured : "group.com.thousandtimes.pocketion.shared"
    }()

    private static let actionsKey = "antigravity.pending_live_activity_actions.v1"
    private static let sharesKey = "antigravity.pending_share_payloads.v1"

    public nonisolated let fileInbox: SharedFileInbox
    /// `false` when this build lacks the App Group, so the share sheet and the app cannot see each other's files.
    public nonisolated let isSharedWithApp: Bool
    private let storageDirectory: URL
    private let suiteName: String
    private let shouldReadAppGroupDefaults: Bool
    private var didEnsureStorageDirectory: Bool = false

    public init(
        suiteName: String = SharedAppGroupBridge.appGroupSuiteName,
        storageDirectory: URL? = nil
    ) {
        self.suiteName = suiteName
        let folder: URL
        if let storageDirectory {
            folder = storageDirectory
            self.isSharedWithApp = true
            self.shouldReadAppGroupDefaults = (suiteName != Self.appGroupSuiteName)
        } else if let groupURL = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: suiteName) {
            folder = groupURL.appendingPathComponent("SharedBridge", isDirectory: true)
            self.isSharedWithApp = true
            self.shouldReadAppGroupDefaults = true
        } else {
            let fallback = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask).first
                ?? URL(fileURLWithPath: NSTemporaryDirectory())
            folder = fallback.appendingPathComponent("AntigravitySharedBridge", isDirectory: true)
            self.isSharedWithApp = false
            self.shouldReadAppGroupDefaults = false
        }
        self.storageDirectory = folder
        self.fileInbox = SharedFileInbox(directory: folder.appendingPathComponent("SharedFiles", isDirectory: true))
    }

    private func ensureStorageDirectory() {
        guard !didEnsureStorageDirectory else { return }
        didEnsureStorageDirectory = true
        try? FileManager.default.createDirectory(at: storageDirectory, withIntermediateDirectories: true)
    }

    private func fileURL(for key: String) -> URL {
        storageDirectory.appendingPathComponent("\(key).json")
    }

    private func loadArray<T: Decodable>(key: String, as type: [T].Type) -> [T] {
        let url = fileURL(for: key)
        if let data = try? Data(contentsOf: url),
           let decoded = try? JSONDecoder().decode(type, from: data) {
            return decoded
        }
        if shouldReadAppGroupDefaults,
           let defaults = UserDefaults(suiteName: suiteName),
           let data = defaults.data(forKey: key),
           let decoded = try? JSONDecoder().decode(type, from: data) {
            return decoded
        }
        return []
    }

    @discardableResult
    private func saveArray<T: Encodable>(_ items: [T], key: String) -> Bool {
        guard let data = try? JSONEncoder().encode(items) else { return false }
        ensureStorageDirectory()
        let url = fileURL(for: key)
        let isSaved = (try? data.write(to: url, options: .atomic)) != nil
        if shouldReadAppGroupDefaults, let defaults = UserDefaults(suiteName: suiteName) {
            defaults.set(data, forKey: key)
        }
        return isSaved
    }

    public func enqueueLiveActivityAction(_ action: PendingLiveActivityAction) {
        var existing = loadArray(key: Self.actionsKey, as: [PendingLiveActivityAction].self)
        if !existing.contains(where: { $0.id == action.id }) {
            existing.append(action)
            saveArray(existing, key: Self.actionsKey)
        }
    }

    public func drainLiveActivityActions() -> [PendingLiveActivityAction] {
        let existing = loadArray(key: Self.actionsKey, as: [PendingLiveActivityAction].self)
        if !existing.isEmpty {
            saveArray([PendingLiveActivityAction](), key: Self.actionsKey)
        }
        return existing
    }

    /// `false` when it could not be written, for example because the phone is full.
    @discardableResult
    public func saveSharePayload(_ payload: PendingSharePayload) -> Bool {
        var existing = loadArray(key: Self.sharesKey, as: [PendingSharePayload].self)
        existing.removeAll { $0.id == payload.id }
        existing.append(payload)
        return saveArray(existing, key: Self.sharesKey)
    }

    /// Everything shared since the last call, oldest first.
    public func takeSharePayloads() -> [PendingSharePayload] {
        let existing = loadArray(key: Self.sharesKey, as: [PendingSharePayload].self)
        if !existing.isEmpty {
            saveArray([PendingSharePayload](), key: Self.sharesKey)
        }
        return existing
    }

    /// Deletes everything shared and not yet in a draft, including the copied files.
    public func clearShares() {
        saveArray([PendingSharePayload](), key: Self.sharesKey)
        fileInbox.removeAll()
    }
}

/// Synchronous, credential-free snapshot mirror shared between `PocketIonWatch` and `PocketIonWatchWidgets`
/// complications / Smart Stack cards. Uses the App Group suite when provisioned and gracefully falls back
/// to `UserDefaults.standard` + local cache file in unprovisioned personal-team or simulator builds.
public enum WatchComplicationSnapshotStore {
    public static let snapshotDefaultsKey = "pocketion.watch.complication_snapshot.v1"

    public static func save(
        _ snapshot: WatchCompanionSnapshot,
        suiteName: String = SharedAppGroupBridge.appGroupSuiteName
    ) {
        guard let data = WatchConnectivityCodec.encodeSnapshot(snapshot) else { return }
        saveEncoded(data, suiteName: suiteName)
    }

    /// Persists pre-encoded snapshot bytes once, avoiding redundant JSON re-encoding and
    /// duplicate `UserDefaults` writes when the shared App Group file container is available.
    @discardableResult
    public static func saveEncoded(
        _ data: Data,
        suiteName: String = SharedAppGroupBridge.appGroupSuiteName
    ) -> Bool {
        if let groupURL = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: suiteName) {
            let fileURL = groupURL.appendingPathComponent("\(snapshotDefaultsKey).json")
            if (try? data.write(to: fileURL, options: .atomic)) != nil {
                return true
            }
        }
        if let suiteDefaults = UserDefaults(suiteName: suiteName) {
            suiteDefaults.set(data, forKey: snapshotDefaultsKey)
            return true
        }
        UserDefaults.standard.set(data, forKey: snapshotDefaultsKey)
        return true
    }

    public static func load(
        suiteName: String = SharedAppGroupBridge.appGroupSuiteName
    ) -> WatchCompanionSnapshot? {
        if let groupURL = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: suiteName) {
            let fileURL = groupURL.appendingPathComponent("\(snapshotDefaultsKey).json")
            if let data = try? Data(contentsOf: fileURL),
               let decoded = WatchConnectivityCodec.decodeSnapshot(from: data) {
                return decoded
            }
        }
        if let suiteDefaults = UserDefaults(suiteName: suiteName),
           let data = suiteDefaults.data(forKey: snapshotDefaultsKey),
           let decoded = WatchConnectivityCodec.decodeSnapshot(from: data) {
            return decoded
        }
        if let data = UserDefaults.standard.data(forKey: snapshotDefaultsKey),
           let decoded = WatchConnectivityCodec.decodeSnapshot(from: data) {
            return decoded
        }
        return nil
    }
}

/// Lightweight cross-process language mirror shared between the main app, Live Activity widget
/// extension, and Watch complications so system surfaces follow the user's in-app language setting
/// instead of diverging onto the device's OS locale.
public enum SharedAppGroupLanguageStore {
    public static let languageDefaultsKey = "antigravity.shared.app_language.v1"

    public static func save(
        _ language: AppLanguage,
        suiteName: String = SharedAppGroupBridge.appGroupSuiteName
    ) {
        let raw = language.rawValue
        if let suiteDefaults = UserDefaults(suiteName: suiteName) {
            suiteDefaults.set(raw, forKey: languageDefaultsKey)
        }
        UserDefaults.standard.set(raw, forKey: languageDefaultsKey)
    }

    public static func loadLanguageTag(
        suiteName: String = SharedAppGroupBridge.appGroupSuiteName
    ) -> String? {
        if let suiteDefaults = UserDefaults(suiteName: suiteName),
           let raw = suiteDefaults.string(forKey: languageDefaultsKey) {
            let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty {
                return trimmed
            }
        }
        if let raw = UserDefaults.standard.string(forKey: languageDefaultsKey) {
            let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty {
                return trimmed
            }
        }
        return nil
    }

    public static func resolveIsChinese(
        explicitLanguageTag: String? = nil,
        suiteName: String = SharedAppGroupBridge.appGroupSuiteName,
        systemPreferredLanguages: [String] = Locale.preferredLanguages
    ) -> Bool {
        if let explicit = explicitLanguageTag?.trimmingCharacters(in: .whitespacesAndNewlines),
           !explicit.isEmpty {
            return AppLanguage.fromTag(explicit).isChinese
        }
        if let stored = loadLanguageTag(suiteName: suiteName) {
            return AppLanguage.fromTag(stored).isChinese
        }
        return systemPreferredLanguages.first?.lowercased().hasPrefix("zh") == true
    }
}

/// Extension-safe, credential-free persistence helper for `LiveQueueState` in the App Group.
/// Uses the App Group container file with App Group / standard `UserDefaults` fallback so
/// cold-start Live Activity taps can flip to the next card directly from disk without network I/O.
public enum LiveQueueSnapshotStore {
    public static let storageKey = "antigravity.live_queue_state.v1"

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
        _ state: LiveQueueState,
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
    ) -> LiveQueueState? {
        if let url = fileURL(storageDirectory: storageDirectory, suiteName: suiteName),
           let data = try? Data(contentsOf: url),
           let decoded = try? JSONDecoder().decode(LiveQueueState.self, from: data) {
            return decoded
        }
        if let userDefaults {
            if let data = userDefaults.data(forKey: storageKey),
               let decoded = try? JSONDecoder().decode(LiveQueueState.self, from: data) {
                return decoded
            }
            return nil
        }
        if storageDirectory == nil {
            if let suiteDefaults = UserDefaults(suiteName: suiteName),
               let data = suiteDefaults.data(forKey: storageKey),
               let decoded = try? JSONDecoder().decode(LiveQueueState.self, from: data) {
                return decoded
            }
            if let data = UserDefaults.standard.data(forKey: storageKey),
               let decoded = try? JSONDecoder().decode(LiveQueueState.self, from: data) {
                return decoded
            }
        }
        return nil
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

    /// Loads the persisted queue, advances focus to the next card via `LiveQueue.next`,
    /// persists the updated state, and returns it without touching the network.
    @discardableResult
    public static func advanceNext(
        now: Date = Date(),
        suiteName: String = SharedAppGroupBridge.appGroupSuiteName,
        storageDirectory: URL? = nil,
        userDefaults: UserDefaults? = nil
    ) -> LiveQueueState? {
        guard let current = load(
            suiteName: suiteName,
            storageDirectory: storageDirectory,
            userDefaults: userDefaults
        ) else {
            return nil
        }
        let advanced = LiveQueue.next(state: current, now: now)
        save(
            advanced,
            suiteName: suiteName,
            storageDirectory: storageDirectory,
            userDefaults: userDefaults
        )
        return advanced
    }
}
