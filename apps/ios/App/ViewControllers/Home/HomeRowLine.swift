import AntigravityData

/// The second line of a conversation in Home's lists: first its state or what it does now, then the computer, then the rest
/// (`STANDARD.md`, Row and box). `place` is the computer where the capsule above doesn't say it.
enum HomeRowLine {
    private static let separator = " · "

    static func unread(_ summary: CascadeSummary, place: String?, _ lang: AppLanguage) -> String {
        let state: PocketIonConversationState = summary.status == .error ? .failed : .unread
        return joined([state.word(lang), place, detail(of: summary, lang)])
    }

    static func running(_ work: String, place: String?) -> String {
        joined([work, place])
    }

    /// What was said last, else what the computer adds to the state, else the number of steps.
    static func detail(of summary: CascadeSummary, _ lang: AppLanguage) -> String? {
        if let said = trimmed(summary.lastMessagePreview) { return said }
        if let notes = CascadeSummary.notes(in: summary.statusSubtitle) { return notes }
        guard summary.status != .error, summary.stepCount > 0 else { return nil }
        return PocketIonWords.steps(summary.stepCount, lang)
    }

    private static func trimmed(_ text: String?) -> String? {
        let text = text?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return text.isEmpty ? nil : text
    }

    private static func joined(_ parts: [String?]) -> String {
        parts.compactMap(trimmed).joined(separator: separator)
    }
}
