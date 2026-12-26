/// What a page, a sheet or a box shows when its list comes from a computer. One of these, never two.
///
/// Mirrored by `PageContent.kt`.
public enum PageContent: CaseIterable, Sendable {
    /// What is there, also when it is old. What is offline or failed gets one line beside it, it never takes its place.
    case content
    /// Something is there, but nothing fits what was typed: `PocketIonWords.noMatches`, and the way back to everything.
    case noMatches
    /// The computer answered with 401 or 403: `PocketIonWords.refusedAccess`. Never an empty page.
    case refused
    /// The computer can't be reached and nothing of it is stored: `PocketIonWords.isOffline`.
    case offline
    /// It was asked and that failed: `PocketIonWords.couldnt`, why, and Retry.
    case failed
    /// Nobody knows yet. Grey bars, as `LoadingPhase` says.
    case bars
    /// It answered, and there is nothing: what will be here, and how it gets here.
    case empty

    /// The first that is true.
    ///
    /// - Parameters:
    ///   - hasContent: there is something to show, stored or new
    ///   - answered: every computer this list comes from has answered
    ///   - isSearching: something was typed, and without it there would be something to show
    ///   - refused: the last answer of a computer was 401 or 403
    ///   - offline: a computer whose part is missing can't be reached
    ///   - failed: the last try failed. It stays true while it is tried again: the card stays, its button works
    public static func of(
        hasContent: Bool,
        answered: Bool,
        isSearching: Bool = false,
        refused: Bool = false,
        offline: Bool = false,
        failed: Bool = false
    ) -> PageContent {
        if hasContent { return .content }
        if isSearching { return .noMatches }
        if refused { return .refused }
        if offline { return .offline }
        if failed { return .failed }
        return answered ? .empty : .bars
    }
}
