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
        // An expired sign-in makes the computer look offline too, and signing in again is what helps.
        let asksForSignIn = artifactsLoadFailure?.kind == .signIn
        // The store calls it a failure when there is no way to the computer yet. While the app still connects it is a wait.
        return PageContent.of(
            hasContent: hasContent,
            answered: answered,
            refused: artifactsLoadFailure?.isRefusal == true,
            offline: !answered && isConversationComputerOffline && !asksForSignIn,
            failed: artifactsLoadFailure != nil && (asksForSignIn || !isConnectingNow)
        )
    }
}

extension PageContent {
    /// A card that is tried again stays, with a ring in its button, until the try ends. It never turns into grey bars.
    func orStays(_ retried: PageContent?) -> PageContent {
        self == .bars ? (retried ?? self) : self
    }
}

extension SheetListFailure {
    /// The computer itself turned this phone down. An expired Google sign-in is something else: `message` says so.
    var isRefusal: Bool { kind == .signIn && isHostRefusal }
}

extension DiffLoadFailure {
    /// The one line under a title. What the host said can be English or a status code: that stays in the log.
    func reason(_ computer: String, _ lang: AppLanguage) -> String {
        switch kind {
        case .auth where listFailure?.isHostRefusal == false: return PocketIonWords.googleSignInExpired(lang)
        case .auth: return PocketIonWords.signInAgain(computer, lang)
        case .unsupported: return detail
        case .other: return PocketIonWords.didntAnswer(computer, lang)
        }
    }
}
