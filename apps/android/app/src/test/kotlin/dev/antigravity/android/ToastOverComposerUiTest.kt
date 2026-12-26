package dev.antigravity.android

import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextReplacement
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.ActionFeedback
import dev.antigravity.shared.model.ActionFeedbackAction
import dev.antigravity.shared.model.ActionFeedbackKind
import dev.antigravity.shared.model.ActionFeedbackTone
import dev.antigravity.shared.model.EsddVerifySceneCase
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A toast never covers the composer, however many lines are in it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class ToastOverComposerUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun boundsOf(tag: String) = composeRule.onNodeWithTag(tag).getUnclippedBoundsInRoot()

    private fun assertStaysFree(scene: EsddVerifySceneCase, composer: String, input: String) {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent { AntigravityAppRoot(coordinator = coordinator, initialVerifyScene = scene) }
        composeRule.waitForIdle()
        val low = boundsOf(composer)

        composeRule.onNodeWithTag(input).performTextReplacement((1..5).joinToString("\n") { "Line $it" })
        composeRule.runOnIdle {
            coordinator.postActionFeedback(
                ActionFeedback(
                    id = "toast",
                    kind = ActionFeedbackKind.PIN,
                    textEn = "Pinned to the top",
                    textZh = "已置顶",
                    action = ActionFeedbackAction("undo", "Undo", "撤销"),
                    tone = ActionFeedbackTone.SUCCESS,
                ),
            )
        }
        composeRule.waitForIdle()

        val high = boundsOf(composer)
        assertTrue("The composer grows with its lines: $low, $high", high.top < low.top)
        val toast = boundsOf("action-feedback-snackbar")
        assertTrue("$toast covers $high", toast.bottom <= high.top)
    }

    @Test
    fun onHome() = assertStaysFree(EsddVerifySceneCase.AGENTS_HOME, composer = "home-composer-card", input = "home-composer-input")

    @Test
    fun inAConversation() =
        assertStaysFree(EsddVerifySceneCase.CHAT_AND_COMPOSER, composer = "chat-composer-shell", input = "composer-text-input")
}
