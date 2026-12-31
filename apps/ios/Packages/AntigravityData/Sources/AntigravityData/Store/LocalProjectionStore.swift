import Foundation

/// Durable outbox entry persisted before network dispatch so user turns and approvals
/// survive network transitions or backgrounding.
public struct OutboxEntry: Codable, Sendable, Equatable, Identifiable {
    public enum PayloadKind: String, Codable, Sendable {
        case userMessage
        case interactionApproval
        case planComments
        case diffComments
        case automationTrigger
    }

    public var id: UUID
    public var cascadeId: String
    public var kind: PayloadKind
    public var messageText: String?
    public var createdAt: Date
    public var attachments: [ComposerAttachmentChip]
    public var workspaceUri: String?
    public var isCloud: Bool?
    public var cloudProjectId: String?
    public var localProjectId: String?
    public var permissionPresetRaw: String?
    public var instanceUuidOverride: String?
    public var isOptimisticDraft: Bool
    public var deliveryStrategy: MessageDeliveryStrategy
    public var stepIndex: Int?
    public var retryCount: Int
    public var nextRetryAt: Date?
    public var lastErrorMessage: String?
    public var clientMessageId: String?
    public var baselineMaxStepIndex: Int?
    public var wasDispatchedOnline: Bool
    public var draftParts: [ComposerDraftPart]

    public init(
        id: UUID = UUID(),
        cascadeId: String,
        kind: PayloadKind,
        messageText: String? = nil,
        createdAt: Date = Date(),
        attachments: [ComposerAttachmentChip] = [],
        workspaceUri: String? = nil,
        isCloud: Bool? = nil,
        cloudProjectId: String? = nil,
        localProjectId: String? = nil,
        permissionPresetRaw: String? = nil,
        instanceUuidOverride: String? = nil,
        isOptimisticDraft: Bool = false,
        deliveryStrategy: MessageDeliveryStrategy = .unspecified,
        stepIndex: Int? = nil,
        retryCount: Int = 0,
        nextRetryAt: Date? = nil,
        lastErrorMessage: String? = nil,
        clientMessageId: String? = nil,
        baselineMaxStepIndex: Int? = nil,
        wasDispatchedOnline: Bool = false,
        draftParts: [ComposerDraftPart] = []
    ) {
        self.id = id
        self.cascadeId = cascadeId
        self.kind = kind
        self.messageText = messageText
        self.createdAt = createdAt
        self.attachments = attachments
        self.workspaceUri = workspaceUri
        self.isCloud = isCloud
        self.cloudProjectId = cloudProjectId
        self.localProjectId = localProjectId
        self.permissionPresetRaw = permissionPresetRaw
        self.instanceUuidOverride = instanceUuidOverride
        self.isOptimisticDraft = isOptimisticDraft
        self.deliveryStrategy = deliveryStrategy
        self.stepIndex = stepIndex
        self.retryCount = retryCount
        self.nextRetryAt = nextRetryAt
        self.lastErrorMessage = lastErrorMessage
        self.clientMessageId = clientMessageId
        self.baselineMaxStepIndex = baselineMaxStepIndex
        self.wasDispatchedOnline = wasDispatchedOnline
        self.draftParts = draftParts
    }

    private enum CodingKeys: String, CodingKey {
        case id, cascadeId, kind, messageText, createdAt
        case attachments, workspaceUri, isCloud, cloudProjectId, localProjectId
        case permissionPresetRaw, instanceUuidOverride, isOptimisticDraft, deliveryStrategy
        case stepIndex, retryCount, nextRetryAt, lastErrorMessage
        case clientMessageId, baselineMaxStepIndex, wasDispatchedOnline, draftParts
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try c.decode(UUID.self, forKey: .id)
        self.cascadeId = try c.decode(String.self, forKey: .cascadeId)
        self.kind = try c.decode(PayloadKind.self, forKey: .kind)
        self.messageText = try c.decodeIfPresent(String.self, forKey: .messageText)
        self.createdAt = try c.decode(Date.self, forKey: .createdAt)
        self.attachments = try c.decodeIfPresent([ComposerAttachmentChip].self, forKey: .attachments) ?? []
        self.workspaceUri = try c.decodeIfPresent(String.self, forKey: .workspaceUri)
        self.isCloud = try c.decodeIfPresent(Bool.self, forKey: .isCloud)
        self.cloudProjectId = try c.decodeIfPresent(String.self, forKey: .cloudProjectId)
        self.localProjectId = try c.decodeIfPresent(String.self, forKey: .localProjectId)
        self.permissionPresetRaw = try c.decodeIfPresent(String.self, forKey: .permissionPresetRaw)
        self.instanceUuidOverride = try c.decodeIfPresent(String.self, forKey: .instanceUuidOverride)
        self.isOptimisticDraft = try c.decodeIfPresent(Bool.self, forKey: .isOptimisticDraft) ?? false
        self.deliveryStrategy = try c.decodeIfPresent(MessageDeliveryStrategy.self, forKey: .deliveryStrategy) ?? .unspecified
        self.stepIndex = try c.decodeIfPresent(Int.self, forKey: .stepIndex)
        self.retryCount = try c.decodeIfPresent(Int.self, forKey: .retryCount) ?? 0
        self.nextRetryAt = try c.decodeIfPresent(Date.self, forKey: .nextRetryAt)
        self.lastErrorMessage = try c.decodeIfPresent(String.self, forKey: .lastErrorMessage)
        self.clientMessageId = try c.decodeIfPresent(String.self, forKey: .clientMessageId)
        self.baselineMaxStepIndex = try c.decodeIfPresent(Int.self, forKey: .baselineMaxStepIndex)
        self.wasDispatchedOnline = try c.decodeIfPresent(Bool.self, forKey: .wasDispatchedOnline) ?? (self.retryCount > 0)
        self.draftParts = try c.decodeIfPresent([ComposerDraftPart].self, forKey: .draftParts) ?? []
    }
}

/// Persisted record of a user message whose send failed (either immediately or after exhausting
/// exponential-backoff auto-retries), surviving app restarts so the drawer red dot and inline
/// Retry / Delete controls remain intact until the user resolves it.
public struct PersistedFailedSendRecord: Codable, Sendable, Equatable {
    public let cascadeId: String
    public let stepIndex: Int
    public let message: String
    public let attachments: [ComposerAttachmentChip]
    public let deliveryStrategy: MessageDeliveryStrategy
    public let errorMessage: String
    public let attemptCount: Int
    public let failedAt: Date
    public let clientMessageId: String?
    public let deliveryStateCode: String
    /// The newest step of the host when the message was sent. Nil in records of older versions.
    public let baselineMaxStepIndex: Int?
    /// Ordered inline draft parts (text and names) preserved across failed send recovery and retries.
    public let draftParts: [ComposerDraftPart]

    public func resolvedDraft(known: KnownCommands = .builtIn) -> ComposerDraft {
        if !draftParts.isEmpty {
            return ComposerDraft(parts: draftParts)
        }
        return ComposerDraft.fromMessage(message: composerText, attachments: attachments, known: known).draft
    }

    /// The first position where the host can have put the message. `stepIndex` is where its bubble stands, which is
    /// further down when another message had failed before.
    var earliestStepIndex: Int {
        max(0, baselineMaxStepIndex.map { $0 + 1 } ?? stepIndex)
    }

    public var deliveryState: SendDeliveryState {
        SendDeliveryState.fromWireValue(deliveryStateCode)
    }

    public var isDeliveryOutcomeUnknown: Bool {
        deliveryState == .unknownPendingReconciliation
    }

    /// What was typed. Nobody typed the sentence that a message made only of files carries.
    var composerText: String {
        message == Self.filesOnlyPrompt(attachments) ? "" : message
    }

    /// What the agent is told when files are sent without a word.
    static func filesOnlyPrompt(_ attachments: [ComposerAttachmentChip]) -> String {
        "Inspect attached context: \(attachments.map(\.label).joined(separator: ", "))"
    }

