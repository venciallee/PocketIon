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

    public var labelEn: String {
        switch self {
        case .sendFailed: return "Send failed"
        case .retryingSend: return "Sending again"
        case .needsApproval: return "Needs approval"
        case .failed: return "Failed"
        case .backgroundTask: return "Background task running"
        case .running: return "Running"
        case .newReply: return "New reply"
        }
    }

    public var labelZh: String {
        switch self {
        case .sendFailed: return "发送失败"
        case .retryingSend: return "正在重新发送"
        case .needsApproval: return "需要确认"
        case .failed: return "失败"
        case .backgroundTask: return "后台任务运行中"
        case .running: return "运行中"
        case .newReply: return "新回复"
        }
    }

    public func localizedLabel(isChinese: Bool) -> String {
        isChinese ? labelZh : labelEn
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
