import Foundation
import XCTest
@testable import AntigravityData

/// Comprehensive P0-4 iOS Swift 6 regression suite (pure Swift 6, zero UIKit/AntigravityShared imports):
/// 1. 2h Running + 100 ordinary read chats, state transitions, and preload/summary never bumping user access
/// 2. Eviction order, separated byte footprints, progressive shrink (50 -> 20 -> final) with persist-before-release,
///    outbox durability across restart, and explicit delete / host unbind / account switch isolation
/// 3. Tail-cache absolute `stepIndex` `[3601..3700]`, gap, page merge, same-step update, revert, and early approval
/// 4. Dual-outbox prevention (KMP single owner vs pure-Swift), Unknown send state persistence, and same-text-twice isolation.
final class CacheValueTierAndReliabilityTests: XCTestCase {

    private func makeTailSteps(
        cascadeId: String,
        startIndex: Int,
        endIndexInclusive: Int,
        nonTerminalAt: [Int: CortexStepStatus] = [:],
        waitingCommandAt: Int? = nil,
        payloadCharsPerStep: Int = 64
    ) -> [CascadeStep] {
        let filler = String(repeating: "x", count: payloadCharsPerStep)
        return (startIndex...endIndexInclusive).map { idx in
            if idx == waitingCommandAt {
                return CascadeStep(
                    cascadeId: cascadeId,
                    stepIndex: idx,
                    type: .runCommand,
                    status: .waiting,
                    runCommand: RunCommandPayload(
                        commandId: "cmd-\(idx)",
                        commandLine: "echo step-\(idx)",
                        cwd: "/Users/dev/demo"
                    ),
                    requestedInteraction: RequestedInteraction(
                        kind: .runCommand,
                        runCommand: RunCommandInteractionSpec(
                            proposedCommandLine: "echo step-\(idx)",
                            cwd: "/Users/dev/demo"
                        )
                    )
                )
            }
            if idx == startIndex || idx % 10 == 0 {
                return CascadeStep(
                    cascadeId: cascadeId,
                    stepIndex: idx,
                    type: .userInput,
                    status: nonTerminalAt[idx] ?? .done,
                    userInput: "Prompt #\(idx) \(filler)"
                )
            }
            return CascadeStep(
                cascadeId: cascadeId,
                stepIndex: idx,
                type: .plannerResponse,
                status: nonTerminalAt[idx] ?? .done,
                plannerResponse: PlannerResponsePayload(response: "Reply #\(idx) \(filler)")
            )
        }
    }

    // MARK: - 1. 2h Running + 100 Read Chats + State Transitions + Real User Access Tracking

