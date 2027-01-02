import Foundation

/// Aggregated byte and request counts for one channel or traffic category.
public struct DeveloperTrafficBucket: Sendable, Equatable, Identifiable {
    public var id: String { key }
    public let key: String
    public let uploadBytes: Int64
    public let downloadBytes: Int64
    public let requests: Int64

    public var totalBytes: Int64 { uploadBytes + downloadBytes }

    public init(key: String, uploadBytes: Int64 = 0, downloadBytes: Int64 = 0, requests: Int64 = 0) {
        self.key = key
        self.uploadBytes = uploadBytes
        self.downloadBytes = downloadBytes
        self.requests = requests
    }
}

/// Immutable snapshot of session-wide network traffic counters bridged from KMP `SessionTrafficSnapshot`.
public struct DeveloperSessionTrafficSnapshot: Sendable, Equatable {
    public let startedAtEpochMs: Int64
    public let uploadBytes: Int64
    public let downloadBytes: Int64
    public let requestCount: Int64
    public let largeTransferCount: Int64
    public let maxRequestBytes: Int64
    public let maxResponseBytes: Int64
    public let byChannel: [DeveloperTrafficBucket]
    public let byCategory: [DeveloperTrafficBucket]

    public var totalBytes: Int64 { uploadBytes + downloadBytes }

    public init(
        startedAtEpochMs: Int64 = 0,
        uploadBytes: Int64 = 0,
        downloadBytes: Int64 = 0,
        requestCount: Int64 = 0,
        largeTransferCount: Int64 = 0,
        maxRequestBytes: Int64 = 0,
        maxResponseBytes: Int64 = 0,
        byChannel: [DeveloperTrafficBucket] = [],
        byCategory: [DeveloperTrafficBucket] = []
    ) {
        self.startedAtEpochMs = startedAtEpochMs
        self.uploadBytes = uploadBytes
        self.downloadBytes = downloadBytes
        self.requestCount = requestCount
        self.largeTransferCount = largeTransferCount
        self.maxRequestBytes = maxRequestBytes
        self.maxResponseBytes = maxResponseBytes
        self.byChannel = byChannel
        self.byCategory = byCategory
    }
}

/// Immutable L1/L2 cache hit-rate snapshot bridged from KMP `CacheHitCountersSnapshot`.
public struct DeveloperCacheHitCountersSnapshot: Sendable, Equatable {
    public let l1Hits: Int64
    public let l2Hits: Int64
    public let misses: Int64

    public var totalLookups: Int64 { l1Hits + l2Hits + misses }
    public var hitRatePercent: Int {
        guard totalLookups > 0 else { return 0 }
        return Int(((l1Hits + l2Hits) * 100) / totalLookups)
    }

    public init(l1Hits: Int64 = 0, l2Hits: Int64 = 0, misses: Int64 = 0) {
        self.l1Hits = l1Hits
        self.l2Hits = l2Hits
        self.misses = misses
    }
}

/// Local projection/step cache size summary bridged from KMP `ProjectionCacheStats`.
public struct DeveloperProjectionCacheStats: Sendable, Equatable {
    public let inMemoryStepSessions: Int
    public let persistedStepSessions: Int
    public let persistedStepBytes: Int64

    public init(inMemoryStepSessions: Int = 0, persistedStepSessions: Int = 0, persistedStepBytes: Int64 = 0) {
        self.inMemoryStepSessions = inMemoryStepSessions
        self.persistedStepSessions = persistedStepSessions
        self.persistedStepBytes = persistedStepBytes
    }
}

/// Filter presets for the Developer Options protocol log viewer, matching KMP `DeveloperProtocolLogFilter`.
public enum DeveloperProtocolLogFilter: String, CaseIterable, Sendable, Identifiable {
    case all = "All"
    case netTransfer = "NetTransfer"
    case stepSync = "StepSync"
    case chatSend = "ChatSend"
    case error = "Error"

    public var id: String { rawValue }
    public var label: String { rawValue }

