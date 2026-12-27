import AntigravityData
import Foundation

// Allow and Deny for one request. Neither ever waits in a queue: late, it could answer something else.
extension WatchAppStore {
    /// Samples only: how long the iPhone takes to answer, in seconds.
    static let sampleAnswerDelayArgument = "--watch-answer-delay"

    /// `W08` Hold to allow: needs `approval.canAllowOnWatch`, the whole way to the computer and an unlocked Watch on the
    /// wrist. Then you are back where you came from (`navigationPath` stays).
    /// - Returns: whether the iPhone has allowed it. If not, it has already been said why.
    func approveCommand(_ approval: WatchPendingApproval) async -> Bool {
        guard approval.canAllowOnWatch else { return tell(PocketIonWords.approveOnIPhone(language)) }
        guard !isAuthorizingApproval, isWayOpen(for: approval) else { return false }
        isAuthorizingApproval = true
        guard await wristAuthorizer.verifyUnlockedOnWrist(reason: approval.question(language)) else {
            isAuthorizingApproval = false
            return refuse(PocketIonWords.unlockWatch(language))
        }
        let answer = await sendDecision(WatchRemoteCommand(
            kind: .approveCommand,
            cascadeId: approval.cascadeId,
            stepIndex: approval.stepIndex,
            approvalRequestId: approval.requestId,
            approvalScope: .once,
            confirmedByVoice: false,
            wristVerified: true
        ), about: approval)
        guard answer.isAccepted else { return false }

        snapshot = snapshot.answering(approval) { session in
            session.status = .running
            session.currentStepIndex = min(session.totalSteps, approval.stepIndex + 1)
            session.statusSubtitle = "Step \(session.currentStepIndex) of \(session.totalSteps)"
        }
        close(approval)
        WatchHaptics.success()
        finishDecision(PocketIonWords.allowed(language))
        return true
    }

    /// - Returns: whether the iPhone has denied it. If not, it has already been said why.
    func denyCommand(_ approval: WatchPendingApproval) async -> Bool {
        guard !isAuthorizingApproval, isWayOpen(for: approval) else { return false }
        isAuthorizingApproval = true
        let answer = await sendDecision(WatchRemoteCommand(
            kind: .denyCommand,
            cascadeId: approval.cascadeId,
            stepIndex: approval.stepIndex,
            approvalRequestId: approval.requestId
        ), about: approval)
        guard answer.isAccepted else { return false }

        snapshot = snapshot.answering(approval) { session in
            session.status = .idle
            session.statusSubtitle = "Denied"
        }
        // To the conversation, to say what to do instead. Who has gone elsewhere meanwhile stays there.
        if answer.wasInSight, navigationPath.last != .chat(cascadeId: approval.cascadeId) {
            navigationPath = [.chat(cascadeId: approval.cascadeId)]
        }
        close(approval)
        finishDecision(PocketIonWords.denied(language))
        return true
    }

    private func isWayOpen(for approval: WatchPendingApproval) -> Bool {
        let link = linkState(for: approval)
        guard !isVerificationMode, link.isBlockedForApproval else { return true }
        return tell(link.blockedWords(language) ?? PocketIonWords.needsIPhoneToApprove(language))
    }

    private func sendDecision(
        _ command: WatchRemoteCommand,
        about approval: WatchPendingApproval
    ) async -> (isAccepted: Bool, wasInSight: Bool) {
        if isVerificationMode, let delay = Self.launchArgument(Self.sampleAnswerDelayArgument).flatMap(Double.init) {
            try? await Task.sleep(for: .seconds(delay))
        }
        let ack = await sendLiveCommandWithReply(command)
        isAuthorizingApproval = false
        // The snapshot below already closes the page of a request that is answered.
        let wasInSight = activeApprovalSheet?.isSameRequest(as: approval) == true
        if let updated = ack.updatedSnapshot { applyReceivedSnapshot(updated) }
        if !ack.accepted { _ = refuse(ack.reason ?? PocketIonWords.notSent(language)) }
        return (ack.accepted, wasInSight)
    }

    /// It was tried and failed.
    private func refuse(_ words: String) -> Bool {
        WatchHaptics.failure()
        return tell(words)
    }

    /// It can't work now, and nothing was tried. The words are enough.
    private func tell(_ words: String) -> Bool {
        showToast(words)
        return false
    }

    private func close(_ approval: WatchPendingApproval) {
        if activeApprovalSheet?.isSameRequest(as: approval) == true { activeApprovalSheet = nil }
    }

    /// Allowed · 2 more waiting
    private func finishDecision(_ word: String) {
        let waiting = snapshot.sessions.filter { $0.status == .waitingApproval }.count
        persistCachedSnapshot()
        showToast(waiting > 0 ? "\(word) · \(PocketIonWords.moreWaiting(waiting, language))" : word)
        say(word)
    }
}
