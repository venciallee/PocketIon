import Foundation
import Testing
@testable import AntigravityData

@Suite("Home Unread List & Row Budget")
struct HomeUnreadListTests {
    @Test
    func homeSectionRowBudgetMatchesThreeListSpec() {
        #expect(
            HomeSectionRowBudget.allocate(needsYouCount: 2, unreadCount: 0, runningCount: 9)
                == HomeSectionRowBudget(needsYouLimit: 3, unreadLimit: 3, runningLimit: 3)
        )
        #expect(
            HomeSectionRowBudget.allocate(needsYouCount: 2, unreadCount: 6, runningCount: 9)
                == HomeSectionRowBudget(needsYouLimit: 2, unreadLimit: 2, runningLimit: 1)
        )
        #expect(
            HomeSectionRowBudget.allocate(needsYouCount: 1, unreadCount: 6, runningCount: 9)
                == HomeSectionRowBudget(needsYouLimit: 1, unreadLimit: 3, runningLimit: 1)
        )
        #expect(
            HomeSectionRowBudget.allocate(needsYouCount: 3, unreadCount: 6, runningCount: 9)
                == HomeSectionRowBudget(needsYouLimit: 3, unreadLimit: 1, runningLimit: 1)
        )
    }

    @Test
    func deriveLastMessagePreviewStripsMarkdownAndFormatsErrors() {
        let doneSteps: [CascadeStep] = [
            CascadeStep(
                cascadeId: "cas-1",
                stepIndex: 0,
                type: .userInput,
                status: .done,
                userInput: "Fix flaky test"
            ),
            CascadeStep(
                cascadeId: "cas-1",
                stepIndex: 1,
                type: .plannerResponse,
                status: .done,
                plannerResponse: PlannerResponsePayload(
                    response: "## **Fixed the clock race**; 200 runs pass.\nSecond line."
                )
            )
        ]
        #expect(
            CascadeSummaryTitleResolver.deriveLastMessagePreview(from: doneSteps)
                == "Fixed the clock race; 200 runs pass."
        )

        let errorSteps: [CascadeStep] = [
            CascadeStep(
                cascadeId: "cas-2",
                stepIndex: 0,
                type: .userInput,
                status: .done,
                userInput: "Run build"
            ),
            CascadeStep(
                cascadeId: "cas-2",
                stepIndex: 1,
                type: .errorMessage,
                status: .error,
                errorMessage: ErrorMessagePayload(message: "the build script exited with 1\nmore details")
            )
        ]
        #expect(
            CascadeSummaryTitleResolver.deriveLastMessagePreview(from: errorSteps)
                == "Failed · the build script exited with 1"
        )
    }

    @Test
    @MainActor
    func unreadHomeSummariesAndMarkAllReadUndoRoundTrip() {
        let store = AntigravitySessionStore.makeESDDVerificationStore()
        store.actionFeedbackAutoDismissEnabled = false
        let now = Date()
        store.summaries = [
            CascadeSummary(
                cascadeId: "cas-wait-1",
                title: "Needs approval",
                workspaceUri: "file:///Users/dev/code/ledger-svc",
                status: .waiting,
                stepCount: 4,
                updatedAt: now.addingTimeInterval(-60),
                isUnread: true,
                pendingInteractionTitle: "Run command"
            ),
            CascadeSummary(
                cascadeId: "cas-run-1",
                title: "Running task",
                workspaceUri: "file:///Users/dev/code/ledger-svc",
                status: .inProgress,
                stepCount: 8,
                updatedAt: now.addingTimeInterval(-30),
                isUnread: true
            ),
            CascadeSummary(
                cascadeId: "cas-done-1",
                title: "Fix flaky TestSettlementBatch",
                workspaceUri: "file:///Users/dev/code/ledger-svc",
                status: .done,
                stepCount: 12,
                updatedAt: now.addingTimeInterval(-10),
                isUnread: true,
                lastMessagePreview: "Fixed the clock race; 200 runs pass."
            ),
            CascadeSummary(
                cascadeId: "cas-err-1",
                title: "Bundle size regression",
                workspaceUri: "file:///Users/dev/code/ledger-svc",
                status: .error,
                stepCount: 6,
                updatedAt: now.addingTimeInterval(-20),
                isUnread: true,
                lastMessagePreview: "Failed · the build script exited with 1"
            ),
            CascadeSummary(
                cascadeId: "cas-read-1",
                title: "Already read",
                workspaceUri: "file:///Users/dev/code/ledger-svc",
                status: .done,
                stepCount: 5,
                updatedAt: now,
                isUnread: false
            )
        ]

        let unread = store.unreadHomeSummaries(for: .allHosts, applyHostScope: false)
        #expect(unread.map(\.cascadeId) == ["cas-done-1", "cas-err-1"])

        store.markHomeUnreadAsReadWithUndo(unread)
        #expect(store.unreadHomeSummaries(for: .allHosts, applyHostScope: false).isEmpty)
        #expect(store.currentActionFeedback?.kind == .markRead)
        #expect(store.currentActionFeedback?.textEn == "Marked 2 as read")
        #expect(store.currentActionFeedback?.textZh == "已将 2 项标为已读")
        #expect(store.currentActionFeedback?.action?.labelEn == "Undo")

        store.invokeCurrentActionFeedbackAction()
        let restored = store.unreadHomeSummaries(for: .allHosts, applyHostScope: false)
        #expect(restored.map(\.cascadeId) == ["cas-done-1", "cas-err-1"])
        #expect(store.summaries.first(where: { $0.cascadeId == "cas-read-1" })?.isUnread == false)
    }
}
