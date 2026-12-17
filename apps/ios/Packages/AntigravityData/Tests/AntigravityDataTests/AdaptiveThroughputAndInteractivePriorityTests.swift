import XCTest
@testable import AntigravityData

final class AdaptiveThroughputAndInteractivePriorityTests: XCTestCase {

    func testBulkTransferSampleUpdatesThroughputWithoutPollutingControlEwmaRtt() {
        let tracker = AdaptiveNetworkQualityTracker()
        tracker.recordControlRttSample(rttMs: 180)
        tracker.recordControlRttSample(rttMs: 220)
        let rttBefore = tracker.currentControlEwmaRttMs()
        XCTAssertTrue(rttBefore >= 150 && rttBefore <= 250)

        tracker.recordBulkTransferSample(bytes: 16 * 1024 * 1024, elapsedMs: 12_000)

        XCTAssertEqual(tracker.currentControlEwmaRttMs(), rttBefore)
        XCTAssertGreaterThan(tracker.currentThroughputBytesPerSec(), 1_000_000)
        let budget = tracker.classify(
            isReachable: true,
            isExpensiveOrCellular: false,
            isConstrainedLowData: false
        )
        XCTAssertEqual(budget.tier, .excellentWiFi)
    }

    @MainActor
    func testInteractivePriorityAndRecoveryQuietWindowGateBackgroundPreload() {
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(
                storageDirectory: FileManager.default.temporaryDirectory
                    .appendingPathComponent("interactive-priority-\(UUID().uuidString)")
            ),
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore()
        )
        store.isNetworkingSuspended = false
        store.isDeviceNetworkReachable = true
        store.coldStartSettlingUntil = .distantPast
        XCTAssertTrue(store.isDeviceResourceIdleForPreload())

        store.beginInteractivePriorityRequest()
        XCTAssertFalse(store.isDeviceResourceIdleForPreload(), "P0 interactive action must immediately suspend background preload")
        store.endInteractivePriorityRequest()
        XCTAssertTrue(store.isDeviceResourceIdleForPreload())

        store.markRecoveryPreloadQuietWindow(minSeconds: 10.0, maxSeconds: 12.0)
        XCTAssertFalse(store.isDeviceResourceIdleForPreload(), "Staged recovery quiet window must defer background preload")
    }
}
