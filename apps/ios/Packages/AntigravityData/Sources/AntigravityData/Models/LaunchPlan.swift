import Foundation

// How the app's first picture, the launch screen, opens into Home (`v2-ds-launch-motion`). Seconds since the first
// picture, degrees clockwise from three o'clock, lengths in points.
// `LaunchPlan.kt` is its twin: same names, same rules, same reference values in the tests.

/// What a start shows over the first page.
public enum LaunchShow: Equatable, Sendable {
    /// The page is there at once.
    case nothing
    /// The launch picture stays until the stored data is there, then it fades.
    case fade
    /// The ring turns, comes off and opens Home.
    case open

    /// `isFirst`: the first page of this process, never a second window or a return to the app.
    /// `isStaged`: verify and showcase scenes and UI tests.
    public static func of(
        isFirst: Bool,
        startedInBackground: Bool,
        isStaged: Bool,
        page: LaunchPage,
        reduceMotion: Bool
    ) -> LaunchShow {
        if !isFirst || startedInBackground || isStaged { return .nothing }
        return page == .other || reduceMotion ? .fade : .open
    }
}

/// The page on top when the app opens.
public enum LaunchPage: Equatable, Sendable {
    case home
    case welcome
    case other
}

/// Where an ion lands.
public enum LaunchMarkKind: Equatable, Sendable, CaseIterable {
    /// Swells once.
    case dot
    /// Springs up: an icon, or the ring of a computer that is still connecting.
    case icon
}

/// A mark on Home that an ion turns into. `x`, `y`: its middle in the window, before Home is scaled.
public struct LaunchMark: Equatable, Sendable {
    /// 0 is the computer's, then the rows from the top.
    public let order: Int
    public let x: Double
    public let y: Double
    public let kind: LaunchMarkKind

    public init(order: Int, x: Double, y: Double, kind: LaunchMarkKind) {
        self.order = order
        self.x = x
        self.y = y
        self.kind = kind
    }
}

public enum LaunchPlan {
    private typealias M = PocketIonSpec.Motion.Launch

    /// Where the ring's line starts and how far it goes, when it hasn't turned.
    public static let ringStart: Double = -25
    public static let ringSweep: Double = 305

    /// The middle of the ring's gap.
    public static let gap: Double = ringStart - (360 - ringSweep) / 2

    /// Where on the ring each ion starts, clockwise from the gap: far enough apart not to touch.
    private static let begin: [Double] = [0, M.ionFirst, M.ionSecond, M.ionThird]

    /// Everything stands still this long after go.
    public static let done: Double = M.done

    /// When it goes. `readyAt`: one frame after the stored data was there, nil while it isn't.
    /// Opening shows the first round of the ring; a fade has nothing to show and goes with the data.
    public static func goAt(show: LaunchShow, readyAt: Double?) -> Double {
        let data = min(readyAt ?? M.latest, M.latest)
        return show == .open ? max(data, M.go) : max(data, 0)
    }

    /// The marks that get an ion: the computer's, then the first three rows. Welcome has none.
    public static func ions(_ marks: [LaunchMark], page: LaunchPage) -> [LaunchMark] {
        guard page == .home else { return [] }
        let rows = marks.filter { $0.order > 0 }.sorted { $0.order < $1.order }
        return marks.filter { $0.order == 0 } + rows.prefix(M.ionMost - 1)
    }

    /// The launch picture under `LaunchShow.fade`, `sinceGo` after go.
    public static func fade(_ sinceGo: Double) -> Double { 1 - smooth(0, M.fade, sinceGo) }

    // MARK: Marks and Home, after the ring

    /// A mark, `sinceLanding` of its ion. 0 before.
    public static func markScale(_ kind: LaunchMarkKind, sinceLanding: Double) -> Double {
        if sinceLanding < 0 { return 0 }
        switch kind {
        case .dot:
            return 1 + (Double(M.swell) - 1) * sin(.pi * share(sinceLanding, M.swellTime))
        case .icon:
            return lerp(
                Double(M.iconScale),
                1,
                spring(
                    sinceLanding,
                    response: PocketIonSpec.Motion.Spring.iconResponse,
                    damping: PocketIonSpec.Motion.Spring.iconDamping
                )
            )
        }
    }

