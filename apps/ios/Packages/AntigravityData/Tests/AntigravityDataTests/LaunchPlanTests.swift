import Foundation
import QuartzCore
import Testing
@testable import AntigravityData

/// The twin of `LaunchPlanTest.kt`: the same cases and the same reference numbers. Times are in milliseconds here.
@Suite("Launch: the plan of the ring, its ions and Home")
struct LaunchPlanTests {
    private let width = 390.0
    private let height = 844.0

    private func ring(go: Double?) -> LaunchRing {
        LaunchRing(startRadius: 24.6, startLine: 6.6, reach: hypot(width, height) / 2, go: go.map { $0 / 1_000 })
    }

    private func show(
        isFirst: Bool = true,
        startedInBackground: Bool = false,
        isStaged: Bool = false,
        page: LaunchPage = .home,
        reduceMotion: Bool = false
    ) -> LaunchShow {
        LaunchShow.of(
            isFirst: isFirst,
            startedInBackground: startedInBackground,
            isStaged: isStaged,
            page: page,
            reduceMotion: reduceMotion
        )
    }

    private func rows(_ count: Int) -> [LaunchMark] {
        (0...count).map { LaunchMark(order: $0, x: 40, y: 80 * Double($0), kind: .dot) }
    }

    private func isNear(_ expected: Double, _ actual: Double, _ within: Double) -> Bool {
        abs(expected - actual) <= within
    }

    // MARK: What a start shows

    @Test
    func whatAStartShows() {
        #expect(show() == .open)
        #expect(show(page: .welcome) == .open)
        #expect(show(page: .other) == .fade)
        #expect(show(reduceMotion: true) == .fade)
        #expect(show(isFirst: false) == .nothing)
        #expect(show(startedInBackground: true) == .nothing)
        #expect(show(isStaged: true) == .nothing)
        #expect(show(isFirst: false, page: .other, reduceMotion: true) == .nothing)
    }

    @Test
    func itGoesWithTheStoredData() {
        #expect(LaunchPlan.goAt(show: .open, readyAt: 0.05) == 0.3)
        #expect(LaunchPlan.goAt(show: .open, readyAt: 0.5) == 0.5)
        #expect(LaunchPlan.goAt(show: .open, readyAt: nil) == 0.8)
        #expect(LaunchPlan.goAt(show: .open, readyAt: 2) == 0.8)
        #expect(LaunchPlan.goAt(show: .fade, readyAt: 0.05) == 0.05)
        #expect(LaunchPlan.goAt(show: .fade, readyAt: nil) == 0.8)
    }

    @Test
    func onlyWhatWaitsGetsAnIon() {
        #expect(LaunchPlan.ions(rows(0), page: .home).map(\.order) == [0])
        #expect(LaunchPlan.ions(rows(1), page: .home).map(\.order) == [0, 1])
        #expect(LaunchPlan.ions(rows(5).reversed(), page: .home).map(\.order) == [0, 1, 2, 3])
        #expect(LaunchPlan.ions(Array(rows(5).dropFirst()), page: .home).map(\.order) == [1, 2, 3])
        #expect(LaunchPlan.ions(rows(5), page: .welcome).isEmpty)
        #expect(LaunchPlan.ions(rows(5), page: .other).isEmpty)
    }

    // MARK: The ring

    @Test
    func theRingIsPressedThenOpensPastTheCorners() {
        let ring = ring(go: 300)
        #expect(isNear(24.6, ring.radius(0), 0.001))
        #expect(isNear(6.6, ring.line(0), 0.001))
        #expect(isNear(22.14, ring.radius(0.24), 0.001))
        #expect(isNear(22.14, ring.radius(0.3), 0.001))
        #expect(isNear(5.94, ring.line(0.3), 0.001))
        #expect(isNear(hypot(width, height) / 2 + 24, ring.radius(1), 0.01))
        #expect((1.5...2).contains(ring.line(1)))
        let radii = stride(from: 0.3, through: 1, by: 0.004).map { ring.radius($0) }
        #expect(radii == radii.sorted())
        #expect(!LaunchPlan.isOpen(0.699))
        #expect(LaunchPlan.isOpen(0.7))
        #expect(LaunchPlan.isDone(1))
    }

