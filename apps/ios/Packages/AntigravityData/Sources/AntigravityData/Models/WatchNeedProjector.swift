import Foundation

/// What a conversation waits for, for its first line on the Watch.
enum WatchNeedProjector {
    struct Waiting {
        let need: WatchNeed
        let question: WatchQuestion?
    }

    /// `step` is the one that waits, `nil` when the iPhone only knows that something does.
    static func waiting(on step: CascadeStep?, summary: CascadeSummary, subagentSteps: [CascadeStep]) -> Waiting {
        guard let step else { return Waiting(need: WatchNeed(kind: .approval), question: nil) }
        let since = PocketIonTime.isKnown(step.createdAt) ? step.createdAt : nil
        if let question = question(in: step, since: since) {
            let count = question.questionCount > 1 ? question.questionCount : nil
            return Waiting(need: WatchNeed(kind: .question, count: count, since: since), question: question)
        }
        if isOnlyForComputer(step) {
            return Waiting(need: WatchNeed(kind: .onComputer, since: since), question: nil)
        }
        if step.isSubagentWaitingStep {
            let count = max(1, summary.blockedSubagentCount, subagentSteps.filter(\.isWaitingForUser).count)
            return Waiting(need: WatchNeed(kind: .subagents, count: count, since: since), question: nil)
        }
        return Waiting(need: WatchNeed(kind: step.asksOnlyForReview ? .plan : .approval, since: since), question: nil)
    }

    static func isQuestion(_ step: CascadeStep?) -> Bool {
        let kind = step?.effectiveRequestedInteraction?.kind
        return kind == .askQuestion || kind == .elicitation
    }

    /// The same request `submitApprovalDecision` refuses: a newer computer asked in a way nobody here can answer.
    private static func isOnlyForComputer(_ step: CascadeStep) -> Bool {
        guard let request = step.effectiveRequestedInteraction, request.isUnrecognizedWireMember else { return false }
        return request.rawMemberKey?.isEmpty != false
    }

    private static func question(in step: CascadeStep, since: Date?) -> WatchQuestion? {
        guard isQuestion(step) else { return nil }
        let asked = step.effectiveRequestedInteraction?.askQuestion
        let text = [asked?.question, step.effectiveRequestedInteraction?.rawSummary]
            .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
            .first { !$0.isEmpty }
        return WatchQuestion(
            requestId: ApprovalRequestReference(step: step).encoded,
            stepIndex: step.stepIndex,
            text: text ?? "",
            options: QuestionOptionText.recommendedFirst(asked?.options ?? []).map {
                WatchQuestionOption(
                    answer: $0.raw, title: $0.title, subtitle: $0.subtitle, isRecommended: $0.isRecommended
                )
            },
            isMultiSelect: asked?.isMultiSelect ?? false,
            questionCount: asked?.questionCount ?? 1,
            askedAt: since
        )
    }
}
