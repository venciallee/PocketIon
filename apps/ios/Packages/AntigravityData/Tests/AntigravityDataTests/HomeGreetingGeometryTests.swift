import Foundation
import Testing
@testable import AntigravityData

@Suite("Home greeting: straight line and two-channel fade")
struct HomeGreetingGeometryTests {
    /// 390 pt wide phone, 16 pt margins, "Welcome back, Alex".
    private let board = HomeGreetingGeometry(
        .init(width: 358, helloWidth: 147, helloHeight: 20, titleHeight: 70)
    )

    private func isClose(_ a: CGFloat, _ b: CGFloat, _ tolerance: CGFloat = 0.01) -> Bool {
        abs(a - b) <= tolerance
    }

    @Test
    func positionsAtZeroHalfAndOneFollowTheBoard() {
        // Board y minus 116 (16 under the bar), board x minus 16.
        #expect(isClose(board.badgeLeading, 153))
        #expect(isClose(board.badgeTop, 11))
        #expect(isClose(board.titleTop, 103))
        #expect(isClose(board.titleBottom, 173))

        // p = 0 (large)
        #expect(isClose(board.helloTop(at: 0), 77))
        #expect(isClose(board.helloLeading(at: 0) + 147 / 2, 179))
        #expect(isClose(board.listsTop(at: 0), 187))

        // p = 0.5 (straight line, x = y = p)
        #expect(isClose(board.helloTop(at: 0.5), 38.5))
        #expect(isClose(board.helloLeading(at: 0.5), 52.75))
        #expect(isClose(board.listsTop(at: 0.5), 108.5))

        // p = 1 (small: one line at 16 from edge, lists 10 under it)
        #expect(isClose(board.helloLeading(at: 1), 0))
        #expect(isClose(board.helloTop(at: 1), 0))
        #expect(isClose(board.listsTop(at: 1), 30))
    }

    @Test
    func largeTextWrapsAndListsFollowItsHeight() {
        let wrapped = HomeGreetingGeometry(
            .init(width: 358, helloWidth: 340, helloHeight: 54, titleHeight: 96)
        )
        #expect(isClose(wrapped.smallListsTop, 64))
        for step in 0...100 {
            let p = CGFloat(step) / 100
            let helloBottom = wrapped.helloTop(at: p) + 54
            #expect(wrapped.listsTop(at: p) >= helloBottom + 10 - 0.01, "p \(p)")
        }
    }

    @Test
    func logoScalesBetweenNinetyAndHundredPercent() {
        #expect(isClose(HomeGreetingGeometry.logoScale(for: 0), PocketIonSpec.Motion.Greeting.scale))
        #expect(isClose(HomeGreetingGeometry.logoScale(for: 0.5), 0.95))
        #expect(isClose(HomeGreetingGeometry.logoScale(for: 1), 1))
    }

    @Test
    func gettingSmallKeepsListsClearOfTheBigLineAt60_100_160Ms() {
        var model = HomeGreetingMotionModel(isCompact: false)
        let schedule = model.transition(toCompact: true, at: 0)
        #expect(isClose(CGFloat(schedule.fadeDelay), 0))
        #expect(isClose(CGFloat(schedule.fadeDuration), CGFloat(PocketIonSpec.Motion.Greeting.out)))
        #expect(isClose(CGFloat(schedule.moveDelay), CGFloat(PocketIonSpec.Motion.Greeting.moveAfter)))

        // At 60 ms: move just begins (p = 0), lists are still at largeListsTop (187 >= 173).
        let at60 = model.sample(at: 0.06)
        #expect(isClose(at60.progress, 0))
        #expect(isClose(at60.largeVisibility, 0.4))
        #expect(board.listsTop(at: at60.progress) >= board.titleBottom)

        // At 80 ms: big line still faintly visible (0.2), lists still below titleBottom (180.7 >= 173).
        let at80 = model.sample(at: 0.08)
        #expect(at80.largeVisibility > 0)
        #expect(board.listsTop(at: at80.progress) >= board.titleBottom)

        // At 100 ms & 160 ms: big line is completely gone (visibility 0) so lists never overlap a visible title.
        for ms in [0.10, 0.16] {
            let sample = model.sample(at: ms)
            #expect(sample.largeVisibility == 0, "at \(ms)s big line must be invisible")
            #expect(isClose(sample.logoScale, PocketIonSpec.Motion.Greeting.scale))
        }
    }

