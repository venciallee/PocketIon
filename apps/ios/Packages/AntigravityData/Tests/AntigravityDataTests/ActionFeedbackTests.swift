import Foundation
import XCTest
@testable import AntigravityData

@MainActor
final class ActionFeedbackTests: XCTestCase {

    private final class DeferredPinArchiveKmpEngine: AntigravityKmpEnginePort, @unchecked Sendable {
        var engineName: String { "DeferredPinArchiveKmpEngine" }
        var supportsNativePinSync: Bool { true }
        private let lock = NSLock()
        private var pinContinuation: CheckedContinuation<Void, Error>?
        private var archiveContinuation: CheckedContinuation<Void, Error>?
        private var queuedPinResult: Result<Void, Error>?
        private var queuedArchiveResult: Result<Void, Error>?
        var pinCallCount = 0
        var archiveCallCount = 0
        var lastArchivedValue: Bool?
        var lastPinnedValue: Bool?
        var unreadValues: [Bool] = []
        var unreadError: Error?
        var deletedIds: [String] = []
        var deleteError: Error?

        func connectDirectLan(endpointURLString: String, csrfToken: String, certSHA256: String?, hostName: String, isRestoringSavedSession: Bool) async throws -> BackendHandshakeResult { fatalError() }
        func connectCloudRelay(relayURLString: String, sessionCookie: String, authUser: String?, resolvedInstanceUuid: String?, relayApiKey: String?, hostName: String, isRestoringSavedSession: Bool, strictTargetMatch: Bool) async throws -> BackendHandshakeResult { fatalError() }
        func probeHostReachability(allowCrossHostFallback: Bool) async throws -> HostReachabilityProbeResult {
            HostReachabilityProbeResult(latencyMs: 10, availableRelayInstances: [], activeRelayInstance: nil, isSelectedHostOnline: true, isCloudReachable: false)
        }
        func refreshWorkspacesAndSummaries(hostScope: AgentsHostFilterScope, skipRelayListRefresh: Bool) async throws -> KmpFederatedSyncResult {
            KmpFederatedSyncResult(workspaces: [], summaries: [], cloudProjects: [], cloudWarmingUp: false, availableRelayInstances: [], succeededInstanceUuids: [], cloudSucceeded: false, latencyMs: 10)
        }
        func syncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
        func forceSyncSteps(cascadeId: String, knownStepCount: Int, isCloud: Bool, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
        func fetchBinaryStepDelta(cascadeId: String, startIndex: Int, knownStepCount: Int, instanceUuidOverride: String?) async throws -> [CascadeStep] { [] }
        func startConversation(workspaceUri: String, initialPrompt: String, modelId: String, cloudProjectId: String?, isCloud: Bool, instanceUuidOverride: String?) async throws -> String { "cas-1" }
        func sendMessage(cascadeId: String, message: String, workspaceUri: String, attachments: [ComposerAttachmentChip], modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode, agentPersona: String, isCloud: Bool, cloudProjectId: String?, permissionPreset: AgentPermissionPreset?, instanceUuidOverride: String?, isOptimisticDraft: Bool) async throws -> KmpSendMessageResult {
            KmpSendMessageResult(resolvedCascadeId: cascadeId, dispatchedLive: true, queuedInOutbox: false)
        }
        func resolveWaitingInteraction(step: CascadeStep, decision: InteractionDecision, workspaceUri: String?, instanceUuidOverride: String?) async throws -> CascadeUserInteractionPayload {
            throw AntigravityRPCError.interactionRejected
        }
        func cancelActiveTurn(cascadeId: String, instanceUuidOverride: String?) async throws {}
        func replayPendingOutbox(modelId: String, effort: ThinkingEffortLevel, mode: CascadeExecutionMode) async -> Int { 0 }
        func switchToRelayInstance(_ instance: RelayInstanceInfo) async throws {}
        func summaryUpdatesStream() -> AsyncStream<[CascadeSummary]> { AsyncStream { _ in } }
        func onBackground() {}
        func onForeground() async {}
        func disconnectAndClearCredentials() async {}

        func pinConversation(cascadeId: String, isPinned: Bool, instanceUuidOverride: String?) async throws {
            let immediate: Result<Void, Error>? = lock.withLock {
                pinCallCount += 1
                lastPinnedValue = isPinned
                let queued = queuedPinResult
                queuedPinResult = nil
                return queued
            }
            if let immediate {
                try immediate.get()
                return
            }
            try await withCheckedThrowingContinuation { (cont: CheckedContinuation<Void, Error>) in
                let raceResult: Result<Void, Error>? = lock.withLock {
                    if let queued = queuedPinResult {
                        queuedPinResult = nil
                        return queued
                    }
                    pinContinuation = cont
                    return nil
                }
                if let raceResult {
                    cont.resume(with: raceResult)
                }
            }
        }

        func setConversationUnread(cascadeId: String, isUnread: Bool, instanceUuidOverride: String?) async throws {
            let error: Error? = lock.withLock {
                unreadValues.append(isUnread)
                return unreadError
            }
            if let error { throw error }
        }

        func deleteConversation(cascadeId: String, instanceUuidOverride: String?) async throws {
            let error: Error? = lock.withLock {
                deletedIds.append(cascadeId)
                return deleteError
            }
            if let error { throw error }
        }

        func setConversationArchived(cascadeId: String, isArchived: Bool, instanceUuidOverride: String?) async throws {
            let immediate: Result<Void, Error>? = lock.withLock {
                archiveCallCount += 1
                lastArchivedValue = isArchived
                let queued = queuedArchiveResult
                queuedArchiveResult = nil
                return queued
            }
            if let immediate {
                try immediate.get()
                return
            }
            try await withCheckedThrowingContinuation { (cont: CheckedContinuation<Void, Error>) in
                let raceResult: Result<Void, Error>? = lock.withLock {
                    if let queued = queuedArchiveResult {
                        queuedArchiveResult = nil
                        return queued
                    }
                    archiveContinuation = cont
                    return nil
                }
                if let raceResult {
                    cont.resume(with: raceResult)
                }
            }
        }

        func resolvePin(error: Error? = nil) {
            let result: Result<Void, Error> = error.map { .failure($0) } ?? .success(())
            let cont: CheckedContinuation<Void, Error>? = lock.withLock {
                if let existing = pinContinuation {
                    pinContinuation = nil
                    return existing
                }
                queuedPinResult = result
                return nil
            }
            cont?.resume(with: result)
        }

        func resolveArchive(error: Error? = nil) {
            let result: Result<Void, Error> = error.map { .failure($0) } ?? .success(())
            let cont: CheckedContinuation<Void, Error>? = lock.withLock {
                if let existing = archiveContinuation {
                    archiveContinuation = nil
                    return existing
                }
                queuedArchiveResult = result
                return nil
            }
            cont?.resume(with: result)
        }
    }

