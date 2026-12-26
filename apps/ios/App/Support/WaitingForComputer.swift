import AntigravityData

/// The computer the open conversation runs on, for pages that wait for it or say why it gave nothing.
extension AntigravitySessionStore {
    func conversationComputerName(_ lang: AppLanguage) -> String {
        if isActiveSessionCloud { return lang.t("Antigravity Cloud", "Antigravity 云端") }
        let name = resolvedHostName(
            forInstanceUuid: activeSummary?.originInstanceUuid,
            fallback: activeSummary?.originHostName
        )
        return name.isEmpty ? lang.t("Your computer", "你的电脑") : name
    }

    /// It can't be reached. While the app is still connecting nobody knows that yet.
    var isConversationComputerOffline: Bool {
        guard !isVerificationMode, !isConnectingNow else { return false }
        return !isSummaryHostOnline(activeSummary)
    }

    /// Asking it now can give an answer.
    var canAskConversationComputer: Bool {
        isVerificationMode || !(isConnectingNow || isConversationComputerOffline)
    }

    /// What Retry does before it reads again: without a way to the computer the read would end at once.
    func reachConversationComputer() async {
        askAgainNow()
        guard !canAskConversationComputer else { return }
        await reconnectNow(userInitiated: true)
    }

    /// The first try to reach the paired computers is still running.
    var isConnectingNow: Bool {
        !isVerificationMode && (isConnectingToBackend || connectionLifecyclePhase == .connecting)
    }

    /// What stands where the artifacts of the open conversation belong. Without a computer nothing will ever come.
    func artifactsPageContent(hasContent: Bool) -> PageContent {
        let hasComputer = hasPairedBackend || isLiveBackendConnected
        let answered = hasReadArtifacts || isVerificationMode || !hasComputer
        // The store calls it a failure when there is no way to the computer yet. While the app still connects it is a wait.
        let isStillConnecting = isConnectingNow && artifactsLoadFailure?.kind != .signIn
        return PageContent.of(
            hasContent: hasContent,
            answered: answered,
            offline: !answered && isConversationComputerOffline,
            failure: isStillConnecting ? nil : artifactsLoadFailure
        )
    }
}

extension DiffLoadFailure {
    /// The computer itself turned this phone down.
    var isRefusal: Bool { listFailure?.isRefusal ?? (kind == .auth) }
}

extension EmbedSignInRefusal {
    var listFailure: SheetListFailure {
        SheetListFailure(kind: .signIn, detail: "HTTP 401", isHostRefusal: self == .host)
    }
}

extension AntigravitySessionStore {
    /// A file of the computer. Without one, `failure` says whose sign-in was refused, or that nothing came.
    /// Both `nil`: the read was called off, so what is shown stays.
    func readFile(_ uri: String) async -> (file: ResolvedEmbedResource?, failure: SheetListFailure?) {
        do {
            if let file = try await loadEmbedResource(uri: uri) { return (file, nil) }
            return (nil, SheetListFailure(kind: .noAnswer))
        } catch let refusal as EmbedSignInRefusal {
            return (nil, refusal.listFailure)
        } catch where SheetListFailure.isCancellation(error) {
            return (nil, nil)
        } catch {
            return (nil, SheetListFailure.toShow(error, channel: activeHost.channel))
        }
    }
}
