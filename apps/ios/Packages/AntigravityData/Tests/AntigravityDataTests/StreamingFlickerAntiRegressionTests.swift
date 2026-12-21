import Foundation
import Testing
@testable import AntigravityData

@MainActor
struct StreamingFlickerAntiRegressionTests {

    private func makeSummary(
        cascadeId: String = "cas-flicker-ios",
        status: CortexStepStatus = .inProgress,
        stepCount: Int = 8,
        originInstanceUuid: String? = "inst-active",
        originHostName: String = "dev-host-a",
        hasExplicitStatus: Bool = true,
        updatedAt: Date = Date()
    ) -> CascadeSummary {
        CascadeSummary(
            cascadeId: cascadeId,
            title: "Streaming Flicker Test",
            projectSlug: "sample-repo",
            workspaceUri: "file:///Users/dev/sample-repo",
            branchName: "main",
            status: status,
            stepCount: stepCount,
            updatedAt: updatedAt,
            relativeTimeLabel: "now",
            statusSubtitle: status == .inProgress ? "Working..." : "Done",
            originInstanceUuid: originInstanceUuid,
            originHostName: originHostName,
            hasExplicitStatus: hasExplicitStatus
        )
    }

    private func makeStep(
        cascadeId: String = "cas-flicker-ios",
        stepIndex: Int,
        type: CortexStepType,
        status: CortexStepStatus,
        createdAt: Date = Date(),
        response: String? = nil,
        runCommand: RunCommandPayload? = nil
    ) -> CascadeStep {
        CascadeStep(
            cascadeId: cascadeId,
            stepIndex: stepIndex,
            type: type,
            status: status,
            createdAt: createdAt,
            userInput: type == .userInput ? "Prompt \(stepIndex)" : nil,
            plannerResponse: response.map { PlannerResponsePayload(response: $0) },
            runCommand: runCommand
        )
    }

    @Test
    func kmpSummaryBatchGuardsAgainstPeerIdleOmittedStatusAndWhitespaceOrigin() async {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let cid = "cas-flicker-batch"
        let now = Date()
        let active = makeSummary(
            cascadeId: cid,
            status: .inProgress,
            stepCount: 10,
            originInstanceUuid: "inst-active",
            originHostName: "dev-host-a",
            hasExplicitStatus: true,
            updatedAt: now
        )
        store.summaries = [active]

        // (a) Peer instance reporting IDLE at equal stepCount must not clobber IN_PROGRESS.
        let peerIdle = makeSummary(
            cascadeId: cid,
            status: .unspecified,
            stepCount: 10,
            originInstanceUuid: "inst-peer",
            originHostName: "dev-host-b",
            hasExplicitStatus: true,
            updatedAt: now.addingTimeInterval(1)
        )
        await store.applyKmpSummaryUpdatesBatch([peerIdle], generation: store.hostSwitchGeneration)
        let afterPeer = store.summaries.first(where: { $0.cascadeId == cid })
        #expect(afterPeer?.status == .inProgress)
        #expect(afterPeer?.originInstanceUuid == "inst-active")
        #expect(afterPeer?.originHostName == "dev-host-a")

        // (b) Partial summary delta omitting status must not clobber IN_PROGRESS.
        let omittedStatus = makeSummary(
            cascadeId: cid,
            status: .unspecified,
            stepCount: 11,
            originInstanceUuid: "inst-active",
            originHostName: "dev-host-a",
            hasExplicitStatus: false,
            updatedAt: now.addingTimeInterval(2)
        )
        await store.applyKmpSummaryUpdatesBatch([omittedStatus], generation: store.hostSwitchGeneration)
        let afterOmitted = store.summaries.first(where: { $0.cascadeId == cid })
        #expect(afterOmitted?.status == .inProgress)

        // (c) Whitespace-only originInstanceUuid is treated as nil (sameOrigin == true) so explicit DONE transitions cleanly.
        let whitespaceOriginDone = makeSummary(
            cascadeId: cid,
            status: .done,
            stepCount: 11,
            originInstanceUuid: "   ",
            originHostName: "dev-host-a",
            hasExplicitStatus: true,
            updatedAt: now.addingTimeInterval(3)
        )
        await store.applyKmpSummaryUpdatesBatch([whitespaceOriginDone], generation: store.hostSwitchGeneration)
        let afterDone = store.summaries.first(where: { $0.cascadeId == cid })
        #expect(afterDone?.status == .done)
    }

