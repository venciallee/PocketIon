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
        let notes = summary.statusSubtitle.components(separatedBy: separator)
            .compactMap(trimmed)
            .filter { !saysOnlyTheState($0) }
        if !notes.isEmpty { return notes.joined(separator: separator) }
        guard summary.status != .error, summary.stepCount > 0 else { return nil }
        return PocketIonWords.steps(summary.stepCount, lang)
    }

    /// `Done · New reply · 18 steps`: the computer's line is English and names the state and the steps itself.
    private static func saysOnlyTheState(_ part: String) -> Bool {
        let part = part.lowercased()
        if ["done", "idle", "new reply", "error", "failed"].contains(part) || part.hasPrefix("step ") { return true }
        let words = part.split(separator: " ")
        return words.count == 2 && Int(words[0]) != nil && ["step", "steps"].contains(words[1])
    }

    private static func trimmed(_ text: String?) -> String? {
        let text = text?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return text.isEmpty ? nil : text
    }

    private static func joined(_ parts: [String?]) -> String {
        parts.compactMap(trimmed).joined(separator: separator)
    }
}
