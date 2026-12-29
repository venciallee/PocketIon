package dev.antigravity.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.RippleDrawable
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.core.view.children
import dev.antigravity.android.core.ui.components.PocketIonButtonSize
import dev.antigravity.android.core.ui.components.PocketIonDestructiveButton
import dev.antigravity.android.core.ui.components.PocketIonDrawnSizeLayout
import dev.antigravity.android.core.ui.components.PocketIonListRow
import dev.antigravity.android.core.ui.components.PocketIonPrimaryButton
import dev.antigravity.android.core.ui.components.PocketIonSecondaryButton
import dev.antigravity.android.core.ui.components.PocketIonSegmentedPosition
import dev.antigravity.android.core.ui.components.PocketIonTextActionButton
import dev.antigravity.android.core.ui.components.PocketIonTopBarIconButton
import dev.antigravity.android.core.ui.components.WORKING_RING_TEST_TAG
import dev.antigravity.android.core.ui.motion.AntigravityMotion
import dev.antigravity.android.core.ui.theme.AntigravityDesignTokens
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.ui.ApprovalCheckButton
import dev.antigravity.android.ui.chat.CascadeChatScreen
import dev.antigravity.android.ui.chat.ChatBannerCloseButton
import dev.antigravity.android.ui.chat.ChatBannerContent
import dev.antigravity.android.ui.chat.DockedAgentQuestionPanel
import dev.antigravity.android.ui.chat.GenericFallbackInteractionCard
import dev.antigravity.android.ui.chat.InChatAutomationCard
import dev.antigravity.android.ui.chat.UserInputStepView
import dev.antigravity.shared.domain.AntigravityCoreCoordinator
import dev.antigravity.shared.domain.ApprovalCheckProgress
import dev.antigravity.shared.domain.FailedSendRequest
import dev.antigravity.shared.domain.InMemoryProjectionStorage
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.AskQuestionInteractionSpec
import dev.antigravity.shared.model.AutomationItem
import dev.antigravity.shared.model.AutomationSectionKind
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.PermissionInteractionSpec
import dev.antigravity.shared.model.RequestedInteraction
import dev.antigravity.shared.model.UeSpec
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

private const val BUTTON = "the-button"
private const val FRAME = 16L

