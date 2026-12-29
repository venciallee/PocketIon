import Foundation
import XCTest
@testable import AntigravityData

@MainActor
final class QueuedMessageEditUnsendAndRedirectTests: XCTestCase {

    private func makeIdleConversationStore(cascadeId: String = "cas-ue3-queue") -> AntigravitySessionStore {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.summaries = [
            CascadeSummary(
                cascadeId: cascadeId,
                title: "UE v3 Queue Test",
                projectSlug: "sample-repo",
                workspaceUri: "file:///Users/dev/sample-repo",
                status: .done,
                stepCount: 2
            )
        ]
        store.stepsByCascadeId = [
            cascadeId: [
                CascadeStep(cascadeId: cascadeId, stepIndex: 0, type: .userInput, status: .done, userInput: "Initial prompt"),
                CascadeStep(
                    cascadeId: cascadeId,
                    stepIndex: 1,
                    type: .plannerResponse,
                    status: .done,
                    plannerResponse: PlannerResponsePayload(response: "Initial reply")
                )
            ]
        ]
        store.activeCascadeId = cascadeId
        store.composerAttachments = []
        store.queuedMessages = []
        store.unsentQueuedMessages = []
        store.editingQueuedMessageId = nil
        return store
    }

    private func markTurnIdle(_ store: AntigravitySessionStore, cascadeId: String? = nil) async {
        let cid = cascadeId ?? store.activeCascadeId
        // Up to 10 s: on a busy machine the send needs more than a moment, and the queue stays as it is until it ended
        for _ in 0..<1_000 where store.hasInFlightSend(for: cid) {
            try? await Task.sleep(nanoseconds: 10_000_000)
        }
        if let idx = store.summaries.firstIndex(where: { $0.cascadeId == cid }) {
            store.summaries[idx].status = .done
        }
        store.optimisticActiveUntilByCascadeId.removeValue(forKey: cid)
        if var steps = store.stepsByCascadeId[cid] {
            for idx in steps.indices where steps[idx].status == .inProgress || steps[idx].status == .pending {
                steps[idx].status = .done
            }
            if steps.last?.type == .userInput {
                let nextIdx = (steps.map(\.stepIndex).max() ?? 0) + 1
                steps.append(
                    CascadeStep(
                        cascadeId: cid,
                        stepIndex: nextIdx,
                        type: .plannerResponse,
                        status: .done,
                        plannerResponse: PlannerResponsePayload(response: "Turn completed.")
                    )
                )
            }
            store.stepsByCascadeId[cid] = steps
        }
    }

    private func makeStreamingConversationStore(cascadeId: String = "cas-ue3-streaming") -> AntigravitySessionStore {
        let store = makeIdleConversationStore(cascadeId: cascadeId)
        store.summaries[0].status = .inProgress
        store.stepsByCascadeId[cascadeId]?.append(
            CascadeStep(
                cascadeId: cascadeId,
                stepIndex: 2,
                type: .runCommand,
                status: .inProgress,
                runCommand: RunCommandPayload(commandId: "cmd-live", commandLine: "swift test", cwd: "/Users/dev/app")
            )
        )
        return store
    }

    func testInPlaceQueueEditPreservesSlotOrderAndRestoresPreEditDraft() {
        let store = makeStreamingConversationStore()
        store.composerDraftText = "WIP unrelated draft"

        store.enqueueFollowUpMessage("First follow-up")
        store.enqueueFollowUpMessage("Second follow-up")
        store.enqueueFollowUpMessage("Third follow-up")
        XCTAssertEqual(store.queuedMessages.count, 3)

        let idsBefore = store.queuedMessages.map(\.id)
        let secondId = idsBefore[1]

        store.beginEditingQueuedMessage(id: secondId)
        XCTAssertEqual(store.editingQueuedMessageId, secondId)
        XCTAssertTrue(store.isEditingQueuedMessage)
        XCTAssertEqual(store.composerDraftText, "Second follow-up")

        store.composerDraftText = "Second follow-up (edited in place)"
        store.commitEditingQueuedMessage()

        XCTAssertNil(store.editingQueuedMessageId)
        XCTAssertFalse(store.isEditingQueuedMessage)
        XCTAssertEqual(store.queuedMessages.map(\.id), idsBefore, "In-place edit must keep exact IDs and slot order")
        XCTAssertEqual(
            store.queuedMessages.map(\.text),
            ["First follow-up", "Second follow-up (edited in place)", "Third follow-up"]
        )
        XCTAssertEqual(store.composerDraftText, "WIP unrelated draft", "Finishing in-place edit must restore pre-edit composer draft")
        XCTAssertTrue(store.unsentQueuedMessages.isEmpty)
    }

