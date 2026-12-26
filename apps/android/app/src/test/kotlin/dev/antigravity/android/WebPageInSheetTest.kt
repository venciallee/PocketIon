package dev.antigravity.android

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.webkit.WebView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.descendants
import androidx.test.espresso.Espresso
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.keepsItsDrags
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.pairing.CloudRelaySignInScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A web page in a sheet scrolls by itself: the sheet must not take its drags (Google sign-in). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class WebPageInSheetTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var closed by mutableIntStateOf(0)

    /** Takes every touch, as a web page does. Robolectric's WebView takes none. */
    private class Page(context: Context) : View(context) {
        var moves = 0
        var lost = 0

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_MOVE) moves += 1
            if (event.actionMasked == MotionEvent.ACTION_CANCEL) lost += 1
            return true
        }
    }

    private fun open(sheet: @Composable (onDismiss: () -> Unit) -> Unit) {
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) { if (closed == 0) sheet { closed += 1 } }
        }
        composeRule.waitForIdle()
    }

    private fun openPage(prepare: View.() -> Unit): Page {
        lateinit var page: Page
        open { onDismiss ->
            PocketIonModalSheet(title = "A page", onDismiss = onDismiss) {
                AndroidView(
                    factory = { context -> Page(context).apply(prepare).also { page = it } },
                    modifier = Modifier.testTag("page").fillMaxWidth().height(480.dp),
                )
            }
        }
        return page
    }

    private fun dragPage() {
        composeRule.onNodeWithTag("page")
            .performTouchInput { swipe(center, center + Offset(0f, 400.dp.toPx()), durationMillis = 200) }
        composeRule.waitForIdle()
    }

    @Test
    fun `the page has every drag, not only the first`() {
        var touches = 0
        val page = openPage { keepsItsDrags(onTouch = { touches += 1 }) }
        repeat(2) { dragPage() }
        assertEquals("a drag on the page closed the sheet", 0, closed)
        assertEquals("the sheet took a drag from the page", 0, page.lost)
        assertEquals(2, touches)
        assertTrue("the page never moved", page.moves > 2)
    }

    @Test
    fun `without that the sheet takes them`() {
        openPage {}
        dragPage()
        assertEquals(1, closed)
    }

    private fun signInPage(): WebView = WindowInspector.getGlobalWindowViews()
        .firstNotNullOf { window -> (window as? ViewGroup)?.descendants?.filterIsInstance<WebView>()?.firstOrNull() }

    /** Without an engine a WebView has no size here, so a tap on the screen can't hit it. */
    private fun touch(page: WebView) {
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 0f, 0f, 0)
        page.dispatchTouchEvent(down)
        down.recycle()
    }

    private fun swipeTheHeader() {
        composeRule.onNodeWithText("Sign in with Google")
            .performTouchInput { swipe(center, center + Offset(0f, 700.dp.toPx()), durationMillis = 200) }
        composeRule.waitForIdle()
    }

    @Test
    fun `a sign-in somebody has begun closes only with its button or Back`() {
        open { onDismiss -> CloudRelaySignInScreen(onAuthenticated = {}, onCancel = onDismiss) }
        composeRule.runOnIdle { touch(signInPage()) }
        composeRule.waitForIdle()
        swipeTheHeader()
        assertEquals("a swipe threw the sign-in away", 0, closed)

        Espresso.pressBack()
        composeRule.waitForIdle()
        assertEquals(1, closed)
    }

    @Test
    fun `a sign-in nobody has touched closes with a swipe`() {
        open { onDismiss -> CloudRelaySignInScreen(onAuthenticated = {}, onCancel = onDismiss) }
        swipeTheHeader()
        assertEquals(1, closed)
    }
}
