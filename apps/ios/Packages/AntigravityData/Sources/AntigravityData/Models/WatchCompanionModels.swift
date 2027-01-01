import Foundation

// MARK: - Apple Watch Companion Verification & Domain Enums (Forward-Compatible)

/// Deterministic Apple Watch visual verification scenes (`W01` .. `W08`).
public enum WatchVerifySceneCase: String, ResilientStringEnum, CaseIterable, Identifiable {
    case sessions = "W01_SESSIONS"
    case devices = "W02_DEVICES"
    case chatStream = "W03_CHAT_STREAM"
    case artifactSummary = "W04_ARTIFACT_SUMMARY"
    case changedFilesCompact = "W05_CHANGED_FILES_COMPACT"
    case changedFilesGrouped = "W06_CHANGED_FILES_GROUPED"
    case voiceInput = "W07_VOICE_INPUT"
    case approvalNotification = "W08_APPROVAL_NOTIFICATION"

    public var id: String { rawValue }
    public static var unknownFallback: WatchVerifySceneCase { .sessions }
}

/// Session lifecycle badge shown on Apple Watch session rows (`W01`) and chat headers (`W03`).
public enum WatchSessionStatus: String, ResilientStringEnum, CaseIterable {
    case waitingApproval
    case running
    case done
    case error
    case idle

    public static var unknownFallback: WatchSessionStatus { .idle }
}

/// Hardware / runtime icon category for devices listed on `W02_DEVICES`.
public enum WatchDeviceKind: String, ResilientStringEnum, CaseIterable {
    case laptop
    case cloud
    case desktop
    case allHosts

    public static var unknownFallback: WatchDeviceKind { .laptop }

    public var sfSymbolName: String {
        switch self {
        case .laptop: return "laptopcomputer"
        case .cloud: return "cloud"
        case .desktop: return "display"
        case .allHosts: return "rectangle.stack"
        }
    }
}

/// Inline text span emphasis used inside Watch artifact summary key points (`W04`).
public enum WatchStyledSpanKind: String, ResilientStringEnum, CaseIterable {
    case plain
    case code
    case metricHighlight

    public static var unknownFallback: WatchStyledSpanKind { .plain }
}

/// Compact file diff status letter (`A` / `M` / `D` / `R`) shown in Watch Changed Files (`W05`, `W06`).
public enum WatchFileStatusLetter: String, ResilientStringEnum, CaseIterable {
    case added = "A"
    case modified = "M"
    case deleted = "D"
    case renamed = "R"

    public static var unknownFallback: WatchFileStatusLetter { .modified }
}

/// Deep-link target when handing off a Watch screen to iPhone (`W04`, `W05`, `W06`).
public enum WatchPhoneHandoffTarget: String, ResilientStringEnum, CaseIterable {
    case chat
    case artifact
    case changes

    public static var unknownFallback: WatchPhoneHandoffTarget { .chat }
}

/// Primary CTA shown on Watch Artifact Summary (`W04`): `See changes` (Walkthrough) or `Proceed` (Implementation Plan).
public enum WatchArtifactPrimaryAction: String, ResilientStringEnum, CaseIterable {
    case seeChanges
    case proceed

    public static var unknownFallback: WatchArtifactPrimaryAction { .seeChanges }

    public var buttonTitle: String {
        switch self {
        case .seeChanges: return "See changes"
        case .proceed: return "Proceed"
        }
    }
}

/// Action kinds dispatched from Apple Watch back to the paired iPhone companion over `WatchConnectivity`.
public enum WatchRemoteCommandKind: String, ResilientStringEnum, CaseIterable {
    case selectDevice
    case approveCommand
    case denyCommand
    case sendVoiceReply
    case createVoiceTask
    case proceedPlan
    case acceptAllChanges
    case openOnPhone
    case requestRefresh
    case fetchSessionDetail
    /// The conversation was opened on the Watch, up to `WatchRemoteCommand.stepIndex`.
    case markRead
    /// An answer to the question `WatchRemoteCommand.approvalRequestId`: `answers`, or `text` in own words.
    /// An older iPhone reads this as `requestRefresh` and accepts it, so only an ack with
    /// `answeredRequestId` means that the answer arrived.
    case answerQuestion

    public static var unknownFallback: WatchRemoteCommandKind { .requestRefresh }

    /// Approval-class actions require an unlocked Apple Watch worn on the user's wrist.
    public var requiresWristUnlockApproval: Bool {
        switch self {
        case .approveCommand, .proceedPlan, .acceptAllChanges:
            return true
        case .selectDevice, .denyCommand, .sendVoiceReply, .createVoiceTask, .openOnPhone, .requestRefresh, .fetchSessionDetail, .markRead,
             .answerQuestion:
            return false
        }
    }

    /// Approval-class actions (Allow, Deny, Proceed, Accept all) and answers require a live end-to-end path
    /// (`Watch <-> iPhone <-> internet <-> host`) and must NEVER queue via `transferUserInfo`.
    public var requiresLivePathOnly: Bool {
        switch self {
        case .approveCommand, .denyCommand, .proceedPlan, .acceptAllChanges, .answerQuestion:
            return true
        case .selectDevice, .sendVoiceReply, .createVoiceTask, .openOnPhone, .requestRefresh, .fetchSessionDetail, .markRead:
            return false
        }
    }

    /// Commands that may honestly queue while offline: messages (`Queued` -> normal / `Not sent`), and what was read.
    public var allowsOfflineQueueing: Bool {
        switch self {
        case .sendVoiceReply, .createVoiceTask, .markRead:
            return true
        case .selectDevice, .approveCommand, .denyCommand, .proceedPlan, .acceptAllChanges, .openOnPhone, .requestRefresh, .fetchSessionDetail,
             .answerQuestion:
            return false
        }
    }
}

/// Unified end-to-end connectivity state for Apple Watch (`Watch <-> iPhone <-> internet <-> host`).
/// One resolved state drives the `W01` top chip, cached rows, `W02` Devices diagnostic card,
/// `W08` locked approval dock, `W07` voice chip, and `W03` queued bubble copy.
public enum WatchLinkState: Equatable, Hashable, Sendable {
    case ok
    case hostOffline(hostName: String)
    /// The computer, or the relay in front of it, refuses the sign-in. It isn't offline, and waiting doesn't help.
    case signInNeeded
    case phoneNoNetwork
    case phoneUnreachable

    /// Single source of truth priority order:
    /// 1. `WCSession` not reachable -> `.phoneUnreachable` (even if a cached snapshot says otherwise)
    /// 2. Snapshot's `phoneOnline == false` -> `.phoneNoNetwork`
    /// 3. Target session/active host out of reach -> `.signInNeeded` when it refuses the sign-in, else `.hostOffline`
    /// 4. Otherwise `.ok`
    public static func resolve(
        isPhoneReachable: Bool,
        phoneOnline: Bool,
        hostOnline: Bool,
        hostName: String,
        needsSignIn: Bool = false
    ) -> WatchLinkState {
        if !isPhoneReachable {
            return .phoneUnreachable
        }
        if !phoneOnline {
            return .phoneNoNetwork
        }
        if !hostOnline {
            if needsSignIn { return .signInNeeded }
            let trimmed = hostName.trimmingCharacters(in: .whitespacesAndNewlines)
            return .hostOffline(hostName: trimmed.isEmpty ? "Host" : trimmed)
        }
        return .ok
    }

    public var isOk: Bool {
        if case .ok = self { return true }
        return false
    }

    public var isPhoneLevelBreak: Bool {
        switch self {
        case .phoneUnreachable, .phoneNoNetwork:
            return true
        case .ok, .hostOffline, .signInNeeded:
            return false
        }
    }

    public var isBlockedForApproval: Bool {
        !isOk
    }

    public var topChipSymbolName: String? {
        switch self {
        case .phoneUnreachable: return "iphone.slash"
        case .phoneNoNetwork: return "wifi.slash"
        case .ok, .hostOffline, .signInNeeded: return nil
        }
    }

    public var approvalBlockedSymbolName: String {
        switch self {
        case .phoneUnreachable: return "iphone.slash"
        case .phoneNoNetwork: return "wifi.slash"
        case .hostOffline: return "laptopcomputer.slash"
        case .signInNeeded: return "person.crop.circle.badge.exclamationmark"
        case .ok: return "lock.fill"
        }
    }
}

/// Delivery lifecycle state for messages queued while Apple Watch or iPhone is offline.
public enum WatchQueuedDeliveryState: String, ResilientStringEnum, CaseIterable {
    case queued
    case delivered
    case failed

    public static var unknownFallback: WatchQueuedDeliveryState { .queued }
}

/// iPhone-reported delivery status for a Watch-originated queued message command ID.
public struct WatchQueuedMessageStatus: Codable, Sendable, Equatable, Hashable, Identifiable {
    public var id: String { commandId }
    public var commandId: String
    public var cascadeId: String?
    public var state: WatchQueuedDeliveryState
    public var updatedAt: Date

    public init(
        commandId: String,
        cascadeId: String? = nil,
        state: WatchQueuedDeliveryState,
        updatedAt: Date = Date()
    ) {
        self.commandId = commandId
        self.cascadeId = cascadeId
        self.state = state
        self.updatedAt = updatedAt
    }
}

/// Synchronous reply payload returned from iPhone `WCSession` `replyHandler` for live commands.
public struct WatchCommandAck: Codable, Sendable, Equatable {
    public var accepted: Bool
    public var reason: String?
    public var updatedSnapshot: WatchCompanionSnapshot?
    public var sessionDetail: WatchSessionSnapshot?
    public var detailFailure: WatchDetailFailure?
    /// Identifies this content, so an unchanged conversation is not sent again on the next refresh.
    public var detailStamp: Int?
    /// The question the computer got an answer to. Only this says that `.answerQuestion` worked.
    public var answeredRequestId: String?

    public init(
        accepted: Bool,
        reason: String? = nil,
        updatedSnapshot: WatchCompanionSnapshot? = nil,
        sessionDetail: WatchSessionSnapshot? = nil,
        detailFailure: WatchDetailFailure? = nil,
        detailStamp: Int? = nil,
        answeredRequestId: String? = nil
    ) {
        self.accepted = accepted
        self.reason = reason
        self.updatedSnapshot = updatedSnapshot
        self.sessionDetail = sessionDetail
        self.detailFailure = detailFailure
        self.detailStamp = detailStamp
        self.answeredRequestId = answeredRequestId
    }
}

/// Real-time 3-state voice lifecycle plus audio-interruption pause/resume (`W07_VOICE_INPUT`).
public enum WatchVoiceSessionPhase: String, ResilientStringEnum, CaseIterable {
    case listening
    case thinking
    case speaking
    case interrupted
    case idle

    public static var unknownFallback: WatchVoiceSessionPhase { .idle }

    public var displayLabel: String {
        switch self {
        case .listening: return "Listening"
        case .thinking: return "Thinking"
        case .speaking: return "Talking"
        case .interrupted: return "Paused"
        case .idle: return "Ready"
        }
    }
}

/// Purpose tag for Watch -> iPhone native `SFSpeechRecognizer` audio transcription requests (Path A).
public enum WatchVoiceCapturePurpose: String, ResilientStringEnum, CaseIterable {
    case dictatePrompt
    case approvalConfirmation

    public static var unknownFallback: WatchVoiceCapturePurpose { .dictatePrompt }
}

/// Deterministic spoken approval intent parsed from bilingual transcripts ("yes/允许" vs "no/拒绝").
public enum WatchVoiceApprovalIntent: String, ResilientStringEnum, CaseIterable {
    case approve
    case deny
    case none

    public static var unknownFallback: WatchVoiceApprovalIntent { .none }
}

/// Risk tier classifying pending Watch command approvals (`W08`) to gate `Always allow` and spoken `Yes / No`.
public enum WatchApprovalRiskLevel: String, ResilientStringEnum, CaseIterable {
    case low
    case standard
    case high

    public static var unknownFallback: WatchApprovalRiskLevel { .standard }

    public var badgeTitle: String {
        switch self {
        case .low: return "Low risk"
        case .standard: return "Standard"
        case .high: return "High risk"
        }
    }

    /// Only read-only / test / lint commands may unlock `Always allow` or guarded spoken confirmation on Watch.
    public var allowsAlwaysAllow: Bool { self == .low }
    public var allowsVoiceConfirmation: Bool { self == .low }
}

/// Grant duration selected on `W08` Watch approval cards.
public enum WatchApprovalGrantScope: String, ResilientStringEnum, CaseIterable {
    case once
    case session
    case always

    public static var unknownFallback: WatchApprovalGrantScope { .once }
}

/// Complication, Smart Stack, and Action Button deep-link destinations (`pocketion-watch://...`).
public enum WatchDeepLinkRoute: Equatable, Hashable, Sendable {
    case home
    case devices
    case newVoiceTask
    case voiceReply(cascadeId: String)
    case session(cascadeId: String)
    case approval(cascadeId: String?)

    public var url: URL {
        switch self {
        case .home:
            return URL(string: "\(WatchConnectivityCodec.complicationDeepLinkScheme)://home")!
        case .devices:
            return URL(string: "\(WatchConnectivityCodec.complicationDeepLinkScheme)://devices")!
        case .newVoiceTask:
            return URL(string: "\(WatchConnectivityCodec.complicationDeepLinkScheme)://voice")!
        case .voiceReply(let cascadeId):
            let encoded = cascadeId.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? cascadeId
            return URL(string: "\(WatchConnectivityCodec.complicationDeepLinkScheme)://voice/\(encoded)")!
        case .session(let cascadeId):
            let encoded = cascadeId.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? cascadeId
            return URL(string: "\(WatchConnectivityCodec.complicationDeepLinkScheme)://session/\(encoded)")!
        case .approval(let cascadeId):
            if let cascadeId, !cascadeId.isEmpty {
                let encoded = cascadeId.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? cascadeId
                return URL(string: "\(WatchConnectivityCodec.complicationDeepLinkScheme)://approval/\(encoded)")!
            }
            return URL(string: "\(WatchConnectivityCodec.complicationDeepLinkScheme)://approval")!
        }
    }

    public static let defaultNotificationActionIdentifier = "com.apple.UNNotificationDefaultActionIdentifier"
    public static let dismissNotificationActionIdentifier = "com.apple.UNNotificationDismissActionIdentifier"

    public static func parse(url: URL) -> WatchDeepLinkRoute? {
        guard let scheme = url.scheme?.lowercased(),
              scheme == WatchConnectivityCodec.complicationDeepLinkScheme
                || scheme == "pocketion"
                || scheme == "pocketagy-watch"
                || scheme == "pocketagy" else {
            return nil
        }
        let host = (url.host ?? "").lowercased()
        let trimmedPath = url.path.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        let fullArg = trimmedPath.isEmpty ? nil : trimmedPath

        switch host {
        case "voice", "new-voice", "dictate":
            if let fullArg, !fullArg.isEmpty, fullArg.lowercased() != "new" {
                return .voiceReply(cascadeId: fullArg)
            }
            return .newVoiceTask
        case "approval", "approve":
            return .approval(cascadeId: fullArg)
        case "session", "cascade", "c", "chat":
            if let fullArg, !fullArg.isEmpty {
                return .session(cascadeId: fullArg)
            }
            return .home
        case "devices":
            return .devices
        case "home", "agents", "":
            return .home
        default:
            return nil
        }
    }

    /// Resolves the watchOS destination when the user taps a mirrored notification or quick-reply action.
    public static func fromNotification(
        userInfo: [AnyHashable: Any],
        categoryIdentifier: String,
        actionIdentifier: String
    ) -> WatchDeepLinkRoute? {
        guard actionIdentifier != dismissNotificationActionIdentifier else { return nil }
        let cascadeId = (userInfo["cascadeId"] as? String)?
            .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        switch actionIdentifier {
        case WatchConnectivityCodec.replyVoiceActionIdentifier:
            return cascadeId.isEmpty ? .newVoiceTask : .voiceReply(cascadeId: cascadeId)
        case defaultNotificationActionIdentifier:
            if categoryIdentifier == WatchConnectivityCodec.approvalNotificationCategory {
                return .approval(cascadeId: cascadeId.isEmpty ? nil : cascadeId)
            }
            return cascadeId.isEmpty ? .home : .session(cascadeId: cascadeId)
        default:
            return nil
        }
    }
}

/// Pure-Swift authorization contract implemented on watchOS via `LAContext`
/// (`LAPolicy.deviceOwnerAuthenticationWithWristDetection`) so approval actions require
/// an unlocked Apple Watch worn on the user's wrist.
public protocol WatchWristUnlockAuthorizing: Sendable {
    func verifyUnlockedOnWrist(reason: String) async -> Bool
}

/// Deterministic test/verification verifier representing an unlocked Apple Watch on wrist.
public struct AlwaysAuthorizedWristVerifier: WatchWristUnlockAuthorizing {
    public init() {}

    public func verifyUnlockedOnWrist(reason: String) async -> Bool {
        true
    }
}

/// Deterministic test/verification verifier representing a locked or off-wrist Apple Watch.
public struct LockedOffWristVerifier: WatchWristUnlockAuthorizing {
    public init() {}

    public func verifyUnlockedOnWrist(reason: String) async -> Bool {
        false
    }
}

// MARK: - Apple Watch Compact Snapshot Models

