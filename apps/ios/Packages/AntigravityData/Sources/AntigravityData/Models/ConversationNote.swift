import Foundation

/// The computer's line and the lines that the app writes itself are English (`Queued · Waiting for network`), so a page
/// never shows them as they are.
extension CascadeSummary {
    /// What a conversation says beside its state, in the app's language: that it waits, that you ended it, else what the
    /// computer adds.
    public static func note(in line: String, _ language: AppLanguage) -> String? {
        switch firstWords(of: line) {
        case "queued": PocketIonWords.queued(language)
        case "stopped": PocketIonWords.stopped(language)
        case "denied": PocketIonWords.denied(language)
        default: notes(in: line)
        }
    }

    /// What a running conversation does now. `line` is the agent's own sentence or the computer's line.
    public static func work(in line: String, _ language: AppLanguage) -> String {
        // Its helpers can go on after your Stop or Deny.
        let wasEnded = ["stopped", "denied"].contains(firstWords(of: line))
        return (wasEnded ? nil : note(in: line, language)) ?? PocketIonWords.nowWorking(language)
    }

    private static func firstWords(of line: String) -> String {
        (line.components(separatedBy: " · ").first ?? "").trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
    }
}
