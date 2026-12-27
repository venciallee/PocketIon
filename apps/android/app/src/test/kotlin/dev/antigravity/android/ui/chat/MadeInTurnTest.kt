package dev.antigravity.android.ui.chat

import android.os.Looper
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/** A page over an answer that grows opens with its rows, and what comes later doesn't hold up its frames. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MadeInTurnTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var parts by mutableStateOf("one")
    private var conversation by mutableStateOf("first")

    /** What was made, and whether that was on the main thread. */
    private val made = CopyOnWriteArrayList<Pair<String, Boolean>>()

    private fun show() {
        composeRule.setContent {
            Text(
                rememberMadeInTurn(conversation, parts) {
                    made += it to (Looper.myLooper() == Looper.getMainLooper())
                    "rows of $it"
                },
            )
        }
    }

    private fun waitForRows(of: String) = composeRule.waitUntil("no rows of $of", WAIT_MS) {
        composeRule.onAllNodesWithText("rows of $of").fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun `the first one is there at once and the next is made off the main thread`() {
        show()
        composeRule.onNodeWithText("rows of one").assertExists()
        parts = "two"
        waitForRows("two")
        assertEquals(listOf("one" to true, "two" to false), made.toList())
    }

    @Test
    fun `another conversation never shows the rows of the one before`() {
        show()
        composeRule.runOnIdle {
            conversation = "second"
            parts = "other"
        }
        composeRule.onNodeWithText("rows of other").assertExists()
        assertEquals(listOf("one" to true, "other" to true), made.toList())
    }

    private companion object {
        const val WAIT_MS = 5_000L
    }
}
