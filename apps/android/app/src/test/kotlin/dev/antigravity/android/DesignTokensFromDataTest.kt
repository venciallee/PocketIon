package dev.antigravity.android

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.AntigravityDesignProfile
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.ui.chat.ChatFloatingPillHysteresisPolicy
import dev.antigravity.shared.model.UeSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The names the pages use take their values from `specs/ue/ue-spec.json`. That none of them types its number again is
 * checked for both platforms in `verification/verify_ui_standard.py`.
 */
class DesignTokensFromDataTest {
    private val profiles = listOf(29, 35, 36).map { AntigravityDesignProfile.forSdkInt(it) }

    @Test
    fun distancesAndRowsComeFromTheData() {
        val spacing = AntigravityDesignTokens.Spacing
        assertEquals(UeSpec.Distance.EDGE.dp, spacing.screenHorizontal)
        assertEquals(UeSpec.Distance.SECTION.dp, spacing.sectionGap)
        assertEquals(UeSpec.Distance.INSET.dp, spacing.cardInnerPadding)
        assertEquals("both sides of a box match", spacing.androidRowLeadingInset, spacing.androidRowTrailingInset)
        assertEquals(UeSpec.Distance.INSET.dp, spacing.androidRowTrailingInset)
        assertEquals(UeSpec.Distance.ICON_GAP.dp, spacing.androidRowLeadToTextGap)
        assertEquals(UeSpec.Row.SLOT.dp, spacing.androidRowLeadSlotWidth)
        assertEquals(UeSpec.Row.ONE.dp, spacing.androidRowSingleLineHeight)
        assertEquals(UeSpec.Row.TWO.dp, spacing.androidRowTwoLineHeight)
        assertEquals((UeSpec.Distance.INSET + UeSpec.Row.SLOT + UeSpec.Distance.ICON_GAP).dp, spacing.androidRowTextStartX)
    }

    @Test
    fun cornersAndButtonsComeFromTheData() {
        val radii = AntigravityDesignTokens.Radii
        assertEquals(UeSpec.Corner.BOX.dp, radii.card)
        assertEquals(UeSpec.Corner.BETWEEN.dp, radii.xs4)
        assertEquals(UeSpec.Corner.CONTENT.dp, radii.codeBlock)
        assertEquals(UeSpec.Corner.SHEET.dp, radii.sheet)
        assertEquals(radii.card, AntigravityDesignTokens.CardCornerRadius)
        assertEquals(radii.sheet, AntigravityDesignTokens.SheetCornerRadius)
        // Boxes and sheets ask the profile: the same on Android 12 and later, a little less before
        val (before, android15, android16) = profiles
        for (profile in listOf(android15, android16)) {
            assertEquals(radii.card, profile.cardCornerRadius)
            assertEquals(radii.sheet, profile.sheetCornerRadius)
        }
        assertEquals(radii.card - 2.dp, before.cardCornerRadius)
        assertEquals(radii.sheet - 4.dp, before.sheetCornerRadius)

        val metrics = AntigravityDesignTokens.Metrics
        assertEquals(UeSpec.Button.FULL.dp, metrics.buttonMediumHeight)
        assertEquals(UeSpec.Button.BAR.dp, metrics.minTouchTarget)
        assertEquals(UeSpec.Button.BAR, AntigravityDesignTokens.MIN_TOUCH_TARGET_DP)
        assertEquals(UeSpec.Button.ROW.dp, metrics.buttonSmallHeight)
        assertEquals(UeSpec.Button.CHIP.dp, metrics.filterPillHeight)
        assertEquals("a capsule", metrics.buttonMediumHeight / 2, radii.buttonMedium)
        assertEquals("a capsule", metrics.buttonSmallHeight / 2, radii.buttonSmall)
        assertEquals("a capsule", metrics.filterPillHeight / 2, radii.filterPill)
    }