    @Test
    func midTurnFailedRunCommandDoesNotTerminateTurnOrOverwriteRunningSummary() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let cid = "cas-midturn-failed-cmd-ios"
        let now = Date()
        store.summaries = [makeSummary(cascadeId: cid, status: .inProgress, stepCount: 2, updatedAt: now)]
        store.activeCascadeId = cid

        let steps = [
            makeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, createdAt: now),
            makeStep(
                cascadeId: cid,
                stepIndex: 1,
                type: .runCommand,
                status: .error,
                createdAt: now,
                runCommand: RunCommandPayload(commandId: "cmd-1", commandLine: "swift test", cwd: "/Users/dev/sample-repo", exitCode: 1)
            )
        ]

        // 1. Direct reconcileSummaryStreamingStatus keeps `.inProgress` when runStatus is RUNNING.
        let reconciled = AntigravitySessionStore.reconcileSummaryStreamingStatus(
            currentStatus: .inProgress,
            remoteSteps: steps,
            withinOptimisticSendWindow: false,
            explicitServerRunStatus: .inProgress
        )
        #expect(reconciled.status == .inProgress)
        #expect(reconciled.stillActive == true)

        // 2. Live chat update with trailing failed runCommand + CASCADE_RUN_STATUS_RUNNING
        //    must NOT overwrite summary status to `.error` or collapse streaming.
        let liveUpdate = KmpLiveChatUpdate(
            cascadeId: cid,
            steps: steps,
            totalLength: steps.count,
            runStatus: "CASCADE_RUN_STATUS_RUNNING",
            isSnapshotComplete: true
        )
        store.applyKmpLiveChatUpdate(liveUpdate)
        #expect(store.summaries.first(where: { $0.cascadeId == cid })?.status == .inProgress)
        #expect(CascadeStep.latestTurnTerminalStatus(in: steps) == nil)
        #expect(CascadeStep.endsOnCompletedMidTurnEvidenceStep(in: steps) == true)
        #expect(store.isCascadeStreaming == true)
        #expect(store.isCascadeStreamingForDisplay == true)

        // 3. Genuine .errorMessage step still terminates the turn immediately.
        let terminalErrorSteps = [
            makeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, createdAt: now),
            makeStep(cascadeId: cid, stepIndex: 1, type: .errorMessage, status: .error, createdAt: now)
        ]
        let errorReconciled = AntigravitySessionStore.reconcileSummaryStreamingStatus(
            currentStatus: .inProgress,
            remoteSteps: terminalErrorSteps,
            withinOptimisticSendWindow: false,
            explicitServerRunStatus: .inProgress
        )
        #expect(errorReconciled.status == .error)
        #expect(errorReconciled.stillActive == false)

        store.stepsByCascadeId[cid] = terminalErrorSteps
        #expect(CascadeStep.latestTurnTerminalStatus(in: terminalErrorSteps) == .error)
        #expect(store.isCascadeStreaming == false)
        #expect(store.isCascadeStreamingForDisplay == false)
    }

    @Test
    func displayHysteresisAbsorbsTransientMidTurnIdleWhileRawStreamingDropsImmediately() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        let cid = "cas-hysteresis-ios"
        var fakeNow = Date(timeIntervalSince1970: 1_700_000_000)
        store.streamingHysteresisNowProvider = { fakeNow }
        store.streamingIdleGraceDurationSeconds = 1.8
        store.enableStreamingHysteresisInVerificationMode = true

        let midTurnSteps = [
            makeStep(cascadeId: cid, stepIndex: 0, type: .userInput, status: .done, createdAt: fakeNow),
            makeStep(cascadeId: cid, stepIndex: 1, type: .viewFile, status: .done, createdAt: fakeNow)
        ]
        store.summaries = [makeSummary(cascadeId: cid, status: .inProgress, stepCount: 2, updatedAt: fakeNow)]
        store.activeCascadeId = cid
        store.stepsByCascadeId[cid] = midTurnSteps
        #expect(store.isCascadeStreaming == true)
        #expect(store.isCascadeStreamingForDisplay == true)
        #expect(store.isMidTurnStreamingForComposerDisplay == true)

        // 1. Transient IDLE blip mid-turn:
        //    - Raw `isCascadeStreaming` drops immediately to `false` (so queued-message flush / tombstones are never blocked).
        //    - Display `isCascadeStreamingForDisplay` absorbs the blip during the 1.8s grace window.
        store.summaries = [makeSummary(cascadeId: cid, status: .done, stepCount: 2, updatedAt: fakeNow)]
        #expect(store.isCascadeStreaming == false)
        #expect(store.isCascadeStreamingForDisplay == true)
        #expect(store.isMidTurnStreamingForComposerDisplay == true)

        fakeNow = fakeNow.addingTimeInterval(0.9)
        #expect(store.isCascadeStreamingForDisplay == true)

        // 2. Past grace deadline -> display drops to false cleanly.
        fakeNow = fakeNow.addingTimeInterval(1.0)
        #expect(store.isCascadeStreamingForDisplay == false)
        #expect(store.isMidTurnStreamingForComposerDisplay == false)

        // 3. Re-enter streaming, then genuine completed plannerResponse -> ZERO-delay drop.
        store.summaries = [makeSummary(cascadeId: cid, status: .inProgress, stepCount: 3, updatedAt: fakeNow)]
        #expect(store.isCascadeStreamingForDisplay == true)
        store.stepsByCascadeId[cid] = midTurnSteps + [
            makeStep(cascadeId: cid, stepIndex: 2, type: .plannerResponse, status: .done, createdAt: fakeNow, response: "Done.")
        ]
        store.summaries = [makeSummary(cascadeId: cid, status: .done, stepCount: 3, updatedAt: fakeNow)]
        #expect(store.isCascadeStreamingForDisplay == false)

        // 4. Re-enter streaming, then WAITING approval -> ZERO-delay drop.
        store.stepsByCascadeId[cid] = midTurnSteps
        store.summaries = [makeSummary(cascadeId: cid, status: .inProgress, stepCount: 4, updatedAt: fakeNow)]
        #expect(store.isCascadeStreamingForDisplay == true)
        store.stepsByCascadeId[cid] = midTurnSteps + [
            makeStep(cascadeId: cid, stepIndex: 2, type: .runCommand, status: .waiting, createdAt: fakeNow)
        ]
        store.summaries = [makeSummary(cascadeId: cid, status: .waiting, stepCount: 4, updatedAt: fakeNow)]
        #expect(store.isCascadeStreamingForDisplay == false)

        // 5. Re-enter streaming, then CANCELLED -> ZERO-delay drop.
        store.stepsByCascadeId[cid] = midTurnSteps
        store.summaries = [makeSummary(cascadeId: cid, status: .inProgress, stepCount: 5, updatedAt: fakeNow)]
        #expect(store.isCascadeStreamingForDisplay == true)
        store.stepsByCascadeId[cid] = midTurnSteps + [
            makeStep(cascadeId: cid, stepIndex: 2, type: .runCommand, status: .cancelled, createdAt: fakeNow)
        ]
        store.summaries = [makeSummary(cascadeId: cid, status: .cancelled, stepCount: 5, updatedAt: fakeNow)]
        #expect(store.isCascadeStreamingForDisplay == false)

        // 6. Re-enter streaming, arm grace, then switch conversation -> ZERO-delay drop.
        store.stepsByCascadeId[cid] = midTurnSteps
        store.summaries = [
            makeSummary(cascadeId: cid, status: .inProgress, stepCount: 6, updatedAt: fakeNow),
            makeSummary(cascadeId: "cas-other-ios", status: .done, stepCount: 2, updatedAt: fakeNow)
        ]
        #expect(store.isCascadeStreamingForDisplay == true)
        store.summaries = [
            makeSummary(cascadeId: cid, status: .done, stepCount: 6, updatedAt: fakeNow),
            makeSummary(cascadeId: "cas-other-ios", status: .done, stepCount: 2, updatedAt: fakeNow)
        ]
        #expect(store.isCascadeStreamingForDisplay == true)
        store.activeCascadeId = "cas-other-ios"
        #expect(store.isCascadeStreamingForDisplay == false)
    }
}