    private func makeHost(hostName: String = "MacBook", isOnline: Bool = true) -> RemoteHostInstance {
        RemoteHostInstance(
            instanceId: "inst-test",
            hostname: hostName,
            version: "2.4.0",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://localhost:8443")!,
            isOnline: isOnline,
            latencyMs: 12,
            certificateFingerprintSHA256: "SHA256:TEST"
        )
    }

    private func makeInMemoryStore(hostName: String = "MacBook", isOnline: Bool = true) -> AntigravitySessionStore {
        let host = makeHost(hostName: hostName, isOnline: isOnline)
        return AntigravitySessionStore(
            hosts: [host],
            activeHost: host,
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            preferencesStore: InMemoryPreferencesStore(),
            createInitialRPCClient: false
        )
    }

    private func makeLiveStore(
        engine: DeferredPinArchiveKmpEngine,
        hostName: String = "MacBook",
        isOnline: Bool = true
    ) -> AntigravitySessionStore {
        let store = makeInMemoryStore(hostName: hostName, isOnline: isOnline)
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = isOnline
        store.kmpEngine = engine
        store.actionFeedbackAutoDismissEnabled = false
        store.actionFeedbackPendingDelayNanoseconds = 20_000_000 // 20ms for fast deterministic tests
        store.summaries = [
            CascadeSummary(
                cascadeId: "cas-001",
                title: "Test conversation",
                projectSlug: "pocketion",
                workspaceUri: "file:///Users/dev/pocketion",
                status: .done,
                stepCount: 3,
                isPinned: false,
                isArchived: false,
                isUnread: false
            )
        ]
        return store
    }

