import Foundation

/// A skill that was picked for a message and is gone from the computer by the time the message goes out. The message
/// then stays on the phone, says what couldn't be found and can be edited.
/// Mirrors `dev.antigravity.shared.model.MissingSkill`, where the check itself is.
public enum MissingSkill {
    /// What is kept with the message that wasn't sent. English, like every reason that is kept.
    public static func reason(_ name: String) -> String {
        PocketIonWords.couldntFind(name, .english)
    }

    /// The name in a `reason` made there, nil when the message failed for something else.
    public static func name(in reason: String?) -> String? {
        let start = PocketIonWords.couldntFind("", .english)
        guard let reason, reason.hasPrefix(start) else { return nil }
        let name = reason.dropFirst(start.count).trimmingCharacters(in: .whitespacesAndNewlines)
        return name.isEmpty ? nil : name
    }
}
