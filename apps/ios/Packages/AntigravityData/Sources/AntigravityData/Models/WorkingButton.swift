import Foundation

/// A button while it works on what you tapped: a ring takes the place of its words or its glyph, and it keeps its size.
/// Quick work shows no ring, and a ring that shows stays long enough to be seen.
///
/// Mirrors `WorkingButton.kt`.
public enum WorkingButton {
    /// Seconds from now until the ring comes or goes. `nil`: what shows is right and stays.
    public static func changeAfter(
        isWorking: Bool,
        showsRing: Bool,
        ringShownFor: TimeInterval = 0
    ) -> TimeInterval? {
        guard isWorking != showsRing else { return nil }
        guard !isWorking else { return PocketIonSpec.Wait.show }
        return min(max(PocketIonSpec.Wait.hold - ringShownFor, 0), PocketIonSpec.Wait.hold)
    }

    /// One tap is enough: it takes no second one while it works, also before the ring shows.
    public static func takesTaps(isEnabled: Bool, isWorking: Bool) -> Bool {
        isEnabled && !isWorking
    }

    /// Grey means "can't be used now". A button that works has its colours, also when the page turned it off meanwhile.
    public static func looksDisabled(isEnabled: Bool, isWorking: Bool) -> Bool {
        !isEnabled && !isWorking
    }

    /// What VoiceOver and TalkBack say as its state. Its name stays the act: "Save, Working".
    public static func spokenState(isWorking: Bool, language: AppLanguage, saying: String? = nil) -> String? {
        isWorking ? saying ?? PocketIonWords.working(language) : nil
    }
}
