import Foundation

/// Where the open conversation, or the draft of a new one, runs, and whether that computer can be reached. One rule for
/// the chat and for every sheet over it.
extension AntigravitySessionStore {
    private var openDraft: PendingDraftConversation? {
        activeCascadeId.isEmpty ? pendingDraftConversation : nil
    }

    /// The open page as long as nothing was sent from it: a draft, or a new conversation that only this phone knows.
    public var openUnsentConversation: PendingDraftConversation? {
        if let openDraft { return openDraft }
        guard let summary = activeSummary, summary.cascadeId == activeCascadeId, isUnsentLocalNewConversation(activeCascadeId) else {
            return nil
        }
        return PendingDraftConversation(
            title: summary.title,
            projectSlug: summary.projectSlug,
            isCloud: isSummaryCloudRuntime(summary),
            originInstanceUuid: summary.originInstanceUuid,
            originHostName: summary.originHostName
        )
    }

    /// The project of the open conversation or draft. Nil when it runs without one.
    public var openConversationProject: ProjectWorkspace? {
        if let draft = openDraft {
            if AntigravityCloudDetector.isNoProjectSlug(draft.projectSlug) {
                return nil
            }
            return projects.first(where: { $0.id == draft.projectSlug })
                ?? projects.first(where: {
                    $0.name == draft.projectSlug
                        && ($0.runtime == .cloud) == draft.isCloud
                        && (draft.isCloud
                            || draft.originInstanceUuid == nil
                            || $0.originInstanceUuid == draft.originInstanceUuid)
                })
                ?? projects.first(where: { $0.name == draft.projectSlug && ($0.runtime == .cloud) == draft.isCloud })
                ?? projects.first(where: { $0.name == draft.projectSlug })
        }
        if let summary = activeSummary {
            let summaryIsCloud = isSummaryCloudRuntime(summary)
            if AntigravityCloudDetector.isNoProjectSlug(summary.projectSlug)
                && !summary.projectSlug.lowercased().hasPrefix("host:") {
                return nil
            }
            return projects.first(where: { $0.id == summary.projectSlug })
                ?? projects.first(where: {
                    $0.name == summary.projectSlug
                        && ($0.runtime == .cloud) == summaryIsCloud
                        && (summaryIsCloud
                            || summary.originInstanceUuid == nil
                            || $0.originInstanceUuid == summary.originInstanceUuid)
                })
                ?? projects.first(where: { $0.name == summary.projectSlug && ($0.runtime == .cloud) == summaryIsCloud })
                ?? projects.first(where: { $0.name == summary.projectSlug })
        }
        return selectedProject
    }

    public var isOpenConversationInCloud: Bool {
        if let draft = openDraft {
            return draft.isCloud
        }
        if let summary = activeSummary {
            return isSummaryCloudRuntime(summary)
        }
        return isActiveSessionCloud
    }

    public var isOpenConversationHostOnline: Bool {
        if isOpenConversationInCloud {
            guard hasPairedBackend else { return true }
            guard isDeviceNetworkReachable else { return false }
            if activeHost.channel == .cloudRelay {
                return isCloudOnline && !isCloudReauthRequired
            }
            return isLiveBackendConnected && activeHost.isOnline
        }
        if !hasPairedBackend { return true }
        let targetUuid = openDraft?.originInstanceUuid
            ?? activeSummary?.originInstanceUuid
            ?? openConversationProject?.originInstanceUuid
        let hostTitle = openDraft?.originHostName
            ?? activeSummary?.originHostName
            ?? openConversationProject?.hostName
            ?? activeHost.hostname
        return isLocalHostOnline(
            instanceId: targetUuid,
            hostname: hostTitle
        )
    }

    /// Unified offline/connecting presentation for the open conversation, matching `CascadeChatViewController`
    /// and Android `chatOfflinePresentationForSummary`.
    public var openConversationOfflinePresentation: ChatOfflinePresentation {
        ChatOfflinePresentation.evaluate(
            isVerificationMode: isVerificationMode,
            hasPairedBackend: hasPairedBackend,
            isDeviceNetworkReachable: isDeviceNetworkReachable,
            isCloudConversation: isOpenConversationInCloud,
            isCloudRelayChannel: activeHost.channel == .cloudRelay,
            isActiveSessionHostOnline: isOpenConversationHostOnline,
            isBackendConnecting: isConnectingToBackend || connectionLifecyclePhase == .connecting,
            needsGoogleSignIn: needsGoogleSignIn
        )
    }

    /// For a sheet with a list: nothing new can come, so it says so.
    public var isOpenConversationOffline: Bool {
        openConversationOfflinePresentation.isOfflineShown
    }

    /// Whether anybody can be asked for the older messages of a conversation. Only for the open one is it known where it runs.
    public func canAskForEarlierMessages(of cascadeId: String) -> Bool {
        isDeviceNetworkReachable && !isNetworkingSuspended && !(cascadeId == activeCascadeId && isOpenConversationOffline)
    }

    /// `step` as its conversation has it now, for a page that stays open while it changes. After an undo another one may
    /// have its number: then it stays as it was opened.
    public func currentStep(of step: CascadeStep) -> CascadeStep {
        let conversation = currentCascadeId(for: step.cascadeId.isEmpty ? activeCascadeId : step.cascadeId)
        return stepsByCascadeId[conversation]?.last {
            $0.stepIndex == step.stepIndex && $0.type == step.type
                && $0.mcpToolCall?.toolName == step.mcpToolCall?.toolName
        } ?? step
    }

    /// What a sentence calls the computer of the open conversation. The one in the cloud is called Cloud.
    public func openConversationComputerName(_ language: AppLanguage) -> String {
        if isOpenConversationInCloud { return PocketIonWords.cloud(language) }
        return resolvedHostName(
            forInstanceUuid: activeSummary?.originInstanceUuid,
            fallback: activeSummary?.originHostName
        )
    }

    /// The Google sign-in has run out: over the relay no computer can be asked before the next one.
    public var needsGoogleSignIn: Bool {
        hasPairedBackend && isCloudReauthRequired && activeHost.channel == .cloudRelay
    }

    /// What a list says when there is nobody to ask. Nil without a paired computer: then nothing went wrong.
    public var failureWithoutClient: SheetListFailure? {
        guard hasPairedBackend else { return nil }
        return needsGoogleSignIn
            ? SheetListFailure(kind: .signIn, isHostRefusal: false)
            : SheetListFailure(kind: .noAnswer)
    }

    /// Why the artifacts of the open conversation aren't there, or aren't new.
    ///
    /// The changed files come with another request. Without a row its failure counts too: "No artifacts yet" would be a
    /// guess.
    public func artifactsSheetFailure(hasRows: Bool) -> SheetListFailure? {
        if needsGoogleSignIn { return failureWithoutClient }
        return artifactsLoadFailure ?? (hasRows ? nil : turnDiffLoadFailure?.listFailure)
    }
}
