import XCTest
@testable import AntigravityData

final class DeveloperDiagnosticsModelsTests: XCTestCase {

    func testFiveTapUnlockRequiresRapidTapsAndCountdownsAtThreeAndFour() {
        var tracker = DeveloperUnlockTapTracker()
        let t1 = tracker.registerTap(now: 10.0, alreadyUnlocked: false)
        XCTAssertFalse(t1.didUnlockNow)
        XCTAssertFalse(t1.shouldShowCountdown)
        XCTAssertEqual(t1.remainingTaps, 4)

        let t2 = tracker.registerTap(now: 10.4, alreadyUnlocked: false)
        XCTAssertFalse(t2.didUnlockNow)
        XCTAssertFalse(t2.shouldShowCountdown)
        XCTAssertEqual(t2.remainingTaps, 3)

        let t3 = tracker.registerTap(now: 10.8, alreadyUnlocked: false)
        XCTAssertFalse(t3.didUnlockNow)
        XCTAssertTrue(t3.shouldShowCountdown)
        XCTAssertEqual(t3.remainingTaps, 2)

        let t4 = tracker.registerTap(now: 11.2, alreadyUnlocked: false)
        XCTAssertFalse(t4.didUnlockNow)
        XCTAssertTrue(t4.shouldShowCountdown)
        XCTAssertEqual(t4.remainingTaps, 1)

        let t5 = tracker.registerTap(now: 11.5, alreadyUnlocked: false)
        XCTAssertTrue(t5.didUnlockNow)
        XCTAssertEqual(t5.remainingTaps, 0)

        let already = tracker.registerTap(now: 11.7, alreadyUnlocked: true)
        XCTAssertFalse(already.didUnlockNow)
        XCTAssertFalse(already.shouldShowCountdown)

        tracker.reset()
        _ = tracker.registerTap(now: 20.0, alreadyUnlocked: false)
        _ = tracker.registerTap(now: 20.5, alreadyUnlocked: false)
        let expired = tracker.registerTap(now: 23.0, alreadyUnlocked: false)
        XCTAssertEqual(expired.tapCount, 1)
        XCTAssertEqual(expired.remainingTaps, 4)
    }

    func testProtocolLogFilterAndByteFormatter() {
        let entries = [
            "[-2s] NetTransfer done ch=relay method=GetCascadeTrajectorySteps resp=1.5MB t=800ms",
            "[-5s] StepSync BoundedPage(stream) OK steps=25 wireB=24000 t=180ms",
            "[-8s] ChatSend SendMsg ok c#12345678 ch=relay req=2.4KB t=220ms",
            "[-12s] ProxyCommand fail method=GetWorkspaceInfos err=http-504 t=4000ms"
        ]
        XCTAssertEqual(DeveloperProtocolLogFilter.filter(entries, filter: .all, query: "").count, 4)
        XCTAssertEqual(DeveloperProtocolLogFilter.filter(entries, filter: .netTransfer, query: "").count, 1)
        XCTAssertEqual(DeveloperProtocolLogFilter.filter(entries, filter: .stepSync, query: "").count, 1)
        XCTAssertEqual(DeveloperProtocolLogFilter.filter(entries, filter: .chatSend, query: "").count, 1)
        XCTAssertEqual(DeveloperProtocolLogFilter.filter(entries, filter: .error, query: "").count, 1)
        XCTAssertEqual(DeveloperProtocolLogFilter.filter(entries, filter: .all, query: "504").count, 1)

        XCTAssertEqual(DeveloperByteFormatter.format(512), "512B")
        XCTAssertEqual(DeveloperByteFormatter.format(2_048), "2.0KB")
        XCTAssertEqual(DeveloperByteFormatter.format(1_572_864), "1.5MB")

        let cache = DeveloperCacheHitCountersSnapshot(l1Hits: 9, l2Hits: 1, misses: 0)
        XCTAssertEqual(cache.hitRatePercent, 100)
    }
}