    private func waitUntil(
        timeoutNanoseconds: UInt64 = 2_000_000_000,
        pollIntervalNanoseconds: UInt64 = 5_000_000,
        condition: @MainActor () -> Bool
    ) async throws -> Bool {
        let deadline = DispatchTime.now().uptimeNanoseconds &+ timeoutNanoseconds
        while !condition() {
            if DispatchTime.now().uptimeNanoseconds >= deadline {
                return false
            }
            try await Task.sleep(nanoseconds: pollIntervalNanoseconds)
        }
        return true
    }

    func testPinPostsNothingUntilHostConfirmsThenPinnedToTheTop() async throws {
        let engine = DeferredPinArchiveKmpEngine()
        let store = makeLiveStore(engine: engine)
        store.actionFeedbackPendingDelayNanoseconds = 600_000_000 // 0.6s

        store.togglePinCascade("cas-001")

        // Optimistic flip happens immediately, but no toast yet before 0.6s or host confirmation
        XCTAssertTrue(store.summaries.first?.isPinned == true)
        XCTAssertNil(store.currentActionFeedback)

        try await Task.sleep(nanoseconds: 20_000_000)
        XCTAssertNil(store.currentActionFeedback)

        // Host confirms -> posts "Pinned to the top"
        engine.resolvePin()
        let confirmed = try await waitUntil {
            store.currentActionFeedback?.kind == .pin && store.currentActionFeedback?.tone == .success
        }
        XCTAssertTrue(confirmed, "Expected confirmed pin toast after host confirmation")

        XCTAssertEqual(store.currentActionFeedback?.kind, .pin)
        XCTAssertEqual(store.currentActionFeedback?.textEn, "Pinned to the top")
        XCTAssertEqual(store.currentActionFeedback?.textZh, "已置顶")
        XCTAssertNil(store.compatibilityNoticeText)
    }

    func testPinShowsPendingSpinnerAfterDelayUntilHostConfirms() async throws {
        let engine = DeferredPinArchiveKmpEngine()
        let store = makeLiveStore(engine: engine)
        store.actionFeedbackPendingDelayNanoseconds = 15_000_000 // 15ms

        store.togglePinCascade("cas-001")
        let showedPending = try await waitUntil {
            store.currentActionFeedback?.tone == .progress
        }
        XCTAssertTrue(showedPending, "Expected pending spinner toast after delay")
        XCTAssertEqual(store.currentActionFeedback?.textEn, "Pinning\u{2026}")
        var felt: [PocketIonFeel] = []
        store.onFeel = { felt.append($0) }

        engine.resolvePin()
        let confirmed = try await waitUntil {
            store.currentActionFeedback?.tone == .success
        }
        XCTAssertTrue(confirmed, "Expected confirmed pin toast after host confirmation")
        XCTAssertEqual(store.currentActionFeedback?.textEn, "Pinned to the top")
        XCTAssertEqual(felt, [.worked], "It worked, after a wait that could be seen")
    }

    func testFailedPinRollsBackAndPostsToastWithTryAgainAndNoTopBanner() async throws {
        let engine = DeferredPinArchiveKmpEngine()
        let store = makeLiveStore(engine: engine, hostName: "MacBook", isOnline: false)

        store.togglePinCascade("cas-001")
        XCTAssertTrue(store.summaries.first?.isPinned == true)

        engine.resolvePin(error: NSError(domain: "Test", code: -1009, userInfo: [NSLocalizedDescriptionKey: "Host is offline"]))
        let rolledBackWithError = try await waitUntil {
            store.summaries.first?.isPinned == false && store.currentActionFeedback?.tone == .error
        }
        XCTAssertTrue(rolledBackWithError, "Expected optimistic pin rollback and error toast")

        // Optimistic state rolled back
        XCTAssertEqual(store.summaries.first?.isPinned, false)
        // Posted in toast slot, NOT top banner
        XCTAssertNil(store.compatibilityNoticeText)
        XCTAssertEqual(store.currentActionFeedback?.tone, .error)
        XCTAssertEqual(store.currentActionFeedback?.textEn, "Couldn’t pin \u{00B7} MacBook is offline")
        XCTAssertEqual(store.currentActionFeedback?.action?.labelEn, "Retry")
    }

