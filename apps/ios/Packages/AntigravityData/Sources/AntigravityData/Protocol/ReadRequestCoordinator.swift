import Foundation

/// Priority lanes for coordinated read requests. Lower `rank` means higher priority.
/// When a higher-priority caller joins a compatible lower-priority in-flight read, the shared
/// task's effective priority is promoted to the higher lane.
public enum ReadRequestPriority: Int, Sendable, Equatable, Comparable {
    case p0Interactive = 0
    case p1ActiveChat = 1
    case p2EssentialSync = 2
    case p3Preload = 3
    case p4Background = 4

    public var rank: Int { rawValue }

    public static func < (lhs: ReadRequestPriority, rhs: ReadRequestPriority) -> Bool {
        lhs.rawValue < rhs.rawValue
    }
}

/// Freshness and probe strength hierarchy. Higher `rank` is strictly stronger.
/// A caller may only join an in-flight task when `inFlight.strength >= caller.strength`.
public enum ReadRequestStrength: Int, Sendable, Equatable, Comparable {
    case weakBackground = 0
    case standard = 1
    case forceRefresh = 2
    case strongProbe = 3

    public var rank: Int { rawValue }

    public static func < (lhs: ReadRequestStrength, rhs: ReadRequestStrength) -> Bool {
        lhs.rawValue < rhs.rawValue
    }
}

/// Standard last-consumer departure grace windows (half-open `[0, graceMs)`).
public enum LastConsumerGracePolicy: Int64, Sendable, Equatable {
    case immediateCancel = 0
    case short300ms = 300
    case medium500ms = 500
    case long1000ms = 1_000

    public var graceMs: Int64 { rawValue }
}

/// Data invalidation reasons that advance revision counters and purge stale read reuse.
public enum ReadInvalidationReason: Sendable, Equatable {
    case newMessage
    case sameStepContentChange
    case revert
    case writeAck
    case permissionChange
    case conversationRerun
    case hostReset
    case manualForceRefresh
    case accountSwitch
    case appSuspend

    public var cancelsInFlightImmediately: Bool {
        switch self {
        case .accountSwitch, .appSuspend:
            return true
        case .newMessage, .sameStepContentChange, .revert, .writeAck,
             .permissionChange, .conversationRerun, .hostReset, .manualForceRefresh:
            return false
        }
    }
}

/// How a coordinated read call was satisfied.
public enum ReadHitKind: Sendable, Equatable {
    case dispatchedFresh
    case inFlightCoalesced
    case graceRejoin
    case completedCache
    case bypassedUnlistedOrDisabled
}

/// Result wrapper exposing both the decoded value and how it was satisfied.
public struct ReadExecutionOutcome<T: Sendable>: Sendable {
    public let value: T
    public let hitKind: ReadHitKind
    public let taskId: UInt64?

    public init(value: T, hitKind: ReadHitKind, taskId: UInt64?) {
        self.value = value
        self.hitKind = hitKind
        self.taskId = taskId
    }
}

/// Thrown only to the individual waiter whose own deadline expired without cancelling peer waiters.
public struct ReadWaiterTimeoutError: Error, Sendable, Equatable, CustomStringConvertible {
    public let deadlineMs: Int64
    public let method: String

    public init(deadlineMs: Int64, method: String) {
        self.deadlineMs = deadlineMs
        self.method = method
    }

    public var description: String {
        "Read waiter timed out after \(deadlineMs)ms [\(method)]"
    }
}

/// Recommended monotonic completed-result TTLs (half-open `0 <= now - completedAt < ttlMs`).
public enum ReadTtlPolicy: Sendable {
    public static let runningLatestMs: Int64 = 250
    public static let completedLatestMs: Int64 = 5_000
    public static let summariesMs: Int64 = 750
    public static let relayListMs: Int64 = 2_000
    public static let workspacesMs: Int64 = 20_000
    public static let projectsListMs: Int64 = 20_000
    public static let projectsDetailMs: Int64 = 45_000
    public static let modelsMs: Int64 = 120_000
    public static let userConfigMs: Int64 = 60_000
    public static let strongProbeMs: Int64 = 0

    public static func defaultTtlMs(for method: String, isRunningConversation: Bool = false) -> Int64 {
        switch method {
        case "ListInstances":
            return relayListMs
        case "GetAllCascadeTrajectories":
            return summariesMs
        case "GetWorkspaceInfos", "GetWorkingDirectories":
            return workspacesMs
        case "ListProjects":
            return projectsListMs
        case "ReadProject":
            return projectsDetailMs
        case "GetCascadeModelConfigs", "GetCascadeModelConfigData", "GetAvailableModels", "GetCommandModelConfigs":
            return modelsMs
        case "GetPermissionSettings", "GetUserStatus", "RetrieveUserQuotaSummary", "JetboxReadUserConfig", "GetUnleashData":
            return userConfigMs
        case "GetCascadeTrajectorySteps", "GetCascadeTrajectory", "StreamAgentStateUpdates(boundedPage)", "FetchBoundedHistoryPage":
            return isRunningConversation ? runningLatestMs : completedLatestMs
        default:
            return 0
        }
    }
}

/// Strict read/write split policy. Only whitelisted read-only methods may coalesce or reuse completed results.
public enum ReadRequestPolicy: Sendable {
    public static let relayListInstancesMethod: String = "ListInstances"

    public static let whitelistedReadOnlyMethods: Set<String> = [
        relayListInstancesMethod,
        "GetAllCascadeTrajectories",
        "GetCascadeTrajectorySteps",
        "GetCascadeTrajectory",
        "GetWorkspaceInfos",
        "GetWorkingDirectories",
        "ListProjects",
        "ReadProject",
        "GetCascadeModelConfigs",
        "GetCascadeModelConfigData",
        "GetAvailableModels",
        "GetCommandModelConfigs",
        "GetUserStatus",
        "RetrieveUserQuotaSummary",
        "GetPermissionSettings",
        "JetboxReadUserConfig",
        "GetUnleashData",
        "GetAllCustomAgentConfigs",
        "GetSlashCommands",
        "GetAllSkills",
        "GetAllWorkflows",
        "ListMcpPrompts",
        "GetSidecars",
        "ListTriggers",
        "GetTriggerOptions",
        "SearchFiles",
        "SearchWorkspaceFiles",
        "ReadDir",
        "ReadFile",
        "ReadArtifactFile",
        "GetArtifactSnapshots",
        "GetRevisionArtifact",
        "StreamAgentStateUpdates(boundedPage)",
        "FetchBoundedHistoryPage",
    ]

    public static let explicitWriteMethods: Set<String> = [
        "SendUserCascadeMessage",
        "HandleCascadeUserInteraction",
        "CancelCascadeInvocation",
        "StartCascade",
        "DeleteCascadeTrajectory",
        "RenameCascadeTrajectory",
        "RevertToCascadeStep",
        "CreateProject",
        "DeleteProject",
        "RenameProject",
        "UpdateProject",
        "CreateTrigger",
        "DeleteTrigger",
        "UpdateTrigger",
        "RunTrigger",
        "ManageSidecar",
        "DeleteWorkflow",
        "JetboxWriteState",
        "UpdatePermissionSettings",
    ]

    public static func isWhitelistedReadOnlyMethod(_ method: String) -> Bool {
        whitelistedReadOnlyMethods.contains(method) && !explicitWriteMethods.contains(method)
    }

    public static func isMutatingWriteMethod(_ method: String) -> Bool {
        explicitWriteMethods.contains(method) || !whitelistedReadOnlyMethods.contains(method)
    }
}

/// Binary-safe canonical request parameter container.
/// Preserves exact wire bytes for collision-proof equality and computes a SHA-256 hex digest
/// without ever UTF-8 stringifying arbitrary Protobuf binaries.
public struct CanonicalRequestParams: Sendable, Hashable, CustomStringConvertible {
    private let rawBytes: Data
    public let contentType: String
    public let sha256Hex: String

    public var byteLength: Int { rawBytes.count }

    private init(rawBytes: Data, contentType: String, sha256Hex: String) {
        self.rawBytes = rawBytes
        self.contentType = contentType
        self.sha256Hex = sha256Hex
    }

    public var description: String {
        "CanonicalRequestParams(ct=\(contentType),len=\(rawBytes.count),sha=\(sha256Hex.prefix(16)))"
    }

    public static func fromProtobuf(_ data: Data, contentType: String = "application/proto") -> CanonicalRequestParams {
        let normalizedCt = contentType.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return CanonicalRequestParams(
            rawBytes: data,
            contentType: normalizedCt,
            sha256Hex: sha256HexDigest(data)
        )
    }

    public static func fromBytes(_ data: Data, contentType: String) -> CanonicalRequestParams {
        let normalizedCt = contentType.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if normalizedCt.contains("json"), !data.isEmpty,
           let obj = try? JSONSerialization.jsonObject(with: data, options: [.fragmentsAllowed]),
           JSONSerialization.isValidJSONObject(obj),
           let canonical = try? JSONSerialization.data(withJSONObject: obj, options: [.sortedKeys]) {
            return CanonicalRequestParams(
                rawBytes: canonical,
                contentType: normalizedCt,
                sha256Hex: sha256HexDigest(canonical)
            )
        }
        return CanonicalRequestParams(
            rawBytes: data,
            contentType: normalizedCt,
            sha256Hex: sha256HexDigest(data)
        )
    }

