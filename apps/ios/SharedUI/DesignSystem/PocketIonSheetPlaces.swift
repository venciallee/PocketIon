import SwiftUI

// What a sheet says about itself. `PocketIonModalSheet` draws it.

/// How to leave a sheet, always at the left. There is no Done: a choice applies when it is tapped.
public struct PocketIonSheetWayOut {
    enum Kind: Hashable { case close, back, cancel }

    let kind: Kind
    /// Runs instead of closing.
    let action: (() -> Void)?

    /// A sheet that shows or picks something.
    public static var close: PocketIonSheetWayOut { .init(kind: .close, action: nil) }
    /// A page deeper inside a sheet. Goes back in its `PocketIonSheetStack`.
    public static var back: PocketIonSheetWayOut { .init(kind: .back, action: nil) }
    /// A page deeper inside a sheet that has no stack.
    public static func back(_ action: @escaping () -> Void) -> PocketIonSheetWayOut { .init(kind: .back, action: action) }
    /// A form. Closes at once and drops what was typed.
    public static var cancel: PocketIonSheetWayOut { .init(kind: .cancel, action: nil) }
}

/// What stands on top: a title in the middle, or a search field in its place.
public struct PocketIonSheetHeader {
    enum Place {
        case title(String, subtitle: String?, wayOut: PocketIonSheetWayOut)
        case search(String, text: Binding<String>, wayOut: PocketIonSheetWayOut)
    }

    let place: Place

    public static func title(
        _ title: String,
        subtitle: String? = nil,
        wayOut: PocketIonSheetWayOut = .close
    ) -> PocketIonSheetHeader {
        .init(place: .title(title, subtitle: subtitle, wayOut: wayOut))
    }

    /// On a page deeper inside, Back stands at the left of the field.
    public static func search(
        _ placeholder: String,
        text: Binding<String>,
        wayOut: PocketIonSheetWayOut = .close
    ) -> PocketIonSheetHeader {
        .init(place: .search(placeholder, text: text, wayOut: wayOut))
    }

    var query: String {
        if case .search(_, let text, _) = place { return text.wrappedValue }
        return ""
    }

    var wayOut: PocketIonSheetWayOut {
        switch place {
        case .title(_, _, let wayOut), .search(_, _, let wayOut): wayOut
        }
    }
}

/// The one thing at the right of the header: a word, or a glyph everyone knows. Also the one button under an empty list.
public struct PocketIonSheetAction {
    let title: String
    /// Takes the word's place in the header. The word is still what VoiceOver says.
    let systemImage: String?
    let isEnabled: Bool
    /// The ring takes the place of the word or the glyph. Asked by the button itself, so that the rest of the sheet isn't drawn again.
    let isWorking: () -> Bool
    /// What VoiceOver says while it works.
    let workingLabel: String?
    let run: () -> Void

    public init(
        _ title: String,
        systemImage: String? = nil,
        isEnabled: Bool = true,
        isWorking: @escaping () -> Bool = { false },
        workingLabel: String? = nil,
        run: @escaping () -> Void
    ) {
        self.title = title
        self.systemImage = systemImage
        self.isEnabled = isEnabled
        self.isWorking = isWorking
        self.workingLabel = workingLabel
        self.run = run
    }
}

/// What is between the header and the bottom. The frame draws all but the rows.
public enum PocketIonSheetState {
    /// Only for the network, and only when nothing is stored.
    case loading
    case content
    /// What will be here, in one line. A search that found nothing offers to clear it.
    case empty(title: String, message: String, action: PocketIonSheetAction? = nil)
    /// What failed, why, and one button. After Retry say `.loading`: the message stays, with a ring in its button.
    /// `signIn`: only a new Google sign-in helps, so the button opens it.
    case failed(title: String, message: String, signIn: (() -> Void)? = nil, retry: () -> Void)

    struct Message {
        let title: String
        let text: String
        var isRetrying = false
        var signIn: (() -> Void)?
        var retry: (() -> Void)?
        var action: PocketIonSheetAction?
    }

    var isLoading: Bool {
        if case .loading = self { return true }
        return false
    }

    var message: Message? {
        switch self {
        case .loading, .content: nil
        case .empty(let title, let message, let action): Message(title: title, text: message, action: action)
        case .failed(let title, let message, let signIn, let retry):
            Message(title: title, text: message, signIn: signIn, retry: retry)
        }
    }
}

/// What stands under the last box, while the rows stay.
public enum PocketIonSheetLastRow {
    /// More rows are coming, or the ones there are being checked.
    case loading
    case note(String)
    /// `signIn`: only a new Google sign-in helps, so the button opens it.
    case failed(String, signIn: (() -> Void)? = nil, retry: () -> Void)

    var isLoading: Bool {
        if case .loading = self { return true }
        return false
    }

    /// What it says.
    var text: String? {
        switch self {
        case .loading: nil
        case .note(let text), .failed(let text, _, _): text
        }
    }
}

/// The names the UI tests look for. A sheet that had its own before keeps them here.
public struct PocketIonSheetIdentifiers: Sendable {
    public var close: String
    public var back: String
    public var cancel: String
    public var action: String
    public var title: String
    public var searchField: String
    public var searchClear: String
    public var list: String
    public var skeleton: String
    public var empty: String
    public var emptyAction: String
    public var failed: String
    public var retry: String
    public var lastRow: String
    public var lastRowRetry: String
    public var pinned: String

    public init(
        close: String = "btn-sheet-close",
        back: String = "btn-sheet-back",
        cancel: String = "btn-sheet-cancel",
        action: String = "btn-sheet-action",
        title: String = "sheet-title",
        searchField: String = "sheet-search-field",
        searchClear: String = "btn-sheet-search-clear",
        list: String = "sheet-list",
        skeleton: String = "sheet-skeleton",
        empty: String = "sheet-empty",
        emptyAction: String = "btn-sheet-empty-action",
        failed: String = "sheet-failed",
        retry: String = "btn-sheet-retry",
        lastRow: String = "sheet-last-row",
        lastRowRetry: String = "btn-sheet-last-row-retry",
        pinned: String = "sheet-pinned"
    ) {
        self.close = close
        self.back = back
        self.cancel = cancel
        self.action = action
        self.title = title
        self.searchField = searchField
        self.searchClear = searchClear
        self.list = list
        self.skeleton = skeleton
        self.empty = empty
        self.emptyAction = emptyAction
        self.failed = failed
        self.retry = retry
        self.lastRow = lastRow
        self.lastRowRetry = lastRowRetry
        self.pinned = pinned
    }

    func wayOut(_ kind: PocketIonSheetWayOut.Kind) -> String {
        switch kind {
        case .close: close
        case .back: back
        case .cancel: cancel
        }
    }
}
