import XCTest
@testable import AntigravityData

final class LiveQueueActivityPolicyTests: XCTestCase {

    private func makeItem(
        id: String,
        group: LiveQueueGroup,
        updatedAt: Date
    ) -> LiveQueueItem {
        LiveQueueItem(
            cascadeId: id,
            title: "Task \(id)",
            group: group,
            status: group == .needsYou ? .waiting : (group == .running ? .inProgress : (group == .failed ? .error : .done)),
            updatedAt: updatedAt,
            hostName: "MacBook Pro",
            workspaceName: "ledger-svc",
            branchName: "main",
            isHostOnline: true,
            isUnread: group == .unread || group == .failed
        )
    }

    func testBackgroundWithOnlyUnreadStartsActivityWith30MinuteExpiry() {
        let t0 = Date(timeIntervalSince1970: 1_750_000_000)
        let unread = makeItem(id: "c-unread", group: .unread, updatedAt: t0.addingTimeInterval(-120))
        let queue = LiveQueueState(items: [unread], focusCascadeId: unread.cascadeId, shownAt: t0, updatedAt: t0)

        let decision = LiveQueueActivityPolicy.reconcile(
            queue: queue,
            lifecycle: LiveQueueActivityLifecycleState(),
            now: t0
        )

        guard case .show(let updated, let expiryAt, let needsRefresh) = decision else {
            return XCTFail("Expected .show for unread-only queue, got \(decision)")
        }
        XCTAssertTrue(needsRefresh)
        XCTAssertEqual(expiryAt, t0.addingTimeInterval(LiveQueueActivityPolicy.unreadOnlyExpiryInterval))
        XCTAssertEqual(updated.unreadExpiryAt, expiryAt)
        XCTAssertTrue(updated.suppressedItemFingerprints.isEmpty)
    }

    func testActiveRunClearsUnreadExpiryAndTransitionToUnreadStarts30MinuteWindow() {
        let t0 = Date(timeIntervalSince1970: 1_750_000_000)
        let running = makeItem(id: "c-run", group: .running, updatedAt: t0)
        let queueRunning = LiveQueueState(items: [running], focusCascadeId: running.cascadeId, shownAt: t0, updatedAt: t0)

        let d1 = LiveQueueActivityPolicy.reconcile(
            queue: queueRunning,
            lifecycle: LiveQueueActivityLifecycleState(unreadExpiryAt: t0.addingTimeInterval(600)),
            now: t0
        )
        guard case .show(let lc1, let expiry1, let needsRefresh1) = d1 else {
            return XCTFail("Expected .show for active running queue")
        }
        XCTAssertNil(expiry1)
        XCTAssertFalse(needsRefresh1)
        XCTAssertNil(lc1.unreadExpiryAt)

        // Run finishes while away -> becomes unread on the same activity.
        let t1 = t0.addingTimeInterval(90)
        let finishedUnread = makeItem(id: "c-run", group: .unread, updatedAt: t1)
        let queueUnread = LiveQueueState(items: [finishedUnread], focusCascadeId: finishedUnread.cascadeId, shownAt: t1, updatedAt: t1)

        let d2 = LiveQueueActivityPolicy.reconcile(queue: queueUnread, lifecycle: lc1, now: t1)
        guard case .show(let lc2, let expiry2, let needsRefresh2) = d2 else {
            return XCTFail("Expected .show when run finishes as unread")
        }
        XCTAssertTrue(needsRefresh2)
        XCTAssertEqual(expiry2, t1.addingTimeInterval(1800))

        // 29 minutes later: still shown, preserves original expiryAt.
        let t2 = t1.addingTimeInterval(29 * 60)
        let d3 = LiveQueueActivityPolicy.reconcile(queue: queueUnread, lifecycle: lc2, now: t2)
        guard case .show(_, let expiry3, _) = d3 else {
            return XCTFail("Expected .show before 30-minute deadline")
        }
        XCTAssertEqual(expiry3, expiry2)

        // 30 minutes later: expires and suppresses the exact conversation set.
        let t3 = t1.addingTimeInterval(30 * 60)
        let d4 = LiveQueueActivityPolicy.reconcile(queue: queueUnread, lifecycle: lc2, now: t3)
        guard case .endExpired(let lc4) = d4 else {
            return XCTFail("Expected .endExpired at 30-minute deadline, got \(d4)")
        }
        XCTAssertTrue(LiveQueueActivityPolicy.isSuppressed(items: [finishedUnread], lifecycle: lc4))
    }