    public func matches(_ line: String) -> Bool {
        let lower = line.lowercased()
        switch self {
        case .all:
            return true
        case .netTransfer:
            return lower.contains("nettransfer") || lower.contains("large transfers") || line.contains("MB")
        case .stepSync:
            return lower.contains("stepsync") || lower.contains("cloudlist") || lower.contains("stream")
        case .chatSend:
            return lower.contains("chatsend") || lower.contains("cloudsend") || lower.contains("sendmsg") || lower.contains("startcascade")
        case .error:
            return lower.contains("fail") ||
                lower.contains("err=") ||
                lower.contains("timeout") ||
                lower.contains("unauthorized") ||
                lower.contains("throw") ||
                lower.contains("exhausted") ||
                lower.contains("http-4") ||
                lower.contains("http-5") ||
                lower.contains("dead")
        }
    }

    public static func filter(_ entries: [String], filter: DeveloperProtocolLogFilter, query: String) -> [String] {
        let needle = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return entries.filter { line in
            filter.matches(line) && (needle.isEmpty || line.lowercased().contains(needle))
        }
    }
}

/// Result of one Version tap in About for unlocking Developer Options (5 rapid taps).
public struct DeveloperUnlockTapOutcome: Sendable, Equatable {
    public let tapCount: Int
    public let remainingTaps: Int
    public let didUnlockNow: Bool
    public let shouldShowCountdown: Bool
}

/// 5-tap Version unlock state machine mirroring KMP `DeveloperUnlockTapTracker`.
public struct DeveloperUnlockTapTracker: Sendable {
    public static let requiredTaps: Int = 5
    public static let tapWindowSeconds: TimeInterval = 2.0
    public static let countdownStartTap: Int = 3

    private let requiredTaps: Int
    private let windowSeconds: TimeInterval
    private let countdownStartTap: Int
    private var tapCount: Int = 0
    private var lastTapAt: TimeInterval?

    public init(
        requiredTaps: Int = DeveloperUnlockTapTracker.requiredTaps,
        windowSeconds: TimeInterval = DeveloperUnlockTapTracker.tapWindowSeconds,
        countdownStartTap: Int = DeveloperUnlockTapTracker.countdownStartTap
    ) {
        self.requiredTaps = requiredTaps
        self.windowSeconds = windowSeconds
        self.countdownStartTap = countdownStartTap
    }

    public mutating func registerTap(now: TimeInterval, alreadyUnlocked: Bool) -> DeveloperUnlockTapOutcome {
        if alreadyUnlocked {
            tapCount = 0
            lastTapAt = now
            return DeveloperUnlockTapOutcome(
                tapCount: 0,
                remainingTaps: 0,
                didUnlockNow: false,
                shouldShowCountdown: false
            )
        }
        if let prev = lastTapAt, now >= prev, (now - prev) <= windowSeconds {
            tapCount += 1
        } else {
            tapCount = 1
        }
        lastTapAt = now
        if tapCount >= requiredTaps {
            tapCount = 0
            return DeveloperUnlockTapOutcome(
                tapCount: requiredTaps,
                remainingTaps: 0,
                didUnlockNow: true,
                shouldShowCountdown: false
            )
        }
        let remaining = max(1, requiredTaps - tapCount)
        return DeveloperUnlockTapOutcome(
            tapCount: tapCount,
            remainingTaps: remaining,
            didUnlockNow: false,
            shouldShowCountdown: tapCount >= countdownStartTap
        )
    }

    public mutating func reset() {
        tapCount = 0
        lastTapAt = nil
    }
}

/// Shared byte-size formatter matching KMP `NetworkTransferDiagnostics.formatByteSize`.
public enum DeveloperByteFormatter {
    public static let oneMiB: Int64 = 1_048_576
    public static let oneKiB: Int64 = 1_024

    public static func format(_ bytes: Int64) -> String {
        let safe = max(0, bytes)
        if safe >= oneMiB {
            let tenths = (safe * 10 + oneMiB / 2) / oneMiB
            return "\(tenths / 10).\(tenths % 10)MB"
        }
        if safe >= oneKiB {
            let tenths = (safe * 10 + oneKiB / 2) / oneKiB
            return "\(tenths / 10).\(tenths % 10)KB"
        }
        return "\(safe)B"
    }
}
