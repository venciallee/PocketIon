package dev.antigravity.android

import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextRange
import dev.antigravity.android.core.ui.components.AndroidMarkdownReplyPlanCache
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.chat.CascadeChatScreen
import dev.antigravity.android.ui.chat.ChatAssistantMarkdownBlockItem
import dev.antigravity.android.ui.chat.ChatVirtualTimelineEntry
import dev.antigravity.android.ui.chat.MessageTextSelectionOverlay
import dev.antigravity.android.ui.chat.MessageTextSelectionPresentation
import dev.antigravity.android.ui.chat.SideQuestionBottomSheet
import dev.antigravity.android.ui.chat.extractSelectedMessageExcerpt
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PlannerResponsePayload
import dev.antigravity.shared.model.UeWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReplyQuoteAndCloudSideQuestionUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun assistantFooterOmitsQuoteAndLongPressShowsCopySelectTextAndDirectQuote() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val cascadeId = "cas-quote-direct"
        val replyText = "Each tenant owns an isolated mutex so contention stays local."
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = emptyList(),
            summaries = listOf(
                CascadeSummary(
                    cascadeId = cascadeId,
                    title = "Mutex Isolation",
                    workspaceUri = "file:///workspace",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    isCloud = false,
                ),
            ),
        )
        coordinator.chatStore.setActiveCascade(cascadeId)
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = cascadeId,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "How is contention isolated?",
                ),
                CascadeStep(
                    cascadeId = cascadeId,
                    stepIndex = 1,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = PlannerResponsePayload(response = replyText),
                ),
            ),
        )

        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenPermissionsPreset = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, onSuccess -> onSuccess() },
                )
            }
        }
        composeRule.waitForIdle()

        // 1. End-of-reply footer keeps Copy / Good / Bad and does NOT render Quote.
        composeRule.onNodeWithTag("btn-assistant-copy-1").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-assistant-thumbs-up-1").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-assistant-thumbs-down-1").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-assistant-quote-1").assertDoesNotExist()

        // 2. Long-pressing the assistant reply exposes Copy, Select text, and Quote (no Fork, Good, or Bad).
        composeRule.onNodeWithText(replyText, substring = true).performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("menu-assistant-copy-1").assertIsDisplayed()
        composeRule.onNodeWithTag("menu-assistant-select-1").assertIsDisplayed()
        composeRule.onNodeWithTag("menu-assistant-quote-1").assertIsDisplayed()
        composeRule.onNodeWithTag("menu-assistant-fork-1").assertDoesNotExist()
        composeRule.onNodeWithTag("menu-assistant-good-1").assertDoesNotExist()
        composeRule.onNodeWithTag("menu-assistant-bad-1").assertDoesNotExist()

        // 3. Tapping Quote attaches the quote chip directly into the composer without any confirmation popup.
        composeRule.onNodeWithTag("menu-assistant-quote-1").performClick()
        composeRule.waitForIdle()
        val chips = coordinator.workspaceStore.state.value.attachedComposerChips
        assertEquals(1, chips.size)
        assertTrue(chips.single().isReplyQuote)
        assertEquals(replyText, chips.single().decodedReplyQuote())
        composeRule.onNodeWithTag("composer-quote-card-${chips.single().id}").assertIsDisplayed()
    }

    @Test
    fun assistantSelectTextOpensFullScrollableSelectionOverlay() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val cascadeId = "cas-select-full"
        val longReply = buildString {
            appendLine("Deployment run 52997669127 is waiting for manual approval.")
            for (i in 1..24) {
                appendLine("Step $i: Inspect build output artifact_$i.ipa and verify symbols.")
            }
            append("Final tail marker: APPROVE_AND_DEPLOY_COMPLETE")
        }
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = emptyList(),
            summaries = listOf(
                CascadeSummary(
                    cascadeId = cascadeId,
                    title = "Select Text",
                    workspaceUri = "file:///workspace",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    isCloud = false,
                ),
            ),
        )
        coordinator.chatStore.setActiveCascade(cascadeId)
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = cascadeId,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Check deployment run 52997669127.",
                ),
                CascadeStep(
                    cascadeId = cascadeId,
                    stepIndex = 1,
                    type = CortexStepType.PLANNER_RESPONSE,
                    status = CortexStepStatus.DONE,
                    plannerResponse = PlannerResponsePayload(response = longReply),
                ),
            ),
        )

        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenPermissionsPreset = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, onSuccess -> onSuccess() },
                )
            }
        }
        composeRule.waitForIdle()

        // Long-pressing the assistant message -> Select text opens full untruncated scrollable overlay with Quote.
        composeRule.onNodeWithText("Deployment run 52997669127", substring = true)
            .performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("menu-assistant-select-1").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sheet-message-text-selection").assertIsDisplayed()
        composeRule.onNodeWithTag("message-text-selection-scroll").assertIsDisplayed()
        composeRule.onNodeWithTag("field-message-text-selection")
            .assertIsDisplayed()
            .assertTextContains("APPROVE_AND_DEPLOY_COMPLETE", substring = true)
        composeRule.onNodeWithTag("btn-message-select-copy").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-message-select-quote").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-message-select-close").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-message-text-selection").assertDoesNotExist()
    }

    @Test
    fun userMessageSelectTextOpensOverlayWithoutQuote() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        val cascadeId = "cas-select-user"
        val userPrompt = "Check deployment run 52997669127 and confirm package size."
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = emptyList(),
            summaries = listOf(
                CascadeSummary(
                    cascadeId = cascadeId,
                    title = "User Select Text",
                    workspaceUri = "file:///workspace",
                    status = CortexStepStatus.DONE,
                    stepCount = 1,
                    isCloud = false,
                ),
            ),
        )
        coordinator.chatStore.setActiveCascade(cascadeId)
        coordinator.chatStore.injectDebugSteps(
            listOf(
                CascadeStep(
                    cascadeId = cascadeId,
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = userPrompt,
                ),
            ),
        )

        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenPermissionsPreset = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, onSuccess -> onSuccess() },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText(userPrompt, substring = true)
            .performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("menu-user-select-0").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sheet-message-text-selection").assertIsDisplayed()
        composeRule.onNodeWithTag("field-message-text-selection")
            .assertTextContains(userPrompt, substring = true)
        composeRule.onNodeWithTag("btn-message-select-copy").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-message-select-quote").assertDoesNotExist()
    }

    @Test
    fun virtualizedMarkdownBlockLongPressShowsCopySelectTextAndDirectQuote() {
        val fullReply = "First paragraph about rate limits.\n\nSecond paragraph about token buckets."
        val step = CascadeStep(
            cascadeId = "cas-md-quote",
            stepIndex = 2,
            type = CortexStepType.PLANNER_RESPONSE,
            status = CortexStepStatus.DONE,
            plannerResponse = PlannerResponsePayload(response = fullReply),
        )
        val firstPlace = AndroidMarkdownReplyPlanCache.places(fullReply).first()
        var quoted: String? = null
        var selectedForOverlay: String? = null

        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                ChatAssistantMarkdownBlockItem(
                    entry = ChatVirtualTimelineEntry.AssistantMarkdownBlock(
                        key = "step-2-md-0",
                        parentRowId = "step-2",
                        step = step,
                        place = firstPlace,
                        topGapDp = 0,
                        bottomGapDp = 0,
                        isFirstBlock = true,
                        isLatestAssistantReply = true,
                        isStepActivelyStreaming = false,
                        showFooterActions = true,
                        forkTargets = emptyList(),
                    ),
                    openLinkInText = {},
                    onQuoteReply = { quoted = it },
                    onSelectText = { selectedForOverlay = it },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("First paragraph about rate limits.", substring = true)
            .performTouchInput { longClick() }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("menu-assistant-copy-2").assertIsDisplayed()
        composeRule.onNodeWithTag("menu-assistant-select-2").assertIsDisplayed()
        composeRule.onNodeWithTag("menu-assistant-quote-2").assertIsDisplayed()
        composeRule.onNodeWithTag("menu-assistant-fork-2").assertDoesNotExist()
        composeRule.onNodeWithTag("menu-assistant-good-2").assertDoesNotExist()
        composeRule.onNodeWithTag("menu-assistant-bad-2").assertDoesNotExist()

        composeRule.onNodeWithTag("menu-assistant-select-2").performClick()
        composeRule.waitForIdle()
        assertEquals(fullReply, selectedForOverlay)

        composeRule.onNodeWithText("First paragraph about rate limits.", substring = true)
            .performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("menu-assistant-quote-2").performClick()
        composeRule.waitForIdle()
        assertEquals(fullReply, quoted)
    }

    @Test
    fun messageTextSelectionOverlayQuotesFullTextAndExtractsPartialSelection() {
        assertEquals("Select text", UeWords.selectText(AppLanguage.ENGLISH))
        assertEquals("选择文本", UeWords.selectText(AppLanguage.ZH_HANS))

        val source = "Run 52997669127 is waiting on ios-production approval."
        assertNull(extractSelectedMessageExcerpt(source, TextRange(4, 4)))
        assertEquals("52997669127", extractSelectedMessageExcerpt(source, TextRange(4, 15)))
        assertEquals("ios-production", extractSelectedMessageExcerpt(source, TextRange(44, 30)))
        assertNull(extractSelectedMessageExcerpt("   \n  ", TextRange(0, 6)))

        var quotedText: String? = null
        var dismissed = false
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                MessageTextSelectionOverlay(
                    presentation = MessageTextSelectionPresentation(
                        text = source,
                        allowsQuote = true,
                    ),
                    onDismiss = { dismissed = true },
                    onQuote = { quotedText = it },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("btn-message-select-quote").performClick()
        composeRule.waitForIdle()
        assertEquals(source, quotedText)
        assertTrue(dismissed)
    }

    @Test
    fun sideQuestionSheetIsEnabledForCloudConversations() {
        val coordinator = AntigravityCoreCoordinator(
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        coordinator.conversationSyncStore.seedFixtureData(
            workspaces = emptyList(),
            projects = emptyList(),
            summaries = listOf(
                CascadeSummary(
                    cascadeId = "cas-cloud-btw",
                    title = "Cloud Session",
                    workspaceUri = "file:///workspace",
                    status = CortexStepStatus.DONE,
                    stepCount = 2,
                    isCloud = true,
                ),
            ),
        )
        coordinator.chatStore.setActiveCascade("cas-cloud-btw")

        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                SideQuestionBottomSheet(
                    coordinator = coordinator,
                    onDismiss = {},
                )
            }
        }

        composeRule.onNodeWithTag("sheet-side-question").assertIsDisplayed()
        composeRule.onNodeWithTag("input-side-question")
            .assertIsDisplayed()
            .assertIsEnabled()
    }
}