    @Test
    fun coloursComeFromTheData() {
        val dark = AntigravityDesignTokens.extendedColors(darkTheme = true)
        val light = AntigravityDesignTokens.extendedColors(darkTheme = false)
        val p = UeSpec.Palette
        val named = listOf(
            Triple("canvas", dark.canvasObsidian to light.canvasObsidian, p.CANVAS_DARK to p.CANVAS_LIGHT),
            Triple("card", dark.surfaceCard to light.surfaceCard, p.CARD_DARK to p.CARD_LIGHT),
            Triple("bubble", dark.surfaceBubble to light.surfaceBubble, p.BUBBLE_DARK to p.BUBBLE_LIGHT),
            Triple("your message", dark.composerUserBubble to light.composerUserBubble, p.BUBBLE_DARK to p.BUBBLE_LIGHT),
            Triple("well", dark.surfaceWell to light.surfaceWell, p.WELL_DARK to p.WELL_LIGHT),
            Triple("code", dark.surfaceCodeBlock to light.surfaceCodeBlock, p.CODE_DARK to p.CODE_LIGHT),
            Triple("ink", dark.inkReading to light.inkReading, p.INK_DARK to p.INK_LIGHT),
            Triple("body", dark.inkBody to light.inkBody, p.BODY_DARK to p.BODY_LIGHT),
            Triple("secondary", dark.inkSecondary to light.inkSecondary, p.SECONDARY_DARK to p.SECONDARY_LIGHT),
            Triple("muted", dark.inkMuted to light.inkMuted, p.MUTED_DARK to p.MUTED_LIGHT),
            Triple("blue", dark.slotIonBlue to light.slotIonBlue, p.BLUE_DARK to p.BLUE_LIGHT),
            Triple("blue text", dark.slotIonBlueText to light.slotIonBlueText, p.BLUE_TEXT_DARK to p.BLUE_TEXT_LIGHT),
            Triple("amber", dark.slotAmber to light.slotAmber, p.AMBER_DARK to p.AMBER_LIGHT),
            Triple("amber text", dark.slotAmberText to light.slotAmberText, p.AMBER_TEXT_DARK to p.AMBER_TEXT_LIGHT),
            Triple("emerald", dark.slotEmerald to light.slotEmerald, p.EMERALD_DARK to p.EMERALD_LIGHT),
            Triple("emerald text", dark.slotEmeraldText to light.slotEmeraldText, p.EMERALD_TEXT_DARK to p.EMERALD_TEXT_LIGHT),
            Triple("coral", dark.slotCoral to light.slotCoral, p.CORAL_DARK to p.CORAL_LIGHT),
            Triple("coral text", dark.slotCoralText to light.slotCoralText, p.CORAL_TEXT_DARK to p.CORAL_TEXT_LIGHT),
        )
        for ((name, app, data) in named) {
            assertEquals("$name, dark", Color(data.first), app.first)
            assertEquals("$name, light", Color(data.second), app.second)
        }
    }

    @Test
    fun waitsComeFromTheData() {
        assertEquals(UeSpec.Wait.SHOW, AntigravityMotion.Loading.SHOW_DELAY_MS.toLong())
        assertEquals(UeSpec.Wait.HOLD, AntigravityMotion.Loading.MIN_VISIBLE_MS.toLong())
        assertEquals(UeSpec.Wait.SHOW, ChatFloatingPillHysteresisPolicy.SHOW_DELAY_MS)
        assertEquals(UeSpec.Wait.HOLD, ChatFloatingPillHysteresisPolicy.MIN_VISIBLE_MS)
    }

    @Test
    fun whereTheDataNamesOneOfMaterialsSpringsItIsThatSpring() {
        for (profile in profiles) {
            assertSpring("press", 1400f, AntigravityMotion.pressScaleSpring(profile))
            assertSpring("open", 700f, AntigravityMotion.Disclosure.expandSizeSpec(profile))
        }
        assertSpring("close", 1400f, AntigravityMotion.Disclosure.collapseSizeSpec())
        assertSpring("composer", 1400f, AntigravityMotion.Composer.heightSpec())
    }