    func testTwoHourRunningAndCompletedUnreadSurvive100ReadChatsAndRespectTransitions() {
        let nowMs: Int64 = 50_000_000
        let twoHoursAgo = nowMs - 2 * 3600 * 1_000
        let thirtyHoursAgo = nowMs - 30 * 3600 * 1_000

        let running = ConversationCacheSignals(
            cascadeId: "cas-running-2h",
            isRunning: true,
            lastRealUserAccessEpochMs: twoHoursAgo,
            stepCount: 40,
            estimatedMemoryBytes: 120_000
        )
        let unreadDone = ConversationCacheSignals(
            cascadeId: "cas-done-unread",
            isCompletedUnread: true,
            lastRealUserAccessEpochMs: twoHoursAgo,
            stepCount: 30,
            estimatedMemoryBytes: 90_000
        )
        let outbox = ConversationCacheSignals(
            cascadeId: "cas-durable-outbox",
            hasPendingOutboxOrFailed: true,
            lastRealUserAccessEpochMs: thirtyHoursAgo,
            stepCount: 10,
            estimatedMemoryBytes: 30_000
        )
        let archivedRunning = ConversationCacheSignals(
            cascadeId: "cas-archived-running",
            isRunning: true,
            isArchived: true,
            lastRealUserAccessEpochMs: thirtyHoursAgo,
            stepCount: 16,
            estimatedMemoryBytes: 40_000
        )
        let pureArchived = ConversationCacheSignals(
            cascadeId: "cas-pure-archived",
            isArchived: true,
            lastRealUserAccessEpochMs: twoHoursAgo,
            stepCount: 16,
            estimatedMemoryBytes: 40_000
        )

        XCTAssertEqual(CacheValueTierPolicy.resolveTier(running, nowEpochMs: nowMs), .tierA)
        XCTAssertEqual(CacheValueTierPolicy.resolveTier(unreadDone, nowEpochMs: nowMs), .tierA)
        XCTAssertEqual(CacheValueTierPolicy.resolveTier(outbox, nowEpochMs: nowMs), .pinnedDurable)
        XCTAssertEqual(CacheValueTierPolicy.resolveTier(archivedRunning, nowEpochMs: nowMs), .tierA)
        XCTAssertEqual(CacheValueTierPolicy.resolveTier(pureArchived, nowEpochMs: nowMs), .tierE)

        var entries = [running, unreadDone, outbox, archivedRunning, pureArchived]
        for i in 1...100 {
            entries.append(
                ConversationCacheSignals(
                    cascadeId: "cas-read-\(i)",
                    lastRealUserAccessEpochMs: twoHoursAgo + Int64(i) * 1_000,
                    userVisitCount: 1,
                    stepCount: 25,
                    estimatedMemoryBytes: 80_000
                )
            )
        }

        let plan = CacheValueTierPolicy.planEviction(entries: entries, budget: .normal, nowEpochMs: nowMs)
        let evicted = Set(plan.cascadeIdsToEvict)
        XCTAssertFalse(evicted.contains("cas-running-2h"))
        XCTAssertFalse(evicted.contains("cas-done-unread"))
        XCTAssertFalse(evicted.contains("cas-durable-outbox"))
        XCTAssertFalse(evicted.contains("cas-archived-running"))
        XCTAssertEqual(plan.cascadeIdsToEvict.first, "cas-pure-archived")

        // State transitions: Running -> Waiting elevates A -> S
        var waiting = running
        waiting.isRunning = false
        waiting.isWaitingApproval = true
        XCTAssertEqual(CacheValueTierPolicy.resolveTier(waiting, nowEpochMs: nowMs), .tierS)

        // Running -> Completed(Unread) stays A; demotes only after real user read; re-run elevates back to A
        var afterRead = unreadDone
        afterRead.isCompletedUnread = false
        XCTAssertEqual(CacheValueTierPolicy.resolveTier(afterRead, nowEpochMs: nowMs), .tierC)
        var rerun = afterRead
        rerun.isRunning = true
        XCTAssertEqual(CacheValueTierPolicy.resolveTier(rerun, nowEpochMs: nowMs), .tierA)
    }

    func testPreloadNeverBumpsRealUserAccessWhileExplicitVisitDoes() async {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pocketion-access-audit-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let store = LocalProjectionStore(storageDirectory: tempDir)
        let cid = "cas-preload-check"
        await store.saveProjectedSteps(makeTailSteps(cascadeId: cid, startIndex: 0, endIndexInclusive: 10), for: cid, isPreload: true)

        let accessBefore = await store.lastRealUserAccessEpochMs(for: cid)
        let preloadFlagBefore = await store.isPreloadOnly(cascadeId: cid)
        XCTAssertEqual(accessBefore, 0, "Background preload must never bump real user access timestamp")
        XCTAssertTrue(preloadFlagBefore)

        // Summary / background reload also does not bump real user access
        _ = await store.loadProjectedSteps(cascadeId: cid)
        let accessAfterLoad = await store.lastRealUserAccessEpochMs(for: cid)
        XCTAssertEqual(accessAfterLoad, 0)

        // Only explicit user visit updates timestamp and clears preload-only state
        await store.recordRealUserVisit(cascadeId: cid, nowEpochMs: 123_456_789)
        let accessAfterVisit = await store.lastRealUserAccessEpochMs(for: cid)
        let preloadFlagAfter = await store.isPreloadOnly(cascadeId: cid)
        XCTAssertEqual(accessAfterVisit, 123_456_789)
        XCTAssertFalse(preloadFlagAfter)
    }

    // MARK: - 2. Preload Flood + Progressive Shrink (50 -> 20 -> final) + Restart + Strict Isolation