    public static func fromKeyValues(
        _ values: [String: String?],
        contentType: String = "application/x-canonical-kv"
    ) -> CanonicalRequestParams {
        var dict: [String: Any] = [:]
        for (k, v) in values {
            dict[k] = v ?? NSNull()
        }
        let canonical = (try? JSONSerialization.data(withJSONObject: dict, options: [.sortedKeys])) ?? Data()
        let normalizedCt = contentType.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return CanonicalRequestParams(
            rawBytes: canonical,
            contentType: normalizedCt,
            sha256Hex: sha256HexDigest(canonical)
        )
    }

    public static func empty(contentType: String = "application/json") -> CanonicalRequestParams {
        fromProtobuf(Data(), contentType: contentType)
    }

    /// Pure Swift FIPS 180-4 SHA-256 hex digest matching KMP bit-for-bit.
    internal static func sha256HexDigest(_ data: Data) -> String {
        let k: [UInt32] = [
            0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
            0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
            0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
            0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
            0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
            0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
            0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
            0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
        ]
        var h0: UInt32 = 0x6a09e667
        var h1: UInt32 = 0xbb67ae85
        var h2: UInt32 = 0x3c6ef372
        var h3: UInt32 = 0xa54ff53a
        var h4: UInt32 = 0x510e527f
        var h5: UInt32 = 0x9b05688c
        var h6: UInt32 = 0x1f83d9ab
        var h7: UInt32 = 0x5be0cd19

        let bytes = [UInt8](data)
        let bitLen = UInt64(bytes.count) &* 8
        let paddedLen = ((bytes.count + 9 + 63) / 64) * 64
        var padded = [UInt8](repeating: 0, count: paddedLen)
        if !bytes.isEmpty {
            padded.replaceSubrange(0..<bytes.count, with: bytes)
        }
        padded[bytes.count] = 0x80
        for i in 0..<8 {
            padded[paddedLen - 1 - i] = UInt8((bitLen >> (UInt64(i) * 8)) & 0xFF)
        }

        @inline(__always)
        func rotr(_ x: UInt32, _ n: UInt32) -> UInt32 {
            (x >> n) | (x << (32 - n))
        }

        var w = [UInt32](repeating: 0, count: 64)
        var offset = 0
        while offset < paddedLen {
            for i in 0..<16 {
                let b = offset + i * 4
                w[i] = (UInt32(padded[b]) << 24)
                    | (UInt32(padded[b + 1]) << 16)
                    | (UInt32(padded[b + 2]) << 8)
                    | UInt32(padded[b + 3])
            }
            for i in 16..<64 {
                let s0 = rotr(w[i - 15], 7) ^ rotr(w[i - 15], 18) ^ (w[i - 15] >> 3)
                let s1 = rotr(w[i - 2], 17) ^ rotr(w[i - 2], 19) ^ (w[i - 2] >> 10)
                w[i] = w[i - 16] &+ s0 &+ w[i - 7] &+ s1
            }
            var a = h0, b = h1, c = h2, d = h3, e = h4, f = h5, g = h6, h = h7
            for i in 0..<64 {
                let s1 = rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25)
                let ch = (e & f) ^ (~e & g)
                let temp1 = h &+ s1 &+ ch &+ k[i] &+ w[i]
                let s0 = rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22)
                let maj = (a & b) ^ (a & c) ^ (b & c)
                let temp2 = s0 &+ maj

                h = g
                g = f
                f = e
                e = d &+ temp1
                d = c
                c = b
                b = a
                a = temp1 &+ temp2
            }
            h0 = h0 &+ a
            h1 = h1 &+ b
            h2 = h2 &+ c
            h3 = h3 &+ d
            h4 = h4 &+ e
            h5 = h5 &+ f
            h6 = h6 &+ g
            h7 = h7 &+ h
            offset += 64
        }

        let words = [h0, h1, h2, h3, h4, h5, h6, h7]
        let hexChars = Array("0123456789abcdef")
        var out: [Character] = []
        out.reserveCapacity(64)
        for word in words {
            for shift in stride(from: 28, through: 0, by: -4) {
                out.append(hexChars[Int((word >> shift) & 0xF)])
            }
        }
        return String(out)
    }
}

/// Completed-result cache identity key (excludes `connectionGeneration`).
public struct ReadCompletedCacheKey: Sendable, Hashable {
    public let accountContextHash: String
    public let channel: String
    public let targetHostId: String
    public let resourceId: String
    public let method: String
    public let params: CanonicalRequestParams
    public let responseFormat: String
    public let fieldsSignature: String
    public let protocolCapabilitySignature: String
}

/// In-flight single-flight identity key (includes `connectionGeneration`).
public struct ReadInFlightKey: Sendable, Hashable {
    public let completedCacheKey: ReadCompletedCacheKey
    public let connectionGeneration: Int64
}

/// Canonical identity key for any read RPC. Never holds raw tokens, messages, or attachments.
public struct ReadRequestKey: Sendable, Hashable {
    public let accountContextHash: String
    public let channel: String
    public let targetHostId: String
    public let resourceId: String
    public let method: String
    public let params: CanonicalRequestParams
    public let responseFormat: String
    public let fieldsSignature: String
    public let protocolCapabilitySignature: String
    public let connectionGeneration: Int64

    public init(
        accountContextHash: String,
        channel: String,
        targetHostId: String,
        resourceId: String = "",
        method: String,
        params: CanonicalRequestParams = .empty(),
        responseFormat: String = "application/json",
        fieldsSignature: String = "",
        protocolCapabilitySignature: String = "",
        connectionGeneration: Int64 = 0
    ) {
        self.accountContextHash = accountContextHash
        self.channel = channel
        self.targetHostId = targetHostId
        self.resourceId = resourceId
        self.method = method
        self.params = params
        self.responseFormat = responseFormat
        self.fieldsSignature = fieldsSignature
        self.protocolCapabilitySignature = protocolCapabilitySignature
        self.connectionGeneration = connectionGeneration
    }

    public var completedCacheKey: ReadCompletedCacheKey {
        ReadCompletedCacheKey(
            accountContextHash: accountContextHash,
            channel: channel,
            targetHostId: targetHostId,
            resourceId: resourceId,
            method: method,
            params: params,
            responseFormat: responseFormat,
            fieldsSignature: fieldsSignature,
            protocolCapabilitySignature: protocolCapabilitySignature
        )
    }

    public var inFlightKey: ReadInFlightKey {
        ReadInFlightKey(
            completedCacheKey: completedCacheKey,
            connectionGeneration: connectionGeneration
        )
    }

    public func anonymizedTag() -> String {
        let hostHash = CanonicalRequestParams.sha256HexDigest(Data(targetHostId.utf8)).prefix(8)
        let resHash = resourceId.isEmpty ? "none" : String(CanonicalRequestParams.sha256HexDigest(Data(resourceId.utf8)).prefix(8))
        return "\(channel)/\(method) h#\(hostHash) r#\(resHash) gen=\(connectionGeneration) sha=\(params.sha256Hex.prefix(10))"
    }

    public static func hashAccountContext(
        accountId: String?,
        authUser: String? = nil,
        credentialFingerprintSeed: String? = nil
    ) -> String {
        let material = [
            accountId?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "",
            authUser?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "",
            credentialFingerprintSeed?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "",
        ].joined(separator: "|")
        let digest = CanonicalRequestParams.sha256HexDigest(Data(material.utf8))
        return "acct#\(digest.prefix(16))"
    }
}

/// Per-caller options governing TTL, strength, deadline, priority, and departure grace behavior.
public struct ReadExecutionOptions: Sendable {
    public let ttlMs: Int64
    public let priority: ReadRequestPriority
    public let strength: ReadRequestStrength
    public let waiterDeadlineMs: Int64?
    public let graceMs: Int64
    public let estimatedResponseBytes: Int64
    public let isHeavyResponse: Bool
    public let isSevereCongestion: Bool
    public let onPriorityPromoted: (@Sendable (ReadRequestPriority) -> Void)?

    public init(
        ttlMs: Int64 = 0,
        priority: ReadRequestPriority = .p1ActiveChat,
        strength: ReadRequestStrength = .standard,
        waiterDeadlineMs: Int64? = nil,
        graceMs: Int64 = LastConsumerGracePolicy.short300ms.graceMs,
        estimatedResponseBytes: Int64 = 0,
        isHeavyResponse: Bool = false,
        isSevereCongestion: Bool = false,
        onPriorityPromoted: (@Sendable (ReadRequestPriority) -> Void)? = nil
    ) {
        self.ttlMs = ttlMs
        self.priority = priority
        self.strength = strength
        self.waiterDeadlineMs = waiterDeadlineMs
        self.graceMs = graceMs
        self.estimatedResponseBytes = estimatedResponseBytes
        self.isHeavyResponse = isHeavyResponse
        self.isSevereCongestion = isSevereCongestion
        self.onPriorityPromoted = onPriorityPromoted
    }

