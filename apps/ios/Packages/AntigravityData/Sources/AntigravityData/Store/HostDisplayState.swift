import Foundation

extension AntigravitySessionStore {
    /// Match the device actually being displayed. This is presentation only, never a routing or write guard.
    public func displaySyncState(for scope: AgentsHostFilterScope) -> HostBusinessSyncState {
        _ = syncHealthRevision
        if isVerificationMode || !hasPairedBackend { return .fresh }
        guard isDeviceNetworkReachable, activeHost.channel != .cloudRelay || !isCloudReauthRequired else {
            return .unavailable
        }
        if scope == selectedHostScope && (isSwitchingHost || isVerifyingSelectedHost ||
            (!isLiveBackendConnected && (isConnectingToBackend || connectionLifecyclePhase == .connecting))) {
            return .syncing
        }
        switch scope {
        case .allHosts:
            if isCloudOnlyConnected { return displaySyncState(for: .antigravityCloud) }
            let states: [HostBusinessSyncState]
            if !availableRelayInstances.isEmpty && activeHost.channel == .cloudRelay {
                states = availableRelayInstances.filter(\.status.isReachable).map {
                    displaySyncState(for: .localHost(id: $0.uuid, name: $0.name))
                }
            } else {
                states = (hosts.isEmpty ? [activeHost] : hosts).filter(\.isOnline).map {
                    displaySyncState(for: .localHost(id: $0.instanceId, name: $0.hostname))
                }
            }
            guard let first = states.first else { return .unavailable }
            return states.allSatisfy { $0 == first } ? first : .degraded
        case .antigravityCloud:
            let online = activeHost.channel == .cloudRelay ? isCloudOnline : (isLiveBackendConnected && activeHost.isOnline)
            guard online else { return .unavailable }
            let state = kmpDisplayStatusByHost["cloud"] ?? hostSyncHealthTracker.snapshot(hostId: "cloud").syncState
            return state == .unknown ? .fresh : state
        case .localHost(let id, let name):
            guard isLocalHostOnline(instanceId: id, hostname: name) else { return .unavailable }
            let key = resolveReachableRelayInstance(instanceId: id, hostname: name)?.uuid ?? id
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

    internal func recordVerifiedSummaries(_ ids: Set<String>, cloud: Bool) {
        guard !ids.isEmpty || cloud else { return }
        for id in ids where !id.isEmpty && id != "unpaired" {
            hostSyncHealthTracker.recordSummaryVerified(hostId: id)
        }
        if cloud { hostSyncHealthTracker.recordSummaryVerified(hostId: "cloud") }
        syncHealthRevision &+= 1
    }
}
