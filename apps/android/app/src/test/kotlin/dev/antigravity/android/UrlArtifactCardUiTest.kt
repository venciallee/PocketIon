package dev.antigravity.android

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.antigravity.android.core.ui.components.PocketIonTurnDeliverableCard
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CodeActionPayload
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.TurnDeliverableResolver
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UrlArtifactCardUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun prUrlArtifactRendersAsTurnDeliverableCardBelowReplyAndOpensExternalUrl() {
        val openedUrls = mutableListOf<String>()
        val steps = listOf(
            CascadeStep(
                cascadeId = "c1",
                stepIndex = 0,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Fix and open PR",
            ),
            CascadeStep(
                cascadeId = "c1",
                stepIndex = 1,
                type = CortexStepType.CODE_ACTION,
                status = CortexStepStatus.DONE,
                codeAction = CodeActionPayload(
                    targetFileUri = "/home/user/.gemini/brain/c1/PR #916.url.json",
                    description = "Bookmark PR",
                    additions = 4,
                    deletions = 0,
                    isArtifactFile = true,
                    fileContent = """{"url":"https://github.com/demo/repo/pull/916","title":"Fix header subtitle jump"}""",
                    isUserFacingArtifact = true,
                ),
            ),
            CascadeStep(
                cascadeId = "c1",
                stepIndex = 2,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                plannerResponse = PlannerResponsePayload(response = "PR #916 is ready."),
            ),
        )
        val slot = checkNotNull(
            TurnDeliverableResolver.resolve(
                steps = steps,
                remoteArtifacts = emptyList(),
                isConversationRunning = false,
                language = AppLanguage.ENGLISH,
            )[steps[2].id],
        )
        val card = slot.visibleCards.single()

        composeRule.setContent {
            AntigravityTheme {
                PocketIonTurnDeliverableCard(
                    card = card,
                    onOpen = { card.url?.let(openedUrls::add) },
                    onProceed = {},
                )
            }
        }

        composeRule.onNodeWithText("Fix header subtitle jump", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Pull request #916 · github.com", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Open", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithText("Fix header subtitle jump", useUnmergedTree = true).performClick()
        assertEquals(listOf("https://github.com/demo/repo/pull/916"), openedUrls)
    }

    @Test
    fun genericLinkUrlArtifactRendersHostAndOpensExternalUrl() {
        val openedUrls = mutableListOf<String>()
        val steps = listOf(
            CascadeStep(
                cascadeId = "c1",
                stepIndex = 0,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "Share architecture doc",
            ),
            CascadeStep(
                cascadeId = "c1",
                stepIndex = 1,
                type = CortexStepType.CODE_ACTION,
                status = CortexStepStatus.DONE,
                codeAction = CodeActionPayload(
                    targetFileUri = "/home/user/.gemini/brain/c1/Design Doc.url.json",
                    description = "Bookmark doc",
                    additions = 3,
                    deletions = 0,
                    isArtifactFile = true,
                    fileContent = """{"url":"https://docs.google.com/document/d/abc","title":"Architecture Spec"}""",
                    isUserFacingArtifact = true,
                ),
            ),
            CascadeStep(
                cascadeId = "c1",
                stepIndex = 2,
                type = CortexStepType.PLANNER_RESPONSE,
                status = CortexStepStatus.DONE,
                plannerResponse = PlannerResponsePayload(response = "Shared the doc."),
            ),
        )
        val slot = checkNotNull(
            TurnDeliverableResolver.resolve(
                steps = steps,
                remoteArtifacts = emptyList(),
                isConversationRunning = false,
                language = AppLanguage.ENGLISH,
            )[steps[2].id],
        )
        val card = slot.visibleCards.single()

        composeRule.setContent {
            AntigravityTheme {
                Column {
                    PocketIonTurnDeliverableCard(
                        card = card,
                        onOpen = { card.url?.let(openedUrls::add) },
                        onProceed = {},
                    )
                }
            }
        }

        composeRule.onNodeWithText("Architecture Spec", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("docs.google.com", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Architecture Spec", useUnmergedTree = true).performClick()
        assertEquals(listOf("https://docs.google.com/document/d/abc"), openedUrls)
    }
}
