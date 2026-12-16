import Observation
import os
import XCTest
@testable import AntigravityData

@MainActor
final class SyncRelayHostsBatchTests: XCTestCase {

    func testSyncRelayInstancesBatchesHostsMutationIntoSingleObservationAndSkipsUnchangedHeartbeats() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let instances = [
            RelayInstanceInfo(uuid: "relay-uuid-1", name: "MacBook-Pro", version: "v2.32.0", status: .connected),
            RelayInstanceInfo(uuid: "relay-uuid-2", name: "Mac-Studio", version: "v2.32.0", status: .connected),
            RelayInstanceInfo(uuid: "relay-uuid-3", name: "Linux-Build", version: "v2.32.0", status: .connected)
        ]

        let hostsChangeCount = OSAllocatedUnfairLock(initialState: 0)
        withObservationTracking {
            _ = store.hosts
        } onChange: {
            hostsChangeCount.withLock { $0 += 1 }
        }

        store.syncRelayInstancesToHosts(
            instances,
            latencyMs: 28,
            preferredActiveInstance: instances[0],
            persistKeychainIfChanged: false
        )

        XCTAssertEqual(hostsChangeCount.withLock { $0 }, 1, "Multiple relay instances should commit to `hosts` in a single batched write")
        XCTAssertTrue(store.hosts.contains(where: { $0.instanceId == "relay-uuid-1" && $0.isOnline }))
        XCTAssertTrue(store.hosts.contains(where: { $0.instanceId == "relay-uuid-2" && $0.isOnline }))
        XCTAssertTrue(store.hosts.contains(where: { $0.instanceId == "relay-uuid-3" && $0.isOnline }))
        XCTAssertEqual(store.activeHost.instanceId, "relay-uuid-1")

        // Identical heartbeat snapshot must emit zero `@Observable` invalidations.
        let heartbeatHostsChanged = OSAllocatedUnfairLock(initialState: false)
        let heartbeatActiveHostChanged = OSAllocatedUnfairLock(initialState: false)
        let heartbeatRelayListChanged = OSAllocatedUnfairLock(initialState: false)

        withObservationTracking {
            _ = store.hosts
        } onChange: {
            heartbeatHostsChanged.withLock { $0 = true }
        }
        withObservationTracking {
            _ = store.activeHost
        } onChange: {
            heartbeatActiveHostChanged.withLock { $0 = true }
        }
        withObservationTracking {
            _ = store.availableRelayInstances
        } onChange: {
            heartbeatRelayListChanged.withLock { $0 = true }
        }

        store.syncRelayInstancesToHosts(
            instances,
            latencyMs: 28,
            preferredActiveInstance: nil,
            persistKeychainIfChanged: false
        )

        XCTAssertFalse(heartbeatHostsChanged.withLock { $0 }, "Unchanged heartbeat must not invalidate `hosts`")
        XCTAssertFalse(heartbeatActiveHostChanged.withLock { $0 }, "Unchanged heartbeat must not invalidate `activeHost`")
        XCTAssertFalse(heartbeatRelayListChanged.withLock { $0 }, "Unchanged heartbeat must not invalidate `availableRelayInstances`")

        // Dropping a peer from the roster marks it offline in a single batched `hosts` write.
        let offlineChangeCount = OSAllocatedUnfairLock(initialState: 0)
        withObservationTracking {
            _ = store.hosts
        } onChange: {
            offlineChangeCount.withLock { $0 += 1 }
        }

        store.syncRelayInstancesToHosts(
            [instances[0], instances[1]],
            latencyMs: 28,
            preferredActiveInstance: nil,
            persistKeychainIfChanged: false
        )

