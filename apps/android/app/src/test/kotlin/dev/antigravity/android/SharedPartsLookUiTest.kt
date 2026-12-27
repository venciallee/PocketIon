package dev.antigravity.android

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSegmentedControl
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonSheetPage
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What every page and sheet gets from the shared parts: nothing is cut, and a button stands where the design has it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class SharedPartsLookUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun show(fontScale: Float = 1f, content: @Composable () -> Unit) {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AntigravityTheme(darkTheme = true, reducedMotionOverride = true, content = content)
            }
        }
        composeRule.waitForIdle()
    }

    private fun bounds(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()

    private fun assertNotCut(text: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val layout = layouts.single()
        val hasDots = (0 until layout.lineCount).any(layout::isLineEllipsized)
        assertFalse("Cut: $text", layout.didOverflowHeight || hasDots)
        // On one line that may not wrap, a word that is too long only leaves its place.
        val room = composeRule.onNodeWithText(text, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val widest = (0 until layout.lineCount).maxOf { layout.getLineRight(it) - layout.getLineLeft(it) }
        assertTrue("Too wide: $text", widest <= with(composeRule.density) { room.width.toPx() } + 1f)
    }

    @Test
    fun `with large text a row on a page shows its name, its line and its value whole`() {
        val name = "Rename the settings of the ledger service"
        val line = "New reply · The limiter counts every transfer now"
        val value = "On, for everything that is new since yesterday"
        show(fontScale = 2f) {
            PocketIonListRow(
                title = name,
                subtitle = line,
                subtitleMaxLines = 1,
                trailingValue = value,
                segmentPosition = PocketIonSegmentedPosition.SINGLE,
                onClick = {},
            )
        }
        listOf(name, line, value).forEach(::assertNotCut)
    }

    @Test
    fun `the four efforts are whole on a small phone`() {
        val efforts = listOf("Low", "Medium", "High", "Extra High")
        var chosen by mutableStateOf(efforts.last())
        show {
            PocketIonSegmentedControl(
                options = efforts,
                selectedOption = chosen,
                labelFor = { it },
                onSelect = { chosen = it },
                modifier = Modifier.width(328.dp),
            )
        }
        efforts.forEach { effort ->
            composeRule.runOnIdle { chosen = effort }
            composeRule.waitForIdle()
            efforts.forEach(::assertNotCut)
        }
    }

    @Test
    fun `a sheet's own button stands in its header beside the title`() {
        show {
            PocketIonModalSheet(
                kind = SheetKind.Short,
                header = SheetHeader.Title("Needs you · 5"),
                onDismiss = {},
                ownAction = {
                    PocketIonPrimaryButton(
                        text = "Approve 4",
                        onClick = {},
                        size = PocketIonButtonSize.SMALL_40,
                        modifier = Modifier.testTag("own-action"),
                    )
                },
            ) {
                section { item { PocketIonListRow(title = "Run a command", onClick = {}, modifier = Modifier.testTag("row")) } }
            }
        }
        val title = bounds("sheet-title")
        val button = bounds("own-action")
        val row = bounds("row")
        assertTrue("right of the title", button.left >= title.right)
        assertTrue("above the rows", button.bottom <= row.top)
        assertEquals("ends where the boxes do", row.right.value, button.right.value, 0.6f)
    }

    @Test
    fun `a short page inside a sheet keeps the sheet short`() {
        var isOpen by mutableStateOf(false)
        show {
            PocketIonModalSheet(
                kind = SheetKind.Short,
                header = SheetHeader.Title("Add"),
                onDismiss = {},
                modifier = Modifier.testTag("sheet"),
                isPageShort = true,
                page = if (isOpen) {
                    {
                        PocketIonSheetPage(header = SheetHeader.Title("Permission", onBack = { isOpen = false })) {
                            section { item { PocketIonListRow(title = "Ask first", onClick = {}) } }
                        }
                    }
                } else {
                    null
                },
            ) {
                section { item { PocketIonListRow(title = "Photos", onClick = {}) } }
            }
        }
        composeRule.runOnIdle { isOpen = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Ask first").assertExists()
        assertTrue("the sheet is ${bounds("sheet").height} high", bounds("sheet").height < 400.dp)
    }
}
