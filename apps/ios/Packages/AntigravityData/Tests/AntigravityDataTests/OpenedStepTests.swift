import Foundation
import Testing
@testable import AntigravityData

@Suite("The page of one step")
@MainActor
struct OpenedStepTests {
    private static let cid = "cas-opened-step"

    @Test("It follows the step, and stays as it was when another step has its number")
    func currentStep() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.activeCascadeId = Self.cid
        let running = call("query_p99", .inProgress, nil)
        store.stepsByCascadeId[Self.cid] = [asked("Is p99 fine?", 0), running]
        #expect(store.currentStep(of: running) == running)

        let finished = call("query_p99", .done, "180 ms")
        store.stepsByCascadeId[Self.cid] = [asked("Is p99 fine?", 0), finished]
        #expect(store.currentStep(of: running) == finished)

        store.stepsByCascadeId[Self.cid] = [asked("Is p99 fine?", 0), call("list_hosts", .done, "none")]
        #expect(store.currentStep(of: finished) == finished)
        store.stepsByCascadeId[Self.cid] = nil
        #expect(store.currentStep(of: finished) == finished)
    }

    // MARK: - Helpers

    private func asked(_ text: String, _ index: Int) -> CascadeStep {
        CascadeStep(cascadeId: Self.cid, stepIndex: index, type: .userInput, status: .done, createdAt: .distantPast, userInput: text)
    }

    private func call(_ tool: String, _ status: CortexStepStatus, _ result: String?) -> CascadeStep {
        CascadeStep(
            cascadeId: Self.cid, stepIndex: 1, type: .mcpToolCall, status: status, createdAt: .distantPast,
            mcpToolCall: McpToolCallPayload(
                serverName: "metrics", toolName: tool, argumentsPreview: "{}", resultPreview: result
            )
        )
    }
}
