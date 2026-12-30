package dev.antigravity.android

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextRange
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.chat.ReplyQuoteSheet
import dev.antigravity.android.ui.chat.SideQuestionBottomSheet
import dev.antigravity.android.ui.chat.extractSelectedExcerpt
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.CascadeSummary
import dev.antigravity.shared.model.CortexStepStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    fun extractSelectedExcerptHandlesCollapsedSubstringAndBounds() {
        val sample = "Token buckets smooth short bursts cleanly."
        assertNull(extractSelectedExcerpt(sample, TextRange.Zero))
        assertNull(extractSelectedExcerpt(sample, TextRange(5, 5)))
        assertNull(extractSelectedExcerpt("   \n  ", TextRange(0, 5)))
        assertEquals("Token buckets", extractSelectedExcerpt(sample, TextRange(0, 13)))
        assertEquals("smooth short bursts", extractSelectedExcerpt(sample, TextRange(33, 14)))
        assertEquals(sample, extractSelectedExcerpt(sample, TextRange(0, 999)))
    }

    @Test
    fun replyQuoteSheetCommitsFullReplyWhenNoSelectionIsActive() {
        val reply = "Each tenant owns an isolated mutex so contention stays local."
        var quoted: String? = null
        var dismissed = false

        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                ReplyQuoteSheet(
                    replyText = reply,
                    onQuote = { quoted = it },
                    onDismiss = { dismissed = true },
                )
            }
        }

        composeRule.onNodeWithTag("sheet-reply-quote").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-confirm-reply-quote")
            .assertIsDisplayed()
            .assertTextContains("Quote all")
            .performClick()

        assertEquals(reply, quoted)
        assertEquals(false, dismissed)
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
