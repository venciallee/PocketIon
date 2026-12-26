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
        let shown = currentActionFeedback
        currentActionFeedback = feedback
        actionFeedbackActionHandler = onAction
        actionFeedbackRingShownAt = feedback.tone == .progress ? waitClock.now() : nil
        restartActionFeedbackTimer()
        feelToast(feedback, replacing: shown)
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

    private func restartActionFeedbackTimer() {
        actionFeedbackDismissTask?.cancel()
        actionFeedbackDismissTask = nil
        guard let feedback = currentActionFeedback,
              actionFeedbackAutoDismissEnabled,
              let dismissMs = feedback.dismissAfterMilliseconds(isScreenReaderOn: isScreenReaderOn) else {
            return
        }
        actionFeedbackDismissTask = Task { @MainActor [weak self] in
            await self?.waitClock.sleep(TimeInterval(dismissMs) / 1000)
            guard !Task.isCancelled else { return }
            self?.dismissActionFeedback(id: feedback.id)
        }
    }

    public func dismissActionFeedback(id: String? = nil) {
        if let id, currentActionFeedback?.id != id {
            return
        }
        actionFeedbackRingShownAt = nil
        actionFeedbackDismissTask?.cancel()
        actionFeedbackDismissTask = nil
        currentActionFeedback = nil
        actionFeedbackActionHandler = nil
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

    internal func resolveActionFailureReason(_ error: Error?) -> (en: String, zh: String) {
        let isOfflineError: Bool = {
            guard let error else { return !activeHost.isOnline }
            if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
                return true
            }
            if !activeHost.isOnline {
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
        let hostName = activeHost.hostname.trimmingCharacters(in: .whitespacesAndNewlines)
        return ActionFeedback.resolveFailureReason(
            hostName: hostName.isEmpty ? nil : hostName,
            isHostOffline: isOfflineError,
            isMethodUnimplemented: isUnimplemented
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
