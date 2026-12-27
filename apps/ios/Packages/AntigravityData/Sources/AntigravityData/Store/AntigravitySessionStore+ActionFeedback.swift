import Foundation

extension AntigravitySessionStore {

    /// Posts a transient app-level result toast. Always replaces any currently visible toast
    /// so at most one toast is on screen at a time.
    public func postActionFeedback(
        _ feedback: ActionFeedback,
        onAction: (@MainActor () -> Void)? = nil
    ) {
        // What worked is on the page as well. Only its toast says that something failed, so that one keeps its turn.
        for id in waitingToasts.filter({ $0.value.tone != .error }).keys { cancelWaitingToast(id: id) }
        // A ring that was seen stays for `Wait.hold` before what came of it takes its place.
        let left = LoadingPhase.hold(shown: actionFeedbackRingShownAt.map { waitClock.now() - $0 })
        guard feedback.tone != .progress, waitingToasts.isEmpty, left > 0 else {
            return showActionFeedback(feedback, onAction: onAction)
        }
        waitingToasts[feedback.id] = (feedback.tone, Task { @MainActor [weak self] in
            await self?.waitClock.sleep(left)
            guard !Task.isCancelled, let self else { return }
            self.waitingToasts[feedback.id] = nil
            self.showActionFeedback(feedback, onAction: onAction)
        })
    }

    private func cancelWaitingToast(id: String) {
        waitingToasts.removeValue(forKey: id)?.task.cancel()
    }

    private func showActionFeedback(_ feedback: ActionFeedback, onAction: (@MainActor () -> Void)?) {
        if feedback.tone == .error, !PocketIonFeel.isTryingAgain { isLastFailureFelt = false }
        unfeltToast = feelOfToast(feedback, replacing: currentActionFeedback)
        if let isToastCovered { isActionFeedbackHeld = isToastCovered() }
        currentActionFeedback = feedback
        actionFeedbackActionHandler = onAction
        actionFeedbackRingShownAt = feedback.tone == .progress ? waitClock.now() : nil
        restartActionFeedbackTimer()
        if !isActionFeedbackHeld { feelToastNow() }
    }

    /// VoiceOver. While it is on, a toast with a button stays until it is closed.
    public func setScreenReaderOn(_ isOn: Bool) {
        guard isScreenReaderOn != isOn else { return }
        isScreenReaderOn = isOn
        restartActionFeedbackTimer()
    }

    /// A sheet covers the toast: it waits, and has its whole time once the sheet is closed.
    public func setActionFeedbackHeld(_ isHeld: Bool) {
        guard isActionFeedbackHeld != isHeld else { return }
        isActionFeedbackHeld = isHeld
        restartActionFeedbackTimer()
        if !isHeld { feelToastNow() }
    }

    private func restartActionFeedbackTimer() {
        actionFeedbackDismissTask?.cancel()
        actionFeedbackDismissTask = nil
        guard let feedback = currentActionFeedback,
              actionFeedbackAutoDismissEnabled,
              !isActionFeedbackHeld,
              let dismissMs = feedback.dismissAfterMilliseconds(isScreenReaderOn: isScreenReaderOn) else {
            return
        }
        actionFeedbackDismissTask = Task { @MainActor [weak self] in
            await self?.waitClock.sleep(TimeInterval(dismissMs) / 1000)
            guard !Task.isCancelled else { return }
            self?.dismissActionFeedback(id: feedback.id)
        }
    }

    internal func noticeFeedbackId(_ revision: UInt64) -> String { "notice-\(revision)" }

    /// - Parameter id: also of a toast that still waits. Without one, the toast that is shown.
    public func dismissActionFeedback(id: String? = nil) {
        if let id { cancelWaitingToast(id: id) }
        let closedId = currentActionFeedback?.id
        if let id, closedId != id {
            return
        }
        actionFeedbackRingShownAt = nil
        unfeltToast = nil
        actionFeedbackDismissTask?.cancel()
        actionFeedbackDismissTask = nil
        currentActionFeedback = nil
        actionFeedbackActionHandler = nil
        if compatibilityNoticeText != nil, closedId == noticeFeedbackId(compatibilityNoticeRevision) {
            compatibilityNoticeText = nil
        }
    }