    public var allowsCompletedCacheRead: Bool {
        ttlMs > 0 && strength != .forceRefresh && strength != .strongProbe
    }

    public var allowsCompletedCacheWrite: Bool {
        ttlMs > 0 && strength != .strongProbe
    }
}

/// Half-open integer step interval `[startInclusive, endExclusive)`.
public struct StepInterval: Sendable, Hashable, Comparable {
    public let startInclusive: Int
    public let endExclusive: Int

    public init(startInclusive: Int, endExclusive: Int) {
        precondition(startInclusive >= 0, "startInclusive must be >= 0")
        precondition(endExclusive > startInclusive, "StepInterval must be non-empty")
        self.startInclusive = startInclusive
        self.endExclusive = endExclusive
    }

    public var length: Int { endExclusive - startInclusive }

    public static func < (lhs: StepInterval, rhs: StepInterval) -> Bool {
        if lhs.startInclusive != rhs.startInclusive {
            return lhs.startInclusive < rhs.startInclusive
        }
        return lhs.endExclusive < rhs.endExclusive
    }

    public func intersects(_ other: StepInterval) -> Bool {
        startInclusive < other.endExclusive && other.startInclusive < endExclusive
    }

    public func intersection(_ other: StepInterval) -> StepInterval? {
        let s = max(startInclusive, other.startInclusive)
        let e = min(endExclusive, other.endExclusive)
        return s < e ? StepInterval(startInclusive: s, endExclusive: e) : nil
    }

    public func subtract(_ covered: [StepInterval]) -> [StepInterval] {
        guard !covered.isEmpty else { return [self] }
        let merged = Self.mergeDisjointOrAdjacent(covered)
        var missing: [StepInterval] = []
        var cursor = startInclusive
        for interval in merged {
            if interval.endExclusive <= cursor { continue }
            if interval.startInclusive >= endExclusive { break }
            if interval.startInclusive > cursor {
                missing.append(StepInterval(startInclusive: cursor, endExclusive: min(interval.startInclusive, endExclusive)))
            }
            cursor = max(cursor, interval.endExclusive)
            if cursor >= endExclusive { break }
        }
        if cursor < endExclusive {
            missing.append(StepInterval(startInclusive: cursor, endExclusive: endExclusive))
        }
        return missing
    }

    public static func mergeDisjointOrAdjacent(_ intervals: [StepInterval]) -> [StepInterval] {
        guard intervals.count > 1 else { return intervals }
        let sorted = intervals.sorted()
        var merged: [StepInterval] = []
        var current = sorted[0]
        for next in sorted.dropFirst() {
            if next.startInclusive <= current.endExclusive {
                current = StepInterval(
                    startInclusive: current.startInclusive,
                    endExclusive: max(current.endExclusive, next.endExclusive)
                )
            } else {
                merged.append(current)
                current = next
            }
        }
        merged.append(current)
        return merged
    }
}

/// Scope key isolating cached and in-flight step ranges.
public struct StepRangeScopeKey: Sendable, Hashable {
    public let accountContextHash: String
    public let channel: String
    public let targetHostId: String
    public let resourceId: String
    public let method: String
    public let responseFormat: String
    public let fieldsSignature: String
    public let protocolCapabilitySignature: String
    public let connectionGeneration: Int64

    public init(
        accountContextHash: String,
        channel: String,
        targetHostId: String,
        resourceId: String,
        method: String = "GetCascadeTrajectorySteps",
        responseFormat: String = "application/proto",
        fieldsSignature: String = "",
        protocolCapabilitySignature: String = "",
        connectionGeneration: Int64 = 0
    ) {
        self.accountContextHash = accountContextHash
        self.channel = channel
        self.targetHostId = targetHostId
        self.resourceId = resourceId
        self.method = method
        self.responseFormat = responseFormat
        self.fieldsSignature = fieldsSignature
        self.protocolCapabilitySignature = protocolCapabilitySignature
        self.connectionGeneration = connectionGeneration
    }

    internal struct CompletedScopeKey: Sendable, Hashable {
        let accountContextHash: String
        let channel: String
        let targetHostId: String
        let resourceId: String
        let method: String
        let responseFormat: String
        let fieldsSignature: String
        let protocolCapabilitySignature: String
    }

    internal var completedScopeKey: CompletedScopeKey {
        CompletedScopeKey(
            accountContextHash: accountContextHash,
            channel: channel,
            targetHostId: targetHostId,
            resourceId: resourceId,
            method: method,
            responseFormat: responseFormat,
            fieldsSignature: fieldsSignature,
            protocolCapabilitySignature: protocolCapabilitySignature
        )
    }
}

/// Outcome of a bounded step-range read showing exact reused and newly dispatched deltas.
public struct StepRangeReadOutcome<T: Sendable>: Sendable {
    public let steps: [T]
    public let dispatchedDeltas: [StepInterval]
    public let cachedIntervalsUsed: [StepInterval]
    public let inFlightIntervalsJoined: [StepInterval]

    public init(
        steps: [T],
        dispatchedDeltas: [StepInterval],
        cachedIntervalsUsed: [StepInterval],
        inFlightIntervalsJoined: [StepInterval]
    ) {
        self.steps = steps
        self.dispatchedDeltas = dispatchedDeltas
        self.cachedIntervalsUsed = cachedIntervalsUsed
        self.inFlightIntervalsJoined = inFlightIntervalsJoined
    }
}

/// Immutable diagnostics counter snapshot matching KMP `OperationDiagnosticCounters` coalescing metrics.
public struct ReadCoordinatorStats: Sendable, Equatable {
    public var sharedReadHits: Int64 = 0
    public var completedCacheHits: Int64 = 0
    public var inFlightCoalescedHits: Int64 = 0
    public var graceRejoinHits: Int64 = 0
    public var wrongReuseCount: Int64 = 0
    public var wastedCancelBytes: Int64 = 0
    public var duplicateDecodeCount: Int64 = 0
    public var totalDispatchedReads: Int64 = 0
    public var bypassedUnlistedOrDisabledCount: Int64 = 0
    public var staleWritePreventedCount: Int64 = 0
    public var priorityPromotionsCount: Int64 = 0

    public init() {}
}

