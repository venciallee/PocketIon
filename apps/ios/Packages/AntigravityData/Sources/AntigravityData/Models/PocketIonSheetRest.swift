import CoreGraphics

/// How high a sheet opens.
public enum PocketIonSheetKind: Sendable, Hashable {
    /// Something to pick or look up. Always opens half, and goes full when the list is scrolled, the grabber is pulled
    /// or the search field is tapped.
    case list
    /// As tall as its content. It doesn't grow, so it has no grabber.
    case short
    /// Something to fill in. Full from the start. With something typed, a swipe doesn't close it.
    case form
}

/// How high a sheet stands until something makes it go full (`v2-ds-sheets`). Only the rule, so that it can be tested
/// for every screen; `PocketIonModalSheet` measures and asks.
public struct PocketIonSheetRest: Equatable, Sendable {
    public enum Fit: Equatable, Sendable {
        /// Grey rows stand in for a list. How many come isn't known.
        case loading
        /// From the sheet's top to its bottom edge: header, rows and what is pinned, with their margins.
        case content(CGFloat)
        /// Empty and failed: the sheet stays as high as it was.
        case keep
    }

    public enum Height: Equatable, Sendable {
        case half
        case full
        /// Without the home indicator's strip: the system adds it to a sheet's height.
        case points(CGFloat)
    }

    /// The system insets a sheet below full height and draws it smaller. Content that almost fills the screen gets the
    /// whole page instead.
    private static let nearlyFull: CGFloat = 0.9

    public var kind: PocketIonSheetKind
    public var homeIndicatorInset: CGFloat = 0
    /// How tall a full sheet is. Known once the sheet is in its window.
    public var room: CGFloat?

    private var content: CGFloat?
    private var isOpenedUp = false

    public init(kind: PocketIonSheetKind) {
        self.kind = kind
    }

    public mutating func fit(to fit: Fit) {
        switch fit {
        case .loading, .keep: break
        case .content(let height): content = height
        }
    }

    /// Something opened inside a sheet that doesn't grow by itself.
    public mutating func openUp() {
        isOpenedUp = true
    }

    public var height: Height {
        switch kind {
        case .form:
            return .full
        case .short:
            if isOpenedUp { return .full }
            guard let content else { return .half }
            return Self.short(content: content, homeIndicatorInset: homeIndicatorInset, room: room)
        case .list:
            return .half
        }
    }

    /// As tall as its content, up to the whole page.
    public static func short(content: CGFloat, homeIndicatorInset: CGFloat, room: CGFloat?) -> Height {
        if let room, room > 0, content > room * nearlyFull { return .full }
        return points(content, homeIndicatorInset)
    }

    private static func points(_ content: CGFloat, _ homeIndicatorInset: CGFloat) -> Height {
        .points(max(1, content - homeIndicatorInset).rounded(.up))
    }
}