    public init(
        cascadeId: String,
        stepIndex: Int,
        message: String,
        attachments: [ComposerAttachmentChip] = [],
        deliveryStrategy: MessageDeliveryStrategy = .unspecified,
        errorMessage: String = "Failed to send message",
        attemptCount: Int = 0,
        failedAt: Date = Date(),
        clientMessageId: String? = nil,
        deliveryStateCode: String = SendDeliveryState.failed.rawValue,
        baselineMaxStepIndex: Int? = nil,
        draftParts: [ComposerDraftPart] = []
    ) {
        self.cascadeId = cascadeId
        self.stepIndex = stepIndex
        self.message = message
        self.attachments = attachments
        self.deliveryStrategy = deliveryStrategy
        self.errorMessage = errorMessage
        self.attemptCount = attemptCount
        self.failedAt = failedAt
        self.clientMessageId = clientMessageId
        self.deliveryStateCode = deliveryStateCode
        self.baselineMaxStepIndex = baselineMaxStepIndex
        self.draftParts = draftParts
    }

    private enum CodingKeys: String, CodingKey {
        case cascadeId, stepIndex, message, attachments, deliveryStrategy
        case errorMessage, attemptCount, failedAt, clientMessageId, deliveryStateCode
        case baselineMaxStepIndex, draftParts
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        self.cascadeId = try c.decode(String.self, forKey: .cascadeId)
        self.stepIndex = try c.decode(Int.self, forKey: .stepIndex)
        self.message = try c.decode(String.self, forKey: .message)
        self.attachments = try c.decodeIfPresent([ComposerAttachmentChip].self, forKey: .attachments) ?? []
        self.deliveryStrategy = try c.decodeIfPresent(MessageDeliveryStrategy.self, forKey: .deliveryStrategy) ?? .unspecified
        self.errorMessage = try c.decodeIfPresent(String.self, forKey: .errorMessage) ?? "Failed to send message"
        self.attemptCount = try c.decodeIfPresent(Int.self, forKey: .attemptCount) ?? 0
        self.failedAt = try c.decodeIfPresent(Date.self, forKey: .failedAt) ?? Date()
        self.clientMessageId = try c.decodeIfPresent(String.self, forKey: .clientMessageId)
        self.deliveryStateCode = try c.decodeIfPresent(String.self, forKey: .deliveryStateCode) ?? SendDeliveryState.failed.rawValue
        self.baselineMaxStepIndex = try c.decodeIfPresent(Int.self, forKey: .baselineMaxStepIndex)
        self.draftParts = try c.decodeIfPresent([ComposerDraftPart].self, forKey: .draftParts) ?? []
    }
}

/// Per-host cached projection shard persisted under `AntigravityProjections/hosts/host_<key>.json`
/// so refreshing online Macs never overwrites or discards offline Macs' cached conversation lists or projects.
public struct HostProjectionSnapshot: Codable, Sendable, Equatable {
    public var hostKey: String
    public var instanceId: String?
    public var hostname: String
    public var isCloud: Bool
    public var summaries: [CascadeSummary]
    public var projects: [ProjectWorkspace]
    public var updatedAt: Date

    public init(
        hostKey: String,
        instanceId: String? = nil,
        hostname: String,
        isCloud: Bool = false,
        summaries: [CascadeSummary] = [],
        projects: [ProjectWorkspace] = [],
        updatedAt: Date = Date()
    ) {
        self.hostKey = hostKey
        self.instanceId = instanceId
        self.hostname = hostname
        self.isCloud = isCloud
        self.summaries = summaries
        self.projects = projects
        self.updatedAt = updatedAt
    }
}