    @Test
    func gettingLargeMovesFirstAndBringsBackLogoAndTitleAfter200Ms() {
        var model = HomeGreetingMotionModel(isCompact: true)
        let schedule = model.transition(toCompact: false, at: 0)
        #expect(isClose(CGFloat(schedule.moveDelay), 0))
        #expect(isClose(CGFloat(schedule.fadeDelay), CGFloat(PocketIonSpec.Motion.Greeting.inAfter)))
        #expect(isClose(CGFloat(schedule.fadeDuration), CGFloat(PocketIonSpec.Motion.Greeting.`in`)))

        // At 60, 100, and 160 ms the big line is not visible yet while the lists are moving down.
        for ms in [0.06, 0.10, 0.16] {
            let sample = model.sample(at: ms)
            #expect(sample.largeVisibility == 0, "at \(ms)s big line must still be hidden")
            #expect(sample.progress < 1)
        }
        let at300 = model.sample(at: 0.30)
        #expect(isClose(at300.largeVisibility, 0.5))
        #expect(board.listsTop(at: at300.progress) >= board.titleBottom)
        let at400 = model.sample(at: 0.40)
        #expect(isClose(at400.largeVisibility, 1))
        #expect(isClose(at400.logoScale, 1))
    }

    @Test
    func reversingHalfWaySkipsRestDelayAndTurnsAroundSmoothly() {
        // 1. Small -> Large, reversed mid-flight at 140 ms (before fade-in begins):
        // move must turn around immediately without waiting for moveAfter (60 ms).
        var growing = HomeGreetingMotionModel(isCompact: true)
        growing.transition(toCompact: false, at: 0)
        let beforeFlip = growing.sample(at: 0.14)
        #expect(beforeFlip.progress > 0.1 && beforeFlip.progress < 0.9)
        let reverseToSmall = growing.transition(toCompact: true, at: 0.14)
        #expect(reverseToSmall.moveDelay == 0)
        #expect(isClose(growing.sample(at: 0.14).progress, beforeFlip.progress, 0.001))
        let settledSmall = growing.sample(at: 1.5)
        #expect(isClose(settledSmall.progress, 1, 0.001))
        #expect(settledSmall.largeVisibility == 0)

        // 2. Large -> Small, reversed at 40 ms while still fading out (move hasn't started):
        // fade must turn around immediately without waiting for inAfter (200 ms).
        var shrinking = HomeGreetingMotionModel(isCompact: false)
        shrinking.transition(toCompact: true, at: 0)
        let at40 = shrinking.sample(at: 0.04)
        #expect(isClose(at40.progress, 0))
        #expect(isClose(at40.largeVisibility, 0.6))
        let reverseToLarge = shrinking.transition(toCompact: false, at: 0.04)
        #expect(reverseToLarge.fadeDelay == 0)
        #expect(isClose(CGFloat(reverseToLarge.fadeDuration), 0.08, 0.001))
        #expect(isClose(shrinking.sample(at: 0.04).largeVisibility, 0.6, 0.001))
        #expect(isClose(shrinking.sample(at: 0.12).largeVisibility, 1, 0.001))
    }

    @Test
    func valuesOutsideTheWayAreHeld() {
        #expect(board.helloTop(at: -0.2) == board.helloTop(at: 0))
        #expect(board.helloLeading(at: 1.1) == board.helloLeading(at: 1))
        #expect(board.listsTop(at: -0.5) == board.listsTop(at: 0))
        #expect(board.listsTop(at: 1.5) == board.listsTop(at: 1))
    }
}
