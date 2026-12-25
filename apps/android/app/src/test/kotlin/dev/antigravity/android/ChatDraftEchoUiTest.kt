package dev.antigravity.android

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextReplacement
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.EsddVerifySceneCase
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The draft of a conversation goes to the store a little after the keys. When it comes back from there, it must not
 * undo what was typed or deleted since. A new draft from elsewhere still goes into the input box.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class ChatDraftEchoUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val input get() = composeRule.onNodeWithTag("composer-text-input")

    private fun shownText(): String? =
        input.fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text

    @Test
    fun `a key pressed just after the draft was stored is kept`() {
        val coordinator = openChat()
        composeRule.mainClock.autoAdvance = false
        val kept = listOf("Retry budg" to "Retry budge", "Retry" to "Retr", "R" to "").flatMap { (stored, next) ->
            (0..4).map { framesBetween ->
                input.performTextReplacement(stored)
                repeat(framesBetween) { composeRule.mainClock.advanceTimeByFrame() }
                input.performTextReplacement(next)
                composeRule.mainClock.advanceTimeBy(1_000)
                composeRule.waitForIdle()
                Triple(next, shownText(), coordinator.chatState.value.draftInputText)
            }
        }
        assertEquals(kept.map { (next) -> Triple(next, next, next) }, kept)
    }

    @Test
    fun `a draft from elsewhere goes into the input box, also the same one again`() {
        val coordinator = openChat()
        input.performTextReplacement("Retry budget")
        composeRule.waitForIdle()
        listOf("", "Retry budget", "Another draft").forEach { draft ->
            composeRule.runOnIdle { coordinator.chatStore.setDraftInputText(draft) }
            composeRule.waitForIdle()
            assertEquals(draft, shownText())
            assertEquals(draft, coordinator.chatState.value.draftInputText)
        }
    }

    private fun openChat(): AntigravityCoreCoordinator {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(coordinator = coordinator, initialVerifyScene = EsddVerifySceneCase.CHAT_AND_COMPOSER)
        }
        composeRule.waitForIdle()
        return coordinator
    }
}
