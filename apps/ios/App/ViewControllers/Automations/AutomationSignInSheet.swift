import SwiftUI
import AntigravityData

extension View {
    /// Sign In for the automations pages. It opens on top of whatever asked for it, so a half written automation is
    /// still there afterwards.
    func automationSignInSheet(
        isPresented: Binding<Bool>,
        store: AntigravitySessionStore,
        onSignedIn: @escaping () -> Void = {}
    ) -> some View {
        sheet(isPresented: isPresented) {
            AutomationSignInSheet(store: store, isPresented: isPresented, onSignedIn: onSignedIn)
        }
    }
}

private struct AutomationSignInSheet: View {
    let store: AntigravitySessionStore
    @Binding var isPresented: Bool
    let onSignedIn: () -> Void

    var body: some View {
        let targetURL = store.lastScannedRelayURL.isEmpty
            ? store.activeHost.endpointURL.absoluteString
            : store.lastScannedRelayURL
        CloudRelaySignInSheet(
            targetRelayURLString: targetURL.isEmpty ? SAPISIDHashGenerator.defaultOrigin : targetURL,
            clearExistingSession: true,
            hostDisplayName: store.signInComputerName(relayURL: targetURL),
            onAuthenticated: { cookieHeader, finalURL, detectedAuthUser, detectedRelayApiKey in
                let effectiveURL = RemoteHostInstance.resolveEffectiveRelayTarget(
                    scannedInput: targetURL,
                    webViewFinalURL: finalURL
                )
                store.beginCloudRelayReauthReconnect(targetRelayURLString: effectiveURL)
                isPresented = false
                Task {
                    let ok = await store.connectCloudRelay(
                        relayURLString: effectiveURL,
                        sessionCookie: cookieHeader,
                        authUser: detectedAuthUser,
                        relayApiKey: detectedRelayApiKey,
                        ignoreCachedRelayApiKey: (detectedRelayApiKey?.isEmpty == false)
                    )
                    if ok {
                        onSignedIn()
                        await store.refreshAutomations()
                    }
                }
            },
            onDismiss: { isPresented = false }
        )
    }
}

extension AntigravitySessionStore {
    /// Whether what stopped an automation from being saved is solved by signing in again.
    var automationsNeedSignIn: Bool {
        isAutomationsAuthExpired && activeHost.channel == .cloudRelay
    }

    /// Where a new automation will run: the picked computer, the connected one, or the cloud when no computer is there.
    var newAutomationScope: AgentsHostFilterScope {
        if case .localHost = selectedHostScope { return selectedHostScope }
        if !isVerificationMode, isCloudOnlyConnected { return .antigravityCloud }
        return .localHost(id: activeHost.instanceId, name: activeHost.hostname)
    }

    /// Where `automation` runs: the cloud or its own computer.
    func automationScope(of automation: AutomationItem?) -> AgentsHostFilterScope {
        let origin = automation?.originInstanceUuid ?? ""
        if origin == DirectOnePlatformCodec.cloudTriggerOriginUuid { return .antigravityCloud }
        if origin.isEmpty { return .localHost(id: activeHost.instanceId, name: activeHost.hostname) }
        return .localHost(id: origin, name: automationHostName(originInstanceUuid: origin) ?? activeHost.hostname)
    }

    /// The projects of the place an automation runs in. Two computers can have a project of the same name, and its ID
    /// only means something on its own computer.
    func automationProjects(in scope: AgentsHostFilterScope) -> [ProjectWorkspace] {
        projects.filter { !$0.isNoProject && !$0.name.isEmpty && projectMatchesHostScope($0, scope: scope) }
    }

    /// The name the note says, `nil` for the cloud and empty when it isn't known.
    func automationHostName(of scope: AgentsHostFilterScope) -> String? {
        guard case .localHost(_, let name) = scope else { return nil }
        return name
    }

    /// Where `automation` runs, for a sentence made by `PocketIonComputerWords`.
    func automationComputerName(_ automation: AutomationItem) -> String {
        automationHostName(of: automationScope(of: automation)) ?? "Cloud"
    }

    /// The computer with `originInstanceUuid`, or `nil` when it isn't one of the known ones.
    func automationHostName(originInstanceUuid: String) -> String? {
        let relayName = availableRelayInstances.first { $0.uuid == originInstanceUuid }?.name
        let pairedName = pairedLocalHosts.first { $0.instanceId == originInstanceUuid }?.hostname
        let activeName = activeHost.instanceId == originInstanceUuid ? activeHost.hostname : nil
        return [relayName, pairedName, activeName].compactMap { $0 }.first { !$0.isEmpty }
    }
}
