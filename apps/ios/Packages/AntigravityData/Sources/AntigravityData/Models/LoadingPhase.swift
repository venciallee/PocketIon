import Foundation

/// How far a wait is. The times are `PocketIonSpec.Wait`, counted from the tap or from the moment the page opened.
///
/// Mirrored by `LoadingPhase.kt`.
public enum LoadingPhase: CaseIterable, Sendable {
    /// It may be over in a moment: nothing shows, what was there stays.
    case nothing
    /// Grey bars for a list, a ring for one thing.
    case shows
    /// The same, and what is going on: `PocketIonWords.connectingTo`.
    case says
    /// The same, and a way out: Cancel or Retry.
    case wayOut

    /// When the next phase starts, counted from the start of the wait. nil: this one stays.
    public var endsAt: TimeInterval? {
        switch self {
        case .nothing: return PocketIonSpec.Wait.show
        case .shows: return PocketIonSpec.Wait.say
        case .says: return PocketIonSpec.Wait.wayOut
        case .wayOut: return nil
        }
    }

    /// `atOnce`: in a sheet. Its own way up takes the time in which nothing shows.
    public static func at(waited: TimeInterval, atOnce: Bool = false) -> LoadingPhase {
        if waited >= PocketIonSpec.Wait.wayOut { return .wayOut }
        if waited >= PocketIonSpec.Wait.say { return .says }
        return waited >= PocketIonSpec.Wait.show || atOnce ? .shows : .nothing
    }

    /// How long what came has to wait, so that bars or a ring never flicker.
    ///
    /// - Parameter shown: how long they have been on the screen. nil: they never were
    public static func hold(shown: TimeInterval?) -> TimeInterval {
        guard let shown else { return 0 }
        return min(max(PocketIonSpec.Wait.hold - shown, 0), PocketIonSpec.Wait.hold)
    }
}
