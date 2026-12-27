import AntigravityData

// From what the shared rule decided (`SheetListState`) to the places of a sheet.

public extension PocketIonSheetState {
    /// `empty`: what will be in this list, for when there is nothing. `emptyAction`: what to do about it. `signIn`: opens
    /// the Google sign-in, if that is what failed.
    init(
        _ body: SheetListState.Body,
        empty: (title: String, message: String),
        emptyAction: PocketIonSheetAction? = nil,
        signIn: (() -> Void)? = nil,
        retry: @escaping () -> Void
    ) {
        self = switch body {
        case .loading: .loading
        case .content: .content
        case .empty: .empty(title: empty.title, message: empty.message, action: emptyAction)
        case .failed(let title, let message): .failed(title: title, message: message, signIn: signIn, retry: retry)
        }
    }
}

public extension PocketIonSheetLastRow {
    init?(_ row: SheetListState.LastRow?, signIn: (() -> Void)? = nil, retry: @escaping () -> Void) {
        switch row {
        case nil: return nil
        case .loading: self = .loading
        case .note(let text): self = .note(text)
        case .failed(let text): self = .failed(text, signIn: signIn, retry: retry)
        }
    }
}