    func testCancelInPlaceQueueEditLeavesQueueUntouchedAndRestoresDraft() {
        let store = makeStreamingConversationStore()
        store.composerDraftText = "Keep this draft"

        store.enqueueFollowUpMessage("Alpha")
        store.enqueueFollowUpMessage("Beta")
        let alphaId = store.queuedMessages[0].id

        store.beginEditingQueuedMessage(id: alphaId)
        store.composerDraftText = "Temporary abandoned text"
        store.cancelEditingQueuedMessage()

        XCTAssertNil(store.editingQueuedMessageId)
        XCTAssertEqual(store.queuedMessages.map(\.text), ["Alpha", "Beta"])
        XCTAssertEqual(store.composerDraftText, "Keep this draft")
        XCTAssertTrue(store.unsentQueuedMessages.isEmpty)
    }

    func testEmptySaveInPlaceEditUnsendsMessageInExactSlot() {
        let store = makeStreamingConversationStore()
        store.enqueueFollowUpMessage("First")
        store.enqueueFollowUpMessage("Second")
        store.enqueueFollowUpMessage("Third")

        let firstId = store.queuedMessages[0].id
        let secondId = store.queuedMessages[1].id
        let thirdId = store.queuedMessages[2].id

        store.beginEditingQueuedMessage(id: secondId)
        store.composerDraftText = "   \n\t  "
        store.commitEditingQueuedMessage()

        XCTAssertNil(store.editingQueuedMessageId)
        XCTAssertEqual(store.queuedMessages.map(\.id), [firstId, thirdId])
        XCTAssertEqual(store.lastUnsentQueuedMessage?.id, secondId)
        XCTAssertEqual(store.lastUnsentQueuedMessage?.text, "Second")
        XCTAssertEqual(store.lastUnsentQueuedMessage?.slotIndex, 1)

        let slots = store.queuedChatSlots()
        XCTAssertEqual(slots.count, 3)
        if case .queued(let s0) = slots[0] {
            XCTAssertEqual(s0.id, firstId)
        } else {
            XCTFail("Expected slot 0 to be active queued item 'First'")
        }
        if case .unsent(let s1) = slots[1] {
            XCTAssertEqual(s1.id, secondId)
            XCTAssertEqual(s1.text, "Second")
        } else {
            XCTFail("Expected slot 1 to be in-place 'Unsent · Re-edit' tombstone for 'Second'")
        }
        if case .queued(let s2) = slots[2] {
            XCTAssertEqual(s2.id, thirdId)
        } else {
            XCTFail("Expected slot 2 to be active queued item 'Third'")
        }

        // Direct updateQueuedMessage with whitespace-only text and no attachments also unsends in place.
        store.updateQueuedMessage(id: thirdId, newText: "   ")
        XCTAssertEqual(store.queuedMessages.map(\.id), [firstId])
        XCTAssertEqual(store.unsentQueuedMessages(for: store.activeCascadeId).map(\.id), [secondId, thirdId])
    }