/// Paired host or Cloud runtime entry rendered on `W02_DEVICES`.
public struct WatchDeviceSnapshot: Codable, Sendable, Equatable, Identifiable, Hashable {
    public var id: String
    public var name: String
    public var kind: WatchDeviceKind
    public var isOnline: Bool
    public var runningCount: Int
    public var lastSeenLabel: String?
    public var isSelected: Bool
    /// It is there, and refuses the sign-in. An older iPhone doesn't say so.
    public var needsSignIn: Bool?

    public init(
        id: String,
        name: String,
        kind: WatchDeviceKind,
        isOnline: Bool,
        runningCount: Int = 0,
        lastSeenLabel: String? = nil,
        isSelected: Bool = false,
        needsSignIn: Bool? = nil
    ) {
        self.id = id
        self.name = name
        self.kind = kind
        self.isOnline = isOnline
        self.runningCount = runningCount
        self.lastSeenLabel = lastSeenLabel
        self.isSelected = isSelected
        self.needsSignIn = needsSignIn
    }

    public var subtitleText: String {
        if isOnline {
            if runningCount > 0 {
                return "Online · \(runningCount) running"
            }
            return "Online · Idle"
        }
        if let lastSeenLabel, !lastSeenLabel.isEmpty {
            return "Offline · \(lastSeenLabel)"
        }
        return "Offline"
    }
}

/// Compact chat turn bubble rendered on `W03_CHAT_STREAM`.
public struct WatchChatBubbleItem: Codable, Sendable, Equatable, Identifiable, Hashable {
    public var id: String
    public var isUser: Bool
    public var isVoiceInput: Bool
    public var text: String
    public var deliveryState: WatchQueuedDeliveryState?
    public var queuedReason: String?
    public var commandId: String?
    public var queuedAt: Date?
    /// Position in the conversation. `nil` for messages iPhone has not confirmed.
    public var stepIndex: Int?
    /// The full text is longer than what was sent to the Watch.
    public var isTruncated: Bool
    /// What the agent did between the message before and this one.
    public var work: WatchWorkLine?
    /// Parts of a reply that aren't text, in the order of their `WatchReplyRow.placeholder` in `text`.
    /// Under a message of the person: what was sent along.
    public var rows: [WatchReplyRow]?
    /// Commands and names in the text of a message of the person: /plan, @limiter.go
    public var names: [String]?
    /// Length of the full text, for the card of a long one.
    public var wordCount: Int?
    public var lineCount: Int?

    private enum CodingKeys: String, CodingKey {
        case id, isUser, isVoiceInput, text, deliveryState, queuedReason, commandId, queuedAt, stepIndex, isTruncated
        case work, rows, names, wordCount, lineCount
    }

    public init(
        id: String = UUID().uuidString,
        isUser: Bool,
        isVoiceInput: Bool = false,
        text: String,
        deliveryState: WatchQueuedDeliveryState? = nil,
        queuedReason: String? = nil,
        commandId: String? = nil,
        queuedAt: Date? = nil,
        stepIndex: Int? = nil,
        isTruncated: Bool = false,
        work: WatchWorkLine? = nil,
        rows: [WatchReplyRow]? = nil,
        names: [String]? = nil,
        wordCount: Int? = nil,
        lineCount: Int? = nil
    ) {
        self.id = id
        self.isUser = isUser
        self.isVoiceInput = isVoiceInput
        self.text = text
        self.deliveryState = deliveryState
        self.queuedReason = queuedReason
        self.commandId = commandId
        self.queuedAt = queuedAt
        self.stepIndex = stepIndex
        self.isTruncated = isTruncated
        self.work = work
        self.rows = rows
        self.names = names
        self.wordCount = wordCount
        self.lineCount = lineCount
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try container.decode(String.self, forKey: .id)
        self.isUser = try container.decode(Bool.self, forKey: .isUser)
        self.isVoiceInput = try container.decodeIfPresent(Bool.self, forKey: .isVoiceInput) ?? false
        self.text = try container.decode(String.self, forKey: .text)
        self.deliveryState = try container.decodeIfPresent(WatchQueuedDeliveryState.self, forKey: .deliveryState)
        self.queuedReason = try container.decodeIfPresent(String.self, forKey: .queuedReason)
        self.commandId = try container.decodeIfPresent(String.self, forKey: .commandId)
        self.queuedAt = try container.decodeIfPresent(Date.self, forKey: .queuedAt)
        self.stepIndex = try container.decodeIfPresent(Int.self, forKey: .stepIndex)
        self.isTruncated = try container.decodeIfPresent(Bool.self, forKey: .isTruncated) ?? false
        self.work = try container.decodeIfPresent(WatchWorkLine.self, forKey: .work)
        self.rows = try container.decodeIfPresent([WatchReplyRow].self, forKey: .rows)
        self.names = try container.decodeIfPresent([String].self, forKey: .names)
        self.wordCount = try container.decodeIfPresent(Int.self, forKey: .wordCount)
        self.lineCount = try container.decodeIfPresent(Int.self, forKey: .lineCount)
    }
}

/// Styled inline span inside a Watch artifact bullet point (`W04`).
public struct WatchStyledTextSpan: Codable, Sendable, Equatable, Hashable {
    public var text: String
    public var kind: WatchStyledSpanKind

    public init(text: String, kind: WatchStyledSpanKind = .plain) {
        self.text = text
        self.kind = kind
    }
}

/// Numbered takeaway item inside `WatchArtifactSummarySnapshot` (`W04`).
public struct WatchArtifactPoint: Codable, Sendable, Equatable, Identifiable, Hashable {
    public var id: String
    public var index: Int
    public var spans: [WatchStyledTextSpan]

    public init(
        id: String? = nil,
        index: Int,
        spans: [WatchStyledTextSpan]
    ) {
        self.id = id ?? "pt-\(index)"
        self.index = index
        self.spans = spans
    }

    public var plainText: String {
        spans.map(\.text).joined()
    }
}

/// Distilled walkthrough / implementation-plan artifact summary rendered on `W03` card and `W04` screen.
/// Strictly limited to title + headline + `<= 3` numbered key points + single primary action (`See changes` or `Proceed`).
public struct WatchArtifactSummarySnapshot: Codable, Sendable, Equatable, Identifiable, Hashable {
    public static let maxKeyPoints = 3

    public var id: String
    public var title: String
    public var headline: String
    public var artifactPath: String
    public var points: [WatchArtifactPoint]
    public var primaryAction: WatchArtifactPrimaryAction

    private enum CodingKeys: String, CodingKey {
        case id, title, headline, artifactPath, points, primaryAction
    }

    public init(
        id: String = "artifact-summary",
        title: String = "Walkthrough",
        headline: String,
        artifactPath: String = "/brain/walkthrough.md",
        points: [WatchArtifactPoint],
        primaryAction: WatchArtifactPrimaryAction = .seeChanges
    ) {
        self.id = id
        self.title = title
        self.headline = headline
        self.artifactPath = artifactPath
        self.points = Array(points.prefix(Self.maxKeyPoints))
        self.primaryAction = primaryAction
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try container.decode(String.self, forKey: .id)
        self.title = try container.decode(String.self, forKey: .title)
        self.headline = try container.decode(String.self, forKey: .headline)
        self.artifactPath = try container.decode(String.self, forKey: .artifactPath)
        let decodedPoints = try container.decode([WatchArtifactPoint].self, forKey: .points)
        self.points = Array(decodedPoints.prefix(Self.maxKeyPoints))
        self.primaryAction = try container.decodeIfPresent(WatchArtifactPrimaryAction.self, forKey: .primaryAction) ?? .seeChanges
    }

    public var pointsCountLabel: String {
        let count = points.count
        return count == 1 ? "1 key point" : "\(count) key points"
    }
}

/// Single changed file row rendered in `W05` (compact list) or `W06` ("WORTH A LOOK" high-signal rows).
public struct WatchChangedFileItem: Codable, Sendable, Equatable, Identifiable, Hashable {
    public var id: String
    public var filePath: String
    public var statusLetter: WatchFileStatusLetter
    public var summary: String
    public var additions: Int
    public var deletions: Int
    public var isWorthALook: Bool

    public init(
        id: String? = nil,
        filePath: String,
        statusLetter: WatchFileStatusLetter = .modified,
        summary: String,
        additions: Int = 0,
        deletions: Int = 0,
        isWorthALook: Bool = false
    ) {
        self.id = id ?? filePath
        self.filePath = filePath
        self.statusLetter = statusLetter
        self.summary = summary
        self.additions = additions
        self.deletions = deletions
        self.isWorthALook = isWorthALook
    }

    public var displayName: String {
        let trimmed = filePath.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.contains("/") {
            let parts = trimmed.split(separator: "/")
            if isWorthALook && parts.count >= 2 {
                return "\(parts[parts.count - 2])/\(parts[parts.count - 1])"
            }
            return String(parts.last ?? Substring(trimmed))
        }
        return trimmed
    }
}

/// Intent-clustered group of mechanical file edits shown under `GROUPED` on `W06`.
public struct WatchFileIntentGroup: Codable, Sendable, Equatable, Identifiable, Hashable {
    public var id: String
    public var count: Int
    public var title: String
    public var subtitle: String
    public var filePaths: [String]

    public init(
        id: String,
        count: Int,
        title: String,
        subtitle: String,
        filePaths: [String] = []
    ) {
        self.id = id
        self.count = count
        self.title = title
        self.subtitle = subtitle
        self.filePaths = filePaths
    }
}

/// Complete changed-files triage snapshot driving both `W05` (≤ 5 files AND zero risk items -> Watch `Accept all`)
/// and `W06` (> 5 files OR any risk item -> `WORTH A LOOK` + intent-grouped clusters + iPhone review CTA).
public struct WatchChangesSnapshot: Codable, Sendable, Equatable, Hashable {
    public static let defaultCompactThreshold = 5

    public var totalFiles: Int
    public var totalAdditions: Int
    public var totalDeletions: Int
    public var compactFiles: [WatchChangedFileItem]
    public var worthALookFiles: [WatchChangedFileItem]
    public var intentGroups: [WatchFileIntentGroup]
    public var isGroupedMode: Bool

    public init(
        totalFiles: Int,
        totalAdditions: Int,
        totalDeletions: Int,
        compactFiles: [WatchChangedFileItem] = [],
        worthALookFiles: [WatchChangedFileItem] = [],
        intentGroups: [WatchFileIntentGroup] = [],
        isGroupedMode: Bool? = nil
    ) {
        self.totalFiles = totalFiles
        self.totalAdditions = totalAdditions
        self.totalDeletions = totalDeletions
        self.compactFiles = compactFiles
        self.worthALookFiles = worthALookFiles
        self.intentGroups = intentGroups
        self.isGroupedMode = isGroupedMode
            ?? (totalFiles > Self.defaultCompactThreshold || !worthALookFiles.isEmpty || !intentGroups.isEmpty)
    }

    /// Only allow one-tap `Accept all` on Watch when `totalFiles <= 5`, zero risk items exist,
    /// and all changed files have been explicitly triaged in compact mode.
    public var canAcceptAllOnWatch: Bool {
        !isGroupedMode
            && worthALookFiles.isEmpty
            && !compactFiles.isEmpty
            && totalFiles > 0
            && totalFiles <= Self.defaultCompactThreshold
    }

    public var groupedFileCount: Int {
        let sum = intentGroups.reduce(0) { $0 + $1.count }
        return sum > 0 ? sum : max(0, totalFiles - worthALookFiles.count)
    }
}

/// Deterministic command risk classifier powering Watch `W08` tiered approvals (`Allow once`, `Always allow`,
/// and guarded voice `Yes / No` confirmation).
public enum WatchApprovalRiskClassifier {
    private static let highRiskTokens: [String] = [
        "rm ", "rm\t", "rmdir", "sudo ", "git push", "--force", " -f ", "reset --hard",
        "clean -f", "chmod ", "chown ", "curl ", "wget ", "| sh", "| bash", "| zsh",
        "dd ", "mkfs", "kill ", "pkill ", "drop table", "truncate ", "migrate",
        "deploy", "publish", "brew install", "pip install", "npm install", "npm i ",
        "yarn add", "pnpm add", "docker rm", "docker rmi", "kubectl delete",
        "kubectl apply", "terraform apply", "terraform destroy", "eval ", "> /", ">> /",
        "gh pr merge", "--delete-branch"
    ]

    private static let shellMetaTokens: [String] = [
        ";", "&&", "||", "|", ">", "<", "`", "$("
    ]

    private static let safeReadOnlyOrTestPrefixes: [String] = [
        "pytest", "python -m pytest", "python3 -m pytest",
        "swift test", "go test", "cargo test", "npm test", "pnpm test", "yarn test",
        "gradle test", "./gradlew test", "jest", "vitest",
        "git status", "git diff", "git log", "git branch", "git show",
        "ls", "pwd", "rg ", "grep ", "cat ", "head ", "tail ", "wc ", "which ",
        "ruff check", "eslint", "swiftlint", "ktlint", "golangci-lint"
    ]

    public static func classify(commandLine: String) -> (level: WatchApprovalRiskLevel, reason: String) {
        let normalized = commandLine
            .replacingOccurrences(of: "\n", with: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased()

        guard !normalized.isEmpty else {
            return (.standard, "Requires wrist confirmation")
        }

        if normalized.contains("gh pr merge") {
            let reason = normalized.contains("--delete-branch")
                ? "Merges into main · deletes the branch"
                : "Merges a pull request"
            return (.high, reason)
        }

        if normalized == "rm" || highRiskTokens.contains(where: { normalized.contains($0) }) {
            return (.high, "Destructive, privileged, or external mutation")
        }

        let containsShellChaining = shellMetaTokens.contains(where: { normalized.contains($0) })
        if !containsShellChaining {
            for prefix in safeReadOnlyOrTestPrefixes {
                if normalized == prefix || normalized.hasPrefix(prefix + " ") || (prefix.hasSuffix(" ") && normalized.hasPrefix(prefix)) {
                    return (.low, "Read-only or local test command")
                }
            }
        }

        return (.standard, "Executes command in workspace")
    }
}

/// Default decision for Home one-tap `Approve` / `Approve all`.
/// Uses conversation-scoped allowance (`PERMISSION_SCOPE_CONVERSATION`) for non-high-risk
/// requests whose wire schema supports scoped grants (`filePermission`, `permission`,
/// `executeUrl`, `downloadUrl`), never promoting Home taps to global `AlwaysAllow`.
/// Commands, MCP tools, unrecognized kinds, and high-risk requests stay `.allowOnce`.
public func homeBatchApprovalDecision(
    for step: CascadeStep?,
    riskLevel: WatchApprovalRiskLevel
) -> InteractionDecision {
    guard let requested = step?.effectiveRequestedInteraction else { return .allowOnce }
    if riskLevel == .high { return .allowOnce }
    return InteractionBuilder.supportsWireScope(for: requested) ? .allowInConversation : .allowOnce
}

/// Snapshot of one waiting step inside a conversation captured when Home `Approve` is tapped.
public struct BatchApprovalStepSnapshot: Sendable, Equatable {
    public let waitingInteractionKey: String
    public let stepIndex: Int
    public let expectedCommandPreview: String
    public let isSubagent: Bool
    public let sourceCascadeId: String?

    public init(
        waitingInteractionKey: String,
        stepIndex: Int,
        expectedCommandPreview: String,
        isSubagent: Bool = false,
        sourceCascadeId: String? = nil
    ) {
        self.waitingInteractionKey = waitingInteractionKey
        self.stepIndex = stepIndex
        self.expectedCommandPreview = expectedCommandPreview
        self.isSubagent = isSubagent
        self.sourceCascadeId = sourceCascadeId
    }
}

/// Snapshot of a single pending item resolved by Home one-tap Approve all.
public struct BatchApprovalItem: Identifiable, Sendable, Equatable {
    public let cascadeId: String
    public let title: String
    public let stepIndex: Int?
    public let commandPreview: String
    public let isCommandPreview: Bool
    public let isQuestionOnly: Bool
    public let riskLevel: WatchApprovalRiskLevel
    public let riskReason: String?
    public let isPreselected: Bool
    public let updatedAt: Date
    public let opensPage: Bool
    public let pendingSteps: [BatchApprovalStepSnapshot]

    public var id: String { cascadeId }

    public init(
        cascadeId: String,
        title: String,
        stepIndex: Int?,
        commandPreview: String,
        isCommandPreview: Bool,
        isQuestionOnly: Bool,
        riskLevel: WatchApprovalRiskLevel,
        riskReason: String?,
        isPreselected: Bool,
        updatedAt: Date,
        opensPage: Bool = false,
        pendingSteps: [BatchApprovalStepSnapshot] = []
    ) {
        self.cascadeId = cascadeId
        self.title = title
        self.stepIndex = stepIndex
        self.commandPreview = commandPreview
        self.isCommandPreview = isCommandPreview
        self.isQuestionOnly = isQuestionOnly
        self.riskLevel = riskLevel
        self.riskReason = riskReason
        self.isPreselected = isPreselected
        self.updatedAt = updatedAt
        self.opensPage = opensPage
        self.pendingSteps = pendingSteps
    }

