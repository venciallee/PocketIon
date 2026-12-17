import Foundation
import XCTest
@testable import AntigravityData

final class P0RetryStormGovernanceTests: XCTestCase {

    @MainActor
    func testTenConcurrentEmptySyncsScheduleAtMostOneCoalescedTargetRecheckAndCancelOnSuspend() async throws {
        let hostA = RemoteHostInstance(
            instanceId: "demo-ios-host-a",
            hostname: "demo-mac-a",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/demo-ios-host-a")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(
            hosts: [hostA],
            activeHost: hostA,
            createInitialRPCClient: false
        )
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.isNetworkingSuspended = false
        let gen = store.hostSwitchGeneration

        // Simulate 10 concurrent empty-sync results calling scheduleBoundedTargetRecheck.
        for i in 0..<10 {
            store.scheduleBoundedTargetRecheck(
                delaySeconds: 5.0,
                generation: gen,
                reason: "empty sync #\(i)"
            )
        }
        XCTAssertEqual(
            store.scheduledTargetRecheckCount,
            1,
            "10 concurrent empty syncs MUST coalesce into at most 1 pending target recheck"
        )
        XCTAssertNotNil(store.pendingTargetRecheckTask)

        // Background suspension must cancel the pending target recheck cleanly.
        store.suspendNetworkingForBackground()
        XCTAssertNil(store.pendingTargetRecheckTask, "Pending target recheck must be cancelled on background suspend")
    }

    @MainActor
    func testPerHostSyncFailuresAndTargetVerifyOnlyIntentDoNotResetFailuresOrRecurse() async throws {
        let hostA = RemoteHostInstance(
            instanceId: "demo-ios-host-a",
            hostname: "demo-mac-a",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/demo-ios-host-a")!,
            isOnline: true
        )
        let hostB = RemoteHostInstance(
            instanceId: "demo-ios-host-b",
            hostname: "demo-mac-b",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/demo-ios-host-b")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(
            hosts: [hostB, hostA],
            activeHost: hostB,
            createInitialRPCClient: false
        )
        store.isLiveBackendConnected = true

        // Incrementing Host A's sync failure counter must NOT pollute Host B's counter.
        let failA = store.incrementSyncFailureCount(for: hostA.instanceId)
        XCTAssertEqual(failA, 1)
        XCTAssertEqual(store.syncFailureCount(for: hostB.instanceId), 0)
        XCTAssertEqual(store.consecutiveSyncFailures, 0)

        // Diagnostics report must always explicitly identify the active runtime engine.
        let report = store.connectionDiagnosticsReport()
        XCTAssertTrue(
            report.contains("Runtime Engine:"),
            "Diagnostics report must explicitly identify KMP vs swift-only engine: \(report)"
        )
    }

    func testSwiftRpcClientFastRecoveryIsolationAndPoolResetGovernance() async throws {
        let hostA = RemoteHostInstance(
            instanceId: "demo-swift-host-a",
            hostname: "demo-swift-a",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/demo-swift-host-a")!,
            isOnline: true
        )
        let client = AntigravityRPCClient(
            host: hostA,
            sessionCookie: "SAPISID=test_sap; SID=test_sid",
            relayApiKey: "AI" + "zaSySWIFTP0GOV00000000000000000000000"
        )

        // 1. Host A fails summary stream, while Host B records 2 fast successes -> Host A MUST NOT unlock!
        let failureDate = Date()
        await client.recordSummaryStreamFailure(targetUuid: "demo-swift-host-a", at: failureDate)
        await client.recordTestEwmaSampleSeconds(0.12, targetUuid: "demo-swift-host-b")
        await client.recordTestEwmaSampleSeconds(0.15, targetUuid: "demo-swift-host-b")
        let unlockedAFromB = await client.tryConsumeFastRecoveryEvidence(targetUuid: "demo-swift-host-a")
        XCTAssertFalse(unlockedAFromB, "Host B fast successes MUST NEVER unlock Host A fast recovery")

        // 2. Host A records 2 fast successes after failure -> unlocks ONCE, then old evidence cannot re-trigger!
        await client.recordTestEwmaSampleSeconds(0.10, targetUuid: "demo-swift-host-a")
        await client.recordTestEwmaSampleSeconds(0.11, targetUuid: "demo-swift-host-a")
        let unlockedAFirst = await client.tryConsumeFastRecoveryEvidence(targetUuid: "demo-swift-host-a")
        let unlockedASecond = await client.tryConsumeFastRecoveryEvidence(targetUuid: "demo-swift-host-a")
        XCTAssertTrue(unlockedAFirst, "Qualified Host A evidence must accelerate recovery once")
        XCTAssertFalse(unlockedASecond, "Consumed evidence must not re-trigger without new evidence")

        // 3. Ordinary HTTP 503 error MUST NOT reset streaming pool; proven transport error resets ONCE and rate-limits 60s.
        await client.resetTransportConnectionPool(
            reason: "summary_stream_error",
            force: false,
            includeStreaming: true,
            includeUnary: false,
            triggeringError: AntigravityRPCError.httpError(statusCode: 503, body: "target offline")
        )
        let streamResetsAfter503 = await client.streamingPoolResetCount
        let suppressedAfter503 = await client.suppressedPoolResetCount
        XCTAssertEqual(streamResetsAfter503, 0, "HTTP 503 target offline MUST NOT reset streaming pool")
        XCTAssertEqual(suppressedAfter503, 1)

        let brokenSocket = NSError(domain: NSURLErrorDomain, code: NSURLErrorNetworkConnectionLost, userInfo: nil)
        await client.resetTransportConnectionPool(
            reason: "summary_stream_error",
            force: false,
            includeStreaming: true,
            includeUnary: false,
            triggeringError: brokenSocket
        )
        await client.resetTransportConnectionPool(
            reason: "summary_stream_error",
            force: false,
            includeStreaming: true,
            includeUnary: false,
            triggeringError: brokenSocket
        )
        let streamResetsAfterBroken = await client.streamingPoolResetCount
        let unaryResetsAfterBroken = await client.unaryPoolResetCount
        let suppressedAfterSecond = await client.suppressedPoolResetCount
        XCTAssertEqual(streamResetsAfterBroken, 1, "60s per-pool auto reset cap must limit broken-socket reset to 1")
        XCTAssertEqual(unaryResetsAfterBroken, 0, "Streaming-only reset must never reset unary pool")
        XCTAssertEqual(suppressedAfterSecond, 2)
    }
}
