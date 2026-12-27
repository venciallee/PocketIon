import Foundation

/// The iPhone's side of a recording: it writes the words down and does what they are for, once per command, however often
/// the sound arrives. How it hears and what it does come from outside, so that this can be tested.
public actor WatchVoiceInbox {
    public typealias Hear = @Sendable (WatchVoiceAudioRequest) async -> WatchVoiceTranscriptResponse
    public typealias Act = @Sendable (WatchRemoteCommand) async -> WatchCommandAck

    /// Longer than the Watch goes on trying with the same id.
    private static let memory: TimeInterval = 2 * WatchRemoteCommand.messageQueueMaxAgeSeconds

    private var running: [String: Task<WatchVoiceTranscriptResponse, Never>] = [:]
    private var done: [String: (response: WatchVoiceTranscriptResponse, at: Date)] = [:]

    public init() {}

    public func receive(
        _ request: WatchVoiceAudioRequest,
        now: Date = Date(),
        hear: @escaping Hear,
        act: @escaping Act
    ) async -> WatchVoiceTranscriptResponse {
        // An older Watch, or one that only wants the words.
        guard let command = request.command else { return await hear(request) }
        done = done.filter { now.timeIntervalSince($0.value.at) < Self.memory }
        if let earlier = done[command.id] { return earlier.response.answering(request) }
        if let task = running[command.id] { return await task.value.answering(request) }

        let task = Task { await Self.answer(request, command: command, now: now, hear: hear, act: act) }
        running[command.id] = task
        let response = await task.value
        running[command.id] = nil
        // What failed before it was sent may be tried again with the same id.
        if response.commandAck?.accepted == true { done[command.id] = (response, now) }
        return response
    }

    private static func answer(
        _ request: WatchVoiceAudioRequest,
        command: WatchRemoteCommand,
        now: Date,
        hear: Hear,
        act: Act
    ) async -> WatchVoiceTranscriptResponse {
        guard now.timeIntervalSince(command.createdAt) < WatchRemoteCommand.messageQueueMaxAgeSeconds else {
            return .refused(request, .other)
        }
        var response = await hear(request)
        let words = response.committedText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !words.isEmpty else {
            return .refused(request, response.failure ?? .notUnderstood, message: response.errorMessage)
        }
        var said = command
        said.text = words
        let ack = await act(said)
        response.committedText = words
        response.commandAck = ack
        return response
    }
}

private extension WatchVoiceTranscriptResponse {
    func answering(_ request: WatchVoiceAudioRequest) -> WatchVoiceTranscriptResponse {
        var copy = self
        copy.sessionId = request.sessionId
        return copy
    }

    static func refused(
        _ request: WatchVoiceAudioRequest,
        _ failure: WatchVoiceFailure,
        message: String? = nil
    ) -> WatchVoiceTranscriptResponse {
        WatchVoiceTranscriptResponse(
            sessionId: request.sessionId,
            committedText: "",
            errorMessage: message ?? failure.words(.english),
            commandAck: WatchCommandAck(accepted: false, reason: message),
            failure: failure
        )
    }
}