    public func toTarget() -> BatchApprovalTarget {
        BatchApprovalTarget(
            cascadeId: cascadeId,
            expectedStepIndex: stepIndex,
            expectedCommandPreview: commandPreview,
            expectedSteps: pendingSteps
        )
    }
}

/// Immutable target snapshot verified before dispatching each batch allow RPC.
public struct BatchApprovalTarget: Sendable, Equatable {
    public let cascadeId: String
    public let expectedStepIndex: Int?
    public let expectedCommandPreview: String
    public let expectedSteps: [BatchApprovalStepSnapshot]

    public init(
        cascadeId: String,
        expectedStepIndex: Int?,
        expectedCommandPreview: String,
        expectedSteps: [BatchApprovalStepSnapshot] = []
    ) {
        self.cascadeId = cascadeId
        self.expectedStepIndex = expectedStepIndex
        self.expectedCommandPreview = expectedCommandPreview
        self.expectedSteps = expectedSteps
    }
}

/// Per-item resolution outcome for a batch approval run.
public enum BatchApprovalItemOutcome: Sendable, Equatable {
    case checking
    case approved
    case changed
    case skippedQuestion
    case failed(String)
}

/// Pure-Swift bilingual parser for guarded Watch voice approval confirmation ("yes / 允许" vs "no / 拒绝").
public enum WatchVoiceApprovalParser {
    private static let denyKeywords: [String] = [
        "don't", "do not", "never", "nope", "deny", "decline", "cancel", "reject", "abort", "stop",
        "不要", "不能", "拒绝", "取消", "停止", "算了", "别执行", "不批准", "不允许", "不同意"
    ]

    private static let approveKeywords: [String] = [
        "yes", "yeah", "yep", "allow", "approve", "confirm", "proceed", "go ahead", "run it", "okay", "ok",
        "是的", "好的", "允许", "同意", "批准", "确认", "可以", "执行"
    ]

