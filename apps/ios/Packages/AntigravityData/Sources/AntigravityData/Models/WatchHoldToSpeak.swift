import Foundation

/// What a finger on the Watch's pill does to a recording. Only the rules: it records nothing and draws nothing, and the
/// time comes from outside, so that every way through it can be tested.
public struct WatchHoldToSpeak: Equatable, Sendable {
    public enum Phase: String, Equatable, Sendable {
        case idle
        /// The finger is on the pill. Letting go sends.
        case holding
        /// The finger slid off. Letting go throws it away.
        case offPill
        /// No finger. It goes on until the next tap.
        case handsFree

        public var isSpeaking: Bool { self != .idle }
    }

    public enum Effect: Equatable, Sendable {
        case startRecording
        /// The microphone stops, what was said is kept.
        case stopRecording
        case send
        case throwAway
        case startHaptic
        case stopHaptic
        case clickHaptic
    }

    /// Let go sooner than this, it was a tap.
    public static let tapDuration: TimeInterval = 0.3
    /// Let go sooner than this, there is nothing to send.
    public static let shortestMessage: TimeInterval = 0.5
    public static let longestMessage: TimeInterval = 30
    /// How far off the pill the finger arms the cancel, and how near it takes that back. Two numbers, so that a finger on
    /// the line between them doesn't click all the time.
    public static let armDistance: Double = 16
    public static let disarmDistance: Double = 8

    public private(set) var phase: Phase = .idle
    /// False after 30 s, a call or a wrist that went down. What was said until then is kept.
    public private(set) var isRecording = false
    private var startedAt: Date?
    /// The finger that started it is gone, and the next one hasn't landed.
    private var fingerIsDown = false

    public init() {}

    public mutating func fingerLanded(at now: Date) -> [Effect] {
        guard !fingerIsDown else { return [] }
        fingerIsDown = true
        guard phase == .idle else { return [] }
        return start(.holding, at: now)
    }

    /// `distance` is how far outside the pill the finger is, 0 on it.
    public mutating func fingerMoved(distanceOffPill distance: Double) -> [Effect] {
        switch phase {
        case .holding where distance >= Self.armDistance:
            phase = .offPill
            return [.clickHaptic]
        case .offPill where distance <= Self.disarmDistance:
            phase = .holding
            return [.clickHaptic]
        default:
            return []
        }
    }

    public mutating func fingerLifted(distanceOffPill distance: Double = 0, at now: Date) -> [Effect] {
        guard fingerIsDown else { return [] }
        fingerIsDown = false
        switch phase {
        case .idle:
            return []
        case .offPill:
            return stop(.throwAway)
        case .holding:
            let held = startedAt.map { now.timeIntervalSince($0) } ?? 0
            if held < Self.tapDuration {
                phase = .handsFree
                return []
            }
            return held < Self.shortestMessage ? stop(.throwAway) : stop(.send)
        case .handsFree:
            return distance < Self.armDistance ? stop(.send) : []
        }
    }

    /// A tap without a finger on the pill: VoiceOver, Double Tap, the complication, the Action button.
    public mutating func activated(at now: Date) -> [Effect] {
        switch phase {
        case .idle: return start(.handsFree, at: now)
        case .handsFree: return stop(.send)
        case .holding, .offPill: return []
        }
    }

    public mutating func cancelled() -> [Effect] {
        guard phase.isSpeaking else { return [] }
        return stop(.throwAway)
    }

    /// 30 s are full. The finger still decides.
    public mutating func reachedLimit() -> [Effect] {
        guard phase.isSpeaking, isRecording else { return [] }
        isRecording = false
        return [.stopRecording, .stopHaptic]
    }

    /// A call came in or the wrist went down. Never sends and never goes on recording by itself.
    public mutating func interrupted() -> [Effect] {
        guard phase.isSpeaking else { return [] }
        phase = .handsFree
        fingerIsDown = false
        guard isRecording else { return [] }
        isRecording = false
        return [.stopRecording]
    }

    /// The microphone didn't start: not allowed, or taken by something else.
    public mutating func couldNotRecord() {
        self = WatchHoldToSpeak(fingerIsDown: fingerIsDown)
    }

    private init(fingerIsDown: Bool) {
        self.fingerIsDown = fingerIsDown
    }

    private mutating func start(_ phase: Phase, at now: Date) -> [Effect] {
        self.phase = phase
        startedAt = now
        isRecording = true
        return [.startHaptic, .startRecording]
    }

    private mutating func stop(_ end: Effect) -> [Effect] {
        let wasRecording = isRecording
        self = WatchHoldToSpeak(fingerIsDown: fingerIsDown)
        // The buzz at 30 s said it already.
        return end == .send && wasRecording ? [.stopHaptic, end] : [end]
    }
}
