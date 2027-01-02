import Foundation
import Testing
@testable import AntigravityData

/// Holds every projection until the test lets it go, so an answer can grow while one is still being made.
private actor ProjectionGate {
    private(set) var arrivals = 0
    private var isOpen = false
    private var held: [CheckedContinuation<Void, Never>] = []
    private var expected: [(count: Int, continuation: CheckedContinuation<Void, Never>)] = []

    func arriveAndWait() async {
        arrivals += 1
        let reached = expected.filter { $0.count <= arrivals }
        expected.removeAll { $0.count <= arrivals }
        reached.forEach { $0.continuation.resume() }
        guard !isOpen else { return }
        await withCheckedContinuation { held.append($0) }
    }

    func waitForArrival(_ count: Int) async {
        guard arrivals < count else { return }
        await withCheckedContinuation { expected.append((count, $0)) }
    }

    /// Lets the one that waited longest go on.
    func releaseNext() {
        guard !held.isEmpty else { return }
        held.removeFirst().resume()
    }

    func open() {
        isOpen = true
        held.forEach { $0.resume() }
        held = []
    }
}

@Suite("A long conversation while its answer grows", .timeLimit(.minutes(2)))
@MainActor
struct ChatProjectionWhileStreamingTests {
    private let cid = "cas-stream-projection"
    private let gate = ProjectionGate()

    @Test("New text shows while pieces come faster than a projection takes")
    func textShowsBeforeTheStreamPauses() async {
        let store = await openedStore()
        store.stepsByCascadeId[cid] = conversation(answer: text(1))
        await gate.waitForArrival(1)

        for piece in 2...6 {
            // The projection of the piece before is still being made.
            store.stepsByCascadeId[cid] = conversation(answer: text(piece))
            await gate.releaseNext()
            await gate.waitForArrival(piece)
            #expect(shownAnswer(store) == text(piece - 1))
        }

        await finish(store)
        #expect(shownAnswer(store) == text(6))
    }

    @Test("Only the newest request waits")
    func piecesInBetweenAreSkipped() async {
        let store = await openedStore()
        store.stepsByCascadeId[cid] = conversation(answer: text(1))
        await gate.waitForArrival(1)
        for piece in 2...20 {
            store.stepsByCascadeId[cid] = conversation(answer: text(piece))
        }
        await finish(store)

        #expect(await gate.arrivals == 2)
        #expect(shownAnswer(store) == text(20))
    }

