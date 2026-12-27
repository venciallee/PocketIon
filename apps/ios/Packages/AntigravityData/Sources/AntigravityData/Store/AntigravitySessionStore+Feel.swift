import Foundation

/// What the store knows has happened, for `onFeel`. What a finger does is played where the finger is.
extension AntigravitySessionStore {
    /// A run stops at the request it waits for, so it is near the end. This is asked for every streamed frame.
    private static let newestSteps = 100

    internal func feel(_ what: PocketIonFeel) {
        guard isAppInForeground else { return }
        onFeel?(what)
    }

    /// Plays the end of an act in a conversation, as long as that one is still open.
    internal func feelEnd(in cascadeId: String, worked: Bool, since start: TimeInterval) {
        guard isActivelyViewingCascadeInForeground(cascadeId),
              let what = PocketIonFeel.end(worked: worked, waited: waitClock.now() - start) else { return }
        feel(what)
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
    internal func feelNewRequest(before: [CascadeStep], after: [CascadeStep]) {
        guard let asked = after.suffix(Self.newestSteps).last(where: \.isWaitingForUser),
              !before.suffix(Self.newestSteps).contains(where: \.isWaitingForUser) else { return }
        let isNew = feltRequests.insert(Self.approvalStateKey(cascadeId: activeCascadeId, step: asked)).inserted
        guard isNew,
              !isVerificationMode,
              !isLoadingSteps,
              !isSyncingLatestSteps,
              isActivelyViewingCascadeInForeground(activeCascadeId) else { return }
        feel(.needsYou)
    }

    /// Plays `needsYou` for a conversation that isn't open. With notifications on, the notification does it.
    internal func feelRequestsElsewhere(_ transitions: [(previous: CascadeSummary?, updated: CascadeSummary)]) {
        guard !appearancePreferences.notificationsEnabled else { return }
        let asks: (CascadeSummary) -> Bool = { $0.status == .waiting || $0.status == .blocked }
        let hasNew = transitions.contains { item in
            guard let previous = item.previous, !item.updated.isArchived else { return false }
            return asks(item.updated) && !asks(previous)
                && !isActivelyViewingCascadeInForeground(item.updated.cascadeId)
        }
        if hasNew { feel(.needsYou) }
    }

    /// How a toast ends an act: `failed` for the one with Retry, `worked` for the one that takes the place of a ring.
    /// Nothing while the computer isn't there: then the toast only says why it can't work now.
    internal func feelOfToast(_ feedback: ActionFeedback, replacing shown: ActionFeedback?) -> PocketIonFeel? {
        switch feedback.tone {
        case .error: return activeHost.isOnline || !feedback.kind.needsComputer ? .failed : nil
        case .success: return shown?.tone == .progress ? .worked : nil
        case .neutral, .progress: return nil
        }
    }

    /// Plays the toast, once. It is felt when it is seen: under a sheet it waits. A sheet that says the same in a line of
    /// its own calls this when that line appears.
    public func feelToastNow() {
        guard let what = unfeltToast else { return }
        unfeltToast = nil
        feel(what)
    }
}

private extension ActionFeedbackKind {
    var needsComputer: Bool {
        switch self {
        case .pin, .unpin, .archive, .unarchive, .markRead, .sync, .notice: return true
        default: return false
        }
    }
}
