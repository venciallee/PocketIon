import Foundation

/// Where Home's greeting stands between large (`progress` 0: logo, `Welcome back`, and title, centred)
/// and small (`progress` 1: one `Welcome back` line at the leading edge, no logo and no sum).
///
/// Pure numbers from measured sizes, so the same straight-line path holds for every text size,
/// name and width: `Welcome back` goes in a straight line (`x = y = p`) and the lists follow with
/// the same `p`. The logo and the big title fade where they stand on their own channel.
public struct HomeGreetingGeometry: Equatable, Sendable {
    /// What the layout measured.
    public struct Input: Equatable, Sendable {
        public var width: CGFloat
        public var helloWidth: CGFloat
        public var helloHeight: CGFloat
        public var titleHeight: CGFloat

        public init(
            width: CGFloat,
            helloWidth: CGFloat,
            helloHeight: CGFloat,
            titleHeight: CGFloat
        ) {
            self.width = width
            self.helloWidth = helloWidth
            self.helloHeight = helloHeight
            self.titleHeight = titleHeight
        }
    }

    public static let largeBadge = PocketIonSpec.Tile.home
    /// Room over the large badge. What every page has under its bar comes on top (`TopBarPolicy.contentTop`).
    public static let largeTop: CGFloat = 11

    /// The small one starts where every page does.
    private static let smallTop: CGFloat = 0
    private static let badgeToHello: CGFloat = 14
    private static let helloToTitle: CGFloat = 6
    private static let titleToLists: CGFloat = 14
    private static let textToLists: CGFloat = 10

    public let input: Input

    public init(_ input: Input) {
        self.input = input
    }

    // MARK: Stationary large elements

    /// The logo fades where it stands.
    public var badgeLeading: CGFloat {
        max(0, (input.width - Self.largeBadge) / 2)
    }

    public var badgeTop: CGFloat { Self.largeTop }

    /// The big title fades where it stands.
    public var titleTop: CGFloat {
        Self.largeHelloTop + input.helloHeight + Self.helloToTitle
    }

    public var titleBottom: CGFloat {
        titleTop + input.titleHeight
    }

    // MARK: Moving elements (straight line, x = y = p)

    public func helloLeading(at progress: CGFloat) -> CGFloat {
        let p = Self.clamped(progress)
        return Self.lerp(max(0, (input.width - input.helloWidth) / 2), 0, p)
    }

    public func helloTop(at progress: CGFloat) -> CGFloat {
        let p = Self.clamped(progress)
        return Self.lerp(Self.largeHelloTop, Self.smallTop, p)
    }

    public func listsTop(at progress: CGFloat) -> CGFloat {
        let p = Self.clamped(progress)
        return Self.lerp(largeListsTop, smallListsTop, p)
    }

    public var largeListsTop: CGFloat {
        titleBottom + Self.titleToLists
    }

    public var smallListsTop: CGFloat {
        Self.smallTop + input.helloHeight + Self.textToLists
    }

    // MARK: Logo scale

    /// Logo scale from its fade channel (`1` when shown, `Motion.Greeting.scale` when gone).
    public static func logoScale(for visibility: CGFloat) -> CGFloat {
        lerp(PocketIonSpec.Motion.Greeting.scale, 1, clamped(visibility))
    }

    // MARK: Parts

    private static var largeHelloTop: CGFloat { largeTop + largeBadge + badgeToHello }

    private static func lerp(_ from: CGFloat, _ to: CGFloat, _ t: CGFloat) -> CGFloat {
        from + (to - from) * t
    }

    private static func clamped(_ value: CGFloat) -> CGFloat {
        min(1, max(0, value))
    }
}

/// Two-channel timing model for Home's greeting:
/// - **Move (`progress`)**: `Welcome back` and the lists move on `Motion.Spring.greeting` (critically damped).
/// - **Fade (`largeVisibility`)**: the logo (scaling to `Motion.Greeting.scale`) and the big title fade in place.
///
/// Each channel turns around smoothly from where it is when asked for the other size mid-flight;
/// `moveAfter` and `inAfter` delays apply only when starting from rest.
public struct HomeGreetingMotionModel: Equatable, Sendable {
    public struct Sample: Equatable, Sendable {
        public let progress: CGFloat
        public let largeVisibility: CGFloat
        public let logoScale: CGFloat

        public init(progress: CGFloat, largeVisibility: CGFloat, logoScale: CGFloat) {
            self.progress = progress
            self.largeVisibility = largeVisibility
            self.logoScale = logoScale
        }
    }

