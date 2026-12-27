package dev.antigravity.android

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.github.takahirom.roborazzi.captureRoboImage
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonLoadingContent
import dev.antigravity.android.core.ui.components.PocketIonModalSheet
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonSkeletonListCard
import dev.antigravity.android.core.ui.components.PocketIonSkeletonRow
import dev.antigravity.android.core.ui.components.PocketIonStateCard
import dev.antigravity.android.core.ui.components.PocketIonStateCardPlace
import dev.antigravity.android.core.ui.components.PocketIonWayOut
import dev.antigravity.android.core.ui.components.SheetHeader
import dev.antigravity.android.core.ui.components.SheetKind
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** One picture per part that says "wait" or "nothing here": light and dark, with text at 100 % and 200 %. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class AndroidUePartsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private data class Look(val dark: Boolean, val fontScale: Float) {
        val name = "${if (dark) "DARK" else "LIGHT"}${if (fontScale > 1f) "_LARGE" else ""}"
    }

    private fun pictures(name: String, waitedMs: Long = 400, check: (Look) -> Unit = {}, part: @Composable () -> Unit) {
        // The clock only moves when the test says so, and what turns is in the same place in every picture.
        composeRule.mainClock.autoAdvance = false
        var look by mutableStateOf(LOOKS.first())
        composeRule.setContent {
            AntigravityTheme(darkTheme = look.dark) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, look.fontScale)) {
                    Column(
                        modifier = Modifier
                            .testTag(PART)
                            .width(412.dp)
                            .background(LocalPocketIonStyle.current.colors.canvasObsidian)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) { part() }
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(waitedMs)
        for (next in LOOKS) {
            composeRule.runOnUiThread {
                look = next
                Snapshot.sendApplyNotifications()
            }
            composeRule.mainClock.advanceTimeBy(100)
            check(next)
            composeRule.onNodeWithTag(PART).captureRoboImage("build/outputs/android_ue/PART_${name}_${next.name}.png")
        }
    }

    @Test
    fun ring() = pictures(
        name = "RING",
        check = { RINGS.forEach { composeRule.onNodeWithTag("ring-$it").assertWidthIsEqualTo(it.dp).assertHeightIsEqualTo(it.dp) } },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
            RINGS.forEach { PocketIonBrandRingSpinner(size = it.dp, animated = false, modifier = Modifier.testTag("ring-$it")) }
        }
    }

    @Test
    fun bars() = pictures(
        name = "BARS",
        check = { look ->
            assertRowsAreHigh("bars-one", rowHeight = UeSpec.Row.ONE, look)
            assertRowsAreHigh("bars-two", rowHeight = UeSpec.Row.TWO, look)
        },
    ) {
        PocketIonSkeletonListCard(label = "branches", lines = 1, hasLead = false, animated = false, modifier = Modifier.testTag("bars-one"))
        PocketIonSkeletonListCard(label = "plugins", lines = 2, hasLead = true, animated = false, modifier = Modifier.testTag("bars-two"))
    }

    /** As high as the tokens say. With large text two lines need more; one still fits, as it does in a real row. */
    private fun assertRowsAreHigh(tag: String, rowHeight: Int, look: Look) {
        val rows = UeSpec.Limit.SKELETON_ROWS
        val expected = rows * rowHeight + (rows - 1) * ROW_GAP
        val actual = composeRule.onNodeWithTag(tag).getUnclippedBoundsInRoot().height.value
        if (look.fontScale == 1f) {
            assertEquals("$tag in ${look.name}", expected, actual, 0.6f)
        } else {
            val isHighEnough = if (rowHeight == UeSpec.Row.TWO) actual > expected else actual >= expected
            assertTrue("$tag in ${look.name}: $actual", isHighEnough)
        }
    }

    /** A sheet is a window of its own and would take the size of its text from the device, so it is set in here. */
    @Composable
    private fun GreyAndRealRows(place: String, fontScale: Float) =
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
            Column {
                PocketIonSkeletonRow(showsIcon = false, showsSecondLine = false, animated = false, modifier = Modifier.testTag("$place-grey-one"))
                PocketIonListRow(title = "main", modifier = Modifier.testTag("$place-real-one"))
                PocketIonSkeletonRow(animated = false, modifier = Modifier.testTag("$place-grey-two"))
                PocketIonListRow(title = "GitHub", subtitle = "Repo tools", modifier = Modifier.testTag("$place-real-two"))
            }
        }

    /** Nothing jumps when the rows come, on a page and in a sheet, whose lines are higher. */
    private fun assertGreyRowsAreAsHighAsRealOnes(fontScale: Float) {
        composeRule.setContent {
            AntigravityTheme(darkTheme = false) {
                GreyAndRealRows("page", fontScale)
                PocketIonModalSheet(
                    kind = SheetKind.Form,
                    header = SheetHeader.Title("Rows"),
                    onDismiss = {},
                    page = { GreyAndRealRows("sheet", fontScale) },
                ) {}
            }
        }
        composeRule.waitForIdle()
        fun heightOf(tag: String) = composeRule.onNodeWithTag(tag).getUnclippedBoundsInRoot().height.value
        for (row in listOf("page" to "one", "page" to "two", "sheet" to "one", "sheet" to "two")) {
            val (place, lines) = row
            assertEquals("$lines on a $place at $fontScale", heightOf("$place-real-$lines"), heightOf("$place-grey-$lines"), 0.6f)
        }
        if (fontScale < 2f) return
        for (place in listOf("page", "sheet")) assertTrue("the text on a $place is large", heightOf("$place-real-two") > UeSpec.Row.TWO)
    }

    @Test
    fun greyRowsAreAsHighAsRealOnes() = assertGreyRowsAreAsHighAsRealOnes(fontScale = 1f)

    @Test
    fun greyRowsAreAsHighAsRealOnesWithLargerText() = assertGreyRowsAreAsHighAsRealOnes(fontScale = 1.5f)

    @Test
    fun greyRowsAreAsHighAsRealOnesWithTheLargestText() = assertGreyRowsAreAsHighAsRealOnes(fontScale = 2f)

    @Test
    fun longWait() = pictures(
        name = "LONG_WAIT",
        waitedMs = UeSpec.Wait.WAY_OUT + 100,
        check = { _ ->
            composeRule.onNodeWithTag("loading-says").assertIsDisplayed()
            composeRule.onNodeWithTag("btn-loading-way-out").assertIsDisplayed()
        },
    ) {
        PocketIonLoadingContent(
            isLoading = true,
            says = UeWords.connectingTo("MacBook Pro", AppLanguage.ENGLISH),
            wayOut = PocketIonWayOut(UeWords.retry(AppLanguage.ENGLISH)) {},
            placeholder = { PocketIonSkeletonListCard(label = "automations", lines = 2, hasLead = true, animated = false) },
        ) {}
    }

    @Test
    fun stateCard() = pictures(name = "STATE_CARD", check = ::assertCardIsWhole) { Card(PocketIonStateCardPlace.PAGE) }

    @Test
    fun stateCardInASheet() = pictures(name = "STATE_CARD_SHEET", check = ::assertCardIsWhole) { Card(PocketIonStateCardPlace.SHEET) }

    @Composable
    private fun Card(place: PocketIonStateCardPlace) = PocketIonStateCard(
        title = "Couldn’t load automations",
        subtitle = "MacBook Pro didn’t answer.",
        icon = Icons.Rounded.WarningAmber,
        iconSlot = PocketIonAccentSlot.CORAL,
        place = place,
        actionText = "Retry",
        onActionClick = {},
    )

    private fun assertCardIsWhole(look: Look) {
        composeRule.onNodeWithText("Couldn’t load automations", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("MacBook Pro didn’t answer.", useUnmergedTree = true).assertIsDisplayed()
        val button = composeRule.onNodeWithTag("btn-state-action").assertIsDisplayed().getUnclippedBoundsInRoot()
        if (look.fontScale > 1f) return
        val words = composeRule.onNodeWithText("Couldn’t load automations").getUnclippedBoundsInRoot()
        assertEquals("the button", UeSpec.Button.BAR.toFloat(), button.height.value, 0.6f)
        assertEquals("above the button", ABOVE_BUTTON, (button.top - words.bottom).value, 0.6f)
    }

    /** Under the button that rests, so that a change of its size can be seen. */
    @Test
    fun workingButton() = pictures(
        name = "WORKING_BUTTON",
        check = { look ->
            for (name in listOf("connect", "retry")) {
                val rests = composeRule.onNodeWithTag("$name-false").getUnclippedBoundsInRoot()
                val works = composeRule.onNodeWithTag("$name-true").getUnclippedBoundsInRoot()
                assertEquals("width of $name in ${look.name}", rests.width.value, works.width.value, 0.6f)
                assertEquals("height of $name in ${look.name}", rests.height.value, works.height.value, 0.6f)
                if (look.fontScale == 1f) assertEquals(UeSpec.Button.BAR.toFloat(), rests.height.value, 0.6f)
            }
        },
    ) {
        for (isLoading in listOf(false, true)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                PocketIonPrimaryButton(text = "Connect", onClick = {}, isLoading = isLoading, modifier = Modifier.testTag("connect-$isLoading"))
                PocketIonSecondaryButton(text = "Retry", onClick = {}, isLoading = isLoading, modifier = Modifier.testTag("retry-$isLoading"))
            }
        }
    }

    private companion object {
        const val PART = "part"
        const val ROW_GAP = 2f
        const val ABOVE_BUTTON = 16f
        val RINGS = listOf(UeSpec.Ring.INLINE, UeSpec.Ring.ROW, UeSpec.Ring.ALONE)
        val LOOKS = listOf(false, true).flatMap { dark -> listOf(1f, 2f).map { Look(dark, it) } }
    }
}
