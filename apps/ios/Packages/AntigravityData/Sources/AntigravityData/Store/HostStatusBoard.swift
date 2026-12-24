import Foundation

/// Why a computer is being tried or can't be reached, for the word next to its name.
public enum HostStatusReason: Sendable { case none, reconnecting, noNetwork, signIn }

public struct HostStatusInput: Equatable, Sendable {
    public let fact: HostFact
    public let reason: HostStatusReason

    public init(_ fact: HostFact, _ reason: HostStatusReason = .none) {
        self.fact = fact
        self.reason = reason
    }
}

public struct HostStatusShown: Equatable, Sendable {
    public let state: HostShown
    public let reason: HostStatusReason

    public init(_ state: HostShown, _ reason: HostStatusReason = .none) {
        self.state = state
        self.reason = reason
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

    /// The reason belongs to what is shown, not to what is known: a ring that is held keeps its own.
    private func reason(for state: HostShown, _ input: HostStatusInput, before: HostStatusShown?) -> HostStatusReason {
        switch (state, input.fact) {
        case (.trying, .trying), (.offline, .offline): return input.reason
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
