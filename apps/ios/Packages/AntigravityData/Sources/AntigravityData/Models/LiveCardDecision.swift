import Foundation

/// A tap on Allow, Deny or Stop on a live card, from the tap until its outcome has been shown.
///
/// The card is rebuilt from the queue every few seconds, also while the answer is on its way. With this
/// record each rebuild can keep the text about the tap instead of bringing back the plain card.
public struct LiveCardDecision: Sendable, Hashable {
    /// How long the failure text stays before the plain card comes back.
    public static let failureVisibleInterval: TimeInterval = 60
    /// How long "Allowed" or "Denied" stays.
    public static let confirmationVisibleInterval: TimeInterval = 4

    private enum Outcome: Sendable, Hashable {
        case sending
        case confirmed(at: Date)
        case failed(at: Date)
    }

    public let cascadeId: String
    public let action: AntigravityActivityAttributes.UserActionKind
    private let stepIndex: Int?
    private let requestId: String?
    private let outcome: Outcome

    public init(
        cascadeId: String,
        stepIndex: Int?,
        requestId: String?,
        action: AntigravityActivityAttributes.UserActionKind
    ) {
        self.init(cascadeId: cascadeId, stepIndex: stepIndex, requestId: requestId, action: action, outcome: .sending)
    }

    private init(
        cascadeId: String,
        stepIndex: Int?,
        requestId: String?,
        action: AntigravityActivityAttributes.UserActionKind,
        outcome: Outcome
    ) {
        self.cascadeId = cascadeId
        self.stepIndex = stepIndex
        self.requestId = requestId.flatMap { $0.isEmpty ? nil : $0 }
        self.action = action
        self.outcome = outcome
    }

    public var isSending: Bool { outcome == .sending }

    /// Whether a tap on a card with this request has to be ignored, because the same tap is still on its way.
    public func blocksTap(stepIndex: Int?, requestId: String?) -> Bool {
        isSending && !isAboutAnotherRequest(stepIndex: stepIndex, requestId: requestId)
    }

    /// Only for an answer that the computer has accepted.
    public func confirmed(at now: Date) -> LiveCardDecision { with(.confirmed(at: now)) }

    public func failed(at now: Date) -> LiveCardDecision { with(.failed(at: now)) }

    private func with(_ outcome: Outcome) -> LiveCardDecision {
        LiveCardDecision(
            cascadeId: cascadeId,
            stepIndex: stepIndex,
            requestId: requestId,
            action: action,
            outcome: outcome
        )
    }

    /// The card with this decision on it. A card that shows something else by now comes back unchanged.
    public func applied(
        to card: AntigravityActivityAttributes.ContentState,
        isChinese: Bool,
        now: Date
    ) -> AntigravityActivityAttributes.ContentState {
        guard card.focusCascadeId == cascadeId,
              !isAboutAnotherRequest(
                  stepIndex: card.pendingApprovalStepIndex,
                  requestId: card.pendingApprovalRequestId
              ) else { return card }
        var settled = card
        settled.processingAction = nil
        switch outcome {
        case .sending:
            // A refresh can say "running" while the reply is still on its way, so the phase does not matter here.
            return card.showingProgress(of: action)
        case .confirmed(let confirmedAt):
            // A card that waits again shows a new request, and that one has not been answered.
            guard card.phase != .waitingApproval || isKnownToBeAbout(card.pendingApprovalRequestId),
                  now.timeIntervalSince(confirmedAt) < Self.confirmationVisibleInterval else { return settled }
            return settled.showingConfirmation(of: action, isChinese: isChinese)
        case .failed(let failedAt):
            let isStillOpen = card.phase == (action == .stop ? .running : .waitingApproval)
            guard isStillOpen, now.timeIntervalSince(failedAt) < Self.failureVisibleInterval else { return settled }
            return settled.showingFailure(of: action, isChinese: isChinese)
        }
    }

    private func isKnownToBeAbout(_ shownRequestId: String?) -> Bool {
        guard let requestId, let shownRequestId else { return false }
        return ApprovalRequestReference.nameSameRequest(requestId, shownRequestId)
    }

    private func isAboutAnotherRequest(stepIndex shownStepIndex: Int?, requestId shownRequestId: String?) -> Bool {
        if requestId != nil, shownRequestId != nil {
            return !isKnownToBeAbout(shownRequestId)
        }
        if let stepIndex, let shownStepIndex {
            return stepIndex != shownStepIndex
        }
        return false
    }
}

/// How the last tap on Allow, Deny or Stop is going, in the words that every live surface shows.
public enum LiveCardTapStatus: Sendable, Hashable {
    case sending(String)
    case failed(String)
    case confirmed(String)
}

extension AntigravityActivityAttributes.ContentState {
    /// False from the tap until a new request arrives, or the answer failed: nothing is answered twice.
    public var canAnswerRequest: Bool {
        guard phase == .waitingApproval else { return false }
        switch tapStatus(isChinese: false) {
        case .sending, .confirmed: return false
        case .failed, nil: return true
        }
    }

