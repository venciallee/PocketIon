import Foundation

/// Where spoken words go.
public enum WatchVoiceTarget: Codable, Equatable, Hashable, Sendable {
    /// `nil` when no computer is known: then the iPhone picks its own.
    case newTask(deviceId: String?)
    case reply(cascadeId: String)
    case answer(cascadeId: String, requestId: String)

    public var cascadeId: String? {
        switch self {
        case .newTask: return nil
        case .reply(let cascadeId), .answer(let cascadeId, _): return cascadeId
        }
    }

    public var isNewTask: Bool {
        if case .newTask = self { return true }
        return false
    }

    /// An answer is for a question that waits now, so it never waits itself.
    public var mayWait: Bool {
        if case .answer = self { return false }
        return true
    }

    /// `text` stays empty when the iPhone writes the words down.
    public func command(
        id: String = UUID().uuidString,
        text: String? = nil,
        createdAt: Date = Date()
    ) -> WatchRemoteCommand {
        switch self {
        case .newTask(let deviceId):
            return WatchRemoteCommand(id: id, kind: .createVoiceTask, deviceId: deviceId, text: text, createdAt: createdAt)
        case .reply(let cascadeId):
            return WatchRemoteCommand(id: id, kind: .sendVoiceReply, cascadeId: cascadeId, text: text, createdAt: createdAt)
        case .answer(let cascadeId, let requestId):
            return WatchRemoteCommand(
                id: id, kind: .answerQuestion, cascadeId: cascadeId, approvalRequestId: requestId, text: text,
                createdAt: createdAt
            )
        }
    }
}

/// Why nothing came of a recording. The Watch has its own words for each.
public enum WatchVoiceFailure: String, ResilientStringEnum, CaseIterable {
    /// The iPhone heard no words.
    case notUnderstood
    /// The iPhone may not use speech recognition, or was never asked.
    case speechOff
    /// It can't write this language down without a network. The Watch keeps the sound.
    case noNetwork
    /// No sign-in, or it ran out.
    case signIn
    case other

    public static var unknownFallback: WatchVoiceFailure { .other }

    /// What Apple's speech recognition means with its errors, which have no names.
    public init(speechErrorDomain domain: String, code: Int) {
        switch (domain, code) {
        // No speech in it.
        case ("kAFAssistantErrorDomain", 1110), ("kAFAssistantErrorDomain", 203): self = .notUnderstood
        // Not allowed, or dictation is turned off in the settings.
        case ("kAFAssistantErrorDomain", 1700), ("kLSRErrorDomain", 201): self = .speechOff
        case (NSURLErrorDomain, _): self = .noNetwork
        default: self = .other
        }
    }

    public func words(_ language: AppLanguage) -> String {
        switch self {
        case .notUnderstood: return PocketIonWords.didntCatchThat(language)
        case .speechOff: return PocketIonWords.speechOffOnIPhone(language)
        case .noNetwork: return PocketIonWords.iPhoneNoNetwork(language)
        case .signIn: return PocketIonWords.signInOnIPhone(language)
        case .other: return PocketIonWords.notSent(language)
        }
    }
}

/// How a recording gets to the iPhone.
public enum WatchVoiceDelivery: Equatable, Sendable {
    /// Answered at once, but only small and only while the iPhone is in reach.
    case message
    /// Any size, and it waits for the iPhone.
    case file

    /// A message may have 65,536 bytes. The sound grows by a third on the way, and the command goes along.
    public static let largestMessage = 45_000

    public static func pick(byteCount: Int, isReachable: Bool) -> WatchVoiceDelivery {
        isReachable && byteCount <= largestMessage ? .message : .file
    }
}

/// What goes along with a recording that is sent as a file. An older iPhone reads the first four.
public struct WatchVoiceFileNote: Equatable, Sendable {
    private static let sessionKey = "sessionId"
    private static let purposeKey = "purpose"
    private static let localeKey = "localeHint"

    public var sessionId: String
    public var localeHint: String?
    public var purpose: WatchVoiceCapturePurpose
    /// `nil` when the Watch only wants the words back.
    public var command: WatchRemoteCommand?

    public init(
        sessionId: String,
        localeHint: String? = nil,
        purpose: WatchVoiceCapturePurpose = .dictatePrompt,
        command: WatchRemoteCommand? = nil
    ) {
        self.sessionId = sessionId
        self.localeHint = localeHint
        self.purpose = purpose
        self.command = command
    }

    public var metadata: [String: Any] {
        var metadata: [String: Any] = [
            WatchConnectivityCodec.voiceAudioFileKindKey: true,
            Self.sessionKey: sessionId,
            Self.purposeKey: purpose.rawValue,
        ]
        metadata[Self.localeKey] = localeHint
        metadata[WatchConnectivityCodec.commandKey] = command.flatMap(WatchConnectivityCodec.encodeCommand)
        return metadata
    }

    /// `nil` when the file is something else.
    public init?(metadata: [String: Any]) {
        guard metadata[WatchConnectivityCodec.voiceAudioFileKindKey] as? Bool == true else { return nil }
        self.init(
            sessionId: metadata[Self.sessionKey] as? String ?? UUID().uuidString,
            localeHint: metadata[Self.localeKey] as? String,
            purpose: (metadata[Self.purposeKey] as? String).flatMap(WatchVoiceCapturePurpose.init) ?? .dictatePrompt,
            command: WatchConnectivityCodec.decodeCommandPayload(metadata)
        )
    }
}