    func testAutoDrainPausesWhileEditingQueuedMessageAndResumesOnCommitAndCancel() async {
        let store = makeIdleConversationStore()
        store.enqueueFollowUpMessage("First queued")
        store.enqueueFollowUpMessage("Second queued")
        let firstId = store.queuedMessages[0].id
        let secondId = store.queuedMessages[1].id

        // Pause drain while editing #2
        store.beginEditingQueuedMessage(id: secondId)
        store.flushNextQueuedMessageIfIdle()
        XCTAssertEqual(
            store.queuedMessages.map(\.id),
            [firstId, secondId],
            "Auto-drain must stay paused while editingQueuedMessageId != nil"
        )

        // Saving edit resumes the deferred flush and drains #1 while preserving edited #2
        store.composerDraftText = "Second queued revised"
        store.commitEditingQueuedMessage()
        XCTAssertNil(store.editingQueuedMessageId)
        XCTAssertEqual(store.queuedMessages.map(\.id), [secondId])
        XCTAssertEqual(store.queuedMessages.first?.text, "Second queued revised")
        XCTAssertTrue(
            store.activeSteps.contains(where: { $0.type == .userInput && $0.userInput == "First queued" }),
            "Committing edit after a deferred flush must drain the first queued message"
        )

        // Cancel variant: mark the newly dispatched turn idle, pause drain while editing remaining item -> cancel resumes deferred flush
        await markTurnIdle(store)
        store.beginEditingQueuedMessage(id: secondId)
        store.flushNextQueuedMessageIfIdle()
        XCTAssertEqual(store.queuedMessages.map(\.id), [secondId])
        store.cancelEditingQueuedMessage()
        XCTAssertTrue(
            store.queuedMessages.isEmpty,
            "Cancelling edit after a deferred flush must resume draining the queue"
        )
        XCTAssertTrue(
            store.activeSteps.contains(where: { $0.type == .userInput && $0.userInput == "Second queued revised" })
        )
    }

    func testUnsendTombstoneLifecycleReeditUnderDraftAndClearOnTurnEnd() async {
        let store = makeStreamingConversationStore()
        let photo = ComposerAttachmentChip(kind: .imageScreenshot, label: "photo.png", targetUri: "attachment://photo/photo.png", inlineBase64Data: "AAAA")
        let mention = ComposerAttachmentChip(kind: .fileMention, label: "@README.md", targetUri: "file:///Users/dev/sample-repo/README.md")
        store.enqueueFollowUpMessage("One")
        store.enqueueFollowUpMessage("Two", attachments: [photo, mention])
        store.enqueueFollowUpMessage("Three")
        let twoId = store.queuedMessages[1].id
        let threeId = store.queuedMessages[2].id

        // Unsend #2 -> leaves in-place tombstone at slot 1
        store.unsendQueuedMessage(id: twoId)
        XCTAssertEqual(store.queuedMessages.map(\.text), ["One", "Three"])
        XCTAssertEqual(store.lastUnsentQueuedMessage?.id, twoId)
        XCTAssertEqual(store.queuedChatSlots().map(\.itemId), [store.queuedMessages[0].id, twoId, threeId])

        // Re-edit appends under existing composer draft (never overwrites), puts mentions inline and keeps above-text attachments
        store.composerDraftText = "Existing composer draft"
        store.reeditUnsentQueuedMessage(id: twoId)
        XCTAssertEqual(store.composerDraftText, "Existing composer draft\nTwo @README.md")
        XCTAssertEqual(store.composerDraft.names.map(\.label), ["README.md"])
        XCTAssertEqual(store.composerAttachments, [photo])
        XCTAssertTrue(store.unsentQueuedMessages.isEmpty)
        XCTAssertNil(store.lastUnsentQueuedMessage)

        // Unsend #3, then simulate turn completion -> tombstone clears and is never dispatched
        store.unsendQueuedMessage(id: threeId)
        XCTAssertEqual(store.lastUnsentQueuedMessage?.id, threeId)

        // Transition turn from streaming to idle
        store.summaries[0].status = .done
        if var steps = store.stepsByCascadeId[store.activeCascadeId] {
            for idx in steps.indices where steps[idx].status == .inProgress {
                steps[idx].status = .done
            }
            store.stepsByCascadeId[store.activeCascadeId] = steps
        }
        store.flushNextQueuedMessageIfIdle()

        XCTAssertTrue(store.unsentQueuedMessages.isEmpty, "Unsent tombstones must clear when turn finishes")
        XCTAssertNil(store.lastUnsentQueuedMessage)
        XCTAssertTrue(
            store.activeSteps.contains(where: { $0.type == .userInput && $0.userInput == "One" }),
            "Active queued item 'One' must dispatch when turn finishes"
        )
        XCTAssertFalse(
            store.activeSteps.contains(where: { $0.type == .userInput && $0.userInput == "Three" }),
            "Unsent item 'Three' must never be dispatched when turn finishes"
        )

        // Even when the queue is completely empty, a lone unsent tombstone still clears when turn ends
        store.enqueueFollowUpMessage("Only item")
        let onlyId = store.queuedMessages[0].id
        store.unsendQueuedMessage(id: onlyId)
        XCTAssertTrue(store.queuedMessages.isEmpty)
        XCTAssertEqual(store.unsentQueuedMessages.count, 1)
        await markTurnIdle(store)
        store.flushNextQueuedMessageIfIdle()
        XCTAssertTrue(store.unsentQueuedMessages.isEmpty, "Lone unsent tombstone must clear when turn ends")
    }