    func testSwipeDismissalSuppressesSameSetUntilNewConversationOrUpdateArrives() {
        let t0 = Date(timeIntervalSince1970: 1_750_000_000)
        let itemA = makeItem(id: "c-a", group: .unread, updatedAt: t0.addingTimeInterval(-60))
        let itemB = makeItem(id: "c-b", group: .failed, updatedAt: t0.addingTimeInterval(-30))
        let queue = LiveQueueState(items: [itemB, itemA], focusCascadeId: itemB.cascadeId, shownAt: t0, updatedAt: t0)

        let dismissedLifecycle = LiveQueueActivityPolicy.markSuppressed(items: queue.items)

        // Same conversations + timestamps stay suppressed.
        let d1 = LiveQueueActivityPolicy.reconcile(
            queue: queue,
            lifecycle: dismissedLifecycle,
            now: t0.addingTimeInterval(10)
        )
        guard case .suppressed = d1 else {
            return XCTFail("Expected .suppressed for identical dismissed queue, got \(d1)")
        }

        // Newer reply on an existing conversation breaks suppression.
        let itemAUpdated = makeItem(id: "c-a", group: .unread, updatedAt: t0.addingTimeInterval(20))
        let updatedQueue = LiveQueueState(items: [itemB, itemAUpdated], focusCascadeId: itemB.cascadeId, shownAt: t0, updatedAt: t0.addingTimeInterval(20))
        let d2 = LiveQueueActivityPolicy.reconcile(
            queue: updatedQueue,
            lifecycle: dismissedLifecycle,
            now: t0.addingTimeInterval(20)
        )
        guard case .show(let lc2, _, _) = d2 else {
            return XCTFail("Expected .show when an existing conversation gets a newer reply, got \(d2)")
        }
        XCTAssertTrue(lc2.suppressedItemFingerprints.isEmpty)

        // New ask arriving also breaks suppression.
        let newAsk = makeItem(id: "c-ask", group: .needsYou, updatedAt: t0.addingTimeInterval(25))
        let askQueue = LiveQueueState(items: [newAsk, itemB, itemA], focusCascadeId: newAsk.cascadeId, shownAt: t0, updatedAt: t0.addingTimeInterval(25))
        let d3 = LiveQueueActivityPolicy.reconcile(
            queue: askQueue,
            lifecycle: dismissedLifecycle,
            now: t0.addingTimeInterval(25)
        )
        guard case .show(_, let expiry3, let needsRefresh3) = d3 else {
            return XCTFail("Expected .show when a new ask arrives")
        }
        XCTAssertNil(expiry3)
        XCTAssertFalse(needsRefresh3)
    }

    func testEmptyQueueReturnsEndEmpty() {
        let t0 = Date(timeIntervalSince1970: 1_750_000_000)
        let emptyQueue = LiveQueueState(items: [], focusCascadeId: nil, shownAt: nil, updatedAt: t0)
        let decision = LiveQueueActivityPolicy.reconcile(
            queue: emptyQueue,
            lifecycle: LiveQueueActivityLifecycleState(unreadExpiryAt: t0.addingTimeInterval(600)),
            now: t0
        )
        guard case .endEmpty(let updated) = decision else {
            return XCTFail("Expected .endEmpty for empty queue")
        }
        XCTAssertNil(updated.unreadExpiryAt)
    }

