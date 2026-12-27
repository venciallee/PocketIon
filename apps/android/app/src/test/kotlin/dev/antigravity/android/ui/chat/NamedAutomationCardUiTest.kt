package dev.antigravity.android.ui.chat

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.EsddVerifySceneCase
import dev.antigravity.shared.model.PlannerResponsePayload
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The card under a reply that names an automation: there is one, and its buttons lead somewhere and back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class NamedAutomationCardUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun openChat(automation: AutomationItem, vararg replies: String) {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        val shown = coordinator.workspaceStore.state.value
        coordinator.workspaceStore.seedFixture(
            projects = shown.projects,
            automations = listOf(automation),
            availableRepos = shown.availableRepos,
            contextCandidates = emptyList(),
        )
        val asked = CascadeStep(CONVERSATION, 0, CortexStepType.USER_INPUT, CortexStepStatus.DONE, userInput = "Check it every night")
        val said = replies.mapIndexed { index, text ->
            CascadeStep(
                cascadeId = CONVERSATION,
                stepIndex = index + 1,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                plannerResponse = PlannerResponsePayload(response = text),
            )
        }
        coordinator.chatStore.seedFixtureSteps(mapOf(CONVERSATION to listOf(asked) + said), questions = emptyList())
        composeRule.setContent {
            AntigravityAppRoot(coordinator = coordinator, initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER)
        }
        composeRule.waitForIdle()
    }

    private fun tapOnCard(label: String) {
        val button = composeRule.onNode(hasText(label) and hasAnyAncestor(hasTestTag(CARD)))
        button.performScrollTo()
        button.performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun twoRepliesAboutOneAutomationShowOneCard() {
        openChat(NIGHTLY, "I set up Nightly changelog.", "Nightly changelog runs at two.")
        assertEquals(1, composeRule.onAllNodesWithTag(CARD).fetchSemanticsNodes().size)
    }

    @Test
    fun editOpensTheFormAlsoWhenItNeverRan() {
        openChat(NIGHTLY.copy(isEnabled = false), "I set up Nightly changelog.")
        tapOnCard("Edit")
        composeRule.onNodeWithTag("automation-form-sheet").assertExists()
    }

    @Test
    fun openRunWithoutARunOpensItsPageAndBackLeadsToTheConversation() {
        openChat(NIGHTLY.copy(isRunningNow = true), "I set up Nightly changelog.")
        tapOnCard("Open run")
        composeRule.onNodeWithTag("automation-detail-title").assertIsDisplayed()

        composeRule.onNodeWithTag("btn-back").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(CARD).assertExists()
    }

    private companion object {
        const val CONVERSATION = "cas-rate-limiter"
        const val CARD = "card-inchat-automation-auto-new"
        val NIGHTLY = AutomationItem(
            id = "auto-new",
            title = "Nightly changelog",
            projectSlug = "ledger-svc",
            scheduleSummary = "",
            section = AutomationSectionKind.SCHEDULED,
            nextRunText = "",
            lastRunText = "",
            cronExpression = "0 2 * * *",
        )
    }
}