    func testStopCascadeStreamingClearsUnsentTombstonesOnlyForStoppedCascade() {
        let store = makeStreamingConversationStore(cascadeId: "cas-stop-a")
        store.summaries.append(
            CascadeSummary(cascadeId: "cas-stop-b", title: "Other", projectSlug: "sample-repo", workspaceUri: "file:///Users/dev/sample-repo", status: .inProgress, stepCount: 1)
        )
        store.enqueueFollowUpMessage("Tombstone A")
        let aId = store.queuedMessages[0].id
        store.unsendQueuedMessage(id: aId)

        store.unsentQueuedMessages.append(
            UnsentQueuedMessageTombstone(id: "b-tomb", cascadeId: "cas-stop-b", text: "Tombstone B", slotIndex: 0, slotOrder: 10)
        )

        store.stopCascadeStreaming("cas-stop-a")
        XCTAssertTrue(store.unsentQueuedMessages(for: "cas-stop-a").isEmpty)
        XCTAssertEqual(store.unsentQueuedMessages(for: "cas-stop-b").map(\.id), ["b-tomb"])
    }

    func testUnsendTombstoneAutoDismissesAfterGraceWindowWhileKeepingActiveQueueIntact() async {
        let store = makeStreamingConversationStore(cascadeId: "cas-auto-dismiss")
        store.unsentQueuedTombstoneAutoDismissInterval = 0.05

        store.enqueueFollowUpMessage("Keep queued")
        store.enqueueFollowUpMessage("Direct unsend")
        store.enqueueFollowUpMessage("Empty edit unsend")

        let keepId = store.queuedMessages[0].id
        let directUnsendId = store.queuedMessages[1].id
        let emptyEditId = store.queuedMessages[2].id

        store.unsendQueuedMessage(id: directUnsendId)
        store.beginEditingQueuedMessage(id: emptyEditId)
        store.composerDraftText = "   "
        store.commitEditingQueuedMessage()

        XCTAssertEqual(store.unsentQueuedMessages(for: "cas-auto-dismiss").map(\.id), [directUnsendId, emptyEditId])
        XCTAssertEqual(store.unsentQueuedTombstoneDismissTasks.count, 2)

        let deadline = Date().addingTimeInterval(2.0)
        while !store.unsentQueuedMessages(for: "cas-auto-dismiss").isEmpty && Date() < deadline {
            try? await Task.sleep(nanoseconds: 15_000_000)
        }

        XCTAssertTrue(
            store.unsentQueuedMessages(for: "cas-auto-dismiss").isEmpty,
            "Unsent tombstones must auto-dismiss after the grace window"
        )
        XCTAssertTrue(
            store.unsentQueuedTombstoneDismissTasks.isEmpty,
            "Completed auto-dismiss tasks must be cleaned up"
        )
        XCTAssertEqual(
            store.queuedMessages.map(\.id),
            [keepId],
            "Auto-dismissing unsent tombstones must keep active queued messages intact"
        )
    }

