package dev.antigravity.android

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.automations.AutomationEditScreen
import dev.antigravity.android.ui.automations.AutomationNewScreen
import dev.antigravity.android.ui.chat.SideQuestionBottomSheet
import dev.antigravity.android.ui.feedback.FeedbackIssueSheet
import dev.antigravity.android.ui.pairing.RemoteControlQrScannerDialog
import dev.antigravity.android.ui.projects.CreateProjectScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.FeedbackEnvironmentSnapshot
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

internal class OldForm(
    val title: String,
    val field: String,
    val content: @Composable (coordinator: AntigravityCoreCoordinator, onDismiss: () -> Unit) -> Unit,
)

/** The forms that wait for their new sheet (21 to 23). A swipe must not throw away what somebody wrote. */
internal val oldForms: Map<String, OldForm> = mapOf(
    "new-automation" to OldForm("New Automation", "input-new-automation-prompt") { coordinator, onDismiss ->
        AutomationNewScreen(coordinator = coordinator, onDismiss = onDismiss, onCreated = {})
    },
    "edit-automation" to OldForm("Edit Automation", "input-edit-automation-prompt") { coordinator, onDismiss ->
        AutomationEditScreen(coordinator = coordinator, onDismiss = onDismiss)
    },
    "new-project" to OldForm("New project", "input-project-name") { coordinator, onDismiss ->
        CreateProjectScreen(coordinator = coordinator, onDismiss = onDismiss)
    },
    "feedback" to OldForm("Report on GitHub", "input-feedback-details") { _, onDismiss ->
        FeedbackIssueSheet(
            environment = FeedbackEnvironmentSnapshot(
                deviceModel = "Pixel 9",
                osVersion = "Android 15",
                appVersion = "1.0",
                appBuild = "1",
            ),
            initialTitle = "The list stays empty",
            onDismiss = onDismiss,
        )
    },
    "side-question" to OldForm("Side question", "input-side-question") { coordinator, onDismiss ->
        SideQuestionBottomSheet(coordinator = coordinator, onDismiss = onDismiss)
    },
    "pairing-link" to OldForm("Pair via QR Code", "input-remote-control-link") { _, onDismiss ->
        RemoteControlQrScannerDialog(onSubmitLink = {}, onDismiss = onDismiss)
    },
)

@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class OldFormSheetsTest(private val name: String) {

    @get:Rule
    val composeRule = createComposeRule()

    private val form = oldForms.getValue(name)
    private var closed by mutableIntStateOf(0)

    private fun open() {
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                val coordinator = remember { AntigravityCoreCoordinator.createEsddVerificationCoordinator() }
                if (closed == 0) form.content(coordinator) { closed += 1 }
            }
        }
        composeRule.waitForIdle()
    }

    private fun swipeDown() {
        composeRule.onAllNodesWithText(form.title, useUnmergedTree = true).onFirst()
            .performTouchInput { swipe(center, center + Offset(0f, 700.dp.toPx()), durationMillis = 200) }
        composeRule.waitForIdle()
    }

    @Test
    fun `a swipe keeps what was typed, and Back closes`() {
        open()
        composeRule.onNodeWithTag(form.field).performTextInput(TYPED)
        composeRule.waitForIdle()
        swipeDown()
        assertEquals("$name: a swipe threw away what was typed", 0, closed)
        composeRule.onNodeWithTag(form.field).assertTextContains(TYPED, substring = true)

        Espresso.pressBack()
        composeRule.waitForIdle()
        assertEquals("$name: Back should close it", 1, closed)
    }

    @Test
    fun `with nothing typed a swipe closes it`() {
        open()
        swipeDown()
        assertEquals(name, 1, closed)
    }

    companion object {
        private const val TYPED = "rounding"

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun forms(): List<Array<Any>> = oldForms.keys.map { arrayOf(it) }
    }
}
