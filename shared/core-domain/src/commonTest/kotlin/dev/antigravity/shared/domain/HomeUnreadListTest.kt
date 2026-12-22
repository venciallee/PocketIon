package dev.antigravity.shared.domain

import dev.antigravity.shared.model.ActionFeedbackKind
import dev.antigravity.shared.model.AgentsHostFilterScope
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CascadeSummaryTitleResolver
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.ErrorMessagePayload
import dev.antigravity.shared.model.HomeSectionRowBudget
import dev.antigravity.shared.model.PlannerResponsePayload
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class HomeUnreadListTest {
    @Test
    fun homeSectionRowBudgetAllocatesDefaultAndBusyThreeLists() {
        // Fewer than 3 non-empty sections keep the full 3-row cap.
        assertEquals(
            HomeSectionRowBudget(needsYouLimit = 3, unreadLimit = 3, runningLimit = 3),
            HomeSectionRowBudget.allocate(needsYouCount = 2, unreadCount = 0, runningCount = 9),
        )
        assertEquals(
            HomeSectionRowBudget(needsYouLimit = 3, unreadLimit = 3, runningLimit = 3),
            HomeSectionRowBudget.allocate(needsYouCount = 0, unreadCount = 6, runningCount = 9),
        )
        // Busy 3-list phone case (2 need you · 6 unread · 9 running) -> 2 · 2 · 1 (7 rendered rows).
        assertEquals(
            HomeSectionRowBudget(needsYouLimit = 2, unreadLimit = 2, runningLimit = 1),
            HomeSectionRowBudget.allocate(needsYouCount = 2, unreadCount = 6, runningCount = 9),
        )
        // Running gives up before Unread.
        assertEquals(
            HomeSectionRowBudget(needsYouLimit = 1, unreadLimit = 3, runningLimit = 1),
            HomeSectionRowBudget.allocate(needsYouCount = 1, unreadCount = 6, runningCount = 9),
        )
        // Needs you never gives up rows; Unread & Running shrink down to 1 each.
        assertEquals(
            HomeSectionRowBudget(needsYouLimit = 3, unreadLimit = 1, runningLimit = 1),
            HomeSectionRowBudget.allocate(needsYouCount = 3, unreadCount = 6, runningCount = 9),
        )
        assertEquals(
            HomeSectionRowBudget(needsYouLimit = 3, unreadLimit = 1, runningLimit = 1),
            HomeSectionRowBudget.allocate(needsYouCount = 5, unreadCount = 6, runningCount = 9),
        )
    }

    @Test
    fun deriveLastMessagePreviewExtractsReplyAndErrorConciseLine() {
        val doneSteps = listOf(
            CascadeStep(
                cascadeId = "cas-1",
                stepIndex = 0,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Fix the flaky test",
            ),
            CascadeStep(
                cascadeId = "cas-1",
                stepIndex = 1,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                plannerResponse = PlannerResponsePayload(
                    response = "### **Fixed the clock race**; 200 runs pass.\nDetails below.",
                ),
            ),
        )
        assertEquals(
            "Fixed the clock race; 200 runs pass.",
            CascadeSummaryTitleResolver.deriveLastMessagePreviewFromSteps(doneSteps),
        )

        val failedSteps = listOf(
            CascadeStep(
                cascadeId = "cas-2",
                stepIndex = 0,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Run build",
            ),
            CascadeStep(
                cascadeId = "cas-2",
                stepIndex = 1,
                type = CortexStepType.ERROR_MESSAGE,
                status = CortexStepStatus.ERROR,
                errorMessage = ErrorMessagePayload(message = "the build script exited with 1\nstack trace"),
            ),
        )
        assertEquals(
            "Failed · the build script exited with 1",
            CascadeSummaryTitleResolver.deriveLastMessagePreviewFromSteps(failedSteps),
        )
    }

    @Test
    fun unreadHomeSummariesAndMarkAllReadUndoWorkWithZeroExtraNetwork() = runTest {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        try {
            coordinator.actionFeedbackAutoDismissEnabled = false
            val base = coordinator.syncState.value.summaries.first()
            val waiting = base.copy(
                cascadeId = "cas-wait-1",
                status = CortexStepStatus.WAITING,
                isUnread = true,
                isArchived = false,
                pendingInteractionTitle = "Run tests",
                updatedAtEpochMs = 1_000L,
            )
            val running = base.copy(
                cascadeId = "cas-run-1",
                status = CortexStepStatus.IN_PROGRESS,
                isUnread = true,
                isArchived = false,
                pendingInteractionTitle = null,
                updatedAtEpochMs = 2_000L,
            )
            val unreadDone = base.copy(
                cascadeId = "cas-done-1",
                status = CortexStepStatus.DONE,
                isUnread = true,
                isArchived = false,
                pendingInteractionTitle = null,
                lastMessagePreview = "Fixed the clock race; 200 runs pass.",
                updatedAtEpochMs = 4_000L,
            )
            val unreadError = base.copy(
                cascadeId = "cas-err-1",
                status = CortexStepStatus.ERROR,
                isUnread = true,
                isArchived = false,
                pendingInteractionTitle = null,
                lastMessagePreview = "Failed · the build script exited with 1",
                updatedAtEpochMs = 3_000L,
            )
            val readDone = base.copy(
                cascadeId = "cas-read-1",
                status = CortexStepStatus.DONE,
                isUnread = false,
                isArchived = false,
                pendingInteractionTitle = null,
                updatedAtEpochMs = 5_000L,
            )
            coordinator.conversationSyncStore.updateSummaries {
                listOf(waiting, running, unreadDone, unreadError, readDone)
            }

            val unread = coordinator.unreadHomeSummaries(hostScope = AgentsHostFilterScope.AllHosts)
            assertEquals(listOf("cas-done-1", "cas-err-1"), unread.map { it.cascadeId })

            // Piggyback step hydration populates lastMessagePreview without touching unread state.
            coordinator.conversationSyncStore.applyHydratedStepsMetadata(
                host = null,
                cascadeId = "cas-done-1",
                steps = listOf(
                    CascadeStep(
                        cascadeId = "cas-done-1",
                        stepIndex = 0,
                        type = CortexStepType.USER_INPUT,
                        status = CortexStepStatus.DONE,
                        userInput = "Fix flake",
                    ),
                    CascadeStep(
                        cascadeId = "cas-done-1",
                        stepIndex = 1,
                        type = CortexStepType.PLANNER_RESPONSE,
                        status = CortexStepStatus.DONE,
                        plannerResponse = PlannerResponsePayload(response = "Isolated per-test clock; 200 runs pass."),
                    ),
                ),
                persist = false,
            )
            val hydrated = coordinator.syncState.value.summaries.first { it.cascadeId == "cas-done-1" }
            assertTrue(hydrated.isUnread)
            assertEquals("Isolated per-test clock; 200 runs pass.", hydrated.lastMessagePreview)

            // Mark all read collapses Unread and posts an Undo toast.
            coordinator.markHomeUnreadReadWithUndo(unread)
            assertTrue(coordinator.unreadHomeSummaries(hostScope = AgentsHostFilterScope.AllHosts).isEmpty())
            val toast = coordinator.currentActionFeedback.value
            assertNotNull(toast)
            assertEquals(ActionFeedbackKind.MARK_READ, toast.kind)
            assertEquals("Marked 2 as read", toast.textEn)
            assertEquals("已将 2 项标为已读", toast.textZh)
            assertEquals("Undo", toast.action?.labelEn)

            // Invoking Undo restores both unread items immediately.
            coordinator.invokeCurrentActionFeedbackAction()
            val restored = coordinator.unreadHomeSummaries(hostScope = AgentsHostFilterScope.AllHosts)
            assertEquals(listOf("cas-done-1", "cas-err-1"), restored.map { it.cascadeId })
            assertFalse(coordinator.syncState.value.summaries.first { it.cascadeId == "cas-read-1" }.isUnread)
        } finally {
            coordinator.close()
        }
    }
}