    func testReeditAndClearCancelPendingAutoDismissTasks() {
        let store = makeStreamingConversationStore(cascadeId: "cas-cancel-timers")
        store.unsentQueuedTombstoneAutoDismissInterval = 30.0

        store.enqueueFollowUpMessage("First")
        store.enqueueFollowUpMessage("Second")
        let firstId = store.queuedMessages[0].id
        let secondId = store.queuedMessages[1].id

        store.unsendQueuedMessage(id: firstId)
        store.unsendQueuedMessage(id: secondId)
        XCTAssertEqual(store.unsentQueuedTombstoneDismissTasks.count, 2)

        store.reeditUnsentQueuedMessage(id: firstId)
        XCTAssertNil(store.unsentQueuedTombstoneDismissTasks[firstId])
        XCTAssertNotNil(store.unsentQueuedTombstoneDismissTasks[secondId])

        store.clearUnsentQueuedMessages(for: "cas-cancel-timers")
        XCTAssertTrue(store.unsentQueuedTombstoneDismissTasks.isEmpty)
        XCTAssertTrue(store.unsentQueuedMessages.isEmpty)
    }

    func testSendAllQueuedMessagesNowClearsTombstonesAndRespectsEditLock() {
        let store = makeIdleConversationStore()
        store.enqueueFollowUpMessage("First batch")
        store.enqueueFollowUpMessage("Unsent middle")
        store.enqueueFollowUpMessage("Second batch")

        let firstId = store.queuedMessages[0].id
        let middleId = store.queuedMessages[1].id
        store.unsendQueuedMessage(id: middleId)
        XCTAssertEqual(store.unsentQueuedMessages.count, 1)

        // While editing a queued item, sendAllQueuedMessagesNow stays blocked
        store.beginEditingQueuedMessage(id: firstId)
        store.sendAllQueuedMessagesNow()
        XCTAssertEqual(store.queuedMessages.count, 2)
        XCTAssertEqual(store.unsentQueuedMessages.count, 1)

        // Once edit is cancelled, sendAllQueuedMessagesNow clears tombstones and sends all queued items in FIFO order
        store.cancelEditingQueuedMessage()
        store.sendAllQueuedMessagesNow()
        XCTAssertTrue(store.queuedMessages.isEmpty)
        XCTAssertTrue(store.unsentQueuedMessages.isEmpty)

        let userInputs = store.activeSteps.filter { $0.type == .userInput }.compactMap(\.userInput)
        XCTAssertEqual(userInputs.suffix(2), ["First batch", "Second batch"])
        XCTAssertFalse(userInputs.contains("Unsent middle"))
    }