    func testPreloadFloodMemoryPressureShrinkPersistsRecoverableStateAndPreservesOutbox() async {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pocketion-pressure-shrink-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let store = LocalProjectionStore(storageDirectory: tempDir, maxInMemoryStepCascades: 64)
        let nowMs: Int64 = 200_000_000
        let runningId = "cas-vip-running"
        let unreadId = "cas-vip-unread"
        let outboxId = "cas-vip-outbox"

        let runningSteps = makeTailSteps(
            cascadeId: runningId,
            startIndex: 0,
            endIndexInclusive: 99,
            nonTerminalAt: [99: .inProgress],
            payloadCharsPerStep: 2_000
        )
        let unreadSteps = makeTailSteps(
            cascadeId: unreadId,
            startIndex: 0,
            endIndexInclusive: 99,
            payloadCharsPerStep: 2_000
        )
        var outboxSteps = makeTailSteps(cascadeId: outboxId, startIndex: 0, endIndexInclusive: 4)
        outboxSteps.append(
            CascadeStep(
                cascadeId: outboxId,
                stepIndex: 5,
                type: .userInput,
                status: .done,
                userInput: "Pending outbox turn",
                isQueuedInOutbox: true
            )
        )

        await store.updateProtectedCascadeIds([runningId, unreadId, outboxId])
        await store.saveProjectedSteps(runningSteps, for: runningId)
        await store.saveProjectedSteps(unreadSteps, for: unreadId)
        await store.saveProjectedSteps(outboxSteps, for: outboxId)
        await store.enqueueOutbox(
            OutboxEntry(
                cascadeId: outboxId,
                kind: .userMessage,
                messageText: "Pending outbox turn",
                stepIndex: 5,
                clientMessageId: "msg-swift-durable-1",
                baselineMaxStepIndex: 4,
                wasDispatchedOnline: true
            )
        )

        var signals: [ConversationCacheSignals] = []
        let runFp = CacheValueTierPolicy.estimateMemoryFootprint(
            steps: runningSteps,
            renderedMarkdownBytes: CacheValueTierPolicy.estimateRenderedMarkdownBytes(steps: runningSteps)
        )
        signals.append(
            ConversationCacheSignals(
                cascadeId: runningId,
                isRunning: true,
                stepCount: runningSteps.count,
                estimatedMemoryBytes: runFp.totalEstimatedBytes,
                stepsObjectBytes: runFp.stepsObjectBytes,
                mediaEmbedBytes: runFp.mediaEmbedBytes,
                renderedMarkdownBytes: runFp.renderedMarkdownBytes
            )
        )
        let unreadFp = CacheValueTierPolicy.estimateMemoryFootprint(
            steps: unreadSteps,
            renderedMarkdownBytes: CacheValueTierPolicy.estimateRenderedMarkdownBytes(steps: unreadSteps)
        )
        signals.append(
            ConversationCacheSignals(
                cascadeId: unreadId,
                isCompletedUnread: true,
                stepCount: unreadSteps.count,
                estimatedMemoryBytes: unreadFp.totalEstimatedBytes,
                stepsObjectBytes: unreadFp.stepsObjectBytes,
                mediaEmbedBytes: unreadFp.mediaEmbedBytes,
                renderedMarkdownBytes: unreadFp.renderedMarkdownBytes
            )
        )
        signals.append(
            ConversationCacheSignals(
                cascadeId: outboxId,
                hasPendingOutboxOrFailed: true,
                stepCount: outboxSteps.count,
                estimatedMemoryBytes: CacheValueTierPolicy.estimateStepsMemoryBytes(outboxSteps)
            )
        )

        for i in 1...30 {
            let pid = "cas-preload-\(i)"
            let pSteps = makeTailSteps(cascadeId: pid, startIndex: 0, endIndexInclusive: 25, payloadCharsPerStep: 1_000)
            await store.saveProjectedSteps(pSteps, for: pid, isPreload: true)
            let pFp = CacheValueTierPolicy.estimateMemoryFootprint(
                steps: pSteps,
                renderedMarkdownBytes: CacheValueTierPolicy.estimateRenderedMarkdownBytes(steps: pSteps)
            )
            signals.append(
                ConversationCacheSignals(
                    cascadeId: pid,
                    isPreloadOnly: true,
                    stepCount: pSteps.count,
                    estimatedMemoryBytes: pFp.totalEstimatedBytes,
                    stepsObjectBytes: pFp.stepsObjectBytes,
                    mediaEmbedBytes: pFp.mediaEmbedBytes,
                    renderedMarkdownBytes: pFp.renderedMarkdownBytes
                )
            )
        }

        let ramBefore = await store.memoryFootprintSummary().totalEstimatedBytes
        let tightBudget = CacheBudgetConfig(
            maxConversations: 12,
            maxTotalEstimatedBytes: 250_000,
            maxSingleSessionBytes: 2_000_000,
            readSessionTrimSteps: 8,
            protectedSessionTrimSteps: 20
        )
        let plan = await store.enforceMemoryBudget(
            signals: signals,
            pressureLevel: .critical,
            nowEpochMs: nowMs,
            budgetOverride: tightBudget
        )
        let ramAfter = await store.memoryFootprintSummary().totalEstimatedBytes

        XCTAssertLessThan(ramAfter, ramBefore / 3, "RAM footprint must drop under critical memory pressure")
        XCTAssertTrue(plan.cascadeIdsToPersistBeforeTrimOrEvict.contains(runningId))
        XCTAssertNil(store.peekCachedSteps(cascadeId: "cas-preload-1"))
        let coreRunning = store.peekCachedSteps(cascadeId: runningId) ?? []
        XCTAssertFalse(coreRunning.isEmpty)
        XCTAssertLessThan(coreRunning.count, runningSteps.count)
        XCTAssertTrue(coreRunning.contains(where: { $0.stepIndex == 99 && $0.status == .inProgress }))

        // Cold restart: full recoverable history & durable outbox remain intact on disk!
        let restarted = LocalProjectionStore(storageDirectory: tempDir)
        let diskRunning = await restarted.loadProjectedSteps(cascadeId: runningId)
        let diskUnread = await restarted.loadProjectedSteps(cascadeId: unreadId)
        let diskOutbox = await restarted.loadPendingOutbox()
        XCTAssertEqual(diskRunning.count, 100)
        XCTAssertEqual(diskUnread.count, 100)
        XCTAssertEqual(diskOutbox.count, 1)
        XCTAssertEqual(diskOutbox.first?.clientMessageId, "msg-swift-durable-1")
    }

