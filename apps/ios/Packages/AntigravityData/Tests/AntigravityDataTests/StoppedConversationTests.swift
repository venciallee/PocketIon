import Foundation
import Testing
@testable import AntigravityData

@Suite("A conversation after Stop")
@MainActor
struct StoppedConversationTests {
    private static let cid = "cas-stopped"

    @Test("After Stop and a new message the next request can be stopped too")
    func stopSendRequest() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.activeCascadeId = Self.cid
        store.stepsByCascadeId[Self.cid] = [asked("Run the load test", 0), request(1)]
        #expect(store.canStopTurnFromComposer)
        store.stopCascadeStreaming(Self.cid)
        #expect(!store.canStopTurnFromComposer)

        store.composerDraftText = "Now the other one"
        #expect(store.sendCurrentDraft())
        store.stepsByCascadeId[Self.cid] = [
            asked("Run the load test", 0), request(1, .cancelled), asked("Now the other one", 2), request(3),
        ]
        store.summaries = [summary(.waiting)]
        #expect(!store.isCascadeStreamingForDisplay)
        #expect(store.pendingWaitingStep?.stepIndex == 3)
        #expect(store.canStopTurnFromComposer)
    }

    @Test("A message written on the computer after Stop begins a turn that can be stopped")
    func messageFromTheComputer() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.activeCascadeId = Self.cid
        store.stepsByCascadeId[Self.cid] = [asked("Run the load test", 0), request(1)]
        store.stopCascadeStreaming(Self.cid)
        // What the stopped turn asks for until its computer has heard of the Stop.
        store.stepsByCascadeId[Self.cid] = [asked("Run the load test", 0), request(1), request(2)]
        #expect(!store.canStopTurnFromComposer)

        store.stepsByCascadeId[Self.cid] = [
            asked("Run the load test", 0), request(1, .cancelled), asked("Now the other one", 2), request(3),
        ]
        store.summaries = [summary(.waiting)]
        #expect(!store.isTurnManuallyCancelled(Self.cid))
        #expect(store.canStopTurnFromComposer)
    }

    @Test("The message that was just stopped stays stopped when the computer gives it another number")
    func confirmedAfterStop() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.activeCascadeId = Self.cid
        var sent = asked("Run the load test", 0)
        sent.isOptimisticLocal = true
        store.stepsByCascadeId[Self.cid] = [sent, request(1)]
        store.stopCascadeStreaming(Self.cid)
        store.stepsByCascadeId[Self.cid] = [asked("Run the load test", 2), request(3)]
        #expect(store.isTurnManuallyCancelled(Self.cid))
    }

    @Test("A Stop that fails puts back what it changed, and the turn can be stopped again", arguments: [true, false])
    func failedStop(fromLiveActivity: Bool) async throws {
        let engine = AutomationEngineDouble(listOutcomes: [.success(AutomationListResult(items: []))])
        let store = makeStore(engine)
        engine.onCancel = { throw AntigravityRPCError.httpError(statusCode: 503, body: "unavailable") }

        try await stop(store, fromLiveActivity)

        #expect(store.stepsByCascadeId[Self.cid]?.last?.status == .waiting)
        #expect(store.summaries.first?.status == .waiting)
        #expect(store.summaries.first?.statusSubtitle == "Needs you")
        #expect(store.canStopTurnFromComposer)
    }

    @Test("What has come while a Stop was failing stays", arguments: [true, false])
    func newerStepsStay(fromLiveActivity: Bool) async throws {
        let engine = AutomationEngineDouble(listOutcomes: [.success(AutomationListResult(items: []))])
        let store = makeStore(engine)
        let newer = [asked("Run the load test", 0), request(1, .done), request(2)]
        engine.onCancel = {
            await MainActor.run {
                store.stepsByCascadeId[Self.cid] = newer
                store.summaries[0].status = .inProgress
                store.summaries[0].statusSubtitle = "Running step 2"
                store.summaries[0].updatedAt = Date()
            }
            throw AntigravityRPCError.httpError(statusCode: 503, body: "unavailable")
        }

        try await stop(store, fromLiveActivity)

        #expect(store.stepsByCascadeId[Self.cid] == newer)
        #expect(store.summaries.first?.status == .inProgress)
        #expect(store.summaries.first?.statusSubtitle == "Running step 2")
        #expect(store.canStopTurnFromComposer)
    }

    @Test("What was read or pinned while a Stop was failing stays so")
    func readMeanwhile() async throws {
        let engine = AutomationEngineDouble(listOutcomes: [.success(AutomationListResult(items: []))])
        let store = makeStore(engine)
        engine.onCancel = {
            await MainActor.run { store.summaries[0].isPinned = true }
            throw AntigravityRPCError.httpError(statusCode: 503, body: "unavailable")
        }
        try await stop(store, true)
        #expect(store.summaries.first?.status == .waiting)
        #expect(store.summaries.first?.isPinned == true)
    }

    // MARK: - Helpers

    /// Until the computer has answered. The Stop of the chat goes on by itself.
    private func stop(_ store: AntigravitySessionStore, _ fromLiveActivity: Bool) async throws {
        if fromLiveActivity {
            #expect(await !store.cancelCascadeStreamingFromLiveActivity(Self.cid))
            return
        }
        store.stopCascadeStreaming(Self.cid)
        #expect(store.manuallyCancelledCascadeIds.contains(Self.cid))
        for _ in 0..<400 where !store.manuallyCancelledCascadeIds.isEmpty { try await Task.sleep(for: .milliseconds(5)) }
    }

    private func makeStore(_ engine: AutomationEngineDouble) -> AntigravitySessionStore {
        let host = RemoteHostInstance(
            instanceId: "host-stop", hostname: "Demo", channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-stop")!, isOnline: true
        )
        let store = AntigravitySessionStore(
            hosts: [host], activeHost: host, automations: [],
            projectionStore: LocalProjectionStore(
                storageDirectory: FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
            )
        )
        store.kmpEngine = engine
        store.isVerificationMode = false
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.isDeviceNetworkReachable = true
        store.summaries = [summary(.waiting)]
        store.activeCascadeId = Self.cid
        store.stepsByCascadeId[Self.cid] = [asked("Run the load test", 0), request(1)]
        return store
    }

    private func summary(_ status: CortexStepStatus) -> CascadeSummary {
        CascadeSummary(
            cascadeId: Self.cid, title: "Load test", projectSlug: "demo", workspaceUri: "file:///demo", branchName: "main",
            status: status, stepCount: 2, updatedAt: Date(timeIntervalSinceNow: -60), statusSubtitle: "Needs you",
            originInstanceUuid: "host-stop", originHostName: "Demo"
        )
    }

    private func asked(_ text: String, _ index: Int) -> CascadeStep {
        CascadeStep(cascadeId: Self.cid, stepIndex: index, type: .userInput, status: .done, createdAt: .distantPast, userInput: text)
    }

    private func request(_ index: Int, _ status: CortexStepStatus = .waiting) -> CascadeStep {
        CascadeStep(
            cascadeId: Self.cid, stepIndex: index, type: .runCommand, status: status, createdAt: .distantPast,
            runCommand: RunCommandPayload(commandId: "c-\(index)", commandLine: "vegeta attack", cwd: ".")
        )
    }
}
