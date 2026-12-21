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

        engine.resolvePin()
        let confirmed = try await waitUntil {
            store.currentActionFeedback?.tone == .success
        }
        XCTAssertTrue(confirmed, "Expected confirmed pin toast after host confirmation")
        XCTAssertEqual(store.currentActionFeedback?.textEn, "Pinned to the top")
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
        XCTAssertEqual(store.currentActionFeedback?.textEn, "Couldn't pin \u{00B7} MacBook is offline")
        XCTAssertEqual(store.currentActionFeedback?.action?.labelEn, "Try again")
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

    func testChatOverflowMenuHasNoPopoverOrAttachmentChipFillOrSleep() throws {
        let repoRoot = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent() // AntigravityDataTests
            .deletingLastPathComponent() // Tests
            .deletingLastPathComponent() // AntigravityData
            .deletingLastPathComponent() // Packages
            .deletingLastPathComponent() // ios
            .deletingLastPathComponent() // apps
            .deletingLastPathComponent() // repo root

        let chatVCPath = repoRoot.appendingPathComponent("apps/ios/App/ViewControllers/Cascade/CascadeChatViewController.swift")
        let chatSource = try String(contentsOf: chatVCPath, encoding: .utf8)
        XCTAssertFalse(chatSource.contains("isChatMenuPopoverPresented"), "Chat overflow menu must use native Menu, not custom popover state")
        XCTAssertFalse(chatSource.contains("chatOverflowMenuPopoverContent"), "Custom chatOverflowMenuPopoverContent should be removed")
        XCTAssertFalse(chatSource.contains("chatMenuPopoverRow"), "Custom chatMenuPopoverRow should be removed")
        XCTAssertFalse(chatSource.contains("Background Tasks & Swarm"), "Background Tasks & Swarm must be renamed to Background tasks")

        let toastPath = repoRoot.appendingPathComponent("apps/ios/SharedUI/DesignSystem/PocketIonToast.swift")
        let toastSource = try String(contentsOf: toastPath, encoding: .utf8)
        XCTAssertFalse(toastSource.contains("UIApplication.shared"), "DesignSystem PocketIonToast must never call UIApplication.shared")
    }
}
