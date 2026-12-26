import Foundation

extension AntigravitySessionStore {
    /// Match the device actually being displayed. This is presentation only, never a routing or write guard.
    public func displaySyncState(for scope: AgentsHostFilterScope) -> HostBusinessSyncState {
        displaySyncState(for: scope, isConnectingCounted: true)
    }

    internal func displaySyncState(for scope: AgentsHostFilterScope, isConnectingCounted: Bool) -> HostBusinessSyncState {
        _ = syncHealthRevision
        if isVerificationMode || !hasPairedBackend { return .fresh }
        guard isDeviceNetworkReachable, activeHost.channel != .cloudRelay || !isCloudReauthRequired else {
            return .unavailable
        }
        if scope == selectedHostScope && (isSwitchingHost || isVerifyingSelectedHost ||
            (isConnectingCounted && !isLiveBackendConnected && (isConnectingToBackend || connectionLifecyclePhase == .connecting))) {
            return .syncing
        }
        switch scope {
        case .allHosts:
            if showsCloudOnly { return displaySyncState(for: .antigravityCloud, isConnectingCounted: isConnectingCounted) }
            let states: [HostBusinessSyncState]
            if !availableRelayInstances.isEmpty && activeHost.channel == .cloudRelay {
                states = availableRelayInstances.filter { $0.status.isReachable || isHostReconnecting($0.uuid) }.map {
                    displaySyncState(for: .localHost(id: $0.uuid, name: $0.name), isConnectingCounted: isConnectingCounted)
                }
            } else {
                states = (hosts.isEmpty ? [activeHost] : hosts).filter { $0.isOnline || isHostReconnecting($0.instanceId) }.map {
                    displaySyncState(for: .localHost(id: $0.instanceId, name: $0.hostname), isConnectingCounted: isConnectingCounted)
                }
            }
            return Self.stateOfAll(states)
        case .antigravityCloud:
            let online = activeHost.channel == .cloudRelay ? isCloudOnline : (isLiveBackendConnected && activeHost.isOnline)
            guard online else { return .unavailable }
            let state = kmpDisplayStatusByHost["cloud"] ?? hostSyncHealthTracker.snapshot(hostId: "cloud").syncState
            return state == .unknown ? .fresh : state
        case .localHost(let id, let name):
            let key = resolveReachableRelayInstance(instanceId: id, hostname: name)?.uuid ?? id
            // The host list flips to offline at the first dropped tunnel. Until the check ends that is not an answer.
            if isHostReconnecting(key) { return .reconnecting }
            guard isLocalHostOnline(instanceId: id, hostname: name) else { return .unavailable }
            // Prefer the common engine for the exact resolved UUID. Swift-only clients use local evidence.
            if let shared = kmpDisplayStatusByHost[key] { return shared }
            let snapshot = hostSyncHealthTracker.snapshot(hostId: key)
            if snapshot.authInvalidated || snapshot.transportState == .unavailable { return .unavailable }
            // A tracker with no evidence starts at .offline. A listed host still awaits verification.
            if snapshot.transportState == .offline && snapshot.lastFailureReason == nil &&
                snapshot.lastTargetRpcSuccessAt == nil { return .syncing }
            if snapshot.syncState != .fresh && snapshot.syncState != .unknown { return snapshot.syncState }
            let hasRunning = summaries.contains {
                !$0.isArchived && !$0.isCloud && ($0.status == .inProgress || $0.status == .pending) &&
                    ($0.originInstanceUuid == key || ($0.originInstanceUuid == nil && key == activeHost.instanceId))
            }
            let state = hostSyncHealthTracker.displayState(for: snapshot, hasRunning: hasRunning)
            return state == .unknown ? .syncing : state
        }
    }

    /// Computers that are only at different points of a sync aren't a problem. One that is late or refuses the app is.
    private static func stateOfAll(_ states: [HostBusinessSyncState]) -> HostBusinessSyncState {
        guard let first = states.first else { return .unavailable }
        if states.allSatisfy({ $0 == first }) { return first }
        return states.contains { [.stale, .degraded, .unavailable].contains($0) } ? .degraded : .syncing
    }

    /// Only the cloud is left. A computer that is just reconnecting does not count as gone.
    public var showsCloudOnly: Bool {
        isCloudOnlyConnected && !availableRelayInstances.contains { isHostReconnecting($0.uuid) } &&
            !hosts.contains { isHostReconnecting($0.instanceId) }
    }

    private func isHostReconnecting(_ id: String) -> Bool {
        kmpDisplayStatusByHost[id] == .reconnecting
    }

    /// The state of the device that owns this conversation: the same one the header shows for that device.
    public func displaySyncState(for summary: CascadeSummary) -> HostBusinessSyncState {
        if isSummaryCloudRuntime(summary) { return displaySyncState(for: .antigravityCloud) }
        let origin = summary.originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let name = summary.originHostName?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        // A computer connected without the relay tags its conversations with its name only.
        let isOfActiveHost = origin.isEmpty
            && (name.isEmpty || name == activeHost.hostname.trimmingCharacters(in: .whitespacesAndNewlines))
        return displaySyncState(for: .localHost(id: isOfActiveHost ? activeHost.instanceId : origin, name: name))
    }

    /// Takes over the states of the shared engine and asks every host that is back about its unconfirmed approvals.
    internal func applyKmpDisplayStatus(_ statusByHost: [String: HostBusinessSyncState]) {
        guard kmpDisplayStatusByHost != statusByHost else { return }
        let previous = kmpDisplayStatusByHost
        kmpDisplayStatusByHost = statusByHost
        let recovered = statusByHost.filter { host, state in
            guard let before = previous[host], before.isConnectionLost || before == .degraded else { return false }
            return !state.isConnectionLost && state != .degraded
        }
        if !recovered.isEmpty { recheckPendingApprovals(on: Set(recovered.keys)) }
    }

    internal func recordVerifiedSummaries(_ ids: Set<String>, cloud: Bool) {
        guard !ids.isEmpty || cloud else { return }
        for id in ids where !id.isEmpty && id != "unpaired" {
            hostSyncHealthTracker.recordSummaryVerified(hostId: id)
        }
        if cloud { hostSyncHealthTracker.recordSummaryVerified(hostId: "cloud") }
        syncHealthRevision &+= 1
    }
}
