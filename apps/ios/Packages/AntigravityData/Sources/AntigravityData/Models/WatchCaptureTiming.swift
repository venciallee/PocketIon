import Foundation

/// Tells when a voice recording should end by itself. Time spent muted does not count.
public struct WatchCaptureTiming: Equatable, Sendable {
    private var startedAt: TimeInterval
    private var lastSpeechAt: TimeInterval
    private var pausedAt: TimeInterval?
    private var hasSpeech = false

    public init(startedAt: TimeInterval) {
        self.startedAt = startedAt
        self.lastSpeechAt = startedAt
    }

    public var isPaused: Bool { pausedAt != nil }

    public mutating func pause(at time: TimeInterval) {
        guard pausedAt == nil else { return }
        pausedAt = time
    }

    public mutating func resume(at time: TimeInterval) {
        guard let pausedAt else { return }
        let pause = max(0, time - pausedAt)
        startedAt += pause
        lastSpeechAt += pause
        self.pausedAt = nil
    }

    public mutating func heardSpeech(at time: TimeInterval) {
        hasSpeech = true
        lastSpeechAt = time
    }

    public func shouldFinish(at time: TimeInterval, maxSilence: TimeInterval, maxDuration: TimeInterval) -> Bool {
        guard !isPaused else { return false }
        return (hasSpeech && time - lastSpeechAt >= maxSilence) || time - startedAt >= maxDuration
    }
}