    func testExplicitDeleteHostUnbindAndAccountSwitchIsolation() async {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pocketion-isolation-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let store = LocalProjectionStore(storageDirectory: tempDir)
        await store.setAccountScope("acct-alpha")
        await store.updateProtectedCascadeIds(["cas-host-a", "cas-host-b"])
        await store.registerCascadeHostScope(cascadeId: "cas-host-a", hostScopeKey: "host-a")
        await store.registerCascadeHostScope(cascadeId: "cas-host-b", hostScopeKey: "host-b")
        await store.saveProjectedSteps(makeTailSteps(cascadeId: "cas-host-a", startIndex: 0, endIndexInclusive: 5), for: "cas-host-a")
        await store.saveProjectedSteps(makeTailSteps(cascadeId: "cas-host-b", startIndex: 0, endIndexInclusive: 5), for: "cas-host-b")
        await store.enqueueOutbox(OutboxEntry(cascadeId: "cas-host-a", kind: .userMessage, messageText: "pending A"))

        // Cross-host lookup misses
        let crossHost = await store.loadProjectedStepsForHost(cascadeId: "cas-host-a", expectedHostScopeKey: "host-b")
        XCTAssertTrue(crossHost.isEmpty, "Cross-host cache lookup must return empty")

        // Explicit delete overrides protection & removes outbox
        await store.deleteConversationCache(for: "cas-host-a")
        let afterDelete = await store.loadProjectedSteps(cascadeId: "cas-host-a")
        let outboxAfterDelete = await store.loadPendingOutbox()
        XCTAssertTrue(afterDelete.isEmpty)
        XCTAssertTrue(outboxAfterDelete.isEmpty)

        // Host unbind purges host-b even though protected
        await store.unbindHostAndPurgeCache(hostScopeKey: "host-b")
        let afterUnbind = await store.loadProjectedSteps(cascadeId: "cas-host-b")
        XCTAssertTrue(afterUnbind.isEmpty)

        // Account switch wipes projections AND outbox
        await store.saveProjectedSteps(makeTailSteps(cascadeId: "cas-acct-a", startIndex: 0, endIndexInclusive: 3), for: "cas-acct-a")
        await store.enqueueOutbox(OutboxEntry(cascadeId: "cas-acct-a", kind: .userMessage, messageText: "secret A"))
        await store.switchAccountScope(to: "acct-beta")
        let acctASteps = await store.loadProjectedSteps(cascadeId: "cas-acct-a")
        let acctAOutbox = await store.loadPendingOutbox()
        XCTAssertTrue(acctASteps.isEmpty)
        XCTAssertTrue(acctAOutbox.isEmpty, "Account switch must clear outbox to prevent cross-account leakage")
    }

