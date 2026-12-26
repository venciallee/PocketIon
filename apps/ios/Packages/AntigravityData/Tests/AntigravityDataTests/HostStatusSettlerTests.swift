import XCTest
@testable import AntigravityData

/// Kotlin twin: `HostStatusSettlerTest.kt`, same cases.
final class HostStatusSettlerTests: XCTestCase {
    func testACheckNowAndThenChangesNothing() {
        let facts = stride(from: Int64(4_000), through: 60_000, by: 4_000).flatMap { [Fact($0, .behind), Fact($0 + 700, .online)] }
        XCTAssertEqual(changes([Fact(0, .online)] + facts), [Change(0, .online)])
    }

    func testFailingForSixSecondsIsSyncingAndNeverDelayed() {
        XCTAssertEqual(
            changes([Fact(0, .online), Fact(1_000, .late), Fact(7_000, .online)]),
            [Change(0, .online), Change(3_000, .syncing), Change(9_000, .online)]
        )
    }

    func testFailingOnAndOffForFifteenSecondsSaysEachWordOnce() {
        let facts = stride(from: Int64(1_000), through: 15_000, by: 1_000).map { Fact($0, $0 % 2_000 == 0 ? .late : .behind) }
        XCTAssertEqual(
            changes([Fact(0, .online)] + facts),
            [Change(0, .online), Change(3_000, .syncing), Change(12_000, .delayed)]
        )
    }

    func testDelayedNeverGoesBackToSyncing() {
        XCTAssertEqual(
            changes([Fact(0, .late), Fact(11_000, .behind), Fact(14_000, .late), Fact(17_000, .online)]),
            [Change(0, .catchingUp), Change(2_000, .syncing), Change(10_000, .delayed), Change(19_000, .online)]
        )
    }

    func testOnlineForASecondInBetweenKeepsTheWord() {
        XCTAssertEqual(
            changes([Fact(0, .online), Fact(1_000, .behind), Fact(5_000, .online), Fact(6_000, .behind), Fact(9_000, .online)]),
            [Change(0, .online), Change(3_000, .syncing), Change(11_000, .online)]
        )
    }

    func testOfflineForAMomentIsNotShown() {
        XCTAssertEqual(changes([Fact(0, .online), Fact(1_000, .offline), Fact(1_200, .online)]), [Change(0, .online)])
        XCTAssertEqual(
            changes([Fact(0, .online), Fact(1_000, .offline), Fact(5_000, .online)]),
            [Change(0, .online), Change(1_300, .offline), Change(5_000, .online)]
        )
    }

    func testARingStaysForHalfASecond() {
        XCTAssertEqual(
            changes([Fact(0, .offline), Fact(1_000, .trying), Fact(1_100, .online)]),
            [Change(0, .offline), Change(1_000, .trying), Change(1_500, .online)]
        )
    }

    func testTheFirstStateIsShownAtOnce() {
        let first: [(HostFact, HostShown)] = [
            (.online, .online), (.trying, .trying), (.offline, .offline), (.behind, .catchingUp), (.late, .catchingUp)
        ]
        for (fact, shown) in first { XCTAssertEqual(HostStatusSettler().next(fact, now: 0).shown, shown) }
    }

    func testANetworkThatGoesAndComesBackShowsEachStateOnce() {
        XCTAssertEqual(
            changes([Fact(0, .online), Fact(10_000, .offline), Fact(20_000, .trying), Fact(21_000, .behind), Fact(22_000, .online)]),
            [Change(0, .online), Change(10_300, .offline), Change(20_000, .trying), Change(21_000, .catchingUp), Change(22_000, .online)]
        )
    }

    func testEveryWakeUpIsInTheFutureAndNoneIsLeftOnceItIsOver() {
        for first in HostFact.allCases { for second in HostFact.allCases { for third in HostFact.allCases {
            let name = "\(first) \(second) \(third)"
            var settler = HostStatusSettler()
            var now: Int64 = 0
            for (fact, pause) in [(first, Int64(400)), (second, 1_100), (third, 0)] {
                settler = settler.next(fact, now: now)
                if let wakeAt = settler.wakeAtMs { XCTAssertGreaterThan(wakeAt, now, name) }
                now += pause
            }
            var wakeUps = 0
            while let wakeAt = settler.wakeAtMs, wakeUps <= 3 {
                settler = settler.next(third, now: wakeAt)
                wakeUps += 1
            }
            XCTAssertLessThanOrEqual(wakeUps, 3, name)
            if third == .online { XCTAssertEqual(settler.shown, .online, name) }
            XCTAssertNil(settler.wakeAtMs, name)
        } } }
    }

    func testTheWaitsAreThoseOfTheStandard() {
        XCTAssertEqual(
            [HostStatusSettler.showMs, HostStatusSettler.sayMs, HostStatusSettler.lateMs, HostStatusSettler.holdMs],
            [300, 2_000, 10_000, 500]
        )
    }

    private struct Fact { let at: Int64; let fact: HostFact; init(_ at: Int64, _ fact: HostFact) { self.at = at; self.fact = fact } }
    private struct Change: Equatable { let at: Int64; let shown: HostShown; init(_ at: Int64, _ shown: HostShown) { self.at = at; self.shown = shown } }

    /// Feeds `facts` at their times, asks again at every wake-up, and gives each change with its time.
    private func changes(_ facts: [Fact]) -> [Change] {
        var settler = HostStatusSettler()
        var changes: [Change] = []
        func ask(_ fact: HostFact, _ now: Int64) {
            settler = settler.next(fact, now: now)
            if let shown = settler.shown, changes.last?.shown != shown { changes.append(Change(now, shown)) }
        }
        for (index, fact) in facts.enumerated() {
            ask(fact.fact, fact.at)
            let until = index + 1 < facts.count ? facts[index + 1].at : .max
            while let wakeAt = settler.wakeAtMs, wakeAt < until { ask(fact.fact, wakeAt) }
        }
        return changes
    }
}
