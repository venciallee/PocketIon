import Foundation
import Testing
@testable import AntigravityData

@Suite("Chat First-Open P0 Regression (iOS)")
struct ChatFirstOpenP0Tests {

    private final class ClockBox: @unchecked Sendable {
        var nowMs: Int64 = 1_000
    }

    @Test("OperationDeadlineKind.chatFirstOpen & backgroundWireRepair presets match P0-2/P0-3 spec")
    func firstOpenBudgetPresets() {
        #expect(OperationDeadlineKind.chatFirstOpen.defaultTotalBudgetMs == 7_500)
        #expect(OperationDeadlineKind.chatFirstOpen.defaultSingleStageCapMs == 5_500)
        #expect(OperationDeadlineKind.chatFirstOpen.defaultUxHintAfterMs == 2_000)
        #expect(OperationDeadlineKind.backgroundWireRepair.defaultTotalBudgetMs == 3_000)
        #expect(OperationDeadlineKind.backgroundWireRepair.defaultUxHintAfterMs == nil)

        let clock = ClockBox()
        let budget = OperationDeadlineBudget(kind: .chatFirstOpen, clockMs: { clock.nowMs })
        clock.nowMs += 2_000
        #expect(budget.shouldShowUxHint())
        #expect(!budget.isExhausted())
        clock.nowMs += 5_500
        #expect(budget.isExhausted())
        let disp = budget.evaluateOutcomeDisposition()
        #expect(disp.budgetExhausted)
        #expect(!disp.shouldMarkHostOffline)
    }

    @Test("hasReadableConversationText excludes tool-only and empty placeholder steps")
    func readableConversationTextClassification() {
        let cid = "cas-readable-1"
        let userStep = CascadeStep(
            cascadeId: cid,
            stepIndex: 0,
            type: .userInput,
            status: .done,
            userInput: "Hello agent"
        )
        let replyStep = CascadeStep(
            cascadeId: cid,
            stepIndex: 1,
            type: .plannerResponse,
            status: .done,
            plannerResponse: PlannerResponsePayload(response: "Here is the fix.")
        )
        let emptyStreamingStep = CascadeStep(
            cascadeId: cid,
            stepIndex: 2,
            type: .plannerResponse,
            status: .inProgress,
            plannerResponse: PlannerResponsePayload(response: "")
        )
        let toolOnlyStep = CascadeStep(
            cascadeId: cid,
            stepIndex: 3,
            type: .runCommand,
            status: .done,
            runCommand: RunCommandPayload(commandId: "cmd-1", commandLine: "git status", cwd: "/tmp")
        )
        #expect(userStep.hasReadableConversationText)
        #expect(replyStep.hasReadableConversationText)
        #expect(!emptyStreamingStep.hasReadableConversationText)
        #expect(!toolOnlyStep.hasReadableConversationText)
        #expect(toolOnlyStep.hasRenderableChatContent)
    }

    @Test("P0-1 awaitPreloadTaskWithBoundedTimeout detaches on 20s stalled preload without waiting for child")
    func boundedPreloadTimeoutDetachesImmediately() async {
        let stalledTask = Task<[CascadeStep], Never> {
            try? await Task.sleep(nanoseconds: 20_000_000_000)
            return [
                CascadeStep(cascadeId: "cas-stall", stepIndex: 0, type: .userInput, status: .done, userInput: "Stale 3-step preload")
            ]
        }
        defer { stalledTask.cancel() }

        let startNs = DispatchTime.now().uptimeNanoseconds
        let result = await AntigravitySessionStore.awaitPreloadTaskWithBoundedTimeout(stalledTask, timeoutMs: 80)
        let elapsedMs = Int64((DispatchTime.now().uptimeNanoseconds - startNs) / 1_000_000)

        #expect(result == nil, "Stalled preload must detach cleanly on bounded wait expiry")
        // On a busy CI machine the 80 ms timer can fire more than a second late.
        #expect(elapsedMs < 10_000, "Must return after the 80ms cap without waiting for the 20s task (got \(elapsedMs)ms)")
        #expect(!stalledTask.isCancelled, "Must not forcibly cancel shared preload if other consumers may need it")
    }

    @Test("P0-1 awaitPreloadTaskWithBoundedTimeout shares healthy preload immediately")
    func healthyPreloadSharesImmediately() async {
        let expectedStep = CascadeStep(cascadeId: "cas-healthy", stepIndex: 0, type: .userInput, status: .done, userInput: "Fresh")
        let healthyTask = Task<[CascadeStep], Never> {
            try? await Task.sleep(nanoseconds: 15_000_000)
            return [expectedStep]
        }
        let result = await AntigravitySessionStore.awaitPreloadTaskWithBoundedTimeout(healthyTask, timeoutMs: 10_000)
        #expect(result?.count == 1)
        #expect(result?.first?.userInput == "Fresh")
    }

    @MainActor
    @Test("P0-1 selectCascade bumps selectionGeneration, preempts non-target preloads, and serves memory hit immediately")
    func selectCascadeMemoryHitAndPreemption() async {
        let host = RemoteHostInstance(
            instanceId: "inst-mem-1",
            hostname: "demo-mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/inst-mem-1")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        let cachedSteps = [
            CascadeStep(cascadeId: "cas-mem-1", stepIndex: 0, type: .userInput, status: .done, userInput: "Hi"),
            CascadeStep(cascadeId: "cas-mem-1", stepIndex: 1, type: .plannerResponse, status: .done, plannerResponse: PlannerResponsePayload(response: "Hello!"))
        ]
        store.stepsByCascadeId["cas-mem-1"] = cachedSteps

        let otherPreload = Task<[CascadeStep], Never> {
            try? await Task.sleep(nanoseconds: 10_000_000_000)
            return []
        }
        store.inFlightPreloadTasksByCascadeId["cas-other"] = otherPreload

        let genBefore = store.chatSelectionGeneration
        let startNs = DispatchTime.now().uptimeNanoseconds
        store.selectCascade("cas-mem-1")
        let elapsedMs = Int64((DispatchTime.now().uptimeNanoseconds - startNs) / 1_000_000)

        #expect(store.chatSelectionGeneration == genBefore + 1)
        #expect(store.activeCascadeId == "cas-mem-1")
        #expect(store.activeSteps.contains(where: { $0.hasReadableConversationText }))
        #expect(elapsedMs <= 100, "Memory hit must be immediate <= 100ms, got \(elapsedMs)ms")
        #expect(store.inFlightPreloadTasksByCascadeId["cas-other"] == nil, "Non-target preload must be preempted on selectCascade")
        #expect(otherPreload.isCancelled)

        store.selectCascade("cas-mem-1")
        #expect(store.chatSelectionGeneration == genBefore + 2)
    }

    @Test("P0-2 timeout errors are classified as timeout-like and never flip host offline")
    func timeoutClassificationProtectsHostOnlineState() {
        #expect(OperationDeadlineBudget.isTimeoutLikeError(URLError(.timedOut)))
        #expect(OperationDeadlineBudget.isTimeoutLikeError(AntigravityRPCError.httpError(statusCode: 504, body: "Gateway Timeout")))
        #expect(OperationDeadlineBudget.isTimeoutLikeError(AntigravityRPCError.httpError(statusCode: 408, body: "Request Timeout")))
        #expect(!OperationDeadlineBudget.isTimeoutLikeError(AntigravityRPCError.httpError(statusCode: 503, body: "Host is offline")))
    }
}
