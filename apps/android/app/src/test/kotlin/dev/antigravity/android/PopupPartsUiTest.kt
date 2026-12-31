package dev.antigravity.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import dev.antigravity.android.core.ui.components.PocketIonBannerTone
import dev.antigravity.android.core.ui.components.PocketIonConfirmDialog
import dev.antigravity.android.core.ui.components.PocketIonFrameCopyButton
import dev.antigravity.android.core.ui.components.PocketIonFullScreenFrame
import dev.antigravity.android.core.ui.components.PocketIonStatusBanner
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.shared.model.AlertWords
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.UeSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The parts every popup is made of: the alert, the banner and the full screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class PopupPartsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun show(language: AppLanguage = AppLanguage.ENGLISH, content: @Composable () -> Unit) {
        composeRule.setContent { AntigravityTheme(language = language, content = content) }
        composeRule.waitForIdle()
    }

    private fun boundsOf(tag: String) = composeRule.onNodeWithTag(tag).getUnclippedBoundsInRoot()

    // region Alert

    private var confirmed = 0
    private var dismissed = 0

    private fun showAlert(
        words: AlertWords = AlertWords.deleteConversation(AppLanguage.ENGLISH),
        isLoading: Boolean = false,
    ) = show {
        PocketIonConfirmDialog(
            words = words,
            onConfirm = { confirmed += 1 },
            onDismiss = { dismissed += 1 },
            isConfirmLoading = isLoading,
            dialogTestTag = "alert",
            confirmTestTag = "alert-confirm",
            cancelTestTag = "alert-cancel",
        )
    }

    @Test
    fun `an alert is a window of 312 with its two buttons side by side, Cancel first`() {
        showAlert()
        composeRule.onNode(isDialog()).assertExists()
        val alert = boundsOf("alert")
        assertEquals(312f, (alert.right - alert.left).value, 0.6f)
        val cancel = boundsOf("alert-cancel")
        val confirm = boundsOf("alert-confirm")
        assertEquals(cancel.top.value, confirm.top.value, 0.6f)
        assertTrue("Cancel stands before the verb", cancel.right <= confirm.left)
        listOf("alert-cancel", "alert-confirm").forEach { composeRule.onNodeWithTag(it).assertHeightIsAtLeast(48.dp) }
    }

    @Test
    fun `at 200 percent buttons that do not fit stack, the verb above Cancel`() {
        RuntimeEnvironment.setFontScale(2f)
        val words = AlertWords.deleteConversation(AppLanguage.ENGLISH)
        showAlert(words.copy(action = "Delete everywhere"))
        val cancel = boundsOf("alert-cancel")
        val confirm = boundsOf("alert-confirm")
        assertTrue("The verb stands above Cancel: $confirm, $cancel", confirm.bottom <= cancel.top)
        composeRule.onNodeWithTag("alert-cancel").assertIsDisplayed()
        composeRule.onNodeWithTag("alert-confirm").assertIsDisplayed()
    }

    @Test
    fun `while it is being done the verb is a ring that takes no second tap`() {
        showAlert(isLoading = true)
        composeRule.onNodeWithTag("alert-confirm")
            .assertIsDisplayed()
            .assertIsNotEnabled()
            .assertTextEquals("Delete")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Working"))
            .performTouchInput { down(center); up() }
        assertEquals(0, confirmed)
    }

    @Test
    fun `Back is Cancel`() {
        showAlert()
        Espresso.pressBack()
        composeRule.waitForIdle()
        assertEquals(1, dismissed)
        assertEquals(0, confirmed)
    }

    // endregion

    // region Banner

    private var actions = 0
    private var opened = 0

    private fun showBanner(
        isWorking: Boolean = false,
        onDismiss: (() -> Unit)? = null,
        onOpen: (() -> Unit)? = null,
    ) = show {
        PocketIonStatusBanner(
            title = "Update Antigravity on your computer",
            subtitle = "This version can’t read your conversations.",
            tone = PocketIonBannerTone.WARNING,
            actionText = "How to update",
            actionTestTag = "banner-action",
            onActionClick = { actions += 1 },
            isActionWorking = isWorking,
            onDismiss = onDismiss,
            dismissTestTag = "banner-close",
            onOpen = onOpen,
            openTestTag = "banner-words",
            modifier = Modifier.padding(horizontal = 16.dp).testTag("banner"),
        )
    }

    @Test
    fun `a banner says its text as one, and its button stands next to it`() {
        showBanner()
        composeRule.onNode(
            hasText("Update Antigravity on your computer") and hasText("This version can’t read your conversations."),
        ).assertIsDisplayed()
        val button = boundsOf("banner-action")
        assertEquals(40f, (button.bottom - button.top).value, 0.6f)
        composeRule.onNodeWithTag("banner-close").assertDoesNotExist()
        composeRule.onNodeWithTag("banner-action").performClick()
        assertEquals(1, actions)
    }

    @Test
    fun `from 150 percent the button stands below the text`() {
        RuntimeEnvironment.setFontScale(1.5f)
        showBanner()
        val text = composeRule.onNode(hasText("Update Antigravity on your computer")).getUnclippedBoundsInRoot()
        assertTrue(boundsOf("banner-action").top >= text.bottom)
    }

    @Test
    fun `its cross is 48 to touch and says Close`() {
        var isOpen by mutableStateOf(true)
        showBanner(onDismiss = { isOpen = false })
        composeRule.onNode(hasTestTag("banner-close") and hasContentDescription("Close"))
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(false, isOpen)
    }

    @Test
    fun `a button at work takes no second tap`() {
        showBanner(isWorking = true)
        composeRule.onNodeWithTag("banner-action").performTouchInput { down(center); up() }
        assertEquals(0, actions)
    }

    @Test
    fun `where there is more to see its words are a button of their own`() {
        showBanner(onOpen = { opened += 1 })
        composeRule.onNodeWithTag("banner-words")
            .assert(hasText("Update Antigravity on your computer"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .performClick()
        assertEquals(1, opened)
        assertEquals(0, actions)
    }

    @Test
    fun `where there is not a tap on its words does nothing`() {
        showBanner()
        composeRule.onNodeWithTag("banner-words").assert(hasClickAction().not())
    }

    // endregion

    // region Full screen

    private var closes = 0
    private var shares = 0

    private fun showFrame(
        language: AppLanguage = AppLanguage.ENGLISH,
        page: @Composable (PaddingValues) -> Unit = { bars -> Box(Modifier.fillMaxSize().padding(bars)) { Text("The page") } },
    ) = show(language) {
        PocketIonFullScreenFrame(
            title = "limits.csv",
            subtitle = "4 columns, 12 rows",
            onClose = { closes += 1 },
            closeTag = "frame-close",
            titleTag = "frame-title",
            containerTag = "frame",
            onShare = { shares += 1 },
            shareTag = "frame-share",
            content = page,
        )
    }

    private fun swipeOn(tag: String, startY: Float, endY: Float) {
        composeRule.onNodeWithTag(tag).performTouchInput { swipeDown(startY = startY, endY = endY) }
        composeRule.waitForIdle()
    }

    @Test
    fun `the frame has Close on the left, its title as a heading, and Share on the right`() {
        showFrame()
        composeRule.onNodeWithTag("frame-title")
            .assert(hasText("limits.csv"))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        composeRule.onNodeWithText("4 columns, 12 rows").assertIsDisplayed()
        composeRule.onNodeWithText("The page").assertIsDisplayed()
        val close = composeRule.onNode(hasTestTag("frame-close") and hasContentDescription("Close"))
        val share = composeRule.onNode(hasTestTag("frame-share") and hasContentDescription("Share"))
        listOf(close, share).forEach { it.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp) }
        assertTrue(boundsOf("frame-close").right <= boundsOf("frame-title").left)
        assertTrue(boundsOf("frame-title").right <= boundsOf("frame-share").left)
        val frame = boundsOf("frame")
        val title = boundsOf("frame-title")
        val frameCenter = (frame.left + frame.right) / 2
        assertEquals(frameCenter.value, ((title.left + title.right) / 2).value, 0.6f)

        share.performClick()
        close.performClick()
        // It shrinks back first.
        composeRule.waitForIdle()
        assertEquals(1, shares)
        assertEquals(1, closes)
    }

    @Test
    fun `the frame keeps a long title and subtitle centered when no trailing action is shown`() {
        show {
            PocketIonFullScreenFrame(
                title = "ChatCloudOfflineStateTest.kt",
                subtitle = "Kotlin · workstation-local-development-server",
                onClose = { closes += 1 },
                closeTag = "frame-close",
                titleTag = "frame-title",
                containerTag = "frame",
                content = { bars -> Box(Modifier.fillMaxSize().padding(bars)) { Text("Loading") } },
            )
        }
        val frame = boundsOf("frame")
        val close = boundsOf("frame-close")
        val title = boundsOf("frame-title")
        val subtitle = composeRule.onNodeWithText("Kotlin · workstation-local-development-server").getUnclippedBoundsInRoot()
        val frameCenter = (frame.left + frame.right) / 2
        assertEquals(frameCenter.value, ((title.left + title.right) / 2).value, 0.6f)
        assertEquals(frameCenter.value, ((subtitle.left + subtitle.right) / 2).value, 0.6f)
        assertTrue(title.left >= close.right)
        assertTrue(subtitle.left >= close.right)
    }

    @Test
    fun `Back closes the frame`() {
        showFrame()
        Espresso.pressBack()
        composeRule.waitForIdle()
        assertEquals(1, closes)
    }

    @Test
    fun `a page that moves on its own is only closed by its bar`() {
        showFrame()
        composeRule.onNodeWithText("The page").performTouchInput { swipeDown(startY = centerY, endY = centerY + 900f) }
        composeRule.waitForIdle()
        assertEquals(0, closes)
        swipeOn("frame-title", startY = 0f, endY = 900f)
        assertEquals(1, closes)
    }

    @Test
    fun `a page that scrolls is closed by a pull from its top, not by scrolling back to it`() {
        showFrame { bars ->
            Column(Modifier.fillMaxSize().testTag("page").verticalScroll(rememberScrollState()).padding(bars)) {
                repeat(80) { Text("Line $it") }
            }
        }
        composeRule.onNodeWithTag("page").performTouchInput { swipeUp(startY = 900f, endY = 700f) }
        composeRule.waitForIdle()
        swipeOn("page", startY = 300f, endY = 1_500f)
        assertEquals(0, closes)

        composeRule.onNodeWithText("Line 0").performScrollTo()
        swipeOn("page", startY = 300f, endY = 340f)
        assertEquals("A little is not meant", 0, closes)
        swipeOn("page", startY = 300f, endY = 1_200f)
        assertEquals(1, closes)
    }

    @Test
    fun `its Copy is a tick for as long as a toast`() {
        var copied = 0
        show { PocketIonFrameCopyButton(onCopy = { copied += 1 }) }
        composeRule.onNodeWithContentDescription("Copy").performClick()
        composeRule.waitForIdle()
        assertEquals(1, copied)
        composeRule.onNodeWithContentDescription("Copied").assertIsDisplayed()
        composeRule.mainClock.advanceTimeBy(UeSpec.Toast.PLAIN + 500)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Copy").assertIsDisplayed()
    }

    @Test
    fun `at 200 percent the buttons of the frame stay 48`() {
        RuntimeEnvironment.setFontScale(2f)
        showFrame(AppLanguage.ZH_HANS)
        listOf("frame-close" to "关闭", "frame-share" to "分享").forEach { (tag, label) ->
            val button = composeRule.onNode(hasTestTag(tag) and hasContentDescription(label)).getUnclippedBoundsInRoot()
            assertEquals(48f, (button.right - button.left).value, 0.6f)
            assertEquals(48f, (button.bottom - button.top).value, 0.6f)
        }
    }

    // endregion
}
