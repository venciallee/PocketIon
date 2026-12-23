import Foundation

// Keeping a removed computer removed, and saying why when it can't be.
// Kotlin twin: `withoutRemovedHosts` in `ConnectionDomainStore.kt` and `HostRemoval.kt`.
extension AntigravitySessionStore {
    /// Longer than any relay list request can stay in flight.
    private static let removedHostMemory: TimeInterval = 120

    /// Drops computers removed on this device moments ago. A list requested before the removal can
    /// arrive after it and must not bring them back. One that is reachable had Remote Control turned
    /// on again, so it is listed as usual.
    internal func withoutRemovedHosts(_ instances: [RelayInstanceInfo]) -> [RelayInstanceInfo] {
        guard !instances.isEmpty, !removedRelayHosts.isEmpty else { return instances }
        let reachableIds = Set(instances.filter(\.status.isReachable).map(\.uuid))
        let now = Date()
        removedRelayHosts = removedRelayHosts.filter { id, removedAt in
            !reachableIds.contains(id) && now.timeIntervalSince(removedAt) < Self.removedHostMemory
        }
        return instances.filter { removedRelayHosts[$0.uuid] == nil }
    }

    /// Posted as action feedback: `connectionErrorText` describes the connection and the next good sync clears it.
    internal func reportHostRemovalFailure(_ failure: HostRemovalFailure, instanceId: String, hostName: String) {
        postActionFeedback(.failedHostRemoval(hostName: hostName, failure: failure)) { [weak self] in
            Task { await self?.deleteOfflineHost(instanceUuid: instanceId) }
        }
    }

    internal static func hostRemovalFailure(_ error: Error) -> HostRemovalFailure {
        switch error {
        case AntigravityRPCError.unauthorized:
            return .signInExpired
        case AntigravityRPCError.httpError(let statusCode, _) where statusCode != 408 && statusCode != 504:
            return .serverError(statusCode: statusCode)
        default:
            // The RPC client also reports its own timeouts as 408 / 504.
            return .unreachable
        }
    }

    /// Drops a removed computer, its cached data and any selection of it from this device.
    internal func forgetHost(_ instanceId: String, hostnames: Set<String>, isRelayHost: Bool) async {
        if isRelayHost {
            removedRelayHosts[instanceId] = Date()
        }
        availableRelayInstances = availableRelayInstances.filter { $0.uuid != instanceId }
        hosts = hosts.filter { $0.instanceId != instanceId }
        unavailableAutomationHosts = unavailableAutomationHosts.filter { $0.instanceUuid != instanceId }
        // It may say that this computer is offline.
        connectionErrorText = nil

        if activeHost.instanceId == instanceId {
            if !isConnectingToBackend {
                // A probe still running is about the removed computer, so its answer no longer applies.
                hostSwitchGeneration &+= 1
            }
            let parsedTarget = RemoteHostInstance.parseRemoteControlTarget(activeHost.endpointURL.absoluteString)
            let originPrefix = parsedTarget?.relayOrigin ?? SAPISIDHashGenerator.defaultOrigin
            if let promotedRelay = availableRelayInstances.first(where: \.status.isReachable) ?? availableRelayInstances.first {
                let nextURL = URL(string: "\(originPrefix)/r/\(promotedRelay.uuid)") ?? activeHost.endpointURL
                let existingKnown = hosts.first(where: { $0.instanceId == promotedRelay.uuid })
                let replacement = RemoteHostInstance(
                    instanceId: promotedRelay.uuid,
                    hostname: promotedRelay.name,
                    version: promotedRelay.version.isEmpty ? (existingKnown?.version ?? "") : promotedRelay.version,
                    channel: .cloudRelay,
                    endpointURL: nextURL,
                    isOnline: isDeviceNetworkReachable && promotedRelay.status.isReachable,
                    latencyMs: existingKnown?.latencyMs ?? 0
                )
                activeHost = replacement
                isLiveBackendConnected = replacement.isOnline
                if replacement.isOnline {
                    persistActiveRelayHostCredentialsAsync(host: replacement, authUser: activeAuthUser)
                }
            } else if let remainingKnown = hosts.first(where: \.isOnline) ?? hosts.first {
                activeHost = remainingKnown
                isLiveBackendConnected = remainingKnown.isOnline
            } else if activeHost.channel == .cloudRelay {
                activeHost = RemoteHostInstance(
                    instanceId: "unpaired",
                    hostname: "Antigravity Cloud",
                    version: activeHost.version,
                    channel: .cloudRelay,
                    endpointURL: activeHost.endpointURL,
                    isOnline: false,
                    latencyMs: 0
                )
                isLiveBackendConnected = false
            }
        }

        if case .localHost(let selectedId, _) = selectedHostScope, selectedId == instanceId {
            if activeHost.instanceId != "unpaired" && activeHost.isOnline {
                selectedHostScope = .localHost(id: activeHost.instanceId, name: activeHost.hostname)
            } else if isCloudOnline && !isCloudReauthRequired {
                selectedHostScope = .antigravityCloud
            } else {
                selectedHostScope = .allHosts
            }
            persistSelectedHostScope()
        } else {
            reconcileSelectedHostScopeWithHosts()
        }

        await purgeHostDataAndCaches(
            instanceUuids: [instanceId],
            hostnames: hostnames
        )
        await projectionStore.saveKnownHosts(pairedLocalHosts)
    }
}
