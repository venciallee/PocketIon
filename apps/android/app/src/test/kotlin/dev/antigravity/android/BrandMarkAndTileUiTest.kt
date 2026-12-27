package dev.antigravity.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.R as SplashScreenR
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import dev.antigravity.android.core.ui.components.PocketIonBrandMark
import dev.antigravity.android.core.ui.components.PocketIonBrandMarkStatus
import dev.antigravity.android.core.ui.components.PocketIonBrandTile
import dev.antigravity.android.core.ui.components.brandMarkStatus
import dev.antigravity.android.core.ui.components.dotColor
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.AntigravityExtendedColors
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.AntigravityAppRoot
import dev.antigravity.android.ui.pairing.WelcomeAndPairingScreen
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.EsddVerifySceneCase
import dev.antigravity.shared.model.UeConversationState
import dev.antigravity.shared.model.UeSpec
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The mark in its colours, its tile, and the places where it stands for the app. One dp is one pixel here. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-mdpi")
class BrandMarkAndTileUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var view: View

    private fun show(dark: Boolean = false, content: @Composable () -> Unit) {
        composeRule.setContent {
            view = LocalView.current
            AntigravityTheme(darkTheme = dark) {
                Box(Modifier.fillMaxSize().background(PAGE)) { content() }
            }
        }
    }

    private fun picture(): Bitmap = composeRule.runOnIdle {
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
    }

    /** The colour at a point of the mark's 24 grid, for a mark of 240 in the corner of the page. */
    private fun Bitmap.at(x: Float, y: Float): Int = getPixel((x * 10).toInt(), (y * 10).toInt())

    private fun assertColor(what: String, expected: Color, actual: Int, tolerance: Int = 6) {
        val wanted = expected.toArgb()
        val near = listOf(16, 8, 0).all { abs((wanted shr it and 0xFF) - (actual shr it and 0xFF)) <= tolerance }
        assertTrue("$what: expected #%08X, was #%08X".format(wanted, actual), near)
    }

    private fun assertRingAndPrompt(colors: AntigravityExtendedColors, picture: Bitmap) {
        assertColor("bottom left", colors.brandRingStops.first().second, picture.at(6.2f, 17.8f))
        assertColor("beside the gap", colors.brandRingStops.last().second, picture.at(19.43f, 8.53f), tolerance = 24)
        assertColor("the prompt", colors.inkReading, picture.at(14f, 14.7f))
    }

    @Test
    fun theRingIsBlueAndGoldAndThePromptIsInk() {
        show { PocketIonBrandMark(size = 240.dp) }
        val picture = picture()
        assertRingAndPrompt(AntigravityDesignTokens.extendedColors(darkTheme = false), picture)
        // The middle of the gradient, halfway between the stops at 0.35 and 0.66.
        assertColor("top left", Color(0xFF467BF2), picture.at(6.2f, 6.2f), tolerance = 12)
        assertColor("the gap", PAGE, picture.at(17.8f, 6.2f))
    }

    @Test
    fun inDarkTheMarkHasTheDarkColours() {
        show(dark = true) { PocketIonBrandMark(size = 240.dp) }
        assertRingAndPrompt(AntigravityDesignTokens.extendedColors(darkTheme = true), picture())
    }

    private fun assertDots(dark: Boolean) {
        val colors = AntigravityDesignTokens.extendedColors(darkTheme = dark)
        val dots = mapOf(
            PocketIonBrandMarkStatus.NONE to PAGE,
            PocketIonBrandMarkStatus.NEEDS_YOU to colors.slotAmber,
            PocketIonBrandMarkStatus.FAILED to colors.slotCoral,
            PocketIonBrandMarkStatus.UNREAD to colors.slotEmerald,
        )
        assertEquals(PocketIonBrandMarkStatus.entries.toSet(), dots.keys)
        var status by mutableStateOf(PocketIonBrandMarkStatus.NONE)
        show(dark = dark) { PocketIonBrandMark(size = 240.dp, status = status) }
        for ((shown, dot) in dots) {
            composeRule.runOnIdle { status = shown }
            val picture = picture()
            assertRingAndPrompt(colors, picture)
            assertColor("the dot of $shown", dot, picture.at(UeSpec.Mark.DOT_X, UeSpec.Mark.DOT_Y))
            // 0.4 past its edge on each side of the gap and on the outside: nothing is cut out round it.
            for ((x, y) in listOf(19.35f to 5.54f, 17.05f to 3.24f, 15.43f to 7.16f)) {
                assertColor("beside the dot of $shown, $x, $y", PAGE, picture.at(x, y))
            }
        }
    }

    @Test
    fun onlyTheDotTellsTheState() = assertDots(dark = false)

    @Test
    fun onlyTheDotTellsTheStateInDark() = assertDots(dark = true)

    @Test
    fun aStateOfAConversationHasTheDotOfItsColour() {
        val colors = AntigravityDesignTokens.extendedColors(darkTheme = true)
        for (state in UeConversationState.entries) {
            val expected = when (state.accent) {
                UeConversationState.Accent.AMBER -> colors.slotAmber
                UeConversationState.Accent.CORAL -> colors.slotCoral
                UeConversationState.Accent.EMERALD -> colors.slotEmerald
                null -> null
            }
            assertEquals("$state", expected, state.brandMarkStatus.dotColor(colors))
        }
    }

    @Test
    fun withoutStopsTheMarkHasOneColour() {
        val tint = Color(0xFF55585F)
        show { PocketIonBrandMark(size = 240.dp, tint = tint, ringStops = null) }
        val picture = picture()
        for ((x, y) in listOf(6.2f to 17.8f, 6.2f to 6.2f, 19.43f to 8.53f, 14f to 14.7f)) {
            assertColor("$x, $y", tint, picture.at(x, y))
        }
        assertColor("the gap", PAGE, picture.at(17.8f, 6.2f))
    }

    @Test
    fun theRingTurnsWithItsGradientAndNothingIsComposedForIt() {
        val colors = AntigravityDesignTokens.extendedColors(darkTheme = false)
        var angle by mutableFloatStateOf(0f)
        var compositions = 0
        show {
            PocketIonBrandMark(
                modifier = Modifier.composed {
                    SideEffect { compositions += 1 }
                    this
                },
                size = 240.dp,
                tint = colors.inkReading,
                status = PocketIonBrandMarkStatus.NEEDS_YOU,
                ringStops = colors.brandRingStops,
                ringRotation = { angle },
            )
        }
        assertColor("the dot", colors.slotAmber, picture().at(17.05f, 5.54f))
        val before = compositions

        composeRule.runOnIdle { angle = 90f }
        val quarter = picture()
        // Clockwise: the blue end goes from bottom left to top left, the gap from top right to bottom right.
        assertColor("top left", colors.brandRingStops.first().second, quarter.at(6.2f, 6.2f))
        assertColor("bottom right", PAGE, quarter.at(17.8f, 17.8f))
        assertColor("the prompt stays", colors.inkReading, quarter.at(14f, 14.7f))
        assertColor("the dot stays", colors.slotAmber, quarter.at(17.05f, 5.54f))
        assertEquals("a turning ring composes nothing", before, compositions)
    }

    @Test
    fun theTileFollowsTheAppearanceAndTurnsItsRing() {
        val colors = AntigravityDesignTokens.extendedColors(darkTheme = true)
        // A tile of 320 has a mark of 240, 40 from its edges.
        show(dark = true) { PocketIonBrandTile(size = 320.dp, cornerRadius = 20.dp, ringRotation = { 180f }) }
        val picture = picture()
        fun at(x: Float, y: Float) = picture.getPixel((40 + x * 10).toInt(), (40 + y * 10).toInt())
        assertColor("the tile", colors.surfaceObsidian, picture.getPixel(160, 310), tolerance = 4)
        assertColor("half a turn", colors.brandRingStops.first().second, at(17.8f, 6.2f))
        assertColor("the gap", colors.surfaceObsidian, at(6.2f, 17.8f), tolerance = 14)
        assertColor("the prompt", colors.inkReading, at(14f, 14.7f))
    }

    @Test
    fun theTileIsWhiteInLight() {
        show { PocketIonBrandTile(size = 320.dp, cornerRadius = 20.dp) }
        assertColor("the tile", Color.White, picture().getPixel(160, 20))
    }

    private fun assertTile(side: Int) {
        val node = composeRule.onNodeWithTag("brand-tile", useUnmergedTree = true)
        val bounds = node.getUnclippedBoundsInRoot()
        assertEquals("width", side.toFloat(), (bounds.right - bounds.left).value, 0.5f)
        assertEquals("height", side.toFloat(), (bounds.bottom - bounds.top).value, 0.5f)
        val said = node.fetchSemanticsNode().let { listOf(it) + it.children }
            .mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription) }
        assertTrue("TalkBack reads the tile: $said", said.isEmpty())
    }

    private fun openScene(scene: EsddVerifySceneCase, dark: Boolean) {
        val coordinator = AntigravityCoreCoordinator.createEsddVerificationCoordinator()
        composeRule.setContent {
            AntigravityAppRoot(coordinator = coordinator, initialVerifyScene = scene, darkThemeOverride = dark)
        }
        composeRule.waitForIdle()
    }

    private fun capture(name: String) =
        composeRule.onRoot().captureRoboImage("build/outputs/android_ue/BRAND_$name.png")

    private fun sidebar(dark: Boolean, name: String) {
        openScene(EsddVerifySceneCase.SIDEBAR_DRAWER, dark)
        // Home, behind the sidebar, has a tile of its own.
        val sizes = composeRule.onAllNodesWithTag("brand-tile", useUnmergedTree = true).fetchSemanticsNodes().map { it.size }
        val side = with(composeRule.density) { UeSpec.Tile.SIDEBAR.dp.roundToPx() }
        assertTrue("$sizes", IntSize(side, side) in sizes)
        capture(name)
    }

    private fun about(dark: Boolean, name: String) {
        openScene(EsddVerifySceneCase.SETTINGS, dark)
        composeRule.onNodeWithTag("row-settings-about").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTile(UeSpec.Tile.ABOUT)
        capture(name)
    }

    private fun welcome(dark: Boolean, language: AppLanguage = AppLanguage.ENGLISH, fontScale: Float = 1f, name: String) {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AntigravityTheme(darkTheme = dark, language = language) { WelcomeAndPairingScreen() }
            }
        }
        composeRule.waitForIdle()
        assertTile(UeSpec.Tile.WELCOME)
        capture(name)
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp-xhdpi")
    fun aboutDark() = about(dark = true, name = "ABOUT")

    @Test
    @Config(qualifiers = "w412dp-h915dp-xhdpi")
    fun aboutLight() = about(dark = false, name = "ABOUT_LIGHT")

    @Test
    @Config(qualifiers = "w412dp-h915dp-xhdpi", fontScale = 2f)
    fun aboutWithLargeText() = about(dark = false, name = "ABOUT_LARGE_TEXT")

    @Test
    @Config(qualifiers = "w412dp-h915dp-xhdpi")
    fun sidebarDark() = sidebar(dark = true, name = "SIDEBAR")

    @Test
    @Config(qualifiers = "w412dp-h915dp-xhdpi")
    fun sidebarLight() = sidebar(dark = false, name = "SIDEBAR_LIGHT")

    @Test
    @Config(qualifiers = "w412dp-h915dp-xhdpi", fontScale = 2f)
    fun sidebarWithLargeText() = sidebar(dark = true, name = "SIDEBAR_LARGE_TEXT")

    @Test
    @Config(qualifiers = "w412dp-h915dp-xhdpi")
    fun welcomeDark() = welcome(dark = true, name = "WELCOME")

    @Test
    @Config(qualifiers = "w412dp-h915dp-xhdpi")
    fun welcomeLightInChinese() = welcome(dark = false, language = AppLanguage.ZH_HANS, name = "WELCOME_LIGHT_ZH")

    /** The words grow, the tile doesn't. */
    @Test
    @Config(qualifiers = "w412dp-h915dp-xhdpi")
    fun welcomeWithLargeText() = welcome(dark = true, fontScale = 2f, name = "WELCOME_LARGE_TEXT")

    /** The launch screen as Android 12 and later put it together: the disc of 160 with the mark, the name at the bottom. */
    private fun launchScreen(name: String, night: Boolean) {
        val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Context>(), R.style.Theme_PocketIon_Starting)
        fun attribute(id: Int) = TypedValue().also { assertTrue(context.theme.resolveAttribute(id, it, true)) }
        assertEquals(R.drawable.launch_wordmark, attribute(android.R.attr.windowSplashScreenBrandingImage).resourceId)
        assertEquals(R.color.launch_background, attribute(SplashScreenR.attr.windowSplashScreenBackground).resourceId)
        val discColor = attribute(SplashScreenR.attr.windowSplashScreenIconBackgroundColor)
        assertEquals(R.color.launch_icon_background, discColor.resourceId)
        val icon = requireNotNull(context.getDrawable(attribute(SplashScreenR.attr.windowSplashScreenAnimatedIcon).resourceId))
        val words = requireNotNull(context.getDrawable(R.drawable.launch_wordmark))
        assertEquals("the size Android gives a branding image", 200 to 80, words.intrinsicWidth to words.intrinsicHeight)

        val picture = Bitmap.createBitmap(412, 915, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(picture)
        canvas.drawColor(context.getColor(R.color.launch_background))
        val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(discColor.resourceId) }
        canvas.drawCircle(206f, 457f, 80f, disc)
        icon.setBounds(206 - 120, 457 - 120, 206 + 120, 457 + 120)
        icon.draw(canvas)
        words.setBounds(106, 915 - 60 - 80, 306, 915 - 60)
        words.draw(canvas)
        File("build/outputs/android_ue/BRAND_$name.png").apply { parentFile?.mkdirs() }.outputStream()
            .use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }

        // The middle of the ring's line is 82 across, the line is 11: it covers 35.5 to 46.5 from the middle of the disc.
        val stops = AntigravityDesignTokens.extendedColors(darkTheme = night).brandRingStops
        fun at(radius: Double, degrees: Double) = picture.getPixel(
            (206 + radius * cos(Math.toRadians(degrees))).toInt(),
            (457 + radius * sin(Math.toRadians(degrees))).toInt(),
        )
        assertColor("bottom left", stops.first().second, at(41.0, 135.0), tolerance = 12)
        assertColor("beside the gap", stops.last().second, at(41.0, -24.0), tolerance = 24)
        assertColor("the gap", Color(disc.color), at(41.0, -45.0))
        for (degrees in listOf(45.0, 90.0, 135.0, 180.0, 225.0)) {
            assertColor("inside the ring at $degrees", Color(disc.color), at(34.0, degrees))
            assertColor("outside the ring at $degrees", Color(disc.color), at(48.0, degrees))
        }
    }

    @Test
    fun launchScreenInLight() = launchScreen("LAUNCH_LIGHT", night = false)

    @Test
    @Config(qualifiers = "w412dp-h915dp-night-mdpi")
    fun launchScreenInDark() = launchScreen("LAUNCH", night = true)

    private companion object {
        val PAGE = Color(0xFFF4F5F7)
    }
}
