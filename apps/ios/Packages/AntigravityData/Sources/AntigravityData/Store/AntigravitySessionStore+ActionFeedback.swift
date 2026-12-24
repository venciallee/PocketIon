import Foundation

extension AntigravitySessionStore {

    /// Posts a transient app-level result toast. Always replaces any currently visible toast
    /// so at most one toast is on screen at a time.
    public func postActionFeedback(
        _ feedback: ActionFeedback,
        onAction: (@MainActor () -> Void)? = nil
    ) {
        currentActionFeedback = feedback
        actionFeedbackActionHandler = onAction
        restartActionFeedbackTimer()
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
            try? await Task.sleep(nanoseconds: dismissMs * 1_000_000)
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
        let delayNs = actionFeedbackPendingDelayNanoseconds
        pendingActionFeedbackTasks[operationKey] = Task { @MainActor [weak self] in
            if delayNs > 0 {
                try? await Task.sleep(nanoseconds: delayNs)
            }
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
    /// shows "Syncing…" immediately, clears silently if new messages arrive, or posts "Up to date"
    /// when nothing new arrived.
    public func syncLatestMessagesWithFeedback(_ cascadeId: String) async {
        guard !cascadeId.isEmpty else { return }
        let beforeSteps = stepsByCascadeId[cascadeId] ?? []
        let beforeCount = beforeSteps.count
        let beforeLastIndex = beforeSteps.last?.stepIndex ?? -1
        let syncingFeedback = ActionFeedback.syncing()
        postActionFeedback(syncingFeedback)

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

        await refreshStepsForCascade(cascadeId)
        guard !Task.isCancelled else { return }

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
            dismissActionFeedback(id: syncingFeedback.id)
        } else {
            postActionFeedback(.upToDate())
        }
    }
}