    func testArchiveUndoRestoresConversation() async throws {
        let store = makeInMemoryStore()
        store.isVerificationMode = true
        store.actionFeedbackAutoDismissEnabled = false
        store.summaries = [
            CascadeSummary(
                cascadeId: "cas-arch",
                title: "Archive me",
                projectSlug: "pocketion",
                workspaceUri: "file:///Users/dev/pocketion",
                status: .done,
                stepCount: 3,
                isPinned: false,
                isArchived: false,
                isUnread: false
            )
        ]

        store.setCascadeArchived("cas-arch", isArchived: true)
        let archivedPosted = try await waitUntil {
            store.currentActionFeedback?.kind == .archive
        }
        XCTAssertTrue(archivedPosted, "Expected Archived toast")

        XCTAssertEqual(store.summaries.first?.isArchived, true)
        XCTAssertEqual(store.currentActionFeedback?.textEn, "Archived")
        XCTAssertEqual(store.currentActionFeedback?.action?.labelEn, "Undo")

        // Tap Undo
        store.invokeCurrentActionFeedbackAction()
        let unarchivedPosted = try await waitUntil {
            store.summaries.first?.isArchived == false && store.currentActionFeedback?.kind == .unarchive
        }
        XCTAssertTrue(unarchivedPosted, "Expected Moved back to the list toast after Undo")

        XCTAssertEqual(store.summaries.first?.isArchived, false)
        XCTAssertEqual(store.currentActionFeedback?.textEn, "Moved back to the list")
        XCTAssertNil(store.currentActionFeedback?.action)
    }

    func testCopyIdPostsToastAndOnlyOneToastVisibleAtATime() {
        let store = makeInMemoryStore()
        store.actionFeedbackAutoDismissEnabled = false

        store.notifyConversationIdCopied("cas-001")
        XCTAssertEqual(store.currentActionFeedback?.kind, .copyID)
        XCTAssertEqual(store.currentActionFeedback?.textEn, "ID copied")
        XCTAssertEqual(store.currentActionFeedback?.textZh, "已复制 ID")

        let firstId = store.currentActionFeedback?.id
        store.postActionFeedback(.confirmedPin(isPinned: true))
        XCTAssertNotEqual(store.currentActionFeedback?.id, firstId)
        XCTAssertEqual(store.currentActionFeedback?.textEn, "Pinned to the top")
    }

    // MARK: Undo after the list has refreshed

    /// The only list in it is this one, from the computer that answers.
    private func refreshed(_ store: AntigravitySessionStore, with summaries: [CascadeSummary]) async {
        await store.applyScopedHostRefreshResult(
            ScopedWorkspaceSyncResult(
                workspaces: [],
                summaries: summaries,
                refreshedLocalHostUuids: ["inst-test"],
                refreshedLocalHostNames: ["MacBook"]
            ),
            for: .localHost(id: "inst-test", name: "MacBook")
        )
    }

    private func conversation(
        isPinned: Bool = false,
        isArchived: Bool = false,
        isUnread: Bool = false
    ) -> CascadeSummary {
        CascadeSummary(
            cascadeId: "chat-001",
            title: "Test conversation",
            projectSlug: "pocketion",
            workspaceUri: "file:///Users/dev/pocketion",
            status: .done,
            stepCount: 3,
            updatedAt: Date(timeIntervalSince1970: 1_750_000_000),
            isPinned: isPinned,
            isArchived: isArchived,
            isUnread: isUnread,
            originInstanceUuid: "inst-test",
            originHostName: "MacBook",
            hasAuthoritativeAnnotations: true
        )
    }

    private func makeLiveStore(
        engine: DeferredPinArchiveKmpEngine,
        with summary: CascadeSummary
    ) -> AntigravitySessionStore {
        let store = makeLiveStore(engine: engine)
        store.summaries = [summary]
        return store
    }

    private func toast(_ store: AntigravitySessionStore, says text: String) async throws -> Bool {
        try await waitUntil { store.currentActionFeedback?.textEn == text }
    }

    func testPinHasUndoAndUnpinHasNone() async throws {
        let engine = DeferredPinArchiveKmpEngine()
        let store = makeLiveStore(engine: engine, with: conversation())
        store.togglePinCascade("chat-001")
        engine.resolvePin()
        let pinned = try await toast(store, says: "Pinned to the top")
        XCTAssertTrue(pinned)
        XCTAssertEqual(store.currentActionFeedback?.action?.labelEn, "Undo")

        engine.resolvePin()
        store.invokeCurrentActionFeedbackAction()
        let unpinned = try await toast(store, says: "Unpinned")
        XCTAssertTrue(unpinned)
        XCTAssertNil(store.currentActionFeedback?.action)
        XCTAssertEqual(engine.lastPinnedValue, false)
    }

