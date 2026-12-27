import Foundation

/// What a conversation row says about itself in Search. Only what is going on gets a word: an idle conversation, a
/// finished one that was read, or a step count helps nobody find it, so those say nothing.
///
/// Parity-aligned with `shared/core-model/.../ConversationRowActivity.kt`.
public enum ConversationRowActivity: String, Sendable, Equatable, Hashable, CaseIterable {
    case sendFailed
    case retryingSend
    case needsApproval
    case failed
    case backgroundTask
    case running
    case newReply

    public func label(_ language: AppLanguage) -> String {
        switch self {
        case .sendFailed: return PocketIonWords.couldntSend(language)
        case .retryingSend: return PocketIonWords.sendingAgain(language)
        case .needsApproval: return PocketIonConversationState.needsYou.word(language) ?? ""
        case .failed: return PocketIonConversationState.failed.word(language) ?? ""
        case .backgroundTask: return language.t("Background task running", "后台任务运行中")
        case .running: return PocketIonConversationState.running.voice(language) ?? ""
        case .newReply: return PocketIonConversationState.unread.word(language) ?? ""
        }
    }

    /// The one thing worth saying, or `nil` when nothing is going on. Trouble first, then work, then news.
    public static func of(
        _ summary: CascadeSummary,
        hasFailedSend: Bool = false,
        isRetryingSend: Bool = false
    ) -> ConversationRowActivity? {
        if hasFailedSend { return .sendFailed }
        if isRetryingSend { return .retryingSend }
        if summary.status == .waiting || summary.status == .blocked { return .needsApproval }
        if summary.status == .error { return .failed }
        if summary.isBackgroundWorking { return .backgroundTask }
        if summary.isActivelyWorking { return .running }
        return summary.isUnread ? .newReply : nil
    }
}