    @Test
    fun withoutAnimationsHeightsSnapAndEverythingElseTakesTheOneFade() {
        val profile = profiles.last()
        assertTrue(AntigravityMotion.Disclosure.expandSizeSpec(profile, reducedMotion = true) is SnapSpec)
        assertTrue(AntigravityMotion.Disclosure.collapseSizeSpec(reducedMotion = true) is SnapSpec)
        assertTrue(AntigravityMotion.Composer.heightSpec(reducedMotion = true) is SnapSpec)

        val fades: Map<String, FiniteAnimationSpec<Float>> = mapOf(
            "sheet" to AntigravityMotion.Sheet.enterSpec(profile, reducedMotion = true),
            "sheet goes" to AntigravityMotion.Sheet.dismissSpec(reducedMotion = true),
            "behind a sheet" to AntigravityMotion.Sheet.scrimSpec(reducedMotion = true),
            "popover" to AntigravityMotion.Sheet.popoverSpring(profile, reducedMotion = true),
            "steps" to AntigravityMotion.Loading.segmentFillSpec(reducedMotion = true),
            "tick" to AntigravityMotion.Loading.doneCheckDrawSpec(reducedMotion = true),
            "drawer" to AntigravityMotion.Navigation.drawerOpenTween(reducedMotion = true),
            "live update opens" to AntigravityMotion.LiveUpdate.expandSpring(reducedMotion = true),
            "live update closes" to AntigravityMotion.LiveUpdate.collapseSpring(reducedMotion = true),
            "composer's bar" to AntigravityMotion.Composer.toolbarFadeSpec(expanding = true, reducedMotion = true),
            "chip" to AntigravityMotion.Composer.chipSpring(profile, reducedMotion = true),
            "send" to AntigravityMotion.Composer.sendLiftSpring(reducedMotion = true),
            "queue" to AntigravityMotion.Composer.queueShrinkSpring(reducedMotion = true),
            "voice starts" to AntigravityMotion.Voice.startMorphSpring(profile, reducedMotion = true),
            "voice stops" to AntigravityMotion.Voice.stopMorphSpring(reducedMotion = true),
            "model" to AntigravityMotion.ModelSwitch.cardMoveSpring(profile, reducedMotion = true),
            "effort" to AntigravityMotion.ModelSwitch.effortThumbSpring(profile, reducedMotion = true),
            "quota" to AntigravityMotion.ModelSwitch.quotaBarSpec(reducedMotion = true),
        )
        for ((name, spec) in fades) {
            assertTrue("$name: $spec", spec is TweenSpec)
            assertEquals(name, UeSpec.Motion.Base.FADE, (spec as TweenSpec).durationMillis)
        }
        val named = listOf(
            AntigravityMotion.Sheet.REDUCED_MOTION_FADE_MS,
            AntigravityMotion.Navigation.REDUCED_MOTION_FADE_MS,
            AntigravityMotion.LiveUpdate.REDUCED_MOTION_FADE_MS,
            AntigravityMotion.Disclosure.REDUCED_MOTION_FADE_MS,
            AntigravityMotion.Composer.REDUCED_MOTION_FADE_MS,
            AntigravityMotion.Voice.REDUCED_MOTION_FADE_MS,
            AntigravityMotion.ModelSwitch.REDUCED_MOTION_FADE_MS,
        )
        assertEquals(setOf(UeSpec.Motion.Base.FADE), named.toSet())
    }

    private fun assertSpring(name: String, stiffness: Float, spec: FiniteAnimationSpec<*>) {
        assertTrue("$name: $spec", spec is SpringSpec)
        assertEquals(name, 0.9f, (spec as SpringSpec).dampingRatio)
        assertEquals(name, stiffness, spec.stiffness)
    }
}