        XCTAssertEqual(offlineChangeCount.withLock { $0 }, 1)
        XCTAssertEqual(store.hosts.first(where: { $0.instanceId == "relay-uuid-3" })?.isOnline, false)
    }

    func testReorderedOrTimestampOnlyRelayHeartbeatEmitsZeroInvalidations() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let t1 = Date(timeIntervalSince1970: 1_700_000_000)
        let t2 = Date(timeIntervalSince1970: 1_700_000_060)
        let initial = [
            RelayInstanceInfo(uuid: "relay-a", name: "Host-A", version: "v2.39.0", status: .connected, updatedAt: t1),
            RelayInstanceInfo(uuid: "relay-b", name: "Host-B", version: "v2.39.0", status: .idle, updatedAt: t1)
        ]
        store.syncRelayInstancesToHosts(
            initial,
            latencyMs: 32,
            preferredActiveInstance: initial[0],
            persistKeychainIfChanged: false
        )

        let relayListChanged = OSAllocatedUnfairLock(initialState: false)
        let activeHostChanged = OSAllocatedUnfairLock(initialState: false)
        let hostsChanged = OSAllocatedUnfairLock(initialState: false)
        withObservationTracking { _ = store.availableRelayInstances } onChange: { relayListChanged.withLock { $0 = true } }
        withObservationTracking { _ = store.activeHost } onChange: { activeHostChanged.withLock { $0 = true } }
        withObservationTracking { _ = store.hosts } onChange: { hostsChanged.withLock { $0 = true } }

        // Same instances returned in opposite order with newer heartbeat `updatedAt` and latency jitter
        let reorderedNewer = [
            RelayInstanceInfo(uuid: "relay-b", name: "Host-B", version: "v2.39.0", status: .idle, updatedAt: t2),
            RelayInstanceInfo(uuid: "relay-a", name: "Host-A", version: "v2.39.0", status: .connected, updatedAt: t2)
        ]
        store.syncRelayInstancesToHosts(
            reorderedNewer,
            latencyMs: 47,
            preferredActiveInstance: nil,
            persistKeychainIfChanged: false
        )

        XCTAssertFalse(relayListChanged.withLock { $0 }, "Reordered or timestamp-only relay heartbeats must not invalidate `availableRelayInstances`")
        XCTAssertFalse(activeHostChanged.withLock { $0 }, "Latency-only heartbeat jitter must not invalidate `activeHost`")
        XCTAssertFalse(hostsChanged.withLock { $0 }, "Latency-only heartbeat jitter must not invalidate `hosts`")
    }

    func testRecordKnownCloudIdsSkipsRedundantObservableInvalidationsWhenAlreadyKnown() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let cloudSummaryA = CascadeSummary(
            cascadeId: "cloud-cas-001",
            title: "Cloud Task A",
            projectSlug: "demo-cloud",
            workspaceUri: "cloud://demo-cloud",
            status: .done,
            stepCount: 8,
            updatedAt: Date(),
            isCloud: true
        )
        let cloudSummaryB = CascadeSummary(
            cascadeId: "cloud-cas-002",
            title: "Cloud Task B",
            projectSlug: "demo-cloud",
            workspaceUri: "cloud://demo-cloud",
            status: .inProgress,
            stepCount: 4,
            updatedAt: Date(),
            isCloud: true
        )

        // First recording populates the set in a single batched mutation.
        let initialMutationCount = OSAllocatedUnfairLock(initialState: 0)
        withObservationTracking {
            _ = store.knownCloudCascadeIds
        } onChange: {
            initialMutationCount.withLock { $0 += 1 }
        }
        store.recordKnownCloudIds(from: [cloudSummaryA, cloudSummaryB])
        XCTAssertEqual(initialMutationCount.withLock { $0 }, 1)
        XCTAssertTrue(store.knownCloudCascadeIds.contains("cloud-cas-001"))
        XCTAssertTrue(store.knownCloudCascadeIds.contains("cloud-cas-002"))

        // Re-recording the exact same cloud summaries (as happens on every summary sync tick)
        // must fire ZERO `@Observable` invalidations on `knownCloudCascadeIds`.
        let redundantMutationCount = OSAllocatedUnfairLock(initialState: 0)
        withObservationTracking {
            _ = store.knownCloudCascadeIds
        } onChange: {
            redundantMutationCount.withLock { $0 += 1 }
        }
        store.recordKnownCloudIds(from: [cloudSummaryA, cloudSummaryB])
        XCTAssertEqual(redundantMutationCount.withLock { $0 }, 0)
    }
}
