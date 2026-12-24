import Foundation

extension AntigravitySessionStore {
    /// The computer that a sign-in at `relayURL` leads to, by the name the app has for it. `nil` when it has none, as
    /// right after the QR code of another computer was scanned: a wrong name is worse than none.
    public func signInComputerName(relayURL: String) -> String? {
        let id = RemoteHostInstance.parseRemoteControlTarget(relayURL)?.instanceId ?? ""
        if id.isEmpty || id == activeHost.instanceId { return activeHost.hostname }
        let relayName = availableRelayInstances.first { $0.uuid == id }?.name
        let pairedName = pairedLocalHosts.first { $0.instanceId == id }?.hostname
        return [relayName, pairedName].compactMap { $0 }.first { !$0.isEmpty }
    }
}
