package dev.antigravity.android

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.LinkAnnotation
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.chat.PromptCapsuleWords
import dev.antigravity.android.ui.chat.UserInputStepView
import dev.antigravity.android.ui.chat.UserPromptBubbleTextContent
import dev.antigravity.android.ui.chat.UserPromptInlineText
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.ContextScopeKind
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.UserInputItem
import dev.antigravity.shared.model.UserPromptCapsuleParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies Android Compose inline `/` slash command and `@` context mention capsule rendering,
 * ensuring raw `@[conversation:"..."]` tokens never leak into UI and matching attached mentions
 * are deduplicated without duplicate chips.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class UserPromptCapsuleUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rendersLeadingSlashAndUpstreamConversationInlineCapsulesWithoutRawSyntaxLeak() {
        val slashParsed = UserPromptCapsuleParser.parse(
            promptText = "/swarm 发消息后输入框不会自动滚到底",
            attachedMentions = listOf("/swarm"),
        )
        val mentionParsed = UserPromptCapsuleParser.parse(
            promptText = "介绍下是啥 @[conversation:\"修复点击展开闪烁问题\"]",
            attachedMentions = listOf("@修复点击展开闪烁问题"),
        )
        val remainingParsed = UserPromptCapsuleParser.parse(
            promptText = "解释下核心规范",
            attachedMentions = listOf("@AGENTS.md", "Skill · go-testing"),
        )

        assertTrue(slashParsed.remainingChips.isEmpty())
        assertTrue(mentionParsed.remainingChips.isEmpty())

        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                Column {
                    UserPromptInlineText(parsed = slashParsed)
                    UserPromptInlineText(parsed = mentionParsed)
                    PromptCapsuleWords(capsules = remainingParsed.remainingChips)
                }
            }
        }

        composeRule.onNodeWithContentDescription("/swarm 发消息后输入框不会自动滚到底").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("介绍下是啥 修复点击展开闪烁问题").assertIsDisplayed()
        composeRule.onNodeWithText("@[conversation:", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("AGENTS.md", substring = true).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("go-testing, skill", substring = true).assertIsDisplayed()
    }

    @Test
    fun rendersStructuredUserInputItemsInlineWithoutRawAbsolutePathLeak() {
        val items = listOf(
            UserInputItem.text("Check "),
            UserInputItem.scope(
                ContextScopeKind.DIRECTORY,
                "sample-folder",
                targetUri = "/Users/dev/Downloads/sample-folder",
            ),
            UserInputItem.text(" please"),
        )
        val parsed = UserPromptCapsuleParser.parse(
            promptText = "Check @[/Users/dev/Downloads/sample-folder] please",
            userInputItems = items,
        )

        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                UserPromptInlineText(parsed = parsed)
            }
        }

        composeRule.onNodeWithContentDescription("Check sample-folder please").assertIsDisplayed()
        composeRule.onNodeWithText("/Users/dev/", substring = true).assertDoesNotExist()
    }

    @Test
    fun rendersLongMultilineDiagnosticLogInUserBubbleWithoutBlanking() {
        val longLog = (0 until 220).joinToString("\n") { idx ->
            "2026-12-22 07:54:00 sample-app[100:$idx] non-launching port incompatible with com.example.demo.service"
        }

        composeRule.setContent {
            AntigravityTheme(darkTheme = false) {
                UserPromptBubbleTextContent(
                    text = longLog,
                    attachments = emptyList(),
                )
            }
        }

        composeRule.onNodeWithText("sample-app[100:0]", substring = true).assertExists()
        composeRule.onNodeWithText("sample-app[100:219]", substring = true).assertExists()
    }

    @Test
    fun webLinkCapsulesAttachClickableLinksWhenEnabledAndSkipLinksWhenDisabled() {
        val prUrl = "https://github.com/example/PocketIon/pull/902"
        val items = listOf(
            UserInputItem.scope(ContextScopeKind.LINK, "PocketIon#902", targetUri = prUrl),
            UserInputItem.text("\nFix CI"),
        )
        val parsed = UserPromptCapsuleParser.parse(
            promptText = "Fix CI",
            userInputItems = items,
        )
        val opened = mutableListOf<String>()

        composeRule.setContent {
            AntigravityTheme(darkTheme = false) {
                Column {
                    UserPromptInlineText(
                        parsed = parsed,
                        opensWebLinks = true,
                        onOpenLink = { opened += it },
                        modifier = Modifier.testTag("sent-links"),
                    )
                    UserPromptInlineText(
                        parsed = parsed,
                        opensWebLinks = false,
                        onOpenLink = { opened += it },
                        modifier = Modifier.testTag("queued-links"),
                    )
                }
            }
        }

        val sentText = composeRule.onNodeWithTag("sent-links")
            .fetchSemanticsNode()
            .config[SemanticsProperties.Text]
            .single()
        val sentLinks = sentText.getLinkAnnotations(0, sentText.length)
        assertEquals(1, sentLinks.size)
        val clickable = sentLinks.single().item as LinkAnnotation.Clickable
        assertEquals(prUrl, clickable.tag)
        clickable.linkInteractionListener?.onClick(clickable)
        assertEquals(listOf(prUrl), opened)

        val queuedText = composeRule.onNodeWithTag("queued-links")
            .fetchSemanticsNode()
            .config[SemanticsProperties.Text]
            .single()
        assertTrue(queuedText.getLinkAnnotations(0, queuedText.length).isEmpty())
    }

    @Test
    fun userInputStepViewOpensLinkCapsulesViaOnOpenLink() {
        val prUrl = "https://github.com/example/PocketIon/pull/902"
        val step = CascadeStep(
            cascadeId = "cascade-link-step",
            stepIndex = 0,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = "Fix CI",
            userInputItems = listOf(
                UserInputItem.scope(ContextScopeKind.GITHUB, "PocketIon#902", targetUri = prUrl),
                UserInputItem.text("\nFix CI"),
            ),
        )
        val opened = mutableListOf<String>()

        composeRule.setContent {
            AntigravityTheme(darkTheme = false) {
                UserInputStepView(
                    step = step,
                    onOpenLink = { opened += it },
                )
            }
        }

        val linkText = composeRule.onNodeWithContentDescription("PocketIon#902\nFix CI", useUnmergedTree = true)
            .fetchSemanticsNode()
            .config[SemanticsProperties.Text]
            .single()
        val link = linkText.getLinkAnnotations(0, linkText.length).single().item as LinkAnnotation.Clickable
        link.linkInteractionListener?.onClick(link)
        assertEquals(listOf(prUrl), opened)
    }
}