    public static func parseIntent(from rawTranscript: String) -> WatchVoiceApprovalIntent {
        let trimmed = rawTranscript
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased()
        guard !trimmed.isEmpty else { return .none }

        let cleaned = trimmed
            .replacingOccurrences(of: #"[^\p{L}\p{N}\s']"#, with: " ", options: .regularExpression)
            .replacingOccurrences(of: #"\s+"#, with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleaned.isEmpty else { return .none }

        let tokens = cleaned.split(separator: " ").map(String.init)
        let hasStandaloneNo = tokens.contains("no") || cleaned == "不" || tokens.contains("不")
        let hasDeny = hasStandaloneNo
            || denyKeywords.contains(where: { kw in
                if kw.contains(" ") || kw.rangeOfCharacter(from: .asciiLetters) == nil {
                    return cleaned.contains(kw)
                }
                return tokens.contains(kw)
            })

        let hasNegation = tokens.contains("not") || cleaned.contains("don't") || cleaned.contains("do not") || cleaned.contains("不要") || cleaned.contains("别")
        let hasApprove = approveKeywords.contains(where: { kw in
            if kw.contains(" ") || kw.rangeOfCharacter(from: .asciiLetters) == nil {
                return cleaned.contains(kw)
            }
            return tokens.contains(kw)
        })

        // Fail-closed: any denial or negation always overrides approval signals.
        if hasDeny {
            return .deny
        }
        if hasNegation {
            return .none
        }
        if hasApprove {
            return .approve
        }
        return .none
    }
}

private extension CharacterSet {
    static let asciiLetters = CharacterSet(charactersIn: "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ")
}

/// Pending command approval payload driving both `W08` Watch notification & in-app approval gate.
public struct WatchPendingApproval: Codable, Sendable, Equatable, Identifiable, Hashable {
    public var id: String
    public var cascadeId: String
    public var cascadeTitle: String
    public var stepIndex: Int
    public var totalSteps: Int
    public var promptTitle: String
    public var commandLine: String
    /// Only for older Watch apps, which can't read an approval without it. This app doesn't show it.
    public var relativeTimeLabel: String
    public var workingDirectory: String?
    public var detailSummary: String?
    public var riskLevel: WatchApprovalRiskLevel
    public var riskReason: String
    public var isWholeCommand: Bool?
    public var hostName: String?
    /// Names the request shown here (see `ApprovalRequestReference`); sent back with the decision.
    public var requestId: String?
    /// `nil` from an older iPhone, and then no time is shown.
    public var askedAt: Date?
    /// What it is about when it is not a command. `nil` for a command and from an older iPhone.
    public var subject: WatchAskSubject?

    private enum CodingKeys: String, CodingKey {
        case id, cascadeId, cascadeTitle, stepIndex, totalSteps, promptTitle, commandLine, relativeTimeLabel
        case workingDirectory, detailSummary, riskLevel, riskReason, isWholeCommand, hostName, requestId, askedAt
        case subject
    }

    public init(
        id: String? = nil,
        cascadeId: String,
        cascadeTitle: String,
        stepIndex: Int,
        totalSteps: Int,
        promptTitle: String = "Run this command?",
        commandLine: String,
        relativeTimeLabel: String = "",
        workingDirectory: String? = nil,
        detailSummary: String? = nil,
        riskLevel: WatchApprovalRiskLevel? = nil,
        riskReason: String? = nil,
        isWholeCommand: Bool? = nil,
        hostName: String? = nil,
        requestId: String? = nil,
        askedAt: Date? = nil,
        subject: WatchAskSubject? = nil
    ) {
        let classified = WatchApprovalRiskClassifier.classify(commandLine: commandLine)
        self.id = id ?? "\(cascadeId)-step-\(stepIndex)"
        self.cascadeId = cascadeId
        self.cascadeTitle = cascadeTitle
        self.stepIndex = stepIndex
        self.totalSteps = totalSteps
        self.promptTitle = promptTitle
        self.commandLine = commandLine
        self.relativeTimeLabel = relativeTimeLabel
        self.workingDirectory = workingDirectory
        self.detailSummary = detailSummary
        self.riskLevel = riskLevel ?? classified.level
        self.riskReason = (riskReason?.isEmpty == false ? riskReason! : classified.reason)
        self.isWholeCommand = isWholeCommand
        let trimmedHost = hostName?.trimmingCharacters(in: .whitespacesAndNewlines)
        self.hostName = (trimmedHost?.isEmpty == false ? trimmedHost : nil)
        self.requestId = requestId
        self.askedAt = askedAt
        self.subject = subject
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try container.decode(String.self, forKey: .id)
        self.cascadeId = try container.decode(String.self, forKey: .cascadeId)
        self.cascadeTitle = try container.decode(String.self, forKey: .cascadeTitle)
        self.stepIndex = try container.decode(Int.self, forKey: .stepIndex)
        self.totalSteps = try container.decode(Int.self, forKey: .totalSteps)
        self.promptTitle = try container.decode(String.self, forKey: .promptTitle)
        self.commandLine = try container.decode(String.self, forKey: .commandLine)
        self.relativeTimeLabel = try container.decodeIfPresent(String.self, forKey: .relativeTimeLabel) ?? ""
        self.workingDirectory = try container.decodeIfPresent(String.self, forKey: .workingDirectory)
        self.detailSummary = try container.decodeIfPresent(String.self, forKey: .detailSummary)
        let classified = WatchApprovalRiskClassifier.classify(commandLine: self.commandLine)
        self.riskLevel = try container.decodeIfPresent(WatchApprovalRiskLevel.self, forKey: .riskLevel) ?? classified.level
        let decodedReason = try container.decodeIfPresent(String.self, forKey: .riskReason)
        self.riskReason = (decodedReason?.isEmpty == false ? decodedReason! : classified.reason)
        self.isWholeCommand = try container.decodeIfPresent(Bool.self, forKey: .isWholeCommand)
        let decodedHost = try container.decodeIfPresent(String.self, forKey: .hostName)?.trimmingCharacters(in: .whitespacesAndNewlines)
        self.hostName = (decodedHost?.isEmpty == false ? decodedHost : nil)
        self.requestId = try container.decodeIfPresent(String.self, forKey: .requestId)
        self.askedAt = try container.decodeIfPresent(Date.self, forKey: .askedAt)
        self.subject = try container.decodeIfPresent(WatchAskSubject.self, forKey: .subject)
    }

    /// The iPhone says that `commandLine` is everything that would be allowed. Without that word (`nil`, or `false`)
    /// the Watch NEVER offers Allow.
    public var canAllowOnWatch: Bool {
        isWholeCommand == true || subject?.isWhole == true
    }

    public var contextSubtitle: String {
        "\(cascadeTitle) · step \(max(1, stepIndex)) of \(max(stepIndex, totalSteps))"
    }

    public var allowsAlwaysAllow: Bool {
        riskLevel.allowsAlwaysAllow
    }

    public var allowsVoiceConfirmation: Bool {
        riskLevel.allowsVoiceConfirmation
    }
}

/// Compact session projection for Apple Watch (`W01` row + `W03` chat + `W04` artifact + `W05`/`W06` changes).
public struct WatchSessionSnapshot: Codable, Sendable, Equatable, Identifiable, Hashable {
    public var id: String { cascadeId }
    public var cascadeId: String
    public var title: String
    public var status: WatchSessionStatus
    public var isCloud: Bool
    public var currentStepIndex: Int
    public var totalSteps: Int
    public var statusSubtitle: String
    public var additions: Int
    public var deletions: Int
    public var hasUnread: Bool
    public var hostId: String?
    public var hostName: String
    public var hostOnline: Bool?
    public var recentMessages: [WatchChatBubbleItem]
    public var artifactSummary: WatchArtifactSummarySnapshot?
    public var changes: WatchChangesSnapshot?
    public var pendingApproval: WatchPendingApproval?
    /// True when `recentMessages` / `artifactSummary` / `changes` were hydrated for this row.
    /// Lightweight list rows set this to `false` so Watch fetches full details on demand when tapped.
    public var hasHydratedDetails: Bool
    /// Steps `recentMessages` was read from. `nil` in list rows, which only carry a preview.
    public var historyWindow: WatchHistoryWindow?
    /// When something last happened in it. `nil` from an older iPhone, and then no time is shown.
    public var updatedAt: Date?
    /// What it waits for. Also in list rows.
    public var need: WatchNeed?
    public var question: WatchQuestion?
    /// The step that runs now, in the words of the iPhone.
    public var liveStep: WatchStepLine?
    /// What the agent did after the last message, or, in an earlier page, before the next one.
    public var trailingWork: WatchWorkLine?
    /// `nil` when nobody asked for them, as in list rows.
    public var files: WatchFileList?
    /// How far the agent is with its plan, while it works. Also in list rows. `nil` when it has none.
    public var plan: WatchPlanProgress?

    private enum CodingKeys: String, CodingKey {
        case cascadeId, title, status, isCloud, currentStepIndex, totalSteps, statusSubtitle
        case additions, deletions, hasUnread, hostId, hostName, hostOnline
        case recentMessages, artifactSummary, changes, pendingApproval, hasHydratedDetails, historyWindow
        case updatedAt, need, question, liveStep, trailingWork, files, plan
    }

    public init(
        cascadeId: String,
        title: String,
        status: WatchSessionStatus,
        isCloud: Bool = false,
        currentStepIndex: Int = 1,
        totalSteps: Int = 7,
        statusSubtitle: String = "",
        additions: Int = 0,
        deletions: Int = 0,
        hasUnread: Bool = false,
        hostId: String? = nil,
        hostName: String = "Desktop",
        hostOnline: Bool? = nil,
        recentMessages: [WatchChatBubbleItem] = [],
        artifactSummary: WatchArtifactSummarySnapshot? = nil,
        changes: WatchChangesSnapshot? = nil,
        pendingApproval: WatchPendingApproval? = nil,
        hasHydratedDetails: Bool = true,
        historyWindow: WatchHistoryWindow? = nil,
        updatedAt: Date? = nil,
        need: WatchNeed? = nil,
        question: WatchQuestion? = nil,
        liveStep: WatchStepLine? = nil,
        trailingWork: WatchWorkLine? = nil,
        files: WatchFileList? = nil,
        plan: WatchPlanProgress? = nil
    ) {
        self.cascadeId = cascadeId
        self.title = title
        self.status = status
        self.isCloud = isCloud
        self.currentStepIndex = currentStepIndex
        self.totalSteps = totalSteps
        self.statusSubtitle = statusSubtitle
        self.additions = additions
        self.deletions = deletions
        self.hasUnread = hasUnread
        self.hostId = hostId
        self.hostName = hostName
        self.hostOnline = hostOnline
        self.recentMessages = recentMessages
        self.artifactSummary = artifactSummary
        self.changes = changes
        self.pendingApproval = pendingApproval
        self.hasHydratedDetails = hasHydratedDetails
        self.historyWindow = historyWindow
        self.updatedAt = updatedAt
        self.need = need
        self.question = question
        self.liveStep = liveStep
        self.trailingWork = trailingWork
        self.files = files
        self.plan = plan
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.cascadeId = try container.decode(String.self, forKey: .cascadeId)
        self.title = try container.decode(String.self, forKey: .title)
        self.status = try container.decode(WatchSessionStatus.self, forKey: .status)
        self.isCloud = try container.decodeIfPresent(Bool.self, forKey: .isCloud) ?? false
        self.currentStepIndex = try container.decodeIfPresent(Int.self, forKey: .currentStepIndex) ?? 1
        self.totalSteps = try container.decodeIfPresent(Int.self, forKey: .totalSteps) ?? 7
        self.statusSubtitle = try container.decodeIfPresent(String.self, forKey: .statusSubtitle) ?? ""
        self.additions = try container.decodeIfPresent(Int.self, forKey: .additions) ?? 0
        self.deletions = try container.decodeIfPresent(Int.self, forKey: .deletions) ?? 0
        self.hasUnread = try container.decodeIfPresent(Bool.self, forKey: .hasUnread) ?? false
        self.hostId = try container.decodeIfPresent(String.self, forKey: .hostId)
        self.hostName = try container.decodeIfPresent(String.self, forKey: .hostName) ?? "Desktop"
        self.hostOnline = try container.decodeIfPresent(Bool.self, forKey: .hostOnline)
        self.recentMessages = try container.decodeIfPresent([WatchChatBubbleItem].self, forKey: .recentMessages) ?? []
        self.artifactSummary = try container.decodeIfPresent(WatchArtifactSummarySnapshot.self, forKey: .artifactSummary)
        self.changes = try container.decodeIfPresent(WatchChangesSnapshot.self, forKey: .changes)
        self.pendingApproval = try container.decodeIfPresent(WatchPendingApproval.self, forKey: .pendingApproval)
        self.hasHydratedDetails = try container.decodeIfPresent(Bool.self, forKey: .hasHydratedDetails)
            ?? (!self.recentMessages.isEmpty || self.artifactSummary != nil || self.changes != nil)
        self.historyWindow = try container.decodeIfPresent(WatchHistoryWindow.self, forKey: .historyWindow)
        self.updatedAt = try container.decodeIfPresent(Date.self, forKey: .updatedAt)
        self.need = try container.decodeIfPresent(WatchNeed.self, forKey: .need)
        self.question = try container.decodeIfPresent(WatchQuestion.self, forKey: .question)
        self.liveStep = try container.decodeIfPresent(WatchStepLine.self, forKey: .liveStep)
        self.trailingWork = try container.decodeIfPresent(WatchWorkLine.self, forKey: .trailingWork)
        self.files = try container.decodeIfPresent(WatchFileList.self, forKey: .files)
        self.plan = try container.decodeIfPresent(WatchPlanProgress.self, forKey: .plan)
    }

    /// Returns whether this session belongs to the currently selected host in `snapshot`.
    /// Matches `hostId == activeDeviceId` when `hostId` is present, and falls back to
    /// `hostName` (and `isCloud` for Cloud) for legacy snapshots without `hostId`.
    public func belongsToActiveHost(in snapshot: WatchCompanionSnapshot) -> Bool {
        if snapshot.isShowingAllHosts {
            return true
        }
        let activeId = snapshot.activeDeviceId.trimmingCharacters(in: .whitespacesAndNewlines)
        if let hostId = hostId?.trimmingCharacters(in: .whitespacesAndNewlines), !hostId.isEmpty {
            if !activeId.isEmpty {
                return hostId == activeId
            }
        }
        if snapshot.activeDeviceKind == .cloud || activeId.caseInsensitiveCompare("cloud") == .orderedSame {
            return isCloud || hostName.caseInsensitiveCompare("Cloud") == .orderedSame
        }
        if isCloud {
            return false
        }
        return hostName.caseInsensitiveCompare(snapshot.activeDeviceName) == .orderedSame
    }

    /// Resolves whether this session's target host (Cloud or local desktop) is currently online in `snapshot`.
    public func isHostOnline(in snapshot: WatchCompanionSnapshot) -> Bool {
        guard snapshot.phoneOnline else { return false }
        if let hostOnline {
            return hostOnline
        }
        return device(in: snapshot)?.isOnline ?? snapshot.activeDeviceOnline
    }

    /// The computer it runs on.
    private func device(in snapshot: WatchCompanionSnapshot) -> WatchDeviceSnapshot? {
        if let hostId = hostId?.trimmingCharacters(in: .whitespacesAndNewlines), !hostId.isEmpty,
           let matchedById = snapshot.devices.first(where: { $0.id == hostId }) {
            return matchedById
        }
        if isCloud { return snapshot.devices.first { $0.kind == .cloud } }
        return snapshot.devices.first { $0.name.caseInsensitiveCompare(hostName) == .orderedSame }
    }

    /// Its computer refuses the sign-in.
    public func needsSignIn(in snapshot: WatchCompanionSnapshot) -> Bool {
        guard !isHostOnline(in: snapshot) else { return false }
        return device(in: snapshot).map { $0.needsSignIn == true } ?? snapshot.needsSignIn
    }

    /// The state the lists on iPhone give this conversation, with the same dot.
    public func conversationState(isConnected: Bool) -> PocketIonConversationState {
        PocketIonConversationState.of(
            needsYou: status == .waitingApproval,
            running: status == .running,
            failed: status == .error && hasUnread,
            unread: hasUnread,
            connected: isConnected
        )
    }

    /// How far the conversation had come when this was sent.
    public var lastStepIndex: Int { max(currentStepIndex, totalSteps) }

    public var latestQueuedBubble: WatchChatBubbleItem? {
        recentMessages.last(where: { $0.deliveryState == .queued || $0.deliveryState == .failed })
    }

    public var chatHeaderStatusText: String {
        switch status {
        case .running:
            return "Step \(max(1, currentStepIndex)) of \(max(currentStepIndex, totalSteps)) · Running"
        case .waitingApproval:
            return "Step \(max(1, currentStepIndex)) of \(max(currentStepIndex, totalSteps)) · Approve"
        case .done:
            return "Done · \(max(1, totalSteps)) steps"
        case .error:
            return "Failed"
        case .idle:
            return "Ready"
        }
    }
}

/// Top-level payload synced from iPhone `PocketIon` → Apple Watch `PocketIonWatch`.
public struct WatchCompanionSnapshot: Codable, Sendable, Equatable {
    public static let schemaVersion = 1

    public var version: Int
    public var generatedAt: Date
    public var activeDeviceId: String
    public var activeDeviceName: String
    public var activeDeviceKind: WatchDeviceKind
    public var activeDeviceOnline: Bool
    /// Optional All-hosts mode indicator (`true` when iPhone or Watch selected All hosts).
    public var showsAllHosts: Bool?
    /// iPhone's own internet reachability (`NWPathMonitor`), distinguishing `iPhone has no network`
    /// from `MacBook offline` when the Bluetooth/WCSession link to iPhone is still up.
    public var phoneOnline: Bool
    public var devices: [WatchDeviceSnapshot]
    public var sessions: [WatchSessionSnapshot]
    public var activeApproval: WatchPendingApproval?
    public var preferredLanguageCode: String?
    /// Outbox delivery feedback for Watch-originated queued message command IDs.
    public var queuedMessageStatuses: [WatchQueuedMessageStatus]

    private enum CodingKeys: String, CodingKey {
        case version, generatedAt, activeDeviceId, activeDeviceName, activeDeviceKind
        case activeDeviceOnline, showsAllHosts, phoneOnline, devices, sessions, activeApproval
        case preferredLanguageCode, queuedMessageStatuses
    }

    public init(
        version: Int = WatchCompanionSnapshot.schemaVersion,
        generatedAt: Date = Date(),
        activeDeviceId: String,
        activeDeviceName: String,
        activeDeviceKind: WatchDeviceKind = .laptop,
        activeDeviceOnline: Bool = true,
        showsAllHosts: Bool? = nil,
        phoneOnline: Bool = true,
        devices: [WatchDeviceSnapshot],
        sessions: [WatchSessionSnapshot],
        activeApproval: WatchPendingApproval? = nil,
        preferredLanguageCode: String? = nil,
        queuedMessageStatuses: [WatchQueuedMessageStatus] = []
    ) {
        self.version = version
        self.generatedAt = generatedAt
        self.activeDeviceId = activeDeviceId
        self.activeDeviceName = activeDeviceName
        self.activeDeviceKind = activeDeviceKind
        self.activeDeviceOnline = activeDeviceOnline
        self.showsAllHosts = showsAllHosts
        self.phoneOnline = phoneOnline
        self.devices = devices
        self.sessions = sessions
        self.activeApproval = activeApproval
        self.preferredLanguageCode = preferredLanguageCode
        self.queuedMessageStatuses = queuedMessageStatuses
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.version = try container.decodeIfPresent(Int.self, forKey: .version) ?? Self.schemaVersion
        self.generatedAt = try container.decodeIfPresent(Date.self, forKey: .generatedAt) ?? Date(timeIntervalSince1970: 0)
        self.activeDeviceId = try container.decode(String.self, forKey: .activeDeviceId)
        self.activeDeviceName = try container.decode(String.self, forKey: .activeDeviceName)
        self.activeDeviceKind = try container.decodeIfPresent(WatchDeviceKind.self, forKey: .activeDeviceKind) ?? .laptop
        self.activeDeviceOnline = try container.decodeIfPresent(Bool.self, forKey: .activeDeviceOnline) ?? true
        self.showsAllHosts = try container.decodeIfPresent(Bool.self, forKey: .showsAllHosts)
        self.phoneOnline = try container.decodeIfPresent(Bool.self, forKey: .phoneOnline) ?? true
        self.devices = try container.decodeIfPresent([WatchDeviceSnapshot].self, forKey: .devices) ?? []
        self.sessions = try container.decodeIfPresent([WatchSessionSnapshot].self, forKey: .sessions) ?? []
        self.activeApproval = try container.decodeIfPresent(WatchPendingApproval.self, forKey: .activeApproval)
        self.preferredLanguageCode = try container.decodeIfPresent(String.self, forKey: .preferredLanguageCode)
        self.queuedMessageStatuses = try container.decodeIfPresent([WatchQueuedMessageStatus].self, forKey: .queuedMessageStatuses) ?? []
    }

    /// Concrete host devices (excluding any synthetic `"all"` / `.allHosts` summary row).
    public var concreteDevices: [WatchDeviceSnapshot] {
        devices.filter { $0.kind != .allHosts && $0.id != "all" }
    }

    /// True when the snapshot represents the `"All hosts"` view across multiple concrete hosts.
    public var isShowingAllHosts: Bool {
        (showsAllHosts == true) || activeDeviceKind == .allHosts || activeDeviceId == "all"
    }

    /// Whether the Watch has enough synced host state to launch a new voice task.
    public func canStartVoiceTask(hasSyncedFromPhone: Bool) -> Bool {
        hasSyncedFromPhone && !concreteDevices.isEmpty
    }

    /// Resolves the target host for starting a new voice task without changing
    /// the user's selected host choice.
    public func resolveNewVoiceTaskTargetDevice(lastUsedOnlineDeviceId: String?) -> WatchDeviceSnapshot? {
        let concrete = concreteDevices
        if isShowingAllHosts {
            if let lastUsedOnlineDeviceId,
               let matched = concrete.first(where: { $0.id == lastUsedOnlineDeviceId && $0.isOnline }) {
                return matched
            }
            return concrete.first(where: \.isOnline) ?? concrete.first
        }
        if let matched = concrete.first(where: { $0.id == activeDeviceId }) {
            return matched
        }
        return concrete.first(where: \.isSelected) ?? concrete.first
    }

    /// Clean initial snapshot used on a real Apple Watch before the first `WatchConnectivity` sync arrives from iPhone.
    /// Keeps `phoneOnline: true` so Watch never falsely reports `"No network"` before receiving iPhone's first snapshot.
    public static var emptyAwaitingSync: WatchCompanionSnapshot {
        WatchCompanionSnapshot(
            activeDeviceId: "",
            activeDeviceName: "iPhone",
            activeDeviceKind: .laptop,
            activeDeviceOnline: false,
            phoneOnline: true,
            devices: [],
            sessions: [],
            activeApproval: nil
        )
    }

    /// Snapshot projected when iPhone is reachable and synced, but has not signed in to Cloud Relay or paired any desktop host yet.
    public static var unpairedOnPhone: WatchCompanionSnapshot {
        WatchCompanionSnapshot(
            activeDeviceId: "unpaired",
            activeDeviceName: "Not paired",
            activeDeviceKind: .laptop,
            activeDeviceOnline: false,
            phoneOnline: true,
            devices: [],
            sessions: [],
            activeApproval: nil
        )
    }

    /// How long ago the iPhone sent this. nil when that isn't known.
    public func cachedAgeLabel(
        now: Date = Date(), timeZone: TimeZone = .current, style: PocketIonTime.Style = .line, _ language: AppLanguage
    ) -> String? {
        PocketIonTime.agoOrNil(generatedAt, now: now, timeZone: timeZone, style: style, language)
    }

    /// Compares semantic snapshot content while ignoring `generatedAt`, so `WatchConnectivityBridge`
    /// deduplicates identical bursts without suppressing real device online/offline or session updates.
    public func contentEquals(_ other: WatchCompanionSnapshot) -> Bool {
        withoutClock.hasSameContent(as: other.withoutClock)
    }

    /// Leaves out what changes with time alone and is not shown on the Watch. Compared as it is, a sent
    /// message or a pending approval would look new on every check and wake the Watch each time.
    private var withoutClock: WatchCompanionSnapshot {
        var copy = self
        copy.activeApproval?.relativeTimeLabel = ""
        for idx in copy.sessions.indices {
            copy.sessions[idx].pendingApproval?.relativeTimeLabel = ""
        }
        for idx in copy.queuedMessageStatuses.indices {
            copy.queuedMessageStatuses[idx].updatedAt = .distantPast
        }
        return copy
    }

    private func hasSameContent(as other: WatchCompanionSnapshot) -> Bool {
        version == other.version
            && activeDeviceId == other.activeDeviceId
            && activeDeviceName == other.activeDeviceName
            && activeDeviceKind == other.activeDeviceKind
            && activeDeviceOnline == other.activeDeviceOnline
            && showsAllHosts == other.showsAllHosts
            && phoneOnline == other.phoneOnline
            && devices == other.devices
            && sessions == other.sessions
            && activeApproval == other.activeApproval
            && preferredLanguageCode == other.preferredLanguageCode
            && queuedMessageStatuses == other.queuedMessageStatuses
    }

    /// Compares only the lightweight metadata that matters when the Watch app is not actively open
    /// (devices, host/phone reachability, pending approvals, queued delivery statuses, and per-session
    /// status/step progress), ignoring streaming `recentMessages`, `artifactSummary`, and `changes`
    /// churn so background `updateApplicationContext` never wakes Watch on every streaming token.
    public func backgroundContextEquals(_ other: WatchCompanionSnapshot) -> Bool {
        withoutClock.hasSameBackgroundContext(as: other.withoutClock)
    }

    private func hasSameBackgroundContext(as other: WatchCompanionSnapshot) -> Bool {
        guard version == other.version
            && activeDeviceId == other.activeDeviceId
            && activeDeviceName == other.activeDeviceName
            && activeDeviceKind == other.activeDeviceKind
            && activeDeviceOnline == other.activeDeviceOnline
            && showsAllHosts == other.showsAllHosts
            && phoneOnline == other.phoneOnline
            && devices == other.devices
            && activeApproval == other.activeApproval
            && preferredLanguageCode == other.preferredLanguageCode
            && queuedMessageStatuses == other.queuedMessageStatuses
            && sessions.count == other.sessions.count else {
            return false
        }
        for (lhs, rhs) in zip(sessions, other.sessions) {
            if lhs.cascadeId != rhs.cascadeId
                || lhs.title != rhs.title
                || lhs.status != rhs.status
                || lhs.isCloud != rhs.isCloud
                || lhs.currentStepIndex != rhs.currentStepIndex
                || lhs.totalSteps != rhs.totalSteps
                || lhs.statusSubtitle != rhs.statusSubtitle
                || lhs.hasUnread != rhs.hasUnread
                || lhs.hostName != rhs.hostName
                || lhs.hostOnline != rhs.hostOnline
                || lhs.pendingApproval != rhs.pendingApproval {
                return false
            }
        }
        return true
    }

    /// True when the snapshot has a user-visible state transition that warrants pushing to a
    /// backgrounded Watch immediately (new/resolved approval, a task that stopped, device/network
    /// connectivity shift, or queued Watch message status change).
    public func hasUrgentBackgroundTransition(from previous: WatchCompanionSnapshot?) -> Bool {
        guard let previous else { return true }
        return withoutClock.hasUrgentTransition(from: previous.withoutClock)
    }

    private func hasUrgentTransition(from previous: WatchCompanionSnapshot) -> Bool {
        if activeApproval != previous.activeApproval
            || activeDeviceId != previous.activeDeviceId
            || activeDeviceOnline != previous.activeDeviceOnline
            || needsSignIn != previous.needsSignIn
            || showsAllHosts != previous.showsAllHosts
            || phoneOnline != previous.phoneOnline
            || queuedMessageStatuses != previous.queuedMessageStatuses {
            return true
        }
        let prevStatusById = previous.statusByCascadeId
        let nextStatusById = statusByCascadeId
        let prevUnreadById = previous.unreadByCascadeId
        // The dot goes on, and out once it is read, on the Watch as fast as on iPhone.
        if unreadByCascadeId.contains(where: { cid, isUnread in prevUnreadById[cid].map { $0 != isUnread } ?? false }) {
            return true
        }
        for (cid, nextStatus) in nextStatusById {
            let prevStatus = prevStatusById[cid]
            guard prevStatus != nextStatus else { continue }
            // A task that stops running may be the last thing iPhone sees before it is suspended.
            if prevStatus == .running || prevStatus == .waitingApproval
                || nextStatus == .waitingApproval || nextStatus == .done || nextStatus == .error {
                return true
            }
        }
        for (cid, prevStatus) in prevStatusById where nextStatusById[cid] == nil {
            if prevStatus == .waitingApproval || prevStatus == .running {
                return true
            }
        }
        return false
    }

    /// The same session listed twice must not crash the iPhone app, so the first one counts.
    private var statusByCascadeId: [String: WatchSessionStatus] {
        Dictionary(sessions.map { ($0.cascadeId, $0.status) }, uniquingKeysWith: { first, _ in first })
    }

    private var unreadByCascadeId: [String: Bool] {
        Dictionary(sessions.map { ($0.cascadeId, $0.hasUnread) }, uniquingKeysWith: { first, _ in first })
    }

    /// Fallback destination when watchOS launches `PocketIonWatch` from a Live Activity via
    /// `NSUserActivityTypeLiveActivity` without delivering a specific `widgetURL`.
    public func liveActivityFallbackRoute() -> WatchDeepLinkRoute {
        if let approval = activeApproval
            ?? sessions.first(where: { $0.pendingApproval != nil })?.pendingApproval {
            return .approval(cascadeId: approval.cascadeId)
        }
        if let waiting = sessions.first(where: { $0.status == .waitingApproval }) {
            return .session(cascadeId: waiting.cascadeId)
        }
        if let running = sessions.first(where: { $0.status == .running }) {
            return .session(cascadeId: running.cascadeId)
        }
        if let failed = sessions.first(where: { $0.status == .error && $0.hasUnread }) {
            return .session(cascadeId: failed.cascadeId)
        }
        if let unread = sessions.first(where: { $0.hasUnread }) {
            return .session(cascadeId: unread.cascadeId)
        }
        return .home
    }

    /// Compact signature of ONLY the fields rendered by `PocketIonStatusComplication` so
    /// `WatchAppStore` avoids waking `PocketIonWatchWidgets` when chat messages stream without
    /// altering any complication display state.
    public var complicationContentSignature: String {
        let primaryApproval = activeApproval
            ?? sessions.first(where: { $0.status == .waitingApproval })?.pendingApproval
        let waitingCount = sessions.filter { $0.status == .waitingApproval }.count
        let runningSessions = sessions.filter { $0.status == .running }
        let firstRunning = runningSessions.first
        let ended = firstEnded
        return [
            activeDeviceName,
            activeDeviceOnline ? "1" : "0",
            phoneOnline ? "1" : "0",
            devices.isEmpty ? "1" : "0",
            preferredLanguageCode ?? "",
            String(waitingCount),
            primaryApproval?.id ?? "",
            primaryApproval?.cascadeTitle ?? "",
            String(primaryApproval?.stepIndex ?? -1),
            String(primaryApproval?.totalSteps ?? -1),
            String(runningSessions.count),
            firstRunning?.cascadeId ?? "",
            firstRunning?.title ?? "",
            String(firstRunning?.currentStepIndex ?? -1),
            String(firstRunning?.totalSteps ?? -1),
            ended?.cascadeId ?? "",
            ended?.title ?? "",
            ended?.status.rawValue ?? "",
            ended?.hasUnread == true ? "1" : "0"
        ].joined(separator: "|")
    }

    /// The part of `complicationContentSignature` that says what state things are in. Unlike the step
    /// count or which running task comes first, a change here should reach the watch face at once.
    public var complicationStatusSignature: String {
        let approval = activeApproval ?? sessions.first(where: { $0.status == .waitingApproval })?.pendingApproval
        func count(_ status: WatchSessionStatus) -> String { String(sessions.filter { $0.status == status }.count) }
        return [
            activeDeviceName,
            activeDeviceOnline ? "1" : "0",
            phoneOnline ? "1" : "0",
            devices.isEmpty ? "1" : "0",
            preferredLanguageCode ?? "",
            approval?.id ?? "",
            String(approval?.stepIndex ?? -1),
            count(.waitingApproval),
            count(.running),
            // The dot has to go out when the conversation is read.
            firstEnded?.cascadeId ?? "",
            firstEnded?.status.rawValue ?? "",
            firstEnded?.hasUnread == true ? "1" : "0"
        ].joined(separator: "|")
    }

    public var hasActiveWork: Bool {
        activeApproval != nil || sessions.contains { $0.status == .running || $0.status == .waitingApproval }
    }

    /// Strips heavy chat/artifact/diff details while preserving all list metadata and pending approvals
    /// for battery-friendly background `updateApplicationContext` delivery.
    public func strippedForBackgroundContext() -> WatchCompanionSnapshot {
        var copy = self
        for idx in copy.sessions.indices {
            if !copy.sessions[idx].recentMessages.isEmpty
                || copy.sessions[idx].artifactSummary != nil
                || copy.sessions[idx].changes != nil
                || copy.sessions[idx].hasHydratedDetails {
                copy.sessions[idx].recentMessages = []
                copy.sessions[idx].artifactSummary = nil
                copy.sessions[idx].changes = nil
                copy.sessions[idx].hasHydratedDetails = false
            }
        }
        return copy
    }
}

/// Command sent from Apple Watch `PocketIonWatch` → iPhone `PocketIon`.
public struct WatchRemoteCommand: Codable, Sendable, Equatable, Identifiable {
    /// Maximum age for approval-class commands arriving on iPhone (drop stale delayed approvals).
    public static let approvalMaxAgeSeconds: TimeInterval = 30.0
    /// Maximum age for a queued Watch message before it expires to `Not sent · Send again`.
    public static let messageQueueMaxAgeSeconds: TimeInterval = 15.0 * 60.0

    public var id: String
    public var kind: WatchRemoteCommandKind
    public var deviceId: String?
    public var cascadeId: String?
    public var stepIndex: Int?
    /// `WatchPendingApproval.requestId` of the request an approve or deny was taken on.
    public var approvalRequestId: String?
    /// For `.fetchSessionDetail`: load the page before this step instead of the latest one.
    public var beforeStepIndex: Int?
    /// For `.requestRefresh`: the `detailStamp` the Watch already has.
    public var knownDetailStamp: Int?
    public var artifactPath: String?
    public var text: String?
    /// For `.answerQuestion`: the exact words of the chosen options.
    public var answers: [String]?
    public var handoffTarget: WatchPhoneHandoffTarget?
    /// Optional approval scope (`once` / `session` / `always`) for `.approveCommand`.
    public var approvalScope: WatchApprovalGrantScope?
    /// Indicates the approval was triggered via guarded spoken `Yes` confirmation (low-risk only).
    public var confirmedByVoice: Bool
    /// Indicates watchOS verified the watch was unlocked and worn on wrist via
    /// `LAPolicy.deviceOwnerAuthenticationWithWristDetection` before dispatching an approval command.
    public var wristVerified: Bool
    /// Optional runtime performance & battery telemetry piggybacked on periodic `.requestRefresh` commands.
    public var watchTelemetry: WatchTelemetrySnapshot?
    public var createdAt: Date

    private enum CodingKeys: String, CodingKey {
        case id, kind, deviceId, cascadeId, stepIndex, approvalRequestId, artifactPath, text, handoffTarget
        case approvalScope, confirmedByVoice, wristVerified, watchTelemetry, createdAt, beforeStepIndex, knownDetailStamp, answers
    }

    public init(
        id: String = UUID().uuidString,
        kind: WatchRemoteCommandKind,
        deviceId: String? = nil,
        cascadeId: String? = nil,
        stepIndex: Int? = nil,
        approvalRequestId: String? = nil,
        beforeStepIndex: Int? = nil,
        knownDetailStamp: Int? = nil,
        artifactPath: String? = nil,
        text: String? = nil,
        answers: [String]? = nil,
        handoffTarget: WatchPhoneHandoffTarget? = nil,
        approvalScope: WatchApprovalGrantScope? = nil,
        confirmedByVoice: Bool = false,
        wristVerified: Bool = false,
        watchTelemetry: WatchTelemetrySnapshot? = nil,
        createdAt: Date = Date()
    ) {
        self.id = id
        self.kind = kind
        self.deviceId = deviceId
        self.cascadeId = cascadeId
        self.stepIndex = stepIndex
        self.approvalRequestId = approvalRequestId
        self.beforeStepIndex = beforeStepIndex
        self.knownDetailStamp = knownDetailStamp
        self.artifactPath = artifactPath
        self.text = text
        self.answers = answers
        self.handoffTarget = handoffTarget
        self.approvalScope = approvalScope
        self.confirmedByVoice = confirmedByVoice
        self.wristVerified = wristVerified
        self.watchTelemetry = watchTelemetry
        self.createdAt = createdAt
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        self.id = try container.decode(String.self, forKey: .id)
        self.kind = try container.decode(WatchRemoteCommandKind.self, forKey: .kind)
        self.deviceId = try container.decodeIfPresent(String.self, forKey: .deviceId)
        self.cascadeId = try container.decodeIfPresent(String.self, forKey: .cascadeId)
        self.stepIndex = try container.decodeIfPresent(Int.self, forKey: .stepIndex)
        self.approvalRequestId = try container.decodeIfPresent(String.self, forKey: .approvalRequestId)
        self.beforeStepIndex = try container.decodeIfPresent(Int.self, forKey: .beforeStepIndex)
        self.knownDetailStamp = try container.decodeIfPresent(Int.self, forKey: .knownDetailStamp)
        self.artifactPath = try container.decodeIfPresent(String.self, forKey: .artifactPath)
        self.text = try container.decodeIfPresent(String.self, forKey: .text)
        self.answers = try container.decodeIfPresent([String].self, forKey: .answers)
        self.handoffTarget = try container.decodeIfPresent(WatchPhoneHandoffTarget.self, forKey: .handoffTarget)
        self.approvalScope = try container.decodeIfPresent(WatchApprovalGrantScope.self, forKey: .approvalScope)
        self.confirmedByVoice = try container.decodeIfPresent(Bool.self, forKey: .confirmedByVoice) ?? false
        self.wristVerified = try container.decodeIfPresent(Bool.self, forKey: .wristVerified) ?? false
        self.watchTelemetry = try container.decodeIfPresent(WatchTelemetrySnapshot.self, forKey: .watchTelemetry)
        self.createdAt = try container.decode(Date.self, forKey: .createdAt)
    }

    /// Returns true when an approval-class command is older than `approvalMaxAgeSeconds` (30s).
    public func isApprovalExpired(now: Date = Date()) -> Bool {
        guard kind.requiresLivePathOnly else { return false }
        return now.timeIntervalSince(createdAt) > Self.approvalMaxAgeSeconds
    }

    /// Words that waited too long are not delivered late. The Watch gives up on them too, but only while its app runs.
    public func isMessageExpired(now: Date = Date()) -> Bool {
        guard kind == .sendVoiceReply || kind == .createVoiceTask else { return false }
        return now.timeIntervalSince(createdAt) >= Self.messageQueueMaxAgeSeconds
    }

    /// Derives a concise task title from a spoken voice prompt when creating a new task from Apple Watch.
    public static func derivedTaskTitle(from prompt: String) -> String {
        let cleaned = prompt
            .replacingOccurrences(of: "\n", with: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleaned.isEmpty else { return "New voice task" }
        let words = cleaned.split(whereSeparator: \.isWhitespace)
        let candidate = words.prefix(4).joined(separator: " ")
        if candidate.count <= 28 {
            return candidate
        }
        return String(candidate.prefix(27)) + "…"
    }
}

/// Path A Watch -> iPhone native `SFSpeechRecognizer` audio transcription request over `WatchConnectivity`.
public struct WatchVoiceAudioRequest: Codable, Sendable, Equatable {
    public var sessionId: String
    public var sampleRate: Int
    public var pcm16MonoData: Data
    public var localeHint: String?
    public var purpose: WatchVoiceCapturePurpose
    public var isFinal: Bool
    /// What the iPhone does with the words, without asking the Watch again: `.sendVoiceReply`,
    /// `.createVoiceTask` or `.answerQuestion`, still without `text`. Its `id` counts once, however often the sound arrives.
    /// `nil` from an older Watch, which waits for the words and sends them itself.
    public var command: WatchRemoteCommand?
    /// How `pcm16MonoData` is packed. `nil` is `.pcm16`.
    public var format: WatchVoiceAudioFormat?

    public init(
        sessionId: String = UUID().uuidString,
        sampleRate: Int = 16_000,
        pcm16MonoData: Data,
        localeHint: String? = nil,
        purpose: WatchVoiceCapturePurpose = .dictatePrompt,
        isFinal: Bool = true,
        command: WatchRemoteCommand? = nil,
        format: WatchVoiceAudioFormat? = nil
    ) {
        self.sessionId = sessionId
        self.sampleRate = sampleRate
        self.pcm16MonoData = pcm16MonoData
        self.localeHint = localeHint
        self.purpose = purpose
        self.isFinal = isFinal
        self.command = command
        self.format = format
    }
}

/// Path A iPhone -> Watch native `SFSpeechRecognizer` transcription result.
public struct WatchVoiceTranscriptResponse: Codable, Sendable, Equatable {
    public var sessionId: String
    public var committedText: String
    public var partialText: String
    public var isFinal: Bool
    public var detectedApprovalIntent: WatchVoiceApprovalIntent
    public var errorMessage: String?
    /// What came of `WatchVoiceAudioRequest.command`. `nil` from an older iPhone, which only writes the words down.
    public var commandAck: WatchCommandAck?
    /// Why there are no words. `nil` from an older iPhone.
    public var failure: WatchVoiceFailure?

    public init(
        sessionId: String,
        committedText: String,
        partialText: String = "",
        isFinal: Bool = true,
        detectedApprovalIntent: WatchVoiceApprovalIntent = .none,
        errorMessage: String? = nil,
        commandAck: WatchCommandAck? = nil,
        failure: WatchVoiceFailure? = nil
    ) {
        self.sessionId = sessionId
        self.committedText = committedText
        self.partialText = partialText
        self.isFinal = isFinal
        self.detectedApprovalIntent = detectedApprovalIntent
        self.errorMessage = errorMessage
        self.commandAck = commandAck
        self.failure = failure
    }
}

// MARK: - WatchConnectivity Wire Codec & Notification Constants

public enum WatchConnectivityCodec {
    public static let snapshotKey = "pocketion_watch_snapshot_v1"
    public static let commandKey = "pocketion_watch_command_v1"
    public static let commandAckKey = "pocketion_watch_command_ack_v1"
    public static let voiceAudioRequestKey = "pocketion_watch_voice_audio_req_v1"
    public static let voiceTranscriptResponseKey = "pocketion_watch_voice_transcript_res_v1"
    public static let voiceAudioFileKindKey = "pocketion_watch_voice_audio_file_v1"
    public static let complicationDeepLinkScheme = "pocketion-watch"
    public static let handoffActivityType = "com.thousandtimes.pocketion.handoff"
    public static let approvalNotificationCategory = "POCKETION_APPROVAL_REQUEST"
    public static let approvalRequestIdKey = "approvalRequestId"
    public static let allowActionIdentifier = "POCKETION_APPROVAL_ALLOW"
    public static let denyActionIdentifier = "POCKETION_APPROVAL_DENY"
    public static let replyVoiceActionIdentifier = "POCKETION_APPROVAL_REPLY_VOICE"

    private static func makeEncoder() -> JSONEncoder {
        let enc = JSONEncoder()
        enc.dateEncodingStrategy = .iso8601
        return enc
    }

    private static var encoder: JSONEncoder {
        makeEncoder()
    }

    private static var decoder: JSONDecoder {
        let dec = JSONDecoder()
        dec.dateDecodingStrategy = .iso8601
        return dec
    }

    /// Safe wire byte budget well below Apple's 65,536-byte `WCSession` applicationContext / sendMessage cap.
    public static let maxWirePayloadBytes = 48 * 1024
    /// A refresh reply carries the list and the open conversation together.
    static let maxRefreshReplyBytes = 60 * 1024
    static let maxRefreshDetailBytes = 16 * 1024

    public static func encodeSnapshot(_ snapshot: WatchCompanionSnapshot) -> Data? {
        try? makeEncoder().encode(snapshot)
    }

    /// Encodes `snapshot` within `maxBytes` so multi-byte UTF-8 session histories never fail `WCSession`
    /// delivery with `WCErrorCodePayloadTooLarge` (65 KB hard limit).
    /// Prioritizes keeping as many lightweight session rows as fit (details are fetched on demand when tapped).
    public static func compactSnapshotForWire(
        _ snapshot: WatchCompanionSnapshot,
        maxBytes: Int = maxWirePayloadBytes
    ) -> (snapshot: WatchCompanionSnapshot, data: Data)? {
        let enc = makeEncoder()
        @inline(__always)
        func encode(_ value: WatchCompanionSnapshot) -> Data? {
            try? enc.encode(value)
        }

        if let raw = encode(snapshot), raw.count <= maxBytes {
            return (snapshot, raw)
        }

        // Pass 1: Keep first 2 sessions (and any waiting-approval session) rich; turn remaining rows lightweight.
        var candidate = snapshot
        var pass1Changed = false
        for idx in candidate.sessions.indices where idx >= 2 && candidate.sessions[idx].status != .waitingApproval {
            if !candidate.sessions[idx].recentMessages.isEmpty
                || candidate.sessions[idx].artifactSummary != nil
                || candidate.sessions[idx].changes != nil {
                candidate.sessions[idx].recentMessages = []
                candidate.sessions[idx].artifactSummary = nil
                candidate.sessions[idx].changes = nil
                candidate.sessions[idx].hasHydratedDetails = false
                pass1Changed = true
            }
        }
        if pass1Changed, let data = encode(candidate), data.count <= maxBytes {
            return (candidate, data)
        }

        // Pass 2: Strip details from every non-top session (keeping pendingApproval intact) and compact top session.
        var pass2Changed = false
        for idx in candidate.sessions.indices {
            if idx == 0 {
                let compacted = compactMessages(
                    candidate.sessions[idx].recentMessages,
                    maxCount: 4,
                    maxChars: 100
                )
                if compacted != candidate.sessions[idx].recentMessages {
                    candidate.sessions[idx].recentMessages = compacted
                    pass2Changed = true
                }
            } else {
                if !candidate.sessions[idx].recentMessages.isEmpty
                    || candidate.sessions[idx].artifactSummary != nil
                    || candidate.sessions[idx].changes != nil {
                    candidate.sessions[idx].recentMessages = []
                    candidate.sessions[idx].artifactSummary = nil
                    candidate.sessions[idx].changes = nil
                    candidate.sessions[idx].hasHydratedDetails = false
                    pass2Changed = true
                }
            }
        }
        if pass2Changed, let data = encode(candidate), data.count <= maxBytes {
            return (candidate, data)
        }

        // Pass 2.5: Trim non-active-host sessions first before trimming active-host sessions.
        if candidate.showsAllHosts != true && candidate.activeDeviceKind != .allHosts {
            var activeIndices: [Int] = []
            var otherIndices: [Int] = []
            for idx in candidate.sessions.indices {
                if candidate.sessions[idx].belongsToActiveHost(in: candidate) {
                    activeIndices.append(idx)
                } else {
                    otherIndices.append(idx)
                }
            }
            if !otherIndices.isEmpty {
                var remainingOtherCount = otherIndices.count
                while remainingOtherCount > 0 {
                    remainingOtherCount -= 1
                    let keptOther = Set(otherIndices.prefix(remainingOtherCount))
                    let keptActive = Set(activeIndices)
                    var trimmed = candidate
                    trimmed.sessions = candidate.sessions.enumerated().compactMap { idx, session in
                        (keptActive.contains(idx) || keptOther.contains(idx)) ? session : nil
                    }
                    if let data = encode(trimmed), data.count <= maxBytes {
                        return (trimmed, data)
                    }
                }
                candidate.sessions = activeIndices.map { candidate.sessions[$0] }
                if let data = encode(candidate), data.count <= maxBytes {
                    return (candidate, data)
                }
            }
        }

        // Pass 3: Strip secondary bodies from top session too so maximum lightweight list rows fit in the budget.
        if !candidate.sessions.isEmpty {
            let hadSecondary = candidate.sessions[0].artifactSummary != nil
                || candidate.sessions[0].changes != nil
                || candidate.sessions[0].hasHydratedDetails
            let compactedTop = compactMessages(
                candidate.sessions[0].recentMessages,
                maxCount: 1,
                maxChars: 60
            )
            let topChanged = hadSecondary || compactedTop != candidate.sessions[0].recentMessages
            if topChanged {
                candidate.sessions[0].artifactSummary = nil
                candidate.sessions[0].changes = nil
                candidate.sessions[0].recentMessages = compactedTop
                candidate.sessions[0].hasHydratedDetails = false
                if let data = encode(candidate), data.count <= maxBytes {
                    return (candidate, data)
                }
            }
            if !candidate.sessions[0].recentMessages.isEmpty {
                candidate.sessions[0].recentMessages = []
                if let data = encode(candidate), data.count <= maxBytes {
                    return (candidate, data)
                }
            }
        }

        // Pass 4: Binary-search the largest session prefix that fits cleanly inside `maxBytes`
        // (avoids jumping down to a tiny hardcoded count when 80–120+ lightweight rows fit).
        var low = 0
        var high = candidate.sessions.count
        var best: (snapshot: WatchCompanionSnapshot, data: Data)? = nil
        while low <= high {
            let mid = (low + high) / 2
            var trimmed = candidate
            trimmed.sessions = Array(candidate.sessions.prefix(mid))
            if let data = encode(trimmed), data.count <= maxBytes {
                best = (trimmed, data)
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return best
    }

    /// Compacts a single on-demand session detail snapshot so `WatchCommandAck` stays safely within `maxBytes`.
    public static func compactSessionDetailForWire(
        _ detail: WatchSessionSnapshot,
        maxBytes: Int = maxWirePayloadBytes - 2048
    ) -> WatchSessionSnapshot {
        let enc = makeEncoder()
        if let raw = try? enc.encode(detail), raw.count <= maxBytes {
            return detail
        }
        var candidate = detail
        if var changes = candidate.changes {
            changes.compactFiles = Array(changes.compactFiles.prefix(8))
            changes.worthALookFiles = Array(changes.worthALookFiles.prefix(4))
            changes.intentGroups = changes.intentGroups.map { grp in
                var copy = grp
                copy.filePaths = []
                return copy
            }
            candidate.changes = changes
        }
        if let raw = try? enc.encode(candidate), raw.count <= maxBytes {
            return candidate
        }
        // The Watch can ask for the messages dropped here, so shorten the page before the text.
        while candidate.recentMessages.count > 4 {
            candidate = droppingOldestMessage(from: candidate)
            if let raw = try? enc.encode(candidate), raw.count <= maxBytes { return candidate }
        }
        candidate.artifactSummary = nil
        candidate.changes = nil
        while let raw = try? enc.encode(candidate), raw.count > maxBytes, candidate.recentMessages.count > 1 {
            candidate = droppingOldestMessage(from: candidate)
        }
        if let raw = try? enc.encode(candidate), raw.count > maxBytes {
            candidate.recentMessages = compactMessages(candidate.recentMessages, maxCount: 1, maxChars: 80)
        }
        return candidate
    }

    /// Shortens the page from its oldest end only. The Watch keeps what it already has above, so
    /// nothing is lost. Returns `nil` when it still does not fit with one message left.
    static func trimmingOldestMessages(of detail: WatchSessionSnapshot, toFit maxBytes: Int) -> WatchSessionSnapshot? {
        let enc = makeEncoder()
        var candidate = detail
        while let raw = try? enc.encode(candidate) {
            if raw.count <= maxBytes { return candidate }
            guard candidate.recentMessages.count > 1 else { return nil }
            candidate = droppingOldestMessage(from: candidate)
        }
        return nil
    }

    private static func droppingOldestMessage(from detail: WatchSessionSnapshot) -> WatchSessionSnapshot {
        var next = detail
        next.recentMessages = Array(detail.recentMessages.dropFirst())
        // The work before the message that is now first stays with it, so the next page ends right before that work.
        if let start = detail.recentMessages.first?.stepIndex {
            next.historyWindow?.startStepIndex = start + 1
        }
        return next
    }

    private static func compactMessages(
        _ messages: [WatchChatBubbleItem],
        maxCount: Int,
        maxChars: Int
    ) -> [WatchChatBubbleItem] {
        Array(messages.suffix(maxCount)).map { item in
            var copy = item
            if copy.text.count > maxChars {
                copy.text = String(WatchTranscriptProjector.withoutRows(copy.text).prefix(maxChars)) + "…"
                copy.rows = nil
                copy.isTruncated = true
            }
            return copy
        }
    }

    public static func decodeSnapshot(from data: Data) -> WatchCompanionSnapshot? {
        try? decoder.decode(WatchCompanionSnapshot.self, from: data)
    }

    public static func encodeSnapshotPayload(_ snapshot: WatchCompanionSnapshot) -> [String: Any]? {
        guard let packed = compactSnapshotForWire(snapshot) else { return nil }
        return [snapshotKey: packed.data]
    }

    public static func decodeSnapshotPayload(_ payload: [String: Any]) -> WatchCompanionSnapshot? {
        if let data = payload[snapshotKey] as? Data {
            return decodeSnapshot(from: data)
        }
        if let b64 = payload[snapshotKey] as? String, let data = Data(base64Encoded: b64) {
            return decodeSnapshot(from: data)
        }
        return nil
    }

    public static func encodeCommand(_ command: WatchRemoteCommand) -> Data? {
        try? encoder.encode(command)
    }

    public static func decodeCommand(from data: Data) -> WatchRemoteCommand? {
        try? decoder.decode(WatchRemoteCommand.self, from: data)
    }

    public static func encodeCommandPayload(_ command: WatchRemoteCommand) -> [String: Any]? {
        guard let data = encodeCommand(command) else { return nil }
        return [commandKey: data]
    }

    public static func decodeCommandPayload(_ payload: [String: Any]) -> WatchRemoteCommand? {
        if let data = payload[commandKey] as? Data {
            return decodeCommand(from: data)
        }
        if let b64 = payload[commandKey] as? String, let data = Data(base64Encoded: b64) {
            return decodeCommand(from: data)
        }
        return nil
    }

    public static func encodeCommandAck(_ ack: WatchCommandAck) -> Data? {
        try? encoder.encode(ack)
    }

    public static func decodeCommandAck(from data: Data) -> WatchCommandAck? {
        try? decoder.decode(WatchCommandAck.self, from: data)
    }

    public static func encodeCommandAckPayload(_ ack: WatchCommandAck) -> [String: Any] {
        var dict: [String: Any] = ["ack": ack.accepted]
        if let reason = ack.reason, !reason.isEmpty {
            dict["reason"] = reason
        }
        if let data = encodeCommandAck(ack) {
            dict[commandAckKey] = data
        }
        return dict
    }

    public static func decodeCommandAckPayload(_ payload: [String: Any]) -> WatchCommandAck {
        if let data = payload[commandAckKey] as? Data, let decoded = decodeCommandAck(from: data) {
            return decoded
        }
        if let b64 = payload[commandAckKey] as? String,
           let data = Data(base64Encoded: b64),
           let decoded = decodeCommandAck(from: data) {
            return decoded
        }
        let accepted = (payload["ack"] as? Bool) ?? false
        let reason = payload["reason"] as? String
        return WatchCommandAck(accepted: accepted, reason: reason)
    }

    public static func encodeVoiceAudioRequest(_ request: WatchVoiceAudioRequest) -> Data? {
        try? encoder.encode(request)
    }

    public static func decodeVoiceAudioRequest(from data: Data) -> WatchVoiceAudioRequest? {
        try? decoder.decode(WatchVoiceAudioRequest.self, from: data)
    }

    public static func encodeVoiceAudioRequestPayload(_ request: WatchVoiceAudioRequest) -> [String: Any]? {
        guard let data = encodeVoiceAudioRequest(request) else { return nil }
        return [voiceAudioRequestKey: data]
    }

    public static func decodeVoiceAudioRequestPayload(_ payload: [String: Any]) -> WatchVoiceAudioRequest? {
        if let data = payload[voiceAudioRequestKey] as? Data {
            return decodeVoiceAudioRequest(from: data)
        }
        if let b64 = payload[voiceAudioRequestKey] as? String, let data = Data(base64Encoded: b64) {
            return decodeVoiceAudioRequest(from: data)
        }
        return nil
    }

    public static func encodeVoiceTranscriptResponse(_ response: WatchVoiceTranscriptResponse) -> Data? {
        try? encoder.encode(response)
    }

    public static func decodeVoiceTranscriptResponse(from data: Data) -> WatchVoiceTranscriptResponse? {
        try? decoder.decode(WatchVoiceTranscriptResponse.self, from: data)
    }

    public static func encodeVoiceTranscriptResponsePayload(_ response: WatchVoiceTranscriptResponse) -> [String: Any]? {
        guard let data = encodeVoiceTranscriptResponse(response) else { return nil }
        return [voiceTranscriptResponseKey: data]
    }

    public static func decodeVoiceTranscriptResponsePayload(_ payload: [String: Any]) -> WatchVoiceTranscriptResponse? {
        if let data = payload[voiceTranscriptResponseKey] as? Data {
            return decodeVoiceTranscriptResponse(from: data)
        }
        if let b64 = payload[voiceTranscriptResponseKey] as? String, let data = Data(base64Encoded: b64) {
            return decodeVoiceTranscriptResponse(from: data)
        }
        return nil
    }

    public static func pendingApproval(fromNotificationUserInfo userInfo: [AnyHashable: Any]) -> WatchPendingApproval? {
        guard let cascadeId = userInfo["cascadeId"] as? String, !cascadeId.isEmpty else {
            return nil
        }
        let cascadeTitle = (userInfo["cascadeTitle"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        let rawCommandLine = userInfo["commandLine"] as? String
        let commandLine = (rawCommandLine?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == false)
            ? rawCommandLine!
            : "Approve pending action"
        let promptTitle = (userInfo["promptTitle"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        let cwd = (userInfo["workingDirectory"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        let detail = (userInfo["detailSummary"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        let isWholeCommand = userInfo["isWholeCommand"] as? Bool
        let subject = (userInfo[askKindKey] as? String).map {
            WatchAskSubject(
                kind: WatchAskKind(rawValue: $0) ?? .unknownFallback,
                name: userInfo[askNameKey] as? String,
                isWhole: userInfo[isWholeAskKey] as? Bool ?? false
            )
        }
        let hostName = (userInfo["hostName"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines)
        let stepIndex = (userInfo["stepIndex"] as? Int) ?? 1
        let totalSteps = (userInfo["totalSteps"] as? Int) ?? max(stepIndex, 1)
        return WatchPendingApproval(
            cascadeId: cascadeId,
            cascadeTitle: (cascadeTitle?.isEmpty == false ? cascadeTitle! : "Agent task"),
            stepIndex: stepIndex,
            totalSteps: totalSteps,
            promptTitle: (promptTitle?.isEmpty == false ? promptTitle! : "Run this command?"),
            commandLine: commandLine,
            workingDirectory: (cwd?.isEmpty == false ? cwd : nil),
            detailSummary: (detail?.isEmpty == false ? detail : nil),
            isWholeCommand: isWholeCommand,
            hostName: (hostName?.isEmpty == false ? hostName : nil),
            requestId: userInfo[approvalRequestIdKey] as? String,
            subject: subject
        )
    }

    private static let askKindKey = "askKind"
    private static let askNameKey = "askName"
    private static let isWholeAskKey = "isWholeAsk"

    /// The same request for the notification, read back by `pendingApproval(fromNotificationUserInfo:)`.
    public static func notificationUserInfo(for subject: WatchAskSubject) -> [String: Any] {
        var info: [String: Any] = [askKindKey: subject.kind.rawValue, isWholeAskKey: subject.isWhole]
        if let name = subject.name { info[askNameKey] = name }
        return info
    }
}

// MARK: - Watch Diff Intent-Grouping Triage Engine (`W05` / `W06`)

/// Automatically chooses compact per-file listing (`<= 5` files AND zero risk items, `W05`, allowing Watch `Accept all`)
/// or high-signal intent-grouped triage (`> 5` files OR any risk item, `W06`: `WORTH A LOOK` + `GROUPED` clusters + iPhone CTA).
/// Never exposes source code lines on Apple Watch—strictly file path, `A`/`M`/`D` badge, and one-line summary.
public enum WatchDiffTriageEngine {
    private static let highSignalBasenames: Set<String> = [
        "go.mod", "go.sum", "package.json", "package-lock.json", "pnpm-lock.yaml",
        "package.swift", "cargo.toml", "pyproject.toml", "build.gradle.kts",
        "project.yml", "info.plist", "dockerfile"
    ]

    private static let highSignalPathTokens: [String] = [
        "audit", "auth", "security", "crypto", "secret", "keychain", "permission",
        "migration", "schema", "billing", "payment", "policy", "entitlement"
    ]

    public static func buildChangesSnapshot(
        from diffs: [FilePatchDiff],
        compactThreshold: Int = WatchChangesSnapshot.defaultCompactThreshold
    ) -> WatchChangesSnapshot {
        let totalFiles = diffs.count
        let totalAdditions = diffs.reduce(0) { $0 + max(0, $1.additions) }
        let totalDeletions = diffs.reduce(0) { $0 + max(0, $1.deletions) }

        guard !diffs.isEmpty else {
            return WatchChangesSnapshot(
                totalFiles: 0,
                totalAdditions: 0,
                totalDeletions: 0,
                compactFiles: [],
                worthALookFiles: [],
                intentGroups: [],
                isGroupedMode: false
            )
        }

        // Always inspect risk / high-signal items first, even when `totalFiles <= 5`.
        var worthALook: [WatchChangedFileItem] = []
        var remainder: [FilePatchDiff] = []

        for diff in diffs {
            if let riskReason = classifyHighSignalReason(for: diff), worthALook.count < 4 {
                worthALook.append(
                    WatchChangedFileItem(
                        filePath: diff.filePath,
                        statusLetter: mapStatusLetter(diff.statusLetter),
                        summary: riskReason,
                        additions: diff.additions,
                        deletions: diff.deletions,
                        isWorthALook: true
                    )
                )
            } else {
                remainder.append(diff)
            }
        }

        // Only allow compact `Accept all` mode when `<= 5` files AND zero risk items were flagged.
        if totalFiles <= compactThreshold && worthALook.isEmpty {
            let items = diffs.map { diff in
                WatchChangedFileItem(
                    filePath: diff.filePath,
                    statusLetter: mapStatusLetter(diff.statusLetter),
                    summary: inferSummary(for: diff),
                    additions: diff.additions,
                    deletions: diff.deletions,
                    isWorthALook: false
                )
            }
            return WatchChangesSnapshot(
                totalFiles: totalFiles,
                totalAdditions: totalAdditions,
                totalDeletions: totalDeletions,
                compactFiles: items,
                worthALookFiles: [],
                intentGroups: [],
                isGroupedMode: false
            )
        }

        // For large change sets (> 5 files) without explicit risk hits, surface the largest change under WORTH A LOOK.
        if worthALook.isEmpty, let largest = remainder.max(by: { ($0.additions + $0.deletions) < ($1.additions + $1.deletions) }) {
            worthALook.append(
                WatchChangedFileItem(
                    filePath: largest.filePath,
                    statusLetter: mapStatusLetter(largest.statusLetter),
                    summary: inferSummary(for: largest),
                    additions: largest.additions,
                    deletions: largest.deletions,
                    isWorthALook: true
                )
            )
            remainder.removeAll { $0.filePath == largest.filePath }
        }

        let groups = clusterMechanicalDiffs(remainder)
        return WatchChangesSnapshot(
            totalFiles: totalFiles,
            totalAdditions: totalAdditions,
            totalDeletions: totalDeletions,
            compactFiles: [],
            worthALookFiles: worthALook,
            intentGroups: groups,
            isGroupedMode: true
        )
    }

    private static func mapStatusLetter(_ letter: GitFileStatusLetter) -> WatchFileStatusLetter {
        switch letter {
        case .added, .untracked: return .added
        case .modified: return .modified
        case .deleted: return .deleted
        case .renamed: return .renamed
        }
    }

    private static func classifyHighSignalReason(for diff: FilePatchDiff) -> String? {
        let lowerPath = diff.filePath.lowercased()
        let baseName = (lowerPath as NSString).lastPathComponent

        if highSignalBasenames.contains(baseName) {
            if diff.deletions > diff.additions {
                return "Removes a dependency"
            }
            return "Dependency or build config"
        }

        if highSignalPathTokens.contains(where: { lowerPath.contains($0) }) {
            if lowerPath.contains("audit") || lowerPath.contains("log") {
                return "Log field names change"
            }
            if lowerPath.contains("auth") || lowerPath.contains("security") || lowerPath.contains("permission") {
                return "Auth or permission change"
            }
            if lowerPath.contains("migration") || lowerPath.contains("schema") {
                return "Schema or migration edit"
            }
            return "High-impact module change"
        }

        if diff.statusLetter == .deleted && diff.deletions >= 25 {
            return "Deletes \(diff.deletions) lines"
        }

        return nil
    }

    private static func inferSummary(for diff: FilePatchDiff) -> String {
        let cleanedHunk = diff.hunkHeader
            .replacingOccurrences(of: #"@@[^@]+@@"#, with: "", options: .regularExpression)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        if !cleanedHunk.isEmpty && cleanedHunk.count >= 4 {
            return String(cleanedHunk.prefix(34))
        }
        switch diff.statusLetter {
        case .added, .untracked:
            return "New file (+\(diff.additions) lines)"
        case .deleted:
            return "Removed (-\(diff.deletions) lines)"
        case .renamed:
            return "Renamed & updated"
        case .modified:
            return "+\(diff.additions) -\(diff.deletions) lines updated"
        }
    }

    private static func clusterMechanicalDiffs(_ diffs: [FilePatchDiff]) -> [WatchFileIntentGroup] {
        var tests: [FilePatchDiff] = []
        var docs: [FilePatchDiff] = []
        var callSites: [FilePatchDiff] = []

        for diff in diffs {
            let lower = diff.filePath.lowercased()
            if lower.contains("test") || lower.contains("spec") {
                tests.append(diff)
            } else if lower.hasSuffix(".md") || lower.hasSuffix(".txt") || lower.contains("docs/") {
                docs.append(diff)
            } else {
                callSites.append(diff)
            }
        }

        var groups: [WatchFileIntentGroup] = []
        if !callSites.isEmpty {
            let dirs = distinctDirectoryCount(callSites)
            let dirText = dirs <= 1 ? "1 dir" : "\(dirs) dirs"
            groups.append(
                WatchFileIntentGroup(
                    id: "grp-callsites",
                    count: callSites.count,
                    title: "Call sites → updated",
                    subtitle: "Mechanical · \(dirText)",
                    filePaths: callSites.map(\.filePath)
                )
            )
        }
        if !tests.isEmpty {
            let dirs = distinctDirectoryCount(tests)
            let dirText = dirs <= 1 ? "1 dir" : "\(dirs) dirs"
            groups.append(
                WatchFileIntentGroup(
                    id: "grp-tests",
                    count: tests.count,
                    title: "Test suites",
                    subtitle: "Assertions · \(dirText)",
                    filePaths: tests.map(\.filePath)
                )
            )
        }
        if !docs.isEmpty {
            groups.append(
                WatchFileIntentGroup(
                    id: "grp-docs",
                    count: docs.count,
                    title: "Docs & specs",
                    subtitle: "Documentation",
                    filePaths: docs.map(\.filePath)
                )
            )
        }
        return groups
    }

    private static func distinctDirectoryCount(_ diffs: [FilePatchDiff]) -> Int {
        let dirs = Set(diffs.map { ($0.filePath as NSString).deletingLastPathComponent })
        return max(1, dirs.count)
    }
}

// MARK: - Watch Artifact Markdown Summarizer (`W04`)

/// Distills rich Markdown artifacts (`Walkthrough`, `Implementation Plan`) into title + `<= 3` concise numbered points
/// with inline monospace code and emerald performance metric spans plus a single primary action (`See changes` or `Proceed`).
public enum WatchArtifactSummarizer {
    public static func buildSummary(
        from artifact: ArtifactSnapshot,
        maxPoints: Int = WatchArtifactSummarySnapshot.maxKeyPoints
    ) -> WatchArtifactSummarySnapshot {
        let clampedMax = max(1, min(WatchArtifactSummarySnapshot.maxKeyPoints, maxPoints))
        let rawLines = artifact.content.components(separatedBy: .newlines)
        var headline = artifact.summary.trimmingCharacters(in: .whitespacesAndNewlines)
        var candidateBullets: [String] = []

        for raw in rawLines {
            let line = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !line.isEmpty else { continue }
            if line.hasPrefix("#") {
                let heading = line.drop(while: { $0 == "#" || $0 == " " })
                    .trimmingCharacters(in: .whitespacesAndNewlines)
                if headline.isEmpty && !heading.isEmpty {
                    headline = heading
                }
                continue
            }
            if line.hasPrefix("- ") || line.hasPrefix("* ") {
                let item = String(line.dropFirst(2)).trimmingCharacters(in: .whitespacesAndNewlines)
                if !item.isEmpty {
                    candidateBullets.append(item)
                }
                continue
            }
            if let range = line.range(of: #"^\d+[\.\)]\s+"#, options: .regularExpression) {
                let item = String(line[range.upperBound...]).trimmingCharacters(in: .whitespacesAndNewlines)
                if !item.isEmpty {
                    candidateBullets.append(item)
                }
            }
        }

        if headline.isEmpty {
            headline = artifact.title.isEmpty ? "Summary" : artifact.title
        }

        if candidateBullets.isEmpty {
            let sentences = artifact.content
                .replacingOccurrences(of: "\n", with: " ")
                .split(separator: ".")
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { $0.count >= 6 }
            candidateBullets = Array(sentences.prefix(clampedMax))
        }

        if candidateBullets.isEmpty && !artifact.summary.isEmpty {
            candidateBullets = [artifact.summary]
        }

        let points = candidateBullets.prefix(clampedMax).enumerated().map { idx, text in
            WatchArtifactPoint(
                index: idx + 1,
                spans: parseInlineSpans(from: text)
            )
        }

        let shortTitle: String = {
            switch artifact.kind {
            case .walkthrough: return "Walkthrough"
            case .implementationPlan: return "Plan"
            case .taskList: return "Tasks"
            default:
                return artifact.title.isEmpty ? "Artifact" : artifact.title
            }
        }()

        let primaryAction: WatchArtifactPrimaryAction = (artifact.kind == .implementationPlan || artifact.requestFeedback)
            ? .proceed
            : .seeChanges

        return WatchArtifactSummarySnapshot(
            id: artifact.id,
            title: shortTitle,
            headline: headline,
            artifactPath: artifact.artifactPath,
            points: points,
            primaryAction: primaryAction
        )
    }

    public static func parseInlineSpans(from rawText: String) -> [WatchStyledTextSpan] {
        let cleaned = rawText
            .replacingOccurrences(of: "**", with: "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleaned.isEmpty else { return [] }

        // First split by inline backticks (`code`).
        let parts = cleaned.components(separatedBy: "`")
        var spans: [WatchStyledTextSpan] = []

        for (idx, part) in parts.enumerated() {
            guard !part.isEmpty else { continue }
            if idx % 2 == 1 {
                spans.append(WatchStyledTextSpan(text: part, kind: .code))
            } else {
                spans.append(contentsOf: highlightMetrics(in: part))
            }
        }
        return spans.isEmpty ? [WatchStyledTextSpan(text: cleaned, kind: .plain)] : spans
    }

    private static func highlightMetrics(in segment: String) -> [WatchStyledTextSpan] {
        // Highlight compact numeric metrics like `3.8 ms`, `99.9%`, `12ms`, `0.4s`
        let pattern = #"\b\d+(?:\.\d+)?\s?(?:ms|s|%)\b"#
        guard let regex = try? NSRegularExpression(pattern: pattern, options: []) else {
            return [WatchStyledTextSpan(text: segment, kind: .plain)]
        }
        let ns = segment as NSString
        let matches = regex.matches(in: segment, range: NSRange(location: 0, length: ns.length))
        guard !matches.isEmpty else {
            return [WatchStyledTextSpan(text: segment, kind: .plain)]
        }

        var result: [WatchStyledTextSpan] = []
        var cursor = 0
        for match in matches {
            if match.range.location > cursor {
                let prefix = ns.substring(with: NSRange(location: cursor, length: match.range.location - cursor))
                result.append(WatchStyledTextSpan(text: prefix, kind: .plain))
            }
            let metric = ns.substring(with: match.range)
            result.append(WatchStyledTextSpan(text: metric, kind: .metricHighlight))
            cursor = match.range.location + match.range.length
        }
        if cursor < ns.length {
            result.append(WatchStyledTextSpan(text: ns.substring(from: cursor), kind: .plain))
        }
        return result
    }
}

// MARK: - Live Session Store -> Watch Snapshot Projector

/// Projects live `AntigravitySessionStore` state into a compact, Wire-ready `WatchCompanionSnapshot`.
/// Defense-in-depth validator on iPhone for Watch approval-class commands (`approveCommand`,
/// `denyCommand`, `proceedPlan`, `acceptAllChanges`). Drops stale (>30s), offline, unverified,
/// or already-resolved approval requests so delayed Watch commands can never land unexpectedly.
public enum WatchApprovalCommandValidator {
    public struct Decision: Sendable, Equatable {
        public let refusal: WatchRefusal?
        public var isAllowed: Bool { refusal == nil }

        public static let allow = Decision(refusal: nil)
        public static func reject(_ refusal: WatchRefusal) -> Decision {
            Decision(refusal: refusal)
        }
    }

    @MainActor
    public static func validate(
        _ command: WatchRemoteCommand,
        in store: AntigravitySessionStore,
        deliveredViaQueuedTransfer: Bool = false,
        now: Date = Date()
    ) -> Decision {
        guard command.kind.requiresLivePathOnly else {
            return .allow
        }
        if deliveredViaQueuedTransfer {
            return .reject(.notSent)
        }
        if command.kind.requiresWristUnlockApproval && !command.wristVerified {
            return .reject(.unlockWatch)
        }
        if command.isApprovalExpired(now: now) {
            return .reject(.notSent)
        }
        if !store.isVerificationMode && !store.isDeviceNetworkReachable {
            return .reject(.phoneOffline)
        }

        let targetCascadeId = (command.cascadeId?.isEmpty == false) ? command.cascadeId! : store.activeCascadeId
        let summary = store.summaries.first(where: { $0.cascadeId == targetCascadeId })
        if !store.isVerificationMode {
            let isCloudSession = summary?.isCloud ?? (store.selectedHostScope == .antigravityCloud)
            if isCloudSession {
                let cloudOk = store.isDeviceNetworkReachable && (
                    store.activeHost.channel == .cloudRelay
                        ? (store.isCloudOnline && !store.isCloudReauthRequired)
                        : store.isLiveBackendConnected
                )
                if !cloudOk {
                    let isRefused = store.isSignInRefused(by: .antigravityCloud)
                    return .reject(isRefused ? .signIn : .offline(name: "Cloud"))
                }
            } else {
                let hostName = summary?.originHostName ?? store.activeHost.hostname
                let hostOk = store.isLocalHostOnline(
                    instanceId: summary?.originInstanceUuid,
                    hostname: hostName
                )
                if !hostOk {
                    let scope = AgentsHostFilterScope.localHost(
                        id: summary?.originInstanceUuid ?? store.activeHost.instanceId, name: hostName
                    )
                    if store.isSignInRefused(by: scope) { return .reject(.signIn) }
                    let cleanName = hostName.trimmingCharacters(in: .whitespacesAndNewlines)
                    return .reject(.offline(name: cleanName.isEmpty ? "Mac" : cleanName))
                }
            }
        }

        if command.kind == .approveCommand || command.kind == .denyCommand || command.kind == .answerQuestion {
            let loadedWaitingSteps = (store.stepsByCascadeId[targetCascadeId] ?? []).filter(\.isWaitingForUser)
            let subagentWaitingSteps = store.pendingSubagentWaitingSteps(for: targetCascadeId).filter(\.isWaitingForUser)
            let summaryWaitingSteps = (summary?.pendingWaitingSteps ?? []).filter { $0.isWaitingForUser || $0.status == .waiting || $0.status == .blocked }
            let allWaitingSteps = loadedWaitingSteps + subagentWaitingSteps + summaryWaitingSteps
            if let expectedStepIdx = command.stepIndex {
                let matchesExactStep = allWaitingSteps.contains(where: { $0.stepIndex == expectedStepIdx })
                let matchesSummaryWaiting = allWaitingSteps.isEmpty
                    && (summary?.status == .waiting || summary?.status == .blocked)
                    && (summary?.currentStepIndex == expectedStepIdx || expectedStepIdx == max(1, summary?.currentStepIndex ?? 1))
                if !matchesExactStep && !matchesSummaryWaiting {
                    return .reject(.alreadyAnswered)
                }
            } else if allWaitingSteps.isEmpty && summary?.status != .waiting && summary?.status != .blocked {
                return .reject(.alreadyAnswered)
            }
        }

        return .allow
    }
}

@MainActor
public enum WatchCompanionProjector {
    /// Number of top sessions whose chat messages / diffs are preloaded inline in the main snapshot.
    /// Remaining rows travel as lightweight metadata and hydrate on demand when tapped on Watch.
    public static let defaultPreloadedDetailCount = 6

    /// Upper bound on sessions projected per Watch wire snapshot.
    /// Apple's `WCSession` 48–60 KB payload cap fits at most ~60–120 lightweight rows, so projecting
    /// 700–1000+ historical sessions wastes main-thread CPU and forces repeated JSON compaction passes
    /// only to discard the tail rows.
    public static let defaultMaxWireSessions = 140

    public static func project(
        from store: AntigravitySessionStore,
        maxSessions: Int? = defaultMaxWireSessions,
        preloadDetailCount: Int = defaultPreloadedDetailCount,
        queuedMessageStatuses: [WatchQueuedMessageStatus] = []
    ) -> WatchCompanionSnapshot {
        let phoneOnline = store.isVerificationMode ? true : store.isDeviceNetworkReachable
        // 1. Project Devices (`W02`)
        var concreteDevices: [WatchDeviceSnapshot] = []
        let localHosts = store.pairedLocalHosts
        let selectedScope = store.selectedHostScope

        // Include Cloud runtime entry only when Cloud projects/sessions exist or a real/verified Cloud Relay backend is configured
        let hasActiveRelayOrVerification = store.hasPairedBackend
            || store.isLiveBackendConnected
            || store.isCloudOnline
            || store.isVerificationMode
        let cloudRunning = store.runningCount(for: .antigravityCloud)
        let hasCloudContext = cloudRunning > 0
            || store.summaries.contains(where: \.isCloud)
            || store.projects.contains(where: { $0.runtime == .cloud })
            || (store.activeHost.channel == .cloudRelay && hasActiveRelayOrVerification)
        let concreteCount = localHosts.count + (hasCloudContext ? 1 : 0)
        let includeAllHostsRow = concreteCount >= 2

        for host in localHosts {
            let scope = AgentsHostFilterScope.localHost(id: host.instanceId, name: host.hostname)
            let online = store.isLocalHostOnline(instanceId: host.instanceId, hostname: host.hostname)
            let isSelected: Bool = {
                switch selectedScope {
                case .localHost(let id, let name):
                    return id == host.instanceId || name == host.hostname
                case .allHosts:
                    return includeAllHostsRow ? false : (host.instanceId == store.activeHost.instanceId)
                case .antigravityCloud:
                    return false
                }
            }()
            let kind: WatchDeviceKind = host.hostname.lowercased().contains("imac")
                || host.hostname.lowercased().contains("studio")
                || host.hostname.lowercased().contains("mini")
                || host.hostname.lowercased().contains("desktop")
                ? .desktop
                : .laptop
            concreteDevices.append(
                WatchDeviceSnapshot(
                    id: host.instanceId,
                    name: host.hostname,
                    kind: kind,
                    isOnline: online,
                    runningCount: online ? store.runningCount(for: scope) : 0,
                    isSelected: isSelected,
                    needsSignIn: !online && store.isSignInRefused(by: scope) ? true : nil
                )
            )
        }

        if hasCloudContext {
            let cloudOnline = store.isDeviceNetworkReachable && (
                store.isVerificationMode
                    || (store.activeHost.channel == .cloudRelay
                        ? (store.isCloudOnline && !store.isCloudReauthRequired)
                        : store.isLiveBackendConnected)
            )
            let cloudSelected: Bool = {
                if case .antigravityCloud = selectedScope { return true }
                return false
            }()
            concreteDevices.append(
                WatchDeviceSnapshot(
                    id: "cloud",
                    name: "Cloud",
                    kind: .cloud,
                    isOnline: cloudOnline,
                    runningCount: cloudOnline ? cloudRunning : 0,
                    isSelected: cloudSelected,
                    needsSignIn: !cloudOnline && store.isSignInRefused(by: .antigravityCloud) ? true : nil
                )
            )
        }

        if concreteDevices.isEmpty {
            if store.activeHost.instanceId != "unpaired" && hasActiveRelayOrVerification {
                let scope = AgentsHostFilterScope.localHost(id: store.activeHost.instanceId, name: store.activeHost.hostname)
                concreteDevices.append(
                    WatchDeviceSnapshot(
                        id: store.activeHost.instanceId,
                        name: store.activeHost.hostname,
                        kind: .laptop,
                        isOnline: store.activeHost.isOnline,
                        runningCount: store.runningCount,
                        isSelected: true,
                        needsSignIn: !store.activeHost.isOnline && store.isSignInRefused(by: scope) ? true : nil
                    )
                )
            } else {
                var unpaired = WatchCompanionSnapshot.unpairedOnPhone
                unpaired.phoneOnline = phoneOnline
                unpaired.queuedMessageStatuses = queuedMessageStatuses
                return unpaired
            }
        }

        var devices = concreteDevices
        if includeAllHostsRow {
            let anyOnline = concreteDevices.contains(where: \.isOnline)
            let allHostsDevice = WatchDeviceSnapshot(
                id: "all",
                name: "All hosts",
                kind: .allHosts,
                isOnline: anyOnline,
                runningCount: anyOnline ? store.runningCount(for: .allHosts) : 0,
                isSelected: selectedScope == .allHosts
            )
            devices.insert(allHostsDevice, at: 0)
        }

        let activeDevice = devices.first(where: \.isSelected) ?? devices[0]
        let isAllHostsView = (selectedScope == .allHosts && concreteDevices.count > 1)

        // 2. Project Sessions (`W01`, `W03`, `W04`, `W05`/`W06`, `W08`)
        // Include up to `maxSessions` (default `defaultMaxWireSessions`) visible sessions of the current
        // host choice, plus up to 4 lightweight sessions per other host so switching hosts on Watch
        // filters immediately without waiting on a round trip.
        var rankedVisible: [(summary: CascadeSummary, status: WatchSessionStatus, priority: Int)] = []
        rankedVisible.reserveCapacity(store.summaries.count)
        for summary in store.summaries where !summary.isArchived && !store.isUnsentLocalNewConversation(summary.cascadeId) {
            let status = watchStatus(of: summary)
            rankedVisible.append((summary, status, statusPriority(status)))
        }
        rankedVisible.sort { lhs, rhs in
            if lhs.priority != rhs.priority { return lhs.priority < rhs.priority }
            return lhs.summary.updatedAt > rhs.summary.updatedAt
        }

        func resolvedHostId(for summary: CascadeSummary) -> String {
            if summary.isCloud { return "cloud" }
            if let uuid = summary.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines), !uuid.isEmpty {
                return uuid
            }
            if let hostName = summary.originHostName?.trimmingCharacters(in: .whitespacesAndNewlines),
               let matched = concreteDevices.first(where: { $0.name.caseInsensitiveCompare(hostName) == .orderedSame }) {
                return matched.id
            }
            return activeDevice.kind == .allHosts ? (concreteDevices.first?.id ?? activeDevice.id) : activeDevice.id
        }

        let primaryCap = maxSessions.map { max(0, $0) }
        var selectedEntries: [(summary: CascadeSummary, status: WatchSessionStatus, isPrimary: Bool)] = []
        selectedEntries.reserveCapacity(min(rankedVisible.count, (primaryCap ?? rankedVisible.count) + concreteDevices.count * 4))
        var seenCascadeIds: Set<String> = []
        seenCascadeIds.reserveCapacity(selectedEntries.capacity)
        var primaryCount = 0
        for item in rankedVisible {
            if let primaryCap, primaryCount >= primaryCap { break }
            guard store.summaryMatchesHostScope(item.summary) else { continue }
            guard seenCascadeIds.insert(item.summary.cascadeId).inserted else { continue }
            selectedEntries.append((item.summary, item.status, true))
            primaryCount += 1
        }

        let perOtherHostLimit = 4
        if !isAllHostsView && maxSessions != 0 {
            let maxOtherHosts = max(0, concreteDevices.count - 1)
            if maxOtherHosts > 0 {
                var otherHostCounts: [String: Int] = [:]
                var saturatedHosts = 0
                for item in rankedVisible {
                    guard !seenCascadeIds.contains(item.summary.cascadeId) else { continue }
                    let hostKey = resolvedHostId(for: item.summary)
                    if hostKey == activeDevice.id {
                        continue
                    }
                    let count = otherHostCounts[hostKey, default: 0]
                    guard count < perOtherHostLimit else { continue }
                    let nextCount = count + 1
                    otherHostCounts[hostKey] = nextCount
                    if nextCount == perOtherHostLimit {
                        saturatedHosts += 1
                    }
                    seenCascadeIds.insert(item.summary.cascadeId)
                    selectedEntries.append((item.summary, item.status, false))
                    if saturatedHosts >= maxOtherHosts {
                        break
                    }
                }
            }
        }

        var firstPendingApproval: WatchPendingApproval?
        var projectedSessions: [WatchSessionSnapshot] = []
        projectedSessions.reserveCapacity(selectedEntries.count)
        let cloudDeviceOnline = concreteDevices.first(where: { $0.kind == .cloud })?.isOnline ?? false
        let queuedMessageCascadeIds: Set<String> = store.queuedMessages.isEmpty
            ? []
            : Set(store.queuedMessages.map(\.cascadeId))
        let queuedStatusCascadeIds: Set<String> = queuedMessageStatuses.isEmpty
            ? []
            : Set(queuedMessageStatuses.compactMap(\.cascadeId))

        for (index, entry) in selectedEntries.enumerated() {
            let summary = entry.summary
            let status = entry.status
            let isPrioritySession = preloadDetailCount > 0 && entry.isPrimary && (
                (index < preloadDetailCount)
                    || status == .waitingApproval
                    || status == .running
                    || summary.cascadeId == store.activeCascadeId
                    || store.lastFailedSendByCascadeId[summary.cascadeId] != nil
                    || store.retryingOutboxByCascadeId[summary.cascadeId] != nil
                    || queuedMessageCascadeIds.contains(summary.cascadeId)
                    || queuedStatusCascadeIds.contains(summary.cascadeId)
            )

            let session = makeSessionSnapshot(
                summary: summary,
                store: store,
                devices: concreteDevices,
                activeDevice: activeDevice,
                phoneOnline: phoneOnline,
                cloudDeviceOnline: cloudDeviceOnline,
                showHostPrefixInAllHosts: isAllHostsView,
                includeRichDetails: isPrioritySession
            )
            if firstPendingApproval == nil, let approval = session.pendingApproval {
                firstPendingApproval = approval
            }
            projectedSessions.append(session)
        }

        return WatchCompanionSnapshot(
            generatedAt: Date(),
            activeDeviceId: activeDevice.id,
            activeDeviceName: activeDevice.name,
            activeDeviceKind: activeDevice.kind,
            activeDeviceOnline: activeDevice.isOnline,
            showsAllHosts: isAllHostsView,
            phoneOnline: phoneOnline,
            devices: devices,
            sessions: projectedSessions,
            activeApproval: firstPendingApproval,
            preferredLanguageCode: store.appearancePreferences.language.rawValue,
            queuedMessageStatuses: queuedMessageStatuses
        )
    }

    /// Projects full on-demand details (`recentMessages`, `artifactSummary`, `changes`, `pendingApproval`)
    /// for a single session tapped on Apple Watch.
    public static func projectSessionDetail(
        cascadeId: String,
        from store: AntigravitySessionStore,
        maxBytes: Int = WatchConnectivityCodec.maxWirePayloadBytes - 2048
    ) -> WatchSessionSnapshot? {
        guard let summary = store.summaries.first(where: { $0.cascadeId == cascadeId }) else {
            return nil
        }
        let phoneOnline = store.isVerificationMode ? true : store.isDeviceNetworkReachable
        let baseSnapshot = project(from: store, maxSessions: 0)
        let concreteDevices = baseSnapshot.devices.filter { $0.kind != .allHosts }
        let activeDevice = baseSnapshot.devices.first(where: \.isSelected)
            ?? baseSnapshot.devices.first
            ?? WatchDeviceSnapshot(
                id: store.activeHost.instanceId,
                name: store.activeHost.hostname,
                kind: .laptop,
                isOnline: store.activeHost.isOnline
            )
        let cloudDeviceOnline = concreteDevices.first(where: { $0.kind == .cloud })?.isOnline ?? false
        let isAllHostsView = (store.selectedHostScope == .allHosts && concreteDevices.count > 1)
        var detail = makeSessionSnapshot(
            summary: summary,
            store: store,
            devices: concreteDevices,
            activeDevice: activeDevice,
            phoneOnline: phoneOnline,
            cloudDeviceOnline: cloudDeviceOnline,
            showHostPrefixInAllHosts: isAllHostsView,
            includeRichDetails: true
        )
        let projector = store.watchTranscriptProjector(for: summary, phoneOnline: phoneOnline, hostName: detail.hostName)
        if let page = projector.page(in: store.stepsByCascadeId[summary.cascadeId] ?? [], before: nil) {
            detail.recentMessages = page.messages
            detail.historyWindow = page.window
            detail.trailingWork = page.trailingWork
            detail.liveStep = page.liveStep
        }
        detail.files = store.watchFiles(for: summary)
        return WatchConnectivityCodec.compactSessionDetailForWire(detail, maxBytes: maxBytes)
    }

    private static func makeSessionSnapshot(
        summary: CascadeSummary,
        store: AntigravitySessionStore,
        devices: [WatchDeviceSnapshot],
        activeDevice: WatchDeviceSnapshot,
        phoneOnline: Bool,
        cloudDeviceOnline: Bool,
        showHostPrefixInAllHosts: Bool,
        includeRichDetails: Bool
    ) -> WatchSessionSnapshot {
        let steps = store.stepsByCascadeId[summary.cascadeId] ?? []
        let extraWaitingSteps = store.pendingSubagentWaitingSteps(for: summary.cascadeId)
        let phase = AntigravityActivityAttributes.Phase(of: summary)
        let status = watchStatus(of: summary)

        let fallbackLocalHost = devices.first(where: { $0.kind != .cloud && $0.kind != .allHosts })
        let fallbackHostName = activeDevice.kind == .allHosts
            ? (fallbackLocalHost?.name ?? store.activeHost.hostname)
            : activeDevice.name
        let sessionHostName = summary.isCloud ? "Cloud" : (summary.originHostName ?? fallbackHostName)
        let waitingStep = waitingStep(of: summary, steps: steps, extraWaitingSteps: extraWaitingSteps)
        let approval = extractPendingApproval(
            summary: summary, waitingStep: waitingStep, hostName: sessionHostName, store.appearancePreferences.language
        )
        let waiting = isWaiting(summary, on: waitingStep)
            ? WatchNeedProjector.waiting(on: waitingStep, summary: summary, subagentSteps: extraWaitingSteps)
            : nil
        let sessionHostOnline: Bool = {
            guard phoneOnline else { return false }
            if summary.isCloud {
                return cloudDeviceOnline
            }
            if let matched = devices.first(where: {
                ($0.id == summary.originInstanceUuid) || ($0.name.caseInsensitiveCompare(sessionHostName) == .orderedSame)
            }) {
                return matched.isOnline
            }
            if activeDevice.kind == .allHosts {
                return fallbackLocalHost?.isOnline ?? store.activeHost.isOnline
            }
            return activeDevice.isOnline
        }()

        let recentMessages: [WatchChatBubbleItem]
        let artifactSummary: WatchArtifactSummarySnapshot?
        let changes: WatchChangesSnapshot?
        let hasHydratedDetails: Bool

        if includeRichDetails {
            recentMessages = previewMessages(
                from: steps,
                fallbackPreview: summary.lastMessagePreview,
                projector: store.watchTranscriptProjector(for: summary, phoneOnline: phoneOnline, hostName: sessionHostName)
            )
            artifactSummary = {
                if summary.cascadeId == store.activeCascadeId,
                   let artifact = store.activeArtifacts.first(where: { $0.kind == .implementationPlan && $0.requestFeedback })
                    ?? store.activeArtifacts.first(where: { $0.kind == .walkthrough })
                    ?? store.activeArtifacts.first {
                    return WatchArtifactSummarizer.buildSummary(from: artifact)
                }
                return nil
            }()
            changes = {
                if summary.cascadeId == store.activeCascadeId, !store.activeTurnDiffs.isEmpty {
                    return WatchDiffTriageEngine.buildChangesSnapshot(from: store.activeTurnDiffs)
                }
                if summary.totalAdditions > 0 || summary.totalDeletions > 0 {
                    // Without full per-file risk triage, route to grouped/iPhone review rather than blind Accept all.
                    return WatchChangesSnapshot(
                        totalFiles: max(1, steps.filter { $0.type == .codeAction }.count),
                        totalAdditions: summary.totalAdditions,
                        totalDeletions: summary.totalDeletions,
                        compactFiles: [],
                        worthALookFiles: [],
                        intentGroups: [],
                        isGroupedMode: true
                    )
                }
                return nil
            }()
            // If iPhone hasn't loaded steps into memory yet for a non-empty conversation,
            // leave `hasHydratedDetails = false` so tapping it on Watch triggers on-demand hydration.
            // A preview line alone does not count as loaded.
            hasHydratedDetails = !steps.isEmpty || summary.stepCount == 0
        } else {
            recentMessages = []
            artifactSummary = nil
            changes = nil
            hasHydratedDetails = false
        }

        let rawOriginId = summary.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines)
        let sessionHostId: String? = summary.isCloud
            ? "cloud"
            : ((rawOriginId?.isEmpty == false) ? rawOriginId : nil)

        let subtitle: String = {
            switch status {
            case .waitingApproval:
                return summary.pendingInteractionTitle ?? "Approve command"
            case .running:
                let prefix = showHostPrefixInAllHosts ? "\(sessionHostName) · " : ""
                return "\(prefix)\(max(1, summary.currentStepIndex)) of \(max(summary.currentStepIndex, summary.totalSteps))"
            case .done:
                return "Done"
            case .error:
                return "Failed"
            case .idle:
                return summary.statusSubtitle.isEmpty ? "Ready" : summary.statusSubtitle
            }
        }()

        return WatchSessionSnapshot(
            cascadeId: summary.cascadeId,
            title: summary.title,
            status: status,
            isCloud: summary.isCloud,
            currentStepIndex: summary.currentStepIndex,
            totalSteps: summary.totalSteps,
            statusSubtitle: subtitle,
            additions: summary.totalAdditions,
            deletions: summary.totalDeletions,
            hasUnread: phase == .unread || phase == .failed,
            hostId: sessionHostId,
            hostName: sessionHostName,
            hostOnline: sessionHostOnline,
            recentMessages: recentMessages,
            artifactSummary: artifactSummary,
            changes: changes,
            pendingApproval: approval,
            hasHydratedDetails: hasHydratedDetails,
            updatedAt: PocketIonTime.isKnown(summary.updatedAt) ? summary.updatedAt : nil,
            need: waiting?.need,
            question: waiting?.question,
            plan: status == .running ? WatchPlanProgress.ofLastTurn(in: steps) : nil
        )
    }

    private static func statusPriority(_ status: WatchSessionStatus) -> Int {
        switch status {
        case .waitingApproval: return 0
        case .running: return 1
        case .done: return 2
        case .error: return 3
        case .idle: return 4
        }
    }

    /// The same as in the lists on iPhone. Once it is read, how it ended.
    private static func watchStatus(of summary: CascadeSummary) -> WatchSessionStatus {
        switch AntigravityActivityAttributes.Phase(of: summary) {
        case .waitingApproval: return .waitingApproval
        case .running: return .running
        case .failed: return .error
        case .unread: return .done
        case .completed:
            switch summary.status {
            case .done: return .done
            case .error: return .error
            case .waiting, .blocked, .inProgress, .pending, .cancelled, .unspecified: return .idle
            }
        }
    }

    private static func isWaiting(_ summary: CascadeSummary, on step: CascadeStep?) -> Bool {
        step != nil || AntigravityActivityAttributes.Phase(of: summary) == .waitingApproval
    }

    private static func waitingStep(
        of summary: CascadeSummary,
        steps: [CascadeStep],
        extraWaitingSteps: [CascadeStep]
    ) -> CascadeStep? {
        steps.last(where: \.isWaitingForUser)
            ?? extraWaitingSteps.last(where: \.isWaitingForUser)
            ?? summary.pendingWaitingSteps.last(where: \.isWaitingForUser)
            ?? summary.pendingWaitingSteps.last
    }

    private static func extractPendingApproval(
        summary: CascadeSummary,
        waitingStep: CascadeStep?,
        hostName: String? = nil,
        _ language: AppLanguage
    ) -> WatchPendingApproval? {
        // A question is answered with words. Shown as an approval it would offer an Allow that answers nothing.
        guard isWaiting(summary, on: waitingStep), !WatchNeedProjector.isQuestion(waitingStep) else { return nil }
        let req = waitingStep?.effectiveRequestedInteraction
        let ask = WatchAskProjector.ask(in: waitingStep, language)
        let wholeCommand = WatchAskProjector.command(in: waitingStep)
        // The summary's title can describe another request, such as a subagent's.
        let summaryTitle = waitingStep == nil ? summary.pendingInteractionTitle : nil

        let isWholeCommand: Bool
        let command: String
        if let wholeCommand {
            isWholeCommand = true
            command = wholeCommand
        } else {
            isWholeCommand = false
            let fallbackCandidates: [String?] = [
                ask?.text,
                req?.rawSummary,
                waitingStep.flatMap { WaitingInteractionPreviewFormatter.formatPreview(step: $0) },
                summaryTitle
            ]
            command = fallbackCandidates
                .compactMap { $0 }
                .first(where: { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty })
                ?? "Approve pending action"
        }

        let promptTitle: String = {
            if isWholeCommand {
                return "Run this command?"
            }
            return ask?.question ?? "Approval required"
        }()

        let cwd = waitingStep?.runCommand?.cwd.trimmingCharacters(in: .whitespacesAndNewlines)
        let detail = req?.rawSummary?.trimmingCharacters(in: .whitespacesAndNewlines)
            ?? summaryTitle?.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedHost = hostName?.trimmingCharacters(in: .whitespacesAndNewlines)
        let resolvedStepIndex = waitingStep?.stepIndex ?? max(1, summary.currentStepIndex)
        return WatchPendingApproval(
            cascadeId: summary.cascadeId,
            cascadeTitle: summary.title,
            stepIndex: resolvedStepIndex,
            totalSteps: max(summary.totalSteps, resolvedStepIndex),
            promptTitle: promptTitle,
            commandLine: command,
            relativeTimeLabel: PocketIonTime.agoOrNil(summary.updatedAt, style: .line, .english) ?? "",
            workingDirectory: (cwd?.isEmpty == false ? cwd : nil),
            detailSummary: (detail?.isEmpty == false ? detail : nil),
            isWholeCommand: isWholeCommand,
            hostName: (trimmedHost?.isEmpty == false ? trimmedHost : nil),
            requestId: waitingStep.map { ApprovalRequestReference(step: $0).encoded },
            askedAt: waitingStep.flatMap { PocketIonTime.isKnown($0.createdAt) ? $0.createdAt : nil },
            subject: isWholeCommand ? nil : ask?.subject
        )
    }

    /// Short last messages for a list row, shown until the open chat has its own page.
    private static func previewMessages(
        from steps: [CascadeStep],
        fallbackPreview: String?,
        projector: WatchTranscriptProjector
    ) -> [WatchChatBubbleItem] {
        let bubbles = projector.preview(of: steps, count: previewMessageCount)
        if bubbles.isEmpty, let preview = fallbackPreview?.trimmingCharacters(in: .whitespacesAndNewlines), !preview.isEmpty {
            return [WatchChatBubbleItem(id: "preview", isUser: false, text: String(preview.prefix(160)))]
        }
        return bubbles
    }

    private static let previewMessageCount = 8
}
