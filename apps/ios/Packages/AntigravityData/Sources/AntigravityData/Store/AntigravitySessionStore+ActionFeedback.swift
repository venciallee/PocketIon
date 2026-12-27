import Foundation

extension AntigravitySessionStore {

    /// Posts a transient app-level result toast. Always replaces any currently visible toast
    /// so at most one toast is on screen at a time.
    public func postActionFeedback(
        _ feedback: ActionFeedback,
        onAction: (@MainActor () -> Void)? = nil
    ) {
        actionFeedbackHoldTask?.cancel()
        actionFeedbackHoldTask = nil
        guard feedback.tone != .progress else { return showActionFeedback(feedback, onAction: onAction) }
        afterActionFeedbackRing { [weak self] in self?.showActionFeedback(feedback, onAction: onAction) }
    }

    private func showActionFeedback(_ feedback: ActionFeedback, onAction: (@MainActor () -> Void)?) {
        unfeltToast = feelOfToast(feedback, replacing: currentActionFeedback)
        if let isToastCovered { isActionFeedbackHeld = isToastCovered() }
        currentActionFeedback = feedback
        actionFeedbackActionHandler = onAction
        actionFeedbackRingShownAt = feedback.tone == .progress ? waitClock.now() : nil
        restartActionFeedbackTimer()
        if !isActionFeedbackHeld { feelToastNow() }
    }

    /// A ring that was seen stays for `Wait.hold` before what came of it takes its place. Without one, at once.
    private func afterActionFeedbackRing(_ next: @escaping @MainActor () -> Void) {
        let left = LoadingPhase.hold(shown: actionFeedbackRingShownAt.map { waitClock.now() - $0 })
        guard left > 0 else { return next() }
        actionFeedbackHoldTask = Task { @MainActor [weak self] in
            await self?.waitClock.sleep(left)
            guard !Task.isCancelled else { return }
            next()
        }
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

    public func dismissActionFeedback(id: String? = nil) {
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
        let handler = actionFeedbackActionHandler
        dismissActionFeedback()
        handler?()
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

    /// Runs "Sync latest messages" from the conversation menu with unified toast feedback:
    /// shows "Syncing…" once that takes a moment, clears it if new messages arrive, or posts "Up to date"
    /// when nothing new arrived.
    public func syncLatestMessagesWithFeedback(_ cascadeId: String) async {
        guard !cascadeId.isEmpty else { return }
        let beforeSteps = stepsByCascadeId[cascadeId] ?? []
        let beforeCount = beforeSteps.count
        let beforeLastIndex = beforeSteps.last?.stepIndex ?? -1
        let operationKey = "sync:\(cascadeId)"

        if !isVerificationMode && (hasPairedBackend || isLiveBackendConnected) && !activeHost.isOnline && rpcClient == nil {
            let reason = resolveActionFailureReason(nil)
            postActionFeedback(
                .failedSync(reasonEn: reason.en, reasonZh: reason.zh),
                onAction: { [weak self] in
                    guard let self else { return }
                    Task { @MainActor in
                        await self.syncLatestMessagesWithFeedback(cascadeId)
                    }
                }
            )
            return
        }

        let syncingFeedback = ActionFeedback.syncing()
        schedulePendingActionFeedback(operationKey: operationKey, feedback: syncingFeedback)
        await refreshStepsForCascade(cascadeId)
        cancelPendingActionFeedback(operationKey: operationKey)
        guard !Task.isCancelled else { return dismissActionFeedback(id: syncingFeedback.id) }

        if let errorText = stepLoadErrorText, !errorText.isEmpty {
            let reason = resolveActionFailureReason(nil)
            postActionFeedback(
                .failedSync(reasonEn: reason.en, reasonZh: reason.zh),
                onAction: { [weak self] in
                    guard let self else { return }
                    Task { @MainActor in
                        await self.syncLatestMessagesWithFeedback(cascadeId)
                    }
                }
            )
            return
        }

        let afterSteps = stepsByCascadeId[cascadeId] ?? []
        let afterCount = afterSteps.count
        let afterLastIndex = afterSteps.last?.stepIndex ?? -1
        if afterCount > beforeCount || afterLastIndex > beforeLastIndex {
            guard currentActionFeedback?.id == syncingFeedback.id else { return }
            afterActionFeedbackRing { [weak self] in
                self?.dismissActionFeedback(id: syncingFeedback.id)
                self?.feel(.worked)
            }
        } else {
            postActionFeedback(.upToDate())
        }
    }
}
