import Foundation

/// The shared core decides which computers' conversation lists are missing and pulls them again by itself.
/// The store only shows that and lets the user ask right away.
extension AntigravitySessionStore {
    internal func startKmpFailedListSubscriptionIfNeeded() {
        guard let engine = kmpEngine, !isVerificationMode, !isNetworkingSuspended else { return }
        if kmpFailedListTask != nil { return }
        let stream = engine.failedConversationListUpdatesStream()
        kmpFailedListTask = Task { [weak self] in
            for await hostKeys in stream {
                guard let self, !Task.isCancelled else { return }
                if self.failedListHostKeys != hostKeys { self.failedListHostKeys = hostKeys }
            }
        }
    }

    internal func stopKmpFailedListSubscription() {
        kmpFailedListTask?.cancel()
        kmpFailedListTask = nil
    }

    /// A refresh that is already on its way does not know that the user is waiting for it now.
    internal func resumePausedHosts(in scope: AgentsHostFilterScope) {
        switch scope {
        case .localHost(let id, _): kmpEngine?.notifyExplicitUserReconnect(hostId: id)
        case .allHosts: kmpEngine?.notifyExplicitUserReconnect(hostId: nil)
        case .antigravityCloud: break
        }
    }

    /// Whether the conversations shown for the selected scope are known to be old or missing.
    /// A computer that is offline or reconnecting, or a sign-in that has expired, already has its own notice.
    public var isSelectedConversationListMissing: Bool {
        guard !isVerificationMode, !isInteractiveDemoMode, hasPairedBackend, !isCloudReauthRequired else { return false }
        guard !displaySyncState(for: selectedHostScope).isConnectionLost else { return false }
        switch selectedHostScope {
        case .localHost(let id, _):
            return failedListHostKeys.contains("host:\(id)")
        case .allHosts:
            return connectedHostIds.contains { failedListHostKeys.contains("host:\($0)") }
        case .antigravityCloud:
            return false
        }
    }

    /// A computer that is connected directly is not among the relay instances.
    private var connectedHostIds: [String] {
        let relayed = availableRelayInstances.filter(\.status.isReachable).map(\.uuid)
        return activeHost.channel == .cloudRelay ? relayed : relayed + [activeHost.instanceId]
    }

    public var isReloadingSelectedConversationList: Bool {
        refreshingHostScopeKeys.contains(selectedHostScope.id)
    }

    public func reloadMissingConversationList() async {
        _ = await refreshConversationsForHostScope(selectedHostScope, forceFullSync: true, isUserInitiated: true)
    }
}
