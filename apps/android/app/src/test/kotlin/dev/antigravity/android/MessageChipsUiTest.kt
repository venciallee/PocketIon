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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.antigravity.android.core.ui.theme.AntigravityTheme
import dev.antigravity.android.core.ui.theme.LocalPocketIonStyle
import dev.antigravity.android.ui.chat.ComposerAttachmentsStrip
import dev.antigravity.android.ui.chat.ComposerInlineTextField
import dev.antigravity.android.ui.chat.InlineNameVisualTransformation
import dev.antigravity.android.ui.chat.LocalKnownCommands
import dev.antigravity.android.ui.chat.UserInputStepView
import dev.antigravity.android.ui.chat.UserPromptInlineText
import dev.antigravity.shared.domain.FailedSendRequest
import dev.antigravity.shared.model.AppLanguage
import dev.antigravity.shared.model.CascadeStep
import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ComposerDraft
import dev.antigravity.shared.model.ComposerDraftPart
import dev.antigravity.shared.model.ComposerNameRef
import dev.antigravity.shared.model.CortexStepStatus
import dev.antigravity.shared.model.CortexStepType
import dev.antigravity.shared.model.KnownCommands
import dev.antigravity.shared.model.MessageDeliveryStrategy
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * What you name is a word of the sentence: inline grey capsules in the composer,
 * phone media/files/long-text above the text with `✕`, and clean inline names once sent.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xhdpi")
class MessageChipsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var view: View
    private var canvas = Color.Unspecified
    private var ink = Color.Unspecified
    private var fill = Color.Unspecified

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

    private fun show(
        dark: Boolean = false,
        language: AppLanguage = AppLanguage.ENGLISH,
        fontScale: Float = 1f,
        reducedMotion: Boolean = false,
        content: @Composable () -> Unit,
    ) {
        composeRule.setContent {
            view = LocalView.current
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, fontScale),
                LocalKnownCommands provides skill,
            ) {
                AntigravityTheme(darkTheme = dark, language = language, reducedMotionOverride = reducedMotion) {
                    canvas = LocalPocketIonStyle.current.colors.canvasObsidian
                    ink = LocalPocketIonStyle.current.colors.inkReading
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
        val isClose = listOf(16, 8, 0).all { abs((wanted shr it and 0xFF) - (actual shr it and 0xFF)) <= 3 }
        assertTrue("$what: ${Integer.toHexString(actual)} instead of ${Integer.toHexString(wanted)}", isClose)
    }

    /** Phone-attached file (above-text strip with ✕). */
    private fun phoneFile(name: String) = ComposerAttachmentChip(
        id = name,
        kind = ComposerAttachmentChip.Kind.PDF_DOCUMENT,
        label = name,
    )

    private fun photoChip(name: String = "photo.jpg") = ComposerAttachmentChip(
        id = "img-$name",
        kind = ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
        label = name,
        targetUri = "attachment://photo/img-$name/$name",
        mimeType = "image/png",
        // Valid 1x1 PNG so the thumbnail tile renders above the text.
        inlinePayload = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
    )

    private fun commandRef(token: String) = ComposerNameRef.fromCommandToken(token, skill)!!

    // MARK: Inline names in the composer

    private fun assertInlineCapsuleQuiet(dark: Boolean) {
        val draft = ComposerDraft.of(
            listOf(
                ComposerDraftPart.Text("文档 "),
                ComposerDraftPart.Name(commandRef("/browser")),
            ),
        )
        show(dark = dark) {
            Column {
                ComposerAttachmentsStrip(chips = emptyList(), onRemoveChip = {})
                ComposerInlineTextField(
                    draft = draft,
                    selection = TextRange(draft.toInlineTextSnapshot().text.length),
                    onDraftAndSelectionChange = { _, _ -> },
                    isExpanded = false,
                    minHeight = 24.dp,
                    placeholder = "Ask anything",
                    focusRequester = remember { FocusRequester() },
                    knownCommands = skill,
                    testTagName = "composer-text-input",
                )
            }
        }
        val input = bounds("composer-text-input")
        val bmp = picture()
        val density = view.resources.displayMetrics.density
        val alpha = if (dark) 0.12f else 0.07f
        val expectedGrey = Color(
            red = ink.red * alpha + canvas.red * (1f - alpha),
            green = ink.green * alpha + canvas.green * (1f - alpha),
            blue = ink.blue * alpha + canvas.blue * (1f - alpha),
        )
        val expectedArgb = expectedGrey.toArgb()
        val leftPx = (input.left.value * density).toInt().coerceAtLeast(0)
        val rightPx = (input.right.value * density).toInt().coerceAtMost(bmp.width - 1)
        val topPx = (input.top.value * density).toInt().coerceAtLeast(0)
        val bottomPx = (input.bottom.value * density).toInt().coerceAtMost(bmp.height - 1)

        var capsulePixels = 0
        var blueLabelPixels = 0
        // Measure grey capsule pixels across the entire inline field, and verify zero blue tint on
        // the label text / background to the right of the `/browser` globe glyph.
        val labelLeftPx = leftPx + ((36f + UeSpec.Chip.IN_BOX_SIDE + UeSpec.Chip.IN_MESSAGE + UeSpec.Chip.IN_MESSAGE_GAP + 6f) * density).toInt()
        for (y in topPx..bottomPx) {
            for (x in leftPx..rightPx) {
                val px = bmp.getPixel(x, y)
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                if (x >= labelLeftPx && b - r > 50) blueLabelPixels += 1
                val matchesGrey = abs(r - ((expectedArgb shr 16) and 0xFF)) <= 4 &&
                    abs(g - ((expectedArgb shr 8) and 0xFF)) <= 4 &&
                    abs(b - (expectedArgb and 0xFF)) <= 4
                if (matchesGrey) capsulePixels += 1
            }
        }
        assertTrue("Expected inline grey capsule fill pixels in $dark mode, got $capsulePixels", capsulePixels > 40)
        assertEquals("Picked inline name label/fill must not be blue", 0, blueLabelPixels)
    }

    @Test
    fun midSentenceCommandIsOneInlineGreyCapsuleWithNoRowAboveLight() = assertInlineCapsuleQuiet(dark = false)

    @Test
    fun midSentenceCommandIsOneInlineGreyCapsuleWithNoRowAboveDark() = assertInlineCapsuleQuiet(dark = true)

    @Test
    fun compactAndBrowserInOneSentenceRenderIdenticallyInline() {
        val draft = ComposerDraft.of(
            listOf(
                ComposerDraftPart.Name(commandRef("/compact")),
                ComposerDraftPart.Text(" summarize "),
                ComposerDraftPart.Name(commandRef("/browser")),
            ),
        )
        val snap = draft.toInlineTextSnapshot()
        val vt = InlineNameVisualTransformation(
            snapshot = snap,
            cursorOffset = snap.text.length,
            isComposing = false,
            accentColor = Color(0xFF0A60FF),
        )
        val (_, spans) = vt.buildTransformed(snap.text)
        assertEquals(2, spans.size)
        assertEquals("/compact", spans[0].ref.label)
        assertEquals("/browser", spans[1].ref.label)
        assertEquals(
            "Both commands produce the same spacer framing",
            spans[0].transformedEndExclusive - spans[0].transformedStart - "/compact".length,
            spans[1].transformedEndExclusive - spans[1].transformedStart - "/browser".length,
        )
    }

    private fun assertComposerLineHeightMatchesPlain(fontScale: Float) {
        val withName = ComposerDraft.of(
            listOf(
                ComposerDraftPart.Text("文档 "),
                ComposerDraftPart.Name(commandRef("/browser")),
            ),
        )
        val plain = ComposerDraft.plain("文档 browser")
        show(fontScale = fontScale) {
            Column {
                ComposerInlineTextField(
                    draft = withName,
                    selection = TextRange(withName.toInlineTextSnapshot().text.length),
                    onDraftAndSelectionChange = { _, _ -> },
                    isExpanded = false,
                    minHeight = 1.dp,
                    placeholder = null,
                    focusRequester = remember { FocusRequester() },
                    knownCommands = skill,
                    testTagName = "composer-with-name",
                )
                ComposerInlineTextField(
                    draft = plain,
                    selection = TextRange(plain.toInlineTextSnapshot().text.length),
                    onDraftAndSelectionChange = { _, _ -> },
                    isExpanded = false,
                    minHeight = 1.dp,
                    placeholder = null,
                    focusRequester = remember { FocusRequester() },
                    knownCommands = skill,
                    testTagName = "composer-plain",
                )
            }
        }
        val hWith = bounds("composer-with-name").let { it.bottom - it.top }
        val hPlain = bounds("composer-plain").let { it.bottom - it.top }
        assertEquals("Line height at fontScale=$fontScale", hPlain.value, hWith.value, 0.5f)
    }

    @Test
    fun composerLineWithInlineNameHasSameHeightAsPlain() = assertComposerLineHeightMatchesPlain(fontScale = 1f)

    @Test
    fun composerLineWithInlineNameHasSameHeightAsPlainAtLargeText() = assertComposerLineHeightMatchesPlain(fontScale = 2f)

    @Test
    fun pinyinCompositionBeforeAndAfterInlineNameLosesNothing() {
        // 1. Pinyin composing "wen'dang" -> never triggers name conversion
        val s0 = ComposerDraft.EMPTY.toInlineTextSnapshot()
        val composing1 = ComposerDraft.applyInlineEdit(
            previous = s0,
            previousSelectionStart = 0,
            previousSelectionEnd = 0,
            nextText = "wen'dang",
            nextSelectionStart = 8,
            nextSelectionEnd = 8,
            isComposing = true,
            known = skill,
        )
        assertFalse(composing1.draft.hasNames)

        // 2. Commit Chinese "文档 " and type "/bro", then pick /browser
        val committed1 = ComposerDraft.applyInlineEdit(
            previous = composing1.snapshot,
            previousSelectionStart = 8,
            previousSelectionEnd = 8,
            nextText = "文档 /bro",
            nextSelectionStart = 7,
            nextSelectionEnd = 7,
            isComposing = false,
            known = skill,
        )
        val picked = ComposerDraft.pickingInInlineText(
            snapshot = committed1.snapshot,
            start = 3,
            endExclusive = 7,
            name = commandRef("/browser"),
        )
        assertEquals("文档 /browser ", picked.draft.plainText)
        assertEquals(1, picked.snapshot.spans.size)

        // 3. Pinyin composing after the inline name ("cha'kan") -> inline name stays intact
        val composing2 = ComposerDraft.applyInlineEdit(
            previous = picked.snapshot,
            previousSelectionStart = picked.selectionEnd,
            previousSelectionEnd = picked.selectionEnd,
            nextText = picked.snapshot.text + "cha'kan",
            nextSelectionStart = picked.snapshot.text.length + 7,
            nextSelectionEnd = picked.snapshot.text.length + 7,
            isComposing = true,
            known = skill,
        )
        assertEquals(1, composing2.snapshot.spans.size)
        assertEquals("/browser", composing2.snapshot.spans[0].ref.label)

        // 4. Commit Chinese "查看" -> full sentence preserved in exact order
        val committed2 = ComposerDraft.applyInlineEdit(
            previous = composing2.snapshot,
            previousSelectionStart = composing2.selectionEnd,
            previousSelectionEnd = composing2.selectionEnd,
            nextText = picked.snapshot.text + "查看",
            nextSelectionStart = picked.snapshot.text.length + 2,
            nextSelectionEnd = picked.snapshot.text.length + 2,
            isComposing = false,
            known = skill,
        )
        assertEquals("文档 /browser 查看", committed2.draft.plainText)
        assertEquals(
            listOf(
                ComposerDraftPart.Text("文档 "),
                ComposerDraftPart.Name(commandRef("/browser")),
                ComposerDraftPart.Text(" 查看"),
            ),
            committed2.draft.parts,
        )
    }

    @Test
    fun pictureStaysAboveAndInlineNameStaysInTheText() {
        val draft = ComposerDraft.of(
            listOf(
                ComposerDraftPart.Text("Check "),
                ComposerDraftPart.Name(commandRef("/browser")),
            ),
        )
        val photo = photoChip("shot.png")
        val legacyFileMention = ComposerAttachmentChip(
            id = "mention-1",
            kind = ComposerAttachmentChip.Kind.FILE_MENTION,
            label = "@main.go",
        )
        show {
            Column {
                ComposerAttachmentsStrip(
                    chips = listOf(photo, legacyFileMention),
                    onRemoveChip = {},
                )
                ComposerInlineTextField(
                    draft = draft,
                    selection = TextRange(draft.toInlineTextSnapshot().text.length),
                    onDraftAndSelectionChange = { _, _ -> },
                    isExpanded = false,
                    minHeight = 24.dp,
                    placeholder = null,
                    focusRequester = remember { FocusRequester() },
                    knownCommands = skill,
                    testTagName = "composer-text-input",
                )
            }
        }
        val photoBounds = bounds("composer-image-chip-img-shot.png")
        val inputBounds = bounds("composer-text-input")
        assertTrue("Picture stands above the text", photoBounds.bottom <= inputBounds.top)
        composeRule.onNodeWithTag("composer-chip-mention-1").assertDoesNotExist()
    }

    @Test
    fun talkBackReadsInlineNamesAndExposesRemoveActionInEnglishAndChinese() {
        var draft by mutableStateOf(
            ComposerDraft.of(
                listOf(
                    ComposerDraftPart.Name(commandRef("/automation")),
                    ComposerDraftPart.Text(" "),
                    ComposerDraftPart.Name(commandRef("/release-notes")),
                ),
            ),
        )
        show(language = AppLanguage.ENGLISH) {
            ComposerInlineTextField(
                draft = draft,
                selection = TextRange(draft.toInlineTextSnapshot().text.length),
                onDraftAndSelectionChange = { next, _ -> draft = next },
                isExpanded = false,
                minHeight = 24.dp,
                placeholder = null,
                focusRequester = remember { FocusRequester() },
                knownCommands = skill,
                testTagName = "composer-text-input",
            )
        }
        val node = composeRule.onNodeWithTag("composer-text-input").fetchSemanticsNode()
        val desc = node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
        assertTrue("English contentDescription reads names: $desc", desc.contains("/automation, command"))
        assertTrue("English contentDescription reads skill: $desc", desc.contains("release-notes, skill"))
        val actions = node.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.CustomActions).orEmpty()
        assertEquals(listOf("Remove /automation", "Remove release-notes"), actions.map { it.label })
        composeRule.runOnIdle { actions.first { it.label == "Remove release-notes" }.action() }
        composeRule.waitForIdle()
        assertEquals("/automation ", draft.plainText)
    }

    @Test
    fun talkBackReadsInlineNamesInChinese() {
        val draft = ComposerDraft.of(listOf(ComposerDraftPart.Name(commandRef("/automation"))))
        show(language = AppLanguage.ZH_HANS) {
            ComposerInlineTextField(
                draft = draft,
                selection = TextRange(draft.toInlineTextSnapshot().text.length),
                onDraftAndSelectionChange = { _, _ -> },
                isExpanded = false,
                minHeight = 24.dp,
                placeholder = null,
                focusRequester = remember { FocusRequester() },
                knownCommands = skill,
                testTagName = "composer-text-input",
            )
        }
        val node = composeRule.onNodeWithTag("composer-text-input").fetchSemanticsNode()
        val desc = node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()
        assertTrue("Chinese contentDescription: $desc", desc.contains("/automation，命令"))
        val actions = node.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.CustomActions).orEmpty()
        assertEquals(listOf("移除 /automation"), actions.map { it.label })
    }

    @Test
    fun activeTriggerAtCursorIsBlueWithoutAFillAndNeverWhileComposing() {
        val blue = Color(0xFF0A60FF)
        val snap = ComposerDraft.plain("Compare @buck with /plan").toInlineTextSnapshot()
        // Cursor right behind "@buck" (mid-sentence) -> only "@buck" is blue
        val midShown = InlineNameVisualTransformation(
            snapshot = snap,
            cursorOffset = 13,
            isComposing = false,
            accentColor = blue,
        ).filter(AnnotatedString(snap.text)).text
        assertEquals(listOf("@buck"), midShown.spanStyles.map { midShown.text.substring(it.start, it.end) })
        midShown.spanStyles.forEach {
            assertEquals(blue, it.item.color)
            assertEquals(Color.Unspecified, it.item.background)
        }

        // Cursor right behind "/plan" -> only "/plan" is blue
        val endShown = InlineNameVisualTransformation(
            snapshot = snap,
            cursorOffset = snap.text.length,
            isComposing = false,
            accentColor = blue,
        ).filter(AnnotatedString(snap.text)).text
        assertEquals(listOf("/plan"), endShown.spanStyles.map { endShown.text.substring(it.start, it.end) })

        // While IME composing -> zero blue spans
        val composingShown = InlineNameVisualTransformation(
            snapshot = snap,
            cursorOffset = snap.text.length,
            isComposing = true,
            accentColor = blue,
        ).filter(AnnotatedString(snap.text)).text
        assertTrue(composingShown.spanStyles.isEmpty())
    }

    // MARK: Above-text phone files strip (stays as before with ✕)

    @Test
    fun onlyTheCrossOfAPhoneFileRemovesAndSaysWhat() {
        var removed = 0
        show {
            ComposerAttachmentsStrip(
                chips = listOf(phoneFile("notes.pdf")),
                onRemoveChip = { removed += 1 },
            )
        }
        composeRule.onNodeWithContentDescription("notes.pdf, file").performClick()
        composeRule.runOnIdle { assertEquals("the name does nothing", 0, removed) }

        val cross = composeRule.onNodeWithContentDescription("Remove notes.pdf")
        val touch = cross.fetchSemanticsNode().touchBoundsInRoot
        assertTrue("$touch", touch.width >= 48f * 2 && touch.height >= 48f * 2)
        cross.performClick()
        composeRule.runOnIdle { assertEquals(1, removed) }
    }

    @Test
    fun phoneFilesWrapWithLargeTextAndKeepEnoughOfTheirNames() {
        val longName = "a-very-long-name-of-a-file-that-never-fits-into-one-line-of-the-box.pdf"
        show(fontScale = 2f) {
            ComposerAttachmentsStrip(
                chips = listOf(phoneFile("short-note.pdf"), phoneFile(longName)),
                onRemoveChip = {},
            )
        }
        val first = bounds("composer-chip-short-note.pdf")
        val name = composeRule.onNodeWithText(longName, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val shortName = composeRule.onNodeWithText("short-note.pdf", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("the long file is on a line of its own", name.top >= first.bottom + UeSpec.Distance.INLINE.dp)
        assertTrue("nothing is wider than the box", name.right <= (412 - 16).dp)
        val twelve = (shortName.right - shortName.left) * (UeSpec.Limit.CHIP_NAME / "short-note.pdf".length.toFloat())
        assertTrue("at least 12 characters", name.right - name.left >= twelve)
    }

    @Test
    fun manyPhoneFilesScrollAndLeaveRoomForTheText() {
        var files by mutableStateOf((1..12).map { phoneFile("a-file-with-a-long-name-$it.pdf") })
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
        composeRule.onNodeWithContentDescription("Remove a-file-with-a-long-name-1.pdf").assertIsDisplayed()

        composeRule.runOnIdle { files = files + phoneFile("the-new-one.pdf") }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Remove the-new-one.pdf").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Remove a-file-with-a-long-name-1.pdf").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aRemovedPhoneFileChipIsGoneWithReduceMotionToo() {
        var file by mutableStateOf<ComposerAttachmentChip?>(phoneFile("notes.pdf"))
        show(reducedMotion = true) { ComposerAttachmentsStrip(listOfNotNull(file), onRemoveChip = {}) }
        composeRule.runOnIdle { file = null }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer-chip-notes.pdf").assertDoesNotExist()
    }

    // MARK: Sent message inline names

    @Test
    fun aNameIsNeverBrokenOverTwoLines() {
        val name = "/check-the-release-notes"
        val glyph = "\uFFFC"
        val message = glyph + PromptCapsule.WORD_JOINER + PromptCapsule.ofCommand(name)!!.unbrokenLabel
        val whole = mutableListOf<Boolean>()
        show {
            val measurer = rememberTextMeasurer()
            val style = LocalPocketIonStyle.current.typography.bodyLarge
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
        (0..3).forEach { assertColour("the corner of the line", canvas, picture.getPixel(left + it, top + 1)) }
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

    @Test
    fun steeredBadgeShowsWhilePendingAndHidesOnceConsumed() {
        val pendingState = mutableStateOf(true)
        val steeredStep = CascadeStep(
            cascadeId = "cas-steer-ui",
            stepIndex = 2,
            type = CortexStepType.USER_INPUT,
            status = CortexStepStatus.DONE,
            userInput = "Focus on typing latency",
            deliveryStrategy = MessageDeliveryStrategy.NEXT_INVOCATION,
        )
        show {
            UserInputStepView(
                step = steeredStep,
                showsPendingSteerBadge = pendingState.value,
            )
        }
        composeRule.onNodeWithTag("step-user-steered-badge").assertIsDisplayed()

        composeRule.runOnUiThread { pendingState.value = false }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("step-user-steered-badge").assertDoesNotExist()
    }
}