    /// Home, from inside to its size.
    public static func homeScale(_ sinceGo: Double) -> Double {
        lerp(
            Double(M.homeScale),
            1,
            spring(
                sinceGo - M.homeAfter,
                response: PocketIonSpec.Motion.Spring.homeResponse,
                damping: PocketIonSpec.Motion.Spring.homeDamping
            )
        )
    }

    /// The ring of the mark on Home: one round into its place.
    public static func badgeTurn(_ sinceGo: Double) -> Double {
        360 * (curve(PocketIonSpec.Motion.Curve.settle, share(sinceGo - M.badgeAfter, M.badge)) - 1)
    }

    // MARK: The launch picture itself

    /// The launch colour inside the ring.
    public static func colour(_ sinceGo: Double) -> Double { 1 - smooth(M.colourFrom, M.colourTo, sinceGo) }

    public static func words(_ sinceGo: Double) -> Double { 1 - smooth(0, M.wordsOut, sinceGo) }

    /// The prompt, with the mark's press until go.
    public static func promptScale(_ time: Double, go: Double?, startsAfter: Double = 0) -> Double {
        let pressed = press(time, startsAfter: startsAfter)
        guard let go, time > go else { return pressed }
        return lerp(pressed, Double(M.promptScale), smooth(0, M.promptOut, time - go))
    }

    public static func prompt(_ sinceGo: Double) -> Double { 1 - smooth(0, M.promptOut, sinceGo) }

    /// The whole mark is pressed a little before the ring comes off.
    public static func press(_ time: Double, startsAfter: Double = 0) -> Double {
        lerp(1, Double(M.pressScale), smooth(startsAfter, M.press, time))
    }

    /// How much of the hole's radius is quite clear. A soft edge from black to white looks like smoke.
    public static func holeClear(sameAppearance: Bool) -> Double {
        Double(sameAppearance ? M.holeClear : M.holeClearOther)
    }

    /// From here on the ring is outside the screen and the overlay goes.
    public static func isOpen(_ sinceGo: Double) -> Bool { sinceGo >= M.widen }

    /// Home and all its marks stand still: whatever scaled or hid them is taken off.
    public static func isDone(_ sinceGo: Double) -> Bool { sinceGo >= done }

    /// How much of the way from go to the end is over at `clock`. `goAt` is on the same clock.
    public static func progress(at clock: Double, goAt: Double) -> Double { share(clock - goAt, done) }

    /// How far the ring has turned. `go` is nil while it waits.
    public static func turn(_ time: Double, go: Double?) -> Double { turning.at(time, go: go) }

    private static let turning = LaunchTurn(startsAfter: 0)

    // MARK: Helpers

    /// Far less than a pixel of a mark. SwiftUI draws what has a transform without an inverse in its full size.
    private static let hidden = 0.001

    public static func scaling(by scale: Double, around middle: CGPoint) -> CGAffineTransform {
        let scale = max(scale, hidden)
        return CGAffineTransform(translationX: middle.x, y: middle.y)
            .scaledBy(x: scale, y: scale)
            .translatedBy(x: -middle.x, y: -middle.y)
    }

    static func share(_ time: Double, _ length: Double) -> Double { min(max(time / length, 0), 1) }

    static func lerp(_ from: Double, _ to: Double, _ x: Double) -> Double { from + (to - from) * x }

    static func smooth(_ from: Double, _ to: Double, _ time: Double) -> Double {
        let k = share(time - from, to - from)
        return k * k * (3 - 2 * k)
    }

    /// A spring from 0 to 1, let go at 0.
    static func spring(_ time: Double, response: Double, damping: Double) -> Double {
        guard time > 0 else { return 0 }
        let w = 2 * .pi / response
        if damping >= 1 { return 1 - (1 + w * time) * exp(-w * time) }
        let d = w * (1 - damping * damping).squareRoot()
        return 1 - exp(-damping * w * time) * (cos(d * time) + damping * w / d * sin(d * time))
    }