    func testLifecycleStorePersistsAcrossDiskReload() throws {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("LiveQueueLifecycleStoreTest-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let expiry = Date(timeIntervalSince1970: 1_750_001_800)
        let state = LiveQueueActivityLifecycleState(
            unreadExpiryAt: expiry,
            suppressedItemFingerprints: ["c-1": "UNREAD:1750000000000"]
        )
        XCTAssertTrue(LiveQueueActivityLifecycleStore.save(state, storageDirectory: tempDir))
        let loaded = LiveQueueActivityLifecycleStore.load(storageDirectory: tempDir)
        XCTAssertEqual(loaded, state)

        LiveQueueActivityLifecycleStore.clear(storageDirectory: tempDir)
        XCTAssertEqual(LiveQueueActivityLifecycleStore.load(storageDirectory: tempDir), LiveQueueActivityLifecycleState())
    }

    func testRunningStepTextPrivacyTogglePreservesSummariesAndMasksRawCommands() {
        // 1. Summarized command step: human sentence when OFF, monospaced raw command when ON.
        let summarizedCmdStep = CascadeStep(
            cascadeId: "c-1",
            stepIndex: 3,
            type: .runCommand,
            status: .inProgress,
            runCommand: RunCommandPayload(
                commandId: "cmd-1",
                commandLine: "go test -race ./internal/...",
                cwd: "/tmp/repo",
                summary: "the race tests"
            )
        )

        let summaryOffEn = LiveQueueStepTextFormatter.runningLine(
            step: summarizedCmdStep,
            fallbackSubtitle: "go test -race ./internal/...",
            showCommandInDynamicIsland: false,
            isChinese: false
        )
        XCTAssertEqual(summaryOffEn.text, "Running the race tests")
        XCTAssertFalse(summaryOffEn.isMonospaced)

        let summaryOffZh = LiveQueueStepTextFormatter.runningLine(
            step: summarizedCmdStep,
            fallbackSubtitle: "go test -race ./internal/...",
            showCommandInDynamicIsland: false,
            isChinese: true
        )
        XCTAssertEqual(summaryOffZh.text, "正在运行 the race tests")
        XCTAssertFalse(summaryOffZh.isMonospaced)

        let summaryOnEn = LiveQueueStepTextFormatter.runningLine(
            step: summarizedCmdStep,
            fallbackSubtitle: "go test -race ./internal/...",
            showCommandInDynamicIsland: true,
            isChinese: false
        )
        XCTAssertEqual(summaryOnEn.text, "go test -race ./internal/...")
        XCTAssertTrue(summaryOnEn.isMonospaced)

        // 2. Raw unsummarized command step: masked to generic label when OFF, monospaced command when ON.
        let rawCmdStep = CascadeStep(
            cascadeId: "c-1",
            stepIndex: 4,
            type: .runCommand,
            status: .inProgress,
            runCommand: RunCommandPayload(
                commandId: "cmd-2",
                commandLine: "vegeta attack -rate=2000/s -duration=30s",
                cwd: "/tmp/repo",
                summary: nil
            )
        )

        let rawOffEn = LiveQueueStepTextFormatter.runningLine(
            step: rawCmdStep,
            fallbackSubtitle: "vegeta attack -rate=2000/s -duration=30s",
            showCommandInDynamicIsland: false,
            isChinese: false
        )
        XCTAssertEqual(rawOffEn.text, "Running a command")
        XCTAssertFalse(rawOffEn.isMonospaced)

        let rawOffZh = LiveQueueStepTextFormatter.runningLine(
            step: rawCmdStep,
            fallbackSubtitle: "vegeta attack -rate=2000/s -duration=30s",
            showCommandInDynamicIsland: false,
            isChinese: true
        )
        XCTAssertEqual(rawOffZh.text, "正在运行命令")
        XCTAssertFalse(rawOffZh.isMonospaced)

        let rawOnEn = LiveQueueStepTextFormatter.runningLine(
            step: rawCmdStep,
            fallbackSubtitle: "vegeta attack -rate=2000/s -duration=30s",
            showCommandInDynamicIsland: true,
            isChinese: false
        )
        XCTAssertEqual(rawOnEn.text, "vegeta attack -rate=2000/s -duration=30s")
        XCTAssertTrue(rawOnEn.isMonospaced)

        // 3. Fallback raw command subtitle without loaded steps is also masked when OFF.
        let fallbackMasked = LiveQueueStepTextFormatter.runningLine(
            step: nil,
            fallbackSubtitle: "git push origin main --force",
            showCommandInDynamicIsland: false,
            isChinese: false
        )
        XCTAssertEqual(fallbackMasked.text, "Running a command")
        XCTAssertFalse(fallbackMasked.isMonospaced)

        let fallbackSafe = LiveQueueStepTextFormatter.runningLine(
            step: nil,
            fallbackSubtitle: "Running the tests",
            showCommandInDynamicIsland: false,
            isChinese: false
        )
        XCTAssertEqual(fallbackSafe.text, "Running the tests")
        XCTAssertFalse(fallbackSafe.isMonospaced)
    }
}
