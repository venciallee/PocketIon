import Foundation

/// Why a computer is being tried or can't be reached, for the word next to its name.
public enum HostStatusReason: Sendable { case none, reconnecting, noNetwork, signIn }

public struct HostStatusInput: Equatable, Sendable {
    public let fact: HostFact
    public let reason: HostStatusReason
    /// Another computer was picked: its first answer is on the way, whatever was shown of it before.
    public let isPicked: Bool

    public init(_ fact: HostFact, _ reason: HostStatusReason = .none, isPicked: Bool = false) {
        self.fact = fact
        self.reason = reason
        self.isPicked = isPicked
    }
}

public struct HostStatusShown: Equatable, Sendable {
    public let state: HostShown
    public let reason: HostStatusReason

    public init(_ state: HostShown, _ reason: HostStatusReason = .none) {
        self.state = state
        self.reason = reason
    }

    /// On a page that wasn't sent yet. Send follows the fact, the words wait like the capsule does: a loss that is over in
    /// a moment is not worth another page. Whenever they say that the computer is gone, Send is off as well.
    public func forUnsentPage(isSendBlocked: Bool, isTooShortToShow: Bool, hasInternet: Bool) -> HostStatusShown {
        guard isSendBlocked else { return state == .offline ? HostStatusShown(.online) : self }
        guard !isTooShortToShow else { return self }
        guard hasInternet else { return HostStatusShown(.offline, .noNetwork) }
        return HostStatusShown(.offline, state == .offline ? reason : .none)
    }
}

/// One `HostStatusSettler` for each computer, one for the cloud and one for all of them, by `statusKey`.
/// The waits belong to the computer: picking another one shows that one as it stands.
/// Kotlin twin: `HostStatusBoard.kt`, same cases.
public struct HostStatusBoard: Equatable, Sendable {
    private let settlers: [String: HostStatusSettler]
    public let shown: [String: HostStatusShown]

    public init() { self.init(settlers: [:], shown: [:]) }

    private init(settlers: [String: HostStatusSettler], shown: [String: HostStatusShown]) {
        self.settlers = settlers
        self.shown = shown
    }

    /// When to ask again without a new fact, or nil.
    public var wakeAtMs: Int64? { settlers.values.compactMap(\.wakeAtMs).min() }

    /// A computer that isn't among `inputs` any more is forgotten.
    public func next(_ inputs: [String: HostStatusInput], now: Int64) -> HostStatusBoard {
        let nextSettlers = Dictionary(uniqueKeysWithValues: inputs.map { key, input in
            (key, (settlers[key] ?? HostStatusSettler()).next(input.fact, now: now))
        })
        let nextShown = Dictionary(uniqueKeysWithValues: inputs.compactMap { key, input in
            nextSettlers[key]?.shown.map { (key, HostStatusShown($0, reason(for: $0, input, before: shown[key]))) }
        })
        return HostStatusBoard(settlers: nextSettlers, shown: nextShown)
    }

    /// For the way back into the app: everything stays as it is shown, and every wait starts anew.
    public func withoutWaits() -> HostStatusBoard {
        HostStatusBoard(settlers: settlers.mapValues { HostStatusSettler(shown: $0.shown) }, shown: shown)
    }

    /// The reason belongs to what is shown, not to what is known: a ring that is held keeps its own.
    private func reason(for state: HostShown, _ input: HostStatusInput, before: HostStatusShown?) -> HostStatusReason {
        switch (state, input.fact) {
        case (.trying, .trying):
            if input.isPicked || input.reason != .none { return input.reason }
            // The first ring turns, or goes on turning. After any other state the computer is tried again.
            return before == nil || before == HostStatusShown(.trying) ? .none : .reconnecting
        case (.offline, .offline): return input.reason
        default: return state == before?.state ? before?.reason ?? .none : .none
        }
    }
}

extension AgentsHostFilterScope {
    /// A computer that was paired without an id is known by its name.
    public var statusKey: String {
        switch self {
        case .allHosts: return "all"
        case .antigravityCloud: return "cloud"
        case .localHost(let id, let name): return "host:" + (id.isEmpty ? name : id)
        }
    }
}