    func testDenyPendingApprovalAndSendMessageRedirectsCommandApprovalAndAnswersQuestion() {
        // 1. Command approval redirect using composerDraftText
        let store = makeIdleConversationStore(cascadeId: "cas-approval-redirect")
        store.summaries[0].status = .waiting
        store.stepsByCascadeId["cas-approval-redirect"]?.append(
            CascadeStep(
                cascadeId: "cas-approval-redirect",
                stepIndex: 2,
                type: .runCommand,
                status: .waiting,
                runCommand: RunCommandPayload(
                    commandId: "cmd-loadtest",
                    commandLine: "vegeta attack -rate=2000/s",
                    proposedCommandLine: "vegeta attack -rate=2000/s",
                    cwd: "/Users/dev/app"
                ),
                requestedInteraction: RequestedInteraction(
                    kind: .runCommand,
                    runCommand: RunCommandInteractionSpec(
                        proposedCommandLine: "vegeta attack -rate=2000/s",
                        cwd: "/Users/dev/app",
                        isDaemon: false
                    )
                )
            )
        )

        store.composerDraftText = "Use 1000 rps instead of 2000"
        let handled = store.denyPendingApprovalAndSendMessage()
        XCTAssertTrue(handled)
        XCTAssertEqual(store.composerDraftText, "", "Consuming composer draft for approval redirect must clear composer")
        XCTAssertEqual(store.activeSteps.first(where: { $0.stepIndex == 2 })?.status, .cancelled)
        XCTAssertEqual(store.lastDispatchedInteraction?.stepIndex, 2)
        XCTAssertTrue(
            store.activeSteps.contains(where: { $0.type == .userInput && $0.userInput == "Use 1000 rps instead of 2000" }),
            "Redirecting an approval must send the user's guidance text"
        )

        // 2. No pending waiting step returns false and leaves composer untouched
        store.composerDraftText = "Should stay untouched"
        XCTAssertFalse(store.denyPendingApprovalAndSendMessage())
        XCTAssertEqual(store.composerDraftText, "Should stay untouched")

        // 3. Explicit text overload preserves unrelated composer draft
        store.summaries[0].status = .waiting
        store.stepsByCascadeId["cas-approval-redirect"]?.append(
            CascadeStep(
                cascadeId: "cas-approval-redirect",
                stepIndex: 10,
                type: .runCommand,
                status: .waiting,
                runCommand: RunCommandPayload(commandId: "cmd-2", commandLine: "rm -rf ./tmp", proposedCommandLine: "rm -rf ./tmp", cwd: "/Users/dev/app"),
                requestedInteraction: RequestedInteraction(
                    kind: .runCommand,
                    runCommand: RunCommandInteractionSpec(proposedCommandLine: "rm -rf ./tmp", cwd: "/Users/dev/app", isDaemon: false)
                )
            )
        )
        store.composerDraftText = "Unrelated draft"
        XCTAssertTrue(store.denyPendingApprovalAndSendMessage("Keep ./tmp for inspection"))
        XCTAssertEqual(store.activeSteps.first(where: { $0.stepIndex == 10 })?.status, .cancelled)
        XCTAssertEqual(store.composerDraftText, "Unrelated draft")
        XCTAssertTrue(
            store.activeSteps.contains(where: { $0.type == .userInput && $0.userInput == "Keep ./tmp for inspection" })
        )

        // 4. Agent question (.askQuestion) submits freeform answer directly instead of rejecting
        store.summaries[0].status = .waiting
        store.stepsByCascadeId["cas-approval-redirect"]?.append(
            CascadeStep(
                cascadeId: "cas-approval-redirect",
                stepIndex: 20,
                type: .plannerResponse,
                status: .waiting,
                requestedInteraction: RequestedInteraction(
                    kind: .askQuestion,
                    askQuestion: AskQuestionInteractionSpec(
                        question: "Which database should we target?",
                        options: ["Postgres", "SQLite"]
                    )
                )
            )
        )
        store.composerDraftText = "Use DuckDB locally"
        XCTAssertTrue(store.denyPendingApprovalAndSendMessage())
        XCTAssertEqual(store.composerDraftText, "")
        XCTAssertEqual(store.activeSteps.first(where: { $0.stepIndex == 20 })?.status, .done)
        XCTAssertEqual(store.lastDispatchedInteraction?.stepIndex, 20)
    }

    func testQueuedMessageItemLegacyJSONDecodesDefaultSlotOrderAndNormalizesOnUnsend() throws {
        let legacyJSON = """
        {
          "id": "legacy-q-1",
          "cascadeId": "cas-legacy",
          "text": "Legacy queued item",
          "attachments": [],
          "createdAt": 1700000000
        }
        """
        let decoded = try JSONDecoder().decode(QueuedMessageItem.self, from: Data(legacyJSON.utf8))
        XCTAssertEqual(decoded.id, "legacy-q-1")
        XCTAssertEqual(decoded.slotOrder, 0)

        // Even when manually assigned with slotOrder == 0, unsending normalizes and keeps exact slot index
        let store = makeStreamingConversationStore(cascadeId: "cas-manual")
        store.queuedMessages = [
            QueuedMessageItem(id: "m1", cascadeId: "cas-manual", text: "Manual 1"),
            QueuedMessageItem(id: "m2", cascadeId: "cas-manual", text: "Manual 2"),
            QueuedMessageItem(id: "m3", cascadeId: "cas-manual", text: "Manual 3")
        ]
        store.unsendQueuedMessage(id: "m2")
        let slots = store.queuedChatSlots(for: "cas-manual")
        XCTAssertEqual(slots.map(\.itemId), ["m1", "m2", "m3"])
        if case .unsent(let tomb) = slots[1] {
            XCTAssertEqual(tomb.id, "m2")
            XCTAssertEqual(tomb.slotIndex, 1)
        } else {
            XCTFail("Expected m2 tombstone at slot 1")
        }
    }
}
