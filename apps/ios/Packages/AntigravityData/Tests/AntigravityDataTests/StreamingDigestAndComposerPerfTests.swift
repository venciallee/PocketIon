import Foundation
import Testing
@testable import AntigravityData

@MainActor
struct StreamingDigestAndComposerPerfTests {
    private func makeStep(
        cascadeId: String = "cas-streaming-digest-test",
        stepIndex: Int,
        type: CortexStepType,
        status: CortexStepStatus,
        createdAt: Date = Date(),
        response: String? = nil,
        isQueuedInOutbox: Bool = false
    ) -> CascadeStep {
        CascadeStep(
            cascadeId: cascadeId,
            stepIndex: stepIndex,
            type: type,
            status: status,
            createdAt: createdAt,
            userInput: type == .userInput ? "Prompt \(stepIndex)" : nil,
            isQueuedInOutbox: isQueuedInOutbox,
            plannerResponse: response.map { PlannerResponsePayload(response: $0) }
        )
    }

    @Test
    func isCascadeStreamingDigestCachesAndInvalidatesAcrossStepMutations() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let cid = "cas-streaming-digest-test"
        let now = Date()
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Streaming Digest Test",
                projectSlug: "sample-repo",
                workspaceUri: "file:///Users/dev/sample-repo",
                branchName: "main",
                status: .done,
                stepCount: 2,
                updatedAt: now,
                relativeTimeLabel: "now",
                statusSubtitle: "Done"
            )
        ]
        store.activeCascadeId = cid

        // 1. Completed turn -> not streaming, digest populated and reused across repeated reads.
        store.stepsByCascadeId[cid] = [
            makeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, createdAt: now),
            makeStep(cascadeId: cid, stepIndex: 1, type: .plannerResponse, status: .done, createdAt: now, response: "Done.")
        ]
        #expect(!store.isCascadeStreaming)
        #expect(store.stepsStreamingDigestCacheByCascadeId[cid]?.terminalTurnStatus == .done)
        #expect(store.stepsStreamingDigestCacheByCascadeId[cid]?.hasActiveTrailing == false)
        // Repeated read hits O(1) cache cleanly.
        #expect(!store.isCascadeStreaming)

        // 2. New active trailing step mutates stepsByCascadeId -> cache invalidates immediately.
        store.stepsByCascadeId[cid] = [
            makeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, createdAt: now),
            makeStep(cascadeId: cid, stepIndex: 1, type: .plannerResponse, status: .done, createdAt: now, response: "Done."),
            makeStep(cascadeId: cid, stepIndex: 2, type: .userInput, status: .done, createdAt: now),
            makeStep(cascadeId: cid, stepIndex: 3, type: .viewFile, status: .inProgress, createdAt: now)
        ]
        #expect(store.stepsStreamingDigestCacheByCascadeId[cid] == nil)
        #expect(store.isCascadeStreaming)
        #expect(store.stepsStreamingDigestCacheByCascadeId[cid]?.hasActiveTrailing == true)

        // 3. Queued outbox step suppresses streaming when summary is pending.
        store.stepsByCascadeId[cid] = [
            makeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .pending, createdAt: now, isQueuedInOutbox: true)
        ]
        #expect(!store.isCascadeStreaming)
        #expect(store.stepsStreamingDigestCacheByCascadeId[cid]?.hasQueuedOutbox == true)

        // 4. Error step terminates streaming cleanly.
        store.stepsByCascadeId[cid] = [
            makeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, createdAt: now),
            makeStep(cascadeId: cid, stepIndex: 1, type: .errorMessage, status: .error, createdAt: now)
        ]
        #expect(!store.isCascadeStreaming)
        #expect(store.stepsStreamingDigestCacheByCascadeId[cid]?.terminalTurnStatus == .error)

        // 5. Stale trailing inProgress step (> 120s old) on settled `.done` summary is not streaming.
        let staleDate = now.addingTimeInterval(-300)
        store.stepsByCascadeId[cid] = [
            makeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, createdAt: staleDate),
            makeStep(cascadeId: cid, stepIndex: 1, type: .viewFile, status: .inProgress, createdAt: staleDate)
        ]
        #expect(!store.isCascadeStreaming)
    }

    @Test
    func zeroCopyTailHelpersMatchSemanticsAcrossHousekeepingWaitingAndEvidenceBlocks() {
        let now = Date()
        let stepsWithActiveEvidenceAndHousekeeping: [CascadeStep] = [
            makeStep(stepIndex: 0, type: .userInput, status: .done, createdAt: now),
            makeStep(stepIndex: 1, type: .viewFile, status: .inProgress, createdAt: now),
            makeStep(stepIndex: 2, type: .search, status: .done, createdAt: now),
            makeStep(stepIndex: 3, type: .checkpoint, status: .done, createdAt: now)
        ]
        #expect(CascadeStep.activeTrailingStep(in: stepsWithActiveEvidenceAndHousekeeping)?.stepIndex == 1)
        #expect(CascadeStep.latestTurnTerminalStatus(in: stepsWithActiveEvidenceAndHousekeeping) == nil)

        let stepsWithWaitingMidTurn: [CascadeStep] = [
            makeStep(stepIndex: 0, type: .userInput, status: .done, createdAt: now),
            makeStep(stepIndex: 1, type: .runCommand, status: .waiting, createdAt: now),
            makeStep(stepIndex: 2, type: .plannerResponse, status: .done, createdAt: now, response: "Awaiting approval")
        ]
        #expect(CascadeStep.latestTurnTerminalStatus(in: stepsWithWaitingMidTurn) == nil)

        let stepsWithCancelledTail: [CascadeStep] = [
            makeStep(stepIndex: 0, type: .userInput, status: .done, createdAt: now),
            makeStep(stepIndex: 1, type: .runCommand, status: .cancelled, createdAt: now),
            makeStep(stepIndex: 2, type: .checkpoint, status: .done, createdAt: now)
        ]
        #expect(CascadeStep.latestTurnTerminalStatus(in: stepsWithCancelledTail) == .cancelled)
        #expect(CascadeStep.activeTrailingStep(in: stepsWithCancelledTail) == nil)
    }
}
