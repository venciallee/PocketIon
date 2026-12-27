import Foundation

/// What the store knows has happened, for `onFeel`. What a finger does is played where the finger is.
extension AntigravitySessionStore {
    /// A run stops at the request it waits for, so it is near the end. This is asked for every streamed frame.
    private static let newestSteps = 100

    internal func feel(_ what: PocketIonFeel) {
        guard isAppInForeground else { return }
        onFeel?(what)
    }

    /// Plays the end of an act in a conversation, as long as that one is still open. Without its computer it was no try.
    internal func feelEnd(in cascadeId: String, worked: Bool, since start: TimeInterval) {
        guard isActivelyViewingCascadeInForeground(cascadeId),
              worked || isSummaryHostOnline(routingSummary(for: cascadeId)) else { return }
        feelEnd(worked: worked, since: start)
    }

    private func feelEnd(worked: Bool, since start: TimeInterval) {
        if let what = PocketIonFeel.end(worked: worked, waited: waitClock.now() - start) { feel(what) }
    }

    /// Plays `worked` for an act that no toast ends in the place of a ring, if it took long enough.
    internal func feelWorked(since start: TimeInterval) { feelEnd(worked: true, since: start) }

    /// Plays `failed` for what a computer, or the Cloud, didn't do, where a line on the page says so.
    /// - Parameter instanceId: the one that was asked, `nil` for the connected one
    internal func feelRefused(by instanceId: String?) {
        if isComputerThere(instanceId) { feel(.failed) }
    }

    /// Makes a connection somebody asked for, with a code, a link or a sign-in, and plays its end.
    /// - Parameter asksToSignIn: the page opens the sign-in when that is what is missing, so that isn't a failure
    public func feelConnecting(asksToSignIn: Bool = false, _ connect: @MainActor () async -> Bool) async -> Bool {
        let start = waitClock.now()
        let isConnected = await connect()
        let goesOnWithSignIn = asksToSignIn && CloudRelaySignInUXPolicy.shouldAutoPresentSignInAfterDirectRetryFailure(
            statusText: connectionStatusText,
            errorText: connectionErrorText
        )
        let hasFailed = connectionErrorText != nil && isDeviceNetworkReachable && !goesOnWithSignIn
        if isConnected || hasFailed { feelEnd(worked: isConnected, since: start) }
        return isConnected
    }

    /// Plays `failed` when a message in the open conversation gets its line with Retry: once for each message, however
    /// often it is tried. What failed elsewhere, or before the app was opened, is only seen.
    internal func feelFailedMessages(before: [String: FailedSendSnapshot]) {
        for (cascadeId, failed) in lastFailedSendByCascadeId where before[cascadeId] != failed {
            let message = failed.clientMessageId ?? "\(cascadeId)|\(failed.stepIndex)|\(failed.message)"
            guard feltFailedMessages.insert(message).inserted,
                  failed.failedAt >= createdAt,
                  isActivelyViewingCascadeInForeground(cascadeId) else { continue }
            feel(.failed)
        }
    }

    /// Plays `needsYou` when the run in the open conversation stops and asks. Not for what was already asked when the
    /// conversation was opened, and not for a second request beside the first.
    /// - Parameter isFirstRead: nothing of the conversation was here before
    internal func feelNewRequest(before: [CascadeStep], after: [CascadeStep], isFirstRead: Bool = false) {
        guard isActivelyViewingCascadeInForeground(activeCascadeId),
              let asked = after.suffix(Self.newestSteps).last(where: \.isWaitingForUser) else { return }
        let wasAskedBefore = conversationsKnownToAsk.remove(activeCascadeId) != nil
        guard !before.suffix(Self.newestSteps).contains(where: \.isWaitingForUser) else { return }
        let isNew = feltRequests.insert(Self.approvalStateKey(cascadeId: activeCascadeId, step: asked)).inserted
        guard isNew,
              !wasAskedBefore,
              !isFirstRead,
              !isVerificationMode,
              !isLoadingSteps,
              !isSyncingLatestSteps else { return }
        feel(.needsYou)
    }

    /// A conversation is opened. What it asks already isn't new, also when the steps that are here don't show it yet.
    internal func noteRequestOnOpening(_ cascadeId: String) {
        let steps = (stepsByCascadeId[cascadeId] ?? []).suffix(Self.newestSteps)
        if let asked = steps.last(where: \.isWaitingForUser) {
            conversationsKnownToAsk.remove(cascadeId)
            feltRequests.insert(Self.approvalStateKey(cascadeId: cascadeId, step: asked))
        } else if let summary = routingSummary(for: cascadeId), Self.asks(summary) {
            conversationsKnownToAsk.insert(cascadeId)
        }
    }

    /// Plays `needsYou` for a conversation that isn't open. With notifications on, the notification does it.
    internal func feelRequestsElsewhere(_ transitions: [(previous: CascadeSummary?, updated: CascadeSummary)]) {
        let elsewhere = transitions.filter { !isActivelyViewingCascadeInForeground($0.updated.cascadeId) }
        let hasNew = elsewhere.contains { item in
            guard let previous = item.previous, !item.updated.isArchived else { return false }
            return Self.asks(item.updated) && !Self.asks(previous) && !wasRequestFelt(in: item.updated.cascadeId)
        }
        for item in transitions where !Self.asks(item.updated) { conversationsKnownToAsk.remove(item.updated.cascadeId) }
        for item in elsewhere where Self.asks(item.updated) { conversationsKnownToAsk.insert(item.updated.cascadeId) }
        if hasNew, !appearancePreferences.notificationsEnabled { feel(.needsYou) }
    }

    private static func asks(_ summary: CascadeSummary) -> Bool {
        summary.status == .waiting || summary.status == .blocked
    }

    /// The list can learn of a request after the conversation showed it and was left.
    private func wasRequestFelt(in cascadeId: String) -> Bool {
        guard let asked = stepsByCascadeId[cascadeId]?.suffix(Self.newestSteps).last(where: \.isWaitingForUser) else {
            return false
        }
        return feltRequests.contains(Self.approvalStateKey(cascadeId: cascadeId, step: asked))
    }

    /// How a toast ends an act: `failed` for a try that didn't work, `worked` for what takes the place of its own ring.
    internal func feelOfToast(_ feedback: ActionFeedback, replacing shown: ActionFeedback?) -> PocketIonFeel? {
        switch feedback.tone {
        case .error: return !isLastFailureFelt && isThere(feedback.needs) ? .failed : nil
        case .success: return shown?.tone == .progress && shown?.kind == feedback.kind ? .worked : nil
        case .neutral, .progress: return nil
        }
    }

    private func isThere(_ need: ActionFeedbackNeed) -> Bool {
        switch need {
        case .nothing: return true
        case .network: return isVerificationMode || isDeviceNetworkReachable
        case .computer: return isComputerThere()
        }
    }

    /// Plays the toast, once. It is felt when it is seen: under a sheet it waits. A sheet that says the same in a line of
    /// its own calls this when that line appears.
    public func feelToastNow() {
        guard let what = unfeltToast else { return }
        unfeltToast = nil
        if what == .failed { isLastFailureFelt = true }
        feel(what)
    }
}
