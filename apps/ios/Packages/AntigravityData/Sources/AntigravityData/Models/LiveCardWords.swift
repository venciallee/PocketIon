import Foundation

extension AntigravityActivityAttributes.Phase {
    /// The word of this state on the live card, the island and the widgets.
    public func word(_ language: AppLanguage) -> String {
        let state = conversationState()
        return state.word(language) ?? state.voice(language) ?? PocketIonWords.finished(language)
    }
}

extension AntigravityActivityAttributes.AgentSummaryItem {
    /// The second line of a conversation on the grouped card: its computer or how far it is, then its state.
    public static func line(
        _ phase: AntigravityActivityAttributes.Phase,
        computer: String?,
        done: Int,
        of total: Int,
        _ language: AppLanguage
    ) -> String {
        let steps = total > 0 ? language.t("\(done) of \(total) done", "已完成 \(done)/\(total)") : nil
        let name = PocketIonComputerWords.label(computer, language)
        return switch phase {
        case .waitingApproval: "\(steps ?? name) · \(phase.word(language))"
        case .running: "\(name) · \(steps ?? phase.word(language))"
        case .failed, .unread, .completed: "\(name) · \(phase.word(language))"
        }
    }
}