/// Manages local display projections for `<10ms` instant cold start and offline browsing,
/// including per-host sharded conversation/project caches (`hosts/host_<key>.json`),
/// paired host roster (`hosts_projection.json`), per-cascade step caches (`steps_<id>.json`),
/// `AgentDisplayOptions`, `AutomationItem` records, and the Durable Outbox queue.
public actor LocalProjectionStore {
    public static let defaultMaxInMemoryStepCascades = 48
    public static let defaultMaxPersistedStepFiles = 80
    public static let defaultMaxPersistedStepsBytes = 40 * 1024 * 1024
    public static let defaultMaxStepCacheAgeSeconds: TimeInterval = 7 * 24 * 3600

    private final class StepCacheReadMirror: @unchecked Sendable {
        private let lock = NSLock()
        private var cache: [String: [CascadeStep]] = [:]

        func get(_ cascadeId: String) -> [CascadeStep]? {
            guard !cascadeId.isEmpty else { return nil }
            lock.lock()
            defer { lock.unlock() }
            guard let steps = cache[cascadeId], !steps.isEmpty else { return nil }
            return steps
        }

        func set(_ steps: [CascadeStep], for cascadeId: String) {
            guard !cascadeId.isEmpty else { return }
            lock.lock()
            cache[cascadeId] = steps
            lock.unlock()
        }

        func remove(_ cascadeId: String) {
            guard !cascadeId.isEmpty else { return }
            lock.lock()
            cache.removeValue(forKey: cascadeId)
            lock.unlock()
        }

        func removeAll() {
            lock.lock()
            cache.removeAll()
            lock.unlock()
        }
    }

    private let storageDirectory: URL
    private let hostsDirectory: URL
    private let legacyMigrationSourceDirectory: URL?
    private let maxInMemoryStepCascades: Int
    private let maxPersistedStepFiles: Int
    private let maxPersistedStepsBytes: Int
    private let maxStepCacheAgeSeconds: TimeInterval
    private let stepReadMirror = StepCacheReadMirror()
    private var cachedSummaries: [CascadeSummary] = []
    private var cachedStepsByCascade: [String: [CascadeStep]] = [:]
    private var cachedStepsAccessOrder: [String] = []
    private var lastPersistedContentRevisionByCascade: [String: UInt64] = [:]
    private var persistedStepFileBytesByName: [String: Int]? = nil
    private var cachedProjects: [ProjectWorkspace] = []
    private var cachedHostProjections: [String: HostProjectionSnapshot] = [:]
    private var hasLoadedHostProjectionsFromDisk: Bool = false
    private var cachedKnownHosts: [RemoteHostInstance] = []
    private var hasLoadedKnownHostsFromDisk: Bool = false
    private var cachedAutomations: [AutomationItem] = []
    private var cachedDisplayOptions: AgentDisplayOptions?
    private var cachedAppearancePreferences: AppAppearancePreferences?
    private var cachedUsageQuota: ModelUsageQuota?
    public struct PersistedModelCatalogEntry: Codable, Sendable, Equatable {
        public let result: AntigravityRPCClient.LiveModelCatalogResult
        public let scopeKey: String?
        public let syncedAt: Date?

        public init(
            result: AntigravityRPCClient.LiveModelCatalogResult,
            scopeKey: String? = nil,
            syncedAt: Date? = nil
        ) {
            self.result = result
            self.scopeKey = scopeKey
            self.syncedAt = syncedAt
        }
    }

    private var cachedModelCatalog: AntigravityRPCClient.LiveModelCatalogResult?
    private var cachedModelCatalogEntry: PersistedModelCatalogEntry?
    private var cachedCustomizations: CustomizationsCatalog?
    private var outboxQueue: [OutboxEntry] = []
    private var hasLoadedOutboxFromDisk: Bool = false
    private var failedSendsByCascade: [String: PersistedFailedSendRecord] = [:]
    private var hasLoadedFailedSendsFromDisk: Bool = false

    private var didEnsureStorageDirectories: Bool = false
    private var didAttemptLegacyMigration: Bool = false

    public init(
        storageDirectory: URL? = nil,
        legacyMigrationSourceDirectory: URL? = nil,
        maxInMemoryStepCascades: Int = LocalProjectionStore.defaultMaxInMemoryStepCascades,
        maxPersistedStepFiles: Int = LocalProjectionStore.defaultMaxPersistedStepFiles,
        maxPersistedStepsBytes: Int = LocalProjectionStore.defaultMaxPersistedStepsBytes,
        maxStepCacheAgeSeconds: TimeInterval = LocalProjectionStore.defaultMaxStepCacheAgeSeconds
    ) {
        let fm = FileManager.default
        if let storageDirectory {
            self.storageDirectory = storageDirectory.appendingPathComponent("AntigravityProjections", isDirectory: true)
            self.legacyMigrationSourceDirectory = legacyMigrationSourceDirectory?.appendingPathComponent("AntigravityProjections", isDirectory: true)
        } else {
            let appSupportBase = fm.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
                ?? fm.urls(for: .cachesDirectory, in: .userDomainMask).first
                ?? URL(fileURLWithPath: NSTemporaryDirectory())
            self.storageDirectory = appSupportBase.appendingPathComponent("AntigravityProjections", isDirectory: true)
            if let explicitLegacy = legacyMigrationSourceDirectory {
                self.legacyMigrationSourceDirectory = explicitLegacy.appendingPathComponent("AntigravityProjections", isDirectory: true)
            } else if let cachesBase = fm.urls(for: .cachesDirectory, in: .userDomainMask).first {
                let legacyDir = cachesBase.appendingPathComponent("AntigravityProjections", isDirectory: true)
                self.legacyMigrationSourceDirectory = (legacyDir.standardizedFileURL != self.storageDirectory.standardizedFileURL)
                    ? legacyDir
                    : nil
            } else {
                self.legacyMigrationSourceDirectory = nil
            }
        }
        self.hostsDirectory = self.storageDirectory.appendingPathComponent("hosts", isDirectory: true)
        self.maxInMemoryStepCascades = max(4, maxInMemoryStepCascades)
        self.maxPersistedStepFiles = max(4, maxPersistedStepFiles)
        self.maxPersistedStepsBytes = max(64 * 1024, maxPersistedStepsBytes)
        self.maxStepCacheAgeSeconds = max(0, maxStepCacheAgeSeconds)
    }

    private func migrateFromLegacyCachesIfNeeded() {
        guard !didAttemptLegacyMigration else { return }
        didAttemptLegacyMigration = true
        guard let legacyDir = legacyMigrationSourceDirectory else { return }
        let fm = FileManager.default
        let markerFile = storageDirectory.appendingPathComponent(".migrated_from_caches")
        if fm.fileExists(atPath: markerFile.path) {
            return
        }
        var isLegacyDir: ObjCBool = false
        guard fm.fileExists(atPath: legacyDir.path, isDirectory: &isLegacyDir), isLegacyDir.boolValue else {
            return
        }
        var isNewDir: ObjCBool = false
        let newDirExists = fm.fileExists(atPath: storageDirectory.path, isDirectory: &isNewDir) && isNewDir.boolValue
        let existingItems = (try? fm.contentsOfDirectory(atPath: storageDirectory.path)) ?? []
        let meaningfulExisting = existingItems.filter {
            $0 != ".DS_Store" && $0 != "hosts" && $0 != ".migrated_from_caches" && $0 != "kmp_storage"
        }
        let existingHostItems = (try? fm.contentsOfDirectory(atPath: hostsDirectory.path)) ?? []
        guard !newDirExists || (meaningfulExisting.isEmpty && existingHostItems.isEmpty) else {
            try? Data().write(to: markerFile, options: .atomic)
            return
        }
        do {
            try fm.createDirectory(at: storageDirectory, withIntermediateDirectories: true)
            try fm.createDirectory(at: hostsDirectory, withIntermediateDirectories: true)
        } catch {
            return
        }
        excludeFromBackup(storageDirectory)

        if let topEntries = try? fm.contentsOfDirectory(at: legacyDir, includingPropertiesForKeys: nil) {
            for src in topEntries {
                let name = src.lastPathComponent
                if name == "hosts" {
                    if let hostFiles = try? fm.contentsOfDirectory(at: src, includingPropertiesForKeys: nil) {
                        for hostSrc in hostFiles {
                            let hostDst = hostsDirectory.appendingPathComponent(hostSrc.lastPathComponent)
                            if !fm.fileExists(atPath: hostDst.path) {
                                try? fm.copyItem(at: hostSrc, to: hostDst)
                            }
                        }
                    }
                } else {
                    let dst = storageDirectory.appendingPathComponent(name)
                    if !fm.fileExists(atPath: dst.path) {
                        try? fm.copyItem(at: src, to: dst)
                    }
                }
            }
        }
        try? Data().write(to: markerFile, options: .atomic)
    }

    private func excludeFromBackup(_ url: URL) {
        var mutableUrl = url
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? mutableUrl.setResourceValues(values)
    }

    private func ensureStorageDirectories() {
        migrateFromLegacyCachesIfNeeded()
        guard !didEnsureStorageDirectories else { return }
        didEnsureStorageDirectories = true
        try? FileManager.default.createDirectory(at: storageDirectory, withIntermediateDirectories: true)
        try? FileManager.default.createDirectory(at: hostsDirectory, withIntermediateDirectories: true)
        excludeFromBackup(storageDirectory)
    }

    private func writeAtomically(_ data: Data, to file: URL) {
        ensureStorageDirectories()
        try? data.write(to: file, options: .atomic)
    }

    public static func sanitizedHostFileKey(for hostKey: String) -> String {
        let trimmed = hostKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "default" }
        return trimmed
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: ":", with: "_")
            .replacingOccurrences(of: " ", with: "_")
            .replacingOccurrences(of: "..", with: "_")
    }

    private func ensureHostProjectionsLoaded() {
        migrateFromLegacyCachesIfNeeded()
        guard !hasLoadedHostProjectionsFromDisk else { return }
        hasLoadedHostProjectionsFromDisk = true

        let fm = FileManager.default
        if let contents = try? fm.contentsOfDirectory(at: hostsDirectory, includingPropertiesForKeys: nil) {
            for url in contents where url.lastPathComponent.hasPrefix("host_") && url.pathExtension == "json" {
                if let data = try? Data(contentsOf: url),
                   let decoded = try? JSONDecoder().decode(HostProjectionSnapshot.self, from: data) {
                    cachedHostProjections[decoded.hostKey] = decoded
                }
            }
        }

        // Seamless migration from legacy single-file global projections when no per-host shards exist yet
        if cachedHostProjections.isEmpty {
            let legacySummaries = loadProjectedSummaries()
            let legacyProjects = loadProjects()
            if !legacySummaries.isEmpty || !legacyProjects.isEmpty {
                var summariesByKey: [String: [CascadeSummary]] = [:]
                var projectsByKey: [String: [ProjectWorkspace]] = [:]
                var metaByKey: [String: (instanceId: String?, hostname: String, isCloud: Bool)] = [:]

                for s in legacySummaries {
                    let key: String
                    if s.isCloud {
                        key = "cloud"
                        metaByKey[key] = (nil, "Antigravity", true)
                    } else if let uuid = s.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines), !uuid.isEmpty {
                        key = "host:\(uuid)"
                        metaByKey[key] = (uuid, s.originHostName ?? uuid, false)
                    } else if let host = s.originHostName?.trimmingCharacters(in: .whitespacesAndNewlines), !host.isEmpty {
                        key = "host:\(host)"
                        metaByKey[key] = (nil, host, false)
                    } else {
                        key = "host:default"
                        metaByKey[key] = (nil, "Local Mac", false)
                    }
                    summariesByKey[key, default: []].append(s)
                }

                for p in legacyProjects {
                    let key: String
                    if p.runtime == .cloud {
                        key = "cloud"
                        metaByKey[key] = (nil, "Antigravity", true)
                    } else if let uuid = p.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines), !uuid.isEmpty {
                        key = "host:\(uuid)"
                        if metaByKey[key] == nil {
                            metaByKey[key] = (uuid, p.hostName.isEmpty ? uuid : p.hostName, false)
                        }
                    } else if !p.hostName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        key = "host:\(p.hostName)"
                        if metaByKey[key] == nil {
                            metaByKey[key] = (nil, p.hostName, false)
                        }
                    } else {
                        key = "host:default"
                        if metaByKey[key] == nil {
                            metaByKey[key] = (nil, "Local Mac", false)
                        }
                    }
                    projectsByKey[key, default: []].append(p)
                }

                let allKeys = Set(summariesByKey.keys).union(projectsByKey.keys)
                for key in allKeys {
                    let meta = metaByKey[key] ?? (nil, key, key == "cloud")
                    let snapshot = HostProjectionSnapshot(
                        hostKey: key,
                        instanceId: meta.instanceId,
                        hostname: meta.hostname,
                        isCloud: meta.isCloud,
                        summaries: summariesByKey[key] ?? [],
                        projects: projectsByKey[key] ?? [],
                        updatedAt: Date()
                    )
                    cachedHostProjections[key] = snapshot
                }
            }
        }
    }

    public func loadAllHostProjections() -> [HostProjectionSnapshot] {
        ensureHostProjectionsLoaded()
        return cachedHostProjections.values.sorted { lhs, rhs in
            if lhs.updatedAt != rhs.updatedAt {
                return lhs.updatedAt > rhs.updatedAt
            }
            return lhs.hostKey < rhs.hostKey
        }
    }

    public func loadHostProjection(hostKey: String) -> HostProjectionSnapshot? {
        ensureHostProjectionsLoaded()
        return cachedHostProjections[hostKey]
    }

    public func saveHostProjection(_ snapshot: HostProjectionSnapshot) {
        ensureHostProjectionsLoaded()
        cachedHostProjections[snapshot.hostKey] = snapshot
        try? FileManager.default.createDirectory(at: hostsDirectory, withIntermediateDirectories: true)
        let safeKey = Self.sanitizedHostFileKey(for: snapshot.hostKey)
        let file = hostsDirectory.appendingPathComponent("host_\(safeKey).json")
        if let data = try? JSONEncoder().encode(snapshot) {
            try? data.write(to: file, options: .atomic)
        }
    }

    public func saveHostProjections(_ snapshots: [HostProjectionSnapshot]) {
        guard !snapshots.isEmpty else { return }
        ensureHostProjectionsLoaded()
        try? FileManager.default.createDirectory(at: hostsDirectory, withIntermediateDirectories: true)
        for snapshot in snapshots {
            cachedHostProjections[snapshot.hostKey] = snapshot
            let safeKey = Self.sanitizedHostFileKey(for: snapshot.hostKey)
            let file = hostsDirectory.appendingPathComponent("host_\(safeKey).json")
            if let data = try? JSONEncoder().encode(snapshot) {
                try? data.write(to: file, options: .atomic)
            }
        }
    }

    public func loadKnownHosts() -> [RemoteHostInstance] {
        migrateFromLegacyCachesIfNeeded()
        if hasLoadedKnownHostsFromDisk {
            return cachedKnownHosts
        }
        hasLoadedKnownHostsFromDisk = true
        let file = storageDirectory.appendingPathComponent("hosts_projection.json")
        guard let data = try? Data(contentsOf: file),
              let decoded = try? JSONDecoder().decode([RemoteHostInstance].self, from: data) else {
            return []
        }
        cachedKnownHosts = decoded
        return decoded
    }

    public func saveKnownHosts(_ hosts: [RemoteHostInstance]) {
        hasLoadedKnownHostsFromDisk = true
        cachedKnownHosts = hosts
        let file = storageDirectory.appendingPathComponent("hosts_projection.json")
        if let data = try? JSONEncoder().encode(hosts) {
            writeAtomically(data, to: file)
        }
    }

    public func loadProjectedSummaries() -> [CascadeSummary] {
        migrateFromLegacyCachesIfNeeded()
        if !cachedSummaries.isEmpty { return cachedSummaries }
        let file = storageDirectory.appendingPathComponent("summaries_projection.json")
        guard let data = try? Data(contentsOf: file),
              let decoded = try? JSONDecoder().decode([CascadeSummary].self, from: data) else {
            return []
        }
        cachedSummaries = decoded
        return decoded
    }

    public func saveProjectedSummaries(_ summaries: [CascadeSummary]) {
        cachedSummaries = summaries
        let file = storageDirectory.appendingPathComponent("summaries_projection.json")
        if let data = try? JSONEncoder().encode(summaries) {
            writeAtomically(data, to: file)
        }
    }

    private static func sanitizedFileKey(for cascadeId: String) -> String {
        cascadeId
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "\\", with: "_")
            .replacingOccurrences(of: "..", with: "_")
            .replacingOccurrences(of: ":", with: "_")
    }

    private var protectedCascadeIds: Set<String> = []
    private var lastDiskTouchAtByCascade: [String: Date] = [:]
    private var lastRealUserAccessEpochMsByCascade: [String: Int64] = [:]
    private var userVisitCountByCascade: [String: Int] = [:]
    private var preloadOnlyCascadeIds: Set<String> = []
    private var hostScopeByCascade: [String: String] = [:]
    private var activeAccountScopeKey: String = ""

    /// Records an explicit real user open/read (NEVER called by preload, preview, or summary refresh).
    public func recordRealUserVisit(cascadeId: String, nowEpochMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)) {
        guard !cascadeId.isEmpty else { return }
        preloadOnlyCascadeIds.remove(cascadeId)
        lastRealUserAccessEpochMsByCascade[cascadeId] = nowEpochMs
        userVisitCountByCascade[cascadeId, default: 0] += 1
    }

    /// Marks a conversation as inserted solely by background preload until a real user visits it.
    public func recordPreloadInsert(cascadeId: String) {
        guard !cascadeId.isEmpty else { return }
        if lastRealUserAccessEpochMsByCascade[cascadeId] == nil {
            preloadOnlyCascadeIds.insert(cascadeId)
        }
    }

    public func lastRealUserAccessEpochMs(for cascadeId: String) -> Int64 {
        lastRealUserAccessEpochMsByCascade[cascadeId] ?? 0
    }

    public func isPreloadOnly(cascadeId: String) -> Bool {
        preloadOnlyCascadeIds.contains(cascadeId)
    }

    public func setAccountScope(_ accountScopeKey: String) {
        activeAccountScopeKey = accountScopeKey.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    public func registerCascadeHostScope(cascadeId: String, hostScopeKey: String) {
        let cleanHost = hostScopeKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cascadeId.isEmpty, !cleanHost.isEmpty else { return }
        hostScopeByCascade[cascadeId] = cleanHost
    }

    /// Returns cached steps ONLY when `expectedHostScopeKey` matches the registered host scope
    /// (zero cross-host cache hits).
    public func loadProjectedStepsForHost(cascadeId: String, expectedHostScopeKey: String) -> [CascadeStep] {
        guard !cascadeId.isEmpty else { return [] }
        let expected = expectedHostScopeKey.trimmingCharacters(in: .whitespacesAndNewlines)
        if !expected.isEmpty, let registered = hostScopeByCascade[cascadeId], !registered.isEmpty, registered != expected {
            return []
        }
        return loadProjectedSteps(cascadeId: cascadeId)
    }

    /// Returns separated RAM byte estimates across steps/objects, images/embeds, and markdown/rendered caches.
    public func memoryFootprintSummary() -> CacheMemoryFootprint {
        var total = CacheMemoryFootprint()
        for (_, steps) in cachedStepsByCascade {
            let rendered = CacheValueTierPolicy.estimateRenderedMarkdownBytes(steps: steps)
            total = total + CacheValueTierPolicy.estimateMemoryFootprint(steps: steps, renderedMarkdownBytes: rendered)
        }
        return total
    }

    /// Updates high-value cascade IDs (Active, Waiting, Running, Unread, Pending Outbox)
    /// that memory and disk pruning protect before evicting ordinary read history.
    public func updateProtectedCascadeIds(_ ids: Set<String>) {
        protectedCascadeIds = ids
    }

    /// Applies a value-tiered memory eviction & progressive window-shrinking plan (`50 -> 20 -> 4` core)
    /// while persisting recoverable high-value state to disk BEFORE releasing RAM.
    /// Pending outbox and failed sends remain in independent durable storage and are never evicted.
    @discardableResult
    public func enforceMemoryBudget(
        signals: [ConversationCacheSignals],
        pressureLevel: MemoryPressureLevel = .normal,
        nowEpochMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000),
        budgetOverride: CacheBudgetConfig? = nil
    ) -> CacheEvictionPlan {
        let budget = budgetOverride ?? CacheBudgetConfig.forPressure(pressureLevel)
        let plan = CacheValueTierPolicy.planEviction(
            entries: signals,
            budget: budget,
            nowEpochMs: nowEpochMs
        )
        // Persist recoverable full state to disk BEFORE shrinking or evicting RAM.
        for cid in plan.cascadeIdsToPersistBeforeTrimOrEvict {
            if let fullSteps = cachedStepsByCascade[cid], !fullSteps.isEmpty {
                persistStepsToDiskOnly(fullSteps, for: cid)
            }
        }
        let evictSet = Set(plan.cascadeIdsToEvict)
        for cid in evictSet {
            cachedStepsByCascade.removeValue(forKey: cid)
            cachedStepsAccessOrder.removeAll { $0 == cid }
            stepReadMirror.remove(cid)
            preloadOnlyCascadeIds.remove(cid)
        }
        for (cid, targetSteps) in plan.cascadeStepTrimTargets where !evictSet.contains(cid) {
            if let existing = cachedStepsByCascade[cid], existing.count > targetSteps {
                let trimmed = CacheValueTierPolicy.trimStepsPreservingCore(existing, maxSteps: targetSteps)
                cachedStepsByCascade[cid] = trimmed
                stepReadMirror.set(trimmed, for: cid)
            }
        }
        return plan
    }

    private func persistStepsToDiskOnly(_ steps: [CascadeStep], for cascadeId: String) {
        let diskSteps: [CascadeStep] = steps.map { step in
            guard !step.isQueuedInOutbox, !step.attachedMedia.isEmpty else { return step }
            let compacted = step.attachedMedia.map { $0.compactedForDiskCache() }
            if compacted == step.attachedMedia { return step }
            var copy = step
            copy.attachedMedia = compacted
            return copy
        }
        let safeKey = Self.sanitizedFileKey(for: cascadeId)
        let fileName = "steps_\(safeKey).json"
        let file = storageDirectory.appendingPathComponent(fileName)
        if let data = try? JSONEncoder().encode(diskSteps) {
            writeAtomically(data, to: file)
            prunePersistedStepFilesIfNeeded(protectingFileName: fileName, writtenByteSize: data.count)
        }
    }

    /// Trims in-memory step cache under OS memory pressure while protecting high-value cascades.
    public func trimInMemoryCache(protectedIds: Set<String> = [], maxEntries: Int = 16) {
        let cap = max(1, maxEntries)
        let allProtected = protectedCascadeIds.union(protectedIds)
        guard cachedStepsAccessOrder.count > cap else { return }
        let remaining = cachedStepsAccessOrder
        var kept: [String] = []
        var toDrop = remaining.count - cap
        for cid in remaining {
            if toDrop > 0 && !allProtected.contains(cid) {
                cachedStepsByCascade.removeValue(forKey: cid)
                stepReadMirror.remove(cid)
                preloadOnlyCascadeIds.remove(cid)
                toDrop -= 1
            } else {
                kept.append(cid)
            }
        }
        cachedStepsAccessOrder = kept
    }

    private func recordInMemoryStepCache(_ steps: [CascadeStep], for cascadeId: String, isPreload: Bool = false) {
        cachedStepsByCascade[cascadeId] = steps
        stepReadMirror.set(steps, for: cascadeId)
        if isPreload {
            recordPreloadInsert(cascadeId: cascadeId)
            if !cachedStepsAccessOrder.contains(cascadeId) {
                cachedStepsAccessOrder.insert(cascadeId, at: 0)
            }
        } else {
            cachedStepsAccessOrder.removeAll { $0 == cascadeId }
            cachedStepsAccessOrder.append(cascadeId)
        }
        if cachedStepsAccessOrder.count > maxInMemoryStepCascades {
            let overflow = cachedStepsAccessOrder.count - maxInMemoryStepCascades
            var dropped = 0
            // Evict unprotected unhit preloads first, then oldest unprotected entries,
            // so Running/Waiting/Unread/Outbox stay pinned.
            cachedStepsAccessOrder.removeAll { cid in
                guard dropped < overflow, cid != cascadeId, !protectedCascadeIds.contains(cid), preloadOnlyCascadeIds.contains(cid) else {
                    return false
                }
                cachedStepsByCascade.removeValue(forKey: cid)
                stepReadMirror.remove(cid)
                preloadOnlyCascadeIds.remove(cid)
                dropped += 1
                return true
            }
            cachedStepsAccessOrder.removeAll { cid in
                guard dropped < overflow, cid != cascadeId, !protectedCascadeIds.contains(cid) else {
                    return false
                }
                cachedStepsByCascade.removeValue(forKey: cid)
                stepReadMirror.remove(cid)
                preloadOnlyCascadeIds.remove(cid)
                dropped += 1
                return true
            }
            while cachedStepsAccessOrder.count > maxInMemoryStepCascades {
                guard let evictedIdx = cachedStepsAccessOrder.firstIndex(where: { $0 != cascadeId && !protectedCascadeIds.contains($0) }) else {
                    break
                }
                let evicted = cachedStepsAccessOrder.remove(at: evictedIdx)
                cachedStepsByCascade.removeValue(forKey: evicted)
                stepReadMirror.remove(evicted)
                preloadOnlyCascadeIds.remove(evicted)
            }
        }
    }

    /// Lock-protected, zero-disk-I/O synchronous lookup for steps already warmed or saved in memory.
    /// Safe to call from the main thread on Frame 0 before entering a conversation.
    nonisolated public func peekCachedSteps(cascadeId: String) -> [CascadeStep]? {
        stepReadMirror.get(cascadeId)
    }

    private func ensurePersistedStepFileIndexLoaded() -> [String: Int] {
        if let existing = persistedStepFileBytesByName {
            return existing
        }
        let fm = FileManager.default
        let keys: Set<URLResourceKey> = [.fileSizeKey]
        var index: [String: Int] = [:]
        if let urls = try? fm.contentsOfDirectory(
            at: storageDirectory,
            includingPropertiesForKeys: Array(keys),
            options: [.skipsHiddenFiles]
        ) {
            for url in urls {
                let name = url.lastPathComponent
                guard name.hasPrefix("steps_") && url.pathExtension == "json" else { continue }
                let size = (try? url.resourceValues(forKeys: keys))?.fileSize ?? 0
                index[name] = size
            }
        }
        persistedStepFileBytesByName = index
        return index
    }

    private func prunePersistedStepFilesIfNeeded(protectingFileName: String, writtenByteSize: Int? = nil) {
        var index = ensurePersistedStepFileIndexLoaded()
        if let writtenByteSize {
            index[protectingFileName] = writtenByteSize
            persistedStepFileBytesByName = index
        }
        let trackedBytes = index.values.reduce(0, +)
        guard index.count > maxPersistedStepFiles || trackedBytes > maxPersistedStepsBytes else {
            return
        }
        let fm = FileManager.default
        let keys: Set<URLResourceKey> = [.contentModificationDateKey, .fileSizeKey]
        guard let urls = try? fm.contentsOfDirectory(
            at: storageDirectory,
            includingPropertiesForKeys: Array(keys),
            options: [.skipsHiddenFiles]
        ) else {
            return
        }
        struct StepFileEntry {
            let url: URL
            let name: String
            let modifiedAt: Date
            let byteSize: Int
        }
        var entries: [StepFileEntry] = []
        var totalBytes = 0
        var freshIndex: [String: Int] = [:]
        let now = Date()
        for url in urls {
            let name = url.lastPathComponent
            guard name.hasPrefix("steps_") && url.pathExtension == "json" else { continue }
            let vals = try? url.resourceValues(forKeys: keys)
            let size = vals?.fileSize ?? 0
            let mod = vals?.contentModificationDate ?? .distantPast
            if maxStepCacheAgeSeconds > 0,
               name != protectingFileName,
               now.timeIntervalSince(mod) > maxStepCacheAgeSeconds,
               (try? fm.removeItem(at: url)) != nil {
                continue
            }
            totalBytes += size
            freshIndex[name] = size
            entries.append(StepFileEntry(url: url, name: name, modifiedAt: mod, byteSize: size))
        }
        persistedStepFileBytesByName = freshIndex
        guard entries.count > maxPersistedStepFiles || totalBytes > maxPersistedStepsBytes else {
            return
        }
        let protectedFileNames = Set(protectedCascadeIds.map { "steps_\(Self.sanitizedFileKey(for: $0)).json" })
        entries.sort { lhs, rhs in
            let lhsProtected = protectedFileNames.contains(lhs.name)
            let rhsProtected = protectedFileNames.contains(rhs.name)
            if lhsProtected != rhsProtected {
                return !lhsProtected
            }
            if lhs.modifiedAt != rhs.modifiedAt {
                return lhs.modifiedAt < rhs.modifiedAt
            }
            return lhs.name < rhs.name
        }
        var remainingCount = entries.count
        var remainingBytes = totalBytes
        for entry in entries {
            if remainingCount <= maxPersistedStepFiles && remainingBytes <= maxPersistedStepsBytes {
                break
            }
            if entry.name == protectingFileName {
                continue
            }
            if (try? fm.removeItem(at: entry.url)) != nil {
                remainingCount -= 1
                remainingBytes = max(0, remainingBytes - entry.byteSize)
                freshIndex.removeValue(forKey: entry.name)
            }
        }
        persistedStepFileBytesByName = freshIndex
    }

    public func loadProjectedSteps(cascadeId: String) -> [CascadeStep] {
        migrateFromLegacyCachesIfNeeded()
        if let cached = cachedStepsByCascade[cascadeId] {
            recordInMemoryStepCache(cached, for: cascadeId)
            let now = Date()
            if let lastTouch = lastDiskTouchAtByCascade[cascadeId] {
                if now.timeIntervalSince(lastTouch) >= 3600 {
                    lastDiskTouchAtByCascade[cascadeId] = now
                    let fileName = "steps_\(Self.sanitizedFileKey(for: cascadeId)).json"
                    let file = storageDirectory.appendingPathComponent(fileName)
                    try? FileManager.default.setAttributes([.modificationDate: now], ofItemAtPath: file.path)
                }
            } else {
                lastDiskTouchAtByCascade[cascadeId] = now
            }
            return cached
        }
        let safeKey = Self.sanitizedFileKey(for: cascadeId)
        let fileName = "steps_\(safeKey).json"
        let file = storageDirectory.appendingPathComponent(fileName)
        if maxStepCacheAgeSeconds > 0,
           let vals = try? file.resourceValues(forKeys: [.contentModificationDateKey]),
           let modDate = vals.contentModificationDate,
           Date().timeIntervalSince(modDate) > maxStepCacheAgeSeconds {
            try? FileManager.default.removeItem(at: file)
            persistedStepFileBytesByName?.removeValue(forKey: fileName)
            return []
        }
        guard let data = try? Data(contentsOf: file),
              let decoded = try? JSONDecoder().decode([CascadeStep].self, from: data) else {
            return []
        }
        let canonical = CascadeStep.canonicalizeSteps(decoded.map { $0.sanitizingLegacyCorruptedMcpStep() })
        let sanitized = Self.healDisjointTailGapIfNeeded(canonical)
        recordInMemoryStepCache(sanitized, for: cascadeId)
        try? FileManager.default.setAttributes([.modificationDate: Date()], ofItemAtPath: file.path)
        return sanitized
    }

    /// Self-heals legacy persisted caches that stitched a stale cached prefix `[0..K]` across an
    /// interior gap to a newer tail window `[Y..Z]` (`Y > K + 1`) by keeping the contiguous tail
    /// segment (and any unsent optimistic/outbox items) so history pagination and incremental delta
    /// recover immediately.
    internal static func healDisjointTailGapIfNeeded(_ steps: [CascadeStep]) -> [CascadeStep] {
        guard steps.count >= 2 else { return steps }
        let confirmed = MessageEchoReconciler.extractConfirmedServerSteps(steps)
        guard confirmed.count >= 2, !CascadeStep.hasContiguousStepRange(in: confirmed) else {
            return steps
        }
        let tail = StepHistoryMergePolicy.contiguousTailSegment(in: confirmed)
        guard tail.count >= 2, tail.count < confirmed.count else {
            return steps
        }
        let localExtras = steps.filter { $0.isOptimisticLocal || $0.isQueuedInOutbox }
        return localExtras.isEmpty ? tail : CascadeStep.canonicalizeSteps(tail + localExtras)
    }

    public func saveProjectedSteps(
        _ steps: [CascadeStep],
        for cascadeId: String,
        isPreload: Bool = false,
        totalLengthHint: Int? = nil,
        contentRevision: UInt64? = nil,
        allowAuthoritativeShrink: Bool = false
    ) {
        if let contentRevision,
           let lastRev = lastPersistedContentRevisionByCascade[cascadeId],
           contentRevision < lastRev {
            // Stale older disk write arriving late after a newer revision already persisted: skip!
            return
        }
        // Tail-index-safe merge: preserve contiguous earlier prefixes when persisting a tail slice
        // AND preserve existing tails when persisting an earlier loaded history page, without
        // silently stitching across unpageable middle gaps or retaining reverted tail steps.
        let existing = cachedStepsByCascade[cascadeId] ?? loadProjectedSteps(cascadeId: cascadeId)
        let effectiveSteps: [CascadeStep]
        if existing.isEmpty {
            effectiveSteps = totalLengthHint.map { limit in steps.filter { $0.stepIndex < limit } } ?? steps
        } else {
            effectiveSteps = CacheValueTierPolicy.mergeTailAwareStepSlices(
                existing: existing,
                incoming: steps,
                totalLengthHint: totalLengthHint,
                allowAuthoritativeShrink: allowAuthoritativeShrink
            )
        }
        if let contentRevision {
            lastPersistedContentRevisionByCascade[cascadeId] = max(
                lastPersistedContentRevisionByCascade[cascadeId] ?? 0,
                contentRevision
            )
        }
        recordInMemoryStepCache(effectiveSteps, for: cascadeId, isPreload: isPreload)
        persistStepsToDiskOnly(effectiveSteps, for: cascadeId)
    }

    public func lastPersistedContentRevision(for cascadeId: String) -> UInt64 {
        lastPersistedContentRevisionByCascade[cascadeId] ?? 0
    }

    /// Explicit user deletion: strictly removes RAM, disk steps, failed sends, outbox entries, and
    /// protection flags for `cascadeId`. Business-value protection NEVER overrides explicit deletion.
    public func deleteConversationCache(for cascadeId: String) {
        guard !cascadeId.isEmpty else { return }
        protectedCascadeIds.remove(cascadeId)
        preloadOnlyCascadeIds.remove(cascadeId)
        lastRealUserAccessEpochMsByCascade.removeValue(forKey: cascadeId)
        userVisitCountByCascade.removeValue(forKey: cascadeId)
        lastDiskTouchAtByCascade.removeValue(forKey: cascadeId)
        hostScopeByCascade.removeValue(forKey: cascadeId)
        removeProjectedSteps(for: cascadeId)
        removeFailedSend(cascadeId: cascadeId)
        ensureOutboxLoaded()
        let beforeOutbox = outboxQueue.count
        outboxQueue.removeAll { $0.cascadeId == cascadeId }
        if outboxQueue.count != beforeOutbox {
            persistOutbox()
        }
    }

    /// Strictly purges an unbound/removed host's projection shard and every conversation cache
    /// bound to `hostScopeKey` (including previously protected Running/Unread sessions).
    public func unbindHostAndPurgeCache(hostScopeKey: String, cascadeIds: Set<String> = []) {
        let cleanHost = hostScopeKey.trimmingCharacters(in: .whitespacesAndNewlines)
        ensureHostProjectionsLoaded()
        if !cleanHost.isEmpty {
            cachedHostProjections.removeValue(forKey: cleanHost)
            let safeKey = Self.sanitizedHostFileKey(for: cleanHost)
            let hostFile = hostsDirectory.appendingPathComponent("host_\(safeKey).json")
            try? FileManager.default.removeItem(at: hostFile)
        }
        let tagged = Set(hostScopeByCascade.filter { $0.value == cleanHost }.keys)
        for cid in tagged.union(cascadeIds) where !cid.isEmpty {
            deleteConversationCache(for: cid)
        }
    }

    /// Account sign-out / switch: strictly isolates and wipes all caches including outbox queue
    /// and failed sends so zero cross-account hits or outbox leaks can ever occur.
    public func switchAccountScope(to newAccountScopeKey: String) {
        let cleanNew = newAccountScopeKey.trimmingCharacters(in: .whitespacesAndNewlines)
        if !cleanNew.isEmpty && activeAccountScopeKey == cleanNew {
            return
        }
        clearCachedProjections(includeOutbox: true)
        activeAccountScopeKey = cleanNew
    }

    public func removeProjectedSteps(for cascadeId: String) {
        guard !cascadeId.isEmpty else { return }
        cachedStepsByCascade.removeValue(forKey: cascadeId)
        cachedStepsAccessOrder.removeAll { $0 == cascadeId }
        lastPersistedContentRevisionByCascade.removeValue(forKey: cascadeId)
        stepReadMirror.remove(cascadeId)
        let safeKey = Self.sanitizedFileKey(for: cascadeId)
        let fileName = "steps_\(safeKey).json"
        let file = storageDirectory.appendingPathComponent(fileName)
        try? FileManager.default.removeItem(at: file)
        persistedStepFileBytesByName?.removeValue(forKey: fileName)
    }

    public func loadProjectedStepsBatch(cascadeIds: [String]) -> [String: [CascadeStep]] {
        var result: [String: [CascadeStep]] = [:]
        for cid in cascadeIds where !cid.isEmpty {
            let steps = loadProjectedSteps(cascadeId: cid)
            if !steps.isEmpty {
                result[cid] = steps
            }
        }
        return result
    }

    public func loadDisplayOptions() -> AgentDisplayOptions? {
        migrateFromLegacyCachesIfNeeded()
        if let cachedDisplayOptions { return cachedDisplayOptions }
        let file = storageDirectory.appendingPathComponent("display_options.json")
        guard let data = try? Data(contentsOf: file),
              let decoded = try? JSONDecoder().decode(AgentDisplayOptions.self, from: data) else {
            return nil
        }
        cachedDisplayOptions = decoded
        return decoded
    }

    public func saveDisplayOptions(_ options: AgentDisplayOptions) {
        cachedDisplayOptions = options
        let file = storageDirectory.appendingPathComponent("display_options.json")
        if let data = try? JSONEncoder().encode(options) {
            writeAtomically(data, to: file)
        }
    }

    public func loadAppearancePreferences() -> AppAppearancePreferences? {
        migrateFromLegacyCachesIfNeeded()
        if let cachedAppearancePreferences { return cachedAppearancePreferences }
        let file = storageDirectory.appendingPathComponent("appearance_prefs.json")
        guard let data = try? Data(contentsOf: file),
              let decoded = try? JSONDecoder().decode(AppAppearancePreferences.self, from: data) else {
            return nil
        }
        cachedAppearancePreferences = decoded
        return decoded
    }

    public func saveAppearancePreferences(_ preferences: AppAppearancePreferences) {
        cachedAppearancePreferences = preferences
        let file = storageDirectory.appendingPathComponent("appearance_prefs.json")
        if let data = try? JSONEncoder().encode(preferences) {
            writeAtomically(data, to: file)
        }
    }

    public func loadUsageQuota() -> ModelUsageQuota? {
        migrateFromLegacyCachesIfNeeded()
        if let cachedUsageQuota { return cachedUsageQuota }
        let file = storageDirectory.appendingPathComponent("usage_quota.json")
        guard let data = try? Data(contentsOf: file),
              let decoded = try? JSONDecoder().decode(ModelUsageQuota.self, from: data) else {
            return nil
        }
        cachedUsageQuota = decoded
        return decoded
    }

    public func saveUsageQuota(_ quota: ModelUsageQuota) {
        cachedUsageQuota = quota
        let file = storageDirectory.appendingPathComponent("usage_quota.json")
        if let data = try? JSONEncoder().encode(quota) {
            writeAtomically(data, to: file)
        }
    }

    public func loadModelCatalogEntry() -> PersistedModelCatalogEntry? {
        migrateFromLegacyCachesIfNeeded()
        if let cachedModelCatalogEntry { return cachedModelCatalogEntry }
        let file = storageDirectory.appendingPathComponent("model_catalog.json")
        guard let data = try? Data(contentsOf: file) else { return nil }
        if let envelope = try? JSONDecoder().decode(PersistedModelCatalogEntry.self, from: data),
           envelope.result.isFromLiveServer,
           !envelope.result.models.isEmpty {
            cachedModelCatalogEntry = envelope
            cachedModelCatalog = envelope.result
            return envelope
        }
        guard let decoded = try? JSONDecoder().decode(AntigravityRPCClient.LiveModelCatalogResult.self, from: data),
              decoded.isFromLiveServer,
              !decoded.models.isEmpty else {
            return nil
        }
        let legacyEntry = PersistedModelCatalogEntry(result: decoded, scopeKey: nil, syncedAt: nil)
        cachedModelCatalogEntry = legacyEntry
        cachedModelCatalog = decoded
        return legacyEntry
    }

    public func loadModelCatalog() -> AntigravityRPCClient.LiveModelCatalogResult? {
        loadModelCatalogEntry()?.result
    }

    public func saveModelCatalog(
        _ catalog: AntigravityRPCClient.LiveModelCatalogResult,
        scopeKey: String? = nil,
        syncedAt: Date? = Date()
    ) {
        guard catalog.isFromLiveServer, !catalog.models.isEmpty else { return }
        let entry = PersistedModelCatalogEntry(result: catalog, scopeKey: scopeKey, syncedAt: syncedAt)
        cachedModelCatalogEntry = entry
        cachedModelCatalog = catalog
        let file = storageDirectory.appendingPathComponent("model_catalog.json")
        if let data = try? JSONEncoder().encode(entry) {
            writeAtomically(data, to: file)
        }
    }

    public func loadCustomizations() -> CustomizationsCatalog? {
        migrateFromLegacyCachesIfNeeded()
        if let cachedCustomizations { return cachedCustomizations }
        let file = storageDirectory.appendingPathComponent("customizations_catalog.json")
        guard let data = try? Data(contentsOf: file),
              let decoded = try? JSONDecoder().decode(CustomizationsCatalog.self, from: data) else {
            return nil
        }
        cachedCustomizations = decoded
        return decoded
    }

    public func saveCustomizations(_ catalog: CustomizationsCatalog) {
        cachedCustomizations = catalog
        let file = storageDirectory.appendingPathComponent("customizations_catalog.json")
        if let data = try? JSONEncoder().encode(catalog) {
            writeAtomically(data, to: file)
        }
    }

    public func loadProjects() -> [ProjectWorkspace] {
        migrateFromLegacyCachesIfNeeded()
        if !cachedProjects.isEmpty { return cachedProjects }
        let file = storageDirectory.appendingPathComponent("projects_projection.json")
        guard let data = try? Data(contentsOf: file),
              let decoded = try? JSONDecoder().decode([ProjectWorkspace].self, from: data) else {
            return []
        }
        cachedProjects = decoded
        return decoded
    }

    public func saveProjects(_ projects: [ProjectWorkspace]) {
        cachedProjects = projects
        let file = storageDirectory.appendingPathComponent("projects_projection.json")
        if let data = try? JSONEncoder().encode(projects) {
            writeAtomically(data, to: file)
        }
    }

    public func loadAutomations() -> [AutomationItem] {
        migrateFromLegacyCachesIfNeeded()
        if !cachedAutomations.isEmpty { return cachedAutomations }
        let file = storageDirectory.appendingPathComponent("automations_projection.json")
        guard let data = try? Data(contentsOf: file),
              let decoded = try? JSONDecoder().decode([AutomationItem].self, from: data) else {
            return []
        }
        cachedAutomations = decoded
        return decoded
    }

    public func saveAutomations(_ automations: [AutomationItem]) {
        cachedAutomations = automations
        let file = storageDirectory.appendingPathComponent("automations_projection.json")
        if let data = try? JSONEncoder().encode(automations) {
            writeAtomically(data, to: file)
        }
    }

    private func ensureOutboxLoaded() {
        migrateFromLegacyCachesIfNeeded()
        guard !hasLoadedOutboxFromDisk else { return }
        hasLoadedOutboxFromDisk = true
        let file = storageDirectory.appendingPathComponent("outbox_queue.json")
        outboxQueue = StoredList.read(OutboxEntry.self, from: file)
    }

    private func persistOutbox() {
        let file = storageDirectory.appendingPathComponent("outbox_queue.json")
        if outboxQueue.isEmpty {
            try? FileManager.default.removeItem(at: file)
        } else if let data = try? JSONEncoder().encode(outboxQueue) {
            writeAtomically(data, to: file)
        }
    }

    public func loadPendingOutbox() -> [OutboxEntry] {
        ensureOutboxLoaded()
        return outboxQueue
    }

    public func enqueueOutbox(_ entry: OutboxEntry) {
        ensureOutboxLoaded()
        if !outboxQueue.contains(where: { $0.id == entry.id }) {
            outboxQueue.append(entry)
            persistOutbox()
        }
    }

    /// Puts a retried message ahead of the messages that waited for it.
    public func enqueueOutboxFirst(_ entry: OutboxEntry) {
        ensureOutboxLoaded()
        outboxQueue = [entry] + outboxQueue.filter { $0.id != entry.id }
        persistOutbox()
    }

    public func updateOutboxEntry(_ entry: OutboxEntry) {
        ensureOutboxLoaded()
        if let idx = outboxQueue.firstIndex(where: { $0.id == entry.id }) {
            outboxQueue[idx] = entry
        } else {
            outboxQueue.append(entry)
        }
        persistOutbox()
    }

    public func removeOutboxEntry(id: UUID) {
        ensureOutboxLoaded()
        let before = outboxQueue.count
        outboxQueue.removeAll { $0.id == id }
        if outboxQueue.count != before {
            persistOutbox()
        }
    }

    public func drainOutbox() -> [OutboxEntry] {
        ensureOutboxLoaded()
        let items = outboxQueue
        outboxQueue.removeAll()
        persistOutbox()
        return items
    }

    private func ensureFailedSendsLoaded() {
        migrateFromLegacyCachesIfNeeded()
        guard !hasLoadedFailedSendsFromDisk else { return }
        hasLoadedFailedSendsFromDisk = true
        let file = storageDirectory.appendingPathComponent("failed_sends.json")
        var map: [String: PersistedFailedSendRecord] = [:]
        for item in StoredList.read(PersistedFailedSendRecord.self, from: file) where !item.cascadeId.isEmpty {
            map[item.cascadeId] = item
        }
        failedSendsByCascade = map
    }

    private func persistFailedSends() {
        let file = storageDirectory.appendingPathComponent("failed_sends.json")
        if failedSendsByCascade.isEmpty {
            try? FileManager.default.removeItem(at: file)
        } else if let data = try? JSONEncoder().encode(Array(failedSendsByCascade.values)) {
            writeAtomically(data, to: file)
        }
    }

    public func loadFailedSends() -> [PersistedFailedSendRecord] {
        ensureFailedSendsLoaded()
        return Array(failedSendsByCascade.values)
    }

    public func saveFailedSend(_ record: PersistedFailedSendRecord) {
        guard !record.cascadeId.isEmpty else { return }
        ensureFailedSendsLoaded()
        failedSendsByCascade[record.cascadeId] = record
        persistFailedSends()
    }

    /// Removes the record of one message. The record of another message stays until the user decides.
    public func removeFailedSend(cascadeId: String, clientMessageId: String) {
        ensureFailedSendsLoaded()
        guard failedSendsByCascade[cascadeId]?.clientMessageId == clientMessageId else { return }
        removeFailedSend(cascadeId: cascadeId)
    }

    public func removeFailedSend(cascadeId: String) {
        guard !cascadeId.isEmpty else { return }
        ensureFailedSendsLoaded()
        if failedSendsByCascade.removeValue(forKey: cascadeId) != nil {
            persistFailedSends()
        }
    }

    /// Clears persisted conversation summaries, per-host shards, paired host roster, projects,
    /// automations, and per-cascade step caches on explicit sign-out / disconnect.
    public func clearCachedProjections(includeOutbox: Bool = false) {
        cachedSummaries.removeAll()
        cachedProjects.removeAll()
        cachedHostProjections.removeAll()
        hasLoadedHostProjectionsFromDisk = false
        cachedKnownHosts.removeAll()
        hasLoadedKnownHostsFromDisk = false
        cachedAutomations.removeAll()
        cachedStepsByCascade.removeAll()
        lastPersistedContentRevisionByCascade.removeAll()
        cachedStepsAccessOrder.removeAll()
        stepReadMirror.removeAll()
        persistedStepFileBytesByName = nil
        cachedModelCatalog = nil
        cachedModelCatalogEntry = nil
        cachedUsageQuota = nil
        cachedCustomizations = nil
        failedSendsByCascade.removeAll()
        hasLoadedFailedSendsFromDisk = true
        lastDiskTouchAtByCascade.removeAll()
        lastRealUserAccessEpochMsByCascade.removeAll()
        userVisitCountByCascade.removeAll()
        preloadOnlyCascadeIds.removeAll()
        hostScopeByCascade.removeAll()
        protectedCascadeIds.removeAll()
        if includeOutbox {
            outboxQueue.removeAll()
            hasLoadedOutboxFromDisk = true
        }

        let fm = FileManager.default
        var fixedFiles = [
            "summaries_projection.json",
            "projects_projection.json",
            "hosts_projection.json",
            "automations_projection.json",
            "model_catalog.json",
            "usage_quota.json",
            "customizations_catalog.json",
            "failed_sends.json",
            "pending_mark_read.v1.json"
        ]
        if includeOutbox {
            fixedFiles.append("outbox_queue.json")
            fixedFiles.append("queued_messages.json")
        }
        for name in fixedFiles {
            let file = storageDirectory.appendingPathComponent(name)
            try? fm.removeItem(at: file)
            try? fm.removeItem(at: StoredList.damagedCopy(of: file))
        }
        if let contents = try? fm.contentsOfDirectory(at: storageDirectory, includingPropertiesForKeys: nil) {
            for url in contents where url.lastPathComponent.hasPrefix("steps_") && url.pathExtension == "json" {
                try? fm.removeItem(at: url)
            }
        }
        if let hostFiles = try? fm.contentsOfDirectory(at: hostsDirectory, includingPropertiesForKeys: nil) {
            for url in hostFiles where url.pathExtension == "json" {
                try? fm.removeItem(at: url)
            }
        }
    }

    // MARK: - Durable Pending Mark-Read Persistence

    private var pendingMarkReadFileURL: URL {
        storageDirectory.appendingPathComponent("pending_mark_read.v1.json")
    }

    public func loadPendingMarkReadRecords() -> [PendingMarkReadRecord] {
        migrateFromLegacyCachesIfNeeded()
        guard let data = try? Data(contentsOf: pendingMarkReadFileURL),
              let decoded = try? JSONDecoder().decode([PendingMarkReadRecord].self, from: data) else {
            return []
        }
        return decoded.filter { !$0.cascadeId.isEmpty }
    }

    public func savePendingMarkReadRecords(_ records: [PendingMarkReadRecord]) {
        if records.isEmpty {
            try? FileManager.default.removeItem(at: pendingMarkReadFileURL)
            return
        }
        guard let data = try? JSONEncoder().encode(records) else { return }
        writeAtomically(data, to: pendingMarkReadFileURL)
    }

    // MARK: - Durable Queued Follow-Up Messages Persistence

    private var queuedMessagesFileURL: URL {
        storageDirectory.appendingPathComponent("queued_messages.json")
    }

    public func loadQueuedMessages() -> [QueuedMessageItem] {
        migrateFromLegacyCachesIfNeeded()
        guard let data = try? Data(contentsOf: queuedMessagesFileURL),
              let decoded = try? JSONDecoder().decode([QueuedMessageItem].self, from: data) else {
            return []
        }
        return decoded.filter { !$0.cascadeId.isEmpty }
    }

    public func saveQueuedMessages(_ items: [QueuedMessageItem]) {
        if items.isEmpty {
            try? FileManager.default.removeItem(at: queuedMessagesFileURL)
            return
        }
        guard let data = try? JSONEncoder().encode(items) else { return }
        writeAtomically(data, to: queuedMessagesFileURL)
    }
}