    func testUndoOfPinUnpinsAndNeverPinsAgain() async throws {
        let engine = DeferredPinArchiveKmpEngine()
        let store = makeLiveStore(engine: engine, with: conversation())
        store.togglePinCascade("chat-001")
        engine.resolvePin()
        let pinned = try await toast(store, says: "Pinned to the top")
        XCTAssertTrue(pinned)

        // The pin was taken back on the computer meanwhile. Undo sets the value, it doesn't toggle.
        store.clearPendingPinOverride(cascadeId: "chat-001")
        await refreshed(store, with: [conversation(isPinned: false)])
        XCTAssertEqual(store.summaries.first?.isPinned, false)
        engine.resolvePin()
        store.invokeCurrentActionFeedbackAction()

        let unpinned = try await toast(store, says: "Unpinned")
        XCTAssertTrue(unpinned)
        XCTAssertEqual(store.summaries.first?.isPinned, false)
        XCTAssertEqual(engine.lastPinnedValue, false)
    }

    func testUndoOfPinReachesTheComputerWhenTheListHasDroppedTheConversation() async throws {
        let engine = DeferredPinArchiveKmpEngine()
        let store = makeLiveStore(engine: engine, with: conversation())
        store.togglePinCascade("chat-001")
        engine.resolvePin()
        let pinned = try await toast(store, says: "Pinned to the top")
        XCTAssertTrue(pinned)

        await refreshed(store, with: [])
        XCTAssertTrue(store.summaries.isEmpty)
        engine.resolvePin()
        store.invokeCurrentActionFeedbackAction()

        let unpinned = try await toast(store, says: "Unpinned")
        XCTAssertTrue(unpinned)
        XCTAssertEqual(engine.pinCallCount, 2)
        XCTAssertEqual(engine.lastPinnedValue, false)
    }

    func testMarkAsReadHasUndoThatStillWorksAfterARefreshAndMarkAsUnreadSaysNothing() async throws {
        let engine = DeferredPinArchiveKmpEngine()
        let store = makeLiveStore(engine: engine, with: conversation(isUnread: true))

        store.toggleUnreadCascade("chat-001")
        XCTAssertEqual(store.summaries.first?.isUnread, false)
        XCTAssertEqual(store.currentActionFeedback?.textEn, "Marked as read")
        XCTAssertEqual(store.currentActionFeedback?.textZh, "已标为已读")
        XCTAssertEqual(store.currentActionFeedback?.action?.labelEn, "Undo")

        await refreshed(store, with: [conversation(isUnread: false)])
        store.invokeCurrentActionFeedbackAction()
        XCTAssertEqual(store.summaries.first?.isUnread, true)
        XCTAssertNil(store.currentActionFeedback)

        // A list from before Undo doesn't mark it as read again.
        await refreshed(store, with: [conversation(isUnread: false)])
        XCTAssertEqual(store.summaries.first?.isUnread, true)
        let told = try await waitUntil { engine.unreadValues == [false, true] }
        XCTAssertTrue(told, "\(engine.unreadValues)")
    }

    func testFailedMarkAsReadPutsTheDotBackAndOffersRetry() async throws {
        let engine = DeferredPinArchiveKmpEngine()
        engine.unreadError = AntigravityRPCError.unauthorized("Signed out")
        let store = makeLiveStore(engine: engine, with: conversation(isUnread: true))

        store.toggleUnreadCascade("chat-001")
        let failed = try await toast(store, says: "Couldn’t mark as read \u{00B7} Google sign-in expired")
        XCTAssertTrue(failed)
        XCTAssertEqual(store.summaries.first?.isUnread, true)
        XCTAssertEqual(store.currentActionFeedback?.textZh, "无法标为已读 \u{00B7} Google 登录已过期")
        XCTAssertEqual(store.currentActionFeedback?.action?.labelEn, "Retry")
        XCTAssertNil(store.compatibilityNoticeText)

        engine.unreadError = nil
        store.invokeCurrentActionFeedbackAction()
        XCTAssertEqual(store.summaries.first?.isUnread, false)
        XCTAssertEqual(store.currentActionFeedback?.textEn, "Marked as read")
    }

