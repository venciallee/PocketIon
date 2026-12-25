import SwiftUI

// What a sheet says about itself. `PocketIonModalSheet` draws it.

/// How high a sheet opens.
public enum PocketIonSheetKind: Sendable, Hashable {
    /// Something to pick or look up. Opens half, or as high as its rows if they need less, and goes full when the list
    /// is scrolled, the grabber is pulled or the search field is tapped.
    case list
    /// As tall as its content. It doesn't grow, so it has no grabber.
    case short
    /// Something to fill in. Full from the start. With something typed, a swipe doesn't close it.
    case form
}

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
        case search(String, text: Binding<String>)
    }

    let place: Place

    public static func title(
        _ title: String,
        subtitle: String? = nil,
        wayOut: PocketIonSheetWayOut = .close
    ) -> PocketIonSheetHeader {
        .init(place: .title(title, subtitle: subtitle, wayOut: wayOut))
    }

    public static func search(_ placeholder: String, text: Binding<String>) -> PocketIonSheetHeader {
        .init(place: .search(placeholder, text: text))
    }

    var query: String {
        if case .search(_, let text) = place { return text.wrappedValue }
        return ""
    }

    var wayOut: PocketIonSheetWayOut {
        if case .title(_, _, let wayOut) = place { return wayOut }
        return .close
    }
}

/// The one thing at the right of the header: a word, or a glyph everyone knows.
public struct PocketIonSheetAction {
    let title: String
    /// Takes the word's place. The word is still what VoiceOver says.
    let systemImage: String?
    let isEnabled: Bool
    /// The ring takes the place of the glyph. Asked by the button itself, so that the rest of the sheet isn't drawn again.
    let isWorking: () -> Bool
    let run: () -> Void

    public init(_ title: String, isEnabled: Bool = true, run: @escaping () -> Void) {
        self.title = title
        self.systemImage = nil
        self.isEnabled = isEnabled
        self.isWorking = { false }
        self.run = run
    }

    public init(
        _ title: String,
        systemImage: String,
        isWorking: @escaping () -> Bool = { false },
        run: @escaping () -> Void
    ) {
        self.title = title
        self.systemImage = systemImage
        self.isEnabled = true
        self.isWorking = isWorking
        self.run = run
    }
}

/// What is between the header and the bottom. The frame draws all but the rows.
public enum PocketIonSheetState {
    /// Only for the network, and only when nothing is stored.
    case loading
    case content
    /// What will be here, in one line.
    case empty(title: String, message: String)
    /// What failed, why, and one button.
    case failed(title: String, message: String, retry: () -> Void)

    struct Message {
        let title: String
        let text: String
        let retry: (() -> Void)?
    }

    var isLoading: Bool {
        if case .loading = self { return true }
        return false
    }

    var message: Message? {
        switch self {
        case .loading, .content: nil
        case .empty(let title, let message): Message(title: title, text: message, retry: nil)
        case .failed(let title, let message, let retry): Message(title: title, text: message, retry: retry)
        }
    }
}

/// What stands under the last box, while the rows stay.
public enum PocketIonSheetLastRow {
    /// More rows are coming, or the ones there are being checked.
    case loading
    case note(String)
    case failed(String, retry: () -> Void)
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
