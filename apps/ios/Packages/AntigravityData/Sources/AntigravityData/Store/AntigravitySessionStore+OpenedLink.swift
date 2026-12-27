import Foundation

/// A pairing link that another app or a web page opened. Anybody can make one, so it asks first, and until the yes nothing
/// is sent and nothing changes. The scanner and the field to paste a link don't come by here: there the person acts.
extension AntigravitySessionStore {
    public enum OpenedLink: Equatable, Sendable {
        case ask(PairingLinkQuestion)
        /// It leads to a computer that is paired already.
        case connect
        /// Nobody can say for certain where it leads.
        case refuse
    }

    public func whatToDo(withOpenedLink link: String) async -> OpenedLink {
        guard let question = PairingLinkQuestion(link) else { return .refuse }
        guard await secretStore.loadCredentials() != nil else { return .ask(question) }
        let known = await projectionStore.loadKnownHosts() + hosts
        return PairingLinkQuestion.isForAKnownComputer(link, among: known) ? .connect : .ask(question)
    }

    /// Says why a link is of no use: on the page to pair on, or in a toast beside a paired computer.
    public func refuseOpenedLink(_ link: String) {
        let note = "Invalid endpoint URL: \(link)"
        if hasPairedBackend { sayOpenedLinkFailed(link, note) {} } else { connectionErrorText = note }
    }

    /// Connects after the yes. When its computer doesn't answer, the one that was paired before is connected again.
    /// - Parameter readCookie: gets ready to connect, and gives the Google sign-in. The page says by then that it connects
    @discardableResult
    public func connectOpenedLink(_ link: String, readCookie: @escaping @MainActor () async -> String) async -> Bool {
        let hadComputer = hasPairedBackend && !isOptimisticInitialPairing
        let before = (hosts: hosts, activeHost: activeHost, route: activeRoute, cascadeId: activeCascadeId)
        showConnecting(toOpenedLink: link)
        let isConnected = await feelConnecting {
            await connectWithPairingURI(link, fallbackCookie: await readCookie())
        }
        guard !isConnected, hadComputer, !isConnectingToBackend, !isLiveBackendConnected else { return isConnected }

        let note = connectionErrorText
        hosts = before.hosts
        activeHost = before.activeHost
        activeCascadeId = before.cascadeId
        activeRoute = before.route
        connectionErrorText = nil
        sayOpenedLinkFailed(link, note) { [weak self] in
            Task { await self?.connectOpenedLink(link, readCookie: readCookie) }
        }
        await restoreSavedBackendSession()
        return false
    }

    private func showConnecting(toOpenedLink link: String) {
        if let direct = DirectPairingLink(link) {
            beginOptimisticConnectingSession(
                hostName: direct.name ?? "Desktop",
                channel: .directHost,
                endpointURLString: direct.endpointURLString
            )
        } else if let target = RemoteHostInstance.parseRemoteControlTarget(link) {
            beginOptimisticConnectingSession(
                hostName: RemoteHostInstance.friendlyPlaceholderHostName(from: target.instanceId, channel: .cloudRelay),
                channel: .cloudRelay,
                endpointURLString: target.canonicalRelayURLString,
                instanceId: target.instanceId,
                deepLinkedConversationId: target.conversationId
            )
        }
    }

    private func sayOpenedLinkFailed(_ link: String, _ note: String?, again: @escaping @MainActor () -> Void) {
        func words(_ language: AppLanguage) -> String {
            PocketIonConnectionErrorWords.pairingInToast(
                note,
                address: PairingLinkQuestion(link)?.address,
                isDeviceNetworkReachable: isDeviceNetworkReachable,
                language
            )
        }
        let canRetry = !PocketIonConnectionErrorWords.isForeignCode(note) && !PocketIonConnectionErrorWords.isSignInMissing(note)
        postActionFeedback(
            .failedPairingLink(
                en: words(.english), zh: words(.zhHans), retryActionId: canRetry ? "retry_pairing_link" : nil
            ),
            onAction: canRetry ? again : nil
        )
    }
}
