import Foundation

/// The line on an approval card that says why the last tap didn't go through.
///
/// A reason is either a bare fragment ("HTTP 500") or a finished message that already says what to do next
/// ("Read it, then tap Allow again."). Only a fragment gets the advice to try again.
public enum ApprovalFailureNotice {
    public static func english(_ reason: String) -> String {
        let reason = trimmed(reason)
        return isFinished(reason) ? "Submission failed: \(reason)" : "Submission failed: \(reason). Please try again."
    }

    public static func chinese(_ reason: String) -> String {
        let reason = trimmed(reason)
        return isFinished(reason) ? "刚才提交失败：\(reason)" : "刚才提交失败：\(reason)，请重试"
    }

    private static func trimmed(_ reason: String) -> String {
        reason.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func isFinished(_ reason: String) -> Bool {
        reason.last.map { ".!?…。！？".contains($0) } ?? false
    }
}
