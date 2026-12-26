import Foundation

/// What the app knows about a computer. It changes every few seconds while a conversation runs.
public enum HostFact: CaseIterable, Sendable { case online, behind, late, trying, offline }

/// What is drawn. `catchingUp` has the halo and no word yet.
public enum HostShown: CaseIterable, Sendable { case online, catchingUp, syncing, delayed, trying, offline }

/// Decides what of a computer's state is shown, so that the capsule doesn't follow every background check.
/// Pure: `next` takes a fact and the time and gives the new state. `wakeAtMs` is when to ask again without a new fact, or nil.
/// Keep one per computer. Kotlin twin: `HostStatusSettler.kt`, same cases.
public struct HostStatusSettler: Equatable, Sendable {
    public private(set) var shown: HostShown?
    public private(set) var wakeAtMs: Int64?
    private var behindSince: Int64?
    private var onlineSince: Int64?
    private var lostSince: Int64?
    private var ringSince: Int64?

    public static let showMs = milliseconds(PocketIonSpec.Wait.show)
    public static let sayMs = milliseconds(PocketIonSpec.Wait.say)
    public static let lateMs = milliseconds(PocketIonSpec.Wait.wayOut)
    public static let holdMs = milliseconds(PocketIonSpec.Wait.hold)

    public init(shown: HostShown? = nil) { self.shown = shown }

    private init(
        _ shown: HostShown, wakeAtMs: Int64? = nil, behindSince: Int64? = nil, lostSince: Int64? = nil, ringSince: Int64? = nil
    ) {
        self.shown = shown
        self.wakeAtMs = wakeAtMs
        self.behindSince = behindSince
        self.lostSince = lostSince
        self.ringSince = ringSince
    }

    public func next(_ fact: HostFact, now: Int64) -> HostStatusSettler {
        // A ring that shows stays for a moment, whatever comes next.
        if shown == .trying, fact != .trying, let ringEnd = ringSince.map({ $0 + Self.holdMs }), now < ringEnd {
            return with { $0.wakeAtMs = ringEnd }
        }

        switch fact {
        case .offline, .trying:
            let target: HostShown = fact == .offline ? .offline : .trying
            let since = lostSince ?? now
            let atOnce = shown == nil || shown == .offline || shown == .trying
            if atOnce || now - since >= Self.showMs {
                return HostStatusSettler(target, lostSince: since, ringSince: target == .trying ? ringSince ?? now : nil)
            }
            return with {
                $0.wakeAtMs = since + Self.showMs
                $0.lostSince = since
                $0.onlineSince = nil
            }
        case .online:
            let since = onlineSince ?? now
            let hasWord = shown == .syncing || shown == .delayed
            guard hasWord, now - since < Self.sayMs else { return HostStatusSettler(.online) }
            return with {
                $0.wakeAtMs = since + Self.sayMs
                $0.onlineSince = since
                $0.lostSince = nil
            }
        case .behind, .late:
            let since = behindSince ?? now
            let state = shownWhileBehind(isLate: fact == .late, waited: now - since)
            let wake: Int64? = switch state {
            case .delayed: nil
            case .syncing: fact == .late ? since + Self.lateMs : nil
            default: since + Self.sayMs
            }
            return HostStatusSettler(state, wakeAtMs: wake, behindSince: since)
        }
    }

    private func shownWhileBehind(isLate: Bool, waited: Int64) -> HostShown {
        if shown == .delayed || (isLate && waited >= Self.lateMs) { return .delayed }
        if shown == .syncing || waited >= Self.sayMs { return .syncing }
        return shown == .online ? .online : .catchingUp
    }

    private func with(_ change: (inout HostStatusSettler) -> Void) -> HostStatusSettler {
        var copy = self
        change(&copy)
        return copy
    }

    private static func milliseconds(_ seconds: Double) -> Int64 { Int64((seconds * 1_000).rounded()) }
}
