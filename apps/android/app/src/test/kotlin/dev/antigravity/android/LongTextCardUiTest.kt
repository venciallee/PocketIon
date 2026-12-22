package dev.antigravity.android

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.chat.LocalOpenLongTextViewer
import dev.antigravity.android.ui.chat.LongTextViewerOverlay
import dev.antigravity.android.ui.chat.LongTextViewerPresentation
import dev.antigravity.android.ui.chat.UserInputStepView
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.UserInputItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies Android long-text card rendering, compact bubble height (< 120dp),
 * dedicated reading page presentation, exact clipboard copy, and scroll preservation on dismiss.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class LongTextCardUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun build214LineSyntheticMessage(): String {
        val lines = mutableListOf("Synthetic Rollout Incident Log")
        for (i in 2..214) {
            lines += "2026-12-22T09:${(i / 60).toString().padStart(2, '0')}:${(i % 60).toString().padStart(2, '0')}Z worker-$i processed batch shard-$i status=ok"
        }
        return lines.joinToString("\n")
    }

    @Test
    fun longMessageRendersCompactCardOpensPageCopiesExactTextAndPreservesScroll() {
        val longMessage = build214LineSyntheticMessage()
        val longStepIndex = 6
        val longStep = CascadeStep(
            cascadeId = "cid-synthetic-long-214",
            stepIndex = longStepIndex,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = longMessage,
            userInputItems = listOf(UserInputItem.text(longMessage)),
        )

        var recordedFirstVisibleIndex = -1
        var recordedFirstVisibleOffset = -1

        composeRule.setContent {
            val listState = rememberLazyListState(
                initialFirstVisibleItemIndex = 4,
                initialFirstVisibleItemScrollOffset = 24,
            )
            var activePresentation by remember { mutableStateOf<LongTextViewerPresentation?>(null) }

            AntigravityTheme(darkTheme = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    CompositionLocalProvider(
                        LocalOpenLongTextViewer provides { presentation ->
                            recordedFirstVisibleIndex = listState.firstVisibleItemIndex
                            recordedFirstVisibleOffset = listState.firstVisibleItemScrollOffset
                            activePresentation = presentation
                        },
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(14) { index ->
                                if (index == longStepIndex) {
                                    UserInputStepView(step = longStep)
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(140.dp),
                                    ) {
                                        Text(text = "Synthetic conversation turn $index")
                                    }
                                }
                            }
                        }
                    }

                    activePresentation?.let { presentation ->
                        LongTextViewerOverlay(
                            presentation = presentation,
                            onDismiss = {
                                activePresentation = null
                                assertEquals(recordedFirstVisibleIndex, listState.firstVisibleItemIndex)
                                assertEquals(recordedFirstVisibleOffset, listState.firstVisibleItemScrollOffset)
                            },
                        )
                    }
                }
            }
        }

        // 1. Bubble area for the 214-line message must stay compact (< 120dp tall).
        val stepNode = composeRule.onNodeWithTag("step-user-$longStepIndex")
        stepNode.assertIsDisplayed()
        val bubbleHeight = stepNode.getUnclippedBoundsInRoot().height
        assertTrue(
            "Expected long-text bubble area to be < 120.dp tall, but was $bubbleHeight",
            bubbleHeight < 120.dp,
        )

        // 2. Tap the card to open the dedicated reading page.
        composeRule.onNodeWithTag("long-text-card-$longStepIndex-0").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-long-text-viewer").assertIsDisplayed()
        composeRule.onNode(
            hasText("Synthetic Rollout Incident Log") and hasAnyAncestor(hasTestTag("sheet-long-text-viewer")),
        ).assertIsDisplayed()
        composeRule.onNode(
            hasText("Text · 214 lines") and hasAnyAncestor(hasTestTag("sheet-long-text-viewer")),
        ).assertIsDisplayed()

        // 3. Copy must write the exact 214-line text to the system clipboard.
        composeRule.onNodeWithTag("btn-long-text-copy").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        val clipboard = ApplicationProvider.getApplicationContext<Context>()
            .getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val copied = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
        assertEquals(longMessage, copied)

        // 4. Closing must dismiss the viewer and preserve exact LazyColumn scroll position.
        composeRule.onNodeWithTag("btn-long-text-close").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-long-text-viewer").assertDoesNotExist()
        composeRule.onNodeWithTag("long-text-card-$longStepIndex-0").assertIsDisplayed()
    }
}
