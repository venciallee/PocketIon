package dev.antigravity.android

import android.os.ParcelFileDescriptor
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.keepsItsDrags
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Google sign-in is a web page in a sheet. Only a device has the engine that scrolls one; the page here is our own. */
@RunWith(AndroidJUnit4::class)
class WebPageInSheetEmulatorE2eTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var closed by mutableIntStateOf(0)

    private fun open(prepare: WebView.() -> Unit): WebView {
        lateinit var page: WebView
        composeRule.setContent {
            AntigravityTheme(darkTheme = false) {
                if (closed == 0) {
                    PocketIonModalSheet(
                        title = "A page",
                        onDismiss = { closed += 1 },
                        sheetModifier = Modifier.fillMaxHeight(0.95f),
                    ) {
                        AndroidView(
                            factory = { context ->
                                WebView(context).apply {
                                    prepare()
                                    loadDataWithBaseURL(null, LONG_PAGE, "text/html", "utf-8", null)
                                    page = this
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(480.dp),
                        )
                    }
                }
            }
        }
        composeRule.waitUntil(WAIT_MS) { onPage { page.contentHeight > page.height / page.resources.displayMetrics.density } }
        return page
    }

    private fun <T> onPage(read: () -> T): T = composeRule.runOnUiThread(read)

    private fun WebView.top(): Int = onPage { IntArray(2).also(::getLocationOnScreen)[1] }

    /** A real finger, from the system: [from] and [to] are parts of the page's height. */
    private fun WebView.drag(from: Float, to: Float) {
        val (x, startY, endY) = onPage {
            val place = IntArray(2).also(::getLocationOnScreen)
            Triple(place[0] + width / 2, place[1] + (height * from).toInt(), place[1] + (height * to).toInt())
        }
        InstrumentationRegistry.getInstrumentation().uiAutomation
            .executeShellCommand("input swipe $x $startY $x $endY 300").use { output ->
                // Reads to the end, which is when the finger is up.
                ParcelFileDescriptor.AutoCloseInputStream(output).readBytes()
            }
        composeRule.waitForIdle()
    }

    @Test
    fun aWebPageInASheetScrollsBothWaysAndTheSheetStays() {
        val page = open { keepsItsDrags() }
        val top = page.top()

        page.drag(from = 0.8f, to = 0.2f)
        composeRule.waitUntil(WAIT_MS) { onPage { page.scrollY > 0 } }
        repeat(3) { page.drag(from = 0.2f, to = 0.9f) }
        composeRule.waitUntil(WAIT_MS) { onPage { page.scrollY == 0 } }
        page.drag(from = 0.1f, to = 0.95f)

        assertEquals("a drag on the page closed the sheet", 0, closed)
        assertEquals("a drag on the page moved the sheet", top, page.top())
    }

    @Test
    fun withoutThatADragOnThePageClosesTheSheet() {
        val page = open {}
        page.drag(from = 0.1f, to = 0.95f)
        composeRule.waitUntil(WAIT_MS) { closed == 1 }
    }

    private companion object {
        const val WAIT_MS = 10_000L
        val LONG_PAGE = (1..80).joinToString("", "<html><body>", "</body></html>") { "<p>Line $it</p>" }
    }
}