    /// y of a cubic curve at `x`. Halving instead of Newton: `turn` is flat at both ends.
    static func curve(_ c: [Double], _ x: Double) -> Double {
        if x <= 0 { return 0 }
        if x >= 1 { return 1 }
        func at(_ a: Double, _ b: Double, _ t: Double) -> Double {
            3 * (1 - t) * (1 - t) * t * a + 3 * (1 - t) * t * t * b + t * t * t
        }
        var low = 0.0
        var high = 1.0
        for _ in 0..<24 {
            let t = (low + high) / 2
            if at(c[0], c[2], t) < x { low = t } else { high = t }
        }
        return at(c[1], c[3], (low + high) / 2)
    }

    static func begin(of ion: Int) -> Double { begin[ion] }
}

/// The turning of the ring: its first round, and the even ones after it while it waits. When the first has slowed down
/// to 900 ms a round the ring keeps that speed, so it never stands still.
private struct LaunchTurn: Equatable, Sendable {
    private typealias M = PocketIonSpec.Motion.Launch
    /// The first round ends here, however late it starts.
    private static let firstRound = M.go + M.turnAfter
    /// Degrees a second.
    private static let roundSpeed = 360 / M.round

    let startsAfter: Double
    /// Where the first round has slowed down to the speed of the next ones.
    private let handover: Double

    init(startsAfter: Double) {
        self.startsAfter = startsAfter
        let step = 0.001
        var from = (startsAfter + Self.firstRound) / 2
        var to = Self.firstRound
        for _ in 0..<16 {
            let middle = (from + to) / 2
            let speed = Self.first(middle + step, startsAfter) - Self.first(middle - step, startsAfter)
            if speed > 2 * step * Self.roundSpeed { from = middle } else { to = middle }
        }
        handover = to
    }

    func at(_ time: Double, go: Double?) -> Double {
        guard let go, time > go else { return waiting(time) }
        let more = M.turnMore * LaunchPlan.curve(PocketIonSpec.Motion.Curve.away, LaunchPlan.share(time - go, M.widen))
        if go <= M.go { return Self.first(time, startsAfter) + more }
        let left = 1 - LaunchPlan.share(time - go, M.turnAfter)
        return waiting(go) + Self.roundSpeed * M.turnAfter / 2 * (1 - left * left) + more
    }

    private func waiting(_ time: Double) -> Double {
        time <= handover
            ? Self.first(time, startsAfter)
            : Self.first(handover, startsAfter) + Self.roundSpeed * (time - handover)
    }

    private static func first(_ time: Double, _ startsAfter: Double) -> Double {
        360 * LaunchPlan.curve(
            PocketIonSpec.Motion.Curve.turn,
            LaunchPlan.share(time - startsAfter, firstRound - startsAfter)
        )
    }
}

/// The ring once it is known when it goes: its size at every moment, and the way of the ions on it.
/// `startRadius` and `startLine`: the launch picture's own. `reach`: from the ring's middle to the farthest corner.
public struct LaunchRing: Equatable, Sendable {
    public let startRadius: Double
    public let startLine: Double
    public let reach: Double
    /// Nil while it waits for the stored data.
    public let go: Double?
    /// How long the ring stands still at first. Only iPhone needs it: the system fades its own picture out over the
    /// first frames, and next to a ring that moves already its still one would show. Everything else keeps its time.
    public var startsAfter: Double { turning.startsAfter }
    private let turning: LaunchTurn

    public init(startRadius: Double, startLine: Double, reach: Double, go: Double?, startsAfter: Double = 0) {
        self.startRadius = startRadius
        self.startLine = startLine
        self.reach = reach
        self.go = go
        turning = LaunchTurn(startsAfter: startsAfter)
    }

    private typealias M = PocketIonSpec.Motion.Launch
    /// Half a frame.
    private static let step = 0.008

    private var pressed: Double { startRadius * Double(M.pressScale) }
    private var end: Double { reach + Double(M.beyond) }

    public func turn(_ time: Double) -> Double { turning.at(time, go: go) }

    /// The prompt's, which is pressed together with the ring.
    public func promptScale(_ time: Double) -> Double {
        LaunchPlan.promptScale(time, go: go, startsAfter: startsAfter)
    }

