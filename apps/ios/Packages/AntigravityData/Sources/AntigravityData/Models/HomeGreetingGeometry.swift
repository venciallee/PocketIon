import Foundation

/// Where Home's greeting stands between large (`progress` 0: badge over the text, centred) and small
/// (`progress` 1: badge at the left, counts beside it).
///
/// Pure numbers from measured sizes, so the same path holds for every text size, name and width:
/// badge `x = y = p`, `Welcome back` `x = p^2.5` and `y = p^4`, the lists with `p`. Where a long name
/// would touch the badge or the lists on that path, the text rises later and the lists wait for it.
public struct HomeGreetingGeometry: Equatable, Sendable {
    /// What the layout measured.
    public struct Input: Equatable, Sendable {
        public var width: CGFloat
        public var helloWidth: CGFloat
        public var helloHeight: CGFloat
        public var titleHeight: CGFloat
        public var countsHeight: CGFloat

        public init(
            width: CGFloat,
            helloWidth: CGFloat,
            helloHeight: CGFloat,
            titleHeight: CGFloat,
            countsHeight: CGFloat
        ) {
            self.width = width
            self.helloWidth = helloWidth
            self.helloHeight = helloHeight
            self.titleHeight = titleHeight
            self.countsHeight = countsHeight
        }
    }

    public static let largeBadge = PocketIonSpec.Tile.home
    public static let smallBadge = PocketIonSpec.Tile.homeSmall
    /// Left edge of the text beside the small badge.
    public static let smallTextLeading = smallBadge + 12
    /// Room over the large badge. What every page has under its bar comes on top (`TopBarPolicy.contentTop`).
    public static let largeTop: CGFloat = 11

    /// The small one starts where every page does.
    private static let smallTop: CGFloat = 0
    private static let badgeToHello: CGFloat = 14
    private static let helloToTitle: CGFloat = 6
    private static let titleToLists: CGFloat = 14
    private static let badgeToLists: CGFloat = 12
    private static let textToLists: CGFloat = 10
    /// The counts may reach this far into the empty top of the first list head on their way up.
    private static let countsOverlapAllowance: CGFloat = 9
    /// Air between the badge and the text while they pass each other.
    private static let passingGap: CGFloat = 2
    private static let riseExponent: CGFloat = 4

    public let input: Input
    /// Exponent of the text's way up: 4, more when a long name has to wait for the badge.
    public let helloRise: CGFloat

    public init(_ input: Input) {
        self.input = input
        self.helloRise = Self.resolveRise(input)
    }

    // MARK: Positions

    public func badgeLeading(at progress: CGFloat) -> CGFloat {
        Self.badgeLeading(at: Self.clamped(progress), width: input.width)
    }

    public func badgeTop(at progress: CGFloat) -> CGFloat {
        Self.badgeTop(at: Self.clamped(progress))
    }

    public func badgeSide(at progress: CGFloat) -> CGFloat {
        Self.badgeSide(at: Self.clamped(progress))
    }

    public func helloLeading(at progress: CGFloat) -> CGFloat {
        Self.helloLeading(at: Self.clamped(progress), input: input)
    }

    public func helloTop(at progress: CGFloat) -> CGFloat {
        let p = Self.clamped(progress)
        return Self.lerp(Self.largeHelloTop, Self.smallTop, pow(p, helloRise))
    }

    public func countsTop(at progress: CGFloat) -> CGFloat {
        helloTop(at: progress) + input.helloHeight
    }

    /// The big title fades where it stands.
    public var titleTop: CGFloat {
        Self.largeHelloTop + input.helloHeight + Self.helloToTitle
    }

    public func listsTop(at progress: CGFloat) -> CGFloat {
        let p = Self.clamped(progress)
        let way = Self.lerp(largeListsTop, smallListsTop, p)
        // The lists never run over the text. With names of a usual length this changes nothing.
        let countsRoom = max(0, input.countsHeight - Self.countsOverlapAllowance) * Self.clamped((p - 0.5) / 0.22)
        return max(way, helloTop(at: p) + input.helloHeight + countsRoom)
    }

    public var largeListsTop: CGFloat {
        titleTop + input.titleHeight + Self.titleToLists
    }

    public var smallListsTop: CGFloat {
        max(
            Self.smallTop + Self.smallBadge + Self.badgeToLists,
            Self.smallTop + input.helloHeight + input.countsHeight + Self.textToLists
        )
    }

    // MARK: Opacity

    /// Gone at `p = 0.3`.
    public static func titleOpacity(at progress: CGFloat) -> CGFloat {
        clamped(1 - clamped(progress) / 0.3)
    }

    /// Appear from `p = 0.72`.
    public static func countsOpacity(at progress: CGFloat) -> CGFloat {
        clamped((clamped(progress) - 0.72) / 0.28)
    }

    // MARK: Parts

    private static var largeHelloTop: CGFloat { largeTop + largeBadge + badgeToHello }

    private static func badgeLeading(at p: CGFloat, width: CGFloat) -> CGFloat {
        lerp(max(0, (width - largeBadge) / 2), 0, p)
    }

    private static func badgeTop(at p: CGFloat) -> CGFloat { lerp(largeTop, smallTop, p) }

    private static func badgeSide(at p: CGFloat) -> CGFloat { lerp(largeBadge, smallBadge, p) }

    private static func helloLeading(at p: CGFloat, input: Input) -> CGFloat {
        lerp(max(0, (input.width - input.helloWidth) / 2), smallTextLeading, pow(p, 2.5))
    }

    /// The text may stand beside the badge only once it is clear of it at the side. Until then it has
    /// to stay below it, which bounds how early it may rise.
    private static func resolveRise(_ input: Input) -> CGFloat {
        func isBeside(_ p: CGFloat) -> Bool {
            helloLeading(at: p, input: input) >= badgeLeading(at: p, width: input.width) + badgeSide(at: p) + passingGap
        }
        let steps = 200
        var clearFrom: CGFloat = 1
        for step in stride(from: steps - 1, through: 1, by: -1) {
            let p = CGFloat(step) / CGFloat(steps)
            guard isBeside(p) else { break }
            clearFrom = p
        }
        guard clearFrom < 1 else { return 60 }
        let way = largeHelloTop - smallTop
        let allowed = (largeHelloTop - badgeTop(at: clearFrom) - badgeSide(at: clearFrom)) / way
        guard allowed > 0, allowed < 1 else { return riseExponent }
        return max(riseExponent, log(allowed) / log(clearFrom))
    }

    private static func lerp(_ from: CGFloat, _ to: CGFloat, _ t: CGFloat) -> CGFloat {
        from + (to - from) * t
    }

    private static func clamped(_ value: CGFloat) -> CGFloat {
        min(1, max(0, value))
    }
}