    // MARK: - 3. Tail-Cache Absolute stepIndex [3601..3700] + Page Merge + Same-Step Update + Revert + Early Approval

    func testTailCacheAbsoluteStepIndex3601To3700SyncMergeUpdateRevertAndEarlyApproval() async {
        let cid = "cas-swift-tail-3601"
        let tail = makeTailSteps(
            cascadeId: cid,
            startIndex: 3601,
            endIndexInclusive: 3700,
            nonTerminalAt: [3651: .inProgress]
        )
        XCTAssertEqual(tail.count, 100)
        XCTAssertEqual(tail[50].stepIndex, 3651)
        XCTAssertEqual(CascadeStep.earliestNonTerminalStepIndex(in: tail), 50)
        XCTAssertEqual(CascadeStep.earliestNonTerminalServerStepIndex(in: tail), 3651)
        XCTAssertEqual(
            CacheValueTierPolicy.incrementalSyncAnchorServerStepIndex(in: tail),
            3651,
            "Anchor must use absolute server stepIndex 3651, never array pos 50"
        )

        // Same-step content update at 3651 preserves [3601..3700]
        var updated3651 = tail[50]
        updated3651.status = .done
        updated3651.plannerResponse = PlannerResponsePayload(response: "Updated 3651")
        let afterUpdate = CacheValueTierPolicy.mergeTailAwareStepSlices(existing: tail, incoming: [updated3651])
        XCTAssertEqual(afterUpdate.count, 100)
        XCTAssertEqual(afterUpdate.first?.stepIndex, 3601)
        XCTAssertEqual(afterUpdate.last?.stepIndex, 3700)
        XCTAssertEqual(afterUpdate.first(where: { $0.stepIndex == 3651 })?.plannerResponse?.response, "Updated 3651")

        // Earlier contiguous page [3551..3600] merges cleanly ahead of [3601..3700]
        let earlierPage = makeTailSteps(cascadeId: cid, startIndex: 3551, endIndexInclusive: 3600)
        let afterPage = CacheValueTierPolicy.mergeTailAwareStepSlices(existing: afterUpdate, incoming: earlierPage)
        XCTAssertEqual(afterPage.count, 150)
        XCTAssertEqual(afterPage.first?.stepIndex, 3551)
        XCTAssertEqual(afterPage.last?.stepIndex, 3700)

        // Revert / regeneration to totalLengthHint = 3650 trims [3650..3700]
        let regen = makeTailSteps(cascadeId: cid, startIndex: 3640, endIndexInclusive: 3649)
        let afterRevert = CacheValueTierPolicy.mergeTailAwareStepSlices(existing: afterPage, incoming: regen, totalLengthHint: 3650)
        XCTAssertEqual(afterRevert.first?.stepIndex, 3551)
        XCTAssertEqual(afterRevert.last?.stepIndex, 3649)
        XCTAssertFalse(afterRevert.contains(where: { $0.stepIndex >= 3650 }))

        // Early-step approval discovery at 3605 inside tail cache
        let earlyWaiting = makeTailSteps(cascadeId: cid, startIndex: 3605, endIndexInclusive: 3605, waitingCommandAt: 3605)
        let withWaiting = CacheValueTierPolicy.mergeTailAwareStepSlices(existing: afterRevert, incoming: earlyWaiting)
        XCTAssertEqual(CacheValueTierPolicy.incrementalSyncAnchorServerStepIndex(in: withWaiting), 3605)

        // LocalProjectionStore disk save preserves earlier contiguous page without dropping tail
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pocketion-tail-disk-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }
        let store = LocalProjectionStore(storageDirectory: tempDir)
        await store.saveProjectedSteps(tail, for: cid)
        await store.saveProjectedSteps(earlierPage, for: cid)
        let reloaded = await store.loadProjectedSteps(cascadeId: cid)
        XCTAssertEqual(reloaded.first?.stepIndex, 3551)
        XCTAssertEqual(reloaded.last?.stepIndex, 3700)
    }

    // MARK: - 4. SendDeliveryState Codable Persistence & Unknown Send Recovery Audit

    func testPersistedFailedSendPreservesUnknownReconciliationStateAcrossRestart() async throws {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pocketion-unknown-send-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let store = LocalProjectionStore(storageDirectory: tempDir)
        let unknownRecord = PersistedFailedSendRecord(
            cascadeId: "cas-unknown-504",
            stepIndex: 12,
            message: "Deploy release",
            errorMessage: "Request timed out",
            attemptCount: 1,
            clientMessageId: "msg-unknown-12",
            deliveryStateCode: SendDeliveryState.unknownPendingReconciliation.rawValue
        )
        await store.saveFailedSend(unknownRecord)

        let restarted = LocalProjectionStore(storageDirectory: tempDir)
        let loaded = await restarted.loadFailedSends()
        XCTAssertEqual(loaded.count, 1)
        XCTAssertEqual(loaded.first?.deliveryState, .unknownPendingReconciliation)
        XCTAssertTrue(loaded.first?.isDeliveryOutcomeUnknown == true)
        XCTAssertEqual(loaded.first?.clientMessageId, "msg-unknown-12")

        // Verify backward compatibility: legacy JSON without `deliveryStateCode` decodes as `.failed`
        let legacyJson = """
        {"cascadeId":"cas-legacy","stepIndex":2,"message":"hi","errorMessage":"offline","attemptCount":1,"failedAt":1000}
        """.data(using: .utf8)!
        let decodedLegacy = try JSONDecoder().decode(PersistedFailedSendRecord.self, from: legacyJson)
        XCTAssertEqual(decodedLegacy.deliveryState, .failed)
        XCTAssertFalse(decodedLegacy.isDeliveryOutcomeUnknown)
    }

    func testAmbiguousMidFlightSendFailureClassification() {
        let timeout504 = AntigravityRPCError.httpError(statusCode: 504, body: "Gateway Timeout")
        let tunnelDrop = AntigravityRPCError.httpError(statusCode: 502, body: "tunnel session closed")
        let connectTimeout = AntigravityRPCError.httpError(statusCode: 502, body: "connect timed out")
        let unauthorized = AntigravityRPCError.unauthorized("expired")

        XCTAssertTrue(AntigravitySessionStore.isAmbiguousMidFlightSendFailure(timeout504, isDeviceNetworkReachable: true))
        XCTAssertTrue(AntigravitySessionStore.isAmbiguousMidFlightSendFailure(tunnelDrop, isDeviceNetworkReachable: true))
        XCTAssertFalse(AntigravitySessionStore.isAmbiguousMidFlightSendFailure(timeout504, isDeviceNetworkReachable: false))
        XCTAssertFalse(AntigravitySessionStore.isAmbiguousMidFlightSendFailure(connectTimeout, isDeviceNetworkReachable: true))
        XCTAssertFalse(AntigravitySessionStore.isAmbiguousMidFlightSendFailure(unauthorized, isDeviceNetworkReachable: true))
    }

    func testEvictionOrderAndSeparatedMemoryFootprintParity() {
        let now: Int64 = 100_000_000
        let twoHoursAgo = now - 2 * 3600 * 1_000

        let entries: [ConversationCacheSignals] = [
            ConversationCacheSignals(cascadeId: "cas-invalidated", stepCount: 10, isInvalidated: true, stepsObjectBytes: 50_000),
            ConversationCacheSignals(cascadeId: "cas-preload-1", isPreloadOnly: true, lastRealUserAccessEpochMs: 0, stepCount: 20, stepsObjectBytes: 100_000, renderedMarkdownBytes: 40_000),
            ConversationCacheSignals(cascadeId: "cas-read-heavy", lastRealUserAccessEpochMs: twoHoursAgo, userVisitCount: 2, stepCount: 100, stepsObjectBytes: 400_000, renderedMarkdownBytes: 250_000),
            ConversationCacheSignals(cascadeId: "cas-running-core", isRunning: true, lastRealUserAccessEpochMs: twoHoursAgo, stepCount: 80, stepsObjectBytes: 350_000, renderedMarkdownBytes: 150_000),
            ConversationCacheSignals(cascadeId: "cas-outbox-durable", hasPendingOutboxOrFailed: true, stepCount: 10, stepsObjectBytes: 80_000)
        ]

        let tightBudget = CacheBudgetConfig(
            maxConversations: 10,
            maxTotalEstimatedBytes: 650_000,
            maxSingleSessionBytes: 2_000_000,
            readSessionTrimSteps: 50,
            protectedSessionTrimSteps: 80
        )
        let plan = CacheValueTierPolicy.planEviction(entries: entries, budget: tightBudget, nowEpochMs: now)
        XCTAssertEqual(plan.cascadeIdsToEvict, ["cas-invalidated", "cas-preload-1"])
        XCTAssertTrue(plan.dropOffscreenRenderedCaches)
        XCTAssertNotNil(plan.cascadeStepTrimTargets["cas-read-heavy"])
        XCTAssertFalse(plan.cascadeIdsToEvict.contains("cas-running-core"))
        XCTAssertFalse(plan.cascadeIdsToEvict.contains("cas-outbox-durable"))
        XCTAssertEqual(plan.evictionStagesApplied, ["invalidated", "unhit_preloads", "offscreen_renders", "ordinary_read_older_pages"])

        // Verify separated memory byte estimates (steps/objects, images/embeds, markdown/rendered)
        let mediaSteps = [
            CascadeStep(
                cascadeId: "cas-media",
                stepIndex: 0,
                type: .userInput,
                status: .done,
                userInput: "Check screenshot",
                attachedMedia: [
                    StepMediaAttachment(
                        id: "img-1",
                        label: "screen.png",
                        mimeType: "image/png",
                        inlineBase64Data: String(repeating: "A", count: 4_000)
                    )
                ]
            ),
            CascadeStep(
                cascadeId: "cas-media",
                stepIndex: 1,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(response: "Analysis:\n" + String(repeating: "line ", count: 200))
            )
        ]
        let rendered = CacheValueTierPolicy.estimateRenderedMarkdownBytes(steps: mediaSteps)
        let fp = CacheValueTierPolicy.estimateMemoryFootprint(steps: mediaSteps, renderedMarkdownBytes: rendered)
        XCTAssertGreaterThan(fp.stepsObjectBytes, 0)
        XCTAssertGreaterThanOrEqual(fp.mediaEmbedBytes, 12_000)
        XCTAssertGreaterThan(fp.renderedMarkdownBytes, 0)
        XCTAssertEqual(fp.totalEstimatedBytes, fp.stepsObjectBytes + fp.mediaEmbedBytes + fp.renderedMarkdownBytes)
    }

    @MainActor
    func testApprovalWithNativeKmpOutboxDoesNotDuplicateIntoSwiftOutbox() async throws {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pocketion-dual-outbox-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let projection = LocalProjectionStore(storageDirectory: tempDir)
        let kmpMock = NativeOutboxAuditMockKmpEngine()
        let store = AntigravitySessionStore.makeLiveStore(projectionStore: projection, kmpEngine: kmpMock)
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true

        let cid = "srv-dual-outbox-audit"
        let waitingStep = makeTailSteps(cascadeId: cid, startIndex: 3605, endIndexInclusive: 3605, waitingCommandAt: 3605).first!
        store.activeCascadeId = cid
        store.stepsByCascadeId[cid] = [waitingStep]

        store.resolveWaitingStep(stepIndex: 3605, decision: .allowOnce)
        try await Task.sleep(nanoseconds: 80_000_000)

        let swiftOutbox = await projection.loadPendingOutbox()
        let approvalCalls = await kmpMock.approvalCallCount
        XCTAssertEqual(swiftOutbox.count, 0, "Swift LocalProjectionStore must NOT hold a shadow approval outbox entry when KMP owns durable outbox")
        XCTAssertEqual(approvalCalls, 1)
    }

    func testStep1OversizedTrimAndStep3OffscreenRenderDropDoNotDoubleCountRenderBytes() {
        let now: Int64 = 300_000_000
        let twoHoursAgo = now - 2 * 3600 * 1_000
        let oversizedRead = ConversationCacheSignals(
            cascadeId: "cas-oversized-read",
            lastRealUserAccessEpochMs: twoHoursAgo,
            userVisitCount: 1,
            stepCount: 100,
            stepsObjectBytes: 600_000,
            renderedMarkdownBytes: 400_000
        )
        let budget = CacheBudgetConfig(
            maxConversations: 10,
            maxTotalEstimatedBytes: 250_000,
            maxSingleSessionBytes: 800_000,
            readSessionTrimSteps: 50,
            protectedSessionTrimSteps: 80
        )
        let plan = CacheValueTierPolicy.planEviction(entries: [oversizedRead], budget: budget, nowEpochMs: now)
        XCTAssertTrue(plan.dropOffscreenRenderedCaches)
        XCTAssertTrue(plan.evictionStagesApplied.contains("ordinary_read_older_pages"))
        XCTAssertEqual(plan.cascadeStepTrimTargets["cas-oversized-read"], 20)
    }

    func testSaveProjectedStepsWithRevertTotalLengthHintTruncatesStaleTailOnDisk() async {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pocketion-disk-revert-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let store = LocalProjectionStore(storageDirectory: tempDir)
        let cid = "cas-disk-revert-3650"
        await store.saveProjectedSteps(makeTailSteps(cascadeId: cid, startIndex: 3601, endIndexInclusive: 3700), for: cid)
        await store.saveProjectedSteps(
            makeTailSteps(cascadeId: cid, startIndex: 3610, endIndexInclusive: 3649),
            for: cid,
            totalLengthHint: 3650
        )
        let loaded = await store.loadProjectedSteps(cascadeId: cid)
        XCTAssertEqual(loaded.first?.stepIndex, 3601)
        XCTAssertEqual(loaded.last?.stepIndex, 3649)
        XCTAssertFalse(loaded.contains(where: { $0.stepIndex >= 3650 }))
    }
}