    func testWithoutTheComputerWhatWasDoneIsPutBackAndOffersRetry() async throws {
        let store = makeLiveStore(engine: DeferredPinArchiveKmpEngine(), with: conversation(isUnread: true))
        store.kmpEngine = nil
        store.rpcClient = nil

        store.toggleUnreadCascade("chat-001")
        let notRead = try await toast(store, says: "Couldn’t mark as read \u{00B7} MacBook is offline")
        XCTAssertTrue(notRead, "\(store.currentActionFeedback?.textEn ?? "-")")
        XCTAssertEqual(store.summaries.first?.isUnread, true)

        store.renameCascade("chat-001", newTitle: "Another name")
        let notRenamed = try await toast(store, says: "Couldn’t rename the conversation \u{00B7} MacBook is offline")
        XCTAssertTrue(notRenamed, "\(store.currentActionFeedback?.textEn ?? "-")")
        XCTAssertEqual(store.summaries.first?.title, "Test conversation")
        XCTAssertEqual(store.currentActionFeedback?.action?.labelEn, "Retry")

        store.deleteCascade("chat-001")
        let notDeleted = try await toast(store, says: "Couldn’t delete the conversation \u{00B7} MacBook is offline")
        XCTAssertTrue(notDeleted, "\(store.currentActionFeedback?.textEn ?? "-")")
        XCTAssertEqual(store.summaries.map(\.cascadeId), ["chat-001"])
    }

    func testAFailedWriteSaysWhatAndWhyInBothLanguagesAndRetryDoesItAgain() async throws {
        let engine = DeferredPinArchiveKmpEngine()
        engine.deleteError = AntigravityRPCError.httpError(statusCode: 500, body: "internal")
        let store = makeLiveStore(engine: engine, with: conversation())

        store.deleteCascade("chat-001")
        let failed = try await toast(store, says: "Couldn’t delete the conversation \u{00B7} MacBook answered with an error.")
        XCTAssertTrue(failed, "\(store.currentActionFeedback?.textEn ?? "-")")
        XCTAssertEqual(
            store.currentActionFeedback?.textZh,
            "无法删除对话 \u{00B7} " + PocketIonWords.answeredWithError("MacBook", .zhHans)
        )
        XCTAssertEqual(store.currentActionFeedback?.autoDismissMilliseconds, PocketIonSpec.Toast.withAction)
        XCTAssertEqual(store.summaries.count, 1)

        engine.deleteError = nil
        store.invokeCurrentActionFeedbackAction()
        let deleted = try await waitUntil { store.summaries.isEmpty && engine.deletedIds.count == 2 }
        XCTAssertTrue(deleted)
    }

    func testAFailedWriteAfterTheSignInExpiredSaysSo() async throws {
        let engine = DeferredPinArchiveKmpEngine()
        engine.deleteError = AntigravityRPCError.httpError(statusCode: 401, body: "")
        let store = makeLiveStore(engine: engine, with: conversation())
        store.deleteCascade("chat-001")
        let failed = try await toast(store, says: "Couldn’t delete the conversation \u{00B7} Google sign-in expired")
        XCTAssertTrue(failed, "\(store.currentActionFeedback?.textEn ?? "-")")
        XCTAssertEqual(store.summaries.count, 1)
    }

    func testUndoOfMarkAllAsReadWorksAfterARefresh() async throws {
        let store = makeLiveStore(engine: DeferredPinArchiveKmpEngine(), with: conversation(isUnread: true))
        store.markHomeUnreadAsReadWithUndo(store.summaries)
        XCTAssertEqual(store.currentActionFeedback?.textEn, "Marked 1 as read")

        await refreshed(store, with: [conversation(isUnread: false)])
        store.invokeCurrentActionFeedbackAction()
        XCTAssertEqual(store.summaries.first?.isUnread, true)
        await refreshed(store, with: [conversation(isUnread: false)])
        XCTAssertEqual(store.summaries.first?.isUnread, true)
    }

    func testUndoOfArchiveBringsBackAConversationTheRefreshedListLeftOut() async throws {
        let engine = DeferredPinArchiveKmpEngine()
        let store = makeLiveStore(engine: engine, with: conversation(isPinned: true))
        store.setCascadeArchived("chat-001", isArchived: true)
        engine.resolveArchive()
        let archived = try await toast(store, says: "Archived")
        XCTAssertTrue(archived)

        await refreshed(store, with: [])
        XCTAssertTrue(store.summaries.isEmpty)
        engine.resolveArchive()
        store.invokeCurrentActionFeedbackAction()

        XCTAssertEqual(store.summaries.first?.title, "Test conversation")
        XCTAssertEqual(store.summaries.first?.isArchived, false)
        XCTAssertEqual(store.summaries.first?.isPinned, true)
        let movedBack = try await toast(store, says: "Moved back to the list")
        XCTAssertTrue(movedBack)
        XCTAssertNil(store.currentActionFeedback?.action)
        XCTAssertEqual(engine.archiveCallCount, 2, "Undo has to tell the computer")
        XCTAssertEqual(engine.lastArchivedValue, false)

        // The computer's next list can still be without it.
        await refreshed(store, with: [])
        XCTAssertEqual(store.summaries.count, 1)
    }