    public struct Schedule: Equatable, Sendable {
        public let moveDelay: Double
        public let fadeDelay: Double
        public let fadeDuration: Double

        public init(moveDelay: Double, fadeDelay: Double, fadeDuration: Double) {
            self.moveDelay = moveDelay
            self.fadeDelay = fadeDelay
            self.fadeDuration = fadeDuration
        }
    }

    private static let omega: Double = (2 * .pi) / PocketIonSpec.Motion.Spring.greetingResponse
    private static let restEpsilon: Double = 0.001

    private var moveStartTime: Double = 0
    private var moveFrom: Double
    private var moveVelocity: Double = 0
    private var moveTarget: Double

    private var fadeStartTime: Double = 0
    private var fadeDuration: Double = 0
    private var fadeFrom: Double
    private var fadeTarget: Double

    public init(isCompact: Bool) {
        let initialMove = isCompact ? 1.0 : 0.0
        let initialLarge = isCompact ? 0.0 : 1.0
        self.moveFrom = initialMove
        self.moveTarget = initialMove
        self.fadeFrom = initialLarge
        self.fadeTarget = initialLarge
    }

    public func sample(at time: Double) -> Sample {
        let (p, _) = evaluateMove(at: time)
        let visibility = evaluateFade(at: time)
        let clampedP = CGFloat(min(1, max(0, p)))
        let clampedVis = CGFloat(min(1, max(0, visibility)))
        return Sample(
            progress: clampedP,
            largeVisibility: clampedVis,
            logoScale: HomeGreetingGeometry.logoScale(for: clampedVis)
        )
    }

    @discardableResult
    public mutating func transition(toCompact: Bool, at time: Double, extraDelay: Double = 0) -> Schedule {
        let (currentP, currentV) = evaluateMove(at: time)
        let currentFade = evaluateFade(at: time)
        let targetP = toCompact ? 1.0 : 0.0
        let targetFade = toCompact ? 0.0 : 1.0

        let isMoveAtRestLarge = currentP <= Self.restEpsilon && abs(currentV) <= Self.restEpsilon
        let isFadeVisible = currentFade > Self.restEpsilon
        let moveDelay: Double = extraDelay + (toCompact && isMoveAtRestLarge && isFadeVisible
            ? PocketIonSpec.Motion.Greeting.moveAfter
            : 0)

        let isFadeAtRestHidden = currentFade <= Self.restEpsilon
        let isMoveAwayFromLarge = currentP > Self.restEpsilon || abs(currentV) > Self.restEpsilon
        let fadeDelay: Double = extraDelay + (!toCompact && isFadeAtRestHidden && isMoveAwayFromLarge
            ? PocketIonSpec.Motion.Greeting.inAfter
            : 0)

        let fadeDistance = abs(targetFade - currentFade)
        let fullFade = toCompact ? PocketIonSpec.Motion.Greeting.out : PocketIonSpec.Motion.Greeting.`in`
        let fadeDuration = fadeDistance * fullFade

        moveStartTime = time + moveDelay
        moveFrom = currentP
        moveVelocity = moveDelay > 0 ? 0 : currentV
        moveTarget = targetP

        fadeStartTime = time + fadeDelay
        self.fadeDuration = fadeDuration
        fadeFrom = currentFade
        fadeTarget = targetFade

        return Schedule(moveDelay: moveDelay, fadeDelay: fadeDelay, fadeDuration: fadeDuration)
    }

    private func evaluateMove(at time: Double) -> (position: Double, velocity: Double) {
        let elapsed = time - moveStartTime
        if elapsed <= 0 || abs(moveTarget - moveFrom) <= 1e-9 && abs(moveVelocity) <= 1e-9 {
            return (moveFrom, elapsed <= 0 ? 0 : 0)
        }
        let w = Self.omega
        let a = moveFrom - moveTarget
        let b = moveVelocity + w * a
        let decay = exp(-w * elapsed)
        let position = moveTarget + (a + b * elapsed) * decay
        let velocity = (b - w * (a + b * elapsed)) * decay
        return (position, velocity)
    }

    private func evaluateFade(at time: Double) -> Double {
        let elapsed = time - fadeStartTime
        if elapsed <= 0 { return fadeFrom }
        if fadeDuration <= 0 || elapsed >= fadeDuration { return fadeTarget }
        let t = elapsed / fadeDuration
        return fadeFrom + (fadeTarget - fadeFrom) * t
    }
}
