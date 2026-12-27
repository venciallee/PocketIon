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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performTextReplacement
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.chat.ComposerAttachmentsStrip
import dev.antigravity.android.ui.chat.LocalOpenLongTextViewer
import dev.antigravity.android.ui.chat.LongTextDeviceThreshold
import dev.antigravity.android.ui.chat.LongTextViewerOverlay
import dev.antigravity.android.ui.chat.LongTextViewerPresentation
import dev.antigravity.android.ui.chat.UserInputStepView
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.LongText
import dev.antigravity.shared.model.LongTextCard
import dev.antigravity.shared.model.LongTextLayout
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

    @Test
    fun `a heading has the same room above it at the start of a part`() {
        // The page draws a long text in parts: "Second" stands in the first one, "Third" starts the next.
        val text = "## First\n\nIntro.\n\n## Second\n\nAlpha.\nBeta.\n\n## Third\n\nEnd."
        composeRule.setContent {
            AntigravityTheme {
                LongTextViewerOverlay(
                    presentation = LongTextViewerPresentation(
                        sourceId = "headings",
                        card = LongTextCard(
                            index = 0,
                            text = text,
                            title = "Notes",
                            size = LongText.size(text, lineThreshold = 40),
                            layout = LongTextLayout.MARKDOWN,
                        ),
                    ),
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()
        fun bounds(words: String) =
            composeRule.onNodeWithText(words, substring = true, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val inside = bounds("Second").top - bounds("Intro.").bottom
        val atTheStart = bounds("Third").top - bounds("Beta.").bottom
        assertEquals(inside.value, atTheStart.value, 1f)
    }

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

    @Test
    fun longPasteInComposerBecomesCardSupportsRemoveEditAndSendsAsCard() {
        val longMessage = build214LineSyntheticMessage()
        var latestDraft = ""

        composeRule.setContent {
            val lineLimit = LongTextDeviceThreshold.rememberLimit()
            var draft by remember { mutableStateOf("") }
            var chips by remember { mutableStateOf<List<ComposerAttachmentChip>>(emptyList()) }
            var activeChip by remember { mutableStateOf<ComposerAttachmentChip?>(null) }
            var sentSteps by remember { mutableStateOf<List<CascadeStep>>(emptyList()) }
            var nextChipSeq by remember { mutableStateOf(0) }

            AntigravityTheme(darkTheme = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        sentSteps.forEach { step ->
                            UserInputStepView(step = step)
                        }
                        if (chips.isNotEmpty()) {
                            ComposerAttachmentsStrip(
                                chips = chips,
                                onRemoveChip = { id -> chips = chips.filterNot { it.id == id } },
                                onOpenPastedText = { activeChip = it },
                            )
                        }
                        var fieldValue by remember {
                            mutableStateOf(
                                TextFieldValue(text = draft, selection = TextRange(draft.length)),
                                policy = neverEqualPolicy(),
                            )
                        }
                        val resolvedFieldValue = if (fieldValue.text == draft) {
                            fieldValue
                        } else {
                            TextFieldValue(text = draft, selection = TextRange(draft.length))
                        }
                        SideEffect {
                            if (fieldValue.text != draft) {
                                fieldValue = resolvedFieldValue
                            }
                        }
                        BasicTextField(
                            value = resolvedFieldValue,
                            onValueChange = { nextFieldValue ->
                                val updated = nextFieldValue.text
                                val extraction = LongText.extractLongPaste(
                                    previous = draft,
                                    updated = updated,
                                    columns = LongText.DEFAULT_COLUMNS,
                                    limit = lineLimit,
                                )
                                if (extraction != null) {
                                    nextChipSeq += 1
                                    chips = chips + ComposerAttachmentChip.pastedText(
                                        id = "pasted-$nextChipSeq",
                                        text = extraction.card.text,
                                    )
                                    val clampedCursor = extraction.cursorOffset.coerceIn(0, extraction.remainingText.length)
                                    fieldValue = TextFieldValue(
                                        text = extraction.remainingText,
                                        selection = TextRange(clampedCursor),
                                    )
                                    draft = extraction.remainingText
                                } else {
                                    fieldValue = nextFieldValue
                                    draft = updated
                                }
                                latestDraft = draft
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("composer-text-input"),
                        )
                        Button(
                            onClick = {
                                val pastedTexts = chips.filter { it.isPastedText }.mapNotNull { it.decodedPastedText() }
                                val assembled = LongText.assemblePrompt(typedText = draft, pastedTexts = pastedTexts)
                                sentSteps = sentSteps + CascadeStep(
                                    cascadeId = "cid-synthetic-paste-send",
                                    stepIndex = sentSteps.size,
                                    type = CortexStepType.USER_INPUT,
                                    status = CortexStepStatus.DONE,
                                    userInput = assembled.fullPromptText,
                                    userInputItems = assembled.orderedTextItems,
                                )
                                draft = ""
                                latestDraft = ""
                                chips = emptyList()
                            },
                            enabled = draft.isNotBlank() || chips.isNotEmpty(),
                            modifier = Modifier.testTag("btn-composer-send"),
                        ) {
                            Text("Send")
                        }
                    }

                    activeChip?.let { chip ->
                        val decoded = chip.decodedPastedText().orEmpty()
                        val card = LongTextCard(
                            index = 0,
                            text = decoded,
                            title = LongText.title(decoded),
                            size = LongText.size(decoded, lineThreshold = lineLimit),
                            layout = LongText.layout(decoded, monoLineThreshold = lineLimit),
                        )
                        LongTextViewerOverlay(
                            presentation = LongTextViewerPresentation(
                                sourceId = "composer-paste-${chip.id}",
                                card = card,
                            ),
                            onDismiss = { activeChip = null },
                            onEdit = {
                                chips = chips.filterNot { it.id == chip.id }
                                draft = if (draft.isEmpty()) decoded else "$decoded\n\n$draft"
                                latestDraft = draft
                                activeChip = null
                            },
                        )
                    }
                }
            }
        }

        // Initially Send is disabled
        composeRule.onNodeWithTag("btn-composer-send").assertIsNotEnabled()

        // 1. Paste 214 lines -> card appears, field stays empty, Send is enabled
        composeRule.onNodeWithTag("composer-text-input").performTextReplacement(longMessage)
        composeRule.waitForIdle()
        assertEquals("", latestDraft)
        composeRule.onNodeWithTag("composer-pasted-text-card-pasted-1").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-composer-send").assertIsEnabled()

        // 2. Tap × -> removes card and disables Send
        composeRule.onNodeWithTag("composer-pasted-text-remove-pasted-1").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-pasted-text-card-pasted-1").assertDoesNotExist()
        composeRule.onNodeWithTag("btn-composer-send").assertIsNotEnabled()

        // 3. Paste 214 lines again -> tap card -> tap Edit -> brings text back into field as plain text
        composeRule.onNodeWithTag("composer-text-input").performTextReplacement(longMessage)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-pasted-text-card-pasted-2").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-long-text-viewer").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-long-text-edit").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sheet-long-text-viewer").assertDoesNotExist()
        composeRule.onNodeWithTag("composer-pasted-text-card-pasted-2").assertDoesNotExist()
        assertEquals(longMessage, latestDraft)

        // 4. Clear, paste 214 lines again, and Send -> card appears in conversation
        composeRule.onNodeWithTag("composer-text-input").performTextReplacement("")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-text-input").performTextReplacement(longMessage)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-pasted-text-card-pasted-3").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-composer-send").assertIsEnabled().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("long-text-card-0-0").assertIsDisplayed()
    }
}