/** One press and one set of buttons: what they do while they work, and what a finger on a row shows. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class PartsButtonsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private enum class Kind { PRIMARY, SECONDARY, DESTRUCTIVE, TEXT }

    private var isWorking by mutableStateOf(false)
    private var taps = 0
    private val ring get() = composeRule.onNodeWithTag(WORKING_RING_TEST_TAG, useUnmergedTree = true)
    private val button get() = composeRule.onNodeWithTag(BUTTON)

    @Composable
    private fun AnyButton(
        kind: Kind,
        size: PocketIonButtonSize = PocketIonButtonSize.REGULAR_48,
        text: String = "Save",
        isLoading: Boolean = isWorking,
        isEnabled: Boolean = true,
        workingLabel: String? = null,
        modifier: Modifier = Modifier.testTag(BUTTON),
    ) {
        val icon = Icons.Rounded.Refresh
        val onClick: () -> Unit = { taps += 1 }
        when (kind) {
            Kind.PRIMARY -> PocketIonPrimaryButton(text, onClick, modifier, size, isEnabled, isLoading, workingLabel, icon)
            Kind.SECONDARY -> PocketIonSecondaryButton(text, onClick, modifier, size, isEnabled, isLoading, workingLabel, icon)
            Kind.DESTRUCTIVE ->
                PocketIonDestructiveButton(text, onClick, modifier, size, false, isEnabled, isLoading, workingLabel, icon)
            Kind.TEXT -> PocketIonTextActionButton(
                text, onClick, modifier, size, isEnabled, isLoading = isLoading, workingLabel = workingLabel, leadingIcon = icon,
            )
        }
    }

    private lateinit var page: View

    private fun show(
        fontScale: Float = 1f,
        language: AppLanguage = AppLanguage.ENGLISH,
        content: @Composable () -> Unit,
    ) = composeRule.setContent {
        page = LocalView.current
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
            AntigravityTheme(darkTheme = false, language = language, content = content)
        }
    }

    // --- Size ---

    @Test
    fun everyButtonIsAsBigWorkingAsIdle() = assertSameSizeEverywhere(fontScale = 1f)

    @Test
    fun everyButtonIsAsBigWorkingAsIdleAtTwiceTheTextSize() = assertSameSizeEverywhere(fontScale = 2f)

    private fun assertSameSizeEverywhere(fontScale: Float) {
        show(fontScale) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                forEveryButton { kind, size, name ->
                    AnyButton(kind, size, isLoading = false, modifier = Modifier.testTag("$name-idle"))
                    AnyButton(kind, size, isLoading = true, modifier = Modifier.testTag("$name-working"))
                }
            }
        }
        composeRule.onAllNodesWithTag(WORKING_RING_TEST_TAG, useUnmergedTree = true).fetchSemanticsNodes().let {
            assertEquals(Kind.entries.size * PocketIonButtonSize.entries.size, it.size)
        }
        forEveryButton { _, _, name ->
            assertSameSize(name, bounds(composeRule.onNodeWithTag("$name-idle")), bounds(composeRule.onNodeWithTag("$name-working")))
        }
    }

    private inline fun forEveryButton(action: (Kind, PocketIonButtonSize, String) -> Unit) {
        for (kind in Kind.entries) for (size in PocketIonButtonSize.entries) action(kind, size, "$kind-$size")
    }

    private fun bounds(node: SemanticsNodeInteraction): DpRect = node.getUnclippedBoundsInRoot()

    private fun assertSameSize(what: String, before: DpRect, after: DpRect) {
        assertEquals("$what: width", before.width.value, after.width.value, 0.5f)
        assertEquals("$what: height", before.height.value, after.height.value, 0.5f)
    }

    @Test
    fun theSizeStaysWhenTheRingComes() {
        show { AnyButton(Kind.PRIMARY, text = "Continue with GitHub") }
        val idle = bounds(button)
        workUntilTheRingShows()
        assertSameSize("Continue with GitHub", idle, bounds(button))
    }

    @Test
    fun theHeightsAreTheOnesOfTheStandard() {
        val height = AntigravityDesignTokens.Metrics
        show {
            Column {
                PocketIonDrawnSizeLayout {
                    PocketIonButtonSize.entries.forEach {
                        AnyButton(Kind.PRIMARY, it, modifier = Modifier.testTag("drawn-$it"))
                    }
                }
                AnyButton(Kind.TEXT, PocketIonButtonSize.SMALL_40)
            }
        }
        composeRule.onNodeWithTag("drawn-MEDIUM_56").assertHeightIsEqualTo(height.buttonMediumHeight)
        composeRule.onNodeWithTag("drawn-REGULAR_48").assertHeightIsEqualTo(height.minTouchTarget)
        composeRule.onNodeWithTag("drawn-SMALL_40").assertHeightIsEqualTo(height.buttonSmallHeight)
            .assertTouchHeightIsEqualTo(height.minTouchTarget)
        button.assertTouchHeightIsEqualTo(height.minTouchTarget)
    }

    @Test
    fun aLongLabelStaysOnOneLineAtTheUsualTextSize() {
        show { AnyButton(Kind.PRIMARY, text = LONG_LABEL, modifier = Modifier.width(200.dp).testTag(BUTTON)) }
        button.assertHeightIsEqualTo(48.dp)
    }

    @Test
    fun aLongLabelTakesASecondLineAtTwiceTheTextSize() {
        show(fontScale = 2f) {
            Column {
                AnyButton(Kind.PRIMARY, text = "Save", modifier = Modifier.width(200.dp).testTag("one-line"))
                AnyButton(Kind.PRIMARY, text = LONG_LABEL, modifier = Modifier.width(200.dp).testTag(BUTTON))
            }
        }
        val oneLine = bounds(composeRule.onNodeWithTag("one-line")).height
        val twoLines = bounds(button).height
        assertTrue("$twoLines is not a line more than $oneLine", twoLines > oneLine + 24.dp)
    }

    @Test
    fun aButtonWithTwoLinesKeepsTheCornerOfOneLine() {
        show(fontScale = 2f) {
            Column {
                PocketIonButtonSize.entries.forEach { size ->
                    AnyButton(Kind.PRIMARY, size, text = LONG_LABEL, modifier = Modifier.width(200.dp).testTag("two-lines-$size"))
                }
            }
        }
        val picture = picture()
        val fill = AntigravityDesignTokens.extendedColors(darkTheme = false).monochromeCtaBackground.toArgb()
        for ((size, height) in listOf(
            PocketIonButtonSize.MEDIUM_56 to AntigravityDesignTokens.Metrics.buttonMediumHeight,
            PocketIonButtonSize.REGULAR_48 to AntigravityDesignTokens.Metrics.minTouchTarget,
            PocketIonButtonSize.SMALL_40 to AntigravityDesignTokens.Metrics.buttonSmallHeight,
        )) {
            val place = composeRule.onNodeWithTag("two-lines-$size").fetchSemanticsNode().boundsInRoot
            val corner = with(composeRule.density) { height.toPx() / 2 }
            assertTrue("$size has one line", place.height > corner * 2 + 8)
            // Where the curve of one line has ended the side is straight. A rounder corner would leave this point empty.
            assertEquals("$size", fill, picture.getPixel((place.left + 2).toInt(), (place.top + corner).toInt()))
        }
    }

    // --- Time ---

    @Test
    fun theRingComesAfterTheWaitAndNotBefore() {
        showIdleAndStart()
        advanceBy(UeSpec.Wait.SHOW - 1)
        ring.assertDoesNotExist()
        advanceBy(1 + 3 * FRAME)
        ring.assertExists()
    }

    @Test
    fun quickWorkShowsNoRing() {
        showIdleAndStart()
        advanceBy(250)
        nowWorking(false)
        repeat(60) {
            composeRule.mainClock.advanceTimeByFrame()
            ring.assertDoesNotExist()
        }
    }

    @Test
    fun aRingThatShowsStaysLongEnoughToBeSeen() {
        showIdleAndStart()
        while (!hasRing()) composeRule.mainClock.advanceTimeByFrame()
        val came = composeRule.mainClock.currentTime
        advanceBy(100)
        nowWorking(false)
        advanceBy(came + UeSpec.Wait.HOLD - 1 - composeRule.mainClock.currentTime)
        ring.assertExists()
        advanceBy(1 + AntigravityMotion.Loading.SHOW_FADE_IN_MS + 5 * FRAME)
        ring.assertDoesNotExist()
    }

    @Test
    fun aButtonThatAppearsWorkingHasItsRingAtOnce() {
        composeRule.mainClock.autoAdvance = false
        isWorking = true
        show { AnyButton(Kind.PRIMARY) }
        ring.assertExists()
    }

    private fun showIdleAndStart() {
        composeRule.mainClock.autoAdvance = false
        show { AnyButton(Kind.PRIMARY) }
        composeRule.mainClock.advanceTimeByFrame()
        nowWorking(true)
    }

    /** With a clock that stands still, only an idle main thread hands the change to the page, and a frame draws it. */
    private fun nowWorking(value: Boolean) {
        isWorking = value
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeByFrame()
    }

    private fun workUntilTheRingShows() {
        isWorking = true
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(UeSpec.Wait.SHOW + 3 * FRAME)
        assertTrue(hasRing())
    }

    private fun advanceBy(milliseconds: Long) =
        composeRule.mainClock.advanceTimeBy(milliseconds, ignoreFrameDuration = true)

    private fun hasRing(): Boolean =
        composeRule.onAllNodesWithTag(WORKING_RING_TEST_TAG, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    // --- A button with only a glyph ---

    @Composable
    private fun IconOnlyButton(isLoading: Boolean = isWorking) = PocketIonTopBarIconButton(
        icon = Icons.Rounded.Refresh,
        contentDescription = "Refresh models",
        onClick = { taps += 1 },
        isLoading = isLoading,
        modifier = Modifier.testTag("icon-button"),
    )

    @Test
    fun aGlyphMakesRoomForTheRingAndTheButtonKeepsItsSizeAndItsName() {
        show { IconOnlyButton() }
        val iconButton = composeRule.onNodeWithTag("icon-button")
        val idle = bounds(iconButton)
        iconButton.assertIsEnabled().assert(stateIs(null)).assertContentDescriptionEquals("Refresh models")

        workUntilTheRingShows()
        iconButton.assertIsNotEnabled().assert(stateIs("Working")).assertContentDescriptionEquals("Refresh models").performClick()
        assertSameSize("Refresh models", idle, bounds(iconButton))
        assertEquals(0, taps)

        isWorking = false
        composeRule.waitForIdle()
        advanceBy(UeSpec.Wait.HOLD + AntigravityMotion.Loading.SHOW_FADE_IN_MS + 5 * FRAME)
        assertFalse(hasRing())
        iconButton.assertIsEnabled().performClick()
        assertEquals(1, taps)
    }

    @Test
    fun aGlyphWaitsLikeTheWordsBeforeItsRingComes() {
        composeRule.mainClock.autoAdvance = false
        show { IconOnlyButton() }
        composeRule.mainClock.advanceTimeByFrame()
        nowWorking(true)
        advanceBy(UeSpec.Wait.SHOW - 1)
        ring.assertDoesNotExist()
        advanceBy(1 + 3 * FRAME)
        ring.assertExists()
    }

    // --- Taps ---

    @Test
    fun aTapWhileItWorksDoesNothingAndDoesNotReachTheRowBehind() {
        var rowTaps = 0
        isWorking = true
        show {
            Box(Modifier.fillMaxWidth().height(120.dp).clickable { rowTaps += 1 }.testTag("row")) { AnyButton(Kind.PRIMARY) }
        }
        button.assertIsNotEnabled().performClick()
        assertEquals(0, taps)
        assertEquals(0, rowTaps)

        isWorking = false
        composeRule.waitForIdle()
        button.assertIsEnabled().performClick()
        assertEquals(1, taps)
        assertEquals(0, rowTaps)
    }

    @Test
    fun aListStillScrollsWhenTheFingerStartsOnAWorkingButton() {
        val scroll = ScrollState(0)
        isWorking = true
        show {
            Column(Modifier.height(200.dp).verticalScroll(scroll)) {
                AnyButton(Kind.PRIMARY, PocketIonButtonSize.MEDIUM_56, modifier = Modifier.height(190.dp).testTag(BUTTON))
                Box(Modifier.height(900.dp))
            }
        }
        button.performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        assertTrue(scroll.value > 0)
    }

    // --- TalkBack ---

    private fun stateIs(text: String?) = SemanticsMatcher("state is $text") {
        it.config.getOrElseNullable(SemanticsProperties.StateDescription) { null } == text
    }

    @Test
    fun itKeepsItsNameAndSaysThatItWorks() {
        show {
            Column {
                AnyButton(Kind.PRIMARY)
                AnyButton(Kind.SECONDARY, isLoading = true, workingLabel = "Refreshing…", modifier = Modifier.testTag("own-words"))
            }
        }
        button.assert(stateIs(null)).assertTextEquals("Save")
        workUntilTheRingShows()
        button.assert(stateIs("Working")).assertTextEquals("Save")
        composeRule.onNodeWithTag("own-words").assert(stateIs("Refreshing…")).assertTextEquals("Save")
    }

    @Test
    fun itSaysInChineseThatItWorks() {
        isWorking = true
        show(language = AppLanguage.ZH_HANS) { AnyButton(Kind.PRIMARY, text = "保存") }
        button.assert(stateIs("正在处理")).assertTextEquals("保存")
    }

    @Test
    fun talkBackStillReachesTheNameUnderTheRing() {
        show {
            Column {
                AnyButton(Kind.PRIMARY, isLoading = true)
                IconOnlyButton(isLoading = true)
                Text("Gone", Modifier.alpha(0f))
            }
        }
        assertTrue(talkBackReaches(composeRule.onNodeWithText("Save", useUnmergedTree = true)))
        assertTrue(talkBackReaches(composeRule.onNodeWithContentDescription("Refresh models", useUnmergedTree = true)))
        // What isn't drawn at all is out of its reach, so the two lines above say something.
        assertFalse(talkBackReaches(composeRule.onNodeWithText("Gone", useUnmergedTree = true)))
    }

    private fun talkBackReaches(node: SemanticsNodeInteraction): Boolean {
        val id = node.fetchSemanticsNode().id
        return composeRule.runOnIdle {
            page.accessibilityNodeProvider.createAccessibilityNodeInfo(id)?.isVisibleToUser == true
        }
    }

    // --- Colours ---

    @Test
    fun aWorkingButtonKeepsItsColourAlsoWhenThePageTurnsItOff() {
        show {
            Column {
                AnyButton(Kind.PRIMARY, isLoading = false, modifier = Modifier.testTag("idle"))
                AnyButton(Kind.PRIMARY, isLoading = true, isEnabled = false, modifier = Modifier.testTag("working"))
                AnyButton(Kind.PRIMARY, isLoading = false, isEnabled = false, modifier = Modifier.testTag("off"))
            }
        }
        val idle = fillOf("idle")
        assertEquals(idle, fillOf("working"))
        assertNotEquals(idle, fillOf("off"))
    }

    /** The colour between the left edge and the words. */
    private fun fillOf(tag: String): Int {
        val place = composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        return picture().getPixel((place.left + place.height / 4).toInt(), place.center.y.toInt())
    }

    private fun picture(): Bitmap = composeRule.runOnIdle {
        Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888).also { page.draw(Canvas(it)) }
    }

    // --- The press ---

    @Test
    fun aPressedRowShowsTheRippleAndDoesNotShrink() {
        show {
            PocketIonListRow(
                title = "Appearance",
                onClick = {},
                segmentPosition = PocketIonSegmentedPosition.SINGLE,
                modifier = Modifier.testTag("row"),
            )
        }
        val row = composeRule.onNodeWithTag("row")
        val title = composeRule.onNodeWithText("Appearance", useUnmergedTree = true)
        val idleBounds = bounds(title)
        assertEquals(0, pressedRipples())

        composeRule.mainClock.autoAdvance = false
        row.performTouchInput { down(center) }
        advanceBy(600)

        assertEquals(idleBounds, bounds(title))
        assertEquals("nothing answers the finger", 1, pressedRipples())
        row.performTouchInput { up() }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeByFrame()
        // The system lets go of its ripple a moment later, on the phone's own clock.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        assertEquals(0, pressedRipples())
    }

    /** The system draws its ripple only on the phone's own canvas, so a picture can't show it here. Its state can. */
    private fun pressedRipples(): Int = composeRule.runOnIdle {
        page.rootView.withDescendants().count { view ->
            (view.background as? RippleDrawable)?.state?.contains(android.R.attr.state_pressed) == true
        }
    }

    private fun View.withDescendants(): Sequence<View> =
        sequenceOf(this) + ((this as? ViewGroup)?.children.orEmpty()).flatMap { it.withDescendants() }

    // --- Where the app uses them ---

    private fun waitingStep(requested: RequestedInteraction) = CascadeStep(
        cascadeId = "demo-chat",
        stepIndex = 7,
        type = CortexStepType.GENERIC,
        status = CortexStepStatus.WAITING,
        requestedInteraction = requested,
    )

    @Test
    fun allowKeepsItsNameAndItsSizeWhileTheAnswerIsOnItsWay() =
        assertRingInTheTappedAnswer(isDenying = false, tapped = "allow", name = "Allow", state = "Allowing…", other = "deny")

    @Test
    fun denyKeepsItsNameAndItsSizeWhileTheAnswerIsOnItsWay() =
        assertRingInTheTappedAnswer(isDenying = true, tapped = "deny", name = "Deny", state = "Denying…", other = "allow")

    private fun assertRingInTheTappedAnswer(isDenying: Boolean, tapped: String, name: String, state: String, other: String) {
        val requested = RequestedInteraction(
            kind = RequestedInteraction.MemberKind.PERMISSION,
            permission = PermissionInteractionSpec(action = "command", target = "echo hello"),
            rawMemberKey = "permission",
        )
        var answers = 0
        show {
            GenericFallbackInteractionCard(
                step = waitingStep(requested),
                requested = requested,
                isSubmitting = isWorking,
                isDenying = isDenying,
                onResolve = { answers += 1 },
            )
        }
        val tappedButton = composeRule.onNodeWithTag("btn-generic-gate-$tapped-7")
        val otherButton = composeRule.onNodeWithTag("btn-generic-gate-$other-7")
        val idle = bounds(tappedButton)
        workUntilTheRingShows()
        // One ring only: `ring` fails when there are two.
        assertTrue(place(tappedButton).contains(place(ring).center))
        tappedButton.assertIsNotEnabled().assert(stateIs(state)).assertTextEquals(name).performClick()
        otherButton.assertIsNotEnabled().assert(stateIs(null)).performClick()
        composeRule.onNodeWithText(state).assertDoesNotExist()
        assertSameSize(name, idle, bounds(tappedButton))
        assertEquals(0, answers)
    }

    private fun place(node: SemanticsNodeInteraction) = node.fetchSemanticsNode().boundsInRoot

    @Test
    fun submittingAnAnswerPutsTheRingInItsButton() {
        val requested = RequestedInteraction(
            kind = RequestedInteraction.MemberKind.ASK_QUESTION,
            askQuestion = AskQuestionInteractionSpec(question = "Which colour?", options = listOf("Blue (recommended)", "Gold")),
            rawMemberKey = "askQuestion",
        )
        show {
            DockedAgentQuestionPanel(
                step = waitingStep(requested),
                requested = requested,
                onSubmit = {},
                isSubmitting = isWorking,
            )
        }
        val submit = composeRule.onNodeWithTag("q-btn-next")
        val idle = bounds(submit)
        workUntilTheRingShows()
        submit.assertIsNotEnabled().assert(stateIs("Working")).assertTextEquals("Submit")
        assertSameSize("Submit", idle, bounds(submit))
    }

    @Test
    fun theApprovalCheckKeepsItsWordsBesideTheRing() {
        var progress by mutableStateOf<ApprovalCheckProgress?>(null)
        var checks = 0
        show {
            ApprovalCheckButton(
                connectionLostText = null,
                progress = progress,
                lang = AppLanguage.ENGLISH,
                computer = "MacBook Pro",
                onCheck = { checks += 1 },
            )
        }
        val line = composeRule.onNodeWithTag("btn-chat-check-approval")
        line.assertHeightIsEqualTo(48.dp).assertTextEquals("Approval unconfirmed · Check status").performClick()
        assertEquals(1, checks)

        progress = ApprovalCheckProgress(isChecking = true)
        composeRule.waitForIdle()
        line.assertHeightIsEqualTo(48.dp).assertIsNotEnabled().assertTextEquals("Checking approval…").performClick()
        assertEquals(1, checks)
    }

    @Composable
    private fun Banner() = ChatBannerContent(text = LONG_MESSAGE, textColor = Color.Black, mark = {}) {
        PocketIonTextActionButton("Retry", {}, Modifier.testTag("banner-retry"))
        ChatBannerCloseButton({}, Modifier.testTag("banner-dismiss"))
    }

    @Test
    fun theButtonsOfABannerStandBesideItsWords() {
        show { Banner() }
        val words = bounds(composeRule.onNodeWithText(LONG_MESSAGE))
        listOf("banner-retry", "banner-dismiss").forEach {
            assertTrue(it, bounds(composeRule.onNodeWithTag(it)).left >= words.right)
        }
    }

    @Test
    fun atTwiceTheTextSizeTheButtonsOfABannerStandUnderItsWords() {
        show(fontScale = 2f) { Banner() }
        val words = bounds(composeRule.onNodeWithText(LONG_MESSAGE))
        assertTrue("the words have only ${words.width}", words.width > 300.dp)
        composeRule.onNodeWithTag("banner-retry").assertTextEquals("Retry")
        composeRule.onNodeWithTag("banner-dismiss").assertContentDescriptionEquals("Close")
        listOf("banner-retry", "banner-dismiss").forEach { tag ->
            val place = bounds(composeRule.onNodeWithTag(tag))
            assertTrue("$tag is not under the words", place.top >= words.bottom)
            assertTrue("$tag leaves the page", place.right <= 412.dp)
        }
    }

    private fun failedSend(cascadeId: String) = FailedSendRequest(
        cascadeId = cascadeId,
        stepIndex = 0,
        message = "Check the nightly build",
        errorMessage = "MacBook Pro is offline",
    )

    /** The page says in red what failed. Its buttons are the usual ones: a quiet Retry, and Delete without a fill. */
    private fun assertUsualButtons(retry: String, delete: String) {
        val retryPlace = bounds(composeRule.onNodeWithTag(retry))
        val deletePlace = bounds(composeRule.onNodeWithTag(delete))
        assertEquals(retryPlace.height.value, deletePlace.height.value, 0.5f)
        assertEquals(retryPlace.top.value, deletePlace.top.value, 0.5f)
        assertNotEquals(AntigravityDesignTokens.extendedColors(darkTheme = false).statusError.toArgb(), fillOf(retry))
    }

    @Test
    fun aFailedMessageHasTheUsualButtons() {
        val tapped = mutableListOf<String>()
        show {
            UserInputStepView(
                step = CascadeStep(
                    cascadeId = "demo-chat",
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Check the nightly build",
                ),
                failedSend = failedSend("demo-chat"),
                onRetryFailedSend = { tapped += "retry" },
                onDismissFailedSend = { tapped += "delete" },
            )
        }
        assertUsualButtons("btn-user-failed-retry", "btn-user-failed-dismiss")
        composeRule.onNodeWithTag("btn-user-failed-retry").assertTextEquals("Retry").performClick()
        composeRule.onNodeWithTag("btn-user-failed-dismiss").assertTextEquals("Delete").performClick()
        composeRule.runOnIdle { assertEquals(listOf("retry", "delete"), tapped) }
    }

    @Test
    fun aFailedMessageOnAnEmptyPageHasTheUsualButtons() {
        val storage = InMemoryProjectionStorage()
        val coordinator = AntigravityCoreCoordinator(
            projectionStorage = storage,
            autoPreloadConversations = false,
            enableForegroundHeartbeatLoop = false,
        )
        try {
            coordinator.isVerificationMode = false
            runBlocking {
                storage.saveFailedSend(failedSend("demo-chat"))
                coordinator.hydratePersistedDeliveryState()
                // The message comes back with a bubble. Without one, on screen or stored, the page has only the card.
                storage.saveSteps("demo-chat", emptyList())
            }
            coordinator.chatStore.setActiveCascade("demo-chat")
            coordinator.chatStore.seedFixtureSteps(mapOf("demo-chat" to emptyList()), questions = emptyList())
            show {
                CascadeChatScreen(
                    coordinator = coordinator,
                    onBack = {},
                    onOpenDiffReview = {},
                    onOpenPlanReview = {},
                    onOpenAddContext = {},
                    onOpenModelAndMode = {},
                    onOpenOverview = {},
                    onOpenSideQuestion = {},
                    onOpenSwarmBoard = {},
                    onOpenVoiceMode = {},
                    onBiometricPrompt = { _, _ -> },
                )
            }
            assertUsualButtons("btn-empty-failed-retry", "btn-empty-failed-dismiss")
            composeRule.onNodeWithTag("btn-empty-failed-retry").assertIsEnabled().assertTextEquals("Retry")
            composeRule.onNodeWithTag("btn-empty-failed-dismiss").assertIsEnabled().assertTextEquals("Delete")
        } finally {
            runBlocking { coordinator.close() }
        }
    }

    private fun automation(section: AutomationSectionKind, isRunning: Boolean = false, error: String? = null) = AutomationItem(
        id = "$section-$isRunning-$error",
        title = "Nightly check",
        projectSlug = "acme/pocketion",
        scheduleSummary = "Every day",
        section = section,
        nextRunText = "",
        lastRunText = "",
        isRunningNow = isRunning,
        lastError = error,
    )

    @Test
    fun theButtonsOfAnAutomationFitOnASmallPhone() = assertAutomationButtonsFit(AppLanguage.ENGLISH, 1f)

    @Test
    fun theButtonsOfAnAutomationFitOnASmallPhoneInChinese() = assertAutomationButtonsFit(AppLanguage.ZH_HANS, 1f)

    @Test
    fun theButtonsOfAnAutomationFitOnASmallPhoneAtTwiceTheTextSize() = assertAutomationButtonsFit(AppLanguage.ENGLISH, 2f)

    private fun assertAutomationButtonsFit(language: AppLanguage, fontScale: Float) {
        val items = listOf(
            automation(AutomationSectionKind.PAUSED) to listOf("Turn on" to "开启", "Edit" to "编辑"),
            automation(AutomationSectionKind.SCHEDULED) to listOf("Run now" to "立即运行"),
            automation(AutomationSectionKind.SCHEDULED, isRunning = true) to listOf("Open run" to "查看运行", "Cancel" to "取消"),
            automation(AutomationSectionKind.SCHEDULED, error = "Stopped") to listOf("Retry" to "重试", "Edit" to "编辑"),
        )
        var shown by mutableStateOf(items.first().first)
        show(fontScale, language) {
            Box(Modifier.width(328.dp)) {
                InChatAutomationCard(shown, "Studio Mac", language, {}, {}, {}, {}, {}, {})
            }
        }
        for ((item, labels) in items) {
            shown = item
            composeRule.waitForIdle()
            var end = 0.dp
            for ((english, chinese) in labels) {
                val label = if (language == AppLanguage.ENGLISH) english else chinese
                val place = bounds(composeRule.onNodeWithText(label))
                assertTrue("$label starts at ${place.left}, before the one beside it ends at $end", place.left >= end)
                assertTrue("$label ends at ${place.right}", place.right <= 314.dp)
                assertTrue("$label is ${place.height} high", place.height >= 40.dp)
                end = place.right
            }
            if (item.isEnabled && !item.isRunningNow && item.lastError == null) {
                val switch = bounds(composeRule.onNode(isToggleable()))
                assertTrue("The switch is at ${switch.left}..${switch.right}", switch.left >= end && switch.right <= 314.dp)
            }
        }
    }

    private companion object {
        const val LONG_LABEL = "Continue with GitHub"
        const val LONG_MESSAGE = "Couldn't load the older messages of this conversation"
    }
}