    public func tapStatus(isChinese: Bool) -> LiveCardTapStatus? {
        if let processingAction {
            if processingAction == .next && !canRenderStaleForFocus {
                return nil
            }
            return .sending(processingAction.progressLabel(isChinese: isChinese))
        }
        if isJustAllowed == true {
            return .confirmed(AntigravityActivityAttributes.UserActionKind.approve.confirmationLabel(isChinese: isChinese))
        }
        guard isJustRead != true,
              let feedback = actionFeedback?.trimmingCharacters(in: .whitespacesAndNewlines),
              !feedback.isEmpty else {
            return nil
        }
        return actionFeedbackIsError == true ? .failed(feedback) : .confirmed(feedback)
    }

    /// What takes the place of the buttons on the lock screen. A failure keeps the buttons and shows next to them.
    public func tapStatusInsteadOfButtons(isChinese: Bool) -> LiveCardTapStatus? {
        guard let status = tapStatus(isChinese: isChinese) else { return nil }
        if case .failed = status { return nil }
        return status
    }

    /// The second line of a conversation on the grouped card: how the last tap on it is going, or its usual text.
    public func rowSubtitle(
        _ row: AntigravityActivityAttributes.AgentSummaryItem,
        isChinese: Bool
    ) -> String {
        guard row.id == focusCascadeId else { return row.subtitle }
        switch tapStatus(isChinese: isChinese) {
        case .sending(let label), .failed(let label), .confirmed(let label): return label
        case nil: return row.subtitle
        }
    }

    /// The word beside the mark on the small card (Smart Stack on the Watch). `isAnswer`: it answers a tap and is green,
    /// like the check elsewhere. Otherwise it has the colour of the state.
    public func smallCardBadge(isChinese: Bool, isStale: Bool) -> (word: String, isAnswer: Bool) {
        let language: AppLanguage = isChinese ? .zhHans : .english
        if isStale && canRenderStaleForFocus {
            return (PocketIonConversationState.notConnected.word(language) ?? "", false)
        }
        if isJustRead == true {
            return (AntigravityActivityAttributes.UserActionKind.markRead.confirmationLabel(isChinese: isChinese), true)
        }
        if isSyncingFocus {
            return (PocketIonWords.syncing(language), false)
        }
        if let processingAction, processingAction != .next {
            return (isChinese ? "发送中" : "Sending", false)
        }
        if isJustAllowed == true {
            return (AntigravityActivityAttributes.UserActionKind.approve.confirmationLabel(isChinese: isChinese), true)
        }
        switch phase {
        case .waitingApproval: return (PocketIonWords.needsYou(language), false)
        case .running: return (compactTrailingText(isChinese: isChinese) ?? phase.word(language), false)
        case .unread, .failed: return (phase.word(language), false)
        case .completed: return (phase.word(language), true)
        }
    }

    fileprivate func showingProgress(of action: AntigravityActivityAttributes.UserActionKind) -> Self {
        var next = self
        next.processingAction = action
        next.isJustAllowed = nil
        next.actionFeedback = nil
        next.actionFeedbackIsError = nil
        return next
    }

    fileprivate func showingConfirmation(
        of action: AntigravityActivityAttributes.UserActionKind,
        isChinese: Bool
    ) -> Self {
        var next = self
        next.processingAction = nil
        next.isJustAllowed = action == .approve
        next.actionFeedback = action == .approve ? nil : action.confirmationLabel(isChinese: isChinese)
        next.actionFeedbackIsError = false
        return next
    }

    /// Brings the buttons back and says that the tap did not work.
    fileprivate func showingFailure(
        of action: AntigravityActivityAttributes.UserActionKind,
        isChinese: Bool
    ) -> Self {
        var next = self
        next.processingAction = nil
        next.isJustAllowed = nil
        next.actionFeedback = action.failureLabel(isChinese: isChinese)
        next.actionFeedbackIsError = true
        return next
    }
}

extension AntigravityActivityAttributes.UserActionKind {
    /// Only for an answer that the computer has confirmed.
    public func confirmationLabel(isChinese: Bool) -> String {
        switch self {
        case .approve: return isChinese ? "已允许" : "Allowed"
        case .deny: return isChinese ? "已拒绝" : "Denied"
        case .stop: return isChinese ? "已停止" : "Stopped"
        case .markRead: return isChinese ? "已读" : "Read"
        case .next: return ""
        }
    }

    fileprivate func progressLabel(isChinese: Bool) -> String {
        let language: AppLanguage = isChinese ? .zhHans : .english
        switch self {
        case .approve: return isChinese ? "正在允许…" : "Allowing…"
        case .deny: return isChinese ? "正在拒绝…" : "Denying…"
        case .stop: return isChinese ? "正在停止…" : "Stopping…"
        case .markRead, .next: return PocketIonWords.syncing(language)
        }
    }

    fileprivate func failureLabel(isChinese: Bool) -> String {
        switch self {
        case .approve: return isChinese ? "无法批准 · 打开应用重试" : "Couldn’t approve · Open the app to retry"
        case .deny: return isChinese ? "无法拒绝 · 打开应用重试" : "Couldn’t deny · Open the app to retry"
        case .stop: return isChinese ? "无法停止 · 打开应用重试" : "Couldn’t stop · Open the app to retry"
        case .markRead, .next: return isChinese ? "无法同步 · 打开应用重试" : "Couldn’t sync · Open the app to retry"
        }
    }
}