    @Test
    func oneRoundAndTwoHundredDegreesMore() {
        #expect(isNear(0, LaunchPlan.turn(0, go: 0.3), 0.001))
        #expect(isNear(180, LaunchPlan.turn(0.18, go: 0.3), 0.1))
        #expect(isNear(560, LaunchPlan.turn(1, go: 0.3), 0.01))
    }

    @Test(arguments: [300, 301, 340, 420, 500, 799, 800])
    func theRingNeverStopsOrJumpsWhereverItGoes(go: Int) {
        var before = LaunchPlan.turn(0, go: nil)
        for ms in 1...(go + 700) {
            let now = LaunchPlan.turn(Double(ms) / 1_000, go: ms <= go ? nil : Double(go) / 1_000)
            #expect(now >= before - 0.01, "goes back at \(ms)")
            #expect(now - before < 4, "jumps at \(ms): \(now - before)")
            if (60...go).contains(ms) { #expect(now - before > 0.35, "stands still at \(ms): \(now - before)") }
            before = now
        }
        #expect(isNear(360, LaunchPlan.turn(1.7, go: nil) - LaunchPlan.turn(0.8, go: nil), 0.1))
    }

    // MARK: The ions

    @Test(arguments: [300.0, 500, 800])
    func everyIonEndsAtItsMark(go: Double) throws {
        let x = width / 2
        let y = height / 2
        let edges = [(-x, -y), (0, -y), (x, -y), (x, 0), (x, y), (0, y), (-x, y), (-x, 0)]
        for (n, (markX, markY)) in edges.enumerated() {
            for ion in 0...3 {
                let ring = ring(go: go)
                let lands = try #require(ring.landsAt(x: markX, y: markY))
                #expect(lands > go / 1_000 && lands < go / 1_000 + 0.7, "mark \(n) lands at \(lands)")
                let scale = LaunchPlan.homeScale(lands - go / 1_000)
                let last = ring.ion(ion, lands, x: markX, y: markY, landsAt: lands)
                #expect(isNear(markX * scale, last.x, 0.6), "mark \(n), ion \(ion), x")
                #expect(isNear(markY * scale, last.y, 0.6), "mark \(n), ion \(ion), y")
                #expect(ring.ionScale(ion, lands, landsAt: lands) == 0)
            }
        }
    }

    @Test
    func anIonStaysOnTheRingAndGoesRoundOneWay() throws {
        let ring = ring(go: 300)
        let lands = try #require(ring.landsAt(x: -154, y: -180))
        for ion in 0...3 {
            var before: CGPoint?
            var way = 0.0
            for time in stride(from: 0.3, through: lands, by: 0.002) {
                let now = ring.ion(ion, time, x: -154, y: -180, landsAt: lands)
                #expect(isNear(ring.radius(time), hypot(now.x, now.y), 0.01), "off the ring at \(time)")
                if let last = before {
                    let step = atan2(last.x * now.y - last.y * now.x, last.x * now.x + last.y * now.y) * 180 / .pi
                    #expect(step >= -0.01, "goes back at \(time)")
                    way += step
                }
                before = now
            }
            #expect((175.0...540).contains(way), "ion \(ion) goes \(way) degrees")
        }
    }

    @Test
    func theComputersIonWaitsInTheGapAndTheOthersComeAtGo() throws {
        let waiting = ring(go: nil)
        #expect(waiting.ionScale(0, 0.04, landsAt: nil) == 0)
        #expect(waiting.ionScale(0, 0.18, landsAt: nil) == 1)
        #expect(waiting.ionScale(1, 0.7, landsAt: nil) == 0)
        #expect(waiting.landsAt(x: 10, y: 10) == nil)
        let start = waiting.waitingIon(0)
        // The middle of the gap: 52.5 degrees above three o'clock.
        #expect(isNear(24.6 * 0.60876, start.x, 0.01))
        #expect(isNear(-24.6 * 0.79335, start.y, 0.01))

        let going = ring(go: 500)
        let still = waiting.waitingIon(0.5)
        let lands = try #require(going.landsAt(x: -60, y: -340))
        let leaving = going.ion(0, 0.5, x: -60, y: -340, landsAt: lands)
        #expect(isNear(still.x, leaving.x, 0.01))
        #expect(isNear(still.y, leaving.y, 0.01))
        #expect(going.ionScale(2, 0.5, landsAt: 0.9) == 0)
        #expect(isNear(1, going.ionScale(2, 0.61, landsAt: 0.9), 0.000_001))
        let places = (0...3).map { going.ion($0, 0.5, x: 0, y: -300, landsAt: 0.9) }
        for a in places.indices {
            for b in 0..<a {
                #expect(hypot(places[a].x - places[b].x, places[a].y - places[b].y) > 8, "ions \(a) and \(b) touch")
            }
        }
    }

    @Test
    func aMarkIsHiddenUntilItsIonIsThere() {
        for kind in LaunchMarkKind.allCases {
            #expect(LaunchPlan.markScale(kind, sinceLanding: -0.001) == 0)
            #expect(isNear(1, LaunchPlan.markScale(kind, sinceLanding: 1), 0.005))
        }
        #expect(isNear(1, LaunchPlan.markScale(.dot, sinceLanding: 0), 0.001))
        #expect(isNear(1.5, LaunchPlan.markScale(.dot, sinceLanding: 0.13), 0.001))
        #expect(isNear(1, LaunchPlan.markScale(.dot, sinceLanding: 0.26), 0.001))
        #expect(isNear(0.35, LaunchPlan.markScale(.icon, sinceLanding: 0), 0.001))
    }

    /// SwiftUI draws a view in its full size when its transform can't be inverted. A mark would be there before its ion.
    @Test
    func whatIsHiddenIsStillATransform() {
        let hidden = LaunchPlan.scaling(by: 0, around: CGPoint(x: 8, y: 8))
        #expect(hidden.a * hidden.d - hidden.b * hidden.c > 0)
        let mark = CGRect(x: 0, y: 0, width: 16, height: 16).applying(hidden)
        #expect(mark.width < 0.1)
        #expect(isNear(8, mark.midX, 0.001))
        #expect(LaunchPlan.scaling(by: 0.9, around: .zero).a == 0.9)
    }

    // MARK: Home and the launch picture

    @Test
    func homeGrowsAndTheLaunchPictureLeaves() {
        #expect(isNear(0.9, LaunchPlan.homeScale(0.1), 0.000_001))
        #expect(isNear(1, LaunchPlan.homeScale(1), 0.0002))
        #expect(LaunchPlan.badgeTurn(0.1) == -360)
        #expect(isNear(0, LaunchPlan.badgeTurn(0.9), 0.000_001))
        #expect(LaunchPlan.colour(0.16) == 1)
        #expect(LaunchPlan.colour(0.32) == 0)
        #expect(LaunchPlan.words(0.14) == 0)
        #expect(LaunchPlan.prompt(0.12) == 0)
        #expect(isNear(0.9, LaunchPlan.promptScale(0.3, go: 0.3), 0.001))
        #expect(isNear(0.4, LaunchPlan.promptScale(0.42, go: 0.3), 0.001))
        #expect(LaunchPlan.fade(0) == 1)
        #expect(LaunchPlan.fade(0.2) == 0)
        #expect(LaunchPlan.holeClear(sameAppearance: true) == 0.84)
        #expect(LaunchPlan.holeClear(sameAppearance: false) == 0.975)
    }

    /// The same numbers are in `LaunchPlanTest.kt`: a screen of 390 x 844, a mark 154 left of the middle and 180 above it.
    @Test
    func theNumbersOfBothPlatforms() throws {
        let ring = ring(go: 300)
        // ms, radius, line, turn, Home, ring of the badge
        let shown: [(Double, Double, Double, Double, Double, Double)] = [
            (320, 23.253, 5.769, 373.625, 0.9, -360),
            (400, 32.044, 4.803, 450.483, 0.9, -360),
            (500, 72.598, 3.217, 507.914, 0.931, -198.319),
            (700, 318.805, 2.026, 548.397, 0.992, -47.768),
        ]
        for (ms, radius, line, turn, home, badge) in shown {
            let time = ms / 1_000
            #expect(isNear(radius, ring.radius(time), 0.02), "radius at \(ms)")
            #expect(isNear(line, ring.line(time), 0.002), "line at \(ms)")
            #expect(isNear(turn, LaunchPlan.turn(time, go: 0.3), 0.02), "turn at \(ms)")
            #expect(isNear(home, LaunchPlan.homeScale(time - 0.3), 0.001), "Home at \(ms)")
            #expect(isNear(badge, LaunchPlan.badgeTurn(time - 0.3), 0.02), "badge at \(ms)")
        }

        let lands = try #require(ring.landsAt(x: -154, y: -180))
        #expect(isNear(633.17, lands * 1_000, 0.1))
        #expect(isNear(721.36, try #require(ring.landsAt(x: -60, y: -340)) * 1_000, 0.1))
        let places = [(25.35, 7.80), (-24.52, -10.12), (12.95, 23.15), (-10.75, -24.25)]
        for (ion, (x, y)) in places.enumerated() {
            let at = ring.ion(ion, 0.36, x: -154, y: -180, landsAt: lands)
            #expect(isNear(x, at.x, 0.05), "ion \(ion), x")
            #expect(isNear(y, at.y, 0.05), "ion \(ion), y")
        }

        #expect(isNear(490.20, LaunchPlan.turn(0.65, go: nil), 0.05))
        #expect(isNear(547.46, LaunchPlan.turn(0.7, go: 0.65), 0.05))
        #expect(isNear(702.20, LaunchPlan.turn(1.35, go: 0.65), 0.05))
        #expect(isNear(4.72, self.ring(go: nil).waitingIon(0.65).x, 0.03))
        #expect(isNear(21.63, self.ring(go: nil).waitingIon(0.65).y, 0.03))
        for (ms, scale) in [(100.0, 0.809), (200, 1.0788), (400, 0.9915)] {
            #expect(isNear(scale, LaunchPlan.markScale(.icon, sinceLanding: ms / 1_000), 0.001), "icon after \(ms)")
        }
    }

    /// Only on iPhone: the system's own picture still fades out over the first frames. What the ring misses it makes up
    /// for in its first round.
    @Test(arguments: [0.3, 0.52, 0.8])
    func theRingCanStandStillAtFirstWithoutGoingLater(go: Double) throws {
        let after = PocketIonSpec.Motion.Launch.ringAfter
        func ring(go: Double?) -> LaunchRing {
            LaunchRing(startRadius: 24.6, startLine: 6.6, reach: hypot(width, height) / 2, go: go, startsAfter: after)
        }
        for time in [0, after / 2, after] {
            #expect(ring(go: nil).turn(time) == 0)
            #expect(ring(go: nil).radius(time) == 24.6)
            #expect(ring(go: nil).line(time) == 6.6)
            #expect(ring(go: nil).promptScale(time) == 1)
        }
        #expect(ring(go: nil).turn(after + 0.05) > 1)

        // At go nothing jumps, and from there on the ring is as large as without the wait.
        let waiting = ring(go: nil)
        let gone = ring(go: go)
        #expect(isNear(waiting.turn(go), gone.turn(go + 0.0001), 0.3))
        #expect(isNear(waiting.radius(go), gone.radius(go + 0.0001), 0.1))
        #expect(isNear(waiting.promptScale(go), gone.promptScale(go + 0.0001), 0.003))
        let usual = LaunchRing(startRadius: 24.6, startLine: 6.6, reach: hypot(width, height) / 2, go: go)
        #expect(gone.radius(go + 0.2) == usual.radius(go + 0.2))
        #expect(isNear(usual.promptScale(go), waiting.promptScale(go), 0.000_1))
        if go == 0.3 {
            #expect(isNear(0.95, waiting.promptScale((after + 0.24) / 2), 0.000_1))
            #expect(isNear(usual.turn(0.36), gone.turn(0.36), 0.000_1))
            #expect(isNear(usual.turn(0.7), gone.turn(0.7), 0.000_1))
        }
        var before = 0.0
        for ms in Int(after * 1_000) + 1...Int(go * 1_000) + 700 {
            let now = gone.turn(Double(ms) / 1_000)
            #expect(now >= before - 0.01, "goes back at \(ms)")
            #expect(now - before < 5, "jumps at \(ms): \(now - before)")
            before = now
        }
        let landsAt = try #require(gone.landsAt(x: -154, y: -180))
        #expect(landsAt == usual.landsAt(x: -154, y: -180))
        let last = gone.ion(0, landsAt, x: -154, y: -180, landsAt: landsAt)
        #expect(isNear(atan2(-180, -154), atan2(last.y, last.x), 0.001))
    }

    /// Only on iPhone: a gradient layer as tall as a screen tilts its colors. The ring must have the ones a square
    /// layer gives it, like the picture the system shows before.
    @Test(arguments: [0.0, 0.17, 0.5])
    func theRingsColorsAreNotTiltedByTheScreen(time: Double) throws {
        let ring = LaunchRing(startRadius: 30, startLine: 6, reach: 100, go: nil)
        let angles = Array(stride(from: 0.0, to: 360, by: 30))
        let onSquare = try grays(of: ring, time: time, size: CGSize(width: 174, height: 174), at: angles)
        let onScreen = try grays(of: ring, time: time, size: CGSize(width: 80, height: 174), at: angles)
        for (angle, (square, screen)) in zip(angles, zip(onSquare, onScreen)) {
            #expect(abs(square - screen) < 0.03, "at \(angle) degrees")
        }

        // Lower left is the start, upper right the end, and across the middle it is the same.
        let turn = LaunchPlan.turn(time, go: nil)
        let ends = try grays(of: ring, time: time, size: CGSize(width: 80, height: 174), at: [135, 45, 225, -45].map { $0 + turn })
        #expect(ends[0] < ends[1] - 0.3)
        #expect(abs(ends[1] - ends[2]) < 0.05)
        #expect(ends[2] < ends[3] - 0.3)
    }

    /// The ring's gradient from black to white, read on the ring.
    private func grays(of ring: LaunchRing, time: Double, size: CGSize, at angles: [Double]) throws -> [Double] {
        let layer = CAGradientLayer()
        layer.frame = CGRect(origin: .zero, size: size)
        layer.colors = [CGColor(gray: 0, alpha: 1), CGColor(gray: 1, alpha: 1)]
        (layer.startPoint, layer.endPoint) = ring.axis(time, size: size)

        let width = Int(size.width)
        let height = Int(size.height)
        var pixels = [UInt8](repeating: 0, count: width * height)
        try pixels.withUnsafeMutableBytes { bytes in
            let context = try #require(CGContext(
                data: bytes.baseAddress,
                width: width,
                height: height,
                bitsPerComponent: 8,
                bytesPerRow: width,
                space: CGColorSpaceCreateDeviceGray(),
                bitmapInfo: CGImageAlphaInfo.none.rawValue
            ))
            layer.render(in: context)
        }
        return angles.map { angle in
            let x = size.width / 2 + ring.radius(time) * cos(angle * .pi / 180)
            let y = size.height / 2 + ring.radius(time) * sin(angle * .pi / 180)
            // The context counts its rows from below, like the layer.
            return Double(pixels[(height - 1 - Int(y)) * width + Int(x)]) / 255
        }
    }
}