    public func invokeCurrentActionFeedbackAction() {
        guard let handler = actionFeedbackActionHandler else { return dismissActionFeedback() }
        let isRetry = currentActionFeedback?.tone == .error
        dismissActionFeedback()
        if isRetry { PocketIonFeel.tryingAgain(handler) } else { handler() }
    }

    public func notifyConversationIdCopied(_ cascadeId: String) {
        guard !cascadeId.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        postActionFeedback(.idCopied())
    }

    internal func schedulePendingActionFeedback(
        operationKey: String,
        feedback: ActionFeedback
    ) {
        cancelPendingActionFeedback(operationKey: operationKey)
        let delay = TimeInterval(actionFeedbackPendingDelayNanoseconds) / 1_000_000_000
        pendingActionFeedbackTasks[operationKey] = Task { @MainActor [weak self] in
            await self?.waitClock.sleep(delay)
            guard !Task.isCancelled, let self else { return }
            self.pendingActionFeedbackTasks.removeValue(forKey: operationKey)
            self.postActionFeedback(feedback)
        }
    }

    internal func cancelPendingActionFeedback(operationKey: String) {
        pendingActionFeedbackTasks.removeValue(forKey: operationKey)?.cancel()
    }

    /// - Parameter namesTheAnswer: says that the computer didn't answer, or answered with an error, instead of only
    ///   "Try again".
    internal func resolveActionFailureReason(
        _ error: Error?,
        namesTheAnswer: Bool = false
    ) -> (en: String, zh: String) {
        resolveActionFailureReason(error, namesTheAnswer: namesTheAnswer, computer: activeHost.hostname)
    }

    /// - Parameter computer: the one that was asked, `nil` when that isn't certain.
    internal func resolveActionFailureReason(
        _ error: Error?,
        namesTheAnswer: Bool,
        computer: String?
    ) -> (en: String, zh: String) {
        // It may have worked, so the sentence says to look first.
        if namesTheAnswer, let error, PocketIonComputerFailureWords.isUnconfirmedWrite(error) {
            return (
                PocketIonComputerFailureWords.sentence(error, computer: computer, language: .english),
                PocketIonComputerFailureWords.sentence(error, computer: computer, language: .zhHans)
            )
        }
        let hostName = computer?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        // Whether another computer is there isn't known here.
        let isKnownOffline = !activeHost.isOnline
            && PocketIonComputerWords.name(computer) == PocketIonComputerWords.name(activeHost.hostname)
        let failure = error.flatMap { SheetListFailure.from($0, channel: activeHost.channel) }
        // A rejected sign-in makes the computer look offline too, and signing in again is what helps.
        if let failure, failure.kind == .signIn { return Self.reasons(of: failure, hostName: hostName) }
        let isOfflineError: Bool = {
            guard let error else { return isKnownOffline }
            if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
                return true
            }
            if isKnownOffline {
                return true
            }
            let lower = error.localizedDescription.lowercased()
            return lower.contains("offline")
                || lower.contains("not connected")
                || lower.contains("connection refused")
                || lower.contains("network connection was lost")
                || lower.contains("timed out")
        }()
        let isUnimplemented = error.map { ProtocolCompatibilityEngine.isMethodUnimplementedError($0) } ?? false
        return ActionFeedback.resolveFailureReason(
            hostName: hostName.isEmpty ? nil : hostName,
            isHostOffline: isOfflineError,
            isMethodUnimplemented: isUnimplemented,
            otherwise: failure.flatMap { namesTheAnswer ? Self.reasons(of: $0, hostName: hostName) : nil }
                ?? ActionFeedback.tryAgain
        )
    }

    private static func reasons(of failure: SheetListFailure, hostName: String) -> (en: String, zh: String) {
        // The whole sentence is too long for a toast.
        if failure.kind == .signIn, !failure.isHostRefusal { return HostRemovalFailure.signInExpired.reason }
        return (
            failure.message(computer: hostName, language: .english),
            failure.message(computer: hostName, language: .zhHans)
        )
    }
}
