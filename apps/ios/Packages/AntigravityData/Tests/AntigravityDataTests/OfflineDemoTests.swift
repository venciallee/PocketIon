import Foundation
import Testing
@testable import AntigravityData

/// The offline demo has the data of the pictures, but it goes on like the real app. `OfflineDemoTest.kt` says the same.
@Suite("The offline demo")
@MainActor
struct OfflineDemoTests {
    private static let asking = "cas-flaky-settlement"

    @Test("Every conversation has something in it")
    func noConversationIsEmpty() {
        let store = demo()
        for summary in store.summaries {
            let steps = store.stepsByCascadeId[summary.cascadeId] ?? []
            #expect(steps.first?.type == .userInput, "\(summary.title) opens empty")
            #expect(steps.count > 1, "\(summary.title) has no answer")
        }
        #expect(store.contextCandidates.allSatisfy { !$0.isSelected })
    }

    @Test("An answer in the conversation asks no computer and takes its row out of Needs you", arguments: [true, false])
    func answeredHere(isAllowed: Bool) throws {
        let engine = AutomationEngineDouble(listOutcomes: [.success(AutomationListResult(items: []))])
        let store = demo(engine)
        store.activeCascadeId = Self.asking
        let request = try #require(store.pendingWaitingStep)

        store.resolveWaitingStep(stepIndex: request.stepIndex, decision: isAllowed ? .allowOnce : .reject)

        #expect(store.pendingWaitingStep == nil)
        #expect(store.submittingApprovals.isEmpty)
        #expect(row(Self.asking, in: store)?.status == (isAllowed ? .inProgress : .cancelled))
        store.stopCascadeStreaming(Self.asking)
        #expect(row(Self.asking, in: store)?.status == .cancelled)
        #expect(!store.canStopTurnFromComposer)
    }

    @Test("A message from Home begins a conversation that says that nobody works on it")
    func messageFromHome() async throws {
        let engine = AutomationEngineDouble(listOutcomes: [.success(AutomationListResult(items: []))])
        let store = demo(engine)
        store.appearancePreferences.language = .english
        let before = store.stepsByCascadeId
        let id = store.createConversationInProject(
            "web-console", title: "Make the header smaller", initialPrompt: "Make the header smaller"
        )

        #expect(before[id] == nil)
        #expect(store.stepsByCascadeId.filter { $0.key != id } == before)
        let steps = try #require(store.stepsByCascadeId[id])
        #expect(steps.map(\.type) == [.userInput, .plannerResponse])
        #expect(steps.first?.userInput == "Make the header smaller")
        #expect(steps.last?.plannerResponse?.response == "This is the offline demo, so no agent works on your message.")
        #expect(row(id, in: store)?.status == .done)
        #expect(!store.canStopTurnFromComposer)
        // What isn't confirmed would be marked as not sent after a while.
        #expect(store.pendingOptimisticTurnsByCascadeId[id] == nil)
    }

    private func demo(_ engine: AutomationEngineDouble? = nil) -> AntigravitySessionStore {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.kmpEngine = engine
        store.enterInteractiveDemoMode()
        return store
    }

    private func row(_ id: String, in store: AntigravitySessionStore) -> CascadeSummary? {
        store.summaries.first { $0.cascadeId == id }
    }
}
