package dev.antigravity.android

import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.activity.ComponentActivity
import dev.antigravity.android.core.ui.components.PocketIonMarkdownContentView
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The full-screen diagram hands a picture of itself to the system's share sheet. The web page is played by the test. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class MermaidFullScreenShareUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
    private val source = "flowchart LR\n  A[Read the limits] --> B[Take a token] --> C[Answer]"

    @Before
    fun attachProvider() = attachArtifactPreviewProvider()

    @Test
    fun theDiagramIsSharedAsAPictureAndItsSourceIsCopied() {
        openFullScreen()
        composeRule.onNodeWithTag("mermaid-fullscreen-share").assertIsDisplayed()
        composeRule.onAllNodes(hasContentDescription("Copy")).assertCountEquals(0)

        composeRule.onNodeWithText("Code").performClick()
        composeRule.onNodeWithTag("mermaid-fullscreen-share").assertDoesNotExist()
        composeRule.onAllNodes(hasContentDescription("Copy")).assertCountEquals(1)
        composeRule.onNodeWithText(source).assertIsDisplayed()

        composeRule.onNode(hasText("Diagram") and hasClickAction()).performClick()
        val page = webView()
        composeRule.onNodeWithTag("mermaid-fullscreen-share").performClick()
        composeRule.waitForIdle()
        val script = shadowOf(page).lastEvaluatedJavascript
        assertTrue(script, script.contains("toDataURL('image/png')"))

        val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())
        page.send("onPicture", "data:image/png;base64," + Base64.getEncoder().encodeToString(png))
        val chooser = nextActivity()
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("image/png", send.type)
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        @Suppress("DEPRECATION")
        val uri = send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!
        assertEquals("content", uri.scheme)
        assertEquals("Flowchart.png", uri.lastPathSegment)
        // The share sheet reads its preview from the clip data.
        assertEquals(uri, send.clipData?.getItemAt(0)?.uri)
        assertArrayEquals(png, composeRule.activity.contentResolver.openInputStream(uri)!!.use { it.readBytes() })
        composeRule.onNodeWithTag("action-feedback-snackbar").assertDoesNotExist()
    }

    @Test
    fun aPictureThatCannotBeMadeSaysSo() {
        openFullScreen()
        composeRule.onNodeWithTag("mermaid-fullscreen-share").performClick()
        composeRule.waitForIdle()
        webView().send("onPicture", "")
        // The full screen is a window of its own, so it shows the app's toast itself
        composeRule.onNodeWithTag("action-feedback-snackbar").assertIsDisplayed()
        composeRule.onNodeWithText("Couldn’t share the diagram").assertIsDisplayed()
        assertNull(shadowOf(composeRule.activity).nextStartedActivity)

        // Retry asks the page for the picture again
        val page = webView()
        page.evaluateJavascript("void 0", null)
        composeRule.onNodeWithTag("action-feedback-snackbar-action").assertTextContains("Retry").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action-feedback-snackbar").assertDoesNotExist()
        val script = shadowOf(page).lastEvaluatedJavascript
        assertTrue(script, script.contains("toDataURL('image/png')"))
        page.send("onPicture", "")
        composeRule.onNodeWithText("Couldn’t share the diagram").assertIsDisplayed()
    }

    /** On a phone a web view whose height wraps its content lays its page out 0 high, and the diagram's page is cut there. */
    @Test
    fun theDiagramInAReplyAndTheFullScreenOneHaveAPageAsHighAsTheirView() {
        openFullScreen { assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, webView().layoutParams.height) }
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, webView().layoutParams.height)
    }

    private fun openFullScreen(whileInReply: () -> Unit = {}) {
        composeRule.setContent {
            AntigravityTheme(darkTheme = true) {
                AppToastTestHost(coordinator) { PocketIonMarkdownContentView(markdown = "```mermaid\n$source\n```") }
            }
        }
        composeRule.waitForIdle()
        val ready = JSONObject()
            .put("type", "ready")
            .put("naturalWidth", 900.0)
            .put("naturalHeight", 90.0)
            .put("containerHeight", 148.0)
            .put("canScrollX", true)
            .put("svg", "<svg viewBox=\"0 0 900 90\"></svg>")
        webView().send("onEvent", ready.toString())
        composeRule.waitForIdle()
        whileInReply()
        composeRule.onNodeWithTag("mermaid-expand-fullscreen-pill").performClick()
        composeRule.waitForIdle()
    }

    private fun nextActivity(): Intent {
        var started: Intent? = null
        composeRule.waitUntil(5_000) {
            composeRule.waitForIdle()
            started = shadowOf(composeRule.activity).nextStartedActivity
            started != null
        }
        return started!!
    }

    /** The web view in the topmost window. */
    private fun webView(): WebView {
        composeRule.waitForIdle()
        val windows = Class.forName("android.view.WindowManagerGlobal").let { type ->
            val global = type.getMethod("getInstance").invoke(null)
            type.getDeclaredField("mViews").apply { isAccessible = true }.get(global) as List<*>
        }
        val found = windows.asReversed().firstNotNullOfOrNull { (it as View).findWebView() }
        assertNotNull(found)
        return found!!
    }

    private fun View.findWebView(): WebView? = when (this) {
        is WebView -> this
        is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findWebView() }
        else -> null
    }

    private fun WebView.send(method: String, value: String) {
        val bridge = shadowOf(this).getJavascriptInterface("AntigravityMermaidBridge")
        bridge.javaClass.getMethod(method, String::class.java).apply { isAccessible = true }.invoke(bridge, value)
    }
}
