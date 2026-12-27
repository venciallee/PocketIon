package dev.antigravity.android.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.McpToolCallPayload
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What a tool was given and gave back: it follows the call while it runs, and a long answer costs only what is in sight. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class ToolDetailsSheetTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val coordinator = AntigravityCoreCoordinator(
        autoPreloadConversations = false,
        enableForegroundHeartbeatLoop = false,
    ).apply { isVerificationMode = false }

    @After
    fun close() = runBlocking { coordinator.close() }

    private fun call(index: Int, status: CortexStepStatus, output: String? = null) = CascadeStep(
        cascadeId = CONVERSATION,
        stepIndex = index,
        type = CortexStepType.MCP_TOOL_CALL,
        status = status,
        mcpToolCall = McpToolCallPayload(
            serverName = "github",
            toolName = if (index == 0) "list_issues" else "list_pull_requests",
            argumentsPreview = """{"state":"open"}""",
            resultPreview = output,
        ),
    )

    private fun show(content: @Composable () -> Unit) {
        composeRule.setContent { AntigravityTheme(content = content) }
        composeRule.waitForIdle()
    }

    @Test
    fun `what a running call gives back comes into the open sheet`() {
        val before = call(0, CortexStepStatus.DONE, output = "12 issues")
        coordinator.chatStore.setActiveCascade(CONVERSATION)
        coordinator.chatStore.applyLiveSteps(CONVERSATION, listOf(before, call(1, CortexStepStatus.IN_PROGRESS)))
        show {
            CascadeChatScreen(
                coordinator = coordinator,
                onBack = {},
                onOpenDiffReview = {},
                onOpenPlanReview = {},
                onOpenAddContext = {},
                onOpenModelAndMode = {},
                onOpenOverview = {},
                onOpenSideQuestion = {},
                onOpenSwarmBoard = {},
                onOpenVoiceMode = {},
                onBiometricPrompt = { _, _ -> },
            )
        }
        if (composeRule.onAllNodesWithTag("row-tool-1").fetchSemanticsNodes().isEmpty()) {
            coordinator.chatStore.toggleEvidenceGroupExpanded("$CONVERSATION-group-0")
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithTag("row-tool-1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-tool-details").assertExists()
        composeRule.onNodeWithTag("btn-tool-copy-output").assertDoesNotExist()

        coordinator.chatStore.applyLiveSteps(CONVERSATION, listOf(before, call(1, CortexStepStatus.DONE, output = "3 are open")))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn-tool-copy-output").assertExists()
        composeRule.onNodeWithText("3 are open", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `a long output is drawn as far as it is in sight`() {
        val output = (1..3000).joinToString("\n") { "row $it of the log" }
        show { ToolDetailsBottomSheet(step = call(0, CortexStepStatus.DONE, output), workspacePath = null, onDismiss = {}) }
        composeRule.onNodeWithText("row 1 of the log", substring = true, useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("row 3000 of the log", substring = true, useUnmergedTree = true).assertDoesNotExist()

        composeRule.onNodeWithTag("sheet-list").performScrollToNode(hasText("row 3000 of the log", substring = true))
        composeRule.onNodeWithText("row 3000 of the log", substring = true, useUnmergedTree = true).assertIsDisplayed()
    }

    private companion object {
        const val CONVERSATION = "chat-with-tools"
    }
}
