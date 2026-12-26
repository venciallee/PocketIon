package dev.antigravity.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.ui.chat.ComposerAttachmentsStrip
import dev.antigravity.android.ui.chat.LocalKnownCommands
import dev.antigravity.android.ui.chat.SlashCommandHighlightVisualTransformation
import dev.antigravity.android.ui.chat.UserInputStepView
import dev.antigravity.android.ui.chat.UserPromptInlineText
import dev.antigravity.shared.domain.FailedSendRequest
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.KnownCommands
import dev.antigravity.shared.model.MissingSkill
import dev.antigravity.shared.model.PromptCapsule
import dev.antigravity.shared.model.SemanticIcon
import dev.antigravity.shared.model.SlashCommandCategory
import dev.antigravity.shared.model.SlashCommandItem
import dev.antigravity.shared.model.StepMediaAttachment
import dev.antigravity.shared.model.UeSpec
import dev.antigravity.shared.model.UserPromptCapsuleParser
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What you add to a message is a quiet chip in the box, and part of the sentence once it is sent. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class MessageChipsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var view: View
    private var canvas = Color.Unspecified
    private var fill = Color.Unspecified

    private fun show(
        dark: Boolean = false,
        language: AppLanguage = AppLanguage.ENGLISH,
        fontScale: Float = 1f,
        reducedMotion: Boolean = false,
        content: @Composable () -> Unit,
    ) {
        composeRule.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AntigravityTheme(darkTheme = dark, language = language, reducedMotionOverride = reducedMotion) {
                    canvas = LocalPocketIonStyle.current.colors.canvasObsidian
                    fill = LocalPocketIonStyle.current.glass.nestedChipFill
                    Box(Modifier.fillMaxWidth().background(canvas).padding(16.dp)) { content() }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun bounds(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()

    private fun picture(): Bitmap = composeRule.runOnIdle {
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
    }

    private fun assertColour(what: String, expected: Color, actual: Int) {
        val wanted = expected.toArgb()
        val isClose = listOf(16, 8, 0).all { abs((wanted shr it and 0xFF) - (actual shr it and 0xFF)) <= 2 }
        assertTrue("$what: ${Integer.toHexString(actual)} instead of ${Integer.toHexString(wanted)}", isClose)
    }

    private fun file(name: String) = ComposerAttachmentChip(
        id = name,
        kind = ComposerAttachmentChip.Kind.FILE_MENTION,
        label = name,
    )

    /** The left edge of the chip in the middle of its height, from outside to inside. */
    private fun assertQuiet() {
        val chip = bounds("composer-workflow-chip")
        val picture = picture()
        val density = view.resources.displayMetrics.density
        val y = ((chip.top + chip.bottom) / 2).value * density
        val left = (chip.left.value * density).toInt()
        val quiet = fill.copy(alpha = 1f).let { ink ->
            Color(
                red = ink.red * fill.alpha + canvas.red * (1 - fill.alpha),
                green = ink.green * fill.alpha + canvas.green * (1 - fill.alpha),
                blue = ink.blue * fill.alpha + canvas.blue * (1 - fill.alpha),
            )
        }
        assertColour("beside the chip", canvas, picture.getPixel(left - 2, y.toInt()))
        (0..6).forEach { assertColour("$it px inside", quiet, picture.getPixel(left + it, y.toInt())) }
        assertEquals("32 high", UeSpec.Button.CHIP.toFloat(), (chip.bottom - chip.top).value, 0.5f)
    }

    @Test
    fun aCommandInTheBoxHasNoBorderAndNoBlueLight() {
        show { ComposerAttachmentsStrip(emptyList(), onRemoveChip = {}, commands = listOf("/automation")) }
        assertQuiet()
    }

    @Test
    fun aCommandInTheBoxHasNoBorderAndNoBlueDark() {
        show(dark = true) { ComposerAttachmentsStrip(emptyList(), onRemoveChip = {}, commands = listOf("/automation")) }
        assertQuiet()
    }

    @Test
    fun onlyTheCrossRemovesAndSaysWhat() {
        var removed = 0
        show {
            ComposerAttachmentsStrip(
                chips = listOf(file("main.go")),
                onRemoveChip = {},
                commands = listOf("/automation"),
                onRemoveCommand = { removed += 1 },
            )
        }
        composeRule.onNodeWithContentDescription("Remove main.go").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("/automation, command").performClick()
        composeRule.runOnIdle { assertEquals("the name does nothing", 0, removed) }

        val cross = composeRule.onNodeWithContentDescription("Remove /automation")
        val touch = cross.fetchSemanticsNode().touchBoundsInRoot
        assertTrue("$touch", touch.width >= 48f * 2 && touch.height >= 48f * 2)
        cross.performClick()
        composeRule.runOnIdle { assertEquals(1, removed) }
    }

    @Test
    fun theChipIsReadInChinese() {
        show(language = AppLanguage.ZH_HANS) {
            ComposerAttachmentsStrip(emptyList(), onRemoveChip = {}, commands = listOf("/automation"))
        }
        composeRule.onNodeWithContentDescription("/automation，命令").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("移除 /automation").assertIsDisplayed()
    }

    @Test
    fun chipsWrapWithLargeTextAndKeepEnoughOfTheirNames() {
        val longName = "a-very-long-name-of-a-file-that-never-fits-into-one-line-of-the-box.go"
        show(fontScale = 2f) {
            ComposerAttachmentsStrip(listOf(file(longName)), onRemoveChip = {}, commands = listOf("/automation"))
        }
        val command = bounds("composer-workflow-chip")
        val name = composeRule.onNodeWithText(longName, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val shortName = composeRule.onNodeWithText("/automation", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("the file is on a line of its own", name.top >= command.bottom + UeSpec.Distance.INLINE.dp)
        assertTrue("nothing is wider than the box", name.right <= (412 - 16).dp)
        // "/automation" has 11 characters.
        val twelve = (shortName.right - shortName.left) * (UeSpec.Limit.CHIP_NAME / 11f)
        assertTrue("at least 12 characters", name.right - name.left >= twelve)
    }

    @Test
    fun manyFilesScrollAndLeaveRoomForTheText() {
        var files by mutableStateOf((1..12).map { file("a-file-with-a-long-name-$it.go") })
        show {
            Column {
                ComposerAttachmentsStrip(files, onRemoveChip = {})
                Box(Modifier.size(1.dp).testTag("text"))
            }
        }
        val height = (bounds("text").top - 16.dp).value
        val lines = UeSpec.Limit.CHIP_LINES
        val line = (UeSpec.Button.CHIP + UeSpec.Distance.INLINE).toFloat()
        assertTrue("$height is more than $lines lines, less than ${lines + 1}", height > lines * line && height < (lines + 1) * line)
        composeRule.onNodeWithContentDescription("Remove a-file-with-a-long-name-1.go").assertIsDisplayed()

        composeRule.runOnIdle { files = files + file("the-new-one.go") }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Remove the-new-one.go").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Remove a-file-with-a-long-name-1.go").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aRemovedChipIsGoneWithReduceMotionToo() {
        var command by mutableStateOf<String?>("/automation")
        show(reducedMotion = true) { ComposerAttachmentsStrip(emptyList(), onRemoveChip = {}, commands = listOfNotNull(command)) }
        composeRule.runOnIdle { command = null }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-workflow-chip").assertDoesNotExist()
    }

    private val skill = KnownCommands.of(
        listOf(
            SlashCommandItem(
                command = "/release-notes",
                title = "release-notes",
                summary = "Writes the release notes",
                icon = SemanticIcon.COMMAND_CUSTOM_SKILL,
                category = SlashCommandCategory.CUSTOM_SKILL,
            ),
        ),
    )

    @Test
    fun severalPickedCommandsStandBesideEachOtherAndASkillGoesByItsName() {
        val removed = mutableListOf<String>()
        show {
            CompositionLocalProvider(LocalKnownCommands provides skill) {
                ComposerAttachmentsStrip(
                    chips = emptyList(),
                    onRemoveChip = {},
                    commands = listOf("/automation", "/release-notes"),
                    onRemoveCommand = { removed += it },
                )
            }
        }
        composeRule.onNodeWithContentDescription("/automation, command").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("release-notes, skill").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Remove release-notes").performClick()
        composeRule.runOnIdle { assertEquals(listOf("/release-notes"), removed) }
    }

    @Test
    fun aNameIsNeverBrokenOverTwoLines() {
        val name = "/check-the-release-notes"
        // Its glyph always stands in front of it, and the line may only end before that.
        val glyph = "\uFFFC"
        val message = glyph + PromptCapsule.WORD_JOINER + PromptCapsule.ofCommand(name)!!.unbrokenLabel
        val whole = mutableListOf<Boolean>()
        show {
            val measurer = rememberTextMeasurer()
            val style = LocalPocketIonStyle.current.typography.bodyLarge
            // At every width that has room for the name, it stands on one line.
            val narrowest = measurer.measure(message, style).size.width
            for (width in narrowest..narrowest * 2 step 16) {
                val text = "Please $message now"
                val layout = measurer.measure(text, style, constraints = Constraints(maxWidth = width))
                val first = layout.getLineForOffset(text.indexOf(glyph))
                whole += first == layout.getLineForOffset(text.indexOf(" now") - 1)
            }
        }
        assertTrue("$whole", whole.isNotEmpty() && whole.all { it })
    }

    @Composable
    private fun Sent(text: String, tag: String) {
        UserPromptInlineText(
            parsed = UserPromptCapsuleParser.parse(promptText = text, attachedMentions = emptyList()),
            modifier = Modifier.testTag(tag),
        )
    }

    private fun assertSameHeight(fontScale: Float) {
        show(fontScale = fontScale) {
            Box {
                Sent("/release-notes for two", "with")
                Sent("Notes for two", "without")
            }
        }
        val with = bounds("with").let { it.bottom - it.top }
        val without = bounds("without").let { it.bottom - it.top }
        assertEquals(without.value, with.value, 0.5f)
    }

    @Test
    fun aMessageWithASkillIsAsHighAsOneWithout() = assertSameHeight(fontScale = 1f)

    @Test
    fun aMessageWithASkillIsAsHighAsOneWithoutWithLargeText() = assertSameHeight(fontScale = 2f)

    @Test
    fun aSentCommandHasNoFill() {
        show { Sent("/plan the release", "with") }
        val line = bounds("with")
        val picture = picture()
        val density = view.resources.displayMetrics.density
        val top = (line.top.value * density).toInt()
        val left = (line.left.value * density).toInt()
        // A box would fill the corner of the line, a glyph and letters leave it free.
        (0..3).forEach { assertColour("the corner of the line", canvas, picture.getPixel(left + it, top + 1)) }
    }

    @Test
    fun whatIsTypedIsBlueWithoutAFill() {
        val blue = Color(0xFF0A60FF)
        val shown = SlashCommandHighlightVisualTransformation(blue).filter(AnnotatedString("/plan with @main.go now")).text
        assertEquals("/plan with @main.go now", shown.text)
        assertEquals(listOf("/plan", "@main.go"), shown.spanStyles.map { shown.text.substring(it.start, it.end) })
        shown.spanStyles.forEach {
            assertEquals(blue, it.item.color)
            assertEquals(Color.Unspecified, it.item.background)
        }
    }

    @Test
    fun aSentFileIsAWordOfTheMessageWithoutABox() {
        show {
            UserInputStepView(
                step = CascadeStep(
                    cascadeId = "cas-1",
                    stepIndex = 0,
                    type = CortexStepType.USER_INPUT,
                    status = CortexStepStatus.DONE,
                    userInput = "Look at this",
                    attachedMedia = listOf(
                        StepMediaAttachment(id = "1", label = "main.go", mimeType = "text/x-go", uri = "file:///Users/dev/main.go"),
                    ),
                ),
            )
        }
        val file = composeRule.onNodeWithTag("step-user-file-main.go", useUnmergedTree = true)
        file.assertIsDisplayed()
        val touch = file.fetchSemanticsNode().touchBoundsInRoot
        assertTrue("$touch", touch.height >= 48f * 2)
        val line = file.getUnclippedBoundsInRoot()
        assertTrue("as high as a line, not as a chip", line.bottom - line.top < UeSpec.Button.CHIP.dp)
    }

    private fun showFailed(language: AppLanguage, onEdit: () -> Unit) = show(language = language) {
        UserInputStepView(
            step = CascadeStep(
                cascadeId = "cas-1",
                stepIndex = 0,
                type = CortexStepType.USER_INPUT,
                status = CortexStepStatus.DONE,
                userInput = "/release-notes for two",
            ),
            failedSend = FailedSendRequest(
                cascadeId = "cas-1",
                stepIndex = 0,
                message = "/release-notes for two",
                errorMessage = MissingSkill.reason("/release-notes"),
            ),
            onEditFailedSend = onEdit,
        )
    }

    @Test
    fun aMessageWhoseSkillIsGoneSaysSoAndCanBeEdited() {
        var edited = 0
        showFailed(AppLanguage.ENGLISH) { edited += 1 }
        composeRule.onNodeWithText("Couldn’t find /release-notes").assertIsDisplayed()
        composeRule.onNodeWithTag("btn-user-failed-retry").assertDoesNotExist()
        composeRule.onNodeWithTag("btn-user-failed-edit").performClick()
        composeRule.runOnIdle { assertEquals(1, edited) }
    }

    @Test
    fun aMissingSkillIsSaidInChinese() {
        showFailed(AppLanguage.ZH_HANS) {}
        composeRule.onNodeWithText("没有找到 /release-notes").assertIsDisplayed()
        composeRule.onNodeWithText("编辑").assertIsDisplayed()
    }
}