private actor NativeOutboxAuditMockKmpEngine: AntigravityKmpEnginePort {
    nonisolated var engineName: String { "NativeOutboxAuditMock" }
    nonisolated var hasActiveBackendClient: Bool { true }
    nonisolated var isSummaryStreamHealthy: Bool { true }
    nonisolated let supportsNativeDurableOutbox: Bool = true
    var approvalCallCount: Int = 0

    func connectDirectLan(
        endpointURLString: String,
        csrfToken: String,
        certSHA256: String?,
        hostName: String,
        isRestoringSavedSession: Bool
    ) async throws -> BackendHandshakeResult {
        BackendHandshakeResult(latencyMs: 5, workspaces: [], summaries: [])
    }

    func connectCloudRelay(
        relayURLString: String,
        sessionCookie: String,
        authUser: String?,
        resolvedInstanceUuid: String?,
        relayApiKey: String?,
        hostName: String,
        isRestoringSavedSession: Bool,
        strictTargetMatch: Bool
    ) async throws -> BackendHandshakeResult {
        BackendHandshakeResult(latencyMs: 5, workspaces: [], summaries: [])
    }

    func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
        HostReachabilityProbeResult(latencyMs: 5, isSelectedHostOnline: true)
    }

    func refreshWorkspacesAndSummaries(
        hostScope: AgentsHostFilterScope,
        skipRelayListRefresh: Bool
    ) async throws -> KmpFederatedSyncResult {
        KmpFederatedSyncResult(workspaces: [], summaries: [])
    }

    func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] {
        []
    }

    func preloadSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?, requireRemoteRefresh: Bool) async throws -> [CascadeStep] {
        []
    }

    func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String {
        "srv-mock-1"
    }

    func sendMessage(
        cascadeId: String,
        message: String,
        workspaceUri: String,
        attachments: [ComposerAttachmentChip],
        modelId: String,
        effort: ThinkingEffortLevel,
        mode: CascadeExecutionMode,
        agentPersona: String,
        isCloud: Bool,
        cloudProjectId: String?,
        permissionPreset: AgentPermissionPreset?,
        instanceUuidOverride: String?,
        isOptimisticDraft: Bool
    ) async throws -> KmpSendMessageResult {
        KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
    }

    func resolveWaitingInteraction(
        step: CascadeStep,
        decision: InteractionDecision,
        workspaceUri: String?,
        instanceUuidOverride: String?
    ) async throws -> CascadeUserInteractionPayload {
        approvalCallCount += 1
        return InteractionBuilder.buildPayload(step: step, decision: decision, workspaceUri: workspaceUri)!
    }

    func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
    func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
    func switchToRelayInstance(_ instance: RelayInstanceInfo) async {}
    nonisolated func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { $0.finish() } }
    nonisolated func onBackground() {}
    func onForeground() async {}
    func disconnectAndClearCredentials() async {}
}
