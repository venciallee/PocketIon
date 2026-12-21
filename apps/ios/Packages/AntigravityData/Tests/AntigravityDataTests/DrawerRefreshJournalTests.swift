import Foundation
import XCTest
@testable import AntigravityData

final class DrawerRefreshJournalTests: XCTestCase {
    @MainActor
    func testManualPullJoiningAutomaticFailureSurvivesRestartWithoutPayload() async {
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: directory) }
        let file = directory.appendingPathComponent("trace")
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let host = RemoteHostInstance(instanceId: "sample-private-id", hostname: "private-host",
            channel: .cloudRelay, endpointURL: URL(string: "https://example.org")!, isOnline: true)
        let store = AntigravitySessionStore(hosts: [host], activeHost: host,
            projectionStore: LocalProjectionStore(storageDirectory: directory))
        store.refreshJournal = DrawerRefreshJournal(file: file)
        store.selectedHostScope = .localHost(id: host.instanceId, name: host.hostname)
        store.isLiveBackendConnected = true
        var calls = 0
        store.hostRefreshExecutorOverrideForTesting = { _ in
            calls += 1
            throw AntigravityRPCError.httpError(statusCode: 504, body: "private-body")
        }
        let auto = store.ensureInFlightHostRefreshTask(store.selectedHostScope, forceFullSync: true)
        await store.refreshFromDrawerPull()
        _ = await auto.value
        XCTAssertEqual(calls, 1)
        await store.refreshJournal.drain()
        let restored = DrawerRefreshJournal(file: file)
        await restored.drain()
        let report = restored.report()
        for expected in ["pull scope=h#", "join task=", "forced=true requested=true", "error=rpc-504", "pull-end reachable=false"] {
            XCTAssertTrue(report.contains(expected), report)
        }
        XCTAssertFalse(report.contains("private"))
        XCTAssertEqual(DrawerRefreshJournal.tag("hello"), "h#4f9f2cab")
    }

    @MainActor
    func testPriorTaskCannotRemoveReplacementAfterCancellation() async {
        let host = RemoteHostInstance(instanceId: "demo", hostname: "demo",
            channel: .cloudRelay, endpointURL: URL(string: "https://example.org")!, isOnline: true)
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: directory) }
        let store = AntigravitySessionStore(hosts: [host], activeHost: host,
            projectionStore: LocalProjectionStore(storageDirectory: directory))
        store.refreshJournal = DrawerRefreshJournal(file: directory.appendingPathComponent("trace"))
        let scope = AgentsHostFilterScope.localHost(id: host.instanceId, name: host.hostname)
        var continuation: CheckedContinuation<Void, Never>?
        store.hostRefreshExecutorOverrideForTesting = { _ in
            if Task.isCancelled { throw CancellationError() }
            await withCheckedContinuation { continuation = $0 }
            return ScopedWorkspaceSyncResult(workspaces: [], summaries: [])
        }
        let old = store.ensureInFlightHostRefreshTask(scope)
        let replacement = store.ensureInFlightHostRefreshTask(scope, forceFullSync: true)
        XCTAssertTrue(old.isCancelled)
        XCTAssertTrue(store.refreshJournal.report().contains("replace task="))
        _ = await old.value
        XCTAssertNotNil(store.inFlightHostRefreshTasks[scope.id])
        for _ in 0..<100 where continuation == nil { await Task.yield() }
        guard continuation != nil else { replacement.cancel(); return XCTFail("replacement did not start") }
        continuation?.resume()
        _ = await replacement.value
        XCTAssertNil(store.inFlightHostRefreshTasks[scope.id])
        XCTAssertTrue(store.refreshJournal.report().contains("owner=false"))
        await store.refreshJournal.drain()
    }

    @MainActor
    func testHomePullRefreshesOnlineHostAndSurvivesOuterCancellation() async {
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: directory) }
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let host = RemoteHostInstance(
            instanceId: "home-pull-host",
            hostname: "Dev Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://example.org")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(
            hosts: [host],
            activeHost: host,
            projectionStore: LocalProjectionStore(storageDirectory: directory)
        )
        store.refreshJournal = DrawerRefreshJournal(file: directory.appendingPathComponent("home-trace"))
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.selectedHostScope = .localHost(id: host.instanceId, name: host.hostname)
        store.isLiveBackendConnected = true

        var calls = 0
        var continuation: CheckedContinuation<Void, Never>?
        store.hostRefreshExecutorOverrideForTesting = { _ in
            calls += 1
            await withCheckedContinuation { continuation = $0 }
            return ScopedWorkspaceSyncResult(
                workspaces: [],
                summaries: [
                    CascadeSummary(
                        cascadeId: "cas-home-pull",
                        title: "Home Pull Synced",
                        projectSlug: "demo",
                        workspaceUri: "file:///Users/dev/demo",
                        status: .inProgress,
                        stepCount: 2,
                        relativeTimeLabel: "just now"
                    )
                ]
            )
        }

        let pullTask = Task { @MainActor in
            await store.refreshFromHomePull()
        }
        for _ in 0..<100 where continuation == nil {
            await Task.yield()
        }
        guard let resumeRefresh = continuation else {
            pullTask.cancel()
            return XCTFail("home pull refresh did not start")
        }

        // Simulate SwiftUI cancelling the outer `.refreshable` task mid-flight:
        // the underlying store-owned refresh task must still finish cleanly.
        pullTask.cancel()
        resumeRefresh.resume()
        await pullTask.value

        XCTAssertEqual(calls, 1)
        XCTAssertTrue(store.summaries.contains(where: { $0.cascadeId == "cas-home-pull" }))
        let report = store.refreshJournal.report()
        XCTAssertTrue(report.contains("home-pull"), report)
        XCTAssertTrue(report.contains("home-pull-end reachable=true"), report)
        await store.refreshJournal.drain()
    }

    @MainActor
    func testHomePullIsNoOpWhenUnpaired() async {
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: directory) }
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let store = AntigravitySessionStore(
            hosts: [],
            activeHost: RemoteHostInstance(
                instanceId: "unpaired",
                hostname: "Desktop",
                channel: .directHost,
                endpointURL: URL(string: "http://127.0.0.1:0")!,
                isOnline: false
            ),
            projectionStore: LocalProjectionStore(storageDirectory: directory)
        )
        var calls = 0
        store.hostRefreshExecutorOverrideForTesting = { (_: AgentsHostFilterScope) in
            calls += 1
            return ScopedWorkspaceSyncResult(workspaces: [], summaries: [])
        }
        await store.refreshFromHomePull()
        XCTAssertEqual(calls, 0)
    }
}
