package dev.antigravity.android

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.antigravity.android.core.ui.components.LocalPocketIonToast
import dev.antigravity.android.core.ui.components.PocketIonModalDialog
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonToast
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.UeSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** How long the app's one toast stays, and what makes it stay longer. The app keeps its time on the test's clock. */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class AppToastUiTest {
    private val clock = UnconfinedTestDispatcher()

    @get:Rule
    val composeRule = createComposeRule(effectContext = clock)

    private val coordinator = AntigravityCoreCoordinator(
        scope = CoroutineScope(SupervisorJob() + clock),
        autoPreloadConversations = false,
        enableForegroundHeartbeatLoop = false,
        enablePostConnectHydration = false,
    )
    private lateinit var toast: PocketIonToast
    private var isSheetOpen by mutableStateOf(false)
    private var isAlertOpen by mutableStateOf(false)

    private fun show(
        language: AppLanguage = AppLanguage.ENGLISH,
        setContent: (@Composable () -> Unit) -> Unit = composeRule::setContent,
    ) {
        setContent {
            AntigravityTheme(language = language) {
                AppToastTestHost(coordinator) {
                    toast = LocalPocketIonToast.current
                    Box(Modifier.fillMaxSize())
                    if (isSheetOpen) {
                        PocketIonModalSheet(
                            kind = SheetKind.Short,
                            header = SheetHeader.Title("Sheet"),
                            onDismiss = { isSheetOpen = false },
                        ) {
                            section { item { Text("Row") } }
                        }
                    }
                    if (isAlertOpen) PocketIonModalDialog(title = "Alert", onDismiss = {}, actions = {}) { Text("Body") }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun turnScreenReaderOn() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context.getSystemService(AccessibilityManager::class.java)).setTouchExplorationEnabled(true)
    }

    private fun showWithButton(onAction: () -> Unit = {}) {
        composeRule.runOnIdle { toast.showFailed(whatEn = "share this table", whatZh = "分享这个表格", onRetry = onAction) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TOAST).assertIsDisplayed()
    }

    private fun showPlain() {
        composeRule.runOnIdle { toast.showCopied() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TOAST).assertIsDisplayed()
    }

    private fun letPass(millis: Long) {
        composeRule.mainClock.advanceTimeBy(millis)
        composeRule.waitForIdle()
    }

    @Test
    fun `without a button it goes after two seconds, with one after three`() {
        show()
        showPlain()
        letPass(UeSpec.Toast.PLAIN - 500)
        composeRule.onNodeWithTag(TOAST).assertIsDisplayed()
        letPass(1_000)
        composeRule.onNodeWithTag(TOAST).assertDoesNotExist()

        showWithButton()
        letPass(UeSpec.Toast.WITH_ACTION - 500)
        composeRule.onNodeWithTag(TOAST).assertIsDisplayed()
        letPass(1_000)
        composeRule.onNodeWithTag(TOAST).assertDoesNotExist()
    }

    @Test
    fun `with TalkBack on a toast with a button waits for Close, one without still goes`() {
        turnScreenReaderOn()
        show()
        showWithButton()
        letPass(10_000)
        composeRule.onNodeWithTag(TOAST).assertIsDisplayed()
        composeRule.onNode(hasTestTag(CLOSE) and hasContentDescription("Close"))
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TOAST).assertDoesNotExist()

        showPlain()
        composeRule.onNodeWithTag(CLOSE).assertDoesNotExist()
        letPass(UeSpec.Toast.PLAIN + 500)
        composeRule.onNodeWithTag(TOAST).assertDoesNotExist()
    }

    @Test
    fun `without TalkBack there is no Close, and a swipe to the side closes it`() {
        show()
        showWithButton()
        composeRule.onNodeWithTag(CLOSE).assertDoesNotExist()
        composeRule.onNodeWithTag(TOAST).performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TOAST).assertDoesNotExist()
    }

    @Test
    fun `Retry does it again and the toast is gone`() {
        show()
        var tries = 0
        composeRule.runOnIdle {
            toast.attempt(whatEn = "share this table", whatZh = "分享这个表格") {
                tries += 1
                tries > 1
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Couldn’t share this table").assertIsDisplayed()
        composeRule.onNodeWithTag(ACTION).assertTextContains("Retry").performClick()
        composeRule.waitForIdle()
        assertEquals(2, tries)
        composeRule.onNodeWithTag(TOAST).assertDoesNotExist()
    }

    @Test
    fun `Retry still does it again after the phone was turned`() {
        val phone = StateRestorationTester(composeRule)
        show(setContent = phone::setContent)
        var tries = 0
        composeRule.runOnIdle {
            toast.attempt(whatEn = "share this table", whatZh = "分享这个表格") {
                tries += 1
                tries > 1
            }
        }
        composeRule.waitForIdle()
        phone.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithTag(ACTION).performClick()
        composeRule.waitForIdle()
        assertEquals(2, tries)
        composeRule.onNodeWithTag(TOAST).assertDoesNotExist()
    }

    @Test
    fun `it speaks Chinese`() {
        show(AppLanguage.ZH_HANS)
        showWithButton()
        composeRule.onNodeWithText("无法分享这个表格").assertIsDisplayed()
        composeRule.onNodeWithTag(ACTION).assertTextContains("重试")
    }

    @Test
    fun `a sheet covers it, and afterwards it has its whole time again`() {
        show()
        showWithButton()
        letPass(2_000)
        composeRule.runOnIdle { isSheetOpen = true }
        composeRule.waitForIdle()
        letPass(10_000)
        composeRule.onNodeWithTag(TOAST).assertDoesNotExist()

        composeRule.runOnIdle { isSheetOpen = false }
        composeRule.waitForIdle()
        letPass(2_000)
        composeRule.onNodeWithTag(TOAST).assertIsDisplayed()
        letPass(2_000)
        composeRule.onNodeWithTag(TOAST).assertDoesNotExist()
    }

    @Test
    fun `an alert does not hold it`() {
        show()
        showWithButton()
        composeRule.runOnIdle { isAlertOpen = true }
        letPass(UeSpec.Toast.WITH_ACTION + 500)
        composeRule.onNodeWithTag(TOAST).assertDoesNotExist()
    }

    private companion object {
        const val TOAST = "action-feedback-snackbar"
        const val ACTION = "action-feedback-snackbar-action"
        const val CLOSE = "action-feedback-snackbar-close"
    }
}
