package dev.antigravity.android

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.antigravity.android.core.ui.components.LocalEmbedResourceResolver
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.chat.CascadeStepItemView
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CodeActionPayload
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.EmbedResourceSource
import dev.antigravity.shared.model.GitHubPullRequestInfo
import dev.antigravity.shared.model.ResolvedEmbedResource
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
    fun prUrlArtifactCardDisplaysTitleAndStateAndOpensExternalPrUrl() {
        val openedUrls = mutableListOf<String>()
        val openedPrs = mutableListOf<GitHubPullRequestInfo>()
        val step = CascadeStep(
            cascadeId = "c1",
            stepIndex = 7,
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
        )

        composeRule.setContent {
            AntigravityTheme {
                CascadeStepItemView(
                    step = step,
                    isThinkingExpanded = false,
                    onToggleThinking = {},
                    onOpenPlanReview = {},
                    onOpenSwarmBoard = {},
                    onApproveCommand = {},
                    onDenyCommand = {},
                    onStopSubagent = {},
                    onOpenPullRequest = { openedPrs.add(it) },
                    onOpenExternalUrl = { openedUrls.add(it) },
                    resolvePullRequest = { pr -> pr.copy(state = "OPEN") },
                )
            }
        }

        composeRule.onNodeWithTag("step-url-artifact-7").assertIsDisplayed()
        composeRule.onNodeWithText("Fix header subtitle jump", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Open · demo/repo #916", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("step-url-artifact-7").performClick()
        assertEquals(listOf("https://github.com/demo/repo/pull/916"), openedUrls)
        assertEquals(listOf(916), openedPrs.map { it.number })
    }

    @Test
    fun urlArtifactCardResolvesMissingContentViaEmbedResolver() {
        val openedUrls = mutableListOf<String>()
        val step = CascadeStep(
            cascadeId = "c1",
            stepIndex = 9,
            type = CortexStepType.CODE_ACTION,
            status = CortexStepStatus.DONE,
            codeAction = CodeActionPayload(
                targetFileUri = "/home/user/.gemini/brain/c1/Design Doc.url.json",
                description = "Bookmark doc",
                additions = 3,
                deletions = 0,
                isArtifactFile = true,
                fileContent = null,
                isUserFacingArtifact = true,
            ),
        )

        composeRule.setContent {
            AntigravityTheme {
                CompositionLocalProvider(
                    LocalEmbedResourceResolver provides { uri ->
                        ResolvedEmbedResource(
                            uri = uri,
                            normalizedPath = uri,
                            mimeType = "application/json",
                            textContent = """{"url":"https://docs.google.com/document/d/abc","title":"Architecture Spec","description":"Review requested"}""",
                            source = EmbedResourceSource.REMOTE_HOST,
                        )
                    },
                ) {
                    CascadeStepItemView(
                        step = step,
                        isThinkingExpanded = false,
                        onToggleThinking = {},
                        onOpenPlanReview = {},
                        onOpenSwarmBoard = {},
                        onApproveCommand = {},
                        onDenyCommand = {},
                        onStopSubagent = {},
                        onOpenExternalUrl = { openedUrls.add(it) },
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Architecture Spec", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Review requested", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("step-url-artifact-9").performClick()
        assertEquals(listOf("https://docs.google.com/document/d/abc"), openedUrls)
    }
}
