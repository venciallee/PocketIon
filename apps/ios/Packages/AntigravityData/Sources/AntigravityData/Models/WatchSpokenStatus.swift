import Foundation

/// What the Watch says out loud while its app is in front, so that nobody has to look: what was sent, what was allowed or
/// denied, and which conversation is done or needs you.
public enum WatchSpokenStatus {
    /// Kept from earlier versions, so who has turned it off keeps it off.
    public static let defaultsKey = "pocketion.watch.voice_feedback_enabled.v1"
    /// More at once would still be talking when the wrist is down again.
    static let mostAtOnce = 2

    /// On until somebody turns it off.
    public static func isOn(in defaults: UserDefaults) -> Bool {
        defaults.object(forKey: defaultsKey) as? Bool ?? true
    }

    /// Add rate limiter, Done
    public static func sentence(_ name: String, _ word: String, _ language: AppLanguage) -> String {
        let name = name.trimmingCharacters(in: .whitespacesAndNewlines)
        return name.isEmpty ? word : name + (language == .english ? ", " : "，") + word
    }

    /// Only about conversations that were seen working. What needs you comes first. `nil` when there is nothing to say.
    public static func news(
        from earlier: [WatchSessionSnapshot],
        to latest: [WatchSessionSnapshot],
        _ language: AppLanguage
    ) -> String? {
        let wasMoving = Set(earlier.filter { [.running, .waitingApproval].contains($0.status) }.map(\.cascadeId))
        let wasRunning = Set(earlier.filter { $0.status == .running }.map(\.cascadeId))
        let needsYou = latest.filter { $0.status == .waitingApproval && wasRunning.contains($0.cascadeId) }
        let isOver = latest.filter { [.done, .error].contains($0.status) && wasMoving.contains($0.cascadeId) }
        let sentences = (needsYou + isOver).prefix(mostAtOnce).map { sentence($0.title, $0.spokenWord(language), language) }
        return sentences.isEmpty ? nil : sentences.joined(separator: language == .english ? ". " : "。")
    }
}

private extension WatchSessionSnapshot {
    func spokenWord(_ language: AppLanguage) -> String {
        switch status {
        case .waitingApproval: waitsFor.words(language)
        case .error: PocketIonConversationState.failed.word(language) ?? ""
        case .done, .running, .idle: PocketIonWords.done(language)
        }
    }
}
