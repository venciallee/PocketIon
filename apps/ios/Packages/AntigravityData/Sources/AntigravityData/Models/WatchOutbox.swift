import Foundation

/// How far a message from the Watch has come.
public enum WatchOutgoingStage: String, ResilientStringEnum, CaseIterable {
    /// The iPhone has the sound, not yet the words.
    case transcribing
    /// The iPhone has taken a new task. Its row isn't here yet.
    case starting
    case queued
    /// The iPhone heard no words. Shown for a moment, then gone.
    case notUnderstood
    case notSent

    public static var unknownFallback: WatchOutgoingStage { .queued }
}

/// A message from the Watch until the conversation shows it: spoken, waiting, or not sent.
public struct WatchLocalQueuedMessage: Codable, Sendable, Equatable, Identifiable, Hashable {
    public var id: String { commandId }
    public var commandId: String
    /// For a new task a stand-in, until the real conversation is here.
    public var cascadeId: String
    public var deviceId: String?
    public var isNewTask: Bool
    /// Empty until the words of a new task are known.
    public var title: String
    /// Empty while it is only sound.
    public var text: String
    public var createdAt: Date
    public var stage: WatchOutgoingStage
    public var rowReason: String
    public var bubbleReason: String
    /// The recording, kept as long as it may have to be sent again.
    public var soundName: String?
    /// The question this answers.
    public var questionId: String?
    /// The last step the Watch knew when this was said. The same words before it are an older message.
    public var lastStepIndex: Int?

    public init(
        commandId: String,
        cascadeId: String,
        deviceId: String? = nil,
        isNewTask: Bool,
        title: String,
        text: String,
        createdAt: Date = Date(),
        stage: WatchOutgoingStage = .queued,
        rowReason: String = "",
        bubbleReason: String = "",
        soundName: String? = nil,
        questionId: String? = nil,
        lastStepIndex: Int? = nil
    ) {
        self.commandId = commandId
        self.cascadeId = cascadeId
        self.deviceId = deviceId
        self.isNewTask = isNewTask
        self.title = title
        self.text = text
        self.createdAt = createdAt
        self.stage = stage
        self.rowReason = rowReason
        self.bubbleReason = bubbleReason
        self.soundName = soundName
        self.questionId = questionId
        self.lastStepIndex = lastStepIndex
    }

    public var state: WatchQueuedDeliveryState { stage == .notSent ? .failed : .queued }

    public var target: WatchVoiceTarget {
        if isNewTask { return .newTask(deviceId: deviceId) }
        return questionId.map { .answer(cascadeId: cascadeId, requestId: $0) } ?? .reply(cascadeId: cascadeId)
    }

    public static func standInId(for commandId: String) -> String {
        "cas-watch-\(commandId.prefix(6).lowercased())"
    }

    private enum CodingKeys: String, CodingKey {
        case commandId, cascadeId, deviceId, isNewTask, title, text, createdAt, state, stage, rowReason, bubbleReason
        case soundName, questionId, lastStepIndex
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        // Kept by an older version of the app, which knew only queued and failed.
        let state = try container.decodeIfPresent(WatchQueuedDeliveryState.self, forKey: .state) ?? .queued
        self.init(
            commandId: try container.decode(String.self, forKey: .commandId),
            cascadeId: try container.decode(String.self, forKey: .cascadeId),
            deviceId: try container.decodeIfPresent(String.self, forKey: .deviceId),
            isNewTask: try container.decode(Bool.self, forKey: .isNewTask),
            title: try container.decode(String.self, forKey: .title),
            text: try container.decode(String.self, forKey: .text),
            createdAt: try container.decode(Date.self, forKey: .createdAt),
            stage: try container.decodeIfPresent(WatchOutgoingStage.self, forKey: .stage)
                ?? (state == .failed ? .notSent : .queued),
            rowReason: try container.decodeIfPresent(String.self, forKey: .rowReason) ?? "",
            bubbleReason: try container.decodeIfPresent(String.self, forKey: .bubbleReason) ?? "",
            soundName: try container.decodeIfPresent(String.self, forKey: .soundName),
            questionId: try container.decodeIfPresent(String.self, forKey: .questionId),
            lastStepIndex: try container.decodeIfPresent(Int.self, forKey: .lastStepIndex)
        )
    }

    public func encode(to encoder: Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(commandId, forKey: .commandId)
        try container.encode(cascadeId, forKey: .cascadeId)
        try container.encodeIfPresent(deviceId, forKey: .deviceId)
        try container.encode(isNewTask, forKey: .isNewTask)
        try container.encode(title, forKey: .title)
        try container.encode(text, forKey: .text)
        try container.encode(createdAt, forKey: .createdAt)
        try container.encode(state, forKey: .state)
        try container.encode(stage, forKey: .stage)
        try container.encode(rowReason, forKey: .rowReason)
        try container.encode(bubbleReason, forKey: .bubbleReason)
        try container.encodeIfPresent(soundName, forKey: .soundName)
        try container.encodeIfPresent(questionId, forKey: .questionId)
        try container.encodeIfPresent(lastStepIndex, forKey: .lastStepIndex)
    }

    /// The words are known now.
    public func saying(_ text: String, stage: WatchOutgoingStage) -> WatchLocalQueuedMessage {
        var copy = self
        copy.text = text
        if isNewTask { copy.title = WatchRemoteCommand.derivedTaskTitle(from: text) }
        copy.stage = stage
        return copy
    }

    public func moved(to stage: WatchOutgoingStage, waitingFor reason: String? = nil) -> WatchLocalQueuedMessage {
        var copy = self
        copy.stage = stage
        if let reason {
            copy.rowReason = reason
            copy.bubbleReason = reason
        }
        return copy
    }

