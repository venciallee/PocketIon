package dev.antigravity.android.ui.chat

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.automations.AutomationLiveHost
import dev.antigravity.android.ui.time.ProvidePageNow
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.ConversationPlace
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Where it runs: the folder and the branch in full, exact in the clipboard, and a computer that is away. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class ChatLocationSheetTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val host = AutomationLiveHost(name = "MacBook Pro")
    private var reconnects = 0

    @After
    fun close() = host.close()

    private fun open(location: ChatLocation, language: AppLanguage = AppLanguage.ENGLISH, fontScale: Float = 1f) {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AntigravityTheme(darkTheme = true, language = language) {
                    ProvidePageNow(clock = { RELAY_HEARD_MS + 2 * HOUR_MS }) {
                        ChatLocationSheet(host.coordinator, location, onReconnect = { reconnects += 1 }, onDismiss = {})
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun assertInFull(tag: String, value: String) {
        composeRule.onNodeWithTag("sheet-list").performScrollToNode(hasTestTag("btn-host-popover-copy-branch"))
        val layouts = mutableListOf<TextLayoutResult>()
        val node = composeRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
        composeRule.runOnIdle { node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) }
        val layout = layouts.single()
        assertFalse("$tag is cut", layout.hasVisualOverflow)
        assertFalse("$tag ends with an ellipsis", layout.isLineEllipsized(layout.lineCount - 1))
        assertEquals(value, layout.layoutInput.text.text.replace(ZERO_WIDTH_SPACE, ""))
    }

    private fun clipboard(): String? = (
        ApplicationProvider.getApplicationContext<Context>().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        ).primaryClip?.getItemAt(0)?.text?.toString()

    @Test
    fun `a long branch and a long path are shown in full`() {
        open(sampleLocation())
        assertInFull("chat-host-popover-branch", LONG_BRANCH)
        assertInFull("chat-host-popover-path", "~/projects/payments/services/ledger-svc")
        composeRule.onNodeWithText("Online · This computer").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-host-popover-reconnect").assertDoesNotExist()
    }

    @Test
    fun `also with text at twice its size`() {
        open(sampleLocation(), fontScale = 2f)
        assertInFull("chat-host-popover-branch", LONG_BRANCH)
    }

    @Test
    fun `a tap copies exactly the branch, then exactly the path, and the row says so`() {
        open(sampleLocation())
        composeRule.onNodeWithTag("btn-host-popover-copy-branch").performClick()
        composeRule.onNodeWithTag("btn-host-popover-copy-branch").assertTextContains("Branch copied")
        assertEquals(LONG_BRANCH, clipboard())

        composeRule.onNodeWithTag("btn-host-popover-copy-path").performClick()
        composeRule.onNodeWithTag("btn-host-popover-copy-path").assertTextContains("Path copied")
        assertEquals("the home folder is only short on the screen", LONG_PATH, clipboard())
    }

    @Test
    fun `a computer that is away says since when, and can be reconnected`() {
        open(sampleLocation(ConversationPlace.State.OFFLINE, computerId = AutomationLiveHost.HOST_UUID))
        val computer = composeRule.onNodeWithText("Offline · Last seen 2h ago").assertIsDisplayed().getUnclippedBoundsInRoot()
        val reconnect = composeRule.onNodeWithTag("btn-host-popover-reconnect").getUnclippedBoundsInRoot()
        val path = composeRule.onNodeWithTag("btn-host-popover-copy-path").getUnclippedBoundsInRoot()
        assertTrue("under the computer it is about", reconnect.top >= computer.top && reconnect.bottom <= path.top + 1.dp)
        composeRule.onNodeWithTag("btn-host-popover-reconnect").performClick()
        assertEquals(1, reconnects)
    }

    @Test
    fun `a time nobody knows is left out`() {
        open(sampleLocation(ConversationPlace.State.OFFLINE, computerId = "some-other-computer"))
        composeRule.onNodeWithText("Offline").assertIsDisplayed()
    }

    @Test
    fun `without a project there is nothing to copy`() {
        open(sampleLocation(path = "").copy(project = "", branch = ""))
        assertTrue(composeRule.onAllNodesWithTag("btn-host-popover-copy-path").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("btn-host-popover-copy-branch").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `it speaks Chinese`() {
        open(sampleLocation(ConversationPlace.State.OFFLINE, computerId = AutomationLiveHost.HOST_UUID), AppLanguage.ZH_HANS)
        composeRule.onNodeWithText("运行位置").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-host-popover-copy-branch").performClick()
        composeRule.onNodeWithTag("btn-host-popover-copy-branch").assertTextContains("分支", substring = true)
        assertEquals(LONG_BRANCH, clipboard())
    }

    private companion object {
        /** When the stand-in relay last heard from its computer. */
        const val RELAY_HEARD_MS = 1_740_000_000_000L
        const val HOUR_MS = 3_600_000L
        const val ZERO_WIDTH_SPACE = "\u200B"
    }
}