    @Test("A projection of a conversation that changed is never shown", arguments: Change.allCases)
    fileprivate func changedConversationIsNotOverwritten(change: Change) async {
        let store = await openedStore()
        let before = store.displayItems
        store.stepsByCascadeId[cid] = conversation(answer: text(1))
        await gate.waitForArrival(1)

        store.stepsByCascadeId[cid] = change.applied(to: conversation(answer: text(2)))
        await gate.releaseNext()
        await gate.waitForArrival(2)
        #expect(store.displayItems == before)

        await finish(store)
        #expect(store.displayItems == CascadeDisplayItem.buildDisplayItems(
            from: CascadeStep.canonicalizeSteps(change.applied(to: conversation(answer: text(2))))
        ))
        #expect(store.stepsByCascadeId[cid] == change.applied(to: conversation(answer: text(2))))
    }

    @Test("Steps in the store are not replaced by older ones")
    func olderStepsNeverReachTheStore() async {
        let store = await openedStore()
        store.scheduleOffMainChatProjection(cascadeId: cid, steps: conversation(answer: text(1)), applyStepsToStore: true)
        await gate.waitForArrival(1)
        store.stepsByCascadeId[cid] = conversation(answer: text(3))
        await gate.releaseNext()
        await gate.waitForArrival(2)

        #expect(store.stepsByCascadeId[cid]?.last?.plannerResponse?.response == text(3))
        await finish(store)
        #expect(shownAnswer(store) == text(3))
    }

    @Test("Nothing shows after the conversation was closed")
    func closedConversationStaysClosed() async {
        let store = await openedStore()
        store.stepsByCascadeId[cid] = conversation(answer: text(1))
        await gate.waitForArrival(1)
        let running = store.activeDisplayProjectionTasks[cid]
        store.stepsByCascadeId[cid] = conversation(answer: text(2))
        store.stepsByCascadeId[cid] = nil

        await gate.open()
        await running?.value
        #expect(store.displayItems.isEmpty)
        #expect(store.activeDisplayProjectionTasks[cid] == nil)
        #expect(await gate.arrivals == 1)
    }

    @Test("Waiting for a projection ends while more text keeps coming")
    func waitingEndsWithTheStepsItWasAskedFor() async {
        let store = await openedStore()
        store.stepsByCascadeId[cid] = conversation(answer: text(1))
        await gate.waitForArrival(1)
        let waiting = Task { @MainActor in await store.waitForProjection(of: cid) }
        // Runs after the one above has begun to wait.
        await Task { @MainActor in }.value
        store.stepsByCascadeId[cid] = conversation(answer: text(2))
        await gate.releaseNext()
        await waiting.value

        #expect(shownAnswer(store) == text(1))
        #expect(store.activeDisplayProjectionTasks[cid] != nil)
        await finish(store)
    }

    @Test("Only longer answers count as added text")
    func addedText() {
        let step = conversation(answer: "One").last!
        var longer = step
        longer.plannerResponse?.response = "One, two"
        longer.plannerResponse?.thinkingDurationSeconds = 4
        var other = step
        other.plannerResponse?.response = "Two"
        var done = longer
        done.status = .done

        #expect(step.onlyAddsText(to: step))
        #expect(longer.onlyAddsText(to: step))
        #expect(!step.onlyAddsText(to: longer))
        #expect(!other.onlyAddsText(to: step))
        #expect(!done.onlyAddsText(to: step))
    }

    @Test("Incremental trailing reply projection matches full projection and refolds identically when the turn ends")
    func incrementalTrailingReplyMatchesFullProjection() async throws {
        let engine = SessionProjectionEngine()
        let activeFold = TurnFoldInput(isTrailingTurnActive: true)
        let initial = conversation(answer: "Start.")
        let seeded = try #require(await engine.buildChatProjection(
            cascadeId: cid,
            steps: initial,
            includeEmbedHarvest: true,
            foldInput: activeFold
        ))
        #expect(seeded.foldedTimeline.items.last == .single(initial.last!))

        // Growing only trailing prose hits the O(1) incremental path (`includeEmbedHarvest == false`).
        let grown = conversation(answer: "Start. More streamed markdown **text**.")
        let incremental = try #require(await engine.buildChatProjection(
            cascadeId: cid,
            steps: grown,
            includeEmbedHarvest: false,
            foldInput: activeFold
        ))
        let freshEngine = SessionProjectionEngine()
        let full = try #require(await freshEngine.buildChatProjection(
            cascadeId: cid,
            steps: grown,
            includeEmbedHarvest: false,
            foldInput: activeFold
        ))

        #expect(incremental.canonicalSteps == full.canonicalSteps)
        #expect(incremental.displayItems == full.displayItems)
        #expect(incremental.foldedTimeline.items == full.foldedTimeline.items)
        #expect(
            incremental.foldedTimeline.refolded(for: .allFinished).items
                == full.foldedTimeline.refolded(for: .allFinished).items
        )

        // Changing `thinkingDurationSeconds` falls back cleanly and still matches full projection.
        var longerThink = grown
        longerThink[longerThink.count - 1].plannerResponse?.thinkingDurationSeconds = 5
        longerThink[longerThink.count - 1].plannerResponse?.response += " Done."
        let afterThink = try #require(await engine.buildChatProjection(
            cascadeId: cid,
            steps: longerThink,
            includeEmbedHarvest: false,
            foldInput: activeFold
        ))
        let fullAfterThink = try #require(await freshEngine.buildChatProjection(
            cascadeId: cid,
            steps: longerThink,
            includeEmbedHarvest: false,
            foldInput: activeFold
        ))
        #expect(afterThink.displayItems == fullAfterThink.displayItems)
        #expect(afterThink.foldedTimeline.items == fullAfterThink.foldedTimeline.items)
    }

    @Test("Temporary tail fallback spans tool-heavy turns and never rejects an already running full projection")
    func tailFallbackSpansToolHeavyTurnAndDoesNotPoisonInFlightFullProjection() async {
        let host = RemoteHostInstance(
            instanceId: "host-fallback",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-fallback")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.isVerificationMode = false
        store.activeCascadeId = cid
        let gate = gate
        store.projectionDelayHookForTesting = { _ in await gate.arriveAndWait() }

        // Build 90 steps: earlier readable turns followed by 39 tool/command steps and 1 trailing reply.
        func makeToolHeavySteps(reply: String) -> [CascadeStep] {
            var list: [CascadeStep] = []
            for idx in 0..<50 {
                let isUser = idx.isMultiple(of: 2)
                list.append(CascadeStep(
                    cascadeId: cid,
                    stepIndex: idx,
                    type: isUser ? .userInput : .plannerResponse,
                    status: .done,
                    createdAt: Date(timeIntervalSince1970: 1_750_000_000 + Double(idx)),
                    userInput: isUser ? "Prompt \(idx)" : nil,
                    plannerResponse: isUser ? nil : PlannerResponsePayload(response: "Answer \(idx)")
                ))
            }
            for idx in 50..<89 {
                list.append(CascadeStep(
                    cascadeId: cid,
                    stepIndex: idx,
                    type: .runCommand,
                    status: .done,
                    createdAt: Date(timeIntervalSince1970: 1_750_000_000 + Double(idx)),
                    runCommand: RunCommandPayload(
                        commandId: "cmd-\(idx)",
                        commandLine: "echo step-\(idx)",
                        cwd: "/tmp",
                        outputPreview: "ok"
                    )
                ))
            }
            list.append(CascadeStep(
                cascadeId: cid,
                stepIndex: 89,
                type: .plannerResponse,
                status: .inProgress,
                createdAt: Date(timeIntervalSince1970: 1_750_000_089),
                plannerResponse: PlannerResponsePayload(response: reply)
            ))
            return list
        }

        // Start full projection at revision 1, then stream more text at revision 2 BEFORE first displayItems read.
        store.stepsByCascadeId[cid] = makeToolHeavySteps(reply: "Piece 1.")
        await gate.waitForArrival(1)
        store.stepsByCascadeId[cid] = makeToolHeavySteps(reply: "Piece 1. Piece 2.")

        // Cold read hits bounded tail fallback, which must reach back past the 39 tool steps into earlier turns.
        let fallbackItems = store.displayItems
        #expect(store.isShowingTailFallbackProjection)
        let readableCount = fallbackItems.filter { CascadeTimelineCompleteness.displayItemHasReadableBody($0) }.count
        #expect(readableCount >= 4)

        // Release projection 1 (revision 1): fallback must NOT have poisoned shownContentRevision with revision 2.
        await gate.releaseNext()
        await gate.waitForArrival(2)
        #expect(!store.isShowingTailFallbackProjection)
        #expect(store.displayItems.count > fallbackItems.count)

        await finish(store)
        #expect(!store.isShowingTailFallbackProjection)
        #expect(shownAnswer(store) == "Piece 1. Piece 2.")
    }

    @Test("Resolving a relay host UUID on the open summary does not evict the mounted full projection")
    func resolvedRelayHostIdDoesNotEvictMountedProjection() async {
        let store = await openedStore()
        let fullCount = store.displayItems.count
        #expect(fullCount > 10)
        #expect(!store.isShowingTailFallbackProjection)

        // Summary arrives with a resolved originInstanceUuid different from activeHost.instanceId.
        store.summaries = [
            CascadeSummary(
                cascadeId: cid,
                title: "Relay Chat",
                projectSlug: "PocketIon",
                workspaceUri: "file:///Users/demo/PocketIon",
                branchName: "main",
                status: .inProgress,
                stepCount: 60,
                currentStepIndex: 60,
                totalSteps: 60,
                updatedAt: Date(),
                statusSubtitle: "Running",
                originInstanceUuid: "peer-host-uuid-2",
                originHostName: "Peer Mac"
            )
        ]
        // Next streaming update must keep the full projection mounted while off-main projection runs.
        store.stepsByCascadeId[cid] = conversation(answer: text(1))
        await gate.waitForArrival(1)

        #expect(!store.isShowingTailFallbackProjection)
        #expect(store.displayItems.count == fullCount)
        await finish(store)
    }

    // MARK: - Helpers

    fileprivate enum Change: CaseIterable {
        case question, rollback, otherAnswer

        func applied(to steps: [CascadeStep]) -> [CascadeStep] {
            switch self {
            case .question:
                let index = (steps.last?.stepIndex ?? 0) + 1
                return steps + [CascadeStep(
                    cascadeId: steps[0].cascadeId, stepIndex: index, type: .userInput, status: .done,
                    createdAt: Date(timeIntervalSince1970: 1_750_000_000 + Double(index)), userInput: "And the tests?"
                )]
            case .rollback:
                return Array(steps.dropLast(3))
            case .otherAnswer:
                var changed = steps
                changed[changed.count - 1].plannerResponse?.response = "A different answer."
                return changed
            }
        }
    }

    private func text(_ pieces: Int) -> String {
        (1...pieces).map { "Piece \($0)." }.joined(separator: " ")
    }

    private func conversation(answer: String) -> [CascadeStep] {
        (0..<60).map { index in
            let isQuestion = index.isMultiple(of: 2)
            let isLast = index == 59
            return CascadeStep(
                cascadeId: cid,
                stepIndex: index,
                type: isQuestion ? .userInput : .plannerResponse,
                status: isLast ? .inProgress : .done,
                createdAt: Date(timeIntervalSince1970: 1_750_000_000 + Double(index)),
                userInput: isQuestion ? "Question \(index)" : nil,
                plannerResponse: isQuestion ? nil : PlannerResponsePayload(response: isLast ? answer : "Reply \(index)")
            )
        }
    }

    /// An open conversation that is on screen, before the answer grows. From here on `gate` holds every projection.
    private func openedStore() async -> AntigravitySessionStore {
        let host = RemoteHostInstance(
            instanceId: "host-stream",
            hostname: "Demo Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://antigravity.google.com/r/host-stream")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.isVerificationMode = false
        store.activeCascadeId = cid
        store.stepsByCascadeId[cid] = conversation(answer: "Start.")
        await store.waitForProjection(of: cid)
        let gate = gate
        store.projectionDelayHookForTesting = { _ in await gate.arriveAndWait() }
        return store
    }

    private func finish(_ store: AntigravitySessionStore) async {
        await gate.open()
        while let task = store.activeDisplayProjectionTasks[cid] {
            await task.value
        }
    }

    private func shownAnswer(_ store: AntigravitySessionStore) -> String? {
        guard case .single(let step)? = store.displayItems.last else { return nil }
        return step.plannerResponse?.response
    }
}