    /// The same message once more. A new id, because the iPhone sends each id only once.
    public func again(at now: Date = Date(), commandId: String = UUID().uuidString) -> WatchLocalQueuedMessage {
        var copy = self
        copy.commandId = commandId
        copy.createdAt = now
        copy.stage = soundName == nil ? .queued : .transcribing
        return copy
    }
}

public extension [WatchLocalQueuedMessage] {
    /// Without an answer for this long, the sound is lost.
    static var longestTranscription: TimeInterval { 120 }
    /// The iPhone has taken the task. When its row still isn't here, the list says nothing about it anymore.
    static var longestStart: TimeInterval { 60 }

    /// Worth keeping when the app ends. "Didn't catch that" is only said for a moment.
    var worthKeeping: [WatchLocalQueuedMessage] { filter { $0.stage != .notUnderstood } }

    func replacing(_ message: WatchLocalQueuedMessage) -> [WatchLocalQueuedMessage] {
        contains { $0.id == message.id } ? map { $0.id == message.id ? message : $0 } : self + [message]
    }

    func removing(_ commandId: String) -> [WatchLocalQueuedMessage] {
        filter { $0.commandId != commandId }
    }

    /// What is older than 15 minutes isn't delivered late: it turns into Not sent. `expired` has to be called back.
    func expiring(at now: Date) -> (messages: [WatchLocalQueuedMessage], expired: [String]) {
        var expired: [String] = []
        let messages = compactMap { message -> WatchLocalQueuedMessage? in
            guard let end = message.endsAt, end <= now else { return message }
            if message.stage == .starting { return nil }
            expired.append(message.commandId)
            return message.moved(to: .notSent)
        }
        return (messages, expired)
    }

    /// When the next one runs out.
    var nextEnd: Date? { compactMap(\.endsAt).min() }

    /// Takes out what the iPhone has delivered, and says what the rest waits for.
    func settled(with snapshot: WatchCompanionSnapshot, _ language: AppLanguage) -> [WatchLocalQueuedMessage] {
        let reports = Dictionary(snapshot.queuedMessageStatuses.map { ($0.commandId, $0) }, uniquingKeysWith: { _, last in last })
        return compactMap { $0.settled(with: snapshot, report: reports[$0.commandId], language) }
    }
}

private extension WatchLocalQueuedMessage {
    var endsAt: Date? {
        switch stage {
        case .queued: return createdAt.addingTimeInterval(WatchRemoteCommand.messageQueueMaxAgeSeconds)
        case .transcribing: return createdAt.addingTimeInterval([Self].longestTranscription)
        case .starting: return createdAt.addingTimeInterval([Self].longestStart)
        case .notUnderstood, .notSent: return nil
        }
    }

    var said: String { text.trimmingCharacters(in: .whitespacesAndNewlines) }

    /// A new task has become a conversation. One that was there before, and has the same words, is another one.
    func isThere(in snapshot: WatchCompanionSnapshot) -> Bool {
        !said.isEmpty && snapshot.sessions.contains { session in
            guard session.updatedAt.map({ $0 >= createdAt.addingTimeInterval(-Self.clockTolerance) }) ?? true else { return false }
            return session.title.caseInsensitiveCompare(title) == .orderedSame || session.shows(said, as: nil)
        }
    }

    /// The clocks of the Watch and of a computer may differ.
    static var clockTolerance: TimeInterval { 60 }

    func settled(
        with snapshot: WatchCompanionSnapshot,
        report: WatchQueuedMessageStatus?,
        _ language: AppLanguage
    ) -> WatchLocalQueuedMessage? {
        if let report {
            switch report.state {
            // The conversation may need a moment longer than the answer.
            case .delivered:
                if isNewTask { return isThere(in: snapshot) ? nil : moved(to: .starting) }
                // A reply still waiting on its transcript has no words yet. If the live snapshot
                // races ahead of the transcript response, keep it until the response lands or the
                // snapshot already displays the confirmed user message.
                if stage == .transcribing, said.isEmpty {
                    let alreadyVisible = snapshot.sessions.first(where: { $0.cascadeId == cascadeId })?
                        .showsAnyUserMessage(after: lastStepIndex) ?? false
                    return alreadyVisible ? nil : self
                }
                return nil
            case .failed: return moved(to: .notSent)
            case .queued:
                let link = WatchLinkState.resolve(
                    isPhoneReachable: true, phoneOnline: snapshot.phoneOnline, hostOnline: false,
                    hostName: snapshot.activeDeviceName, needsSignIn: snapshot.needsSignIn
                )
                return moved(to: .queued, waitingFor: link.queuedReason(language))
            }
        }
        guard !said.isEmpty else { return self }
        if isNewTask { return isThere(in: snapshot) ? nil : self }
        guard let session = snapshot.sessions.first(where: { $0.cascadeId == cascadeId }) else { return self }
        if session.shows(said, as: nil, after: lastStepIndex) { return nil }
        return session.shows(said, as: .failed) ? moved(to: .notSent) : self
    }
}

private extension WatchSessionSnapshot {
    func shows(_ said: String, as state: WatchQueuedDeliveryState?, after lastStepIndex: Int? = nil) -> Bool {
        recentMessages.contains { message in
            guard message.isUser, message.deliveryState == state else { return false }
            if let lastStepIndex, let stepIndex = message.stepIndex, stepIndex <= lastStepIndex { return false }
            return message.text.trimmingCharacters(in: .whitespacesAndNewlines) == said
        }
    }

    func showsAnyUserMessage(after lastStepIndex: Int?) -> Bool {
        recentMessages.contains { message in
            guard message.isUser, message.deliveryState == nil else { return false }
            if let lastStepIndex, let stepIndex = message.stepIndex {
                return stepIndex > lastStepIndex
            }
            return lastStepIndex == nil
        }
    }
}
