import Foundation
import Observation

extension AntigravitySessionStore {
    /// What is shown of a computer: the same in the capsule, its menu, the sidebar, Settings and the draft page.
    /// Whatever decides something asks `displaySyncState(for:)`.
    public func shownHostStatus(for scope: AgentsHostFilterScope) -> HostStatusShown {
        guard !isVerificationMode else { return HostStatusShown(.online) }
        let key = scope.statusKey
        // A computer that was found just now is shown as it stands until the presenter has seen it.
        return hostStatusPresenter.shown[key]
            ?? HostStatusBoard().next([key: hostStatusInput(for: scope)], now: 0).shown[key]
            ?? HostStatusShown(.online)
    }

    /// The computer is lost or tried again, but not for long enough to show it. Whatever explains that waits as well.
    public func isHostLossTooShortToShow(for scope: AgentsHostFilterScope) -> Bool {
        let fact = hostStatusInput(for: scope).fact
        let state = shownHostStatus(for: scope).state
        return (fact == .offline || fact == .trying) && state != .offline && state != .trying
    }

    /// Follows what is known about every computer for as long as the store lives.
    public func startHostStatusUpdates() {
        guard !isFollowingHostStatus else { return }
        isFollowingHostStatus = true
        followHostStatus()
    }

    private func followHostStatus() {
        let inputs = withObservationTracking {
            // In the background nothing is asked, and once on the way back.
            isAppInForeground ? hostStatusInputs() : nil
        } onChange: { [weak self] in
            // This is called before the value changes.
            Task { @MainActor [weak self] in self?.followHostStatus() }
        }
        hostStatusPresenter.update(inputs)
    }

    /// What is known about a computer right now. Connecting wins over syncing.
    internal func hostStatusInput(for scope: AgentsHostFilterScope) -> HostStatusInput {
        if isVerificationMode || !hasPairedBackend { return HostStatusInput(.online) }
        if !isDeviceNetworkReachable { return HostStatusInput(.offline, .noNetwork) }
        if scope.statusKey == selectedHostScope.statusKey {
            if isSwitchingHost || isVerifyingSelectedHost { return HostStatusInput(.trying, isPicked: true) }
            if isConnectingSelectedHost { return HostStatusInput(.trying) }
        }
        // Whether the selected host is still connecting was answered above, and the cloud doesn't wait for a computer.
        switch displaySyncState(for: scope, isConnectingCounted: false) {
        case .fresh: return HostStatusInput(.online)
        case .unknown, .syncing: return HostStatusInput(.behind)
        case .stale, .degraded: return HostStatusInput(.late)
        case .reconnecting: return HostStatusInput(.trying, .reconnecting)
        case .unavailable: return HostStatusInput(.offline, isSignInNeeded(for: scope) ? .signIn : .none)
        }
    }

    /// What is known about every computer the app can show, by `statusKey`. Nothing before the first one is paired.
    internal func hostStatusInputs() -> [String: HostStatusInput] {
        guard hasPairedBackend else { return [:] }
        let scopes: [AgentsHostFilterScope] = [.allHosts, .antigravityCloud]
            + availableRelayInstances.map { .localHost(id: $0.uuid, name: $0.name) }
            + (hosts + [activeHost]).map { .localHost(id: $0.instanceId, name: $0.hostname) }
            + [selectedHostScope]
        return Dictionary(scopes.map { ($0.statusKey, hostStatusInput(for: $0)) }, uniquingKeysWith: { $1 })
    }

    private var isConnectingSelectedHost: Bool {
        // The cloud answers over the relay on its own, so it doesn't wait for a computer to connect.
        let cloudAnswers = selectedHostScope == .antigravityCloud && activeHost.channel == .cloudRelay && isCloudOnline && !isCloudReauthRequired
        guard !isLiveBackendConnected, !cloudAnswers else { return false }
        // The network is back, and until the first answer the phase still says that there was none.
        let isTryingAgain = isRetryingAfterLostNetwork && connectionLifecyclePhase == .noNetwork
        return isConnectingToBackend || connectionLifecyclePhase == .connecting || isTryingAgain
    }

    /// The sign-in belongs to the relay: a computer on the local network is reached without it.
    private func isSignInNeeded(for scope: AgentsHostFilterScope) -> Bool {
        if isCloudReauthRequired && activeHost.channel == .cloudRelay { return true }
        guard case .localHost(let id, let name) = scope else { return false }
        let key = resolveReachableRelayInstance(instanceId: id, hostname: name)?.uuid ?? id
        return hostSyncHealthTracker.snapshot(hostId: key).authInvalidated
    }
}

/// Publishes what is shown of every computer. Wakes up once when a wait ends, never while all is well.
@MainActor
@Observable
internal final class HostStatusPresenter {
    private(set) var shown: [String: HostStatusShown] = [:]

    @ObservationIgnored private var board = HostStatusBoard()
    @ObservationIgnored private var inputs: [String: HostStatusInput]?
    @ObservationIgnored private var wakeUp: Task<Void, Never>?
    @ObservationIgnored private let nowMs: @MainActor () -> Int64
    @ObservationIgnored private let sleep: @Sendable (Int64) async throws -> Void

    init(
        nowMs: @escaping @MainActor () -> Int64 = HostStatusPresenter.uptimeMs,
        sleep: @escaping @Sendable (Int64) async throws -> Void = { try await Task.sleep(for: .milliseconds($0)) }
    ) {
        self.nowMs = nowMs
        self.sleep = sleep
    }

    deinit { wakeUp?.cancel() }

    /// Nil in the background: nothing is asked there.
    func update(_ inputs: [String: HostStatusInput]?) {
        guard inputs != self.inputs else { return }
        self.inputs = inputs
        wakeUp?.cancel()
        wakeUp = nil
        guard let inputs else {
            // Nobody watches meanwhile, so that time counts for nothing.
            board = board.withoutWaits()
            return
        }
        settle(inputs, now: nowMs())
    }

    private func settle(_ inputs: [String: HostStatusInput], now: Int64) {
        board = board.next(inputs, now: now)
        if shown != board.shown { shown = board.shown }
        guard let wakeAt = board.wakeAtMs else { return }
        wakeUp = Task { [weak self, sleep] in
            do { try await sleep(wakeAt - now) } catch { return }
            guard let self, !Task.isCancelled else { return }
            // A sleep may end a moment early. Asking before the wait is over would start it again.
            settle(inputs, now: max(nowMs(), wakeAt))
        }
    }

    private static let start = ContinuousClock.now

    private static func uptimeMs() -> Int64 {
        let (seconds, attoseconds) = start.duration(to: .now).components
        return seconds * 1_000 + attoseconds / 1_000_000_000_000_000
    }
}