    func testAListFromBeforeUndoDoesNotArchiveAgain() async throws {
        let engine = DeferredPinArchiveKmpEngine()
        let store = makeLiveStore(engine: engine, with: conversation())
        store.setCascadeArchived("chat-001", isArchived: true)
        engine.resolveArchive()
        let archived = try await toast(store, says: "Archived")
        XCTAssertTrue(archived)
        engine.resolveArchive()
        store.invokeCurrentActionFeedbackAction()

        await refreshed(store, with: [conversation(isArchived: true)])
        XCTAssertEqual(store.summaries.first?.isArchived, false)

        // Once the computer has said the same, it decides again.
        await refreshed(store, with: [conversation(isArchived: false)])
        await refreshed(store, with: [conversation(isArchived: true)])
        XCTAssertEqual(store.summaries.first?.isArchived, true)
    }

    func testTheArchiveOverrideEndsAfterItsTime() {
        let store = makeInMemoryStore()
        store.recordPendingArchiveOverride(cascadeId: "chat-001", isArchived: false)
        let late = conversation(isArchived: true)
        XCTAssertFalse(store.resolveMergedArchiveState(cascadeId: "chat-001", existingArchived: false, incoming: late))
        XCTAssertTrue(store.resolveMergedArchiveState(
            cascadeId: "chat-001", existingArchived: false, incoming: late, now: Date().addingTimeInterval(16)
        ))
        XCTAssertTrue(store.pendingArchiveOverrideByCascadeId.isEmpty)
    }

    func testFailedArchiveRestoresTheRowAndItsPin() async throws {
        let engine = DeferredPinArchiveKmpEngine()
        let store = makeLiveStore(engine: engine, with: conversation(isPinned: true))
        store.setCascadeArchived("chat-001", isArchived: true)
        XCTAssertEqual(store.summaries.first?.isPinned, false)
        engine.resolveArchive(error: AntigravityRPCError.unauthorized("Signed out"))
        let failed = try await waitUntil { store.currentActionFeedback?.tone == .error }
        XCTAssertTrue(failed)
        XCTAssertEqual(store.summaries.first?.isArchived, false)
        XCTAssertEqual(store.summaries.first?.isPinned, true)
        XCTAssertTrue(store.pendingArchiveOverrideByCascadeId.isEmpty)
    }

    func testRetryOfAFailedUndoKeepsThePin() async throws {
        let engine = DeferredPinArchiveKmpEngine()
        let store = makeLiveStore(engine: engine, with: conversation(isPinned: true))
        store.setCascadeArchived("chat-001", isArchived: true)
        engine.resolveArchive()
        let archived = try await toast(store, says: "Archived")
        XCTAssertTrue(archived)

        engine.resolveArchive(error: AntigravityRPCError.unauthorized("Signed out"))
        store.invokeCurrentActionFeedbackAction()
        let failed = try await waitUntil { store.currentActionFeedback?.tone == .error }
        XCTAssertTrue(failed)
        XCTAssertEqual(store.summaries.first?.isArchived, true)

        engine.resolveArchive()
        store.invokeCurrentActionFeedbackAction()
        XCTAssertEqual(store.summaries.first?.isArchived, false)
        XCTAssertEqual(store.summaries.first?.isPinned, true)
    }

    // MARK: How long a toast stays

    private func shortToast(_ id: String, hasButton: Bool) -> ActionFeedback {
        ActionFeedback(
            id: id,
            kind: .general,
            textEn: id,
            textZh: id,
            action: hasButton ? ActionFeedbackAction(id: "undo", labelEn: "Undo", labelZh: "撤销") : nil,
            autoDismissMilliseconds: 40
        )
    }

