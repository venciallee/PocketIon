package dev.antigravity.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.components.PocketIonMarkdownContentView
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Code in a sentence that goes on on the next line: its grey ground starts on the text margin there too. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class ReplyCodeOverTwoLinesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var view: View

    /**
     * Where each line of code that starts on the margin has its first letter, from the margin, in dp. Fails when something is
     * drawn left of the margin. Every word starts with the same letter, so the numbers can be compared.
     */
    private fun insetsOnTheMargin(code: String, before: String = ""): List<Float> {
        composeRule.setContent {
            view = LocalView.current
            AntigravityTheme(darkTheme = true) {
                Box(Modifier.fillMaxSize().background(Color.Black).padding(40.dp)) {
                    PocketIonMarkdownContentView(markdown = "$before`$code`", modifier = Modifier.width(200.dp))
                }
            }
        }
        val text = composeRule.onNodeWithText(before + code).fetchSemanticsNode().boundsInRoot
        val picture = composeRule.runOnIdle {
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }
        fun light(x: Int, y: Int) = picture.getPixel(x, y) and 0xFF
        val scale = view.resources.displayMetrics.density
        val margin = text.left.toInt()
        val rows = text.top.toInt() until text.bottom.toInt()
        for (y in rows) for (x in 0 until margin) {
            // The soft edge of what starts on the margin is fainter than the ground.
            assertTrue("drawn left of the margin at $x, $y: ${light(x, y)}", light(x, y) < GROUND.first)
        }

        // The ground, seen in the middle of its padding.
        val padding = margin + (2 * scale).toInt()
        val lines = rows.filter { light(padding, it) in GROUND }
            .fold(emptyList<List<Int>>()) { runs, y ->
                if (runs.lastOrNull()?.last() == y - 1) runs.dropLast(1) + listOf(runs.last() + y) else runs + listOf(listOf(y))
            }
            // Higher than any letter, so the edge of one isn't taken for it.
            .filter { it.size >= 16 * scale }
        return lines.map { line ->
            val first = (margin until text.right.toInt()).first { x -> line.any { y -> light(x, y) > LETTER } }
            (first - margin) / scale
        }
    }

    private fun assertSameInset(insets: List<Float>, lines: Int) {
        assertEquals("lines that start on the margin", lines, insets.size)
        assertTrue("the padding is inside, not $insets", insets.all { it >= 3.5f })
        assertEquals("the same on each line", insets.min(), insets.max(), 0.5f)
    }

    @Test
    fun aCommandKeepsItsInsetOnTheNextLine() =
        assertSameInset(insetsOnTheMargin("nnnnnnnn nnnnnnnn nnnnnnnn nnnnnnnn"), lines = 2)

    @Test
    fun aCommandInASentenceStartsOnTheMarginOnTheNextLine() =
        assertSameInset(insetsOnTheMargin("nnnnnnnn nnnnnnnn nnnnnnnn", before = "Run "), lines = 1)

    @Test
    fun aLongPathKeepsItsInsetWhereItIsCut() =
        assertSameInset(insetsOnTheMargin("nnnnnnnnn/nnnnnnnnn/nnnnnnnnn/nnnnnnnnn"), lines = 2)

    private companion object {
        /** The grey ground on black, and a letter on it. */
        val GROUND = 15..60
        const val LETTER = 120
    }
}
