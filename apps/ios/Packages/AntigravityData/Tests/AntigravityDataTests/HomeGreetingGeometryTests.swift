import Foundation
import Testing
@testable import AntigravityData

@Suite("Home greeting: one path from large to small")
struct HomeGreetingGeometryTests {
    /// 390 pt wide phone, 16 pt margins, "Welcome back, Alex".
    private let board = HomeGreetingGeometry(
        .init(width: 358, helloWidth: 147, helloHeight: 20, titleHeight: 70, countsHeight: 22)
    )

    private func isClose(_ a: CGFloat, _ b: CGFloat, _ tolerance: CGFloat = 0.01) -> Bool {
        abs(a - b) <= tolerance
    }

    @Test
    func bothEndsStandWhereTheBoardPutsThem() {
        // Board y minus 116 (16 under the buttons of the bar, where every page starts), board x minus 16.
        #expect(isClose(board.badgeLeading(at: 0), 153))
        #expect(isClose(board.badgeTop(at: 0), 11))
        #expect(isClose(board.badgeSide(at: 0), 52))
        #expect(isClose(board.helloTop(at: 0), 77))
        #expect(isClose(board.helloLeading(at: 0) + 147 / 2, 179))
        #expect(isClose(board.titleTop, 103))
        #expect(isClose(board.listsTop(at: 0), 187))

        #expect(isClose(board.badgeLeading(at: 1), 0))
        #expect(isClose(board.badgeTop(at: 1), 0))
        #expect(isClose(board.badgeSide(at: 1), 40))
        #expect(isClose(board.helloLeading(at: 1), 52))
        #expect(isClose(board.helloTop(at: 1), 0))
        #expect(isClose(board.countsTop(at: 1), 20))
        #expect(isClose(board.listsTop(at: 1), 52))
    }

    @Test
    func aUsualNameTakesTheBoardsPath() {
        #expect(isClose(board.helloRise, 4))
        for step in 0...20 {
            let p = CGFloat(step) / 20
            #expect(isClose(board.helloTop(at: p), 77 - 77 * pow(p, 4)))
            #expect(isClose(board.listsTop(at: p), 187 - 135 * p, 0.05), "lists at \(p)")
        }
    }

    @Test
    func opacitiesFollowTheBoard() {
        #expect(HomeGreetingGeometry.titleOpacity(at: 0) == 1)
        #expect(isClose(HomeGreetingGeometry.titleOpacity(at: 0.15), 0.5))
        #expect(HomeGreetingGeometry.titleOpacity(at: 0.3) == 0)
        #expect(HomeGreetingGeometry.countsOpacity(at: 0.72) == 0)
        #expect(isClose(HomeGreetingGeometry.countsOpacity(at: 0.86), 0.5))
        #expect(HomeGreetingGeometry.countsOpacity(at: 1) == 1)
    }

    @Test(arguments: [CGFloat(288), 343, 358, 398, 700])
    func theTextNeverTouchesTheBadgeOrTheLists(width: CGFloat) {
        let shares: [CGFloat] = [0.2, 0.4, 0.6, 0.8, 1]
        for share in shares {
            for scale in [CGFloat(1), 1.2, 1.6] {
                let helloWidth = (width - HomeGreetingGeometry.smallTextLeading) * share
                let geometry = HomeGreetingGeometry(
                    .init(
                        width: width,
                        helloWidth: helloWidth,
                        helloHeight: 20 * scale,
                        titleHeight: 70,
                        countsHeight: 22 * scale
                    )
                )
                for step in 0...400 {
                    let p = CGFloat(step) / 400
                    let badgeRight = geometry.badgeLeading(at: p) + geometry.badgeSide(at: p)
                    let badgeBottom = geometry.badgeTop(at: p) + geometry.badgeSide(at: p)
                    let isBeside = geometry.helloLeading(at: p) >= badgeRight
                    let isBelow = geometry.helloTop(at: p) >= badgeBottom - 0.5
                    #expect(isBeside || isBelow, "width \(width) share \(share) p \(p)")
                    let helloBottom = geometry.helloTop(at: p) + 20 * scale
                    #expect(geometry.listsTop(at: p) >= helloBottom - 0.01, "width \(width) share \(share) p \(p)")
                    #expect(geometry.helloLeading(at: p) + helloWidth <= width + 0.01)
                }
            }
        }
    }

    @Test
    func listsOnlyMoveOneWay() {
        for share in [CGFloat(0.4), 0.7, 1] {
            let geometry = HomeGreetingGeometry(
                .init(width: 358, helloWidth: 306 * share, helloHeight: 24, titleHeight: 70, countsHeight: 26)
            )
            var last = geometry.listsTop(at: 0)
            for step in 1...200 {
                let next = geometry.listsTop(at: CGFloat(step) / 200)
                #expect(next <= last + 0.6, "share \(share) step \(step)")
                last = next
            }
        }
    }

    @Test
    func valuesOutsideTheWayAreHeld() {
        #expect(board.helloTop(at: -0.2) == board.helloTop(at: 0))
        #expect(board.helloLeading(at: 1.1) == board.helloLeading(at: 1))
    }
}