/// Pure Swift 6 Unified Read RequestCoordinator ("完全相同的读取只做一次").
///
/// Mirrors KMP `ReadRequestCoordinator`:
/// - 0ms artificial debounce on first interactive read.
/// - Strict read-only whitelist (writes are NEVER coalesced or cached).
/// - Binary-safe canonical keys (SHA-256 + exact `Data` equality; never UTF-8 stringifies Protobuf).
/// - Monotonic completed-result reuse with half-open `0 <= now - completedAt < ttlMs`.
/// - Hierarchical revision invalidation preventing stale late writes.
/// - Atomic join-or-create inside actor isolation; network & decode outside actor isolation.
/// - Independent per-waiter deadlines and cancellation, strength non-downgrade, and priority promotion.
/// - Last-consumer departure grace window (300/500/1000ms) with half-open rejoin and immediate cancel on
///   heavy response / severe congestion / account switch / app suspend.
/// - Bounded step-range interval subtraction reuse (cached -> in-flight -> missing deltas only).
public actor ReadRequestCoordinator {
    public static let defaultMaxCompletedCacheEntries: Int = 128
    public static let defaultHeavyResponseByteThreshold: Int64 = 512 * 1024

    private struct DataRevisionStamp: Sendable, Equatable {
        let globalRevision: Int64
        let hostRevision: Int64
        let resourceRevision: Int64

        func isStrictlyNewer(than other: DataRevisionStamp) -> Bool {
            globalRevision > other.globalRevision
                || hostRevision > other.hostRevision
                || resourceRevision > other.resourceRevision
        }
    }

    private struct ResourceScope: Sendable, Hashable {
        let targetHostId: String
        let resourceId: String
    }

    private struct SendableBox: @unchecked Sendable {
        let value: Any
    }

    private struct CompletedCacheEntry {
        let value: SendableBox
        let completedAtMonotonicMs: Int64
        let ttlMs: Int64
        let dispatchedRevision: DataRevisionStamp
        let targetHostId: String
        let resourceId: String
    }

    private final class InFlightTask {
        let taskId: UInt64
        let key: ReadInFlightKey
        let dispatchedRevision: DataRevisionStamp
        let strength: ReadRequestStrength
        let ttlMs: Int64
        let allowsCompletedCacheWrite: Bool
        let graceMs: Int64
        let estimatedResponseBytes: Int64
        let isHeavyResponse: Bool
        let isSevereCongestion: Bool
        var effectivePriority: ReadRequestPriority
        let onPriorityPromoted: (@Sendable (ReadRequestPriority) -> Void)?

        var activeWaiterCount: Int = 1
        var waiters: [UInt64: CheckedContinuation<SendableBox, Error>] = [:]
        var settledResult: Result<SendableBox, Error>?
        var invalidated: Bool = false
        var finished: Bool = false
        var cancelledByGraceOrPolicy: Bool = false
        var graceStartedAtMs: Int64?
        var graceExpiresAtMs: Int64?
        var graceTimerTask: Task<Void, Never>?
        var underlyingTask: Task<Void, Never>?

        init(
            taskId: UInt64,
            key: ReadInFlightKey,
            dispatchedRevision: DataRevisionStamp,
            strength: ReadRequestStrength,
            ttlMs: Int64,
            allowsCompletedCacheWrite: Bool,
            graceMs: Int64,
            estimatedResponseBytes: Int64,
            isHeavyResponse: Bool,
            isSevereCongestion: Bool,
            effectivePriority: ReadRequestPriority,
            onPriorityPromoted: (@Sendable (ReadRequestPriority) -> Void)?
        ) {
            self.taskId = taskId
            self.key = key
            self.dispatchedRevision = dispatchedRevision
            self.strength = strength
            self.ttlMs = ttlMs
            self.allowsCompletedCacheWrite = allowsCompletedCacheWrite
            self.graceMs = graceMs
            self.estimatedResponseBytes = estimatedResponseBytes
            self.isHeavyResponse = isHeavyResponse
            self.isSevereCongestion = isSevereCongestion
            self.effectivePriority = effectivePriority
            self.onPriorityPromoted = onPriorityPromoted
        }

        func isGraceExpired(nowMs: Int64) -> Bool {
            guard let expires = graceExpiresAtMs else { return false }
            return activeWaiterCount == 0 && nowMs >= expires
        }
    }

    private struct CachedStepInterval {
        let interval: StepInterval
        let completedAtMonotonicMs: Int64
        let ttlMs: Int64
        let dispatchedRevision: DataRevisionStamp
    }

    private final class StepRangeBucket {
        var stepsByIndex: [Int: SendableBox] = [:]
        var cachedIntervals: [CachedStepInterval] = []
    }

    private final class InFlightStepRangeTask {
        let taskId: UInt64
        let scopeKey: StepRangeScopeKey
        let interval: StepInterval
        let dispatchedRevision: DataRevisionStamp
        let strength: ReadRequestStrength
        let ttlMs: Int64
        let allowsCompletedCacheWrite: Bool
        let graceMs: Int64
        let estimatedResponseBytes: Int64
        let isHeavyResponse: Bool
        let isSevereCongestion: Bool
        var effectivePriority: ReadRequestPriority
        let onPriorityPromoted: (@Sendable (ReadRequestPriority) -> Void)?

        var activeWaiterCount: Int = 1
        var waiters: [UInt64: CheckedContinuation<[SendableBox], Error>] = [:]
        var settledResult: Result<[SendableBox], Error>?
        var invalidated: Bool = false
        var finished: Bool = false
        var cancelledByGraceOrPolicy: Bool = false
        var graceStartedAtMs: Int64?
        var graceExpiresAtMs: Int64?
        var graceTimerTask: Task<Void, Never>?
        var underlyingTask: Task<Void, Never>?

        init(
            taskId: UInt64,
            scopeKey: StepRangeScopeKey,
            interval: StepInterval,
            dispatchedRevision: DataRevisionStamp,
            strength: ReadRequestStrength,
            ttlMs: Int64,
            allowsCompletedCacheWrite: Bool,
            graceMs: Int64,
            estimatedResponseBytes: Int64,
            isHeavyResponse: Bool,
            isSevereCongestion: Bool,
            effectivePriority: ReadRequestPriority,
            onPriorityPromoted: (@Sendable (ReadRequestPriority) -> Void)?
        ) {
            self.taskId = taskId
            self.scopeKey = scopeKey
            self.interval = interval
            self.dispatchedRevision = dispatchedRevision
            self.strength = strength
            self.ttlMs = ttlMs
            self.allowsCompletedCacheWrite = allowsCompletedCacheWrite
            self.graceMs = graceMs
            self.estimatedResponseBytes = estimatedResponseBytes
            self.isHeavyResponse = isHeavyResponse
            self.isSevereCongestion = isSevereCongestion
            self.effectivePriority = effectivePriority
            self.onPriorityPromoted = onPriorityPromoted
        }

        func isGraceExpired(nowMs: Int64) -> Bool {
            guard let expires = graceExpiresAtMs else { return false }
            return activeWaiterCount == 0 && nowMs >= expires
        }
    }

    private enum JoinOrCreateDecision {
        case cachedHit(SendableBox)
        case join(task: InFlightTask, waiterId: UInt64, hitKind: ReadHitKind, promoted: ((@Sendable (ReadRequestPriority) -> Void)?, ReadRequestPriority)?)
        case create(task: InFlightTask, waiterId: UInt64, priority: ReadRequestPriority)
    }

    private let monotonicClockMs: @Sendable () -> Int64
    private let sleepMs: @Sendable (Int64) async throws -> Void
    private let maxCompletedCacheEntries: Int
    private let heavyResponseByteThreshold: Int64

    private var nextTaskId: UInt64 = 1
    private var nextWaiterId: UInt64 = 1
    private var globalRevision: Int64 = 0
    private var hostRevisionByHost: [String: Int64] = [:]
    private var resourceRevisionByScope: [ResourceScope: Int64] = [:]
    private var severeCongestionActive: Bool = false

    private var completedCache: [ReadCompletedCacheKey: CompletedCacheEntry] = [:]
    private var completedCacheOrder: [ReadCompletedCacheKey] = []
    private var inFlightByKey: [ReadInFlightKey: InFlightTask] = [:]
    private var inFlightById: [UInt64: InFlightTask] = [:]

    private var stepRangeCache: [StepRangeScopeKey.CompletedScopeKey: StepRangeBucket] = [:]
    private var inFlightStepRangesByScope: [StepRangeScopeKey: [InFlightStepRangeTask]] = [:]
    private var inFlightStepRangesById: [UInt64: InFlightStepRangeTask] = [:]

    private var stats = ReadCoordinatorStats()

    public init(
        monotonicClockMs: @escaping @Sendable () -> Int64 = ReadRequestCoordinator.defaultMonotonicClockMs,
        sleepMs: @escaping @Sendable (Int64) async throws -> Void = ReadRequestCoordinator.defaultSleepMs,
        maxCompletedCacheEntries: Int = ReadRequestCoordinator.defaultMaxCompletedCacheEntries,
        heavyResponseByteThreshold: Int64 = ReadRequestCoordinator.defaultHeavyResponseByteThreshold
    ) {
        self.monotonicClockMs = monotonicClockMs
        self.sleepMs = sleepMs
        self.maxCompletedCacheEntries = max(1, maxCompletedCacheEntries)
        self.heavyResponseByteThreshold = max(0, heavyResponseByteThreshold)
    }

    public static func defaultMonotonicClockMs() -> Int64 {
        Int64(DispatchTime.now().uptimeNanoseconds / 1_000_000)
    }

    public static func defaultSleepMs(_ ms: Int64) async throws {
        let clamped = max(0, ms)
        try await Task.sleep(nanoseconds: UInt64(clamped) * 1_000_000)
    }

    public func statsSnapshot() -> ReadCoordinatorStats {
        stats
    }

    public func setSevereCongestion(_ active: Bool) {
        severeCongestionActive = active
    }

    public func activeInFlightCount() -> Int {
        inFlightById.count + inFlightStepRangesById.count
    }

    public func close() {
        invalidateAll(reason: .appSuspend)
    }

    // MARK: - Unary Read Execution

    public func execute<T: Sendable>(
        key: ReadRequestKey,
        options: ReadExecutionOptions = ReadExecutionOptions(),
        executor: @escaping @Sendable (ReadRequestPriority) async throws -> T
    ) async throws -> T {
        try await executeWithOutcome(key: key, options: options, executor: executor).value
    }

    public func executeWithOutcome<T: Sendable>(
        key: ReadRequestKey,
        options: ReadExecutionOptions = ReadExecutionOptions(),
        executor: @escaping @Sendable (ReadRequestPriority) async throws -> T
    ) async throws -> ReadExecutionOutcome<T> {
        if !ConnectionPowerPolicy.enableReadRequestCoalescing ||
            !ReadRequestPolicy.isWhitelistedReadOnlyMethod(key.method) {
            stats.bypassedUnlistedOrDisabledCount += 1
            let direct = try await runOutsideActor {
                try await executor(options.priority)
            }
            return ReadExecutionOutcome(
                value: direct,
                hitKind: .bypassedUnlistedOrDisabled,
                taskId: nil
            )
        }

        let decision = joinOrCreateLocked(key: key, options: options)
        switch decision {
        case let .cachedHit(box):
            return ReadExecutionOutcome(
                value: box.value as! T,
                hitKind: .completedCache,
                taskId: nil
            )

        case let .join(task, waiterId, hitKind, promoted):
            if let (cb, newPriority) = promoted {
                cb?(newPriority)
            }
            let box = try await awaitUnaryWaiter(
                task: task,
                waiterId: waiterId,
                waiterDeadlineMs: options.waiterDeadlineMs,
                method: key.method
            )
            return ReadExecutionOutcome(
                value: box.value as! T,
                hitKind: hitKind,
                taskId: task.taskId
            )

        case let .create(task, waiterId, priority):
            launchUnaryExecutor(task: task, initialPriority: priority, executor: executor)
            let box = try await awaitUnaryWaiter(
                task: task,
                waiterId: waiterId,
                waiterDeadlineMs: options.waiterDeadlineMs,
                method: key.method
            )
            return ReadExecutionOutcome(
                value: box.value as! T,
                hitKind: .dispatchedFresh,
                taskId: task.taskId
            )
        }
    }

    private func joinOrCreateLocked(
        key: ReadRequestKey,
        options: ReadExecutionOptions
    ) -> JoinOrCreateDecision {
        let nowMs = monotonicClockMs()

        // 1. Check monotonic completed-result cache (half-open 0 <= now - completedAt < ttlMs).
        if options.allowsCompletedCacheRead, let entry = completedCache[key.completedCacheKey] {
            let effectiveTtl = min(entry.ttlMs, options.ttlMs)
            let ageMs = nowMs - entry.completedAtMonotonicMs
            let revValid = isRevisionCurrent(
                targetHostId: key.targetHostId,
                resourceId: key.resourceId,
                stamp: entry.dispatchedRevision
            )
            if revValid && effectiveTtl > 0 && ageMs >= 0 && ageMs < effectiveTtl {
                // Read hit MUST NOT extend TTL (completedAtMonotonicMs remains untouched).
                stats.sharedReadHits += 1
                stats.completedCacheHits += 1
                return .cachedHit(entry.value)
            } else {
                removeCompletedCacheKey(key.completedCacheKey)
            }
        }

        // 2. Check compatible in-flight task under actor isolation (atomic join-or-create).
        if let existing = inFlightByKey[key.inFlightKey], existing.isGraceExpired(nowMs: nowMs) {
            retireTask(key: key.inFlightKey, task: existing, recordWastedBytes: true)
        }

        if let active = inFlightByKey[key.inFlightKey],
           !active.invalidated,
           !active.finished,
           !active.cancelledByGraceOrPolicy,
           active.strength >= options.strength,
           !active.isGraceExpired(nowMs: nowMs) {
            let hitKind: ReadHitKind
            let rejoinedDuringGrace = active.activeWaiterCount == 0 && active.graceStartedAtMs != nil
            if rejoinedDuringGrace {
                active.graceTimerTask?.cancel()
                active.graceTimerTask = nil
                active.graceStartedAtMs = nil
                active.graceExpiresAtMs = nil
                hitKind = .graceRejoin
                stats.sharedReadHits += 1
                stats.graceRejoinHits += 1
            } else {
                hitKind = .inFlightCoalesced
                stats.sharedReadHits += 1
                stats.inFlightCoalescedHits += 1
            }
            active.activeWaiterCount += 1
            var promoted: ((@Sendable (ReadRequestPriority) -> Void)?, ReadRequestPriority)? = nil
            if options.priority < active.effectivePriority {
                active.effectivePriority = options.priority
                stats.priorityPromotionsCount += 1
                promoted = (active.onPriorityPromoted, options.priority)
            }
            let waiterId = allocateWaiterId()
            return .join(task: active, waiterId: waiterId, hitKind: hitKind, promoted: promoted)
        }

        // 3. Create new in-flight task atomically with current revision stamp (0ms artificial debounce).
        let taskId = allocateTaskId()
        let waiterId = allocateWaiterId()
        let revStamp = currentRevisionStamp(targetHostId: key.targetHostId, resourceId: key.resourceId)
        let isHeavy = options.isHeavyResponse || (heavyResponseByteThreshold > 0 && options.estimatedResponseBytes >= heavyResponseByteThreshold)
        let newTask = InFlightTask(
            taskId: taskId,
            key: key.inFlightKey,
            dispatchedRevision: revStamp,
            strength: options.strength,
            ttlMs: options.ttlMs,
            allowsCompletedCacheWrite: options.allowsCompletedCacheWrite,
            graceMs: max(0, options.graceMs),
            estimatedResponseBytes: max(0, options.estimatedResponseBytes),
            isHeavyResponse: isHeavy,
            isSevereCongestion: options.isSevereCongestion,
            effectivePriority: options.priority,
            onPriorityPromoted: options.onPriorityPromoted
        )
        inFlightByKey[key.inFlightKey] = newTask
        inFlightById[taskId] = newTask
        stats.totalDispatchedReads += 1
        return .create(task: newTask, waiterId: waiterId, priority: options.priority)
    }

    private func launchUnaryExecutor<T: Sendable>(
        task: InFlightTask,
        initialPriority: ReadRequestPriority,
        executor: @escaping @Sendable (ReadRequestPriority) async throws -> T
    ) {
        if task.cancelledByGraceOrPolicy || task.finished { return }
        let taskId = task.taskId
        let runner = Task.detached { [weak self] in
            do {
                let value = try await executor(initialPriority)
                await self?.completeUnaryTask(taskId: taskId, result: .success(SendableBox(value: value)))
            } catch {
                await self?.completeUnaryTask(taskId: taskId, result: .failure(error))
            }
        }
        task.underlyingTask = runner
    }

    private func completeUnaryTask(taskId: UInt64, result: Result<SendableBox, Error>) {
        guard let task = inFlightById[taskId] else { return }
        if task.finished || task.cancelledByGraceOrPolicy { return }
        task.finished = true
        task.settledResult = result
        task.graceTimerTask?.cancel()
        task.graceTimerTask = nil
        task.graceStartedAtMs = nil
        task.graceExpiresAtMs = nil

        inFlightById.removeValue(forKey: taskId)
        if inFlightByKey[task.key]?.taskId == taskId {
            inFlightByKey.removeValue(forKey: task.key)
        }

        if case let .success(box) = result, task.allowsCompletedCacheWrite {
            let ck = task.key.completedCacheKey
            let revStillCurrent = !task.invalidated && isRevisionCurrent(
                targetHostId: ck.targetHostId,
                resourceId: ck.resourceId,
                stamp: task.dispatchedRevision
            )
            if revStillCurrent {
                let existingIsNewer = completedCache[ck]?.dispatchedRevision.isStrictlyNewer(than: task.dispatchedRevision) ?? false
                if !existingIsNewer {
                    putCompletedCache(
                        key: ck,
                        entry: CompletedCacheEntry(
                            value: box,
                            completedAtMonotonicMs: monotonicClockMs(),
                            ttlMs: task.ttlMs,
                            dispatchedRevision: task.dispatchedRevision,
                            targetHostId: ck.targetHostId,
                            resourceId: ck.resourceId
                        )
                    )
                } else {
                    stats.staleWritePreventedCount += 1
                }
            } else {
                stats.staleWritePreventedCount += 1
            }
        }

        let waitersToResume = task.waiters
        task.waiters.removeAll()
        task.activeWaiterCount = 0
        for (_, cont) in waitersToResume {
            cont.resume(with: result)
        }
    }

    private func awaitUnaryWaiter(
        task: InFlightTask,
        waiterId: UInt64,
        waiterDeadlineMs: Int64?,
        method: String
    ) async throws -> SendableBox {
        let taskId = task.taskId
        var deadlineTask: Task<Void, Never>? = nil
        if let deadline = waiterDeadlineMs {
            let sleep = self.sleepMs
            deadlineTask = Task.detached { [weak self] in
                do {
                    try await sleep(max(1, deadline))
                    await self?.departUnaryWaiter(
                        taskId: taskId,
                        waiterId: waiterId,
                        error: ReadWaiterTimeoutError(deadlineMs: deadline, method: method)
                    )
                } catch {
                    // Deadline timer cancelled because waiter completed.
                }
            }
        }
        defer { deadlineTask?.cancel() }

        return try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { continuation in
                if let settled = task.settledResult {
                    continuation.resume(with: settled)
                } else if task.cancelledByGraceOrPolicy {
                    continuation.resume(throwing: CancellationError())
                } else if Task.isCancelled {
                    continuation.resume(throwing: CancellationError())
                    self.handleUnaryWaiterCountDrop(task: task)
                } else {
                    task.waiters[waiterId] = continuation
                }
            }
        } onCancel: {
            Task { [weak self] in
                await self?.departUnaryWaiter(
                    taskId: taskId,
                    waiterId: waiterId,
                    error: CancellationError()
                )
            }
        }
    }

    private func departUnaryWaiter(taskId: UInt64, waiterId: UInt64, error: Error) {
        guard let task = inFlightById[taskId] else { return }
        guard let cont = task.waiters.removeValue(forKey: waiterId) else { return }
        cont.resume(throwing: error)
        handleUnaryWaiterCountDrop(task: task)
    }

    private func handleUnaryWaiterCountDrop(task: InFlightTask) {
        if task.activeWaiterCount > 0 {
            task.activeWaiterCount -= 1
        }
        if task.finished || task.cancelledByGraceOrPolicy || task.activeWaiterCount > 0 {
            return
        }
        let immediateCancel = task.graceMs <= 0
            || task.isHeavyResponse
            || task.isSevereCongestion
            || severeCongestionActive
            || task.invalidated
        if immediateCancel {
            retireTask(key: task.key, task: task, recordWastedBytes: true)
        } else {
            let nowMs = monotonicClockMs()
            task.graceStartedAtMs = nowMs
            task.graceExpiresAtMs = nowMs + task.graceMs
            task.graceTimerTask?.cancel()
            let scheduledGrace = task.graceMs
            let sleep = self.sleepMs
            let targetTaskId = task.taskId
            task.graceTimerTask = Task.detached { [weak self] in
                do {
                    try await sleep(scheduledGrace)
                    await self?.handleUnaryGraceTimerExpired(taskId: targetTaskId)
                } catch {
                    // Grace timer cancelled on rejoin or task completion.
                }
            }
        }
    }

    private func handleUnaryGraceTimerExpired(taskId: UInt64) {
        guard let task = inFlightById[taskId] else { return }
        if task.activeWaiterCount > 0 || task.finished || task.cancelledByGraceOrPolicy {
            return
        }
        guard let expiresAt = task.graceExpiresAtMs, monotonicClockMs() >= expiresAt else {
            return
        }
        retireTask(key: task.key, task: task, recordWastedBytes: true)
    }

    private func retireTask(key: ReadInFlightKey, task: InFlightTask, recordWastedBytes: Bool) {
        if task.cancelledByGraceOrPolicy { return }
        task.cancelledByGraceOrPolicy = true
        task.graceTimerTask?.cancel()
        task.graceTimerTask = nil
        task.graceStartedAtMs = nil
        task.graceExpiresAtMs = nil
        inFlightById.removeValue(forKey: task.taskId)
        if inFlightByKey[key]?.taskId == task.taskId {
            inFlightByKey.removeValue(forKey: key)
        }
        task.underlyingTask?.cancel()
        let remainingWaiters = task.waiters
        task.waiters.removeAll()
        for (_, cont) in remainingWaiters {
            cont.resume(throwing: CancellationError())
        }
        if recordWastedBytes && task.estimatedResponseBytes > 0 {
            stats.wastedCancelBytes += task.estimatedResponseBytes
        }
    }

    // MARK: - Range / Interval Subtraction Reuse (Bounded Step Ranges)

    private struct StepRangePlan {
        let cachedSteps: [Int: SendableBox]
        let cachedIntervalsUsed: [StepInterval]
        let joinedWaiters: [(task: InFlightStepRangeTask, waiterId: UInt64)]
        let inFlightIntervalsJoined: [StepInterval]
        let createdTasks: [(task: InFlightStepRangeTask, waiterId: UInt64, interval: StepInterval, priority: ReadRequestPriority)]
        let promotedCallbacks: [((@Sendable (ReadRequestPriority) -> Void)?, ReadRequestPriority)]
    }

    public func executeStepRange<T: Sendable>(
        scopeKey: StepRangeScopeKey,
        requestedInterval: StepInterval,
        options: ReadExecutionOptions = ReadExecutionOptions(),
        stepIndexOf: @escaping @Sendable (T) -> Int,
        fetchDelta: @escaping @Sendable (StepInterval, ReadRequestPriority) async throws -> [T]
    ) async throws -> StepRangeReadOutcome<T> {
        if !ConnectionPowerPolicy.enableReadRequestCoalescing ||
            !ReadRequestPolicy.isWhitelistedReadOnlyMethod(scopeKey.method) {
            stats.bypassedUnlistedOrDisabledCount += 1
            let fetched = try await runOutsideActor {
                try await fetchDelta(requestedInterval, options.priority)
            }
            let filtered = fetched
                .filter { idxInRange(stepIndexOf($0), requestedInterval) }
                .sorted { stepIndexOf($0) < stepIndexOf($1) }
            return StepRangeReadOutcome(
                steps: filtered,
                dispatchedDeltas: [requestedInterval],
                cachedIntervalsUsed: [],
                inFlightIntervalsJoined: []
            )
        }

        let plan = planStepRangeLocked(
            scopeKey: scopeKey,
            requestedInterval: requestedInterval,
            options: options
        )

        for (cb, newPriority) in plan.promotedCallbacks {
            cb?(newPriority)
        }

        for created in plan.createdTasks {
            launchStepRangeExecutor(
                task: created.task,
                interval: created.interval,
                initialPriority: created.priority,
                stepIndexOf: stepIndexOf,
                fetchDelta: fetchDelta
            )
        }

        var mergedByIndex: [Int: T] = [:]
        for (idx, box) in plan.cachedSteps {
            mergedByIndex[idx] = (box.value as! T)
        }

        let allWaiters: [(task: InFlightStepRangeTask, waiterId: UInt64)] = plan.joinedWaiters + plan.createdTasks.map { ($0.task, $0.waiterId) }
        if !allWaiters.isEmpty {
            let lists = try await awaitStepRangeWaiters(
                waiters: allWaiters,
                waiterDeadlineMs: options.waiterDeadlineMs,
                method: scopeKey.method
            )
            for list in lists {
                for box in list {
                    let step = box.value as! T
                    let idx = stepIndexOf(step)
                    if idx >= requestedInterval.startInclusive && idx < requestedInterval.endExclusive {
                        mergedByIndex[idx] = step
                    }
                }
            }
        }

        let sorted = mergedByIndex
            .sorted { $0.key < $1.key }
            .map { $0.value }

        return StepRangeReadOutcome(
            steps: sorted,
            dispatchedDeltas: plan.createdTasks.map { $0.interval },
            cachedIntervalsUsed: plan.cachedIntervalsUsed,
            inFlightIntervalsJoined: plan.inFlightIntervalsJoined
        )
    }

    private func planStepRangeLocked(
        scopeKey: StepRangeScopeKey,
        requestedInterval: StepInterval,
        options: ReadExecutionOptions
    ) -> StepRangePlan {
        let nowMs = monotonicClockMs()
        var cachedSteps: [Int: SendableBox] = [:]
        var cachedIntervalsUsed: [StepInterval] = []

        // Step 1: Subtract valid cached intervals first.
        if options.allowsCompletedCacheRead, let bucket = stepRangeCache[scopeKey.completedScopeKey] {
            var kept: [CachedStepInterval] = []
            var coverage: [StepInterval] = []
            for entry in bucket.cachedIntervals {
                let effectiveTtl = min(entry.ttlMs, options.ttlMs)
                let ageMs = nowMs - entry.completedAtMonotonicMs
                let revValid = isRevisionCurrent(
                    targetHostId: scopeKey.targetHostId,
                    resourceId: scopeKey.resourceId,
                    stamp: entry.dispatchedRevision
                )
                if !revValid || effectiveTtl <= 0 || ageMs < 0 || ageMs >= effectiveTtl {
                    continue
                }
                kept.append(entry)
                if let overlap = requestedInterval.intersection(entry.interval) {
                    coverage.append(overlap)
                    for idx in overlap.startInclusive..<overlap.endExclusive {
                        if let stepBox = bucket.stepsByIndex[idx] {
                            cachedSteps[idx] = stepBox
                        }
                    }
                }
            }
            bucket.cachedIntervals = kept
            if kept.isEmpty {
                bucket.stepsByIndex.removeAll()
                stepRangeCache.removeValue(forKey: scopeKey.completedScopeKey)
            }
            if !coverage.isEmpty {
                cachedIntervalsUsed = StepInterval.mergeDisjointOrAdjacent(coverage)
                stats.sharedReadHits += 1
                stats.completedCacheHits += 1
            }
        }

        let missingAfterCache = requestedInterval.subtract(cachedIntervalsUsed)

        // Step 2: Subtract eligible in-flight intervals strongest-first, narrowing remainingMissing
        // as each task is joined so overlapping weaker tasks are never redundantly joined.
        var joinedWaiters: [(task: InFlightStepRangeTask, waiterId: UInt64)] = []
        var inFlightIntervalsJoined: [StepInterval] = []
        var promotedCallbacks: [((@Sendable (ReadRequestPriority) -> Void)?, ReadRequestPriority)] = []

        if !missingAfterCache.isEmpty, let activeList = inFlightStepRangesByScope[scopeKey] {
            for exp in activeList where exp.isGraceExpired(nowMs: nowMs) {
                retireStepRangeTask(scopeKey: scopeKey, task: exp, recordWastedBytes: true)
            }
            var remainingMissing = missingAfterCache
            let candidates = (inFlightStepRangesByScope[scopeKey] ?? [])
                .filter { task in
                    !task.invalidated
                        && !task.finished
                        && !task.cancelledByGraceOrPolicy
                        && task.strength >= options.strength
                        && !task.isGraceExpired(nowMs: nowMs)
                }
                .sorted { lhs, rhs in
                    if lhs.strength != rhs.strength {
                        return lhs.strength > rhs.strength
                    }
                    let lhsOverlap = requestedInterval.intersection(lhs.interval)?.length ?? 0
                    let rhsOverlap = requestedInterval.intersection(rhs.interval)?.length ?? 0
                    if lhsOverlap != rhsOverlap {
                        return lhsOverlap > rhsOverlap
                    }
                    return lhs.taskId < rhs.taskId
                }

            var inFlightCoverage: [StepInterval] = []
            for task in candidates {
                if remainingMissing.isEmpty { break }
                guard remainingMissing.contains(where: { $0.intersects(task.interval) }) else { continue }

                let rejoinedDuringGrace = task.activeWaiterCount == 0 && task.graceStartedAtMs != nil
                if rejoinedDuringGrace {
                    task.graceTimerTask?.cancel()
                    task.graceTimerTask = nil
                    task.graceStartedAtMs = nil
                    task.graceExpiresAtMs = nil
                    stats.sharedReadHits += 1
                    stats.graceRejoinHits += 1
                } else {
                    stats.sharedReadHits += 1
                    stats.inFlightCoalescedHits += 1
                }
                task.activeWaiterCount += 1
                if options.priority < task.effectivePriority {
                    task.effectivePriority = options.priority
                    stats.priorityPromotionsCount += 1
                    promotedCallbacks.append((task.onPriorityPromoted, options.priority))
                }
                let waiterId = allocateWaiterId()
                joinedWaiters.append((task, waiterId))
                if let overlap = requestedInterval.intersection(task.interval) {
                    inFlightCoverage.append(overlap)
                }
                remainingMissing = remainingMissing.flatMap { $0.subtract([task.interval]) }
            }
            if !inFlightCoverage.isEmpty {
                inFlightIntervalsJoined = StepInterval.mergeDisjointOrAdjacent(inFlightCoverage)
            }
        }

        // Step 3: Dispatch ONLY missing delta intervals (never widen to full history).
        let missingDeltas = requestedInterval.subtract(cachedIntervalsUsed + inFlightIntervalsJoined)
        var createdTasks: [(task: InFlightStepRangeTask, waiterId: UInt64, interval: StepInterval, priority: ReadRequestPriority)] = []
        if !missingDeltas.isEmpty {
            let revStamp = currentRevisionStamp(targetHostId: scopeKey.targetHostId, resourceId: scopeKey.resourceId)
            let isHeavy = options.isHeavyResponse || (heavyResponseByteThreshold > 0 && options.estimatedResponseBytes >= heavyResponseByteThreshold)
            var list = inFlightStepRangesByScope[scopeKey] ?? []
            for delta in missingDeltas {
                let taskId = allocateTaskId()
                let waiterId = allocateWaiterId()
                let deltaTask = InFlightStepRangeTask(
                    taskId: taskId,
                    scopeKey: scopeKey,
                    interval: delta,
                    dispatchedRevision: revStamp,
                    strength: options.strength,
                    ttlMs: options.ttlMs,
                    allowsCompletedCacheWrite: options.allowsCompletedCacheWrite,
                    graceMs: max(0, options.graceMs),
                    estimatedResponseBytes: max(0, options.estimatedResponseBytes),
                    isHeavyResponse: isHeavy,
                    isSevereCongestion: options.isSevereCongestion,
                    effectivePriority: options.priority,
                    onPriorityPromoted: options.onPriorityPromoted
                )
                list.append(deltaTask)
                inFlightStepRangesById[taskId] = deltaTask
                createdTasks.append((deltaTask, waiterId, delta, options.priority))
                stats.totalDispatchedReads += 1
            }
            inFlightStepRangesByScope[scopeKey] = list
        }

        return StepRangePlan(
            cachedSteps: cachedSteps,
            cachedIntervalsUsed: cachedIntervalsUsed,
            joinedWaiters: joinedWaiters,
            inFlightIntervalsJoined: inFlightIntervalsJoined,
            createdTasks: createdTasks,
            promotedCallbacks: promotedCallbacks
        )
    }

    private func launchStepRangeExecutor<T: Sendable>(
        task: InFlightStepRangeTask,
        interval: StepInterval,
        initialPriority: ReadRequestPriority,
        stepIndexOf: @escaping @Sendable (T) -> Int,
        fetchDelta: @escaping @Sendable (StepInterval, ReadRequestPriority) async throws -> [T]
    ) {
        if task.cancelledByGraceOrPolicy || task.finished { return }
        let taskId = task.taskId
        let runner = Task.detached { [weak self] in
            do {
                let fetched = try await fetchDelta(interval, initialPriority)
                let indexed: [(Int, SendableBox)] = fetched.map { (stepIndexOf($0), SendableBox(value: $0)) }
                await self?.completeStepRangeTask(taskId: taskId, result: .success(indexed))
            } catch {
                await self?.completeStepRangeTask(taskId: taskId, result: .failure(error))
            }
        }
        task.underlyingTask = runner
    }

    private func completeStepRangeTask(taskId: UInt64, result: Result<[(Int, SendableBox)], Error>) {
        guard let task = inFlightStepRangesById[taskId] else { return }
        if task.finished || task.cancelledByGraceOrPolicy { return }
        task.finished = true
        task.graceTimerTask?.cancel()
        task.graceTimerTask = nil
        task.graceStartedAtMs = nil
        task.graceExpiresAtMs = nil
        removeStepRangeTaskByIdentity(scopeKey: task.scopeKey, taskId: taskId)

        let boxedResult: Result<[SendableBox], Error>
        switch result {
        case let .success(indexedSteps):
            boxedResult = .success(indexedSteps.map { $0.1 })
            if task.allowsCompletedCacheWrite {
                let revStillCurrent = !task.invalidated && isRevisionCurrent(
                    targetHostId: task.scopeKey.targetHostId,
                    resourceId: task.scopeKey.resourceId,
                    stamp: task.dispatchedRevision
                )
                if revStillCurrent {
                    let bucket = stepRangeCache[task.scopeKey.completedScopeKey] ?? StepRangeBucket()
                    // A skipped prefetch or a shortened page cannot cover the missing indices.
                    var received: [StepInterval] = []
                    for (idx, box) in indexedSteps where idx >= task.interval.startInclusive && idx < task.interval.endExclusive {
                        bucket.stepsByIndex[idx] = box
                        received.append(StepInterval(startInclusive: idx, endExclusive: idx + 1))
                    }
                    for interval in StepInterval.mergeDisjointOrAdjacent(received) {
                        bucket.cachedIntervals.append(
                            CachedStepInterval(
                                interval: interval,
                                completedAtMonotonicMs: monotonicClockMs(),
                                ttlMs: task.ttlMs,
                                dispatchedRevision: task.dispatchedRevision
                            )
                        )
                    }
                    stepRangeCache[task.scopeKey.completedScopeKey] = bucket
                } else {
                    stats.staleWritePreventedCount += 1
                }
            }
        case let .failure(err):
            boxedResult = .failure(err)
        }

        task.settledResult = boxedResult
        let waitersToResume = task.waiters
        task.waiters.removeAll()
        task.activeWaiterCount = 0
        for (_, cont) in waitersToResume {
            cont.resume(with: boxedResult)
        }
    }

    private func awaitStepRangeWaiters(
        waiters: [(task: InFlightStepRangeTask, waiterId: UInt64)],
        waiterDeadlineMs: Int64?,
        method: String
    ) async throws -> [[SendableBox]] {
        let waiterIds: [(taskId: UInt64, waiterId: UInt64)] = waiters.map { ($0.task.taskId, $0.waiterId) }
        var deadlineTask: Task<Void, Never>? = nil
        if let deadline = waiterDeadlineMs {
            let sleep = self.sleepMs
            deadlineTask = Task.detached { [weak self] in
                do {
                    try await sleep(max(1, deadline))
                    for w in waiterIds {
                        await self?.departStepRangeWaiter(
                            taskId: w.taskId,
                            waiterId: w.waiterId,
                            error: ReadWaiterTimeoutError(deadlineMs: deadline, method: method)
                        )
                    }
                } catch {
                    // Cancelled when all waiters complete.
                }
            }
        }
        defer { deadlineTask?.cancel() }

        return try await withTaskCancellationHandler {
            var results: [[SendableBox]] = []
            results.reserveCapacity(waiters.count)
            for (index, w) in waiters.enumerated() {
                do {
                    let list = try await self.awaitSingleStepRangeWaiter(task: w.task, waiterId: w.waiterId)
                    results.append(list)
                } catch {
                    if index + 1 < waiters.count {
                        let remaining = Array(waiters[(index + 1)...])
                        self.releaseUnattachedStepRangeWaiters(remaining)
                    }
                    throw error
                }
            }
            return results
        } onCancel: {
            Task { [weak self] in
                for w in waiterIds {
                    await self?.departStepRangeWaiter(
                        taskId: w.taskId,
                        waiterId: w.waiterId,
                        error: CancellationError()
                    )
                }
            }
        }
    }

    private func releaseUnattachedStepRangeWaiters(_ remaining: [(task: InFlightStepRangeTask, waiterId: UInt64)]) {
        for w in remaining {
            if let cont = w.task.waiters.removeValue(forKey: w.waiterId) {
                cont.resume(throwing: CancellationError())
                handleStepRangeWaiterCountDrop(task: w.task)
            } else if !w.task.finished && !w.task.cancelledByGraceOrPolicy {
                handleStepRangeWaiterCountDrop(task: w.task)
            }
        }
    }

    private func awaitSingleStepRangeWaiter(task: InFlightStepRangeTask, waiterId: UInt64) async throws -> [SendableBox] {
        try await withCheckedThrowingContinuation { continuation in
            if let settled = task.settledResult {
                continuation.resume(with: settled)
            } else if task.cancelledByGraceOrPolicy {
                continuation.resume(throwing: CancellationError())
            } else if Task.isCancelled {
                continuation.resume(throwing: CancellationError())
                self.handleStepRangeWaiterCountDrop(task: task)
            } else {
                task.waiters[waiterId] = continuation
            }
        }
    }

    private func departStepRangeWaiter(taskId: UInt64, waiterId: UInt64, error: Error) {
        guard let task = inFlightStepRangesById[taskId] else { return }
        guard let cont = task.waiters.removeValue(forKey: waiterId) else { return }
        cont.resume(throwing: error)
        handleStepRangeWaiterCountDrop(task: task)
    }

    private func handleStepRangeWaiterCountDrop(task: InFlightStepRangeTask) {
        if task.activeWaiterCount > 0 {
            task.activeWaiterCount -= 1
        }
        if task.finished || task.cancelledByGraceOrPolicy || task.activeWaiterCount > 0 {
            return
        }
        let immediateCancel = task.graceMs <= 0
            || task.isHeavyResponse
            || task.isSevereCongestion
            || severeCongestionActive
            || task.invalidated
        if immediateCancel {
            retireStepRangeTask(scopeKey: task.scopeKey, task: task, recordWastedBytes: true)
        } else {
            let nowMs = monotonicClockMs()
            task.graceStartedAtMs = nowMs
            task.graceExpiresAtMs = nowMs + task.graceMs
            task.graceTimerTask?.cancel()
            let scheduledGrace = task.graceMs
            let sleep = self.sleepMs
            let targetTaskId = task.taskId
            task.graceTimerTask = Task.detached { [weak self] in
                do {
                    try await sleep(scheduledGrace)
                    await self?.handleStepRangeGraceExpired(taskId: targetTaskId)
                } catch {
                    // Cancelled on rejoin or completion.
                }
            }
        }
    }

    private func handleStepRangeGraceExpired(taskId: UInt64) {
        guard let task = inFlightStepRangesById[taskId] else { return }
        if task.activeWaiterCount > 0 || task.finished || task.cancelledByGraceOrPolicy {
            return
        }
        guard let expiresAt = task.graceExpiresAtMs, monotonicClockMs() >= expiresAt else {
            return
        }
        retireStepRangeTask(scopeKey: task.scopeKey, task: task, recordWastedBytes: true)
    }

    private func retireStepRangeTask(scopeKey: StepRangeScopeKey, task: InFlightStepRangeTask, recordWastedBytes: Bool) {
        if task.cancelledByGraceOrPolicy { return }
        task.cancelledByGraceOrPolicy = true
        task.graceTimerTask?.cancel()
        task.graceTimerTask = nil
        task.graceStartedAtMs = nil
        task.graceExpiresAtMs = nil
        removeStepRangeTaskByIdentity(scopeKey: scopeKey, taskId: task.taskId)
        task.underlyingTask?.cancel()
        let remaining = task.waiters
        task.waiters.removeAll()
        for (_, cont) in remaining {
            cont.resume(throwing: CancellationError())
        }
        if recordWastedBytes && task.estimatedResponseBytes > 0 {
            stats.wastedCancelBytes += task.estimatedResponseBytes
        }
    }

    private func removeStepRangeTaskByIdentity(scopeKey: StepRangeScopeKey, taskId: UInt64) {
        inFlightStepRangesById.removeValue(forKey: taskId)
        if var list = inFlightStepRangesByScope[scopeKey] {
            list.removeAll { $0.taskId == taskId }
            if list.isEmpty {
                inFlightStepRangesByScope.removeValue(forKey: scopeKey)
            } else {
                inFlightStepRangesByScope[scopeKey] = list
            }
        }
    }

    // MARK: - Data Revision Invalidation

    public func invalidateResource(
        targetHostId: String,
        resourceId: String,
        reason: ReadInvalidationReason
    ) {
        let scope = ResourceScope(targetHostId: targetHostId, resourceId: resourceId)
        resourceRevisionByScope[scope] = (resourceRevisionByScope[scope] ?? 0) + 1

        let keysToRemove = completedCache.compactMap { (k, v) in
            (v.targetHostId == targetHostId && v.resourceId == resourceId) ? k : nil
        }
        for k in keysToRemove { removeCompletedCacheKey(k) }

        let stepKeysToRemove = stepRangeCache.keys.filter {
            $0.targetHostId == targetHostId && $0.resourceId == resourceId
        }
        for k in stepKeysToRemove { stepRangeCache.removeValue(forKey: k) }

        for task in Array(inFlightById.values) {
            let ck = task.key.completedCacheKey
            if ck.targetHostId == targetHostId && ck.resourceId == resourceId {
                task.invalidated = true
                if reason.cancelsInFlightImmediately {
                    retireTask(key: task.key, task: task, recordWastedBytes: true)
                }
            }
        }
        for task in Array(inFlightStepRangesById.values) {
            if task.scopeKey.targetHostId == targetHostId && task.scopeKey.resourceId == resourceId {
                task.invalidated = true
                if reason.cancelsInFlightImmediately {
                    retireStepRangeTask(scopeKey: task.scopeKey, task: task, recordWastedBytes: true)
                }
            }
        }
    }

    public func invalidateHost(
        targetHostId: String,
        reason: ReadInvalidationReason
    ) {
        hostRevisionByHost[targetHostId] = (hostRevisionByHost[targetHostId] ?? 0) + 1

        let keysToRemove = completedCache.compactMap { (k, v) in
            v.targetHostId == targetHostId ? k : nil
        }
        for k in keysToRemove { removeCompletedCacheKey(k) }

        let stepKeysToRemove = stepRangeCache.keys.filter { $0.targetHostId == targetHostId }
        for k in stepKeysToRemove { stepRangeCache.removeValue(forKey: k) }

        for task in Array(inFlightById.values) {
            if task.key.completedCacheKey.targetHostId == targetHostId {
                task.invalidated = true
                if reason.cancelsInFlightImmediately {
                    retireTask(key: task.key, task: task, recordWastedBytes: true)
                }
            }
        }
        for task in Array(inFlightStepRangesById.values) {
            if task.scopeKey.targetHostId == targetHostId {
                task.invalidated = true
                if reason.cancelsInFlightImmediately {
                    retireStepRangeTask(scopeKey: task.scopeKey, task: task, recordWastedBytes: true)
                }
            }
        }
    }

    public func invalidateAll(reason: ReadInvalidationReason) {
        globalRevision += 1
        completedCache.removeAll()
        completedCacheOrder.removeAll()
        stepRangeCache.removeAll()

        for task in Array(inFlightById.values) {
            task.invalidated = true
            if reason.cancelsInFlightImmediately {
                retireTask(key: task.key, task: task, recordWastedBytes: true)
            }
        }
        for task in Array(inFlightStepRangesById.values) {
            task.invalidated = true
            if reason.cancelsInFlightImmediately {
                retireStepRangeTask(scopeKey: task.scopeKey, task: task, recordWastedBytes: true)
            }
        }
    }

    // MARK: - Helpers

    private func allocateTaskId() -> UInt64 {
        let id = nextTaskId
        nextTaskId &+= 1
        return id
    }

    private func allocateWaiterId() -> UInt64 {
        let id = nextWaiterId
        nextWaiterId &+= 1
        return id
    }

    private func currentRevisionStamp(targetHostId: String, resourceId: String) -> DataRevisionStamp {
        DataRevisionStamp(
            globalRevision: globalRevision,
            hostRevision: hostRevisionByHost[targetHostId] ?? 0,
            resourceRevision: resourceRevisionByScope[ResourceScope(targetHostId: targetHostId, resourceId: resourceId)] ?? 0
        )
    }

    private func isRevisionCurrent(targetHostId: String, resourceId: String, stamp: DataRevisionStamp) -> Bool {
        currentRevisionStamp(targetHostId: targetHostId, resourceId: resourceId) == stamp
    }

    private func putCompletedCache(key: ReadCompletedCacheKey, entry: CompletedCacheEntry) {
        if completedCache[key] == nil {
            if completedCache.count >= maxCompletedCacheEntries, let oldest = completedCacheOrder.first {
                completedCacheOrder.removeFirst()
                completedCache.removeValue(forKey: oldest)
            }
            completedCacheOrder.append(key)
        }
        completedCache[key] = entry
    }

    private func removeCompletedCacheKey(_ key: ReadCompletedCacheKey) {
        completedCache.removeValue(forKey: key)
        if let idx = completedCacheOrder.firstIndex(of: key) {
            completedCacheOrder.remove(at: idx)
        }
    }

    private nonisolated func idxInRange(_ idx: Int, _ interval: StepInterval) -> Bool {
        idx >= interval.startInclusive && idx < interval.endExclusive
    }

    private nonisolated func runOutsideActor<T: Sendable>(
        _ block: @escaping @Sendable () async throws -> T
    ) async throws -> T {
        try await block()
    }
}