    public func radius(_ time: Double) -> Double {
        guard let go, time > go else { return startRadius * LaunchPlan.press(time, startsAfter: startsAfter) }
        let x = LaunchPlan.curve(PocketIonSpec.Motion.Curve.widen, LaunchPlan.share(time - go, M.widen))
        return pressed * pow(end / pressed, x)
    }

    public func line(_ time: Double) -> Double {
        guard let go, time > go else { return startLine * LaunchPlan.press(time, startsAfter: startsAfter) }
        let thin = Double(M.line)
        return thin + (startLine * Double(M.pressScale) - thin) * pow(pressed / radius(time), M.lineThins)
    }

    /// When the ring reaches the mark at (`x`, `y`) from its middle, with Home as large as it is then. Nil while the
    /// ring still waits.
    public func landsAt(x: Double, y: Double) -> Double? {
        guard let go else { return nil }
        let far = hypot(x, y)
        func isThere(_ time: Double) -> Bool { radius(time) >= far * LaunchPlan.homeScale(time - go) }
        var to = go
        while !isThere(to), to < go + M.widen { to += Self.step }
        if to == go { return go }
        var from = to - Self.step
        for _ in 0..<8 {
            let middle = (from + to) / 2
            if isThere(middle) { to = middle } else { from = middle }
        }
        return min(to, go + M.widen)
    }

    /// Before go only the computer's ion is there, and it can grow `late`. After an ion has landed there is none.
    public func ionScale(_ ion: Int, _ time: Double, landsAt: Double?, late: Double = 0) -> Double {
        if let landsAt, time >= landsAt { return 0 }
        if ion == 0 { return LaunchPlan.smooth(M.ionFrom, M.ionTo, time - late) }
        guard let go else { return 0 }
        return LaunchPlan.smooth(0, M.ionIn, time - go)
    }

    /// The computer's ion in the ring's gap, before go.
    public func waitingIon(_ time: Double) -> CGPoint {
        at(LaunchPlan.gap + turn(time), radius(time))
    }

    /// Ion number `ion` on its way to the mark at (`x`, `y`) from the ring's middle, which it reaches at `landsAt`.
    /// It goes round at least half a circle, slower and slower.
    public func ion(_ ion: Int, _ time: Double, x: Double, y: Double, landsAt: Double) -> CGPoint {
        guard let go else { return waitingIon(time) }
        let begin = LaunchPlan.gap + turn(min(time, go)) + LaunchPlan.begin(of: ion)
        if time <= go || landsAt <= go { return at(begin, radius(time)) }
        let there = atan2(y, x) * 180 / .pi
        let rest = (there - begin).truncatingRemainder(dividingBy: 360)
        let round = rest < 0 ? rest + 360 : rest
        let way = round < 180 ? round + 360 : round
        let left = 1 - min(max((time - go) / (landsAt - go), 0), 1)
        return at(there - way * pow(left, M.ionSlows), radius(time))
    }

    /// `startPoint` and `endPoint` of an axial gradient layer of `size` that colors the ring round its middle: from lower
    /// left to upper right, turned with the ring. Such a layer stretches its colors with its sides, so on a screen the
    /// two points alone would tilt them; the end is moved to where the stretch puts them right again.
    public func axis(_ time: Double, size: CGSize) -> (start: CGPoint, end: CGPoint) {
        let turn = turn(time)
        let from = at(turn + 135, radius(time))
        let to = at(turn - 45, radius(time))
        let x = to.x - from.x
        let y = to.y - from.y
        let long = x * x + y * y
        let wide = x * x * size.width * size.width + y * y * size.height * size.height
        let start = CGPoint(x: 0.5 + from.x / size.width, y: 0.5 + from.y / size.height)
        guard wide > 0 else { return (start, start) }
        return (start, CGPoint(x: start.x + size.width * x * long / wide, y: start.y + size.height * y * long / wide))
    }

    private func at(_ angle: Double, _ radius: Double) -> CGPoint {
        let a = angle * .pi / 180
        return CGPoint(x: radius * cos(a), y: radius * sin(a))
    }
}
