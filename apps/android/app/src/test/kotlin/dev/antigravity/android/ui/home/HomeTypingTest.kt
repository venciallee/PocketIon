package dev.antigravity.android.ui.home

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The page keeps what is typed on Home and stores it after a pause. No letter may be lost on the way. */
@OptIn(InternalComposeTracingApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class HomeTypingTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
    private var isHomeOpen by mutableStateOf(true)
    private var isCounting = false
    private val composed = mutableListOf<String>()

    private val stored get() = coordinator.chatState.value.homeDraftInputText

    private val shown
        get() = composeRule.onNodeWithTag(INPUT).fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text

    /** Home with the cursor in its box, and a clock that only the test turns. */
    private fun openHome() {
        composeRule.setContent {
            AntigravityTheme {
                if (isHomeOpen) AgentsHomeScreen(coordinator = coordinator, onOpenSidebar = {}, onOpenConversation = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(INPUT).performClick()
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
    }

    private fun type(text: String) {
        composeRule.onNodeWithTag(INPUT).performTextReplacement(text)
        forward(ms = 32)
    }

    /** While the clock is held nobody else hands a change on to the composition. */
    private fun forward(ms: Long) {
        composeRule.runOnUiThread { Snapshot.sendApplyNotifications() }
        composeRule.mainClock.advanceTimeBy(ms)
    }

    @After
    fun stopCounting() {
        isCounting = false
    }

    @Test
    fun `a letter is not stored before the pause after it`() {
        openHome()
        listOf("R", "Re", "Ret").forEach { typed ->
            type(typed)
            forward(ms = 100)
            assertEquals(typed, shown)
            assertEquals("stored while typing", "", stored)
        }
        forward(ms = 200)
        assertEquals("Ret", stored)
        assertEquals("Ret", shown)
    }

    @Test
    fun `an emptied box is stored at once`() {
        openHome()
        type("Retry budget")
        forward(ms = 300)
        assertEquals("Retry budget", stored)
        type("")
        assertEquals("", stored)
    }

    @Test
    fun `the last letters are stored when Home goes away`() {
        openHome()
        type("Retry budget")
        assertEquals("", stored)
        composeRule.runOnUiThread { isHomeOpen = false }
        forward(ms = 32)
        assertEquals("Retry budget", stored)
    }

    @Test
    fun `the last letters are stored when the app goes to the background`() {
        openHome()
        type("Retry budget")
        assertEquals("", stored)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        assertEquals("Retry budget", stored)
    }

    @Test
    fun `Send right after the last letter sends all of it`() {
        openHome()
        type("Explain the retry budget")
        assertEquals("", stored)
        composeRule.onNodeWithTag("btn-home-send").performClick()
        forward(ms = 300)
        composeRule.waitUntil("the message was not sent", 5_000) {
            coordinator.chatState.value.steps.any { it.userInput == "Explain the retry budget" }
        }
        assertEquals("it came back after it was sent", "", stored)
        assertEquals("", shown)
    }

    @Test
    fun `text from elsewhere takes the place of what is there`() {
        openHome()
        type("Retry budget")
        composeRule.runOnUiThread { coordinator.chatStore.setHomeDraftInputText("Shared from the browser") }
        forward(ms = 300)
        assertEquals("Shared from the browser", shown)
        assertEquals("Shared from the browser", stored)
    }

    @Test
    fun `a letter composes the input box again and not the whole page`() {
        Composer.setTracer(
            object : CompositionTracer {
                override fun isTraceInProgress(): Boolean = isCounting
                override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                    composed += info
                }
                override fun traceEventEnd() = Unit
            },
        )
        fun timesOfHome() = composed.count { it.startsWith("dev.antigravity.android.ui.home.AgentsHomeScreen (") }
        isCounting = true
        openHome()
        assertTrue("Home has another name in the trace", timesOfHome() > 0)
        type("Retry")
        forward(ms = 1_000)

        composed.clear()
        type("Retry b")
        forward(ms = 1_000)
        isCounting = false
        assertTrue("nothing was composed at all", composed.isNotEmpty())
        assertEquals("Home was composed again", 0, timesOfHome())
    }

    private companion object {
        const val INPUT = "home-composer-input"
    }
}