    func testCopiedSaysWhatWasCopiedAndHasNoButton() {
        XCTAssertEqual(ActionFeedback.copied().localizedText(isChinese: false), "Copied")
        XCTAssertEqual(ActionFeedback.copied().localizedText(isChinese: true), "已复制")
        let path = ActionFeedback.copied(en: "Path copied", zh: "已复制路径")
        XCTAssertEqual(path.localizedText(isChinese: true), "已复制路径")
        XCTAssertNil(path.action)
        XCTAssertEqual(path.autoDismissMilliseconds, PocketIonSpec.Toast.plain)
    }

    func testWhatFailedOffTheScreenOffersToDoItAgain() {
        let failed = ActionFeedback.failed(
            en: "Couldn’t share the diagram",
            zh: "无法分享这张图表",
            needs: .nothing,
            retryActionId: "retry_share_diagram"
        )
        XCTAssertEqual(failed.tone, .error)
        XCTAssertEqual(failed.action?.localizedLabel(isChinese: false), "Retry")
        XCTAssertEqual(failed.action?.localizedLabel(isChinese: true), "重试")
        XCTAssertEqual(failed.autoDismissMilliseconds, PocketIonSpec.Toast.withAction)

        // Where the button is on the page there is none in the toast, and more time to read.
        let withoutButton = ActionFeedback.failed(en: "Couldn’t share", zh: "无法分享", needs: .nothing, retryActionId: nil)
        XCTAssertNil(withoutButton.action)
        XCTAssertEqual(withoutButton.autoDismissMilliseconds, PocketIonSpec.Toast.notice)
    }

    func testWithAScreenReaderAToastWithAButtonStays() async throws {
        let store = makeInMemoryStore()
        store.setScreenReaderOn(true)
        store.postActionFeedback(shortToast("read", hasButton: true))
        try await Task.sleep(nanoseconds: 200_000_000)
        XCTAssertEqual(store.currentActionFeedback?.id, "read")

        // One without a button goes by itself all the same.
        store.postActionFeedback(shortToast("copy", hasButton: false))
        let wentByItself = try await waitUntil { store.currentActionFeedback == nil }
        XCTAssertTrue(wentByItself)

        // Switched off while the toast shows: its time starts now.
        store.postActionFeedback(shortToast("read", hasButton: true))
        store.setScreenReaderOn(false)
        let wentOnceOff = try await waitUntil { store.currentActionFeedback == nil }
        XCTAssertTrue(wentOnceOff)
    }

    func testAToastUnderASheetWaitsUntilTheSheetIsClosed() async throws {
        let store = makeInMemoryStore()
        store.setActionFeedbackHeld(true)
        store.postActionFeedback(shortToast("copy", hasButton: false))
        try await Task.sleep(nanoseconds: 200_000_000)
        XCTAssertEqual(store.currentActionFeedback?.id, "copy")

        store.setActionFeedbackHeld(false)
        let went = try await waitUntil { store.currentActionFeedback == nil }
        XCTAssertTrue(went)
    }

    func testANoticeIsAToastOfSixSecondsAndClosingItClearsTheNotice() {
        let store = makeLiveStore(engine: DeferredPinArchiveKmpEngine())
        store.presentCompatibilityNotice("MacBook Pro needs a newer Antigravity to share a page.")
        let toast = store.currentActionFeedback
        XCTAssertEqual(toast?.kind, .notice)
        XCTAssertEqual(toast?.tone, .error)
        XCTAssertNil(toast?.action)
        XCTAssertEqual(toast?.autoDismissMilliseconds, 6000)
        XCTAssertEqual(toast?.textEn, store.compatibilityNoticeText)
        store.dismissActionFeedback(id: toast?.id)
        XCTAssertNil(store.compatibilityNoticeText)

        // The other way round, however the text is cleared, and a newer toast is left alone.
        store.presentCompatibilityNotice("Something else went wrong.")
        store.dismissCompatibilityNotice()
        XCTAssertNil(store.currentActionFeedback)
        store.presentCompatibilityNotice("Something else went wrong.")
        store.compatibilityNoticeText = nil
        XCTAssertNil(store.currentActionFeedback)
        store.presentCompatibilityNotice("Something else went wrong.")
        store.notifyConversationIdCopied("chat-001")
        store.dismissCompatibilityNotice()
        XCTAssertEqual(store.currentActionFeedback?.kind, .copyID)
    }

    func testNoNoticeToastInVerificationMode() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.presentCompatibilityNotice("Something went wrong.")
        XCTAssertNil(store.currentActionFeedback)
    }
}
