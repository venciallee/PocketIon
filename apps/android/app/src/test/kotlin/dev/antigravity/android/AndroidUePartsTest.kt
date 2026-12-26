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
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import dev.antigravity.android.core.ui.components.PocketIonBrandRingSpinner
import dev.antigravity.android.core.ui.components.PocketIonLoadingContent
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonSkeletonListCard
import dev.antigravity.android.core.ui.components.PocketIonStateCard
import dev.antigravity.android.core.ui.components.PocketIonStateCardPlace
import dev.antigravity.android.core.ui.components.PocketIonWayOut
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.core.ui.theme.PocketIonAccentSlot
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UeWords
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

    private fun pictures(name: String, waitedMs: Long = 400, check: () -> Unit = {}, part: @Composable () -> Unit) {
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
            check()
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
    fun bars() = pictures(name = "BARS") {
        PocketIonSkeletonListCard(label = "branches", lines = 1, hasLead = false, animated = false)
        PocketIonSkeletonListCard(label = "plugins", lines = 2, hasLead = true, animated = false)
    }

    @Test
    fun longWait() = pictures(
        name = "LONG_WAIT",
        waitedMs = UeSpec.Wait.WAY_OUT + 100,
        check = {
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

    private fun assertCardIsWhole() {
        composeRule.onNodeWithText("Couldn’t load automations", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("MacBook Pro didn’t answer.", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("btn-state-action").assertIsDisplayed()
    }

    /** Under the button that rests, so that a change of its size can be seen. */
    @Test
    fun workingButton() = pictures(name = "WORKING_BUTTON") {
        for (isLoading in listOf(false, true)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                PocketIonPrimaryButton(text = "Connect", onClick = {}, isLoading = isLoading)
                PocketIonSecondaryButton(text = "Retry", onClick = {}, isLoading = isLoading)
            }
        }
    }

    private companion object {
        const val PART = "part"
        val RINGS = listOf(UeSpec.Ring.INLINE, UeSpec.Ring.ROW, UeSpec.Ring.ALONE)
        val LOOKS = listOf(false, true).flatMap { dark -> listOf(1f, 2f).map { Look(dark, it) } }
    }
}
