import Foundation

// Which computers can take work, and which can be removed.
// Kotlin twin: `HostAvailability.kt` in `shared/core-domain`.
extension AntigravitySessionStore {
    private var isCloudReachable: Bool {
        guard isDeviceNetworkReachable else { return false }
        if activeHost.channel == .cloudRelay {
            return isCloudOnline && !isCloudReauthRequired
        }
        return isLiveBackendConnected && activeHost.isOnline
    }

    /// A computer that failed twice isn't asked for a while. Whoever taps Retry wants it asked now.
    /// Without `instanceId` that goes for every computer.
    public func askAgainNow(instanceId: String? = nil) {
        kmpEngine?.notifyExplicitUserReconnect(hostId: instanceId)
        guard let target = instanceId ?? activeLocalOriginInstanceUuid else { return }
        adaptiveNetworkTracker.setTargetTemporarilyUnreachable(targetId: target, unreachable: false)
    }

    /// How a computer is reached, for `SheetListFailure.from`. Without `instanceId` it is the connected one.
    public func connectionChannel(of instanceId: String?) -> RemoteConnectionChannel {
        guard let instanceId, instanceId != activeHost.instanceId else { return activeHost.channel }
        return hosts.first { $0.instanceId == instanceId }?.channel ?? activeHost.channel
    }

    /// Whether the computer (or Cloud) that owns `project` can take work right now.
    public func isProjectHostReachable(_ project: ProjectWorkspace) -> Bool {
        guard hasPairedBackend else { return true }
        if project.runtime == .cloud { return isCloudReachable }
        return isLocalHostOnline(instanceId: project.originInstanceUuid, hostname: project.hostName)
    }

    /// Without the computer an act is no try: the line that says why it can't work now comes without a buzz.
    /// - Parameter instanceId: the one that is asked, or the Cloud. `nil` for the connected one
    public func isComputerThere(_ instanceId: String? = nil) -> Bool {
        if isVerificationMode { return true }
        if instanceId == DirectOnePlatformCodec.cloudTriggerOriginUuid { return isCloudReachable }
        return isLocalHostOnline(instanceId: instanceId, hostname: nil)
    }

    /// `true` when All Hosts has somewhere online to send work, so a project cached from an
    /// offline computer must not become the default.
    private var hasReachableHostInAllHostsScope: Bool {
        selectedHostScope == .allHosts && hasPairedBackend && (hasAnyOnlineLocalHost || isCloudReachable)
    }

    /// The project the composer targets until the user picks one. `nil` means No Project.
    public func defaultProject(in scopedProjects: [ProjectWorkspace]) -> ProjectWorkspace? {
        guard hasReachableHostInAllHostsScope else { return scopedProjects.first }
        return scopedProjects.first(where: isProjectHostReachable)
    }

    /// Whether an automatically chosen `project` should give way to one on an online host.
    internal func isStrandedDefaultProject(_ project: ProjectWorkspace) -> Bool {
        selectedProjectIsFallback && hasReachableHostInAllHostsScope && !isProjectHostReachable(project)
    }

    /// Host status can change without a project sync, so re-check the automatic default then.
    /// Never moves a project the user picked.
    internal func replaceStrandedDefaultProject() {
        if let current = projects.first(where: { $0.id == selectedProjectId }) {
            guard isStrandedDefaultProject(current) else { return }
        } else if !selectedProjectId.isEmpty {
            return
        }
        reconcileSelectedProjectForCurrentHostScope()
    }

    /// Computers listed in Settings. The account roster never contains direct (LAN / Tailscale)
    /// computers, so paired ones are added here; otherwise they show in the host menu but can't be removed.
    public var settingsHosts: [RelayInstanceInfo] {
        guard !isVerificationMode else {
            return RelayInstanceInfo.sortForDisplay(availableRelayInstances)
        }
        let rosterIds = Set(availableRelayInstances.map(\.uuid))
        let directHosts = pairedLocalHosts
            .filter { $0.channel == .directHost && !rosterIds.contains($0.instanceId) }
            .map { host in
                RelayInstanceInfo(
                    uuid: host.instanceId,
                    name: host.hostname,
                    version: host.version,
                    status: isLocalHostOnline(instanceId: host.instanceId, hostname: host.hostname)
                        ? .connected
                        : .disconnected
                )
            }
        return RelayInstanceInfo.sortForDisplay(availableRelayInstances + directHosts)
    }

    /// The paired direct (LAN / Tailscale) computer with this id, if it is one.
    public func directHost(instanceId: String) -> RemoteHostInstance? {
        hosts.first { $0.instanceId == instanceId && $0.channel == .directHost }
    }

    /// The direct computer in use is the saved session itself: leaving it is "Sign Out & Disconnect", not removal.
    public func canRemoveOfflineHost(instanceId: String) -> Bool {
        activeHost.instanceId != instanceId || activeHost.channel != .directHost
    }

    /// The saved session when it belongs to this direct computer. Only one session is saved at a time.
    internal func savedDirectSession(instanceId: String) async -> SavedBackendCredentials? {
        guard let saved = await secretStore.loadCredentials(),
              saved.channel == .directHost,
              "direct-\(URL(string: saved.endpointURLString)?.host ?? "mac")" == instanceId else {
            return nil
        }
        return saved
    }
}
