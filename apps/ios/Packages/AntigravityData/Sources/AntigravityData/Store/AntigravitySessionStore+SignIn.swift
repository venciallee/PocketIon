import Foundation

extension AntigravitySessionStore {
    /// The computer that a sign-in at `relayURL` leads to, by the name the app has for it. `nil` when it has none, as
    /// right after the QR code of another computer was scanned: a wrong name is worse than none.
    /// The Kotlin twin is `SignInComputerName.kt`.
    public func signInComputerName(relayURL: String) -> String? {
        let target = RemoteHostInstance.parseRemoteControlTarget(relayURL)
        // A short link names its computer only when it has been followed.
        if target?.requiresRedirectResolution == true { return nil }
        let id = target?.instanceId ?? ""
        // Without a paired computer none is open: `activeHost` is then what an earlier attempt has left behind.
        if id.isEmpty { return hasPairedBackend ? CloudRelaySignInWords.computerName(activeHost.hostname) : nil }
        return [
            id == activeHost.instanceId ? activeHost.hostname : nil,
            availableRelayInstances.first { $0.uuid == id }?.name,
            pairedLocalHosts.first { $0.instanceId == id }?.hostname,
        ].lazy.compactMap(CloudRelaySignInWords.computerName).first
    }

    /// The computer it connects to now, `nil` while the app has no name for it.
    public var connectingComputerName: String? {
        guard let link = unansweredRelayLink else { return activeHost.hostname }
        return signInComputerName(relayURL: link)
    }
}
